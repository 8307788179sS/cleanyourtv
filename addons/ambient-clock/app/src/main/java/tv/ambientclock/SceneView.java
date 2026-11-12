package tv.ambientclock;

import android.content.Context;
import android.database.Cursor;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.SystemClock;
import android.view.View;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * The whole screensaver, drawn in code: sky, stars, sun or moon, a mountain, the big clock, hills and pines in
 * front of its lower half, the greeting, two glass pills and the renewals panel. Redrawn about once a second;
 * a short fade when the minute changes and a slow drift of the layout every few minutes against burn-in.
 * No bitmaps beyond the font, no video.
 */
public class SceneView extends View {

    /** Where expiry rows come from, first that answers: the my-tv launcher, then a Subscriptions add-on. */
    private static final Uri[] RENEWALS = {
            Uri.parse("content://com.gathin.tvhome.renewals/subscriptions"),
            Uri.parse("content://tv.subscriptions.addon.data/subscriptions")};
    private static final long DRIFT_EVERY_MS = 3 * 60 * 1000L;
    private static final long DRIFT_MS = 8000;
    private static final long FADE_MS = 900;

    private final Prefs prefs;
    private final ZoneId zone = ZoneId.systemDefault();
    private final Typeface outfit;
    private String forced;                 // "day", "night", "dawn", "dusk" or null for the real time
    private boolean running;

    // Paints
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint clockPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    /** One paint per font weight, built once: setFontVariationSettings rebuilds the typeface (~10 ms on a TV). */
    private final android.util.SparseArray<Paint> weights = new android.util.SparseArray<>();
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF rect = new RectF();

    // Geometry built on size change
    private float s;                       // scale: 1 at 1080p height
    private Path mountain, mountainShade, hillFar, hillMid, hillNear, pines;
    private float[] starX, starY, starR, starPhase;

    // State
    private String shownTime = "";
    private String previousTime = "";
    private long fadeStart;
    private float driftX, driftY, driftFromX, driftFromY, driftToX, driftToY;
    private long driftStart, lastDrift;
    private final Random rnd = new Random();
    private List<Object[]> renewals = new ArrayList<>();
    private long renewalsAt;
    private int[] riseSet;
    private LocalDate riseSetDay;

    public SceneView(Context ctx) {
        super(ctx);
        prefs = new Prefs(ctx);
        outfit = ctx.getResources().getFont(R.font.outfit);
        clockPaint.setTypeface(outfit);
        clockPaint.setFontVariationSettings("'wght' 250");
        clockPaint.setColor(Color.WHITE);
        text.setTypeface(outfit);
    }

    /** Freeze the sky at "day", "night", "dawn" or "dusk"; null follows the real time. */
    public void force(String mode) {
        forced = mode;
        invalidate();
    }

    public void start() {
        running = true;
        lastDrift = SystemClock.uptimeMillis();
        loadRenewals();
        Weather.refreshIfStale(prefs, this::invalidate);
        invalidate();
    }

    public void stop() {
        running = false;
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        s = h / 1080f;
        build(w, h);
    }

    private void build(int w, int h) {
        Random r = new Random(11);   // the same landscape every time
        float margin = 40 * s;       // the land reaches past the edges so the drift never shows a gap

        mountain = new Path();
        mountain.moveTo(w * 0.40f, h * 0.70f);
        mountain.lineTo(w * 0.56f, h * 0.47f);
        mountain.lineTo(w * 0.60f, h * 0.50f);
        mountain.lineTo(w * 0.70f, h * 0.33f);
        mountain.lineTo(w * 0.80f, h * 0.49f);
        mountain.lineTo(w * 0.86f, h * 0.45f);
        mountain.lineTo(w + margin, h * 0.62f);
        mountain.lineTo(w + margin, h * 0.75f);
        mountain.close();
        mountainShade = new Path();          // the shaded east faces
        mountainShade.moveTo(w * 0.70f, h * 0.33f);
        mountainShade.lineTo(w * 0.80f, h * 0.49f);
        mountainShade.lineTo(w * 0.86f, h * 0.45f);
        mountainShade.lineTo(w + margin, h * 0.62f);
        mountainShade.lineTo(w + margin, h * 0.75f);
        mountainShade.lineTo(w * 0.72f, h * 0.70f);
        mountainShade.close();

        hillFar = hill(w, h, margin, 0.64f, 0.035f, 1.3f, 0.4f);
        hillMid = hill(w, h, margin, 0.72f, 0.030f, 2.1f, 1.7f);
        hillNear = hill(w, h, margin, 0.82f, 0.040f, 1.6f, 3.1f);

        pines = new Path();
        for (int i = 0; i < 26; i++) {
            float x = -margin + r.nextFloat() * (w + 2 * margin);
            boolean near = i % 3 == 0;
            float base = near ? hillY(w, h, x, 0.82f, 0.040f, 1.6f, 3.1f) : hillY(w, h, x, 0.72f, 0.030f, 2.1f, 1.7f);
            float th = (near ? 120 : 70) * s * (0.7f + r.nextFloat() * 0.6f);
            pine(pines, x, base + 6 * s, th);
        }

        int n = 110;
        starX = new float[n]; starY = new float[n]; starR = new float[n]; starPhase = new float[n];
        for (int i = 0; i < n; i++) {
            starX[i] = r.nextFloat() * w;
            starY[i] = r.nextFloat() * h * 0.58f;
            starR[i] = (0.9f + r.nextFloat() * 1.6f) * s;
            starPhase[i] = r.nextFloat() * 6.283f;
        }
    }

