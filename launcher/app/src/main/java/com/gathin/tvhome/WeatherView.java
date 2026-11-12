package com.gathin.tvhome;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;

import java.util.Random;

/**
 * my-tv fork: a light weather layer over the wallpaper - rain, drizzle, a storm's flash, snow, drifting
 * clouds, haze bands, a slow sun glow or twinkling stars - following {@link WeatherClient}. Everything is
 * drawn from a few small pre-made bitmaps and plain lines, capped at 30 frames a second and stopped while
 * Home is not on screen, so a 2 GB Realtek TV keeps its frame times. No blur, no video.
 */
public class WeatherView extends View {

    private static final long FRAME_MS = 33;   // ~30 fps is plenty for weather

    private WeatherClient.Kind kind;
    private boolean day = true;
    private float windSlant;                   // px of sideways travel per px of fall
    private boolean running;
    private boolean staticOnly;                // reduced motion: one still frame

    private long lastNanos;
    private final Random rnd = new Random();

    // Particles: x, y, speed, size, phase
    private float[] px = new float[0], py = new float[0], ps = new float[0], pz = new float[0], pp = new float[0];
    private float[] cx = new float[0], cy = new float[0], cs = new float[0], cw = new float[0];

    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bmp = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint flash = new Paint();
    private final Paint haze = new Paint();
    private final Rect src = new Rect();
    private final RectF dst = new RectF();
    private Bitmap glow;    // soft white disc, tinted per use by alpha
    private Bitmap cloud;   // one soft puffy cloud
    private Bitmap sunGlow; // warm golden disc for the sun
    private Bitmap rays;    // soft sunbeams fanning out from the centre

    private long nextFlash;
    private float flashLevel;

    public WeatherView(Context c) {
        this(c, null);
    }

    public WeatherView(Context c, AttributeSet a) {
        super(c, a);
        line.setStrokeCap(Paint.Cap.ROUND);
        line.setColor(Color.WHITE);
        dot.setColor(Color.WHITE);
        flash.setColor(Color.WHITE);
        setWillNotDraw(false);
    }

    /** Shows this weather; null hides the layer. */
    public void setWeather(WeatherClient.Kind kind, boolean day, float windKmh, boolean reducedMotion) {
        boolean changed = kind != this.kind || day != this.day;
        this.kind = kind;
        this.day = day;
        this.staticOnly = reducedMotion;
        this.windSlant = Math.max(-0.35f, Math.min(0.35f, windKmh / 80f));
        setVisibility(kind == null ? GONE : VISIBLE);
        if (changed && getWidth() > 0) seed();
        invalidate();
    }

    public void start() {
        running = true;
        lastNanos = 0;
        removeCallbacks(nextFrame);
        invalidate();
    }

    public void stop() {
        removeCallbacks(nextFrame);
        running = false;
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        if (w > 0 && h > 0) seed();
    }

