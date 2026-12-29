package com.opus.ide.screens.project;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;

import com.opus.engine.linux.LinuxSession;
import com.opus.ui.core.I18n;

/**
 * Entrada do Console: linha em edicao da UI (quem edita e
 * a UI, nao o readline), envio, historico, colar e
 * modificadores. A linha confirmada e o registro unico do
 * comando na saida.
 */
final class LinuxConsoleInput {

    private final ProjectConsoleTab owner;

    LinuxConsoleInput(ProjectConsoleTab owner) {
        this.owner = owner;
    }

    /** Redesenha a linha em edicao no terminal. */
    void refreshEditLine() {
        if (owner.linuxTerminal == null) return;
        LinuxSession session = owner.linux().session(ProjectConsoleTab.HUMAN);
        boolean running = session != null
                && session.isRunning();
        owner.linuxTerminal.setInputEnabled(running);
        owner.linuxTerminal.setEditLine(ProjectConsoleTab.lineEditor.text(),
                ProjectConsoleTab.lineEditor.cursor(), running);
    }

    LinuxSession runningSessionOrNotice() {
        LinuxSession session = owner.linux().session(ProjectConsoleTab.HUMAN);
        if (session == null || !session.isRunning()) {
            owner.activity.notice(I18n.t("s_linux_not_running"));
            owner.consoleSignature = "";
            owner.refreshConsole();
            return null;
        }
        return session;
    }

    void sendInputLine() {
        LinuxSession session = runningSessionOrNotice();
        if (session == null) return;
        ProjectConsoleTab.lineEditor.finishComposing();
        String line = ProjectConsoleTab.lineEditor.text();
        // Eco ANTES de enviar: a linha confirmada entra na
        // saida antes de qualquer resposta do comando.
        // Eco depois do envio corria com as threads
        // leitoras e a saida/prompt seguinte podia pousar
        // antes do comando na tela (embaralhava).
        owner.bridge.appendOutput(line + "\n");
        try {
            session.sendLine(line);
        } catch (Exception e) {
            owner.activity.notice(owner.fmt("s_linux_send_failed",
                    String.valueOf(e.getMessage())));
            return;
        }
        if (!line.trim().isEmpty()
                && (ProjectConsoleTab.commandHistory.isEmpty()
                        || !ProjectConsoleTab.commandHistory.get(
                                ProjectConsoleTab.commandHistory.size() - 1)
                                .equals(line))) {
            ProjectConsoleTab.commandHistory.add(line);
            while (ProjectConsoleTab.commandHistory.size() > 100) {
                ProjectConsoleTab.commandHistory.remove(0);
            }
        }
        owner.historyIndex = -1;
        owner.historyDraft = "";
        ProjectConsoleTab.lineEditor.clear();
        refreshEditLine();
    }

    /**
     * ESC/TAB agem na linha em edicao, nao como byte cru:
     * a linha mora na UI e ainda nao foi pro bash, entao
     * o byte solto envenenava o proximo comando (ESC
     * comia a primeira letra / virava comando nao
     * encontrado; provado no rootfs real). ESC cancela
     * a linha e os modificadores; TAB completa pelo
     * historico quando da, senao insere tabulacao
     * (indentacao em REPL/heredoc).
     */
    void escapeKey() {
        owner.ctrlArmed = false;
        owner.altArmed = false;
        owner.keys.refreshModifierButtons();
        ProjectConsoleTab.lineEditor.clear();
        owner.historyIndex = -1;
        owner.historyDraft = "";
        refreshEditLine();
    }

    void tabKey() {
        String line = ProjectConsoleTab.lineEditor.text();
        if (!line.isEmpty()
                && !Character.isWhitespace(
                        line.charAt(line.length() - 1))) {
            for (int i = ProjectConsoleTab.commandHistory.size() - 1;
                    i >= 0; i--) {
                String candidate = ProjectConsoleTab.commandHistory.get(i);
                if (candidate.length() > line.length()
                        && candidate.startsWith(line)) {
                    ProjectConsoleTab.lineEditor.clear();
                    ProjectConsoleTab.lineEditor.commit(candidate);
                    refreshEditLine();
                    return;
                }
            }
        }
        typeIntoLine("\t");
    }

