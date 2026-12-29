# Pengujian Muse Multi

Dokumen ini merangkum strategi pengujian dari `PLAN-BACKEND.md` §7, perintah menjalankannya, cakupan
yang sudah lulus, serta pengujian yang belum diotomatiskan.

## Ringkasan status (29 Des 2026)

| Level | Teknologi | Status |
|---|---|---|
| **L0** — JVM murni | JUnit 4 + Truth + `kotlinx-coroutines-test` | Lulus (bagian dari `:app:testDebugUnitTest` dan `:tools:publish:test`) |
| **L1** — Android di JVM | Robolectric 4.14.1 (`@Config(sdk = [35])`), Room in-memory, DataStore file sementara, Compose UI test Tersedia | Lulus untuk use case/domain/data/session; **tes Compose UI & ViewModel belum ditulis** |
| **L2** — Instrumented | Emulator API 35 + WebView nyata, `androidTest` | **Belum ada** (`app/src/androidTest` belum dibuat); `T-INS-01..18` dan `T-CACHE-I-01..04` masih manual/tertunda |
| **L3** — Manual | Emulator `muse_api35` + akun Muse nyata | Smoke test emulator lulus; update online nyata v1.0.0 → v1.0.1 via GitHub Releases lulus di emulator (29 Des 2026); verifikasi DOM dengan akun Muse nyata (build debug) lulus untuk deteksi login, ekstraksi pratinjau, kontrak skrip izin/komposer, dan **saldo token realtime** via `fetchSubscriptionAction` (chip `3.992.955.550 token`, polling ~6 dtk); audit UI/tombol/fungsi menyeluruh (29 Des 2026, lihat bagian audit di bawah) lulus tanpa crash — kartu izin nyata & pengiriman chat nyata belum (lihat bagian L3 di bawah) |

Jumlah tes otomatis: **383 tes `:app` + 11 tes `:tools:publish` = 394 tes, 0 gagal, 0 error, 0 skip**.

```powershell
# semua tes
.\gradlew.bat :app:testDebugUnitTest :tools:publish:test --console=plain

# satu kelas / paket (pola --tests)
.\gradlew.bat :app:testDebugUnitTest --tests "id.musemulti.app.domain.GroupAndActionsTest"
.\gradlew.bat :app:testDebugUnitTest --tests "id.musemulti.app.update.*"
.\gradlew.bat :tools:publish:test --tests "id.musemulti.publish.PublisherTest"
```

Hasil XML: `app\build\test-results\testDebugUnitTest\TEST-*.xml` dan
`tools\publish\build\test-results\test\TEST-id.musemulti.publish.PublisherTest.xml`. HTML:
`app\build\reports\tests\testDebugUnitTest\index.html`.

Nama metode tes memuat ID dari `PLAN-BACKEND.md` (mis. `T-UND-13 ...`) agar mudah dicari dan difilter
dengan `--tests "*T-UND-13*"` / dibaca dari laporan.

## Daftar kelas tes

### `:app` (383 tes)

