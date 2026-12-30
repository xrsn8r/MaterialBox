// Home, Search, Library and the title page, in the phone app's look (docs/DESIGN.md, "The phone's pages").
import { library } from './store.js';
import * as addons from './addons.js';
import { light } from './colour.js';
import { choices, dialog, el, icon, iconButton, img, left, message, picture, pill, toast } from './ui.js';
import { watching } from './player.js';
import { nextUp, pickStream, playLabel, playNow, playTitle } from './start.js';

const page = document.getElementById('page');
/** The open page: its address, and how to draw it again when something changed on another device. */
export const here = { shown: null, redraw: null };

const known = new Map(); // titles seen this visit, so a page can draw before its details arrive
export const link = (item) => { known.set(item.id, item); return `#title/${encodeURIComponent(item.type)}/${encodeURIComponent(item.id)}`; };
const open = (item) => { location.hash = link(item); };
const retry = () => pill('Try again', () => dispatchEvent(new Event('hashchange')), { cls: 'filled' });
const still = () => matchMedia('(prefers-reduced-motion: reduce)').matches;

// ---------- cards and rows ----------

const poster = (item, note) => el('a', { class: 'poster', href: link(item), title: note ? `${item.title}: ${note}` : null }, el('span', { class: 'art' }, el('span', { class: 'name', text: item.title }), img(item.poster, '')), el('span', { class: 'caption', text: item.title }), note && el('small', { text: note }));
const row = (title, cards, cls = '') => el('section', { class: 'row ' + cls }, el('h2', { text: title }), el('div', { class: 'scroller', tabindex: -1 }, cards));
/** Ten with big numbers behind them. */
const ranked = (title, items) => row(title, items.slice(0, 10).map((x, i) => el('div', { class: 'place' }, el('span', { class: 'number', 'aria-hidden': 'true', text: i + 1 }), poster(x))), 'ranked');
const rowOf = (r, numbered) => (numbered ? ranked(r.title, r.items) : row(r.title, r.items.map((x) => poster(x))));

/** The title as its logo when there is one, always readable by screen readers. */
function heading(x, tag = 'h1') {
  const h = el(tag, { class: 'title', text: x.title });
  if (x.logo) { const l = img(x.logo, 'logo', x.title); if (l) { l.loading = 'eager'; l.addEventListener('error', () => h.replaceChildren(x.title)); h.replaceChildren(l); } }
  return h;
}
/** "S1·E4 · 2024 · Mystery · IMDb 8.4", its first part in the page's colour when [lit]. */
const facts = (lit, ...rest) => el('p', { class: 'facts' }, lit && el('b', { text: lit }), (lit ? ' · ' : '') + rest.filter(Boolean).join(' · '));
const yearOf = (x) => x.year;
const rated = (x) => x.rating && `IMDb ${x.rating}`;
const share = (e) => Math.min(100, (100 * e.positionMs) / e.durationMs) + '%';
const saveButton = (item) => { const on = library.has('watchlist', item.id); return el('button', { class: 'round glass', 'aria-pressed': String(on), 'aria-label': on ? 'Remove from watchlist' : 'Add to watchlist', title: on ? 'In your watchlist' : 'Add to watchlist', onclick: () => toast(library.toggleWatchlist(item) ? 'Added to your watchlist' : 'Removed from your watchlist') }, icon(on ? 'saved' : 'library')); };

// ---------- Home: a living picture ----------

