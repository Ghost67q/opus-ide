package com.opus.engine.github;

import com.opus.engine.Files;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Modulos do projeto Gradle e leitura dos build files. */
public final class GradleModules {

    private GradleModules() {}

    /**
     * Módulo do aplicativo: pontua plugin application,
     * applicationId, nome app e manifest com launcher.
     */
    public static File findAppModule(File repoRoot) {
        List<File> modules = findModules(repoRoot);
        java.util.Collections.sort(modules,
                new java.util.Comparator<File>() {
                    @Override public int compare(File a, File b) {
                        return a.getPath().compareTo(b.getPath());
                    }
                });
        File best = null;
        int bestScore = -1;
        for (File module : modules) {
            String gradle = readGradle(module);
            int score = 0;
            if (gradle.contains("com.android.application")) score += 50;
            if (gradle.contains("applicationId")) score += 30;
            if ("app".equals(module.getName())) score += 20;
            File manifest = new File(module,
                    "src/main/AndroidManifest.xml");
            if (manifest.isFile()) {
                score += 10;
                String text = readIf(manifest);
                if (text.contains("android.intent.action.MAIN")
                        || text.contains("LAUNCHER")) {
                    score += 15;
                }
            }
            if (gradle.contains("com.android.library")) score -= 40;
            if (score > bestScore) {
                bestScore = score;
                best = module;
            }
        }
        if (best != null && bestScore > 0) return best;
        if (new File(repoRoot, "src/main/AndroidManifest.xml").isFile()) {
            return repoRoot;
        }
        return best;
    }

    /**
     * Módulos do repositório: os do settings.gradle mais
     * varredura (profundidade 4) por build.gradle com
     * src/main — cobre nested, samples e sem settings.
     */
    public static List<File> findModules(File repoRoot) {
        Set<File> out = new LinkedHashSet<File>();
        out.addAll(GradleProject.settingsModules(repoRoot));
        scanModules(repoRoot, repoRoot, 0, out);
        if (out.isEmpty()
                && new File(repoRoot, "src/main").isDirectory()) {
            out.add(repoRoot);
        }
        return new ArrayList<File>(out);
    }

    private static void scanModules(File root, File dir, int depth,
                                    Set<File> out) {
        if (depth > 4 || dir == null || !dir.isDirectory()) return;
        String name = dir.getName();
        if (depth > 0 && (name.startsWith(".")
                || "build".equals(name)
                || "node_modules".equals(name)
                || "src".equals(name))) {
            return;
        }
        boolean hasGradle = new File(dir, "build.gradle").isFile()
                || new File(dir, "build.gradle.kts").isFile();
        boolean hasMain = new File(dir, "src/main").isDirectory();
        if (depth > 0 && hasMain && (hasGradle
                || new File(dir,
                        "src/main/AndroidManifest.xml").isFile())) {
            out.add(dir);
        }
        File[] children = dir.listFiles();
        if (children == null) return;
        for (File child : children) {
            if (child.isDirectory()) {
                scanModules(root, child, depth + 1, out);
            }
        }
    }

    public static String readGradle(File dir) {
        String text = readIf(new File(dir, "build.gradle"));
        if (text.isEmpty()) text = readIf(new File(dir, "build.gradle.kts"));
        return text;
    }

    public static String readIf(File file) {
        try {
            return file.isFile() ? Files.readText(file) : "";
        } catch (Exception e) {
            return "";
        }
    }

    public static String firstMatch(String text, String regex) {
        if (text == null) return "";
        Matcher matcher = Pattern.compile(regex).matcher(text);
        return matcher.find() ? matcher.group(1) : "";
    }

    public static int intMatch(String text, String regex, int fallback) {
        String value = firstMatch(text, regex);
        try {
            return value.isEmpty() ? fallback : Integer.parseInt(value);
        } catch (Exception e) {
            return fallback;
        }
    }
}
