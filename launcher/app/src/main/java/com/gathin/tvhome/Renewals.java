package com.gathin.tvhome;

import android.content.Context;
import android.content.pm.PackageManager;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * my-tv fork: when each installed streaming app's subscription expires. Which apps: found by itself (installed
 * packages). When: no app shares its billing, so the owner sets each date once; a monthly, quarterly or yearly
 * plan then rolls forward by itself, a one-off ("none") shows Expired once the date passes. Stored in one small
 * JSON file on the TV. Shown only in For You and in the Ambient Clock screensaver, never on Home.
 */
final class Renewals {

    /** Known streaming apps: label, package, colour. */
    static final String[][] SERVICES = {
            {"Netflix", "com.netflix.ninja", "#E50914"},
            {"Prime Video", "com.amazon.amazonvideo.livingroom", "#00A8E1"},
            {"JioHotstar", "in.startv.hotstar", "#1F6FEB"},
            {"SonyLIV", "com.sonyliv", "#F2C230"},
            {"ZEE5", "com.graymatrix.did", "#8230C6"},
            {"Apple TV", "com.apple.atve.androidtv.appletv", "#A2AAAD"},
            {"Disney+", "com.disney.disneyplus", "#113CCF"},
            {"JioCinema", "com.jio.media.stb.ondemand", "#D9008D"},
            {"Airtel Xstream", "tv.airtel.xstream.tvapp", "#E40000"},
    };
    static final String[] CYCLES = {"monthly", "quarterly", "yearly", "none"};

    static final class Row {
        final String name, pkg;
        final int colour;
        final LocalDate expires;   // null: not set yet
        final String cycle;

        Row(String name, String pkg, int colour, LocalDate expires, String cycle) {
            this.name = name;
            this.pkg = pkg;
            this.colour = colour;
            this.expires = expires;
            this.cycle = cycle;
        }

        long daysLeft(LocalDate today) {
            return expires == null ? Long.MAX_VALUE : ChronoUnit.DAYS.between(today, expires);
        }

        /** "Expires 20 Nov", "Expired 3 Nov", "Date set karo". */
        String line(LocalDate today) {
            if (expires == null) return "Date set karo  ·  OK";
            String d = expires.format(DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH));
            if (expires.isBefore(today)) return "Expired " + d;
            return ("none".equals(cycle) ? "Expires " : "Renews ") + d;
        }

        /** "8 days", "Tomorrow", "Today", "4 Mar", "Expired", "" when unset. */
        String countdown(LocalDate today) {
            if (expires == null) return "";
            long n = daysLeft(today);
            if (n < 0) return "Expired";
            if (n == 0) return "Today";
            if (n == 1) return "Tomorrow";
            if (n < 30) return n + " days";
            return expires.format(DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH));
        }
    }

    private Renewals() {
    }

    /** A passed date moved on by whole cycles; a one-off ("none") stays where it is. */
    static LocalDate roll(LocalDate d, String cycle, LocalDate today) {
        int months = "monthly".equals(cycle) ? 1 : "quarterly".equals(cycle) ? 3 : "yearly".equals(cycle) ? 12 : 0;
        if (d == null || months == 0) return d;
        int guard = 0;
        while (d.isBefore(today) && guard++ < 1200) d = d.plusMonths(months);
        return d;
    }

    /** Installed streaming apps with their dates, soonest first, unset dates last. */
    static List<Row> rows(Context ctx) {
        JSONObject saved = load(ctx);
        LocalDate today = LocalDate.now();
        List<Row> out = new ArrayList<>();
        PackageManager pm = ctx.getPackageManager();
        for (String[] s : SERVICES) {
            boolean installed;
            try {
                installed = pm.getApplicationInfo(s[1], 0).enabled;
            } catch (PackageManager.NameNotFoundException e) {
                installed = false;
            }
            if (!installed) continue;
            JSONObject o = saved.optJSONObject(s[0]);
            LocalDate d = null;
            String cycle = "monthly";
            if (o != null) {
                cycle = o.optString("cycle", "monthly");
                try {
                    d = LocalDate.parse(o.optString("date", ""));
                } catch (RuntimeException ignored) {
                    // unset
                }
            }
            out.add(new Row(s[0], s[1], (int) Long.parseLong(s[2].substring(1), 16) | 0xFF000000, roll(d, cycle, today), cycle));
        }
        out.sort((a, b) -> Long.compare(a.daysLeft(today), b.daysLeft(today)));
        return out;
    }

    /** Sets (or with date null, clears) one service's date. */
    static void set(Context ctx, String name, LocalDate date, String cycle) {
        JSONObject saved = load(ctx);
        try {
            if (date == null) saved.remove(name);
            else saved.put(name, new JSONObject().put("date", date.toString()).put("cycle", cycle));
            ForYou.write(file(ctx), saved.toString(2));
        } catch (JSONException | IOException ignored) {
            // the old file stays
        }
        ctx.getContentResolver().notifyChange(RenewalsProvider.URI, null);
    }

    /** Replaces everything from a file written by adb; refuses anything that does not parse. */
    static boolean importJson(Context ctx, String text) {
        try {
            JSONObject in = new JSONObject(text.trim());
            JSONObject clean = new JSONObject();
            for (Iterator<String> it = in.keys(); it.hasNext(); ) {
                String k = it.next();
                JSONObject o = in.getJSONObject(k);
                LocalDate.parse(o.getString("date"));
                String c = o.optString("cycle", "monthly");
                boolean ok = false;
                for (String cy : CYCLES) ok |= cy.equals(c);
                if (!ok) return false;
                clean.put(k, new JSONObject().put("date", o.getString("date")).put("cycle", c));
            }
            ForYou.write(file(ctx), clean.toString(2));
            ctx.getContentResolver().notifyChange(RenewalsProvider.URI, null);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    static JSONObject load(Context ctx) {
        File f = file(ctx);
        try {
            return f.isFile() ? new JSONObject(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8))
                    : new JSONObject();
        } catch (IOException | JSONException e) {
            return new JSONObject();
        }
    }

    private static File file(Context ctx) {
        return new File(ForYou.dir(ctx), "renewals.json");
    }

    /** For the screensaver's map of rows. */
    static Map<String, Object> cursorRow(Row r, LocalDate today) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", r.name);
        m.put("colour", r.colour);
        m.put("renews", r.expires == null ? "" : r.expires.toString());
        m.put("renews_line", r.line(today));
        m.put("days_left", r.expires == null ? 9999L : r.daysLeft(today));
        m.put("countdown", r.countdown(today));
        m.put("app", r.pkg);
        return m;
    }
}
