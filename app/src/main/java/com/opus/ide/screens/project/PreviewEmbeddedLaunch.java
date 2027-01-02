package com.opus.ide.screens.project;

import android.view.View;
import com.opus.engine.Models;
import com.opus.ui.core.I18n;
import com.opus.ui.components.Dialogs;
import com.opus.ui.theme.Theme;
import java.io.File;
import com.opus.ide.core.PreviewDecorChrome;
import com.opus.ui.core.UiText;

/**
 * Launch do preview embutido (mesmo processo da IDE):
 * prepare em background com a sessao anterior viva e
 * troca so com a nova pronta, decor anexado na aba ou
 * na tela cheia. Estado vive no SandboxLauncher.
 */
final class PreviewEmbeddedLaunch {

    private final SandboxLauncher owner;
    private final ProjectExecutionTab host;

    PreviewEmbeddedLaunch(SandboxLauncher owner) {
        this.owner = owner;
        this.host = owner.host;
    }

    void launchEmbedded(final Models.ProjectInfo target,
                                 final File apk) {
        // Troca de sessao: com guest vivo, a nova versao
        // prepara num runner novo (slot alternado,
        // caixa-preta adiada) e a antiga segue rodando;
        // ela so para com a nova pronta, no launch.
        // Falha de preparacao mantem a antiga.
        final boolean keepCurrent =
                host.sandboxRunner.hasActiveSession();
        final com.opus.engine.sandbox.SandboxRunner
                previousRunner = keepCurrent
                        ? host.sandboxRunner : null;
        final com.opus.engine.sandbox.SandboxManifest manifest;
        try {
            manifest = com.opus.engine.sandbox.SandboxManifest.read(
                    new File(target.srcMain(), "AndroidManifest.xml"),
                    target.config.packageName);
        } catch (Throwable e) {
            owner.handleLaunchError(e, keepCurrent);
            return;
        }
        owner.launching = true;
        final com.opus.engine.sandbox.SandboxRunner runner =
                keepCurrent
                        ? new com.opus.engine.sandbox
                                .SandboxRunner()
                        : host.sandboxRunner;
        if (keepCurrent) {
            owner.preparingRunner = runner;
        } else {
            host.sandboxRunner.stop();
        }
        // Navegacao interna do guest troca o decor; finish/
        // back na raiz encerra a sessao e limpa o preview
        // sem fechar a IDE.
        runner.setDecorListener(
                new com.opus.engine.sandbox.SandboxRunner
                        .DecorListener() {
                    @Override public void onDecorChanged(
                            View decor) {
                        // Decor inicial quem anexa e o retorno
                        // do launchPrepared; aqui so troca de
                        // navegacao interna.
                        if (decor != null
                                && host.previewDecor != null
                                && decor != host.previewDecor) {
                            attachPreviewDecor(decor);
                        }
                        host.updatePreviewStatus();
                    }

                    @Override public void onSessionFinished(
                            String reason) {
                        host.previewFullscreenSection
                                .closePreviewFullscreen(false);
                        if (host.previewDecor != null
                                && host.previewDecor.getParent()
                                        instanceof
                                        android.view.ViewGroup) {
                            ((android.view.ViewGroup)
                                    host.previewDecor.getParent())
                                    .removeView(host.previewDecor);
                        }
                        host.previewDecor = null;
                        host.previewMinimized = false;
                        host.pendingPreviewFullscreen = false;
                        if (host.previewBox != null) {
                            host.previewBox.removeAllViews();
                        }
                        host.updatePreviewStatus();
                        // Finish/back do guest e fim normal:
                        // motivo ja esta em 1 linha curta no
                        // console colapsado e na caixa-preta.
                        // Nada de expandir log grandao nem
                        // card; botao Caixa-preta sob demanda.
                    }
                });
        runner.setCrashListener(
                new com.opus.engine.sandbox.SandboxRunner
                        .CrashListener() {
                    @Override public void onGuestCrash(
                            final String detail) {
                        host.activity.postUi(new Runnable() {
                            @Override public void run() {
                                host.previewFullscreenSection
                                        .closePreviewFullscreen(false);
                                host.previewDecor = null;
                                host.pendingPreviewFullscreen = false;
                                if (host.previewBox != null) {
                                    host.previewBox.removeAllViews();
                                }
                                host.updatePreviewStatus();
                                owner.showSessionEndInConsole();
                                // Motivo ja logado pelo runner
                                // ("Preview encerrado: crash...").
                                // Dialog na tela do projeto
                                // atual, com botao pros logs
                                // da caixa-preta. Crash tratado
                                // nao vira card: card e so da
                                // morte sem FIM.
                                Dialogs.custom(host.activity,
                                        I18n.t("s_tx_app_71"),
                                        UiText.muted(host.activity,
                                                detail
                                                        + I18n.t("s_tx_app_72")),
                                        I18n.t("s_tx_app_35"),
                                        new Runnable() {
                                            @Override
                                            public void run() {
                                                host.showBlackBoxDialog();
                                            }
                                        });
                            }
                        });
                    }
                });
        // Intent externo do guest: diálogo da IDE (tema da
        // IDE, contexto da Activity dela — nunca do guest),
        // Abrir/Cancelar; fechar/back também cancela. Quem
        // decide/abre é o runner; aqui só a tela.
        runner.setExternalIntentListener(
                new com.opus.engine.sandbox.SandboxRunner
                        .ExternalIntentListener() {
                    @Override public Runnable onExternalIntent(
                            String description,
                            Runnable onOpen,
                            Runnable onCancel) {
                        final android.app.AlertDialog dialog =
                                Dialogs.decision(host.activity,
                                        I18n.t("s_tx_app_80"),
                                        UiText.muted(host.activity,
                                                I18n.t("s_tx_app_81")
                                                        + description),
                                        I18n.t("s_tx_app_82"), I18n.t("s_explorer_cancel"),
                                        onOpen, onCancel);
                        if (dialog == null) return null;
                        return new Runnable() {
                            @Override public void run() {
                                try {
                                    dialog.dismiss();
                                } catch (Throwable ignored) {}
                            }
                        };
                    }
                });
        // Permissao de recurso do guest: dialog da IDE
        // na MainActivity; recurso real pede a permissao
        // do sistema pra IDE antes de conceder
        // (GuestPermissionDialog). Consentimento persiste
        // direto nas prefs do projeto (mesmo processo).
        runner.setPermissionRequestListener(
                new com.opus.engine.sandbox.SandboxRunner
                        .PermissionRequestListener() {
                    @Override public Runnable
                            onPermissionRequest(
                                    String[] resourceIds,
                                    String[] permissions,
                                    Runnable onAllow,
                                    Runnable onDeny) {
                        return com.opus.ide.core
                                .GuestPermissionDialog.show(
                                        host.activity,
                                        new com.opus.engine
                                                .sandbox
                                                .SandboxPermissions(
                                                host.activity,
                                                host.previewKeys
                                                        .sandboxKey()),
                                        resourceIds,
                                        permissions,
                                        onAllow, onDeny);
                    }
                });
        owner.showLaunchStep(I18n.t("s_tx_app_83"), 0.05f);
        // Log da preparacao vem de background: console so na
        // thread principal, na ordem em que foi postado.
        final com.opus.engine.sandbox.SandboxRunner.Log log =
                new com.opus.engine.sandbox.SandboxRunner.Log() {
                    @Override public void onLog(final String line) {
                        if (android.os.Looper.myLooper()
                                == android.os.Looper.getMainLooper()) {
                            host.execLog(line);
                        } else {
                            host.activity.postUi(new Runnable() {
                                @Override public void run() {
                                    host.execLog(line);
                                }
                            });
                        }
                    }
                };
        host.activity.runAsync(new Runnable() {
            @Override public void run() {
                // Preparacao pesada nao disputa CPU com a UI.
                android.os.Process.setThreadPriority(
                        android.os.Process.THREAD_PRIORITY_BACKGROUND);
                final com.opus.engine.sandbox.SandboxRunner.Prepared
                        prepared;
                try {
                    prepared = runner.prepare(
                            host.activity, apk, manifest,
                            new com.opus.engine.sandbox.SandboxStorage(
                                    host.activity,
                                    host.previewKeys.sandboxKey()),
                            new com.opus.engine.sandbox
                                    .SandboxPermissions(
                                    host.activity,
                                    host.previewKeys.sandboxKey()),
                            host.previewKeys.sandboxKey(), log,
                            new com.opus.engine.sandbox.SandboxRunner
                                    .Progress() {
                                @Override public void onProgress(
                                        final String step,
                                        final float fraction) {
                                    host.activity.postUi(new Runnable() {
                                        @Override public void run() {
                                            owner.showLaunchStep(step, fraction);
                                        }
                                    });
                                }
                            },
                            keepCurrent,
                            com.opus.engine.sandbox
                                    .PreviewSwap
                                    .alternateSlot(
                                            previousRunner
                                                    == null
                                                    ? null
                                                    : previousRunner
                                                            .packageSlot()));
                } catch (final Throwable e) {
                    host.activity.postUi(new Runnable() {
                        @Override public void run() {
                            owner.launching = false;
                            owner.preparingRunner = null;
                            host.updateMainButton();
                            owner.handleLaunchError(e,
                                    com.opus.engine.sandbox
                                            .PreviewSwap
                                            .keepCurrentOnLaunchFailure(
                                                    keepCurrent,
                                                    previousRunner
                                                            != null
                                                            && previousRunner
                                                                    .hasActiveSession(),
                                                    String.valueOf(
                                                                    e.getMessage())
                                                            .contains(
                                                                    "cancelado")));
                        }
                    });
                    return;
                }
                host.activity.postUi(new Runnable() {
                    @Override public void run() {
                        owner.preparingRunner = null;
                        if (host.project != target) {
                            // Projeto trocou durante a
                            // preparacao: nao lanca guest
                            // do projeto anterior na tela
                            // do novo.
                            owner.launching = false;
                            host.updateMainButton();
                            host.execLog("Preview pronto,"
                                    + " mas o projeto trocou"
                                    + " durante a preparacao;"
                                    + " nao lancado");
                            host.updatePreviewStatus();
                            return;
                        }
                        try {
                            if (keepCurrent) {
                                // Nova pronta pra abrir:
                                // troca agora, num toque so.
                                // Antiga para com FIM na
                                // caixa dela; a nova abre a
                                // dela no launchPrepared.
                                // Falha executando o guest
                                // novo ja e depois da troca:
                                // dois guests nao executam
                                // no mesmo sandbox/processo.
                                try {
                                    previousRunner
                                            .cancelPending();
                                } catch (Throwable ignored) {}
                                previousRunner
                                        .stopManualWithReason(
                                        "sessao substituida"
                                                + " por novo"
                                                + " launch");
                                host.sandboxRunner = runner;
                            }
                            owner.showLaunchStep(
                                    I18n.t("s_tx_app_84"), 0.95f);
                            // Cache de bitmaps da IDE fora do
                            // caminho: heap compartilhado com
                            // o guest carregando.
                            try {
                                com.opus.ui.icon.MediaEngine.get()
                                        .getMemoryCache()
                                        .evictAll();
                            } catch (Throwable ignored) {}
                            View decor = runner
                                    .launchPrepared(prepared, log);
                            if (decor == null) {
                                // Guest encerrou ja na
                                // abertura; motivo no console,
                                // nada pra anexar.
                                host.updatePreviewStatus();
                                return;
                            }
                            attachPreviewDecor(decor);
                            if (host.progress != null) {
                                host.progress.setPercent(1f);
                            }
                            if (host.stepView != null) {
                                host.stepView.setText(I18n.t("s435"));
                            }
                        } catch (Throwable e) {
                            owner.handleLaunchError(e, false);
                        } finally {
                            owner.launching = false;
                            host.updateMainButton();
                        }
                    }
                });
            }
        });
    }
    void attachPreviewDecor(View decor) {
            // Mesma faixa do preview isolado nao fica no
            // embutido/tela cheia: titulo/action bar do
            // decor do guest sai, content ocupa tudo
            // (Toolbar do proprio app, dentro do content,
            // nao e tocada).
            String chrome = PreviewDecorChrome
                    .stripTitleChrome(decor);
            if (chrome != null) {
                try {
                    com.opus.engine.sandbox.SandboxBlackBox
                            .event(com.opus.engine.sandbox
                                    .SandboxBlackBox.fileFor(
                                            host.activity,
                                            host.blackBoxKey()),
                                    "Topbar do decor do guest "
                                            + "removida no "
                                            + "preview embutido: "
                                            + chrome);
                } catch (Throwable ignored) {}
            }
            if (decor.getParent() instanceof android.view.ViewGroup) {
                ((android.view.ViewGroup) decor.getParent()).removeView(decor);
            }
            View oldDecor = host.previewDecor;
            host.previewDecor = decor;
            host.previewMinimized = false;
            if (host.previewFullscreen != null) {
                // Tela cheia aberta durante a compilação (com a
                // sessão anterior): troca para a nova sessão
                // ali mesmo, embaixo da barra de fechar, em
                // vez de atualizar só o preview da aba.
                if (oldDecor != null
                        && oldDecor.getParent()
                                == host.previewFullscreen) {
                    host.previewFullscreen.removeView(oldDecor);
                }
                decor.setClickable(true);
                host.previewFullscreen.addView(decor, 0,
                        new android.widget.FrameLayout.LayoutParams(
                                android.widget.FrameLayout
                                        .LayoutParams.MATCH_PARENT,
                                android.widget.FrameLayout
                                        .LayoutParams.MATCH_PARENT));
                host.previewFullscreen.bringToFront();
                host.previewFullscreen.requestLayout();
            } else {
                host.previewBox.setVisibility(View.VISIBLE);
                host.previewBox.removeAllViews();
                host.previewBox.addView(decor,
                        new android.widget.FrameLayout.LayoutParams(
                                android.widget.FrameLayout
                                        .LayoutParams.MATCH_PARENT,
                                Theme.dp(host.activity, 560)));
            }
            host.execLog(I18n.t("s435")
                    + " · detalhe na caixa-preta");
            host.updatePreviewStatus();
            if (host.pendingPreviewFullscreen) {
                host.pendingPreviewFullscreen = false;
                host.previewFullscreenSection.openPreviewFullscreen();
            }
    }
}
