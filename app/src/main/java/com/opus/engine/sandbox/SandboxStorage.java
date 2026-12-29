package com.opus.engine.sandbox;

import android.content.Context;

import com.opus.engine.Files;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Storage isolado do ambiente de execução: tudo que o app em
 * preview cria fica aqui dentro, nunca no storage do Android.
 * Cada tipo de pasta que o Android expõe tem subpasta própria
 * (files, cache, databases, external/files|cache|media, obb,
 * code_cache, no_backup, device_protected), para nenhum getter
 * do Context cair na pasta real da IDE.
 */
public final class SandboxStorage {

    public final File root;
    public final File filesDir;
    public final File cacheDir;
    public final File externalDir;
    public final File externalFilesDir;
    public final File externalCacheDir;
    public final File externalMediaDir;
    public final File databasesDir;
    public final File obbDir;
    public final File codeCacheDir;
    public final File noBackupDir;
    public final File deviceProtectedDir;
    public final File odexDir;

    final Context hostApp;
    final String projectKey;

    public SandboxStorage(Context ctx, String projectKey) {
        hostApp = ctx.getApplicationContext() != null
                ? ctx.getApplicationContext() : ctx;
        this.projectKey = projectKey;
        root = new File(ctx.getFilesDir(), "sandbox/" + projectKey);
        filesDir = new File(root, "files");
        cacheDir = new File(root, "cache");
        externalDir = new File(root, "external");
        externalFilesDir = new File(externalDir, "files");
        externalCacheDir = new File(externalDir, "cache");
        externalMediaDir = new File(externalDir, "media");
        databasesDir = new File(root, "databases");
        obbDir = new File(root, "obb");
        codeCacheDir = new File(root, "code_cache");
        noBackupDir = new File(root, "no_backup");
        deviceProtectedDir = new File(root, "device_protected");
        odexDir = new File(root, "odex");
        ensure();
    }

    public void ensure() {
        filesDir.mkdirs();
        cacheDir.mkdirs();
        externalFilesDir.mkdirs();
        externalCacheDir.mkdirs();
        externalMediaDir.mkdirs();
        databasesDir.mkdirs();
        obbDir.mkdirs();
        codeCacheDir.mkdirs();
        noBackupDir.mkdirs();
        new File(deviceProtectedDir, "files").mkdirs();
        new File(deviceProtectedDir, "cache").mkdirs();
        odexDir.mkdirs();
    }

    /** True se o caminho é link simbólico (não seguir nunca). */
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

    /**
     * Filho contido em dir: canonicaliza e exige separador
     * depois do prefixo ("/sandbox-evil" não passa por
     * "/sandbox"). Traversal (../, absoluto) devolve null.
     */
    public static File containedChild(File dir, String rel) {
        if (dir == null || rel == null) return null;
        try {
            String dirPath = dir.getCanonicalPath();
            File out = new File(dir, rel);
            String outPath = out.getCanonicalPath();
            if (outPath.equals(dirPath)
                    || outPath.startsWith(dirPath + File.separator)) {
                return out;
            }
            return null;
        } catch (Throwable e) {
            return null;
        }
    }

    public List<String> listCreated() {
        List<String> out = new ArrayList<String>();
        collect(filesDir, "files", out, 0);
        collect(cacheDir, "cache", out, 0);
        collect(databasesDir, "databases", out, 0);
        collect(externalDir, "external", out, 0);
        collect(obbDir, "obb", out, 0);
        collect(noBackupDir, "no_backup", out, 0);
        collect(deviceProtectedDir, "device_protected", out, 0);
        return out;
    }

    private void collect(File dir, String prefix, List<String> out,
                         int depth) {
        if (depth > 32 || out.size() > 200) return;
        File[] children = dir.listFiles();
        if (children == null) return;
        for (File child : children) {
            String rel = prefix + "/" + child.getName();
            if (isSymlink(child)) {
                out.add(rel + " (link, não seguido)");
            } else if (child.isDirectory()) {
                out.add(rel + "/");
                collect(child, rel, out, depth + 1);
            } else {
                out.add(rel + " · " + Files.humanSize(child.length()));
            }
            if (out.size() > 200) return;
        }
    }

    /** Pastas de cache do guest (limite/limpeza valem
     *  so nelas; files/databases nunca sao podados). */
    private java.io.File[] cacheDirs() {
        return new java.io.File[] { cacheDir, externalCacheDir,
                new File(deviceProtectedDir, "cache") };
    }

