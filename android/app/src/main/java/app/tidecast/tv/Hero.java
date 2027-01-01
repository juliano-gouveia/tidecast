package app.tidecast.tv;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.text.TextUtils;
import android.text.format.DateFormat;
import android.view.*;
import android.widget.*;
import com.bumptech.glide.Glide;
import java.util.*;

/** A few titles, large at the top of a section. They take turns by themselves, and Left and Right go through them. */
@SuppressLint("ViewConstructor")
final class Hero extends FrameLayout {
    private static final int STAY = 7000, SLIDE = 380;
    private static final android.animation.TimeInterpolator EASE = new android.view.animation.DecelerateInterpolator(2);
    interface Rest { boolean now(); }
    private final Rows.Host host;
    private final Rest rest; // whether the highlight is here and nothing moves
    private final ImageView[] art = new ImageView[3]; // one on screen, one coming, one still leaving when somebody presses fast
    private int front;
    private final TextView name, facts, plot, play, more;
    private final LinearLayout told, dots;
    private Rows.Row row;
    private List<Item> items = new ArrayList<>();
    private Item item, was;
    private long changed; // when a title last came by itself
    private volatile int turn;
    private int at, missed, way; // way: where the next title comes from, 1 right, -1 left, 0 it fades in
    private boolean under; // a title is on its way, and the rows may be filled again meanwhile
    private boolean drawn, fresh; // fresh: no picture has been up yet
    private final Runnable tick = this::tick;

