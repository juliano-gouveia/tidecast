// Turns an Xtream login or an M3U playlist into one common shape:
// { key, kind: live|movies|series, name, logo, group, ... }
const get = async (url) => {
  const r = await fetch('/fetch?url=' + encodeURIComponent(url));
  if (!r.ok) {
    const own = await r.json().catch(() => null);
    throw new Error(own?.error || (r.status === 401 || r.status === 403
      ? 'The provider refused this login.' : `The provider answered with error ${r.status}.`));
  }
  return r;
};
const list = (x) => (Array.isArray(x) ? x : x && typeof x === 'object' ? Object.values(x) : []);
const b64 = (s) => {
  try { return new TextDecoder().decode(Uint8Array.from(atob(s || ''), (c) => c.charCodeAt(0))); } catch { return s || ''; }
};
export const cleanServer = (s) => {
  s = s.trim();
  const u = new URL(/^https?:\/\//i.test(s) ? s : 'http://' + s);
  return u.origin + u.pathname.replace(/\/(player_api|get)\.php$/i, '').replace(/\/+$/, '');
};

/** Many providers hand out a playlist link that is really a login. A login gives more: series and a guide. */
export function loginFromLink(link) {
  try {
    const u = new URL(link), user = u.searchParams.get('username'), pass = u.searchParams.get('password');
    return /\/(get|player_api)\.php$/i.test(u.pathname) && user && pass ? { server: cleanServer(u.origin + u.pathname), user, pass } : null;
  } catch { return null; }
}

/** One stream address as a single channel, or a movie if it is a video file. */
function single(url, name) {
  const kind = /\.(mp4|mkv|avi|mov|m4v|webm)$/i.test(url.split(/[?#]/)[0]) ? 'movies' : 'live';
  return { items: [{ key: `${kind}:${url}`, kind, url, name, logo: '', group: 'Channels', tvgId: '' }], guide: '' };
}

/** HDHomeRun style network tuners publish their channels as JSON. */
function lineup(rows) {
  const items = list(rows).filter((c) => c.URL && !c.DRM).map((c) => ({ key: 'live:' + c.URL, kind: 'live', url: c.URL,
    name: `${c.GuideNumber || ''} ${c.GuideName || ''}`.trim() || 'Untitled', logo: '', group: c.HD ? 'HD' : 'Channels', tvgId: '' }));
  if (!items.length) throw new Error('This tuner has no channels. Run a channel scan on it first.');
  return { items, guide: '' };
}

/** What is known about one movie or series, for people. Any part can be missing. */
function about(info, item, timed) {
  const i = info && typeof info === 'object' ? info : {}, text = (...keys) => String(keys.map((k) => i[k]).find((x) => x && typeof x !== 'object') || '').trim();
  const year = text('releasedate', 'releaseDate', 'release_date', 'year').match(/^(19|20)\d\d/)?.[0], rating = Number(text('rating'));
  const [h, m] = text('duration').split(':').map(Number), minutes = Math.round(Number(i.duration_secs) / 60) || (h * 60 + m) || 0;
  return {
    plot: text('plot', 'description') || item.plot || '', cast: text('cast', 'actors'), backdrop: [].concat(i.backdrop_path || [])[0] || '',
    facts: [year && !item.name.includes(year) && year, rating > 0 && rating <= 10 && '★ ' + rating.toFixed(1), timed && minutes > 0 && (minutes < 60 ? minutes + ' min' : `${Math.floor(minutes / 60)} h${minutes % 60 ? ` ${minutes % 60} min` : ''}`), text('genre')].filter(Boolean),
  };
}

export class Xtream {
  constructor(p) { this.p = p; this.cache = {}; }
  async api(action, extra = {}) {
    const q = new URLSearchParams({ username: this.p.user, password: this.p.pass, ...(action && { action }), ...extra });
    const r = await get(`${this.p.server}/player_api.php?${q}`);
    try { return JSON.parse(await r.text()); } catch { throw new Error('That server did not answer like an Xtream provider. Check the address.'); }
  }
  async connect() {
    const { user_info: u } = await this.api();
    if (!u || Number(u.auth) !== 1) throw new Error('Wrong username or password.');
    if (u.status && u.status !== 'Active') throw new Error(`This account is ${String(u.status).toLowerCase()}.`);
    return { expires: Number(u.exp_date) * 1000 || 0, connections: u.max_connections };
  }
  load(kind) {
    return (this.cache[kind] ??= this.fetchKind(kind).catch((e) => { delete this.cache[kind]; throw e; }));
  }
  async fetchKind(kind) {
    const [cats, items] = { live: ['get_live_categories', 'get_live_streams'], movies: ['get_vod_categories', 'get_vod_streams'], series: ['get_series_categories', 'get_series'] }[kind];
    const [c, s] = await Promise.all([this.api(cats), this.api(items)]);
    const names = new Map(list(c).map((x) => [String(x.category_id), x.category_name]));
    return list(s).map((x) => {
      const id = x.stream_id ?? x.series_id;
      return { key: `${kind}:${id}`, id, kind, name: String(x.name || 'Untitled'), logo: x.stream_icon || x.cover || '',
        group: names.get(String(x.category_id)) || 'Other', ext: x.container_extension || 'mp4', plot: x.plot || '', rating: x.rating || '' };
    });
  }
  /** Loads everything again, keeping the old lists if the provider does not answer. */
  async refresh() {
    for (const kind of Object.keys(this.cache)) {
      const fresh = await this.fetchKind(kind);
      this.cache[kind] = Promise.resolve(fresh);
    }
  }
  path(type, id, ext) {
    return `${this.p.server}/${type}/${encodeURIComponent(this.p.user)}/${encodeURIComponent(this.p.pass)}/${id}.${ext}`;
  }
  sources(item) {
    if (item.kind === 'live') return [{ type: 'ts', url: this.path('live', item.id, 'ts') }, { type: 'hls', url: this.path('live', item.id, 'm3u8') }] /* ts has less delay */;
    return [{ type: 'file', url: this.path(item.kind === 'movies' ? 'movie' : 'series', item.id, item.ext) }];
  }
  async details(item) {
    if (item.kind === 'movies') {
      const { info } = await this.api('get_vod_info', { vod_id: item.id });
      return about(info, item, true);
    }
    const d = await this.api('get_series_info', { series_id: item.id });
    const episodes = list(d.episodes).flatMap((s) => list(s)).map((e) => ({
      key: `episode:${e.id}`, id: e.id, kind: 'episode', season: Number(e.season) || 1, number: Number(e.episode_num) || 0,
      name: e.title || `Episode ${e.episode_num}`, show: item.name, logo: e.info?.movie_image || '', plot: e.info?.plot || '', ext: e.container_extension || 'mp4' }));
    return { ...about(d.info, item), episodes };
  }
  async guide(item) {
    const d = await this.api('get_short_epg', { stream_id: item.id, limit: 12 });
    return list(d.epg_listings).map((e) => ({ start: e.start_timestamp * 1000, stop: e.stop_timestamp * 1000, title: b64(e.title), text: b64(e.description) }))
      .filter((e) => e.stop > Date.now()).sort((a, b) => a.start - b.start);
  }
}

export function parseM3U(text) {
  if (!/#EXTM3U|#EXTINF/.test(text.slice(0, 5000))) throw new Error('That is not an M3U playlist.');
  const items = [], shows = new Map();
  const head = text.match(/^\uFEFF?#EXTM3U[^\r\n]*/)?.[0] || '';
  let info = null;
  for (const raw of text.split(/\r?\n/)) {
    const line = raw.trim();
    if (line.startsWith('#EXTINF')) {
      const attrs = Object.fromEntries([...line.matchAll(/([\w-]+)="([^"]*)"/g)].map((m) => [m[1].toLowerCase(), m[2]]));
      const rest = line.replace(/([\w-]+)="[^"]*"/g, '');
      info = { name: rest.slice(rest.indexOf(',') + 1).trim() || attrs['tvg-name'] || 'Untitled', logo: attrs['tvg-logo'] || '', group: attrs['group-title'] || 'Other', tvgId: attrs['tvg-id'] || '' };
    } else if (line.startsWith('#EXTGRP:') && info) info.group = line.slice(8).trim() || info.group;
    else if (/^https?:\/\//i.test(line)) {
      const base = info || { name: line.split('/').pop(), logo: '', group: 'Other', tvgId: '' };
      info = null;
      const path = line.split(/[?#]/)[0];
      const file = /\.(mp4|mkv|avi|mov|m4v|webm)$/i.test(path);
      const ep = base.name.match(/^(.*?)[\s._-]*S(\d{1,2})\s*[._-]?\s*E(\d{1,4})/i);
      if (/\/series\//.test(path) || (file && ep)) {
        const show = ep?.[1] || base.name, key = `series:${base.group}|${show}`;
        if (!shows.has(key)) { const s = { ...base, key, kind: 'series', name: show, episodes: [] }; shows.set(key, s); items.push(s); }
        const s = shows.get(key);
        s.episodes.push({ key: 'episode:' + line, kind: 'episode', url: line, show, logo: base.logo, name: base.name, season: Number(ep?.[2]) || 1, number: Number(ep?.[3]) || s.episodes.length + 1 });
      } else {
        const kind = file || /\/movie\//.test(path) ? 'movies' : 'live';
        items.push({ ...base, key: `${kind}:${line}`, kind, url: line });
      }
    }
  }
  if (!items.length) throw new Error('This playlist has no channels in it.');
  return { items, guide: (head.match(/(?:url-tvg|x-tvg-url)="([^"]+)"/i)?.[1] || '').split(',')[0].trim() };
}

export class Playlist {
  constructor(p, text) { this.p = p; this.text = text; }
  async connect() {
    this.data = await this.read();
    this.text = null;
    return {};
  }
  async read() {
    const { type, url, name } = this.p;
    if (this.text != null) return parseM3U(this.text);
    if (type === 'stream') return single(url, name);
    const r = await get(url);
    if (type === 'tuner') {
      let rows;
      try { rows = await r.json(); } catch { throw new Error('No tuner answered at that address.'); }
      return lineup(rows);
    }
    // A link to one stream instead of a list is fine too. Do not wait for a live stream to end.
    if (/^video\/(mp2t|mp4)/i.test(r.headers.get('content-type') || '')) { r.body.cancel(); return single(url, name); }
    const text = await r.text();
    return /#EXT-X-(TARGETDURATION|STREAM-INF)/.test(text) ? single(url, name) : parseM3U(text);
  }
  async refresh() { if (this.p.type !== 'file') this.data = await this.read(); }
  async load(kind) { return this.data.items.filter((i) => i.kind === kind); }
  sources(item) {
    if (item.kind !== 'live') return [{ type: /\.m3u8(\?|$)/i.test(item.url) ? 'hls' : 'file', url: item.url }];
    const hls = { type: 'hls', url: item.url }, ts = { type: 'ts', url: item.url };
    return /\.m3u8?(\?|$)/i.test(item.url) ? [hls] : /\.ts(\?|$)/i.test(item.url) ? [ts] : [ts, hls];
  }
  async details(item) { return { plot: '', facts: [item.group], episodes: item.episodes }; }
  async guide(item) {
    const url = this.p.epg || this.data.guide;
    if (!url) return [];
    const r = await fetch('/guide?' + new URLSearchParams({ url, id: item.tvgId || '', name: item.name }));
    if (!r.ok) throw new Error((await r.json()).error);
    return r.json();
  }
}
