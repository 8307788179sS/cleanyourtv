package tv.ambientclock;

import android.app.Activity;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.WindowManager;
import android.widget.Toast;

/**
 * The scene in an ordinary activity, to try it without waiting for the screensaver. Left/Right step through
 * Real time, Dawn, Day, Dusk and Night; Back closes. adb can open a mode directly with --es mode night.
 */
public class PreviewActivity extends Activity {

    private static final String[] MODES = {null, "dawn", "day", "dusk", "night"};
    private static final String[] NAMES = {"Real time", "Dawn", "Day", "Dusk", "Night"};
    private SceneView scene;
    private int mode;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        scene = new SceneView(this);
        setContentView(scene);
        String m = getIntent().getStringExtra("mode");
        for (int i = 1; i < MODES.length; i++) if (MODES[i].equals(m)) mode = i;
        scene.force(MODES[mode]);
    }

    @Override protected void onResume() { super.onResume(); scene.start(); }
    @Override protected void onPause() { scene.stop(); super.onPause(); }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
            int step = keyCode == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : -1;
            mode = (mode + step + MODES.length) % MODES.length;
            scene.force(MODES[mode]);
            Toast.makeText(this, NAMES[mode], Toast.LENGTH_SHORT).show();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }
}
