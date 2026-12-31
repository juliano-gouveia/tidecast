const worked = new Map(); // which format each live channel last played with
const reserves = new Map(); // spare seconds each live channel turned out to need

// Tries each way of playing a stream in turn and reports what happened.
export class Player {
  constructor(video, onState) { this.video = video; this.onState = onState; this.run = 0; this.offset = 0; }

  get position() { return this.offset + (this.video.currentTime || 0); }

  stop() {
    this.run++;
    clearTimeout(this.timer);
    clearInterval(this.pacer);
    this.video.onwaiting = this.video.onseeking = this.video.onpause = null;
    this.video.playbackRate = 1;
    this.engine?.destroy();
    this.engine = null;
    this.video.onerror = this.video.onplaying = this.video.onloadedmetadata = null;
    this.video.pause();
    this.video.removeAttribute('src');
    this.video.load(); // closes the connection to the provider
  }

  async play(sources, { start = 0, convert = false, live = false } = {}) {
    this.stop();
    const run = this.run;
    this.last = { sources, live };
    const id = sources[0]?.url, best = live && worked.get(id);
    const tries = convert ? [] : [...sources].sort((a, b) => (b.type === best) - (a.type === best));
    if (this.canConvert) tries.push(...sources.map((s) => ({ ...s, type: 'convert' })));
    let reason = '';
    for (const s of tries) {
      this.onState('loading', s.type === 'convert' ? 'Converting this stream…' : 'Connecting…');
      try {
        await this.attempt(s, start, live, run);
        if (run !== this.run) return;
        if (live && s.type !== 'convert') worked.set(id, s.type);
        this.onState('playing');
        if (live) this.keepLive(s.type);
        return;
      } catch (e) {
        if (run !== this.run) return;
        if (s.type !== 'convert' || !reason) reason = e.message;
        this.stop();
        this.run = run;
      }
    }
    this.onState('error', reason || 'This stream could not be played.');
  }

  // Seconds between the picture and the newest video received.
  get delay() {
    const b = this.video.buffered;
    if (this.type === 'hls' && this.engine?.latency) return this.engine.latency;
    return b.length ? Math.max(0, b.end(b.length - 1) - this.video.currentTime) : 0;
  }

  goLive() {
    const v = this.video, b = v.buffered;
    this.following = true;
    const to = this.type === 'hls' ? this.engine?.liveSyncPosition : b.length ? b.end(b.length - 1) - this.goal() : null;
    if (to > v.currentTime) { this.jumping = true; v.currentTime = to; }
    v.play().catch(() => {});
    this.report();
  }

  report() { this.onLive?.({ following: this.following, delay: this.delay }); }

  // Providers often send video in lumps with gaps between them, so what matters
  // is the lowest the buffer gets, not its size right now. Keep that low point
  // near `reserve`: play slightly fast above it, slightly slow below it, and
  // jump only when far behind. Each stutter raises the reserve for that channel.
  keepLive(type) {
    const v = this.video, id = this.last.sources[0].url;
    this.type = type; this.following = true;
    this.reserve = reserves.get(id) || 1.5;
    let recent = [], settled = false;
    const run = this.run;
    setTimeout(() => { settled = run === this.run; }, 3000);
    v.onwaiting = () => {
      if (!settled || !this.following || v.seeking || v.paused) return;
      this.reserve = Math.min(this.reserve + 1, 5);
      reserves.set(id, this.reserve);
      recent = [];
    };
    v.onpause = () => { this.following = false; this.report(); };
    v.onseeking = () => {
      recent = [];
      if (this.jumping) { this.jumping = false; return; }
      this.following = this.delay < this.goal() + 3;
      this.report();
    };
    const tick = () => {
      this.report();
      if (v.paused || !this.following) { recent = []; v.playbackRate = 1; return; }
      recent = [...recent, this.delay].slice(-7);
      const hls = type === 'hls', low = Math.min(...recent), want = hls ? this.goal() : this.reserve;
      if (recent.length >= 3 && low > want + 4) { this.goLive(); return; }
      if (recent.length < 7) return;
      v.playbackRate = low > want + 1 ? 1.05 : !hls && low < want * 0.6 ? 0.95 : 1;
    };
    this.pacer = setInterval(tick, 500);
    tick();
  }

  // Where "live" is. HLS arrives in whole segments, so its library knows best.
  goal() { return this.type === 'hls' ? this.engine?.targetLatency || 6 : this.reserve + 2; }

  attempt({ type, url }, start, live, run) {
    const v = this.video, q = encodeURIComponent(url);
    const relay = `${location.origin}/stream?url=${q}`;
    return new Promise((ok, fail) => {
      let started = false;
      const bad = (msg) => {
        if (run !== this.run) return;
        if (!started) return fail(new Error(msg));
        this.stop();
        this.onState('error', 'The stream stopped. Press Try again to reconnect.');
      };
      this.timer = setTimeout(() => { if (!started) bad('The stream did not start in time.'); }, type === 'convert' || !live ? 30000 : 12000);
      v.onplaying = () => { started = true; clearTimeout(this.timer); ok(); };
      v.onerror = () => bad('The browser cannot play this format.');
      this.offset = 0;
      const seek = () => { v.onloadedmetadata = () => { if (start && !live) v.currentTime = start; }; };

      if (type === 'hls') {
        if (!window.Hls?.isSupported()) return bad('HLS is not supported here.');
        const h = this.engine = new Hls({ startPosition: live ? -1 : start || -1, manifestLoadingMaxRetry: 1, ...(live && { liveSyncDurationCount: 2, lowLatencyMode: true }) });
        let recovered = false;
        h.on(Hls.Events.ERROR, (_, d) => {
          if (!d.fatal) return;
          if (d.type === Hls.ErrorTypes.MEDIA_ERROR && !recovered) { recovered = true; return h.recoverMediaError(); }
          bad(d.response?.code >= 400 ? `The provider answered with error ${d.response.code}.` : 'The channel is not responding.');
        });
        h.loadSource(relay);
        h.attachMedia(v);
      } else if (type === 'ts') {
        if (!window.mpegts?.isSupported()) return bad('MPEG-TS is not supported here.');
        const m = this.engine = mpegts.createPlayer({ type: 'mpegts', isLive: live, url: relay }, { enableStashBuffer: !live, lazyLoad: !live, autoCleanupSourceBuffer: true });
        m.on(mpegts.Events.ERROR, (_, detail, info) => bad(info?.code >= 400 ? `The provider answered with error ${info.code}.` : 'The channel is not responding.'));
        m.attachMediaElement(v);
        m.load();
      } else if (type === 'convert') {
        this.offset = live ? 0 : start;
        v.src = `/convert?url=${q}&start=${this.offset}${live ? '&live=1' : ''}`;
      } else {
        seek();
        v.src = relay;
      }
      v.play().catch((e) => { if (e.name === 'NotAllowedError' && run === this.run) { started = true; clearTimeout(this.timer); ok(); } });
    });
  }
}
