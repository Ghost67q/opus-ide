package com.opus.engine.version;

import android.content.Context;

import com.opus.engine.ProjectManager;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Versionamento local estilo Git: commits sao snapshots dos
 * arquivos do projeto (auto-adaptado a estrutura: ignora
 * build/.gradle/.git/saidas), guardados por hash (blob
 * unico por conteudo) na pasta privada da IDE.
 */
public final class VersionStore {

    public static final class Commit {
        public String id;
        public long time;
        public String message;
        public Map<String, String> files =
                new HashMap<String, String>();
    }

    private final File root;
    private final File projectDir;

    public VersionStore(Context ctx, File projectDir) {
        this.projectDir = projectDir;
        this.root = new File(
                ProjectManager.projectWorkDir(ctx, projectDir),
                "versions");
    }

    private File blobs() { return new File(root, "blobs"); }
    private File commits() { return new File(root, "commits"); }

    /**
     * Nome generico so e saida no nivel certo: build/,
     * outputs/ e .cxx/ irmaos de build.gradle/settings
     * (raiz/modulo). Pacote fonte chamado build dentro
     * de src/ entra no snapshot como qualquer fonte.
     */
    private boolean ignored(File parent, File file) {
        String name = file.getName();
        if (name.endsWith(".apk") || name.endsWith(".aab")) {
            return true;
        }
        if (!file.isDirectory()) return false;
        if (name.equals(".git") || name.equals(".idea")) {
            return true;
        }
        if (name.equals("build") || name.equals("outputs")
                || name.equals(".cxx")
                || name.equals(".gradle")) {
            return new File(parent, "build.gradle").isFile()
                    || new File(parent,
                            "build.gradle.kts").isFile()
                    || new File(parent,
                            "settings.gradle").isFile()
                    || new File(parent,
                            "settings.gradle.kts").isFile()
                    || parent.equals(projectDir);
        }
        return false;
    }


    private void walk(File dir, String prefix,
                      Map<String, File> out) {
        File[] list = dir.listFiles();
        if (list == null) return;
        for (File f : list) {
            if (ignored(dir, f)) continue;
            String rel = prefix.isEmpty() ? f.getName()
                    : prefix + "/" + f.getName();
            if (f.isDirectory()) walk(f, rel, out);
            else if (f.length() <= 5 * 1024 * 1024) {
                out.put(rel, f);
            }
        }
    }

    public Map<String, File> currentFiles() {
        Map<String, File> out = new HashMap<String, File>();
        walk(projectDir, "", out);
        return out;
    }

