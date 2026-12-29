# Muse Multi — Desain UI/UX & Prototipe (FigCraft)

Konsep antarmuka **Muse Multi** (desain **v1.2**) dibuat di FigCraft, lengkap dengan **prototipe interaktif** untuk mencoba alurnya dengan klik.
Semua yang ada di sini masih berupa **desain & simulasi** — kode aplikasi Android baru ditulis setelah Anda memberi perintah **"buat code"**.

- File desain: `Muse-Multi-UI.figcraft` (4 halaman)
- Prototipe HTML mandiri: `prototype/Muse-Multi-Prototipe.html` (±20 MB, 98 frame, bisa dibuka offline di browser)
- Pratinjau PNG: `preview/` (19 berkas)
- Palet & string Indonesia/English: `skin.mjs`

## Isi file FigCraft

| Halaman | Frame | Ukuran | Keterangan |
|---|---|---|---|
| `01 · Cover` | `Cover · Muse Multi` | 1600 × 1000 | Halaman pembuka: judul, 5 fitur unggulan, dua mockup ponsel (Beranda + sheet Tambah Akun). |
| `02 · Layar` | `01 Beranda` … `10 Konfirmasi Hapus` | 390 × 844 (×10) | Sepuluh layar utama dalam 2 baris × 5 kolom, masing-masing dengan judul & caption. Kanvas 2390 × 2074. |
| `03 · Design System` | `Design System · Muse Multi` | 1600 × 1260 | Tiga kolom: warna/gradien/ikonografi & chip token/tag/badge; tipografi, bentuk & jarak, baris daftar akun, toast; status lingkaran akun, komponen, prinsip UX. |
| `04 · Prototipe` | 98 frame `NN Nama` | 390 × 844 per frame | Semua state alur yang bisa diklik (grid 6 kolom), dengan flow **"Mulai di Beranda"**. Termasuk 7 kombinasi state **Baris lingkaran × Tema Gelap × Bahasa** (Pengaturan, sheet Bahasa, Beranda). Halaman ini yang dipakai untuk simulasi & ekspor HTML. |

## Fitur yang dirancang (v1.2)

1. **Profil terisolasi & bisa dinamai** — tiap akun Muse punya ruang sesi sendiri (cookie, localStorage, cache) dan nama/warna pilihan pengguna.
2. **Grup akun & pesan** — banyak akun Muse dikumpulkan dalam satu grup bernama. **Satu akun hanya boleh berada di satu grup.** Grup tampil di Beranda sebagai *satu entitas* (satu lingkaran di baris atas + satu baris di daftar); **anggota grup tidak pernah muncul di Beranda**.
   - Membuat grup: **Buat Grup** → isi nama → **Tambah Anggota** → *Pilih Akun yang Ada* (memindahkan akun dari Beranda) atau *Buat Akun Baru (Login)*.
   - Menambah anggota dari **Halaman Grup** punya dua pilihan yang sama.
   - Menghapus grup (menu `⋯` → Hapus Grup → konfirmasi) **mengembalikan semua anggotanya ke Beranda**.
3. **Sisa token Muse di tiap akun** — chip `⚡ 480 token` tampil di baris Beranda, baris anggota grup, pilihan akun, header chat, dan kartu **Total sisa token** di Halaman Grup.
   - Normal: abu `#F1F1ED` / tinta sekunder.
   - Menipis (`< 50`): amber lembut `#FFF1DC` / `#8A4B00`.
   - Habis (`= 0`): merah lembut `#FDECEC` / `#B93A40`.
4. **Sematkan (pin) akun** — akun yang disematkan selalu tampil **di urutan teratas Beranda** (sebelum grup dan akun lain), dengan lencana pin di avatar + tag `Disematkan` di baris, dan urutan lingkaran atas mengikuti urutan yang sama.
5. **Tandai akun (multi-pilih)** — dari `⋯` di Beranda atau **Pengaturan → Kelola Akun & Grup**:
   - Header berubah jadi "Pilih Akun" + pil jumlah `N dipilih` + tombol `Batal`; baris akun memakai lingkaran pilih (grup tidak ikut ditandai).
   - Bilah aksi bawah: **Hapus** (merah lembut), **Sematkan / Lepas Pin** (berubah jadi "Lepas Pin" bila semua yang dipilih sudah di-pin), **Masukkan ke Grup** (hitam, primer). Saat belum ada yang dipilih, ketiganya nonaktif abu-abu.
   - **Hapus selalu lewat dialog konfirmasi**; setelah dihapus muncul toast + **Urungkan**.
   - **Masukkan ke Grup** membuka sheet "Pindahkan ke Grup" (hanya grup yang ada; aturan 1 akun = 1 grup).
