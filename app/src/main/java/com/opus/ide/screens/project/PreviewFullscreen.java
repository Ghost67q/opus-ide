package com.opus.ide.screens.project;

import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import com.opus.engine.AndroidLogger;
import com.opus.engine.BuildEngine;
import com.opus.engine.Files;
import com.opus.engine.Models;
import com.opus.engine.Prefs;
import com.opus.engine.ProjectConfig;
import com.opus.engine.ProjectManager;
import com.opus.engine.Templates;
import com.opus.ui.core.I18n;
import com.opus.ui.components.ConsoleView;
import com.opus.ui.components.Dialogs;
import com.opus.ui.components.OpusProgress;
import com.opus.ui.theme.Theme;
import com.opus.ui.core.Ui;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import com.opus.ide.core.MainActivity;
import com.opus.ide.components.Widgets;
import com.opus.ui.core.UiStyle;
import com.opus.ui.core.UiLayout;
import com.opus.ui.core.UiText;
import com.opus.ui.core.UiButtons;
import com.opus.ui.core.UiRows;
import com.opus.ui.theme.DesignTokens;

/** Preview em tela cheia. */
public final class PreviewFullscreen {

    public final ProjectExecutionTab host;

    /** Diagnóstico do ambiente (dados vivem entre aberturas
     *  do card, enquanto a sessão rodar). */
    public final PreviewDiagnostics diagnostics;

    public PreviewFullscreen(ProjectExecutionTab host) {
        this.host = host;
        this.diagnostics = new PreviewDiagnostics(host);
    }

