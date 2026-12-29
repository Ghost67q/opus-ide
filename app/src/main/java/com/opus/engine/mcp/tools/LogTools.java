package com.opus.engine.mcp.tools;

import com.opus.engine.AndroidLogger;
import com.opus.engine.DebugInjector;
import com.opus.engine.LogFormat;
import com.opus.engine.Models;
import com.opus.engine.Toolchain;
import com.opus.engine.mcp.McpHistory;
import com.opus.engine.mcp.McpManager;
import com.opus.engine.mcp.McpToolRegistry;
import com.opus.engine.mcp.McpTools;
import com.opus.engine.sandbox.SandboxBlackBox;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * MCP log tools and internal tool discovery. Level filtering
 * is real for every category: app events go through
 * DebugInjector.filterEvents, text logs are filtered by the
 * level marker each line carries (lines without a marker
 * count as info). category=ide reads the IDE logger file of
 * the project — there is no logcat source, and the result
 * says so instead of faking one.
 */
public final class LogTools {

    private LogTools() {}

    /**
     * Internal marker set only on the args copy that goes
     * through user confirmation (or when the call already
     * required confirmation). McpManager.callTool strips it
     * from external calls, so a client cannot forge it.
     */
    public static final String IDE_LOGS_APPROVED =
            "_ideLogsApproved";

    /** IDE log requested: includeIdeLogs or logs_get ide. */
    public static boolean wantsIdeLogs(JSONObject args) {
        return args != null
                && (args.optBoolean("includeIdeLogs", false)
                || "ide".equals(args.optString("category", "")));
    }

    public static boolean ideLogsApproved(JSONObject args) {
        return args != null
                && args.optBoolean(IDE_LOGS_APPROVED, false);
    }

    /**
     * Asks the user (existing MCP confirmation dialog) to
     * release the IDE log. Returns the confirmationId, or
     * null when no dialog can be shown. On approval the
     * same tool runs again with IDE_LOGS_APPROVED and the
     * full result is read via confirmations_get.
     */
    private static String requestIdeLogsConfirmation(
            McpManager manager, JSONObject token, String client,
            McpToolRegistry.Tool tool, JSONObject args) {
        if (manager.host == null || token == null
                || tool == null) {
            return null;
        }
        try {
            JSONObject copy = new JSONObject(args.toString());
            copy.put(IDE_LOGS_APPROVED, true);
            JSONObject envelope = manager.confirmations.request(
                    token, client, tool, copy);
            JSONObject payload = envelope == null ? null
                    : envelope.optJSONObject("structuredContent");
            String id = payload == null ? ""
                    : payload.optString("confirmationId", "");
            return id.isEmpty() ? null : id;
        } catch (Throwable t) {
            return null;
        }
    }

    /** Project-only logs: saved build log + crashes. */
    public static JSONObject projectLogs(McpManager manager,
            Models.ProjectInfo project, int limit)
            throws Exception {
        int lines = Math.max(10, Math.min(1000, limit));
        JSONObject out = new JSONObject();
        out.put("project", project.dir.getAbsolutePath());
        String build = AndroidLogger.readBuildLog(manager.ctx,
                project.dir, lines);
        out.put("buildLog", McpHistory.truncate(
                build == null ? "" : build, 100000));
        out.put("buildLogEmpty", build == null
                || build.trim().isEmpty());
        DebugInjector.Snapshot snap = DebugInjector.snapshot(
                manager.ctx, project.dir,
                project.config.packageName);
        out.put("lastCrash", snap.crash == null
                ? JSONObject.NULL : snap.crash);
        out.put("debugRunning", snap.running);
        String key = McpTools.sandboxKey(project);
        SandboxBlackBox.registerProjectLabel(key,
                project.dir.getName());
        SandboxBlackBox.registerProjectDir(key, project.dir);
        SandboxBlackBox.LastEnd end =
                SandboxBlackBox.refreshLastEnd(manager.ctx, key);
        if (end == null) end = SandboxBlackBox.lastEnd(key);
        File file = SandboxBlackBox.fileFor(manager.ctx, key);
        JSONObject blackBox = new JSONObject();
        blackBox.put("exists", file.isFile());
        if (end != null) {
            blackBox.put("lastEnd", new JSONObject()
                    .put("reason", end.reason)
                    .put("processDied", end.processDied)
                    .put("endedAtMs", end.endedAtMs)
                    .put("lines", new JSONArray(end.lines)));
        } else {
            blackBox.put("lastEnd", JSONObject.NULL);
        }
        String text = file.isFile()
                ? SandboxBlackBox.readLogText(file) : "";
        blackBox.put("log", filterLines(text, "", "", lines));
        out.put("blackBox", blackBox);
        return out;
    }

