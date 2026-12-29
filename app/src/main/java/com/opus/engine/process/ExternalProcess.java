package com.opus.engine.process;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/**
 * Execucao de processo externo sem shell: programa
 * resolvido pelo PATH do ambiente, comando envelopado
 * (linker64/interpretador) e ambiente aplicado. run()
 * coleta a saida, respeita timeout matando a arvore de
 * filhos (via /proc quando possivel) e devolve diagnostico
 * nomeado em falha. start() devolve o Process cru pra quem
 * controla o ciclo (daemon, streaming).
 */
public final class ExternalProcess {

    private static final int OUTPUT_CAP = 2000000;

    private final String program;
    private final List<String> args;
    private final ExecEnvironment environment;
    private final File cwd;
    private final long timeoutMs;
    private final boolean redirectErrorStream;

    private ExternalProcess(Builder builder) {
        program = builder.program;
        args = new ArrayList<String>(builder.args);
        environment = builder.environment;
        cwd = builder.cwd;
        timeoutMs = builder.timeoutMs;
        redirectErrorStream = builder.redirectErrorStream;
    }

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {
        private String program;
        private final List<String> args = new ArrayList<String>();
        private ExecEnvironment environment;
        private File cwd;
        private long timeoutMs;
        private boolean redirectErrorStream = true;

        public Builder program(String value) {
            program = value;
            return this;
        }

        public Builder args(List<String> values) {
            args.clear();
            if (values != null) args.addAll(values);
            return this;
        }

        public Builder arg(String value) {
            if (value != null) args.add(value);
            return this;
        }

        public Builder environment(ExecEnvironment value) {
            environment = value;
            return this;
        }

        public Builder cwd(File value) {
            cwd = value;
            return this;
        }

        /** 0 = sem limite. */
        public Builder timeoutMs(long value) {
            timeoutMs = value;
            return this;
        }

        public Builder redirectErrorStream(boolean value) {
            redirectErrorStream = value;
            return this;
        }

        public ExternalProcess build() {
            return new ExternalProcess(this);
        }

        public Process start() throws IOException {
            return build().start();
        }

        public Result run() {
            return build().run();
        }
    }

    public static final class Result {
        private final int exitCode;
        private final String output;
        private final boolean timedOut;
        private final String diagnostic;
        private final ExecDiagnostic.Cause cause;

        Result(int exitCode, String output, boolean timedOut,
                String diagnostic, ExecDiagnostic.Cause cause) {
            this.exitCode = exitCode;
            this.output = output == null ? "" : output;
            this.timedOut = timedOut;
            this.diagnostic = diagnostic;
            this.cause = cause;
        }

        /** -1 quando nao chegou a sair (timeout/start). */
        public int exitCode() {
            return exitCode;
        }

        public String output() {
            return output;
        }

        public boolean timedOut() {
            return timedOut;
        }

        /** Texto nomeado da falha; null em sucesso. */
        public String diagnostic() {
            return diagnostic;
        }

        public ExecDiagnostic.Cause cause() {
            return cause;
        }

        public boolean success() {
            return exitCode == 0 && !timedOut;
        }
    }

    /** Comando final envelopado (pra log/teste). */
    public List<String> command() {
        ResolvedExecutable resolved = ExecutableResolver
                .resolve(program, environment, cwd);
        File file = resolved.file() != null ? resolved.file()
                : new File(program == null ? "" : program);
        return ProcessCommand.wrap(file, args, environment,
                cwd);
    }

