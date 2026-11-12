package tv.jarvis;

import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.database.Cursor;
import android.media.AudioManager;
import android.net.Uri;
import android.os.SystemClock;
import android.view.KeyEvent;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** The whitelist's hands: each action is a plain Android call. Nothing here takes a command from the model. */
final class Actions {

    private static final Uri RENEWALS = Uri.parse("content://tv.subscriptions.addon.data/subscriptions");

    static final class App {
        final String label;
        final String pkg;

        App(String label, String pkg) {
            this.label = label;
            this.pkg = pkg;
        }
    }

    private Actions() {
    }

    /** Apps with a TV launcher entry, by label. */
    static List<App> apps(Context ctx) {
        PackageManager pm = ctx.getPackageManager();
        List<App> out = new ArrayList<>();
        Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER);
        for (ResolveInfo r : pm.queryIntentActivities(i, 0)) {
            String pkg = r.activityInfo.packageName;
            if (pkg.equals(ctx.getPackageName())) continue;
            out.add(new App(r.loadLabel(pm).toString(), pkg));
        }
        return out;
    }

    /** What Claude needs to know about the TV, in a few lines. No names, accounts or locations. */
    static String context(Context ctx) {
        StringBuilder b = new StringBuilder();
        b.append("Local time: ").append(LocalDateTime.now().format(DateTimeFormatter.ofPattern("EEEE d MMMM yyyy, h:mm a",
                Locale.ENGLISH))).append('\n');
        AudioManager am = ctx.getSystemService(AudioManager.class);
        if (am != null) {
            b.append("Volume: ").append(am.getStreamVolume(AudioManager.STREAM_MUSIC)).append(" of ")
                    .append(am.getStreamMaxVolume(AudioManager.STREAM_MUSIC))
                    .append(am.isStreamMute(AudioManager.STREAM_MUSIC) ? " (muted)" : "").append('\n');
        }
        b.append("Installed apps: ");
        List<App> apps = apps(ctx);
        for (int i = 0; i < apps.size(); i++) b.append(i == 0 ? "" : ", ").append(apps.get(i).label);
        b.append('\n');
        String renewals = renewals(ctx);
        b.append("Subscription renewals: ").append(renewals.isEmpty() ? "none known" : renewals).append('\n');
        return b.toString();
    }

    private static String renewals(Context ctx) {
        StringBuilder b = new StringBuilder();
        try (Cursor c = ctx.getContentResolver().query(RENEWALS, null, null, null, null)) {
            if (c == null) return "";
            int name = c.getColumnIndexOrThrow("name"), renews = c.getColumnIndexOrThrow("renews"),
                    cycle = c.getColumnIndexOrThrow("cycle"), days = c.getColumnIndexOrThrow("days_left");
            while (c.moveToNext()) {
                b.append(b.length() == 0 ? "" : "; ").append(c.getString(name)).append(" renews ")
                        .append(c.getString(renews)).append(" (").append(c.getString(cycle)).append(", in ")
                        .append(c.getLong(days)).append(" days)");
            }
        } catch (RuntimeException ignored) {
            // the Subscriptions add-on is not installed
        }
        return b.toString();
    }

    /** Runs the action; returns a short note for the screen when it could not. */
    static String run(Context ctx, Reply r) {
        switch (r.type) {
            case OPEN_APP: {
                App a = best(apps(ctx), r.app);
                if (a == null) return "\"" + r.app + "\" naam ka app nahi mila.";
                Intent i = ctx.getPackageManager().getLeanbackLaunchIntentForPackage(a.pkg);
                if (i == null) i = ctx.getPackageManager().getLaunchIntentForPackage(a.pkg);
                if (i == null) return a.label + " khul nahi saka.";
                ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                return null;
            }
            case MEDIA: {
                int code;
                switch (r.key) {
                    case "play": code = KeyEvent.KEYCODE_MEDIA_PLAY; break;
                    case "pause": code = KeyEvent.KEYCODE_MEDIA_PAUSE; break;
                    case "next": code = KeyEvent.KEYCODE_MEDIA_NEXT; break;
                    case "previous": code = KeyEvent.KEYCODE_MEDIA_PREVIOUS; break;
                    default: code = KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE;
                }
                AudioManager am = ctx.getSystemService(AudioManager.class);
                long now = SystemClock.uptimeMillis();
                am.dispatchMediaKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0));
                am.dispatchMediaKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_UP, code, 0));
                return null;
            }
            case VOLUME: {
                AudioManager am = ctx.getSystemService(AudioManager.class);
                int s = AudioManager.STREAM_MUSIC, flags = AudioManager.FLAG_SHOW_UI;
                switch (r.op) {
                    case "up": am.adjustStreamVolume(s, AudioManager.ADJUST_RAISE, flags); break;
                    case "down": am.adjustStreamVolume(s, AudioManager.ADJUST_LOWER, flags); break;
                    case "mute": am.adjustStreamVolume(s, AudioManager.ADJUST_MUTE, flags); break;
                    case "unmute": am.adjustStreamVolume(s, AudioManager.ADJUST_UNMUTE, flags); break;
                    default:
                        int max = am.getStreamMaxVolume(s);
                        am.setStreamVolume(s, Math.max(0, Math.min(max, r.level)), flags);
                }
                return null;
            }
            case HOME:
                ctx.startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                return null;
            case SCREENSAVER:
                try {   // Android's own "start the screensaver now"
                    ctx.startActivity(new Intent().setComponent(new ComponentName("com.android.systemui",
                            "com.android.systemui.Somnambulator")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                } catch (ActivityNotFoundException | SecurityException e) {
                    Intent p = new Intent().setComponent(new ComponentName("tv.ambientclock", "tv.ambientclock.PreviewActivity"));
                    try {
                        ctx.startActivity(p.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    } catch (ActivityNotFoundException e2) {
                        return "Screensaver shuru nahi ho saka.";
                    }
                }
                return null;
            default:
                return null;
        }
    }

    /** The installed app whose label best matches what was asked: exact, then contained, then by words. */
    static App best(List<App> apps, String asked) {
        String q = norm(asked);
        if (q.isEmpty()) return null;
        for (App a : apps) if (norm(a.label).equals(q)) return a;
        for (App a : apps) {
            String l = norm(a.label);
            if (l.contains(q) || q.contains(l)) return a;
        }
        for (App a : apps) {
            for (String w : a.label.toLowerCase(Locale.ROOT).split("[^a-z0-9]+")) {
                if (w.length() >= 3 && q.contains(w)) return a;
            }
        }
        return null;
    }

    private static String norm(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }
}