6. **Izin Muse, pesan baru, sesi berakhir** — cincin amber + lencana `!` + label "Minta izin" pada akun/grup yang menunggu persetujuan; lencana biru untuk pesan belum dibaca (dijumlahkan untuk grup); titik merah + "Sesi berakhir — masuk lagi untuk lanjut." bila sesi habis.
7. **Pembaruan online di Pengaturan (ringkas)** — kartu gelap "PEMBARUAN ONLINE · Versi 1.2.0 tersedia": eyebrow di kiri atas, tombol pil **Unduh** (ID) / **Download** (EN) di kanan atas sejajar blok eyebrow + judul, lalu baris bawah berisi deskripsi ("Perbaikan login & pembersihan cache · 18 MB" / "Login fixes & per-profile cache clearing · 18 MB") di kiri dan **Nanti** / **Later** rata kanan; tinggi 90 px agar seluruh Pengaturan muat satu layar, dan "Nanti" tidak lagi menumpuk di atas tombol Unduh.
8. **Toast + Urungkan** — pil gelap di bawah layar untuk umpan balik aksi (hapus, sematkan, pindah grup, buat grup, tambah anggota).
9. **Form input rapi (baru di v1.2)** — teks dan kursor input kini benar-benar rata tengah vertikal: input 56 px (nama profil, label akun, nama grup) memakai teks di `y = 19` dan kursor `2 × 20` di `y = 18` mulai `x = 18 + lebar teks + 5`; input login 52 px memakai `y = 17,5` (email) dan `y = 16,5` (sandi). Label tombol besar juga dipusatkan ulang.
10. **Bagian "Tampilan" di Pengaturan (baru di v1.2)** — kartu 3 baris di bawah kartu pembaruan:
    - **Baris lingkaran akun** — switch on/off. Bila dimatikan, Beranda **menyembunyikan baris lingkaran** (–/+, avatar, `+` putus-putus) dan daftar "Akun & Pesan" naik mengisi ruang (judul bagian `y = 122`, daftar mulai `y = 152`).
    - **Tema Gelap** — switch on/off. Seluruh Beranda, Pengaturan, dan sheet Bahasa memakai palet gelap.
    - **Bahasa** — menampilkan nilai saat ini (`Indonesia` / `English`) + chevron → membuka **sheet Bahasa** berisi opsi Indonesia dan English dengan penanda pilihan.
11. **Tema gelap & Bahasa Inggris (baru di v1.2)** — Beranda, Pengaturan, dan sheet Bahasa tersedia dalam 8 kombinasi (Indonesia/English × terang/gelap × lingkaran on/off). Bahasa Inggris mencakup "My Muse", "Accounts & Chats", "11 new", "Permission", "Pinned", "Add Account", pratinjau & waktu chat, serta seluruh teks Pengaturan; nama akun/grup buatan pengguna tidak diterjemahkan.

## Sepuluh layar utama (`02 · Layar`)

