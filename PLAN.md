# Rencana Pembuatan APK — Muse Multi-Profile

> Status: **DRAFT RENCANA + DESAIN UI/UX & PROTOTIPE SIMULASI** — belum ada kode aplikasi yang dibuat. Desain UI/UX (v1.2) dan prototipe interaktif berupa simulasi klik sudah tersedia di `design/` (lihat bagian 11). Rencana teknis backend + strategi pengujian mendalam sudah disusun di `PLAN-BACKEND.md` (lihat bagian 12). Pengerjaan kode dimulai setelah Anda mengatakan **"buat code"**.
> Keputusan pengguna (29 Des 2026): perangkat uji **emulator** di PC ini · hosting update **GitHub Releases** · default lain di `PLAN-BACKEND.md` §10.3 disetujui. Menunggu perintah **"buat code"**.
> Tanggal: 29 Desember 2026
> Lokasi proyek: `G:\Muse apk`

---

## 1. Ringkasan & Tujuan

Membuat aplikasi Android (APK) yang berfungsi sebagai **pengelola banyak akun Muse dalam satu aplikasi**:

- Setiap akun Muse disimpan sebagai **profil terpisah** di dalam APK.
- Pengguna dapat **memberi nama sendiri** pada tiap profil (mis. "Muse Kerja", "Muse Pribadi").
- Login **hanya dilakukan sekali** saat profil pertama kali dibuat. Setelah itu, membuka profil akan langsung masuk ke akun tersebut tanpa login ulang (selama sesi dari Muse masih berlaku).
- Profil **terisolasi satu sama lain** — cookie, localStorage, cache, dan sesi login tidak saling bocor.
- APK dapat **diperbarui secara online** (in-app update) tanpa perlu uninstall dan tanpa menghilangkan profil/sesi yang sudah ada.

---

## 2. Asumsi & Batasan Penting

### Asumsi
1. **Muse yang dimaksud adalah "Muse from Meta"** (situs resmi `https://muse.ai/`, login memakai akun Meta). Jika yang Anda maksud aplikasi Muse lain, rencana ini perlu disesuaikan.
2. Akun Muse Anda dapat login lewat web `muse.ai` di browser.
3. APK didistribusikan **langsung (sideload)** — bukan lewat Google Play. Ini penting karena pembaruan mandiri di dalam aplikasi hanya boleh untuk distribusi di luar Play Store.
4. Pengguna adalah pemilik sah akun-akun yang dimasukkan.

### Batasan (yang perlu dipahami sejak awal)
| Hal | Penjelasan |
|---|---|
| Bukan aplikasi Muse resmi | APK ini adalah "wadah browser" multi-profil yang membuka situs resmi Muse. Tidak berafiliasi dengan Meta. |
| Tidak menyimpan password | Aplikasi **tidak pernah** meminta, membaca, atau menyimpan email/password akun Muse. Login dilakukan manual oleh Anda di halaman resmi Muse di dalam WebView. Yang tersimpan hanyalah sesi (cookie/storage) yang dikelola browser. |
| Tidak ada bypass | Tidak ada VPN/proxy, tidak melewati verifikasi keamanan, captcha, 2FA, atau batas wilayah. Jika akun Anda bisa login di `muse.ai`, profil di APK akan berfungsi. |
| Satu profil tampil sekaligus | Semua profil tetap login (sesinya tersimpan), tetapi Android hanya menampilkan satu profil di layar pada satu waktu. Berpindah profil cukup sekali ketuk. |
| Tanpa notifikasi push | Notifikasi dari akun yang tidak sedang dibuka tidak didukung (WebView tidak mendukung Web Push). Notifikasi hanya muncul saat profil sedang dibuka. |
| Sesi bisa kedaluwarsa | Jika Muse/Meta mengakhiri sesi (logout otomatis, ganti password, verifikasi ulang), profil akan berstatus "Perlu login ulang" dan Anda tinggal login sekali lagi di profil tersebut. |
| ToS Meta | Penggunaan banyak akun harus sesuai Ketentuan Layanan Meta. Aplikasi ini tidak mendorong penyalahgunaan (spam, penipuan, menghindari limit, dsb.). |
| Fitur khusus web | Beberapa fitur Muse di web (mikrofon, kamera, upload file, pembayaran) bisa terbatas atau berperilaku berbeda di dalam WebView dan akan diuji pada tahap spike. |

---

## 3. Ruang Lingkup Fitur

### 3.1 MVP (versi 1.0)
1. **Dashboard Profil**
   - Daftar profil berbentuk kartu: nama profil, label akun (opsional, mis. email tersamar), warna/emoji avatar, status sesi, terakhir dibuka.
   - Pencarian & urutkan (nama / terakhir dibuka).
   - Tombol: **Buka**, **Edit nama**, **Hapus profil** (dengan konfirmasi), **Hapus sesi** (logout paksa + bersihkan data profil).
2. **Tambah Profil**
   - Isi nama profil (wajib, unik) + catatan/label opsional + pilih warna/emoji.
   - Sistem membuat "ruang terisolasi" baru lalu membuka `muse.ai` di dalamnya.
   - Anda login manual seperti biasa di browser (email/HP → kode verifikasi → password/2FA).
   - Setelah terdeteksi sudah masuk, status profil berubah menjadi **Aktif**.
3. **Buka Profil → Langsung Masuk**
   - Mengetuk kartu profil membuka layar Muse dengan sesi profil tersebut.
   - Jika sesi masih berlaku → langsung masuk tanpa login.
   - Jika sesi habis → tampil halaman login Muse; Anda login ulang di profil itu saja.
4. **Isolasi Sesi**
   - Tiap profil punya cookie, localStorage, IndexedDB, cache, dan service worker sendiri.
   - Logout/hapus sesi di profil A tidak memengaruhi profil B.
5. **Layar Profil (WebView)**
   - Dukungan popup login Meta (multi-jendela), cookie pihak ketiga, DOM storage, upload file, unduhan, izin mikrofon/kamera saat diminta situs (dengan dialog konfirmasi).
   - Tombol kembali Android berfungsi untuk navigasi di dalam halaman.
   - Menu kecil (opsional): muat ulang, buka di browser eksternal, info profil.
6. **Pembaruan Online (In-App Update)**
   - Cek versi baru otomatis saat aplikasi dibuka (dan tombol "Cek Pembaruan" manual di Pengaturan).
   - Dialog menampilkan versi, catatan perubahan, ukuran file → tombol **Unduh & Pasang**.
   - Unduh APK dengan progress, verifikasi SHA-256 + tanda tangan digital manifest, lalu membuka pemasang Android.
   - Jika izin "Pasang aplikasi tidak dikenal" belum aktif, aplikasi memandu ke layar izin tersebut.
   - Update bersifat **opsional** (bisa dilewati) atau **wajib** (ditentukan dari manifest, mis. jika versi lama tidak lagi didukung).
