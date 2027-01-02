package com.opus.ide.screens.project;

import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import com.opus.engine.Models;
import com.opus.engine.Prefs;
import com.opus.ui.core.I18n;
import com.opus.ui.components.Dialogs;
import java.io.File;
import com.opus.ui.core.UiLayout;
import com.opus.ui.core.UiText;
import com.opus.ui.core.UiButtons;

/**
 * Launch do preview isolado (:preview): snapshot de
 * permissoes/toggles por IPC, eventos do processo, falha/
 * morte com dialogo e classificacao de crash nativo.
 * Estado vive no SandboxLauncher (fachada); aqui so o
 * caminho isolado, corpo movido sem mudar comportamento.
 */
final class PreviewIsolatedLaunch {

    private final SandboxLauncher owner;
    private final ProjectExecutionTab host;

    PreviewIsolatedLaunch(SandboxLauncher owner) {
        this.owner = owner;
        this.host = owner.host;
    }

    /**
     * Launch isolado: snapshot de permissoes+rede e config
     * completa vao por IPC; prepare roda no :preview com
     * progresso/log de volta. Sessao embutida anterior para
     * aqui; sessao isolada anterior e substituida la.
     */
    void launchIsolated(
            final Models.ProjectInfo target, final File apk) {
        try {
            com.opus.engine.sandbox.SandboxManifest.read(
                    new File(target.srcMain(),
                            "AndroidManifest.xml"),
                    target.config.packageName);
        } catch (Throwable e) {
            // Manifest nem leu: nada foi parado ainda.
            owner.handleLaunchError(e,
                    host.sandboxRunner.hasActiveSession());
            return;
        }
        owner.launching = true;
        owner.isolatedFailure = false;
        owner.isolatedFailureNativeReason = null;
        host.sandboxRunner.stop();
        if (host.previewDecor != null
                && host.previewDecor.getParent()
                        instanceof android.view.ViewGroup) {
            ((android.view.ViewGroup)
                    host.previewDecor.getParent())
                    .removeView(host.previewDecor);
        }
        host.previewDecor = null;
        host.blackBoxKey();
        com.opus.engine.sandbox.SandboxPermissions perms =
                new com.opus.engine.sandbox
                        .SandboxPermissions(host.activity,
                                host.previewKeys.sandboxKey());
        String token = com.opus.engine.sandbox
                .PreviewProtocol.newToken();
        android.os.Bundle config = com.opus.engine.sandbox
                .PreviewProtocol.launchBundle(token,
                        apk.getAbsolutePath(),
                        target.dir.getAbsolutePath(),
                        host.previewKeys.sandboxKey(),
                        new File(target.srcMain(),
                                "AndroidManifest.xml")
                                .getAbsolutePath(),
                        target.config.packageName,
                        target.config.name,
                        perms.grantedSnapshot(),
                        perms.networkAllowed(),
                        Prefs.themeMode(host.activity),
                        Prefs.accent(host.activity),
                        Prefs.language(host.activity),
                        Prefs.uiScalePercent(host.activity),
                        Prefs.accentTonePrimary(host.activity),
                        Prefs.accentToneSecondary(host.activity),
                        perms.cacheLimitMb(),
                        perms.ramLimitMb());
        // Toggles do Ambiente virtual (recebe/emite):
        // snapshot no Bundle, como permissoes/rede.
        PreviewEnvironmentPrefs.putIntoBundle(config,
                host.activity,
                host.previewKeys.sandboxKey());
        // Estado de recursos (enabled/simulated/granted)
        // vai junto: snapshot no :preview, consentimento
        // volta por MSG_RESOURCE_GRANTED.
        config.putString(
                com.opus.engine.sandbox.PreviewProtocol
                        .KEY_RESOURCES,
                perms.resourceStateSnapshot());
        // Etapa vai na barra/status; console fica com a
        // linha de rodando. Snapshot de permissoes/rede e
        // detalhe da caixa-preta (logHonesty do runner).
        owner.showLaunchStep(I18n.t("s_tx_app_69"), 0.05f);
        owner.isolatedClient.launch(config);
        host.updatePreviewStatus();
    }

