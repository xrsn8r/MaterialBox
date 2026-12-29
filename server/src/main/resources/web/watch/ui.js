import { isClosed, readable } from './colour.js';

// Small building blocks. Text from addons is only ever set as text, never as HTML.
export function el(tag, attrs = {}, ...children) {
  const node = document.createElement(tag);
  for (const [k, v] of Object.entries(attrs)) {
    if (v == null || v === false) continue;
    if (k === 'class') node.className = v;
    else if (k === 'text') node.textContent = v;
    else if (k.startsWith('on')) node.addEventListener(k.slice(2), v);
    else if (k.startsWith('--')) node.style.setProperty(k, v);
    else node.setAttribute(k, v === true ? '' : v);
  }
  node.append(...children.flat(Infinity).filter((c) => c != null && c !== false));
  return node;
}

const ICONS = {
  home: 'M6 19h3v-6h6v6h3v-9l-6-4.5L6 10zm-2 2V9l8-6 8 6v12h-7v-6h-2v6z',
  search: 'm19.6 21-6.3-6.3A6.5 6.5 0 1 1 14.7 13.300l6.3 6.3zM9.500 14a4.500 4.500 0 1 0 0-9 4.500 4.500 0 0 0 0 9z',
  library: 'M5 21V5q0-.8.6-1.4T7 3h10q.8 0 1.4.6T19 5v16l-7-3zm2-3.050 5-2.150 5 2.150V5H7z',
  saved: 'M5 21V5q0-.8.6-1.4T7 3h10q.8 0 1.400.600T19 5v16l-7-3z', down: 'm12 15.400-6-6L7.400 8l4.600 4.600L16.600 8 18 9.400z',
  play: 'M8 19V5l11 7z', pause: 'M14 19V5h4v14zm-8 0V5h4v14z',
  add: 'M11 19v-6H5v-2h6V5h2v6h6v2h-6v6z', check: 'm9.550 18-5.700-5.700 1.425-1.425L9.550 15.150l9.175-9.175L20.150 7.400z',
  close: 'M6.400 19 5 17.600l5.600-5.600L5 6.400 6.400 5l5.600 5.600L17.600 5 19 6.400 13.400 12l5.600 5.600-1.400 1.400-5.600-5.600z',
  back: 'm7.825 13 5.600 5.600L12 20l-8-8 8-8 1.425 1.400-5.600 5.600H20v2z',
  next: 'M16.500 18V6h2v12zm-11 0V6l9 6z',
  back10: 'M12 22a9 9 0 0 1-9-9h2a7 7 0 1 0 7-7h-.150l1.550 1.550L12 9 8 5l4-4 1.400 1.450L11.850 4H12a9 9 0 0 1 0 18zm-3.200-5.500v-4.750H7.500V10.500h2.550v6zm4 0q-.450 0-.720-.270t-.270-.720v-4q0-.450.270-.730t.730-.280h2q.450 0 .730.280t.270.730v4q0 .450-.270.720t-.730.270zm.510-1.250h1v-3.500h-1z',
  fwd10: 'M12 22a9 9 0 0 1 0-18h.150L10.600 2.450 12 1l4 4-4 4-1.400-1.450L12.150 6H12a7 7 0 1 0 7 7h2a9 9 0 0 1-9 9zm-3.200-5.500v-4.750H7.500V10.500h2.550v6zm4 0q-.450 0-.720-.270t-.270-.720v-4q0-.450.270-.730t.730-.280h2q.450 0 .730.280t.270.730v4q0 .450-.270.720t-.730.270zm.510-1.250h1v-3.500h-1z',
  tune: 'M11 21v-6h2v2h8v2h-8v2zm-8-2v-2h6v2zm4-4v-2H3v-2h4V9h2v6zm4-2v-2h10v2zm4-4V3h2v2h4v2h-4v2zM3 7V5h10v2z',
  full: 'M5 19v-5h2v3h3v2zm0-9V5h5v2H7v3zm9 9v-2h3v-3h2v5zm3-9V7h-3V5h5v5z',
  volume: 'M14 20.700v-2.050a7 7 0 0 0 0-13.300V3.300a9 9 0 0 1 0 17.400zM3 15V9h4l5-5v16l-5-5zm11 1V7.950a4.500 4.500 0 0 1 0 8.050z',
  muted: 'M3 15V9h4l5-5v16l-5-5zm12.400.600L14 14.200l2.200-2.200L14 9.800l1.400-1.400 2.200 2.200 2.200-2.200 1.400 1.400L19 12l2.200 2.200-1.400 1.400-2.200-2.200z',
  erase: 'M22 3H7q-.7 0-1.200.700L0 12l5.800 8.300q.5.700 1.200.700h15a2 2 0 0 0 2-2V5a2 2 0 0 0-2-2zm-3 12.600L17.600 17 14 13.400 10.400 17 9 15.600 12.600 12 9 8.400 10.400 7 14 10.600 17.600 7 19 8.400 15.400 12z',
  lock: 'M6 22q-.8 0-1.400-.600T4 20V10q0-.8.600-1.400T6 8h1V6a5 5 0 0 1 10 0v2h1q.8 0 1.400.600T20 10v10q0 .8-.600 1.400T18 22zM9 8h6V6a3 3 0 0 0-6 0z',
  info: 'M11 17h2v-6h-2zm1-8a1 1 0 1 0 0-2 1 1 0 0 0 0 2zm0 13a10 10 0 1 1 0-20 10 10 0 0 1 0 20zm0-2a8 8 0 1 0 0-16 8 8 0 0 0 0 16z',
  palette: 'M12 3a9 9 0 0 0 0 18c.83 0 1.5-.67 1.5-1.5 0-.39-.15-.74-.39-1.01-.23-.26-.38-.61-.38-.99 0-.83.67-1.5 1.5-1.5H16c2.76 0 5-2.24 5-5 0-4.42-4.03-8-9-8zm-5.5 9a1.5 1.5 0 1 1 0-3 1.5 1.5 0 0 1 0 3zm3-4a1.5 1.5 0 1 1 0-3 1.5 1.5 0 0 1 0 3zm5 0a1.5 1.5 0 1 1 0-3 1.5 1.5 0 0 1 0 3zm3 4a1.5 1.5 0 1 1 0-3 1.5 1.5 0 0 1 0 3z',
  playback: 'M12 2a10 10 0 1 0 0 20 10 10 0 0 0 0-20zm-2 14.500v-9l6 4.500z',
  refresh: 'M17.650 6.350A7.960 7.960 0 0 0 12 4a8 8 0 1 0 7.730 10h-2.080A6 6 0 1 1 12 6c1.660 0 3.140.690 4.220 1.780L13 11h7V4z',
  devices: 'M20 18a2 2 0 0 0 2-2V6a2 2 0 0 0-2-2H4a2 2 0 0 0-2 2v10a2 2 0 0 0 2 2H0v2h24v-2zM4 6h16v10H4z',
  people: 'M16 11a3 3 0 1 0 0-6 3 3 0 0 0 0 6zm-8 0a3 3 0 1 0 0-6 3 3 0 0 0 0 6zm0 2c-2.330 0-7 1.170-7 3.500V19h14v-2.500C15 14.170 10.330 13 8 13zm8 0c-.290 0-.620.020-.970.050 1.160.840 1.970 1.970 1.970 3.450V19h6v-2.500c0-2.330-4.670-3.500-7-3.500z',
  out: 'm17 7-1.410 1.410L18.170 11H8v2h10.170l-2.580 2.580L17 17l5-5zM4 5h8V3H4a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h8v-2H4z',
  history: 'M13 3a9 9 0 0 0-9 9H1l3.890 3.890.070.140L9 12H6a7 7 0 1 1 2.050 4.950l-1.420 1.420A9 9 0 1 0 13 3zm-1 5v5l4.280 2.540.720-1.210-3.500-2.080V8z',
  more: 'M12 20a2 2 0 1 1 0-4 2 2 0 0 1 0 4zm0-6a2 2 0 1 1 0-4 2 2 0 0 1 0 4zm0-6a2 2 0 1 1 0-4 2 2 0 0 1 0 4z',
};
export function icon(name) {
  const NS = 'http://www.w3.org/2000/svg';
  const svg = document.createElementNS(NS, 'svg'), path = document.createElementNS(NS, 'path');
  svg.setAttribute('viewBox', '0 0 24 24'); svg.setAttribute('aria-hidden', 'true');
  path.setAttribute('d', ICONS[name]); svg.append(path);
  return svg;
}
export const iconButton = (name, label, onclick, cls = '') => el('button', { class: 'round ' + cls, 'aria-label': label, title: label, onclick }, icon(name));
export const pill = (label, onclick, { cls = 'tonal', ic, disabled } = {}) => el('button', { class: 'pill ' + cls, onclick, disabled }, ic && icon(ic), el('span', { text: label }));
export const argb = (n) => '#' + (Number(n) & 0xffffff).toString(16).padStart(6, '0');

