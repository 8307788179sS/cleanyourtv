package com.gathin.tvhome;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;

/**
 * my-tv fork: the current weather from Open-Meteo (no account, no key) for the place in config.xml
 * (weather_latitude / weather_longitude). Asked only while Home is on screen, at most every 30 minutes;
 * the last answer is kept so Home shows it at once after a restart. One small HTTPS GET, no other traffic.
 */
final class WeatherClient {

    /** What the sky does now, reduced to what the animation can show. */
    enum Kind { CLEAR, PARTLY, CLOUDY, FOG, DRIZZLE, RAIN, THUNDER, SNOW }

    static final class Now {
        final Kind kind;
        final boolean day;
        final int temperature;
        final float wind;     // km/h, slants the rain
        final long fetchedAt;

        Now(Kind kind, boolean day, int temperature, float wind, long fetchedAt) {
            this.kind = kind;
            this.day = day;
            this.temperature = temperature;
            this.wind = wind;
            this.fetchedAt = fetchedAt;
        }
    }

    interface Listener {
        void onWeather(Now now);
    }

    private static final String PREFS = "weather";
    private static final long REFRESH_MS = 30 * 60 * 1000L;
    private static final long RETRY_MS = 5 * 60 * 1000L;

    private final Context ctx;
    private final String latitude;
    private final String longitude;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable tick = this::refreshIfStale;
    private boolean running;
    private boolean inFlight;

    WeatherClient(Context ctx, String latitude, String longitude, Listener listener) {
        this.ctx = ctx.getApplicationContext();
        this.latitude = latitude;
        this.longitude = longitude;
        this.listener = listener;
    }

    /** The last answer kept on the TV, or null before the first one. */
    Now cached() {
        SharedPreferences p = prefs();
        if (!p.contains("kind")) return null;
        try {
            return new Now(Kind.valueOf(p.getString("kind", "CLEAR")), p.getBoolean("day", true),
                    p.getInt("temp", 0), p.getFloat("wind", 0f), p.getLong("at", 0L));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** Home came on screen: refresh if the kept answer is old, then every 30 minutes while it stays. */
    void start() {
        if (running) return;
        running = true;
        refreshIfStale();
    }

    /** Home left the screen: no more requests until it is back. */
    void stop() {
        running = false;
        main.removeCallbacks(tick);
    }

    private void refreshIfStale() {
        main.removeCallbacks(tick);
        if (!running) return;
        Now c = cached();
        long age = c == null ? Long.MAX_VALUE : System.currentTimeMillis() - c.fetchedAt;
        if (age < REFRESH_MS) {
            main.postDelayed(tick, REFRESH_MS - age);
            return;
        }
        if (inFlight) return;
        inFlight = true;
        new Thread(() -> {
            Now now = fetch();
            main.post(() -> {
                inFlight = false;
                if (now != null) {
                    save(now);
                    listener.onWeather(now);
                }
                if (running) main.postDelayed(tick, now != null ? REFRESH_MS : RETRY_MS);
            });
        }, "weather").start();
    }

    private Now fetch() {
        HttpURLConnection c = null;
        try {
            URL url = new URL(String.format(Locale.ROOT,
                    "https://api.open-meteo.com/v1/forecast?latitude=%s&longitude=%s"
                            + "&current=temperature_2m,weather_code,is_day,wind_speed_10m&timezone=auto",
                    latitude, longitude));
            c = (HttpURLConnection) url.openConnection();
            c.setConnectTimeout(8000);
            c.setReadTimeout(8000);
            c.setRequestProperty("User-Agent", "tvhome");
            if (c.getResponseCode() != 200) return null;
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            try (InputStream in = c.getInputStream()) {
                byte[] buf = new byte[4096];
                int n;
                while ((n = in.read(buf)) > 0 && out.size() < 64 * 1024) out.write(buf, 0, n);
            }
            JSONObject cur = new JSONObject(out.toString("UTF-8")).getJSONObject("current");
            return new Now(kindOf(cur.getInt("weather_code")), cur.optInt("is_day", 1) == 1,
                    (int) Math.round(cur.getDouble("temperature_2m")),
                    (float) cur.optDouble("wind_speed_10m", 0), System.currentTimeMillis());
        } catch (Exception e) {
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    /** WMO weather interpretation codes, as Open-Meteo returns them. */
    static Kind kindOf(int code) {
        if (code == 0) return Kind.CLEAR;
        if (code == 1 || code == 2) return Kind.PARTLY;
        if (code == 3) return Kind.CLOUDY;
        if (code == 45 || code == 48) return Kind.FOG;
        if (code >= 51 && code <= 57) return Kind.DRIZZLE;
        if ((code >= 61 && code <= 67) || (code >= 80 && code <= 82)) return Kind.RAIN;
        if ((code >= 71 && code <= 77) || code == 85 || code == 86) return Kind.SNOW;
        if (code >= 95) return Kind.THUNDER;
        return Kind.CLOUDY;
    }

    /** Short words for the greeting line, in Hinglish-friendly English. */
    static String label(Now n) {
        switch (n.kind) {
            case CLEAR: return n.day ? "Sunny" : "Clear";
            case PARTLY: return "Partly cloudy";
            case CLOUDY: return "Cloudy";
            case FOG: return "Foggy";
            case DRIZZLE: return "Drizzle";
            case RAIN: return "Rain";
            case THUNDER: return "Thunderstorm";
            case SNOW: return "Snow";
            default: return "";
        }
    }

    private void save(Now n) {
        prefs().edit().putString("kind", n.kind.name()).putBoolean("day", n.day).putInt("temp", n.temperature)
                .putFloat("wind", n.wind).putLong("at", n.fetchedAt).apply();
    }

    private SharedPreferences prefs() {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
