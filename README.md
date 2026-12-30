# Muse Multi

Aplikasi Android untuk mengelola beberapa akun [Muse](https://muse.ai/) dari satu aplikasi. Setiap akun
memiliki profil WebView sendiri (cookie, localStorage, IndexedDB, cache terisolasi), login dilakukan di
situs resmi `muse.ai` (aplikasi tidak pernah menyimpan kata sandi), dan pembaruan APK berjalan online
dengan manifest bertanda tangan Ed25519.

- **Application ID:** `id.musemulti.app`
- **Repo GitHub (publik):** <https://github.com/helgium23/muse-multi> · **Rilis terbaru:** <https://github.com/helgium23/muse-multi/releases/latest>
- **Rilis:** `1.0.0` (`versionCode 1`) → `1.0.1` (`2`) → `1.0.2` (`3`) → `1.0.3` (`4`, saldo token realtime) → `1.0.4` (`5`, perbaikan audit UI/tombol/fungsi) → `1.0.5` (`6`, notifikasi realtime read-only, sesi Muse layar penuh, menu akun long-press) → `1.0.6` (`7`, top bar ringkas + safe area layar sesi, pratinjau Home selalu realtime) → `1.0.7` (`8`, waktu rata kanan, garis pembatas, chip token ringkas M/B di kanan nama)
- **Android:** minSdk 26, compileSdk/targetSdk 35
- **Bahasa UI:** Indonesia dan Inggris (berganti langsung di Pengaturan)
- **Spesifikasi lengkap:** [`PLAN-BACKEND.md`](PLAN-BACKEND.md) (§0–§10) dan [`PLAN.md`](PLAN.md)

## Fitur

- **Multi akun & profil terisolasi** — `ProfileStore` / `WebViewCompat.setProfile` (AndroidX WebKit
  `MULTI_PROFILE`), tiap akun punya nama profil tetap `muse_<accountId>`. Jika WebView perangkat tidak
  mendukung multi-profil, aplikasi menampilkan layar "Perbarui Android System WebView".
- **Login di situs resmi** — WebView membuka `https://muse.ai/`; tidak ada form kata sandi buatan
  aplikasi, tidak ada `addJavascriptInterface`, tidak ada pembacaan kredensial. Login sekali per akun;
  sesi berikutnya memakai cookie profil tersebut.
- **Beranda** — daftar akun dan grup, garis pembatas antarbaris, chip token ringkas (`M`/`B`) di
  kanan nama, lingkaran status, badge belum dibaca, pratinjau
  (izin tertunda → pesan belum dibaca → aktivitas terakhir), pencarian, mode Tandai (pilih banyak akun
  untuk pin/pindah/hapus), dan menu **long-press** pada baris/lingkaran akun (Sematkan/Lepas Sematan,
  Ubah Nama, Hapus Akun dengan konfirmasi; undo 5 dtk). Waktu relatif selalu rata kanan di baris nama.
- **Grup** — buat grup, tambah/keluarkan anggota, hapus grup; anggota tetap punya urutan dan pin sendiri.
- **Undo global 5 detik** — satu slot undo untuk aksi hapus akun, pin/unpin, pindah akun, buat grup,
  tambah anggota, dan hapus grup; aksi dipanggil lewat `ActionGate` agar konsisten.
- **Sesi Muse layar penuh** — tap akun `ACTIVE` di Beranda/Cari/anggota Grup membuka WebView `muse.ai`
  dengan top bar native ringkas (tombol kembali + nama akun) di atas WebView; seluruh layar memakai
  `WindowInsets.safeDrawing` sehingga WebView berada di bawah status bar/cutout dan di atas gesture/nav
  bar serta aman terhadap keyboard. Back sistem menutup popup/menelusuri riwayat WebView lebih dulu lalu
  kembali ke asal. Akun non-`ACTIVE` diarahkan ke login resmi (relogin). Izin, chat, dan semua interaksi
  Muse dilakukan langsung di halaman Muse (tidak ada kartu izin, feed, composer, panel 300 dp, atau chip
  token native di layar sesi).
- **Pratinjau pesan terakhir selalu realtime** — Beranda menampilkan snippet pesan terakhir/baru (1 baris,
  ellipsis) + waktu relatif dari gateway Muse read-only, bukan teks fallback, bahkan saat Notifikasi Pesan
  OFF: selama aplikasi foreground `ForegroundPreviewMonitor` berlangganan read-only; di latar belakang
  `PreviewSyncJobService` (JobScheduler periodik 15 menit, persisted, network-bound) menyegarkan snippet.
  Badge unread lokal bertambah untuk balasan asisten yang terkirim dan dibersihkan saat sesi dibuka.
  Snippet hanya disimpan lokal di Room (`previewFromGateway`, Room v3) dan tidak pernah masuk notifikasi
  atau log. Scraping `.sr-only` yang menimpa snippet dengan teks palsu dihapus.
- **Notifikasi pesan realtime (opsional, read-only)** — di Pengaturan, izin `POST_NOTIFICATIONS` Android
  13+ diminta saat sakelar Notifikasi dinyalakan. FGS monitor memantau semua akun `ACTIVE` lewat gateway
  Muse read-only (cookie profil hanya ke memori), satu notifikasi per akun dengan judul nama tampilan
  dan isi generik; riwayat lama di-baseline senyap; tap notifikasi membuka sesi akun. Tidak pernah
  memanggil `mark_seen`, mengirim pesan, atau mengubah akun. Tersedia baris Setelan Notifikasi dan
  Optimasi Baterai; service dimulai ulang setelah reboot/update aplikasi.
- **Ubah nama terkunci** — nama akun yang diubah manual (`nameLocked`, Room v2) tidak ditimpa otomatis
  oleh login cepat. Room v3 menambahkan `previewFromGateway` agar urutan timestamp pratinjau gateway
  konsisten dan pratinjau lama hasil scrape DOM dapat diganti otomatis.
- **Saldo token realtime** — chip token ringkas tampil di kanan nama akun Beranda dan ringkasan Grup
  dengan satuan `M`/`B` (mis. `⚡ 3,99B` / `⚡ 482,43M`; di bawah 1 juta tetap dikelompokkan, mis.
  `1.275`; teks aksesibilitas tetap saldo penuh `3.992.955.550 token`). Saldo dibaca dari server action langganan Muse (`fetchSubscriptionAction`) lewat `fetch`
  same-origin di WebView sesi yang sedang terlihat (cookie tidak pernah disalin keluar), dikonversi
  `25 × unit top-up`, diperbarui tiap ~5–6 dtk selama layar sesi layar penuh terbuka; nilai terakhir
  tetap tersimpan saat layar ditinggalkan atau permintaan gagal. Bila Muse deploy ulang dan action id
  berubah, id baru dicari dari chunk JS yang sudah dimuat.
- **Pengaturan** — notifikasi pesan (sakelar, izin, setelan notifikasi, optimasi baterai), tampilkan
  lingkaran, tema gelap, bahasa Indonesia/English, cek pembaruan otomatis (switch, maks. 1×/24 jam),
  bersihkan cache (tanpa menyentuh cookie/sesi dan APK di `cacheDir/updates/`), kelola akun & grup, Kunci
  Aplikasi (PIN 6 digit + biometrik opsional, Ubah PIN, timeout {0, 60, 300, 900} detik).
- **Pembaruan online** — manifest `update.json` bertanda tangan Ed25519; unduh APK, verifikasi SHA-256
  dan ukuran, lalu pasang lewat FileProvider (`ACTION_VIEW`). Mendukung update wajib, changelog, dan
  batas `minSupportedVersionCode`.
- **Layar lain** — Cari, Tentang, Panduan Login, progres/kesalahan pembaruan, dan kartu update wajib.

## Prasyarat build

- **JDK 21** (dipakai toolchain `:tools:publish`; aplikasi menargetkan bytecode 17). Set `JAVA_HOME`,
  mis. `C:\Users\helgi\.jdks\jbr-21.0.11`.
- **Android SDK** dengan `platforms;android-35` dan `build-tools` (AGP 8.7.3). Path SDK ada di
  `local.properties` (tidak di-commit).
- **Gradle wrapper 8.9** sudah disertakan (`gradlew.bat` / `gradlew`), tidak perlu instal Gradle manual.
- **Emulator/HP** Android 26+; target pengujian: AVD `muse_api35` (API 35, x86_64) dengan Android
  System WebView yang mendukung `MULTI_PROFILE`.

## Build & jalankan

```powershell
# Debug APK (dipakai untuk pengujian emulator/HP)
.\gradlew.bat :app:assembleDebug
# hasil: app\build\outputs\apk\debug\app-debug.apk

# Install ke emulator/HP yang terhubung
adb install -r app\build\outputs\apk\debug\app-debug.apk

# Release APK bertanda tangan (memakai kunci di kunci/keystore.properties; tanpa folder kunci/ -> unsigned)
.\gradlew.bat :app:assembleRelease
# hasil: app\build\outputs\apk\release\app-release.apk (~4,9 MB, R8 + shrink resources, ditandatangani keystore rilis)
```

Debug build mengaktifkan `TEST_HOSTS_ENABLED=true` (hanya untuk host loopback/`10.0.2.2` pada
MockWebServer staging). Release build mematikan flag tersebut.

## Menjalankan tes

```powershell
# Semua tes JVM (L0 + L1 Robolectric) untuk app dan tool publish
.\gradlew.bat :app:testDebugUnitTest :tools:publish:test --console=plain

# Satu kelas / satu pola
.\gradlew.bat :app:testDebugUnitTest --tests "id.musemulti.app.domain.*"
.\gradlew.bat :tools:publish:test --tests "id.musemulti.publish.PublisherTest"
```

Status terakhir: **431 tes `:app` + 11 tes `:tools:publish` = 442 tes lulus, 0 gagal** (30 Des 2026,
v1.0.7). L2 di emulator: `NotifierSmokeTest` 2/2 + `GatewayProbeLiveTest` 1/1 lulus. Audit UI,
tombol, dan fungsi (29 Des 2026) memperbaiki sejumlah temuan (state updater, validasi per-field, undo
`isNew`, retry login, tombol sibuk, aksesibilitas); rincian di [`docs/TESTING.md`](docs/TESTING.md). Rincian per kelas,
pemetaan ID tes ke `PLAN-BACKEND.md`, batasan, dan rencana L2/L3 ada di [`docs/TESTING.md`](docs/TESTING.md).

`androidTest` (L2 instrumented) saat ini berisi `NotifierSmokeTest` (2/2) dan `GatewayProbeLiveTest`
(1/1, butuh akun nyata tersimpan); tes Compose UI/ViewModel otomatis dan sisa `T-INS-*` belum ditulis,
sehingga pengujian emulator lainnya masih manual (lihat `docs/TESTING.md` dan `docs/SPIKE-REPORT.md`).

## Struktur proyek

```
app/                         Aplikasi Android (Kotlin, Jetpack Compose, Room, DataStore)
  src/main/java/id/musemulti/app/
    core/                    AppResult/AppError, UiText, format teks & waktu, platform
    data/                    ActionGate, PurgeExecutor, Room (AppDatabase/Daos/Entities), DataStore
    domain/                  Model, use case akun/grup/pengaturan, undo, kunci aplikasi
    session/                 WebViewProfileEngine, SessionWebController, bridge izin/chat, skrip, parser
    update/                  Ed25519, ManifestVerifier, fetcher/downloader, ApkInstaller, UpdateManager
    ui/                      Compose: home, settings, search, mark, group, login, chat, lock, misc
    AppContainer.kt          Manual DI (app-scoped)
  src/test/                  Tes L0 JVM + L1 Robolectric (lihat docs/TESTING.md)
  schemas/                   Skema Room hasil ekspor KSP
tools/publish/               CLI rilis (Kotlin/JVM): keygen, sign, verify manifest Ed25519
scripts/release.ps1          Rilis satu perintah: bump versi, tes, build APK bertanda tangan, sign manifest, GitHub Release
kunci/                       (lokal, tidak di-commit) keystore APK + kunci update Ed25519 + keystore.properties
design/                      Sumber desain v1.2 (FigCraft) + prototipe HTML (simulasi, bukan app)
docs/                        TESTING.md, RELEASE.md, SPIKE-REPORT.md, screens/ (tangkapan layar smoke)
PLAN.md, PLAN-BACKEND.md     Spesifikasi desain & backend (sumber kebenaran)
```

## Arsitektur singkat

- **Manual DI** — `AppContainer` membuat seluruh dependensi sekali per proses. `MuseMultiApp` memanggil
  `runStartup()`: `PurgeExecutor.onColdStart()` (dijaga `StartupGate`) → `AppLockManager.initialize()` →
  `ready` → `UpdateManager.onAppStartup()` + `onColdStart()`. Layar sesi menunggu `StartupGate` sebelum
  menyentuh profil WebView.
- **Penyimpanan** — Room (`accounts`, `groups`, `group_members`, `pending_permissions`, `pending_purges`)
  untuk data akun/grup/izin; DataStore Preferences untuk preferensi, lock, dan status update. Data
  sensitif (kredensial) tidak pernah disimpan aplikasi; cookie/sesi tinggal di profil WebView.
- **Konsistensi** — semua aksi yang mengubah urutan/pin/grup lewat `ActionGate` (Mutex). `UndoManager`
  menyimpan satu `UndoOffer` (TTL 5.000 ms) berisi snapshot + `undoAction` + `finish`.
- **Sesi & WebView** — `ProfileEngine` abstrak dengan implementasi `WebViewProfileEngine`
  (`ProfileStore`, `MULTI_PROFILE`, `DELETE_BROWSING_DATA`) dan fake untuk tes. `SessionWebController`
  mengatur WebView utama + popup, kebijakan navigasi (`NavigationPolicy`), UA Chrome mobile (tanpa `; wv`),
  izin situs, file chooser, dan penerusan unduhan situs ke browser eksternal. `SessionStateDetector`
  (state machine login) dan `ActivityPoller` mengekstrak aktivitas lewat skrip versi
  (`MuseSelectors.VERSION`). `UsagePoller` + `UsageScripts` + `UsagePayloadParser` membaca saldo token
  dari server action `fetchSubscriptionAction` di WebView yang sama, `RefreshUsageUseCase` menyimpannya
  sebagai `Long?`, dan `UsageActionIdStore` menyimpan id hasil penemuan ulang saat Muse deploy ulang.
- **Pembersihan** — `PurgeExecutor` menghapus profil lewat `ProfileStore.deleteProfile`; profil yang masih
  terpakai di proses ini ditahan di `pending_purges` dan dicoba lagi saat cold start berikutnya.
- **Updater** — `ManifestFetcher` (HTTPS saja, host allowlist, redirect manual maks. 3, batas 24 KB) →
  `ManifestVerifier` (envelope `schema/payload/signature`, Ed25519 BouncyCastle, validasi field, URL APK,
  hash) → `ApkDownloader` (`.part` → rename) → verifikasi SHA-256 + ukuran → `ApkInstaller` via
  FileProvider. Status FSM ada di `UpdateManager` (`Idle/Checking/Available/Downloading/Verifying/
  ReadyToInstall/AwaitingInstallPermission/Installing/UpToDate/Failed`).
- **Tool rilis** — `:tools:publish` (`Publisher` + `Main.kt`) berbagi format envelope yang sama dengan
  verifier di aplikasi; tes `T-PUB-07` membuktikan envelope buatan CLI lolos `ManifestVerifier` aplikasi.

## Pembaruan & rilis

Repo GitHub publik aktif: **<https://github.com/helgium23/muse-multi>**. Aplikasi membaca manifest dari
`https://github.com/helgium23/muse-multi/releases/latest/download/update.json`; kunci publik Ed25519
sudah tertanam di `BuildConfig.UPDATE_PUBLIC_KEY`. APK dan `update.json` selalu diunggah sebagai aset
GitHub Release (rilis ditandai **Latest**).

Semua kunci rahasia ada di folder lokal `kunci/` (masuk `.gitignore`, **tidak** ikut ke GitHub):

- `muse-multi-release.jks` + `keystore.properties` — keystore penanda tangan APK (dibaca
  `app/build.gradle.kts` lewat `signingConfigs`; tanpa folder ini build release tetap jalan tetapi unsigned).
- `muse-update-private.key` / `muse-update-public.key` — kunci penanda tangan `update.json`.
- Lihat `kunci/README-KUNCI.md` — **backup folder `kunci/` ke media offline**.

Rilis berikutnya cukup satu perintah (versionCode naik otomatis, tes dijalankan, APK release dibangun &
ditandatangani, manifest ditandatangani + diverifikasi, commit + push, GitHub Release + aset dibuat):

```powershell
.\scripts\release.ps1 -VersionName 1.1.0 -Changelog "Fitur baru A", "Perbaikan B" `
  -Notes "Ringkasan rilis" -MinSupported 1
# opsional: -Mandatory (update wajib), -VersionCode N, -SkipTests, -DryRun
```

Skrip menolak jalan bila working tree kotor atau tag/release sudah ada. Hasil lokal diarsipkan di
`dist/v<versi>/`. Detail manual, rollback, dan staging ada di [`docs/RELEASE.md`](docs/RELEASE.md).

Perilaku di aplikasi: cek otomatis saat cold start maks. 1×/24 jam; update non-wajib muncul sebagai
kartu di **Pengaturan** (Unduh → Pasang), update wajib (`-Mandatory` atau `-MinSupported` lebih besar
dari versionCode terpasang) memunculkan sheet yang tidak bisa ditutup. `TEST_HOSTS_ENABLED` hanya `true`
di build debug.

## Keamanan & privasi

- Tidak menyimpan kata sandi Muse; login sepenuhnya di WebView `muse.ai`.
- Tidak ada `addJavascriptInterface`; interaksi halaman memakai `evaluateJavascript` dengan skrip yang
  meng-escape parameter (`CSS.escape`, JSON encoding) dan memvalidasi id.
- `usesCleartextTraffic=false`, network security config hanya trust anchor sistem, `allowBackup=false`,
  aturan ekstraksi data meng-exclude semua domain.
- PIN App Lock di-hash PBKDF2-HMAC-SHA256 (120.000 iterasi, salt 16 byte, 256-bit) dan disimpan di
  DataStore; lockout 30 detik setelah 5 percobaan salah. Kata sandi/ PIN tidak pernah dilog.
- Log (`SafeLog`) hanya aktif di build debug dan tidak memuat data sensitif.
- Kunci privat update dan keystore rilis tersimpan di folder lokal `kunci/` dan tidak di-commit (lihat `.gitignore`).

## Status implementasi

| Tahap | Status |
|---|---|
| B0 Spyke & persiapan emulator | Selesai untuk emulator (`muse_api35`, WebView 124.0.6367.219, `MULTI_PROFILE` didukung); DOM `muse.ai` nyata terverifikasi 29 Des 2026 untuk shell "hatch" → selector v2 (lihat `docs/SPIKE-REPORT.md` §4) |
| B1–B5 | Selesai: scaffold, backend, engine sesi, updater, UI lengkap; build & smoke test emulator lulus |
| B6 Tes L0/L1 + tool publish | Selesai: 442 tes lulus (431 `:app` + 11 `:tools:publish`), termasuk gateway Noise, parser/watcher notifikasi, `nameLocked`, `previewFromGateway`/`RecordAccountPreview`/`PreviewSyncScheduler`, `TokenFormatter.formatCompact` M/B; L2 `NotifierSmokeTest` 2/2 + `GatewayProbeLiveTest` 1/1 lulus di emulator dengan akun Muse nyata; sisa `T-INS-*`, tes Compose UI, `T-PERF-01` belum |
| B7 Rilis | Sebagian: repo GitHub publik <https://github.com/helgium23/muse-multi>, keystore rilis + kunci update (folder `kunci/`), signingConfig, URL & kunci publik update, skrip rilis, GitHub Releases (v1.0.0 baseline, v1.0.1, v1.0.2, v1.0.3 saldo token realtime, v1.0.4 perbaikan audit UI/tombol/fungsi, v1.0.5 notifikasi realtime read-only + sesi Muse layar penuh + menu akun long-press, v1.0.6 top bar ringkas + safe area layar sesi + pratinjau Home selalu realtime, v1.0.7 perapian baris Beranda: waktu rata kanan + garis pembatas + chip token ringkas M/B di kanan nama), update online v1.0.0 → v1.0.1 terbukti di emulator (cek otomatis, unduh, verifikasi, izin, pasang), dan DOM akun Muse nyata terverifikasi (deteksi login, ekstraksi pratinjau, saldo token realtime, kontrak skrip izin/komposer). Belum: notifikasi pesan masuk nyata end-to-end, pengiriman chat nyata, login Meta popup/SSO, staging OEM, sisa L2 `T-INS-*`/`T-CACHE-I-*`, tes Compose UI, pemasangan OTA v1.0.7 di emulator |

Riwayat git ada di branch `main` (repo publik di atas); folder `kunci/` dan `dist/` tidak di-commit.

## Dokumentasi

- [`PLAN-BACKEND.md`](PLAN-BACKEND.md) — arsitektur, skema DB, kontrak use case, matriks tes, milestone.
- [`PLAN.md`](PLAN.md) — rencana produk & desain.
- [`design/README.md`](design/README.md) — spesifikasi desain v1.2 (FigCraft) dan prototipe.
- [`docs/TESTING.md`](docs/TESTING.md) — strategi & status pengujian, pemetaan ID, fixture, batasan.
- [`docs/RELEASE.md`](docs/RELEASE.md) — signing, kunci update, CLI publish, GitHub Releases, rollback.
- [`docs/SPIKE-REPORT.md`](docs/SPIKE-REPORT.md) — hasil B0, keputusan teknis, temuan smoke test, risiko.
- `docs/screens/` — tangkapan layar manual dari emulator saat smoke test (ID/EN, tema terang/gelap).
