// Muse Multi — phone screens (390 × 844) + sheets, dialogs, group & picker screens
import {
  C, GRADS, FONT_D, FONT_B, frame, rect, ellipse, text, icon, hline, dots, monogram, badge, sh, bgBlur, uid,
} from './fc.mjs';
import {
  previewOf, tokenChip, tag, countPill, toast, avatar, groupAvatar, circleRow, listRow, bottomNav,
  statusBar, homeIndicator, sheetOverlay, spot, switchCtl,
} from './parts.mjs';
import { initState, groupInfo, unreadTotal, fmtTokens, nameW, homeItems } from './data.mjs';
import { LIGHT, skinOf, STR } from './skin.mjs';

const HOME_SEC_W = { id: 103, en: 136 };

// ---------------------------------------------------------------------------
// Small shared helpers
// ---------------------------------------------------------------------------
function backButton(p, x, y, d, hot, o = {}) {
  const a = uid('back');
  const s = o.size || (d >= 40 ? 24 : 22);
  const f = frame(p, { x, y, w: d, h: d, r: d / 2, fill: '#FFFFFF', stroke: C.line, sw: 1, name: 'Tombol Kembali', alias: a, effects: [sh('#0000000A', 2, 8)] });
  icon(f, 'chevron-left', (d - s) / 2, (d - s) / 2, s, { color: C.ink, weight: 2.2 });
  if (hot) hot[o.key || 'back'] = { $ref: a };
  return { $ref: a };
}

function batalPill(p, hot, o = {}) {
  const sk = o.skin || LIGHT;
  const label = o.label || 'Batal';
  const a = uid('batal');
  const b = frame(p, { x: 97, y: 770, w: 196, h: 52, r: 26, fill: sk.batalBg, name: `Tombol · ${label}`, alias: a, effects: [sh(sk.name === 'dark' ? '#00000066' : '#00000033', 12, 28)] });
  text(b, label, 0, 16.5, { width: 196, align: 'center', family: FONT_D, size: 15.5, weight: 650, color: sk.batalFg });
  if (hot) hot.batal = { $ref: a };
  return { $ref: a };
}

function optionRow(p, hot, key, x, y, w, iconName, title, sub, o = {}) {
  const col = o.color || C.ink;
  ellipse(p, { x, y, w: 40, h: 40, fill: o.tile || '#F1F1ED', name: `Ikon ${title}` });
  icon(p, iconName, x + 10, y + 10, 20, { color: col, weight: 2 });
  text(p, title, x + 52, y - 1, { family: FONT_D, size: 15, weight: 650, color: col });
  text(p, sub, x + 52, y + 21, { family: FONT_B, size: 12, weight: 400, color: C.sub });
  spot(p, hot, key, x + 4, y - 8, w - 8, 56, title);
}

// ---------------------------------------------------------------------------
// 01 — Beranda (dashboard)
// ---------------------------------------------------------------------------
export function dashboard(p, state = initState(), o = {}) {
  const hot = o.hot || null;
  const sk = skinOf(o.dark);
  const lang = o.lang || 'id';
  const T = STR[lang];
  const circles = o.circles !== false;
  statusBar(p, sk);
  text(p, T.homeTitle, 24, 64, { family: FONT_D, size: 27, weight: 700, color: sk.ink, letterSpacing: '-0.5px' });
  icon(p, 'search', 338, 66.5, 28, { color: sk.ink, weight: 1.9 });

  const items = homeItems(state, lang);
  if (circles) circleRow(p, items, hot, { skin: sk, lang });

  // Baris lingkaran bisa disembunyikan dari Pengaturan → daftar naik mengisi ruang
  const total = unreadTotal(state, lang);
  const secY = circles ? 242 : 122;
  const listY = circles ? 272 : 152;
  text(p, T.section, 24, secY, { family: FONT_D, size: 16.5, weight: 650, color: sk.ink });
  const label = T.newCount(total);
  countPill(p, label, 24 + (HOME_SEC_W[lang] || 103) + 13, secY - 1, { w: Math.round(label.length * 5.6 + 24), skin: sk });
  dots(p, 350, secY + 10, { d: 4.4, gap: 7, color: sk.ink });
  spot(p, hot, 'dots', 326, secY - 6, 46, 34, 'Menu');

  const ROW_H = 80;
  items.forEach((it, i) => {
    const top = listY + i * ROW_H;
    const ref = listRow(p, it, top, { skin: sk, lang });
    if (hot) hot[it.type === 'account' ? `r_${it.acc.id}` : `r_grp_${it.group.id}`] = ref;
  });

  rect(p, { x: 0, y: 676, w: 390, h: 94, grad: [`${sk.bg}00`, `${sk.bg}FF`], name: 'Fade Bawah' });
  rect(p, { x: 0, y: 764, w: 390, h: 80, fill: sk.bg, name: 'Bottom Bar BG' });
  if (o.toast) toast(p, o.toast.text, { action: o.toast.action, hot, hotKey: 'undo', y: 716, tw: o.toast.tw, skin: sk });
  bottomNav(p, 'home', hot, { skin: sk, lang });
  return hot;
}

// ---------------------------------------------------------------------------
// 02 — Tambah Akun (bottom sheet)
// ---------------------------------------------------------------------------
export const SHEET_ADD_Y = 484, SHEET_ADD_H = 272;

export function sheetTambah(p, state = initState(), o = {}) {
  const hot = o.hot || null;
  dashboard(p, state, {});
  sheetOverlay(p);
  const sheet = frame(p, {
    x: 20, y: SHEET_ADD_Y, w: 350, h: SHEET_ADD_H, r: 30, fill: '#FFFFFF', name: 'Sheet · Tambah Akun',
    effects: [sh('#0000001F', 24, 60)],
  });
  const rows = [
    { key: 'login', icon: 'log-in', title: 'Login Akun Muse', sub: 'Masuk dengan akun Meta di situs resmi' },
    { key: 'profil', icon: 'user-plus', title: 'Profil Kosong', sub: 'Siapkan nama & warna dulu, login nanti' },
    { key: 'buatGrup', icon: 'users', title: 'Buat Grup', sub: 'Kumpulkan beberapa akun dalam satu grup' },
    { key: 'panduan', icon: 'book-open', title: 'Panduan Login', sub: 'Cara aman masuk ke akun Muse' },
  ];
  rows.forEach((r, i) => {
    const ry = 24 + i * 62;
    icon(sheet, r.icon, 24, ry + 1, 26, { color: C.ink, weight: 1.8 });
    text(sheet, r.title, 66, ry, { family: FONT_D, size: 15.5, weight: 650, color: C.ink });
    text(sheet, r.sub, 66, ry + 22, { family: FONT_B, size: 12, weight: 400, color: C.sub });
    spot(p, hot, r.key, 28, SHEET_ADD_Y + ry - 7, 334, 56, r.title);
  });
  batalPill(p, hot);
  homeIndicator(p);
  return hot;
}

// ---------------------------------------------------------------------------
// Sheet · Aksi Akun & Pesan (menu ⋯)
// ---------------------------------------------------------------------------
export const SHEET_MENU_Y = 612, SHEET_MENU_H = 144;

