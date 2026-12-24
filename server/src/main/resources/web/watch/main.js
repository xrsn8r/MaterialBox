import { api, accept, library, lastProfile, local, signOut, signedIn, SignedOut } from './store.js';
import { character } from '../characters.js';
import * as passkeys from '../passkeys.js';
import * as addons from './addons.js';
import * as filters from './filters.js';
import { argb, choices, clock, dialog, el, icon, iconButton, img, pill, toast } from './ui.js';
import { close, expand, hooks, minimise, play, watching } from './player.js';

const page = document.getElementById('page'), nav = document.getElementById('nav');
let profiles = [], profile = null, visit = 0;

// ---------- navigation ----------

const TABS = [['', 'Home', 'home'], ['search', 'Search', 'search'], ['library', 'Library', 'library']];
const known = new Map(); // titles seen this visit, so a page can draw before its details arrive
const link = (item) => { known.set(item.id, item); return `#title/${encodeURIComponent(item.type)}/${encodeURIComponent(item.id)}`; };
const scrolls = new Map();
let shown = null;

let onWatch = false; // the player's page is open, with the page it was opened from still underneath
async function route() {
  const [to, ...at] = location.hash.slice(1).split('/').map(decodeURIComponent);
  if (to === 'watch') {
    if (expand(at[1])) { onWatch = true; return; }
    history.replaceState(null, '', `#title/${at.map(encodeURIComponent).join('/')}`); // no longer playing
  }
  const same = onWatch && location.hash.slice(1) === shown;
  onWatch = false;
  minimise();
  if (same) { again(); return; }
  const now = ++visit, live = () => now === visit;
  if (shown != null) scrolls.set(shown, scrollY);
  const hash = location.hash.slice(1), [name, ...rest] = hash.split('/').map(decodeURIComponent);
  try {
    if (!signedIn()) return signIn();
    if (!profile) return await whoIsWatching(live);
    nav.hidden = false;
    drawNav(name);
    if (name === 'title') await titlePage(rest[0], rest[1], live);
    else if (name === 'search') searchPage(rest.join('/'), live);
    else if (name === 'library') libraryPage(rest[0] || 'watchlist');
    else await homePage(live);
    if (live()) { shown = hash; scrollTo(0, scrolls.get(hash) || 0); }
  } catch (e) { if (live()) failed(e); }
}

function failed(e) {
  if (e instanceof SignedOut) { close(); profile = null; library.clear(); signIn(e.message); return; }
  page.replaceChildren(message('Something went wrong', e.name === 'TypeError' ? "Couldn't connect. Check your connection." : e.message, pill('Try again', route, { cls: 'filled' })));
}
const message = (title, text, ...more) => el('section', { class: 'message' }, el('h2', { text: title }), el('p', { text }), more);

function drawNav(current) {
  nav.replaceChildren(
    ...TABS.map(([to, label, ic]) => el('a', { href: '#' + to, 'aria-current': current === to ? 'page' : null }, icon(ic), el('span', { text: label }))),
    el('button', { class: 'me', onclick: account, 'aria-label': `${profile.name}: account` }, person(profile), el('span', { text: profile.name })));
}
const person = (p) => el('span', { class: 'person', '--person': argb(p.color) }, character(p.avatar, p.color) || (p.name.trim()[0] || '?').toUpperCase());

async function account() {
  const pick = await dialog(profile.name, (close) => choices([
    ['Switch profile', 'switch'], ['Playback', 'playback'], ['Refresh catalogs', 'refresh', null, 'They refresh by themselves every hour'], ['Manage profiles, addons and devices', 'manage'], ['Sign out', 'out'],
  ], close));
  if (pick === 'switch') { close(); profile = null; library.clear(); location.hash = ''; route(); }
  if (pick === 'manage') location.href = '../';
  if (pick === 'out') { close(); await signOut(); profile = null; location.hash = ''; route(); }
  if (pick === 'playback') playbackSettings();
  if (pick === 'refresh') { await addons.forget(); route(); }
}

