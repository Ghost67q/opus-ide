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
 * Caixa-preta da sessao de preview: log persistente em
 * arquivo, gravado e sincronizado (fsync) a cada evento.
 *
 * O console do preview vive so em memoria: se o processo
 * inteiro morre (OOM do heap compartilhado, crash nativo,
 * System.exit do guest, sistema matando o processo), o
 * motivo morre junto e o fechamento parece silencioso.
 * Aqui cada evento importante (inicio, Application, tela
 * aberta/encerrada, contencao, erro, heartbeat com heap,
 * motivo de fim) vai pro arquivo na hora. Sessao que
 * termina direito grava a linha FIM; sessao anterior sem
 * FIM = processo caiu no meio, e a proxima abertura
 * mostra as ultimas linhas no console e no card da aba
 * Build.
 *
 * Dois arquivos, mesma linha, append+fsync nos dois a
 * cada evento:
 *  - principal: Android/data/com.opus.ide/files/
 *    preview-blackbox/<projeto>.log (external da IDE);
 *  - legivel, baseado na execucao do projeto atual:
 *    <pasta do projeto>/.opus/preview-blackbox.log, que
 *    o Termux/MCP e qualquer gerenciador leem (a
 *    principal fica atras do scoped storage de
 *    Android/data e nem o Termux le). A pasta .opus
 *    nasce com .gitignore proprio ("*"): log de preview
 *    nao entra no git do projeto. Download nao e mais
 *    usado nem tocado (logs antigos de la ficam como
 *    estao, sao do usuario).
 * Se a pasta do projeto nao foi registrada ou nao
 * escreve, o legivel cai pra /storage/emulated/0/
 * OpusProjects/opus-preview-blackbox-<projeto>.log
 * (area da IDE por projeto, fora de Download); se os
 * dois falharem, a falha fica registrada na principal
 * e no console, nunca calada.
 * Rotacao preserva duas sessoes anteriores nos dois
 * arquivos: .prev.log e .prev2.log. Sessao nova nunca
 * trunca a anterior: se rotacionar falhar, ela comeca
 * em arquivo novo e o fato fica logado.
 */
public final class SandboxBlackBox {

    /** Ultimo encerramento conhecido do projeto, pra UI
     *  mostrar o card sem depender do console. */
    public static final class LastEnd {
        public final String projectKey;
        /** Motivo curto (finish/back, crash, parada...). */
        public final String reason;
        /** true = sessao anterior sem FIM (processo caiu). */
        public final boolean processDied;
        /** Ultimas linhas relevantes (contencao/erro/fim). */
        public final List<String> lines;
        /** Arquivo principal (ou .prev.log, se morte). */
        public final File file;
        /** Legivel do projeto (.opus/ ou OpusProjects). */
        public final File mirrorFile;
        public final long endedAtMs;
        /** Id da sessao (preview-...), o mesmo de cada
         *  linha do arquivo; null em log antigo sem id. */
        public final String sessionId;

        LastEnd(String projectKey, String reason,
                boolean processDied, List<String> lines,
                File file, File mirrorFile, long endedAtMs) {
            this(projectKey, reason, processDied, lines, file,
                    mirrorFile, endedAtMs, null);
        }

        LastEnd(String projectKey, String reason,
                boolean processDied, List<String> lines,
                File file, File mirrorFile, long endedAtMs,
                String sessionId) {
            this.projectKey = projectKey;
            this.reason = reason;
            this.processDied = processDied;
            this.lines = lines;
            this.file = file;
            this.mirrorFile = mirrorFile;
            this.endedAtMs = endedAtMs;
            this.sessionId = sessionId;
        }
    }

    /** Sessao viva: espelho atual e linhas recentes. */
    static final class Session {
        String key;
        /** Id desta execucao, em cada linha do arquivo. */
        String sessionId;
        File file;
        List<File> mirrorCandidates =
                new ArrayList<File>();
        boolean[] mirrorBlocked = new boolean[0];
        int mirrorIndex;
        File mirrorFile;
        String lastMirrorError = "";
        boolean mirrorFailureNoted;
        boolean principalFailureNoted;
        boolean ended;
        /** Etapa em andamento (gravada ANTES de executar):
         *  morte no meio aponta o culpado, nao o anterior. */
        String lastStage = "inicio da sessao";
        Thread heartbeat;
        final List<String> recent = new ArrayList<String>();
    }

