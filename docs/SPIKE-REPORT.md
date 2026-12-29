# Laporan Spike B0 — Muse Multi

Tanggal verifikasi: **29 Desember 2026**. Lingkup: memastikan platform, WebView, dan keputusan teknis
sebelum implementasi (`PLAN-BACKEND.md` milestone B0), lalu memverifikasi asumsi DOM terhadap halaman
`muse.ai` nyata dengan akun Muse (Meta) yang login manual di emulator. Dokumen ini mencatat apa yang
**sudah terbukti**, apa yang **belum**, dan temuan pentingnya.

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
- Perilaku halaman `muse.ai` nyata sudah diverifikasi pada 29 Des 2026 untuk shell aplikasi **"hatch"**
  (deteksi login, ekstraksi aktivitas, markup kartu persetujuan, komposer chat); selector dan skrip
  dinaikkan ke **v2** (`MuseSelectors.VERSION = 2`). Yang masih perlu diuji dengan kejadian nyata:
  kartu persetujuan yang benar-benar tertunda, pengiriman pesan chat sungguhan, popup login Meta/SSO,
  serta izin situs/file chooser/unduhan nyata (lihat §4).

**Tidak dilanjutkan:** GeckoView (ukuran APK besar, ekosistem profil/login tidak sesuai kebutuhan,
tidak diperlukan karena WebView target mendukung isolasi profil).

## 3. Tabel keputusan teknis

| Keputusan | Pilihan final | Alasan / implementasi |
|---|---|---|
| Mesin WebView | **Android System WebView** + `androidx.webkit:webkit:1.13.0` | `ProfileStore`/`WebViewCompat.setProfile` (isolasi per akun), `MULTI_PROFILE`, `DELETE_BROWSING_DATA`; `minSdk 26` memungkinkan `androidx.webkit` modern |
| Versi selector | **v2** (`MuseSelectors.VERSION = 2`, `selectorVersion` dikirim di sinyal/skrip) | Terverifikasi live 29 Des 2026 (lihat §4). `LOGIN_FORM`: `[data-testid="native-auth-access-pane"]`, `input[placeholder*="Mobile number or email" i]`, `input[autocomplete="username webauthn"]`, plus fallback legacy `[data-testid="login-form"]`, `form[action*="login" i]`, `input[type="password"]`. `LOGGED_IN_MARKER`: `[data-testid="hatch-dock-rail"]`, `[data-testid="hatch-chat-switcher-trigger"]`, `[data-testid="hatch-dock-more"]`, `[data-hatch-composer-root="true"]`, `nav[aria-label="Main navigation"]`, plus fallback legacy `account-menu`, `user-avatar`, `[data-muse-logged-in="true"]`, `nav [aria-label*="account" i]`, `a[href*="/account"]`. Naikkan versi bila DOM berubah |
| Mode composer chat | **`INJECT`** (`ChatMode.INJECT`) | Skrip mengisi `[data-hatch-composer-root="true"] textarea` / `textarea[aria-label="Message"]` lewat native value setter + event `input`/`change`, lalu mengklik `[data-hatch-composer-action="send"] button` / `button[aria-label="Send"]` (fallback Enter). `OPEN_SESSION` hanya enum cadangan, `ChatController` menolak dengan `UNSUPPORTED` bila mode bukan `INJECT` |
| Mode izin | **`CLICK`** (skrip halaman) | Dua kontrak: (1) fixture lama `[data-permission-id="<id>"]` + `[data-muse-action="allow"\|"deny"]`; (2) kartu live `[data-testid="hatch-inline-approval-card"]` — tombol dicocokkan lewat label `^(allow\|always allow)\b` / `^deny\b`, mengutamakan `data-hatch-approval-primary-action="true"`, melewati tombol berakhiran "options" serta "Review details". Mengembalikan `OK/NOT_FOUND/ERROR/INVALID`; id tetap divalidasi regex `^[A-Za-z0-9._:-]{1,64}$` (kartu live tidak punya id, jadi `ActivityPayloadParser` memakai hash `perm-<8 byte SHA-256>`) |
| UA | **UA Chrome mobile** diturunkan dari UA default WebView | `chromeMobileUserAgent()` menghapus `; wv` dan `Version/x.y` dari UA WebView sehingga mirip Chrome Android; menghindari deteksi "WebView" oleh penyedia login |
| Allowlist host updater | **GitHub**: `github.com`, `objects.githubusercontent.com`, `release-assets.githubusercontent.com`, `raw.githubusercontent.com` (default `GitHubHosts.DEFAULT`) | Dapat di-override via `BuildConfig.UPDATE_ALLOWED_HOSTS` (dipisah koma); hanya HTTPS port 443; subdomain host yang diizinkan; redirect manual maks. 3, tujuan redirect juga wajib lolos allowlist; manifest maks. 24 KB, payload 16 KB |
| Unduhan situs | **Buka di browser eksternal** (`openExternal`) | `handleDownload`: `blob:`/`data:` ditolak (tidak bisa diambil aman tanpa cookie sesi); URL `http(s)` diteruskan ke `onDownloadRequest` bila ada, selain itu `ACTION_VIEW` ke browser default. Ini keputusan B0 karena unduhan Muse butuh cookie sesi |
| Penyimpanan kunci update | Ed25519 (BouncyCastle `bcprov-jdk18on:1.78.1`) + `:tools:publish` | Android platform baru konsisten mendukung Ed25519 di API 33+, jadi verifikasi lintas API 26+ memakai BouncyCastle |
| App Lock | PIN 6 digit PBKDF2-HMAC-SHA256 + biometrik opsional (`androidx.biometric:1.1.0`) | Timeout `{0, 60, 300, 900}` detik; lockout 30 dtk setelah 5 salah; ABI/fragment `FragmentActivity` |

