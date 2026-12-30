# Rencana Backend & Pengujian Mendalam — Muse Multi

> Status: **acuan implementasi & pengujian — diperbarui 30 Desember 2026 untuk v1.0.7-dev** (rilis terakhir: v1.0.6, versionCode 7). Dokumen ini melengkapi `PLAN.md` (§4–§8 dan §11.4) dan menjadi acuan kerja untuk seluruh lapisan non-UI ("backend") aplikasi Android Muse Multi beserta pengujian setiap fungsi dan tombol.
> Tanggal awal: 29 Desember 2026 · Lokasi proyek: `G:\Muse apk`
> **Keputusan pengguna (29 Des 2026):** perangkat uji = **emulator** di PC ini · hosting update = **GitHub Releases** · default §10.3 disetujui (Kunci Aplikasi P1, minSdk 26, Back di Login = batal, lokalisasi semua layar, layar tambahan dibuat di B5, unduhan ber-kredensial via browser eksternal).
> Isi: §0–§5 (arsitektur, model data, use case, engine WebView Multi-Profile, updater & tooling rilis) · §6 kontrak alur/tiket login/undo/chat/kartu pembaruan · §7 strategi & ID uji backend + checklist manual · §8 matriks kontrol → backend → tes · §9 tahap B0–B7 · §10 keputusan, risiko, konfirmasi pengguna (29 Des 2026), DoD.
> **Tambahan v1.0.5-dev (30 Des 2026):** notifikasi perangkat realtime untuk semua akun Muse tersimpan lewat foreground service `specialUse` + gateway Noise read-only (§3.7); sesi Muse layar penuh tanpa panel/kartu/composer native (§6.5, §8.7); menu long-press Beranda untuk Sematkan/Lepas Sematan, Ubah Nama, Hapus Akun (§6.8, §8.2); deep link notifikasi → sesi akun; Room v2 (`accounts.nameLocked`, migrasi `1→2`); DataStore `notificationsEnabled` + `notifyCursors`; routing terpadu `ACTIVE → sesi penuh`, lainnya → login resmi (§6.8).
> **Tambahan v1.0.6-dev (30 Des 2026):** perbaikan dua temuan v1.0.5 — (1) layar sesi Muse memakai **top bar native ringkas** (tombol kembali + nama akun) dengan `WindowInsets.safeDrawing` sehingga WebView berada di bawah status bar/cutout dan di atas gesture/nav bar, keyboard tidak menutupi konten (§6.5, §8.7); (2) pratinjau pesan terakhir di Beranda **selalu realtime**: snippet gateway read-only (daftar sesi + histori) disimpan ke Room lewat `RecordAccountPreviewUseCase`; saat notifikasi OFF tetap diperbarui oleh `ForegroundPreviewMonitor` (hanya selama aplikasi foreground) dan `PreviewSyncJobService` (JobScheduler periodik 15 menit, persisted, network-bound, ID `0x4D5601`) di latar belakang; badge unread lokal bertambah dari balasan asisten yang terkirim dan dibersihkan saat sesi dibuka; Room v3 (`accounts.previewFromGateway`, migrasi `2→3`); scraping `.sr-only` dihapus dari `MuseScripts.extractScript` (§3.7, §3.4, §4.6).
> **Perapian v1.0.7-dev (30 Des 2026):** baris Beranda — waktu relatif selalu rata kanan di baris nama (klaster kiri nama/tag/chip vs waktu dipisah tegas), garis pembatas 1 dp antarbaris (mulai tepi kolom teks 86 dp), chip token pindah ke kanan nama dengan `TokenFormatter.formatCompact` bersatuan `M`/`B` (2 desimal, locale ID/EN; `contentDescription` tetap saldo penuh), badge unread di ujung kanan baris pratinjau.

---

## 0. Ruang Lingkup, Prinsip, dan Asumsi Kerja

### 0.1 Apa yang dimaksud "backend" di sini
Muse Multi adalah aplikasi **offline-first** tanpa server aplikasi. "Backend" yang dimaksud adalah **seluruh lapisan non-UI di dalam APK** ditambah tooling rilis:

| Lapisan | Isi |
|---|---|
| **Data** | Room (SQLite): akun, grup, keanggotaan, izin tertunda, antrean hapus profil; DataStore: seluruh preferensi aplikasi |
| **Domain** | Use case, validasi, aturan urutan Beranda, kebijakan seleksi, undo/redo, perhitungan grup/token/badge |
| **Engine sesi** | Integrasi AndroidX WebKit Multi-Profile (`ProfileStore`, `WebViewCompat.setProfile`), siklus hidup profil, antrean hapus profil, kebijakan navigasi, popup, izin situs, file chooser, unduhan |
| **Ekstraksi Muse** | Deteksi status login, pembacaan token/pesan/izin dari sesi Muse, penerusan aksi Izinkan/Tolak, ringkasan chat |
| **Updater** | Manifest bertanda tangan Ed25519, state machine cek–unduh–verifikasi–pasang, izin "pasang aplikasi tidak dikenal", penjadwalan cek otomatis, snooze/mandatory |
| **Platform** | Hapus cache aman-sesi, info aplikasi, kunci aplikasi (PIN + biometrik, opsional P1), pemformat angka/waktu/bahasa |
| **Tooling rilis** | `tools/publish`: generate kunci, hitung SHA-256, tanda tangani manifest, verifikasi |

**Bukan bagian dokumen ini:** detail visual Compose (mengikuti `design/` v1.2), server hosting (hanya kontrak berkas statis), dan situs Muse itu sendiri.

### 0.2 Asumsi kerja & keputusan yang sudah dikonfirmasi (29 Desember 2026)
1. Muse = **Muse from Meta**, `https://muse.ai/` (dikonfirmasi pengguna: "Ya"). Metode login spesifik belum disebut → semua metode (email/HP + kode/kata sandi, Facebook, Instagram, 2FA) diuji di B0 dan pengguna melakukan login nyata di emulator saat spike.
2. Package `id.musemulti.app`, nama aplikasi "Muse Multi"; **minSdk 26**, target/compile SDK 35 (disetujui; boleh naik ke 36/37 setelah cek AGP).
3. Satu modul Gradle `:app` dengan batas paket ketat (bukan multi-module) — lebih cepat dibangun, tetap mudah dipecah nanti.
4. Library: Kotlin + Coroutines/Flow, Jetpack Compose + Material 3, Navigation Compose, Room, Preferences DataStore, AndroidX WebKit, OkHttp, `kotlinx.serialization`, ViewModel. DI manual lewat `AppContainer` (tanpa Hilt) agar konstruktor mudah diuji. Tanpa WorkManager (cukup timer terproses + pemulihan saat cold start).
5. Bahasa default `id`; tema gelap default mati; baris lingkaran default tampil; jendela Undo **5.000 ms**; cek update otomatis maksimal **1×/24 jam**.
6. Kunci aplikasi (PIN + biometrik) berstatus **P1** (disetujui) — direncanakan penuh dan diuji, dikerjakan setelah fitur inti bila waktu cukup; dapat dinaikkan menjadi wajib v1.0 kapan pun sebelum B5.
7. Hosting update: **GitHub Releases** (repo publik) + `update.json` (dikonfirmasi pengguna, 29 Des 2026); URL repo & kunci publik ditanam di `BuildConfig` saat B4/B7.
8. Perangkat uji: **emulator Android di PC ini** (pilihan pengguna, 29 Des 2026). Kondisi terverifikasi 29 Des 2026: SDK di `C:\Users\helgi\AppData\Local\Android\Sdk` berisi `platforms/android-35`, `android-37.0`, `build-tools/34.0.0`, `36.0.0`, `platform-tools`; **`emulator`, `system-images`, dan `cmdline-tools` belum ada** → dipasang di awal B0 (± 2–3 GB; disk C: > 250 GB bebas; hypervisor terdeteksi; Android Studio terpasang). Semua tes JVM/Robolectric tetap jalan tanpa perangkat; L2 (`T-INS-*`, `T-CACHE-I-*`) dan checklist manual M1–M24 dijalankan di emulator API 35 (HP fisik opsional sebagai verifikasi tambahan bila tersedia).
9. **Notifikasi perangkat realtime & penyederhanaan UI (30 Des 2026, v1.0.5-dev):** semua akun tersimpan berstatus `ACTIVE` dipantau dari foreground service `specialUse` lewat gateway Muse **read-only** (tanpa `chat.mark_seen`, kirim pesan, mutasi akun, atau WebView tersembunyi). Cookie profil dibaca ke memori hanya untuk menukar kredensial gateway dan tidak pernah disimpan/dicatat. Notifikasi per akun: judul = nama tampilan akun (rename memperbarui judul), isi generik; ketuk notifikasi membuka sesi Muse **layar penuh** akun itu (atau alur login resmi bila tidak `ACTIVE`). Mengetuk akun di Beranda/Cari/Grup membuka sesi layar penuh (edge-to-edge, hanya tombol kembali melayang kecil; Back sistem menelusuri riwayat WebView/popup dulu). Tahan lama (long-press) akun/lingkaran **hanya di Beranda** membuka sheet Sematkan/Lepas Sematan, Ubah Nama, Hapus Akun. Panel sesi 300 dp, kartu izin native, feed chat, composer, preview bubble, dan chip token di layar sesi dihapus.
10. **Perbaikan v1.0.6-dev (30 Des 2026):** (a) layar sesi Muse mendapat top bar native ringkas (tombol kembali lingkaran + nama tampilan akun) di atas WebView; seluruh kolom memakai `WindowInsets.safeDrawing` sehingga WebView tidak tertimpa status bar/cutout/gesture bar dan aman terhadap keyboard — panel 300 dp, kartu izin, feed, composer, chip token tetap tidak ada. (b) Beranda menampilkan snippet pesan terakhir/baru secara **selalu realtime**, termasuk saat Notifikasi Pesan OFF: pengguna memilih mekanisme latar belakang meski lebih kompleks/boros baterai. Sumber utama adalah gateway Muse **read-only** (snippet daftar sesi + pesan terakhir histori + event live) yang ditulis ke Room lokal (`previewText` ≤ 160 karakter, `previewAt`); notifikasi tetap generik tanpa isi chat; saat notifikasi OFF, foreground memakai `ForegroundPreviewMonitor` dan latar belakang memakai `PreviewSyncJobService` (JobScheduler periodik 15 menit). Scraping `.sr-only` yang menghasilkan teks palsu dihapus.
11. **Perapian Beranda (30 Des 2026, v1.0.7-dev):** waktu relatif di baris akun/grup rata kanan konsisten; garis pembatas 1 dp di antara item Beranda; chip token pindah ke kanan nama akun dan memakai satuan `M`/`B` (`TokenFormatter.formatCompact`, mis. `3,99B`, `482,43M`, di bawah 1 juta tetap `1.275`; locale ID koma / EN titik), dengan teks saldo penuh untuk aksesibilitas.

### 0.3 Prinsip arsitektur
- **Satu arah:** UI event → ViewModel → UseCase → Repository/Engine → `Flow` state kembali ke UI. UI tidak pernah menyentuh Room, DataStore, `ProfileStore`, atau `WebView` secara langsung.
- **Single source of truth:** Room untuk data akun/grup/aktivitas; DataStore untuk preferensi; `UpdateManager` (app-scoped) untuk state updater.
- **Engine di belakang antarmuka:** `ProfileEngine` dapat diganti fake (JVM) atau adapter GeckoView (cadangan). Domain tidak tahu WebView.
- **Deterministik & dapat diuji:** `Clock`, `IdGenerator`, `DispatcherProvider`, `NetworkMonitor`, dan `EngineSupport` disuntikkan lewat konstruktor; tidak ada `System.currentTimeMillis()` / `UUID.randomUUID()` langsung di domain.
- **Aksi destruktif selalu bisa dibatalkan dalam jendela Undo**, dan pembersihan sesi yang tidak bisa dibatalkan ditunda sampai jendela itu lewat.
- **Tidak menyimpan kredensial Muse.** Login terjadi di halaman resmi di dalam WebView; aplikasi tidak membaca/menyimpan email atau kata sandi.
- **Aksesibilitas data minimal:** hanya field yang ditampilkan di UI yang diekstrak dan disimpan; teks diekstrak dibatasi panjangnya dan dibersihkan.

---

## 1. Arsitektur Backend

### 1.1 Diagram lapisan

```
┌──────────────────────────── UI (Compose) ────────────────────────────┐
│ Beranda · Sheet · Buat Profil · Login · Izin & Chat · Pengaturan ·   │
│ Halaman Grup · Buat Grup · Tandai · Dialog · Sheet Bahasa · Toast   │
└───────────────▲──────────────────────────────────────┬───────────────┘
                │ StateFlow (UiState)                  │ event / action
┌───────────────┴──────────────────────────────────────▼───────────────┐
│ ViewModel per layar (HomeVM, SettingsVM, GroupVM, MarkVM, UpdateVM…)│
└───────────────▲──────────────────────────────────────┬───────────────┘
                │ Flow                                 │ suspend / Result
┌───────────────┴──────────────────────────────────────▼───────────────┐
│ Domain: UseCases · Validators · SelectionPolicy · UndoManager ·      │
│ TokenFormatter · ActivityReducer · UpdateManager (FSM)                │
└───────▲──────────────▲──────────────▲──────────────▲─────────▲───────┘
        │              │              │              │         │
┌───────┴─────┐ ┌──────┴─────┐ ┌──────┴─────┐ ┌──────┴────┐ ┌──┴──────┐
│ Room        │ │ DataStore  │ │ ProfileEngine│ │ Muse      │ │ OkHttp  │
│ (DAO)       │ │ (prefs)    │ │ (WebKit/Fake)│ │ Extractor │ │ Updater │
└─────────────┘ └────────────┘ └──────────────┘ └───────────┘ └─────────┘
```

### 1.2 Struktur paket & berkas utama (rencana)

```
app/src/main/java/id/musemulti/app/
  MuseMultiApp.kt            aplikasi + AppContainer + startup gate (purge cold start)
  MainActivity.kt            host Compose + edge-to-edge
  core/
    AppResult.kt             AppResult<T> (Success/Failure), AppError
    Dispatchers.kt           DispatcherProvider
    Clock.kt                 Clock, IdGenerator
    Formatters.kt            TokenFormatter, RelativeTimeFormatter, CountLabel
    Logger.kt                logging aman (tanpa URL token/cookie)
  data/db/
    AppDatabase.kt           Room DB v2 + migrasi 1→2 + skema ekspor
    entity/AccountEntity.kt, GroupEntity.kt, GroupMemberEntity.kt,
            PendingPermissionEntity.kt, PendingPurgeEntity.kt
    dao/AccountDao.kt, GroupDao.kt, HomeDao.kt, PendingPurgeDao.kt
  data/prefs/
    AppPreferences.kt        model preferensi
    PreferencesRepository.kt DataStore
  data/repository/
    MuseRepository.kt        implementasi Room (transaksi)
    ActivityRepository.kt
    PendingPurgeRepository.kt
  domain/model/              Account, Group, HomeItem, GroupSummary, PermissionRequest,
                             SessionState, ActivitySnapshot, UndoOffer, UpdateInfo…
  domain/validation/         AccountValidator, GroupNameValidator
  domain/usecase/account/    BeginNewAccountUseCase, BeginQuickLoginUseCase,
                             CompleteLoginUseCase, AbandonLoginUseCase, OpenSessionUseCase,
                             UpdateAccountUseCase, DeleteAccountsUseCase,
                             TogglePinForSelectionUseCase, MoveAccountsToGroupUseCase,
                             RefreshActivityUseCase, SearchAccountsUseCase
  domain/usecase/group/      CreateGroupUseCase, AddMembersToGroupUseCase, DeleteGroupUseCase,
                             ObserveGroupDetailUseCase
  domain/usecase/home/       ObserveHomeUseCase
  domain/selection/          SelectionPolicy
  domain/undo/               UndoManager, UndoCommand, undo commands
  domain/update/             UpdateManager, UpdateState, UpdateEvent, UpdateReducer
  session/engine/            ProfileEngine, WebViewProfileEngine, EngineSupport,
                             ProfileSessionTracker, PurgeExecutor, ProfileName
  session/web/               MuseWebViewController, MuseWebViewClient, MuseWebChromeClient,
                             NavigationPolicy, MuseHosts, WebViewConfig, DownloadHandler,
                             PermissionCoordinator, FileChooserCoordinator
  session/muse/              SessionStateDetector, MuseActivityExtractor, ActivityPayloadParser,
                             PermissionResponder, MuseStrings (selector constants v1)
  gateway/                   GatewayConnection.kt (Noise multiplex + unary/subscribe), GatewayProto.kt,
                             MuseControlPlane.kt, MuseNoise.kt, MuseGatewayProbe.kt (v1.0.5-dev; read-only)
  notifications/             ChatEventParser.kt (PollPlanner + parser), AccountWatcher.kt,
                             MuseNotifier.kt, MuseMonitorService.kt (FGS specialUse, MonitorController,
                             MuseBootReceiver) (v1.0.5-dev)
  update/                    UpdateRepository, ManifestFetcher, ManifestVerifier, ManifestModels,
                             ApkDownloader, ApkInstaller, InstallPermissionChecker, UpdateScheduler
  platform/                  CacheCleaner, AppInfo, NetworkMonitor, AppLockManager (P1),
                             PinHasher (P1), LockPolicy (P1), BiometricGate (P1)
  di/                        AppContainer.kt
  ui/                        layar Compose + ViewModel + theme + strings resources
app/src/test/                unit + Robolectric + Compose-Robolectric tests + fixtures
app/src/androidTest/         instrumented (isolasi profil, WebView, installer, persistence)
tools/publish/               CLI rilis (Kotlin/JVM atau Node): keygen, sign, verify
docs/                        PLAN.md, PLAN-BACKEND.md, TESTING.md, RELEASE.md, SPIKE-REPORT.md
```

### 1.3 Kontrak error & hasil
```kotlin
sealed interface AppResult<out T> {
  data class Success<T>(val value: T) : AppResult<T>
  data class Failure(val error: AppError) : AppResult<Nothing>
}
sealed interface AppError {
  data class Validation(val field: Field, val code: ValidationCode) : AppError
  data object NotFound : AppError
  data class Conflict(val reason: ConflictReason) : AppError   // mis. AlreadyInGroup, DuplicateName
  data object EngineUnsupported : AppError
  data object EngineBusy : AppError
  data class Network(val retryable: Boolean) : AppError
  data object Timeout : AppError
  data class UpdateRejected(val reason: RejectReason) : AppError
  data object StorageFull : AppError
  data object PermissionDenied : AppError
  data class Unexpected(val cause: Throwable?) : AppError
}
```
Aturan:
- Semua use case mengembalikan `AppResult`; error tak terduga ditangkap di boundary ViewModel dan dipetakan ke pesan ramah + log aman.
- Operasi mutasi **idempoten**: tap ganda tidak menggandakan akun/grup/toast. ViewModel menonaktifkan tombol selama in-flight; use case memeriksa keadaan (mis. `CompleteLoginUseCase` pada akun yang sudah `ACTIVE` → `Success(NoChange)`).
- Semua transaksi Room berjalan di `Dispatchers.IO`; panggilan WebView/`ProfileStore` di `Dispatchers.Main`; ekstraksi & parsing di IO.

### 1.4 Konkurensi & urutan kejadian
- Semua aksi yang menyentuh urutan/undo dilewatkan ke `ActionGate` (sebuah `Mutex` di `MuseRepository` + `UndoManager`) sehingga **Undo** dan **finalisasi Undo (purge)** tidak pernah balapan. Batas 5.000 ms diuji tepat di tepi.
- `UpdateManager` memakai satu `Mutex` untuk transisi state; event yang tidak valid untuk state saat ini diabaikan (dicatat) tanpa crash.

---

## 2. Model Data

### 2.1 Tabel Room (skema v3)

**`accounts`**
| Kolom | Tipe | Aturan | Catatan |
|---|---|---|---|
| `id` | TEXT PK | UUID v4 | identitas stabil; tidak pernah berubah |
| `name` | TEXT NOT NULL | 1–32 code point setelah normalisasi | nama tampilan buatan pengguna (atau hasil auto-name login cepat) |
| `label` | TEXT NULL | ≤ 48 karakter | catatan opsional (mis. email tersamar) — bukan kredensial |
| `avatarKey` | TEXT NOT NULL | `indigo`,`coral`,`teal`,`violet`,`gold`,`slate` | default `indigo` |
| `profileName` | TEXT NOT NULL UNIQUE | `muse_<uuid>` | dipakai `ProfileStore`; tidak pernah memakai nama tampilan |
| `sessionState` | TEXT NOT NULL | `PENDING_LOGIN` / `ACTIVE` / `NEEDS_LOGIN` | default `PENDING_LOGIN` |
| `tokens` | INTEGER NULL (Long 64-bit) | ≥ 0; NULL = tidak diketahui | sisa token pool top-up Muse (`25 × topupBalance`), bisa miliaran (melebihi `Int.MAX_VALUE`); chip disembunyikan bila NULL |
| `unreadCount` | INTEGER NOT NULL | 0..9999, default 0 | hanya dihitung saat sesi `ACTIVE` |
| `isNew` | INTEGER NOT NULL | 0/1, default 0 | tag `Baru`; dihapus saat sesi dibuka atau aksi berikutnya |
| `previewText` | TEXT NULL | ≤ 160 karakter bersih | ringkasan aktivitas terakhir dari Muse |
| `previewAt` | INTEGER NULL | epoch ms | waktu aktivitas terakhir |
| `activityFetchedAt` | INTEGER NULL | epoch ms | penjaga urutan snapshot (snapshot lebih lama diabaikan) |
| `lastOpenedAt` | INTEGER NULL | epoch ms | diisi saat sesi dibuka |
| `createdAt` / `updatedAt` | INTEGER NOT NULL | epoch ms | |
| `orderIndex` | INTEGER NOT NULL | urut menaik | urutan di antara akun non-pin (lihat §2.2) |
| `pinIndex` | INTEGER NULL | urut menaik; NULL = tidak di-pin | indeks blok pin |
| `nameLocked` | INTEGER NOT NULL | 0/1, default 0 | v2: `1` setelah pengguna mengganti nama akun secara manual; auto-name login cepat tidak pernah menimpa nama saat `1` |
| `previewFromGateway` | INTEGER NOT NULL | 0/1, default 0 | v3: `1` bila `previewText`/`previewAt` berasal dari gateway read-only (timestamp server, dapat dibandingkan antar-update); `0` untuk preview hasil scrape DOM lama yang boleh ditimpa snippet gateway lebih lama |

Index: `profileName` (unique), `pinIndex`, `orderIndex`.

**`groups`**
| Kolom | Tipe | Aturan | Catatan |
|---|---|---|---|
| `id` | TEXT PK | UUID v4 | |
| `name` | TEXT NOT NULL | 1–32 code point | nama grup |
| `nameKey` | TEXT NOT NULL UNIQUE | `trim().lowercase(Locale.ROOT)` | keunikan case-insensitive |
| `createdAt` / `updatedAt` | INTEGER NOT NULL | epoch ms | |
| `orderIndex` | INTEGER NOT NULL | urut menaik | grup baru = `max + 1` |

**`group_members`**
| Kolom | Tipe | Aturan |
|---|---|---|
| `accountId` | TEXT PK, FK `accounts(id)` ON DELETE CASCADE | **PK tunggal = aturan 1 akun = 1 grup** |
| `groupId` | TEXT NOT NULL, FK `groups(id)` ON DELETE CASCADE | index |
| `position` | INTEGER NOT NULL | urutan tampil di Halaman Grup & urutan saat grup dihapus |
| `joinedAt` | INTEGER NOT NULL | epoch ms |

**`pending_permissions`**
| Kolom | Tipe | Aturan |
|---|---|---|
| `id` | TEXT PK | id dari Muse/extractor (hash bila tidak ada) |
| `accountId` | TEXT NOT NULL, FK `accounts(id)` ON DELETE CASCADE | index |
| `action` | TEXT NOT NULL | ≤ 80 karakter (mis. "Mengirim email") |
| `summary` | TEXT NULL | ≤ 80 karakter; ringkasan pendek untuk baris Beranda (mis. "mengirim email ke klien"); fallback = `action` |
| `recipient` | TEXT NULL | ≤ 120 karakter |
| `subject` | TEXT NULL | ≤ 160 karakter |
| `bodyPreview` | TEXT NULL | ≤ 200 karakter |
| `requestedAt` | INTEGER NOT NULL | epoch ms |

**`pending_purges`** (antrean hapus profil engine)
| Kolom | Tipe | Aturan |
|---|---|---|
| `profileName` | TEXT PK | `muse_<uuid>` |
| `accountId` | TEXT NOT NULL | hanya untuk jejak/log |
| `purgeAfter` | INTEGER NOT NULL | epoch ms = waktu aksi + 5.000 ms |
| `createdAt` | INTEGER NOT NULL | |
| `attempts` | INTEGER NOT NULL DEFAULT 0 | |
| `lastError` | TEXT NULL | pesan aman tanpa data sensitif |

Room: `exportSchema = true`, `fallbackToDestructiveMigration` **tidak** dipakai; setiap perubahan skema wajib migrasi + tes migrasi. **v2 (v1.0.5-dev):** `MIGRATION_1_2` menjalankan `ALTER TABLE accounts ADD COLUMN nameLocked INTEGER NOT NULL DEFAULT 0`; skema diekspor ke `app/schemas/id.musemulti.app.data.db.AppDatabase/2.json`; `AppDatabase.create` memasang migrasi tersebut (diverifikasi di emulator dengan data akun nyata v1→v2). **v3 (v1.0.6-dev):** `MIGRATION_2_3` menjalankan `ALTER TABLE accounts ADD COLUMN previewFromGateway INTEGER NOT NULL DEFAULT 0`; skema diekspor ke `.../3.json`; `AppDatabase.create` memasang `MIGRATION_1_2` + `MIGRATION_2_3` (diverifikasi di emulator dengan data akun nyata v2→v3; `PRAGMA user_version=3`, akun tetap `ACTIVE`).

### 2.2 Aturan urutan Beranda (harus identik dengan prototipe v1.2)
`homeItems` = **akun ter-pin** (urut `pinIndex` menaik, akun yang tidak berada di grup) → **grup** (urut `orderIndex` menaik) → **akun lain** (urut `orderIndex` menaik, tidak di-pin, tidak di grup). Baris lingkaran memakai urutan yang sama dan didahului tombol `+`.

Aturan operasi (di dalam satu transaksi Room):
| Operasi | `orderIndex` | `pinIndex` | Catatan |
|---|---|---|---|
| Akun baru (Profil Kosong / Login Akun Muse) | `min(orderIndex) - 1` → muncul paling atas di antara akun non-pin | NULL | prototipe: `add` menaruh akun baru sebelum akun lain |
| Pin akun | tidak berubah | `max(pinIndex) + 1` (ditambahkan di akhir blok pin) | prototipe: `pin([...])` append |
| Lepas pin | tidak berubah | NULL | |
| Pindah akun ke grup | tidak berubah (disimpan untuk Undo) | di-NULL-kan | membership `position = max + 1` |
| Tambah akun yang sudah ada ke grup | idem | idem | idem |
| Buat grup baru | grup: `max(groupOrder) + 1`; akun anggota: `pinIndex = NULL` | — | anggota hilang dari Beranda |
| Hapus grup | anggota (urut `position`) diberi `orderIndex` di depan akun non-pin lain: `min(existing) - k + i`; `pinIndex = NULL` | — | prototipe: `ungroup` menaruh anggota grup di depan |
| Hapus akun | baris dihapus; membership & izin ikut cascade | — | snapshot Undo disimpan di memori |
| Undo apa pun | nilai `orderIndex`/`pinIndex`/membership persis seperti snapshot | | bila grup sudah tidak ada → anggota tak kembali ke grup |

### 2.3 Model domain turunan
- `HomeModel(items, unreadTotal, showCircles, query)`; `unreadTotal` = jumlah `unreadCount` akun `ACTIVE` di Beranda (anggota grup dihitung lewat ringkasan grup; sesi tidak `ACTIVE` tidak dihitung).
- `GroupSummary(id, name, members, memberCount, totalTokens, tokenAccountCount, unreadTotal, hasPendingPermission, previewKind, previewText, timeText)`:
  - `totalTokens = Σ tokens` anggota yang `tokens != null`; `tokenAccountCount` = jumlah anggota dengan token diketahui.
  - `preview` (mengikuti urutan prototipe v1.2): anggota pertama menurut `position` yang punya izin tertunda → anggota pertama yang `unreadCount > 0` → anggota pertama; `previewKind` = `PERMISSION | UNREAD | READ`. `timeText` mengikuti `previewAt` anggota sumber preview (bukan `requestedAt`).
  - `unreadTotal` = Σ `unreadCount` anggota `ACTIVE`.
- `SessionState`: `PENDING_LOGIN` (belum pernah berhasil login), `ACTIVE`, `NEEDS_LOGIN` (pernah aktif lalu logout/kedaluwarsa, atau dibatalkan sebelum login). UI menampilkan titik merah + "Sesi berakhir — masuk lagi untuk lanjut." untuk `NEEDS_LOGIN`/`PENDING_LOGIN`.
- `isNew` dihapus saat: sesi dibuka (`openSession`), atau aksi massal (pindah grup/pin) — bukan saat aplikasi sekadar dibuka.

### 2.4 DataStore (preferensi aplikasi)
| Key | Tipe | Default | Dipakai oleh |
|---|---|---|---|
| `showCircles` | Boolean | `true` | Beranda (sembunyikan baris lingkaran) |
| `darkTheme` | Boolean | `false` | Tema aplikasi |
| `language` | String (`id`/`en`) | `id` | Semua string & format |
| `autoCheckUpdate` | Boolean | `true` | UpdateScheduler |
| `lastUpdateCheckAt` | Long | `0` | throttle 24 jam |
| `dismissedUpdateVersionCode` | Int | `0` | "Nanti" |
| `appLockEnabled` | Boolean | `false` | P1 Kunci Aplikasi |
| `autoLockTimeoutSec` | Int | `60` | P1 (0 = segera, 60, 300, 900) |
| `pinHash` / `pinSalt` | String? | NULL | P1; PBKDF2-HMAC-SHA256 + salt acak 16 B; tidak pernah plaintext |
| `usageActionId` | String? | NULL | internal (bukan `AppPreferences`): id server action `fetchSubscriptionAction` hasil penemuan ulang saat Muse deploy ulang; divalidasi `^[0-9a-f]{40,64}$`; fallback ke konstanta bawaan |
| `notificationsEnabled` | Boolean | `false` | v1.0.5-dev: sakelar "Notifikasi Pesan"; `MuseMonitorService` hanya berjalan bila `true` (dinyalakan setelah izin `POST_NOTIFICATIONS` ada) |
| `notifyCursors` | String (JSON) | kosong | v1.0.5-dev, internal (bukan `AppPreferences`): peta `accountId → { "m" \| "s:<sha256(sessionId).take(16)>" → seq }`; hanya angka urutan, tanpa ID sesi mentah, isi chat, cookie, atau token; JSON rusak → `emptyMap()`; entri akun dihapus saat pruning |

Semua penulisan lewat `PreferencesRepository` (`edit { }` atomik). Nilai tak dikenal/korup → fallback ke default (DataStore corruption handler), dicatat tanpa crash. `notifyCursors` dilindungi `Mutex` tersendiri untuk baca/ubah (`notificationCursors`, `saveNotificationCursors`, `pruneNotificationCursors`) agar beberapa watcher akun tidak saling menimpa; `pruneNotificationCursors(validAccountIds)` menghapus entri akun yang sudah tidak ada dan tidak menulis bila tidak ada perubahan.

### 2.5 Penyimpanan berkas
- `cacheDir/updates/` → APK unduhan (`muse-multi-<versionCode>.apk`), `*.part` saat mengunduh; dibersihkan saat start, setelah verifikasi gagal, atau saat APK sudah terpasang.
- Sesi login → sepenuhnya di data WebView per profil (di luar kendali langsung aplikasi).
- Tidak ada berkas ekspor/impor di v1.0.

---

## 3. Fungsi Backend (Kontrak Use Case & Repository)

Notasi: `→` hasil sukses; `✗` error yang diuji. Semua fungsi `suspend` kecuali disebut `Flow`/murni.

### 3.1 Akun & login

| Fungsi | Masukan → Hasil | Aturan & efek samping | Test ID |
|---|---|---|---|
| `AccountValidator.validateName` (murni) | `(raw, taken)` → `Valid(normalized)` / `Invalid(code)` | trim + rapatkan spasi; 1–32 code point; tolak karakter kontrol/baris baru; unik case-insensitive lintas **akun + grup**; emoji & aksara non-Latin diizinkan | `T-VAL-01…08`, `T-VAL-12` |
| `AccountValidator.validateLabel` (murni) | `raw?` → `Valid(label?)` | ≤ 48 karakter, trim, buang kontrol; boleh kosong | `T-VAL-09…11` |
| `GroupNameValidator.validate` (murni) | `(raw, taken)` → `Valid` / `Invalid` | aturan sama dengan nama akun; unik lintas grup + akun | `T-VAL-13` |
| `BeginNewAccountUseCase` | `(draft, target)` → `LoginTicket(accountId, profileName)` | validasi ulang di backend; insert `accounts` (`sessionState=PENDING_LOGIN`, `orderIndex=min-1`, `isNew=0`) **dan** tiket login di `LoginSessionRegistry` (memori) dalam transaksi; `target` = `Home` / `GroupDraft` (draft grup di memori) / `ExistingGroup(groupId)` (membership baru ditambahkan di `CompleteLogin`, lihat §6.1); **tidak** memanggil engine di sini — profil baru dibuat oleh `WebViewCompat.setProfile` saat layar Login membuka WebView; bila pembuatan profil gagal → `CancelNewAccountUseCase` me-rollback baris & tiket | `T-ACC-01…05` |
| `BeginQuickLoginUseCase` | `()` → `LoginTicket` | untuk sheet "Login Akun Muse": nama sementara unik `Muse`/`Muse N` (angka berikutnya), avatar `indigo`, `sessionState=PENDING_LOGIN`; nama final diisi saat login terdeteksi | `T-ACC-06…08` |
| `CompleteLoginUseCase` | `(accountId, identity: AccountIdentity?)` → `CompleteResult(activated, renamedTo?, placedInGroupId?, groupMissing, undoOffered?)` | idempoten (sudah `ACTIVE` → `Success(NoChange)`); set `sessionState=ACTIVE`, `isNew=1`, `updatedAt`; nama: jika mode QUICK_LOGIN **dan** `accounts.nameLocked == false` → pakai `identity.detectedName` (bersih, 1–32, unik; jika bentrok tambah ` 2`, ` 3`…); jika pengguna sudah mengganti nama manual (`nameLocked=true`) atau memberi nama di form → **jangan** timpa nama pengguna (`renamedTo=null`); `label` diisi `identity.identityHint` hanya bila kosong; target `ExistingGroup(groupId)` → insert membership (posisi terakhir) + `pinIndex=NULL` + `orderIndex` tetap, bila grup sudah hilang → `groupMissing=true` & tetap di Beranda; target `GroupDraft` → tidak menyentuh membership (ViewModel Buat Grup menambah ID dari hasil `CompleteResult`); target Home/QuickLogin → `undoOffered = RemoveNewAccount`; trigger `RefreshActivity`; detail §6.1 | `T-ACC-09…16` |
| `AbandonLoginUseCase` | `(accountId)` | bila masih `PENDING_LOGIN` → set `NEEDS_LOGIN`, `isNew=0`; akun **tetap ada** di Beranda (sesi tidak hilang bila ternyata login setengah jalan) | `T-ACC-17` |
| `OpenSessionUseCase` | `(accountId)` → `SessionRequest(accountId, profileName, startUrl)` | ✗ `NotFound`; ✗ `EngineUnsupported` (dicek layar); set `lastOpenedAt=now`, `isNew=0`, `unreadCount=0` (v1.0.6-dev; preview dipertahankan); **tidak** mengubah `sessionState` (detektor yang menentukan) | `T-ACC-20` |
| `UpdateAccountUseCase` | `(id, name?, label?, avatarKey?)` → `Account` | validasi nama dengan pengecualian diri sendiri; sesi tidak tersentuh; v1.0.5-dev: rename yang benar-benar mengubah nama menetapkan `nameLocked=true` (update label/avatar atau simpan nama yang sama tidak mengubahnya); entry point UI: long-press Beranda → Ubah Nama (§6.8) | `T-ACC-21`, `T-ACC-21b` |
| `SearchAccountsUseCase` (murni) | `(items, query, lang)` → `items` terfilter | case/diakritik-insensitif pada nama akun, label, nama grup, dan nama anggota grup; query kosong = semua | `T-ACC-22…24` |
| `ObserveHomeUseCase` | `(lang, query)` → `Flow<HomeModel>` | gabungan `observeAccounts` + `observeGroups` + `observeMembers` + preferensi `showCircles` + `pending_permissions`; urutan §2.2 | `T-ACC-25…27` |

### 3.2 Aksi massal, grup, dan Undo

