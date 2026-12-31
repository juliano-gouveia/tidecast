package app.tidecast.tv;

import android.app.Activity;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import java.util.*;

public final class SeriesActivity extends Activity {
    private LinearLayout seasons, episodes;
    private List<Item> all;
    private int season = -1;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Item s = App.series;
        if (s == null || App.provider == null) { finish(); return; }
        LinearLayout page = Ui.box(this, LinearLayout.VERTICAL);
        int pad = Ui.dp(this, 40);
        page.setPadding(pad, Ui.dp(this, 26), pad, 0);
        page.addView(Ui.title(this, s.name, 26));
        TextView note = Ui.text(this, "Loading…", 16, Ui.DIM);
        page.addView(note);
        LinearLayout body = Ui.box(this, LinearLayout.HORIZONTAL);
        ScrollView left = new ScrollView(this), right = new ScrollView(this);
        left.addView(seasons = Ui.box(this, LinearLayout.VERTICAL));
        right.addView(episodes = Ui.box(this, LinearLayout.VERTICAL));
        body.addView(left, Ui.lp(Ui.dp(this, 180), Ui.FILL, 0));
        body.addView(right, Ui.lp(0, Ui.FILL, 1));
        page.addView(body, Ui.lp(Ui.FILL, 0, 1));
        setContentView(page);
        Provider p = App.provider;
        App.run(() -> p.episodes(s), (list, error) -> {
            if (isDestroyed()) return;
            if (error != null || list.isEmpty()) { note.setText(error != null ? error : "No episodes listed."); return; }
            note.setText("");
            all = list;
            for (int n : new TreeSet<>(numbers(list))) {
                TextView t = Ui.button(this, "Season " + n, v -> show(n));
                t.setTag(n);
                seasons.addView(t, Ui.lp(Ui.FILL, Ui.WRAP, 0));
            }
            show((Integer) seasons.getChildAt(0).getTag());
            if (episodes.getChildCount() > 0) episodes.getChildAt(0).requestFocus();
        });
    }
    private static List<Integer> numbers(List<Item> l) { List<Integer> n = new ArrayList<>(); for (Item i : l) n.add(i.season); return n; }

    private void show(int n) {
        season = n;
        for (int i = 0; i < seasons.getChildCount(); i++) seasons.getChildAt(i).setSelected(seasons.getChildAt(i).getTag().equals(n));
        episodes.removeAllViews();
        for (Item e : all) {
            if (e.season != n) continue;
            TextView t = Ui.button(this, label(e), v -> { App.queue = all; App.index = all.indexOf(e); PlayerActivity.start(this, e); });
            t.setTag(e);
            t.setTextColor(Ui.textColors(Ui.TEXT)); t.setTextSize(17);
            episodes.addView(t, Ui.lp(Ui.FILL, Ui.WRAP, 0));
        }
    }
    private String label(Item e) {
        long at = App.position(this, e);
        return e.number + "   " + e.name + (at > 0 ? "   (watched to " + App.clock(at) + ")" : "");
    }
    @Override protected void onResume() {
        super.onResume();
        if (all != null) for (int i = 0; i < episodes.getChildCount(); i++) ((TextView) episodes.getChildAt(i)).setText(label((Item) episodes.getChildAt(i).getTag()));
    }
}