7. **Pengaturan**
   - Cek pembaruan, versi aplikasi, info penyimpanan, hapus cache semua profil, tentang aplikasi, tautan kebijakan privasi.
8. **Identitas Aplikasi**
   - Nama aplikasi, ikon, splash screen, tema Material 3 (terang/gelap mengikuti sistem).

> **Pembaruan desain v1.1 (rinci di bagian 11):** dasbor dikembangkan menjadi layar **"Muse Saya"** dengan **grup akun** (banyak akun Muse dalam satu grup; 1 akun = 1 grup; anggota grup tidak tampil di Beranda), **sematkan (pin)** akun di urutan teratas, **mode tandai** untuk hapus / sematkan–lepas pin / pindahkan ke grup (hapus selalu lewat dialog konfirmasi), serta **sisa token Muse** di setiap akun dan totalnya di halaman grup.
>
> **Pembaruan desain v1.2 (rinci di bagian 11):** kerapian form input (nama profil, label akun, login, nama grup — teks & kursor rata tengah), **Pengaturan** ditata ulang dengan bagian **Tampilan**: tombol on/off **baris lingkaran akun di Beranda**, **Tema Gelap**, dan pilihan **Bahasa (Indonesia / English)** lewat sheet Bahasa; Beranda & Pengaturan punya varian tema gelap dan bahasa Inggris.

### 3.2 Fase Lanjutan (opsional, setelah MVP stabil)
- Kunci aplikasi: PIN + sidik jari/biometrik untuk membuka dashboard.
- Shortcut profil di home screen (tekan lama ikon aplikasi → pilih profil).
- Drag untuk mengurutkan ulang akun (di luar urutan pin) dan urutan grup.
- Info penggunaan penyimpanan per profil.
- Ekspor/impor **daftar profil saja** (nama & warna; tanpa sesi) untuk pindah perangkat.
- Statistik ringan (terakhir dibuka, berapa kali dibuka).

### 3.3 Di Luar Lingkup
- Menyimpan atau mengisi otomatis email/password (autofill kredensial).
- Otomasi login/aktivitas di dalam Muse.
- Notifikasi push untuk semua akun sekaligus.
- Menjalankan beberapa profil di layar bersamaan (kecuali sekadar split-screen bawaan Android).
- Bypass region/usia/verifikasi Meta.
- Versi iOS/desktop.

---

## 4. Arsitektur Teknis

### 4.1 Stack yang Diusulkan
| Komponen | Pilihan | Alasan |
|---|---|---|
| Bahasa | Kotlin | Standar Android modern |
| UI | Jetpack Compose + Material 3 | Cepat, konsisten, mudah dirawat |
| Konten Muse | Android WebView via `androidx.webkit:webkit` | Mesin browser sistem, ukuran APK kecil |
| Isolasi profil | **WebView Multi-Profile API** (`ProfileStore`, `WebViewCompat.setProfile`) | API resmi AndroidX untuk banyak profil WebView terisolasi dalam satu proses |
| Database metadata | Room (SQLite) | Daftar profil, pengaturan status |
| Preferensi | DataStore | Pengaturan aplikasi |
| HTTP (update) | OkHttp | Cek manifest & unduh APK |
| Keamanan manifest | Tanda tangan Ed25519 (JDK `EdDSA`) | Mencegah manifest/APK palsu |
| Pengujian | JUnit, Robolectric, Compose UI Test, MockWebServer, Espresso | Unit + instrumented |
| Build | Gradle Kotlin DSL, AGP stabil terbaru yang kompatibel | JDK 21 tersedia di mesin ini (`C:\Users\helgi\.jdks\jbr-21.0.11`) |

### 4.2 Isolasi Sesi — Pendekatan Utama
AndroidX WebKit (versi 1.9.0+) menyediakan `ProfileStore` yang memberi tiap profil ruang data WebView sendiri:

- `ProfileStore.getInstance().getOrCreateProfile("muse_<uuid>")`
- `WebViewCompat.setProfile(webView, "muse_<uuid>")` sebelum memuat halaman.
- `Profile.getCookieManager()`, `getWebStorage()`, `getServiceWorkerController()` — cookie, localStorage, IndexedDB, service worker terpisah per profil.
- `ProfileStore.deleteProfile("muse_<uuid>")` saat profil dihapus.
- Nama profil di penyimpanan memakai **UUID**, bukan nama tampilan, sehingga rename tidak merusak sesi.

**Syarat:** fitur `WebViewFeature.MULTI_PROFILE` harus didukung oleh Android System WebView di perangkat (umumnya WebView modern yang ter-update dari Play Store).

**Rencana kompatibilitas:**
1. Saat aplikasi dibuka, cek `WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)`.
2. Jika didukung → mode utama (Multi-Profile).
3. Jika tidak didukung → tampilkan layar "Perbarui Android System WebView" dengan panduan ke Play Store.
4. Jika perlu dukungan perangkat lama, opsi cadangan:
   - **GeckoView** (mesin Firefox) dengan `contextId` per profil — isolasi cookie & localStorage per konteks; ukuran APK bertambah ±40–70 MB; login lebih tahan terhadap pemblokiran WebView.
   - **Snapshot cookie + localStorage** per profil di satu WebView — paling ringan tapi tidak mencakup IndexedDB/service worker dengan sempurna.
   - Keputusan diambil setelah **Tahap 0 (Spike)** dan info perangkat target dari Anda.

### 4.3 Alur Utama

```
Dashboard ──[+ Tambah Profil]──► Form nama/warna ──► Buat profil (uuid) ──► WebView muse.ai (profil baru)
                                                                                   │
                                                                         Login manual oleh pengguna
                                                                                   │
                                                                     Terdeteksi sudah masuk ──► Simpan status "Aktif" ──► Dashboard
Dashboard ──[tap kartu profil]──► WebView profil tsb ──► muse.ai (sesi tersimpan) ──► langsung masuk
```

**Alur hapus profil (disempurnakan — lihat `PLAN-BACKEND.md` §3.2, §4.1, §6.1):** konfirmasi → akun dihapus dari Room + entri `pending_purges` + tawaran **Urungkan** 5 dtk → bila tidak diurungkan: `deleteProfile(uuid)` dijalankan saat jendela Undo habis (profil belum dimuat di proses itu) atau oleh startup gate saat cold start berikutnya (profil sudah pernah dimuat di proses berjalan).
**Alur hapus sesi:** konfirmasi → tutup WebView profil → hapus cookie + web storage profil (profil tetap ada, status "Belum login"). Bukan bagian desain v1.2; bila diimplementasikan memakai `ProfileEngine.wipeSessionData` (`PLAN-BACKEND.md` §4.1).

### 4.4 Penyimpanan Data
| Data | Lokasi | Keterangan |
|---|---|---|
| Metadata profil (id UUID, nama, label, warna/emoji, status, timestamp) | Room DB (privat aplikasi) | Bukan rahasia, tetapi tetap di dalam sandbox aplikasi |
| Sesi login (cookie, storage) | Data WebView per profil (dikelola engine) | Tidak pernah disalin keluar; dikecualikan dari backup cloud |
| Preferensi aplikasi (tema, cek update otomatis, dll.) | DataStore | — |
| APK hasil unduhan update | Cache aplikasi | Dihapus setelah terpasang/gagal |
| Kunci publik verifikasi manifest | Di dalam APK (konstanta) | Kunci privat hanya dipegang pengembang |