| Tes | Jumlah | Isi |
|---|---:|---|
| `core.TextingTest` (L0) | 31 | `T-VAL-01..16`, `T-I18N-01..12`, monogram, `cleanText`, `Lang`, `FileSizeFormatter`, `TokenFormatter` (termasuk Long miliaran), `RelativeTimeFormatter` |
| `data.prefs.PreferencesRepositoryTest` (L1) | 10 | `T-PREF-01..08`, `T-PREF-10` (default, persist, restart, nilai rusak/tidak valid, `Lang`, konkurensi, fallback) + roundtrip internal `usageActionId` lintas restart tanpa mengubah `AppPreferences` |
| `data.PurgeExecutorTest` (L1) | 13 | `T-PUR-01..13` (cold start, urutan, kegagalan terisolasi + `StartupGate`, retry, undo membatalkan purge, `needsAttention`, serialisasi, `CancelNewAccount`) |
| `domain.AccountUseCasesTest` (L1) | 23 | `T-ACC-01..21`, `T-ACC-28`, `T-ACC-29`, immutability quick-login |
| `domain.DomainPureTest` (L0/L1) | 24 | `T-ACC-22..24`, `T-ACC-25`, `T-ACC-27`, `T-GRP-21..24` (termasuk penjumlahan token Long > `Int.MAX_VALUE`), `T-SEL-01..08`, `T-SEL-10`, preview/accountRow/permissionSummary, `GroupDraftStore`, `LoginSessionRegistry`, `SessionState.from`, izin paling awal |
| `domain.GroupAndActionsTest` (L1) | 48 | `T-ACC-30..46`, `T-GRP-01..20`, `T-UND-01..10` (+ rollback nama grup sudah dipakai saat undo) |
| `domain.RefreshAndObserveTest` (L1) | 17 | `T-EXT-13..17` (`tokens:null` mempertahankan saldo), `T-TOK-22..24` (`RefreshUsage`: simpan saldo miliaran, no-op saat sama, pool kosong → `null`, akun hilang), `T-ACC-25..27`, `T-GRP-21/22/24`, `ObserveHome` (emisi, filter, `distinctUntilChanged`), `ObserveGroupDetail`, `ObservePickCandidates`, `ObserveChat`, `AppInfoProvider` (`T-INFO-01`) |
| `domain.lock.PinHasherLockPolicyTest` (L0) | 10 | `T-LOCK-03/04/08/09` + vektor PBKDF2 & `LockPolicy` |
| `domain.lock.AppLockManagerTest` (L1) | 17 | `T-LOCK-01..14` + `NeedsSetup`, disable membersihkan backgroundedAt |
| `domain.undo.UndoManagerAndFlowsTest` (L1) | 9 | `T-UND-11..18`: manager baru tanpa offer, undo toggle pin (termasuk `null` & akun hilang), undo pindah, undo buat grup, undo tambah anggota, undo hapus grup, exception `finish`/finalize, balapan timer vs undo di batas TTL, serialisasi `offer`/`undo` konkuren |
| `domain.usecase.ClearCacheUseCaseTest` (L0) | 8 | `T-CACHE-01..08` (`updates/` tidak disentuh, `clearHttpCache` gagal, file gagal dihapus, double-tap single-flight, thread IO) |
| `session.ActivityPayloadParserTest` (L0) | 12 | `T-EXT-01..12` |
| `session.SessionStateDetectorTest` (L0) | 15 | `T-SESS-01..15` |
| `session.NavigationPolicyTest` (L0) | 21 | `T-NAV-01..20` |
| `session.PermissionResponderChatTest` (L1) | 18 | `T-PERM-01..11`, `T-CHAT-01..05`, pemetaan error bridge, double-tap chat in-flight |
| `session.ScriptsAndPollerTest` (L0) | 14 | `JsResults.unwrap`, `T-PERM-09` (bagian skrip), escaping skrip chat, versi/selector `MuseScripts`, `ActivityPoller` (sesi tidak tersedia, ekstraksi+parse+persist, throttle 5 dtk, retry 1500 ms, stale setelah 3 gagal, refresh false) |
| `session.UsagePayloadTest` (L0) | 9 | `T-TOK-01..09`: payload langganan live → 25× unit top-up (Long > `Int.MAX_VALUE`), state/pending/error/temuan action id, validasi top-up (nol, clamp, negatif, string, pecahan, batas 1e12), validasi id hex 40–64, kontrak skrip fetch/read/discovery |
| `session.UsagePollerTest` (L0) | 12 | `T-TOK-10..21`: poll slot in-page (150 ms) → parse → persist, throttle 5 dtk + force + cache, kegagalan mempertahankan snapshot & log aman, pemetaan error/timeout, penemuan ulang action id + retry + cooldown 60 dtk, serialisasi mutex, `UsageActionIdStore` |
| `testutil.RobolectricSmokeTest` (L1) | 1 | Probe Robolectric SDK 35 + Room in-memory |
| `update.CrossImplManifestFixtureTest` (L0) | 2 | `T-PUB-07` sisi aplikasi: fixture buatan CLI lolos `ManifestVerifier`; tamper/ kunci lain/di luar allowlist ditolak |
| `update.Ed25519VerifierTest` (L0) | 3 | `T-UPD-MAN-15` + vektor RFC 8032 1–3 & roundtrip |
| `update.ManifestVerifierTest` (L0) | 12 | `T-UPD-MAN-01..07`, `T-UPD-MAN-10..14` |
| `update.NetworkingTest` (L0, MockWebServer) | 23 | `T-UPD-MAN-16..20` + fetcher (redirect, host, ukuran, timeout) & downloader |
| `update.UpdateManagerTest` (L0) | 23 | `T-UPD-SM-01..21` (+ `T-PREF-09` di dalam `T-UPD-SM-02`: `autoCheckUpdate=false` melewati cek otomatis) |
| `update.UpdateModelsTest` (L0) | 8 | `T-UPD-MAN-08..11`, `T-UPD-DL-01..03`, `parseVersion`, `VersionPolicy`, `DownloadNaming` |

### `:tools:publish` (11 tes)

