package tv.ambientclock;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.Process;

/**
 * Set the name and place from a laptop instead of typing with the remote. adb (shell) or root only:
 * <pre>
 * adb shell content call --uri content://tv.ambientclock.config --method set \
 *     --extra name:s:"Your Name" --extra city:s:"Your City" --extra lat:d:28.61 --extra lon:d:77.21
 * </pre>
 * Nothing is readable through it.
 */
public class ConfigProvider extends ContentProvider {

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        int uid = Binder.getCallingUid();
        if (uid != 2000 && uid != 0 && uid != Process.myUid()) throw new SecurityException("adb only");
        Bundle out = new Bundle();
        if (!"set".equals(method) || extras == null) {
            out.putString("result", "use --method set with name, city, lat, lon, clock24");
            return out;
        }
        Prefs p = new Prefs(getContext());
        if (extras.containsKey("name")) p.setName(extras.getString("name", ""));
        if (extras.containsKey("city") && extras.containsKey("lat") && extras.containsKey("lon")) {
            p.setPlace(extras.getString("city", ""), extras.getDouble("lat"), extras.getDouble("lon"));
        }
        if (extras.containsKey("clock24")) p.setClock24(extras.getBoolean("clock24"));
        out.putString("result", "saved");
        return out;
    }

    @Override public boolean onCreate() { return true; }
    @Override public Cursor query(Uri u, String[] p, String s, String[] a, String o) { return null; }
    @Override public String getType(Uri u) { return null; }
    @Override public Uri insert(Uri u, ContentValues v) { return null; }
    @Override public int delete(Uri u, String s, String[] a) { return 0; }
    @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
}
