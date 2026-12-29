package com.opus.ide.screens.project;

import com.opus.engine.BuildEngine;
import com.opus.engine.Models;
import com.opus.ui.core.I18n;
import com.opus.ui.components.Dialogs;
import java.io.File;
import com.opus.ui.core.UiText;

/**
 * Recuperacao de launch: preflight reprovando pacote
 * incompleto dispara rebuild completo uma vez, erro de
 * launch com sessao anterior viva mantem a antiga, e o
 * listener de progresso/log do build do preview.
 * Estado vive no SandboxLauncher.
 */
final class PreviewLaunchRecovery {

    private final SandboxLauncher owner;
    private final ProjectExecutionTab host;

    PreviewLaunchRecovery(SandboxLauncher owner) {
        this.owner = owner;
        this.host = owner.host;
    }

    /**
     * Motivo e reprova do preflight nativo por dex
     * incompleto (fatal do SandboxNativePreflight, lancado
     * pelo SandboxRunner como "Preview nao sobe: carga
     * nativa abortaria: ..."): classe definida que nao
     * linka/carrega porque supertipo ficou fora do conjunto
     * de dex. So esse marcador dispara rebuild; crash do
     * guest, cancelamento e erro de build nao passam por
     * aqui com esse texto.
     */
    static boolean isPreflightDexIncomplete(String reason) {
        if (reason == null || reason.contains("cancelado")) {
            return false;
        }
        boolean dexIncomplete =
                reason.contains("conjunto de dex incompleto")
                        || reason.contains("supertipo ausente")
                        || reason.contains(
                                "nao carrega no classloader"
                                        + " do guest");
        return dexIncomplete
                && (reason.contains("carga nativa abortaria")
                        || reason.contains(
                                "launch parado no preflight"
                                        + " nativo"));
    }

    /**
     * Preflight reprovou pacote incompleto: rebuild
     * completo automatico UMA vez por tentativa do usuario
     * e relanca no mesmo modo. True = rebuild assumiu (sem
     * dialogo de falha). Segunda reprovacao, projeto
     * trocado ou build ja rodando: false, e quem chamou
     * para com o motivo (dialogo/card de sempre), sem loop.
     */
    boolean maybePreflightRebuild(String reason) {
        if (!isPreflightDexIncomplete(reason)) return false;
        if (owner.preflightRebuildUsed) {
            host.execLog("preflight reprovou de novo apos o"
                    + " rebuild completo automatico; parando"
                    + " sem novo rebuild (sem loop): "
                    + reason);
            return false;
        }
        final Models.ProjectInfo target = owner.lastTarget;
        if (target == null || host.project != target
                || host.building) {
            return false;
        }
        // Marca antes de buildar: qualquer reentrada
        // (relancamento reprovando de novo, tentar embutido)
        // enxerga a tentativa ja consumida.
        owner.preflightRebuildUsed = true;
        owner.launching = false;
        owner.isolatedFailure = false;
        owner.isolatedFailureNativeReason = null;
        host.hidePreviewEndCard();
        // Troca com sessao viva (preflight reprovou a
        // preparacao da nova): a antiga segue na tela
        // durante o rebuild completo tambem.
        boolean sessionAlive =
                host.sandboxRunner.hasActiveSession()
                        || owner.isolatedClient.isRunning();
        if (!sessionAlive) {
            host.previewFullscreenSection
                    .closePreviewFullscreen(false);
            host.previewDecor = null;
            host.previewReturnFile = null;
            if (host.previewBox != null) {
                host.previewBox.removeAllViews();
            }
        }
        host.pendingPreviewFullscreen = false;
        if (host.progress != null) host.progress.setPercent(0);
        host.execLog("preflight reprovou pacote incompleto;"
                + " rebuild completo automático (uma vez,"
                + " sem caminho enxuto e sem cache do"
                + " preview): " + reason);
        host.updatePreviewStatus();
        // Sem ler cache pra decidir: chave so calculada pra
        // gravar depois do rebuild (edicao durante o build
        // fica fora dela, como no runInSandbox).
        final String buildKey =
                host.previewKeys.previewBuildKey(target);
        final Boolean isolatedOverride = owner.lastIsolatedOverride;
        host.building = true;
        host.updateMainButton();
        final boolean[] engineLoggedError = {false};
        host.activity.runAsync(new Runnable() {
            @Override public void run() {
                android.os.Process.setThreadPriority(
                        android.os.Process
                                .THREAD_PRIORITY_BACKGROUND);
                try {
                    // Build novo: cancelamento velho nao
                    // barra o relancamento; cancelamento
                    // durante este rebuild barra.
                    BuildEngine.clearCancel();
                    Models.BuildResult result =
                            BuildEngine.buildPreviewFull(
                                    host.activity, target,
                                    previewBuildListener(
                                            engineLoggedError));
                    final File apk = result.apk;
                    host.activity.postUi(new Runnable() {
                        @Override public void run() {
                            host.building = false;
                            host.updateMainButton();
                            boolean stopRequested =
                                    owner.consumeStopDuringBuild();
                            if (!com.opus.engine.sandbox
                                    .PreviewSwap
                                    .shouldLaunchAfterBuild(
                                            stopRequested,
                                            host.project
                                                    == target,
                                            BuildEngine
                                                    .isCancelled())) {
                                host.execLog(stopRequested
                                        ? "Preview parado"
                                                + " durante o"
                                                + " rebuild"
                                                + " completo;"
                                                + " nova versao"
                                                + " nao lancada"
                                        : BuildEngine
                                                        .isCancelled()
                                                ? "rebuild"
                                                        + " completo"
                                                        + " cancelado;"
                                                        + " preview"
                                                        + " nao"
                                                        + " relancado"
                                                : "rebuild"
                                                        + " completo"
                                                        + " pronto,"
                                                        + " mas o"
                                                        + " projeto"
                                                        + " trocou"
                                                        + " durante o"
                                                        + " build; nao"
                                                        + " relanca nem"
                                                        + " grava a"
                                                        + " chave de"
                                                        + " cache");
                                host.updatePreviewStatus();
                                return;
                            }
                            host.lastApk = apk;
                            host.previewKeys
                                    .writePreviewKey(buildKey);
                            host.execLog("rebuild completo"
                                    + " pronto; relançando"
                                    + " preview no mesmo modo");
                            owner.launchInSandbox(target, apk,
                                    isolatedOverride);
                        }
                    });
                } catch (final Exception e) {
                    host.activity.postUi(new Runnable() {
                        @Override public void run() {
                            host.building = false;
                            host.updateMainButton();
                            owner.consumeStopDuringBuild();
                            if (BuildEngine.isCancelled()) {
                                host.execLog("rebuild completo"
                                        + " cancelado; preview"
                                        + " nao relancado");
                                host.updatePreviewStatus();
                                return;
                            }
                            if (engineLoggedError[0]) {
                                host.execLog(I18n.t("s333")
                                        .trim());
                            } else {
                                host.execLog(I18n.t("s333")
                                        + e.getMessage());
                            }
                            if (host.previewRunning()) {
                                host.execLog(I18n.t(
                                        "s_ui_preview_kept"));
                            }
                            host.updatePreviewStatus();
                        }
                    });
                }
            }
        });
        return true;
    }