| Tes | Jumlah | Isi |
|---|---:|---|
| `PublisherTest` (L0) | 11 | `T-PUB-01` (2 tes, keygen API + CLI), `T-PUB-02`, `T-PUB-03` (deterministik), `T-PUB-04` (2 tes), `T-PUB-05`, `T-PUB-06` (2 tes), `T-PUB-07` (fixture lintas implementasi, byte-reproducible, CLI verify), `T-PUB-08` |

## Catatan implementasi tes (L0/L1)

- **Harness L1** — `testutil/L1Harness.kt` (`L1Env`) merakit Room in-memory, DataStore file sementara
  (`PreferencesRepository.createForFile`), `ActionGate` asli, `UndoManager`, `PurgeExecutor`, jam/ID
  palsu, dan `FakeProfileEngine` (scriptable: `knownProfiles`, `purgeCalls`, `purgeExceptions`,
  `purgeOverride`, `ensureOverride`, `clearHttpCache*`). Tes undo memakai
  `undoScope = backgroundScope` + `advanceTimeBy`/`runCurrent` agar jendela 5 dtk virtual.
- **DataStore lock** — sebelum membuka ulang file DataStore yang sama dalam satu proses, scope lama
  harus `cancelAndJoin()` (dipakai di tes restart & helper tamper).
- **Waktu virtual** — `runTest` memajukan waktu virtual saat body tes menunggu IO nyata. Di
  `UpdateManagerTest`, poling `awaitState` memakai `testScheduler.runCurrent()` + `Thread.sleep(1)` dan
  tidak melakukan suspensi IO nyata selama timer virtual aktif (mis. jendela `UpToDate` 2 dtk) agar
  timer tidak terpicu lebih awal. `ManualDispatcher` lokal dipakai untuk menguji IO yang dikendalikan
  manual (coroutines-test menolak dua `TestCoroutineScheduler` berbeda dalam satu tes).
- **Room + Flow** — invalidasi multi-tabel dapat memancarkan model antara (transien) sebelum semua
  flow tabel menyatu; tes `ObserveHome`/`ObserveGroupDetail` menunggu model yang stabil (bukan asumsi
  emisi pertama) dan memverifikasi `distinctUntilChanged` tetap menahan emisi identik.
- **File gagal dihapus** — `T-CACHE-06` memakai subclass `File` yang mengembalikan `false` untuk
  `delete()` anak tertentu; `T-CACHE-07` membuktikan single-flight (`ClearCacheUseCase` memakai Mutex +
  `inFlight: CompletableDeferred`).
- **Debug coroutine** — nama thread dapat berakhiran ` @coroutine#N`; tes `T-CACHE-08` memakai
  `startsWith("cache-io-test")`.
- **Bug produksi yang ditemukan & diperbaiki saat menulis tes** (tercakup regresi):
  - `FileSizeFormatter.format` nilai negatif → `"0 B"`.
  - `Ed25519Verifier`: tidak lagi menolak pesan kosong (hanya mensyaratkan tanda tangan 64 byte dan kunci
    publik tidak kosong).
  - `PinHasher.verify`: menolak hash yang bukan 32 byte (hash terpotong tidak lolos).
  - `JsResults.unwrap`: parsing literal JSON ketat (`undefined`/sampah → `null`).
  - `ClearCacheUseCase`: single-flight untuk dua panggilan bersamaan.
  - `SessionWebController`: `LayoutParams(MATCH_PARENT, MATCH_PARENT)` pada WebView + menunda `load()`
    sampai ukuran > 0 (memperbaiki halaman muse.ai kosong di emulator).
  - Token Muse melebihi `Int.MAX_VALUE` (3,99 miliar) → `tokens` menjadi `Long?` dari Room sampai
    `TokenFormatter`/`TokenChip`/`GroupSummary.totalTokens`; `RefreshActivityUseCase` tidak lagi
    menghapus saldo saat snapshot DOM live ber-`tokens: null`; `RefreshUsageUseCase` hanya menulis
    saat saldo berubah.
  - Undo aksi massal (`TogglePinForSelection`, `MoveAccountsToGroup`, `AddMembersToGroup`,
    `CreateGroupUseCase`) kini memulihkan `isNew` dari snapshot sebelum mutasi (sebelumnya badge `Baru`
    hilang permanen setelah Undo); diperiksa di `T-ACC-37`, `T-ACC-42`, `T-GRP-02`, `T-GRP-09`,
    `T-UND-13`, `T-UND-15`.

### Temuan audit UI/tombol/fungsi yang diperbaiki (29 Des 2026)

Audit menyeluruh atas semua layar, tombol, state, dan teks ID/EN menemukan dan memperbaiki:

