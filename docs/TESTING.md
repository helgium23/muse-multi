# Pengujian Muse Multi

Dokumen ini merangkum strategi pengujian dari `PLAN-BACKEND.md` §7, perintah menjalankannya, cakupan
yang sudah lulus, serta pengujian yang belum diotomatiskan.

## Ringkasan status (30 Des 2026)

| Level | Teknologi | Status |
|---|---|---|
| **L0** - JVM murni | JUnit 4 + Truth + `kotlinx-coroutines-test` | Lulus (bagian dari `:app:testDebugUnitTest` dan `:tools:publish:test`), termasuk protokol gateway Noise/Protobuf, parser notifikasi/`PollPlanner`, `AccountWatcher`, `PreviewPicker`/`PreviewSyncer`, dan `MuseScripts` (tanpa scraping `.sr-only`) |
| **L1** - Android di JVM | Robolectric 4.14.1 (`@Config(sdk = [35])`), Room in-memory, DataStore file sementara, `ShadowJobScheduler`, Compose UI test Tersedia | Lulus untuk use case/domain/data/session + prefs/cursor notifikasi + `nameLocked` + `previewFromGateway` + `RecordAccountPreviewUseCase` + `PreviewSyncScheduler` (JobScheduler); **tes Compose UI & ViewModel belum ditulis** |
| **L2** - Instrumented | Emulator API 35 + WebView nyata, `androidTest` (`app/src/androidTest`) | `NotifierSmokeTest` **2/2 lulus** dan `GatewayProbeLiveTest` **1/1 lulus** di emulator `muse_api35` dengan akun Muse nyata tersimpan (probe read-only, 30 Des 2026); `T-INS-01..18` dan `T-CACHE-I-01..04` lainnya masih manual/tertunda |
| **L3** - Manual | Emulator `muse_api35` + akun Muse nyata | Smoke test emulator & update online v1.0.0 → v1.0.1 lulus (29 Des 2026); verifikasi DOM + saldo token realtime lulus (29 Des 2026); audit UI/tombol/fungsi lulus (29 Des 2026); **v1.0.5-dev (30 Des 2026):** notifikasi read-only (izin, FGS monitor, boot receiver, baseline senyap, toggle off), migrasi Room v1→v2, layar sesi Muse layar penuh + Back riwayat WebView, deep link notifikasi cold/warm, menu long-press Beranda (pin/rename/hapus + konfirmasi), EN/terang/gelap/font 1,3 diverifikasi di emulator; **v1.0.6-dev (30 Des 2026):** top bar ringkas + safe area layar sesi, pratinjau Home dari gateway (bukan fallback) + tidak tertimpa DOM `.sr-only`, migrasi Room v2→v3, `PreviewMonitor` foreground & job `5068289` terjadwal, verifikasi metadata DB tanpa membocorkan isi chat (lihat bagian v1.0.6-dev di bawah); **v1.0.7 (30 Des 2026):** perapian baris Beranda — waktu rata kanan konsisten, garis pembatas antarbaris, chip token pindah ke kanan nama dengan satuan `M`/`B` (terang & gelap, data uji multi-baris sementara lalu DB asli dipulihkan) — notifikasi pesan masuk nyata end-to-end & pengiriman pesan nyata belum |

Jumlah tes otomatis: **431 tes `:app` + 11 tes `:tools:publish` = 442 tes, 0 gagal, 0 error, 0 skip** (JVM). L2: **3/3 lulus** (emulator API 35: `NotifierSmokeTest` 2/2 + `GatewayProbeLiveTest` 1/1 dengan akun nyata).

```powershell
# semua tes JVM
.\gradlew.bat :app:testDebugUnitTest :tools:publish:test --console=plain

# satu kelas / paket (pola --tests)
.\gradlew.bat :app:testDebugUnitTest --tests "id.musemulti.app.domain.GroupAndActionsTest"
.\gradlew.bat :app:testDebugUnitTest --tests "id.musemulti.app.update.*"
.\gradlew.bat :app:testDebugUnitTest --tests "id.musemulti.app.notifications.*"
.\gradlew.bat :tools:publish:test --tests "id.musemulti.publish.PublisherTest"

# L2 notifier smoke di emulator (build debug + androidTest terpasang)
adb -s emulator-5554 shell am instrument -w -e class id.musemulti.app.notifications.NotifierSmokeTest `
  id.musemulti.app.test/androidx.test.runner.AndroidJUnitRunner

# L2 probe gateway live read-only (butuh akun nyata ber-hatch_sess di profil; bukan CI bersih)
adb -s emulator-5554 shell am instrument -w -e class id.musemulti.app.gateway.GatewayProbeLiveTest `
  id.musemulti.app.test/androidx.test.runner.AndroidJUnitRunner
```

Hasil XML: `app\build\test-results\testDebugUnitTest\TEST-*.xml` dan
`tools\publish\build\test-results\test\TEST-id.musemulti.publish.PublisherTest.xml`. HTML:
`app\build\reports\tests\testDebugUnitTest\index.html`.

