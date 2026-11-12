package com.gathin.tvhome;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * my-tv fork, For You: the catalogue from TMDb (region IN), limited to the owner's streaming services, cached on
 * the TV and refreshed at most once a day in a background thread when Home comes back. Home never waits for it:
 * with no network or no key it shows the last catalogue, or no For You cards at all.
 */
final class ForYou {

    private static final String TAG = "TvHomeForYou";
    private static final long DAY_MS = 24 * 60 * 60 * 1000L;
    /** The owner's services, as TMDb names them in India, and how the cards name them. */
    static final String[][] SERVICES = {
            {"Netflix", "Netflix"}, {"Amazon Prime Video", "Prime Video"}, {"JioHotstar", "JioHotstar"},
            {"Sony Liv", "SonyLIV"}, {"Zee5", "ZEE5"}};
    /** Hindi, English, Tamil, Telugu, Malayalam, Kannada. */
    private static final String LANGUAGES = "hi|en|ta|te|ml|kn";

    private static List<Taste.Title> catalog;
    private static Taste taste;
    private static boolean refreshing;

    private ForYou() {
    }

    static File dir(Context ctx) {
        File d = new File(ctx.getFilesDir(), "foryou");
        if (!d.isDirectory()) //noinspection ResultOfMethodCallIgnored
            d.mkdirs();
        return d;
    }

