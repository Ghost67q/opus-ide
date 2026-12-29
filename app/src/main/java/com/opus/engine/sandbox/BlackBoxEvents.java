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
 * Sessao viva da caixa-preta: inicio, eventos,
 * etapa, heartbeat, espelho e fim limpo (FIM).
 */
final class BlackBoxEvents {

    private BlackBoxEvents() {}

    /**
     * Comeca uma sessao nova: se a anterior morreu sem FIM,
     * reporta no log antes de rotacionar os arquivos dela
     * pra .prev.log (principal e espelho). Retorna o
     * arquivo principal da sessao nova e loga no console o
     * caminho final do espelho legivel.
     */
    public static File begin(Context host, String projectKey,
                             SandboxRunner.Log log) {
        List<String> console = new ArrayList<String>();
        File file;
        synchronized (SandboxBlackBox.LOCK) {
            file = SandboxBlackBox.fileFor(host, projectKey);
            // Sessao viva no mesmo arquivo (begin sem end:
            // relancamento/falha no meio): fecha a anterior
            // com FIM antes de rotacionar. Sem isto a nova
            // rotacao truncava a sessao em andamento e o
            // log parecia cortado no meio (ex.: terminando
            // em "provider inicializado").
            SandboxBlackBox.Session live = SandboxBlackBox.SESSIONS.get(file.getAbsolutePath());
            if (live != null && !live.ended) {
                endLocked(file, projectKey,
                        "sessao anterior substituida por nova"
                                + " execucao sem encerrar");
            }
            SandboxBlackBox.reportPreviousDeath(file, projectKey, console);
            // Sessao nova comeca: card do fim anterior some.
            SandboxBlackBox.LAST_END.remove(SandboxBlackBox.safe(projectKey));
            String rotationNote = null;
            if (!SandboxBlackBox.rotate(file) && file.isFile()
                    && file.length() > 0) {
                // Rotacao da principal falhou e o arquivo
                // velho ficou: sessao nova em arquivo novo,
                // nunca append misturando as duas (INICIO/
                // FIM da velha escondiam morte da nova).
                File fresh = new File(file.getParent(),
                        SandboxBlackBox.safe(projectKey) + "-"
                                + System.currentTimeMillis()
                                + ".log");
                rotationNote = "rotacao da caixa-preta"
                        + " principal falhou (" + file
                                .getAbsolutePath()
                        + " preservado); sessao nova em "
                        + fresh.getAbsolutePath();
                file = fresh;
            }
            SandboxBlackBox.Session session = new SandboxBlackBox.Session();
            session.key = SandboxBlackBox.safe(projectKey);
            session.sessionId =
                    LogFormat.newSessionId("preview");
            session.file = file;
            session.mirrorCandidates =
                    SandboxBlackBox.mirrorCandidates(projectKey);
            session.mirrorBlocked = new boolean[
                    session.mirrorCandidates.size()];
            for (int i = 0;
                    i < session.mirrorCandidates.size(); i++) {
                File candidate = session.mirrorCandidates.get(i);
                if (i == 0 && SandboxBlackBox.projectMirrorFile(projectKey)
                        != null) {
                    SandboxBlackBox.ensureProjectBlackBoxDir(candidate);
                }
                if (!SandboxBlackBox.rotate(candidate)
                        && candidate.isFile()
                        && candidate.length() > 0) {
                    // Rotacao falhou e o arquivo velho ficou:
                    // nao misturar sessao nova com a anterior.
                    session.mirrorBlocked[i] = true;
                }
            }
            SandboxBlackBox.SESSIONS.put(file.getAbsolutePath(), session);
            SandboxBlackBox.RETIRED.remove(file.getAbsolutePath());
            SandboxBlackBox.ENDED_FILES.remove(file.getAbsolutePath());
            SandboxBlackBox.ACTIVE.add(SandboxBlackBox.safe(projectKey));
            SandboxBlackBox.REPORTED.remove(SandboxBlackBox.safe(projectKey));
            File projectDir = SandboxBlackBox.PROJECT_DIRS.get(
                    SandboxBlackBox.safe(projectKey));
            eventLocked(file, "INICIO sessao de preview · pid "
                    + android.os.Process.myPid()
                    + " · " + SandboxBlackBox.heapLine()
                    + (projectDir == null ? ""
                            : " · projeto "
                                    + projectDir
                                            .getAbsolutePath()));
            if (rotationNote != null) {
                eventLocked(file, rotationNote);
                console.add("Caixa-preta: " + rotationNote);
            }
            eventLocked(file, "caixa-preta principal: "
                    + file.getAbsolutePath());
            if (session.mirrorFile != null) {
                // Caminho fica gravado no arquivo; no
                // console era 1 linha explicativa por
                // launch. Quem precisa abre pelo card/
                // dialogo da caixa-preta.
                eventLocked(file, "caixa-preta do projeto: "
                        + session.mirrorFile.getAbsolutePath());
            } else {
                eventLocked(file, "caixa-preta do projeto"
                        + " indisponivel: "
                        + session.lastMirrorError);
                console.add("Caixa-preta do projeto"
                        + " indisponível ("
                        + session.lastMirrorError
                        + ") · só em " + file.getAbsolutePath());
            }
            // Heartbeat em thread propria desde o INICIO
            // (preparacao inclusa), nao no mainHandler: o
            // launch roda sincrono na thread principal e
            // heartbeat postado nela nunca disparava
            // durante provider/Application/tela — o log
            // parava no ultimo passo concluido, sem heap
            // nem etapa do passo que matou o processo.
            startHeartbeatLocked(session);
        }
        SandboxBlackBox.emit(log, console);
        return file;
    }

