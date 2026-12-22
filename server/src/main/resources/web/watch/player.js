// The full-window player. A file is repackaged in the browser when it can be read (sound and
// subtitles then always work), and handed to the browser as it is when it can't.
import { library, local } from './store.js';
import { Link, Refused, Unreadable } from './link.js';

const hostOf = (u) => { try { return new URL(u).host; } catch { return '?'; } };
/** Sites whose links the browser wasn't allowed to read, since the page was opened. */
const closed = new Set();
import * as addons from './addons.js';
import { RemuxPlayer, Unplayable, canRemux } from './remux.js';
import { MkvSubtitles, parseFile } from './mkvsubs.js';
import { choices, clock, dialog, el, icon, iconButton, pill, toast } from './ui.js';

const root = document.getElementById('player');
let session = null;
export const playing = () => !!session;

// Browsers, addons and files name languages differently ("ja", "jpn", "Japanese").
const LANGS = { ja: 'jpn japanese', en: 'eng english', es: 'spa spanish', fr: 'fre fra french', de: 'ger deu german', it: 'ita italian', pt: 'por portuguese', ko: 'kor korean', zh: 'chi zho chinese', hi: 'hin hindi', ar: 'ara arabic', ru: 'rus russian' };
const speaks = (language, code) => { const l = (language || '').toLowerCase(); return !!code && (l === code || l.startsWith(code + '-') || (LANGS[code] || '').split(' ').some((w) => l === w || (w.length > 3 && l.startsWith(w)))); };
const languageName = (l) => { const code = Object.keys(LANGS).find((c) => speaks(l, c)) || l; try { return new Intl.DisplayNames(undefined, { type: 'language' }).of(code); } catch { return l || 'Unknown'; } };
const partial = (t) => t.forced || /sign|song|forced|karaoke/i.test(t.name);

export async function play(request) {
  close();
  const s = (session = new Session(request));
  await s.start();
}
export function close() { const s = session; session = null; s?.end(); }

class Session {
  constructor({ details, episode, option, start, languages }) {
    Object.assign(this, { details, episode, option, from: start || 0 });
    const anime = details.item.kind === 'ANIME', d = { animeAudio: 'ja', animeSubs: 'en', otherAudio: 'en', otherSubs: 'off', ...library.stored('default_languages') };
    this.want = languages || (anime ? { audio: d.animeAudio, subs: d.animeSubs } : { audio: d.otherAudio, subs: d.otherSubs });
    this.subs = []; this.sub = null; this.saved = 0;
    this.build();
  }
  get live() { return session === this; }