const SKIP_MODES = { BUTTON: 'Button', AUTO: 'Automatic', OFF: 'Off' };
async function playbackSettings() {
  const relay = local.get('relay') === '1', auto = library.setting('autoplay_next', true), glow = library.setting('ambient_mode', true) !== false;
  const pick = await dialog('Playback', (close) => choices([
    ['Play the next episode by itself', 'auto', auto, 'Also applies to your other devices'],
    ['Skip openings and endings', 'skip', null, `Anime only · ${SKIP_MODES[library.setting('skip_mode', 'BUTTON')] || 'Button'}`],
    ['Ambient mode', 'glow', glow, "The video's colours glow around it. Also applies to your other devices"],
    ['Stream filters', 'filters', null, 'File size, resolution and order'],
    ['Play blocked files through your server', 'relay', relay, "For sites that don't let browsers read their files. Uses your server's data, in this browser only."],
  ], close));
  if (pick === 'auto') library.write([['setting', 'autoplay_next', !auto]]);
  if (pick === 'glow') library.write([['setting', 'ambient_mode', !glow]]);
  if (pick === 'filters') await dialog('Stream filters', filters.editor);
  if (pick === 'skip') {
    const mode = await dialog('Skip openings and endings', (close) => choices([['Show a button', 'BUTTON'], ['Skip automatically', 'AUTO'], ['Off', 'OFF']].map(([t, m]) => [t, m, library.setting('skip_mode', 'BUTTON') === m]), close));
    if (mode) library.write([['setting', 'skip_mode', mode]]);
  }
  if (pick === 'relay') local.set('relay', relay ? null : '1');
  if (pick) playbackSettings();
}

// ---------- signing in and profiles ----------

async function signIn(error = '', way) {
  nav.hidden = true;
  const now = ++visit;
  const deviceName = `Web · ${/Firefox/.test(navigator.userAgent) ? 'Firefox' : /Edg\//.test(navigator.userAgent) ? 'Edge' : /Chrome/.test(navigator.userAgent) ? 'Chrome' : 'Safari'}`;
  const gate = (...content) => page.replaceChildren(el('section', { class: 'gate' }, img('icon.svg', 'logo'), el('h1', { text: 'MaterialBox' }), ...content));
  gate(el('div', { class: 'spinner' }));
  let ways;
  try { ways = await api('GET', '/auth'); } catch (e) { if (now === visit) gate(el('p', { class: 'error', text: e.message }), pill('Try again', () => signIn())); return; }
  if (now !== visit) return;
  way ||= ways.passkeys && passkeys.supported() ? 'passkey' : ways.password ? 'password' : 'recovery';
  const err = el('p', { class: 'error', role: 'alert', text: error });
  const enter = async (login) => {
    err.textContent = '';
    try { accept(await login()); route(); return true; }
    catch (x) { err.textContent = x.status === 429 ? 'Too many tries. Wait a minute.' : x.message; }
  };
  const typed = (attrs, send) => {
    const input = el('input', { required: true, ...attrs });
    return el('form', { onsubmit: async (e) => { e.preventDefault(); if (!await enter(() => send(input.value))) input.select(); } }, input, err, el('button', { class: 'pill filled', type: 'submit', text: 'Sign in' }));
  };
  const main = way === 'passkey' ? [pill('Sign in with a passkey', () => enter(() => passkeys.signIn((path, body) => api('POST', path, body), deviceName)), { cls: 'filled' }), err]
    : way === 'password' ? [typed({ type: 'password', autocomplete: 'current-password', 'aria-label': 'Account password', placeholder: 'Account password' }, (password) => api('POST', '/login', { password, deviceName, web: true }))]
      : [typed({ autocomplete: 'off', autocapitalize: 'characters', spellcheck: 'false', 'aria-label': 'Recovery code', placeholder: 'Recovery code' }, (code) => api('POST', '/recovery', { code, deviceName }))];
  const others = [['passkey', 'Use a passkey', ways.passkeys && passkeys.supported()], ['password', 'Use the password', ways.password], ['recovery', 'Use a recovery code', ways.passkeys]];
  gate(...main, el('div', { class: 'buttons ways' }, pill('Use a code', () => withCode(deviceName)), ...others.filter(([w, , can]) => can && w !== way).map(([w, label]) => pill(label, () => signIn('', w)))));
  page.querySelector('.gate input')?.focus();
}

