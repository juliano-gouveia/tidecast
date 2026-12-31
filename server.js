// Tidecast local server: serves the interface and relays provider requests,
// because browsers block most IPTV servers (no CORS headers).
import http from 'node:http';
import { readFile } from 'node:fs/promises';
import { spawn, spawnSync } from 'node:child_process';
import { Readable } from 'node:stream';
import { pipeline } from 'node:stream/promises';
import { gunzipSync } from 'node:zlib';
import { fileURLToPath } from 'node:url';

const PORT = Number(process.env.PORT) || 4780;
const ORIGIN = `http://localhost:${PORT}`;
const UA = 'Tidecast/1.0';
const HAS_FFMPEG = spawnSync('ffmpeg', ['-version']).status === 0;

// Only these files are ever served.
const FILES = {
  '/': ['public/index.html', 'text/html'],
  '/app.js': ['public/app.js', 'text/javascript'],
  '/provider.js': ['public/provider.js', 'text/javascript'],
  '/profiles.js': ['public/profiles.js', 'text/javascript'],
  '/player.js': ['public/player.js', 'text/javascript'],
  '/style.css': ['public/style.css', 'text/css'],
  '/icon.svg': ['public/icon.svg', 'image/svg+xml'],
  '/vendor/hls.js': ['node_modules/hls.js/dist/hls.min.js', 'text/javascript'],
  '/vendor/mpegts.js': ['node_modules/mpegts.js/dist/mpegts.js', 'text/javascript'],
};
const CSP = "default-src 'self'; img-src * data:; media-src 'self' blob:; worker-src 'self' blob:; object-src 'none'; base-uri 'none'; frame-ancestors 'none'";

class HttpError extends Error {
  constructor(status, message) { super(message); this.status = status; }
}

function targetUrl(params) {
  let u;
  try { u = new URL(params.get('url')); } catch { throw new HttpError(400, 'That address is not valid.'); }
  if (!/^https?:$/.test(u.protocol)) throw new HttpError(400, 'Only http and https addresses work.');
  return u.href;
}

// Aborts the upstream request when the browser goes away. Many providers allow
// one connection at a time, so a leaked one would block the next channel.
function abortOnClose(res) {
  const ac = new AbortController();
  res.on('close', () => ac.abort());
  return ac;
}

function rewritePlaylist(text, base) {
  const wrap = (u) => '/stream?url=' + encodeURIComponent(new URL(u, base).href);
  return text.split(/\r?\n/).map((line) => {
    if (!line.trim()) return line;
    if (line.startsWith('#')) {
      return line.replace(/URI="([^"]+)"/g, (m, u) => (/^data:/i.test(u) ? m : `URI="${wrap(u)}"`));
    }
    return wrap(line.trim());
  }).join('\n');
}

async function relay(req, res, params, isStream) {
  const url = targetUrl(params);
  const ac = abortOnClose(res);
  const timer = setTimeout(() => ac.abort(), isStream ? 20000 : 90000);
  const headers = { 'user-agent': UA };
  if (isStream) headers['accept-encoding'] = 'identity';
  if (req.headers.range) headers.range = req.headers.range;
  let up;
  try { up = await fetch(url, { headers, signal: ac.signal }); }
  finally { clearTimeout(timer); }

  const type = up.headers.get('content-type') || 'application/octet-stream';
  const isPlaylist = /mpegurl/i.test(type) || /\.m3u8$/i.test(new URL(up.url || url).pathname);
  if (isStream && up.ok && isPlaylist) {
    const body = rewritePlaylist(await up.text(), up.url || url);
    res.writeHead(200, { 'content-type': 'application/vnd.apple.mpegurl', 'cache-control': 'no-store' });
    return res.end(body);
  }
  // Never let a provider hand us an HTML page that would run on our origin.
  const out = {
    'content-type': /html|xml|svg|javascript/i.test(type) ? 'text/plain; charset=utf-8' : type,
    'cache-control': 'no-store',
  };
  for (const h of ['content-range', 'accept-ranges']) if (up.headers.get(h)) out[h] = up.headers.get(h);
  if (up.headers.get('content-length') && !up.headers.get('content-encoding')) out['content-length'] = up.headers.get('content-length');
  res.writeHead(up.status, out);
  if (!up.body) return res.end();
  await pipeline(Readable.fromWeb(up.body), res);
}

