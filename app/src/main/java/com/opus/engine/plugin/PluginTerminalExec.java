package com.opus.engine.plugin;

import com.opus.engine.linux.LinuxExecutor;

import org.json.JSONObject;

import java.io.File;

/**
 * terminal.execute: comando shell no guest Linux
 * (processo proprio via LinuxExecutor, nunca a sessao do
 * humano), cwd = projeto montado no mesmo caminho
 * logico, timeout e captura com teto. Sem projeto, cwd
 * e a home do guest.
 */
final class PluginTerminalExec {

    private PluginTerminalExec() {}

    /**
     * terminal.execute: comando shell no guest Linux
     * (processo proprio via LinuxExecutor, nunca a
     * sessao do humano), cwd = projeto montado no
     * mesmo caminho logico, timeout e captura com
     * teto. Sem projeto, cwd e a home do guest.
     */
    static JSONObject execute(PluginRuntime runtime,
            File projectDir, JSONObject params)
            throws Exception {
        String command =
                params.optString("command", "").trim();
        if (command.length() == 0) {
            throw new Exception("terminal.execute sem "
                    + "comando");
        }
        if (command.length() > 8000) {
            throw new Exception("Comando longo demais");
        }
        long timeoutMs = params.optLong("timeoutMs", 30000);
        if (timeoutMs <= 0) timeoutMs = 30000;
        if (timeoutMs > 120000) timeoutMs = 120000;
        String guestCwd = null;
        File mountDir = projectDir;
        if (projectDir != null && projectDir.isDirectory()) {
            guestCwd = projectDir.getAbsolutePath();
            String cwd = params.optString("cwd", null);
            if (cwd != null && cwd.trim().length() > 0) {
                String rel = PluginPaths.safeRelative(cwd);
                if (rel == null) {
                    throw new Exception("cwd inválido: "
                            + cwd);
                }
                guestCwd = guestCwd + "/" + rel;
            }
        } else {
            mountDir = null;
        }
        if (runtime.linux == null
                || !runtime.linux.runtime().isReady()) {
            throw new Exception("Linux não instalado");
        }
        LinuxExecutor.Result result = runtime.linux.exec(
                mountDir, guestCwd, command, timeoutMs);
        JSONObject out = new JSONObject();
        out.put("stdout", result.stdout);
        out.put("stderr", result.stderr);
        out.put("exitCode", result.exitCode);
        out.put("timedOut", result.timedOut);
        out.put("durationMs", result.durationMs);
        out.put("stdoutTruncated",
                result.stdoutTruncated);
        out.put("stderrTruncated",
                result.stderrTruncated);
        return out;
    }
}
