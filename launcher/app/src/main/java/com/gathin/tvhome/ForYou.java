package com.gathin.tvhome;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.SystemClock;
import android.provider.Settings;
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
import java.util.TreeMap;

/**
 * my-tv fork, For You: the catalogue from TMDb (region IN), limited to the owner's streaming services, cached on
 * the TV and refreshed at most once a day in a background thread when Home comes back. Home never waits for it:
 * with no network or no key it shows the last catalogue, or no For You cards at all.
 */
final class ForYou {

    private static final String TAG = "TvHomeForYou";
    private static final long DAY_MS = 24 * 60 * 60 * 1000L;
    /**
     * Services known by package: label on the cards, packages, and the TMDb provider names (normalised) that mean
     * them. Any other installed app whose name matches a TMDb provider in India is picked up too (see services()).
     */
    static final String[][] KNOWN = {
            {"ZEE5", "com.graymatrix.did", "zee5"},
            {"SonyLIV", "com.sonyliv", "sonyliv"},
            {"JioHotstar", "in.startv.hotstar,in.startv.hotstartvonly", "jiohotstar,hotstar,disneyplushotstar"},
            {"Prime Video", "com.amazon.amazonvideo.livingroom,com.amazon.avod.thirdpartyclient", "amazonprimevideo,primevideo"},
            {"Netflix", "com.netflix.ninja,com.netflix.mediaclient", "netflix"}};
    private static final long RETRY_MS = 10 * 60 * 1000L;

    /**
     * Stremio is not a TMDb provider: it plays anything its add-ons find, so with Stremio installed For You also gets
     * the popular Hindi and English titles, and Watch opens the title in Stremio itself (by its IMDb id).
     */
    static final String STREMIO = "Stremio";
    static final String[] STREMIO_PKGS = {"com.stremio.one", "com.stremio.app"};

    /** Bumped when what goes into the catalogue changes, so the cached one is fetched again at once. */
    private static final String CATALOG_VERSION = "v2-stremio";

    /** Apps that are never a For You service (YouTube matches TMDb's "YouTube" provider by name). */
    static boolean skipped(String pkg) {
        return pkg != null && pkg.toLowerCase(Locale.ROOT).contains("youtube");
    }

    static String stremioPkg(Map<String, String> apps) {
        for (String p : STREMIO_PKGS) if (apps.containsKey(p)) return p;
        return null;
    }

    /** Hindi, English, Tamil, Telugu, Malayalam, Kannada. */
    private static final String LANGUAGES = "hi|en|ta|te|ml|kn";

