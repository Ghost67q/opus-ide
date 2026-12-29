package com.opus.engine.mcp.tools;

import com.opus.engine.Files;
import com.opus.engine.MavenSync;
import com.opus.engine.Models;
import com.opus.engine.buildgradler.GradleEngine;
import com.opus.engine.mcp.McpManager;
import com.opus.engine.mcp.McpTools;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;

/** MCP library/dependency tools (Maven + Gradle declared). */
public final class LibraryTools {

    private LibraryTools() {}
    // ---------- bibliotecas ----------

    public static JSONObject libs(final McpManager manager, String client,
                                   String name, JSONObject args)
            throws Exception {
        if ("libs_search".equals(name)) {
            String query = URLEncoder.encode(
                    args.optString("query", ""), "UTF-8");
            int limit = Math.max(1, Math.min(30, args.optInt("limit", 10)));
            String url = "https://search.maven.org/solrsearch/select?q="
                    + query + "&rows=" + limit + "&wt=json";
            JSONObject response = new JSONObject(httpGet(url));
            JSONArray docs = response.optJSONObject("response")
                    .optJSONArray("docs");
            JSONArray results = new JSONArray();
            for (int i = 0; i < docs.length(); i++) {
                JSONObject doc = docs.optJSONObject(i);
                results.put(new JSONObject()
                        .put("coordinate", doc.optString("id") + ":"
                                + doc.optString("latestVersion"))
                        .put("group", doc.optString("g"))
                        .put("artifact", doc.optString("a"))
                        .put("latestVersion",
                                doc.optString("latestVersion")));
            }
            return new JSONObject().put("results", results);
        }
        Models.ProjectInfo project = McpTools.resolveProject(manager, args);
        boolean gradle = project.config.gradle
                || GradleEngine.isGradleProject(project.buildRoot());
        if (gradle && "libs_list".equals(name)) {
            // Honest read of what the build declares; no
            // resolution/transitives are invented.
            JSONObject out = new JSONObject();
            out.put("project", project.dir.getAbsolutePath());
            out.put("buildRoot",
                    project.buildRoot().getAbsolutePath());
            out.put("source", "gradle-declared");
            out.put("declaredDependencies", new JSONArray(
                    GradleEngine.declaredDependencies(
                            project.buildRoot())));
            out.put("note", "Dependencies declared in the"
                    + " Gradle build files/catalog only;"
                    + " not resolved, no transitives.");
            out.put("repositories", repositories(project,
                    new JSONObject()));
            return out;
        }
        if (gradle && ("libs_add".equals(name)
                || "libs_remove".equals(name))) {
            throw new Exception(name + " edits libs.json and"
                    + " does not apply to Gradle projects;"
                    + " declare the dependency in the build"
                    + " files instead (see libs_list)");
        }
        File libsFile = new File(project.appDir(), "libs.json");
        JSONObject libs = libsFile.isFile()
                ? new JSONObject(Files.readText(libsFile)) : new JSONObject();
        if ("libs_list".equals(name)) {
            JSONObject out = new JSONObject();
            out.put("source", "libs.json");
            out.put("configured", libs);
            File cache = MavenSync.cacheDir(manager.ctx);
            out.put("downloadedCacheBytes", Files.sizeRecursive(cache));
            out.put("repositories", repositories(project, libs));
            return out;
        }
        if ("libs_repositories".equals(name)) {
            return new JSONObject()
                    .put("repositories", repositories(project, libs));
        }
        if ("libs_repositories_set".equals(name)) {
            project.config.repositories.clear();
            Object value = args.opt("repositories");
            if (value instanceof JSONArray) {
                JSONArray array = (JSONArray) value;
                for (int i = 0; i < array.length(); i++) {
                    String repo = array.optString(i, "").trim();
                    if (!repo.isEmpty()) {
                        project.config.repositories.add(repo);
                    }
                }
            } else {
                for (String repo : args.optString("repositories", "")
                        .split("[,\n]")) {
                    if (!repo.trim().isEmpty()) {
                        project.config.repositories.add(repo.trim());
                    }
                }
            }
            com.opus.engine.ProjectManager.saveConfig(project);
            return new JSONObject()
                    .put("repositories", repositories(project, libs));
        }
        if ("libs_add".equals(name)) {
            String coordinate = args.optString("coordinate", "");
            if (coordinate.trim().isEmpty()) {
                throw new Exception(
                        "Missing required parameter: coordinate");
            }
            String scope = "compileOnly".equals(args.optString("scope", ""))
                    ? "compileOnly" : "implementation";
            JSONArray deps = libs.optJSONArray(scope);
            if (deps == null) {
                deps = new JSONArray();
                libs.put(scope, deps);
            }
            boolean exists = false;
            for (int i = 0; i < deps.length(); i++) {
                if (coordinate.equals(deps.optString(i))) exists = true;
            }
            if (!exists) deps.put(coordinate);
            Files.writeText(libsFile, libs.toString(2));
            final JSONObject task = manager.tasks.create(client, name,
                    project.dir.getAbsolutePath());
            final Models.ProjectInfo target = project;
            new Thread(new Runnable() {
                @Override public void run() {
                    try {
                        MavenSync.sync(manager.ctx, target.appDir(),
                                target.config, new MavenSync.Log() {
                                    @Override public void line(String message) {
                                        manager.tasks.appendLog(task, message);
                                    }
                                });
                        manager.tasks.update(task, "completed", 1,
                                "Libraries downloaded", coordinate);
                    } catch (Throwable t) {
                        manager.tasks.update(task, "failed", 0,
                                "Download failed",
                                String.valueOf(t.getMessage()));
                    }
                }
            }, "opus-mcp-libs").start();
            return new JSONObject().put("added", coordinate)
                    .put("taskId", task.optString("id"));
        }
        if ("libs_remove".equals(name)) {
            String coordinate = args.optString("coordinate", "");
            for (String scope : new String[]{"implementation", "compileOnly"}) {
                JSONArray deps = libs.optJSONArray(scope);
                if (deps == null) continue;
                JSONArray kept = new JSONArray();
                for (int i = 0; i < deps.length(); i++) {
                    if (!coordinate.equals(deps.optString(i))) {
                        kept.put(deps.optString(i));
                    }
                }
                libs.put(scope, kept);
            }
            Files.writeText(libsFile, libs.toString(2));
            return new JSONObject().put("removed", coordinate);
        }
        throw new Exception("Unknown library tool: " + name);
    }

    public static JSONArray repositories(Models.ProjectInfo project,
                                          JSONObject libs) throws Exception {
        JSONArray out = new JSONArray();
        out.put("https://repo.maven.apache.org/maven2");
        out.put("https://dl.google.com/android/repository/addons_list-5.xml"
                .replace("addons_list-5.xml", "maven2"));
        for (String repo : project.config.repositories) out.put(repo);
        JSONArray fromLibs = libs.optJSONArray("repositories");
        if (fromLibs != null) {
            for (int i = 0; i < fromLibs.length(); i++) {
                out.put(fromLibs.optString(i));
            }
        }
        return out;
    }

    public static String httpGet(String url) throws Exception {
        HttpURLConnection connection =
                (HttpURLConnection) new URL(url).openConnection();
        connection.setConnectTimeout(15000);
        connection.setReadTimeout(20000);
        BufferedReader reader = new BufferedReader(new InputStreamReader(
                connection.getInputStream(), "UTF-8"));
        StringBuilder out = new StringBuilder();
        String line;
        while ((line = reader.readLine()) != null) out.append(line);
        reader.close();
        return out.toString();
    }


}
