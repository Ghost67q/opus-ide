package com.opus.engine;

import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Templates de projeto/debug moram em templates/ no repo e
 * sao empacotados pelo build.js em assets/templates.zip.
 * Aqui so a leitura (cache em memoria), com placeholders
 * {{package}} e {{name}} substituidos pelo chamador.
 */
public final class TemplateAssets {

    private static Map<String, String> cache;

    private TemplateAssets() {}

    /** Solta o cache em memoria (reconstruivel do zip):
     *  chamado antes do launch do preview, heap e
     *  compartilhado IDE+guest. */
    public static synchronized void clearCache() {
        cache = null;
    }

    public static synchronized String read(Context ctx, String entry) {
        try {
            if (cache == null) {
                cache = new HashMap<String, String>();
                InputStream raw = ctx.getAssets().open("templates.zip");
                ZipInputStream zip = new ZipInputStream(raw);
                ZipEntry e;
                byte[] buf = new byte[8192];
                while ((e = zip.getNextEntry()) != null) {
                    if (e.isDirectory()) continue;
                    ByteArrayOutputStream out =
                            new ByteArrayOutputStream();
                    int n;
                    while ((n = zip.read(buf)) > 0) out.write(buf, 0, n);
                    cache.put(e.getName(), out.toString("UTF-8"));
                }
                zip.close();
            }
            return cache.get(entry);
        } catch (Exception ignored) {
            return null;
        }
    }
}
