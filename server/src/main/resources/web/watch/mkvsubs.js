// Reads text subtitles out of an MKV while it is being downloaded for playback. The video library
// doesn't, so this watches the same bytes go by: nothing is downloaded twice.
const CLUSTER = 0x1f43b675;
const MAX_HEAD = 24 << 20;
const DESCEND = new Set([0x18538067 /* Segment */, CLUSTER, 0xa0 /* BlockGroup */]);
const TEXT = { 'S_TEXT/UTF8': 'srt', 'S_TEXT/ASS': 'ass', 'S_TEXT/SSA': 'ass', 'S_ASS': 'ass', 'S_SSA': 'ass', 'S_TEXT/WEBVTT': 'srt' };

export class MkvSubtitles {
  tracks = []; onTracks = () => {}; onCue = () => {};
  #pieces = []; #useless = false; #byNumber = new Map(); #scale = 1e6; #seen = new Set();

  /** A fetch that shows every response to the reader on its way through. */
  through = (get) => async (input, init) => {
    const res = await get(input, init);
    if (!res.ok || !res.body) return res;
    if (!/matroska|webm|octet-stream|^$/i.test(res.headers.get('content-type') || '')) return res;
    const start = +(/bytes (\d+)-/.exec(res.headers.get('content-range') || '')?.[1] ?? 0);
    const feed = this.piece(start);
    const body = res.body.pipeThrough(new TransformStream({
      transform: (chunk, c) => { try { feed(chunk); } catch { /* not worth stopping the video for */ } c.enqueue(chunk); },
      flush: () => { try { feed(null); } catch { /* same */ } },
    }));
    return new Response(body, { status: res.status, statusText: res.statusText, headers: res.headers });
  };