- **Updater & lembar wajib** — `openInstallPermissionSettings()` kini dapat dipanggil ulang dari state
  `AwaitingInstallPermission` (tombol `Buka Izin` di kartu tidak lagi mati) tanpa mengubah state;
  lembar update wajib mengikuti spec (tampil untuk `Available(mandatory)`, `ReadyToInstall`,
  `AwaitingInstallPermission`, `Failed`; tersembunyi saat `Downloading`/`Verifying`/`Installing`);
  tombol `Buka Izin` saat `ReadyToInstall` belum berizin; `Failed` non-retryable menampilkan `Tutup`
  (`resetError()`) alih-alih `Coba Lagi`; toast batal unduh hanya muncul bila `cancelDownload()` true;
  lembar/dialog wajib dapat digulir + `systemBarsPadding`.
- **Pengaturan** — switch `Cek Pembaruan Otomatis`, copy khusus saat cek otomatis nonaktif, baris
  `Cek Pembaruan` nonaktif selama proses pembaruan, baris `Ubah PIN` saat kunci aktif dengan toast
  `PIN updated`/`PIN diubah`, baris switch dapat di-tap di seluruh area, `Nanti` tidak lagi mati pada
  `ReadyToInstall`, kartu `AwaitingInstallPermission` tetap punya aksi `Buka Izin`.
- **Form & validasi** — `CreateProfileScreen`: error dan border merah per-field, validasi ulang nama
  terpakai yang segar, error server dipetakan ke field yang tepat, IME `Next`/`Done`, tombol kembali
  nonaktif saat submit. `CreateGroupScreen`: error per-field, pemetaan konflik anggota
  (`MEMBER_IN_GROUP`/`ALREADY_IN_GROUP`) yang benar, IME `Done`, menghapus anggota membersihkan error,
  kembali nonaktif saat sibuk. `PickAccountsScreen`: guard back, pemetaan error, judul bergaya weight.
- **Layar Tandai & Grup** — guard sibuk di semua aksi, toast kegagalan spesifik
  (`errDeleteFailed`/`errPinFailed`/`errMoveFailed`/`errDeleteGroupFailed`), sheet pindah tidak dapat
  ditutup saat sibuk, header `Pilih Akun`/`Tandai Akun` tidak terpotong (weight + ellipsis), back/menu
  Halaman Grup nonaktif saat hapus grup.
- **Login** — completion yang gagal sementara tidak lagi menghentikan polling: retry otomatis tiap
  3 detik + banner error merah yang dapat di-tap; aksi manual `Saya sudah login` memicu jalur retry
  yang sama; toast kegagalan mulai login memakai `errStartLoginFailed`.
- **Chat** — membuka layar Chat memanggil `openSession` (mencatat `lastOpenedAt`, menghapus badge
  `Baru`); tombol Izinkan/Tolak pada semua kartu nonaktif selama satu respons berjalan dan Back
  diabaikan; tombol kirim hanya aktif saat `canSend`; banner data basi kini dapat di-tap (ikon Refresh
  + `Muat ulang`) dan membuka panel sesi lalu memaksa refresh segera.
- **Aksesibilitas, inset & IME** — label `contentDescription` untuk menu `⋯` (`Opsi lainnya`), tombol
  hapus pencarian, dan backspace PIN; `MuseField`/`MuseTextField` meneruskan aksi IME
  `Next`/`Search`/`Send`; `MuseSheet`, `ConfirmDialog`, `PinFlowDialog`, `LockScreen`, `AddSheet`,
  About, Panduan, dan Cari dapat digulir/diberi inset; Search memakai `imePadding` dan aksi IME
  `Search` membersihkan fokus; hitung mundur lockout PIN diturunkan dari `lockoutMs` (tidak ada error
  basi) dan digit/backspace tidak menghapus hitung mundur.
- **Logika** — Undo aksi massal memulihkan `isNew` (lihat daftar bug di atas); `T-UPD-SM-18` diperluas
  untuk panggilan ulang `openInstallPermissionSettings()` dan state tidak valid.

### Audit UI/tombol/fungsi langsung di emulator (29 Des 2026, build debug, `muse_api35`)

Build debug di-install ulang dengan `adb install -r` (data, profil WebView, dan sesi akun `Muse` tetap
login). Tidak ada pesan chat terkirim, tidak ada Izinkan/Tolak, tidak ada logout, dan tidak ada mutasi
pada akun Muse nyata. Preferensi dikembalikan ke kondisi awal (Indonesia, tema terang, lingkaran aktif,
cek otomatis aktif, Kunci Aplikasi nonaktif, auto-lock 60 dtk, `font_scale` 1.0, rotasi portrait).
Semua tangkapan layar & dump UI diperiksa; logcat bersih dari `FATAL EXCEPTION`.

