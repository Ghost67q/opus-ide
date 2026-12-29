package com.opus.engine.buildgradler;

import java.io.File;
import java.util.regex.Matcher;
import com.opus.engine.Files;
import java.util.regex.Pattern;

/**
 * Leitura quieta de arquivos do modulo (build files,
 * manifest) e caminho relativo entre pastas.
 */
final class GradleModuleFiles {

    private GradleModuleFiles() {}

    /** Primeiro grupo do regex nos build.gradle(.kts). */
    static String gradleValue(File module, String regex,
            String fallback) {
        String text = GradleModuleFiles.readQuiet(new File(module, "build.gradle"))
                + GradleModuleFiles.readQuiet(new File(module, "build.gradle.kts"));
        Matcher matcher = Pattern.compile(regex).matcher(text);
        return matcher.find() ? matcher.group(1) : fallback;
    }

    static String manifestPackage(File module,
            String fallback) {
        String text = GradleModuleFiles.readQuiet(new File(module,
                "src/main/AndroidManifest.xml"));
        Matcher matcher = Pattern.compile(
                "package\\s*=\\s*\"([^\"]+)\"").matcher(text);
        return matcher.find() ? matcher.group(1) : fallback;
    }

    /** Caminho de file relativo a base ("" se forem o mesmo). */
    static String relativePath(File base, File file) {
        if (base == null || file == null) return "";
        try {
            String basePath = base.getCanonicalPath();
            String filePath = file.getCanonicalPath();
            if (filePath.equals(basePath)) return "";
            if (filePath.startsWith(basePath + File.separator)) {
                return filePath.substring(basePath.length() + 1)
                        .replace(File.separatorChar, '/');
            }
        } catch (Throwable ignored) {}
        return file.getName();
    }

    static String readQuiet(File file) {
        try {
            return file.isFile() ? Files.readText(file) : "";
        } catch (Exception e) {
            return "";
        }
    }
}