/** One picture the size of the screen, and a row of cards that change it: what you're watching first, then what's featured. */
function living() {
  const words = el('div', { class: 'words' }), art = el('div', { class: 'art-of' }), deck = el('div', { class: 'deck scroller', tabindex: -1 });
  const box = el('section', { class: 'hero', 'aria-label': 'Featured', hidden: true }, art, words, deck);
  let cards = [], at = -1, timer, dragging = false, touched = false, lastTouch = -1e4, mouse = '';
  const key = (c) => (c.entry ? 'go ' : '') + c.item.id;

  const say = (c, more = {}) => {
    const x = { ...more, ...JSON.parse(JSON.stringify(c.item)) }, about = x.description || more.description;
    words.replaceChildren(el('a', { href: link(c.item), class: 'to' }, heading(x, 'h2')),
      facts(c.entry && c.entry.episodeLabel !== 'Movie' && c.entry.episodeLabel, yearOf(x), ...(x.genres || []).slice(0, 2), rated(x)), el('p', { class: 'about', text: about || '' }));
  };
  const act = (c) => (c.entry ? playTitle(c.item, c.entry.videoId) : open(c.item));
  const select = (i, scroll) => {
    const c = cards[i];
    if (!c || i === at) return;
    at = i;
    [...deck.children].forEach((n, k) => { n.classList.toggle('current', k === i); n.firstChild.setAttribute('aria-current', String(k === i)); });
    const old = [...art.children], now = picture(c.item.background || c.item.poster, 'back');
    if (now) now.loading = 'eager';
    art.append(now || ''); setTimeout(() => old.forEach((o) => o.remove()), 450);
    say(c); light(c.item);
    // What's saved with your progress has no description.
    if (!c.item.description) addons.details(c.item).then((d) => { if (cards[at] === c) say(c, { ...d.item, description: d.description, rating: d.rating }); }, () => {});
    if (scroll) { const n = deck.children[i]; deck.scrollTo({ left: n.offsetLeft - deck.firstChild.offsetLeft, behavior: still() ? 'instant' : 'smooth' }); }
    turn();
  };
  // Featured titles take turns; what you're watching stays put.
  const turn = () => {
    clearTimeout(timer);
    timer = setTimeout(() => {
      if (!box.isConnected) return;
      const first = cards.findIndex((c) => !c.entry);
      if (document.hidden || watching() || still() || dragging || scrollY > 200 || cards[at]?.entry || cards.length - first < 2 || box.matches(':hover, :focus-within') || document.getElementById('dialog').open) return turn();
      select(at + 1 < cards.length ? at + 1 : first, true);
    }, 8000);
  };

  const card = (c, i) => {
    const e = c.entry;
    const go = el('button', { class: 'art', 'aria-label': e ? `Resume ${c.item.title}, ${e.episodeLabel}` : `Open ${c.item.title}`, onpointerdown: (ev) => { touched = ev.pointerType === 'touch'; }, onkeydown: () => { touched = false; }, onclick: () => {
      // A finger chooses first and opens second; a mouse has already chosen by being there.
      if (at !== i && touched) select(i, true); else act(c);
    }, onfocus: (ev) => { if (ev.target.matches(':focus-visible')) select(i, true); } },
    img(c.item.background || c.item.poster, ''), el('span', { class: 'on' }, el('b', { text: c.item.title }), el('small', { text: e ? left(e) : c.item.genres.slice(0, 2).join(' · ') || c.item.year || '' })),
    el('span', { class: 'badge' }, icon('play')), e && el('i', { class: 'bar', '--share': share(e) }));
    const node = el('div', { class: 'wide' }, go, e && iconButton('close', `Remove ${c.item.title} from Continue watching`, () => { library.removeFromContinue(c.item.id); toast('Removed from Continue watching'); }, 'remove'));
    // Only a mouse that really moved: cards also slide under one that's still, and a tap leaves a pretend one behind.
    let rest = null;
    node.addEventListener('pointermove', (ev) => { const spot = `${ev.clientX} ${ev.clientY}`, moved = mouse && spot !== mouse; mouse = spot; if (ev.pointerType === 'mouse' && moved && performance.now() - lastTouch > 1000) rest ??= setTimeout(() => select(i), 180); });
    node.addEventListener('pointerleave', () => { clearTimeout(rest); rest = null; });
    return node;
  };
  deck.addEventListener('touchstart', () => { dragging = true; lastTouch = performance.now(); }, { passive: true });
  let settle;
  deck.addEventListener('scroll', () => {
    if (!dragging) return;
    clearTimeout(settle);
    settle = setTimeout(() => {
      dragging = false;
      const x = deck.scrollLeft + deck.firstChild.offsetLeft;
      select([...deck.children].reduce((best, n, i, all) => (Math.abs(n.offsetLeft - x) < Math.abs(all[best].offsetLeft - x) ? i : best), 0));
    }, 120);
  }, { passive: true });
  // The picture itself can be swiped too.
  let from = null;
  box.addEventListener('pointerdown', (e) => { from = e.pointerType === 'touch' && !deck.contains(e.target) ? e : null; });
  box.addEventListener('pointerup', (e) => { if (!from) return; const x = e.clientX - from.clientX, y = e.clientY - from.clientY; from = null; if (Math.abs(x) > 40 && Math.abs(x) > Math.abs(y) * 1.5) select(Math.max(0, Math.min(cards.length - 1, at + (x < 0 ? 1 : -1))), true); });

  const set = (list) => {
    const was = cards[at] && key(cards[at]), scrolled = deck.scrollLeft;
    cards = list; at = -1; box.hidden = !list.length;
    deck.replaceChildren(...list.map(card));
    if (!list.length) return;
    deck.scrollLeft = scrolled;
    const same = list.findIndex((c) => key(c) === was);
    if (same < 0) { art.replaceChildren(); select(0); return; }
    at = same; deck.children[same].classList.add('current'); deck.children[same].firstChild.setAttribute('aria-current', 'true');
  };
  return { box, set };
}