// Converts anything ffmpeg understands (AC-3 audio, HEVC, MKV...) to MP4 live.
function convert(req, res, params) {
  if (!HAS_FFMPEG) throw new HttpError(501, 'ffmpeg is not installed.');
  const url = targetUrl(params);
  const live = params.has('live');
  const start = Math.max(0, Number(params.get('start')) || 0);
  const args = ['-hide_banner', '-loglevel', 'error', '-nostdin',
    '-protocol_whitelist', 'http,https,tcp,tls,crypto,httpproxy', '-user_agent', UA,
    ...(live ? ['-fflags', 'nobuffer', '-flags', 'low_delay', '-probesize', '1000000', '-analyzeduration', '1000000'] : []),
    ...(start ? ['-ss', String(start)] : []), '-i', url,
    '-map', '0:v:0?', '-map', '0:a:0?',
    '-c:v', 'libx264', '-preset', 'veryfast', '-crf', '22', '-pix_fmt', 'yuv420p', '-g', live ? '25' : '50',
    ...(live ? ['-tune', 'zerolatency', '-frag_duration', '250000', '-flush_packets', '1'] : []),
    '-c:a', 'aac', '-ac', '2', '-b:a', '160k',
    '-movflags', 'frag_keyframe+empty_moov+default_base_moof', '-f', 'mp4', 'pipe:1'];
  const ff = spawn('ffmpeg', args, { stdio: ['ignore', 'pipe', 'pipe'], windowsHide: true });
  let err = '';
  ff.stderr.on('data', (d) => { err = (err + d).slice(-600); });
  ff.stdout.once('data', (chunk) => {
    res.writeHead(200, { 'content-type': 'video/mp4', 'cache-control': 'no-store' });
    res.write(chunk);
    ff.stdout.pipe(res);
  });
  ff.on('error', () => { if (!res.headersSent) sendError(res, new HttpError(500, 'ffmpeg could not start.')); });
  ff.on('close', () => { if (!res.headersSent && !res.destroyed) sendError(res, new HttpError(502, 'Could not convert this stream. ' + err)); });
  res.on('close', () => ff.kill('SIGKILL'));
}

// ---- XMLTV guide -------------------------------------------------------
const guides = new Map();
const entities = { amp: '&', lt: '<', gt: '>', quot: '"', apos: "'" };
const decode = (s) => s.replace(/<!\[CDATA\[([\s\S]*?)\]\]>/g, '$1')
  .replace(/&(#x?[\da-f]+|\w+);/gi, (m, e) => {
    if (e[0] !== '#') return entities[e] ?? m;
    const n = /^#x/i.test(e) ? parseInt(e.slice(2), 16) : parseInt(e.slice(1), 10);
    return n > 0 && n <= 0x10ffff ? String.fromCodePoint(n) : '';
  }).trim();
const nameKey = (s) => s.toLowerCase().replace(/\b(fhd|uhd|hd|sd|4k)\b/g, '').replace(/[^\p{L}\p{N}]/gu, '');

function xmltvTime(s = '') {
  const m = s.match(/^(\d{4})(\d\d)(\d\d)(\d\d)(\d\d)(\d\d)?\s*([+-])?(\d\d)?(\d\d)?/);
  if (!m) return 0;
  const offset = m[7] ? (m[7] === '-' ? -1 : 1) * (Number(m[8]) * 60 + Number(m[9] || 0)) * 60000 : 0;
  return Date.UTC(+m[1], m[2] - 1, +m[3], +m[4], +m[5], +(m[6] || 0)) - offset;
}

async function loadGuide(url) {
  const r = await fetch(url, { headers: { 'user-agent': UA }, signal: AbortSignal.timeout(180000) });
  if (!r.ok) throw new HttpError(502, `The guide server answered ${r.status}.`);
  let buf = Buffer.from(await r.arrayBuffer());
  if (buf[0] === 0x1f && buf[1] === 0x8b) buf = gunzipSync(buf);
  const xml = buf.toString('utf8');
  const attr = (s, n) => decode(s.match(new RegExp(`\\b${n}\\s*=\\s*["']([^"']*)`))?.[1] || '');
  const names = new Map(), shows = new Map();
  for (const [, a, body] of xml.matchAll(/<channel\b([^>]*)>([\s\S]*?)<\/channel>/g)) {
    for (const [, n] of body.matchAll(/<display-name[^>]*>([\s\S]*?)<\/display-name>/g)) names.set(nameKey(decode(n)), attr(a, 'id').toLowerCase());
  }
  const from = Date.now() - 2 * 3600e3, to = Date.now() + 48 * 3600e3;
  for (const [, a, body] of xml.matchAll(/<programme\b([^>]*)>([\s\S]*?)<\/programme>/g)) {
    const start = xmltvTime(attr(a, 'start')), stop = xmltvTime(attr(a, 'stop'));
    if (stop < from || start > to) continue;
    const id = attr(a, 'channel').toLowerCase();
    if (!shows.has(id)) shows.set(id, []);
    shows.get(id).push({ start, stop,
      title: decode(body.match(/<title[^>]*>([\s\S]*?)<\/title>/)?.[1] || ''),
      text: decode(body.match(/<desc[^>]*>([\s\S]*?)<\/desc>/)?.[1] || '') });
  }
  for (const list of shows.values()) list.sort((x, y) => x.start - y.start);
  return { names, shows };
}