1. **Beranda & preferensi** — Beranda terang ID menampilkan chip `3.992.955.550 token`, tanpa badge
   `Baru` setelah sesi dibuka; mematikan `Baris lingkaran akun` menyembunyikan baris avatar dan
   menyalakannya kembali memulihkannya; tema gelap ID/EN dan bahasa ID↔EN berganti seketika tanpa
   restart; `font_scale` 1,3 dan orientasi landscape diperiksa pada Beranda, Pengaturan, Chat, dan
   dialog PIN (tidak ada konten terpotong/tumpang tindih).
2. **Tambah Akun, Buat Profil, Login** — lembar Tambah Akun dengan gulir; validasi nama kosong dan label
   52 karakter menyorot hanya field yang salah; `Login Akun Muse` membuka layar Login dengan WebView
   `muse.ai`, ikon menu berlabel `Opsi lainnya`; Back → dialog `Batalkan login?` → `Batalkan`
   me-rollback akun pending dan mengembalikan Beranda tanpa baris sisa.
3. **Panduan Login, Cari, Tandai, Pindah ke Grup** — Panduan tampil dan kembali normal; Cari menampilkan
   hasil untuk `mus` + ikon hapus berlabel `Hapus pencarian` yang mengosongkan query; Tandai: pilih
   akun → pil `1 dipilih` → `Masukkan ke Grup` menampilkan sheet kosong (`Buat Grup Baru`) → `Batal`;
   `Batal` pertama membersihkan seleksi, `Batal` kedua keluar ke Beranda; tidak ada mutasi.
4. **Buat Grup & Pilih Akun** — `Tambah Anggota` → `Pilih Akun yang Ada` → pilih `Muse` (`1 dipilih`)
   → `Tambahkan · 1` mengisi draft (`1 akun`); CTA nonaktif saat 0 anggota; submit nama kosong →
   `Nama tidak boleh kosong.` + border merah field nama; nama `Muse` → `Nama sudah dipakai akun atau
   grup lain.`; Back membuang draft dan Beranda tetap hanya berisi akun `Muse` (tidak ada grup baru).
5. **Kunci Aplikasi** — aktifkan dengan PIN uji (dialog setup + konfirmasi, `systemBarsPadding`);
   baris `Ubah PIN` muncul; ubah PIN (PIN saat ini → baru → ulangi) → toast `PIN updated`; sheet
   `Kunci Otomatis` menampilkan opsi `Segera/1 menit/5 menit/15 menit`; nonaktifkan dengan PIN saat
   ini → `Aktifkan Kunci Aplikasi dulu` kembali dan baris `Ubah PIN` hilang. Preferensi lock kembali
   nonaktif.
6. **Lain-lain** — `Hapus Cache` selesai tanpa mengeluarkan sesi; `Kelola Akun & Grup` membuka Tandai
   lalu `Batal` kembali ke Pengaturan; Tentang menampilkan `1.0.3 (4)`; Chat `Muse` menampilkan sesi
   tertutup (`Buka sesi Muse`) dan terbuka (`Tutup sesi Muse` + WebView), menu `Opsi lainnya`, chip
   token; satu log `UsagePoller: Usage refresh failed: timeout` saat panel ditutup tanpa crash.
7. Tes JVM dijalankan ulang setelah semua perbaikan: **383 tes `:app` + 11 tes `:tools:publish` = 394
   tes lulus, 0 gagal, 0 error, 0 skip** (jumlah metode tetap; assertion `isNew` undo & reopen izin
   ditambahkan ke tes yang ada).

## Fixture lintas implementasi (`T-PUB-07`)

