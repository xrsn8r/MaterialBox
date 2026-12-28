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

/** "WEB-DL, HEVC, Dolby Vision, Atmos 5.1", from what the addon wrote. */
export function about(o) {
  const all = `${o.label}\n${o.detail || ''}`, first = (list) => list.find(([re]) => new RegExp(`(?<![A-Za-z0-9])(${re})(?![A-Za-z0-9])`, 'i').test(all))?.[1];
  const sound = first([['atmos', 'Atmos'], ['truehd', 'TrueHD'], ['dts-?hd( ?ma)?', 'DTS-HD'], ['dts', 'DTS'], ['eac3|dd\\+|ddp(?:[257]\\.[01])?', 'EAC3'], ['ac3|dd(?:[257]\\.[01])', 'AC3'], ['flac', 'FLAC'], ['opus', 'Opus'], ['aac', 'AAC']]);
  const channels = /(?<![0-9.])([257]\.[01])(?![0-9])/.exec(all)?.[1];
  return [source(all), facts(o).codec, first([['dolby vision|dovi|dv', 'Dolby Vision'], ['hdr10\\+', 'HDR10+'], ['hdr10|hdr', 'HDR']]), [sound, channels].filter(Boolean).join(' ')].filter(Boolean).join(', ');
}
const source = (all) => [['remux', 'Remux'], ['blu-?ray|bdrip', 'BluRay'], ['web-?dl', 'WEB-DL'], ['webrip', 'WEBRip'], ['web', 'WEB'], ['hdtv', 'HDTV'], ['dvd(rip)?', 'DVD']]
  .find(([re]) => new RegExp(`(?<![A-Za-z0-9])(${re})(?![A-Za-z0-9])`, 'i').test(all))?.[1];

/** The quality dial (QualityDial.kt): a long list of files as a few qualities, lowest first, and the file each would play. */
const STEPS = [['Other', 'Unknown'], ['480p', 'Tiny'], ['720p', 'Data'], ['1080p', 'Good'], ['1440p', 'Sharp'], ['4K', 'Best'], ['4K', 'Remux']];
const stepOf = (o) => { const q = o.quality; return !q ? 0 : q >= 2160 ? (source(`${o.label}\n${o.detail || ''}`) === 'Remux' ? 6 : 5) : q >= 1440 ? 4 : q >= 1080 ? 3 : q >= 720 ? 2 : 1; };
export function dial(options, hard = () => false) {
  return STEPS.map(([label, word], i) => {
    const files = options.filter((o) => stepOf(o) === i);
    const ready = files.filter((o) => facts(o).cached !== false);
    return files.length && { label, word, files, pick: ready.find((o) => !hard(o)) || files.find((o) => !hard(o)) || ready[0] || files[0] };
  }).filter(Boolean);
}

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
