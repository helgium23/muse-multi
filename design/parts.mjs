// Muse Multi — shared phone chrome + account/group components
// All components default to the light palette + Indonesian strings; pass
// { skin, lang } to render the dark / English variants.
import {
  C, GRADS, FONT_D, FONT_B, frame, rect, ellipse, text, icon, hline, badge, monogram, sh, bgBlur, uid,
} from './fc.mjs';
import { previewOf, tokenLabel, tokenTextW, nameW, toastTextW } from './data.mjs';
import { LIGHT, STR } from './skin.mjs';

export { previewOf, tokenLabel };

// ---------------------------------------------------------------------------
// Hotspots (invisible frames used as click targets in the prototype)
// ---------------------------------------------------------------------------
export function spot(p, hot, key, x, y, w, h, name = 'Hotspot') {
  if (!hot) return;
  const a = uid('hs');
  frame(p, { x, y, w, h, fill: 'none', alias: a, name: `${name} · area` });
  hot[key] = { $ref: a };
}

// ---------------------------------------------------------------------------
// Phone chrome
// ---------------------------------------------------------------------------
export function statusBar(p, sk = LIGHT) {
  const fg = sk.statusFg || C.ink;
  text(p, '09.41', 30, 17, { family: FONT_D, size: 15, weight: 700, color: fg });
  const hs = [4, 6, 8, 10.5];
  hs.forEach((h, i) => rect(p, { x: 284 + i * 5.2, y: 32 - h, w: 3.4, h, r: 1.2, fill: fg, name: `Signal ${i + 1}` }));
  icon(p, 'wifi', 305, 11.2, 24, { color: fg, weight: 2.1 });
  rect(p, { x: 331, y: 19, w: 25, h: 13, r: 4, fill: fg, name: 'Battery' });
  rect(p, { x: 357.5, y: 23, w: 2.4, h: 5, r: 1.2, fill: fg, name: 'Battery Nub' });
  text(p, '80', 331, 21.4, { width: 25, align: 'center', family: FONT_B, size: 8, weight: 700, color: sk.batteryText || '#FFFFFF' });
}

export function homeIndicator(p, light = false, color = null) {
  rect(p, { x: 128, y: 832, w: 134, h: 5, r: 2.5, fill: color || (light ? '#FFFFFF' : C.ink), name: 'Home Indicator' });
}

const NAV_START = { id: 37.25, en: 39.5 };

export function bottomNav(p, active = 'home', hot = null, o = {}) {
  const sk = o.skin || LIGHT;
  const lang = o.lang || 'id';
  const T = STR[lang];
  const pa = uid('navpill');
  const pill = frame(p, {
    x: 97, y: 770, w: 196, h: 52, r: 26, fill: sk.navPill || C.ink, name: 'Tombol · Tambah Akun', alias: pa,
    effects: [sh(sk.name === 'dark' ? '#00000059' : '#00000026', 10, 24)],
  });
  const sx = NAV_START[lang] ?? NAV_START.id;
  icon(pill, 'plus', sx, 16.5, 19, { color: sk.navPillFg || '#FFFFFF', weight: 2.2 });
  text(pill, T.addAccount, sx + 23, 15, { family: FONT_D, size: 15.5, weight: 650, color: sk.navPillFg || '#FFFFFF' });
  if (hot) hot.pill = { $ref: pa };
  if (active === 'home') {
    icon(p, 'home-filled', 38, 781, 32, { fillOnly: true, color: sk.ink });
    icon(p, 'sliders', 319.4, 781, 30, { color: sk.ink, weight: 1.9 });
  } else {
    icon(p, 'home-line', 39, 781.5, 30, { color: sk.ink, weight: 1.9 });
    icon(p, 'sliders', 319.4, 781, 30, { color: sk.ink, weight: 2.3 });
  }
  spot(p, hot, 'navHome', 24, 768, 62, 62, 'Beranda');
  spot(p, hot, 'navSettings', 306, 768, 62, 62, 'Pengaturan');
  homeIndicator(p, false, sk.homeDot || sk.ink);
}

