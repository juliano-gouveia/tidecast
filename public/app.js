import { Xtream, Playlist, cleanServer, loginFromLink } from '/provider.js';
import { Player } from '/player.js';

// ---- helpers -----------------------------------------------------------
const $ = (s, root = document) => root.querySelector(s);
function h(tag, props = {}, ...kids) {
  const el = document.createElement(tag);
  for (const [k, v] of Object.entries(props || {})) {
    if (v == null || v === false) continue;
    if (k.startsWith('on')) el.addEventListener(k.slice(2), v);
    else if (k === 'class') el.className = v;
    else if (k in el && typeof v !== 'string') el[k] = v;
    else el.setAttribute(k, v === true ? '' : v);
  }
  el.append(...kids.flat().filter((x) => x != null && x !== false));
  return el;
}
const store = {
  get(k, d) { try { return JSON.parse(localStorage.getItem('tidecast.' + k)) ?? d; } catch { return d; } },
  set(k, v) { try { localStorage.setItem('tidecast.' + k, JSON.stringify(v)); } catch { toast('Could not save: browser storage is full.'); } },
  drop(k) { localStorage.removeItem('tidecast.' + k); },
};
// Uploaded playlists can be too large for localStorage.
function files(mode, fn) {
  return new Promise((ok, no) => {
    const open = indexedDB.open('tidecast', 1);
    open.onupgradeneeded = () => open.result.createObjectStore('files');
    open.onerror = () => no(open.error);
    open.onsuccess = () => {
      const tx = open.result.transaction('files', mode), rq = fn(tx.objectStore('files'));
      tx.oncomplete = () => { open.result.close(); ok(rq.result); };
      tx.onerror = () => no(tx.error);
    };
  });
}
let toastTimer;
function toast(msg) {
  const t = $('#toast');
  t.textContent = msg; t.classList.add('on');
  clearTimeout(toastTimer); toastTimer = setTimeout(() => t.classList.remove('on'), 4000);
}
const time = (ms) => new Date(ms).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' });
const clock = (s) => `${Math.floor(s / 60)}:${String(Math.floor(s % 60)).padStart(2, "0")}`;
const plain = (s) => s.toLowerCase().normalize('NFD').replace(/\p{M}/gu, '');
const initials = (s) => s.replace(/[^\p{L}\p{N} ]/gu, '').trim().split(/\s+/).slice(0, 2).map((w) => w[0] || '').join('').toUpperCase() || '?';
function art(item, cls) {
  const box = h('span', { class: cls }, h('span', { class: 'initials', 'aria-hidden': 'true' }, initials(item.name)));
  if (/^https?:/i.test(item.logo)) box.append(h('img', { src: item.logo, alt: '', loading: 'lazy', onerror: (e) => e.target.remove() }));
  return box;
}

// ---- state -------------------------------------------------------------
const app = $('#app');
let canConvert = false, profile, provider, tab = 'live', group = '', query = '', items = [], shown = [], current = null, player = null, cleanup = () => {};
const favs = () => store.get('favs.' + profile.id, []);
const resume = () => store.get('resume.' + profile.id, {});
function toggleFav(item) {
  const all = favs(), i = all.indexOf(item.key);
  i < 0 ? all.push(item.key) : all.splice(i, 1);
  store.set('favs.' + profile.id, all);
  return i < 0;
}
function favButton(item, after) {
  const on = favs().includes(item.key);
  return h('button', { class: 'fav', type: 'button', 'aria-pressed': String(on), 'aria-label': `Favourite ${item.name}`, title: 'Favourite',
    onclick: (e) => { e.stopPropagation(); e.currentTarget.setAttribute('aria-pressed', String(toggleFav(item))); after?.(); } }, '★');
}

