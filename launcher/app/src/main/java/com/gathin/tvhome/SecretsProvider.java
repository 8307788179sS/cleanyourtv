package com.gathin.tvhome;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.io.FileNotFoundException;

/**
 * my-tv fork: API keys for For You, from a laptop only, into the launcher's private storage:
 * <pre>
 * adb shell content write --uri content://com.gathin.tvhome.secrets/tmdb &lt; tmdb-key.txt
 * adb shell content write --uri content://com.gathin.tvhome.secrets/omdb &lt; omdb-key.txt
 * adb shell content delete --uri content://com.gathin.tvhome.secrets/tmdb
 * </pre>
 * The manifest requires WRITE_SECURE_SETTINGS for everything (only the adb shell holds it), and the provider
 * only opens files for writing: a key can never be read back through it.
 */
public class SecretsProvider extends ContentProvider {

    private File file(Uri uri) throws FileNotFoundException {
        String name = uri.getLastPathSegment();
        if (!"tmdb".equals(name) && !"omdb".equals(name)) throw new FileNotFoundException(String.valueOf(uri));
        File dir = new File(getContext().getFilesDir(), "secrets");
        if (!dir.isDirectory() && !dir.mkdirs()) throw new FileNotFoundException("no secrets dir");
        return new File(dir, name);
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!mode.contains("w")) throw new FileNotFoundException("write only");
        return ParcelFileDescriptor.open(file(uri), ParcelFileDescriptor.MODE_WRITE_ONLY
                | ParcelFileDescriptor.MODE_CREATE | ParcelFileDescriptor.MODE_TRUNCATE);
    }

    @Override
    public int delete(Uri uri, String selection, String[] args) {
        try {
            return file(uri).delete() ? 1 : 0;
        } catch (FileNotFoundException e) {
            return 0;
        }
    }

    @Override public boolean onCreate() { return true; }
    @Override public String getType(Uri uri) { return null; }
    @Override public Cursor query(Uri uri, String[] p, String s, String[] a, String o) { return null; }
    @Override public Uri insert(Uri uri, ContentValues values) { return null; }
    @Override public int update(Uri uri, ContentValues v, String s, String[] a) { return 0; }
}
