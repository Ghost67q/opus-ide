package com.opus.engine.mcp;

import com.opus.engine.Files;
import com.opus.engine.LogFormat;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

/**
 * Histórico persistente e monitor de atividade MCP
 * (files/mcp/history.jsonl). Alimenta a aba MCP de cada projeto,
 * o histórico por cliente e os logs da categoria mcp.
 *
 * Redação: argumentos e resultados passam por {@link #redactArgs} /
 * {@link #redactText} ANTES de gravar — senha, segredo, token e
 * conteúdo de escrita nunca vão para o disco nem para o diálogo de
 * confirmação (McpConfirmations usa a mesma redação).
 */
public final class McpHistory {

    private static final int MAX_FILE_BYTES = 2 * 1024 * 1024;
    private static final int KEEP_BYTES = 1024 * 1024;
    private static final int MAX_VALUE_CHARS = 200;
    private static final int MAX_DEPTH = 6;

    private final McpManager manager;
    private final McpState state;
    /** Id desta instancia do servidor MCP: cada registro
     *  do historico carrega ele (campo session), pra
     *  separar chamadas de uma abertura da IDE da outra. */
    public final String sessionId =
            LogFormat.newSessionId("mcp");

    public McpHistory(McpManager manager, McpState state) {
        this.manager = manager;
        this.state = state;
    }

    public void record(JSONObject token, String client,
                McpToolRegistry.Tool tool, JSONObject args,
                String status, String result, long started) {
        try {
            JSONObject entry = new JSONObject();
            entry.put("at", System.currentTimeMillis());
            entry.put("session", sessionId);
            entry.put("client", client);
            entry.put("tokenId", token == null ? "" : token.optString("id"));
            entry.put("tool", tool.name);
            entry.put("category", tool.category);
            entry.put("project", args == null ? ""
                    : args.optString("project", manager.currentProjectPath()));
            entry.put("args", args == null ? "{}"
                    : truncate(redactArgs(args).toString(), 1000));
            entry.put("status", status);
            entry.put("result", truncate(redactText(result), 1000));
            entry.put("durationMs", System.currentTimeMillis() - started);
            append(entry);
        } catch (Throwable ignored) {}
    }

    public void log(String category, String message) {
        try {
            JSONObject entry = new JSONObject();
            entry.put("at", System.currentTimeMillis());
            entry.put("session", sessionId);
            entry.put("client", "Opus IDE");
            entry.put("tool", "mcp." + category);
            entry.put("category", "internal");
            entry.put("project", "");
            entry.put("args", "{}");
            entry.put("status", "completed");
            entry.put("result", truncate(redactText(message), 1000));
            entry.put("durationMs", 0);
            append(entry);
        } catch (Throwable ignored) {}
    }

    private synchronized void append(JSONObject entry) {
        try {
            File file = state.historyFile();
            byte[] line = (entry.toString() + "\n").getBytes(Files.UTF8);
            if (file.isFile() && file.length() + line.length > MAX_FILE_BYTES) {
                String existing = Files.readText(file);
                String updated = existing.length() > KEEP_BYTES
                        ? existing.substring(existing.length() - KEEP_BYTES)
                        : existing;
                int newline = updated.indexOf('\n');
                if (newline >= 0) updated = updated.substring(newline + 1);
                Files.writeText(file, updated + entry.toString() + "\n");
                return;
            }
            FileOutputStream out = new FileOutputStream(file, true);
            try {
                out.write(line);
                out.flush();
            } finally {
                out.close();
            }
        } catch (Throwable ignored) {}
    }

    public List<JSONObject> query(String projectPath, String client, int limit) {
        List<JSONObject> out = new ArrayList<JSONObject>();
        int cap = limit <= 0 ? 50 : Math.min(limit, 1000);
        try {
            File file = state.historyFile();
            if (!file.isFile()) return out;
            String[] lines = Files.readText(file).split("\n");
            for (int i = lines.length - 1; i >= 0 && out.size() < cap; i--) {
                if (lines[i].trim().isEmpty()) continue;
                JSONObject entry;
                try {
                    entry = new JSONObject(lines[i]);
                } catch (Throwable corruptLine) {
                    continue; // uma linha ruim não apaga o histórico
                }
                if (projectPath != null && !projectPath.isEmpty()
                        && !projectPath.equals(entry.optString("project"))) {
                    continue;
                }
                if (client != null && !client.isEmpty()
                        && !client.equals(entry.optString("client"))) {
                    continue;
                }
                out.add(entry);
            }
        } catch (Throwable ignored) {}
        return out;
    }

