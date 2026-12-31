import { Xtream, Playlist, cleanServer, loginFromLink } from '/provider.js';
import { store, files, sources, saveSource, people, newProfile, saveProfile, upgrade, removeSource, deleteProfile, setCode, tryCode, openSource, Library } from '/profiles.js';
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
let toastTimer;
function toast(msg) {
  const t = $('#toast');
  t.textContent = msg; t.classList.add('on');
  clearTimeout(toastTimer); toastTimer = setTimeout(() => t.classList.remove('on'), 4000);
}
store.onfull = () => toast('Could not save: browser storage is full.');
const time = (ms) => new Date(ms).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' });
const clock = (s) => `${Math.floor(s / 60)}:${String(Math.floor(s % 60)).padStart(2, "0")}`;
const plain = (s) => s.toLowerCase().normalize('NFD').replace(/\p{M}/gu, '');
const initials = (s) => s.replace(/[^\p{L}\p{N} ]/gu, '').trim().split(/\s+/).slice(0, 2).map((w) => w[0] || '').join('').toUpperCase() || '?';
/** Many providers link to the film database, whose addresses say which size to send. */
const sized = (url, size) => url.replace(/(image\.tmdb\.org\/t\/p\/)[^/]+\//, `$1${size}/`);
const usable = (url) => /^https?:/i.test(url || '');
function art(item, cls) {
  const box = h('span', { class: cls }, h('span', { class: 'initials', 'aria-hidden': 'true' }, cls.startsWith('poster') ? item.name : initials(item.name)));
  if (usable(item.logo)) box.append(h('img', { src: sized(item.logo, 'w342'), alt: '', loading: 'lazy', onerror: (e) => e.target.remove() }));
  return box;
}

// ---- state -------------------------------------------------------------
const app = $('#app');
let canConvert = false, who, provider, tab = 'live', group = '', items = [], shown = [], current = null, player = null, cleanup = () => {};
const favs = () => store.get('favs.' + who.id, []);
const resume = () => store.get('resume.' + who.id, {});
function toggleFav(item) {
  const all = favs(), i = all.indexOf(item.key);
  i < 0 ? all.push(item.key) : all.splice(i, 1);
  store.set('favs.' + who.id, all);
  return i < 0;
}
function watched(item) {
  if (who?.recent) store.set('recent.' + who.id, [item.key, ...store.get('recent.' + who.id, []).filter((k) => k !== item.key)].slice(0, 60));
}
function favButton(item, after) {
  const on = favs().includes(item.key);
  return h('button', { class: 'fav', type: 'button', 'aria-pressed': String(on), 'aria-label': `Keep ${item.name} in My List`, title: 'My List',
    onclick: (e) => { e.stopPropagation(); const now = toggleFav(item); e.currentTarget.setAttribute('aria-pressed', String(now)); toast(now ? 'Added to My List' : 'Removed from My List'); after?.(); } }, '★');
}

// ---- dialogs ---------------------------------------------------------------
function sheet(title, ...body) {
  const dlg = h('dialog', { class: 'small', 'aria-label': title }, h('div', { class: 'sheet-head' }, h('h2', {}, title), h('button', { class: 'quiet', type: 'button', onclick: () => dlg.close() }, 'Close')), h('div', { class: 'sheet-body' }, body));
  dlg.addEventListener('close', () => dlg.remove());
  app.append(dlg); dlg.showModal();
  return dlg;
}
/** Asks for a line of text. The check may return a message to show, or null to finish. */
function ask(title, props, check) {
  const input = h('input', { 'aria-label': title, autocomplete: 'off', required: true, ...props }), msg = h('p', { class: 'form-error', role: 'alert' });
  const dlg = sheet(title, h('form', { onsubmit: async (e) => {
    e.preventDefault();
    const again = await check(input.value.trim());
    if (again == null) return dlg.close();
    msg.textContent = again; input.value = ''; input.focus();
  } }, input, msg, h('button', { class: 'primary', type: 'submit' }, 'OK')));
  input.focus();
}
const CODE = { type: 'password', inputMode: 'numeric', pattern: '[0-9]{4}', maxLength: 4, title: '4 digits' };
/** Runs the action, asking for the code first if the profile has one. */
function guard(p, title, ok) {
  if (!p.hash) return ok();
  ask(title, CODE, async (code) => { const bad = await tryCode(p, code); if (!bad) setTimeout(ok); return bad; });
}
const guardSettings = (ok) => who.askSettings ? guard(who, 'Code to change settings', ok) : ok();
function chooseCode(ok) {
  let first;
  ask('Choose a 4 digit code', CODE, async (code) => {
    if (!first) { first = code; return 'Enter it once more.'; }
    if (first !== code) { first = null; return 'Those did not match. Choose a code.'; }
    await ok(code); return null;
  });
}

// ---- who is watching -----------------------------------------------------
const brand = () => h('h1', { class: 'brand' }, h('img', { src: '/icon.svg', alt: '' }), 'Tidecast');
function page(...kids) { leave(); app.className = 'welcome'; app.replaceChildren(h('main', {}, brand(), kids)); }
function whoScreen() {
  provider = null; who = null;
  const all = people();
  const add = () => ask('Name for the new profile', { maxLength: 40 }, (name) => { if (!name) return 'Enter a name.'; const p = newProfile(name); saveProfile(p); setTimeout(() => pick(p)); });
  page(h('h2', { class: 'who' }, all.length ? 'Who is watching?' : 'Welcome'), h('ul', { class: 'faces' }, all.map((p) => h('li', {},
    h('button', { class: 'pick', type: 'button', onclick: () => pick(p) }, face(p), h('span', {}, p.name + (p.hash && p.askOpen ? '  🔒' : ''))),
    h('button', { class: 'quiet', type: 'button', 'aria-label': 'Delete ' + p.name, onclick: () => guard(p, 'Code for ' + p.name, () => remove(p)) }, 'Delete'))),
    h('li', {}, h('button', { class: 'pick', type: 'button', onclick: add }, h('span', { class: 'face plus', 'aria-hidden': 'true' }, '+'), h('span', {}, 'Add profile')))));
  app.classList.add('choosing');
}
/** The square sign of a profile. The same person always has the same colour. */
const FACES = ['#e4572e', '#2e86ab', '#3fa34d', '#9b5de5', '#c98f00', '#d6336c', '#12908e'];
function face(p) {
  const el = h('span', { class: 'face', 'aria-hidden': 'true' }, ([...p.name][0] || '?').toUpperCase());
  el.style.background = FACES[[...p.id].reduce((a, c) => a + c.charCodeAt(0), 0) % FACES.length];
  return el;
}
async function remove(p) {
  if (!confirm(`Delete the profile "${p.name}", with its favourites, history and settings? Sources that no other profile uses are deleted too.`)) return;
  await deleteProfile(p);
  whoScreen();
}
const pick = (p) => p.askOpen ? guard(p, 'Code for ' + p.name, () => openWho(p)) : openWho(p);

async function openWho(p, start = p.open) {
  const have = provider?.on || [];
  who = p; provider = null;
  store.set('last', p.id);
  if (!p.sources.length) return sourceScreen();
  page(h('p', { class: 'loading' }, `Opening ${p.name}…`));
  try { provider = await Library.open(p, have); } catch (e) {
    if (who !== p) return;
    return page(h('h2', {}, 'Could not open ' + p.name), h('p', { class: 'form-error' }, e.message), h('button', { class: 'primary', type: 'button', onclick: () => openWho(p) }, 'Try again'),
      h('button', { class: 'quiet', type: 'button', onclick: () => guardSettings(settings) }, 'Settings'), h('button', { class: 'quiet', type: 'button', onclick: whoScreen }, 'Other profiles'));
  }
  if (who === p) enter(start);
}

// ---- adding a source --------------------------------------------------------
function sourceScreen() {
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
  const submit = h('button', { class: 'primary', type: 'submit' }, 'Add source');
  const use = (id) => { who.sources.push(id); who.current = id; saveProfile(who); openWho(who); };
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
      await (p.type === 'xtream' ? new Xtream(p) : new Playlist(p, text)).connect();
      if (type === 'file') await files('readwrite', (s) => s.put(text, p.id));
      const taken = sources().map((s) => s.name), base = p.name;
      for (let n = 2; taken.includes(p.name); n++) p.name = `${base} ${n}`;
      saveSource(p);
      use(p.id);
    } catch (err) { msg.textContent = err.message; submit.disabled = false; submit.textContent = 'Add source'; }
  } },
    h('fieldset', { class: 'choices' }, h('legend', {}, 'What do you want to add?'), choice('xtream', 'Login'), choice('url', 'Link'), choice('file', 'File'), choice('tuner', 'TV tuner'), choice('stream', 'One channel')),
    fields, msg, submit,
    h('p', { class: 'hint' }, 'Tidecast has no channels of its own. Logins are saved unencrypted in this browser, on this PC.'));
  draw();
  // Sources of other profiles. If only profiles with a code have it, one of those codes is needed.
  const others = sources().filter((s) => !who.sources.includes(s.id)).map((s) => {
    const owners = people().filter((p) => p.sources.includes(s.id)), from = owners.find((p) => !p.hash) || owners[0];
    return from && h('li', {}, h('button', { class: 'profile', type: 'button', onclick: () => guard(from, 'Code for ' + from.name, () => use(s.id)) }, h('strong', {}, s.name), h('small', {}, 'From ' + from.name + (from.hash ? '  🔒' : ''))));
  }).filter(Boolean);
  const back = who.sources.length ? () => openWho(who) : whoScreen;
  page(h('h2', {}, 'Add a source for ' + who.name), others.length ? h('ul', { class: 'profiles' }, others) : null, form, h('button', { class: 'quiet', type: 'button', onclick: back }, 'Back'));
}

