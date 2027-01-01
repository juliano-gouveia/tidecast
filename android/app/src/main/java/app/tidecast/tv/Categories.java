package app.tidecast.tv;

import android.content.Context;
import android.annotation.SuppressLint;
import android.app.*;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import androidx.annotation.NonNull;
import androidx.leanback.widget.*;
import androidx.recyclerview.widget.RecyclerView;
import java.util.*;

/** The categories of a section, inside the menu: find, reorganise, pin and hide. */
@SuppressLint({"ViewConstructor", "RestrictedApi"})
final class Categories extends LinearLayout {
    private final BrowseActivity a;
    private String kind = Item.LIVE;
    private final List<String> allGroups = new ArrayList<>(), groups = new ArrayList<>(); // all, and those that match the search
    private final Set<String> pins = new HashSet<>();
    private final Map<String, String> origins = new HashMap<>(); // names of the sources a category comes from
    private final Map<String, Integer> counts = new HashMap<>();
    private int total;
    private final VerticalGridView groupList;
    private final EditText find;
    private final TextView organise, title;
    private boolean moving, loading;
    private String held; // the category being moved
    private int turn;
    private final Runnable findSoon = this::showGroups;

    Categories(BrowseActivity a) {
        super(a);
        this.a = a;
        setOrientation(VERTICAL);
        int side = Ui.dp(a, 32);
        addView(title = Ui.display(a, "", 24));
        title.setPadding(side, 0, side, Ui.dp(a, 6));
        LinearLayout tools = Ui.box(a, HORIZONTAL);
        tools.setGravity(Gravity.CENTER_VERTICAL);
        find = Ui.search(a, "Find category", findSoon, this::toGroups);
        organise = Ui.button(a, "", v -> organise(!moving));
        organise.setPadding(Ui.dp(a, 12), Ui.dp(a, 10), Ui.dp(a, 12), Ui.dp(a, 10));
        sortIcon(true);
        LayoutParams fp = Ui.lp(0, Ui.WRAP, 1);
        fp.rightMargin = Ui.dp(a, 12);
        tools.addView(find, fp); tools.addView(organise);
        tools.setPadding(side, 0, Ui.dp(a, 20), Ui.dp(a, 10));
        addView(tools);
        groupList = new VerticalGridView(a);
        groupList.setNumColumns(1);
        groupList.setItemAnimator(null);
        groupList.setPadding(0, 0, 0, Ui.dp(a, 24));
        groupList.setClipToPadding(false);
        groupList.setAdapter(new Groups());
        addView(groupList, Ui.lp(Ui.FILL, 0, 1));
    }

    void show(String kind, String current) {
        if (moving) organise(false);
        this.kind = kind;
        int id = ++turn;
        title.setText(kind.equals(Item.LIVE) ? "Live TV" : kind.equals(Item.MOVIES) ? "Movies" : "Series");
        find.setText("");
        App.ui.removeCallbacks(findSoon);
        Library p = App.library;
        List<Item> ready = p.peek(kind);
        loading = ready == null;
        rebuild(loading ? new ArrayList<>() : ready);
        groupList.setSelectedPosition(Math.max(0, groups.indexOf(current)));
        groupList.requestFocus();
        if (!loading) return;
        App.run(() -> p.load(kind), (list, error) -> {
            if (id != turn || a.isDestroyed()) return;
            loading = false;
            if (error != null) { Updater.say(a, error); return; }
            rebuild(list);
            groupList.setSelectedPosition(Math.max(0, groups.indexOf(current)));
        });
    }
    private void rebuild(List<Item> items) {
        allGroups.clear(); counts.clear(); origins.clear();
        total = 0;
        boolean merged = App.library.merged();
        for (Item i : items) {
            if (i.live() && Names.heading(i.name)) continue;
            total++;
            Integer n = counts.get(i.group);
            if (n == null) allGroups.add(i.group);
            if (merged) {
                String s = App.library.sourceName(i), had = origins.get(i.group);
                if (had == null) origins.put(i.group, s); else if (!had.contains(s)) origins.put(i.group, had + " " + s);
            }
            counts.put(i.group, n == null ? 1 : n + 1);
        }
        sortGroups();
        showGroups();
    }

