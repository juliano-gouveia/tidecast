package app.tidecast.tv;

import android.app.*;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.text.*;
import android.util.TypedValue;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** Colours and small view builders, sized for reading from a sofa. */
final class Ui {
    static int BG, PANEL, RAISE, TEXT, DIM, ACCENT, INK;

    static final class Theme {
        final String id, name; final int style, tint; final int[] colors;
        Theme(String id, String name, int style, int... colors) { this(id, name, style, 0, colors); }
        private Theme(String id, String name, int style, int tint, int[] colors) { this.id = id; this.name = name; this.style = style; this.tint = tint; this.colors = colors; }
        /** Dark glass of one colour. Everything else follows from that colour. */
        static Theme glass(String id, String name, int tint) {
            int bg = mix(0xFF08080B, tint, 0.07f);
            return new Theme(id, name, R.style.App_Glass, tint, new int[]{bg, mix(bg, tint, 0.18f), mix(bg, tint, 0.4f), WHITE, 0xFFD2D2D6, WHITE, bg});
        }
    }
    private static final int WHITE = 0xFFFFFFFF, RED = 0xFFE3001B;
    /** Background, panel, raised, text, dim text, accent, text on accent. The first is the default: true black survives any TV setting. */
    static final Theme[] THEMES = {
        new Theme("black", "Black", R.style.App_Black, 0xFF000000, 0xFF141414, 0xFF2A2A2A, WHITE, 0xFFBDBDBD, WHITE, 0xFF000000),
        new Theme("glass", "Clear glass", R.style.App_Glass, WHITE, new int[]{0xFF0A0E16, 0xFF1C2431, 0xFF3A4658, WHITE, 0xFFD3DCE8, 0xFFA9DBFF, 0xFF07131F}),
        Theme.glass("red", "Red glass", RED),
        Theme.glass("midnight", "Blue glass", 0xFF2F7BFF),
        Theme.glass("tide", "Green glass", 0xFF12A56B),
        Theme.glass("purple", "Purple glass", 0xFF8A4DFF),
        Theme.glass("gold", "Gold glass", 0xFFCF8D12),
        new Theme("contrast", "High contrast", R.style.App_Contrast, 0xFF000000, 0xFF1C1C1C, 0xFF3D3D3D, WHITE, 0xFFE6E6E6, 0xFFFFE100, 0xFF000000),
    };
    static Theme theme;
    static { use(THEMES[0]); }
    private static void use(Theme t) { theme = t; BG = t.colors[0]; PANEL = t.colors[1]; RAISE = t.colors[2]; TEXT = t.colors[3]; DIM = t.colors[4]; ACCENT = t.colors[5]; INK = t.colors[6]; }
    /** Every screen calls this before it is created. */
    static void dress(Activity a) {
        String id = App.prefs(a).getString("theme", "");
        Theme t = THEMES[0];
        for (Theme x : themes(a)) if (x.id.equals(id)) t = x;
        use(t);
        a.setTheme(t.style);
        if (glass()) a.getWindow().setBackgroundDrawable(new Pane(a, 0xA0, false));
    }

    private static List<Theme> all;
    /**
     * The themes of this device. A build of your own can bring a badge, a picture in android/private: it becomes a red
     * glass theme with the name of the file. It is kept on the device, so published updates do not take it away.
     */
    static List<Theme> themes(Context c) {
        if (all != null) return all;
        List<Theme> l = new ArrayList<>(Arrays.asList(THEMES));
        try {
            for (String n : c.getAssets().list("")) if (n.endsWith(".png"))
                try (java.io.InputStream in = c.getAssets().open(n); java.io.OutputStream out = new java.io.FileOutputStream(new java.io.File(c.getFilesDir(), n))) {
                    byte[] b = new byte[16384];
                    for (int k; (k = in.read(b)) > 0; ) out.write(b, 0, k);
                }
        } catch (java.io.IOException ignored) { }
        String[] own = c.getFilesDir().list((d, n) -> n.endsWith(".png"));
        if (own != null) for (String n : own) {
            String id = n.substring(0, n.length() - 4);
            if (!id.isEmpty()) l.add(2, Theme.glass(id, id.substring(0, 1).toUpperCase(Locale.ROOT) + id.substring(1), RED));
        }
        return all = l;
    }
    /** The badge of a theme of your own, or null. */
    static ImageView badge(Context c) {
        Bitmap b = BitmapFactory.decodeFile(new java.io.File(c.getFilesDir(), theme.id + ".png").getPath());
        if (b == null) return null;
        b.setHasMipMap(true); // smooth edges when drawn small
        ImageView v = new ImageView(c);
        v.setImageBitmap(b);
        return v;
    }