Nama metode tes memuat ID dari `PLAN-BACKEND.md` (mis. `T-UND-13 ...`) agar mudah dicari dan difilter
dengan `--tests "*T-UND-13*"` / dibaca dari laporan.

## Daftar kelas tes

### `:app` (431 tes)

| Tes | Jumlah | Isi |
|---|---:|---|
| `core.TextingTest` (L0) | 32 | `T-VAL-01..16`, `T-I18N-01..12`, monogram, `cleanText`, `Lang`, `FileSizeFormatter`, `TokenFormatter` (termasuk Long miliaran + `formatCompact` M/B), `RelativeTimeFormatter` |
| `data.prefs.PreferencesRepositoryTest` (L1) | 12 | `T-PREF-01..08`, `T-PREF-10` (default, persist, restart, nilai rusak/tidak valid, `Lang`, konkurensi, fallback) + roundtrip internal `usageActionId` lintas restart tanpa mengubah `AppPreferences`; v1.0.5-dev: `notificationsEnabled` default off & roundtrip lintas restart, `notifyCursors` per akun + prune akun terhapus |
| `data.PurgeExecutorTest` (L1) | 13 | `T-PUR-01..13` (cold start, urutan, kegagalan terisolasi + `StartupGate`, retry, undo membatalkan purge, `needsAttention`, serialisasi, `CancelNewAccount`) |
| `domain.AccountUseCasesTest` (L1) | 24 | `T-ACC-01..21`, `T-ACC-21b` (`UpdateAccount` rename mengunci `nameLocked`, login cepat tidak menimpa nama), `T-ACC-28`, `T-ACC-29`, immutability quick-login |
| `domain.DomainPureTest` (L0/L1) | 24 | `T-ACC-22..24`, `T-ACC-25`, `T-ACC-27`, `T-GRP-21..24` (termasuk penjumlahan token Long > `Int.MAX_VALUE`), `T-SEL-01..08`, `T-SEL-10`, preview/accountRow/permissionSummary, `GroupDraftStore`, `LoginSessionRegistry`, `SessionState.from`, izin paling awal |
| `domain.GroupAndActionsTest` (L1) | 48 | `T-ACC-30..46`, `T-GRP-01..20`, `T-UND-01..10` (+ rollback nama grup sudah dipakai saat undo) |
| `domain.RefreshAndObserveTest` (L1) | 22 | `T-EXT-13..17` (`tokens:null` mempertahankan saldo), `T-TOK-22..24` (`RefreshUsage`: simpan saldo miliaran, no-op saat sama, pool kosong → `null`, akun hilang), `T-ACC-25..27`, `T-GRP-21/22/24`, `ObserveHome` (emisi, filter, `distinctUntilChanged`), `ObserveGroupDetail`, `ObservePickCandidates`, `ObserveChat`, `AppInfoProvider` (`T-INFO-01`); v1.0.6-dev: `ObservePickCandidates`/`ObserveHome` regresi, `RecordAccountPreview` (simpan bersih + unread, potong 160 code point tanpa memecah code point, skip non-`ACTIVE`, preview DOM lama boleh ditimpa gateway lalu urutan gateway), `OpenSession` mengosongkan unread tanpa menghapus preview, `PreviewSyncScheduler` (job periodik 15 mnt persisted saat notifikasi OFF, idempoten, dibatalkan saat ON) |
| `domain.lock.PinHasherLockPolicyTest` (L0) | 10 | `T-LOCK-03/04/08/09` + vektor PBKDF2 & `LockPolicy` |
| `domain.lock.AppLockManagerTest` (L1) | 17 | `T-LOCK-01..14` + `NeedsSetup`, disable membersihkan backgroundedAt |
| `domain.undo.UndoManagerAndFlowsTest` (L1) | 9 | `T-UND-11..18`: manager baru tanpa offer, undo toggle pin (termasuk `null` & akun hilang), undo pindah, undo buat grup, undo tambah anggota, undo hapus grup, exception `finish`/finalize, balapan timer vs undo di batas TTL, serialisasi `offer`/`undo` konkuren |
| `domain.usecase.ClearCacheUseCaseTest` (L0) | 8 | `T-CACHE-01..08` (`updates/` tidak disentuh, `clearHttpCache` gagal, file gagal dihapus, double-tap single-flight, thread IO) |
| `gateway.GatewayProtocolTest` (L0, v1.0.5-dev) | 8 | handshake XX Noise + kunci transport cermin, tolak pesan 2 diubah/AEAD tag salah, urutan tulis handshake, roundtrip varint/length-delimited protobuf, bungkus request gateway, dekripsi chunk response + reset frame, perakitan multi-chunk, tolak chunk index berulang/tag salah |
| `notifications.ChatEventParserTest` (L0, v1.0.5-dev + v1.0.6-dev) | 17 | parser history/subscribe (field bersarang, commentary), ekstraksi teks `display_text`/`text`/`content` + metadata snippet/timestamp sesi, `PreviewPicker` (memilih teks terlihat terbaru; abaikan draft/komentar/gagal/delta), envelope gagal ditolak, draft/komentar tidak notifiable, klasifikasi sesi primary/thread, `PollPlanner`: baseline senyap, poll normal notifikasi unseen, draft menahan kursor, superseded oleh baris selesai, draft usang (umur/jarak), status gagal/komentar diabaikan, discovery timestamp floor, fallback key `seq`, kunci sesi ter-hash stabil, `SeenIdCache` dedupe + eviksi LRU 512 |
| `notifications.AccountWatcherTest` (L0, v1.0.5-dev + v1.0.6-dev) | 12 | baseline senyap → kursor persisten → balasan selesai berikutnya notifikasi sekali; baseline memancarkan snippet sesi lalu pesan terlihat histori tanpa unread; event live notifikasi langsung + preview `unreadDelta=1` + dedupe dengan sweep history (tidak dobel unread); sweep histori memancarkan preview sekali + unread; akun ditekan tetap maju kursor tanpa kirim dan preview tetap jalan dengan unread 0; pesan pengguna live memancarkan preview tanpa unread; draft streaming ditahan sampai selesai; komentar/gagal/dibatalkan diabaikan; side-session baru hanya notifikasi balasan terkini; kegagalan auth log kode aman + backoff panjang; akun dihapus menghentikan watcher setelah koneksi berakhir |
| `notifications.PreviewSyncTest` (L0, v1.0.6-dev) | 2 | `PreviewSyncer` read-only: snippet sesi primer dari `/api/session/list` dicatat silent + sesi gateway ditutup; fallback `/chat/history?limit=5` memilih teks terlihat terbaru lewat `PreviewPicker`; kegagalan satu akun diisolasi; log aman tanpa isi chat/kredensial |
| `session.ActivityPayloadParserTest` (L0) | 12 | `T-EXT-01..12` |
| `session.SessionStateDetectorTest` (L0) | 15 | `T-SESS-01..15` |
| `session.NavigationPolicyTest` (L0) | 21 | `T-NAV-01..20` |
| `session.PermissionResponderChatTest` (L1) | 18 | `T-PERM-01..11`, `T-CHAT-01..05`, pemetaan error bridge, double-tap chat in-flight |
| `session.ScriptsAndPollerTest` (L0) | 14 | `JsResults.unwrap`, `T-PERM-09` (bagian skrip), escaping skrip chat, versi/selector `MuseScripts` (v1.0.6-dev: hanya selector preview eksplisit, tanpa scraping `.sr-only`), `ActivityPoller` (sesi tidak tersedia, ekstraksi+parse+persist, throttle 5 dtk, retry 1500 ms, stale setelah 3 gagal, refresh false) |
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

