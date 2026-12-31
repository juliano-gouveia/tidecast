package app.tidecast.tv;

import android.app.*;
import android.content.Intent;
import android.os.Bundle;
import android.text.*;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.*;
import com.bumptech.glide.Glide;
import java.text.Normalizer;
import java.util.*;

public final class BrowseActivity extends Activity {
    static final String FAVS = "favs", RECENT = "recent";
    private String tab = Item.LIVE, group = "";
    private List<Item> items = new ArrayList<>(), shown = new ArrayList<>();
    private final List<String> groups = new ArrayList<>();
    private final Map<String, Integer> counts = new HashMap<>();
    private Set<String> favs = new HashSet<>();
    private final Map<String, TextView> tabs = new LinkedHashMap<>();
    private RecyclerView groupList, itemList;
    private GridLayoutManager grid;
    private EditText search;
    private TextView note, from;
    private boolean refreshing, loading;
    private Library preloaded;
    private long notBefore;
    private final Runnable clock = this::clock;
    private int loadId;
    private final Runnable filterSoon = this::filter;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (App.library == null) { finish(); return; }
        LinearLayout page = Ui.box(this, LinearLayout.VERTICAL);
        int side = Ui.dp(this, 32);
        page.setPadding(side, Ui.dp(this, 18), side, 0);

