package app.tidecast.tv;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.*;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import com.bumptech.glide.Glide;

/** One picture in a row or grid. The highlighted one lifts off the page, the others step back a little. */
final class Card extends FrameLayout {
    static final int POSTER = 0, CHANNEL = 1, EPISODE = 2, WIDE = 3;
    private final int shape;
    private final ImageView picture;
    private final TextView name, caption, star;
    private final View done, track;
    private Item item;

    static int width(int shape) { return shape == POSTER ? 120 : shape == CHANNEL ? 200 : shape == EPISODE ? 224 : 256; }
    static int height(int shape) { return shape == POSTER ? 180 : shape == CHANNEL ? 112 : shape == EPISODE ? 126 : 144; }

    Card(Context c, int shape) {
        super(c);
        this.shape = shape;
        setFocusable(true); setClickable(true);
        // Channels are clear glass, so the picture behind shows through. Artwork has a solid ground while it loads.
        StateListDrawable ground = new StateListDrawable();
        ground.addState(new int[]{android.R.attr.state_focused}, new ColorDrawable(shape == CHANNEL ? Ui.alpha(Ui.TEXT, 0x5C) : Ui.RAISE));
        ground.addState(new int[]{}, new ColorDrawable(shape == CHANNEL ? Ui.alpha(Ui.TEXT, 0x1C) : Ui.PANEL));
        if (Ui.glass() && shape == CHANNEL) {
            ground = new StateListDrawable();
            ground.addState(new int[]{android.R.attr.state_focused}, Ui.sheen(c, true));
            ground.addState(new int[]{}, Ui.sheen(c, false));
        }
        setBackground(ground);
        addView(name = Ui.strong(c, "", 15), new LayoutParams(Ui.FILL, Ui.FILL));
        int p = Ui.dp(c, 10);
        name.setPadding(p, p, p, p);
        name.setGravity(Gravity.CENTER);
        name.setMaxLines(5); name.setEllipsize(TextUtils.TruncateAt.END);
        addView(picture = new ImageView(c), new LayoutParams(Ui.FILL, Ui.FILL));
        picture.setScaleType(shape == CHANNEL ? ImageView.ScaleType.FIT_CENTER : ImageView.ScaleType.CENTER_CROP);
        if (shape == CHANNEL) picture.setPadding(p * 3, p * 2, p * 3, p * 2);
        caption = Ui.strong(c, "", 15);
        caption.setTextColor(0xFFFFFFFF);
        caption.setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, new int[]{0xD0000000, 0x70000000, 0}));
        caption.setPadding(p, p * 3, p, p + p / 2);
        Ui.oneLine(caption);
        caption.setVisibility(GONE);
        addView(caption, new LayoutParams(Ui.FILL, Ui.WRAP, Gravity.BOTTOM));
        track = new View(c); done = new View(c);
        track.setBackgroundColor(0x66FFFFFF); done.setBackgroundColor(Ui.ACCENT);
        for (View v : new View[]{track, done}) addView(v, new LayoutParams(Ui.FILL, Ui.dp(c, 3), Gravity.BOTTOM | Gravity.LEFT));
        star = Ui.text(c, "★", 14, 0xFFFFD166);
        star.setShadowLayer(6, 0, 1, 0xFF000000);
        LayoutParams sp = new LayoutParams(Ui.WRAP, Ui.WRAP, Gravity.TOP | Gravity.RIGHT);
        sp.topMargin = Ui.dp(c, 4); sp.rightMargin = Ui.dp(c, 7);
        addView(star, sp);
        StateListDrawable veil = new StateListDrawable();
        Drawable edge = new ColorDrawable(Color.TRANSPARENT);
        if (Ui.theme.id.equals("contrast")) { GradientDrawable g = new GradientDrawable(); g.setStroke(Ui.dp(c, 3), Ui.ACCENT); edge = g; }
        if (Ui.glass() && shape != CHANNEL) { GradientDrawable g = new GradientDrawable(); g.setStroke(Ui.dp(c, 1.5f), 0xE6FFFFFF); edge = g; }
        veil.addState(new int[]{android.R.attr.state_focused}, edge);
        veil.addState(new int[]{}, new ColorDrawable(shape == CHANNEL ? Color.TRANSPARENT : 0x38000000));
        setForeground(veil);
        Ui.grow(this, shape == POSTER ? 1.12f : 1.1f);
    }

    void show(Item i, boolean favourite, float progress) {
        item = i;
        name.setText(Names.title(i));
        name.setVisibility(VISIBLE);
        setContentDescription(i.name);
        star.setVisibility(favourite ? VISIBLE : GONE);
        progress(progress);
        caption.setVisibility(GONE);
        if (shape != WIDE) { load(i.logo); return; }
        caption.setText(Names.title(i));
        Library lib = App.library;
        Provider.Details d = lib == null ? null : lib.peek(i);
        if (d != null) { wide(i, d); return; }
        Glide.with(getContext()).clear(picture);
        picture.setImageDrawable(null);
        if (lib == null) return;
        // Lists only bring posters. The wide picture is with the details.
        App.art.execute(() -> {
            if (item != i) return; // scrolled past
            Provider.Details got = null;
            try { got = lib.details(i); } catch (Exception ignored) { }
            Provider.Details g = got;
            App.ui.post(() -> { if (item == i && isAttachedToWindow()) wide(i, g); });
        });
    }
    private void wide(Item i, Provider.Details d) { load(d != null && Art.usable(d.backdrop) ? d.backdrop : i.logo); }

    private void load(String url) {
        if (!Art.usable(url)) { Glide.with(getContext()).clear(picture); picture.setImageDrawable(null); return; }
        boolean big = shape == EPISODE || shape == WIDE;
        Glide.with(getContext()).load(Art.sized(url, big ? "w780" : "w342")).override(Ui.dp(getContext(), width(shape)), Ui.dp(getContext(), height(shape)))
                .listener(Art.then(ok -> { name.setVisibility(ok ? INVISIBLE : VISIBLE); caption.setVisibility(ok && shape == WIDE ? VISIBLE : GONE); })).into(picture);
    }
    void star(boolean on) { star.setVisibility(on ? VISIBLE : GONE); }
    void progress(float f) {
        track.setVisibility(f > 0 ? VISIBLE : GONE); done.setVisibility(f > 0 ? VISIBLE : GONE);
        done.getLayoutParams().width = Math.round(Ui.dp(getContext(), width(shape)) * f);
        done.requestLayout();
    }
    /** The card at the end of a row that leads to everything in it. */
    void more(int count) {
        item = null;
        Glide.with(getContext()).clear(picture);
        picture.setImageDrawable(null);
        name.setText("See all\n" + String.format(java.util.Locale.getDefault(), "%,d", count));
        name.setVisibility(VISIBLE);
        setContentDescription("See all");
        star.setVisibility(GONE); caption.setVisibility(GONE);
        progress(0);
    }
}