### `app/src/androidTest` (L2, instrumented)

| Tes | Jumlah | Isi / status |
|---|---:|---|
| `notifications.NotifierSmokeTest` | 2 | **Lulus 2/2 di emulator `muse_api35` (API 35, 30 Des 2026).** (1) Notifikasi pesan: kanal `muse_messages`, ID `0x4D550000..0x4D55FFFF` (monitor `1001` bukan ID pesan), judul `Akun Uji`, isi generik `Pesan baru masuk`, `when` = timestamp, `contentIntent` ada, `FLAG_AUTO_CANCEL`, tidak membocorkan `hatch_sess`/isi chat; rename via `updateTitleIfActive` memperbarui judul + isi EN tanpa mengubah `when`; `cancelMessage` menghapus. (2) Notifikasi monitor: kanal `muse_monitor`, judul `Muse Multi`, teks `Memantau 1 akun` → `Monitoring 2 accounts` → `Waiting for an active account`, ongoing + only-alert-once. |
| `gateway.GatewayProbeLiveTest` | 1 | **Lulus 1/1 di emulator `muse_api35` dengan akun Muse nyata tersimpan (30 Des 2026, 21,7 dtk).** Probe read-only: cookie profil dibaca ke memori di main thread (tidak dicatat), `authOk=true`, WebSocket terbuka, handshake Noise sukses; `chat.unread_count` HTTP 200 (1), `sessions.list` HTTP 200 (1 sesi), `chat.history` utama HTTP 200 (3 event; side `null` karena tidak ada sesi side), `chat.subscribe` HTTP 200 (5 record: `model_lock.updated`, `agent.status`, `task.status`, `approvals.snapshot`); `error=null`. Log hanya `ProbeSummary` aman tanpa cookie/isi chat. **Kondisional**: butuh profil nyata ber-`hatch_sess`; bukan untuk CI bersih. |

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

### Implementasi & verifikasi v1.0.5-dev (30 Des 2026, build debug, `muse_api35`)