    void sendBytes(byte[] data) {
        LinuxSession session = runningSessionOrNotice();
        if (session == null) return;
        try {
            session.sendBytes(data);
        } catch (Exception e) {
            owner.activity.notice(owner.fmt("s_linux_send_failed",
                    String.valueOf(e.getMessage())));
        }
    }

    void sendModified(char typed) {
        boolean ctrl = owner.ctrlArmed;
        owner.ctrlArmed = false;
        owner.altArmed = false;
        owner.keys.refreshModifierButtons();
        if (ctrl) {
            char upper = Character.toUpperCase(typed);
            if (upper == 'C') {
                owner.actions.interruptSession();
                return;
            }
            if (upper == 'D') {
                eofKey();
                return;
            }
            int code = upper >= '@' && upper <= '_'
                    ? upper - '@' : typed;
            sendBytes(new byte[] {(byte) code});
        } else {
            sendBytes(new byte[] {27, (byte) typed});
        }
    }

    /**
     * Ctrl+D: com linha em edicao apaga o caractere do
     * cursor; com linha vazia e EOF no prompt (sai do
     * bash aninhado ou encerra a sessao). Programa rodando
     * nao recebe byte cru nem "exit" digitado: sem PTY
     * nao ha EOF pra ele, o caminho e Ctrl+C.
     */
    private void eofKey() {
        if (!ProjectConsoleTab.lineEditor.isEmpty()) {
            ProjectConsoleTab.lineEditor.deleteAfter(1);
            refreshEditLine();
            return;
        }
        LinuxSession session = runningSessionOrNotice();
        if (session == null) return;
        if (!session.sendEof()) {
            owner.activity.notice(
                    I18n.t("s_linux_eof_program"));
        }
    }

    /** Texto digitado/colado entra na linha do terminal.
     *  Quebra de linha envia (colar varias linhas roda
     *  uma a uma, resto fica em edicao). */
    void typeIntoLine(String text) {
        if (text == null || text.isEmpty()) return;
        if (owner.ctrlArmed || owner.altArmed) {
            if (text.length() == 1) {
                sendModified(text.charAt(0));
            }
            return;
        }
        String normalized = text.replace("\r\n", "\n")
                .replace('\r', '\n');
        int from = 0;
        while (true) {
            int nl = normalized.indexOf('\n', from);
            if (nl < 0) {
                ProjectConsoleTab.lineEditor.commit(normalized.substring(from));
                break;
            }
            ProjectConsoleTab.lineEditor.commit(normalized.substring(from, nl));
            sendInputLine();
            from = nl + 1;
            if (from > normalized.length()) break;
            if (from == normalized.length()) break;
        }
        refreshEditLine();
    }

    void pasteIntoLine() {
        try {
            ClipboardManager clipboard = (ClipboardManager)
                    owner.activity.getSystemService(
                            Context.CLIPBOARD_SERVICE);
            if (clipboard == null
                    || !clipboard.hasPrimaryClip()) {
                return;
            }
            ClipData clip = clipboard.getPrimaryClip();
            if (clip == null || clip.getItemCount() == 0) return;
            CharSequence text = clip.getItemAt(0)
                    .coerceToText(owner.activity);
            if (text != null) {
                typeIntoLine(text.toString());
                if (owner.linuxTerminal != null) {
                    owner.linuxTerminal.focusTerminal();
                }
            }
        } catch (Throwable ignored) {}
    }

    void historyMove(int delta) {
        if (ProjectConsoleTab.commandHistory.isEmpty()) return;
        if (owner.historyIndex < 0) {
            if (delta > 0) return;
            owner.historyDraft = ProjectConsoleTab.lineEditor.text();
            owner.historyIndex = ProjectConsoleTab.commandHistory.size() - 1;
        } else {
            owner.historyIndex += delta;
            if (owner.historyIndex >= ProjectConsoleTab.commandHistory.size()) {
                owner.historyIndex = -1;
                setLineText(owner.historyDraft);
                return;
            }
            if (owner.historyIndex < 0) owner.historyIndex = 0;
        }
        setLineText(ProjectConsoleTab.commandHistory.get(owner.historyIndex));
    }

    void setLineText(String text) {
        ProjectConsoleTab.lineEditor.setText(text);
        refreshEditLine();
    }

    void moveLineCursor(int delta) {
        ProjectConsoleTab.lineEditor.moveCursor(delta);
        refreshEditLine();
    }
}
