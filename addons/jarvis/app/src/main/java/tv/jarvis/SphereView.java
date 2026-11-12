package tv.jarvis;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.View;

/**
 * The glossy sphere and a thin waveform under it. It breathes softly when idle and swells with the voice level
 * while listening. Animates at about 30 fps only while it is running and on screen; stop() freezes it.
 */
public class SphereView extends View {

    private final Paint body = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint gloss = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint halo = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint wave = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private boolean running;
    private float level;        // 0..1, smoothed
    private float target;

    public SphereView(Context c) {
        super(c);
        wave.setStyle(Paint.Style.STROKE);
        wave.setStrokeCap(Paint.Cap.ROUND);
    }

    /** RMS dB from the recognizer (about -2..10). */
    public void setLevel(float rmsDb) {
        target = Math.max(0f, Math.min(1f, (rmsDb + 2f) / 12f));
    }

    public void start() {
        running = true;
        invalidate();
    }

    public void stop() {
        running = false;
        target = 0;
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
        level += (target - level) * 0.25f;
        target *= 0.92f;
        float breathe = 0.5f + 0.5f * (float) Math.sin(t * 1.6f);
        float r = Math.min(w, h * 0.78f) * 0.36f * (1f + 0.04f * breathe + 0.16f * level);
        float cx = w / 2, cy = h * 0.42f;

        // Soft halo, brighter with the voice.
        int haloAlpha = Math.min(255, 70 + (int) (120 * level));
        halo.setShader(new RadialGradient(cx, cy, r * 1.9f, new int[] {(haloAlpha << 24) | 0x6E8CFF, 0x00586CFF},
                null, Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, r * 1.9f, halo);
        // Body: periwinkle to violet, lit from the upper left.
        body.setShader(new RadialGradient(cx - r * 0.35f, cy - r * 0.4f, r * 1.5f,
                new int[] {0xFFB9C8FF, 0xFF6F8BFF, 0xFF4B2FB8, 0xFF140A3A}, new float[] {0f, 0.3f, 0.7f, 1f},
                Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, r, body);
        // Rim light at the bottom right and a glossy highlight at the top left: the 3D look.
        gloss.setShader(new RadialGradient(cx + r * 0.45f, cy + r * 0.55f, r * 0.7f, 0x5599E0FF, 0x0099E0FF,
                Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, r, gloss);
        gloss.setShader(new LinearGradient(cx, cy - r, cx, cy - r * 0.2f, 0xCCFFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
        c.drawOval(cx - r * 0.62f, cy - r * 0.92f, cx + r * 0.38f, cy - r * 0.22f, gloss);

        // Thin waveform under the sphere.
        float y0 = h * 0.9f, amp = h * (0.012f + 0.06f * level), x0 = w * 0.1f, x1 = w * 0.9f;
        path.reset();
        for (float x = x0; x <= x1; x += 4) {
            float u = (x - x0) / (x1 - x0);
            float env = (float) Math.sin(Math.PI * u);
            float y = y0 + env * amp * (float) (Math.sin(u * 18 + t * 6) * 0.7 + Math.sin(u * 7 - t * 3.3) * 0.3);
            if (x == x0) path.moveTo(x, y); else path.lineTo(x, y);
        }
        wave.setStrokeWidth(Math.max(2f, h * 0.006f));
        wave.setShader(new LinearGradient(x0, 0, x1, 0, new int[] {0x006F8BFF, 0xFFB9C8FF, 0x006F8BFF}, null,
                Shader.TileMode.CLAMP));
        c.drawPath(path, wave);

        if (running && isShown()) postInvalidateDelayed(33);
    }
}