    private Path hill(int w, int h, float margin, float base, float amp, float f1, float ph) {
        Path p = new Path();
        p.moveTo(-margin, h + margin);
        for (float x = -margin; x <= w + margin; x += 16 * s) p.lineTo(x, hillY(w, h, x, base, amp, f1, ph));
        p.lineTo(w + margin, h + margin);
        p.close();
        return p;
    }

    private static float hillY(int w, int h, float x, float base, float amp, float f1, float ph) {
        double u = x / (double) w * Math.PI * 2;
        return (float) (h * (base - amp * Math.sin(u * f1 + ph) - amp * 0.45 * Math.sin(u * f1 * 2.3 + ph * 1.7)));
    }

    private void pine(Path p, float x, float base, float height) {
        float wd = height * 0.42f;
        for (int t = 0; t < 3; t++) {        // three stacked tiers
            float top = base - height + t * height * 0.24f;
            float bottom = top + height * 0.46f;
            float half = wd * (0.55f + t * 0.22f) / 2;
            p.moveTo(x, top);
            p.lineTo(x + half, bottom);
            p.lineTo(x - half, bottom);
            p.close();
        }
        p.addRect(x - height * 0.03f, base - height * 0.18f, x + height * 0.03f, base, Path.Direction.CW);
    }

    // ---- drawing --------------------------------------------------------------------------------

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        if (w == 0) return;
        long up = SystemClock.uptimeMillis();
        ZonedDateTime now = ZonedDateTime.now(zone);

        // Sun times for today (default 6:30 / 18:00 without a place).
        if (riseSetDay == null || !riseSetDay.equals(now.toLocalDate())) {
            riseSetDay = now.toLocalDate();
            riseSet = prefs.hasPlace() ? Sky.riseAndSet(riseSetDay, prefs.lat(), prefs.lon(), zone) : null;
        }
        int rise = riseSet != null ? riseSet[0] : 390, set = riseSet != null ? riseSet[1] : 1080;
        double minute = forced != null ? Sky.previewMinute(forced, rise, set) : Sky.minuteOfDay(now);
        Sky.Palette pal = Sky.palette(minute, rise, set);
        float t = up / 1000f;

        // Drift: a new small offset every few minutes, eased over a few seconds.
        if (up - lastDrift > DRIFT_EVERY_MS) {
            lastDrift = up;
            driftStart = up;
            driftFromX = driftX; driftFromY = driftY;
            driftToX = (rnd.nextFloat() * 2 - 1) * 24 * s;
            driftToY = (rnd.nextFloat() * 2 - 1) * 14 * s;
        }
        boolean drifting = up - driftStart < DRIFT_MS;
        float dk = drifting ? ease((up - driftStart) / (float) DRIFT_MS) : 1f;
        driftX = driftFromX + (driftToX - driftFromX) * dk;
        driftY = driftFromY + (driftToY - driftFromY) * dk;