/** An image that simply isn't there when it fails to load. */
export function img(src, cls, alt = '') {
  if (!src || !(src === '../icon.svg' || /^https?:/.test(src))) return null;
  const i = el('img', { class: cls, src: src.replace(/^http:/, 'https:'), alt, loading: 'lazy', decoding: 'async', referrerpolicy: 'no-referrer' });
  i.addEventListener('error', () => i.remove());
  return i;
}

/** A wide picture, asked for so that its colour can be read too, where its site allows that. */
export function picture(src, cls) {
  const i = img(src, cls);
  if (!i || !readable(i.src)) return i;
  const url = i.src, plain = i.cloneNode();
  i.crossOrigin = 'anonymous'; i.src = url;
  plain.addEventListener('error', () => plain.remove());
  // In place of the listener img() added, which would take it away.
  i.addEventListener('error', (e) => { e.stopImmediatePropagation(); isClosed(url); i.replaceWith(plain); }, { capture: true });
  return i;
}

export const message = (title, text, ...more) => el('section', { class: 'message' }, el('h2', { text: title }), el('p', { text }), more);

export function toast(text) {
  const t = document.getElementById('toast');
  t.textContent = text; t.classList.add('show');
  clearTimeout(toast.timer);
  toast.timer = setTimeout(() => t.classList.remove('show'), 4000);
}

