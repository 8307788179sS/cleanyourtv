package com.gathin.tvhome;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * my-tv fork, For You: the titles from TMDb and what the owner thinks of them. Every Swipe like or dislike moves
 * genre weights and marks the title; ranking puts liked genres up and disliked ones down, and a disliked title is
 * never shown again. Kept in one small JSON file on the TV: no account, nothing sent anywhere. Pure Java with
 * org.json, so the ranking runs in JVM tests.
 */
final class Taste {

    /** One movie or series available on one of the owner's services in India. */
    static final class Title {
        final String key;          // "movie:123" or "tv:456"
        final String name;
        final String year;
        final List<String> genres;
        final double rating;       // TMDb vote average, 0..10
        final double popularity;
        final String overview;
        final String poster;       // TMDb path, e.g. /abc.jpg
        final String backdrop;
        final String service;      // "Netflix", "JioHotstar", ...
        final String lang;         // TMDb original_language: "hi", "en", "ta", ... ("" when unknown)

        Title(String key, String name, String year, List<String> genres, double rating, double popularity,
              String overview, String poster, String backdrop, String service) {
            this(key, name, year, genres, rating, popularity, overview, poster, backdrop, service, "");
        }

        Title(String key, String name, String year, List<String> genres, double rating, double popularity,
              String overview, String poster, String backdrop, String service, String lang) {
            this.lang = lang == null ? "" : lang;
            this.key = key;
            this.name = name;
            this.year = year;
            this.genres = genres;
            this.rating = rating;
            this.popularity = popularity;
            this.overview = overview;
            this.poster = poster;
            this.backdrop = backdrop;
            this.service = service;
        }

        JSONObject toJson() throws JSONException {
            return new JSONObject().put("k", key).put("n", name).put("y", year).put("g", new JSONArray(genres))
                    .put("r", rating).put("p", popularity).put("o", overview).put("po", poster)
                    .put("b", backdrop).put("s", service).put("l", lang);
        }

        boolean isMovie() {
            return key.startsWith("movie:");
        }

        static Title fromJson(JSONObject o) {
            List<String> g = new ArrayList<>();
            JSONArray a = o.optJSONArray("g");
            if (a != null) for (int i = 0; i < a.length(); i++) g.add(a.optString(i));
            return new Title(o.optString("k"), o.optString("n"), o.optString("y"), g, o.optDouble("r", 0),
                    o.optDouble("p", 0), o.optString("o"), o.optString("po"), o.optString("b"), o.optString("s"),
                    o.optString("l"));
        }

        /** "2019 · Crime · ★ 7.8" */
        String meta() {
            StringBuilder b = new StringBuilder();
            if (!year.isEmpty()) b.append(year);
            if (!genres.isEmpty()) b.append(b.length() > 0 ? "  ·  " : "").append(genres.get(0));
            if (rating > 0) b.append(b.length() > 0 ? "  ·  " : "").append("★ ").append(String.format(java.util.Locale.ROOT, "%.1f", rating));
            return b.toString();
        }
    }

    static final double LIKE = 1.0;
    static final double DISLIKE = -0.7;
    static final double CLAMP = 5.0;

    final Map<String, Double> genreWeight = new HashMap<>();
    final Set<String> liked = new HashSet<>();
    final Set<String> disliked = new HashSet<>();

    void like(Title t) {
        liked.add(t.key);
        disliked.remove(t.key);
        for (String g : t.genres) bump(g, LIKE);
    }

    void dislike(Title t) {
        disliked.add(t.key);
        liked.remove(t.key);
        for (String g : t.genres) bump(g, DISLIKE);
    }

    boolean rated(Title t) {
        return liked.contains(t.key) || disliked.contains(t.key);
    }

    private void bump(String genre, double by) {
        double w = genreWeight.containsKey(genre) ? genreWeight.get(genre) : 0;
        genreWeight.put(genre, Math.max(-CLAMP, Math.min(CLAMP, w + by)));
    }

    /** How much the owner seems to like this genre, -1..1. */
    double genre(String g) {
        Double w = genreWeight.get(g);
        return w == null ? 0 : Math.tanh(w / 2.0);
    }

    /**
     * Score for ranking: TMDb rating and popularity give the base, the genre weights move it up or down, and a liked
     * title gets a small lift. Disliked titles are not scored (callers drop them).
     */
    double score(Title t, double maxPopularity) {
        double pop = maxPopularity <= 0 ? 0 : Math.log1p(t.popularity) / Math.log1p(maxPopularity);
        double taste = 0;
        for (String g : t.genres) taste += genre(g);
        if (!t.genres.isEmpty()) taste /= t.genres.size();
        return 0.35 * (t.rating / 10.0) + 0.25 * pop + 0.4 * taste + (liked.contains(t.key) ? 0.05 : 0);
    }

