package com.opus.engine.mcp;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Confirmações assíncronas: a chamada retorna um confirmationId,
 * o diálogo nativo decide, e o cliente consulta o estado até
 * concluir. Recusar, fechar ou expirar cancela a operação.
 *
 * Segurança:
 * - Só o token dono consulta a confirmação
 *   ({@link #get(String, JSONObject)}); para outro token ela
 *   simplesmente não existe.
 * - Ao aprovar, token ativo e permissão são revalidados antes de
 *   executar: token revogado/desativado ou permissão que virou
 *   block no meio do caminho não executam.
 * - O diálogo e o histórico veem os argumentos redigidos e
 *   truncados (senha/segredo/token/content nunca aparecem).
 * - Pendente expirado é varrido; concluído sai do mapa após a
 *   leitura do dono ou após a retenção curta.
 */
public final class McpConfirmations {

    static final long TTL_MS = 10 * 60 * 1000L;
    private static final long KEEP_FINISHED_MS = 10 * 60 * 1000L;
    private static final int MAX_PENDING = 32;

    private final McpManager manager;
    final Map<String, JSONObject> pending =
            new ConcurrentHashMap<String, JSONObject>();

    public McpConfirmations(McpManager manager) {
        this.manager = manager;
    }

    public JSONObject request(JSONObject token, String client,
                       McpToolRegistry.Tool tool, JSONObject args) {
        sweep();
        if (pendingCount() >= MAX_PENDING) {
            return manager.toolError("Too many pending confirmations; "
                    + "wait for the user to decide the existing ones.");
        }
        final String confirmationId = UUID.randomUUID().toString();
        JSONObject entry = new JSONObject();
        long now = System.currentTimeMillis();
        JSONObject argsCopy = copyOf(args);
        try {
            entry.put("id", confirmationId);
            entry.put("tool", tool.name);
            entry.put("args", argsCopy);
            entry.put("client", client);
            entry.put("tokenId", token.optString("id"));
            entry.put("status", "pending");
            entry.put("createdAt", now);
            entry.put("expiresAt", now + TTL_MS);
        } catch (Throwable ignored) {}
        pending.put(confirmationId, entry);
        manager.history.record(token, client, tool, argsCopy,
                "awaiting_confirmation",
                "Awaiting user confirmation", now);
        if (manager.host != null) {
            JSONObject info = info(client, tool, argsCopy);
            try { info.put("confirmationId", confirmationId); }
            catch (Throwable ignored) {}
            manager.host.requestConfirmation(info,
                    new McpHost.ConfirmationCallback() {
                        @Override public void onDecision(boolean approved) {
                            decide(confirmationId, approved);
                        }
                    });
        } else {
            decide(confirmationId, false);
        }
        JSONObject payload = new JSONObject();
        JSONObject out = new JSONObject();
        try {
            payload.put("status", "awaiting_confirmation");
            payload.put("confirmationId", confirmationId);
            payload.put("message", "Awaiting user confirmation in the "
                    + "Opus IDE. Poll with confirmations_get.");
            out.put("content", new JSONArray().put(new JSONObject()
                    .put("type", "text").put("text", payload.toString())));
            out.put("structuredContent", payload);
        } catch (Throwable ignored) {}
        manager.notifyChanged();
        return out;
    }

    /** Dialogo: resumo estruturado, nunca JSON bruto. */
    private JSONObject info(String client, McpToolRegistry.Tool tool,
                            JSONObject args) {
        return McpConfirmInfo.build(manager, client, tool, args);
    }

    private void notifyDecided(String confirmationId) {
        if (manager.host != null) {
            try {
                manager.host.confirmationDecided(confirmationId);
            } catch (Throwable ignored) {}
        }
    }

    public void decide(String confirmationId, boolean approved) {
        JSONObject entry = pending.get(confirmationId);
        if (entry == null) return;
        JSONObject token;
        McpToolRegistry.Tool tool;
        JSONObject args;
        synchronized (entry) {
            if (!"pending".equals(entry.optString("status"))) return;
            long now = System.currentTimeMillis();
            if (now > entry.optLong("expiresAt")) {
                finishLocked(entry, "expired",
                        "Confirmation expired before the user decided.");
                manager.history.log("confirmation",
                        entry.optString("client") + " had "
                                + entry.optString("tool") + " expired");
                notifyDecided(confirmationId);
                manager.notifyChanged();
                return;
            }
            if (!approved) {
                finishLocked(entry, "rejected",
                        "Operation rejected by the user.");
                manager.history.log("confirmation",
                        entry.optString("client") + " had "
                                + entry.optString("tool") + " rejected");
                notifyDecided(confirmationId);
                manager.notifyChanged();
                return;
            }
            // Revalida antes de executar: o mundo pode ter mudado
            // enquanto o diálogo estava aberto.
            token = manager.auth.activeTokenById(
                    entry.optString("tokenId"));
            tool = McpToolRegistry.byName(entry.optString("tool"));
            if (token == null) {
                finishLocked(entry, "rejected",
                        "Token was revoked or disabled before execution.");
                notifyDecided(confirmationId);
                manager.notifyChanged();
                return;
            }
            if (tool == null) {
                finishLocked(entry, "failed",
                        "Unknown MCP tool: " + entry.optString("tool"));
                notifyDecided(confirmationId);
                manager.notifyChanged();
                return;
            }
            if (McpManager.BLOCK.equals(
                    manager.permissionFor(token, tool))) {
                finishLocked(entry, "rejected",
                        "Permission changed to block before execution: "
                                + tool.name);
                notifyDecided(confirmationId);
                manager.notifyChanged();
                return;
            }
            try {
                entry.put("status", "approved");
            } catch (Throwable ignored) {}
            args = copyOf(entry.optJSONObject("args"));
        }
        // Executar a ferramenta aprovada NUNCA na thread de quem
        // decidiu: o dialog de confirmacao decide na thread
        // principal, e ferramenta que espera callback da main
        // (browser_open/browser_js postam na main e aguardam
        // latch) deadlockava a UI ate o timeout. A confirmacao
        // ja e assincrona (status approved -> completed/failed,
        // consulta por confirmations_get), entao a execucao vai
        // sempre para uma thread propria.
        final JSONObject execToken = token;
        final McpToolRegistry.Tool execTool = tool;
        final JSONObject execArgs = args;
        final String execClient = entry.optString("client");
        Thread worker = new Thread(new Runnable() {
            @Override public void run() {
                JSONObject outcome = manager.execute(execToken,
                        execClient, execTool, execArgs,
                        System.currentTimeMillis());
                synchronized (entry) {
                    finishLocked(entry,
                            outcome.optBoolean("isError")
                                    ? "failed" : "completed",
                            outcome.toString());
                }
                notifyDecided(confirmationId);
                manager.notifyChanged();
            }
        }, "mcp-confirm-execute");
        worker.setDaemon(true);
        worker.start();
    }

    private void finishLocked(JSONObject entry, String status,
                              String result) {
        try {
            entry.put("status", status);
            entry.put("result", result);
            entry.put("finishedAt", System.currentTimeMillis());
            entry.remove("args"); // não guardar argumento após concluir
        } catch (Throwable ignored) {}
    }

    /**
     * Consulta do dono: outro token (ou sem token) recebe null,
     * como se a confirmação não existisse. Estado terminal é
     * removido depois desta leitura.
     */
    public JSONObject get(String confirmationId, JSONObject token) {
        sweep();
        if (confirmationId == null || token == null) return null;
        JSONObject entry = pending.get(confirmationId);
        if (entry == null) return null;
        if (!token.optString("id").equals(entry.optString("tokenId"))) {
            return null;
        }
        JSONObject copy;
        boolean terminal;
        synchronized (entry) {
            copy = publicCopy(entry);
            terminal = !"pending".equals(entry.optString("status"))
                    && !"approved".equals(entry.optString("status"));
        }
        if (terminal) pending.remove(confirmationId, entry);
        return copy;
    }

    /**
     * @deprecated Sem identidade do chamador não há consulta:
     * devolve sempre null. Use {@link #get(String, JSONObject)}
     * passando o token de quem chamou (confirmations_get).
     */
    @Deprecated
    public JSONObject get(String confirmationId) {
        return null;
    }

    /** Cópia sem os argumentos crus. */
    private JSONObject publicCopy(JSONObject entry) {
        JSONObject copy = new JSONObject();
        try {
            copy.put("id", entry.optString("id"));
            copy.put("tool", entry.optString("tool"));
            copy.put("client", entry.optString("client"));
            copy.put("tokenId", entry.optString("tokenId"));
            copy.put("status", entry.optString("status"));
            copy.put("createdAt", entry.optLong("createdAt"));
            copy.put("expiresAt", entry.optLong("expiresAt"));
            if (entry.has("finishedAt")) {
                copy.put("finishedAt", entry.optLong("finishedAt"));
            }
            if (entry.has("result")) {
                copy.put("result", entry.optString("result"));
            }
        } catch (Throwable ignored) {}
        return copy;
    }

    public List<JSONObject> pendingList() {
        sweep();
        List<JSONObject> out = new ArrayList<JSONObject>();
        for (JSONObject entry : pending.values()) {
            synchronized (entry) {
                if ("pending".equals(entry.optString("status"))) {
                    out.add(publicCopy(entry));
                }
            }
        }
        return out;
    }

    /** Recusa as pendentes de um token (revogar/desativar). */
    public void rejectForToken(String tokenId) {
        if (tokenId == null) return;
        boolean changed = false;
        for (JSONObject entry : pending.values()) {
            synchronized (entry) {
                if (tokenId.equals(entry.optString("tokenId"))
                        && "pending".equals(entry.optString("status"))) {
                    finishLocked(entry, "rejected",
                            "Token was revoked or disabled.");
                    notifyDecided(entry.optString("id"));
                    changed = true;
                }
            }
        }
        if (changed) manager.notifyChanged();
    }

    private int pendingCount() {
        int count = 0;
        for (JSONObject entry : pending.values()) {
            if ("pending".equals(entry.optString("status"))) count++;
        }
        return count;
    }

    /** Expira pendentes vencidas e limpa concluídas antigas. */
    void sweep() {
        long now = System.currentTimeMillis();
        for (Map.Entry<String, JSONObject> item : pending.entrySet()) {
            JSONObject entry = item.getValue();
            synchronized (entry) {
                String status = entry.optString("status");
                if ("pending".equals(status)
                        && now > entry.optLong("expiresAt")) {
                    finishLocked(entry, "expired",
                            "Confirmation expired before the user decided.");
                    notifyDecided(item.getKey());
                } else if (!"pending".equals(status)
                        && !"approved".equals(status)
                        && now - entry.optLong("finishedAt", now)
                                > KEEP_FINISHED_MS) {
                    pending.remove(item.getKey(), entry);
                }
            }
        }
    }

    private static JSONObject copyOf(JSONObject value) {
        if (value == null) return new JSONObject();
        try {
            return new JSONObject(value.toString());
        } catch (Throwable t) {
            return new JSONObject();
        }
    }
}
