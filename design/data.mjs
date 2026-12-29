// Muse Multi — data model for screens + clickable prototype
// ---------------------------------------------------------------------------
// Accounts
// kind: 'permission' | 'unread' | 'read' | 'expired'
// ---------------------------------------------------------------------------
export const ACC = {
  kerja: { id: 'kerja', name: 'Kerja', letter: 'K', grad: 'indigo', tokens: 480, kind: 'permission', unread: 2, time: '09.41', perm: 'mengirim email ke klien', permRow: 'mengirim email ke klien', permShort: 'mengirim email', msg: 'Email terkirim ke rani@studio.id.', permRowEn: 'send email to client', permShortEn: 'send email', msgEn: 'Email sent to rani@studio.id.' },
  pribadi: { id: 'pribadi', name: 'Pribadi', letter: 'P', grad: 'coral', tokens: 715, kind: 'unread', unread: 1, time: '09.12', msg: 'Pesanan tiket konser sudah dikirim.', msgShort: 'Tiket konser sudah dikirim.', msgEn: 'Concert ticket order has been sent.', msgShortEn: 'Concert ticket sent.' },
  keluarga: { id: 'keluarga', name: 'Keluarga', letter: 'K', grad: 'teal', tokens: 120, kind: 'permission', unread: 2, time: '08.55', perm: 'memesan meja restoran', permRow: 'memesan meja restoran', permShort: 'memesan meja', msg: 'Meja untuk Sabtu sudah dipesan.', permRowEn: 'book a table', permShortEn: 'book a table', msgEn: 'Table for Saturday is booked.' },
  riset: { id: 'riset', name: 'Riset', letter: 'R', grad: 'violet', tokens: 635, kind: 'unread', unread: 3, time: '08.30', msg: 'Rangkuman 12 jurnal sudah siap dibaca.', msgShort: 'Rangkuman 12 jurnal siap dibaca.', msgEn: 'Summary of 12 journals is ready to read.', msgShortEn: 'Summary of 12 journals ready' },
  bisnis: { id: 'bisnis', name: 'Bisnis', letter: 'B', grad: 'gold', tokens: 240, kind: 'read', unread: 0, time: 'Kemarin', timeEn: 'Yesterday', msg: 'Laporan mingguan sudah dikirim.', msgEn: 'Weekly report has been sent.' },
  travel: { id: 'travel', name: 'Travel', letter: 'T', grad: 'slate', tokens: 35, kind: 'expired', unread: 0, time: '2 hari lalu', timeEn: '2 days ago', msg: 'Sesi berakhir — masuk lagi untuk lanjut.', msgEn: 'Session expired — sign in again.' },
  desain: { id: 'desain', name: 'Desain', letter: 'D', grad: 'violet', tokens: 320, kind: 'permission', unread: 1, time: '09.35', perm: 'memposting jadwal konten', permRow: 'memposting jadwal', permShort: 'memposting jadwal', msg: 'Jadwal konten sudah diposting.', permRowEn: 'posting schedule', permShortEn: 'posting schedule', msgEn: 'Content schedule posted.' },
  konten: { id: 'konten', name: 'Konten', letter: 'K', grad: 'coral', tokens: 80, kind: 'unread', unread: 2, time: '08.50', msg: 'Draf caption sudah siap ditinjau.', msgShort: 'Draf caption siap ditinjau.', msgEn: 'Caption draft is ready for review.', msgShortEn: 'Caption draft ready to review' },
  sosmed: { id: 'sosmed', name: 'Sosmed', letter: 'S', grad: 'teal', tokens: 240, kind: 'read', unread: 0, time: 'Kemarin', timeEn: 'Yesterday', msg: 'Jadwal unggahan minggu ini selesai.', msgEn: 'This week\'s upload schedule is done.' },
  video: { id: 'video', name: 'Video', letter: 'V', grad: 'gold', tokens: 100, kind: 'read', unread: 0, time: 'Baru saja', timeEn: 'Just now', msg: 'Sesi aktif · siap menerima pesan.', msgEn: 'Session active · ready for messages.' },
  studio: { id: 'studio', name: 'Studio', letter: 'S', grad: 'indigo', tokens: 100, kind: 'read', unread: 0, time: 'Baru saja', timeEn: 'Just now', msg: 'Sesi aktif · siap menerima pesan.', msgEn: 'Session active · ready for messages.' },
  muse7: { id: 'muse7', name: 'Muse 7', letter: 'M', grad: 'slate', tokens: 100, kind: 'read', unread: 0, time: 'Baru saja', timeEn: 'Just now', msg: 'Sesi aktif · siap menerima pesan.', msgEn: 'Session active · ready for messages.' },
  kreatif: { id: 'kreatif', name: 'Kreatif', letter: 'K', grad: 'violet', tokens: 100, kind: 'read', unread: 0, time: 'Baru saja', timeEn: 'Just now', msg: 'Sesi aktif · siap menerima pesan.', msgEn: 'Session active · ready for messages.' },
};