    /** Fim confirmado do isolado: apagar pendente e
     *  embutido aguardando saem daqui. True se um
     *  embutido pendente assumiu (sem dialogo de falha). */
    boolean afterIsolatedEnd() {
        host.afterIsolatedEnd();
        if (owner.pendingEmbeddedTarget == null) return false;
        Models.ProjectInfo target = owner.pendingEmbeddedTarget;
        File apk = owner.pendingEmbeddedApk;
        owner.pendingEmbeddedTarget = null;
        owner.pendingEmbeddedApk = null;
        owner.isolatedFailure = false;
        owner.isolatedFailureNativeReason = null;
        // Embutido pendente e escolha explicita: rebuild
        // pos-preflight relanca embutido, nao volta pro
        // isolado pelo toggle.
        owner.lastForceEmbedded = true;
        owner.lastIsolatedOverride = Boolean.FALSE;
        owner.launchEmbedded(target, apk);
        return true;
    }

    /** Eventos do :preview reusando console/progresso/
     *  dialogo/card atuais da aba. */
    IsolatedPreviewClient.Listener isolatedListener() {
        return new IsolatedPreviewClient.Listener() {
            @Override public void onLog(String line) {
                host.execLog(line);
            }

            @Override public void onProgress(String step,
                                             float fraction) {
                owner.showLaunchStep(step, fraction);
            }

            @Override public void onStarted() {
                owner.launching = false;
                host.updateMainButton();
                if (host.progress != null) {
                    host.progress.setPercent(1f);
                }
                if (host.stepView != null) {
                    host.stepView.setText(I18n.t("s435"));
                }
                host.execLog(I18n.t("s435")
                        + " · processo isolado (:preview)"
                        + " · detalhe na caixa-preta");
                host.updatePreviewStatus();
                if (host.pendingPreviewFullscreen) {
                    host.pendingPreviewFullscreen = false;
                    owner.isolatedClient.bringToFront();
                }
            }

            @Override public void onStackChanged() {
                host.updatePreviewStatus();
            }

            @Override public void onLaunchFailedKept(
                    String reason, String detail) {
                // Nova versao falhou na preparacao e a
                // anterior segue rodando no :preview:
                // sem card de fim, sem tentar embutido
                // por cima dela. Preflight reprovado ainda
                // ganha o rebuild completo automatico,
                // com a antiga viva durante ele tambem.
                owner.launching = false;
                host.pendingPreviewFullscreen = false;
                host.updateMainButton();
                if (owner.maybePreflightRebuild(reason)) {
                    host.updatePreviewStatus();
                    return;
                }
                if (host.progress != null) {
                    host.progress.setPercent(0);
                }
                host.execLog(I18n.t("s436") + detail);
                host.execLog(I18n.t("s_ui_preview_kept"));
                Dialogs.custom(host.activity,
                        I18n.t("s_tx_app_70"),
                        UiText.muted(host.activity,
                                detail + "\n\n"
                                        + I18n.t(
                                                "s_ui_preview_kept")),
                        I18n.t("s293"), null);
                host.updatePreviewStatus();
                if (host.execBuilt) host.renderExecution();
            }

            @Override public void onFinished(String reason,
                                             boolean failed) {
                owner.launching = false;
                host.updateMainButton();
                host.pendingPreviewFullscreen = false;
                com.opus.engine.sandbox.SandboxBlackBox
                        .refreshLastEnd(host.activity,
                                host.blackBoxKey());
                host.updatePreviewStatus();
                if (afterIsolatedEnd()) return;
                if (failed && owner.maybePreflightRebuild(reason)) {
                    if (host.execBuilt) host.renderExecution();
                    return;
                }
                if (failed) {
                    // Erro do preview: console expandido com
                    // o motivo. Fim normal/parada pedida nao
                    // expande nada (so a linha curta ja
                    // logada e o botao Caixa-preta).
                    owner.showSessionEndInConsole();
                    owner.isolatedFailure = true;
                    owner.isolatedFailureNativeReason = null;
                    host.execLog("Preview isolado falhou: "
                            + reason);
                    showIsolatedFailureDialog(
                            I18n.t("s_tx_app_70"), reason);
                }
                if (host.execBuilt) host.renderExecution();
            }

            @Override public void onCrash(String detail) {
                owner.launching = false;
                host.pendingPreviewFullscreen = false;
                com.opus.engine.sandbox.SandboxBlackBox
                        .refreshLastEnd(host.activity,
                                host.blackBoxKey());
                host.updatePreviewStatus();
                if (afterIsolatedEnd()) return;
                owner.showSessionEndInConsole();
                Dialogs.custom(host.activity,
                        I18n.t("s_tx_app_71"),
                        UiText.muted(host.activity,
                                detail
                                        + I18n.t("s_tx_app_72")),
                        I18n.t("s_tx_app_35"), new Runnable() {
                            @Override public void run() {
                                host.showBlackBoxDialog();
                            }
                        });
                if (host.execBuilt) host.renderExecution();
            }

            @Override public void onProcessDied(
                    boolean wasForeground) {
                // Fechamento intencional marcado na
                // caixa-preta antes do destroy (back na
                // raiz, finish, troca) e processo morto
                // durante o teardown: fim manual, sem
                // dialogo/card de crash. So com sinal da
                // sessao atual: marcador de sessao
                // anterior nao esconde morte no launch.
                String manualReason = owner.isolatedClient
                        .signalReceived
                        ? com.opus.engine.sandbox
                                .SandboxBlackBox
                                .manualEndReason(
                                        host.activity,
                                        host.blackBoxKey())
                        : null;
                if (manualReason != null) {
                    owner.launching = false;
                    owner.isolatedFailure = false;
                    owner.isolatedFailureNativeReason = null;
                    host.pendingPreviewFullscreen = false;
                    host.execLog("Preview encerrado: "
                            + manualReason);
                    com.opus.engine.sandbox
                            .SandboxBlackBox
                            .refreshLastEnd(host.activity,
                                    host.blackBoxKey());
                    if (wasForeground) {
                        owner.isolatedClient
                                .bringIdeToFront();
                    }
                    host.updatePreviewStatus();
                    if (afterIsolatedEnd()) return;
                    if (host.execBuilt) {
                        host.renderExecution();
                    }
                    return;
                }
                owner.launching = false;
                owner.isolatedFailure = true;
                host.pendingPreviewFullscreen = false;
                host.execLog("Preview encerrado: processo"
                        + " :preview caiu sem encerrar"
                        + " (crash nativo/System.exit/OOM);"
                        + " a IDE continua aberta");
                // Motivo derivado da caixa-preta (sem FIM)
                // + razao historica do sistema; rotaciona e
                // deixa o card "processo caiu".
                com.opus.engine.sandbox.SandboxBlackBox
                        .checkPreviousDeath(host.activity,
                                host.blackBoxKey(),
                                new com.opus.engine.sandbox
                                        .SandboxRunner.Log() {
                                    @Override public void
                                            onLog(String line) {
                                        host.execLog(line);
                                    }
                                });
                // Classifica ANTES do refresh (que reconstroi
                // o reason sem a razao do sistema) e de novo
                // depois (linhas mantem a linha do sistema):
                // CRASH_NATIVE/SIGNALED muda o aviso do
                // embutido pra risco especifico na IDE.
                owner.isolatedFailureNativeReason =
                        nativeDeathReason();
                com.opus.engine.sandbox.SandboxBlackBox
                        .refreshLastEnd(host.activity,
                                host.blackBoxKey());
                if (owner.isolatedFailureNativeReason == null) {
                    owner.isolatedFailureNativeReason =
                            nativeDeathReason();
                }
                if (wasForeground) {
                    owner.isolatedClient.bringIdeToFront();
                }
                host.updatePreviewStatus();
                if (afterIsolatedEnd()) return;
                owner.showSessionEndInConsole();
                showIsolatedFailureDialog(
                        I18n.t("s_tx_app_73"),
                        I18n.t("s_tx_app_74"));
                if (host.execBuilt) host.renderExecution();
            }
        };
    }

