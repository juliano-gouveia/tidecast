package app.tidecast.tv;

import android.app.Activity;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import androidx.annotation.NonNull;
import androidx.leanback.widget.*;
import androidx.recyclerview.widget.RecyclerView;
import java.util.*;

/** One movie or series: its picture and story, Play, My List, and the episodes. */
public final class DetailsActivity extends Activity {
    private Item item;
    private ImageView behind;
    private TextView facts, plot, cast, play, over, keep, note;
    private LinearLayout buttons, seasons;
    private HorizontalScrollView seasonBar;
    private HorizontalGridView line;
    private List<Item> all = new ArrayList<>(), shown = new ArrayList<>();
    private Item next; // the episode Play starts
    private int season = -1;

    @Override protected void onCreate(Bundle b) {
        Ui.dress(this);
        super.onCreate(b);
        item = App.title;
        if (item == null || App.library == null) { finish(); return; }
        boolean series = item.kind.equals(Item.SERIES);
        int side = Ui.dp(this, 56);
        FrameLayout page = new FrameLayout(this);
        behind = new ImageView(this);
        behind.setScaleType(ImageView.ScaleType.FIT_XY);
        behind.setAlpha(0f);
        page.addView(behind, new FrameLayout.LayoutParams(Ui.FILL, Ui.FILL));

        LinearLayout words = Ui.box(this, LinearLayout.VERTICAL);
        words.setClipChildren(false); words.setClipToPadding(false);
        words.setPadding(side, 0, 0, 0);
        TextView name = Ui.display(this, Names.title(item), series ? 40 : 52);
        name.setMaxLines(2); name.setEllipsize(TextUtils.TruncateAt.END);
        words.addView(name, Ui.lp(Ui.dp(this, 620), Ui.WRAP, 0));
        words.addView(facts = Ui.strong(this, "", 15));
        facts.setPadding(0, Ui.dp(this, 12), 0, Ui.dp(this, 8));
        words.addView(plot = Ui.text(this, "Loading…", 16, Ui.TEXT), Ui.lp(Ui.dp(this, 500), Ui.WRAP, 0));
        plot.setMaxLines(series ? 2 : 4); plot.setEllipsize(TextUtils.TruncateAt.END);
        plot.setLineSpacing(0, 1.15f);
        words.addView(cast = Ui.text(this, "", 14, Ui.DIM), Ui.lp(Ui.dp(this, 500), Ui.WRAP, 0));
        cast.setPadding(0, Ui.dp(this, 8), 0, 0);
        cast.setMaxLines(1); cast.setEllipsize(TextUtils.TruncateAt.END);
        buttons = Ui.box(this, LinearLayout.HORIZONTAL);
        buttons.setClipChildren(false);
        button(play = Ui.action(this, "Play", R.drawable.play, v -> play(false)));
        button(over = Ui.action(this, "Start over", 0, v -> play(true)));
        button(keep = Ui.action(this, "My List", R.drawable.add, v -> { App.toggleFavourite(this, item); draw(); }));
        LinearLayout.LayoutParams bp = Ui.lp(Ui.WRAP, Ui.WRAP, 0);
        bp.topMargin = Ui.dp(this, 20);
        words.addView(buttons, bp);

        if (series) {
            seasonBar = new HorizontalScrollView(this);
            seasonBar.setHorizontalScrollBarEnabled(false);
            seasonBar.setClipToPadding(false);
            seasonBar.addView(seasons = Ui.box(this, LinearLayout.HORIZONTAL));
            seasons.setPadding(0, Ui.dp(this, 14), side, Ui.dp(this, 2));
            words.addView(seasonBar);
            line = new HorizontalGridView(this);
            line.setClipToPadding(false); line.setClipChildren(false);
            line.setPadding(0, Ui.dp(this, 10), side, 0);
            line.setWindowAlignment(BaseGridView.WINDOW_ALIGN_LOW_EDGE);
            line.setWindowAlignmentOffset(0); line.setWindowAlignmentOffsetPercent(BaseGridView.WINDOW_ALIGN_OFFSET_PERCENT_DISABLED);
            line.setItemAlignmentOffset(0); line.setItemAlignmentOffsetPercent(BaseGridView.ITEM_ALIGN_OFFSET_PERCENT_DISABLED);
            line.setHorizontalSpacing(Ui.dp(this, 14));
            line.setItemAnimator(null);
            line.setAdapter(new Episodes());
            words.addView(line, Ui.lp(Ui.FILL, Ui.dp(this, 172), 0));
            page.setClipChildren(false);
        }
        words.addView(note = Ui.text(this, "", 16, Ui.DIM));
        FrameLayout.LayoutParams wp = new FrameLayout.LayoutParams(Ui.FILL, Ui.WRAP, Gravity.BOTTOM);
        wp.bottomMargin = Ui.dp(this, series ? 14 : 48);
        page.addView(words, wp);
        setContentView(page);
        draw();
        play.requestFocus();

        Library p = App.library;
        Provider.Details ready = p.peek(item);
        if (ready != null) { fill(ready, null); return; }
        App.run(() -> p.details(item), (d, error) -> { if (!isDestroyed()) fill(d, error); });
    }
    private void button(TextView t) {
        LinearLayout.LayoutParams p = Ui.lp(Ui.WRAP, Ui.dp(this, 40), 0);
        p.rightMargin = Ui.dp(this, 12);
        buttons.addView(t, p);
    }

