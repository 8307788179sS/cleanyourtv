package com.gathin.tvhome;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.time.LocalDate;
import java.util.List;

/**
 * my-tv fork: the small glass "Subscriptions" window in For You - each installed streaming app with when it
 * expires. Display only (never focused); dates come from the laptop through RenewalsProvider.
 */
final class RenewalsPanel {

    private final Activity a;
    private final float dp;
    final LinearLayout view;
    private final LinearLayout list;

    RenewalsPanel(Activity a) {
        this.a = a;
        dp = a.getResources().getDisplayMetrics().density;
        view = new LinearLayout(a);
        view.setOrientation(LinearLayout.VERTICAL);
        view.setBackgroundResource(R.drawable.liquid_glass_card);
        view.setPadding(px(18), px(12), px(18), px(12));
        // Display only: the remote never stops on it.
        view.setFocusable(false);
        view.setClickable(false);
        TextView head = text("SUBSCRIPTIONS", 11, 0xA6FFFFFF, true);
        head.setLetterSpacing(0.25f);
        view.addView(head);
        list = new LinearLayout(a);
        list.setOrientation(LinearLayout.VERTICAL);
        view.addView(list);
        refresh();
    }

    /** Hidden when no streaming app is installed. */
    void refresh() {
        list.removeAllViews();
        LocalDate today = LocalDate.now();
        List<Renewals.Row> rows = Renewals.rows(a);
        view.setVisibility(rows.isEmpty() ? View.GONE : View.VISIBLE);
        for (Renewals.Row r : rows) {
            // One line per app: dot, name, and on the right the countdown (or "Not set").
            LinearLayout row = new LinearLayout(a);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, px(6), 0, 0);
            View dot = new View(a);
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.OVAL);
            g.setColor(r.colour);
            dot.setBackground(g);
            row.addView(dot, new LinearLayout.LayoutParams(px(8), px(8)));
            TextView name = text(r.name, 13, Color.WHITE, true);
            LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            nl.leftMargin = px(9);
            row.addView(name, nl);
            long d = r.daysLeft(today);
            String right = r.expires == null ? "Not set" : d < 0 ? "Expired" : r.countdown(today);
            int colour = r.expires == null ? 0xFFF5B041 : d < 0 ? 0xFFFF6B6B : d <= 3 ? 0xFFF5B041 : 0xCCFFFFFF;
            row.addView(text(right, 13, colour, r.expires != null));
            list.addView(row);
        }
    }

    private TextView text(String s, int sp, int colour, boolean bold) {
        TextView t = new TextView(a);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(colour);
        t.setSingleLine(true);
        t.setTypeface(UiFont.get(a, bold ? R.string.font_medium : R.string.font_regular), bold ? Typeface.BOLD : Typeface.NORMAL);
        return t;
    }

    private int px(float v) {
        return Math.round(v * dp);
    }
}
