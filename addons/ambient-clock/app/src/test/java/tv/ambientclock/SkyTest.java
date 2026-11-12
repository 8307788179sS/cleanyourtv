package tv.ambientclock;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;

public class SkyTest {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    @Test
    public void sunriseAndSunsetInNorthIndiaInNovember() {
        int[] rs = Sky.riseAndSet(LocalDate.of(2026, 11, 12), 28.61, 77.21, IST);   // New Delhi
        assertNotNull(rs);
        // About 6:42 and 17:28 in New Delhi; a few minutes either way is fine.
        assertTrue("rise " + rs[0], Math.abs(rs[0] - (6 * 60 + 42)) < 12);
        assertTrue("set " + rs[1], Math.abs(rs[1] - (17 * 60 + 28)) < 12);
    }

    @Test
    public void moonPhaseMatchesAKnownFullMoon() {
        // Full moon on 2026-11-24 around 14:53 UTC.
        long full = ZonedDateTime.of(2026, 11, 24, 14, 53, 0, 0, ZoneId.of("UTC")).toEpochSecond();
        double p = Sky.moonPhase(full);
        assertEquals(0.5, p, 0.03);
        assertTrue(Sky.illumination(p) > 0.98);
    }

    @Test
    public void paletteIsNightAtMidnightAndDayAtNoon() {
        Sky.Palette night = Sky.palette(0, 400, 1040);
        Sky.Palette day = Sky.palette(720, 400, 1040);
        assertEquals(1f, night.stars, 0.001f);
        assertEquals(0f, day.stars, 0.001f);
        assertEquals(0xFF060B24, night.skyTop);
        assertEquals(0xFF4D9BE6, day.skyTop);
        // Half way through dawn the stars are fading, not gone.
        Sky.Palette dawn = Sky.palette(400 - 30, 400, 1040);
        assertTrue(dawn.stars > 0.25f && dawn.stars < 1f);
    }

    @Test
    public void sunArcIsHighestAtMidday() {
        assertEquals(0, Sky.arcHeight(0), 1e-9);
        assertEquals(1, Sky.arcHeight(0.5), 1e-9);
        assertEquals(0.5, Sky.sunProgress(720, 400, 1040), 1e-9);
    }
}