    /**
     * Falha de launch embutido. keepCurrent = a sessao
     * anterior segue viva (falha antes da troca:
     * manifest/preparacao): nao limpa decor/tela cheia
     * dela, so mostra o erro e que ela continua.
     */
    void handleLaunchError(Throwable e,
                                   boolean keepCurrent) {
        if (e != null && String.valueOf(e.getMessage())
                .contains("cancelado")) {
            host.execLog("Lançamento do preview cancelado.");
            host.updatePreviewStatus();
            return;
        }
        // Embutido: preflight reprova na preparacao e chega
        // aqui como excecao; cadeia inteira classifica.
        StringBuilder chain = new StringBuilder();
        for (Throwable current = e; current != null;
                current = current.getCause()) {
            if (chain.length() > 0) chain.append(" | ");
            chain.append(current);
        }
        if (maybePreflightRebuild(chain.toString())) return;
        if (host.progress != null) host.progress.setPercent(0);
        StringBuilder detail = new StringBuilder();
        Throwable current = e;
        while (current != null) {
            if (detail.length() > 0) detail.append("\n  causado por: ");
            detail.append(current);
            current = current.getCause();
        }
        if (keepCurrent) {
            host.pendingPreviewFullscreen = false;
            host.execLog(I18n.t("s436") + detail);
            host.execLog(I18n.t("s_ui_preview_kept"));
            Dialogs.custom(host.activity, I18n.t("s403"),
                    UiText.muted(host.activity,
                            detail + "\n\n"
                                    + I18n.t(
                                            "s_ui_preview_kept")),
                    I18n.t("s293"), null);
            host.updatePreviewStatus();
            return;
        }
        // Instancia anterior ja foi parada na thread
        // principal: a tela velha nao pode ficar como
        // "rodando", nem presa na tela cheia.
        host.previewFullscreenSection
                .closePreviewFullscreen(false);
        host.previewDecor = null;
        host.pendingPreviewFullscreen = false;
        host.previewReturnFile = null;
        if (host.previewBox != null) {
            host.previewBox.removeAllViews();
        }
        host.updatePreviewStatus();
        host.execLog(I18n.t("s436") + detail);
        Dialogs.custom(host.activity, I18n.t("s403"),
                UiText.muted(host.activity,
                        I18n.t("s437")
                                + e + "\n\n" + I18n.t("s_tx_app_85")
                                + I18n.t("s438")
                                + I18n.t("s439")
                                + I18n.t("s440")
                                + I18n.t("s441")),
                I18n.t("s_tx_app_35"), new Runnable() {
                    @Override public void run() {
                        host.showBlackBoxDialog();
                    }
                });
    }

    /** Progresso/log do build do preview (normal e rebuild
     *  completo) na barra/status/console da aba. */
    BuildEngine.Listener previewBuildListener(
            final boolean[] engineLoggedError) {
        return new BuildEngine.Listener() {
            @Override public void onStep(final String step,
                                         final float f) {
                // Preview tambem mostra o que o build esta
                // fazendo (barra + status), nao so a aba
                // Build.
                host.activity.postUi(new Runnable() {
                    @Override public void run() {
                        if (host.stepView != null) {
                            host.stepView.setText(step);
                        }
                        if (host.progress != null) {
                            host.progress.setPercent(f);
                        }
                        if (host.previewStatus != null
                                && !host.sandboxRunner
                                        .isRunning()
                                && !owner.isolatedClient
                                        .isRunning()) {
                            host.previewStatus.setText(step);
                        }
                    }
                });
            }
            @Override public void onLog(final String line) {
                if (line != null
                        && line.startsWith("ERRO:")) {
                    engineLoggedError[0] = true;
                }
                host.activity.postUi(new Runnable() {
                    @Override public void run() {
                        host.execLog(line);
                    }
                });
            }
        };
    }
}
