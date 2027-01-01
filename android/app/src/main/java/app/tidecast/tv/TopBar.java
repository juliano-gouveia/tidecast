package app.tidecast.tv;

import android.annotation.SuppressLint;
import android.content.res.ColorStateList;
import android.graphics.drawable.*;
import android.text.format.DateFormat;
import android.view.*;
import android.widget.*;
import java.util.*;

/** The sections along the top, always in sight. The categories of a section slide in from the left. */
@SuppressLint("ViewConstructor")
final class TopBar extends FrameLayout {
    private static final int WIDTH = 320;
    private final BrowseActivity a;
    private final LinearLayout bar;
    private final View dark;
    private final Categories categories;
    private TextView time;
    private boolean open, panel;

    TopBar(BrowseActivity a) {
        super(a);
        this.a = a;
        addView(bar = Ui.box(a, LinearLayout.HORIZONTAL), new LayoutParams(Ui.FILL, Ui.dp(a, 60)));
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(Ui.dp(a, Rows.SIDE), Ui.dp(a, 12), Ui.dp(a, Rows.SIDE), 0);
        bar.setClipToPadding(false); // the ring around the profile reaches a little further left
        addView(dark = new View(a), new LayoutParams(Ui.FILL, Ui.FILL));
        dark.setBackgroundColor(0x99000000);
        dark.setVisibility(GONE);
        addView(categories = new Categories(a), new LayoutParams(Ui.dp(a, WIDTH), Ui.FILL));
        categories.setPadding(0, Ui.dp(a, 34), 0, 0);
        categories.setVisibility(GONE);
        block(true);
    }
    /** Nothing here takes the highlight by itself. */
    private void block(boolean on) { bar.setDescendantFocusability(on ? FOCUS_BLOCK_DESCENDANTS : FOCUS_AFTER_DESCENDANTS); }
    boolean isOpen() { return open; }
    boolean moving() { return categories.moving(); }

    void open() { if (open) return; open = true; sections(); }
    void close() {
        if (categories.moving()) categories.organise(false);
        slide(false);
        if (!open) return;
        open = false;
        block(true);
    }
    private void slide(boolean in) {
        if (panel == in) return;
        panel = in;
        int w = Ui.dp(a, WIDTH);
        categories.animate().cancel(); dark.animate().cancel();
        if (in) {
            categories.setBackground(Ui.glass() ? new Ui.Pane(a, 0x90, false) : new ColorDrawable(Ui.PANEL));
            categories.setVisibility(VISIBLE); dark.setVisibility(VISIBLE);
            categories.setTranslationX(-w); dark.setAlpha(0);
            categories.animate().translationX(0).setDuration(220).setInterpolator(new android.view.animation.DecelerateInterpolator(2)).withEndAction(null).start();
            dark.animate().alpha(1).setDuration(200).withEndAction(null).start();
        } else {
            categories.animate().translationX(-w).setDuration(160).withEndAction(() -> categories.setVisibility(GONE)).start();
            dark.animate().alpha(0).setDuration(160).withEndAction(() -> dark.setVisibility(GONE)).start();
        }
    }

    // ---- the bar ----
    private static Drawable pill(BrowseActivity a) {
        float r = Ui.dp(a, 17);
        StateListDrawable d = new StateListDrawable();
        d.addState(new int[]{android.R.attr.state_focused}, Ui.round(Ui.TEXT, r));
        d.addState(new int[]{android.R.attr.state_selected}, Ui.round(Ui.alpha(Ui.TEXT, 0x33), r));
        d.addState(new int[]{}, new ColorDrawable(0));
        return d;
    }
    private void entry(String key, int icon, String label, String says, Runnable click) {
        TextView t = Ui.strong(a, label, 15);
        t.setTextColor(new ColorStateList(new int[][]{{android.R.attr.state_focused}, {android.R.attr.state_selected}, {}}, new int[]{Ui.day() ? Ui.WHITE : 0xFF000000, Ui.TEXT, Ui.alpha(Ui.TEXT, 0xB8)}));
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setSingleLine(true);
        int side = Ui.dp(a, label.isEmpty() ? 7 : 14);
        t.setPadding(side, 0, side, 0);
        t.setBackground(pill(a));
        if (icon != 0) Ui.icon(t, icon);
        t.setContentDescription(says);
        t.setTag(key);
        t.setSelected(key.equals(a.tab()));
        t.setFocusable(true); t.setClickable(true);
        t.setDefaultFocusHighlightEnabled(false);
        t.setOnClickListener(v -> click.run());
        LinearLayout.LayoutParams p = Ui.lp(Ui.WRAP, Ui.dp(a, 34), 0);
        p.rightMargin = Ui.dp(a, 4);
        bar.addView(t, p);
    }
    private void section(String key, int icon, String label, String says) { entry(key, icon, label, says, () -> a.open(key)); }