  /**
   * One download, from [start]; call the result with each chunk, then null. The file arrives in several
   * of these, and one that starts mid-cluster can't be read until the next cluster. Those first bytes
   * are kept as its head, and handed to the piece that ends where this one starts.
   */
  piece(start) {
    const p = { start, pos: start, head: start ? [] : null, headEnd: null };
    p.read = this.#reader(start, (at) => { if (p.head) p.headEnd ??= at; }, () => p.pos);
    this.#pieces.push(p);
    return (chunk) => {
      if (this.#useless || p.joined) return;
      if (chunk === null) { if (p.head && p.headEnd == null) { p.headEnd = p.pos; p.unread = true; } this.#join(); return; }
      if (p.head && p.headEnd == null) p.head.push(chunk.slice());
      p.pos += chunk.length;
      p.read(chunk);
      if (p.head && p.headEnd == null && p.pos - p.start > MAX_HEAD) { p.head = null; }
      this.#join();
    };
  }

  #join() {
    for (let again = true; again;) {
      again = false;
      for (const a of this.#pieces) {
        if (a.joined || a.unread || (a.start && a.headEnd == null)) continue;
        const b = this.#pieces.find((x) => x !== a && x.head && x.headEnd != null && x.start <= a.pos && a.pos <= x.headEnd);
        if (!b) continue;
        let from = b.start;
        for (const chunk of b.head) {
          const rest = chunk.subarray(Math.max(0, a.pos - from), Math.max(0, b.headEnd - from));
          from += chunk.length;
          if (rest.length) { a.pos += rest.length; a.read(rest); }
        }
        b.head = null;
        // Past its head, the second piece reads for itself. If it never could, the first carries on.
        if (!b.unread) a.joined = true;
        again = true;
      }
    }
    if (this.#pieces.length > 40) this.#pieces.splice(0, this.#pieces.length - 40);
  }

  #reader(start, onSync, end) {
    let buf = new Uint8Array(0), skip = 0, synced = start === 0, first = start === 0, time = 0, group = null;
    return (chunk) => {
      if (first && chunk.length >= 4) { first = false; if (chunk[0] !== 0x1a || chunk[1] !== 0x45) { this.#useless = true; return; } }
      if (skip >= chunk.length) { skip -= chunk.length; return; }
      if (skip) { chunk = chunk.subarray(skip); skip = 0; }
      if (buf.length) { const joined = new Uint8Array(buf.length + chunk.length); joined.set(buf); joined.set(chunk, buf.length); buf = joined; } else buf = chunk;
      let at = 0;
      for (;;) {
        if (!synced) {
          // Somewhere in the middle of the file: carry on from the next cluster.
          const i = findCluster(buf, at);
          if (i < 0) { at = Math.max(at, buf.length - 12); break; }
          at = i; synced = true;
          onSync(end() - (buf.length - i));
        }
        const h = header(buf, at);
        if (!h) break;
        if (h === 'bad') { synced = false; at++; continue; }
        const { id, size, body } = h;
        if (group && at >= group.end) group = null;
        if (id === CLUSTER) time = 0;
        if (DESCEND.has(id) && !(id === 0xa0 && size > 1 << 18)) { at = body; if (id === 0xa0) group = { end: body + size }; continue; }
        const wanted = id === 0xe7 || id === 0x1654ae6b || id === 0x1549a966 || ((id === 0xa1 || id === 0xa3) && size < 1 << 18) || (id === 0x9b && group);
        if (!wanted) {
          if (body + size > buf.length) { skip = body + size - buf.length; at = buf.length; group = null; break; }
          at = body + size; continue;
        }
        if (body + size > buf.length) break;
        const data = buf.subarray(body, body + size);
        if (id === 0xe7) time = uint(data);
        else if (id === 0x1549a966) for (const c of children(data)) { if (c.id === 0x2ad7b1) this.#scale = uint(c.data); }
        else if (id === 0x1654ae6b) this.#readTracks(data);
        else if (id === 0x9b) { if (group.block) this.#block(group.block, uint(data)); group.block = null; }
        else {
          const n = vint(data, 0), track = this.#byNumber.get(n.value);
          if (track) {
            const block = { track, at: time + ((data[n.length] << 8 | data[n.length + 1]) << 16 >> 16), data: data.slice(n.length + 3) };
            if (id === 0xa1 && group) group.block = block; else this.#block(block, 0);
          }
        }
        at = body + size;
      }
      buf = buf.slice(at);
      if (group) group.end -= at;
      if (buf.length > 8 << 20) { buf = new Uint8Array(0); synced = false; group = null; }
    };
  }

  #readTracks(data) {
    if (this.tracks.length || this.#byNumber.size) return;
    for (const entry of children(data)) {
      if (entry.id !== 0xae) continue;
      const t = { language: 'eng', name: '', forced: false, isDefault: true, cues: [] };
      let type = 0, codec = '';
      for (const f of children(entry.data)) {
        if (f.id === 0xd7) t.number = uint(f.data);
        else if (f.id === 0x83) type = uint(f.data);
        else if (f.id === 0x86) codec = string(f.data);
        else if (f.id === 0x22b59c || f.id === 0x22b59d) t.language = string(f.data);
        else if (f.id === 0x536e) t.name = string(f.data);
        else if (f.id === 0x55aa) t.forced = uint(f.data) === 1;
        else if (f.id === 0x88) t.isDefault = uint(f.data) === 1;
        else if (f.id === 0x6d80) t.packed = packing(f.data);
      }
      t.format = TEXT[codec];
      if (type === 17 && t.format) { this.tracks.push(t); this.#byNumber.set(t.number, t); }
    }
    if (!this.tracks.length) this.#useless = true;
    this.onTracks(this.tracks);
  }

  async #block({ track, at, data }, length) {
    const start = at * this.#scale / 1e9, key = `${track.number}:${at}:${data.length}:${data[0]}:${data[data.length >> 1]}`;
    if (this.#seen.has(key)) return;
    this.#seen.add(key);
    if (track.packed?.algo === 0) data = new Uint8Array(await new Response(new Blob([data]).stream().pipeThrough(new DecompressionStream('deflate'))).arrayBuffer());
    else if (track.packed?.algo === 3) data = new Uint8Array([...track.packed.prefix, ...data]);
    const raw = new TextDecoder().decode(data);
    const cue = track.format === 'ass' ? assCue(raw.split(',').slice(8).join(',')) : { text: plain(raw) };
    if (!cue?.text) return;
    addCue(track.cues, { start, end: start + (length ? length * this.#scale / 1e9 : 4), ...cue });
    this.onCue(track);
  }
}

/** Kept in order of start time. */
export function addCue(cues, cue) {
  let i = cues.length;
  while (i && cues[i - 1].start > cue.start) i--;
  cues.splice(i, 0, cue);
}

const plain = (s) => s.replace(/\{\\[^}]*\}/g, '').replace(/<[^>]+>/g, '').replace(/&nbsp;/g, ' ').replace(/&lt;/g, '<').replace(/&gt;/g, '>').replace(/&amp;/g, '&').replace(/\r/g, '').trim();

/** An ASS line as plain text. Drawings are dropped; lines meant for the top stay at the top. */
export function assCue(line) {
  if (/\\p[1-9]/.test(line)) return null;
  const top = /\\an[789]/.test(line) || /\\a(5|6|7)\b/.test(line);
  const italic = /\\i1/.test(line);
  return { text: line.replace(/\{[^}]*\}/g, '').replace(/\\N/g, '\n').replace(/\\n/g, ' ').replace(/\\h/g, ' ').trim(), top, italic };
}

/** A subtitle file (SRT, VTT or ASS) as cues. */
export function parseFile(raw) {
  const cues = [];
  const secs = (t) => t.replace(',', '.').split(':').reduce((a, b) => a * 60 + +b, 0);
  if (/^\[Script Info\]/im.test(raw)) {
    for (const m of raw.matchAll(/^Dialogue:\s*(.*)$/gm)) {
      const f = m[1].split(','), cue = assCue(f.slice(9).join(','));
      if (cue?.text) addCue(cues, { start: secs(f[1]), end: secs(f[2]), ...cue });
    }
    return cues;
  }
  for (const m of raw.replace(/\r/g, '').matchAll(/((?:\d+:)?\d+:\d+[.,]\d+)\s*-->\s*((?:\d+:)?\d+:\d+[.,]\d+)([^\n]*)\n([\s\S]*?)(?=\n\s*\n|$(?![\s\S]))/g)) {
    const text = plain(m[4]);
    if (text) addCue(cues, { start: secs(m[1]), end: secs(m[2]), text, top: /line:\s*\d\b/.test(m[3]) });
  }
  return cues;
}

function vint(b, at, keepMarker = false) {
  const first = b[at];
  if (!first) return null;
  const length = Math.clz32(first) - 23;
  if (at + length > b.length) return null;
  let value = keepMarker ? first : first & (0xff >> length), ones = (first & (0xff >> length)) === (0xff >> length);
  for (let i = 1; i < length; i++) { value = value * 256 + b[at + i]; ones &&= b[at + i] === 0xff; }
  return { value, length, unknown: ones };
}
function header(b, at) {
  if (at >= b.length) return null;
  if (b[at] < 0x10) return 'bad';
  const id = vint(b, at, true);
  if (!id) return null;
  if (at + id.length >= b.length) return null;
  if (!b[at + id.length]) return 'bad';
  const size = vint(b, at + id.length);
  if (!size) return null;
  return { id: id.value, size: size.unknown ? Infinity : size.value, body: at + id.length + size.length };
}
function findCluster(b, from) {
  for (let i = from; i + 12 <= b.length; i++) {
    if (b[i] !== 0x1f || b[i + 1] !== 0x43 || b[i + 2] !== 0xb6 || b[i + 3] !== 0x75) continue;
    const h = header(b, i);
    if (h && h !== 'bad') return i;
  }
  return -1;
}
function* children(b) {
  for (let at = 0; at < b.length;) {
    const h = header(b, at);
    if (!h || h === 'bad') return;
    yield { id: h.id, data: b.subarray(h.body, h.body + h.size) };
    at = h.body + h.size;
  }
}
const uint = (b) => b.reduce((a, x) => a * 256 + x, 0);
const string = (b) => new TextDecoder().decode(b).replace(/\0+$/, '');
function packing(data) {
  for (const enc of children(data)) if (enc.id === 0x6240) for (const c of children(enc.data)) if (c.id === 0x5034) {
    const p = { algo: 0, prefix: new Uint8Array() };
    for (const f of children(c.data)) { if (f.id === 0x4254) p.algo = uint(f.data); if (f.id === 0x4255) p.prefix = f.data.slice(); }
    return p;
  }
}