export async function homePage(live, notice) {
  if (!library.addonUrls.length) { page.replaceChildren(message('No addons yet', 'Add one to this profile to see titles here.', pill('Manage addons', () => { location.href = '../'; }, { cls: 'filled' }))); return; }
  const top = living(), ask = el('div'), mine = el('div'), rest = el('div', {}, el('div', { class: 'spinner' }));
  let featured = [];
  page.replaceChildren(top.box, ask, mine, rest);
  notice(ask);
  let before;
  const own = () => {
    const going = library.continuing.slice(0, 20), ai = library.setting('ai_on_home', true) !== false ? library.stored('ai_suggestions')?.rows || [] : [];
    const now = JSON.stringify([going, featured.map((f) => f.id), ai]);
    if (now === before) return;
    before = now;
    top.set([...going.map((entry) => ({ item: entry.item, entry })), ...featured.filter((f) => !going.some((g) => g.item.id === f.id)).map((item) => ({ item }))]);
    mine.replaceChildren(...ai.map((r) => row(r.heading, r.picks.map((p) => poster(p.item, p.reason)), 'picks')));
  };
  own();
  here.redraw = own;
  let rows;
  // What you were watching stays on the page.
  try { rows = await addons.homeRows(); }
  catch (e) { if (live()) rest.replaceChildren(message("Couldn't load your catalogs", e.message, retry())); return; }
  if (!live()) return;
  const slots = rows.map(() => el('div', { class: 'slot' }));
  rest.replaceChildren(...slots);
  const heroHidden = new Set(library.setting('hero_hidden_catalogs', []));
  // Rows are fetched as they come near the screen, not all at once.
  let waiting = rows.length, any = false, chart = null;
  const fetched = rows.map(() => { let go; const p = new Promise((r) => { go = r; }); return { p, go }; });
  const near = new IntersectionObserver((seen) => {
    for (const x of seen) if (x.isIntersecting) { near.unobserve(x.target); load(slots.indexOf(x.target)); }
  }, { rootMargin: '500px' });
  const load = async (i) => {
    const got = await rows[i].load();
    if (!live()) { near.disconnect(); return; }
    if (got && chart == null && addons.isChart(got)) chart = i;
    got ? slots[i].replaceWith(rowOf(got, chart === i)) : slots[i].remove();
    any ||= !!got; fetched[i].go(got);
    if (!--waiting && !any) rest.replaceChildren(message("Couldn't load your catalogs", 'Your addons may be offline, or asking for fewer requests. Give it a minute.', retry()));
  };
  slots.forEach((x) => near.observe(x));
  const forHero = rows.map((r, i) => [r, i]).filter(([r]) => !heroHidden.has(r.key)).slice(0, 3);
  for (const [, i] of forHero) { near.unobserve(slots[i]); load(i); }
  const some = (await Promise.all(forHero.map(([, i]) => fetched[i].p))).filter(Boolean).flatMap((r) => r.items.slice(0, 3));
  if (!live()) return;
  const seen = new Set();
  featured = some.filter((i) => i.background && !seen.has(i.id) && seen.add(i.id)).slice(0, 8);
  own();
}

