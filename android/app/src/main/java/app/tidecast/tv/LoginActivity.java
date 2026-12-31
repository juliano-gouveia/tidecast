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
    private TextView message;
    private boolean busy;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        ListCache.dir = getCacheDir();
        App.upgrade(this);
        Updater.watch(getApplication());
        LinearLayout page = Ui.box(this, LinearLayout.VERTICAL);
        int pad = Ui.dp(this, 48);
        page.setPadding(pad, Ui.dp(this, 32), pad, 0);
        page.addView(Ui.title(this, "Tidecast", 32));
        page.addView(message = Ui.text(this, "", 16, Ui.DIM));
        message.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 12));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(list = Ui.box(this, LinearLayout.VERTICAL));
        page.addView(scroll, Ui.lp(Ui.FILL, 0, 1));
        setContentView(page);
        if (b == null) begin();
    }
    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); setIntent(i); begin(); }
    @Override protected void onResume() { super.onResume(); draw(); if (!busy) Updater.resumed(this); }
    @Override protected void onPause() { super.onPause(); Updater.paused(this); }

    /** Goes straight in when there is nothing to choose. */
    private void begin() {
        if (getIntent().getBooleanExtra(SWITCH, false)) return;
        List<Profile> all = App.people(this);
        String last = App.prefs(this).getString("last", "");
        for (Profile p : all) if (all.size() == 1 || (p.auto && p.id.equals(last))) { pick(p); return; }
    }

    private void draw() {
        List<Profile> all = App.people(this);
        if (!busy) message.setText("Who is watching?");
        list.removeAllViews();
        for (Profile p : all) {
            TextView t = Ui.button(this, p.name + (p.hasCode() && p.askOpen ? "   🔒" : ""), v -> pick(p));
            t.setTextSize(22); t.setTextColor(Ui.textColors(Ui.TEXT));
            t.setOnLongClickListener(v -> { Pin.guard(this, p, "Code for " + p.name, () -> delete(this, p, this::draw)); return true; });
            list.addView(t, Ui.lp(Ui.dp(this, 360), Ui.WRAP, 0));
        }
        TextView add = Ui.button(this, "+ Add a profile", v -> Ui.ask(this, "Name for the new profile", "", name -> {
            Profile p = new Profile();
            p.name = name;
            App.save(this, p);
            pick(p);
        }));
        LinearLayout.LayoutParams gap = Ui.lp(Ui.dp(this, 360), Ui.WRAP, 0);
        gap.topMargin = Ui.dp(this, 10);
        list.addView(add, gap);
        list.addView(Ui.button(this, "Check for updates", v -> Updater.check(this, true)), Ui.lp(Ui.dp(this, 360), Ui.WRAP, 0));
        TextView hint = Ui.text(this, "Hold OK on a profile to delete it.   Version " + Updater.version(this), 13, Ui.DIM);
        hint.setPadding(Ui.dp(this, 14), Ui.dp(this, 10), 0, Ui.dp(this, 20));
        list.addView(hint);
        int at = 0;
        String last = App.prefs(this).getString("last", "");
        for (int i = 0; i < all.size(); i++) if (all.get(i).id.equals(last)) at = i;
        list.getChildAt(at).requestFocus();
    }

    static void delete(Activity a, Profile p, Runnable after) {
        new AlertDialog.Builder(a).setMessage("Delete the profile \"" + p.name + "\", with its favourites, history and settings? Sources that no other profile uses are deleted too.")
                .setPositiveButton("Delete", (d, w) -> { App.deleteProfile(a, p); after.run(); }).setNegativeButton("Keep", null).show();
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
        if (p.sources.isEmpty()) { startActivity(new Intent(this, SourceActivity.class).putExtra(SourceActivity.ENTER, true)); return; }
        busy = true;
        Updater.paused(this); // the list is about to cover this screen, so an offer belongs there
        message.setText("Opening " + p.name + "…");
        App.run(() -> Library.open(getApplicationContext(), p, have), (lib, error) -> {
            busy = false;
            if (isDestroyed()) return;
            message.setText("Who is watching?");
            if (error != null) { trouble(p, error); if (hasWindowFocus()) Updater.resumed(this); return; }
            App.library = lib;
            App.changed = false;
            startActivity(new Intent(this, BrowseActivity.class));
        });
    }
    /** A source that stopped working must not lock anyone out of fixing it. */
    private void trouble(Profile p, String error) {
        AlertDialog.Builder d = new AlertDialog.Builder(this).setTitle("Could not open " + p.name).setMessage(error)
                .setPositiveButton("Try again", (x, w) -> open(p)).setNegativeButton("Close", null);
        d.setNeutralButton("Settings", (x, w) -> SettingsActivity.open(this)).show();
    }
}