| # | Layar | Isi |
|---|---|---|
| 01 | **Beranda** ("Muse Saya") | Baris lingkaran: `+` putus-putus, lalu pin → grup → akun lain (bisa disembunyikan lewat Pengaturan). Chip token di tiap akun. Pil `11 baru`, daftar "Akun & Pesan" (baris 80 px): avatar (lencana pin / cincin amber + `!` / titik merah), nama, tag `Disematkan` / `N akun` / `Baru`, pratinjau (amber untuk izin, merah untuk sesi berakhir), waktu, chip token, lencana belum dibaca biru. Navigasi bawah: Beranda, pil hitam **+ Tambah Akun**, Pengaturan. |
| 02 | **Tambah Akun** | Bottom sheet di atas latar blur: *Login Akun Muse*, *Profil Kosong*, *Buat Grup*, *Panduan Login* + pil **Batal**. |
| 03 | **Buat Profil** | Form nama profil (contoh "Studio", teks & kursor rata tengah), 6 pilihan gradien avatar, label opsional, kartu kepercayaan "Login aman di situs resmi", CTA **Buat Profil & Lanjut Login**. |
| 04 | **Izin & Chat** | Percakapan profil "Kerja": header dengan cincin izin, status "Sesi aktif · muse.ai", chip token di kanan; gelembung pengguna; kartu **"Muse meminta izin"** (Tindakan, Kepada, Subjek, Isi singkat) + **Tolak** / **Izinkan**; gelembung lanjutan, composer. Varian *izin diberikan* / *izin ditolak* ada di prototipe. |
| 05 | **Pengaturan** | Judul `Pengaturan`; kartu gelap **Pembaruan Online** ringkas (eyebrow + tombol **Unduh** di kanan atas; Versi 1.2.0 tersedia; deskripsi + **Nanti** di baris bawah); **Tampilan** (Baris lingkaran akun, Tema Gelap, Bahasa → Indonesia); **Keamanan** (Kunci Aplikasi, Kunci Otomatis); **Akun** (Kelola Akun & Grup, Hapus Cache); **Aplikasi** (Cek Pembaruan, Tentang Muse Multi). Semua muat satu layar. |
| 06 | **Halaman Grup** | Header grup (avatar gabungan 3 mini-avatar, nama, `Grup · 3 akun · 640 token`), info "Anggota grup tidak muncul di Beranda.", daftar anggota dengan chip token, tombol **Tambah Anggota**, kartu **Total sisa token** (`640 token · dari 3 akun`), menu `⋯` (Tambah Anggota / Hapus Grup). |
| 07 | **Buat Grup** | Nama grup (contoh "Tim Riset", kursor rata tengah), avatar grup, daftar anggota dengan tombol hapus, tombol putus-putus **+ Tambah Anggota**, CTA **Buat Grup · 2 Akun** (nonaktif bila belum ada anggota). |
| 08 | **Tambah Anggota** | Sheet dari Halaman Grup: **Pilih Akun yang Ada** (pindahkan akun dari Beranda) atau **Buat Akun Baru (Login)**, plus Batal. |
| 09 | **Tandai Akun** | Mode pilih beberapa akun: `Pilih Akun`, pil `2 dipilih`, `Batal`, baris dengan lingkaran pilih (Keluarga & Riset terpilih), bilah aksi bawah **Hapus · Sematkan · Masukkan ke Grup**. |
| 10 | **Konfirmasi Hapus** | Dialog di atas latar blur: ikon tempat sampah, "Hapus 2 akun?", penjelasan bahwa sesi & pesan ikut terhapus, tombol **Batal** dan **Hapus 2 Akun** (merah). |

Layar pendukung yang hanya muncul di prototipe: sheet **Menu `⋯`** (Buat Grup / Tandai Akun), layar **Pilih Akun** (pilih anggota grup), sheet **Pindahkan ke Grup**, dialog **Hapus Grup?**, peramban **Login resmi Muse** (login dilakukan di situs resmi, aplikasi tidak meminta sandi), sheet **Bahasa** (Indonesia / English), toast + Urungkan, serta varian state **Baris lingkaran off · Tema Gelap · English** untuk Beranda & Pengaturan.

## Aturan & pola kunci

