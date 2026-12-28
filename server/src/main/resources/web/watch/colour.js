// Every page is lit in the colour of the title it shows, as in the apps (PageLight.kt). The stylesheet turns the hue
// into the page's shades; this finds it, from the artwork, and remembers it.
import { authHeader } from './store.js';

const KEY = 'mb_colours', KEEP = 400;
const known = new Map((() => { try { return JSON.parse(localStorage.getItem(KEY)) || []; } catch { return []; } })());
const asking = new Map();
const closed = new Set(); // sites that don't let a page read their pictures

const originOf = (url) => { try { return new URL(url).origin; } catch { return ''; } };
export const readable = (url) => !closed.has(originOf(url));
export const isClosed = (url) => closed.add(originOf(url));

/** The hue most of the colourful pixels share, and how much colour there is: 0 to 1. Pixels are RGBA. */
export function measure(pixels) {
  const bins = Array.from({ length: 24 }, () => [0, 0, 0]);
  let chroma = 0, n = 0;
  const lin = (v) => { v /= 255; return v <= 0.04045 ? v / 12.92 : ((v + 0.055) / 1.055) ** 2.4; };
  for (let i = 0; i < pixels.length; i += 4) {
    if (pixels[i + 3] < 128) continue;
    const r = lin(pixels[i]), g = lin(pixels[i + 1]), b = lin(pixels[i + 2]);
    const l = Math.cbrt(0.4122 * r + 0.5363 * g + 0.0515 * b), m = Math.cbrt(0.2119 * r + 0.6807 * g + 0.1074 * b), s = Math.cbrt(0.0883 * r + 0.2817 * g + 0.63 * b);
    const x = 1.978 * l - 2.4286 * m + 0.4506 * s, y = 0.0259 * l + 0.7828 * m - 0.8087 * s, c = Math.hypot(x, y);
    n++; chroma += c;
    const bin = bins[Math.floor(((Math.atan2(y, x) / (2 * Math.PI) + 1) % 1) * 24) % 24];
    bin[0] += c; bin[1] += x; bin[2] += y;
  }
  if (!n) return null;
  const near = (i) => [0, 1, 2].map((k) => bins[(i + 23) % 24][k] / 2 + bins[i][k] + bins[(i + 1) % 24][k] / 2);
  const top = bins.map((_, i) => near(i)).reduce((a, b) => (b[0] > a[0] ? b : a));
  return { hue: Math.round(((Math.atan2(top[2], top[1]) * 180) / Math.PI + 360) % 360), tint: Math.round(Math.min(1, chroma / n / 0.03) * 100) / 100 };
}

function pixels(picture) {
  const c = document.createElement('canvas'); c.width = c.height = 32;
  const g = c.getContext('2d', { willReadFrequently: true });
  g.drawImage(picture, 0, 0, 32, 32);
  return g.getImageData(0, 0, 32, 32).data;
}
const load = (src) => new Promise((ok, no) => {
  const i = new Image();
  i.crossOrigin = 'anonymous'; i.referrerPolicy = 'no-referrer';
  i.onload = () => ok(i); i.onerror = no; i.src = src;
});

async function find(item) {
  // From the poster, as in the apps, so a title has the same colour everywhere.
  for (const url of [item.poster, item.background].filter((u) => /^https?:/.test(u || '')).map((u) => u.replace(/^http:/, 'https:'))) {
    if (readable(url)) try { return measure(pixels(await load(url))); } catch { isClosed(url); }
    // Closed to this page: it comes through the server instead, once, and only its colour is kept.
    try {
      const res = await fetch('/api/relay', { headers: { ...authHeader(), 'X-Relay-Url': url } });
      if (res.ok) return measure(pixels(await createImageBitmap(await res.blob())));
    } catch { /* the next one */ }
  }
  return null;
}

/** The title's { hue, tint }, or null when its artwork can't be read. */
export async function colourOf(item) {
  if (known.has(item.id)) return known.get(item.id);
  if (!item.background && !item.poster) return null;
  if (!asking.has(item.id)) asking.set(item.id, find(item).catch(() => null).finally(() => asking.delete(item.id)));
  const found = await asking.get(item.id);
  if (found) {
    known.set(item.id, found);
    try { localStorage.setItem(KEY, JSON.stringify([...known].slice(-KEEP))); } catch { /* private window */ }
  }
  return found;
}

let lit = null;
/** Lights the page, or one card on it, in the title's colour. What's lit stays so until something else is. */
export async function light(item, node = null) {
  if (!node) lit = item.id;
  const c = await colourOf(item);
  if (!c || (!node && lit !== item.id)) return;
  const { style } = node || document.documentElement;
  style.setProperty('--hue', c.hue); style.setProperty('--tint', c.tint);
}
