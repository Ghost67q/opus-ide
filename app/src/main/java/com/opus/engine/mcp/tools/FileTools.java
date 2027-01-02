package com.opus.engine.mcp.tools;

import com.opus.engine.Files;
import com.opus.engine.Models;
import com.opus.engine.ProjectManager;
import com.opus.engine.mcp.McpHistory;
import com.opus.engine.mcp.McpManager;
import com.opus.engine.mcp.McpTools;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** MCP project file tools (read, search, edit with diff). */
public final class FileTools {

    private FileTools() {}
    // ---------- arquivos ----------

    public static JSONObject files(McpManager manager, String name,
                                    JSONObject args) throws Exception {
        Models.ProjectInfo project = McpTools.resolveProject(manager, args);
        String path = args.optString("path", "");
        if ("files_read".equals(name)) {
            File file = ProjectManager.resolveInside(project.dir, path);
            if (!file.isFile()) throw new Exception("File not found: " + path);
            String text = Files.readText(file);
            int start = Math.max(1, args.optInt("startLine", 1));
            int end = args.optInt("endLine", 0);
            String[] lines = text.split("\n", -1);
            if (end <= 0) end = lines.length;
            StringBuilder out = new StringBuilder();
            for (int i = start; i <= Math.min(end, lines.length); i++) {
                out.append(lines[i - 1]);
                if (i < Math.min(end, lines.length)) out.append('\n');
            }
            return new JSONObject()
                    .put("path", path)
                    .put("totalLines", lines.length)
                    .put("content", McpHistory.truncate(out.toString(), 200000));
        }
        if ("files_search".equals(name)
                || "files_find_replace".equals(name)) {
            return searchOrReplace(project, name, args);
        }
        if ("files_stat".equals(name)) {
            File file = ProjectManager.resolveInside(project.dir, path);
            JSONObject out = new JSONObject();
            out.put("path", path);
            out.put("exists", file.exists());
            out.put("directory", file.isDirectory());
            out.put("sizeBytes", file.isDirectory()
                    ? Files.sizeRecursive(file) : file.length());
            out.put("modifiedAt", file.lastModified());
            out.put("text", ProjectManager.isTextFile(file));
            if (file.isFile() && ProjectManager.isTextFile(file)
                    && file.length() < 2 * 1024 * 1024) {
                out.put("lines", Files.readText(file)
                        .split("\n", -1).length);
            }
            return out;
        }
        if ("files_write".equals(name)) {
            JSONArray batch = args.optJSONArray("files");
            if (batch != null) {
                return writeBatch(project, batch);
            }
            File file = ProjectManager.resolveInside(project.dir, path);
            boolean existed = file.isFile();
            String before = existed ? Files.readText(file) : "";
            String content = args.optString("content", "");
            Files.writeText(file, content);
            return new JSONObject().put("path", path).put("written", true)
                    .put("created", !existed)
                    .put("diff", diff(before, content));
        }
        if ("files_edit".equals(name)) {
            File file = ProjectManager.resolveInside(project.dir, path);
            String before = Files.readText(file);
            String find = args.optString("find", "");
            if (find.isEmpty()) {
                throw new Exception("Missing required parameter: find");
            }
            String replacement = args.optString("replace", "");
            String after;
            int occurrences;
            if (args.optBoolean("regex", false)) {
                java.util.regex.Pattern pattern = compilePattern(
                        find, args);
                java.util.regex.Matcher matcher = pattern.matcher(before);
                occurrences = 0;
                while (matcher.find()) occurrences++;
                if (occurrences == 0) {
                    throw new Exception("Text not found in " + path);
                }
                after = args.optBoolean("all", true)
                        ? pattern.matcher(before)
                                .replaceAll(replacement)
                        : pattern.matcher(before)
                                .replaceFirst(replacement);
            } else {
                if (!before.contains(find)) {
                    throw new Exception("Text not found in " + path);
                }
                occurrences = countOccurrences(before, find);
                after = args.optBoolean("all", true)
                        ? before.replace(find, replacement)
                        : replaceFirstLiteral(before, find, replacement);
            }
            Files.writeText(file, after);
            return new JSONObject().put("path", path).put("edited", true)
                    .put("occurrences", occurrences)
                    .put("diff", diff(before, after));
        }
        if ("files_insert".equals(name)) {
            File file = ProjectManager.resolveInside(project.dir, path);
            String before = file.isFile() ? Files.readText(file) : "";
            List<String> lines = new ArrayList<String>();
            for (String line : before.split("\n", -1)) lines.add(line);
            int at = Math.max(0, Math.min(lines.size(),
                    args.optInt("line", lines.size() + 1) - 1));
            lines.add(at, args.optString("content", ""));
            StringBuilder after = new StringBuilder();
            for (int i = 0; i < lines.size(); i++) {
                if (i > 0) after.append('\n');
                after.append(lines.get(i));
            }
            Files.writeText(file, after.toString());
            return new JSONObject().put("path", path).put("inserted", true)
                    .put("diff", diff(before, after.toString()));
        }
        if ("files_delete".equals(name)) {
            return deleteBatch(project, args, path);
        }
        if ("files_mkdir".equals(name)) {
            List<String> paths = pathList(args, path);
            List<File> dirs = new ArrayList<File>();
            for (String item : paths) {
                File dir = ProjectManager.resolveInside(
                        project.dir, item);
                if (dir.isFile()) {
                    throw new Exception(
                            "Path is a file, not a folder: "
                                    + item);
                }
                dirs.add(dir);
            }
            JSONArray created = new JSONArray();
            for (int i = 0; i < dirs.size(); i++) {
                File dir = dirs.get(i);
                if (!dir.mkdirs() && !dir.isDirectory()) {
                    throw new Exception("Could not create "
                            + paths.get(i));
                }
                created.put(paths.get(i));
            }
            return new JSONObject().put("created", created)
                    .put("count", created.length());
        }
        if ("files_rename".equals(name)) {
            File file = ProjectManager.resolveInside(project.dir, path);
            String newName = args.optString("newName", "");
            if (newName.contains("/") || newName.contains("..")) {
                throw new Exception("Invalid name");
            }
            File target = new File(file.getParentFile(), newName);
            if (target.exists() || !file.renameTo(target)) {
                throw new Exception("Could not rename " + path);
            }
            return new JSONObject().put("renamed", path)
                    .put("to", ProjectManager.relativePath(project.dir, target));
        }
        if ("files_move".equals(name) || "files_copy".equals(name)) {
            File source = ProjectManager.resolveInside(project.dir, path);
            File target = ProjectManager.resolveInside(project.dir,
                    args.optString("destination", ""));
            if ("files_move".equals(name)) {
                if (target.getParentFile() != null) {
                    target.getParentFile().mkdirs();
                }
                if (target.exists() || !source.renameTo(target)) {
                    throw new Exception("Could not move " + path);
                }
            } else {
                copyRecursive(source, target);
            }
            return new JSONObject()
                    .put("files_move".equals(name) ? "moved" : "copied", path)
                    .put("to", args.optString("destination", ""));
        }
        throw new Exception("Unknown file tool: " + name);
    }