- **Urutan Beranda:** akun yang disematkan (sesuai urutan pin) → grup → akun lain. Urutan baris lingkaran atas sama dengan urutan daftar. Bila baris lingkaran dimatikan, daftar langsung naik ke bawah judul bagian (`y = 122`, daftar `y = 152`).
- **1 akun = 1 grup:** akun yang sudah masuk grup hilang dari Beranda (termasuk bila sebelumnya di-pin).
- **Baris daftar (80 px):** avatar 46 px di (24, +17), nama di (86, +9.5), pratinjau di (86, +31.5) — baris izin memakai ikon `!` amber dan teks `#9C5600` mulai x = 106, chip token di (86, +51.5), waktu rata kanan, lencana belum dibaca ∅22 di (351, +50). Baris terpilih (mode tandai) memakai kartu putih radius 22.
- **Avatar grup:** lingkaran lembut `#F1F1ED` berisi 1–3 mini-avatar gradien (susunan segitiga untuk 3 anggota, 2 untuk 2 anggota).
- **Token:** ikon petir 11 px di dalam pil; lebar pil dihitung dari teks (`20 + lebar teks + 8`); versi English memakai satuan `tokens` / `token` (lebar diukur di `data.mjs`).
- **Input (acuan):** input 56 px radius 18 → teks `y = 19`, kursor `2 × 20` di `y = 18` dan `x = 18 + lebar teks + 5`; placeholder 14,5/400 di `y = 19`; input login 52 px radius 16 → email `y = 17,5`, sandi `y = 16,5` (titik sandi `y = 16,5`). Label tombol: pil 56 px → `y = 18,5`, pil 52 px → `y = 16,5`, tombol 48 px → `y = 15`, bilah tandai 50 px → `y = 17`.
- **Pengaturan (acuan):** judul `y = 60`; kartu pembaruan `x = 24, y = 102, w = 342, h = 90` (eyebrow `y = 12,4`; judul Figtree 19/700 di `y = 29,5`; tombol **Unduh** h 32 di `y = 17` kanan atas; deskripsi `y = 59` kiri + **Nanti** rata kanan `y = 58,5`); label bagian 11,5/650 di `x = 28` (`y = 204 / 376 / 500 / 624`); kartu `x = 24, w = 342`, radius 22, **tinggi baris 48 px**; kartu Tampilan `y = 224` (3 baris), Keamanan `y = 396` (2), Akun `y = 520` (2), Aplikasi `y = 644` (2, berakhir `y = 740`); switch 42 × 26 di `x = 284, y = baris + 11`; nilai Bahasa rata kanan sebelum chevron (`x = 130…304`).
- **Sheet Bahasa:** `y = 544, h = 212`, x 20 w 350 radius 30, judul di (44, `y + 20`), dua opsi 302 × 54 radius 18 (`y + 70` dan `y + 134`), lingkaran pilih 24 px di kanan (terpilih: isi `ink` + centang `bg`; tidak: cincin `selectRing`), pil **Batal** di bawah.
- **Tema gelap:** latar `#0E0E12`, kartu `#1A1A20`, sheet `#1C1C23` + garis `#2C2C35`, tinta `#F5F5F7`; pil navigasi/batal/tombol utama menjadi putih dengan teks gelap; switch aktif putih dengan knob gelap; lencana & chip memakai varian gelap (lihat tabel di bawah).
- **Bahasa:** semua string UI di Beranda, Pengaturan, dan sheet Bahasa diambil dari `STR.id` / `STR.en` di `skin.mjs` (label berisi angka berupa fungsi, mis. `newCount(n)`); pratinjau & waktu chat mengikuti `lang` lewat `previewOf` / `groupInfo` di `data.mjs`.
- **Transisi prototipe:** sheet = dissolve 140 ms, layar = push kiri 260 ms, ganti bahasa = fade 190 ms, konfirmasi/hasil = dissolve 190 ms, toggle tampilan = dissolve 120 ms (`quick`), pilih baris = dissolve 120 ms.

## Token desain

