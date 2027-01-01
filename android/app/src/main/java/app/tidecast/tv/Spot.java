package app.tidecast.tv;

import android.animation.*;
import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.*;
import android.text.TextUtils;
import android.text.format.DateFormat;
import android.view.*;
import android.view.animation.DecelerateInterpolator;
import android.widget.*;
import androidx.annotation.NonNull;
import androidx.annotation.OptIn;
import androidx.leanback.widget.HorizontalGridView;
import androidx.media3.common.*;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy;
import java.util.*;

/**
 * The highlighted card, opened up: a wide picture, or the channel itself, live, with the facts below.
 * The highlighted card of a row always stands in the same place, so there is one of these, which lies over it. The cards
 * after it are only moved aside while drawing. Nothing is measured again, which a small device could not do in time.
 */
@SuppressLint("ViewConstructor")
@OptIn(markerClass = UnstableApi.class)
final class Spot extends FrameLayout {
    private final Rows rows;
    private final Stage stage;
    private final FrameLayout card, cover;
    private final ImageView[] art = new ImageView[2];
    private int front;
    private final SurfaceView screen;
    private final View shade;
    private final TextView name, facts, plot;
    private final FrameLayout bar, watched;
    private final LinearLayout words;
    private final Rect seen = new Rect();
    private Rows.Row row;
    private Item item;
    private String shown = "";
    private int turn, opened = -1, small, wide;
    private float at; // 0 closed, 1 open
    private ValueAnimator move;
    private HorizontalGridView line; // the row that made room, and after which of its cards
    private int pivot;
    private ExoPlayer player, old;
    private Item playing;
    private int source;
    private final Runnable begin = this::begin, tune = this::tune, unfold = this::unfold, bury = this::bury;

