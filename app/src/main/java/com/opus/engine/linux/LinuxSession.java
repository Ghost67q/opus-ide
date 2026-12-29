package com.opus.engine.linux;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import com.opus.engine.process.ExecEnvironment;
import com.opus.engine.process.ExternalProcess;

/**
 * Sessao persistente: um bash interativo do guest por
 * sessao, stdin/stdout/stderr separados com threads
 * leitoras. Sessoes sao independentes (humano x agente)
 * sobre o mesmo runtime/rootfs: cada uma e um processo
 * proot proprio, encerrar uma nao toca a outra.
 *
 * Saida combinada num pipe so (stderr redirecionado pro
 * stdout, como num terminal de verdade): com pipes
 * separados o prompt (stderr) ultrapassava a saida do
 * comando (stdout) e a tela embaralhava -- prompt colado
 * antes do resultado, eco fora de ordem. O listener
 * recebe tudo como STDOUT, na ordem escrita.
 *
 * PTY: nao ha pseudo-terminal aqui, e nao e fingimento.
 * Em Java puro no Android nao da pra alocar um com
 * seguranca: android.system.Os tem open() mas nao tem
 * ptsname/grantpt/unlockpt/ioctl, e a camada de processo
 * so liga pipes/arquivo/INHERIT nos stdio do filho, nunca um
 * fd de slave de PTY. Reflexao em libcore escondido e
 * bloqueada/instavel entre versoes. Entao: pipes.
 * Consequencia honesta: REPL linha a linha funciona
 * (bash, python3, node leem linha e respondem), mas app
 * fullscreen (vim, htop, less interativo) nao tem terminal
 * de verdade; Ctrl-C como byte nao vira SIGINT no job em
 * primeiro plano (use interrupt(), que manda o sinal ao
 * processo); resize nao e evento de terminal (COLUMNS/
 * LINES no start, stty manual no prompt via applyResize()).
 */
public final class LinuxSession {

    public static final int STDOUT = 1;
    public static final int STDERR = 2;

    public static final int KEY_CTRL_C = 3;
    public static final int KEY_CTRL_D = 4;
    public static final int KEY_CTRL_Z = 26;
    public static final int KEY_TAB = 9;
    public static final int KEY_ENTER = 10;
    public static final int KEY_ESC = 27;

    public enum State {
        NEW, RUNNING, EXITED, CLOSED
    }

    public interface Listener {
        /** data e copia propria do trecho, pode reter. */
        /** stream e sempre STDOUT (saida combinada). */
        void onOutput(LinuxSession session, int stream,
                byte[] data, int length);
        void onExit(LinuxSession session, int exitCode);
    }

    private final String id;
    private final LinuxRuntime runtime;
    private final File projectDir;
    private final String guestCwd;
    private volatile int columns;
    private volatile int rows;
    private volatile State state = State.NEW;
    private volatile int exitCode = -1;
    private Process process;
    private OutputStream stdin;
    private Listener listener;

    public LinuxSession(String id, LinuxRuntime runtime,
            File projectDir, String guestCwd) {
        this.id = id;
        this.runtime = runtime;
        this.projectDir = projectDir;
        this.guestCwd = guestCwd;
        this.columns = 80;
        this.rows = 24;
    }

    /** Sempre false nesta etapa: pipes, nao PTY (ver classe). */
    public static boolean isPtySupported() {
        return false;
    }

    public String id() { return id; }
    public State state() { return state; }
    public int exitCode() { return exitCode; }
    public boolean isRunning() { return state == State.RUNNING; }
    public int columns() { return columns; }
    public int rows() { return rows; }

