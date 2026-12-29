package com.opus.ui.icon;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;

import java.io.File;
import java.io.FileOutputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Infra do IconManager: executor, cache de memória e disco. */
public final class MediaEngine {

    private static final MediaEngine INSTANCE = new MediaEngine();

    private final ExecutorService executor =
            Executors.newFixedThreadPool(3);
    private final Handler mainHandler =
            new Handler(Looper.getMainLooper());
    private final LruCache<String, Bitmap> memoryCache =
            new LruCache<String, Bitmap>(64);

    private MediaEngine() {}

    public static MediaEngine get() { return INSTANCE; }

    public ExecutorService getExecutor() { return executor; }

    public Handler getMainHandler() { return mainHandler; }

    public LruCache<String, Bitmap> getMemoryCache() {
        return memoryCache;
    }

    private File fileFor(Context context, String id) {
        File dir = new File(context.getFilesDir(), "opus-icons");
        if (!dir.exists()) dir.mkdirs();
        return new File(dir, id + ".png");
    }

    public Bitmap loadFromDisk(Context context, String id) {
        try {
            File file = fileFor(context, id);
            if (file.length() > 0) {
                return BitmapFactory.decodeFile(file.getAbsolutePath());
            }
        } catch (Exception ignored) {}
        return null;
    }

    public void saveToDisk(Context context, String id, Bitmap bitmap) {
        try {
            FileOutputStream out =
                    new FileOutputStream(fileFor(context, id));
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
            out.close();
        } catch (Exception ignored) {}
    }
}
