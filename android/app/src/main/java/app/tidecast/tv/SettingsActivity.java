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
    private LinearLayout list;
    private Profile who;

    /** Opens settings, asking for the code first if this profile wants that. */
    static void open(Activity a) { guard(a, () -> a.startActivity(new Intent(a, SettingsActivity.class))); }
    static void guard(Activity a, Runnable ok) { if (App.who.askSettings) Pin.guard(a, App.who, "Code to change settings", ok); else ok.run(); }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        who = App.who;
        if (who == null) { finish(); return; }
        LinearLayout page = Ui.box(this, LinearLayout.VERTICAL);
        int pad = Ui.dp(this, 48);
        page.setPadding(pad, Ui.dp(this, 26), pad, 0);
        page.addView(Ui.title(this, "Settings for " + who.name, 26));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(list = Ui.box(this, LinearLayout.VERTICAL));
        page.addView(scroll, Ui.lp(Ui.FILL, 0, 1));
        setContentView(page);
    }
    @Override protected void onResume() { super.onResume(); if (who != null) draw(); }

    private void head(String s) {
        TextView t = Ui.title(this, s, 15);
        t.setTextColor(Ui.ACCENT);
        t.setPadding(Ui.dp(this, 14), Ui.dp(this, 16), 0, Ui.dp(this, 4));
        list.addView(t);
    }
    private void row(String label, String value, Runnable click) {
        LinearLayout r = Ui.box(this, LinearLayout.HORIZONTAL);
        r.setFocusable(true); r.setClickable(true);
        r.setBackground(Ui.focusable(this, android.graphics.Color.TRANSPARENT));
        r.setPadding(Ui.dp(this, 14), Ui.dp(this, 9), Ui.dp(this, 14), Ui.dp(this, 9));
        TextView l = Ui.text(this, label, 17, Ui.TEXT), v = Ui.text(this, value, 17, Ui.DIM);
        l.setTextColor(Ui.textColors(Ui.TEXT)); v.setTextColor(Ui.textColors(Ui.DIM));
        l.setDuplicateParentStateEnabled(true); v.setDuplicateParentStateEnabled(true);
        r.addView(l, Ui.lp(0, Ui.WRAP, 1)); r.addView(v);
        r.setOnClickListener(x -> click.run());
        list.addView(r);
    }
    private interface Set1 { void set(boolean on); }
    private void toggle(String label, boolean on, Set1 set) { row(label, on ? "On" : "Off", () -> { set.set(!on); keep(); }); }
    private void keep() { App.save(this, who); App.changed = true; draw(); }

    private void draw() {
        int at = 0;
        for (int i = 0; i < list.getChildCount(); i++) if (list.getChildAt(i).hasFocus()) at = i;
        list.removeAllViews();
        SharedPreferences prefs = App.prefs(this);

        head("Sources");
        for (Source s : App.sources(this)) if (who.sources.contains(s.id)) row(s.name, "Hide, rename or remove", () -> source(s));
        row("Add a source", "", () -> startActivity(new Intent(this, SourceActivity.class)));
        toggle("Merge sources into one list", who.merge, on -> who.merge = on);

        row("Put categories back in the source's order", "", () -> new AlertDialog.Builder(this).setMessage("Remove all pins and your own order of categories?")
                .setPositiveButton("Remove", (d, w) -> { App.clearOrder(this, who); App.changed = true; Updater.say(this, "Done."); }).setNegativeButton("Keep", null).show());

        head("Watching");
        toggle("Recently watched", who.recent, on -> who.recent = on);
        row("Clear recently watched", "", () -> new AlertDialog.Builder(this).setMessage("Clear the recently watched list of " + who.name + "?")
                .setPositiveButton("Clear", (d, w) -> { App.clearRecent(this, who); App.changed = true; Updater.say(this, "Cleared."); }).setNegativeButton("Keep", null).show());
        toggle("Show Movies", who.movies, on -> { who.movies = on; if (!on && who.start.equals(Item.MOVIES)) who.start = Item.LIVE; });
        toggle("Show Series", who.series, on -> { who.series = on; if (!on && who.start.equals(Item.SERIES)) who.start = Item.LIVE; });
        List<String> starts = new ArrayList<>(Arrays.asList(Item.LIVE, BrowseActivity.FAVS)), names = new ArrayList<>(Arrays.asList("Live", "Favourites"));
        if (who.movies) { starts.add(Item.MOVIES); names.add("Movies"); }
        if (who.series) { starts.add(Item.SERIES); names.add("Series"); }
        int now = Math.max(0, starts.indexOf(who.start));
        row("Start with", names.get(now), () -> { who.start = starts.get((now + 1) % starts.size()); keep(); });
        toggle("Sort lists A to Z", who.sort, on -> who.sort = on);
        toggle("Play the next episode automatically", who.next, on -> who.next = on);
        toggle("Catch up to live by playing slightly faster", who.catchUp, on -> who.catchUp = on);

        head("Profile and code");
        row("Name", who.name, () -> Ui.ask(this, "Name of this profile", who.name, n -> { who.name = n; keep(); }));
        row("Code", who.hasCode() ? "Change" : "None", () -> Pin.choose(this, code -> {
            boolean first = !who.hasCode();
            who.setCode(code);
            if (first) who.askOpen = true;
            keep();
            if (first) new AlertDialog.Builder(this).setMessage("Remember this code. There is no way to look it up: if it is lost, the only fix is clearing Tidecast's data in the Fire TV settings, which removes everything.")
                    .setPositiveButton("OK", null).show();
        }));
        if (who.hasCode()) {
            toggle("Ask for the code to open this profile", who.askOpen, on -> who.askOpen = on);
            toggle("Ask for the code to change its settings and sources", who.askSettings, on -> who.askSettings = on);
            row("Remove the code", "", () -> Pin.guard(this, who, "Enter the current code", () -> { who.setCode(null); keep(); }));
        }
        if (android.os.Build.MANUFACTURER.equalsIgnoreCase("Amazon")) row("Lock all of Tidecast with the Fire TV PIN", "", () ->
                new AlertDialog.Builder(this).setMessage("Fire TV can ask for its own PIN before any app opens. In the Fire TV settings, choose Preferences, then Parental Controls, and turn on PIN protection for app launches.\n\nIt covers every app. Tidecast cannot use that PIN for its own profiles, so those have a Tidecast code.")
                        .setPositiveButton("Open Fire TV settings", (d, w) -> { try { startActivity(new Intent(android.provider.Settings.ACTION_SETTINGS)); } catch (ActivityNotFoundException e) { Updater.say(this, "Open the settings from the Home screen."); } })
                        .setNegativeButton("Close", null).show());
        toggle("Open this profile without asking who is watching", who.auto, on -> who.auto = on);
        row("Delete this profile", "", () -> Pin.guard(this, who, "Code for " + who.name, () -> LoginActivity.delete(this, who, () -> {
            startActivity(new Intent(this, LoginActivity.class).putExtra(LoginActivity.SWITCH, true).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP));
            finish();
        })));

        head("Tidecast on this device");
        int h = prefs.getInt("refreshHours", 6);
        row("Refresh lists", h == 0 ? "Only when asked" : "Every " + h + " hours", () -> {
            int i = 0;
            while (i < HOURS.length - 1 && HOURS[i] != h) i++;
            prefs.edit().putInt("refreshHours", HOURS[(i + 1) % HOURS.length]).apply();
            draw();
        });
        boolean up = prefs.getBoolean("updateOnOpen", true);
        row("Check for updates when Tidecast opens", up ? "On" : "Off", () -> { prefs.edit().putBoolean("updateOnOpen", !up).apply(); draw(); });
        row("Check for updates now", "Version " + Updater.version(this), () -> Updater.check(this, true));

        View to = list.getChildAt(Math.min(at, list.getChildCount() - 1));
        if (at == 0 || !to.isFocusable()) to = list.getChildAt(1);
        to.requestFocus();
    }

    private void source(Source s) {
        new AlertDialog.Builder(this).setTitle(s.name)
                .setItems(new String[]{"Hide channel categories", "Hide movie categories", "Hide series categories", "Rename", "Remove from this profile"}, (d, n) -> {
                    if (n < 3) categories(s, n);
                    else if (n == 3) Ui.ask(this, "Name of this source", s.name, name -> { s.name = name; App.saveSource(this, s); App.changed = true; draw(); });
                    else new AlertDialog.Builder(this).setMessage("Remove \"" + s.name + "\" from " + who.name + ", with its favourites here?")
                            .setPositiveButton("Remove", (x, w) -> { App.removeSource(this, who, s.id); App.changed = true; draw(); }).setNegativeButton("Keep", null).show();
                }).show();
    }

    /** Ticked categories are shown, the others are hidden from this profile. */
    private void categories(Source s, int n) {
        AlertDialog wait = new AlertDialog.Builder(this).setMessage("Loading categories…").show();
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
            new AlertDialog.Builder(this).setTitle("Ticked " + KIND_NAMES[n] + " categories are shown")
                    .setMultiChoiceItems(names, shown, (d, i, on) -> {
                        if (on) hidden.remove(start + names[i]); else hidden.add(start + names[i]);
                        App.hide(this, who, hidden);
                    })
                    .setNeutralButton(all ? "Hide all" : "Show all", (d, w) -> {
                        for (String g : names) if (all) hidden.add(start + g); else hidden.remove(start + g);
                        App.hide(this, who, hidden);
                        categories(s, n);
                    })
                    .setPositiveButton("Done", null).show();
        });
    }
}
