// Stream filters, as the apps apply them (shared StreamRanking): the same setting, on every device.
import { library } from './store.js';
import { choices, el } from './ui.js';

const DEFAULTS = { maxSizeGb: null, minQuality: null, maxQuality: null, hiddenCodecs: [], cachedOnly: false, sort: 'ADDON' };
export const prefs = () => ({ ...DEFAULTS, ...library.stored('stream_prefs') });

export function facts(o) {
  const all = `${o.label}\n${o.detail || ''}`, is = (re) => re.test(all);
  const size = [...all.matchAll(/(\d+(?:\.\d+)?)\s?(TB|GB|MB)\b/gi)].pop();
  return {
    quality: o.quality ?? null,
    sizeGb: size ? size[1] * { TB: 1024, GB: 1, MB: 1 / 1024 }[size[2].toUpperCase()] : null,
    codec: is(/\b(hevc|x265|h\.?265)\b/i) ? 'HEVC' : is(/\bav1\b/i) ? 'AV1' : is(/\b(avc|x264|h\.?264)\b/i) ? 'AVC' : is(/\bvp9\b/i) ? 'VP9' : null,
    // AIOStreams marks what the debrid service has with ⚡ and the rest with ⏳; others say [RD+] or [RD download].
    cached: is(/⚡|\[[A-Z]{2,3}\+]/) ? true : is(/⏳|\[[a-z]{2,3} download]/i) ? false : null,
  };
}
/** A stream that doesn't say passes: only what's known to be too big, small or slow is hidden. */
export function passes(f, p) {
  return !((p.maxSizeGb && f.sizeGb > p.maxSizeGb) || (p.minQuality && f.quality && f.quality < p.minQuality) || (p.maxQuality && f.quality > p.maxQuality) ||
    (f.codec && p.hiddenCodecs.includes(f.codec)) || (p.cachedOnly && f.cached === false));
}
export function sorted(options, p = prefs()) {
  const by = { QUALITY: (f) => -(f.quality || 0), SMALLEST: (f) => f.sizeGb ?? 1e9, LARGEST: (f) => -(f.sizeGb ?? -1) }[p.sort];
  return by ? options.map((o) => [by(facts(o)), o]).sort((a, b) => a[0] - b[0]).map(([, o]) => o) : options;
}
export const apply = (options, p = prefs()) => sorted(options.filter((o) => passes(facts(o), p)), p);
/** For playing without asking: within the filters, unless nothing is. */
export const allowed = (options) => { const kept = apply(options); return kept.length ? kept : options; };

const name = (q) => (q === 2160 ? '4K' : q + 'p');
/** The settings, saved as they're changed. */
export function editor() {
  const box = el('div', { class: 'filters' });
  const draw = () => {
    const p = prefs();
    const save = (change) => { library.write([['setting', 'stream_prefs', JSON.stringify({ ...library.stored('stream_prefs'), ...change })]]); draw(); };
    const line = (title, chips) => [el('h3', { text: title }), el('div', { class: 'chips' }, chips.map(([text, on, change]) => el('button', { class: 'chip', 'aria-pressed': String(on), text, onclick: () => save(change) })))];
    const any = (key, values, label) => [null, ...values].map((v) => [v ? label(v) : 'Any', (p[key] || null) === v, { [key]: v }]);
    const steps = [480, 720, 1080, 2160], focus = [...box.querySelectorAll('button')].indexOf(document.activeElement);
    box.replaceChildren(
      ...line('Largest file size', any('maxSizeGb', [2, 5, 10, 20, 40], (g) => g + ' GB')),
      ...line('Highest resolution', any('maxQuality', steps, name)),
      ...line('Lowest resolution', any('minQuality', steps, name)),
      ...line('Hide codecs', ['AV1', 'HEVC', 'AVC', 'VP9'].map((c) => { const off = p.hiddenCodecs.includes(c); return [c, off, { hiddenCodecs: off ? p.hiddenCodecs.filter((x) => x !== c) : [...p.hiddenCodecs, c] }]; })),
      ...line('Sort by', [['Addon order', 'ADDON'], ['Best quality', 'QUALITY'], ['Smallest file', 'SMALLEST'], ['Largest file', 'LARGEST']].map(([t, s]) => [t, p.sort === s, { sort: s }])),
      ...choices([['Cached streams only', { cachedOnly: !p.cachedOnly }, p.cachedOnly, 'Hide what your debrid service would still have to download']], save),
      el('p', { class: 'hint', text: 'These also apply to your other devices.' }));
    if (focus >= 0) box.querySelectorAll('button')[focus]?.focus();
  };
  draw();
  return box;
}
