// Muse Multi — 04 · Prototipe (clickable prototype: frames + interactions)
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { C, frame, push, text, uid, FONT_B, FONT_D, sh } from './fc.mjs';
import { initState, acc, groupInfo, homeItems } from './data.mjs';
import {
  dashboard, sheetTambah, sheetMenu, profileForm, loginBrowser, chatScreen, settings, groupPage, sheetAddMember,
  sheetGroupMenu, pickScreen, createGroupForm, confirmDialog, transferSheet, markScreen, sheetLanguage,
} from './screens.mjs';
import { skinOf } from './skin.mjs';

// ---------------------------------------------------------------------------
// State builders
// ---------------------------------------------------------------------------
const del = (ids) => initState((s) => ({ accounts: s.accounts.filter((id) => !ids.includes(id)), pinned: s.pinned.filter((id) => !ids.includes(id)) }));
const pin = (ids) => initState((s) => ({ pinned: [...s.pinned, ...ids.filter((id) => !s.pinned.includes(id))] }));
const unpin = (ids) => initState((s) => ({ pinned: s.pinned.filter((id) => !ids.includes(id)) }));
const move = (ids) => initState((s) => ({
  accounts: s.accounts.filter((id) => !ids.includes(id)),
  pinned: s.pinned.filter((id) => !ids.includes(id)),
  groups: s.groups.map((g) => (g.id === 'g1' ? { ...g, members: [...g.members, ...ids] } : g)),
}));
const add = (ids) => initState((s) => ({ accounts: [...ids, ...s.accounts] }));
const ungroup = () => initState((s) => ({ accounts: [...s.groups[0].members, ...s.accounts], groups: [] }));
const newGroup = (name, members) => initState((s) => ({
  accounts: s.accounts.filter((id) => !members.includes(id)),
  pinned: s.pinned.filter((id) => !members.includes(id)),
  groups: [...s.groups, { id: 'g2', name, members }],
}));

const S = {
  h0: initState(),
  hOk: initState({ overrides: { kerja: { kind: 'unread', unread: 0, time: '09.42', msg: 'Email terkirim ke rani@studio.id.' } } }),
  hNo: initState({ overrides: { kerja: { kind: 'read', unread: 0, time: '09.42', msg: 'Izin ditolak · email tidak dikirim.' } } }),
  delK: del(['keluarga']),
  delR: del(['riset']),
  delKR: del(['keluarga', 'riset']),
  pinK: pin(['keluarga']),
  pinR: pin(['riset']),
  pinKR: pin(['keluarga', 'riset']),
  delP: del(['pribadi']),
  unpinP: unpin(['pribadi']),
  moveP: move(['pribadi']),
  moveK: move(['keluarga']),
  moveR: move(['riset']),
  moveKR: move(['keluarga', 'riset']),
  ungroup: ungroup(),
  gB: move(['bisnis']),
  gV: move(['video']),
  addStudio: add(['studio']),
  addMuse: add(['muse7']),
  newGK: newGroup('Tim Keluarga', ['keluarga']),
  newGR: newGroup('Tim Riset', ['riset']),
  newGKR: newGroup('Tim Riset', ['keluarga', 'riset']),
  newGKreatif: newGroup('Tim Kreatif', ['kreatif']),
};

const gi = (st, i = 0) => groupInfo(st, st.groups[i]);
const nonGroup = (st) => homeItems(st).filter((it) => it.type === 'account').map((it) => {
  const { pinned, ...rest } = it.acc;
  return rest;
});

// ---------------------------------------------------------------------------
// Prototype frame builder
// ---------------------------------------------------------------------------
const COLS = 6, X0 = 40, Y0 = 104, COL_STEP = 450, ROW_STEP = 950;
const F = {};
let seq = 0;

function addFrame(key, name, caption, draw, opts = {}) {
  const n = ++seq;
  const num = String(n).padStart(2, '0');
  const col = (n - 1) % COLS, row = Math.floor((n - 1) / COLS);
  const x = X0 + col * COL_STEP, y = Y0 + row * ROW_STEP + 36;
  const label = `${num} · ${caption}`;
  text(PG, label, x, y - 30, { family: FONT_B, size: 15, weight: 700, color: '#3A3A3E' });
  const a = uid('pf');
  const f = frame(PG, { x, y, w: 390, h: 844, fill: opts.fill || C.bg, clip: true, name: `${num} ${name}`, alias: a, effects: [sh('#00000014', 10, 26)] });
  const hot = {};
  draw(f, hot);
  F[key] = { ref: { $ref: a }, alias: a, hot, title: `${num} ${name}`, x, y };
  return F[key];
}

const T = {
  sheet: [{ type: 'dissolve' }, 140, 'easeOut'],
  screen: [{ type: 'push', direction: 'left' }, 260, 'easeInOut'],
  fade: [{ type: 'dissolve' }, 190, 'easeOut'],
  quick: [{ type: 'dissolve' }, 120, 'easeOut'],
};