// ---------- Search ----------

const RECENT = 'recent_searches';
/** A JSON list, as the apps keep it; Windows used to save plain lines. */
const recents = () => {
  const list = String(library.setting(RECENT, '') || '').split('\n').flatMap((l) => { try { return l.startsWith('[') ? JSON.parse(l) : [l]; } catch { return [l]; } });
  const seen = new Set();
  return list.filter((q) => typeof q === 'string' && q.trim() && !seen.has(q.toLowerCase()) && seen.add(q.toLowerCase()));
};
const keepRecents = (list) => library.write([['setting', RECENT, JSON.stringify(list.slice(0, 10))]], { quiet: true });

const HUES = [['action', 40], ['adventure', 95], ['animation', 305], ['anime', 210], ['comedy', 80], ['crime', 265], ['documentary', 175], ['drama', 130], ['family', 115], ['fantasy', 290], ['horror', 25], ['music', 335], ['mystery', 275], ['romance', 0], ['sci', 235], ['slice', 155], ['sport', 145], ['supernatural', 315], ['thriller', 250], ['war', 65], ['western', 55], ['history', 70]];
const hueOf = (genre) => { const g = genre.toLowerCase(); return HUES.find(([w]) => g.includes(w))?.[1] ?? [...g].reduce((h, c) => (h * 31 + c.charCodeAt(0)) % 360, 7); };
const KINDS = { MOVIE: 'Films', SERIES: 'Shows', ANIME: 'Anime' };

