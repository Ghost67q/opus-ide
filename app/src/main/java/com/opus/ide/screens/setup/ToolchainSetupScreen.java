package com.opus.ide.screens.setup;

import com.opus.ui.core.I18n;

import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.opus.engine.Toolchain;
import com.opus.engine.linux.LinuxConsole;
import com.opus.engine.linux.LinuxDistro;
import com.opus.engine.linux.LinuxInstaller;
import com.opus.ide.core.MainActivity;
import com.opus.ui.components.DownloadPieceRow;
import com.opus.ui.components.OpusErrorCard;
import com.opus.ui.components.OpusProgress;
import com.opus.ui.core.UiButtons;
import com.opus.ui.core.UiLayout;
import com.opus.ui.core.UiText;
import com.opus.ui.theme.Theme;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Preparação da IDE: baixa a toolchain oficial pra filesDir
 * e oferece o ambiente Linux do Console (peça opcional, com
 * toque explícito — quem não quer console não baixa o
 * Debian). A instalação do Linux mora aqui, nunca na aba
 * Console: sem ambiente, a aba só aponta pra esta tela
 * (MainActivity.showLinuxSetup reabre a preparação).
 *
 * Quem já tem o Linux instalado não reinstala nem perde
 * nada: a peça nasce pronta e a preparação segue direto.
 * Falha/cancelamento do Linux não trava a IDE: dá pra
 * tentar de novo aqui ou seguir sem ele ("Agora não") e
 * instalar depois pela aba Console.
 */
public final class ToolchainSetupScreen {

    public interface Listener {
        void onReady();
    }

    private static final class Piece {
        final String key;
        final String missingPrefix;
        final DownloadPieceRow row;
        Piece(String key, String missingPrefix, DownloadPieceRow row) {
            this.key = key;
            this.missingPrefix = missingPrefix;
            this.row = row;
        }
    }

    private final MainActivity activity;
    private final Listener listener;
    private final ScrollView root;
    private final Map<String, Piece> pieces =
            new LinkedHashMap<String, Piece>();
    private final OpusProgress overall;
    private final TextView overallLabel;
    private final TextView status;
    private final OpusErrorCard errorCard;
    private final DownloadPieceRow linuxRow;
    private final TextView linuxDetail;
    private final Button linuxInstallButton;
    private final Button linuxCancelButton;
    private final Button skipButton;
    private boolean running;
    private boolean linuxRunning;
    private boolean onDemand;
    private boolean awaitingChoice;
    private boolean left;
    private boolean finished;
    private String activeKey;
    private String linuxError;
    private float linuxFraction = -1f;
    private int pollGeneration;