| Token | Terang | Gelap |
|---|---|---|
| Latar / kartu / sheet | `#FAFAF9` · `#FFFFFF` · `#FFFFFF` | `#0E0E12` · `#1A1A20` · `#1C1C23` (garis `#2C2C35`) |
| Garis / netral lembut | `#ECECE8` · `#E2E2DE` · `#F1F1ED` / `#F7F7F4` | `#26262E` · `#34343E` · `#23232B` / `#1F1F26` |
| Tinta | Utama `#0A0A0B` · Sekunder `#3A3A3E` · Redup `#6E6E73` · Samar `#9A9AA0` | `#F5F5F7` · `#D4D4D8` · `#A0A0A8` · `#77777F` |
| Biru (pesan baru) | `#2388FF` · teks `#0B62D6` · latar lembut `#E9F3FF` | `#3B93FF` · teks `#8CC0FF` · latar lembut `#14273F` |
| Amber (izin Muse / token menipis) | `#F5A524` · teks `#A55A00` / `#8A4B00` (baris `#9C5600`) · latar lembut `#FFF1DC` | `#F5A524` · teks `#FFC46B` · latar lembut `#33240F` |
| Merah (hapus / token habis / sesi berakhir) | `#D9484E` · teks `#B93A40` (baris `#B4484C`) · latar lembut `#FDECEC` | `#F06267` · teks `#FF8D91` · latar lembut `#35191C` |
| Status | Hijau `#1E9E5A` (aktif) | `#3CCB80` |
| Chip token / tag | `#F1F1ED` / `#3A3A3E` · tag `#F0F0EC` | `#25252E` / `#D0D0D8` · tag `#272730` |
| Pil navigasi / Batal / lencana pin | `#0A0A0B` / `#FFFFFF` | `#F5F5F7` / `#0E0E12` |
| Switch | On `#0A0A0B` + knob `#FFFFFF` · Off `#E4E4E0` | On `#F5F5F7` + knob `#0E0E12` · Off `#2C2C36` + knob `#8E8E98` |
| Opsi sheet Bahasa | `#F7F7F4`; terpilih `#FFFFFF` + garis `#E2E2DE` | `#22222A`; terpilih `#2C2C37` + garis `#45454F` |
| Kartu pembaruan | Gradien `#27272F → #0B0B0D` | Gradien `#2B2B3B → #17171F` + garis `#32323F` |
| Gradien avatar | Indigo `#6264F6→#3D8BFF`, Coral `#FF9D7A→#F45D8C`, Teal `#22B58E→#2CB7DB`, Violet `#A56BFF→#EE5FA7`, Gold `#F8B84E→#F27A4B`, Slate `#8794AE→#4E5F82` | sama |
| Tipografi | **Figtree** (judul, nama akun, tombol, angka token) + **Inter** (isi pesan, label, meta, chip, toast) — keduanya tertanam di FigCraft | sama |
| Radius | Sheet 30 · Dialog 30 · Kartu 24–26 · Baris 22 · Input 18 · Pil 999 | sama |
| Jarak | Grid 4 px · margin layar 24 px · tinggi baris daftar 80 px (74 px di layar pilih; 48 px di Pengaturan) | sama |
| Toast | Tinggi 40 · pil gelap `#0A0A0B` · Inter 12/600 putih + aksi 12/700 `#8CC0FF` · y = 716 di Beranda, 772 di Halaman Grup | Pil `#F5F5F7`, teks `#0E0E12`, aksi `#0B62D6` |
| Bilah aksi tandai | y 730–844 · tombol tinggi 50 di y 744: Hapus (24, 78) · Sematkan/Lepas Pin (110, 98) · Masukkan ke Grup (216, 150) | sama |

## Pratinjau (`preview/`)

| Berkas | Isi |
|---|---|
| `00-cover.png` | Halaman Cover (1600 × 1000) |
| `01-beranda.png` | Layar 01 Beranda (ekspor 2×) |
| `02-tambah-akun.png` | Layar 02 Tambah Akun (potongan 2× dari halaman Layar, 836 × 1744) |
| `03-buat-profil.png` | Layar 03 Buat Profil (2×) |
| `04-izin-chat.png` | Layar 04 Izin & Chat (2×) |
| `05-pengaturan.png` | Layar 05 Pengaturan (2×) |
| `06-halaman-grup.png` | Layar 06 Halaman Grup (2×) |
| `07-buat-grup.png` | Layar 07 Buat Grup (2×) |
| `08-tambah-anggota.png` | Layar 08 Tambah Anggota (potongan 2× dari halaman Layar) |
| `09-tandai-akun.png` | Layar 09 Tandai Akun (2×) |
| `10-konfirmasi-hapus.png` | Layar 10 Konfirmasi Hapus (potongan 2× dari halaman Layar) |
| `11-design-system.png` | Papan Design System (1600 × 1260) |
| `12-semua-layar.png` | Halaman `02 · Layar` utuh: 10 layar + caption (render 1×) |
| `13-beranda-tanpa-lingkaran.png` | Beranda · Lingkaran off (varian v1.2, 2×) |
| `14-pengaturan-gelap.png` | Pengaturan · Gelap (varian v1.2, 2×) |
| `15-beranda-gelap.png` | Beranda · Gelap (varian v1.2, 2×) |
| `16-beranda-english.png` | Beranda · English (varian v1.2, 2×) |
| `17-pengaturan-gelap-english.png` | Pengaturan · Gelap · English (varian v1.2, 2×) |
| `18-sheet-bahasa.png` | Sheet Bahasa (varian v1.2, 2×) |