export async function searchPage(query, live) {
  const results = el('div', { 'aria-live': 'polite', class: 'found' }), title = el('h1', { class: 'screen', text: 'Search' });
  let timer, latest = 0, last = null, browsing;
  const input = el('input', { type: 'search', placeholder: 'Anime, films and shows', 'aria-label': 'Search', value: query, enterkeyhint: 'search',
    oninput: () => { clearTimeout(timer); clear.hidden = !input.value; timer = setTimeout(() => run(input.value), input.value.trim() ? 800 : 0); }, onkeydown: (e) => { if (e.key === 'Enter') { clearTimeout(timer); run(input.value); input.blur(); } } });
  const clear = iconButton('close', 'Clear', () => { input.value = ''; clear.hidden = true; clearTimeout(timer); run(''); input.focus(); });
  clear.hidden = !query;
  page.replaceChildren(title, results, el('label', { class: 'search' }, icon('search'), input, clear));

  const show = (rows, q) => {
    const all = [...new Map(rows.flatMap((r) => r.items).map((i) => [i.id, i])).values()], top = addons.best(all, q);
    let kind = null, genre = null;
    light(top);
    const body = el('div');
    const draw = () => {
      const kinds = Object.keys(KINDS).filter((k) => all.some((i) => i.kind === k)), count = new Map();
      for (const g of all.filter((i) => !kind || i.kind === kind).flatMap((i) => i.genres)) count.set(g, (count.get(g) || 0) + 1);
      const chip = (text, on, change) => el('button', { class: 'chip', 'aria-pressed': String(on), text, onclick: () => { change(); draw(); } });
      const chips = [chip('All', !kind && !genre, () => { kind = genre = null; }), ...(kinds.length > 1 ? kinds.map((k) => chip(KINDS[k], kind === k, () => { kind = kind === k ? null : k; genre = null; })) : []),
        ...[...count].sort((a, b) => b[1] - a[1] || a[0].localeCompare(b[0])).slice(0, 16).map(([g]) => chip(g, genre === g, () => { genre = genre === g ? null : g; }))];
      const rest = all.filter((i) => i !== top && (!kind || i.kind === kind) && (!genre || i.genres.includes(genre)));
      body.replaceChildren(...[chips.length > 2 && el('div', { class: 'chips' }, chips), rest.length && el('h2', { text: 'Also found' }), rest.length && el('div', { class: 'grid' }, rest.map((x) => poster(x)))].filter(Boolean));
    };
    const drawTop = () => el('section', { class: 'about-title best' }, el('div', { class: 'art-of' }, picture(top.background || top.poster, 'back')), el('div', { class: 'words' }, el('a', { class: 'to', href: link(top) }, heading(top, 'h2')),
      facts('Best match', yearOf(top), top.runtime, rated(top)), top.description && el('p', { class: 'about', text: top.description }),
      el('div', { class: 'buttons' }, pill('Play', () => playTitle(top), { cls: 'filled', ic: 'play' }), saveButton(top), iconButton('info', `Open ${top.title}`, () => open(top), 'glass'))));
    let first = drawTop();
    here.redraw = () => { const next = drawTop(); first.replaceWith(next); first = next; };
    draw();
    results.replaceChildren(first, body);
  };

  const run = async (raw) => {
    const mine = ++latest, q = raw.trim();
    if (q === last) return;
    last = q; here.redraw = null;
    history.replaceState(null, '', '#search/' + encodeURIComponent(q));
    here.shown = 'search/' + encodeURIComponent(q);
    title.hidden = q.length >= 2;
    if (q.length < 2) { browse(); return; }
    results.replaceChildren(el('div', { class: 'spinner' }));
    let trouble;
    const rows = await addons.search(q).catch((e) => { trouble = e; return []; });
    if (mine !== latest || !live()) return;
    if (trouble) { title.hidden = false; results.replaceChildren(message("Couldn't search", trouble.message, pill('Try again', () => { last = null; run(raw); }, { cls: 'filled' }))); return; }
    scrollTo(0, 0);
    if (!rows.length) { title.hidden = false; results.replaceChildren(message('Nothing found', `None of your addons have “${q}”.`)); return; }
    keepRecents([q, ...recents().filter((r) => !q.toLowerCase().startsWith(r.toLowerCase()))]);
    show(rows, q);
  };

  /** Before you type: what you looked for, what's popular, and genres in colours of their own. */
  const browse = async () => {
    const recent = el('div'), popular = el('div'), genres = el('div'), mine = latest;
    const fresh = () => mine === latest && live();
    const drawRecent = () => {
      const list = recents();
      recent.replaceChildren(...(!list.length ? [] : [el('div', { class: 'line' }, el('h2', { text: 'Recent' }), el('button', { class: 'quiet', text: 'Clear all', onclick: () => { keepRecents([]); drawRecent(); } })),
        el('div', { class: 'chips' }, list.map((q) => el('span', { class: 'chip recent' }, el('button', { onclick: () => { input.value = q; clear.hidden = false; run(q); } }, icon('history'), q), el('button', { 'aria-label': `Remove ${q}`, onclick: () => { keepRecents(list.filter((x) => x !== q)); drawRecent(); } }, icon('close')))))]));
    };
    here.redraw = drawRecent;
    drawRecent();
    results.replaceChildren(recent, popular, genres);
    browsing ||= (async () => {
      const [names, rows] = await Promise.all([addons.genres(), addons.homeRows().then((r) => Promise.all(r.slice(0, 4).map((x) => x.load())))]);
      return { names, rows: rows.filter(Boolean) };
    })();
    const { names, rows } = await browsing.catch(() => ({ names: [], rows: [] }));
    if (!fresh()) return;
    const now = rows.find(addons.isChart) || rows[0];
    if (now) popular.replaceChildren(rowOf({ ...now, title: 'Popular now' }, now.items.length >= 10));
    const items = rows.flatMap((r) => r.items).filter((i) => i.poster), used = new Set();
    if (names.length) genres.replaceChildren(el('h2', { text: 'Browse by genre' }), el('div', { class: 'tiles' }, names.map((g) => {
      const of = items.filter((i) => i.genres.some((x) => x.toLowerCase() === g.toLowerCase())), one = of.find((i) => !used.has(i.id)) || of[0];
      if (one) used.add(one.id);
      return el('a', { class: 'tile', href: '#genre/' + encodeURIComponent(g), '--hue': hueOf(g) }, el('b', { text: g }), one && img(one.poster, ''));
    })));
  };

  // Above the keyboard on a phone, where the page doesn't shrink for it.
  const vv = window.visualViewport;
  const lift = () => { if (!input.isConnected) { vv.removeEventListener('resize', lift); vv.removeEventListener('scroll', lift); return; } input.parentNode.style.setProperty('--keys', Math.max(0, innerHeight - vv.height - vv.offsetTop) + 'px'); };
  if (vv) { vv.addEventListener('resize', lift); vv.addEventListener('scroll', lift); }
  if (query) run(query); else { last = ''; browse(); if (matchMedia('(hover: hover)').matches) input.focus(); }
}