export function sheetMenu(p, state = initState(), o = {}) {
  const hot = o.hot || null;
  dashboard(p, state, {});
  sheetOverlay(p);
  frame(p, { x: 20, y: SHEET_MENU_Y, w: 350, h: SHEET_MENU_H, r: 30, fill: '#FFFFFF', name: 'Sheet · Menu Akun & Pesan', effects: [sh('#0000001F', 24, 60)] });
  optionRow(p, hot, 'buatGrup', 48, SHEET_MENU_Y + 22, 310, 'users', 'Buat Grup', 'Kumpulkan beberapa akun dalam satu grup');
  optionRow(p, hot, 'tandai', 48, SHEET_MENU_Y + 84, 310, 'square-check', 'Tandai Akun', 'Hapus, sematkan, atau pindah ke grup');
  batalPill(p, hot);
  homeIndicator(p);
  return hot;
}

// ---------------------------------------------------------------------------
// 03 — Buat Profil (form) — also used for "Anggota Baru" inside a group
// ---------------------------------------------------------------------------
const CURSOR_W = { Studio: 47, Konten: 52, Video: 43, Kerja: 38, Kreatif: 49 };

export function profileForm(p, o = {}) {
  const hot = o.hot || null;
  const name = o.name || 'Studio';
  const letter = o.letter || name[0].toUpperCase();
  const grad = o.grad || 'indigo';
  const title = o.title || 'Profil Muse Baru';
  const sub = o.sub || 'Beri nama dan warna agar mudah dikenali. Login hanya sekali, di situs resmi Muse.';
  const cta = o.cta || 'Buat Profil & Lanjut Login';
  statusBar(p);
  backButton(p, 20, 62, 40, hot);
  text(p, 'Langkah 1 dari 2', 246, 75, { width: 120, align: 'right', family: FONT_B, size: 11, weight: 500, color: C.faint });

  text(p, title, 24, 122, { family: FONT_D, size: 27, weight: 700, color: C.ink, letterSpacing: '-0.4px' });
  text(p, sub, 24, 162, { width: 330, family: FONT_B, size: 13, weight: 400, color: C.sub, lineHeight: '155%' });

  // Avatar preview
  ellipse(p, { x: 151, y: 226, w: 88, h: 88, grad: GRADS[grad], name: 'Pratinjau Avatar', effects: [sh('#4F55F545', 16, 30)] });
  monogram(p, letter, 34, 195, 270);

  // Colour swatches
  const swatches = ['indigo', 'coral', 'teal', 'violet', 'gold', 'slate'];
  const swD = 32, swGap = 14, total = swatches.length * swD + (swatches.length - 1) * swGap;
  const swX0 = (390 - total) / 2, swY = 342;
  swatches.forEach((g, i) => {
    const cx = swX0 + i * (swD + swGap) + swD / 2, cy = swY + swD / 2;
    ellipse(p, { x: cx - swD / 2, y: cy - swD / 2, w: swD, h: swD, grad: GRADS[g], name: `Warna · ${g}` });
    if (g === grad) {
      ellipse(p, { x: cx - swD / 2 - 5, y: cy - swD / 2 - 5, w: swD + 10, h: swD + 10, fill: 'none', stroke: C.ink, sw: 1.8, name: 'Warna terpilih' });
      icon(p, 'check', cx - 8, cy - 8, 16, { color: '#FFFFFF', weight: 3 });
    }
  });

  // Field 1 — Nama profil
  text(p, 'Nama profil', 24, 398, { family: FONT_B, size: 12, weight: 600, color: C.ink2 });
  const f1 = frame(p, { x: 24, y: 418, w: 342, h: 56, r: 18, fill: '#FFFFFF', stroke: C.line, sw: 1, name: 'Input · Nama profil', effects: [sh('#0000000A', 6, 18)] });
  // Teks & kursor sama-sama berpusat di y = 28 (tengah input 56 px): teks 19..37, kursor 18..38
  text(f1, name, 18, 19, { family: FONT_B, size: 15, weight: 600, color: C.ink });
  rect(f1, { x: 18 + (CURSOR_W[name] || 46) + 5, y: 18, w: 2, h: 20, r: 1, fill: C.ink, name: 'Kursor' });
  text(p, 'Nama ini hanya tersimpan di perangkatmu.', 26, 482, { family: FONT_B, size: 11, weight: 400, color: C.faint });

  // Field 2 — Label akun
  text(p, 'Label akun (opsional)', 24, 512, { family: FONT_B, size: 12, weight: 600, color: C.ink2 });
  const f2 = frame(p, { x: 24, y: 532, w: 342, h: 56, r: 18, fill: '#FFFFFF', stroke: C.line, sw: 1, name: 'Input · Label akun', effects: [sh('#0000000A', 6, 18)] });
  text(f2, 'contoh: kerja@email.com', 18, 19, { family: FONT_B, size: 14.5, weight: 400, color: '#A6A6AB' });
  text(p, 'Sekadar pengingat untukmu, bukan untuk login.', 26, 596, { family: FONT_B, size: 11, weight: 400, color: C.faint });

  // Info card
  const info = frame(p, { x: 24, y: 632, w: 342, h: 92, r: 22, fill: '#FFFFFF', stroke: C.line, sw: 1, name: 'Kartu · Login aman', effects: [sh('#0000000A', 8, 24)] });
  ellipse(info, { x: 16, y: 20, w: 40, h: 40, fill: C.blueSoft, name: 'Ikon shield bg' });
  icon(info, 'shield-check', 26, 30, 20, { color: C.blueDeep, weight: 1.9 });
  text(info, 'Login aman di situs resmi', 68, 18, { family: FONT_D, size: 13.5, weight: 650, color: C.ink });
  text(info, 'Kamu akan diarahkan ke muse.ai. Aplikasi tidak menyimpan email atau kata sandimu.', 68, 39, {
    width: 258, family: FONT_B, size: 11.5, weight: 400, color: C.sub, lineHeight: '150%',
  });

  // CTA
  const ca = uid('cta');
  const ctaF = frame(p, { x: 24, y: 742, w: 342, h: 56, r: 28, fill: C.ink, name: 'CTA · Lanjut Login', alias: ca, effects: [sh('#00000030', 12, 26)] });
  text(ctaF, cta, 0, 18.5, { width: 342, align: 'center', family: FONT_D, size: 15.5, weight: 650, color: '#FFFFFF' });
  icon(ctaF, 'arrow-right', 287, 19, 18, { color: '#FFFFFF', weight: 2.2 });
  if (hot) hot.cta = { $ref: ca };
  text(p, 'Kamu bisa mengubah nama & warna kapan saja.', 0, 808, { width: 390, align: 'center', family: FONT_B, size: 10.5, weight: 400, color: C.faint });
  homeIndicator(p);
  return hot;
}

