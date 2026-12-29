package com.opus.ide.core;

import android.content.res.Configuration;
import android.os.Bundle;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import com.opus.engine.sandbox.PreviewProtocol;
import com.opus.engine.sandbox.SandboxBlackBox;
import com.opus.engine.sandbox.SandboxRunner;
import com.opus.ide.screens.project.PreviewDiagnostics;
import com.opus.ide.screens.project.PreviewFloatingUnit;
import com.opus.ui.core.I18n;
import com.opus.ui.core.UiButtons;
import com.opus.ui.core.UiLayout;
import com.opus.ui.core.UiText;
import java.io.File;

/**
 * Tela do preview isolado: container, placeholder, pill
 * flutuante com card de diagnostico e decor do guest.
 * Estado/lifecycle vivem na PreviewActivity (fachada).
 */
final class PreviewActivityUi {

    private final PreviewActivity owner;

    PreviewActivityUi(PreviewActivity owner) {
        this.owner = owner;
    }

    String labelOf(Bundle config) {
        String label = config == null ? null
                : config.getString(PreviewProtocol.KEY_LABEL);
        return label == null || label.isEmpty()
                ? "Preview" : label;
    }

    void buildUi(Bundle config) {
        owner.container = new FrameLayout(owner);
        // Fundo neutro: quem pinta é a janela/tema do guest.
        owner.container.setBackgroundColor(
                android.graphics.Color.BLACK);
        owner.placeholder = UiText.muted(owner,
                I18n.t("s_tx_cfg_1"));
        owner.placeholder.setGravity(android.view.Gravity.CENTER);
        owner.container.addView(owner.placeholder,
                new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT));