`tools\publish\src\test\resources\roundtrip\` berisi:

| Berkas | Keterangan |
|---|---|
| `fixture_private_key.pk8` | Kunci uji sekali pakai (base64 PKCS#8 Ed25519). **Bukan kunci rilis**; hanya untuk membuktikan envelope deterministik |
| `public.key` | SPKI base64 publik yang cocok |
| `sample.apk` | APK sintetis 4096 byte: `byte[i] = (i * 31 + 7) % 256` |
| `update.json` | Envelope `schema=1`, `versionCode=2`, `versionName=1.1.0`, `apkUrl` GitHub contoh, 2 changelog, `publishedAt=2026-12-29T10:00:00Z` |
| `README.txt` | Perintah pembuatan fixture |

Salinan `public.key`, `sample.apk`, `update.json` ada di `app\src\test\resources\roundtrip\` untuk
`CrossImplManifestFixtureTest` (sisi aplikasi memverifikasi dengan `ManifestVerifier` + BouncyCastle).
Kunci privat sengaja tidak disalin ke resource aplikasi.

Regenerasi fixture (set `JAVA_HOME` ke JDK 21):

```powershell
.\gradlew.bat :tools:publish:installDist
$bin = "tools\publish\build\install\publish\bin\publish.bat"
$dir = "tools\publish\src\test\resources\roundtrip"
# buat ulang sample.apk (4096 byte) lalu:
& $bin keygen --out "$dir\fixture_private_key.pk8" --pub "$dir\public.key"
& $bin sign --apk "$dir\sample.apk" --version-code 2 --version-name 1.1.0 `
  --apk-url "https://github.com/example/muse-multi/releases/download/v1.1.0/app-release.apk" `
  --min-supported 1 --changelog "Perbaikan login popup Meta" --changelog "Stabilisasi unduhan" `
  --published-at "2026-12-29T10:00:00Z" --key "$dir\fixture_private_key.pk8" --out "$dir\update.json"
& $bin verify --manifest "$dir\update.json" --apk "$dir\sample.apk" --pub "$dir\public.key"
Copy-Item "$dir\public.key","$dir\sample.apk","$dir\update.json" "app\src\test\resources\roundtrip" -Force
```

Fixture deterministik: menandatangani ulang dengan kunci & parameter yang sama menghasilkan
`update.json` identik byte-per-byte (diuji di `PublisherTest`).

## Yang belum diotomatiskan

| Item | Rencana |
|---|---|
| `T-SEL-09`, `T-INFO-02`, dan mayoritas `T-UI-*` (ViewModel/screen) | Tes Compose UI L1 (`createComposeRule`) + tes ViewModel dengan `SavedStateHandle`; belum ditulis |
| `T-INS-01..18` (isolasi cookie/localStorage/IndexedDB, popup, `deleteProfile`, izin situs, file chooser, unduhan, navigasi, `ClearCache` nyata, `ApkInstaller`+FileProvider, keamanan release, rotasi, back, relaunch, `PermissionResponder` end-to-end) | Belum ada `app/src/androidTest`; perlu emulator API 35 + WebView nyata + `MockWebServer`/halaman uji lokal |
| `T-CACHE-I-01..04` | Instrumented, menyusul bersama `T-INS-12` |
| `T-PERF-01` (300 akun + 30 grup, `ObserveHome` < 200 ms / re-emisi < 50 ms) | Benchmark Robolectric L1, belum dibuat |
| L3 dengan akun Muse (Meta) nyata | Perlu login manual pengguna di emulator; lihat `docs/SPIKE-REPORT.md` untuk daftar yang belum terbukti |

## Smoke test manual yang sudah dijalankan (emulator `muse_api35`)

Build debug, bahasa Inggris, tema gelap; data disimpan di emulator (bukan tes otomatis):

- Login lewat halaman `https://muse.ai/` pada WebView profil `Default`; quick-login "Muse" muncul di
  Beranda; chip token, baris akun, badge "New", dan Undo berfungsi.
- Pengaturan: kartu update + toast (manifest masih kosong), ganti tema gelap, sheet bahasa, aktifkan
  App Lock (PIN `123456`), auto-lock, kunci saat aplikasi ke background lalu kembali, buka kunci,
  nonaktifkan dengan PIN.
- Bersihkan cache menampilkan ukuran (mis. `19 MB`) tanpa menghapus sesi; Tentang; sheet Tambah Akun;
  Panduan Login; buat grup "Research Team" berisi "Studio"; detail grup; Cari; layar Tandai (pin,
  hapus, undo, konfirmasi); panel Chat memuat muse.ai; direktori profil terisolasi `Default`,
  `Profile 1..3` di penyimpanan aplikasi.
- Setelah perbaikan produksi terakhir (single-flight cache, `PinHasher.verify`, `JsResults.unwrap`,
  `Ed25519Verifier`, `FileSizeFormatter`), build debug di-install ulang dan diluncurkan: Beranda
  (`My Muse`, `Research Team`, `Muse`) tampil normal tanpa crash.

### Update online end-to-end (29 Des 2026, build release bertanda tangan, `muse_api35`)

Skenario nyata memakai GitHub Releases `helgium23/muse-multi` (repo publik) dengan manifest
`releases/latest/download/update.json` dan kunci Ed25519 produksi (folder `kunci/`):

1. Debug app di-uninstall (data uji smoke sebelumnya terhapus), lalu APK rilis **v1.0.0 (versionCode 1)**
   dipasang via `adb install`. Peluncuran pertama: Beranda kosong default (bahasa Indonesia).
