package com.opus.ide.screens.project;

import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.opus.ui.core.I18n;


import java.io.File;
import com.opus.ide.core.MainActivity;

/** Aba do projeto: ProjectExecutionTab. */
public abstract class ProjectExecutionTab extends ProjectLoggerTab {

    public final SandboxLauncher sandboxLauncher = new SandboxLauncher(this);

    public final PreviewKeys previewKeys = new PreviewKeys(this);

    public final PreviewFullscreen previewFullscreenSection = new PreviewFullscreen(this);

    // Responsabilidades da aba; estado fica nesta fachada.
    final PreviewBlackBoxUi blackBoxUi =
            new PreviewBlackBoxUi(this);
    final ExecutionTabRender executionRender =
            new ExecutionTabRender(this);
    final PreviewMcpActions mcpActions =
            new PreviewMcpActions(this);

    // Delegados (API publica da aba intacta).
    public String blackBoxKey() {
        return blackBoxUi.blackBoxKey();
    }

    public void refreshPreviewEndCard() {
        blackBoxUi.refreshPreviewEndCard();
    }

    public void hidePreviewEndCard() {
        blackBoxUi.hidePreviewEndCard();
    }

    public void checkPreviewRecovery() {
        blackBoxUi.checkPreviewRecovery();
    }

    public void showPreviewEndDialog(
            com.opus.engine.sandbox.SandboxBlackBox.LastEnd
                    end, String title) {
        blackBoxUi.showPreviewEndDialog(end, title);
    }

    public void showBlackBoxDialog() {
        blackBoxUi.showBlackBoxDialog();
    }

    public void showBlackBoxDialog(
            com.opus.engine.sandbox.SandboxBlackBox.LastEnd
                    end) {
        blackBoxUi.showBlackBoxDialog(end);
    }

    public void renderExecution() {
        executionRender.renderExecution();
    }

    public boolean mcpRunPreview(boolean fullscreen,
                                 String mode) {
        return mcpActions.mcpRunPreview(fullscreen, mode);
    }

    public void mcpStopPreview() {
        mcpActions.mcpStopPreview();
    }

    public void mcpPreviewFullscreen() {
        mcpActions.mcpPreviewFullscreen();
    }

    public void mcpPreviewMinimize(boolean minimize) {
        mcpActions.mcpPreviewMinimize(minimize);
    }

    public void mcpSimulateCrash() {
        mcpActions.mcpSimulateCrash();
    }

    public org.json.JSONObject mcpSetInternetLive(
            boolean allowed) {
        return mcpActions.mcpSetInternetLive(allowed);
    }

    public boolean mcpRestartPreview() {
        return mcpActions.mcpRestartPreview();
    }

    public org.json.JSONObject mcpPreviewStatusDetail() {
        return mcpActions.mcpPreviewStatusDetail();
    }

    public org.json.JSONObject mcpPreviewInspect(
            org.json.JSONObject options) {
        return mcpActions.mcpPreviewInspect(options);
    }

    public org.json.JSONObject mcpPreviewFind(
            org.json.JSONObject options) {
        return mcpActions.mcpPreviewFind(options);
    }

    public org.json.JSONObject mcpPreviewAction(
            org.json.JSONObject options) {
        return mcpActions.mcpPreviewAction(options);
    }

    public boolean mcpPreviewIsolatedActive() {
        return mcpActions.mcpPreviewIsolatedActive();
    }

    public ProjectExecutionTab(MainActivity activity) { super(activity); }

    /** Arquivo do editor para voltar ao fechar a tela cheia. */
    public File previewReturnFile;

    // Botões que só fazem sentido com app rodando: sem nada
    // em execução ficam apagados e desabilitados.
    public Button execStopButton;
    public Button execCrashButton;
    public Button execClearButton;
    public Button execOpenButton;
    /** Apagar sandbox pedido com isolado rodando. */
    public boolean pendingClearSandbox;

    /** Fim da sessao isolada: executa o apagar pendente. */
    public void afterIsolatedEnd() {
        if (!pendingClearSandbox) return;
        pendingClearSandbox = false;
        new com.opus.engine.sandbox.SandboxStorage(
                activity, previewKeys.sandboxKey()).clear();
        execLog(I18n.t("s418")
                + I18n.t("s_tx_app_53"));
    }