        // Mesma unidade flutuante do embutido
        // (PreviewFloatingUnit + PreviewDiagnostics): barra
        // arrastável com clamp que vaza parcialmente sem
        // sumir nem ser empurrada pra fora (reclamp em
        // rotação/resize) e card de diagnóstico com métricas
        // reais deste processo :preview. X aqui minimiza
        // pra IDE (guest segue rodando), como antes.
        owner.diagnostics = new PreviewDiagnostics(
                diagnosticsSource());
        owner.floatingUnit = new PreviewFloatingUnit(owner,
                owner.diagnostics, labelOf(config),
                I18n.t("s_tx_cfg_2"),
                new PreviewFloatingUnit.Actions() {
                    @Override public void onRotate() {
                        if (!owner.envOrientation) return;
                        int cur = owner.getResources()
                                .getConfiguration().orientation;
                        owner.setRequestedOrientation(
                                cur == Configuration
                                        .ORIENTATION_LANDSCAPE
                                ? android.content.pm.ActivityInfo
                                        .SCREEN_ORIENTATION_PORTRAIT
                                : android.content.pm.ActivityInfo
                                        .SCREEN_ORIENTATION_LANDSCAPE);
                    }
                    @Override public void onExit() {
                        owner.bringIdeToFront();
                    }
                    @Override public View buildCardFooter(
                            android.content.Context ctx) {
                        return buildDiagnosticsFooter(ctx);
                    }
                });
        owner.floatingUnit.attachTo(owner.container);
        owner.diagnostics.start();
        owner.setContentView(owner.container);
    }
    void attachDecor(View decor) {
        if (decor.getParent()
                instanceof android.view.ViewGroup) {
            ((android.view.ViewGroup) decor.getParent())
                    .removeView(decor);
        }
        if (owner.guestDecor != null && owner.guestDecor != decor
                && owner.guestDecor.getParent() == owner.container) {
            owner.container.removeView(owner.guestDecor);
        }
        owner.guestDecor = decor;
        decor.setClickable(true);
        String chrome = PreviewDecorChrome
                .stripTitleChrome(decor);
        if (chrome != null && owner.runner != null) {
            owner.runner.detail("Topbar do decor do guest "
                    + "removida no preview isolado: "
                    + chrome
                    + " (so o app e a pill compacta)");
        }
        if (owner.placeholder != null) {
            owner.placeholder.setVisibility(View.GONE);
        }
        owner.container.addView(decor, 0,
                new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT));
        // A unidade flutuante fica sempre sobre o guest,
        // inclusive quando o decor troca de tela.
        if (owner.floatingUnit != null) {
            owner.floatingUnit.view().bringToFront();
        }
    }

    void clearDecor() {
        if (owner.guestDecor != null
                && owner.guestDecor.getParent() == owner.container) {
            owner.container.removeView(owner.guestDecor);
        }
        owner.guestDecor = null;
        if (owner.placeholder != null) {
            owner.placeholder.setText(
                    I18n.t("s_tx_cfg_1"));
            owner.placeholder.setVisibility(View.VISIBLE);
        }
    }

    void setPlaceholder(final String text) {
        owner.main.post(new Runnable() {
            @Override public void run() {
                if (owner.placeholder != null && owner.guestDecor == null) {
                    owner.placeholder.setText(text);
                }
            }
        });
    }
    /**
     * Fonte do card de diagnóstico neste processo: sessão e
     * decor são os do runner isolado atual; heap/threads/FPS
     * o PreviewDiagnostics mede aqui mesmo (:preview), não
     * na IDE. A linha extra viva traz projeto/estado/tela/
     * caixa-preta que o dialog antigo mostrava estático.
     */
    PreviewDiagnostics.Source diagnosticsSource() {
        return new PreviewDiagnostics.Source() {
            @Override public long startedAtMs() {
                SandboxRunner current = owner.runner;
                return current == null ? 0
                        : current.startedAtMs();
            }
            @Override public long startupMs() {
                SandboxRunner current = owner.runner;
                return current == null ? 0
                        : current.startupMs();
            }
            @Override public View decor() {
                return owner.guestDecor;
            }
            @Override public String contextLine() {
                return I18n.t("s_tx_cfg_8")
                        + OpusApplication.processName(
                                owner)
                        + " · pid "
                        + android.os.Process.myPid();
            }
            @Override public String noteLine() {
                return I18n.t("s_tx_cfg_9");
            }
            @Override public String extraLine() {
                SandboxRunner current = owner.runner;
                StringBuilder text = new StringBuilder();
                text.append(I18n.t("s_tx_cfg_10"))
                        .append(PreviewSession.label())
                        .append(I18n.t("s_tx_cfg_11"))
                        .append(PreviewSession.running
                                ? I18n.t("s_tx_cfg_12")
                                : PreviewSession.launching
                                        ? I18n.t("s_tx_cfg_13") : I18n.t("s_tx_cfg_14"))
                        .append(" · ")
                        .append(current == null ? 0
                                : current.activityStackSize())
                        .append(I18n.t("s_tx_cfg_15"));
                if (current != null
                        && !current.topActivityName().isEmpty()) {
                    text.append(I18n.t("s_tx_cfg_16"))
                            .append(current.topActivityName());
                }
                File mirror = SandboxBlackBox.mirrorFileFor(
                        PreviewSession.projectKey());
                if (mirror != null) {
                    text.append(I18n.t("s_tx_cfg_17"))
                            .append(mirror.getAbsolutePath());
                }
                return text.toString();
            }
            @Override public boolean internetAllowed() {
                SandboxRunner current = owner.runner;
                return current != null
                        && current.networkAllowed();
            }
            @Override public void setInternetAllowed(
                    boolean allowed) {
                SandboxRunner current = owner.runner;
                if (current == null) return;
                // Trava vale agora neste processo; a IDE
                // persiste a preferencia do projeto (prefs
                // nao sincronizam entre processos).
                current.setNetworkAllowedLive(allowed);
                Bundle data = new Bundle();
                data.putBoolean(
                        PreviewProtocol.KEY_NETWORK, allowed);
                data.putString(
                        PreviewProtocol.KEY_PROJECT_KEY,
                        PreviewSession.projectKey());
                PreviewSession.send(
                        PreviewProtocol.MSG_NETWORK_CHANGED,
                        data);
            }
            @Override public boolean networkGuardActive() {
                SandboxRunner current = owner.runner;
                return current != null
                        && current.networkGuardActive();
            }
            @Override public java.util.List<String>
                    recentLogLines() {
                Bundle config = PreviewSession.activeConfig;
                if (config == null) {
                    config = PreviewSession.pendingConfig;
                }
                if (config == null) {
                    return java.util.Collections
                            .emptyList();
                }
                String dir = config.getString(
                        PreviewProtocol.KEY_PROJECT_DIR);
                return com.opus.engine.DebugInjector
                        .tailLogLines(owner,
                                dir == null ? null
                                        : new File(dir),
                                config.getString(
                                        PreviewProtocol
                                                .KEY_PACKAGE_NAME),
                                30);
            }
        };
    }

    /** Rodapé do card no isolado: as ações que o dialog
     *  antigo tinha (parar de verdade / simular crash). */
    View buildDiagnosticsFooter(
            android.content.Context ctx) {
        LinearLayout actions = UiLayout.row(ctx);
        actions.addView(UiButtons.ghost(ctx, I18n.t("s_tx_cfg_18"),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        owner.stopSession("parada pedida no"
                                + " diagnostico do preview",
                                true);
                    }
                }), UiLayout.weight(1));
        android.widget.Button crash = UiButtons.ghost(ctx,
                I18n.t("s_tx_cfg_19"), new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        owner.simulateCrash();
                    }
                });
        LinearLayout.LayoutParams crashParams =
                UiLayout.weight(1);
        UiLayout.withMargins(ctx, crashParams, 10, 0, 0, 0);
        actions.addView(crash, crashParams);
        return actions;
    }
}
