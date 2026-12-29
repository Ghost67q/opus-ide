package com.opus.engine.plugin;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.concurrent.TimeUnit;

/**
 * Um plugin rodando: processo no guest, sessao do
 * protocolo, threads de leitura/stderr/waiter, parada
 * com graca e fim (watchdog no PluginWatchdog,
 * terminal.execute no PluginTerminalExec).
 */
final class PluginRunning {
    final PluginRuntime runtime;
    final String id;
    final PluginInfo info;
    final File projectDir;
    final PluginHost host;
    final PluginRuntime.Listener listener;
    final Process process;
    final int pid;
    final Object writeLock = new Object();
    final PluginProtocol.Session session;
    volatile boolean intentionalStop;
    volatile boolean stopping;
    volatile boolean exited;
    volatile String killReason;
    final StringBuilder stderrTail = new StringBuilder();

    PluginRunning(PluginRuntime runtime, String id,
            PluginInfo info, File projectDir,
            PluginHost host, final PluginRuntime.Listener listener,
            Process process) {
        this.runtime = runtime;
        this.id = id;
        this.info = info;
        this.projectDir = projectDir;
        this.host = host;
        this.listener = listener;
        this.process = process;
        this.pid = PluginProcessTree.pidOf(process);
        this.session = runtime.protocol.newSession(id, host,
                new PluginProtocol.Listener() {
                    @Override public void onUiHtml(
                            String pluginId, String html) {
                        listener.onUiHtml(pluginId, html);
                    }
                    @Override public void onUiMessage(
                            String pluginId,
                            String message) {
                        listener.onUiMessage(pluginId,
                                message);
                    }
                    @Override public void onLog(
                            String pluginId, String line) {
                        safeLog(line);
                    }
                },
                new PluginProtocol.Sink() {
                    @Override public void send(
                            String pluginId,
                            JSONObject message) {
                        writeLine(message.toString());
                    }
                },
                new PluginProtocol.Terminal() {
                    @Override public JSONObject execute(
                            String pluginId,
                            JSONObject params)
                            throws Exception {
                        return PluginTerminalExec.execute(
                                    runtime, projectDir,
                                    params);
                    }
                });
    }

    void begin() {
        Thread reader = new Thread(new Runnable() {
            @Override public void run() { readLoop(); }
        }, "plugin-" + id);
        reader.setDaemon(true);
        reader.start();
        Thread errors = new Thread(new Runnable() {
            @Override public void run() { stderrLoop(); }
        }, "plugin-" + id + "-err");
        errors.setDaemon(true);
        errors.start();
        Thread watchdog = new Thread(new Runnable() {
            @Override public void run() { new PluginWatchdog(PluginRunning.this).run(); }
        }, "plugin-" + id + "-watchdog");
        watchdog.setDaemon(true);
        watchdog.start();
        Thread waiter = new Thread(new Runnable() {
            @Override public void run() {
                int code = -1;
                try {
                    code = process.waitFor();
                } catch (Exception ignored) {}
                finish(code);
            }
        }, "plugin-" + id + "-waiter");
        waiter.setDaemon(true);
        waiter.start();
    }

    void stopIntentional() {
        intentionalStop = true;
        stopping = true;
        runtime.setState(id, PluginInfo.STATE_STOPPING);
        // Comando/servico sai do ar ja; a sessao fica
        // aberta no prazo de graca pro dispose poder
        // chamar opus.* (ex.: gravar storage).
        session.unregisterAll();
        try {
            JSONObject data = new JSONObject();
            data.put("id", id);
            session.sendEvent(PluginEvents.PLUGIN_STOP,
                    data);
            session.sendEvent(PluginEvents.PLUGIN_DISPOSE,
                    data);
        } catch (Exception ignored) {}
        Thread killer = new Thread(new Runnable() {
            @Override public void run() {
                try {
                    if (!process.waitFor(runtime.disposeGraceMs,
                            TimeUnit.MILLISECONDS)) {
                        try {
                            process.getOutputStream()
                                    .close();
                        } catch (Exception ignored) {}
                        process.destroy();
                        if (!process.waitFor(2,
                                TimeUnit.SECONDS)) {
                            PluginProcessTree.killTree(pid);
                            process.destroyForcibly();
                        }
                    }
                } catch (Exception ignored) {}
            }
        }, "plugin-" + id + "-stop");
        killer.setDaemon(true);
        killer.start();
    }

