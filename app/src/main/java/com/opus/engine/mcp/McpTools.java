package com.opus.engine.mcp;

import android.content.Intent;
import android.content.pm.PackageInfo;

import com.opus.engine.AndroidLogger;
import com.opus.engine.BuildEngine;
import com.opus.engine.DebugInjector;
import com.opus.engine.GithubImport;
import com.opus.engine.Models;
import com.opus.engine.PreviewKeys;
import com.opus.engine.ProjectConfig;
import com.opus.engine.Prefs;
import com.opus.engine.ProjectManager;
import com.opus.engine.SignatureManager;
import com.opus.engine.buildgradler.GradleEngine;
import com.opus.engine.mcp.tools.AppearanceTools;
import com.opus.engine.mcp.tools.FileTools;
import com.opus.engine.mcp.tools.LibraryTools;
import com.opus.engine.mcp.tools.BrowserTools;
import com.opus.engine.mcp.tools.LinuxTools;
import com.opus.engine.mcp.tools.LogTools;
import com.opus.engine.mcp.tools.SandboxTools;
import com.opus.engine.mcp.tools.VersionTools;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Dispatch of MCP tools to the category modules (tools/) and
 * implementation of project/build/execution/task tools. All
 * on top of the existing internal IDE services — nothing
 * simulated. AI-facing text (errors, steps, values) is
 * English; a missing UI host is a named error, never a
 * silent success.
 */
public final class McpTools {

    /** Clone cancellation flags by task id. */
    static final Map<String, AtomicBoolean> CLONE_CANCELS =
            new ConcurrentHashMap<String, AtomicBoolean>();

    private McpTools() {}

    public static McpHost requireHost(McpManager manager, String tool)
            throws Exception {
        if (manager.host == null) {
            throw new Exception("IDE UI host unavailable: " + tool
                    + " requires the IDE screen (McpHost not"
                    + " installed); nothing was done");
        }
        return manager.host;
    }

    public static String sandboxKey(Models.ProjectInfo project) {
        return PreviewKeys.sandboxKey(project.dir);
    }

    // ---------- execution ----------