> 02, 08, dan 10 sengaja dipotong dari render 2× halaman Layar (bukan ekspor frame langsung), karena blur latar pada sheet/dialog ikut meluber melewati batas frame bila diekspor sendiri. Varian 13–18 diekspor langsung dari frame prototipe (gambar persegi 2×, tanpa sudut membulat).

## Prototipe interaktif (simulasi)

**Cara mencoba:**
- **Browser:** buka `prototype/Muse-Multi-Prototipe.html` (klik dua kali; satu berkas ±20 MB, jalan offline). Titik awal: layar **Beranda**. Indeks 98 frame ada di `scripts/prototype-index.json`.
- **FigCraft:** buka halaman `04 · Prototipe`, masuk mode **Present**, pilih flow **"Mulai di Beranda"**, lalu klik layar.

**Alur yang bisa diklik:**
1. **Tandai → hapus / sematkan / lepas pin / pindah grup** — Beranda → `⋯` → *Tandai Akun* → pilih Keluarga dan/atau Riset →
   - *Hapus* → dialog konfirmasi → Beranda dengan toast + Urungkan (akun hilang; grup & akun lain menyesuaikan jumlah `baru` dan lingkaran),
   - *Sematkan* → Beranda dengan akun terpilih pindah ke atas (pin),
   - *Masukkan ke Grup* → sheet *Pindahkan ke Grup* → Tim Studio → Beranda tanpa akun tersebut, anggota bertambah di Halaman Grup.
   - **Lepas Pin:** dari keadaan awal *Tandai Akun*, pilih **Pribadi** (akun yang sudah di-pin) → tombol tengah berubah menjadi **Lepas Pin** → Beranda dengan Pribadi kembali ke urutan biasa + toast. Dari state ini *Hapus* (dialog → Beranda tanpa Pribadi) dan *Masukkan ke Grup* (Tim Studio jadi 4 akun, total 1.355 token) juga bisa dicoba.
2. **Tambah anggota ke grup** — Beranda → *Tim Studio* (lingkaran atau baris) → Halaman Grup → **Tambah Anggota** →
   - *Pilih Akun yang Ada* → pilih *Bisnis* → Tambahkan → Halaman Grup +Bisnis → kembali → Beranda dengan toast; atau
   - *Buat Akun Baru (Login)* → *Buat Profil* "Video" → *Login resmi Muse* → **Masuk** → Halaman Grup +Video (tag `Baru`).
