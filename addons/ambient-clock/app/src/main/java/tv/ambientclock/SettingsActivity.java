package tv.ambientclock;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

/** Settings and preview, over the scene itself so every change shows at once. All D-pad. */
public class SettingsActivity extends Activity {

    private static final String DREAM = "tv.ambientclock/.AmbientDream";
    private static final int[] IDLE_MINUTES = {5, 10, 15, 30, 60};

    private Prefs prefs;
    private SceneView scene;
    private LinearLayout results;
    private TextView cityValue;
    private float dp;
    private final Handler main = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        dp = getResources().getDisplayMetrics().density;
        prefs = new Prefs(this);

        FrameLayout root = new FrameLayout(this);
        scene = new SceneView(this);
        root.addView(scene);
        View dim = new View(this);
        dim.setBackgroundColor(0x80000000);
        root.addView(dim);

        ScrollView scroll = new ScrollView(this);
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackgroundResource(R.drawable.panel_bg);
        panel.setPadding(px(28), px(22), px(28), px(22));
        scroll.addView(panel);
        root.addView(scroll, new FrameLayout.LayoutParams(px(620), ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER_VERTICAL | Gravity.END));
        ((FrameLayout.LayoutParams) scroll.getLayoutParams()).rightMargin = px(40);

        TextView head = text("AMBIENT CLOCK", 13, 0xA6FFFFFF, true);
        head.setLetterSpacing(0.22f);
        panel.addView(head);

        // Name.
        EditText name = edit(prefs.name(), "Your name (shown in the greeting)");
        name.setOnEditorActionListener((v, id, e) -> {
            prefs.setName(name.getText().toString());
            scene.invalidate();
            return false;
        });
        name.setOnFocusChangeListener((v, f) -> {
            if (!f) {
                prefs.setName(name.getText().toString());
                scene.invalidate();
            }
        });
        panel.addView(name, rowParams(52, 12));

