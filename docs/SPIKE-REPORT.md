# Laporan Spike B0 — Muse Multi

Tanggal verifikasi: **29 Desember 2026**. Lingkup: memastikan platform, WebView, dan keputusan teknis
sebelum implementasi (`PLAN-BACKEND.md` milestone B0). Dokumen ini mencatat apa yang **sudah terbukti**
di emulator target dan apa yang **belum** dapat diverifikasi tanpa akun Muse (Meta) nyata.

## 1. Lingkungan yang terverifikasi

| Komponen | Nilai |
|---|---|
| OS / host | Windows, Android SDK di `C:\Users\helgi\AppData\Local\Android\Sdk` |
| Platform SDK | `platforms/android-35` (compileSdk & targetSdk 35), `build-tools/34.0.0`, `36.0.0` |
| Perangkat uji | Emulator AVD `muse_api35` (API 35, `google_apis`, x86_64, akselerasi WHPX), serial `emulator-5554`, layar 1080×2400 @420 dpi |
| Android System WebView | `com.google.android.webview` **124.0.6367.219** (versionCode 636771938, targetSdk 34), preferred & valid |
| WebView lain | beta/dev/canary tidak terpasang |
| Toolchain build | JDK 21 (`jbr-21.0.11`), Gradle 8.9, AGP 8.7.3, Kotlin 2.0.21, KSP 2.0.21-1.0.28 |
| `androidx.webkit` | 1.13.0 |
| Dukungan `MULTI_PROFILE` | **Didukung** — `WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)` benar; saat smoke test WebView membuat direktori profil terpisah (`Default`, `Profile 1..3`) |

Bukti perintah:

```text
adb shell dumpsys webviewupdate
  Current WebView package (name, version): (com.google.android.webview, 124.0.6367.219)
  Preferred WebView package (name, version): (com.google.android.webview, 124.0.6367.219)
  Valid package com.google.android.webview (...) is installed/enabled for all users
emulator -list-avds  ->  muse_api35
```

## 2. Go / No-Go

**GO** untuk WebView + `androidx.webkit` `ProfileStore` pada minSdk 26, dengan catatan:

- Perangkat/WebView yang tidak mendukung `MULTI_PROFILE` ditangani sebagai layar
  `EngineSupport.Unsupported` ("Perbarui Android System WebView") — bukan fallback berbagi cookie.
- Perilaku halaman `muse.ai` yang sebenarnya (DOM terautentikasi, popup login Meta, kartu izin, chat)
  **belum diverifikasi**; selector dan skrip bersifat heuristik versi 1 (lihat §4).

**Tidak dilanjutkan:** GeckoView (ukuran APK besar, ekosistem profil/login tidak sesuai kebutuhan,
tidak diperlukan karena WebView target mendukung isolasi profil).

## 3. Tabel keputusan teknis

