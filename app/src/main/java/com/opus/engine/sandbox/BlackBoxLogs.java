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
 * Leitura e limpeza dos logs da caixa-preta:
 * linhas relevantes, exclusao, texto e heap.
 */
final class BlackBoxLogs {

    private BlackBoxLogs() {}

    /**
     * Origem do tema aplicado numa tela, pra linha de
     * tema da caixa-preta: declarado na tela (manifest,
     * inclusive @android:style), herdado da application,
     * ou fallback de framework (sem tema resolvido do
     * guest). Quem aplica o tema passa os tres IDs:
     * declarado da tela (0 se herda), da application e
     * o efetivo aplicado.
     */
    public static String themeOriginLabel(int declaredTheme,
                                          int applicationTheme,
                                          int effectiveTheme) {
        if (effectiveTheme == 0) return "nenhum (0)";
        boolean framework = (effectiveTheme >>> 24) == 0x01;
        if (declaredTheme != 0
                && declaredTheme == effectiveTheme) {
            return framework
                    ? "declarado na tela (framework)"
                    : "declarado na tela";
        }
        if (applicationTheme != 0
                && applicationTheme == effectiveTheme) {
            return framework
                    ? "application (framework)"
                    : "application";
        }
        if (framework) return "framework (fallback)";
        if (declaredTheme != 0) {
            return "declarado na tela"
                    + " (efetivo divergente)";
        }
        return "guest (recursos do app)";
    }

    /** Linhas que explicam o fim: contencao, erro, crash,
     *  tela, motivo. Heartbeat so o ultimo (heap antes de
     *  cair), e so quando o processo morreu. */
    static List<String> relevantLines(
            List<String> lines, int max,
            boolean includeHeartbeat) {
        List<String> picked = new ArrayList<String>();
        String lastHeartbeat = null;
        for (String line : lines) {
            String low = line.toLowerCase(
                    java.util.Locale.US);
            if (low.contains("heartbeat")) {
                lastHeartbeat = line;
                continue;
            }
            if (low.contains("preview encerrado")
                    || low.contains("crash")
                    || low.contains("erro")
                    || low.contains("conten")
                    || low.contains("shutdown")
                    || low.contains(" fim ")
                    || low.contains("etapa ")
                    || low.contains("provider")
                    || low.contains("launch:")
                    || low.contains("preparacao:")
                    || low.contains("tela abrindo")
                    || low.contains("tela encerrada")
                    || low.contains("application do guest")
                    || low.contains("espelho")
                    || low.contains("caixa-preta")
                    || low.contains("tema da tela")
                    || low.contains("falha")
                    || low.contains("finish")
                    || low.contains("back do")
                    || low.contains("saida do processo")
                    || low.contains("sistema:")) {
                picked.add(line);
            }
        }
        if (picked.isEmpty()) {
            for (String line : lines) {
                if (!line.toLowerCase(java.util.Locale.US)
                        .contains("heartbeat")) {
                    picked.add(line);
                }
            }
        }
        while (picked.size() > max) picked.remove(0);
        if (includeHeartbeat && lastHeartbeat != null
                && !picked.contains(lastHeartbeat)) {
            picked.add(lastHeartbeat);
        }
        return picked;
    }

