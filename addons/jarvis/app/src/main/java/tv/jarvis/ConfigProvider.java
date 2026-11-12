package tv.jarvis;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.ParcelFileDescriptor;
import android.os.Process;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * The door for the API key, from a laptop only:
 * <pre>
 * adb shell content write --uri content://tv.jarvis.config/key &lt; jarvis-key.txt
 * adb shell content call --uri content://tv.jarvis.config --method status
 * adb shell content call --uri content://tv.jarvis.config --method clear_key
 * </pre>
 * Writing needs WRITE_SECURE_SETTINGS (the manifest's writePermission), which only the adb shell holds; the key
 * can never be read back through it, and status says only whether one is set.
 */
public class ConfigProvider extends ContentProvider {

    private HandlerThread io;

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!"/key".equals(uri.getPath()) || !mode.contains("w")) throw new FileNotFoundException("write-only: /key");
        File staging = new File(getContext().getCacheDir(), "key.in");
        try {
            return ParcelFileDescriptor.open(staging, ParcelFileDescriptor.MODE_WRITE_ONLY
                    | ParcelFileDescriptor.MODE_CREATE | ParcelFileDescriptor.MODE_TRUNCATE, handler(), e -> {
                        try {
                            String key = new String(Files.readAllBytes(staging.toPath()), StandardCharsets.UTF_8).trim();
                            if (key.startsWith("sk-ant-") && key.length() < 400 && !key.contains(" ")) {
                                File out = new File(getContext().getFilesDir(), Config.KEY_FILE);
                                Files.write(out.toPath(), key.getBytes(StandardCharsets.UTF_8));
                            }
                        } catch (IOException ignored) {
                            // nothing saved
                        } finally {
                            //noinspection ResultOfMethodCallIgnored
                            staging.delete();
                        }
                    });
        } catch (IOException e) {
            throw new FileNotFoundException(e.getMessage());
        }
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        int uid = Binder.getCallingUid();
        if (uid != 2000 && uid != 0 && uid != Process.myUid()) throw new SecurityException("adb only");
        Bundle out = new Bundle();
        if ("clear_key".equals(method)) {
            //noinspection ResultOfMethodCallIgnored
            new File(getContext().getFilesDir(), Config.KEY_FILE).delete();
            out.putString("result", "key removed");
        } else {
            out.putString("result", Config.apiKey(getContext()).isEmpty() ? "no key" : "key set");
            out.putBoolean("enabled", Config.enabled(getContext()));
        }
        return out;
    }

    private synchronized Handler handler() {
        if (io == null) {
            io = new HandlerThread("jarvis-key");
            io.start();
        }
        return new Handler(io.getLooper());
    }

    @Override public boolean onCreate() { return true; }
    @Override public Cursor query(Uri u, String[] p, String s, String[] a, String o) { return null; }
    @Override public String getType(Uri u) { return null; }
    @Override public Uri insert(Uri u, ContentValues v) { return null; }
    @Override public int delete(Uri u, String s, String[] a) { return 0; }
    @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
}