    private boolean loaded;
    private void fill(Provider.Details d, String error) {
        loaded = true;
        plot.setText(d == null ? "" : d.plot);
        plot.setVisibility(plot.length() == 0 ? View.GONE : View.VISIBLE);
        facts.setText(d == null ? "" : Stage.line(item, d));
        cast.setText(d == null || d.cast.isEmpty() ? "" : "With " + d.cast);
        cast.setVisibility(cast.length() == 0 ? View.GONE : View.VISIBLE);
        boolean wide = d != null && Art.usable(d.backdrop);
        if (wide) picture(d.backdrop, Art.WIDE, ok -> { if (!ok) App.ui.post(this::poster); }); else poster();
        if (item.kind.equals(Item.SERIES)) {
            if (d != null) all = d.episodes;
            if (all.isEmpty()) note.setText(error != null ? error : "No episodes listed.");
            seasons.removeAllViews();
            for (int n : new TreeSet<>(numbers())) {
                TextView t = Ui.tab(this, n == 0 ? "Specials" : "Season " + n, v -> show(n));
                t.setTag(n);
                LinearLayout.LayoutParams tp = Ui.lp(Ui.WRAP, Ui.WRAP, 0);
                tp.rightMargin = Ui.dp(this, 24);
                seasons.addView(t, tp);
            }
        }
        draw();
        if (!all.isEmpty()) {
            show(next.season);
            line.setSelectedPosition(Math.max(0, shown.indexOf(next)));
            if (getCurrentFocus() == null) play.requestFocus();
        }
    }
    private void poster() { if (!isDestroyed()) picture(item.logo, Art.POSTER, ok -> { }); }
    private void picture(String url, int mode, Art.Shown done) {
        if (!Art.usable(url)) return;
        Art.behind(this, url, mode, behind, ok -> { if (ok) behind.animate().alpha(1).setDuration(350).start(); done.shown(ok); });
    }
    private List<Integer> numbers() { List<Integer> n = new ArrayList<>(); for (Item i : all) n.add(i.season); return n; }

    private void show(int n) {
        season = n;
        for (int i = 0; i < seasons.getChildCount(); i++) seasons.getChildAt(i).setSelected(seasons.getChildAt(i).getTag().equals(n));
        shown = new ArrayList<>();
        for (Item e : all) if (e.season == n) shown.add(e);
        line.getAdapter().notifyDataSetChanged();
        line.setSelectedPosition(0);
    }

    /** The buttons say what they will do: resume, go on with an episode, or start. */
    private void draw() {
        boolean kept = App.favourites(this).contains(item.full());
        Ui.icon(keep, kept ? R.drawable.check : R.drawable.add);
        keep.setContentDescription(kept ? "Remove from My List" : "Add to My List");
        Item it = item;
        String what = "Play";
        if (item.kind.equals(Item.SERIES)) {
            Item last = App.episode(this, item, all);
            next = last != null ? last : all.isEmpty() ? null : all.get(0);
            it = next;
            play.setVisibility(next == null && loaded ? View.GONE : View.VISIBLE); // until the episodes are known it waits, highlighted
            if (next == null) { over.setVisibility(View.GONE); if (loaded && buttons.findFocus() == null) keep.requestFocus(); return; }
            what = (last != null && App.position(this, last) > 0 ? "Resume" : "Play") + " S" + next.season + " E" + next.number;
        } else if (App.position(this, item) > 0) what = "Resume at " + App.clock(App.position(this, item));
        play.setText(what);
        Ui.icon(play, R.drawable.play);
        over.setVisibility(App.position(this, it) > 0 ? View.VISIBLE : View.GONE);
    }