export async function genrePage(genre, live) {
  const body = el('div', {}, el('div', { class: 'spinner' }));
  page.replaceChildren(el('div', { class: 'titled' }, back(), el('h1', { class: 'screen', text: genre })), body);
  const rows = await addons.browse(genre);
  if (!live()) return;
  if (rows[0]) light(rows[0].items[0]);
  body.replaceChildren(...(rows.length ? rows.map((r) => rowOf(r)) : [message('Nothing found', `None of your addons have titles for ${genre}.`)]));
}

// ---------- Library ----------

/** A wide card in its title's own colour. */
function banner(item) {
  const e = library.value('progress', item.id), going = e && e.durationMs > 0;
  const node = el('div', { class: 'banner tinted' }, picture(item.background || item.poster, ''),
    el('a', { href: link(item), class: 'over' }, heading(item, 'h2'), el('p', { text: going ? [e.episodeLabel !== 'Movie' && e.episodeLabel, left(e)].filter(Boolean).join(' · ') : [item.year, !library.history.some((x) => x.item.id === item.id) && 'Not started'].filter(Boolean).join(' · ') }),
      going && el('i', { class: 'bar', '--share': share(e) })),
    el('button', { class: 'badge', 'aria-label': `Play ${item.title}`, onclick: () => playTitle(item, going ? e.videoId : null) }, icon('play')));
  // Read when it comes near, like its picture.
  tinting.observe(node); items.set(node, item);
  return node;
}
const items = new WeakMap();
const tinting = new IntersectionObserver((seen) => { for (const x of seen) if (x.isIntersecting) { tinting.unobserve(x.target); light(items.get(x.target), x.target); } }, { rootMargin: '300px' });