export const BASE = {
  accounts: ['kerja', 'pribadi', 'keluarga', 'riset', 'bisnis', 'travel'],
  pinned: ['kerja', 'pribadi'],
  groups: [{ id: 'g1', name: 'Tim Studio', members: ['desain', 'konten', 'sosmed'] }],
  overrides: {},
};

export function initState(patch = {}) {
  const s = {
    accounts: [...BASE.accounts],
    pinned: [...BASE.pinned],
    groups: BASE.groups.map((g) => ({ ...g, members: [...g.members] })),
    overrides: {},
  };
  const p = typeof patch === 'function' ? patch(s) : patch;
  return {
    accounts: p.accounts ? [...p.accounts] : s.accounts,
    pinned: p.pinned ? [...p.pinned] : s.pinned,
    groups: (p.groups || s.groups).map((g) => ({ ...g, members: [...g.members] })),
    overrides: { ...s.overrides, ...(p.overrides || {}) },
  };
}

export function acc(state, id) {
  const base = ACC[id];
  const ov = state.overrides ? state.overrides[id] : null;
  return ov ? { ...base, ...ov } : base;
}

export function previewOf(a, lang = 'id') {
  if (lang === 'en') {
    return a.kind === 'permission' ? `Permission · ${a.permRowEn || a.permRow || a.perm}` : (a.msgEn || a.msg);
  }
  return a.kind === 'permission' ? `Minta izin · ${a.permRow || a.perm}` : a.msg;
}

// Display order: pinned accounts -> groups -> other accounts
export function homeItems(state, lang = 'id') {
  const inGroup = new Set(state.groups.flatMap((g) => g.members));
  const items = [];
  for (const id of state.pinned) {
    if (state.accounts.includes(id) && !inGroup.has(id)) items.push({ type: 'account', acc: { ...acc(state, id), pinned: true } });
  }
  for (const g of state.groups) items.push({ type: 'group', group: groupInfo(state, g, lang) });
  for (const id of state.accounts) {
    if (state.pinned.includes(id) || inGroup.has(id)) continue;
    items.push({ type: 'account', acc: { ...acc(state, id), pinned: false } });
  }
  return items;
}

export function groupInfo(state, g, lang = 'id') {
  const members = g.members.map((id) => acc(state, id));
  const tokens = members.reduce((s, m) => s + m.tokens, 0);
  const unread = members.reduce((s, m) => s + (m.kind === 'expired' ? 0 : m.unread || 0), 0);
  const permAcc = members.find((m) => m.kind === 'permission');
  const firstUnread = members.find((m) => m.kind !== 'permission' && m.unread > 0);
  const latest = permAcc || firstUnread || members[0];
  let preview, kind;
  if (permAcc) {
    preview = lang === 'en'
      ? `${permAcc.name} needs OK · ${permAcc.permShortEn || permAcc.permShort}`
      : `${permAcc.name} minta izin · ${permAcc.permShort}`;
    kind = 'permission';
  } else if (firstUnread) {
    preview = lang === 'en'
      ? `${firstUnread.name}: ${firstUnread.msgShortEn || firstUnread.msgEn || firstUnread.msg}`
      : `${firstUnread.name}: ${firstUnread.msgShort || firstUnread.msg}`;
    kind = 'unread';
  } else {
    preview = members[0]
      ? (lang === 'en' ? (members[0].msgEn || members[0].msg) : members[0].msg)
      : (lang === 'en' ? 'No members yet.' : 'Belum ada anggota.');
    kind = 'read';
  }
  const time = latest ? (lang === 'en' && latest.timeEn ? latest.timeEn : latest.time) : '';
  return { type: 'group', id: g.id, name: g.name, members, tokens, unread, kind, preview, time };
}