// On/off switch (42 × 26) used in Pengaturan
export function switchCtl(p, x, y, on, sk = LIGHT, name) {
  const w = 42, h = 26, d = 20;
  rect(p, { x, y, w, h, r: 13, fill: on ? sk.switchOn : sk.switchOff, name: name || (on ? 'Toggle ON' : 'Toggle OFF') });
  ellipse(p, { x: on ? x + w - d - 2 : x + 3, y: y + 3, w: d, h: d, fill: on ? sk.switchOnKnob : sk.switchOffKnob, name: 'Knob' });
}

// ---------------------------------------------------------------------------
// Pills, chips, tags
// ---------------------------------------------------------------------------
export function tokenChip(p, tokens, x, y, o = {}) {
  const sk = o.skin || LIGHT;
  const lang = o.lang || 'id';
  const low = tokens > 0 && tokens < 50;
  const zero = tokens === 0;
  const bg = zero ? sk.redSoft : low ? sk.amberSoft : sk.chip;
  const fg = zero ? sk.redDeep : low ? sk.amberInk : sk.chipFg;
  const tw = tokenTextW(tokens, lang);
  const w = 20 + tw + 8;
  rect(p, { x, y, w, h: 19, r: 9.5, fill: bg, name: `Chip token · ${tokenLabel(tokens, lang)}` });
  icon(p, 'zap', x + 6.5, y + 4, 11, { color: fg, weight: 2.1 });
  text(p, tokenLabel(tokens, lang), x + 20, y + 3.2, { family: FONT_B, size: 10.5, weight: 650, color: fg });
  return w;
}

const TAG_W = {
  Disematkan: 56, Pinned: 33, Baru: 21, New: 21,
  '1 akun': 30, '2 akun': 32, '3 akun': 32, '4 akun': 32, '5 akun': 32,
  '1 account': 50, '2 accounts': 52, '3 accounts': 52, '4 accounts': 52, '5 accounts': 52,
};
export function tag(p, x, y, label, o = {}) {
  const h = o.h || 18, size = o.size || 9.5, padL = o.padL ?? 6, padR = o.padR ?? 6, gap = 3.5;
  const ic = o.icon, icSize = o.iconSize || 10;
  const tw = o.tw != null ? o.tw : (TAG_W[label] != null ? TAG_W[label] : Math.round(label.length * 4.9));
  const w = padL + (ic ? icSize + gap : 0) + tw + padR;
  rect(p, { x, y, w, h, r: o.r ?? h / 2, fill: o.bg || '#F0F0EC', name: `Tag · ${label}` });
  if (ic) icon(p, ic, x + padL, y + (h - icSize) / 2, icSize, { color: o.iconColor || o.fg || C.ink2, weight: 2.2 });
  text(p, label, x + padL + (ic ? icSize + gap : 0), y + h / 2 - size * 0.594, {
    family: FONT_B, size, weight: o.weight || 650, color: o.fg || C.ink2,
  });
  return w;
}

export function countPill(p, label, x, y, o = {}) {
  const sk = o.skin || LIGHT;
  const w = o.w || Math.round(label.length * 5.6 + 24);
  rect(p, { x, y, w, h: 22, r: 11, fill: sk.blueSoft, name: `Pill · ${label}` });
  text(p, label, x, y + 3.6, { width: w, align: 'center', family: FONT_B, size: 10.5, weight: 650, color: sk.blueDeep });
  return w;
}

export function toast(p, str, o = {}) {
  const sk = o.skin || LIGHT;
  const y = o.y ?? 722, h = 40;
  const tw = Math.round(o.tw || 0) || toastTextW(str);
  const aw = o.action ? toastTextW(o.action) : 0;
  const padL = 16, padR = o.action ? 14 : 16, gap = o.action ? 10 : 0;
  const w = padL + tw + gap + aw + padR;
  const x = Math.round((390 - w) / 2);
  rect(p, { x, y, w, h, r: 20, fill: sk.toastBg, name: 'Toast', effects: [sh(sk.name === 'dark' ? '#00000066' : '#00000040', 10, 24)] });
  text(p, str, x + padL, y + h / 2 - 12 * 0.594, { family: FONT_B, size: 12, weight: 600, color: sk.toastFg });
  if (o.action) {
    text(p, o.action, x + padL + tw + gap, y + h / 2 - 12 * 0.594, { family: FONT_B, size: 12, weight: 700, color: sk.toastAction });
    spot(p, o.hot, o.hotKey || 'undo', x + padL + tw + gap - 8, y, aw + 16, h, o.action);
  }
  return { x, y, w, h };
}