// ---- playlists screen ----------------------------------------------------
function profilesScreen(adding = false) {
  leave();
  profile = provider = null;
  const saved = store.get('profiles', []);
  let type = 'xtream';
  const msg = h('p', { class: 'form-error', role: 'alert' });
  const fields = h('div', { class: 'fields' });
  const field = (label, name, props = {}) => h('label', {}, h('span', {}, label), h('input', { name, autocomplete: 'off', spellcheck: 'false', ...props }));
  const draw = () => {
    msg.textContent = '';
    fields.replaceChildren(field('Name', 'name', { placeholder: 'Living room' }), ...(
      type === 'xtream' ? [field('Server address', 'server', { required: true, placeholder: 'http://example.com:8080' }), field('Username', 'user', { required: true }), field('Password', 'pass', { required: true, type: 'password' })]
      : type === 'tuner' ? [field('Tuner address on your network', 'tuner', { required: true, placeholder: '192.168.1.20' })]
      : type === 'stream' ? [field('Stream address', 'url', { required: true, type: 'url', placeholder: 'https://example.com/live.m3u8' })]
      : type === 'url' ? [field('Playlist address', 'url', { required: true, type: 'url', placeholder: 'https://example.com/list.m3u' }), field('Guide address (optional)', 'epg', { type: 'url', placeholder: 'https://example.com/guide.xml' })]
      : [field('Playlist file', 'file', { required: true, type: 'file', accept: '.m3u,.m3u8,.txt' }), field('Guide address (optional)', 'epg', { type: 'url' })]));
  };
  const choice = (value, label) => h('label', { class: 'choice' }, h('input', { type: 'radio', name: 'type', value, checked: value === type, onchange: () => { type = value; draw(); } }), h('span', {}, label));
  const submit = h('button', { class: 'primary', type: 'submit' }, 'Add playlist');
  const form = h('form', { onsubmit: async (e) => {
    e.preventDefault();
    const f = new FormData(form), v = (k) => String(f.get(k) || '').trim();
    submit.disabled = true; submit.textContent = 'Checking…'; msg.textContent = '';
    try {
      const p = { id: crypto.randomUUID(), type };
      let text;
      if (type === 'xtream') {
        try { p.server = cleanServer(v('server')); } catch { throw new Error('That server address is not valid.'); }
        Object.assign(p, { user: v('user'), pass: v('pass') });
      } else if (type === 'url') {
        const login = loginFromLink(v('url'));
        if (login && await new Xtream(login).connect().then(() => true, () => false)) Object.assign(p, login, { type: 'xtream' });
        else Object.assign(p, { url: v('url'), epg: v('epg') });
      } else if (type === 'stream') p.url = v('url');
      else if (type === 'tuner') {
        try { p.url = new URL(cleanServer(v('tuner'))).origin + '/lineup.json'; } catch { throw new Error('That tuner address is not valid.'); }
      }
      else { p.epg = v('epg'); text = await f.get('file').text(); }
      p.name = v('name') || (type === 'file' ? f.get('file').name : type === 'tuner' ? 'TV tuner' : new URL(p.server || p.url).hostname);
      const src = p.type === 'xtream' ? new Xtream(p) : new Playlist(p, text);
      const info = await src.connect();
      if (type === 'file') await files('readwrite', (s) => s.put(text, p.id));
      store.set('profiles', [...store.get('profiles', []), p]);
      enter(p, src, info);
    } catch (err) { msg.textContent = err.message; submit.disabled = false; submit.textContent = 'Add playlist'; }
  } },
    h('fieldset', { class: 'choices' }, h('legend', {}, 'What do you want to add?'), choice('xtream', 'Login'), choice('url', 'Link'), choice('file', 'File'), choice('tuner', 'TV tuner'), choice('stream', 'One channel')),
    fields, msg, submit,
    h('p', { class: 'hint' }, 'Tidecast has no channels of its own. Logins are saved unencrypted in this browser, on this PC.'));
  draw();

  const rows = saved.map((p) => h('li', {},
    h('button', { class: 'profile', type: 'button', onclick: () => openProfile(p) }, h('strong', {}, p.name), h('small', {}, { xtream: 'Provider login', url: 'Playlist link', file: 'Playlist file', tuner: 'TV tuner', stream: 'One channel' }[p.type])),
    h('button', { class: 'quiet', type: 'button', 'aria-label': `Remove ${p.name}`, onclick: async () => {
      if (!confirm(`Remove "${p.name}" and its favourites from Tidecast?`)) return;
      store.set('profiles', store.get('profiles', []).filter((x) => x.id !== p.id));
      ['favs.', 'resume.'].forEach((k) => store.drop(k + p.id));
      await files('readwrite', (s) => s.delete(p.id)).catch(() => {});
      profilesScreen();
    } }, 'Remove')));
  const showForm = adding || !saved.length;
  app.className = 'welcome';
  app.replaceChildren(h('main', {},
    h('h1', { class: 'brand' }, h('img', { src: '/icon.svg', alt: '' }), 'Tidecast'),
    showForm ? form : h('div', {}, h('h2', {}, 'Your playlists'), h('ul', { class: 'profiles' }, rows)),
    saved.length ? h('button', { class: 'quiet', type: 'button', onclick: () => profilesScreen(!showForm) }, showForm ? 'Back to your playlists' : 'Add another playlist') : null));
}