// ---- main shell ----------------------------------------------------------
const TABS = { home: 'Home', live: 'Live TV', movies: 'Movies', series: 'Series', favs: 'My List' };
const shows = (k) => !(k in { movies: 1, series: 1 }) || who[k];
const kinds = () => ['live', 'movies', 'series'].filter(shows);
const ICON = {
  gear: '<svg viewBox="0 0 24 24" width="20" height="20" aria-hidden="true"><path fill="currentColor" d="M19.14,12.94c0.04-0.3,0.06-0.61,0.06-0.94c0-0.32-0.02-0.64-0.07-0.94l2.03-1.58c0.18-0.14,0.23-0.41,0.12-0.61l-1.92-3.32c-0.12-0.22-0.37-0.29-0.59-0.22l-2.39,0.96c-0.5-0.38-1.03-0.7-1.62-0.94L14.4,2.81c-0.04-0.24-0.24-0.41-0.48-0.41h-3.84c-0.24,0-0.43,0.17-0.47,0.41L9.25,5.35C8.66,5.59,8.12,5.92,7.63,6.29L5.24,5.33c-0.22-0.08-0.47,0-0.59,0.22L2.74,8.87C2.62,9.08,2.66,9.34,2.86,9.48l2.03,1.58C4.84,11.36,4.8,11.69,4.8,12s0.02,0.64,0.07,0.94l-2.03,1.58c-0.18,0.14-0.23,0.41-0.12,0.61l1.92,3.32c0.12,0.22,0.37,0.29,0.59,0.22l2.39-0.96c0.5,0.38,1.03,0.7,1.62,0.94l0.36,2.54c0.05,0.24,0.24,0.41,0.48,0.41h3.84c0.24,0,0.44-0.17,0.47-0.41l0.36-2.54c0.59-0.24,1.13-0.56,1.62-0.94l2.39,0.96c0.22,0.08,0.47,0,0.59-0.22l1.92-3.32c0.12-0.22,0.07-0.47-0.12-0.61L19.14,12.94z M12,15.6c-1.98,0-3.6-1.62-3.6-3.6s1.62-3.6,3.6-3.6s3.6,1.62,3.6,3.6S13.98,15.6,12,15.6z"/></svg>',
  play: '<svg viewBox="0 0 24 24" width="22" height="22" aria-hidden="true"><path fill="currentColor" d="M8 5v14l11-7z"/></svg>',
  left: '<svg viewBox="0 0 24 24" width="26" height="26" aria-hidden="true"><path fill="none" stroke="currentColor" stroke-width="2.5" stroke-linecap="round" stroke-linejoin="round" d="M15 5l-7 7 7 7"/></svg>',
  right: '<svg viewBox="0 0 24 24" width="26" height="26" aria-hidden="true"><path fill="none" stroke="currentColor" stroke-width="2.5" stroke-linecap="round" stroke-linejoin="round" d="M9 5l7 7-7 7"/></svg>',
};
const icon = (name) => { const s = h('span', { class: 'icon' }); s.innerHTML = ICON[name]; return s; };
function enter(start) {
  app.className = 'shell';
  app.replaceChildren(
    h('header', {},
      h('span', { class: 'brand' }, h('img', { src: '/icon.svg', alt: 'Tidecast' })),
      h('nav', { 'aria-label': 'Sections' }, Object.entries(TABS).filter(([k]) => shows(k)).map(([k, label]) => h('button', { type: 'button', 'data-tab': k, onclick: () => openTab(k) }, label))),
      h('input', { id: 'search', type: 'search', placeholder: 'Search everything', 'aria-label': 'Search channels, movies and series', oninput: (e) => { clearTimeout(searchTimer); searchTimer = setTimeout(() => searchAll(e.target.value), 200); } }),
      h('button', { id: 'source', class: 'quiet', type: 'button', title: 'Sources', onclick: sourceMenu }, provider.title),
      h('button', { class: 'quiet', type: 'button', title: 'Settings', 'aria-label': 'Settings', onclick: () => guardSettings(settings) }, icon('gear')),
      h('button', { class: 'me', type: 'button', title: 'Switch profile', 'aria-label': `Switch profile, now ${who.name}`, onclick: whoScreen }, face(who))),
    h('div', { id: 'view', onscroll: (e) => { if (e.target.id === 'view') $('header').toggleAttribute('data-over', e.target.scrollTop > 40); } }));
  problem();
  openTab(shows(start) ? start : 'home');
}
function problem() { if (provider?.problem) toast(provider.problem); if (provider) provider.problem = ''; }
function sourceMenu() {
  const go = (label, fn, on) => h('li', {}, h('button', { class: 'profile', type: 'button', onclick: () => { dlg.close(); fn(); } }, h('strong', {}, (on ? '✓ ' : '') + label)));
  const pickSource = (change) => () => { Object.assign(who, change); saveProfile(who); openWho(who, tab); };
  const mine = sources().filter((s) => who.sources.includes(s.id)), many = mine.length > 1;
  const dlg = sheet('Sources', h('ul', { class: 'profiles' },
    many && mine.map((s) => go(s.name, pickSource({ merge: false, current: s.id }), !who.merge && provider.on[0].p.id === s.id)),
    many && go('All sources, merged', pickSource({ merge: true }), who.merge),
    go('Refresh lists now', () => refresh(true)),
    go('Add a source', () => guardSettings(sourceScreen))));
}