export function libraryPage(tab) {
  here.redraw = () => libraryPage(tab);
  const day = new Intl.DateTimeFormat(undefined, { dateStyle: 'long' }), time = new Intl.DateTimeFormat(undefined, { timeStyle: 'short' });
  let body;
  if (tab === 'history') {
    const days = new Map();
    for (const e of library.history.slice(0, 200)) { const d = day.format(e.updatedAt); days.set(d, [...(days.get(d) || []), e]); }
    body = [...days].map(([d, list]) => el('section', { class: 'day' }, el('h2', { text: d }), el('div', { class: 'list' }, list.map((e) => el('a', { class: 'past episode', href: link(e.item) },
      el('span', { class: 'art' }, img(e.item.background || e.item.poster, ''), el('i', { class: 'bar', '--share': share(e) })),
      el('span', { class: 'text' }, el('b', { text: e.item.title }), el('small', { text: [e.episodeLabel, `${Math.round(Math.min(1, e.positionMs / e.durationMs) * 100)}%`, time.format(e.updatedAt)].join(' · ') })))))));
  } else body = library.watchlist.length ? [el('div', { class: 'banners' }, library.watchlist.map(banner))] : [];
  const first = tab === 'history' ? library.history[0]?.item : library.watchlist[0];
  if (first) light(first);
  page.replaceChildren(el('h1', { class: 'screen', text: 'Library' }),
    el('div', { class: 'chips' }, [['watchlist', 'Saved'], ['history', 'History']].map(([to, label]) => el('a', { class: 'chip', href: '#library/' + to, 'aria-current': tab === to ? 'true' : null, text: label }))),
    ...(body.length ? body : [message(tab === 'history' ? 'Nothing watched yet' : 'Nothing saved yet', tab === 'history' ? 'What you watch on any device shows up here.' : 'Titles you save on any device show up here.')]));
}

// ---------- a title ----------

const back = () => iconButton('back', 'Back', () => { if (history.length > 1) history.back(); else location.hash = ''; }, 'glass back-button');

export async function titlePage(type, id, live) {
  const item = known.get(id) || library.watchlist.find((i) => i.id === id) || library.history.find((e) => e.item.id === id)?.item || { id, type, kind: type === 'movie' ? 'MOVIE' : type === 'anime' || addons.isAnimeId(id) ? 'ANIME' : 'SERIES', title: '', genres: [] };
  if (item.background || item.poster) light(item);
  let d = null, tab = null, more = null, open = false;

  const top = () => {
    const x = d ? d.item : item, target = d && nextUp(d), going = target && library.value('progress', x.id), on = going?.videoId === target?.videoId && going?.durationMs > 0;
    const about = d?.description || x.description, seasons = d ? d.seasons.filter((s) => s.number > 0).length : 0;
    return el('div', { class: 'words' }, heading(x),
      facts(on && left(going), d?.year || x.year, seasons > 1 ? `${seasons} seasons` : d?.runtime || x.runtime, rated({ rating: d?.rating || x.rating }), (d?.genres?.length ? d.genres : x.genres || []).slice(0, 2).join(', ')),
      about && el('p', { class: open ? 'about open' : 'about', text: about, onclick: (e) => { open = !open; e.currentTarget.classList.toggle('open', open); } }),
      el('div', { class: 'buttons' },
        target ? pill(playLabel(d, target), () => playNow(d, target), { cls: 'filled', ic: 'play' }) : !d && el('div', { class: 'spinner small' }),
        d && saveButton(d.item), target && iconButton('tune', 'Streams', () => pickStream(d, target), 'glass')));
  };
  const details = () => {
    const line = (name, list) => list?.length > 0 && el('div', {}, el('h3', { text: name }), el('p', { text: list.join(', ') }));
    return el('section', { class: 'details-of' }, line('Cast', d.cast.slice(0, 12)), line('Directed by', d.directors), line('Genres', d.genres), d.runtime && line('Runtime', [d.runtime]),
      more?.length > 0 && row('More like this', more.map((x) => poster(x))));
  };

  const art = el('div', { class: 'art-of' }), head = el('section', { class: 'about-title' }, art), bar = el('header', { class: 'topbar' }), rest = el('div', { class: 'below' });
  let shown = null;
  const draw = () => {
    const x = d ? d.item : item, url = x.background || x.poster, target = d && nextUp(d);
    if (url && url !== shown) { shown = url; const p = picture(url, 'back'); if (p) { p.loading = 'eager'; art.append(p); } while (art.children.length > 2) art.firstChild.remove(); }
    head.replaceChildren(art, top());
    bar.replaceChildren(back(), el('b', { text: x.title }), target ? pill(playLabel(d, target), () => playNow(d, target), { cls: 'filled', ic: 'play' }) : '');
    if (!d) return;
    const pick = (t) => () => { tab = t; draw(); if (t === 'details') suggest(); };
    const chip = (text, t) => el('button', { class: 'chip', 'aria-pressed': String(tab === t), onclick: pick(t), text });
    rest.replaceChildren(...[!d.movie && el('div', { class: 'chips' }, d.seasons.map((s) => chip(s.label, s.number)), chip('Details', 'details')), tab === 'details' ? details() : episodes(d, tab)]);
  };
  const suggest = async () => { if (more) return; more = await addons.suggestions(d).catch(() => []); if (live() && more.length) draw(); };

  draw();
  page.replaceChildren(head, bar, rest);
  // The bar fills in once the title has scrolled away.
  new IntersectionObserver(([x], self) => { if (!bar.isConnected) self.disconnect(); else bar.classList.toggle('filled-in', !x.isIntersecting); }, { rootMargin: '-140px 0px 0px' }).observe(head);
  try { d = await addons.details(item); } catch (e) { if (live()) rest.replaceChildren(message("Couldn't open this", e.message, retry())); return; }
  if (!live()) return;
  known.set(id, d.item);
  light(d.item);
  tab = d.movie ? 'details' : nextUp(d)?.season ?? d.seasons[0]?.number;
  here.redraw = draw;
  draw();
  if (d.movie) suggest();
}

