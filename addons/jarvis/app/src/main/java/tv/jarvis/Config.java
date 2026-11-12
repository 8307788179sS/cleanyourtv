package tv.jarvis;

import android.content.Context;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** The API key (a private file, written only through ConfigProvider by adb) and the on/off switch. */
final class Config {

    static final String KEY_FILE = "anthropic.key";

    private Config() {
    }

    static String apiKey(Context ctx) {
        File f = new File(ctx.getFilesDir(), KEY_FILE);
        if (!f.isFile() || f.length() > 512) return "";
        try {
            return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).trim();
        } catch (IOException e) {
            return "";
        }
    }

    static boolean enabled(Context ctx) {
        return ctx.getSharedPreferences("jarvis", Context.MODE_PRIVATE).getBoolean("enabled", true);
    }

    static void setEnabled(Context ctx, boolean on) {
        ctx.getSharedPreferences("jarvis", Context.MODE_PRIVATE).edit().putBoolean("enabled", on).apply();
    }
}
