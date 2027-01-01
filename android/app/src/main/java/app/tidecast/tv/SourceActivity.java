package app.tidecast.tv;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;
import java.util.*;

/** Adds a source to the open profile: a new one, or one another profile already has. */
public final class SourceActivity extends Activity {
    static final String ENTER = "enter";
    private static final String[] TYPES = {"xtream", "m3u", "tuner", "stream"}, LABELS = {"Login", "Link", "TV tuner", "One channel"},
            HINTS = {"", "Playlist address, https://example.com/list.m3u", "Tuner address, for example 192.168.1.20", "Stream address, https://example.com/live.m3u8"};
    private String type = TYPES[0];
    private boolean busy;
    private final TextView[] kindButtons = new TextView[TYPES.length];
    private TextView message;
    private EditText name, server, user, pass, url;

    @Override protected void onCreate(Bundle b) {
        Ui.dress(this);
        super.onCreate(b);
        if (App.who == null) { finish(); return; }
        LinearLayout page = Ui.box(this, LinearLayout.HORIZONTAL);
        int pad = Ui.dp(this, 56);
        page.setPadding(pad, Ui.dp(this, 32), pad, Ui.dp(this, 24));

        LinearLayout left = Ui.box(this, LinearLayout.VERTICAL);
        left.addView(Ui.display(this, "Add a source", 40));
        TextView hint = Ui.text(this, "Add your own provider login or playlist. Tidecast has no channels of its own.\n\nTyping is easier with the keyboard in the Fire TV app on your phone.", 15, Ui.DIM);
        hint.setPadding(0, Ui.dp(this, 8), Ui.dp(this, 40), Ui.dp(this, 16));
        left.addView(hint);
        others(left);
        ScrollView ls = new ScrollView(this);
        ls.addView(left);
        page.addView(ls, Ui.lp(0, Ui.FILL, 1));

        LinearLayout form = Ui.box(this, LinearLayout.VERTICAL);
        TextView to = Ui.strong(this, "For " + App.who.name, 15);
        to.setTextColor(Ui.DIM);
        form.addView(to);
        LinearLayout kinds = Ui.box(this, LinearLayout.HORIZONTAL);
        for (int i = 0; i < TYPES.length; i++) {
            int n = i;
            kindButtons[i] = Ui.tab(this, LABELS[i], v -> choose(n));
            LinearLayout.LayoutParams kp = Ui.lp(Ui.WRAP, Ui.WRAP, 0);
            kp.rightMargin = Ui.dp(this, 24);
            kinds.addView(kindButtons[i], kp);
        }
        put(form, kinds);
        int plain = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS, web = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI;
        put(form, name = Ui.input(this, "Name, for example Living room", plain));
        put(form, server = Ui.input(this, "Server address, http://example.com:8080", web));
        put(form, user = Ui.input(this, "Username", plain));
        put(form, pass = Ui.input(this, "Password", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD));
        put(form, url = Ui.input(this, HINTS[1], web));
        // The TV keyboard covers the button, so its Done key submits too.
        for (EditText last : new EditText[]{pass, url}) Ui.onDone(last, this::submit);
        for (EditText e : new EditText[]{name, server, user}) e.setImeOptions(EditorInfo.IME_ACTION_NEXT);
        TextView add = Ui.action(this, "Add source", 0, v -> submit());
        add.setMinHeight(Ui.dp(this, 44));
        put(form, add);
        put(form, message = Ui.text(this, "", 15, Ui.day() ? 0xFFB3261E : 0xFFFFB59A));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(form);
        page.addView(scroll, Ui.lp(0, Ui.FILL, 1.2f));
        setContentView(page);
        Splash.carry(this, null, null);
        choose(0);
        kindButtons[0].requestFocus();
    }

    /** Sources of other profiles. If only profiles with a code have it, one of those codes is needed. */
    private void others(LinearLayout left) {
        boolean first = true;
        for (Source s : App.sources(this)) {
            if (App.who.sources.contains(s.id)) continue;
            Profile owner = null;
            for (Profile p : App.people(this)) if (p.sources.contains(s.id) && (owner == null || !p.hasCode())) owner = p;
            if (owner == null) continue;
            if (first) left.addView(Ui.title(this, "From another profile", 17));
            first = false;
            Profile from = owner;
            left.addView(Ui.button(this, s.name + "  (" + from.name + ")" + (from.hasCode() ? "  🔒" : ""),
                    v -> Pin.guard(this, from, "Code for " + from.name, () -> connect(s, false))), Ui.lp(Ui.dp(this, 320), Ui.WRAP, 0));
        }
    }

    private void put(LinearLayout l, View v) {
        LinearLayout.LayoutParams p = Ui.lp(Ui.FILL, Ui.WRAP, 0);
        p.topMargin = Ui.dp(this, 11);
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

    private void submit() {
        Source p = new Source();
        p.type = type;
        String address = url.getText().toString().trim();
        try {
            if (type.equals("tuner")) {
                Uri u = Uri.parse(Provider.cleanServer(address));
                p.url = u.getScheme() + "://" + u.getEncodedAuthority() + "/lineup.json"; p.name = "TV tuner";
            } else if (!type.equals("xtream")) { p.url = address; p.name = Uri.parse(p.url).getHost(); }
            else {
                p.server = Provider.cleanServer(server.getText().toString());
                p.user = user.getText().toString().trim(); p.pass = pass.getText().toString().trim();
                if (p.user.isEmpty() || p.pass.isEmpty()) { message.setText("Enter your username and password."); return; }
                p.name = Uri.parse(p.server).getHost();
            }
        } catch (Provider.Problem e) { message.setText(e.getMessage()); return; }
        String n = name.getText().toString().trim();
        if (!n.isEmpty()) p.name = n;
        if (p.name == null || p.name.isEmpty()) p.name = "Source";
        connect(p, true);
    }

    private void connect(Source s, boolean isNew) {
        if (busy) return;
        busy = true;
        message.setText("Opening " + s.name + "…");
        Profile who = App.who;
        boolean enter = getIntent().getBooleanExtra(ENTER, false);
        App.run(() -> {
            Source login = isNew && s.type.equals("m3u") ? Provider.loginFromLink(s.url) : null;
            Provider p = null;
            if (login != null) {
                login.name = s.name;
                try { p = new Provider(login); p.connect(); } catch (Provider.Problem ignored) { p = null; } // then use it as a plain playlist
            }
            if (p == null) { p = new Provider(s); p.connect(); }
            return p;
        }, (p, error) -> {
            busy = false;
            if (isDestroyed()) return;
            if (error != null) { message.setText(error); return; }
            if (isNew) {
                Set<String> taken = new HashSet<>();
                for (Source x : App.sources(this)) taken.add(x.name);
                String base = p.source.name;
                for (int n = 2; taken.contains(p.source.name); n++) p.source.name = base + " " + n;
                App.saveSource(this, p.source);
            }
            who.sources.add(p.source.id);
            who.current = p.source.id;
            App.save(this, who);
            App.changed = true;
            if (!enter) { finish(); return; }
            App.run(() -> Library.open(getApplicationContext(), who, Collections.singletonList(p)), (lib, bad) -> {
                if (isDestroyed()) return;
                if (bad != null) { message.setText(bad); return; }
                App.library = lib;
                App.changed = false;
                startActivity(new Intent(this, BrowseActivity.class));
                finish();
            });
        });
    }
}
