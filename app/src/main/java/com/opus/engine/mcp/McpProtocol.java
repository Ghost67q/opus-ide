package com.opus.engine.mcp;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Protocolo MCP sobre JSON-RPC 2.0: initialize, ping, tools/list,
 * tools/call, resources/list e prompts/list. O transporte HTTP
 * fica em McpServer; a execução em McpManager/McpTools.
 *
 * Superfície para a IA: mensagens em inglês. A versão do servidor
 * é a versão real da IDE (PackageManager via McpManager); a
 * constante abaixo é só o fallback se ela não puder ser lida.
 * O sessionId vai no resultado do initialize E no header
 * Mcp-Session-Id da resposta HTTP (McpServer lê do resultado).
 */
public final class McpProtocol {

    /** Fallback apenas; o normal é McpManager.ideVersion(). */
    public static final String FALLBACK_SERVER_VERSION = "unknown";

    /** Versões de protocolo que este servidor fala. */
    private static final String[] SUPPORTED_VERSIONS = {
            "2025-06-18", "2025-03-26", "2024-11-05"};
    private static final String LATEST_VERSION = SUPPORTED_VERSIONS[0];

    private final McpManager manager;

    public McpProtocol(McpManager manager) {
        this.manager = manager;
    }

    /** Aceita versão conhecida; desconhecida recebe a suportada. */
    static String negotiateVersion(String requested) {
        if (requested != null) {
            for (String supported : SUPPORTED_VERSIONS) {
                if (supported.equals(requested.trim())) return supported;
            }
        }
        return LATEST_VERSION;
    }

    /** Devolve a resposta JSON-RPC, ou null para notificações. */
    public JSONObject handle(JSONObject request, JSONObject token,
                             String sessionId) {
        Object id = request.has("id") ? request.opt("id") : null;
        try {
            String method = request.optString("method", "");
            if (method.startsWith("notifications/")) return null;
            if (method.isEmpty()) {
                return rpcError(id, -32600,
                        "Invalid Request: missing method");
            }
            Object rawParams = request.opt("params");
            if (rawParams != null && !(rawParams instanceof JSONObject)
                    && rawParams != JSONObject.NULL) {
                return rpcError(id, -32602,
                        "Invalid params: params must be an object");
            }
            JSONObject params = request.optJSONObject("params");
            if (params == null) params = new JSONObject();

            JSONObject result = new JSONObject();
            if ("initialize".equals(method)) {
                JSONObject clientInfo = params.optJSONObject("clientInfo");
                String clientName = clientInfo == null
                        ? token.optString("name", "Cliente MCP")
                        : clientInfo.optString("name",
                                token.optString("name", "Cliente MCP"));
                String session = manager.clients.openSession(clientName, token);
                result.put("protocolVersion", negotiateVersion(
                        params.optString("protocolVersion", "")));
                result.put("capabilities", new JSONObject()
                        .put("tools", new JSONObject()
                                .put("listChanged", false)));
                JSONObject serverInfo = new JSONObject()
                        .put("name", "opus-ide-mcp")
                        .put("title", "Opus IDE")
                        .put("version", manager.ideVersion());
                result.put("serverInfo", serverInfo);
                result.put("_meta", new JSONObject().put("opus", new JSONObject()
                        .put("ide", "Opus IDE")
                        .put("ideVersion", manager.ideVersion())
                        .put("client", clientName)
                        .put("tokenName", token.optString("name", ""))));
                result.put("instructions",
                        "Native MCP server of the Opus IDE. Use tools/list "
                                + "to discover tools; the project open in "
                                + "the IDE is the default context when "
                                + "\"project\" is not provided. Every call "
                                + "requires the Bearer token of your client.");
                result.put("sessionId", session);
                manager.history.log("connection", clientName + " connected");
                manager.notifyChanged();
                return rpcResult(id, result);
            }
            manager.clients.touch(sessionId, token);
            if ("ping".equals(method)) return rpcResult(id, result);
            if ("tools/list".equals(method)) {
                result.put("tools", McpToolRegistry.list(manager, token));
                return rpcResult(id, result);
            }
            if ("tools/call".equals(method)) {
                String name = params.optString("name", "");
                if (name.isEmpty()) {
                    return rpcError(id, -32602,
                            "Invalid params: tools/call requires \"name\"");
                }
                Object rawArgs = params.opt("arguments");
                if (rawArgs != null && !(rawArgs instanceof JSONObject)
                        && rawArgs != JSONObject.NULL) {
                    return rpcError(id, -32602,
                            "Invalid params: \"arguments\" must be an object");
                }
                JSONObject args = params.optJSONObject("arguments");
                if (args == null) args = new JSONObject();
                return rpcResult(id,
                        manager.callTool(token, sessionId, name, args));
            }
            if ("resources/list".equals(method)) {
                result.put("resources", new JSONArray());
                return rpcResult(id, result);
            }
            if ("resources/templates/list".equals(method)) {
                result.put("resourceTemplates", new JSONArray());
                return rpcResult(id, result);
            }
            if ("prompts/list".equals(method)) {
                result.put("prompts", new JSONArray());
                return rpcResult(id, result);
            }
            return rpcError(id, -32601,
                    "Unsupported MCP method: " + method);
        } catch (Throwable t) {
            String message = t.getMessage() == null
                    ? t.getClass().getSimpleName() : t.getMessage();
            return rpcError(id, -32603, "Internal MCP error: "
                    + McpHistory.truncate(McpHistory.redactText(message), 300));
        }
    }

    private JSONObject rpcResult(Object id, JSONObject result)
            throws Exception {
        JSONObject response = new JSONObject();
        response.put("jsonrpc", "2.0");
        if (id != null) response.put("id", id);
        response.put("result", result);
        return response;
    }

    static JSONObject rpcError(Object id, int code, String message) {
        JSONObject response = new JSONObject();
        try {
            response.put("jsonrpc", "2.0");
            response.put("id", id == null ? JSONObject.NULL : id);
            response.put("error", new JSONObject()
                    .put("code", code)
                    .put("message", message));
        } catch (Throwable ignored) {}
        return response;
    }
}
