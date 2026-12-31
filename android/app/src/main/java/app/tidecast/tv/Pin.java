package app.tidecast.tv;

import android.app.*;
import android.content.SharedPreferences;
import android.graphics.*;
import android.view.*;

/** Asks for a profile's 4 digit code, with the same remote buttons as Fire TV's PIN screens. */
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
        Wheel w = new Wheel(a, title);
        // A bare full screen window: Fire TV reshapes the usual dialogs, which cut the wheel off. The panel is drawn below.
        Dialog d = new Dialog(a, Ui.theme.style);
        d.setContentView(w, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        Window window = d.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
            window.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT);
            window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        }
        w.full = code -> {
            if (!d.isShowing()) return;
            String again = entry.enter(code);
            if (again == null) d.dismiss(); else w.reset(again);
        };
        d.setOnKeyListener((x, key, e) -> w.press(key, e));
        d.show();
    }

    /** Works like the PIN screens on Fire TV: the ring and OK enter digits, Menu switches to 5-9, Rewind deletes, Fast-forward shows. */
    private static final class Wheel extends View {
        private static final int[] KEYS = {KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT};
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float u; // one dp
        private String title, code = "";
        private boolean high, show;
        private android.graphics.drawable.Drawable back, pane; // only in the glass theme
        private int lit = -1;
        private final Runnable unlit = () -> { lit = -1; invalidate(); };
        Got full;

        Wheel(Activity a, String title) {
            super(a);
            u = getResources().getDisplayMetrics().density;
            if (Ui.glass()) { back = new Ui.Pane(a, 0xA0, false); pane = Ui.sheen(a, false); }
            reset(title);
        }
        void reset(String t) { title = t; code = ""; high = false; setContentDescription(t); announceForAccessibility(t); invalidate(); }
        /** The panel stands in the middle of the screen. */
        private static final int WIDE = 340, TALL = 350;
        private float left() { return (getWidth() - WIDE * u) / 2; }
        private float top() { return (getHeight() - TALL * u) / 2; }

        /** Digits by place: 0 is the middle, then clockwise from the top. */
        private int digit(int place) { return high ? (place == 0 ? 9 : place + 4) : place; }
        private void add(int n) {
            if (code.length() == 4) return;
            code += n;
            if (code.length() == 4) { String done = code; postDelayed(() -> { if (done.equals(code)) full.got(done); }, 150); }
            invalidate();
        }
        private void place(int at) { add(digit(at)); lit = at; removeCallbacks(unlit); postDelayed(unlit, 150); }
        private void delete() { if (!code.isEmpty() && code.length() < 4) { code = code.substring(0, code.length() - 1); invalidate(); } }

        boolean press(int key, KeyEvent e) {
            boolean down = e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0;
            if (key == KeyEvent.KEYCODE_ENTER || key == KeyEvent.KEYCODE_NUMPAD_ENTER) key = KeyEvent.KEYCODE_DPAD_CENTER;
            for (int i = 0; i < KEYS.length; i++) if (KEYS[i] == key) { if (down) place(i); return true; }
            if (key >= KeyEvent.KEYCODE_0 && key <= KeyEvent.KEYCODE_9) { if (down) add(key - KeyEvent.KEYCODE_0); return true; }
            if (key >= KeyEvent.KEYCODE_NUMPAD_0 && key <= KeyEvent.KEYCODE_NUMPAD_9) { if (down) add(key - KeyEvent.KEYCODE_NUMPAD_0); return true; }
            switch (key) {
                case KeyEvent.KEYCODE_MENU: if (down) { high = !high; invalidate(); } return true;
                case KeyEvent.KEYCODE_MEDIA_REWIND: case KeyEvent.KEYCODE_DEL: if (down) delete(); return true;
                case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD: if (down) { show = !show; invalidate(); } return true;
                default: return false; // Back closes the dialog, volume still works
            }
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            if (e.getAction() != MotionEvent.ACTION_UP) return true;
            float x = e.getX() - getWidth() / 2f, y = e.getY() - top() - 205 * u;
            double r = Math.hypot(x, y);
            if (r < 36 * u) place(0);
            else if (r < 85 * u) place(Math.abs(x) > Math.abs(y) ? (x > 0 ? 2 : 4) : (y > 0 ? 3 : 1));
            else if (y > 85 * u) { if (x < 0) delete(); else high = !high; }
            else if (y < -100 * u) show = !show;
            invalidate();
            return true;
        }

        private void text(Canvas c, String s, float x, float y, float size, int color, Paint.Align align) {
            paint.setStyle(Paint.Style.FILL); paint.setTextSize(size * u); paint.setColor(color); paint.setTextAlign(align);
            c.drawText(s, x, y - (paint.ascent() + paint.descent()) / 2, paint);
        }
        /** The remote's button in a small circle, then what it does. */
        private void hint(Canvas c, int icon, String s, float x, float y) {
            paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(1.2f * u); paint.setColor(Ui.DIM);
            c.drawCircle(x + 10 * u, y, 9 * u, paint);
            float m = x + 10 * u;
            if (icon == 0) for (int i = -1; i <= 1; i++) c.drawLine(m - 4 * u, y + i * 3 * u, m + 4 * u, y + i * 3 * u, paint);
            else {
                paint.setStyle(Paint.Style.FILL);
                for (int i = 0; i < 2; i++) {
                    Path t = new Path(); float from = m + icon * (i * 5 - 5) * u;
                    t.moveTo(from, y - 4 * u); t.lineTo(from + icon * 5 * u, y); t.lineTo(from, y + 4 * u); t.close();
                    c.drawPath(t, paint);
                }
            }
            text(c, s, x + 26 * u, y, 14, Ui.DIM, Paint.Align.LEFT);
        }
        @Override protected void onDraw(Canvas c) {
            float w = WIDE * u, mid = w / 2, side = 24 * u, slot = (w - 2 * side) / 4, cy = 205 * u;
            if (back != null) { back.setBounds(0, 0, getWidth(), getHeight()); back.draw(c); } else c.drawColor(Ui.BG);
            c.save();
            c.translate(left(), top());
            paint.setStyle(Paint.Style.FILL); paint.setColor(Ui.PANEL);
            if (back == null) c.drawRect(0, 0, w, TALL * u, paint); else { pane.setBounds(0, 0, (int) w, (int) (TALL * u)); pane.draw(c); }
            text(c, title, side, 26 * u, 16, Ui.TEXT, Paint.Align.LEFT);
            for (int i = 0; i < 4; i++) {
                float x = side + slot * i;
                paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(2 * u); paint.setColor(i == code.length() ? Ui.ACCENT : Ui.DIM);
                c.drawLine(x + 4 * u, 76 * u, x + slot - 4 * u, 76 * u, paint);
                if (i >= code.length()) continue;
                if (show) text(c, code.substring(i, i + 1), x + slot / 2, 58 * u, 22, Ui.TEXT, Paint.Align.CENTER);
                else { paint.setStyle(Paint.Style.FILL); paint.setColor(Ui.TEXT); c.drawCircle(x + slot / 2, 58 * u, 5 * u, paint); }
            }
            hint(c, 1, show ? "Hide PIN" : "Show PIN", side, 97 * u);
            paint.setStyle(Paint.Style.FILL); paint.setColor(back == null ? Ui.RAISE : 0x2EFFFFFF); c.drawCircle(mid, cy, 82 * u, paint);
            if (lit > 0) { paint.setColor(Ui.ACCENT); c.drawArc(mid - 82 * u, cy - 82 * u, mid + 82 * u, cy + 82 * u, lit * 90 - 225, 90, true, paint); }
            paint.setColor(lit == 0 ? Ui.ACCENT : back == null ? Ui.PANEL : 0x66000000); c.drawCircle(mid, cy, 38 * u, paint);
            float r = 60 * u;
            float[][] at = {{0, 0}, {0, -r}, {r, 0}, {0, r}, {-r, 0}};
            for (int i = 0; i < 5; i++) text(c, "" + digit(i), mid + at[i][0], cy + at[i][1], 22, Ui.TEXT, Paint.Align.CENTER);
            hint(c, -1, "Delete", side, 322 * u);
            hint(c, 0, high ? "0–4" : "5–9", w - side - 62 * u, 322 * u);
            c.restore();
        }
    }
}