    /**
     * Attaches optional logs to a status result.
     * includeLogs=true: project build log + crashes.
     * includeIdeLogs=true: same project logs now, IDE log
     * only after user confirmation; without it the result
     * declares ideLogsIncluded=false and carries the
     * confirmationId to poll (confirmations_get).
     */
    public static JSONObject attachStatusLogs(
            McpManager manager, JSONObject token, String client,
            McpToolRegistry.Tool tool, JSONObject args,
            JSONObject out, String projectHint) throws Exception {
        boolean includeLogs = args.optBoolean("includeLogs",
                false);
        boolean includeIdeLogs = args.optBoolean(
                "includeIdeLogs", false);
        if (!includeLogs && !includeIdeLogs) return out;
        int limit = args.has("logLimit")
                ? args.optInt("logLimit", 200)
                : args.optInt("limit", 200);
        JSONObject logs;
        Models.ProjectInfo project = null;
        try {
            JSONObject resolveArgs = new JSONObject(
                    args.toString());
            if (resolveArgs.optString("project", "").isEmpty()
                    && projectHint != null
                    && !projectHint.isEmpty()) {
                resolveArgs.put("project", projectHint);
            }
            if (resolveArgs.optString("project", "").isEmpty()
                    && manager.currentProjectPath().isEmpty()) {
                // No silent fallback to an arbitrary project
                // for a status that named none.
                throw new Exception("no project open; pass"
                        + " project to include its logs");
            }
            project = McpTools.resolveProject(manager,
                    resolveArgs);
            logs = projectLogs(manager, project, limit);
        } catch (Throwable t) {
            logs = new JSONObject();
            logs.put("error", "Project logs unavailable: "
                    + t.getMessage());
        }
        if (!includeIdeLogs) {
            logs.put("ideLogsIncluded", false);
            logs.put("ideLogsStatus", "not_requested");
        } else if (ideLogsApproved(args) && project != null) {
            String ide = AndroidLogger.readIdeLog(manager.ctx,
                    project.dir,
                    Math.max(10, Math.min(1000, limit)));
            logs.put("ideLog", McpHistory.truncate(
                    ide == null ? "" : ide, 100000));
            logs.put("ideLogsIncluded", true);
            logs.put("ideLogsStatus", "approved");
        } else if (project == null) {
            logs.put("ideLogsIncluded", false);
            logs.put("ideLogsStatus", "unavailable");
            logs.put("note", "IDE log not included: no project"
                    + " resolved for this status.");
        } else {
            String confirmationId =
                    requestIdeLogsConfirmation(manager, token,
                            client, tool, args);
            logs.put("ideLogsIncluded", false);
            if (confirmationId != null) {
                logs.put("ideLogsStatus",
                        "awaiting_confirmation");
                logs.put("ideLogsConfirmationId",
                        confirmationId);
                logs.put("note", "Project logs only. The IDE"
                        + " log needs user confirmation in the"
                        + " IDE; after approval, read the full"
                        + " result with confirmations_get"
                        + " (confirmationId).");
            } else {
                logs.put("ideLogsStatus", "unavailable");
                logs.put("note", "Project logs only. The IDE"
                        + " log needs user confirmation, but no"
                        + " confirmation dialog is available"
                        + " right now.");
            }
        }
        out.put("logs", logs);
        return out;
    }

    // Nivel: regra unica no LogFormat (docs/LOGS.md).
    public static String normalizeLevel(String level) {
        return LogFormat.normalizeLevel(level);
    }

    private static int levelRank(String level) {
        return LogFormat.levelRank(level);
    }

