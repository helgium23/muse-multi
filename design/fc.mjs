// Muse Multi — FigCraft command helpers + design tokens
export const cmds = [];
let aliasSeq = 0;
export const uid = (p = 'n') => `${p}${++aliasSeq}`;

export function push(command, params, alias) {
  const step = { command, params };
  if (alias) step.as = alias;
  cmds.push(step);
  return alias ? { $ref: alias } : undefined;
}

// ---------------------------------------------------------------------------
// Design tokens
// ---------------------------------------------------------------------------
export const C = {
  bg: '#FAFAF9',
  surface: '#FFFFFF',
  ink: '#0A0A0B',
  ink2: '#3A3A3E',
  sub: '#6E6E73',
  faint: '#9A9AA0',
  line: '#ECECE8',
  line2: '#E2E2DE',
  blue: '#2388FF',
  blueDeep: '#0B62D6',
  blueSoft: '#E9F3FF',
  amber: '#F5A524',
  amberDeep: '#A55A00',
  amberInk: '#8A4B00',
  amberSoft: '#FFF1DC',
  green: '#1E9E5A',
  red: '#D9484E',
  redDeep: '#B93A40',
  redSoft: '#FDECEC',
  soft: '#F1F1ED',
  soft2: '#F5F5F2',
};

export const GRADS = {
  indigo: ['#6264F6', '#3D8BFF'],
  coral: ['#FF9D7A', '#F45D8C'],
  teal: ['#22B58E', '#2CB7DB'],
  violet: ['#A56BFF', '#EE5FA7'],
  gold: ['#F8B84E', '#F27A4B'],
  slate: ['#8794AE', '#4E5F82'],
};

export const ACCOUNTS = [
  { name: 'Kerja', letter: 'K', grad: 'indigo', kind: 'permission', unread: 2, time: '09.41', preview: 'Minta izin · mengirim email ke klien' },
  { name: 'Pribadi', letter: 'P', grad: 'coral', kind: 'unread', unread: 1, time: '09.12', preview: 'Pesanan tiket konser sudah dikirim.' },
  { name: 'Keluarga', letter: 'K', grad: 'teal', kind: 'permission', unread: 2, time: '08.55', preview: 'Minta izin · memesan meja restoran' },
  { name: 'Riset', letter: 'R', grad: 'violet', kind: 'unread', unread: 3, time: '08.30', preview: 'Rangkuman 12 jurnal sudah siap dibaca.' },
  { name: 'Bisnis', letter: 'B', grad: 'gold', kind: 'read', unread: 0, time: 'Kemarin', preview: 'Laporan mingguan sudah dikirim.' },
  { name: 'Travel', letter: 'T', grad: 'slate', kind: 'expired', unread: 0, time: '2 hari lalu', preview: 'Sesi berakhir — masuk lagi untuk lanjut.' },
];

export const FONT_D = 'Figtree';
export const FONT_B = 'Inter';