    public static JSONObject execute(final McpManager manager,
                              JSONObject token, final String client,
                              McpToolRegistry.Tool tool,
                              JSONObject args) throws Exception {
        String name = tool.name;
        if ("notify_user".equals(name)) {
            McpHost host = requireHost(manager, name);
            String title = args == null ? ""
                    : args.optString("title", "").trim();
            String message = args == null ? ""
                    : args.optString("notificationMessage", "")
                            .trim();
            if (title.isEmpty() || message.isEmpty()) {
                throw new Exception("notify_user requires"
                        + " non-empty title and"
                        + " notificationMessage.");
            }
            String status = host.postUserNotification(
                    client, title, message);
            return new JSONObject()
                    .put("status", status)
                    .put("posted", "posted".equals(status));
        }
        if ("projects_list".equals(name)) {
            boolean includeArchived = args != null
                    && args.optBoolean("includeArchived", false);
            List<Models.ProjectInfo> listed =
                    new ArrayList<Models.ProjectInfo>();
            for (Models.ProjectInfo project
                    : ProjectManager.listProjects(manager.ctx)) {
                if (project.config.archived
                        && !includeArchived) {
                    continue;
                }
                listed.add(project);
            }
            Collections.sort(listed,
                    new Comparator<Models.ProjectInfo>() {
                @Override public int compare(
                        Models.ProjectInfo a,
                        Models.ProjectInfo b) {
                    if (a.config.pinned != b.config.pinned) {
                        return a.config.pinned ? -1 : 1;
                    }
                    return a.config.name.compareToIgnoreCase(
                            b.config.name);
                }
            });
            JSONArray projects = new JSONArray();
            for (Models.ProjectInfo project : listed) {
                projects.put(projectJson(manager, project));
            }
            return new JSONObject().put("projects", projects)
                    .put("count", projects.length());
        }
        if ("projects_current".equals(name)) {
            String current = manager.host == null
                    ? null : manager.host.currentProjectPath();
            JSONObject out = new JSONObject();
            out.put("project", current == null
                    ? JSONObject.NULL : current);
            out.put("hostAvailable", manager.host != null);
            if (current != null) {
                out.put("info", projectJson(manager,
                        resolveProject(manager, null)));
            }
            return out;
        }
        if ("projects_info".equals(name)
                || "build_config_get".equals(name)) {
            return projectJson(manager, resolveProject(manager, args));
        }
        if ("projects_structure".equals(name)
                || "files_list".equals(name)) {
            Models.ProjectInfo project = resolveProject(manager, args);
            int depth = args.optInt("depth",
                    "files_list".equals(name) ? 1 : 0);
            int limit = Math.max(1, Math.min(5000,
                    args.optInt("limit", 1000)));
            return listEntries(project, args.optString("path", ""),
                    depth, limit);
        }
        if ("projects_create".equals(name)) {
            ProjectConfig config = configFromArgs(args,
                    new ProjectConfig(), true);
            ProjectManager.validate(config);
            boolean hostNotified = manager.host != null;
            if (hostNotified) {
                manager.host.showCreateProject(config.toJson(), client);
            }
            Models.ProjectInfo created =
                    ProjectManager.createProject(manager.ctx, config);
            if (hostNotified) {
                manager.host.openProject(
                        created.dir.getAbsolutePath());
            }
            return new JSONObject()
                    .put("created", true)
                    .put("hostNotified", hostNotified)
                    .put("project", projectJson(manager, created));
        }
        if ("projects_clone".equals(name)) {
            final String url = args.optString("url", "").trim();
            if (url.isEmpty()) {
                throw new Exception("Missing required parameter: url");
            }
            final String branch = args.optString("branch", "");
            final JSONObject task = manager.tasks.create(client, name, "");
            final AtomicBoolean cancel = new AtomicBoolean(false);
            CLONE_CANCELS.put(task.optString("id"), cancel);
            new Thread(new Runnable() {
                @Override public void run() {
                    try {
                        Models.ProjectInfo cloned =
                                GithubImport.cloneNative(manager.ctx,
                                        url, branch,
                                        new GithubImport.Progress() {
                                    @Override public void update(
                                            String phase, long done,
                                            long total) {
                                        double fraction = total > 0
                                                ? (double) done / total
                                                : 0;
                                        manager.tasks.update(task,
                                                "running", fraction,
                                                "Clone: " + phase,
                                                null);
                                    }
                                }, cancel);
                        manager.tasks.appendLog(task, "Cloned to "
                                + cloned.dir.getAbsolutePath());
                        manager.tasks.update(task, "completed", 1,
                                "Clone completed",
                                cloned.dir.getAbsolutePath());
                    } catch (Throwable t) {
                        boolean cancelled = cancel.get()
                                || GithubImport.CANCELLED_MESSAGE
                                        .equals(t.getMessage());
                        manager.tasks.appendLog(task, "ERROR: "
                                + t.getMessage());
                        manager.tasks.update(task,
                                cancelled ? "cancelled" : "failed", 0,
                                cancelled ? "Clone cancelled"
                                        : "Clone failed",
                                String.valueOf(t.getMessage()));
                    } finally {
                        CLONE_CANCELS.remove(task.optString("id"));
                    }
                }
            }, "opus-mcp-clone").start();
            return new JSONObject()
                    .put("taskId", task.optString("id"))
                    .put("status", "running")
                    .put("url", url)
                    .put("branch", branch.isEmpty()
                            ? JSONObject.NULL : branch)
                    .put("converted", false);
        }
        if ("projects_update".equals(name)
                || "build_config_set".equals(name)) {
            Models.ProjectInfo project = resolveProject(manager, args);
            configFromArgs(args, project.config, false);
            ProjectManager.saveConfig(project);
            if (args.has("deviceType") || args.has("tvOnly")) {
                com.opus.engine.TvSupport.applyManifest(
                        project.dir, project.config);
            }
            return projectJson(manager, project);
        }
        if ("projects_delete".equals(name)) {
            Models.ProjectInfo project = resolveProject(manager, args);
            String path = project.dir.getAbsolutePath();
            File backup = ProjectManager.deleteProject(
                    manager.ctx, project, null);
            return new JSONObject().put("deleted", path)
                    .put("backup", backup == null
                            ? JSONObject.NULL
                            : backup.getAbsolutePath());
        }
        if ("projects_open".equals(name)) {
            Models.ProjectInfo project = resolveProject(manager, args);
            requireHost(manager, name).openProject(
                    project.dir.getAbsolutePath());
            return new JSONObject()
                    .put("opened", project.dir.getAbsolutePath());
        }
        if (name.startsWith("files_")) {
            return FileTools.files(manager, name, args);
        }
        if (name.startsWith("version_")) {
            return VersionTools.execute(manager, name, args);
        }
        if ("preview_control".equals(name)) {
            return previewControl(manager, args);
        }
        if (name.startsWith("browser_")) {
            return BrowserTools.execute(manager, name, args);
        }
        if (name.startsWith("linux_")) {
            return LinuxTools.execute(manager, client, name,
                    args);
        }
        if ("build_start".equals(name) || "debug_start".equals(name)) {
            return startBuild(manager, client, name, args);
        }
        if ("build_status".equals(name) || "tasks_get".equals(name)) {
            String taskId = args.optString("taskId", "");
            JSONObject task = manager.tasks.get(taskId);
            if (task == null && taskId.isEmpty()) {
                // Sem taskId: o build em andamento (manual,
                // MCP ou preview) ou o ultimo terminado, da
                // mesma sessao que a tela mostra.
                com.opus.engine.build.BuildSession.Session live =
                        com.opus.engine.build.BuildSession
                                .current();
                if (live == null) {
                    live = com.opus.engine.build.BuildSession
                            .last();
                }
                if (live == null) {
                    throw new Exception(
                            "No build running or finished yet");
                }
                JSONObject out = live.snapshot(true,
                        Math.max(10, Math.min(1000,
                                args.optInt("logLimit", 300))));
                return LogTools.attachStatusLogs(manager, token,
                        client, tool, args, out,
                        live.projectPath);
            }
            if (task == null) {
                throw new Exception("Task not found: "
                        + taskId);
            }
            JSONObject out = new JSONObject(task.toString());
            // Sessao viva/last com o mesmo taskId entra
            // inteira: estado, etapa, versao e prova que
            // o usuario esta vendo na aba Build.
            com.opus.engine.build.BuildSession.Session session =
                    com.opus.engine.build.BuildSession
                            .forProject(task.optString(
                                    "project", ""));
            if (session != null
                    && taskId.equals(session.origin.taskId)) {
                out.put("build", session.snapshot(false, 0));
                out.put("status", session.status);
                out.put("step", session.step);
                out.put("progress", session.progress);
                if (session.proof != null) {
                    out.put("proof", session.proof);
                    out.put("versionName", session.proof
                            .optString("versionName",
                                    session.configVersionName));
                    out.put("versionCode", session.proof
                            .optInt("versionCode",
                                    session.configVersionCode));
                    out.put("sha256", session.proof
                            .optString("sha256", ""));
                }
            }
            return LogTools.attachStatusLogs(manager, token,
                    client, tool, args, out,
                    task.optString("project", ""));
        }
        if ("tasks_cancel".equals(name)) {
            JSONObject task = manager.tasks.get(
                    args.optString("taskId", ""));
            if (task == null) {
                throw new Exception("Task not found: "
                        + args.optString("taskId", ""));
            }
            boolean wasRunning = !McpTasks.isTerminal(
                    task.optString("status"));
            // Real cancellation, not just a status flip: native
            // build stages check BuildEngine, the Gradle client
            // and daemon are killed, clones see their flag.
            BuildEngine.requestCancel();
            GradleEngine.cancelRunning();
            AtomicBoolean cloneCancel =
                    CLONE_CANCELS.get(task.optString("id"));
            if (cloneCancel != null) cloneCancel.set(true);
            LinuxTools.cancelTask(manager,
                    task.optString("id"));
            // Terminal de verdade: update final do trabalho não
            // sobrescreve o cancelled (McpTasks.cancel).
            JSONObject cancelled = manager.tasks.cancel(
                    args.optString("taskId", ""));
            JSONObject out = new JSONObject(
                    (cancelled == null ? task : cancelled).toString());
            out.put("cancellationRequested", wasRunning);
            return out;
        }
        if ("build_logs".equals(name)) {
            Models.ProjectInfo project = resolveProject(manager, args);
            int limit = Math.max(10, Math.min(1000,
                    args.optInt("limit", 300)));
            // Build rodando: log ao vivo da sessao (o mesmo
            // da aba Build), nao o salvo do build anterior.
            com.opus.engine.build.BuildSession.Session live =
                    com.opus.engine.build.BuildSession
                            .forProject(project.dir
                                    .getAbsolutePath());
            boolean liveLog = live != null && live.running();
            String log = liveLog ? live.logText()
                    : AndroidLogger.readBuildLog(manager.ctx,
                            project.dir,
                            Math.max(limit, 1000));
            JSONObject out = new JSONObject()
                    .put("project", project.dir.getAbsolutePath())
                    .put("level", LogTools.normalizeLevel(
                            args.optString("level", "")))
                    .put("live", liveLog)
                    .put("log", LogTools.filterLines(log,
                            args.optString("query", ""),
                            args.optString("level", ""), limit));
            if (live != null) {
                out.put("build", live.snapshot(false, 0));
            }
            return out;
        }
        if ("build_apk_info".equals(name)) {
            return artifactInfo(manager,
                    resolveProject(manager, args));
        }
        if ("gradle_info".equals(name)) {
            Models.ProjectInfo project = resolveProject(manager, args);
            GradleEngine.Info info =
                    GradleEngine.gradleInfo(project.buildRoot());
            JSONObject out = new JSONObject();
            out.put("project", project.dir.getAbsolutePath());
            out.put("buildRoot",
                    project.buildRoot().getAbsolutePath());
            out.put("appDir", project.appDir().getAbsolutePath());
            out.put("gradleProject", info.gradleProject);
            out.put("configuredGradle", project.config.gradle);
            out.put("gradleRoot", project.config.gradleRoot);
            out.put("gradleModule", project.config.gradleModule);
            out.put("wrapperVersion", info.wrapperVersion);
            out.put("agpVersion", info.agpVersion == null
                    ? JSONObject.NULL : info.agpVersion);
            out.put("compileSdk", info.compileSdk);
            out.put("compileSdkMinor", info.compileSdkMinor);
            out.put("buildToolsVersion", info.buildToolsVersion);
            out.put("compatibleGradleRange", new JSONObject()
                    .put("min", info.agpMinGradle == null
                            ? JSONObject.NULL : info.agpMinGradle)
                    .put("wrapper", info.wrapperVersion));
            out.put("daemon", new JSONObject()
                    .put("criteriaJdk", info.daemonCriteriaJdk)
                    .put("minJdk", info.minDaemonJdk)
                    .put("maxJdk", info.maxDaemonJdk >= 99
                            ? JSONObject.NULL : info.maxDaemonJdk)
                    .put("chosenJdk", info.chosenJdk)
                    .put("running", info.running)
                    .put("cancelRequested", info.cancelRequested));
            out.put("declaredDependencies", new JSONArray(
                    GradleEngine.declaredDependencies(
                            project.buildRoot())));
            return out;
        }
        if ("build_tools".equals(name) || "ide_tools".equals(name)) {
            return LogTools.ideTools(manager,
                    args.optString("name", ""));
        }
        if (name.startsWith("libs_")) {
            return LibraryTools.libs(manager, client, name, args);
        }
        if ("app_install".equals(name)) {
            Models.ProjectInfo project = resolveProject(manager, args);
            if (!"app".equals(project.config.kind)) {
                throw new Exception("app_install requires kind=app;"
                        + " this project is kind="
                        + project.config.kind);
            }
            File apk = latestArtifact(manager, project, ".apk");
            if (apk == null) {
                throw new Exception(
                        "No APK built yet; run a build first");
            }
            requireHost(manager, name).installApk(apk);
            return new JSONObject().put("installing",
                    apk.getAbsolutePath());
        }
        if ("app_open".equals(name)) {
            String pkg = args.optString("package", "");
            Intent intent = manager.ctx.getPackageManager()
                    .getLaunchIntentForPackage(pkg);
            if (intent == null) {
                throw new Exception("App not installed or has no"
                        + " launcher activity: " + pkg);
            }
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            manager.ctx.startActivity(intent);
            return new JSONObject().put("opened", pkg);
        }
        if ("app_info".equals(name)) {
            String pkg = args.optString("package", "");
            JSONObject out = new JSONObject().put("package", pkg);
            try {
                PackageInfo info = manager.ctx.getPackageManager()
                        .getPackageInfo(pkg, 0);
                out.put("installed", true);
                out.put("versionName", info.versionName);
                out.put("versionCode", info.versionCode);
            } catch (Throwable t) {
                out.put("installed", false);
            }
            return out;
        }
        if ("debug_status".equals(name)) {
            Models.ProjectInfo project = resolveProject(manager, args);
            DebugInjector.Snapshot snap = DebugInjector.snapshot(
                    manager.ctx, project.dir,
                    project.config.packageName);
            int limit = Math.max(10, Math.min(1000,
                    args.optInt("limit", 200)));
            JSONObject out = new JSONObject();
            out.put("project", project.dir.getAbsolutePath());
            out.put("package", project.config.packageName);
            out.put("buildMode", project.config.buildMode);
            out.put("running", snap.running);
            out.put("source", snap.source == null
                    || snap.source.isEmpty()
                    ? JSONObject.NULL : snap.source);
            if (snap.state != null) {
                JSONObject state = new JSONObject();
                for (String key
                        : snap.state.stringPropertyNames()) {
                    state.put(key, snap.state.getProperty(key));
                }
                out.put("state", state);
            } else {
                out.put("state", JSONObject.NULL);
            }
            out.put("lastCrash", snap.crash == null
                    ? JSONObject.NULL : snap.crash);
            out.put("events", DebugInjector.filterEvents(snap.events,
                    LogTools.normalizeLevel(
                            args.optString("level", "")),
                    args.optString("query", ""), limit));
            return LogTools.attachStatusLogs(manager, token,
                    client, tool, args, out,
                    project.dir.getAbsolutePath());
        }
        if ("debug_stop".equals(name)) {
            Models.ProjectInfo project = resolveProject(manager, args);
            int channels = DebugInjector.writeControl(manager.ctx,
                    project.dir, project.config.packageName,
                    false, false, Prefs.debugLevel(manager.ctx),
                    Prefs.debugLog(manager.ctx),
                    Prefs.debugLifecycle(manager.ctx),
                    Prefs.debugPerf(manager.ctx),
                    Prefs.debugDialog(manager.ctx),
                    Prefs.bumpDebugClearSeq(manager.ctx));
            DebugInjector.clearEvents(manager.ctx, project.dir,
                    project.config.packageName);
            boolean crashCleared = false;
            for (File dir : DebugInjector.channelDirs(manager.ctx,
                    project.dir, project.config.packageName)) {
                File crash = new File(dir, "crash-last.txt");
                if (crash.exists() && crash.delete()) {
                    crashCleared = true;
                }
            }
            return new JSONObject().put("stopped", true)
                    .put("channelsWritten", channels)
                    .put("eventsCleared", true)
                    .put("crashCleared", crashCleared)
                    .put("note", "Collection disabled on preview +"
                            + " installed channels; re-enable with"
                            + " debug_control enabled=true");
        }
        if ("debug_control".equals(name)
                || "logs_clear".equals(name)
                || name.startsWith("sandbox_")
                || name.startsWith("blackbox_")
                || name.startsWith("cache_")) {
            return SandboxTools.execute(manager, name, args);
        }
        if ("logs_get".equals(name)) {
            return LogTools.logs(manager, token, client, tool,
                    args);
        }
        if ("ide_status".equals(name)) {
            JSONObject out = new JSONObject();
            out.put("serverRunning", manager.isRunning());
            out.put("address", manager.address());
            out.put("uptimeMs", manager.uptimeMs());
            out.put("clients", manager.clients().size());
            out.put("pendingConfirmations",
                    manager.pendingConfirmations().size());
            out.put("hostAvailable", manager.host != null);
            out.put("currentProject", manager.host == null
                    || manager.host.currentProjectPath() == null
                    ? JSONObject.NULL
                    : manager.host.currentProjectPath());
            out.put("projects",
                    ProjectManager.listProjects(manager.ctx).size());
            out.put("tools", McpToolRegistry.all().size());
            return LogTools.attachStatusLogs(manager, token,
                    client, tool, args, out, "");
        }
        if ("confirmations_get".equals(name)) {
            // Token de quem chamou: sem ele get() legado
            // devolve sempre null (confirmação de outro
            // cliente não vaza nem existe pra este).
            JSONObject pending = manager.confirmations.get(
                    args.optString("confirmationId", ""), token);
            if (pending == null) {
                throw new Exception("Confirmation not found: "
                        + args.optString("confirmationId", ""));
            }
            JSONObject out = new JSONObject();
            out.put("confirmationId", pending.optString("id"));
            out.put("status", pending.optString("status"));
            out.put("tool", pending.optString("tool"));
            out.put("result", pending.optString("result", ""));
            return out;
        }

        // ---------- preview / sandbox ----------
        if ("preview_run".equals(name)) {
            Models.ProjectInfo project = resolveProject(manager, args);
            if (!"app".equals(project.config.kind)) {
                throw new Exception("preview_run requires kind=app;"
                        + " this project is kind="
                        + project.config.kind);
            }
            String mode = args.optString("mode", "default");
            if (!"isolated".equals(mode) && !"embedded".equals(mode)
                    && !"default".equals(mode)) {
                throw new Exception("Invalid mode: " + mode
                        + " (expected isolated, embedded or default)");
            }
            JSONObject launched = requireHost(manager, name)
                    .runPreview(project.dir.getAbsolutePath(),
                            args.optBoolean("fullscreen", false), mode);
            if (launched == null) {
                throw new Exception("Preview launch returned no"
                        + " state; treating as not started");
            }
            JSONObject out = new JSONObject(launched.toString());
            if (!out.has("project")) {
                out.put("project", project.dir.getAbsolutePath());
            }
            if (!out.has("mode")) out.put("mode", mode);
            if (!out.has("fullscreen")) {
                out.put("fullscreen",
                        args.optBoolean("fullscreen", false));
            }
            if (!out.has("status")) out.put("status", "building");
            com.opus.engine.build.BuildSession.Session session =
                    com.opus.engine.build.BuildSession
                            .forProject(project.dir
                                    .getAbsolutePath());
            if (session != null) {
                out.put("build", session.snapshot(false, 0));
            }
            return out;
        }
        if ("preview_stop".equals(name)) {
            requireHost(manager, name).stopPreview();
            return new JSONObject().put("stopped", true);
        }
        if ("preview_status".equals(name)) {
            JSONObject out;
            if (manager.host == null) {
                out = new JSONObject()
                        .put("status", "unavailable")
                        .put("mode", "none")
                        .put("isolated", false)
                        .put("pid", JSONObject.NULL)
                        .put("stackSize", 0)
                        .put("topActivity", JSONObject.NULL)
                        .put("uptimeMs", 0)
                        .put("hostAvailable", false);
            } else {
                JSONObject detail =
                        manager.host.previewStatusDetail();
                if (detail == null) {
                    throw new Exception("Preview status"
                            + " unavailable: host returned"
                            + " no state");
                }
                out = new JSONObject(detail.toString());
                out.put("hostAvailable", true);
                String previewProject =
                        out.optString("project", "");
                com.opus.engine.build.BuildSession.Session session =
                        previewProject.isEmpty()
                                ? com.opus.engine.build
                                        .BuildSession.current()
                                : com.opus.engine.build
                                        .BuildSession.forProject(
                                                previewProject);
                if (session != null) {
                    out.put("build",
                            session.snapshot(false, 0));
                }
            }
            return LogTools.attachStatusLogs(manager, token,
                    client, tool, args, out,
                    out.optString("project", ""));
        }
        // Inspecao/interacao: MCP so repassa pro host, que
        // conversa com a classe propria do preview
        // (PreviewInspector). Nenhuma logica aqui.
        if ("preview_inspect".equals(name)) {
            JSONObject result = requireHost(manager, name)
                    .previewInspect(args);
            if (result == null) {
                throw new Exception("preview_inspect"
                        + " returned no result");
            }
            return result;
        }
        if ("preview_find".equals(name)) {
            JSONObject result = requireHost(manager, name)
                    .previewFind(args);
            if (result == null) {
                throw new Exception("preview_find"
                        + " returned no result");
            }
            return result;
        }
        if ("preview_action".equals(name)) {
            JSONObject result = requireHost(manager, name)
                    .previewAction(args);
            if (result == null) {
                throw new Exception("preview_action"
                        + " returned no result");
            }
            return result;
        }
        if ("preview_fullscreen".equals(name)) {
            requireHost(manager, name).previewFullscreen();
            return new JSONObject().put("fullscreen", true);
        }
        if ("preview_minimize".equals(name)) {
            boolean minimize = args.optBoolean("minimize", true);
            requireHost(manager, name).previewMinimize(minimize);
            return new JSONObject().put("minimized", minimize);
        }
        if (name.startsWith("signatures_")) {
            return signatures(manager, name, args);
        }
        if (name.startsWith("icon_") || name.startsWith("theme_")
                || name.startsWith("symbols_")) {
            return AppearanceTools.execute(manager, name, args);
        }
        if ("preview_simulate_crash".equals(name)) {
            requireHost(manager, name).simulateCrash();
            return new JSONObject().put("simulated", true);
        }
        if ("ide_settings_get".equals(name)) {
            JSONObject out = manager.host == null
                    ? settingsFromPrefs(manager)
                    : manager.host.ideSettings();
            if (out == null) out = settingsFromPrefs(manager);
            out = new JSONObject(out.toString());
            out.put("hostAvailable", manager.host != null);
            out.put("currentProject", manager.host == null
                    || manager.host.currentProjectPath() == null
                    ? JSONObject.NULL
                    : manager.host.currentProjectPath());
            return out;
        }
        if ("ide_settings_set".equals(name)) {
            JSONObject settings = validateIdeSettings(args);
            McpHost host = requireHost(manager, name);
            host.applyIdeSettings(settings);
            JSONObject out = host.ideSettings();
            if (out == null) out = settingsFromPrefs(manager);
            out = new JSONObject(out.toString());
            out.put("applied", settings);
            if (settings.has("isolatedPreview")) {
                out.put("isolatedPreviewNote",
                        "Applies on the next preview launch");
            }
            return out;
        }
        if ("mcp_history_clear".equals(name)) {
            manager.clearHistory();
            return new JSONObject().put("cleared", true);
        }
        throw new Exception("Tool not implemented: " + name);
    }

