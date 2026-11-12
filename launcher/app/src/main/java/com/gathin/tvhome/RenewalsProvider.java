package com.gathin.tvhome;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.LocalDate;
import java.util.Map;

/**
 * my-tv fork: the streaming apps' expiry rows for the Ambient Clock screensaver (read, no permission: names,
 * dates and colours only), and the laptop door for setting them (write, adb only):
 * <pre>
 * adb shell content query --uri content://com.gathin.tvhome.renewals/subscriptions
 * adb shell content write --uri content://com.gathin.tvhome.renewals/renewals.json &lt; renewals.json
 *   {"Netflix": {"date": "2026-11-20", "cycle": "monthly"}, "Prime Video": {"date": "2027-06-01", "cycle": "yearly"}}
 * </pre>
 */
public class RenewalsProvider extends ContentProvider {

    static final Uri URI = Uri.parse("content://com.gathin.tvhome.renewals/subscriptions");
    private static final String[] COLUMNS = {"name", "colour", "renews", "renews_line", "days_left", "countdown", "app"};
    private HandlerThread io;

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] args, String sort) {
        if (!"/subscriptions".equals(uri.getPath())) return null;
        MatrixCursor c = new MatrixCursor(COLUMNS);
        LocalDate today = LocalDate.now();
        for (Renewals.Row r : Renewals.rows(getContext())) {
            Map<String, Object> m = Renewals.cursorRow(r, today);
            c.addRow(new Object[] {m.get("name"), m.get("colour"), m.get("renews"), m.get("renews_line"),
                    m.get("days_left"), m.get("countdown"), m.get("app")});
        }
        c.setNotificationUri(getContext().getContentResolver(), URI);
        return c;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        // Writing needs WRITE_SECURE_SETTINGS (the manifest's writePermission): only the adb shell.
        if (!"/renewals.json".equals(uri.getPath()) || !mode.contains("w")) throw new FileNotFoundException("write only");
        File in = new File(getContext().getCacheDir(), "renewals.in");
        try {
            return ParcelFileDescriptor.open(in, ParcelFileDescriptor.MODE_WRITE_ONLY | ParcelFileDescriptor.MODE_CREATE
                    | ParcelFileDescriptor.MODE_TRUNCATE, handler(), e -> {
                        try {
                            Renewals.importJson(getContext(), new String(Files.readAllBytes(in.toPath()), StandardCharsets.UTF_8));
                        } catch (IOException ignored) {
                            // nothing changed
                        } finally {
                            //noinspection ResultOfMethodCallIgnored
                            in.delete();
                        }
                    });
        } catch (IOException e) {
            throw new FileNotFoundException(e.getMessage());
        }
    }

    private synchronized Handler handler() {
        if (io == null) {
            io = new HandlerThread("renewals");
            io.start();
        }
        return new Handler(io.getLooper());
    }

    @Override public boolean onCreate() { return true; }
    @Override public String getType(Uri uri) { return null; }
    @Override public Uri insert(Uri uri, ContentValues v) { return null; }
    @Override public int delete(Uri uri, String s, String[] a) { return 0; }
    @Override public int update(Uri uri, ContentValues v, String s, String[] a) { return 0; }
}