        // City.
        LinearLayout cityRow = row("City", prefs.city().isEmpty() ? "Not set" : prefs.city());
        cityValue = (TextView) cityRow.getChildAt(1);
        cityRow.setFocusable(false);
        panel.addView(cityRow, rowParams(46, 4));
        LinearLayout search = new LinearLayout(this);
        EditText query = edit("", "Search a city");
        search.addView(query, new LinearLayout.LayoutParams(0, px(50), 1f));
        TextView go = button("Search");
        LinearLayout.LayoutParams gl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, px(50));
        gl.leftMargin = px(10);
        search.addView(go, gl);
        panel.addView(search, rowParams(50, 4));
        results = new LinearLayout(this);
        results.setOrientation(LinearLayout.VERTICAL);
        panel.addView(results);
        Runnable doSearch = () -> searchCity(query.getText().toString());
        go.setOnClickListener(v -> doSearch.run());
        query.setOnEditorActionListener((v, id, e) -> {
            doSearch.run();
            return true;
        });

        // 12 / 24 hour.
        panel.addView(toggleRow("Clock", () -> prefs.clock24() ? "24-hour" : "12-hour",
                () -> prefs.setClock24(!prefs.clock24())), rowParams(46, 4));
        // Renewals.
        panel.addView(toggleRow("Renewals panel", () -> prefs.showRenewals() ? "Show" : "Hide",
                () -> prefs.setShowRenewals(!prefs.showRenewals())), rowParams(46, 4));
        // Idle time (Android's "start screensaver after").
        panel.addView(idleRow(), rowParams(46, 4));

        LinearLayout buttons = new LinearLayout(this);
        TextView preview = button("Preview");
        preview.setOnClickListener(v -> startActivity(new Intent(this, PreviewActivity.class)));
        buttons.addView(preview);
        TextView setDream = button("Set as screensaver");
        setDream.setOnClickListener(v -> setAsScreensaver());
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        sl.leftMargin = px(12);
        buttons.addView(setDream, sl);
        panel.addView(buttons, rowParams(ViewGroup.LayoutParams.WRAP_CONTENT, 16));
        TextView hint = text("In Preview, Left/Right show dawn, day, dusk and night.", 13, 0x80FFFFFF, false);
        hint.setPadding(0, px(10), 0, 0);
        panel.addView(hint);

        setContentView(root);
        preview.requestFocus();
    }

    @Override protected void onResume() { super.onResume(); scene.start(); }
    @Override protected void onPause() { scene.stop(); super.onPause(); }

    private void searchCity(String q) {
        if (q.trim().length() < 2) return;
        results.removeAllViews();
        results.addView(text("Searching...", 15, 0x99FFFFFF, false));
        new Thread(() -> {
            List<Weather.Place> found;
            try {
                found = Weather.search(q);
            } catch (Exception e) {
                found = null;
            }
            List<Weather.Place> f = found;
            main.post(() -> showResults(f));
        }, "city-search").start();
    }

    private void showResults(List<Weather.Place> found) {
        results.removeAllViews();
        if (found == null) {
            results.addView(text("No connection. Try again later.", 15, 0xFFFF8A80, false));
            return;
        }
        if (found.isEmpty()) {
            results.addView(text("No city by that name.", 15, 0x99FFFFFF, false));
            return;
        }
        for (Weather.Place p : found) {
            TextView r = button(p.name + (p.detail.isEmpty() ? "" : "  ·  " + p.detail));
            r.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            r.setOnClickListener(v -> {
                prefs.setPlace(p.name, p.lat, p.lon);
                cityValue.setText(p.name);
                results.removeAllViews();
                scene.start();   // fetches the weather for the new place
                Toast.makeText(this, "City: " + p.name, Toast.LENGTH_SHORT).show();
            });
            results.addView(r, rowParams(ViewGroup.LayoutParams.WRAP_CONTENT, 6));
        }
        results.getChildAt(0).requestFocus();
    }

    private View idleRow() {
        final int[] i = {indexOfIdle()};
        LinearLayout r = row("Start after", label(i[0]));
        r.setOnKeyListener((v, key, e) -> {
            if (key != KeyEvent.KEYCODE_DPAD_LEFT && key != KeyEvent.KEYCODE_DPAD_RIGHT) return false;
            if (e.getAction() != KeyEvent.ACTION_DOWN) return true;
            i[0] = Math.max(0, Math.min(IDLE_MINUTES.length - 1, i[0] + (key == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : -1)));
            ((TextView) r.getChildAt(1)).setText(label(i[0]));
            if (Settings.System.canWrite(this)) {
                Settings.System.putInt(getContentResolver(), Settings.System.SCREEN_OFF_TIMEOUT, IDLE_MINUTES[i[0]] * 60_000);
            } else {
                Toast.makeText(this, "Allow once from a computer:\nadb shell appops set tv.ambientclock WRITE_SETTINGS allow",
                        Toast.LENGTH_LONG).show();
            }
            return true;
        });
        return r;
    }

    private int indexOfIdle() {
        int ms = Settings.System.getInt(getContentResolver(), Settings.System.SCREEN_OFF_TIMEOUT, 15 * 60_000);
        int best = 0;
        for (int i = 0; i < IDLE_MINUTES.length; i++) {
            if (Math.abs(IDLE_MINUTES[i] * 60_000 - ms) < Math.abs(IDLE_MINUTES[best] * 60_000 - ms)) best = i;
        }
        return best;
    }

    private String label(int i) {
        return "‹   " + IDLE_MINUTES[i] + " min   ›";
    }

    private void setAsScreensaver() {
        if (checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED) {
            Settings.Secure.putString(getContentResolver(), "screensaver_components", DREAM);
            Settings.Secure.putInt(getContentResolver(), "screensaver_enabled", 1);
            Toast.makeText(this, "Ambient Clock is the screensaver now", Toast.LENGTH_LONG).show();
            return;
        }
        Toast.makeText(this, "Choose \"Ambient Clock\" in the screensaver list, or from a computer:\n"
                + "adb shell settings put secure screensaver_components " + DREAM, Toast.LENGTH_LONG).show();
        try {
            startActivity(new Intent(Settings.ACTION_DREAM_SETTINGS));
        } catch (RuntimeException ignored) {
            // no screensaver page on this firmware: the toast says what to do
        }
    }

    // ---- small view helpers ---------------------------------------------------------------------

    private interface Value { String get(); }

    private LinearLayout toggleRow(String label, Value value, Runnable flip) {
        LinearLayout r = row(label, "‹   " + value.get() + "   ›");
        View.OnClickListener act = v -> {
            flip.run();
            ((TextView) r.getChildAt(1)).setText("‹   " + value.get() + "   ›");
            scene.invalidate();
        };
        r.setOnClickListener(act);
        r.setOnKeyListener((v, key, e) -> {
            if (key != KeyEvent.KEYCODE_DPAD_LEFT && key != KeyEvent.KEYCODE_DPAD_RIGHT) return false;
            if (e.getAction() == KeyEvent.ACTION_DOWN) act.onClick(v);
            return true;
        });
        return r;
    }

    private LinearLayout row(String label, String value) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setFocusable(true);
        r.setClickable(true);
        r.setBackgroundResource(R.drawable.row_bg);
        r.setPadding(px(16), 0, px(16), 0);
        r.addView(text(label, 16, 0xB3FFFFFF, false), new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        r.addView(text(value, 17, Color.WHITE, true));
        return r;
    }

    private EditText edit(String value, String hint) {
        EditText e = new EditText(this);
        e.setText(value);
        e.setHint(hint);
        e.setHintTextColor(0x66FFFFFF);
        e.setTextColor(Color.WHITE);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        e.setSingleLine(true);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        e.setImeOptions(EditorInfo.IME_ACTION_DONE);
        e.setBackgroundResource(R.drawable.row_bg);
        e.setPadding(px(16), 0, px(16), 0);
        return e;
    }

    private TextView text(String s, int sp, int colour, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(colour);
        t.setSingleLine(true);
        t.setTypeface(Typeface.create("sans-serif-medium", bold ? Typeface.BOLD : Typeface.NORMAL));
        return t;
    }

    private TextView button(String s) {
        TextView b = text(s, 16, Color.WHITE, true);
        b.setTextColor(getColorStateList(R.color.button_text));
        b.setBackgroundResource(R.drawable.button_bg);
        b.setPadding(px(22), px(10), px(22), px(10));
        b.setFocusable(true);
        b.setClickable(true);
        b.setGravity(Gravity.CENTER);
        return b;
    }

    private LinearLayout.LayoutParams rowParams(int heightDp, int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                heightDp > 0 ? px(heightDp) : heightDp);
        lp.topMargin = px(topDp);
        return lp;
    }

    private int px(float v) {
        return Math.round(v * dp);
    }
}