## 4. Verifikasi dengan akun Muse nyata (29 Des 2026)

Metode: build **debug** dipasang di emulator `muse_api35`, pengguna login manual ke akun Muse nyata di
WebView profil aplikasi, lalu DOM diperiksa lewat remote debugging WebView
(`WebView.setWebContentsDebuggingEnabled(true)` hanya di `BuildConfig.DEBUG`; `adb forward tcp:9333
localabstract:webview_devtools_remote_<pid>` + CDP `Runtime.evaluate`). Build rilis tidak mengaktifkan
debugging dan tidak memuat alat ini.

| # | Item | Status | Bukti / catatan |
|---|---|---|---|
| 1 | Login Meta / popup SSO | **Belum** | Sesi login disiapkan manual oleh pengguna di WebView. Halaman auth memakai pane `[data-testid="native-auth-access-pane"]` dengan field "Mobile number or email" (`autocomplete="username webauthn"`) dan tombol "Continue" (tanpa input password di langkah pertama); alur popup/redirect Meta, CAPTCHA, 2FA belum dilalui otomatis |
| 2 | Deteksi status login | **Terverifikasi** | `probeScript` live: `selectorVersion: 2`, judul `Chat — Muse`, `hasLoginForm: false`, `hasLoggedInMarker: true`. LoginScreen mendeteksi `LOGGED_IN` dua kali berturut-turut lalu `CompleteLoginUseCase` mengubah akun `PENDING_LOGIN → ACTIVE`; Beranda menampilkan akun aktif dan pratinjau. Setelah reinstall `-r` (proses baru), sesi WebView tetap login dan ChatScreen membuka halaman tanpa login ulang |
| 3 | Ekstraksi aktivitas | **Terverifikasi sebagian** | `extractScript` live mengembalikan `schema: 1, loggedIn: true, tokens: null, unread: 0, permission: null, preview: {text (107 karakter), at}` dari log pesan; `ActivityPoller` menyimpan `previewText`, `previewAt`, `activityFetchedAt` ke Room. Tidak ada saldo token, badge unread, nama/email akun di DOM halaman chat → token `null`, unread `0`, identitas kosong → nama fallback "Muse". `identityScript` mengembalikan `name/hint` kosong |
| 3b | Saldo token realtime | **Terverifikasi** | Halaman chat tidak menampilkan token, tetapi panel Settings → General memanggil server action Next.js `fetchSubscriptionAction` (`POST /`, `next-action: 40c985ea…f8571`, body `[{"includeAgreement":true}]`). Request yang sama diputar ulang dari WebView terlihat dengan cookie same-origin (tanpa menyalin cookie): `topupBalance=159718222`, `topupTotal=160000000` → `×25` = **3.992.955.550 / 4.000.000.000 token**. Chip `⚡ 3.992.955.550 token` tampil di header Chat dan Beranda, bertahan setelah reinstall `-r`/restart; wrapper `fetch` di halaman live mencatat 3 POST saldo dalam 12 dtk saat panel sesi terbuka (interval ~5,5–6 dtk). Detail di §4.2 |
| 4 | Kartu izin tertunda | **Belum diuji dengan kartu nyata**; markup & logika klik terverifikasi | Saat verifikasi tidak ada approval yang tertunda di DOM. Markup diambil dari bundle JS live lalu diuji dengan kartu sintetis di konteks JS WebView: `extractScript` menghasilkan `action`, `summary`, `recipient`, `bodyPreview` yang bersih; `PermissionScripts` mengklik tombol yang benar (`Allow`, `Allow once` yang primary, `Deny`), tidak pernah mengklik `Review details` / `More allow options`; tanpa kartu → `notFound` |
| 5 | Composer chat (`ChatScripts`, mode `INJECT`) | **Terverifikasi sampai seleksi tombol** | Di halaman live, skrip mengisi textarea dengan teks uji lewat native value setter + event `input`/`change`; React langsung menampilkan `[data-hatch-composer-action="send"] button` (`aria-label="Send"`, `data-pel-click="chat_send_message"`), skrip menemukan dan memanggil `.click()` pada tombol itu. Untuk menghindari pesan sampah di akun nyata, klik dicegat saat pengujian (tidak ada pesan terkirim); textarea dibersihkan lagi. Pengiriman nyata sampai pesan muncul di log belum diuji |
| 6 | Izin situs & file chooser | **Belum** | Komposer live memuat tombol "Attach file" (`chat_tap_attachment`, membuka `input[type=file][multiple]` tersembunyi) dan "Dictate a message" (`chat_tap_dictation`); dialog runtime kamera/mikrofon, pemilih berkas, dan unduhan situs belum diuji |
| 7 | Update end-to-end | **Terverifikasi untuk v1.0.0 → v1.0.1** | APK rilis v1.0.0 di emulator mendeteksi v1.0.1 lewat cek otomatis saat cold start, mengunduh + memverifikasi SHA-256, melewati izin "Allow from this source", dan terpasang menjadi versionCode 2 / versionName 1.0.1 (lihat `docs/TESTING.md`). Rilis v1.0.2 (versionCode 3) dan v1.0.3 (versionCode 4, saldo token realtime) sudah terbit; `update.json` + APK dari URL `latest` cocok dengan arsip lokal (`dist/v1.0.3/`) dan terverifikasi terhadap APK. Belum diuji: OEM fisik, rollback manifest, update wajib (`--mandatory`/`--min-supported`) pada perangkat |
| 8 | `deleteProfile` setelah proses mati | **Belum** | Perilaku `ProfileStore.deleteProfile` terhadap profil yang pernah dipakai di proses yang sama ditangani lewat `pending_purges` + retry cold start (diuji di L1 dengan fake engine), belum diverifikasi dengan WebView nyata (rencana `T-INS-05`) |
| 9 | Perangkat fisik / OEM lain | **Belum** | Hanya emulator API 35 yang diuji; perilaku WebView, background restrictions, dan installer OEM belum diverifikasi |

