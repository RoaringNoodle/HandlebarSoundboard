package com.handlebar.soundboard;

import android.app.Activity;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Small helpers for building the screens in code. */
final class Ui {
    static final int BG = 0xFF111316, PANEL = 0xFF1A1D22, LINE = 0xFF2A2F37, INK = 0xFFF1EEE8, MUTE = 0xFF9AA0AA,
            ACCENT = 0xFFFFB347, STOP = 0xFFFF6B5E;
    static final Typeface HEAD = Typeface.create("sans-serif-condensed", Typeface.BOLD);

    private Ui() { }

    static int dp(Activity a, float v) { return Math.round(v * a.getResources().getDisplayMetrics().density); }

    static GradientDrawable box(Activity a, int fill, int stroke, float radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(a, radius));
        if (stroke != 0) g.setStroke(dp(a, 1.5f), stroke);
        return g;
    }

    static TextView text(Activity a, String s, float sp, int color) {
        TextView t = new TextView(a);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setLineSpacing(0, 1.2f);
        return t;
    }

    static TextView title(Activity a, String s, float sp) {
        TextView t = text(a, s, sp, INK);
        t.setTypeface(HEAD);
        return t;
    }

    static Button button(Activity a, String s, int fill, int textColor, int stroke) {
        Button b = new Button(a);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(16);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTextColor(textColor);
        b.setStateListAnimator(null);
        b.setMinHeight(dp(a, 52));
        b.setBackground(box(a, fill, stroke, 14));
        return b;
    }

    /** Small rounded toggle used for style and colour choices. */
    static Button chip(Activity a, String s) {
        Button b = button(a, s, PANEL, MUTE, LINE);
        b.setTextSize(14);
        b.setMinHeight(dp(a, 44));
        b.setMinimumHeight(dp(a, 44));
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setPadding(dp(a, 14), 0, dp(a, 14), 0);
        return b;
    }

    static void chipOn(Activity a, Button b, boolean on) {
        b.setBackground(box(a, on ? INK : PANEL, on ? 0 : LINE, 22));
        b.setTextColor(on ? 0xFF111111 : MUTE);
    }

    static LinearLayout col(Activity a) {
        LinearLayout l = new LinearLayout(a);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    static LinearLayout row(Activity a) {
        LinearLayout l = new LinearLayout(a);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    static LinearLayout.LayoutParams lp(int top) {
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        l.topMargin = top;
        return l;
    }

    static LinearLayout.LayoutParams weight(int left) {
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        l.leftMargin = left;
        return l;
    }

    /** An image that is always 4 wide by 5 tall, the shape of the paintings. */
    static final class Portrait extends ImageView {
        Portrait(Activity a) {
            super(a);
            setScaleType(ScaleType.CENTER_CROP);
        }

        @Override protected void onMeasure(int w, int h) {
            int width = MeasureSpec.getSize(w);
            setMeasuredDimension(width, Math.round(width * 1.25f));
        }
    }
}
