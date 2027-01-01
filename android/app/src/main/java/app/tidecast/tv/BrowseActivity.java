package app.tidecast.tv;

import android.app.*;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import java.text.Normalizer;
import java.util.*;
import java.util.concurrent.*;

/** The main screen: the sections along the top and rows of cards below. The highlighted card opens up. */
public final class BrowseActivity extends Activity implements Rows.Host {
    static final String SEARCH = "search", HOME = "home", FAVS = "favs";
    private static final String CONTINUE = "continue";
    private String tab = HOME;
    private String group, kind; // the category that fills the screen, or null while the rows show
    Stage stage;
    TopBar menu;
    private Spot spot;
    private Rows rows;
    private Grid grid;
    private TextView where, note;
    private EditText search;
    private Ui.Theme dressed; // the theme this screen was drawn in
    private boolean refreshing, untouched = true;
    private boolean filling; // a section was opened and not all of its rows are there
    private Library preloaded;
    private long notBefore;
    private int loadId;
    private final Runnable clock = this::clock, searchSoon = this::search;

    @Override protected void onCreate(Bundle b) {
        Ui.dress(this);
        dressed = Ui.theme;
        super.onCreate(b);
        if (App.library == null) { finish(); return; }
        getWindow().setBackgroundDrawable(null); // the stage covers all of it
        FrameLayout page = new FrameLayout(this);
        page.addView(stage = new Stage(this), new FrameLayout.LayoutParams(Ui.FILL, Ui.FILL));
        page.addView(rows = new Rows(this, this), new FrameLayout.LayoutParams(Ui.FILL, Ui.FILL));
        FrameLayout.LayoutParams gp = new FrameLayout.LayoutParams(Ui.FILL, Ui.FILL);
        gp.topMargin = Ui.dp(this, 142);
        FrameLayout.LayoutParams op = new FrameLayout.LayoutParams(Ui.FILL, Ui.WRAP);
        op.leftMargin = Ui.dp(this, Rows.SIDE);
        page.addView(spot = new Spot(this, rows, stage), op);
        page.addView(grid = new Grid(this), gp);
        search = Ui.search(this, "Channels, movies and series", searchSoon, () -> { if (!rows.rows().isEmpty()) { rows.home(); enter(); } });
        search.setTextSize(26);
        search.setTypeface(android.graphics.Typeface.create("sans-serif-black", android.graphics.Typeface.NORMAL));
        FrameLayout.LayoutParams sp = new FrameLayout.LayoutParams(Ui.dp(this, 880), Ui.WRAP);
        sp.topMargin = Ui.dp(this, 66); sp.leftMargin = Ui.dp(this, Rows.SIDE);
        page.addView(search, sp);
        note = Ui.text(this, "", 19, Ui.DIM);
        note.setGravity(Gravity.CENTER);
        note.setLineSpacing(0, 1.25f);
        page.addView(note, new FrameLayout.LayoutParams(Ui.FILL, Ui.FILL));
        where = Ui.strong(this, "", 15);
        if (!Ui.day()) where.setShadowLayer(8, 0, 1, 0x99000000);
        where.setTextColor(Ui.DIM);
        where.setGravity(Gravity.CENTER_VERTICAL);
        FrameLayout.LayoutParams wp = new FrameLayout.LayoutParams(Ui.WRAP, Ui.WRAP);
        wp.leftMargin = Ui.dp(this, Rows.SIDE); wp.topMargin = Ui.dp(this, 70);
        page.addView(where, wp);
        page.addView(menu = new TopBar(this), new FrameLayout.LayoutParams(Ui.FILL, Ui.FILL));
        setContentView(page);
        Splash.carry(this, () -> filling || !rows.settled(), () -> { if (hasWindowFocus()) Updater.resumed(this); });
        show(App.who.start);
    }

    String tab() { return tab; }
    String group() { return group == null ? "" : group; }

    /** Opens a section after the lists changed. */
    private void show(String name) {
        Profile p = App.who;
        if (App.library.problem != null) { Toast.makeText(this, App.library.problem, Toast.LENGTH_LONG).show(); App.library.problem = null; }
        if (name.equals(Item.MOVIES) && !p.movies || name.equals(Item.SERIES) && !p.series) name = HOME;
        open(name);
    }
    void profiles() { startActivity(new Intent(this, LoginActivity.class).putExtra(LoginActivity.SWITCH, true)); finish(); }

