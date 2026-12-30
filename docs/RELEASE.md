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

Repo publik: **https://github.com/helgium23/muse-multi** (branch `main`). `app/build.gradle.kts` sudah
terisi:

```kotlin
buildConfigField("String", "UPDATE_MANIFEST_URL",
    "\"https://github.com/helgium23/muse-multi/releases/latest/download/update.json\"")
buildConfigField("String", "UPDATE_PUBLIC_KEY", "\"MCowBQYDK2VwAyEAofmxYhFX7t741/22yQEJ0TVMNUT7VCro1vgwcN0lK8o=\"")
buildConfigField("String", "UPDATE_ALLOWED_HOSTS", "\"\"")
buildConfigField("boolean", "TEST_HOSTS_ENABLED", "false") // debug: true
```

- `UPDATE_MANIFEST_URL` — URL HTTPS manifest (mengikuti rilis Latest di GitHub Releases).
- `UPDATE_PUBLIC_KEY` — kunci publik SPKI base64 hasil `publish keygen`; kunci privatnya di
  `kunci/muse-update-private.key`.
- `UPDATE_ALLOWED_HOSTS` — daftar host dipisah koma; kosong → default `GitHubHosts.DEFAULT`:
  `github.com`, `objects.githubusercontent.com`, `release-assets.githubusercontent.com`,
  `raw.githubusercontent.com`. Host dan subdomainnya diizinkan, hanya HTTPS port 443, tanpa userinfo.
  Jika manifest/APK di-host di domain lain, tambahkan host-nya di sini.
- `TEST_HOSTS_ENABLED` — hanya `true` di build debug; mengizinkan `http`/`https` ke `localhost`,
  `127.0.0.1`, `10.0.2.2` untuk staging MockWebServer. **Jangan** aktifkan di release.

Jika `UPDATE_MANIFEST_URL`/`UPDATE_PUBLIC_KEY` kosong (mis. clone baru tanpa konfigurasi), cek update
manual gagal dengan pesan ramah (`URL_NOT_ALLOWED`) dan tidak mengunduh apa pun.

Signing: `app/build.gradle.kts` membaca `kunci/keystore.properties` dan mengaktifkan
`signingConfigs.release` bila berkas itu ada. Di mesin ini folder `kunci/` lengkap, sehingga
`:app:assembleRelease` menghasilkan `app/build/outputs/apk/release/app-release.apk` yang **sudah
ditandatangani** (±4,9 MB, R8 + resource shrinking aktif; aturan keep di `app/proguard-rules.pro` untuk
kotlinx.serialization dan BouncyCastle). Tanpa folder `kunci/`, build release tetap jalan tetapi
menghasilkan `app-release-unsigned.apk`.

Isi folder `kunci/` (tidak di-commit, lihat `kunci/README-KUNCI.md`):

| Berkas | Isi |
|---|---|
| `muse-multi-release.jks` | Keystore APK RSA 4096 PKCS12, alias `musemulti`; sertifikat SHA-256 `99b83dbf13e484b7513f96f2b7f3567ba3e0f8efaa01ff4c91215d74dd1a692f` |
| `keystore.properties` | `storeFile`, `storePassword`, `keyAlias`, `keyPassword` (plain text lokal) |
| `muse-update-private.key` / `muse-update-public.key` | Kunci update Ed25519 (privat/publik) |

## 3. Keystore rilis APK

Keystore rilis sudah dibuat di `kunci/muse-multi-release.jks` (RSA 4096, PKCS12, alias `musemulti`,
berlaku 10.000 hari, DN `CN=Muse Multi, OU=Muse Multi, O=helgium23, L=Jakarta, ST=DKI Jakarta, C=ID`).
**Backup folder `kunci/` ke media offline** — kehilangan keystore berarti tidak bisa merilis APK baru
yang bisa menimpa aplikasi yang sudah terpasang.

Membuat ulang dari nol (hanya bila memulai repo baru; jangan lakukan pada repo yang APK-nya sudah
beredar):