// ---- settings ----------------------------------------------------------------
function settings() {
  const p = who, body = h('div', { class: 'settings' });
  let changed = false;
  const keep = () => { saveProfile(p); changed = true; draw(); };
  const row = (label, ...right) => h('div', { class: 'set' }, h('span', {}, label), right);
  const button = (label, fn) => h('button', { class: 'quiet', type: 'button', onclick: fn }, label);
  const toggle = (label, k) => h('label', { class: 'set' }, h('span', {}, label), h('input', { type: 'checkbox', checked: p[k], onchange: (e) => { p[k] = e.target.checked; if (!shows(p.open)) p.open = 'home'; keep(); } }));
  const select = (label, value, options, fn) => h('label', { class: 'set' }, h('span', {}, label), h('select', { onchange: (e) => fn(e.target.value) }, options.map(([v, t]) => h('option', { value: String(v), selected: String(v) === String(value) }, t))));
  const draw = () => {
    const at = dlg?.scrollTop;
    body.replaceChildren(
      h('h3', {}, 'Sources'),
      ...sources().filter((s) => p.sources.includes(s.id)).map((s) => row(s.name, button('Hide categories', () => categories(s, () => { changed = true; })),
        button('Rename', () => ask('Name of this source', { value: s.name, maxLength: 60 }, (name) => { if (!name) return 'Enter a name.'; saveSource({ ...s, name }); keep(); })),
        button('Remove', async () => { if (confirm(`Remove "${s.name}" from ${p.name}, with its favourites here?`)) { await removeSource(p, s.id); keep(); } }))),
      row('', button('Add a source', () => { changed = false; dlg.close(); sourceScreen(); })),
      toggle('Merge sources into one list', 'merge'),
      row('Your order and pins of categories', button('Reset', () => { if (confirm('Remove all pins and your own order of categories?')) { store.drop('pins.' + p.id); store.drop('order.' + p.id); changed = true; toast('Done.'); } })),
      h('h3', {}, 'Watching'),
      toggle('Keep a history, for Continue watching', 'recent'),
      row('', button('Clear recently watched', () => { if (confirm('Clear the recently watched list of ' + p.name + '?')) { store.drop('recent.' + p.id); changed = true; toast('Cleared.'); } })),
      toggle('Show Movies', 'movies'), toggle('Show Series', 'series'),
      select('Start with', p.open, Object.entries(TABS).filter(([k]) => shows(k)), (v) => { p.open = v; keep(); }),
      toggle('Sort lists A to Z', 'sort'), toggle('Play the next episode automatically', 'next'),
      select('Theme', store.get('theme', 'black'), THEMES, (v) => { store.set('theme', v); dress(); }),
      select('Refresh lists', store.get('refreshHours', 6), [[3, 'Every 3 hours'], [6, 'Every 6 hours'], [12, 'Every 12 hours'], [24, 'Every 24 hours'], [0, 'Only when asked']], (v) => store.set('refreshHours', Number(v))),
      h('h3', {}, 'Profile and code'),
      row('Name: ' + p.name, button('Change', () => ask('Name of this profile', { value: p.name, maxLength: 40 }, (name) => { if (!name) return 'Enter a name.'; p.name = name; keep(); }))),
      row('Code: ' + (p.hash ? 'on' : 'none'), button(p.hash ? 'Change' : 'Set a code', () => chooseCode(async (code) => { if (!p.hash) p.askOpen = true; await setCode(p, code); keep(); })),
        p.hash && button('Remove', () => guard(p, 'Enter the current code', async () => { await setCode(p, null); keep(); }))),
      ...(p.hash ? [toggle('Ask for the code to open this profile', 'askOpen'), toggle('Ask for the code to change its settings and sources', 'askSettings')] : []),
      toggle('Open this profile without asking who is watching', 'auto'),
      h('p', { class: 'hint' }, 'Codes keep children out, not experts: someone who knows browsers well can get around them on a PC. A lost code cannot be looked up.'));
    if (dlg) dlg.scrollTop = at;
  };
  let dlg;
  draw();
  dlg = sheet('Settings for ' + p.name, body);
  dlg.addEventListener('close', () => { if (changed) openWho(p, provider ? tab : p.open); });
}
/** Ticked categories are shown, the others are hidden from this profile. */
async function categories(s, after) {
  const p = who, KIND = { live: 'Channels', movies: 'Movies', series: 'Series' }, body = h('div', {}, h('p', { class: 'hint' }, 'Loading categories…'));
  sheet('Categories in ' + s.name, body);
  try {
    const src = provider?.on.find((x) => x.p.id === s.id) || await openSource(s);
    const groups = {};
    for (const k in KIND) groups[k] = [...new Set((await src.load(k)).map((i) => i.group))];
    const hidden = new Set(store.get('hidden.' + p.id, [])), save = () => { store.set('hidden.' + p.id, [...hidden]); after(); };
    const id = (k, g) => `${s.id}|${k}|${g}`;
    const draw = () => body.replaceChildren(h('p', { class: 'hint' }, 'Untick what ' + p.name + ' should not see.'), ...Object.keys(KIND).filter((k) => groups[k].length).map((k) => {
      const any = groups[k].some((g) => !hidden.has(id(k, g)));
      return h('fieldset', { class: 'cats' }, h('legend', {}, KIND[k], h('button', { class: 'quiet', type: 'button', onclick: () => { for (const g of groups[k]) any ? hidden.add(id(k, g)) : hidden.delete(id(k, g)); save(); draw(); } }, any ? 'Hide all' : 'Show all')),
        groups[k].map((g) => h('label', {}, h('input', { type: 'checkbox', checked: !hidden.has(id(k, g)), onchange: (e) => { e.target.checked ? hidden.delete(id(k, g)) : hidden.add(id(k, g)); save(); } }), h('span', {}, g))));
    }));
    draw();
  } catch (e) { body.replaceChildren(h('p', { class: 'form-error' }, e.message)); }
}

