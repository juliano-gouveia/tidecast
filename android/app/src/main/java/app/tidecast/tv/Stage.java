package app.tidecast.tv;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.util.*;

/** What lies behind everything: a glow in the colours of the highlighted artwork, tiny and stretched, which costs almost nothing. */
@SuppressLint("ViewConstructor")
final class Stage extends FrameLayout {
    private final ImageView[] glow = new ImageView[2];
    private int front;
    private final LinearLayout words; // over a grid: the highlighted title
    private final TextView name, facts;
    private Item item;
    private int turn;
    private boolean grid;
    private final Runnable soon = this::more;

    Stage(Context c) {
        super(c);
        setBackgroundColor(Ui.BG);
        for (int i = 0; i < 2; i++) {
            glow[i] = new ImageView(c);
            glow[i].setScaleType(ImageView.ScaleType.FIT_XY);
            glow[i].setAlpha(0f);
            addView(glow[i], new LayoutParams(Ui.FILL, Ui.FILL));
        }
        words = Ui.box(c, LinearLayout.VERTICAL);
        words.addView(name = Ui.display(c, "", 26));
        Ui.oneLine(name);
        words.addView(facts = Ui.strong(c, "", 14));
        facts.setTextColor(Ui.DIM);
        facts.setPadding(0, Ui.dp(c, 3), 0, 0);
        Ui.oneLine(facts);
        LayoutParams p = new LayoutParams(Ui.dp(c, 860), Ui.WRAP);
        p.leftMargin = Ui.dp(c, Rows.SIDE); p.topMargin = Ui.dp(c, 92);
        addView(words, p);
        words.setVisibility(GONE);
        if (Ui.glass()) show(wash(Ui.dusk()));
    }

    void grid(boolean on) { grid = on; words.setVisibility(on ? VISIBLE : GONE); if (!on) show((Item) null); }
    /** The title over the grid. Null clears it. */
    void show(Item i) {
        if (i != null && item != null && i.full().equals(item.full())) { item = i; return; }
        item = i;
        turn++;
        App.ui.removeCallbacks(soon);
        name.setText(i == null || !grid ? "" : Names.title(i));
        facts.setText("");
        if (i != null && grid) App.ui.postDelayed(soon, 320);
    }
    private void more() {
        Item i = item;
        Library p = App.library;
        if (i == null || p == null || !isAttachedToWindow()) return;
        int id = turn;
        if (i.live()) App.run(() -> p.guide(i), (shows, error) -> { if (id == turn) facts.setText(error != null || shows.isEmpty() ? "Live" : shows.get(0).title); });
        else App.run(() -> p.details(i), (d, error) -> { if (id == turn && d != null) facts.setText(line(i, d)); });
    }
    /** The facts in one line, with the year if only the name has it. */
    static String line(Item i, Provider.Details d) {
        List<String> all = new ArrayList<>(d.facts);
        String year = Names.year(i.name);
        if (!year.isEmpty() && !all.contains(year)) all.add(Math.min(1, all.size()), year);
        return TextUtils.join("   ·   ", all);
    }

    /** Takes on the colours of a picture. */
    void glow(Drawable d) {
        if (d == null || !isAttachedToWindow()) return;
        Bitmap b = Bitmap.createBitmap(96, 54, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.drawColor(Ui.BG);
        Rect r = new Rect(d.getBounds());
        d.setBounds(0, 0, 96, 54); d.draw(c); d.setBounds(r);
        Bitmap soft = Art.Shade.soften(b, 96, 54);
        b.recycle();
        if (Ui.glass()) Ui.light = soft;
        show(wash(soft));
    }
    private void show(Bitmap b) {
        ImageView was = glow[front], next = glow[1 - front];
        front = 1 - front;
        was.animate().cancel(); next.animate().cancel();
        was.setAlpha(1f); next.setAlpha(0f);
        next.setImageBitmap(b);
        next.bringToFront(); words.bringToFront();
        next.animate().alpha(1).setDuration(420).withEndAction(() -> was.setAlpha(0f)).start(); // only one is drawn at rest
    }
    /** Quiet enough for the words on it, plainest at the foot. */
    private static Bitmap wash(Bitmap in) {
        int w = 96, h = 54;
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        c.drawColor(Ui.BG);
        Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);
        p.setColorFilter(Ui.filter());
        p.setAlpha(Ui.glass() ? 0xA0 : Ui.day() ? 0xB0 : 0x5C);
        c.drawBitmap(in, null, new Rect(0, 0, w, h), p);
        p = new Paint();
        p.setShader(new LinearGradient(0, 0, 0, h, Ui.alpha(Ui.BG, 0x18), Ui.alpha(Ui.BG, Ui.glass() ? 0x90 : 0xD8), Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        return out;
    }
}
