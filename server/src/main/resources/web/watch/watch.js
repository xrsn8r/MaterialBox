// The page around the video: title, buttons, episodes, details, what to watch next, and the glow.
import { library } from './store.js';
import * as addons from './addons.js';
import { choices, dialog, el, icon, img, pill, toast } from './ui.js';

let open = false; // the Episodes box on narrow screens; stays as it was from one episode to the next

/** Builds the parts for what's playing. They follow changes from other devices until [signal] aborts. */
export function watchPage({ details: d, episode: ep }, { playNow, link, streams }, signal) {
  const head = el('section', { class: 'now' }), about = el('section', { class: 'info' });
  const box = el('section', { class: 'box', hidden: !!d.movie }), more = el('section', { class: 'more', hidden: true });
  const item = d.item, label = d.movie ? '' : addons.episodeLabel(d, ep);
  let season = d.movie ? null : d.seasons.find((s) => s.episodes.some((e) => e.videoId === ep.videoId)) || d.seasons[0];

  const drawHead = () => {
    const saved = library.has('watchlist', item.id), seen = library.isWatched(item.id, ep.videoId);
    head.replaceChildren(el('h1', { text: d.movie ? item.title : ep.title }),
      el('p', { class: 'facts' }, d.movie ? [d.year || item.year, d.runtime].filter(Boolean).join(' · ') : [el('a', { href: link(item), text: item.title }), ` · ${label}`]),
      el('div', { class: 'actions' },
        pill(saved ? 'Saved' : 'Watchlist', () => toast(library.toggleWatchlist(item) ? 'Added to your watchlist' : 'Removed from your watchlist'), { ic: saved ? 'saved' : 'library' }),
        pill(seen ? 'Watched' : 'Mark watched', () => library.setWatched(item.id, [ep.videoId], !seen), { ic: 'check' }),
        pill('Streams', streams, { ic: 'tune' })));
  };

  const list = el('div', { class: 'eps' });
  const reveal = () => { const now = list.querySelector('[aria-current]'); list.scrollTop = now ? now.offsetTop - 8 : 0; };
  const drawEpisodes = () => {
    if (d.movie) return;
    const at = list.scrollTop, i = season.episodes.findIndex((e) => e.videoId === ep.videoId);
    list.replaceChildren(...season.episodes.map((e) => {
      const seen = library.isWatched(item.id, e.videoId), going = library.entry(item.id, e.videoId), now = e.videoId === ep.videoId;
      return el('button', { class: 'ep', 'aria-current': now ? 'true' : null, onclick: () => { if (!now) playNow(d, e); } },
        el('span', { class: 'art' }, img(e.thumbnail || item.background, ''), seen && el('span', { class: 'badge seen', title: 'Watched' }, icon('check')), !seen && going && el('i', { class: 'bar', '--share': Math.min(100, (100 * going.positionMs) / going.durationMs) + '%' })),
        el('span', {}, el('b', { text: `${e.number}. ${e.title}` }), el('small', { text: now ? 'Now playing' : seen ? 'Watched' : '' })));
    }));
    const pickSeason = async () => {
      const s = await dialog('Season', (close) => choices(d.seasons.map((x) => [x.label, x, x === season]), close));
      if (s) { season = s; drawEpisodes(); reveal(); }
    };
    box.classList.toggle('open', open);
    box.replaceChildren(el('div', { class: 'top' },
      el('button', { class: 'fold', 'aria-expanded': String(open), onclick: () => { open = !open; drawEpisodes(); reveal(); } },
        el('span', {}, el('h2', { text: 'Episodes' }), el('small', { text: i < 0 ? season.label : `${i + 1} of ${season.episodes.length}` })), icon('down')),
      d.seasons.length > 1 && pill(season.label, pickSeason)), list);
    list.scrollTop = at;
  };

  const text = d.description || item.description;
  about.replaceChildren(...[
    el('p', { class: 'facts', text: [!d.movie && (d.year || item.year), ...(d.genres || item.genres || []).slice(0, 4), (d.rating || item.rating) && `★ ${d.rating || item.rating}`].filter(Boolean).join(' · ') }),
    !d.movie && ep.overview && el('p', { text: ep.overview }),
    text && el('p', { class: 'about', text, onclick: (e) => e.currentTarget.classList.toggle('open') }),
    d.cast?.length && el('p', { class: 'cast', text: 'With ' + d.cast.slice(0, 6).join(', ') })].filter(Boolean));

  drawHead(); drawEpisodes();
  library.addEventListener('change', () => { drawHead(); drawEpisodes(); }, { signal });

  let asked = false;
  /** Asked for once the video plays, so it never holds the stream up. */
  const loadMore = async () => {
    if (asked) return;
    asked = true;
    const items = await addons.suggestions(d).catch(() => []);
    if (signal.aborted || !items.length) return;
    more.replaceChildren(el('h2', { text: 'Watch next' }), ...items.map((x) => el('a', { class: 'ep', href: link(x) },
      el('span', { class: 'art' }, img(x.background || x.poster, '')), el('span', {}, el('b', { text: x.title }), el('small', { text: [x.year, ...x.genres.slice(0, 2)].filter(Boolean).join(' · ') })))));
    more.hidden = false;
  };
  return { head, about, box, more, reveal, loadMore };
}

/** The video's own colours, drifting slowly around it. A few dozen pixels, stretched and blurred by CSS. */
export function glow(video, active, signal) {
  const canvas = el('canvas', { width: 32, height: 18 }), g = canvas.getContext('2d');
  // Safari ignores blending when it draws a video, so each frame is taken here first.
  const frame = el('canvas', { width: 32, height: 18 }), f = frame.getContext('2d');
  const box = el('div', { class: 'glow', 'aria-hidden': 'true' }, canvas);
  let any = false;
  const timer = setInterval(() => {
    box.hidden = library.setting('ambient_mode', true) === false;
    if (box.hidden || document.hidden || video.readyState < 2 || !video.videoWidth || (video.paused && any) || !active()) return;
    // About five seconds to settle on a new scene; straight away for the first picture.
    g.globalAlpha = any ? 0.07 : 1;
    try { f.drawImage(video, 0, 0, 32, 18); g.drawImage(frame, 0, 0); any = true; } catch { /* no picture yet */ }
  }, 250);
  signal.addEventListener('abort', () => clearInterval(timer));
  return box;
}
