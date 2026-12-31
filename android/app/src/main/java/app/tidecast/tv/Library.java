package app.tidecast.tv;

import android.content.Context;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.*;

/** What the open profile sees: one source, or several merged, without the categories it hides. */
final class Library {
    final Profile who;
    private final List<Provider> on = new CopyOnWriteArrayList<>(), off = new CopyOnWriteArrayList<>();
    private final Set<String> hidden;
    private final Map<String, List<Item>> views = new ConcurrentHashMap<>();
    /** Set when some, but not all, sources failed. */
    volatile String problem;

    private Library(Context c, Profile p) { who = p; hidden = App.hidden(c, p); }

    private interface Task { void run(Provider p) throws IOException; }

    /** Runs a task on every provider at once. Returns those that failed, with the reason. */
    private static Map<Provider, String> all(Collection<Provider> list, Task task) throws IOException {
        Map<Provider, FutureTask<Void>> jobs = new LinkedHashMap<>();
        for (Provider p : list) {
            FutureTask<Void> f = new FutureTask<>(() -> { task.run(p); return null; });
            jobs.put(p, f);
            if (list.size() == 1) f.run(); else new Thread(f).start();
        }
        Map<Provider, String> bad = new LinkedHashMap<>();
        for (Map.Entry<Provider, FutureTask<Void>> e : jobs.entrySet()) {
            try { e.getValue().get(); }
            catch (ExecutionException x) {
                if (x.getCause() instanceof OutOfMemoryError) throw (OutOfMemoryError) x.getCause();
                bad.put(e.getKey(), x.getCause() instanceof Provider.Problem ? x.getCause().getMessage() : "Something went wrong.");
            } catch (InterruptedException x) { throw new Provider.Problem("Loading was interrupted."); }
        }
        return bad;
    }

    /** Opens the profile's sources, reusing any that are already open. Call from a background thread. */
    static Library open(Context c, Profile who, Collection<Provider> have) throws IOException {
        Library lib = new Library(c, who);
        List<Source> mine = new ArrayList<>();
        for (Source s : App.sources(c)) if (who.sources.contains(s.id)) mine.add(s);
        if (mine.isEmpty()) throw new Provider.Problem("This profile has no sources yet.");
        if (!who.merge) {
            Source one = mine.get(0);
            for (Source s : mine) if (s.id.equals(who.current)) one = s;
            mine = Collections.singletonList(one);
        }
        List<Provider> fresh = new ArrayList<>();
        for (Source s : mine) {
            Provider p = null;
            for (Provider h : have) if (h.source.id.equals(s.id)) p = h;
            if (p == null) fresh.add(p = new Provider(s)); else p.source = s;
            lib.on.add(p);
        }
        Map<Provider, String> bad = all(fresh, Provider::connect);
        if (bad.size() == lib.on.size()) throw new Provider.Problem(bad.values().iterator().next());
        lib.on.removeAll(bad.keySet());
        lib.off.addAll(bad.keySet());
        lib.report(bad);
        return lib;
    }
    private void report(Map<Provider, String> bad) {
        for (Map.Entry<Provider, String> e : bad.entrySet()) problem = e.getKey().source.name + ": " + e.getValue();
    }

    List<Provider> providers() { return new ArrayList<>(on); }
    boolean merged() { return on.size() > 1; }
    String title() { return who.merge && who.sources.size() > 1 ? "All sources" : on.get(0).source.name; }
    private Provider of(Item i) {
        for (Provider p : on) if (p.source.id.equals(i.source)) return p;
        return on.get(0);
    }
    String sourceName(Item i) { return of(i).source.name; }

    /** The list if it is ready, else null. Never waits. */
    List<Item> peek(String kind) { return views.get(kind); }

    List<Item> load(String kind) throws IOException {
        List<Item> have = views.get(kind);
        if (have != null) return have;
        Map<Provider, String> bad = all(on, p -> p.load(kind));
        if (bad.size() == on.size()) throw new Provider.Problem(bad.values().iterator().next());
        report(bad);
        List<Item> out = build(kind);
        if (bad.isEmpty()) views.put(kind, out); // otherwise try the missing ones again next time
        return out;
    }
    private List<Item> build(String kind) {
        List<Item> out = new ArrayList<>();
        for (Provider p : on) {
            List<Item> all = p.peek(kind);
            if (all == null) continue;
            String start = p.source.id + "|" + kind + "|";
            Set<String> skip = new HashSet<>();
            for (String h : hidden) if (h.startsWith(start)) skip.add(h.substring(start.length()));
            if (skip.isEmpty()) out.addAll(all); else for (Item i : all) if (!skip.contains(i.group)) out.add(i);
        }
        if (who.sort) Collections.sort(out, (a, b) -> String.CASE_INSENSITIVE_ORDER.compare(a.name, b.name));
        return out;
    }

    /** Finds saved items, such as favourites. Keeps their order if asked, else uses the order of the lists. */
    List<Item> find(Collection<String> wanted, boolean keepOrder) throws IOException {
        List<Item> out = new ArrayList<>();
        Set<String> keys = new HashSet<>(wanted);
        for (String kind : new String[]{Item.LIVE, Item.MOVIES, Item.SERIES}) {
            boolean any = false;
            for (String k : keys) for (Provider p : on) any |= k.startsWith(p.source.id + "|" + kind + ":");
            if (any) for (Item i : load(kind)) if (keys.contains(i.full())) out.add(i);
        }
        if (keepOrder) {
            Map<String, Integer> at = new HashMap<>();
            for (String k : wanted) at.put(k, at.size());
            Collections.sort(out, (a, b) -> Integer.compare(at.get(a.full()), at.get(b.full())));
        }
        return out;
    }

    long freshAt() { long t = Long.MAX_VALUE; for (Provider p : on) t = Math.min(t, p.freshAt); return t; }

    void refresh() throws IOException {
        problem = null;
        if (!off.isEmpty()) {
            List<Provider> again = new ArrayList<>(off);
            Map<Provider, String> bad = all(again, Provider::connect);
            again.removeAll(bad.keySet());
            if (!again.isEmpty()) { off.removeAll(again); on.addAll(again); views.clear(); }
            report(bad);
        }
        Map<Provider, String> bad = all(on, Provider::refresh);
        if (bad.size() == on.size()) throw new Provider.Problem(bad.values().iterator().next());
        report(bad);
        for (String kind : new ArrayList<>(views.keySet())) views.put(kind, build(kind));
    }

    Provider.Details peek(Item i) { return of(i).peek(i); }
    Provider.Details details(Item i) throws IOException { return of(i).details(i); }
    List<String> sources(Item i) { return of(i).sources(i); }
    List<Provider.Show> guide(Item i) throws IOException { return of(i).guide(i); }
}
