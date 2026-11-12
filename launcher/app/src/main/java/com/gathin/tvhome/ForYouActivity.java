package com.gathin.tvhome;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * my-tv fork, For You full screen: a hero for the focused title over a soft backdrop (a tiny image stretched,
 * which blurs it for free), and rows below - top picks, then "Because you like <genre>". OK opens the title's
 * service app (TMDb gives no Netflix or Prime title ids, so it cannot open the title itself). Back returns Home.
 */
public class ForYouActivity extends Activity {

    private final Handler main = new Handler(Looper.getMainLooper());
    private ImageView backdrop;
    private TextView pill, title, meta, overview;
    private Taste.Title shown;
    private float dp;
    private final Runnable showPending = this::applyHero;
    private Taste.Title pending;
    private RenewalsPanel renewals;
    /** The rows, top to bottom, for deterministic Up/Down: same screen column, next row. */
    private final List<RecyclerView> rowViews = new ArrayList<>();

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        dp = getResources().getDisplayMetrics().density;
        List<Taste.Title> mine = ForYou.mine(this);
        Taste taste = ForYou.taste(this);
        List<Taste.Title> ranked = taste.rank(mine);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        backdrop = new ImageView(this);
        backdrop.setScaleType(ImageView.ScaleType.CENTER_CROP);
        backdrop.setAlpha(0.55f);
        root.addView(backdrop, match());
        View shade = new View(this);
        shade.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[] {0xF2000000, 0x99000000, 0x33000000}));
        root.addView(shade, match());
        View bottom = new View(this);
        bottom.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[] {0x00000000, 0xCC000000, 0xF2000000}));
        root.addView(bottom, match());

        // Hero.
        LinearLayout hero = new LinearLayout(this);
        hero.setOrientation(LinearLayout.VERTICAL);
        TextView kicker = text("FOR YOU", 13, 0xB3FFFFFF, R.string.font_medium);
        kicker.setLetterSpacing(0.3f);
        hero.addView(kicker);
        pill = text("", 13, Color.WHITE, R.string.font_medium);
        pill.setPadding(px(12), px(3), px(12), px(4));
        hero.addView(pill, wrap(10));
        title = text("", 40, Color.WHITE, R.string.font_medium);
        title.setTypeface(title.getTypeface(), Typeface.BOLD);
        hero.addView(title, wrap(8));
        meta = text("", 17, 0xE6FFFFFF, R.string.font_regular);
        hero.addView(meta, wrap(4));
        overview = text("", 15, 0xB3FFFFFF, R.string.font_regular);
        overview.setSingleLine(false);
        overview.setMaxLines(2);
        overview.setEllipsize(TextUtils.TruncateAt.END);
        hero.addView(overview, wrap(10));
        FrameLayout.LayoutParams hl = new FrameLayout.LayoutParams(px(530), ViewGroup.LayoutParams.WRAP_CONTENT);
        hl.setMargins(px(64), px(40), 0, 0);
        root.addView(hero, hl);

        // Rows.
        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipChildren(false);
        LinearLayout rows = new LinearLayout(this);
        rows.setOrientation(LinearLayout.VERTICAL);
        rows.setPadding(px(64), 0, 0, px(40));
        rows.setClipChildren(false);
        scroll.addView(rows);
        FrameLayout.LayoutParams sl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT);
        sl.topMargin = px(290);
        root.addView(scroll, sl);

        // Subscriptions: a small glass window at the top right (installed streaming apps and when they expire).
        renewals = new RenewalsPanel(this);
        FrameLayout.LayoutParams rl = new FrameLayout.LayoutParams(px(250), ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.END);
        rl.setMargins(0, px(36), px(40), 0);
        root.addView(renewals.view, rl);
        renewals.view.setOnKeyListener((v, code, e) -> {
            if (e.getAction() != android.view.KeyEvent.ACTION_DOWN) return false;
            if (code == android.view.KeyEvent.KEYCODE_DPAD_DOWN && !rowViews.isEmpty()) {
                RecyclerView first = rowViews.get(0);
                View c = first.getLayoutManager() == null ? null : first.getLayoutManager().findViewByPosition(
                        Math.max(0, ((LinearLayoutManager) first.getLayoutManager()).findFirstVisibleItemPosition()));
                if (c != null) c.requestFocus();
                return true;
            }
            return code == android.view.KeyEvent.KEYCODE_DPAD_UP || code == android.view.KeyEvent.KEYCODE_DPAD_LEFT
                    || code == android.view.KeyEvent.KEYCODE_DPAD_RIGHT;
        });

        addRow(rows, "Top picks for you", ranked.subList(0, Math.min(20, ranked.size())));
        for (String g : taste.topGenres(mine, 4)) {
            List<Taste.Title> withGenre = new ArrayList<>();
            for (Taste.Title t : ranked) if (t.genres.contains(g)) withGenre.add(t);
            addRow(rows, "Because you like " + g + "  ·  " + withGenre.size(),
                    withGenre.subList(0, Math.min(20, withGenre.size())));
        }
        if (ranked.isEmpty()) {
            TextView none = text("Abhi koi title nahi. Internet aur TMDb key check kijiye, phir thodi der baad aaiye.",
                    18, 0xB3FFFFFF, R.string.font_regular);
            rows.addView(none);
        }
        setContentView(root);
        if (!ranked.isEmpty()) {
            pending = ranked.get(0);
            applyHero();
        }
    }

    private void addRow(LinearLayout rows, String header, List<Taste.Title> titles) {
        if (titles.isEmpty()) return;
        TextView h = text(header, 17, Color.WHITE, R.string.font_medium);
        rows.addView(h, wrap(18));
        RecyclerView rv = new RecyclerView(this);
        rv.setLayoutManager(new LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false));
        rv.setClipToPadding(false);
        rv.setClipChildren(false);
        rv.setPadding(px(4), px(8), px(64), px(8));
        rv.setAdapter(new Row(titles));
        rowViews.add(rv);
        rows.addView(rv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(176)));
    }

    /** Focus moves fast across a row; update the hero once it settles. */
    private void focus(Taste.Title t) {
        pending = t;
        main.removeCallbacks(showPending);
        main.postDelayed(showPending, 120);
    }

    private void applyHero() {
        Taste.Title t = pending;
        if (t == null || t == shown) return;
        shown = t;
        GradientDrawable p = new GradientDrawable();
        p.setColor(ForYou.colour(t.service));
        p.setCornerRadius(px(12));
        pill.setBackground(p);
        pill.setTextColor(t.service.equals("SonyLIV") ? 0xFF1A1A1A : Color.WHITE);
        pill.setText(t.service);
        title.setText(t.name);
        meta.setText(t.meta());
        overview.setText(t.overview);
        // A 96-pixel-wide backdrop stretched to the screen: blurred for the price of a thumbnail.
        Posters.load(backdrop, t.backdrop.isEmpty() ? t.poster : t.backdrop, true, 96, 54);
    }

    static void open(Context ctx, Taste.Title t) {
        String pkg = ForYou.pkg(t.service);
        Intent i = pkg.isEmpty() ? null : ctx.getPackageManager().getLeanbackLaunchIntentForPackage(pkg);
        if (i == null && !pkg.isEmpty()) i = ctx.getPackageManager().getLaunchIntentForPackage(pkg);
        if (i == null) {
            Toast.makeText(ctx, t.service + " is TV par installed nahi hai", Toast.LENGTH_SHORT).show();
            return;
        }
        ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        Toast.makeText(ctx, t.service + " me \"" + t.name + "\" search kijiye", Toast.LENGTH_LONG).show();
    }

    private final class Row extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        private final List<Taste.Title> titles;

        Row(List<Taste.Title> titles) {
            this.titles = titles;
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int type) {
            FrameLayout cell = new FrameLayout(ForYouActivity.this);
            cell.setFocusable(true);
            cell.setClickable(true);
            // White border when focused, drawn over the poster.
            StateListDrawable border = new StateListDrawable();
            GradientDrawable on = new GradientDrawable();
            on.setStroke(px(3), Color.WHITE);
            on.setCornerRadius(px(10));
            border.addState(new int[] {android.R.attr.state_focused}, on);
            border.addState(new int[] {}, new GradientDrawable());
            cell.setForeground(border);
            ImageView iv = new ImageView(ForYouActivity.this);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            GradientDrawable ph = new GradientDrawable();
            ph.setColor(0x26FFFFFF);
            ph.setCornerRadius(px(10));
            iv.setBackground(ph);
            iv.setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View v, Outline o) {
                    o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), px(10));
                }
            });
            iv.setClipToOutline(true);
            cell.addView(iv, match());
            TextView badge = text("", 11, Color.WHITE, R.string.font_medium);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(0xCC000000);
            bg.setCornerRadius(px(6));
            badge.setBackground(bg);
            badge.setPadding(px(5), px(1), px(5), px(1));
            FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.END);
            bl.setMargins(0, 0, px(5), px(5));
            cell.addView(badge, bl);
            RecyclerView.LayoutParams lp = new RecyclerView.LayoutParams(px(106), px(160));
            lp.rightMargin = px(14);
            cell.setLayoutParams(lp);
            cell.setOnFocusChangeListener((v, f) -> v.animate().scaleX(f ? 1.06f : 1f).scaleY(f ? 1.06f : 1f)
                    .setDuration(150).start());
            return new RecyclerView.ViewHolder(cell) { };
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder h, int pos) {
            Taste.Title t = titles.get(pos);
            FrameLayout cell = (FrameLayout) h.itemView;
            Posters.load((ImageView) cell.getChildAt(0), t.poster, false, px(106), px(160));
            TextView badge = (TextView) cell.getChildAt(1);
            badge.setText(t.rating > 0 ? String.format(Locale.ROOT, "★ %.1f", t.rating) : "");
            badge.setVisibility(t.rating > 0 ? View.VISIBLE : View.GONE);
            cell.setOnFocusChangeListener((v, f) -> {
                v.animate().scaleX(f ? 1.06f : 1f).scaleY(f ? 1.06f : 1f).setDuration(150).start();
                if (f) focus(t);
            });
            cell.setOnClickListener(v -> open(ForYouActivity.this, t));
            cell.setOnKeyListener((v, code, e) -> {
                if (code != android.view.KeyEvent.KEYCODE_DPAD_UP && code != android.view.KeyEvent.KEYCODE_DPAD_DOWN) return false;
                if (e.getAction() != android.view.KeyEvent.ACTION_DOWN) return true;
                RecyclerView from = (RecyclerView) v.getParent();
                int r = rowViews.indexOf(from) + (code == android.view.KeyEvent.KEYCODE_DPAD_DOWN ? 1 : -1);
                if (r < 0 && renewals != null && renewals.view.getVisibility() == View.VISIBLE) {
                    renewals.view.requestFocus();                            // above the top row: the subscriptions window
                    return true;
                }
                if (r < 0 || r >= rowViews.size()) return true;          // no row above or below: stay
                LinearLayoutManager lmFrom = (LinearLayoutManager) from.getLayoutManager();
                int col = from.getChildAdapterPosition(v) - lmFrom.findFirstVisibleItemPosition();
                RecyclerView to = rowViews.get(r);
                LinearLayoutManager lmTo = (LinearLayoutManager) to.getLayoutManager();
                int target = Math.min(to.getAdapter().getItemCount() - 1,
                        Math.max(0, lmTo.findFirstVisibleItemPosition()) + Math.max(0, col));
                RecyclerView.ViewHolder vh = to.findViewHolderForAdapterPosition(target);
                if (vh != null) vh.itemView.requestFocus();
                else {
                    to.scrollToPosition(target);
                    to.post(() -> {
                        RecyclerView.ViewHolder h2 = to.findViewHolderForAdapterPosition(target);
                        if (h2 != null) h2.itemView.requestFocus();
                    });
                }
                return true;
            });
        }

        @Override
        public int getItemCount() {
            return titles.size();
        }
    }

    private TextView text(String s, int sp, int colour, int font) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(colour);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setTypeface(UiFont.get(this, font));
        return t;
    }

    private static FrameLayout.LayoutParams match() {
        return new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
    }

    private LinearLayout.LayoutParams wrap(int topDp) {
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        l.topMargin = px(topDp);
        return l;
    }

    private int px(float v) {
        return Math.round(v * dp);
    }
}
