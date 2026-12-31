// Profiles, what each one has saved, and the lists it sees.
import { Xtream, Playlist } from '/provider.js';

export const store = {
  onfull: () => {},
  get(k, d) { try { return JSON.parse(localStorage.getItem('tidecast.' + k)) ?? d; } catch { return d; } },
  set(k, v) { try { localStorage.setItem('tidecast.' + k, JSON.stringify(v)); } catch { store.onfull(); } },
  drop(k) { localStorage.removeItem('tidecast.' + k); },
};
// Uploaded playlists can be too large for localStorage.
export function files(mode, fn) {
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

// ---- sources, shared by all profiles. Saved as "profiles", their name before version 1.3 ----
export const sources = () => store.get('profiles', []);
const put = (all, x) => { const i = all.findIndex((y) => y.id === x.id); i < 0 ? all.push(x) : (all[i] = x); return all; };
export const saveSource = (s) => store.set('profiles', put(sources(), s));

// ---- profiles ----
const DEFAULTS = { salt: '', hash: '', current: '', start: 'live', sources: [], askOpen: true, askSettings: false, auto: false, merge: false, recent: true, movies: true, series: true, next: true, sort: false };
export const people = () => store.get('people', []).map((p) => ({ ...DEFAULTS, ...p,
  // Before version 2 there was no Home, and Live was what everyone started with.
  open: p.open ?? (['movies', 'series', 'favs'].includes(p.start) ? p.start : 'home') }));
export const newProfile = (name) => ({ ...DEFAULTS, open: 'home', sources: [], id: crypto.randomUUID(), name });
export const saveProfile = (p) => store.set('people', put(people(), p));

/** Version 1.2 had no profiles: move its playlists, favourites and positions into a first one. */
export function upgrade() {
  if (store.get('people')) return;
  const all = sources();
  if (!all.length) return;
  const main = { ...newProfile('Main'), sources: all.map((s) => s.id), current: store.get('last', '') };
  const full = (s) => (k) => `${s.id}|${k}`;
  store.set('favs.' + main.id, all.flatMap((s) => store.get('favs.' + s.id, []).map(full(s))));
  store.set('resume.' + main.id, Object.fromEntries(all.flatMap((s) => Object.entries(store.get('resume.' + s.id, {})).map(([k, v]) => [full(s)(k), v]))));
  saveProfile(main);
  store.set('last', main.id);
  for (const s of all) { store.drop('favs.' + s.id); store.drop('resume.' + s.id); }
}

/** Takes a source out of a profile, and deletes it once no profile uses it. */
export async function removeSource(p, id) {
  p.sources = p.sources.filter((x) => x !== id);
  if (p.current === id) p.current = '';
  saveProfile(p);
  const keep = (k) => !k.startsWith(id + '|');
  for (const k of ['favs.', 'hidden.', 'recent.']) store.set(k + p.id, store.get(k + p.id, []).filter(keep));
  for (const k of ['resume.', 'length.', 'last.']) store.set(k + p.id, Object.fromEntries(Object.entries(store.get(k + p.id, {})).filter(([x]) => keep(x))));
  if (people().some((x) => x.sources.includes(id))) return;
  store.set('profiles', sources().filter((s) => s.id !== id));
  await files('readwrite', (s) => s.delete(id)).catch(() => {});
}
export async function deleteProfile(p) {
  for (const id of [...p.sources]) await removeSource(p, id);
  store.set('people', people().filter((x) => x.id !== p.id));
  for (const k of ['favs.', 'hidden.', 'recent.', 'resume.', 'length.', 'last.', 'pin.', 'pins.', 'order.']) store.drop(k + p.id);
}

// ---- codes ----
const hex = (b) => [...new Uint8Array(b)].map((x) => x.toString(16).padStart(2, '0')).join('');
async function digest(code, salt) {
  const e = new TextEncoder(), key = await crypto.subtle.importKey('raw', e.encode(code), 'PBKDF2', false, ['deriveBits']);
  return hex(await crypto.subtle.deriveBits({ name: 'PBKDF2', hash: 'SHA-256', salt: e.encode(salt), iterations: 200000 }, key, 256));
}
export async function setCode(p, code) {
  p.salt = code ? hex(crypto.getRandomValues(new Uint8Array(16))) : '';
  p.hash = code ? await digest(code, p.salt) : '';
}
/** Returns null when the code is right, else what to show. Five wrong codes mean a minute's wait. */
export async function tryCode(p, code) {
  const s = store.get('pin.' + p.id, { tries: 0, wait: 0 }), left = s.wait - Date.now();
  if (left > 0 && left <= 60e3) return `Too many tries. Wait ${Math.ceil(left / 1000)} seconds.`;
  if (await digest(code, p.salt) === p.hash) { store.drop('pin.' + p.id); return null; }
  const locked = s.tries + 1 >= 5;
  store.set('pin.' + p.id, locked ? { tries: 0, wait: Date.now() + 60e3 } : { tries: s.tries + 1, wait: 0 });
  return locked ? 'Too many tries. Wait 60 seconds.' : 'Wrong code. Try again.';
}

// ---- lists ----
export async function openSource(s) {
  const p = s.type === 'xtream' ? new Xtream(s) : new Playlist(s, s.type === 'file' ? await files('readonly', (f) => f.get(s.id)) : undefined);
  p.info = await p.connect();
  return p;
}

/** What the open profile sees: one source, or several merged, without the categories it hides. */
export class Library {
  static async open(who, have = []) {
    let mine = sources().filter((s) => who.sources.includes(s.id));
    if (!mine.length) throw new Error('This profile has no sources yet.');
    if (!who.merge) mine = [mine.find((s) => s.id === who.current) || mine[0]];
    const lib = new Library();
    Object.assign(lib, { who, on: [], off: [], views: {}, problem: '', freshAt: Date.now() });
    await lib.each(mine, async (s) => {
      const old = have.find((p) => p.p.id === s.id);
      if (old) old.p = s;
      return old || openSource(s);
    }, (s, p) => p ? lib.on.push(p) : lib.off.push(s));
    lib.on.sort((a, b) => mine.indexOf(a.p) - mine.indexOf(b.p));
    return lib;
  }
  /** Runs a task on every source at once. Fails only if all of them fail. */
  async each(all, task, done = () => {}) {
    const out = await Promise.allSettled(all.map(task));
    out.forEach((r, i) => {
      done(all[i], r.value);
      if (r.status === 'rejected') this.problem = `${(all[i].p || all[i]).name}: ${r.reason.message}`;
    });
    if (out.every((r) => r.status === 'rejected')) { this.problem = ''; throw out[0].reason; }
    return out.every((r) => r.status === 'fulfilled');
  }
  get merged() { return this.on.length > 1; }
  get title() { return this.who.merge && this.who.sources.length > 1 ? 'All sources' : this.on[0].p.name; }
  of(item) { return this.on.find((p) => p.p.id === item.source) || this.on[0]; }

  load(kind) { return (this.views[kind] ??= this.build(kind)); }
  async build(kind) {
    const lists = new Map();
    let whole = false;
    try { whole = await this.each(this.on, (p) => p.load(kind), (p, l) => lists.set(p, l || [])); }
    finally { if (!whole) delete this.views[kind]; } // try the missing ones again next time
    const hidden = new Set(store.get('hidden.' + this.who.id, []));
    const out = this.on.flatMap((p) => lists.get(p).filter((i) => !hidden.has(`${p.p.id}|${kind}|${i.group}`)).map((i) => ({ ...i, source: p.p.id, from: p.p.name, key: `${p.p.id}|${i.key}` })));
    return this.who.sort ? out.sort((a, b) => a.name.localeCompare(b.name, undefined, { sensitivity: 'base' })) : out;
  }
  /** Finds saved items, such as favourites, by their keys. */
  async find(keys, keepOrder) {
    const at = new Map(keys.map((k, i) => [k, i]));
    const kinds = ['live', 'movies', 'series'].filter((k) => keys.some((x) => this.on.some((p) => x.startsWith(`${p.p.id}|${k}:`))));
    const out = (await Promise.all(kinds.map((k) => this.load(k)))).flat().filter((i) => at.has(i.key));
    return keepOrder ? out.sort((a, b) => at.get(a.key) - at.get(b.key)) : out;
  }
  async refresh() {
    this.problem = '';
    if (this.off.length) {
      const off = this.off;
      this.off = [];
      await this.each(off, openSource, (s, p) => p ? this.on.push(p) : this.off.push(s)).catch(() => {});
    }
    await this.each(this.on, (p) => p.refresh());
    const fresh = {};
    for (const k of Object.keys(this.views)) { const list = await this.build(k); fresh[k] = Promise.resolve(list); }
    this.views = fresh;
    this.freshAt = Date.now();
  }
  sources(item) { return this.of(item).sources(item); }
  guide(item) { return this.of(item).guide(item); }
  async details(item) {
    const known = (this.known ??= new Map());
    if (known.has(item.key)) return known.get(item.key);
    const d = await this.moreAbout(item);
    known.set(item.key, d);
    if (known.size > 100) known.delete(known.keys().next().value);
    return d;
  }
  async moreAbout(item) {
    const d = await this.of(item).details(item);
    return { ...d, episodes: d.episodes?.map((e) => ({ ...e, source: item.source, key: `${item.source}|${e.key}` })) };
  }
}