        LinearLayout top = Ui.box(this, LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        tab(top, Item.LIVE, "Live"); tab(top, Item.MOVIES, "Movies"); tab(top, Item.SERIES, "Series"); tab(top, FAVS, "Favourites"); tab(top, RECENT, "Recent");
        search = Ui.input(this, "Search", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        search.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int c, int d) { }
            public void onTextChanged(CharSequence s, int a, int c, int d) { }
            public void afterTextChanged(Editable e) { App.ui.removeCallbacks(filterSoon); App.ui.postDelayed(filterSoon, 250); }
        });
        LinearLayout.LayoutParams sp = Ui.lp(0, Ui.WRAP, 1);
        sp.leftMargin = sp.rightMargin = Ui.dp(this, 16);
        top.addView(from = Ui.button(this, "", v -> sources()));
        from.setMaxWidth(Ui.dp(this, 150)); Ui.oneLine(from);
        TextView who = Ui.button(this, App.who.name, v -> { startActivity(new Intent(this, LoginActivity.class).putExtra(LoginActivity.SWITCH, true)); finish(); });
        who.setMaxWidth(Ui.dp(this, 120)); Ui.oneLine(who);
        top.addView(who);
        top.addView(Ui.button(this, "Settings", v -> SettingsActivity.open(this)));
        top.addView(search, sp); // last, because the TV keyboard opens as soon as it is highlighted
        page.addView(top);

        LinearLayout body = Ui.box(this, LinearLayout.HORIZONTAL);
        groupList = new RecyclerView(this);
        groupList.setLayoutManager(new LinearLayoutManager(this));
        groupList.setAdapter(new Groups());
        body.addView(groupList, Ui.lp(Ui.dp(this, 220), Ui.FILL, 0));
        FrameLayout right = new FrameLayout(this);
        itemList = new RecyclerView(this);
        itemList.setLayoutManager(grid = new GridLayoutManager(this, 1));
        itemList.setItemAnimator(null); groupList.setItemAnimator(null);
        itemList.setAdapter(new Items());
        right.addView(itemList);
        note = Ui.text(this, "", 17, Ui.DIM);
        note.setGravity(Gravity.CENTER);
        right.addView(note, new FrameLayout.LayoutParams(Ui.FILL, Ui.dp(this, 200)));
        LinearLayout.LayoutParams rp = Ui.lp(0, Ui.FILL, 1);
        rp.leftMargin = Ui.dp(this, 16);
        body.addView(right, rp);
        LinearLayout.LayoutParams bp = Ui.lp(Ui.FILL, 0, 1);
        bp.topMargin = Ui.dp(this, 12);
        page.addView(body, bp);
        for (RecyclerView r : new RecyclerView[]{groupList, itemList}) { r.setClipToPadding(false); r.setPadding(0, 0, 0, Ui.dp(this, 24)); }
        setContentView(page);
        show(App.who.start);
    }

    /** Draws what depends on settings, then opens a section. */
    private void show(String name) {
        Profile p = App.who;
        tabs.get(Item.MOVIES).setVisibility(p.movies ? View.VISIBLE : View.GONE);
        tabs.get(Item.SERIES).setVisibility(p.series ? View.VISIBLE : View.GONE);
        tabs.get(RECENT).setVisibility(p.recent ? View.VISIBLE : View.GONE);
        from.setText(App.library.title());
        if (App.library.problem != null) { Toast.makeText(this, App.library.problem, Toast.LENGTH_LONG).show(); App.library.problem = null; }
        if (!tabs.containsKey(name) || tabs.get(name).getVisibility() != View.VISIBLE) name = Item.LIVE;
        tabs.get(name).requestFocus();
        open(name);
    }

    /** Builds the lists again after sources or settings changed. */
    private void reload() {
        App.changed = false;
        Profile p = App.who;
        if (p.sources.isEmpty()) {
            startActivity(new Intent(this, SourceActivity.class).putExtra(SourceActivity.ENTER, true));
            finish();
            return;
        }
        int id = ++loadId;
        loading = true; items = new ArrayList<>(); group = "";
        rebuild();
        note.setText("Loading…");
        Library old = App.library;
        App.run(() -> Library.open(getApplicationContext(), p, old.providers()), (lib, error) -> {
            if (id != loadId || isDestroyed()) return;
            if (error != null) { Toast.makeText(this, error, Toast.LENGTH_LONG).show(); if (!p.sources.contains(old.providers().get(0).source.id)) { loading = false; note.setText(error + "\nChoose another source at the top."); return; } }
            else App.library = lib;
            show(tab);
        });
    }

    private void sources() {
        Profile p = App.who;
        List<String> names = new ArrayList<>();
        List<Runnable> acts = new ArrayList<>();
        boolean several = p.sources.size() > 1;
        if (several) for (Source s : App.sources(this)) if (p.sources.contains(s.id)) {
            names.add((!p.merge && App.library.providers().get(0).source.id.equals(s.id) ? "✓  " : "") + s.name);
            acts.add(() -> { p.merge = false; p.current = s.id; App.save(this, p); reload(); });
        }
        if (several) { names.add((p.merge ? "✓  " : "") + "All sources, merged"); acts.add(() -> { p.merge = true; App.save(this, p); reload(); }); }
        names.add("Refresh lists now"); acts.add(() -> refresh(true));
        names.add("Add a source"); acts.add(() -> SettingsActivity.guard(this, () -> startActivity(new Intent(this, SourceActivity.class))));
        new AlertDialog.Builder(this).setTitle("Sources").setItems(names.toArray(new String[0]), (d, n) -> acts.get(n).run()).show();
    }

    /** Hiding from the list itself: quicker than finding the category in settings. */
    private void hideGroup(String g) {
        if (g.isEmpty() || !(tab.equals(Item.LIVE) || tab.equals(Item.MOVIES) || tab.equals(Item.SERIES))) return;
        String kind = tab;
        SettingsActivity.guard(this, () -> new AlertDialog.Builder(this).setMessage("Hide \"" + g + "\" for " + App.who.name + "? You can show it again in Settings, under the source's name.")
                .setPositiveButton("Hide", (d, w) -> {
                    Set<String> all = App.hidden(this, App.who);
                    for (Provider p : App.library.providers()) all.add(p.source.id + "|" + kind + "|" + g);
                    App.hide(this, App.who, all);
                    reload();
                }).setNegativeButton("Keep", null).show());
    }

    private void tab(LinearLayout top, String key, String label) {
        TextView t = Ui.button(this, label, v -> open(key));
        tabs.put(key, t);
        top.addView(t);
    }

    private void open(String name) {
        tab = name; group = "";
        for (Map.Entry<String, TextView> e : tabs.entrySet()) e.getValue().setSelected(e.getKey().equals(name));
        favs = App.favourites(this);
        search.setText("");
        int id = ++loadId;
        Library p = App.library;
        boolean saved = name.equals(FAVS) || name.equals(RECENT);
        List<Item> ready = saved ? null : p.peek(name);
        loading = ready == null;
        items = loading ? new ArrayList<>() : ready;
        rebuild();
        if (!loading) return;
        note.setText(name.equals(Item.MOVIES) ? "Loading movies…" : name.equals(Item.SERIES) ? "Loading series…" : "Loading…");
        Collection<String> wanted = name.equals(RECENT) ? App.recent(this, App.who) : favs;
        App.run(() -> saved ? p.find(wanted, name.equals(RECENT)) : p.load(name), (list, error) -> {
            if (id != loadId || isDestroyed()) return;
            loading = false;
            if (error != null) { note.setText(error + "\nPress the tab again to retry."); return; }
            items = list;
            rebuild();
            preload(p);
        });
    }

    /** Fetches movies and series before they are asked for. */
    private void preload(Library p) {
        if (preloaded == p) return;
        preloaded = p;
        Profile who = p.who;
        App.run(() -> {
            for (String k : new String[]{Item.LIVE, Item.MOVIES, Item.SERIES}) if (!(k.equals(Item.MOVIES) && !who.movies) && !(k.equals(Item.SERIES) && !who.series)) try { p.load(k); } catch (Provider.Problem ignored) { } // its tab will retry
            return true;
        }, (ok, error) -> { if (!isDestroyed() && p == App.library && p.freshAt() == 0) refresh(false); });
    }

    // ---- refreshing ----
    private void clock() {
        App.ui.postDelayed(clock, 60_000);
        long now = System.currentTimeMillis();
        long every = App.prefs(this).getInt("refreshHours", 6) * 3600_000L;
        if (every > 0 && now - App.library.freshAt() > every && now > notBefore) refresh(false);
    }
    private void refresh(boolean manual) {
        if (refreshing) return;
        refreshing = true;
        from.setText("Refreshing…");
        Library p = App.library;
        String at = tab;
        boolean saved = at.equals(FAVS) || at.equals(RECENT);
        App.run(() -> { p.refresh(); return saved ? null : p.load(at); }, (list, error) -> {
            refreshing = false;
            if (isDestroyed() || App.library == null) return;
            from.setText(App.library.title());
            if (p != App.library) return;
            if (error != null) {
                notBefore = System.currentTimeMillis() + 15 * 60_000; // keep the old lists, try again later
                if (manual) Toast.makeText(this, "Could not refresh. " + error, Toast.LENGTH_LONG).show();
                return;
            }
            if (manual) Toast.makeText(this, "Lists are up to date.", Toast.LENGTH_SHORT).show();
            if (!at.equals(tab)) return;
            if (saved) { if (manual) open(at); } else swap(list);
        });
    }
    /** Shows the new list while keeping the category, the search and the highlighted item. */
    private void swap(List<Item> list) {
        View on = itemList.getFocusedChild();
        int was = on == null ? -1 : itemList.getChildAdapterPosition(on);
        String key = was >= 0 && was < shown.size() ? shown.get(was).full() : null;
        boolean inGroups = groupList.hasFocus();
        String keep = group;
        items = list;
        rebuild();
        if (groups.contains(keep)) { group = keep; groupList.getAdapter().notifyDataSetChanged(); filter(); } else { group = ""; filter(); }
        if (inGroups) focusGroups();
        if (key == null) return;
        int now = Math.min(was, shown.size() - 1);
        for (int i = 0; i < shown.size(); i++) if (shown.get(i).full().equals(key)) { now = i; break; }
        if (now < 0) { focusGroups(); return; }
        int to = now;
        grid.scrollToPositionWithOffset(to, itemList.getHeight() / 3);
        itemList.post(() -> { RecyclerView.ViewHolder h = itemList.findViewHolderForAdapterPosition(to); if (h != null) h.itemView.requestFocus(); });
    }
    @Override protected void onPause() { super.onPause(); App.ui.removeCallbacks(clock); Updater.paused(this); }

    private void rebuild() {
        groups.clear(); counts.clear();
        groups.add("");
        for (Item i : items) {
            Integer n = counts.get(i.group);
            if (n == null) groups.add(i.group);
            counts.put(i.group, n == null ? 1 : n + 1);
        }
        counts.put("", items.size());
        groupList.getAdapter().notifyDataSetChanged();
        groupList.scrollToPosition(0);
        filter();
    }

    private static String plain(String s) { return Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT); }

    private void filter() {
        String[] words = plain(search.getText().toString()).trim().split("\\s+");
        boolean all = words.length == 1 && words[0].isEmpty();
        List<Item> out = new ArrayList<>();
        for (Item i : items) {
            if (!group.isEmpty() && !group.equals(i.group)) continue;
            boolean ok = true;
            if (!all) { String n = plain(i.name); for (String w : words) ok &= n.contains(w); }
            if (ok) out.add(i);
        }
        shown = out;
        grid.setSpanCount(tab.equals(Item.LIVE) ? 1 : 5);
        itemList.getAdapter().notifyDataSetChanged();
        itemList.scrollToPosition(0);
        if (loading) return; // keep saying so, rather than claiming there is nothing
        note.setText(!out.isEmpty() ? "" : !all ? "Nothing matches." : tab.equals(FAVS) ? "Nothing here yet.\nHold OK or press Menu on something to keep it here."
                : tab.equals(RECENT) ? "Nothing here yet.\nWhat you watch shows up here." : "There is nothing in this section.");
    }

    private void choose(int position) {
        Item i = shown.get(position);
        if (i.kind.equals(Item.SERIES)) { App.series = i; startActivity(new Intent(this, SeriesActivity.class)); return; }
        if (i.live()) {
            App.queue = new ArrayList<>();
            for (Item x : shown) { if (x == i) App.index = App.queue.size(); if (x.live()) App.queue.add(x); }
        } else { App.queue = Collections.singletonList(i); App.index = 0; }
        PlayerActivity.start(this, i);
    }

    private void star(int position) {
        Item i = shown.get(position);
        boolean on = App.toggleFavourite(this, i);
        favs = App.favourites(this);
        itemList.getAdapter().notifyItemChanged(position, "star");
        Toast.makeText(this, on ? "Added to Favourites" : "Removed from Favourites", Toast.LENGTH_SHORT).show();
    }

    /** After zapping in the player, come back to the channel that was on. */
    @Override protected void onResume() {
        super.onResume();
        if (App.library == null || App.who == null) { finish(); return; }
        App.ui.removeCallbacks(clock);
        clock();
        Updater.resumed(this);
        if (App.changed) { reload(); return; }
        if (tab.equals(RECENT) && !loading) { open(RECENT); return; }
        if (!tab.equals(Item.LIVE) || App.queue.isEmpty() || App.index >= App.queue.size() || !itemList.hasFocus()) return;
        int at = -1;
        String key = App.queue.get(App.index).full();
        for (int i = 0; i < shown.size() && at < 0; i++) if (shown.get(i).full().equals(key)) at = i;
        if (at < 0) return;
        int to = at;
        grid.scrollToPositionWithOffset(at, itemList.getHeight() / 3);
        itemList.post(() -> { RecyclerView.ViewHolder h = itemList.findViewHolderForAdapterPosition(to); if (h != null) h.itemView.requestFocus(); });
    }

    @Override public boolean onKeyDown(int code, KeyEvent e) {
        if (code == KeyEvent.KEYCODE_MENU && itemList.getFocusedChild() != null) {
            int p = itemList.getChildAdapterPosition(itemList.getFocusedChild());
            if (p >= 0) { star(p); return true; }
        }
        return super.onKeyDown(code, e);
    }
    private void focusGroups() {
        int at = Math.max(0, groups.indexOf(group));
        groupList.scrollToPosition(at);
        groupList.post(() -> { RecyclerView.ViewHolder h = groupList.findViewHolderForAdapterPosition(at); if (h != null) h.itemView.requestFocus(); });
    }

    /** Android moves focus to whatever is nearest, which can jump between areas. Keep it predictable. */
    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        View at = getCurrentFocus();
        if (e.getAction() == KeyEvent.ACTION_DOWN && at != null && itemList != null) {
            boolean inItems = itemList.hasFocus(), inGroups = groupList.hasFocus();
            if (e.getKeyCode() == KeyEvent.KEYCODE_DPAD_RIGHT && inItems) {
                View next = at.focusSearch(View.FOCUS_RIGHT);
                if (next == null || itemList.findContainingItemView(next) == null) return true;
            } else if (e.getKeyCode() == KeyEvent.KEYCODE_DPAD_RIGHT && inGroups) {
                if (itemList.getChildCount() > 0) itemList.getChildAt(0).requestFocus();
                return true;
            } else if (e.getKeyCode() == KeyEvent.KEYCODE_DPAD_DOWN && !inItems && !inGroups) {
                focusGroups();
                return true;
            }
        }
        return super.dispatchKeyEvent(e);
    }
    @Override public void onBackPressed() {
        // Back walks outward: list, then categories, then tabs, then leave.
        if (itemList.hasFocus() && groupList.getChildCount() > 0) {
            focusGroups();
        } else if (groupList.hasFocus() || search.hasFocus()) tabs.get(tab).requestFocus();
        else moveTaskToBack(true);
    }

    static final class Holder extends RecyclerView.ViewHolder {
        TextView name, extra; ImageView logo;
        Holder(View v) { super(v); }
    }

    private final class Groups extends RecyclerView.Adapter<Holder> {
        @Override public int getItemCount() { return groups.size(); }
        @NonNull @Override public Holder onCreateViewHolder(@NonNull ViewGroup p, int t) {
            TextView v = Ui.button(BrowseActivity.this, "", null);
            v.setLayoutParams(new RecyclerView.LayoutParams(Ui.FILL, Ui.WRAP));
            v.setMaxLines(2); v.setEllipsize(TextUtils.TruncateAt.END);
            Holder h = new Holder(v);
            h.name = v;
            v.setOnLongClickListener(x -> { int at = h.getBindingAdapterPosition(); if (at >= 0) hideGroup(groups.get(at)); return true; });
            v.setOnClickListener(x -> {
                int at = h.getBindingAdapterPosition();
                if (at < 0) return;
                group = groups.get(at);
                for (int i = 0; i < groupList.getChildCount(); i++) groupList.getChildAt(i).setSelected(groupList.getChildAt(i) == v);
                filter();
            });
            return h;
        }
        @Override public void onBindViewHolder(@NonNull Holder h, int i) {
            String g = groups.get(i);
            h.name.setText((g.isEmpty() ? "Everything" : g) + (loading ? "" : "  " + counts.get(g)));
            h.itemView.setSelected(g.equals(group));
        }
    }

    private final class Items extends RecyclerView.Adapter<Holder> {
        @Override public int getItemCount() { return shown.size(); }
        @Override public int getItemViewType(int i) { return tab.equals(Item.LIVE) ? 0 : 1; }
        @NonNull @Override public Holder onCreateViewHolder(@NonNull ViewGroup p, int type) {
            BrowseActivity c = BrowseActivity.this;
            boolean row = type == 0;
            LinearLayout v = Ui.box(c, row ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
            v.setFocusable(true); v.setClickable(true);
            v.setBackground(Ui.focusable(c, row ? Ui.PANEL : android.graphics.Color.TRANSPARENT));
            int s = Ui.dp(c, 6);
            v.setPadding(s, s, s, s);
            RecyclerView.LayoutParams lp = new GridLayoutManager.LayoutParams(Ui.FILL, Ui.dp(c, row ? 52 : 214));
            lp.setMargins(s / 2, s / 2, s / 2, s / 2);
            v.setLayoutParams(lp);
            Holder h = new Holder(v);
            h.logo = new ImageView(c);
            h.logo.setBackground(Ui.round(row ? Ui.BG : Ui.RAISE, Ui.dp(c, 4)));
            h.name = Ui.text(c, "", row ? 17 : 14, Ui.TEXT);
            h.name.setTextColor(Ui.textColors(Ui.TEXT));
            h.name.setDuplicateParentStateEnabled(true);
            h.extra = Ui.text(c, "★", 17, 0xFFFFD166);
            if (row) {
                v.setGravity(Gravity.CENTER_VERTICAL);
                v.addView(h.logo, Ui.lp(Ui.dp(c, 58), Ui.FILL, 0));
                Ui.oneLine(h.name);
                h.name.setPadding(Ui.dp(c, 12), 0, 0, 0);
                v.addView(h.name, Ui.lp(0, Ui.WRAP, 1));
                h.extra.setTextColor(Ui.textColors(0xFFFFD166)); h.extra.setDuplicateParentStateEnabled(true);
                v.addView(h.extra);
            } else {
                v.addView(h.logo, Ui.lp(Ui.FILL, 0, 1));
                h.name.setMaxLines(2); h.name.setMinLines(2); h.name.setEllipsize(TextUtils.TruncateAt.END);
                h.name.setPadding(0, Ui.dp(c, 4), 0, 0);
                v.addView(h.name);
            }
            v.setOnClickListener(x -> { int at = h.getBindingAdapterPosition(); if (at >= 0) choose(at); });
            v.setOnLongClickListener(x -> { int at = h.getBindingAdapterPosition(); if (at >= 0) star(at); return true; });
            return h;
        }
        @Override public void onBindViewHolder(@NonNull Holder h, int i, @NonNull List<Object> why) {
            Item it = shown.get(i);
            boolean fav = favs.contains(it.full()), row = getItemViewType(i) == 0;
            h.extra.setVisibility(fav ? View.VISIBLE : View.INVISIBLE);
            h.name.setText(!row && fav ? "★ " + it.name : row && App.library != null && App.library.merged() ? it.name + "   ·  " + App.library.sourceName(it) : it.name);
            if (why.isEmpty()) onBindViewHolder(h, i);
        }
        @Override public void onBindViewHolder(@NonNull Holder h, int i) {
            Item it = shown.get(i);
            h.logo.setScaleType(it.live() ? ImageView.ScaleType.FIT_CENTER : ImageView.ScaleType.CENTER_CROP);
            if (it.logo.startsWith("http")) Glide.with(BrowseActivity.this).load(it.logo).into(h.logo);
            else { Glide.with(BrowseActivity.this).clear(h.logo); h.logo.setImageDrawable(null); }
        }
    }
}