    // ---------- build ----------

    private static JSONObject startBuild(final McpManager manager,
            String client, final String name, JSONObject args)
            throws Exception {
        final Models.ProjectInfo project =
                resolveProject(manager, args);
        String variant = args.optString("variant", "");
        if ("debug_start".equals(name) && variant.isEmpty()) {
            variant = "debug";
        }
        if (!variant.isEmpty()
                && !"debug".equals(variant)
                && !"release".equals(variant)
                && !"preview".equals(variant)
                && !"previewFull".equals(variant)) {
            throw new Exception("Invalid variant: " + variant
                    + " (expected debug, release, preview or"
                    + " previewFull)");
        }
        if (("preview".equals(variant)
                || "previewFull".equals(variant))
                && !"app".equals(project.config.kind)) {
            throw new Exception("variant=" + variant
                    + " requires kind=app; this project is kind="
                    + project.config.kind);
        }
        final String buildVariant = variant;
        // Um build por vez, qualquer origem: segundo pedido
        // nao empilha nem finge que comecou; devolve o que
        // esta rodando (mesmo estado da tela).
        com.opus.engine.build.BuildSession.Session running =
                com.opus.engine.build.BuildSession.current();
        if (running != null) {
            JSONObject busy = new JSONObject();
            busy.put("status", "already_running");
            busy.put("taskId", running.origin.taskId.isEmpty()
                    ? JSONObject.NULL : running.origin.taskId);
            busy.put("project", project.dir.getAbsolutePath());
            busy.put("runningBuild", running.snapshot(true, 50));
            return busy;
        }
        final JSONObject task = manager.tasks.create(client, name,
                project.dir.getAbsolutePath());
        final String taskId = task.optString("id");
        final String clientName = client;
        // Usuario ve na hora: projeto na aba Build, log ao
        // vivo da sessao unica, como se tivesse tocado.
        if (manager.host != null) {
            manager.host.showBuild(
                    project.dir.getAbsolutePath(), client, name,
                    buildVariant.isEmpty()
                            ? project.config.buildMode
                            : buildVariant);
        }
        final boolean installAfter = "debug_start".equals(name);
        new Thread(new Runnable() {
            @Override public void run() {
                String savedMode = project.config.buildMode;
                try {
                    Models.BuildResult result;
                    BuildEngine.Listener listener =
                            new BuildEngine.Listener() {
                        @Override public void onStep(String step,
                                                     float fraction) {
                            manager.tasks.update(task, "running",
                                    fraction, step, null);
                        }
                        @Override public void onLog(String line) {
                            manager.tasks.appendLog(task, line);
                        }
                    };
                    // Variant applies to this run only: the
                    // in-memory mode flips for the build and is
                    // restored after; config.json is not saved.
                    if ("debug".equals(buildVariant)
                            || "preview".equals(buildVariant)
                            || "previewFull".equals(buildVariant)) {
                        project.config.buildMode =
                                ProjectConfig.MODE_DEBUG;
                    } else if ("release".equals(buildVariant)) {
                        project.config.buildMode =
                                ProjectConfig.MODE_RELEASE;
                    }
                    com.opus.engine.build.BuildSession
                            .OriginScope scope =
                            com.opus.engine.build.BuildSession
                                    .markOrigin("mcp",
                                            clientName, name,
                                            buildVariant.isEmpty()
                                                    ? project.config
                                                            .buildMode
                                                    : buildVariant,
                                            taskId);
                    try {
                        if ("preview".equals(buildVariant)) {
                            result = BuildEngine.buildPreview(
                                    manager.ctx, project,
                                    listener);
                        } else if ("previewFull"
                                .equals(buildVariant)) {
                            result = BuildEngine
                                    .buildPreviewFull(
                                            manager.ctx, project,
                                            listener);
                        } else {
                            result = BuildEngine.build(
                                    manager.ctx, project,
                                    listener);
                        }
                    } finally {
                        scope.close();
                    }
                    // Prova na tarefa: versao/hash/fonte que
                    // a IA cita e o usuario confere na tela.
                    com.opus.engine.build.BuildSession.Session
                            done = com.opus.engine.build
                                    .BuildSession.forProject(
                                            project.dir
                                                    .getAbsolutePath());
                    if (done != null) {
                        manager.tasks.attach(task, "build",
                                done.snapshot(false, 0));
                        if (done.proof != null) {
                            manager.tasks.attach(task, "proof",
                                    done.proof);
                            manager.tasks.attach(task,
                                    "versionName", done.proof
                                            .optString(
                                                    "versionName",
                                                    done.configVersionName));
                            manager.tasks.attach(task,
                                    "versionCode", done.proof
                                            .optInt("versionCode",
                                                    done.configVersionCode));
                            manager.tasks.attach(task, "sha256",
                                    done.proof.optString(
                                            "sha256", ""));
                        }
                    }
                    manager.tasks.update(task, "completed", 1,
                            "Build completed",
                            result.apk == null ? ""
                                    : result.apk.getAbsolutePath());
                    if (installAfter) {
                        if (manager.host != null
                                && result.apk != null) {
                            manager.host.installApk(result.apk);
                        } else {
                            manager.tasks.appendLog(task,
                                    "WARNING: build done but"
                                    + " install skipped (IDE UI"
                                    + " host unavailable)");
                        }
                    }
                } catch (Throwable t) {
                    boolean cancelled = BuildEngine.isCancelled();
                    manager.tasks.appendLog(task,
                            "ERROR: " + t.getMessage());
                    manager.tasks.update(task,
                            cancelled ? "cancelled" : "failed", 0,
                            cancelled ? "Build cancelled"
                                    : "Build failed",
                            String.valueOf(t.getMessage()));
                } finally {
                    project.config.buildMode = savedMode;
                }
            }
        }, "opus-mcp-build").start();
        JSONObject out = new JSONObject();
        out.put("taskId", task.optString("id"));
        out.put("status", "running");
        out.put("project", project.dir.getAbsolutePath());
        out.put("kind", project.config.kind);
        out.put("variant", buildVariant.isEmpty()
                ? project.config.buildMode : buildVariant);
        out.put("configVersionName", project.config.versionName);
        out.put("configVersionCode", project.config.versionCode);
        out.put("shownOnScreen", manager.host != null);
        out.put("configMutated", false);
        return out;
    }

