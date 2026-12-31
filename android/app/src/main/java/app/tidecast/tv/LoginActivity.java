package app.tidecast.tv;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.text.InputType;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;
import java.util.List;

public final class LoginActivity extends Activity {
    static final String SWITCH = "switch";
    private static final String[] TYPES = {"xtream", "m3u", "tuner", "stream"}, LABELS = {"Login", "Link", "TV tuner", "One channel"},
            HINTS = {"", "Playlist address, https://example.com/list.m3u", "Tuner address, for example 192.168.1.20", "Stream address, https://example.com/live.m3u8"};
    private String type = TYPES[0];
    private boolean busy;
    private final TextView[] kindButtons = new TextView[TYPES.length];
    private TextView message, add;
    private EditText name, server, user, pass, url;
    private LinearLayout saved;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        ListCache.dir = getCacheDir();
        LinearLayout page = Ui.box(this, LinearLayout.HORIZONTAL);
        int pad = Ui.dp(this, 48);
        page.setPadding(pad, Ui.dp(this, 32), pad, Ui.dp(this, 24));

        saved = Ui.box(this, LinearLayout.VERTICAL);
        page.addView(saved, Ui.lp(0, Ui.FILL, 1));

        LinearLayout form = Ui.box(this, LinearLayout.VERTICAL);
        form.addView(Ui.title(this, "Add a playlist", 20));
        LinearLayout kinds = Ui.box(this, LinearLayout.HORIZONTAL);
        for (int i = 0; i < TYPES.length; i++) {
            int n = i;
            kinds.addView(kindButtons[i] = Ui.button(this, LABELS[i], v -> choose(n)));
        }
        put(form, kinds);
        int plain = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS, web = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI;
        put(form, name = Ui.input(this, "Name, for example Living room", plain));
        put(form, server = Ui.input(this, "Server address, http://example.com:8080", web));
        put(form, user = Ui.input(this, "Username", plain));
        put(form, pass = Ui.input(this, "Password", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD));
        put(form, url = Ui.input(this, HINTS[1], web));
        // The TV keyboard covers the button, so its Done key submits too.
        for (EditText last : new EditText[]{pass, url}) {
            last.setImeOptions(EditorInfo.IME_ACTION_DONE);
            last.setOnEditorActionListener((v, action, key) -> {
                if (action != EditorInfo.IME_ACTION_DONE && (key == null || key.getAction() != KeyEvent.ACTION_DOWN)) return false;
                ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(v.getWindowToken(), 0);
                submit();
                return true;
            });
        }
        for (EditText e : new EditText[]{name, server, user}) e.setImeOptions(EditorInfo.IME_ACTION_NEXT);
        add = Ui.button(this, "Add playlist", v -> submit());
        add.setTextColor(Ui.textColors(Ui.TEXT)); add.setBackground(Ui.focusable(this, Ui.RAISE)); add.setGravity(Gravity.CENTER);
        put(form, add);
        put(form, message = Ui.text(this, "", 15, 0xFFFFB59A));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(form);
        page.addView(scroll, Ui.lp(0, Ui.FILL, 1.2f));
        setContentView(page);
        choose(0);