    /** Razao do sistema na caixa-preta quando a morte do
     *  isolado foi crash nativo/sinal (CRASH_NATIVE ou
     *  SIGNALED, gravados por checkPreviousDeath no
     *  reason/linhas do LastEnd); null nas outras mortes
     *  (OOM, System.exit, falha reportada), que mantem o
     *  aviso generico. So a linha do sistema conta: texto
     *  do guest com o mesmo token nao classifica. */
    String nativeDeathReason() {
        com.opus.engine.sandbox.SandboxBlackBox.LastEnd end =
                com.opus.engine.sandbox.SandboxBlackBox
                        .lastEnd(host.blackBoxKey());
        if (end == null) return null;
        String found = nativeReasonIn(end.reason);
        if (found != null) return found;
        if (end.lines != null) {
            for (String line : end.lines) {
                found = nativeReasonIn(line);
                if (found != null) return found;
            }
        }
        return null;
    }

    static String nativeReasonIn(String text) {
        if (text == null
                || (!text.contains("sistema:")
                        && !text.contains(
                                "saida do processo (sistema)"))) {
            return null;
        }
        if (text.contains("CRASH_NATIVE")) {
            return "CRASH_NATIVE";
        }
        if (text.contains("SIGNALED")) return "SIGNALED";
        return null;
    }

