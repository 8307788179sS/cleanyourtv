package tv.ambientclock;

import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Open-Meteo (no account, no key), as addons/weather uses it: the current temperature and weather code for the
 * saved place, at most every 30 minutes and only while the clock is on screen, and the city search for the
 * settings. Every failure is quiet: the scene keeps the last value, or hides the pill when there is none.
 */
final class Weather {

    static final long REFRESH_MS = 30 * 60 * 1000L;

    static final class Place {
        final String name, detail;
        final double lat, lon;

        Place(String name, String detail, double lat, double lon) {
            this.name = name;
            this.detail = detail;
            this.lat = lat;
            this.lon = lon;
        }
    }

    private Weather() {
    }

    /** Fetches in the background if the cache is older than 30 minutes; onDone runs on the main thread. */
    static void refreshIfStale(Prefs prefs, Runnable onDone) {
        if (!prefs.hasPlace()) return;
        if (System.currentTimeMillis() - prefs.weatherAt() < REFRESH_MS) return;
        double lat = prefs.lat(), lon = prefs.lon();
        Handler main = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            try {
                JSONObject cur = get(String.format(Locale.ROOT,
                        "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f"
                                + "&current=temperature_2m,weather_code&timezone=auto", lat, lon))
                        .getJSONObject("current");
                int temp = (int) Math.round(cur.getDouble("temperature_2m"));
                int code = cur.getInt("weather_code");
                main.post(() -> {
                    prefs.setWeather(temp, code);
                    onDone.run();
                });
            } catch (Exception ignored) {
                // offline or a bad answer: keep what is cached
            }
        }, "weather").start();
    }

    /** Up to five places for what was typed, best first; empty when nothing matches. Network: call off the UI thread. */
    static List<Place> search(String name) throws Exception {
        JSONObject reply = get("https://geocoding-api.open-meteo.com/v1/search?count=5&format=json&name="
                + URLEncoder.encode(name.trim(), "UTF-8"));
        List<Place> out = new ArrayList<>();
        JSONArray results = reply.optJSONArray("results");
        if (results == null) return out;
        for (int i = 0; i < results.length(); i++) {
            JSONObject r = results.getJSONObject(i);
            String detail = r.optString("admin1");
            String country = r.optString("country");
            if (!country.isEmpty()) detail = detail.isEmpty() ? country : detail + ", " + country;
            out.add(new Place(r.getString("name"), detail, r.getDouble("latitude"), r.getDouble("longitude")));
        }
        return out;
    }

    /** "Clear", "Partly cloudy", ... for a WMO weather code. */
    static String words(int code) {
        if (code == 0) return "Clear";
        if (code <= 2) return "Partly cloudy";
        if (code == 3) return "Cloudy";
        if (code == 45 || code == 48) return "Fog";
        if (code <= 57) return "Drizzle";
        if (code <= 67 || (code >= 80 && code <= 82)) return "Rain";
        if (code <= 77 || code == 85 || code == 86) return "Snow";
        if (code >= 95) return "Thunderstorm";
        return "Cloudy";
    }

    private static JSONObject get(String url) throws IOException, org.json.JSONException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setConnectTimeout(8000);
            c.setReadTimeout(8000);
            if (c.getResponseCode() != 200) throw new IOException("HTTP " + c.getResponseCode());
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            try (InputStream in = c.getInputStream()) {
                byte[] b = new byte[4096];
                int n;
                while ((n = in.read(b)) > 0 && out.size() < 64 * 1024) out.write(b, 0, n);
            }
            return new JSONObject(out.toString("UTF-8"));
        } finally {
            c.disconnect();
        }
    }
}
