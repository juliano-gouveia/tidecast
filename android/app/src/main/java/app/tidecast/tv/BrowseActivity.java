package app.tidecast.tv;

import android.app.*;
import android.content.Intent;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import java.text.Normalizer;
import java.util.*;

/** The main screen: a picture that fills it, rows at its foot, and the menu at the left. */
public final class BrowseActivity extends Activity implements Rows.Host {
    static final String SEARCH = "search", HOME = "home", FAVS = "favs";
    private static final String CONTINUE = "continue";
    private String tab = HOME;
    private String group, kind; // the category that fills the screen, or null while the rows show
    Stage stage;
    SideMenu menu;
    private Rows rows;
    private Grid grid;
    private TextView where, note;
    private EditText search;
    private Ui.Theme dressed; // the theme this screen was drawn in
    private boolean refreshing, untouched = true;
    private Library preloaded;
    private long notBefore;
    private int loadId;
    private final Runnable clock = this::clock, searchSoon = this::search;

    @Override protected void onCreate(Bundle b) {
        Ui.dress(this);
        dressed = Ui.theme;
        super.onCreate(b);
        if (App.library == null) { finish(); return; }
        FrameLayout page = new FrameLayout(this);
        page.addView(stage = new Stage(this), new FrameLayout.LayoutParams(Ui.FILL, Ui.FILL));
        page.addView(rows = new Rows(this, this), new FrameLayout.LayoutParams(Ui.FILL, Ui.FILL));
        FrameLayout.LayoutParams gp = new FrameLayout.LayoutParams(Ui.FILL, Ui.FILL);
        gp.topMargin = Ui.dp(this, 142);
        page.addView(grid = new Grid(this), gp);
        search = Ui.search(this, "Channels, movies and series", searchSoon, () -> { if (!rows.rows().isEmpty()) { rows.home(); rows.requestFocus(); } });
        search.setTextSize(30);
        search.setTypeface(android.graphics.Typeface.create("sans-serif-black", android.graphics.Typeface.NORMAL));
        FrameLayout.LayoutParams sp = new FrameLayout.LayoutParams(Ui.dp(this, 848), Ui.WRAP);
        sp.topMargin = Ui.dp(this, 64); sp.leftMargin = Ui.dp(this, 56);
        page.addView(search, sp);
        note = Ui.text(this, "", 19, Ui.DIM);
        note.setGravity(Gravity.CENTER);
        note.setLineSpacing(0, 1.25f);
        page.addView(note, new FrameLayout.LayoutParams(Ui.FILL, Ui.FILL));
        where = Ui.strong(this, "", 15);
        where.setShadowLayer(8, 0, 1, 0x99000000);
        Ui.icon(where, R.drawable.back);
        where.setGravity(Gravity.CENTER_VERTICAL);
        FrameLayout.LayoutParams wp = new FrameLayout.LayoutParams(Ui.WRAP, Ui.WRAP);
        wp.leftMargin = Ui.dp(this, 36); wp.topMargin = Ui.dp(this, 28);
        page.addView(where, wp);
        ImageView badge = Ui.badge(this);
        if (badge != null) {
            FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(Ui.dp(this, 60), Ui.dp(this, 60), Gravity.TOP | Gravity.RIGHT);
            bp.topMargin = Ui.dp(this, 26); bp.rightMargin = Ui.dp(this, 48);
            page.addView(badge, bp);
        }
        page.addView(menu = new SideMenu(this), new FrameLayout.LayoutParams(Ui.FILL, Ui.FILL));
        setContentView(page);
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
        rows.forget(); stage.show(null);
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
        stage.show(null);
        App.ui.removeCallbacks(searchSoon);
        lay();
        if (name.equals(SEARCH)) { search.setText(""); App.ui.removeCallbacks(searchSoon); note.setText("Results show up here as you type."); search.requestFocus(); search.performClick(); warm(); return; }
        note.setText("Loading…");
        build();
    }
    private static String label(String tab) { return tab.equals(SEARCH) ? "Search" : tab.equals(HOME) ? "Home" : tab.equals(FAVS) ? "My List" : tab.equals(Item.LIVE) ? "Live TV" : tab.equals(Item.MOVIES) ? "Movies" : "Series"; }

