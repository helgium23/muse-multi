// Muse Multi — Cover + Layar (10 screens) pages
import {
  C, GRADS, FONT_D, FONT_B, frame, ellipse, text, icon, hline, sh, blur, push,
} from './fc.mjs';
import { initState, groupInfo, acc } from './data.mjs';
import {
  dashboard, sheetTambah, profileForm, chatScreen, settings, groupPage, sheetAddMember,
  createGroupForm, markScreen, confirmDialog,
} from './screens.mjs';

// ---------------------------------------------------------------------------
// 01 · Cover
// ---------------------------------------------------------------------------
export function buildCover() {
  push('page.rename', { id: 1, name: '01 · Cover' });
  push('page.setBackground', { id: 1, color: '#E8E8E4' });
  push('page.setOpening', { id: 1 });

  const cv = frame(1, { x: 0, y: 0, w: 1600, h: 1000, fill: '#F2F2EF', clip: true, name: 'Cover · Muse Multi', alias: 'cover' });

  // Soft backdrop blobs
  ellipse(cv, { x: -190, y: -210, w: 700, h: 700, fill: '#FFFFFF', opacity: 0.9, effects: [blur(80)], name: 'Glow 1' });
  ellipse(cv, { x: 1030, y: 470, w: 760, h: 760, fill: '#DBDBD6', opacity: 0.8, effects: [blur(100)], name: 'Glow 2' });
  ellipse(cv, { x: 540, y: 690, w: 460, h: 460, fill: '#FFFFFF', opacity: 0.65, effects: [blur(85)], name: 'Glow 3' });

  // Eyebrow
  const eye = frame(cv, { x: 96, y: 92, w: 330, h: 36, r: 18, fill: '#FFFFFF', stroke: '#E3E3DE', sw: 1, name: 'Eyebrow' });
  ellipse(eye, { x: 16, y: 14, w: 8, h: 8, fill: C.amber, name: 'Dot' });
  text(eye, 'KONSEP UI/UX · DESEMBER 2026 · v1.2', 32, 9.8, { family: FONT_B, size: 11, weight: 650, color: C.ink2, letterSpacing: '0.8px' });

  // Headline
  text(cv, 'Muse Multi', 92, 148, { family: FONT_D, size: 106, weight: 700, color: C.ink, letterSpacing: '-3.5px' });
  text(cv, 'Semua akun Muse-mu dalam satu aplikasi. Kelompokkan dalam grup, pantau sisa token, sematkan yang penting — login sekali, buka kapan pun tanpa login ulang.', 96, 310, {
    width: 580, family: FONT_B, size: 20, weight: 400, color: '#46464B', lineHeight: '155%',
  });
  hline(cv, 96, 438, 560, '#D9D9D4');

  // Feature list
  const feats = [
    { icon: 'shield-check', title: 'Profil terisolasi & bisa dinamai', desc: 'Sesi tiap akun tersimpan sendiri, tidak saling bocor.' },
    { icon: 'users', title: 'Grup akun & pesan', desc: 'Kumpulkan banyak akun Muse; anggota grup tidak tampil di Beranda.' },
    { icon: 'square-check', title: 'Tandai, sematkan, hapus', desc: 'Pilih beberapa akun untuk disematkan ke atas, dipindah grup, atau dihapus.' },
    { icon: 'zap', title: 'Sisa token di tiap akun', desc: 'Lihat token Muse tiap akun dan totalnya di halaman grup.' },
    { icon: 'hand', title: 'Izin Muse & pembaruan online', desc: 'Permintaan izin tampil jelas; APK baru terpasang tanpa kehilangan sesi.' },
  ];
  feats.forEach((f, i) => {
    const y = 466 + i * 52;
    ellipse(cv, { x: 96, y, w: 36, h: 36, fill: '#FFFFFF', stroke: '#E5E5E0', sw: 1, name: `Fitur ${i + 1} · Ikon bg` });
    icon(cv, f.icon, 104.5, y + 8.5, 19, { color: C.ink, weight: 1.9 });
    text(cv, f.title, 148, y - 1, { family: FONT_D, size: 15, weight: 650, color: C.ink });
    text(cv, f.desc, 148, y + 19, { family: FONT_B, size: 12.5, weight: 400, color: C.sub });
  });

  // Bottom meta
  const order = ['indigo', 'coral', 'teal', 'violet', 'gold', 'slate'];
  order.forEach((g, i) => ellipse(cv, { x: 96 + i * 17, y: 908, w: 13, h: 13, grad: GRADS[g], name: `Palet ${g}` }));
  text(cv, 'Figtree + Inter  ·  Netral + Biru & Amber  ·  390 × 844  ·  10 layar + prototipe interaktif  ·  FigCraft', 212, 907, {
    family: FONT_B, size: 11.5, weight: 500, color: '#87878C',
  });

  // Phone 1 — Beranda
  const ph1 = frame(cv, {
    x: 748, y: 82, w: 410, h: 864, r: 56, fill: '#FFFFFF', name: 'Phone · Beranda',
    effects: [sh('#00000026', 40, 80), sh('#0000000F', 4, 12)],
  });
  const scr1 = frame(ph1, { x: 10, y: 10, w: 390, h: 844, r: 46, fill: C.bg, clip: true, name: 'Screen · Beranda' });
  dashboard(scr1);

  // Phone 2 — Tambah Akun (front)
  const ph2 = frame(cv, {
    x: 1148, y: 58, w: 410, h: 864, r: 56, fill: '#FFFFFF', name: 'Phone · Tambah Akun',
    effects: [sh('#00000033', 44, 90), sh('#00000012', 4, 12)],
  });
  const scr2 = frame(ph2, { x: 10, y: 10, w: 390, h: 844, r: 46, fill: C.bg, clip: true, name: 'Screen · Tambah Akun' });
  sheetTambah(scr2, initState());
}