async function guide(res, params) {
  const url = targetUrl(params);
  let g = guides.get(url);
  if (!g || Date.now() - g.at > 3 * 3600e3) {
    g = { at: Date.now(), data: loadGuide(url) };
    guides.set(url, g);
    g.data.catch(() => guides.delete(url));
  }
  const { names, shows } = await g.data;
  const id = (params.get('id') || '').toLowerCase();
  const list = shows.get(id) || shows.get(names.get(nameKey(params.get('name') || ''))) || [];
  sendJson(res, 200, list.filter((p) => p.stop > Date.now()).slice(0, 12));
}

// ---- HTTP --------------------------------------------------------------
function sendJson(res, status, data) {
  res.writeHead(status, { 'content-type': 'application/json', 'cache-control': 'no-store' });
  res.end(JSON.stringify(data));
}
function sendError(res, e) {
  if (res.headersSent) return res.destroy();
  if (res.destroyed) return;
  const message = e instanceof HttpError ? e.message
    : e.name === 'AbortError' || e.name === 'TimeoutError' ? 'The server took too long to answer.'
    : `Could not reach the server${e.cause?.code ? ` (${e.cause.code})` : ''}.`;
  sendJson(res, e.status || 502, { error: message });
}

const server = http.createServer(async (req, res) => {
  try {
    res.setHeader('x-content-type-options', 'nosniff');
    // Other websites must not be able to use this relay to reach your network.
    if (![`localhost:${PORT}`, `127.0.0.1:${PORT}`].includes(req.headers.host)) throw new HttpError(403, 'Forbidden');
    if (req.method !== 'GET' && req.method !== 'HEAD') throw new HttpError(405, 'Method not allowed');
    const { pathname, searchParams } = new URL(req.url, ORIGIN);
    const file = FILES[pathname];
    if (file) {
      const body = await readFile(fileURLToPath(new URL(file[0], import.meta.url)));
      res.writeHead(200, { 'content-type': file[1] + '; charset=utf-8', 'cache-control': 'no-cache', 'content-security-policy': CSP });
      return res.end(body);
    }
    const site = req.headers['sec-fetch-site'];
    if (site && site !== 'same-origin') throw new HttpError(403, 'Forbidden');
    if (pathname === '/status') return sendJson(res, 200, { ffmpeg: HAS_FFMPEG });
    if (pathname === '/fetch') return await relay(req, res, searchParams, false);
    if (pathname === '/stream') return await relay(req, res, searchParams, true);
    if (pathname === '/convert') return convert(req, res, searchParams);
    if (pathname === '/guide') return await guide(res, searchParams);
    throw new HttpError(404, 'Not found');
  } catch (e) { sendError(res, e); }
});

const openBrowser = () => {
  if (!process.argv.includes('--open')) return;
  const [cmd, args] = process.platform === 'win32' ? ['cmd', ['/c', 'start', '', ORIGIN]]
    : process.platform === 'darwin' ? ['open', [ORIGIN]] : ['xdg-open', [ORIGIN]];
  spawn(cmd, args, { stdio: 'ignore', detached: true }).on('error', () => {}).unref();
};
server.on('error', (e) => {
  if (e.code !== 'EADDRINUSE') throw e;
  console.log(`Port ${PORT} is in use. Tidecast may already be running at ${ORIGIN}`);
  openBrowser();
});
server.listen(PORT, '127.0.0.1', () => {
  console.log(`Tidecast is running at ${ORIGIN}  (close this window to stop it)`);
  if (!HAS_FFMPEG) console.log('ffmpeg was not found, so streams the browser cannot play will not be converted.');
  openBrowser();
});