    // Card fixo na aba Build SO do fechamento sem
    // explicacao (morte sem FIM): motivo e ultimas linhas
    // sem depender do console colapsado. Fim normal,
    // parada pedida, build novo e erro tratado (dialog
    // proprio) nao mostram card nem log grandao: quem
    // quiser ver abre pelo botao Caixa-preta da aba.
    public LinearLayout previewEndCard;
    public Button previewEndEmbeddedButton;
    public TextView previewEndTitle;
    public TextView previewEndLines;
    public TextView previewEndPath;
    public com.opus.engine.sandbox.SandboxBlackBox.LastEnd
            previewEndCurrent;
    String blackBoxKeyPath;
    String blackBoxKeyValue;
    String previewEndDismissedKey;
    long previewEndDismissedAt;
    long previewEndScrolledAt;
    String previewRecoveryShownKey;
    long previewRecoveryShownAt;

    /** Acende/apaga parar, simular crash e apagar sandbox. */
    public void updateExecButtons() {
        boolean running = sandboxRunner.isRunning()
                || previewDecor != null
                || sandboxLauncher.isolatedActive();
        Button[] buttons = {execStopButton, execCrashButton,
                execOpenButton};
        for (Button button : buttons) {
            if (button == null) continue;
            button.setEnabled(running);
            button.setAlpha(running ? 1f : 0.35f);
        }
        // Apagar sandbox fica alcançável parado também: os
        // arquivos temporários continuam lá depois de parar.
        if (execClearButton != null) {
            execClearButton.setEnabled(true);
            execClearButton.setAlpha(1f);
        }
    }

    /**
     * Status abaixo do preview, sempre vivo: atualiza na
     * hora em que o app inicia/para, sem esperar o próximo
     * render da aba.
     */
    public void updatePreviewStatus() {
        updateExecButtons();
        // Card acompanha o estado vivo, mas so aparece na
        // morte sem FIM; fim normal/parada/erro tratado
        // nao mostram nada aqui.
        refreshPreviewEndCard();
        if (previewStatus == null) return;
        boolean isolated = sandboxLauncher.isolatedActive();
        boolean running = sandboxRunner.isRunning()
                || previewDecor != null || isolated;
        previewStatus.setText(!running
                ? I18n.t("s_tx_app_40")
                : isolated
                        ? (sandboxLauncher.isolatedRunning()
                                ? I18n.t("s_tx_app_41")
                                        + sandboxLauncher
                                                .isolatedClient
                                                .stackSize()
                                        + I18n.t("s_tx_app_42")
                                        + (previewMinimized
                                                ? I18n.t("s_tx_app_43")
                                                : "")
                                : I18n.t("s_tx_app_44"))
                        : previewMinimized
                                ? I18n.t("s422")
                                : I18n.t("s_tx_app_45")
                                        + sandboxRunner
                                                .activityStackSize()
                                        + I18n.t("s_tx_app_42"));
    }

    /**
     * Executar no ambiente local já em tela cheia, sem o
     * usuário precisar abrir a aba de execução: compila a
     * atualização se algo mudou e abre o preview por cima.
     */
    public void runLocalFullscreen() {
        if (project == null) return;
        if (!project.config.isDebug()) {
            activity.notice(I18n.t("s_tx_app_46"));
            selectTab(TAB_EXEC);
            return;
        }
        selectTab(TAB_EXEC);
        pendingPreviewFullscreen = true;
        hidePreviewEndCard();
        sandboxLauncher.runInSandbox();
    }


    // HyperOS: remover o decor do preview pode disparar
    // requestLayout -> scheduleTraversals ->
    // ChoreographerInjector.disableAnimation ->
    // unscheduleTraversals removendo um sync barrier ja
    // removido (IllegalStateException do framework). A
    // excecao abortava o stop no meio (decor nao saia,
    // estado nao limpava) e crashava a IDE. Guarda
    // estreita: so esse barrier e absorvido, com retry e
    // verificacao de detach; qualquer outro erro sobe.
    static boolean isBarrierError(IllegalStateException e) {
        String m = e.getMessage();
        return m != null && m.contains(
                "synchronization barrier");
    }