**Keamanan data:**
- `android:allowBackup="false"` / aturan ekstraksi data mengecualikan data sesi agar tidak ikut Google Backup.
- Tidak ada logging URL yang mengandung token/query sensitif.
- Tidak ada `addJavascriptInterface` (jembatan JS→native dimatikan).
- `setAllowFileAccess(false)`, `setAllowContentAccess(false)` kecuali yang diperlukan untuk upload file.
- Network security config: hanya HTTPS, tanpa cleartext.

### 4.5 Konfigurasi WebView (ringkasan teknis)
- JavaScript, DOM Storage, database, third-party cookies: **aktif** (muse.ai memakai iframe/popup `auth.meta.com`).
- Multi-window (`setSupportMultipleWindows(true)` + `onCreateWindow`) agar popup login Meta tetap di dalam profil yang sama.
- User-Agent: default WebView; jika Meta menolak WebView, dicoba UA Chrome Mobile standar (tanpa penanda `; wv`).
- Izin situs: kamera & mikrofon hanya diberikan setelah dialog konfirmasi pengguna (`onPermissionRequest`), selaras dengan fitur voice Muse.
- File chooser (`onShowFileChooser`) untuk unggah gambar/dokumen.
- Navigasi: domain Meta/Muse (`muse.ai`, `*.meta.ai`, `auth.meta.com`, `accountscenter.meta.com`, `facebook.com`, `instagram.com`, `fbcdn.net`, dll.) tetap di WebView; tautan pihak ketiga tak dikenal dibuka di browser eksternal (Custom Tab) bila diizinkan.
- `setDownloadListener` untuk unduhan dari situs (mis. ekspor data) ke folder Download.

### 4.6 Struktur Modul (rencana folder)
```
app/
  src/main/java/<paket>/
    ui/            → dashboard, form profil, pengaturan, dialog update (Compose)
    profile/       → repository profil, validasi, manajer WebView profile
    web/           → ProfileWebActivity/Composable, WebViewClient/ChromeClient, kebijakan navigasi
    update/        → UpdateChecker, ManifestVerifier, ApkDownloader, ApkInstaller
    data/          → Room (entity, DAO, database), DataStore
  src/test/        → unit test
  src/androidTest/ → instrumented test
docs/              → PLAN.md, TESTING.md, RELEASE.md
tools/             → skrip publikasi rilis (build APK, hitung SHA-256, buat manifest)
update-host/       → contoh berkas manifest update.json
```

---

## 5. Sistem Update Online

### 5.1 Komponen
1. **UpdateChecker** — mengambil manifest JSON dari URL tetap (HTTPS) saat aplikasi dibuka (maks. 1×/24 jam otomatis) dan saat tombol "Cek Pembaruan" ditekan.
2. **Manifest** — berisi versi terbaru, URL APK, SHA-256, ukuran, changelog, flag wajib, dan ditandatangani digital (Ed25519). Aplikasi menolak manifest yang tanda tangannya tidak valid.
3. **ApkDownloader** — mengunduh APK ke cache dengan progress + dukungan batal; verifikasi SHA-256 dan ukuran.
4. **ApkInstaller** — membuka pemasang Android lewat `FileProvider` + intent `ACTION_VIEW` (atau `PackageInstaller` session). Jika izin `REQUEST_INSTALL_PACKAGES` belum aktif, arahkan ke `Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES`.
5. **Setelah terpasang** — aplikasi baru otomatis muncul dengan data profil utuh (selama `applicationId` dan kunci signing sama).

### 5.2 Contoh Isi Manifest (rancangan, bukan kode)
```json
{
  "versionCode": 3,
  "versionName": "1.2.0",
  "apkUrl": "https://<host>/muse-multi/releases/muse-multi-1.2.0.apk",
  "sha256": "<hash apk>",
  "sizeBytes": 9876543,
  "mandatory": false,
  "minSupportedVersionCode": 1,
  "publishedAt": "2026-12-29T10:00:00Z",
  "changelog": [
    "Perbaikan login popup Meta",
    "Tombol hapus cache per profil"
  ],
  "signature": "<tanda tangan Ed25519 atas isi manifest>"
}
```

### 5.3 Alur Publikasi Rilis (dilakukan pengembang setiap ada versi baru)
1. Naikkan `versionCode` & `versionName` di proyek.
2. Build release APK dengan **release keystore** (kunci yang sama selamanya).
3. Jalankan skrip `tools/publish`: hitung SHA-256 dan ukuran, buat manifest baru, tanda tangani dengan kunci privat.
4. Unggah APK + manifest ke hosting.
5. Pengguna yang membuka aplikasi akan mendapat notifikasi update.

### 5.4 Pilihan Hosting (diputuskan: GitHub Releases — 29 Des 2026)
| Opsi | Kelebihan | Kekurangan |
|---|---|---|
| **GitHub Releases** (repo publik) + `raw.githubusercontent.com` untuk manifest | Gratis, andal, ada riwayat versi, bisa juga dipakai Obtainium | APK & manifest bisa diakses publik |
| Cloudflare R2 / Pages / Firebase Storage | Gratis/terjangkau, URL bisa dirahasiakan | Perlu akun & setup awal |
| VPS/server sendiri | Kontrol penuh | Perlu biaya & pemeliharaan |

> **Keputusan pengguna (29 Des 2026): GitHub Releases** (repo publik). APK dan `update.json` diunggah ke GitHub Releases; URL manifest dan kunci publik ditanam di `BuildConfig` saat B4/B7. Detail format manifest bertanda tangan ada di `PLAN-BACKEND.md` §5.1.

### 5.5 Catatan Kebijakan & Kunci
- **Release keystore**: dibuat sekali, disimpan aman, dan di-backup. Jika hilang, update tidak bisa menimpa instalasi lama (pengguna harus uninstall → semua sesi hilang).
- Build debug dan release memakai kunci berbeda → updater hanya untuk build release.
- Jika suatu saat aplikasi ingin dijual di Google Play, mekanisme update mandiri harus diganti dengan Play In-App Updates (kebijakan Play).
- Manifest dilindungi tanda tangan digital: meskipun hosting diretas, penyerang tidak bisa menyuntikkan APK palsu.

---

## 6. Rencana Pengecekan / Pengujian

