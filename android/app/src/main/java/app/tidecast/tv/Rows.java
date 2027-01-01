package app.tidecast.tv;

import android.annotation.SuppressLint;
import android.content.Context;
import android.view.*;
import android.widget.*;
import androidx.annotation.NonNull;
import androidx.leanback.widget.*;
import androidx.recyclerview.widget.RecyclerView;
import java.util.*;

/** Rows of cards. The highlighted row is always the top one, at the foot of the screen. */
@SuppressLint({"ViewConstructor", "RestrictedApi"})
final class Rows extends VerticalGridView {
    /** Where a row starts, and how much stands over and under its cards. */
    static final int SIDE = 40, HEAD = 32;
    static int foot(int shape) { return shape == Card.CHANNEL ? 50 : 74; }

    static final class Row {
        final String key, title;
        final List<Item> items; // all of them: cards are only made for what is on screen
        final int mark; // changes when the list does
        boolean hero; // a few titles, large, one at a time
        private Row(String key, String title, List<Item> items) {
            this.key = key; this.title = title; this.items = items;
            int m = items.size();
            for (Item i : items) m = 31 * (31 * m + i.key().hashCode()) + i.name.hashCode() + i.logo.hashCode();
            mark = m;
        }
        static Row of(String key, String title, List<Item> items) { return new Row(key, title, items); }
        static Row hero(List<Item> items) { Row r = new Row("hero", "", items); r.hero = true; return r; }
        int shape() { return hero ? Card.HERO : items.get(0).live() ? Card.CHANNEL : Card.POSTER; }
    }
    interface Host {
        void open(Row r, Item i);
        void hold(Row r, Item i);
        void highlight(Row r, Item i);
        void play(Item i);
        void glow(android.graphics.drawable.Drawable d);
    }

    private final Host host;
    private List<Row> rows = new ArrayList<>();
    private Set<String> favs = new HashSet<>();
    private final Map<String, Integer> places = new HashMap<>(); // how far along each row the highlight was
    private final RecycledViewPool pool = new RecycledViewPool();
    private final Adapter adapter = new Adapter();

    Rows(Context c, Host host) {
        super(c);
        this.host = host;
        setClipToPadding(false);
        setPadding(0, 0, 0, Ui.dp(c, 300));
        setWindowAlignment(WINDOW_ALIGN_LOW_EDGE);
        setWindowAlignmentOffset(0); setWindowAlignmentOffsetPercent(WINDOW_ALIGN_OFFSET_PERCENT_DISABLED);
        setItemAlignmentOffset(0); setItemAlignmentOffsetPercent(ITEM_ALIGN_OFFSET_PERCENT_DISABLED);
        setItemAnimator(null);
        setHasFixedSize(true);
        for (int i = 0; i < 2; i++) pool.setMaxRecycledViews(i, 36);
        adapter.setHasStableIds(false);
        setAdapter(adapter);
        addOnChildViewHolderSelectedListener(new OnChildViewHolderSelectedListener() {
            @Override public void onChildViewHolderSelected(@NonNull RecyclerView p, ViewHolder h, int at, int sub) { tell(); }
        });
    }

    List<Row> rows() { return rows; }
    /** Drawing everything again is slow and shows, so it is only done when something changed. */
    private String sign(List<Row> list, Set<String> favs) {
        StringBuilder s = new StringBuilder().append(favs.hashCode());
        for (Row r : list) {
            s.append('\n').append(r.key).append(r.title).append(r.mark);
            // Anything half watched is near the start of some row, and a change there draws them all again.
            for (Item i : r.items.subList(0, Math.min(40, r.items.size()))) if (!i.live()) s.append('|').append(App.progress(getContext(), i));
        }
        return s.toString();
    }
    private String signed = "";

