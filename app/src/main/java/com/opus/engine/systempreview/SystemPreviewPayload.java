package com.opus.engine.systempreview;

import java.io.File;
import java.io.InputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Payload = entradas executaveis do APK compilado
 * (dex, .so, assets, recursos). Hash por entrada: so
 * o que mudou viaja; dex pronto nao recompila nem
 * reenvia.
 */
public final class SystemPreviewPayload {

    public static final class Entry {
        public final String name;
        public final String hash;
        public final long size;

        Entry(String name, String hash, long size) {
            this.name = name;
            this.hash = hash;
            this.size = size;
        }
    }

    private SystemPreviewPayload() {}

    public static List<Entry> entries(File apk)
            throws Exception {
        List<Entry> out = new ArrayList<Entry>();
        ZipFile zip = new ZipFile(apk);
        Enumeration<? extends ZipEntry> all =
                zip.entries();
        byte[] buf = new byte[65536];
        while (all.hasMoreElements()) {
            ZipEntry entry = all.nextElement();
            String name = entry.getName();
            if (entry.isDirectory() || !wanted(name)) {
                continue;
            }
            MessageDigest digest =
                    MessageDigest.getInstance("SHA-256");
            InputStream in = zip.getInputStream(entry);
            long size = 0;
            int n;
            while ((n = in.read(buf)) != -1) {
                digest.update(buf, 0, n);
                size += n;
            }
            in.close();
            StringBuilder sb = new StringBuilder();
            for (byte b : digest.digest()) {
                sb.append(String.format("%02x", b & 0xff));
            }
            out.add(new Entry(name, sb.toString(), size));
        }
        zip.close();
        return out;
    }

    private static boolean wanted(String name) {
        // Payload e o APK inteiro menos assinatura:
        // recurso de classpath (META-INF/services,
        // kotlin_module, properties, getResource) tambem
        // e codigo do app. Filtrar so dex/lib/assets/res
        // deixava esse recurso velho ou ausente no
        // preview system enquanto o APK final tinha o
        // novo.
        String upper = name.toUpperCase(
                java.util.Locale.US);
        return !upper.equals("META-INF/MANIFEST.MF")
                && !upper.endsWith(".SF")
                && !upper.endsWith(".RSA")
                && !upper.endsWith(".DSA")
                && !upper.endsWith(".EC");
    }
}