async function openProfile(p) {
  app.className = 'welcome';
  app.replaceChildren(h('main', {}, h('p', { class: 'loading' }, `Opening ${p.name}…`)));
  try {
    const src = p.type === 'xtream' ? new Xtream(p) : new Playlist(p, p.type === 'file' ? await files('readonly', (s) => s.get(p.id)) : undefined);
    enter(p, src, await src.connect());
  } catch (e) { profilesScreen(); toast(`${p.name}: ${e.message}`); }
}

// ---- main shell ----------------------------------------------------------
const TABS = { live: 'Live', movies: 'Movies', series: 'Series', favs: 'Favourites' };
function enter(p, src, info) {
  profile = p; provider = src; freshAt = Date.now();
  store.set('last', p.id);
  app.className = 'shell';
  app.replaceChildren(
    h('header', {},
      h('span', { class: 'brand' }, h('img', { src: '/icon.svg', alt: '' }), 'Tidecast'),
      h('nav', { 'aria-label': 'Sections' }, Object.entries(TABS).map(([k, label]) => h('button', { type: 'button', 'data-tab': k, onclick: () => openTab(k) }, label))),
      h('input', { id: 'search', type: 'search', placeholder: 'Search', 'aria-label': 'Search this section', oninput: (e) => { query = e.target.value; clearTimeout(searchTimer); searchTimer = setTimeout(filter, 150); } }),
      h('button', { id: 'refresh', class: 'quiet', type: 'button', title: 'Channels, movies and series also refresh by themselves every 6 hours', onclick: () => refresh(true) }, 'Refresh'),
      h('button', { class: 'quiet', type: 'button', title: info.expires ? `Account ends ${new Date(info.expires).toLocaleDateString()}` : 'Switch playlist', onclick: () => { store.drop('last'); profilesScreen(); } }, p.name)),
    h('div', { id: 'view' }));
  openTab('live');
}
// ---- refreshing ------------------------------------------------------------
const REFRESH_EVERY = 6 * 3600e3;
let freshAt = 0, refreshing = false;
async function refresh(manual) {
  if (refreshing || !provider) return;
  refreshing = true;
  const src = provider, button = $('#refresh');
  button.disabled = true; button.textContent = 'Refreshing…';
  try {
    await src.refresh();
    if (src !== provider) return;
    freshAt = Date.now();
    await showFresh(manual);
    if (manual) toast('Lists are up to date.');
  } catch (e) {
    if (src !== provider) return;
    freshAt = Date.now() - REFRESH_EVERY + 15 * 60e3; // try again in 15 minutes
    if (manual) toast('Could not refresh. ' + e.message);
  } finally { refreshing = false; button.disabled = false; button.textContent = 'Refresh'; }
}
/** Swaps the new lists in without stopping what is playing or losing the user's place. */
async function showFresh(manual) {
  const list = $('.channels') || $('.posters');
  if (tab === 'favs' || !list) { if (!$('dialog') && (manual || !list)) await openTab(tab); return; }
  if (tab !== 'live' && !manual && list.scrollTop > 0) return; // shown the next time this section opens
  const fresh = await provider.load(tab), at = list.scrollTop, side = $('.groups').scrollTop;
  if (!list.isConnected || !fresh.length) return;
  items = fresh;
  if (group && !items.some((i) => i.group === group)) group = '';
  $('.groups').replaceWith(groupList());
  $('.groups').scrollTop = side;
  filter();
  if (tab === 'live') list.scrollTop = at;
}
setInterval(() => { if (provider && Date.now() - freshAt > REFRESH_EVERY) refresh(false); }, 60e3);

let searchTimer, loadId = 0;
function leave() { cleanup(); cleanup = () => {}; player?.stop(); player = null; current = null; $('dialog')?.remove(); }