3. **Hapus grup** — Halaman Grup → `⋯` → *Hapus Grup* → konfirmasi **Hapus Grup** → Beranda dengan 3 anggota kembali sebagai akun biasa + toast Urungkan.
4. **Buat grup baru** — Beranda → **+ Tambah Akun** (atau `⋯`) → *Buat Grup* → **Tambah Anggota** → *Pilih Akun yang Ada* (Keluarga dan/atau Riset) atau *Buat Akun Baru* (Kreatif) → **Buat Grup · N Akun** → Beranda dengan grup baru sebagai satu lingkaran + satu baris; anggota tidak lagi tampil di Beranda.
5. **Tambah akun mandiri** — Beranda → **+ Tambah Akun** → *Login Akun Muse* (→ Muse 7) atau *Profil Kosong* (→ Studio → Login) → Beranda dengan akun baru.
6. **Izin & Chat** — Beranda → ketuk *Kerja* (lingkaran atau baris) → *Izin & Chat* → **Izinkan** atau **Tolak** → chat berubah → kembali → Beranda menampilkan status baru (`9 baru`, tanpa cincin izin di Kerja, atau "Izin ditolak").
7. **Pengaturan** — Beranda → ikon Pengaturan → *Kelola Akun & Grup* → mode tandai; atau **+ Tambah Akun**.
8. **Tampilan & bahasa (v1.2)** — Beranda → ikon Pengaturan → bagian **Tampilan**:
   - switch **Baris lingkaran akun** → Pengaturan dengan switch mati (`Lingkaran off`) → ikon Beranda → **Beranda tanpa baris lingkaran** (daftar naik, 7 akun terlihat) → ikon Pengaturan → hidupkan lagi;
   - switch **Tema Gelap** → Pengaturan bergaya gelap → ikon Beranda → **Beranda gelap** (termasuk daftar, chip token, navigasi);
   - baris **Bahasa** → **sheet Bahasa** → pilih **English** → Pengaturan bahasa Inggris → Beranda "My Muse"; buka **Language** → pilih **Indonesia** untuk kembali;
   - ketiga toggle dapat digabung bebas — semua 8 kombinasi (Indonesia/English × terang/gelap × lingkaran on/off) tersedia untuk Pengaturan, sheet Bahasa, dan Beranda, dan toggle selalu konsisten saat diklik bolak-balik.

**Batasan simulasi (transparan):**
- Ini **simulasi UI**, bukan aplikasi aslinya. Semua akun, token, pesan, izin, dan waktu adalah data contoh; tidak ada koneksi ke Muse.
- Setiap state adalah frame statis 390 × 844 (gambar + area klik), bukan logika program. Karena itu teks tidak bisa diketik (nama grup/akun sudah terisi contoh di tiap frame).
- Tidak semua baris bisa diklik di semua layar: di mode tandai hanya **Keluarga**, **Riset**, dan **Pribadi** (hanya dari keadaan awal) yang dapat dipilih/diubah; di *Pilih Akun* (grup Tim Studio) hanya **Bisnis**; di *Pilih Anggota* (grup baru) hanya **Keluarga** dan **Riset**. Baris lain hanya tampil.
- Pergantian state mengikuti skenario yang sudah disiapkan — misalnya memilih Pribadi tidak bisa digabung dengan Keluarga/Riset, dan "Urungkan" pada toast mengembalikan ke **Beranda awal**, bukan undo bertahap.
- Tombol yang belum punya layar tujuan (mis. *Cari*, *Panduan Login*, *Nanti*, *Unduh*, *Hapus Cache*, *Kelola Akun & Grup* pada varian) tidak bereaksi di prototipe.
- Perubahan tampilan (lingkaran, tema, bahasa) **tidak memunculkan toast**; efeknya langsung terlihat pada frame state berikutnya. Toggle tema/lingkaran memakai transisi cepat (dissolve 120 ms), ganti bahasa memakai fade 190 ms.
- Varian **Tema Gelap** dan **English** hanya dibuat untuk **Beranda, Pengaturan, dan sheet Bahasa**; layar lain (sheet Tambah Akun, Buat Profil, Chat, Halaman Grup, dll.) tetap versi terang/Indonesia. Di frame varian, hanya ikon navigasi (Beranda ↔ Pengaturan) dan toggle/bahasa yang bisa diklik; tombol lain (mis. baris akun, Tambah Akun) belum terhubung. Sheet Bahasa punya tombol **Batal** untuk kembali.
- Prototipe ini alat untuk menyepakati alur & tampilan, bukan aplikasi aslinya.

## Membangun ulang

Skrip generator memakai Node (tanpa dependensi) dan FigCraft CLI (`C:\Program Files\ArtCraft\FigCraft\figcraft-cli.exe`, v0.21.0):

```powershell
cd "G:\Muse apk\design"
node build-design.mjs
& "C:\Program Files\ArtCraft\FigCraft\figcraft-cli.exe" run "scripts\muse-multi.commands.json" --out "Muse-Multi-UI.figcraft"
```

