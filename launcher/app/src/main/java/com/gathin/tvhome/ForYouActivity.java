package com.gathin.tvhome;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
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
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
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
 * which blurs it for free), a filter bar (type, language, genre), then rows - top picks, then "Because you like
 * <genre>". The order is reshuffled each time the screen opens, the rows have no length limit, and scrolling the
 * top row near its end fetches the next page of titles, so the list never runs out. OK opens the title (in Stremio
 * by its IMDb id, else the service's app). Back returns Home.
 */
public class ForYouActivity extends Activity {

    private final Handler main = new Handler(Looper.getMainLooper());
    private ImageView backdrop;
    private TextView pill, title, meta, overview;
    private Taste.Title shown;
    private float dp;
    private final Runnable showPending = this::applyHero;
    private Taste.Title pending;
    /** The rows, top to bottom, for deterministic Up/Down: same screen column, next row. */
    private final List<RecyclerView> rowViews = new ArrayList<>();

    private ScrollView scroll;
    private LinearLayout rows;
    private final List<TextView> chips = new ArrayList<>();
    private List<Taste.Title> mine;
    private Taste taste;
    /** The top row: grows as more pages arrive. */
    private Row topRow;
    private TextView topHeader;

    /** Filters: "" means any. Type "movie" or "tv"; language "hi", "en" or "south"; a genre name. */
    private String fType = "", fLang = "", fGenre = "";

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        dp = getResources().getDisplayMetrics().density;
        ForYou.reshuffle();
        mine = ForYou.mine(this);
        taste = ForYou.taste(this);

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
        title = text("", 36, Color.WHITE, R.string.font_medium);
        title.setTypeface(title.getTypeface(), Typeface.BOLD);
        hero.addView(title, wrap(8));
        meta = text("", 17, 0xE6FFFFFF, R.string.font_regular);
        hero.addView(meta, wrap(4));
        overview = text("", 15, 0xB3FFFFFF, R.string.font_regular);
        overview.setSingleLine(false);
        overview.setMaxLines(2);
        overview.setEllipsize(TextUtils.TruncateAt.END);
        hero.addView(overview, wrap(8));
        FrameLayout.LayoutParams hl = new FrameLayout.LayoutParams(px(560), ViewGroup.LayoutParams.WRAP_CONTENT);
        hl.setMargins(px(64), px(30), 0, 0);
        root.addView(hero, hl);

        // Filter bar, then the rows.
        scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipChildren(false);
        rows = new LinearLayout(this);
        rows.setOrientation(LinearLayout.VERTICAL);
        rows.setPadding(px(64), 0, 0, px(40));
        rows.setClipChildren(false);
        scroll.addView(rows);
        FrameLayout.LayoutParams sl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT);
        sl.topMargin = px(250);
        root.addView(scroll, sl);

        rows.addView(filterBar(), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        setContentView(root);
        rebuild();
        // Open on the first card, as before; Up from the first row reaches the filter bar.
        rows.post(() -> {
            if (!rowViews.isEmpty()) focusRow(0, 0);
        });
    }

    /** Pages fetched in a row for a filter that shows nothing yet; stops a rare filter paging on forever. */
    private int emptyPages;
    private static final int MAX_EMPTY_PAGES = 5;

    // ---- filters ----

    private View filterBar() {
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        hs.setClipChildren(false);
        hs.setClipToPadding(false);
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(px(4), px(8), px(64), px(6));
        bar.setClipChildren(false);
        hs.addView(bar);

        dropdown(bar, "Type", () -> java.util.Arrays.asList("", "movie", "tv"),
                v -> v.isEmpty() ? "All" : v.equals("movie") ? "Movies" : "Series", () -> fType, v -> fType = v);
        dropdown(bar, "Language", () -> java.util.Arrays.asList("", "hi", "en"), ForYouActivity::langLabel,
                () -> fLang, v -> fLang = v);
        dropdown(bar, "Genre", () -> {
            List<String> gs = new ArrayList<>();
            gs.add("");
            gs.addAll(genres());
            return gs;
        }, v -> v.isEmpty() ? "All" : v, () -> fGenre, v -> fGenre = v);
        gap(bar);
        TextView reset = chipView("Reset");
        reset.setTag((Runnable) () -> reset.setVisibility(
                fType.isEmpty() && fLang.isEmpty() && fGenre.isEmpty() ? View.GONE : View.VISIBLE));
        reset.setOnClickListener(v -> {
            fType = "";
            fLang = "";
            fGenre = "";
            emptyPages = 0;
            rebuild();
            focusChips();
        });
        addChip(bar, reset);
        return hs;
    }

    /**
     * A filter button that shows its choice ("Language: Hindi ▾"); OK opens the list of choices. The values are read
     * when the list opens, so genres from pages loaded later are offered too.
     */
    private void dropdown(LinearLayout bar, String name, java.util.function.Supplier<List<String>> values,
                          java.util.function.Function<String, String> label, java.util.function.Supplier<String> get,
                          java.util.function.Consumer<String> set) {
        TextView c = chipView("");
        c.setTag((Runnable) () -> {
            String v = get.get();
            c.setText(name + ":  " + label.apply(v) + "  ▾");
            c.setSelected(!v.isEmpty());
        });
        c.setOnClickListener(v -> {
            List<String> vs = values.get();
            String[] labels = new String[vs.size()];
            for (int i = 0; i < vs.size(); i++) labels[i] = label.apply(vs.get(i));
            new android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle(name)
                    .setSingleChoiceItems(labels, Math.max(0, vs.indexOf(get.get())), (d, which) -> {
                        set.accept(vs.get(which));
                        d.dismiss();
                        emptyPages = 0;
                        rebuild();
                    })
                    .show();
        });
        addChip(bar, c);
    }

    /** The genres to offer: every genre in the catalogue, the most common first. */
    private List<String> genres() {
        java.util.Map<String, Integer> count = new java.util.HashMap<>();
        for (Taste.Title t : mine) for (String g : t.genres) count.merge(g, 1, Integer::sum);
        List<String> gs = new ArrayList<>(count.keySet());
        gs.sort((a, b2) -> Integer.compare(count.get(b2), count.get(a)));
        return gs;
    }

    private void gap(LinearLayout bar) {
        View v = new View(this);
        GradientDrawable d = new GradientDrawable();
        d.setColor(0x40FFFFFF);
        v.setBackground(d);
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(px(1), px(22));
        l.setMargins(px(6), 0, px(16), 0);
        bar.addView(v, l);
    }

    private TextView chipView(String label) {
        TextView c = text(label, 15, Color.WHITE, R.string.font_medium);
        c.setFocusable(true);
        c.setClickable(true);
        c.setGravity(Gravity.CENTER);
        c.setPadding(px(16), px(6), px(16), px(7));
        StateListDrawable bg = new StateListDrawable();
        bg.addState(new int[] {android.R.attr.state_selected, android.R.attr.state_focused}, pillBg(0xFFFFFFFF, true));
        bg.addState(new int[] {android.R.attr.state_selected}, pillBg(0xFFFFFFFF, false));
        bg.addState(new int[] {android.R.attr.state_focused}, pillBg(0x55FFFFFF, true));
        bg.addState(new int[] {}, pillBg(0x26FFFFFF, false));
        c.setBackground(bg);
        c.setTextColor(new ColorStateList(new int[][] {{android.R.attr.state_selected}, {}},
                new int[] {0xFF111216, 0xFFFFFFFF}));
        c.setOnFocusChangeListener((v, f) -> {
            v.animate().scaleX(f ? 1.08f : 1f).scaleY(f ? 1.08f : 1f).setDuration(120).start();
            if (f) scroll.smoothScrollTo(0, 0);
        });
        c.setOnKeyListener((v, code, e) -> {
            if (code != KeyEvent.KEYCODE_DPAD_DOWN && code != KeyEvent.KEYCODE_DPAD_UP) return false;
            if (e.getAction() == KeyEvent.ACTION_DOWN && code == KeyEvent.KEYCODE_DPAD_DOWN) focusRow(0, 0);
            return true;                                  // Up from the bar stays on it
        });
        return c;
    }

    private void addChip(LinearLayout bar, TextView c) {
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        l.rightMargin = px(10);
        bar.addView(c, l);
        chips.add(c);
    }

    private GradientDrawable pillBg(int colour, boolean ring) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(colour);
        d.setCornerRadius(px(18));
        if (ring) d.setStroke(px(2), 0xFFB9C8FF);
        return d;
    }

    private boolean matches(Taste.Title t) {
        if (!fType.isEmpty() && fType.equals("movie") != t.isMovie()) return false;
        if (!fLang.isEmpty() && !t.lang.equals(fLang)) return false;
        return fGenre.isEmpty() || t.genres.contains(fGenre);
    }

    private void updateTopHeader() {
        if (topHeader != null && topRow != null) topHeader.setText(filterLabel() + "  ·  " + topRow.getItemCount());
    }

    private static String langLabel(String v) {
        switch (v) {
            case "hi": return "Hindi";
            case "en": return "English";
            default: return "All";
        }
    }

    private List<Taste.Title> filtered(List<Taste.Title> ranked) {
        List<Taste.Title> out = new ArrayList<>();
        for (Taste.Title t : ranked) if (matches(t)) out.add(t);
        return out;
    }

    private String filterLabel() {
        List<String> parts = new ArrayList<>();
        if (!fLang.isEmpty()) parts.add(langLabel(fLang));
        if (!fType.isEmpty()) parts.add(fType.equals("movie") ? "Movies" : "Series");
        if (!fGenre.isEmpty()) parts.add(fGenre);
        return parts.isEmpty() ? "Top picks for you" : TextUtils.join("  ·  ", parts);
    }

    /** Rows for the current filter; the filter bar stays (and keeps focus). */
    private void rebuild() {
        for (TextView c : chips) ((Runnable) c.getTag()).run();
        while (rows.getChildCount() > 1) rows.removeViewAt(1);
        rowViews.clear();
        topRow = null;
        topHeader = null;

        List<Taste.Title> ranked = filtered(taste.rank(mine));
        if (ranked.isEmpty()) {
            TextView none = text(mine.isEmpty()
                            ? "Abhi koi title nahi. Internet aur TMDb key check kijiye, phir thodi der baad aaiye."
                            : "Is filter mein abhi kuch nahi mila. Thodi der mein aur titles aayenge, ya filter badliye.",
                    18, 0xB3FFFFFF, R.string.font_regular);
            rows.addView(none, wrap(18));
            if (emptyPages++ < MAX_EMPTY_PAGES) loadMore();
            return;
        }
        emptyPages = 0;
        topRow = addRow(filterLabel(), ranked, true);
        if (fGenre.isEmpty()) {
            for (String g : taste.topGenres(ranked, 4)) {
                List<Taste.Title> withGenre = new ArrayList<>();
                for (Taste.Title t : ranked) if (t.genres.contains(g)) withGenre.add(t);
                addRow("Because you like " + g + "  ·  " + withGenre.size(), withGenre, false);
            }
        }
        pending = ranked.get(0);
        applyHero();
        updateTopHeader();
    }

    /** The next page of titles: the ones that pass the filter join the end of the top row. */
    private void loadMore() {
        ForYou.more(this, added -> {
            if (isFinishing() || isDestroyed() || added.isEmpty()) return;
            mine.addAll(added);
            if (topRow == null) {
                rebuild();
                return;
            }
            List<Taste.Title> fresh = filtered(taste.rank(added));
            if (!fresh.isEmpty()) topRow.append(fresh);
            updateTopHeader();
        });
    }

    private Row addRow(String header, List<Taste.Title> titles, boolean top) {
        TextView h = text(top ? header + "  ·  " + titles.size() : header, 17, Color.WHITE, R.string.font_medium);
        rows.addView(h, wrap(14));
        if (top) topHeader = h;
        RecyclerView rv = new RecyclerView(this);
        rv.setLayoutManager(new LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false));
        rv.setClipToPadding(false);
        rv.setClipChildren(false);
        rv.setPadding(px(4), px(8), px(64), px(8));
        Row adapter = new Row(new ArrayList<>(titles), top);
        rv.setAdapter(adapter);
        rowViews.add(rv);
        rows.addView(rv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(176)));
        return adapter;
    }

    /** Focus a row at a screen column (0 = its first visible card). */
    private void focusRow(int r, int col) {
        if (r < 0 || r >= rowViews.size()) return;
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
    }

    private void focusChips() {
        for (TextView c : chips) {
            if (c.isSelected()) {
                c.requestFocus();
                return;
            }
        }
        if (!chips.isEmpty()) chips.get(0).requestFocus();
    }

    // ---- hero ----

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

    // ---- opening a title ----

    static void open(Context ctx, Taste.Title t) {
        String pkg = ForYou.pkg(t.service);
        if (ForYou.STREMIO.equals(t.service) && ForYou.apps(ctx).containsKey(pkg)) {
            openInStremio(ctx, pkg, t);
            return;
        }
        Intent i = pkg.isEmpty() ? null : ctx.getPackageManager().getLeanbackLaunchIntentForPackage(pkg);
        if (i == null && !pkg.isEmpty()) i = ctx.getPackageManager().getLaunchIntentForPackage(pkg);
        if (i == null) {
            Toast.makeText(ctx, t.service + " is TV par installed nahi hai", Toast.LENGTH_SHORT).show();
            return;
        }
        ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        Toast.makeText(ctx, t.service + " me \"" + t.name + "\" search kijiye", Toast.LENGTH_LONG).show();
    }

    /** Looks up the IMDb id off the main thread, then opens the title in Stremio (its stream list for a movie). */
    private static void openInStremio(Context ctx, String pkg, Taste.Title t) {
        Context app = ctx.getApplicationContext();
        Toast.makeText(app, "Stremio me \"" + t.name + "\" khul raha hai…", Toast.LENGTH_SHORT).show();
        Handler h = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            String uri = ForYou.stremioUri(app, t);
            h.post(() -> {
                Intent i = new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(uri)).setPackage(pkg)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try {
                    app.startActivity(i);
                } catch (RuntimeException e) {
                    Intent l = app.getPackageManager().getLeanbackLaunchIntentForPackage(pkg);
                    if (l == null) l = app.getPackageManager().getLaunchIntentForPackage(pkg);
                    if (l != null) app.startActivity(l.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                }
            });
        }, "stremio-open").start();
    }

    // ---- rows ----

    private final class Row extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        private final List<Taste.Title> titles;
        /** The top row asks for the next page when it is scrolled near its end. */
        private final boolean top;

        Row(List<Taste.Title> titles, boolean top) {
            this.titles = titles;
            this.top = top;
        }

        void append(List<Taste.Title> more) {
            int from = titles.size();
            titles.addAll(more);
            notifyItemRangeInserted(from, more.size());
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
            return new RecyclerView.ViewHolder(cell) { };
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder h, int pos) {
            Taste.Title t = titles.get(pos);
            if (top && pos >= titles.size() - 10) main.post(ForYouActivity.this::loadMore);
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
                if (code != KeyEvent.KEYCODE_DPAD_UP && code != KeyEvent.KEYCODE_DPAD_DOWN) return false;
                if (e.getAction() != KeyEvent.ACTION_DOWN) return true;
                RecyclerView from = (RecyclerView) v.getParent();
                int r = rowViews.indexOf(from) + (code == KeyEvent.KEYCODE_DPAD_DOWN ? 1 : -1);
                if (r < 0) {                                         // above the first row: the filter bar
                    focusChips();
                    return true;
                }
                if (r >= rowViews.size()) return true;              // no row below: stay
                LinearLayoutManager lmFrom = (LinearLayoutManager) from.getLayoutManager();
                focusRow(r, from.getChildAdapterPosition(v) - lmFrom.findFirstVisibleItemPosition());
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
