package com.opus.engine.buildgradler;

import com.opus.engine.EngineTexts;
import com.opus.engine.Models;
import com.opus.engine.Files;
import com.opus.engine.Prefs;
import com.opus.engine.ProjectManager;
import com.opus.engine.ExternalModules;
import com.opus.engine.build.SignStage;
import android.os.Build;

import java.io.File;

/**
 * Pos-build: acha o APK, assina release unsigned
 * com a chave da sessao/debug (sem tocar no
 * build.gradle), copia pra saida e pra build/ visivel.
 */
final class GradlePackaging {

    private GradlePackaging() {}

    static Models.BuildResult packageApk(
            GradleBuildPlan plan) throws Exception {
        File apk = GradleSync.findApk(plan.work, plan.task);
        if (apk == null) {
            // So split de outra arquitetura: copia o
            // artefato, avisa nomeado e falha -- nunca
            // entrega como sucesso instalavel.
            File foreign = GradleApkFind
                    .findIncompatibleApk(plan.work, plan.task);
            if (foreign != null) {
                throw incompatible(plan, foreign);
            }
            throw new IllegalStateException(
                    EngineTexts.t("s_tx_eng_18", "Gradle terminou sem APK"));
        }
        File outDir = ProjectManager.projectOutputsDir(plan.ctx,
                plan.projectDir);
        outDir.mkdirs();
        plan.log.onStep(EngineTexts.t("s_tx_eng_20", "Gradle · empacotando APK"), -1f);
        // Release sem signingConfig: o AGP entrega
        // *-unsigned.apk, que nao instala ("pacote
        // invalido"). A IDE assina pos-build com a chave da
        // sessao Assinatura (keystore do projeto) ou a debug
        // integrada, sem tocar no build.gradle do usuario.
        // Se o projeto assina sozinho, o APK ja vem assinado
        // e nada muda. O assinado vai direto pra saida (nao
        // pra copia de trabalho, senao um app-release.apk
        // velho nosso mascararia um unsigned novo).
        boolean unsigned = apk.getName().endsWith("-unsigned.apk");
        String finalName = unsigned
                ? apk.getName().replace("-unsigned.apk", ".apk")
                : apk.getName();
        File copy = new File(outDir, finalName);
        if (unsigned) {
            plan.log.onStep(EngineTexts.t("s_tx_eng_21", "Gradle · assinando APK"), -1f);
            SignStage.sign(plan.ctx, plan.project, plan.project.config,
                    apk, copy);
            ExternalModules.verify(copy);
            boolean custom = "custom".equals(
                    plan.project.config.signMode)
                    && plan.project.config.keystorePath != null
                    && !plan.project.config.keystorePath.isEmpty();
            plan.log.onLog(EngineTexts.t("s_tx_eng_15", "  assinado com {0}", custom
                    ? EngineTexts.t("s_tx_eng_16", "a keystore do projeto")
                    : EngineTexts.t("s_tx_eng_17", "a chave debug da IDE")));
            // Unsigned de build anterior na saida nao fica
            // pra tela oferecer por engano.
            File staleUnsigned = new File(outDir,
                    apk.getName());
            if (staleUnsigned.isFile()) staleUnsigned.delete();
        } else if (!copy.isFile()
                || copy.length() != apk.length()
                || copy.lastModified() < apk.lastModified()) {
            // Build repetido sem mudanca: APK identico ja
            // esta na saida, nao recopia.
            Files.copy(apk, copy);
            copy.setLastModified(apk.lastModified());
        }
        // Mesma preferencia do motor nativo: copia visivel
        // em <projeto>/build/ quando ligada.
        if (Prefs.copyApkToProjectBuild(plan.ctx)) {
            try {
                File visibleDir = new File(plan.sourceRoot, "build");
                visibleDir.mkdirs();
                File visible = new File(visibleDir,
                        copy.getName());
                if (!visible.isFile()
                        || visible.length() != copy.length()
                        || visible.lastModified()
                                < copy.lastModified()) {
                    Files.copy(copy, visible);
                    visible.setLastModified(
                            copy.lastModified());
                }
                plan.log.onLog(EngineTexts.t("s_tx_eng_194", "  copia em build/: {0}",
                        visible.getAbsolutePath()));
            } catch (Throwable copyError) {
                plan.log.onLog(EngineTexts.t("s_tx_eng_23", "  aviso: copia p/ build/ falhou ({0})", copyError.getMessage()));
            }
        }
        plan.log.onStep(EngineTexts.t("s_tx_eng_195", "Gradle · pronto"), 1f);
        plan.log.onLog(EngineTexts.t("s_tx_eng_196", "✓ APK Gradle: {0} · {1}", copy.getName(),
                Files.humanSize(copy.length())) + " · "
                + com.opus.engine.build.BuildLog.elapsed(
                        System.currentTimeMillis() - plan.started));
        return new Models.BuildResult(copy,
                System.currentTimeMillis() - plan.started,
                plan.project.config.name, plan.project.config.packageName);
    }

    /**
     * Build gerou APK, mas so de arquitetura que o
     * aparelho nao roda (split sem a ABI dele). O
     * artefato vai pra saida e pra build/ visivel pra
     * nao se perder, com aviso nomeado; o build falha
     * nomeando em vez de oferecer instalacao invalida.
     */
    private static IllegalStateException incompatible(
            GradleBuildPlan plan, File foreign) {
        String deviceAbi = Build.SUPPORTED_ABIS.length > 0
                ? Build.SUPPORTED_ABIS[0] : "?";
        try {
            File outDir = ProjectManager.projectOutputsDir(
                    plan.ctx, plan.projectDir);
            outDir.mkdirs();
            File copy = new File(outDir, foreign.getName());
            Files.copy(foreign, copy);
            if (Prefs.copyApkToProjectBuild(plan.ctx)) {
                File visibleDir = new File(plan.sourceRoot,
                        "build");
                visibleDir.mkdirs();
                Files.copy(copy, new File(visibleDir,
                        copy.getName()));
            }
        } catch (Throwable copyError) {
            plan.log.onLog(EngineTexts.t("s_tx_eng_23",
                    "  aviso: copia p/ build/ falhou ({0})",
                    copyError.getMessage()));
        }
        plan.log.onLog(EngineTexts.t("s_tx_eng_254",
                "  aviso: {0} copiado, mas nao instala neste aparelho ({1})",
                foreign.getName(), deviceAbi));
        return new IllegalStateException(EngineTexts.t(
                "s_tx_eng_253",
                "APK gerado so para outra arquitetura: {0} (aparelho: {1}); nao instala aqui",
                foreign.getName(), deviceAbi));
    }
}