    /** Fim limpo da sessao: sem esta linha, a proxima
     *  abertura trata a sessao como morte do processo.
     *  Guarda o LastEnd (motivo real + linhas relevantes)
     *  pro card da aba Build. */
    public static void end(File file, String projectKey,
                           String reason) {
        synchronized (SandboxBlackBox.LOCK) {
            endLocked(file, projectKey, reason);
        }
    }

    /** FIM idempotente: stop+crash+falha chamando end()
     *  duas vezes nao duplica a linha FIM, nao troca o
     *  motivo do primeiro fechamento e nao deixa o
     *  legivel sem FIM (antes, end() sem sessao viva
     *  gravava so na principal). */
    static void endLocked(File file,
                                  String projectKey,
                                  String reason) {
        if (file == null) return;
        String path = file.getAbsolutePath();
        SandboxBlackBox.Session session = SandboxBlackBox.SESSIONS.get(path);
        if (session == null) session = SandboxBlackBox.RETIRED.get(path);
        if (SandboxBlackBox.ENDED_FILES.contains(path)
                || (session != null && session.ended)) {
            return;
        }
        SandboxBlackBox.ENDED_FILES.add(path);
        if (session != null) session.ended = true;
        if (session != null && session.heartbeat != null) {
            // Tick confere ended sob LOCK: heartbeat nunca
            // escreve depois do FIM.
            session.heartbeat.interrupt();
            session.heartbeat = null;
        }
        String realReason = extractReason(session, reason);
        String fim = "FIM " + realReason + " · " + SandboxBlackBox.heapLine();
        if (session != null) {
            // FIM no legivel primeiro, depois principal:
            // morte entre as escritas nao esconde o fim
            // de quem le o arquivo do projeto.
            eventLocked(file, fim, true);
        } else {
            // Sem sessao neste processo (end direto): FIM
            // na principal e nos legiveis que ja existem,
            // sem criar arquivo novo do nada.
            String tag = LogFormat.tag(
                    SandboxBlackBox.sessionIdOfLines(SandboxBlackBox.readLines(file)));
            String line = SandboxBlackBox.stamp()
                    + (tag.isEmpty() ? " " : " " + tag + " ")
                    + fim + "\n";
            try { SandboxBlackBox.appendLine(file, line); }
            catch (Throwable ignored) {}
            for (File candidate
                    : SandboxBlackBox.mirrorCandidates(projectKey)) {
                if (candidate.isFile()) {
                    try { SandboxBlackBox.appendLine(candidate, line); }
                    catch (Throwable ignored) {}
                }
            }
        }
        List<String> recent = session == null
                ? Collections.<String>emptyList()
                : session.recent;
        File mirror = session == null ? null
                : session.mirrorFile;
        if (mirror == null) {
            for (File candidate
                    : SandboxBlackBox.mirrorCandidates(projectKey)) {
                if (candidate.isFile()) {
                    mirror = candidate;
                    break;
                }
            }
        }
        SandboxBlackBox.LAST_END.put(SandboxBlackBox.safe(projectKey), new SandboxBlackBox.LastEnd(
                SandboxBlackBox.safe(projectKey), realReason, false,
                SandboxBlackBox.relevantLines(recent, 6, false), file,
                mirror, System.currentTimeMillis(),
                session == null
                        ? SandboxBlackBox.sessionIdOfLines(SandboxBlackBox.readLines(file))
                        : session.sessionId));
        SandboxBlackBox.ACTIVE.remove(SandboxBlackBox.safe(projectKey));
        SandboxBlackBox.SESSIONS.remove(path);
        if (session != null) SandboxBlackBox.RETIRED.put(path, session);
    }

