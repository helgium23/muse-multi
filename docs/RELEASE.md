# Panduan Rilis & Pembaruan Muse Multi

Dokumen ini menjelaskan cara menandatangani APK rilis, membuat kunci pembaruan, mempublikasikan
`update.json`, dan menangani rollback. Semua kunci sensitif **tidak boleh** masuk repositori
(`.gitignore` sudah mengecualikan `*.jks`, `*.keystore`, `*.p12`, `private.key`, `kunci/`, `app/release/`,
`docs/local/`).

## 1. Dua pasang kunci yang berbeda

| Kunci | Fungsi | Disimpan di mana |
|---|---|---|
| **Keystore rilis Android** (`.jks`) | Menandatangani APK rilis (`apksigner`/Gradle signing config) | Di luar repo / offline backup pemilik |
| **Kunci update Ed25519** (`private.key`) | Menandatangani manifest `update.json` yang diverifikasi aplikasi | Di luar repo / offline; hanya kunci publik masuk `BuildConfig` |

Kunci update **bukan** kunci penandatangan APK. Kunci publik update ditanam di APK saat build
(`BuildConfig.UPDATE_PUBLIC_KEY`), sehingga APK yang sudah terpasang hanya mempercayai manifest yang
ditandatangani kunci privat yang cocok.

## 2. Konfigurasi build saat ini

`app/build.gradle.kts`:

```kotlin
buildConfigField("String", "UPDATE_MANIFEST_URL", "\"\"")
buildConfigField("String", "UPDATE_PUBLIC_KEY", "\"\"")
buildConfigField("String", "UPDATE_ALLOWED_HOSTS", "\"\"")
buildConfigField("boolean", "TEST_HOSTS_ENABLED", "false") // debug: true
```

- `UPDATE_MANIFEST_URL` — URL HTTPS manifest, mis. `https://raw.githubusercontent.com/<owner>/<repo>/main/update.json`
  atau `https://github.com/<owner>/<repo>/releases/latest/download/update.json`.
- `UPDATE_PUBLIC_KEY` — kunci publik SPKI base64 hasil `publish keygen`.
- `UPDATE_ALLOWED_HOSTS` — daftar host dipisah koma; kosong → default `GitHubHosts.DEFAULT`:
  `github.com`, `objects.githubusercontent.com`, `release-assets.githubusercontent.com`,
  `raw.githubusercontent.com`. Host dan subdomainnya diizinkan, hanya HTTPS port 443, tanpa userinfo.
  Jika manifest/APK di-host di domain lain, tambahkan host-nya di sini.
- `TEST_HOSTS_ENABLED` — hanya `true` di build debug; mengizinkan `http`/`https` ke `localhost`,
  `127.0.0.1`, `10.0.2.2` untuk staging MockWebServer. **Jangan** aktifkan di release.

Selama `UPDATE_MANIFEST_URL` atau `UPDATE_PUBLIC_KEY` masih kosong, cek update manual akan gagal dengan
pesan ramah (`URL_NOT_ALLOWED`) dan tidak mengunduh apa pun. Isi nilainya saat rilis (bisa langsung di
`app/build.gradle.kts` atau lewat `-P`/env di pipeline rilis Anda).

`app/build.gradle.kts` saat ini **belum** memiliki `signingConfigs`; `:app:assembleRelease` menghasilkan
`app/build/outputs/apk/release/app-release-unsigned.apk` (R8 + resource shrinking aktif, ±4,8 MB;
aturan keep ada di `app/proguard-rules.pro` untuk kotlinx.serialization dan BouncyCastle).

## 3. Keystore rilis APK

Buat sekali (simpan + backup offline; kehilangan keystore berarti tidak bisa memperbarui APK yang sudah
terpasang):

```powershell
keytool -genkeypair -v -keystore "D:\secrets\muse-multi-release.jks" -alias musemulti `
  -keyalg RSA -keysize 4096 -validity 10000 -storetype PKCS12
```

Opsi A — daftarkan signing config di `app/build.gradle.kts` (nilai dari file properti lokal yang tidak
di-commit, mis. `keystore.properties` di root yang juga ditambahkan ke `.gitignore`):

```kotlin
import java.util.Properties
val keystoreProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

