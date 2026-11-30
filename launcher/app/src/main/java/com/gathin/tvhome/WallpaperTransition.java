package com.gathin.tvhome;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;
import android.view.animation.LinearInterpolator;

/**
 * my-tv fork, wallpaper_transition: how the next wallpaper replaces the current one.
 *
 * <p>{@code ripple}: a water-drop ripple spreads out from near the middle of the screen. Inside the ring the new
 * picture shows, bent by a few decaying waves at the front; a faint light rides the crest; the old picture fades out
 * meanwhile. {@code fade}: only the old picture fading out over the new one.
 *
 * <p>The waves are a {@link Canvas#drawBitmapMesh} over a coarse grid, so the GPU does the bending of the same texture
 * the wallpaper already uses: there is no shader (Android 11 has no RuntimeShader), no blur, no extra bitmap, and the
 * per-frame work on the CPU is about 1,400 vertices. At the end the new picture is drawn flat and fully opaque,
 * exactly as the ImageView under this view draws it, so removing this view shows no change.
 */
final class WallpaperTransition extends View {
    static final String RIPPLE = "ripple";
    static final String FADE = "fade";

    private static final int MESH_W = 48, MESH_H = 27;

    private final boolean ripple;
    private final long duration;
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float[] verts = new float[(MESH_W + 1) * (MESH_H + 1) * 2];
    private final int[] colors = new int[(MESH_W + 1) * (MESH_H + 1)];

    private Bitmap from, to;
    private float cx, cy;
    private float t;            // 0..1
    private ValueAnimator animator;
    private Runnable done;

    WallpaperTransition(Context context, String style, long durationMs) {
        super(context);
        ripple = RIPPLE.equals(style);
        duration = durationMs;
        ring.setStyle(Paint.Style.STROKE);
        ring.setColor(0xFFFFFFFF);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        setFocusable(false);
        setWillNotDraw(false);
        setVisibility(GONE);
    }

    boolean running() {
        return animator != null;
    }

    /**
     * Plays from {@code from} to {@code to}; {@code done} runs when it ends or is cut short. The caller copies the
     * wallpaper's current scale and translation onto this view first, so both line up while the transition plays.
     */
    void play(Bitmap from, Bitmap to, Runnable done) {
        finish();
        this.from = from;
        this.to = to;
        this.done = done;
        int w = getWidth() > 0 ? getWidth() : getResources().getDisplayMetrics().widthPixels;
        int h = getHeight() > 0 ? getHeight() : getResources().getDisplayMetrics().heightPixels;
        // A drop near the middle, never the same spot twice, so the ripple does not look canned.
        cx = w * (0.35f + (float) Math.random() * 0.30f);
        cy = h * (0.35f + (float) Math.random() * 0.25f);
        t = 0f;
        setVisibility(VISIBLE);
        animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(duration);
        animator.setInterpolator(new LinearInterpolator());   // easing is per part, in onDraw
        animator.addUpdateListener(a -> {
            t = (float) a.getAnimatedValue();
            invalidate();
        });
        animator.addListener(new AnimatorListenerAdapter() {
            private boolean cancelled;
            @Override public void onAnimationCancel(Animator a) { cancelled = true; }
            @Override public void onAnimationEnd(Animator a) { if (!cancelled) end(); }
        });
        animator.start();
    }

    /** Jumps to the end at once: a newer picture, Home hidden, or memory pressure. */
    void finish() {
        if (animator == null) return;
        ValueAnimator a = animator;
        animator = null;
        a.cancel();
        end();
    }

    private void end() {
        animator = null;
        setVisibility(GONE);
        from = null;
        to = null;
        Runnable r = done;
        done = null;
        if (r != null) r.run();
    }