    public ToolchainSetupScreen(MainActivity activity, Listener listener) {
        this.activity = activity;
        this.listener = listener;
        LinearLayout content = UiLayout.column(activity);
        UiLayout.padding(activity, content, 24, 48, 24, 24);
        content.addView(UiText.title(activity, I18n.t("s_ui_preparing_the_ide")));
        content.addView(UiLayout.spacer(activity, 6));
        content.addView(UiText.muted(activity,
                I18n.t("s_ui_downloading_the_official_tools_just_once")));
        content.addView(UiLayout.spacer(activity, 20));

        // Hierarquia estável: "Progresso" + % na linha de cima,
        // item instalando embaixo (1 linha, truncado), barra depois.
        // Status longo nunca disputa largura com o rótulo.
        LinearLayout overallRow = UiLayout.row(activity);
        overallRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView progressTitle = UiText.text(activity, I18n.t("s_ui_progress"), 13,
                Theme.MUTED, true);
        progressTitle.setSingleLine(true);
        overallRow.addView(progressTitle, UiLayout.weight(1));
        overallLabel = UiText.text(activity, "0%", 13,
                Theme.MUTED, true);
        overallLabel.setSingleLine(true);
        overallRow.addView(overallLabel);
        content.addView(overallRow);
        content.addView(UiLayout.spacer(activity, 2));
        status = UiText.caption(activity, "");
        status.setSingleLine(true);
        status.setEllipsize(TextUtils.TruncateAt.END);
        status.setMinLines(1);
        content.addView(status, UiLayout.matchWrap());
        content.addView(UiLayout.spacer(activity, 8));
        overall = new OpusProgress(activity);
        overall.setPercent(0f);
        content.addView(overall, UiLayout.matchWrap());
        content.addView(UiLayout.spacer(activity, 20));

        content.addView(UiText.sectionLabel(activity, I18n.t("s_ui_official_download")));
        content.addView(UiLayout.spacer(activity, 10));
        addPiece(content, "clang", "clang/lld/aapt2",
                "clang / lld / aapt2", "packages.termux.dev");
        addPiece(content, "android", "android.jar",
                "android.jar", "dl.google.com · 27 MB");
        addPiece(content, "stdlib", "kotlin-stdlib",
                "kotlin-stdlib", "Maven Central · 1,7 MB");
        addPiece(content, "ecj", "ECJ", "ECJ",
                "Maven Central · 3,3 MB");
        addPiece(content, "apksig", "apksig", "apksig",
                "Google Maven · 0,5 MB");
        content.addView(UiLayout.spacer(activity, 16));
        content.addView(UiText.sectionLabel(activity, I18n.t("s_ui_already_in_the_app")));
        content.addView(UiLayout.spacer(activity, 10));
        addPiece(content, "local", "native.zip",
                I18n.t("s_ui_templates_debug_and_sysroot"), I18n.t("s_ui_extracting_from_the_apk"));

        // Console Linux: peça opcional da preparação, com
        // tamanho real (download + instalado estimado).
        content.addView(UiLayout.spacer(activity, 16));
        content.addView(UiText.sectionLabel(activity,
                I18n.t("s_linux_setup_optional")));
        content.addView(UiLayout.spacer(activity, 6));
        content.addView(UiText.muted(activity,
                I18n.t("s_linux_setup_hint")));
        content.addView(UiLayout.spacer(activity, 10));
        linuxRow = new DownloadPieceRow(activity,
                LinuxDistro.NAME + " · " + LinuxDistro.ARCH,
                fmt("s_linux_setup_detail",
                        humanBytes(LinuxDistro.ROOTFS_SIZE),
                        humanBytes(
                                LinuxDistro.ESTIMATED_INSTALLED_BYTES)));
        content.addView(linuxRow, UiLayout.matchWrap());
        content.addView(UiLayout.spacer(activity, 8));
        linuxDetail = UiText.muted(activity, "");
        linuxDetail.setTextIsSelectable(true);
        linuxDetail.setVisibility(View.GONE);
        content.addView(linuxDetail, UiLayout.matchWrap());
        content.addView(UiLayout.spacer(activity, 8));
        LinearLayout linuxButtons = UiLayout.row(activity);
        linuxButtons.setGravity(Gravity.CENTER_VERTICAL);
        linuxInstallButton = UiButtons.primary(activity,
                I18n.t("s_linux_install"),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        startLinuxInstall();
                    }
                });
        linuxButtons.addView(linuxInstallButton,
                UiLayout.weight(1));
        linuxCancelButton = UiButtons.danger(activity,
                I18n.t("s_linux_cancel_install"),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        linux().cancelInstall();
                    }
                });
        linuxButtons.addView(linuxCancelButton,
                UiLayout.weight(1));
        skipButton = UiButtons.ghost(activity,
                I18n.t("s_linux_not_now"),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        leave();
                    }
                });
        LinearLayout.LayoutParams skipParams =
                UiLayout.lp(LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
        UiLayout.withMargins(activity, skipParams, 8, 0, 0, 0);
        linuxButtons.addView(skipButton, skipParams);
        content.addView(linuxButtons, UiLayout.matchWrap());

        content.addView(UiLayout.spacer(activity, 20));
        errorCard = new OpusErrorCard(activity,
                I18n.t("s_ui_couldn_t_download"), I18n.t("s_clone_retry"),
                new View.OnClickListener() {
                    @Override public void onClick(View v) { start(); }
                });
        content.addView(errorCard);

        root = UiLayout.scroll(activity, content);
        refreshPieces(null, -1f);
        refreshLinux();
    }

    private LinuxConsole linux() {
        return LinuxConsole.get(activity);
    }

    private static String fmt(String key, Object... args) {
        String text = I18n.t(key);
        for (int i = 0; i < args.length; i++) {
            text = text.replace("{" + i + "}",
                    String.valueOf(args[i]));
        }
        return text;
    }

    private static String humanBytes(long bytes) {
        if (bytes < 0) return "?";
        if (bytes < 1024) return bytes + " B";
        double value = bytes;
        String[] units = {"KB", "MB", "GB", "TB"};
        int unit = -1;
        while (value >= 1024 && unit < units.length - 1) {
            value /= 1024;
            unit++;
        }
        return String.format(Locale.US, "%.1f %s",
                value, units[unit]);
    }

    private void addPiece(LinearLayout parent, String key,
                          String missingPrefix, String name,
                          String detail) {
        DownloadPieceRow row = new DownloadPieceRow(activity, name, detail);
        parent.addView(row, UiLayout.matchWrap());
        parent.addView(UiLayout.spacer(activity, 8));
        pieces.put(key, new Piece(key, missingPrefix, row));
    }

    public View root() { return root; }

    private boolean isMissing(List<String> missing, Piece piece) {
        if ("local".equals(piece.key)) {
            for (String m : missing) {
                if (m.startsWith("native.zip")
                        || m.startsWith("kotlin-compiler")
                        || m.startsWith("debug.keystore")) return true;
            }
            return false;
        }
        for (String m : missing) {
            if (m.startsWith(piece.missingPrefix)) return true;
        }
        return false;
    }

    private void refreshPieces(String message, float fraction) {
        List<String> missing = Toolchain.missingPieces(activity);
        String active = activeKeyFor(message);
        if (active != null) activeKey = active;
        int done = 0;
        for (Piece piece : pieces.values()) {
            if (!isMissing(missing, piece)) {
                piece.row.setState(DownloadPieceRow.DONE, 1f);
                done++;
            } else if (running && piece.key.equals(activeKey)) {
                piece.row.setState(DownloadPieceRow.DOWNLOADING,
                        percentOf(message));
            } else if (piece.row.state() != DownloadPieceRow.ERROR) {
                piece.row.setState(DownloadPieceRow.PENDING, 0f);
            }
        }
        if (fraction >= 0f) {
            overall.setPercent(fraction);
            overallLabel.setText(Math.round(fraction * 100f) + "%");
        } else if (!pieces.isEmpty()) {
            float f = (float) done / pieces.size();
            overall.setPercent(f);
            overallLabel.setText(Math.round(f * 100f) + "%");
        }
        if (message != null) status.setText(shortStatus(message));
    }

    private String activeKeyFor(String message) {
        if (message == null) return null;
        String m = message.toLowerCase();
        if (m.contains("android.jar")) return "android";
        if (m.contains("kotlin-stdlib")) return "stdlib";
        if (m.contains("ecj")) return "ecj";
        if (m.contains("apksig")) return "apksig";
        if (m.contains("clang") || m.contains("lld")
                || m.contains("aapt2") || m.contains("termux")
                || m.contains(".deb")) return "clang";
        if (m.contains("extraindo") || m.contains("native.zip")
                || m.contains("kotlin-compiler")
                || m.contains("debug.keystore")) return "local";
        return null;
    }

    private float percentOf(String message) {
        if (message == null) return -1f;
        int pct = message.lastIndexOf('%');
        if (pct <= 0) return -1f;
        int start = pct - 1;
        while (start >= 0 && Character.isDigit(message.charAt(start))) {
            start--;
        }
        try {
            return Integer.parseInt(
                    message.substring(start + 1, pct)) / 100f;
        } catch (NumberFormatException e) {
            return -1f;
        }
    }

    private String shortStatus(String message) {
        String m = message.trim();
        return m.length() > 64 ? m.substring(0, 64) + "…" : m;
    }

    /** Preparação da 1ª abertura (toolchain + escolha do Linux). */
    public void start() {
        startInternal();
    }

    /**
     * Preparação reaberta depois (aba Console sem Linux):
     * mesma tela/fluxo, voltar/“Agora não” retorna pra onde
     * estava em vez de entrar na IDE.
     */
    public void startOnDemand() {
        onDemand = true;
        startInternal();
    }

    private void startInternal() {
        if (running || linuxRunning) {
            // Já trabalhando (reabriu no meio): só repinta.
            left = false;
            finished = false;
            refreshLinux();
            if (!linuxRunning
                    && linux().status().state
                            == LinuxInstaller.State.INSTALLING) {
                pollLinux();
            }
            return;
        }
        left = false;
        finished = false;
        awaitingChoice = false;
        linuxError = null;
        linuxFraction = -1f;
        pollGeneration++;
        running = true;
        activeKey = null;
        errorCard.hide();
        status.setText(I18n.t("s_ui_preparing"));
        refreshPieces(null, -1f);
        refreshLinux();
        activity.runAsync(new Runnable() {
            @Override public void run() {
                try {
                    Toolchain.ensureExtracted(activity,
                            new Toolchain.Progress() {
                                @Override
                                public void onProgress(final String message,
                                        final float fraction) {
                                    activity.postUi(new Runnable() {
                                        @Override public void run() {
                                            refreshPieces(message, fraction);
                                        }
                                    });
                                }
                            });
                    activity.postUi(new Runnable() {
                        @Override public void run() {
                            running = false;
                            activeKey = null;
                            refreshPieces(I18n.t("s239"), 1f);
                            decideLinuxStep();
                        }
                    });
                } catch (final Throwable t) {
                    activity.postUi(new Runnable() {
                        @Override public void run() {
                            running = false;
                            Piece active = pieces.get(activeKey);
                            if (active != null) {
                                active.row.setState(
                                        DownloadPieceRow.ERROR, 0f);
                            }
                            status.setText("");
                            errorCard.show(MainActivity.messageOf(t)
                                    + I18n.t("s_ui_check_your_internet_and_try_again")
                                    + I18n.t("s_ui_what_already_downloaded_is_reused"));
                            refreshPieces(null, -1f);
                            if (active != null) {
                                active.row.setState(
                                        DownloadPieceRow.ERROR, 0f);
                            }
                            refreshLinux();
                        }
                    });
                }
            }
        });
    }

    /**
     * Toolchain pronta: Linux já instalado segue direto
     * (sem reinstalar); faltando, espera a escolha explícita
     * (instalar aqui ou “Agora não”).
     */
    private void decideLinuxStep() {
        if (left || finished) return;
        LinuxConsole.Status linuxStatus = linux().status();
        if (linuxStatus.installed) {
            refreshLinux();
            finish();
            return;
        }
        awaitingChoice = true;
        refreshLinux();
        if (linuxStatus.state
                == LinuxInstaller.State.INSTALLING) {
            pollLinux();
        }
    }

    private void finish() {
        if (finished || left) return;
        finished = true;
        pollGeneration++;
        listener.onReady();
    }

    /** “Agora não”/voltar: sai sem instalar (pode voltar depois). */
    private void leave() {
        if (finished) return;
        left = true;
        finished = true;
        pollGeneration++;
        listener.onReady();
    }

    /**
     * Voltar físico: na 1ª abertura a preparação é o caminho
     * (toolchain obrigatória; o Linux tem “Agora não”);
     * reaberta depois, voltar retorna sem instalar — uma
     * instalação em andamento continua em segundo plano e a
     * aba Console mostra o estado/cancelar.
     */
    public boolean handleBack() {
        if (!onDemand) return true;
        leave();
        return true;
    }

    private void startLinuxInstall() {
        if (running || linuxRunning) return;
        LinuxConsole.Status linuxStatus = linux().status();
        if (linuxStatus.installed) {
            refreshLinux();
            finish();
            return;
        }
        if (linuxStatus.state
                == LinuxInstaller.State.INSTALLING) {
            // Instalação de fora (MCP): acompanha, não duplica.
            refreshLinux();
            pollLinux();
            return;
        }
        linuxRunning = true;
        linuxError = null;
        linuxFraction = -1f;
        status.setText(I18n.t("s_linux_installing"));
        refreshLinux();
        activity.runAsync(new Runnable() {
            @Override public void run() {
                try {
                    // Instalador existente, o mesmo do MCP:
                    // download com retomada, sha256, extração,
                    // configuração e pacotes.
                    linux().installSync(
                            new LinuxInstaller.Listener() {
                                @Override
                                public void onProgress(
                                        final String phase,
                                        final String message,
                                        final long done,
                                        final long total) {
                                    activity.postUi(new Runnable() {
                                        @Override public void run() {
                                            updateLinuxProgress(
                                                    phase, message,
                                                    done, total);
                                        }
                                    });
                                }
                            });
                    activity.postUi(new Runnable() {
                        @Override public void run() {
                            linuxRunning = false;
                            linuxFraction = 1f;
                            overall.setPercent(1f);
                            overallLabel.setText("100%");
                            status.setText(
                                    I18n.t("s_linux_installed"));
                            refreshLinux();
                            finish();
                        }
                    });
                } catch (final Throwable t) {
                    activity.postUi(new Runnable() {
                        @Override public void run() {
                            linuxRunning = false;
                            linuxError = MainActivity.messageOf(t);
                            awaitingChoice = true;
                            status.setText(
                                    I18n.t("s_linux_install_error"));
                            refreshLinux();
                        }
                    });
                }
            }
        });
    }

    private void updateLinuxProgress(String phase, String message,
                                     long done, long total) {
        linuxFraction = total > 0
                ? Math.min(1f, (float) done / (float) total)
                : -1f;
        linuxRow.setState(DownloadPieceRow.DOWNLOADING,
                linuxFraction);
        overall.setPercent(linuxFraction);
        overallLabel.setText(linuxFraction >= 0f
                ? Math.round(linuxFraction * 100f) + "%"
                : "…");
        String label = phaseLabel(phase);
        if (LinuxInstaller.PHASE_DOWNLOAD.equals(phase)
                && total > 0) {
            label = label + " · " + humanBytes(done)
                    + " / " + humanBytes(total);
        } else if (message != null && !message.isEmpty()) {
            label = message;
        }
        status.setText(shortStatus(label));
    }

    private String phaseLabel(String phase) {
        if (LinuxInstaller.PHASE_DOWNLOAD.equals(phase)) {
            return I18n.t("s_linux_phase_download");
        }
        if (LinuxInstaller.PHASE_VERIFY.equals(phase)) {
            return I18n.t("s_linux_phase_verify");
        }
        if (LinuxInstaller.PHASE_EXTRACT.equals(phase)) {
            return I18n.t("s_linux_phase_extract");
        }
        if (LinuxInstaller.PHASE_CONFIGURE.equals(phase)) {
            return I18n.t("s_linux_phase_configure");
        }
        if (LinuxInstaller.PHASE_PACKAGES.equals(phase)) {
            return I18n.t("s_linux_phase_packages");
        }
        if (LinuxInstaller.PHASE_DONE.equals(phase)) {
            return I18n.t("s_linux_phase_done");
        }
        return I18n.t("s_linux_installing");
    }

    /** Acompanha instalação iniciada fora desta tela (MCP). */
    private void pollLinux() {
        final int generation = ++pollGeneration;
        activity.handler.postDelayed(new Runnable() {
            @Override public void run() {
                if (generation != pollGeneration
                        || left || finished) {
                    return;
                }
                LinuxConsole.Status linuxStatus =
                        linux().status();
                refreshLinux();
                if (linuxStatus.state
                        == LinuxInstaller.State.INSTALLING) {
                    activity.handler.postDelayed(this, 1500);
                } else if (linuxStatus.installed
                        && awaitingChoice) {
                    finish();
                } else {
                    awaitingChoice = true;
                    refreshLinux();
                }
            }
        }, 1500);
    }

    private void refreshLinux() {
        LinuxConsole.Status linuxStatus = linux().status();
        boolean installing = linuxRunning
                || linuxStatus.state
                        == LinuxInstaller.State.INSTALLING;
        if (linuxStatus.installed) {
            linuxRow.setState(DownloadPieceRow.DONE, 1f);
            linuxDetail.setVisibility(View.GONE);
            linuxInstallButton.setVisibility(View.GONE);
            linuxCancelButton.setVisibility(View.GONE);
            skipButton.setText(I18n.t("s_ui_continue"));
            skipButton.setVisibility(awaitingChoice
                    ? View.VISIBLE : View.GONE);
            return;
        }
        if (installing) {
            linuxRow.setState(DownloadPieceRow.DOWNLOADING,
                    linuxFraction);
            linuxDetail.setVisibility(View.GONE);
            linuxInstallButton.setVisibility(View.GONE);
            linuxCancelButton.setVisibility(View.VISIBLE);
            skipButton.setVisibility(View.GONE);
            if (!linuxRunning) {
                overall.setPercent(-1f);
                overallLabel.setText("…");
                status.setText(I18n.t("s_linux_installing"));
            }
            return;
        }
        boolean error = linuxError != null
                || linuxStatus.state
                        == LinuxInstaller.State.ERROR;
        linuxRow.setState(error
                ? DownloadPieceRow.ERROR
                : DownloadPieceRow.PENDING, 0f);
        linuxInstallButton.setText(I18n.t(error
                ? "s_linux_retry" : "s_linux_install"));
        linuxInstallButton.setEnabled(linuxStatus.prootPresent
                && linuxStatus.loaderPresent);
        linuxInstallButton.setVisibility(awaitingChoice
                ? View.VISIBLE : View.GONE);
        linuxCancelButton.setVisibility(View.GONE);
        skipButton.setText(I18n.t("s_linux_not_now"));
        skipButton.setVisibility(awaitingChoice
                ? View.VISIBLE : View.GONE);
        String detail = null;
        if (linuxError != null && !linuxError.isEmpty()) {
            detail = linuxError;
        } else if (error && linuxStatus.lastError != null
                && !linuxStatus.lastError.isEmpty()) {
            detail = linuxStatus.lastError;
        } else if (!linuxStatus.prootPresent
                || !linuxStatus.loaderPresent) {
            detail = I18n.t("s_linux_proot_missing");
        } else if (linuxStatus.downloadBytes > 0
                && linuxStatus.downloadBytes
                        < LinuxDistro.ROOTFS_SIZE) {
            detail = fmt("s_linux_resume_hint",
                    humanBytes(linuxStatus.downloadBytes));
        }
        if (detail == null) {
            linuxDetail.setVisibility(View.GONE);
        } else {
            linuxDetail.setText(detail);
            linuxDetail.setVisibility(View.VISIBLE);
        }
        if (awaitingChoice) {
            overall.setPercent(1f);
            overallLabel.setText("100%");
        }
    }
}
