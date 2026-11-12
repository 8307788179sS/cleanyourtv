package tv.ambientclock;

import android.content.Context;
import android.content.SharedPreferences;

/** The owner's choices, kept on the TV only (backups are off). Nothing personal is built into the app. */
final class Prefs {

    private static final String FILE = "ambient";

    final SharedPreferences p;

    Prefs(Context ctx) {
        p = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    String name() { return p.getString("name", ""); }
    String city() { return p.getString("city", ""); }
    boolean hasPlace() { return p.contains("lat") && p.contains("lon"); }
    double lat() { return Double.longBitsToDouble(p.getLong("lat", 0)); }
    double lon() { return Double.longBitsToDouble(p.getLong("lon", 0)); }
    boolean clock24() { return p.getBoolean("clock24", false); }
    boolean showRenewals() { return p.getBoolean("renewals", true); }

    void setName(String n) { p.edit().putString("name", n.trim()).apply(); }

    void setPlace(String city, double lat, double lon) {
        p.edit().putString("city", city.trim()).putLong("lat", Double.doubleToLongBits(lat))
                .putLong("lon", Double.doubleToLongBits(lon)).remove("w_at").apply();   // new place: fetch again
    }

    void setClock24(boolean on) { p.edit().putBoolean("clock24", on).apply(); }
    void setShowRenewals(boolean on) { p.edit().putBoolean("renewals", on).apply(); }

    // ---- cached weather ----
    boolean hasWeather() { return p.contains("w_temp"); }
    int temp() { return p.getInt("w_temp", 0); }
    int code() { return p.getInt("w_code", 0); }
    long weatherAt() { return p.getLong("w_at", 0); }

    void setWeather(int temp, int code) {
        p.edit().putInt("w_temp", temp).putInt("w_code", code).putLong("w_at", System.currentTimeMillis()).apply();
    }
}
