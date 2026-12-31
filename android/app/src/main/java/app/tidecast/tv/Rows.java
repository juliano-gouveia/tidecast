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
    static final int LIMIT = 40, SIDE = 56;

    static final class Row {
        final String key, title;
        List<Item> items = Collections.emptyList();
        List<Item> all = items; // a row with a "See all" holds only the first ones
        String kind, group; // where "See all" leads, or null
        boolean wide; // large pictures instead of posters
        Row(String key, String title) { this.key = key; this.title = title; }
        static Row of(String key, String title, List<Item> all) {
            Row r = new Row(key, title);
            r.all = r.items = all;
            return r;
        }
        Row to(String kind, String group) {
            this.kind = kind; this.group = group;
            if (all.size() > LIMIT) items = new ArrayList<>(all.subList(0, LIMIT));
            return this;
        }
        boolean more() { return kind != null && all.size() > items.size(); }
        Row wide() { wide = true; return this; }
        int shape() { if (wide && !items.get(0).live()) return Card.WIDE; return items.get(0).live() ? Card.CHANNEL : Card.POSTER; }
    }
    interface Host {
        void open(Row r, Item i);
        void hold(Row r, Item i);
        void all(String kind, String group);
        void highlight(Row r, Item i);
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
        setPadding(0, 0, 0, Ui.dp(c, 260));
        setWindowAlignment(WINDOW_ALIGN_LOW_EDGE);
        setWindowAlignmentOffset(0); setWindowAlignmentOffsetPercent(WINDOW_ALIGN_OFFSET_PERCENT_DISABLED);
        setItemAlignmentOffset(0); setItemAlignmentOffsetPercent(ITEM_ALIGN_OFFSET_PERCENT_DISABLED);
        setItemAnimator(null);
        setHasFixedSize(true);
        for (int i = 0; i < 4; i++) pool.setMaxRecycledViews(i, 24);
        adapter.setHasStableIds(false);
        setAdapter(adapter);
        addOnChildViewHolderSelectedListener(new OnChildViewHolderSelectedListener() {
            @Override public void onChildViewHolderSelected(@NonNull RecyclerView p, ViewHolder h, int at, int sub) { tell(); }
        });
    }

    List<Row> rows() { return rows; }
    /** Drawing everything again is slow and shows, so it is only done when something changed. */
    private String sign(List<Row> list, Set<String> favs) {
        StringBuilder s = new StringBuilder();
        for (Row r : list) {
            s.append('\n').append(r.key).append(r.title).append(r.all.size());
            for (Item i : r.items) s.append('|').append(i.full()).append(i.logo.length()).append(favs.contains(i.full())).append(i.live() ? 0 : App.progress(getContext(), i));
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
        Integer place = at >= 0 && at < rows.size() ? places.get(rows.get(at).key) : null;
        return place == null || place <= 0;
    }
    void home() { places.clear(); adapter.notifyDataSetChanged(); setSelectedPosition(0); tell(); }
    void forget() { signed = ""; places.clear(); rows = new ArrayList<>(); adapter.notifyDataSetChanged(); setSelectedPosition(0); }
    void star(Item i, Set<String> favs) {
        this.favs = favs;
        for (int r = 0; r < getChildCount(); r++) {
            Holder h = (Holder) getChildViewHolder(getChildAt(r));
            for (int k = 0; k < h.line.getChildCount(); k++) {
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
        TextView title; HorizontalGridView line; Row row;
        Holder(View v) { super(v); }
    }
    private final class Adapter extends RecyclerView.Adapter<Holder> {
        @Override public int getItemCount() { return rows.size(); }
        @Override public int getItemViewType(int i) { return rows.get(i).shape(); }
        @NonNull @Override public Holder onCreateViewHolder(@NonNull ViewGroup p, int type) {
            Context c = getContext();
            LinearLayout v = Ui.box(c, LinearLayout.VERTICAL);
            v.setClipChildren(false);
            v.setLayoutParams(new LayoutParams(Ui.FILL, Ui.WRAP));
            Holder h = new Holder(v);
            h.title = Ui.strong(c, "", 17);
            h.title.setPadding(Ui.dp(c, SIDE), Ui.dp(c, 6), Ui.dp(c, SIDE), 0);
            Ui.oneLine(h.title);
            v.addView(h.title);
            HorizontalGridView g = h.line = new HorizontalGridView(c);
            g.setClipToPadding(false); g.setClipChildren(false);
            int side = Ui.dp(c, SIDE), pad = Ui.dp(c, 12);
            g.setPadding(side, pad, side, pad);
            g.setWindowAlignment(WINDOW_ALIGN_BOTH_EDGE);
            g.setWindowAlignmentOffset(side); g.setWindowAlignmentOffsetPercent(WINDOW_ALIGN_OFFSET_PERCENT_DISABLED);
            g.setItemAlignmentOffset(0); g.setItemAlignmentOffsetPercent(ITEM_ALIGN_OFFSET_PERCENT_DISABLED);
            g.setHorizontalSpacing(Ui.dp(c, 16));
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
            v.addView(g, Ui.lp(Ui.FILL, Ui.dp(c, Card.height(type) + 24), 0));
            return h;
        }
        @Override public void onBindViewHolder(@NonNull Holder h, int i) {
            Row r = rows.get(i);
            h.row = null;
            h.title.setText(r.title);
            h.line.setAdapter(new Cards(r));
            Integer at = places.get(r.key);
            h.line.setSelectedPosition(at == null ? 0 : Math.min(at, h.line.getAdapter().getItemCount() - 1));
            h.row = r;
        }
        @Override public void onViewRecycled(@NonNull Holder h) { h.row = null; h.line.setAdapter(null); }
    }

    private static final class One extends ViewHolder { One(View v) { super(v); } }

    private final class Cards extends RecyclerView.Adapter<One> {
        final Row row;
        Cards(Row r) { row = r; }
        @Override public int getItemCount() { return row.items.size() + (row.more() ? 1 : 0); }
        @Override public int getItemViewType(int i) { return row.shape(); }
        @NonNull @Override public One onCreateViewHolder(@NonNull ViewGroup p, int shape) {
            Card c = new Card(getContext(), shape);
            c.setLayoutParams(new LayoutParams(Ui.dp(getContext(), Card.width(shape)), Ui.dp(getContext(), Card.height(shape))));
            return new One(c);
        }
        @Override public void onBindViewHolder(@NonNull One h, int i) {
            Card c = (Card) h.itemView;
            if (i >= row.items.size()) {
                c.setTag(null);
                c.more(row.all.size());
                c.setOnClickListener(v -> host.all(row.kind, row.group));
                c.setOnLongClickListener(null);
                return;
            }
            Item it = row.items.get(i);
            c.setTag(it);
            c.show(it, favs.contains(it.full()), it.live() ? 0 : App.progress(getContext(), it));
            c.setOnClickListener(v -> host.open(row, it));
            c.setOnLongClickListener(v -> { host.hold(row, it); return true; });
        }
    }
}
