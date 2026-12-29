package com.opus.ide.plugins;

import com.opus.engine.AndroidLogger;
import com.opus.engine.DebugInjector;
import com.opus.engine.LogFormat;
import com.opus.engine.Models;
import com.opus.ide.screens.project.ProjectScreen;

import org.json.JSONObject;

import java.util.Locale;

/**
 * logs.get do host: build (log vivo da tela ou ultimo
 * salvo), app (canal opus-debug do Logger) e ide,
 * fontes reais com teto de linhas.
 */
final class PluginHostLogs {

    private static final int DEFAULT_LOG_LINES = 200;
    private static final int MAX_LOG_LINES = 2000;

    private final PluginHostSupport support;

    PluginHostLogs(PluginHostSupport support) {
        this.support = support;
    }

    JSONObject logsGet(JSONObject p)
            throws Exception {
        Models.ProjectInfo project = support.requireProject();
        String source = p.optString("source", "")
                .trim().toLowerCase(Locale.US);
        if (source.isEmpty()) {
            // Bootstrap manda {category}: mesmo campo.
            source = p.optString("category", "")
                    .trim().toLowerCase(Locale.US);
        }
        int lines = p.optInt("lines", DEFAULT_LOG_LINES);
        if (lines <= 0) lines = DEFAULT_LOG_LINES;
        if (lines > MAX_LOG_LINES) lines = MAX_LOG_LINES;

        String build = null;
        String app = null;
        String ide = null;
        if (source.isEmpty() || source.equals("build")) {
            build = buildLog(project, lines);
        }
        if (source.isEmpty() || source.equals("app")) {
            app = appLog(project, lines);
        }
        if (source.equals("ide")) {
            ide = AndroidLogger.readIdeLog(
                    support.manager.appContext(), project.dir, lines);
        }
        if (build == null && app == null && ide == null) {
            throw new Exception("source desconhecido: "
                    + source + " (use build, app ou ide)");
        }
        JSONObject out = new JSONObject();
        if (build != null) out.put("build", build);
        if (app != null) out.put("app", app);
        if (ide != null) out.put("ide", ide);
        out.put("text", ide != null ? ide
                : build != null && app != null
                        ? build + "\n" + app
                        : build != null ? build : app);
        return out;
    }

    /** Log vivo da tela; sem ele, o ultimo salvo. */
    private String buildLog(Models.ProjectInfo project,
            int lines) {
        ProjectScreen screen = support.manager.screen();
        if (screen != null && screen.buildLog.length() > 0
                && screen.project != null
                && screen.project.dir.getAbsolutePath().equals(
                        project.dir.getAbsolutePath())) {
            return LogFormat.tail(
                    screen.buildLog.toString(), lines);
        }
        return AndroidLogger.readBuildLog(
                support.manager.appContext(), project.dir, lines);
    }

    /** Canal opus-debug do app (fonte do Logger). */
    private String appLog(Models.ProjectInfo project,
            int lines) {
        String packageName = project.config == null
                ? "" : project.config.packageName;
        DebugInjector.Snapshot snap = DebugInjector.snapshot(
                support.manager.appContext(), project.dir, packageName);
        return LogFormat.tail(
                snap.events == null ? "" : snap.events, lines);
    }
}