**Cakupan perubahan**
- **Notifikasi perangkat realtime (read-only):** FGS `MuseMonitorService` (`specialUse`) + satu `GatewayConnection` Noise multiplex per akun `ACTIVE`; kanal `muse_monitor` (LOW, ID 1001, ongoing) & `muse_messages` (HIGH, satu notifikasi per akun); kursor/dedupe di DataStore; izin `POST_NOTIFICATIONS`; boot receiver; pengaturan Notifikasi di Pengaturan; deep link notifikasi ke sesi akun. Tidak ada `chat.mark_seen`, pengiriman pesan, mutasi akun, WebView tersembunyi, atau penyimpanan/log cookie & token.
- **Room v2:** `accounts.nameLocked` + `MIGRATION_1_2` (skema `app/schemas/.../2.json`), rename manual mengunci nama agar tidak ditimpa auto-name login cepat.
- **UI:** layar sesi menjadi WebView layar penuh edge-to-edge dengan satu tombol kembali melayang; menu long-press Beranda pada baris & lingkaran avatar akun (Sematkan/Lepas Sematan, Ubah Nama, Hapus Akun, Batal); routing terpadu `ACTIVE → ChatScreen`, lainnya → `LoginScreen` (relogin otomatis).

**Verifikasi emulator (build debug dipasang in-place dengan `adb install -r -t`; data, profil WebView, dan sesi akun nyata `Muse` dipertahankan; tidak ada pesan terkirim, tidak ada aksi Izinkan/Tolak, tidak ada logout; preferensi akhir: Notifikasi OFF, bahasa Indonesia, tema gelap, `font_scale` 1.0)**
1. **Notifikasi & izin** — dialog sistem `Allow Muse Multi to send you notifications?` muncul saat sakelar `Notifikasi Pesan` dinyalakan (Android 13+); setelah diizinkan pref menjadi on dan `dumpsys activity services` menunjukkan `MuseMonitorService` foreground (`isForeground=true`, `foregroundId=1001`, tipe `0x40000000` `specialUse`); notifikasi monitor berjudul `Muse Multi` + teks `Memantau 1 akun`; kanal `muse_monitor` importance `2` (LOW, suara null, tanpa badge) dan `muse_messages` importance `4` (HIGH, suara default). Toggle OFF menghentikan service dan menghapus semua notifikasi aplikasi (0 aktif). `MY_PACKAGE_REPLACED` memulai ulang service saat pref on. Watcher log aman `accounts=1 eligible=1 foreground=true` dan `subscribed` untuk akun nyata; baseline senyap (tidak ada notifikasi pesan untuk riwayat lama) dan `notifyCursors` tersimpan di DataStore. Bug yang ditemukan & diperbaiki: crash `Can only use lower 16 bits for requestCode` dari launcher izin Compose → permintaan izin dipindah ke `MainActivity.requestNotificationPermission` dengan kode tetap `0x4D01`; `MuseNotifier.updateTitleIfActive` kini mempertahankan `when` asli; posting notifikasi monitor/log service dibuat aman; urutan pencarian akun vs pengosongan `pendingChatAccountId` di deep link diperbaiki.
2. **L2 `NotifierSmokeTest`** — 2/2 lulus di emulator: copy generik, rentang ID, refresh judul saat rename tanpa mengubah `when`, pembatalan, tidak membocorkan `hatch_sess`/isi chat, dan teks monitor mengikuti jumlah akun + bahasa.
3. **Migrasi Room v1→v2** — DB akun nyata di perangkat (v1) termigrasi in-place ke v2 (`nameLocked` default 0) tanpa kehilangan akun/profil; rename uji `Muse` → `Muse Dua` → `Muse` tersimpan dan tampil di Beranda/notifikasi, akun tetap `ACTIVE`; aturan quick-login tidak menimpa nama terkunci diuji di `T-ACC-21b` (L1). `nameLocked` akun nyata tetap `1` setelah uji rename (tidak memengaruhi tampilan atau sesi).
4. **Sesi Muse layar penuh** — tap baris akun, lingkaran avatar, dan hasil Cari membuka `ChatScreen` penuh layar (WebView Muse memenuhi 1080×2400; hanya tombol `Kembali` transparan ±38 dp di kiri atas; tidak ada header native, panel 300 dp, kartu izin, feed, composer, bubble, atau chip token). Tombol `Kembali` dan Back sistem menelusuri riwayat WebView lalu kembali ke Beranda; dari Cari, Back pertama kembali ke Cari dan Back kedua ke Beranda. Deep link `EXTRA_OPEN_ACCOUNT_ID` saat aplikasi hidup (warm) dan setelah `am force-stop` (cold start) membuka `ChatScreen` akun nyata; cold start menampilkan `MainActivity` dalam ±4,7 dtk di emulator, overlay `Kembali` muncul, Back kembali ke Beranda, tanpa `FATAL EXCEPTION`.
5. **Menu long-press Beranda** — tahan lama pada baris akun dan lingkaran avatar membuka sheet `AKUN` → `Muse` → `Sematkan`/`Lepas Sematan` (dinamis), `Ubah Nama`, `Hapus Akun` (merah), `Batal`. Pin menampilkan tag `Disematkan` + toast/`Urungkan` (`Muse disematkan ke atas`); Lepas Sematan mengembalikan urutan (`Muse dilepas dari pin`). Dialog Ubah Nama memvalidasi input kosong (`Nama tidak boleh kosong.`), menyimpan nama valid, dan judul notifikasi aktif mengikuti nama baru (L2). Hapus Akun membuka dialog konfirmasi 1 akun (`Hapus Muse?`, `Batal` / `Hapus 1 Akun`) dan dibatalkan via `Batal` sehingga akun nyata tetap utuh; alur konfirmasi + undo 5 dtk tidak dijalankan pada akun nyata tunggal (tercakup tes undo L1). Long-press hanya dipasang di Beranda; `ChatScreen` tidak memasang handler long-press sehingga gestur tetap milik WebView.
6. **Tampilan & bahasa** — Pengaturan bagian Notifikasi diperiksa dalam EN tema terang (baris `Message Notifications`, `Open Notification Settings` saat izin belum ada) dan ID tema gelap; sheet menu akun & dialog Ubah Nama diperiksa pada `font_scale` 1,3 tanpa teks terpotong/tumpang tindih; `font_scale`, bahasa, dan tema dikembalikan ke 1.0 / Indonesia / gelap.
7. **Tes JVM** — 417 tes `:app` + 11 tes `:tools:publish` = **428 tes lulus, 0 gagal, 0 error, 0 skip**; `assembleDebug` + `assembleDebugAndroidTest` hijau.
8. **L2 gateway live read-only** — `GatewayProbeLiveTest` lulus 1/1 di emulator dengan akun Muse nyata `ACTIVE` (30 Des 2026): handshake Noise, `chat.unread_count`, `sessions.list`, `chat.history`, dan `chat.subscribe` semuanya HTTP 200; subscribe mengalirkan 5 record nyata (event non-pesan) tanpa error; tidak ada cookie/token/isi chat yang dicatat. `NotifierSmokeTest` dijalankan ulang pada hari yang sama dan tetap lulus 2/2.

