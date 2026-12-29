package com.opus.ide.plugins;

import com.opus.engine.Files;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.util.Arrays;

/**
 * files.read/write/list/exists/mkdir/delete do host,
 * sempre dentro do projeto atual (PluginHostPaths
 * confina e protege raiz/config.json/.opus/).
 */
final class PluginHostFiles {

    private static final int MAX_READ_BYTES = 1024 * 1024;
    private static final int MAX_WRITE_BYTES = 2 * 1024 * 1024;
    private static final int MAX_LIST_ENTRIES = 1000;

    private final PluginHostPaths paths;

    PluginHostFiles(PluginHostPaths paths) {
        this.paths = paths;
    }

    JSONObject filesRead(JSONObject p)
            throws Exception {
        File target = paths.resolveInProject(p);
        if (!target.isFile()) {
            throw new Exception("arquivo nao existe: "
                    + p.optString("path", ""));
        }
        byte[] bytes = Files.readBytes(target);
        boolean truncated = bytes.length > MAX_READ_BYTES;
        int length = truncated ? MAX_READ_BYTES : bytes.length;
        JSONObject out = new JSONObject();
        out.put("path", paths.relativePath(target));
        out.put("content", new String(bytes, 0, length,
                Files.UTF8));
        out.put("size", bytes.length);
        out.put("truncated", truncated);
        return out;
    }

    JSONObject filesWrite(JSONObject p)
            throws Exception {
        File target = paths.resolveInProject(p);
        paths.requireWritable(target, p.optString("path", ""));
        if (target.isDirectory()) {
            throw new Exception("caminho e uma pasta: "
                    + paths.relativePath(target));
        }
        String content = p.optString("content", null);
        if (content == null) {
            throw new Exception("content ausente");
        }
        byte[] bytes = content.getBytes(Files.UTF8);
        if (bytes.length > MAX_WRITE_BYTES) {
            throw new Exception("content acima do teto de "
                    + MAX_WRITE_BYTES + " bytes");
        }
        File parent = target.getParentFile();
        if (parent != null && !parent.exists()) {
            parent.mkdirs();
        }
        boolean append = p.optBoolean("append", false);
        FileOutputStream out = new FileOutputStream(
                target, append);
        try {
            out.write(bytes);
        } finally {
            out.close();
        }
        JSONObject result = new JSONObject();
        result.put("path", paths.relativePath(target));
        result.put("size", target.length());
        return result;
    }

    JSONObject filesList(JSONObject p)
            throws Exception {
        File target = paths.resolveInProject(p);
        if (!target.isDirectory()) {
            throw new Exception("pasta nao existe: "
                    + p.optString("path", ""));
        }
        File[] children = target.listFiles();
        JSONArray entries = new JSONArray();
        boolean truncated = false;
        if (children != null) {
            Arrays.sort(children);
            for (File child : children) {
                if (entries.length() >= MAX_LIST_ENTRIES) {
                    truncated = true;
                    break;
                }
                JSONObject entry = new JSONObject();
                entry.put("name", child.getName());
                entry.put("path", paths.relativePath(child));
                entry.put("directory", child.isDirectory());
                entry.put("size", child.isDirectory()
                        ? 0 : child.length());
                entry.put("modified", child.lastModified());
                entries.put(entry);
            }
        }
        JSONObject out = new JSONObject();
        out.put("path", paths.relativePath(target));
        out.put("entries", entries);
        out.put("truncated", truncated);
        return out;
    }

    JSONObject filesExists(JSONObject p)
            throws Exception {
        File target = paths.resolveInProject(p);
        JSONObject out = new JSONObject();
        out.put("path", paths.relativePath(target));
        out.put("exists", target.exists());
        out.put("directory", target.isDirectory());
        out.put("size", target.isFile() ? target.length() : 0);
        return out;
    }

    JSONObject filesMkdir(JSONObject p)
            throws Exception {
        File target = paths.resolveInProject(p);
        paths.requireWritable(target, p.optString("path", ""));
        boolean created = !target.exists()
                && target.mkdirs();
        if (!target.isDirectory()) {
            throw new Exception("nao criou a pasta: "
                    + paths.relativePath(target));
        }
        JSONObject out = new JSONObject();
        out.put("path", paths.relativePath(target));
        out.put("created", created);
        return out;
    }

    JSONObject filesDelete(JSONObject p)
            throws Exception {
        File target = paths.resolveInProject(p);
        paths.requireWritable(target, p.optString("path", ""));
        if (!target.exists()) {
            throw new Exception("caminho nao existe: "
                    + paths.relativePath(target));
        }
        // Recursivo dentro do projeto (confinado acima);
        // raiz/config/.opus ja barrados no requireWritable.
        Files.deleteRecursive(target);
        if (target.exists()) {
            throw new Exception("nao apagou: "
                    + paths.relativePath(target));
        }
        JSONObject out = new JSONObject();
        out.put("path", paths.relativePath(target));
        out.put("deleted", true);
        return out;
    }
}
