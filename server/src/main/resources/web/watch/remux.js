// Plays files a browser can't open itself (most MKVs) by repackaging them as it goes: video is
// copied untouched, audio is copied when the browser understands it and turned into AAC when not.
// Everything happens in this browser; the file is read in pieces from wherever it lives.
import * as mb from './lib/1.66.5/mediabunny.js';

const AHEAD = 40;   // seconds kept ready in front of the playhead
const BEHIND = 30;  // and behind it
const AUDIO_COPY = { aac: 'mp4a.40.2', opus: 'opus', flac: 'flac', mp3: 'mp3' };
// Safari before 26 can't make AAC, but plays Dolby sound as it is.
if (!('AudioEncoder' in self)) Object.assign(AUDIO_COPY, { ac3: 'ac-3', eac3: 'ec-3' });

export class Unplayable extends Error {}

const Source = () => self.ManagedMediaSource || self.MediaSource;
export const canRemux = () => !!Source();

let ac3Ready;
/** Dolby audio needs a decoder no browser is sure to have; only loaded for files that use it. */
const loadAc3 = () => (ac3Ready ??= import('./lib/1.66.5/ac3.js').then((m) => m.registerAc3Decoder()));

export class RemuxPlayer {
  /** @param {HTMLVideoElement} video */
  constructor(video, url, { fetchFn, onError } = {}) {
    this.video = video;
    this.onError = onError || (() => {});
    this.input = new mb.Input({
      formats: mb.ALL_FORMATS,
      source: new mb.UrlSource(url, {
        fetchFn,
        maxCacheSize: 48 * 1024 * 1024,
        // A dropped connection is tried again; a site that says no isn't.
        getRetryDelay: (tries, e) => (tries < 4 && !e?.status ? 2 ** tries * 0.5 : null),
      }),
    });
    this.run = 0; // raised by every seek or track change, so older loops stop
    this.place = 0; this.rescues = []; // the last good position, and when it last had to be reopened
    this.onTime = () => { if (!video.error && video.readyState) this.place = video.currentTime; };
    this.onSeeking = () => {
      this.onTime();
      const t = video.currentTime;
      if (Math.abs(t - this.feedingFrom) > 0.05 && !this.isBuffered(t)) this.restart();
    };
  }

  async open({ start = 0, pickAudio } = {}) {
    const v = await this.input.getPrimaryVideoTrack();
    if (!v) throw new Unplayable('There is no video in this file.');
    this.videoTrack = v;
    this.audioTracks = await this.input.getAudioTracks();
    this.duration = await this.input.computeDuration();
    this.audio = pickAudio?.(this.audioTracks) ?? this.audioTracks[0] ?? null;

    const config = await v.getDecoderConfig();
    const codec = config?.codec;
    const usable = codec && Source().isTypeSupported(`video/mp4; codecs="${codec}"`);
    if (!usable) throw new Unplayable(`This browser can't show ${name(v.codec)} video.`);
    this.videoConfig = config;

    this.video.addEventListener('seeking', this.onSeeking);
    this.video.addEventListener('timeupdate', this.onTime);
    this.place = start;
    await this.openMedia(start);
    this.restart(start);
  }

  async openMedia(at) {
    this.buffer = null;
    if (this.objectUrl) URL.revokeObjectURL(this.objectUrl);
    this.media = new (Source())();
    // Safari hands the managed kind to the page only with AirPlay off (it can't be sent elsewhere).
    if (self.ManagedMediaSource) this.video.disableRemotePlayback = true;
    this.objectUrl = URL.createObjectURL(this.media);
    const opened = new Promise((r) => this.media.addEventListener('sourceopen', r, { once: true }));
    this.video.src = this.objectUrl;
    await opened;
    this.media.duration = this.duration;
    this.feedingFrom = at;
    if (at > 0) this.video.currentTime = at;
  }

  async setAudio(track) { this.audio = track; await this.restart(); }

  isBuffered(t) {
    const b = this.video.buffered;
    for (let i = 0; i < b.length; i++) if (t >= b.start(i) - 0.1 && t < b.end(i) - 0.3) return true;
    return false;
  }

  /** Starts feeding from the playhead, dropping what was there. */
  async restart(at = this.video.currentTime) {
    const run = ++this.run;
    this.feedingFrom = at;
    const live = () => run === this.run && !this.closed;
    try {
      await this.stopped?.catch(() => {}); // what went wrong before this doesn't matter any more
      if (!live()) return;
      this.stopped = this.feed(at, live);
      await this.stopped;
    } catch (e) {
      if (!live()) return;
      if (this.media.readyState === 'closed' && this.mayRescue()) {
        // The browser gave up on the video, not the site: open it again where it was.
        const at = this.place, playing = !this.video.paused;
        this.stopped = this.openMedia(at);
        await this.stopped;
        if (playing) this.video.play().catch(() => {});
        if (live()) return this.restart(at);
        return;
      }
      this.onError(e);
    }
  }
  /** Up to three times a minute; more often than that, it really doesn't work. */
  mayRescue() {
    this.rescues = this.rescues.filter((t) => t > Date.now() - 60_000);
    return this.rescues.push(Date.now()) <= 3;
  }