    private static String hash(File f) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        FileInputStream in = new FileInputStream(f);
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
        in.close();
        StringBuilder sb = new StringBuilder();
        for (byte b : md.digest()) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }

    private static void copy(File from, File to) throws Exception {
        to.getParentFile().mkdirs();
        FileInputStream in = new FileInputStream(from);
        FileOutputStream out = new FileOutputStream(to);
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        in.close();
        out.close();
    }

    private static String read(File f) throws Exception {
        FileInputStream in = new FileInputStream(f);
        java.io.ByteArrayOutputStream out =
                new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        in.close();
        return new String(out.toByteArray(), "UTF-8");
    }

    public Commit commit(String message) throws Exception {
        blobs().mkdirs();
        commits().mkdirs();
        Commit c = new Commit();
        c.time = System.currentTimeMillis();
        c.id = Long.toString(c.time, 36);
        c.message = message == null || message.trim().isEmpty()
                ? "Versão" : message.trim();
        Map<String, File> files = currentFiles();
        List<String> paths = new ArrayList<String>(files.keySet());
        Collections.sort(paths);
        StringBuilder meta = new StringBuilder();
        meta.append(c.time).append('\n').append(c.message)
                .append('\n');
        for (String path : paths) {
            String h = hash(files.get(path));
            File blob = new File(blobs(), h);
            if (!blob.isFile()) copy(files.get(path), blob);
            c.files.put(path, h);
            meta.append(h).append(' ').append(path).append('\n');
        }
        FileOutputStream out = new FileOutputStream(
                new File(commits(), c.id + ".txt"));
        out.write(meta.toString().getBytes("UTF-8"));
        out.close();
        return c;
    }

    public List<Commit> list() {
        List<Commit> out = new ArrayList<Commit>();
        File[] list = commits().listFiles();
        if (list == null) return out;
        for (File f : list) {
            try {
                String[] lines = read(f).split("\n");
                Commit c = new Commit();
                c.id = f.getName().replace(".txt", "");
                c.time = Long.parseLong(lines[0].trim());
                c.message = lines.length > 1 ? lines[1] : "";
                for (int i = 2; i < lines.length; i++) {
                    int sp = lines[i].indexOf(' ');
                    if (sp > 0) {
                        c.files.put(lines[i].substring(sp + 1),
                                lines[i].substring(0, sp));
                    }
                }
                out.add(c);
            } catch (Exception ignored) {}
        }
        Collections.sort(out, new java.util.Comparator<Commit>() {
            @Override public int compare(Commit a, Commit b) {
                return Long.compare(b.time, a.time);
            }
        });
        return out;
    }

    /** Arquivos alterados entre dois mapas caminho->hash. */
    public static List<String> changed(Map<String, String> a,
                                       Map<String, String> b) {
        List<String> out = new ArrayList<String>();
        for (String path : b.keySet()) {
            if (!b.get(path).equals(a.get(path))) out.add(path);
        }
        for (String path : a.keySet()) {
            if (!b.containsKey(path)) out.add(path);
        }
        Collections.sort(out);
        return out;
    }

    public Map<String, String> currentHashes() throws Exception {
        Map<String, String> out = new HashMap<String, String>();
        Map<String, File> files = currentFiles();
        for (String path : files.keySet()) {
            out.put(path, hash(files.get(path)));
        }
        return out;
    }

    public String blobText(String hash) {
        try {
            return read(new File(blobs(), hash));
        } catch (Exception e) {
            return "";
        }
    }

    public String currentText(String path) {
        try {
            return read(new File(projectDir, path));
        } catch (Exception e) {
            return "";
        }
    }

    /** Diff ordenado por LCS, com contexto. */
    public static String diff(String oldText, String newText) {
        String[] a = oldText.split("\n", -1);
        String[] b = newText.split("\n", -1);
        int n = a.length, m = b.length;
        if (n > 2000 || m > 2000) {
            return "(arquivo grande demais para diff)";
        }
        int[][] dp = new int[n + 1][m + 1];
        for (int i = n - 1; i >= 0; i--) {
            for (int j = m - 1; j >= 0; j--) {
                dp[i][j] = a[i].equals(b[j])
                        ? dp[i + 1][j + 1] + 1
                        : Math.max(dp[i + 1][j], dp[i][j + 1]);
            }
        }
        StringBuilder sb = new StringBuilder();
        int i = 0, j = 0;
        while (i < n && j < m) {
            if (a[i].equals(b[j])) {
                sb.append("  ").append(a[i]).append('\n');
                i++; j++;
            } else if (dp[i + 1][j] >= dp[i][j + 1]) {
                sb.append("- ").append(a[i]).append('\n');
                i++;
            } else {
                sb.append("+ ").append(b[j]).append('\n');
                j++;
            }
        }
        while (i < n) sb.append("- ").append(a[i++]).append('\n');
        while (j < m) sb.append("+ ").append(b[j++]).append('\n');
        return sb.toString();
    }

    public void restoreFile(Commit c, String path)
            throws Exception {
        String h = c.files.get(path);
        if (h == null) return;
        copy(new File(blobs(), h), new File(projectDir, path));
    }

    public void restoreAll(Commit c) throws Exception {
        for (String path : c.files.keySet()) {
            restoreFile(c, path);
        }
    }
}