// ---------------------------------------------------------------------------
// Icons (24×24 line icons)
// ---------------------------------------------------------------------------
export const ICONS = {
  plus: 'M12 5v14M5 12h14',
  search: 'M21 21l-4.3-4.3M16.5 10.5a6 6 0 1 1-12 0 6 6 0 0 1 12 0z',
  'log-in': 'M15 3h4a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2h-4M10 17l5-5-5-5M15 12H3',
  'user-plus': 'M16 21v-2a4 4 0 0 0-4-4H6a4 4 0 0 0-4 4v2M13 7a4 4 0 1 1-8 0 4 4 0 0 1 8 0zM19 8v6M22 11h-6',
  'book-open': 'M2 3h6a4 4 0 0 1 4 4v14a3 3 0 0 0-3-3H2zM22 3h-6a4 4 0 0 0-4 4v14a3 3 0 0 1 3-3h7z',
  'chevron-left': 'M15 18l-6-6 6-6',
  'chevron-right': 'M9 18l6-6-6-6',
  'arrow-right': 'M5 12h14M13 6l6 6-6 6',
  'arrow-up': 'M12 19V5M5 12l7-7 7 7',
  shield: 'M12 22s8-4 8-10V5l-8-3-8 3v7c0 6 8 10 8 10z',
  'shield-check': 'M12 22s8-4 8-10V5l-8-3-8 3v7c0 6 8 10 8 10zM9 12l2 2 4-4',
  hand: 'M18 11V6a2 2 0 0 0-4 0v5M14 10V4a2 2 0 0 0-4 0v6M10 10.5V6a2 2 0 0 0-4 0v8M18 8a2 2 0 1 1 4 0v6a8 8 0 0 1-8 8h-2c-2.8 0-4.5-.86-5.99-2.34l-3.6-3.6a2 2 0 0 1 2.83-2.82L7 15',
  mail: 'M4 4h16a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2zM22 7l-10 6L2 7',
  mic: 'M12 2a3 3 0 0 0-3 3v7a3 3 0 0 0 6 0V5a3 3 0 0 0-3-3zM19 10v2a7 7 0 0 1-14 0v-2M12 19v3',
  lock: 'M5 11h14a2 2 0 0 1 2 2v7a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-7a2 2 0 0 1 2-2zM7 11V7a5 5 0 0 1 10 0v4',
  download: 'M12 3v12M7 10l5 5 5-5M5 21h14',
  wifi: 'M5 12.55a11 11 0 0 1 14.08 0M8.53 16.11a6 6 0 0 1 6.95 0M12 20h.01',
  more: 'M6.2 12a1.2 1.2 0 1 1-2.4 0 1.2 1.2 0 0 1 2.4 0zM13.7 12a1.2 1.2 0 1 1-2.4 0 1.2 1.2 0 0 1 2.4 0zM21.2 12a1.2 1.2 0 1 1-2.4 0 1.2 1.2 0 0 1 2.4 0z',
  'home-filled': 'M12 2.6 2.6 10.3V21h7.1v-6.2h4.6V21h7.1V10.3z',
  'home-line': 'M3 10.5 12 3l9 7.5V20a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1zM9.5 21v-6h5v6',
  sliders: 'M4 7h7M19 7h2M4 17h1M12 17h8M18 7a3 3 0 1 1-6 0 3 3 0 0 1 6 0zM12 17a3 3 0 1 1-6 0 3 3 0 0 1 6 0z',
  check: 'M20 6L9 17l-5-5',
  clock: 'M12 22a10 10 0 1 0 0-20 10 10 0 0 0 0 20zM12 6v6l4 2',
  users: 'M16 21v-2a4 4 0 0 0-4-4H6a4 4 0 0 0-4 4v2M13 7a4 4 0 1 1-8 0 4 4 0 0 1 8 0zM22 21v-2a4 4 0 0 0-3-3.87M16 3.13a4 4 0 0 1 0 7.75',
  'folder-plus': 'M4 20h16a2 2 0 0 0 2-2V8a2 2 0 0 0-2-2h-7.93a2 2 0 0 1-1.66-.9l-.82-1.2A2 2 0 0 0 7.93 3H4a2 2 0 0 0-2 2v13c0 1.1.9 2 2 2zM12 10v6M9 13h6',
  folder: 'M4 20h16a2 2 0 0 0 2-2V8a2 2 0 0 0-2-2h-7.93a2 2 0 0 1-1.66-.9l-.82-1.2A2 2 0 0 0 7.93 3H4a2 2 0 0 0-2 2v13c0 1.1.9 2 2 2z',
  pin: 'M12 17v5M9 10.76a2 2 0 0 1-1.11 1.79l-1.78.9A2 2 0 0 0 5 15.24V16a1 1 0 0 0 1 1h12a1 1 0 0 0 1-1v-.76a2 2 0 0 0-1.11-1.79l-1.78-.9A2 2 0 0 1 15 10.76V7a1 1 0 0 1 1-1 2 2 0 0 0 0-4H8a2 2 0 0 0 0 4 1 1 0 0 1 1 1z',
  'pin-off': 'M12 17v5M15 9.34V7a1 1 0 0 1 1-1 2 2 0 0 0 0-4H7.89M2 2l20 20M9 9v1.76a2 2 0 0 1-1.11 1.79l-1.78.9A2 2 0 0 0 5 15.24V16a1 1 0 0 0 1 1h11',
  trash: 'M3 6h18M19 6v14a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V6M8 6V4a2 2 0 0 1 2-2h4a2 2 0 0 1 2 2v2M10 11v6M14 11v6',
  zap: 'M13 2 3 14h9l-1 8 10-12h-9l1-8z',
  info: 'M12 22a10 10 0 1 0 0-20 10 10 0 0 0 0 20zM12 16v-4M12 8h.01',
  x: 'M18 6 6 18M6 6l12 12',
  'square-check': 'M9 11l3 3 8-8M21 12v7a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h11',
  'log-out': 'M9 21H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h4M16 17l5-5-5-5M21 12H9',
  'circle-alert': 'M12 22a10 10 0 1 0 0-20 10 10 0 0 0 0 20zM12 8v4M12 16h.01',
  'refresh-cw': 'M3 12a9 9 0 0 1 9-9 9.75 9.75 0 0 1 6.74 2.74L21 8M21 3v5h-5M21 12a9 9 0 0 1-9 9 9.75 9.75 0 0 1-6.74-2.74L3 16M3 21v-5h5',
};