| Fungsi | Masukan → Hasil | Aturan & efek samping | Test ID |
|---|---|---|---|
| `SelectionPolicy.compute` (murni) | `(selectedIds, homeAccounts)` → `SelectionState` | `canDelete/canMove = count > 0`; `pinAction = UNPIN` bila **semua** terpilih sudah di-pin, selain itu `PIN`; label mengikuti aksi; ID yang bukan akun Beranda diabaikan | `T-SEL-01…10` |
| `DeleteAccountsUseCase` | `(ids)` → `UndoOffer` | transaksi: snapshot akun + membership + izin + pin/order → hapus baris akun (cascade) → insert `pending_purges(profileName, purgeAfter = now + 5000)`; `UndoManager.offer(UndoCommand.RestoreAccounts(snapshot))`; toast "N akun dihapus" / "Keluarga dihapus" + **Urungkan**. Sesi engine belum disentuh sampai jendela lewat | `T-ACC-30…36`, `T-UND-01…05` |
| `TogglePinForSelectionUseCase` | `(ids)` → `UndoOffer` | snapshot `pinIndex` semua ID; bila semua terpilih pinned → `pinIndex=NULL` untuk semua; selain itu → akun belum pinned mendapat `pinIndex` berurutan mulai `max+1` (akun yang sudah pinned tidak berubah); toast "Keluarga disematkan ke atas" / "… dilepas dari pin" | `T-ACC-37…41` |
| `MoveAccountsToGroupUseCase` | `(ids, groupId)` → `UndoOffer` | ✗ `NotFound` grup; ✗ `Conflict(AlreadyInGroup)` bila ada akun yang sudah di grup (seharusnya tak mungkin dari UI); transaksi snapshot → insert membership (posisi akhir) → `pinIndex=NULL` (orderIndex disimpan) → toast "Keluarga dipindahkan ke Tim Studio" / "2 akun dipindahkan…"; Undo mengembalikan pin/order & menghapus membership (bila grup masih ada) | `T-ACC-42…46` |
| `CreateGroupUseCase` | `(name, memberIds)` → `UndoOffer` | validasi nama; minimal 1 anggota; semua anggota ada & belum di grup; transaksi: insert grup (`orderIndex=max+1`), membership urut `memberIds`, `pinIndex=NULL`; toast "Grup Tim Riset dibuat" + Undo (undo menghapus grup & memulihkan pin/order) | `T-GRP-01…08` |
| `AddMembersToGroupUseCase` | `(groupId, ids)` → `UndoOffer` | hanya akun belum ber-grup; minimal 1 ID; bila ada yang sudah ber-grup → `Conflict(AlreadyInGroup)` atomik tanpa perubahan; transaksi: snapshot pin/order → insert membership posisi terakhir → `pinIndex=NULL`, `isNew=0`; toast "Bisnis ditambahkan ke Tim Studio" / "N akun ditambahkan ke <Grup>"; Undo melepas dari grup & memulihkan pin/order (akun kembali ke Beranda) | `T-GRP-09…13` |
| `DeleteGroupUseCase` | `(groupId)` → `UndoOffer` | snapshot grup + membership + nilai `orderIndex/pinIndex` akun anggota; hapus grup (cascade membership); reassign `orderIndex` anggota ke depan; `pinIndex=NULL`; toast "Grup dihapus · N akun kembali" + Undo (reinsert grup+membership, pulihkan order/pin) | `T-GRP-14…20` |
| `ObserveGroupDetailUseCase` | `(groupId)` → `Flow<GroupDetailModel?>` | null bila grup tidak ada; totals & preview mengikuti §2.3; urutan anggota = `position` | `T-GRP-21…24` |
| `UndoManager` | `offer(cmd, ttl=5000)`, `undo()`, `dismiss()`, `current: StateFlow<UndoOffer?>` | satu slot; offer baru → perintah lama difinalisasi (`onFinalize`); timer memakai `Clock` + coroutine; `undo()` idempoten (kedua kalinya → `false`); semua lewat `ActionGate` | `T-UND-03…04`, `T-UND-07…18` |
| `PurgeExecutor.onColdStart()` | `()` → `Unit` | **startup gate, sebelum WebView/profil apa pun dimuat**: untuk **semua** baris `pending_purges` (tanpa memandang `purgeAfter`, karena snapshot Undo hanya ada di memori dan sudah hilang saat proses mati) → `engine.purgeProfileNow(name)`; sukses/`NOT_FOUND` → hapus baris; `IllegalStateException`/gagal → baris dipertahankan (`attempts+1`, `lastError` aman) dan dicoba lagi pada cold start berikutnya; `StartupGate` menandai selesai agar layar sesi boleh membuka profil. Lihat §4.1 untuk batasan API | `T-PUR-01…07`, `T-PUR-10…12` |
| `PurgeExecutor.runDue()` | `()` | dipanggil saat timer Undo habis; jika profil **belum pernah diinstansiasi** di proses ini → `deleteProfile` langsung; jika sudah → tandai belum bisa dihapus (baris tetap untuk cold start berikutnya) + best-effort wipe cookie/web storage (tanpa menginstansiasi ulang bila belum perlu) | `T-PUR-01…03`, `T-PUR-09`, `T-PUR-12…13` |

### 3.3 Pengaturan, cache, info, dan bahasa

| Fungsi | Masukan → Hasil | Aturan | Test ID |
|---|---|---|---|
| `SetShowCirclesUseCase` / `SetDarkThemeUseCase` / `SetLanguageUseCase` | nilai baru → `Unit` | idempoten; tulis DataStore; UI bereaksi lewat `Flow`; bahasa langsung berlaku untuk seluruh string & format | `T-PREF-01…08` |
| `SetAutoCheckUpdateUseCase` | Boolean | memengaruhi `UpdateScheduler` | `T-PREF-09` |
| `ClearCacheUseCase` | `()` → `CacheClearResult(freedBytes, webViewCacheCleared)` | (1) hapus isi `cacheDir` **kecuali** subfolder `updates/` milik updater (APK/part yang sedang diunduh, siap dipasang, atau gagal tidak pernah disentuh dan tidak dihitung ke `freedBytes`, sehingga tidak perlu `Conflict`); (2) minta engine membersihkan HTTP cache WebView dengan aman (`webViewCacheCleared=false` bila engine tidak mendukung/gagal — bagian file tetap sukses); **tidak boleh** memanggil `WebStorage.deleteAllData` / `deleteBrowsingData` (menghapus cookie = logout) dan tidak menyentuh `databases/`, `filesDir`, DataStore, atau `pending_purges`; test instrumented memastikan cookie & localStorage tetap ada | `T-CACHE-01…08` |
| `AppInfo` | `()` → `AppInfo(versionName, versionCode, packageName)` | dari `PackageManager`/`BuildConfig`; dipakai kartu Tentang & Cek Pembaruan | `T-INFO-01…02` |
| `TokenFormatter.format` (murni) | `(n: Long?, lang)` → `"1.275 token"` (ID) / `"1,275 tokens"` (EN, tunggal `1 token`) | pengelompokan ribuan mengikuti bahasa; `null` → tidak menampilkan chip; menerima nilai miliaran (Long) | `T-I18N-01…04` |
| `TokenFormatter.formatCompact` (murni, v1.0.7-dev) | `(n: Long?, lang)` → `"3,99B"`/`"3.99B"`, `"482,43M"`/`"482.43M"`, `<1 juta` → `"1.275"`/`"1,275"` | dipakai `TokenChip`; pembulatan setengah ke atas 2 desimal, nol di belakang dibuang, `999.999.999 → 1B`; `null` → `null`; locale ID koma / EN titik | `T-I18N-03c` |
| `RelativeTimeFormatter` (murni) | `(instant, now, lang)` → teks | < 1 menit "Baru saja"/"Just now"; kemarin "Kemarin"/"Yesterday"; ≤ 7 hari "N hari lalu"/"N days ago"; lebih → tanggal pendek; jam format `HH.mm` | `T-I18N-06…10` |

### 3.4 Aktivitas Muse (token, pesan, izin, chat)

| Fungsi | Masukan → Hasil | Aturan | Test ID |
|---|---|---|---|
| `ActivityPayloadParser.parse` (murni) | `(jsonRaw)` → `AppResult<ActivitySnapshot>` | validasi skema §4.4; clamp & bersihkan teks; field tak dikenal diabaikan; JSON rusak/versi tak dikenal → `Failure(UpdateRejected/Validation)` dan **tidak** mengubah data lama | `T-EXT-01…12` |
| `RefreshActivityUseCase` | `(accountId, ActivitySnapshot, fetchedAt)` → `Unit` | transaksi: tolak snapshot bila `fetchedAt < accounts.activityFetchedAt` (usang → no-op); update `tokens` hanya bila snapshot membawanya (elemen DOM legacy; `null` di halaman chat live → saldo tersimpan dari `RefreshUsageUseCase` dipertahankan), `unreadCount`, `previewText/At` (v1.0.6-dev: snapshot dengan `preview == null` **mempertahankan** preview tersimpan dari gateway; snapshot dengan preview DOM menulisnya dan menandai `previewFromGateway=false`), `activityFetchedAt`, `sessionState` (sinyal logout dari halaman login → `ACTIVE→NEEDS_LOGIN`; unread→0; izin tertunda dihapus; token & preview disimpan), ganti seluruh `pending_permissions` akun dengan daftar dari snapshot; `isNew` tidak diubah kecuali sesi baru login; tidak pernah menyimpan cookie/URL | `T-EXT-13…17` |
| `RecordAccountPreviewUseCase` (v1.0.6-dev) | `(accountId, text, atMs, unreadDelta=0)` → `AppResult<Unit>` | hanya lewat `ActionGate`; bersihkan dengan `Texts.cleanText` (buang kontrol/bidi, rapatkan spasi) & potong ≤ 160 code point tanpa memecah code point; teks kosong → sukses no-op; akun tidak ada → `NotFound`; hanya menulis bila `sessionState == ACTIVE`; timestamp: `<= 0` → `now`, masa depan > `now + 5 mnt` → di-clamp ke `now`; urutan: bila belum ada teks, atau `previewFromGateway == false` (preview DOM lama), atau `atMs >= previewAt` → teks/timestamp baru dipakai; selain itu teks/timestamp lama dipertahankan; `unreadDelta > 0` menambah `unreadCount` (clamp 0..9999), tidak pernah mengurangi; idempoten bila tidak ada perubahan dan sudah ditandai gateway; menulis `previewFromGateway=true` + `updatedAt=now`; tidak mengirim/mengubah apa pun ke Muse, tidak mencatat teks chat ke log | `RefreshAndObserveTest` (`RecordAccountPreview…`) |
| `UsagePayloadParser.parseState/parseSubscription/parseDiscovery` (murni) | `raw` / `JsonObject` → `UsageRead`/`DiscoveryRead`/`AppResult<UsageSnapshot>` | validasi skema `{schema:1,...}`; `pending:true` → menunggu; `ok:false` → kode error disanitasi `^[a-z0-9_]{1,40}$` (lainnya `unknown`); `http_404`/`action_not_found` ditandai untuk penemuan ulang id; `topupTotal`/`topupBalance` integer 0..1e12 (wajib, bukan string/negatif/pecahan); `topupTotal==0` → `UsageSnapshot(null,null)`; `tokensLeft = min(balance,total) × 25`, `tokensTotal = total × 25` (Long); payload > 64 KiB ditolak; tidak pernah melempar | `T-TOK-01…09` |
| `RefreshUsageUseCase` | `(accountId, UsageSnapshot, fetchedAt)` → `Unit` | via `ActionGate` + transaksi Room: akun hilang → `NotFound`; `tokens` tidak berubah → no-op (tidak menulis/mengubah `updatedAt`); berubah → simpan `tokens = tokensLeft` (termasuk `null` bila pool kosong) + `updatedAt`; tidak menyentuh status sesi, unread, izin, atau `activityFetchedAt`; kegagalan poll tidak pernah memanggil use case ini sehingga saldo terakhir dipertahankan | `T-TOK-22…24` |
| `UsagePoller` | `(accountId, bridge, refresh, clock, actionId, onActionId)` → `AppResult<UsageSnapshot>` | hanya lewat `SessionJsBridge` WebView yang terlihat; throttle 5 dtk (otomatis) + `force`; memanggil skrip fetch lalu polling slot `window.__museMultiUsage` tiap 150 ms (maks 45×) sampai hasil/`timeout`; sukses → persist via `RefreshUsageUseCase`; gagal → kode error aman, `lastSnapshot` & saldo DB tidak dihapus; `action_not_found`/`http_404` → `discoveryScript` (scan chunk `/_next/static/*.js` yang sudah dimuat, cooldown 60 dtk), simpan id baru, coba sekali lagi; mutex menyerialkan panggilan dari tick periodik & aksi chat/izin; pencatatan hanya kode error (`network`/`timeout` → `UpdateErrorCode.NETWORK` retryable) | `T-TOK-10…21` |
| `UsageActionIdStore` | `current()` / `update(id)` | baca id dari DataStore; kosong/tidak valid → `UsageScripts.DEFAULT_ACTION_ID`; update hanya menerima id hex 40–64 karakter | `T-TOK-21` |
| `SessionStateDetector.evaluate` (murni) | `(signals, prev, now)` → `SessionState` + `confidence` | aturan §4.3; debounce; tidak flip ke `NEEDS_LOGIN` karena redirect sementara | `T-SESS-01…12`, `T-SESS-15` |
| `PermissionResponder.respond` | `(accountId, permissionId, decision)` → `RespondResult` | kirim aksi ke sesi Muse yang sedang terbuka (JS §4.5); tunggu ack ≤ 5 dtk; refresh aktivitas; ✗ `NotFound` (sudah selesai) → tetap refresh & `Success(AlreadyResolved)`; ✗ `Timeout`/`Network` → izin tetap tertunda; idempoten | `T-PERM-01…11` |
| `ChatController` (P1, tergantung spike) | `observe(accountId)`, `sendMessage(accountId, text)` | pesan diambil dari DOM Muse saat sesi terbuka; bila pengiriman pesan tidak andal → composer membuka sesi Muse penuh (keputusan spike) | `T-CHAT-01…05` |

### 3.5 Updater (ringkas — detail §5)
`UpdateManager` (app-scoped): `state: StateFlow<UpdateState>`, `check(manual: Boolean)`, `download()`, `cancelDownload()`, `dismiss()`, `install()`, `openInstallPermissionSettings()`, `onInstallPermissionResult()`, `resetError()`. Fungsi pendukung murni: `ManifestVerifier.verify(envelopeBytes, publicKey, now)` (`T-UPD-MAN-01…15`), `VersionPolicy.evaluate(manifest, currentVersionCode)` (`T-UPD-MAN-08…11`), `DownloadNaming.fileName(versionCode)` (`T-UPD-DL-01…03`).

### 3.6 Kunci aplikasi (P1)
`AppLockManager`: `state: StateFlow<LockState>` (`Unlocked`, `Locked`, `NeedsSetup`), `setEnabled(enabled, pin)`, `verifyPin(pin)`, `changePin(old, new)`, `onBiometricResult(result)`, `onAppBackgrounded(now)`, `onAppForegrounded(now)`, `lockNow()`. `PinHasher` (PBKDF2-HMAC-SHA256, iterasi ≥ 120.000, salt 16 B, perbandingan waktu-konstan). `LockPolicy.shouldLock(now, backgroundedAt, timeoutSec)` murni. Gagal PIN 5× berturut-turut → jeda 30 dtk (nilai dikunci di memori + `lockoutUntil`). Biometrik melalui `BiometricPrompt` (callback success/fail/cancel/error). Detail tes `T-LOCK-01…15`.

### 3.7 Notifikasi realtime & pemantauan akun (v1.0.5-dev, pratinjau selalu realtime v1.0.6-dev)

**Arsitektur**
- `notifications/MuseMonitorService` — foreground service bertipe `specialUse` (`android:foregroundServiceType="specialUse"` + properti `PROPERTY_SPECIAL_USE_FGS_SUBTYPE`, `exported=false`). Notifikasi pemantau: kanal `muse_monitor` (IMPORTANCE_LOW, tanpa suara/vibrasi/badge), ID `1001`, ongoing, teks "Memantau N akun"/"Monitoring N accounts" (0 akun → "Menunggu akun aktif"/"Waiting for an active account"). Service mengembalikan `START_STICKY`; `startForegroundService` selalu dibungkus `try/catch` (batasan start dari latar belakang → dicoba lagi pada sync foreground berikutnya).
- Siklus hidup: `MonitorController.sync()` dipanggil saat startup aplikasi selesai, `MainActivity.onStart`, toggle preferensi, dan `MuseBootReceiver` (`BOOT_COMPLETED`, `MY_PACKAGE_REPLACED`; `goAsync` lalu cek preferensi sebelum start). Saat preferensi `notificationsEnabled` menjadi `false` service `stopSelf()`, `MonitorController.apply(false)` menghentikan service dan membatalkan semua notifikasi pesan.
- Service mengamati `accounts` Room. Akun *eligible* = `sessionState == ACTIVE` dan `profileName` valid (`muse_<uuid>`). Satu `AccountWatcher` per akun eligible; akun dihapus / tidak lagi `ACTIVE` / ganti profil → job worker dibatalkan dan notifikasi pesan akun dibatalkan. Rename akun memperbarui judul notifikasi pesan yang masih aktif; akun yang dihapus menghapus kursor (`pruneNotificationCursors`). `eligibleCount` memperbarui notifikasi pemantau.
- Tidak ada WebView tersembunyi. Cookie profil dibaca di main thread lewat `ProfileStore.getInstance().getProfile(profileName)?.cookieManager?.getCookie("https://muse.ai")` hanya ke memori, lalu ditukar kredensial gateway di `LiveAccountGateway` (`MuseControlPlane.fetchCredentials(cookie)`); cookie/kredensial tidak pernah ditulis ke disk atau log.
- `gateway/GatewayConnection` — satu koneksi Noise multiplex per akun: `GET /api/session/list`, `GET /chat/history`, subscribe `POST /chat/subscribe` body `{"capabilities":["hotel_results","chat_cancel","custom_reactions"]}` (tanpa `delta_stream`), heartbeat `POST /api/ping` `{"presence":"visible"}` tiap 20 dtk. Koneksi dianggap mati bila tidak ada inbound ≥ 60 dtk. Close code `4001`/`4003`/`1008` atau HTTP `401`/`403` = kegagalan auth (jeda 300 dtk, akun tidak diubah); kegagalan lain backoff 5 dtk → 120 dtk; reconnect terus sampai worker dibatalkan.
- **Read-only mutlak:** tidak pernah memanggil `chat.mark_seen`, mengirim pesan, atau mengubah akun; log hanya `account=<id>` + status/kode aman (`subscribed`, `auth:...`, `sessions_http_...`, nama exception) tanpa cookie, token, URL lengkap, ID sesi mentah, pesan ID, atau isi chat.

**Aturan notifikasi pesan**
- Hanya event `message.assistant` (bukan `message.user`), non-komentar (`is_commentary != true` dan `channel != "commentary"` di semua level payload), dan berstatus selesai (`completed`/`complete`/`done`/`finished`/`succeeded`/`success`, case-insensitive). Draft tanpa status serta status gagal (`failed`/`error`/`cancelled`/`interrupted`/…) tidak pernah memicu notifikasi.
- Dedupe per akun lewat `SeenIdCache` (LRU 512, insertion-ordered): kunci = `message_id` (fallback `payload.message_id`/`assistant_message_id`/`message.message_id`/`message.id`/`transcript.*`, terakhir `seq:<seq>:<event>`).
- **Live (subscribe):** event `message.assistant` memenuhi syarat → notifikasi segera + sinyal sweep ter-debounce (~1,5 dtk). Event diabaikan penuh: `message.user`, `delta.*`, `model_lock.updated`, `agent.status`, `task.status`, `approvals.snapshot`, `connection.pong`, `ping`, `pong`; event lain memicu sweep. Sweep periodik penuh (daftar sesi + histori utama + side thread) tiap ~30 dtk.
- **Kursor (`notifyCursors`):** kunci `"m"` untuk histori utama; `"s:" + sha256(sessionId).take(16)` untuk tiap side thread dari `/api/session/list` (`is_primary == false || is_thread == true`, lewati `archived`; duplikat sesi di-dedupe). Sinkron pertama (baseline, dijalankan **sebelum** subscribe) membaca `chat.history?limit=1` per sesi dan menyimpan `max(seq)` tanpa notifikasi; pesan lama tidak pernah berbunyi. Sesi side yang baru ditemukan setelah baseline: `limit=20`, hanya pesan selesai dengan timestamp (`display_text_updated_at_ms` ?: `occurred_at_ms` ?: `ts_ms`) ≥ `baselineDoneAtMs − 15 dtk` (timestamp 0 dianggap lolos), lalu kursor = `max(seq)`. Sesi dikenal: halaman mundur `chat.history?limit=15[&session_id][&before_seq]` maks 5 halaman sampai seq tertua ≤ kursor atau `has_more=false`.
- **Draft di tengah poll (`PollPlanner`):** draft = `message.assistant` non-komentar tanpa status. Poll berhenti sebelum draft pertama yang masih in-flight (kursor = `max(cursor, draft.seq−1)`, baris setelahnya ditunda ke poll berikutnya). Draft dianggap superseded/usang (tidak menahan kursor) bila ada baris selesai dengan `message_id` sama di seq lebih tinggi, umur ≥ 180 dtk, atau jarak timestamp ≥ 300 dtk dari event terbaru di halaman.
- **Notifikasi pesan (`MuseNotifier`):** satu notifikasi per akun di kanal `muse_messages` (IMPORTANCE_HIGH, suara default, `VISIBILITY_PRIVATE`), ID `0x4D550000 + floorMod(accountId.hashCode(), 0x10000)`. Judul = nama tampilan akun **saat ini**; isi generik "Pesan baru masuk"/"New message" (tanpa teks/preview/session ID/token). `setWhen(ts)` + `setShowWhen(true)`, `CATEGORY_MESSAGE`, `setAutoCancel(true)`. Tap → `PendingIntent` immutable ke `MainActivity` dengan extra `id.musemulti.app.extra.OPEN_ACCOUNT_ID` + flag `NEW_TASK|CLEAR_TOP|SINGLE_TOP`; akun yang sama memakai request code = ID notifikasi.
- **Siklus notifikasi:** tap/`ChatScreen` membuka akun → `cancelMessage(accountId)`; rename → `updateTitleIfActive` (mempertahankan `when` asli dan `setOnlyAlertOnce(true)` sehingga tidak berbunyi ulang); hapus akun / keluar / nonaktif → dibatalkan. Saat aplikasi foreground **dan** `ForegroundTracker.openChatAccountId == accountId` (chat akun itu terbuka), notifikasi baru untuk akun tersebut ditekan; kursor & seen tetap maju sehingga tidak menumpuk untuk kemudian.
- Kanal `muse_messages` dan `muse_monitor` didaftarkan idempoten lewat `ensureChannels(strings)`; nama/deskripsi mengikuti bahasa.

**Pratinjau pesan terakhir Beranda — selalu realtime (v1.0.6-dev)**
- **Sumber & parser:** `ChatEventParser.kt` mengekstrak `ChatEventRow.text` dari `display_text`/`text`/`content` (varian top-level & payload) serta `MuseSessionRow.snippet`/`updatedAtMs`; `PreviewPicker.latest(events)` memilih teks terlihat terbaru: balasan asisten non-komentar yang selesai atau pesan pengguna non-komentar, mengabaikan draft, komentar, status gagal, delta, dan baris tanpa teks. Snippet daftar sesi (`/api/session/list`) dipakai lebih dulu; bila kosong, `PreviewSync` memeriksa histori (`/chat/history?limit=5`) dan memilih teks terlihat terbaru lewat `PreviewPicker` (baseline `AccountWatcher` memakai `limit=1` seperti sebelumnya).
- **Saat notifikasi ON (FGS `MuseMonitorService`):** setiap `AccountWatcher` memanggil `onPreview(WatcherPreview)` selain `deliver`: (a) snippet sesi primer dari daftar sesi (tanpa unread), (b) pesan terlihat terbaru dari baseline histori (tanpa unread), (c) balasan asisten selesai yang tiba live → `unreadDelta=1` hanya bila notifikasi benar-benar dikirim (akun yang sedang dibuka ditekan → unread 0), (d) pesan pengguna live (tanpa unread), (e) hasil sweep histori baru → `unreadDelta` = jumlah balasan yang dikirim. Dedupe tetap lewat `SeenIdCache`; update ke Room dilakukan `RecordAccountPreviewUseCase` (§3.4). `deliver` tetap memposting notifikasi generik — teks pratinjau **tidak pernah** masuk notifikasi.
- **Saat notifikasi OFF (default):** (1) **Foreground** — `ForegroundPreviewMonitor` (dimulai dari `AppContainer.runStartup`) menjalankan `AccountWatcher` read-only untuk tiap akun `ACTIVE` selama aplikasi di foreground (`AppViewModel.onAppForegrounded/Backgrounded`), tanpa `deliver` (tidak ada notifikasi); daftar worker di-`distinctUntilChanged` berdasarkan `(id, profileName)` agar penulisan preview/unread ke Room tidak memicu restart loop. (2) **Latar belakang** — `PreviewSyncScheduler.update(context, notificationsEnabled=false)` menjadwalkan `PreviewSyncJobService` lewat platform `JobScheduler` (ID `0x4D5601`, periodik 15 menit, `NETWORK_TYPE_ANY`, `setPersisted(true)`; manifest `android:permission="android.permission.BIND_JOB_SERVICE"`); `PreviewSyncer` melakukan satu kali `GET /api/session/list` per akun dan bila snippet kosong `GET /chat/history?limit=5` (read-only, tanpa subscribe/mark_seen/kirim; gagal satu akun diisolasi; log hanya `account=<id>` + nama kelas exception, tanpa isi chat/kredensial). Saat `notificationsEnabled=true`, `MonitorController.apply` / `MuseBootReceiver` membatalkan job (FGS watcher mengambil alih); saat `false`, service FGS dihentikan dan job dijadwalkan ulang. Tidak ada WorkManager (tetap sesuai §0.2 butir 4).
- **Penyimpanan lokal:** snippet hanya disimpan di Room (`accounts.previewText` ≤ 160 code point, `previewAt`, `previewFromGateway`) untuk baris Beranda (1 baris, ellipsis) + waktu relatif; tidak ada cookie/token/ID sesi mentah di Room preview, tidak ada teks chat di log (`SafeLog`), dan tidak ada WebView tersembunyi.
- **Urutan & privasi:** update gateway dengan timestamp server yang lebih lama dari preview gateway yang tersimpan diabaikan; preview lama hasil scrape DOM (`previewFromGateway=false`) selalu boleh diganti snippet gateway (migrasi v3 memulai semua akun dengan `0`), sehingga data lama yang basi/tercemar sembuh sendiri. `OpenSessionUseCase` mengosongkan `unreadCount` tanpa menghapus preview.

**Izin & setelan**
- Preferensi `notificationsEnabled` default `false`. Toggle "Notifikasi Pesan" di Pengaturan: bila `POST_NOTIFICATIONS` belum ada (Android 13+) → `MainActivity.requestNotificationPermission` meminta izin lewat `ActivityCompat.requestPermissions` dengan request code 16-bit tetap (`0x4D01`; `FragmentActivity` menolak request code acak ≥ 65536 dari launcher Compose) sebelum menyalakan preferensi; ditolak → toast izin + preferensi tetap `false`. Bila izin sudah tidak diberikan tetapi runtime request tidak relevan → buka setelan notifikasi sistem + toast. Izin diberikan → `AppViewModel.setNotificationsEnabled(true)` menulis pref lalu `MonitorController.apply(true)`.
- Baris "Buka Setelan Notifikasi" tampil saat `NotificationPermission.isGranted == false` (setelah `LifecycleResumeEffect` menyegarkan status) dan membuka `ACTION_APP_NOTIFICATION_SETTINGS` (API 26+) / detail aplikasi.
- Saat `notificationsEnabled == true`, baris "Optimasi Baterai" tampil dengan subjudul status `PowerManager.isIgnoringBatteryOptimizations` dan membuka `ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS`.
- Manifest (v1.0.5-dev, ditambah v1.0.6-dev): `POST_NOTIFICATIONS`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE`, `RECEIVE_BOOT_COMPLETED`; service `.notifications.MuseMonitorService` `exported=false`; service `.notifications.PreviewSyncJobService` `exported=false` + `android:permission="android.permission.BIND_JOB_SERVICE"` (v1.0.6-dev); receiver `.notifications.MuseBootReceiver` `exported=true` hanya untuk `BOOT_COMPLETED` + `MY_PACKAGE_REPLACED`.

Catatan risiko: bentuk payload `message.assistant` pada subscribe dan perilaku event side-chat adalah temuan empiris dari gateway internal Muse; parser dibuat defensif (beberapa fallback lokasi field) dan dapat disesuaikan tanpa mengubah kontrak notifikasi. ID notifikasi berbasis hash 16-bit dapat bertabrakan secara teoretis (probabilitas rendah); notifikasi tetap satu per akun selama tidak ada tabrakan.

---

## 4. Engine Sesi Muse (WebView Multi-Profile)

### 4.1 `ProfileEngine` & siklus hidup profil (temuan API penting)
```kotlin
interface ProfileEngine {
  fun support(): EngineSupport                      // SUPPORTED | UNSUPPORTED(reason)
  suspend fun ensureProfile(profileName: String): AppResult<Unit>
  fun markInstantiated(profileName: String)         // dipanggil saat Profile/WebView pertama kali dibuat
  suspend fun wipeSessionData(profileName: String)  // HANYA untuk reset sesi eksplisit (bukan hapus cache)
  suspend fun purgeProfileNow(profileName: String): PurgeOutcome  // SUCCESS | NOT_FOUND | FAILED(reason)
  suspend fun clearHttpCache(): Boolean
}
```

**Batasan nyata AndroidX WebKit yang harus dihormati (hasil riset API, diverifikasi di B0):**
1. `WebViewCompat.setProfile(webView, profileName)` harus dipanggil **sebelum operasi lain apa pun pada WebView** (settings, `loadUrl`, `evaluateJavascript`, `getProfile`); Javadoc membolehkan WebView sudah ditempel ke hierarchy, tetapi urutan yang dipakai aplikasi: buat WebView → `setProfile` → konfigurasi → pasang. `setProfile` membuat profil bila belum ada; ia melempar `IllegalStateException` bila WebView sudah dinavigasi/di-`evaluateJavascript` atau profil sudah diakses; `UnsupportedOperationException` bila `MULTI_PROFILE` tidak didukung. API tersedia sejak `androidx.webkit:webkit:1.9.0`.
2. `ProfileStore.deleteProfile(name)` **melempar `IllegalStateException`** bila (a) masih ada WebView hidup dengan profil itu, atau (b) profil pernah dimuat ke memori proses ini lewat `getOrCreateProfile`/`getProfile`/WebView. Profil yang sudah diinstansiasi **tidak bisa dihapus di proses yang sama** — harus di proses(boot) berikutnya sebelum dimuat.
3. `ProfileStore` memakai nama string; profil default tidak boleh dihapus. `deleteProfile` mengembalikan `false` bila profil tidak ada.
4. Penghapusan data bisa asinkron; jangan mengandalkan ruang disk langsung kembali.
5. `Profile.getHttpCache()` (WebKit 1.17+, `HTTP_CACHE_MANAGER`) hanya mengatur kuota cache, bukan API hapus cache; `WebStorageCompat.deleteBrowsingData*` (`DELETE_BROWSING_DATA`, 1.13+) menghapus cache **beserta cookie & storage** → tidak boleh dipakai untuk "Hapus Cache".

**Konsekuensi rancangan (Purge Queue):**
- `ProfileSessionTracker` mencatat `instantiatedInProcess: MutableSet<String>` (tidak pernah dihapus selama proses hidup).
- **Saat hapus akun:** baris `pending_purges` ditulis di transaksi yang sama dengan penghapusan akun, `purgeAfter = now + 5.000`. Engine belum disentuh.
- **Undo dalam jendela:** `pending_purges` dihapus, akun & data lain dipulihkan → sesi 100% utuh (tidak ada cookie yang tersentuh).
- **Timer habis:** `PurgeExecutor.runDue()`:
  - nama **belum** di `instantiatedInProcess` → panggil `deleteProfile` sekarang (sukses/`false` → hapus baris; exception → catat, tinggalkan baris);
  - nama **sudah** diinstansiasi → biarkan baris untuk cold start berikutnya; tidak perlu menginstansiasi apa pun. (Opsional: bila WebView sudah ditutup, cukup andalkan antrean.)
- **Cold start:** di `Application.onCreate`/startup gate, sebelum WebView atau `ProfileStore.getOrCreateProfile`/`getProfile` mana pun dipanggil, `PurgeExecutor.onColdStart()` menghapus **semua** profil di `pending_purges` (Undo tidak mungkin bertahan melewati proses mati); bila `deleteProfile` melempar, baris dipertahankan (`attempts+1`) dan layar sesi menunggu gate / tidak membuka profil tersebut sampai berhasil. Setelah gate selesai, baris baru yang jatuh tempo dalam proses ini ditangani `runDue()`.
- **Gagal terus-menerus** (mis. WebView provider rusak): setelah 3× percobaan, catat + tampilkan pembersihan manual di info aplikasi (P2); data akun tetap sudah hilang dari UI.
- **Profil default** tidak pernah dipakai untuk sesi Muse; semua akun memakai `muse_<uuid>`.

### 4.2 Konfigurasi WebView (wajib diuji)
| Setting | Nilai | Alasan |
|---|---|---|
| `javaScriptEnabled` | `true` | Muse web butuh JS |
| `domStorageEnabled` | `true` | login & sesi |
| `databaseEnabled` | `true` | IndexedDB/WebSQL legacy |
| `allowFileAccess` / `allowContentAccess` | `false` | keamanan (file upload lewat chooser Android, bukan `file://`) |
| `mixedContentMode` | `NEVER_ALLOW` | tidak ada konten HTTP di halaman HTTPS |
| `safeBrowsingEnabled` | `true` | perlindungan default |
| `setSupportMultipleWindows(true)` + `javaScriptCanOpenWindowsAutomatically` | `true` (hanya popup dari gesture pengguna) | popup login Meta |
| `User-Agent` | default WebView; fallback Chrome-mobile tanpa `; wv` lewat flag `UA_MODE` (keputusan spike) | risiko penolakan WebView oleh Meta |
| Cookie | `profile.cookieManager`: `setAcceptCookie(true)`, `setAcceptThirdPartyCookies(webView, true)`, flush setelah login | login Meta memakai iframe/popup |
| `addJavascriptInterface` | **tidak pernah** | tidak ada jembatan JS→native |
| `setWebContentsDebuggingEnabled` | hanya `BuildConfig.DEBUG` | rilis tidak bisa diinspeksi |
| `WebViewCompat.setProfile` | dipanggil paling awal | syarat API |
| `onReceivedSslError` | `cancel()` | tidak pernah lanjut |
| Cache mode | `LOAD_DEFAULT` | |

### 4.3 Kebijakan navigasi (`NavigationPolicy`, murni)
`decide(urlString, context: {isPopup, isMainFrame}) → ALLOW_IN_WEBVIEW | OPEN_EXTERNAL | BLOCK`.
- **Allowlist WebView** (`MuseHosts`, final di spike): `muse.ai`, `*.muse.ai`, `auth.meta.com`, `accountscenter.meta.com`, `*.meta.com` (hati-hati: hanya host Meta yang diperlukan), `facebook.com`/`*.facebook.com`, `instagram.com`/`*.instagram.com`, `*.fbcdn.net`, `*.cdninstagram.com`. Aturan pencocokan: host persis atau berakhiran `.domain`; wajib `https`; tanpa userinfo (`user@host` ditolak); port default 443; tolak IP literal privat/loopback kecuali mode tes.
- **Luar allowlist:** `http/https` → `OPEN_EXTERNAL` (Custom Tab / browser); `intent:` di-parse (hanya `ACTION_VIEW`, tanpa `file`/`content` sensitif) → external bila ada aplikasi; `mailto:`, `tel:`, `sms:`, `market:` → external; `javascript:`, `file:`, `content:`, `data:` (navigasi utama) → `BLOCK`; `about:blank` & `blob:` → hanya diizinkan di WebView anak/popup.
- `target=_blank` → popup WebView dalam profil yang sama (bukan browser eksternal) selama allowlist.
- Redirect server-side & `shouldOverrideUrlLoading` tetap melewati kebijakan yang sama.

### 4.4 WebChromeClient & sumber daya perangkat
- **Popup** (`onCreateWindow`): buat WebView anak, `setProfile` profil yang sama, pasang client yang sama, tampilkan overlay dalam activity yang sama; `onCloseWindow` → `destroy()`; child ditutup saat layar sesi ditutup.
- **Izin situs** (`onPermissionRequest`): petakan `RESOURCE_VIDEO_CAPTURE` → `CAMERA`, `RESOURCE_AUDIO_CAPTURE` → `RECORD_AUDIO`; tampilkan dialog native "Izinkan … untuk muse.ai?" → bila setuju minta izin runtime Android; hasil → `request.grant(resources)` / `request.deny()`. Tidak ada izin otomatis. Jika ditolak → `deny()` dan situs menangani.
- **File chooser** (`onShowFileChooser`): `ActivityResultContracts.OpenDocument` untuk `acceptTypes` (`*/*` bila kosong); kembalikan `Uri[]` atau `null` bila batal; `fileChooserParams.mode` (single/multiple) didukung.
- **Unduhan situs** (`setDownloadListener`): `DownloadHandler` → `DownloadManager`/MediaStore ke folder Downloads; validasi skema https/http, nama berkas disanitasi (maks 120 char, tanpa `/ \ ..` karakter kontrol, dedupe `(1)`), tolak `blob:`/`data:` (kecuali diimplementasikan khusus), pesan sukses/gagal. Karena DownloadManager tidak membawa cookie profil, unduhan ber-kredensial diarahkan ke browser eksternal (keputusan diuji).
- **Kembali**: `OnBackPressedDispatcher` → bila WebView/child bisa `goBack()` → kembali; selain itu tutup layar sesi. Popup ditutup dulu bila ada.
- **Error muat** (`onReceivedError` main frame, timeout): state error dengan tombol "Coba lagi" & "Tutup" (tidak crash).
- **Unduhan/izin berjalan hanya saat layar sesi terbuka**; tidak ada scraping di latar belakang (tidak ada WebView tersembunyi untuk ekstraksi).

### 4.5 Deteksi status login (`SessionStateDetector`)
Sinyal (dikumpulkan dari WebView di `muse.ai` + cookie profil, **tanpa** mencatat nilai cookie):
`url`, `title`, `hasLoginForm`, `hasLoggedInMarker`, `cookieNames[]`, `isMainFrameFinished`, `now`.
Aturan (ambang & selector dipastikan di B0; semuanya konstanta berversi `MUSE_SELECTOR_VERSION`):
1. Host `auth.meta.com` / `accountscenter.meta.com`, atau path `muse.ai/login|/signin|/auth` → sinyal **LOGGED_OUT**.
2. Halaman `muse.ai` selesai dimuat: `hasLoginForm == true` ATAU judul cocok pola login → **LOGGED_OUT**; `hasLoggedInMarker == true` (mis. elemen akun/nav yang hanya ada setelah login) → **LOGGED_IN**; bila **kedua** penanda muncul bersamaan atau tidak ada yang cocok → `INDETERMINATE` (pertahankan state sebelumnya, jadwalkan cek ulang 1,5 dtk, maks 3×).
3. Perubahan hanya diterapkan setelah **2 sinyal konsisten berturut-turut** (debounce), kecuali sinyal login form di URL login (langsung). Redirect sementara (halaman kosong/`about:blank`) → `INDETERMINATE`, tidak mengubah state.
4. Transisi yang diizinkan: `PENDING_LOGIN → ACTIVE`, `NEEDS_LOGIN → ACTIVE`, `ACTIVE → NEEDS_LOGIN`; `ACTIVE → PENDING_LOGIN` tidak pernah. `onLoginDetected` dipanggil sekali per transisi ke `ACTIVE`.
5. Fallback manual (bila spike menemukan heuristik tidak andal): aksi "Saya sudah login" di menu layar login → `forceActive()`; tidak diuji sebagai tombol utama.

