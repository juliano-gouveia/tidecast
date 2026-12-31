package app.tidecast.tv;

import android.app.*;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.*;
import android.text.*;
import android.util.TypedValue;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;

/** Colours and small view builders, sized for reading from a sofa. */
final class Ui {
    static final int BG = 0xFF10201F, PANEL = 0xFF172B29, RAISE = 0xFF213A37, TEXT = 0xFFF1ECE1, DIM = 0xFFA9BBB4, ACCENT = 0xFFFF8A5C, INK = 0xFF1B120D;

    static int dp(Context c, float v) { return Math.round(v * c.getResources().getDisplayMetrics().density); }

    static Drawable round(int color, float r) { GradientDrawable d = new GradientDrawable(); d.setColor(color); d.setCornerRadius(r); return d; }

    /** Focused is always the accent colour, so the remote's position is obvious. */
    static Drawable focusable(Context c, int normal) {
        float r = dp(c, 6);
        StateListDrawable d = new StateListDrawable();
        d.addState(new int[]{android.R.attr.state_focused}, round(ACCENT, r));
        d.addState(new int[]{android.R.attr.state_selected}, round(RAISE, r));
        d.addState(new int[]{}, round(normal, r));
        return d;
    }
    static ColorStateList textColors(int normal) {
        return new ColorStateList(new int[][]{{android.R.attr.state_focused}, {android.R.attr.state_selected}, {}}, new int[]{INK, TEXT, normal});
    }
    static TextView text(Context c, String s, int sp, int color) {
        TextView t = new TextView(c);
        t.setText(s); t.setTextColor(color); t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        return t;
    }
    static TextView title(Context c, String s, int sp) { TextView t = text(c, s, sp, TEXT); t.setTypeface(Typeface.DEFAULT_BOLD); return t; }

    static TextView button(Context c, String s, View.OnClickListener click) {
        TextView t = text(c, s, 16, DIM);
        t.setTextColor(textColors(DIM));
        t.setBackground(focusable(c, Color.TRANSPARENT));
        t.setPadding(dp(c, 14), dp(c, 8), dp(c, 14), dp(c, 8));
        t.setFocusable(true); t.setClickable(true);
        t.setOnClickListener(click);
        return t;
    }
    static void oneLine(TextView t) { t.setSingleLine(true); t.setEllipsize(TextUtils.TruncateAt.END); }

    static EditText input(Context c, String hint, int type) {
        EditText e = new EditText(c);
        e.setHint(hint);
        e.setSingleLine(true); // must come before the type, or passwords show as plain text
        e.setInputType(type);
        e.setTypeface(Typeface.DEFAULT);
        e.setTextColor(TEXT); e.setHintTextColor(0xFF8BA098); e.setTextSize(16);
        e.setPadding(dp(c, 14), dp(c, 10), dp(c, 14), dp(c, 10));
        StateListDrawable d = new StateListDrawable();
        GradientDrawable on = (GradientDrawable) round(RAISE, dp(c, 6)); on.setStroke(dp(c, 2), ACCENT);
        d.addState(new int[]{android.R.attr.state_focused}, on);
        d.addState(new int[]{}, round(PANEL, dp(c, 6)));
        e.setBackground(d);
        return e;
    }
    /** The TV keyboard covers what is below a field, so its Done key acts too. */
    static void onDone(EditText e, Runnable done) {
        e.setImeOptions(EditorInfo.IME_ACTION_DONE);
        e.setOnEditorActionListener((v, action, key) -> {
            if (action != EditorInfo.IME_ACTION_DONE && (key == null || key.getAction() != KeyEvent.ACTION_DOWN)) return false;
            ((InputMethodManager) v.getContext().getSystemService(Context.INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(v.getWindowToken(), 0);
            done.run();
            return true;
        });
    }
    /** A search field that can be passed over with the remote: the keyboard opens on OK, not on focus. */
    static EditText search(Context c, String hint, Runnable changed) {
        EditText e = input(c, hint, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        e.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        e.setShowSoftInputOnFocus(false);
        e.setOnClickListener(v -> ((InputMethodManager) c.getSystemService(Context.INPUT_METHOD_SERVICE)).showSoftInput(e, 0));
        e.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int x, int y, int z) { }
            public void onTextChanged(CharSequence s, int x, int y, int z) { }
            public void afterTextChanged(Editable s) { App.ui.removeCallbacks(changed); App.ui.postDelayed(changed, 250); }
        });
        return e;
    }
    interface Answer { void got(String text); }
    static void ask(Activity a, String title, String now, Answer got) {
        EditText e = input(a, title, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        e.setText(now); e.setSelection(now.length());
        AlertDialog d = new AlertDialog.Builder(a).setTitle(title).setView(e).setPositiveButton("Save", null).setNegativeButton("Cancel", null).create();
        Runnable save = () -> { String s = e.getText().toString().trim(); if (s.isEmpty()) return; d.dismiss(); got.got(s); };
        onDone(e, save);
        if (d.getWindow() != null) d.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        d.show();
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> save.run());
        e.requestFocus();
    }
    static LinearLayout box(Context c, int orientation) { LinearLayout l = new LinearLayout(c); l.setOrientation(orientation); return l; }
    static LinearLayout.LayoutParams lp(int w, int h, float weight) { return new LinearLayout.LayoutParams(w, h, weight); }
    static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT, FILL = ViewGroup.LayoutParams.MATCH_PARENT;
}