// ---------------------------------------------------------------------------
// Login resmi Muse (in-app browser mock)
// ---------------------------------------------------------------------------
export function loginBrowser(p, o = {}) {
  const hot = o.hot || null;
  statusBar(p);
  backButton(p, 20, 60, 36, hot, { size: 20 });
  frame(p, { x: 64, y: 61, w: 252, h: 34, r: 17, fill: '#F1F1ED', name: 'URL bar' });
  icon(p, 'lock', 77, 72, 12, { color: C.sub, weight: 2.2 });
  text(p, 'muse.ai/login', 95, 69.5, { family: FONT_B, size: 12, weight: 500, color: C.ink2 });
  icon(p, 'refresh-cw', 338, 68, 20, { color: '#8E8E93', weight: 2 });
  hline(p, 0, 108, 390, C.line);

  ellipse(p, { x: 163, y: 138, w: 64, h: 64, grad: GRADS.indigo, name: 'Logo Muse', effects: [sh('#4F55F53D', 12, 26)] });
  monogram(p, 'M', 26, 195, 170);
  text(p, 'Masuk ke Muse', 24, 216, { width: 342, align: 'center', family: FONT_D, size: 24, weight: 700, color: C.ink });
  text(p, 'Gunakan akun Meta Anda untuk melanjutkan.', 24, 250, { width: 342, align: 'center', family: FONT_B, size: 12.5, weight: 400, color: C.sub });

  text(p, 'Email atau nomor ponsel', 24, 298, { family: FONT_B, size: 11.5, weight: 600, color: C.ink2 });
  const f1 = frame(p, { x: 24, y: 316, w: 342, h: 52, r: 16, fill: '#FFFFFF', stroke: C.line, sw: 1, name: 'Input · Email', effects: [sh('#0000000A', 6, 16)] });
  text(f1, 'nama@email.com', 16, 17.5, { family: FONT_B, size: 14, weight: 400, color: '#A6A6AB' });
  text(p, 'Kata sandi', 24, 384, { family: FONT_B, size: 11.5, weight: 600, color: C.ink2 });
  const f2 = frame(p, { x: 24, y: 402, w: 342, h: 52, r: 16, fill: '#FFFFFF', stroke: C.line, sw: 1, name: 'Input · Kata sandi', effects: [sh('#0000000A', 6, 16)] });
  text(f2, '••••••••••', 16, 16.5, { family: FONT_B, size: 16, weight: 600, color: '#A6A6AB' });

  const ma = uid('masuk');
  const btn = frame(p, { x: 24, y: 478, w: 342, h: 54, r: 27, fill: C.ink, name: 'Tombol · Masuk', alias: ma, effects: [sh('#00000030', 12, 26)] });
  text(btn, 'Masuk', 0, 17.5, { width: 342, align: 'center', family: FONT_D, size: 15.5, weight: 650, color: '#FFFFFF' });
  if (hot) hot.masuk = { $ref: ma };

  icon(p, 'lock', 51, 554, 13, { color: C.faint, weight: 2.1 });
  text(p, 'Koneksi aman ke muse.ai. Aplikasi tidak melihat atau menyimpan kata sandimu.', 68, 551, {
    width: 262, family: FONT_B, size: 11, weight: 400, color: C.sub, lineHeight: '155%',
  });
  homeIndicator(p);
  return hot;
}

// ---------------------------------------------------------------------------
// 04 — Izin & Chat (Kerja) — variants: pending | ok | no
// ---------------------------------------------------------------------------
export function chatScreen(p, a, o = {}) {
  const hot = o.hot || null;
  const variant = o.variant || 'pending';
  const pending = variant === 'pending';
  statusBar(p);
  backButton(p, 20, 60, 38, hot, { size: 22 });
  if (pending) {
    avatar(p, a, 73, 60, 40, { ring: 3, ringBg: C.bg });
  } else {
    avatar(p, a, 70, 57, 46, { ring: false });
  }
  text(p, a.name, 126, 58, { family: FONT_D, size: 16.5, weight: 700, color: C.ink });
  ellipse(p, { x: 127, y: 87, w: 6, h: 6, fill: C.green, name: 'Status dot' });
  text(p, 'Sesi aktif · muse.ai', 138, 82, { family: FONT_B, size: 11, weight: 500, color: C.sub });
  const cw = 20 + Math.round(o.tokenW || 53) + 8;
  tokenChip(p, a.tokens, 330 - cw, 64);
  dots(p, 351, 73.5, { d: 4.4, gap: 7 });
  hline(p, 24, 114, 342, C.line);

  frame(p, { x: 136, y: 130, w: 118, h: 24, r: 12, fill: '#F0F0EC', name: 'Chip tanggal' });
  text(p, 'Hari ini · 09.38', 136, 134.4, { width: 118, align: 'center', family: FONT_B, size: 10.5, weight: 500, color: C.sub });

  const bub = frame(p, { x: 78, y: 168, w: 288, h: 66, r: [20, 20, 6, 20], fill: C.ink, name: 'Bubble · Pengguna' });
  text(bub, 'Tolong kirim email ke Rani soal revisi desain besok pagi.', 16, 12, {
    width: 256, family: FONT_B, size: 13.5, weight: 450, color: '#FFFFFF', lineHeight: '150%',
  });

  ellipse(p, { x: 24, y: 252, w: 22, h: 22, grad: GRADS.indigo, name: 'Avatar Muse mini' });
  monogram(p, 'M', 9, 35, 263);
  text(p, 'Muse', 54, 253, { family: FONT_D, size: 12, weight: 700, color: C.ink });
  text(p, '09.41', 88, 254, { family: FONT_B, size: 10.5, weight: 500, color: C.faint });

  const detailRows = (parent, py) => {
    const rows = [
      ['Tindakan', 'Mengirim email'],
      ['Kepada', 'rani@studio.id'],
      ['Subjek', 'Revisi desain — besok pagi'],
      ['Isi', '"Halo Rani, berikut catatan revisi…"'],
    ];
    rows.forEach(([k, v], i) => {
      const ry = py + 14 + i * 34;
      text(parent, k, 14, ry, { family: FONT_B, size: 10.5, weight: 500, color: C.faint });
      text(parent, v, 86, ry - 1.5, { family: FONT_B, size: 12.5, weight: i === 0 ? 650 : 500, color: i === 3 ? C.sub : C.ink });
      if (i < rows.length - 1) hline(parent, 14, ry + 25, 278, '#EAEAE5');
    });
  };

  if (pending) {
    const card = frame(p, { x: 24, y: 284, w: 342, h: 336, r: 26, fill: '#FFFFFF', name: 'Kartu · Permintaan Izin', effects: [sh('#00000012', 14, 36)] });
    ellipse(card, { x: 18, y: 18, w: 38, h: 38, fill: C.amberSoft, name: 'Ikon izin bg' });
    icon(card, 'hand', 28, 28, 19, { color: C.amberInk, weight: 1.9 });
    text(card, 'Muse meminta izin', 66, 18, { family: FONT_D, size: 14.5, weight: 700, color: C.ink });
    text(card, 'Butuh persetujuanmu sebelum lanjut', 66, 38.5, { family: FONT_B, size: 11, weight: 400, color: C.sub });
    text(card, '09.41', 272, 20, { width: 52, align: 'right', family: FONT_B, size: 10.5, weight: 500, color: C.faint });
    const panel = frame(card, { x: 18, y: 74, w: 306, h: 154, r: 18, fill: '#F7F7F4', name: 'Detail aksi' });
    detailRows(panel, 0);
    icon(card, 'lock', 19, 242, 15, { color: C.faint, weight: 2 });
    text(card, 'Muse hanya mengirim setelah kamu izinkan.', 38, 242, { family: FONT_B, size: 11, weight: 400, color: C.sub });
    const na = uid('tolak');
    const btnNo = frame(card, { x: 18, y: 270, w: 148, h: 48, r: 24, fill: '#FFFFFF', stroke: C.line2, sw: 1, name: 'Tombol · Tolak', alias: na });
    text(btnNo, 'Tolak', 0, 15, { width: 148, align: 'center', family: FONT_D, size: 14, weight: 650, color: C.ink });
    const ya = uid('izinkan');
    const btnYes = frame(card, { x: 176, y: 270, w: 148, h: 48, r: 24, fill: C.ink, name: 'Tombol · Izinkan', alias: ya, effects: [sh('#00000030', 8, 20)] });
    text(btnYes, 'Izinkan', 0, 15, { width: 148, align: 'center', family: FONT_D, size: 14, weight: 650, color: '#FFFFFF' });
    if (hot) { hot.tolak = { $ref: na }; hot.izinkan = { $ref: ya }; }

    const fup = frame(p, { x: 24, y: 638, w: 290, h: 58, r: [20, 20, 20, 6], fill: '#FFFFFF', stroke: C.line, sw: 1, name: 'Bubble · Muse', effects: [sh('#0000000A', 8, 22)] });
    text(fup, 'Aku tunggu izinmu dulu, ya. Setelah diizinkan, email langsung terkirim.', 14, 11, {
      width: 262, family: FONT_B, size: 12.5, weight: 400, color: C.ink, lineHeight: '150%',
    });
  } else {
    const ok = variant === 'ok';
    const card = frame(p, { x: 24, y: 284, w: 342, h: 208, r: 26, fill: '#FFFFFF', name: 'Kartu · Hasil Izin', effects: [sh('#00000012', 14, 36)] });
    ellipse(card, { x: 18, y: 18, w: 38, h: 38, fill: ok ? '#E4F4EA' : C.amberSoft, name: 'Ikon hasil bg' });
    icon(card, ok ? 'shield-check' : 'x', 27.5, 27.5, 19, { color: ok ? '#1B8A50' : C.amberInk, weight: ok ? 2 : 2.4 });
    text(card, ok ? 'Izin diberikan' : 'Izin ditolak', 66, 18, { family: FONT_D, size: 14.5, weight: 700, color: C.ink });
    text(card, ok ? 'Email terkirim ke rani@studio.id' : 'Muse tidak mengirim email ini', 66, 38.5, { family: FONT_B, size: 11, weight: 400, color: C.sub });
    text(card, '09.42', 272, 20, { width: 52, align: 'right', family: FONT_B, size: 10.5, weight: 500, color: C.faint });
    const panel = frame(card, { x: 18, y: 70, w: 306, h: 84, r: 18, fill: '#F7F7F4', name: 'Detail aksi' });
    [['Tindakan', ok ? 'Mengirim email' : 'Tidak ada aksi'], ['Kepada', 'rani@studio.id']].forEach(([k, v], i) => {
      const ry = 15 + i * 34;
      text(panel, k, 14, ry, { family: FONT_B, size: 10.5, weight: 500, color: C.faint });
      text(panel, v, 86, ry - 1.5, { family: FONT_B, size: 12.5, weight: i === 0 ? 650 : 500, color: C.ink });
      if (i === 0) hline(panel, 14, ry + 25, 278, '#EAEAE5');
    });
    icon(card, 'lock', 19, 172, 15, { color: C.faint, weight: 2 });
    text(card, ok ? 'Kamu bisa menarik izin ini kapan saja lewat chat.' : 'Muse tidak akan mengulang aksi ini tanpa izin baru.', 38, 172, {
      family: FONT_B, size: 11, weight: 400, color: C.sub,
    });
    const by = 508;
    const fup = frame(p, { x: 24, y: by, w: 290, h: 58, r: [20, 20, 20, 6], fill: '#FFFFFF', stroke: C.line, sw: 1, name: 'Bubble · Muse', effects: [sh('#0000000A', 8, 22)] });
    text(fup, ok ? 'Email sudah terkirim ke rani@studio.id. Ada lagi yang bisa kubantu?' : 'Baik, email tidak jadi kukirim. Kalau berubah pikiran, bilang saja.', 14, 11, {
      width: 262, family: FONT_B, size: 12.5, weight: 400, color: C.ink, lineHeight: '150%',
    });
    if (ok) {
      const u2 = frame(p, { x: 226, y: by + 74, w: 140, h: 40, r: [20, 20, 6, 20], fill: C.ink, name: 'Bubble · Pengguna 2' });
      text(u2, 'Sip, makasih!', 16, 9.5, { family: FONT_B, size: 13.5, weight: 450, color: '#FFFFFF' });
    }
  }

  // Composer
  const comp = frame(p, { x: 20, y: 754, w: 350, h: 52, r: 26, fill: '#FFFFFF', stroke: C.line, sw: 1, name: 'Composer', effects: [sh('#00000010', 8, 24)] });
  text(comp, 'Tulis pesan ke Muse…', 20, 17, { family: FONT_B, size: 13, weight: 400, color: C.faint });
  icon(comp, 'mic', 276, 16, 20, { color: C.sub, weight: 1.9 });
  ellipse(comp, { x: 304, y: 8, w: 36, h: 36, fill: C.ink, name: 'Tombol Kirim' });
  icon(comp, 'arrow-up', 312, 16, 20, { color: '#FFFFFF', weight: 2.3 });
  homeIndicator(p);
  return hot;
}