```powershell
keytool -genkeypair -v -keystore "kunci\muse-multi-release.jks" -alias musemulti `
  -keyalg RSA -keysize 4096 -validity 10000 -storetype PKCS12 `
  -dname "CN=Muse Multi, OU=Muse Multi, O=helgium23, L=Jakarta, ST=DKI Jakarta, C=ID"
# samakan store password & key password, lalu tulis ke kunci\keystore.properties:
#   storeFile=kunci/muse-multi-release.jks
#   storePassword=<password>
#   keyAlias=musemulti
#   keyPassword=<password>
```

Memeriksa APK hasil build (opsional):

```powershell
& "C:\Users\helgi\AppData\Local\Android\Sdk\build-tools\36.0.0\apksigner.bat" verify --verbose --print-certs `
  "app\build\outputs\apk\release\app-release.apk"
```

(`ANDROID_HOME` di mesin ini: `C:\Users\helgi\AppData\Local\Android\Sdk`; sesuaikan versi build-tools
yang terpasang — saat ini `34.0.0` dan `36.0.0`.)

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

Repo publik: **https://github.com/helgium23/muse-multi**. Aplikasi terpasang mengambil manifest dari
`https://github.com/helgium23/muse-multi/releases/latest/download/update.json`; APK diunduh dari
`https://github.com/helgium23/muse-multi/releases/download/v<versi>/app-release.apk`.

Status 30 Des 2026: rilis **v1.0.0** (baseline, versionCode 1), **v1.0.1** (versionCode 2),
**v1.0.2** (versionCode 3, selector & skrip disesuaikan dengan DOM `muse.ai` nyata / v2),
**v1.0.3** (versionCode 4, saldo token realtime via `fetchSubscriptionAction`), **v1.0.4**
(versionCode 5, perbaikan audit UI/tombol/fungsi), **v1.0.5** (versionCode 6, notifikasi pesan
realtime read-only, sesi Muse layar penuh, menu akun long-press Beranda), dan **v1.0.6** (versionCode 7,
top bar ringkas + safe area layar sesi Muse, pratinjau pesan terakhir Beranda selalu realtime), dan
**v1.0.7** (versionCode 8, perapian baris Beranda: waktu rata kanan, garis pembatas, chip token ringkas
M/B di kanan nama akun) sudah terbit lewat `scripts/release.ps1`. Update online v1.0.0 → v1.0.1 sudah diverifikasi end-to-end di
emulator `muse_api35` (cek otomatis, unduh, verifikasi SHA-256, izin pemasangan, pasang) — detail di
`docs/TESTING.md`. Untuk v1.0.2, v1.0.3, v1.0.4, v1.0.5, v1.0.6, dan v1.0.7, aset rilis dan `update.json` di
URL `latest` sudah dicek cocok dengan arsip lokal (`dist/v1.0.2/`, `dist/v1.0.3/`, `dist/v1.0.4/`,
`dist/v1.0.5/`, `dist/v1.0.6/`, `dist/v1.0.7/`; verifikasi unduhan ulang URL `latest` juga dilakukan untuk v1.0.5,
v1.0.6, dan v1.0.7):

