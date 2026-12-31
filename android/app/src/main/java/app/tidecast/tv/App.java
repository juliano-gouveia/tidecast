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
    static Provider provider;
    static List<Item> queue = new ArrayList<>(); // what the player steps through
    static int index;
    static Item series;

    static final ExecutorService work = Executors.newFixedThreadPool(3);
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

    static List<Profile> profiles(Context c) {
        List<Profile> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs(c).getString("profiles", "[]"));
            for (int i = 0; i < a.length(); i++) out.add(Profile.from(a.getJSONObject(i)));
        } catch (JSONException ignored) { }
        return out;
    }
    static void saveProfiles(Context c, List<Profile> all) {
        JSONArray a = new JSONArray();
        try { for (Profile p : all) a.put(p.json()); } catch (JSONException ignored) { }
        prefs(c).edit().putString("profiles", a.toString()).apply();
    }

    static Set<String> favourites(Context c) {
        return new LinkedHashSet<>(prefs(c).getStringSet("favs." + provider.profile.id, Collections.emptySet()));
    }
    static boolean toggleFavourite(Context c, Item i) {
        Set<String> f = favourites(c);
        boolean added = f.add(i.key());
        if (!added) f.remove(i.key());
        prefs(c).edit().putStringSet("favs." + provider.profile.id, f).apply();
        return added;
    }

    private static SharedPreferences resume(Context c) { return c.getSharedPreferences("resume." + provider.profile.id, Context.MODE_PRIVATE); }
    static long position(Context c, Item i) { return resume(c).getLong(i.key(), 0); }
    static void savePosition(Context c, Item i, long ms) {
        if (ms > 0) resume(c).edit().putLong(i.key(), ms).apply(); else resume(c).edit().remove(i.key()).apply();
    }
    static void forget(Context c, Profile p) {
        List<Profile> all = profiles(c);
        for (Iterator<Profile> it = all.iterator(); it.hasNext(); ) if (it.next().id.equals(p.id)) it.remove();
        saveProfiles(c, all);
        ListCache.forget(p);
        prefs(c).edit().remove("favs." + p.id).apply();
        c.getSharedPreferences("resume." + p.id, Context.MODE_PRIVATE).edit().clear().apply();
    }
    static String clock(long ms) {
        long s = ms / 1000;
        return s >= 3600 ? String.format(Locale.ROOT, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) : String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60);
    }
}