    /**
     * Shuffle seed: 0 keeps the plain ranking; any other value (ForYou passes the TV's boot count) adds a jitter
     * per title that stays the same for one boot and changes on the next, so the cards reshuffle every boot while
     * liked genres still lean to the front.
     */
    long seed;
    static final double JITTER = 0.6;

    double jitter(Title t) {
        if (seed == 0) return 0;
        long h = seed * 0x9E3779B97F4A7C15L ^ t.key.hashCode();
        h ^= h >>> 33;
        h *= 0xFF51AFD7ED558CCDL;
        h ^= h >>> 33;
        return JITTER * ((h >>> 11) / (double) (1L << 53));
    }

    /** Every title not disliked, best first. */
    List<Title> rank(List<Title> all) {
        double max = 0;
        for (Title t : all) max = Math.max(max, t.popularity);
        final double m = max;
        List<Title> out = new ArrayList<>();
        final Map<String, Double> s = new HashMap<>();
        for (Title t : all) {
            if (disliked.contains(t.key)) continue;
            out.add(t);
            s.put(t.key, score(t, m) + jitter(t));
        }
        Collections.sort(out, (a, b) -> Double.compare(s.get(b.key), s.get(a.key)));
        return out;
    }

    /**
     * A ranked list dealt out one service at a time (best of each service in turn), so every installed app gets
     * cards instead of the most popular service filling them all. Order inside a service is kept.
     */
    static List<Title> spread(List<Title> ranked) {
        Map<String, List<Title>> by = new java.util.LinkedHashMap<>();
        for (Title t : ranked) by.computeIfAbsent(t.service, k -> new ArrayList<>()).add(t);
        List<Title> out = new ArrayList<>(ranked.size());
        for (int i = 0; out.size() < ranked.size(); i++) {
            for (List<Title> l : by.values()) if (i < l.size()) out.add(l.get(i));
        }
        return out;
    }

    /** Up to n titles to rate next: unrated, best ranked first, so a swipe session starts with likely hits. */
    List<Title> toRate(List<Title> all, int n) {
        List<Title> out = new ArrayList<>();
        for (Title t : spread(rank(all))) {
            if (!rated(t)) out.add(t);
            if (out.size() >= n) break;
        }
        return out;
    }

    /** Genres by how much they are liked (then by how many titles have them), for "Because you like ..." rows. */
    List<String> topGenres(List<Title> all, int n) {
        Map<String, Integer> count = new HashMap<>();
        for (Title t : all) if (!disliked.contains(t.key)) for (String g : t.genres) count.merge(g, 1, Integer::sum);
        List<String> gs = new ArrayList<>(count.keySet());
        Collections.sort(gs, (a, b) -> {
            int c = Double.compare(genre(b), genre(a));
            return c != 0 ? c : Integer.compare(count.get(b), count.get(a));
        });
        List<String> out = new ArrayList<>();
        for (String g : gs) {
            if (genre(g) < -0.3) continue;    // a disliked genre gets no row
            if (count.get(g) >= 4) out.add(g);
            if (out.size() >= n) break;
        }
        return out;
    }

    // ---- storage ----

    String toJson() {
        try {
            JSONObject w = new JSONObject();
            for (Map.Entry<String, Double> e : genreWeight.entrySet()) w.put(e.getKey(), e.getValue());
            return new JSONObject().put("genres", w).put("liked", new JSONArray(liked))
                    .put("disliked", new JSONArray(disliked)).toString();
        } catch (JSONException e) {
            return "{}";
        }
    }

    static Taste fromJson(String s) {
        Taste t = new Taste();
        try {
            JSONObject o = new JSONObject(s);
            JSONObject w = o.optJSONObject("genres");
            if (w != null) {
                for (Iterator<String> it = w.keys(); it.hasNext(); ) {
                    String k = it.next();
                    t.genreWeight.put(k, w.optDouble(k, 0));
                }
            }
            JSONArray l = o.optJSONArray("liked"), d = o.optJSONArray("disliked");
            if (l != null) for (int i = 0; i < l.length(); i++) t.liked.add(l.optString(i));
            if (d != null) for (int i = 0; i < d.length(); i++) t.disliked.add(d.optString(i));
        } catch (JSONException ignored) {
            // a damaged file starts afresh
        }
        return t;
    }
}
