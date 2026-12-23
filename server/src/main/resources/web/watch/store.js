// The signed-in account: talks to the sync server and keeps the profile's records (the same ones
// the apps sync, see server/README.md) in memory. Changes are sent straight away.
const TOKEN = 'mb_token'; // shared with the manage page
const PROFILE = 'mb_profile';

export class SignedOut extends Error {}

const get = (k) => { try { return localStorage.getItem(k); } catch { return null; } };
const set = (k, v) => { try { v == null ? localStorage.removeItem(k) : localStorage.setItem(k, v); } catch { /* private window */ } };

export async function api(method, path, body, keepalive = false) {
  const res = await fetch('/api' + path, {
    method, keepalive,
    headers: { ...(body !== undefined && { 'Content-Type': 'application/json' }), ...authHeader() },
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  if (res.status === 401 && path !== '/login') { set(TOKEN, null); throw new SignedOut('You were signed out.'); }
  if (!res.ok) throw Object.assign(new Error((await res.json().catch(() => ({}))).error || `The server answered with error ${res.status}.`), { status: res.status });
  return res.status === 204 || res.status === 202 ? null : res.json();
}
export const authHeader = () => { const t = get(TOKEN); return t ? { Authorization: 'Bearer ' + t } : {}; };
export const signedIn = () => !!get(TOKEN);
export const accept = (login) => set(TOKEN, login.token);
export const lastProfile = () => get(PROFILE);
export async function signOut() { await api('POST', '/logout').catch(() => {}); set(TOKEN, null); set(PROFILE, null); local.set('art', null); library.clear(); await self.caches?.delete('addons').catch(() => {}); }

/** This browser's own choices. */
export const local = { get: (k) => get('mb_' + k), set: (k, v) => set('mb_' + k, v) };

const id = (kind, key) => kind + '\n' + key;
const WATCHED_AT = 0.9, FINISHED_AT = 0.95;

class Library extends EventTarget {
  records = new Map(); account = new Map(); since = 0; sinceAccount = 0; profile = null; unsent = [];

  clear() { this.records.clear(); this.account.clear(); this.since = this.sinceAccount = 0; this.profile = null; this.unsent = []; }

  async open(profile) {
    // Whatever is still going belongs to the profile being left: let it finish, and send what it still had.
    await this.syncing?.catch(() => {});
    if (this.unsent.length) await this.sync().catch(() => {});
    this.clear();
    this.profile = profile;
    await this.sync();
    set(PROFILE, profile);
  }

  /** Fetches what other devices changed, after sending anything that didn't get through. */
  async sync() {
    const profile = this.profile;
    if (!profile || this.syncing) return this.syncing;
    this.syncing = (async () => {
      const sending = this.unsent.splice(0); // pull() takes away what got through
      try {
        const mine = await this.pull(profile, this.records, this.since, sending);
        if (this.profile !== profile) return;
        this.since = mine.since;
        const shared = await this.pull('_account', this.account, this.sinceAccount, []);
        this.sinceAccount = shared.since;
        if (mine.changed || shared.changed) this.dispatchEvent(new Event('change'));
      } catch (e) { if (this.profile === profile) this.unsent.unshift(...sending); throw e; }
    })().finally(() => { this.syncing = null; });
    return this.syncing;
  }

  async pull(scope, into, since, changes) {
    let changed = false;
    for (;;) {
      const batch = changes.slice(0, 500);
      const r = await api('POST', '/sync', { profile: scope, since, changes: batch });
      changes.splice(0, batch.length);
      for (const c of r.changes) {
        const k = id(c.kind, c.key), have = into.get(k);
        if (have && have.updatedAt >= c.updatedAt) continue;
        into.set(k, c); changed = true;
      }
      since = r.seq;
      if (!r.more && !changes.length) return { since, changed };
    }
  }

  /** Applies changes here at once and sends them. [leaving]: the page is closing. */
  write(changes, { leaving = false, quiet = false } = {}) {
    const now = Date.now();
    const out = changes.map(([kind, key, value]) => {
      const before = this.records.get(id(kind, key));
      const c = { kind, key, updatedAt: Math.max(now, (before?.updatedAt ?? 0) + 1), ...(value === null ? { deleted: true } : { value }) };
      this.records.set(id(kind, key), c);
      return c;
    });
    this.unsent.push(...out);
    if (leaving) api('POST', '/sync', { profile: this.profile, since: Number.MAX_SAFE_INTEGER, changes: this.unsent }, true).catch(() => {});
    else this.sync().catch(() => {}).then(() => { if (this.unsent.length && !this.syncing) this.sync().catch(() => {}); });
    if (!quiet) this.dispatchEvent(new Event('change'));
  }

  all(kind) {
    const list = [];
    for (const r of this.records.values()) if (r.kind === kind && !r.deleted) list.push(r);
    return list;
  }
  has(kind, key) { const r = this.records.get(id(kind, key)); return !!r && !r.deleted; }
  value(kind, key) { const r = this.records.get(id(kind, key)); return r && !r.deleted ? r.value : undefined; }
  setting(name, fallback) { return this.value('setting', name) ?? fallback; }
  /** A setting the apps store as JSON inside a string. */
  stored(name) { try { return JSON.parse(this.value('setting', name) ?? 'null'); } catch { return null; } }

  get addonUrls() { return this.setting('addon_urls', []); }
  /** Continue watching: in progress, newest first, without titles that were removed from it. */
  get continuing() { return this.entries('progress').filter((e) => !this.has('hidden', e.item.id)); }
  get history() { return this.entries('log'); }
  get watchlist() { return this.all('watchlist').sort((a, b) => b.updatedAt - a.updatedAt).map((r) => r.value).filter((i) => i?.id); }
  entries(kind) { return this.all(kind).map((r) => r.value).filter((e) => e?.item?.id).sort((a, b) => b.updatedAt - a.updatedAt); }

  isWatched(itemId, videoId) { return this.has('watched', `${itemId}|${videoId}`); }
  entry(itemId, videoId) {
    const p = this.value('progress', itemId);
    return p?.videoId === videoId ? p : this.value('log', `${itemId}|${videoId}`);
  }
  resumeAt(itemId, videoId) { const p = this.value('progress', itemId); return p?.videoId === videoId ? p.positionMs / 1000 : 0; }

  /** Same rules as the apps: past 90% is watched, past 95% leaves Continue watching. */
  record(item, videoId, episodeLabel, position, duration, options) {
    if (!(duration > 0)) return;
    const slim = strip(item);
    const entry = { item: slim, videoId, episodeLabel, positionMs: Math.round(position * 1000), durationMs: Math.round(duration * 1000), updatedAt: Date.now() };
    const share = position / duration;
    const changes = [['log', `${item.id}|${videoId}`, entry], ['progress', item.id, share > FINISHED_AT ? null : entry]];
    if (this.has('hidden', item.id)) changes.push(['hidden', item.id, null]);
    if (share >= WATCHED_AT && !this.isWatched(item.id, videoId)) changes.push(['watched', `${item.id}|${videoId}`, true]);
    this.write(changes, options);
  }

  setWatched(itemId, videoIds, on) { this.write(videoIds.map((v) => ['watched', `${itemId}|${v}`, on ? true : null])); }
  toggleWatchlist(item) { const on = !this.has('watchlist', item.id); this.write([['watchlist', item.id, on ? strip(item) : null]]); return on; }
  removeFromContinue(itemId) { this.write([['progress', itemId, null], ['hidden', itemId, true]]); }
}

/** A title as the apps store it. */
const strip = ({ id, type, kind, title, poster, background, year, logo, genres, runtime, rating }) =>
  JSON.parse(JSON.stringify({ id, type, kind, title, poster, background, year, logo, genres: genres || [], runtime, rating }, (_, v) => v ?? undefined));

export const library = new Library();