    public Process start() throws IOException {
        ResolvedExecutable resolved = ExecutableResolver
                .resolve(program, environment, cwd);
        if (!resolved.exists()) {
            throw new IOException(ExecDiagnostic.diagnose(
                    program, environment, cwd));
        }
        ProcessBuilder builder = new ProcessBuilder(
                ProcessCommand.wrap(resolved.file(), args,
                        environment, cwd));
        if (cwd != null) builder.directory(cwd);
        builder.redirectErrorStream(redirectErrorStream);
        if (environment != null) {
            environment.applyTo(builder);
            if (resolved.elfMachine() == 62
                    && environment.qemuX86Configured()
                    && environment.guestConfigured()) {
                ProcessCommand.applyQemuGuestEnvironment(
                        environment, builder.environment());
            } else if (resolved.foreignElf()) {
                ProcessCommand.applyGuestEnvironment(
                        environment, builder.environment());
            }
        }
        try {
            return builder.start();
        } catch (IOException e) {
            throw new IOException(ExecDiagnostic.diagnose(
                    program, environment, cwd, e), e);
        }
    }

    /** Roda ate sair/timeout; falha de start vira Result. */
    public Result run() {
        Process process;
        try {
            process = start();
        } catch (IOException e) {
            ExecDiagnostic.Cause cause = ExecDiagnostic.cause(
                    program, environment, cwd, e.getCause());
            return new Result(-1, "", false, e.getMessage(),
                    cause);
        }
        try {
            process.getOutputStream().close();
        } catch (Throwable ignored) {}
        StringBuilder output = new StringBuilder();
        Thread stdout = drain(process.getInputStream(), output);
        Thread stderr = redirectErrorStream ? null
                : drain(process.getErrorStream(), output);
        long deadline = timeoutMs > 0
                ? System.currentTimeMillis() + timeoutMs : 0;
        int exit = -1;
        boolean timedOut = false;
        while (true) {
            try {
                exit = process.exitValue();
                break;
            } catch (IllegalThreadStateException alive) {
                if (deadline > 0
                        && System.currentTimeMillis() >= deadline) {
                    timedOut = true;
                    killTree(process);
                    break;
                }
                try {
                    Thread.sleep(20);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    killTree(process);
                    break;
                }
            }
        }
        joinQuietly(stdout);
        joinQuietly(stderr);
        String text;
        synchronized (output) {
            text = output.toString();
        }
        if (timedOut) {
            return new Result(-1, text, true,
                    ExecDiagnostic.text(program,
                            ExecDiagnostic.Cause.TIMEOUT, null),
                    ExecDiagnostic.Cause.TIMEOUT);
        }
        if (exit != 0) {
            ExecDiagnostic.Cause cause = ExecDiagnostic.cause(
                    program, environment, cwd, exit, text);
            return new Result(exit, text, false,
                    ExecDiagnostic.diagnose(program, environment,
                            cwd, exit, text),
                    cause);
        }
        return new Result(exit, text, false, null, null);
    }

    private Thread drain(final InputStream stream,
            final StringBuilder output) {
        Thread thread = new Thread(new Runnable() {
            @Override public void run() {
                BufferedReader reader = null;
                try {
                    reader = new BufferedReader(
                            new InputStreamReader(stream,
                                    "UTF-8"));
                    String line;
                    while ((line = reader.readLine()) != null) {
                        synchronized (output) {
                            if (output.length() < OUTPUT_CAP) {
                                output.append(line).append('\n');
                            }
                        }
                    }
                } catch (Throwable ignored) {
                } finally {
                    if (reader != null) {
                        try { reader.close(); }
                        catch (Throwable ignored) {}
                    }
                }
            }
        }, "opus-external-process");
        thread.setDaemon(true);
        thread.start();
        return thread;
    }