/** Until there's a passkey: Home asks to set one up. "Later" hides it for a week. */
async function passkeyNotice(into, live) {
  if (Date.now() < Number(local.get('passkey_later'))) return;
  const ways = await api('GET', '/auth').catch(() => null);
  if (!live() || !ways || ways.passkeys) return;
  into.replaceChildren(el('section', { class: 'notice-card' },
    el('div', {}, el('h2', { text: 'Switch to a passkey' }), el('p', { text: 'Sign in with your fingerprint, face or device PIN. The password will be removed in a future update.' })),
    el('div', { class: 'buttons' }, pill('Later', () => { local.set('passkey_later', String(Date.now() + 7 * 86400e3)); into.replaceChildren(); }), pill('Set it up', () => { location.href = '../#security'; }, { cls: 'filled' }))));
}

async function withCode(deviceName) {
  const now = ++visit;
  try {
    const start = await api('POST', '/pair/start', { deviceName, web: true });
    page.replaceChildren(el('section', { class: 'gate' }, el('h1', { text: 'Sign in with a code' }),
      el('p', { text: 'On your phone, open Settings → Accounts → Sign in a device and enter:' }), el('p', { class: 'code', text: start.code }), pill('Back', () => signIn())));
    while (now === visit) {
      await new Promise((r) => setTimeout(r, start.intervalSeconds * 1000));
      if (now !== visit) return;
      const login = await api('POST', '/pair/poll', { secret: start.secret });
      if (login) { accept(login); route(); }
    }
  } catch (e) { if (now === visit) signIn(e.status === 410 ? 'That code expired. Try again.' : e.message); }
}

async function whoIsWatching(live) {
  nav.hidden = true;
  if (!profiles.length) page.replaceChildren(el('div', { class: 'spinner' }));
  profiles = await api('GET', '/profiles');
  if (!live()) return;
  if (profiles.length === 1 && !profiles[0].locked) return enter(profiles[0]);
  const last = lastProfile();
  people(profiles.find((p) => p.id === last) || profiles[0]);
}

/** "Who's watching?" and the PIN page: always dark, over artwork from Home blurred into a haze. */
const haze = (p, cls, ...content) => page.replaceChildren(el('section', { class: 'gate who ' + cls, '--person': argb(p.color) },
  el('div', { class: 'haze', 'aria-hidden': 'true' }, img(local.get('art'), '')), content));

function people(current) {
  haze(current, '', el('h1', { text: "Who's watching?" }),
    el('div', { class: 'people' }, profiles.map((p) => el('button', { onclick: () => (p.locked ? pinPage(p) : enter(p)) }, el('span', { class: 'face' }, person(p), p.locked && el('span', { class: 'locked', role: 'img', 'aria-label': 'Locked' }, icon('lock'))), el('span', { text: p.name })))));
}