        String last = App.prefs(this).getString("last", "");
        if (b == null && !getIntent().getBooleanExtra(SWITCH, false))
            for (Profile p : App.profiles(this)) if (p.id.equals(last)) open(p, false);
    }
    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); setIntent(i); }
    @Override protected void onResume() { super.onResume(); drawSaved(); }

    private void put(LinearLayout l, View v) {
        LinearLayout.LayoutParams p = Ui.lp(Ui.FILL, Ui.WRAP, 0);
        p.topMargin = Ui.dp(this, 9);
        l.addView(v, p);
    }
    private void choose(int n) {
        type = TYPES[n];
        boolean link = n > 0;
        for (int i = 0; i < TYPES.length; i++) kindButtons[i].setSelected(i == n);
        if (link) url.setHint(HINTS[n]);
        for (View v : new View[]{server, user, pass}) v.setVisibility(link ? View.GONE : View.VISIBLE);
        url.setVisibility(link ? View.VISIBLE : View.GONE);
    }
    private void drawSaved() {
        saved.removeAllViews();
        saved.addView(Ui.title(this, "Tidecast", 32));
        List<Profile> all = App.profiles(this);
        TextView hint = Ui.text(this, all.isEmpty()
                ? "Add your own provider login or playlist to start. Tidecast has no channels of its own.\n\nTyping is easier with the keyboard in the Fire TV app on your phone."
                : "Your playlists. Hold OK on one to remove it.", 15, Ui.DIM);
        hint.setPadding(0, Ui.dp(this, 8), Ui.dp(this, 40), Ui.dp(this, 12));
        saved.addView(hint);
        for (Profile p : all) {
            TextView t = Ui.button(this, p.name, v -> open(p, false));
            t.setTextSize(18);
            t.setOnLongClickListener(v -> {
                new AlertDialog.Builder(this).setMessage("Remove \"" + p.name + "\" and its favourites?")
                        .setPositiveButton("Remove", (d, w) -> { App.forget(this, p); drawSaved(); }).setNegativeButton("Keep", null).show();
                return true;
            });
            saved.addView(t, Ui.lp(Ui.dp(this, 300), Ui.WRAP, 0));
        }
        if (saved.getChildCount() > 2) saved.getChildAt(2).requestFocus(); else kindButtons[0].requestFocus();
        TextView update = Ui.button(this, "Check for updates", v -> Updater.check(this, true));
        LinearLayout.LayoutParams up = Ui.lp(Ui.WRAP, Ui.WRAP, 0);
        up.topMargin = Ui.dp(this, 16);
        saved.addView(update, up);
        TextView version = Ui.text(this, "Version " + Updater.version(this), 13, Ui.DIM);
        version.setPadding(Ui.dp(this, 14), 0, 0, 0);
        saved.addView(version);
    }

    private void submit() {
        Profile p = new Profile();
        p.type = type;
        String address = url.getText().toString().trim();
        try {
            if (type.equals("tuner")) {
                android.net.Uri u = android.net.Uri.parse(Provider.cleanServer(address));
                p.url = u.getScheme() + "://" + u.getEncodedAuthority() + "/lineup.json"; p.name = "TV tuner";
            } else if (!type.equals("xtream")) { p.url = address; p.name = android.net.Uri.parse(p.url).getHost(); }
            else {
                p.server = Provider.cleanServer(server.getText().toString());
                p.user = user.getText().toString().trim(); p.pass = pass.getText().toString().trim();
                if (p.user.isEmpty() || p.pass.isEmpty()) { message.setText("Enter your username and password."); return; }
                p.name = android.net.Uri.parse(p.server).getHost();
            }
        } catch (Provider.Problem e) { message.setText(e.getMessage()); return; }
        String n = name.getText().toString().trim();
        if (!n.isEmpty()) p.name = n;
        if (p.name == null || p.name.isEmpty()) p.name = "Playlist";
        open(p, true);
    }

    private void open(Profile p, boolean isNew) {
        if (busy) return;
        busy = true;
        message.setText("Opening " + p.name + "…");
        App.run(() -> {
            Profile login = isNew && p.type.equals("m3u") ? Provider.loginFromLink(p.url) : null;
            if (login != null) {
                login.name = p.name;
                try { Provider x = new Provider(login); x.connect(); return x; } catch (Provider.Problem ignored) { } // then use it as a plain playlist
            }
            Provider x = new Provider(p);
            x.connect();
            return x;
        }, (pr, error) -> {
            busy = false;
            if (isDestroyed()) return;
            if (error != null) { message.setText(error); return; }
            message.setText("");
            if (isNew) {
                List<Profile> all = App.profiles(this);
                all.add(pr.profile);
                App.saveProfiles(this, all);
                for (EditText e : new EditText[]{name, server, user, pass, url}) e.setText("");
            }
            App.prefs(this).edit().putString("last", pr.profile.id).apply();
            App.provider = pr;
            startActivity(new Intent(this, BrowseActivity.class));
        });
    }
}