// ---------------------------------------------------------------------------
// 05 — Pengaturan
// ---------------------------------------------------------------------------
export function settings(p, o = {}) {
  const hot = o.hot || null;
  const sk = skinOf(o.dark);
  const dark = !!o.dark;
  const lang = o.lang || 'id';
  const T = STR[lang];
  const circles = o.circles !== false;
  statusBar(p, sk);
  text(p, T.settingsTitle, 24, 60, { family: FONT_D, size: 27, weight: 700, color: sk.ink, letterSpacing: '-0.4px' });

  // Update banner (ringkas, tinggi 90)
  const up = frame(p, {
    x: 24, y: 102, w: 342, h: 90, r: 23, grad: sk.updateGrad, stroke: sk.updateEdge || undefined, sw: 1, clip: true,
    name: 'Kartu · Pembaruan Online', effects: [sh(dark ? '#00000066' : '#00000030', 16, 36)],
  });
  ellipse(up, { x: 254, y: -60, w: 154, h: 154, fill: '#FFFFFF12', name: 'Dekorasi 1' });
  ellipse(up, { x: 292, y: 8, w: 64, h: 64, fill: '#FFFFFF10', name: 'Dekorasi 2' });
  ellipse(up, { x: 18.5, y: 17, w: 5.6, h: 5.6, fill: sk.updateDot, name: 'Dot' });
  text(up, T.updateEyebrow, 31, 12.4, { family: FONT_B, size: 9.8, weight: 650, color: sk.updateEyebrow, letterSpacing: '1px' });
  text(up, T.updateTitle, 18, 29.5, { family: FONT_D, size: 19, weight: 700, color: '#FFFFFF' });
  text(up, T.updateDesc, 18, 59, { family: FONT_B, size: 11.5, weight: 400, color: sk.updateSub });
  // Kolom aksi kanan: pil Unduh sejajar blok eyebrow+judul, "Nanti" di baris deskripsi
  const bw = 10 + 14 + 4 + T.downloadW + 12;
  const upd = frame(up, { x: 342 - 18 - bw, y: 17, w: bw, h: 32, r: 16, fill: '#FFFFFF', name: `Tombol · ${T.download}` });
  icon(upd, 'download', 10, 9, 14, { color: '#0A0A0B', weight: 2.2 });
  text(upd, T.download, 28, 8, { family: FONT_D, size: 12.5, weight: 700, color: '#0A0A0B' });
  text(up, T.later, 278, 58.5, { width: 46, align: 'right', family: FONT_B, size: 12, weight: 550, color: sk.updateSub });

  // Daftar section: label 11,5 / 650 + kartu baris 48 px
  const ROW = 48;
  const section = (y, label) => text(p, label, 28, y, { family: FONT_B, size: 11.5, weight: 650, color: sk.faint, letterSpacing: '0.6px' });
  const card = (y, n, name) => frame(p, {
    x: 24, y, w: 342, h: n * ROW, r: 22, fill: sk.card, stroke: sk.line, sw: 1, name,
    effects: dark ? [] : [sh('#00000008', 8, 22)],
  });
  const row = (c, top, title, sub, opt = {}) => {
    if (top > 0) hline(c, 18, top - 0.5, 306, sk.line);
    text(c, title, 18, top + 7, { family: FONT_B, size: 14.5, weight: 600, color: sk.ink });
    text(c, sub, 18, top + 26, { family: FONT_B, size: 11.5, weight: 400, color: sk.sub });
    if (opt.chev) icon(c, 'chevron-right', 313, top + 15, 18, { color: sk.faint, weight: 2.1 });
    if (opt.value) text(c, opt.value, 130, top + 15.5, { width: 174, align: 'right', family: FONT_B, size: 12.5, weight: 500, color: sk.sub });
    if (opt.switch != null) switchCtl(c, 284, top + 11, opt.switch, sk, `Toggle · ${title}`);
  };

  // Tampilan (baru): baris lingkaran Beranda · tema gelap · bahasa
  section(204, T.secAppearance);
  const c0 = card(224, 3, 'Kartu · Tampilan');
  row(c0, 0, T.rowCircles, T.rowCirclesSub, { switch: circles });
  spot(p, hot, 'circles', 24, 224, 342, ROW, T.rowCircles);
  row(c0, ROW, T.rowTheme, T.rowThemeSub, { switch: dark });
  spot(p, hot, 'theme', 24, 272, 342, ROW, T.rowTheme);
  row(c0, 2 * ROW, T.rowLang, T.rowLangSub, { value: T.langName, chev: true });
  spot(p, hot, 'lang', 24, 320, 342, ROW, T.rowLang);

  section(376, T.secSecurity);
  const c1 = card(396, 2, 'Kartu · Keamanan');
  row(c1, 0, T.rowLock, T.rowLockSub, { switch: true });
  row(c1, ROW, T.rowAutoLock, T.rowAutoLockSub, { chev: true });

  section(500, T.secAccount);
  const c2 = card(520, 2, 'Kartu · Akun');
  row(c2, 0, T.rowManage, T.rowManageSub, { chev: true });
  spot(p, hot, 'kelola', 24, 520, 342, ROW, T.rowManage);
  row(c2, ROW, T.rowCache, T.rowCacheSub, { chev: true });

  section(624, T.secApp);
  const c3 = card(644, 2, 'Kartu · Aplikasi');
  row(c3, 0, T.rowCheckUpdate, T.rowCheckUpdateSub, { chev: true });
  row(c3, ROW, T.rowAbout, T.rowAboutSub, { chev: true });

  rect(p, { x: 0, y: 764, w: 390, h: 80, fill: sk.bg, name: 'Bottom Bar BG' });
  bottomNav(p, 'settings', hot, { skin: sk, lang });
  return hot;
}