    /**
     * Deleta os logs da caixa-preta do projeto: atual,
     * .prev.log e .prev2.log da principal e de cada
     * legivel (projeto e fallback), mais arquivos de
     * sessao em nome novo (rotacao que falhou um dia).
     * Nada alem dos logs: .gitignore e pastas ficam.
     *
     * Sessao rodando nao quebra: cada evento reabre o
     * arquivo por caminho (append+fsync), entao o proximo
     * heartbeat/evento recria e segue gravando so os
     * proximos. Se a sessao atual esta viva (embutida
     * neste processo ou isolada com pid vivo), a linha
     * INICIO dela e regravada identica nos arquivos que
     * existiam: sem ela, morte posterior nao seria
     * detectada (deteccao exige INICIO sem FIM) e o pid
     * vivo continua protegendo contra morte falsa.
     * Sessao ja encerrada/morta nao ressuscita nada.
     * Retorna quantos arquivos foram apagados.
     */
    public static int deleteLogs(Context host,
                                 String projectKey) {
        synchronized (SandboxBlackBox.LOCK) {
            String key = SandboxBlackBox.safe(projectKey);
            File principal = SandboxBlackBox.fileFor(host, projectKey);
            List<File> mirrors = SandboxBlackBox.mirrorCandidates(projectKey);
            List<File> currents = new ArrayList<File>();
            currents.add(principal);
            currents.addAll(mirrors);

            // Autoridade da sessao atual: principal, ou o
            // primeiro legivel com conteudo se ela falhou.
            File authority = null;
            for (File candidate : currents) {
                if (candidate.isFile()
                        && candidate.length() > 0) {
                    authority = candidate;
                    break;
                }
            }
            String liveStart = authority == null ? null
                    : liveStartLine(authority);
            SandboxBlackBox.Session live = null;
            for (SandboxBlackBox.Session session : SandboxBlackBox.SESSIONS.values()) {
                if (key.equals(session.key)
                        && !session.ended) {
                    live = session;
                    break;
                }
            }
            if (liveStart == null && live != null) {
                // Arquivo sumiu por fora com sessao viva:
                // INICIO ainda esta nas linhas recentes.
                for (String recent : live.recent) {
                    if (recent.contains(" INICIO ")) {
                        liveStart = recent;
                    }
                }
            }
            if (liveStart != null && live == null) {
                // Sem sessao neste processo: so mantem o
                // INICIO se o pid dele esta vivo em outro
                // processo (isolado rodando). Morta ou
                // encerrada aqui dentro: apaga tudo.
                List<String> one = new ArrayList<String>();
                one.add(liveStart);
                int pid = SandboxBlackBox.sessionPidOf(one);
                if (pid <= 0
                        || pid == android.os.Process.myPid()
                        || !SandboxBlackBox.processAlive(pid)) {
                    liveStart = null;
                }
            }

            // So regrava o INICIO nos arquivos que estavam
            // recebendo ESTA sessao (mesma linha): espelho
            // velho de sessao anterior nao renasce.
            List<File> existingCurrents =
                    new ArrayList<File>();
            if (liveStart != null) {
                for (File candidate : currents) {
                    if (candidate.isFile()
                            && liveStart.equals(
                                    liveStartLine(candidate))) {
                        existingCurrents.add(candidate);
                    }
                }
            }

            java.util.Set<String> targets =
                    new java.util.HashSet<String>();
            List<File> files = new ArrayList<File>();
            for (File candidate : currents) {
                addLogFamily(files, targets, candidate);
            }
            // Sessao em nome novo (rotacao da principal
            // falhou): <chave>-<millis>.log e familia.
            File[] siblings = principal.getParentFile() == null
                    ? null
                    : principal.getParentFile().listFiles();
            if (siblings != null) {
                for (File sibling : siblings) {
                    String name = sibling.getName();
                    if (sibling.isFile()
                            && name.startsWith(key + "-")
                            && name.contains(".log")) {
                        addTarget(files, targets, sibling);
                    }
                }
            }
            // Fallback com nome antigo do projeto:
            // opus-preview-blackbox-*-<chave curta>.log
            String shortKey = key.length() > 8
                    ? key.substring(0, 8) : key;
            for (File mirror : mirrors) {
                File parent = mirror.getParentFile();
                if (parent == null
                        || mirror.getName().equals(
                                "preview-blackbox.log")) {
                    continue;
                }
                File[] fallbacks = parent.listFiles();
                if (fallbacks == null) continue;
                for (File fallback : fallbacks) {
                    String name = fallback.getName();
                    if (fallback.isFile()
                            && name.startsWith(
                                    "opus-preview-blackbox-")
                            && (name.endsWith(
                                        "-" + shortKey + ".log")
                                    || name.endsWith("-"
                                            + shortKey
                                            + ".prev.log")
                                    || name.endsWith("-"
                                            + shortKey
                                            + ".prev2.log"))) {
                        addTarget(files, targets, fallback);
                    }
                }
            }

            int deleted = 0;
            for (File file : files) {
                try {
                    if (file.isFile() && file.delete()) {
                        deleted++;
                    }
                } catch (Throwable ignored) {}
            }
            SandboxBlackBox.LAST_END.remove(key);
            SandboxBlackBox.DISMISSED.remove(key);

            if (live != null) {
                // Espelho bloqueado por rotacao antiga volta
                // a ser candidato: caminho livre agora.
                live.mirrorIndex = 0;
                live.mirrorBlocked = new boolean[
                        live.mirrorCandidates.size()];
                live.mirrorFile = null;
                live.mirrorFailureNoted = false;
                live.principalFailureNoted = false;
                live.recent.clear();
            }
            if (liveStart != null
                    && existingCurrents.isEmpty()
                    && live != null) {
                existingCurrents.add(principal);
                if (!mirrors.isEmpty()) {
                    existingCurrents.add(mirrors.get(0));
                }
            }
            if (liveStart != null) {
                for (File candidate : existingCurrents) {
                    try {
                        SandboxBlackBox.appendLine(candidate,
                                liveStart + "\n");
                    } catch (Throwable ignored) {}
                }
                if (live != null) {
                    live.recent.add(liveStart.trim());
                }
            }
            return deleted;
        }
    }

