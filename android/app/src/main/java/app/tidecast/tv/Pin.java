package app.tidecast.tv;

import android.app.*;
import android.content.SharedPreferences;
import android.view.*;
import android.widget.*;

/** Asks for a profile's 4 digit code, with keys that work from a remote. */
final class Pin {
    private static final int TRIES = 5;
    private static final long PAUSE = 60_000;

    interface Got { void got(String code); }
    /** Returns null when done, or what to show before another try. */
    private interface Entry { String enter(String code); }

    /** Runs the action, asking for the code first if the profile has one. */
    static void guard(Activity a, Profile p, String why, Runnable ok) {
        if (!p.hasCode()) { ok.run(); return; }
        pad(a, why, code -> {
            SharedPreferences prefs = App.prefs(a);
            long now = System.currentTimeMillis(), left = prefs.getLong("pinWait." + p.id, 0) - now;
            if (left > 0 && left <= PAUSE) return "Too many tries. Wait " + (left / 1000 + 1) + " seconds.";
            if (p.opens(code)) {
                prefs.edit().remove("pinWait." + p.id).remove("pinTries." + p.id).apply();
                ok.run();
                return null;
            }
            int tries = prefs.getInt("pinTries." + p.id, 0) + 1;
            if (tries >= TRIES) prefs.edit().putInt("pinTries." + p.id, 0).putLong("pinWait." + p.id, now + PAUSE).apply();
            else prefs.edit().putInt("pinTries." + p.id, tries).apply();
            return tries >= TRIES ? "Too many tries. Wait 60 seconds." : "Wrong code. Try again.";
        });
    }

    static void choose(Activity a, Got got) {
        String[] first = {null};
        pad(a, "Choose a 4 digit code", code -> {
            if (first[0] == null) { first[0] = code; return "Enter it once more"; }
            if (!first[0].equals(code)) { first[0] = null; return "Those did not match. Choose a code"; }
            got.got(code);
            return null;
        });
    }

    private static void pad(Activity a, String title, Entry entry) {
        LinearLayout box = Ui.box(a, LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setBackgroundColor(Ui.PANEL);
        int s = Ui.dp(a, 20);
        box.setPadding(s, s, s, s);
        TextView head = Ui.title(a, title, 18), dots = Ui.text(a, "○ ○ ○ ○", 26, Ui.ACCENT);
        head.setGravity(Gravity.CENTER);
        dots.setGravity(Gravity.CENTER);
        dots.setPadding(0, Ui.dp(a, 8), 0, Ui.dp(a, 8));
        box.addView(head); box.addView(dots);
        Dialog d = new Dialog(a);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        StringBuilder typed = new StringBuilder();
        Runnable draw = () -> { StringBuilder t = new StringBuilder(); for (int i = 0; i < 4; i++) t.append(i > 0 ? " " : "").append(i < typed.length() ? "●" : "○"); dots.setText(t); };
        Got press = key -> {
            if (key.equals("⌫")) { if (typed.length() > 0) typed.setLength(typed.length() - 1); draw.run(); return; }
            if (typed.length() >= 4) return;
            typed.append(key);
            draw.run();
            if (typed.length() < 4) return;
            String code = typed.toString();
            typed.setLength(0);
            String again = entry.enter(code);
            if (again == null) { d.dismiss(); return; }
            head.setText(again);
            draw.run();
        };
        String[] keys = {"1", "2", "3", "4", "5", "6", "7", "8", "9", "⌫", "0"};
        LinearLayout row = null;
        View five = null;
        for (int i = 0; i < keys.length; i++) {
            if (i % 3 == 0) box.addView(row = Ui.box(a, LinearLayout.HORIZONTAL));
            String key = keys[i];
            TextView t = Ui.button(a, key, v -> press.got(key));
            t.setTextSize(20); t.setTextColor(Ui.textColors(Ui.TEXT)); t.setGravity(Gravity.CENTER);
            if (key.equals("⌫")) t.setContentDescription("Delete");
            row.addView(t, Ui.lp(Ui.dp(a, 72), Ui.dp(a, 46), 0));
            if (key.equals("5")) five = t;
        }
        d.setContentView(box);
        d.setOnKeyListener((x, code, e) -> {
            int n = code >= KeyEvent.KEYCODE_0 && code <= KeyEvent.KEYCODE_9 ? code - KeyEvent.KEYCODE_0
                    : code >= KeyEvent.KEYCODE_NUMPAD_0 && code <= KeyEvent.KEYCODE_NUMPAD_9 ? code - KeyEvent.KEYCODE_NUMPAD_0 : -1;
            if (n < 0 && code != KeyEvent.KEYCODE_DEL) return false;
            if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) press.got(n < 0 ? "⌫" : String.valueOf(n));
            return true;
        });
        d.show();
        five.requestFocus();
    }
}