// ---------------------------------------------------------------------------
// Shadows / effects
// ---------------------------------------------------------------------------
export const sh = (color, y = 8, blur = 24, x = 0) => ({ type: 'dropShadow', color, offset: [x, y], radius: blur });
export const blur = (radius) => ({ type: 'layerBlur', radius });
export const bgBlur = (radius) => ({ type: 'backgroundBlur', radius });

// ---------------------------------------------------------------------------
// Primitives
// ---------------------------------------------------------------------------
export function frame(parent, o = {}) {
  const a = o.alias || uid('f');
  const p = { ...(o.props || {}) };
  if (o.grad) p.fills = [{ type: 'linearGradient', stops: o.grad }];
  else if (o.fill !== undefined) p.fill = o.fill;
  if (o.r !== undefined) p.cornerRadius = o.r;
  if (o.stroke !== undefined) {
    p.stroke = o.stroke;
    p.strokeWeight = o.sw ?? 1;
    p.strokeAlign = o.align || 'inside';
  }
  if (o.clip !== undefined) p.clip = o.clip;
  if (o.effects) p.effects = o.effects;
  if (o.opacity !== undefined) p.opacity = o.opacity;
  push('node.create', {
    type: 'frame', parent, x: o.x ?? 0, y: o.y ?? 0, width: o.w, height: o.h,
    name: o.name || 'Frame', props: p,
  }, a);
  return { $ref: a };
}

export function rect(parent, o = {}) {
  const a = o.alias || uid('r');
  const p = { ...(o.props || {}) };
  if (o.grad) p.fills = [{ type: 'linearGradient', stops: o.grad }];
  else if (o.fill !== undefined) p.fill = o.fill;
  if (o.r !== undefined) p.cornerRadius = o.r;
  if (o.stroke !== undefined) {
    p.stroke = o.stroke;
    p.strokeWeight = o.sw ?? 1;
    if (o.dash) p.dashes = o.dash;
  }
  if (o.opacity !== undefined) p.opacity = o.opacity;
  if (o.effects) p.effects = o.effects;
  push('node.create', {
    type: 'rectangle', parent, x: o.x ?? 0, y: o.y ?? 0, width: o.w, height: o.h,
    name: o.name || 'Rect', props: p,
  }, a);
  if (o.dash) push('node.set', { id: { $ref: a }, dashes: o.dash, dashCap: 'round' });
  return { $ref: a };
}

export function ellipse(parent, o = {}) {
  const a = o.alias || uid('e');
  const p = { ...(o.props || {}) };
  if (o.grad) p.fills = [{ type: 'linearGradient', stops: o.grad }];
  else if (o.fill !== undefined) p.fill = o.fill;
  if (o.stroke !== undefined) {
    p.stroke = o.stroke;
    p.strokeWeight = o.sw ?? 1;
    p.strokeAlign = o.align || 'center';
    if (o.dash) p.dashes = o.dash;
  }
  if (o.effects) p.effects = o.effects;
  if (o.opacity !== undefined) p.opacity = o.opacity;
  if (o.rotation !== undefined) p.rotation = o.rotation;
  push('node.create', {
    type: 'ellipse', parent, x: o.x ?? 0, y: o.y ?? 0, width: o.w, height: o.h,
    name: o.name || 'Ellipse', props: p,
  }, a);
  return { $ref: a };
}

export function text(parent, str, x, y, o = {}) {
  const p = {
    fontFamily: o.family || FONT_B,
    fontSize: o.size ?? 13,
    fontWeight: o.weight ?? 400,
    fill: o.color || C.ink,
  };
  if (o.lineHeight) p.lineHeight = o.lineHeight;
  if (o.letterSpacing) p.letterSpacing = o.letterSpacing;
  if (o.align) p.textAlign = o.align;
  if (o.opacity !== undefined) p.opacity = o.opacity;
  if (o.textCase) p.textCase = o.textCase;
  const params = { type: 'text', parent, x, y, text: str, props: p };
  if (o.width !== undefined) params.width = o.width;
  if (o.name) params.name = o.name;
  push('node.create', params);
}