    /** Builds the lists again after sources or settings changed. */
    private void reload() {
        App.changed = false;
        Profile p = App.who;
        if (p.sources.isEmpty()) {
            startActivity(new Intent(this, SourceActivity.class).putExtra(SourceActivity.ENTER, true));
            finish();
            return;
        }
        int id = ++loadId;
        rows.forget(); spot.show(null, null);
        group = null;
        lay();
        note.setText("Loading…");
        menu.close();
        Library old = App.library;
        App.run(() -> Library.open(getApplicationContext(), p, old.providers()), (lib, error) -> {
            if (id != loadId || isDestroyed()) return;
            if (error != null) {
                Toast.makeText(this, error, Toast.LENGTH_LONG).show();
                if (!p.sources.contains(old.providers().get(0).source.id)) { note.setText(error + "\nChoose another source in the menu."); openMenu(); return; }
            } else App.library = lib;
            show(tab);
        });
    }

    void sources() {
        Profile p = App.who;
        List<String> names = new ArrayList<>();
        List<Runnable> acts = new ArrayList<>();
        boolean several = p.sources.size() > 1;
        if (several) for (Source s : App.sources(this)) if (p.sources.contains(s.id)) {
            names.add((!p.merge && App.library.providers().get(0).source.id.equals(s.id) ? "✓  " : "") + s.name);
            acts.add(() -> { p.merge = false; p.current = s.id; App.save(this, p); untouched = true; reload(); });
        }
        if (several) { names.add((p.merge ? "✓  " : "") + "All sources, merged"); acts.add(() -> { p.merge = true; App.save(this, p); untouched = true; reload(); }); }
        names.add("Refresh lists now"); acts.add(() -> refresh(true));
        names.add("Add a source"); acts.add(() -> SettingsActivity.guard(this, () -> startActivity(new Intent(this, SourceActivity.class))));
        new Sheet(this).setTitle("Sources").setItems(names.toArray(new String[0]), (d, n) -> acts.get(n).run()).open();
    }

    // ---- sections ----
    void open(String name) {
        tab = name;
        group = null;
        untouched = true;
        menu.close();
        rows.forget();
        spot.show(null, null);
        App.ui.removeCallbacks(searchSoon);
        lay();
        if (name.equals(SEARCH)) { search.setText(""); App.ui.removeCallbacks(searchSoon); note.setText("Results show up here as you type."); search.requestFocus(); search.performClick(); warm(); return; }
        filling = true;
        boolean ready = true;
        for (String k : name.equals(HOME) || name.equals(FAVS) ? kinds(App.who) : Collections.singletonList(name)) ready &= App.library.peek(k) != null;
        if (!ready) note.setText("Loading…");
        build();
    }
    static String label(String tab) { return tab.equals(SEARCH) ? "Search" : tab.equals(HOME) ? "Home" : tab.equals(FAVS) ? "My List" : tab.equals(Item.LIVE) ? "Live TV" : tab.equals(Item.MOVIES) ? "Movies" : "Series"; }

    /** Shows the parts that are used now. */
    private void lay() {
        boolean find = tab.equals(SEARCH), wall = group != null;
        grid.setVisibility(wall ? View.VISIBLE : View.GONE);
        rows.setVisibility(wall ? View.GONE : View.VISIBLE);
        spot.setTranslationX(wall ? -100000 : 0);
        menu.draw();
        stage.grid(wall);
        search.setVisibility(find && !wall ? View.VISIBLE : View.GONE);
        where.setText(wall ? label(kind) + "   ·   " + (group.isEmpty() ? "Everything" : Names.tidy(group)) : "");
        note.setText("");
        FrameLayout.LayoutParams p = (FrameLayout.LayoutParams) rows.getLayoutParams();
        p.topMargin = Ui.dp(this, find ? 132 : 68);
        rows.setLayoutParams(p);
        FrameLayout.LayoutParams o = (FrameLayout.LayoutParams) spot.getLayoutParams();
        o.topMargin = p.topMargin + Ui.dp(this, Rows.HEAD);
        spot.setLayoutParams(o);
    }