// ---------------------------------------------------------------------------
// 02 · Layar (ten screens with captions, 2 rows x 5 columns)
// ---------------------------------------------------------------------------
export const LAYAR = {
  cols: 5, colStep: 470, colX0: 60, rowStep: 1020, titleY0: 66, screenDy: 84, screenH: 844,
};

export function buildScreens() {
  const pg = push('page.add', { name: '02 · Layar' }, 'pg_screens');
  push('page.setBackground', { id: pg, color: '#E8E8E4' });
  push('page.select', { id: pg });

  const S = initState();
  const G = groupInfo(S, S.groups[0]);

  // Canvas background (gives every page render comfortable margins)
  frame(pg, { x: 0, y: 0, w: 2390, h: 2074, fill: '#E8E8E4', name: 'Kanvas · Layar' });

  const items = [
    {
      name: '01 Beranda', title: '01 · Beranda',
      desc: 'Pin di urutan atas, grup jadi satu entitas, sisa token di tiap akun, badge izin & pesan baru.',
      fn: (p) => dashboard(p, S),
    },
    {
      name: '02 Tambah Akun', title: '02 · Tambah Akun',
      desc: 'Sheet aksi berlatar blur: Login Akun Muse, Profil Kosong, Buat Grup, atau Panduan Login.',
      fn: (p) => sheetTambah(p, S),
    },
    {
      name: '03 Buat Profil', title: '03 · Buat Profil',
      desc: 'Beri nama, pilih warna avatar, lalu lanjut login sekali di situs resmi Muse.',
      fn: (p) => profileForm(p),
    },
    {
      name: '04 Izin & Chat', title: '04 · Izin & Chat',
      desc: 'Permintaan izin Muse tampil jelas di percakapan; sisa token selalu terlihat di header.',
      fn: (p) => chatScreen(p, acc(S, 'kerja'), { tokenW: 53 }),
    },
    {
      name: '05 Pengaturan', title: '05 · Pengaturan',
      desc: 'Pembaruan APK online, Tampilan (baris lingkaran, tema gelap, bahasa), kunci aplikasi, dan Kelola Akun & Grup.',
      fn: (p) => settings(p),
    },
    {
      name: '06 Halaman Grup', title: '06 · Halaman Grup',
      desc: 'Anggota grup beserta tokennya, total sisa token, tombol Tambah Anggota, dan opsi hapus grup.',
      fn: (p) => groupPage(p, G),
    },
    {
      name: '07 Buat Grup', title: '07 · Buat Grup',
      desc: 'Kumpulkan minimal satu akun. Anggota grup tidak akan muncul di Beranda.',
      fn: (p) => createGroupForm(p, { name: 'Tim Riset', members: [acc(S, 'keluarga'), acc(S, 'riset')] }),
    },
    {
      name: '08 Tambah Anggota', title: '08 · Tambah Anggota',
      desc: 'Dari halaman grup: pindahkan akun yang sudah ada, atau buat akun baru lewat login resmi.',
      fn: (p) => sheetAddMember(p, G, { sub: 'Tambahkan ke Tim Studio' }),
    },
    {
      name: '09 Tandai Akun', title: '09 · Tandai Akun',
      desc: 'Mode pilih beberapa akun: hapus, sematkan / lepas pin, atau masukkan ke grup.',
      fn: (p) => markScreen(p, S, { selected: ['keluarga', 'riset'] }),
    },
    {
      name: '10 Konfirmasi Hapus', title: '10 · Konfirmasi Hapus',
      desc: 'Penghapusan selalu lewat dialog konfirmasi; sesi login dan pesan ikut terhapus.',
      fn: (p) => confirmDialog(p, (q) => markScreen(q, S, { selected: ['keluarga', 'riset'] }), {
        title: 'Hapus 2 akun?', confirm: 'Hapus 2 Akun',
        body: 'Akun Keluarga dan Riset akan dihapus dari perangkat ini. Sesi login dan pesannya ikut terhapus dan tidak bisa dikembalikan.',
      }),
    },
  ];

  items.forEach((it, i) => {
    const col = i % LAYAR.cols, row = Math.floor(i / LAYAR.cols);
    const x = LAYAR.colX0 + col * LAYAR.colStep;
    const y = LAYAR.titleY0 + row * LAYAR.rowStep;
    text(pg, it.title, x, y, { family: FONT_D, size: 19, weight: 700, color: C.ink });
    text(pg, it.desc, x, y + 30, { width: 384, family: FONT_B, size: 12.5, weight: 400, color: '#6E6E73', lineHeight: '150%' });
    const scr = frame(pg, {
      x, y: y + LAYAR.screenDy, w: 390, h: 844, r: 44, fill: C.bg, clip: true, name: it.name,
      effects: [sh('#00000024', 28, 64), sh('#0000000D', 2, 6)],
    });
    it.fn(scr);
  });
}