2. Cold start menjalankan cek otomatis (`UpdateManager.onColdStart`) → `ManifestFetcher` mengambil
   `update.json` v1.0.1 dari GitHub (redirect ke `release-assets.githubusercontent.com`) → verifikasi
   Ed25519 + SHA-256 berhasil (build R8/minified).
3. **Pengaturan** menampilkan kartu "PEMBARUAN ONLINE — Versi 1.0.1 tersedia — Pipeline rilis otomatis
   dan verifikasi update daring · 4,6 MB" dengan tombol **Unduh** / **Nanti**.
4. Tap **Unduh** → status "Siap dipasang · 4,6 MB" (unduhan + verifikasi ukuran/SHA-256 selesai) dan
   tombol **Buka Izin** (izin `REQUEST_INSTALL_PACKAGES` belum ada).
5. Tap **Buka Izin** → Settings `Install unknown apps` untuk Muse Multi → aktifkan
   **Allow from this source** → Back → app otomatis memanggil `onInstallPermissionResult()` → installer
   sistem menampilkan "Do you want to update this app?" → **Update**.
6. `dumpsys package id.musemulti.app` menunjukkan `versionCode=2`, `versionName=1.0.1`; aplikasi v1.0.1
   terbuka normal (Beranda "Muse Saya") tanpa crash (logcat & crash buffer bersih).

Catatan: setelah skenario update di atas, emulator diganti dengan **build debug + data baru** untuk
verifikasi DOM akun nyata (bagian berikut).

### Verifikasi DOM dengan akun Muse nyata (29 Des 2026, build debug, `muse_api35`)

Pengguna login manual ke akun Muse (Meta) nyata di WebView profil aplikasi. DOM diperiksa lewat
remote debugging WebView (`BuildConfig.DEBUG` menyalakan `WebView.setWebContentsDebuggingEnabled(true)`;
`adb forward tcp:9333 localabstract:webview_devtools_remote_<pid>` + CDP `Runtime.evaluate`). Build
rilis tidak mengaktifkan remote debugging.

1. **Deteksi login otomatis** — akun `PENDING_LOGIN` di Beranda dibuka → ChatScreen → "Login Akun
   Muse" → LoginScreen memuat `https://muse.ai/` dengan sesi yang sudah login. `probeScript` live:
   `selectorVersion: 2`, judul `Chat — Muse`, `hasLoginForm: false`, `hasLoggedInMarker: true`.
   Setelah dua probe konsisten, LoginScreen memanggil `CompleteLoginUseCase`; akun menjadi `ACTIVE`
   ("Sesi aktif · muse.ai"), ChatScreen menampilkan pratinjau terbaru.
2. **Ekstraksi aktivitas** — `extractScript` live mengembalikan `schema: 1, loggedIn: true, tokens: null,
   unread: 0, permission: null, preview: {text (107 karakter), at}` dari `.sr-only` terakhir di
   `[aria-label="Chat messages"]`. Setelah sesi dibuka, `ActivityPoller` memperbarui Room:
   `previewText`, `previewAt`, `activityFetchedAt` terisi; tidak ada baris `pending_permissions`
   (tidak ada kartu izin di DOM). `identityScript` mengembalikan nama/email kosong → nama akun tetap
   fallback "Muse". Halaman chat tidak memuat saldo token; saldo diisi lewat langkah 2b.
2b. **Saldo token realtime** — server action `fetchSubscriptionAction` (Settings → General) direkam:
    `POST /` dengan `accept: text/x-component`, `next-action: 40c985ea28ddf1a46e03882544f090568fddef8571`,
    `content-type: text/plain;charset=UTF-8`, body `[{"includeAgreement":true}]`; respons 787 byte
    `text/x-component` berisi `1:{"success":true,"subscription":{…"topupBalance":159718222,
    "topupTotal":160000000,"usage":{"percentUsed":29,…}}}`. `UsageScripts` (`fetch`/`read`/`discovery`)
    diekstrak persis dari kode Kotlin dan dijalankan lewat CDP di WebView nyata: fetch → `ok:true`
    dengan saldo; discovery → menemukan id yang sama. Setelah `adb install -r` build debug (sesi nyata
    tetap login, `tokens` awal `NULL`) dan panel sesi dibuka: chip `⚡ 3.992.955.550 token`
    (`159718222 × 25`) tampil di header Chat dan baris akun Beranda, bertahan setelah proses dimulai
    ulang. Wrapper `fetch` sementara di halaman mencatat 3 POST saldo dalam 12 dtk (jarak 6,1 dan 5,5 dtk)
    tanpa error `UsagePoller` di logcat; tidak ada mutasi ke akun Muse.