    static final Object LOCK = new Object();
    /** Chaves com sessao viva NESTE processo: arquivo sem
     *  FIM de sessao viva nao e morte, e so sessao rodando. */
    static final Set<String> ACTIVE =
            new HashSet<String>();
    /** Mortes ja reportadas neste processo (1x por projeto). */
    static final Set<String> REPORTED =
            new HashSet<String>();
    /** Nome legivel do projeto por chave (nome da pasta),
     *  registrado pela UI antes de iniciar/reabrir. */
    static final Map<String, String> LABELS =
            new HashMap<String, String>();
    /** Pasta do projeto por chave, registrada pela UI:
     *  e dela que sai o caminho legivel da caixa-preta
     *  (<projeto>/.opus/preview-blackbox.log). */
    static final Map<String, File> PROJECT_DIRS =
            new HashMap<String, File>();
    /** Sessao encerrada retida por arquivo: evento tardio
     *  (shutdown hook, log do stop depois do FIM) ainda
     *  alcanca o arquivo legivel, nao so a principal. */
    static final Map<String, Session> RETIRED =
            new HashMap<String, Session>();
    /** Arquivos ja fechados com FIM neste processo: end()
     *  repetido nao duplica FIM nem troca o motivo. */
    static final Set<String> ENDED_FILES =
            new HashSet<String>();
    static final Map<String, LastEnd> LAST_END =
            new HashMap<String, LastEnd>();
    /** Card dispensado (impressao endedAt+motivo): reler o
     *  arquivo (refreshLastEnd, sessao isolada encerrou em
     *  outro processo) nao ressuscita o card fechado. */
    static final Map<String, String> DISMISSED =
            new HashMap<String, String>();
    /** Sessoes vivas por caminho do arquivo principal. */
    static final Map<String, Session> SESSIONS =
            new HashMap<String, Session>();

    /** Inicio deste processo (IDE): fim limpo anterior a
     *  ele e historico, nao card novo a cada abertura. */
    static final long PROCESS_STARTED_AT =
            System.currentTimeMillis();

    SandboxBlackBox() {}

    public static File dirFor(Context host) { return BlackBoxFiles.dirFor(host); }

    public static File fileFor(Context host, String projectKey) { return BlackBoxFiles.fileFor(host, projectKey); }

    static String safe(String key) { return BlackBoxFiles.safe(key); }

    public static void registerProjectLabel(String projectKey,
    String label) { BlackBoxFiles.registerProjectLabel(projectKey, label); }

    public static void registerProjectDir(String projectKey,
    File projectDir) { BlackBoxFiles.registerProjectDir(projectKey, projectDir); }

    static File projectMirrorFile(String projectKey) { return BlackBoxFiles.projectMirrorFile(projectKey); }

    static void ensureProjectBlackBoxDir(File mirror) { BlackBoxFiles.ensureProjectBlackBoxDir(mirror); }

    static String mirrorName(String projectKey) { return BlackBoxFiles.mirrorName(projectKey); }

    static List<File> mirrorCandidates(
    String projectKey) { return BlackBoxFiles.mirrorCandidates(projectKey); }

    public static File mirrorFileFor(String projectKey) { return BlackBoxFiles.mirrorFileFor(projectKey); }

    static File prevOf(File file) { return BlackBoxFiles.prevOf(file); }

    static File prev2Of(File file) { return BlackBoxFiles.prev2Of(file); }

    static File siblingLog(File file, String suffix) { return BlackBoxFiles.siblingLog(file, suffix); }

    public static File begin(Context host, String projectKey,
    SandboxRunner.Log log) { return BlackBoxEvents.begin(host, projectKey, log); }

    public static LastEnd checkPreviousDeath(Context host,
    String projectKey,
    SandboxRunner.Log log) { return BlackBoxDeath.checkPreviousDeath(host, projectKey, log); }

    static void emit(SandboxRunner.Log log,
    List<String> console) { BlackBoxDeath.emit(log, console); }

    static boolean reportPreviousDeath(
    File file, String projectKey,
    List<String> console) { return BlackBoxDeath.reportPreviousDeath(file, projectKey, console); }

