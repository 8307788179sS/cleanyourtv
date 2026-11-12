package com.gathin.tvhome;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.view.View;

/**
 * my-tv fork: the face of the Jarvis card in the top-right glass slot - "JARVIS" in small caps, a big "Just ask.",
 * a thin moving waveform and a glossy sphere that softly pulses. About 15 frames a second while running; the
 * activity stops it whenever Home or the card is not on screen.
 */
public class JarvisCardView extends View {

    private final Paint small = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint big = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint wave = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sphere = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final float dp;
    private boolean running;

    public JarvisCardView(Context c) {
        super(c);
        dp = c.getResources().getDisplayMetrics().density;
        Typeface font = UiFont.get(c, R.string.font_medium);
        small.setTypeface(font);
        small.setTextSize(13 * dp);
        small.setLetterSpacing(0.3f);
        small.setColor(0xB3FFFFFF);
        big.setTypeface(font);
        big.setTextSize(30 * dp);
        big.setColor(0xFFFFFFFF);
        wave.setStyle(Paint.Style.STROKE);
        wave.setStrokeWidth(2 * dp);
        wave.setStrokeCap(Paint.Cap.ROUND);
    }

    public void start() {
        if (running) return;
        running = true;
        invalidate();
    }

    public void stop() {
        running = false;
    }

    /** Narrow cards (the For You row) get smaller words and sphere so they never overlap. */
    private float scale = 1f;

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        scale = Math.max(0.6f, Math.min(1f, w / (400 * dp)));
        big.setTextSize(30 * dp * scale);
        small.setTextSize(13 * dp * Math.max(0.85f, scale));
    }

    @Override
    protected void onDetachedFromWindow() {
        running = false;
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        float t = SystemClock.uptimeMillis() / 1000f;
        float x = 22 * dp;
        c.drawText("JARVIS", x, 30 * dp, small);
        c.drawText("Just ask.", x, (36 + 30 * scale) * dp, big);

        // Thin waveform under the words.
        float x1 = w - (40 + 70 * scale) * dp, y0 = h - 22 * dp, amp = 5 * dp;
        path.reset();
        for (float px = x; px <= x1; px += 3 * dp) {
            float u = (px - x) / (x1 - x);
            float env = (float) Math.sin(Math.PI * u);
            float y = y0 + env * amp * (float) (Math.sin(u * 16 + t * 4) * 0.7 + Math.sin(u * 6 - t * 2.2) * 0.3);
            if (px == x) path.moveTo(px, y); else path.lineTo(px, y);
        }
        wave.setShader(new LinearGradient(x, 0, x1, 0, new int[] {0x006F8BFF, 0xFFB9C8FF, 0x006F8BFF}, null,
                Shader.TileMode.CLAMP));
        c.drawPath(path, wave);

        // Glossy sphere on the right, softly pulsing.
        float pulse = 0.5f + 0.5f * (float) Math.sin(t * 2.0f);
        float r = 34 * dp * scale * (1f + 0.05f * pulse);
        float cx = w - (30 + 34 * scale) * dp, cy = h * (scale < 1f ? 0.62f : 0.5f);
        sphere.setShader(new RadialGradient(cx, cy, r * 1.8f, (((int) (60 + 50 * pulse)) << 24) | 0x6E8CFF, 0x006E8CFF,
                Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, r * 1.8f, sphere);
        sphere.setShader(new RadialGradient(cx - r * 0.35f, cy - r * 0.4f, r * 1.5f,
                new int[] {0xFFB9C8FF, 0xFF6F8BFF, 0xFF4B2FB8, 0xFF140A3A}, new float[] {0f, 0.3f, 0.7f, 1f},
                Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, r, sphere);
        sphere.setShader(new LinearGradient(cx, cy - r, cx, cy - r * 0.2f, 0xCCFFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
        c.drawOval(cx - r * 0.62f, cy - r * 0.92f, cx + r * 0.38f, cy - r * 0.22f, sphere);

        if (running && isShown()) postInvalidateDelayed(66);   // ~15 fps: a slow pulse needs no more
    }
}