    /** A key written by adb through SecretsProvider, or "". */
    static String key(Context ctx, String name) {
        File f = new File(new File(ctx.getFilesDir(), "secrets"), name);
        if (!f.isFile() || f.length() > 1024) return "";
        try {
            return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).trim();
        } catch (IOException e) {
            return "";
        }
    }

    static boolean enabled(Context ctx) {
        return !key(ctx, "tmdb").isEmpty();
    }

    // ---- catalogue ----

    /** The cached catalogue (empty before the first fetch). Main thread. */
    static synchronized List<Taste.Title> catalog(Context ctx) {
        if (catalog == null) {
            catalog = new ArrayList<>();
            File f = new File(dir(ctx), "catalog.json");
            if (f.isFile()) {
                try {
                    JSONArray a = new JSONObject(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8))
                            .getJSONArray("titles");
                    for (int i = 0; i < a.length(); i++) catalog.add(Taste.Title.fromJson(a.getJSONObject(i)));
                } catch (Exception e) {
                    Log.w(TAG, "catalogue unreadable, will fetch again: " + e.getMessage());
                }
            }
        }
        return catalog;
    }

    static long catalogAt(Context ctx) {
        File f = new File(dir(ctx), "catalog.json");
        return f.isFile() ? f.lastModified() : 0;
    }

    /** Fetches a new catalogue in the background if the cached one is a day old; onDone on the main thread. */
    static void refreshIfStale(Context ctx, Runnable onDone) {
        Context app = ctx.getApplicationContext();
        String key = key(app, "tmdb");
        if (key.isEmpty() || refreshing) return;
        if (System.currentTimeMillis() - catalogAt(app) < DAY_MS && !catalog(app).isEmpty()) return;
        refreshing = true;
        Handler main = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            List<Taste.Title> fresh = null;
            try {
                fresh = fetch(key);
            } catch (Exception e) {
                Log.w(TAG, "For You refresh failed, keeping the cache: " + e.getMessage());
            }
            List<Taste.Title> f = fresh;
            main.post(() -> {
                refreshing = false;
                if (f != null && !f.isEmpty()) {
                    save(app, f);
                    synchronized (ForYou.class) {
                        catalog = f;
                    }
                    onDone.run();
                }
            });
        }, "foryou").start();
    }

    private static void save(Context ctx, List<Taste.Title> titles) {
        try {
            JSONArray a = new JSONArray();
            for (Taste.Title t : titles) a.put(t.toJson());
            write(new File(dir(ctx), "catalog.json"), new JSONObject().put("titles", a).toString());
        } catch (Exception e) {
            Log.w(TAG, "could not save the catalogue: " + e.getMessage());
        }
    }

    /** Network: provider ids, genre names, then the popular titles per service, movies and series. */
    static List<Taste.Title> fetch(String key) throws Exception {
        Map<String, Integer> ids = new LinkedHashMap<>();
        JSONArray providers = get(key, "watch/providers/movie?watch_region=IN").getJSONArray("results");
        for (String[] s : SERVICES) {
            for (int i = 0; i < providers.length(); i++) {
                JSONObject p = providers.getJSONObject(i);
                if (p.optString("provider_name").equalsIgnoreCase(s[0])) ids.put(s[1], p.getInt("provider_id"));
            }
        }
        Map<Integer, String> genres = new HashMap<>();
        for (String type : new String[] {"movie", "tv"}) {
            JSONArray g = get(key, "genre/" + type + "/list?language=en").getJSONArray("genres");
            for (int i = 0; i < g.length(); i++) genres.put(g.getJSONObject(i).getInt("id"), g.getJSONObject(i).getString("name"));
        }
        Map<String, Taste.Title> out = new LinkedHashMap<>();
        for (Map.Entry<String, Integer> svc : ids.entrySet()) {
            for (String type : new String[] {"movie", "tv"}) {
                for (int page = 1; page <= 2; page++) {
                    JSONArray r = get(key, "discover/" + type + "?watch_region=IN&with_watch_providers=" + svc.getValue()
                            + "&with_watch_monetization_types=flatrate&with_original_language=" + LANGUAGES
                            + "&sort_by=popularity.desc&vote_count.gte=20&include_adult=false&page=" + page)
                            .getJSONArray("results");
                    for (int i = 0; i < r.length(); i++) {
                        JSONObject o = r.getJSONObject(i);
                        String k = type + ":" + o.getInt("id");
                        if (out.containsKey(k) || o.optString("poster_path", "").isEmpty()
                                || o.optString("poster_path").equals("null")) continue;
                        List<String> gs = new ArrayList<>();
                        JSONArray gi = o.optJSONArray("genre_ids");
                        if (gi != null) for (int j = 0; j < gi.length(); j++) {
                            String n = genres.get(gi.getInt(j));
                            if (n != null) gs.add(shortGenre(n));
                        }
                        String date = o.optString(type.equals("movie") ? "release_date" : "first_air_date", "");
                        out.put(k, new Taste.Title(k, o.optString(type.equals("movie") ? "title" : "name"),
                                date.length() >= 4 ? date.substring(0, 4) : "", gs, o.optDouble("vote_average", 0),
                                o.optDouble("popularity", 0), o.optString("overview", ""), o.optString("poster_path"),
                                o.isNull("backdrop_path") ? "" : o.optString("backdrop_path"), svc.getKey()));
                    }
                }
            }
        }
        return new ArrayList<>(out.values());
    }

    /** TV genres come as "Action & Adventure", "Sci-Fi & Fantasy": one word reads better on a card. */
    static String shortGenre(String g) {
        switch (g) {
            case "Action & Adventure": return "Action";
            case "Sci-Fi & Fantasy": return "Sci-Fi";
            case "War & Politics": return "War";
            case "Science Fiction": return "Sci-Fi";
            default: return g;
        }
    }

    private static JSONObject get(String key, String path) throws Exception {
        String url = "https://api.themoviedb.org/3/" + path;
        HttpURLConnection c;
        if (key.length() > 40) {           // a v4 read access token
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setRequestProperty("Authorization", "Bearer " + key);
        } else {                           // a v3 api key
            c = (HttpURLConnection) new URL(url + (url.contains("?") ? "&" : "?") + "api_key=" + key).openConnection();
        }
        try {
            c.setConnectTimeout(8000);
            c.setReadTimeout(10000);
            if (c.getResponseCode() != 200) throw new IOException("TMDb HTTP " + c.getResponseCode());
            return new JSONObject(read(c.getInputStream(), 2 * 1024 * 1024));
        } finally {
            c.disconnect();
        }
    }

    static String read(InputStream in, int max) throws IOException {
        try (InputStream i = in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] b = new byte[8192];
            int n;
            while ((n = i.read(b)) > 0 && out.size() < max) out.write(b, 0, n);
            return out.toString("UTF-8");
        }
    }

    static void write(File f, String s) throws IOException {
        File tmp = new File(f.getPath() + ".tmp");
        try (FileOutputStream o = new FileOutputStream(tmp)) {
            o.write(s.getBytes(StandardCharsets.UTF_8));
        }
        if (!tmp.renameTo(f)) throw new IOException("rename failed");
    }

    // ---- taste ----

    static synchronized Taste taste(Context ctx) {
        if (taste == null) {
            File f = new File(dir(ctx), "taste.json");
            String s = "{}";
            try {
                if (f.isFile()) s = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
            } catch (IOException ignored) {
                // start afresh
            }
            taste = Taste.fromJson(s);
        }
        return taste;
    }

    static synchronized void saveTaste(Context ctx) {
        if (taste == null) return;
        try {
            write(new File(dir(ctx), "taste.json"), taste.toJson());
        } catch (IOException e) {
            Log.w(TAG, "could not save likes: " + e.getMessage());
        }
    }

    /** Titles on the services the owner pays for: the Subscriptions add-on's names when it is installed. */
    static List<Taste.Title> mine(Context ctx) {
        List<Taste.Title> all = catalog(ctx);
        List<String> subs = subscribed(ctx);
        if (subs.isEmpty()) return all;
        List<Taste.Title> out = new ArrayList<>();
        for (Taste.Title t : all) if (subs.contains(norm(t.service))) out.add(t);
        return out.isEmpty() ? all : out;
    }

    private static List<String> subscribed(Context ctx) {
        List<String> out = new ArrayList<>();
        try (Cursor c = ctx.getContentResolver().query(Uri.parse("content://tv.subscriptions.addon.data/subscriptions"),
                null, null, null, null)) {
            if (c == null) return out;
            int n = c.getColumnIndexOrThrow("name");
            while (c.moveToNext()) out.add(norm(c.getString(n)));
        } catch (RuntimeException ignored) {
            // no add-on: every service in SERVICES
        }
        return out;
    }

    private static String norm(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    // ---- services ----

    /** The pill colour per service. */
    static int colour(String service) {
        switch (service) {
            case "Netflix": return 0xFFE50914;
            case "Prime Video": return 0xFF00A8E1;
            case "JioHotstar": return 0xFF1F6FEB;
            case "SonyLIV": return 0xFFF2C230;
            case "ZEE5": return 0xFF8230C6;
            default: return 0xFF555A66;
        }
    }

    static String pkg(String service) {
        switch (service) {
            case "Netflix": return "com.netflix.ninja";
            case "Prime Video": return "com.amazon.amazonvideo.livingroom";
            case "JioHotstar": return "in.startv.hotstar";
            case "SonyLIV": return "com.sonyliv";
            case "ZEE5": return "com.graymatrix.did";
            default: return "";
        }
    }
}