    /** This profile's order: its pins, then its own order, then the rest as the source lists them. */
    static void sort(Context a, String kind, List<String> names, Set<String> pins) {
        pins.clear();
        Set<String> here = new HashSet<>(names);
        for (String g : App.order(a, "pins.", kind)) if (here.contains(g) && !g.isEmpty()) pins.add(g);
        Map<String, Integer> at = new HashMap<>();
        for (String g : App.order(a, "pins.", kind)) if (pins.contains(g)) at.put(g, at.size() - 1_000_000);
        for (String g : App.order(a, "order.", kind)) if (!at.containsKey(g)) at.put(g, at.size());
        Collections.sort(names, (x, y) -> Integer.compare(at.containsKey(x) ? at.get(x) : Integer.MAX_VALUE, at.containsKey(y) ? at.get(y) : Integer.MAX_VALUE));
    }
    static void pin(Activity a, String kind, String g, boolean on) {
        List<String> saved = App.order(a, "pins.", kind);
        saved.remove(g);
        if (on) saved.add(0, g);
        App.saveOrder(a, "pins.", kind, saved);
    }
    private void sortGroups() {
        allGroups.remove("");
        sort(a, kind, allGroups, pins);
        allGroups.add(0, "");
    }
    /** Shows the categories that match the search, by their own name or their source's. */
    private void showGroups() {
        String[] words = BrowseActivity.plain(find.getText().toString()).trim().split("\\s+");
        groups.clear();
        for (String g : allGroups) {
            String n = BrowseActivity.plain(g + " " + (origins.containsKey(g) ? origins.get(g) : ""));
            boolean ok = true;
            for (String w : words) ok &= n.contains(w);
            if (ok || g.isEmpty()) groups.add(g);
        }
        groupList.getAdapter().notifyDataSetChanged();
    }
    private void groupMenu(View at, String g) {
        if (g.isEmpty() || moving) return;
        boolean pinned = pins.contains(g);
        PopupMenu m = new PopupMenu(a, at, Gravity.RIGHT);
        m.getMenu().add(0, 1, 0, pinned ? "Unpin" : "Pin to top");
        m.getMenu().add(0, 2, 1, "Hide");
        m.setOnMenuItemClickListener(i -> {
            if (i.getItemId() == 2) { a.hideGroup(kind, g); return true; }
            pin(a, kind, g, !pinned);
            sortGroups(); showGroups();
            groupList.setSelectedPosition(groups.indexOf(g));
            a.again();
            return true;
        });
        m.show();
    }

    /** The button shows arrows, and the word Done while categories are being moved. */
    private void sortIcon(boolean on) {
        Drawable d = on ? a.getDrawable(R.drawable.sort).mutate() : null;
        if (d != null) d.setTintList(organise.getTextColors());
        organise.setCompoundDrawablesWithIntrinsicBounds(d, null, null, null);
        organise.setText(on ? "" : "Done");
        organise.setContentDescription(on ? "Reorganise categories" : null);
    }
    boolean moving() { return moving; }
    void organise(boolean on) {
        if (on && loading) return;
        moving = on; held = null;
        find.setText("");
        App.ui.removeCallbacks(findSoon);
        sortIcon(!on);
        showGroups();
        if (on) {
            Toast.makeText(a, "Press OK on a category, move it with Up and Down, then press OK again.", Toast.LENGTH_LONG).show();
            groupList.setSelectedPosition(Math.min(Math.max(1, groupList.getSelectedPosition()), groups.size() - 1));
            groupList.requestFocus();
        } else organise.requestFocus();
    }
    /** Moves the held category one place. Pinned ones stay together at the top. */
    private void move(int by) {
        int at = groups.indexOf(held), to = at + by;
        if (at < 1 || to < 1 || to >= groups.size() || pins.contains(held) != pins.contains(groups.get(to))) return;
        Collections.swap(groups, at, to);
        groupList.getAdapter().notifyItemMoved(at, to);
        groupList.setSelectedPosition(to);
        allGroups.clear(); allGroups.addAll(groups);
        // Categories this source does not have keep their place for the sources that do.
        List<String> top = new ArrayList<>(), rest = new ArrayList<>();
        for (String g : allGroups) if (!g.isEmpty()) (pins.contains(g) ? top : rest).add(g);
        for (String g : App.order(a, "pins.", kind)) if (!counts.containsKey(g)) top.add(g);
        for (String g : App.order(a, "order.", kind)) if (!counts.containsKey(g)) rest.add(g);
        App.saveOrder(a, "pins.", kind, top);
        App.saveOrder(a, "order.", kind, rest);
    }