    Hero(Context c, Rows.Host host, Rest rest) {
        super(c);
        this.host = host; this.rest = rest;
        setBackground(Ui.round(Ui.under(), Ui.dp(c, 8)));
        FrameLayout pictures = new FrameLayout(c);
        addView(pictures, new LayoutParams(Ui.FILL, Ui.FILL));
        pictures.setOutlineProvider(new ViewOutlineProvider() { @Override public void getOutline(View v, android.graphics.Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), Ui.dp(c, 8)); } });
        pictures.setClipToOutline(true); // they slide inside the card, the words may reach out of their column
        setClipChildren(false);
        for (int i = 0; i < art.length; i++) {
            art[i] = new ImageView(c);
            art[i].setScaleType(ImageView.ScaleType.FIT_XY);
            art[i].setAlpha(0f);
            pictures.addView(art[i], new LayoutParams(Ui.FILL, Ui.FILL));
        }
        LinearLayout words = Ui.box(c, LinearLayout.VERTICAL);
        words.setClipChildren(false);
        words.addView(told = Ui.box(c, LinearLayout.VERTICAL));
        told.addView(name = Ui.display(c, "", 44));
        name.setTextColor(Ui.WHITE);
        name.setMaxLines(2); name.setEllipsize(TextUtils.TruncateAt.END);
        told.addView(facts = Ui.strong(c, "", 14));
        facts.setTextColor(Ui.WHITE);
        facts.setPadding(0, Ui.dp(c, 10), 0, 0);
        Ui.oneLine(facts);
        told.addView(plot = Ui.text(c, "", 15, Ui.alpha(Ui.WHITE, 0xD8)));
        plot.setPadding(0, Ui.dp(c, 6), 0, 0);
        plot.setMaxLines(2); plot.setEllipsize(TextUtils.TruncateAt.END);
        plot.setLineSpacing(0, 1.12f);
        int ink = Ui.day() ? Ui.TEXT : Ui.BG;
        LinearLayout buttons = Ui.box(c, LinearLayout.HORIZONTAL);
        buttons.setPadding(0, Ui.dp(c, 16), 0, 0);
        buttons.addView(play = Ui.action(c, "Play", R.drawable.play, Ui.WHITE, ink, v -> { if (item != null) host.play(meant()); }), Ui.lp(Ui.WRAP, Ui.dp(c, 38), 0));
        LinearLayout.LayoutParams mp = Ui.lp(Ui.WRAP, Ui.dp(c, 38), 0);
        mp.leftMargin = Ui.dp(c, 10);
        buttons.addView(more = Ui.action(c, "More info", 0, Ui.WHITE, ink, v -> { if (item != null) host.open(row, meant()); }), mp);
        play.setOnKeyListener((v, k, e) -> k == KeyEvent.KEYCODE_DPAD_LEFT && items.size() > 1 ? step(-1, e) : k == KeyEvent.KEYCODE_DPAD_RIGHT && more.getVisibility() != VISIBLE && step(1, e));
        more.setOnKeyListener((v, k, e) -> k == KeyEvent.KEYCODE_DPAD_RIGHT && step(1, e));
        words.addView(buttons);
        LayoutParams wp = new LayoutParams(Ui.dp(c, 470), Ui.WRAP, Gravity.BOTTOM);
        wp.leftMargin = Ui.dp(c, 30); wp.bottomMargin = Ui.dp(c, 26);
        addView(words, wp);
        LayoutParams dp = new LayoutParams(Ui.WRAP, Ui.WRAP, Gravity.BOTTOM | Gravity.RIGHT);
        dp.rightMargin = Ui.dp(c, 24); dp.bottomMargin = Ui.dp(c, 22);
        addView(dots = Ui.box(c, LinearLayout.HORIZONTAL), dp);
    }
    /** Whether Left leads out of here. With several titles it goes round to the last one. */
    boolean first() { return items.size() < 2 && !more.hasFocus(); }
    boolean settled() { return drawn; }
    Drawable picture() { return art[front].getDrawable(); }

    void show(Rows.Row r) {
        row = r;
        items = r.items;
        int have = item == null ? -1 : place(item);
        if (have >= 0) { at = have; item = items.get(at); mark(); if (isAttachedToWindow()) resume(); return; }
        turn++;
        at = 0;
        under = drawn = false; fresh = true; missed = 0;
        for (ImageView v : art) { v.animate().cancel(); v.setAlpha(0f); v.setTranslationX(0); Glide.with(getContext()).clear(v); }
        say(items.get(0));
        if (isAttachedToWindow()) resume();
    }
    @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); if (item != null) resume(); }
    @Override protected void onDetachedFromWindow() { super.onDetachedFromWindow(); App.ui.removeCallbacks(tick); }
    private int place(Item i) { for (int n = 0; n < items.size(); n++) if (items.get(n).full().equals(i.full())) return n; return -1; }
    private void resume() { if (under) return; if (drawn) await(STAY); else turnTo(at, false); }

    private boolean here() { return !((Activity) getContext()).isDestroyed(); }

    // ---- taking turns ----
    private void await(int ms) { App.ui.removeCallbacks(tick); if (items.size() > 1) App.ui.postDelayed(tick, ms); }
    private void tick() {
        if (!isAttachedToWindow() || App.library == null) return;
        if (Splash.on((Activity) getContext())) { await(STAY); return; }
        if (!hasWindowFocus() || !rest.now()) { await(1500); return; }
        missed = 0;
        turnTo((at + 1) % items.size(), true);
    }
    private boolean step(int by, KeyEvent e) {
        if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0 && items.size() > 1) { fresh = false; way = by; turnTo((at + by + items.size()) % items.size(), false); }
        return true;
    }
    /** What a press is meant for: just after a change, still the title before it. */
    private Item meant() { return was != null && SystemClock.uptimeMillis() - changed < 400 ? was : item; }

    /** By itself, a title only comes once its picture is there. Asked for, its name comes at once. */
    private void turnTo(int to, boolean alone) {
        Library p = App.library;
        if (p == null) return;
        App.ui.removeCallbacks(tick);
        int id = ++turn;
        under = true;
        Item i = items.get(to);
        if (!alone) {
            at = to; was = null; drawn = false;
            told.animate().cancel();
            say(i);
            told.setAlpha(way == 0 ? 1 : 0); told.setTranslationX(way * Ui.dp(getContext(), 28));
            if (way != 0) told.animate().alpha(1).translationX(0).setDuration(SLIDE).setInterpolator(EASE).withEndAction(null).start();
        }
        else way = 0;
        Provider.Details d = i.live() ? null : p.peek(i);
        if (i.live() || d != null) { draw(i, to, id, d, alone); return; }
        App.run(() -> p.details(i), (got, error) -> { if (id == turn && here()) draw(i, to, id, got, alone); });
    }
    /** The picture of a title that is about to be the first. */
    static void fetch(Context c, Library p, Item i) throws Exception {
        Provider.Details d = i.live() ? null : p.details(i);
        boolean wide = d != null && Art.usable(d.backdrop);
        String url = wide ? d.backdrop : i.logo;
        if (Art.usable(url)) Art.fetch(c, url, wide ? Art.WIDE : i.live() ? Art.LOGO : Art.POSTER, Art.HERO, Card.width(Card.HERO), Card.height(Card.HERO));
    }
    private void draw(Item i, int to, int id, Provider.Details d, boolean alone) {
        if (!alone) tell(i, d, id);
        boolean wide = d != null && Art.usable(d.backdrop);
        load(wide ? d.backdrop : i.logo, wide ? Art.WIDE : i.live() ? Art.LOGO : Art.POSTER, id, ok -> {
            if (ok) reveal(i, to, id, d, alone);
            else if (wide) load(i.logo, Art.POSTER, id, poster -> { if (poster) reveal(i, to, id, d, alone); else miss(to, alone); });
            else miss(to, alone);
        });
    }
    private void load(String url, int mode, int id, Art.Shown done) {
        if (!Art.usable(url)) { done.shown(false); return; }
        Art.into(getContext(), url, mode, Art.HERO, Card.width(Card.HERO), Card.height(Card.HERO), spare(), ok -> App.ui.post(() -> { if (id == turn && here()) done.shown(ok); }));
    }
    private ImageView spare() { return art[(front + 1) % art.length]; }
    /** Gets the titles on both sides ready, so that Left and Right have something to show at once. */
    private void ahead(int from) {
        Library p = App.library;
        if (p == null || items.size() < 2) return;
        int id = turn, n = items.size();
        Context c = getContext().getApplicationContext();
        Item[] near = {items.get((from + 1) % n), items.get((from + n - 1) % n)};
        App.ui.postDelayed(() -> { if (id == turn && here()) new Thread(() -> {
            for (Item i : near) if (id == turn) try { fetch(c, p, i); } catch (Exception ignored) { } // it is fetched again when it is asked for
        }).start(); }, Splash.on((Activity) getContext()) ? 2500 : 60);
    }
    /** No picture to be had: on to the one after. */
    private void miss(int to, boolean alone) {
        if ((alone || fresh) && ++missed < items.size() - 1) { int next = (to + 1) % items.size(); turnTo(next == at ? (next + 1) % items.size() : next, true); }
        else { under = false; drawn = true; way = 0; if (!alone) art[front].animate().alpha(0).setDuration(160).withEndAction(null).start(); ahead(to); await(STAY); } // never the picture of another title
    }
    private void reveal(Item i, int to, int id, Provider.Details d, boolean alone) {
        ImageView next = spare(), old = art[front];
        front = (front + 1) % art.length;
        under = false; drawn = true; fresh = false;
        next.animate().cancel();
        next.bringToFront();
        ahead(Math.max(0, place(i)));
        int w = getWidth() + Ui.dp(getContext(), 10), from = way;
        way = 0;
        if (from != 0 && old.getAlpha() > 0 && old.getDrawable() != null) { // one pushes the other out, also when that one is still on its way in
            next.setAlpha(1f);
            next.setTranslationX(old.getTranslationX() + from * w);
            old.animate().translationX(-from * w).setDuration(SLIDE).setInterpolator(EASE).withEndAction(null).start();
        } else { next.setAlpha(0f); next.setTranslationX(0); }
        next.animate().alpha(1).translationX(0).setDuration(from != 0 ? SLIDE : alone ? 520 : 260).setInterpolator(EASE).withEndAction(() -> {
            if (id != turn || !here()) return;
            for (ImageView v : art) if (v != next) { v.animate().cancel(); v.setAlpha(0f); v.setTranslationX(0); Glide.with(getContext()).clear(v); } // one large picture is enough to keep
            if (rest.now()) host.glow(next.getDrawable());
        }).start();
        if (alone) told.animate().alpha(0).translationX(0).setDuration(150).withEndAction(() -> {
            if (id != turn) { told.setAlpha(1); return; }
            was = item; changed = SystemClock.uptimeMillis();
            at = Math.max(0, place(i));
            say(i); tell(i, d, id);
            told.animate().alpha(1).setDuration(260).start();
        }).start();
        await(STAY);
    }

    // ---- words ----
    private void say(Item i) {
        item = i;
        name.setText(Names.title(i));
        facts.setText(""); plot.setText("");
        boolean film = i.kind.equals(Item.MOVIES);
        play.setText(film ? "Play" : i.live() ? "Watch" : "Episodes");
        if (!film && more.hasFocus()) play.requestFocus();
        more.setVisibility(film ? VISIBLE : GONE);
        mark();
    }
    private void tell(Item i, Provider.Details d, int id) {
        if (d != null) { facts.setText(Stage.line(i, d)); plot.setText(d.plot); }
        if (!i.live()) return;
        facts.setText("Live");
        Library p = App.library;
        if (p != null) App.run(() -> p.guide(i), (shows, error) -> {
            if (id != turn || item != i || error != null || shows.isEmpty()) return;
            Provider.Show s = shows.get(0);
            java.text.DateFormat f = DateFormat.getTimeFormat(getContext());
            boolean later = s.start > System.currentTimeMillis();
            facts.setText(later ? "Next at " + f.format(new Date(s.start)) + "   ·   " + s.title : s.title + "   ·   until " + f.format(new Date(s.stop)));
            if (!later && shows.size() > 1) plot.setText("Then " + shows.get(1).title);
        });
    }
    /** One dot for each title, the one on show drawn long. */
    private void mark() {
        Context c = getContext();
        int n = items.size() > 1 ? items.size() : 0;
        while (dots.getChildCount() > n) dots.removeViewAt(0);
        while (dots.getChildCount() < n) dots.addView(new View(c));
        for (int i = 0; i < n; i++) {
            LinearLayout.LayoutParams p = Ui.lp(Ui.dp(c, i == at ? 18 : 6), Ui.dp(c, 6), 0);
            p.leftMargin = Ui.dp(c, 6);
            dots.getChildAt(i).setLayoutParams(p);
            dots.getChildAt(i).setBackground(Ui.round(Ui.alpha(Ui.WHITE, i == at ? 0xFF : 0x66), Ui.dp(c, 3)));
        }
    }
}