    /** Fills the screen with one category. */
    void browse(String kind, String group) {
        this.kind = kind; this.group = group;
        List<Item> all = App.library.peek(kind);
        spot.show(null, null);
        lay();
        grid.show(kind, all == null ? new ArrayList<>() : in(all, group));
        if (grid.isEmpty()) note.setText("There is nothing in this category.");
        menu.close();
        grid.requestFocus();
    }
    private static List<Item> in(List<Item> all, String group) {
        List<Item> out = new ArrayList<>();
        for (Item i : all) if ((group.isEmpty() || group.equals(i.group)) && !(i.live() && Names.heading(i.name))) out.add(i);
        return out;
    }
    private void leaveGrid() {
        group = null;
        lay();
        rows.requestFocus();
        again();
        rows.tell();
    }

    static List<String> kinds(Profile p) {
        List<String> k = new ArrayList<>();
        k.add(Item.LIVE);
        if (p.movies) k.add(Item.MOVIES);
        if (p.series) k.add(Item.SERIES);
        return k;
    }

    /** Fills the rows of this section. Each list shows up as soon as it is there. */
    private void build() {
        int id = ++loadId;
        Library p = App.library;
        String at = tab;
        List<String> need = at.equals(Item.LIVE) || at.equals(Item.MOVIES) || at.equals(Item.SERIES) ? Collections.singletonList(at) : kinds(App.who);
        App.run(() -> {
            Map<String, List<Item>> have = new HashMap<>();
            String problem = null;
            List<Rows.Row> early = early(p, at);
            if (early != null) { post(id, early, false, null); return null; }
            for (String k : need) { List<Item> l = p.peek(k); if (l != null) have.put(k, l); }
            for (String k : need) {
                if (id != loadId) return null;
                if (!have.isEmpty() && !have.keySet().containsAll(need)) post(id, make(this, at, p, have, have.keySet().containsAll(need)), true, null);
                if (have.containsKey(k)) continue;
                try { have.put(k, p.load(k)); } catch (Provider.Problem e) { problem = e.getMessage(); }
            }
            post(id, make(this, at, p, have, true), false, have.isEmpty() ? problem : null);
            return null;
        }, (x, error) -> {
            if (isDestroyed() || id != loadId) return;
            filling = false;
            if (error != null) { note.setText(error + "\nPress the section again to retry."); return; }
            warm();
        });
    }
    // ---- the first screen, made while the opening still shows the logo ----
    private static FutureTask<List<Rows.Row>> first;
    private static Library firstOf;
    static void prepare(Context c, Library p) {
        String at = p.who.start;
        if (!at.equals(HOME) && !at.equals(Item.LIVE) && !at.equals(Item.MOVIES) && !at.equals(Item.SERIES)) return;
        FutureTask<List<Rows.Row>> f = new FutureTask<>(() -> {
            Map<String, List<Item>> have = new HashMap<>();
            for (String k : at.equals(HOME) ? kinds(p.who) : Collections.singletonList(at)) have.put(k, p.load(k));
            return make(c, at, p, have, true);
        });
        firstOf = p; first = f;
        new Thread(() -> {
            f.run();
            try { if (!f.get().isEmpty() && f.get().get(0).hero) Hero.fetch(c, p, f.get().get(0).items.get(0)); } catch (Exception ignored) { } // the screen tries again itself
        }).start();
    }
    /** Used once. Null if there is none, or it takes long: then each list shows up as it comes. */
    private static List<Rows.Row> early(Library p, String at) {
        FutureTask<List<Rows.Row>> f = first;
        boolean mine = firstOf == p && at.equals(p.who.start);
        first = null; firstOf = null;
        if (f == null || !mine) return null;
        try { List<Rows.Row> l = f.get(2, TimeUnit.SECONDS); return l.isEmpty() ? null : l; } catch (Exception e) { return null; }
    }

