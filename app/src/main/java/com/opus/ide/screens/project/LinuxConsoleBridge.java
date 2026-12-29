package com.opus.ide.screens.project;

import com.opus.engine.linux.LinuxSession;

import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.Charset;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;

/**
 * Ponte sessao humana -> tela atual: a sessao e o buffer
 * de saida sobrevivem a remontagem da tela (troca de
 * idioma/projeto), o listener aponta pra ponte e a tela
 * nova reaplica o replay sem duplicar chunk.
 */
final class LinuxConsoleBridge {

    private final ProjectConsoleTab owner;
    private byte[] utf8Leftover = new byte[0];

    LinuxConsoleBridge(ProjectConsoleTab owner) {
        this.owner = owner;
    }

    void resetUtf8() {
        utf8Leftover = new byte[0];
    }

    static final LinuxSession.Listener SESSION_LISTENER =
            new LinuxSession.Listener() {
                @Override public void onOutput(
                        LinuxSession session, int stream,
                        byte[] data, int length) {
                    ProjectConsoleTab tab;
                    synchronized (ProjectConsoleTab.BRIDGE_LOCK) {
                        tab = ProjectConsoleTab.current;
                    }
                    if (tab != null) {
                        tab.bridge.onSessionBytes(data, length);
                    } else {
                        appendOutput(new String(data, 0, length,
                                Charset.forName("UTF-8")));
                    }
                }

                @Override public void onExit(
                        LinuxSession session, int exitCode) {
                    ProjectConsoleTab tab;
                    synchronized (ProjectConsoleTab.BRIDGE_LOCK) {
                        tab = ProjectConsoleTab.current;
                    }
                    if (tab != null) {
                        tab.bridge.onSessionExit(exitCode);
                    }
                }
            };

    /** Guarda no buffer e entrega pra tela atual, se houver. */
    static void appendOutput(String text) {
        if (text == null || text.isEmpty()) return;
        ProjectConsoleTab tab;
        final long seq;
        synchronized (ProjectConsoleTab.BRIDGE_LOCK) {
            seq = ++ProjectConsoleTab.outputSeq;
            ProjectConsoleTab.outputBuffer.append(text);
            if (ProjectConsoleTab.outputBuffer.length() > ProjectConsoleTab.OUTPUT_CAP) {
                int cut = ProjectConsoleTab.outputBuffer.length() - ProjectConsoleTab.OUTPUT_CAP;
                int newline = ProjectConsoleTab.outputBuffer.indexOf("\n", cut);
                ProjectConsoleTab.outputBuffer.delete(0,
                        newline >= 0 ? newline + 1 : cut);
            }
            tab = ProjectConsoleTab.current;
        }
        if (tab != null && tab.linuxTerminal != null) {
            final ProjectConsoleTab target = tab;
            final String chunk = text;
            target.activity.postUi(new Runnable() {
                @Override public void run() {
                    // Chunk ja dentro do replay da tela nova
                    // nao entra duas vezes.
                    if (target.linuxTerminal != null
                            && seq > target.lastAppliedSeq) {
                        target.lastAppliedSeq = seq;
                        target.linuxTerminal.appendOutput(chunk);
                    }
                }
            });
        }
    }

    void onSessionBytes(byte[] data, int length) {
        // UTF-8 incremental: sequencia partida entre chunks
        // fica guardada pro proximo, nunca vira caractere
        // quebrado no meio da palavra.
        byte[] joined = new byte[utf8Leftover.length + length];
        System.arraycopy(utf8Leftover, 0, joined, 0,
                utf8Leftover.length);
        System.arraycopy(data, 0, joined,
                utf8Leftover.length, length);
        CharsetDecoder decoder = Charset.forName("UTF-8")
                .newDecoder()
                .onMalformedInput(CodingErrorAction.REPLACE)
                .onUnmappableCharacter(
                        CodingErrorAction.REPLACE);
        ByteBuffer in = ByteBuffer.wrap(joined);
        CharBuffer out = CharBuffer.allocate(
                Math.max(16, joined.length * 2));
        decoder.decode(in, out, false);
        utf8Leftover = new byte[in.remaining()];
        in.get(utf8Leftover);
        out.flip();
        appendOutput(out.toString());
    }

    void onSessionExit(final int exitCode) {
        appendOutput("\n\u001B[2m["
                + owner.fmt("s_linux_session_exited", exitCode)
                + "]\u001B[0m\n");
        owner.activity.postUi(new Runnable() {
            @Override public void run() {
                owner.hasExitCode = true;
                owner.lastExitCode = exitCode;
                owner.consoleSignature = "";
                owner.refreshConsole();
            }
        });
    }


}
