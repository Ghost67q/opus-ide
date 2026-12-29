package com.opus.engine.mcp.tools;

import com.opus.engine.linux.LinuxConsole;
import com.opus.engine.linux.LinuxExecutor;
import com.opus.engine.linux.LinuxSession;
import com.opus.engine.mcp.McpManager;

import org.json.JSONObject;

import java.io.File;
import java.nio.charset.Charset;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * linux_exec: comando unico (sync ou task) ou numa
 * sessao persistente nomeada de agente, com coletor de
 * saida combinada e marcador de fim com exit code.
 */
final class LinuxExecTool {

    /** Execucoes async vivas por taskId (cancelamento). */
    static final Map<String, LinuxExecutor.Execution>
            EXECUTIONS =
            new ConcurrentHashMap<String,
                    LinuxExecutor.Execution>();
    /** Coletores das sessoes nomeadas de agente. */
    static final Map<String, Collector> COLLECTORS =
            new ConcurrentHashMap<String, Collector>();

    static final class Collector {
        final StringBuilder buffer = new StringBuilder();
        volatile boolean exited;
        volatile int exitCode = -1;
        byte[] leftover = new byte[0];
    }

    private LinuxExecTool() {}

    // ---------- exec ----------

    static JSONObject exec(final McpManager manager,
            String client, final LinuxConsole console,
            JSONObject args) throws Exception {
        final String command = args.optString("command", "");
        if (command.trim().isEmpty()) {
            throw new Exception(
                    "Missing required parameter: command");
        }
        LinuxTools.requireReady(console);
        final File projectDir = LinuxTools.resolveProjectDir(manager, args);
        final String cwd = args.optString("cwd", "");
        long timeout = args.has("timeoutMs")
                ? args.optLong("timeoutMs", LinuxTools.DEFAULT_TIMEOUT_MS)
                : LinuxTools.DEFAULT_TIMEOUT_MS;
        final long timeoutMs = Math.max(1000L,
                Math.min(LinuxTools.MAX_TIMEOUT_MS, timeout));
        final String sessionId = args.optString("session", "")
                .trim();
        if (!sessionId.isEmpty()) {
            return execInSession(console, sessionId, projectDir,
                    command, timeoutMs);
        }
        boolean async = args.has("async")
                ? args.optBoolean("async", false)
                : timeoutMs > LinuxTools.ASYNC_THRESHOLD_MS;
        if (!async) {
            LinuxExecutor.Result result = console.exec(
                    projectDir, cwd.isEmpty() ? null : cwd,
                    command, timeoutMs);
            return execResultJson(result, projectDir, cwd);
        }
        final JSONObject task = manager.tasks.create(client,
                "linux_exec",
                projectDir == null ? ""
                        : projectDir.getAbsolutePath());
        final String taskId = task.optString("id");
        final LinuxExecutor.Execution execution =
                console.execAsync(projectDir,
                        cwd.isEmpty() ? null : cwd,
                        command, timeoutMs);
        LinuxExecTool.EXECUTIONS.put(taskId, execution);
        Thread thread = new Thread(new Runnable() {
            @Override public void run() {
                try {
                    LinuxExecutor.Result result =
                            execution.await();
                    if (result == null) {
                        throw new Exception(
                                "Linux exec produced no result");
                    }
                    if (!result.stdout.isEmpty()) {
                        manager.tasks.appendLog(task,
                                result.stdout);
                    }
                    if (!result.stderr.isEmpty()) {
                        manager.tasks.appendLog(task,
                                result.stderr);
                    }
                    boolean cancelled = result.cancelled
                            || manager.tasks.isCancelled(task);
                    manager.tasks.update(task,
                            cancelled ? "cancelled" : "completed",
                            1,
                            cancelled ? "Linux exec cancelled"
                                    : result.timedOut
                                            ? "Linux exec timed out"
                                            : "Linux exec completed",
                            execResultJson(result, projectDir, cwd)
                                    .toString());
                } catch (Throwable t) {
                    manager.tasks.appendLog(task, "ERROR: "
                            + t.getMessage());
                    manager.tasks.update(task, "failed", 0,
                            "Linux exec failed",
                            String.valueOf(t.getMessage()));
                } finally {
                    LinuxExecTool.EXECUTIONS.remove(taskId);
                }
            }
        }, "opus-mcp-linux-exec");
        thread.setDaemon(true);
        thread.start();
        return new JSONObject()
                .put("taskId", taskId)
                .put("status", "running")
                .put("command", command)
                .put("timeoutMs", timeoutMs)
                .put("note", "Poll tasks_get for stdout/stderr/"
                        + "exitCode; cancel with tasks_cancel "
                        + "or linux_stop.");
    }

    static JSONObject execResultJson(
            LinuxExecutor.Result result, File projectDir,
            String cwd) throws Exception {
        return new JSONObject()
                .put("stdout", result.stdout)
                .put("stderr", result.stderr)
                .put("exitCode", result.exitCode)
                .put("timedOut", result.timedOut)
                .put("cancelled", result.cancelled)
                .put("truncated", result.stdoutTruncated
                        || result.stderrTruncated)
                .put("stdoutTruncated", result.stdoutTruncated)
                .put("stderrTruncated", result.stderrTruncated)
                .put("durationMs", result.durationMs)
                .put("project", projectDir == null
                        ? JSONObject.NULL
                        : projectDir.getAbsolutePath())
                .put("cwd", cwd == null || cwd.isEmpty()
                        ? JSONObject.NULL : cwd);
    }