// ---------------------------------------------------------------------------
// Sheet · Bahasa (Indonesia / English) — di atas Pengaturan dengan tema & bahasa yang sama
// ---------------------------------------------------------------------------
export const SHEET_LANG_Y = 544, SHEET_LANG_H = 212;

export function sheetLanguage(p, o = {}) {
  const hot = o.hot || null;
  const sk = skinOf(o.dark);
  const lang = o.lang || 'id';
  const T = STR[lang];
  const bg = o.bgFn || ((q) => settings(q, { dark: !!o.dark, lang, circles: o.circles !== false }));
  bg(p);
  sheetOverlay(p, { fill: sk.overlay });
  const SY = SHEET_LANG_Y;
  frame(p, {
    x: 20, y: SY, w: 350, h: SHEET_LANG_H, r: 30, fill: sk.sheet, stroke: sk.sheetEdge || undefined, sw: 1,
    name: 'Sheet · Bahasa', effects: [sh(sk.sheetShadow, 24, 60)],
  });
  text(p, T.langTitle, 44, SY + 20, { family: FONT_D, size: 16.5, weight: 700, color: sk.ink });
  text(p, T.langSub, 44, SY + 44, { family: FONT_B, size: 11.5, weight: 400, color: sk.sub });
  [{ code: 'id', name: 'Indonesia' }, { code: 'en', name: 'English' }].forEach((op, i) => {
    const ry = SY + 70 + i * 64;
    const sel = lang === op.code;
    const a = uid('langopt');
    const row = frame(p, {
      x: 44, y: ry, w: 302, h: 54, r: 18, fill: sel ? sk.optionSel : sk.option, stroke: sel ? sk.optionSelEdge : undefined, sw: 1,
      alias: a, name: `Opsi · ${op.name}`,
    });
    text(row, op.name, 20, 17.5, { family: FONT_D, size: 15.5, weight: 650, color: sk.ink });
    const cx = 302 - 29, cy = 27;
    if (sel) {
      ellipse(row, { x: cx - 12, y: cy - 12, w: 24, h: 24, fill: sk.ink, name: 'Terpilih' });
      icon(row, 'check', cx - 7, cy - 7, 14, { color: sk.bg, weight: 3 });
    } else {
      ellipse(row, { x: cx - 12, y: cy - 12, w: 24, h: 24, fill: 'none', stroke: sk.selectRing, sw: 1.6, name: 'Pilih' });
    }
    if (hot) hot[`opt_${op.code}`] = { $ref: a };
  });
  batalPill(p, hot, { skin: sk, label: T.batal });
  homeIndicator(p, false, sk.homeDot);
  return hot;
}

// ---------------------------------------------------------------------------
// 06 — Halaman Grup
//   g: groupInfo(state, rawGroup) — { name, members:[acc], tokens, unread, kind, preview, time }
// ---------------------------------------------------------------------------
export function groupPage(p, g, o = {}) {
  const hot = o.hot || null;
  statusBar(p);
  backButton(p, 20, 62, 38, hot, { size: 22 });
  groupAvatar(p, g.members, 68, 58, 46);
  text(p, g.name, 124, 53, { family: FONT_D, size: 17, weight: 700, color: C.ink });
  text(p, `Grup · ${g.members.length} akun · ${fmtTokens(g.tokens)} token`, 124, 79, { family: FONT_B, size: 11, weight: 500, color: C.sub });
  dots(p, 351, 74, { d: 4.4, gap: 7 });
  spot(p, hot, 'dots', 328, 56, 46, 36, 'Opsi grup');
  hline(p, 24, 114, 342, C.line);

  // Rule hint
  frame(p, { x: 24, y: 126, w: 342, h: 38, r: 14, fill: '#F1F1ED', name: 'Info grup' });
  icon(p, 'users', 36, 137.5, 15, { color: C.sub, weight: 2.1 });
  text(p, 'Anggota grup tidak muncul di Beranda.', 58, 137.5, { family: FONT_B, size: 11.5, weight: 500, color: C.sub });

  // Section header + Tambah Anggota
  text(p, 'Anggota', 24, 180, { family: FONT_D, size: 16.5, weight: 650, color: C.ink });
  tag(p, 98, 181, `${g.members.length} akun`, { icon: 'users', iconSize: 10 });
  const ta = uid('tambah');
  const btn = frame(p, { x: 220, y: 175, w: 146, h: 34, r: 17, fill: C.ink, name: 'Tombol · Tambah Anggota', alias: ta, effects: [sh('#00000026', 6, 16)] });
  icon(btn, 'user-plus', 13, 9.5, 15, { color: '#FFFFFF', weight: 2.2 });
  text(btn, 'Tambah Anggota', 33, 8.8, { family: FONT_D, size: 12.5, weight: 650, color: '#FFFFFF' });
  if (hot) hot.tambah = { $ref: ta };

  // Member rows
  const Y0 = 218, ROW_H = 80;
  g.members.forEach((m, i) => {
    const isNew = !!(o.newIds && o.newIds.includes(m.id));
    const ref = listRow(p, { type: 'account', acc: isNew ? { ...m, isNew: true } : m }, Y0 + i * ROW_H, {});
    if (hot) hot[`member_${m.id}`] = ref;
  });

  // Token summary
  const ty = Y0 + g.members.length * ROW_H + 6;
  const tc = frame(p, { x: 24, y: ty, w: 342, h: 86, r: 24, fill: '#FFFFFF', stroke: C.line, sw: 1, name: 'Kartu · Total token', effects: [sh('#00000008', 8, 22)] });
  ellipse(tc, { x: 18, y: 23, w: 40, h: 40, fill: '#F1F1ED', name: 'Ikon token bg' });
  icon(tc, 'zap', 28.5, 33, 19, { color: C.ink, weight: 2 });
  text(tc, 'Total sisa token', 72, 19, { family: FONT_B, size: 12, weight: 500, color: C.sub });
  text(tc, `${fmtTokens(g.tokens)} token`, 72, 37, { family: FONT_D, size: 21, weight: 700, color: C.ink });
  text(tc, `dari ${g.members.length} akun`, 242, 43, { width: 82, align: 'right', family: FONT_B, size: 11, weight: 500, color: C.faint });

  if (o.toast) toast(p, o.toast.text, { action: o.toast.action, hot, hotKey: 'undo', y: 772 });
  homeIndicator(p);
  return hot;
}