### 6.1 Unit Test (JVM, tanpa perangkat)
- Perbandingan versi (`versionCode` baru > lama, kasus manifest rusak/lebih lama).
- Verifikasi tanda tangan manifest (valid, diubah 1 bit, kunci salah).
- Verifikasi SHA-256 APK (cocok, tidak cocok, file terpotong).
- State machine updater: idle → checking → tersedia → mengunduh → verifikasi → siap → error → batal.
- Validasi nama profil (kosong, terlalu panjang, duplikat, karakter aneh, trim spasi).
- Repository profil (Room in-memory): tambah, rename, hapus, urutan, pencarian.
- Logika status sesi & heuristic deteksi halaman login.
- Aturan allowlist navigasi (domain diizinkan vs dibuka di luar).

### 6.2 Instrumented Test (perangkat/emulator Android)
- **Isolasi sesi dengan server tiruan lokal (MockWebServer):**
  1. Profil A membuka halaman uji → set cookie `akun=A` + localStorage `A`.
  2. Profil B membuka halaman uji yang sama → harus kosong → set `akun=B`.
  3. Buka A lagi → masih `A`; buka B → masih `B`; setelah aplikasi ditutup-buka ulang tetap terpisah.
  4. Hapus profil A → data B tetap utuh.
- CRUD profil via UI Compose test (tambah, rename, cari, hapus).
- Dialog update dengan MockWebServer (manifest palsu/valid → muncul dialog; unduhan diverifikasi).
- Layar "WebView tidak didukung" saat fitur MULTI_PROFILE tidak tersedia.
- App lock (jika dipilih): PIN salah/benar, biometrik (jika perangkat mendukung).

### 6.3 Checklist Uji Manual di Perangkat Uji (wajib sebelum rilis — dijalankan di emulator API 35; HP fisik opsional; versi lengkap M1–M24 ada di `PLAN-BACKEND.md` §7.7)
- [ ] Login akun A di profil "A" (email/HP + kode + password/2FA) → berhasil masuk.
- [ ] Login akun B di profil "B" → berhasil masuk.
- [ ] Tutup paksa aplikasi → buka lagi → buka A → langsung masuk akun A (tanpa login).
- [ ] Buka B → langsung masuk akun B; chat/riwayat A dan B tidak tertukar.
- [ ] Logout dari A → B tetap login.
- [ ] Hapus sesi A → A minta login, B tetap login.
- [ ] Hapus profil A → profil B aman.
- [ ] Rename profil → sesi tidak hilang, nama baru tampil.
- [ ] Popup login Meta (Facebook/Instagram bila dipakai) berfungsi atau tampil pesan jelas.
- [ ] Mikrofon/kamera/upload file berfungsi saat diminta situs (atau terdokumentasi bila dibatasi).
- [ ] Cek update: naikkan versi di manifest uji → dialog muncul → unduh → izin "pasang aplikasi tidak dikenal" → terpasang → **semua profil & sesi tetap utuh**.
- [ ] Update dengan APK rusak/hash salah → ditolak, ada pesan error.
- [ ] Mode offline / koneksi lambat → pesan ramah, tidak crash.
- [ ] Rotasi layar & tombol back di dalam halaman Muse.
- [ ] Perangkat dengan Android System WebView lama → layar panduan update WebView.

### 6.4 Pengecekan Build & Rilis
- `assembleDebug`, `assembleRelease`, `testDebugUnitTest`, `lintDebug`, `connectedDebugAndroidTest` (jika ada perangkat) — semuanya harus lulus.
- `apksigner verify` untuk memastikan APK release tersigning benar.
- Cek ukuran APK & daftar izin (hanya yang dibutuhkan: INTERNET, REQUEST_INSTALL_PACKAGES, RECORD_AUDIO/CAMERA opsional via runtime, POST_NOTIFICATIONS untuk notifikasi update di Android 13+).
- Uji upgrade `adb install -r v1.apk` → `v2.apk` dan verifikasi data tetap ada.
- (Opsional) CI GitHub Actions: build + test + publish release otomatis.

### 6.5 Kesiapan Lingkungan Saat Ini
| Kebutuhan | Status |
|---|---|
| Android SDK (platform 35 & 37, build-tools 34/36, platform-tools/adb) | Tersedia |
| JDK | Tersedia (JBR 21 di `C:\Users\helgi\.jdks\jbr-21.0.11`, JBR 25 dari Android Studio) |
| Gradle | Cache 8.9 ada; wrapper akan dibuat sesuai AGP |
| Emulator Android | **Dipilih pengguna (29 Des 2026): dipasang di awal B0.** Saat ini belum ada di SDK — perlu paket `cmdline-tools` + `emulator` + system image API 35 (`google_apis`, x86_64), ± 2–3 GB. Disk C: > 250 GB bebas, hypervisor terdeteksi, Android Studio terpasang |
| Perangkat fisik terhubung | Tidak dipilih (opsional bila tersedia) |

> **Keputusan (29 Des 2026):** pengujian instrumented (L2: `T-INS-*`, `T-CACHE-I-*`) dan checklist manual M1–M24 dijalankan di emulator API 35 (`muse_api35`); HP fisik tidak diwajibkan.

---

## 7. Risiko Teknis & Mitigasi

| # | Risiko | Dampak | Mitigasi |
|---|---|---|---|
| 1 | **Meta menolak login di dalam WebView** (halaman "browser tidak didukung" / popup diblokir) | Tinggi — inti fitur | **Tahap 0 spike**: uji login nyata di WebView seawal mungkin. Jika gagal: coba UA Chrome mobile standar + dukungan popup/cookie pihak ketiga. Jika tetap gagal: ganti mesin ke **GeckoView** (`contextId` per profil). Jika semua gagal: sampaikan terus terang dan hentikan sebelum membangun fitur lain. |
| 2 | Perangkat target memakai WebView lama tanpa `MULTI_PROFILE` | Sedang | Cek di perangkat target; minta update Android System WebView; sediakan fallback GeckoView bila perlu |
| 3 | Sesi cepat kedaluwarsa / butuh verifikasi ulang | Rendah–sedang | Status "Perlu login ulang" jelas di kartu profil; login ulang mudah di profil yang sama |
| 4 | Perubahan situs Muse memutus heuristic deteksi login | Sedang | Deteksi berlapis (URL + penanda DOM + cookie) dan selalu bisa di-fallback manual (tombol "Saya sudah login") |
| 5 | Fitur suara/kamera/pembayaran tidak jalan di WebView | Sedang | Uji di spike; dokumentasikan; pembayaran diarahkan ke browser eksternal |
| 6 | Kunci signing hilang → update gagal | Tinggi | Backup keystore + password; dokumentasi di `RELEASE.md` |
| 7 | Pelanggaran ToS Meta karena multi-akun | Sedang | Aplikasi netral (wadah browser), tanpa otomasi/bypass; pengguna bertanggung jawab mematuhi ToS |
| 8 | Region: Muse belum resmi di Indonesia (per info publik Des 2026) | Informasi | Aplikasi tidak menyediakan VPN/bypass; hanya berfungsi bila akun memang bisa login di `muse.ai` |
| 9 | Update mandiri melanggar kebijakan Play | Info | Hanya untuk distribusi APK langsung; jika ke Play, pakai Play In-App Updates |
| 10 | Kompatibilitas JDK/Gradle/AGP | Rendah | Gunakan JDK 21 + versi AGP/Gradle stabil yang kompatibel (diuji di Tahap 1) |