  build() {
    const v = (this.video = el('video', { playsinline: true, autoplay: true }));
    const label = this.details.movie ? '' : `${addons.episodeLabel(this.details, this.episode)} · ${this.episode.title}`;
    this.cues = el('div', { class: 'cues' }); this.busy = el('div', { class: 'spinner' }); this.notice = el('div', { class: 'notice', hidden: true });
    this.playButton = iconButton('pause', 'Pause', () => this.toggle(), 'big');
    this.bar = el('input', { type: 'range', min: 0, max: 1000, value: 0, step: 'any', 'aria-label': 'Position' });
    this.time = el('span', { text: '0:00' }); this.left = el('span');
    this.next = addons.neighbour(this.details, this.episode, 1);
    this.nextButton = this.next && pill('Next episode', () => this.playNext(), { cls: 'filled upnext', ic: 'next' });
    if (this.nextButton) this.nextButton.hidden = true;
    this.volume = iconButton('volume', 'Mute', () => { v.muted = !v.muted; });
    const full = document.documentElement.requestFullscreen || document.documentElement.webkitRequestFullscreen;
    root.replaceChildren(v, this.cues, this.busy,
      el('div', { class: 'controls' },
        el('header', {}, iconButton('back', 'Close player', () => close()), el('div', {}, el('b', { text: this.details.item.title }), label && el('small', { text: label }))),
        el('div', { class: 'middle' }, iconButton('back10', 'Back 10 seconds', () => this.skip(-10)), this.playButton, iconButton('fwd10', 'Forward 10 seconds', () => this.skip(10))),
        el('footer', {}, el('div', { class: 'seek' }, this.time, this.bar, this.left),
          el('div', { class: 'tools' }, this.volume, el('span', { class: 'space' }), this.next && iconButton('next', 'Next episode', () => this.playNext()), iconButton('tune', 'Audio, subtitles and speed', () => this.tracks()), full && iconButton('full', 'Full screen', () => this.fullscreen())))),
      this.nextButton || '', this.notice);
    root.hidden = false; document.body.classList.add('playing');
    this.bar.addEventListener('input', () => { this.dragging = true; this.time.textContent = clock((this.bar.value / 1000) * this.duration); this.wake(); });
    this.bar.addEventListener('change', () => { this.dragging = false; this.seek((this.bar.value / 1000) * this.duration); });
    this.abort = new AbortController();
    const on = (target, name, fn) => target.addEventListener(name, fn, { signal: this.abort.signal });
    on(v, 'timeupdate', () => this.tick());
    // A slow start that got going after all.
    on(v, 'timeupdate', () => { if (this.stuck && v.currentTime > this.from + 1) { this.stuck = false; this.notice.hidden = true; } });
    on(v, 'playing', () => { this.started = true; this.busy.hidden = true; });
    for (const e of ['waiting', 'seeking', 'loadstart']) on(v, e, () => { this.busy.hidden = false; });
    for (const e of ['seeked', 'canplay']) on(v, e, () => { this.busy.hidden = true; this.tick(); });
    for (const e of ['play', 'pause']) on(v, e, () => { this.playButton.replaceChildren(icon(v.paused ? 'play' : 'pause')); this.playButton.setAttribute('aria-label', v.paused ? 'Play' : 'Pause'); if (v.paused) this.save(); this.wake(); });
    on(v, 'volumechange', () => this.volume.replaceChildren(icon(v.muted ? 'muted' : 'volume')));
    on(v, 'ended', () => { this.save(); if (this.next && library.setting('autoplay_next', true) !== false && this.duration > 180) this.playNext(); else if (this.live) this.wake(true); });
    on(v, 'error', () => { if (!this.native) return;
      // The browser gave up on a playlist: read it ourselves.
      if (this.playlist && !this.unreadable && !this.started) this.convert(false);
      else this.failed(new Unplayable("This browser can't play this file."));
    });
    on(document, 'keydown', (e) => this.key(e));
    on(root, 'pointermove', (e) => { if (e.pointerType === 'mouse') this.wake(); });
    on(root, 'click', (e) => {
      if (e.target.closest('button, input, .notice')) return;
      if (e.pointerType === 'mouse' || matchMedia('(hover: hover)').matches) this.toggle();
      else root.classList.contains('idle') ? this.wake() : this.sleep();
    });
    on(root, 'dblclick', (e) => { if (!e.target.closest('button, input') && matchMedia('(hover: hover)').matches) this.fullscreen(); });
    on(window, 'pagehide', () => this.save(true));
    on(document, 'visibilitychange', () => { if (document.hidden) this.save(true); });
    this.wake();
    if ('mediaSession' in navigator) {
      navigator.mediaSession.metadata = new MediaMetadata({ title: this.details.movie ? this.details.item.title : `${this.details.item.title} · ${label}`, artwork: this.details.item.poster ? [{ src: this.details.item.poster }] : [] });
      const act = (n, f) => { try { navigator.mediaSession.setActionHandler(n, f); } catch { /* not offered here */ } };
      act('play', () => v.play()); act('pause', () => v.pause()); act('seekbackward', () => this.skip(-10)); act('seekforward', () => this.skip(10)); act('nexttrack', this.next ? () => this.playNext() : null);
    }
  }

  get duration() { const d = this.remux?.duration || this.video.duration; return Number.isFinite(d) ? d : 0; }

  // ---------- opening ----------