  async feed(at, current) {
    let failed = false; // when one side fails, the other stops too
    const live = () => current() && !failed;
    const videoSink = new mb.EncodedPacketSink(this.videoTrack);
    const first = (await videoSink.getKeyPacket(at)) ?? (await videoSink.getFirstKeyPacket());
    if (!first || !live()) return;
    const base = first.timestamp;

    const videoOut = new mb.EncodedVideoPacketSource(this.videoTrack.codec);
    const queue = [];
    let wake, done = false;
    const output = new mb.Output({
      format: new mb.Mp4OutputFormat({ fastStart: 'fragmented', minimumFragmentDuration: 1 }),
      target: new mb.AppendOnlyStreamTarget(new WritableStream({ write: (chunk) => { queue.push(chunk.slice()); wake?.(); } })),
    });
    output.addVideoTrack(videoOut);
    const audio = this.audio && (await this.audioFeed(base));
    if (audio) output.addAudioTrack(audio.out);
    await output.start();

    const type = `video/mp4; codecs="${[this.videoConfig.codec, audio?.codec].filter(Boolean).join(', ')}"`;
    if (!live()) { await output.cancel(); return; }
    await this.prepareBuffer(type, base, at);

    // Hands finished pieces to the player by itself: the two sides below wait on each other's progress.
    const deliver = async () => {
      while (live()) {
        if (queue.length) await this.append(queue.shift());
        else if (done) return;
        else await Promise.race([new Promise((r) => { wake = r; }), sleep(250)]);
      }
    };
    const room = async () => {
      while (live()) {
        const now = this.video.currentTime;
        if (this.end - now < AHEAD) return;
        if (now - BEHIND > this.start) await this.remove(this.start, now - BEHIND);
        await sleep(400);
      }
    };
    const pushVideo = async () => {
      const meta = { decoderConfig: this.videoConfig };
      for (let p = first; p && live(); p = await videoSink.getNextPacket(p)) {
        this.fed = Math.max(this.fed ?? 0, p.timestamp);
        await videoOut.add(p.clone({ timestamp: p.timestamp - base }), meta);
        await room();
      }
      videoOut.close();
    };
    const pushAudio = async () => {
      if (!audio) return;
      await audio.pump(live, async () => { while (live() && audio.at > this.end + AHEAD) await sleep(200); });
      audio.out.close();
    };
    const produce = async () => {
      await Promise.all([pushVideo(), pushAudio()]);
      if (live()) await output.finalize(); else await output.cancel().catch(() => {});
      done = true;
      wake?.();
    };
    const guarded = (side) => side.catch((e) => { failed = true; wake?.(); throw e; });
    const ended = await Promise.allSettled([guarded(produce()), guarded(deliver())]);
    const bad = ended.find((x) => x.status === 'rejected');
    if (bad) throw bad.reason;
    if (live() && this.media.readyState === 'open') this.media.endOfStream();
  }

  /** The audio as this browser can play it. Times are relative to [base]. */
  async audioFeed(base) {
    const track = this.audio;
    const config = await track.getDecoderConfig();
    const copyAs = track.codec && AUDIO_COPY[track.codec] && (config?.codec || AUDIO_COPY[track.codec]);
    if (copyAs && Source().isTypeSupported(`audio/mp4; codecs="${copyAs}"`)) {
      const out = new mb.EncodedAudioPacketSource(track.codec);
      const sink = new mb.EncodedPacketSink(track);
      const feed = {
        out, codec: copyAs, at: base,
        async pump(live, wait) {
          const even = evenly();
          let p = (await sink.getPacket(base)) ?? (await sink.getFirstPacket());
          for (; p && live(); p = await sink.getNextPacket(p)) {
            if (p.timestamp < base) continue;
            feed.at = p.timestamp;
            const length = track.codec === 'aac' ? Math.max(1, Math.round((p.duration * config.sampleRate) / 1024)) * 1024 / config.sampleRate : p.duration;
            await out.add(p.clone({ timestamp: even(p.timestamp - base, length), duration: length }), { decoderConfig: config });
            await wait();
          }
        },
      };
      return feed;
    }
    if (track.codec === 'ac3' || track.codec === 'eac3') await loadAc3();
    if (!(await track.canDecode())) throw new Unplayable(`This browser can't play ${name(track.codec)} audio.`);
    const to = await mb.getFirstEncodableAudioCodec(['aac', 'opus'], { numberOfChannels: 2, sampleRate: 48000 });
    if (!to) throw new Unplayable("This browser can't convert this file's audio.");
    // The encoder's own times can't be trusted (Safari's repeat and overlap), so its output is
    // collected through a throwaway file and laid end to end in the real one.
    const out = new mb.EncodedAudioPacketSource(to);
    const length = (to === 'aac' ? 1024 : 960) / 48000;
    let sending = Promise.resolve(), config2, count = 0;
    const encoder = new mb.AudioSampleSource({
      codec: to,
      bitrate: 192_000,
      transform: { numberOfChannels: 2, sampleRate: 48000 },
      onEncodedPacket: (p, meta) => {
        config2 ??= meta?.decoderConfig;
        if (count++ === 0 && to === 'aac') return; // the encoder's run-up, not sound
        const packet = p.clone({ timestamp: (count - (to === 'aac' ? 2 : 1)) * length, duration: length });
        sending = sending.then(() => out.add(packet, { decoderConfig: config2 }));
        sending.catch(() => {});
      },
    });
    const scratch = new mb.Output({ format: new mb.Mp4OutputFormat({ fastStart: 'fragmented' }), target: new mb.NullTarget() });
    scratch.addAudioTrack(encoder);
    await scratch.start();
    const sink = new mb.AudioSampleSink(track);
    const feed = {
      out, codec: AUDIO_COPY[to], at: base,
      async pump(live, wait) {
        let next = 0; // where the sound given to the encoder has got to
        for await (const s of sink.samples(base)) {
          if (!live()) { s.close(); break; }
          feed.at = s.timestamp;
          // A real gap becomes silence, so what follows stays in step with the picture.
          const gap = s.timestamp - base - next;
          if (gap > 0.05) {
            const quiet = silence(Math.min(gap, 30), s, next);
            await encoder.add(quiet);
            next += quiet.duration;
            quiet.close();
          }
          s.setTimestamp(next);
          next += s.numberOfFrames / s.sampleRate;
          await encoder.add(s);
          s.close();
          await sending;
          await wait();
        }
        if (live()) { await scratch.finalize(); await sending; } else await scratch.cancel().catch(() => {});
      },
    };
    return feed;
  }