---

## 8. Tahapan Pengerjaan (Estimasi Relatif)

| Tahap | Isi | Estimasi | Output |
|---|---|---|---|
| **0. Technical Spike** | Pasang emulator API 35 (`cmdline-tools` + `emulator` + system image, AVD `muse_api35`). Proyek uji minimal: WebView buka `muse.ai`, coba login nyata, cek dukungan `MULTI_PROFILE`, uji 2 profil terisolasi + persist. Putuskan WebView vs GeckoView. | ± 0,5–1 hari (+ unduhan ± 2–3 GB) | AVD `muse_api35` siap + laporan go/no-go + bukti isolasi |
| **1. Fondasi Proyek** | Gradle, package, ikon, tema, CI opsional, keystore release, skrip build | ± 0,5 hari | APK kosong bisa ter-build & ter-sign |
| **2. Manajemen Profil** | Room, repository, dashboard, form tambah/edit/hapus, pencarian | ± 1 hari | Profil bisa dikelola (belum login) |
| **3. Profil WebView** | Multi-profile store, login flow, deteksi status, popup/izin/upload, hapus sesi | ± 1–2 hari | Inti fitur: login sekali, buka langsung masuk |
| **4. Update Online** | Manifest bertanda tangan, checker, downloader, installer, panduan izin, skrip publish | ± 1 hari | Update dari jarak jauh berfungsi |
| **5. Pengujian & Perbaikan** | Unit test, instrumented test, checklist manual di perangkat/emulator, lint, perbaikan bug | ± 1–2 hari | Laporan pengujian lulus |
| **6. Rilis & Dokumentasi** | APK release final, `README.md`, `RELEASE.md`, `TESTING.md`, cara hosting manifest | ± 0,5 hari | APK v1.0 siap dibagikan |

*Estimasi bersifat indikatif; tergantung hasil spike dan ketersediaan perangkat uji.*

### Kriteria Selesai (Definition of Done) MVP
1. Dua akun Muse berbeda bisa login berdampingan di satu APK dan tetap terpisah sesinya.
2. Buka profil → langsung masuk tanpa login ulang; aplikasi ditutup-buka ulang tetap begitu.
3. Profil bisa dinamai, diubah, dan dihapus dengan bersih.
4. Update APK versi baru muncul otomatis, terpasang, dan tidak menghapus profil/sesi.
5. Semua unit test, lint, dan build release lulus; checklist uji manual di perangkat uji (emulator API 35; versi lengkap M1–M24) lulus.

---

## 9. Pertanyaan Konfirmasi Sebelum "buat code" (sudah dijawab 29 Des 2026)

Jawaban pengguna atas ringkasan 5 butir pertanyaan di akhir dokumen backend: **1. Ya · 2. Emulator · 3. GitHub Releases · 4. Ya (setuju default) · 5. Ya (setuju default)**. Pemetaan ke pertanyaan bagian ini:

1. **Muse yang dimaksud** → **Ya**, Muse from Meta (`muse.ai`).
2. **Metode login akun Anda** → belum disebut spesifik; semua metode (email/HP + kode/kata sandi, Facebook, Instagram, 2FA) diuji saat spike B0 dan pengguna melakukan login nyata langsung di emulator.
3. **Perangkat uji** → **Emulator** API 35 di PC ini, dipasang di awal B0; HP fisik tidak diwajibkan.
4. **Hosting update online** → **GitHub Releases** (repo publik) + `update.json`.
5. **Identitas aplikasi** → tidak dijawab eksplisit; dipakai default "Muse Multi" dengan package `id.musemulti.app` (bisa diganti sebelum B1).
6. **Fitur wajib MVP** → **Ya**, setuju daftar MVP §3.1 dengan default: kunci aplikasi (PIN + biometrik) berstatus P1 (dapat dinaikkan menjadi wajib v1.0 sebelum B5).
7. **Perangkat lama** → **Ya**, APK mendukung Android 8+ (minSdk 26) + BouncyCastle.

> Rincian keputusan & status per pertanyaan: `PLAN-BACKEND.md` §10.3.

---

## 10. Status
- [x] Rencana dibuat (`PLAN.md`)
- [x] Konsep UI/UX v1.2 + prototipe simulasi dibuat di FigCraft (`design/Muse-Multi-UI.figcraft`, lihat bagian 11)
- [x] Rencana backend & pengujian mendalam disusun (`PLAN-BACKEND.md`, lihat bagian 12)
- [x] Konfirmasi pertanyaan bagian 9 & `PLAN-BACKEND.md` §10.3 (29 Des 2026): perangkat uji **emulator**, hosting **GitHub Releases**, default lain disetujui
- [ ] Perintah **"buat code"** dari pengguna
- [ ] Mulai B0 — pasang emulator API 35 (`muse_api35`) + technical spike

---

## 11. Desain UI/UX v1.2 & Prototipe Interaktif (FigCraft)

Konsep antarmuka **Muse Multi** sudah dibuat di FigCraft dan menjadi acuan visual saat tahap coding. Semua masih berupa desain dan **simulasi** — belum ada kode aplikasi.

- **File desain:** `design/Muse-Multi-UI.figcraft` (4 halaman: `01 · Cover`, `02 · Layar`, `03 · Design System`, `04 · Prototipe`)
- **Pratinjau PNG:** `design/preview/` (19 berkas: `00-cover`, `01-beranda` … `12-semua-layar`, plus varian `13-beranda-tanpa-lingkaran` … `18-sheet-bahasa`)
- **Prototipe HTML mandiri:** `design/prototype/Muse-Multi-Prototipe.html` (±20 MB, jalan offline di browser; 98 frame state)
- **Generator & dokumentasi:** `design/README.md`

### 11.0 Perubahan v1.2 (revisi kerapian, tampilan & bahasa)
- **Input dirapikan.** Teks dan kursor pada input nama profil (Buat Profil / Anggota Baru), label akun, nama grup (Buat Grup), serta email & kata sandi (Login resmi Muse) kini benar-benar rata tengah vertikal: input 56 px memakai teks di `y = 19` dan kursor 20 px di `y = 18` mulai `x = 18 + lebar teks + 5`; input 52 px memakai `y = 17,5` (email) dan `y = 16,5` (sandi). Label tombol utama juga dipusatkan ulang (18,5 pada pil 56 px, 16,5 pada pil 52 px, 15 pada tombol 48 px).
- **Bagian "Tampilan" di Pengaturan** (kartu 3 baris di bawah kartu pembaruan):
  1. **Baris lingkaran akun** — switch on/off; bila dimatikan, Beranda menyembunyikan baris lingkaran (–/+ dan avatar) dan daftar "Akun & Pesan" naik mengisi ruang (judul bagian di `y = 122`, daftar mulai `y = 152`).
  2. **Tema Gelap** — switch on/off; seluruh Beranda, Pengaturan, dan sheet Bahasa memakai palet gelap `#0E0E12` / kartu `#1A1A20` / tinta `#F5F5F7` (token lengkap di `design/skin.mjs` dan README).
  3. **Bahasa** — baris dengan nilai saat ini (`Indonesia` / `English`) + chevron → membuka **sheet Bahasa** berisi dua opsi (Indonesia, English) dengan penanda pilihan.