  async start() {
    this.loadFiles();
    // Never spin for ever: some sites just don't answer.
    setTimeout(() => { if (this.live && !this.started && this.notice.hidden) this.tell("This stream is taking a long time to start.", pill('Pick another stream', () => this.another(), { cls: 'filled' }), pill('Keep waiting', () => { this.notice.hidden = true; this.busy.hidden = false; })); }, 30_000);
    const { url, headers } = this.option, relay = local.get('relay') === '1';
    this.playlist = /\.m3u8(\?|$)/i.test(url);
    if (headers && Object.keys(headers).length) return relay ? this.convert(true) : this.blocked('This site expects something browsers can’t send.');
    if (!/^https:/i.test(url) && location.protocol === 'https:') return relay ? this.convert(true) : this.blocked('This link isn’t secure (http), so the browser won’t open it.');
    if (!canRemux()) return this.direct();
    if (this.playlist && this.video.canPlayType('application/vnd.apple.mpegurl')) return this.direct();
    // Its links couldn't be read here before, and looking one up can take the addon many seconds.
    this.convert(relay && closed.has(hostOf(url)));
  }

  async convert(relayed) {
    this.relayed = relayed; this.native = false;
    const link = (this.link = new Link(this.option.url, { relay: relayed, headers: this.option.headers }));
    const embedded = new MkvSubtitles();
    embedded.onTracks = (tracks) => {
      for (const t of tracks) this.subs.push({ ...t, label: [languageName(t.language), t.name].filter(Boolean).join(' · ') });
      this.chooseSubtitles();
    };
    try {
      const url = await link.open();
      if (!this.live) return link.drop();
      this.remux = new RemuxPlayer(this.video, url, { fetchFn: embedded.through(link.fetch), onError: (e) => this.failed(e) });
      await this.remux.open({ start: this.from, pickAudio: (tracks) => this.pickAudio(tracks) });
      if (this.live) this.video.play().catch(() => this.wake(true));
    } catch (e) {
      link.drop();
      this.remux?.close(); this.remux = null;
      if (!this.live) return;
      if (e instanceof Unreadable && !relayed) closed.add(hostOf(this.option.url));
      if (e instanceof Unreadable && !relayed) return local.get('relay') === '1' ? this.convert(true) : this.direct(true);
      this.failed(e);
    }
  }

  /** Straight from the site. [unreadable]: the page can't look inside, so sound may be missing. */
  direct(unreadable = false) {
    this.unreadable = unreadable; this.native = true;
    const v = this.video;
    v.src = this.option.url;
    if (this.from) v.addEventListener('loadedmetadata', () => { v.currentTime = this.from; }, { once: true });
    v.play().catch(() => this.wake(true));
    if (!unreadable) return;
    // Safari can wait forever on a file it can't open, without an error.
    setTimeout(() => { if (this.live && !v.paused && v.readyState < 3 && v.currentTime < this.from + 0.5) this.blocked('This site doesn’t let browsers read its files.'); }, 12_000);
    setTimeout(() => {
      if (this.live && this.started && v.currentTime > this.from + 2 && v.webkitAudioDecodedByteCount === 0) this.offerRelay('This browser can’t play this file’s sound by itself.');
    }, 6000);
  }

  pickAudio(tracks) {
    const code = this.want.audio;
    return tracks.find((t) => speaks(t.languageCode, code) && !/comment/i.test(t.name || '')) ?? tracks[0];
  }

  // ---------- when it doesn't work ----------

