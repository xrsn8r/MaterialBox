// Everything about titles comes from the profile's own addons, asked directly from this browser.
// The rules match shared/…/ContentMapping.kt, so a title has the same ID and labels on every device.
import { library } from './store.js';
import { Refused, waitOf } from './link.js';
import { facts } from './filters.js';

const manifests = new Map();
const memory = new Map();
const STORE = 'addons', FRESH = 60 * 60_000, KEEP = 7 * 24 * 60 * 60_000;
const resting = new Map(); // sites that asked for fewer requests, and until when

// At most a few requests at a time, however many catalogs there are.
let busy = 0;
const waiting = [];
async function turn() { if (busy >= 4) await new Promise((r) => waiting.push(r)); else busy++; }
const done = () => { const next = waiting.shift(); next ? next() : busy--; };

async function getJson(url, { timeout = 25_000 } = {}) {
  await turn();
  try {
    const { origin } = new URL(url), until = resting.get(origin) || 0;
    if (until > Date.now()) throw new Refused(429, Math.ceil((until - Date.now()) / 1000));
    const res = await fetch(url, { referrerPolicy: 'no-referrer', credentials: 'omit', signal: AbortSignal.timeout(timeout) });
    if (res.status === 429) { const wait = waitOf(res); resting.set(origin, Date.now() + wait * 1000); throw new Refused(429, wait); }
    if (!res.ok) throw new Error('HTTP ' + res.status);
    return await res.json();
  } finally { done(); }
}

/** Kept in the browser for an hour, so reloading or going back doesn't ask the addons again. After that, only used if they don't answer. */
function cached(url) {
  const hit = memory.get(url);
  if (hit && Date.now() - hit.at < FRESH) return hit.data;
  const data = (async () => {
    const store = await self.caches?.open(STORE).catch(() => null), old = await store?.match(url).catch(() => null);
    const at = +(old?.headers.get('x-at') || 0);
    if (old && Date.now() - at < FRESH) return old.json();
    try {
      const got = await getJson(url);
      store?.put(url, new Response(JSON.stringify(got), { headers: { 'x-at': String(Date.now()) } })).catch(() => {});
      return got;
    } catch (e) { if (old) return old.json(); throw e; }
  })();
  memory.set(url, { at: Date.now(), data });
  data.catch(() => memory.delete(url));
  return data;
}
export async function forget() { memory.clear(); manifests.clear(); found.clear(); await self.caches?.delete(STORE).catch(() => {}); }
self.caches?.open(STORE).then(async (s) => { for (const k of await s.keys()) { const r = await s.match(k); if (Date.now() - +r?.headers.get('x-at') > KEEP) s.delete(k); } }).catch(() => {});

/** The addons that answer. Throws when there are some and none does, so a lost connection isn't taken for "nothing found". */
export async function installed() {
  let trouble;
  const list = await Promise.all(library.addonUrls.map(async (url) => {
    if (!manifests.has(url)) manifests.set(url, cached(url).then((m) => ({ url, base: url.replace(/\/manifest\.json$/, ''), m })));
    return manifests.get(url).catch((e) => { manifests.delete(url); trouble = e; return null; });
  }));
  if (trouble && !list.some(Boolean)) throw silent(trouble);
  return list.filter(Boolean);
}
const silent = (e) => (e instanceof Refused ? e : new Error("Your addons don't answer. Check your connection, or try again in a minute."));

function resource({ m }, name) {
  for (const r of m.resources || []) {
    if (r === name) return { types: m.types || [], prefixes: m.idPrefixes };
    if (r?.name === name) return { types: r.types || m.types || [], prefixes: r.idPrefixes ?? m.idPrefixes };
  }
  return null;
}
const okPrefix = (r, id) => !r.prefixes || r.prefixes.some((p) => id.startsWith(p));
const okType = (r, type) => !r.types.length || r.types.includes(type);

const required = (c) => new Set([...(c.extra || []).filter((e) => e.isRequired).map((e) => e.name), ...(c.extraRequired || [])]);
const takes = (c, name) => (c.extra || []).some((e) => e.name === name) || (c.extraSupported || []).includes(name);
const browsable = (c) => required(c).size === 0;
const searchable = (c) => takes(c, 'search') && [...required(c)].every((r) => r === 'search');

export const isAnimeId = (id) => /^(kitsu|anilist|mal|anidb):/.test(id);
const kindOf = (type, id) => (type === 'anime' || isAnimeId(id) ? 'ANIME' : type === 'movie' ? 'MOVIE' : 'SERIES');
const text = (v) => (v == null ? undefined : String(v));