- **Kartu Pembaruan Online diringkas** (tinggi 90 px, `y = 102`): eyebrow di kiri atas; tombol pil **Unduh** (ID) / **Download** (EN) di kanan atas (`y = 17, h = 32`) sejajar blok eyebrow + judul; judul 19 px di `y = 29,5`; baris bawah berisi deskripsi di kiri (`y = 59`) dan **Nanti** / **Later** rata kanan di baris yang sama (`y = 58,5`) — tidak ada lagi dua aksi bertumpuk di kolom kanan — supaya seluruh empat bagian Pengaturan (Tampilan, Keamanan, Akun, Aplikasi) muat dalam satu layar tanpa scroll. Deskripsi ID: "Perbaikan login & pembersihan cache · 18 MB" (agar berjarak ±27 px dari "Nanti").
- **Bahasa Inggris** didemokan pada Beranda ("My Muse", "Accounts & Chats", "11 new", "Permission", "Pinned", "Add Account", preview & waktu) dan Pengaturan/sheet Bahasa; data akun/grup tetap memakai nama pengguna.
- **DKV/file:** semua 98 frame dapat dijangkau dari Beranda di prototipe; 7 kombinasi state (lingkaran × tema × bahasa) dibuat lengkap 8 state agar toggle selalu konsisten saat diklik bolak-balik.

### 11.1 Fitur baru di desain v1.1
- **Grup akun & pesan**
  - Grup dibuat lewat **Buat Grup** (dari sheet **+ Tambah Akun** atau menu `⋯`): isi nama, lalu **Tambah Anggota** → *Pilih Akun yang Ada* (memindahkan akun dari Beranda) atau *Buat Akun Baru (Login)* (akun baru langsung menjadi anggota).
  - **1 akun = 1 grup.** Di Beranda, grup tampil sebagai **satu entitas**: satu lingkaran di baris atas + satu baris di daftar "Akun & Pesan". **Anggota grup tidak pernah muncul di Beranda.**
  - **Halaman Grup:** daftar anggota beserta sisa tokennya, tombol **Tambah Anggota** (dua pilihan yang sama), kartu **Total sisa token** (`640 token · dari 3 akun`), dan menu `⋯` → **Hapus Grup** (konfirmasi; semua anggota kembali ke Beranda).
  - Grup menampilkan status gabungan: cincin amber + `!` + "Minta izin" bila ada anggota yang menunggu izin, dan lencana biru berisi total pesan belum dibaca anggota.
- **Sisa token Muse**
  - Chip `⚡ N token` tampil di setiap akun: baris Beranda, baris anggota grup, layar *Pilih Akun*, header *Izin & Chat*, dan kartu total di Halaman Grup.
  - Tiga varian: normal (`#F1F1ED` / tinta sekunder), **menipis `< 50`** (amber lembut / `#8A4B00`), **habis `= 0`** (merah lembut / `#B93A40`).
- **Sematkan (pin)**
  - Akun yang disematkan selalu berada **di urutan teratas Beranda** (sebelum grup dan akun lain), dengan lencana pin di avatar + tag `Disematkan`; urutan lingkaran atas mengikuti urutan daftar.
- **Tandai akun (multi-pilih)**
  - Masuk dari menu `⋯` → **Tandai Akun** atau dari **Pengaturan → Kelola Akun & Grup**. Header berubah menjadi "Pilih Akun" + pil jumlah `N dipilih` + tombol `Batal`; hanya akun yang bisa ditandai (grup tidak).
  - Bilah aksi bawah: **Hapus** · **Sematkan / Lepas Pin** · **Masukkan ke Grup** (nonaktif abu-abu bila belum ada yang dipilih). Tombol tengah berubah menjadi **Lepas Pin** bila semua akun yang dipilih sudah di-pin.
  - **Hapus** selalu lewat dialog konfirmasi; **Masukkan ke Grup** lewat sheet *Pindahkan ke Grup*; **Urungkan** tersedia pada toast hasil aksi.
- **Toast + Urungkan** untuk umpan balik aksi (hapus, sematkan, lepas pin, pindah grup, buat grup, tambah anggota).

### 11.2 Sepuluh layar utama (`02 · Layar`)
| Layar | Fungsi | Padanan di aplikasi nanti |
|---|---|---|
| 01 Beranda ("Muse Saya") | Baris lingkaran (pin → grup → akun lain, `+` putus-putus, cincin izin, lencana pesan; bisa disembunyikan dari Pengaturan), daftar "Akun & Pesan" dengan tag & chip token, sesi berakhir bertitik merah, tombol **+ Tambah Akun** | Dashboard Compose (Room + state notifikasi/token) |
| 02 Tambah Akun | Sheet di atas blur: Login Akun Muse / Profil Kosong / Buat Grup / Panduan Login + Batal | Aksi tombol **+ Tambah Akun** |
| 03 Buat Profil | Nama (teks & kursor rata tengah), 6 gradien avatar, label opsional, info keamanan, CTA "Buat Profil & Lanjut Login" | Form tambah/edit profil → WebView `muse.ai` |
| 04 Izin & Chat | Header + chip token, kartu "Muse meminta izin" (Tindakan, Kepada, Subjek, Isi) + Tolak / Izinkan; varian izin diberikan/ditolak | Tampilan izin di sesi profil (WebView) |
| 05 Pengaturan | Kartu Pembaruan Online ringkas (Versi 1.2.0, **Unduh**, Nanti), **Tampilan** (Baris lingkaran akun, Tema Gelap, Bahasa), Keamanan, Akun (Kelola Akun & Grup), Aplikasi | Pengaturan + alur update APK + preferensi tampilan/bahasa |
| 06 Halaman Grup | Anggota + token, Tambah Anggota, total token, menu `⋯` (Tambah Anggota / Hapus Grup) | Detail grup |
| 07 Buat Grup | Nama grup (kursor rata tengah), avatar grup, kartu anggota (bisa dihapus), tombol putus-putus Tambah Anggota, CTA "Buat Grup · N Akun" | Form grup baru |
| 08 Tambah Anggota | Sheet: Pilih Akun yang Ada / Buat Akun Baru (Login) | Aksi di Halaman Grup |
| 09 Tandai Akun | Multi-pilih + bilah aksi Hapus · Sematkan/Lepas Pin · Masukkan ke Grup | Mode seleksi di dashboard |
| 10 Konfirmasi Hapus | Dialog di atas blur: "Hapus 2 akun?" + Batal / Hapus 2 Akun | Dialog konfirmasi hapus |

