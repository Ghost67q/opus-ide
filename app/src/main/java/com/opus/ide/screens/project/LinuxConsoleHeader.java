package com.opus.ide.screens.project;

import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.opus.engine.linux.LinuxConsole;
import com.opus.engine.linux.LinuxDistro;
import com.opus.engine.linux.LinuxInstaller;
import com.opus.engine.linux.LinuxSession;
import com.opus.ui.components.Dialogs;
import com.opus.ui.core.I18n;
import com.opus.ui.core.UiButtons;
import com.opus.ui.core.UiLayout;
import com.opus.ui.core.UiRows;
import com.opus.ui.core.UiText;
import com.opus.ui.theme.Theme;

/**
 * Topo da aba Console (estado + acao do momento + menu),
 * detalhes fora da tela principal e caixa de estado sem
 * ambiente (instalar mora na preparacao da IDE).
 */
final class LinuxConsoleHeader {

    private final ProjectConsoleTab owner;

    LinuxConsoleHeader(ProjectConsoleTab owner) {
        this.owner = owner;
    }

    void measureInstalledSize() {
        owner.measuringSize = true;
        owner.activity.runAsync(new Runnable() {
            @Override public void run() {
                final long bytes = owner.linux().status(true).rootfsBytes;
                owner.activity.postUi(new Runnable() {
                    @Override public void run() {
                        owner.measuringSize = false;
                        owner.measuredRootfsBytes = bytes;
                        owner.consoleSignature = "";
                        if (owner.tab == ProjectConsoleTab.TAB_CONSOLE) owner.refreshConsole();
                    }
                });
            }
        });
    }

