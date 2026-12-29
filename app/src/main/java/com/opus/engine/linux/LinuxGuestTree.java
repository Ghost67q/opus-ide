package com.opus.engine.linux;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

import com.opus.engine.process.ExecEnvironment;
import com.opus.engine.process.ExternalProcess;

/**
 * Arvore de processos do guest sob o proot da sessao.
 *
 * Sem PTY nao ha grupo de primeiro plano pra sinalizar:
 * SIGINT no pid do proot nao chega no job (provado no
 * rootfs real: cat/sleep seguiam rodando). Quem recebe o
 * sinal e a arvore guest inteira -- shell interativo
 * trata SIGINT e volta pro prompt, job em primeiro plano
 * morre, job em segundo plano ignora (disposicao que o
 * bash sem job control ja poe nele). Filhos sao lidos de
 * /proc/<pid>/task/<tid>/children (processo proprio,
 * visivel no Android) com varredura de /proc de reserva
 * (desktop/fixture).
 */
final class LinuxGuestTree {

    static final class Guest {
        final int pid;
        final String comm;
        Guest(int pid, String comm) {
            this.pid = pid;
            this.comm = comm;
        }
    }

    private LinuxGuestTree() {}

    static int pidOf(Process process) {
        try {
            Method pid = Process.class.getMethod("pid");
            return ((Number) pid.invoke(process)).intValue();
        } catch (Throwable ignored) {}
        try {
            Field pidField = process.getClass()
                    .getDeclaredField("pid");
            pidField.setAccessible(true);
            return ((Number) pidField.get(process)).intValue();
        } catch (Throwable e) {
            return -1;
        }
    }

    /** Descendentes do proot (shell da sessao primeiro). */
    static List<Guest> descendants(Process process) {
        List<Guest> out = new ArrayList<Guest>();
        int root = pidOf(process);
        if (root <= 0) return out;
        List<Integer> queue = new ArrayList<Integer>();
        queue.add(Integer.valueOf(root));
        for (int i = 0; i < queue.size(); i++) {
            int parent = queue.get(i).intValue();
            List<Integer> children = childrenOf(parent);
            for (int c = 0; c < children.size(); c++) {
                int pid = children.get(c).intValue();
                if (queue.contains(Integer.valueOf(pid))) {
                    continue;
                }
                queue.add(Integer.valueOf(pid));
                out.add(new Guest(pid, commOf(pid)));
            }
        }
        if (out.isEmpty()) scanProc(root, out);
        return out;
    }

    private static List<Integer> childrenOf(int pid) {
        List<Integer> out = new ArrayList<Integer>();
        File tasks = new File("/proc/" + pid + "/task");
        File[] tids = tasks.listFiles();
        if (tids == null) return out;
        for (int i = 0; i < tids.length; i++) {
            String text = readSmall(new File(tids[i],
                    "children"));
            if (text == null) continue;
            String[] parts = text.trim().split("\\s+");
            for (int p = 0; p < parts.length; p++) {
                try {
                    int child = Integer.parseInt(parts[p]);
                    if (!out.contains(Integer.valueOf(child))) {
                        out.add(Integer.valueOf(child));
                    }
                } catch (NumberFormatException ignored) {}
            }
        }
        return out;
    }

    private static void scanProc(int root, List<Guest> out) {
        File[] entries = new File("/proc").listFiles();
        if (entries == null) return;
        List<int[]> pairs = new ArrayList<int[]>();
        List<String> comms = new ArrayList<String>();
        for (int i = 0; i < entries.length; i++) {
            String name = entries[i].getName();
            if (!isNumber(name)) continue;
            String stat = readSmall(new File(entries[i],
                    "stat"));
            if (stat == null) continue;
            int close = stat.lastIndexOf(')');
            if (close < 0) continue;
            String[] fields = stat.substring(close + 2)
                    .split(" ");
            if (fields.length < 2) continue;
            try {
                pairs.add(new int[] {Integer.parseInt(name),
                        Integer.parseInt(fields[1])});
                comms.add(commOf(Integer.parseInt(name)));
            } catch (NumberFormatException ignored) {}
        }
        List<Integer> queue = new ArrayList<Integer>();
        queue.add(Integer.valueOf(root));
        for (int i = 0; i < queue.size(); i++) {
            int parent = queue.get(i).intValue();
            for (int p = 0; p < pairs.size(); p++) {
                if (pairs.get(p)[1] == parent
                        && !queue.contains(Integer.valueOf(
                                pairs.get(p)[0]))) {
                    queue.add(Integer.valueOf(pairs.get(p)[0]));
                    out.add(new Guest(pairs.get(p)[0],
                            comms.get(p)));
                }
            }
        }
    }

    private static boolean isNumber(String text) {
        if (text.isEmpty()) return false;
        for (int i = 0; i < text.length(); i++) {
            if (!Character.isDigit(text.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    private static String commOf(int pid) {
        String comm = readSmall(new File("/proc/" + pid,
                "comm"));
        return comm == null ? "" : comm.trim();
    }

    private static String readSmall(File file) {
        try {
            java.io.FileInputStream in =
                    new java.io.FileInputStream(file);
            try {
                byte[] buffer = new byte[4096];
                int read = in.read(buffer);
                if (read <= 0) return null;
                return new String(buffer, 0, read, "UTF-8");
            } finally {
                in.close();
            }
        } catch (Throwable e) {
            return null;
        }
    }

    /** SIGINT/sinal pra arvore guest inteira. */
    static boolean signalDescendants(Process process,
            int signal) {
        List<Guest> guests = descendants(process);
        boolean sent = false;
        for (int i = 0; i < guests.size(); i++) {
            if (kill(guests.get(i).pid, signal)) sent = true;
        }
        return sent;
    }

    static boolean signalProcess(Process process, int signal) {
        int pid = pidOf(process);
        return pid > 0 && kill(pid, signal);
    }

    /**
     * So shells na arvore (prompt esperando linha, talvez
     * aninhado): EOF vira "exit" sem matar programa.
     */
    static boolean onlyShells(Process process) {
        List<Guest> guests = descendants(process);
        if (guests.isEmpty()) return false;
        for (int i = 0; i < guests.size(); i++) {
            String comm = guests.get(i).comm;
            if (!"bash".equals(comm) && !"sh".equals(comm)
                    && !"dash".equals(comm)) {
                return false;
            }
        }
        return true;
    }

    private static boolean kill(int pid, int signal) {
        try {
            Class<?> os = Class.forName("android.system.Os");
            Method kill = os.getMethod("kill",
                    int.class, int.class);
            kill.invoke(null, pid, signal);
            return true;
        } catch (Throwable e) {
            // Fora do Android (fixture desktop/Termux) nao
            // ha android.system.Os: kill do sistema resolve
            // (nome pelo PATH herdado, sem shell).
            try {
                Process killer = ExternalProcess.builder()
                        .program("kill")
                        .arg("-" + signal)
                        .arg(String.valueOf(pid))
                        .environment(ExecEnvironment.inherited())
                        .redirectErrorStream(false)
                        .start();
                return killer.waitFor() == 0;
            } catch (Throwable ignored) {
                return false;
            }
        }
    }
}
