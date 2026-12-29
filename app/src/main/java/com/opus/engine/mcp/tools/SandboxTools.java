package com.opus.engine.mcp.tools;

import com.opus.engine.AndroidLogger;
import com.opus.engine.BuildCache;
import com.opus.engine.DebugInjector;
import com.opus.engine.Files;
import com.opus.engine.MavenSync;
import com.opus.engine.Models;
import com.opus.engine.PreviewKeys;
import com.opus.engine.Prefs;
import com.opus.engine.build.dex.DexLibrary;
import com.opus.engine.mcp.McpHistory;
import com.opus.engine.mcp.McpManager;
import com.opus.engine.mcp.McpTools;
import com.opus.engine.sandbox.SandboxBlackBox;
import com.opus.engine.sandbox.SandboxManifest;
import com.opus.engine.sandbox.SandboxPermissions;
import com.opus.engine.sandbox.SandboxStorage;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * MCP tools for the preview sandbox, black box, debug
 * control, log clearing and IDE caches. Sandbox identity is
 * always the SHA-256 PreviewKeys.sandboxKey (never the old
 * 32-bit hashCode key).
 */
public final class SandboxTools {

    private SandboxTools() {}

    public static JSONObject execute(McpManager manager, String name,
                                     JSONObject args)
            throws Exception {
        if ("cache_info".equals(name) || "cache_clear".equals(name)) {
            return caches(manager, name, args);
        }
        Models.ProjectInfo project =
                McpTools.resolveProject(manager, args);
        String key = PreviewKeys.sandboxKeyMigrating(manager.ctx,
                project.dir.getAbsolutePath());
        if ("sandbox_info".equals(name)
                || "sandbox_clear".equals(name)) {
            SandboxStorage storage =
                    new SandboxStorage(manager.ctx, key);
            if ("sandbox_clear".equals(name)) {
                boolean previewStopped = manager.host != null;
                if (previewStopped) manager.host.stopPreview();
                storage.clear();
                return new JSONObject().put("cleared", true)
                        .put("project",
                                project.dir.getAbsolutePath())
                        .put("sandboxKey", key)
                        .put("previewStopped", previewStopped);
            }
            JSONObject out = new JSONObject();
            out.put("project", project.dir.getAbsolutePath());
            out.put("sandboxKey", key);
            out.put("root", storage.root.getAbsolutePath());
            try {
                SandboxManifest manifest = SandboxManifest.read(
                        new File(project.srcMain(),
                                "AndroidManifest.xml"));
                out.put("package", manifest.packageName);
                out.put("launcherActivity",
                        manifest.launcherActivity);
                out.put("theme", manifest.theme);
                out.put("permissions",
                        new JSONArray(manifest.permissions));
                out.put("activities",
                        new JSONArray(manifest.activities));
            } catch (Throwable ignored) {
                out.put("manifestReadable", false);
            }
            JSONArray files = new JSONArray();
            for (String path : storage.listCreated()) {
                files.put(path);
            }
            out.put("createdFiles", files);
            out.put("totalBytes", storage.totalSize());
            out.put("previewStatus", manager.host == null
                    ? new JSONObject().put("status", "unavailable")
                            .put("hostAvailable", false)
                    : manager.host.previewStatusDetail());
            return out;
        }
        if (name.startsWith("sandbox_files_")) {
            return sandboxFiles(manager, project, key, name, args);
        }
        if (name.startsWith("sandbox_permissions_")) {
            return sandboxPermissions(manager, project, key,
                    name, args);
        }
        if ("blackbox_get".equals(name)) {
            SandboxBlackBox.registerProjectLabel(key,
                    project.dir.getName());
            SandboxBlackBox.registerProjectDir(key, project.dir);
            SandboxBlackBox.LastEnd end =
                    SandboxBlackBox.refreshLastEnd(manager.ctx, key);
            if (end == null) {
                end = SandboxBlackBox.lastEnd(key);
            }
            File file = SandboxBlackBox.fileFor(manager.ctx, key);
            int limit = Math.max(10, Math.min(1000,
                    args.optInt("limit", 200)));
            JSONObject out = new JSONObject();
            out.put("project", project.dir.getAbsolutePath());
            out.put("sandboxKey", key);
            out.put("file", file.getAbsolutePath());
            out.put("exists", file.isFile());
            if (end != null) {
                out.put("lastEnd", new JSONObject()
                        .put("reason", end.reason)
                        .put("processDied", end.processDied)
                        .put("endedAtMs", end.endedAtMs)
                        .put("file", end.file == null
                                ? JSONObject.NULL
                                : end.file.getAbsolutePath())
                        .put("mirrorFile", end.mirrorFile == null
                                ? JSONObject.NULL
                                : end.mirrorFile.getAbsolutePath())
                        .put("lines", new JSONArray(end.lines)));
            } else {
                out.put("lastEnd", JSONObject.NULL);
            }
            String text = file.isFile()
                    ? SandboxBlackBox.readLogText(file) : "";
            out.put("log", LogTools.filterLines(text, "", "",
                    limit));
            return out;
        }
        if ("blackbox_delete".equals(name)) {
            SandboxBlackBox.registerProjectLabel(key,
                    project.dir.getName());
            SandboxBlackBox.registerProjectDir(key, project.dir);
            int deleted = SandboxBlackBox.deleteLogs(manager.ctx,
                    key);
            return new JSONObject().put("deletedFiles", deleted)
                    .put("project", project.dir.getAbsolutePath())
                    .put("sandboxKey", key);
        }
        if ("debug_control".equals(name)) {
            boolean enabled = args.has("enabled")
                    ? args.optBoolean("enabled", true)
                    : Prefs.debugCollect(manager.ctx);
            boolean paused = args.has("paused")
                    ? args.optBoolean("paused", false)
                    : Prefs.debugPaused(manager.ctx);
            String level = args.has("level")
                    ? LogTools.normalizeLevel(
                            args.optString("level", "I"))
                    : Prefs.debugLevel(manager.ctx);
            boolean log = args.has("log")
                    ? args.optBoolean("log", true)
                    : Prefs.debugLog(manager.ctx);
            boolean lifecycle = args.has("lifecycle")
                    ? args.optBoolean("lifecycle", true)
                    : Prefs.debugLifecycle(manager.ctx);
            boolean perf = args.has("perf")
                    ? args.optBoolean("perf", false)
                    : Prefs.debugPerf(manager.ctx);
            boolean dialog = args.has("dialog")
                    ? args.optBoolean("dialog", true)
                    : Prefs.debugDialog(manager.ctx);
            boolean clear = args.optBoolean("clear", false);
            long clearSeq = clear
                    ? Prefs.bumpDebugClearSeq(manager.ctx)
                    : Prefs.debugClearSeq(manager.ctx);
            Prefs.setDebugCollect(manager.ctx, enabled);
            Prefs.setDebugPaused(manager.ctx, paused);
            Prefs.setDebugLevel(manager.ctx, level);
            Prefs.setDebugLog(manager.ctx, log);
            Prefs.setDebugLifecycle(manager.ctx, lifecycle);
            Prefs.setDebugPerf(manager.ctx, perf);
            Prefs.setDebugDialog(manager.ctx, dialog);
            int channels = DebugInjector.writeControl(manager.ctx,
                    project.dir, project.config.packageName,
                    enabled, paused, level, log, lifecycle, perf,
                    dialog, clearSeq);
            if (clear) {
                DebugInjector.clearEvents(manager.ctx, project.dir,
                        project.config.packageName);
            }
            return new JSONObject()
                    .put("project", project.dir.getAbsolutePath())
                    .put("enabled", enabled)
                    .put("paused", paused)
                    .put("level", level)
                    .put("log", log)
                    .put("lifecycle", lifecycle)
                    .put("perf", perf)
                    .put("dialog", dialog)
                    .put("cleared", clear)
                    .put("channelsWritten", channels)
                    .put("channels", "preview+installed");
        }
        if ("logs_clear".equals(name)) {
            String category = args.optString("category", "mcp");
            if ("ide".equals(category) || "build".equals(category)) {
                AndroidLogger.clearProjectLog(manager.ctx,
                        project.dir);
                return new JSONObject().put("cleared", true)
                        .put("category", category)
                        .put("project",
                                project.dir.getAbsolutePath());
            }
            if ("app".equals(category)) {
                DebugInjector.clearEvents(manager.ctx, project.dir,
                        project.config.packageName);
                return new JSONObject().put("cleared", true)
                        .put("category", category)
                        .put("channels", "preview+installed");
            }
            if ("mcp".equals(category)) {
                manager.clearHistory();
                return new JSONObject().put("cleared", true)
                        .put("category", category);
            }
            throw new Exception("Invalid category: " + category
                    + " (expected ide, build, app or mcp)");
        }
        throw new Exception("Tool not implemented: " + name);
    }

    static File areaDir(SandboxStorage storage, String area)
    throws Exception { return SandboxFilesTool.areaDir(storage, area); }

    static JSONObject sandboxFiles(McpManager manager,
    Models.ProjectInfo project, String key, String name,
    JSONObject args) throws Exception { return SandboxFilesTool.sandboxFiles(manager, project, key, name, args); }

    static void collect(File dir, int depth, int level,
    List<File> out) { SandboxFilesTool.collect(dir, depth, level, out); }

    static String relative(File root, File file) { return SandboxFilesTool.relative(root, file); }

    static JSONObject sandboxPermissions(
    McpManager manager, Models.ProjectInfo project,
    String key, String name, JSONObject args)
    throws Exception { return SandboxPermissionsTool.sandboxPermissions(manager, project, key, name, args); }

    static JSONObject caches(McpManager manager,
    String name, JSONObject args) throws Exception { return SandboxCacheTool.caches(manager, name, args); }

    static JSONObject cacheInfo(File[] dirs)
    throws Exception { return SandboxCacheTool.cacheInfo(dirs); }

    static void clearDirs(File[] dirs) { SandboxCacheTool.clearDirs(dirs); }
}
