package app.tidecast.tv;

import android.app.*;
import android.content.Intent;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import java.util.*;

/** The first screen: who is watching? */
public final class LoginActivity extends Activity {
    static final String SWITCH = "switch";
    private LinearLayout list;
    private TextView message, update, hint;
    private boolean busy;
    private Ui.Theme dressed; // the theme this screen was drawn in
    private Splash splash; // the opening, while it covers this screen
    private boolean over; // it has played, what comes next may show
    private Runnable next, last; // what opens below the opening, and what waits until it has left
    private boolean again; // opened again while it still wears an old theme

    @Override protected void onCreate(Bundle b) {
        Ui.dress(this);
        dressed = Ui.theme;
        super.onCreate(b);
        ListCache.dir = getCacheDir();
        App.upgrade(this);
        Updater.watch(getApplication());
        LinearLayout page = Ui.box(this, LinearLayout.VERTICAL);
        page.setGravity(Gravity.CENTER_HORIZONTAL);
        page.setClipChildren(false);
        TextView brand = Ui.display(this, "Tidecast", 20);
        brand.setPadding(0, Ui.dp(this, 40), 0, 0);
        page.addView(brand, Ui.lp(Ui.WRAP, Ui.WRAP, 0));
        page.addView(message = Ui.display(this, "", 42));
        message.setGravity(Gravity.CENTER);
        message.setPadding(0, Ui.dp(this, 44), 0, Ui.dp(this, 26));
        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setClipToPadding(false); scroll.setClipChildren(false);
        scroll.addView(list = Ui.box(this, LinearLayout.HORIZONTAL));
        list.setClipChildren(false); list.setClipToPadding(false);
        int pad = Ui.dp(this, 40);
        list.setPadding(pad, Ui.dp(this, 24), pad, Ui.dp(this, 24));
        page.addView(scroll, Ui.lp(Ui.WRAP, Ui.WRAP, 0));
        page.addView(new Space(this), Ui.lp(1, 0, 1));
        page.addView(update = Ui.tab(this, "Check for updates", v -> Updater.check(this, true)), Ui.lp(Ui.WRAP, Ui.WRAP, 0));
        update.setTextSize(15);
        hint = Ui.text(this, "Hold OK on a profile to delete it.   Version " + Updater.version(this), 13, Ui.DIM);
        hint.setPadding(0, Ui.dp(this, 12), 0, Ui.dp(this, 30));
        page.addView(hint, Ui.lp(Ui.WRAP, Ui.WRAP, 0));
        FrameLayout all = new FrameLayout(this);
        all.addView(page);
        if (b == null && !getIntent().getBooleanExtra(SWITCH, false) && Splash.due(this)) all.addView(splash = new Splash(this, this::ready, this::uncovered), new FrameLayout.LayoutParams(Ui.FILL, Ui.FILL));
        setContentView(all);
        if (b == null || b.getBoolean("again")) begin();
    }
    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); setIntent(i); if (dressed == Ui.theme) begin(); else again = true; }
    @Override protected void onSaveInstanceState(Bundle b) { super.onSaveInstanceState(b); b.putBoolean("again", again); }
    @Override protected void onResume() {
        super.onResume();
        if (!busy && dressed != Ui.theme) { recreate(); return; }
        draw();
        if (!busy && splash == null) Updater.resumed(this);
    }
    @Override protected void onPause() { super.onPause(); if (splash != null && !over) splash.skip(); Updater.paused(this); }

    /** The next screen may open below the logo now. */
    private void ready() { over = true; if (next != null) { Runnable r = next; next = null; hand(r); } }
    private void hand(Runnable r) { splash.hand(); r.run(); }
    /** The opening has left. */
    private void uncovered() {
        splash = null;
        if (last != null) { Runnable r = last; last = null; r.run(); }
        if (!busy && hasWindowFocus()) Updater.resumed(this);
    }
    @Override protected void onStop() { super.onStop(); if (splash != null && over) splash.drop(); }
    @Override public void onEnterAnimationComplete() { super.onEnterAnimationComplete(); if (splash != null) splash.start(); }
    /** Opens the next screen: below the logo, or after the waves if they are already uncovering this one. */
    private void then(Runnable r) { if (splash == null) r.run(); else if (splash.rolling()) last = r; else if (over) hand(r); else next = r; }
    /** Runs this when the opening has left. */
    private void after(Runnable r) { if (splash == null) r.run(); else last = r; }
    @Override public boolean dispatchKeyEvent(KeyEvent e) { return Splash.eats(this, e) || super.dispatchKeyEvent(e); }

    /** Goes straight in when there is nothing to choose. */
    private void begin() {
        if (getIntent().getBooleanExtra(SWITCH, false)) return;
        List<Profile> all = App.people(this);
        String last = App.prefs(this).getString("last", "");
        for (Profile p : all) if (all.size() == 1 || (p.auto && p.id.equals(last))) { if (p.askOpen && p.hasCode()) after(() -> pick(p)); else pick(p); return; }
    }

    private void draw() {
        List<Profile> all = App.people(this);
        if (!busy) message.setText("Who is watching?");
        list.removeAllViews();
        for (Profile p : all) {
            View t = tile(Ui.face(this, p, 124, 62), p.name + (p.hasCode() && p.askOpen ? "  🔒" : ""), () -> pick(p));
            t.setOnLongClickListener(v -> { Pin.guard(this, p, "Code for " + p.name, () -> delete(this, p, this::draw)); return true; });
        }
        TextView plus = Ui.title(this, "+", 44);
        plus.setTextColor(Ui.DIM);
        plus.setGravity(Gravity.CENTER);
        plus.setBackground(Ui.round(Ui.alpha(Ui.TEXT, 0x1C), Ui.dp(this, 62)));
        tile(plus, "Add profile", () -> Ui.ask(this, "Name for the new profile", "", name -> {
            Profile p = new Profile();
            p.name = name;
            App.save(this, p);
            pick(p);
        }));
        int at = 0;
        String last = App.prefs(this).getString("last", "");
        for (int i = 0; i < all.size(); i++) if (all.get(i).id.equals(last)) at = i;
        list.getChildAt(at).requestFocus();
    }
    /** A square face with the name below it. */
    private View tile(TextView face, String name, Runnable click) {
        LinearLayout t = Ui.box(this, LinearLayout.VERTICAL);
        t.setGravity(Gravity.CENTER_HORIZONTAL);
        t.setFocusable(true); t.setClickable(true);
        t.setContentDescription(name);
        face.setDuplicateParentStateEnabled(true);
        t.addView(face, Ui.lp(Ui.dp(this, 124), Ui.dp(this, 124), 0));
        TextView label = Ui.text(this, name, 17, Ui.DIM);
        label.setTextColor(new android.content.res.ColorStateList(new int[][]{{android.R.attr.state_focused}, {}}, new int[]{Ui.TEXT, Ui.DIM}));
        label.setDuplicateParentStateEnabled(true);
        label.setGravity(Gravity.CENTER);
        Ui.oneLine(label);
        label.setPadding(0, Ui.dp(this, 12), 0, 0);
        t.addView(label, Ui.lp(Ui.dp(this, 136), Ui.WRAP, 0));
        t.setOnClickListener(v -> click.run());
        t.setAlpha(0.6f);
        t.setOnFocusChangeListener((v, on) -> v.animate().alpha(on ? 1 : 0.6f).scaleX(on ? 1.18f : 1).scaleY(on ? 1.18f : 1).setDuration(180).start());
        LinearLayout.LayoutParams p = Ui.lp(Ui.WRAP, Ui.WRAP, 0);
        p.leftMargin = p.rightMargin = Ui.dp(this, 14);
        list.addView(t, p);
        return t;
    }

    static void delete(Activity a, Profile p, Runnable after) {
        new Sheet(a).setMessage("Delete the profile \"" + p.name + "\", with its favourites, history and settings? Sources that no other profile uses are deleted too.")
                .setPositiveButton("Delete", (d, w) -> { App.deleteProfile(a, p); after.run(); }).setNegativeButton("Keep", null).open();
    }

    private void pick(Profile p) {
        if (busy) return;
        if (p.askOpen) Pin.guard(this, p, "Code for " + p.name, () -> open(p)); else open(p);
    }

    private void open(Profile p) {
        App.prefs(this).edit().putString("last", p.id).apply();
        Collection<Provider> have = App.library == null ? Collections.emptyList() : App.library.providers();
        App.who = p;
        App.library = null;
        if (p.sources.isEmpty()) { then(() -> startActivity(new Intent(this, SourceActivity.class).putExtra(SourceActivity.ENTER, true))); return; }
        busy = true;
        if (splash != null) splash.busy = true;
        Updater.paused(this); // the list is about to cover this screen, so an offer belongs there
        message.setText("Opening " + p.name + "…");
        App.run(() -> Library.open(getApplicationContext(), p, have), (lib, error) -> {
            busy = false;
            if (splash != null) splash.busy = false;
            if (isDestroyed()) return;
            message.setText("Who is watching?");
            if (error != null) { after(() -> trouble(p, error)); return; }
            App.library = lib;
            App.changed = false;
            if (splash != null) for (String k : BrowseActivity.kinds(p)) App.work.execute(() -> { try { lib.load(k); } catch (Exception ignored) { } }); // ready when the logo goes
            if (splash != null) BrowseActivity.prepare(getApplicationContext(), lib);
            then(() -> {
                startActivity(new Intent(this, BrowseActivity.class));
                if (!Splash.handing()) overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
            });
        });
    }
    /** A source that stopped working must not lock anyone out of fixing it. */
    private void trouble(Profile p, String error) {
        Sheet d = new Sheet(this).setTitle("Could not open " + p.name).setMessage(error)
                .setPositiveButton("Try again", (x, w) -> open(p)).setNegativeButton("Close", null);
        d.setNeutralButton("Settings", (x, w) -> SettingsActivity.open(this)).open();
    }
}