    private void play(boolean start) { if (item.kind.equals(Item.SERIES)) episode(next, start); else { App.series = null; App.queue = Collections.singletonList(item); App.index = 0; PlayerActivity.start(this, start ? 0 : App.position(this, item)); } }
    private void episode(Item e, boolean start) {
        if (e == null) return;
        App.series = item;
        App.queue = all; App.index = all.indexOf(e);
        PlayerActivity.start(this, start ? 0 : App.position(this, e));
    }

    private boolean first = true;
    @Override protected void onResume() {
        super.onResume();
        if (first || item == null) { first = false; return; }
        if (App.who == null || App.library == null) { finish(); return; }
        boolean hidden = over.hasFocus();
        draw();
        if (hidden && over.getVisibility() != View.VISIBLE) play.requestFocus();
        if (next == null || line == null) return;
        if (next.season != season) show(next.season); else line.getAdapter().notifyItemRangeChanged(0, shown.size(), "progress");
        if (line.hasFocus() || season == next.season) line.setSelectedPosition(Math.max(0, shown.indexOf(next)));
    }

    /** Down goes from the buttons to the seasons to the episodes, whatever is nearest. */
    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        if (e.getAction() == KeyEvent.ACTION_DOWN && (k == KeyEvent.KEYCODE_DPAD_UP || k == KeyEvent.KEYCODE_DPAD_DOWN) && buttons != null) {
            boolean down = k == KeyEvent.KEYCODE_DPAD_DOWN;
            if (line == null || all.isEmpty()) return true;
            if (buttons.hasFocus()) { if (down) focusSeason(); }
            else if (seasons.hasFocus()) { if (down) line.requestFocus(); else (play.getVisibility() == View.VISIBLE ? play : keep).requestFocus(); }
            else if (line.hasFocus()) { if (!down) focusSeason(); }
            else play.requestFocus();
            return true;
        }
        return super.dispatchKeyEvent(e);
    }
    private void focusSeason() { for (int i = 0; i < seasons.getChildCount(); i++) if (seasons.getChildAt(i).isSelected()) seasons.getChildAt(i).requestFocus(); }

    private static final class Holder extends RecyclerView.ViewHolder {
        Card card; TextView name;
        Holder(View v) { super(v); }
    }
    private final class Episodes extends RecyclerView.Adapter<Holder> {
        @Override public int getItemCount() { return shown.size(); }
        @NonNull @Override public Holder onCreateViewHolder(@NonNull ViewGroup p, int type) {
            DetailsActivity c = DetailsActivity.this;
            LinearLayout v = Ui.box(c, LinearLayout.VERTICAL);
            v.setClipChildren(false);
            int w = Ui.dp(c, Card.width(Card.EPISODE));
            v.setLayoutParams(new RecyclerView.LayoutParams(w, Ui.WRAP));
            Holder h = new Holder(v);
            v.addView(h.card = new Card(c, Card.EPISODE), Ui.lp(w, Ui.dp(c, Card.height(Card.EPISODE)), 0));
            v.addView(h.name = Ui.strong(c, "", 14));
            h.name.setPadding(0, Ui.dp(c, 11), 0, 0);
            Ui.oneLine(h.name);
            h.card.setOnClickListener(x -> { int at = h.getBindingAdapterPosition(); if (at >= 0) episode(shown.get(at), false); });
            return h;
        }
        @Override public void onBindViewHolder(@NonNull Holder h, int i, @NonNull List<Object> why) {
            if (why.isEmpty()) onBindViewHolder(h, i); else h.card.progress(App.progress(DetailsActivity.this, shown.get(i)));
        }
        @Override public void onBindViewHolder(@NonNull Holder h, int i) {
            Item e = shown.get(i);
            h.card.show(e, false, App.progress(DetailsActivity.this, e));
            h.name.setText(e.number + ".  " + e.name);
        }
    }
}