function episodes(d, number) {
  const season = d.seasons.find((s) => s.number === number) || d.seasons[0], next = nextUp(d), today = Date.now();
  const when = new Intl.DateTimeFormat(undefined, { dateStyle: 'medium' });
  const mark = async (ep) => {
    const seen = library.isWatched(d.item.id, ep.videoId), upTo = season.episodes.slice(0, season.episodes.indexOf(ep) + 1);
    const list = await dialog(addons.episodeLabel(d, ep), (close) => choices([
      ['Choose a stream', 'streams'], [seen ? 'Mark as not watched' : 'Mark as watched', [[ep], !seen]], ['Mark watched up to here', [upTo, true]],
      ['Mark the season as watched', [season.episodes, true]], ['Mark the season as not watched', [season.episodes, false]]], close));
    if (list === 'streams') pickStream(d, ep); else if (list) library.setWatched(d.item.id, list[0].map((e) => e.videoId), list[1]);
  };
  return el('section', { class: 'episodes', 'aria-label': 'Episodes' }, el('div', { class: 'list' }, season.episodes.map((ep) => {
    const seen = library.isWatched(d.item.id, ep.videoId), e = library.entry(d.item.id, ep.videoId), later = ep.released && Date.parse(ep.released) > today, going = !seen && e?.durationMs > 0;
    return el('div', { class: `episode${later ? ' later' : ''}${ep === next ? ' next' : ''}` },
      el('button', { class: 'main', onclick: () => playNow(d, ep) },
        el('span', { class: 'art' }, img(ep.thumbnail || d.item.background, ''), seen && el('span', { class: 'badge seen', title: 'Watched' }, icon('check')), going && el('i', { class: 'bar', '--share': share(e) })),
        el('span', { class: 'text' }, el('b', { text: `${ep.number}. ${ep.title}` }), el('small', { text: going ? left(e) : ep.released ? when.format(new Date(ep.released)) : d.runtime || '' }), ep.overview && el('span', { class: 'plot', text: ep.overview }))),
      iconButton('more', `More for episode ${ep.number}`, () => mark(ep)));
  })));
}
