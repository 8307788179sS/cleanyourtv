package com.gathin.tvhome;

import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.animation.ValueAnimator;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import java.io.File;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Displays and rotates a theme's local wallpaper images while Home is visible. */
final class WallpaperPlayer {
    private final FrameLayout root;
    private final ImageView image;
    private final int backgroundColor;
    private final List<File> files;
    private final long interval;
    private final String order;
    private final SharedPreferences preferences;
    private final ExecutorService decoder = Executors.newSingleThreadExecutor();
    private final Random random = new Random();
    private final int width;
    /** config wallpaper_true_color: ARGB_8888 instead of RGB_565. */
    private final Bitmap.Config bitmapConfig;
    private final int height;
    /** wallpaper_dim as an ARGB black, painted into each picture once instead of a full-screen shade view. */
    private final int dimColor;
    /** How long the first picture fades in once decoded: 0 with animations off or reduced motion. */
    private final long fadeMs;
    /** The picture on screen, released once the next one has been drawn. */
    private Bitmap current;
    private boolean active;
    private boolean closed;
    private boolean loading;
    private String displayed = "";
    /** wallpaper_captions: the shown picture's name from wallpapers/captions.txt; null when off or there are none. */
    private final TextView caption;
    private final Map<String, String> names;
    /** wallpaper_moods: the collection's groups by time of day; empty rotates through all of it. */
    private final Map<String, Set<String>> moods;
    /** config.xml latitude and longitude for the sun's times, and today's {sunrise, sunset} once worked out. */
    private final String latitude, longitude;
    private LocalDate sunDay;
    private int[] sun;
    /** my-tv fork, wallpaper_ken_burns: a slow zoom and pan over the picture; off with animations off or reduced motion. */
    private final boolean kenBurns;
    private ObjectAnimator drift;
    /** my-tv fork, wallpaper_transition: ripple or fade between pictures; null for an instant swap. */
    private final WallpaperTransition transition;