| Rilis | versionCode | APK SHA-256 | `update.json` SHA-256 | Ukuran APK |
|---|---:|---|---|---:|
| v1.0.3 | 4 | `4EE6C16E3C3315E1CB3D516456ADD92349F53BC230E6A494CE8454C7297F406D` | `B2FE62A9A919AD73A26790D26778CF73F024D720EB07D0921A7E582FEC645B0E` | 4.877.667 B |
| v1.0.4 | 5 | `817616DFD0E473854A955DEFDE940C25301B2FA27DD4B89BFE285AEA77FA67CA` | `6AD70ACAE2406219C2B2B436BDF4D7EBDF8B1856454A3D51C8DD52670E18E686` | 4.877.659 B |
| v1.0.5 | 6 | `175D35C985EE2DAD87F5AC61B1B3A11CEF7056E894C900005B28D9D4B88FAD49` | `AEECCD3CEACE300D57F90F3F73FF10A49672D9222F127437638A129042989C1E` | 4.941.531 B |
| v1.0.6 | 7 | `FF27A72C78793EED6F7CBFA0314F3C18DDFAB6FF81FB3A87EBCD697B3F573F89` | `50E35AFF822725DAE85FBC1D57D7E7B6E2D560E2470BB30EC62E3121E129E1B9` | 4.941.599 B |
| v1.0.7 | 8 | `AAF14216925648EA319350ADF43ACB1397174031D894F387F94DAD8C1B43746E` | `1113181A0C539CD40ACBC1D4049EF91A06540ABDC4253B51E80B15F6B17CF4D5` | 4.957.983 B |

Pemasangan update daring v1.0.1 → v1.0.2/v1.0.3/v1.0.4/v1.0.5/v1.0.6/v1.0.7 belum diulang di emulator karena
emulator dipertahankan memakai build debug berisi sesi Muse nyata untuk verifikasi DOM. Perbaikan audit
pada v1.0.4 mencakup state updater & lembar wajib, validasi per-field, retry login, undo `isNew`, guard
sibuk, serta aksesibilitas/inset (lihat `docs/TESTING.md`). v1.0.5 membawa notifikasi pesan realtime
read-only (FGS `specialUse`, gateway Noise, kanal `muse_monitor`/`muse_messages`, izin Android 13+,
pref default off), migrasi Room v1→v2 `nameLocked`, layar sesi WebView layar penuh, dan menu long-press
Beranda; detail verifikasinya di `docs/TESTING.md`. v1.0.6 memperbaiki dua temuan v1.0.5: top bar native
ringkas (kembali + nama akun) + `WindowInsets.safeDrawing` di layar sesi, dan pratinjau pesan terakhir
Beranda yang selalu realtime dari gateway read-only (foreground monitor + JobScheduler 15 menit saat
notifikasi OFF), Room v3 `previewFromGateway`, serta penghapusan scraping `.sr-only`; detailnya di
`docs/TESTING.md`. v1.0.7 merapikan baris Beranda: waktu relatif rata kanan konsisten, garis pembatas
1 dp antarbaris, chip total token di kanan nama akun dengan satuan `M`/`B` (`TokenFormatter.formatCompact`
— `3,99B`, `482,43M`, di bawah 1 juta tetap `1.275`), badge unread di ujung kanan baris pratinjau.

### 5.1 Rilis cepat dengan `scripts/release.ps1`

Satu perintah untuk seluruh pipeline rilis (butuh: working tree bersih, `gh` CLI sudah login dengan
akses push — saat ini akun `helgium23`, JDK 21, folder `kunci/` lengkap):

```powershell
.\scripts\release.ps1 -VersionName 1.1.0 -Changelog "Fitur baru A", "Perbaikan B" `
  -Notes "Ringkasan rilis untuk halaman GitHub Release" -MinSupported 1
```

Yang dilakukan skrip:

1. Menghitung `versionCode` baru (`current + 1`, atau `-VersionCode N`), memperbarui
   `versionCode`/`versionName` di `app/build.gradle.kts` (UTF-8 tanpa BOM). Menolak tag/release yang
   sudah ada di origin.
2. Menjalankan `:app:testDebugUnitTest :tools:publish:test` (lewati dengan `-SkipTests`).
3. Build `:app:assembleRelease :tools:publish:installDist`, memverifikasi tanda tangan APK dengan
   `apksigner` (skrip mencari `build-tools` terbaru dari `ANDROID_HOME` / `local.properties`).
4. Menandatangani `update.json` dengan `kunci/muse-update-private.key`
   (`apkUrl = https://github.com/<owner>/<repo>/releases/download/v<versi>/app-release.apk`), lalu
   memverifikasinya dengan `kunci/muse-update-public.key` + APK hasil build.
