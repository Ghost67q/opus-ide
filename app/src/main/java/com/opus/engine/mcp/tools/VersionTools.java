package com.opus.engine.mcp.tools;

import com.opus.engine.Models;
import com.opus.engine.mcp.McpManager;
import com.opus.engine.mcp.McpTools;
import com.opus.engine.version.VersionStore;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Versionamento local via MCP: mesmo VersionStore da tela
 * manual (Configuracoes de build / versionamento).
 */
public final class VersionTools {

    private VersionTools() {}

    public static JSONObject execute(McpManager manager,
            String name, JSONObject args) throws Exception {
        Models.ProjectInfo project =
                McpTools.resolveProject(manager, args);
        VersionStore store = new VersionStore(
                manager.ctx, project.dir);
        if ("version_commit".equals(name)) {
            List<VersionStore.Commit> before = store.list();
            Map<String, String> previous = before.isEmpty()
                    ? Collections.<String, String>emptyMap()
                    : before.get(0).files;
            List<String> changed = VersionStore.changed(
                    previous, store.currentHashes());
            if (changed.isEmpty() && !before.isEmpty()
                    && !args.optBoolean("allowEmpty", false)) {
                throw new Exception("Nothing changed since the"
                        + " last commit; pass allowEmpty=true"
                        + " to snapshot anyway");
            }
            VersionStore.Commit commit = store.commit(
                    args.optString("message", ""));
            JSONObject out = commitJson(commit);
            out.put("project", project.dir.getAbsolutePath());
            out.put("changedFiles", new JSONArray(changed));
            out.put("changedCount", changed.size());
            return out;
        }
        // version_status
        List<VersionStore.Commit> commits = store.list();
        int limit = Math.max(1, Math.min(50,
                args.optInt("limit", 10)));
        JSONArray list = new JSONArray();
        for (int i = 0; i < commits.size() && i < limit; i++) {
            list.put(commitJson(commits.get(i)));
        }
        Map<String, String> previous = commits.isEmpty()
                ? Collections.<String, String>emptyMap()
                : commits.get(0).files;
        List<String> changed = VersionStore.changed(
                previous, store.currentHashes());
        JSONObject out = new JSONObject();
        out.put("project", project.dir.getAbsolutePath());
        out.put("commits", list);
        out.put("commitCount", commits.size());
        out.put("changedFiles", new JSONArray(changed));
        out.put("changedCount", changed.size());
        out.put("clean", changed.isEmpty()
                && !commits.isEmpty());
        return out;
    }

    private static JSONObject commitJson(
            VersionStore.Commit commit) throws Exception {
        return new JSONObject()
                .put("id", commit.id)
                .put("time", commit.time)
                .put("message", commit.message)
                .put("fileCount", commit.files.size());
    }
}