    static String lineLevel(String line) {
        return LogFormat.lineLevel(line);
    }

    public static JSONObject logs(McpManager manager,
            JSONObject token, String client,
            McpToolRegistry.Tool tool, JSONObject args)
            throws Exception {
        String category = args.optString("category", "mcp");
        int limit = Math.max(10, Math.min(1000,
                args.optInt("limit", 200)));
        String query = args.optString("query", "");
        String level = normalizeLevel(args.optString("level", ""));
        JSONObject out = new JSONObject();
        out.put("category", category);
        out.put("level", level.isEmpty() ? JSONObject.NULL : level);
        String text;
        if ("app".equals(category)) {
            Models.ProjectInfo project =
                    McpTools.resolveProject(manager, args);
            DebugInjector.Snapshot snap = DebugInjector.snapshot(
                    manager.ctx, project.dir,
                    project.config.packageName);
            out.put("project", project.dir.getAbsolutePath());
            out.put("running", snap.running);
            out.put("session", snap.sessionId == null
                    ? JSONObject.NULL : snap.sessionId);
            out.put("source", snap.source == null
                    || snap.source.isEmpty()
                    ? JSONObject.NULL : snap.source);
            out.put("lastCrash", snap.crash == null
                    ? JSONObject.NULL : snap.crash);
            text = DebugInjector.filterEvents(snap.events, level,
                    query, limit);
            out.put("log", McpHistory.truncate(text, 100000));
            return out;
        } else if ("build".equals(category)) {
            Models.ProjectInfo project =
                    McpTools.resolveProject(manager, args);
            out.put("project", project.dir.getAbsolutePath());
            out.put("source", "build-log-file");
            // Fonte build pura; eventos da IDE sao
            // category=ide (antes build vinha misturado).
            text = AndroidLogger.readBuildLog(manager.ctx,
                    project.dir, 1000);
            String buildSession = lastSessionId(text);
            out.put("session", buildSession == null
                    ? JSONObject.NULL : buildSession);
        } else if ("ide".equals(category)) {
            Models.ProjectInfo project =
                    McpTools.resolveProject(manager, args);
            out.put("project", project.dir.getAbsolutePath());
            out.put("source", "ide-logger-file");
            if (!ideLogsApproved(args)) {
                // IDE log only after user confirmation: return
                // project logs now and declare the gate.
                String confirmationId =
                        requestIdeLogsConfirmation(manager, token,
                                client, tool, args);
                out.put("ideLogsIncluded", false);
                out.put("log", "");
                out.put("projectLogs", projectLogs(manager,
                        project, limit));
                if (confirmationId != null) {
                    out.put("ideLogsStatus",
                            "awaiting_confirmation");
                    out.put("ideLogsConfirmationId",
                            confirmationId);
                    out.put("note", "Project logs only. The IDE"
                            + " log needs user confirmation in"
                            + " the IDE; after approval, read the"
                            + " full result with"
                            + " confirmations_get"
                            + " (confirmationId).");
                } else {
                    out.put("ideLogsStatus", "unavailable");
                    out.put("note", "Project logs only. The IDE"
                            + " log needs user confirmation, but"
                            + " no confirmation dialog is"
                            + " available right now.");
                }
                return out;
            }
            out.put("ideLogsIncluded", true);
            out.put("ideLogsStatus", "approved");
            out.put("note", "IDE logger lines for this project;"
                    + " there is no logcat source. App runtime"
                    + " logs are category=app (injected debug),"
                    + " build output is category=build.");
            text = AndroidLogger.readIdeLog(manager.ctx,
                    project.dir, 1000);
            String ideSession = lastSessionId(text);
            out.put("session", ideSession == null
                    ? JSONObject.NULL : ideSession);
            if (text == null || text.trim().isEmpty()) {
                text = "";
                out.put("empty", true);
            }
        } else if ("mcp".equals(category)) {
            StringBuilder sb = new StringBuilder();
            for (JSONObject entry
                    : manager.history("", "", limit)) {
                String status = entry.optString("status");
                String lineLevel = "error".equals(status)
                        || "failed".equals(status) ? "E" : "I";
                sb.append(lineLevel).append(' ')
                        .append(entry.optString("tool")).append(' ')
                        .append(status).append(' ')
                        .append(entry.optString("result"))
                        .append('\n');
            }
            text = sb.toString();
            out.put("session", manager.history.sessionId);
            // MCP lines carry the level as first token.
            out.put("log", filterMcpLines(text, query, level,
                    limit));
            return out;
        } else {
            throw new Exception("Invalid category: " + category
                    + " (expected ide, build, app or mcp)");
        }
        out.put("log", filterLines(text, query, level, limit));
        return out;
    }