// ---- refreshing ------------------------------------------------------------
const refreshEvery = () => store.get('refreshHours', 6) * 3600e3;
let refreshing = false, notBefore = 0;
async function refresh(manual) {
  if (refreshing || !provider) return;
  refreshing = true;
  const src = provider, button = $('#source');
  button.textContent = 'Refreshing…';
  try {
    await src.refresh();
    if (src !== provider) return;
    await showFresh(manual);
    problem();
    if (manual) toast('Lists are up to date.');
  } catch (e) {
    if (src !== provider) return;
    notBefore = Date.now() + 15 * 60e3; // keep the old lists, try again later
    if (manual) toast('Could not refresh. ' + e.message);
  } finally { refreshing = false; button.textContent = src.title; }
}
/** Swaps the new lists in without stopping what is playing or losing the user's place. */
async function showFresh(manual) {
  const list = $('.channels') || $('.posters');
  if (tab === 'search') return; // the next search uses the new lists
  if (!list) { if (!$('dialog') && (manual || !$('.rail'))) await openTab(tab); return; }
  if (tab !== 'live' && !manual && list.scrollTop > 0) return; // shown the next time this section opens
  const fresh = await provider.load(tab), at = list.scrollTop, side = $('.groups').scrollTop;
  if (!list.isConnected || !fresh.length) return;
  if (moving) return; // shown the next time this section opens
  items = fresh;
  if (group && !items.some((i) => i.group === group)) group = '';
  $('.groups').replaceWith(groupList());
  $('.groups').scrollTop = side;
  filter();
  if (tab === 'live') list.scrollTop = at;
}
setInterval(() => { if (provider && refreshEvery() && Date.now() > notBefore && Date.now() - provider.freshAt > refreshEvery()) refresh(false); }, 60e3);

let searchTimer, loadId = 0;
let saveNow = () => {}; // keeps the place in what is playing when its window is taken away
function leave() { saveNow(); saveNow = () => {}; cleanup(); cleanup = () => {}; player?.stop(); player = null; current = null; $('dialog')?.remove(); $('.menu')?.remove(); }

async function openTab(name, then = {}) {
  leave();
  tab = name; group = then.group || ''; $('#search').value = '';
  for (const b of document.querySelectorAll('[data-tab]')) b.toggleAttribute('data-on', b.dataset.tab === name);
  const id = ++loadId, view = $('#view');
  view.scrollTop = 0; view.className = ''; $('header').removeAttribute('data-over'); view.replaceChildren(h('p', { class: 'loading' }, `Loading ${TABS[name]}…`));
  try {
    if (name === 'home' || name === 'favs') { await rowsView(view, id); return; }
    items = await provider.load(name);
    if (id !== loadId || !provider) return;
    if (!items.length) return view.replaceChildren(h('p', { class: 'empty' }, `There are no ${name === 'live' ? 'live channels' : name} here.`));
    if (name === 'live') liveView(view, then.tune); else if (then.browse) gridView(view); else await rowsView(view, id);
    // Have the other lists ready before they are asked for. A failure is retried when the tab opens.
    if (name === 'live') { const p = provider; (who.movies ? p.load('movies') : Promise.resolve()).catch(() => {}).then(() => who?.series && p.load('series')).catch(() => {}); }
  } catch (e) {
    if (id === loadId) view.replaceChildren(h('div', { class: 'empty' }, h('p', {}, e.message), h('button', { class: 'primary', type: 'button', onclick: () => openTab(name) }, 'Try again')));
  }
}

