package com.opus.engine.buildgradler;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;


/**
 * Primitivas de stream/tamanho compartilhadas pelos
 * formatos de arquivo (deb, tar, zip, download).
 */
final class ArchiveIo {

    private ArchiveIo() {}

    /** Tamanho legivel: nunca "0 MB" pra arquivo pequeno. */
    static String humanSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1048576) {
            return String.format(java.util.Locale.US,
                    "%.0f KB", bytes / 1024.0);
        }
        if (bytes < 1073741824L) {
            return String.format(java.util.Locale.US,
                    "%.1f MB", bytes / 1048576.0)
                    .replace('.', ',');
        }
        return String.format(java.util.Locale.US,
                "%.1f GB", bytes / 1073741824.0)
                .replace('.', ',');
    }

    /**
     * Le o bloco inteiro; false se o stream acabou antes
     * (cabecalho truncado nao vira entrada fantasma).
     */
    static boolean readFully(InputStream in, byte[] data)
            throws Exception {
        int offset = 0;
        while (offset < data.length) {
            int read = in.read(data, offset,
                    data.length - offset);
            if (read < 0) return false;
            offset += read;
        }
        return true;
    }

    static void skipFully(InputStream in, long count)
            throws Exception {
        long remaining = count;
        byte[] buffer = new byte[8192];
        while (remaining > 0) {
            int read = in.read(buffer, 0,
                    (int) Math.min(buffer.length, remaining));
            if (read < 0) return;
            remaining -= read;
        }
    }

    static void copyBytes(InputStream in,
            FileOutputStream out, long count)
            throws Exception {
        long remaining = count;
        byte[] buffer = new byte[65536];
        while (remaining > 0) {
            int read = in.read(buffer, 0,
                    (int) Math.min(buffer.length, remaining));
            if (read < 0) break;
            out.write(buffer, 0, read);
            remaining -= read;
        }
    }

    /**
     * Destino dentro da pasta alvo, ou null se a entrada
     * escapa dela (../ ou caminho absoluto): arquivo
     * baixado nao escreve fora do destino.
     */
    static File inside(File target, String name) {
        try {
            File out = new File(target, name);
            String base = target.getCanonicalPath();
            String path = out.getCanonicalPath();
            return path.equals(base)
                    || path.startsWith(base + File.separator)
                    ? out : null;
        } catch (Exception e) {
            return null;
        }
    }

    /** Pasta pai criada, sem NPE quando nao ha pai. */
    static void mkdirsParent(File file) {
        File parent = file.getParentFile();
        if (parent != null) parent.mkdirs();
    }
}
