package com.opus.engine;

import android.content.Context;

import com.opus.engine.sandbox.SandboxBlackBox;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Leitura unificada dos logs, por fonte separada
 * (build/ide/app/preview/crash; mcp fica no McpHistory,
 * que ja e a API dele). E a porta pra status/UI/MCP
 * lerem log sem conhecer arquivo nem formato de cada
 * fonte: cada linha volta com fonte, id da execucao,
 * nivel e texto. Mapa e formatos: docs/LOGS.md.
 *
 * Nunca lanca: fonte ausente/vazia = lista vazia.
 */
public final class LogReader {

    private LogReader() {}

    public static final String BUILD = "build";
    public static final String IDE = "ide";
    public static final String APP = "app";
    public static final String PREVIEW = "preview";
    public static final String CRASH = "crash";

    /** Uma linha de log ja classificada. */
    public static final class Entry {
        public final String source;
        /** Id da execucao da linha, ou null (log antigo). */
        public final String sessionId;
        /** V/D/I/W/E. */
        public final String level;
        public final String text;

        Entry(String source, String sessionId,
              String level, String text) {
            this.source = source;
            this.sessionId = sessionId;
            this.level = level;
            this.text = text;
        }
    }

    /**
     * Ultimas limit linhas da fonte pro projeto.
     * packageName so e usado na fonte app (canal do
     * debug injetado); pode ser null nas outras.
     */
    public static List<Entry> read(Context ctx, File projectDir,
                                   String packageName,
                                   String source, int limit) {
        List<Entry> out = new ArrayList<Entry>();
        if (ctx == null || source == null) return out;
        int cap = limit <= 0 ? 200 : Math.min(limit, 5000);
        try {
            if (BUILD.equals(source)) {
                addLines(out, BUILD, AndroidLogger.readBuildLog(
                        ctx, projectDir, cap));
            } else if (IDE.equals(source)) {
                addLines(out, IDE, AndroidLogger.readIdeLog(
                        ctx, projectDir, cap));
            } else if (APP.equals(source)) {
                DebugInjector.Snapshot snap =
                        DebugInjector.snapshot(ctx, projectDir,
                                packageName);
                String text = DebugInjector.filterEvents(
                        snap.events, "", "", cap);
                for (String line : text.split("\n")) {
                    if (line.trim().isEmpty()) continue;
                    out.add(new Entry(APP, snap.sessionId,
                            LogFormat.lineLevel(line), line));
                }
            } else if (PREVIEW.equals(source)) {
                String key = PreviewKeys.sandboxKey(projectDir);
                SandboxBlackBox.registerProjectDir(key,
                        projectDir);
                if (projectDir != null) {
                    SandboxBlackBox.registerProjectLabel(key,
                            projectDir.getName());
                }
                File mirror = SandboxBlackBox.mirrorFileFor(key);
                File principal = SandboxBlackBox.fileFor(ctx, key);
                File file = mirror != null && mirror.isFile()
                        ? mirror : principal;
                if (file != null && file.isFile()) {
                    addLines(out, PREVIEW, LogFormat.tail(
                            SandboxBlackBox.readLogText(file),
                            cap));
                }
            } else if (CRASH.equals(source)) {
                String report = CrashLogger.lastReport(ctx);
                if (report != null) {
                    addLines(out, CRASH,
                            LogFormat.tail(report, cap));
                }
            }
        } catch (Throwable ignored) {}
        while (out.size() > cap) out.remove(0);
        return out;
    }

    /** Texto puro da fonte (linhas como gravadas). */
    public static String readText(Context ctx, File projectDir,
                                  String packageName,
                                  String source, int limit) {
        StringBuilder sb = new StringBuilder();
        for (Entry entry : read(ctx, projectDir, packageName,
                source, limit)) {
            sb.append(entry.text).append('\n');
        }
        return sb.toString();
    }

    /** Id da execucao mais recente da fonte, ou null. */
    public static String lastSessionId(Context ctx,
                                       File projectDir,
                                       String packageName,
                                       String source) {
        List<Entry> entries = read(ctx, projectDir,
                packageName, source, 200);
        for (int i = entries.size() - 1; i >= 0; i--) {
            if (entries.get(i).sessionId != null) {
                return entries.get(i).sessionId;
            }
        }
        return null;
    }

    private static void addLines(List<Entry> out, String source,
                                 String text) {
        if (text == null) return;
        String session = null;
        for (String line : text.split("\n")) {
            if (line.trim().isEmpty()) continue;
            String id = LogFormat.sessionIdOf(line);
            if (id != null) session = id;
            out.add(new Entry(source, session,
                    LogFormat.lineLevel(line), line));
        }
    }
}