// ---------------------------------------------------------------------------
// Sheet · Tambah Anggota (two options)
// ---------------------------------------------------------------------------
export const SHEET_MEMBER_Y = 556, SHEET_MEMBER_H = 198;

export function sheetAddMember(p, g, o = {}) {
  const hot = o.hot || null;
  if (o.bgFn) o.bgFn(p);
  else groupPage(p, g, {});
  sheetOverlay(p);
  frame(p, {
    x: 20, y: SHEET_MEMBER_Y, w: 350, h: SHEET_MEMBER_H, r: 30, fill: '#FFFFFF', name: 'Sheet · Tambah Anggota',
    effects: [sh('#0000001F', 24, 60)],
  });
  text(p, 'Tambah Anggota', 44, SHEET_MEMBER_Y + 20, { family: FONT_D, size: 16.5, weight: 700, color: C.ink });
  text(p, o.sub || `Untuk grup ${g.name}`, 44, SHEET_MEMBER_Y + 44, { family: FONT_B, size: 11.5, weight: 400, color: C.sub });
  optionRow(p, hot, 'pilih', 44, SHEET_MEMBER_Y + 70, 318, 'users', 'Pilih Akun yang Ada', 'Pindahkan akun dari Beranda ke grup ini');
  optionRow(p, hot, 'baru', 44, SHEET_MEMBER_Y + 132, 318, 'user-plus', 'Buat Akun Baru (Login)', 'Login akun Muse baru di dalam grup');
  batalPill(p, hot);
  homeIndicator(p);
  return hot;
}

// ---------------------------------------------------------------------------
// Sheet · Opsi Grup (⋯) — Tambah Anggota / Hapus Grup
// ---------------------------------------------------------------------------
export const SHEET_GMENU_Y = 611, SHEET_GMENU_H = 145;

export function sheetGroupMenu(p, g, o = {}) {
  const hot = o.hot || null;
  groupPage(p, g, {});
  sheetOverlay(p);
  frame(p, { x: 20, y: SHEET_GMENU_Y, w: 350, h: SHEET_GMENU_H, r: 30, fill: '#FFFFFF', name: 'Sheet · Opsi Grup', effects: [sh('#0000001F', 24, 60)] });
  optionRow(p, hot, 'tambah', 48, SHEET_GMENU_Y + 22, 310, 'user-plus', 'Tambah Anggota', 'Pilih akun atau buat akun baru di grup ini');
  optionRow(p, hot, 'hapus', 48, SHEET_GMENU_Y + 84, 310, 'trash', 'Hapus Grup', 'Anggota tetap aman dan kembali ke Beranda', { color: C.redDeep, tile: C.redSoft });
  batalPill(p, hot);
  homeIndicator(p);
  return hot;
}

// ---------------------------------------------------------------------------
// Pilih Akun (multi-select, full screen)
// ---------------------------------------------------------------------------
export function pickScreen(p, o = {}) {
  const hot = o.hot || null;
  const candidates = o.candidates || []; // [acc]
  const selected = new Set(o.selected || []);
  statusBar(p);
  backButton(p, 20, 62, 40, hot);
  text(p, o.title || 'Pilih Akun', 24, 116, { family: FONT_D, size: 27, weight: 700, color: C.ink, letterSpacing: '-0.4px' });
  text(p, o.sub || '', 24, 156, { family: FONT_B, size: 13, weight: 400, color: C.sub });

  const Y0 = 194, ROW_H = 74;
  candidates.forEach((a, i) => {
    const top = Y0 + i * ROW_H;
    const sel = selected.has(a.id);
    const alias = uid('pick');
    const row = frame(p, { x: 0, y: top, w: 390, h: ROW_H, fill: 'none', alias, name: `Pilih · ${a.name}` });
    if (sel) rect(row, { x: 12, y: 2, w: 366, h: 70, r: 20, fill: '#FFFFFF', stroke: '#E2E2DE', sw: 1, name: 'Latar terpilih' });
    avatar(row, a, 24, 16, 42, { ring: 2, ringBg: C.bg });
    text(row, a.name, 80, 11, { family: FONT_D, size: 15.5, weight: sel ? 700 : 600, color: C.ink });
    const cw = tokenChip(row, a.tokens, 80, 34);
    if (a.kind === 'permission') text(row, 'Minta izin', 80 + cw + 8, 39.2, { family: FONT_B, size: 10.5, weight: 650, color: C.amberInk });
    else if (a.kind === 'expired') text(row, 'Sesi berakhir', 80 + cw + 8, 39.2, { family: FONT_B, size: 10.5, weight: 650, color: '#B4484C' });
    const cx = 350, cy = 37;
    if (sel) {
      ellipse(row, { x: cx - 12, y: cy - 12, w: 24, h: 24, fill: C.ink, name: 'Terpilih' });
      icon(row, 'check', cx - 7, cy - 7, 14, { color: '#FFFFFF', weight: 3 });
    } else {
      ellipse(row, { x: cx - 12, y: cy - 12, w: 24, h: 24, fill: '#FFFFFF', stroke: '#C9C9C5', sw: 1.6, name: 'Pilih' });
    }
    if (hot) hot[`pick_${a.id}`] = { $ref: alias };
  });

  rect(p, { x: 0, y: 700, w: 390, h: 70, grad: ['#FAFAF900', '#FAFAF9FF'], name: 'Fade Bawah' });
  rect(p, { x: 0, y: 762, w: 390, h: 82, fill: C.bg, name: 'Bottom Bar BG' });
  const enabled = !!o.cta && selected.size > 0;
  const ca = uid('pickcta');
  const cta = frame(p, { x: 24, y: 760, w: 342, h: 52, r: 26, fill: enabled ? C.ink : '#E9E9E5', name: 'CTA · Tambahkan', alias: ca, effects: enabled ? [sh('#00000030', 12, 26)] : [] });
  text(cta, o.cta || 'Pilih akun dulu', 0, 16.5, { width: 342, align: 'center', family: FONT_D, size: 15.5, weight: 650, color: enabled ? '#FFFFFF' : '#A2A2A7' });
  if (enabled) icon(cta, 'arrow-right', 287, 17, 18, { color: '#FFFFFF', weight: 2.2 });
  if (hot && enabled) hot.cta = { $ref: ca };
  homeIndicator(p);
  return hot;
}