// ---------------------------------------------------------------------------
// Avatars
// ---------------------------------------------------------------------------
export function groupAvatar(p, members, x, y, d, o = {}) {
  const sk = o.skin || LIGHT;
  const bg = o.bg || sk.avatarGroup || '#F1F1ED';
  ellipse(p, { x, y, w: d, h: d, fill: bg, name: 'Avatar grup' });
  const cx = x + d / 2, cy = y + d / 2;
  const list = members.slice(0, 3).map((m) => (typeof m === 'string' ? (o.accMap ? o.accMap[m] : null) : m)).filter(Boolean);
  const miniD = d >= 70 ? Math.round(d * 0.45) : Math.round(d * 0.46);
  const dx = d * 0.155, dyB = d * 0.10, dyT = -d * 0.125;
  let pos;
  if (list.length <= 1) pos = [[cx, cy]];
  else if (list.length === 2) pos = [[cx - dx, cy + 1.5], [cx + dx, cy + 1.5]];
  else pos = [[cx - dx, cy + dyB], [cx + dx, cy + dyB], [cx, cy + dyT]];
  list.forEach((m, i) => {
    if (!m) return;
    const [px, py] = pos[i] || pos[0];
    ellipse(p, { x: px - miniD / 2, y: py - miniD / 2, w: miniD, h: miniD, grad: GRADS[m.grad], stroke: bg, sw: 1.8, name: `Anggota · ${m.name}` });
    monogram(p, m.letter, Math.round(miniD * 0.42), px, py);
  });
}

// Draws an account avatar with state ring / badges.
//   o.ring: permission ring gap | o.unreadBadge | o.permBadge | o.pinBadge | o.expiredDot
export function avatar(p, a, x, y, d, o = {}) {
  const sk = o.skin || LIGHT;
  const ringBg = o.ringBg || sk.bg || C.bg;
  const perm = a.kind === 'permission';
  const big = d >= 60;
  if (perm && o.ring !== false) {
    const g = o.ring != null ? o.ring : (big ? 4 : 2.5);
    ellipse(p, { x: x - g, y: y - g, w: d + g * 2, h: d + g * 2, fill: 'none', stroke: C.amber, sw: big ? 2.2 : 2, name: `${a.name} · Cincin izin` });
  }
  ellipse(p, { x, y, w: d, h: d, grad: GRADS[a.grad], name: `${a.name} · Avatar` });
  monogram(p, a.letter, Math.round(d * (big ? 0.36 : 0.365)), x + d / 2, y + d / 2);
  if (o.pinBadge && a.pinned) {
    const bd = big ? 21 : 19, bs = big ? 12 : 10.5;
    const cx = x + 4, cy = y + 4;
    ellipse(p, { x: cx - bd / 2, y: cy - bd / 2, w: bd, h: bd, fill: sk.pinBadgeBg, stroke: ringBg, sw: 2.2, name: 'Badge pin' });
    icon(p, 'pin', cx - bs / 2, cy - bs / 2, bs, { color: sk.pinBadgeFg, weight: 2.3 });
  }
  if (a.kind === 'expired' && o.expiredDot !== false) {
    const dd = big ? 15 : 13;
    ellipse(p, { x: x + d - dd - 1, y: y + d - dd - 1, w: dd, h: dd, fill: o.dotColor || sk.red, stroke: ringBg, sw: 2.2, name: 'Titik sesi berakhir' });
  }
  if (o.permBadge && perm) {
    const inset = big ? 12 : 11;
    badge(p, '!', x + d - inset, y + 10 - inset, big ? 20 : 18, C.amber, { fontSize: big ? 11.5 : 10.5, stroke: ringBg });
  } else if (o.unreadBadge && !perm && a.unread > 0) {
    const inset = big ? 12 : 11;
    const bd = big ? 20 : 18;
    badge(p, String(a.unread), x + d - inset, y + d - inset, bd, sk.blue, { fontSize: bd > 18 ? 10.5 : 9.5, stroke: ringBg });
  }
}

