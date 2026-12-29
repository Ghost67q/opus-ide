package com.opus.engine.mcp;

import org.json.JSONObject;

import java.util.Locale;

/**
 * Permissões MCP por categoria, cliente e ferramenta.
 * Níveis: allow (automático), confirm (diálogo), block (negado).
 * Resolução: exceção da ferramenta > token > categoria > padrão
 * da ferramenta. Ferramentas marcadas alwaysConfirm ignoram o
 * nível e sempre pedem confirmação.
 *
 * Fail-closed: nível inválido (lixo no estado, erro de digitação,
 * valor de outra versão) vira "confirm", nunca "allow".
 */
public final class McpPermissions {

    private final McpState state;

    public McpPermissions(McpState state) {
        this.state = state;
    }

    /** Normaliza um nível; inválido/vazio devolve o fallback. */
    static String normalize(String level, String fallback) {
        String value = level == null
                ? "" : level.trim().toLowerCase(Locale.US);
        if (McpManager.ALLOW.equals(value)
                || McpManager.CONFIRM.equals(value)
                || McpManager.BLOCK.equals(value)) {
            return value;
        }
        if (!value.isEmpty()) return McpManager.CONFIRM; // fail-closed
        String fb = fallback == null
                ? "" : fallback.trim().toLowerCase(Locale.US);
        if (McpManager.ALLOW.equals(fb)
                || McpManager.CONFIRM.equals(fb)
                || McpManager.BLOCK.equals(fb)) {
            return fb;
        }
        return McpManager.CONFIRM;
    }

    String categoryLevel(String category) {
        synchronized (state) {
            JSONObject permissions = state.data.optJSONObject("permissions");
            String level = permissions == null
                    ? "" : permissions.optString(category, "");
            return level.trim().isEmpty()
                    ? null : normalize(level, McpManager.CONFIRM);
        }
    }

    void setCategoryLevel(String category, String level) {
        synchronized (state) {
            try {
                JSONObject permissions =
                        state.data.optJSONObject("permissions");
                if (permissions == null) {
                    permissions = new JSONObject();
                    state.data.put("permissions", permissions);
                }
                if (level == null || level.trim().isEmpty()) {
                    permissions.remove(category);
                } else {
                    permissions.put(category,
                            normalize(level, McpManager.CONFIRM));
                }
                state.save();
            } catch (Throwable ignored) {}
        }
    }

    void setToolException(String tool, String level) {
        synchronized (state) {
            try {
                JSONObject exceptions =
                        state.data.optJSONObject("toolExceptions");
                if (exceptions == null) {
                    exceptions = new JSONObject();
                    state.data.put("toolExceptions", exceptions);
                }
                if (level == null || level.trim().isEmpty()) {
                    exceptions.remove(tool);
                } else {
                    exceptions.put(tool,
                            normalize(level, McpManager.CONFIRM));
                }
                state.save();
            } catch (Throwable ignored) {}
        }
    }

    public String levelFor(JSONObject token, McpToolRegistry.Tool tool) {
        synchronized (state) {
            JSONObject exceptions =
                    state.data.optJSONObject("toolExceptions");
            if (exceptions != null && exceptions.has(tool.name)) {
                return normalize(exceptions.optString(tool.name, ""),
                        tool.defaultLevel);
            }
            JSONObject tokenPermissions = token == null
                    ? null : token.optJSONObject("permissions");
            if (tokenPermissions != null
                    && tokenPermissions.has(tool.category)) {
                return normalize(
                        tokenPermissions.optString(tool.category, ""),
                        tool.defaultLevel);
            }
            String category = categoryLevel(tool.category);
            return category != null
                    ? category : normalize(tool.defaultLevel,
                            McpManager.CONFIRM);
        }
    }
}
