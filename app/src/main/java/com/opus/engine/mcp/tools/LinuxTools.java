package com.opus.engine.mcp.tools;

import com.opus.engine.Models;
import com.opus.engine.linux.LinuxConsole;
import com.opus.engine.linux.LinuxDistro;
import com.opus.engine.linux.LinuxExecutor;
import com.opus.engine.linux.LinuxInstaller;
import com.opus.engine.mcp.McpManager;
import com.opus.engine.mcp.McpTools;

import org.json.JSONObject;

import java.io.File;

/**
 * MCP Linux console tools (category "console"): status,
 * install, exec, sessions and stop over the same
 * LinuxConsole runtime the Console tab uses. Agent work is
 * independent from the human session: one-shot exec runs
 * its own process, and a named session (session="agent")
 * is a persistent bash of its own; "human" is refused
 * here so agents never type into the user's terminal.
 *
 * No PTY (pipes): line-by-line commands only, no
 * fullscreen apps (vim/htop). Long work runs as McpTasks
 * (poll tasks_get, cancel with tasks_cancel/linux_stop).
 */
public final class LinuxTools {

    static final long DEFAULT_TIMEOUT_MS = 120000L;
    static final long MAX_TIMEOUT_MS = 600000L;
    static final long ASYNC_THRESHOLD_MS = 30000L;

    private LinuxTools() {}

    public static JSONObject execute(final McpManager manager,
            String client, String name, JSONObject args)
            throws Exception {
        if (args == null) args = new JSONObject();
        LinuxConsole console = LinuxConsole.get(manager.ctx);
        if ("linux_status".equals(name)) {
            return statusJson(console,
                    args.optBoolean("measureSize", false));
        }
        if ("linux_install".equals(name)) {
            return LinuxInstallTool.install(manager, client, console, args);
        }
        if ("linux_exec".equals(name)) {
            return LinuxExecTool.exec(manager, client, console, args);
        }
        if ("linux_sessions".equals(name)) {
            return LinuxSessionsTool.sessions(manager, console);
        }
        if ("linux_stop".equals(name)) {
            return LinuxSessionsTool.stop(manager, console, args);
        }
        throw new Exception("Tool not implemented: " + name);
    }

    /** Cancelamento real por taskId (tasks_cancel chama):
     *  exec mata o processo, install cancela o download/
     *  extracao no instalador. */
    public static boolean cancelTask(McpManager manager,
            String taskId) {
        if (taskId == null) return false;
        LinuxExecutor.Execution execution =
                LinuxExecTool.EXECUTIONS.get(taskId);
        if (execution != null) {
            execution.cancel();
            return true;
        }
        JSONObject task = manager.tasks.get(taskId);
        if (task != null && "linux_install".equals(
                task.optString("tool"))) {
            LinuxConsole.get(manager.ctx).cancelInstall();
            return true;
        }
        return false;
    }

    static JSONObject statusJson(LinuxConsole console,
            boolean measureSize) throws Exception {
        LinuxConsole.Status status = console.status(measureSize);
        JSONObject out = new JSONObject();
        out.put("state", status.state.name());
        out.put("installed", status.installed);
        out.put("ready", status.ready);
        out.put("prootPresent", status.prootPresent);
        out.put("loaderPresent", status.loaderPresent);
        out.put("ptySupported", status.ptySupported);
        out.put("packageListsReady",
                status.packageListsReady);
        out.put("packageListsStale",
                status.packageListsStale);
        out.put("dpkgInterrupted",
                status.dpkgInterrupted);
        out.put("terminal", "pipes (line-by-line commands; "
                + "no fullscreen apps such as vim/htop)");
        out.put("distroId", status.distroId);
        out.put("distroName", status.distroName);
        out.put("arch", status.arch);
        out.put("installedId", status.installedId == null
                ? JSONObject.NULL : status.installedId);
        out.put("lastError", status.lastError == null
                ? JSONObject.NULL : status.lastError);
        out.put("missingPiece", status.missingPiece == null
                ? JSONObject.NULL : status.missingPiece);
        out.put("runningSessions", status.runningSessions);
        out.put("downloadBytes", status.downloadBytes);
        out.put("downloadSizeBytes", LinuxDistro.ROOTFS_SIZE);
        out.put("estimatedInstalledBytes",
                LinuxDistro.ESTIMATED_INSTALLED_BYTES);
        out.put("rootfsBytes", status.rootfsBytes);
        out.put("freeBytes", status.freeBytes);
        out.put("requiredFreeBytes", status.requiredFreeBytes);
        return out;
    }

    static void requireReady(LinuxConsole console)
            throws Exception {
        LinuxConsole.Status status = console.status();
        if (status.ready) return;
        if (!status.installed) {
            throw new Exception("Linux is not installed; "
                    + "run linux_install first (Debian "
                    + status.arch + ", download "
                    + LinuxDistro.ROOTFS_SIZE + " bytes)");
        }
        throw new Exception("Linux is installed but not ready: "
                + status.missingPiece);
    }

    static File resolveProjectDir(McpManager manager,
            JSONObject args) throws Exception {
        String wanted = args.optString("project", "");
        String current = manager.host == null
                ? null : manager.host.currentProjectPath();
        if (wanted.isEmpty()
                && (current == null || current.isEmpty())) {
            return null;
        }
        Models.ProjectInfo project =
                McpTools.resolveProject(manager, args);
        return project.dir;
    }

}
