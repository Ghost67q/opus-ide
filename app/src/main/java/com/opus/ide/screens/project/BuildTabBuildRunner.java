package com.opus.ide.screens.project;

import android.view.View;
import com.opus.engine.BuildEngine;
import com.opus.engine.Models;
import com.opus.engine.Prefs;
import com.opus.ui.core.I18n;
import com.opus.ui.components.Dialogs;
import com.opus.ide.core.MainActivity;

/**
 * Build da aba Build (APK instalavel): progresso, log,
 * notificacao e instalar ao terminar. Preview rodando
 * nao para aqui; troca build x preview segue na fachada
 * (onMainButton/mainButtonLabel) e no SandboxLauncher.
 */
final class BuildTabBuildRunner {

    private final ProjectBuildTab owner;

    BuildTabBuildRunner(ProjectBuildTab owner) {
        this.owner = owner;
    }

    void startBuild() {
        if (owner.project == null) return;
        // Destino local: build/executar roda no ambiente de
        // execução e abre em tela cheia, sem baixar/instalar
        // o aplicativo no celular.
        if ("app".equals(owner.project.config.kind)
                && Prefs.runLocal(owner.activity)) {
            owner.runLocalFullscreen();
            return;
        }
        if (owner.building) {
            owner.activity.notice(I18n.t("s365"));
            owner.selectTab(owner.TAB_BUILD);
            return;
        }
        owner.building = true;
        owner.buildingProjectPath = owner.project.dir.getAbsolutePath();
        com.opus.ide.plugins.PluginEvents.buildStarted(
                owner.activity, owner.project);
        owner.buildLog.setLength(0);
        owner.selectTab(owner.TAB_BUILD);
        com.opus.engine.BuildEngine.clearCancel();
        owner.updateMainButton();
        if (owner.buildProgressBox != null) {
            owner.buildProgressBox.setVisibility(View.VISIBLE);
        }
        if (owner.buildConsole != null) {
            owner.buildConsole.setSectionState(
                    com.opus.ui.core.SectionState.AUTO, I18n.t("s346"));
            owner.buildConsole.setLogText("");
        }
        if (owner.stepView != null) owner.stepView.setText(I18n.t("s_ui_building"));
        if (owner.progress != null) owner.progress.setPercent(0.02f);
        if (owner.activity.buildNotifications != null) {
            owner.activity.buildNotifications.onBuildStarted(
                    owner.project.config.name);
        }

        final Models.ProjectInfo buildingProject = owner.project;
        owner.activity.runAsync(new Runnable() {
            @Override public void run() {
                // Build pesado nao pode disputar CPU com a UI.
                android.os.Process.setThreadPriority(
                        android.os.Process.THREAD_PRIORITY_BACKGROUND);
                try {
                    final Models.BuildResult result = BuildEngine.build(
                            owner.activity, buildingProject,
                            new BuildEngine.Listener() {
                                @Override
                                public void onStep(final String step, final float f) {
                                    owner.activity.postUi(new Runnable() {
                                        @Override public void run() {
                                            if (owner.activity.buildNotifications != null) {
                                                owner.activity.buildNotifications
                                                        .onProgress(step, f);
                                            }
                                            if (!owner.sameProject(buildingProject)) return;
                                            if (owner.stepView != null) owner.stepView.setText(step);
                                            if (owner.buildStepView != null) owner.buildStepView.setText("● " + step);
                                            if (owner.progress != null) owner.progress.setPercent(f);
                                        }
                                    });
                                }

                                @Override
                                public void onLog(final String line) {
                                    owner.activity.postUi(new Runnable() {
                                        @Override public void run() {
                                            owner.buildInstallBox.appendLog(line, buildingProject);
                                        }
                                    });
                                }
                            });
                    owner.activity.postUi(new Runnable() {
                        @Override public void run() {
                            owner.building = false;
                            owner.buildingProjectPath = null;
                            owner.activity.lastBuild = result;
                            if (owner.sameProject(buildingProject)) {
                                owner.lastApk = result.apk;
                                if (owner.buildButton != null) {
                                    owner.buildButton.setEnabled(true);
                                    owner.buildButton.setText(I18n.t("s342"));
                                }
                                if (owner.stepView != null) {
                                    owner.stepView.setText(I18n.t("s366")
                                            + String.format("%.1f",
                                                    result.durationMs / 1000f) + "s");
                                }
                                if (owner.progress != null) owner.progress.setPercent(1f);
                                if (owner.buildBuilt) owner.buildInstallBox.renderInstallBox(result.apk);
                            }
                            owner.activity.notice(I18n.t("s_ui_apk_generated") + result.apk.getName());
                            // Fora do app: notificação vira o resumo
                            // e instalar espera o toque nela.
                            boolean waitNotificationTap =
                                    owner.activity.buildNotifications != null
                                            && owner.activity.buildNotifications
                                                    .onBuildFinished(
                                                            result.apk,
                                                            result.projectName,
                                                            result.packageName,
                                                            buildingProject.config
                                                                    .versionName,
                                                            result.durationMs);
                            if (Prefs.installAfterBuild(owner.activity)
                                    && !waitNotificationTap) {
                                owner.activity.installActions.installApk(result.apk);
                            }
                            com.opus.ide.plugins.PluginEvents
                                    .buildFinished(owner.activity,
                                            buildingProject, true,
                                            false, result.apk.getName());
                        }
                    });
                } catch (final Throwable t) {
                    // Inclui Error (memória, classe faltando no ECJ/D8):
                    // mostra o erro em vez de fechar a IDE.
                    owner.activity.postUi(new Runnable() {
                        @Override public void run() {
                            owner.building = false;
                            owner.buildingProjectPath = null;
                            if (com.opus.engine.BuildEngine
                                    .isCancelled()) {
                                owner.buildInstallBox.appendLog(
                                        I18n.t("s_ui_build_cancelled"),
                                        buildingProject);
                                if (owner.buildButton != null) {
                                    owner.buildButton.setEnabled(true);
                                    owner.buildButton.setText(
                                            I18n.t("s342"));
                                }
                                if (owner.progress != null) {
                                    owner.progress.setPercent(0);
                                }
                                com.opus.ide.plugins.PluginEvents
                                        .buildFinished(owner.activity,
                                                buildingProject, false,
                                                true, "");
                                return;
                            }
                            // Mensagem curta: o diagnostico
                            // completo ja saiu no log, uma vez.
                            String shortError = com.opus.engine
                                    .build.BuildLog.shortMessage(
                                            MainActivity.messageOf(t));
                            if (owner.activity.buildNotifications != null) {
                                owner.activity.buildNotifications.onBuildFailed(
                                        shortError);
                            }
                            if (owner.sameProject(buildingProject)) {
                                if (owner.buildButton != null) {
                                    owner.buildButton.setEnabled(true);
                                    owner.buildButton.setText(I18n.t("s342"));
                                }
                                if (owner.stepView != null) owner.stepView.setText(I18n.t("s367"));
                                if (owner.progress != null) owner.progress.setPercent(0);
                                owner.buildInstallBox.appendLog("ERRO: " + shortError,
                                        buildingProject);
                            }
                            if ("project".equals(owner.activity.currentScreenName())
                                    && owner.sameProject(buildingProject)) {
                                Dialogs.confirm(owner.activity,
                                        I18n.t("s368"),
                                        owner.buildInstallBox.friendlyBuildError(t)
                                                + I18n.t("s369")
                                                + shortError
                                                + I18n.t("s370")
                                                + I18n.t("s371"),
                                        I18n.t("s_clone_ok"), null);
                            } else {
                                owner.activity.notice(I18n.t("s372")
                                        + shortError);
                            }
                            com.opus.ide.plugins.PluginEvents
                                    .buildFinished(owner.activity,
                                            buildingProject, false,
                                            false, shortError);
                        }
                    });
                }
            }
        });
    }
}