    /** Motivo real: o generico do stop interno perde pra
     *  linha "Preview encerrado: ..." ja gravada. */
    static String extractReason(SandboxBlackBox.Session session,
                                        String reason) {
        boolean generic = reason == null
                || reason.trim().isEmpty()
                || reason.contains("motivo acima")
                || reason.contains("stop interno");
        if (!generic) return reason;
        if (session != null) {
            for (int i = session.recent.size() - 1; i >= 0; i--) {
                String line = session.recent.get(i);
                int at = line.indexOf("Preview encerrado: ");
                if (at >= 0) {
                    return line.substring(at
                            + "Preview encerrado: ".length());
                }
            }
        }
        return reason == null || reason.trim().isEmpty()
                ? "sessao encerrada" : reason;
    }

    /** Ultimo encerramento pro card (null = nada a mostrar). */
    public static SandboxBlackBox.LastEnd lastEnd(String projectKey) {
        synchronized (SandboxBlackBox.LOCK) {
            return SandboxBlackBox.LAST_END.get(SandboxBlackBox.safe(projectKey));
        }
    }

    /** Card dispensado pelo usuario: nao volta neste
     *  processo (morte ja rotacionou pra .prev.log). */
    public static void dismissLastEnd(String projectKey) {
        synchronized (SandboxBlackBox.LOCK) {
            SandboxBlackBox.LastEnd end = SandboxBlackBox.LAST_END.remove(SandboxBlackBox.safe(projectKey));
            if (end != null) {
                SandboxBlackBox.DISMISSED.put(SandboxBlackBox.safe(projectKey),
                        end.endedAtMs + "|" + end.reason);
            }
        }
    }

    /** Evento sincronizado nos dois arquivos (append +
     *  fsync): processo morto no instante seguinte nao
     *  perde a linha em nenhum deles. Nunca lanca. */
    public static void event(File file, String message) {
        synchronized (SandboxBlackBox.LOCK) {
            eventLocked(file, message);
        }
    }

    /**
     * Etapa em andamento, gravada (append+fsync nos dois
     * arquivos, legivel primeiro) ANTES de executar o
     * passo: provider/Application/tela que mata o
     * processo (OOM, crash nativo, System.exit, hang
     * morto pelo sistema) deixa o nome dele como ultima
     * linha, nao o do passo anterior concluido. O
     * heartbeat repete a etapa a cada ~2s.
     */
    public static void stage(File file, String stage) {
        if (file == null || stage == null) return;
        synchronized (SandboxBlackBox.LOCK) {
            SandboxBlackBox.Session session = SandboxBlackBox.SESSIONS.get(
                    file.getAbsolutePath());
            if (session != null) session.lastStage = stage;
            eventLocked(file, "ETAPA " + stage, true);
        }
    }

    /** Heartbeat fora da thread principal, desde o
     *  begin(): launch sincrono (provider/Application/
     *  onCreate) bloqueia o main looper e heartbeat
     *  postado nele nao roda justamente no trecho de
     *  risco. TCCL da IDE: thread do guest nao e, o
     *  stop nao a interrompe como residuo do guest. */
    static void startHeartbeatLocked(
            final SandboxBlackBox.Session session) {
        if (session.heartbeat != null) return;
        Thread thread = new Thread(new Runnable() {
            @Override public void run() {
                while (true) {
                    try {
                        Thread.sleep(2000);
                    } catch (InterruptedException e) {
                        return;
                    }
                    synchronized (SandboxBlackBox.LOCK) {
                        if (session.ended
                                || SandboxBlackBox.SESSIONS.get(session.file
                                        .getAbsolutePath())
                                        != session) {
                            return;
                        }
                        eventLocked(session.file,
                                "heartbeat · etapa: "
                                        + session.lastStage
                                        + " · " + SandboxBlackBox.heapLine());
                    }
                }
            }
        }, "opus-blackbox-heartbeat");
        thread.setDaemon(true);
        thread.setPriority(Thread.MIN_PRIORITY + 1);
        thread.setContextClassLoader(
                SandboxBlackBox.class.getClassLoader());
        session.heartbeat = thread;
        thread.start();
    }

    static void eventLocked(File file, String message) {
        eventLocked(file, message, false);
    }

