package com.gathin.tvhome;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.TextUtils;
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

import java.util.List;

/**
 * my-tv fork, Swipe: one title at a time to rate. Left dislikes, Right likes, OK opens it ("Watch now"), Back
 * returns Home. Each answer moves the genre weights that rank For You; a disliked title never comes back. The
 * poster flies out left or right and the next one, stacked behind, moves forward.
 */
public class SwipeActivity extends Activity {

    private List<Taste.Title> queue;
    private int index;
    private boolean animating;
    private float dp;
    private ImageView backdrop;
    private TextView counter, pill, title, meta, overview, btnNo, btnWatch, btnYes;
    private LinearLayout progress;
    private final ImageView[] stack = new ImageView[3];   // [0] front, [1], [2] behind
    private LinearLayout content;
    private TextView done;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        dp = getResources().getDisplayMetrics().density;
        queue = ForYou.taste(this).toRate(ForYou.mine(this), 12);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        backdrop = new ImageView(this);
        backdrop.setScaleType(ImageView.ScaleType.CENTER_CROP);
        backdrop.setAlpha(0.5f);
        root.addView(backdrop, match());
        View shade = new View(this);
        shade.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[] {0xF2000000, 0xB3000000, 0x66000000}));
        root.addView(shade, match());

        // Poster stack on the right: the two behind are smaller, tilted and dimmer.
        for (int i = 2; i >= 0; i--) {
            ImageView iv = poster();
            FrameLayout.LayoutParams pl = new FrameLayout.LayoutParams(px(300), px(450), Gravity.CENTER_VERTICAL | Gravity.END);
            pl.rightMargin = px(120 - i * 34);
            iv.setScaleX(1f - i * 0.08f);
            iv.setScaleY(1f - i * 0.08f);
            iv.setRotation(i * 5f);
            iv.setAlpha(1f - i * 0.3f);
            iv.setElevation(px(10 - i * 3));
            root.addView(iv, pl);
            stack[i] = iv;
        }

        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        counter = text("", 13, 0xB3FFFFFF, R.string.font_medium);
        counter.setLetterSpacing(0.3f);
        content.addView(counter);
        progress = new LinearLayout(this);
        for (int i = 0; i < Math.max(1, queue.size()); i++) {
            View seg = new View(this);
            LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(0, px(4), 1f);
            sl.rightMargin = px(5);
            progress.addView(seg, sl);
        }
        content.addView(progress, new LinearLayout.LayoutParams(px(440), px(4)));
        ((LinearLayout.LayoutParams) progress.getLayoutParams()).topMargin = px(12);
        pill = text("", 13, Color.WHITE, R.string.font_medium);
        pill.setPadding(px(12), px(3), px(12), px(4));
        content.addView(pill, wrap(22));
        title = text("", 40, Color.WHITE, R.string.font_medium);
        title.setTypeface(title.getTypeface(), Typeface.BOLD);
        content.addView(title, wrap(10));
        meta = text("", 18, 0xE6FFFFFF, R.string.font_regular);
        content.addView(meta, wrap(4));
        overview = text("", 16, 0xB3FFFFFF, R.string.font_regular);
        overview.setSingleLine(false);
        overview.setMaxLines(4);
        content.addView(overview, new LinearLayout.LayoutParams(px(440), ViewGroup.LayoutParams.WRAP_CONTENT));
        ((LinearLayout.LayoutParams) overview.getLayoutParams()).topMargin = px(14);

        LinearLayout buttons = new LinearLayout(this);
        buttons.setGravity(Gravity.CENTER_VERTICAL);
        btnNo = round("✕", 0xFFFF6B6B);
        btnWatch = text("▶  Watch now", 18, 0xFF111216, R.string.font_medium);
        btnWatch.setTypeface(btnWatch.getTypeface(), Typeface.BOLD);
        GradientDrawable wb = new GradientDrawable();
        wb.setColor(Color.WHITE);
        wb.setCornerRadius(px(28));
        btnWatch.setBackground(wb);
        btnWatch.setGravity(Gravity.CENTER);
        btnWatch.setPadding(px(28), 0, px(28), 0);
        btnYes = round("♥", 0xFFFF4F8B);
        buttons.addView(btnNo, new LinearLayout.LayoutParams(px(56), px(56)));
        LinearLayout.LayoutParams wl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, px(56));
        wl.leftMargin = px(18);
        wl.rightMargin = px(18);
        buttons.addView(btnWatch, wl);
        buttons.addView(btnYes, new LinearLayout.LayoutParams(px(56), px(56)));
        content.addView(buttons, wrap(30));
        TextView hint = text("◀ nahi pasand   ·   OK dekho   ·   pasand ▶   ·   Back = Home", 13,
                0x80FFFFFF, R.string.font_regular);
        content.addView(hint, wrap(14));

        FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(px(460), ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER_VERTICAL | Gravity.START);
        cl.leftMargin = px(72);
        root.addView(content, cl);

        done = text("", 26, Color.WHITE, R.string.font_medium);
        done.setSingleLine(false);
        done.setGravity(Gravity.CENTER);
        done.setVisibility(View.GONE);
        root.addView(done, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        setContentView(root);
        bind();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int code = e.getKeyCode();
        boolean dpad = code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT
                || code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER
                || code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN;
        if (!dpad) return super.dispatchKeyEvent(e);
        if (e.getAction() != KeyEvent.ACTION_DOWN || e.getRepeatCount() > 0) return true;
        if (index >= queue.size()) {           // the end screen: OK goes to For You
            if (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER) {
                startActivity(new Intent(this, ForYouActivity.class));
                finish();
            }
            return true;
        }
        if (animating) return true;
        Taste.Title t = queue.get(index);
        if (code == KeyEvent.KEYCODE_DPAD_LEFT) answer(t, false);
        else if (code == KeyEvent.KEYCODE_DPAD_RIGHT) answer(t, true);
        else if (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER) {
            flash(btnWatch);
            ForYouActivity.open(this, t);
        }
        return true;
    }

    private void answer(Taste.Title t, boolean like) {
        Taste taste = ForYou.taste(this);
        if (like) taste.like(t); else taste.dislike(t);
        ForYou.saveTaste(this);
        flash(like ? btnYes : btnNo);
        animating = true;
        ImageView front = stack[0];
        front.animate().translationX(px(like ? 520 : -900)).rotation(like ? 18f : -18f).alpha(0f).setDuration(260)
                .withEndAction(() -> {
                    front.setTranslationX(0);
                    front.setRotation(0);
                    front.setAlpha(1f);
                    index++;
                    animating = false;
                    bind();
                }).start();
    }

    private void bind() {
        if (queue.isEmpty() || index >= queue.size()) {
            content.setVisibility(View.GONE);
            for (ImageView iv : stack) iv.setVisibility(View.GONE);
            done.setVisibility(View.VISIBLE);
            done.setText(queue.isEmpty()
                    ? "Rate karne ke liye abhi kuch nahi.\nBack dabaiye."
                    : "Sab rate ho gaya!\nFor You ab aapki pasand se sorted hai.\n\nOK = For You   ·   Back = Home");
            return;
        }
        Taste.Title t = queue.get(index);
        counter.setText("DISCOVER  ·  " + (index + 1) + " OF " + queue.size());
        for (int i = 0; i < progress.getChildCount(); i++) {
            GradientDrawable seg = new GradientDrawable();
            seg.setCornerRadius(px(2));
            seg.setColor(i < index ? 0xFFFFFFFF : i == index ? 0xFFB9C8FF : 0x40FFFFFF);
            progress.getChildAt(i).setBackground(seg);
        }
        GradientDrawable p = new GradientDrawable();
        p.setColor(ForYou.colour(t.service));
        p.setCornerRadius(px(12));
        pill.setBackground(p);
        pill.setTextColor(t.service.equals("SonyLIV") ? 0xFF1A1A1A : Color.WHITE);
        pill.setText(t.service);
        title.setText(t.name);
        meta.setText(t.meta());
        overview.setText(t.overview);
        for (int i = 0; i < 3; i++) {
            Taste.Title s = index + i < queue.size() ? queue.get(index + i) : null;
            stack[i].setVisibility(s == null ? View.INVISIBLE : View.VISIBLE);
            if (s != null) Posters.load(stack[i], s.poster, false, px(300), px(450));
        }
        Posters.load(backdrop, t.backdrop.isEmpty() ? t.poster : t.backdrop, true, 96, 54);
    }

    private void flash(View v) {
        v.animate().scaleX(1.18f).scaleY(1.18f).setDuration(90)
                .withEndAction(() -> v.animate().scaleX(1f).scaleY(1f).setDuration(120).start()).start();
    }

    private TextView round(String glyph, int colour) {
        TextView t = text(glyph, 24, colour, R.string.font_medium);
        t.setGravity(Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(0x33FFFFFF);
        bg.setStroke(px(2), 0x80FFFFFF);
        t.setBackground(bg);
        return t;
    }

    private ImageView poster() {
        ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        GradientDrawable ph = new GradientDrawable();
        ph.setColor(0x26FFFFFF);
        ph.setCornerRadius(px(18));
        iv.setBackground(ph);
        iv.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View v, Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), px(18));
            }
        });
        iv.setClipToOutline(true);
        return iv;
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