/** Four dots and the keys; a keyboard works too, and Esc goes back. */
function pinPage(p) {
  let pin = '', busy = false;
  const dots = el('div', { class: 'dots4', role: 'img' }, [0, 1, 2, 3].map(() => el('i'))), err = el('p', { class: 'error', role: 'alert' });
  const draw = () => { [...dots.children].forEach((d, i) => d.classList.toggle('on', i < pin.length)); dots.setAttribute('aria-label', `${pin.length} of 4 digits entered`); del.disabled = !pin; };
  const back = () => { stop(); people(p); };
  const press = async (d) => {
    if (busy || pin.length > 3) return;
    pin += d; err.textContent = ''; draw();
    if (pin.length < 4) return;
    busy = true;
    try {
      await api('POST', `/profiles/${encodeURIComponent(p.id)}/unlock`, { pin });
      if (dots.isConnected) { stop(); enter(p); }
      return;
    } catch (e) {
      if (e instanceof SignedOut) { stop(); return failed(e); }
      err.textContent = e.status === 429 ? 'Too many tries. Wait a minute.' : e.name === 'TypeError' ? "Can't check the PIN without a connection" : e.message;
      dots.classList.add('wrong'); setTimeout(() => dots.classList.remove('wrong'), 400);
    }
    pin = ''; busy = false; draw();
  };
  const erase = () => { if (!busy) { pin = pin.slice(0, -1); draw(); } };
  const key = (d) => el('button', { class: 'key', onclick: () => press(d), text: d });
  const del = el('button', { class: 'key plain', 'aria-label': 'Delete', onclick: erase }, icon('erase'));
  const typed = (e) => {
    if (!dots.isConnected) return stop();
    if (e.ctrlKey || e.metaKey || e.altKey) return;
    if (/^[0-9]$/.test(e.key)) press(e.key); else if (e.key === 'Backspace') erase(); else if (e.key === 'Escape') back(); else return;
    e.preventDefault();
  };
  const stop = () => document.removeEventListener('keydown', typed);
  document.addEventListener('keydown', typed);
  haze(p, 'pin', person(p), el('h1', { text: p.name }), dots, err, el('div', { class: 'keys' }, [...'123456789'].map(key), el('span'), key('0'), del),
    el('button', { class: 'other', onclick: back, text: 'Choose another profile' }));
  draw();
}

async function enter(p) {
  page.replaceChildren(el('div', { class: 'spinner' }));
  try { await library.open(p.id); profile = p; theme(); route(); } catch (e) { failed(e); }
}

function theme() {
  const mode = library.setting('theme_mode', 'SYSTEM');
  document.documentElement.dataset.theme = mode.toLowerCase();
  document.documentElement.toggleAttribute('data-black', library.setting('pure_black', false) === true);
}

// ---------- cards and rows ----------

const poster = (item, note) => el('a', { class: 'poster', href: link(item), title: note ? `${item.title}: ${note}` : null }, el('span', { class: 'art' }, el('span', { class: 'name', text: item.title }), img(item.poster, '')), el('span', { class: 'caption', text: item.title }), note && el('small', { text: note }));
const row = (title, cards, cls = '') => el('section', { class: 'row ' + cls }, el('h2', { text: title }), el('div', { class: 'scroller', tabindex: -1 }, cards));

function continueCard(e) {
  const share = Math.min(100, (100 * e.positionMs) / e.durationMs);
  return el('div', { class: 'wide' },
    el('button', { class: 'art', 'aria-label': `Resume ${e.item.title}, ${e.episodeLabel}`, onclick: () => resume(e) }, img(e.item.background || e.item.poster, ''), el('span', { class: 'badge' }, icon('play')), el('i', { class: 'bar', '--share': share + '%' })),
    el('div', { class: 'line' }, el('a', { href: link(e.item) }, el('b', { text: e.item.title }), el('small', { text: `${e.episodeLabel} · ${clock((e.durationMs - e.positionMs) / 1000)} left` })),
      iconButton('close', `Remove ${e.item.title} from Continue watching`, () => { library.removeFromContinue(e.item.id); toast('Removed from Continue watching'); })));
}

async function resume(e) {
  const d = await addons.details(e.item).catch((x) => { toast(x.message); });
  const ep = d && (d.movie || d.seasons.flatMap((s) => s.episodes).find((x) => x.videoId === e.videoId));
  if (ep) playNow(d, ep); else if (d) location.hash = link(e.item);
}

// ---------- pages ----------