const toItem = (p) => ({
  id: p.id, type: p.type, kind: kindOf(p.type, p.id), title: p.name || p.id, poster: p.poster || undefined, background: p.background || undefined,
  description: p.description || undefined, year: text(p.releaseInfo), logo: p.logo || undefined, genres: p.genres || [], runtime: text(p.runtime), rating: text(p.imdbRating),
});

function rowTitle(addon, cat, count) {
  const name = cat.name?.trim() || cat.id, type = cat.type[0].toUpperCase() + cat.type.slice(1);
  const base = name.toLowerCase().includes(type.toLowerCase()) ? name : `${name} · ${type}`;
  return count > 1 ? `${base} (${addon.m.name})` : base;
}

/** Null without titles; when it couldn't be asked, too, unless [failed] takes the reason. */
async function row(addon, cat, count, extra, failed) {
  const part = extra ? '/' + Object.entries(extra).map(([k, v]) => `${k}=${encodeURIComponent(v)}`).join('&') : '';
  try {
    const r = await cached(`${addon.base}/catalog/${encodeURIComponent(cat.type)}/${encodeURIComponent(cat.id)}${part}.json`);
    const seen = new Set();
    const items = (r.metas || []).filter((x) => x?.id && !seen.has(x.id) && seen.add(x.id)).map(toItem);
    return items.length ? { title: rowTitle(addon, cat, count), key: `${addon.url}|${cat.type}|${cat.id}`, items } : null;
  } catch (e) { failed?.push(e); return null; }
}
/** Rows with something in them. Throws when every single one failed. */
async function rowsOf(asks, count) {
  const failed = [], rows = await Promise.all(asks.map(([a, c, extra]) => row(a, c, count, extra, failed)));
  if (failed.length && failed.length === asks.length) throw silent(failed[0]);
  return rows.filter(Boolean);
}

/** Home's rows in the profile's order, without hidden ones. Each is a promise, so they show as they arrive. */
export async function homeRows() {
  const all = await installed();
  const hidden = new Set(library.setting('home_rows_hidden', []));
  const order = library.setting('home_row_order', '').split('\n').filter(Boolean);
  const place = (k) => { const i = order.indexOf(k); return i < 0 ? order.length : i; };
  return all.flatMap((a) => (resource(a, 'catalog') ? (a.m.catalogs || []).filter(browsable).map((c) => ({ key: `${a.url}|${c.type}|${c.id}`, load: () => row(a, c, all.length) })) : []))
    .filter((r) => !hidden.has(r.key))
    .sort((a, b) => place(a.key) - place(b.key));
}

/** Titles that share a genre with this one, from the addons' own catalogs. The same rule as the apps. */
export async function suggestions(d, limit = 12) {
  const types = new Set([d.item.type, d.streamType]), genres = d.genres?.length ? d.genres : d.item.genres;
  if (!genres?.length) return [];
  const asks = (await installed()).flatMap((a) => (resource(a, 'catalog') ? (a.m.catalogs || []).filter((c) => types.has(c.type) && takes(c, 'genre') && [...required(c)].every((r) => r === 'genre')).map((c) => {
    const options = (c.extra || []).find((e) => e.name === 'genre')?.options?.map(String) || [];
    const genre = options.length ? genres.map((g) => options.find((o) => o.toLowerCase() === g.toLowerCase())).find(Boolean) : genres[0];
    return genre && [a, c, genre];
  }) : [])).filter(Boolean).slice(0, 4);
  const rows = await Promise.all(asks.map(([a, c, genre]) => row(a, c, 1, { genre })));
  const seen = new Set([d.item.id]);
  return rows.flatMap((r) => r?.items || []).filter((x) => !seen.has(x.id) && seen.add(x.id)).slice(0, limit);
}

// ---------- genres: the same rules as the apps (Content.kt) ----------

const NOT_GENRES = new Set(['none', 'all', 'any', 'default', 'top', 'popular', 'new', 'trending', 'rating', 'year']);
const genreOptions = (c) => ([...required(c)].every((r) => r === 'genre') && (c.extra || []).find((e) => e.name === 'genre')?.options?.map(String)) || [];
const catalogs = (all) => all.flatMap((a) => (resource(a, 'catalog') ? (a.m.catalogs || []).map((c) => [a, c]) : []));