    public synchronized void start(Listener listener)
            throws IOException {
        if (state == State.RUNNING) return;
        runtime.requireReady();
        this.listener = listener;
        List<String> command = runtime.buildInteractiveCommand(
                projectDir, guestCwd);
        File hostCwd = projectDir != null && projectDir.isDirectory()
                ? projectDir : runtime.paths().home;
        hostCwd.mkdirs();
        // Guest isolado: ambiente limpo (create) so com o
        // env guest do runtime, nada do host entra. Comando
        // e o proot ja montado; camada central so lanca e
        // nomeia falha de lancamento (IOException segue).
        ExecEnvironment env = ExecEnvironment.create();
        for (Map.Entry<String, String> e
                : runtime.environment(columns, rows).entrySet()) {
            env.env(e.getKey(), e.getValue());
        }
        process = ExternalProcess.builder()
                .program(command.get(0))
                .args(command.subList(1, command.size()))
                .environment(env)
                .cwd(hostCwd)
                .redirectErrorStream(true)
                .start();
        stdin = new BufferedOutputStream(process.getOutputStream());
        state = State.RUNNING;
        startReader(process.getInputStream());
        Thread waiter = new Thread(new Runnable() {
            @Override public void run() {
                int code = -1;
                try {
                    code = process.waitFor();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                exitCode = code;
                if (state == State.RUNNING) state = State.EXITED;
                Listener current = listener;
                if (current != null) {
                    try {
                        current.onExit(LinuxSession.this, code);
                    } catch (Throwable ignored) {}
                }
            }
        }, "linux-session-" + id + "-wait");
        waiter.setDaemon(true);
        waiter.start();
    }


    private void startReader(final InputStream in) {
        Thread reader = new Thread(new Runnable() {
            @Override public void run() {
                byte[] buffer = new byte[8192];
                LinuxNoiseFilter noise = new LinuxNoiseFilter();
                try {
                    int read;
                    while ((read = in.read(buffer)) > 0) {
                        deliver(noise.feed(buffer, read));
                    }
                } catch (IOException ignored) {
                    // Processo morreu: o waiter avisa o exit.
                } finally {
                    deliver(noise.flush());
                    try { in.close(); } catch (IOException ignored) {}
                }
            }

            private void deliver(byte[] copy) {
                Listener current = listener;
                if (current == null || copy.length == 0) return;
                try {
                    current.onOutput(LinuxSession.this, STDOUT,
                            copy, copy.length);
                } catch (Throwable ignored) {}
            }
        }, "linux-session-" + id + "-out");
        reader.setDaemon(true);
        reader.start();
    }

    public void send(String text) throws IOException {
        if (text == null) return;
        sendBytes(text.getBytes("UTF-8"));
    }

    public void sendLine(String line) throws IOException {
        send(line == null ? "\n" : line + "\n");
    }

    public synchronized void sendBytes(byte[] data)
            throws IOException {
        if (state != State.RUNNING || stdin == null) {
            throw new IOException("sessao Linux nao esta rodando");
        }
        stdin.write(data);
        stdin.flush();
    }

    public void sendKey(int key) throws IOException {
        sendBytes(new byte[] {(byte) key});
    }

    /**
     * SIGINT de verdade na arvore guest (ver
     * LinuxGuestTree): sem PTY o byte Ctrl-C sozinho nao
     * interrompe o job e sinal no proot nao chega nele.
     * Se a arvore nao for visivel, tenta o proot e por
     * ultimo o byte.
     */
    public void interrupt() {
        if (process == null || state != State.RUNNING) return;
        if (LinuxGuestTree.signalDescendants(process, 2)) {
            return;
        }
        if (LinuxGuestTree.signalProcess(process, 2)) return;
        try {
            sendKey(KEY_CTRL_C);
        } catch (IOException ignored) {}
    }

    /**
     * EOF (Ctrl+D) no prompt: com so shells na arvore,
     * "exit" sai do shell aninhado (ou encerra a sessao);
     * com programa rodando nao ha EOF de verdade sem
     * fechar o stdin da sessao, entao retorna false e
     * nada e enviado (byte cru envenenaria a proxima
     * linha do programa).
     */
    public boolean sendEof() {
        if (process == null || state != State.RUNNING) {
            return false;
        }
        if (!LinuxGuestTree.onlyShells(process)) return false;
        try {
            sendLine("exit");
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * Registra o tamanho. Sem PTY nao ha SIGWINCH: vale no
     * proximo start (COLUMNS/LINES) ou via applyResize()
     * com o bash parado no prompt.
     */
    public void resize(int columns, int rows) {
        if (columns > 0) this.columns = columns;
        if (rows > 0) this.rows = rows;
    }

    /** stty no prompt (nunca com programa rodando). */
    public void applyResize() throws IOException {
        sendLine("stty cols " + columns + " rows " + rows
                + " 2>/dev/null");
    }

    /**
     * Encerra: fecha stdin, TERM no proot (que com
     * --kill-on-exit derruba a arvore guest) e KILL depois
     * da graca. Bloqueante ate graceMs + margem.
     */
    public void close(long graceMs) {
        Process current;
        synchronized (this) {
            if (state == State.CLOSED) return;
            state = State.CLOSED;
            current = process;
            if (stdin != null) {
                try { stdin.close(); } catch (IOException ignored) {}
                stdin = null;
            }
        }
        if (current == null) return;
        current.destroy();
        try {
            if (!current.waitFor(Math.max(0, graceMs),
                    TimeUnit.MILLISECONDS)) {
                current.destroyForcibly();
                current.waitFor(2000, TimeUnit.MILLISECONDS);
            }
            exitCode = current.exitValue();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            current.destroyForcibly();
        } catch (IllegalThreadStateException ignored) {}
    }

    public void close() {
        close(1500);
    }

    /** Espera o fim natural; retorna exit code ou -1. */
    public int waitFor(long timeoutMs) throws InterruptedException {
        if (process == null) return exitCode;
        if (timeoutMs <= 0) {
            process.waitFor();
        } else {
            process.waitFor(timeoutMs, TimeUnit.MILLISECONDS);
        }
        return exitCode;
    }
}