async function homePage(live) {
  if (!library.addonUrls.length) { page.replaceChildren(message('No addons yet', 'Add one to this profile to see titles here.', pill('Manage addons', () => { location.href = '../'; }, { cls: 'filled' }))); return; }
  const top = el('div'), ask = el('div'), mine = el('div'), rest = el('div', {}, el('div', { class: 'spinner' }));
  page.replaceChildren(top, ask, mine, rest);
  passkeyNotice(ask, live);
  const own = () => {
    const going = library.continuing.slice(0, 20), ai = library.setting('ai_on_home', true) !== false ? library.stored('ai_suggestions')?.rows || [] : [];
    mine.replaceChildren(...[going.length && row('Continue watching', going.map(continueCard)), ...ai.map((r) => row(r.heading, r.picks.map((p) => poster(p.item, p.reason)), 'picks'))].filter(Boolean));
  };
  own();
  redraw = own;
  const rows = await addons.homeRows();
  if (!live()) return;
  const slots = rows.map(() => el('div', { class: 'slot' }));
  rest.replaceChildren(...slots);
  const heroHidden = new Set(library.setting('hero_hidden_catalogs', []));
  // Rows are fetched as they come near the screen, not all at once.
  let left = rows.length, any = false;
  const fetched = rows.map(() => { let go; const p = new Promise((r) => { go = r; }); return { p, go }; });
  const near = new IntersectionObserver((seen) => {
    for (const x of seen) if (x.isIntersecting) { near.unobserve(x.target); load(slots.indexOf(x.target)); }
  }, { rootMargin: '500px' });
  const load = async (i) => {
    const got = await rows[i].load();
    if (!live()) { near.disconnect(); return; }
    got ? slots[i].replaceWith(row(got.title, got.items.map((x) => poster(x)))) : slots[i].remove();
    any ||= !!got; fetched[i].go(got);
    if (!--left && !any) rest.replaceChildren(message("Couldn't load your catalogs", 'Your addons may be offline, or asking for fewer requests. Give it a minute.', pill('Try again', route, { cls: 'filled' })));
  };
  slots.forEach((x) => near.observe(x));
  const forHero = rows.map((r, i) => [r, i]).filter(([r]) => !heroHidden.has(r.key)).slice(0, 3);
  for (const [, i] of forHero) if (i > 2) { near.unobserve(slots[i]); load(i); }
  const some = (await Promise.all(forHero.map(([, i]) => fetched[i].p))).filter(Boolean).flatMap((r) => r.items.slice(0, 3));
  if (!live()) return;
  const seen = new Set(), featured = some.filter((i) => i.background && !seen.has(i.id) && seen.add(i.id)).slice(0, 8);
  if (featured.length) { hero(top, featured); local.set('art', featured[0].background); } // the haze behind "Who's watching?" next time
}

function hero(into, items) {
  let i = 0, timer;
  const box = el('section', { class: 'hero', 'aria-label': 'Featured' });
  const show = (n) => {
    i = (n + items.length) % items.length;
    const x = items[i], old = box.querySelector('.slide');
    const slide = el('div', { class: 'slide' }, img(x.background, 'back'), el('div', { class: 'words' },
      heading(x), el('p', { class: 'facts', text: [x.year, ...x.genres.slice(0, 3)].filter(Boolean).join(' · ') }), x.description && el('p', { class: 'about', text: x.description }),
      el('div', { class: 'buttons' }, el('a', { class: 'pill filled', href: link(x) }, icon('play'), el('span', { text: 'View' })))));
    box.querySelector('.dots')?.remove();
    box.append(slide, el('div', { class: 'dots' }, items.map((y, k) => el('button', { 'aria-label': y.title, 'aria-current': k === i ? 'true' : null, onclick: () => show(k) }))));
    if (old) setTimeout(() => old.remove(), 500);
    clearTimeout(timer);
    const later = () => { timer = setTimeout(() => { if (!box.isConnected) return; if (document.hidden || watching() || box.matches(':hover, :focus-within') || matchMedia('(prefers-reduced-motion: reduce)').matches) later(); else show(i + 1); }, 7000); };
    later();
  };
  into.replaceChildren(box);
  show(0);
}

/** The title as its logo when there is one, always readable by screen readers. */
function heading(x) {
  const h = el('h1', { class: 'title', text: x.title });
  if (x.logo) { const l = img(x.logo, 'logo', x.title); if (l) { l.loading = 'eager'; l.addEventListener('error', () => h.replaceChildren(x.title)); h.replaceChildren(l); } }
  return h;
}