// ---------------------------------------------------------------------------
// 07 — Buat Grup (form) — members: [acc] (optional isNew flag)
// ---------------------------------------------------------------------------
const GRP_NAME_CURSOR = { 'Tim Riset': 68, 'Tim Keluarga': 96, 'Tim Konten': 83, 'Tim Studio': 78, 'Tim Kreatif': 80 };

export function createGroupForm(p, o = {}) {
  const hot = o.hot || null;
  const members = o.members || [];
  const name = o.name || '';
  const n = members.length;
  statusBar(p);
  backButton(p, 20, 62, 40, hot);
  text(p, 'Buat Grup', 24, 116, { family: FONT_D, size: 27, weight: 700, color: C.ink, letterSpacing: '-0.4px' });
  text(p, 'Kumpulkan beberapa akun Muse dalam satu grup. Anggota grup hanya terlihat di dalam grup, tidak di Beranda.', 24, 154, {
    width: 342, family: FONT_B, size: 13, weight: 400, color: C.sub, lineHeight: '155%',
  });

  // Group avatar preview
  if (n > 0) groupAvatar(p, members, 157, 212, 76);
  else {
    ellipse(p, { x: 157, y: 212, w: 76, h: 76, fill: 'none', stroke: '#C7C7C3', sw: 1.4, dash: [5, 5], name: 'Avatar grup kosong' });
    icon(p, 'users', 182, 237, 26, { color: '#A6A6AB', weight: 1.9 });
  }

  // Nama grup
  text(p, 'Nama grup', 24, 304, { family: FONT_B, size: 12, weight: 600, color: C.ink2 });
  const f1 = frame(p, { x: 24, y: 324, w: 342, h: 56, r: 18, fill: '#FFFFFF', stroke: C.line, sw: 1, name: 'Input · Nama grup', effects: [sh('#0000000A', 6, 18)] });
  if (name) {
    text(f1, name, 18, 19, { family: FONT_B, size: 15, weight: 600, color: C.ink });
    rect(f1, { x: 18 + (GRP_NAME_CURSOR[name] || 68) + 5, y: 18, w: 2, h: 20, r: 1, fill: C.ink, name: 'Kursor' });
  } else {
    text(f1, 'contoh: Tim Studio', 18, 19, { family: FONT_B, size: 14.5, weight: 400, color: '#A6A6AB' });
  }
  text(p, 'Nama grup hanya tersimpan di perangkatmu.', 26, 388, { family: FONT_B, size: 11, weight: 400, color: C.faint });

  // Anggota
  text(p, 'Anggota', 24, 424, { family: FONT_D, size: 16.5, weight: 650, color: C.ink });
  if (n > 0) tag(p, 98, 425, `${n} akun`, { icon: 'users', iconSize: 10 });

  const dashedBtn = (y, h, key) => {
    const a = uid('addmem');
    const f = frame(p, { x: 24, y, w: 342, h, r: h / 2, name: 'Tombol · Tambah Anggota', alias: a });
    rect(f, { x: 0, y: 0, w: 342, h, r: h / 2, fill: '#FFFFFF', stroke: '#C7C7C3', sw: 1.4, dash: [5, 5], name: 'Garis putus-putus' });
    const tw = 106, totalW = 16 + 6 + tw;
    const sx = (342 - totalW) / 2;
    icon(f, 'plus', sx, h / 2 - 8, 16, { color: C.ink, weight: 2.2 });
    text(f, 'Tambah Anggota', sx + 22, h / 2 - 8.5, { family: FONT_D, size: 13.5, weight: 650, color: C.ink });
    if (hot) hot[key || 'addMember'] = { $ref: a };
  };

  if (n === 0) {
    dashedBtn(460, 52, 'addMember');
    text(p, 'Belum ada anggota. Tambahkan minimal 1 akun agar grup bisa dibuat.', 24, 530, {
      width: 342, align: 'center', family: FONT_B, size: 11.5, weight: 400, color: C.faint, lineHeight: '160%',
    });
  } else {
    const cardH = 12 + n * 62;
    const card = frame(p, { x: 24, y: 460, w: 342, h: cardH, r: 22, fill: '#FFFFFF', stroke: C.line, sw: 1, name: 'Kartu · Anggota grup', effects: [sh('#0000000A', 8, 22)] });
    members.forEach((m, i) => {
      const ry = 6 + i * 62;
      if (i > 0) hline(card, 66, 6 + i * 62, 258, '#F0F0EC');
      avatar(card, m, 16, ry + 12, 38, { ring: 2, ringBg: '#FFFFFF' });
      text(card, m.name, 66, ry + 10, { family: FONT_D, size: 14.5, weight: 650, color: C.ink });
      if (m.isNew) tag(card, 66 + nameW(m.name, true) - 2, ry + 9.5, 'Baru', { bg: C.blueSoft, fg: C.blueDeep, tw: 21, icon: undefined });
      tokenChip(card, m.tokens, 66, ry + 31);
      ellipse(card, { x: 298, y: ry + 17, w: 28, h: 28, fill: '#F3F3EF', name: `Hapus ${m.name}` });
      icon(card, 'x', 305.5, ry + 24.5, 13, { color: C.sub, weight: 2.4 });
      spot(p, hot, `remove_${m.id}`, 318, 460 + ry + 13, 36, 36, `Hapus ${m.name}`);
    });
    dashedBtn(460 + cardH + 12, 48, 'addMember');
  }

  // CTA
  const enabled = n > 0;
  const ca = uid('grpcta');
  const label = enabled ? `Buat Grup · ${n} Akun` : 'Buat Grup';
  const cta = frame(p, { x: 24, y: 742, w: 342, h: 56, r: 28, fill: enabled ? C.ink : '#E9E9E5', name: 'CTA · Buat Grup', alias: ca, effects: enabled ? [sh('#00000030', 12, 26)] : [] });
  text(cta, label, 0, 18.5, { width: 342, align: 'center', family: FONT_D, size: 15.5, weight: 650, color: enabled ? '#FFFFFF' : '#A2A2A7' });
  if (enabled) icon(cta, 'arrow-right', 287, 19, 18, { color: '#FFFFFF', weight: 2.2 });
  if (hot && enabled) hot.cta = { $ref: ca };
  homeIndicator(p);
  return hot;
}