**Belum diverifikasi untuk v1.0.5-dev**
- Notifikasi pesan masuk nyata end-to-end dari pesan assistant baru yang benar-benar masuk ke akun nyata (baseline senyap, event subscribe, dan unit/instrumented notifier sudah teruji, tetapi tidak ada pesan masuk eksternal selama pengujian); pengetukan notifikasi dari shade sistem (deep link diuji lewat intent `am start` yang setara).
- Popup nyata (mis. login/tautan `target=_blank`) di layar sesi layar penuh untuk memastikan Back menutup popup lebih dulu (logika `SessionWebController.goBack` tidak diubah; jalur ini belum diulang manual).
- Hapus akun + `Urungkan` pada akun nyata (hanya lewat tes L1), rename pada akun quick-login nyata, dan uji TalkBack untuk kontrol baru.
- Tes otomatis Compose UI/ViewModel untuk menu long-press, dialog rename, layar sesi penuh, dan pengaturan notifikasi belum ditulis.

### Implementasi & verifikasi v1.0.6-dev (30 Des 2026, build debug, `muse_api35`)

**Cakupan perubahan**
- **Layar sesi Muse — top bar ringkas + safe area:** `ChatScreen` memakai `Column(fillMaxSize().background(p.bg).windowInsetsPadding(WindowInsets.safeDrawing))`; top bar native ringkas (tombol kembali lingkaran 38 dp + nama tampilan akun) di atas `WebViewSessionHost` (`weight(1f)`). Status bar/cutout di atas, gesture/nav bar di bawah, IME mendorong konten; tidak ada panel 300 dp, kartu izin, feed, composer, bubble, atau chip token.
- **Pratinjau Home selalu realtime:** `ChatEventParser` mengekstrak teks pesan + metadata snippet sesi; `PreviewPicker` memilih teks terlihat terbaru; `AccountWatcher` memancarkan `onPreview` (snippet sesi primer + histori baseline + balasan live/user live + sweep histori) dengan dedupe `SeenIdCache` dan `unreadDelta` hanya untuk balasan yang benar-benar dikirim; `RecordAccountPreviewUseCase` membersihkan/memotong 160 code point, meng-clamp timestamp, menaikkan unread (clamp 9999), dan menandai `previewFromGateway`; `OpenSessionUseCase` mengosongkan unread tanpa menghapus preview; `RefreshActivityUseCase` mempertahankan preview gateway saat snapshot DOM `null`.
- **Notifikasi OFF tetap realtime:** `ForegroundPreviewMonitor` menjalankan watcher read-only selama aplikasi foreground (tanpa `deliver`, daftar akun di-`distinctUntilChanged` agar penulisan preview tidak memicu restart loop); di latar belakang `PreviewSyncJobService` dijadwalkan `PreviewSyncScheduler` lewat platform `JobScheduler` (ID `0x4D5601`, periodik 15 menit, `NETWORK_TYPE_ANY`, persisted) dan hanya berjalan saat `notificationsEnabled=false`; `PreviewSyncer` hanya `GET /api/session/list` (+ fallback `GET /chat/history?limit=5`), read-only, tanpa subscribe/mark_seen/kirim.
- **Room v3:** `accounts.previewFromGateway` + `MIGRATION_2_3` (skema `app/schemas/.../3.json`); preview lama hasil scrape DOM (`0`) boleh diganti snippet gateway bertimestamp lebih lama, lalu urutan timestamp server berlaku.
- **Scraping `.sr-only` dihapus:** `MuseScripts.extractScript` hanya membaca selector preview eksplisit (`[data-testid="last-message"]`, `[data-preview-text]`, `.last-message`); temuan live menunjukkan `.sr-only` mengembalikan teks 4 karakter palsu + `Date.now()` yang menimpa snippet gateway setiap ~5 dtk.
- **Privasi tetap:** notifikasi tetap generik; snippet hanya disimpan lokal di Room; tidak ada cookie/token/ID sesi mentah/isi chat di log; gateway tetap read-only.