    /** Shows these rows, keeping the highlight where it was if that row is still there. */
    void set(List<Row> next, Set<String> favs) {
        String now = sign(next, favs);
        if (now.equals(signed)) return;
        signed = now;
        boolean focus = hasFocus();
        int at = getSelectedPosition();
        String key = at >= 0 && at < rows.size() ? rows.get(at).key : null;
        this.favs = favs;
        rows = next;
        adapter.notifyDataSetChanged();
        int to = 0;
        for (int i = 0; i < rows.size(); i++) if (rows.get(i).key.equals(key)) to = i;
        if (to != at) setSelectedPosition(to);
        if (focus) post(() -> { if (!hasFocus() || getFocusedChild() == null) requestFocus(); });
        tell();
    }
    /** True at the first card of a row, where Left leads out. */
    boolean atStart() {
        int at = getSelectedPosition();
        Holder h = holder();
        if (h != null && h.hero != null) return h.hero.first();
        Integer place = at >= 0 && at < rows.size() ? places.get(rows.get(at).key) : null;
        return place == null || place <= 0;
    }
    private Holder holder() { return (Holder) findViewHolderForAdapterPosition(Math.max(0, getSelectedPosition())); }
    /** The cards of the highlighted row. */
    HorizontalGridView line() { Holder h = holder(); return h == null ? null : h.line; }
    android.graphics.drawable.Drawable picture() { Holder h = holder(); return h == null || h.hero == null ? null : h.hero.picture(); }
    /** Whether every picture on screen is there, or is known to be missing. */
    boolean settled() {
        if (isLayoutRequested() || !rows.isEmpty() && getChildCount() == 0) return false;
        for (int r = 0; r < getChildCount(); r++) {
            if (getChildAt(r).getTop() >= getHeight()) continue;
            Holder h = (Holder) getChildViewHolder(getChildAt(r));
            if (h.hero != null && !h.hero.settled()) return false;
            if (h.line != null) for (int k = 0; k < h.line.getChildCount(); k++) { View v = h.line.getChildAt(k); if (v.getLeft() < getWidth() && v instanceof Card && ((Card) v).loading()) return false; }
        }
        return true;
    }
    /** True when nothing moves. */
    boolean still() {
        HorizontalGridView l = line();
        return getScrollState() == SCROLL_STATE_IDLE && !isLayoutRequested() && (l == null || l.getScrollState() == SCROLL_STATE_IDLE && !l.isLayoutRequested());
    }
    /** Moves the cards after one of them aside. */
    void push(HorizontalGridView l, int after, float by) {
        for (int i = 0; i < l.getChildCount(); i++) { View v = l.getChildAt(i); v.setTranslationX(l.getChildAdapterPosition(v) > after ? by : 0); }
    }
    void home() { places.clear(); adapter.notifyDataSetChanged(); setSelectedPosition(0); tell(); }
    void forget() { signed = ""; places.clear(); rows = new ArrayList<>(); adapter.notifyDataSetChanged(); setSelectedPosition(0); }
    void star(Item i, Set<String> favs) {
        this.favs = favs;
        for (int r = 0; r < getChildCount(); r++) {
            Holder h = (Holder) getChildViewHolder(getChildAt(r));
            if (h.line != null) for (int k = 0; k < h.line.getChildCount(); k++) {
                Object t = h.line.getChildAt(k).getTag();
                if (t instanceof Item && ((Item) t).full().equals(i.full())) ((Card) h.line.getChildAt(k)).star(favs.contains(i.full()));
            }
        }
    }

    /** Reports what is highlighted. */
    void tell() {
        int at = Math.max(0, getSelectedPosition());
        for (int i = at; i < rows.size(); i++) {
            Row r = rows.get(i);
            if (r.items.isEmpty()) continue;
            Integer place = i == at ? places.get(r.key) : Integer.valueOf(0);
            host.highlight(r, r.items.get(Math.min(place == null ? 0 : place, r.items.size() - 1)));
            return;
        }
        host.highlight(null, null);
    }

