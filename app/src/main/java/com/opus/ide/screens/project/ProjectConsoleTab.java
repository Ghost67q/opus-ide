package com.opus.ide.screens.project;

import android.view.KeyEvent;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import com.opus.engine.linux.LinuxConsole;
import com.opus.engine.linux.LinuxInstaller;
import com.opus.engine.linux.LinuxSession;
import com.opus.ide.core.MainActivity;
import com.opus.ui.components.LinuxTerminalView;
import com.opus.ui.components.TerminalLineEditor;
import com.opus.ui.core.I18n;
import com.opus.ui.core.UiLayout;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Aba Console: terminal Linux (Debian arm64 via proot) no
 * projeto atual. Nao instalado mostra so o estado e o
 * caminho pra preparacao da IDE (instalar o Linux mora
 * la, nunca nesta aba); instalado parado mostra iniciar;
 * rodando mostra o terminal Linux dedicado
 * (LinuxTerminalView, componente proprio) com entrada e
 * barra rapida de teclas.
 *
 * Nada inicia sozinho ao abrir a IDE/projeto: iniciar e
 * sempre toque do usuario (instalar e toque na preparacao
 * ou tool MCP com confirmacao). Sem PTY (pipes): comandos
 * linha a linha, sem fullscreen; a tela declara isso em
 * uma linha.
 *
 * Fachada e estado aqui; responsabilidades em arquivos
 * proprios: LinuxConsoleBridge (sessao -> tela, replay),
 * LinuxConsoleHeader (topo/detalhes/setup),
 * LinuxConsoleKeys (barra rapida + teclas especiais),
 * LinuxConsoleInput (linha em edicao/envio/historico) e
 * LinuxConsoleActions (iniciar/parar/interromper/menu).
 *
 * A sessao humana ("human") e o buffer de saida sao
 * estaticos de processo: trocar de idioma recria a tela e
 * a sessao continua, com a saida reaplicada na tela nova.
 * Sessoes de agente (MCP) sao independentes, mesmo runtime.
 *
 * Sem campo inferior: toca no terminal, o teclado abre
 * e a digitacao aparece na linha do console, junto do
 * prompt. A linha em edicao e separada da saida (print
 * novo nao apaga nem mistura). Setas da barra: cima/
 * baixo historico, esquerda/direita cursor da linha.
 * ESC/TAB agem na linha; CTRL/ALT armam o modificador
 * pra proxima tecla digitada ou tocada na barra.
 */