    private static float smooth(float e0, float e1, float x) {
        float k = Math.max(0f, Math.min(1f, (x - e0) / (e1 - e0)));
        return k * k * (3f - 2f * k);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (to == null) return;
        int w = getWidth(), h = getHeight();
        if (w == 0 || h == 0) return;

        // The old picture fades out over the whole run, slowly at first so the ripple reads against it.
        if (from != null) {
            float fade = 1f - smooth(0.25f, 1f, t);
            if (fade > 0.003f) {
                paint.setAlpha(Math.round(255 * fade));
                drawCropped(canvas, from, w, h);
            }
        }

        if (!ripple) {
            // FADE: the new picture under this view (the ImageView) shows through as the old one fades.
            return;
        }

        // Ripple: the front spreads out and slows down gently (quadratic decelerate), reaching the farthest corner at
        // about 80% of the run, so the waves stay on screen long enough to be seen.
        float far = (float) Math.max(Math.max(Math.hypot(cx, cy), Math.hypot(w - cx, cy)),
                Math.max(Math.hypot(cx, h - cy), Math.hypot(w - cx, h - cy)));
        float ease = 1f - (1f - t) * (1f - t);
        float front = ease * far * 1.12f;
        float unit = h / 1080f;
        float wave = 120f * unit;                         // wavelength
        float edge = 160f * unit;                         // soft width of the reveal
        float amp = 26f * unit * (1f - smooth(0f, 1f, t)) // waves calm down as the ripple spreads
                * smooth(0f, 0.06f, t);                   // and grow in over the first frames

        float bw = to.getWidth(), bh = to.getHeight();
        float s = Math.max(w / bw, h / bh);
        float dx = (w - bw * s) * 0.5f, dy = (h - bh * s) * 0.5f;
        int i = 0, c = 0;
        for (int y = 0; y <= MESH_H; y++) {
            float by = bh * y / MESH_H;
            for (int x = 0; x <= MESH_W; x++) {
                float bx = bw * x / MESH_W;
                float vx = bx * s + dx, vy = by * s + dy;     // where this grid point sits on screen
                float rx = vx - cx, ry = vy - cy;
                float r = (float) Math.sqrt(rx * rx + ry * ry);
                float d = r - front;                          // < 0 inside the ring
                float shift = 0f;
                if (amp > 0.01f && r > 1f) {
                    // A few waves trailing the front, fading with distance from it.
                    shift = amp * (float) Math.sin(d / wave * 6.2832f) * (float) Math.exp(-Math.abs(d) / (wave * 1.2f));
                }
                float k = r > 1f ? shift / r : 0f;
                // Mesh grid edges stay put, so the picture never pulls away from the screen edge.
                boolean border = x == 0 || y == 0 || x == MESH_W || y == MESH_H;
                verts[i++] = border ? bx : bx + rx * k / s;
                verts[i++] = border ? by : by + ry * k / s;
                int a = Math.round(255 * smooth(edge * 0.5f, -edge * 0.5f, d));
                colors[c++] = (a << 24) | 0x00FFFFFF;
            }
        }
        paint.setAlpha(255);
        canvas.save();
        canvas.translate(dx, dy);
        canvas.scale(s, s);
        canvas.drawBitmapMesh(to, MESH_W, MESH_H, verts, 0, colors, 0, paint);
        canvas.restore();

        // Light on the crests: two thin rings that fade as the ripple spreads.
        float glow = 1f - smooth(0.1f, 0.85f, t);
        if (glow > 0.01f) {
            ring.setStrokeWidth(3f * unit);
            ring.setAlpha(Math.round(70 * glow));
            canvas.drawCircle(cx, cy, Math.max(0f, front - wave * 0.25f), ring);
            ring.setStrokeWidth(2f * unit);
            ring.setAlpha(Math.round(35 * glow));
            canvas.drawCircle(cx, cy, Math.max(0f, front - wave * 1.25f), ring);
        }
    }

    /** The picture as the ImageView's CENTER_CROP draws it. */
    private void drawCropped(Canvas canvas, Bitmap b, int w, int h) {
        float s = Math.max(w / (float) b.getWidth(), h / (float) b.getHeight());
        float dx = (w - b.getWidth() * s) * 0.5f, dy = (h - b.getHeight() * s) * 0.5f;
        canvas.save();
        canvas.translate(dx, dy);
        canvas.scale(s, s);
        canvas.drawBitmap(b, 0, 0, paint);
        canvas.restore();
    }
}