    // ---- the glass themes ----
    static boolean glass() { return theme.tint != 0; }
    private static boolean coloured() { return glass() && theme.tint != WHITE; }
    static int mix(int a, int b, float f) {
        return Color.rgb(Math.round(Color.red(a) + (Color.red(b) - Color.red(a)) * f), Math.round(Color.green(a) + (Color.green(b) - Color.green(a)) * f), Math.round(Color.blue(a) + (Color.blue(b) - Color.blue(a)) * f));
    }
    /** Coloured glass lets only its own colour through, so white behind it turns to that colour and never to a pastel. */
    static ColorFilter filter() {
        if (!coloured()) return null;
        ColorMatrix m = new ColorMatrix(), k = new ColorMatrix();
        m.setSaturation(0.3f);
        float r = Color.red(theme.tint) / 255f, g = Color.green(theme.tint) / 255f, b = Color.blue(theme.tint) / 255f;
        float gain = Math.min(1.7f, 0.3f / (0.21f * r * r + 0.72f * g * g + 0.07f * b * b)); // as bright as white text on it allows
        k.setScale(r * gain, g * gain, b * gain, 1);
        m.postConcat(k);
        return new ColorMatrixColorFilter(m);
    }
    /** Darkens what is behind a pane, for reading. */
    static int tint(int dark) { return coloured() ? alpha(mix(BG, theme.tint, 0.1f), dark * 3 / 4) : alpha(BG, dark); }
    /** The same over a running channel, which cannot be filtered. */
    static int tintLive() { return coloured() ? alpha(mix(BG, theme.tint, 0.42f), 0xBC) : alpha(BG, 0x8C); }
    static int shine() { return coloured() ? alpha(theme.tint, 0x38) : 0x3DFFFFFF; }
    static int wheel() { return coloured() ? mix(BG, theme.tint, 0.55f) : 0x2EFFFFFF; }
    /** The last artwork on screen, blurred. In the glass theme it shines through every screen. */
    static Bitmap light;
    private static Bitmap light() {
        if (light != null) return light;
        Bitmap b = Bitmap.createBitmap(96, 54, Bitmap.Config.ARGB_8888); // before any artwork: a coloured dusk
        Canvas c = new Canvas(b);
        c.drawColor(0xFF16243C);
        Paint p = new Paint();
        float[][] at = {{78, 6, 46}, {20, 50, 50}, {92, 50, 34}};
        int[] colors = {0xFF4F8DD8, 0xFF7A4FC0, 0xFF1F9C9A};
        for (int i = 0; i < 3; i++) {
            p.setShader(new RadialGradient(at[i][0], at[i][1], at[i][2], colors[i], alpha(colors[i], 0), Shader.TileMode.CLAMP));
            c.drawRect(0, 0, 96, 54, p);
        }
        return b;
    }
    /** A pane of frosted glass over the last artwork: darkened for reading, with a sheen and a bright edge. */
    static final class Pane extends Drawable {
        private final int dark, screenW, screenH; private final boolean right;
        private final Bitmap b = light();
        private final Paint p = new Paint(), seen = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
        /** Right: the pane lies at the right edge of the screen, and shows that part of the picture. */
        Pane(Context c, int dark, boolean right) {
            this.dark = dark; this.right = right;
            seen.setColorFilter(filter());
            screenW = c.getResources().getDisplayMetrics().widthPixels; screenH = c.getResources().getDisplayMetrics().heightPixels;
        }
        @Override public void draw(Canvas c) {
            Rect r = getBounds();
            int x = right ? r.right - screenW : r.left;
            c.save();
            c.clipRect(r);
            c.drawBitmap(b, null, new Rect(x, r.top, x + screenW, r.top + Math.max(screenH, r.height())), seen);
            c.drawColor(tint(dark));
            if (right) {
                p.setShader(new LinearGradient(r.left, r.top, r.right, r.bottom, shine(), alpha(shine(), 0x0A), Shader.TileMode.CLAMP));
                c.drawRect(r, p);
                p.setShader(null); p.setColor(0x80FFFFFF);
                c.drawRect(r.left, r.top, r.left + 2, r.bottom, p);
                p.setColor(0xFFFFFFFF);
            }
            c.restore();
        }
        @Override public void setAlpha(int a) { }
        @Override public void setColorFilter(ColorFilter f) { }
        @Override public int getOpacity() { return PixelFormat.OPAQUE; }
    }
    /** A small piece of clear glass: light from the top left, a fine edge. */
    static Drawable sheen(Context c, boolean lit) {
        int t = theme.tint;
        int[] colors = coloured() ? lit ? new int[]{alpha(mix(BG, t, 0.85f), 0xE0), alpha(mix(BG, t, 0.45f), 0xD0)} : new int[]{alpha(mix(BG, t, 0.5f), 0x94), alpha(mix(BG, t, 0.2f), 0x8C)}
                : lit ? new int[]{0xB3FFFFFF, 0x59FFFFFF} : new int[]{0x47FFFFFF, 0x14FFFFFF};
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, colors);
        g.setStroke(Math.max(1, dp(c, lit ? 1.5f : 0.75f)), lit ? 0xF2FFFFFF : coloured() ? alpha(t, 0x99) : 0x59FFFFFF);
        return g;
    }

    static int dp(Context c, float v) { return Math.round(v * c.getResources().getDisplayMetrics().density); }

    static Drawable round(int color, float r) { GradientDrawable d = new GradientDrawable(); d.setColor(color); d.setCornerRadius(r); return d; }

    /** What is highlighted lies in a band of light that fades out to the right, with a bright edge. No boxes. */
    static Drawable band(Context c) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, coloured() ? new int[]{alpha(theme.tint, 0x9C), alpha(theme.tint, 0x48), alpha(theme.tint, 0)} : new int[]{alpha(TEXT, 0x4A), alpha(TEXT, 0x22), alpha(TEXT, 0)});
        LayerDrawable d = new LayerDrawable(new Drawable[]{g, new ColorDrawable(ACCENT)});
        d.setLayerGravity(1, Gravity.LEFT | Gravity.FILL_VERTICAL);
        d.setLayerWidth(1, dp(c, 3));
        return d;
    }
    static Drawable focusable(Context c) {
        StateListDrawable d = new StateListDrawable();
        d.addState(new int[]{android.R.attr.state_focused}, band(c));
        d.addState(new int[]{}, new ColorDrawable(Color.TRANSPARENT));
        return d;
    }
    /** A line below, bright while highlighted. For fields and tabs. */
    static Drawable underline(Context c, int normal, int selected) {
        StateListDrawable d = new StateListDrawable();
        int[][] states = {{android.R.attr.state_focused}, {android.R.attr.state_selected}, {}};
        int[] colors = {TEXT, selected, normal};
        for (int i = 0; i < 3; i++) {
            LayerDrawable l = new LayerDrawable(new Drawable[]{new ColorDrawable(colors[i])});
            l.setLayerGravity(0, Gravity.BOTTOM | Gravity.FILL_HORIZONTAL);
            l.setLayerHeight(0, dp(c, i == 0 ? 3 : 1));
            d.addState(states[i], l);
        }
        return d;
    }
    static ColorStateList textColors(int normal) {
        return new ColorStateList(new int[][]{{android.R.attr.state_focused}, {android.R.attr.state_selected}, {}}, new int[]{TEXT, TEXT, normal});
    }
    static int alpha(int color, int a) { return (color & 0xFFFFFF) | (a << 24); }

    /** What is highlighted comes forward a little. */
    static void grow(View v, float by) {
        v.setOnFocusChangeListener((x, on) -> x.animate().scaleX(on ? by : 1f).scaleY(on ? by : 1f).setDuration(on ? 160 : 110).start());
    }
    /** A button for the main actions of a title: plain and square, turned to solid light when highlighted. */
    static TextView action(Context c, String s, int icon, View.OnClickListener click) {
        TextView t = strong(c, s, 16);
        t.setTextColor(new ColorStateList(new int[][]{{android.R.attr.state_focused}, {}}, new int[]{BG, TEXT}));
        StateListDrawable d = new StateListDrawable();
        d.addState(new int[]{android.R.attr.state_focused}, new ColorDrawable(TEXT));
        d.addState(new int[]{}, glass() ? sheen(c, false) : new ColorDrawable(alpha(TEXT, 0x26)));
        t.setBackground(d);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(c, 20), 0, dp(c, 20), 0);
        t.setFocusable(true); t.setClickable(true);
        t.setOnClickListener(click);
        icon(t, icon);
        return t;
    }
    /** A word with a line below it, for choosing between a few things side by side. */
    static TextView tab(Context c, String s, View.OnClickListener click) {
        TextView t = strong(c, s, 15);
        t.setTextColor(textColors(DIM));
        t.setBackground(underline(c, Color.TRANSPARENT, ACCENT));
        t.setPadding(0, dp(c, 4), 0, dp(c, 7));
        t.setFocusable(true); t.setClickable(true);
        t.setOnClickListener(click);
        return t;
    }
    static void icon(TextView t, int icon) {
        Drawable d = icon == 0 ? null : t.getContext().getDrawable(icon).mutate();
        if (d != null) d.setTintList(t.getTextColors());
        t.setCompoundDrawablesRelativeWithIntrinsicBounds(d, null, null, null);
        t.setCompoundDrawablePadding(d == null || t.length() == 0 ? 0 : dp(t.getContext(), 8));
    }
    /** The round sign of a profile. The same person always has the same colour. */
    static final int[] FACES = {0xFFE4572E, 0xFF2E86AB, 0xFF3FA34D, 0xFF9B5DE5, 0xFFE0A100, 0xFFD6336C, 0xFF12908E};
    static TextView face(Context c, Profile p, int size, int radius) {
        TextView t = title(c, p.name.isEmpty() ? "?" : p.name.substring(0, p.name.offsetByCodePoints(0, 1)).toUpperCase(java.util.Locale.ROOT), Math.round(size * 0.42f));
        t.setTextColor(0xFFFFFFFF);
        t.setGravity(Gravity.CENTER);
        t.setBackground(round(FACES[(p.id.hashCode() & 0x7FFFFFFF) % FACES.length], dp(c, radius)));
        return t;
    }

    static TextView text(Context c, String s, int sp, int color) {
        TextView t = new TextView(c);
        t.setText(s); t.setTextColor(color); t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        return t;
    }
    private static final Typeface MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL), BLACK = Typeface.create("sans-serif-black", Typeface.NORMAL);
    static TextView strong(Context c, String s, int sp) { TextView t = text(c, s, sp, TEXT); t.setTypeface(MEDIUM); return t; }
    /** The name of a film or channel, set like a title card. */
    static TextView display(Context c, String s, int sp) { TextView t = text(c, s, sp, TEXT); t.setTypeface(BLACK); t.setLetterSpacing(-0.025f); t.setIncludeFontPadding(false); return t; }
    static TextView title(Context c, String s, int sp) { TextView t = text(c, s, sp, TEXT); t.setTypeface(Typeface.DEFAULT_BOLD); return t; }

    static TextView button(Context c, String s, View.OnClickListener click) {
        TextView t = text(c, s, 16, DIM);
        t.setTextColor(textColors(DIM));
        t.setBackground(focusable(c));
        t.setPadding(dp(c, 14), dp(c, 8), dp(c, 14), dp(c, 8));
        t.setFocusable(true); t.setClickable(true);
        t.setOnClickListener(click);
        return t;
    }
    static void oneLine(TextView t) { t.setSingleLine(true); t.setEllipsize(TextUtils.TruncateAt.END); }

    static EditText input(Context c, String hint, int type) {
        EditText e = new EditText(c);
        e.setHint(hint);
        e.setSingleLine(true); // must come before the type, or passwords show as plain text
        e.setInputType(type);
        e.setTypeface(Typeface.DEFAULT);
        e.setTextColor(TEXT); e.setHintTextColor((DIM & 0xFFFFFF) | 0xD0000000); e.setTextSize(16);
        e.setPadding(0, dp(c, 10), 0, dp(c, 10));
        e.setBackground(underline(c, alpha(TEXT, 0x55), alpha(TEXT, 0x55)));
        return e;
    }
    /** The TV keyboard covers what is below a field, so its Done key acts too. */
    static void onDone(EditText e, Runnable done) {
        e.setImeOptions(EditorInfo.IME_ACTION_DONE);
        e.setOnEditorActionListener((v, action, key) -> {
            if (action != EditorInfo.IME_ACTION_DONE && (key == null || key.getAction() != KeyEvent.ACTION_DOWN)) return false;
            ((InputMethodManager) v.getContext().getSystemService(Context.INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(v.getWindowToken(), 0);
            done.run();
            return true;
        });
    }
    /** A search field that can be passed over with the remote: the keyboard opens on OK, not on focus. */
    static EditText search(Context c, String hint, Runnable changed, Runnable go) {
        EditText e = input(c, hint, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        e.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        // "Search" on the keyboard puts it away and goes to what was found.
        e.setOnEditorActionListener((v, action, key) -> {
            if (key != null && key.getAction() != KeyEvent.ACTION_DOWN) return true;
            ((InputMethodManager) c.getSystemService(Context.INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(v.getWindowToken(), 0);
            App.ui.postDelayed(() -> { if (e.isAttachedToWindow() && e.hasFocus()) go.run(); }, 400);
            return true;
        });
        e.setShowSoftInputOnFocus(false);
        e.setOnClickListener(v -> ((InputMethodManager) c.getSystemService(Context.INPUT_METHOD_SERVICE)).showSoftInput(e, 0));
        e.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int x, int y, int z) { }
            public void onTextChanged(CharSequence s, int x, int y, int z) { }
            public void afterTextChanged(Editable s) { App.ui.removeCallbacks(changed); App.ui.postDelayed(changed, 250); }
        });
        return e;
    }
    interface Answer { void got(String text); }
    static void ask(Activity a, String title, String now, Answer got) {
        EditText e = input(a, title, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        e.setText(now); e.setSelection(now.length());
        Sheet d = new Sheet(a).setTitle(title).setView(e).setNegativeButton("Cancel", null);
        Runnable save = () -> { String s = e.getText().toString().trim(); if (s.isEmpty()) return; d.dismiss(); got.got(s); };
        d.button("Save", save);
        onDone(e, save);
        if (d.getWindow() != null) d.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        d.open();
        e.requestFocus();
    }
    static LinearLayout box(Context c, int orientation) { LinearLayout l = new LinearLayout(c); l.setOrientation(orientation); return l; }
    static LinearLayout.LayoutParams lp(int w, int h, float weight) { return new LinearLayout.LayoutParams(w, h, weight); }
    static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT, FILL = ViewGroup.LayoutParams.MATCH_PARENT;
}