    static boolean rotate(File file) { return BlackBoxFiles.rotate(file); }

    static boolean moveFile(File from, File to) { return BlackBoxFiles.moveFile(from, to); }

    static void copyFile(File from, File to)
    throws IOException { BlackBoxFiles.copyFile(from, to); }

    public static void end(File file, String projectKey,
    String reason) { BlackBoxEvents.end(file, projectKey, reason); }

    static void endLocked(File file,
    String projectKey,
    String reason) { BlackBoxEvents.endLocked(file, projectKey, reason); }

    static String extractReason(Session session,
    String reason) { return BlackBoxEvents.extractReason(session, reason); }

    public static LastEnd lastEnd(String projectKey) { return BlackBoxEvents.lastEnd(projectKey); }

    public static void dismissLastEnd(String projectKey) { BlackBoxEvents.dismissLastEnd(projectKey); }

    public static LastEnd refreshLastEnd(Context host,
    String projectKey) { return BlackBoxDeath.refreshLastEnd(host, projectKey); }

    public static String manualEndReason(Context host,
    String projectKey) { return BlackBoxDeath.manualEndReason(host, projectKey); }

    static String fimReasonOf(String line) { return BlackBoxDeath.fimReasonOf(line); }

    static int sessionPidOf(List<String> lines) { return BlackBoxDeath.sessionPidOf(lines); }

    static boolean processAlive(int pid) { return BlackBoxDeath.processAlive(pid); }

    public static String noteHistoricalExitReason(
    Context host, String projectKey,
    SandboxRunner.Log log) { return BlackBoxDeath.noteHistoricalExitReason(host, projectKey, log); }

    static String noteHistoricalExitLocked(
    Context host, String projectKey,
    List<String> console) { return BlackBoxDeath.noteHistoricalExitLocked(host, projectKey, console); }

    public static void event(File file, String message) { BlackBoxEvents.event(file, message); }

    public static void stage(File file, String stage) { BlackBoxEvents.stage(file, stage); }

    static void startHeartbeatLocked(
    final Session session) { BlackBoxEvents.startHeartbeatLocked(session); }

    static String lastStageOf(List<String> lines) { return BlackBoxDeath.lastStageOf(lines); }

    static void eventLocked(File file, String message) { BlackBoxEvents.eventLocked(file, message); }

    static void eventLocked(File file, String message,
    boolean mirrorFirst) { BlackBoxEvents.eventLocked(file, message, mirrorFirst); }

    static void appendMirror(Session session,
    String line) { BlackBoxEvents.appendMirror(session, line); }

    static void appendLine(File file, String line)
    throws IOException { BlackBoxFiles.appendLine(file, line); }

    static void syncDir(File dir) { BlackBoxFiles.syncDir(dir); }

    public static String themeOriginLabel(int declaredTheme,
    int applicationTheme,
    int effectiveTheme) { return BlackBoxLogs.themeOriginLabel(declaredTheme, applicationTheme, effectiveTheme); }

    static List<String> relevantLines(
    List<String> lines, int max,
    boolean includeHeartbeat) { return BlackBoxLogs.relevantLines(lines, max, includeHeartbeat); }

    public static int deleteLogs(Context host,
    String projectKey) { return BlackBoxLogs.deleteLogs(host, projectKey); }

    static void addLogFamily(List<File> files,
    java.util.Set<String> targets, File file) { BlackBoxLogs.addLogFamily(files, targets, file); }

    static void addTarget(List<File> files,
    java.util.Set<String> targets, File file) { BlackBoxLogs.addTarget(files, targets, file); }

    static String liveStartLine(File file) { return BlackBoxLogs.liveStartLine(file); }

    public static String readLogText(File file) { return BlackBoxLogs.readLogText(file); }

    public static String heapLine() { return BlackBoxLogs.heapLine(); }

    static long mb(long bytes) { return BlackBoxLogs.mb(bytes); }

    static String stamp() { return BlackBoxLogs.stamp(); }

    static String sessionIdOfLines(List<String> lines) { return BlackBoxDeath.sessionIdOfLines(lines); }

    public static String currentSessionId(String projectKey) { return BlackBoxEvents.currentSessionId(projectKey); }

    static List<String> readLines(File file) { return BlackBoxFiles.readLines(file); }
}
