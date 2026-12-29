package com.opus.ide.screens.project;

import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.opus.engine.ProjectConfig;
import com.opus.ui.core.I18n;
import com.opus.ui.components.Dialogs;
import com.opus.ui.theme.Theme;
import com.opus.ui.core.Ui;
import com.opus.ide.components.Widgets;
import com.opus.ui.core.UiStyle;
import com.opus.ui.core.UiLayout;
import com.opus.ui.core.UiText;
import com.opus.ui.core.UiButtons;
import com.opus.ui.core.UiRows;

/**
 * Render da aba de execucao (Build/preview): console,
 * botoes, area do preview e status. Estado vive na aba;
 * renderizar nao para nem relanca sessao nenhuma.
 */
final class ExecutionTabRender {

    private final ProjectExecutionTab owner;

    ExecutionTabRender(ProjectExecutionTab owner) {
        this.owner = owner;
    }

    void renderExecution() {
        // Caixa-preta: sessao anterior que morreu sem
        // encerrar (processo caiu) aparece no console ao
        // abrir o projeto, 1x por processo — fechamento
        // sem explicacao nao se repete calado.
        if (!owner.sandboxLauncher.isolatedActive()) {
            com.opus.engine.sandbox.SandboxBlackBox
                    .checkPreviousDeath(owner.activity,
                            owner.blackBoxKey(),
                            new com.opus.engine.sandbox
                                    .SandboxRunner.Log() {
                                @Override public void onLog(
                                        String line) {
                                    owner.execLog(line);
                                }
                            });
        }
        owner.clearPreviewViews(owner.execBox);
        // Card so da sessao anterior morta sem FIM
        // (detectada acima), fixo no topo da aba Build.
        owner.refreshPreviewEndCard();
        final ProjectConfig config = owner.project.config;
        LinearLayout card = Widgets.section(owner.activity, I18n.t("s403"),
                I18n.t("s404"));
        if (!config.isDebug()) {
            card.addView(UiText.muted(owner.activity,
                    I18n.t("s405")
                            + I18n.t("s406")
                            + I18n.t("s407")));
            owner.execBox.addView(card, UiLayout.matchWrap());
            UiStyle.applyTheme(owner.execBox);
            return;
        }
        card.addView(UiText.muted(owner.activity,
                I18n.t("s408")
                        + I18n.t("s409")
                        + I18n.t("s410")
                        + I18n.t("s411")
                        + I18n.t("s412")));
        LinearLayout actions = UiLayout.row(owner.activity);
        Button run = UiButtons.primary(owner.activity, I18n.t("s413"), new View.OnClickListener() {
            @Override public void onClick(View v) {
                owner.hidePreviewEndCard();
                owner.sandboxLauncher.runInSandbox();
            }
        });
        actions.addView(run, UiLayout.weight(1));
        Button stop = UiButtons.ghost(owner.activity, I18n.t("s_tx_app_49"), new View.OnClickListener() {
            @Override public void onClick(View v) {
                // Sem linha extra: quem encerra ja loga o
                // motivo em 1 linha; parada pedida nao
                // despeja log na tela.
                owner.stopPreviewInstance();
                renderExecution();
            }
        });
        LinearLayout.LayoutParams stopParams = UiLayout.weight(1);
        UiLayout.withMargins(owner.activity, stopParams, 10, 0, 0, 0);
        actions.addView(stop, stopParams);
        owner.execStopButton = stop;
        Widgets.addSpaced(owner.activity, card, actions, 12);
        LinearLayout actions2 = UiLayout.row(owner.activity);
        Button crash = UiButtons.ghost(owner.activity, I18n.t("s_tx_app_50"), new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (owner.sandboxLauncher.isolatedActive()) {
                    owner.execLog("Simulando crash nativo no"
                            + " processo :preview; a IDE deve"
                            + " continuar aberta");
                    owner.sandboxLauncher.isolatedClient
                            .simulateCrash();
                    return;
                }
                try {
                    owner.sandboxRunner.simulateCrash();
                } catch (Throwable e) {
                    owner.execLog("Crash simulado: " + e.getMessage());
                    Dialogs.info(owner.activity, I18n.t("s414"),
                            UiText.muted(owner.activity,
                                    I18n.t("s415")
                                            + e + I18n.t("s416")
                                            + I18n.t("s417")
                                            + I18n.t("s_tx_app_51")),
                            I18n.t("s293"));
                    owner.sandboxRunner.stop();
                    owner.clearPreviewViews(owner.previewBox);
                }
            }
        });
        actions2.addView(crash, UiLayout.weight(1));
        owner.execCrashButton = crash;
        Button clear = UiButtons.danger(owner.activity, I18n.t("s_tx_app_52"), new View.OnClickListener() {
            @Override public void onClick(View v) {
                // Apagar interrompe a instância que está
                // rodando no sandbox antes de limpar: sem
                // isso a tela do app voltava no render e ele
                // parecia continuar executando.
                boolean wasRunning = owner.sandboxRunner.isRunning()
                        || owner.previewDecor != null
                        || owner.sandboxLauncher.isolatedActive();
                if (owner.sandboxLauncher.isolatedActive()) {
                    // Guest vivo em outro processo usa o
                    // storage: apaga só depois do fim
                    // confirmado (afterIsolatedEnd).
                    owner.pendingClearSandbox = true;
                    owner.stopPreviewInstance();
                    owner.execLog("Parando preview isolado pra"
                            + " apagar o sandbox…");
                    return;
                }
                owner.stopPreviewInstance();
                new com.opus.engine.sandbox.SandboxStorage(
                        owner.activity, owner.previewKeys.sandboxKey()).clear();
                owner.execLog(I18n.t("s418")
                        + (wasRunning
                                ? I18n.t("s_tx_app_53") : ""));
                renderExecution();
            }
        });
        LinearLayout.LayoutParams clearParams = UiLayout.weight(1);
        UiLayout.withMargins(owner.activity, clearParams, 10, 0, 0, 0);
        actions2.addView(clear, clearParams);
        owner.execClearButton = clear;
        Widgets.addSpaced(owner.activity, card, actions2, 10);
        LinearLayout actions3 = UiLayout.row(owner.activity);
        Button open = UiButtons.ghost(owner.activity,
                I18n.t("s_tx_app_54"), new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        if (owner.sandboxLauncher.isolatedActive()) {
                            owner.previewMinimized = false;
                            owner.sandboxLauncher.isolatedClient
                                    .bringToFront();
                        } else {
                            owner.previewFullscreenSection
                                    .openPreviewFullscreen();
                        }
                    }
                });
        actions3.addView(open, UiLayout.weight(1));
        owner.execOpenButton = open;
        Button blackBox = UiButtons.ghost(owner.activity,
                I18n.t("s_tx_app_39"), new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        owner.showBlackBoxDialog();
                    }
                });
        LinearLayout.LayoutParams blackBoxParams =
                UiLayout.weight(1);
        UiLayout.withMargins(owner.activity, blackBoxParams,
                10, 0, 0, 0);
        actions3.addView(blackBox, blackBoxParams);
        owner.updateExecButtons();
        Widgets.addSpaced(owner.activity, card, actions3, 10);
        owner.execBox.addView(card, UiLayout.matchWrap());
        owner.execBox.addView(UiLayout.spacer(owner.activity, 14));

        // Preview. Sem app rodando, os ícones de abrir/fechar
        // ficam ao lado do texto "Preview" no cabeçalho (não
        // flutuando sozinhos no canto); com app rodando, voltam
        // a flutuar sobre o preview, como sempre.
        boolean isolated = owner.sandboxLauncher.isolatedActive();
        boolean previewEmpty = owner.previewDecor == null
                && !isolated;
        LinearLayout previewCard = UiRows.card(owner.activity);
        LinearLayout previewHeader = UiLayout.row(owner.activity);
        previewHeader.setGravity(android.view.Gravity.CENTER_VERTICAL);
        previewHeader.addView(UiText.heading(owner.activity, I18n.t("s_tx_app_55")));
        previewCard.addView(previewHeader, UiLayout.matchWrap());
        previewCard.addView(UiLayout.spacer(owner.activity, 4));
        previewCard.addView(UiText.muted(owner.activity, I18n.t("s419")));
        previewCard.addView(UiLayout.spacer(owner.activity, 12));
        owner.previewBox = new android.widget.FrameLayout(owner.activity);
        owner.previewBox.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View v,
                    android.view.MotionEvent e) {
                if (v.getParent() != null) {
                    v.getParent()
                            .requestDisallowInterceptTouchEvent(
                            e.getActionMasked()
                            != android.view.MotionEvent.ACTION_UP
                            && e.getActionMasked()
                            != android.view.MotionEvent.ACTION_CANCEL);
                }
                return false;
            }
        });
        owner.previewBox.setMinimumHeight(Theme.dp(owner.activity, 420));
        Ui.Style previewStyle = UiStyle.styleOf(owner.previewBox);
        previewStyle.bgRole = Theme.ROLE_SURFACE_2;
        previewStyle.radiusDp = 18;
        UiStyle.applyStyle(owner.previewBox);
        TextView placeholder = UiText.muted(owner.activity,
                isolated
                        ? (owner.sandboxLauncher.isolatedRunning()
                                ? I18n.t("s_tx_app_56")
                                        + owner.sandboxLauncher
                                                .isolatedClient
                                                .stackSize()
                                        + I18n.t("s_tx_app_57")
                                : I18n.t("s_tx_app_58"))
                        : I18n.t("s420"));
        placeholder.setGravity(android.view.Gravity.CENTER);
        owner.previewBox.addView(placeholder);
        if (isolated) {
            owner.previewBox.setClickable(true);
            owner.previewBox.setOnClickListener(
                    new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            owner.previewMinimized = false;
                            owner.sandboxLauncher.isolatedClient
                                    .bringToFront();
                        }
                    });
        }
        if (owner.previewDecor != null
                && owner.detachPreviewView(owner.previewDecor)) {
            owner.clearPreviewViews(owner.previewBox);
            owner.previewBox.addView(owner.previewDecor,
                    new android.widget.FrameLayout.LayoutParams(
                            android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                            Theme.dp(owner.activity, 560)));
        }
        owner.previewBox.setVisibility(isolated
                ? View.VISIBLE
                : owner.previewMinimized || previewEmpty
                        ? View.GONE : View.VISIBLE);
        // Preview com controles compactos flutuando no canto
        // superior direito: tela cheia (⛶) e minimizar/restaurar
        // (−/+), minimalistas, sem ocupar espaço da tela.
        android.widget.FrameLayout previewWrap =
                new android.widget.FrameLayout(owner.activity);
        previewWrap.addView(owner.previewBox, UiLayout.matchWrap());
        LinearLayout previewControls = UiButtons.compactActionRow(owner.activity,
                UiButtons.compactIconButton(owner.activity, "maximize",
                        I18n.t("s421"),
                        new View.OnClickListener() {
                            @Override public void onClick(View v) {
                                if (owner.sandboxLauncher
                                        .isolatedActive()) {
                                    owner.previewMinimized = false;
                                    owner.sandboxLauncher
                                            .isolatedClient
                                            .bringToFront();
                                } else {
                                    owner.previewFullscreenSection
                                            .openPreviewFullscreen();
                                }
                            }
                        }),
                UiButtons.compactIconButton(owner.activity,
                        owner.previewMinimized ? "plus" : "minus",
                        owner.previewMinimized ? I18n.t("s_tx_app_59")
                                : I18n.t("s_tx_app_60"),
                        new View.OnClickListener() {
                            @Override public void onClick(View v) {
                                if (owner.sandboxLauncher
                                        .isolatedActive()) {
                                    // Minimizar isolado =
                                    // trazer a IDE pra frente;
                                    // guest segue no :preview
                                    // e o cartão Abrir volta.
                                    owner.previewMinimized = true;
                                    owner.sandboxLauncher
                                            .isolatedClient
                                            .bringIdeToFront();
                                    owner.execLog("Preview minimizado"
                                            + " — rodando em"
                                            + " processo isolado,"
                                            + " IDE na frente");
                                    renderExecution();
                                    return;
                                }
                                owner.previewMinimized = !owner.previewMinimized;
                                owner.execLog(owner.previewMinimized
                                        ? "Preview minimizado — o app continua rodando"
                                        : "Preview restaurado");
                                renderExecution();
                            }
                        }));
        if (previewEmpty) {
            LinearLayout.LayoutParams headerControlsParams = UiLayout.lp(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            UiLayout.withMargins(owner.activity, headerControlsParams, 8, 0, 0, 0);
            previewHeader.addView(previewControls,
                    headerControlsParams);
        } else {
            android.widget.FrameLayout.LayoutParams controlsParams =
                    new android.widget.FrameLayout.LayoutParams(
                            android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
                            android.widget.FrameLayout.LayoutParams.WRAP_CONTENT);
            controlsParams.gravity = android.view.Gravity.TOP
                    | android.view.Gravity.END;
            controlsParams.topMargin = Theme.dp(owner.activity, 10);
            controlsParams.rightMargin = Theme.dp(owner.activity, 10);
            previewWrap.addView(previewControls, controlsParams);
        }
        previewCard.addView(previewWrap, UiLayout.matchWrap());
        owner.previewStatus = UiText.caption(owner.activity, "");
        owner.updatePreviewStatus();
        Widgets.addSpaced(owner.activity, previewCard, owner.previewStatus, 8);
        owner.execBox.addView(previewCard, UiLayout.matchWrap());

        UiStyle.applyTheme(owner.execBox);
    }
}
