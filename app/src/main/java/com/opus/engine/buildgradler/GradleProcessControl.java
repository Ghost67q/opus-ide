package com.opus.engine.buildgradler;

import java.io.File;
import com.opus.engine.Files;

/**
 * Cancelamento limpo do cliente Gradle e do daemon
 * que ele subiu (mesmo uid, via /proc).
 */
final class GradleProcessControl {

    private GradleProcessControl() {}

    /**
     * Cancela limpo: mata o cliente e, em seguida, o daemon
     * que ele subiu. So matar o cliente deixava o daemon
     * pendurado e o proximo build herdava daemon incompativel
     * ou ocupado. O daemon e do mesmo uid: /proc enxerga.
     */
    static void cancelRunning() {
        GradleRunState.cancelRequested = true;
        final Process p = GradleRunState.runningProcess;
        if (p == null) return;
        p.destroy();
        Thread killer = new Thread(new Runnable() {
            @Override public void run() {
                try {
                    Thread.sleep(3000);
                    try { p.destroyForcibly(); }
                    catch (Throwable ignored) {}
                    GradleProcessControl.killDaemons();
                } catch (Throwable ignored) {}
            }
        }, "opus-gradle-cancel");
        killer.setDaemon(true);
        killer.start();
    }

    static void killDaemons() {
        File proc = new File("/proc");
        File[] entries = proc.listFiles();
        if (entries == null) return;
        int self = android.os.Process.myPid();
        for (File entry : entries) {
            try {
                int pid = Integer.parseInt(entry.getName());
                if (pid == self) continue;
                String cmdline = Files.readText(
                        new File(entry, "cmdline"));
                if (cmdline.contains("GradleDaemon")
                        && (GradleRunState.gradleHomeDir == null || cmdline.contains(
                                GradleRunState.gradleHomeDir.getAbsolutePath()))) {
                    android.os.Process.killProcess(pid);
                }
            } catch (Throwable ignored) {}
        }
    }
}