// ---- rows ------------------------------------------------------------------
const progress = (i) => {
  const key = i.kind === 'series' ? store.get('last.' + who.id, {})[i.key] : i.key, at = resume()[key] || 0, len = store.get('length.' + who.id, {})[key];
  return !at ? 0 : len ? Math.min(1, at / len) : 0.05;
};
function tile(item, after) {
  const live = item.kind === 'live', p = live ? 0 : progress(item), bar = h('i', {});
  bar.style.width = p * 100 + '%';
  return h('div', { class: 'tile' + (live ? ' wide' : ''), 'data-key': item.key },
    h('button', { class: 'open', type: 'button', title: item.name, onclick: () => live ? openTab('live', { tune: item }) : details(item, after) }, art(item, live ? 'poster channel' : 'poster'), p ? h('span', { class: 'seen' }, bar) : null, h('span', { class: 'name' }, item.name)),
    favButton(item, after));
}
const RAIL = 30;
/** One row that scrolls sideways. Its cards are made when it comes near the screen. */
function rail(title, all, { more, after } = {}) {
  const strip = h('div', { class: 'strip' });
  const slide = (by) => strip.scrollBy({ left: by * strip.clientWidth * 0.85, behavior: matchMedia('(prefers-reduced-motion:reduce)').matches ? 'auto' : 'smooth' });
  const back = h('button', { class: 'slide back', type: 'button', tabindex: '-1', 'aria-hidden': 'true', onclick: () => slide(-1) }, icon('left')), on = h('button', { class: 'slide on', type: 'button', tabindex: '-1', 'aria-hidden': 'true', onclick: () => slide(1) }, icon('right'));
  const edges = () => { back.hidden = strip.scrollLeft < 8; on.hidden = strip.scrollLeft > strip.scrollWidth - strip.clientWidth - 8; };
  let count = 0;
  const add = () => strip.append(...all.slice(count, count += RAIL).map((i) => tile(i, after)));
  // Without a "See all", the row itself goes on to the end.
  strip.addEventListener('scroll', () => { if (!more && count < all.length && strip.scrollLeft > strip.scrollWidth - strip.clientWidth * 2) add(); edges(); }, { passive: true });
  const el = h('section', { class: 'rail' + (all[0].kind === 'live' ? ' channels-rail' : ''), 'aria-label': title },
    h('h2', {}, more ? h('button', { type: 'button', onclick: more }, title, h('small', {}, `See all ${all.length.toLocaleString()}`)) : title), h('div', { class: 'track' }, back, strip, on));
  el.fill = () => {
    add();
    if (more && all.length > RAIL) strip.append(h('div', { class: 'tile' + (all[0].kind === 'live' ? ' wide' : '') }, h('button', { class: 'open all', type: 'button', onclick: more }, h('span', { class: 'poster' + (all[0].kind === 'live' ? ' channel' : '') }, 'See all'))));
    edges();
  };
  return el;
}
const byGroup = (list) => { const m = new Map(); for (const i of list) (m.get(i.group) || m.set(i.group, []).get(i.group)).push(i); return m; };
function ordered(kind, names) {
  const all = (what) => store.get(what + who.id, {})[kind] || [], pins = all('pins.').filter((g) => names.includes(g)), at = new Map([...pins, ...all('order.').filter((g) => !pins.includes(g))].map((g, i) => [g, i]));
  return [...names].sort((a, b) => (at.get(a) ?? 1e9) - (at.get(b) ?? 1e9));
}

async function rowsView(view, id) {
  const here = tab, home = here === 'home', mine = here === 'favs', need = home || mine ? kinds() : [here];
  const lists = {};
  let trouble;
  await Promise.all(need.map(async (k) => { try { lists[k] = await provider.load(k); } catch (e) { trouble = e; } }));
  if (id !== loadId || !provider) return;
  if (!Object.keys(lists).length) throw trouble;
  const watcher = new IntersectionObserver((es) => { for (const e of es) if (e.isIntersecting) { watcher.unobserve(e.target); e.target.fill(); } }, { root: view, rootMargin: '500px' });
  const everything = need.flatMap((k) => lists[k] || []);
  const own = h('div', {}), rest = h('div', {}), top = h('div', { class: 'hero' });
  const personal = () => {
    const at = new Map(everything.map((i) => [i.key, i])), seen = (who.recent ? store.get('recent.' + who.id, []) : []).map((k) => at.get(k)).filter(Boolean), kept = favs().map((k) => at.get(k)).filter(Boolean).reverse();
    const live = (i) => i.kind === 'live', going = seen.filter((i) => !live(i) && (progress(i) || i.kind === 'series')), after = () => redraw();
    const rows = mine ? [['Channels', kept.filter(live)], ['Movies', kept.filter((i) => i.kind === 'movies')], ['Series', kept.filter((i) => i.kind === 'series')], ['Recent channels', seen.filter(live)], ['Recently watched', seen.filter((i) => !live(i))]]
      : [['Continue watching', going], ...(home ? [['Recent channels', seen.filter(live)], ['Favourite channels', kept.filter(live)]] : []), ['My List', kept.filter((i) => !live(i))]];
    return rows.filter(([, l]) => l.length).map(([t, l]) => rail(t, l, { after }));
  };
  const redraw = () => { if (id !== loadId) return; const y = view.scrollTop, r = personal(); own.replaceChildren(...r); for (const x of r) x.fill(); view.scrollTop = y; if (mine && !r.length) nothing(); };
  const nothing = () => view.replaceChildren(h('p', { class: 'empty' }, 'Nothing here yet. Press ★ on a channel, movie or series to keep it here.'));
  const rows = [];
  let featured;
  if (!mine) for (const k of home ? ['movies', 'series', 'live'].filter((x) => lists[x]) : [here]) {
    const groups = byGroup(lists[k]), names = ordered(k, [...groups.keys()]);
    featured ??= k === 'live' ? null : lists[k].length && groups.get(names[0])[0];
    const open = (g) => () => openTab(k, { group: g, browse: true });
    if (!home) rows.push(h('div', { class: 'chips' }, h('button', { type: 'button', onclick: open('') }, 'All categories'), names.map((g) => h('button', { type: 'button', onclick: open(g) }, g))));
    for (const g of home ? names.slice(0, 4) : names) rows.push(rail(home ? `${TABS[k]}: ${g}` : g, groups.get(g), { more: open(g), after: () => redraw() }));
  }
  view.className = mine ? 'rows-view plain' : 'rows-view'; view.scrollTop = 0;
  view.replaceChildren(...(mine ? [h('h1', {}, 'My List')] : featured ? [top] : [h('div', { class: 'gap' })]), own, rest);
  const first = personal();
  own.append(...first); for (const r of first) r.fill();
  if (mine && !first.length) return nothing();
  if (!mine && !first.length && !rows.length) return view.replaceChildren(h('p', { class: 'empty' }, trouble ? trouble.message : 'There is nothing here.'));
  rest.append(...rows); for (const r of rows) if (r.fill) watcher.observe(r);
  cleanup = () => watcher.disconnect();
  if (featured) hero(top, featured, redraw);
}
/** The large title at the top. Its picture and story arrive a moment later. */
async function hero(box, item, after) {
  const words = h('div', { class: 'words' }, h('h1', {}, item.name)), id = loadId;
  const buttons = h('div', { class: 'buttons' }, h('button', { class: 'play', type: 'button', onclick: () => details(item, after, item.kind === 'movies') }, icon('play'), item.kind === 'series' ? 'Episodes' : 'Play'), h('button', { class: 'glass', type: 'button', onclick: () => details(item, after) }, 'More info'));
  words.append(buttons);
  box.replaceChildren(words);
  let d = {};
  try { d = await provider.details(item); } catch { /* the title alone will do */ }
  if (id !== loadId) return;
  buttons.before(...[d.facts?.length && h('p', { class: 'facts' }, d.facts.join('   ')), d.plot && h('p', { class: 'plot' }, d.plot)].filter(Boolean));
  box.prepend(behind(d, item));
}
/** The picture behind a title. A poster is too small for that, so it stands to the side with its own colours behind it. */
function behind(d, item) {
  const box = h('div', { class: 'behind', 'aria-hidden': 'true' });
  const poster = () => { if (!usable(item.logo)) return; const src = sized(item.logo, 'w500'); box.className = 'behind soft'; box.replaceChildren(h('img', { src, alt: '', onerror: () => box.replaceChildren() }), h('img', { src, alt: '' })); };
  if (usable(d.backdrop)) box.append(h('img', { src: sized(d.backdrop, 'w1280'), alt: '', onerror: poster })); else poster();
  return box;
}