    private static JSONObject artifactInfo(McpManager manager,
            Models.ProjectInfo project) throws Exception {
        String kind = project.config.kind == null
                ? "app" : project.config.kind;
        String extension = "jar".equals(kind) ? ".jar"
                : "aar".equals(kind) ? ".aar" : ".apk";
        File artifact = latestArtifact(manager, project, extension);
        JSONObject out = new JSONObject();
        out.put("project", project.dir.getAbsolutePath());
        out.put("kind", kind);
        out.put("artifact", artifact == null ? JSONObject.NULL
                : artifact.getAbsolutePath());
        // Compatibility keys.
        out.put("apk", "app".equals(kind) && artifact != null
                ? artifact.getAbsolutePath() : JSONObject.NULL);
        // Versao do config ao lado da do artefato: divergiu,
        // o artefato e de antes da troca de versao.
        out.put("configVersionName", project.config.versionName);
        out.put("configVersionCode", project.config.versionCode);
        // Build rodando agora: o artefato em disco ainda e
        // o anterior ate esse build terminar.
        com.opus.engine.build.BuildSession.Session live =
                com.opus.engine.build.BuildSession.current();
        out.put("buildRunning", live != null);
        if (live != null) {
            out.put("runningBuild", live.snapshot(false, 0));
        }
        com.opus.engine.build.BuildSession.Session lastBuild =
                com.opus.engine.build.BuildSession.forProject(
                        project.dir.getAbsolutePath());
        if (lastBuild != null) {
            out.put("lastBuild", lastBuild.snapshot(false, 0));
        }
        if (artifact != null) {
            // Hash, data, versao do APK e freshness contra
            // o fonte atual (current/stale/unknown).
            JSONObject proof = com.opus.engine.build
                    .ArtifactProof.describe(manager.ctx,
                            project, artifact);
            java.util.Iterator<String> keys = proof.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                out.put(key, proof.opt(key));
            }
            out.put("sizeBytes", artifact.length());
            out.put("modifiedAt", artifact.lastModified());
            if ("app".equals(kind)) {
                PackageInfo info = manager.ctx.getPackageManager()
                        .getPackageArchiveInfo(
                                artifact.getAbsolutePath(), 0);
                if (info != null) {
                    out.put("package", info.packageName);
                    out.put("versionName", info.versionName);
                    out.put("versionCode", info.versionCode);
                }
            } else {
                int entries = 0;
                int classes = 0;
                boolean hasManifest = false;
                boolean hasClassesJar = false;
                java.util.zip.ZipFile zip = null;
                try {
                    zip = new java.util.zip.ZipFile(artifact);
                    java.util.Enumeration<? extends
                            java.util.zip.ZipEntry> all =
                            zip.entries();
                    while (all.hasMoreElements()) {
                        java.util.zip.ZipEntry entry =
                                all.nextElement();
                        entries++;
                        if (entry.getName().endsWith(".class")) {
                            classes++;
                        }
                        if ("AndroidManifest.xml".equals(
                                entry.getName())) {
                            hasManifest = true;
                        }
                        if ("classes.jar".equals(entry.getName())) {
                            hasClassesJar = true;
                        }
                    }
                } catch (Throwable ignored) {
                } finally {
                    if (zip != null) {
                        try { zip.close(); } catch (Throwable ignored) {}
                    }
                }
                out.put("entries", entries);
                out.put("classes", classes);
                out.put("hasAndroidManifest", hasManifest);
                out.put("hasClassesJar", hasClassesJar);
            }
        }
        return out;
    }

    public static File latestArtifact(McpManager manager,
            Models.ProjectInfo project, String extension) {
        File best = null;
        File[] roots = new File[] {
                ProjectManager.projectOutputsDir(manager.ctx,
                        project.dir),
                new File(project.dir, "build"),
                new File(project.buildRoot(), "build")
        };
        for (File root : roots) {
            best = newerArtifact(root, extension, best, 0);
        }
        return best;
    }

    private static File newerArtifact(File dir, String extension,
                                      File best, int depth) {
        if (dir == null || depth > 4 || !dir.isDirectory()) {
            return best;
        }
        File[] files = dir.listFiles();
        if (files == null) return best;
        for (File file : files) {
            if (file.isDirectory()) {
                best = newerArtifact(file, extension, best,
                        depth + 1);
            } else if (file.getName().endsWith(extension)
                    && (best == null
                            || file.lastModified()
                                    > best.lastModified())) {
                best = file;
            }
        }
        return best;
    }

    public static File latestApk(McpManager manager,
                                  Models.ProjectInfo project) {
        return latestArtifact(manager, project, ".apk");
    }

    // ---------- listing ----------

    /**
     * One level by default (depth=1); depth=0 recursive.
     * The path filter is a real subtree: "app" never matches
     * "apple/...". truncated=true when limit cuts entries.
     */
    static JSONObject listEntries(Models.ProjectInfo project,
            String path, int depth, int limit) throws Exception {
        String base = path == null ? "" : path.trim()
                .replace('\\', '/');
        while (base.startsWith("/")) base = base.substring(1);
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        File root = base.isEmpty() ? project.dir
                : ProjectManager.resolveInside(project.dir, base);
        if (!root.exists()) {
            throw new Exception("Path not found: " + base);
        }
        List<Models.FileEntry> found =
                new ArrayList<Models.FileEntry>();
        if (root.isFile()) {
            found.add(new Models.FileEntry(root,
                    ProjectManager.relativePath(project.dir, root)));
        } else {
            collect(project, root, depth, 1, found);
        }
        Collections.sort(found,
                new Comparator<Models.FileEntry>() {
            @Override public int compare(Models.FileEntry a,
                                         Models.FileEntry b) {
                if (a.directory != b.directory) {
                    return a.directory ? -1 : 1;
                }
                return a.relativePath.compareToIgnoreCase(
                        b.relativePath);
            }
        });
        JSONArray entries = new JSONArray();
        for (Models.FileEntry entry : found) {
            if (entries.length() >= limit) break;
            entries.put(entryJson(entry));
        }
        JSONObject out = new JSONObject();
        out.put("project", project.dir.getAbsolutePath());
        out.put("path", base);
        out.put("depth", depth);
        out.put("entries", entries);
        out.put("count", entries.length());
        out.put("totalFound", found.size());
        out.put("truncated", found.size() > entries.length());
        return out;
    }

    private static void collect(Models.ProjectInfo project, File dir,
            int depth, int level, List<Models.FileEntry> out) {
        if (level > 64) return;
        File[] children = dir.listFiles();
        if (children == null) return;
        for (File child : children) {
            String relative =
                    ProjectManager.relativePath(project.dir, child);
            if (relative.equals("build")
                    || relative.equals("app/build")) {
                continue;
            }
            out.add(new Models.FileEntry(child, relative));
            if (child.isDirectory()
                    && (depth == 0 || level < depth)) {
                collect(project, child, depth, level + 1, out);
            }
        }
    }

    // ---------- signatures ----------

    private static JSONObject signatures(McpManager manager,
            String name, JSONObject args) throws Exception {
        if ("signatures_list".equals(name)) {
            JSONArray list = new JSONArray();
            for (SignatureManager.Saved saved
                    : SignatureManager.list(manager.ctx)) {
                list.put(signatureJson(manager, saved));
            }
            return new JSONObject().put("signatures", list)
                    .put("count", list.length());
        }
        if ("signatures_create".equals(name)) {
            SignatureManager.Saved saved = SignatureManager.create(
                    manager.ctx,
                    args.optString("name", ""),
                    args.optString("alias", "opus"),
                    args.optString("password", ""),
                    args.optString("owner", ""),
                    args.optInt("years", 25));
            return signatureJson(manager, saved);
        }
        SignatureManager.Saved found = null;
        for (SignatureManager.Saved saved
                : SignatureManager.list(manager.ctx)) {
            if (saved.id.equals(args.optString("id", ""))
                    || saved.name.equals(args.optString("name", ""))) {
                found = saved;
            }
        }
        if (found == null) {
            throw new Exception("Signing key not found");
        }
        if ("signatures_delete".equals(name)) {
            SignatureManager.delete(manager.ctx, found);
            return new JSONObject().put("deleted", found.name);
        }
        if ("signatures_rename".equals(name)) {
            String newName = args.optString("newName", "").trim();
            if (newName.isEmpty()) {
                throw new Exception(
                        "Missing required parameter: newName");
            }
            SignatureManager.rename(manager.ctx, found, newName);
            return signatureJson(manager, found);
        }
        // signatures_apply
        Models.ProjectInfo project = resolveProject(manager, args);
        project.config.signMode = "custom";
        project.config.keystorePath = SignatureManager
                .fileOf(manager.ctx, found).getAbsolutePath();
        project.config.keyAlias = found.alias;
        String projectKey = sandboxKey(project);
        String password = SignatureManager.password(manager.ctx, found);
        Prefs.setSignStorePassword(manager.ctx, projectKey, password);
        Prefs.setSignKeyPassword(manager.ctx, projectKey, password);
        ProjectManager.saveConfig(project);
        return new JSONObject().put("applied", found.name)
                .put("project", project.dir.getAbsolutePath());
    }

    private static JSONObject signatureJson(McpManager manager,
            SignatureManager.Saved saved) throws Exception {
        JSONObject out = new JSONObject();
        out.put("id", saved.id);
        out.put("name", saved.name);
        out.put("alias", saved.alias);
        out.put("subject", saved.subject);
        out.put("createdAt", saved.createdAt);
        out.put("validUntil", saved.validUntil);
        out.put("fingerprintSha256", saved.fingerprint);
        out.put("file", SignatureManager.fileOf(manager.ctx, saved)
                .getAbsolutePath());
        return out;
    }

    // ---------- IDE settings ----------

    static JSONObject settingsFromPrefs(McpManager manager)
            throws Exception {
        JSONObject out = new JSONObject();
        out.put("mode", Prefs.themeMode(manager.ctx));
        out.put("accent", Prefs.accent(manager.ctx));
        out.put("scale", Prefs.uiScalePercent(manager.ctx));
        out.put("keepAlive", Prefs.keepAlive(manager.ctx));
        out.put("isolatedPreview",
                Prefs.isolatedPreview(manager.ctx));
        out.put("navStyle", Prefs.navStyle(manager.ctx));
        out.put("glassOpacity", Prefs.glassOpacity(manager.ctx));
        out.put("glassBlur", Prefs.glassBlur(manager.ctx));
        out.put("accentTonePrimary",
                Prefs.accentTonePrimary(manager.ctx));
        out.put("accentToneSecondary",
                Prefs.accentToneSecondary(manager.ctx));
        out.put("language", Prefs.language(manager.ctx));
        return out;
    }

    private static JSONObject validateIdeSettings(JSONObject args)
            throws Exception {
        JSONObject out = new JSONObject();
        String[] strings = {"mode", "accent", "language"};
        for (String key : strings) {
            if (args.has(key)) out.put(key, args.optString(key, ""));
        }
        if (args.has("navStyle")) {
            String nav = args.optString("navStyle", "");
            if (!"floating".equals(nav) && !"flat".equals(nav)) {
                throw new Exception("Invalid navStyle: " + nav
                        + " (expected floating or flat)");
            }
            out.put("navStyle", nav);
        }
        String[] booleans = {"keepAlive", "isolatedPreview"};
        for (String key : booleans) {
            if (args.has(key)) {
                out.put(key, args.optBoolean(key, false));
            }
        }
        if (args.has("scale")) {
            out.put("scale", clamp(args.optInt("scale", 100),
                    85, 125));
        }
        if (args.has("glassOpacity")) {
            out.put("glassOpacity",
                    clamp(args.optInt("glassOpacity", 85), 0, 100));
        }
        if (args.has("glassBlur")) {
            out.put("glassBlur",
                    clamp(args.optInt("glassBlur", 12), 0, 40));
        }
        if (args.has("accentTonePrimary")) {
            out.put("accentTonePrimary", clamp(
                    args.optInt("accentTonePrimary", 0), -40, 40));
        }
        if (args.has("accentToneSecondary")) {
            out.put("accentToneSecondary", clamp(
                    args.optInt("accentToneSecondary", 0), -40, 40));
        }
        if (out.length() == 0) {
            throw new Exception("No IDE settings given");
        }
        return out;
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    /** preview_control: internet ao vivo, restart, modo. */
    private static JSONObject previewControl(
            McpManager manager, JSONObject args)
            throws Exception {
        String action = args.optString("action", "");
        McpHost host = requireHost(manager, "preview_control");
        if ("internet".equals(action)) {
            if (!args.has("internet")) {
                throw new Exception(
                        "Missing required parameter: internet");
            }
            boolean allowed = args.optBoolean("internet", false);
            Models.ProjectInfo project =
                    resolveProject(manager, args);
            new com.opus.engine.sandbox.SandboxPermissions(
                    manager.ctx, sandboxKey(project))
                    .setNetworkAllowed(allowed);
            JSONObject out = host.previewSetInternetLive(allowed);
            out.put("action", action);
            out.put("project", project.dir.getAbsolutePath());
            return out;
        }
        if ("restart".equals(action)) {
            JSONObject out = host.previewRestart();
            out.put("action", action);
            return out;
        }
        if ("mode".equals(action)) {
            String mode = args.optString("mode", "");
            if (!"isolated".equals(mode)
                    && !"embedded".equals(mode)) {
                throw new Exception(
                        "mode must be isolated or embedded");
            }
            JSONObject settings = new JSONObject();
            settings.put("isolatedPreview",
                    "isolated".equals(mode));
            host.applyIdeSettings(settings);
            return new JSONObject().put("action", action)
                    .put("mode", mode)
                    .put("appliesOn", "next preview launch");
        }
        throw new Exception("Unknown preview_control action: "
                + action + " (internet, restart or mode)");
    }

    // ---------- utilities ----------

    public static Models.ProjectInfo resolveProject(
            McpManager manager, JSONObject args) throws Exception {
        String wanted = args == null
                ? "" : args.optString("project", "");
        if (wanted.isEmpty() && manager.host != null
                && manager.host.currentProjectPath() != null) {
            wanted = manager.host.currentProjectPath();
        }
        List<Models.ProjectInfo> projects =
                ProjectManager.listProjects(manager.ctx);
        for (Models.ProjectInfo project : projects) {
            if (wanted.isEmpty()
                    || wanted.equals(project.dir.getAbsolutePath())
                    || wanted.equals(project.config.name)
                    || wanted.equals(project.dir.getName())) {
                return project;
            }
        }
        throw new Exception(wanted.isEmpty()
                ? "No project open or found"
                : "Project not found: " + wanted);
    }

    public static JSONObject projectJson(McpManager manager,
            Models.ProjectInfo project) throws Exception {
        JSONObject out = new JSONObject();
        out.put("name", project.config.name);
        out.put("path", project.dir.getAbsolutePath());
        out.put("buildRoot", project.buildRoot().getAbsolutePath());
        out.put("appDir", project.appDir().getAbsolutePath());
        out.put("package", project.config.packageName);
        out.put("type", project.config.type);
        out.put("kind", project.config.kind);
        out.put("gradle", project.config.gradle);
        out.put("pinned", project.config.pinned);
        out.put("archived", project.config.archived);
        out.put("language", project.config.typeLabel());
        out.put("useDx", project.config.useDx);
        out.put("deviceType", project.config.deviceType);
        out.put("tvOnly", project.config.tvOnly);
        out.put("versionName", project.config.versionName);
        out.put("versionCode", project.config.versionCode);
        out.put("javaVersion", project.config.javaVersion);
        out.put("minSdk", project.config.minSdk);
        out.put("targetSdk", project.config.targetSdk);
        out.put("buildMode", project.config.buildMode);
        out.put("minify", project.config.minify);
        out.put("obfuscate", project.config.obfuscate);
        out.put("files", project.files);
        out.put("sizeBytes", project.sizeBytes);
        out.put("modifiedAt", project.modifiedAt);
        out.put("current", manager.host != null
                && project.dir.getAbsolutePath()
                        .equals(manager.host.currentProjectPath()));
        out.put("config", project.config.toJson());
        com.opus.engine.ProjectIcon icon =
                com.opus.engine.ProjectIcon.load(project.buildRoot());
        out.put("hasIcon", icon != null);
        out.put("iconImage", icon != null && icon.image);
        com.opus.engine.ProjectTheme theme =
                com.opus.engine.ProjectTheme.load(
                        project.buildRoot());
        out.put("themeMode", theme == null
                ? JSONObject.NULL : theme.mode);
        return out;
    }

    private static JSONObject entryJson(Models.FileEntry entry)
            throws Exception {
        return new JSONObject()
                .put("path", entry.relativePath)
                .put("name", entry.name())
                .put("directory", entry.directory)
                .put("sizeBytes", entry.size);
    }

    /**
     * Applies config args (flat, plus nested gradleSettings /
     * native objects) onto config. Validates kind/device
     * combinations instead of silently coercing them.
     */
    private static ProjectConfig configFromArgs(JSONObject args,
            ProjectConfig config, boolean creating)
            throws Exception {
        if (args.has("name")) {
            config.name = args.optString("name", config.name);
        }
        if (args.has("package")) {
            config.packageName =
                    args.optString("package", config.packageName);
        }
        if (args.has("type")) {
            String type = args.optString("type", config.type);
            if (!ProjectConfig.TYPE_JAVA.equals(type)
                    && !ProjectConfig.TYPE_KOTLIN.equals(type)
                    && !ProjectConfig.TYPE_BOTH.equals(type)) {
                throw new Exception("Invalid type: " + type
                        + " (expected java, kotlin or both)");
            }
            config.type = type;
        }
        if (args.has("kind")) {
            String kind = args.optString("kind", config.kind);
            if (!"app".equals(kind) && !"jar".equals(kind)
                    && !"aar".equals(kind)) {
                throw new Exception("Invalid kind: " + kind
                        + " (expected app; jar/aar only on"
                        + " legacy library projects)");
            }
            if (creating && !"app".equals(kind)) {
                throw new Exception("projects_create creates"
                        + " app projects only; kind=" + kind
                        + " library creation was removed"
                        + " (legacy library projects still open"
                        + " and build)");
            }
            if (!creating && !"app".equals(kind)
                    && !kind.equals(config.kind)) {
                throw new Exception("kind cannot be changed to "
                        + kind + ": library creation/conversion"
                        + " was removed (this project is kind="
                        + config.kind + "; legacy library"
                        + " projects keep their kind)");
            }
            config.kind = kind;
        }
        if (creating) config.kind = "app";
        if (args.has("useDx")) {
            config.useDx = args.optBoolean("useDx", config.useDx);
        }
        if (args.has("pinned")) {
            config.pinned = args.optBoolean("pinned",
                    config.pinned);
        }
        if (args.has("archived")) {
            config.archived = args.optBoolean("archived",
                    config.archived);
        }
        if (args.has("javaVersion")) {
            config.javaVersion = ProjectConfig.normalizeJavaVersion(
                    args.optString("javaVersion",
                            config.javaVersion));
        }
        if (args.has("minSdk")) {
            config.minSdk = args.optInt("minSdk", config.minSdk);
        }
        if (args.has("targetSdk")) {
            config.targetSdk =
                    args.optInt("targetSdk", config.targetSdk);
        }
        if (args.has("versionName")) {
            config.versionName =
                    args.optString("versionName", config.versionName);
        }
        if (args.has("versionCode")) {
            config.versionCode =
                    args.optInt("versionCode", config.versionCode);
        }
        if (args.has("buildMode")) {
            String mode = args.optString("buildMode", "");
            if (!ProjectConfig.MODE_DEBUG.equals(mode)
                    && !ProjectConfig.MODE_RELEASE.equals(mode)) {
                throw new Exception("Invalid buildMode: " + mode
                        + " (expected debug or release)");
            }
            config.buildMode = mode;
        }
        if (args.has("minify")) {
            config.minify = args.optBoolean("minify", config.minify);
        }
        if (args.has("obfuscate")) {
            config.obfuscate =
                    args.optBoolean("obfuscate", config.obfuscate);
        }
        if (args.has("transitiveDeps")) {
            config.transitiveDeps = args.optBoolean(
                    "transitiveDeps", config.transitiveDeps);
        }
        if (args.has("deviceType")) {
            String device = args.optString("deviceType", "");
            if (!ProjectConfig.DEVICE_PHONE.equals(device)
                    && !ProjectConfig.DEVICE_TV.equals(device)) {
                throw new Exception("Invalid deviceType: " + device
                        + " (expected phone or tv)");
            }
            config.deviceType = device;
            if (config.isTv()) config.useDx = true;
        }
        if (args.has("tvOnly")) {
            config.tvOnly = args.optBoolean("tvOnly", config.tvOnly);
        }
        if (args.has("signMode")) {
            String sign = args.optString("signMode", config.signMode);
            if (!"debug".equals(sign) && !"custom".equals(sign)) {
                throw new Exception("Invalid signMode: " + sign
                        + " (expected debug or custom)");
            }
            config.signMode = sign;
        }
        if (args.has("repositories")) {
            config.repositories.clear();
            Object value = args.opt("repositories");
            if (value instanceof JSONArray) {
                JSONArray array = (JSONArray) value;
                for (int i = 0; i < array.length(); i++) {
                    String repo = array.optString(i, "").trim();
                    if (!repo.isEmpty()) {
                        config.repositories.add(repo);
                    }
                }
            }
        }
        // Gradle (flat + nested gradleSettings)
        if (args.has("gradle")) {
            config.gradle = args.optBoolean("gradle", config.gradle);
        }
        if (args.has("gradleRoot")) {
            config.gradleRoot =
                    args.optString("gradleRoot", config.gradleRoot);
        }
        if (args.has("gradleModule")) {
            config.gradleModule = args.optString("gradleModule",
                    config.gradleModule);
        }
        JSONObject gradleSettings =
                args.optJSONObject("gradleSettings");
        if (args.has("gradleStacktrace") || has(gradleSettings,
                "stacktrace")) {
            config.gradleStacktrace = boolArg(args, gradleSettings,
                    "gradleStacktrace", "stacktrace",
                    config.gradleStacktrace);
        }
        if (args.has("gradleInfo") || has(gradleSettings, "info")) {
            config.gradleInfo = boolArg(args, gradleSettings,
                    "gradleInfo", "info", config.gradleInfo);
        }
        if (args.has("gradleOffline")
                || has(gradleSettings, "offline")) {
            config.gradleOffline = boolArg(args, gradleSettings,
                    "gradleOffline", "offline",
                    config.gradleOffline);
        }
        if (args.has("gradleParallel")
                || has(gradleSettings, "parallel")) {
            config.gradleParallel = boolArg(args, gradleSettings,
                    "gradleParallel", "parallel",
                    config.gradleParallel);
        }
        if (args.has("gradleWorkers")
                || has(gradleSettings, "workers")) {
            config.gradleWorkers = intArg(args, gradleSettings,
                    "gradleWorkers", "workers",
                    config.gradleWorkers);
        }
        if (args.has("gradleHeapMb")
                || has(gradleSettings, "heapMb")) {
            config.gradleHeapMb = intArg(args, gradleSettings,
                    "gradleHeapMb", "heapMb", config.gradleHeapMb);
        }
        if (args.has("gradleFlags") || has(gradleSettings, "flags")) {
            config.gradleFlags = stringArg(args, gradleSettings,
                    "gradleFlags", "flags", config.gradleFlags);
        }
        if (args.has("gradleAbis") || has(gradleSettings, "abis")) {
            config.gradleAbis = stringArg(args, gradleSettings,
                    "gradleAbis", "abis", config.gradleAbis);
        }
        // Native (flat native* + nested native object)
        JSONObject nativeObj = args.optJSONObject("native");
        if (args.has("nativeEnabled") || has(nativeObj, "enabled")) {
            config.nativeEnabled = boolArg(args, nativeObj,
                    "nativeEnabled", "enabled",
                    config.nativeEnabled);
        }
        if (args.has("nativeLanguage")
                || has(nativeObj, "language")) {
            config.nativeLanguage = stringArg(args, nativeObj,
                    "nativeLanguage", "language",
                    config.nativeLanguage);
        }
        if (args.has("nativeLibraryName")
                || has(nativeObj, "libraryName")) {
            config.nativeLibraryName = stringArg(args, nativeObj,
                    "nativeLibraryName", "libraryName",
                    config.nativeLibraryName);
        }
        if (args.has("nativeAbi") || has(nativeObj, "abi")) {
            config.nativeAbi = stringArg(args, nativeObj,
                    "nativeAbi", "abi", config.nativeAbi);
        }
        if (args.has("nativeAbis") || has(nativeObj, "abis")) {
            config.nativeAbis = stringArg(args, nativeObj,
                    "nativeAbis", "abis", config.nativeAbis);
        }
        if (args.has("nativeApiLevel")
                || has(nativeObj, "apiLevel")) {
            config.nativeApiLevel = intArg(args, nativeObj,
                    "nativeApiLevel", "apiLevel",
                    config.nativeApiLevel);
        }
        if (args.has("nativeBuildType")
                || has(nativeObj, "buildType")) {
            config.nativeBuildType = stringArg(args, nativeObj,
                    "nativeBuildType", "buildType",
                    config.nativeBuildType);
        }
        if (args.has("nativeCStandard")
                || has(nativeObj, "cStandard")) {
            config.nativeCStandard = stringArg(args, nativeObj,
                    "nativeCStandard", "cStandard",
                    config.nativeCStandard);
        }
        if (args.has("nativeCppStandard")
                || has(nativeObj, "cppStandard")) {
            config.nativeCppStandard = stringArg(args, nativeObj,
                    "nativeCppStandard", "cppStandard",
                    config.nativeCppStandard);
        }
        if (args.has("nativeOptimization")
                || has(nativeObj, "optimization")) {
            config.nativeOptimization = stringArg(args, nativeObj,
                    "nativeOptimization", "optimization",
                    config.nativeOptimization);
        }
        if (args.has("nativeDebugSymbols")
                || has(nativeObj, "debugSymbols")) {
            config.nativeDebugSymbols = boolArg(args, nativeObj,
                    "nativeDebugSymbols", "debugSymbols",
                    config.nativeDebugSymbols);
        }
        if (args.has("nativePic") || has(nativeObj, "pic")) {
            config.nativePic = boolArg(args, nativeObj,
                    "nativePic", "pic", config.nativePic);
        }
        if (args.has("nativeLto") || has(nativeObj, "lto")) {
            config.nativeLto = boolArg(args, nativeObj,
                    "nativeLto", "lto", config.nativeLto);
        }
        if (args.has("nativeWarnings")
                || has(nativeObj, "warnings")) {
            config.nativeWarnings = stringArg(args, nativeObj,
                    "nativeWarnings", "warnings",
                    config.nativeWarnings);
        }
        if (args.has("nativeCompilerFlags")
                || has(nativeObj, "compilerFlags")) {
            config.nativeCompilerFlags = stringArg(args, nativeObj,
                    "nativeCompilerFlags", "compilerFlags",
                    config.nativeCompilerFlags);
        }
        if (args.has("nativeLinkerFlags")
                || has(nativeObj, "linkerFlags")) {
            config.nativeLinkerFlags = stringArg(args, nativeObj,
                    "nativeLinkerFlags", "linkerFlags",
                    config.nativeLinkerFlags);
        }
        if (args.has("nativeIncludeDirs")
                || has(nativeObj, "includeDirs")) {
            config.nativeIncludeDirs = stringArg(args, nativeObj,
                    "nativeIncludeDirs", "includeDirs",
                    config.nativeIncludeDirs);
        }
        if (args.has("nativeLibraryDirs")
                || has(nativeObj, "libraryDirs")) {
            config.nativeLibraryDirs = stringArg(args, nativeObj,
                    "nativeLibraryDirs", "libraryDirs",
                    config.nativeLibraryDirs);
        }
        if (args.has("nativeDependencies")
                || has(nativeObj, "dependencies")) {
            config.nativeDependencies = stringArg(args, nativeObj,
                    "nativeDependencies", "dependencies",
                    config.nativeDependencies);
        }
        if (args.has("nativeUseCmake")
                || has(nativeObj, "useCmake")) {
            config.nativeUseCmake = boolArg(args, nativeObj,
                    "nativeUseCmake", "useCmake",
                    config.nativeUseCmake);
        }
        if (args.has("nativeParallelJobs")
                || has(nativeObj, "parallelJobs")) {
            config.nativeParallelJobs = clamp(intArg(args,
                    nativeObj, "nativeParallelJobs", "parallelJobs",
                    config.nativeParallelJobs), 0, 16);
        }
        // Guards: library kinds have no TV/launcher semantics.
        if (!"app".equals(config.kind)
                && (config.tvOnly || config.isTv())) {
            throw new Exception("kind=" + config.kind
                    + " cannot be a TV project (deviceType/tvOnly"
                    + " require kind=app)");
        }
        if (config.id == null || config.id.isEmpty()) {
            config.id = config.name;
        }
        return config;
    }

    private static boolean has(JSONObject object, String key) {
        return object != null && object.has(key);
    }

    private static boolean boolArg(JSONObject args, JSONObject nested,
            String flat, String nestedKey, boolean fallback) {
        if (args.has(flat)) return args.optBoolean(flat, fallback);
        return nested.optBoolean(nestedKey, fallback);
    }

    private static int intArg(JSONObject args, JSONObject nested,
            String flat, String nestedKey, int fallback) {
        if (args.has(flat)) return args.optInt(flat, fallback);
        return nested.optInt(nestedKey, fallback);
    }

    private static String stringArg(JSONObject args,
            JSONObject nested, String flat, String nestedKey,
            String fallback) {
        if (args.has(flat)) return args.optString(flat, fallback);
        return nested.optString(nestedKey, fallback);
    }
}
