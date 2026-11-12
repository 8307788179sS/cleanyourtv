package tv.ambientclock;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;

/**
 * Offline sky maths: sunrise and sunset (NOAA's general solar equations, a few minutes accurate), where the
 * sun and moon sit on a simple arc, the moon's phase, and the scene's colours for the moment, blended
 * smoothly through night, dawn, day and dusk. Pure Java, so it runs in JVM tests.
 */
final class Sky {

    /** The scene's colours at one moment. */
    static final class Palette {
        int skyTop, skyBottom;
        int mountain, hillFar, hillMid, hillNear, pine;
        float stars;     // 0 = none, 1 = full night
        float sunGlow;   // warm glow near the horizon at dawn and dusk
    }

    // Anchor palettes: night, dawn, day, dusk. Order of fields as in Palette.
    private static final int[][] ANCHORS = {
            // skyTop,    skyBottom,  mountain,   hillFar,    hillMid,    hillNear,   pine
            {0xFF060B24, 0xFF14214F, 0xFF1A2550, 0xFF141E44, 0xFF0F1838, 0xFF0A112B, 0xFF060B1E},   // night
            {0xFF3B3A78, 0xFFF59A7A, 0xFF5B4A7E, 0xFF6A4C78, 0xFF4E3866, 0xFF35264D, 0xFF221735},   // dawn
            {0xFF4D9BE6, 0xFFBFE3FA, 0xFF6F8FB0, 0xFF5E8F84, 0xFF487A68, 0xFF33604F, 0xFF1F4236},   // day
            {0xFF2D2363, 0xFFF08A4B, 0xFF4A3466, 0xFF5A3560, 0xFF42284F, 0xFF2C1A3B, 0xFF1B0F27},   // dusk
    };
    private static final float[] STARS = {1f, 0.25f, 0f, 0.3f};
    private static final float[] GLOW = {0f, 1f, 0.15f, 1f};

    static final double SYNODIC_DAYS = 29.530588853;
    /** A known new moon: 2000-01-06 18:14 UTC, in epoch seconds. */
    private static final long NEW_MOON_EPOCH = 947182440L;

    private Sky() {
    }

    /** Local minutes of sunrise and sunset {rise, set}, or null in polar day or night. */
    static int[] riseAndSet(LocalDate date, double latitude, double longitude, ZoneId zone) {
        double g = 2 * Math.PI / 365 * (date.getDayOfYear() - 1);
        double eqTime = 229.18 * (0.000075 + 0.001868 * Math.cos(g) - 0.032077 * Math.sin(g)
                - 0.014615 * Math.cos(2 * g) - 0.040849 * Math.sin(2 * g));
        double decl = 0.006918 - 0.399912 * Math.cos(g) + 0.070257 * Math.sin(g)
                - 0.006758 * Math.cos(2 * g) + 0.000907 * Math.sin(2 * g)
                - 0.002697 * Math.cos(3 * g) + 0.00148 * Math.sin(3 * g);
        double lat = Math.toRadians(latitude);
        double cosHa = Math.cos(Math.toRadians(90.833)) / (Math.cos(lat) * Math.cos(decl))
                - Math.tan(lat) * Math.tan(decl);
        if (cosHa > 1 || cosHa < -1) return null;
        double ha = Math.toDegrees(Math.acos(cosHa));
        int offset = zone.getRules().getOffset(date.atTime(12, 0)).getTotalSeconds() / 60;
        return new int[] {
                (int) Math.round(720 - 4 * (longitude + ha) - eqTime + offset),
                (int) Math.round(720 - 4 * (longitude - ha) - eqTime + offset)};
    }

    /** Moon age as a fraction of the cycle: 0 new, 0.25 first quarter, 0.5 full, 0.75 last quarter. */
    static double moonPhase(long epochSeconds) {
        double days = (epochSeconds - NEW_MOON_EPOCH) / 86400.0;
        double p = (days / SYNODIC_DAYS) % 1.0;
        return p < 0 ? p + 1 : p;
    }

    /** Lit fraction of the disc, 0..1. */
    static double illumination(double phase) {
        return (1 - Math.cos(2 * Math.PI * phase)) / 2;
    }

