package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

public class TasteTest {

    private static Taste.Title t(String key, double rating, String... genres) {
        return s(key, rating, "Netflix", genres);
    }

    private static Taste.Title s(String key, double rating, String service, String... genres) {
        return new Taste.Title(key, key, "2020", Arrays.asList(genres), rating, 50, "", "", "", service);
    }

    @Test
    public void seedReshufflesButStaysPutWithinABoot() {
        List<Taste.Title> all = new java.util.ArrayList<>();
        for (int i = 0; i < 30; i++) all.add(t("movie:" + i, 7.0, "Drama"));
        Taste taste = new Taste();
        List<Taste.Title> plain = taste.rank(all);
        taste.seed = 41;
        List<Taste.Title> boot41 = taste.rank(all);
        assertEquals(boot41, taste.rank(all));                  // same boot, same order
        taste.seed = 42;
        assertFalse(boot41.equals(taste.rank(all)));            // next boot, new order
        assertFalse(plain.equals(boot41));
        assertEquals(30, boot41.size());
    }

    @Test
    public void spreadDealsEveryServiceIn() {
        List<Taste.Title> ranked = Arrays.asList(s("a", 9, "Netflix"), s("b", 9, "Netflix"), s("c", 9, "Netflix"),
                s("d", 9, "Netflix"), s("z", 6, "ZEE5"), s("y", 6, "SonyLIV"));
        List<Taste.Title> out = Taste.spread(ranked);
        assertEquals(6, out.size());
        assertEquals("a", out.get(0).key);
        assertEquals("ZEE5", out.get(1).service);               // ZEE5 makes the first four cards
        assertEquals("SonyLIV", out.get(2).service);
        assertEquals("b", out.get(3).key);
    }

    @Test
    public void likedGenresRiseAndDislikedTitlesVanish() {
        Taste.Title crime = t("movie:1", 7.0, "Crime");
        Taste.Title comedy = t("movie:2", 7.5, "Comedy");
        Taste.Title crime2 = t("movie:3", 6.8, "Crime", "Thriller");
        List<Taste.Title> all = Arrays.asList(crime, comedy, crime2);
        Taste taste = new Taste();
        assertEquals("movie:2", taste.rank(all).get(0).key);   // best rated first with no taste yet

        taste.like(crime);
        taste.dislike(comedy);
        List<Taste.Title> ranked = taste.rank(all);
        assertEquals(2, ranked.size());                         // the disliked title is gone
        assertFalse(ranked.contains(comedy));
        assertTrue(taste.genre("Crime") > 0);
        assertTrue(taste.genre("Comedy") < 0);
        assertEquals("movie:1", ranked.get(0).key);
    }

    @Test
    public void toRateSkipsRatedTitles() {
        Taste.Title a = t("tv:1", 8, "Drama"), b = t("tv:2", 7, "Drama"), c = t("tv:3", 6, "Drama");
        Taste taste = new Taste();
        taste.like(a);
        List<Taste.Title> next = taste.toRate(Arrays.asList(a, b, c), 12);
        assertEquals(2, next.size());
        assertFalse(next.contains(a));
    }

    @Test
    public void weightsSurviveAndAreClamped() {
        Taste taste = new Taste();
        Taste.Title x = t("movie:9", 7, "Action");
        for (int i = 0; i < 20; i++) taste.like(x);
        assertEquals(Taste.CLAMP, taste.genreWeight.get("Action"), 1e-9);
        Taste back = Taste.fromJson(taste.toJson());
        assertTrue(back.liked.contains("movie:9"));
        assertEquals(Taste.CLAMP, back.genreWeight.get("Action"), 1e-9);
        assertEquals("2020  ·  Action  ·  ★ 7.0", x.meta());
    }
}
