package com.opus.engine.web.window;

import android.graphics.Bitmap;
import android.util.LruCache;

/**
 * Cache de favicons por host. Cada icone e reduzido para ICON_PX e o total
 * fica limitado a cerca de 1/32 da heap, para nao pesar na memoria.
 */
public final class FaviconCache {

    public static final int ICON_PX = 96;

    private final LruCache<String, Bitmap> cache;

    public FaviconCache() {
        int maxKb = (int) (Runtime.getRuntime().maxMemory() / 1024L / 32L);
        cache = new LruCache<String, Bitmap>(Math.max(maxKb, 1024)) {
            @Override
            protected int sizeOf(String key, Bitmap value) {
                return Math.max(1, value.getByteCount() / 1024);
            }
        };
    }

    public synchronized Bitmap get(String host) {
        if (host == null || host.isEmpty()) {
            return null;
        }
        return cache.get(host);
    }

    public synchronized void put(String host, Bitmap icon) {
        if (host == null || host.isEmpty() || icon == null) {
            return;
        }
        try {
            cache.put(host, Bitmap.createScaledBitmap(
                    icon, ICON_PX, ICON_PX, true));
        } catch (IllegalArgumentException recycled) {
            // Bitmap ja reciclado pelo WebView: ignora.
        }
    }

    public synchronized void clear() {
        cache.evictAll();
    }
}
