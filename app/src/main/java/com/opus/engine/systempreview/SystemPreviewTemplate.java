package com.opus.engine.systempreview;

import android.content.Context;

import com.opus.engine.BuildEngine;
import com.opus.engine.Files;
import com.opus.engine.Models;
import com.opus.engine.ProjectConfig;

import java.io.File;
import java.io.InputStream;
import java.util.Map;

/**
 * Gera e compila o APK preview system do projeto:
 * projeto sintetico com bootstrap + stubs dos
 * componentes, permissoes do sistema e do projeto,
 * icone real do projeto, assinado com a debug key da
 * IDE pra atualizar por cima. Manifesto/icone mudou =
 * gerar de novo; codigo segue via payload.
 */
public final class SystemPreviewTemplate {

    private static final String[] SOURCES = {
            "BootstrapActivity.java",
            "PayloadClient.java",
            "PayloadLoader.java",
            "PayloadRuntime.java",
            "PayloadContext.java",
            "PayloadInstrumentation.java",
            "PayloadService.java",
            "PayloadReceiver.java",
            "PayloadProvider.java",
    };

    private SystemPreviewTemplate() {}

    public static File previewApk(Context ctx,
                                  SystemPreviewInfo info) {
        return new File(new File(ctx.getFilesDir(),
                "system-preview"), info.previewPackage
                + ".apk");
    }

    /**
     * true se o APK preview precisa (re)instalar.
     * Hash so vira confirmado quando o pacote instalado
     * alcanca a versao gerada: cancelar a instalacao
     * nao marca como pronto.
     */
    public static boolean needsInstall(
            Context ctx, Models.ProjectInfo project,
            SystemPreviewInfo info) {
        int installed = info.installedVersion(ctx);
        if (installed < 0) return true;
        if (info.manifestHash.equals(
                SystemPreviewPrefs.manifestHash(
                        ctx, project.dir))) {
            return false;
        }
        if (info.manifestHash.equals(
                SystemPreviewPrefs.pendingHash(
                        ctx, project.dir))
                && installed >= SystemPreviewPrefs
                        .pendingVersion(ctx,
                                project.dir)) {
            SystemPreviewPrefs.setManifestHash(
                    ctx, project.dir, info.manifestHash);
            return false;
        }
        return true;
    }

    public static File build(Context ctx,
                             Models.ProjectInfo project,
                             SystemPreviewInfo info,
                             BuildEngine.Listener listener)
            throws Exception {
        File root = new File(ctx.getFilesDir(),
                "system-preview/project-"
                        + info.previewPackage);
        File srcMain = new File(root,
                "app/src/main");
        File javaDir = new File(srcMain,
                "java/opus/systempreview");
        // Sintetico limpo a cada geracao: stub/icone
        // de componente que saiu nao fica pra tras.
        deleteTree(new File(srcMain, "res"));
        deleteTree(javaDir);
        javaDir.mkdirs();
        new File(srcMain, "res/values").mkdirs();

        for (String source : SOURCES) {
            InputStream in = ctx.getAssets().open(
                    "system-preview/" + source);
            byte[] bytes = Files.readAll(in);
            in.close();
            Files.writeBytes(new File(javaDir, source),
                    bytes);
        }
        for (Map.Entry<String, String> stub :
                info.gen.stubSources().entrySet()) {
            File out = new File(javaDir, stub.getKey());
            out.getParentFile().mkdirs();
            Files.writeText(out, stub.getValue());
        }
        for (Map.Entry<String, File> icon :
                info.iconFiles.entrySet()) {
            File out = new File(srcMain,
                    "res/" + icon.getKey());
            out.getParentFile().mkdirs();
            Files.copy(icon.getValue(), out);
        }
        // Values extraidos do fechamento de recursos
        // (icone -> @color, @xml -> @string etc.):
        // sem eles o aapt2 link falha no sintetico.
        // Os @xml referenciados ja vem em iconFiles
        // com o fechamento deles.
        for (Map.Entry<String, String> text :
                info.syntheticResText.entrySet()) {
            File out = new File(srcMain,
                    "res/" + text.getKey());
            out.getParentFile().mkdirs();
            Files.writeText(out, text.getValue());
        }
        Files.writeText(new File(srcMain,
                "res/values/strings.xml"),
                "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"
                        + "<resources><string name=\"app_name\">"
                        + escape(info.label)
                        + " (Preview)</string></resources>\n");
        Files.writeText(new File(srcMain,
                "AndroidManifest.xml"),
                info.gen.manifest(
                        SystemPreviewInfo.allPermissions(),
                        info.syntheticIconRef,
                        info.syntheticRoundIconRef));

        ProjectConfig config = new ProjectConfig();
        config.name = info.label + " (Preview)";
        config.packageName = info.previewPackage;
        config.id = info.previewPackage;
        config.type = ProjectConfig.TYPE_JAVA;
        config.kind = "app";
        config.gradle = false;
        config.versionName = "1.0";
        config.versionCode = SystemPreviewPrefs
                .nextVersionCode(ctx, project.dir);
        config.javaVersion = "17";
        config.minSdk = Math.max(26,
                project.config.minSdk);
        config.targetSdk = project.config.targetSdk;
        config.buildMode = ProjectConfig.MODE_DEBUG;
        config.nativeEnabled = false;
        Models.ProjectInfo synthetic =
                new Models.ProjectInfo(root, config, false);
        Models.BuildResult result = BuildEngine.build(
                ctx, synthetic, listener);
        File out = previewApk(ctx, info);
        out.getParentFile().mkdirs();
        Files.copy(result.apk, out);
        SystemPreviewPrefs.setPending(
                ctx, project.dir, info.manifestHash,
                config.versionCode);
        return out;
    }

    private static void deleteTree(File file) {
        if (file == null || !file.exists()) return;
        File[] children = file.listFiles();
        if (children != null) {
            for (File child : children) {
                deleteTree(child);
            }
        }
        file.delete();
    }

    private static String escape(String text) {
        return text == null ? "App" : text
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;");
    }
}
