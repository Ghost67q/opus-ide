package com.opus.engine.linux;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import com.opus.engine.process.ExecEnvironment;
import com.opus.engine.process.ExternalProcess;

/**
 * Comando unico pra agentes: processo proprio (nunca a
 * sessao do humano), cwd guest, timeout, captura separada
 * de stdout/stderr com teto, exit code e cancelamento.
 * Nao toca no console atual nem nas sessoes persistentes.
 */
public final class LinuxExecutor {

    /** Teto de captura por fluxo; o resto e drenado e marcado. */
    public static final int MAX_CAPTURE_BYTES = 1024 * 1024;
    public static final long DEFAULT_TIMEOUT_MS = 120000L;

    public static final class Result {
        public final String stdout;
        public final String stderr;
        public final int exitCode;
        public final boolean timedOut;
        public final boolean cancelled;
        public final boolean stdoutTruncated;
        public final boolean stderrTruncated;
        public final long durationMs;

        Result(String stdout, String stderr, int exitCode,
                boolean timedOut, boolean cancelled,
                boolean stdoutTruncated, boolean stderrTruncated,
                long durationMs) {
            this.stdout = stdout;
            this.stderr = stderr;
            this.exitCode = exitCode;
            this.timedOut = timedOut;
            this.cancelled = cancelled;
            this.stdoutTruncated = stdoutTruncated;
            this.stderrTruncated = stderrTruncated;
            this.durationMs = durationMs;
        }
    }

    /** Execucao em andamento: cancelar e esperar o resultado. */
    public static final class Execution {
        private final Capture stdout = new Capture();
        private final Capture stderr = new Capture();
        private volatile Process process;
        private volatile boolean cancelRequested;
        private volatile boolean timedOut;
        private volatile Result result;
        private Thread waiter;

        public boolean isDone() {
            return result != null;
        }

        public void cancel() {
            cancelRequested = true;
            Process current = process;
            if (current != null) current.destroy();
        }

        public Result await() throws InterruptedException {
            Thread thread = waiter;
            if (thread != null) thread.join();
            return result;
        }
    }

    private static final class Capture {
        final ByteArrayOutputStream data =
                new ByteArrayOutputStream();
        volatile boolean truncated;
        Thread thread;
    }

    private final LinuxRuntime runtime;

    public LinuxExecutor(LinuxRuntime runtime) {
        this.runtime = runtime;
    }

    public Result exec(File projectDir, String guestCwd,
            String shellCommand, long timeoutMs)
            throws IOException, InterruptedException {
        return execAsync(projectDir, guestCwd, shellCommand,
                timeoutMs).await();
    }

    public Result exec(File projectDir, String shellCommand)
            throws IOException, InterruptedException {
        return exec(projectDir, null, shellCommand,
                DEFAULT_TIMEOUT_MS);
    }

    public Execution execAsync(File projectDir, String guestCwd,
            String shellCommand, long timeoutMs)
            throws IOException {
        List<String> command = runtime.buildShellCommand(
                projectDir, guestCwd, shellCommand, false);
        return start(projectDir, command, timeoutMs);
    }

    public Execution execArgvAsync(File projectDir,
            String guestCwd, List<String> guestArgv,
            long timeoutMs) throws IOException {
        List<String> command = runtime.buildCommand(
                projectDir, guestCwd, guestArgv);
        return start(projectDir, command, timeoutMs);
    }

    private Execution start(File projectDir,
            List<String> command, final long timeoutMs)
            throws IOException {
        runtime.requireReady();
        final Execution execution = new Execution();
        File hostCwd = projectDir != null && projectDir.isDirectory()
                ? projectDir : runtime.paths().home;
        hostCwd.mkdirs();
        // Guest isolado: ambiente limpo (create) so com o
        // env guest do runtime, nada do host entra. Comando
        // e o proot ja montado; camada central so lanca e
        // nomeia falha de lancamento. Timeout/cancelamento/
        // captura separada seguem daqui (start, nao run).
        ExecEnvironment env = ExecEnvironment.create();
        for (Map.Entry<String, String> e
                : runtime.environment(0, 0).entrySet()) {
            env.env(e.getKey(), e.getValue());
        }
        env.env("DEBIAN_FRONTEND", "noninteractive");
        final long startedAt = System.currentTimeMillis();
        execution.process = ExternalProcess.builder()
                .program(command.get(0))
                .args(command.subList(1, command.size()))
                .environment(env)
                .cwd(hostCwd)
                .redirectErrorStream(false)
                .start();
        // Comando unico nao recebe entrada: stdin fechado
        // pra programa que le dele nao travar ate o timeout.
        try {
            execution.process.getOutputStream().close();
        } catch (IOException ignored) {}
        execution.stdout.thread = startCapture(
                execution.process.getInputStream(),
                execution.stdout);
        execution.stderr.thread = startCapture(
                execution.process.getErrorStream(),
                execution.stderr);
        execution.waiter = new Thread(new Runnable() {
            @Override public void run() {
                int exitCode = -1;
                try {
                    if (timeoutMs > 0) {
                        boolean finished = execution.process
                                .waitFor(timeoutMs,
                                        TimeUnit.MILLISECONDS);
                        if (!finished) {
                            execution.timedOut = true;
                            execution.process.destroy();
                            if (!execution.process.waitFor(1500,
                                    TimeUnit.MILLISECONDS)) {
                                execution.process.destroyForcibly();
                                execution.process.waitFor(2000,
                                        TimeUnit.MILLISECONDS);
                            }
                        }
                    } else {
                        execution.process.waitFor();
                    }
                    try {
                        exitCode = execution.process.exitValue();
                    } catch (IllegalThreadStateException e) {
                        exitCode = -1;
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    execution.process.destroyForcibly();
                }
                joinQuietly(execution.stdout.thread);
                joinQuietly(execution.stderr.thread);
                execution.result = new Result(
                        utf8(execution.stdout),
                        utf8(execution.stderr),
                        exitCode,
                        execution.timedOut,
                        execution.cancelRequested,
                        execution.stdout.truncated,
                        execution.stderr.truncated,
                        System.currentTimeMillis() - startedAt);
            }
        }, "linux-exec-wait");
        execution.waiter.setDaemon(true);
        execution.waiter.start();
        return execution;
    }

    private static Thread startCapture(final InputStream in,
            final Capture capture) {
        Thread thread = new Thread(new Runnable() {
            @Override public void run() {
                byte[] buffer = new byte[8192];
                try {
                    int read;
                    while ((read = in.read(buffer)) > 0) {
                        synchronized (capture.data) {
                            int room = MAX_CAPTURE_BYTES
                                    - capture.data.size();
                            if (room >= read) {
                                capture.data.write(buffer, 0, read);
                            } else {
                                if (room > 0) {
                                    capture.data.write(
                                            buffer, 0, room);
                                }
                                capture.truncated = true;
                            }
                        }
                    }
                } catch (IOException ignored) {
                } finally {
                    try { in.close(); } catch (IOException ignored) {}
                }
            }
        }, "linux-exec-capture");
        thread.setDaemon(true);
        thread.start();
        return thread;
    }

    private static String utf8(Capture capture) {
        try {
            synchronized (capture.data) {
                return capture.data.toString("UTF-8");
            }
        } catch (java.io.UnsupportedEncodingException e) {
            return capture.data.toString();
        }
    }

    private static void joinQuietly(Thread thread) {
        if (thread == null) return;
        try {
            thread.join(2000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
