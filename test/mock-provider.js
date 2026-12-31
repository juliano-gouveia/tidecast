// Fake Xtream/M3U provider with generated test patterns. For development only.
// Login: demo / demo    M3U: http://localhost:4790/list.m3u
import http from 'node:http';
import { spawn, spawnSync } from 'node:child_process';
import { mkdirSync, existsSync, createReadStream, statSync } from 'node:fs';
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
let listed = 0; // later loads return one extra channel, to test refreshing
const api = {
  get_live_categories: [['1', 'Test signals'], ['2', 'Trouble'], ['3', 'Filler']].map(([category_id, category_name]) => ({ category_id, category_name })),
  get_live_streams: () => [...live, ...Array.from({ length: listed++ }, (_, i) => [9000 + i, `Added on load ${i + 2}`, '1'])].map(([stream_id, name, category_id]) => ({ stream_id, name, category_id })),
  get_vod_categories: [{ category_id: '1', category_name: 'Samples' }],
  get_vod_streams: Array.from({ length: 150 }, (_, i) => ({ stream_id: i + 1, name: `Sample film ${i + 1}`, category_id: '1', container_extension: 'mp4' })),
  get_vod_info: { info: { plot: 'A minute of moving test bars.', duration: '00:01:00', genre: 'Test' } },
  get_series_categories: [{ category_id: '1', category_name: 'Samples' }],
  get_series: [{ series_id: 1, name: 'Sample show', category_id: '1' }],
  get_series_info: { info: { plot: 'Two seasons of test bars.' }, episodes: { 1: [1, 2].map((n) => ({ id: n, episode_num: n, season: 1, title: `Bars ${n}`, container_extension: 'mp4' })), 2: [{ id: 3, episode_num: 1, season: 2, title: 'More bars', container_extension: 'mp4' }] } },
};
http.createServer((req, res) => {
  const u = new URL(req.url, base), q = u.searchParams, json = (x) => { res.setHeader('content-type', 'application/json'); res.end(JSON.stringify(x)); };
  const file = (name, type) => {
    const path = join(dir, name), size = statSync(path).size, m = req.headers.range?.match(/bytes=(\d+)-(\d*)/);
    const start = m ? +m[1] : 0, end = m && m[2] ? +m[2] : size - 1;
    res.writeHead(m ? 206 : 200, { 'content-type': type, 'accept-ranges': 'bytes', 'content-length': end - start + 1, ...(m && { 'content-range': `bytes ${start}-${end}/${size}` }) });
    createReadStream(path, { start, end }).pipe(res);
  };
  if (u.pathname === '/player_api.php') {
    if (q.get('username') !== 'demo' || q.get('password') !== 'demo') return json({ user_info: { auth: 0 } });
    const a = q.get('action'), now = Math.floor(Date.now() / 1000);
    if (!a) return json({ user_info: { auth: 1, status: 'Active', exp_date: String(now + 864e4), max_connections: '1' } });
    if (a === 'get_short_epg') return json({ epg_listings: [0, 1, 2].map((i) => ({ title: b64(['Morning bars', 'Más barras', 'Late bars'][i]), description: b64('Colour bars & a tone.'), start_timestamp: now - 900 + i * 1800, stop_timestamp: now + 900 + i * 1800 })) });
    const slow = /vod_streams|get_series$/.test(a) ? Number(process.env.MOCK_SLOW) || 0 : 0; // imitates a big list
    if (slow) return setTimeout(() => json(api[a]), slow);
    return json(typeof api[a] === 'function' ? api[a]() : api[a] ?? []);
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
}).listen(4790, '127.0.0.1', () => console.log('Mock provider ready on ' + base));