    private void post(int id, List<Rows.Row> list, boolean more, String problem) {
        Set<String> favs = App.favourites(this);
        App.ui.post(() -> {
            if (id != loadId || isDestroyed()) return;
            if (list.isEmpty()) {
                if (more) return;
                rows.forget(); spot.show(null, null);
                note.setText(problem != null ? problem + "\nChoose the section again to retry." : tab.equals(FAVS) ? "Nothing here yet.\nHold OK on a channel, movie or series to keep it here." : "There is nothing in this section.");
                openMenu();
                return;
            }
            if (group == null) note.setText("");
            rows.set(list, favs);
            if (tab.equals(SEARCH) || group != null) return;
            if (untouched || !rows.hasFocus() && !menu.isOpen()) rows.home(); // rows that arrive later can go above the ones on screen
            if (!menu.isOpen()) rows.requestFocus();
        });
    }

    /** Works out the rows of a section. Runs in the background. */
    private static List<Rows.Row> make(Context c, String at, Library p, Map<String, List<Item>> have, boolean all) {
        List<Rows.Row> out = new ArrayList<>();
        Map<String, Item> mine = new HashMap<>();
        Set<String> favs = App.favourites(c);
        List<String> seen = p.who.recent ? App.recent(c, p.who) : new ArrayList<>();
        Set<String> wanted = new HashSet<>(favs);
        wanted.addAll(seen);
        for (List<Item> l : have.values()) for (Item i : l) if (wanted.contains(i.full())) mine.put(i.full(), i);
        List<Item> go = new ArrayList<>(), channels = new ArrayList<>(), liked = new ArrayList<>(), likedLive = new ArrayList<>(), watched = new ArrayList<>();
        for (String k : seen) {
            Item i = mine.get(k);
            if (i == null) continue;
            if (i.live()) channels.add(i);
            else { watched.add(i); if (App.progress(c, i) > 0 || i.kind.equals(Item.SERIES)) go.add(i); }
        }
        for (String kind : kinds(p.who)) if (have.containsKey(kind)) for (Item i : have.get(kind)) if (favs.contains(i.full())) (i.live() ? likedLive : liked).add(i);
        if (at.equals(FAVS)) {
            add(out, Rows.Row.of("favs.live", "Channels", likedLive));
            List<Item> films = new ArrayList<>(), shows = new ArrayList<>();
            for (Item i : liked) (i.kind.equals(Item.SERIES) ? shows : films).add(i);
            add(out, Rows.Row.of("favs.movies", "Movies", films));
            add(out, Rows.Row.of("favs.series", "Series", shows));
            add(out, Rows.Row.of("recent.live", "Recent channels", channels));
            add(out, Rows.Row.of("recent.watched", "Recently watched", watched));
            return out;
        }
        boolean home = at.equals(HOME);
        List<Item> top = at.equals(Item.LIVE) ? new ArrayList<>() : featured(c, at, have, likedLive, channels, all);
        if (!top.isEmpty()) out.add(Rows.Row.hero(top));
        add(out, Rows.Row.of(CONTINUE, "Continue watching", go));
        if (home || at.equals(Item.LIVE)) {
            add(out, Rows.Row.of("recent.live", "Recent channels", channels));
            add(out, Rows.Row.of("favs.live", "Favourite channels", likedLive));
        }
        add(out, Rows.Row.of("favs", "My List", liked));
        for (String kind : home ? Arrays.asList(Item.MOVIES, Item.SERIES, Item.LIVE) : Collections.singletonList(at)) {
            if (!have.containsKey(kind)) continue;
            Map<String, List<Item>> sorted = groups(have.get(kind));
            int n = 0;
            for (String g : order(c, kind, sorted)) {
                if (home && ++n > 4) break;
                String title =  Names.tidy(g);
                add(out, Rows.Row.of(kind + "/" + g, title, sorted.get(g)));
            }
        }
        return out;
    }
    /** The large titles at the top: movies and series, or channels where a source has nothing else. */
    private static List<Item> featured(Context c, String at, Map<String, List<Item>> have, List<Item> liked, List<Item> recent, boolean all) {
        if (!at.equals(HOME)) return pick(c, at, have, FEATURED);
        List<Item> films = pick(c, Item.MOVIES, have, FEATURED), shows = pick(c, Item.SERIES, have, FEATURED), out = new ArrayList<>();
        for (int f = 0, s = 0; out.size() < FEATURED && (f < films.size() || s < shows.size()); ) { // two movies, then a series
            if (f < films.size() && (out.size() % 3 < 2 || s >= shows.size())) out.add(films.get(f++)); else if (s < shows.size()) out.add(shows.get(s++)); else out.add(films.get(f++));
        }
        if (!out.isEmpty() || !all) return out; // the movies may still be on their way
        Map<String, Item> channels = new LinkedHashMap<>();
        for (List<Item> l : Arrays.asList(liked, recent, pick(c, Item.LIVE, have, FEATURED))) for (Item i : l) if (channels.size() < FEATURED && Art.usable(i.logo)) channels.put(i.full(), i);
        return new ArrayList<>(channels.values());
    }
    private static final int FEATURED = 8;
    /** A few titles with a picture from each of the first categories, others every day. */
    private static List<Item> pick(Context c, String kind, Map<String, List<Item>> have, int most) {
        List<Item> out = new ArrayList<>(), plain = new ArrayList<>();
        if (have.get(kind) == null) return out;
        Map<String, List<Item>> all = groups(have.get(kind));
        long day = System.currentTimeMillis() / 86_400_000L;
        for (String g : order(c, kind, all)) {
            if (plain(g).matches(".*(xxx|adult|porn|18\\s*\\+|\\+\\s*18).*")) continue;
            List<Item> good = new ArrayList<>();
            for (Item i : all.get(g).subList(0, Math.min(40, all.get(g).size()))) if (Art.usable(i.logo)) good.add(i); else if (i.url == null && plain.size() < most) plain.add(i);
            for (int n = 0; n < Math.min(4, good.size()) && out.size() < most; n++) out.add(good.get((int) ((day * 4 + n) % good.size())));
            if (out.size() == most) break;
        }
        return out.isEmpty() && !kind.equals(Item.LIVE) ? plain : out; // the provider may still have a wide picture of these
    }
    private static void add(List<Rows.Row> out, Rows.Row r) { if (!r.items.isEmpty()) out.add(r); }
    private static Map<String, List<Item>> groups(List<Item> all) {
        Map<String, List<Item>> m = new LinkedHashMap<>();
        for (Item i : all) { if (i.live() && Names.heading(i.name)) continue; List<Item> l = m.get(i.group); if (l == null) m.put(i.group, l = new ArrayList<>()); l.add(i); }
        return m;
    }
    private static List<String> order(Context c, String kind, Map<String, List<Item>> all) {
        List<String> names = new ArrayList<>(all.keySet());
        Categories.sort(c, kind, names, new HashSet<>());
        return names;
    }