function searchPage(query, live) {
  const results = el('div', { 'aria-live': 'polite' });
  let timer, latest = 0, last = '';
  const run = async (q) => {
    const mine = ++latest;
    if (q.trim() === last) return;
    last = q.trim();
    if (q.trim().length < 2) { results.replaceChildren(); return; }
    results.replaceChildren(el('div', { class: 'spinner' }));
    history.replaceState(null, '', '#search/' + encodeURIComponent(q.trim()));
    shown = 'search/' + encodeURIComponent(q.trim());
    const rows = await addons.search(q.trim()).catch(() => []);
    if (mine !== latest || !live()) return;
    results.replaceChildren(...(rows.length ? rows.map((r) => row(r.title, r.items.map((x) => poster(x)))) : [message('Nothing found', `None of your addons have “${q.trim()}”.`)]));
  };
  const input = el('input', { type: 'search', placeholder: 'Movies, shows and anime', 'aria-label': 'Search', value: query, enterkeyhint: 'search', oninput: () => { clearTimeout(timer); timer = setTimeout(() => run(input.value), 800); }, onkeydown: (e) => { if (e.key === 'Enter') { clearTimeout(timer); run(input.value); } } });
  page.replaceChildren(el('h1', { class: 'screen', text: 'Search' }), el('label', { class: 'search' }, icon('search'), input), results);
  redraw = null;
  if (query) run(query); else if (matchMedia('(hover: hover)').matches) input.focus();
}

function libraryPage(tab) {
  redraw = () => libraryPage(tab);
  const when = new Intl.DateTimeFormat(undefined, { dateStyle: 'medium' });
  const body = tab === 'history'
    ? library.history.slice(0, 200).map((e) => el('a', { class: 'past', href: link(e.item) }, img(e.item.poster, ''), el('span', {}, el('b', { text: e.item.title }), el('small', { text: `${e.episodeLabel} · ${when.format(e.updatedAt)}` })), el('small', { text: `${Math.round(Math.min(1, e.positionMs / e.durationMs) * 100)}%` })))
    : library.watchlist.map((i) => poster(i));
  page.replaceChildren(el('h1', { class: 'screen', text: 'Library' }),
    el('div', { class: 'chips' }, [['watchlist', 'Watchlist'], ['history', 'History']].map(([to, label]) => el('a', { class: 'chip', href: '#library/' + to, 'aria-current': tab === to ? 'true' : null, text: label }))),
    body.length ? el('div', { class: tab === 'history' ? 'list' : 'grid' }, body) : message(tab === 'history' ? 'Nothing watched yet' : 'Your watchlist is empty', tab === 'history' ? 'What you watch on any device shows up here.' : 'Titles you save on any device show up here.'));
}

async function titlePage(type, id, live) {
  const item = known.get(id) || library.watchlist.find((i) => i.id === id) || library.history.find((e) => e.item.id === id)?.item || { id, type, kind: type === 'movie' ? 'MOVIE' : type === 'anime' || addons.isAnimeId(id) ? 'ANIME' : 'SERIES', title: '', genres: [] };
  redraw = null;
  const top = (d) => {
    const x = d ? { ...d.item, logo: d.item.logo } : item;
    const saved = library.has('watchlist', x.id), target = d && nextUp(d);
    return el('section', { class: 'about-title' }, img(x.background || x.poster, 'back'), el('div', { class: 'words' }, heading(x),
      el('p', { class: 'facts', text: [d?.year || x.year, d?.runtime, ...(d?.genres || x.genres || []).slice(0, 3), (d?.rating || x.rating) && `★ ${d?.rating || x.rating}`].filter(Boolean).join(' · ') }),
      (d?.description || x.description) && el('p', { class: 'about', text: d?.description || x.description, onclick: (e) => e.currentTarget.classList.toggle('open') }),
      el('div', { class: 'buttons' },
        target ? pill(playLabel(d, target), () => playNow(d, target), { cls: 'filled', ic: 'play' }) : !d && el('div', { class: 'spinner small' }),
        target && pill('Streams', () => pickStream(d, target), { ic: 'tune' }),
        d && pill(saved ? 'In watchlist' : 'Watchlist', () => toast(library.toggleWatchlist(d.item) ? 'Added to your watchlist' : 'Removed from your watchlist'), { ic: saved ? 'check' : 'add' })),
      d?.cast?.length ? el('p', { class: 'cast', text: 'With ' + d.cast.slice(0, 6).join(', ') }) : null));
  };
  page.replaceChildren(top(null));
  let d;
  try { d = await addons.details(item); } catch (e) { if (live()) page.append(message("Couldn't open this", e.message, pill('Try again', route, { cls: 'filled' }))); return; }
  if (!live()) return;
  known.set(id, d.item);
  let season = nextUp(d)?.season ?? d.seasons[0]?.number;
  const draw = () => page.replaceChildren(top(d), d.movie ? '' : episodes(d, season, (n) => { season = n; draw(); }));
  redraw = draw;
  draw();
}