Atau sekaligus memperbarui file FigCraft, semua PNG di `preview/`, dan HTML prototipe:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File ".\export-previews.ps1"
```

| Berkas | Fungsi |
|---|---|
| `fc.mjs` | Token warna, gradien, ikon garis 24 px (path + `ICON_BBOX`), helper primitif (frame, rect, ellipse, text, icon, badge, monogram, hline, dots), daftar perintah `cmds`. |
| `skin.mjs` | Palet `LIGHT` / `DARK` (token permukaan, tinta, status, chip, switch, sheet, kartu pembaruan) + `skinOf(dark)` + string `STR.id` / `STR.en` untuk Beranda, Pengaturan, sheet Bahasa, sheet Tambah Akun, sheet Menu. |
| `data.mjs` | Model data contoh: 13 akun (dengan teks English), 1 grup awal, state turunan prototipe, urutan Beranda, ringkasan grup, helper `previewOf` / `groupInfo` / `unreadTotal` / `tokenLabel` yang sadar bahasa, serta tabel lebar teks terukur (token ID/EN, nama, toast, label aksi). |
| `parts.mjs` | Komponen bersama yang sadar `{skin, lang}`: spot/hotspot transparan, status bar, home indicator, navigasi bawah, switch, chip token, tag, pil jumlah, toast, avatar, avatar grup, baris lingkaran, baris daftar, overlay sheet. |
| `screens.mjs` | Semua layar & komponen besar: Beranda (tema/bahasa/lingkaran), sheet Tambah Akun, sheet Menu, Buat Profil, Login resmi, Izin & Chat, Pengaturan, sheet Bahasa, Halaman Grup, sheet Tambah Anggota, sheet Opsi Grup, Pilih Akun, Buat Grup, dialog konfirmasi, sheet Pindahkan ke Grup, mode Tandai. |
| `pages.mjs` | Halaman `01 · Cover` dan `02 · Layar` (10 layar + caption). |
| `designsystem.mjs` | Papan `03 · Design System`. |
| `prototype.mjs` | Halaman `04 · Prototipe`: 98 frame state (termasuk 8 kombinasi tampilan/bahasa), seluruh interaksi/hotspot, flow "Mulai di Beranda", ekspor `prototype/Muse-Multi-Prototipe.html`, dan indeks `scripts/prototype-index.json`. |
| `build-design.mjs` | Merakit semua halaman menjadi `scripts/muse-multi.commands.json` (halaman Cover dipilih terakhir). |
| `export-previews.ps1` | Build ulang, ekspor seluruh pratinjau (termasuk potongan 2× untuk sheet/dialog dan varian 13–18 dari indeks frame), dan HTML prototipe. |

Contoh ekspor ulang satu layar:

```powershell
& "C:\Program Files\ArtCraft\FigCraft\figcraft-cli.exe" export "Muse-Multi-UI.figcraft" -o "preview\06-halaman-grup.png" --node "06 Halaman Grup" --scale 2
```

### Catatan teknis FigCraft
- `icon()` di `fc.mjs` menggambar ikon garis 24 px memakai tabel `ICON_BBOX` (kotak batas asli tiap path, diukur di FigCraft). FigCraft menormalkan bounding box path agar memenuhi `width × height` dan menggeser layer sebesar origin bbox aslinya, jadi helper mengompensasi keduanya supaya ikon tampil sesuai grid 24 px.
- Frame di FigCraft default berisi putih; semua frame transparan (hotspot `.spot`, baris daftar, baris pilihan) wajib memakai `fill: 'none'`. Frame state gelap memberi `fill` latar gelap lewat opsi `addFrame(..., { fill })`.
- `figcraft-cli run` menulis `wrote <file>` ke stderr meskipun berhasil; `export-previews.ps1` memeriksa `$LASTEXITCODE` dan baris JSON `file.exportPrototypeHtml` di log.
- `export-previews.ps1` harus ASCII (Windows PowerShell 5.1) dan membaca `scripts/prototype-index.json` dengan `-Encoding UTF8` karena judul frame memakai karakter `·` (U+00B7).
- Ekspor HTML prototipe memerlukan FigCraft v0.21+ (`file.exportPrototypeHtml`): setiap frame terlihat dirasterisasi menjadi PNG dan setiap hotspot menjadi `<a>` di dalam satu berkas HTML mandiri.
