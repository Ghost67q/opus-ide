package com.opus.engine.buildgradler;

import com.opus.engine.EngineTexts;
import com.opus.engine.BuildEngine;
import com.opus.engine.Files;
import com.opus.engine.DebugInjector;
import com.opus.engine.Models;
import com.opus.engine.ProjectConfig;
import android.content.Context;
import java.io.File;

/**
 * Injecao da ferramenta de debug so na copia de
 * trabalho (source set debug) e localizacao do modulo
 * app; fonte do usuario nunca e tocada.
 */
final class GradleDebugInject {

    private GradleDebugInject() {}

    /**
     * Injeta a ferramenta de debug na copia de trabalho:
     * fontes em <modulo>/src/debug/java/opus/debug e
     * provider+activity em <modulo>/src/debug/AndroidManifest.xml
     * (source set debug: so a variante debug mescla). Nunca na
     * fonte do usuario. Falha aqui nao derruba o build: loga o
     * motivo e segue sem a ferramenta.
     */
    static void injectDebugTool(Context ctx,
            Models.ProjectInfo project, File projectDir,
            File work, BuildEngine.Listener log) {
        try {
            File module = GradleDebugInject.findAppModule(work,
                    project.config.gradleModule);
            if (module == null) {
                log.onLog(EngineTexts.t("s_tx_eng_45", "  aviso: modulo app nao encontrado; debug nao injetado"));
                return;
            }
            String moduleRel = GradleModuleFiles.relativePath(work, module);
            File sourceModule = moduleRel.isEmpty() ? projectDir
                    : new File(projectDir, moduleRel);
            // Fontes opus/debug do proprio usuario (main ou
            // debug): nao sobrescreve nem duplica classe.
            // Remove o que uma injecao anterior deixou na copia
            // e deixa o projeto como ele e.
            if (GradleDebugInject.hasOwnDebugSources(sourceModule)) {
                GradleDebugInject.removeInjected(module, sourceModule);
                log.onLog(EngineTexts.t("s_tx_eng_46", "  aviso: projeto ja tem opus/debug; debug nao injetado"));
                return;
            }
            // Package/versao reais do modulo Gradle (o config
            // da IDE pode estar velho num projeto importado);
            // so alimentam o DebugCore, sem mutar o config.
            ProjectConfig cfg = new ProjectConfig();
            cfg.packageName = GradleModuleFiles.gradleValue(module,
                    "applicationId\\s*=?\\s*[\"']([^\"']+)[\"']",
                    GradleModuleFiles.gradleValue(module,
                            "namespace\\s*=?\\s*[\"']([^\"']+)[\"']",
                            GradleModuleFiles.manifestPackage(module,
                                    project.config.packageName)));
            cfg.versionName = GradleModuleFiles.gradleValue(module,
                    "versionName\\s*=?\\s*[\"']([^\"']+)[\"']",
                    project.config.versionName);
            String code = GradleModuleFiles.gradleValue(module,
                    "versionCode\\s*=?\\s*([0-9]+)", null);
            cfg.versionCode = code != null
                    ? Integer.parseInt(code)
                    : project.config.versionCode;
            File generated = DebugInjector.generateSources(ctx,
                    new File(ctx.getCacheDir(), "gradle-debug"),
                    cfg);
            File generatedDir = new File(generated, "opus/debug");
            File targetDir = new File(module,
                    "src/debug/java/opus/debug");
            String[] names = {"OpusDebugProvider.java",
                    "DebugCore.java", "OpusDebugActivity.java"};
            for (String name : names) {
                // write-if-changed: mtime estavel, sem
                // recompilar a ferramenta a cada build.
                GradleWorkCopy.writeIfChanged(new File(targetDir, name),
                        Files.readText(
                                new File(generatedDir, name)));
            }
            File userManifest = new File(sourceModule,
                    "src/debug/AndroidManifest.xml");
            String base = userManifest.isFile()
                    ? Files.readText(userManifest) : null;
            String merged = GradleDebugManifest.mergeDebugManifest(base);
            if (merged != null) {
                GradleWorkCopy.writeIfChanged(new File(module,
                        "src/debug/AndroidManifest.xml"), merged);
            }
            log.onLog(EngineTexts.t("s_tx_eng_47", "  ferramenta de debug injetada"));
        } catch (Exception e) {
            log.onLog(EngineTexts.t("s_tx_eng_48", "  aviso: debug nao injetado ({0}); build segue",
                    e.getMessage()));
        }
    }

