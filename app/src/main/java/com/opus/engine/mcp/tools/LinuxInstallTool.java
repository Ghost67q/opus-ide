package com.opus.engine.mcp.tools;

import com.opus.engine.linux.LinuxConsole;
import com.opus.engine.linux.LinuxDistro;
import com.opus.engine.linux.LinuxInstaller;
import com.opus.engine.mcp.McpManager;

import org.json.JSONObject;

/** linux_install: instalacao como task cancelavel. */
final class LinuxInstallTool {

    private LinuxInstallTool() {}

    // ---------- install ----------

    static JSONObject install(final McpManager manager,
            String client, final LinuxConsole console,
            JSONObject args) throws Exception {
        LinuxConsole.Status status = console.status();
        if (status.installed && status.ready) {
            // Instalacao antiga sem listas: update aqui,
            // senao apt install do agente nao acha pacote.
            console.ensurePackageLists();
            JSONObject out = LinuxTools.statusJson(console, false);
            out.put("alreadyInstalled", true);
            return out;
        }
        if (status.state == LinuxInstaller.State.INSTALLING) {
            JSONObject out = LinuxTools.statusJson(console, false);
            out.put("alreadyInstalling", true);
            return out;
        }
        boolean async = !args.has("async")
                || args.optBoolean("async", true);
        if (!async) {
            console.installSync(null);
            return LinuxTools.statusJson(console, false);
        }
        final JSONObject task = manager.tasks.create(client,
                "linux_install", "");
        Thread thread = new Thread(new Runnable() {
            @Override public void run() {
                try {
                    console.installSync(
                            new LinuxInstaller.Listener() {
                        @Override public void onProgress(
                                String phase, String message,
                                long done, long total) {
                            double fraction = total > 0
                                    ? (double) done / total : 0;
                            manager.tasks.update(task, "running",
                                    fraction,
                                    "Linux install: " + phase
                                            + (total > 0
                                                    ? " " + (done
                                                            * 100
                                                            / total)
                                                            + "%"
                                                    : ""),
                                    null);
                            if (manager.tasks.isCancelled(task)) {
                                console.cancelInstall();
                            }
                        }
                    });
                    manager.tasks.appendLog(task,
                            "Linux installed: "
                                    + LinuxDistro.NAME);
                    manager.tasks.update(task, "completed", 1,
                            "Linux install completed",
                            LinuxTools.statusJson(console, false).toString());
                } catch (Throwable t) {
                    boolean cancelled =
                            manager.tasks.isCancelled(task);
                    manager.tasks.appendLog(task, "ERROR: "
                            + t.getMessage());
                    manager.tasks.update(task,
                            cancelled ? "cancelled" : "failed", 0,
                            cancelled ? "Linux install cancelled"
                                    : "Linux install failed",
                            String.valueOf(t.getMessage()));
                }
            }
        }, "opus-mcp-linux-install");
        thread.setDaemon(true);
        thread.start();
        return new JSONObject()
                .put("taskId", task.optString("id"))
                .put("status", "running")
                .put("distroName", LinuxDistro.NAME)
                .put("arch", LinuxDistro.ARCH)
                .put("downloadSizeBytes",
                        LinuxDistro.ROOTFS_SIZE)
                .put("note", "Poll tasks_get; cancel with "
                        + "tasks_cancel or linux_stop.");
    }


}