    /**
     * Comando numa sessao persistente nomeada de agente
     * (cd/env sobrevivem entre chamadas). Fim do comando e
     * detectado por marcador echo com o exit code, nao por
     * silencio. Comando que le stdin consome o marcador:
     * nesse caso volta por timeout com a saida parcial e a
     * sessao continua viva (linux_stop encerra).
     */
    static JSONObject execInSession(
            LinuxConsole console, final String sessionId,
            File projectDir, String command, long timeoutMs)
            throws Exception {
        if ("human".equals(sessionId)) {
            throw new Exception("Session \"human\" is the "
                    + "user's terminal and is not available to "
                    + "agents; use session=\"agent\" or omit "
                    + "session for a one-shot command");
        }
        LinuxSession session = console.session(sessionId);
        LinuxExecTool.Collector collector = LinuxExecTool.COLLECTORS.get(sessionId);
        if (session != null && session.isRunning()
                && collector == null) {
            throw new Exception("Linux session \"" + sessionId
                    + "\" is already running without an agent "
                    + "collector; stop it with linux_stop "
                    + "first");
        }
        if (session == null || !session.isRunning()
                || collector == null) {
            collector = new LinuxExecTool.Collector();
            LinuxExecTool.COLLECTORS.put(sessionId, collector);
            final LinuxExecTool.Collector target = collector;
            session = console.startSession(sessionId,
                    projectDir, new LinuxSession.Listener() {
                @Override public void onOutput(
                        LinuxSession s, int stream, byte[] data,
                        int length) {
                    synchronized (target) {
                        byte[] joined = new byte[
                                target.leftover.length + length];
                        System.arraycopy(target.leftover, 0,
                                joined, 0,
                                target.leftover.length);
                        System.arraycopy(data, 0, joined,
                                target.leftover.length, length);
                        int keep = incompleteUtf8Tail(joined);
                        int usable = joined.length - keep;
                        target.buffer.append(new String(joined,
                                0, usable,
                                Charset.forName("UTF-8")));
                        target.leftover = new byte[keep];
                        System.arraycopy(joined, usable,
                                target.leftover, 0, keep);
                        if (target.buffer.length() > 1000000) {
                            target.buffer.delete(0,
                                    target.buffer.length()
                                            - 1000000);
                        }
                        target.notifyAll();
                    }
                }

                @Override public void onExit(LinuxSession s,
                        int exitCode) {
                    synchronized (target) {
                        target.exited = true;
                        target.exitCode = exitCode;
                        target.notifyAll();
                    }
                }
            });
        }
        String marker = "__OPUS_DONE_"
                + UUID.randomUUID().toString()
                        .replace("-", "") + "_";
        int baseline;
        synchronized (collector) {
            baseline = collector.buffer.length();
        }
        long startedAt = System.currentTimeMillis();
        session.sendLine(command);
        session.sendLine("echo " + marker + "$?");
        String output = "";
        int exitCode = -1;
        boolean timedOut = false;
        boolean markerSeen = false;
        synchronized (collector) {
            while (true) {
                if (collector.buffer.length() < baseline) {
                    baseline = 0;
                }
                String all = collector.buffer.substring(
                        Math.min(baseline,
                                collector.buffer.length()));
                int at = all.indexOf(marker);
                if (at >= 0) {
                    int end = all.indexOf('\n', at);
                    String tail = end >= 0
                            ? all.substring(at + marker.length(),
                                    end)
                            : all.substring(at + marker.length());
                    try {
                        exitCode = Integer.parseInt(
                                tail.trim());
                    } catch (NumberFormatException ignored) {}
                    int lineStart = all.lastIndexOf('\n', at);
                    output = all.substring(0,
                            lineStart >= 0 ? lineStart + 1 : at);
                    markerSeen = true;
                    break;
                }
                if (collector.exited) {
                    output = all;
                    exitCode = collector.exitCode;
                    break;
                }
                long remaining = timeoutMs
                        - (System.currentTimeMillis() - startedAt);
                if (remaining <= 0) {
                    output = all;
                    timedOut = true;
                    break;
                }
                collector.wait(Math.min(remaining, 250L));
            }
        }
        return new JSONObject()
                .put("stdout", output)
                .put("stderr", "")
                .put("combinedOutput", true)
                .put("exitCode", exitCode)
                .put("timedOut", timedOut)
                .put("cancelled", false)
                .put("truncated", false)
                .put("durationMs",
                        System.currentTimeMillis() - startedAt)
                .put("session", sessionId)
                .put("sessionRunning", session.isRunning())
                .put("markerSeen", markerSeen)
                .put("project", projectDir == null
                        ? JSONObject.NULL
                        : projectDir.getAbsolutePath())
                .put("note", "Persistent agent session: "
                        + "stdout/stderr are combined (pipes, "
                        + "no PTY); the shell prompt may appear "
                        + "in the output.");
    }

    /** Bytes finais de uma sequencia UTF-8 incompleta. */
    private static int incompleteUtf8Tail(byte[] data) {
        for (int back = 1; back <= 3 && back <= data.length;
                back++) {
            int b = data[data.length - back] & 0xFF;
            if ((b & 0x80) == 0) return 0;
            if ((b & 0xC0) == 0xC0) {
                int expected = (b & 0xE0) == 0xC0 ? 2
                        : (b & 0xF0) == 0xE0 ? 3 : 4;
                return back < expected ? back : 0;
            }
        }
        return 0;
    }


}
