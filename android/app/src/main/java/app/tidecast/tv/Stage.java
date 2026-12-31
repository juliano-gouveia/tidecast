package app.tidecast.tv;

import android.app.Activity;
import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.*;
import android.text.TextUtils;
import android.text.format.DateFormat;
import android.view.*;
import android.widget.*;
import androidx.annotation.NonNull;
import androidx.annotation.OptIn;
import androidx.media3.common.*;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy;
import java.util.*;

/** What fills the screen behind everything: the artwork of the highlighted title, or the highlighted channel itself, live. */
@OptIn(markerClass = UnstableApi.class)
final class Stage extends FrameLayout {
    /** Where the rows begin, in dp from the top. */
    static final int LINE = 298;
    private final FrameLayout pictures;
    private final ImageView[] art = new ImageView[2];
    private int front;
    private final SurfaceView screen;
    private final View veil;
    final LinearLayout words;
    private final TextView name, facts, plot;
    private final FrameLayout bar;
    private final View done;
    private Item item;
    private String shown = ""; // the picture on screen
    private int turn;
    private boolean grid;
    private ExoPlayer player;
    private Item playing;
    private int source;
    private final Runnable soon = this::more, tune = this::tune;

    Stage(Context c) {
        super(c);
        addView(screen = new SurfaceView(c), new LayoutParams(Ui.FILL, Ui.FILL));
        screen.setVisibility(GONE);
        addView(pictures = new FrameLayout(c), new LayoutParams(Ui.FILL, Ui.FILL));
        // Without a picture there is a soft glow in the theme's colours. It also covers the video until that runs.
        GradientDrawable glow = new GradientDrawable();
        glow.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        glow.setColors(new int[]{Ui.RAISE, Ui.PANEL, Ui.BG});
        glow.setGradientCenter(0.82f, 0.12f);
        glow.setGradientRadius(Ui.dp(c, 620));
        pictures.setBackground(glow);
        for (int i = 0; i < 2; i++) {
            art[i] = new ImageView(c);
            art[i].setScaleType(ImageView.ScaleType.FIT_XY);
            art[i].setAlpha(0f);
            pictures.addView(art[i], new LayoutParams(Ui.FILL, Ui.FILL));
        }
        // Over moving pictures the fades have to be drawn, artwork brings its own.
        GradientDrawable side = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{Ui.alpha(Ui.BG, 0xC0), Ui.alpha(Ui.BG, 0x40), 0, 0}),
                low = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0, 0, Ui.alpha(Ui.BG, 0x90), Ui.alpha(Ui.BG, 0xE8)});
        veil = new View(c);
        veil.setBackground(new LayerDrawable(new Drawable[]{side, low}));
        veil.setVisibility(GONE);
        addView(veil, new LayoutParams(Ui.FILL, Ui.FILL));

        words = Ui.box(c, LinearLayout.VERTICAL);
        words.addView(name = Ui.display(c, "", 44), Ui.lp(Ui.WRAP, Ui.WRAP, 0));
        name.setEllipsize(TextUtils.TruncateAt.END);
        words.addView(facts = Ui.strong(c, "", 15));
        Ui.oneLine(facts);
        facts.setPadding(0, Ui.dp(c, 10), 0, 0);
        bar = new FrameLayout(c);
        bar.setBackgroundColor(Ui.alpha(Ui.TEXT, 0x40));
        bar.addView(done = new View(c), new LayoutParams(0, Ui.FILL));
        done.setBackgroundColor(Ui.ACCENT);
        LinearLayout.LayoutParams bp = Ui.lp(Ui.dp(c, 240), Ui.dp(c, 3), 0);
        bp.topMargin = Ui.dp(c, 10);
        words.addView(bar, bp);
        bar.setVisibility(GONE);
        words.addView(plot = Ui.text(c, "", 15, Ui.alpha(Ui.TEXT, 0xC8)), Ui.lp(Ui.dp(c, 460), Ui.WRAP, 0));
        plot.setPadding(0, Ui.dp(c, 8), 0, 0);
        plot.setMaxLines(2); plot.setEllipsize(TextUtils.TruncateAt.END);
        plot.setLineSpacing(0, 1.15f);
        addView(words);
        grid(false);
    }

    /** In a grid the words move up and the picture steps back. */
    void grid(boolean on) {
        grid = on;
        Context c = getContext();
        LayoutParams p = new LayoutParams(Ui.dp(c, on ? 760 : 580), Ui.WRAP, on ? Gravity.TOP : Gravity.BOTTOM);
        p.leftMargin = Ui.dp(c, 56);
        if (on) p.topMargin = Ui.dp(c, 62); else p.bottomMargin = Ui.dp(c, 540 - LINE + 12);
        words.setLayoutParams(p);
        name.setTextSize(on ? 30 : 44);
        name.setMaxLines(on ? 1 : 2);
        plot.setVisibility(on ? GONE : VISIBLE);
        pictures.animate().alpha(on ? 0.3f : 1f).setDuration(250).start();
        if (on) quiet();
    }

    /** Null clears it. */
    void show(Item i) {
        if (i != null && item != null && i.full().equals(item.full())) { item = i; return; }
        item = i;
        turn++;
        App.ui.removeCallbacks(soon);
        quiet();
        name.setText(i == null ? "" : Names.title(i));
        facts.setText(""); plot.setText(""); bar.setVisibility(GONE);
        if (i == null) { picture("", 0); return; }
        art[front].animate().alpha(0.3f).setDuration(200).start(); // it belongs to the title before
        Provider.Details d = App.library == null || i.live() ? null : App.library.peek(i);
        if (d != null) fill(d);
        App.ui.postDelayed(soon, 320); // flicking through a row must not fetch every title in it
    }
    void stop() { App.ui.removeCallbacks(soon); turn++; item = null; quiet(); }
    /** After another screen covered this one. */
    void wake() { if (item != null && item.live() && player == null) wait(1200); }

    /** The facts in one line, with the year if only the name has it. */
    static String line(Item i, Provider.Details d) {
        List<String> all = new ArrayList<>(d.facts);
        String year = Names.year(i.name);
        if (!year.isEmpty() && !all.contains(year)) all.add(Math.min(1, all.size()), year);
        return TextUtils.join("   ·   ", all);
    }
    private void fill(Provider.Details d) { facts.setText(line(item, d)); plot.setText(d.plot); }

    private void more() {
        Item i = item;
        Library p = App.library;
        if (i == null || p == null) return;
        int id = turn;
        if (i.live()) {
            picture(i.logo, Art.LOGO);
            wait(600);
            App.run(() -> p.guide(i), (shows, error) -> {
                if (id != turn) return;
                if (error != null || shows.isEmpty()) { facts.setText("Live"); return; }
                java.text.DateFormat f = DateFormat.getTimeFormat(getContext());
                Provider.Show s = shows.get(0);
                long now = System.currentTimeMillis();
                if (s.start > now) { facts.setText("Next at " + f.format(new Date(s.start)) + "   ·   " + s.title); return; }
                facts.setText(s.title + "   ·   until " + f.format(new Date(s.stop)));
                bar.setVisibility(VISIBLE);
                done.getLayoutParams().width = Math.round(Ui.dp(getContext(), 240) * Math.min(1f, (float) (now - s.start) / Math.max(1, s.stop - s.start)));
                done.requestLayout();
                if (shows.size() > 1) plot.setText("Then " + shows.get(1).title);
            });
            return;
        }
        Provider.Details have = p.peek(i);
        if (have != null) { fill(have); picture(i, have); return; }
        App.run(() -> p.details(i), (d, error) -> {
            if (id != turn) return;
            if (d != null) fill(d);
            picture(i, d);
        });
    }
    private void picture(Item i, Provider.Details d) {
        if (d != null && Art.usable(d.backdrop)) picture(d.backdrop, Art.WIDE); else picture(i.logo, Art.POSTER);
    }

    /** Fades from the old picture to the new one once that is there. */
    private void picture(String url, int mode) {
        ImageView old = art[front], next = art[1 - front];
        if (url.equals(shown)) { if (!url.isEmpty()) old.animate().alpha(1).setDuration(250).start(); return; }
        shown = url;
        next.animate().cancel(); old.animate().cancel();
        if (!Art.usable(url)) { old.animate().alpha(0).setDuration(300).start(); return; }
        next.setAlpha(0f);
        Art.behind(getContext(), url, mode, next, ok -> {
            if (!url.equals(shown)) return;
            if (ok) {
                front = art[0] == next ? 0 : 1;
                next.animate().alpha(1).setDuration(450).start();
                if (Ui.glass()) App.ui.post(() -> { if (url.equals(shown) && isAttachedToWindow()) Ui.light = blur(); });
            }
            old.animate().alpha(0).setDuration(450).start();
        });
    }

    /** A blurred copy of what is behind, for the glass of the menu. Null while a channel plays: that shows through by itself. */
    Bitmap frost() {
        return player != null && pictures.getAlpha() < 1 ? null : blur();
    }
    private Bitmap blur() {
        Bitmap b = Bitmap.createBitmap(192, 108, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.drawColor(Ui.BG);
        pictures.getBackground().draw(scaled(c));
        c.restore();
        Drawable d = art[front].getDrawable();
        if (d != null) { Rect r = new Rect(d.getBounds()); d.setBounds(0, 0, 192, 108); d.draw(c); d.setBounds(r); }
        Bitmap out = Art.Shade.soften(b, 192, 108);
        b.recycle();
        return out;
    }

    private Canvas scaled(Canvas c) { c.save(); if (getWidth() > 0) c.scale(192f / getWidth(), 108f / getHeight()); return c; }

    // ---- the live picture ----
    private void wait(int ms) { App.ui.removeCallbacks(tune); if (!grid && App.prefs(getContext()).getBoolean("livePicture", true)) App.ui.postDelayed(tune, ms); }

    private void tune() {
        Item i = item;
        if (i == null || !i.live() || App.library == null || !isAttachedToWindow() || grid) return;
        quiet();
        playing = i;
        source = 0;
        ExoPlayer p = player = Streams.player(getContext(), true);
        screen.setVisibility(VISIBLE);
        p.setVideoSurfaceView(screen);
        p.setVolume(0);
        p.addListener(new Player.Listener() {
            @Override public void onRenderedFirstFrame() {
                if (p != player) return;
                veil.setVisibility(VISIBLE);
                pictures.animate().alpha(0).setDuration(500).start();
            }
            @Override public void onTracksChanged(@NonNull Tracks t) {
                if (p == player && t.containsType(C.TRACK_TYPE_VIDEO) && !t.isTypeSupported(C.TRACK_TYPE_VIDEO, true)) App.ui.post(() -> { if (p == player) quiet(); }); // this device cannot show it
            }
            @Override public void onPlayerError(@NonNull PlaybackException e) {
                if (p != player) return;
                List<String> all = App.library == null ? Collections.emptyList() : App.library.sources(i);
                if (++source < all.size()) load(all.get(source)); else quiet(); // the artwork stays
            }
        });
        List<String> all = App.library.sources(i);
        if (!all.isEmpty()) load(all.get(0));
    }
    private void load(String url) {
        player.setMediaSource(Streams.open(url, new DefaultLoadErrorHandlingPolicy(1)));
        player.prepare();
        player.setPlayWhenReady(true);
    }
    /** Back to the artwork. */
    void quiet() {
        App.ui.removeCallbacks(tune);
        if (player == null) return;
        ExoPlayer p = player;
        player = null; playing = null;
        p.release(); // also closes the provider connection
        pictures.animate().cancel();
        pictures.setAlpha(grid ? 0.3f : 1f);
        veil.setVisibility(GONE);
        screen.setVisibility(GONE);
    }
    /** Leaves the running channel for the player, if it is this one. */
    void hand(Item i) {
        App.ui.removeCallbacks(tune);
        if (player == null) return;
        if (playing != i || player.getPlaybackState() != Player.STATE_READY) { quiet(); return; }
        Streams.ready = new Streams.Live(player, i, source);
        player = null; playing = null;
    }
    void reset() { if (player == null) { pictures.setAlpha(grid ? 0.3f : 1f); veil.setVisibility(GONE); screen.setVisibility(GONE); } }
}