    private static List<Taste.Title> catalog;
    /** Card label to the package that opens it, saved with the catalogue. */
    private static final Map<String, String> servicePkg = new HashMap<>();
    /** The installed apps the cached catalogue was built for; a new install makes it stale. */
    private static String catalogApps = "";
    private static Taste taste;
    private static boolean refreshing;
    private static long lastFailure;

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
                    JSONObject o = new JSONObject(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
                    JSONArray a = o.getJSONArray("titles");
                    for (int i = 0; i < a.length(); i++) catalog.add(Taste.Title.fromJson(a.getJSONObject(i)));
                    JSONObject svc = o.optJSONObject("svc");
                    if (svc != null) for (java.util.Iterator<String> it = svc.keys(); it.hasNext(); ) {
                        String k = it.next();
                        servicePkg.put(k, svc.optString(k));
                    }
                    catalogApps = o.optString("apps", "");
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

    /**
     * Fetches a new catalogue in the background when the cached one is a day old, or when the installed apps
     * changed (an OTT app installed or removed gets its titles without waiting a day); onDone on the main thread.
     */
    static void refreshIfStale(Context ctx, Runnable onDone) {
        Context app = ctx.getApplicationContext();
        String key = key(app, "tmdb");
        if (key.isEmpty() || refreshing) return;
        Map<String, String> apps = apps(app);
        String sig = signature(apps);
        boolean empty = catalog(app).isEmpty();
        boolean old = System.currentTimeMillis() - catalogAt(app) >= DAY_MS;
        if (!empty && !old && sig.equals(catalogApps)) return;
        if (lastFailure != 0 && SystemClock.elapsedRealtime() - lastFailure < RETRY_MS) return;
        refreshing = true;
        Handler main = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            Map<String, String> svc = new LinkedHashMap<>();
            List<Taste.Title> fresh = null;
            try {
                fresh = fetch(key, apps, svc);
            } catch (Exception e) {
                Log.w(TAG, "For You refresh failed, keeping the cache: " + e.getMessage());
            }
            List<Taste.Title> f = fresh;
            main.post(() -> {
                refreshing = false;
                if (f != null && !f.isEmpty()) {
                    lastFailure = 0;
                    save(app, f, svc, sig);
                    synchronized (ForYou.class) {
                        catalog = f;
                        servicePkg.clear();
                        servicePkg.putAll(svc);
                        catalogApps = sig;
                    }
                    onDone.run();
                } else {
                    lastFailure = SystemClock.elapsedRealtime();
                }
            });
        }, "foryou").start();
    }

    private static void save(Context ctx, List<Taste.Title> titles, Map<String, String> svc, String apps) {
        try {
            JSONArray a = new JSONArray();
            for (Taste.Title t : titles) a.put(t.toJson());
            write(new File(dir(ctx), "catalog.json"), new JSONObject().put("titles", a)
                    .put("svc", new JSONObject(svc)).put("apps", apps).toString());
        } catch (Exception e) {
            Log.w(TAG, "could not save the catalogue: " + e.getMessage());
        }
    }

    // ---- installed apps ----

    /** Launchable apps on the TV, package to label. Main thread, cheap. */
    static Map<String, String> apps(Context ctx) {
        PackageManager pm = ctx.getPackageManager();
        Map<String, String> out = new TreeMap<>();
        for (String cat : new String[] {Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER}) {
            List<ResolveInfo> l;
            try {
                l = pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(cat), 0);
            } catch (RuntimeException e) {
                continue;
            }
            for (ResolveInfo r : l) {
                String p = r.activityInfo.packageName;
                if (p.equals(ctx.getPackageName()) || out.containsKey(p)) continue;
                CharSequence label = r.loadLabel(pm);
                out.put(p, label == null ? p : label.toString());
            }
        }
        return out;
    }

    static String signature(Map<String, String> apps) {
        return CATALOG_VERSION + ":" + Integer.toHexString(String.join(",", apps.keySet()).hashCode());
    }

    /**
     * Which TMDb providers to fetch for the installed apps: provider id to card label, with card label to package
     * into pkgOut. Known services match by package; any other app matches when its name is a TMDb provider name
     * (or the start of one: "Apple TV" for "Apple TV Plus"), the shortest such name winning. Niche services come
     * first, so a title on several services is shown under the smaller one.
     */
    static Map<Integer, String> services(Map<Integer, String> providers, Map<String, String> apps,
                                         Map<String, String> pkgOut) {
        Map<Integer, String> known = new LinkedHashMap<>();
        Map<Integer, String> other = new LinkedHashMap<>();
        java.util.Set<String> claimed = new java.util.HashSet<>(java.util.Arrays.asList(STREMIO_PKGS));
        for (String[] k : KNOWN) {
            String pkg = null;
            for (String p : k[1].split(",")) {
                claimed.add(p);
                if (pkg == null && apps.containsKey(p)) pkg = p;
            }
            if (pkg == null) continue;
            for (String alias : k[2].split(",")) {
                for (Map.Entry<Integer, String> e : providers.entrySet()) {
                    if (norm(e.getValue()).equals(alias) && !known.containsKey(e.getKey())) {
                        known.put(e.getKey(), k[0]);
                        pkgOut.put(k[0], pkg);
                    }
                }
            }
        }
        for (Map.Entry<String, String> app : apps.entrySet()) {
            if (claimed.contains(app.getKey()) || skipped(app.getKey())) continue;
            String label = norm(app.getValue());
            if (label.length() < 3) continue;
            Integer best = null;
            for (Map.Entry<Integer, String> e : providers.entrySet()) {
                String n = norm(e.getValue());
                boolean hit = n.equals(label)
                        || (label.length() >= 4 && n.startsWith(label) && n.length() - label.length() <= 4);
                if (hit && !known.containsKey(e.getKey()) && !other.containsKey(e.getKey())
                        && (best == null || n.length() < norm(providers.get(best)).length())) best = e.getKey();
            }
            if (best != null) {
                other.put(best, app.getValue());
                pkgOut.put(app.getValue(), app.getKey());
            }
        }
        Map<Integer, String> out = new LinkedHashMap<>(other);
        out.putAll(known);
        return out;
    }

    /**
     * Network: provider ids, genre names, then the popular titles per installed service, movies and series. A page
     * that fails is skipped rather than losing the whole refresh; nothing fetched at all is an error.
     */
    static List<Taste.Title> fetch(String key, Map<String, String> apps, Map<String, String> pkgOut) throws Exception {
        Map<Integer, String> providers = new LinkedHashMap<>();
        for (String type : new String[] {"movie", "tv"}) {
            try {
                JSONArray r = get(key, "watch/providers/" + type + "?watch_region=IN").getJSONArray("results");
                for (int i = 0; i < r.length(); i++) {
                    JSONObject p = r.getJSONObject(i);
                    providers.put(p.getInt("provider_id"), p.optString("provider_name"));
                }
            } catch (Exception e) {
                Log.w(TAG, "provider list (" + type + ") failed: " + e.getMessage());
            }
        }
        String stremio = stremioPkg(apps);
        if (providers.isEmpty() && stremio == null) throw new IOException("no provider list");
        Map<Integer, String> ids = services(providers, apps, pkgOut);
        Log.i(TAG, "For You services: " + ids.values());
        Map<Integer, String> genres = new HashMap<>();
        for (String type : new String[] {"movie", "tv"}) {
            try {
                JSONArray g = get(key, "genre/" + type + "/list?language=en").getJSONArray("genres");
                for (int i = 0; i < g.length(); i++) genres.put(g.getJSONObject(i).getInt("id"), g.getJSONObject(i).getString("name"));
            } catch (Exception e) {
                Log.w(TAG, "genres (" + type + ") failed: " + e.getMessage());
            }
        }
        Map<String, Taste.Title> out = new LinkedHashMap<>();
        for (Map.Entry<Integer, String> svc : ids.entrySet()) {
            for (String type : new String[] {"movie", "tv"}) {
                for (int page = 1; page <= 2; page++) {
                    JSONArray r;
                    try {
                        r = get(key, "discover/" + type + "?watch_region=IN&with_watch_providers=" + svc.getKey()
                                + "&with_watch_monetization_types=flatrate&with_original_language=" + LANGUAGES
                                + "&sort_by=popularity.desc&vote_count.gte=20&include_adult=false&page=" + page)
                                .getJSONArray("results");
                    } catch (Exception e) {
                        Log.w(TAG, svc.getValue() + " " + type + " page " + page + " failed: " + e.getMessage());
                        continue;
                    }
                    addResults(r, type, svc.getValue(), genres, out);
                }
            }
        }
        if (stremio != null) {
            // Stremio plays whatever its add-ons find: popular Hindi titles first, then English (and the South
            // languages, which are mostly dubbed in Hindi too). A title another installed service has keeps that card.
            pkgOut.put(STREMIO, stremio);
            String[][] passes = {{"hi", "3"}, {"en|ta|te|ml|kn", "2"}};
            for (String[] pass : passes) {
                for (String type : new String[] {"movie", "tv"}) {
                    for (int page = 1; page <= Integer.parseInt(pass[1]); page++) {
                        try {
                            JSONArray r = get(key, "discover/" + type + "?with_original_language=" + pass[0]
                                    + "&sort_by=popularity.desc&vote_count.gte=50&include_adult=false&page=" + page)
                                    .getJSONArray("results");
                            addResults(r, type, STREMIO, genres, out);
                        } catch (Exception e) {
                            Log.w(TAG, "Stremio " + pass[0] + " " + type + " page " + page + " failed: " + e.getMessage());
                        }
                    }
                }
            }
        }
        return new ArrayList<>(out.values());
    }

    private static void addResults(JSONArray r, String type, String service, Map<Integer, String> genres,
                                   Map<String, Taste.Title> out) throws Exception {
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
                    o.isNull("backdrop_path") ? "" : o.optString("backdrop_path"), service));
        }
    }

    /**
     * The Stremio link for a title: its detail page by IMDb id (a movie opens on its stream list, a series on its
     * episodes), or Stremio's search when TMDb has no IMDb id. Network: call off the main thread.
     */
    static String stremioUri(Context ctx, Taste.Title t) {
        String[] k = t.key.split(":", 2);
        String key = key(ctx, "tmdb");
        if (k.length == 2 && !key.isEmpty()) {
            try {
                String imdb = get(key, k[0] + "/" + k[1] + "/external_ids").optString("imdb_id", "");
                if (imdb.startsWith("tt")) {
                    return k[0].equals("movie") ? "stremio:///detail/movie/" + imdb + "/" + imdb
                            : "stremio:///detail/series/" + imdb;
                }
            } catch (Exception e) {
                Log.w(TAG, "no IMDb id for " + t.key + ": " + e.getMessage());
            }
        }
        return "stremio:///search?search=" + Uri.encode(t.name);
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

    /** One GET, retried once: the TV's Wi-Fi drops the odd request. */
    private static JSONObject get(String key, String path) throws Exception {
        try {
            return getOnce(key, path);
        } catch (IOException e) {
            Thread.sleep(1500);
            return getOnce(key, path);
        }
    }

    private static JSONObject getOnce(String key, String path) throws Exception {
        String url = "https://api.themoviedb.org/3/" + path.replace("|", "%7C");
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
        taste.seed = bootSeed(ctx);
        return taste;
    }

    /** Different on every boot and the same all through one: Android's boot count, else the boot minute. */
    static long bootSeed(Context ctx) {
        int n = Settings.Global.getInt(ctx.getContentResolver(), Settings.Global.BOOT_COUNT, 0);
        if (n > 0) return n;
        return Math.max(1, (System.currentTimeMillis() - SystemClock.elapsedRealtime()) / 60000);
    }

    static synchronized void saveTaste(Context ctx) {
        if (taste == null) return;
        try {
            write(new File(dir(ctx), "taste.json"), taste.toJson());
        } catch (IOException e) {
            Log.w(TAG, "could not save likes: " + e.getMessage());
        }
    }

    /**
     * Titles on the services whose app is installed now (and, with the Subscriptions add-on, that the owner pays
     * for). An uninstalled app's titles drop out at once; a new one's arrive with the next refresh.
     */
    static List<Taste.Title> mine(Context ctx) {
        List<Taste.Title> all = catalog(ctx);
        java.util.Set<String> installed = apps(ctx).keySet();
        List<Taste.Title> here = new ArrayList<>();
        for (Taste.Title t : all) {
            String p = pkg(t.service);
            if (installed.contains(p) && !skipped(p)) here.add(t);
        }
        List<String> subs = subscribed(ctx);
        if (subs.isEmpty()) return here;
        List<Taste.Title> out = new ArrayList<>();
        for (Taste.Title t : here) if (subs.contains(norm(t.service))) out.add(t);
        return out.isEmpty() ? here : out;
    }

    private static List<String> subscribed(Context ctx) {
        List<String> out = new ArrayList<>();
        try (Cursor c = ctx.getContentResolver().query(Uri.parse("content://tv.subscriptions.addon.data/subscriptions"),
                null, null, null, null)) {
            if (c == null) return out;
            int n = c.getColumnIndexOrThrow("name");
            while (c.moveToNext()) out.add(norm(c.getString(n)));
        } catch (RuntimeException ignored) {
            // no add-on: every installed service
        }
        return out;
    }

    static String norm(String s) {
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
            case STREMIO: return 0xFF7B5BF5;
            default: return 0xFF555A66;
        }
    }

    /** The package that opens a card's service: from the catalogue, else the known table. */
    static synchronized String pkg(String service) {
        String p = servicePkg.get(service);
        if (p != null && !p.isEmpty()) return p;
        for (String[] k : KNOWN) if (k[0].equals(service)) return k[1].split(",")[0];
        if (STREMIO.equals(service)) return STREMIO_PKGS[0];
        return "";
    }
}