Layar/state pendukung (ada di prototipe): sheet Menu `⋯`, layar Pilih Akun, sheet Pindahkan ke Grup, dialog Hapus Grup?, peramban Login resmi Muse, sheet Buat Akun Baru di dalam grup, sheet **Bahasa** (Indonesia / English), toast + Urungkan, dan hasil tiap aksi (Beranda setelah hapus / sematkan / lepas pin / pindah / buat grup, Halaman Grup dengan anggota baru, serta varian **Baris lingkaran off · Tema Gelap · English** untuk Beranda & Pengaturan).

### 11.3 Prototipe interaktif (simulasi)
- **Cara mencoba:** buka `design/prototype/Muse-Multi-Prototipe.html` di browser (offline), atau di FigCraft buka halaman `04 · Prototipe` → mode Present → flow **"Mulai di Beranda"**.
- **Yang bisa dicoba:**
  1. Beranda → `⋯` → Tandai Akun → pilih Keluarga/Riset → **Hapus** (dialog → Beranda + toast Urungkan), **Sematkan** (pindah ke atas), atau **Masukkan ke Grup** → Tim Studio.
  2. Beranda → `⋯` → Tandai Akun → pilih **Pribadi** → **Lepas Pin** (Beranda kembali tanpa pin), atau Hapus / Masukkan ke Grup (Tim Studio jadi 4 akun, 1.355 token).
  3. Beranda → Tim Studio → Halaman Grup → **Tambah Anggota** → Pilih Akun yang Ada (Bisnis) atau Buat Akun Baru → Video → Login; juga `⋯` → Hapus Grup (3 akun kembali ke Beranda).
  4. Beranda → + Tambah Akun → **Buat Grup** → Tambah Anggota (Keluarga/Riset atau akun baru Kreatif) → Buat Grup → Beranda dengan grup baru sebagai satu entitas.
  5. + Tambah Akun → Login Akun Muse (Muse 7) atau Profil Kosong (Studio → Login).
  6. Beranda → Kerja → Izin & Chat → Izinkan / Tolak → Beranda dengan status baru (9 baru / izin ditolak).
  7. Pengaturan → Kelola Akun & Grup → mode tandai.
  8. **Tampilan & bahasa** — Beranda → ikon Pengaturan → bagian **Tampilan**:
     - switch **Baris lingkaran akun** → Pengaturan dengan switch mati (state `Lingkaran off`) → ikon Beranda → **Beranda tanpa baris lingkaran** (daftar naik, 7 akun terlihat); ikon Pengaturan → hidupkan lagi;
     - switch **Tema Gelap** → Pengaturan bergaya gelap → ikon Beranda → **Beranda gelap** (termasuk daftar, chip token, navigasi);
     - baris **Bahasa** → **sheet Bahasa** → pilih **English** → Pengaturan bahasa Inggris → Beranda "My Muse"; pilih **Indonesia** lewat baris Bahasa lagi untuk kembali;
     - semua kombinasi lain (mis. gelap + English + lingkaran off) bisa dicoba dengan menggabungkan ketiga toggle tersebut — tersedia 8 state lengkap.
- **Batasan simulasi:** semua data adalah contoh; tiap state adalah frame statis 390 × 844 (PNG + area klik) sehingga teks tidak bisa diketik; hanya baris tertentu yang bisa diklik (di mode tandai: Keluarga, Riset, dan Pribadi dari keadaan awal; di Pilih Akun: Bisnis; di Pilih Anggota grup baru: Keluarga & Riset); "Urungkan" mengembalikan ke Beranda awal (bukan undo bertahap); tombol tanpa layar tujuan (Cari, Panduan Login, Nanti, Unduh, Hapus Cache) belum bereaksi; varian tema gelap & bahasa Inggris hanya dibuat untuk **Beranda, Pengaturan, dan sheet Bahasa** — layar lain (sheet Tambah Akun, Buat Profil, Chat, Halaman Grup, dll.) tetap versi terang/Indonesia; di frame varian hanya ikon navigasi (Beranda ↔ Pengaturan) dan toggle/bahasa yang bisa diklik. Prototipe ini alat untuk menyepakati alur & tampilan, bukan aplikasi aslinya. Indeks 98 frame ada di `design/scripts/prototype-index.json`.

### 11.4 Catatan pemetaan saat coding
- **Model data (Room):** `accounts` (id UUID, nama, warna, pinned + urutan pin, status sesi, token), `groups` (id, nama, urutan), `group_members` (account_id unik → aturan 1 akun = 1 grup). Urutan Beranda = pin (urutan pin) → grup → akun lain; anggota grup disaring dari daftar Beranda.
- **Preferensi tampilan (DataStore):** `showCircles` (default `true`), `darkTheme` (default ikuti sistem atau `false`), `language` (`id` / `en`). Baris lingkaran = `LazyRow` di atas daftar; bila `showCircles = false` jangan render `LazyRow` dan mulai daftar dari bagian atas (setara judul bagian `y = 122`, daftar `y = 152` di desain). Tema gelap memetakan palet `DARK` di `design/skin.mjs` ke skema warna Compose (status bar & navigation bar ikut gelap). Bahasa memakai string resources `values/` (Indonesia) + `values-en/` (English) dengan kunci yang sama seperti `STR` di `design/skin.mjs`; nama akun/grup buatan pengguna tidak diterjemahkan; contoh kalimat data (pratinjau chat) mengikuti bahasa.
- **Layout Pengaturan (acuan):** kartu pembaruan `y = 102, h = 90`; label bagian 11,5/650 di `x = 28`; kartu `x = 24, w = 342`, radius 22, tinggi baris 48; kartu Tampilan `y = 224` (3 baris), Keamanan `y = 396` (2), Akun `y = 520` (2), Aplikasi `y = 644` (2); switch 42 × 26 di `x = 284, y = baris + 11`; nilai Bahasa rata kanan sebelum chevron. Sheet Bahasa: `y = 544, h = 212`, opsi 302 × 54 radius 18 + lingkaran pilih 24 px.
- **Input (acuan):** input 56 px radius 18 → teks `y = 19`, kursor `2 × 20` di `y = 18` dan `x = 18 + lebar teks + 5`; placeholder 14,5/400 di `y = 19`; input login 52 px radius 16 → teks email `y = 17,5`, sandi `y = 16,5`. Di Compose cukup `TextAlignVertical.Center` / `Alignment.CenterVertically` — angka ini hanya untuk menjaga gambar desain identik dengan implementasi.
- **Token:** angka sisa token Muse diambil dari data akun di sesi WebView masing-masing profil. Jika Muse tidak menyediakannya secara langsung, chip disembunyikan atau diberi tanda "—" tanpa mengubah tata letak, dan total grup dihitung dari anggota yang punya angka.
- **Izin Muse, pesan belum dibaca, sesi berakhir:** notifikasi izin & kartu izin di chat ditangkap/diteruskan dari sesi WebView ke state aplikasi (dibahas & diuji di Tahap 0–3). Bila data tidak tersedia langsung, badge dapat diturunkan dari deteksi aktivitas atau dinonaktifkan sementara tanpa mengubah tata letak. Untuk grup: lencana biru = total pesan belum dibaca anggota; izin = salah satu anggota menunggu izin.
- **Hapus & Urungkan:** hapus akun menghapus baris Room + menulis `pending_purges` + menawarkan Urungkan 5 dtk; `ProfileStore.deleteProfile(uuid)` dijalankan setelah jendela Undo habis (bila profil belum dimuat di proses itu) atau saat cold start berikutnya (lihat `PLAN-BACKEND.md` §4.1); hapus grup hanya menghapus baris grup (akun & sesi tetap) sambil mengembalikan anggota ke Beranda, dengan tawaran Urungkan.
- **Pin, tandai, pindah grup:** operasi metadata lokal (Room) — tidak menyentuh sesi WebView.
- **Design System:** token warna, tipografi (Figtree + Inter), radius, komponen, dan status mengikuti halaman `03 · Design System` di file desain; palet gelap ada di `design/skin.mjs` (lengkap dengan token permukaan, garis, chip, status, dan kartu pembaruan).