async function openTab(name) {
  leave();
  tab = name; group = ''; query = ''; $('#search').value = '';
  for (const b of document.querySelectorAll('[data-tab]')) b.toggleAttribute('data-on', b.dataset.tab === name);
  const id = ++loadId, view = $('#view');
  view.className = ''; view.replaceChildren(h('p', { class: 'loading' }, `Loading ${TABS[name].toLowerCase()}…`));
  try {
    if (name === 'favs') {
      const keys = new Set(favs());
      const kinds = ['live', 'movies', 'series'].filter((k) => [...keys].some((x) => x.startsWith(k + ':')));
      items = (await Promise.all(kinds.map((k) => provider.load(k)))).flat().filter((i) => keys.has(i.key));
    } else items = await provider.load(name);
    if (id !== loadId || !provider) return;
    if (!items.length) return view.replaceChildren(h('p', { class: 'empty' }, name === 'favs' ? 'Nothing here yet. Press ★ on a channel, movie or series to keep it here.' : `This playlist has no ${name === 'live' ? 'live channels' : name}.`));
    name === 'live' ? liveView(view) : gridView(view);
    // Have movies and series ready before they are asked for. A failure is retried when the tab opens.
    if (name === 'live') { const p = provider; p.load('movies').catch(() => {}).then(() => p.load('series')).catch(() => {}); }
  } catch (e) {
    if (id === loadId) view.replaceChildren(h('div', { class: 'empty' }, h('p', {}, e.message), h('button', { class: 'primary', type: 'button', onclick: () => openTab(name) }, 'Try again')));
  }
}

function groupList() {
  const counts = new Map();
  for (const i of items) counts.set(i.group, (counts.get(i.group) || 0) + 1);
  const row = (value, label, n) => h('button', { type: 'button', 'data-group': value, 'data-on': value === group, onclick: (e) => {
    group = value;
    for (const b of e.currentTarget.parentNode.children) b.toggleAttribute('data-on', b === e.currentTarget);
    filter();
  } }, h('span', {}, label), h('small', {}, n.toLocaleString()));
  return h('div', { class: 'groups', role: 'group', 'aria-label': 'Categories' }, row('', 'Everything', items.length), [...counts].map(([g, n]) => row(g, g, n)));
}
let render = () => {};
function filter() {
  const words = plain(query).split(/\s+/).filter(Boolean);
  shown = items.filter((i) => (!group || i.group === group) && (!words.length || words.every((w) => (i.plain ??= plain(i.name)).includes(w))));
  render();
}

// ---- live ----------------------------------------------------------------
const ROW = 60;
function stage() {
  const video = h('video', { controls: true, playsinline: true });
  const cover = h('div', { class: 'cover' }, h('p', {}, 'Pick a channel to start watching.'));
  const box = h('div', { class: 'stage' }, video, cover);
  const badge = h('button', { class: 'live-badge', type: 'button', hidden: true, onclick: () => p.goLive() });
  box.append(badge);
  const p = new Player(video, (state, text) => {
    box.dataset.state = state;
    if (state !== 'playing') badge.hidden = true;
    if (state === 'playing') return;
    cover.replaceChildren(h('p', {}, text), state === 'error' ? h('button', { class: 'primary', type: 'button', onclick: () => p.play(p.last.sources, { live: p.last.live, start: p.position }) }, 'Try again') : h('i', { class: 'spinner' }));
  });
  p.canConvert = canConvert;
  p.onLive = ({ following, delay }) => {
    badge.hidden = false;
    badge.toggleAttribute('data-behind', !following);
    const label = following ? 'Live' : 'Go live';
    if (badge.textContent !== label) badge.textContent = label;
    badge.title = `Player delay: ${delay.toFixed(1)} seconds`;
  };
  return { box, video, p };
}
const fixButton = (p) => canConvert && h('button', { class: 'quiet', type: 'button', title: 'Converts the stream on this PC. Use it when picture or sound is missing.', onclick: () => p.last && p.play(p.last.sources, { live: p.last.live, start: p.position, convert: true }) }, 'No picture or sound?');