### 4.1 Temuan DOM `muse.ai` (shell "hatch", 29 Des 2026)

- **Halaman login (logged-out)**: judul `Muse — Your Personal AI Agent from Meta`; pane login
  `[data-testid="native-auth-access-pane"]`, input placeholder "Mobile number or email"
  (`autocomplete="username webauthn"`), tombol "Continue". Tidak ada form password di langkah pertama.
- **Halaman utama (logged-in)**: judul `Chat — Muse`; navigasi `nav[aria-label="Main navigation"]`
  (Chat/Feed/Ideas/Goals/Library), rail `[data-testid="hatch-dock-rail"]`, pemilih chat
  `[data-testid="hatch-chat-switcher-trigger"]` (membuka dialog side chats), menu
  `[data-testid="hatch-dock-more"]` (Settings) dan `[data-testid="hatch-invite-friends-button"]`.
  Status login tetap terdeteksi saat judul sementara `Muse` karena marker sudah ada.
- **Log percakapan**: `div[role="log"][aria-label="Chat messages"]` di dalam
  `[role="region"][aria-label="Chat thread"]`. Pesan berupa `div.flex.flex-col.gap-2` berisi konten
  tampil + `span.sr-only` berawalan `Assistant message:` / `User message:`. Tidak ada `data-testid` di
  dalam pesan. Tidak ada saldo token, badge unread, nama, atau email akun di halaman chat.
- **Komposer**: `[data-hatch-composer-root="true"]` berisi `textarea[aria-label="Message"]`
  (placeholder "Message") dan overlay placeholder; tombol "Attach file" (`data-pel-click="chat_tap_attachment"`),
  "Dictate a message" (`chat_tap_dictation`), serta `input[type=file][multiple]` tersembunyi. Tombol
  `aria-label="Send"` (`data-pel-click="chat_send_message"`) baru muncul setelah ada teks
  (`[data-hatch-composer-action="send"]`).
