package com.gathin.tvhome;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.view.animation.DecelerateInterpolator;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * my-tv fork: the row of glass cards over the wallpaper, above the dock - For You (four ranked posters), Swipe (a
 * fanned stack to rate) and Jarvis (its animated face, when the add-on is installed). Shown while the dock or the
 * top bar has focus, like the hero; hidden while the grid below is in focus. Up from the dock lands on the card
 * above, Down returns to the dock, Left/Right walk the row and stop at its ends.
 */
final class ForYouCards {

    interface Host {
        void toDock();
        void toTopBar();
        boolean resumed();
    }

    private static final String JARVIS = "tv.jarvis";

    private final Activity a;
    private final Host host;
    private final float dp;
    private final LinearLayout row;
    private final LinearLayout forYou;
    private final FrameLayout swipe;
    private final FrameLayout jarvis;
    private final ImageView[] posters = new ImageView[4];
    private final TextView[] badges = new TextView[4];
    private final ImageView[] stack = new ImageView[3];
    private final TextView swipeCaption;
    private final JarvisCardView jarvisFace;
    private boolean allowed = true;
    /** The card whose screen was opened: Back lands on it again instead of on the dock. */
    private View launchedFrom;

    ForYouCards(Activity a, FrameLayout root, View above, Host host) {
        this.a = a;
        this.host = host;
        dp = a.getResources().getDisplayMetrics().density;

        row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setClipChildren(false);
        row.setClipToPadding(false);
        // Room inside the row for a focused card's 4% zoom: the root clips at the row's edge, so without it the
        // grown card loses its rounded corners. The cards themselves stay where they were.
        int grow = px(10);
        row.setPadding(grow, grow, grow, grow);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                px(172) + 2 * grow, Gravity.TOP);
        lp.topMargin = px(140) - grow;
        lp.leftMargin = px(58) - grow;
        lp.rightMargin = px(58) - grow;
        root.addView(row, root.indexOfChild(above), lp);