    // ---- remote ----
    private void toGroups() { if (groupList.getChildCount() > 0) groupList.requestFocus(); }
    /** True if Back was used up here. */
    boolean back() { if (!moving) return false; organise(false); a.again(); return true; }

    /** Up and Down stay in the list, however fast they come. */
    boolean key(KeyEvent e) {
        int k = e.getKeyCode();
        boolean up = k == KeyEvent.KEYCODE_DPAD_UP, down = k == KeyEvent.KEYCODE_DPAD_DOWN, left = k == KeyEvent.KEYCODE_DPAD_LEFT, right = k == KeyEvent.KEYCODE_DPAD_RIGHT;
        boolean press = e.getAction() == KeyEvent.ACTION_DOWN;
        if (moving && groupList.hasFocus()) {
            if (k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER) {
                int at = groupList.getSelectedPosition();
                if (!press || e.getRepeatCount() > 0 || at < 1) return true;
                held = held == null ? groups.get(at) : null;
                groupList.getAdapter().notifyItemChanged(at, "held");
                return true;
            }
            if (left || right) return true;
            if (held != null && (up || down)) { if (press) move(up ? -1 : 1); return true; }
        }
        if (!up && !down && !left && !right || !press) return false;
        if (groupList.hasFocus()) {
            if (left) { a.menu.sections(); return true; }
            if (right) { a.closeMenu(); return true; }
            int at = Math.max(0, groupList.getSelectedPosition()), last = groups.size() - 1;
            if (up && at == 0) { if (e.getRepeatCount() == 0) find.requestFocus(); return true; }
            groupList.setSelectedPosition(Math.max(0, Math.min(last, up ? at - 1 : at + 1)));
            return true;
        }
        if (down) toGroups();
        else if (right && find.hasFocus() && find.getSelectionEnd() == find.length()) organise.requestFocus();
        else if (left && organise.hasFocus()) find.requestFocus();
        else if (left && find.hasFocus() && find.getSelectionStart() > 0) return false;
        else if (right && find.hasFocus()) return false;
        else if (left) a.menu.sections();
        return true;
    }

    private static final class Holder extends RecyclerView.ViewHolder {
        TextView name, extra;
        Holder(View v) { super(v); }
    }
    /** Text that changes colour with the row it is in. Android only passes that on if it is set before the text is added. */
    private static TextView like(TextView t) { t.setTextColor(Ui.textColors(Ui.alpha(Ui.TEXT, 0xA8))); t.setDuplicateParentStateEnabled(true); return t; }

    private final class Groups extends RecyclerView.Adapter<Holder> {
        @Override public int getItemCount() { return groups.size(); }
        @NonNull @Override public Holder onCreateViewHolder(@NonNull ViewGroup p, int t) {
            LinearLayout v = Ui.box(a, HORIZONTAL);
            v.setGravity(Gravity.CENTER_VERTICAL);
            v.setFocusable(true); v.setClickable(true);
            v.setBackground(Ui.focusable(a));
            v.setPadding(Ui.dp(a, 32), 0, Ui.dp(a, 24), 0);
            v.setLayoutParams(new RecyclerView.LayoutParams(Ui.FILL, Ui.dp(a, 42)));
            Holder h = new Holder(v);
            h.name = like(Ui.text(a, "", 17, 0)); h.extra = like(Ui.text(a, "", 13, 0));
            v.addView(h.name, Ui.lp(0, Ui.WRAP, 1));
            Ui.oneLine(h.name);
            v.addView(h.extra);
            h.extra.setPadding(Ui.dp(a, 10), 0, 0, 0);
            v.setOnLongClickListener(x -> { int at = h.getBindingAdapterPosition(); if (at >= 0) groupMenu(v, groups.get(at)); return true; });
            v.setOnClickListener(x -> { int at = h.getBindingAdapterPosition(); if (at >= 0 && !moving && !loading) a.browse(kind, groups.get(at)); });
            return h;
        }
        @Override public void onBindViewHolder(@NonNull Holder h, int i) {
            String g = groups.get(i);
            Integer n = g.isEmpty() ? Integer.valueOf(total) : counts.get(g);
            h.name.setText(g.isEmpty() ? "Everything" : (g.equals(held) ? "↕  " : "") + Names.tidy(g));
            h.extra.setText(loading ? "Loading…" : n == null ? "" : (pins.contains(g) ? "Pinned   " : "") + String.format(Locale.getDefault(), "%,d", n));
            h.itemView.setSelected(g.equals(held));
        }
    }
}
