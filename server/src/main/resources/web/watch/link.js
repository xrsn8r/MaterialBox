// One stream's address. Addon links are often redirects that the addon works out afresh for every
// request, and reading a video takes many, so the link is followed once and the file read from
// where it led. Everything the player downloads goes through here, by way of the server if allowed.
import { authHeader } from './store.js';

export class Refused extends Error {
  constructor(status, wait) {
    super(status === 429 ? `The site is getting too many requests. Try again in ${wait > 90 ? Math.ceil(wait / 60) + ' minutes' : wait + ' seconds'}.` : `The link doesn't work any more (error ${status}).`);
    this.status = status;
  }
}
/** The request itself was stopped: by the browser's rules, or because nothing answered. */
export class Unreadable extends Error {}

export const waitOf = (res) => { const s = parseInt(res.headers.get('retry-after'), 10); return s > 0 ? Math.min(s, 3600) : 60; };

const sizeOf = (res) => /\/(\d+)$/.exec(res.headers.get('content-range') || '')?.[1];

export class Link {
  requests = 0; lookups = 0;
  constructor(url, { relay = false, headers } = {}) { Object.assign(this, { original: url, final: url, relay, headers }); }

  /** Follows the link. The answer is kept: it's the start of the file, which is wanted next. */
  async open() {
    this.lookups++;
    this.kept = await this.#get(this.original, { headers: { Range: 'bytes=0-' } });
    this.final = this.#whereOf(this.kept) || this.original;
    this.size = sizeOf(this.kept);
    if (!this.kept.ok) { const { status } = this.kept, wait = waitOf(this.kept); this.drop(); throw new Refused(status, wait); }
    return this.final;
  }
  drop() { this.kept?.body?.cancel().catch(() => {}); this.kept = null; }

  fetch = async (input, init = {}) => {
    const url = String(input?.url ?? input), range = new Headers(init.headers).get('range');
    if (this.kept && url === this.final && range === 'bytes=0-') {
      const res = this.kept;
      this.kept = null;
      init.signal?.addEventListener('abort', () => res.body?.cancel().catch(() => {}));
      return res;
    }
    if (url !== this.final) return this.#checked(await this.#get(url, init));
    let res = await this.#get(this.moved || url, init);
    this.size ??= sizeOf(res);
    // Links run out. Look it up again, but the same link can lead to another file next time, and
    // pieces of two files don't make a video.
    if ([401, 403, 404, 410].includes(res.status) && this.final !== this.original && this.lookups < 3) {
      this.lookups++;
      const again = await this.#get(this.original, init);
      if (again.ok && sizeOf(again) === this.size) { this.moved = this.#whereOf(again); res = again; }
      else { again.body?.cancel().catch(() => {}); throw new Refused(again.ok ? res.status : again.status, waitOf(again)); }
    }
    return this.#checked(res);
  };
  #checked(res) {
    if (res.status === 429) throw new Refused(429, waitOf(res));
    return res;
  }

  #whereOf(res) { return this.relay ? res.headers.get('x-relay-final') : res.url; }

  async #get(url, { headers, signal } = {}) {
    this.requests++;
    const range = new Headers(headers).get('range');
    let res;
    try {
      res = this.relay
        ? await fetch('/api/relay', { signal, headers: { ...authHeader(), ...(range && { Range: range }), 'X-Relay-Url': url, ...(this.headers && { 'X-Relay-Headers': JSON.stringify(this.headers) }) } })
        : await fetch(url, { signal, headers: range ? { Range: range } : {}, referrerPolicy: 'no-referrer', credentials: 'omit' });
    } catch (e) { if (signal?.aborted) throw e; throw new Unreadable(e.message); }
    // What the site said, not what the relay made of it.
    const said = +res.headers.get('x-relay-status');
    return said && said !== res.status ? new Response(null, { status: said, headers: res.headers }) : res;
  }
}