  failed(e) {
    if (!this.live) return;
    console.warn('Playback failed', e);
    this.lastError = String(e?.message || e).replace(/https?:\/\/\S+/g, '(link)');
    if (!this.relayed && ((this.unreadable && !this.started) || e instanceof Unreadable)) return this.blocked('This site doesn’t let browsers read its files.');
    const text = e instanceof Unplayable || e instanceof Refused ? e.message : 'The stream stopped working.';
    this.tell(text, pill('Pick another stream', () => this.another(), { cls: 'filled' }), pill('Try again', () => this.again()));
  }
  blocked(why) { if (this.live) { this.stuck = true; this.offerRelay(why, true); } }
  offerRelay(why, stuck = false) {
    this.tell(`${why} It can go through your own server instead. That uses your server's data (about twice the file's size), and some debrid services don't like two addresses at once.`,
      pill('Use my server', () => { local.set('relay', '1'); this.again(); }, { cls: 'filled' }),
      stuck ? pill('Pick another stream', () => this.another()) : pill('Not now', () => { this.notice.hidden = true; }));
  }
  tell(text, ...buttons) { this.busy.hidden = true; this.notice.replaceChildren(el('p', { text }), el('div', { class: 'buttons' }, buttons.filter(Boolean)), el('button', { class: 'details', text: 'Copy details', onclick: () => this.copyDetails() })); this.notice.hidden = false; this.wake(true); }
  /** For reporting a problem: what happened, without the link itself (it can hold keys). */
  copyDetails() {
    const host = hostOf, { option: o, video: v, link } = this;
    const text = JSON.stringify({ said: this.notice.querySelector('p')?.textContent, stream: o.label, from: host(o.url), led: link && host(link.final), type: /\.(\w{2,5})(\?|$)/.exec(o.url)?.[1], secure: /^https:/.test(o.url), headers: Object.keys(o.headers || {}),
      way: this.native ? 'browser' : 'repackaged', relayed: !!this.relayed, requests: link?.requests, lookups: link?.lookups, error: this.lastError || v.error?.message, ready: v.readyState, at: v.currentTime, browser: navigator.userAgent }, null, 1);
    navigator.clipboard?.writeText(text).then(() => toast('Copied'), () => toast("Couldn't copy"));
  }
  again() { play({ ...this, start: this.video.currentTime || this.from, languages: this.want }); }
  async another() {
    const { options } = await addons.streams(this.details, this.episode);
    if (!this.live) return;
    const pick = await dialog('Pick another stream', (done) => options.map((o) => el('button', { class: 'stream', onclick: () => done(o) }, el('b', { text: o.label }), o.detail && el('small', { text: o.detail }), addons.warning(o) && el('small', { class: 'warn', text: addons.warning(o) }))));
    if (pick) play({ details: this.details, episode: this.episode, option: pick, start: this.video.currentTime || this.from, languages: this.want });
  }

  // ---------- subtitles ----------

  loadFiles() {
    for (const f of this.option.subtitles) this.subs.push({ language: f.lang, name: '', label: languageName(f.lang), url: f.url, cues: [] });
    this.chooseSubtitles();
  }
  chooseSubtitles() {
    if (this.subPicked || !this.want.subs || this.want.subs === 'off') return;
    const mine = this.subs.filter((t) => speaks(t.language, this.want.subs));
    this.useSubtitles(mine.find((t) => !partial(t)) ?? mine[0] ?? null);
  }
  async useSubtitles(t) {
    this.sub = t;
    if (t?.url && !t.loaded) {
      t.loaded = true;
      try { t.cues = parseFile(await (await fetch(t.url, { referrerPolicy: 'no-referrer', credentials: 'omit' })).text()); }
      catch { if (this.sub === t) toast("Couldn't load those subtitles"); t.loaded = false; }
    }
    this.drawCues();
  }
  drawCues() {
    const now = this.video.currentTime, showing = [];
    // Newest first; nothing on screen lasts longer than half a minute.
    const cues = this.sub?.cues || [];
    let lo = 0, hi = cues.length;
    while (lo < hi) { const m = (lo + hi) >> 1; if (cues[m].start <= now) lo = m + 1; else hi = m; }
    for (let i = lo - 1; i >= 0 && cues[i].start > now - 30; i--) if (cues[i].end > now) showing.unshift(cues[i]);
    const key = showing.map((c) => c.start + c.text).join('\n');
    if (key === this.cueKey) return;
    this.cueKey = key;
    const part = (top) => el('div', { class: top ? 'top' : 'bottom' }, showing.filter((c) => !!c.top === top).map((c) => el('p', { class: c.italic ? 'italic' : '', text: c.text })));
    this.cues.replaceChildren(part(true), part(false));
  }

