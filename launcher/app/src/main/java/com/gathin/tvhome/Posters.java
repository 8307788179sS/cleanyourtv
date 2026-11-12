package com.gathin.tvhome;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.ImageView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Arrays;
import java.util.Comparator;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * my-tv fork, For You: TMDb images, small. Downloaded once at w342 (posters) or w300 (backdrops) into a disk cache
 * of at most 40 MB, decoded at the size they are shown in RGB_565, kept in a 6 MB memory cache. Two background
 * threads; an ImageView that was reused for another title meanwhile is left alone.
 */
final class Posters {

    private static final ExecutorService POOL = Executors.newFixedThreadPool(2);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final long DISK_MAX = 40L * 1024 * 1024;
    private static final LruCache<String, Bitmap> MEM = new LruCache<String, Bitmap>(6 * 1024 * 1024) {
        @Override
        protected int sizeOf(String k, Bitmap b) {
            return b.getByteCount();
        }
    };
    private static int writes;

    private Posters() {
    }

    /** Shows the poster (or backdrop) at path in iv, decoded to about w x h pixels. */
    static void load(ImageView iv, String path, boolean backdrop, int w, int h) {
        if (path == null || path.isEmpty()) {
            iv.setImageDrawable(null);
            return;
        }
        String memKey = path + "@" + w + "x" + h;
        iv.setTag(R.id.glass, memKey);   // any stable id works as a tag key
        Bitmap hit = MEM.get(memKey);
        if (hit != null) {
            iv.setImageBitmap(hit);
            return;
        }
        iv.setImageDrawable(null);
        Context app = iv.getContext().getApplicationContext();
        POOL.execute(() -> {
            Bitmap b = decode(file(app, path, backdrop), w, h);
            if (b == null) return;
            MEM.put(memKey, b);
            MAIN.post(() -> {
                if (memKey.equals(iv.getTag(R.id.glass))) iv.setImageBitmap(b);
            });
        });
    }

    /** The cached file, downloading it first if needed; null offline. Background thread. */
    private static File file(Context ctx, String path, boolean backdrop) {
        File dir = new File(ForYou.dir(ctx), "img");
        if (!dir.isDirectory()) //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        String size = backdrop ? "w300" : "w342";
        File f = new File(dir, size + path.replace('/', '_'));
        if (f.isFile() && f.length() > 0) return f;
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL("https://image.tmdb.org/t/p/" + size + path).openConnection();
            c.setConnectTimeout(8000);
            c.setReadTimeout(10000);
            if (c.getResponseCode() != 200) return null;
            File tmp = new File(dir, f.getName() + ".tmp");
            try (InputStream in = c.getInputStream(); FileOutputStream out = new FileOutputStream(tmp)) {
                byte[] buf = new byte[16 * 1024];
                int n, total = 0;
                while ((n = in.read(buf)) > 0 && total < 2 * 1024 * 1024) {
                    out.write(buf, 0, n);
                    total += n;
                }
            }
            if (!tmp.renameTo(f)) return null;
            if (++writes % 20 == 0) trim(dir);
            return f;
        } catch (Exception e) {
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static Bitmap decode(File f, int w, int h) {
        if (f == null) return null;
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(f.getPath(), o);
        int sample = 1;
        while (o.outWidth / (sample * 2) >= w && o.outHeight / (sample * 2) >= h) sample *= 2;
        o = new BitmapFactory.Options();
        o.inSampleSize = sample;
        o.inPreferredConfig = Bitmap.Config.RGB_565;
        return BitmapFactory.decodeFile(f.getPath(), o);
    }

    /** Oldest files out once the cache passes 40 MB. */
    private static void trim(File dir) {
        File[] files = dir.listFiles();
        if (files == null) return;
        long total = 0;
        for (File f : files) total += f.length();
        if (total <= DISK_MAX) return;
        Arrays.sort(files, Comparator.comparingLong(File::lastModified));
        for (File f : files) {
            if (total <= DISK_MAX * 3 / 4) break;
            total -= f.length();
            //noinspection ResultOfMethodCallIgnored
            f.delete();
        }
    }
}
