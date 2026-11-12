package com.gathin.tvhome;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.TextStyle;
import java.util.List;
import java.util.Locale;

/**
 * my-tv fork: the small glass "Subscriptions" window in For You - each installed streaming app with when it
 * expires - and the remote-friendly editor behind OK: pick an app, set day, month, year and cycle with Left/Right.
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
        view.setFocusable(true);
        view.setClickable(true);
        TextView head = text("SUBSCRIPTIONS", 11, 0xA6FFFFFF, true);
        head.setLetterSpacing(0.25f);
        view.addView(head);
        list = new LinearLayout(a);
        list.setOrientation(LinearLayout.VERTICAL);
        view.addView(list);
        view.setOnClickListener(v -> pickService());
        view.setOnFocusChangeListener((v, f) -> v.animate().scaleX(f ? 1.03f : 1f).scaleY(f ? 1.03f : 1f).setDuration(150).start());
        refresh();
    }

    /** Hidden when no streaming app is installed. */
    void refresh() {
        list.removeAllViews();
        LocalDate today = LocalDate.now();
        List<Renewals.Row> rows = Renewals.rows(a);
        view.setVisibility(rows.isEmpty() ? View.GONE : View.VISIBLE);
        for (Renewals.Row r : rows) {
            // One line per app: dot, name, and on the right the countdown (or "Set karo" until a date is set).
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
            String right = r.expires == null ? "Set karo" : d < 0 ? "Expired" : r.countdown(today);
            int colour = r.expires == null ? 0xFFF5B041 : d < 0 ? 0xFFFF6B6B : d <= 3 ? 0xFFF5B041 : 0xCCFFFFFF;
            row.addView(text(right, 13, colour, r.expires != null));
            list.addView(row);
        }
        if (!rows.isEmpty()) {
            TextView hint = text("OK = expiry date set karo", 10, 0x66FFFFFF, false);
            hint.setPadding(0, px(8), 0, 0);
            list.addView(hint);
        }
    }

    // ---- editor ----

    private void pickService() {
        List<Renewals.Row> rows = Renewals.rows(a);
        if (rows.isEmpty()) return;
        Dialog d = dialog();
        LinearLayout box = box("Kis app ki date?");
        for (Renewals.Row r : rows) {
            TextView b = button(r.name + (r.expires == null ? "   ·   date nahi" : "   ·   " + r.line(LocalDate.now())));
            b.setOnClickListener(v -> {
                d.dismiss();
                edit(r);
            });
            box.addView(b, rowParams(8));
        }
        show(d, box);
    }

    private void edit(Renewals.Row r) {
        LocalDate start = r.expires != null ? r.expires : LocalDate.now().plusMonths(1);
        final int[] day = {start.getDayOfMonth()}, month = {start.getMonthValue()}, year = {start.getYear()};
        final int[] cycle = {0};
        for (int i = 0; i < Renewals.CYCLES.length; i++) if (Renewals.CYCLES[i].equals(r.cycle)) cycle[0] = i;
        Dialog d = dialog();
        LinearLayout box = box(r.name + " · kab expire / renew?");
        TextView[] dayV = new TextView[1];
        box.addView(stepper("Day", () -> String.valueOf(day[0]), dl -> {
            int max = YearMonth.of(year[0], month[0]).lengthOfMonth();
            day[0] = ((day[0] - 1 + dl) % max + max) % max + 1;
        }, dayV), rowParams(8));
        Runnable clampDay = () -> {
            day[0] = Math.min(day[0], YearMonth.of(year[0], month[0]).lengthOfMonth());
            dayV[0].setText("‹   " + day[0] + "   ›");
        };
        box.addView(stepper("Month", () -> java.time.Month.of(month[0]).getDisplayName(TextStyle.SHORT, Locale.ENGLISH), dl -> {
            month[0] = ((month[0] - 1 + dl) % 12 + 12) % 12 + 1;
            clampDay.run();
        }, null), rowParams(6));
        int thisYear = LocalDate.now().getYear();
        box.addView(stepper("Year", () -> String.valueOf(year[0]), dl -> {
            year[0] = Math.max(thisYear - 1, Math.min(thisYear + 3, year[0] + dl));
            clampDay.run();
        }, null), rowParams(6));
        String[] cycleNames = {"Monthly (auto-renew)", "Quarterly (auto-renew)", "Yearly (auto-renew)", "One time (expires)"};
        box.addView(stepper("Plan", () -> cycleNames[cycle[0]], dl -> cycle[0] = ((cycle[0] + dl) % 4 + 4) % 4, null),
                rowParams(6));
        LinearLayout buttons = new LinearLayout(a);
        TextView save = button("Save");
        TextView clear = button("Clear");
        TextView cancel = button("Cancel");
        buttons.addView(save);
        LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        gap.leftMargin = px(10);
        buttons.addView(clear, gap);
        LinearLayout.LayoutParams gap2 = new LinearLayout.LayoutParams(gap);
        buttons.addView(cancel, gap2);
        box.addView(buttons, rowParams(14));
        save.setOnClickListener(v -> {
            Renewals.set(a, r.name, LocalDate.of(year[0], month[0], day[0]), Renewals.CYCLES[cycle[0]]);
            d.dismiss();
            refresh();
        });
        clear.setOnClickListener(v -> {
            Renewals.set(a, r.name, null, null);
            d.dismiss();
            refresh();
        });
        cancel.setOnClickListener(v -> d.dismiss());
        show(d, box);
        save.requestFocus();
    }

    private interface Getter { String get(); }
    private interface Stepper { void step(int delta); }

    private LinearLayout stepper(String label, Getter value, Stepper step, TextView[] out) {
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setFocusable(true);
        row.setBackgroundResource(R.drawable.liquid_glass_card);
        row.setPadding(px(16), px(8), px(16), px(8));
        row.addView(text(label, 15, 0xB3FFFFFF, false), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView v = text("‹   " + value.get() + "   ›", 16, Color.WHITE, true);
        row.addView(v);
        if (out != null) out[0] = v;
        row.setOnKeyListener((x, code, e) -> {
            if (code != KeyEvent.KEYCODE_DPAD_LEFT && code != KeyEvent.KEYCODE_DPAD_RIGHT) return false;
            if (e.getAction() == KeyEvent.ACTION_DOWN) {
                step.step(code == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : -1);
                v.setText("‹   " + value.get() + "   ›");
            }
            return true;
        });
        return row;
    }

    private Dialog dialog() {
        Dialog d = new Dialog(a);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        return d;
    }

    private LinearLayout box(String title) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xF5161820);
        bg.setCornerRadius(px(24));
        bg.setStroke(px(1), 0x40FFFFFF);
        box.setBackground(bg);
        box.setPadding(px(24), px(18), px(24), px(18));
        box.addView(text(title, 18, Color.WHITE, true));
        return box;
    }

    private void show(Dialog d, View content) {
        d.setContentView(content);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setLayout(px(480), ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setDimAmount(0.6f);
        }
        d.show();
    }

    private TextView button(String s) {
        TextView b = text(s, 15, Color.WHITE, true);
        b.setBackgroundResource(R.drawable.pill_bg);
        b.setTextColor(a.getResources().getColorStateList(R.drawable.pill_text, a.getTheme()));
        b.setPadding(px(18), px(9), px(18), px(9));
        b.setFocusable(true);
        b.setClickable(true);
        return b;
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

    private LinearLayout.LayoutParams rowParams(int topDp) {
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        l.topMargin = px(topDp);
        return l;
    }

    private int px(float v) {
        return Math.round(v * dp);
    }
}
