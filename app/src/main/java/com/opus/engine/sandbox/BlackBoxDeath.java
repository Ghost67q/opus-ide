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
 * Morte sem FIM: deteccao na abertura, relatorio,
 * reconstrucao do ultimo encerramento e razao oficial
 * de saida do processo do preview.
 */
final class BlackBoxDeath {

    private BlackBoxDeath() {}

    /**
     * Abertura da IDE/aba do projeto: se a sessao anterior
     * morreu sem encerrar e ninguem reportou ainda neste
     * processo, mostra as ultimas linhas no console, deixa
     * o LastEnd pro card e rotaciona pra .prev.log.
     */
    public static SandboxBlackBox.LastEnd checkPreviousDeath(Context host,
                                          String projectKey,
                                          SandboxRunner.Log log) {
        List<String> console = new ArrayList<String>();
        boolean died = false;
        synchronized (SandboxBlackBox.LOCK) {
            if (SandboxBlackBox.ACTIVE.contains(SandboxBlackBox.safe(projectKey))) return null;
            if (SandboxBlackBox.REPORTED.contains(SandboxBlackBox.safe(projectKey))) {
                return null;
            }
            File file = SandboxBlackBox.fileFor(host, projectKey);
            if (reportPreviousDeath(file, projectKey, console)) {
                // Razao oficial da saida (sistema) gravada
                // na caixa-preta/card antes de rotacionar:
                // CRASH_NATIVE/SIGNALED/LOW_MEMORY + descricao
                // do Android, nao chute nosso.
                noteHistoricalExitLocked(host, projectKey,
                        console);
                // So consome o reporte quando houve morte:
                // checar sem morte (abrir projeto, aba
                // Build) nao pode calar a deteccao depois.
                SandboxBlackBox.REPORTED.add(SandboxBlackBox.safe(projectKey));
                died = true;
                boolean rotated = SandboxBlackBox.rotate(file);
                for (File candidate
                        : SandboxBlackBox.mirrorCandidates(projectKey)) {
                    SandboxBlackBox.rotate(candidate);
                }
                if (!rotated && file.isFile()) {
                    // Rotacao falhou: card aponta pro arquivo
                    // que existe de verdade, nao pro .prev
                    // que nao nasceu.
                    SandboxBlackBox.LastEnd end = SandboxBlackBox.LAST_END.get(
                            SandboxBlackBox.safe(projectKey));
                    if (end != null && !end.file.isFile()) {
                        SandboxBlackBox.LAST_END.put(SandboxBlackBox.safe(projectKey),
                                new SandboxBlackBox.LastEnd(end.projectKey,
                                        end.reason,
                                        end.processDied,
                                        end.lines, file,
                                        end.mirrorFile != null
                                                && end.mirrorFile
                                                        .isFile()
                                                ? end.mirrorFile
                                                : null,
                                        end.endedAtMs,
                                        end.sessionId));
                    }
                }
            }
        }
        emit(log, console);
        return died ? SandboxBlackBox.lastEnd(projectKey) : null;
    }

    static void emit(SandboxRunner.Log log,
                             List<String> console) {
        if (log == null) return;
        for (String line : console) log.onLog(line);
    }

