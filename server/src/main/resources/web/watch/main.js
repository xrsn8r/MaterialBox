import { api, accept, library, lastProfile, local, signOut, signedIn, SignedOut } from './store.js';
import { character } from '../characters.js';
import * as passkeys from '../passkeys.js';
import * as addons from './addons.js';
import * as filters from './filters.js';
import { argb, choices, dialog, el, icon, img, message, pill } from './ui.js';
import { close, expand, hooks, minimise, watching } from './player.js';
import { genrePage, here, homePage, libraryPage, link, searchPage, titlePage } from './pages.js';
import { playNow } from './start.js';

const page = document.getElementById('page'), nav = document.getElementById('nav');
let profiles = [], profile = null, visit = 0;

// ---------- navigation ----------

const TABS = [['', 'Home', 'home'], ['search', 'Search', 'search'], ['library', 'Library', 'library']];
const scrolls = new Map();

let onWatch = false; // the player's page is open, with the page it was opened from still underneath
async function route() {
  const [to, ...at] = location.hash.slice(1).split('/').map(decodeURIComponent);
  if (to === 'watch') {
    if (expand(at[1])) { onWatch = true; return; }
    history.replaceState(null, '', `#title/${at.map(encodeURIComponent).join('/')}`); // no longer playing
  }
  const same = onWatch && location.hash.slice(1) === here.shown;
  onWatch = false;
  minimise();
  if (same) { again(); return; }
  const now = ++visit, live = () => now === visit;
  if (here.shown != null) scrolls.set(here.shown, scrollY);
  here.redraw = null;
  const hash = location.hash.slice(1), [name, ...rest] = hash.split('/').map(decodeURIComponent);
  try {
    if (!signedIn()) return signIn();
    if (!profile) return await whoIsWatching(live);
    nav.hidden = false;
    drawNav(name);
    if (name === 'title') await titlePage(rest[0], rest[1], live);
    else if (name === 'search') await searchPage(rest.join('/'), live);
    else if (name === 'genre') await genrePage(rest.join('/'), live);
    else if (name === 'library') libraryPage(rest[0] || 'watchlist');
    else if (name === 'settings') settingsPage();
    else await homePage(live, (into) => passkeyNotice(into, live));
    if (live()) { here.shown = hash; scrollTo(0, scrolls.get(hash) || 0); }
  } catch (e) { if (live()) failed(e); }
}

function failed(e) {
  if (e instanceof SignedOut) { close(); profile = null; library.clear(); signIn(e.message); return; }
  page.replaceChildren(message('Something went wrong', e.name === 'TypeError' ? "Couldn't connect. Check your connection." : e.message, pill('Try again', route, { cls: 'filled' })));
}
function drawNav(current) {
  nav.replaceChildren(
    ...TABS.map(([to, label, ic]) => el('a', { href: '#' + to, 'aria-current': current === to ? 'page' : null }, icon(ic), el('span', { text: label }))),
    el('a', { class: 'me', href: '#settings', 'aria-current': current === 'settings' ? 'page' : null, 'aria-label': `Settings, ${profile.name}` }, person(profile), el('span', { text: 'Settings' })));
}
const person = (p) => el('span', { class: 'person', '--person': argb(p.color) }, character(p.avatar, p.color) || (p.name.trim()[0] || '?').toUpperCase());

/** A quiet list: what there is, and how it's set. */
function settingsPage() {
  here.redraw = settingsPage;
  const line = (ic, title, detail, onclick) => el('button', { class: 'setting', onclick }, icon(ic), el('span', {}, el('b', { text: title }), el('small', { text: detail })));
  const leave = async (out) => { close(); if (out) await signOut(); profile = null; if (!out) library.clear(); location.hash = ''; route(); };
  const black = library.setting('pure_black', false) === true, f = filters.prefs();
  const kept = [f.maxSizeGb && `up to ${f.maxSizeGb} GB`, f.maxQuality && `at most ${f.maxQuality === 2160 ? '4K' : f.maxQuality + 'p'}`, f.minQuality && `at least ${f.minQuality === 2160 ? '4K' : f.minQuality + 'p'}`, f.hiddenCodecs.length && `no ${f.hiddenCodecs.join(' or ')}`, f.cachedOnly && 'cached only'].filter(Boolean).join(', ');
  page.replaceChildren(el('h1', { class: 'screen', text: 'Settings' }), el('div', { class: 'settings' },
    line('palette', 'Appearance', THEMES[library.setting('theme_mode', 'SYSTEM')] + (black ? ', pure black' : ''), appearance),
    line('playback', 'Playback', `Openings: ${(SKIP_MODES[library.setting('skip_mode', 'BUTTON')] || 'Button').toLowerCase()}${library.setting('autoplay_next', true) ? ', autoplay' : ''}`, playbackSettings),
    line('tune', 'Stream filters', kept ? kept[0].toUpperCase() + kept.slice(1) : 'Everything your addons find', async () => { await dialog('Stream filters', filters.editor); here.redraw?.(); }),
    line('refresh', 'Refresh catalogs', 'They refresh by themselves every hour', async () => { await addons.forget(); location.hash = ''; }),
    line('people', 'Switch profile', profile.name, () => leave(false)),
    line('devices', 'Profiles, addons and devices', 'Also passkeys and backups', () => { location.href = '../'; }),
    line('out', 'Sign out', 'On this browser only', () => leave(true))));
}