| Keputusan | Pilihan final | Alasan / implementasi |
|---|---|---|
| Mesin WebView | **Android System WebView** + `androidx.webkit:webkit:1.13.0` | `ProfileStore`/`WebViewCompat.setProfile` (isolasi per akun), `MULTI_PROFILE`, `DELETE_BROWSING_DATA`; `minSdk 26` memungkinkan `androidx.webkit` modern |
| Versi selector | **v1** (`MuseSelectors.VERSION = 1`, `selectorVersion` dikirim di sinyal/skrip) | `LOGIN_FORM`: `[data-testid="login-form"]`, `form[action*="login" i]`, `input[type="password"]`; `LOGGED_IN_MARKER`: `[data-testid="account-menu"]`, `[data-testid="user-avatar"]`, `[data-muse-logged-in="true"]`, `nav [aria-label*="account" i]`, `a[href*="/account"]`. Naikkan versi bila DOM berubah |
| Mode composer chat | **`INJECT`** (`ChatMode.INJECT`) | Skrip mengisi editor halaman + kirim; `OPEN_SESSION` hanya enum cadangan, `ChatController` menolak dengan `UNSUPPORTED` bila mode bukan `INJECT` |
| Mode izin | **`CLICK`** (skrip halaman) | `PermissionScripts` mencari elemen `[data-permission-id="<id>"]` lalu `[data-muse-action="allow"|"deny"]` (fallback teks), mengembalikan `OK/NOT_FOUND/ERROR/INVALID`; id divalidasi regex `^[A-Za-z0-9._:-]{1,64}$`; tidak memakai `CSS.escape` untuk id, tidak memuat `selectorVersion` |
| UA | **UA Chrome mobile** diturunkan dari UA default WebView | `chromeMobileUserAgent()` menghapus `; wv` dan `Version/x.y` dari UA WebView sehingga mirip Chrome Android; menghindari deteksi "WebView" oleh penyedia login |
| Allowlist host updater | **GitHub**: `github.com`, `objects.githubusercontent.com`, `release-assets.githubusercontent.com`, `raw.githubusercontent.com` (default `GitHubHosts.DEFAULT`) | Dapat di-override via `BuildConfig.UPDATE_ALLOWED_HOSTS` (dipisah koma); hanya HTTPS port 443; subdomain host yang diizinkan; redirect manual maks. 3, tujuan redirect juga wajib lolos allowlist; manifest maks. 24 KB, payload 16 KB |
| Unduhan situs | **Buka di browser eksternal** (`openExternal`) | `handleDownload`: `blob:`/`data:` ditolak (tidak bisa diambil aman tanpa cookie sesi); URL `http(s)` diteruskan ke `onDownloadRequest` bila ada, selain itu `ACTION_VIEW` ke browser default. Ini keputusan B0 karena unduhan Muse butuh cookie sesi |
| Penyimpanan kunci update | Ed25519 (BouncyCastle `bcprov-jdk18on:1.78.1`) + `:tools:publish` | Android platform baru konsisten mendukung Ed25519 di API 33+, jadi verifikasi lintas API 26+ memakai BouncyCastle |
| App Lock | PIN 6 digit PBKDF2-HMAC-SHA256 + biometrik opsional (`androidx.biometric:1.1.0`) | Timeout `{0, 60, 300, 900}` detik; lockout 30 dtk setelah 5 salah; ABI/fragment `FragmentActivity` |

## 4. Yang belum terbukti (butuh akun Muse nyata)

Semua item berikut membutuhkan login manual ke akun Muse (Meta) oleh pemilik akun; tidak dapat diuji
otomatis tanpa kredensial:

1. **Login Meta / popup SSO** — apakah login selesai di halaman utama atau popup `window.open`; popup
   ditangani sebagai child WebView dalam activity yang sama dengan profil yang sama, tetapi alur nyata
   (redirect, CAPTCHA, 2FA) belum diuji.
2. **Deteksi status login** — selector `MuseSelectors.LOGIN_FORM` / `LOGGED_IN_MARKER` adalah heuristik;
   belum diverifikasi terhadap markup `muse.ai` yang login.
3. **Ekstraksi aktivitas** (`MuseScripts`) — asumsi atribut JSON `data-muse-activity` dan field
   `ActionPayload` (`T-EXT-01..12` menguji parsing-nya) belum diverifikasi terhadap halaman Muse nyata;
   token, unread, dan preview bisa saja memerlukan penyesuaian selector.
4. **Kartu izin tertunda** — `PermissionScripts` mengasumsikan `data-permission-id` dan
   `data-muse-action`/teks tombol; belum diverifikasi ada di DOM nyata. Jika tidak ada, fitur izin perlu
   pemetaan ulang selector.
5. **Composer chat** (`ChatScripts`, mode `INJECT`) — selector input/kirim dan perilaku pengiriman belum
   diuji di halaman nyata; fallback = buka sesi / chat gagal `UNSUPPORTED`.
6. **Izin situs & file chooser** — dialog runtime kamera/mikrofon (`onPermissionRequest`), pemilih
   berkas (`onShowFileChooser`), dan unduhan situs belum diuji dengan situs nyata.