export function unreadTotal(state, lang = 'id') {
  let n = 0;
  for (const it of homeItems(state, lang)) n += it.type === 'account' ? (it.acc.kind === 'expired' ? 0 : it.acc.unread || 0) : it.group.unread;
  return n;
}

// ---------------------------------------------------------------------------
// Measured widths (FigCraft, Figtree / Inter) — keeps pills optically centred
// ---------------------------------------------------------------------------
export function fmtTokens(n) {
  return String(n).replace(/\B(?=(\d{3})+(?!\d))/g, '.');
}

const TOKEN_W = {
  '480 token': 53, '715 token': 49, '120 token': 50, '635 token': 52, '240 token': 52, '35 token': 45,
  '320 token': 52, '80 token': 46, '100 token': 51, '640 token': 53, '740 token': 52, '760 token': 52,
  '880 token': 53, '1.275 token': 59, '1.355 token': 59, '1.395 token': 60, '0 token': 39, '755 token': 50, '520 token': 52,
  '480 tokens': 59, '715 tokens': 55, '120 tokens': 56, '635 tokens': 58, '240 tokens': 58, '35 tokens': 51, '640 tokens': 59,
};

export function tokenLabel(n, lang = 'id') {
  if (lang === 'en') return `${fmtTokens(n)} ${n === 1 ? 'token' : 'tokens'}`;
  return `${fmtTokens(n)} token`;
}
export function tokenTextW(n, lang = 'id') {
  const label = tokenLabel(n, lang);
  return TOKEN_W[label] != null ? TOKEN_W[label] : Math.round(label.length * 5.9);
}

const NAME_W = {
  Kerja: [38, 37], Pribadi: [51, 49], Keluarga: [63, 62], Riset: [37, 36], Bisnis: [41, 41], Travel: [44, 43],
  Desain: [48, 48], Konten: [52, 51], Sosmed: [57, 57], Video: [43, 42], Studio: [47, 47], 'Muse 7': [51, 50],
  Kreatif: [49, 48], 'Tim Studio': [78, 76], 'Tim Riset': [67, 66], 'Tim Keluarga': [94, 92], 'Tim Konten': [82, 80], 'Tim Kreatif': [82, 80],
};
export function nameW(name, bold = true) {
  const w = NAME_W[name];
  return w ? w[bold ? 0 : 1] : Math.round(name.length * (bold ? 8.6 : 8.2));
}

// Inter 12 / 600 toast text widths (measured) + rough fallback
const TOAST_W = {
  '2 akun dihapus': 89, 'Keluarga dihapus': 101, 'Riset dihapus': 79, 'Keluarga disematkan ke atas': 167, 'Riset disematkan ke atas': 144,
  '2 akun disematkan ke atas': 154, 'Keluarga dipindahkan ke Tim Studio': 208, 'Riset dipindahkan ke Tim Studio': 186,
  '2 akun dipindahkan ke Tim Studio': 196, 'Bisnis ditambahkan ke Tim Studio': 196, 'Video ditambahkan ke Tim Studio': 195,
  'Grup Tim Riset dibuat': 126, Urungkan: 58, 'Studio ditambahkan ke Beranda': 184, 'Muse 7 ditambahkan ke Beranda': 189,
  'Grup dihapus · 3 akun kembali': 176, 'Grup Tim Keluarga dibuat': 148, 'Grup Tim Kreatif dibuat': 136,
  'Pribadi dihapus': 91, 'Pribadi dilepas dari pin': 133, 'Pribadi dipindahkan ke Tim Studio': 198,
};
export function toastTextW(s) { return TOAST_W[s] != null ? TOAST_W[s] : Math.round(s.length * 5.8); }

// Figtree 13 / 650 label widths for the bottom action bar
export const ACTION_W = { Hapus: 38, Sematkan: 60, 'Lepas Pin': 57, 'Masukkan ke Grup': 110 };