---

## 12. Rencana Backend & Pengujian Mendalam (`PLAN-BACKEND.md`)

Dokumen **`PLAN-BACKEND.md`** (v1.0, 29 Desember 2026) melengkapi `PLAN.md` untuk seluruh lapisan non-UI ("backend" di dalam APK + tooling rilis) dan pengujian setiap fungsi serta tombol.

**Struktur dokumen (10 bagian):**

| Bagian | Isi |
|---|---|
| §0 | Ruang lingkup, asumsi kerja, prinsip arsitektur (offline-first, tanpa server aplikasi) |
| §1 | Arsitektur lapisan, struktur paket, kontrak error (`AppResult`/`AppError`), konkurensi & `ActionGate` |
| §2 | Skema Room v1 (akun, grup, anggota, izin tertunda, antrean hapus profil), aturan urutan Beranda identik prototipe, model turunan, DataStore, berkas |
| §3 | Kontrak use case & repository: akun/login, aksi massal/grup/Undo, pengaturan/cache/info/bahasa, aktivitas Muse, updater, kunci aplikasi (P1) |
| §4 | Engine sesi WebView Multi-Profile: `ProfileEngine`, `setProfile`, purge queue + startup gate, konfigurasi & keamanan WebView, `NavigationPolicy`, popup/izin/file/unduhan, detektor status login, ekstraksi aktivitas |
| §5 | Updater online: amplop manifest Ed25519, state machine, penjadwalan/"Nanti"/wajib, `tools/publish` (keygen/sign/verify) |
| §6 | Kontrak alur: tiket login & target penempatan, draft Buat Grup, state per layar, toast/Undo, layar Izin & Chat, pemetaan state updater ke kartu Pengaturan |
| §7 | Strategi pengujian mendalam: piramida L0–L3, test double & fixture, **317 ID uji** per modul, tes tombol Compose, kasus tepi lintas-modul, CI & target cakupan, **checklist manual M1–M24** |
| §8 | **Matriks 162 baris kontrol → fungsi backend → tes** (`T-UI-*`), mencakup semua tombol/switch/sheet/dialog di prototipe v1.2 + kontrol yang belum aktif di prototipe |
| §9 | Tahap implementasi B0 (technical spike) → B7 (rilis & verifikasi perangkat uji), beserta deliverable, tes wajib, dan exit criteria |
| §10 | Keputusan teknis yang direkomendasikan, risiko & mitigasi, 9 pertanyaan konfirmasi (sudah dijawab 29 Des 2026), Definition of Done backend, referensi |

**Keputusan yang menyempurnakan `PLAN.md`** (untuk detail teknis, `PLAN-BACKEND.md` menjadi acuan; bila berbeda dari teks di atas, yang berlaku adalah `PLAN-BACKEND.md`):
1. **Hapus akun tidak langsung memanggil `ProfileStore.deleteProfile`** — akun dihapus dari Room bersama baris `pending_purges`; `deleteProfile` dijalankan setelah jendela Undo habis (bila profil belum diinstansiasi di proses itu) atau oleh startup gate saat cold start berikutnya. Alasannya: `deleteProfile` melempar `IllegalStateException` untuk profil yang sudah pernah dimuat di proses berjalan, dan Undo 5 dtk tidak boleh menyentuh sesi. Menggantikan kalimat di §11.4 tentang hapus akun.
2. **Manifest update memakai amplop** `{schema, payload(base64), signature(base64)}` dengan Ed25519 atas byte payload apa adanya (tanpa kanonikalisasi JSON), batas 24 KB/16 KB, payload strict. Menggantikan contoh di §5.2.
3. **Profil WebView** dibuat lewat `WebViewCompat.setProfile` (AndroidX WebKit ≥ 1.9.0, fitur `MULTI_PROFILE`); bila perangkat tidak mendukung, tampil layar panduan pembaruan Android System WebView. Verifikasi Ed25519 di aplikasi direkomendasikan memakai BouncyCastle/RFC 8032 karena `Signature("Ed25519")` platform baru ada di API 33+; JDK 21 hanya untuk tooling.
4. **Undo** memakai satu slot global 5 dtk; offer baru/finalisasi menjalankan perintah lama. **Hapus Cache** tidak pernah menyentuh `cacheDir/updates/`, cookie, atau storage WebView. **Kunci aplikasi** berstatus P1 (dapat ditunda tanpa memengaruhi modul lain).
5. **Login**: pembuatan akun membuat baris `PENDING_LOGIN` + tiket di memori; profil WebView dibuat saat layar Login dibuka; Back di layar Login membatalkan login (baris + tiket dihapus, profil masuk antrean purge); login sukses menetapkan `ACTIVE` + penempatan grup dalam satu transaksi dengan tawaran Urungkan.

**Jumlah & status pengujian:** 317 ID uji backend/engine (L0 unit JVM, L1 Robolectric/Compose, L2 instrumented WebView nyata) + 162 ID uji tombol (satu ID utama per baris matriks §8) + 24 checklist manual perangkat uji (emulator API 35). Seluruh ID sudah diaudit: tidak ada rujukan menggantung dan tidak ada ID utama ganda.

**Status (29 Des 2026):** belum ada kode aplikasi. Pertanyaan `PLAN-BACKEND.md` §10.3 sudah dikonfirmasi: perangkat uji **emulator** API 35 di PC ini (dipasang di awal B0), hosting **GitHub Releases**, serta persetujuan default (Kunci Aplikasi P1, minSdk 26, Back di Login = batal, lokalisasi semua layar, layar tambahan dibuat di B5, unduhan ber-kredensial via browser eksternal). Titik mulai: **B0 — pemasangan emulator + technical spike** (memastikan login `muse.ai` berjalan di WebView Multi-Profile, verifikasi Ed25519 di minSdk, dan selector DOM Muse) setelah Anda memberikan perintah **"buat code"**.