// Natural bounding box [x, y, w, h] of each path in its 24-grid coordinates.
// Measured with FigCraft itself (vector.create without width/height).
export const ICON_BBOX = {
  plus: [5, 5, 14, 14],
  search: [4.5, 4.5, 16.5, 16.5],
  'log-in': [3, 3, 18, 18],
  'user-plus': [2, 3, 20, 18],
  'book-open': [2, 3, 20, 18],
  'chevron-left': [9, 6, 6, 12],
  'chevron-right': [9, 6, 6, 12],
  'arrow-right': [5, 6, 14, 12],
  'arrow-up': [5, 5, 14, 14],
  shield: [4, 2, 16, 20],
  'shield-check': [4, 2, 16, 20],
  hand: [1.89, 2, 20.11, 20],
  mail: [2, 4, 20, 16],
  mic: [5, 2, 14, 20],
  lock: [3, 2, 18, 20],
  download: [5, 3, 14, 18],
  wifi: [5, 10, 14.08, 10],
  more: [3.8, 10.8, 17.4, 2.4],
  'home-filled': [2.6, 2.6, 18.8, 18.4],
  'home-line': [3, 3, 18, 18],
  sliders: [4, 4, 17, 16],
  check: [4, 6, 16, 11],
  clock: [2, 2, 20, 20],
  users: [2, 3, 20, 18],
  'folder-plus': [2, 3, 20, 17],
  folder: [2, 3, 20, 17],
  pin: [5, 2, 14, 20],
  'pin-off': [2, 2, 20, 20],
  trash: [3, 2, 18, 20],
  zap: [3, 2, 18, 20],
  info: [2, 2, 20, 20],
  x: [6, 6, 12, 12],
  'square-check': [3, 3, 18, 18],
  'log-out': [3, 3, 18, 18],
  'circle-alert': [2, 2, 20, 20],
  'refresh-cw': [3, 3, 18, 18],
};

// Glyph box relative to the nominal 24-grid `size` box (useful for optical centring).
export function iconDims(name, size) {
  const [bx, by, bw, bh] = ICON_BBOX[name];
  const s = size / 24;
  return { x: bx * s, y: by * s, w: bw * s, h: bh * s };
}

// Draws a 24-grid line icon inside the nominal square (x, y, size, size).
// FigCraft normalises a path's bounding box to fill width×height and offsets the
// layer by the path's unscaled bbox origin, so compensate here to get true
// 24-grid scaling (glyph keeps its proportions and sits where the 24-grid says).
export function icon(parent, name, x, y, size, o = {}) {
  const def = ICONS[name];
  const bb = ICON_BBOX[name];
  if (!def || !bb) throw new Error(`unknown icon: ${name}`);
  const [bx, by, bw, bh] = bb;
  const s = size / 24;
  const props = {};
  if (o.fillOnly) {
    props.fill = o.color || C.ink;
  } else {
    props.fill = 'none';
    props.stroke = o.color || C.ink;
    props.strokeWeight = o.weight ?? 1.8;
    props.strokeCap = 'round';
    props.strokeJoin = 'round';
  }
  if (o.opacity !== undefined) props.opacity = o.opacity;
  push('vector.create', {
    parent,
    x: x + bx * s - bx,
    y: y + by * s - by,
    width: bw * s,
    height: bh * s,
    name: `Icon/${name}`,
    path: def,
    props,
  });
}

export function hline(parent, x, y, w, color = C.line, h = 1) {
  rect(parent, { x, y, w, h, r: h / 2, fill: color, name: 'Divider' });
}

// Horizontal "more" dots (three filled circles), cx/cy = centre of the middle dot
export function dots(parent, cx, cy, o = {}) {
  const d = o.d || 4.4, gap = o.gap || 7, color = o.color || C.ink;
  [-gap, 0, gap].forEach((dx, i) => ellipse(parent, {
    x: cx + dx - d / 2, y: cy - d / 2, w: d, h: d, fill: color, name: `Dot ${i + 1}`,
  }));
}

// Centered monogram (cap-height centred vertically)
export function monogram(parent, letter, size, cx, cy, color = '#FFFFFF') {
  text(parent, letter, cx - 40, cy - size * 0.594, {
    width: 80, align: 'center', family: FONT_D, size, weight: 700, color,
  });
}

// Round badge with centred label; cx, cy = centre
export function badge(parent, label, cx, cy, d, bg, o = {}) {
  ellipse(parent, {
    x: cx - d / 2, y: cy - d / 2, w: d, h: d, fill: bg,
    stroke: o.stroke || C.bg, sw: o.sw ?? 2.5, name: `Badge · ${label}`,
  });
  const fs = o.fontSize || 10.5;
  text(parent, label, cx - d / 2, cy - fs * 0.594, {
    width: d, align: 'center', family: FONT_B, size: fs, weight: o.weight || 700, color: o.textColor || '#FFFFFF',
  });
}
