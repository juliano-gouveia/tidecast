package app.tidecast.tv;

import android.app.*;
import android.content.DialogInterface;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.*;
import android.widget.*;
import java.util.*;

/** Questions and choices, on a sheet that comes in from the right edge. */
final class Sheet extends Dialog {
    private final Activity a;
    private final LinearLayout body, buttons;
    private final Map<Integer, TextView> made = new HashMap<>();
    private ListView list;
    private View first;

    Sheet(Activity a) {
        super(a, Ui.theme.style);
        this.a = a;
        LinearLayout all = Ui.box(a, LinearLayout.VERTICAL);
        int side = Ui.dp(a, 36);
        all.setPadding(side, Ui.dp(a, 48), Ui.dp(a, 48), Ui.dp(a, 32));
        all.addView(body = Ui.box(a, LinearLayout.VERTICAL), Ui.lp(Ui.FILL, Ui.WRAP, 0));
        all.addView(buttons = Ui.box(a, LinearLayout.VERTICAL), Ui.lp(Ui.FILL, Ui.WRAP, 0));
        setContentView(all);
        Window w = getWindow();
        if (w == null) return;
        w.setBackgroundDrawable(Ui.glass() ? new Ui.Pane(a, 0x6E, true) : new ColorDrawable(Ui.PANEL));
        w.setGravity(Gravity.RIGHT);
        w.setLayout(Ui.dp(a, 400), Ui.FILL);
        w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        w.setDimAmount(0.55f);
        w.setWindowAnimations(R.style.Sheet);
    }
    Sheet setTitle(String s) {
        TextView t = Ui.display(a, s, 28);
        t.setPadding(0, 0, 0, Ui.dp(a, 18));
        body.addView(t);
        return this;
    }
    Sheet setMessage(String s) {
        TextView t = Ui.text(a, s, 17, Ui.DIM);
        t.setLineSpacing(0, 1.2f);
        t.setPadding(0, 0, 0, Ui.dp(a, 24));
        body.addView(t);
        return this;
    }
    Sheet setView(View v) {
        LinearLayout.LayoutParams p = Ui.lp(Ui.FILL, Ui.WRAP, 0);
        p.bottomMargin = Ui.dp(a, 24);
        body.addView(v, p);
        first = v;
        return this;
    }
    Sheet cancelable(boolean on) { setCancelable(on); return this; }

    /** Does not close the sheet by itself. */
    TextView button(String s, Runnable click) {
        TextView t = Ui.button(a, s, v -> click.run());
        t.setTextSize(18);
        buttons.addView(t, Ui.lp(Ui.FILL, Ui.WRAP, 0));
        return t;
    }
    private Sheet button(int which, String s, DialogInterface.OnClickListener l) {
        made.put(which, button(s, () -> { if (l != null) l.onClick(this, which); dismiss(); }));
        return this;
    }
    Sheet setPositiveButton(String s, DialogInterface.OnClickListener l) { return button(BUTTON_POSITIVE, s, l); }
    Sheet setNeutralButton(String s, DialogInterface.OnClickListener l) { return button(BUTTON_NEUTRAL, s, l); }
    Sheet setNegativeButton(String s, DialogInterface.OnClickListener l) { return button(BUTTON_NEGATIVE, s, l); }
    TextView getButton(int which) { return made.get(which); }

    private void list(String[] names, boolean[] on, AdapterView.OnItemClickListener click) {
        list = new ListView(a);
        list.setDivider(null);
        list.setVerticalScrollBarEnabled(false);
        list.setSelector(Ui.band(a));
        list.setAdapter(new ArrayAdapter<String>(a, 0, names) {
            @Override public View getView(int i, View old, ViewGroup p) {
                TextView t = (TextView) old;
                if (t == null) {
                    t = Ui.text(a, "", 18, 0);
                    t.setTextColor(Ui.textColors(Ui.DIM));
                    t.setPadding(Ui.dp(a, 14), Ui.dp(a, 10), Ui.dp(a, 14), Ui.dp(a, 10));
                    Ui.oneLine(t);
                }
                t.setText(names[i]);
                if (on != null) {
                    Ui.icon(t, R.drawable.check);
                    t.getCompoundDrawablesRelative()[0].setAlpha(on[i] ? 255 : 0);
                }
                return t;
            }
        });
        list.setOnItemClickListener(click);
        ((ViewGroup) buttons.getParent()).addView(list, Ui.lp(Ui.FILL, 0, 1));
        first = list;
    }
    Sheet setItems(String[] names, DialogInterface.OnClickListener l) { list(names, null, (p, v, i, id) -> { dismiss(); l.onClick(this, i); }); return this; }
    Sheet setSingleChoiceItems(String[] names, int now, DialogInterface.OnClickListener l) {
        boolean[] on = new boolean[names.length];
        on[now] = true;
        list(names, on, (p, v, i, id) -> l.onClick(this, i));
        list.setSelection(now);
        return this;
    }
    Sheet setMultiChoiceItems(String[] names, boolean[] on, DialogInterface.OnMultiChoiceClickListener l) {
        list(names, on, (p, v, i, id) -> { on[i] = !on[i]; ((TextView) v).getCompoundDrawablesRelative()[0].setAlpha(on[i] ? 255 : 0); l.onClick(this, i, on[i]); });
        return this;
    }
    Sheet open() {
        if (list != null && buttons.getChildCount() > 0) buttons.setPadding(0, 0, 0, Ui.dp(a, 14));
        show();
        if (first != null) first.requestFocus(); else if (buttons.getChildCount() > 0) buttons.getChildAt(0).requestFocus();
        return this;
    }
}