    /** Shows the parts that are used now. */
    private void lay() {
        boolean find = tab.equals(SEARCH), wall = group != null;
        grid.setVisibility(wall ? View.VISIBLE : View.GONE);
        rows.setVisibility(wall ? View.GONE : View.VISIBLE);
        stage.setVisibility(find && !wall ? View.GONE : View.VISIBLE);
        stage.grid(wall);
        search.setVisibility(find && !wall ? View.VISIBLE : View.GONE);
        where.setText(wall ? label(kind) + "   ·   " + (group.isEmpty() ? "Everything" : Names.tidy(group)) : label(tab));
        note.setText("");
        FrameLayout.LayoutParams p = (FrameLayout.LayoutParams) rows.getLayoutParams();
        p.topMargin = Ui.dp(this, find ? 142 : Stage.LINE);
        rows.setLayoutParams(p);
    }

    /** Fills the screen with one category. */
    void browse(String kind, String group) {
        this.kind = kind; this.group = group;
        List<Item> all = App.library.peek(kind);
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
        stage.show(null);
        rows.requestFocus();
        again();
        rows.tell();
    }

    private static List<String> kinds(Profile p) {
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
            for (String k : need) { List<Item> l = p.peek(k); if (l != null) have.put(k, l); }
            for (String k : need) {
                if (id != loadId) return null;
                if (!have.isEmpty()) post(id, make(at, p, have), true, null);
                if (have.containsKey(k)) continue;
                try { have.put(k, p.load(k)); } catch (Provider.Problem e) { problem = e.getMessage(); }
            }
            post(id, make(at, p, have), false, have.isEmpty() ? problem : null);
            return null;
        }, (x, error) -> {
            if (isDestroyed() || id != loadId) return;
            if (error != null) { note.setText(error + "\nPress the section again to retry."); return; }
            warm();
        });
    }
    private void post(int id, List<Rows.Row> list, boolean more, String problem) {
        Set<String> favs = App.favourites(this);
        App.ui.post(() -> {
            if (id != loadId || isDestroyed()) return;
            if (list.isEmpty()) {
                if (more) return;
                rows.forget(); stage.show(null);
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
    private List<Rows.Row> make(String at, Library p, Map<String, List<Item>> have) {
        List<Rows.Row> out = new ArrayList<>();
        Map<String, Item> mine = new HashMap<>();
        Set<String> favs = App.favourites(this);
        List<String> seen = p.who.recent ? App.recent(this, p.who) : new ArrayList<>();
        Set<String> wanted = new HashSet<>(favs);
        wanted.addAll(seen);
        for (List<Item> l : have.values()) for (Item i : l) if (wanted.contains(i.full())) mine.put(i.full(), i);
        List<Item> go = new ArrayList<>(), channels = new ArrayList<>(), liked = new ArrayList<>(), likedLive = new ArrayList<>(), watched = new ArrayList<>();
        for (String k : seen) {
            Item i = mine.get(k);
            if (i == null) continue;
            if (i.live()) channels.add(i);
            else { watched.add(i); if (App.progress(this, i) > 0 || i.kind.equals(Item.SERIES)) go.add(i); }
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
        add(out, Rows.Row.of(CONTINUE, "Continue watching", go).wide());
        if (home || at.equals(Item.LIVE)) {
            add(out, Rows.Row.of("recent.live", "Recent channels", channels));
            add(out, Rows.Row.of("favs.live", "Favourite channels", likedLive));
        }
        add(out, Rows.Row.of("favs", "My List", liked));
        for (String kind : home ? Arrays.asList(Item.MOVIES, Item.SERIES, Item.LIVE) : Collections.singletonList(at)) {
            if (!have.containsKey(kind)) continue;
            Map<String, List<Item>> all = groups(have.get(kind));
            int n = 0;
            for (String g : order(kind, all)) {
                if (home && ++n > 4) break;
                String title =  Names.tidy(g);
                Rows.Row row = Rows.Row.of(kind + "/" + g, title, all.get(g));
                add(out, home && n == 1 ? row.wide() : row);
            }
        }
        return out;
    }
    private static void add(List<Rows.Row> out, Rows.Row r) { if (!r.items.isEmpty()) out.add(r); }
    private static Map<String, List<Item>> groups(List<Item> all) {
        Map<String, List<Item>> m = new LinkedHashMap<>();
        for (Item i : all) { if (i.live() && Names.heading(i.name)) continue; List<Item> l = m.get(i.group); if (l == null) m.put(i.group, l = new ArrayList<>()); l.add(i); }
        return m;
    }
    private List<String> order(String kind, Map<String, List<Item>> all) {
        List<String> names = new ArrayList<>(all.keySet());
        Categories.sort(this, kind, names, new HashSet<>());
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
    @Override public void highlight(Rows.Row r, Item i) { if (group == null && !tab.equals(SEARCH)) stage.show(i); }
    @Override public void open(Rows.Row r, Item i) {
        if (i.live()) { channel(i); return; }
        if (r.key.equals(CONTINUE) && i.kind.equals(Item.MOVIES)) { stage.quiet(); App.series = null; App.queue = Collections.singletonList(i); App.index = 0; PlayerActivity.start(this, App.position(this, i)); return; }
        details(i);
    }
    @Override public void hold(Rows.Row r, Item i) { star(i); rows.star(i, App.favourites(this)); }
    void choose(List<Item> shown, int at) { Item i = shown.get(at); if (i.live()) channel(i); else details(i); }
    private void details(Item i) { App.title = i; startActivity(new Intent(this, DetailsActivity.class)); }
    /** Up and Down in the player stay in the channel's own category, also when it was opened from another row or a search. */
    private void channel(Item i) {
        App.series = null;
        List<Item> all = App.library.peek(Item.LIVE);
        App.queue = all == null ? new ArrayList<>() : in(all, i.group);
        App.index = -1;
        for (int n = 0; n < App.queue.size() && App.index < 0; n++) if (App.queue.get(n).full().equals(i.full())) App.index = n;
        if (App.index < 0) { App.queue.add(0, i); App.index = 0; } // a heading that was kept as a favourite
        stage.hand(i);
        PlayerActivity.start(this, 0);
    }
    void star(Item i) { Toast.makeText(this, App.toggleFavourite(this, i) ? "Added to My List" : "Removed from My List", Toast.LENGTH_SHORT).show(); }
    void hideGroup(String kind, String g) {
        SettingsActivity.guard(this, () -> new Sheet(this).setMessage("Hide \"" + g + "\" for " + App.who.name + "? You can show it again in Settings, under the source's name.")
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
        Updater.resumed(this);
        if (App.changed) { reload(); return; }
        stage.reset();
        if (group != null && kind.equals(Item.LIVE) && App.index < App.queue.size() && App.queue.get(App.index).live()) grid.select(App.queue.get(App.index).full());
        if (rows.getChildCount() > 0) again(); // what was watched or kept meanwhile
        if (menu.isOpen()) menu.sections(); else stage.wake();
    }
    @Override protected void onPause() { super.onPause(); App.ui.removeCallbacks(clock); Updater.paused(this); if (stage != null) stage.quiet(); }
    @Override protected void onStop() { super.onStop(); if (isFinishing()) Streams.take(null); }
    @Override protected void onDestroy() { super.onDestroy(); if (stage != null) stage.stop(); }

    // ---- remote ----
    void openMenu() {
        if (menu.isOpen()) return;
        android.graphics.Bitmap frost = stage.frost();
        menu.open(frost);
        if (frost == null) clear(0); // over a running channel only the picture stays, text would show through the glass
    }
    private void clear(float to) { for (View v : new View[]{rows, grid, where, stage.words}) v.animate().alpha(to).setDuration(200).start(); }
    /** Called by the menu whenever it closes. */
    void menuClosed() { clear(1); }
    void closeMenu() {
        if (tab.equals(SEARCH) && group == null && rows.rows().isEmpty()) { menu.close(); search.requestFocus(); return; }
        if (group == null && rows.rows().isEmpty() || group != null && grid.isEmpty()) return; // nothing to go to
        menu.close();
        if (group != null) grid.requestFocus(); else rows.requestFocus();
        stage.wake();
    }
    @Override public boolean dispatchKeyEvent(KeyEvent e) {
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
            if (down) { if (!rows.rows().isEmpty()) rows.requestFocus(); return true; }
        } else if (rows.hasFocus()) {
            if (up && rows.getSelectedPosition() <= 0) { if (fresh) { if (tab.equals(SEARCH)) search.requestFocus(); else openMenu(); } return true; }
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