5. Menyimpan arsip lokal di `dist/v<versi>/` (`app-release.apk`, `update.json`, `RELEASE_NOTES.md`) dan
   salinan kerja di `dist/app-release.apk` + `dist/update.json`.
6. Commit `app/build.gradle.kts` (`Release v<versi> (versionCode N)`), push ke branch aktif, lalu
   `gh release create v<versi> app-release.apk update.json --latest --target <branch>` dengan judul
   `Muse Multi v<versi>` dan catatan rilis dari `-Notes` + daftar `-Changelog`.
7. Jika langkah sebelum commit gagal, perubahan `app/build.gradle.kts` di-rollback otomatis.

Opsi lain: `-Mandatory` (update wajib), `-MinSupported N` (versi minimum yang didukung; pengguna di
bawah N wajib update), `-VersionCode N`, `-DryRun` (tampilkan rencana tanpa mengubah berkas), `-SkipTests`.

Catatan Windows PowerShell 5.1: `Invoke-Native` menjalankan tool native dengan
`$ErrorActionPreference = "Continue"` dan menentukan sukses dari exit code saja, sehingga peringatan
stderr yang tidak berbahaya (mis. peringatan CRLF dari `git add` atau progres `gh`) tidak menghentikan
rilis. Saat rilis gagal sebelum commit, `app/build.gradle.kts` di-unstage dan dipulihkan dari `HEAD`.

Catatan: skrip memakai `gh repo view` untuk mengetahui `owner/repo`, jadi jalankan dari clone ini dan
pastikan `gh auth status` menunjukkan akun yang punya akses push. Setelah rilis, URL manifest di atas
langsung mengarah ke `update.json` rilis baru (Latest).

### 5.2 Langkah manual (tanpa skrip)

1. Repositori publik `helgium23/muse-multi` (atau aset rilis publik).
2. Naikkan `versionCode`/`versionName` di `app/build.gradle.kts`, build APK release bertanda tangan,
   lalu buat rilis/tag `v<versi>` dan unggah `app-release.apk` + `update.json` sebagai aset rilis.
   `apkUrl` di manifest: `https://github.com/helgium23/muse-multi/releases/download/v<versi>/app-release.apk`
   (GitHub akan redirect ke `objects.githubusercontent.com` / `release-assets.githubusercontent.com` —
   keduanya ada di allowlist default; fetcher mengikuti maks. 3 redirect HTTPS, host redirect juga harus
   lolos allowlist).
3. `UPDATE_MANIFEST_URL` memakai `https://github.com/helgium23/muse-multi/releases/latest/download/update.json`
   (alternatif: `raw.githubusercontent.com` bila `update.json` juga di-commit ke branch utama).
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

Checklist ini sudah dilakukan otomatis oleh `.\scripts\release.ps1` (kecuali uji perangkat & backup):

- [ ] `UPDATE_MANIFEST_URL`, `UPDATE_PUBLIC_KEY`, `UPDATE_ALLOWED_HOSTS` terisi benar di build release.
- [ ] `TEST_HOSTS_ENABLED=false` di release (default).
- [ ] `versionCode`/`versionName` di `app/build.gradle.kts` sama dengan argumen `sign`.
- [ ] `:app:testDebugUnitTest :tools:publish:test` hijau.
- [ ] `:app:assembleRelease` + APK ditandatangani keystore rilis (verifikasi `apksigner verify`).
- [ ] `publish sign` → `publish verify` OK (kunci publik yang sama dengan `UPDATE_PUBLIC_KEY`).
- [ ] Unggah APK + `update.json` ke GitHub Releases; cek URL `apkUrl` dapat diakses tanpa login.
- [ ] Uji update dari versi lama di emulator/HP (termasuk izin pasang aplikasi tak dikenal) dan uji
      rollback manifest.
- [ ] Backup folder `kunci/` (keystore APK + `keystore.properties` + kunci update) di lokasi aman
      terpisah.