  async prepareBuffer(type, base, at) {
    if (this.buffer && this.type !== type) {
      // Another audio format: start over, since not every browser can switch one midway.
      const playing = !this.video.paused;
      await this.openMedia(at);
      if (playing) this.video.play().catch(() => {});
    }
    if (!this.buffer) {
      this.buffer = this.media.addSourceBuffer(type);
      this.type = type;
    } else {
      await this.alone(() => { if (this.media.readyState === 'open') this.buffer.abort(); });
      await this.remove(0, this.media.duration || 1e9);
    }
    this.buffer.timestampOffset = base;
  }

  get start() { const b = this.video.buffered; return b.length ? b.start(0) : 0; }
  /** The end of what's ready from the playhead on. */
  get end() {
    const b = this.video.buffered, t = this.video.currentTime;
    for (let i = 0; i < b.length; i++) if (t >= b.start(i) - 0.5 && t <= b.end(i)) return b.end(i);
    return t;
  }

  /** The buffer takes one change at a time; adding the next piece and dropping old ones would collide. */
  alone(change) {
    const turn = (this.changes ?? Promise.resolve()).then(change);
    this.changes = turn.catch(() => {});
    return turn;
  }

  async append(chunk) {
    for (let i = 0; ; i++) {
      try {
        await this.alone(async () => {
          this.buffer.appendBuffer(chunk);
          await once(this.buffer, 'updateend');
        });
        return;
      } catch (e) {
        // Full: make room behind the playhead, or wait for it to move on.
        if (e.name !== 'QuotaExceededError' || i > 120) throw e;
        await this.remove(0, Math.max(0, this.video.currentTime - 5));
        await sleep(500);
      }
    }
  }

  async remove(from, to) {
    await this.alone(async () => {
      if (to <= from || !this.buffer.buffered.length) return;
      this.buffer.remove(from, to);
      await once(this.buffer, 'updateend');
    });
  }

  close() {
    this.closed = true;
    this.run++;
    this.video.removeEventListener('seeking', this.onSeeking);
    this.video.removeEventListener('timeupdate', this.onTime);
    this.input.dispose?.();
    if (this.objectUrl) URL.revokeObjectURL(this.objectUrl);
  }
}

/**
 * MKV rounds times to a millisecond. Left alone, those errors add up to gaps that Safari stops at,
 * so sound is laid end to end, following the file's own times only when they really jump.
 */
function evenly() {
  let next = null;
  return (t, length) => {
    if (next === null || Math.abs(t - next) > 0.05) next = Math.max(0, t);
    const at = next;
    next += length;
    return at;
  };
}

const silence = (seconds, like, timestamp) => new mb.AudioSample({
  data: new Float32Array(Math.max(1, Math.round(seconds * like.sampleRate)) * like.numberOfChannels),
  format: 'f32', numberOfChannels: like.numberOfChannels, sampleRate: like.sampleRate, timestamp,
});

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const once = (target, event) => new Promise((r) => target.addEventListener(event, r, { once: true }));
const name = (codec) => ({ hevc: 'HEVC (H.265)', avc: 'H.264', av1: 'AV1', eac3: 'Dolby Digital Plus', ac3: 'Dolby Digital', dts: 'DTS' })[codec] || codec || 'this kind of';