    /**
     * Modulo app da copia: app/ primeiro, raiz (modulo unico)
     * em seguida, senao o primeiro modulo de 1 nivel com
     * src/main/AndroidManifest.xml, preferindo quem aplica
     * com.android.application (biblioteca nao e o app).
     */
    static File findAppModule(File work,
                                      String preferredModule) {
        // Modulo registrado na deteccao (monorepo/clone)
        // vence a heuristica, se ainda existe na copia.
        if (preferredModule != null
                && !preferredModule.trim().isEmpty()) {
            File preferred = new File(work, preferredModule);
            if (new File(preferred,
                    "src/main/AndroidManifest.xml").isFile()) {
                return preferred;
            }
        }
        File app = new File(work, "app");
        if (new File(app, "src/main/AndroidManifest.xml")
                .isFile()) {
            return app;
        }
        if (new File(work, "src/main/AndroidManifest.xml")
                .isFile()) {
            return work;
        }
        File[] children = work.listFiles();
        if (children == null) return null;
        java.util.Arrays.sort(children,
                new java.util.Comparator<File>() {
                    @Override public int compare(File a, File b) {
                        return a.getName().compareTo(b.getName());
                    }
                });
        File fallback = null;
        for (File child : children) {
            String name = child.getName();
            if (!child.isDirectory() || name.equals("build")
                    || name.equals(".gradle")
                    || name.equals(".git")) {
                continue;
            }
            if (!new File(child,
                    "src/main/AndroidManifest.xml").isFile()) {
                continue;
            }
            if (fallback == null) fallback = child;
            String build = GradleModuleFiles.readQuiet(new File(child,
                    "build.gradle"))
                    + GradleModuleFiles.readQuiet(new File(child,
                            "build.gradle.kts"));
            if (build.contains("com.android.application")) {
                return child;
            }
        }
        return fallback;
    }

    static boolean hasOwnDebugSources(File module) {
        String[] dirs = {"src/main/java/opus/debug",
                "src/debug/java/opus/debug",
                "src/main/kotlin/opus/debug",
                "src/debug/kotlin/opus/debug"};
        for (String dir : dirs) {
            File[] files = new File(module, dir).listFiles();
            if (files == null) continue;
            for (File file : files) {
                if (file.isFile()) return true;
            }
        }
        return false;
    }

    /** Tira da copia o que injecao anterior deixou. */
    static void removeInjected(File module,
            File sourceModule) {
        try {
            File ownDir = new File(sourceModule,
                    "src/debug/java/opus/debug");
            File targetDir = new File(module,
                    "src/debug/java/opus/debug");
            String[] names = {"OpusDebugProvider.java",
                    "DebugCore.java", "OpusDebugActivity.java"};
            for (String name : names) {
                if (!new File(ownDir, name).isFile()) {
                    new File(targetDir, name).delete();
                }
            }
            File manifest = new File(module,
                    "src/debug/AndroidManifest.xml");
            if (manifest.isFile()) {
                String xml = Files.readText(manifest);
                if (xml.contains(
                        GradleSync.DEBUG_MARKER_START)) {
                    File userManifest = new File(sourceModule,
                            "src/debug/AndroidManifest.xml");
                    if (userManifest.isFile()) {
                        GradleWorkCopy.writeIfChanged(manifest,
                                GradleSync.stripInjected(xml));
                    } else {
                        manifest.delete();
                    }
                }
            }
        } catch (Exception ignored) {
        }
    }
}
