package com.opus.engine;

import android.content.Context;

import java.io.File;
import java.io.FileWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Logs em arquivo do projeto, dentro da IDE (nunca no
 * projeto do storage), em duas fontes separadas:
 *
 *  build (log.txt)           - saida do ultimo build,
 *                              como saiu no console, com
 *                              o id da execucao na 1a linha
 *  ide   (androidlogger.txt) - eventos da IDE sobre o
 *                              projeto (build ok/falhou),
 *                              uma linha por registro:
 *                              MM-dd HH:mm:ss L OpusIDE
 *                              [build-...]: mensagem
 *
 * O log do aplicativo em execucao e outra fonte (app,
 * DebugInjector/opus-debug) e a sessao de preview tem a
 * caixa-preta propria (SandboxBlackBox). Nunca logcat,
 * nunca Shizuku. Formato/id: LogFormat, mapa: docs/LOGS.md.
 */
public final class AndroidLogger {

    private AndroidLogger() {}

    private static final Object LOCK = new Object();

    public static File buildLogFile(Context ctx, File projectDir) {
        return new File(ProjectManager.projectWorkDir(ctx, projectDir), "log.txt");
    }

    public static File loggerFile(Context ctx, File projectDir) {
        return new File(ProjectManager.projectWorkDir(ctx, projectDir),
                "androidlogger.txt");
    }

    public static void append(Context ctx, File projectDir,
                              String level, String message) {
        append(ctx, projectDir, level, null, message);
    }

    /**
     * Registro da IDE sobre o projeto. Respeita o liga/
     * desliga e o nivel minimo das configuracoes do Logger
     * (antes o nivel era so enfeite: nada filtrava).
     * Mensagem com quebra de linha vira continuacao
     * indentada, nunca registro falso novo.
     */
    public static void append(Context ctx, File projectDir,
                              String level, String sessionId,
                              String message) {
        if (ctx == null || projectDir == null
                || message == null) return;
        if (!Prefs.loggerEnabled(ctx)) return;
        String normalized = LogFormat.normalizeLevel(level);
        if (normalized.isEmpty()) normalized = "I";
        String minimum = LogFormat.normalizeLevel(
                Prefs.loggerLevel(ctx));
        if (!minimum.isEmpty()
                && LogFormat.levelRank(normalized)
                        < LogFormat.levelRank(minimum)) {
            return;
        }
        synchronized (LOCK) {
            try {
                File file = loggerFile(ctx, projectDir);
                File parent = file.getParentFile();
                if (parent != null && !parent.exists()) {
                    parent.mkdirs();
                }
                String time = new SimpleDateFormat(
                        "MM-dd HH:mm:ss", Locale.US)
                        .format(new Date());
                String tag = LogFormat.tag(sessionId);
                String body = message.replace("\r\n", "\n")
                        .replace("\n", "\n  ");
                FileWriter writer = new FileWriter(file, true);
                try {
                    writer.write(time + " " + normalized
                            + " OpusIDE"
                            + (tag.isEmpty() ? "" : " " + tag)
                            + ": " + body + "\n");
                } finally {
                    writer.close();
                }
                trim(file, Prefs.loggerMaxLines(ctx));
            } catch (Exception ignored) {}
        }
    }

    private static void trim(File file, int maxLines) {
        try {
            if (maxLines <= 0 || file.length() < 256 * 1024) return;
            String text = Files.readText(file);
            String[] lines = text.split("\n");
            if (lines.length <= maxLines) return;
            StringBuilder sb = new StringBuilder();
            for (int i = lines.length - maxLines; i < lines.length; i++) {
                sb.append(lines[i]).append('\n');
            }
            Files.writeText(file, sb.toString());
        } catch (Exception ignored) {}
    }

    /** Salva a saida do build (fonte build), se ligado. */
    public static void saveBuildLog(Context ctx, File projectDir,
                                    String text) {
        if (!Prefs.loggerSaveBuild(ctx)) return;
        synchronized (LOCK) {
            try {
                Files.writeText(buildLogFile(ctx, projectDir),
                        text == null ? "" : text);
            } catch (Exception ignored) {}
        }
    }

    /** So a fonte build (ultimo build), sem misturar IDE. */
    public static String readBuildLog(Context ctx,
                                      File projectDir,
                                      int maxLines) {
        return LogFormat.tail(readFile(
                buildLogFile(ctx, projectDir)), maxLines);
    }

    /** So a fonte ide (eventos da IDE), sem misturar build. */
    public static String readIdeLog(Context ctx,
                                    File projectDir,
                                    int maxLines) {
        return LogFormat.tail(readFile(
                loggerFile(ctx, projectDir)), maxLines);
    }

    /**
     * Compat: as duas fontes com secao rotulada, pra quem
     * ja lia junto (status MCP). Vazio = "" de verdade,
     * sem frase fixa num idioma so; quem mostra decide o
     * texto vazio na UI (i18n) ou no resultado.
     */
    public static String readProjectLog(Context ctx,
                                        File projectDir,
                                        int maxLines) {
        String ide = readIdeLog(ctx, projectDir, 0);
        String build = readBuildLog(ctx, projectDir, 0);
        StringBuilder sb = new StringBuilder();
        if (!ide.trim().isEmpty()) {
            sb.append("--- ide ---\n").append(ide);
            if (!ide.endsWith("\n")) sb.append('\n');
        }
        if (!build.trim().isEmpty()) {
            sb.append("--- build ---\n").append(build);
        }
        return LogFormat.tail(sb.toString(), maxLines);
    }

    private static String readFile(File file) {
        try {
            return file != null && file.isFile()
                    ? Files.readText(file) : "";
        } catch (Exception ignored) {
            return "";
        }
    }

    public static void clearBuildLog(Context ctx, File projectDir) {
        synchronized (LOCK) {
            File build = buildLogFile(ctx, projectDir);
            if (build.exists()) build.delete();
        }
    }

    public static void clearIdeLog(Context ctx, File projectDir) {
        synchronized (LOCK) {
            File logger = loggerFile(ctx, projectDir);
            if (logger.exists()) logger.delete();
        }
    }

    /** Limpa build + ide do projeto (acao explicita). */
    public static void clearProjectLog(Context ctx, File projectDir) {
        clearIdeLog(ctx, projectDir);
        clearBuildLog(ctx, projectDir);
    }
}