android {
    signingConfigs {
        create("release") {
            if (keystoreProps.isNotEmpty()) {
                storeFile = file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }
    buildTypes {
        release {
            signingConfig = signingConfigs.getByName("release")
            // ... isMinifyEnabled, proguardFiles, dll.
        }
    }
}
```

Opsi B — tanda tangani APK unsigned secara manual:

```powershell
& "$env:ANDROID_HOME\build-tools\36.0.0\apksigner.bat" sign `
  --ks "D:\secrets\muse-multi-release.jks" --ks-key-alias musemulti `
  --out "dist\app-release.apk" "app\build\outputs\apk\release\app-release-unsigned.apk"
& "$env:ANDROID_HOME\build-tools\36.0.0\apksigner.bat" verify --print-certs "dist\app-release.apk"
```

(`ANDROID_HOME` di mesin ini: `C:\Users\helgi\AppData\Local\Android\Sdk`; sesuaikan versi build-tools
yang terpasang.)

## 4. Kunci & CLI pembaruan (`:tools:publish`)

Build distribusi CLI (butuh JDK 21 di `JAVA_HOME`):

```powershell
.\gradlew.bat :tools:publish:installDist
$bin = "tools\publish\build\install\publish\bin\publish.bat"
```

Perintah:

```
keygen --out private.key --pub public.key
sign   --apk app-release.apk --version-code N --version-name X --apk-url URL
       --min-supported M [--mandatory] [--changelog TEXT]... [--published-at ISO8601]
       --key private.key --out update.json
verify --manifest update.json --apk app-release.apk --pub public.key
```

- `keygen` — membuat pasangan Ed25519 (PKCS#8 base64 untuk privat, SPKI base64 untuk publik). Menolak
  menimpa berkas yang sudah ada; mencetak kunci publik (tidak pernah kunci privat). Simpan `private.key`
  di luar repo/offline. Masukkan kunci publik ke `BuildConfig.UPDATE_PUBLIC_KEY`.
- `sign` — menghitung SHA-256 + ukuran APK, membangun payload JSON, menandatangani Ed25519 (deterministik),
  memverifikasi ulang envelope sebelum menulis `update.json` (tidak ada output parsial bila gagal).
  Validasi: `versionCode > 0`, `versionName` 1–24 code point tanpa spasi tepi, `apkUrl` HTTPS tanpa
  userinfo/port non-443, `minSupportedVersionCode` 1..`versionCode`, changelog maks. 20 item × 200
  karakter, `publishedAt` ISO-8601 (default `Instant.now()` UTC detik).
- `verify` — memverifikasi envelope, payload, hash & ukuran APK terhadap kunci publik; exit 0 + pesan
  `OK: manifest matches APK (...)` bila cocok, exit 1 bila gagal, exit 2 untuk perintah tak dikenal.

Contoh alur rilis (mis. versi 1.1.0 / versionCode 2):

```powershell
# 1) Naikkan versionCode/versionName di app/build.gradle.kts: versionCode = 2, versionName = "1.1.0"
# 2) Build APK ber-signing (Opsi A atau B di atas)
# 3) Tanda tangani manifest
& $bin sign --apk "dist\app-release.apk" --version-code 2 --version-name 1.1.0 `
  --apk-url "https://github.com/<owner>/<repo>/releases/download/v1.1.0/app-release.apk" `
  --min-supported 1 --changelog "Perbaikan login popup Meta" --changelog "Stabilisasi unduhan" `
  --key "D:\secrets\muse-update-private.key" --out "dist\update.json"
# 4) Verifikasi ulang secara lokal
& $bin verify --manifest "dist\update.json" --apk "dist\app-release.apk" --pub "D:\secrets\muse-update-public.key"
```

Penting: `--version-code` dan `--version-name` di manifest harus sama dengan `versionCode`/`versionName`
yang di-build ke APK; alat tidak membaca keduanya dari APK. `--apk-url` harus menunjuk ke APK yang
diunggah (hash & ukuran diperiksa dari berkas `--apk`).

## 5. Hosting di GitHub Releases

1. Repositori publik `<owner>/<repo>` (atau aset rilis publik).
2. Buat rilis/tag `v1.1.0`, unggah `app-release.apk` dan `update.json` sebagai aset rilis.
   `apkUrl` di manifest: `https://github.com/<owner>/<repo>/releases/download/v1.1.0/app-release.apk`
   (GitHub akan redirect ke `objects.githubusercontent.com` / `release-assets.githubusercontent.com` —
   keduanya ada di allowlist default; fetcher mengikuti maks. 3 redirect HTTPS, host redirect juga harus
   lolos allowlist).
3. `UPDATE_MANIFEST_URL` dapat memakai `https://github.com/<owner>/<repo>/releases/latest/download/update.json`
   atau `raw.githubusercontent.com` (jika `update.json` juga di-commit ke branch utama).
4. Jika memakai domain sendiri, tambahkan host-nya ke `UPDATE_ALLOWED_HOSTS` **sebelum** build APK
   (kunci publik & URL manifest tertanam di APK; mengubahnya butuh rilis APK baru).

## 6. Perilaku updater di aplikasi

- **Cek otomatis** maksimal 1×/24 jam saat aplikasi mulai (jika `autoCheckUpdate` aktif, jaringan online,
  dan `lastUpdateCheckAt` sudah lewat 24 jam). Cek manual selalu boleh.
- **Kebijakan versi** (`VersionPolicy`): `versionCode <= current` → `UpToDate`; lebih tinggi →
  `Available`, dengan `effectiveMandatory = mandatory || minSupportedVersionCode > currentVersionCode`.
  Manifest wajib tidak bisa di-dismiss (`CannotDismissMandatory`); kartu update wajib tampil sebagai
  sheet yang tidak dapat ditutup.
- **Verifikasi**: envelope hanya `schema/payload/signature` (maks. 24 KB); payload maks. 16 KB; sha256
  64 hex; `apkUrl` HTTPS host allowlist; ukuran APK > 0. Setelah unduh ke `cacheDir/updates/muse-multi-<vc>.apk.part`,
  SHA-256 & ukuran diverifikasi, lalu di-rename ke `.apk`. Cache pembersihan rutin tidak menyentuh
  `cacheDir/updates/`.
- **Instalasi**: `FileProvider` authority `id.musemulti.app.fileprovider` (`cache-path updates/`),
  intent `ACTION_VIEW` MIME `application/vnd.android.package-archive` dengan izin baca URI. Jika izin
  "pasang aplikasi tak dikenal" belum ada, status menjadi `AwaitingInstallPermission` dan aplikasi
  membuka `ACTION_MANAGE_UNKNOWN_APP_SOURCES` untuk paket ini; setelah diizinkan pengguna menekan
  pasang lagi. Beberapa OEM (Xiaomi/Oppo/Vivo/Samsung) dapat memblokir atau meminta izin tambahan —
  pandu pengguna lewat pengaturan keamanan perangkat.
- **UpToDate manual** menampilkan status selama 2 detik lalu kembali `Idle`. Dismiss versi tersimpan di
  preferensi (`dismissedUpdateVersionCode`) dan hanya menyembunyikan tawaran pada cek otomatis.
- **Status tidak persisten antar proses** kecuali `lastUpdateCheckAt`, `dismissedUpdateVersionCode`,
  `autoCheckUpdate`. Jika proses mati saat mengunduh, unduhan dimulai ulang dari awal.

## 7. Rollback & keadaan darurat

- **Tarik manifest** — hapus/ubah `update.json` di hosting (atau ganti ke versi lebih baru yang sudah
  diperbaiki) sehingga cek berikutnya tidak menawarkan versi bermasalah. Pengguna yang sudah terpasang
  tetap berjalan; updater tidak menurunkan versi (`versionCode <= current` → `UpToDate`).
- **Rilis perbaikan** — selalu naikkan `versionCode`; untuk memaksa semua pengguna memperbarui, naikkan
  `--min-supported` melebihi versi lama (atau pakai `--mandatory`).
- **Kunci hilang/kompromi** — penerbitan manifest dengan kunci baru tidak akan diterima APK lama
  (kunci publik tertanam). Rilis APK baru dengan `UPDATE_PUBLIC_KEY` baru lewat jalur distribusi biasa
  (sideload/Play); setelah itu update online kembali normal.
- **APK gagal dipasang** — hapus `cacheDir/updates/` (atau Bersihkan Cache tidak menghapusnya; pengguna
  dapat menekan ulang unduh setelah masalah izin/OEM diselesaikan), lalu coba lagi.

## 8. Staging / pengujian update lokal

- `MockWebServer` dipakai di tes `NetworkingTest` / `UpdateManagerTest`.
- Untuk uji manual di emulator: jalankan server HTTPS/HTTP lokal di PC, arahkan `UPDATE_MANIFEST_URL`
  ke `http://10.0.2.2:<port>/update.json`, isi `UPDATE_PUBLIC_KEY` dengan kunci uji, dan pastikan build
  **debug** (`TEST_HOSTS_ENABLED=true`). Build release menolak host tes.
- `UpdateManager` dapat diuji tanpa jaringan nyata lewat `AppContainer.createUpdateManager(...)` dengan
  `manifestFetcher`/`apkDownloader`/`installer` palsu.

## 9. Checklist rilis

- [ ] `UPDATE_MANIFEST_URL`, `UPDATE_PUBLIC_KEY`, `UPDATE_ALLOWED_HOSTS` terisi benar di build release.
- [ ] `TEST_HOSTS_ENABLED=false` di release (default).
- [ ] `versionCode`/`versionName` di `app/build.gradle.kts` sama dengan argumen `sign`.
- [ ] `:app:testDebugUnitTest :tools:publish:test` hijau.
- [ ] `:app:assembleRelease` + APK ditandatangani keystore rilis (verifikasi `apksigner verify`).
- [ ] `publish sign` → `publish verify` OK (kunci publik yang sama dengan `UPDATE_PUBLIC_KEY`).
- [ ] Unggah APK + `update.json` ke GitHub Releases; cek URL `apkUrl` dapat diakses tanpa login.
- [ ] Uji update dari versi lama di emulator/HP (termasuk izin pasang aplikasi tak dikenal) dan uji
      rollback manifest.
- [ ] Backup keystore & `private.key` di lokasi aman terpisah.