/** What Play starts: the episode in progress, else the first one after the last watched. */
function nextUp(d) {
  if (d.movie) return d.movie;
  const list = [...d.seasons.filter((s) => s.number > 0), ...d.seasons.filter((s) => s.number === 0)].flatMap((s) => s.episodes);
  const going = library.value('progress', d.item.id);
  const at = going && list.find((e) => e.videoId === going.videoId);
  if (at) return at;
  const last = list.findLastIndex((e) => e.season > 0 && library.isWatched(d.item.id, e.videoId));
  return list[last + 1] ?? list[0];
}
const playLabel = (d, ep) => { const verb = library.resumeAt(d.item.id, ep.videoId) > 30 ? 'Resume' : 'Play'; return d.movie ? verb : `${verb} ${addons.episodeLabel(d, ep)}`; };

function episodes(d, number, pick) {
  const season = d.seasons.find((s) => s.number === number) || d.seasons[0];
  const mark = async (ep) => {
    const seen = library.isWatched(d.item.id, ep.videoId), upTo = season.episodes.slice(0, season.episodes.indexOf(ep) + 1);
    const list = await dialog(addons.episodeLabel(d, ep), (close) => choices([
      ['Choose a stream', 'streams'], [seen ? 'Mark as not watched' : 'Mark as watched', [[ep], !seen]], ['Mark watched up to here', [upTo, true]],
      ['Mark the season as watched', [season.episodes, true]], ['Mark the season as not watched', [season.episodes, false]]], close));
    if (list === 'streams') pickStream(d, ep); else if (list) library.setWatched(d.item.id, list[0].map((e) => e.videoId), list[1]);
  };
  const today = Date.now();
  return el('section', { class: 'episodes' }, el('h2', { text: 'Episodes' }),
    d.seasons.length > 1 && el('div', { class: 'chips' }, d.seasons.map((s) => el('button', { class: 'chip', 'aria-pressed': String(s === season), onclick: () => pick(s.number), text: s.label }))),
    el('div', { class: 'list' }, season.episodes.map((ep) => {
      const seen = library.isWatched(d.item.id, ep.videoId), e = library.entry(d.item.id, ep.videoId), later = ep.released && Date.parse(ep.released) > today;
      return el('div', { class: 'episode' + (later ? ' later' : '') },
        el('button', { class: 'main', onclick: () => playNow(d, ep) },
          el('span', { class: 'art' }, img(ep.thumbnail || d.item.background, ''), seen && el('span', { class: 'badge seen', title: 'Watched' }, icon('check')), !seen && e && el('i', { class: 'bar', '--share': Math.min(100, (100 * e.positionMs) / e.durationMs) + '%' })),
          el('span', { class: 'text' }, el('b', { text: `${ep.number}. ${ep.title}` }), ep.released && el('small', { text: new Intl.DateTimeFormat(undefined, { dateStyle: 'medium' }).format(new Date(ep.released)) }), ep.overview && el('span', { class: 'plot', text: ep.overview }))),
        iconButton('more', `More for episode ${ep.number}`, () => mark(ep)));
    })));
}

