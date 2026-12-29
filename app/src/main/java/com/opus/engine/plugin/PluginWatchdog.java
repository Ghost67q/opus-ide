package com.opus.engine.plugin;

/**
 * Watchdog de um plugin rodando: RSS/CPU da arvore com
 * aviso de uso pesado e kill nos tetos sustentados.
 */
final class PluginWatchdog {

    private final PluginRunning running;

    PluginWatchdog(PluginRunning running) {
        this.running = running;
    }

    // ---------- watchdog ----------

    void run() {
        if (running.pid <= 0) return;
        long warnWindow = PluginEngine.longProperty(
                "opus.plugin.cpuWarnWindowMs",
                PluginRuntime.CPU_WARN_WINDOW_MS);
        long killSustained = PluginEngine.longProperty(
                "opus.plugin.cpuKillSustainedMs",
                PluginRuntime.CPU_KILL_SUSTAINED_MS);
        long totalKill = PluginEngine.longProperty(
                "opus.plugin.cpuTotalKillMs",
                PluginRuntime.CPU_TOTAL_KILL_MS);
        long rssWarn = PluginEngine.longProperty(
                "opus.plugin.rssWarnBytes", PluginRuntime.RSS_WARN_BYTES);
        long rssKill = PluginEngine.longProperty(
                "opus.plugin.rssKillBytes", PluginRuntime.RSS_KILL_BYTES);
        boolean warned = false;
        long startCpu = -1;
        long windowStartWall = System.currentTimeMillis();
        long windowStartCpu = -1;
        long highSince = -1;
        while (running.process.isAlive() && !running.exited) {
            try {
                Thread.sleep(500);
            } catch (InterruptedException e) {
                return;
            }
            long[] usage = PluginProcessTree.treeUsage(running.pid);
            if (System.getProperty("opus.plugin.debug")
                    != null) {
                running.safeLog("watchdog pid=" + running.pid + " usage="
                        + (usage == null ? "null"
                                : usage[0] + "ms/"
                                        + usage[1] + "B"));
            }
            if (usage == null) continue;
            long cpuMs = usage[0];
            long rssBytes = usage[1];
            long now = System.currentTimeMillis();
            if (startCpu < 0) {
                startCpu = cpuMs;
                windowStartCpu = cpuMs;
                windowStartWall = now;
            }
            long totalCpu = cpuMs - startCpu;
            if (rssBytes >= rssKill) {
                if (!warned) {
                    warned = true;
                    safeHeavy(totalCpu);
                }
                kill("Plugin morto: memória acima do "
                        + "limite ("
                        + (rssBytes / (1024 * 1024))
                        + " MB)");
                return;
            }
            if (totalCpu >= totalKill) {
                if (!warned) {
                    warned = true;
                    safeHeavy(totalCpu);
                }
                kill("Plugin morto: CPU total acima do "
                        + "limite");
                return;
            }
            long windowWall = now - windowStartWall;
            if (windowWall >= 1000) {
                double rate = (double) (cpuMs - windowStartCpu)
                        / (double) windowWall;
                if (rate >= PluginRuntime.CPU_KILL_RATE) {
                    if (highSince < 0) highSince = now;
                } else {
                    highSince = -1;
                }
                if (!warned && windowWall >= warnWindow
                        && (rate >= PluginRuntime.CPU_WARN_RATE
                                || rssBytes >= rssWarn)) {
                    warned = true;
                    safeHeavy(totalCpu);
                }
                if (highSince > 0
                        && now - highSince >= killSustained) {
                    if (!warned) {
                        warned = true;
                        safeHeavy(totalCpu);
                    }
                    kill("Plugin morto: CPU alta "
                            + "sustentada (loop?)");
                    return;
                }
                if (windowWall >= warnWindow) {
                    windowStartWall = now;
                    windowStartCpu = cpuMs;
                }
            }
        }
    }

    private void safeHeavy(long cpuMs) {
        try {
            running.listener.onHeavyUse(running.id, cpuMs);
        } catch (Exception ignored) {}
    }

    private void kill(String reason) {
        running.killReason = reason;
        running.safeLog(reason);
        PluginProcessTree.killTree(running.pid);
        running.process.destroyForcibly();
    }
}