    /** Draws the bar for the section that is open now. */
    void draw() {
        bar.removeAllViews();
        Profile p = App.who;
        FrameLayout who = new FrameLayout(a);
        who.setFocusable(true); who.setClickable(true);
        who.setDefaultFocusHighlightEnabled(false);
        who.setTag("who");
        who.setContentDescription("Switch profile, now " + p.name);
        LayoutParams fp = new LayoutParams(Ui.dp(a, 28), Ui.dp(a, 28), Gravity.CENTER);
        who.addView(Ui.face(a, p, 28, 4), fp);
        GradientDrawable ring = new GradientDrawable();
        ring.setCornerRadius(Ui.dp(a, 7)); ring.setStroke(Ui.dp(a, 2), Ui.ring());
        StateListDrawable rings = new StateListDrawable();
        rings.addState(new int[]{android.R.attr.state_focused}, ring);
        rings.addState(new int[]{}, new ColorDrawable(0));
        who.setBackground(rings);
        who.setOnClickListener(v -> a.profiles());
        LinearLayout.LayoutParams wp = Ui.lp(Ui.dp(a, 36), Ui.dp(a, 36), 0);
        wp.leftMargin = -Ui.dp(a, 4); wp.rightMargin = Ui.dp(a, 14);
        bar.addView(who, wp);
        section(BrowseActivity.SEARCH, R.drawable.search, "", "Search");
        section(BrowseActivity.HOME, 0, "Home", null);
        section(Item.LIVE, 0, "Live TV", null);
        if (p.movies) section(Item.MOVIES, 0, "Movies", null);
        if (p.series) section(Item.SERIES, 0, "Series", null);
        section(BrowseActivity.FAVS, 0, "My List", null);
        bar.addView(new Space(a), Ui.lp(0, 1, 1));
        String at = a.tab();
        if (Arrays.asList(Item.LIVE, Item.MOVIES, Item.SERIES).contains(at)) entry("categories", R.drawable.groups, "Categories", null, () -> { slide(true); categories.show(at, a.group()); });
        entry("source", R.drawable.source, "", "Source, now " + App.library.title(), a::sources);
        entry("settings", R.drawable.settings, "", "Settings", () -> SettingsActivity.open(a));
        bar.addView(time = Ui.strong(a, "", 15));
        time.setPadding(Ui.dp(a, 8), 0, 0, 0);
        clock();
        ImageView badge = Ui.badge(a);
        if (badge != null) { LinearLayout.LayoutParams bp = Ui.lp(Ui.dp(a, 38), Ui.dp(a, 38), 0); bp.leftMargin = Ui.dp(a, 14); bar.addView(badge, bp); }
    }
    void clock() { if (time != null) time.setText(DateFormat.getTimeFormat(a).format(new Date())); }

    /** Highlights the open section, or what was highlighted before the categories. */
    void sections() {
        String key = panel ? "categories" : bar.getFocusedChild() != null ? String.valueOf(bar.getFocusedChild().getTag()) : a.tab();
        slide(false);
        draw();
        block(false);
        View now = bar.findViewWithTag(key);
        (now != null ? now : bar.getChildAt(0)).requestFocus();
    }
    /** True if Back was used up here. */
    boolean back() {
        if (!panel) return false;
        if (!categories.back()) sections();
        return true;
    }
    boolean key(KeyEvent e) {
        if (panel) return categories.key(e);
        int k = e.getKeyCode();
        if (k != KeyEvent.KEYCODE_DPAD_UP && k != KeyEvent.KEYCODE_DPAD_DOWN && k != KeyEvent.KEYCODE_DPAD_LEFT && k != KeyEvent.KEYCODE_DPAD_RIGHT) return false;
        if (e.getAction() != KeyEvent.ACTION_DOWN || k == KeyEvent.KEYCODE_DPAD_UP) return true;
        if (k == KeyEvent.KEYCODE_DPAD_DOWN) { if (e.getRepeatCount() == 0) a.closeMenu(); return true; }
        int by = k == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : 1;
        for (int i = bar.indexOfChild(bar.getFocusedChild()) + by; i >= 0 && i < bar.getChildCount(); i += by)
            if (bar.getChildAt(i).isFocusable()) { bar.getChildAt(i).requestFocus(); break; }
        return true;
    }
}