/** Play: starts the top stream this browser can play, or shows the list when none looks right. */
async function playNow(d, ep) {
  const best = await dialog(d.movie ? d.item.title : `${addons.episodeLabel(d, ep)} · ${ep.title}`, (close) => {
    addons.streams(d, ep).then(({ options }) => {
      const good = filters.apply(options).filter((o) => !addons.warning(o));
      // One the debrid service still has to fetch only when there's nothing else.
      close(good.find((o) => filters.facts(o).cached !== false) || 'list');
    }, () => close('list'));
    return el('div', {}, el('div', { class: 'spinner' }), el('p', { class: 'center', text: 'Finding a stream…' }));
  });
  if (best === 'list') pickStream(d, ep); else if (best) start(d, ep, best);
}

async function pickStream(d, ep) {
  const heading = d.movie ? d.item.title : `${addons.episodeLabel(d, ep)} · ${ep.title}`;
  let all = false;
  const choice = await dialog(heading, (close) => {
    const box = el('div', {}, el('div', { class: 'spinner' }), el('p', { class: 'center', text: 'Asking your addons…' }));
    const ask = (again) => addons.streams(d, ep, again).then(({ options, failed, limited }) => {
      const kept = all ? filters.sorted(options) : filters.apply(options), hidden = options.length - kept.length;
      const good = kept.filter((o) => !addons.warning(o)), hard = kept.filter((o) => addons.warning(o));
      const one = (o) => el('button', { class: 'stream', onclick: () => close({ option: o, options }) }, el('b', { text: o.label }), o.detail && el('small', { text: o.detail }), addons.warning(o) && el('small', { class: 'warn', text: addons.warning(o) }));
      box.replaceChildren(...[
        failed.length && el('p', { class: 'warn', text: limited ? limited.message : `No answer from ${failed.join(', ')}.` }),
        !options.length && message('No streams', 'None of your addons have a direct link for this.'),
        hidden > 0 && el('div', { class: 'hid' }, el('span', { text: `${hidden} hidden by your filters` }), pill('Show all', () => { all = true; ask(false); })),
        ...good.map(one), hard.length && el('h3', { text: 'May not play in this browser' }), ...hard.map(one),
        options.length && el('div', { class: 'buttons' }, pill('Filters', () => close('filters'), { ic: 'tune' }), pill('Search again', () => { box.replaceChildren(el('div', { class: 'spinner' })); ask(true); }))].filter(Boolean));
    }, (e) => box.replaceChildren(message("Couldn't get streams", e.message)));
    ask(false);
    return box;
  });
  if (choice === 'filters') { await dialog('Stream filters', filters.editor); return pickStream(d, ep); }
  if (choice) start(d, ep, choice.option);
}

async function start(d, ep, option) {
  const at = library.resumeAt(d.item.id, ep.videoId);
  let from = 0;
  if (at > 30) {
    if (library.setting('ask_resume', true) === false) from = at;
    else {
      const pick = await dialog('Carry on?', (close) => choices([[`Resume from ${clock(at)}`, 'resume'], ['Start over', 'over']], close));
      if (!pick) return;
      from = pick === 'resume' ? at : 0;
    }
  }
  play({ details: d, episode: ep, option, start: from });
}

// ---------- staying up to date ----------

let redraw = null;
const again = () => { const y = scrollY; redraw?.(); scrollTo(0, y); };
Object.assign(hooks, { playNow, link });
library.addEventListener('change', () => { theme(); if (!watching()) again(); });
document.addEventListener('playerclosed', again);
const refresh = () => { if (profile && !document.hidden) library.sync().catch((e) => { if (e instanceof SignedOut) failed(e); }); };
document.addEventListener('visibilitychange', refresh);
setInterval(refresh, 60_000);
addEventListener('hashchange', route);
history.scrollRestoration = 'manual';
route();