    /** Falha/morte do isolado: motivo + caixa-preta +
     *  tentar embutido (escolha do usuario, com aviso).
     *  Crash nativo/sinal conhecido: aviso especifico de
     *  que o embutido provavelmente fecha a IDE pelo
     *  mesmo vetor, e botao de perigo; a confirmacao
     *  consciente em si e do retryEmbedded. */
    void showIsolatedFailureDialog(String title,
                                           String detail) {
        boolean nativeDeath =
                owner.isolatedFailureNativeReason != null;
        LinearLayout root = UiLayout.column(host.activity);
        root.addView(UiText.muted(host.activity, detail
                + (nativeDeath
                        ? I18n.t("s_tx_app_75")
                                + owner.isolatedFailureNativeReason
                                + I18n.t("s_tx_app_76")
                        : I18n.t("s_tx_app_77"))));
        root.addView(UiLayout.spacer(host.activity, 12));
        LinearLayout actions = UiLayout.row(host.activity);
        actions.addView(UiButtons.primary(host.activity,
                I18n.t("s_tx_app_35"),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        host.showBlackBoxDialog();
                    }
                }), UiLayout.weight(1));
        View.OnClickListener embeddedClick =
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        owner.retryEmbedded();
                    }
                };
        Button embedded = nativeDeath
                ? UiButtons.danger(host.activity,
                        I18n.t("s_tx_app_78"),
                        embeddedClick)
                : UiButtons.ghost(host.activity,
                        I18n.t("s_tx_app_79"), embeddedClick);
        LinearLayout.LayoutParams embeddedParams =
                UiLayout.weight(1);
        UiLayout.withMargins(host.activity, embeddedParams,
                10, 0, 0, 0);
        actions.addView(embedded, embeddedParams);
        root.addView(actions, UiLayout.matchWrap());
        Dialogs.custom(host.activity, title, root,
                I18n.t("s293"), null);
    }
}