/** Genres the catalogs can be browsed by, the ones most of them share first. */
export async function genres(limit = 24) {
  const seen = new Map();
  for (const [, c] of catalogs(await installed())) {
    for (const g of new Map(genreOptions(c).map((x) => [x.trim().toLowerCase(), x.trim()])).values()) {
      // Some catalogs put years, sort orders or "None" in the same list.
      if (g.length < 3 || g.length > 24 || /\d/.test(g) || NOT_GENRES.has(g.toLowerCase())) continue;
      const hit = seen.get(g.toLowerCase());
      hit ? hit.count++ : seen.set(g.toLowerCase(), { name: g, count: 1 });
    }
  }
  return [...seen.values()].sort((a, b) => b.count - a.count).slice(0, limit).map((g) => g.name);
}
export async function browse(genre) {
  const all = await installed();
  return rowsOf(catalogs(all).flatMap(([a, c]) => {
    const option = genreOptions(c).find((o) => o.trim().toLowerCase() === genre.toLowerCase());
    return option ? [[a, c, { genre: option }]] : [];
  }), all.length);
}

/** A row that says it's a chart, and is long enough for one, gets numbers. */
export const isChart = (r) => /\b(top|popular|trending|most watched|charts?)\b/i.test(r.title) && r.items.length >= 10;

/** The result that fits best: its exact name, then one that starts with it, then the first. */
export function best(items, query) {
  const q = query.trim().toLowerCase();
  return items.find((i) => i.title.toLowerCase() === q) || items.find((i) => i.title.toLowerCase().startsWith(q)) || items[0];
}

export async function search(query) {
  const all = await installed();
  return rowsOf(catalogs(all).filter(([, c]) => searchable(c)).map(([a, c]) => [a, c, { search: query }]), all.length);
}

export async function details(item) {
  let trouble;
  for (const a of await installed()) {
    const r = resource(a, 'meta');
    if (!r || !okType(r, item.type) || !okPrefix(r, item.id)) continue;
    const meta = await cached(`${a.base}/meta/${encodeURIComponent(item.type)}/${encodeURIComponent(item.id)}.json`).then((x) => x.meta, (e) => { trouble = e; return null; });
    if (meta) return toDetails(item, meta);
  }
  if (item.kind === 'MOVIE') return { item, streamType: 'movie', genres: [], seasons: [], cast: [], movie: { videoId: item.id, season: 0, number: 1, title: item.title, imdbVideoId: item.id.startsWith('tt') ? item.id : undefined } };
  if (trouble) throw silent(trouble);
  throw new Error(`None of your addons have episodes for ${item.title}.`);
}

const strings = (v) => [...new Set((Array.isArray(v) ? v : v ? [v] : []).filter((s) => typeof s === 'string' && s.trim()).map((s) => s.trim()))];

export function toDetails(item, meta) {
  const videos = meta.videos || [];
  const isMovie = meta.type === 'movie' || !videos.length;
  const seasons = new Map();
  if (!isMovie) for (const v of videos) {
    const season = isAnimeId(item.id) ? 1 : v.season ?? 1;
    const imdb = v.imdb_id && v.imdbSeason != null && v.imdbEpisode != null ? `${v.imdb_id}:${v.imdbSeason}:${v.imdbEpisode}` : String(v.id).startsWith('tt') ? v.id : undefined;
    if (!seasons.has(season)) seasons.set(season, []);
    seasons.get(season).push({ videoId: v.id, season, number: v.episode ?? v.number ?? 0, title: v.title || v.name || `Episode ${v.episode ?? ''}`.trim(), thumbnail: v.thumbnail, overview: v.overview || v.description, released: v.released, imdbVideoId: imdb });
  }
  const genres = meta.genres || meta.genre || [];
  return {
    item: { ...item, kind: genres.some((g) => /^anime$/i.test(g)) ? 'ANIME' : item.kind, title: meta.name || item.title, poster: meta.poster || item.poster, background: meta.background || item.background, logo: meta.logo || item.logo },
    streamType: isMovie ? 'movie' : meta.type && meta.type !== 'movie' ? meta.type : 'series',
    description: meta.description || item.description, year: text(meta.releaseInfo) || item.year, runtime: text(meta.runtime), rating: text(meta.imdbRating), genres, cast: strings(meta.cast), directors: strings(meta.director),
    seasons: [...seasons].map(([number, episodes]) => ({ number, label: number === 0 ? 'Specials' : `Season ${number}`, episodes: episodes.sort((a, b) => a.number - b.number) }))
      .sort((a, b) => (a.number === 0) - (b.number === 0) || a.number - b.number),
    movie: isMovie ? { videoId: videos.length === 1 ? videos[0].id : meta.id, season: 0, number: 1, title: meta.name || item.title, imdbVideoId: meta.imdb_id } : null,
  };
}

