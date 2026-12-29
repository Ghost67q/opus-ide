package com.opus.engine.buildgradler;

import com.opus.engine.BuildEngine;
import com.opus.engine.Files;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Distribuicao oficial do Gradle nas ferramentas:
 * download da versao pedida e o pool de versoes ja em
 * cache que a faixa compativel reusa sem baixar outra
 * distribuicao inteira.
 */
final class GradleDistribution {

    private GradleDistribution() {}

    static File ensureGradle(File tools, String version,
            BuildEngine.Listener log) throws Exception {
        File gradle = new File(tools, "gradle-" + version);
        File launcher = new File(gradle,
                "lib/gradle-launcher-" + version + ".jar");
        if (ToolchainFiles.ok(launcher, 10000)) return gradle;
        // Extracao parcial em cache nao fica pra sempre.
        if (gradle.isDirectory()) Files.deleteRecursive(gradle);
        File zip = new File(tools, "gradle-" + version + ".zip");
        ToolchainFiles.downloadWithRetry(
                "https://services.gradle.org/distributions/"
                        + "gradle-" + version + "-bin.zip",
                zip, "Gradle " + version, log);
        GradleArchive.unzip(zip, tools);
        zip.delete();
        ToolchainFiles.require(launcher, 10000,
                "Gradle " + version);
        return gradle;
    }

    static boolean gradleOk(File tools, String version) {
        return ToolchainFiles.ok(new File(tools,
                "gradle-" + version
                        + "/lib/gradle-launcher-" + version
                        + ".jar"),
                10000);
    }

    /**
     * Versoes do Gradle ja em cache (pasta gradle-X.Y
     * com launcher integro), mais nova primeiro. E o
     * pool da faixa compativel: reusar uma delas evita
     * baixar outra distribuicao inteira (~110-130 MB)
     * so porque o wrapper pede outra versao da faixa.
     */
    static List<String> cachedGradleVersions(File tools) {
        List<String> out = new ArrayList<String>();
        File[] entries = tools == null ? null
                : tools.listFiles();
        if (entries == null) return out;
        for (File entry : entries) {
            String name = entry.getName();
            if (!entry.isDirectory()
                    || !name.startsWith("gradle-")) {
                continue;
            }
            String version = name.substring(
                    "gradle-".length());
            if (!version.matches("[0-9]+\\.[0-9]+"
                    + "(?:\\.[0-9]+)?")) {
                continue;
            }
            if (gradleOk(tools, version)) out.add(version);
        }
        java.util.Collections.sort(out,
                new java.util.Comparator<String>() {
                    @Override
                    public int compare(String a, String b) {
                        return GradleDetect.compareVersions(
                                b, a);
                    }
                });
        return out;
    }
}
