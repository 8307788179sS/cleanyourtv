package tv.ambientclock;

import android.service.dreams.DreamService;

/** The screensaver: the scene, full screen, not interactive (any key wakes the TV). */
public class AmbientDream extends DreamService {

    private SceneView scene;

    @Override
    public void onAttachedToWindow() {
        super.onAttachedToWindow();
        setInteractive(false);
        setFullscreen(true);
        setScreenBright(true);
        scene = new SceneView(this);
        setContentView(scene);
    }

    @Override
    public void onDreamingStarted() {
        super.onDreamingStarted();
        scene.start();
    }

    @Override
    public void onDreamingStopped() {
        scene.stop();
        super.onDreamingStopped();
    }
}