- **Kartu persetujuan** (dari bundle JS live, bukan dari kartu nyata yang tertunda): kontainer
  `div[data-testid="hatch-inline-approval-card"]`, dengan `data-hatch-single-approval="true"` untuk satu
  approval (atribut tidak ada untuk banyak approval), `role="group"`, `aria-label` salah satu dari
  `Approval request for {displayName}` / `Approval request` / `Approval requests including {requestName}`
  / `Approval requests`, dan `data-hatch-inline-approval-shortcut-surface="true"`. Untuk multi-approval
  ada header "The agent needs approval to continue." / "{assistant} needs approval to continue." dan
  daftar baris `[role="button"]` dengan tombol aksi per baris. Tombol aksi ditandai
  `data-hatch-approval-primary-action="true"` (index opsi pertama; utamakan yang berlabel Allow), deny
  berlabel `Deny` / `Deny all` / `Deny always`, opsi lain `Allow once`, `Allow always`, `Allow for this
  task`, `Allow web access for this task`, `Review details`, `More allow options`. Data approval di
  bundle memuat `approvalId`, `requestedAtMs`, `host`, `method`, `displayName`,
  `permissionCaption`, `purposeSummary`, `decisionOptions` — tetapi atribut ini tidak dirender ke DOM
  kartu (lihat `extractScript` yang memakai `aria-label` + teks kartu, `requestedAt = Date.now()`).
- **Panel Settings** dibuka dari menu `hatch-dock-more` → dialog "Settings" (in-page), berisi bagian
  General, Browser, Connectors, Wallet, Secure credentials store, Permissions, Messaging channels,
  Devices, Data controls, Voice and avatar, Help & support, Legal info, Log out. Tidak ditemukan email
  akun di panel ini saat diperiksa.

### 4.2 Saldo token realtime (`fetchSubscriptionAction`, 29 Des 2026)

- **Sumber data.** Settings → General menampilkan teks `Free plan · Weekly limit resets on Dec 31 ·
  29% used · Additional tokens · 0% used (3.9B tokens left) · Upgrade`. Teks itu dirender dari respons
  server action Next.js `fetchSubscriptionAction` yang dipanggil klien web saat panel dibuka.
- **Request live** (direkam dari WebView):

  ```http
  POST https://muse.ai/
  accept: text/x-component
  next-action: 40c985ea28ddf1a46e03882544f090568fddef8571
  content-type: text/plain;charset=UTF-8

  [{"includeAgreement":true}]
  ```

  Header `next-router-state-tree` dan `x-deployment-id` ikut terkirim oleh web tetapi **tidak wajib**:
  request minimal di atas (diuji lewat `fetch` in-page dengan `credentials: 'same-origin'`) mendapat
  HTTP 200 `text/x-component` 787 byte. Respons berisi baris `0:{"a":"$@1","q":"","i":false}` dan
  `1:{"success":true,"subscription":{…}}`.
- **Field penting** (`subscription`): `tier.tierId = "hatch_free"`, `usage.state = "METERED"`,
  `usage.percentUsed = 29` (batas mingguan hanya persen, tanpa nominal token), `usage.resetsAt =
  1798707038` (epoch detik), `topupBalance = 159718222`, `topupTotal = 160000000`,
  `topupRowValueLabel = "0% used (3.9B tokens left)"`, `topupRowLabel = "Additional tokens"`.
- **Rumus token** dari bundle klien (`1k4_bi97eviqz.js`, modul `967094`): `b(a) = 25 * a` (satuan unit →
  token), sehingga `159718222 × 25 = 3.992.955.550` token tersisa dan `160000000 × 25 =
  4.000.000.000` token total. Nilai ini melebihi `Int.MAX_VALUE` → `tokens` diubah menjadi `Long?`
  (Room tetap `INTEGER` 64-bit; skema v1 tidak berubah) sampai formatter/chip/group summary.
- **Hook klien** (bundle `05yu1vbvo-lds.js`/`2ressn2j1_8cr.js`): `createServerReference("<id>", …,
  "fetchSubscriptionAction")` direferensikan lewat react-query key `["subscription", userId]`
  (`staleTime: 60_000`, `refetchOnWindowFocus: false`, `retry: 1`). Chunk ini lazy-loaded saat Settings
  dibuka; tidak ada prosedur baca pemakaian di tRPC `/api/hatch/trpc` (hanya mutasi langganan/top-up).