        // For You: header and four posters with rating badges.
        forYou = new LinearLayout(a);
        forYou.setOrientation(LinearLayout.VERTICAL);
        glassCard(forYou);
        forYou.setPadding(px(18), px(12), px(18), px(12));
        TextView head = text("For you  ·  ranked by what you liked  ·  OK for all", 12, 0xB3FFFFFF);
        forYou.addView(head);
        LinearLayout strip = new LinearLayout(a);
        strip.setPadding(0, px(8), 0, 0);
        for (int i = 0; i < 4; i++) {
            FrameLayout cell = new FrameLayout(a);
            posters[i] = poster(8);
            cell.addView(posters[i], new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT));
            badges[i] = text("", 10, Color.WHITE);
            badges[i].setTypeface(UiFont.get(a, R.string.font_medium), Typeface.BOLD);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(0xCC000000);
            bg.setCornerRadius(px(6));
            badges[i].setBackground(bg);
            badges[i].setPadding(px(5), px(1), px(5), px(1));
            FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.END);
            bl.setMargins(0, 0, px(4), px(4));
            cell.addView(badges[i], bl);
            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(px(78), px(117));
            cl.rightMargin = i < 3 ? px(10) : 0;
            strip.addView(cell, cl);
        }
        forYou.addView(strip);
        row.addView(forYou, cardParams(388, 0));

        // Swipe: three posters fanned, the title and how many are left to rate.
        swipe = new FrameLayout(a);
        glassCard(swipe);
        swipe.setClipChildren(false);
        float[] rot = {-9f, 9f, 0f};
        int[] dx = {-22, 22, 0};
        for (int i = 0; i < 3; i++) {
            stack[i] = poster(6);
            FrameLayout.LayoutParams sl = new FrameLayout.LayoutParams(px(56), px(84), Gravity.TOP | Gravity.CENTER_HORIZONTAL);
            sl.topMargin = px(14);
            sl.leftMargin = px(dx[i]);
            stack[i].setRotation(rot[i]);
            stack[i].setElevation(px(i == 2 ? 3 : 1));
            swipe.addView(stack[i], sl);
        }
        LinearLayout words = new LinearLayout(a);
        words.setOrientation(LinearLayout.VERTICAL);
        TextView title = text("Swipe", 18, Color.WHITE);
        title.setTypeface(UiFont.get(a, R.string.font_medium), Typeface.BOLD);
        words.addView(title);
        swipeCaption = text("", 11, 0xB3FFFFFF);
        words.addView(swipeCaption);
        FrameLayout.LayoutParams wl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.START);
        wl.setMargins(px(16), 0, 0, px(10));
        swipe.addView(words, wl);
        row.addView(swipe, cardParams(196, 16));

        // Jarvis: its animated face, if the add-on is installed.
        jarvis = new FrameLayout(a);
        glassCard(jarvis);
        jarvisFace = new JarvisCardView(a);
        jarvis.addView(jarvisFace, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        row.addView(jarvis, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        ((LinearLayout.LayoutParams) jarvis.getLayoutParams()).leftMargin = px(16);

        forYou.setOnClickListener(v -> {
            launchedFrom = v;
            a.startActivity(new Intent(a, ForYouActivity.class));
        });
        swipe.setOnClickListener(v -> {
            launchedFrom = v;
            a.startActivity(new Intent(a, SwipeActivity.class));
        });
        jarvis.setOnClickListener(v -> {
            launchedFrom = v;
            Intent i = a.getPackageManager().getLeanbackLaunchIntentForPackage(JARVIS);
            if (i != null) a.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        });
        View.OnKeyListener keys = (v, code, e) -> {
            if (e.getAction() != KeyEvent.ACTION_DOWN) return false;
            switch (code) {
                case KeyEvent.KEYCODE_DPAD_UP: host.toTopBar(); return true;
                case KeyEvent.KEYCODE_DPAD_DOWN: host.toDock(); return true;
                case KeyEvent.KEYCODE_DPAD_LEFT: return step(v, -1);
                case KeyEvent.KEYCODE_DPAD_RIGHT: return step(v, 1);
                default: return false;
            }
        };
        for (View v : new View[] {forYou, swipe, jarvis}) {
            v.setOnKeyListener(keys);
            v.setOnFocusChangeListener((view, f) -> {
                view.animate().scaleX(f ? 1.04f : 1f).scaleY(f ? 1.04f : 1f).setDuration(180).setStartDelay(0).start();
                if (f) sheen(view);
                if (view == swipe) fan(f);
                // The face animates only while its card is focused: a still frame otherwise saves the CPU.
                if (view == jarvis) {
                    if (f && host.resumed()) jarvisFace.start(); else jarvisFace.stop();
                }
            });
        }
        row.setVisibility(View.GONE);
    }

    /** Fills the cards from the cached catalogue and shows the row if it has anything; cheap, main thread. */
    void refresh() {
        List<Taste.Title> mine = ForYou.enabled(a) ? ForYou.mine(a) : new java.util.ArrayList<>();
        boolean haveTitles = !mine.isEmpty();
        forYou.setVisibility(haveTitles ? View.VISIBLE : View.GONE);
        swipe.setVisibility(haveTitles ? View.VISIBLE : View.GONE);
        boolean hasJarvis = installed(JARVIS);
        jarvis.setVisibility(hasJarvis ? View.VISIBLE : View.GONE);
        // Without the Jarvis card, Swipe stretches to the row's end instead of leaving a gap.
        LinearLayout.LayoutParams sp = (LinearLayout.LayoutParams) swipe.getLayoutParams();
        int spWidth = hasJarvis ? px(196) : 0;
        float spWeight = hasJarvis ? 0f : 1f;
        if (sp.width != spWidth || sp.weight != spWeight) {
            sp.width = spWidth;
            sp.weight = spWeight;
            swipe.setLayoutParams(sp);
        }
        if (haveTitles) {
            Taste taste = ForYou.taste(a);
            List<Taste.Title> top = Taste.spread(taste.rank(mine));
            for (int i = 0; i < 4; i++) {
                Taste.Title t = i < top.size() ? top.get(i) : null;
                Posters.load(posters[i], t == null ? "" : t.poster, false, px(78), px(117));
                badges[i].setText(t == null || t.rating <= 0 ? "" : String.format(Locale.ROOT, "★ %.1f", t.rating));
                badges[i].setVisibility(t == null || t.rating <= 0 ? View.GONE : View.VISIBLE);
            }
            List<Taste.Title> next = taste.toRate(mine, 12);
            for (int i = 0; i < 3; i++) {
                Taste.Title t = i < next.size() ? next.get(i) : null;
                Posters.load(stack[i], t == null ? "" : t.poster, false, px(56), px(84));
            }
            swipeCaption.setText(next.isEmpty() ? "All rated  ·  OK for more" : next.size() + " to rate  ·  OK to start");
        }
        setAllowed(allowed);
        View back = launchedFrom;
        launchedFrom = null;
        if (back != null && back.getVisibility() == View.VISIBLE) {
            // After Home has restored its own focus, put it back on the card the screen was opened from.
            row.postDelayed(() -> {
                setAllowed(true);
                back.requestFocus();
            }, 150);
        }
    }

    boolean shown() {
        return allowed && row.getVisibility() == View.VISIBLE;
    }

    private boolean any() {
        return forYou.getVisibility() == View.VISIBLE || jarvis.getVisibility() == View.VISIBLE;
    }

    /** Shown with the dock, hidden while the grid is in focus (the dock rises over the row then). */
    void setAllowed(boolean show) {
        allowed = show;
        boolean visible = show && any();
        if (visible && row.getVisibility() != View.VISIBLE) {
            row.setAlpha(1f);
            row.setVisibility(View.VISIBLE);
            // The cards rise into place one after another.
            int n = 0;
            for (int i = 0; i < row.getChildCount(); i++) {
                View c = row.getChildAt(i);
                if (c.getVisibility() != View.VISIBLE) continue;
                ObjectAnimator in = ObjectAnimator.ofPropertyValuesHolder(c,
                        PropertyValuesHolder.ofFloat(View.ALPHA, 0f, 1f),
                        PropertyValuesHolder.ofFloat(View.TRANSLATION_Y, px(18), 0f));
                in.setDuration(340);
                in.setStartDelay(70L * n++);
                in.setInterpolator(new DecelerateInterpolator(1.6f));
                c.setAlpha(0f);
                in.start();
            }
        } else if (!visible && row.getVisibility() == View.VISIBLE) {
            row.animate().cancel();
            row.setVisibility(View.GONE);
        }
        if (visible && host.resumed() && jarvis.hasFocus()) jarvisFace.start();
        else jarvisFace.stop();
    }

    void pause() {
        jarvisFace.stop();
    }

    /** Up from dock column col: the card above it. */
    void focusForColumn(int col, int columns) {
        List<View> v = visibleCards();
        if (v.isEmpty()) return;
        int i = Math.min(v.size() - 1, (int) ((col + 0.5f) / columns * v.size()));
        v.get(i).requestFocus();
    }

    void focusFirst() {
        List<View> v = visibleCards();
        if (!v.isEmpty()) v.get(v.size() - 1).requestFocus();   // the pills are on the right: the nearest card
    }

    private boolean step(View from, int dir) {
        List<View> v = visibleCards();
        int i = v.indexOf(from) + dir;
        if (i >= 0 && i < v.size()) v.get(i).requestFocus();
        return true;   // the ends of the row keep focus
    }

    private List<View> visibleCards() {
        List<View> out = new ArrayList<>();
        for (View v : new View[] {forYou, swipe, jarvis}) if (v.getVisibility() == View.VISIBLE) out.add(v);
        return out;
    }

    private boolean installed(String pkg) {
        try {
            return a.getPackageManager().getApplicationInfo(pkg, 0).enabled;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    // ---- view helpers ----

    /** The Swipe posters spread a little further apart while the card has focus, like a hand of cards. */
    private void fan(boolean open) {
        float[] rot = {-9f, 9f, 0f};
        float[] spread = {-14f, 14f, 0f};
        for (int i = 0; i < 3; i++) {
            stack[i].animate().rotation(open ? rot[i] * 1.6f : rot[i]).translationX(open ? px(spread[i]) : 0f)
                    .translationY(open && i == 2 ? -px(5) : 0f).setDuration(260).setStartDelay(0)
                    .setInterpolator(new DecelerateInterpolator(1.4f)).start();
        }
    }

    /** One soft band of light across a card's glass when it takes focus; gone after it has passed. */
    private void sheen(View v) {
        if (v.getWidth() == 0) return;
        Sheen s = new Sheen(px(22));
        s.setBounds(0, 0, v.getWidth(), v.getHeight());
        v.getOverlay().add(s);
        ValueAnimator va = ValueAnimator.ofFloat(0f, 1f);
        va.setDuration(750);
        va.setStartDelay(90);
        va.setInterpolator(new DecelerateInterpolator(1.2f));
        va.addUpdateListener(an -> {
            s.progress = (float) an.getAnimatedValue();
            v.invalidate();
        });
        va.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator an) {
                v.getOverlay().remove(s);
            }
        });
        va.start();
    }

    private static final class Sheen extends Drawable {
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Path clip = new Path();
        final float radius;
        float progress;

        Sheen(float radius) {
            this.radius = radius;
        }

        @Override protected void onBoundsChange(Rect b) {
            clip.reset();
            clip.addRoundRect(new RectF(b), radius, radius, Path.Direction.CW);
        }

        @Override public void draw(Canvas c) {
            Rect b = getBounds();
            float band = b.width() * 0.35f;
            float x = -band + (b.width() + 2 * band) * progress;
            int a = (int) (0x48 * Math.sin(Math.PI * progress));   // fades in and out as it crosses
            paint.setShader(new LinearGradient(x - band, 0, x + band, b.height() * 0.6f,
                    new int[] {0x00FFFFFF, (a << 24) | 0xFFFFFF, 0x00FFFFFF}, null, Shader.TileMode.CLAMP));
            c.save();
            c.clipPath(clip);
            c.drawRect(b, paint);
            c.restore();
        }

        @Override public void setAlpha(int alpha) { }
        @Override public void setColorFilter(android.graphics.ColorFilter cf) { }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    private void glassCard(View v) {
        v.setBackgroundResource(R.drawable.liquid_glass_card);
        v.setFocusable(true);
        v.setClickable(true);
    }

    private ImageView poster(int radiusDp) {
        ImageView iv = new ImageView(a);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        GradientDrawable ph = new GradientDrawable();
        ph.setColor(0x33FFFFFF);
        ph.setCornerRadius(px(radiusDp));
        iv.setBackground(ph);
        final float r = px(radiusDp);
        iv.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline o) {
                o.setRoundRect(0, 0, view.getWidth(), view.getHeight(), r);
            }
        });
        iv.setClipToOutline(true);
        return iv;
    }

    private TextView text(String s, int sp, int colour) {
        TextView t = new TextView(a);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(colour);
        t.setSingleLine(true);
        t.setTypeface(UiFont.get(a, R.string.font_regular));
        return t;
    }

    private LinearLayout.LayoutParams cardParams(int widthDp, int leftDp) {
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(px(widthDp), ViewGroup.LayoutParams.MATCH_PARENT);
        l.leftMargin = px(leftDp);
        return l;
    }

    private int px(float v) {
        return Math.round(v * dp);
    }
}