3. **Kontrak skrip izin (kartu sintetis)** — karena tidak ada approval nyata yang tertunda, skrip
   `PermissionScripts.build` (ALLOW/DENY) dan `extractScript` dijalankan di konteks JS WebView terhadap
   kartu sintetis `[data-testid="hatch-inline-approval-card"]` (atribut & label dari bundle JS live):
   ALLOW mengklik tombol `Allow` (atau `Allow once` yang `data-hatch-approval-primary-action="true"`);
   DENY mengklik `Deny`; `Review details` / `More allow options` tidak pernah diklik; tanpa kartu →
   `notFound`; ekstraksi menghasilkan `action`, `summary`, `recipient` (dari `aria-label`), `bodyPreview`
   tanpa label tombol. Kartu sintetis dihapus dalam evaluasi yang sama sehingga tidak pernah tersimpan.
4. **Komposer chat** — `ChatScripts.build("tes-injeksi")` dijalankan di halaman live. Textarea
   `[data-hatch-composer-root="true"] textarea` terisi lewat native value setter + event `input`, tombol
   `[data-hatch-composer-action="send"] button[aria-label="Send"]` (`data-pel-click="chat_send_message"`)
   muncul sinkron, dan skrip memanggil `.click()` padanya. Untuk menghindari pesan sampah di akun nyata,
   `HTMLButtonElement.prototype.click` dicegat selama pengujian sehingga **tidak ada pesan terkirim**;
   textarea dikosongkan lagi (`ack: "ok"`).
5. **Persistensi sesi setelah reinstall** — build debug final dipasang ulang dengan `adb install -r`
   (data & profil WebView dipertahankan), proses dihentikan lalu diluncurkan ulang: Beranda langsung
   menampilkan akun `ACTIVE` dengan pratinjau tersimpan; ChatScreen membuka sesi tanpa login ulang dan
   `ActivityPoller` memperbarui `previewAt` dari halaman live.
6. Semua tes JVM dijalankan ulang setelah perubahan: **383 tes `:app` + 11 tes `:tools:publish` lulus,
   0 gagal, 0 error, 0 skip**.

Temuan markup lengkap ada di `docs/SPIKE-REPORT.md` §4.1. Catatan: emulator kini berisi build debug
dengan satu akun Muse nyata yang login (data akun ada di perangkat, tidak pernah masuk repo/chat).

**Belum diverifikasi dengan akun nyata / end-to-end:** login Meta lewat popup/SSO (sesi disiapkan
manual), kartu izin nyata yang tertunda sampai klik Izinkan/Tolak benar-benar mengubah halaman, pengiriman
pesan chat nyata sampai muncul di log, file chooser, dialog izin kamera/mikrofon, unduhan situs, purge
profil setelah proses dimatikan, dan rotasi layar sesi. Rilis v1.0.3 (versionCode 4, saldo token
realtime) sudah terbit lewat `scripts/release.ps1`: APK SHA-256 `4EE6C16E3C3315E1CB3D516456ADD92349F53BC230E6A494CE8454C7297F406D`,
`update.json` SHA-256 `B2FE62A9A919AD73A26790D26778CF73F024D720EB07D0921A7E582FEC645B0E`; aset `update.json`
dan APK di URL `latest` sudah dicek cocok dengan arsip lokal `dist/v1.0.3/`.

Rilis **v1.0.4** (versionCode 5, perbaikan audit UI/tombol/fungsi, 29 Des 2026) juga sudah terbit lewat
`scripts/release.ps1` (commit rilis `1ec360c`, tag `v1.0.4`, GitHub Release
<https://github.com/helgium23/muse-multi/releases/tag/v1.0.4>): APK SHA-256
`817616DFD0E473854A955DEFDE940C25301B2FA27DD4B89BFE285AEA77FA67CA` (4.877.659 byte), `update.json`
SHA-256 `6AD70ACAE2406219C2B2B436BDF4D7EBDF8B1856454A3D51C8DD52670E18E686` (957 byte, `versionCode=5`,
`versionName=1.0.4`, `minSupportedVersionCode=1`, `mandatory=false`, 5 changelog). Sebelum rilis,
`scripts/release.ps1` diperbaiki agar tahan terhadap peringatan stderr native di Windows PowerShell 5.1
dan rollback-nya meng-unstage `app/build.gradle.kts` (commit `bef75f5`). Aset `latest/download/update.json`
dan digest APK di GitHub Release sudah dicek cocok dengan arsip lokal `dist/v1.0.4/` (SHA-256 sama).
Update online dari perangkat belum diuji ulang untuk v1.0.2/v1.0.3/v1.0.4 (emulator dipertahankan
memakai build debug berisi sesi nyata).