- **Implementasi aplikasi.** `UsageScripts` menjalankan `fetch` same-origin di halaman (timeout 6,5 dtk),
  memilih baris JSON yang memuat `subscription`, menaruh hasil di `window.__museMultiUsage`;
  `UsagePoller` (lewat `SessionJsBridge` WebView terlihat) membacanya tiap 150 ms, memvalidasi dengan
  `UsagePayloadParser` (`topupTotal == 0` → saldo `null`/chip tersembunyi; `tokens = min(balance,total) ×
  25`), lalu `RefreshUsageUseCase` menyimpan ke Room hanya saat berubah. Poller berjalan di tick 1,5 dtk
  yang sama dengan `ActivityPoller` (throttle 5 dtk, efektif ~6 dtk) dan dipaksa refresh setelah kirim
  pesan/balasan izin. Kegagalan tidak mengubah status sesi dan tidak menghapus saldo terakhir.
- **Rotasi action id.** Bila Muse deploy ulang dan id berubah (`404` / `x-nextjs-action-not-found: 1`),
  `UsageScripts.discoveryScript` memindai resource `/_next/static/**/*.js` yang sudah dimuat di halaman
  (cache WebView, `credentials: 'omit'`) dengan regex `createServerReference("<id>", …,
  "fetchSubscriptionAction")`; id baru disimpan di DataStore (`usageActionId`) lalu fetch diulang sekali
  (cooldown 60 dtk). Karena chunk Settings lazy-loaded, penemuan ulang bergantung pada chunk itu sudah
  pernah dimuat di profil tersebut; id bawaan tetap dipakai selama belum berubah.
- **Bukti live:** skrip `fetch`/`read` dan `discovery` (hasil ekstraksi persis dari `UsageScripts`)
  dieksekusi lewat CDP di WebView nyata → `ok:true` dengan saldo di atas dan discovery mengembalikan id
  yang sama. Build debug dipasang ulang dengan `adb install -r` (sesi nyata tetap login): chip
  `⚡ 3.992.955.550 token` muncul di header Chat (baris nama, status "Sesi aktif · muse.ai" tetap utuh)
  dan di baris akun Beranda, bertahan setelah proses dimulai ulang. Wrapper `window.fetch` sementara di
  halaman mencatat 3 POST `includeAgreement` dalam 12 dtk (pada `performance.now()` 16,5 dtk; 22,6 dtk;
  28,1 dtk — jarak 6,1 dan 5,5 dtk) saat panel sesi terbuka; logcat bersih dari `UsagePoller`/crash. Tidak ada mutasi ke akun Muse (tidak mengirim chat,
  tidak menjawab izin, tidak mengubah pengaturan).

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
- **Verifikasi DOM akun nyata (29 Des 2026)** — lihat §4: login otomatis dari sesi nyata, ekstraksi
  pratinjau, saldo token realtime via `fetchSubscriptionAction` (§4.2), markup/klik kartu izin
  (sintetis), dan injeksi komposer (klik dicegat) terverifikasi.
- **Belum diverifikasi saat smoke test**: login dengan akun Meta nyata lewat popup/SSO, kartu izin
  nyata yang tertunda sampai klik Allow/Deny benar-benar mengubah halaman, pengiriman pesan chat nyata,
  izin situs/file chooser, dan restart proses (sebagian sudah menyusul pada verifikasi 29 Des 2026 —
  lihat §4).

## 6. Rekomendasi langkah berikutnya

1. **Verifikasi kartu izin & kirim chat nyata** — picu satu permintaan izin sungguhan di akun uji, lalu
   pastikan `Allow`/`Deny` dari aplikasi mengubah kartu di halaman dan refresh aktivitas; kirim satu
   pesan chat uji dari aplikasi dan pastikan muncul di log. (Selector v2 dan skrip sudah siap.)
2. **Siapkan `androidTest` (L2)** — mulai dari `T-INS-01..06` (dukungan `MULTI_PROFILE`, isolasi cookie,
   localStorage/IndexedDB, popup, `deleteProfile` nyata, urutan `setProfile`) memakai halaman uji lokal
   via MockWebServer + WebView nyata; lanjutkan `T-CACHE-I-*` dan `T-INS-13..18`.
3. **Siapkan rilis staging** — isi `UPDATE_MANIFEST_URL`/`UPDATE_PUBLIC_KEY` dengan kunci uji di build
   staging, unggah APK + `update.json` ke repo GitHub Releases uji, dan uji alur update lengkap di
   emulator sebelum rilis produksi.
