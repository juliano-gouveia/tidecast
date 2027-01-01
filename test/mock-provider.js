// Fake Xtream/M3U provider with generated test patterns. For development only.
// Login: demo / demo    M3U: http://localhost:4790/list.m3u
import http from 'node:http';
import { spawn, spawnSync } from 'node:child_process';
import { mkdirSync, existsSync, createReadStream, readFileSync, statSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
const dir = join(tmpdir(), 'tidecast-mock'); mkdirSync(dir, { recursive: true });
const make = (name, ...args) => {
  if (existsSync(join(dir, name))) return;
  const r = spawnSync('ffmpeg', ['-y', '-loglevel', 'error', '-f', 'lavfi', '-i', 'testsrc2=size=640x360:rate=25', '-f', 'lavfi', '-i', 'sine=frequency=330', '-t', '60', '-pix_fmt', 'yuv420p', '-g', '50', ...args, name], { cwd: dir, stdio: 'inherit' });
  if (r.status) process.exit(1);
};
make('a.mp4', '-c:v', 'libx264', '-c:a', 'aac', '-movflags', '+faststart');
make('a.ts', '-c:v', 'libx264', '-c:a', 'aac');
make('a.m3u8', '-c:v', 'libx264', '-c:a', 'aac', '-hls_time', '4', '-hls_list_size', '0');
make('old.ts', '-c:v', 'mpeg2video', '-c:a', 'ac3');
// Real-time channels: sent at normal speed after a 6 second burst, like many providers do.
const realtime = (...out) => spawn('ffmpeg', ['-loglevel', 'error', '-nostdin', '-readrate', '1', '-readrate_initial_burst', '6', '-f', 'lavfi', '-i', 'testsrc2=size=640x360:rate=25', '-f', 'lavfi', '-i', 'sine=frequency=330', '-pix_fmt', 'yuv420p', '-g', '50', ...out], { cwd: dir, stdio: ['ignore', 'pipe', 'inherit'] });
const liveHls = realtime('-c:v', 'libx264', '-preset', 'veryfast', '-c:a', 'aac', '-f', 'hls', '-hls_time', '4', '-hls_list_size', '6', '-hls_flags', 'delete_segments', '-y', 'live.m3u8');
process.on('exit', () => liveHls.kill());
const base = 'http://localhost:4790', b64 = (s) => Buffer.from(s).toString('base64');
const stamp = (d) => new Date(d).toISOString().replace(/[-:T]/g, '').slice(0, 14) + ' +0000';
const live = [[1, 'Pattern One HD', '1'], [2, 'Raw TS only', '1'], [3, 'Old codec (needs ffmpeg)', '2'], [4, 'Offline channel', '2'], [5, 'Real-time TS', '1'], [6, 'Real-time HLS', '1'], [7, 'Real-time old codec', '2'], ...Array.from({ length: 5000 }, (_, i) => [100 + i, `Filler ${i + 1}`, '3'])];
// Pictures: plain gradients with the title on them. Some titles have none, or a dead link, as real lists do.
const HUES = ['0x7b2d26:0x1b1b3a', '0x14532d:0x0b132b', '0x1d4e89:0x120c1c', '0x7a4419:0x1a1423', '0x5b2a86:0x0d1b2a', '0x0f766e:0x111827', '0x9d174d:0x1e1b4b', '0xb45309:0x0c0a09'];
const FONT = 'C\\:/Windows/Fonts/arialbd.ttf';
function picture(name, w, h, words, n) {
  if (!existsSync(join(dir, name))) {
    const [a, b] = HUES[n % HUES.length].split(':');
    const text = words ? words.split(' ').map((t, i, all) => `,drawtext=fontfile='${FONT}':text='${t}':fontcolor=white:fontsize=${Math.round(w / 9)}:x=(w-tw)/2:y=h/2+${Math.round((i - all.length / 2) * w / 7)}`).join('') : `,drawbox=x=${w * 0.55 + n * 13 % 200}:y=${h * 0.2}:w=${w * 0.2}:h=${h * 0.5}:color=white@0.18:t=fill,drawbox=x=${w * 0.75}:y=${h * 0.35}:w=${w * 0.12}:h=${h * 0.3}:color=white@0.12:t=fill`;
    spawnSync('ffmpeg', ['-y', '-loglevel', 'error', '-f', 'lavfi', '-i', `gradients=s=${w}x${h}:c0=${a}:c1=${b}:x0=0:y0=0:x1=${w}:y1=${h}:d=1${text}`, '-frames:v', '1', name], { cwd: dir, stdio: 'inherit' });
  }
  return name;
}
const A = ['Silent', 'Paper', 'Golden', 'Broken', 'Midnight', 'Northern', 'Hidden', 'Copper', 'Distant', 'Velvet'], B = ['Harbour', 'Lanterns', 'Orchard', 'Signal', 'Kingdom', 'Winter', 'Passage', 'Garden', 'Compass', 'Empire'];
const titleOf = (i) => `${A[i % 10]} ${B[Math.floor(i / 10) % 10]}`;
const GENRES = ['Action', 'Comedy', 'Drama', 'Documentary', 'Family', 'Science fiction', 'Thriller', 'Horror', 'Romance', 'Music', 'Classics', 'Animation'];
const poster = (type, i) => i % 17 === 5 ? '' : i % 17 === 9 ? 'http://localhost:4790/art/missing.jpg' : `http://localhost:4790/art/${type}/${i % 100}.jpg`;
const facts = (i, type) => ({ plot: `${titleOf(i)} follows a lighthouse keeper who finds a map in a borrowed coat, and the three strangers who each claim it is theirs. As the tide rises they have one night to agree on what it shows, and on who drew it.`, genre: GENRES[i % 12], rating: (5 + i % 45 / 10).toFixed(1), cast: 'Ada Morrow, Ben Castell, Ines Duarte', backdrop_path: i % 7 === 3 ? [] : [`http://localhost:4790/art/b/${i % 24}.jpg`], [type]: `${2024 - i % 30}-05-01` });
let listed = 0; // later loads return one extra channel, to test refreshing
const api = {
  get_live_categories: [['1', 'Test signals'], ['2', 'Trouble'], ['3', 'Filler']].map(([category_id, category_name]) => ({ category_id, category_name })),
  get_live_streams: () => [...live, ...Array.from({ length: listed++ }, (_, i) => [9000 + i, `Added on load ${i + 2}`, '1'])].map(([stream_id, name, category_id]) => ({ stream_id, name, category_id, stream_icon: stream_id % 3 ? `http://localhost:4790/art/c/${stream_id % 24}.png` : '' })),
  get_vod_categories: GENRES.map((category_name, i) => ({ category_id: String(i + 1), category_name })),
  get_vod_streams: Array.from({ length: Number(process.env.MOCK_FILMS) || 1200 }, (_, i) => ({ stream_id: i + 1, name: `${titleOf(i)}${i > 99 ? ' ' + (Math.floor(i / 100) + 1) : ''} (${2024 - i % 30})`, category_id: String(i % 12 + 1), container_extension: 'mp4', stream_icon: poster('p', i) })),
  get_vod_info: (q) => { const i = q.get('vod_id') - 1; return { info: { ...facts(i, 'releasedate'), duration: '01:42:00', duration_secs: 6120 } }; },
  get_series_categories: GENRES.slice(0, 5).map((category_name, i) => ({ category_id: String(i + 1), category_name })),
  get_series: Array.from({ length: 120 }, (_, i) => ({ series_id: i + 1, name: i ? titleOf(i + 37) : 'Sample show', category_id: String(i % 5 + 1), cover: poster('p', i + 37) })),
  get_series_info: (q) => { const i = +q.get('series_id'); const ep = (s, n) => ({ id: i * 1000 + s * 100 + n, episode_num: n, season: s, title: `${i === 1 ? 'Bars' : 'Chapter'} ${n}`, container_extension: 'mp4', info: n % 4 ? { movie_image: `http://localhost:4790/art/b/${(i + n) % 24}.jpg`, plot: 'The map turns out to have a second side.', duration: '00:44:00' } : [] }); return { info: facts(i + 36, 'releaseDate'), episodes: { 1: Array.from({ length: 12 }, (_, n) => ep(1, n + 1)), 2: Array.from({ length: 8 }, (_, n) => ep(2, n + 1)) } }; },
};
http.createServer(async (req, res) => {
  const u = new URL(req.url, base), q = u.searchParams, json = (x) => { res.setHeader('content-type', 'application/json'); res.end(JSON.stringify(x)); };
  const file = (name, type) => {
    const path = join(dir, name), size = statSync(path).size, m = req.headers.range?.match(/bytes=(\d+)-(\d*)/);
    const start = m ? +m[1] : 0, end = m && m[2] ? +m[2] : size - 1;
    res.writeHead(m ? 206 : 200, { 'content-type': type, 'accept-ranges': 'bytes', 'content-length': end - start + 1, ...(m && { 'content-range': `bytes ${start}-${end}/${size}` }) });
    createReadStream(path, { start, end }).pipe(res);
  };
  if (process.env.MOCK_ART && u.pathname.startsWith('/art/')) { // a slow or broken picture server, in ms or 'none'
    if (process.env.MOCK_ART === 'none') return res.writeHead(404).end();
    if (process.env.MOCK_ART.endsWith('.png')) return res.writeHead(200, { 'content-type': 'image/png' }).end(readFileSync(process.env.MOCK_ART)); // one picture for everything
    await new Promise((r) => setTimeout(r, Number(process.env.MOCK_ART)));
  }
  const art = u.pathname.match(/^\/art\/([pbc])\/(\d+)\.(jpg|png)$/);
  if (art) {
    const n = +art[2], name = art[1] === 'p' ? picture(`p${n}.jpg`, 400, 600, titleOf(n), n) : art[1] === 'b' ? picture(`b${n}.jpg`, 1280, 720, '', n) : picture(`c${n}.png`, 300, 170, 'TV ' + n, n);
    return file(name, name.endsWith('png') ? 'image/png' : 'image/jpeg');
  }
  if (u.pathname === '/player_api.php') {
    if (q.get('username') !== 'demo' || q.get('password') !== 'demo') return json({ user_info: { auth: 0 } });
    const a = q.get('action'), now = Math.floor(Date.now() / 1000);
    if (!a) return json({ user_info: { auth: 1, status: 'Active', exp_date: String(now + 864e4), max_connections: '1' } });
    if (a === 'get_short_epg') return json({ epg_listings: [0, 1, 2].map((i) => ({ title: b64(['Morning bars', 'Más barras', 'Late bars'][i]), description: b64('Colour bars & a tone.'), start_timestamp: now - 900 + i * 1800, stop_timestamp: now + 900 + i * 1800 })) });
    const only = process.env.MOCK_ONLY; // a source with just 'live', or 'live,series'
    if (only && !only.split(',').includes(/series/.test(a) ? 'series' : /vod/.test(a) ? 'movies' : 'live')) return json([]);
    const slow = /vod_streams|get_series$/.test(a) ? Number(process.env.MOCK_SLOW) || 0 : 0; // imitates a big list
    if (slow) return setTimeout(() => json(api[a]), slow);
    return json(typeof api[a] === 'function' ? api[a](q) : api[a] ?? []);
  }
  if (u.pathname === '/list.m3u') return res.end(`#EXTM3U url-tvg="${base}/guide.xml"\n#EXTINF:-1 tvg-id="one" group-title="News, etc",Pattern, One\n${base}/hls/a.m3u8\n#EXTINF:-1 group-title="Films",Film\n${base}/movie/x/y/1.mp4\n#EXTINF:-1 group-title="Shows",Show S01E02\n${base}/series/x/y/2.mp4\n#EXTINF:-1 group-title="Shows",Show S01E01\n${base}/series/x/y/1.mp4\n`);
  if (u.pathname === '/get.php') return res.end('#EXTM3U\n#EXTINF:-1,Wrong path taken\nhttp://localhost:4790/hls/a.m3u8\n');
  if (u.pathname === '/lineup.json') return json([{ GuideNumber: '5.1', GuideName: 'Tuner One', HD: 1, URL: base + '/live/demo/demo/2.ts' }, { GuideNumber: '9.1', GuideName: 'Locked', DRM: 1, URL: base + '/x' }]);
  if (u.pathname === '/guide.xml') return res.end(`<tv><channel id="one"><display-name>Pattern One</display-name></channel><programme start="${stamp(Date.now() - 6e5)}" stop="${stamp(Date.now() + 6e5)}" channel="one"><title>Bars &amp; tone</title></programme></tv>`);
  const m = u.pathname.match(/^\/live\/demo\/demo\/(\d+)\.(ts|m3u8)$/);
  if (m) {
    if (m[1] === '6' && m[2] === 'm3u8') { res.writeHead(302, { location: '/hls/live.m3u8' }); return res.end(); }
    if (m[1] === '6' || (m[1] === '5' || m[1] === '7') && m[2] === 'm3u8') return res.writeHead(404).end();
    if (m[1] === '5' || m[1] === '7') {
      const ff = realtime(...(m[1] === '5' ? ['-c:v', 'libx264', '-preset', 'veryfast', '-c:a', 'aac'] : ['-c:v', 'mpeg2video', '-c:a', 'ac3']), '-f', 'mpegts', 'pipe:1');
      res.writeHead(200, { 'content-type': 'video/mp2t' }); ff.stdout.pipe(res); res.on('close', () => ff.kill()); return;
    }
    if (m[2] === 'm3u8' && m[1] === '1') { res.writeHead(302, { location: '/hls/a.m3u8' }); return res.end(); }
    if (m[2] === 'ts' && m[1] !== '4') return file(m[1] === '3' ? 'old.ts' : 'a.ts', 'video/mp2t');
  } else if (/^\/hls\/(?:a|live)\d*\.(ts|m3u8)$/.test(u.pathname)) return file(u.pathname.slice(5), u.pathname.endsWith('ts') ? 'video/mp2t' : 'application/x-mpegurl');
  else if (/^\/(movie|series)\/.*\.mp4$/.test(u.pathname)) return file('a.mp4', 'video/mp4');
  res.writeHead(404).end();
}).listen(Number(process.env.MOCK_PORT) || 4790, '127.0.0.1', () => console.log('Mock provider ready on ' + base));