// ---------------------------------------------------------------------------
// Circles row (Tambah + accounts + groups, horizontally scrollable)
// ---------------------------------------------------------------------------
export const CIRCLE_Y = 120, CIRCLE_D = 62;

export function circleRow(p, items, hot = null, o = {}) {
  const sk = o.skin || LIGHT;
  const lang = o.lang || 'id';
  const T = STR[lang];
  // Tambah
  ellipse(p, {
    x: 24, y: CIRCLE_Y, w: CIRCLE_D, h: CIRCLE_D, fill: 'none', stroke: sk.dash, sw: 1.4,
    dash: [5, 5], name: 'Tambah · Lingkaran putus-putus',
  });
  icon(p, 'plus', 24 + 31 - 13, CIRCLE_Y + 31 - 13, 26, { color: sk.ink, weight: 1.9 });
  text(p, T.add, 24 + 31 - 40, CIRCLE_Y + CIRCLE_D + 9, { width: 80, align: 'center', family: FONT_B, size: 11.5, weight: 500, color: sk.ink2 });
  spot(p, hot, 'add', 14, 108, 82, 108, 'Tambah');
  items.slice(0, 6).forEach((it, i) => {
    const x = 104 + i * 80, y = CIRCLE_Y, d = CIRCLE_D;
    const key = it.type === 'account' ? `acc_${it.acc.id}` : `grp_${it.group.id}`;
    if (it.type === 'account') {
      const a = it.acc;
      avatar(p, a, x, y, d, { unreadBadge: true, permBadge: true, pinBadge: true, skin: sk, ringBg: sk.bg });
      const perm = a.kind === 'permission';
      text(p, a.name, x + d / 2 - 40, y + d + 9, { width: 80, align: 'center', family: FONT_B, size: 11.5, weight: perm ? 650 : 500, color: sk.ink });
      if (perm) text(p, T.permission, x + d / 2 - 40, y + d + 24, { width: 80, align: 'center', family: FONT_B, size: 9.8, weight: 700, color: sk.amberInk });
    } else {
      const g = it.group, perm = g.kind === 'permission';
      if (perm) ellipse(p, { x: x - 4, y: y - 4, w: d + 8, h: d + 8, fill: 'none', stroke: C.amber, sw: 2.2, name: 'Cincin izin grup' });
      groupAvatar(p, g.members, x, y, d, { skin: sk });
      if (perm) badge(p, '!', x + d - 12, y - 2, 20, C.amber, { fontSize: 11.5, stroke: sk.bg });
      else if (g.unread > 0) badge(p, String(g.unread), x + d - 12, y + d - 12, 20, sk.blue, { fontSize: 10.5, stroke: sk.bg });
      text(p, g.name, x + d / 2 - 40, y + d + 9, { width: 80, align: 'center', family: FONT_B, size: 11.5, weight: perm ? 650 : 500, color: sk.ink });
      if (perm) text(p, T.permission, x + d / 2 - 40, y + d + 24, { width: 80, align: 'center', family: FONT_B, size: 9.8, weight: 700, color: sk.amberInk });
    }
    spot(p, hot, key, x - 8, 108, 78, 100, 'Lingkaran');
  });
}