function link(from, key, dest, kind = 'fade', opt = {}) {
  const id = typeof key === 'string' ? from.hot[key] : key;
  if (!id) throw new Error(`Hotspot "${key}" tidak ada di ${from.title}`);
  const [transition, durationMs, easing] = T[kind] || T.fade;
  push('proto.interaction.add', {
    id, trigger: { type: 'onClick' }, dest: dest.ref,
    transition: opt.transition || transition, durationMs: opt.duration || durationMs, easing: opt.easing || easing,
  });
}
function back(from, key, kind = 'fade') {
  const id = typeof key === 'string' ? from.hot[key] : key;
  if (!id) throw new Error(`Hotspot "${key}" tidak ada di ${from.title}`);
  const [transition, durationMs, easing] = T[kind] || T.fade;
  push('proto.interaction.add', { id, trigger: { type: 'onClick' }, action: { type: 'back' }, transition, durationMs, easing });
}
function wireHome(f, cfg = {}) {
  link(f, 'pill', F.SHEET_ADD, 'sheet');
  link(f, 'navSettings', F.SET, 'screen');
  if (f.hot.add) link(f, 'add', F.SHEET_ADD, 'sheet');
  const kerja = cfg.kerja || 'CHAT_K';
  for (const k of ['r_kerja', 'acc_kerja']) if (f.hot[k]) link(f, k, F[kerja], 'screen');
  if (cfg.group) for (const k of ['r_grp_g1', 'grp_g1']) if (f.hot[k]) link(f, k, F[cfg.group], 'screen');
  if (cfg.group2) for (const k of ['r_grp_g2', 'grp_g2']) if (f.hot[k]) link(f, k, F[cfg.group2], 'screen');
  if (cfg.menu && f.hot.dots) link(f, 'dots', F.MENU, 'sheet');
  if (cfg.undo && f.hot.undo) link(f, 'undo', F.H0, 'fade');
  if (cfg.extra) cfg.extra(f);
}