    /** Remove a view do pai sem crashar por barrier.
     *  True = fora do pai; false = retry postado. */
    public boolean detachPreviewView(final View view) {
        if (view == null) return true;
        android.view.ViewParent parent = view.getParent();
        if (!(parent instanceof android.view.ViewGroup)) {
            return true;
        }
        final android.view.ViewGroup group =
                (android.view.ViewGroup) parent;
        for (int attempt = 0; attempt < 2; attempt++) {
            try {
                group.removeView(view);
                return view.getParent() != group;
            } catch (IllegalStateException e) {
                if (!isBarrierError(e)) throw e;
                if (view.getParent() != group) return true;
            }
        }
        execLog("Preview: barrier do framework ao remover"
                + " a tela; removendo no proximo frame");
        view.post(new Runnable() {
            @Override public void run() {
                if (view.getParent() != group) return;
                try {
                    group.removeView(view);
                } catch (IllegalStateException e) {
                    if (!isBarrierError(e)) throw e;
                    execLog("Preview: tela nao removida"
                            + " (barrier do framework)");
                }
            }
        });
        return false;
    }

    /** removeAllViews com a mesma guarda de barrier. */
    public void clearPreviewViews(
            final android.view.ViewGroup group) {
        if (group == null) return;
        for (int attempt = 0; attempt < 2; attempt++) {
            try {
                group.removeAllViews();
                return;
            } catch (IllegalStateException e) {
                if (!isBarrierError(e)) throw e;
                if (group.getChildCount() == 0) return;
            }
        }
        execLog("Preview: barrier do framework ao limpar"
                + " a area; limpando no proximo frame");
        group.post(new Runnable() {
            @Override public void run() {
                try {
                    group.removeAllViews();
                } catch (IllegalStateException e) {
                    if (!isBarrierError(e)) throw e;
                    execLog("Preview: area nao limpa"
                            + " (barrier do framework)");
                }
            }
        });
    }

    /** requestLayout com a mesma guarda de barrier. */
    public void requestPreviewLayout(View view) {
        if (view == null) return;
        try {
            view.requestLayout();
        } catch (IllegalStateException e) {
            if (!isBarrierError(e)) throw e;
        }
    }

    /**
     * Interrompe a instância do app rodando no sandbox e
     * tira a tela dela do preview (inclusive tela cheia):
     * sem limpar previewDecor, o render seguinte recolocava
     * a tela e o app parecia continuar executando.
     */
    /** Tecla de volume com preview embutido em tela
     *  cheia e toggle desligado: consome aqui, nao chega
     *  ao guest nem muda o volume do aparelho. */
    public boolean consumePreviewVolumeKey(
            android.view.KeyEvent event) {
        if (previewFullscreen == null || event == null) {
            return false;
        }
        int code = event.getKeyCode();
        if (code != android.view.KeyEvent.KEYCODE_VOLUME_UP
                && code != android.view.KeyEvent
                        .KEYCODE_VOLUME_DOWN
                && code != android.view.KeyEvent
                        .KEYCODE_VOLUME_MUTE) {
            return false;
        }
        return !PreviewEnvironmentPrefs.volumeKeys(
                activity, blackBoxKey());
    }

    public void stopPreviewInstance() {
        previewFullscreenSection.closePreviewFullscreen(false);
        sandboxLauncher.cancelPendingLaunch();
        sandboxRunner.stop();
        detachPreviewView(previewDecor);
        previewDecor = null;
        previewMinimized = false;
        pendingPreviewFullscreen = false;
        previewReturnFile = null;
        clearPreviewViews(previewBox);
        updatePreviewStatus();
    }

    public void execLog(String line) {
        buildInstallBox.appendLog(line, project);
    }

    @Override public boolean previewRunning() {
        return sandboxRunner.isRunning() || previewDecor != null
                || sandboxLauncher.isolatedActive();
    }

    /** Parar isolado ao trocar de projeto/fechar a IDE
     *  (ProjectScreenBase.open / MainActivity.onDestroy). */
    public void stopIsolatedPreview() {
        sandboxLauncher.stopIsolated(
                "parada pedida na IDE (stop/troca de"
                        + " projeto/relançamento)");
    }












    /** Abrir em tela cheia assim que o preview subir. */
    public boolean pendingPreviewFullscreen;
}