    public long cacheSize() {
        long total = 0;
        for (File dir : cacheDirs()) total += sizeOf(dir, 0);
        return total;
    }

    /** Apaga o cache do guest inteiro. Devolve bytes. */
    public long clearCache() {
        long before = cacheSize();
        for (File dir : cacheDirs()) {
            Files.deleteRecursive(dir);
            dir.mkdirs();
        }
        return before;
    }

    /**
     * Poda o cache ate o limite, arquivo mais antigo
     * primeiro. Devolve bytes apagados. Limite <= 0 nao
     * poda nada.
     */
    public long pruneCache(long limitBytes) {
        if (limitBytes <= 0) return 0;
        long total = cacheSize();
        if (total <= limitBytes) return 0;
        java.util.List<File> files =
                new java.util.ArrayList<File>();
        for (File dir : cacheDirs()) collectFiles(dir, files, 0);
        java.util.Collections.sort(files,
                new java.util.Comparator<File>() {
                    @Override public int compare(File a, File b) {
                        long diff = a.lastModified()
                                - b.lastModified();
                        return diff < 0 ? -1 : diff > 0 ? 1 : 0;
                    }
                });
        long removed = 0;
        for (File file : files) {
            if (total - removed <= limitBytes) break;
            long size = file.length();
            if (file.delete()) removed += size;
        }
        return removed;
    }

    private void collectFiles(File dir, java.util.List<File> out,
                              int depth) {
        if (depth > 32 || isSymlink(dir)) return;
        File[] children = dir.listFiles();
        if (children == null) return;
        for (File child : children) {
            if (isSymlink(child)) continue;
            if (child.isDirectory()) {
                collectFiles(child, out, depth + 1);
            } else {
                out.add(child);
            }
        }
    }

    public long totalSize() {
        return sizeOf(filesDir, 0) + sizeOf(cacheDir, 0)
                + sizeOf(databasesDir, 0) + sizeOf(externalDir, 0)
                + sizeOf(obbDir, 0) + sizeOf(codeCacheDir, 0)
                + sizeOf(noBackupDir, 0)
                + sizeOf(deviceProtectedDir, 0);
    }

    private long sizeOf(File file, int depth) {
        if (depth > 32 || isSymlink(file)) return 0;
        if (file.isFile()) return file.length();
        long total = 0;
        File[] children = file.listFiles();
        if (children != null) {
            for (File c : children) total += sizeOf(c, depth + 1);
        }
        return total;
    }

    /**
     * Apaga o sandbox inteiro: o que o app criou (arquivos,
     * cache, bancos, externo, obb, protegido), o ambiente
     * extraído (pacote, dex otimizado, cópias nativas) e as
     * preferências prefixadas do guest nas prefs da IDE.
     * Quem chama interrompe a instância em execução antes.
     * Link simbólico apaga só o link, nunca o alvo.
     */
    public void clear() {
        Files.deleteRecursive(filesDir);
        Files.deleteRecursive(cacheDir);
        Files.deleteRecursive(databasesDir);
        Files.deleteRecursive(externalDir);
        Files.deleteRecursive(obbDir);
        Files.deleteRecursive(codeCacheDir);
        Files.deleteRecursive(noBackupDir);
        Files.deleteRecursive(deviceProtectedDir);
        Files.deleteRecursive(new File(root, "package"));
        Files.deleteRecursive(new File(root, "package.tmp"));
        Files.deleteRecursive(new File(root, "package-b"));
        Files.deleteRecursive(new File(root, "package-b.tmp"));
        Files.deleteRecursive(odexDir);
        Files.deleteRecursive(new File(root, "native-runs"));
        Files.deleteRecursive(new File(root, "api-scan-cache.txt"));
        clearPrefixedPrefs();
        ensure();
    }

    /** Varre shared_prefs da IDE atrás do prefixo do guest. */
    private void clearPrefixedPrefs() {
        try {
            File dataDir = hostApp.getFilesDir().getParentFile();
            if (dataDir == null) return;
            File prefsDir = new File(dataDir, "shared_prefs");
            File[] files = prefsDir.listFiles();
            if (files == null) return;
            String prefix = "sandbox_" + projectKey + "_";
            for (File file : files) {
                if (file.getName().startsWith(prefix)) {
                    String name = file.getName();
                    if (name.endsWith(".xml")) {
                        name = name.substring(0, name.length() - 4);
                    }
                    try {
                        hostApp.deleteSharedPreferences(name);
                    } catch (Throwable ignored) {}
                    file.delete();
                }
            }
        } catch (Throwable ignored) {}
    }
}