public abstract class ProjectConsoleTab
        extends ProjectExecutionTab {

    static final String HUMAN = "human";
    static final int OUTPUT_CAP = 160000;

    static final Object BRIDGE_LOCK = new Object();
    static ProjectConsoleTab current;
    static final StringBuilder outputBuffer =
            new StringBuilder();
    static String sessionProjectPath;
    static long outputSeq;
    static boolean updatingPackages;
    static final List<String> commandHistory =
            new ArrayList<String>();
    // Linha em edicao sobrevive a remontagem da tela.
    static final TerminalLineEditor lineEditor =
            new TerminalLineEditor();

    final LinuxConsoleBridge bridge =
            new LinuxConsoleBridge(this);
    final LinuxConsoleHeader headerSection =
            new LinuxConsoleHeader(this);
    final LinuxConsoleKeys keys =
            new LinuxConsoleKeys(this);
    final LinuxConsoleInput input =
            new LinuxConsoleInput(this);
    final LinuxConsoleActions actions =
            new LinuxConsoleActions(this);

    LinearLayout consoleHeader;
    LinearLayout consoleSetupBox;
    ScrollView consoleSetupScroll;
    LinearLayout consoleTerminalBox;
    LinearLayout consoleFooter;
    LinuxTerminalView linuxTerminal;
    Button ctrlButton;
    Button altButton;
    String consoleSignature = "";
    boolean consolePolling;
    boolean ctrlArmed;
    boolean altArmed;
    int historyIndex = -1;
    String historyDraft = "";
    long measuredRootfsBytes = -1;
    boolean measuringSize;
    boolean hasExitCode;
    long lastAppliedSeq;
    int lastExitCode;

    public ProjectConsoleTab(MainActivity activity) {
        super(activity);
    }

    LinuxConsole linux() {
        return LinuxConsole.get(activity);
    }

    static String fmt(String key, Object... args) {
        String text = I18n.t(key);
        for (int i = 0; i < args.length; i++) {
            text = text.replace("{" + i + "}",
                    String.valueOf(args[i]));
        }
        return text;
    }

    static String humanBytes(long bytes) {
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

    public void renderConsole() {
        synchronized (BRIDGE_LOCK) {
            current = this;
        }
        consoleBox.removeAllViews();
        consoleHeader = UiLayout.column(activity);
        consoleBox.addView(consoleHeader, UiLayout.matchWrap());
        consoleBox.addView(UiLayout.spacer(activity, 10));

        consoleSetupBox = UiLayout.column(activity);
        consoleSetupScroll = UiLayout.scroll(activity,
                consoleSetupBox);
        consoleBox.addView(consoleSetupScroll,
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        0, 1f));

        consoleTerminalBox = UiLayout.column(activity);
        linuxTerminal = new LinuxTerminalView(activity);
        linuxTerminal.setOnClearListener(
                new LinuxTerminalView.ClearListener() {
                    @Override public void onClear(
                            String preservedPrompt) {
                        // Replay guarda so o prompt mantido:
                        // remontar a tela nao perde o path.
                        synchronized (BRIDGE_LOCK) {
                            outputBuffer.setLength(0);
                            if (preservedPrompt != null) {
                                outputBuffer.append(
                                        preservedPrompt);
                            }
                        }
                    }
                });
        // Detalhes/desinstalar no menu de opcoes do
        // proprio componente (tres pontinhos a direita).
        linuxTerminal.setExtraActions(
                new LinuxTerminalView.ExtraActions() {
                    @Override public void onDetails() {
                        headerSection.showConsoleDetails();
                    }
                    @Override public void onUninstall(
                            boolean keepHome) {
                        actions.confirmUninstall(keepHome);
                    }
                });
        linuxTerminal.setSizeListener(
                new LinuxTerminalView.SizeListener() {
                    @Override public void onColumns(
                            int columns) {
                        linux().setPromptColumns(columns);
                    }
                });
        // Toque longo seleciona no proprio componente e
        // as opcoes flutuam sobre a selecao (sem sheet);
        // colar volta pra linha em edicao daqui.
        linuxTerminal.setOnPasteListener(new Runnable() {
            @Override public void run() {
                input.pasteIntoLine();
            }
        });
        linuxTerminal.setInputListener(
                new LinuxTerminalView.InputListener() {
                    @Override public void onCommit(
                            String text) {
                        input.typeIntoLine(text);
                    }
                    @Override public void onComposing(
                            String text) {
                        if (text == null) {
                            lineEditor.finishComposing();
                        } else {
                            lineEditor.setComposing(text);
                        }
                        input.refreshEditLine();
                    }
                    @Override public void onDeleteBefore(
                            int count) {
                        lineEditor.deleteBefore(count);
                        input.refreshEditLine();
                    }
                    @Override public void onDeleteAfter(
                            int count) {
                        lineEditor.deleteAfter(count);
                        input.refreshEditLine();
                    }
                    @Override public boolean onKey(
                            int keyCode, KeyEvent event) {
                        return keys.handleTerminalKey(keyCode, event);
                    }
                });
        consoleTerminalBox.addView(linuxTerminal,
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        0, 1f));
        // Rodape so a barra de teclas: digitar e direto
        // no terminal, sem campo inferior.
        consoleFooter = UiLayout.column(activity);
        consoleFooter.addView(keys.quickKeysBar(),
                UiLayout.matchWrap());
        consoleTerminalBox.addView(
                UiLayout.spacer(activity, 6));
        consoleTerminalBox.addView(consoleFooter,
                UiLayout.matchWrap());
        // Fullscreen leva a mesma barra de teclas; a
        // digitacao segue direto no terminal maximizado.
        linuxTerminal.setFullscreenFooter(
                new LinuxTerminalView.FullscreenFooter() {
                    @Override public View createFooter() {
                        return consoleFooter;
                    }
                    @Override public void footerRemoved(
                            View footer) {
                        if (footer == consoleFooter
                                && consoleTerminalBox != null
                                && footer.getParent() == null) {
                            consoleTerminalBox.addView(footer,
                                    UiLayout.matchWrap());
                        }
                        LinuxSession session =
                                linux().session(HUMAN);
                        if (linuxTerminal != null
                                && session != null
                                && session.isRunning()) {
                            linuxTerminal.focusTerminal();
                        }
                    }
                });
        consoleBox.addView(consoleTerminalBox,
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        0, 1f));

        // Reaplica a saida guardada (troca de idioma/projeto
        // nao perde o terminal; a sessao segue rodando).
        String replay;
        synchronized (BRIDGE_LOCK) {
            replay = outputBuffer.toString();
            lastAppliedSeq = outputSeq;
        }
        if (!replay.isEmpty()) {
            linuxTerminal.setOutputText(replay);
        }
        consoleSignature = "";
        refreshConsole();
    }

    public void onConsoleShown() {
        synchronized (BRIDGE_LOCK) {
            current = this;
        }
        if (linuxTerminal != null) {
            linuxTerminal.flushOutput();
        }
        consoleSignature = "";
        refreshConsole();
        startConsolePoll();
    }

    private final Runnable consolePoll = new Runnable() {
        @Override public void run() {
            if (!consolePolling || tab != TAB_CONSOLE
                    || !rootView.isAttachedToWindow()
                    || rootView.getVisibility() != View.VISIBLE) {
                consolePolling = false;
                return;
            }
            refreshConsole();
            if (consolePolling) {
                rootView.postDelayed(this, 1500);
            }
        }
    };

    private void startConsolePoll() {
        if (consolePolling) return;
        consolePolling = true;
        rootView.postDelayed(consolePoll, 1500);
    }

    public void refreshConsole() {
        if (project == null || consoleHeader == null) return;
        LinuxConsole.Status status = linux().status();
        LinuxSession session = linux().session(HUMAN);
        boolean running = session != null && session.isRunning();
        boolean installing = status.state
                == LinuxInstaller.State.INSTALLING;
        String signature = status.state + "|" + status.installed
                + "|" + status.ready + "|" + running + "|"
                + status.runningSessions + "|"
                + status.lastError + "|" + status.missingPiece
                + "|" + project.dir.getAbsolutePath() + "|"
                + sessionProjectPath + "|"
                + measuredRootfsBytes + "|"
                + (status.freeBytes / 1048576L) + "|"
                + status.downloadBytes + "|" + updatingPackages
                + "|" + status.packageListsReady
                + "|" + hasExitCode
                + "|" + lastExitCode;
        if (signature.equals(consoleSignature)) {
            return;
        }
        consoleSignature = signature;

        // Console nao iniciado: o componente do terminal
        // nao aparece. So depois de Iniciar ele surge pra
        // interagir; Parar (ou a sessao encerrar) esconde
        // de novo, inclusive saindo do fullscreen.
        if (!running && linuxTerminal != null) {
            linuxTerminal.setInputEnabled(false);
            if (linuxTerminal.isFullscreen()) {
                linuxTerminal.closeFullscreen();
            }
            linuxTerminal.hideKeyboard();
        }
        consoleSetupScroll.setVisibility(status.installed
                ? View.GONE : View.VISIBLE);
        consoleTerminalBox.setVisibility(
                status.installed && running
                        ? View.VISIBLE : View.GONE);
        input.refreshEditLine();
        headerSection.renderConsoleHeader(status, running, installing);
        if (!status.installed) {
            headerSection.renderSetupBox(status);
        }
        if (status.installed && measuredRootfsBytes < 0
                && !measuringSize) {
            headerSection.measureInstalledSize();
        }
    }

}