### 4.6 Ekstraksi aktivitas Muse (`MuseActivityExtractor` + `ActivityPayloadParser`)
Kontrak skrip injeksi (`muse-extract.v1.js`, dijalankan via `evaluateJavascript` setelah halaman `muse.ai` selesai dimuat, dibungkus `try/catch`, waktu maks 2 dtk):
```json
{
  "schema": 1,
  "loggedIn": true,
  "tokens": 480,
  "unread": 2,
  "permission": {
    "id": "perm-7f3a",
    "action": "Mengirim email",
    "summary": "mengirim email ke klien",
    "recipient": "rani@studio.id",
    "subject": "Revisi desain — besok pagi",
    "bodyPreview": "\"Halo Rani, berikut catatan revisi…\"",
    "requestedAt": 1798500000000
  },
  "preview": { "text": "Email terkirim ke rani@studio.id.", "at": 1798500120000 }
}
```
- `permission` hanya satu permintaan terbaru yang tertunda (bila Muse mengizinkan banyak, pilih yang paling awal/terbaru sesuai DOM; id = hash stabil dari teks bila atribut id tidak ada).
- `tokens: null` bila elemen saldo tidak ditemukan → chip disembunyikan; `unread: null` → pakai 0; `preview: null` → kosong. Halaman chat live **tidak** merender elemen saldo (`[data-testid="token-balance"]` hanya dipertahankan untuk kompatibilitas/fixture); saldo nyata diambil lewat jalur terpisah (§4.6.1) dan `RefreshActivityUseCase` tidak menghapus saldo itu saat snapshot `tokens: null`.
- **Pratinjau DOM (v1.0.6-dev):** `MuseScripts.extractScript` hanya membaca **selector preview eksplisit** (`[data-testid="last-message"]`, `[data-preview-text]`, `.last-message`). Scraping `.sr-only` (live chat-log) **dihapus** karena pada halaman live menghasilkan teks pendek palsu (4 karakter + `Date.now()`) yang menimpa snippet gateway setiap ~5 dtk; tanpa elemen eksplisit `preview` bernilai `null`, dan `RefreshActivityUseCase` mempertahankan preview gateway (`previewText`/`previewAt` tidak dikosongkan; `previewFromGateway` tidak berubah). Sumber utama pratinjau Home adalah gateway read-only (§3.7).
- Parser: tolak `schema != 1`; `tokens` integer 0..1.000.000.000 (selain itu → `null`); `unread` 0..9.999 (selain itu → 0); string di-trim, buang karakter kontrol & bidi, batasi `action` 80 / `summary` 80 / `recipient` 120 / `subject` 160 / `bodyPreview` 200 / `preview.text` 160 char; `summary` kosong → fallback `action`; `loggedIn` boolean; **tidak** mengeksekusi HTML; `requestedAt`/`at` epoch ms (masa depan > now+5 mnt di-clamp ke `now`).
- Trigger ekstraksi: (1) setelah `onPageFinished` pada `muse.ai` dan state `ACTIVE`; (2) 1 dtk setelah `CompleteLogin`; (3) setelah `PermissionResponder` selesai (backend lama; tidak lagi dirender di layar sesi v1.0.5-dev); (4) saat layar sesi kembali foreground (onResume); (5) tick periodik 1,5 dtk selama layar sesi layar penuh terbuka (WebView attached) & halaman selesai dimuat tanpa error, dengan throttle minimum 5 dtk antar panggilan; `force=true` melewati throttle.
- Kegagalan: 1× gagal → coba lagi 1,5 dtk; 3× berturut-turut → tandai `activityStale=true` (state di memori sesi, tidak di DB), data lama dipertahankan, tidak menampilkan izin palsu; log aman.
- **What is NOT extracted:** kredensial, isi percakapan lengkap di luar yang ditampilkan, cookie value, token sesi.

#### 4.6.1 Saldo token realtime (`fetchSubscriptionAction`)

Halaman chat Muse tidak menampilkan saldo token; nilainya diambil oleh klien web Muse sendiri lewat
**Next.js server action** `fetchSubscriptionAction` saat panel Settings → General dibuka. Aplikasi
memanggil request same-origin yang sama dari WebView yang sedang terlihat (cookie tetap di dalam
WebView; tidak ada penyalinan cookie/header auth ke OkHttp):

```http
POST https://muse.ai/
accept: text/x-component
next-action: <action id, 42 hex; bawaan 40c985ea28ddf1a46e03882544f090568fddef8571>
content-type: text/plain;charset=UTF-8

[{"includeAgreement":true}]
```

Respons `text/x-component` berisi baris `0:{"a":"$@1",...}` dan
`1:{"success":true,"subscription":{...}}`. `UsageScripts.buildFetchScript` memvalidasi action id
(`^[0-9a-f]{40,64}$`, JSON-encoded), menjalankan `fetch` di halaman (`credentials: 'same-origin'`,
`cache: 'no-store'`, timeout abort 6,5 dtk), memilih baris JSON yang memuat objek `subscription`, dan
menaruh hasil ringkas di `window.__museMultiUsage`; `UsageScripts.readScript` mengambilnya
(`{schema:1,pending:true}` selama menunggu). `evaluateJavascript` tidak menunggu Promise, sehingga
`UsagePoller` membaca slot itu tiap 150 ms (maks 45×).

Field yang dipakai (payload live 29 Des 2026):

| Field | Contoh | Arti |
|---|---|---|
| `topupBalance` | `159718222` | sisa pool "Additional tokens" dalam satuan 1/25 token |
| `topupTotal` | `160000000` | total pool top-up dalam satuan 1/25 token |
| `usage.percentUsed` / `usage.resetsAt` | `29` / `1798707038` | pemakaian batas mingguan paket Free (hanya persen; bukan jumlah token) |

- **Rumus token** (sesuai bundle Muse, modul `967094`: `b(a) = 25 * a`):
  `tokensLeft = min(topupBalance, topupTotal) × 25`, `tokensTotal = topupTotal × 25`.
  Contoh live: `159718222 × 25 = 3.992.955.550 token` (ditampilkan Muse sebagai "3.9B tokens left").
  Karena melebihi `Int.MAX_VALUE`, `tokens` disimpan sebagai `Long?` dari Room sampai
  `TokenFormatter`/`TokenChip`/`GroupSummary.totalTokens`.
- `topupTotal == 0` → tidak ada pool top-up → `UsageSnapshot(null, null)` → `accounts.tokens = NULL`
  → chip disembunyikan (tidak menampilkan "0 token" palsu). Nilai non-integer/negatif/string/pecahan
  atau di luar `0..1e12` → `Failure(UpdateRejected/Validation)` dan saldo lama dipertahankan.
- **Polling & pembaruan realtime:** selama layar sesi layar penuh terbuka (v1.0.5-dev; WebView
  attached) dan halaman selesai dimuat tanpa error, tick 1,5 dtk menjalankan `ActivityPoller` +
  `UsagePoller`; masing-masing ber-throttle 5 dtk (efektif ~6 dtk). `ActivityPoller` tetap
  memperbarui token (bila ada), jumlah izin, status sesi, dan `activityFetchedAt`, tetapi sejak
  v1.0.6-dev snapshot tanpa preview eksplisit tidak lagi menghapus/menimpa pratinjau pesan dari
  gateway (§3.7). Saat layar ditinggalkan, WebView di-`destroy` dan polling berhenti (tidak ada
  WebView tersembunyi). Saldo terakhir tetap tampil di Beranda dan halaman Grup lewat Room Flow
  (chip token di layar sesi dihapus pada v1.0.5-dev).
- **Kegagalan:** error HTTP/jaringan/timeout/parse tidak pernah mengubah `sessionState`, tidak
  menandai `activityStale`, dan tidak menghapus `lastSnapshot`/saldo DB; kode error disanitasi
  (`http_401`, `http_500`, `network`, `timeout`, `bad_response`, `origin`, `exception`, `unknown`).
  Tidak ada nilai saldo, cookie, URL, atau data akun yang masuk log.
- **Rotasi action id antar-deploy:** id bawaan tersimpan di `UsageScripts.DEFAULT_ACTION_ID`
  (diverifikasi live). Bila Muse deploy ulang dan id berubah, respons `http_404` /
  `x-nextjs-action-not-found: 1` (`action_not_found`) memicu `UsageScripts.discoveryScript`, yang
  memindai resource `/_next/static/**/*.js` yang sudah dimuat (cache WebView, `credentials: 'omit'`)
  untuk regex `createServerReference("<id>", …, "fetchSubscriptionAction")`, menyimpan id baru ke
  DataStore (`usageActionId`) lewat `UsageActionIdStore`, lalu mencoba sekali lagi. Penemuan ulang
  di-cooldown 60 dtk; bila chunk Settings belum pernah dimuat, pemindaian gagal dengan aman sampai
  chunk itu ada di cache. `readDiscoveryScript` mengambil hasil dari
  `window.__museMultiUsageDiscovery`.
- `RefreshUsageUseCase` menyimpan saldo hanya bila berubah; `RefreshActivityUseCase` tidak lagi
  menimpa `tokens` dengan `null` dari DOM live.
- **What is NOT extracted:** `usageRowValueLabel`, email/identitas, `managementActions`, cookie, atau
  data langganan lain; hanya dua angka top-up untuk menghitung saldo token.

**PermissionResponder** *(backend lama; tidak lagi dirender/dipanggil layar sesi v1.0.5-dev, lihat §6.5)*: saat pengguna menekan Tolak/Izinkan di layar Izin & Chat, backend menyuntikkan skrip yang mengklik tombol aksi yang cocok pada kartu izin di DOM Muse (bukan sekadar menyimpan state lokal), menunggu hasil ack, lalu menjalankan ekstraksi ulang. Bila izin sudah hilang → `AlreadyResolved` + refresh. Bila gagal/timeout → error ditampilkan, izin tetap tertunda, pengguna dapat membuka sesi Muse penuh. Selama proses, kedua tombol dinonaktifkan.

### 4.7 Keamanan & privasi yang diuji
- Tidak ada `addJavascriptInterface`; tidak ada `WebView` untuk konten di luar allowlist; tidak ada `file://` access; tidak ada cleartext (network security config `cleartextTrafficPermitted=false`).
- Tidak ada log berisi URL lengkap dengan query token, cookie, atau data akun; logger hanya host + path pola aman.
- Server action saldo token (`fetchSubscriptionAction`) hanya dipanggil lewat `fetch` same-origin di dalam WebView sesi yang terlihat; cookie tidak pernah disalin ke lapisan native/HTTP lain. Action id divalidasi `^[0-9a-f]{40,64}$` sebelum diinterpolasi sebagai string JSON; isi respons hanya diparse sebagai angka top-up dan kode error dibatasi daftar aman.
- `android:allowBackup="false"`, `dataExtractionRules`/`fullBackupContent` mengecualikan seluruh data WebView & DataStore.
- `FileProvider` hanya untuk folder `updates/` (APK), `exported=false`, `grantUriPermissions=true`.
- Manifest izin: `INTERNET`, `REQUEST_INSTALL_PACKAGES`, `CAMERA`, `RECORD_AUDIO`, `USE_BIOMETRIC` (P1), (opsional `POST_NOTIFICATIONS` tidak dipakai di v1.0 karena tanpa notifikasi push; unduhan update berjalan foreground di aplikasi).

---

## 5. Updater Online & Tooling Rilis

### 5.1 Manifest `update.json` — format amplop (menyempurnakan `PLAN.md` §5.2)
Agar tidak perlu kanonikalisasi JSON, manifest adalah amplop:
```json
{
  "schema": 1,
  "payload": "<base64 dari byte UTF-8 JSON payload>",
  "signature": "<base64 Ed25519 (64 byte) atas byte payload>"
}
```
`payload` (UTF-8 JSON):
```json
{
  "schema": 1,
  "versionCode": 3,
  "versionName": "1.2.0",
  "apkUrl": "https://github.com/<owner>/<repo>/releases/download/v1.2.0/muse-multi-1.2.0.apk",
  "sha256": "<64 hex huruf kecil>",
  "sizeBytes": 9876543,
  "mandatory": false,
  "minSupportedVersionCode": 1,
  "publishedAt": "2026-12-29T10:00:00Z",
  "changelog": ["Perbaikan login popup Meta", "Pembersihan cache per profil"]
}
```
Aturan verifikasi (`ManifestVerifier`, murni; tanda tangan diverifikasi lewat antarmuka `Ed25519Verifier`):
- Amplop: tepat 3 field; `schema == 1`; `payload` & `signature` base64 valid; signature 64 B; payload ≤ 16 KB; amplop ≤ 24 KB.
- Verifikasi tanda tangan atas **byte payload** memakai kunci publik Ed25519 yang ditanam di `BuildConfig.UPDATE_PUBLIC_KEY` (format SPKI base64; kunci privat tidak pernah masuk repo/APK). **Catatan implementasi:** `Signature("Ed25519")` platform Android resmi tersedia di API 33+ dan dukungan Conscrypt-nya belum konsisten, sedangkan minSdk direncanakan 26 → `Ed25519Verifier` di Android memakai implementasi bawaan yang andal (rekomendasi: BouncyCastle `bcprov` yang di-shrink R8, atau implementasi RFC 8032 murni Kotlin) dan diuji dengan test vector RFC 8032; `java.security` JDK 21 hanya dipakai di tooling `tools/publish` dan unit test JVM.
- Payload: `schema == 1`; `versionCode` int > 0; `versionName` non-kosong ≤ 24; `sha256` regex `[0-9a-f]{64}`; `sizeBytes` 1..300 MB; `apkUrl` https, tanpa userinfo, host ∈ `BuildConfig.UPDATE_ALLOWED_HOSTS`; `publishedAt` ISO-8601 valid; `changelog` ≤ 20 item, tiap item ≤ 200 char; field tak dikenal → **ditolak** (strict) agar tidak ada ambiguitas.
- Kebijakan versi (`VersionPolicy.evaluate(manifest, currentVersionCode)`):
  - `manifest.versionCode <= current` → `UP_TO_DATE`;
  - `manifest.versionCode > current` → `AVAILABLE`;
  - `effectiveMandatory = manifest.mandatory || manifest.minSupportedVersionCode > current`;
  - `manifest.minSupportedVersionCode > manifest.versionCode` → manifest tidak valid (ditolak).
- Request manifest: GET `BuildConfig.UPDATE_MANIFEST_URL`, timeout connect 10 dtk/read 15 dtk, hanya HTTPS, tanpa cache (`Cache-Control: no-cache`), maks 24 KB (stream dibatasi), status 200, redirect maks 3× semuanya HTTPS & host tetap dalam allowlist, selain itu `UpdateRejected/Network`.

### 5.2 State machine updater
```
                 ┌──────── CheckRequested(manual/auto, lolos throttle) ────────┐
                 ▼                                                             │
 Idle ──► Checking ──► UpToDate ──► (Idle setelah 2 dtk)                       │
                 │                                                             │
                 ├──► Available(info, mandatory, dismissed) ◄──────────────────┘
                 │        │ DismissRequested (bukan mandatory) ──► dismissed=true (banner tersembunyi)
                 │        │ DownloadRequested
                 │        ▼
                 │    Downloading(progress) ──CancelDownloadRequested──► Idle (file .part dihapus)
                 │        │ stream selesai (ukuran = sizeBytes?)
                 │        ▼
                 │    Verifying ──hash/ukuran cocok──► ReadyToInstall(apkUri, needsPermission)
                 │        │ gagal                          │ InstallRequested
                 │        ▼                                ├─ izin belum ada ─► AwaitingInstallPermission
                 │    Failed(verification)                 └─ izin ada ──────► Installing (intent peluncur)
                 │        │ Retry                          ▲                       │
                 └────────┴────────────────────────────────┘ (kembali ke Downloading/Available)
 Failed(check | download | permission denied) ── Retry / Reset ──► Checking/Available/Idle
```
- State disimpan di `StateFlow<UpdateState>` milik `UpdateManager` (app-scoped). Tidak ada state persisten kecuali `lastUpdateCheckAt`, `dismissedUpdateVersionCode`, `autoCheckUpdate`.
- Event di luar transisi yang sah diabaikan tanpa crash (mis. `download()` saat masih `Checking`).
- `Downloading` memancarkan `(bytesRead, totalBytes=manifest.sizeBytes, percent)` minimal setiap 1% atau 100 ms; tidak pernah menurun.
- `Failed(stage, error, retryable)` dengan stage `CHECK | DOWNLOAD | VERIFY | PERMISSION | INSTALL`.

### 5.3 Aturan penjadwalan, "Nanti", dan wajib
- **Otomatis:** saat cold start (setelah startup gate purge, non-blocking) → `check(manual=false)` hanya jika `autoCheckUpdate == true` **dan** `now - lastUpdateCheckAt >= 86.400.000 ms` **dan** jaringan tersedia. `lastUpdateCheckAt` diperbarui hanya bila pengecekan **berhasil** (dapat `UpToDate` atau `Available`); gagal jaringan tidak memperbarui agar dicoba lain waktu. Otomatis tidak diulang dalam proses yang sama.
- **Manual ("Cek Pembaruan"):** selalu boleh, mengabaikan throttle dan `dismissedUpdateVersionCode`; bila `Available` → banner tampil (dan feedback "Versi baru tersedia"); `UpToDate` → feedback "Aplikasi sudah versi terbaru"; gagal → pesan error ramah.
- **"Nanti":** menyimpan `dismissedUpdateVersionCode = info.versionCode`; banner disembunyikan untuk versi itu (otomatis maupun tampilan Pengaturan setelah buka ulang). Tidak tersedia untuk update wajib (`Failure(CannotDismissMandatory)`). Bila versi lebih baru muncul lagi → tampil kembali.
- **Wajib** (`effectiveMandatory`): banner/lembar update tidak bisa ditutup, tombol "Nanti" tidak ditampilkan, dan Beranda menampilkan lembar update wajib untuk state `Available(mandatory=true)`, `ReadyToInstall`, `AwaitingInstallPermission`, dan `Failed` (lembar tersembunyi sementara selama `Downloading`/`Verifying`/`Installing` karena progres tetap tampil di kartu Pengaturan, lalu muncul lagi bila gagal atau siap dipasang; tidak memblokir akses Pengaturan). Pada `ReadyToInstall` dengan izin belum ada, tombol lembar = `Buka Izin`; pada `Failed` non-retryable tombol = `Tutup` (`resetError()`). Batasan ini diuji sebagai perilaku state, bukan UI.
- **Batal unduh:** `cancelDownload(): Boolean` mengembalikan `true` hanya bila unduhan benar-benar dibatalkan; feedback "Pembaruan dibatalkan" hanya ditampilkan saat `true`.
- **Instalasi:** `ApkInstaller`:
  - `canRequestPackageInstalls()` true → intent `ACTION_VIEW` `content://id.musemulti.app.fileprovider/updates/<file>.apk` + MIME `application/vnd.android.package-archive` + `FLAG_GRANT_READ_URI_PERMISSION | FLAG_ACTIVITY_NEW_TASK` + `ClipData`; cek `resolveActivity` (bila null → `Failed(INSTALL, retryable=false)`).
  - false → `openInstallPermissionSettings()`: `ACTION_MANAGE_UNKNOWN_APP_SOURCES` `package:id.musemulti.app`; setelah kembali (`onResume`) cek ulang; bila masih false → state tetap `AwaitingInstallPermission`. Saat state sudah `AwaitingInstallPermission`, tombol `Buka Izin` memanggil `openInstallPermissionSettings()` lagi untuk membuka ulang layar izin tanpa mengubah state; metode ini hanya valid di `ReadyToInstall`/`AwaitingInstallPermission`.
  - Setelah intent diluncurkan → `Installing` (tidak tahu hasil dari sistem); saat aplikasi dibuka lagi: bila `currentVersionCode >= info.versionCode` → bersihkan berkas APK & state `Idle`; bila belum → kembali `ReadyToInstall` (boleh pasang lagi).
- **Kebersihan berkas:** `cacheDir/updates/muse-multi-<versionCode>.apk(.part)`. Saat cold start: hapus `*.part`; hapus APK yang versinya ≤ `currentVersionCode`. Unduhan tidak dilanjutkan antar proses (tanpa resume di v1.0).

