package com.opus.engine.buildgradler;

import com.opus.engine.BuildEngine;
import com.opus.engine.EngineTexts;
import com.opus.engine.Files;
import java.io.File;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * android.jar referenciado como dependencia de arquivo
 * (files("libs/android.jar")) e ausente na copia de
 * trabalho: e o padrao de modulo java-library que
 * compila contra a API do Android sem plugin Android
 * (framework-stubs), com o jar fora do repo
 * (.gitignore) esperando copia manual do SDK. Sem ele
 * o javac morre com "package android.* does not exist"
 * e o Gradle so diz "Compilation failed". A IDE ja
 * instala a platform do compileSdk: o android.jar dela
 * entra na copia (fonte do usuario intocada), so onde
 * o build script referencia e o arquivo falta.
 */
final class GradleAndroidJar {

    private GradleAndroidJar() {}

    private static final Pattern FILE_DEP = Pattern.compile(
            "(?:files|file)\\s*\\(\\s*[\"']([^\"']+)[\"']");

    static void supplyMissing(File work, File sdkRoot,
            int compileSdk, int compileSdkMinor,
            BuildEngine.Listener log) {
        try {
            File platform = SdkInstall.platformDir(
                    sdkRoot, compileSdk, compileSdkMinor);
            if (platform == null) return;
            File androidJar = new File(platform, "android.jar");
            if (!androidJar.isFile()) return;
            supply(work, work, androidJar, compileSdk, log, 0);
        } catch (Exception e) {
            log.onLog(EngineTexts.t("s_tx_eng_214",
                    "  aviso: android.jar do SDK nao fornecido ({0})",
                    e.getMessage()));
        }
    }

    private static void supply(File work, File dir,
            File androidJar, int compileSdk,
            BuildEngine.Listener log, int depth)
            throws Exception {
        if (depth > 8) return;
        File[] children = dir.listFiles();
        if (children == null) return;
        for (File child : children) {
            String name = child.getName();
            if (child.isDirectory()) {
                if (name.equals("build")
                        || name.equals(".gradle")
                        || name.equals(".git")) {
                    continue;
                }
                supply(work, child, androidJar,
                        compileSdk, log, depth + 1);
                continue;
            }
            if (!name.equals("build.gradle")
                    && !name.equals("build.gradle.kts")) {
                continue;
            }
            Matcher matcher = FILE_DEP.matcher(
                    Files.readText(child));
            while (matcher.find()) {
                String rel = matcher.group(1);
                if (!rel.endsWith("android.jar")
                        || rel.startsWith("/")
                        || rel.contains("$")) {
                    continue;
                }
                File target = new File(dir, rel)
                        .getCanonicalFile();
                if (!target.getPath().startsWith(
                        work.getCanonicalPath() + "/")
                        || target.isFile()) {
                    continue;
                }
                Files.copy(androidJar, target);
                log.onLog(EngineTexts.t("s_tx_eng_215",
                        "  android.jar (SDK {0}) fornecido: {1}",
                        compileSdk,
                        target.getPath().substring(
                                work.getCanonicalPath()
                                        .length() + 1)));
            }
        }
    }
}