    private static void joinQuietly(Thread thread) {
        if (thread == null) return;
        try {
            thread.join(2000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Mata filhos antes do pai (depois do pai morrer eles
     * sao reparentados e somem do mapa): descendentes pelo
     * /proc, TERM, espera curta, KILL no que sobrar.
     * Sem pid legivel, destroy/destroyForcibly no pai.
     */
    static void killTree(Process process) {
        int pid = pidOf(process);
        List<Integer> descendants = pid > 0
                ? descendantsOf(pid) : new ArrayList<Integer>();
        for (int i = descendants.size() - 1; i >= 0; i--) {
            killPid(descendants.get(i).intValue(), false);
        }
        process.destroy();
        boolean exited = waitExit(process, 500);
        // Filho que ignorou TERM nao sobrevive ao pai:
        // KILL no que ainda estiver no /proc.
        for (int i = descendants.size() - 1; i >= 0; i--) {
            int child = descendants.get(i).intValue();
            if (new File("/proc/" + child).exists()) {
                killPid(child, true);
            }
        }
        if (!exited) {
            try {
                process.destroyForcibly();
            } catch (Throwable ignored) {}
            waitExit(process, 1000);
        }
    }

    private static boolean waitExit(Process process,
            long timeoutMs) {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            try {
                process.exitValue();
                return true;
            } catch (IllegalThreadStateException alive) {
                try {
                    Thread.sleep(20);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return false;
                }
            }
        }
        try {
            process.exitValue();
            return true;
        } catch (IllegalThreadStateException alive) {
            return false;
        }
    }

    private static int pidOf(Process process) {
        try {
            // Via Process (publica), nao via impl: a classe
            // concreta e pacote/modulo fechado e o invoke
            // nela lanca IllegalAccessException.
            Method pid = Process.class.getMethod("pid");
            Object value = pid.invoke(process);
            if (value instanceof Number) {
                return ((Number) value).intValue();
            }
        } catch (Throwable ignored) {}
        try {
            Field field = process.getClass()
                    .getDeclaredField("pid");
            field.setAccessible(true);
            return field.getInt(process);
        } catch (Throwable ignored) {
            return -1;
        }
    }

    /** Descendentes (filhos, netos...) via ppid do /proc. */
    private static List<Integer> descendantsOf(int rootPid) {
        List<Integer> out = new ArrayList<Integer>();
        File[] entries = new File("/proc").listFiles();
        if (entries == null) return out;
        List<int[]> pairs = new ArrayList<int[]>();
        for (File entry : entries) {
            int pid = parseInt(entry.getName());
            if (pid <= 0) continue;
            int ppid = parentPidOf(pid);
            if (ppid > 0) pairs.add(new int[]{pid, ppid});
        }
        List<Integer> frontier = new ArrayList<Integer>();
        frontier.add(Integer.valueOf(rootPid));
        while (!frontier.isEmpty()) {
            List<Integer> next = new ArrayList<Integer>();
            for (int[] pair : pairs) {
                if (frontier.contains(
                        Integer.valueOf(pair[1]))
                        && !out.contains(
                                Integer.valueOf(pair[0]))) {
                    out.add(Integer.valueOf(pair[0]));
                    next.add(Integer.valueOf(pair[0]));
                }
            }
            frontier = next;
        }
        return out;
    }

    private static int parentPidOf(int pid) {
        BufferedReader reader = null;
        try {
            reader = new BufferedReader(new InputStreamReader(
                    new java.io.FileInputStream(
                            "/proc/" + pid + "/stat"), "UTF-8"));
            String stat = reader.readLine();
            if (stat == null) return -1;
            int close = stat.lastIndexOf(')');
            if (close < 0) return -1;
            String[] fields = stat.substring(close + 2)
                    .trim().split("\\s+");
            // fields[0]=state, fields[1]=ppid
            return fields.length > 1 ? parseInt(fields[1]) : -1;
        } catch (Throwable e) {
            return -1;
        } finally {
            if (reader != null) {
                try { reader.close(); } catch (Throwable ignored) {}
            }
        }
    }

    private static int parseInt(String text) {
        try {
            return Integer.parseInt(text);
        } catch (Throwable e) {
            return -1;
        }
    }

    private static void killPid(int pid, boolean force) {
        String[] candidates = {"/system/bin/kill", "/bin/kill",
                "kill"};
        for (String kill : candidates) {
            try {
                Process p = new ProcessBuilder(kill,
                        force ? "-KILL" : "-TERM",
                        String.valueOf(pid))
                        .redirectErrorStream(true).start();
                p.getInputStream().close();
                if (waitExit(p, 1000)) return;
            } catch (Throwable ignored) {}
        }
    }
}
