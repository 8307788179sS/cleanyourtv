package tv.jarvis;

import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.util.Locale;

/**
 * Claude's answer: what to say, and at most one action from a fixed whitelist. Anything else in the action
 * (an unknown type, a missing field, a level out of range) is dropped, so the model can never make the TV do
 * something outside the list. Pure Java with org.json, tested on the JVM.
 */
final class Reply {

    enum Type { NONE, OPEN_APP, MEDIA, VOLUME, HOME, SCREENSAVER }

    final String say;
    final Type type;
    final String app;     // OPEN_APP: the app's name as spoken
    final String key;     // MEDIA: play_pause, play, pause, next, previous
    final String op;      // VOLUME: up, down, set, mute, unmute
    final int level;      // VOLUME set: 0..100

    private Reply(String say, Type type, String app, String key, String op, int level) {
        this.say = say;
        this.type = type;
        this.app = app;
        this.key = key;
        this.op = op;
        this.level = level;
    }

    static Reply sayOnly(String say) {
        return new Reply(say, Type.NONE, null, null, null, -1);
    }

    /**
     * Reads {"say": "...", "action": {...} | null}. The model is asked for exactly that; if it wraps the JSON in
     * text, the first {...} object is used; if there is none at all, the whole text is what to say.
     */
    static Reply parse(String text) {
        String t = text == null ? "" : text.trim();
        int start = t.indexOf('{');
        if (start < 0) return sayOnly(t);
        JSONObject o;
        try {
            o = (JSONObject) new JSONTokener(t.substring(start)).nextValue();
        } catch (JSONException | ClassCastException e) {
            return sayOnly(t);
        }
        String say = o.optString("say", "").trim();
        JSONObject a = o.optJSONObject("action");
        if (a == null) return sayOnly(say);
        String type = a.optString("type", "").trim().toLowerCase(Locale.ROOT);
        switch (type) {
            case "open_app": {
                String app = a.optString("app", "").trim();
                if (app.isEmpty() || app.length() > 60) return sayOnly(say);
                return new Reply(say, Type.OPEN_APP, app, null, null, -1);
            }
            case "media": {
                String key = a.optString("key", "").trim().toLowerCase(Locale.ROOT);
                if (!key.matches("play_pause|play|pause|next|previous")) return sayOnly(say);
                return new Reply(say, Type.MEDIA, null, key, null, -1);
            }
            case "volume": {
                String op = a.optString("op", "").trim().toLowerCase(Locale.ROOT);
                if (!op.matches("up|down|set|mute|unmute")) return sayOnly(say);
                int level = -1;
                if (op.equals("set")) {
                    level = a.optInt("level", -1);
                    if (level < 0 || level > 100) return sayOnly(say);
                }
                return new Reply(say, Type.VOLUME, null, null, op, level);
            }
            case "home":
                return new Reply(say, Type.HOME, null, null, null, -1);
            case "screensaver":
                return new Reply(say, Type.SCREENSAVER, null, null, null, -1);
            default:
                return sayOnly(say);
        }
    }
}