    /** paths[] ou path unico, deduplicado, teto de 200. */
    static List<String> pathList(JSONObject args, String path)
            throws Exception {
        List<String> out = new ArrayList<String>();
        JSONArray array = args.optJSONArray("paths");
        if (array != null) {
            for (int i = 0; i < array.length(); i++) {
                String item = array.optString(i, "").trim();
                if (!item.isEmpty() && !out.contains(item)) {
                    out.add(item);
                }
            }
        }
        if (path != null && !path.trim().isEmpty()
                && !out.contains(path.trim())) {
            out.add(path.trim());
        }
        if (out.isEmpty()) {
            throw new Exception(
                    "Missing required parameter: path or paths");
        }
        if (out.size() > 200) {
            throw new Exception("Too many paths: "
                    + out.size() + " (max 200 per call)");
        }
        return out;
    }

    /**
     * Delecao em lista: valida todos os itens antes de
     * apagar qualquer um; item fora do projeto, raiz ou
     * inexistente cancela a chamada inteira nomeando o item.
     */
    private static JSONObject deleteBatch(
            Models.ProjectInfo project, JSONObject args,
            String path) throws Exception {
        List<String> paths = pathList(args, path);
        List<File> targets = new ArrayList<File>();
        List<String> kept = new ArrayList<String>();
        String root = project.dir.getCanonicalPath();
        for (String item : paths) {
            File file = ProjectManager.resolveInside(
                    project.dir, item);
            String canonical = file.getCanonicalPath();
            if (canonical.equals(root)) {
                throw new Exception("Deleting the project root"
                        + " is not allowed: " + item);
            }
            if (!file.exists()) {
                throw new Exception("Path not found, nothing"
                        + " deleted: " + item);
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
                .put("count", deleted.length());
    }

    /** Criacao/escrita em lista: valida tudo antes. */
    private static JSONObject writeBatch(
            Models.ProjectInfo project, JSONArray batch)
            throws Exception {
        if (batch.length() == 0 || batch.length() > 200) {
            throw new Exception("files must have 1..200 items");
        }
        List<File> targets = new ArrayList<File>();
        List<String> paths = new ArrayList<String>();
        List<String> contents = new ArrayList<String>();
        for (int i = 0; i < batch.length(); i++) {
            JSONObject item = batch.optJSONObject(i);
            if (item == null) {
                throw new Exception(
                        "files[" + i + "] must be an object");
            }
            String itemPath = item.optString("path", "").trim();
            if (itemPath.isEmpty() || !item.has("content")) {
                throw new Exception("files[" + i
                        + "] needs path and content");
            }
            File file = ProjectManager.resolveInside(
                    project.dir, itemPath);
            if (file.isDirectory()) {
                throw new Exception(
                        "Path is a folder: " + itemPath);
            }
            targets.add(file);
            paths.add(itemPath);
            contents.add(item.optString("content", ""));
        }
        JSONArray written = new JSONArray();
        for (int i = 0; i < targets.size(); i++) {
            boolean existed = targets.get(i).isFile();
            Files.writeText(targets.get(i), contents.get(i));
            written.put(new JSONObject()
                    .put("path", paths.get(i))
                    .put("created", !existed));
        }
        return new JSONObject().put("written", written)
                .put("count", written.length());
    }

    /**
     * Busca abrangente e personalizável + find/replace em
     * vários arquivos, com prévia (dryRun) e diff por arquivo.
     *
     * Opções: query/find, replace, regex, caseSensitive,
     * wholeWord, multiline, path (pasta/arquivo inicial),
     * include (glob ou extensões separadas por vírgula),
     * exclude, context (linhas ao redor), limit/maxResults,
     * maxPerFile, includeNames, dryRun.
     */
    private static JSONObject searchOrReplace(
            Models.ProjectInfo project, String name, JSONObject args)
            throws Exception {
        boolean replaceMode = "files_find_replace".equals(name);
        String query = replaceMode
                ? args.optString("find", args.optString("query", ""))
                : args.optString("query", args.optString("find", ""));
        if (query.isEmpty()) throw new Exception("Missing required parameter: query/find");
        String replacement = args.optString("replace", "");
        boolean dryRun = args.optBoolean("dryRun", false);
        int limit = Math.max(1, Math.min(500,
                args.optInt("limit", args.optInt("maxResults", 100))));
        int maxPerFile = Math.max(1, Math.min(100,
                args.optInt("maxPerFile", replaceMode ? 100 : 20)));
        int context = Math.max(0, Math.min(10,
                args.optInt("context", 0)));
        String basePath = args.optString("path", "");
        String include = args.optString("include", "");
        String exclude = args.optString("exclude", "");
        java.util.regex.Pattern pattern = compilePattern(query, args);

        JSONArray results = new JSONArray();
        int totalMatches = 0;
        int filesMatched = 0;
        int filesChanged = 0;
        boolean truncated = false;
        for (Models.FileEntry entry
                : ProjectManager.listFiles(project, true)) {
            if (entry.directory) continue;
            String rel = entry.relativePath;
            if (!basePath.isEmpty()
                    && !rel.equals(basePath)
                    && !rel.startsWith(basePath.endsWith("/")
                            ? basePath : basePath + "/")) {
                continue;
            }
            if (!matchesFilter(rel, include)) continue;
            if (!exclude.isEmpty() && matchesFilter(rel, exclude)) {
                continue;
            }
            if (!replaceMode && args.optBoolean("includeNames", true)
                    && pattern.matcher(entry.file.getName()).find()) {
                if (results.length() < limit) {
                    results.put(new JSONObject()
                            .put("path", rel)
                            .put("match", "name"));
                }
            }
            if (!ProjectManager.isTextFile(entry.file)
                    || entry.size >= 2 * 1024 * 1024) {
                continue;
            }
            String text;
            try {
                text = Files.readText(entry.file);
            } catch (Throwable t) {
                continue;
            }
            java.util.regex.Matcher matcher = pattern.matcher(text);
            java.util.List<int[]> spans =
                    new java.util.ArrayList<int[]>();
            while (matcher.find() && spans.size() < maxPerFile) {
                spans.add(new int[]{matcher.start(), matcher.end()});
            }
            if (spans.isEmpty()) continue;
            filesMatched++;
            totalMatches += spans.size();
            String[] lines = text.split("\n", -1);
            if (replaceMode) {
                String after = pattern.matcher(text)
                        .replaceAll(replacement);
                JSONObject item = new JSONObject();
                item.put("path", rel);
                item.put("occurrences", spans.size());
                item.put("diff", McpHistory.truncate(
                        diff(text, after), 4000));
                if (!dryRun) {
                    Files.writeText(entry.file, after);
                    filesChanged++;
                    item.put("written", true);
                }
                if (results.length() < limit) results.put(item);
                else truncated = true;
            } else {
                for (int[] span : spans) {
                    if (results.length() >= limit) {
                        truncated = true;
                        break;
                    }
                    int line = lineOf(text, span[0]);
                    JSONObject item = new JSONObject();
                    item.put("path", rel);
                    item.put("line", line);
                    item.put("column", columnOf(text, span[0]));
                    item.put("match", McpHistory.truncate(
                            text.substring(span[0], span[1]), 200));
                    item.put("text", McpHistory.truncate(
                            lines[line - 1].trim(), 300));
                    if (context > 0) {
                        JSONArray around = new JSONArray();
                        for (int i = Math.max(1, line - context);
                                i <= Math.min(lines.length,
                                        line + context); i++) {
                            around.put(new JSONObject()
                                    .put("line", i)
                                    .put("text", McpHistory.truncate(
                                            lines[i - 1], 300)));
                        }
                        item.put("context", around);
                    }
                    results.put(item);
                }
            }
            if (totalMatches >= limit * maxPerFile) {
                truncated = true;
                break;
            }
        }
        JSONObject out = new JSONObject();
        out.put("query", query);
        out.put("regex", args.optBoolean("regex", false));
        out.put("totalMatches", totalMatches);
        out.put("filesMatched", filesMatched);
        out.put("truncated", truncated);
        out.put("results", results);
        if (replaceMode) {
            out.put("dryRun", dryRun);
            out.put("filesChanged", filesChanged);
        }
        return out;
    }

    private static java.util.regex.Pattern compilePattern(
            String query, JSONObject args) throws Exception {
        String source = args.optBoolean("regex", false)
                ? query
                : java.util.regex.Pattern.quote(query);
        if (args.optBoolean("wholeWord", false)) {
            source = "\\b(?:" + source + ")\\b";
        }
        int flags = 0;
        if (!args.optBoolean("caseSensitive", false)) {
            flags |= java.util.regex.Pattern.CASE_INSENSITIVE
                    | java.util.regex.Pattern.UNICODE_CASE;
        }
        if (args.optBoolean("multiline", false)) {
            flags |= java.util.regex.Pattern.MULTILINE
                    | java.util.regex.Pattern.DOTALL;
        }
        try {
            return java.util.regex.Pattern.compile(source, flags);
        } catch (java.util.regex.PatternSyntaxException e) {
            throw new Exception("Invalid regex: " + e.getMessage());
        }
    }

    /** Include/exclude filter: simple glob or extensions. */
    private static boolean matchesFilter(String path, String filter) {
        if (filter == null || filter.trim().isEmpty()) return true;
        String lower = path.toLowerCase(java.util.Locale.US);
        for (String part : filter.split(",")) {
            String token = part.trim().toLowerCase(java.util.Locale.US);
            if (token.isEmpty()) continue;
            if (token.startsWith(".")) {
                if (lower.endsWith(token)) return true;
            } else if (token.contains("*")) {
                String regex = java.util.regex.Pattern.quote(token)
                        .replace("\\*", ".*");
                if (lower.matches("(?s)" + regex)
                        || lower.contains(token.replace("*", ""))) {
                    return true;
                }
            } else if (lower.contains(token)) {
                return true;
            }
        }
        return false;
    }

    private static int lineOf(String text, int offset) {
        int line = 1;
        for (int i = 0; i < offset && i < text.length(); i++) {
            if (text.charAt(i) == '\n') line++;
        }
        return line;
    }

    private static int columnOf(String text, int offset) {
        int column = 1;
        for (int i = offset - 1; i >= 0; i--) {
            if (text.charAt(i) == '\n') break;
            column++;
        }
        return column;
    }

    private static int countOccurrences(String text, String find) {
        int count = 0;
        int index = 0;
        while ((index = text.indexOf(find, index)) >= 0) {
            count++;
            index += Math.max(1, find.length());
        }
        return count;
    }

    private static String replaceFirstLiteral(String text, String find,
                                              String replacement) {
        int index = text.indexOf(find);
        if (index < 0) return text;
        return text.substring(0, index) + replacement
                + text.substring(index + find.length());
    }

    public static void copyRecursive(File source, File target)
            throws Exception {
        if (source.isDirectory()) {
            target.mkdirs();
            File[] children = source.listFiles();
            if (children != null) {
                for (File child : children) {
                    copyRecursive(child, new File(target, child.getName()));
                }
            }
        } else {
            if (target.getParentFile() != null) {
                target.getParentFile().mkdirs();
            }
            Files.copy(source, target);
        }
    }

    public static String diff(String before, String after) {
        String[] a = before.split("\n", -1);
        String[] b = after.split("\n", -1);
        StringBuilder out = new StringBuilder();
        int max = Math.max(a.length, b.length);
        int shown = 0;
        for (int i = 0; i < max && shown < 60; i++) {
            String left = i < a.length ? a[i] : null;
            String right = i < b.length ? b[i] : null;
            if (left != null && left.equals(right)) continue;
            if (left != null) out.append("- ").append(left).append('\n');
            if (right != null) out.append("+ ").append(right).append('\n');
            shown++;
        }
        return out.length() == 0 ? "(no changes)" : out.toString();
    }


}
