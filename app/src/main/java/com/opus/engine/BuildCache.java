package com.opus.engine;

import android.content.Context;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.security.MessageDigest;
import java.util.List;

/**
 * Cache de compilação definitivo:
 * - dex das bibliotecas cacheado globalmente por conteúdo
 *   (só re-dexifica quando as libs mudam);
 * - recursos (aapt2) cacheados por conteúdo;
 * - fontes Java/Kotlin por hash para compilação incremental.
 * No Debug o D8 roda só nas classes do aplicativo.
 */
public final class BuildCache {

    private BuildCache() {}

    public static File root(Context ctx) {
        File dir = new File(ctx.getFilesDir(), "build-cache");
        dir.mkdirs();
        return dir;
    }

    public static String sha256(String text) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return hex(digest.digest(text.getBytes("UTF-8")));
        } catch (Exception e) {
            return String.valueOf(text.hashCode());
        }
    }

    public static String hashFile(File file) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            InputStream in = new FileInputStream(file);
            try {
                byte[] buffer = new byte[65536];
                int read;
                while ((read = in.read(buffer)) > 0) {
                    digest.update(buffer, 0, read);
                }
            } finally {
                in.close();
            }
            return hex(digest.digest());
        } catch (Exception e) {
            return file.getName() + "-" + file.length()
                    + "-" + file.lastModified();
        }
    }

    /** Hash de uma árvore de arquivos (caminho relativo + conteúdo). */
    public static String hashTree(File root, String suffix) {
        StringBuilder sb = new StringBuilder();
        if (root != null && root.isDirectory()) {
            List<File> files = suffix == null
                    ? Files.listRecursive(root, "")
                    : Files.listRecursive(root, suffix);
            java.util.Collections.sort(files);
            for (File file : files) {
                sb.append(ProjectManager.relativePath(root, file))
                        .append(':').append(hashFile(file)).append('\n');
            }
        }
        return sha256(sb.toString());
    }

    public static String hashFiles(List<File> files) {
        StringBuilder sb = new StringBuilder();
        if (files != null) {
            for (File file : files) {
                sb.append(file.getName()).append(':')
                        .append(file.length()).append(':')
                        .append(hashFile(file)).append('\n');
            }
        }
        return sha256(sb.toString());
    }

    /**
     * Carimbo por metadados (nome/tamanho/data), SEM ler o
     * conteudo: bibliotecas e arvores grandes nao sao
     * percorridas byte a byte a cada build.
     */
    /**
     * Hash de arvore por conteudo ate o teto por arquivo;
     * acima do teto, tamanho+mtime (arquivo enorme nao e
     * lido byte a byte a cada build). Codigo, recurso e
     * config ficam sempre abaixo do teto: edicao de mesmo
     * tamanho, com mtime igual ou preservado, muda a
     * chave mesmo assim. Mtime+tamanho sozinhos deixavam
     * build/preview reaproveitar artefato defasado.
     */
    public static String hashTreeLimited(File root,
            long maxContentBytes) {
        StringBuilder sb = new StringBuilder();
        if (root != null && root.isDirectory()) {
            List<File> files = Files.listRecursive(root, "");
            java.util.Collections.sort(files);
            for (File file : files) {
                sb.append(ProjectManager.relativePath(
                        root, file)).append(':');
                if (file.length() <= maxContentBytes) {
                    sb.append(hashFile(file));
                } else {
                    sb.append(file.length()).append(':')
                            .append(file.lastModified());
                }
                sb.append('\n');
            }
        }
        return sha256(sb.toString());
    }

    /** Identidade de um arquivo: conteudo ate o teto. */
    public static String fileIdentity(File file,
            long maxContentBytes) {
        if (file == null || !file.isFile()) return "-";
        if (file.length() <= maxContentBytes) {
            return file.length() + ":" + hashFile(file);
        }
        return file.length() + ":" + file.lastModified();
    }

    public static String stampFile(File file) {
        if (file == null) return "-";
        return file.getName() + ":" + file.length()
                + ":" + file.lastModified();
    }

    public static String stampFiles(List<File> files) {
        StringBuilder sb = new StringBuilder();
        if (files != null) {
            for (File file : files) sb.append(stampFile(file)).append('\n');
        }
        return sha256(sb.toString());
    }

    public static String stampTree(File root, String suffix) {
        StringBuilder sb = new StringBuilder();
        if (root != null && root.isDirectory()) {
            List<File> files = suffix == null
                    ? Files.listRecursive(root, "")
                    : Files.listRecursive(root, suffix);
            java.util.Collections.sort(files);
            for (File file : files) {
                sb.append(ProjectManager.relativePath(root, file))
                        .append(':').append(file.length())
                        .append(':').append(file.lastModified())
                        .append('\n');
            }
        }
        return sha256(sb.toString());
    }

    private static String hex(byte[] bytes) {
        StringBuilder sb = new StringBuilder();
        for (byte b : bytes) sb.append(String.format("%02x", b));
        return sb.toString();
    }
}