export function buildPrototype() {
  PG = push('page.add', { name: '04 · Prototipe' }, 'pg_proto');
  push('page.setBackground', { id: PG, color: '#E8E8E4' });
  push('page.select', { id: PG });

  // Page heading (top level text, outside every frame)
  text(PG, 'Prototipe Interaktif · Muse Multi', 40, 22, { family: FONT_D, size: 34, weight: 700, color: C.ink });
  text(PG, 'Klik setiap layar di Present / HTML untuk mencoba alur: grup, tambah anggota, token, pin, tandai, hapus, serta tema gelap, bahasa Inggris & baris lingkaran. Titik awal: 01 Beranda.', 40, 68, {
    family: FONT_B, size: 15, weight: 500, color: '#6E6E73',
  });

  const cfgBase = (st) => ({ state: st });
  const bgMark = (ids) => (q) => {
    // drawn as a plain background (no hotspot map passed)
    markScreen(q, S.h0, { selected: ids });
  };

  // =========================================================================
  // 1) Beranda awal + sheet menu
  // =========================================================================
  addFrame('H0', 'Beranda', 'Beranda — awal (pin, grup, token)', (p, hot) => dashboard(p, S.h0, { hot }));
  addFrame('SHEET_ADD', 'Tambah Akun', 'Tambah Akun — sheet 4 opsi', (p, hot) => sheetTambah(p, S.h0, { hot }));
  addFrame('MENU', 'Menu Akun & Pesan', 'Menu ⋯ — Buat Grup / Tandai Akun', (p, hot) => sheetMenu(p, S.h0, { hot }));

  // =========================================================================
  // 2) Mode tandai (pilih akun) + aksi
  // =========================================================================
  addFrame('T0', 'Tandai 0', 'Tandai — belum ada dipilih', (p, hot) => markScreen(p, S.h0, { selected: [], hot }));
  addFrame('TK', 'Tandai Keluarga', 'Tandai — Keluarga (1 dipilih)', (p, hot) => markScreen(p, S.h0, { selected: ['keluarga'], hot }));
  addFrame('TR', 'Tandai Riset', 'Tandai — Riset (1 dipilih)', (p, hot) => markScreen(p, S.h0, { selected: ['riset'], hot }));
  addFrame('T2', 'Tandai 2 Akun', 'Tandai — Keluarga + Riset (2 dipilih)', (p, hot) => markScreen(p, S.h0, { selected: ['keluarga', 'riset'], hot }));

  addFrame('D1K', 'Konfirmasi Hapus 1', 'Konfirmasi hapus akun', (p, hot) => confirmDialog(p, bgMark(['keluarga']), {
    title: 'Hapus akun ini?', confirm: 'Hapus Akun', hot,
    body: 'Akun ini akan dihapus dari perangkat ini. Sesi login dan pesannya ikut terhapus dan tidak bisa dikembalikan.',
  }));
  addFrame('D1R', 'Konfirmasi Hapus 1b', 'Konfirmasi hapus akun', (p, hot) => confirmDialog(p, bgMark(['riset']), {
    title: 'Hapus akun ini?', confirm: 'Hapus Akun', hot,
    body: 'Akun ini akan dihapus dari perangkat ini. Sesi login dan pesannya ikut terhapus dan tidak bisa dikembalikan.',
  }));
  addFrame('D2', 'Konfirmasi Hapus 2', 'Konfirmasi hapus 2 akun', (p, hot) => confirmDialog(p, bgMark(['keluarga', 'riset']), {
    title: 'Hapus 2 akun?', confirm: 'Hapus 2 Akun', hot,
    body: 'Akun Keluarga dan Riset akan dihapus dari perangkat ini. Sesi login dan pesannya ikut terhapus dan tidak bisa dikembalikan.',
  }));

  addFrame('PG_K', 'Pindah ke Grup 1', 'Pindahkan ke Grup — 1 akun', (p, hot) => transferSheet(p, bgMark(['keluarga']), [gi(S.h0, 0)], { count: 1, hot }));
  addFrame('PG_R', 'Pindah ke Grup 2', 'Pindahkan ke Grup — 1 akun', (p, hot) => transferSheet(p, bgMark(['riset']), [gi(S.h0, 0)], { count: 1, hot }));
  addFrame('PG2', 'Pindah ke Grup 3', 'Pindahkan ke Grup — 2 akun', (p, hot) => transferSheet(p, bgMark(['keluarga', 'riset']), [gi(S.h0, 0)], { count: 2, hot }));

  const homeToast = (st, text, extra = '') => (p, hot) => dashboard(p, st, { hot, toast: { text, action: 'Urungkan' } });
  addFrame('H_DEL_K', 'Setelah Hapus 1', 'Beranda — Keluarga dihapus', homeToast(S.delK, 'Keluarga dihapus'));
  addFrame('H_DEL_R', 'Setelah Hapus 1b', 'Beranda — Riset dihapus', homeToast(S.delR, 'Riset dihapus'));
  addFrame('H_DEL2', 'Setelah Hapus 2', 'Beranda — 2 akun dihapus', homeToast(S.delKR, '2 akun dihapus'));
  addFrame('H_PIN_K', 'Setelah Pin 1', 'Beranda — Keluarga di-pin ke atas', homeToast(S.pinK, 'Keluarga disematkan ke atas'));
  addFrame('H_PIN_R', 'Setelah Pin 1b', 'Beranda — Riset di-pin ke atas', homeToast(S.pinR, 'Riset disematkan ke atas'));
  addFrame('H_PIN2', 'Setelah Pin 2', 'Beranda — 2 akun di-pin ke atas', homeToast(S.pinKR, '2 akun disematkan ke atas'));
  addFrame('H_MOVE_K', 'Setelah Pindah 1', 'Beranda — Keluarga pindah ke Tim Studio', homeToast(S.moveK, 'Keluarga dipindahkan ke Tim Studio'));
  addFrame('H_MOVE_R', 'Setelah Pindah 1b', 'Beranda — Riset pindah ke Tim Studio', homeToast(S.moveR, 'Riset dipindahkan ke Tim Studio'));
  addFrame('H_MOVE2', 'Setelah Pindah 2', 'Beranda — 2 akun pindah ke Tim Studio', homeToast(S.moveKR, '2 akun dipindahkan ke Tim Studio'));

  // =========================================================================
  // 3) Pengaturan + Halaman Grup
  // =========================================================================
  addFrame('SET', 'Pengaturan', 'Pengaturan — tampilan, keamanan, akun, aplikasi', (p, hot) => settings(p, { hot }));
  addFrame('G0', 'Halaman Grup', 'Halaman Grup — Tim Studio (3 akun)', (p, hot) => groupPage(p, gi(S.h0, 0), { hot }));
  addFrame('GM_0', 'Opsi Grup', 'Menu ⋯ grup — Tambah Anggota / Hapus Grup', (p, hot) => sheetGroupMenu(p, gi(S.h0, 0), { hot }));
  addFrame('GD0', 'Hapus Grup?', 'Konfirmasi hapus grup', (p, hot) => confirmDialog(p, (q) => groupPage(q, gi(S.h0, 0), {}), {
    title: 'Hapus grup Tim Studio?', confirm: 'Hapus Grup', hot,
    body: 'Grup akan dihapus. 3 akun di dalamnya tetap aman dan muncul kembali di Beranda.',
  }));
  addFrame('H_UNGROUP', 'Setelah Hapus Grup', 'Beranda — grup dihapus, 3 akun kembali', homeToast(S.ungroup, 'Grup dihapus · 3 akun kembali'));

  // =========================================================================
  // 4) Tambah Anggota (grup yang sudah ada)
  // =========================================================================
  addFrame('TA_G', 'Tambah Anggota', 'Tambah Anggota — dua pilihan', (p, hot) => sheetAddMember(p, gi(S.h0, 0), { sub: 'Tambahkan ke Tim Studio', hot }));
  addFrame('PA0', 'Pilih Akun 0', 'Pilih akun yang ada — belum dipilih', (p, hot) => pickScreen(p, {
    hot, sub: 'Tambahkan ke Tim Studio', candidates: nonGroup(S.h0), selected: [], cta: null,
  }));
  addFrame('PA_B', 'Pilih Akun 1', 'Pilih akun yang ada — Bisnis dipilih', (p, hot) => pickScreen(p, {
    hot, sub: 'Tambahkan ke Tim Studio', candidates: nonGroup(S.h0), selected: ['bisnis'], cta: 'Tambahkan 1 Akun',
  }));
  addFrame('G_B', 'Tim Studio +Bisnis', 'Tim Studio — Bisnis ditambahkan', (p, hot) => groupPage(p, gi(S.gB, 0), { hot }));
  addFrame('H_G_B', 'Beranda +Bisnis', 'Beranda — Bisnis pindah ke Tim Studio', homeToast(S.gB, 'Bisnis ditambahkan ke Tim Studio'));
  addFrame('PF_A', 'Anggota Baru Video', 'Buat Akun Baru — Video', (p, hot) => profileForm(p, {
    hot, title: 'Anggota Baru', name: 'Video', grad: 'gold', cta: 'Buat & Lanjut Login',
    sub: 'Akun baru ini langsung masuk ke grup Tim Studio. Login sekali di situs resmi Muse.',
  }));
  addFrame('LOGIN_A', 'Login Video', 'Login resmi Muse — untuk Video', (p, hot) => loginBrowser(p, { hot }));
  addFrame('G_V', 'Tim Studio +Video', 'Tim Studio — Video (baru) ditambahkan', (p, hot) => groupPage(p, gi(S.gV, 0), { newIds: ['video'], hot }));
  addFrame('H_G_V', 'Beranda +Video', 'Beranda — Video masuk Tim Studio', homeToast(S.gV, 'Video ditambahkan ke Tim Studio'));
  addFrame('G_K', 'Tim Studio +Keluarga', 'Tim Studio — Keluarga pindah ke grup', (p, hot) => groupPage(p, gi(S.moveK, 0), { hot }));
  addFrame('G_R', 'Tim Studio +Riset', 'Tim Studio — Riset pindah ke grup', (p, hot) => groupPage(p, gi(S.moveR, 0), { hot }));
  addFrame('G_KR', 'Tim Studio +2', 'Tim Studio — Keluarga & Riset pindah', (p, hot) => groupPage(p, gi(S.moveKR, 0), { hot }));

  // =========================================================================
  // 5) Buat Grup
  // =========================================================================
  addFrame('BG0', 'Buat Grup', 'Buat Grup — belum ada anggota', (p, hot) => createGroupForm(p, { hot, name: 'Tim Riset', members: [] }));
  addFrame('TA_BG', 'Tambah Anggota (grup baru)', 'Tambah Anggota — untuk grup baru', (p, hot) => sheetAddMember(p, gi(S.h0, 0), {
    hot, sub: 'Untuk grup baru', bgFn: (q) => createGroupForm(q, { name: 'Tim Riset', members: [] }),
  }));
  const pickNew = (selected, cta, p, hot) => pickScreen(p, { hot, sub: 'Untuk grup baru · Tim Riset', candidates: nonGroup(S.h0), selected, cta });
  addFrame('PAB0', 'Pilih Anggota 0', 'Pilih anggota grup baru — 0', (p, hot) => pickNew([], null, p, hot));
  addFrame('PAB_K', 'Pilih Anggota K', 'Pilih anggota grup baru — Keluarga', (p, hot) => pickNew(['keluarga'], 'Tambahkan 1 Akun', p, hot));
  addFrame('PAB_R', 'Pilih Anggota R', 'Pilih anggota grup baru — Riset', (p, hot) => pickNew(['riset'], 'Tambahkan 1 Akun', p, hot));
  addFrame('PAB_KR', 'Pilih Anggota KR', 'Pilih anggota grup baru — 2 akun', (p, hot) => pickNew(['keluarga', 'riset'], 'Tambahkan 2 Akun', p, hot));
  addFrame('BG_K', 'Buat Grup (1)', 'Buat Grup — Tim Keluarga (1 akun)', (p, hot) => createGroupForm(p, { hot, name: 'Tim Keluarga', members: [acc(S.h0, 'keluarga')] }));
  addFrame('BG_R', 'Buat Grup (1b)', 'Buat Grup — Tim Riset (1 akun)', (p, hot) => createGroupForm(p, { hot, name: 'Tim Riset', members: [acc(S.h0, 'riset')] }));
  addFrame('BG_KR', 'Buat Grup (2)', 'Buat Grup — Tim Riset (2 akun)', (p, hot) => createGroupForm(p, { hot, name: 'Tim Riset', members: [acc(S.h0, 'keluarga'), acc(S.h0, 'riset')] }));
  addFrame('PF_BG', 'Anggota Baru Kreatif', 'Buat Akun Baru — Kreatif (grup baru)', (p, hot) => profileForm(p, {
    hot, title: 'Anggota Baru', name: 'Kreatif', grad: 'violet', cta: 'Buat & Lanjut Login',
    sub: 'Akun baru ini langsung masuk ke grup baru. Login sekali di situs resmi Muse.',
  }));
  addFrame('LOGIN_B', 'Login Kreatif', 'Login resmi Muse — untuk Kreatif', (p, hot) => loginBrowser(p, { hot }));
  addFrame('BG_NEW', 'Buat Grup (baru)', 'Buat Grup — Tim Kreatif + akun baru', (p, hot) => createGroupForm(p, {
    hot, name: 'Tim Kreatif', members: [{ ...acc(S.h0, 'kreatif'), isNew: true }],
  }));
  addFrame('H_NEW_GK', 'Grup Tim Keluarga', 'Beranda — Tim Keluarga dibuat', homeToast(S.newGK, 'Grup Tim Keluarga dibuat'));
  addFrame('H_NEW_GR', 'Grup Tim Riset (1)', 'Beranda — Tim Riset (Riset) dibuat', homeToast(S.newGR, 'Grup Tim Riset dibuat'));
  addFrame('H_NEW_GKR', 'Grup Tim Riset (2)', 'Beranda — Tim Riset (2 akun) dibuat', homeToast(S.newGKR, 'Grup Tim Riset dibuat'));
  addFrame('H_NEW_GKREATIF', 'Grup Tim Kreatif', 'Beranda — Tim Kreatif (akun baru) dibuat', homeToast(S.newGKreatif, 'Grup Tim Kreatif dibuat'));
  addFrame('G_NEWK', 'Halaman Tim Keluarga', 'Halaman Grup — Tim Keluarga (1 akun)', (p, hot) => groupPage(p, gi(S.newGK, 1), { hot }));
  addFrame('G_NEWR', 'Halaman Tim Riset (1)', 'Halaman Grup — Tim Riset (1 akun)', (p, hot) => groupPage(p, gi(S.newGR, 1), { hot }));
  addFrame('G_NEWKR', 'Halaman Tim Riset (2)', 'Halaman Grup — Tim Riset (2 akun)', (p, hot) => groupPage(p, gi(S.newGKR, 1), { hot }));
  addFrame('G_NEWKREATIF', 'Halaman Tim Kreatif', 'Halaman Grup — Tim Kreatif (Kreatif, baru)', (p, hot) => groupPage(p, gi(S.newGKreatif, 1), { newIds: ['kreatif'], hot }));

  // =========================================================================
  // 6) Tambah akun baru (mandiri) + Login + Chat
  // =========================================================================
  addFrame('PF0', 'Buat Profil', 'Buat Profil Baru — Studio', (p, hot) => profileForm(p, { hot }));
  addFrame('LOGIN_S', 'Login Studio', 'Login resmi Muse — untuk Studio', (p, hot) => loginBrowser(p, { hot }));
  addFrame('H_NEW_STUDIO', 'Beranda +Studio', 'Beranda — Studio ditambahkan', homeToast(S.addStudio, 'Studio ditambahkan ke Beranda'));
  addFrame('LOGIN', 'Login Akun Muse', 'Login resmi Muse — akun langsung', (p, hot) => loginBrowser(p, { hot }));
  addFrame('H_NEW_MUSE', 'Beranda +Muse 7', 'Beranda — Muse 7 ditambahkan', homeToast(S.addMuse, 'Muse 7 ditambahkan ke Beranda'));
  addFrame('CHAT_K', 'Izin & Chat', 'Izin & Chat — Kerja meminta izin', (p, hot) => chatScreen(p, acc(S.h0, 'kerja'), { hot, tokenW: 53 }));
  addFrame('CHAT_OK', 'Izin diberikan', 'Izin & Chat — izin diberikan', (p, hot) => chatScreen(p, acc(S.h0, 'kerja'), { hot, tokenW: 53, variant: 'ok' }));
  addFrame('CHAT_NO', 'Izin ditolak', 'Izin & Chat — izin ditolak', (p, hot) => chatScreen(p, acc(S.h0, 'kerja'), { hot, tokenW: 53, variant: 'no' }));
  addFrame('H_OK', 'Beranda (izin diberikan)', 'Beranda — Kerja diizinkan (9 baru)', (p, hot) => dashboard(p, S.hOk, { hot }));
  addFrame('H_NO', 'Beranda (izin ditolak)', 'Beranda — Kerja menolak izin (9 baru)', (p, hot) => dashboard(p, S.hNo, { hot }));

  // =========================================================================
  // 7) Akun yang di-pin (Pribadi): Lepas Pin, hapus, pindah grup
  // =========================================================================
  addFrame('T_P', 'Tandai Pribadi', 'Tandai — Pribadi (Lepas Pin)', (p, hot) => markScreen(p, S.h0, { selected: ['pribadi'], hot }));
  addFrame('D1P', 'Konfirmasi Hapus Pribadi', 'Konfirmasi hapus akun Pribadi', (p, hot) => confirmDialog(p, bgMark(['pribadi']), {
    title: 'Hapus akun ini?', confirm: 'Hapus Akun', hot,
    body: 'Akun ini akan dihapus dari perangkat ini. Sesi login dan pesannya ikut terhapus dan tidak bisa dikembalikan.',
  }));
  addFrame('H_DEL_P', 'Setelah Hapus Pribadi', 'Beranda — Pribadi dihapus', homeToast(S.delP, 'Pribadi dihapus'));
  addFrame('H_UNPIN_P', 'Setelah Lepas Pin', 'Beranda — Pribadi dilepas dari pin', homeToast(S.unpinP, 'Pribadi dilepas dari pin'));
  addFrame('PG_P', 'Pindah Pribadi ke Grup', 'Pindahkan ke Grup — Pribadi', (p, hot) => transferSheet(p, bgMark(['pribadi']), [gi(S.h0, 0)], { count: 1, hot }));
  addFrame('H_MOVE_P', 'Setelah Pindah Pribadi', 'Beranda — Pribadi pindah ke Tim Studio', homeToast(S.moveP, 'Pribadi dipindahkan ke Tim Studio'));
  addFrame('G0_P', 'Tim Studio +Pribadi', 'Halaman Grup — Tim Studio (4 akun)', (p, hot) => groupPage(p, gi(S.moveP, 0), { hot }));

  // =========================================================================
  // 8) Tampilan & bahasa: sheet Bahasa + 7 kombinasi (lingkaran × tema × bahasa)
  // =========================================================================
  addFrame('LANG', 'Bahasa', 'Bahasa — pilih Indonesia / English', (p, hot) => sheetLanguage(p, { hot }));
  const VSTATES = [
    { c: true, d: false, l: 'id', suf: '', label: 'Awal' },
    { c: false, d: false, l: 'id', suf: 'C0', label: 'Lingkaran off' },
    { c: true, d: false, l: 'en', suf: 'EN', label: 'English' },
    { c: true, d: true, l: 'id', suf: 'D', label: 'Gelap' },
    { c: false, d: true, l: 'id', suf: 'C0_D', label: 'Gelap · Lingkaran off' },
    { c: true, d: true, l: 'en', suf: 'D_EN', label: 'Gelap · English' },
    { c: false, d: false, l: 'en', suf: 'C0_EN', label: 'Lingkaran off · English' },
    { c: false, d: true, l: 'en', suf: 'C0_D_EN', label: 'Gelap · English · Lingkaran off' },
  ];
  const vKey = (kind, st) => (kind === 'SET' ? (st.suf ? `SET_${st.suf}` : 'SET') : kind === 'LANG' ? (st.suf ? `LANG_${st.suf}` : 'LANG') : (st.suf ? `H_${st.suf}` : 'H0'));
  const vState = (c, d, l) => VSTATES.find((s) => s.c === c && s.d === d && s.l === l);
  for (const st of VSTATES) {
    if (!st.suf) continue;
    addFrame(vKey('SET', st), `Pengaturan · ${st.label}`, `Pengaturan — ${st.label}`, (p, hot) => settings(p, { hot, dark: st.d, lang: st.l, circles: st.c }), { fill: skinOf(st.d).bg });
    addFrame(vKey('LANG', st), `Bahasa · ${st.label}`, `Sheet bahasa — ${st.label}`, (p, hot) => sheetLanguage(p, { hot, dark: st.d, lang: st.l, circles: st.c }));
    addFrame(vKey('H', st), `Beranda · ${st.label}`, `Beranda — ${st.label}`, (p, hot) => dashboard(p, S.h0, { hot, dark: st.d, lang: st.l, circles: st.c }), { fill: skinOf(st.d).bg });
  }

  // =========================================================================
  // Interactions
  // =========================================================================
  // 01 Beranda
  wireHome(F.H0, { menu: true, group: 'G0' });
  // 02 Tambah Akun sheet
  link(F.SHEET_ADD, 'login', F.LOGIN, 'screen');
  link(F.SHEET_ADD, 'profil', F.PF0, 'screen');
  link(F.SHEET_ADD, 'buatGrup', F.BG0, 'screen');
  back(F.SHEET_ADD, 'batal', 'sheet');
  // 03 Menu ⋯
  link(F.MENU, 'buatGrup', F.BG0, 'screen');
  link(F.MENU, 'tandai', F.T0, 'screen');
  back(F.MENU, 'batal', 'sheet');

  // Mode tandai
  link(F.T0, 'batal', F.H0, 'fade');
  link(F.T0, 'r_keluarga', F.TK, 'quick');
  link(F.T0, 'r_riset', F.TR, 'quick');
  link(F.TK, 'batal', F.H0, 'fade');
  link(F.TK, 'r_keluarga', F.T0, 'quick');
  link(F.TK, 'r_riset', F.T2, 'quick');
  link(F.TK, 'hapus', F.D1K, 'sheet');
  link(F.TK, 'pin', F.H_PIN_K, 'fade');
  link(F.TK, 'grup', F.PG_K, 'sheet');
  link(F.TR, 'batal', F.H0, 'fade');
  link(F.TR, 'r_riset', F.T0, 'quick');
  link(F.TR, 'r_keluarga', F.T2, 'quick');
  link(F.TR, 'hapus', F.D1R, 'sheet');
  link(F.TR, 'pin', F.H_PIN_R, 'fade');
  link(F.TR, 'grup', F.PG_R, 'sheet');
  link(F.T2, 'batal', F.H0, 'fade');
  link(F.T2, 'r_keluarga', F.TR, 'quick');
  link(F.T2, 'r_riset', F.TK, 'quick');
  link(F.T2, 'hapus', F.D2, 'sheet');
  link(F.T2, 'pin', F.H_PIN2, 'fade');
  link(F.T2, 'grup', F.PG2, 'sheet');

  back(F.D1K, 'cancel', 'sheet'); link(F.D1K, 'confirm', F.H_DEL_K, 'fade');
  back(F.D1R, 'cancel', 'sheet'); link(F.D1R, 'confirm', F.H_DEL_R, 'fade');
  back(F.D2, 'cancel', 'sheet'); link(F.D2, 'confirm', F.H_DEL2, 'fade');
  link(F.PG_K, 'to_g1', F.H_MOVE_K, 'fade'); back(F.PG_K, 'batal', 'sheet');
  link(F.PG_R, 'to_g1', F.H_MOVE_R, 'fade'); back(F.PG_R, 'batal', 'sheet');
  link(F.PG2, 'to_g1', F.H_MOVE2, 'fade'); back(F.PG2, 'batal', 'sheet');

  // Result homes
  wireHome(F.H_DEL_K, { group: 'G0', undo: true });
  wireHome(F.H_DEL_R, { group: 'G0', undo: true });
  wireHome(F.H_DEL2, { group: 'G0', undo: true });
  wireHome(F.H_PIN_K, { group: 'G0', undo: true });
  wireHome(F.H_PIN_R, { group: 'G0', undo: true });
  wireHome(F.H_PIN2, { group: 'G0', undo: true });
  wireHome(F.H_MOVE_K, { group: 'G_K', undo: true });
  wireHome(F.H_MOVE_R, { group: 'G_R', undo: true });
  wireHome(F.H_MOVE2, { group: 'G_KR', undo: true });
  wireHome(F.H_UNGROUP, { undo: true });
  wireHome(F.H_OK, { group: 'G0', kerja: 'CHAT_OK' });
  wireHome(F.H_NO, { group: 'G0', kerja: 'CHAT_NO' });
  wireHome(F.H_G_B, { group: 'G_B', undo: true });
  wireHome(F.H_G_V, { group: 'G_V', undo: true });
  wireHome(F.H_NEW_GK, { group: 'G0', group2: 'G_NEWK', undo: true });
  wireHome(F.H_NEW_GR, { group: 'G0', group2: 'G_NEWR', undo: true });
  wireHome(F.H_NEW_GKR, { group: 'G0', group2: 'G_NEWKR', undo: true });
  wireHome(F.H_NEW_GKREATIF, { group: 'G0', group2: 'G_NEWKREATIF', undo: true });
  wireHome(F.H_NEW_STUDIO, { group: 'G0', undo: true });
  wireHome(F.H_NEW_MUSE, { group: 'G0', undo: true });

  // Pengaturan
  link(F.SET, 'kelola', F.T0, 'screen');
  back(F.SET, 'navHome', 'screen');
  link(F.SET, 'pill', F.SHEET_ADD, 'sheet');
  link(F.SET, 'circles', F.SET_C0, 'quick');
  link(F.SET, 'theme', F.SET_D, 'quick');
  link(F.SET, 'lang', F.LANG, 'sheet');

  // Tampilan & bahasa: sheet Bahasa + 7 kombinasi tema/bahasa/lingkaran
  back(F.LANG, 'batal', 'sheet');
  back(F.LANG, 'opt_id', 'quick');
  link(F.LANG, 'opt_en', F.SET_EN, 'fade');
  for (const st of VSTATES) {
    if (!st.suf) continue;
    const setK = vKey('SET', st), langK = vKey('LANG', st), homeK = vKey('H', st);
    link(F[setK], 'circles', F[vKey('SET', vState(!st.c, st.d, st.l))], 'quick');
    link(F[setK], 'theme', F[vKey('SET', vState(st.c, !st.d, st.l))], 'quick');
    link(F[setK], 'lang', F[langK], 'sheet');
    link(F[setK], 'navHome', F[homeK], 'screen');
    back(F[langK], 'batal', 'sheet');
    const other = st.l === 'id' ? 'en' : 'id';
    back(F[langK], `opt_${st.l}`, 'quick');
    link(F[langK], `opt_${other}`, F[vKey('SET', vState(st.c, st.d, other))], 'fade');
    link(F[homeK], 'navSettings', F[setK], 'screen');
  }

  // Halaman Grup — Tim Studio (G0)
  back(F.G0, 'back', 'screen');
  link(F.G0, 'dots', F.GM_0, 'sheet');
  link(F.G0, 'tambah', F.TA_G, 'sheet');
  back(F.GM_0, 'batal', 'sheet');
  link(F.GM_0, 'tambah', F.TA_G, 'sheet');
  link(F.GM_0, 'hapus', F.GD0, 'sheet');
  back(F.GD0, 'cancel', 'sheet'); link(F.GD0, 'confirm', F.H_UNGROUP, 'fade');

  // Tambah Anggota (grup yang ada)
  link(F.TA_G, 'pilih', F.PA0, 'screen');
  link(F.TA_G, 'baru', F.PF_A, 'screen');
  back(F.TA_G, 'batal', 'sheet');
  back(F.PA0, 'back', 'screen');
  link(F.PA0, 'pick_bisnis', F.PA_B, 'quick');
  back(F.PA_B, 'back', 'screen');
  link(F.PA_B, 'pick_bisnis', F.PA0, 'quick');
  link(F.PA_B, 'cta', F.G_B, 'fade');
  link(F.G_B, 'back', F.H_G_B, 'fade');
  back(F.PF_A, 'back', 'screen');
  link(F.PF_A, 'cta', F.LOGIN_A, 'screen');
  back(F.LOGIN_A, 'back', 'screen');
  link(F.LOGIN_A, 'masuk', F.G_V, 'fade');
  link(F.G_V, 'back', F.H_G_V, 'fade');
  // other group pages (Tim Studio variants share the same menu & add-member flow)
  for (const k of ['G_K', 'G_R', 'G_KR']) {
    back(F[k], 'back', 'screen');
    link(F[k], 'dots', F.GM_0, 'sheet');
    link(F[k], 'tambah', F.TA_G, 'sheet');
  }
  // G_B and G_V already have their back wired to the matching Beranda frames above
  for (const k of ['G_B', 'G_V']) {
    link(F[k], 'dots', F.GM_0, 'sheet');
    link(F[k], 'tambah', F.TA_G, 'sheet');
  }
  for (const k of ['G_NEWK', 'G_NEWR', 'G_NEWKR', 'G_NEWKREATIF']) back(F[k], 'back', 'screen');

  // Buat Grup
  back(F.BG0, 'back', 'screen');
  link(F.BG0, 'addMember', F.TA_BG, 'sheet');
  link(F.TA_BG, 'pilih', F.PAB0, 'screen');
  link(F.TA_BG, 'baru', F.PF_BG, 'screen');
  back(F.TA_BG, 'batal', 'sheet');
  // picker grup baru
  const pickToggle = {
    PAB0: { pick_keluarga: 'PAB_K', pick_riset: 'PAB_R' },
    PAB_K: { pick_keluarga: 'PAB0', pick_riset: 'PAB_KR' },
    PAB_R: { pick_keluarga: 'PAB_KR', pick_riset: 'PAB0' },
    PAB_KR: { pick_keluarga: 'PAB_R', pick_riset: 'PAB_K' },
  };
  for (const k of ['PAB0', 'PAB_K', 'PAB_R', 'PAB_KR']) {
    back(F[k], 'back', 'screen');
    for (const [hk, dest] of Object.entries(pickToggle[k])) link(F[k], hk, F[dest], 'quick');
  }
  link(F.PAB_K, 'cta', F.BG_K, 'fade');
  link(F.PAB_R, 'cta', F.BG_R, 'fade');
  link(F.PAB_KR, 'cta', F.BG_KR, 'fade');
  // form Buat Grup
  back(F.BG_K, 'back', 'screen'); link(F.BG_K, 'remove_keluarga', F.BG0, 'quick'); link(F.BG_K, 'addMember', F.TA_BG, 'sheet'); link(F.BG_K, 'cta', F.H_NEW_GK, 'fade');
  back(F.BG_R, 'back', 'screen'); link(F.BG_R, 'remove_riset', F.BG0, 'quick'); link(F.BG_R, 'addMember', F.TA_BG, 'sheet'); link(F.BG_R, 'cta', F.H_NEW_GR, 'fade');
  back(F.BG_KR, 'back', 'screen'); link(F.BG_KR, 'remove_keluarga', F.BG_R, 'quick'); link(F.BG_KR, 'remove_riset', F.BG_K, 'quick'); link(F.BG_KR, 'addMember', F.TA_BG, 'sheet'); link(F.BG_KR, 'cta', F.H_NEW_GKR, 'fade');
  back(F.PF_BG, 'back', 'screen'); link(F.PF_BG, 'cta', F.LOGIN_B, 'screen');
  back(F.LOGIN_B, 'back', 'screen'); link(F.LOGIN_B, 'masuk', F.BG_NEW, 'fade');
  back(F.BG_NEW, 'back', 'screen'); link(F.BG_NEW, 'remove_kreatif', F.BG0, 'quick'); link(F.BG_NEW, 'addMember', F.TA_BG, 'sheet'); link(F.BG_NEW, 'cta', F.H_NEW_GKREATIF, 'fade');

  // Akun baru mandiri
  back(F.PF0, 'back', 'screen'); link(F.PF0, 'cta', F.LOGIN_S, 'screen');
  back(F.LOGIN_S, 'back', 'screen'); link(F.LOGIN_S, 'masuk', F.H_NEW_STUDIO, 'fade');
  back(F.LOGIN, 'back', 'screen'); link(F.LOGIN, 'masuk', F.H_NEW_MUSE, 'fade');

  // Izin & Chat
  back(F.CHAT_K, 'back', 'screen');
  link(F.CHAT_K, 'izinkan', F.CHAT_OK, 'fade');
  link(F.CHAT_K, 'tolak', F.CHAT_NO, 'fade');
  link(F.CHAT_OK, 'back', F.H_OK, 'fade');
  link(F.CHAT_NO, 'back', F.H_NO, 'fade');

  // Akun yang di-pin (Pribadi): Lepas Pin / hapus / pindah grup
  link(F.T0, 'r_pribadi', F.T_P, 'quick');
  link(F.T_P, 'batal', F.H0, 'fade');
  link(F.T_P, 'r_pribadi', F.T0, 'quick');
  link(F.T_P, 'hapus', F.D1P, 'sheet');
  link(F.T_P, 'pin', F.H_UNPIN_P, 'fade');
  link(F.T_P, 'grup', F.PG_P, 'sheet');
  back(F.D1P, 'cancel', 'sheet'); link(F.D1P, 'confirm', F.H_DEL_P, 'fade');
  link(F.PG_P, 'to_g1', F.H_MOVE_P, 'fade'); back(F.PG_P, 'batal', 'sheet');
  wireHome(F.H_DEL_P, { group: 'G0', undo: true });
  wireHome(F.H_UNPIN_P, { group: 'G0', undo: true });
  wireHome(F.H_MOVE_P, { group: 'G0_P', undo: true });
  back(F.G0_P, 'back', 'screen');
  link(F.G0_P, 'dots', F.GM_0, 'sheet');
  link(F.G0_P, 'tambah', F.TA_G, 'sheet');

  // Flow
  push('proto.flow.add', { start: F.H0.ref, name: 'Mulai di Beranda' });
  push('proto.flow.rename', {
    start: F.H0.ref, name: 'Mulai di Beranda',
    description: 'Alur utama prototipe Muse Multi: Beranda → Tandai / Buat Grup / Tambah Anggota / Halaman Grup / Pengaturan / Izin & Chat.',
  });

  // Self-contained HTML export (works offline in any browser)
  push('file.rename', { name: 'Muse Multi · UI/UX & Prototipe' });
  const here = path.dirname(fileURLToPath(import.meta.url));
  const htmlPath = path.join(here, 'prototype', 'Muse-Multi-Prototipe.html');
  fs.mkdirSync(path.dirname(htmlPath), { recursive: true });
  push('file.exportPrototypeHtml', { path: htmlPath, page: PG });

  // Index of frames (used by docs / QA scripts)
  const index = Object.entries(F).map(([key, v]) => ({ key, title: v.title }));
  fs.writeFileSync(path.join(here, 'scripts', 'prototype-index.json'), JSON.stringify(index, null, 1), 'utf8');
  return { frames: seq };
}

let PG = null;
