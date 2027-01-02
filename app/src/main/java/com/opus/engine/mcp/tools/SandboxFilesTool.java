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
 * Tools MCP de arquivos do sandbox do projeto.
 */
final class SandboxFilesTool {

    private SandboxFilesTool() {}

    // ---------- sandbox files ----------

    static File areaDir(SandboxStorage storage, String area)
            throws Exception {
        if ("files".equals(area)) return storage.filesDir;
        if ("cache".equals(area)) return storage.cacheDir;
        if ("external".equals(area)) return storage.externalDir;
        throw new Exception("Invalid area: " + area
                + " (expected files, cache or external)");
    }

    static JSONObject sandboxFiles(McpManager manager,
            Models.ProjectInfo project, String key, String name,
            JSONObject args) throws Exception {
        SandboxStorage storage = new SandboxStorage(manager.ctx, key);
        String area = args.optString("area", "files");
        File areaRoot = areaDir(storage, area);
        String path = args.optString("path", "");
        File target = SandboxStorage.containedChild(areaRoot, path);
        if (target == null) {
            throw new Exception("Path escapes the sandbox area: "
                    + path);
        }
        if ("sandbox_files_list".equals(name)) {
            if (!target.exists()) {
                throw new Exception("Sandbox path not found: "
                        + area + "/" + path);
            }
            int depth = args.optInt("depth", 1);
            int limit = Math.max(1, Math.min(5000,
                    args.optInt("limit", 1000)));
            List<File> found = new ArrayList<File>();
            if (target.isFile()) {
                found.add(target);
            } else {
                collect(target, depth, 1, found);
            }
            Collections.sort(found, new Comparator<File>() {
                @Override public int compare(File a, File b) {
                    if (a.isDirectory() != b.isDirectory()) {
                        return a.isDirectory() ? -1 : 1;
                    }
                    return a.getAbsolutePath()
                            .compareToIgnoreCase(
                                    b.getAbsolutePath());
                }
            });
            JSONArray entries = new JSONArray();
            for (File file : found) {
                if (entries.length() >= limit) break;
                entries.put(new JSONObject()
                        .put("path", relative(areaRoot, file))
                        .put("name", file.getName())
                        .put("directory", file.isDirectory())
                        .put("sizeBytes", file.isDirectory()
                                ? 0 : file.length())
                        .put("modifiedAt", file.lastModified()));
            }
            return new JSONObject()
                    .put("project", project.dir.getAbsolutePath())
                    .put("sandboxKey", key)
                    .put("area", area)
                    .put("path", path)
                    .put("depth", depth)
                    .put("entries", entries)
                    .put("count", entries.length())
                    .put("totalFound", found.size())
                    .put("truncated",
                            found.size() > entries.length());
        }
        if ("sandbox_files_read".equals(name)) {
            if (!target.isFile()) {
                throw new Exception("Sandbox file not found: "
                        + area + "/" + path);
            }
            String text = Files.readText(target);
            String[] lines = text.split("\n", -1);
            int start = Math.max(1, args.optInt("startLine", 1));
            int end = args.optInt("endLine", 0);
            if (end <= 0) end = lines.length;
            StringBuilder out = new StringBuilder();
            for (int i = start;
                    i <= Math.min(end, lines.length); i++) {
                out.append(lines[i - 1]);
                if (i < Math.min(end, lines.length)) {
                    out.append('\n');
                }
            }
            return new JSONObject()
                    .put("area", area)
                    .put("path", path)
                    .put("totalLines", lines.length)
                    .put("sizeBytes", target.length())
                    .put("content", McpHistory.truncate(
                            out.toString(), 200000));
        }
        // sandbox_files_delete: path unico ou paths[],
        // valida todos antes de apagar qualquer um.
        List<String> paths = FileTools.pathList(args, path);
        List<File> targets = new ArrayList<File>();
        List<String> kept = new ArrayList<String>();
        String root = areaRoot.getCanonicalPath();
        for (String item : paths) {
            File file = SandboxStorage.containedChild(
                    areaRoot, item);
            if (file == null) {
                throw new Exception("Path escapes the sandbox"
                        + " area, nothing deleted: " + item);
            }
            String canonical = file.getCanonicalPath();
            if (canonical.equals(root)) {
                throw new Exception("Refusing to delete the"
                        + " sandbox area root; use"
                        + " sandbox_clear instead: " + item);
            }
            if (!file.exists()) {
                throw new Exception("Sandbox path not found,"
                        + " nothing deleted: "
                        + area + "/" + item);
            }
            boolean covered = false;
            for (File parent : targets) {
                if (canonical.startsWith(
                        parent.getCanonicalPath()
                                + File.separator)) {
                    covered = true;
                    break;
                }
            }
            if (!covered) {
                targets.add(file);
                kept.add(item);
            }
        }
        JSONArray deleted = new JSONArray();
        for (int i = 0; i < targets.size(); i++) {
            Files.deleteRecursive(targets.get(i));
            deleted.put(kept.get(i));
        }
        return new JSONObject().put("deleted", deleted)
                .put("count", deleted.length())
                .put("area", area)
                .put("sandboxKey", key);
    }

    static void collect(File dir, int depth, int level,
                                List<File> out) {
        if (level > 64) return;
        File[] children = dir.listFiles();
        if (children == null) return;
        for (File child : children) {
            out.add(child);
            if (child.isDirectory()
                    && (depth == 0 || level < depth)) {
                collect(child, depth, level + 1, out);
            }
        }
    }

    static String relative(File root, File file) {
        try {
            String rootPath = root.getCanonicalPath();
            String filePath = file.getCanonicalPath();
            if (filePath.startsWith(rootPath + File.separator)) {
                return filePath.substring(rootPath.length() + 1)
                        .replace(File.separatorChar, '/');
            }
        } catch (Throwable ignored) {}
        return file.getName();
    }
}