function liveView(view) {
  const { box, p } = stage(); player = p;
  const inner = h('div', { class: 'rows' }), scroller = h('div', { class: 'channels', tabindex: '-1' }, inner);
  const info = h('div', { class: 'now' });
  view.className = 'live';
  view.replaceChildren(groupList(), scroller, h('section', { class: 'watch', 'aria-label': 'Now playing' }, box, info));

  // Only rows on screen exist, so playlists with 50,000 channels stay fast.
  const paint = () => {
    const from = Math.max(0, Math.floor(scroller.scrollTop / ROW) - 6), to = Math.min(shown.length, from + Math.ceil(scroller.clientHeight / ROW) + 12);
    const focusKey = document.activeElement?.closest?.('.row')?.dataset.key;
    inner.style.height = shown.length * ROW + 'px';
    inner.replaceChildren(...shown.slice(from, to).map((item, n) => {
      const row = h('div', { class: 'row', 'data-key': item.key, 'data-on': item.key === current?.key }, h('button', { class: 'open', type: 'button', onclick: () => tune(item) }, art(item, 'logo'), h('span', {}, item.name)), favButton(item));
      row.style.top = (from + n) * ROW + 'px';
      return row;
    }));
    if (!shown.length) inner.replaceChildren(h('p', { class: 'empty' }, 'No channels match.'));
    if (focusKey) [...inner.children].find((r) => r.dataset.key === focusKey)?.firstChild.focus({ preventScroll: true });
  };
  render = () => { scroller.scrollTop = 0; paint(); };
  let raf; scroller.onscroll = () => { cancelAnimationFrame(raf); raf = requestAnimationFrame(paint); };
  const ro = new ResizeObserver(paint); ro.observe(scroller);

  let guideTimer;
  async function showGuide(item) {
    clearTimeout(guideTimer);
    let shows = [], note = 'No programme guide for this channel.';
    try { shows = await provider.guide(item); } catch (e) { note = 'The guide could not be loaded. ' + e.message; }
    if (current !== item || player !== p) return;
    guideTimer = setTimeout(() => showGuide(item), 60000);
    const [now, ...next] = shows[0]?.start <= Date.now() ? shows : [null, ...shows];
    const bar = now && h('i', {}); if (bar) bar.style.width = Math.min(100, (Date.now() - now.start) / (now.stop - now.start) * 100) + '%';
    $('.guide', info)?.replaceChildren(...[
      now && h('div', { class: 'on-now' }, h('strong', {}, now.title), h('small', {}, `${time(now.start)} to ${time(now.stop)}`), h('span', { class: 'bar' }, bar), now.text && h('p', {}, now.text)),
      next.length && h('ol', {}, next.map((s) => h('li', { title: s.text }, h('time', {}, time(s.start)), h('span', {}, s.title)))),
      !shows.length && h('p', { class: 'hint' }, note)].filter(Boolean));
  }
  function tune(item) {
    current = item; paint();
    info.replaceChildren(h('div', { class: 'title' }, h('h2', {}, item.name), fixButton(p) || ''), h('div', { class: 'guide' }, h('p', { class: 'hint' }, 'Loading guide…')));
    p.play(provider.sources(item), { live: true });
    showGuide(item);
  }
  const keys = (e) => {
    if (e.target.matches('input') || e.ctrlKey || e.altKey || e.metaKey) return;
    const step = { PageDown: 1, PageUp: -1 }[e.key];
    if (step && shown.length) {
      e.preventDefault();
      const i = shown.findIndex((x) => x.key === current?.key), n = i < 0 ? 0 : (i + step + shown.length) % shown.length;
      scroller.scrollTop = n * ROW - scroller.clientHeight / 2; tune(shown[n]);
    } else if (e.key.toLowerCase() === 'f' && current) document.fullscreenElement ? document.exitFullscreen() : box.requestFullscreen();
  };
  document.addEventListener('keydown', keys);
  cleanup = () => { clearTimeout(guideTimer); ro.disconnect(); document.removeEventListener('keydown', keys); };
  filter();
}

// ---- movies, series, favourites -------------------------------------------
function gridView(view) {
  const grid = h('div', { class: 'grid' }), more = h('div', { class: 'more' }), pane = h('div', { class: 'posters' }, grid, more);
  let count = 0;
  const add = () => {
    grid.append(...shown.slice(count, count += 60).map((i) => h('div', { class: 'card' },
      h('button', { class: 'open', type: 'button', onclick: () => details(i) }, art(i, i.kind === 'live' ? 'poster channel' : 'poster'), h('span', {}, i.name)), favButton(i))));
  };
  const io = new IntersectionObserver((e) => { if (e[0].isIntersecting && count < shown.length) { add(); io.unobserve(more); io.observe(more); } }, { root: pane, rootMargin: '600px' });
  render = () => { count = 0; pane.scrollTop = 0; grid.replaceChildren(); add(); if (!shown.length) grid.append(h('p', { class: 'empty' }, 'Nothing matches.')); io.unobserve(more); io.observe(more); };
  view.className = 'library';
  view.replaceChildren(groupList(), pane);
  cleanup = () => io.disconnect();
  filter();
}

