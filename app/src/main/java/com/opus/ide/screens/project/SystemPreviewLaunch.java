package com.opus.ide.screens.project;

import com.opus.engine.BuildEngine;
import com.opus.engine.Installer;
import com.opus.engine.Models;
import com.opus.engine.systempreview.SystemPreviewInfo;
import com.opus.engine.systempreview.SystemPreviewServer;
import com.opus.engine.systempreview.SystemPreviewTemplate;
import com.opus.ui.components.Dialogs;
import com.opus.ui.core.I18n;
import com.opus.ui.core.UiText;

import java.io.File;

/**
 * Fluxo do preview system ao executar: mostra gerando
 * APK preview, instalado e atual manda direto pro
 * preview no sistema; nao instalado/desatualizado pede
 * pra instalar e, apos instalar, continua pro preview.
 * Separado do ambiente virtual.
 */
final class SystemPreviewLaunch {

    private SystemPreviewLaunch() {}

    static void launch(final ProjectExecutionTab host,
                       final Models.ProjectInfo target,
                       final File apk) {
        status(host,
                I18n.t("s_preview_system_building"));
        host.execLog(I18n.t(
                "s_preview_system_building"));
        host.activity.runAsync(new Runnable() {
            @Override public void run() {
                try {
                    final SystemPreviewInfo info =
                            SystemPreviewInfo.read(
                                    target);
                    final boolean needs =
                            SystemPreviewTemplate
                                    .needsInstall(
                                            host.activity,
                                            target, info);
                    host.activity.postUi(
                            new Runnable() {
                                @Override
                                public void run() {
                                    if (!needs) {
                                        launchServer(
                                                host,
                                                target,
                                                apk);
                                    } else {
                                        askInstall(
                                                host,
                                                target,
                                                apk,
                                                info);
                                    }
                                }
                            });
                } catch (final Exception e) {
                    host.activity.postUi(
                            new Runnable() {
                                @Override
                                public void run() {
                                    fail(host, e);
                                }
                            });
                }
            }
        });
    }

    private static void askInstall(
            final ProjectExecutionTab host,
            final Models.ProjectInfo target,
            final File apk,
            final SystemPreviewInfo info) {
        boolean installed = info.installed(
                host.activity);
        Dialogs.decision(host.activity,
                I18n.t(installed
                        ? "s_preview_system_update"
                        : "s_preview_system_install"),
                UiText.muted(host.activity,
                        I18n.t("s_preview_system_ask_sub")
                                + info.previewPackage),
                I18n.t(installed
                        ? "s_preview_system_update"
                        : "s_preview_system_install"),
                I18n.t("s_explorer_cancel"),
                new Runnable() {
                    @Override public void run() {
                        buildAndInstall(host, target,
                                apk, info);
                    }
                },
                new Runnable() {
                    @Override public void run() {
                        status(host, I18n.t(
                                "s_preview_system_missing"));
                        host.execLog(I18n.t(
                                "s_preview_system_cancelled"));
                    }
                });
    }

    private static void buildAndInstall(
            final ProjectExecutionTab host,
            final Models.ProjectInfo target,
            final File apk,
            final SystemPreviewInfo info) {
        status(host,
                I18n.t("s_preview_system_building"));
        host.activity.runAsync(new Runnable() {
            @Override public void run() {
                try {
                    final File previewApk =
                            SystemPreviewTemplate.build(
                                    host.activity,
                                    target, info,
                                    new BuildEngine
                                            .Listener() {
                                        @Override
                                        public void onStep(
                                                final String
                                                        step,
                                                float f) {
                                            host.activity
                                                    .postUi(new Runnable() {
                                                        @Override
                                                        public void run() {
                                                            status(host, step);
                                                        }
                                                    });
                                        }

                                        @Override
                                        public void onLog(
                                                String line) {
                                        }
                                    });
                    host.activity.postUi(
                            new Runnable() {
                                @Override
                                public void run() {
                                    install(host,
                                            target, apk,
                                            info,
                                            previewApk);
                                }
                            });
                } catch (final Exception e) {
                    host.activity.postUi(
                            new Runnable() {
                                @Override
                                public void run() {
                                    fail(host, e);
                                }
                            });
                }
            }
        });
    }

    private static void install(
            final ProjectExecutionTab host,
            final Models.ProjectInfo target,
            final File apk,
            final SystemPreviewInfo info,
            File previewApk) {
        status(host,
                I18n.t("s_preview_system_installing"));
        host.execLog(I18n.t(
                "s_preview_system_installing"));
        try {
            Installer.installBest(
                    host.activity, previewApk);
        } catch (Exception e) {
            fail(host, e);
            return;
        }
        // Instalacao e do sistema: espera o pacote
        // aparecer na versao gerada e continua sozinho
        // pro preview, sem sair-e-entrar.
        host.activity.runAsync(new Runnable() {
            @Override public void run() {
                for (int i = 0; i < 180; i++) {
                    try {
                        Thread.sleep(1000);
                    } catch (InterruptedException e) {
                        return;
                    }
                    if (!SystemPreviewTemplate
                            .needsInstall(
                                    host.activity,
                                    target, info)) {
                        host.activity.postUi(
                                new Runnable() {
                                    @Override
                                    public void run() {
                                        launchServer(
                                                host,
                                                target,
                                                apk);
                                    }
                                });
                        return;
                    }
                }
                host.activity.postUi(new Runnable() {
                    @Override public void run() {
                        status(host, I18n.t(
                                "s_preview_system_missing"));
                        host.execLog(I18n.t(
                                "s_preview_system_cancelled"));
                    }
                });
            }
        });
    }

    private static void launchServer(
            final ProjectExecutionTab host,
            Models.ProjectInfo target, File apk) {
        status(host,
                I18n.t("s_preview_system_connecting"));
        SystemPreviewServer.launch(
                host.activity, target, apk,
                new SystemPreviewServer.Listener() {
                    @Override
                    public void onLog(final String line) {
                        host.activity.postUi(
                                new Runnable() {
                                    @Override
                                    public void run() {
                                        host.execLog(line);
                                    }
                                });
                    }

                    @Override
                    public void onState(
                            final String state) {
                        host.activity.postUi(
                                new Runnable() {
                                    @Override
                                    public void run() {
                                        if ("running"
                                                .equals(state)) {
                                            status(host,
                                                    I18n.t("s_preview_system_running"));
                                        } else if ("connecting"
                                                .equals(state)) {
                                            status(host,
                                                    I18n.t("s_preview_system_connecting"));
                                        }
                                    }
                                });
                    }
                });
    }

    private static void status(
            ProjectExecutionTab host, String text) {
        if (host.previewStatus != null) {
            host.previewStatus.setText(text);
        }
        if (host.stepView != null) {
            host.stepView.setText(text);
        }
    }

    private static void fail(
            ProjectExecutionTab host, Exception e) {
        String message = e.getMessage() == null
                ? e.getClass().getSimpleName()
                : e.getMessage();
        status(host, message);
        host.execLog(message);
    }
}
