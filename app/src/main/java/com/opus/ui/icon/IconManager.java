package com.opus.ui.icon;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.util.Log;

import com.caverock.androidsvg.SVG;

import java.io.BufferedInputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Ícones por nome via Iconify ("lucide:house", "mdi:home"...),
 * baixados em runtime e renderizados com AndroidSVG. Nenhuma
 * mídia no APK; cache em memória + disco (MediaEngine),
 * offline depois do primeiro download. Pedidos iguais ao
 * mesmo tempo compartilham o download (ninguém fica sem
 * callback).
 */
public class IconManager {
    // Tag unica da IDE no logcat; fonte no prefixo.
    private static final String TAG = "OpusIDE";

    public static class IconSet {
        public volatile Bitmap light;
        public volatile Bitmap dark;
    }

    private static final Map<String, IconSet> inventory =
            new ConcurrentHashMap<String, IconSet>();
    private static final Map<String, List<IconCallback>> waiters =
            new ConcurrentHashMap<String, List<IconCallback>>();
    private static final int RENDER_TIMEOUT = 2500;

    public interface IconCallback {
        void onResult(Bitmap bitmap);
    }

    public static Map<String, IconSet> getInventory() {
        return inventory;
    }

    public static void requestIcon(Context context,
                                   final String iconName,
                                   final int color,
                                   final IconCallback callback) {
        if (iconName == null || callback == null || context == null) {
            return;
        }
        if (!iconName.matches("^[a-zA-Z0-9_-]+:[a-zA-Z0-9_-]+$")
                && !iconName.matches("^[a-zA-Z0-9_-]+$")) {
            Log.e(TAG, "[icon] Nome de ícone inválido rejeitado: " + iconName);
            callback.onResult(null);
            return;
        }
        final String hexColor = colorToHex(color);
        final String iconId = generateId(iconName, hexColor);
        MediaEngine engine = MediaEngine.get();

        Bitmap cached = engine.getMemoryCache().get(iconId);
        if (cached != null) {
            updateInventory(iconName, cached, color);
            callback.onResult(cached);
            return;
        }
        // Outro pedido igual já baixando: entra na fila dele.
        List<IconCallback> queue = waiters.get(iconId);
        if (queue != null) {
            synchronized (queue) { queue.add(callback); }
            return;
        }
        List<IconCallback> mine = new ArrayList<IconCallback>();
        mine.add(callback);
        List<IconCallback> existing = waiters.putIfAbsent(iconId, mine);
        if (existing != null) {
            synchronized (existing) { existing.add(callback); }
            return;
        }
        final Context appContext = context.getApplicationContext();
        engine.getExecutor().execute(new Runnable() {
            @Override public void run() {
                Bitmap diskBmp = MediaEngine.get()
                        .loadFromDisk(appContext, iconId);
                if (diskBmp != null) {
                    MediaEngine.get().getMemoryCache()
                            .put(iconId, diskBmp);
                    updateInventory(iconName, diskBmp, color);
                    deliver(iconId, diskBmp);
                    return;
                }
                performRemoteLoad(appContext, iconName, hexColor,
                        iconId, color);
            }
        });
    }

    private static void deliver(String iconId, final Bitmap bitmap) {
        final List<IconCallback> queue = waiters.remove(iconId);
        if (queue == null) return;
        MediaEngine.get().getMainHandler().post(new Runnable() {
            @Override public void run() {
                synchronized (queue) {
                    for (IconCallback callback : queue) {
                        callback.onResult(bitmap);
                    }
                }
            }
        });
    }

    private static void performRemoteLoad(final Context context,
                                          final String iconName,
                                          final String hexColor,
                                          final String iconId,
                                          final int color) {
        MediaEngine engine = MediaEngine.get();
        engine.getExecutor().execute(new Runnable() {
            @Override public void run() {
                HttpURLConnection connection = null;
                try {
                    String formattedName = iconName.replace(":", "/");
                    URL url = URI.create("https://api.iconify.design/"
                            + formattedName + ".svg?color=%23" + hexColor)
                            .toURL();
                    connection = (HttpURLConnection) url.openConnection();
                    connection.setConnectTimeout(RENDER_TIMEOUT);
                    connection.setReadTimeout(RENDER_TIMEOUT);
                    if (connection.getResponseCode()
                            != HttpURLConnection.HTTP_OK) {
                        throw new Exception("HTTP "
                                + connection.getResponseCode());
                    }
                    InputStream input = new BufferedInputStream(
                            connection.getInputStream());
                    try {
                        SVG svg = SVG.getFromInputStream(input);
                        float scale = context.getResources()
                                .getDisplayMetrics().density;
                        int size = (int) (64 * scale);
                        Bitmap bitmap = Bitmap.createBitmap(
                                size, size, Bitmap.Config.ARGB_8888);
                        Canvas canvas = new Canvas(bitmap);
                        svg.setDocumentWidth(size);
                        svg.setDocumentHeight(size);
                        svg.renderToCanvas(canvas);
                        MediaEngine.get().getMemoryCache()
                                .put(iconId, bitmap);
                        MediaEngine.get().saveToDisk(
                                context, iconId, bitmap);
                        updateInventory(iconName, bitmap, color);
                        deliver(iconId, bitmap);
                    } finally {
                        input.close();
                    }
                } catch (Exception e) {
                    Log.e(TAG, "[icon] Falha ao baixar ícone: " + iconName, e);
                    deliver(iconId, null);
                } finally {
                    if (connection != null) connection.disconnect();
                }
            }
        });
    }

    private static void updateInventory(String name, Bitmap bmp,
                                        int color) {
        IconSet set = inventory.get(name);
        if (set == null) {
            set = new IconSet();
            IconSet existing = inventory.putIfAbsent(name, set);
            if (existing != null) set = existing;
        }
        if (isColorDark(color)) set.dark = bmp;
        else set.light = bmp;
    }

    private static boolean isColorDark(int color) {
        double darkness = 1 - (0.299 * Color.red(color)
                + 0.587 * Color.green(color)
                + 0.114 * Color.blue(color)) / 255;
        return darkness >= 0.5;
    }

    public static String colorToHex(int color) {
        return String.format("%06X", (0xFFFFFF & color));
    }

    private static String generateId(String name, String hex) {
        return "svg_" + (name + "_" + hex)
                .replaceAll("[^a-zA-Z0-9_-]", "_");
    }
}