    /** Fetches the other lists before they are asked for. */
    private void warm() {
        Library p = App.library;
        if (preloaded == p) return;
        preloaded = p;
        App.run(() -> {
            for (String k : kinds(p.who)) try { p.load(k); } catch (Provider.Problem ignored) { } // its section will retry
            return true;
        }, (ok, error) -> { if (!isDestroyed() && p == App.library && p.freshAt() == 0) refresh(false); });
    }

    // ---- search ----
    static String plain(String s) {
        boolean simple = true;
        for (int i = 0; i < s.length() && simple; i++) simple = s.charAt(i) < 128;
        return simple ? s.toLowerCase(Locale.ROOT) : Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT);
    }
    private void search() {
        if (!tab.equals(SEARCH)) return;
        String q = plain(search.getText().toString()).trim();
        int id = ++loadId;
        if (q.isEmpty()) { rows.forget(); note.setText("Results show up here as you type."); return; }
        if (rows.rows().isEmpty()) note.setText("Searching…");
        Library p = App.library;
        String[] words = q.split("\\s+");
        App.run(() -> {
            List<Rows.Row> out = new ArrayList<>();
            String problem = null;
            for (String k : kinds(p.who)) {
                List<Item> hits = new ArrayList<>();
                List<Item> all;
                try { all = p.load(k); } catch (Provider.Problem e) { problem = e.getMessage(); continue; }
                for (Item i : all) {
                    if (id != loadId) return null;
                    String n = plain(i.name);
                    boolean ok = true;
                    for (String w : words) if (!n.contains(w)) { ok = false; break; }
                    if (ok) hits.add(i);
                }
                // Names that start with what was typed come first.
                Collections.sort(hits, (x, y) -> Boolean.compare(!plain(x.name).startsWith(q), !plain(y.name).startsWith(q)));
                add(out, Rows.Row.of("find." + k, (k.equals(Item.LIVE) ? "Channels" : k.equals(Item.MOVIES) ? "Movies" : "Series") + "  (" + hits.size() + ")", hits));
            }
            if (out.isEmpty() && problem != null) throw new Provider.Problem(problem);
            return out;
        }, (list, error) -> {
            if (id != loadId || isDestroyed() || list == null && error == null) return;
            if (error != null || list.isEmpty()) { rows.forget(); note.setText(error != null ? error : "Nothing matches."); return; }
            note.setText("");
            rows.set(list, App.favourites(this));
        });
    }

    // ---- refreshing ----
    private void clock() {
        menu.clock();
        App.ui.postDelayed(clock, 60_000);
        long now = System.currentTimeMillis();
        long every = App.prefs(this).getInt("refreshHours", 6) * 3600_000L;
        if (every > 0 && now - App.library.freshAt() > every && now > notBefore) refresh(false);
    }
    private void refresh(boolean manual) {
        if (refreshing || menu.moving()) return;
        refreshing = true;
        if (manual) Toast.makeText(this, "Refreshing…", Toast.LENGTH_SHORT).show();
        Library p = App.library;
        App.run(() -> { p.refresh(); return true; }, (ok, error) -> {
            refreshing = false;
            if (isDestroyed() || App.library == null) return;
            if (p != App.library) return;
            if (error != null) {
                notBefore = System.currentTimeMillis() + 15 * 60_000; // keep the old lists, try again later
                if (manual) Toast.makeText(this, "Could not refresh. " + error, Toast.LENGTH_LONG).show();
                return;
            }
            if (manual) Toast.makeText(this, "Lists are up to date.", Toast.LENGTH_SHORT).show();
            again();
        });
    }
    /** Draws the open section from the newest lists, keeping the highlight. */
    void again() {
        if (group != null) { List<Item> l = App.library.peek(kind); if (l != null) grid.update(in(l, group)); }
        if (!tab.equals(SEARCH)) build();
    }

    // ---- what the rows and the grid ask for ----
    @Override public void highlight(Rows.Row r, Item i) { if (group == null) { boolean on = i != null && (!tab.equals(SEARCH) || rows.hasFocus()); spot.show(on ? r : null, on ? i : null); } }
    @Override public void glow(android.graphics.drawable.Drawable d) { if (group == null) stage.glow(d); }
    @Override public void play(Item i) {
        if (i.live()) { channel(i, null); return; }
        if (!i.kind.equals(Item.MOVIES)) { details(i); return; }
        spot.silence(); App.series = null; App.queue = Collections.singletonList(i); App.index = 0;
        PlayerActivity.start(this, App.position(this, i));
    }
    private void enter() { rows.requestFocus(); rows.tell(); }
    @Override public void open(Rows.Row r, Item i) {
        if (i.live()) { channel(i, r.key.equals("favs.live") ? r.items : null); return; }
        if (r.key.equals(CONTINUE) && i.kind.equals(Item.MOVIES)) { play(i); return; }
        details(i);
    }
    @Override public void hold(Rows.Row r, Item i) { star(i); rows.star(i, App.favourites(this)); }
    void choose(List<Item> shown, int at) { Item i = shown.get(at); if (i.live()) channel(i, null); else details(i); }
    private void details(Item i) { App.title = i; startActivity(new Intent(this, DetailsActivity.class)); }
    /** Up and Down in the player stay in the list given, such as the favourites, or else in the channel's own category. */
    private void channel(Item i, List<Item> list) {
        App.series = null;
        List<Item> all = App.library.peek(Item.LIVE);
        App.queue = list != null ? new ArrayList<>(list) : all == null ? new ArrayList<>() : in(all, i.group);
        App.index = -1;
        for (int n = 0; n < App.queue.size() && App.index < 0; n++) if (App.queue.get(n).full().equals(i.full())) App.index = n;
        if (App.index < 0) { App.queue.add(0, i); App.index = 0; } // a heading that was kept as a favourite
        spot.hand(i);
        PlayerActivity.start(this, 0);
    }
    void star(Item i) { Toast.makeText(this, App.toggleFavourite(this, i) ? "Added to My List" : "Removed from My List", Toast.LENGTH_SHORT).show(); }
    void hideGroup(String kind, String g) {
        SettingsActivity.guard(this, () -> new Sheet(this).setMessage("Hide \"" + g + "\" for " + App.who.name + "? You can show it again in Settings, under Sources.")
                .setPositiveButton("Hide", (d, w) -> {
                    Set<String> all = App.hidden(this, App.who);
                    for (Provider p : App.library.providers()) all.add(p.source.id + "|" + kind + "|" + g);
                    App.hide(this, App.who, all);
                    reload();
                }).setNegativeButton("Keep", null).open());
    }

    // ---- coming and going ----
    @Override protected void onResume() {
        super.onResume();
        if (App.library == null || App.who == null) { finish(); return; }
        if (dressed != Ui.theme) { recreate(); return; }
        App.ui.removeCallbacks(clock);
        clock();
        if (!Splash.on(this)) Updater.resumed(this);
        if (App.changed) { reload(); return; }
        spot.reset();
        if (group != null && kind.equals(Item.LIVE) && App.index < App.queue.size() && App.queue.get(App.index).live()) grid.select(App.queue.get(App.index).full());
        if (rows.getChildCount() > 0) again(); // what was watched or kept meanwhile
        if (menu.isOpen()) menu.sections(); else { menu.draw(); spot.wake(); }
    }
    @Override protected void onPause() { super.onPause(); Splash.quiet(); App.ui.removeCallbacks(clock); Updater.paused(this); if (spot != null) spot.silence(); }
    @Override protected void onStop() { super.onStop(); if (isFinishing()) Streams.take(null); }
    @Override protected void onDestroy() { super.onDestroy(); if (spot != null) spot.stop(); }

    // ---- remote ----
    void openMenu() {
        menu.open();
    }
    void closeMenu() {
        if (tab.equals(SEARCH) && group == null && rows.rows().isEmpty()) { menu.close(); search.requestFocus(); return; }
        if (group == null && rows.rows().isEmpty() || group != null && grid.isEmpty()) return; // nothing to go to
        menu.close();
        if (group != null) grid.requestFocus(); else enter();
    }
    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        if (Splash.eats(this, e)) return true;
        if (menu == null) return super.dispatchKeyEvent(e);
        if (e.getAction() == KeyEvent.ACTION_DOWN && e.getKeyCode() != KeyEvent.KEYCODE_BACK) untouched = false;
        if (menu.isOpen()) return menu.key(e) || super.dispatchKeyEvent(e);
        if (grid.hasFocus() && grid.key(e)) return true;
        if (e.getAction() != KeyEvent.ACTION_DOWN) return super.dispatchKeyEvent(e);
        int k = e.getKeyCode();
        boolean up = k == KeyEvent.KEYCODE_DPAD_UP, down = k == KeyEvent.KEYCODE_DPAD_DOWN, left = k == KeyEvent.KEYCODE_DPAD_LEFT, fresh = e.getRepeatCount() == 0;
        View at = getCurrentFocus();
        if (search.hasFocus()) {
            if (up || left && search.getSelectionStart() <= 0) { openMenu(); return true; }
            if (down) { if (!rows.rows().isEmpty()) enter(); return true; }
        } else if (rows.hasFocus()) {
            if (up && rows.getSelectedPosition() <= 0) { if (fresh) { if (tab.equals(SEARCH)) { search.requestFocus(); spot.show(null, null); } else openMenu(); } return true; }
            if (left && rows.atStart()) { if (fresh) openMenu(); return true; }
            if (k == KeyEvent.KEYCODE_MENU && fresh && at instanceof Card && at.getTag() instanceof Item) { hold(null, (Item) at.getTag()); return true; }
        } else if (up || down || left) { openMenu(); return true; }
        return super.dispatchKeyEvent(e);
    }
    @Override public void onBackPressed() {
        // Back walks outward: categories, menu; then Home, then out. In a grid it returns to the rows first.
        if (menu.isOpen()) {
            if (menu.back()) return;
            if (!tab.equals(HOME)) { open(HOME); return; }
            moveTaskToBack(true);
            return;
        }
        if (group != null) { leaveGrid(); return; }
        openMenu();
    }
}
