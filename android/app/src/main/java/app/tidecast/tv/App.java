package app.tidecast.tv;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

/** Shared state and saved data. Everything is kept in the app's private storage. */
final class App {
    static Profile who;      // the open profile
    static Library library;  // what it sees
    static boolean changed;  // settings changed, so the lists must be built again
    static List<Item> queue = new ArrayList<>(); // what the player steps through
    static int index;
    static Item title; // what the details screen shows
    static Item series; // the series being played, or null

    static final ExecutorService work = Executors.newFixedThreadPool(3);
    static final ExecutorService art = Executors.newFixedThreadPool(2); // details that are only fetched for their picture
    static final Handler ui = new Handler(Looper.getMainLooper());

    interface Job<T> { T run() throws Exception; }
    interface Done<T> { void done(T result, String error); }

    static <T> void run(Job<T> job, Done<T> done) {
        work.execute(() -> {
            T r = null; String err = null;
            try { r = job.run(); }
            catch (Provider.Problem e) { err = e.getMessage(); }
            catch (Exception e) { err = "Something went wrong (" + e.getClass().getSimpleName() + ")."; }
            catch (OutOfMemoryError e) { err = "This list is too large for this device."; }
            final T result = r; final String error = err;
            ui.post(() -> done.done(result, error));
        });
    }

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("tidecast", Context.MODE_PRIVATE); }

    // ---- sources, shared by all profiles. Saved as "profiles", their name before version 1.3 ----
    static List<Source> sources(Context c) {
        List<Source> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs(c).getString("profiles", "[]"));
            for (int i = 0; i < a.length(); i++) out.add(Source.from(a.getJSONObject(i)));
        } catch (JSONException ignored) { }
        return out;
    }
    static void saveSource(Context c, Source s) {
        List<Source> all = sources(c);
        int at = -1;
        for (int i = 0; i < all.size(); i++) if (all.get(i).id.equals(s.id)) at = i;
        if (at < 0) all.add(s); else all.set(at, s);
        saveSources(c, all);
    }
    private static void saveSources(Context c, List<Source> all) {
        JSONArray a = new JSONArray();
        try { for (Source p : all) a.put(p.json()); } catch (JSONException ignored) { }
        prefs(c).edit().putString("profiles", a.toString()).apply();
    }

    // ---- profiles ----
    static List<Profile> people(Context c) {
        List<Profile> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs(c).getString("people", "[]"));
            for (int i = 0; i < a.length(); i++) out.add(Profile.from(a.getJSONObject(i)));
        } catch (JSONException ignored) { }
        return out;
    }
    static void save(Context c, Profile p) {
        List<Profile> all = people(c);
        int at = -1;
        for (int i = 0; i < all.size(); i++) if (all.get(i).id.equals(p.id)) at = i;
        if (at < 0) all.add(p); else all.set(at, p);
        savePeople(c, all);
    }
    private static void savePeople(Context c, List<Profile> all) {
        JSONArray a = new JSONArray();
        try { for (Profile p : all) a.put(p.json()); } catch (JSONException ignored) { }
        prefs(c).edit().putString("people", a.toString()).apply();
    }

    /** Version 1.2 had no profiles: move its playlists, favourites and positions into a first one. */
    static void upgrade(Context c) {
        SharedPreferences p = prefs(c);
        if (p.contains("people")) return;
        Profile main = new Profile();
        main.name = "Main";
        main.current = p.getString("last", "");
        Set<String> favs = new HashSet<>();
        SharedPreferences.Editor edit = p.edit(), positions = resume(c, main).edit();
        for (Source s : sources(c)) {
            main.sources.add(s.id);
            for (String k : p.getStringSet("favs." + s.id, Collections.emptySet())) favs.add(s.id + "|" + k);
            edit.remove("favs." + s.id);
            SharedPreferences old = c.getSharedPreferences("resume." + s.id, Context.MODE_PRIVATE);
            for (Map.Entry<String, ?> e : old.getAll().entrySet()) if (e.getValue() instanceof Long) positions.putLong(s.id + "|" + e.getKey(), (Long) e.getValue());
            old.edit().clear().apply();
        }
        positions.commit();
        try { edit.putString("people", new JSONArray().put(main.json()).toString()); } catch (JSONException ignored) { }
        edit.putStringSet("favs." + main.id, favs).putString("last", main.id).commit();
    }

    /** Takes a source out of a profile, and deletes it once no profile uses it. */
    static void removeSource(Context c, Profile p, String id) {
        p.sources.remove(id);
        if (p.current.equals(id)) p.current = "";
        save(c, p);
        String start = id + "|";
        SharedPreferences.Editor e = prefs(c).edit(), r = resume(c, p).edit();
        for (String set : new String[]{"favs.", "hidden."}) {
            Set<String> keep = new HashSet<>();
            for (String k : prefs(c).getStringSet(set + p.id, Collections.emptySet())) if (!k.startsWith(start)) keep.add(k);
            e.putStringSet(set + p.id, keep);
        }
        List<String> seen = recent(c, p);
        for (Iterator<String> it = seen.iterator(); it.hasNext(); ) if (it.next().startsWith(start)) it.remove();
        e.putString("recent." + p.id, new JSONArray(seen).toString()).apply();
        for (String k : resume(c, p).getAll().keySet()) if (k.startsWith(start)) r.remove(k);
        r.apply();
        for (Profile x : people(c)) if (x.sources.contains(id)) return;
        List<Source> all = sources(c);
        for (Iterator<Source> it = all.iterator(); it.hasNext(); ) { Source s = it.next(); if (s.id.equals(id)) { it.remove(); ListCache.forget(s); } }
        saveSources(c, all);
    }
    static void deleteProfile(Context c, Profile p) {
        for (String id : new ArrayList<>(p.sources)) removeSource(c, p, id);
        List<Profile> all = people(c);
        for (Iterator<Profile> it = all.iterator(); it.hasNext(); ) if (it.next().id.equals(p.id)) it.remove();
        savePeople(c, all);
        SharedPreferences.Editor e = prefs(c).edit();
        for (String k : new String[]{"favs.", "hidden.", "recent.", "pinTries.", "pinWait."}) e.remove(k + p.id);
        e.apply();
        clearOrder(c, p);
        resume(c, p).edit().clear().apply();
        if (who != null && who.id.equals(p.id)) { who = null; library = null; }
    }

    // ---- what a profile has saved. Items are kept as "source|kind:id" ----
    static Set<String> favourites(Context c) { return new HashSet<>(prefs(c).getStringSet("favs." + who.id, Collections.emptySet())); }
    static boolean toggleFavourite(Context c, Item i) {
        Set<String> f = favourites(c);
        boolean added = f.add(i.full());
        if (!added) f.remove(i.full());
        prefs(c).edit().putStringSet("favs." + who.id, f).apply();
        return added;
    }

    static Set<String> hidden(Context c, Profile p) { return new HashSet<>(prefs(c).getStringSet("hidden." + p.id, Collections.emptySet())); }
    static void hide(Context c, Profile p, Set<String> all) { prefs(c).edit().putStringSet("hidden." + p.id, new HashSet<>(all)).apply(); changed = true; }

    /** The profile's own order of categories. "pins." come first, then "order.", then the rest as the source lists them. */
    static List<String> order(Context c, String which, String kind) { return names(c, which + who.id + "." + kind); }
    static void saveOrder(Context c, String which, String kind, List<String> names) { prefs(c).edit().putString(which + who.id + "." + kind, new JSONArray(names).toString()).apply(); }
    static void clearOrder(Context c, Profile p) {
        SharedPreferences.Editor e = prefs(c).edit();
        for (String k : new String[]{Item.LIVE, Item.MOVIES, Item.SERIES}) e.remove("pins." + p.id + "." + k).remove("order." + p.id + "." + k);
        e.apply();
    }

    static List<String> recent(Context c, Profile p) { return names(c, "recent." + p.id); }
    private static List<String> names(Context c, String key) {
        List<String> out = new ArrayList<>();
        try { JSONArray a = new JSONArray(prefs(c).getString(key, "[]")); for (int i = 0; i < a.length(); i++) out.add(a.getString(i)); } catch (JSONException ignored) { }
        return out;
    }
    static void watched(Context c, Item i) {
        if (!who.recent) return;
        List<String> all = recent(c, who);
        all.remove(i.full());
        all.add(0, i.full());
        prefs(c).edit().putString("recent." + who.id, new JSONArray(all.subList(0, Math.min(60, all.size()))).toString()).apply();
    }
    static void clearRecent(Context c, Profile p) { prefs(c).edit().remove("recent." + p.id).apply(); }

    private static SharedPreferences resume(Context c, Profile p) { return c.getSharedPreferences("resume." + p.id, Context.MODE_PRIVATE); }
    static long position(Context c, Item i) { return resume(c, who).getLong(i.full(), 0); }
    /** How far something was watched, 0 to 1. The length is saved beside the position. */
    static float progress(Context c, Item i) {
        SharedPreferences r = resume(c, who);
        String key = i.kind.equals(Item.SERIES) ? r.getString(i.full() + LAST, "") : i.full(); // for a series, its current episode
        long at = r.getLong(key, 0), len = r.getLong(key + LENGTH, 0);
        return at <= 0 ? 0 : len <= 0 ? 0.05f : Math.min(1, (float) at / len);
    }
    private static final String LENGTH = "#length", LAST = "#last";
    static void savePosition(Context c, Item i, long ms, long length) {
        SharedPreferences.Editor e = resume(c, who).edit();
        if (ms > 0) e.putLong(i.full(), ms).putLong(i.full() + LENGTH, Math.max(0, length)); else e.remove(i.full()).remove(i.full() + LENGTH);
        e.apply();
    }
    /** The episode to go on with. */
    static void saveEpisode(Context c, Item series, Item episode) { resume(c, who).edit().putString(series.full() + LAST, episode.full()).apply(); }
    static Item episode(Context c, Item series, List<Item> all) {
        String k = resume(c, who).getString(series.full() + LAST, "");
        for (Item e : all) if (e.full().equals(k)) return e;
        return null;
    }
    static String clock(long ms) {
        long s = ms / 1000;
        return s >= 3600 ? String.format(Locale.ROOT, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) : String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60);
    }
}