    void renderConsoleHeader(
            final LinuxConsole.Status status,
            boolean running, boolean installing) {
        owner.consoleHeader.removeAllViews();
        int dotColor;
        String stateLabel;
        if (installing) {
            dotColor = Theme.WARNING;
            stateLabel = I18n.t("s_linux_installing");
        } else if (ProjectConsoleTab.updatingPackages) {
            dotColor = Theme.WARNING;
            stateLabel = I18n.t(status.dpkgInterrupted
                    ? "s_linux_repairing_packages"
                    : "s_linux_updating_packages");
        } else if (running) {
            dotColor = Theme.SUCCESS;
            stateLabel = I18n.t("s_linux_running");
        } else if (status.installed) {
            dotColor = Theme.MUTED;
            stateLabel = I18n.t("s_linux_stopped");
        } else if (status.state == LinuxInstaller.State.ERROR) {
            dotColor = Theme.DANGER;
            stateLabel = I18n.t("s_linux_install_error");
        } else {
            dotColor = Theme.MUTED;
            stateLabel = I18n.t("s_linux_not_installed");
        }
        // Uma linha so: estado + acao do momento + menu.
        // Detalhe (pasta, tamanho, sessoes) mora no menu.
        LinearLayout row = UiLayout.row(owner.activity);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        row.addView(UiRows.statusRow(owner.activity, dotColor,
                stateLabel), UiLayout.weight(1));
        if (ProjectConsoleTab.updatingPackages) {
            addHeaderButton(row, UiButtons.danger(owner.activity,
                    I18n.t("s_linux_cancel_install"),
                    new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            owner.linux().cancelInstall();
                        }
                    }));
        } else if (installing) {
            addHeaderButton(row, UiButtons.danger(owner.activity,
                    I18n.t("s_linux_cancel_install"),
                    new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            owner.linux().cancelInstall();
                        }
                    }));
        } else if (!status.installed) {
            // Instalar mora na preparacao da IDE: aqui so o
            // caminho pra ela.
            addHeaderButton(row, UiButtons.primary(owner.activity,
                    I18n.t("s_linux_setup_open"),
                    new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            owner.activity.showLinuxSetup();
                        }
                    }));
        } else if (!running) {
            Button start = UiButtons.primary(owner.activity,
                    I18n.t("s_linux_start"),
                    new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            owner.actions.startHumanSession();
                        }
                    });
            start.setEnabled(status.ready);
            addHeaderButton(row, start);
        } else {
            boolean otherProject = ProjectConsoleTab.sessionProjectPath != null
                    && !ProjectConsoleTab.sessionProjectPath.equals(
                            owner.project.dir.getAbsolutePath());
            if (otherProject) {
                addHeaderButton(row, UiButtons.primary(owner.activity,
                        I18n.t("s_linux_restart_here"),
                        new View.OnClickListener() {
                            @Override public void onClick(View v) {
                                owner.actions.restartHumanSessionHere();
                            }
                        }));
            }
            addHeaderButton(row, UiButtons.ghost(owner.activity,
                    I18n.t("s_linux_interrupt"),
                    new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            owner.actions.interruptSession();
                        }
                    }));
            addHeaderButton(row, UiButtons.danger(owner.activity,
                    I18n.t("s_linux_stop"),
                    new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            owner.actions.stopHumanSession();
                        }
                    }));
        }
        // Rodando, os tres pontinhos sao os do proprio
        // componente; parado, o menu fica aqui no topo
        // (detalhes/desinstalar alcancaveis sem terminal).
        if (!installing && !ProjectConsoleTab.updatingPackages && !running
                && (status.installed
                || status.state == LinuxInstaller.State.ERROR
                || status.downloadBytes > 0)) {
            View more = UiButtons.compactIconButton(owner.activity,
                    "ellipsis-vertical",
                    I18n.t("s_linux_more"),
                    new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            owner.actions.showConsoleMenu(v);
                        }
                    });
            LinearLayout.LayoutParams moreParams =
                    UiLayout.lp(Theme.dp(owner.activity, 32),
                            Theme.dp(owner.activity, 32));
            UiLayout.withMargins(owner.activity, moreParams,
                    8, 0, 0, 0);
            row.addView(more, moreParams);
        }
        owner.consoleHeader.addView(row, UiLayout.matchWrap());
        if (status.installed && !status.ready
                && status.missingPiece != null) {
            owner.consoleHeader.addView(UiLayout.spacer(owner.activity, 6));
            owner.consoleHeader.addView(UiText.text(owner.activity,
                    status.missingPiece, 14, Theme.DANGER, false),
                    UiLayout.matchWrap());
        }
    }

    void addHeaderButton(LinearLayout row, Button button) {
        LinearLayout.LayoutParams params = UiLayout.lp(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        UiLayout.withMargins(owner.activity, params, 8, 0, 0, 0);
        row.addView(button, params);
    }

    /** Detalhe fora da tela principal, no menu. */
    void showConsoleDetails() {
        LinuxConsole.Status status = owner.linux().status();
        LinuxSession session = owner.linux().session(ProjectConsoleTab.HUMAN);
        boolean running = session != null && session.isRunning();
        LinearLayout column = UiLayout.column(owner.activity);
        column.addView(UiText.muted(owner.activity,
                status.distroName + " \u00B7 " + status.arch),
                UiLayout.matchWrap());
        String cwd = running && ProjectConsoleTab.sessionProjectPath != null
                ? ProjectConsoleTab.sessionProjectPath
                : owner.project.dir.getAbsolutePath();
        column.addView(UiLayout.spacer(owner.activity, 6));
        TextView cwdView = UiText.muted(owner.activity,
                owner.fmt("s_linux_cwd", cwd));
        cwdView.setTextIsSelectable(true);
        column.addView(cwdView, UiLayout.matchWrap());
        if (status.installed && owner.measuredRootfsBytes >= 0) {
            column.addView(UiLayout.spacer(owner.activity, 6));
            column.addView(UiText.muted(owner.activity,
                    owner.fmt("s_linux_installed_size",
                            owner.humanBytes(owner.measuredRootfsBytes))),
                    UiLayout.matchWrap());
        }
        int agentSessions = status.runningSessions
                - (running ? 1 : 0);
        if (agentSessions > 0) {
            column.addView(UiLayout.spacer(owner.activity, 6));
            column.addView(UiText.muted(owner.activity,
                    owner.fmt("s_linux_agent_running", agentSessions)),
                    UiLayout.matchWrap());
        }
        column.addView(UiLayout.spacer(owner.activity, 6));
        column.addView(UiText.muted(owner.activity,
                I18n.t(!status.packageListsReady
                        ? "s_linux_packages_missing"
                        : status.packageListsStale
                                ? "s_linux_packages_stale"
                                : "s_linux_packages_ready")),
                UiLayout.matchWrap());
        if (status.dpkgInterrupted) {
            column.addView(UiLayout.spacer(owner.activity, 6));
            column.addView(UiText.muted(owner.activity,
                    I18n.t("s_linux_dpkg_interrupted")),
                    UiLayout.matchWrap());
        }
        column.addView(UiLayout.spacer(owner.activity, 6));
        column.addView(UiText.muted(owner.activity,
                LinuxConsole.ptyLimitText()),
                UiLayout.matchWrap());
        column.addView(UiLayout.spacer(owner.activity, 6));
        column.addView(UiText.muted(owner.activity,
                I18n.t("s_linux_history_hint")),
                UiLayout.matchWrap());
        Dialogs.info(owner.activity, I18n.t("s_linux_title"),
                column, null);
    }

    /**
     * Sem ambiente: estado curto + caminho pra preparacao.
     * Download/progresso/erro de instalacao moram la; aqui
     * so o tamanho e, se houver, o erro da ultima tentativa.
     */
    void renderSetupBox(LinuxConsole.Status status) {
        owner.consoleSetupBox.removeAllViews();
        LinearLayout card = UiRows.card(owner.activity);
        card.addView(UiText.heading(owner.activity,
                status.distroName + " \u00B7 " + status.arch));
        card.addView(UiLayout.spacer(owner.activity, 8));
        card.addView(UiText.muted(owner.activity,
                I18n.t("s_linux_setup_needed")));
        card.addView(UiLayout.spacer(owner.activity, 4));
        card.addView(UiText.muted(owner.activity,
                owner.fmt("s_linux_download_size",
                        owner.humanBytes(LinuxDistro.ROOTFS_SIZE))));
        if (!status.prootPresent || !status.loaderPresent) {
            card.addView(UiLayout.spacer(owner.activity, 8));
            card.addView(UiText.text(owner.activity,
                    I18n.t("s_linux_proot_missing"), 14,
                    Theme.DANGER, false));
        }
        if (status.lastError != null
                && !status.lastError.isEmpty()
                && status.state
                        == LinuxInstaller.State.ERROR) {
            card.addView(UiLayout.spacer(owner.activity, 10));
            card.addView(UiText.text(owner.activity,
                    I18n.t("s_linux_install_error"), 15,
                    Theme.DANGER, true));
            card.addView(UiLayout.spacer(owner.activity, 4));
            TextView detail = UiText.muted(owner.activity,
                    status.lastError);
            detail.setTextIsSelectable(true);
            card.addView(detail, UiLayout.matchWrap());
        }
        owner.consoleSetupBox.addView(card, UiLayout.matchWrap());
    }


}