### 5.4 Tooling rilis (`tools/publish`)
| Perintah | Fungsi | Tes |
|---|---|---|
| `keygen --out private.key --pub public.key` | hasilkan pasangan Ed25519 (PKCS#8 privat, SPKI publik base64) | `T-PUB-01` |
| `sign --apk app-release.apk --version-code N --version-name X --apk-url URL --min-supported M [--mandatory] --changelog ... --key private.key --out update.json` | hitung SHA-256 & ukuran berkas nyata; bentuk payload; tanda tangani; tulis amplop; validasi semua aturan §5.1 sebelum menulis | `T-PUB-02…05` |
| `verify --manifest update.json --apk app-release.apk --pub public.key` | verifikasi silang untuk CI | `T-PUB-06` |

Tes memakai **test vector RFC 8032 Ed25519** untuk memastikan implementasi tanda tangan benar, terpisah dari kunci produksi.

---

## 6. Kontrak Alur, Tiket Login, dan State per Layar

Bagian ini menjembatani use case (§3) dengan setiap tombol di layar (§8). Nama layar dan frame mengacu pada prototipe v1.2 (`design/screens.mjs`, `design/prototype.mjs`).

### 6.1 Tiket login & target penempatan
```kotlin
enum class LoginMode { NEW_PROFILE, QUICK_LOGIN, RELOGIN }
sealed interface LoginTarget {
  data object Home : LoginTarget
  data object GroupDraft : LoginTarget
  data class ExistingGroup(val groupId: String) : LoginTarget
}
data class LoginTicket(
  val accountId: String, val profileName: String, val mode: LoginMode,
  val target: LoginTarget, val placeholderName: String?, val startedAt: Long,
)
```
- `LoginSessionRegistry` adalah map in-memory app-scoped (`Mutex`): `put(ticket)`, `get(accountId)`, `remove(accountId)`. Tidak ada tabel Room untuk tiket: login adalah sesi WebView yang hidup di memori, dan `target` hanya bermakna selama layar Login hidup.
- Urutan `BeginNewAccountUseCase`: validasi draft → satu transaksi Room: insert `accounts` (`PENDING_LOGIN`, `orderIndex = min-1`, `pinIndex = NULL`, `isNew = 0`) → `registry.put(ticket)`. **Engine tidak dipanggil di sini.**
- Layar Login memanggil `engine.ensureProfile(profileName)` sebelum `loadUrl`; kegagalan → `CancelNewAccountUseCase` (baris + tiket dihapus; tidak ada purge bila profil belum pernah dibuat) → tampilkan pesan error.
- `CompleteLoginUseCase(accountId, identity: AccountIdentity?)` adalah satu-satunya pintu masuk `ACTIVE` untuk akun baru maupun relogin. Hasil (`CompleteResult`): `activated`, `renamedTo?`, `placedInGroupId?`, `groupMissing`, `undoOffered?`.

| Mode / target | Penempatan saat transisi pertama ke `ACTIVE` (satu transaksi) | Undo yang ditawarkan |
|---|---|---|
| `NEW_PROFILE` + `Home` | tetap di Beranda; `isNew = 1`, nama pilihan pengguna tidak ditimpa | `RemoveNewAccount(accountId)` |
| `QUICK_LOGIN` + `Home` | nama placeholder `Muse N` diganti `detectedName` bila valid & bisa dibuat unik (konflik → suffix ` 2`, ` 3`…); gagal → placeholder dipertahankan; `label` diisi `identityHint` bila kosong | `RemoveNewAccount(accountId)` |
| `NEW_PROFILE`/`QUICK_LOGIN` + `ExistingGroup(groupId)` | set `ACTIVE` + insert `group_members` posisi terakhir + `pinIndex = NULL` (satu transaksi). Grup sudah hilang → `groupMissing = true`, akun tetap `ACTIVE` di Beranda | `RemoveNewGroupMember(accountId, snapshot)` |
| `NEW_PROFILE` + `GroupDraft` | set `ACTIVE`, `isNew = 1`; **tidak** menambah membership; ViewModel Buat Grup menambahkan ID dari `CompleteResult` ke draft | tidak ada (Undo terjadi saat pembuatan grup) |
| `RELOGIN` (`NEEDS_LOGIN` → `ACTIVE`) | status `ACTIVE`; nama, membership, pin, urutan tidak berubah; tidak ada toast Undo | tidak ada |

- **Back di layar Login / batal:** `CancelNewAccountUseCase(accountId)` hanya berlaku bila akun masih `PENDING_LOGIN`. Dalam satu transaksi: hapus baris akun + tiket → insert `pending_purges(profileName, purgeAfter = now)` → `PurgeExecutor.runDue()`. Bila profil sudah diinstansiasi di proses ini, `deleteProfile` tidak bisa dijalankan sekarang → baris purge menunggu cold start; akun yang sudah `ACTIVE` (balapan dengan deteksi sukses) → `NoChange` dan UI kembali ke tujuan sukses.
- **Proses mati saat login:** registry hilang; akun tetap `PENDING_LOGIN` di Beranda (tidak ada membership grup yang menggantung). Bila pengguna membukanya lagi, `OpenSessionUseCase` membuka layar Login mode `RELOGIN` pada `profileName` yang sama sehingga cookie parsial ikut terbawa; sukses → `CompleteLoginUseCase` dengan target `Home`. Bila target awal adalah grup, pengguna dapat memindahkannya lewat Tandai → Masukkan ke Grup.
- **`isNew`:** diset `1` oleh `CompleteLogin`; dibersihkan oleh `OpenSession`, `TogglePinForSelection`, `MoveAccountsToGroup`, `AddMembersToGroup`, dan `CreateGroupUseCase` (semua anggota). Akun yang belum pernah dibuka tetap menampilkan tag `Baru` (termasuk saat masih menjadi draft anggota grup baru).
- `AbandonLoginUseCase(accountId)` dipakai untuk akun `PENDING_LOGIN` yang ditutup tanpa membatalkan/menyelesaikan login (mis. sisa proses mati): status → `NEEDS_LOGIN`, `isNew = 0`, akun tetap di Beranda.
- `IdentityExtractor` (bila Muse menampilkan nama/email di halaman akun) mengisi `AccountIdentity(detectedName?, identityHint?)`; semua opsional — tidak ada nama yang diwajibkan.

### 6.2 Draft Buat Grup
`CreateGroupDraft(name, memberIds: List<String>)` adalah state ViewModel + `SavedStateHandle` (bukan tabel DB).
- Setiap ID di `memberIds` adalah akun nyata di Room; tidak ada "akun draft". Akun baru hasil login dari dalam draft sudah `ACTIVE` di Beranda; tombol `Hapus <nama>` hanya mengeluarkan ID dari draft (akun tetap ada & tetap di Beranda).
- `addExisting(ids)` dedupe dan mengabaikan akun yang sudah ber-grup (kandidat sudah difilter di `ObservePickCandidatesUseCase`); `addNew(accountId)` append; `remove(id)`; `setName(raw)`.
- `CreateGroupUseCase(name, memberIds)` tetap memvalidasi ulang semuanya di dalam transaksi (nama valid & unik, ≥1 anggota, semua ada & belum ber-grup). `Conflict(MemberInGroup)` → ViewModel mem-filter ID yang sudah ber-grup dari draft dan menampilkan pesan.
- **Back** dari layar Buat Grup membuang draft; akun baru tetap di Beranda dengan `isNew = 1`. **Proses mati** → draft hilang; akun yang sempat login tetap di Beranda. Tidak ada efek samping lain yang perlu di-rollback.
- Setelah `CreateGroupUseCase` sukses: `isNew = 0` untuk semua anggota, draft dibersihkan, toast + Undo ditawarkan (§6.4). Undo membuat ulang snapshot sebelum mutasi, termasuk `pinIndex`, `orderIndex`, dan `isNew` tiap anggota.

### 6.3 Kontrak state per layar
| Layar (frame acuan) | UiState utama | Event / aksi | Backend utama |
|---|---|---|---|
| Beranda (`01`) | `HomeUiModel(items, unreadTotal, showCircles, activeUndo: UndoOffer?, query, searchOpen, mandatoryUpdate?)` + state lokal `accountMenu`, `renameTarget`, `deleteTarget` | buka akun/grup, `+`, menu, undo, cari, tahan lama baris/lingkaran akun (v1.0.5-dev), ubah preferensi via Pengaturan | `ObserveHomeUseCase`, `OpenSessionUseCase` / routing `openAccountById` (§6.8), `UpdateAccountUseCase`, `DeleteAccountsUseCase`, `TogglePinForSelectionUseCase`, `UndoManager`, `SearchAccountsUseCase`, `UpdateManager` |
| Sheet Tambah Akun (`02`), Sheet Menu (`03`), Sheet akun long-press Beranda (§6.8) | — (navigasi/aksi) | pilih opsi, batal; Sematkan/Lepas Sematan, Ubah Nama, Hapus Akun | `BeginQuickLoginUseCase`, `TogglePinForSelectionUseCase`, `UpdateAccountUseCase`, `DeleteAccountsUseCase`, atau navigasi |
| Buat Profil (`60`, `33`, `49`) | `ProfileDraft(name, label, avatarKey, target)`, `errors`, `submitting` | ketik nama/label, pilih swatch, CTA, back | `AccountValidator`, `BeginNewAccountUseCase` |
| Login resmi Muse (`61`, `63`, `34`, `50`) | `LoginUiModel(ticket, web: Loading/Content/Error, manualFallbackVisible)` | onPageFinished, deteksi login, popup, back, coba lagi | `ProfileEngine`, `SessionStateDetector`, `CompleteLoginUseCase`, `CancelNewAccountUseCase` |
| Sesi Muse layar penuh (`65`–`69`, v1.0.5-dev; §6.5) | `ChatScreen(accountId)`: `chatData: ChatUiModel?` (untuk akun/profil) + `SessionWebController?` + status host WebView | buka sesi, Back sistem/tombol kembali melayang, tautan/popup di dalam WebView | `ObserveChatUseCase`, `OpenSessionUseCase`, `SessionWebController` (`NavigationPolicy`, JS bridge), `ActivityPoller`, `UsagePoller`, `MuseNotifier.cancelMessage`, `ForegroundTracker` |
| Pengaturan (`23`, varian `78`–`96`) | `SettingsUiModel(prefs, update: UpdateState, cacheJob, lock: LockState?, aboutOpen, langSheetOpen)` + state lokal izin notifikasi & optimasi baterai | semua switch/baris/kartu pembaruan, sakelar Notifikasi Pesan, baris setelan izin/baterai | `PreferencesRepository`, `UpdateManager`, `ClearCacheUseCase`, `AppLockManager`, `NotificationPermission`, `MainActivity.requestNotificationPermission`, `MonitorController` |
| Sheet Bahasa (`77` dkk.) | bahasa terpilih | pilih opsi, batal | `SetLanguageUseCase` |
| Halaman Grup (`24` dkk.) | `GroupUiModel(detail: GroupDetailModel?, activeUndo)` | back, opsi, tambah anggota, buka anggota, undo | `ObserveGroupDetailUseCase`, `OpenSessionUseCase`, `UndoManager` |
| Sheet Opsi Grup (`25`), dialog Hapus Grup (`26`) | — | tambah, hapus grup, konfirmasi, batal | `DeleteGroupUseCase` |
| Sheet Tambah Anggota (`28`, `41`) | konteks `ExistingGroup(id)` atau `GroupDraft` | pilih akun lama, buat akun baru, batal | navigasi + target login |
| Pilih Akun / Anggota (`29`, `30`, `42`–`45`) | `PickUiModel(mode, candidates, selectedIds, cta)` | toggle baris, CTA Tambahkan, back | `ObservePickCandidatesUseCase`, `AddMembersToGroupUseCase` / draft |
| Buat Grup (`40`, `46`–`48`, `51`) | `CreateGroupDraft` + `errors` + `submitting` | nama, tambah anggota, hapus anggota, CTA, back | `GroupNameValidator`, `CreateGroupUseCase` |
| Tandai Akun (`04`–`07`, `70`) | `MarkUiModel(homeAccounts, selectedIds, selection: SelectionState, confirmDelete?)` | toggle, Hapus, Sematkan/Lepas Pin, Masukkan ke Grup, batal | `SelectionPolicy`, `DeleteAccountsUseCase`, `TogglePinForSelectionUseCase`, `MoveAccountsToGroupUseCase` |
| Sheet Pindahkan ke Grup (`11`–`13`, `74`) | `groups`, `count` | pilih grup, batal | `MoveAccountsToGroupUseCase` |
| Dialog Konfirmasi Hapus (`08`–`10`, `71`) | `ConfirmModel(title, body, confirmLabel, pendingIds, submitting)` | konfirmasi, batal | `DeleteAccountsUseCase` |
| Tentang, Panduan Login, Cari, WebView tidak didukung | `AppInfo`, query, `EngineSupport` | back, buka Play Store | `AppInfo`, `SearchAccountsUseCase`, `ProfileEngine.support()` |

### 6.4 Toast, Undo, dan finalisasi
- `UndoManager.current: StateFlow<UndoOffer?>`; `UndoOffer(id, message: UiText, action: UiText, command)`. UI menampilkan snackbar/toast saat `current != null`; tombol Urungkan memanggil `undo(offerId)` — `offerId` mencegah tap pada toast lama menjalankan perintah baru. Hanya **satu** slot global.
- Saat offer baru dibuat, perintah lama **difinalisasi** lebih dulu (dalam `ActionGate`, satu `Mutex`), lalu offer baru dipasang dan timer 5.000 ms dimulai ulang. Saat timer habis atau `dismiss()`, perintah difinalisasi. `undo()` yang sukses membatalkan timer, menjalankan aksi undo, dan mengosongkan slot. Semua finalisasi idempoten (ditandai `finalized`).

| `UndoCommand` | Aksi `undo()` (dalam satu transaksi + gate) | Aksi `finalize()` |
|---|---|---|
| `RestoreAccounts(snapshot)` | reinsert akun + membership + izin tertunda + `pinIndex/orderIndex` asli; hapus baris `pending_purges` terkait | `PurgeExecutor.runDue(profileNames)` |
| `RemoveNewAccount(accountId)` | hapus akun (dari login baru) + insert `pending_purges(purgeAfter = now)` → `runDue()` | — (akun baru dipertahankan) |
| `RemoveNewGroupMember(accountId, snapshot)` | hapus membership; pulihkan `pinIndex/orderIndex` (akun kembali ke Beranda, `isNew` tetap) | — |
| `RestorePin(entries: id→pinIndex?, isNew)` | pulihkan `pinIndex` dan `isNew` tiap akun (abaikan ID yang sudah tidak ada) | — |
| `RestoreMemberships(entries, groupId?)` | hapus membership yang ditambahkan; pulihkan `pinIndex/orderIndex/isNew` | — |
| `RestoreGroup(snapshot: group + memberships + akun)` | reinsert grup + membership + `orderIndex` grup; pulihkan `pinIndex/orderIndex` anggota (grup yang dihapus dulu) | — |
| `RemoveCreatedGroup(groupId, snapshot akun)` | hapus grup (cascade membership); pulihkan `pinIndex/orderIndex/isNew` anggota | — |

- Semua aksi memakai snapshot dari **sebelum** mutasi; bila ada baris hilang saat undo (mis. sudah dihapus proses lain), baris itu dilewati dan sisa undo tetap dijalankan.
- **Konflik nama saat Undo** (mis. akun/grup baru dibuat dengan nama sama selama jendela 5 dtk): `undo()` gagal dengan `Conflict(NameTaken)` → offer langsung difinalisasi (penghapusan tetap berlaku) dan UI menampilkan pesan; data tidak setengah dipulihkan (transaksi di-rollback).
- Teks toast dibangun dari template `UiText` berparameter (ID/EN): `toastAccountDeleted(name)`, `toastAccountsDeleted(n)`, `toastAccountPinned(name)`, `toastAccountsPinned(n)`, `toastAccountUnpinned(name)`, `toastAccountsUnpinned(n)`, `toastAccountMoved(name, group)`, `toastAccountsMoved(n, group)`, `toastMemberAdded(name, group)`, `toastMembersAdded(n, group)`, `toastGroupCreated(name)`, `toastGroupDeleted(n)`, `toastAccountAdded(name)`, `toastAccountAddedToGroup(name, group)`. Tidak ada teks Inggris "1 akun" yang salah bentuk (lihat `T-I18N-12`).
- Pindah layar tidak membatalkan jendela Undo; host toast berada di level Activity. Proses mati = Undo hilang (data sudah final); `pending_purges` dibereskan startup gate.

### 6.5 Kontrak layar sesi Muse layar penuh (v1.0.5-dev, top bar ringkas v1.0.6-dev)
Mulai v1.0.5-dev layar Chat/Sesi (`Routes.chat(accountId)`) **bukan lagi** layar Izin & Chat native dengan panel sesi 300 dp, kartu izin, feed chat, composer, preview bubble, atau chip token. Kontraknya kini:

- **Hanya untuk akun `ACTIVE`.** Semua pintu masuk (Beranda, Cari, anggota Halaman Grup, deep link notifikasi) memakai `openAccountById` (§6.8): akun `ACTIVE` → `Routes.chat(accountId)`, akun lain → `Routes.login(accountId)` (LoginScreen otomatis membuat tiket `RELOGIN` bila registry kosong).
- **Tata letak layar penuh + top bar ringkas (v1.0.6-dev).** Root `Column(fillMaxSize().background(p.bg).windowInsetsPadding(WindowInsets.safeDrawing))`: seluruh kolom (top bar + host WebView) berada di dalam safe drawing area — di bawah status bar/display cutout, di atas gesture/nav bar, dan terdorong keyboard (IME) — sehingga WebView tidak pernah tertutup sistem bar. Baris atas native ringkas (± 48–56 dp): `BackCircleButton` (lingkaran 38 dp, `contentDescription = "Kembali"`/`"Back"`) + nama tampilan akun (`17 sp`, bold, 1 baris, ellipsis) dengan padding start/end 16 dp, top/bottom 6 dp. Di bawahnya `WebViewSessionHost` mengisi sisa tinggi (`Modifier.weight(1f).fillMaxWidth()`), sehingga WebView dimulai di bawah top bar dan berakhir di atas gesture/nav bar (terverifikasi di emulator 1080×2400: top bar berada di bawah status bar; WebView bounds `[0,270][1080,2337]` dengan inset gestur 63 px). Tidak ada bottom bar, kartu izin, feed chat, composer, preview bubble, chip token, maupun panel sesi 300 dp.
- **Kepemilikan WebView & bridge.** `SessionWebController` dibuat untuk `profileName` akun saat data akun tersedia, memuat `SessionRequest.MUSE_HOME_URL` (`https://muse.ai/`), lalu di-attach ke `SessionJsBridge` selama layar hidup. `DisposableEffect` saat keluar memanggil `detach`, `flushCookies`, dan `destroy`; tidak ada WebView yang tertinggal. Popup/tautan mengikuti `NavigationPolicy` yang sama (§4.3).
- **Sesi & pelacakan tetap berjalan.** `LaunchedEffect(accountId)` memanggil `OpenSessionUseCase` (`lastOpenedAt=now`, `isNew=0`), `MuseNotifier.cancelMessage(accountId)`, dan mengisi `ForegroundTracker.openChatAccountId = accountId`; saat dispose tracker dibersihkan bila masih milik akun ini. Selama `attached && pageFinished && errorDescription == null`, loop tiap 1,5 dtk memanggil `ActivityPoller.refresh(false)` dan `UsagePoller.refresh(false)` (masing-masing tetap throttle ~5 dtk) sehingga token, izin, dan status sesi di Room tetap segar tanpa elemen UI native. Pembukaan sesi juga mengosongkan badge unread akun itu (`OpenSessionUseCase`) dan membatalkan notifikasinya; pratinjau pesan terakhir berasal dari gateway read-only (§3.7) dan tidak ditimpa snapshot DOM tanpa preview eksplisit.
- **Back sistem & tombol melayang.** `BackHandler(enabled = true)` dan tombol kembali melayang memanggil `SessionWebController.goBack()` lebih dulu: bila WebView dapat mundur (riwayat halaman) atau ada popup (`popupBack`/tutup popup) → `true`, aksi dikonsumsi dan layar tetap; bila tidak → `false`, `onBack()` memanggil `navController.popBackStack()` kembali ke layar asal (Beranda/Cari/Halaman Grup). Perilaku ini sama untuk tombol sistem maupun tombol melayang; tidak ada mutasi akun saat keluar.
- **State host WebView.** `WebViewSessionHost` menampilkan indikator loading sampai controller siap; error frame utama menampilkan overlay error dengan tombol coba lagi (`retryUrl = MUSE_HOME_URL`). Tidak ada kartu izin palsu atau panel native.
- **Backend lama dipertahankan sebagai internal.** `ObserveChatUseCase` tetap dipakai untuk memuat akun/profil sesi; `PermissionResponder` dan `ChatController` (mode `INJECT`) tidak lagi dirender atau dipanggil oleh layar sesi—izin situs dan pengiriman pesan dilakukan langsung di halaman Muse melalui WebView. Tes L0/L1 backend lama tetap dipertahankan sebagai kontrak internal.

### 6.6 State updater ↔ kartu "Pembaruan Online" di Pengaturan
| `UpdateState` | Tampilan kartu | Tombol | Catatan |
|---|---|---|---|
| `Idle`, `UpToDate`, atau `Available` dengan `hidden = true` | tidak dirender | — | `hidden` bila versi = `dismissedUpdateVersionCode` (non-wajib) dan bukan hasil cek manual |
| `Checking` (dipicu manual) | judul "Memeriksa pembaruan…" + indikator | — | otomatis tidak menampilkan apa pun |
| `Available(info, mandatory = false)` | "Versi <versionName> tersedia"; deskripsi `<changelog[0]> · <size>` | `Unduh` + `Nanti` | Nanti → `dismiss()` (§5.3) |
| `Available(info, mandatory = true)` | sama; label `Wajib` | `Unduh` saja | `dismiss()` ditolak; Beranda menampilkan lembar wajib sampai unduhan dimulai |
| `Downloading(percent, bytes)` | judul "Mengunduh… N%" + progress | `Batal` | percent monoton naik; batal → `Idle`, file dihapus; feedback "Pembaruan dibatalkan" hanya bila `cancelDownload()` mengembalikan `true` |
| `Verifying` | "Memverifikasi unduhan…" | — | dibatasi beberapa detik; tidak bisa dibatalkan |
| `ReadyToInstall` | "Siap dipasang · <size>" | `Pasang` (atau `Buka Izin` bila `needsPermission`) | APK sudah cocok SHA-256 & ukuran; tombol `Nanti` tidak dirender pada state ini |
| `AwaitingInstallPermission` | "Izinkan pemasangan aplikasi" | `Buka Izin` | membuka `ACTION_MANAGE_UNKNOWN_APP_SOURCES`; tombol memanggil `openInstallPermissionSettings()` lagi untuk membuka ulang pengaturan izin (state tetap); baris bawah menampilkan ukuran siap pasang |
| `Installing` | "Membuka pemasang…" | — | status akhir diketahui saat aplikasi dibuka lagi |
| `Failed(stage, error, retryable)` | pesan sesuai tahap (`CHECK`/`DOWNLOAD`/`VERIFY`/`PERMISSION`/`INSTALL`) | `Coba Lagi` (retryable) atau `Tutup` | `Tutup` → `resetError()`; untuk `CHECK` retry memanggil `check(manual = true)` |

- Ukuran berkas diformat `FileSizeFormatter` (ID/EN): `< 1 KB` → "N B"; `< 1 MB` → "N KB"; selain itu `x,y MB` (ID koma, EN titik) 1 desimal bila < 10 MB, tanpa desimal di atasnya; ≥ 1024 MB → GB (`T-I18N-11`). `changelog` kosong → deskripsi hanya ukuran.
- `UpdateManager.feedback: SharedFlow<UpdateFeedback>` untuk umpan balik baris `Cek Pembaruan` dan error ketukan `Unduh` (snackbar), terpisah dari kartu.
- Baris `Cek Pembaruan Otomatis` (switch, satu baris dapat di-tap) memanggil `SetAutoCheckUpdateUseCase`; saat nonaktif, subjudul baris `Cek Pembaruan` dan teks bawah kartu `Idle` memakai copy "Cek otomatis nonaktif"/"Auto-check is off". Baris `Cek Pembaruan` dinonaktifkan selama `Checking`/`Downloading`/`Verifying`/`ReadyToInstall`/`AwaitingInstallPermission`/`Installing`; baris `Unduh`, `Pasang`, `Buka Izin`, `Nanti`, dan `Batal` tetap dapat di-tap selama state-nya relevan.
- `check(manual = false)` dipanggil `UpdateScheduler.onColdStart()` setelah `StartupGate` selesai; `check(manual = true)` dari baris Pengaturan. Saat `Checking`/`Downloading`/`Verifying`, permintaan `check` diabaikan (tidak ada dua job paralel).
- Saat aplikasi dibuka kembali setelah `Installing`: `onAppStartup()` membandingkan `BuildConfig.VERSION_CODE` dengan versi target yang tersimpan di memori/file nama; bila sudah ≥ target → hapus APK, state `Idle`, emisi feedback "Pembaruan terpasang" (bila dilacak); bila belum → `ReadyToInstall` (dengan izin bila perlu).

### 6.7 Ringkasan penyesuaian setelah pendalaman rencana
Perubahan berikut sudah diterapkan ke bagian sebelumnya dan menjadi acuan final:
1. `pending_permissions.summary` + field `"summary"` pada payload ekstraksi (§2.1, §4.6); aturan preview grup mengikuti urutan anggota prototipe, `timeText` dari `previewAt` (§2.3).
2. `accounts.activityFetchedAt` + parameter `fetchedAt` pada `RefreshActivityUseCase` untuk menolak snapshot usang (§2.1, §3.4).
3. `BeginNewAccountUseCase` tidak lagi memanggil `engine.ensureProfile`; profil dibuat oleh `WebViewCompat.setProfile` saat WebView login dibuat; pembatalan memakai `CancelNewAccountUseCase` + antrean purge (§3.1, §6.1).
4. Semua baris `pending_purges` dibereskan saat cold start tanpa memandang `purgeAfter` (§3.2, §4.1).
5. `ClearCacheUseCase` tidak pernah menyentuh `cacheDir/updates/` dan tidak memerlukan `Conflict(UpdateInProgress)` (§3.3).
6. `setProfile` mengikuti Javadoc resmi AndroidX WebKit; `androidx.webkit:webkit` ≥ 1.9.0 (§4.1).
7. Verifikasi Ed25519 di Android memakai implementasi bawaan (BC/RFC 8032) karena `Signature("Ed25519")` platform baru ada di API 33+ dan belum konsisten; JDK 21 hanya untuk tooling (§5.1).
8. **v1.0.5-dev:** notifikasi realtime read-only lewat FGS `specialUse` + gateway Noise (§3.7); Room v2 `accounts.nameLocked` (§2.1); layar sesi menjadi WebView layar penuh dengan tombol kembali melayang dan Back berbasis riwayat WebView/popup (§6.5, §8.7); menu long-press Beranda untuk Sematkan/Lepas Sematan, Ubah Nama, Hapus Akun serta routing terpadu (`ACTIVE` → sesi penuh, lainnya → login resmi) (§6.8). Panel sesi 300 dp, kartu izin native, feed chat, composer, preview bubble, dan chip token di layar sesi dihapus dari UI.

### 6.8 Menu akun long-press Beranda & routing sesi (v1.0.5-dev)

**Routing terpadu `openAccountById(accountId)`**
- Dipakai oleh: tap baris akun dan lingkaran avatar di Beranda, hasil Cari, baris anggota Halaman Grup, dan deep link notifikasi. Alurnya: `db.accountDao().getById(id)` (tidak ada → abaikan); `acc.session() == ACTIVE` → `navController.navigate(Routes.chat(id))`; selain itu → `navController.navigate(Routes.login(id))`; keduanya `launchSingleTop = true`.
- Akun `NEEDS_LOGIN`/`PENDING_LOGIN` tidak pernah membuka `ChatScreen`; LoginScreen membuat tiket `RELOGIN` pada profil yang sama bila belum ada tiket di registry.
- **Deep link notifikasi:** `MainActivity` (extra `id.musemulti.app.extra.OPEN_ACCOUNT_ID`, `singleTask`) memproses `onCreate` dan `onNewIntent`: menyimpan `pendingChatAccountId`, menghapus extra dari intent, dan `MuseNotifier.cancelMessage(accountId)`. Di `MuseApp`, `LaunchedEffect(ready, pendingChatAccountId)` mencari akun **sebelum** mengosongkan `pendingChatAccountId` (mencegah efek dibatalkan oleh perubahan state sendiri), lalu menavigasi dengan aturan yang sama. Cold start sudah diverifikasi di emulator (proses mati → deep link → layar sesi terbuka → Back ke Beranda).

**Menu long-press (khusus Beranda; `combinedClickable`)**
- Tersedia pada **baris akun** (`home_row_<id>`) dan **lingkaran avatar akun** (`home_circle_<id>`) di Beranda. Tidak dipasang di Cari, Halaman Grup, Login, atau WebView sesi—long-press di WebView tetap milik situs Muse (tidak ada intersepsi).
- Sheet aksi menampilkan label bagian `AKUN`/`ACCOUNT`, nama akun saat ini, lalu opsi:
  1. **`Sematkan`/`Lepas Sematan`** (dinamis: `pinIndex != null` → `Lepas Sematan`/`Unpin`, selain itu `Sematkan`/`Pin`; subjudul sesuai) → menutup sheet, memanggil `TogglePinForSelectionUseCase(listOf(accountId))` (memakai ulang aturan pin massal §2.2/§3.2, termasuk `isNew=0`, snapshot undo, toast + pil `Urungkan` global 5 dtk). Gagal → toast `errPinFailed`; sesi tidak tersentuh.
  2. **`Ubah Nama`/`Rename`** → menutup sheet, membuka dialog `RenameAccountDialog` (judul `Ubah Nama Akun`, subjudul “Tampil di Beranda dan judul notifikasi.”, field terisi nama saat ini, IME Done, tombol `Batal`/`Simpan`). Validasi `AccountValidator.validateName` dengan pengecualian diri sendiri; nama akun lain dan semua nama grup di Beranda dianggap terpakai; error inline ID/EN (`Nama tidak boleh kosong.`, terlalu panjang, sudah dipakai, tidak valid). Simpan memanggil `UpdateAccountUseCase(id, name = normalized)` (single-flight `actionBusy`, tombol disabled + spinner); sukses menutup dialog, mengubah `nameLocked=true` sehingga login cepat berikutnya tidak menimpa nama, dan memperbarui judul notifikasi pesan aktif akun itu via `MuseNotifier.updateTitleIfActive(id, newName, lang)` tanpa mengubah `when`/tanpa bunyi ulang. Berlaku untuk semua jenis akun termasuk quick-login.
  3. **`Hapus Akun`/`Delete Account`** (opsi merah `destructive`) → menutup sheet, membuka `ConfirmDialog` yang sama dengan hapus massal untuk 1 akun: judul `deleteAccountsTitle(1, nama)`, isi `deleteAccountsBody` (“Sesi & pesan di akun ini ikut terhapus. Tindakan ini bisa diurungkan selama 5 detik.”), tombol `Batal` / `deleteAccountsConfirm(1)` (`Hapus 1 Akun`), `pending = actionBusy`. Konfirmasi memanggil `DeleteAccountsUseCase(listOf(id))` (single-flight) → snapshot undo 5 dtk + pil `Urungkan` dari `UndoManager`; sukses langsung `MuseNotifier.cancelMessage(id)`; watcher service membatalkan koneksi & `pruneNotificationCursors`; gagal → toast `errDeleteFailed`.
  4. **`Batal`/scrim/Back** → menutup sheet/dialog tanpa efek samping.
- Aksi rename/hapus/pin hanya mengubah Room/preferensi/notifikasi lokal; tidak pernah menyentuh server Muse atau cookie profil.

---

## 7. Strategi Pengujian Mendalam

### 7.1 Piramida pengujian & alat

| Level | Jalan di | Alat | Cakupan | Contoh suite |
|---|---|---|---|---|
| **L0 - Unit JVM murni** | `testDebugUnitTest`, tanpa Android | JUnit 4, Truth, `kotlinx-coroutines-test`, Turbine, MockWebServer (OkHttp) | validator, formatter, `SelectionPolicy`, `UndoManager`, `ManifestVerifier`, `VersionPolicy`, `UpdateManager` (fake fetcher/downloader/installer), `ActivityPayloadParser`, `SessionStateDetector`, `NavigationPolicy`, `PermissionResponder` (builder skrip & parser ack), `PinHasher`/`LockPolicy`, protokol gateway Noise/Protobuf + parser event & `PollPlanner` notifikasi, `AccountWatcher` (fake gateway), `PreviewPicker`/`PreviewSyncer`, `MuseScripts` (tanpa scraping `.sr-only`), tooling publish | `T-VAL`, `T-I18N`, `T-UND` (manager), `T-UPD-MAN`, `T-UPD-SM`, `T-PUB`, `T-SESS`, `T-EXT`, `T-LOCK`, `T-PREV`, `GatewayProtocolTest`, `ChatEventParserTest`, `AccountWatcherTest`, `PreviewSyncTest` |
| **L1 - Android di JVM (Robolectric)** | `testDebugUnitTest` dengan `unitTests.isIncludeAndroidResources = true`, SDK 34/35 | Robolectric 4.x, Room in-memory (SQLite nyata), DataStore file sementara, Compose UI Test (`createComposeRule`), `ShadowPackageManager`, `ShadowJobScheduler` | seluruh use case + transaksi Room (termasuk migrasi v2 `nameLocked` & v3 `previewFromGateway`), `RecordAccountPreviewUseCase`, penjadwalan `PreviewSyncScheduler`, DataStore (termasuk `notificationsEnabled` & `notifyCursors`), ViewModel, **tes tombol Compose** dengan backend nyata (Room/DataStore/UseCase) + fake engine/updater/network, kartu pembaruan, dialog, sheet, i18n string, intent installer | `T-ACC`, `T-GRP`, `T-SEL`, `T-PREF`, `T-CACHE`, `T-EXT`, `T-PREV`, `T-UI-*`, `T-INFO` |
| **L2 - Instrumented** | Emulator API 35 + Android System WebView terbaru (atau HP fisik via adb) | Compose `createAndroidComposeRule`, Espresso-Intents, UiAutomator, `GrantPermissionRule`, WebView nyata + MockWebServer HTTPS/HTTP khusus tes, `NotificationManagerCompat` | isolasi profil & cookie/localStorage/IndexedDB, popup, `setProfile`, `deleteProfile` + startup gate, izin situs, file chooser, download, ClearCache mempertahankan sesi, FileProvider/installer, Teks WebView tak membocorkan intent, smoke notifikasi (`NotifierSmokeTest`), probe gateway read-only dengan akun tersimpan (`GatewayProbeLiveTest`) | `T-INS-*`, `T-CACHE-I-*`, `NotifierSmokeTest` |
| **L3 - Manual perangkat uji** | Emulator API 35 (default pengguna) atau HP fisik + akun Muse nyata | Checklist §7.7 | login Meta nyata (email/HP, 2FA, popup FB/IG), persistensi setelah force-stop, update APK v1→v2 mempertahankan sesi, dialog sistem, notifikasi realtime (izin, monitor FGS, baseline senyap, notifikasi pesan masuk, deep link), sesi layar penuh + top bar/safe area, menu long-press Beranda, pratinjau Home realtime saat notifikasi OFF | `M1`-`M30` |

### 7.2 Test double, fixture, dan aturan deterministik

| Double / fixture | Perilaku yang wajib ditiru |
|---|---|
| `FakeProfileEngine` | Mencatat `ensureProfile`, `markInstantiated`, `purgeProfileNow`, `clearHttpCache`; **meniru aturan nyata**: `purgeProfileNow(name)` mengembalikan `FAILED(PROFILE_IN_MEMORY)` bila `name` sudah di `markInstantiated` di "proses" yang sama; `NOT_FOUND` bila tak dikenal; bisa dikonfigurasi melempar exception; `support()` dapat di-set `SUPPORTED`/`UNSUPPORTED(reason)` |
| `FakeClock` + `MutableTimeSource` | Waktu dinding untuk `now` (epoch ms) dan waktu virtual untuk `runTest`/`advanceTimeBy`; semua use case menerima `Clock`; tidak ada `System.currentTimeMillis()` di kode produksi |
| `SeqIdGenerator` | UUID deterministik berurutan (`id-1`, `id-2`, …) atau UUID seed; `profileName = "muse_" + accountId` |
| `FakeNetworkMonitor` | `StateFlow<Boolean>` online/offline yang bisa diubah tes |
| `FakeInstaller` | Mencatat `install(uri)`, `openInstallPermissionSettings()`; dapat diset `canRequestPackageInstalls`, `resolveActivity = null` |
| `FakeBiometricGate` / `FakeKeyguard` | Hasil `Success`/`Error`/`Cancel`/`Lockout` yang bisa diantrikan |
| `HostAllowlist` tes | Allowlist produksi + host `localhost`/`10.0.2.2` hanya untuk build debug/androidTest; `HttpUrl` di MockWebServer |
| `fixtures/muse/*.html` | Halaman tiruan: `login.html` (form login + judul "Masuk ke Muse"), `auth-redirect.html`, `home.html` (penanda login, saldo token, badge unread, kartu izin, preview), `permission-allow.html`/`permission-deny.html` (DOM berubah setelah tombol diklik + ack), `isolation.html` (set/baca cookie, localStorage, IndexedDB, Cache API, service worker), `popup-login.html` (membuka `window.open` ke halaman login di profil yang sama), `download.html`, `upload.html`, `media.html` (`getUserMedia`), `slow.html`, `xss.html` (teks berisi `<script>`, kutip, unicode bidi) |
| `MainDispatcherRule` | Mengganti `Dispatchers.Main` dengan `StandardTestDispatcher` untuk ViewModel |

Aturan deterministik:
- Tes JVM tidak pernah memakai `Thread.sleep`; waktu dimajukan lewat `advanceTimeBy`/`runCurrent`. Tes instrumented menunggu dengan `waitUntil(timeoutMillis = 5_000) { ... }`, bukan sleep.
- Setiap tes membuat database Room in-memory baru dan folder DataStore sementara sendiri (`TemporaryFolder`); tidak ada state statis yang bocor antar-tes.
- Semua test diberi judul `T-<AREA>-<nn>: <ringkasan>` (mis. `@DisplayName` di JUnit 4 lewat nama metode backtick `` `T-VAL-04 batas panjang nama 32 code point` ``).
- Skrip `tools/ci/test-id-map.mjs` (dijalankan setelah `testDebugUnitTest` & `connectedDebugAndroidTest`) memindai semua ID `T-…` di dokumen ini dan di laporan XML tes (nama tes), lalu gagal bila ada ID non-`[manual]` tanpa tes lulus. Matriks §8 juga dipindai (setiap baris wajib punya ID utama `T-UI-*` di kolom Tes; ID utama tidak boleh duplikat), dan total cakupan dilaporkan per bagian §8.

### 7.3 Kasus uji per modul

#### 7.3.1 Validator & penamaan (`T-VAL`)

| ID | Kasus | Ekspektasi |
|---|---|---|
| T-VAL-01 | `validateName("Studio")` | `Valid("Studio")` |
| T-VAL-02 | `"  Tim   Studio  "`, NBSP, tab, baris baru di tengah | NFC lalu whitespace dirapatkan & di-trim → `"Tim Studio"` |
| T-VAL-03 | `""`, `"   "`, hanya karakter kontrol | `Invalid(EMPTY)` |
| T-VAL-04 | 1 code point; 32 code point; 33 code point; `"👨‍👩‍👧‍👦"` (ZWJ, 7 code point) | 1 & 32 valid; 33 → `Invalid(TOO_LONG)`; emoji keluarga valid tanpa membuang ZWJ |
| T-VAL-05 | kontrol C0/C1, bidi U+202A–202E, U+2066–2069, U+200E/F; `"Tim Studio\u202E"`, `"Stu\ndio"` | kontrol & bidi dibuang; `"Tim Studio"`; newline jadi spasi → `"Stu dio"`; hasil kosong → `EMPTY` |
| T-VAL-06 | `"studio"` vs `"Studio"`; `"É"` vs `"é"` | `Invalid(TAKEN)` (lowercase Locale.ROOT setelah NFC) |
| T-VAL-07 | nama akun sama dengan nama grup & sebaliknya | `TAKEN` di kedua arah |
| T-VAL-08 | update nama sendiri `"Studio"` → `"studio"` | `Valid("studio")` (dikecualikan dari daftar taken) |
| T-VAL-09 | label `null`, `""`, `"   "` | `Valid(null)` |
| T-VAL-10 | label `" kerja@email.com "`; 48 code point; 49 code point; newline | trim; 48 valid; 49 `TOO_LONG`; newline jadi spasi |
| T-VAL-11 | label `"<script>alert(1)</script>"` (≤ 48) | disimpan literal apa adanya (tanpa eksekusi, tanpa escape ganda); karakter kontrol dibuang |
| T-VAL-12 | `"中文"`, `"العربية"`, `"हिन्दी"`, `"e\u0301"` (decomposed) | valid; NFC menyatukan `e` + combining; surrogate pair tidak terbelah |
| T-VAL-13 | `GroupNameValidator` dengan aturan sama + taken lintas grup & akun | hasil identik `validateName`; `"Tim Riset"` bentrok dengan akun `"tim riset"` |
| T-VAL-14 | `NameSuggester.placeholder(taken)` saat `"Muse"`, `"Muse 2"`, `"muse 3"` terpakai | → `"Muse 4"`; basis 32 code point + suffix tetap ≤ 32 |
| T-VAL-15 | `AvatarKey.from(raw)` untuk 6 kunci & nilai asing/kosong | 6 kunci valid; lainnya → fallback `indigo` + `invalid=true` |
| T-VAL-16 | `NameSuggester.unique(base, taken)` untuk nama terdeteksi login | `"Kerja"` + taken → `"Kerja 2"`, `"Kerja 3"`…; base 32 code point dipendekkan agar suffix muat |

#### 7.3.2 Format, bahasa, info (`T-I18N`, `T-INFO`)

| ID | Kasus | Ekspektasi |
|---|---|---|
| T-I18N-01 | `formatTokens(null)`; `0` | `null` → `null` (chip disembunyikan); 0 → `"0 token"` / `"0 tokens"` |
| T-I18N-02 | `1`, `480`, `715` ID & EN | `"1 token"` (ID & EN tunggal); `"480 token"` / `"480 tokens"` |
| T-I18N-03 | `1275`, `1000000`, `999`, `3992955550` (Long) | `"1.275 token"` / `"1,275 tokens"`; `"1.000.000 token"` / `"1,000,000 tokens"`; `999` tanpa pemisah; nilai miliaran: `"3.992.955.550 token"` / `"3,992,955,550 tokens"` |
| T-I18N-04 | bahasa tidak dikenal / `null` | fallback `id` |
| T-I18N-05 | label jumlah ID & EN: 0/1/2 | `"0 akun"`, `"1 akun"`, `"2 akun"`; `"0 accounts"`, `"1 account"`, `"2 accounts"`; `"1 dipilih"` / `"1 selected"`; `"dari 1 akun"` / `"of 1 account"`; ringkasan grup `"Grup · 3 akun · 480 token"` / `"Group · 3 accounts · 480 tokens"` |
| T-I18N-06 | waktu < 60 dtk; hari sama > 1 mnt; kemarin | `"Baru saja"` / `"Just now"`; `"HH.mm"` (mis. `"09.41"`); `"Kemarin"` / `"Yesterday"` |
| T-I18N-07 | 2–7 hari; 8 hari; beda tahun | `"2 hari lalu"` / `"2 days ago"`; tanggal pendek `"21 Des"` / `"Dec 21"`; tahun disertakan bila beda tahun |
| T-I18N-08 | batas tengah malam & DST di zona `Asia/Jakarta` (inject `ZoneId`) | 23.59 hari ini vs 00.01 hari berikutnya → hari ini / kemarin sesuai kalender lokal |
| T-I18N-09 | waktu di masa depan; `null` | masa depan → `"Baru saja"`; `null` → `""` |
| T-I18N-10 | kemarin 25–47 jam lalu (kalender, bukan 24 jam kaku) | tetap `"Kemarin"` sampai ganti hari kedua |
| T-I18N-11 | `FileSizeFormatter`: 512, 18432, 1_572_864, 18 MB, 1 GB, 0 | `"512 B"`, `"18 KB"`, `"1,5 MB"` / `"1.5 MB"`, `"18 MB"`, `"1 GB"`, `"0 B"` |
| T-I18N-12 | template toast ID & EN tunggal/jamak | `"Keluarga dihapus"` vs `"2 akun dihapus"`; `"1 account deleted"` vs `"2 accounts deleted"`; `"Bisnis ditambahkan ke Tim Studio"`; `"2 akun ditambahkan ke Tim Studio"` |
| T-INFO-01 | `AppInfo` dengan `BuildConfig` palsu (1.1.0/12) | `versionName="1.1.0"`, `versionCode=12`, `packageName="id.musemulti.app"` |
| T-INFO-02 | subjudul Tentang & kartu versi ID/EN | `"Versi 1.1.0 (12)"` / `"Version 1.1.0 (12)"` |

#### 7.3.3 Akun & login (`T-ACC`)

| ID | Kasus | Ekspektasi |
|---|---|---|
| T-ACC-01 | `BeginNewAccountUseCase(draft "Studio", Home)` | 1 baris `PENDING_LOGIN`, `profileName="muse_<uuid>"`, `orderIndex=min-1`, `pinIndex=NULL`, `isNew=0`; tiket `NEW_PROFILE/Home` terdaftar; **engine tidak dipanggil** |
| T-ACC-02 | Begin dengan nama invalid / sudah dipakai | `Failure(Validation)`; tidak ada baris, tidak ada tiket; engine tidak dipanggil |
| T-ACC-03 | Begin target `ExistingGroup(g)` ada / tidak ada | ada → baris + tiket; tidak ada → `Failure(NotFound)` tanpa baris |
| T-ACC-04 | Begin target `GroupDraft` | baris + tiket; tidak ada membership |
| T-ACC-05 | Begin gagal di tengah transaksi (insert error disuntik) | rollback total; tidak ada tiket tersisa; `profileName` tidak pernah dipakai ulang |
| T-ACC-06 | `BeginQuickLoginUseCase()` pertama | nama `"Muse"`, avatar `indigo`, tiket `QUICK_LOGIN/Home`, label null |
| T-ACC-07 | QuickLogin berikutnya saat `"Muse"` & `"Muse 2"` ada | → `"Muse 3"`; melewati nama terpakai; ≤ 32 code point |
| T-ACC-08 | `"Muse"` hanya ada di dalam grup | tetap dianggap terpakai → quick login memakai `"Muse 2"` |
| T-ACC-09 | Complete Home `NEW_PROFILE` dengan `detectedName="Akun Lain"` | `ACTIVE`, `isNew=1`, `updatedAt=now`, nama pengguna `"Studio"` **tidak** ditimpa; label = `identityHint` hanya bila kosong; tiket dihapus; `undoOffered=RemoveNewAccount` |
| T-ACC-10 | Complete `QUICK_LOGIN` dengan `detectedName` | `"Akun Kerja"` → rename; bentrok → `"Akun Kerja 2"`; kosong/invalid → tetap `"Muse"`; `detectedName` sama dengan placeholder → tanpa rename |
| T-ACC-11 | Complete pada akun yang sudah `ACTIVE` | `Success(NoChange)`; tidak ada perubahan timestamp/undo/tiket |
| T-ACC-12 | Complete target `ExistingGroup(g)` | satu transaksi: `ACTIVE` + membership posisi `max+1` + `pinIndex=NULL` + `orderIndex` tetap; `placedInGroupId=g`; undo `RemoveNewGroupMember` |
| T-ACC-13 | Complete target `ExistingGroup` yang sudah dihapus | `ACTIVE` di Beranda, `groupMissing=true`, tanpa membership; toast akun ditambahkan ke Beranda |
| T-ACC-14 | Complete target `GroupDraft` | `ACTIVE`, `isNew=1`, tanpa membership; `placedInGroupId=null` |
| T-ACC-15 | Complete akun `NEEDS_LOGIN` (relogin) | `ACTIVE`; nama/membership/pin/order tidak berubah; `undoOffered=null` |
| T-ACC-16 | Complete dipanggil bersamaan (detektor + fallback manual) | satu membership, satu `undoOffered`; panggilan kedua `NoChange` |
| T-ACC-17 | `AbandonLogin` pada `PENDING_LOGIN` / `ACTIVE` / tak ada | `NEEDS_LOGIN`, `isNew=0`, tiket dihapus / `NoChange` / `NotFound` |
| T-ACC-18 | `CancelNewAccount` pada `PENDING` (profil belum diinstansiasi) | akun dihapus, tiket dihapus, baris purge dibuat lalu `runDue` langsung menghapusnya (engine `deleteProfile` dipanggil sekali) |
| T-ACC-19 | `CancelNewAccount` profil sudah diinstansiasi / akun sudah `ACTIVE` | purge tertunda (baris tetap, engine tidak dipanggil ulang) / `NoChange` akun tetap |
| T-ACC-20 | `OpenSession`: akun ada; akun tidak ada | `lastOpenedAt=now`, `isNew=0`, `unreadCount=0` (v1.0.6-dev; `previewText`/`previewAt` dipertahankan), `sessionState` tetap, `startUrl="https://muse.ai/"`, `profileName` UUID; tidak ada → `NotFound` |
| T-ACC-21 | `UpdateAccount`: nama valid (termasuk beda kapitalisasi diri sendiri), bentrok, label, avatar | nama berubah & tervalidasi; bentrok → `TAKEN`; `profileName`, sesi, membership tidak berubah |
| T-ACC-22 | `SearchAccounts`: query kosong/spasi; `"kerj"` | semua item; cocok nama `"Kerja"` dan label `"kerja@email.com"` |
| T-ACC-23 | Search cocok nama grup / nama anggota grup | item grup muncul; anggota tidak muncul sebagai item akun terpisah |
| T-ACC-24 | Search `"cafe"` vs `"Café"`; tanpa hasil | cocok (diakritik diabaikan, NFD + buang combining mark); tanpa hasil → daftar kosong; urutan mengikuti Beranda |
| T-ACC-25 | `ObserveHomeUseCase` urutan & isi | pin (pinIndex) → grup (orderIndex) → akun lain (orderIndex); anggota grup tidak muncul di daftar akun; `pinned` tidak ganda |
| T-ACC-26 | ObserveHome re-emisi | berubah saat akun/grup/membership/izin/prefs berubah; data identik tidak memicu emisi (distinct) |
| T-ACC-27 | `unreadTotal` & ringkasan grup | Σ unread akun `ACTIVE` (termasuk anggota grup); `NEEDS_LOGIN`/`PENDING` = 0; totalTokens hanya token non-null; preview member pertama (izin → unread → pertama); `timeText` dari `previewAt` member preview |
| T-ACC-28 | Complete `QUICK_LOGIN` dengan `detectedName` berisi kontrol/bidi/33 code point dan `identityHint` 60 code point | `detectedName` disanitasi (kontrol & bidi dibuang, dipotong ≤ 32 code point) lalu dibuat unik; `identityHint` disanitasi & dipotong ≤ 48; hasil kosong → nama tetap placeholder / label tidak diisi; tidak ada kontrol/bidi tersimpan |
| T-ACC-29 | `BeginNewAccount("Studio", Home)` dipanggil dua kali saat baris pertama masih `PENDING_LOGIN` (belum login) | panggilan kedua → `Validation(TAKEN)` (akun `PENDING_LOGIN` ikut dihitung terpakai); tetap satu baris & satu tiket; tiket pertama tidak tertimpa |
| T-ACC-30 | Delete 1 akun non-pin | baris hilang, 1 baris `pending_purges` (`purgeAfter=now+5000`), snapshot undo, toast nama |
| T-ACC-31 | Delete 2 akun | 2 baris purge, snapshot lengkap, toast `"2 akun dihapus"` |
| T-ACC-32 | Delete akun pinned | pin akun lain tidak berubah; undo mengembalikan status pinned-nya |
| T-ACC-33 | Delete dengan ID asing / duplikat | ID asing → `NotFound` tanpa perubahan; duplikat → di-dedupe |
| T-ACC-34 | Delete daftar kosong | `Validation(EmptySelection)`; tidak ada purge |
| T-ACC-35 | Delete campuran pinned/unpinned + izin tertunda + (programatik) membership | snapshot menyimpan semuanya; tidak ada perubahan pada akun/grup lain |
| T-ACC-36 | Delete tidak menyentuh saldo, unread, tiket login, atau grup lain | nilai-nilai lain identik sebelum/sesudah |
| T-ACC-37 | TogglePin 1 unpinned | `pinIndex=max+1`, `isNew=0`, undo `RestorePin`, muncul di blok pin paling bawah |
| T-ACC-38 | TogglePin 1 pinned | `pinIndex=NULL`, kembali ke urutan non-pin |
| T-ACC-39 | TogglePin campuran (2 pinned + 1 unpinned) → semua pinned | pinned lama tidak berubah; yang belum pinned mendapat `pinIndex` berurutan mulai `max+1`; `pinAction=UNPIN`; undo memulihkan nilai lama |
| T-ACC-40 | TogglePin dengan input ID teracak | urutan pemberian `pinIndex` deterministik mengikuti urutan item di Beranda |
| T-ACC-41 | TogglePin ID asing / daftar kosong | `NotFound` atomik / `Validation(EmptySelection)` |
| T-ACC-42 | MoveAccounts 1 akun | membership posisi `max+1`, `pinIndex=NULL`, `orderIndex` tetap, `isNew=0`; akun hilang dari Beranda |
| T-ACC-43 | MoveAccounts 2+ akun (sebagian pinned) | posisi berurutan; semua `pinIndex=NULL`; snapshot untuk undo |
| T-ACC-44 | MoveAccounts ke grup tak ada / akun sudah ber-grup / ID asing / kosong | `NotFound` / `Conflict(AlreadyInGroup)` / `NotFound` / `Validation`, semuanya atomik |
| T-ACC-45 | MoveAccounts memindahkan akun terakhir yang belum ber-grup | Beranda kosong dari akun; grup tetap; unreadTotal tetap benar |
| T-ACC-46 | MoveAccounts dipanggil dua kali dengan ID sama (double tap) | panggilan pertama sukses; kedua → `Conflict(AlreadyInGroup)` tanpa perubahan, tanpa membership/offer ganda; snapshot undo dari panggilan pertama tetap berlaku |

#### 7.3.4 Grup (`T-GRP`)

| ID | Kasus | Ekspektasi |
|---|---|---|
| T-GRP-01 | Create grup 1 anggota | grup `orderIndex=max+1`, membership posisi 0, `pinIndex=NULL`, `isNew=0`, undo ditawarkan |
| T-GRP-02 | Create grup multi anggota | posisi sesuai urutan `memberIds`; semua hilang dari Beranda; anggota pinned ikut `pinIndex=NULL`, `isNew=0`; undo memulihkan `pinIndex/orderIndex/isNew` |
| T-GRP-03 | Create nama kosong / 33 code point / invalid | `Validation`; tidak ada baris grup/membership |
| T-GRP-04 | Create nama bentrok grup lain / akun | `Invalid(TAKEN)` |
| T-GRP-05 | Create tanpa anggota | `Validation(NoMembers)` |
| T-GRP-06 | Create dengan anggota sudah ber-grup | `Conflict(MemberInGroup)`; tanpa perubahan |
| T-GRP-07 | Create dengan anggota hilang | `NotFound`; tanpa perubahan |
| T-GRP-08 | Create dengan `memberIds` duplikat | dedupe; posisi rapat 0..n-1 |
| T-GRP-09 | AddMembers 1 akun | posisi `max+1`, `pinIndex=NULL`, `isNew=0`, keluar dari Beranda, undo |
| T-GRP-10 | AddMembers multi (ada pinned) | posisi berurutan; semua unpinned; snapshot pin/order |
| T-GRP-11 | AddMembers ID sudah ber-grup / kosong | `Conflict(AlreadyInGroup)` atomik / `Validation(EmptySelection)` |
| T-GRP-12 | AddMembers ke grup tak ada | `NotFound` |
| T-GRP-13 | AddMembersToGroup result beda dengan CompleteLogin `ExistingGroup` | keduanya menempatkan posisi terakhir; CompleteLogin memberi undo `RemoveNewGroupMember`, AddMembers memberi `RestoreMemberships` |
| T-GRP-14 | DeleteGroup 3 anggota | grup hilang, membership cascade; anggota urut posisi mendapat `orderIndex = minOrder - 3 + i`; `pinIndex=NULL`; snapshot undo |
| T-GRP-15 | DeleteGroup dengan anggota yang sebelumnya pinned | kembali unpinned di depan |
| T-GRP-16 | DeleteGroup 1 anggota; ada grup & akun lain | grup/akun lain tidak berubah; anggota kembali di depan akun non-pin |
| T-GRP-17 | DeleteGroup grup tak ada | `NotFound` |
| T-GRP-18 | DeleteGroup grup kosong (programatik) | sukses tanpa reassign; Undo menyisipkan grup kosong kembali |
| T-GRP-19 | DeleteGroup tidak mengubah token, unread, izin tertunda, sesi anggota | snapshot activity utuh |
| T-GRP-20 | Setelah DeleteGroup, urutan relatif akun non-pin lama dipertahankan | hanya blok depan yang bergeser |
| T-GRP-21 | `ObserveGroupDetail`: ada / tidak ada | anggota urut `position`; `null` bila grup hilang; re-emit saat membership/token/izin berubah |
| T-GRP-22 | Detail: token null & `dari N akun` | `totalTokens` hanya non-null; `tokenAccountCount` sesuai; `memberCount` = jumlah anggota; penjumlahan Long melampaui `Int.MAX_VALUE` tidak overflow |
| T-GRP-23 | Detail: preview & `hasPendingPermission` | mengikuti §2.3; `hasPendingPermission=true` bila salah satu anggota punya izin |
| T-GRP-24 | Detail setelah anggota logout | state `NEEDS_LOGIN`, unread 0, izin tertunda anggota itu hilang, `preview` pindah ke anggota berikutnya |

#### 7.3.5 Pilihan, Undo, Purge (`T-SEL`, `T-UND`, `T-PUR`)

| ID | Kasus | Ekspektasi |
|---|---|---|
| T-SEL-01 | seleksi kosong | `canDelete=false`, `canMove=false`, `pinAction=NONE` |
| T-SEL-02 | 1 akun belum pinned | `pinAction=PIN`, label `"Sematkan"`; `canDelete/canMove=true` |
| T-SEL-03 | 1 akun pinned | `pinAction=UNPIN`, label `"Lepas Pin"` |
| T-SEL-04 | campuran pinned + unpinned | `pinAction=PIN` (bukan semua pinned) |
| T-SEL-05 | semua terpilih pinned | `pinAction=UNPIN` |
| T-SEL-06 | ID grup / ID asing di selectedIds | diabaikan; semua asing → state kosong |
| T-SEL-07 | ID akun yang sedang di grup (bukan item Beranda) | diabaikan |
| T-SEL-08 | urutan `selectedIds` acak | state sama; `count` = jumlah unik |
| T-SEL-09 | akun terpilih dihapus/dipindah saat layar Tandai terbuka | ViewModel memangkas seleksi; tombol menyesuaikan |
| T-SEL-10 | label ID/EN & jumlah besar (mis. 12 dipilih) | `"12 dipilih"` / `"12 selected"`; enum tetap |
| T-UND-01 | Delete 2 akun → Undo dalam jendela | akun + izin + (membership) + `pinIndex/orderIndex` pulih persis; baris `pending_purges` terhapus; engine tidak dipanggil |
| T-UND-02 | Delete → jendela lewat → Undo | `undo()` → `false`; `finalize` memanggil `runDue`; profil belum diinstansiasi → `deleteProfile` dipanggil; sudah → baris tetap |
| T-UND-03 | Batas waktu: undo pada 4.999 ms dan 5.000 ms (waktu virtual) | 4.999 ms sukses; 5.000 ms ditolak & finalize |
| T-UND-04 | Undo ditekan dua kali | panggilan kedua `false`; tidak ada restore ganda |
| T-UND-05 | Undo Delete saat nama baru sudah dipakai objek lain | transaksi rollback; `Conflict(NameTaken)`; offer difinalisasi; akun tidak setengah pulih |
| T-UND-06 | Undo Delete saat baris `pending_purges` sudah hilang | restore tetap sukses; tidak error |
| T-UND-07 | Offer baru (pin B) saat offer delete A aktif | delete A difinalisasi (purge berjalan), offer B aktif; undo hanya memulihkan pin B |
| T-UND-08 | `dismiss()` manual | offer hilang; perintah difinalisasi sekali |
| T-UND-09 | `undo(staleOfferId)` setelah offer diganti | diabaikan; perintah baru tidak terpengaruh |
| T-UND-10 | Selama jendela delete aktif | `engine.purgeProfileNow`/`deleteProfile` tidak pernah dipanggil |
| T-UND-11 | `UndoManager` baru tanpa offer (simulasi proses mati) | `current=null`; data mengikuti state Room; `pending_purges` dibereskan startup gate |
| T-UND-12 | Undo TogglePin (PIN dan UNPIN) | semua `pinIndex` kembali persis (termasuk NULL) dan `isNew` pulih; akun yang hilang dilewati |
| T-UND-13 | Undo MoveAccountsToGroup | membership terhapus; `pinIndex/orderIndex/isNew` pulih; akun kembali ke posisi Beranda semula |
| T-UND-14 | Undo CreateGroup | grup & membership terhapus; `pinIndex/orderIndex/isNew` anggota pulih; anggota kembali ke Beranda |
| T-UND-15 | Undo AddMembers | hanya ID yang ditambah dilepas; `pinIndex/orderIndex/isNew` pulih; anggota grup lain tidak tersentuh |
| T-UND-16 | Undo DeleteGroup | grup + membership posisi semula + `orderIndex` grup pulih; `orderIndex/pinIndex` anggota pulih |
| T-UND-17 | Timer vs undo bersamaan; exception di `finalize` | `finalize` dipanggil tepat sekali; exception ditangkap & dicatat; slot tetap bersih |
| T-UND-18 | Dua coroutine (`offer` & `undo`) berjalan bersamaan | serialisasi `ActionGate`; hasil akhir konsisten, tanpa deadlock |
| T-PUR-01 | `runDue` profil belum diinstansiasi | `purgeProfileNow` dipanggil; `SUCCESS`/`NOT_FOUND` → baris dihapus |
| T-PUR-02 | `runDue` profil sudah diinstansiasi (fake menolak) | baris dipertahankan; `runDue` berikutnya tidak memanggil ulang tanpa perlu; tidak ada crash |
| T-PUR-03 | `deleteProfile` mengembalikan `false`/`NOT_FOUND` | baris dihapus (tidak ada yang perlu dibersihkan) |
| T-PUR-04 | `IllegalStateException`/exception saat purge | baris tetap, `attempts+1`, `lastError` aman (tanpa data sensitif), tidak crash |
| T-PUR-05 | `onColdStart` dengan campuran baris due & belum due | **semua** baris diproses berurutan; yang sukses dihapus |
| T-PUR-06 | Kegagalan satu profil saat cold start | profil lain tetap diproses; baris gagal dipertahankan; `StartupGate` selesai |
| T-PUR-07 | Cold start berikutnya setelah gagal | baris dicoba lagi; sukses → terhapus |
| T-PUR-08 | `StartupGate`: panggilan `ensureProfile`/buka sesi saat gate masih berjalan | menunggu (suspend) sampai gate selesai; tidak ada `getOrCreateProfile` sebelum purge |
| T-PUR-09 | `pending_purges` di-cancel oleh Undo sebelum `runDue` | baris terhapus; engine tidak pernah dipanggil |
| T-PUR-10 | `purgeAfter` dihitung dengan FakeClock; nama profil bukan `muse_*` / default | `purgeAfter = now + 5000`; profil default & nama tak valid ditolak sebelum memanggil engine |
| T-PUR-11 | Percobaan gagal ≥ 3× | tetap dipertahankan, `attempts` bertambah, flag `needsAttention` untuk laporan; alur UI tidak terblokir |
| T-PUR-12 | `runDue` & `onColdStart`/`addPendingPurge` bersamaan | diserialisasi `Mutex`; tidak ada double-delete yang menimbulkan exception tak tertangani |
| T-PUR-13 | CancelNewAccount (T-ACC-18) saat profil belum diinstansiasi | `runDue` memanggil `deleteProfile` sekali; baris hilang |

#### 7.3.6 Preferensi & pembersihan cache (`T-PREF`, `T-CACHE`, `T-CACHE-I`)

| ID | Kasus | Ekspektasi |
|---|---|---|
| T-PREF-01 | DataStore baru | `showCircles=true`, `darkTheme=false`, `language=id`, `autoCheckUpdate=true`, `lastUpdateCheckAt=0`, `dismissedUpdateVersionCode=0`, `appLockEnabled=false`, `autoLockTimeoutSec=60`, `pinHash/pinSalt=null` |
| T-PREF-02 | `SetShowCircles(false)` lalu `true` | Flow berubah; nilai bertahan setelah `PreferencesRepository` dibuat ulang pada file yang sama |
| T-PREF-03 | `SetDarkTheme` toggle | idem; nilai tersimpan `false` bawaan saat key belum ada |
| T-PREF-04 | `SetLanguage("en")`; string tersimpan `"fr"` (korup/logis tak dikenal) | `en` tersimpan; `"fr"` dibaca sebagai `id` tanpa crash |
| T-PREF-05 | Menulis nilai yang sama dua kali (idempoten) | tidak error; nilai & pemancaran konsisten |
| T-PREF-06 | Dua coroutine menulis key berbeda (`showCircles` & `language`) bersamaan | keduanya diterapkan (tidak ada lost update) |
| T-PREF-07 | File DataStore berisi byte acak (korup) | `ReplaceFileCorruptionHandler` memulihkan ke default, aplikasi tidak crash, log tanpa data sensitif |
| T-PREF-08 | Restart proses (instance baru, file sama) | semua preferensi bertahan |
| T-PREF-09 | `SetAutoCheckUpdate(false)`; scheduler memanggil `checkAuto()` | tidak ada pengecekan; saat `true` + `lastUpdateCheckAt` basi → pengecekan jalan |
| T-PREF-10 | `autoLockTimeoutSec` diset nilai tak sah (mis. 120) | ditolak/fallback 60; hanya `{0, 60, 300, 900}` yang valid |
| T-CACHE-01 | `cacheDir` berisi 3 file (total X byte) + 1 subfolder non-updates | semua terhapus; `freedBytes == X`; `cacheDir` sendiri tetap ada |
| T-CACHE-02 | `cacheDir/updates/` berisi `*.part` & `*.apk` (state Downloading/Ready/Failed) | tidak tersentuh & tidak dihitung; tidak ada error/Conflict |
| T-CACHE-03 | `engine.clearHttpCache()` mengembalikan `false` / melempar | `webViewCacheCleared=false`; penghapusan file tetap sukses |
| T-CACHE-04 | `engine.wipeSessionData` tersedia di fake | tidak pernah dipanggil (0 panggilan) oleh `ClearCacheUseCase` |
| T-CACHE-05 | Cache kosong; panggil dua kali | `freedBytes=0`, sukses, idempoten |
| T-CACHE-06 | Satu file gagal dihapus (disuntik error) | file lain terhapus; `freedBytes` hanya file sukses; tidak crash |
| T-CACHE-07 | Dua panggilan bersamaan (double tap) | diserialisasi; satu eksekusi nyata, panggilan kedua mengembalikan hasil yang sama/0 tanpa hitungan ganda |
| T-CACHE-08 | Threading | penghapusan file berjalan di dispatcher IO yang disuntik, bukan Main |
| T-CACHE-I-01 | Instrumented: profil A login (cookie + localStorage + IndexedDB di `isolation.html`) → `ClearCacheUseCase()` | semua data sesi A masih ada; halaman masih login |
| T-CACHE-I-02 | Instrumented: `clearHttpCache()` nyata lalu muat ulang halaman | cookie tetap dikirim ke server; sesi tidak logout |
| T-CACHE-I-03 | Instrumented: profil B setelah ClearCache | tetap login & tidak terpengaruh |
| T-CACHE-I-04 | Instrumented: APK siap dipasang di `cacheDir/updates/` → ClearCache | APK utuh (SHA-256 sama) & dapat dipasang |

#### 7.3.7 Ekstraksi, status sesi, izin, chat (`T-EXT`, `T-SESS`, `T-PERM`, `T-CHAT`)

| ID | Kasus | Ekspektasi |
|---|---|---|
| T-EXT-01 | Payload valid lengkap (dengan `summary`) | semua field terparse; `permission` terbentuk; snapshot valid |
| T-EXT-02 | Payload minimal `{schema:1, loggedIn:true}` | `tokens=null`, `unread=0`, `permission=null`, `preview=null`; valid |
| T-EXT-03 | `schema=2`, `"1"`, atau hilang | `Failure`; tidak ada perubahan data |
| T-EXT-04 | JSON rusak, kosong, array, `null` | `Failure`; `RefreshActivity` tidak dipanggil |
| T-EXT-05 | `tokens`: -1 / 1.000.000.001 / 12.5 / `"480"`; `unread`: -1 / 10.000 / 1.5 | `tokens` di luar integer rentang → `null`; `unread` di luar 0..9.999 → 0 |
| T-EXT-06 | String melebihi batas (81/81/121/161/201/161) + spasi & bidi | dipotong ke 80/80/120/160/200/160 code point; trim; kontrol & bidi dibuang |
| T-EXT-07 | Teks `"<script>alert(1)</script>"` & `"\"><img onerror=x>"` di `preview.text` | disimpan literal, tidak di-decode/dieksekusi; panjang tetap dibatasi |
| T-EXT-08 | `permission` tanpa `action`; `summary` kosong; `id` kosong | tanpa `action` → permission `null`; `summary` kosong → fallback `action`; `id` kosong → hash stabil dari (accountId, action, recipient, subject), sama untuk input sama |
| T-EXT-09 | `requestedAt`/`at`: negatif, 0, now+6 mnt, valid | nilai tidak valid/masa depan → diisi `now`; valid dipertahankan |
| T-EXT-10 | `loggedIn=false` + ada permission | snapshot logout; permission diabaikan |
| T-EXT-11 | Payload > 32 KB / nesting > 8 level | `Failure` cepat; parser tidak hang |
| T-EXT-12 | Field/tipe tak dikenal (objek ekstra, number untuk field string) | field asing diabaikan; tipe salah → fallback field; tanpa exception |
| T-EXT-13 | `RefreshActivity` happy (`fetchedAt` baru) | tokens (bila snapshot membawa; `tokens: null` mempertahankan saldo tersimpan), unread, previewText/At, activityFetchedAt ter-update; izin diganti; sinyal login `ACTIVE` |
| T-EXT-14 | `RefreshActivity` tanpa permission | izin lama terhapus; `hasPendingPermission` grup → false; preview kembali ke unread/read |
| T-EXT-15 | `RefreshActivity` sinyal logout | `ACTIVE→NEEDS_LOGIN`; unread=0; izin tertunda dihapus; tokens & previewText disimpan; `PENDING` tetap `PENDING` |
| T-EXT-16 | `fetchedAt` lebih lama / sama / lebih baru dari `activityFetchedAt` | lebih lama → no-op total; sama/lebih baru → diproses |
| T-EXT-17 | `RefreshActivity` untuk akun tak ada | `Failure(NotFound)`; tidak membuat baris baru |
| T-SESS-01 | URL `auth.meta.com` / `accountscenter.meta.com` (path apa pun) | sinyal `LOGGED_OUT` langsung (tanpa debounce) |
| T-SESS-02 | URL `muse.ai/login`, `/signin`, `/auth` | sinyal `LOGGED_OUT` langsung |
| T-SESS-03 | `muse.ai` selesai dimuat + `hasLoggedInMarker` | sinyal `LOGGED_IN` |
| T-SESS-04 | `muse.ai` selesai dimuat + `hasLoginForm`, tanpa marker login | sinyal `LOGGED_OUT` |
| T-SESS-05 | Kedua marker ada sekaligus | `INDETERMINATE` (tidak ada perubahan state) |
| T-SESS-06 | `about:blank`, halaman masih loading, host non-allowlist, child frame | `INDETERMINATE` |
| T-SESS-07 | Debounce: 1 sinyal `LOGGED_IN`, lalu sinyal ke-2 | setelah ke-1 state belum berubah; setelah ke-2 berturut → transisi |
| T-SESS-08 | `LOGGED_IN`, `INDETERMINATE`, `LOGGED_IN` | deret terputus → belum transisi |
| T-SESS-09 | Transisi terlarang `ACTIVE→PENDING_LOGIN`, `NEEDS_LOGIN→PENDING_LOGIN` | ditolak; state tetap |
| T-SESS-10 | `ACTIVE` + 1 sinyal `LOGGED_OUT` vs 2 sinyal berturut | 1 sinyal → tetap `ACTIVE`; 2 berturut (atau URL login/auth.meta) → `NEEDS_LOGIN` |
| T-SESS-11 | `onLoginDetected` saat transisi ke `ACTIVE` & sinyal berulang | dipanggil tepat sekali per transisi; setelah logout lalu login lagi → dipanggil lagi |
| T-SESS-12 | `forceActive()` manual: `PENDING`/`NEEDS_LOGIN`, `ACTIVE`, tanpa sesi | menjadi `ACTIVE` + callback sekali; `ACTIVE` → no-op; tanpa sesi → ditolak |
| T-SESS-13 | Dua instance detector untuk dua akun | state masing-masing independen |
| T-SESS-14 | Penjadwalan cek ulang `INDETERMINATE` | delay 1.500 ms, maks 3 percobaan, lalu berhenti tanpa mengubah state |
| T-SESS-15 | Judul multi-bahasa & versi selector | cocok case-insensitive ("Log in", "Masuk", "Sign in"); `MUSE_SELECTOR_VERSION` tersimpan di hasil sinyal |
| T-PERM-01 | `respond(ALLOW)` happy pada sesi palsu | skrip memakai selector berversi + ID ter-escape; ack ok; refresh dipaksa; izin hilang dari DB; hasil `Resolved(Granted)` |
| T-PERM-02 | `respond(DENY)` happy | idem; `Resolved(Denied)`; preview terbaru dari Muse |
| T-PERM-03 | ID tidak ada di `pending_permissions` | `AlreadyResolved` + refresh dipanggil |
| T-PERM-04 | Kartu izin sudah hilang di DOM (ack `notFound`) | `AlreadyResolved` + refresh; tidak error |
| T-PERM-05 | Ack tidak datang (timeout 5.000 ms virtual) | `Failed(Timeout)`; izin tetap; state tombol kembali `Pending` |
| T-PERM-06 | Halaman berpindah / sesi tertutup / JS error | `Failed(SessionUnavailable atau PageChanged)`; izin tetap |
| T-PERM-07 | Dua panggilan saat in-flight (double tap) | single-flight; panggilan kedua ditolak/diabaikan; satu eksekusi |
| T-PERM-08 | Ack sukses tetapi refresh gagal | `AckedRefreshFailed`; izin masih tampil; UI "menunggu pembaruan"; refresh berikutnya menyelesaikan |
| T-PERM-09 | `permissionId` aneh (`";alert(1)//`, newline, > 64 char) | ditolak validasi charset sebelum skrip dibuat; tidak pernah diinterpolasi |
| T-PERM-10 | Offline / error jaringan saat kirim perintah | `Failed(Network)`; izin tetap tertunda |
| T-PERM-11 | Ack terlambat datang setelah timeout | diabaikan; tidak mengubah state/DB |
| T-CHAT-01 | `sendMessage` pada sesi palsu dengan teks berisi kutip, newline, `</script>` | teks di-escape sebagai string JS; composer terisi; submit dipanggil; ack ok |
| T-CHAT-02 | Teks kosong/spasi; > 2.000 code point | `Validation(EMPTY)` tanpa menyentuh sesi; `Validation(TooLong)` (tidak dipotong diam-diam) |
| T-CHAT-03 | Sesi tidak `ACTIVE` / tidak terbuka | `Failure(SessionUnavailable)` |
| T-CHAT-04 | Gagal/timeout saat kirim | `Failure(Retryable)`; VM mempertahankan isi input |
| T-CHAT-05 | Feature flag `OPEN_SESSION` | `ChatController.sendMessage` → `Failure(Unsupported)`; UI menampilkan tombol buka sesi penuh |
| T-TOK-01 | Payload langganan live (`topupBalance=159718222`, `topupTotal=160000000`) | `tokensLeft=3.992.955.550`, `tokensTotal=4.000.000.000` (Long, > `Int.MAX_VALUE`) |
| T-TOK-02 | State `pending:true`, `pending:false` + error, pending dengan field sisa | `Pending` menang; `pending:false` tidak dianggap pending; `ok:false` → `Failure(kode)` |
| T-TOK-03 | Kode error `http_404`/`action_not_found` vs kode lain; kode aneh/tipe salah | Hanya dua kode pertama `actionRejected=true`; kode tidak valid → `unknown`; tidak ada bocoran teks halaman |
| T-TOK-04 | JSON rusak/array/`null`/skema salah/`ok` bukan boolean/`subscription` bukan objek/> 64 KiB | Semua `UsageRead.Failure` tanpa exception |
| T-TOK-05 | `topupTotal=0`; `balance>total`; `balance=0`; `balance=1`; nilai batas 1e12 | `0` → `(null,null)`; clamp ke total; 0 → 0 token; 1 → 25 token; 1e12 unit → 25e12 token tanpa overflow |
| T-TOK-06 | `topupTotal`/`topupBalance` negatif, string, pecahan, notasi ilmiah, null, hilang, > 1e12 | `Failure(UpdateRejected/Validation)` |
| T-TOK-07 | Parser penemuan: pending, id 40/64 hex, id 39/65/huruf besar/aneh/non-string, `ok:false`, skema salah | `Found` hanya untuk id valid; selain itu `NotFound(kode)` |
| T-TOK-08 | Validasi action id: 40/42/64 hex vs 39/65/huruf besar/non-hex/spasi/newline/quote/backslash/NUL | Valid hanya lowercase hex 40–64; id tidak valid → `buildFetchScript` = `null` |
| T-TOK-09 | Kontrak skrip fetch/read/discovery | Header `next-action` ber-id JSON-encoded, `accept: text/x-component`, `content-type`, body `[{"includeAgreement":true}]`, `credentials: same-origin`, `no-store`, abort 6500 ms, slot `window.__museMultiUsage`; read tanpa `fetch`; discovery hanya `/_next/static/` same-origin, `force-cache`, `credentials: omit` |
| T-TOK-10 | Poll sukses: fetch → read pending → read sukses | Delay 150 ms; persist `(acc,snapshot,now)`; `lastSnapshot`/`lastSuccessAt` terisi; error null |
| T-TOK-11 | Throttle otomatis 5 dtk, snapshot cache, dan `force=true` | Dalam jendela: tanpa panggilan bridge, kembalikan snapshot cache; force memanggil ulang; batas 14.999/15.000 ms |
| T-TOK-12 | Gagal setelah sukses (HTTP 500 lalu jaringan) | `lastSnapshot` & saldo DB tidak terhapus; `UpdateRejected(VALIDATION)` / `(NETWORK, retryable=true)`; log hanya kode, tanpa saldo |
| T-TOK-13 | Sesi tidak terbuka; gagal tanpa snapshot lalu dipanggil dalam throttle | `SessionUnavailable`; tidak ada panggilan bridge saat sesi tertutup; force tetap mencoba |
| T-TOK-14 | Bridge timeout saat mulai, sesi hilang, read error, state rusak, poll habis (`maxPolls=2`) | Kode `timeout`/`session`/`bad_payload`; poll habis → `NETWORK timeout`; delay 10 ms × 2 |
| T-TOK-15 | Fetch ditolak `action_not_found` → discovery menemukan id baru → retry sekali | Id baru disimpan via `onActionId`; fetch kedua memakai id baru; sukses; panggilan berikutnya langsung id baru; delay discovery 150 ms |
| T-TOK-16 | Discovery mengembalikan id yang sama dengan id saat ini | Tidak retry; `Failure(action_not_found)`; fetch hanya 1× |
| T-TOK-17 | Discovery gagal lalu `refresh` lagi dalam 60 dtk, lalu setelah 60 dtk | Cooldown mencegah discovery berulang; setelah 60 dtk discovery dijalankan lagi |
| T-TOK-18 | Bridge gagal saat memulai discovery | Error asli `action_not_found` dikembalikan; tidak crash; fetch hanya 1× |
| T-TOK-19 | Dua `refresh(force=true)` bersamaan saat read pertama tertahan | Panggilan kedua menunggu mutex; tidak ada fetch kedua sebelum slot pertama selesai; hasil dua-duanya benar |
| T-TOK-20 | Use case `refresh` mengembalikan `false` (akun hilang) | Poller tetap `Success`, `lastSnapshot` terisi, log menyebut akun hilang tanpa nilai saldo |
| T-TOK-21 | `UsageActionIdStore`: baca kosong/tidak valid/valid; update tidak valid vs valid | Fallback ke default untuk kosong/tidak valid; update tidak valid tidak menulis; update valid menulis dan dipakai |
| T-TOK-22 | `RefreshUsage` menyimpan saldo 3,99 miliar; lalu `RefreshActivity` dengan `tokens:null` | `accounts.tokens=3.992.955.550`; `updatedAt` terisi; identitas/urutan/sesi/unread tidak berubah; `RefreshActivity` mempertahankan saldo |
| T-TOK-23 | `RefreshUsage` saldo sama (no-op), berubah, lalu pool kosong (`null`) | Sama → `updatedAt` tidak berubah; berubah → tersimpan + `updatedAt`; `null` → chip disembunyikan |
| T-TOK-24 | `RefreshUsage` untuk akun terhapus; akun lain | `Failure(NotFound)`; akun lain tidak tersentuh; update akun yang ada hanya mengubah akun itu |

#### 7.3.8 Updater, tooling rilis, kunci aplikasi (`T-UPD-*`, `T-PUB`, `T-LOCK`)

| ID | Kasus | Ekspektasi |
|---|---|---|
| T-UPD-MAN-01 | Amplop valid ditandatangani kunci tes | payload terverifikasi & tervalidasi |
| T-UPD-MAN-02 | Ubah 1 byte payload | verifikasi gagal (`UpdateRejected(Signature)`) |
| T-UPD-MAN-03 | Ubah 1 byte signature; signature 63/65 byte | gagal |
| T-UPD-MAN-04 | Ditandatangani kunci lain (bukan `publicKey` yang ditanam) | gagal |
| T-UPD-MAN-05 | Amplop: field ekstra, field kurang, `schema≠1`, tipe salah, JSON invalid | gagal |
| T-UPD-MAN-06 | Base64 payload/signature invalid | gagal |
| T-UPD-MAN-07 | Payload > 16 KB; amplop > 24 KB | gagal sebelum parse payload (cek ukuran byte) |
| T-UPD-MAN-08 | `versionCode == current`; `< current` | `UP_TO_DATE` |
| T-UPD-MAN-09 | `versionCode > current`, `mandatory=false/true` | `AVAILABLE`; `effectiveMandatory = mandatory` |
| T-UPD-MAN-10 | `minSupportedVersionCode`: `> current`; `== current`; `> versionCode`; `0` | wajib; tidak wajib lewat min; manifest invalid; manifest invalid |
| T-UPD-MAN-11 | `minSupported == versionCode == current+1` | valid & wajib |
| T-UPD-MAN-12 | Field payload invalid: `versionName` kosong/25 char; `sha256` huruf besar/pendek/non-hex; `sizeBytes` 0 / > 300 MB; `apkUrl` http / userinfo / host asing / port asing; `changelog` 21 item / 201 char; `publishedAt` invalid | semuanya ditolak |
| T-UPD-MAN-13 | Field payload tak dikenal (strict) / payload bukan objek | ditolak |
| T-UPD-MAN-14 | Whitespace/urutan JSON payload diubah lalu ditandatangani ulang vs tidak | verifikasi atas byte payload apa adanya: yang ditandatangani ulang valid, yang diubah tanpa sign ulang gagal |
| T-UPD-MAN-15 | RFC 8032 test vectors (TEST 1–3) untuk `Ed25519Verifier` | verifikasi valid & menolak modifikasi; implementasi Android (BC/RFC 8032) lulus vector yang sama |
| T-UPD-MAN-16 | `ManifestFetcher`: 200 dengan body ≤ 24 KB (MockWebServer) | bytes envelope diterima utuh; header `Cache-Control: no-cache` terkirim |
| T-UPD-MAN-17 | Body > 24 KB saat streaming | berhenti membaca & `Failure`; tidak menyimpan seluruh body |
| T-UPD-MAN-18 | HTTP 500 / timeout / koneksi putus; HTTP 404 | retryable=true; 404 retryable=false |
| T-UPD-MAN-19 | Redirect: 3× HTTPS host allowlist; 4×; host asing; http; userinfo | 3× diikuti; sisanya gagal |
| T-UPD-MAN-20 | URL manifest `http://...` | ditolak sebelum request dibuat |
| T-UPD-SM-01 | Auto check: basi ≥ 24 jam & online & `autoCheckUpdate=true` | check jalan; sukses → `Available`/`UpToDate`, `lastUpdateCheckAt=now` |
| T-UPD-SM-02 | Auto check: < 24 jam; `autoCheckUpdate=false`; offline | tidak jalan; `lastUpdateCheckAt` tidak berubah |
| T-UPD-SM-03 | `onColdStart` dipanggil dua kali dalam proses sama | pengecekan otomatis hanya sekali |
| T-UPD-SM-04 | Manual check saat throttle & dismissed | tetap jalan; `UpToDate` → state `UpToDate` lalu `Idle` setelah 2 dtk + feedback; `lastUpdateCheckAt` diperbarui |
| T-UPD-SM-05 | Manual check gagal | `Failed(CHECK, retryable=true)`; `lastUpdateCheckAt` tetap; feedback error |
| T-UPD-SM-06 | `dismiss()` pada `Available` non-wajib | `dismissedUpdateVersionCode=vc`; state `hidden=true`; setelah restart auto check tetap hidden; manual check menampilkannya lagi di proses itu |
| T-UPD-SM-07 | Versi `vc+1` muncul setelah `vc` di-dismiss | tampil (tidak hidden) |
| T-UPD-SM-08 | `dismiss()` pada wajib | `Failure(CannotDismissMandatory)`; state tetap; `canDismiss=false` |
| T-UPD-SM-09 | `check()` saat Checking/Downloading/Verifying | diabaikan; satu job |
| T-UPD-SM-10 | `download()` sukses | progress monoton 0→100; file `muse-multi-<vc>.apk` ada, `.part` hilang; state `ReadyToInstall`; `needsPermission` sesuai fake |
| T-UPD-SM-11 | SHA-256 hasil unduhan salah | `Failed(VERIFY, retryable=true)`; file dihapus |
| T-UPD-SM-12 | Ukuran file beda dari `sizeBytes` (lebih pendek / panjang) | `Failed(VERIFY, retryable=true)` atau gagal saat streaming bila melebihi; file dihapus |
| T-UPD-SM-13 | HTTP 404/500 di tengah unduhan | `Failed(DOWNLOAD, retryable=true)`; file dihapus |
| T-UPD-SM-14 | Koneksi putus di tengah unduhan | `Failed(DOWNLOAD, retryable=true)`; `.part` dihapus; tidak resume |
| T-UPD-SM-15 | `cancelDownload()` saat Downloading; saat state lain | koneksi ditutup, `.part` dihapus, state `Idle`; state lain → diabaikan |
| T-UPD-SM-16 | `download()` sebelum `Available` / double tap | diabaikan / satu job |
| T-UPD-SM-17 | `install()` saat `ReadyToInstall` + izin ada | `FakeInstaller.install` dipanggil dengan URI content FileProvider; state `Installing` |
| T-UPD-SM-18 | `install()` tanpa izin → `onInstallPermissionResult`; `openInstallPermissionSettings()` ulang dari `AwaitingInstallPermission` | `openInstallPermissionSettings` dipanggil; izin true → install; masih false → tetap `AwaitingInstallPermission`; panggilan ulang hanya valid di `ReadyToInstall`/`AwaitingInstallPermission` dan tidak mengubah state |
| T-UPD-SM-19 | `resolveActivity` null | `Failed(INSTALL, retryable=false)` |
| T-UPD-SM-20 | Startup setelah `Installing`: versi sekarang ≥ target; belum | file dihapus & `Idle`; kembali `ReadyToInstall` |
| T-UPD-SM-21 | Cleanup cold start | `*.part` dihapus; `.apk` versi ≤ current dihapus; `.apk` versi > current dipertahankan; state `Idle` |
| T-UPD-DL-01 | `fileName(3)` | `muse-multi-3.apk`; nama `.part` = `muse-multi-3.apk.part` |
| T-UPD-DL-02 | `fileName` dengan nilai ekstrem/negatif | ditolak; tidak ada path separator di nama |
| T-UPD-DL-03 | `fileName` untuk versi besar (mis. 2.147.483.647) | string valid tanpa overflow |
| T-PUB-01 | `keygen` | PKCS#8 privat + SPKI publik berpasangan (sign/verify roundtrip); private key tidak dicetak ke stdout/log |
| T-PUB-02 | `sign` pada APK contoh | amplop valid; `verify` independen sukses; payload memuat SHA-256 & ukuran nyata berkas |
| T-PUB-03 | `sign` dua kali payload sama | signature Ed25519 identik (deterministik) |
| T-PUB-04 | `sign` input invalid (versionCode ≤ 0, versionName kosong/25, URL http, changelog > 20/200, minSupported > versionCode) | gagal dengan pesan jelas; file output tidak dibuat (tulis atomik) |
| T-PUB-05 | `sign` dengan APK tidak ada / path directory | gagal; tidak ada output parsial |
| T-PUB-06 | `verify` pada APK atau manifest yang diubah | exit non-zero + pesan; berkas valid → exit 0 |
| T-PUB-07 | Roundtrip lintas implementasi: envelope `:tools:publish` (JDK 21) → `ManifestVerifier` app (BC/RFC 8032) | verifikasi sukses untuk vector yang sama |
| T-PUB-08 | `sign` dengan kunci publik sebagai `--key` / kunci rusak | ditolak sebelum menulis output |
| T-LOCK-01 | Default | `appLockEnabled=false`, state `Unlocked` |
| T-LOCK-02 | `setEnabled(true, "123456")` | `pinHash` PBKDF2-HMAC-SHA256 + `pinSalt` 16 B tersimpan; tidak ada plaintext di prefs/DB/log; state `Unlocked` |
| T-LOCK-03 | Validasi PIN: 5 digit, 7 digit, huruf, kosong | `Validation`; hanya 6 digit angka |
| T-LOCK-04 | `verifyPin` benar vs salah; perbandingan waktu-konstan | true / false; implementasi memakai `MessageDigest.isEqual` |
| T-LOCK-05 | 5× salah berturut-turut lalu PIN benar saat lockout & setelah 30 dtk | lockout 30 dtk; PIN benar ditolak saat lockout; setelah 30 dtk diterima & counter reset |
| T-LOCK-06 | Sukses sebelum 5× gagal | counter kembali 0 |
| T-LOCK-07 | `changePin`: lama salah; lama benar + baru valid | gagal tanpa perubahan; hash & salt baru, PIN lama tidak berlaku |
| T-LOCK-08 | `LockPolicy`: background 30 dtk vs 61 dtk (timeout 60); timeout 0/300/900 | 30 → tidak lock; 61 → lock; 0 → lock segera; nilai lain mengikuti |
| T-LOCK-09 | Rotasi/background < 1 dtk | tidak lock bila timeout > 0 |
| T-LOCK-10 | Proses mati saat lock aktif lalu cold start | state `Locked` |
| T-LOCK-11 | Biometrik: sukses; gagal/cancel/error; tidak tersedia | Unlocked; tetap Locked + fallback PIN; tanpa crash |
| T-LOCK-12 | `lockNow()` | Locked di foreground; tombol back tidak menembus |
| T-LOCK-13 | Disable lock | butuh verifikasi PIN/biometrik; sukses → `appLockEnabled=false`, hash & salt dihapus |
| T-LOCK-14 | `autoLockTimeoutSec` invalid | fallback 60 & disimpan normal (lihat T-PREF-10) |
| T-LOCK-15 | UI: switch Kunci Aplikasi saat nonaktif → setup PIN; batal; aktif; row Kunci Otomatis | setup wajib sebelum aktif; batal → tetap nonaktif; sesudah aktif state mengikuti prefs; row menampilkan pilihan timeout (lihat T-UI-SET-13/14) |

#### 7.3.9 Instrumented (`T-INS-*`)

| ID | Kasus | Ekspektasi |
|---|---|---|
| T-INS-01 | `WebViewFeature.isFeatureSupported(MULTI_PROFILE)` di emulator target; di JVM `FakeEngine.un supported` | emulator target mendukung; `UNSUPPORTED` menampilkan layar "Perbarui Android System WebView" (diuji di UI test) |
| T-INS-02 | Isolasi cookie: profil A set `akun=A`; profil B buka halaman sama | B tidak melihat cookie; B set `akun=B`; A tetap A, B tetap B; bertahan setelah activity recreate |
| T-INS-03 | Isolasi localStorage, IndexedDB, Cache API, service worker | data A tidak terlihat di B; A tetap melihat datanya saat dibuka lagi |
| T-INS-04 | Popup login Meta (`popup-login.html` → `window.open`) | child WebView dibuat dalam activity yang sama; profil child sama dengan parent; cookie dari popup terbaca halaman utama; tidak bocor ke profil B |
| T-INS-05 | `deleteProfile` profil terinstantiasi (perilaku nyata) | melempar `IllegalStateException`; `PurgeExecutor.runDue` menahan baris; setelah proses di-restart (instrumentasi `am force-stop` atau langkah manual), startup gate menghapus profil sebelum WebView apa pun; `getAllProfileNames()` bersih |
| T-INS-06 | Urutan `setProfile` & child popup | `setProfile` sebelum `settings/loadUrl` sukses; `evaluateJavascript` sebelum `setProfile` melempar; `getProfile` mengembalikan nama yang benar |
| T-INS-07 | Izin situs (`getUserMedia` di `media.html`) | dialog native muncul; Tolak → `deny()` & halaman menerima error; Izinkan → runtime permission (GrantPermissionRule/izin palsu) → `grant()` |
| T-INS-08 | File chooser (`<input type=file>`) | memilih berkas → `Uri[]` kembali ke halaman; batal → `null`; mode multiple didukung |
| T-INS-09 | Download handler | URL & nama file disanitasi (≤ 120 char, tanpa `..`/`/`/`\`/kontrol, dedupe `(1)`); tersimpan di folder Download/MediaStore; `blob:`/`data:` mengikuti kebijakan yang diputuskan di B0 |
| T-INS-10 | Navigasi & link eksternal | host asing https → `OPEN_EXTERNAL` (terverifikasi Espresso-Intents); `javascript:`/`file:`/`content:`/`intent:` diblokir; `target=_blank` host allowlist → popup WebView |
| T-INS-11 | File access | `file:///android_asset/...` & `file:///sdcard/...` tidak dapat dimuat/difetch dari halaman |
| T-INS-12 | `ClearCache` (lihat T-CACHE-I-01…04) | cookie/localStorage/IndexedDB/APK utuh |
| T-INS-13 | `ApkInstaller` + FileProvider | `content://id.musemulti.app.fileprovider/updates/<file>.apk` dapat dibaca dan SHA-256 cocok; intent `ACTION_VIEW` resolve; MIME & flags benar; `ACTION_MANAGE_UNKNOWN_APP_SOURCES` resolve |
| T-INS-14 | Keamanan release | `WebView.setWebContentsDebuggingEnabled(false)`; `usesCleartextTraffic=false`; network security config tanpa cleartext; `allowBackup=false`; tidak ada `addJavascriptInterface` |
| T-INS-15 | Rotasi/multi-window di layar sesi | `recreate()` mempertahankan WebView yang sama (tidak reload; isian form login tidak hilang); popup ditutup saat sesi ditutup; tidak ada WebView leak |
| T-INS-16 | Back di layar sesi | `goBack()` riwayat dulu; popup ditutup dulu; baru keluar layar |
| T-INS-17 | Relaunch aplikasi | Room + DataStore + WebView profile persist; state `NEEDS_LOGIN`/`ACTIVE` konsisten |
| T-INS-18 | `PermissionResponder` + `RefreshActivity` end-to-end (`home.html` → `permission-allow.html`) | tekan Izinkan → halaman berubah → ekstraksi ulang → izin hilang dari DB & preview baru; tanpa runtime permission kamera |
| T-INS-19 | `NotifierSmokeTest` (v1.0.5-dev, L2): notifikasi pesan & monitor di emulator API 35 | Izin `POST_NOTIFICATIONS` diberikan; notifikasi pesan memakai kanal `muse_messages`, ID dalam rentang `0x4D550000..0x4D55FFFF`, judul nama akun, isi generik ID/EN, `when` dipertahankan saat rename (`updateTitleIfActive`), tanpa `hatch_sess`/isi chat, lalu dibatalkan; notifikasi monitor ber-ID `1001`, kanal `muse_monitor`, teks `Memantau N akun`/`Monitoring N accounts`/`Waiting for an active account`, ongoing |
| T-INS-20 | `GatewayProbeLiveTest` (v1.0.5-dev, L2): probe gateway read-only dengan akun Muse nyata tersimpan (kondisional, tidak untuk CI bersih) | Cookie profil dibaca ke memori di main thread dan tidak pernah dicatat; probe hanya panggilan baca (`chat.unread_count`, `sessions.list`, `chat.history`, `chat.subscribe`); handshake Noise sukses, status HTTP 200, minimal 1 record subscribe; log hanya `ProbeSummary` aman |

#### 7.3.10 Kebijakan navigasi & host (`T-NAV`)

| ID | Kasus | Ekspektasi |
|---|---|---|
| T-NAV-01 | `https://muse.ai/`, `https://www.muse.ai/x`, `https://a.b.muse.ai/` | `ALLOW_IN_WEBVIEW` |
| T-NAV-02 | `https://evil-muse.ai/`, `https://muse.ai.evil.com/`, `https://notmuse.ai/` | bukan allowlist → `OPEN_EXTERNAL` (https) |
| T-NAV-03 | `https://MUSE.AI/x`, `HTTPS://muse.ai/` | host & skema case-insensitive → `ALLOW_IN_WEBVIEW` |
| T-NAV-04 | `https://muse.ai./` (trailing dot), `https://muse.ai:8443/` | ditolak (host tidak dinormalisasi / port non-default) → `OPEN_EXTERNAL` |
| T-NAV-05 | `http://muse.ai/`, `http://a.muse.ai/`, `ws://muse.ai/`, `wss://muse.ai/` | `OPEN_EXTERNAL` (http tidak pernah dimuat di WebView) |
| T-NAV-06 | `https://muse.ai@evil.com/`, `https://user:pass@muse.ai/` | userinfo ditolak → `OPEN_EXTERNAL` |
| T-NAV-07 | `https://127.0.0.1/`, `https://10.0.0.1/`, `https://192.168.1.1/`, `https://[::1]/`, `https://localhost/` | IP literal/privat/loopback ditolak di build release → `OPEN_EXTERNAL` |
| T-NAV-08 | Host tes `http://10.0.2.2:8080/` & `http://localhost:8080/` | `ALLOW` hanya bila `BuildConfig.TEST_HOSTS_ENABLED=true` (debug/androidTest); flag `false` → ditolak (lihat `T-NAV-20`) |
| T-NAV-09 | `https://muse.ai%2eevil.com/`, IDN/homograph (mis. `muse` dengan huruf non-ASCII), host dengan spasi/backslash `https://muse.ai\\@evil.com/` | ditolak; tidak ada normalisasi yang membuatnya cocok allowlist |
| T-NAV-10 | `javascript:alert(1)`, `file:///sdcard/x.html`, `content://x/y`, `data:text/html,...` sebagai navigasi utama | `BLOCK` (tanpa memuat & tanpa melempar intent) |
| T-NAV-11 | `intent://...#Intent;scheme=https;package=com.app;end` dengan target `ACTION_VIEW` terpasang | `OPEN_EXTERNAL` sebagai `ACTION_VIEW` tanpa extras sensitif; komponen tidak eksplisit ke activity internal aplikasi |
| T-NAV-12 | `intent:` dengan `ACTION_SEND`/`ACTION_DELETE`, `component`/`selector` eksplisit, `clipData`, `S.browser_fallback_url` ke skema terlarang | `BLOCK`; tidak ada intent dilepas; fallback URL tidak diikuti otomatis |
| T-NAV-13 | `mailto:a@b.c`, `tel:+62811`, `sms:123`, `market://details?id=id.musemulti.app` | `OPEN_EXTERNAL` via intent yang cocok; tidak ada aplikasi penerima → `BLOCK` tanpa crash |
| T-NAV-14 | Skema asing `whatsapp://x`, `tg://x`, `custom-app://x`, `ftp://muse.ai/` | `BLOCK` (tidak ada di allowlist skema eksternal) |
| T-NAV-15 | `about:blank` dan `blob:https://muse.ai/<uuid>` | diizinkan hanya untuk WebView anak/popup (`isPopup=true`); di main frame → `BLOCK` |
| T-NAV-16 | Redirect HTTPS allowlist → allowlist lain (mis. `auth.meta.com` → `muse.ai`), lalu redirect ke host di luar allowlist | tiap hop dievaluasi ulang; hop allowlist `ALLOW_IN_WEBVIEW`; hop luar allowlist → `OPEN_EXTERNAL` dan host luar tidak pernah dimuat di WebView |
| T-NAV-17 | Popup `window.open('https://evil.com')` dari halaman Muse | tidak membuat WebView anak; dibuka sebagai tautan eksternal (atau diblokir bila skema terlarang); popup allowlist tetap di WebView anak |
| T-NAV-18 | Navigasi subframe (`isForMainFrame=false`) ke `https://evil.com`, `mailto:`, `intent:`, `javascript:` | `BLOCK`; iframe tidak pernah memicu intent eksternal maupun popup |
| T-NAV-19 | `target=_blank` / `window.open` ke https allowlist (`auth.meta.com`, `muse.ai`) | `OPEN_IN_CHILD_WEBVIEW` dalam profil & activity yang sama (popup) |
| T-NAV-20 | `BuildConfig.TEST_HOSTS_ENABLED=false` (build release) + URL `http://localhost:8080/`, `http://10.0.2.2:8080/`, `https://10.0.2.2/` | ditolak → `OPEN_EXTERNAL`; tidak ada host tes yang lolos di build release (diverifikasi juga oleh `T-INS-14`) |

#### 7.3.11 Performa (`T-PERF`)

| ID | Kasus | Ekspektasi |
|---|---|---|
| T-PERF-01 | Seed 300 akun + 30 grup (dataset sintetis); ukur `ObserveHomeUseCase` emisi pertama dan re-emisi setelah 1 perubahan izin di Robolectric JVM (warm-up 1×, ambil median 5×) | emisi pertama < 200 ms dan re-emisi < 50 ms di runner CI referensi; urutan, `unreadTotal`, dan preview benar; bila mesin CI lebih lambat, ambang dicatat di laporan (tidak menghapus tes) |

#### 7.3.12 Pratinjau Home selalu realtime & top bar sesi (v1.0.6-dev)

| ID | Kasus | Ekspektasi |
|---|---|---|
| T-PREV-01 | `ChatEventParser`: teks `display_text`/`text`/`content` di baris history/subscribe; metadata `snippet`/`updatedAtMs` daftar sesi | teks diekstrak dari top-level maupun payload; sesi primer membawa snippet + timestamp; baris tanpa teks → `null` |
| T-PREV-02 | `PreviewPicker.latest(events)` | memilih teks terlihat terbaru: balasan asisten non-komentar berstatus selesai atau pesan pengguna non-komentar; mengabaikan draft, komentar, status gagal, `delta.*`, dan baris tanpa teks |
| T-PREV-03 | Baseline `AccountWatcher` | memancarkan `onPreview` snippet sesi primer lebih dulu lalu pesan terlihat terbaru dari histori baseline (`limit=1`), keduanya `unreadDelta=0`; tidak ada notifikasi |
| T-PREV-04 | Event live `message.assistant` selesai & sweep histori | live → preview teks balasan + `unreadDelta=1` (hanya bila `deliver` benar-benar mengirim); sweep berikutnya tidak menggandakan unread/pesan yang sama (dedupe `SeenIdCache`) |
| T-PREV-05 | Akun ditekan (sedang dibuka di foreground) | `deliver` tidak dipanggil → preview tetap diperbarui dengan `unreadDelta=0`; pesan pengguna live → preview tanpa unread |
| T-PREV-06 | Sweep histori menemukan balasan baru; kegagalan preview | preview baru dipancarkan sekali dengan `unreadDelta` = jumlah balasan terkirim; exception `onPreview` ditangkap & log hanya nama kelas, tanpa isi chat |
| T-PREV-07 | `PreviewSyncer` (`PreviewSyncTest`) | sukses: `GET /api/session/list` → snippet sesi primer dicatat silent, sesi gateway ditutup; fallback: tanpa snippet → `GET /chat/history?limit=5` → teks terlihat terbaru; kegagalan satu akun tidak menghentikan akun lain; log hanya `account=<id>` + kelas exception, tanpa isi chat/kredensial |
| T-PREV-08 | `RecordAccountPreviewUseCase` | `cleanText` + potong ≤ 160 code point tanpa memecah code point; tolak akun non-`ACTIVE`/kosong; clamp timestamp masa depan (> now+5 mnt) dan `<=0` → now; increment unread clamp 9999; idempoten; preview lama `previewFromGateway=false` boleh diganti snippet gateway yang lebih lama, lalu urutan gateway `atMs >= previewAt` berlaku; tidak menulis bila tidak ada perubahan |
| T-PREV-09 | `RefreshActivity` dengan preview DOM `null` / ada | `null` → `previewText`/`previewAt`/`previewFromGateway` dipertahankan, token tetap; ada → menulis preview DOM & `previewFromGateway=false` |
| T-PREV-10 | `OpenSessionUseCase` | `unreadCount=0`, `lastOpenedAt=now`, `isNew=0`; `previewText`/`previewAt`/`sessionState` tidak berubah |
| T-PREV-11 | `PreviewSyncScheduler.update` (Robolectric `ShadowJobScheduler`) | `notificationsEnabled=false` → job `0x4D5601` periodik 15 menit, `PreviewSyncJobService`, `persisted=true`, network any; idempoten bila sudah ada; `true` → job dibatalkan |
| T-PREV-12 | `MuseScripts.extractScript` (v1.0.6-dev) | tidak ada fallback `.sr-only`; hanya selector preview eksplisit (`[data-testid="last-message"]`, `[data-preview-text]`, `.last-message`) yang menghasilkan `preview`; tanpa elemen itu `preview: null` |
| T-PREV-13 | Migrasi Room v2→v3 | `ALTER TABLE accounts ADD COLUMN previewFromGateway INTEGER NOT NULL DEFAULT 0`; akun lama tetap ada, `previewFromGateway=0` (diverifikasi di emulator dengan akun nyata; `PRAGMA user_version=3`) |

### 7.4 Tes tombol Compose (L1) — cara kerja & cakupan
- **Harness** `AppScreenTestRule` (Robolectric, `@Config(sdk=[35])`, `@GraphicsMode(NATIVE)`): merakit container aplikasi nyata dengan Room in-memory, DataStore di folder sementara, `FakeProfileEngine`, `FakeClock`, `SeqIdGenerator`, `FakeNetworkMonitor`, dan `SessionViewHost` palsu (pengganti WebView untuk layar Login/Sesi/Chat). `UpdateManager` memakai `MockWebServer` (manifest valid) atau fake fetcher yang dapat diskrip per tes. Navigasi memakai graph produksi; start destination diatur per tes.
- **Satu baris matriks §8 = satu tes UI** `T-UI-<SCR>-<nn>`: seed state lewat repository/use case → cari node via `testTag`/`contentDescription` → lakukan aksi (`performClick`, `performTextInput`, `performImeAction`, `performScrollTo`) → majukan `StandardTestDispatcher` → verifikasi (a) state Room/DataStore/engine palsu, (b) node/teks hasil, (c) rute/isi back stack. Untuk tombol mati: `assertIsNotEnabled()`. Untuk double-tap: dua `performClick()` sebelum idle → assert efek tunggal.
- **Tag minimum** (harus sama dengan label aksesibilitas/aria prototipe; v1.0.5-dev menyesuaikan layar sesi layar penuh & menu long-press): `nav_home`, `nav_settings`, `nav_add_pill`, `home_search`, `home_circles_add`, `home_circle_<id>`, `home_row_<id>`, `home_menu`, `home_undo`, `home_sheet_pin`, `home_sheet_rename`, `home_sheet_delete`, `home_rename_field`, `home_rename_save`, `home_delete_confirm`, `add_login`, `add_profile`, `add_group`, `add_guide`, `sheet_cancel`, `menu_group`, `menu_mark`, `pf_name`, `pf_label`, `pf_swatch_<key>`, `pf_cta`, `login_webhost`, `login_manual_fallback`, `chat_webhost`, `chat_back`, `upd_download`, `upd_later`, `set_circles`, `set_dark`, `set_lang`, `set_lock`, `set_autolock`, `set_manage`, `set_cache`, `set_check_update`, `set_about`, `set_notifications`, `set_notif_settings`, `set_battery`, `lang_id`, `lang_en`, `group_back`, `group_menu`, `group_add_member`, `group_member_<id>`, `group_undo`, `gmenu_add`, `gmenu_delete`, `gdel_cancel`, `gdel_confirm`, `addm_pick`, `addm_new`, `pick_row_<id>`, `pick_cta`, `cg_name`, `cg_add_member`, `cg_remove_<id>`, `cg_cta`, `mark_cancel`, `mark_row_<id>`, `mark_delete`, `mark_pin`, `mark_move`, `move_group_<id>`, `del_cancel`, `del_confirm`, `toast_undo`, `about_back`, `guide_back`.
- **ID utama per baris §8:** setiap baris matriks memiliki tepat satu ID tes utama, yaitu token `T-UI-*` pertama di kolom Tes (paling kiri). ID `T-UI-*` lain di kolom Tes atau kolom Backend adalah referensi silang/alur terkait, bukan tes baru. Skrip `test-id-map.mjs` memeriksa bahwa setiap baris punya ID utama dan tidak ada ID utama yang terpakai dua kali (total 174 ID utama).
- **Matriks bahasa & tema**: karena implementasi melokalkan semua layar (bukan hanya Beranda/Pengaturan seperti prototipe), tes `T-UI-I18N-01…03` merender setiap layar + sheet + dialog dalam `id` dan `en` serta memeriksa tidak ada teks keras Indonesia yang tersisa, pluralisasi `T-I18N-05`, dan label tombol aksi; `T-UI-THEME-01` memeriksa perpindahan tema tanpa restart dan status/navigation bar mengikuti.
- **Keterbatasan yang disengaja**: L1 tidak menjalankan WebView nyata; interaksi dengan halaman Muse diuji di L2 (`T-INS-*`) dan manual (L3). `SessionViewHost` palsu menampilkan state yang dikendalikan tes (Loading/Content/Error) sehingga alur ViewModel Login/Sesi tetap teruji di L1.

### 7.5 Uji lintas-modul & kasus tepi global

| Area | Kasus | Lapisan & tes |
|---|---|---|
| Double-tap semua tombol aksi | tambah, buat grup, login CTA, unduh, hapus, izinkan/tolak, pasang, cache, simpan PIN | L0 idempotensi use case + L1 `T-UI-*` (varian double-tap tercantum di kolom Hasil matriks); `T-ACC-16`, `T-PERM-07`, `T-UPD-SM-16`, `T-CACHE-07` |
| Rotasi / perubahan konfigurasi | form Buat Profil (draft), Buat Grup (draft + nama), Pilih Akun (seleksi), Tandai (seleksi), sheet/dialog terbuka, layar sesi (WebView sama, tanpa reload) | L1 SavedStateHandle (VM test) + L2 `T-INS-15` |
| Proses mati | saat login (`pending` tetap di Beranda), setelah hapus sebelum 5 dtk (purge saat cold start), saat unduhan (`.part` dibersihkan), saat draft grup (draft hilang, akun tetap), saat `Installing` | `T-ACC-09/13`, `T-PUR-05`, `T-UPD-SM-20/21`, L3 M10, M21 |
| Offline / jaringan buruk | Beranda & Pengaturan tetap jalan; layar sesi menampilkan error + Coba Lagi; ekstraksi gagal → stale; updater gagal ramah; izin gagal retryable | `T-SESS-06`, `T-PERM-10`, `T-UPD-SM-05/13/14/18`, L2 `T-INS-11` |
| Perubahan jam / zona waktu | Undo memakai timer monotonic (jam mundur tidak memperpanjang); `purgeAfter` & throttle memakai jam dinding; format relatif mengikuti kalender lokal | `T-UND-03`, `T-PUR-10`, `T-I18N-08`, `T-UPD-SM-01/02` |
| Penyimpanan penuh | unduh APK gagal dengan `StorageFull` (retryable) + `.part` dibersihkan; insert Room gagal → `Unexpected`, UI pesan ramah, tanpa korupsi | `T-UPD-SM-13` (varian), `T-ACC-05`, L3 M20 |
| Konkurensi | `ActionGate` (undo vs offer vs delete), `UpdateManager` mutex, DataStore mutex, double collect ViewModel | `T-UND-17/18`, `T-PUR-12`, `T-UPD-SM-09/16`, `T-PREF-06` |
| Data besar | 300 akun + 30 grup: emisi pertama `ObserveHome` < 200 ms di JVM; UI LazyColumn tanpa ANR; `unreadTotal`/urutan benar | tes performa `T-PERF-01` (L1, ambang longgar untuk CI) |
| Aksesibilitas | Semua kontrol punya `contentDescription`/label sesuai aria prototipe; target sentuh ≥ 48 dp; urutan fokus TalkBack masuk akal | L1 semantik (`T-UI-A11Y-01`), L3 M24 |
| Notifikasi perangkat (v1.0.5-dev) | Izin `POST_NOTIFICATIONS`, FGS `specialUse` + notifikasi monitor, boot/package-replaced, baseline senyap & kursor, dedupe, draft, komentar/gagal diabaikan, penekanan saat chat akun terbuka, judul rename, batal saat buka/hapus, deep link cold/warm | L0 `GatewayProtocolTest`, `ChatEventParserTest`, `AccountWatcherTest`; L1 `PreferencesRepositoryTest` (notif prefs/cursors), `T-ACC-21b`; L2 `NotifierSmokeTest`; L3 M25–M28 |
| Pratinjau Home selalu realtime & top bar sesi (v1.0.6-dev) | Snippet gateway (sesi + histori + live) saat notifikasi ON/OFF, foreground `ForegroundPreviewMonitor` tanpa loop restart, latar belakang `PreviewSyncJobService` (JobScheduler 15 mnt) hanya saat notifikasi OFF, unread lokal + clear saat buka sesi, urutan timestamp gateway vs preview DOM lama, `RefreshActivity` tidak menghapus preview saat DOM `null`, `.sr-only` dihapus, Room v3 `previewFromGateway`, top bar ringkas + `WindowInsets.safeDrawing` (status bar/cutout/IME/gesture) | L0 `ChatEventParserTest`, `AccountWatcherTest`, `PreviewSyncTest`, `ScriptsAndPollerTest`; L1 `RefreshAndObserveTest` (`RecordAccountPreview`, `OpenSession`, `RefreshActivity`, `PreviewSyncScheduler`); L3 M29–M30 |
| Bahasa perangkat vs bahasa aplikasi | Mengubah locale sistem tidak mengubah bahasa aplikasi; bahasa hanya berubah dari sheet Bahasa | `T-PREF-04`, `T-UI-LANG-05` |
| Backup & ekspor | `allowBackup=false`; tidak ada data WebView/DataStore di backup; tidak ada activity/service exported kecuali launcher | pemeriksaan manifest di `T-INS-14` + review statis |
| Intent & navigasi | `javascript:`, `file:`, `content:`, `data:` (main frame), `intent:` berbahaya diblokir; skema eksternal via allowlist; popup allowlist di WebView anak | `T-INS-10`, unit `NavigationPolicy` `T-NAV-01…20` |

Catatan: `NavigationPolicy` diuji terpisah di L0 (`T-NAV-01…20`): host persis vs subdomain (`evil-muse.ai` ditolak, `a.muse.ai` diterima), http ditolak, userinfo `user@host` ditolak, port non-443 ditolak, IP literal/privat ditolak, `intent:` hanya `ACTION_VIEW`, `mailto:`/`tel:`/`sms:`/`market:` → `OPEN_EXTERNAL`, `about:blank`/`blob:` hanya child, dan host allowlist tes tidak aktif di build release.

### 7.6 CI, cakupan, dan kriteria "hijau"

| Job CI | Isi | Lulus bila |
|---|---|---|
| `unit` (linux, JDK 21) | `testDebugUnitTest` + `lintDebug` + skrip `test-id-map.mjs` | semua tes L0/L1 lulus, lint 0 error (warning signifikan = 0), semua ID non-manual di dokumen ini punya tes lulus |
| `instrumented` (emulator API 35, `google_apis`, x86_64, AVD `muse_api35` yang dibuat di B0; akselerasi hypervisor — WHPX di PC Windows ini) | `connectedDebugAndroidTest` | semua `T-INS-*` & `T-CACHE-I-*` lulus; retry maksimal 1 untuk tes flaky terdokumentasi |
| `release-check` | `assembleRelease` + `apksigner verify` + `tools/publish verify` pada APK dummy + cek ukuran APK | build release R8 sukses, tanda tangan valid, manifest terverifikasi, ukuran dilaporkan |
| `docs-check` | tautan file & penomoran bagian (`PLAN.md`, `PLAN-BACKEND.md`, `design/README.md`) | tidak ada referensi § yang menggantung |

Target cakupan (Kover/JaCoCo, diukur pada `testDebugUnitTest` + L2 bila tersedia):
- Paket `domain`, `data`, `session` (logika murni), `update` (verifier/policy/FSM), `gateway` (protokol Noise/Protobuf + kontrol), `notifications` (parser, `PollPlanner`, watcher, notifier), `tools`: **baris ≥ 90%, cabang ≥ 85%**.
- Keseluruhan kode produksi (tanpa UI): **baris ≥ 85%**.
- UI: 100% baris matriks §8 punya tes `T-UI-*`; tidak ada target persentase baris untuk Compose.
- Pengecualian cakupan harus ditulis di laporan tes (mis. adapter Android tipis) — bukan diabaikan diam-diam.

### 7.7 Checklist uji manual perangkat uji (L3, wajib sebelum rilis — dijalankan di emulator API 35; HP fisik opsional)

| ID | Langkah | Lulus bila |
|---|---|---|
| M1 | Install APK release bersih → Beranda kosong → Tambah Akun → Profil Kosong ("Studio") → login akun Muse A (email/HP + 2FA) | Login selesai di WebView; otomatis kembali ke Beranda; akun `Studio` `ACTIVE`, token/unread/preview terisi; toast + Urungkan tampil |
| M2 | Tambah Akun → Login Akun Muse → login akun B memakai popup Facebook/Instagram | Popup tampil dalam aplikasi; login selesai; akun B bernama benar (atau `Muse N`); tidak ada kebocoran sesi |
| M3 | Force-stop aplikasi → buka lagi → buka A lalu B | Keduanya langsung masuk tanpa login ulang; chat/riwayat tidak tertukar |
| M4 | Logout dari Muse pada A (di layar sesi) → kembali ke Beranda | A `NEEDS_LOGIN` (titik merah, "Sesi berakhir"); B tetap `ACTIVE`; unread A = 0 |
| M5 | Buka A → login ulang akun yang sama | A `ACTIVE` lagi; nama/grup/pin tidak berubah |
| M6 | Profil Kosong dengan label "kerja@email.com" dan tiap swatch warna | Avatar, monogram, label tampil sesuai; label tidak dipakai untuk login |
| M7 | Buat Grup "Tim Riset" berisi 1 akun lama + 1 akun baru (login di dalam draft), lalu Back sebelum CTA; ulangi dan tekan CTA | Back membuang draft tetapi akun baru tetap di Beranda; CTA membuat grup, anggota hilang dari Beranda, toast + Urungkan |
| M8 | Halaman Tim Studio → Tambah Anggota → Buat Akun Baru (login) → berhasil → Urungkan | Anggota baru masuk grup; Urungkan mengembalikannya ke Beranda (akun tetap `ACTIVE`, badge `Baru`) |
| M9 | Tandai → Hapus 1 akun → Urungkan (< 5 dtk) → buka akun itu | Akun kembali di posisi semula; sesi masih login (langsung masuk) |
| M10 | Tandai → Hapus 1 akun → tunggu > 5 dtk → force-stop → buka lagi | Akun tidak ada; data profil lama terhapus oleh startup gate (cek `getAllProfileNames`/log debug); akun lain utuh |
| M11 | Tandai: multi-pilih campuran pinned/unpinned → Sematkan; ulangi → Lepas Pin; Pindahkan ke Grup | Urutan pin/urutan Beranda sesuai aturan §2.2; toast + Urungkan memulihkan posisi persis |
| M12 | Pengaturan: matikan Baris lingkaran, nyalakan Tema Gelap, ganti bahasa ke English; restart | Semua layar mengikuti (gelap/terang, ID/EN); Beranda tanpa baris lingkaran; preferensi bertahan |
| M13 | Pengaturan → Hapus Cache; sementara itu unduhan update siap dipasang | Toast jumlah byte; semua akun tetap login; APK update tidak terhapus |
| M14 | Buka sesi Muse → picu permintaan kamera/mikrofon → Tolak; ulangi → Izinkan | Dialog konfirmasi native muncul; Tolak menolak situs; Izinkan meminta izin runtime lalu situs mendapat akses |
| M15 | Unggah file dari halaman Muse; unduh file dari tautan Muse | Chooser sistem tampil & file terkirim; unduhan tersimpan dengan nama aman (atau diarahkan ke browser sesuai keputusan B0) |
| M16 | Klik tautan pihak ketiga, `target=_blank` ke host Muse, lalu tombol Back sistem di layar sesi | Tautan asing membuka browser/Custom Tab; tautan Muse tetap di WebView anak; Back menelusuri riwayat lalu keluar layar |
| M17 | Update: naikkan versi manifest staging → buka aplikasi (auto) → Nanti → Cek Pembaruan → Unduh → selesaikan → Pasang → izin sumber tidak dikenal → kembali → Pasang → buka aplikasi baru | Banner muncul otomatis & setelah cek manual; Nanti menyembunyikan; progress berjalan; APK terverifikasi; pemasang sistem terbuka; aplikasi ter-upgrade; semua akun/grup/sesi utuh |
| M18 | Staging: manifest dirusak 1 byte; APK di-hash ulang salah; URL http | Ditolak dengan pesan jelas; tidak ada file tersisa; aplikasi lama tetap berjalan |
| M19 | Staging: manifest `minSupportedVersionCode > versi terpasang` | Update wajib: tanpa tombol Nanti, tidak bisa ditutup, Beranda menampilkan lembar wajib sampai Unduh dimulai |
| M20 | Mode pesawat: buka aplikasi, buka akun, cek pembaruan, Hapus Cache | Tidak crash; pesan ramah; Beranda/Preferensi tetap berfungsi |
| M21 | Rotasi + multi-window saat login/percakapan; bunuh proses saat login di tengah jalan lalu buka lagi | WebView tidak reload saat rotasi; akun `PENDING_LOGIN` muncul di Beranda dan bisa dilanjutkan login di profil yang sama |
| M22 | (Bila kunci aplikasi P1 aktif) aktifkan PIN → background 1 menit → buka; PIN salah 5×; biometrik; force-stop | Terkunci sesuai timeout; lockout 30 dtk; biometrik membuka; setelah force-stop tetap terkunci |
| M23 | 20+ akun & 5+ grup: scroll Beranda/Halaman Grup, buka/tutup beberapa sesi | Mulus, tanpa ANR, urutan & badge benar |
| M24 | TalkBack: telusuri Beranda → Tandai → Hapus → dialog; Pengaturan; sheet; menu long-press Beranda; tombol kembali melayang sesi | Setiap kontrol terbaca label yang jelas; aksi dapat dijalankan tanpa melihat layar |
| M25 | v1.0.5-dev: Pengaturan → nyalakan `Notifikasi Pesan` (izinkan dialog `POST_NOTIFICATIONS` di Android 13+) → jalankan di latar belakang → matikan lagi | Izin ditolak → toast + preferensi tetap off; diizinkan → pref on, FGS `MuseMonitorService` jalan, notifikasi monitor `Memantau N akun` (kanal low, ongoing, ID 1001); baris `Optimasi Baterai` muncul dan membuka setelan; toggle off → service berhenti & semua notifikasi pesan hilang; reboot/`MY_PACKAGE_REPLACED` memulai ulang service bila pref on |
| M26 | v1.0.5-dev: buka akun `ACTIVE` dari Beranda (baris & lingkaran avatar), Cari, dan notifikasi | WebView Muse memenuhi layar edge-to-edge tanpa header/panel/kartu izin/feed/composer/chip token native; hanya tombol kembali melayang transparan ±38 dp; Back sistem & tombol melayang menutup popup → mundur riwayat WebView → baru kembali ke layar asal; buka akun `NEEDS_LOGIN`/`PENDING_LOGIN` masuk alur Login resmi (`RELOGIN`); deep link notifikasi saat proses mati (cold start) & saat aplikasi hidup (warm) membuka sesi akun |
| M27 | v1.0.5-dev: di Beranda tahan lama (long-press) baris akun dan lingkaran avatar; coba Sematkan/Lepas Sematan, Ubah Nama (kosong, nama terpakai, valid), Hapus Akun → Batal; long-press di WebView sesi | Sheet berisi Sematkan/Lepas Sematan (dinamis), Ubah Nama, Hapus Akun (merah), Batal; pin menampilkan toast + `Urungkan` dan tag `Disematkan`; rename tervalidasi, tersimpan di Beranda, judul notifikasi aktif ikut berubah; nama quick-login yang diubah manual tidak ditimpa login berikutnya; Hapus menampilkan dialog konfirmasi & `Urungkan` 5 dtk; long-press di WebView tidak membuka sheet |
| M28 | v1.0.5-dev: dengan izin notifikasi & pref aktif, tunggu pesan assistant selesai baru masuk ke akun `ACTIVE` (bukan baseline riwayat lama, bukan draft/komentar) | Tidak ada notifikasi untuk riwayat lama saat pertama aktif (baseline senyap); pesan baru memunculkan 1 notifikasi per akun di kanal `muse_messages` (importance high) berjudul nama tampilan akun & isi generik `Pesan baru masuk`/`New message` tanpa isi chat; akun yang sedang dibuka tidak berbunyi tapi kursor tetap maju; ketuk notifikasi → sesi layar penuh akun itu & notifikasi hilang; hapus akun/keluar membatalkan notifikasi |
| M29 | v1.0.6-dev: dengan Notifikasi OFF, buka Beranda dengan akun `ACTIVE` yang punya pesan terakhir | Baris Beranda menampilkan snippet pesan terakhir dari gateway (1 baris, ellipsis) + waktu relatif, bukan teks fallback `Sesi aktif · siap menerima pesan.`/`Session active · ready for messages.`; selama aplikasi foreground `PreviewMonitor` berlangganan gateway read-only (log aman tanpa isi chat); membuka sesi lalu kembali tidak menimpa snippet dengan teks DOM pendek; badge unread kembali 0 setelah sesi dibuka; kembali ke latar belakang → `dumpsys jobscheduler` menunjukkan job `5068289` (`PreviewSyncJobService`) pending, periodik 15 mnt, persisted, network any |
| M30 | v1.0.6-dev: buka layar sesi akun `ACTIVE` di emulator 1080×2400, lalu buka keyboard di halaman Muse; putar/uji gesture bar | Top bar native ringkas (tombol kembali lingkaran + nama akun) tampil di bawah status bar; WebView dimulai di bawah top bar dan berakhir di atas gesture/nav bar (`bounds` pada `uiautomator dump`), tidak tertimpa cutout; konten terdorong ke atas saat keyboard muncul; tidak ada panel 300 dp/kartu izin/feed/composer/chip token; tombol kembali & Back sistem menelusuri riwayat WebView lalu kembali ke Beranda |

---

## 8. Matriks Kontrol → Fungsi Backend → Tes

Setiap baris adalah satu tes UI `T-UI-<SCR>-<nn>` (L1, Compose-Robolectric dengan backend nyata + `SessionViewHost` palsu) yang menjalankan aksi pada kontrol dan memverifikasi kolom "Backend & hasil". Tes L0/L2/L3 yang relevan dicantumkan di kolom Tes. Nomor baris mengikuti urutan tampilan layar; frame acuan ada di judul tiap bagian. Semua kontrol interaktif di prototipe v1.2 tercakup; kontrol yang belum aktif di prototipe ditandai *(belum di prototipe)*.

### 8.1 Navigasi global & tes global

| # | Kontrol | Aksi | Backend & hasil | Tes |
|---|---|---|---|---|
| 1 | Ikon Beranda (`nav_home`, aria `Beranda`) | Tap dari Pengaturan; tap saat sudah di Beranda | Navigasi ke Beranda (back stack kembali ke start); state tidak berubah; sudah di Beranda → scroll ke atas, tanpa reload data | `T-UI-NAV-01` |
| 2 | Ikon Pengaturan (`nav_settings`, aria `Pengaturan`) | Tap dari Beranda | Navigasi ke Pengaturan; `SettingsViewModel` mengumpulkan prefs + `UpdateManager.state`; **tidak** memicu cek pembaruan | `T-UI-NAV-02` |
| 3 | Pil `+ Tambah Akun`/`+ Add Account` (`nav_add_pill`) | Tap dari Beranda atau Pengaturan | Sheet Tambah Akun terbuka; layar asal & state-nya tetap | `T-UI-NAV-03` |
| 4 | Tombol Back sistem di root | Back di Beranda / Pengaturan | Beranda → activity selesai (bukan crash); Pengaturan → kembali ke Beranda; sheet/dialog yang terbuka ditutup lebih dulu | `T-UI-NAV-04` |
| 5 | Lembar update wajib *(belum di prototipe)* | Muncul di Beranda untuk `Available(mandatory=true)`, `ReadyToInstall`, `AwaitingInstallPermission`, dan `Failed`; tersembunyi sementara selama `Downloading`/`Verifying`/`Installing` (progres di kartu Pengaturan) | `Unduh` → `download()`; `Pasang`/`Buka Izin` → `installUpdate()` (`ReadyToInstall` dengan izin belum ada → `Buka Izin`); `AwaitingInstallPermission` → buka ulang pengaturan izin; `Failed` retryable → `Coba Lagi`, non-retryable → `Tutup` (`resetError()`); Back/scrim tidak menutup; tidak muncul untuk update non-wajib | `T-UI-NAV-05`, `T-UPD-SM-08` |
| 6 | Semua layar dalam `id` & `en` | Render tiap layar/sheet/dialog dengan `language=en` | Tidak ada teks Indonesia yang tertinggal; label tombol & judul sesuai `STR.en`; pluralisasi benar | `T-UI-I18N-01` |
| 7 | Pluralisasi jumlah | Render 0/1/2 akun, "N dipilih", "dari N akun", toast tunggal/jamak | Bentuk tunggal/jamak ID & EN benar | `T-UI-I18N-02`, `T-I18N-05/12` |
| 8 | Ganti bahasa saat sheet/dialog terbuka | Pilih English di sheet Bahasa | Teks sheet & layar di belakangnya berubah seketika tanpa restart | `T-UI-I18N-03` |
| 9 | Tema gelap | Toggle di Pengaturan lalu telusuri semua layar | Semua layar memakai palet `DARK`; status/navigation bar ikut; bertahan setelah recreate | `T-UI-THEME-01` |
| 10 | Aksesibilitas | Periksa semua kontrol di matriks ini | Setiap kontrol punya label `contentDescription`/semantik sesuai aria prototipe; target sentuh ≥ 48 dp | `T-UI-A11Y-01` |

### 8.2 Beranda (`01 Beranda`, frame `H0` dkk.)

| # | Kontrol | Aksi | Backend & hasil | Tes |
|---|---|---|---|---|
| 1 | Ikon Cari (kanan atas) *(belum di prototipe)* | Tap | Mode cari terbuka; field fokus; `ObserveHome(query)` | `T-UI-HOME-01` |
| 2 | Field cari | Ketik `"kerj"`, `"cafe"`, `"tim"` | `SearchAccountsUseCase` memfilter nama/label akun, nama grup, nama anggota; cocok anggota → item grup; urutan tetap | `T-UI-HOME-02`, `T-ACC-22/23/24` |
| 3 | Tombol hapus query (X) | Tap saat query terisi | Query kosong; daftar penuh kembali; fokus tetap | `T-UI-HOME-03` |
| 4 | Hasil cari kosong | Query tanpa hasil | Empty state cari (ikon + teks, bukan Beranda kosong); lingkaran tetap seperti semula | `T-UI-HOME-04` |
| 5 | Batal/Back saat mode cari | Back | Keluar mode cari; query direset; daftar penuh | `T-UI-HOME-05` |
| 6 | Lingkaran `+ Tambah`/`+ Add` (aria `Tambah`) | Tap | Sheet Tambah Akun terbuka | `T-UI-HOME-06` |
| 7 | Lingkaran akun (aria `Lingkaran`) | Tap akun; tahan lama (v1.0.5-dev) | Tap → `openAccountById` (§6.8): `ACTIVE` → `Routes.chat(id)` (ChatScreen memanggil `OpenSessionUseCase`: `lastOpenedAt=now`, `isNew=0`, layar penuh); non-`ACTIVE` → `Routes.login(id)` (tiket `RELOGIN` otomatis). Tahan lama → sheet akun §6.8 (baris 16–21) | `T-UI-HOME-07`, `T-UI-HOME-17`, `T-ACC-20` |
| 8 | Lingkaran grup | Tap grup | Route Halaman Grup; tidak memanggil engine | `T-UI-HOME-08` |
| 9 | `⋯` judul bagian (aria `Menu`) | Tap | Sheet Menu terbuka | `T-UI-HOME-09` |
| 10 | Baris akun (aria `Baris · <nama>`) | Tap; tahan lama (v1.0.5-dev) | Tap → sama dengan lingkaran akun (`openAccountById`, ChatScreen layar penuh untuk `ACTIVE`, login untuk lainnya); penghitung unread & badge tetap sampai refresh; tahan lama → sheet akun §6.8 | `T-UI-HOME-10`, `T-UI-HOME-16` |
| 11 | Baris grup (aria `Baris · <nama grup>`) | Tap | Route Halaman Grup; ringkasan dari `GroupSummary` | `T-UI-HOME-11` |
| 12 | Toast `Urungkan`/`Undo` (aria `Urungkan`) | Tap dalam 5 dtk | `UndoManager.undo(offerId)`: state dipulihkan (DB), toast hilang, `pending_purges` dihapus bila undo hapus | `T-UI-HOME-12`, `T-UND-01…16` |
| 13 | Beranda kosong *(belum di prototipe)* | 0 akun & 0 grup | Header bagian + pil `0 baru`/`0 new`; baris lingkaran hanya `+`; daftar kosong dengan teks ajakan; tanpa crash | `T-UI-HOME-13` |
| 14 | Baris lingkaran tersembunyi | Pref `showCircles=false` | `LazyRow` lingkaran tidak dirender; daftar naik ke atas; toggle di Pengaturan langsung berlaku | `T-UI-HOME-14`, `T-PREF-02` |
| 15 | Banyak item lingkaran | 8 item di Beranda | Lingkaran menampilkan `+` + 6 item pertama (sesuai prototipe), dapat digulir horizontal; daftar tetap menampilkan semua item | `T-UI-HOME-15` |
| 16 | Long-press baris akun (v1.0.5-dev) | Tahan lama baris akun di Beranda | Sheet akun terbuka: label `AKUN`/`ACCOUNT`, nama akun, opsi `Sematkan`/`Lepas Sematan`, `Ubah Nama`, `Hapus Akun` (merah), `Batal`; tidak ada navigasi/mutasi sampai opsi dipilih; tidak aktif di Cari/Grup/WebView | `T-UI-HOME-16` |
| 17 | Long-press lingkaran avatar akun (v1.0.5-dev) | Tahan lama lingkaran avatar di Beranda | Sheet akun yang sama dengan baris 16 terbuka; tap biasa lingkaran tetap membuka sesi/login | `T-UI-HOME-17` |
| 18 | Opsi `Sematkan`/`Lepas Sematan` di sheet akun (v1.0.5-dev) | Tap opsi saat akun belum/sudah di-pin | Label dinamis mengikuti `pinIndex != null`; `TogglePinForSelectionUseCase(listOf(id))`; sheet tutup; urutan Beranda berubah; toast + `Urungkan` 5 dtk memulihkan posisi; gagal → toast `errPinFailed`; sesi tidak tersentuh | `T-UI-HOME-18` |
| 19 | Opsi `Ubah Nama` + dialog rename (v1.0.5-dev) | Tap `Ubah Nama`; simpan kosong/terlalu panjang/nama terpakai; simpan nama valid; batal | Dialog `Ubah Nama Akun` terisi nama saat ini; validasi `validateName` dengan pengecualian diri + nama akun/grup lain; error inline; `Simpan` → `UpdateAccountUseCase(name)` single-flight, `nameLocked=true`, nama Beranda & judul notifikasi aktif diperbarui tanpa `when` berubah; `Batal` tanpa perubahan; berlaku juga untuk quick-login | `T-UI-HOME-19`, `T-ACC-21b` |
| 20 | Opsi `Hapus Akun` + dialog konfirmasi (v1.0.5-dev) | Tap `Hapus Akun` (merah); `Batal`; `Hapus 1 Akun` | `ConfirmDialog` 1 akun (judul `Hapus <nama>?`, isi hapus sesi & pesan, `Batal` / `Hapus 1 Akun`); konfirmasi → `DeleteAccountsUseCase(listOf(id))` single-flight + snapshot `Urungkan` 5 dtk; notifikasi pesan akun dibatalkan; kursor dibersihkan watcher; gagal → toast `errDeleteFailed`; tidak menghapus akun lain | `T-UI-HOME-20`, `T-UND-01…16` |
| 21 | Tutup sheet/dialog akun tanpa aksi (v1.0.5-dev) | Tap `Batal`, scrim, atau Back sistem pada sheet/dialog | Sheet/dialog tertutup; tidak ada perubahan DB/preferensi/notifikasi; kembali ke Beranda | `T-UI-HOME-21` |

### 8.3 Sheet Tambah Akun (`02 Tambah Akun`)

| # | Kontrol | Aksi | Backend & hasil | Tes |
|---|---|---|---|---|
| 1 | `Login Akun Muse`/`Sign in to Muse` | Tap | `BeginQuickLoginUseCase`: akun `PENDING_LOGIN` bernama `Muse N`, tiket `QUICK_LOGIN/Home`; sheet tutup; route Login | `T-UI-ADD-01`, `T-ACC-06/07/08` |
| 2 | `Profil Kosong`/`Empty Profile` | Tap | Route Buat Profil target `Home`; belum ada baris/tiket | `T-UI-ADD-02` |
| 3 | `Buat Grup`/`Create Group` | Tap | Route Buat Grup dengan draft kosong; belum ada baris DB | `T-UI-ADD-03` |
| 4 | `Panduan Login`/`Sign-in Guide` | Tap | Route Panduan Login (statis); Back kembali ke layar asal | `T-UI-ADD-04`, `T-UI-MISC-02` |
| 5 | `Batal`/`Cancel`, scrim, Back | Tap | Sheet tutup; tidak ada baris/tiket/preferensi berubah | `T-UI-ADD-05` |
| 6 | Salah satu opsi (double tap) | Dua tap cepat pada `Login Akun Muse` | Satu akun pending & satu navigasi (VM guard single-flight) | `T-UI-ADD-06` |

### 8.4 Sheet Menu (`03 Menu Akun & Pesan`)

| # | Kontrol | Aksi | Backend & hasil | Tes |
|---|---|---|---|---|
| 1 | `Buat Grup`/`Create Group` | Tap | Route Buat Grup (draft kosong) | `T-UI-MENU-01` |
| 2 | `Tandai Akun`/`Select Accounts` | Tap | Route Tandai; `ObserveHome` akun Beranda; seleksi kosong; tombol aksi nonaktif | `T-UI-MENU-02` |
| 3 | `Batal`/`Cancel`, scrim, Back | Tap | Sheet tutup tanpa efek | `T-UI-MENU-03` |

### 8.5 Buat Profil (`60 Buat Profil`, `33 Anggota Baru Video`, `49 Anggota Baru Kreatif`)

| # | Kontrol | Aksi | Backend & hasil | Tes |
|---|---|---|---|---|
| 1 | Input `Nama profil`/`Profile name` | Ketik nama valid; kosongkan; isi nama terpakai; 33 code point | State draft + validasi `AccountValidator.validateName`; pratinjau monogram mengikuti huruf pertama; error inline muncul saat blur/submit; CTA nonaktif bila invalid | `T-UI-PF-01`, `T-VAL-01…08` |
| 2 | Input `Label akun (opsional)` | Ketik ≤ 48; 49; kosong | Draft label; validasi `validateLabel`; error inline; tidak wajib | `T-UI-PF-02`, `T-VAL-09…11` |
| 3 | 6 swatch warna (indigo, coral, teal, violet, gold, slate) | Tap tiap swatch | `avatarKey` tunggal berubah; ring pindah; gradien pratinjau berubah; tidak memanggil backend | `T-UI-PF-03`, `T-VAL-15` |
| 4 | CTA `Buat Profil & Lanjut Login` (aria `CTA · Lanjut Login`) | Tap dengan data valid | `BeginNewAccountUseCase(draft, target)`: 1 akun `PENDING_LOGIN` + tiket; route Login; target sesuai asal (`Home`/`ExistingGroup`/`GroupDraft`) | `T-UI-PF-04`, `T-ACC-01/03/04` |
| 5 | CTA dengan nama invalid/terpakai | Tap | Tidak ada baris/tiket; error inline + border merah hanya pada field yang tidak valid; tetap di form; nama terpakai divalidasi ulang segar terhadap daftar terbaru | `T-UI-PF-05`, `T-ACC-02` |
| 6 | Tombol Kembali | Tap / Back saat submit berjalan | Kembali ke asal; draft dibuang; tidak ada perubahan DB; masuk lagi → form kosong; Back diabaikan selama submit | `T-UI-PF-06` |
| 7 | IME action `Done`/`Next` pada input | Tekan Next di nama, Done di label | Next memindahkan fokus ke label; Done memvalidasi lalu memicu aksi yang sama dengan CTA; bidang yang tidak valid difokuskan/ditandai | `T-UI-PF-07` |
| 8 | CTA double tap / swatch saat submit | Dua tap cepat | Satu akun pending, satu tiket, satu navigasi; swatch nonaktif selama submit | `T-UI-PF-08`, `T-ACC-05` |
| 9 | Varian judul `Anggota Baru` (dari grup/draft) | Buka dari sheet Tambah Anggota | Judul/teks sesuai konteks; target tiket `ExistingGroup`/`GroupDraft`; helper tetap | `T-UI-PF-09` |
| 10 | Pratinjau monogram | Nama kosong, emoji, huruf kecil | `Monogram.from(name)`: grapheme pertama uppercase; kosong → `?`; tidak pernah crash | `T-UI-PF-10` |

### 8.6 Layar Login resmi Muse (`61 Login Studio`, `63 Login Akun Muse`, `34`/`50 Login ...`)

| # | Kontrol | Aksi | Backend & hasil | Tes |
|---|---|---|---|---|
| 1 | Host WebView login (`login_webhost`) | Layar dibuka | `engine.ensureProfile` + `setProfile` + `loadUrl(https://muse.ai/)`; gagal ensure → error + `CancelNewAccount` (baris & tiket hilang) | `T-UI-LOGIN-01`, `T-INS-06` |
| 2 | Konten situs Muse (email, kata sandi, tombol `Masuk`) | Pengguna mengetik/menekan di halaman | **Milik situs** — tidak ada handler native, tidak ada JS interface; kredensial tidak pernah dibaca aplikasi; verifikasi L2 dengan `login.html` + L3 M1/M2 | `T-UI-LOGIN-02`, `T-INS-02/11` |
| 3 | Tombol Kembali (native) saat belum sukses | Tap | `CancelNewAccountUseCase`: akun `PENDING_LOGIN` dihapus, tiket dihapus, `pending_purges(now)` + `runDue`; kembali ke form asal dengan draft utuh | `T-UI-LOGIN-03`, `T-ACC-18/19` |
| 4 | Tombol Kembali saat sudah `ACTIVE` (balapan) | Tap | Akun tetap; layar ditutup; tanpa purge | `T-UI-LOGIN-04`, `T-ACC-19` |
| 5 | Login sukses terdeteksi (target `Home`) | Detektor 2× `LOGGED_IN` | `CompleteLoginUseCase`: `ACTIVE`, `isNew=1`, tiket hilang, toast "`<Nama>` ditambahkan ke Beranda" + Urungkan; navigasi ke Beranda | `T-UI-LOGIN-05`, `T-ACC-09`, `T-SESS-07` |
| 6 | Login sukses `QUICK_LOGIN` | Detektor + `detectedName` | Nama diganti (konflik → suffix) atau tetap placeholder; label dari `identityHint` bila kosong; toast + Urungkan | `T-UI-LOGIN-06`, `T-ACC-10` |
| 7 | Login sukses target `ExistingGroup` | Detektor | Satu transaksi: `ACTIVE` + membership posisi terakhir; navigasi ke Halaman Grup; toast "`<Nama>` ditambahkan ke `<Grup>`" + Urungkan | `T-UI-LOGIN-07`, `T-ACC-12/13` |
| 8 | Login sukses target `GroupDraft` | Detektor | Kembali ke form Buat Grup; akun (tag `Baru`) masuk draft; belum ada membership | `T-UI-LOGIN-08`, `T-ACC-14` |
| 9 | Login sukses akun `NEEDS_LOGIN` (relogin) | Detektor | `ACTIVE`; posisi/nama tetap; kembali ke layar asal tanpa toast Undo | `T-UI-LOGIN-09`, `T-ACC-15` |
| 10 | Popup login (child WebView) | Popup terbuka & login selesai di popup | Child dalam activity yang sama, profil sama; setelah popup tertutup, halaman parent selesai → detektor mengevaluasi; sukses memicu `CompleteLogin` | `T-UI-LOGIN-10`, `T-INS-04` |
| 11 | Error muat / offline | Host palsu state Error | UI error dengan `Coba Lagi` (reload) dan `Tutup` (= Kembali/Cancel); tidak crash | `T-UI-LOGIN-11` |
| 12 | Aksi manual `Saya sudah login` *(hanya bila flag fallback aktif)* | Tap → konfirmasi | `SessionStateDetector.forceActive()` + `CompleteLogin`; tanpa flag → tidak dirender; completion yang gagal sementara dicoba ulang otomatis tiap 3 dtk tanpa menghentikan polling | `T-UI-LOGIN-12`, `T-SESS-12` |
| 13 | Deteksi ganda / recompose | Sinyal sukses berulang | `CompleteLogin` idempoten; tidak ada toast/undo/navigasi ganda | `T-UI-LOGIN-13`, `T-ACC-16` |
| 14 | Kegagalan sementara `CompleteLogin` / `identityScript` | `CompleteLogin` mengembalikan `Failure`/exception | Banner error merah di atas WebView (dapat di-tap untuk coba lagi) + retry otomatis tiap 3 dtk; polling `SessionStateDetector` tidak berhenti; sukses berikutnya menutup banner dan lanjut normal | `T-UI-LOGIN-14` |

### 8.7 Sesi Muse layar penuh (`65`–`69`, v1.0.5-dev; top bar ringkas + safe area v1.0.6-dev; menggantikan layar Izin & Chat native)

> Catatan v1.0.5-dev/v1.0.6-dev: panel sesi 300 dp, kartu izin native (`Tolak`/`Izinkan`), feed chat, composer, preview bubble, dan chip token **dihapus**. Izin situs dan pengiriman pesan dilakukan di halaman Muse di dalam WebView layar penuh. Backend lama (`PermissionResponder`, `ChatController`) tetap diuji di L0/L1 tetapi tidak dirender/dipanggil layar ini. Sejak v1.0.6-dev ada top bar native ringkas (tombol kembali + nama akun) di atas WebView dengan `WindowInsets.safeDrawing`.

| # | Kontrol | Aksi | Backend & hasil | Tes |
|---|---|---|---|---|
| 1 | Tombol kembali di top bar (38 dp, aria `Kembali`/`Back`) + nama akun | Tap saat WebView bisa mundur; tap saat tidak bisa mundur | `SessionWebController.goBack()`: bila riwayat/popup dapat ditutup (`true`) layar tetap dan WebView mundur; bila tidak (`false`) `onBack()` → `popBackStack()` kembali ke layar asal; tidak ada mutasi; nama akun dari `chatData.account.name` (1 baris, ellipsis) | `T-UI-CHAT-01` |
| 2 | Back sistem / gestur prediktif | Back saat riwayat WebView ada; saat habis | `BackHandler` memanggil logika yang sama dengan tombol melayang: riwayat WebView dulu → popup dulu → baru keluar layar; popup tertutup tidak meninggalkan layar | `T-UI-CHAT-02`, `T-ACC-20` |
| 3 | Popup/tautan `target=_blank` di WebView | Buka popup allowlist lalu Back/tombol melayang | Popup ditutup lebih dulu oleh `goBack()`; layar sesi tetap; navigasi host tetap mengikuti `NavigationPolicy` | `T-UI-CHAT-03` |
| 4 | Layar sesi + top bar ringkas & safe area (v1.0.6-dev) | Buka akun `ACTIVE` dari baris/lingkaran Beranda, Cari, anggota Grup, atau notifikasi; buka keyboard di halaman Muse; kembali | `Routes.chat(id)` menampilkan `Column(fillMaxSize().background(p.bg).windowInsetsPadding(WindowInsets.safeDrawing))` berisi top bar ringkas (tombol kembali + nama akun) dan `WebViewSessionHost` (`weight(1f)`) di bawahnya — WebView dimulai di bawah status bar/cutout dan berakhir di atas gesture/nav bar, konten terdorong keyboard; tanpa panel sesi, kartu izin, feed, composer, bubble, chip token, atau bottom bar. `OpenSessionUseCase` (`lastOpenedAt=now`, `isNew=0`, `unreadCount=0`), `cancelMessage(id)`, `ForegroundTracker.openChatAccountId=id` | `T-UI-CHAT-04`, `T-ACC-20` |
| 5 | Siklus hidup WebView | Keluar layar lalu buka lagi | Dispose: `sessionBridge.detach`, `flushCookies`, `destroy`, tracker dibersihkan; tidak ada WebView bocor; buka lagi membuat controller baru pada profil yang sama dan sesi Muse tetap login | `T-UI-CHAT-05` |
| 6 | Poller latar sesi | Halaman selesai dimuat tanpa error | Loop 1,5 dtk memanggil `ActivityPoller.refresh(false)` dan `UsagePoller.refresh(false)` (throttle masing-masing ~5 dtk); token/izin/status sesi Room diperbarui; snapshot DOM tanpa preview tidak menghapus pratinjau gateway; error jaringan diabaikan tanpa crash | `T-UI-CHAT-06`, `T-EXT-13`, `RefreshAndObserveTest` |
| 7 | State loading & error host | Akun belum termuat; frame utama gagal dimuat | `LoadingBox` sampai controller siap; `WebViewSessionHost` menampilkan overlay error dengan aksi coba lagi (memuat ulang `MUSE_HOME_URL`); bukan panel/kartu native baru | `T-UI-CHAT-07` |
| 8 | Akun tidak aktif (`NEEDS_LOGIN`/`PENDING_LOGIN`) dari Beranda/Cari/Grup | Tap akun | Tidak membuka `ChatScreen`; `openAccountById` → `Routes.login(id)`; LoginScreen memakai tiket yang ada atau membuat tiket `RELOGIN` pada profil sama; sukses kembali ke layar asal | `T-UI-CHAT-08`, `T-ACC-20` |
| 9 | Penekanan notifikasi saat chat terbuka | Notifikasi baru untuk akun yang sedang dibuka di foreground | `ForegroundTracker.openChatAccountId == id` → notifikasi tidak diposting, tetapi kursor & `SeenIdCache` tetap maju; setelah keluar layar tracker `null` sehingga pesan berikutnya berbunyi | `T-UI-CHAT-09`, `AccountWatcherTest` |
| 10 | Membuka chat membatalkan notifikasi akun | Notifikasi pesan akun aktif lalu buka sesi akun itu | `MuseNotifier.cancelMessage(id)` dipanggil saat `LaunchedEffect` membuka layar; notifikasi akun itu hilang; notifikasi akun lain tidak berubah | `T-UI-CHAT-10` |
| 11 | Deep link notifikasi | Tap notifikasi saat aplikasi hidup (warm, `onNewIntent`) atau proses mati (cold start) | `MainActivity` menerima `EXTRA_OPEN_ACCOUNT_ID`, menyimpan `pendingChatAccountId` & membatalkan notifikasi; `MuseApp` mencari akun sebelum mengosongkan pending lalu `Routes.chat` (ACTIVE) atau `Routes.login`; ID terhapus diabaikan; Back kembali ke Beranda; tidak ada duplikasi layar (`launchSingleTop`) | `T-UI-CHAT-11` |
| 12 | Kontrol native lama tidak dirender | Periksa pohon UI layar sesi | Tidak ada `chat_deny`/`chat_allow`/`chat_composer`/`chat_send`, panel 300 dp, kartu izin, feed, preview bubble, atau chip token; satu-satunya elemen native adalah top bar ringkas (tombol kembali + nama akun); `PermissionResponder`/`ChatController` tidak dipanggil layar; izin situs tetap lewat WebChromeClient/dialog sistem | `T-UI-CHAT-12` |

### 8.8 Pengaturan (`23 Pengaturan` + 7 varian tema/bahasa/lingkaran)

| # | Kontrol | Aksi | Backend & hasil | Tes |
|---|---|---|---|---|
| 1 | Kartu Pembaruan Online — state `Available` non-wajib | State di-set `Available(info, mandatory=false)` | Kartu tampil: eyebrow `PEMBARUAN ONLINE`, judul "Versi `<versionName>` tersedia", deskripsi `<changelog[0]> · <size>`, pil `Unduh` + `Nanti` | `T-UI-SET-01` |
| 2 | `Unduh`/`Download` | Tap; double tap | `UpdateManager.download()`: kartu → progress persen + tombol `Batal`; satu job; file di `cacheDir/updates/*.part` | `T-UI-SET-02`, `T-UPD-SM-10/16` |
| 3 | `Batal` saat mengunduh | Tap | `cancelDownload()`: koneksi ditutup, `.part` dihapus, state `Idle`, kartu hilang; toast "Pembaruan dibatalkan" hanya bila `cancelDownload()` mengembalikan `true` | `T-UI-SET-03`, `T-UPD-SM-15` |
| 4 | `Nanti`/`Later` | Tap | `dismiss()`: `dismissedUpdateVersionCode=vc`, kartu hilang, tetap hilang setelah restart & auto check; cek manual memunculkannya lagi | `T-UI-SET-04`, `T-UPD-SM-06/07` |
| 5 | Kartu `Available` wajib | State `mandatory=true` | Label `Wajib`; tombol `Nanti` tidak dirender; kartu tidak dapat ditutup; unduh tetap bisa dimulai | `T-UI-SET-05`, `T-UPD-SM-08` |
| 6 | Kartu `ReadyToInstall`/`AwaitingInstallPermission`/`Installing` | State sesuai | `ReadyToInstall`: pil `Pasang` (atau `Buka Izin` bila izin belum ada), tanpa `Nanti`; `Pasang` → `install()`; tanpa izin → `Buka Izin` → `openInstallPermissionSettings()`; `AwaitingInstallPermission` tetap menampilkan aksi `Buka Izin` untuk membuka ulang pengaturan izin tanpa mengubah state; kembali dengan izin → installer terbuka; `Installing` → teks "Membuka pemasang…" | `T-UI-SET-06`, `T-UPD-SM-17/18/19` |
| 7 | Kartu `Failed` | State `Failed(stage, retryable)` | Pesan sesuai tahap; `Coba Lagi` hanya dirender bila `retryable`; `Tutup` → `resetError()`; `UpToDate` → kartu tidak dirender | `T-UI-SET-07`, `T-UPD-SM-05/11/13` |
| 8 | Baris & switch `Baris lingkaran akun` | Tap baris atau switch (on→off→on) | `SetShowCirclesUseCase`; pref tersimpan; Beranda mengikuti tanpa restart; idempoten | `T-UI-SET-08`, `T-PREF-02` |
| 9 | Baris & switch `Tema Gelap` | Tap baris atau switch | `SetDarkThemeUseCase`; seluruh UI & status bar berubah tema seketika; tersimpan | `T-UI-SET-09`, `T-UI-THEME-01` |
| 10 | Baris `Bahasa` (nilai `Indonesia`/`English` + chevron) | Tap | Sheet Bahasa terbuka; nilai kanan sesuai pref | `T-UI-SET-10`, `T-UI-LANG-01…04` |
| 11 | Baris & switch `Kunci Aplikasi` (P1) | Tap baris/switch saat nonaktif → setup PIN; saat aktif → verifikasi PIN | Nonaktif tanpa PIN → buka alur setup PIN; batal → tetap nonaktif; sukses → `setEnabled(true,pin)`; aktif → minta verifikasi sebelum menonaktifkan | `T-UI-SET-11`, `T-LOCK-02/03/13` |
| 12 | Baris `Ubah PIN` (P1, hanya saat kunci aktif) | Tap | Membuka `PinFlow.CHANGE` (PIN saat ini → PIN baru → ulangi); sukses → `AppLockManager.changePin` + toast "PIN diubah"/"PIN updated"; batal → PIN lama tetap; baris tidak dirender saat kunci nonaktif | `T-UI-SET-12`, `T-LOCK-13` |
| 13 | Baris `Kunci Otomatis` (P1) | Tap | Sheet opsi `{Segera, 1 menit, 5 menit, 15 menit}`; memilih → `autoLockTimeoutSec` & subjudul berubah; saat kunci nonaktif → baris nonaktif dengan petunjuk | `T-UI-SET-13`, `T-UI-MISC-06`, `T-LOCK-08` |
| 14 | Baris `Kelola Akun & Grup` | Tap | Route Tandai; Back → kembali ke Pengaturan | `T-UI-SET-14`, `T-UI-MARK-09` |
| 15 | Baris `Hapus Cache` | Tap; double tap | `ClearCacheUseCase`: indikator sibuk → feedback "Cache dibersihkan · `<size>`" / "Cache sudah bersih"; engine `clearHttpCache` dipanggil; `updates/` utuh; tidak logout | `T-UI-SET-15`, `T-CACHE-01…08` |
| 16 | Baris & switch `Cek Pembaruan Otomatis` | Tap baris atau switch (on→off→on) | `SetAutoCheckUpdateUseCase`: pref `autoCheckUpdate` tersimpan dan menentukan cek otomatis cold start; saat nonaktif subjudul baris `Cek Pembaruan` dan teks bawah kartu `Idle` menjadi "Cek otomatis nonaktif"/"Auto-check is off"; saat aktif kembali memakai copy normal | `T-UI-SET-16`, `T-PREF-09` |
| 17 | Baris `Cek Pembaruan` | Tap saat idle; tap saat Checking/Downloading/Verifying/ReadyToInstall/AwaitingInstallPermission/Installing | `check(manual=true)`: kartu "Memeriksa pembaruan…" → feedback "Aplikasi sudah versi terbaru"/kartu Available/pesan gagal; baris nonaktif selama proses pembaruan berjalan | `T-UI-SET-17`, `T-UPD-SM-04/05/09` |
| 18 | Baris `Tentang Muse Multi` | Tap | Sheet/route Tentang: nama aplikasi, `Versi <versionName> (<versionCode>)`, paket; Back menutup | `T-UI-SET-18`, `T-INFO-01/02` |
| 19 | Persistensi & tata letak | Ubah semua toggle (termasuk Notifikasi Pesan), recreate activity | Semua nilai & tampilan kartu kembali sesuai preferensi; kartu update mengikuti state `UpdateManager` terbaru; status izin notifikasi & optimasi baterai disegarkan saat resume (`LifecycleResumeEffect`) | `T-UI-SET-19`, `T-PREF-08` |
| 20 | Baris & switch `Notifikasi Pesan`/`Message Notifications` (v1.0.5-dev) | Tap saat off (izin belum ada); izinkan; tolak; tap saat on | Saat `POST_NOTIFICATIONS` belum ada (Android 13+) → `MainActivity.requestNotificationPermission` (request code 16-bit tetap `0x4D01`, hasil lewat `onRequestPermissionsResult`); diizinkan → `notificationsEnabled=true` + `MonitorController.apply(true)` menjalankan `MuseMonitorService` dan notifikasi monitor; ditolak → toast `notifPermissionDeniedToast` dan pref tetap `false`; izin dicabut → buka setelan notifikasi + toast; saat on → tap mematikan pref, service berhenti, semua notifikasi pesan dibatalkan | `T-UI-SET-20` |
| 21 | Baris `Buka Setelan Notifikasi`/`Open Notification Settings` (v1.0.5-dev) | Tampil saat izin notifikasi belum diberikan; tap; kembali dari setelan | Baris hanya dirender saat `NotificationPermission.isGranted == false`; tap membuka `ACTION_APP_NOTIFICATION_SETTINGS` (API 26+) / detail aplikasi; kembali → status izin & baris disegarkan | `T-UI-SET-21` |
| 22 | Baris `Optimasi Baterai`/`Battery Optimization` (v1.0.5-dev) | Tampil saat `notificationsEnabled == true`; tap | Subjudul mengikuti `PowerManager.isIgnoringBatteryOptimizations` (`Tanpa batas untuk Muse Multi` / `Bisa menunda notifikasi di latar belakang`); tap membuka `ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS`; kembali → subjudul disegarkan; tidak dirender saat notifikasi off | `T-UI-SET-22` |

### 8.9 Sheet Bahasa (`77 Bahasa` + varian)

| # | Kontrol | Aksi | Backend & hasil | Tes |
|---|---|---|---|---|
| 1 | Opsi `Indonesia` | Tap saat bahasa `en`; tap saat sudah `id` | `SetLanguageUseCase(id)`; sheet tutup; teks UI langsung ID; saat sudah `id` → tutup tanpa perubahan | `T-UI-LANG-01`, `T-PREF-04` |
| 2 | Opsi `English` | Tap saat bahasa `id` | `SetLanguageUseCase(en)`; sheet tutup; seluruh teks, label jumlah, format token/waktu, toast menjadi EN; radio/centang berpindah | `T-UI-LANG-02`, `T-UI-I18N-01` |
| 3 | `Batal`/`Cancel` | Tap | Sheet tutup; bahasa tidak berubah; tidak ada penulisan DataStore | `T-UI-LANG-03` |
| 4 | Scrim & Back | Tap di luar sheet / Back | Sama dengan Batal | `T-UI-LANG-04` |
| 5 | Persistensi & independensi locale | Recreate activity; ubah locale perangkat | Bahasa aplikasi bertahan; locale sistem tidak mengubah bahasa aplikasi | `T-UI-LANG-05`, `T-PREF-04` |

### 8.10 Halaman Grup (`24 Halaman Grup` + varian)

| # | Kontrol | Aksi | Backend & hasil | Tes |
|---|---|---|---|---|
| 1 | Tombol Kembali | Tap / Back sistem (termasuk saat hapus grup berjalan) | Kembali ke Beranda/layar asal; state tidak berubah; tombol & Back diabaikan selama penghapusan grup berjalan | `T-UI-GRP-01` |
| 2 | `⋯` Opsi grup (aria `Opsi grup`) | Tap saat tidak sibuk | Sheet Opsi Grup terbuka; ikon nonaktif selama penghapusan grup berjalan | `T-UI-GRP-02` |
| 3 | Tombol `Tambah Anggota` | Tap | Sheet Tambah Anggota mode `ExistingGroup(groupId)` | `T-UI-GRP-03` |
| 4 | Baris anggota (aria `Baris · <nama>`) | Tap | `OpenSessionUseCase` untuk anggota → layar chat/sesi; `isNew` anggota dibersihkan; anggota `NEEDS_LOGIN` → layar login relogin | `T-UI-GRP-04`, `T-ACC-20` |
| 5 | Kartu `Total sisa token` & subjudul header | Render dari state; refresh aktivitas | `totalTokens` = Σ token non-null; `dari N akun` = jumlah anggota; tanpa token → nilai kosong/`—` tanpa crash; update live lewat `ObserveGroupDetailUseCase` | `T-UI-GRP-05`, `T-GRP-22` |
| 6 | Toast `Urungkan` di Halaman Grup | Tap | `UndoManager.undo(offerId)`; mis. undo tambah anggota mengembalikan akun ke Beranda | `T-UI-GRP-06`, `T-UND-13/15` |
| 7 | Grup tanpa anggota (programatik) | Buka grup kosong | Empty state "Belum ada anggota"; total token 0/tanpa chip; `Tambah Anggota` tetap aktif | `T-UI-GRP-07`, `T-GRP-18` |
| 8 | Tag `Baru` & preview anggota baru | Anggota baru hasil login / refresh | Tag `Baru` tampil sampai sesi dibuka; preview & `timeText` mengikuti `GroupSummary`; ikon izin `!` muncul bila `previewKind=PERMISSION` | `T-UI-GRP-08`, `T-ACC-27` |

### 8.11 Sheet Opsi Grup (`25 Opsi Grup`)

| # | Kontrol | Aksi | Backend & hasil | Tes |
|---|---|---|---|---|
| 1 | `Tambah Anggota` | Tap | Ganti sheet ke Tambah Anggota mode `ExistingGroup`; grup tidak berubah | `T-UI-GMENU-01` |
| 2 | `Hapus Grup` | Tap | Dialog konfirmasi `Hapus Grup?` muncul; belum ada mutasi DB | `T-UI-GMENU-02` |
| 3 | `Batal`, scrim, Back | Tap | Sheet tutup; grup utuh | `T-UI-GMENU-03` |

### 8.12 Dialog Konfirmasi Hapus Grup (`26 Hapus Grup?`)

| # | Kontrol | Aksi | Backend & hasil | Tes |
|---|---|---|---|---|
| 1 | `Batal`/`Cancel` | Tap | Dialog & sheet tertutup; grup & anggota utuh | `T-UI-GDEL-01` |
| 2 | `Hapus Grup`/`Delete Group` (konfirmasi) | Tap | `DeleteGroupUseCase`: grup hilang, anggota kembali ke Beranda di depan (unpinned, urut posisi), sesi utuh; navigasi ke Beranda; toast "Grup dihapus · N akun kembali" + Urungkan; bila use case gagal → toast error dan tetap di Halaman Grup | `T-UI-GDEL-02`, `T-GRP-14/19` |
| 3 | Konfirmasi double tap | Dua tap cepat | Satu mutasi, satu `UndoOffer`, tidak ada toast ganda | `T-UI-GDEL-03` |
| 4 | Grup sudah tidak ada (stale) | Konfirmasi saat grup sudah terhapus | `NotFound` → kembali ke Beranda tanpa crash/toast palsu | `T-UI-GDEL-04`, `T-GRP-17` |

### 8.13 Sheet Tambah Anggota (`28` & `41 Tambah Anggota`)

| # | Kontrol | Aksi | Backend & hasil | Tes |
|---|---|---|---|---|
| 1 | `Pilih Akun yang Ada` (grup yang ada) | Tap | Route Pilih Akun mode `ExistingGroup(groupId)`; kandidat = akun tanpa grup; grup belum berubah | `T-UI-ADDM-01`, `T-UI-PICK-01` |
| 2 | `Buat Akun Baru (Login)` (grup yang ada) | Tap | Route Buat Profil target `ExistingGroup(groupId)` | `T-UI-ADDM-02`, `T-UI-PF-09` |
| 3 | `Pilih Akun yang Ada` (draft grup baru) | Tap | Route Pilih Akun mode `GroupDraft`; kandidat = akun tanpa grup dan belum ada di draft; draft belum berubah | `T-UI-ADDM-03` |
| 4 | `Buat Akun Baru (Login)` (draft grup baru) | Tap | Route Buat Profil target `GroupDraft` | `T-UI-ADDM-04` |
| 5 | `Batal`, scrim, Back | Tap | Sheet tutup; grup/draft tidak berubah | `T-UI-ADDM-05` |

### 8.14 Pilih Akun / Pilih Anggota (`29`/`30 Pilih Akun`, `42`–`45 Pilih Anggota`)

| # | Kontrol | Aksi | Backend & hasil | Tes |
|---|---|---|---|---|
| 1 | Tombol Kembali | Tap / Back sistem (saat tidak sibuk) | Kembali; mode `ExistingGroup`: seleksi dibuang; mode `GroupDraft`: draft tidak berubah; back & tombol diabaikan selama `Tambahkan` diproses | `T-UI-PICK-01` |
| 2 | Baris kandidat (aria `Pilih · <nama>`) | Tap; tap lagi | `selectedIds` toggle; lingkaran centang & latar terpilih berubah; CTA aktif/nonaktif; tidak ada mutasi DB | `T-UI-PICK-02` |
| 3 | CTA nonaktif (`Pilih akun dulu`) | Tap saat 0 terpilih | Tidak ada aksi; `assertIsNotEnabled`; teks label sesuai | `T-UI-PICK-03` |
| 4 | CTA `Tambahkan` (mode grup yang ada) | Tap | `AddMembersToGroupUseCase(groupId, selectedIds)` → kembali ke Halaman Grup; anggota baru di posisi akhir; toast "`<Nama>` ditambahkan ke `<Grup>`" + Urungkan | `T-UI-PICK-04`, `T-GRP-09/10` |
| 5 | CTA `Tambahkan` (mode draft) | Tap | ID terpilih di-append ke `CreateGroupDraft.memberIds` (dedupe); kembali ke form Buat Grup; CTA `Buat Grup · N Akun` terbarui | `T-UI-PICK-05` |
| 6 | Tidak ada kandidat | Buka Pilih Akun saat semua akun sudah ber-grup | Empty state + CTA nonaktif; tidak crash; pengguna dapat kembali & memilih `Buat Akun Baru` | `T-UI-PICK-06` |
| 7 | Kandidat berubah saat layar terbuka | Akun terpilih dipindah/dihapus dari luar (Flow) | Baris hilang, ID dipangkas dari seleksi, CTA menyesuaikan | `T-UI-PICK-07` |
| 8 | CTA double tap | Dua tap cepat | Satu pemanggilan use case; tidak ada anggota/draft ganda | `T-UI-PICK-08` |

### 8.15 Buat Grup (`40 Buat Grup`, `46`–`48`, `51 Buat Grup (baru)`)

| # | Kontrol | Aksi | Backend & hasil | Tes |
|---|---|---|---|---|
| 1 | Tombol Kembali | Tap / Back sistem saat tidak sibuk | Draft dibuang; tidak ada grup/membership dibuat; akun baru yang sempat login tetap di Beranda (`isNew=1`); kembali ke asal; tombol diabaikan saat pembuatan grup berjalan | `T-UI-CG-01` |
| 2 | Input `Nama grup` | Ketik valid; kosong; 33 char; nama bentrok akun/grup | Draft nama + validasi `GroupNameValidator`; error inline + border merah pada field nama saat CTA; nama terpakai divalidasi ulang segar | `T-UI-CG-02`, `T-VAL-13` |
| 3 | Tombol `Hapus <nama>` pada anggota draft (aria `Hapus X · area`) | Tap | ID dihapus dari draft; akun tetap ada di DB (di Beranda bila tidak jadi anggota grup); label CTA & jumlah berubah; `isNew` tidak berubah | `T-UI-CG-03` |
| 4 | Tombol garis putus-putus `Tambah Anggota` | Tap | Sheet Tambah Anggota mode `GroupDraft` dengan `sub = Untuk grup <nama>` (atau default) | `T-UI-CG-04` |
| 5 | CTA nonaktif `Buat Grup` (0 anggota) | Tap | Tidak ada aksi; `assertIsNotEnabled` | `T-UI-CG-05`, `T-GRP-05` |
| 6 | CTA `Buat Grup · N Akun` | Tap saat valid | `CreateGroupUseCase(name, memberIds)` → grup baru di akhir blok grup; anggota hilang dari Beranda; `isNew=0`; draft bersih; navigasi Beranda; toast "Grup `<Nama>` dibuat" + Urungkan | `T-UI-CG-06`, `T-GRP-01/02` |
| 7 | CTA dengan nama invalid/bentrok atau anggota sudah ber-grup | Tap | Error inline; draft dipertahankan; ID yang sudah ber-grup dipangkas + pesan; tidak ada grup dibuat; error `MEMBER_IN_GROUP`/`ALREADY_IN_GROUP`/lainnya dipetakan ke pesan masing-masing (bukan pesan nama terpakai) | `T-UI-CG-07`, `T-GRP-03/04/06` |
| 8 | IME action Done di nama grup | Tekan Done | Memicu validasi + aksi CTA yang sama; menghapus anggota dari draft membersihkan error | `T-UI-CG-08` |
| 9 | CTA double tap | Dua tap cepat | Satu grup, satu UndoOffer, satu navigasi | `T-UI-CG-09` |
| 10 | Pratinjau anggota & avatar grup | Tambah akun lama + akun baru | Avatar gabungan (≤3 monogram), nama, chip token, tag `Baru` untuk akun baru; setelah grup dibuat tag hilang (`isNew=0`) | `T-UI-CG-10` |

### 8.16 Mode Tandai / Pilih Akun (`04 Tandai 0`, `05`–`07`, `70 Tandai Pribadi`)

| # | Kontrol | Aksi | Backend & hasil | Tes |
|---|---|---|---|---|
| 1 | `Batal` (pil kanan atas) | Tap saat ada seleksi; tap lagi saat seleksi kosong | Tap pertama membersihkan seleksi; tap berikutnya keluar dari Tandai ke layar asal (Beranda atau Pengaturan); Back sistem mengikuti aturan yang sama; tanpa mutasi; semua aksi diabaikan saat aksi massal berjalan | `T-UI-MARK-01` |
| 2 | Baris akun (select circle, aria `Baris · <nama>`) | Tap toggle | `selectedIds` berubah; pil `N dipilih`; latar/centang berubah; tombol aksi mengikuti `SelectionPolicy` (Sematkan/Lepas Pin) | `T-UI-MARK-02`, `T-SEL-02…05` |
| 3 | Tombol `Hapus`, `Sematkan`/`Lepas Pin`, `Masukkan ke Grup` | Render saat 0 terpilih | Semua nonaktif (abu-abu) & tidak dapat diklik | `T-UI-MARK-03`, `T-SEL-01` |
| 4 | Aksi `Hapus` (merah) | Tap saat 1 atau 2 terpilih | Dialog konfirmasi muncul dengan judul/body sesuai jumlah; belum ada baris terhapus | `T-UI-MARK-04`, `T-UI-DEL-04` |
| 5 | Aksi `Sematkan` | Tap pada 1 akun / campuran | `TogglePinForSelectionUseCase`: akun belum pinned mendapat `pinIndex` berikutnya; `isNew=0`; navigasi Beranda; toast + Urungkan | `T-UI-MARK-05`, `T-ACC-37/39` |
| 6 | Aksi `Lepas Pin` (label berubah saat semua terpilih sudah pinned) | Tap pada 1 / semua pinned | `TogglePinForSelectionUseCase`: semua `pinIndex=NULL`; kembali ke urutan non-pin; toast "… dilepas dari pin" + Urungkan | `T-UI-MARK-06`, `T-ACC-38` |
| 7 | Aksi `Masukkan ke Grup` | Tap saat ada grup; saat belum ada grup | Ada grup → Sheet Pindahkan ke Grup (`count=N`); tanpa grup → tombol nonaktif + petunjuk buat grup | `T-UI-MARK-07`, `T-UI-MOVE-03` |
| 8 | Data berubah saat layar terbuka | Akun terpilih hilang dari Beranda (mis. dipindah proses lain) | Baris hilang; seleksi dipangkas; pil & tombol menyesuaikan; tanpa crash | `T-UI-MARK-08`, `T-SEL-09` |
| 9 | Asal navigasi | Masuk dari Menu (`Tandai Akun`) vs dari Pengaturan (`Kelola Akun & Grup`) | `Batal`/sukses kembali ke asal masing-masing; `Batal` di Pengaturan → Pengaturan | `T-UI-MARK-09` |
| 10 | Aksi double tap | Dua tap cepat pada Sematkan/Hapus | Satu mutasi; untuk Hapus hanya satu dialog/offer | `T-UI-MARK-10` |

### 8.17 Sheet Pindahkan ke Grup (`11`–`13`, `74`)

| # | Kontrol | Aksi | Backend & hasil | Tes |
|---|---|---|---|---|
| 1 | Baris grup (aria `Pilih · <nama grup>`) | Tap | `MoveAccountsToGroupUseCase(ids, groupId)`: membership posisi akhir, `pinIndex=NULL`, `isNew=0`; akun hilang dari Beranda; navigasi Beranda; toast "`<Nama>` dipindahkan ke `<Grup>`" / "N akun dipindahkan…" + Urungkan | `T-UI-MOVE-01`, `T-ACC-42/43` |
| 2 | `Batal`, scrim, Back | Tap | Sheet tutup; tetap di Tandai dengan seleksi utuh | `T-UI-MOVE-02` |
| 3 | Tanpa grup | Sheet tidak dapat dibuka dari Tandai | Tombol `Masukkan ke Grup` nonaktif + petunjuk (lihat `T-UI-MARK-07`) | `T-UI-MOVE-03` |
| 4 | Baris grup double tap | Dua tap cepat | Satu pemindahan, satu offer | `T-UI-MOVE-04`, `T-ACC-46` |

### 8.18 Dialog Konfirmasi Hapus Akun (`08`–`10 Konfirmasi Hapus`, `71`)

| # | Kontrol | Aksi | Backend & hasil | Tes |
|---|---|---|---|---|
| 1 | `Batal`/`Cancel` | Tap | Dialog tutup; tetap di Tandai; seleksi & akun utuh | `T-UI-DEL-01` |
| 2 | `Hapus`/`Hapus N Akun` (konfirmasi) | Tap | `DeleteAccountsUseCase`: akun dihapus + `pending_purges(purgeAfter=now+5000)` + snapshot; navigasi Beranda; toast "`<Nama>` dihapus"/"N akun dihapus" + Urungkan; engine belum disentuh | `T-UI-DEL-02`, `T-ACC-30/31`, `T-UND-10` |
| 3 | Konfirmasi double tap | Dua tap cepat | Satu `DeleteAccountsUseCase`, satu offer, tidak ada purge/akun ganda | `T-UI-DEL-03`, `T-ACC-33` |
| 4 | Teks dialog jamak/tunggal ID & EN | 1 akun vs 2 akun; `id` vs `en` | "Hapus Akun?" / "Hapus 2 Akun?"; body & label tombol sesuai jumlah/bahasa | `T-UI-DEL-04`, `T-I18N-12` |

### 8.19 Layar & dialog pendukung (MISC)

| # | Kontrol | Aksi | Backend & hasil | Tes |
|---|---|---|---|---|
| 1 | Tentang Muse Multi *(belum di prototipe)* | Buka dari Pengaturan; Back | Menampilkan nama aplikasi, versi `x.y.z (code)`, nama paket; Back menutup tanpa efek | `T-UI-MISC-01`, `T-INFO-01` |
| 2 | Panduan Login | Buka dari sheet Tambah Akun; Back | Halaman statis (teks panduan login aman, terlokalisasi); Back kembali | `T-UI-MISC-02` |
| 3 | Layar "WebView tidak didukung" *(belum di prototipe)* | Buka sesi/login saat `engine.support()=UNSUPPORTED` | Layar penjelasan + tombol `Perbarui Android System WebView` (intent `market://details?id=com.google.android.webview`, fallback https Play) + `Kembali`; tidak ada akun/sesi yang diubah | `T-UI-MISC-03`, `T-INS-01` |
| 4 | Alur setup PIN (P1) *(belum di prototipe)* | Aktifkan Kunci Aplikasi pertama kali | Layar/dialog PIN 6 digit + konfirmasi (dapat digulir, `systemBarsPadding`, keypad Backspace berlabel aksesibilitas); digit/backspace membersihkan pesan error; tidak cocok → error & ulang; sukses → `AppLockManager.setEnabled(true, pin)`; Batal → tetap nonaktif | `T-UI-MISC-04`, `T-LOCK-02/03` |
| 5 | Layar kunci (P1) *(belum di prototipe)* | Cold start / kembali dari background melewati timeout | Overlay kunci menutupi konten (dapat digulir, `systemBarsPadding`); PIN salah → pesan + penghitung; 5× salah → lockout dengan hitung mundur dari sisa waktu lockout (digit/backspace tidak menghapus hitung mundur); biometrik → buka; Back tidak menembus; sukses → konten sebelumnya | `T-UI-MISC-05`, `T-LOCK-04…12` |
| 6 | Sheet `Kunci Otomatis` (P1) *(belum di prototipe)* | Pilih opsi / Batal | Opsi `{Segera, 1 menit, 5 menit, 15 menit}` → `SetAutoLockTimeoutUseCase`; subjudul baris berubah; Batal tanpa perubahan | `T-UI-MISC-06`, `T-LOCK-08` |
| 7 | Toast global & error tak terduga | Tindakan menghasilkan `Unexpected` / pindah layar saat toast aktif | Snackbar error generik + log aman (tanpa data sensitif), tanpa crash; host toast Activity mempertahankan Undo saat pindah layar, mengganti saat offer baru, hilang saat kedaluwarsa | `T-UI-MISC-07`, `T-UND-07/08` |

### 8.20 Kontrol WebView & dialog sistem (WEB)

| # | Kontrol | Aksi | Backend & hasil | Tes |
|---|---|---|---|---|
| 1 | Dialog izin situs — `Izinkan`/`Allow` | Situs meminta kamera/mikrofon; pengguna menekan Izinkan | `PermissionCoordinator`: dialog native menyebut situs & jenis; setuju → minta izin runtime Android (`CAMERA`/`RECORD_AUDIO`) → hasil → `PermissionRequest.grant(resources)`; ditolak runtime → `deny()` | `T-UI-WEB-01`, `T-INS-07` |
| 2 | Dialog izin situs — `Tolak`/`Deny`, Back, scrim | Tap Tolak | `PermissionRequest.deny()`; tidak ada izin runtime diminta; situs menangani penolakan | `T-UI-WEB-02` |
| 3 | Izin runtime Android ditolak permanen | Pengguna menolak dialog sistem / "Don't ask again" | `grant` tidak dipanggil → `deny()`; pesan singkat + arahan ke pengaturan aplikasi bila relevan | `T-UI-WEB-03` |
| 4 | File chooser sistem | Situs membuka `<input type=file>`; pilih file / batal | `onShowFileChooser` → `ActivityResultContracts.OpenDocument`; hasil → `Uri[]`; batal → `null`; single/multiple sesuai modes | `T-UI-WEB-04`, `T-INS-08` |
| 5 | Unduhan dari situs | Tap tautan unduhan | `DownloadHandler`: hanya http/https, nama file disanitasi (≤120 char, tanpa `/ \\ ..`/kontrol, dedupe `(1)`), `blob:`/`data:` ditolak/diiktisarkan; notifikasi/Toast hasil | `T-UI-WEB-05`, `T-INS-09` |
| 6 | Tautan eksternal & skema berbahaya | Tap tautan host asing / `javascript:` / `intent:` | `NavigationPolicy`: host asing https → `OPEN_EXTERNAL` (Custom Tab/browser); `javascript:`/`file:`/`content:`/`data:` → `BLOCK`; `mailto:`/`tel:` → luar; `intent:` hanya `ACTION_VIEW` aman | `T-UI-WEB-06`, `T-INS-10`, `T-NAV-01…20` |
| 7 | Tombol Back sistem di layar sesi | Back berulang | Urutan: tutup popup dulu → `webView.goBack()` bila bisa → keluar layar sesi; tidak ada crash | `T-UI-WEB-07`, `T-INS-16` |
| 8 | Popup child ditutup | `window.close()` atau Back saat popup fokus | `onCloseWindow` → `destroy()` child; parent kembali aktif; profil tetap sama | `T-UI-WEB-08`, `T-INS-04/15` |

> Kolom `T-UI-WEB-*` dijalankan di L1 dengan `PermissionCoordinator`/`FileChooserCoordinator`/`DownloadHandler` nyata dan `WebChromeClient` palsu; verifikasi terhadap WebView nyata ada di `T-INS-*` (L2).

---

## 9. Tahap Implementasi Backend (B0–B7)

Prasyarat mutlak: perintah **"buat code"** dari pengguna. Keputusan §10.3 sudah dikonfirmasi 29 Des 2026 (emulator di PC ini, GitHub Releases, default lain disetujui). Urutan tahap tidak dilompati; setiap tahap ditutup hanya bila exit criteria terpenuhi. Estimasi indikatif; total ± 7–11 hari kerja (di luar waktu tunggu akses akun Muse dan unduhan emulator ± 2–3 GB).

### B0 — Technical spike & keputusan (0,5–1 hari)
- **Pekerjaan (persiapan perangkat):** pasang `cmdline-tools` + `emulator` + system image `system-images;android-35;google_apis;x86_64` lewat `sdkmanager`, terima lisensi, buat AVD `muse_api35` (profil pixel, RAM 4 GB, disk 8 GB), tambahkan `platform-tools` ke PATH sesi, verifikasi `adb devices` dan boot emulator (akselerasi hypervisor WHPX).
- **Pekerjaan (spike):** proyek harness minimal (di luar kode produksi) untuk: (1) cek `WebViewFeature.MULTI_PROFILE` di emulator target (API 35, Android System WebView terbaru); (2) login nyata `muse.ai` — pengguna melakukan login langsung di emulator dengan metodenya (email/HP, popup Facebook/Instagram, 2FA); (3) urutan `setProfile`, dua profil terisolasi, persistensi setelah force-stop; (4) popup & cookie pihak ketiga; (5) `Ed25519Verifier` di minSdk (BC vs RFC 8032 murni) dengan test vector; (6) inspeksi DOM Muse untuk token, unread, kartu izin, preview, nama akun (selector v1); (7) kelayakan klik Izinkan/Tolak + ack; (8) kelayakan kirim pesan composer; (9) `DownloadManager` + unduhan dari Muse; (10) rotasi WebView (simpan instance).
- **Deliverable:** AVD `muse_api35` siap (boot, terdeteksi `adb`) + `docs/SPIKE-REPORT.md` berisi go/no-go dan tabel keputusan: WebView vs GeckoView/tidak lanjut, `androidx.webkit` version, selector v1 + `MUSE_SELECTOR_VERSION`, mode composer (`INJECT`/`OPEN_SESSION`), mode permission (`CLICK`/`OPEN_SESSION`), UA default vs Chrome mobile, allowlist host final, kebijakan unduhan situs.
- **Tes:** prototipe `T-INS-01/02/04/06`, verifikasi Ed25519, M1–M2 mini.
- **Exit criteria:** emulator API 35 berjalan dan terdeteksi `adb`; semua pertanyaan spike terjawab dengan bukti; bila login Muse di WebView gagal total dan fallback tidak dipilih → proyek dihentikan/dikaji ulang sebelum B1.

### B1 — Fondasi proyek & CI (0,5 hari)
- **Pekerjaan:** Gradle KTS + version catalog (AGP/Kotlin/Compose/Room/DataStore/WebKit/OkHttp/serialization/BC); minSdk/target final; manifest (izin, network security config, aturan backup, FileProvider `updates/`); `BuildConfig` (`UPDATE_MANIFEST_URL`, `UPDATE_PUBLIC_KEY`, `UPDATE_ALLOWED_HOSTS`); `AppContainer`; paket `core` (`AppResult`, `AppError`, `Clock`, `IdGenerator`, `DispatcherProvider`, `Logger`, `UiText`, formatter); dependensi tes & `AppScreenTestRule`; skrip `test-id-map.mjs`; workflow CI.
- **Deliverable:** proyek ter-build, APK kosong terpasang, CI `unit` hijau.
- **Tes:** `T-INFO-01`, smoke Compose test; baseline ukuran APK.
- **Exit criteria:** `assembleDebug`, `testDebugUnitTest`, `lintDebug` hijau; signing config release siap (keystore dibuat & di-backup pemilik di luar repo).

### B2 — Data, domain, aturan bisnis & purge queue (1–1,5 hari)
- **Pekerjaan:** Room v1 (entity, DAO, indeks, FK, transaksi, skema JSON, rencana migrasi); repository + `ActionGate`; Preferences DataStore + corruption handler; validator, name suggester, formatter, `SelectionPolicy`, `UndoManager` + semua `UndoCommand`, use case akun/grup/pin/pindah/hapus/buat/tambah/lepas, proyeksi Home/Group/Search, `PurgeExecutor` + `StartupGate` dengan `FakeProfileEngine`; `AppInfo`; fakes & fixtures dasar.
- **Deliverable:** seluruh lapisan data/domain tanpa UI; skema Room v1 ter-export.
- **Tes wajib lulus:** `T-VAL`, `T-I18N`, `T-INFO`, `T-ACC-01…46`, `T-GRP`, `T-SEL`, `T-UND`, `T-PUR`, `T-PREF`, `T-CACHE-01…08`, `T-UPD-DL`, `T-NAV`.
- **Exit criteria:** suite lulus; cakupan domain/data memenuhi target §7.6; tes migrasi identitas v1 ada; tidak ada pemanggilan `System.currentTimeMillis()`/`UUID.randomUUID()` di kode domain.

### B3 — Engine sesi, ekstraksi, izin, chat (2–3 hari)
- **Pekerjaan:** `WebViewProfileEngine` (AndroidX WebKit), `ProfileSessionTracker`, `StartupGate` nyata di `Application`; `MuseWebViewController` + hardening §4.2/§4.3; `NavigationPolicy` + `MuseHosts` final; popup, `PermissionCoordinator`, `FileChooserCoordinator`, `DownloadHandler`, error/retry, Back, retensi WebView saat rotasi; `SessionStateDetector` + layar Login; skrip `muse-extract.v1.js` + `ActivityPayloadParser` + penjadwal ekstraksi (throttle, retry, stale) + `RefreshActivityUseCase`; `PermissionResponder`; `ChatController` (bila `INJECT`); hook `clearHttpCache`.
- **Deliverable:** layar sesi berfungsi di emulator; script ekstraksi berversi; dokumen selector.
- **Tes wajib lulus:** `T-SESS`, `T-EXT`, `T-PERM`, `T-CHAT`, `T-INS-01…12`, `T-INS-15/16/18`, `T-CACHE-I-01…03`; M1–M6, M14–M16.
- **Exit criteria:** dua profil Muse nyata login berdampingan & persisten di emulator API 35 (bukti M1–M5; HP fisik opsional); izin & chat berfungsi sesuai keputusan B0; pembatalan login & purge tertunda lolos `T-ACC-18/19`, `T-INS-05`.

### B4 — Updater & tooling rilis (1–1,5 hari)
- **Pekerjaan:** `Ed25519Verifier` (sesuai B0), `ManifestVerifier`, `VersionPolicy`, `ManifestFetcher`, `ApkDownloader`, `ApkInstaller` + FileProvider, `UpdateManager` + `UpdateScheduler` + cleanup, modul `:tools:publish` (keygen/sign/verify), Gradle task publikasi manifest, dummy hosting lokal (MockWebServer) untuk staging, repo GitHub Releases publik untuk staging/rilis + `update.json` (URL final diisi ke `BuildConfig`), draf `docs/RELEASE.md`.
- **Deliverable:** rilis staging yang bisa di-update dari vN ke vN+1; CLI publish berfungsi.
- **Tes wajib lulus:** `T-UPD-MAN`, `T-UPD-SM`, `T-UPD-DL`, `T-PUB`, `T-INS-13`, M17–M19 (staging).
- **Exit criteria:** end-to-end staging: auto check → banner → unduh → verifikasi → izin → pasang → vN+1 mempertahankan semua profil & sesi; manifest dirusak/APK salah ditolak; update wajib tidak dapat ditutup; job CI `release-check` hijau.

### B5 — UI lengkap, ViewModel, dan tes tombol (2–3 hari)
- **Pekerjaan:** semua layar Compose sesuai desain v1.2 (tema terang/gelap, string ID/EN, komponen bersama), ViewModel + UiState + `SavedStateHandle`, navigation graph & argumen rute, host sheet/dialog/toast, Search, About, Panduan Login, layar WebView tidak didukung, state kartu pembaruan, UI kunci aplikasi (bila P1), wiring semua tombol, tes `T-UI-*` untuk setiap baris §8, tes I18N/tema/aksesibilitas global.
- **Deliverable:** aplikasi lengkap secara fungsi; laporan matriks §8 100% baris bertes.
- **Tes wajib lulus:** semua `T-UI-*`, `T-UI-I18N-*`, `T-UI-THEME-01`, `T-UI-A11Y-01`; M7–M13, M20–M23.
- **Exit criteria:** seluruh baris §8 hijau di Robolectric; uji manual alur UI di HP lulus; tidak ada tombol tanpa handler; teks tidak ada yang keras Indonesia di build `en`.

### B6 — Hardening, keamanan, performa (1 hari)
- **Pekerjaan:** review keamanan (manifest, network security config, WebView, FileProvider, logging aman, backup), uji properti/fuzz untuk validator/parser/verifier, uji race/konkurensi & proses-mati, audit dependensi, R8 + aturan keep (Room, serialization, BC), ukur ukuran APK, lint ketat, `T-PERF-01`, review aksesibilitas, dokumentasi `docs/TESTING.md`.
- **Deliverable:** laporan hardening + APK release candidate.
- **Tes wajib lulus:** seluruh suite L0–L2 + `T-PERF-01` + `T-UI-A11Y-01`; checklist keamanan §4.7.
- **Exit criteria:** 100% ID non-manual di dokumen ini lulus & terpetakan; tidak ada temuan keamanan tinggi/sedang terbuka; lint 0 error; build release R8 berjalan.

### B7 — Rilis v1.0 & verifikasi perangkat uji (0,5–1 hari)
- **Pekerjaan:** keystore rilis final (dibuat & di-backup pemilik), build release bertanda tangan, `publish` dengan kunci produksi (kunci publik ditanam di `BuildConfig`), unggah APK + `update.json` ke GitHub Releases (repo publik) lalu tag rilis; checklist manual M1–M28 lengkap dengan 2+ akun Muse nyata di emulator API 35 (HP fisik opsional bila tersedia); rencana darurat (tarik manifest / rilis perbaikan); finalisasi `README.md`, `TESTING.md`, `RELEASE.md`.
- **Deliverable:** APK v1.0 + `update.json` + laporan checklist manual bertanda tangan.
- **Exit criteria:** Definisi Selesai §10.4 terpenuhi; rilis ditandai.

---

## 10. Keputusan Teknis, Risiko, Konfirmasi Pengguna & Definisi Selesai

### 10.1 Keputusan teknis yang direkomendasikan

| Topik | Rekomendasi | Alternatif / cadangan | Catatan |
|---|---|---|---|
| Verifikasi Ed25519 di Android | `Ed25519Verifier` memakai BouncyCastle (`bcprov`, di-shrink R8) | Implementasi RFC 8032 murni Kotlin | `Signature("Ed25519")` platform API 33+ & belum konsisten; JDK 21 hanya untuk tooling/unit test. Dipastikan di B0 |
| Struktur modul | `:app` (Android) + `:tools:publish` (JVM) | Multi-module penuh (`:core:data`, `:core:domain`) | Batas paket ketat di `:app`; tools tidak berbagi kode verifier agar saling memeriksa (roundtrip `T-PUB-07`) |
| Mesin sesi | AndroidX WebKit `ProfileStore`/`setProfile` (`androidx.webkit` ≥ 1.9, pin versi stabil terbaru saat B1) | GeckoView (fallback bila spike gagal) | Wajib cek `WebViewFeature.MULTI_PROFILE`; layar panduan update WebView bila tidak didukung |
| Alur pembuatan akun | `Profil Kosong` = form → tiket; `Login Akun Muse` = quick login; membership grup baru ditambahkan saat `CompleteLogin` | Insert membership saat `BeginNewAccount` | Menghindari akun "terjebak" di grup yang tak terlihat/dihapus dari Beranda bila login dibatalkan |
| Back di layar Login | Rollback (`CancelNewAccountUseCase`) + purge queue | Biarkan akun `PENDING_LOGIN` di Beranda | Prototipe kembali ke form; draft form tetap utuh |
| Undo & purge | Satu slot global 5 dtk; snapshot memori; `pending_purges` dihapus saat undo; cold start purge semua baris | Multi-slot / undo persisten | Undo tidak melintasi proses mati |
| Hapus Cache | Lewati `cacheDir/updates/`; bersihkan HTTP cache WebView best-effort | Batalkan unduhan dulu (Conflict) | Tidak mengganggu update yang siap dipasang; sesi tidak pernah disentuh |
| Penjadwalan update | Cold start + manual; throttle 24 jam (hanya sukses yang memperbarui timestamp) | WorkManager | Tanpa WorkManager; hemat & deterministik untuk pengujian |
| Format manifest | Amplop base64 + Ed25519, payload strict, batas 24 KB/16 KB | JSON kanonik (JCS) | Tanpa kanonikalisasi JSON; `T-UPD-MAN-01…15` |
| Chat composer & izin Muse | **Dihapus dari UI v1.0.5-dev**: sesi Muse layar penuh (WebView) menjadi satu-satunya antarmuka; izin situs & pengiriman pesan dilakukan di halaman Muse | Backend `PermissionResponder`/`ChatController` internal tetap ada untuk tes L0/L1 | Tidak ada lagi kartu izin/feed/composer/chip token native di layar sesi (§6.5, §8.7) |
| Notifikasi perangkat (v1.0.5-dev) | FGS `specialUse` + satu `GatewayConnection` Noise multiplex per akun `ACTIVE`; gateway **read-only**, cookie profil hanya ke memori; kursor & dedupe di DataStore; notifikasi per akun dengan judul nama tampilan & isi generik | WorkManager periodik (minimal 15 mnt, tidak realtime) atau push (tidak tersedia) | Detail di §3.7, §6.8, dan §8.8; kanal `muse_monitor` LOW (ID 1001) & `muse_messages` HIGH (ID `0x4D550000 + hash16`); baseline senyap sebelum subscribe |
| Kunci aplikasi | P1 di balik feature flag; PIN 6 digit + PBKDF2 ≥ 120.000 + lockout 30 dtk; timeout {0, 60, 300, 900} | Tunda ke v1.1 | Bila ditunda, UI switch/row disembunyikan, backend tidak diimplementasikan |
| Bahasa | Default `id`; pilihan `en`; override locale sistem; **semua layar** dilokalkan | Hanya Beranda/Pengaturan seperti prototipe | Konsisten dengan rencana produk |
| Strategi tes UI | Compose-Robolectric + backend nyata + fake engine; WebView hanya L2 | Instrumented semua tombol | Cepat & andal di CI tanpa emulator untuk mayoritas tes |

### 10.2 Risiko backend & mitigasi

| # | Risiko | Dampak | Mitigasi | Validasi |
|---|---|---|---|---|
| R1 | Meta menolak login di WebView (popup/2FA/UA) | Tinggi — inti produk | Spike B0 dengan login nyata sebelum menulis fitur; UA Chrome mobile + popup/cookie pihak ketiga; fallback GeckoView; go/no-go | M1–M2, `T-INS-02/04` |
| R2 | `ProfileStore.deleteProfile` gagal untuk profil yang sudah diinstansiasi | Sedang | Purge queue + `ProfileSessionTracker` + startup gate sebelum profil dimuat; data akun sudah hilang dari UI walau file tersisa sampai restart | `T-PUR-*`, `T-INS-05`, M10 |
| R3 | Perubahan DOM Muse memutus ekstraksi / `PermissionResponder` | Sedang | Selector berversi `MUSE_SELECTOR_VERSION`, parsing toleran, degradasi bertahap (chip tersembunyi, tanpa izin palsu), fallback sesi penuh; refresh manual. Sejak v1.0.5-dev layar sesi adalah WebView layar penuh sehingga izin & chat tidak bergantung pada kartu/composer native | `T-EXT-*`, `T-SESS-*`, `T-PERM-*` |
| R4 | `Signature("Ed25519")` tidak tersedia di Android lama | Tinggi bila luput | `Ed25519Verifier` dengan BC/RFC 8032, test vector RFC 8032, `T-PUB-07` roundtrip lintas implementasi | `T-UPD-MAN-15`, `T-PUB-07` |
| R5 | Popup login Meta / cookie pihak ketiga diblokir | Tinggi | `setSupportMultipleWindows`, `onCreateWindow` child dengan profil sama, `setAcceptThirdPartyCookies(true)`, uji di spike | `T-INS-04`, M2 |
| R6 | Composer chat native / injeksi JS tidak dapat diandalkan | Rendah (v1.0.5-dev) | UI composer native dihapus; pengguna mengirim pesan langsung di WebView layar penuh; backend `ChatController` hanya internal | `T-CHAT-05`, M1–M6, M26 |
| R7 | Undo/purge rawan balapan atau double delete | Sedang | `ActionGate` + `Mutex`, finalisasi idempoten, tes race & batas waktu | `T-UND-03/17/18`, `T-PUR-12` |
| R8 | DataStore/Room korup atau migrasi rusak | Tinggi | Corruption handler, transaksi ketat, tanpa `fallbackToDestructiveMigration`, tes migrasi + skema ter-export | `T-PREF-07`, tes migrasi |
| R9 | FileProvider/intent/backup bocor | Tinggi | Hanya `updates/`, `exported=false`, `allowBackup=false`, network security config, audit B6 | `T-INS-11/13/14` |
| R10 | APK update gagal dipasang (OEM memblokir / izin tidak dikenal) | Sedang | Alur `ACTION_MANAGE_UNKNOWN_APP_SOURCES`, pesan jelas, `Failed(INSTALL)` non-retryable, panduan OEM di RELEASE/README | `T-UPD-SM-17…20`, M17 |
| R11 | Penyimpanan penuh / unduhan terputus | Sedang | `StorageFull` retryable, `.part` dibersihkan, tanpa resume, cleanup cold start | `T-UPD-SM-13/14/21` |
| R12 | Jam perangkat berubah | Rendah | Undo pakai waktu monotonic; purge/throttle pakai jam dinding + aturan cold start | `T-UND-03`, `T-PUR-10` |
| R13 | WebView reload saat rotasi / bocor memori | Sedang | Retensi instance WebView (ViewModel/holder), `destroy()` saat keluar, tutup popup | `T-INS-15/16`, M21 |
| R14 | Tes tombol lambat/flaky bila memakai WebView nyata | Sedang | L1 Robolectric tanpa WebView; L2 terpisah di CI emulator; fake deterministik | Laporan CI |
| R15 | Gateway internal Muse (`hatch-web`) berubah: bentuk payload `message.assistant`, event side-chat, atau rate limit | Sedang–tinggi untuk notifikasi | Parser defensif dengan beberapa fallback field; `AccountWatcher` backoff eksponensial & auth backoff panjang (tidak pernah mutasi akun); kursor/dedupe mencegah duplikat; kegagalan gateway tidak memengaruhi WebView/sesi; pemantauan log aman | `GatewayProtocolTest`, `ChatEventParserTest`, `AccountWatcherTest`, `T-INS-20`, M28 |
| R16 | OEM membatasi FGS `specialUse` / pengguna menolak `POST_NOTIFICATIONS`, atau service dihentikan sistem | Sedang | Pref default off & izin diminta eksplisit; `startForegroundService` dibungkus try/catch dan disinkronkan ulang saat foreground; `START_STICKY` + `MuseBootReceiver` (`BOOT_COMPLETED`, `MY_PACKAGE_REPLACED`); baris `Optimasi Baterai`; notifikasi monitor memberi status | M25, M28 |

### 10.3 Pertanyaan konfirmasi & status (dijawab pengguna 29 Desember 2026)

Jawaban pengguna: **1. Ya · 2. Emulator · 3. github · 4. ya · 5. ya**. Butir 4–5 ditafsirkan sebagai persetujuan atas default yang direkomendasikan; bila yang dimaksud lain (mis. Kunci Aplikasi wajib v1.0), cukup disampaikan sebelum B5.

| # | Pertanyaan | Jawaban / keputusan | Status & dampak |
|---|---|---|---|
| 1 | Apakah Muse yang dimaksud benar Muse from Meta (`muse.ai`), dan metode login Anda apa (email/HP + kode/kata sandi, Facebook, Instagram, 2FA)? | **Ya** — Muse from Meta (`muse.ai`). Metode login spesifik belum disebut → semua metode diuji di B0; pengguna melakukan login nyata langsung di emulator saat spike. | Terkonfirmasi (metode login terverifikasi di B0) — tidak blocking |
| 2 | Perangkat uji: HP fisik atau emulator di PC ini? | **Emulator** API 35 di PC ini; dipasang di awal B0 (`emulator` + system image + `cmdline-tools`, ± 2–3 GB). HP fisik opsional. | Terkonfirmasi — tidak blocking (`T-INS-*`, M1–M28 di emulator) |
| 3 | Hosting update & URL manifest, daftar host yang diizinkan untuk APK? | **GitHub Releases** (repo publik) untuk manifest & APK (`update.json`); URL final diisi ke `BuildConfig` saat B4/B7. | Terkonfirmasi — tidak blocking |
| 4 | Apakah Kunci Aplikasi (PIN + biometrik) masuk v1.0 atau ditunda? Pilihan waktu kunci otomatis? | **Setuju default**: P1 — dikerjakan setelah fitur inti bila waktu cukup; dapat dinaikkan ke wajib v1.0 sebelum B5. Pilihan timeout {Segera, 1, 5, 15 menit}. | Terkonfirmasi (default) — non-blocking; memengaruhi UI Pengaturan bagian Keamanan |
| 5 | minSdk: Android 8 (26) atau Android 13 (33)? | **Setuju default**: minSdk 26 + BouncyCastle. | Terkonfirmasi (default) — non-blocking |
| 6 | Setuju dengan perilaku Back di layar Login = login dibatalkan & form dikembalikan, serta tombol Urungkan setelah login sukses menghapus akun + sesi baru? | **Setuju** — sesuai §6.1 & prototipe. | Terkonfirmasi — dapat diubah sebelum B5 |
| 7 | Apakah semua layar perlu dilokalkan ke English (prototipe v1.2 hanya Beranda/Pengaturan/Bahasa)? | **Setuju** — semua layar ID/EN. | Terkonfirmasi |
| 8 | Layar yang belum ada di desain (Cari, Tentang, Panduan Login, setup PIN, layar kunci, layar WebView tidak didukung, kartu update progress/error/wajib) — boleh dirancang ringkas saat B5 mengikuti Design System v1.2? | **Setuju** — dibuat ringkas di B5; Search & About masuk v1.0; UI PIN mengikuti butir 4. | Terkonfirmasi |
| 9 | Untuk unduhan dari situs Muse yang membutuhkan cookie sesi, pilih: teruskan via unduhan aplikasi bila memungkinkan, atau arahkan ke browser eksternal? | **Setuju default aman**: buka browser eksternal bila ber-kredensial; keputusan final dari hasil spike B0. | Terkonfirmasi (default) — diputuskan di B0; memengaruhi `DownloadHandler` |

### 10.4 Definition of Done (backend)

1. **Tes terpetakan:** skrip `test-id-map.mjs` menemukan dan melaporkan lulus untuk 100% ID non-`[manual]` di dokumen ini; semua 100% baris matriks §8 memiliki tes `T-UI-*` yang lulus.
2. **Cakupan:** `domain`, `data`, `session` murni, `update` (verifier/policy/FSM), `tools` ≥ 90% baris & ≥ 85% cabang; total kode non-UI ≥ 85% baris; pengecualian terdokumentasi.
3. **Kualitas build:** `testDebugUnitTest`, `lintDebug` (0 error), `assembleDebug`, `assembleRelease` (R8, tersigning), `connectedDebugAndroidTest` (L2) hijau; `tools/publish verify` dan `apksigner verify` lulus; ukuran APK dilaporkan.
4. **Keamanan:** checklist §4.7 lulus; `T-INS-11/14` lulus; tidak ada kunci privat/keystore/secret di repo atau APK; logging aman (tanpa URL ber-token/cookie/data pribadi); gateway notifikasi read-only mutlak—cookie profil hanya ke memori, `notifyCursors` hanya berisi nomor urut tanpa ID sesi mentah/isi chat/cookie/token.
5. **Fungsional pada perangkat uji:** checklist M1–M28 lulus di emulator API 35 (default pengguna; HP fisik opsional), termasuk login 2+ akun Muse nyata, isolasi sesi setelah force-stop, hapus + Urungkan (termasuk dari menu long-press Beranda), ganti bahasa/tema, sesi layar penuh + Back riwayat WebView/popup, notifikasi realtime read-only (izin, monitor FGS, baseline senyap, notifikasi pesan baru, deep link), dan update APK v1→v2 (termasuk Room v1→v2) yang mempertahankan semua profil & sesi.
6. **Dokumentasi:** `docs/SPIKE-REPORT.md`, `docs/TESTING.md`, `docs/RELEASE.md`, `README.md` selesai; `PLAN.md` dan `PLAN-BACKEND.md` sinkron dengan implementasi; setiap penyimpangan keputusan dicatat.
7. **Tidak ada tombol mati:** setiap kontrol di matriks §8 berfungsi sesuai kolom "Backend & hasil", atau disembunyikan berdasarkan keputusan tertulis (mis. fitur P1 ditunda).

### 10.5 Referensi
- `PLAN.md` — visi, MVP, arsitektur awal (§1–§8), pertanyaan (§9), desain v1.2 (§11).
- `design/README.md`, `design/screens.mjs`, `design/parts.mjs`, `design/data.mjs`, `design/skin.mjs`, `design/prototype.mjs`, `design/scripts/prototype-index.json` — sumber label kontrol, state, dan aturan prototipe.
- Android Developers — `ProfileStore`, `Profile`, `WebViewCompat.setProfile`, `WebViewFeature.MULTI_PROFILE`, `WebStorageCompat.deleteBrowsingData`, `WebViewBuilder.setProfile` (androidx.webkit 1.9.0–1.15.0); `java.security.Signature` (Ed25519 API 33+).
- RFC 8032 — EdDSA test vectors; RFC 8410 — format kunci Ed25519 (PKCS#8/SPKI).
- Jetpack DataStore (corruption handler), Room (transaksi & migrasi), OkHttp MockWebServer, Robolectric + Compose UI Test.

---

> **Status dokumen:** acuan implementasi & pengujian untuk **v1.0.5-dev (30 Desember 2026)**; rilis publik terakhir **v1.0.4 (versionCode 5)**. Cakupan: 10 bagian · ID uji backend/engine L0/L1/L2 (termasuk gateway Noise, parser notifikasi, `AccountWatcher`, prefs/cursor) · **174 ID uji tombol** unik di matriks §8 · **28 checklist manual** (M1–M28). Kode aplikasi sudah dibuat dan diuji: **417 tes `:app` + 11 tes `:tools:publish` = 428 tes JVM lulus, 0 gagal**, `NotifierSmokeTest` L2 lulus 2/2 di emulator API 35; verifikasi emulator untuk notifikasi, migrasi Room v1→v2, layar sesi layar penuh, deep link cold/warm, dan menu long-press Beranda tercatat di `docs/TESTING.md`. Pertanyaan §10.3 sudah dikonfirmasi 29 Desember 2026 (emulator, GitHub Releases, default lain disetujui).