    /**
     * Where the sun is between rising (0) and setting (1), or outside 0..1 when it is down.
     * Minutes are local minutes of the day.
     */
    static double sunProgress(double minute, int rise, int set) {
        return (minute - rise) / (double) (set - rise);
    }

    /**
     * Where the moon is on its arc, 0 rising to 1 setting, outside when down. The moon trails the sun by
     * phase x 24 h: new moon rises with the sun, full moon rises at sunset.
     */
    static double moonProgress(double minute, int rise, int set, double phase) {
        double lag = phase * 24 * 60;
        double m = minute - lag;
        double day = set - rise;
        // Bring the moon's day to the window around now.
        double p = (m - rise) / day;
        double period = 24 * 60 / day;
        while (p < -0.5 * period) p += period;
        while (p > 1 + 0.5 * period) p -= period;
        return p;
    }

    /** Height on the arc for a progress 0..1: 0 at the horizon, 1 at the top. */
    static double arcHeight(double progress) {
        return Math.sin(Math.PI * Math.max(0, Math.min(1, progress)));
    }

    /**
     * The palette at this minute. Night until an hour before sunrise, dawn around sunrise, day from 40 minutes
     * after it until 40 minutes before sunset, dusk around sunset, night again an hour after it.
     */
    static Palette palette(double minute, int rise, int set) {
        // Weights over the four anchors.
        double[] w = new double[4];
        if (minute < rise - 60 || minute > set + 60) {
            w[0] = 1;
        } else if (minute < rise) {                      // night -> dawn
            double t = smooth((minute - (rise - 60)) / 60.0);
            w[0] = 1 - t; w[1] = t;
        } else if (minute < rise + 40) {                 // dawn -> day
            double t = smooth((minute - rise) / 40.0);
            w[1] = 1 - t; w[2] = t;
        } else if (minute < set - 40) {
            w[2] = 1;
        } else if (minute < set) {                       // day -> dusk
            double t = smooth((minute - (set - 40)) / 40.0);
            w[2] = 1 - t; w[3] = t;
        } else {                                         // dusk -> night
            double t = smooth((minute - set) / 60.0);
            w[3] = 1 - t; w[0] = t;
        }
        Palette p = new Palette();
        int[] mix = new int[7];
        for (int f = 0; f < 7; f++) {
            double a = 0, r = 0, g = 0, b = 0;
            for (int k = 0; k < 4; k++) {
                int c = ANCHORS[k][f];
                a += w[k] * ((c >>> 24) & 0xFF);
                r += w[k] * ((c >> 16) & 0xFF);
                g += w[k] * ((c >> 8) & 0xFF);
                b += w[k] * (c & 0xFF);
            }
            mix[f] = ((int) Math.round(a) << 24) | ((int) Math.round(r) << 16) | ((int) Math.round(g) << 8) | (int) Math.round(b);
        }
        p.skyTop = mix[0]; p.skyBottom = mix[1]; p.mountain = mix[2]; p.hillFar = mix[3];
        p.hillMid = mix[4]; p.hillNear = mix[5]; p.pine = mix[6];
        double stars = 0, glow = 0;
        for (int k = 0; k < 4; k++) {
            stars += w[k] * STARS[k];
            glow += w[k] * GLOW[k];
        }
        p.stars = (float) stars;
        p.sunGlow = (float) glow;
        return p;
    }

    /** "night", "dawn", "day" or "dusk": the largest part of the blend, for the forced previews. */
    static double previewMinute(String mode, int rise, int set) {
        switch (mode) {
            case "dawn": return rise - 10;
            case "day": return (rise + set) / 2.0 - 90;
            case "dusk": return set + 5;
            case "night": return set + 180;
            default: return -1;
        }
    }

    static double minuteOfDay(ZonedDateTime t) {
        return t.getHour() * 60 + t.getMinute() + t.getSecond() / 60.0;
    }

    private static double smooth(double t) {
        t = Math.max(0, Math.min(1, t));
        return t * t * (3 - 2 * t);
    }
}