// ---------------------------------------------------------------------------
// List row (account or group) — 390 × 80, drawn inside its own frame
// ---------------------------------------------------------------------------
export function listRow(p, item, top, o = {}) {
  const sk = o.skin || LIGHT;
  const lang = o.lang || 'id';
  const T = STR[lang];
  const alias = o.alias || uid('row');
  const row = frame(p, { x: 0, y: top, w: 390, h: 80, fill: 'none', alias, name: o.name || (item.type === 'account' ? `Baris · ${item.acc.name}` : `Baris · ${item.group.name}`) });
  const a = item.type === 'account' ? item.acc : null;
  const g = item.type === 'group' ? item.group : null;
  const label = a ? a.name : g.name;
  const selected = !!o.selected;
  if (selected) rect(row, { x: 12, y: 3, w: 366, h: 74, r: 22, fill: sk.card, stroke: sk.line2, sw: 1, name: 'Latar terpilih' });

  if (a) avatar(row, a, 24, 17, 46, { pinBadge: true, ring: 2.5, skin: sk, ringBg: sk.bg });
  else groupAvatar(row, g.members, 24, 17, 46, { skin: sk });

  const perm = a ? a.kind === 'permission' : g.kind === 'permission';
  const unread = a ? a.unread : g.unread;
  const active = perm || unread > 0 || (a && a.isNew);
  const bold = a ? active : unread > 0;
  text(row, label, 86, 9.5, { family: FONT_D, size: 15.5, weight: bold ? 700 : 600, color: sk.ink });
  let tx = 86 + nameW(label, bold) + 6;
  if (a && a.isNew) tx += tag(row, tx, 9.5, T.isNew, { bg: sk.blueSoft, fg: sk.blueDeep, tw: 21 }) + 6;
  if (a && a.pinned) {
    const tw = tag(row, tx, 9.5, T.pinned, { icon: 'pin', iconSize: 10, bg: sk.tag, fg: sk.ink2 });
    tx += tw;
  }
  if (g) {
    tag(row, tx, 9.5, T.nAccounts(g.members.length), { icon: 'users', iconSize: 10, bg: sk.tag, fg: sk.ink2 });
  }

  const time = a ? (lang === 'en' && a.timeEn ? a.timeEn : a.time) : g.time;
  text(row, time, 258, 11.5, { width: 108, align: 'right', family: FONT_B, size: 10.5, weight: 500, color: sk.faint });

  // Preview line
  if (perm) {
    ellipse(row, { x: 86, y: 32.5, w: 15, h: 15, fill: C.amber, name: 'Ikon izin' });
    text(row, '!', 86, 34.2, { width: 15, align: 'center', family: FONT_B, size: 9, weight: 800, color: '#FFFFFF' });
    text(row, a ? previewOf(a, lang) : g.preview, 106, 31.5, { family: FONT_B, size: 12.5, weight: 500, color: sk.amberRow });
  } else {
    const col = (a && a.kind === 'expired') ? sk.redRow : sk.sub;
    text(row, a ? previewOf(a, lang) : g.preview, 86, 31.5, { family: FONT_B, size: 12.5, weight: 400, color: col });
  }

  // Token line
  tokenChip(row, a ? a.tokens : g.tokens, 86, 51.5, { skin: sk, lang });

  // Right side: selection circle or unread badge
  if (o.select) {
    const cx = 350, cy = 50;
    if (selected) {
      ellipse(row, { x: cx - 12, y: cy - 12, w: 24, h: 24, fill: sk.ink, name: 'Terpilih' });
      icon(row, 'check', cx - 7, cy - 7, 14, { color: sk.bg, weight: 3 });
    } else {
      ellipse(row, { x: cx - 12, y: cy - 12, w: 24, h: 24, fill: sk.card, stroke: sk.selectRing, sw: 1.6, name: 'Pilih' });
    }
  } else if (unread > 0) {
    badge(row, String(unread), 351, 50, 22, sk.blue, { fontSize: 11, stroke: sk.bg });
  }
  return { $ref: alias };
}

// Translucent blur overlay used under sheets & dialogs
export function sheetOverlay(p, o = {}) {
  return rect(p, {
    x: 0, y: 0, w: 390, h: 844, fill: o.fill || '#0A0A0B1F', effects: [bgBlur(o.blur ?? 30)],
    name: 'Overlay · Blur + Redup',
  });
}