    WallpaperPlayer(Context context, FrameLayout root, Config config) {
        this.root = root;
        backgroundColor = config.backgroundColor;
        files = new ArrayList<>(config.wallpapers);
        interval = config.wallpaperRotationMs;
        bitmapConfig = config.wallpaperTrueColor ? Bitmap.Config.ARGB_8888 : Bitmap.Config.RGB_565;
        // The dim is painted into the picture (decode), so no full-screen shade layer is drawn on every frame.
        dimColor = config.wallpaperDim > 0 ? (config.wallpaperDim * 255 / 100) << 24 : 0;
        boolean motion = config.animations && !config.reducedMotion;
        boolean transitions = motion && (WallpaperTransition.RIPPLE.equals(config.wallpaperTransition)
                || WallpaperTransition.FADE.equals(config.wallpaperTransition));
        fadeMs = !motion ? 0 : transitions ? 700 : 200;
        order = config.wallpaperOrder;
        kenBurns = config.wallpaperKenBurns && config.animations && !config.reducedMotion;
        preferences = context.getSharedPreferences("wallpaper_rotation", Context.MODE_PRIVATE);
        moods = config.wallpaperMoods;
        latitude = moods.isEmpty() ? "" : context.getString(R.string.latitude);
        longitude = moods.isEmpty() ? "" : context.getString(R.string.longitude);
        // Playback state belongs to one collection. Changing the collection starts from its first
        // picture instead of resuming a filename that belonged to the previous one.
        String collection = collectionKey(files);
        if (!collection.equals(preferences.getString("collection", ""))) {
            preferences.edit().putString("collection", collection)
                    .remove("image").remove("changed").apply();
        }
        DisplayMetrics metrics = context.getResources().getDisplayMetrics();
        width = metrics.widthPixels;
        height = metrics.heightPixels;
        image = new ImageView(context);
        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        names = config.wallpaperCaptions && config.wallpaperEnabled && !files.isEmpty()
                ? WallpaperCaptions.read(files.get(0).getParentFile()) : Collections.emptyMap();
        caption = names.isEmpty() ? null : makeCaption(context, root);
        boolean shown = config.wallpaperEnabled && !files.isEmpty();
        transition = shown && transitions && files.size() > 1
                ? new WallpaperTransition(context, config.wallpaperTransition, config.wallpaperTransitionMs) : null;
        if (shown) {
            root.addView(image, 0, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            // Right above the picture and under everything else, so the ripple never covers the tiles or the clock.
            if (transition != null) root.addView(transition, 1, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            showFirst();
        }
    }

    /**
     * my-tv fork: the picture Home opens with decodes in the background too, and fades in over the plain colour once
     * it is ready. Decoding it on the main thread, as upstream does so the first frame already has it, held Home's
     * first frame back by 750-900 ms on the SCBC R4 (Realtek, Android 11): most of a 1.9 s cold start, and of Home
     * coming up after boot. Off the main thread it runs alongside the rest of onCreate and onResume.
     */
    private void showFirst() {
        String previous = preferences.getString("image", "");
        List<File> playable = playable();
        File first = WallpaperRotation.find(playable, previous);
        if (first == null) first = WallpaperRotation.pick(playable, previous, order, random);
        if (first == null) return;
        File picked = first;
        loading = true;   // update() (Home's onResume) waits for this picture instead of decoding a second one
        decoder.execute(() -> {
            Bitmap bitmap = decode(picked);
            root.post(() -> {
                loading = false;
                if (closed) {
                    if (bitmap != null) bitmap.recycle();
                    return;
                }
                if (bitmap == null) {
                    files.remove(picked);   // unreadable or over 4K: try another, or keep the plain colour
                    showFirst();
                    return;
                }
                image.setAlpha(0f);
                show(bitmap);
                image.animate().alpha(1f).setDuration(fadeMs).start();
                displayed = picked.getName();
                showCaption(false);
                if (!displayed.equals(previous)) {
                    preferences.edit().putString("image", displayed)
                            .putLong("changed", System.currentTimeMillis()).apply();
                }
                if (active) update();   // a rotation that fell due while the first picture decoded
            });
        });
    }

    void start() {
        active = true;
        if (drift != null && drift.isPaused()) drift.resume();
        update();
        scheduleFastTick();
    }

    /**
     * my-tv fork: Home's minute tick drives update(), so an interval under a minute (Wallpaper effects, 30 s) gets
     * its own timer, only while Home is on screen.
     */
    private final Runnable fastTick = () -> {
        update();
        scheduleFastTick();
    };

    private void scheduleFastTick() {
        root.removeCallbacks(fastTick);
        if (active && !closed && interval > 0 && interval < 60_000L) root.postDelayed(fastTick, interval);
    }

    void stop() {
        root.removeCallbacks(fastTick);
        active = false;
        if (transition != null) transition.finish();
        if (drift != null) drift.pause();   // no frames while Home is hidden
    }

    /**
     * Ken Burns: from wherever the picture is now, it zooms towards 108% or 118% while it pans to the other side,
     * over 40 s, then back. Starting from the current pose means a new picture (or the end of a ripple) never jumps.
     * Every pose stays inside the margin its zoom leaves, so an edge never shows. It is the ImageView's scale and
     * translation only: the GPU recomposes the same texture, nothing is decoded or redrawn.
     */
    private void startDrift() {
        stopDrift();
        float low = 1.08f, high = 1.18f;
        float s0 = image.getScaleX(), x0 = image.getTranslationX(), y0 = image.getTranslationY();
        float roomX = width * (low - 1f) / 2f * 0.9f, roomY = height * (low - 1f) / 2f * 0.9f;
        float side = x0 > 0 ? -1 : x0 < 0 ? 1 : (random.nextBoolean() ? 1 : -1);
        float x = side * roomX * (0.5f + random.nextFloat() * 0.5f);
        float y = (random.nextFloat() * 2f - 1f) * roomY;
        float to = s0 < (low + high) / 2f ? high - random.nextFloat() * 0.02f : low;
        drift = ObjectAnimator.ofPropertyValuesHolder(image,
                PropertyValuesHolder.ofFloat(View.SCALE_X, s0, to),
                PropertyValuesHolder.ofFloat(View.SCALE_Y, s0, to),
                PropertyValuesHolder.ofFloat(View.TRANSLATION_X, x0, x),
                PropertyValuesHolder.ofFloat(View.TRANSLATION_Y, y0, y));
        drift.setDuration(40_000);
        drift.setRepeatCount(ValueAnimator.INFINITE);
        drift.setRepeatMode(ValueAnimator.REVERSE);
        drift.setInterpolator(new AccelerateDecelerateInterpolator());
        drift.start();
        if (!active) drift.pause();
    }

    private void stopDrift() {
        if (drift == null) return;
        drift.cancel();
        drift = null;
    }

    /** Drops the wallpaper texture when Home is hidden and Android asks the process to free memory. */
    void releaseForMemoryPressure() {
        if (current == null) return;
        if (transition != null) transition.finish();
        stopDrift();
        image.setImageDrawable(null);
        // The renderer may still have a queued frame that references this hardware bitmap. Drop our references and
        // let Android reclaim its native buffer after rendering releases it instead of recycling it mid-frame.
        current = null;
        displayed = "";
        root.setBackgroundColor(backgroundColor);
    }

    /** The pictures the rotation picks from now: wallpaper_moods' group for the time of day, or the whole collection. */
    private List<File> playable() {
        if (moods.isEmpty()) return files;
        LocalDateTime now = LocalDateTime.now();
        if (!now.toLocalDate().equals(sunDay)) {
            sunDay = now.toLocalDate();
            sun = WallpaperMood.sun(sunDay, latitude, longitude, ZoneId.systemDefault());
        }
        return WallpaperMood.select(files, moods, WallpaperMood.timeOfDay(now.getHour() * 60 + now.getMinute(), sun[0], sun[1]));
    }

    void close() {
        root.removeCallbacks(fastTick);
        active = false;
        closed = true;
        if (transition != null) transition.finish();
        stopDrift();
        decoder.shutdownNow();
    }

    void update() {
        if (!active || closed || loading || files.isEmpty()) return;
        String previous = preferences.getString("image", "");
        // A picture outside the time of day's group (the group changed) is replaced at once, not after the interval.
        List<File> playable = playable();
        File selected = WallpaperRotation.find(playable, previous);
        long changed = preferences.getLong("changed", 0);
        if (selected == null || WallpaperRotation.due(changed, System.currentTimeMillis(), interval)) {
            selected = WallpaperRotation.pick(playable, previous, order, random);
        }
        if (selected == null || selected.getName().equals(displayed)) return;
        File next = selected;
        loading = true;
        decoder.execute(() -> {
            Bitmap bitmap = decode(next);
            root.post(() -> {
                loading = false;
                if (closed || !active) {
                    if (bitmap != null) bitmap.recycle();
                    return;
                }
                if (bitmap == null) {
                    files.remove(next);
                    Log.w("TvHome.Wallpaper", "Skipping unreadable image: " + next.getName());
                    update();
                    return;
                }
                show(bitmap);
                displayed = next.getName();
                showCaption(true);
                if (!displayed.equals(previous) || changed == 0) {
                    preferences.edit().putString("image", displayed)
                            .putLong("changed", System.currentTimeMillis()).apply();
                }
            });
        });
    }

    /**
     * Small light text under the top-right buttons, above everything else and never focusable. It sits where the
     * top bar ends in every layout, so it does not cover the clock, the stats line or the tiles.
     */
    private static TextView makeCaption(Context context, FrameLayout root) {
        float dp = context.getResources().getDisplayMetrics().density;
        TextView text = new TextView(context);
        text.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        text.setTextColor(0xD9FFFFFF);
        text.setShadowLayer(6 * dp, 0, dp, 0xCC000000);
        text.setSingleLine(true);
        text.setEllipsize(TextUtils.TruncateAt.END);
        text.setMaxWidth(Math.round(520 * dp));
        text.setFocusable(false);
        text.setAlpha(0f);
        try {
            text.setTypeface(UiFont.get(context, R.string.font_regular));
        } catch (Exception ignored) {
            // the system font is fine
        }
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
        params.topMargin = Math.round(110 * dp);
        params.setMarginEnd(Math.round(62 * dp));
        root.addView(text, params);
        return text;
    }

    /** The displayed picture's name, faded across a change; a picture without a name hides the caption. */
    private void showCaption(boolean fade) {
        if (caption == null) return;
        String name = names.get(displayed);
        caption.animate().cancel();
        if (name == null) {
            caption.setAlpha(0f);
            return;
        }
        caption.setContentDescription(name);
        if (!fade || caption.getAlpha() == 0f) {
            caption.setText(name);
            caption.setAlpha(1f);
            return;
        }
        caption.animate().alpha(0f).setDuration(250).withEndAction(() -> {
            caption.setText(name);
            caption.animate().alpha(1f).setDuration(350).start();
        }).start();
    }

    /** Names plus sizes: enough to notice a different collection without hashing every image. */
    private static String collectionKey(List<File> images) {
        StringBuilder key = new StringBuilder();
        for (File file : images) key.append(file.getName()).append(':').append(file.length()).append(';');
        return key.toString();
    }

    /** Puts a picture on screen and releases the previous one after a frame has drawn the new one. */
    private void show(Bitmap bitmap) {
        Bitmap old = current;
        current = bitmap;
        // The wallpaper covers the whole root; avoid drawing the fallback colour under it.
        root.setBackground(null);
        if (transition != null && active && old != null && old != bitmap) {
            transition.finish();   // a ripple still playing ends first
            // Both pictures hold the pose Ken Burns left the old one in while the ripple plays over it.
            stopDrift();
            transition.setScaleX(image.getScaleX());
            transition.setScaleY(image.getScaleY());
            transition.setTranslationX(image.getTranslationX());
            transition.setTranslationY(image.getTranslationY());
            image.setImageBitmap(bitmap);
            transition.play(old, bitmap, () -> {
                if (kenBurns && !closed) startDrift();
                image.postDelayed(old::recycle, 500);
            });
            return;
        }
        image.setImageBitmap(bitmap);
        if (kenBurns) startDrift();   // each new picture drifts its own way
        if (old != null && old != bitmap) image.postDelayed(old::recycle, 500);
    }

    private Bitmap decode(File file) {
        try {
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getPath(), options);
            int width = options.outWidth, height = options.outHeight;
            if (width <= 0 || height <= 0) return null;
            int sample = WallpaperSize.sampleSize(width, height, this.width, this.height);
            if (!WallpaperSize.accepted(width / sample, height / sample)) return null;
            options.inJustDecodeBounds = false;
            options.inSampleSize = sample;
            int[] scale = WallpaperSize.coverScale(width / sample, height / sample, this.width, this.height);
            if (scale != null) {
                options.inScaled = true;
                options.inDensity = scale[0];
                options.inTargetDensity = scale[1];
            }
            options.inPreferredConfig = bitmapConfig;
            options.inMutable = dimColor != 0;
            Bitmap decoded = BitmapFactory.decodeFile(file.getPath(), options);
            if (decoded == null) return null;
            if (dimColor != 0) new Canvas(decoded).drawColor(dimColor);
            // One copy in GPU memory instead of a software bitmap plus its texture; the decode stays off the UI
            // thread for rotations, and Home's return no longer uploads 4-8 MB to the GPU.
            Bitmap gpu = decoded.copy(Bitmap.Config.HARDWARE, false);
            if (gpu == null) return decoded;
            decoded.recycle();
            return gpu;
        } catch (Exception | OutOfMemoryError failure) {
            return null;
        }
    }
}