    static void eventLocked(File file, String message,
                                    boolean mirrorFirst) {
        if (file == null || message == null) return;
        // Sessao viva ou aposentada: evento tardio
        // (shutdown hook, log durante o stop depois do
        // FIM) alcanca os dois arquivos, nao so a
        // principal atras do scoped storage.
        SandboxBlackBox.Session session = SandboxBlackBox.SESSIONS.get(file.getAbsolutePath());
        if (session == null) {
            session = SandboxBlackBox.RETIRED.get(file.getAbsolutePath());
        }
        // Formato: HH:mm:ss.SSS [preview-...] mensagem.
        // Sem sessao conhecida (log antigo/evento solto),
        // so a hora, como antes.
        String tag = session == null ? ""
                : LogFormat.tag(session.sessionId);
        String line = SandboxBlackBox.stamp()
                + (tag.isEmpty() ? " " : " " + tag + " ")
                + message.replace('\n', ' ') + "\n";
        if (session != null) {
            session.recent.add(line.trim());
            while (session.recent.size() > 60) {
                session.recent.remove(0);
            }
        }
        if (mirrorFirst && session != null) {
            appendMirror(session, line);
        }
        try {
            SandboxBlackBox.appendLine(file, line);
        } catch (Throwable e) {
            // Principal falhou: o legivel registra, nunca
            // silencio (antes o catch engolia a linha).
            if (session != null
                    && !session.principalFailureNoted) {
                session.principalFailureNoted = true;
                appendMirror(session, SandboxBlackBox.stamp() + " "
                        + LogFormat.tag(session.sessionId)
                        + " PRINCIPAL INDISPONIVEL: "
                        + file.getAbsolutePath() + ": " + e
                        + " · caixa-preta so no arquivo"
                        + " do projeto\n");
            }
        }
        if (!mirrorFirst && session != null) {
            appendMirror(session, line);
        }
    }

    /** Mesma linha no legivel, com fallback projeto ->
     *  OpusProjects. Falha total vira nota na principal
     *  (1x), nunca silencio. */
    static void appendMirror(SandboxBlackBox.Session session,
                                     String line) {
        while (session.mirrorIndex
                < session.mirrorCandidates.size()) {
            int index = session.mirrorIndex;
            File candidate = session.mirrorCandidates.get(index);
            if (session.mirrorBlocked[index]) {
                session.lastMirrorError = candidate
                        .getAbsolutePath()
                        + ": rotacao da sessao anterior falhou";
                session.mirrorIndex++;
                continue;
            }
            try {
                SandboxBlackBox.appendLine(candidate, line);
                if (session.mirrorFile != candidate) {
                    boolean switched = session.mirrorFile != null
                            || index > 0;
                    session.mirrorFile = candidate;
                    if (switched) {
                        String note = SandboxBlackBox.stamp() + " "
                                + LogFormat.tag(session.sessionId)
                                + " caixa-preta alternativa"
                                + " ativa: "
                                + candidate.getAbsolutePath()
                                + " (candidato anterior"
                                + " indisponivel)\n";
                        try { SandboxBlackBox.appendLine(candidate, note); }
                        catch (Throwable ignored) {}
                        try { SandboxBlackBox.appendLine(session.file, note); }
                        catch (Throwable ignored) {}
                    }
                }
                return;
            } catch (Throwable e) {
                session.lastMirrorError = candidate
                        .getAbsolutePath() + ": " + e;
                session.mirrorFile = null;
                session.mirrorIndex++;
            }
        }
        if (!session.mirrorFailureNoted) {
            session.mirrorFailureNoted = true;
            try {
                SandboxBlackBox.appendLine(session.file, SandboxBlackBox.stamp() + " "
                        + LogFormat.tag(session.sessionId)
                        + " CAIXA-PRETA DO PROJETO"
                        + " INDISPONIVEL: "
                        + session.lastMirrorError
                        + " · caixa-preta so em "
                        + session.file.getAbsolutePath() + "\n");
            } catch (Throwable ignored) {}
        }
    }

    /**
     * Id da sessao de preview viva neste processo pro
     * projeto, ou null. Pra status correlacionar a sessao
     * com a caixa-preta/Logger sem reler arquivo.
     */
    public static String currentSessionId(String projectKey) {
        synchronized (SandboxBlackBox.LOCK) {
            for (SandboxBlackBox.Session session : SandboxBlackBox.SESSIONS.values()) {
                if (SandboxBlackBox.safe(projectKey).equals(session.key)
                        && !session.ended) {
                    return session.sessionId;
                }
            }
            return null;
        }
    }
}
