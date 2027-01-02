package com.opus.engine.buildgradler;

import com.opus.engine.EngineTexts;
import com.opus.engine.BuildEngine;
import com.opus.engine.Files;
import com.opus.engine.Models;
import com.opus.engine.ProjectManager;
import android.content.Context;
import java.io.File;
import java.util.List;

/**
 * Orquestracao do build Gradle: preparar, montar
 * comando/ambiente, executar com fallback do preview
 * enxuto e empacotar. Regra de cada fase mora no
 * modulo da fase.
 */
final class GradleBuild {

    private GradleBuild() {}

    static Models.BuildResult build(Context ctx,
            Models.ProjectInfo project,
            BuildEngine.Listener log, boolean preview,
            boolean forceFullPreview) throws Exception {
        GradleBuildPlan plan = GradleBuildPrepare.prepare(
                ctx, project, log, preview,
                forceFullPreview);
        try {
            GradleCommand.create(plan);
            return execute(plan);
        } finally {
            // Senha de assinatura nao fica em disco alem
            // do build.
            if (plan.signPropsFile != null) {
                plan.signPropsFile.delete();
            }
        }
    }

    /** Roda, com fallback nomeado do preview enxuto. */
    private static Models.BuildResult execute(
            GradleBuildPlan plan) throws Exception {
        GradleRunState.checkCancelled();
        plan.apkSnapshot = GradleApkFind.snapshot(
                plan.work, plan.task);
        int exit = GradleRunner.runWithOomRetry(plan.builder, plan.log);
        if (exit != 0 && plan.previewLean && GradleRunState.lastTaskNotFound) {
            // AGP do projeto sem alguma tarefa enxuta:
            // assembleDebug completo, sem esconder o desvio.
            plan.log.onLog(EngineTexts.t("s_tx_eng_12", "  preview enxuto sem tarefa neste AGP; assembleDebug completo"));
            List<String> cmd = plan.builder.command();
            cmd.removeAll(plan.gradleTasks);
            int at = cmd.indexOf(
                    "-Pandroid.aapt2FromMavenOverride="
                            + plan.aapt2Path);
            cmd.add(at < 0 ? cmd.size() : at, plan.task);
            plan.previewLean = false;
            GradleRunState.checkCancelled();
            GradlePreviewTasks.deleteStalePreviewPackage(plan.ctx, plan.projectDir, plan.log,
                    "tarefa enxuta inexistente");
            exit = GradleRunner.runWithOomRetry(plan.builder, plan.log);
        }
        if (exit != 0) {
            throw new IllegalStateException(
                    GradleOutput.gradleFailureMessage(exit));
        }
        if (plan.previewLean) {
            File outDir = ProjectManager.projectOutputsDir(plan.ctx,
                    plan.projectDir);
            outDir.mkdirs();
            plan.log.onStep(EngineTexts.t("s_tx_eng_19", "Gradle · montando preview"), -1f);
            File previewApk = GradlePreviewPackage.assemblePreviewPackage(plan.appModule,
                    new File(outDir, "preview.apk"),
                    plan.previewAgpMajor, plan.log);
            if (previewApk != null) {
                plan.log.onStep(EngineTexts.t("s_tx_eng_195", "Gradle · pronto"), 1f);
                plan.log.onLog(EngineTexts.t("s_tx_eng_13", "  preview pronto ({0}, {1} tarefas)",
                        Files.humanSize(previewApk.length()),
                        GradleRunState.lastTaskLines));
                return new Models.BuildResult(previewApk,
                        System.currentTimeMillis() - plan.started,
                        plan.project.config.name,
                        plan.project.config.packageName);
            }
            plan.log.onLog(EngineTexts.t("s_tx_eng_14", "  preview enxuto falhou ({0}); assembleDebug completo",
                    GradleRunState.lastPreviewLeanFailure != null
                            ? GradleRunState.lastPreviewLeanFailure
                            : EngineTexts.t("s_tx_eng_2", "nao")));
            GradlePreviewTasks.deleteStalePreviewPackage(plan.ctx, plan.projectDir, plan.log,
                    "montagem enxuta nao fechou");
            List<String> cmd = plan.builder.command();
            cmd.removeAll(plan.gradleTasks);
            int at = cmd.indexOf(
                    "-Pandroid.aapt2FromMavenOverride="
                            + plan.aapt2Path);
            cmd.add(at < 0 ? cmd.size() : at, plan.task);
            GradleRunState.checkCancelled();
            exit = GradleRunner.runWithOomRetry(plan.builder, plan.log);
            if (exit != 0) {
                throw new IllegalStateException(
                        GradleOutput.gradleFailureMessage(exit));
            }
        }
        return GradlePackaging.packageApk(plan);
    }
}
