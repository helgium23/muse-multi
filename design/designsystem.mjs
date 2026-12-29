// Muse Multi — 03 · Design System board (1600 × 1260)
import {
  C, GRADS, FONT_D, FONT_B, frame, rect, ellipse, text, icon, hline, monogram, badge, sh, push,
} from './fc.mjs';
import { tokenChip, tag, countPill, groupAvatar, avatar, listRow } from './parts.mjs';
import { ACC } from './data.mjs';

function section(p, x, y, no, title) {
  text(p, no, x, y + 4, { family: FONT_B, size: 10.5, weight: 700, color: '#B07A2A', letterSpacing: '1.2px' });
  text(p, title, x + 28, y, { family: FONT_D, size: 19, weight: 700, color: C.ink });
}

export function buildDesignSystem() {
  const pg = push('page.add', { name: '03 · Design System' }, 'pg_ds');
  push('page.setBackground', { id: pg, color: '#E8E8E4' });
  push('page.select', { id: pg });

  const ds = frame(pg, { x: 0, y: 0, w: 1600, h: 1260, fill: C.bg, name: 'Design System · Muse Multi' });

  // Header
  text(ds, 'MUSE MULTI · DESIGN SYSTEM', 72, 56, { family: FONT_B, size: 11, weight: 650, color: C.faint, letterSpacing: '1.3px' });
  text(ds, 'Design System', 72, 78, { family: FONT_D, size: 44, weight: 700, color: C.ink, letterSpacing: '-1.2px' });
  text(ds, 'Token warna, tipografi, komponen, dan pola status untuk aplikasi multi-akun Muse.', 72, 140, { family: FONT_B, size: 14.5, weight: 400, color: C.sub });
  const chip = frame(ds, { x: 1366, y: 72, w: 162, h: 36, r: 18, fill: '#FFFFFF', stroke: C.line, sw: 1, name: 'Chip versi' });
  text(chip, 'v1.2 · FigCraft', 0, 10, { width: 162, align: 'center', family: FONT_B, size: 11.5, weight: 600, color: C.ink2 });
  hline(ds, 72, 184, 1456, C.line);

  // =========================================================================
  // Column 1 — Warna, gradien, ikon, chip & tag
  // =========================================================================
  const X1 = 72;
  section(ds, X1, 208, '01', 'Warna');

  const swatches = [
    ['Ink', '#0A0A0B', false], ['Surface', '#FAFAF9', true], ['Card', '#FFFFFF', true], ['Muted', '#6E6E73', false],
    ['Blue', '#2388FF', false], ['Amber', '#F5A524', false], ['Green', '#1E9E5A', false], ['Red', '#D9484E', false],
  ];
  swatches.forEach(([name, hex, light], i) => {
    const col = i % 4, row = Math.floor(i / 4);
    const x = X1 + col * 108, y = 264 + row * 116;
    rect(ds, { x, y, w: 96, h: 62, r: 16, fill: hex, stroke: light ? '#E4E4DF' : undefined, sw: 1, name: `Swatch · ${name}` });
    text(ds, name, x + 2, y + 70, { family: FONT_B, size: 11.5, weight: 600, color: C.ink });
    text(ds, hex, x + 2, y + 86, { family: FONT_B, size: 10, weight: 500, color: C.faint });
  });

  // Soft feedback colours (2 × 2)
  const soft = (x, y, bg, dot, label, color) => {
    const f = frame(ds, { x, y, w: 204, h: 40, r: 14, fill: bg, name: `Soft · ${label}` });
    ellipse(f, { x: 14, y: 16, w: 8, h: 8, fill: dot, name: 'Dot' });
    text(f, label, 32, 13, { family: FONT_B, size: 10.5, weight: 600, color });
  };
  soft(X1, 500, C.blueSoft, C.blue, 'Info · #E9F3FF / #0B62D6', C.blueDeep);
  soft(X1 + 216, 500, C.amberSoft, C.amber, 'Izin · #FFF1DC / #8A4B00', C.amberInk);
  soft(X1, 548, C.redSoft, C.red, 'Hapus · #FDECEC / #B93A40', C.redDeep);
  soft(X1 + 216, 548, '#F1F1ED', '#A6A6AB', 'Netral · #F1F1ED / #3A3A3E', C.ink2);

  // Avatar gradients
  text(ds, 'Gradien Avatar', X1, 614, { family: FONT_B, size: 12.5, weight: 650, color: C.ink });
  const grads = [['indigo', 'Indigo'], ['coral', 'Coral'], ['teal', 'Teal'], ['violet', 'Violet'], ['gold', 'Gold'], ['slate', 'Slate']];
  grads.forEach(([key, label], i) => {
    const cx = X1 + 30 + i * 72;
    ellipse(ds, { x: cx - 24, y: 642, w: 48, h: 48, grad: GRADS[key], name: `Gradien · ${label}` });
    text(ds, label, cx - 34, 698, { width: 68, align: 'center', family: FONT_B, size: 10.5, weight: 500, color: C.sub });
  });

  // Icon specimens (16)
  text(ds, 'Ikonografi', X1, 742, { family: FONT_B, size: 12.5, weight: 650, color: C.ink });
  const icons = [
    'search', 'plus', 'log-in', 'user-plus', 'users', 'folder-plus', 'pin', 'pin-off',
    'square-check', 'zap', 'trash', 'hand', 'lock', 'shield-check', 'download', 'sliders',
  ];
  icons.forEach((n, i) => {
    const x = X1 + (i % 8) * 52, y = 770 + Math.floor(i / 8) * 50;
    ellipse(ds, { x, y, w: 40, h: 40, fill: '#FFFFFF', stroke: C.line, sw: 1, name: `Ikon ${n} bg` });
    icon(ds, n, x + 9, y + 9, 22, { color: C.ink, weight: 1.9 });
  });
  text(ds, 'Ikon garis 24 px · stroke 1.8–2.2 · ujung & sambungan membulat', X1, 876, { family: FONT_B, size: 10.5, weight: 400, color: C.faint });

  // 02 — Token chip, tag, badge
  section(ds, X1, 922, '02', 'Token, Tag & Baru');
  tokenChip(ds, 480, X1, 982);
  tokenChip(ds, 35, X1 + 102, 982);
  tokenChip(ds, 0, X1 + 190, 982);
  text(ds, 'Normal', X1, 1008, { family: FONT_B, size: 10.5, weight: 500, color: C.faint });
  text(ds, 'Menipis < 50', X1 + 102, 1008, { family: FONT_B, size: 10.5, weight: 500, color: C.faint });
  text(ds, 'Habis = 0', X1 + 190, 1008, { family: FONT_B, size: 10.5, weight: 500, color: C.faint });

  tag(ds, X1, 1040, 'Disematkan', { icon: 'pin' });
  tag(ds, X1 + 94, 1040, '3 akun', { icon: 'users' });
  tag(ds, X1 + 164, 1040, 'Baru', { bg: C.blueSoft, fg: C.blueDeep, tw: 21 });
  countPill(ds, '11 baru', X1 + 208, 1038.5, { w: 63 });
  text(ds, 'Tag & pill: Inter 9,5–10,5 · 650 · radius penuh · chip token memakai ikon zap 11 px.', X1, 1070, {
    family: FONT_B, size: 10.5, weight: 400, color: C.faint,
  });

  // Badge / selection circles
  const cy = 1118;
  ellipse(ds, { x: X1, y: cy - 12, w: 24, h: 24, fill: '#FFFFFF', stroke: '#C9C9C5', sw: 1.6, name: 'Pilih kosong' });
  ellipse(ds, { x: X1 + 44, y: cy - 12, w: 24, h: 24, fill: C.ink, name: 'Pilih aktif' });
  icon(ds, 'check', X1 + 44 + 5, cy - 7, 14, { color: '#FFFFFF', weight: 3 });
  ellipse(ds, { x: X1 + 96, y: cy - 10, w: 20, h: 20, fill: C.ink, stroke: C.bg, sw: 2.2, name: 'Badge pin' });
  icon(ds, 'pin', X1 + 96 + 5.5, cy - 4.5, 9, { color: '#FFFFFF', weight: 2.4 });
  badge(ds, '!', X1 + 156, cy, 20, C.amber, { fontSize: 11 });
  badge(ds, '3', X1 + 200, cy, 22, C.blue, { fontSize: 10.5 });
  const cap = (cx, label) => text(ds, label, cx - 36, cy + 20, { width: 72, align: 'center', family: FONT_B, size: 10, weight: 500, color: C.faint });
  cap(X1 + 12, 'Pilih');
  cap(X1 + 56, 'Terpilih');
  cap(X1 + 106, 'Pin');
  cap(X1 + 156, 'Izin');
  cap(X1 + 200, 'Pesan');

  // =========================================================================
  // Column 2 — Tipografi, bentuk, baris daftar, toast
  // =========================================================================
  const X2 = 532;
  section(ds, X2, 208, '03', 'Tipografi');
  const samples = [
    ['Display · Figtree Bold · 40 / 44', 'Muse Saya', 40, 700, FONT_D],
    ['Judul Layar · Figtree Bold · 27 / 32', 'Profil Muse Baru', 27, 700, FONT_D],
    ['Nama Akun · Figtree Bold · 16 / 20', 'Keluarga', 16, 700, FONT_D],
    ['Isi Pesan · Inter Regular · 13 / 20', 'Pesanan tiket konser sudah dikirim.', 13, 400, FONT_B],
    ['Meta · Inter Medium · 10.5 / 14', '09.41 · Sesi aktif · muse.ai', 10.5, 500, FONT_B],
  ];
  samples.forEach(([spec, sample, size, weight, family], i) => {
    const y = 262 + i * 78;
    text(ds, spec, X2, y, { family: FONT_B, size: 10.5, weight: 500, color: C.faint });
    text(ds, sample, X2, y + 17, { family, size, weight, color: C.ink, letterSpacing: size > 30 ? '-1.2px' : undefined });
  });

  section(ds, X2, 644, '04', 'Bentuk & Jarak');
  const radii = [['Sheet', 30, 30, '#FFFFFF', C.ink, C.line], ['Kartu', 24, 24, '#FFFFFF', C.ink, C.line], ['Input', 18, 18, '#FFFFFF', C.ink, C.line], ['Pill', 999, 29, C.ink, '#FFFFFF', null]];
  radii.forEach(([label, val, r, fill, txt, stroke], i) => {
    const x = X2 + i * 106, y = 696;
    const tile = frame(ds, { x, y, w: 96, h: 84, r, fill, stroke: stroke || undefined, sw: 1, name: `Radius · ${label}` });
    text(tile, String(val), 0, 30, { width: 96, align: 'center', family: FONT_D, size: 14, weight: 700, color: txt });
    text(ds, `${label} · ${val}`, x, y + 92, { family: FONT_B, size: 10.5, weight: 500, color: C.sub });
  });
  text(ds, 'Grid 4 px · Margin layar 24 px · Tinggi baris daftar 80 px · Padding kartu 18–24 px', X2, 826, { family: FONT_B, size: 10.5, weight: 400, color: C.faint });

  // 05 — List row specimen
  section(ds, X2, 862, '05', 'Baris Daftar Akun');
  const rowBox = frame(ds, {
    x: X2 - 18, y: 920, w: 390, h: 80, r: 22, fill: '#FFFFFF', stroke: C.line, sw: 1,
    name: 'Contoh · Baris akun', effects: [sh('#0000000A', 6, 18)],
  });
  listRow(rowBox, { type: 'account', acc: { ...ACC.keluarga, pinned: true } }, 0, {});
  const notes = [
    '• Avatar 46 px: badge pin, cincin amber saat izin, titik merah saat sesi berakhir.',
    '• Nama Figtree 15,5 · 700 saat aktif; tag Disematkan atau N akun di samping.',
    '• Pratinjau + chip token di kiri bawah; badge pesan biru 22 px di kanan.',
  ];
  notes.forEach((n, i) => text(ds, n, X2, 1014 + i * 20, { family: FONT_B, size: 11, weight: 400, color: C.sub }));

  // Toast specimen
  text(ds, 'Toast + Urungkan', X2, 1088, { family: FONT_B, size: 12.5, weight: 650, color: C.ink });
  const tw = 167, aw = 58, w = 16 + tw + 10 + aw + 14;
  rect(ds, { x: X2, y: 1114, w, h: 40, r: 20, fill: '#0A0A0B', name: 'Contoh · Toast', effects: [sh('#00000040', 10, 24)] });
  text(ds, 'Keluarga disematkan ke atas', X2 + 16, 1114 + 20 - 12 * 0.594, { family: FONT_B, size: 12, weight: 600, color: '#FFFFFF' });
  text(ds, 'Urungkan', X2 + 16 + tw + 10, 1114 + 20 - 12 * 0.594, { family: FONT_B, size: 12, weight: 700, color: '#8CC0FF' });
  text(ds, 'Toast bawah (y 716 di Beranda) · tinggi 40 · Inter 12 · 600; aksi 12 · 700 #8CC0FF.', X2, 1166, {
    family: FONT_B, size: 10.5, weight: 400, color: C.faint,
  });

  // =========================================================================
  // Column 3 — Status lingkaran akun, komponen, prinsip
  // =========================================================================
  const X3 = 1000;
  section(ds, X3, 208, '06', 'Status Lingkaran Akun');

  const spec = (cx, cy, label, note, noteColor, draw) => {
    draw(cx, cy);
    text(ds, label, cx - 60, cy + 40, { width: 120, align: 'center', family: FONT_B, size: 11.5, weight: 600, color: C.ink });
    text(ds, note, cx - 60, cy + 57, { width: 120, align: 'center', family: FONT_B, size: 9.8, weight: 650, color: noteColor });
  };

  // Row 1
  const cy1 = 272;
  const cxA = X3 + 28, step = 128;
  spec(cxA, cy1, 'Tambah', 'Akun baru', C.faint, (cx, cy) => {
    ellipse(ds, { x: cx - 28, y: cy - 28, w: 56, h: 56, fill: 'none', stroke: '#C7C7C3', sw: 1.4, dash: [5, 5], name: 'Contoh · Tambah' });
    icon(ds, 'plus', cx - 10, cy - 10, 20, { color: C.ink, weight: 1.9 });
  });
  spec(cxA + step, cy1, 'Aktif', 'Tanpa notifikasi', C.faint, (cx, cy) => {
    ellipse(ds, { x: cx - 28, y: cy - 28, w: 56, h: 56, grad: GRADS.indigo, name: 'Contoh · Aktif' });
    monogram(ds, 'K', 20, cx, cy);
  });
  spec(cxA + step * 2, cy1, 'Pesan baru', 'Belum dibaca', C.blueDeep, (cx, cy) => {
    ellipse(ds, { x: cx - 28, y: cy - 28, w: 56, h: 56, grad: GRADS.coral, name: 'Contoh · Pesan baru' });
    monogram(ds, 'P', 20, cx, cy);
    badge(ds, '3', cx + 26, cy + 26, 20, C.blue, { fontSize: 10.5 });
  });
  spec(cxA + step * 3, cy1, 'Minta izin', 'Butuh persetujuan', C.amberInk, (cx, cy) => {
    ellipse(ds, { x: cx - 32, y: cy - 32, w: 64, h: 64, fill: 'none', stroke: C.amber, sw: 2.2, name: 'Contoh · Ring izin' });
    ellipse(ds, { x: cx - 28, y: cy - 28, w: 56, h: 56, grad: GRADS.teal, name: 'Contoh · Izin' });
    monogram(ds, 'K', 20, cx, cy);
    badge(ds, '!', cx + 26, cy - 26, 20, C.amber, { fontSize: 11.5 });
  });

  // Row 2 — pin, group, group permission, expired
  const cy2 = 398;
  spec(cxA, cy2, 'Disematkan', 'Selalu di urutan atas', C.ink2, (cx, cy) => {
    avatar(ds, { ...ACC.pribadi, pinned: true }, cx - 28, cy - 28, 56, { pinBadge: true, ring: false });
  });
  spec(cxA + step, cy2, 'Grup', 'Satu entitas', C.ink2, (cx, cy) => {
    groupAvatar(ds, [ACC.desain, ACC.konten, ACC.sosmed], cx - 28, cy - 28, 56);
    badge(ds, '3', cx + 22, cy + 22, 20, C.blue, { fontSize: 10.5 });
  });
  spec(cxA + step * 2, cy2, 'Grup minta izin', 'Ring amber + !', C.amberInk, (cx, cy) => {
    ellipse(ds, { x: cx - 32, y: cy - 32, w: 64, h: 64, fill: 'none', stroke: C.amber, sw: 2.2, name: 'Contoh · Ring izin grup' });
    groupAvatar(ds, [ACC.desain, ACC.konten, ACC.sosmed], cx - 28, cy - 28, 56);
    badge(ds, '!', cx + 22, cy - 20, 20, C.amber, { fontSize: 11.5 });
  });
  spec(cxA + step * 3, cy2, 'Sesi berakhir', 'Titik merah', '#B4484C', (cx, cy) => {
    avatar(ds, { ...ACC.travel, kind: 'expired' }, cx - 28, cy - 28, 56, { ring: false });
  });

  text(ds, 'Sesi berakhir = titik merah di avatar + pengingat masuk lagi di daftar akun.', X3, 482, {
    family: FONT_B, size: 11, weight: 400, color: C.sub,
  });

  section(ds, X3, 522, '07', 'Komponen');
  // Row A — buttons
  const b1 = frame(ds, { x: X3, y: 578, w: 124, h: 44, r: 22, fill: C.ink, name: 'Tombol · Izinkan', effects: [sh('#00000030', 8, 18)] });
  text(b1, 'Izinkan', 0, 12.5, { width: 124, align: 'center', family: FONT_D, size: 13.5, weight: 650, color: '#FFFFFF' });
  text(ds, 'Primer', X3, 630, { family: FONT_B, size: 10, weight: 500, color: C.faint });

  const b2 = frame(ds, { x: X3 + 136, y: 578, w: 124, h: 44, r: 22, fill: '#FFFFFF', stroke: C.line2, sw: 1, name: 'Tombol · Tolak' });
  text(b2, 'Tolak', 0, 12.5, { width: 124, align: 'center', family: FONT_D, size: 13.5, weight: 650, color: C.ink });
  text(ds, 'Sekunder', X3 + 136, 630, { family: FONT_B, size: 10, weight: 500, color: C.faint });

  const b3 = frame(ds, { x: X3 + 272, y: 577, w: 168, h: 46, r: 23, fill: C.ink, name: 'Tombol · Tambah Akun', effects: [sh('#00000026', 8, 20)] });
  icon(b3, 'plus', 31.5, 15, 16, { color: '#FFFFFF', weight: 2.2 });
  text(b3, 'Tambah Akun', 51.2, 13.8, { family: FONT_D, size: 13, weight: 650, color: '#FFFFFF' });
  text(ds, 'Aksi utama', X3 + 272, 630, { family: FONT_B, size: 10, weight: 500, color: C.faint });

  // Row B — white action, toggle, badges
  const b4 = frame(ds, { x: X3, y: 676, w: 146, h: 38, r: 19, fill: '#FFFFFF', stroke: C.line, sw: 1, name: 'Tombol · Unduh & Pasang' });
  icon(b4, 'download', 18.4, 11, 16, { color: C.ink, weight: 2.1 });
  text(b4, 'Unduh & Pasang', 38, 10.8, { family: FONT_D, size: 11.5, weight: 700, color: C.ink });

  frame(ds, { x: X3 + 166, y: 682, w: 44, h: 26, r: 13, fill: C.ink, name: 'Toggle ON' });
  ellipse(ds, { x: X3 + 166 + 21, y: 685, w: 20, h: 20, fill: '#FFFFFF', name: 'Knob' });
  text(ds, 'Kunci Aplikasi', X3 + 220, 686, { family: FONT_B, size: 11.5, weight: 600, color: C.ink });

  badge(ds, '3', X3 + 398, 695, 22, C.blue, { fontSize: 11 });
  badge(ds, '!', X3 + 430, 695, 22, C.amber, { fontSize: 11.5 });
  text(ds, 'Badge', X3 + 452, 688, { family: FONT_B, size: 10.5, weight: 500, color: C.faint });

  // Row C — mark-mode action bar
  const act = (x, w, fill, fg, stroke, ic, label, shadow) => {
    const f = frame(ds, {
      x, y: 738, w, h: 50, r: 25, fill, stroke: stroke || undefined, sw: 1, name: `Aksi · ${label}`,
      effects: shadow ? [sh('#00000026', 8, 18)] : [],
    });
    const tws = ({ Hapus: 38, Sematkan: 60, 'Lepas Pin': 57, 'Masukkan ke Grup': 110 })[label];
    const sx = (w - (16 + 5 + tws)) / 2;
    icon(f, ic, sx, 17, 16, { color: fg, weight: 2.2 });
    text(f, label, sx + 21, 16, { family: FONT_D, size: 13, weight: 650, color: fg });
  };
  act(X3, 78, C.redSoft, C.redDeep, null, 'trash', 'Hapus', false);
  act(X3 + 86, 98, '#FFFFFF', C.ink, C.line2, 'pin', 'Sematkan', false);
  act(X3 + 192, 150, C.ink, '#FFFFFF', null, 'folder-plus', 'Masukkan ke Grup', true);
  text(ds, 'Aksi tandai akun: Hapus (bahaya) · Sematkan / Lepas Pin · Masukkan ke Grup.', X3, 796, {
    family: FONT_B, size: 10.5, weight: 400, color: C.faint,
  });

  // =========================================================================
  // Column 3 lower — Prinsip UX
  // =========================================================================
  section(ds, X3, 846, '08', 'Prinsip UX');
  const principles = [
    ['hand', 'Izin selalu terlihat', 'Permintaan izin Muse muncul di lingkaran, daftar akun, dan grup.'],
    ['users', 'Grup menyatukan akun', 'Anggota grup hanya tampil di halaman grup; Beranda tetap ringkas.'],
    ['pin', 'Yang penting di atas', 'Akun yang disematkan selalu berada di baris teratas Beranda.'],
    ['zap', 'Token selalu terbaca', 'Sisa token tampil di tiap akun, header chat, dan total grup.'],
    ['shield-check', 'Login hanya di situs resmi', 'Aplikasi tidak pernah meminta atau menyimpan email & kata sandi.'],
  ];
  principles.forEach(([ic, title, desc], i) => {
    const y = 902 + i * 62;
    ellipse(ds, { x: X3, y, w: 36, h: 36, fill: '#FFFFFF', stroke: C.line, sw: 1, name: `Prinsip ${i + 1} · bg` });
    icon(ds, ic, X3 + 8.5, y + 8.5, 19, { color: C.ink, weight: 1.9 });
    text(ds, title, X3 + 48, y - 1, { family: FONT_D, size: 13.5, weight: 650, color: C.ink });
    text(ds, desc, X3 + 48, y + 18, { family: FONT_B, size: 11.5, weight: 400, color: C.sub });
  });
}