7. **Update end-to-end** — **sudah terverifikasi 29 Des 2026** untuk jalur GitHub Releases: APK rilis
   v1.0.0 (versionCode 1) di emulator `muse_api35` mendeteksi v1.0.1 lewat cek otomatis saat cold start,
   mengunduh + memverifikasi SHA-256, melewati izin "Allow from this source", dan terpasang menjadi
   versionCode 2 / versionName 1.0.1 (lihat `docs/TESTING.md`). Belum diuji: OEM fisik, rollback manifest,
   dan update wajib (`--mandatory`/`--min-supported`) pada perangkat.
8. **`deleteProfile` setelah proses mati** — perilaku `ProfileStore.deleteProfile` terhadap profil yang
   pernah dipakai di proses yang sama ditangani lewat `pending_purges` + retry cold start (diuji di L1
   dengan fake engine), belum diverifikasi dengan WebView nyata (rencana `T-INS-05`).
9. **Perangkat fisik / OEM lain** — hanya emulator API 35 yang diuji; perilaku WebView, background
   restrictions, dan installer OEM belum diverifikasi.

## 5. Temuan selama implementasi & smoke test (B5)

- **Halaman `muse.ai` kosong di WebView** — WebView dibuat tanpa `LayoutParams` yang tepat sehingga
  viewport 0×0 dan halaman tidak dirender. Perbaikan di `SessionWebController.createWebView()` dan popup
  child: set `ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT)` dan tunda `load(url)` sampai
  `wv.width/height > 0` (`pendingLoadUrl` + `addOnLayoutChangeListener`). Setelah perbaikan, halaman
  login muse.ai tampil dan quick-login berhasil dimuat di emulator.
- **Dialog full-screen terpotong di Android 15** — Compose BOM dinaikkan ke `2025.06.01`
  (`DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)` pada dialog
  full-screen; `MainActivity` memakai `FragmentActivity` + `enableEdgeToEdge()`).
- **Profil WebView terisolasi** — setelah beberapa akun dibuat, WebView membuat direktori profil
  terpisah (`Default`, `Profile 1..3`) di penyimpanan aplikasi.
- **Smoke test UI end-to-end** (build debug, bahasa Inggris, tema gelap) lulus: login muse.ai, Beranda,
  Beranda dengan 2 akun & grup "Research Team", Tandai (pin/hapus/undo), Cari, Pengaturan (tema, bahasa,
  App Lock PIN 6 digit + auto-lock + kunci saat background + buka kunci + nonaktifkan), Bersihkan Cache,
  Tentang, Panduan Login, sheet Tambah Akun, panel Chat, layar detail grup. Tangkapan layar ada di
  `docs/screens/`.
- **Belum diverifikasi saat smoke test**: login dengan akun Meta nyata, alur izin/chat terhadap halaman
  Muse nyata, dan restart proses setelah login. (Update online end-to-end kemudian diverifikasi terpisah
  pada 29 Des 2026 dengan build release — lihat bagian 4 nomor 7.)

## 6. Rekomendasi langkah berikutnya

1. **Verifikasi DOM dengan akun nyata** — login manual di emulator, periksa Network/DOM `muse.ai` untuk
   memvalidasi `MuseSelectors`, `MuseScripts`, `PermissionScripts`, `ChatScripts`; perbarui selector dan
   naikkan `MuseSelectors.VERSION` bila perlu. Catat hasilnya di dokumen ini (bagian 4).
2. **Siapkan `androidTest` (L2)** — mulai dari `T-INS-01..06` (dukungan `MULTI_PROFILE`, isolasi cookie,
   localStorage/IndexedDB, popup, `deleteProfile` nyata, urutan `setProfile`) memakai halaman uji lokal
   via MockWebServer + WebView nyata; lanjutkan `T-CACHE-I-*` dan `T-INS-13..18`.
3. **Siapkan rilis staging** — isi `UPDATE_MANIFEST_URL`/`UPDATE_PUBLIC_KEY` dengan kunci uji di build
   staging, unggah APK + `update.json` ke repo GitHub Releases uji, dan uji alur update lengkap di
   emulator sebelum rilis produksi.
