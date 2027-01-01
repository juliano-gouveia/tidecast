package app.tidecast.tv;

import android.annotation.SuppressLint;
import android.view.*;
import androidx.annotation.NonNull;
import androidx.leanback.widget.*;
import androidx.recyclerview.widget.RecyclerView;
import java.util.*;

/** Everything in one category, as a wall of posters or channels. */
@SuppressLint({"ViewConstructor", "RestrictedApi"})
final class Grid extends VerticalGridView {
    private final BrowseActivity a;
    private String kind = Item.LIVE;
    private List<Item> shown = new ArrayList<>();
    private Set<String> favs = new HashSet<>();

    Grid(BrowseActivity a) {
        super(a);
        this.a = a;
        setItemAnimator(null);
        setClipToPadding(false);
        setPadding(Ui.dp(a, Rows.SIDE), Ui.dp(a, 14), Ui.dp(a, Rows.SIDE), Ui.dp(a, 48));
        // The highlighted line is always the first one, so the eye can stay in one place.
        setWindowAlignment(WINDOW_ALIGN_LOW_EDGE);
        setWindowAlignmentOffset(Ui.dp(a, 14)); setWindowAlignmentOffsetPercent(WINDOW_ALIGN_OFFSET_PERCENT_DISABLED);
        setItemAlignmentOffset(0); setItemAlignmentOffsetPercent(ITEM_ALIGN_OFFSET_PERCENT_DISABLED);
        setAdapter(new Items());
        addOnChildViewHolderSelectedListener(new OnChildViewHolderSelectedListener() {
            @Override public void onChildViewHolderSelected(@NonNull RecyclerView p, ViewHolder h, int at, int sub) { tell(); }
        });
    }
    private int across() { return kind.equals(Item.LIVE) ? 5 : 7; }
    private int shape() { return kind.equals(Item.LIVE) ? Card.LANE : Card.TILE; }
    private void tell() { int at = Math.max(0, getSelectedPosition()); if (getVisibility() == VISIBLE) a.stage.show(at < shown.size() ? shown.get(at) : null); }

    void show(String kind, List<Item> list) {
        this.kind = kind;
        shown = list;
        favs = App.favourites(a);
        setNumColumns(across());
        int gap = (Ui.dp(a, 960 - 2 * Rows.SIDE) - across() * Ui.dp(a, Card.width(shape()))) / (across() - 1);
        setHorizontalSpacing(gap); setVerticalSpacing(Math.max(gap, Ui.dp(a, 15))); // the line above is then just out of sight
        getAdapter().notifyDataSetChanged();
        setSelectedPosition(0);
        tell();
    }
    /** Shows a newer list, keeping the highlighted item. */
    void update(List<Item> list) {
        int was = Math.max(0, getSelectedPosition());
        String key = was < shown.size() ? shown.get(was).full() : "";
        boolean focus = hasFocus();
        shown = list;
        favs = App.favourites(a);
        getAdapter().notifyDataSetChanged();
        if (!select(key)) setSelectedPosition(Math.max(0, Math.min(was, shown.size() - 1)));
        if (focus) post(() -> { if (!hasFocus()) requestFocus(); });
    }
    /** After zapping in the player, that is the channel that was on. */
    boolean select(String key) {
        for (int i = 0; i < shown.size(); i++) if (shown.get(i).full().equals(key)) { setSelectedPosition(i); return true; }
        return false;
    }
    boolean isEmpty() { return shown.isEmpty(); }

    /** Every direction is worked out here, so fast presses cannot jump to another part of the screen. */
    boolean key(KeyEvent e) {
        int k = e.getKeyCode(), at = Math.max(0, getSelectedPosition()), last = shown.size() - 1, n = across();
        boolean up = k == KeyEvent.KEYCODE_DPAD_UP, down = k == KeyEvent.KEYCODE_DPAD_DOWN, left = k == KeyEvent.KEYCODE_DPAD_LEFT, right = k == KeyEvent.KEYCODE_DPAD_RIGHT;
        boolean press = e.getAction() == KeyEvent.ACTION_DOWN;
        if (k == KeyEvent.KEYCODE_MENU) { if (press && e.getRepeatCount() == 0 && at <= last) star(at); return true; }
        if (!press || !up && !down && !left && !right) return false;
        if (left && at % n == 0 || up && at < n) { if (e.getRepeatCount() == 0) a.openMenu(); return true; }
        if (right && (at % n == n - 1 || at == last) || down && at / n == last / n) return true;
        setSelectedPosition(Math.min(last, left ? at - 1 : right ? at + 1 : up ? at - n : at + n));
        return true;
    }
    private void star(int at) {
        a.star(shown.get(at));
        favs = App.favourites(a);
        getAdapter().notifyItemChanged(at, "star");
    }

    private static final class One extends ViewHolder { One(View v) { super(v); } }
    private final class Items extends RecyclerView.Adapter<One> {
        @Override public int getItemCount() { return shown.size(); }
        @Override public int getItemViewType(int i) { return shape(); }
        @NonNull @Override public One onCreateViewHolder(@NonNull ViewGroup p, int shape) {
            One h = new One(new Card(a, shape));
            h.itemView.setLayoutParams(new LayoutParams(Ui.dp(a, Card.width(shape)), Ui.dp(a, Card.height(shape))));
            h.itemView.setOnClickListener(x -> { int at = h.getBindingAdapterPosition(); if (at >= 0) a.choose(shown, at); });
            h.itemView.setOnLongClickListener(x -> { int at = h.getBindingAdapterPosition(); if (at >= 0) star(at); return true; });
            return h;
        }
        @Override public void onBindViewHolder(@NonNull One h, int i, @NonNull List<Object> why) {
            if (why.isEmpty()) onBindViewHolder(h, i); else ((Card) h.itemView).star(favs.contains(shown.get(i).full()));
        }
        @Override public void onBindViewHolder(@NonNull One h, int i) {
            Item it = shown.get(i);
            ((Card) h.itemView).show(it, favs.contains(it.full()), it.live() ? 0 : App.progress(a, it));
        }
    }
}