/** A sheet of choices or anything else; resolves with what [close] was given, or undefined. */
export function dialog(title, build, note) {
  const d = document.getElementById('dialog');
  if (d.open) d.close();
  return new Promise((resolve) => {
    let result, done = false;
    // An answer that comes after it was closed mustn't close whatever is open by then.
    const close = (v) => { if (done) return; result = v; d.close(); };
    d.replaceChildren(el('header', {}, el('div', {}, el('h2', { text: title }), note && el('p', { text: note })), iconButton('close', 'Close', () => close())), el('div', { class: 'content' }, build(close)));
    d.onclick = (e) => { if (e.target === d) close(); };
    d.onclose = () => { done = true; d.replaceChildren(); resolve(result); };
    d.showModal();
  });
}
export const choices = (list, close) => list.map(([label, value, on, detail]) => el('button', { class: 'choice', 'aria-pressed': on == null ? null : String(!!on), onclick: () => close(value) },
  el('span', {}, el('b', { text: label }), detail && el('small', { text: detail })), on && icon('check')));

/** "9 min left", as everywhere in the apps. */
export function left(e) {
  const m = Math.max(1, Math.round((e.durationMs - e.positionMs) / 60_000));
  return m >= 60 ? `${Math.floor(m / 60)} h ${m % 60} min left` : `${m} min left`;
}

export function clock(s) {
  s = Math.max(0, Math.floor(s || 0));
  const h = Math.floor(s / 3600), m = Math.floor(s / 60) % 60, x = String(s % 60).padStart(2, '0');
  return h ? `${h}:${String(m).padStart(2, '0')}:${x}` : `${m}:${x}`;
}