**Verifikasi emulator (build debug dipasang in-place dengan `adb install -r -t`; data, profil WebView, dan sesi akun nyata `Muse` dipertahankan; Notifikasi OFF, 0 notifikasi aktif; tidak ada pesan terkirim/aksi situs/logout)**
1. **Top bar & safe area** — `uiautomator dump` saat `ChatScreen` terbuka: tombol `Kembali` + nama `Muse` di top bar (di bawah status bar; WebView bounds `[0,270][1080,2337]` pada layar 1080×2400, di atas gesture inset 63 px), tidak ada panel/kartu/feed/composer/chip token; tombol kembali mengembalikan ke Beranda; `PreviewMonitor` hanya berlangganan sekali untuk akun nyata (tidak loop restart).
2. **Pratinjau Home dari gateway** — Beranda menampilkan snippet 160 karakter (batas tampilan) di baris akun dalam 1 baris + waktu relatif; tidak ada teks fallback `Sesi aktif…`/`Session active…`.
3. **Tidak tertimpa DOM `.sr-only`** — dengan `ChatScreen` terbuka >15 dtk (beberapa siklus poll 1,5 dtk / throttle 5 dtk), metadata Room (`length(previewText), previewAt, unreadCount, previewFromGateway, activityFetchedAt, updatedAt`; hanya angka/panjang, tanpa isi chat) tetap `160|1798565882000|0|1|…` — `previewAt` tetap timestamp server gateway sementara `activityFetchedAt`/`updatedAt` terus maju; kembali ke Beranda tetap snippet 160 karakter.
4. **Migrasi Room v2→v3** — DB akun nyata di perangkat termigrasi in-place ke `user_version=3`; akun tetap `ACTIVE`, `nameLocked=1`, `previewFromGateway=1` setelah refresh pertama.
5. **Job latar belakang** — `dumpsys jobscheduler` menunjukkan job `5068289` (`PreviewSyncJobService`) pending, periodik 15 mnt, persisted, network any saat Notifikasi OFF.
6. **Tes JVM** — 430 tes `:app` + 11 tes `:tools:publish` = **441 tes lulus, 0 gagal, 0 error, 0 skip**; `assembleDebug` + `assembleDebugAndroidTest` hijau.
7. **L2** — `NotifierSmokeTest` 2/2 dan `GatewayProbeLiveTest` 1/1 dijalankan ulang setelah perubahan dan tetap lulus di emulator dengan akun nyata.

**Belum diverifikasi untuk v1.0.6-dev**
- Pesan assistant baru nyata yang masuk saat aplikasi foreground (Notifikasi OFF) atau di latar belakang (job periodik) sehingga snippet Beranda berubah live dan badge unread bertambah 1 — tidak ada pesan masuk eksternal selama pengujian; perilaku ini tercakup tes L0/L1 dan verifikasi metadata baseline/live di atas.
- Eksekusi `PreviewSyncJobService` oleh JobScheduler (job baru terdaftar pending; pemicuan periodik 15 mnt butuh waktu/layanan sistem) dan refresh pratinjau setelah reboot.
- Keyboard IME nyata pada halaman Muse (inset safeDrawing mencakup IME; verifikasi visual belum diulang dengan mengetik di composer Muse).
- Rotasi layar pada `ChatScreen` dan perangkat fisik/OEM.

### Perapian baris Beranda (30 Des 2026, v1.0.7, build debug, `muse_api35`)