export function episodeLabel(d, ep) {
  if (d.movie) return 'Movie';
  if (d.seasons.filter((s) => s.number > 0).length <= 1 && ep.season > 0) return `Episode ${ep.number}`;
  return ep.season === 0 ? `Special ${ep.number}` : `S${ep.season} · E${ep.number}`;
}

export function neighbour(d, ep, step) {
  if (d.movie) return null;
  const list = d.seasons.filter((s) => (s.number === 0) === (ep.season === 0)).sort((a, b) => a.number - b.number).flatMap((s) => s.episodes);
  const i = list.findIndex((e) => e.videoId === ep.videoId);
  return i < 0 ? null : list[i + step] ?? null;
}

/** From the number, or from words such as "FHD", which some addons are set to say instead. */
export const quality = (text) => {
  // DTS-HD is a sound format.
  const t = text.normalize('NFKC').toLowerCase().replace(/dts[- ]?hd/g, ''), m = /2160|4k/.exec(t) || /1440|1080|720|576|480|360/.exec(t);
  if (m) return m[0] === '4k' ? 2160 : +m[0];
  return [[/\b(uhd|ultra ?hd)\b/, 2160], [/\b(qhd|2k)\b/, 1440], [/\b(fhd|full ?hd)\b/, 1080], [/\bhd\b/, 720], [/\bsd\b/, 480]].find(([w]) => w.test(t))?.[1] ?? null;
};

/** Links found for an episode stay good for a few minutes, so changing your mind doesn't ask every addon again. */
const found = new Map();
export async function streams(d, ep, again = false) {
  const hit = found.get(ep.videoId);
  if (!again && hit && Date.now() - hit.at < 10 * 60_000) return hit.result;
  const result = await findStreams(d, ep);
  if (result.options.length) found.set(ep.videoId, { at: Date.now(), result });
  return result;
}
async function findStreams(d, ep) {
  const failed = []; let limited = null;
  const lists = await Promise.all((await installed()).map(async (a) => {
    const r = resource(a, 'stream');
    if (!r) return [];
    const type = okType(r, d.streamType) ? d.streamType : r.types.includes('anime') ? 'anime' : d.streamType;
    let broke = false;
    for (const id of new Set([ep.videoId, ep.imdbVideoId].filter((x) => x && okPrefix(r, x)))) {
      try {
        const res = await getJson(`${a.base}/stream/${encodeURIComponent(type)}/${encodeURIComponent(id)}.json`, { timeout: 60_000 });
        const list = (res.streams || []).filter((s) => s.url).map((s) => {
          const label = (s.name || a.m.name).replace(/\n/g, ' ').trim(), detail = (s.title || s.description || '').trim();
          return { addon: a.m.name, label, detail, url: s.url, headers: s.behaviorHints?.proxyHeaders?.request, filename: s.behaviorHints?.filename,
            subtitles: (s.subtitles || []).filter((x) => x?.url), quality: quality(`${label} ${detail}`) };
        });
        if (list.length) return list;
      } catch (e) { broke = true; if (e instanceof Refused) limited = e; }
    }
    if (broke) failed.push(a.m.name);
    return [];
  }));
  return { options: lists.flat(), failed, limited };
}

/** What this browser may struggle with, from the stream's own description. */
export function warning(o) {
  const t = `${o.label} ${o.detail} ${o.filename || ''}`.toLowerCase();
  const can = (codec) => !!(self.ManagedMediaSource || self.MediaSource)?.isTypeSupported(`video/mp4; codecs="${codec}"`);
  if (/\b(hevc|x265|h\.?265)\b/.test(t) && !can('hvc1.2.4.L120.B0')) return "This browser can't show HEVC";
  if (/\bav1\b/.test(t) && !can('av01.0.08M.10')) return "This browser can't show AV1";
  if (/\bdts\b/.test(t) && !/\b(aac|ddp?|eac3|ac3|atmos|opus|flac)\b/.test(t)) return "Browsers can't play DTS sound";
  return null;
}

const words = (o) => new Set(`${o.label} ${o.detail}`.toLowerCase().split(/[^a-z0-9]+/).filter((w) => w.length > 1 && /[a-z]/.test(w)));
/** The stream most like the one just watched: same addon, quality and release. */
export function similar(previous, options) {
  const a = words(previous);
  const score = (o) => (o.addon === previous.addon ? 100 : 0) + (o.quality && o.quality === previous.quality ? 50 : 0) + (a.size ? (40 * [...words(o)].filter((w) => a.has(w)).length) / a.size : 0) - (warning(o) ? 200 : 0) - (facts(o).cached === false ? 150 : 0);
  return options.map((o, i) => [score(o), -i, o]).sort((x, y) => y[0] - x[0] || y[1] - x[1])[0]?.[2];
}