    Spot(Context c, Rows rows, Stage stage) {
        super(c);
        this.rows = rows; this.stage = stage;
        setVisibility(INVISIBLE);
        LinearLayout all = Ui.box(c, LinearLayout.VERTICAL);
        addView(all, new LayoutParams(Ui.WRAP, Ui.WRAP));
        all.addView(card = new FrameLayout(c), Ui.lp(0, 0, 0));
        card.addView(screen = new SurfaceView(c), new LayoutParams(Ui.FILL, Ui.FILL));
        screen.setVisibility(GONE);
        card.addView(cover = new FrameLayout(c), new LayoutParams(Ui.FILL, Ui.FILL));
        cover.setBackground(Ui.round(Ui.under(), Ui.dp(c, Card.ROUND)));
        for (int i = 0; i < 2; i++) {
            art[i] = new ImageView(c);
            art[i].setScaleType(ImageView.ScaleType.FIT_XY);
            art[i].setAlpha(0f);
            cover.addView(art[i], new LayoutParams(Ui.FILL, Ui.FILL));
        }
        card.addView(shade = new View(c), new LayoutParams(Ui.FILL, Ui.dp(c, 64), Gravity.BOTTOM)); // artwork brings its own
        shade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0, 0xC0000000}));
        shade.setVisibility(GONE);
        card.addView(name = Ui.display(c, "", 18));
        name.setTextColor(0xFFFFFFFF);
        name.setShadowLayer(8, 0, 1, 0xA0000000);
        name.setMaxLines(2); name.setEllipsize(TextUtils.TruncateAt.END);
        card.addView(watched = track(c), new LayoutParams(Ui.FILL, Ui.dp(c, 3), Gravity.BOTTOM));
        words = Ui.box(c, LinearLayout.VERTICAL);
        words.setPadding(0, Ui.dp(c, 9), 0, 0);
        words.addView(facts = Ui.strong(c, "", 14));
        facts.setTextColor(Ui.DIM);
        Ui.oneLine(facts);
        LinearLayout.LayoutParams bp = Ui.lp(Ui.dp(c, 240), Ui.dp(c, 3), 0);
        bp.topMargin = Ui.dp(c, 8);
        words.addView(bar = track(c), bp);
        words.addView(plot = Ui.text(c, "", 14, Ui.TEXT));
        plot.setPadding(0, Ui.dp(c, 4), 0, 0);
        plot.setMaxLines(2); plot.setEllipsize(TextUtils.TruncateAt.END);
        plot.setLineSpacing(0, 1.08f);
        all.addView(words, Ui.lp(Ui.dp(c, 427), Ui.WRAP, 0));
    }
    private static FrameLayout track(Context c) {
        FrameLayout f = new FrameLayout(c);
        f.setBackgroundColor(0x80808080);
        View d = new View(c);
        d.setBackgroundColor(Ui.ACCENT);
        f.addView(d, new LayoutParams(Ui.FILL, Ui.FILL));
        return f;
    }
    private static void fill(FrameLayout track, float f) {
        track.setVisibility(f > 0 ? VISIBLE : GONE);
        View d = track.getChildAt(0);
        d.setPivotX(0); d.setScaleX(Math.min(1, f));
    }

    /** Null, or the large title at the top, closes it. */
    void show(Rows.Row r, Item i) {
        if (i != null && item != null && r.key.equals(row.key) && i.full().equals(item.full())) { item = i; row = r; App.ui.post(this::again); return; }
        item = i; row = r;
        turn++;
        App.ui.removeCallbacks(begin); App.ui.removeCallbacks(unfold);
        fold();
        if (i != null) App.ui.postDelayed(begin, 90); // flicking through a row must not fetch every title in it
    }
    /** The rows were filled again: their cards are back where they belong. */
    private void again() {
        if (opened != turn || at == 0) return;
        if (!rows.still()) { App.ui.postDelayed(this::again, 40); return; }
        HorizontalGridView l = rows.line();
        if (l == null) return;
        line = l; pivot = l.getSelectedPosition();
        step(at);
    }

    private void begin() {
        if (item == null || !isAttachedToWindow() || App.library == null) return;
        if (!rows.still()) { App.ui.postDelayed(begin, 30); return; }
        Item i = item;
        int id = turn;
        if (row.hero) { stage.glow(rows.picture()); return; }
        if (move != null) move.end();
        bury();
        Context c = getContext();
        int shape = row.shape(), h = Ui.dp(c, Card.height(shape));
        small = Ui.dp(c, Card.width(shape)); wide = h * 16 / 9;
        card.getLayoutParams().width = wide; card.getLayoutParams().height = h;
        card.requestLayout();
        LayoutParams np = new LayoutParams(wide * 5 / 6, Ui.WRAP, Gravity.BOTTOM);
        np.leftMargin = Ui.dp(c, 11); np.bottomMargin = Ui.dp(c, 9);
        name.setLayoutParams(np);
        name.setText(Names.title(i));
        facts.setText(""); plot.setText(""); bar.setVisibility(GONE);
        cover.setAlpha(1); shade.setVisibility(GONE);
        fill(watched, i.live() ? 0 : App.progress(c, i));
        for (ImageView v : art) { v.animate().cancel(); v.setAlpha(0f); }
        shown = "";
        App.ui.postDelayed(unfold, 280); // opens without the picture if that takes longer
        Library p = App.library;
        if (i.live()) { picture(i.logo, Art.LOGO, null); guide(p, i, id); return; }
        Provider.Details d = p.peek(i);
        if (d != null) { tell(d); picture(i, d); return; }
        picture(i.logo, Art.POSTER, null); // already here, so it opens at once
        App.run(() -> p.details(i), (got, error) -> { if (id == turn && got != null) { tell(got); if (Art.usable(got.backdrop)) picture(got.backdrop, Art.WIDE, null); } });
    }
    private void tell(Provider.Details d) { facts.setText(Stage.line(item, d)); plot.setText(d.plot); }
    private void picture(Item i, Provider.Details d) {
        if (Art.usable(d.backdrop)) picture(d.backdrop, Art.WIDE, () -> picture(i.logo, Art.POSTER, null)); else picture(i.logo, Art.POSTER, null);
    }
    /** Fades to a picture once it is there. */
    private void picture(String url, int mode, Runnable otherwise) {
        if (!Art.usable(url)) { if (otherwise != null) otherwise.run(); return; }
        int id = turn;
        shown = url;
        ImageView next = art[1 - front], was = art[front];
        boolean first = was.getAlpha() == 0;
        Art.into(getContext(), url, mode, Art.CARD, Card.height(row.shape()) * 16 / 9, Card.height(row.shape()), next, ok -> App.ui.post(() -> {
            if (id != turn || !url.equals(shown) || !isAttachedToWindow()) return;
            if (!ok) { if (otherwise != null) otherwise.run(); return; }
            front = 1 - front;
            next.bringToFront();
            if (first) next.setAlpha(1f); else next.animate().alpha(1).setDuration(260).withEndAction(() -> { if (art[front] == next) was.setAlpha(0f); }).start();
            unfold();
            App.ui.postDelayed(() -> { if (id == turn && url.equals(shown)) stage.glow(next.getDrawable()); }, 320); // not during the movement
        }));
    }
    private void guide(Library p, Item i, int id) {
        App.run(() -> p.guide(i), (shows, error) -> {
            if (id != turn) return;
            if (error != null || shows.isEmpty()) { facts.setText("Live"); return; }
            java.text.DateFormat f = DateFormat.getTimeFormat(getContext());
            Provider.Show s = shows.get(0);
            long now = System.currentTimeMillis();
            if (s.start > now) { facts.setText("Next at " + f.format(new Date(s.start)) + "   ·   " + s.title); return; }
            facts.setText(s.title + "   ·   until " + f.format(new Date(s.stop)) + (shows.size() > 1 ? "   ·   then " + shows.get(1).title : ""));
            fill(bar, Math.max(0.01f, (float) (now - s.start) / Math.max(1, s.stop - s.start)));
        });
    }

    // ---- opening and closing ----
    private void unfold() {
        App.ui.removeCallbacks(unfold);
        if (opened == turn || item == null || !isAttachedToWindow()) return;
        line = rows.line();
        if (line == null) return;
        opened = turn;
        pivot = line.getSelectedPosition();
        setVisibility(VISIBLE);
        card.animate().cancel(); words.animate().cancel();
        card.setAlpha(1);
        words.setAlpha(0); words.animate().alpha(1).setStartDelay(90).setDuration(160).start();
        run(1, 230);
        if (item.live()) wait(650);
    }
    private void fold() {
        quiet();
        opened = -1;
        if (getVisibility() != VISIBLE) return;
        card.animate().alpha(0).setDuration(90).start();
        words.animate().cancel(); words.setAlpha(0);
        run(0, 170);
    }
    private void run(float to, int ms) {
        if (move != null) { move.removeAllListeners(); move.cancel(); }
        move = ValueAnimator.ofFloat(at, to);
        move.setDuration(ms);
        move.setInterpolator(new DecelerateInterpolator(1.6f));
        move.addUpdateListener(v -> step((float) v.getAnimatedValue()));
        move.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator a) { step(to); if (to == 0) setVisibility(INVISIBLE); }
        });
        move.start();
    }
    private void step(float f) {
        at = f;
        int gone = Math.round((wide - small) * (1 - f));
        seen.set(0, 0, wide - gone, card.getLayoutParams().height);
        cover.setClipBounds(seen); shade.setClipBounds(seen); name.setClipBounds(f == 1 ? null : new Rect(0, 0, Math.max(0, seen.right - Ui.dp(getContext(), 14)), seen.bottom)); watched.setClipBounds(seen);
        if (line != null) rows.push(line, pivot, (wide - small) * f);
    }

    // ---- the live picture ----
    private void wait(int ms) { App.ui.removeCallbacks(tune); if (App.prefs(getContext()).getBoolean("livePicture", true)) App.ui.postDelayed(tune, ms); }
    /** After another screen covered this one. */
    void wake() { if (item != null && item.live() && player == null && opened == turn) wait(1200); }

    private void tune() {
        Item i = item;
        if (i == null || !i.live() || App.library == null || !isAttachedToWindow() || opened != turn || player != null) return;
        bury();
        playing = i;
        source = 0;
        ExoPlayer p = player = Streams.player(getContext(), true);
        screen.setVisibility(VISIBLE);
        p.setVideoSurfaceView(screen);
        p.setVolume(0);
        p.addListener(new Player.Listener() {
            @Override public void onRenderedFirstFrame() {
                if (p != player) return;
                shade.setVisibility(VISIBLE);
                cover.animate().alpha(0).setDuration(350).start();
            }
            @Override public void onTracksChanged(@NonNull Tracks t) {
                if (p == player && t.containsType(C.TRACK_TYPE_VIDEO) && !t.isTypeSupported(C.TRACK_TYPE_VIDEO, true)) App.ui.post(() -> { if (p == player) quiet(); }); // this device cannot show it
            }
            @Override public void onPlayerError(@NonNull PlaybackException e) {
                if (p != player) return;
                List<String> all = App.library == null ? Collections.emptyList() : App.library.sources(i);
                if (++source < all.size()) load(all.get(source)); else quiet(); // the logo stays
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
    /** Back to the logo. Letting go of a video holds everything up for a moment, so that waits until the rows have stopped. */
    void quiet() {
        App.ui.removeCallbacks(tune);
        if (player == null) return;
        bury();
        old = player;
        player = null; playing = null;
        old.setPlayWhenReady(false);
        cover.animate().cancel(); cover.setAlpha(1); shade.setVisibility(GONE);
        App.ui.postDelayed(bury, 380);
    }
    private void bury() {
        App.ui.removeCallbacks(bury);
        if (old == null) return;
        old.release(); // also closes the provider connection
        old = null;
        if (player == null) screen.setVisibility(GONE);
    }
    /** At once, before something else needs the provider's connection. */
    void silence() { quiet(); bury(); }
    void stop() { App.ui.removeCallbacks(begin); App.ui.removeCallbacks(unfold); turn++; item = null; if (move != null) { move.removeAllListeners(); move.cancel(); } silence(); }
    /** Leaves the running channel for the player, if it is this one. */
    void hand(Item i) {
        App.ui.removeCallbacks(tune);
        bury();
        if (player == null) return;
        if (!playing.full().equals(i.full()) || player.getPlaybackState() != Player.STATE_READY) { silence(); return; }
        Streams.ready = new Streams.Live(player, i, source);
        player = null; playing = null;
    }
    /** The player took the channel: the logo comes back. */
    void reset() { if (player == null) { cover.animate().cancel(); cover.setAlpha(1); shade.setVisibility(GONE); screen.setVisibility(GONE); } }
}
