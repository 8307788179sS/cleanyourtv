package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

public class ForYouServicesTest {

    private static Map<Integer, String> providers() {
        Map<Integer, String> p = new LinkedHashMap<>();
        p.put(8, "Netflix");
        p.put(175, "Netflix Kids");
        p.put(119, "Amazon Prime Video");
        p.put(2100, "Amazon Prime Video with Ads");
        p.put(232, "Zee5");
        p.put(237, "Sony Liv");
        p.put(309, "Sun Nxt");
        p.put(350, "Apple TV Plus");
        return p;
    }

    @Test
    public void onlyInstalledServicesAreFetched() {
        Map<String, String> apps = new HashMap<>();
        apps.put("com.graymatrix.did", "ZEE5");
        apps.put("com.netflix.ninja", "Netflix");
        apps.put("ar.tvplayer.tv", "TiviMate");
        Map<String, String> pkg = new HashMap<>();
        Map<Integer, String> ids = ForYou.services(providers(), apps, pkg);
        assertEquals("ZEE5", ids.get(232));
        assertEquals("Netflix", ids.get(8));
        assertFalse(ids.containsKey(175));                      // Netflix Kids is not Netflix
        assertFalse(ids.containsKey(119));                      // Prime is not installed
        assertEquals(2, ids.size());
        assertEquals("com.graymatrix.did", pkg.get("ZEE5"));
    }

    @Test
    public void aNewOttAppIsMatchedByItsName() {
        Map<String, String> apps = new HashMap<>();
        apps.put("com.suntv.sunnxt", "Sun NXT");
        apps.put("com.apple.atve.androidtv.appletv", "Apple TV");
        apps.put("tv.jarvis", "Jarvis");
        Map<String, String> pkg = new HashMap<>();
        Map<Integer, String> ids = ForYou.services(providers(), apps, pkg);
        assertEquals("Sun NXT", ids.get(309));
        assertEquals("Apple TV", ids.get(350));
        assertEquals(2, ids.size());
        assertEquals("com.suntv.sunnxt", pkg.get("Sun NXT"));
    }

    @Test
    public void youTubeAndStremioAreNotMatchedAsProviders() {
        Map<Integer, String> p = providers();
        p.put(192, "YouTube");
        Map<String, String> apps = new HashMap<>();
        apps.put("com.google.android.youtube.tv", "YouTube");
        apps.put("com.stremio.one", "Stremio");
        Map<Integer, String> ids = ForYou.services(p, apps, new HashMap<>());
        assertTrue(ids.isEmpty());
        assertEquals("com.stremio.one", ForYou.stremioPkg(apps));
        assertTrue(ForYou.skipped("com.google.android.youtube.tvmusic"));
        assertFalse(ForYou.skipped("com.stremio.one"));
    }

    @Test
    public void nicheServicesComeFirst() {
        Map<String, String> apps = new HashMap<>();
        apps.put("com.netflix.ninja", "Netflix");
        apps.put("com.graymatrix.did", "ZEE5");
        apps.put("com.suntv.sunnxt", "Sun NXT");
        Map<Integer, String> ids = ForYou.services(providers(), apps, new HashMap<>());
        Object[] order = ids.values().toArray();
        assertEquals("Sun NXT", order[0]);
        assertEquals("ZEE5", order[1]);
        assertTrue(order[order.length - 1].equals("Netflix"));
    }
}
