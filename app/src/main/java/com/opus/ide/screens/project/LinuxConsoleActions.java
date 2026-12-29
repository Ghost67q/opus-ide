package com.opus.ide.screens.project;

import android.view.View;

import com.opus.engine.linux.LinuxConsole;
import com.opus.engine.linux.LinuxSession;
import com.opus.ui.components.AnchoredMenu;
import com.opus.ui.components.Dialogs;
import com.opus.ui.core.I18n;

import java.io.File;

/**
 * Acoes da sessao humana: iniciar/parar/reiniciar aqui,
 * interromper, menu do topo e desinstalar com confirmacao.
 */
final class LinuxConsoleActions {

    private final ProjectConsoleTab owner;

    LinuxConsoleActions(ProjectConsoleTab owner) {
        this.owner = owner;
    }

    void startHumanSession() {
        // Instalacao antiga sem listas de pacotes: update
        // em segundo plano antes de abrir (sem travar a
        // tela), senao apt install nao acha pacote nenhum.
        LinuxConsole.Status status = owner.linux().status();
        if ((!status.packageListsReady
                || status.packageListsStale
                || status.dpkgInterrupted)
                && !ProjectConsoleTab.updatingPackages) {
            ProjectConsoleTab.updatingPackages = true;
            owner.consoleSignature = "";
            owner.refreshConsole();
            owner.activity.runAsync(new Runnable() {
                @Override public void run() {
                    final boolean ready =
                            owner.linux().ensureGuestReady();
                    owner.activity.postUi(new Runnable() {
                        @Override public void run() {
                            ProjectConsoleTab.updatingPackages = false;
                            if (!ready) {
                                owner.activity.notice(I18n.t(
                                        owner.linux().status()
                                                .packageListsReady
                                                ? "s_linux_dpkg_repair_hint"
                                                : "s_linux_packages_offline"));
                            }
                            doStartHumanSession();
                        }
                    });
                }
            });
            return;
        }
        doStartHumanSession();
    }

    void doStartHumanSession() {
        owner.bridge.resetUtf8();
        try {
            LinuxSession session = owner.linux().startSession(ProjectConsoleTab.HUMAN,
                    owner.project.dir, owner.bridge.SESSION_LISTENER);
            if (session.isRunning()) {
                ProjectConsoleTab.sessionProjectPath =
                        owner.project.dir.getAbsolutePath();
                owner.hasExitCode = false;
            }
        } catch (Exception e) {
            owner.activity.notice(owner.fmt("s_linux_start_failed",
                    String.valueOf(e.getMessage())));
        }
        owner.consoleSignature = "";
        owner.refreshConsole();
        owner.input.refreshEditLine();
        LinuxSession started = owner.linux().session(ProjectConsoleTab.HUMAN);
        if (owner.linuxTerminal != null && started != null
                && started.isRunning()) {
            owner.linuxTerminal.focusTerminal();
        }
    }

    void stopHumanSession() {
        owner.activity.runAsync(new Runnable() {
            @Override public void run() {
                owner.linux().stopSession(ProjectConsoleTab.HUMAN);
                owner.activity.postUi(new Runnable() {
                    @Override public void run() {
                        owner.consoleSignature = "";
                        owner.refreshConsole();
                    }
                });
            }
        });
    }

    void restartHumanSessionHere() {
        final File dir = owner.project.dir;
        owner.activity.runAsync(new Runnable() {
            @Override public void run() {
                owner.linux().stopSession(ProjectConsoleTab.HUMAN);
                owner.activity.postUi(new Runnable() {
                    @Override public void run() {
                        if (owner.project != null
                                && dir.equals(owner.project.dir)) {
                            startHumanSession();
                        } else {
                            owner.consoleSignature = "";
                            owner.refreshConsole();
                        }
                    }
                });
            }
        });
    }

    void interruptSession() {
        LinuxSession session = owner.linux().session(ProjectConsoleTab.HUMAN);
        if (session == null || !session.isRunning()) {
            owner.activity.notice(I18n.t("s_linux_not_running"));
            return;
        }
        // SIGINT de verdade no processo (byte Ctrl+C em pipe
        // nao interrompe o job); eco visual do ^C.
        session.interrupt();
        ProjectConsoleTab.lineEditor.clear();
        owner.historyIndex = -1;
        owner.bridge.appendOutput("^C\n");
        owner.input.refreshEditLine();
    }

    /** Menu do topo com o console parado: mesmo popup
     *  ancorado do componente, sem sheet. */
    void showConsoleMenu(View anchor) {
        AnchoredMenu.show(anchor,
                new AnchoredMenu.Item(
                        I18n.t("s_linux_details"), false,
                        new Runnable() {
                            @Override public void run() {
                                owner.headerSection.showConsoleDetails();
                            }
                        }),
                new AnchoredMenu.Item(
                        I18n.t("s_linux_uninstall_keep"), true,
                        new Runnable() {
                            @Override public void run() {
                                confirmUninstall(true);
                            }
                        }),
                new AnchoredMenu.Item(
                        I18n.t("s_linux_uninstall_all"), true,
                        new Runnable() {
                            @Override public void run() {
                                confirmUninstall(false);
                            }
                        }));
    }

    void confirmUninstall(final boolean keepHome) {
        Dialogs.confirm(owner.activity,
                I18n.t(keepHome ? "s_linux_uninstall_keep"
                        : "s_linux_uninstall_all"),
                I18n.t("s_linux_uninstall_confirm"),
                I18n.t("s_linux_uninstall"),
                new Runnable() {
                    @Override public void run() {
                        owner.activity.runAsync(new Runnable() {
                            @Override public void run() {
                                owner.linux().uninstall(keepHome);
                                synchronized (ProjectConsoleTab.BRIDGE_LOCK) {
                                    ProjectConsoleTab.outputBuffer.setLength(0);
                                }
                                ProjectConsoleTab.sessionProjectPath = null;
                                owner.activity.postUi(new Runnable() {
                                    @Override public void run() {
                                        owner.measuredRootfsBytes = -1;
                                        if (owner.linuxTerminal != null) {
                                            owner.linuxTerminal.clearAllTerminal();
                                        }
                                        owner.activity.notice(I18n.t(
                                                "s_linux_uninstalled"));
                                        owner.consoleSignature = "";
                                        owner.refreshConsole();
                                    }
                                });
                            }
                        });
                    }
                });
    }

}