        // Sky. (A shader still takes the paint's alpha, so make the paint opaque first.)
        fill.setColor(Color.BLACK);
        fill.setShader(new LinearGradient(0, 0, 0, h * 0.75f, pal.skyTop, pal.skyBottom, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, fill);
        fill.setShader(null);
        if (pal.sunGlow > 0.02f) {   // warm band along the horizon at dawn and dusk
            fill.setColor(Color.BLACK);
            fill.setShader(new LinearGradient(0, h * 0.40f, 0, h * 0.72f, 0x00FFA060,
                    Color.argb((int) (110 * pal.sunGlow), 255, 150, 90), Shader.TileMode.CLAMP));
            c.drawRect(0, h * 0.40f, w, h * 0.72f, fill);
            fill.setShader(null);
        }

        c.save();
        c.translate(driftX, driftY);

        // Stars.
        if (pal.stars > 0.01f) {
            fill.setColor(Color.WHITE);
            for (int i = 0; i < starX.length; i++) {
                float tw = 0.55f + 0.45f * (float) Math.sin(t * (0.5f + (i % 5) * 0.17f) + starPhase[i]);
                fill.setAlpha((int) (230 * pal.stars * tw));
                c.drawCircle(starX[i], starY[i], starR[i], fill);
            }
            fill.setAlpha(255);
        }

        float horizon = h * 0.66f;
        // Sun.
        double sp = Sky.sunProgress(minute, rise, set);
        if (sp > -0.02 && sp < 1.02) {
            float sx = (float) (w * (0.10 + 0.80 * sp));
            float sy = (float) (horizon - Sky.arcHeight(sp) * h * 0.52);
            float r = 46 * s;
            glow.setShader(new RadialGradient(sx, sy, r * 4, 0x66FFE6A8, 0x00FFE6A8, Shader.TileMode.CLAMP));
            c.drawCircle(sx, sy, r * 4, glow);
            glow.setShader(null);
            fill.setColor(0xFFFFF4D6);
            c.drawCircle(sx, sy, r, fill);
        }
        // Moon, with its real phase.
        long epoch = now.toEpochSecond();
        double phase = Sky.moonPhase(epoch);
        double mp = forced != null && forced.equals("night") ? 0.35 : Sky.moonProgress(minute, rise, set, phase);
        if (mp > 0 && mp < 1 && pal.stars > 0.15f) {
            float mx = (float) (w * (0.10 + 0.80 * mp));
            float my = (float) (horizon - Sky.arcHeight(mp) * h * 0.50);
            drawMoon(c, mx, my, 34 * s, phase, pal.stars);
        }

        // Mountain behind the clock.
        fill.setColor(pal.mountain);
        c.drawPath(mountain, fill);
        fill.setColor(darker(pal.mountain, 0.82f));
        c.drawPath(mountainShade, fill);

        // The big clock, behind the hills.
        String time = timeText(forced != null ? now.withHour((int) (minute / 60) % 24).withMinute((int) minute % 60) : now);
        if (!time.equals(shownTime)) {
            previousTime = shownTime;
            shownTime = time;
            fadeStart = up;
        }
        float clockSize = h * 0.40f;
        clockPaint.setTextSize(clockSize);
        float cx = w * 0.065f, cy = h * 0.695f;   // the hills cover roughly the lowest fifth of the digits
        float fk = Math.min(1f, (up - fadeStart) / (float) FADE_MS);
        boolean fading = fk < 1f && !previousTime.isEmpty();
        if (fading) {
            clockPaint.setAlpha((int) (245 * (1 - fk)));
            c.drawText(previousTime, cx, cy - 10 * s * fk, clockPaint);
            clockPaint.setAlpha((int) (245 * fk));
            c.drawText(shownTime, cx, cy + 10 * s * (1 - fk), clockPaint);
        } else {
            clockPaint.setAlpha(245);
            c.drawText(shownTime, cx, cy, clockPaint);
        }

        // Hills and pines in front of the lower digits.
        fill.setColor(pal.hillFar);
        c.drawPath(hillFar, fill);
        fill.setColor(pal.hillMid);
        c.drawPath(hillMid, fill);
        fill.setColor(pal.pine);
        c.drawPath(pines, fill);
        fill.setColor(pal.hillNear);
        c.drawPath(hillNear, fill);

        // Greeting and date.
        float left = w * 0.065f;
        text = weight(300);
        text.setTextSize(36 * s);
        text.setColor(0xE6FFFFFF);
        c.drawText(greeting(forced != null ? (int) (minute / 60) : now.getHour()), left, h * 0.105f, text);
        text = weight(600);
        text.setTextSize(40 * s);
        text.setColor(Color.WHITE);
        c.drawText(now.format(DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.ENGLISH)), left, h * 0.165f, text);

        // Pills.
        float pillY = h * 0.885f;
        float x = left;
        if (prefs.hasWeather() && !prefs.city().isEmpty()) {
            x = pill(c, x, pillY, prefs.city().toUpperCase(Locale.ROOT),
                    prefs.temp() + "° " + Weather.words(prefs.code())) + 14 * s;
        }
        if (riseSet != null) {
            boolean beforeRise = minute < rise;
            boolean afterSet = minute > set;
            String label = beforeRise || afterSet ? "SUNRISE" : "SUNSET";
            int m = beforeRise || afterSet ? rise : set;
            pill(c, x, pillY, label, clock12(m));
        }