- **Waktu rata kanan:** `AccountListRow` dan `GroupListRow` memisahkan klaster kiri (nama + tag + chip token) dari teks waktu, sehingga waktu selalu menempel rapi di tepi kanan kolom teks (sebelumnya dua `weight` berebut ruang dan waktu melayang di tengah).
- **Garis pembatas:** `HomeList` memakai `itemsIndexed` dan menggambar garis 1 dp (`p.line2`) dari tepi kiri kolom teks (86 dp) ke padding kanan 24 dp di antara setiap item akun/grup.
- **Chip token di kanan nama + satuan M/B:** `TokenChip` memakai `TokenFormatter.formatCompact` (`3,99B`/`3.99B`, `482,43M`/`482.43M`, `1.275` di bawah 1 juta; 2 desimal, nol di belakang dibuang, pembulatan setengah ke atas; locale ID koma / EN titik) dan tetap menyimpan teks penuh sebagai `contentDescription`. Di Beranda chip berada tepat di kanan nama akun; badge unread pindah ke ujung kanan baris pratinjau. Grup memakai format ringkas yang sama.
- **Verifikasi:** data uji 6 akun sementara disisipkan ke DB emulator untuk memeriksa perataan waktu, garis pembatas, nama panjang (`Video Motion`), dan badge di tema terang + gelap; DB asli (1 akun `Muse`, unread 6, `previewFromGateway=1`) dipulihkan byte-per-byte dan tema gelap dikembalikan. Tes JVM: **431 `:app` + 11 `:tools:publish` = 442 tes lulus, 0 gagal** (termasuk `T-I18N-03c` compact formatter); `assembleDebug` hijau dan APK debug dipasang in-place (`adb install -r -t`).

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
| `T-SEL-09`, `T-INFO-02`, dan mayoritas `T-UI-*` (ViewModel/screen), termasuk kontrol baru v1.0.5-dev (`T-UI-HOME-16..21`, `T-UI-CHAT-01..12`, `T-UI-SET-20..22`) | Tes Compose UI L1 (`createComposeRule`) + tes ViewModel dengan `SavedStateHandle`; belum ditulis. Perilaku baru v1.0.5-dev terverifikasi lewat unit test L0/L1 + `NotifierSmokeTest` L2 + manual emulator |
| `T-INS-01..18` (isolasi cookie/localStorage/IndexedDB, popup, `deleteProfile`, izin situs, file chooser, unduhan, navigasi, `ClearCache` nyata, `ApkInstaller`+FileProvider, keamanan release, rotasi, back, relaunch, `PermissionResponder` end-to-end) | `app/src/androidTest` sekarang ada tetapi baru berisi `NotifierSmokeTest` (2 lulus) dan `GatewayProbeLiveTest` (probe read-only dengan akun tersimpan); sisa `T-INS-*` masih perlu emulator API 35 + WebView nyata + `MockWebServer`/halaman uji lokal |
| `T-CACHE-I-01..04` | Instrumented, menyusul bersama `T-INS-12` |
| `T-PERF-01` (300 akun + 30 grup, `ObserveHome` < 200 ms / re-emisi < 50 ms) | Benchmark Robolectric L1, belum dibuat |
| Notifikasi pesan nyata end-to-end & interaksi sistem | Butuh pesan assistant baru yang benar-benar masuk ke akun `ACTIVE` (di luar kendali read-only), ketukan notifikasi dari shade, dan pengujian OEM/doze; lihat daftar "Belum diverifikasi untuk v1.0.5-dev" di atas. Untuk v1.0.6-dev: pesan baru nyata saat foreground/background (preview + unread), eksekusi `PreviewSyncJobService` oleh JobScheduler, dan IME nyata di layar sesi |
| `ForegroundPreviewMonitor` / `PreviewSyncJobService` end-to-end | Bagian read-only gateway (sesi + histori) dan penjadwalan job teruji di L0/L1 + verifikasi metadata emulator; siklus hidup process-death/reboot dan pembatalan job saat notifikasi ON belum diuji di perangkat |
| Tes Compose UI/ViewModel `v1.0.6-dev` | Top bar sesi + `WindowInsets.safeDrawing` dan tampilan snippet Beranda belum ditulis sebagai tes Compose UI L1 (terverifikasi lewat `uiautomator dump` manual di emulator) |
| L3 dengan akun Muse (Meta) nyata lainnya | Perlu login manual pengguna di emulator; lihat `docs/SPIKE-REPORT.md` untuk daftar yang belum terbukti |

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