    void writeLine(String line) {
        synchronized (writeLock) {
            try {
                OutputStream out = process.getOutputStream();
                out.write(line.getBytes(PluginRuntime.UTF8));
                out.write('\n');
                out.flush();
            } catch (Exception ignored) {}
        }
    }

    private void readLoop() {
        try {
            InputStream in = process.getInputStream();
            ByteArrayOutputStream line =
                    new ByteArrayOutputStream();
            byte[] buffer = new byte[16384];
            int n;
            while ((n = in.read(buffer)) != -1) {
                for (int i = 0; i < n; i++) {
                    byte b = buffer[i];
                    if (b == '\n') {
                        session.handleLine(new String(
                                line.toByteArray(), PluginRuntime.UTF8));
                        line.reset();
                    } else {
                        line.write(b);
                        if (line.size() > PluginRuntime.MAX_LINE_BYTES) {
                            killReason = "Linha grande "
                                    + "demais do plugin";
                            process.destroyForcibly();
                            line.reset();
                        }
                    }
                }
            }
            if (line.size() > 0) {
                session.handleLine(new String(
                        line.toByteArray(), PluginRuntime.UTF8));
            }
        } catch (Exception ignored) {}
    }

    private void stderrLoop() {
        try {
            InputStream in = process.getErrorStream();
            ByteArrayOutputStream line =
                    new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int n;
            while ((n = in.read(buffer)) != -1) {
                for (int i = 0; i < n; i++) {
                    byte b = buffer[i];
                    if (b == '\n') {
                        emitStderr(new String(
                                line.toByteArray(), PluginRuntime.UTF8));
                        line.reset();
                    } else if (line.size() < 65536) {
                        line.write(b);
                    }
                }
            }
            if (line.size() > 0) {
                emitStderr(new String(line.toByteArray(),
                        PluginRuntime.UTF8));
            }
        } catch (Exception ignored) {}
    }

    private void emitStderr(String line) {
        if (line.trim().length() == 0) return;
        synchronized (stderrTail) {
            stderrTail.append(line).append('\n');
            if (stderrTail.length() > 4096) {
                stderrTail.delete(0,
                        stderrTail.length() - 4096);
            }
        }
        safeLog(line);
    }

    private void finish(int code) {
        if (exited) return;
        exited = true;
        session.close();
        synchronized (runtime.running) {
            if (runtime.running.get(id) == this) {
                runtime.running.remove(id);
            }
        }
        if (intentionalStop) {
            // Restart ja pode ter subido outra instancia:
            // nao sobrescreve o estado dela.
            synchronized (runtime.running) {
                if (!runtime.running.containsKey(id)) {
                    runtime.setState(id,
                            PluginInfo.STATE_STOPPED);
                }
            }
            return;
        }
        String error = killReason;
        if (error == null && code != 0) {
            synchronized (stderrTail) {
                error = PluginEngine.lastLine(stderrTail.toString());
            }
            if (error.length() == 0) {
                error = "Plugin encerrou (código "
                        + code + ")";
            }
        }
        runtime.setState(id, error == null
                ? PluginInfo.STATE_STOPPED
                : PluginInfo.STATE_CRASHED);
        try {
            listener.onExit(id, code,
                    error == null ? "" : error);
        } catch (Exception ignored) {}
    }

    void safeLog(String line) {
        try {
            listener.onLog(id, line);
        } catch (Exception ignored) {}
    }

}
