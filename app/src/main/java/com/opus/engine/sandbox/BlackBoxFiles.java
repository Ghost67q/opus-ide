package com.opus.engine.sandbox;

import android.content.Context;
import android.os.Environment;
import android.system.Os;
import android.system.OsConstants;
import com.opus.engine.LogFormat;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Arquivos da caixa-preta: caminhos, espelho do
 * projeto, rotacao e append sincronizado. Estado e
 * LOCK seguem na fachada SandboxBlackBox (mesmo objeto).
 */
final class BlackBoxFiles {

    private BlackBoxFiles() {}

    public static File dirFor(Context host) {
        File external = null;
        try {
            external = host.getExternalFilesDir(null);
        } catch (Throwable ignored) {}
        File base = external != null
                ? external : host.getFilesDir();
        File dir = new File(base, "preview-blackbox");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    public static File fileFor(Context host, String projectKey) {
        return new File(dirFor(host), safe(projectKey) + ".log");
    }

    static String safe(String key) {
        String safe = key == null ? "preview"
                : key.replaceAll("[^A-Za-z0-9_.-]", "_");
        return safe.isEmpty() ? "preview" : safe;
    }

    /** UI registra o nome da pasta do projeto pra o
     *  arquivo legivel de fallback nascer com nome (a
     *  chave e um hash). */
    public static void registerProjectLabel(String projectKey,
                                            String label) {
        if (label == null || label.trim().isEmpty()) return;
        synchronized (SandboxBlackBox.LOCK) {
            SandboxBlackBox.LABELS.put(safe(projectKey), label.trim());
        }
    }

    /** UI registra a pasta do projeto atual: a caixa-
     *  preta legivel mora nela (.opus/preview-blackbox
     *  .log), baseada na execucao daquele projeto. */
    public static void registerProjectDir(String projectKey,
                                          File projectDir) {
        if (projectDir == null) return;
        synchronized (SandboxBlackBox.LOCK) {
            SandboxBlackBox.PROJECT_DIRS.put(safe(projectKey), projectDir);
        }
    }

    /** Arquivo legivel dentro do projeto, ou null sem
     *  pasta registrada. */
    static File projectMirrorFile(String projectKey) {
        File dir = SandboxBlackBox.PROJECT_DIRS.get(safe(projectKey));
        if (dir == null) return null;
        return new File(new File(dir, ".opus"),
                "preview-blackbox.log");
    }

    /** .opus/ com .gitignore proprio: o log nao polui o
     *  git nem o build do projeto (pasta oculta fora das
     *  raizes de fonte). Best-effort, nunca lanca. */
    static void ensureProjectBlackBoxDir(File mirror) {
        try {
            File dir = mirror.getParentFile();
            if (dir == null) return;
            if (!dir.exists()) dir.mkdirs();
            File ignore = new File(dir, ".gitignore");
            if (!ignore.exists()) {
                appendLine(ignore, "*\n");
            }
        } catch (Throwable ignored) {}
    }

    static String mirrorName(String projectKey) {
        String key = safe(projectKey);
        String label = SandboxBlackBox.LABELS.get(key);
        if (label == null || safe(label).equals(key)) {
            return "opus-preview-blackbox-" + key + ".log";
        }
        String name = safe(label);
        if (name.length() > 48) name = name.substring(0, 48);
        String shortKey = key.length() > 8
                ? key.substring(0, 8) : key;
        return "opus-preview-blackbox-" + name + "-"
                + shortKey + ".log";
    }

    /** Candidatos do legivel, na ordem: pasta do projeto
     *  atual (.opus/preview-blackbox.log, legivel pelo
     *  Termux/MCP no caminho que o usuario ja conhece),
     *  depois OpusProjects (area da IDE por projeto).
     *  Download saiu: nada novo nasce nem rotaciona la. */
    static List<File> mirrorCandidates(
            String projectKey) {
        List<File> out = new ArrayList<File>();
        File projectMirror = projectMirrorFile(projectKey);
        if (projectMirror != null) out.add(projectMirror);
        File root = null;
        try {
            root = Environment.getExternalStorageDirectory();
        } catch (Throwable ignored) {}
        if (root != null) {
            out.add(new File(new File(root, "OpusProjects"),
                    mirrorName(projectKey)));
        }
        return out;
    }

    /** Caminho planejado do legivel (projeto, ou fallback
     *  OpusProjects), pra UI e console mostrarem onde
     *  procurar. */
    public static File mirrorFileFor(String projectKey) {
        synchronized (SandboxBlackBox.LOCK) {
            List<File> candidates = mirrorCandidates(projectKey);
            return candidates.isEmpty() ? null : candidates.get(0);
        }
    }

    static File prevOf(File file) {
        return siblingLog(file, ".prev.log");
    }

    static File prev2Of(File file) {
        return siblingLog(file, ".prev2.log");
    }

    static File siblingLog(File file, String suffix) {
        String name = file.getName();
        if (name.endsWith(".log")) {
            name = name.substring(0, name.length() - 4)
                    + suffix;
        } else {
            name = name + suffix;
        }
        return new File(file.getParent(), name);
    }

    /** Rotaciona pra .prev.log empurrando o .prev.log
     *  anterior pra .prev2.log: duas sessoes anteriores
     *  preservadas, sessao nova nunca trunca a anterior
     *  sem rastro. true se o caminho ficou livre
     *  (ausente, vazio ou movido). */
    static boolean rotate(File file) {
        try {
            if (!file.isFile() || file.length() == 0) {
                if (file.isFile()) file.delete();
                return !file.exists();
            }
            File prev = prevOf(file);
            if (prev.isFile() && prev.length() > 0) {
                File prev2 = prev2Of(file);
                if (prev2.exists()) prev2.delete();
                if (!moveFile(prev, prev2)) {
                    // Nao conseguiu preservar o prev antigo:
                    // nao sobrescreve; rotacao falha e o
                    // chamador decide (arquivo novo/bloqueio).
                    return false;
                }
            } else if (prev.exists()) {
                prev.delete();
            }
            return moveFile(file, prev) && !file.exists();
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** Move preservando conteudo: rename, ou copia+fsync
     *  e apaga o original (rename entre volumes falha). */
    static boolean moveFile(File from, File to) {
        try {
            if (from.renameTo(to)) return true;
            copyFile(from, to);
            return from.delete() && to.isFile();
        } catch (Throwable ignored) {
            return false;
        }
    }

    static void copyFile(File from, File to)
            throws IOException {
        File parent = to.getParentFile();
        if (parent != null && !parent.exists()) {
            parent.mkdirs();
        }
        FileInputStream in = null;
        FileOutputStream out = null;
        try {
            in = new FileInputStream(from);
            out = new FileOutputStream(to, false);
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) > 0) {
                out.write(buffer, 0, read);
            }
            out.flush();
            out.getFD().sync();
        } finally {
            if (in != null) {
                try { in.close(); } catch (Throwable ignored) {}
            }
            if (out != null) {
                try { out.close(); } catch (Throwable ignored) {}
            }
        }
    }

    /** Append + flush + fsync a cada evento: processo
     *  morto no instante seguinte nao perde a linha.
     *  Arquivo novo tambem sincroniza o diretorio, senao
     *  a entrada pode sumir num crash do sistema mesmo
     *  com o conteudo sincronizado. */
    static void appendLine(File file, String line)
            throws IOException {
        File parent = file.getParentFile();
        if (parent != null && !parent.exists()) {
            parent.mkdirs();
        }
        boolean created = !file.exists();
        FileOutputStream out = null;
        try {
            out = new FileOutputStream(file, true);
            out.write(line.getBytes("UTF-8"));
            out.flush();
            out.getFD().sync();
        } finally {
            if (out != null) {
                try { out.close(); } catch (Throwable ignored) {}
            }
        }
        if (created && parent != null) syncDir(parent);
    }

    static void syncDir(File dir) {
        java.io.FileDescriptor fd = null;
        try {
            fd = Os.open(dir.getAbsolutePath(),
                    OsConstants.O_RDONLY, 0);
            Os.fsync(fd);
        } catch (Throwable ignored) {
        } finally {
            if (fd != null) {
                try { Os.close(fd); }
                catch (Throwable ignored) {}
            }
        }
    }

    static List<String> readLines(File file) {
        List<String> lines = new ArrayList<String>();
        if (file == null || !file.isFile()) return lines;
        BufferedReader reader = null;
        try {
            reader = new BufferedReader(new InputStreamReader(
                    new FileInputStream(file), "UTF-8"));
            String line;
            while ((line = reader.readLine()) != null) {
                if (!line.trim().isEmpty()) lines.add(line);
                // Teto: so o fim interessa, sem segurar
                // arquivo gigante em memoria.
                if (lines.size() > 400) lines.remove(0);
            }
        } catch (Throwable ignored) {
        } finally {
            if (reader != null) {
                try { reader.close(); } catch (Throwable ignored) {}
            }
        }
        return lines;
    }
}
