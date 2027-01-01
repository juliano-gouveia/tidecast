package app.tidecast.tv;

import android.app.*;
import android.content.*;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import java.util.*;

/** Settings of the open profile, and a few for the whole app. */
public final class SettingsActivity extends Activity {
    private static final String[] KINDS = {Item.LIVE, Item.MOVIES, Item.SERIES}, KIND_NAMES = {"channel", "movie", "series"};
    private static final int[] HOURS = {3, 6, 12, 24, 0};
    private static final int ID = 0x7000; // of the first tile
    private FrameLayout root;
    private LinearLayout list; // the rows of the open section
    private int section = -1, tile; // the open one, or -1, and the tile to highlight
    private Profile who;
    private int start; // the row to highlight after the theme changed

    /** Opens settings, asking for the code first if this profile wants that. */
    static void open(Activity a) { guard(a, () -> a.startActivity(new Intent(a, SettingsActivity.class))); }
    static void guard(Activity a, Runnable ok) { if (App.who.askSettings) Pin.guard(a, App.who, "Code to change settings", ok); else ok.run(); }

    @Override protected void onCreate(Bundle b) {
        Ui.dress(this);
        super.onCreate(b);
        who = App.who;
        if (who == null) { finish(); return; }
        if (b != null) start = b.getInt("row");
        int was = b == null ? -1 : b.getInt("section", -1);
        setContentView(root = new FrameLayout(this));
        show(was, false);
    }
    @Override protected void onResume() { super.onResume(); if (who != null) { if (section < 0) show(-1, false); else draw(); } }
    @Override protected void onSaveInstanceState(Bundle b) { super.onSaveInstanceState(b); b.putInt("section", section); if (list != null) b.putInt("row", at()); }
    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        if (e.getKeyCode() != KeyEvent.KEYCODE_BACK || section < 0) return super.dispatchKeyEvent(e);
        if (e.getAction() == KeyEvent.ACTION_UP && !e.isCanceled()) show(-1, true);
        return true;
    }

    // ---- the sections ----
    private static final int SOURCES = 0, LISTS = 1, PLAYBACK = 2, PROFILE = 3, LOOK = 4, UPDATES = 5;
    private static final String[] NAMES = {"Sources", "Home and lists", "Playback", "Profile and code", "Look and opening", "Updates"};
    private static final int[] ICONS = {R.drawable.source, R.drawable.home, R.drawable.play, R.drawable.profile, R.drawable.look, R.drawable.update};

    /** One section, or the tiles of all of them for -1. */
    private void show(int to, boolean move) {
        int from = section >= 0 ? section : tile;
        section = to;
        list = null;
        root.removeAllViews();
        View page = to < 0 ? tiles() : rows();
        root.addView(page, new FrameLayout.LayoutParams(Ui.FILL, Ui.FILL));
        if (to < 0) { tile = from; root.findViewById(ID + from).requestFocus(); } else draw();
        if (!move) return;
        page.setAlpha(0); page.setTranslationX(Ui.dp(this, to < 0 ? -28 : 28));
        page.animate().alpha(1).translationX(0).setDuration(200).setInterpolator(new android.view.animation.DecelerateInterpolator(2)).start();
    }
    private LinearLayout me() {
        LinearLayout me = Ui.box(this, LinearLayout.HORIZONTAL);
        me.setGravity(Gravity.CENTER_VERTICAL);
        me.addView(Ui.face(this, who, 34, 17), Ui.lp(Ui.dp(this, 34), Ui.dp(this, 34), 0));
        TextView name = Ui.strong(this, who.name, 18);
        name.setPadding(Ui.dp(this, 14), 0, 0, 0);
        me.addView(name);
        return me;
    }
    private View tiles() {
        LinearLayout page = Ui.box(this, LinearLayout.VERTICAL);
        int side = Ui.dp(this, 56), gap = Ui.dp(this, 14);
        page.setPadding(side, Ui.dp(this, 48), side - gap, 0);
        page.setClipChildren(false); page.setClipToPadding(false);
        LinearLayout head = Ui.box(this, LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(0, 0, gap, Ui.dp(this, 28));
        head.addView(Ui.display(this, "Settings", 40), Ui.lp(0, Ui.WRAP, 1));
        head.addView(me());
        ImageView badge = Ui.badge(this);
        if (badge != null) { LinearLayout.LayoutParams bp = Ui.lp(Ui.dp(this, 52), Ui.dp(this, 52), 0); bp.leftMargin = Ui.dp(this, 20); head.addView(badge, bp); }
        page.addView(head, Ui.lp(Ui.FILL, Ui.dp(this, 88), 0));
        for (int y = 0; y < 2; y++) {
            LinearLayout line = Ui.box(this, LinearLayout.HORIZONTAL);
            line.setClipChildren(false); line.setClipToPadding(false);
            for (int x = 0; x < 3; x++) {
                LinearLayout.LayoutParams p = Ui.lp(0, Ui.FILL, 1);
                p.rightMargin = gap;
                line.addView(tile(y * 3 + x), p);
            }
            LinearLayout.LayoutParams lp = Ui.lp(Ui.FILL, Ui.dp(this, 158), 0);
            lp.bottomMargin = gap;
            page.addView(line, lp);
        }
        return page;
    }
    private View tile(int n) {
        LinearLayout t = Ui.box(this, LinearLayout.VERTICAL);
        t.setId(ID + n);
        t.setFocusable(true); t.setClickable(true);
        t.setDefaultFocusHighlightEnabled(false);
        t.setBackground(Ui.card(this, Ui.card(), Ui.lit()));
        int p = Ui.dp(this, 20);
        t.setPadding(p, p, p, p);
        ImageView icon = new ImageView(this);
        icon.setImageResource(ICONS[n]);
        icon.setImageTintList(android.content.res.ColorStateList.valueOf(Ui.ACCENT));
        LinearLayout.LayoutParams ip = Ui.lp(Ui.dp(this, 34), Ui.dp(this, 34), 0);
        ip.leftMargin = -Ui.dp(this, 5); // the drawings have a margin of their own
        t.addView(icon, ip);
        t.addView(new Space(this), Ui.lp(0, 0, 1));
        t.addView(Ui.strong(this, NAMES[n], 19));
        TextView now = Ui.text(this, about(n), 14, Ui.DIM);
        now.setPadding(0, Ui.dp(this, 2), 0, 0);
        Ui.oneLine(now);
        t.addView(now);
        Ui.grow(t, 1.05f);
        t.setOnClickListener(v -> show(n, true));
        return t;
    }
    /** What a section is set to, in a few words. */
    private String about(int n) {
        SharedPreferences prefs = App.prefs(this);
        switch (n) {
            case SOURCES: {
                List<String> mine = new ArrayList<>();
                for (Source s : App.sources(this)) if (who.sources.contains(s.id)) mine.add(s.name);
                return mine.isEmpty() ? "None yet" : mine.size() == 1 ? mine.get(0) : mine.size() + " sources" + (who.merge ? ", merged" : "");
            }
            case LISTS: return "Starts with " + startName();
            case PLAYBACK: return who.next ? "Next episode plays by itself" : "Stops after each episode";
            case PROFILE: return who.hasCode() ? "Code is on" : "No code";
            case LOOK: return Ui.theme.name + " theme";
            default: return "Version " + Updater.version(this);
        }
    }
    private List<String> starts() {
        List<String> l = new ArrayList<>(Arrays.asList(BrowseActivity.HOME, Item.LIVE, BrowseActivity.FAVS));
        if (who.movies) l.add(Item.MOVIES);
        if (who.series) l.add(Item.SERIES);
        return l;
    }
    private String startName() { return BrowseActivity.label(starts().contains(who.start) ? who.start : BrowseActivity.HOME); }

    private View rows() {
        LinearLayout page = Ui.box(this, LinearLayout.HORIZONTAL);
        LinearLayout left = Ui.box(this, LinearLayout.VERTICAL);
        left.setPadding(Ui.dp(this, 56), Ui.dp(this, 56), Ui.dp(this, 24), 0);
        ImageView icon = new ImageView(this);
        icon.setImageResource(ICONS[section]);
        icon.setImageTintList(android.content.res.ColorStateList.valueOf(Ui.ACCENT));
        LinearLayout.LayoutParams ip = Ui.lp(Ui.dp(this, 44), Ui.dp(this, 44), 0);
        ip.leftMargin = -Ui.dp(this, 6);
        left.addView(icon, ip);
        TextView title = Ui.display(this, NAMES[section], 34);
        title.setPadding(0, Ui.dp(this, 16), 0, Ui.dp(this, 22));
        left.addView(title);
        left.addView(me());
        ImageView badge = Ui.badge(this);
        if (badge != null) {
            LinearLayout.LayoutParams bp = Ui.lp(Ui.dp(this, 150), Ui.dp(this, 150), 0);
            bp.topMargin = Ui.dp(this, 48);
            left.addView(badge, bp);
        }
        page.addView(left, Ui.lp(Ui.dp(this, 330), Ui.FILL, 0));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(list = Ui.box(this, LinearLayout.VERTICAL));
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setVerticalFadingEdgeEnabled(true); scroll.setFadingEdgeLength(Ui.dp(this, 60));
        list.setPadding(0, Ui.dp(this, 52), Ui.dp(this, 56), Ui.dp(this, 60));
        page.addView(scroll, Ui.lp(0, Ui.FILL, 1));
        return page;
    }

    private int at() {
        for (int i = 0; i < list.getChildCount(); i++) if (list.getChildAt(i).hasFocus()) return i;
        return start;
    }

    private void row(String label, String value, Runnable click) {
        LinearLayout r = Ui.box(this, LinearLayout.HORIZONTAL);
        r.setFocusable(true); r.setClickable(true);
        r.setBackground(Ui.focusable(this));
        r.setPadding(Ui.dp(this, 18), Ui.dp(this, 12), Ui.dp(this, 18), Ui.dp(this, 12));
        TextView l = Ui.text(this, label, 17, Ui.TEXT), v = Ui.text(this, value, 17, Ui.DIM);
        l.setTextColor(Ui.textColors(Ui.alpha(Ui.TEXT, 0xD0))); v.setTextColor(Ui.textColors(Ui.DIM));
        l.setDuplicateParentStateEnabled(true); v.setDuplicateParentStateEnabled(true);
        r.addView(l, Ui.lp(0, Ui.WRAP, 1)); r.addView(v);
        r.setOnClickListener(x -> click.run());
        LinearLayout.LayoutParams p = Ui.lp(Ui.FILL, Ui.WRAP, 0);
        list.addView(r, p);
    }
    private interface Set1 { void set(boolean on); }
    private void toggle(String label, boolean on, Set1 set) { row(label, on ? "On" : "Off", () -> { set.set(!on); keep(); }); }
    private void keep() { App.save(this, who); App.changed = true; draw(); }

    private void draw() {
        if (list == null) return;
        int at = at();
        start = 0;
        list.removeAllViews();
        SharedPreferences prefs = App.prefs(this);

        if (section == SOURCES) {
            for (Source s : App.sources(this)) if (who.sources.contains(s.id)) row(s.name, "Hide, rename or remove", () -> source(s));
            row("Add a source", "", () -> startActivity(new Intent(this, SourceActivity.class)));
            toggle("Merge sources into one list", who.merge, on -> who.merge = on);
            row("Put categories back in the source's order", "", () -> new Sheet(this).setMessage("Remove all pins and your own order of categories?")
                    .setPositiveButton("Remove", (d, w) -> { App.clearOrder(this, who); App.changed = true; Updater.say(this, "Done."); }).setNegativeButton("Keep", null).open());
            int h = prefs.getInt("refreshHours", 6);
            row("Refresh lists", h == 0 ? "Only when asked" : "Every " + h + " hours", () -> {
                int i = 0;
                while (i < HOURS.length - 1 && HOURS[i] != h) i++;
                prefs.edit().putInt("refreshHours", HOURS[(i + 1) % HOURS.length]).apply();
                draw();
            });
        }
        if (section == LISTS) {
            List<String> starts = starts();
            int now = Math.max(0, starts.indexOf(who.start));
            row("Start with", startName(), () -> { who.start = starts.get((now + 1) % starts.size()); keep(); });
            toggle("Show Movies", who.movies, on -> { who.movies = on; if (!on && who.start.equals(Item.MOVIES)) who.start = BrowseActivity.HOME; });
            toggle("Show Series", who.series, on -> { who.series = on; if (!on && who.start.equals(Item.SERIES)) who.start = BrowseActivity.HOME; });
            toggle("Sort lists A to Z", who.sort, on -> who.sort = on);
            toggle("Recently watched", who.recent, on -> who.recent = on);
            row("Clear recently watched", "", () -> new Sheet(this).setMessage("Clear the recently watched list of " + who.name + "?")
                    .setPositiveButton("Clear", (d, w) -> { App.clearRecent(this, who); App.changed = true; Updater.say(this, "Cleared."); }).setNegativeButton("Keep", null).open());
        }
        if (section == PLAYBACK) {
            toggle("Play the next episode automatically", who.next, on -> who.next = on);
            toggle("Catch up to live by playing slightly faster", who.catchUp, on -> who.catchUp = on);
            boolean moving = prefs.getBoolean("livePicture", true);
            row("Play the highlighted channel in its card", moving ? "On" : "Off", () -> { prefs.edit().putBoolean("livePicture", !moving).apply(); draw(); });
        }
        if (section == PROFILE) {
            row("Name", who.name, () -> Ui.ask(this, "Name of this profile", who.name, n -> { who.name = n; keep(); }));
            row("Code", who.hasCode() ? "Change" : "None", () -> Pin.choose(this, code -> {
                boolean first = !who.hasCode();
                who.setCode(code);
                if (first) who.askOpen = true;
                keep();
                if (first) new Sheet(this).setMessage("Remember this code. There is no way to look it up: if it is lost, the only fix is clearing Tidecast's data in the Fire TV settings, which removes everything.")
                        .setPositiveButton("OK", null).open();
            }));
            if (who.hasCode()) {
                toggle("Ask for the code to open this profile", who.askOpen, on -> who.askOpen = on);
                toggle("Ask for the code to change its settings and sources", who.askSettings, on -> who.askSettings = on);
                row("Remove the code", "", () -> Pin.guard(this, who, "Enter the current code", () -> { who.setCode(null); keep(); }));
            }
            if (android.os.Build.MANUFACTURER.equalsIgnoreCase("Amazon")) row("Lock all of Tidecast with the Fire TV PIN", "", () ->
                    new Sheet(this).setMessage("Fire TV can ask for its own PIN before any app opens. In the Fire TV settings, choose Preferences, then Parental Controls, and turn on PIN protection for app launches.\n\nIt covers every app. Tidecast cannot use that PIN for its own profiles, so those have a Tidecast code.")
                            .setPositiveButton("Open Fire TV settings", (d, w) -> { try { startActivity(new Intent(android.provider.Settings.ACTION_SETTINGS)); } catch (ActivityNotFoundException e) { Updater.say(this, "Open the settings from the Home screen."); } })
                            .setNegativeButton("Close", null).open());
            toggle("Open this profile without asking who is watching", who.auto, on -> who.auto = on);
            row("Delete this profile", "", () -> Pin.guard(this, who, "Code for " + who.name, () -> LoginActivity.delete(this, who, () -> {
                startActivity(new Intent(this, LoginActivity.class).putExtra(LoginActivity.SWITCH, true).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP));
                finish();
            })));
        }
        if (section == LOOK) {
            row("Theme", Ui.theme.name, () -> {
                java.util.List<Ui.Theme> all = Ui.themes(this);
                String[] themes = new String[all.size()];
                int current = 0;
                for (int i = 0; i < themes.length; i++) { themes[i] = all.get(i).name; if (all.get(i) == Ui.theme) current = i; }
                new Sheet(this).setTitle("Theme").setSingleChoiceItems(themes, current, (d, n) -> {
                    prefs.edit().putString("theme", all.get(n).id).apply();
                    d.dismiss();
                    recreate();
                }).open();
            });
            int opening = prefs.getInt("opening", Splash.FULL);
            row("When Tidecast opens", opening == Splash.FULL ? "Logo and sound" : opening == Splash.SILENT ? "Logo, no sound" : "Straight in", () -> { prefs.edit().putInt("opening", (opening + 1) % 3).apply(); draw(); });
        }
        if (section == UPDATES) {
            boolean up = prefs.getBoolean("updateOnOpen", true);
            row("Check for updates when Tidecast opens", up ? "On" : "Off", () -> { prefs.edit().putBoolean("updateOnOpen", !up).apply(); draw(); });
            row("Check for updates now", "Version " + Updater.version(this), () -> Updater.check(this, true));
        }

        View to = list.getChildAt(Math.min(at, list.getChildCount() - 1));
        to.requestFocus();
    }

    private void source(Source s) {
        new Sheet(this).setTitle(s.name)
                .setItems(new String[]{"Hide channel categories", "Hide movie categories", "Hide series categories", "Rename", "Remove from this profile"}, (d, n) -> {
                    if (n < 3) categories(s, n);
                    else if (n == 3) Ui.ask(this, "Name of this source", s.name, name -> { s.name = name; App.saveSource(this, s); App.changed = true; draw(); });
                    else new Sheet(this).setMessage("Remove \"" + s.name + "\" from " + who.name + ", with its favourites here?")
                            .setPositiveButton("Remove", (x, w) -> { App.removeSource(this, who, s.id); App.changed = true; draw(); }).setNegativeButton("Keep", null).open();
                }).open();
    }

    /** Ticked categories are shown, the others are hidden from this profile. */
    private void categories(Source s, int n) {
        Sheet wait = new Sheet(this).setMessage("Loading categories…").open();
        Provider[] open = {null};
        if (App.library != null) for (Provider p : App.library.providers()) if (p.source.id.equals(s.id)) open[0] = p;
        App.run(() -> {
            if (open[0] == null) { open[0] = new Provider(s); open[0].connect(); }
            Set<String> g = new LinkedHashSet<>();
            for (Item i : open[0].load(KINDS[n])) g.add(i.group);
            return new ArrayList<>(g);
        }, (groups, error) -> {
            if (isDestroyed() || !wait.isShowing()) return;
            wait.dismiss();
            if (error != null || groups.isEmpty()) { Updater.say(this, error != null ? error : s.name + " has no " + KIND_NAMES[n] + " categories."); return; }
            String start = s.id + "|" + KINDS[n] + "|";
            Set<String> hidden = App.hidden(this, who);
            String[] names = groups.toArray(new String[0]);
            boolean[] shown = new boolean[names.length];
            boolean any = false;
            for (int i = 0; i < names.length; i++) any |= shown[i] = !hidden.contains(start + names[i]);
            boolean all = any;
            new Sheet(this).setTitle("Ticked " + KIND_NAMES[n] + " categories are shown")
                    .setMultiChoiceItems(names, shown, (d, i, on) -> {
                        if (on) hidden.remove(start + names[i]); else hidden.add(start + names[i]);
                        App.hide(this, who, hidden);
                    })
                    .setNeutralButton(all ? "Hide all" : "Show all", (d, w) -> {
                        for (String g : names) if (all) hidden.add(start + g); else hidden.remove(start + g);
                        App.hide(this, who, hidden);
                        categories(s, n);
                    })
                    .setPositiveButton("Done", null).open();
        });
    }
}