  async tracks() {
    const v = this.video, audio = this.remux?.audioTracks || [];
    const pick = await dialog('Audio, subtitles and speed', (done) => [
      audio.length ? el('h3', { text: 'Audio' }) : null,
      ...choices(audio.map((t) => [[languageName(t.languageCode), t.name].filter(Boolean).join(' · '), () => { this.want.audio = t.languageCode; this.remux.setAudio(t); }, t === this.remux.audio]), done),
      el('h3', { text: 'Subtitles' }),
      ...choices([['Off', () => { this.subPicked = true; this.want.subs = 'off'; this.useSubtitles(null); }, !this.sub], ...this.subs.map((t) => [t.label, () => { this.subPicked = true; this.want.subs = Object.keys(LANGS).find((c) => speaks(t.language, c)) || t.language; this.useSubtitles(t); }, t === this.sub])], done),
      el('h3', { text: 'Speed' }),
      el('div', { class: 'chips' }, [0.75, 1, 1.25, 1.5, 2].map((r) => el('button', { class: 'chip', 'aria-pressed': String(v.playbackRate === r), onclick: () => done(() => { v.playbackRate = r; }), text: r + '×' }))),
    ].filter(Boolean));
    pick?.();
  }

  // ---------- controls ----------

  toggle() { const v = this.video; v.paused ? v.play().catch(() => {}) : v.pause(); }
  skip(by) { this.seek(this.video.currentTime + by); }
  seek(to) { this.video.currentTime = Math.min(Math.max(0, to), Math.max(0, this.duration - 0.5)); this.tick(); this.wake(); }
  fullscreen() {
    const e = document.documentElement;
    if (document.fullscreenElement || document.webkitFullscreenElement) (document.exitFullscreen || document.webkitExitFullscreen).call(document);
    else (e.requestFullscreen || e.webkitRequestFullscreen)?.call(e);
  }
  key(e) {
    if (document.getElementById('dialog').open || e.ctrlKey || e.metaKey || e.altKey) return;
    const act = { ' ': () => this.toggle(), k: () => this.toggle(), ArrowLeft: () => this.skip(-10), ArrowRight: () => this.skip(10), f: () => this.fullscreen(), m: () => { this.video.muted = !this.video.muted; }, n: () => this.playNext(), Escape: () => close() }[e.key];
    if (!act || (e.key === ' ' && e.target.closest('button'))) { this.wake(); return; }
    e.preventDefault(); act(); this.wake();
  }
  wake(stay) {
    root.classList.remove('idle');
    clearTimeout(this.idle);
    if (!stay) this.idle = setTimeout(() => this.sleep(), 3000);
  }
  sleep() { if (this.live && !this.video.paused && !this.dragging && this.notice.hidden) root.classList.add('idle'); }

  tick() {
    const t = this.video.currentTime, d = this.duration;
    if (!this.dragging && d) { this.bar.value = (t / d) * 1000; this.bar.style.setProperty('--share', (t / d) * 100 + '%'); this.time.textContent = clock(t); this.left.textContent = '-' + clock(d - t); }
    this.drawCues();
    if (this.nextButton && d > 180) this.nextButton.hidden = d - t > 30;
    if (this.started && Date.now() - this.saved > 30_000) this.save();
  }
  save(leaving = false) {
    if (!this.started || !this.live && !leaving) return;
    this.saved = Date.now();
    const t = this.video.ended ? this.duration : this.video.currentTime;
    if (t > 5 && this.duration > 60) library.record(this.details.item, this.episode.videoId, addons.episodeLabel(this.details, this.episode), t, this.duration, { leaving, quiet: true });
  }

  async playNext() {
    if (!this.next || this.leaving) return;
    this.leaving = true;
    this.save(); this.video.pause(); this.busy.hidden = false;
    const { options } = await addons.streams(this.details, this.next).catch(() => ({ options: [] }));
    if (!this.live) return;
    const option = addons.similar(this.option, options);
    if (option) play({ details: this.details, episode: this.next, option, start: 0, languages: this.want });
    else { this.leaving = false; this.tell('No streams for the next episode yet.'); }
  }

  end() {
    this.saveLast();
    this.abort.abort(); clearTimeout(this.idle);
    this.link?.drop(); this.remux?.close();
    this.video.pause(); this.video.removeAttribute('src'); this.video.load();
    root.replaceChildren(); root.hidden = true; root.classList.remove('idle');
    document.body.classList.remove('playing');
    if ('mediaSession' in navigator) navigator.mediaSession.metadata = null;
    setTimeout(() => { if (!session) { if (document.fullscreenElement) document.exitFullscreen(); document.dispatchEvent(new Event('playerclosed')); } });
  }
  saveLast() { this.save(true); }
}
