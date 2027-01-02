package com.opus.engine;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.Charset;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Utilidades de arquivo da engine (Java puro). */
public final class Files {

    public static final Charset UTF8 = Charset.forName("UTF-8");

    private Files() {}

    public static String readText(File file) throws IOException {
        return new String(readBytes(file), UTF8);
    }

    public static byte[] readBytes(File file) throws IOException {
        InputStream in = new FileInputStream(file);
        try {
            return readAll(in);
        } finally {
            in.close();
        }
    }

    public static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
        return out.toByteArray();
    }

    public static void writeText(File file, String text) throws IOException {
        writeBytes(file, text.getBytes(UTF8));
    }

    public static void writeBytes(File file, byte[] bytes) throws IOException {
        File parent = file.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        // Escrita atômica: se a IDE fechar no meio, o arquivo
        // original continua íntegro (config.json, código editado).
        File tmp = new File(file.getAbsolutePath() + ".tmp-opus");
        OutputStream out = new FileOutputStream(tmp);
        try {
            out.write(bytes);
            out.flush();
        } finally {
            out.close();
        }
        if (!tmp.renameTo(file)) {
            OutputStream direct = new FileOutputStream(file);
            try {
                direct.write(bytes);
            } finally {
                direct.close();
            }
            tmp.delete();
        }
    }

    public static void copy(File from, File to) throws IOException {
        // Origem = destino truncava o arquivo (projeto
        // chamado "app": app.apk copiado pra app.apk).
        if (from.getCanonicalPath()
                .equals(to.getCanonicalPath())) {
            return;
        }
        File parent = to.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        InputStream in = new FileInputStream(from);
        OutputStream out = new FileOutputStream(to);
        byte[] buf = new byte[16384];
        int n;
        try {
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
        } finally {
            in.close();
            out.close();
        }
    }

    public static void deleteRecursive(File file) {
        deleteRecursive(file, 0, new HashSet<String>());
    }

    /** Link simbólico: apagar/listar/medir só o link, nunca o
     *  alvo (guest pode plantar link para fora do sandbox). */
    public static boolean isSymlink(File file) {
        try {
            return java.nio.file.Files.isSymbolicLink(file.toPath());
        } catch (Throwable e) {
            try {
                return !file.getCanonicalPath().equals(
                        file.getAbsolutePath());
            } catch (Throwable ignored) {
                return false;
            }
        }
    }

    private static void deleteRecursive(File file, int depth, Set<String> visited) {
        if (file == null || depth > 64) return;
        if (isSymlink(file)) {
            try { file.delete(); } catch (Throwable ignored) {}
            return;
        }
        try {
            if (file.isDirectory()) {
                String canonical = file.getCanonicalPath();
                if (!visited.add(canonical)) return;
                File[] children = file.listFiles();
                if (children != null) {
                    for (File child : children) {
                        deleteRecursive(child, depth + 1, visited);
                    }
                }
            }
        } catch (Throwable ignored) {}
        try {
            file.delete();
        } catch (Throwable ignored) {}
    }

    public static List<File> listRecursive(File dir, String extension) {
        List<File> out = new ArrayList<File>();
        collect(dir, extension, out, 0, new HashSet<String>());
        return out;
    }

    private static void collect(File dir, String extension, List<File> out,
                                int depth, Set<String> visited) {
        if (dir == null || !dir.isDirectory() || depth > 64) return;
        try {
            if (!visited.add(dir.getCanonicalPath())) return;
        } catch (Throwable ignored) {
            return;
        }
        File[] children = dir.listFiles();
        if (children == null) return;
        for (File child : children) {
            if (isSymlink(child)) {
                continue;
            } else if (child.isDirectory()) {
                collect(child, extension, out, depth + 1, visited);
            } else if (extension == null
                    || child.getName().toLowerCase().endsWith(extension)) {
                out.add(child);
            }
        }
    }

    public static long sizeRecursive(File dir) {
        return sizeRecursive(dir, 0, new HashSet<String>(), null);
    }

    /** Tamanho ignorando pastas com o nome dado (ex.: "build"). */
    public static long sizeRecursiveSkipping(File dir, String skipName) {
        return sizeRecursive(dir, 0, new HashSet<String>(), skipName);
    }

    private static long sizeRecursive(File dir, int depth,
                                      Set<String> visited, String skipName) {
        if (dir == null || depth > 64 || isSymlink(dir)) return 0;
        try {
            if (dir.isFile()) return dir.length();
            if (!dir.isDirectory()) return 0;
            if (!visited.add(dir.getCanonicalPath())) return 0;
        } catch (Throwable ignored) {
            return 0;
        }
        long total = 0;
        File[] children = dir.listFiles();
        if (children != null) {
            for (File child : children) {
                if (skipName != null && child.isDirectory()
                        && skipName.equals(child.getName())) continue;
                total += sizeRecursive(child, depth + 1, visited, skipName);
            }
        }
        return total;
    }

    public static int countRecursive(File dir) {
        return countRecursive(dir, 0, new HashSet<String>(), null);
    }

    /** Contagem ignorando pastas com o nome dado (ex.: "build"). */
    public static int countRecursiveSkipping(File dir, String skipName) {
        return countRecursive(dir, 0, new HashSet<String>(), skipName);
    }

    private static int countRecursive(File dir, int depth,
                                      Set<String> visited, String skipName) {
        if (dir == null || depth > 64) return 0;
        try {
            if (dir.isFile()) return 1;
            if (!dir.isDirectory()) return 0;
            if (!visited.add(dir.getCanonicalPath())) return 0;
        } catch (Throwable ignored) {
            return 0;
        }
        int total = 0;
        File[] children = dir.listFiles();
        if (children != null) {
            for (File child : children) {
                if (skipName != null && child.isDirectory()
                        && skipName.equals(child.getName())) continue;
                total += countRecursive(child, depth + 1, visited, skipName);
            }
        }
        return total;
    }

    /**
     * Contagem e tamanho numa varredura so: retorna
     * long[]{arquivos, bytes}, com os mesmos valores de
     * countRecursiveSkipping + sizeRecursiveSkipping
     * (inclusive symlink: conta, mas nao mede nem segue
     * para o tamanho; pastas ja visitadas nao repetem).
     */
    public static long[] countAndSizeRecursiveSkipping(
            File dir, String skipName) {
        return countAndSize(dir, 0, new HashSet<String>(),
                new HashSet<String>(), skipName, true, true);
    }

    private static long[] countAndSize(File dir, int depth,
            Set<String> countVisited, Set<String> sizeVisited,
            String skipName, boolean countActive,
            boolean sizeActive) {
        long[] out = new long[2];
        if (dir == null || depth > 64
                || (!countActive && !sizeActive)) {
            return out;
        }
        boolean symlink = sizeActive && isSymlink(dir);
        try {
            if (dir.isFile()) {
                if (countActive) out[0] = 1;
                if (sizeActive && !symlink) out[1] = dir.length();
                return out;
            }
            if (!dir.isDirectory()) return out;
            String canonical = dir.getCanonicalPath();
            if (countActive && !countVisited.add(canonical)) {
                countActive = false;
            }
            if (sizeActive && (symlink
                    || !sizeVisited.add(canonical))) {
                sizeActive = false;
            }
        } catch (Throwable ignored) {
            return new long[2];
        }
        if (!countActive && !sizeActive) return out;
        File[] children = dir.listFiles();
        if (children != null) {
            for (File child : children) {
                if (skipName != null && child.isDirectory()
                        && skipName.equals(child.getName())) {
                    continue;
                }
                long[] part = countAndSize(child, depth + 1,
                        countVisited, sizeVisited, skipName,
                        countActive, sizeActive);
                out[0] += part[0];
                out[1] += part[1];
            }
        }
        return out;
    }

    public static String sha1Hex(byte[] bytes) {
        return digestHex("SHA-1", bytes);
    }

    public static String sha256Hex(File file) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            InputStream in = new FileInputStream(file);
            byte[] buf = new byte[16384];
            int n;
            try {
                while ((n = in.read(buf)) != -1) md.update(buf, 0, n);
            } finally {
                in.close();
            }
            return hex(md.digest());
        } catch (Exception e) {
            return "";
        }
    }

    private static String digestHex(String algorithm, byte[] bytes) {
        try {
            return hex(MessageDigest.getInstance(algorithm).digest(bytes));
        } catch (Exception e) {
            return "";
        }
    }

    private static String hex(byte[] bytes) {
        StringBuilder sb = new StringBuilder();
        for (byte b : bytes) sb.append(String.format("%02x", b & 0xff));
        return sb.toString();
    }

    public static String humanSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format("%.1f KB", bytes / 1024f);
        return String.format("%.1f MB", bytes / 1024f / 1024f);
    }
}