const THEMES = { SYSTEM: 'System', LIGHT: 'Light', DARK: 'Dark' };
async function appearance() {
  const mode = library.setting('theme_mode', 'SYSTEM'), black = library.setting('pure_black', false) === true;
  const pick = await dialog('Appearance', (close) => [...choices([...Object.entries(THEMES).map(([m, t]) => [t, m, mode === m]), ['Pure black', 'black', black, 'For dark pages']], close), el('p', { class: 'hint', text: 'These also apply to your other devices.' })]);
  if (!pick) return;
  library.write([pick === 'black' ? ['setting', 'pure_black', !black] : ['setting', 'theme_mode', pick]]);
  appearance();
}

const SKIP_MODES = { BUTTON: 'Button', AUTO: 'Automatic', OFF: 'Off' };
async function playbackSettings() {
  const relay = local.get('relay') === '1', auto = library.setting('autoplay_next', true);
  const pick = await dialog('Playback', (close) => choices([
    ['Play the next episode by itself', 'auto', auto, 'Also applies to your other devices'],
    ['Skip openings and endings', 'skip', null, `Anime only · ${SKIP_MODES[library.setting('skip_mode', 'BUTTON')] || 'Button'}`],
    ['Play blocked files through your server', 'relay', relay, "For sites that don't let browsers read their files. Uses your server's data, in this browser only."],
  ], close));
  if (pick === 'auto') library.write([['setting', 'autoplay_next', !auto]]);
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
  const gate = (...content) => page.replaceChildren(el('section', { class: 'gate' }, img('../icon.svg', 'logo'), el('h1', { text: 'MaterialBox' }), ...content));
  gate(el('div', { class: 'spinner' }));
  let ways;
  try { ways = await api('GET', '/auth'); } catch (e) { if (now === visit) gate(el('p', { class: 'error', text: e.message }), pill('Try again', () => signIn())); return; }
  if (now !== visit) return;
  way ||= ways.passkeys && passkeys.supported() ? 'passkey' : 'code';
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
    : [typed({ autocomplete: 'off', autocapitalize: 'characters', spellcheck: 'false', 'aria-label': 'Recovery code', placeholder: 'Recovery code' }, (code) => api('POST', '/recovery', { code, deviceName }))];
  const others = [['passkey', 'Use a passkey', ways.passkeys && passkeys.supported()], ['code', 'Use a recovery code', ways.passkeys]];
  gate(...main, el('div', { class: 'buttons ways' }, pill('Use a code', () => withCode(deviceName)), ...others.filter(([w, , can]) => can && w !== way).map(([w, label]) => pill(label, () => signIn('', w)))));
  page.querySelector('.gate input')?.focus();
}

/** Until there's a passkey: Home asks to set one up. "Later" hides it for a week. */
async function passkeyNotice(into, live) {
  if (Date.now() < Number(local.get('passkey_later'))) return;
  const ways = await api('GET', '/auth').catch(() => null);
  if (!live() || !ways || ways.passkeys) return;
  into.replaceChildren(el('section', { class: 'notice-card' },
    el('div', {}, el('h2', { text: 'Add a passkey' }), el('p', { text: 'Sign in with your fingerprint, face or device PIN.' })),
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

/** "Who's watching?" and the PIN page: always dark, over a haze of [who]'s colours: eight lights on an oval around the middle. */
const haze = (who, cls, ...content) => page.replaceChildren(el('section', { class: 'gate who ' + cls },
  el('div', { class: 'haze', 'aria-hidden': 'true' }, [0, 1, 2, 3, 4, 5, 6, 7].map((i) => {
    const a = ((i + .5) / 8) * 2 * Math.PI + Math.PI * .6;
    return el('i', { '--person': argb(who[Math.floor((i * who.length) / 8)].color), '--x': 50 + 55 * Math.cos(a) + '%', '--y': 45 + 45 * Math.sin(a) + '%' });
  })), content));

function people(current) {
  haze(profiles, '', el('h1', { text: "Who's watching?" }),
    el('div', { class: 'people' }, profiles.map((p) => el('button', { onclick: () => (p.locked ? pinPage(p) : enter(p)) }, el('span', { class: p === current ? 'face current' : 'face' }, person(p), p.locked && el('span', { class: 'locked', role: 'img', 'aria-label': 'Locked' }, icon('lock'))), el('span', { text: p.name })))));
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
  haze([p], 'pin', person(p), el('h1', { text: p.name }), dots, err, el('div', { class: 'keys' }, [...'123456789'].map(key), el('span'), key('0'), del),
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

// ---------- staying up to date ----------

const again = () => { const y = scrollY; here.redraw?.(); scrollTo(0, y); };
Object.assign(hooks, { playNow, link });
library.addEventListener('change', () => { theme(); if (!watching()) again(); });
document.addEventListener('playerclosed', again);
const refresh = () => { if (profile && !document.hidden) library.sync().catch((e) => { if (e instanceof SignedOut) failed(e); }); };
document.addEventListener('visibilitychange', refresh);
setInterval(refresh, 60_000);
addEventListener('hashchange', route);
history.scrollRestoration = 'manual';
route();