        // Renewals.
        if (prefs.showRenewals() && !renewals.isEmpty()) drawRenewals(c, w, h);

        c.restore();

        if (running || forced != null) {
            boolean busy = fading || drifting;
            postInvalidateDelayed(busy ? 50 : 1000 - (System.currentTimeMillis() % 1000));
            if (up - renewalsAt > 10 * 60 * 1000L) loadRenewals();
            if (!busy && now.getSecond() == 0) Weather.refreshIfStale(prefs, this::invalidate);
        }
    }

    private void drawMoon(Canvas c, float x, float y, float r, double phase, float alpha) {
        glow.setShader(new RadialGradient(x, y, r * 3.2f, Color.argb((int) (70 * alpha), 200, 215, 255), 0,
                Shader.TileMode.CLAMP));
        c.drawCircle(x, y, r * 3.2f, glow);
        glow.setShader(null);
        fill.setColor(Color.argb((int) (90 * alpha), 60, 70, 100));   // the dark side, faintly
        c.drawCircle(x, y, r, fill);
        boolean waxing = phase < 0.5;
        double p = waxing ? phase : 1 - phase;                      // 0 new .. 0.5 full
        float k = (float) (r * Math.cos(2 * Math.PI * p));           // terminator half-width, + crescent, - gibbous
        c.save();
        if (!waxing) c.scale(-1, 1, x, y);                           // waning: lit on the left
        path.reset();
        rect.set(x - r, y - r, x + r, y + r);
        path.arcTo(rect, -90, 180);                                  // the lit edge, top to bottom on the right
        rect.set(x - Math.abs(k), y - r, x + Math.abs(k), y + r);
        path.arcTo(rect, 90, k > 0 ? -180 : 180);                    // back to the top along the terminator
        path.close();
        fill.setColor(Color.argb((int) (255 * Math.min(1f, alpha * 1.2f)), 244, 246, 255));
        c.drawPath(path, fill);
        c.restore();
    }

    /** A frosted glass pill with a small caps label over a bold value; returns its right edge. */
    private float pill(Canvas c, float x, float y, String label, String value) {
        float padX = 24 * s, hgt = 84 * s;
        text = weight(500);
        text.setTextSize(17 * s);
        text.setLetterSpacing(0.16f);
        float lw = text.measureText(label);
        text.setLetterSpacing(0f);
        text = weight(600);
        text.setTextSize(30 * s);
        float vw = text.measureText(value);
        float wdt = Math.max(lw, vw) + padX * 2;
        rect.set(x, y - hgt, x + wdt, y);
        glass(c, rect, hgt / 2);
        text = weight(500);
        text.setTextSize(17 * s);
        text.setLetterSpacing(0.16f);
        text.setColor(0xB3FFFFFF);
        c.drawText(label, x + padX, y - hgt + 32 * s, text);
        text.setLetterSpacing(0f);
        text = weight(600);
        text.setTextSize(30 * s);
        text.setColor(Color.WHITE);
        c.drawText(value, x + padX, y - 18 * s, text);
        return x + wdt;
    }

    /** Frosted glass without a blur: a dark tint, a white sheen fading down, a crisp rim. */
    private void glass(Canvas c, RectF r, float radius) {
        fill.setColor(0x47101420);
        c.drawRoundRect(r, radius, radius, fill);
        fill.setColor(Color.BLACK);
        fill.setShader(new LinearGradient(0, r.top, 0, r.bottom, 0x38FFFFFF, 0x0AFFFFFF, Shader.TileMode.CLAMP));
        c.drawRoundRect(r, radius, radius, fill);
        fill.setShader(null);
        fill.setStyle(Paint.Style.STROKE);
        fill.setStrokeWidth(1.5f * s);
        fill.setColor(0x52FFFFFF);
        c.drawRoundRect(r, radius, radius, fill);
        fill.setStyle(Paint.Style.FILL);
    }

    private void drawRenewals(Canvas c, int w, int h) {
        // A small window: one line per streaming app - dot, name, and its countdown (or "Not set").
        int rows = Math.min(6, renewals.size());
        float pw = 400 * s, rowH = 44 * s, top = h * 0.07f, right = w * 0.94f;
        rect.set(right - pw, top, right, top + 62 * s + rows * rowH + 10 * s);
        fill.setColor(0x66080A12);                 // darker than the pills: the sun may sit behind it
        c.drawRoundRect(rect, 26 * s, 26 * s, fill);
        glass(c, rect, 26 * s);
        float x0 = rect.left + 26 * s;
        text = weight(600);
        text.setTextSize(15 * s);
        text.setLetterSpacing(0.2f);
        text.setColor(0xA6FFFFFF);
        c.drawText("SUBSCRIPTIONS", x0, top + 40 * s, text);
        text.setLetterSpacing(0f);
        for (int i = 0; i < rows; i++) {
            Object[] row = renewals.get(i);
            float y = top + 62 * s + i * rowH + 30 * s;
            long days = (Long) row[3];
            String cd = (String) row[4];
            boolean unset = cd == null || cd.isEmpty();
            fill.setColor((Integer) row[1]);
            c.drawCircle(x0 + 6 * s, y - 8 * s, 6 * s, fill);
            text = weight(600);
            text.setTextSize(24 * s);
            text.setColor(Color.WHITE);
            c.drawText((String) row[0], x0 + 24 * s, y, text);
            String right2 = unset ? "Not set" : cd;
            text = weight(unset ? 400 : 650);
            text.setTextSize(22 * s);
            text.setColor(unset ? 0xCCF5B041 : days < 0 ? 0xFFFF6B6B : days <= 3 ? 0xFFF5B041 : 0xE6FFFFFF);
            c.drawText(right2, rect.right - 26 * s - text.measureText(right2), y, text);
        }
    }

    /** Reads the Subscriptions add-on, if it is installed; otherwise the panel stays hidden. */
    private void loadRenewals() {
        renewalsAt = SystemClock.uptimeMillis();
        List<Object[]> out = new ArrayList<>();
        for (Uri uri : RENEWALS) {
            try (Cursor cur = getContext().getContentResolver().query(uri, null, null, null, null)) {
                if (cur == null) continue;
                int n = cur.getColumnIndexOrThrow("name"), col = cur.getColumnIndexOrThrow("colour"),
                        line = cur.getColumnIndexOrThrow("renews_line"), days = cur.getColumnIndexOrThrow("days_left"),
                        cd = cur.getColumnIndexOrThrow("countdown");
                while (cur.moveToNext() && out.size() < 8) {
                    String l = cur.getString(line);
                    // The launcher's "Date set karo · OK" is a For You hint; on the screensaver just say it is not set.
                    if (l != null && l.startsWith("Date set karo")) l = "Expiry date not set";
                    out.add(new Object[] {cur.getString(n), cur.getInt(col), l, cur.getLong(days), cur.getString(cd)});
                }
                if (!out.isEmpty()) break;
            } catch (RuntimeException ignored) {
                // that source is not installed
            }
        }
        renewals = out;
    }

    // ---- text helpers ---------------------------------------------------------------------------

    private String timeText(ZonedDateTime t) {
        if (prefs.clock24()) return t.format(DateTimeFormatter.ofPattern("H:mm", Locale.ENGLISH));
        int hr = t.getHour() % 12;
        return (hr == 0 ? 12 : hr) + t.format(DateTimeFormatter.ofPattern(":mm", Locale.ENGLISH));
    }

    private String clock12(int minuteOfDay) {
        int hr = (minuteOfDay / 60) % 24, mi = minuteOfDay % 60;
        if (prefs.clock24()) return String.format(Locale.ENGLISH, "%d:%02d", hr, mi);
        return String.format(Locale.ENGLISH, "%d:%02d %s", hr % 12 == 0 ? 12 : hr % 12, mi, hr < 12 ? "AM" : "PM");
    }

    private String greeting(int hour) {
        String part = hour < 5 ? "Good night" : hour < 12 ? "Good morning" : hour < 17 ? "Good afternoon"
                : hour < 21 ? "Good evening" : "Good night";
        String name = prefs.name();
        return name.isEmpty() ? part : part + ", " + name;
    }

    private Paint weight(int wght) {
        Paint p = weights.get(wght);
        if (p == null) {
            p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setTypeface(outfit);
            p.setFontVariationSettings("'wght' " + wght);
            weights.put(wght, p);
        }
        return p;
    }

    private static int darker(int c, float f) {
        return Color.argb(Color.alpha(c), (int) (Color.red(c) * f), (int) (Color.green(c) * f), (int) (Color.blue(c) * f));
    }

    private static float ease(float t) {
        t = Math.max(0, Math.min(1, t));
        return t * t * (3 - 2 * t);
    }
}