// ---- search, in everything ----------------------------------------------------
let before = 'home';
async function searchAll(text) {
  const q = plain(text).trim(), words = q.split(/\s+/), view = $('#view');
  if (!q) { if (tab === 'search') openTab(before); return; }
  if (tab !== 'search') { before = tab; leave(); tab = 'search'; view.scrollTop = 0; view.className = ''; view.replaceChildren(h('p', { class: 'loading' }, 'Searching…')); for (const b of document.querySelectorAll('[data-tab]')) b.removeAttribute('data-on'); }
  const id = ++loadId, out = [];
  let trouble;
  for (const k of kinds()) {
    try {
      const hits = (await provider.load(k)).filter((i) => words.every((w) => (i.plain ??= plain(i.name)).includes(w)));
      hits.sort((a, b) => b.plain.startsWith(q) - a.plain.startsWith(q)); // names that start with what was typed come first
      if (hits.length) out.push([`${k === 'live' ? 'Channels' : TABS[k]} (${hits.length.toLocaleString()})`, hits]);
    } catch (e) { trouble = e; }
    if (id !== loadId) return;
  }
  view.className = 'rows-view plain';
  if (!out.length) return view.replaceChildren(h('p', { class: 'empty' }, trouble ? trouble.message : 'Nothing matches.'));
  const rows = out.map(([t, l]) => rail(t, l));
  view.replaceChildren(...rows);
  for (const r of rows) r.fill();
  view.scrollTop = 0;
}

// ---- categories: search, pin, hide, reorganise --------------------------------
const THEMES = [['black', 'Black'], ['red', 'Red'], ['midnight', 'Blue'], ['tide', 'Green'], ['purple', 'Purple'], ['gold', 'Gold'], ['contrast', 'High contrast']];
if (!THEMES.some(([id]) => id === store.get('theme', 'black'))) store.set('theme', 'black');
const dress = () => { document.documentElement.dataset.theme = store.get('theme', 'black'); };
dress();
const SORT_ICON = '<svg viewBox="0 0 640 640" width="20" height="20" aria-hidden="true"><path fill="currentColor" d="M320 56L104 288L536 288L320 56zM320 584L536 352L104 352L320 584z"/></svg>';
let groupQuery = '', moving = false;
const canOrder = () => ['live', 'movies', 'series'].includes(tab);
const saved = (what) => store.get(what + who.id, {})[tab] || [];
const save = (what, names) => store.set(what + who.id, { ...store.get(what + who.id, {}), [tab]: names });
/** This profile's pins first, then its own order, then the rest as the source lists them. */
function groupOrder() {
  const info = new Map();
  for (const i of items) {
    const g = info.get(i.group) || info.set(i.group, { name: i.group, n: 0, from: new Set() }).get(i.group);
    g.n++; g.from.add(i.from);
  }
  if (!canOrder()) return [...info.values()];
  const pins = saved('pins.').filter((g) => info.has(g)), at = new Map([...pins, ...saved('order.').filter((g) => !pins.includes(g))].map((g, i) => [g, i]));
  return [...info.values()].map((g) => ({ ...g, pinned: pins.includes(g.name) })).sort((a, b) => (at.get(a.name) ?? 1e9) - (at.get(b.name) ?? 1e9));
}
/** Categories this source does not have keep their place for the sources that do. */
function saveOrder(list) {
  const here = new Set(list.map((g) => g.name)), names = (on) => list.filter((g) => !!g.pinned === on).map((g) => g.name);
  save('order.', [...names(false), ...saved('order.').filter((g) => !here.has(g))]);
  save('pins.', [...names(true), ...saved('pins.').filter((g) => !here.has(g))]);
}
const redrawGroups = () => { const old = $('.groups'), at = old.scrollTop, next = groupList(); old.replaceWith(next); next.scrollTop = at; };