Rilis **v1.0.5** (versionCode 6, notifikasi pesan realtime read-only, sesi Muse layar penuh, menu akun
long-press, 30 Des 2026) terbit lewat `scripts/release.ps1` (commit rilis `3a4af38`, tag `v1.0.5`,
GitHub Release <https://github.com/helgium23/muse-multi/releases/tag/v1.0.5>, Latest, bukan draft/
prerelease): APK SHA-256 `175D35C985EE2DAD87F5AC61B1B3A11CEF7056E894C900005B28D9D4B88FAD49`
(4.941.531 byte), `update.json` SHA-256 `AEECCD3CEACE300D57F90F3F73FF10A49672D9222F127437638A129042989C1E`
(1.065 byte, `versionCode=6`, `versionName=1.0.5`, `minSupportedVersionCode=1`, `mandatory=false`,
`apkUrl` ke tag `v1.0.5`, 5 changelog). Pipeline menjalankan ulang 428 tes JVM (0 gagal), build release
R8 bertanda tangan keystore rilis (`apksigner` v2 valid, sertifikat SHA-256 `99b83dbf...a692f`),
`publish sign` + `publish verify` OK. Aset `latest/download/update.json` dan `download/v1.0.5/app-release.apk`
diunduh ulang dari GitHub: ukuran & SHA-256 sama dengan arsip lokal `dist/v1.0.5/`, verifikasi manifest
terhadap APK hasil unduhan OK, dan API releases/latest menunjuk `v1.0.5`. Update online dari perangkat
belum diuji ulang untuk v1.0.5 (emulator dipertahankan memakai build debug berisi sesi nyata).

Rilis **v1.0.6** (versionCode 7, top bar ringkas + safe area layar sesi Muse, pratinjau Home selalu
realtime, 30 Des 2026) terbit lewat `scripts/release.ps1` (commit rilis `52ceea5`, tag `v1.0.6`,
GitHub Release <https://github.com/helgium23/muse-multi/releases/tag/v1.0.6>, Latest, bukan draft/
prerelease): APK SHA-256 `FF27A72C78793EED6F7CBFA0314F3C18DDFAB6FF81FB3A87EBCD697B3F573F89`
(4.941.599 byte), `update.json` SHA-256 `50E35AFF822725DAE85FBC1D57D7E7B6E2D560E2470BB30EC62E3121E129E1B9`
(1.141 byte, `versionCode=7`, `versionName=1.0.6`, `minSupportedVersionCode=1`, `mandatory=false`,
`apkUrl` ke tag `v1.0.6`, 5 changelog). Pipeline menjalankan ulang tes JVM (430 `:app` + 11
`:tools:publish` = 441 tes, 0 gagal; Gradle `UP-TO-DATE` karena suite yang sama sudah hijau sebelum
commit fitur), build release R8 bertanda tangan keystore rilis (`apksigner` v2 valid, sertifikat
SHA-256 `99b83dbf...a692f`), `publish sign` + `publish verify` OK. Aset `latest/download/update.json`
dan `download/v1.0.6/app-release.apk` diunduh ulang dari GitHub: ukuran & SHA-256 sama dengan arsip
lokal `dist/v1.0.6/`, verifikasi manifest terhadap APK hasil unduhan OK (`versionCode=7`,
`versionName=1.0.6`), dan API releases/latest menunjuk `v1.0.6` (aset `app-release.apk` 4.941.599 B +
`update.json` 1.141 B, bukan draft/prerelease). Update online dari perangkat belum diuji ulang untuk
v1.0.6 (emulator dipertahankan memakai build debug berisi sesi nyata).

Rilis **v1.0.7** (versionCode 8, perapian baris Beranda: waktu rata kanan, garis pembatas, chip
token ringkas M/B di kanan nama, 30 Des 2026) terbit lewat `scripts/release.ps1` (commit rilis
`abe53ae`, tag `v1.0.7`, GitHub Release
<https://github.com/helgium23/muse-multi/releases/tag/v1.0.7>, Latest, bukan draft/prerelease): APK
SHA-256 `AAF14216925648EA319350ADF43ACB1397174031D894F387F94DAD8C1B43746E` (4.957.983 byte),
`update.json` SHA-256 `1113181A0C539CD40ACBC1D4049EF91A06540ABDC4253B51E80B15F6B17CF4D5` (997 byte,
`versionCode=8`, `versionName=1.0.7`, `minSupportedVersionCode=1`, `mandatory=false`, `apkUrl` ke tag
`v1.0.7`, 5 changelog). Pipeline menjalankan ulang tes JVM (431 `:app` + 11 `:tools:publish` = 442 tes,
0 gagal), build release R8 bertanda tangan keystore rilis (`apksigner` v2 valid, sertifikat SHA-256
`99b83dbf...a692f`), `publish sign` + `publish verify` OK. Aset `latest/download/update.json` dan
`download/v1.0.7/app-release.apk` diunduh ulang dari GitHub: ukuran & SHA-256 sama dengan arsip lokal
`dist/v1.0.7/`, verifikasi manifest terhadap APK hasil unduhan OK (`versionCode=8`,
`versionName=1.0.7`), dan API releases/latest menunjuk `v1.0.7` (aset `app-release.apk` 4.957.983 B +
`update.json` 997 B, bukan draft/prerelease). Update online dari perangkat belum diuji ulang untuk
v1.0.7 (emulator dipertahankan memakai build debug berisi sesi nyata).
