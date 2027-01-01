package app.tidecast.tv;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.*;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import com.bumptech.glide.Glide;
import com.bumptech.glide.load.resource.bitmap.*;

/** One picture in a row or grid. What is not always needed is only made when it is, so that rows scroll smoothly. */
final class Card extends FrameLayout {
    /** Posters and channels stand in rows, where the highlighted one opens up. Tiles and lanes fill a grid. */
    static final int POSTER = 0, CHANNEL = 1, EPISODE = 2, TILE = 3, LANE = 4, HERO = 5;
    private static final int[] WIDE = {110, 148, 224, 116, 167, 880}, HIGH = {164, 116, 126, 174, 94, 308};
    static final float ROUND = 4;
    private final int shape;
    private final boolean live;
    private Drawable ground;
    private final ImageView picture;
    private final TextView name;
    private TextView star;
    private View done, track;
    private boolean loading;

    static int width(int shape) { return WIDE[shape]; }
    static int height(int shape) { return HIGH[shape]; }

    Card(Context c, int shape) {
        super(c);
        this.shape = shape;
        live = shape == CHANNEL || shape == LANE;
        setFocusable(true); setClickable(true);
        setDefaultFocusHighlightEnabled(false);
        ground = Ui.card(c, Ui.card(), Ui.lit());
        setBackground(ground);
        addView(name = Ui.strong(c, "", 13), new LayoutParams(Ui.FILL, Ui.FILL));
        int p = Ui.dp(c, 10);
        name.setPadding(p, p, p, p);
        name.setGravity(Gravity.CENTER);
        name.setMaxLines(5); name.setEllipsize(TextUtils.TruncateAt.END);
        addView(picture = new ImageView(c), new LayoutParams(Ui.FILL, Ui.FILL));
        picture.setScaleType(live ? ImageView.ScaleType.FIT_CENTER : ImageView.ScaleType.FIT_XY);
        if (live) picture.setPadding(p * 5 / 2, p * 2, p * 5 / 2, p * 2);
        if (shape != POSTER && shape != CHANNEL) Ui.grow(this, shape == TILE ? 1.12f : 1.09f);
    }

    void show(Item i, boolean favourite, float progress) {
        name.setText(Names.title(i));
        setContentDescription(i.name);
        star(favourite);
        progress(progress);
        load(i.logo);
    }
    private void named(boolean on) {
        name.setVisibility(on ? VISIBLE : GONE);
        if (!live) setBackground(on ? ground : null); // nothing is drawn below a picture
    }
    private void load(String url) {
        named(true);
        if (live && Ui.day()) setBackground(ground = Ui.card(getContext(), Ui.card(), Ui.lit()));
        loading = Art.usable(url);
        if (!Art.usable(url)) { Glide.with(getContext()).clear(picture); picture.setImageDrawable(null); return; }
        com.bumptech.glide.RequestBuilder<Drawable> r = Glide.with(getContext()).load(Art.sized(url, shape == EPISODE ? "w780" : "w342"))
                .override(Ui.dp(getContext(), width(shape)), Ui.dp(getContext(), height(shape))).listener(Art.then(ok -> { loading = false; named(!ok); }));
        if (live && Ui.day()) r = r.disallowHardwareConfig().addListener(new com.bumptech.glide.request.RequestListener<Drawable>() { // its pixels are looked at
            @Override public boolean onLoadFailed(com.bumptech.glide.load.engine.GlideException e, Object m, com.bumptech.glide.request.target.Target<Drawable> t, boolean first) { return false; }
            @Override public boolean onResourceReady(Drawable d, Object m, com.bumptech.glide.request.target.Target<Drawable> t, com.bumptech.glide.load.DataSource f, boolean first) { if (Ui.pale(d)) setBackground(ground = Ui.card(getContext(), Ui.under(), Ui.mix(Ui.under(), Ui.WHITE, 0.2f))); return false; }
        });
        (live ? Ui.day() ? r : r.transform(new Ink()) : r.transform(new CenterCrop(), new RoundedCorners(Ui.dp(getContext(), ROUND)))).into(picture);
    }
    boolean loading() { return loading; }
    void star(boolean on) {
        if (star == null) {
            if (!on) return;
            star = Ui.text(getContext(), "★", 14, 0xFFFFD166);
            star.setShadowLayer(6, 0, 1, 0xFF000000);
            LayoutParams p = new LayoutParams(Ui.WRAP, Ui.WRAP, Gravity.TOP | Gravity.RIGHT);
            p.topMargin = Ui.dp(getContext(), 4); p.rightMargin = Ui.dp(getContext(), 7);
            addView(star, p);
        }
        star.setVisibility(on ? VISIBLE : GONE);
    }
    void progress(float f) {
        if (track == null) {
            if (f <= 0) return;
            track = new View(getContext()); done = new View(getContext());
            track.setBackgroundColor(0x80808080); done.setBackgroundColor(Ui.ACCENT);
            for (View v : new View[]{track, done}) {
                LayoutParams p = new LayoutParams(0, Ui.dp(getContext(), 3), Gravity.BOTTOM | Gravity.LEFT);
                p.leftMargin = p.bottomMargin = Ui.dp(getContext(), 8);
                addView(v, p);
            }
        }
        int all = Ui.dp(getContext(), width(shape) - 16);
        track.setVisibility(f > 0 ? VISIBLE : GONE); done.setVisibility(f > 0 ? VISIBLE : GONE);
        track.getLayoutParams().width = all;
        done.getLayoutParams().width = Math.round(all * f);
        done.requestLayout();
    }
}