    static void addLogFamily(List<File> files,
            java.util.Set<String> targets, File file) {
        addTarget(files, targets, file);
        addTarget(files, targets, SandboxBlackBox.prevOf(file));
        addTarget(files, targets, SandboxBlackBox.prev2Of(file));
    }

    static void addTarget(List<File> files,
            java.util.Set<String> targets, File file) {
        if (file == null) return;
        if (targets.add(file.getAbsolutePath())) {
            files.add(file);
        }
    }

    /** Linha do ultimo INICIO se nao ha FIM depois dele
     *  (sessao aberta no arquivo), senao null. Varre o
     *  arquivo inteiro: INICIO de sessao longa fica
     *  alem da cauda que readLines guarda. */
    static String liveStartLine(File file) {
        BufferedReader reader = null;
        try {
            reader = new BufferedReader(new InputStreamReader(
                    new FileInputStream(file), "UTF-8"));
            String start = null;
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.contains(" INICIO ")) {
                    start = line;
                } else if (line.contains(" FIM ")) {
                    start = null;
                }
            }
            return start;
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (reader != null) {
                try { reader.close(); } catch (Throwable ignored) {}
            }
        }
    }

    /** Texto do arquivo pra tela "Ver caixa-preta" (cauda
     *  com teto: sessao longa nao estoura a memoria). */
    public static String readLogText(File file) {
        if (file == null || !file.isFile()) {
            return "(arquivo não encontrado: "
                    + (file == null ? "?" : file.getAbsolutePath())
                    + ")";
        }
        long cap = 512L * 1024L;
        FileInputStream in = null;
        try {
            long length = file.length();
            in = new FileInputStream(file);
            boolean truncated = length > cap;
            if (truncated) {
                long skipped = in.skip(length - cap);
                truncated = skipped > 0;
            }
            java.io.ByteArrayOutputStream bytes =
                    new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) > 0) {
                bytes.write(buffer, 0, read);
            }
            String text = new String(bytes.toByteArray(),
                    "UTF-8");
            if (truncated) {
                text = "(início cortado na tela; arquivo"
                        + " completo em "
                        + file.getAbsolutePath() + ")\n" + text;
            }
            return text;
        } catch (Throwable e) {
            return "(não foi possível ler "
                    + file.getAbsolutePath() + ": " + e + ")";
        } finally {
            if (in != null) {
                try { in.close(); } catch (Throwable ignored) {}
            }
        }
    }

    public static String heapLine() {
        Runtime runtime = Runtime.getRuntime();
        long used = runtime.totalMemory() - runtime.freeMemory();
        long max = runtime.maxMemory();
        return "heap usado " + mb(used) + " MB de " + mb(max)
                + " MB (livre " + mb(Math.max(0, max - used))
                + " MB)";
    }

    static long mb(long bytes) {
        return bytes / (1024L * 1024L);
    }

    static String stamp() {
        return LogFormat.stamp(System.currentTimeMillis());
    }
}