    private static final class Holder extends ViewHolder {
        TextView title; HorizontalGridView line; Row row; Hero hero;
        Holder(View v) { super(v); }
    }
    private final class Adapter extends RecyclerView.Adapter<Holder> {
        @Override public int getItemCount() { return rows.size(); }
        @Override public int getItemViewType(int i) { return rows.get(i).shape(); }
        @NonNull @Override public Holder onCreateViewHolder(@NonNull ViewGroup p, int type) {
            Context c = getContext();
            if (type == Card.HERO) {
                FrameLayout f = new FrameLayout(c);
                f.setLayoutParams(new LayoutParams(Ui.FILL, Ui.dp(c, Card.height(type) + 10)));
                Holder h = new Holder(f);
                FrameLayout.LayoutParams hp = new FrameLayout.LayoutParams(Ui.dp(c, Card.width(type)), Ui.dp(c, Card.height(type)));
                hp.leftMargin = Ui.dp(c, SIDE);
                f.addView(h.hero = new Hero(c, host, () -> getSelectedPosition() <= 0 && getScrollState() == SCROLL_STATE_IDLE), hp);
                return h;
            }
            LinearLayout v = Ui.box(c, LinearLayout.VERTICAL);
            v.setClipChildren(false);
            v.setLayoutParams(new LayoutParams(Ui.FILL, Ui.dp(c, HEAD + Card.height(type) + foot(type))));
            Holder h = new Holder(v);
            h.title = Ui.title(c, "", 18);
            h.title.setPadding(Ui.dp(c, SIDE), 0, Ui.dp(c, SIDE), 0);
            h.title.setGravity(Gravity.CENTER_VERTICAL);
            Ui.oneLine(h.title);
            v.addView(h.title, Ui.lp(Ui.FILL, Ui.dp(c, HEAD), 0));
            HorizontalGridView g = h.line = new HorizontalGridView(c);
            g.setClipToPadding(false); g.setClipChildren(false);
            int side = Ui.dp(c, SIDE);
            g.setPadding(side, 0, side, 0);
            g.setWindowAlignment(WINDOW_ALIGN_NO_EDGE); // the highlighted card is always the first one, where it opens up
            g.setWindowAlignmentOffset(side); g.setWindowAlignmentOffsetPercent(WINDOW_ALIGN_OFFSET_PERCENT_DISABLED);
            g.setItemAlignmentOffset(0); g.setItemAlignmentOffsetPercent(ITEM_ALIGN_OFFSET_PERCENT_DISABLED);
            g.setHorizontalSpacing(Ui.dp(c, 8));
            g.setInitialPrefetchItemCount(8);
            g.setItemAnimator(null);
            g.setHasFixedSize(true);
            g.setRecycledViewPool(pool);
            g.addOnChildViewHolderSelectedListener(new OnChildViewHolderSelectedListener() {
                @Override public void onChildViewHolderSelected(@NonNull RecyclerView r, ViewHolder x, int at, int sub) {
                    if (h.row == null || at < 0 || !g.hasFocus()) return;
                    places.put(h.row.key, at);
                    if (getSelectedPosition() == h.getBindingAdapterPosition()) tell();
                }
            });
            v.addView(g, Ui.lp(Ui.FILL, Ui.dp(c, Card.height(type)), 0));
            return h;
        }
        @Override public void onBindViewHolder(@NonNull Holder h, int i) {
            Row r = rows.get(i);
            if (h.hero != null) { h.hero.show(r); return; }
            h.row = null;
            h.title.setText(r.title);
            h.line.setAdapter(new Cards(r));
            Integer at = places.get(r.key);
            h.line.setSelectedPosition(at == null ? 0 : Math.min(at, h.line.getAdapter().getItemCount() - 1));
            h.row = r;
        }
        @Override public void onViewRecycled(@NonNull Holder h) { h.row = null; if (h.line != null) h.line.setAdapter(null); }
    }

    private static final class One extends ViewHolder { One(View v) { super(v); } }

    private final class Cards extends RecyclerView.Adapter<One> {
        final Row row;
        Cards(Row r) { row = r; }
        @Override public int getItemCount() { return row.items.size(); }
        @Override public int getItemViewType(int i) { return row.shape(); }
        @NonNull @Override public One onCreateViewHolder(@NonNull ViewGroup p, int shape) {
            Card c = new Card(getContext(), shape);
            c.setLayoutParams(new LayoutParams(Ui.dp(getContext(), Card.width(shape)), Ui.dp(getContext(), Card.height(shape))));
            return new One(c);
        }
        @Override public void onBindViewHolder(@NonNull One h, int i) {
            Card c = (Card) h.itemView;
            Item it = row.items.get(i);
            c.setTag(it);
            c.setTranslationX(0);
            c.show(it, favs.contains(it.full()), it.live() ? 0 : App.progress(getContext(), it));
            c.setOnClickListener(v -> host.open(row, it));
            c.setOnLongClickListener(v -> { host.hold(row, it); return true; });
        }
    }
}