function sidebar() {
  groupQuery = ''; moving = false;
  const button = h('button', { class: 'quiet', type: 'button', onclick: () => {
    moving = !moving; groupQuery = input.value = ''; input.disabled = moving;
    face();
    if (moving) toast('Drag categories to move them, or use Alt with the Up and Down keys.');
    redrawGroups();
  } });
  const face = () => {
    if (moving) button.textContent = 'Done'; else button.innerHTML = SORT_ICON;
    button.title = moving ? '' : 'Reorganise categories';
    button.setAttribute('aria-label', moving ? 'Done' : 'Reorganise categories');
  };
  face();
  const input = h('input', { type: 'search', placeholder: 'Find category', 'aria-label': 'Find a category or source', oninput: () => { groupQuery = input.value; redrawGroups(); } });
  return h('div', { class: 'side' }, h('div', { class: 'side-tools' }, input, canOrder() && button), groupList());
}
function groupList() {
  const words = plain(groupQuery).split(/\s+/).filter(Boolean), all = groupOrder();
  const row = (value, label, n, g) => h('button', { type: 'button', 'data-group': value, 'data-on': value === group, draggable: moving && !!g ? 'true' : null,
    onclick: (e) => {
      if (moving) return;
      group = value;
      for (const b of e.currentTarget.parentNode.children) b.toggleAttribute('data-on', b === e.currentTarget);
      filter();
    },
    oncontextmenu: (e) => { if (!g || !canOrder() || moving) return; e.preventDefault(); groupMenu(e, g); },
    ondragstart: (e) => { e.dataTransfer.setData('text/plain', value); e.dataTransfer.effectAllowed = 'move'; held = value; },
    ondragover: (e) => { if (moving && g && held != null && held !== value) e.preventDefault(); },
    ondrop: (e) => { e.preventDefault(); place(held, value); held = null; },
    onkeydown: (e) => {
      const by = { ArrowUp: -1, ArrowDown: 1 }[e.key];
      if (!moving || !g || !e.altKey || !by) return;
      e.preventDefault();
      const to = all[all.indexOf(g) + by];
      if (to) { place(value, to.name); [...$('.groups').children].find((b) => b.dataset.group === value)?.focus(); }
    },
    title: g && canOrder() && !moving ? 'Right-click to pin or hide' : null }, h('span', {}, (moving && g ? '↕ ' : '') + (g?.pinned ? '📌 ' : '') + label), h('small', {}, n.toLocaleString()));
  let held = null;
  /** Moves one category to where another is. Pinned ones stay together at the top. */
  const place = (from, to) => {
    const a = all.findIndex((g) => g.name === from), b = all.findIndex((g) => g.name === to);
    if (a < 0 || b < 0 || a === b || !!all[a].pinned !== !!all[b].pinned) return;
    all.splice(b, 0, ...all.splice(a, 1));
    saveOrder(all); redrawGroups();
  };
  const show = all.filter((g) => words.every((w) => plain(g.name + ' ' + (provider.merged ? [...g.from].join(' ') : '')).includes(w)));
  return h('div', { class: 'groups', role: 'group', 'aria-label': 'Categories' }, row('', 'Everything', items.length), show.map((g) => row(g.name, g.name, g.n, g)));
}
function groupMenu(e, g) {
  $('.menu')?.remove();
  const near = e.currentTarget.getBoundingClientRect();
  const close = () => { menu.remove(); document.removeEventListener('pointerdown', outside, true); };
  const outside = (x) => { if (!menu.contains(x.target)) close(); };
  const act = (label, fn) => h('button', { type: 'button', role: 'menuitem', onclick: () => { close(); fn(); } }, label);
  const menu = h('div', { class: 'menu', role: 'menu', onkeydown: (x) => {
    if (x.key === 'Escape') { close(); e.target.closest('button')?.focus(); }
    if (x.key === 'ArrowDown' || x.key === 'ArrowUp') { x.preventDefault(); (document.activeElement === menu.firstChild ? menu.lastChild : menu.firstChild).focus(); }
  } }, act(g.pinned ? 'Unpin' : 'Pin to top', () => {
    const pins = saved('pins.').filter((x) => x !== g.name);
    save('pins.', g.pinned ? pins : [g.name, ...pins]);
    redrawGroups();
  }), act('Hide', () => hideGroup(g.name)));
  app.append(menu);
  menu.style.left = Math.min(e.clientX || near.left + 20, innerWidth - menu.offsetWidth - 8) + 'px';
  menu.style.top = Math.min(e.clientY || near.bottom, innerHeight - menu.offsetHeight - 8) + 'px';
  menu.firstChild.focus();
  document.addEventListener('pointerdown', outside, true);
}
function hideGroup(g) {
  guardSettings(() => {
    if (!confirm(`Hide "${g}" for ${who.name}? You can show it again in Settings, under Hide categories.`)) return;
    store.set('hidden.' + who.id, [...new Set([...store.get('hidden.' + who.id, []), ...provider.on.map((p) => `${p.p.id}|${tab}|${g}`)])]);
    openWho(who, tab);
  });
}
let render = () => {};
function filter() {
  shown = items.filter((i) => !group || i.group === group);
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

function liveView(view, first) {
  const { box, p } = stage(); player = p;
  const inner = h('div', { class: 'rows' }), scroller = h('div', { class: 'channels', tabindex: '-1' }, inner);
  const info = h('div', { class: 'now' });
  view.className = 'live';
  view.replaceChildren(sidebar(), scroller, h('section', { class: 'watch', 'aria-label': 'Now playing' }, box, info));

  // Only rows on screen exist, so playlists with 50,000 channels stay fast.
  const paint = () => {
    const from = Math.max(0, Math.floor(scroller.scrollTop / ROW) - 6), to = Math.min(shown.length, from + Math.ceil(scroller.clientHeight / ROW) + 12);
    const focusKey = document.activeElement?.closest?.('.row')?.dataset.key;
    inner.style.height = shown.length * ROW + 'px';
    inner.replaceChildren(...shown.slice(from, to).map((item, n) => {
      const row = h('div', { class: 'row', 'data-key': item.key, 'data-on': item.key === current?.key }, h('button', { class: 'open', type: 'button', onclick: () => tune(item) }, art(item, 'logo'), h('span', {}, item.name, provider.merged && h('small', {}, item.from))), favButton(item));
      row.style.top = (from + n) * ROW + 'px';
      return row;
    }));
    if (!shown.length) inner.replaceChildren(h('p', { class: 'empty' }, 'No channels match.'));
    if (focusKey) [...inner.children].find((r) => r.dataset.key === focusKey)?.firstChild.focus({ preventScroll: true });
  };
  render = () => { scroller.scrollTop = 0; paint(); };
  let raf; scroller.onscroll = () => { cancelAnimationFrame(raf); raf = requestAnimationFrame(paint); };
  const ro = new ResizeObserver(paint); ro.observe(scroller);

  let guideTimer, seen;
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
    clearTimeout(seen); seen = setTimeout(() => { if (current === item && box.dataset.state === 'playing') watched(item); }, 10000);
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
  cleanup = () => { clearTimeout(guideTimer); clearTimeout(seen); ro.disconnect(); document.removeEventListener('keydown', keys); };
  filter();
  const at = first ? shown.findIndex((x) => x.key === first.key) : -1;
  if (at >= 0) { scroller.scrollTop = at * ROW - scroller.clientHeight / 2; tune(shown[at]); }
}

// ---- one category as a grid -----------------------------------------------
function gridView(view) {
  const grid = h('div', { class: 'grid' }), more = h('div', { class: 'more' }), pane = h('div', { class: 'posters' }, grid, more);
  let count = 0;
  const add = () => grid.append(...shown.slice(count, count += 60).map((i) => tile(i)));
  const io = new IntersectionObserver((e) => { if (e[0].isIntersecting && count < shown.length) { add(); io.unobserve(more); io.observe(more); } }, { root: pane, rootMargin: '600px' });
  render = () => { count = 0; pane.scrollTop = 0; grid.replaceChildren(); add(); io.unobserve(more); io.observe(more); };
  view.className = 'library';
  view.replaceChildren(sidebar(), pane);
  cleanup = () => io.disconnect();
  if (group && !items.some((i) => i.group === group)) group = '';
  filter();
  $('.groups [data-on]')?.scrollIntoView({ block: 'nearest' });
}

function details(item, after, playNow) {
  const body = h('div', { class: 'sheet-body' }, h('p', { class: 'hint' }, 'Loading…'));
  const dlg = h('dialog', { 'aria-label': item.name });
  let save = () => {}, saver;
  saveNow = () => { save(); clearInterval(saver); };
  dlg.addEventListener('close', () => { save(); clearInterval(saver); player?.stop(); player = null; dlg.remove(); after?.(); });
  dlg.classList.add('title-sheet');
  dlg.append(h('div', { class: 'sheet-head' }, favButton(item), h('button', { class: 'quiet', type: 'button', 'aria-label': 'Close', onclick: () => dlg.close() }, '✕')), body);
  app.append(dlg); dlg.showModal();

  const watch = (it, queue = []) => {
    save(); clearInterval(saver); player?.stop();
    let counted = false;
    const { box, video, p } = stage(); player = p;
    const live = it.kind === 'live', at = resume()[it.key] || 0;
    save = () => {
      if (!counted && player === p && box.dataset.state === 'playing' && p.position >= 5) { counted = true; watched(item); }
      if (live || player !== p || p.position < 10) return;
      const all = resume(), done = video.duration && isFinite(video.duration) && p.position > video.duration * 0.95;
      delete all[it.key];
      if (!done) {
        all[it.key] = Math.floor(p.position);
        if (isFinite(video.duration) && video.duration > p.position) store.set('length.' + who.id, Object.fromEntries(Object.entries({ ...store.get('length.' + who.id, {}), [it.key]: Math.floor(video.duration) }).slice(-300)));
      }
      if (item.kind === 'series') store.set('last.' + who.id, { ...store.get('last.' + who.id, {}), [item.key]: (done && queue[queue.indexOf(it) + 1] || it).key }); // the episode to go on with
      store.set('resume.' + who.id, Object.fromEntries(Object.entries(all).slice(-300)));
    };
    saver = setInterval(save, 10000);
    const next = queue[queue.indexOf(it) + 1];
    video.onended = () => { if (live) return; save(); if (next && who.next) watch(next, queue); };
    dlg.classList.add('watching'); dlg.scrollTop = 0;
    body.replaceChildren(box, h('div', { class: 'title' }, h('h3', {}, it.show ? `${it.show}, S${it.season} E${it.number}: ${it.name}` : it.name), fixButton(p) || '',
      next && h('button', { class: 'quiet', type: 'button', onclick: () => watch(next, queue) }, 'Next episode'),
      !live && h('button', { class: 'quiet', type: 'button', onclick: () => { save(); clearInterval(saver); p.stop(); player = null; info(); } }, 'Back to details')));
    p.play(provider.sources(it), { live, start: at });
  };
  const info = async () => {
    let d = { plot: item.plot || '', facts: [] };
    try { d = await provider.details(item); } catch (e) { if (item.kind === 'series') return body.replaceChildren(h('p', { class: 'empty' }, e.message)); }
    if (!dlg.open) return;
    dlg.classList.remove('watching');
    const seen = resume(), eps = [...(d.episodes || [])].sort((a, b) => a.season - b.season || a.number - b.number);
    const last = eps.find((e) => e.key === store.get('last.' + who.id, {})[item.key]), next = item.kind === 'series' ? last || eps[0] : item, at = next && seen[next.key];
    const label = item.kind === 'series' ? (next ? `${at ? 'Resume' : 'Play'} S${next.season} E${next.number}` : '') : at ? `Resume at ${clock(at)}` : 'Play';
    const start = (it, over) => { if (over) { const all = resume(); delete all[it.key]; store.set('resume.' + who.id, all); } watch(it, eps); };
    body.replaceChildren(h('div', { class: 'top' }, behind(d, item), h('div', { class: 'words' }, h('h2', {}, item.name), d.facts?.length ? h('p', { class: 'facts' }, d.facts.join('   ')) : null,
      h('div', { class: 'buttons' }, next && h('button', { class: 'play', type: 'button', onclick: () => start(next) }, icon('play'), label), at ? h('button', { class: 'glass', type: 'button', onclick: () => start(next, true) }, 'Start over') : null))),
    h('div', { class: 'story' }, d.plot && h('p', {}, d.plot), d.cast && h('p', { class: 'hint' }, 'With ' + d.cast)));
    if (item.kind !== 'series') return;
    if (!eps.length) return body.append(h('p', { class: 'empty' }, 'No episodes listed.'));
    const seasons = [...new Set(eps.map((e) => e.season))], listing = h('ol', { class: 'episodes' });
    const draw = (s) => {
      for (const b of bar.children) b.toggleAttribute('data-on', b.dataset.season === String(s));
      listing.replaceChildren(...eps.filter((e) => e.season === s).map((e) => {
        const p = progress(e), line = h('i', {});
        line.style.width = p * 100 + '%';
        return h('li', {}, h('button', { type: 'button', onclick: () => watch(e, eps) }, h('b', {}, String(e.number)), h('span', { class: 'still' }, art(e, 'shot'), p ? h('span', { class: 'seen' }, line) : null), h('span', { class: 'what' }, h('strong', {}, e.name), e.plot && h('small', {}, e.plot))));
      }));
    };
    const bar = h('div', { class: 'chips' }, seasons.map((s) => h('button', { type: 'button', 'data-season': String(s), onclick: () => draw(s) }, s === 0 ? 'Specials' : 'Season ' + s)));
    body.append(bar, listing);
    draw(next.season);
  };
  item.kind === 'live' || playNow ? watch(item) : info();
}

// ---- start ---------------------------------------------------------------
canConvert = await fetch('/status').then((r) => r.json()).then((s) => s.ffmpeg).catch(() => false);
upgrade();
const everyone = people(), last = everyone.length === 1 ? everyone[0] : everyone.find((p) => p.auto && p.id === store.get('last'));
whoScreen();
if (last) pick(last);
