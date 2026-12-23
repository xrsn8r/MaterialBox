// Openings, endings, recaps and previews of anime episodes, from the same two community databases
// as the apps (shared SkipTimesRepository and AnimeMapping): anime-skip.com by name, then AniSkip
// by MyAnimeList episode. Times are in seconds.
import { library } from './store.js';

export const LABELS = { opening: 'Skip opening', ending: 'Skip ending', recap: 'Skip recap', preview: 'Skip preview' };
const SHARED_ID = 'ZGfO0sMF3eCwLYf8yMSCJjlynwNGRXWE'; // anime-skip.com's public one, for apps without their own
const ARM = 'https://arm.haglund.dev/api/v2';

const memory = new Map();
const once = (key, get) => { if (!memory.has(key)) memory.set(key, get().catch(() => { memory.delete(key); return null; })); return memory.get(key); };
async function json(url, post, headers) {
  const res = await fetch(url, { signal: AbortSignal.timeout(12_000), referrerPolicy: 'no-referrer', credentials: 'omit', ...(post && { method: 'POST', body: JSON.stringify(post), headers: { 'Content-Type': 'application/json', ...headers } }) });
  if (res.status === 404) return null; // nobody has sent times for it
  if (!res.ok) throw new Error('HTTP ' + res.status);
  return res.json();
}

export function segments(item, episode) {
  return once(`${item.id}|${episode.season}|${episode.number}`, async () => {
    const named = await animeSkip(item.title, episode).catch(() => []);
    return named.length ? named : aniSkip(item.id, episode);
  }).then((s) => s || []);
}

// ---------- anime-skip.com ----------

async function animeSkip(title, { season, number }) {
  const id = library.account.get('setting\nanime_skip_client_id')?.value || SHARED_ID;
  const ask = async (query, variables) => (await json('https://api.anime-skip.com/graphql', { query, variables }, { 'X-Client-ID': id }))?.data;
  const show = await once('show|' + title, async () => pickShow((await ask('query($q:String!){searchShows(search:$q,limit:5){id name}}', { q: title }))?.searchShows || [], title));
  if (!show) return [];
  const episodes = await once('episodes|' + show, async () => (await ask('query($id:ID!){findEpisodesByShowId(showId:$id){number season baseDuration timestamps{at type{name}}}}', { id: show }))?.findEpisodesByShowId || []);
  return sections(pickEpisode(episodes || [], season, number));
}
const plain = (s) => (s || '').toLowerCase().replace(/[^\p{L}\p{N}]/gu, '');
export function pickShow(shows, title) {
  const t = plain(title), all = shows.map((s) => [s.id, plain(s.name)]);
  return t ? (all.find(([, n]) => n === t) ?? all.find(([, n]) => n.startsWith(t) || (n.length >= 4 && t.startsWith(n))))?.[0] : undefined;
}
export function pickEpisode(episodes, season, number) {
  const same = episodes.filter((e) => parseInt(e.number) === number && e.timestamps?.length), exact = same.filter((e) => parseInt(e.season) === season);
  return (exact.length ? exact : same.filter((e) => e.season == null || season <= 1)).reduce((a, b) => (b.timestamps.length > (a?.timestamps.length ?? 0) ? b : a), null);
}
/** A mark says where a section starts; it runs until the next one. */
export function sections(ep) {
  const marks = [...(ep?.timestamps || [])].sort((a, b) => a.at - b.at);
  return marks.map((m, i) => ({
    kind: { Intro: 'opening', 'New Intro': 'opening', 'Mixed Intro': 'opening', Credits: 'ending', 'New Credits': 'ending', 'Mixed Credits': 'ending', Recap: 'recap', Preview: 'preview' }[m.type?.name],
    start: m.at, end: marks[i + 1]?.at ?? ep.baseDuration,
  })).filter((s) => s.kind && s.end > s.start);
}

// ---------- AniSkip ----------

async function aniSkip(itemId, { season, number }) {
  const mal = await malEpisode(itemId, season, number);
  if (!mal) return [];
  const got = await json(`https://api.aniskip.com/v2/skip-times/${mal.id}/${mal.episode}?types[]=op&types[]=ed&episodeLength=0`);
  return (got?.results || []).map((r) => ({ kind: { op: 'opening', ed: 'ending' }[r.skipType], start: r.interval?.startTime, end: r.interval?.endTime })).filter((s) => s.kind && s.end > s.start).sort((a, b) => a.start - b.start);
}
async function malEpisode(itemId, season, episode) {
  const [, from, id] = /^(kitsu|tvdb|mal|anilist):(\d+)/.exec(itemId) || [];
  if (!id) return null;
  if (from === 'mal') return { id: +id, episode };
  if (from !== 'tvdb') { const ids = await once(itemId, () => json(`${ARM}/ids?source=${from}&id=${id}`)); return ids?.myanimelist ? { id: ids.myanimelist, episode } : null; }
  // TVDB has the whole show; MyAnimeList an entry for each season, sometimes several.
  const entries = inSeason((await once(itemId, () => json(`${ARM}/thetvdb?id=${id}`))) || [], season);
  const need = entries.slice(0, -1);
  const lengths = need.length ? await once('lengths|' + need, async () => {
    const got = await json('https://graphql.anilist.co', { query: 'query($ids:[Int]){Page(perPage:50){media(idMal_in:$ids,type:ANIME){idMal episodes}}}', variables: { ids: need } });
    return new Map((got?.data?.Page?.media || []).map((m) => [m.idMal, m.episodes]));
  }) : null;
  return split(entries.map((m) => [m, lengths?.get(m) ?? null]), episode);
}
export const inSeason = (entries, season) => entries.filter((e) => e.myanimelist && e['thetvdb-season'] === season && e.media !== 'MOVIE' && (season === 0 || e.media !== 'OVA')).map((e) => e.myanimelist).sort((a, b) => a - b);
export function split(entries, episode) {
  for (const [i, [id, length]] of entries.entries()) {
    if (i === entries.length - 1 || length == null || episode <= length) return { id, episode };
    episode -= length;
  }
  return null;
}

// ---------- the apps' rules for using them (shared PlaybackRules) ----------

/** The one playing now; not worth offering for its last second. */
export const active = (list, at, ignored) => list.find((s) => at >= s.start && at < s.end - 1 && !ignored.has(s));
/** Where the next episode is offered: the known ending, or the last 30 seconds. */
export const creditsAt = (list, duration) => list.find((s) => s.kind === 'ending' && s.start > duration / 2)?.start ?? duration - 30;