    synchronized void clear() {
        try {
            File file = state.historyFile();
            if (file.exists()) Files.writeText(file, "");
        } catch (Throwable ignored) {}
    }

    public static String truncate(String text, int max) {
        if (text == null) return "";
        return text.length() <= max ? text : text.substring(0, max) + "…";
    }

    // ---------- redação ----------

    /** Chave sensível: segredo ou conteúdo de escrita. */
    static boolean isSensitiveKey(String key) {
        if (key == null) return false;
        String k = key.toLowerCase(Locale.US);
        if (k.equals("content") || k.equals("contents")
                || k.equals("newtext") || k.equals("oldtext")) {
            return true;
        }
        return k.contains("password") || k.contains("passwd")
                || k.contains("secret") || k.contains("token")
                || k.contains("authorization") || k.contains("credential")
                || k.contains("apikey") || k.contains("api_key")
                || k.contains("api-key") || k.contains("privatekey")
                || k.contains("private_key");
    }

    /**
     * Cópia profunda dos argumentos com campos sensíveis redigidos
     * e strings longas truncadas. O original não é tocado.
     */
    public static JSONObject redactArgs(JSONObject args) {
        if (args == null) return new JSONObject();
        Object copy = redactValue(null, args, 0);
        return copy instanceof JSONObject
                ? (JSONObject) copy : new JSONObject();
    }

    private static Object redactValue(String key, Object value, int depth) {
        if (isSensitiveKey(key)) {
            if (value instanceof String
                    && ("content".equalsIgnoreCase(key)
                            || "contents".equalsIgnoreCase(key)
                            || "newtext".equalsIgnoreCase(key)
                            || "oldtext".equalsIgnoreCase(key))) {
                return "[redacted: " + ((String) value).length() + " chars]";
            }
            return "[redacted]";
        }
        if (value instanceof JSONObject) {
            JSONObject in = (JSONObject) value;
            JSONObject out = new JSONObject();
            if (depth >= MAX_DEPTH) return "[truncated]";
            Iterator<String> keys = in.keys();
            int count = 0;
            while (keys.hasNext() && count < 100) {
                String k = keys.next();
                count++;
                try {
                    out.put(k, redactValue(k, in.opt(k), depth + 1));
                } catch (Throwable ignored) {}
            }
            return out;
        }
        if (value instanceof JSONArray) {
            JSONArray in = (JSONArray) value;
            JSONArray out = new JSONArray();
            if (depth >= MAX_DEPTH) return "[truncated]";
            for (int i = 0; i < in.length() && i < 100; i++) {
                out.put(redactValue(null, in.opt(i), depth + 1));
            }
            return out;
        }
        if (value instanceof String) {
            String text = (String) value;
            if (text.length() > MAX_VALUE_CHARS) {
                text = text.substring(0, MAX_VALUE_CHARS)
                        + "…[+" + (text.length() - MAX_VALUE_CHARS)
                        + " chars]";
            }
            return redactText(text);
        }
        return value == null ? JSONObject.NULL : value;
    }

    /**
     * Mascara segredos embutidos em texto livre: token opus_…,
     * Authorization Bearer e pares "password": "…" de JSON.
     */
    public static String redactText(String text) {
        if (text == null) return "";
        String out = text;
        out = out.replaceAll("opus_[0-9a-fA-F]{16,}", "opus_[redacted]");
        out = out.replaceAll("(?i)(bearer\\s+)[A-Za-z0-9._~+/=-]{8,}",
                "$1[redacted]");
        out = out.replaceAll(
                "(?i)(\"(?:password|passwd|secret|token|authorization"
                        + "|api[_-]?key|credential|content|contents"
                        + "|newtext|oldtext)\"\\s*:\\s*\")[^\"]*(\")",
                "$1[redacted]$2");
        return out;
    }
}
