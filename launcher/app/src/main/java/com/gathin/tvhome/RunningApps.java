package com.gathin.tvhome;

import android.app.ActivityManager;
import android.app.AppOpsManager;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.media.AudioManager;
import android.os.Build;
import android.os.Process;
import android.os.SystemClock;
import android.util.LruCache;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * my-tv fork: the stats pill's running-apps panel. Lists the apps opened since the TV started, most recent first,
 * and closes them with killBackgroundProcesses.
 *
 * An app cannot see other apps' processes on Android 7 and later (/proc is mounted hidepid=2 and
 * getRunningAppProcesses returns only the caller), so "still running" is approximated: an app used since boot that
 * this panel has not closed since its last use. One the system already stopped to free memory may still be listed;
 * closing it again does nothing. Everything here runs off the main thread, and only while the panel is opening or
 * closing apps.
 */
final class RunningApps {
    private RunningApps() {}

    static final class App {
        final String pkg;
        final CharSequence label;
        final Drawable icon;

        App(String pkg, CharSequence label, Drawable icon) {
            this.pkg = pkg;
            this.label = label;
            this.icon = icon;
        }
    }

    /** Never listed or closed: the TV's own picture path (Live TV, HDMI, tuners), Play Services and system UI. */
    private static final Set<String> NEVER = new HashSet<>(Arrays.asList(
            "com.apps.livetv", "com.apps.passthrough", "com.apps.atv", "com.apps.dtv",
            "com.google.android.gms", "com.google.android.gsf",
            "com.android.systemui", "com.android.settings", "com.android.tv.settings", "com.apps.tvsettings"));

    // UsageEvents.Event.FOREGROUND_SERVICE_START / _STOP, API 29; older TVs never report them.
    private static final int FGS_START = 19;
    private static final int FGS_STOP = 20;

    /** Package -> when this panel closed it. Hidden until it is opened again after that. */
    private static final Map<String, Long> closedAt = new HashMap<>();
    private static final LruCache<String, Drawable> icons = new LruCache<>(32);

    static boolean hasUsageAccess(Context context) {
        AppOpsManager ops = context.getSystemService(AppOpsManager.class);
        if (ops == null) return false;
        int mode = Build.VERSION.SDK_INT >= 29
                ? ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.getPackageName())
                : checkOpLegacy(ops, context);
        return mode == AppOpsManager.MODE_ALLOWED;
    }

    @SuppressWarnings("deprecation")
    private static int checkOpLegacy(AppOpsManager ops, Context context) {
        return ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.getPackageName());
    }

    /** The apps to show, most recently used first; null without usage access. Off the main thread. */
    static List<App> list(Context context, String liveTvPackage) {
        if (!hasUsageAccess(context)) return null;
        UsageStatsManager usm = context.getSystemService(UsageStatsManager.class);
        if (usm == null) return null;
        long now = System.currentTimeMillis();
        long boot = now - SystemClock.elapsedRealtime();
        Map<String, Long> lastUsed = new HashMap<>();
        Set<String> services = new HashSet<>();   // "package/class" of foreground services still running
        UsageEvents events = usm.queryEvents(boot, now);
        UsageEvents.Event e = new UsageEvents.Event();
        while (events.hasNextEvent()) {
            events.getNextEvent(e);
            int type = e.getEventType();
            String pkg = e.getPackageName();
            if (pkg == null) continue;
            if (type == UsageEvents.Event.MOVE_TO_FOREGROUND) lastUsed.put(pkg, e.getTimeStamp());
            else if (type == FGS_START) services.add(pkg + "/" + e.getClassName());
            else if (type == FGS_STOP) services.remove(pkg + "/" + e.getClassName());
        }
        Set<String> withService = new HashSet<>();
        for (String s : services) withService.add(s.substring(0, s.indexOf('/')));

        PackageManager pm = context.getPackageManager();
        Set<String> keyboards = keyboards(context);
        List<Map.Entry<String, Long>> recent = new ArrayList<>(lastUsed.entrySet());
        Collections.sort(recent, (a, b) -> Long.compare(b.getValue(), a.getValue()));
        List<App> apps = new ArrayList<>();
        for (Map.Entry<String, Long> entry : recent) {
            String pkg = entry.getKey();
            Long closed;
            synchronized (closedAt) {
                closed = closedAt.get(pkg);
            }
            if (closed != null && closed >= entry.getValue()) continue;
            ApplicationInfo info;
            try {
                info = pm.getApplicationInfo(pkg, 0);
            } catch (PackageManager.NameNotFoundException ex) {
                continue;   // uninstalled, or not visible to the launcher
            }
            if (!info.enabled || isProtected(context, pkg, info, liveTvPackage, keyboards)) continue;
            Drawable icon = icons.get(pkg);
            if (icon == null) {
                icon = info.loadIcon(pm);
                icons.put(pkg, icon);
            }
            apps.add(new App(pkg, info.loadLabel(pm), icon));
        }
        // An app playing audio is never offered. Android does not tell other apps who is playing, but playing in
        // the background needs a foreground service: keep those; with none, keep the app used last.
        AudioManager audio = context.getSystemService(AudioManager.class);
        // isMusicActive only: getActivePlaybackConfigurations lists every registered player, idle SoundPools too
        // (every app has one), and the started/idle state is hidden from apps.
        boolean playing = audio != null && audio.isMusicActive();
        if (playing && !apps.isEmpty()) {
            boolean anyService = false;
            for (int i = apps.size() - 1; i >= 0; i--) {
                if (withService.contains(apps.get(i).pkg)) {
                    apps.remove(i);
                    anyService = true;
                }
            }
            if (!anyService && !apps.isEmpty()) apps.remove(0);
        }
        return apps;
    }

    private static boolean isProtected(Context context, String pkg, ApplicationInfo info, String liveTvPackage,
                                       Set<String> keyboards) {
        if (pkg.equals(context.getPackageName()) || NEVER.contains(pkg) || pkg.equals(liveTvPackage)) return true;
        if (pkg.startsWith("com.realtek.")) return true;
        boolean system = (info.flags & (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0;
        if (system && pkg.startsWith("com.android.")) return true;
        if (keyboards.contains(pkg)) return true;
        String name = pkg.toLowerCase(Locale.ROOT);
        // Remote and Bluetooth pairing services (com.google.android.tv.remote.service, com.apps.bluetoothremote).
        return name.contains("remote") || name.contains("bluetooth") || name.contains("inputmethod");
    }

    private static Set<String> keyboards(Context context) {
        Set<String> out = new HashSet<>();
        InputMethodManager imm = context.getSystemService(InputMethodManager.class);
        if (imm != null) {
            for (InputMethodInfo info : imm.getInputMethodList()) out.add(info.getPackageName());
        }
        return out;
    }

    /** Closes one app's background processes and hides it until it is used again. Off the main thread. */
    static void close(Context context, String pkg) {
        ActivityManager am = context.getSystemService(ActivityManager.class);
        if (am != null) {
            try {
                am.killBackgroundProcesses(pkg);
            } catch (SecurityException ignored) {
                // KILL_BACKGROUND_PROCESSES is a normal permission; a firmware that refuses it leaves the app running
            }
        }
        synchronized (closedAt) {
            closedAt.put(pkg, System.currentTimeMillis());
        }
    }
}