// ---------------------------------------------------------------------------
// Confirm dialog (blurred background + centred card)
// ---------------------------------------------------------------------------
export function confirmDialog(p, bgFn, o = {}) {
  const hot = o.hot || null;
  bgFn(p);
  rect(p, { x: 0, y: 0, w: 390, h: 844, fill: '#0A0A0B33', effects: [bgBlur(24)], name: 'Overlay · Blur + Redup' });
  const W = 318, H = 290, X = 36, Y = 272;
  const dlg = frame(p, { x: X, y: Y, w: W, h: H, r: 30, fill: '#FFFFFF', name: 'Dialog · Konfirmasi', effects: [sh('#0000003D', 24, 60)] });
  ellipse(dlg, { x: 133, y: 24, w: 52, h: 52, fill: C.redSoft, name: 'Ikon hapus bg' });
  icon(dlg, 'trash', 147, 38, 24, { color: C.redDeep, weight: 2 });
  text(dlg, o.title, 24, 90, { width: 270, align: 'center', family: FONT_D, size: 19.5, weight: 700, color: C.ink });
  text(dlg, o.body, 30, 122, { width: 258, align: 'center', family: FONT_B, size: 13, weight: 400, color: C.sub, lineHeight: '155%' });
  const ca = uid('cancel');
  const b1 = frame(dlg, { x: 24, y: 216, w: 130, h: 48, r: 24, fill: '#FFFFFF', stroke: C.line2, sw: 1, name: 'Tombol · Batal', alias: ca });
  text(b1, 'Batal', 0, 15, { width: 130, align: 'center', family: FONT_D, size: 14.5, weight: 650, color: C.ink });
  const oa = uid('confirm');
  const b2 = frame(dlg, { x: 164, y: 216, w: 130, h: 48, r: 24, fill: o.fill || C.red, name: `Tombol · ${o.confirm}`, alias: oa, effects: [sh('#D9484E40', 8, 18)] });
  text(b2, o.confirm, 0, 15, { width: 130, align: 'center', family: FONT_D, size: 14.5, weight: 650, color: '#FFFFFF' });
  if (hot) { hot.cancel = { $ref: ca }; hot.confirm = { $ref: oa }; }
  return hot;
}

// ---------------------------------------------------------------------------
// Sheet · Pindahkan ke Grup
//   groups: [groupInfo], count: 1 | 2
// ---------------------------------------------------------------------------
export function transferSheet(p, bgFn, groups, o = {}) {
  const hot = o.hot || null;
  const n = groups.length;
  const SY = 574;
  const SH = 84 + n * 72 + 30;
  bgFn(p);
  sheetOverlay(p);
  frame(p, { x: 20, y: SY, w: 350, h: SH, r: 30, fill: '#FFFFFF', name: 'Sheet · Pindahkan ke Grup', effects: [sh('#0000001F', 24, 60)] });
  text(p, 'Pindahkan ke Grup', 44, SY + 20, { family: FONT_D, size: 16.5, weight: 700, color: C.ink });
  text(p, `${o.count || 1} akun terpilih`, 44, SY + 44, { family: FONT_B, size: 11.5, weight: 400, color: C.sub });
  groups.forEach((g, i) => {
    const ry = SY + 72 + i * 72;
    const a = uid('gopt');
    const row = frame(p, { x: 44, y: ry, w: 302, h: 64, r: 20, fill: '#F7F7F4', name: `Pilih · ${g.name}`, alias: a });
    groupAvatar(row, g.members, 13, 13, 38);
    text(row, g.name, 62, 10, { family: FONT_D, size: 14.5, weight: 650, color: C.ink });
    text(row, `${g.members.length} akun · ${fmtTokens(g.tokens)} token`, 62, 30, { family: FONT_B, size: 11, weight: 400, color: C.sub });
    icon(row, 'chevron-right', 270, 23, 18, { color: '#B4B4B8', weight: 2.1 });
    if (hot) hot[`to_${g.id}`] = { $ref: a };
  });
  text(p, '1 akun = 1 grup · anggota grup tidak muncul di Beranda.', 44, SY + 72 + n * 72 + 6, {
    family: FONT_B, size: 11, weight: 400, color: C.faint,
  });
  batalPill(p, hot);
  homeIndicator(p);
  return hot;
}

// ---------------------------------------------------------------------------
// Mode Tandai (multi-select accounts) + bottom action bar
//   o.selected: [accountId], o.hot
// ---------------------------------------------------------------------------
export function markScreen(p, state = initState(), o = {}) {
  const hot = o.hot || null;
  const selected = new Set(o.selected || []);
  const items = homeItems(state).filter((it) => it.type === 'account');
  const chosen = items.filter((it) => selected.has(it.acc.id));
  const n = chosen.length;
  const allPinned = n > 0 && chosen.every((it) => it.acc.pinned);

  statusBar(p);
  text(p, 'Pilih Akun', 24, 64, { family: FONT_D, size: 27, weight: 700, color: C.ink, letterSpacing: '-0.4px' });
  if (n > 0) {
    const lbl = `${n} dipilih`;
    const pw = Math.round(lbl.length * 5.6 + 24);
    rect(p, { x: 160, y: 70, w: pw, h: 24, r: 12, fill: C.blueSoft, name: 'Pill · jumlah dipilih' });
    text(p, lbl, 160, 75.76, { width: pw, align: 'center', family: FONT_B, size: 10.5, weight: 650, color: C.blueDeep });
  }
  const ba = uid('batal');
  const bf = frame(p, { x: 302, y: 64, w: 64, h: 34, r: 17, fill: '#FFFFFF', stroke: C.line, sw: 1, name: 'Tombol · Batal', alias: ba, effects: [sh('#0000000A', 2, 8)] });
  text(bf, 'Batal', 0, 9.3, { width: 64, align: 'center', family: FONT_D, size: 13, weight: 650, color: C.ink });
  if (hot) hot.batal = { $ref: ba };
  text(p, 'Pilih akun untuk hapus, sematkan, atau pindah grup.', 24, 108, { family: FONT_B, size: 12, weight: 400, color: C.sub });

  const Y0 = 142, ROW_H = 80;
  items.forEach((it, i) => {
    const top = Y0 + i * ROW_H;
    const ref = listRow(p, it, top, { select: true, selected: selected.has(it.acc.id) });
    if (hot) hot[`r_${it.acc.id}`] = ref;
  });

  // Bottom action bar
  rect(p, { x: 0, y: 730, w: 390, h: 114, fill: C.bg, name: 'Action Bar BG' });
  hline(p, 0, 730, 390, C.line);
  const btn = (key, x, w, iconName, label, kind) => {
    const en = n > 0;
    const fill = !en ? '#EFEFEB' : kind === 'danger' ? C.redSoft : kind === 'primary' ? C.ink : '#FFFFFF';
    const fg = !en ? '#A2A2A7' : kind === 'danger' ? C.redDeep : kind === 'primary' ? '#FFFFFF' : C.ink;
    const a = uid(key);
    const f = frame(p, { x, y: 744, w, h: 50, r: 25, fill, stroke: en && kind === 'neutral' ? C.line2 : undefined, sw: 1, name: `Aksi · ${label}`, alias: a, effects: en && kind === 'primary' ? [sh('#00000026', 8, 18)] : [] });
    const tw = ({ Hapus: 38, Sematkan: 60, 'Lepas Pin': 57, 'Masukkan ke Grup': 110 })[label] || 60;
    const cw = 16 + 5 + tw;
    const sx = (w - cw) / 2;
    icon(f, iconName, sx, 17, 16, { color: fg, weight: 2.2 });
    text(f, label, sx + 21, 17, { family: FONT_D, size: 13, weight: 650, color: fg });
    if (hot && en) hot[key] = { $ref: a };
  };
  btn('hapus', 24, 78, 'trash', 'Hapus', 'danger');
  btn('pin', 110, 98, allPinned ? 'pin-off' : 'pin', allPinned ? 'Lepas Pin' : 'Sematkan', 'neutral');
  btn('grup', 216, 150, 'folder-plus', 'Masukkan ke Grup', 'primary');
  homeIndicator(p);
  return hot;
}

export { backButton, batalPill, optionRow };