    private void makeBitmaps() {
        if (glow == null) {
            glow = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888);
            Canvas g = new Canvas(glow);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setShader(new RadialGradient(64, 64, 64,
                    new int[]{0xFFFFFFFF, 0x88FFFFFF, 0x22FFFFFF, 0x00FFFFFF},
                    new float[]{0f, 0.25f, 0.6f, 1f}, Shader.TileMode.CLAMP));
            g.drawCircle(64, 64, 64, p);
        }
        if (sunGlow == null) {
            sunGlow = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setShader(new RadialGradient(64, 64, 64,
                    new int[]{0xFFFFF4D6, 0xCCFFC860, 0x55FF9A30, 0x00FF8020},
                    new float[]{0f, 0.18f, 0.5f, 1f}, Shader.TileMode.CLAMP));
            new Canvas(sunGlow).drawCircle(64, 64, 64, p);
        }
        if (rays == null) {
            // Drawn small and scaled up a lot: the bilinear stretch softens the beams' edges for free.
            rays = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888);
            Canvas g = new Canvas(rays);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setShader(new RadialGradient(128, 128, 128,
                    new int[]{0xAAFFE0A0, 0x55FFC060, 0x00FFB040}, new float[]{0.05f, 0.45f, 1f},
                    Shader.TileMode.CLAMP));
            android.graphics.Path wedge = new android.graphics.Path();
            Random rr = new Random(7);
            for (int i = 0; i < 14; i++) {
                double a = Math.PI * 2 * i / 14 + rr.nextFloat() * 0.15;
                double half = 0.035 + rr.nextFloat() * 0.05;
                wedge.reset();
                wedge.moveTo(128, 128);
                wedge.lineTo(128 + 128 * (float) Math.cos(a - half), 128 + 128 * (float) Math.sin(a - half));
                wedge.lineTo(128 + 128 * (float) Math.cos(a + half), 128 + 128 * (float) Math.sin(a + half));
                wedge.close();
                g.drawPath(wedge, p);
            }
        }
        if (cloud == null) {
            cloud = Bitmap.createBitmap(320, 140, Bitmap.Config.ARGB_8888);
            Canvas g = new Canvas(cloud);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            float[][] puffs = {{70, 90, 60}, {130, 70, 70}, {200, 80, 62}, {255, 95, 48}, {160, 100, 60}};
            for (float[] f : puffs) {
                p.setShader(new RadialGradient(f[0], f[1], f[2],
                        new int[]{0x66FFFFFF, 0x33FFFFFF, 0x00FFFFFF}, new float[]{0f, 0.55f, 1f},
                        Shader.TileMode.CLAMP));
                g.drawCircle(f[0], f[1], f[2], p);
            }
        }
    }

    private void seed() {
        makeBitmaps();
        int w = getWidth(), h = getHeight();
        if (w == 0 || kind == null) return;
        int n;
        switch (kind) {
            case RAIN: n = 110; break;
            case THUNDER: n = 140; break;
            case DRIZZLE: n = 55; break;
            case SNOW: n = 80; break;
            case CLEAR: case PARTLY: n = day ? 18 : 70; break;   // motes by day, stars at night
            default: n = day ? 0 : 30;
        }
        px = new float[n]; py = new float[n]; ps = new float[n]; pz = new float[n]; pp = new float[n];
        for (int i = 0; i < n; i++) {
            px[i] = rnd.nextFloat() * w;
            py[i] = rnd.nextFloat() * h;
            pz[i] = 0.4f + rnd.nextFloat() * 0.6f;          // depth: size, speed, brightness
            pp[i] = rnd.nextFloat() * 6.283f;
            if (kind == WeatherClient.Kind.RAIN || kind == WeatherClient.Kind.THUNDER) ps[i] = (900 + 600 * pz[i]) * h / 1080f;
            else if (kind == WeatherClient.Kind.DRIZZLE) ps[i] = (500 + 300 * pz[i]) * h / 1080f;
            else if (kind == WeatherClient.Kind.SNOW) ps[i] = (40 + 70 * pz[i]) * h / 1080f;
            else if (!day) py[i] = rnd.nextFloat() * h * 0.6f;   // stars stay in the sky
            else ps[i] = (6 + 10 * pz[i]) * h / 1080f;         // floating light motes
        }
        int clouds;
        switch (kind) {
            case PARTLY: clouds = 3; break;
            case CLOUDY: case DRIZZLE: case RAIN: case THUNDER: clouds = 5; break;
            case FOG: clouds = 4; break;
            default: clouds = 0;
        }
        cx = new float[clouds]; cy = new float[clouds]; cs = new float[clouds]; cw = new float[clouds];
        for (int i = 0; i < clouds; i++) {
            cw[i] = w * (0.35f + rnd.nextFloat() * 0.3f);
            cx[i] = rnd.nextFloat() * (w + cw[i]) - cw[i];
            cy[i] = h * (0.02f + rnd.nextFloat() * 0.3f);
            cs[i] = (8 + rnd.nextFloat() * 14) * w / 1920f;   // px per second
        }
        nextFlash = SystemClock.uptimeMillis() + 4000 + rnd.nextInt(8000);
    }

    @Override
    protected void onDraw(Canvas c) {
        if (kind == null) return;
        long now = SystemClock.uptimeMillis();
        long nanos = System.nanoTime();
        float dt = lastNanos == 0 || staticOnly ? 0f : Math.min(0.1f, (nanos - lastNanos) / 1e9f);
        lastNanos = nanos;
        int w = getWidth(), h = getHeight();
        float t = now / 1000f;

        // Sky light: sun glow by day, nothing extra at night (the stars carry it).
        if (day && (kind == WeatherClient.Kind.CLEAR || kind == WeatherClient.Kind.PARTLY)) {
            // A warm sun in the top right: slow-turning beams, a breathing golden halo and a bright core.
            float sx = w * 0.80f, sy = -h * 0.06f;
            float pulse = 0.9f + 0.1f * (float) Math.sin(t * 0.8f);
            float sunny = kind == WeatherClient.Kind.CLEAR ? 1f : 0.7f;
            c.save();
            c.rotate(staticOnly ? 12f : (t * 1.5f) % 360f, sx, sy);
            drawBitmapAt(c, rays, sx, sy, h * 1.05f, 0.55f * sunny);
            c.restore();
            drawBitmapAt(c, sunGlow, sx, sy, h * 0.80f * pulse, 0.60f * sunny);
            drawBitmapAt(c, sunGlow, sx, sy, h * 0.28f, 0.85f * sunny);
        }

        // Clouds drift right and wrap.
        int cloudAlpha = kind == WeatherClient.Kind.PARTLY ? 150 : kind == WeatherClient.Kind.FOG ? 110 : 190;
        if (!day) cloudAlpha = cloudAlpha * 2 / 3;
        bmp.setAlpha(cloudAlpha);
        src.set(0, 0, cloud.getWidth(), cloud.getHeight());
        for (int i = 0; i < cx.length; i++) {
            cx[i] += cs[i] * dt;
            if (cx[i] > w) cx[i] = -cw[i];
            float ch = cw[i] * 140f / 320f;
            dst.set(cx[i], cy[i], cx[i] + cw[i], cy[i] + ch);
            c.drawBitmap(cloud, src, dst, bmp);
        }

        // Haze / fog bands: slow, wide, low.
        if (kind == WeatherClient.Kind.FOG || kind == WeatherClient.Kind.CLOUDY) {
            for (int b = 0; b < 3; b++) {
                float y = h * (0.35f + 0.18f * b) + 18 * (float) Math.sin(t * 0.15f + b);
                int a = kind == WeatherClient.Kind.FOG ? 78 : 24;
                haze.setShader(new LinearGradient(0, y - h * 0.12f, 0, y + h * 0.12f,
                        new int[]{0x00FFFFFF, Color.argb(a, 255, 255, 255), 0x00FFFFFF}, null, Shader.TileMode.CLAMP));
                c.drawRect(0, y - h * 0.12f, w, y + h * 0.12f, haze);
            }
        }

        // Particles.
        switch (kind) {
            case RAIN: case THUNDER: case DRIZZLE: {
                boolean light = kind == WeatherClient.Kind.DRIZZLE;
                line.setStrokeWidth((light ? 1.5f : 2f) * h / 1080f);
                for (int i = 0; i < px.length; i++) {
                    py[i] += ps[i] * dt;
                    px[i] += ps[i] * dt * windSlant;
                    if (py[i] > h) { py[i] = -40; px[i] = rnd.nextFloat() * w; }
                    if (px[i] > w) px[i] -= w; else if (px[i] < 0) px[i] += w;
                    float len = (light ? 12 : 26) * pz[i] * h / 1080f;
                    line.setAlpha((int) ((light ? 70 : 95) * pz[i]));
                    c.drawLine(px[i], py[i], px[i] - len * windSlant, py[i] - len, line);
                }
                break;
            }
            case SNOW:
                for (int i = 0; i < px.length; i++) {
                    py[i] += ps[i] * dt;
                    px[i] += (float) Math.sin(t * 0.9f + pp[i]) * 18 * dt;
                    if (py[i] > h) { py[i] = -10; px[i] = rnd.nextFloat() * w; }
                    dot.setAlpha((int) (200 * pz[i]));
                    c.drawCircle(px[i], py[i], (1.5f + 3f * pz[i]) * h / 1080f, dot);
                }
                break;
            default:
                if (!day) {   // stars twinkle
                    for (int i = 0; i < px.length; i++) {
                        float tw = 0.55f + 0.45f * (float) Math.sin(t * (0.6f + pz[i]) + pp[i]);
                        dot.setAlpha((int) (210 * pz[i] * tw));
                        c.drawCircle(px[i], py[i], (0.8f + 1.4f * pz[i]) * h / 1080f, dot);
                    }
                } else {      // warm light motes rising slowly
                    for (int i = 0; i < px.length; i++) {
                        py[i] -= ps[i] * dt;
                        px[i] += (float) Math.sin(t * 0.3f + pp[i]) * 6 * dt;
                        if (py[i] < -20) { py[i] = h + 20; px[i] = rnd.nextFloat() * w; }
                        drawGlow(c, px[i], py[i], (10 + 16 * pz[i]) * h / 1080f, 0.10f * pz[i]);
                    }
                }
        }

        // Lightning: one soft flash now and then, never a strobe.
        if (kind == WeatherClient.Kind.THUNDER && !staticOnly) {
            if (now >= nextFlash) {
                flashLevel = 0.22f;
                nextFlash = now + 7000 + rnd.nextInt(12000);
            }
            if (flashLevel > 0.005f) {
                flash.setAlpha((int) (255 * flashLevel));
                c.drawRect(0, 0, w, h, flash);
                flashLevel *= (float) Math.pow(0.02, dt);   // gone in ~0.4 s
            }
        }

        if (running && !staticOnly) {
            // Fixed cadence from this frame's start: falling particles at ~30 fps, slow skies at ~15 fps.
            // Only one redraw is ever pending, so redraws the parent asks for do not add frames of our own.
            boolean fast = kind == WeatherClient.Kind.RAIN || kind == WeatherClient.Kind.THUNDER
                    || kind == WeatherClient.Kind.DRIZZLE || kind == WeatherClient.Kind.SNOW;
            long frame = fast ? FRAME_MS : FRAME_MS * 2;
            removeCallbacks(nextFrame);
            postDelayed(nextFrame, Math.max(1, frame - (SystemClock.uptimeMillis() - now)));
        }
    }

    private final Runnable nextFrame = this::invalidate;

    private void drawBitmapAt(Canvas c, Bitmap b, float x, float y, float r, float alpha) {
        bmp.setAlpha((int) (255 * Math.max(0f, Math.min(1f, alpha))));
        src.set(0, 0, b.getWidth(), b.getHeight());
        dst.set(x - r, y - r, x + r, y + r);
        c.drawBitmap(b, src, dst, bmp);
    }

    private void drawGlow(Canvas c, float x, float y, float r, float alpha) {
        bmp.setAlpha((int) (255 * Math.max(0f, Math.min(1f, alpha))));
        src.set(0, 0, glow.getWidth(), glow.getHeight());
        dst.set(x - r, y - r, x + r, y + r);
        c.drawBitmap(glow, src, dst, bmp);
    }
}
