package com.opus.engine.mcp;

import com.opus.engine.Models;
import com.opus.engine.ProjectManager;
import com.opus.engine.version.VersionStore;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * Resumo estruturado de uma confirmacao MCP: acao, alvo,
 * itens afetados e detalhes formatados, sem JSON bruto.
 * Argumentos sensiveis nunca entram (redacao do historico).
 */
final class McpConfirmInfo {

    private static final int MAX_ITEMS = 60;
    private static final int MAX_DETAILS = 24;

    private McpConfirmInfo() {}

    static JSONObject build(McpManager manager, String client,
                            McpToolRegistry.Tool tool,
                            JSONObject args) {
        JSONObject info = new JSONObject();
        JSONObject safe = McpHistory.redactArgs(args);
        try {
            info.put("client", client);
            info.put("tool", tool.name);
            info.put("category", tool.category);
            info.put("operation", tool.description);
            info.put("consequences", tool.consequences);
            info.put("destructive", tool.alwaysConfirm);
            info.put("ideLogs", args.optBoolean("includeIdeLogs",
                    false) || "ide".equals(
                    args.optString("category", "")));
            Models.ProjectInfo project = null;
            try {
                project = McpTools.resolveProject(manager, args);
            } catch (Throwable ignored) {}
            if (project != null) {
                info.put("project", project.config.name);
                info.put("projectPath",
                        project.dir.getAbsolutePath());
            } else {
                info.put("project", args.optString("project",
                        manager.currentProjectPath()));
            }
            JSONArray items = new JSONArray();
            JSONArray details = new JSONArray();
            collect(manager, tool, args, safe, project,
                    items, details);
            info.put("items", items);
            info.put("details", details);
            // Compatibilidade: resumo curto, nao o JSON cru.
            info.put("resources", summary(items, details));
        } catch (Throwable ignored) {}
        return info;
    }

    private static void collect(McpManager manager,
            McpToolRegistry.Tool tool, JSONObject args,
            JSONObject safe, Models.ProjectInfo project,
            JSONArray items, JSONArray details) throws Exception {
        if ("version_commit".equals(tool.name)
                && project != null) {
            versionItems(manager, project, items);
        }
        Iterator<String> keys = safe.keys();
        List<String> sorted = new ArrayList<String>();
        while (keys.hasNext()) sorted.add(keys.next());
        Collections.sort(sorted);
        for (String key : sorted) {
            if ("project".equals(key)) continue;
            Object value = safe.opt(key);
            if (value instanceof JSONArray) {
                JSONArray array = (JSONArray) value;
                for (int i = 0; i < array.length()
                        && items.length() < MAX_ITEMS; i++) {
                    Object entry = array.opt(i);
                    items.put(item(key, describeEntry(key, entry,
                            project)));
                }
                if (array.length() > MAX_ITEMS) {
                    details.put(detail(key,
                            array.length() + " items"));
                }
            } else if (value instanceof JSONObject) {
                details.put(detail(key,
                        McpHistory.truncate(
                                value.toString(), 160)));
            } else if (isItemKey(key)) {
                items.put(item(key, describePath(
                        String.valueOf(value), project)));
            } else if (details.length() < MAX_DETAILS) {
                details.put(detail(key, format(value)));
            }
        }
    }

    private static boolean isItemKey(String key) {
        return "path".equals(key) || "destination".equals(key)
                || "message".equals(key);
    }

    private static String describeEntry(String key, Object entry,
            Models.ProjectInfo project) {
        if (entry instanceof JSONObject) {
            JSONObject obj = (JSONObject) entry;
            String path = obj.optString("path", "");
            if (!path.isEmpty()) {
                String content = obj.optString("content", "");
                return describePath(path, project)
                        + (obj.has("content")
                                ? " (" + content.length()
                                        + " chars)" : "");
            }
            String permission = obj.optString("permission", "");
            if (!permission.isEmpty()) {
                return permission + " = "
                        + (obj.optBoolean("granted", true)
                                ? "on" : "off");
            }
            return McpHistory.truncate(entry.toString(), 160);
        }
        return describePath(String.valueOf(entry), project);
    }

    /** Caminho com tipo/tamanho reais quando da pra conferir. */
    private static String describePath(String path,
            Models.ProjectInfo project) {
        if (project == null || path == null
                || path.isEmpty()) {
            return path == null ? "" : path;
        }
        try {
            File file = ProjectManager.resolveInside(
                    project.dir, path);
            if (!file.exists()) return path + " (new)";
            if (file.isDirectory()) return path + "/ (folder)";
            long kb = Math.max(1, file.length() / 1024);
            return path + " (" + kb + " KB)";
        } catch (Throwable t) {
            return path + " (outside project)";
        }
    }

    private static void versionItems(McpManager manager,
            Models.ProjectInfo project, JSONArray items) {
        try {
            VersionStore store = new VersionStore(
                    manager.ctx, project.dir);
            List<VersionStore.Commit> commits = store.list();
            Map<String, String> before = commits.isEmpty()
                    ? Collections.<String, String>emptyMap()
                    : commits.get(0).files;
            List<String> changed = VersionStore.changed(
                    before, store.currentHashes());
            for (String path : changed) {
                if (items.length() >= MAX_ITEMS) break;
                items.put(item("changed", path));
            }
            if (changed.size() > MAX_ITEMS) {
                items.put(item("changed", "+"
                        + (changed.size() - MAX_ITEMS)
                        + " more"));
            }
        } catch (Throwable ignored) {}
    }

    private static JSONObject item(String label, String value)
            throws Exception {
        return new JSONObject().put("label", label)
                .put("value", McpHistory.truncate(value, 240));
    }

    private static JSONObject detail(String label, String value)
            throws Exception {
        return new JSONObject().put("label", label)
                .put("value", McpHistory.truncate(value, 240));
    }

    private static String format(Object value) {
        if (value == null || value == JSONObject.NULL) {
            return "-";
        }
        if (value instanceof Boolean) {
            return ((Boolean) value).booleanValue()
                    ? "on" : "off";
        }
        return String.valueOf(value);
    }

    private static String summary(JSONArray items,
                                  JSONArray details) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < items.length() && i < 8; i++) {
            JSONObject item = items.optJSONObject(i);
            if (item == null) continue;
            if (out.length() > 0) out.append('\n');
            out.append(item.optString("value"));
        }
        if (items.length() > 8) {
            out.append("\n+").append(items.length() - 8)
                    .append(" more");
        }
        return out.toString();
    }
}