    /** Id da execucao mais recente gravado no texto. */
    private static String lastSessionId(String text) {
        if (text == null) return null;
        String[] lines = text.split("\n");
        for (int i = lines.length - 1; i >= 0; i--) {
            String id = LogFormat.sessionIdOf(lines[i]);
            if (id != null) return id;
        }
        return null;
    }

    private static String filterMcpLines(String text, String query,
            String level, int limit) {
        StringBuilder kept = new StringBuilder();
        int minRank = levelRank(level);
        String q = query == null ? ""
                : query.toLowerCase(Locale.US);
        List<String> lines = new ArrayList<String>();
        for (String line : text.split("\n")) {
            if (line.isEmpty()) continue;
            String lineLevel = line.substring(0, 1);
            if (levelRank(lineLevel) < minRank) continue;
            String body = line.substring(2);
            if (!q.isEmpty() && !body.toLowerCase(Locale.US)
                    .contains(q)) continue;
            lines.add(body);
        }
        int start = Math.max(0, lines.size() - limit);
        for (int i = start; i < lines.size(); i++) {
            kept.append(lines.get(i)).append('\n');
        }
        return McpHistory.truncate(kept.toString(), 100000);
    }

    public static String filterLines(String text, String query,
                                     int limit) {
        return filterLines(text, query, "", limit);
    }

    public static String filterLines(String text, String query,
            String level, int limit) {
        String[] lines = text == null
                ? new String[0] : text.split("\n");
        String q = query == null ? ""
                : query.toLowerCase(Locale.US);
        String normalized = normalizeLevel(level);
        int minRank = levelRank(normalized);
        List<String> kept = new ArrayList<String>();
        for (String line : lines) {
            if (!q.isEmpty() && !line.toLowerCase(Locale.US)
                    .contains(q)) continue;
            if (!normalized.isEmpty()
                    && levelRank(lineLevel(line)) < minRank) {
                continue;
            }
            kept.add(line);
        }
        StringBuilder out = new StringBuilder();
        int start = Math.max(0, kept.size() - Math.max(10, limit));
        for (int i = start; i < kept.size(); i++) {
            out.append(kept.get(i)).append('\n');
        }
        return McpHistory.truncate(out.toString(), 100000);
    }

    public static JSONObject ideTools(McpManager manager,
                                      String only)
            throws Exception {
        JSONArray tools = new JSONArray();
        for (McpToolRegistry.Tool tool : McpToolRegistry.all()) {
            if (!only.isEmpty() && !only.equals(tool.name)) {
                continue;
            }
            JSONObject entry = McpToolRegistry.schema(tool);
            entry.put("category", tool.category);
            entry.put("defaultPermission", tool.defaultLevel);
            entry.put("alwaysConfirm", tool.alwaysConfirm);
            entry.put("consequences", tool.consequences);
            entry.put("dependencies",
                    "Opus IDE internal engine services");
            tools.put(entry);
        }
        JSONObject out = new JSONObject();
        out.put("tools", tools);
        out.put("toolCount", McpToolRegistry.all().size());
        JSONArray checks = new JSONArray();
        for (Toolchain.LibraryCheck check
                : Toolchain.verifyLibraries(manager.ctx)) {
            checks.put(new JSONObject()
                    .put("name", check.name)
                    .put("detail", check.detail)
                    .put("present", check.ok));
        }
        out.put("integratedTools", checks);
        out.put("architecture", "ui-lib (com.opus.ui), engine-lib"
                + " (com.opus.engine + com.opus.engine.mcp),"
                + " app (com.opus.ide)");
        return out;
    }
}