    /** Preview em tela cheia, com barra de saída bem visível. */
    public void openPreviewFullscreen() {
        if (host.sandboxLauncher.isolatedActive()) {
            // Isolado ja e tela cheia na task dele: abrir
            // e trazer o :preview pra frente.
            host.previewMinimized = false;
            host.sandboxLauncher.isolatedClient
                    .bringToFront();
            return;
        }
        if (host.previewDecor == null) {
            host.activity.notice(I18n.t("s430"));
            return;
        }
        // Toggles do Ambiente virtual no host embutido:
        // orientacao desligada trava em retrato (pill nao
        // gira); som desligado muta com o preview na
        // frente e restaura ao fechar.
        if (!PreviewEnvironmentPrefs.orientation(
                host.activity, host.blackBoxKey())) {
            host.activity.setRequestedOrientation(
                    android.content.pm.ActivityInfo
                            .SCREEN_ORIENTATION_PORTRAIT);
        }
        if (!PreviewEnvironmentPrefs.sound(
                host.activity, host.blackBoxKey())) {
            PreviewSoundMute.apply(host.activity);
        }
        // Reabrir por cima nao e sair: mantem a
        // orientacao atual do preview.
        closePreviewFullscreen(false, true);
        immersiveBars(true);
        android.view.ViewGroup decorView = (android.view.ViewGroup)
                host.activity.getWindow().getDecorView();
        host.previewFullscreen = new android.widget.FrameLayout(host.activity);
        // Fundo neutro, nao o tema da IDE: em tela cheia
        // quem pinta e a janela/tema do guest; cor da IDE
        // atras de decor translucido vazava o tema dela
        // pra dentro do app em preview.
        host.previewFullscreen.setBackgroundColor(
                android.graphics.Color.BLACK);
        // O overlay consome TODOS os toques: nada vaza para a IDE
        // atrás dele. Os toques do app vão para o decor do guest,
        // que fica por cima dentro do overlay.
        host.previewFullscreen.setClickable(true);
        host.previewFullscreen.setFocusable(true);
        host.previewFullscreen.setFocusableInTouchMode(true);
        host.previewFullscreen.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View v,
                                             android.view.MotionEvent event) {
                return true;
            }
        });
        host.previewDecor.setClickable(true);
        if (!host.detachPreviewView(host.previewDecor)) {
            // Barrier do framework segurou a remocao:
            // nao addView com pai antigo (crasharia);
            // proxima abertura tenta de novo.
            immersiveBars(false);
            host.execLog("Preview: tela cheia adiada"
                    + " (barrier do framework)");
            return;
        }
        host.previewFullscreen.addView(host.previewDecor,
                new android.widget.FrameLayout.LayoutParams(
                        android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                        android.widget.FrameLayout.LayoutParams.MATCH_PARENT));
        // Unidade flutuante compartilhada com o preview
        // isolado (PreviewFloatingUnit): barra arrastável
        // com clamp que vaza parcialmente sem sumir, card de
        // diagnóstico embaixo, reclamp em resize/rotação.
        PreviewFloatingUnit floatingUnit =
                new PreviewFloatingUnit(host.activity,
                        diagnostics, host.project.config.name,
                        I18n.t("s431"),
                        new PreviewFloatingUnit.Actions() {
                            @Override public void onRotate() {
                                if (!PreviewEnvironmentPrefs
                                        .orientation(
                                                host.activity,
                                                host.blackBoxKey())) {
                                    return;
                                }
                                int cur = host.activity
                                        .getResources()
                                        .getConfiguration()
                                        .orientation;
                                host.activity
                                        .setRequestedOrientation(
                                        cur == android.content.res
                                                .Configuration
                                                .ORIENTATION_LANDSCAPE
                                        ? android.content.pm
                                                .ActivityInfo
                                                .SCREEN_ORIENTATION_PORTRAIT
                                        : android.content.pm
                                                .ActivityInfo
                                                .SCREEN_ORIENTATION_LANDSCAPE);
                            }
                            @Override public void onExit() {
                                closePreviewFullscreen(true);
                            }
                            @Override public View
                                    buildCardFooter(
                                            android.content.Context
                                                    ctx) {
                                // Parar de verdade na pill
                                // embutida, como no isolado:
                                // o botao de build nao para
                                // mais o preview.
                                LinearLayout actions =
                                        UiLayout.row(ctx);
                                actions.addView(
                                        UiButtons.ghost(ctx,
                                                I18n.t(
                                                        "s_tx_cfg_18"),
                                                new View
                                                        .OnClickListener() {
                                                    @Override
                                                    public void
                                                            onClick(
                                                                    View v) {
                                                        host.stopPreviewInstance();
                                                        host.execLog(
                                                                "Preview encerrado");
                                                        host.renderExecution();
                                                    }
                                                }),
                                        UiLayout.weight(1));
                                return actions;
                            }
                        });
        floatingUnit.attachTo(host.previewFullscreen);
        diagnostics.start();
        host.previewFullscreen.setElevation(0);
        decorView.addView(host.previewFullscreen,
                new android.widget.FrameLayout.LayoutParams(
                        android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                        android.widget.FrameLayout.LayoutParams.MATCH_PARENT));
        host.previewFullscreen.bringToFront();
        host.requestPreviewLayout(host.previewFullscreen);
        host.previewFullscreen.requestFocus();
        host.execLog(I18n.t("s432"));
    }

    void immersiveBars(boolean hide) {
        if (android.os.Build.VERSION.SDK_INT < 30) return;
        android.view.Window w = host.activity.getWindow();
        w.setDecorFitsSystemWindows(!hide);
        android.view.WindowInsetsController c =
                w.getInsetsController();
        if (c == null) return;
        if (hide) {
            c.setSystemBarsBehavior(android.view
                    .WindowInsetsController
                    .BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            c.hide(android.view.WindowInsets.Type.systemBars());
        } else {
            c.show(android.view.WindowInsets.Type.systemBars());
        }
    }

    public void closePreviewFullscreen(boolean restore) {
        closePreviewFullscreen(restore, false);
    }

    void closePreviewFullscreen(boolean restore,
                                boolean keepOrientation) {
        // Sair do preview = IDE em pe, sempre. Paisagem
        // so existe com a tela cheia do preview aberta;
        // UNSPECIFIED deixava a IDE deitada ao fechar.
        // keepOrientation so na reabertura por cima.
        if (!keepOrientation) {
            host.activity.setRequestedOrientation(
                    android.content.pm.ActivityInfo
                            .SCREEN_ORIENTATION_PORTRAIT);
        }
        immersiveBars(false);
        // Fechar a tela cheia fecha o diagnóstico junto:
        // nada flutuando fora do ambiente. Os dados ficam
        // guardados enquanto a sessão viver.
        diagnostics.stop();
        PreviewSoundMute.release(host.activity);
        if (host.previewFullscreen == null) return;
        if (host.previewDecor != null
                && host.previewDecor.getParent() == host.previewFullscreen) {
            host.detachPreviewView(host.previewDecor);
        }
        host.detachPreviewView(host.previewFullscreen);
        host.previewFullscreen = null;
        if (restore) {
            host.execLog(I18n.t("s433"));
            // Veio do editor (executar local): fechar volta
            // para o arquivo que estava aberto.
            java.io.File returnFile = host.previewReturnFile;
            host.previewReturnFile = null;
            if (returnFile != null && host.project != null) {
                host.renderExecution();
                host.activity.showEditor(host.project, returnFile);
            } else {
                host.renderExecution();
            }
        }
    }

    // ---------- ponte MCP do ambiente de execução ----------
}