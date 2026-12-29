package com.opus.engine.plugin;

import java.io.File;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.opus.engine.process.ExecEnvironment;
import com.opus.engine.process.ExternalProcess;

/** Arvore de processos do plugin via /proc: pid, uso, kill. */
final class PluginProcessTree {

    private PluginProcessTree() {}

    static int pidOf(Process process) {
        try {
            java.lang.reflect.Method method =
                    Process.class.getMethod("pid");
            return ((Number) method.invoke(process)).intValue();
        } catch (Exception ignored) {}
        try {
            Field field = process.getClass()
                    .getDeclaredField("pid");
            field.setAccessible(true);
            return ((Number) field.get(process)).intValue();
        } catch (Exception e) {
            return -1;
        }
    }

    /** Pids da arvore (raiz primeiro) via ppid do /proc. */
    static List<Integer> treePids(int rootPid,
            Map<Integer, Long> cpuByPidOut) {
        List<Integer> tree = new ArrayList<Integer>();
        File[] procEntries = new File("/proc").listFiles();
        if (procEntries == null) return tree;
        Map<Integer, Integer> parent =
                new LinkedHashMap<Integer, Integer>();
        Map<Integer, Long> cpuByPid = cpuByPidOut != null
                ? cpuByPidOut
                : new LinkedHashMap<Integer, Long>();
        for (int i = 0; i < procEntries.length; i++) {
            String name = procEntries[i].getName();
            int pid;
            try {
                pid = Integer.parseInt(name);
            } catch (Exception e) {
                continue;
            }
            String stat = PluginEngine.readTextCapped(
                    new File(procEntries[i], "stat"), 8192);
            if (stat == null) continue;
            int close = stat.lastIndexOf(')');
            if (close < 0 || close + 2 >= stat.length()) {
                continue;
            }
            String[] fields = stat.substring(close + 2)
                    .split("\\s+");
            if (fields.length <= 12) continue;
            try {
                parent.put(Integer.valueOf(pid), Integer.valueOf(
                        Integer.parseInt(fields[1])));
                cpuByPid.put(Integer.valueOf(pid), Long.valueOf(
                        Long.parseLong(fields[11])
                                + Long.parseLong(fields[12])));
            } catch (Exception ignored) {}
        }
        if (!parent.containsKey(Integer.valueOf(rootPid))) {
            return tree;
        }
        tree.add(Integer.valueOf(rootPid));
        for (int i = 0; i < tree.size() && tree.size() < 256;
                i++) {
            int current = tree.get(i).intValue();
            for (Map.Entry<Integer, Integer> e
                    : parent.entrySet()) {
                if (e.getValue().intValue() == current
                        && !tree.contains(e.getKey())) {
                    tree.add(e.getKey());
                }
            }
        }
        return tree;
    }

    /** SIGKILL na arvore inteira, filhos primeiro. */
    static void killTree(int rootPid) {
        if (rootPid <= 0) return;
        List<Integer> tree = treePids(rootPid, null);
        if (tree.isEmpty()) {
            tree.add(Integer.valueOf(rootPid));
        }
        for (int i = tree.size() - 1; i >= 0; i--) {
            signal(tree.get(i).intValue(), 9);
        }
    }

    private static void signal(int pid, int sig) {
        try {
            Class<?> os = Class.forName("android.system.Os");
            java.lang.reflect.Method kill = os.getMethod(
                    "kill", int.class, int.class);
            kill.invoke(null, Integer.valueOf(pid),
                    Integer.valueOf(sig));
            return;
        } catch (Throwable ignored) {}
        // Fallback sem android.system.Os: kill pelo PATH
        // herdado, sem shell, sem esperar (como antes).
        try {
            ExternalProcess.builder()
                    .program("kill")
                    .arg("-" + sig)
                    .arg(String.valueOf(pid))
                    .environment(ExecEnvironment.inherited())
                    .redirectErrorStream(false)
                    .start();
        } catch (Exception ignored) {}
    }

    static long[] treeUsage(int rootPid) {
        Map<Integer, Long> cpuByPid =
                new LinkedHashMap<Integer, Long>();
        List<Integer> tree = treePids(rootPid, cpuByPid);
        if (tree.isEmpty()) return null;
        long cpuJiffies = 0;
        long rssBytes = 0;
        for (int i = 0; i < tree.size(); i++) {
            int pid = tree.get(i).intValue();
            Long cpu = cpuByPid.get(Integer.valueOf(pid));
            if (cpu != null) cpuJiffies += cpu.longValue();
            String status = PluginEngine.readTextCapped(
                    new File("/proc/" + pid + "/status"), 16384);
            if (status == null) continue;
            String[] lines = status.split("\n");
            for (int l = 0; l < lines.length; l++) {
                if (lines[l].startsWith("VmRSS:")) {
                    String value = lines[l].substring(6).trim();
                    int space = value.indexOf(' ');
                    if (space > 0) {
                        value = value.substring(0, space);
                    }
                    try {
                        rssBytes += Long.parseLong(value) * 1024L;
                    } catch (Exception ignored) {}
                    break;
                }
            }
        }
        return new long[] { cpuJiffies * 10L, rssBytes };
    }
}