    /** true se havia sessao morta sem FIM e reportou. */
    static boolean reportPreviousDeath(
            File file, String projectKey,
            List<String> console) {
        List<String> lines = SandboxBlackBox.readLines(file);
        // Principal e legivel recebem a mesma linha em
        // sequencia (ETAPA/FIM no legivel primeiro): morte
        // entre as duas escritas deixa um arquivo uma
        // linha atras. O mais longo e o mais avancado e
        // manda na deteccao — FIM so no legivel nao vira
        // morte falsa, ETAPA so no legivel nao se perde.
        for (File candidate : SandboxBlackBox.mirrorCandidates(projectKey)) {
            List<String> mirrorLines = SandboxBlackBox.readLines(candidate);
            if (mirrorLines.size() > lines.size()) {
                lines = mirrorLines;
            }
        }
        if (lines.isEmpty()) return false;
        // Ultimo INICIO depois do ultimo FIM = sessao
        // morta. FIM de sessao antiga no mesmo arquivo
        // (rotacao que falhou um dia) nao esconde a morte
        // da sessao seguinte.
        int lastStart = -1;
        int lastEnd = -1;
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).contains(" INICIO ")) {
                lastStart = i;
            }
            if (lines.get(i).contains(" FIM ")) {
                lastEnd = i;
            }
        }
        if (lastStart < 0 || lastEnd > lastStart) {
            return false;
        }
        // Sessao isolada viva em outro processo (:preview)
        // tambem esta sem FIM: ACTIVE e por processo e a
        // IDE nao enxerga o do :preview. Pid do INICIO vivo
        // (e nao o nosso) = rodando, nunca morte/rotacao.
        int sessionPid = sessionPidOf(lines);
        if (sessionPid > 0
                && sessionPid != android.os.Process.myPid()
                && processAlive(sessionPid)) {
            return false;
        }
        // Encerramento intencional marcado antes do
        // destroy e processo morto no meio do teardown:
        // fechamento manual, nao morte. LastEnd normal
        // (sem card/dialogo); arquivo fica pro botao
        // Caixa-preta e rotaciona no proximo begin, como
        // fim limpo com FIM.
        String manualReason = manualReasonOf(lines,
                lastStart);
        if (manualReason != null) {
            long manualEndedAt = file.lastModified();
            SandboxBlackBox.LAST_END.put(
                    SandboxBlackBox.safe(projectKey),
                    new SandboxBlackBox.LastEnd(
                            SandboxBlackBox.safe(projectKey),
                            manualReason, false,
                            SandboxBlackBox.relevantLines(
                                    lines, 6, false),
                            file.isFile() ? file : null,
                            null,
                            manualEndedAt > 0
                                    ? manualEndedAt
                                    : System
                                            .currentTimeMillis(),
                            sessionIdOfLines(lines)));
            return false;
        }
        File mirrorPrev = null;
        for (File candidate : SandboxBlackBox.mirrorCandidates(projectKey)) {
            File prev = SandboxBlackBox.prevOf(candidate);
            if (prev.isFile()) { mirrorPrev = prev; break; }
            if (candidate.isFile() && mirrorPrev == null) {
                // Espelho da sessao morta ainda nao rotacionou:
                // depois da rotacao ele vira este .prev.log.
                mirrorPrev = prev;
            }
        }
        long endedAt = file.lastModified();
        String deathStage = lastStageOf(lines);
        SandboxBlackBox.LAST_END.put(SandboxBlackBox.safe(projectKey), new SandboxBlackBox.LastEnd(
                SandboxBlackBox.safe(projectKey),
                "processo caiu sem encerrar"
                        + (deathStage == null ? ""
                                : " durante: " + deathStage)
                        + " (OOM, crash nativo, System.exit"
                        + " ou sistema)",
                true, SandboxBlackBox.relevantLines(lines, 6, true),
                SandboxBlackBox.prevOf(file), mirrorPrev,
                endedAt > 0 ? endedAt
                        : System.currentTimeMillis(),
                sessionIdOfLines(lines)));
        // Console enxuto: motivo + onde esta o detalhe.
        // Ultimos eventos continuam no card (LastEnd) e
        // integrais no arquivo; despejar 15 linhas aqui
        // duplicava card/dialogo a cada deteccao.
        console.add("Sessão anterior do preview morreu sem "
                + "encerrar"
                + (deathStage == null ? ""
                        : " durante: " + deathStage)
                + " (OOM, crash nativo, System.exit ou "
                + "sistema)");
        console.add("Caixa-preta completa: "
                + (mirrorPrev != null
                        ? mirrorPrev.getAbsolutePath()
                        : SandboxBlackBox.prevOf(file).getAbsolutePath()));
        return true;
    }

    /**
     * Reconstroi o LastEnd do arquivo: sessao isolada
     * encerra no :preview e o LAST_END em memoria da IDE
     * nunca nasce — o card le daqui. Sessao viva em outro
     * processo (pid do INICIO vivo) nao vira card de morte.
     * Card dispensado nao volta. Nunca escreve/rotaciona:
     * quem rotaciona morte e checkPreviousDeath/begin.
     */
    public static SandboxBlackBox.LastEnd refreshLastEnd(Context host,
                                         String projectKey) {
        synchronized (SandboxBlackBox.LOCK) {
            if (SandboxBlackBox.ACTIVE.contains(SandboxBlackBox.safe(projectKey))) {
                return null;
            }
            File file = SandboxBlackBox.fileFor(host, projectKey);
            List<String> lines = SandboxBlackBox.readLines(file);
            File mirror = null;
            long endedAt = file.isFile()
                    ? file.lastModified() : 0;
            for (File candidate
                    : SandboxBlackBox.mirrorCandidates(projectKey)) {
                List<String> mirrorLines =
                        SandboxBlackBox.readLines(candidate);
                if (mirrorLines.size() > lines.size()) {
                    lines = mirrorLines;
                }
                if (mirror == null && candidate.isFile()) {
                    mirror = candidate;
                }
                if (candidate.isFile()) {
                    endedAt = Math.max(endedAt,
                            candidate.lastModified());
                }
            }
            int lastStart = -1;
            int lastEnd = -1;
            for (int i = 0; i < lines.size(); i++) {
                if (lines.get(i).contains(" INICIO ")) {
                    lastStart = i;
                }
                if (lines.get(i).contains(" FIM ")) {
                    lastEnd = i;
                }
            }
            if (lastStart < 0) return SandboxBlackBox.LAST_END.get(
                    SandboxBlackBox.safe(projectKey));
            String manualReason = lastEnd < lastStart
                    ? manualReasonOf(lines, lastStart)
                    : null;
            boolean died = lastEnd < lastStart
                    && manualReason == null;
            if (died) {
                int sessionPid = sessionPidOf(lines);
                if (sessionPid > 0 && sessionPid
                        != android.os.Process.myPid()
                        && processAlive(sessionPid)) {
                    return null;
                }
            }
            String reason;
            if (manualReason != null) {
                reason = manualReason;
            } else if (!died) {
                reason = fimReasonOf(lines.get(lastEnd));
            } else {
                String deathStage = lastStageOf(lines);
                reason = "processo caiu sem encerrar"
                        + (deathStage == null ? ""
                                : " durante: " + deathStage)
                        + " (OOM, crash nativo, System.exit"
                        + " ou sistema)";
            }
            if (endedAt <= 0) {
                endedAt = System.currentTimeMillis();
            }
            if (!died && endedAt < SandboxBlackBox.PROCESS_STARTED_AT) {
                // Fim limpo de antes desta abertura da IDE:
                // historico na caixa-preta, sem card novo.
                // Morte sem FIM sempre reporta (recuperacao).
                return SandboxBlackBox.LAST_END.get(SandboxBlackBox.safe(projectKey));
            }
            String dismissed = SandboxBlackBox.DISMISSED.get(
                    SandboxBlackBox.safe(projectKey));
            if (dismissed != null && dismissed.equals(
                    endedAt + "|" + reason)) {
                return null;
            }
            SandboxBlackBox.LastEnd current = SandboxBlackBox.LAST_END.get(SandboxBlackBox.safe(projectKey));
            if (current != null
                    && current.endedAtMs > endedAt) {
                return current;
            }
            SandboxBlackBox.LastEnd end = new SandboxBlackBox.LastEnd(SandboxBlackBox.safe(projectKey),
                    reason, died,
                    SandboxBlackBox.relevantLines(lines, 6, died),
                    file.isFile() ? file : mirror, mirror,
                    endedAt, sessionIdOfLines(lines));
            SandboxBlackBox.LAST_END.put(SandboxBlackBox.safe(projectKey), end);
            return end;
        }
    }

    /** Motivo do marcador de encerramento intencional
     *  gravado antes do destroy do guest (back/finish na
     *  raiz, parada pedida, troca), ou null. So vale
     *  depois do ultimo INICIO: marcador de sessao
     *  antiga nao esconde morte da nova. Processo que
     *  morre durante esse teardown (guest nativo no
     *  onDestroy) e fechamento manual, nao crash. */
    static String manualReasonOf(List<String> lines,
                                 int lastStart) {
        String found = null;
        for (int i = Math.max(0, lastStart);
                i < lines.size(); i++) {
            String line = lines.get(i);
            int at = line.indexOf(
                    " ENCERRAMENTO MANUAL ");
            if (at >= 0) {
                found = line.substring(at + 21).trim();
            }
        }
        return found == null || found.isEmpty()
                ? null : found;
    }

    /** Marcador manual da sessao atual no arquivo, pra
     *  IDE classificar a morte do :preview na hora em
     *  que o binder cai, sem esperar reabertura. */
    public static String manualEndReason(Context host,
                                         String projectKey) {
        synchronized (SandboxBlackBox.LOCK) {
            File file = SandboxBlackBox.fileFor(host,
                    projectKey);
            List<String> lines = SandboxBlackBox
                    .readLines(file);
            for (File candidate : SandboxBlackBox
                    .mirrorCandidates(projectKey)) {
                List<String> mirrorLines = SandboxBlackBox
                        .readLines(candidate);
                if (mirrorLines.size() > lines.size()) {
                    lines = mirrorLines;
                }
            }
            int lastStart = -1;
            for (int i = 0; i < lines.size(); i++) {
                if (lines.get(i).contains(" INICIO ")) {
                    lastStart = i;
                }
            }
            if (lastStart < 0) return null;
            return manualReasonOf(lines, lastStart);
        }
    }

    /** Motivo da linha FIM, sem o heap do fim. */
    static String fimReasonOf(String line) {
        int at = line.indexOf(" FIM ");
        String rest = at >= 0
                ? line.substring(at + 5).trim() : line.trim();
        int heap = rest.indexOf(" · heap");
        if (heap >= 0) rest = rest.substring(0, heap);
        return rest.isEmpty() ? "sessao encerrada" : rest;
    }

    /** Pid gravado no ultimo INICIO, ou -1. */
    static int sessionPidOf(List<String> lines) {
        for (int i = lines.size() - 1; i >= 0; i--) {
            String line = lines.get(i);
            int at = line.indexOf(" INICIO ");
            if (at < 0) continue;
            int pidAt = line.indexOf("pid ", at);
            if (pidAt < 0) return -1;
            int from = pidAt + 4;
            int to = from;
            while (to < line.length()
                    && Character.isDigit(line.charAt(to))) {
                to++;
            }
            try {
                return Integer.parseInt(
                        line.substring(from, to));
            } catch (Throwable e) {
                return -1;
            }
        }
        return -1;
    }

    /** Pid vivo de verdade: sinal 0 (mesmo uid) + cmdline
     *  conferindo que nao e pid reaproveitado por outro
     *  app. Na duvida, vivo (nao rotaciona sessao alheia). */
    static boolean processAlive(int pid) {
        try {
            java.io.File cmdline = new java.io.File(
                    "/proc/" + pid + "/cmdline");
            if (cmdline.isFile()) {
                String text = SandboxBlackBox.readLogText(cmdline)
                        .replace('\0', ' ').trim();
                if (!text.isEmpty()
                        && !text.contains("com.opus.ide")) {
                    return false;
                }
                if (!text.isEmpty()) return true;
            }
        } catch (Throwable ignored) {}
        try {
            Os.kill(pid, 0);
            return true;
        } catch (Throwable e) {
            String message = String.valueOf(e);
            // EPERM = existe mas nao e nosso; ESRCH = morreu.
            return message.contains("EPERM")
                    || message.contains("Operation not"
                            + " permitted");
        }
    }

    /**
     * Razao oficial da saida do processo do preview
     * (ActivityManager.getHistoricalProcessExitReasons,
     * API 30+, por reflexao pra minSdk 26): grava na
     * caixa-preta (principal + espelho do projeto) e no
     * card. Casa pelo pid do INICIO da sessao; sem pid,
     * aceita o :preview mais recente na janela do arquivo.
     * Dedupe pela marca com o timestamp da saida.
     */
    public static String noteHistoricalExitReason(
            Context host, String projectKey,
            SandboxRunner.Log log) {
        List<String> console = new ArrayList<String>();
        String line;
        synchronized (SandboxBlackBox.LOCK) {
            line = noteHistoricalExitLocked(host, projectKey,
                    console);
        }
        emit(log, console);
        return line;
    }

    static String noteHistoricalExitLocked(
            Context host, String projectKey,
            List<String> console) {
        try {
            if (android.os.Build.VERSION.SDK_INT < 30) {
                return null;
            }
            File file = SandboxBlackBox.fileFor(host, projectKey);
            List<String> lines = SandboxBlackBox.readLines(file);
            long fileAt = file.isFile()
                    ? file.lastModified() : 0;
            for (File candidate
                    : SandboxBlackBox.mirrorCandidates(projectKey)) {
                List<String> mirrorLines =
                        SandboxBlackBox.readLines(candidate);
                if (mirrorLines.size() > lines.size()) {
                    lines = mirrorLines;
                }
                if (candidate.isFile()) {
                    fileAt = Math.max(fileAt,
                            candidate.lastModified());
                }
            }
            if (lines.isEmpty() || fileAt <= 0) return null;
            int sessionPid = sessionPidOf(lines);
            android.app.ActivityManager am =
                    (android.app.ActivityManager) host
                            .getSystemService(
                                    Context.ACTIVITY_SERVICE);
            if (am == null) return null;
            java.lang.reflect.Method method =
                    android.app.ActivityManager.class
                            .getMethod(
                                    "getHistoricalProcess"
                                            + "ExitReasons",
                                    String.class, int.class,
                                    int.class);
            Object result = method.invoke(am,
                    host.getPackageName(), 0, 16);
            if (!(result instanceof java.util.List)) {
                return null;
            }
            String best = null;
            long bestAt = -1;
            for (Object info : (java.util.List<?>) result) {
                if (info == null) continue;
                Class<?> type = info.getClass();
                int pid = ((Number) type.getMethod("getPid")
                        .invoke(info)).intValue();
                int reason = ((Number) type
                        .getMethod("getReason")
                        .invoke(info)).intValue();
                long at = ((Number) type
                        .getMethod("getTimestamp")
                        .invoke(info)).longValue();
                String process = String.valueOf(type
                        .getMethod("getProcessName")
                        .invoke(info));
                Object description = type
                        .getMethod("getDescription")
                        .invoke(info);
                if (!PreviewProtocol
                        .exitReasonIsDeath(reason)) {
                    continue;
                }
                boolean sameSession = sessionPid > 0
                        && pid == sessionPid;
                boolean previewProcess = process != null
                        && process.endsWith(":preview");
                if (!sameSession && !previewProcess) {
                    continue;
                }
                // Janela do arquivo: heartbeat grava a cada
                // ~2s, morte fica perto do mtime. Saida
                // antiga de outra sessao nao entra.
                if (Math.abs(at - fileAt) > 180000L) {
                    continue;
                }
                if (at <= bestAt) continue;
                String marker = "saida do processo (sistema)"
                        + " @" + at;
                boolean already = false;
                for (String existing : lines) {
                    if (existing.contains(marker)) {
                        already = true;
                        break;
                    }
                }
                if (already) return null;
                bestAt = at;
                best = marker + ": "
                        + PreviewProtocol
                                .exitReasonName(reason)
                        + " · processo " + process
                        + " · pid " + pid
                        + (description == null
                                || String.valueOf(description)
                                        .isEmpty()
                                ? ""
                                : " · " + description);
            }
            if (best == null) return null;
            String stamped = SandboxBlackBox.stamp() + " " + best + "\n";
            try { SandboxBlackBox.appendLine(file, stamped); }
            catch (Throwable ignored) {}
            for (File candidate
                    : SandboxBlackBox.mirrorCandidates(projectKey)) {
                if (candidate.isFile()) {
                    try { SandboxBlackBox.appendLine(candidate, stamped); }
                    catch (Throwable ignored) {}
                }
            }
            console.add("Caixa-preta: " + best);
            SandboxBlackBox.LastEnd end = SandboxBlackBox.LAST_END.get(SandboxBlackBox.safe(projectKey));
            if (end != null
                    && !end.reason.contains("sistema:")) {
                List<String> endLines =
                        new ArrayList<String>(end.lines);
                endLines.add(stamped.trim());
                while (endLines.size() > 7) {
                    endLines.remove(0);
                }
                SandboxBlackBox.LAST_END.put(SandboxBlackBox.safe(projectKey), new SandboxBlackBox.LastEnd(
                        end.projectKey,
                        end.reason + " · sistema: "
                                + best.substring(
                                        best.indexOf(": ") + 2),
                        end.processDied, endLines, end.file,
                        end.mirrorFile, end.endedAtMs,
                        end.sessionId));
            }
            return best;
        } catch (Throwable e) {
            // API ausente/recusada nao cala a morte: o card
            // ja tem etapa + ultimas linhas da caixa-preta.
            android.util.Log.i("OpusSandbox",
                    "razao historica de saida indisponivel: "
                            + e);
            return null;
        }
    }

    /** Ultima ETAPA gravada (ou heartbeat com etapa). */
    static String lastStageOf(List<String> lines) {
        for (int i = lines.size() - 1; i >= 0; i--) {
            String line = lines.get(i);
            int etapa = line.indexOf(" ETAPA ");
            if (etapa >= 0) {
                return line.substring(etapa + 7).trim();
            }
            int heart = line.indexOf("heartbeat · etapa: ");
            if (heart >= 0) {
                String rest = line.substring(heart + 19);
                int heap = rest.indexOf(" · heap");
                return (heap >= 0
                        ? rest.substring(0, heap) : rest).trim();
            }
        }
        return null;
    }

    /** Id da ultima sessao nas linhas (do INICIO dela). */
    static String sessionIdOfLines(List<String> lines) {
        String found = null;
        for (String line : lines) {
            String id = LogFormat.sessionIdOf(line);
            if (id != null && line.contains(" INICIO ")) {
                found = id;
            }
        }
        if (found != null) return found;
        for (int i = lines.size() - 1; i >= 0; i--) {
            String id = LogFormat.sessionIdOf(lines.get(i));
            if (id != null) return id;
        }
        return null;
    }
}
