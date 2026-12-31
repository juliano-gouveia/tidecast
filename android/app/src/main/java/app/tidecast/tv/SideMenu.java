package app.tidecast.tv;

import android.annotation.SuppressLint;
import android.content.Intent;
import android.graphics.*;
import android.graphics.drawable.*;
import android.text.format.DateFormat;
import android.view.*;
import android.widget.*;
import java.util.*;

/** The menu: a sheet of frosted glass that slides in from the left. First the sections, one step further the categories. */
@SuppressLint("ViewConstructor")
final class SideMenu extends FrameLayout {
    private static final int WIDTH = 320;
    private final BrowseActivity a;
    private final View dark;
    private final FrameLayout panel;
    private final LinearLayout main;
    private final Categories categories;
    private boolean open;

    SideMenu(BrowseActivity a) {
        super(a);
        this.a = a;
        addView(dark = new View(a), new LayoutParams(Ui.FILL, Ui.FILL));
        dark.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{0xB0000000, 0x60000000}));
        addView(panel = new FrameLayout(a), new LayoutParams(Ui.dp(a, WIDTH), Ui.FILL));
        panel.addView(main = Ui.box(a, LinearLayout.VERTICAL), new LayoutParams(Ui.FILL, Ui.FILL));
        main.setPadding(0, Ui.dp(a, 32), 0, Ui.dp(a, 26));
        panel.addView(categories = new Categories(a), new LayoutParams(Ui.FILL, Ui.FILL));
        categories.setPadding(0, Ui.dp(a, 40), 0, 0);
        setVisibility(GONE);
    }
    boolean isOpen() { return open; }
    boolean moving() { return categories.moving(); }

    void open(Bitmap behind) {
        if (open) return;
        open = true;
        panel.setBackground(new Glass(behind));
        setVisibility(VISIBLE);
        sections();
        dark.setAlpha(0f); dark.animate().alpha(1).setDuration(220).start();
        panel.animate().cancel();
        panel.setTranslationX(-Ui.dp(a, WIDTH));
        panel.animate().translationX(0).setDuration(240).setInterpolator(new android.view.animation.DecelerateInterpolator(2)).withEndAction(null).start();
    }
    void close() {
        if (!open) return;
        open = false;
        a.menuClosed();
        if (categories.moving()) categories.organise(false);
        dark.animate().alpha(0).setDuration(160).start();
        panel.animate().translationX(-Ui.dp(a, WIDTH)).setDuration(170).withEndAction(() -> { if (!open) setVisibility(GONE); }).start();
    }

    private void entry(String key, int icon, String label, String extra, Runnable click) {
        LinearLayout r = Ui.box(a, LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setFocusable(true); r.setClickable(true);
        r.setBackground(Ui.focusable(a));
        r.setPadding(Ui.dp(a, 32), 0, Ui.dp(a, 24), 0);
        r.setTag(key);
        r.setSelected(key.equals(a.tab()));
        TextView t = Ui.strong(a, label, 18);
        t.setTextColor(Ui.textColors(Ui.alpha(Ui.TEXT, 0x9A)));
        t.setDuplicateParentStateEnabled(true);
        Ui.oneLine(t);
        Ui.icon(t, icon);
        t.setCompoundDrawablePadding(Ui.dp(a, 18));
        r.addView(t, Ui.lp(0, Ui.WRAP, 1));
        if (!extra.isEmpty()) { TextView x = Ui.text(a, extra, 14, Ui.alpha(Ui.TEXT, 0x9A)); Ui.oneLine(x); x.setMaxWidth(Ui.dp(a, 130)); r.addView(x); }
        r.setOnClickListener(v -> click.run());
        main.addView(r, Ui.lp(Ui.FILL, Ui.dp(a, 42), 0));
    }
    void sections() {
        categories.setVisibility(GONE); main.setVisibility(VISIBLE);
        main.removeAllViews();
        LinearLayout who = Ui.box(a, LinearLayout.HORIZONTAL);
        who.setGravity(Gravity.CENTER_VERTICAL);
        who.setFocusable(true); who.setClickable(true);
        who.setBackground(Ui.focusable(a));
        who.setPadding(Ui.dp(a, 32), 0, Ui.dp(a, 24), 0);
        who.setContentDescription("Switch profile, now " + App.who.name);
        who.addView(Ui.face(a, App.who, 30, 15), Ui.lp(Ui.dp(a, 30), Ui.dp(a, 30), 0));
        TextView n = Ui.strong(a, App.who.name, 17);
        n.setPadding(Ui.dp(a, 14), 0, 0, 0);
        Ui.oneLine(n);
        who.addView(n, Ui.lp(0, Ui.WRAP, 1));
        who.addView(Ui.text(a, DateFormat.getTimeFormat(a).format(new Date()), 15, Ui.alpha(Ui.TEXT, 0x9A)));
        who.setOnClickListener(v -> a.profiles());
        main.addView(who, Ui.lp(Ui.FILL, Ui.dp(a, 50), 0));
        main.addView(new Space(a), Ui.lp(1, Ui.dp(a, 14), 0));
        Profile p = App.who;
        section(BrowseActivity.SEARCH, R.drawable.search, "Search");
        section(BrowseActivity.HOME, R.drawable.home, "Home");
        section(Item.LIVE, R.drawable.live, "Live TV");
        if (p.movies) section(Item.MOVIES, R.drawable.movies, "Movies");
        if (p.series) section(Item.SERIES, R.drawable.series, "Series");
        section(BrowseActivity.FAVS, R.drawable.list, "My List");
        main.addView(new Space(a), Ui.lp(1, 0, 1));
        entry("source", R.drawable.source, "Source", App.library.title(), a::sources);
        entry("settings", R.drawable.settings, "Settings", "", () -> SettingsActivity.open(a));
        View now = main.findViewWithTag(a.tab());
        (now != null ? now : who).requestFocus();
    }
    private void section(String key, int icon, String label) {
        entry(key, icon, label, "", () -> a.open(key));
        if (!key.equals(a.tab()) || !Arrays.asList(Item.LIVE, Item.MOVIES, Item.SERIES).contains(key)) return;
        entry("categories", R.drawable.groups, "Categories", "", () -> { main.setVisibility(GONE); categories.setVisibility(VISIBLE); categories.show(key, a.group()); });
        View c = main.getChildAt(main.getChildCount() - 1);
        c.setPadding(Ui.dp(a, 70), 0, Ui.dp(a, 24), 0);
    }

    /** True if Back was used up here. */
    boolean back() {
        if (categories.getVisibility() != VISIBLE) return false;
        if (!categories.back()) sections();
        return true;
    }
    boolean key(KeyEvent e) {
        if (categories.getVisibility() == VISIBLE) return categories.key(e);
        int k = e.getKeyCode();
        if (k != KeyEvent.KEYCODE_DPAD_UP && k != KeyEvent.KEYCODE_DPAD_DOWN && k != KeyEvent.KEYCODE_DPAD_LEFT && k != KeyEvent.KEYCODE_DPAD_RIGHT) return false;
        if (e.getAction() != KeyEvent.ACTION_DOWN) return true;
        if (k == KeyEvent.KEYCODE_DPAD_LEFT) return true;
        if (k == KeyEvent.KEYCODE_DPAD_RIGHT) { if (e.getRepeatCount() == 0) a.closeMenu(); return true; }
        int by = k == KeyEvent.KEYCODE_DPAD_UP ? -1 : 1;
        for (int i = main.indexOfChild(main.getFocusedChild()) + by; i >= 0 && i < main.getChildCount(); i += by)
            if (main.getChildAt(i).isFocusable()) { main.getChildAt(i).requestFocus(); break; }
        return true;
    }

    /** The blurred picture from behind, tinted. */
    private final class Glass extends Drawable {
        private final Bitmap b;
        private final Paint p = new Paint(), seen = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
        Glass(Bitmap b) { this.b = b; seen.setColorFilter(Ui.filter()); }
        @Override public void draw(Canvas c) {
            c.save();
            c.clipRect(getBounds());
            if (b != null) c.drawBitmap(b, null, new Rect(0, 0, SideMenu.this.getWidth(), SideMenu.this.getHeight()), seen);
            boolean glass = Ui.glass();
            c.drawColor(glass ? b == null ? Ui.tintLive() : Ui.tint(0x5A) : Ui.alpha(Ui.PANEL, b == null ? 0xC8 : 0x8C));
            if (glass) {
                p.setShader(new LinearGradient(0, 0, getBounds().right, getBounds().bottom, Ui.shine(), Ui.alpha(Ui.shine(), 0x0A), Shader.TileMode.CLAMP));
                c.drawRect(getBounds(), p);
                p.setShader(null);
            }
            p.setColor(Ui.alpha(Ui.TEXT, glass ? 0x80 : 0x24));
            c.drawRect(getBounds().right - Ui.dp(a, 1), 0, getBounds().right, getBounds().bottom, p);
            p.setColor(0xFFFFFFFF);
            c.restore();
        }
        @Override public void setAlpha(int x) { }
        @Override public void setColorFilter(ColorFilter f) { }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
