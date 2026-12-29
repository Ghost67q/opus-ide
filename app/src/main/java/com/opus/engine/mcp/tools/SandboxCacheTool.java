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
 * Tools MCP de caches (lib-dex, maven, build).
 */
final class SandboxCacheTool {

    private SandboxCacheTool() {}

    // ---------- caches ----------

    static JSONObject caches(McpManager manager,
            String name, JSONObject args) throws Exception {
        String which = args.optString("cache", "all");
        if (!"all".equals(which) && !"lib-dex".equals(which)
                && !"maven".equals(which)
                && !"build-cache".equals(which)) {
            throw new Exception("Invalid cache: " + which
                    + " (expected all, lib-dex, maven or"
                    + " build-cache)");
        }
        JSONObject out = new JSONObject();
        long totalBytes = 0;
        if ("all".equals(which) || "lib-dex".equals(which)) {
            JSONObject info = cacheInfo(DexLibrary.cacheDirs(
                    manager.ctx));
            out.put("libDex", info);
            totalBytes += info.optLong("bytes");
            if ("cache_clear".equals(name)) {
                clearDirs(DexLibrary.cacheDirs(manager.ctx));
            }
        }
        if ("all".equals(which) || "maven".equals(which)) {
            File[] dirs = new File[] {
                    MavenSync.cacheDir(manager.ctx) };
            JSONObject info = cacheInfo(dirs);
            out.put("maven", info);
            totalBytes += info.optLong("bytes");
            if ("cache_clear".equals(name)) clearDirs(dirs);
        }
        if ("all".equals(which) || "build-cache".equals(which)) {
            // Build cache root minus the lib-dex subfolders,
            // which are reported/cleared separately.
            File root = BuildCache.root(manager.ctx);
            List<File> parts = new ArrayList<File>();
            File[] children = root.listFiles();
            if (children != null) {
                for (File child : children) {
                    if (!child.getName().equals("lib-dex-jar")
                            && !child.getName()
                                    .equals("lib-dex-dedup")) {
                        parts.add(child);
                    }
                }
            }
            File[] dirs = parts.toArray(new File[parts.size()]);
            JSONObject info = cacheInfo(dirs);
            info.put("path", root.getAbsolutePath());
            out.put("buildCache", info);
            totalBytes += info.optLong("bytes");
            if ("cache_clear".equals(name)) clearDirs(dirs);
        }
        out.put("cache", which);
        out.put("totalBytes", totalBytes);
        if ("cache_clear".equals(name)) {
            out.put("cleared", true);
            out.put("note", "Next build re-downloads/re-dexes"
                    + " what it needs");
        }
        return out;
    }

    static JSONObject cacheInfo(File[] dirs)
            throws Exception {
        long bytes = 0;
        int entries = 0;
        JSONArray paths = new JSONArray();
        for (File dir : dirs) {
            paths.put(dir.getAbsolutePath());
            if (!dir.exists()) continue;
            if (dir.isFile()) {
                entries++;
                bytes += dir.length();
            } else {
                File[] children = dir.listFiles();
                entries += children == null ? 0 : children.length;
                bytes += Files.sizeRecursive(dir);
            }
        }
        return new JSONObject()
                .put("paths", paths)
                .put("entries", entries)
                .put("bytes", bytes);
    }

    static void clearDirs(File[] dirs) {
        for (File dir : dirs) {
            File[] children = dir.listFiles();
            if (children != null) {
                for (File child : children) {
                    Files.deleteRecursive(child);
                }
            } else if (dir.isFile()) {
                dir.delete();
            }
        }
    }
}