function details(item) {
  const body = h('div', { class: 'sheet-body' }, h('p', { class: 'hint' }, 'Loading…'));
  const dlg = h('dialog', { 'aria-label': item.name });
  let save = () => {}, saver;
  dlg.addEventListener('close', () => { save(); clearInterval(saver); player?.stop(); player = null; dlg.remove(); });
  dlg.append(h('div', { class: 'sheet-head' }, h('h2', {}, item.name), favButton(item), h('button', { class: 'quiet', type: 'button', onclick: () => dlg.close() }, 'Close')), body);
  app.append(dlg); dlg.showModal();

  const watch = (it, queue = []) => {
    save(); clearInterval(saver); player?.stop();
    const { box, video, p } = stage(); player = p;
    const live = it.kind === 'live', at = resume()[it.key] || 0;
    save = () => {
      if (live || player !== p || p.position < 10) return;
      const all = resume(), done = video.duration && isFinite(video.duration) && p.position > video.duration * 0.95;
      delete all[it.key];
      if (!done) all[it.key] = Math.floor(p.position);
      store.set('resume.' + profile.id, Object.fromEntries(Object.entries(all).slice(-300)));
    };
    saver = setInterval(save, 10000);
    const next = queue[queue.indexOf(it) + 1];
    video.onended = () => { if (live) return; save(); if (next) watch(next, queue); };
    body.replaceChildren(box, h('div', { class: 'title' }, h('h3', {}, it.name), fixButton(p) || '',
      next && h('button', { class: 'quiet', type: 'button', onclick: () => watch(next, queue) }, 'Next episode'),
      !live && h('button', { class: 'quiet', type: 'button', onclick: () => { save(); clearInterval(saver); p.stop(); player = null; info(); } }, 'Back to details')));
    p.play(provider.sources(it), { live, start: at });
  };
  const info = async () => {
    let d = { plot: item.plot || '', facts: [] };
    try { d = await provider.details(item); } catch (e) { if (item.kind === 'series') return body.replaceChildren(h('p', { class: 'empty' }, e.message)); }
    if (!dlg.open) return;
    const seen = resume();
    const text = h('div', {}, d.facts?.length ? h('p', { class: 'facts' }, d.facts.join(', ')) : null, d.plot ? h('p', {}, d.plot) : null);
    if (item.kind !== 'series') {
      text.append(h('button', { class: 'primary', type: 'button', onclick: () => watch(item) }, seen[item.key] ? `Resume at ${clock(seen[item.key])}` : 'Play'));
      return body.replaceChildren(h('div', { class: 'about' }, art(item, 'poster'), text));
    }
    const eps = [...(d.episodes || [])].sort((a, b) => a.season - b.season || a.number - b.number);
    const seasons = [...new Set(eps.map((e) => e.season))];
    const listing = h('ol', { class: 'episodes' });
    const pick = (s) => listing.replaceChildren(...eps.filter((e) => e.season === s).map((e) => h('li', {}, h('button', { type: 'button', onclick: () => watch(e, eps) }, h('b', {}, String(e.number)), h('span', {}, e.name), seen[e.key] ? h('small', {}, `Resume at ${clock(seen[e.key])}`) : null))));
    text.append(eps.length ? h('label', { class: 'season' }, 'Season ', h('select', { onchange: (e) => pick(Number(e.target.value)) }, seasons.map((s) => h('option', { value: String(s) }, String(s))))) : h('p', {}, 'No episodes listed.'));
    body.replaceChildren(h('div', { class: 'about' }, art(item, 'poster'), text), listing);
    if (eps.length) pick(seasons[0]);
  };
  item.kind === 'live' ? watch(item) : info();
}

// ---- start ---------------------------------------------------------------
canConvert = await fetch('/status').then((r) => r.json()).then((s) => s.ffmpeg).catch(() => false);
const last = store.get('profiles', []).find((p) => p.id === store.get('last'));
last ? openProfile(last) : profilesScreen();
