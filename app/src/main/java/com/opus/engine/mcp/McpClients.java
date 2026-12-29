package com.opus.engine.mcp;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Clientes/sessões MCP conectados e histórico de conexões.
 *
 * Sessão de verdade nasce no initialize. Cliente sem sessão (ou
 * com sessão desconhecida/expirada/desconectada) cai numa
 * pseudo-sessão única por token ("token-<id>") — a contagem é
 * honesta: um registro por sessão ativa ou por token ativo, sem
 * inflar a cada chamada e sem ressuscitar sessão desconectada.
 *
 * Inatividade: sessão sem atividade por {@link #IDLE_TIMEOUT_MS}
 * expira e sai do registro. Desconectar remove o registro na
 * hora, mas NÃO revoga o token: a próxima chamada do mesmo token
 * volta a registrar presença. Revogar/desativar o token é a ação
 * que corta o acesso (McpManager também derruba as sessões dele).
 */
public final class McpClients {

    static final long IDLE_TIMEOUT_MS = 30 * 60 * 1000L;
    private static final int MAX_SESSIONS = 64;

    private final McpManager manager;
    private final McpState state;
    private final Map<String, JSONObject> sessions =
            new ConcurrentHashMap<String, JSONObject>();

    public McpClients(McpManager manager, McpState state) {
        this.manager = manager;
        this.state = state;
    }

    public String openSession(String clientName, JSONObject token) {
        pruneExpired();
        String sessionId = UUID.randomUUID().toString();
        JSONObject session = new JSONObject();
        long now = System.currentTimeMillis();
        try {
            session.put("id", sessionId);
            session.put("client", clientName);
            session.put("tokenId", token.optString("id"));
            session.put("connectedAt", now);
            session.put("lastActivity", now);
        } catch (Throwable ignored) {}
        sessions.put(sessionId, session);
        evictOldestIfNeeded();
        recordConnection(clientName, token);
        return sessionId;
    }

    /**
     * Marca atividade da sessão do dono. Sessão de outro token,
     * desconhecida ou expirada não é tocada nem ressuscitada:
     * usa a pseudo-sessão do token chamador.
     */
    public void touch(String sessionId, JSONObject token) {
        pruneExpired();
        JSONObject session = ownedSession(sessionId, token);
        if (session == null) {
            String pseudoId = "token-" + token.optString("id");
            session = sessions.get(pseudoId);
            if (session == null) {
                session = new JSONObject();
                try {
                    session.put("id", pseudoId);
                    session.put("client",
                            token.optString("name", "Cliente MCP"));
                    session.put("tokenId", token.optString("id"));
                    session.put("connectedAt", System.currentTimeMillis());
                } catch (Throwable ignored) {}
                sessions.put(pseudoId, session);
                evictOldestIfNeeded();
            }
        }
        synchronized (session) {
            try {
                session.put("lastActivity", System.currentTimeMillis());
                String project = manager.currentProjectPath();
                if (project != null) session.put("project", project);
            } catch (Throwable ignored) {}
        }
    }

    public String clientName(String sessionId, JSONObject token) {
        JSONObject session = ownedSession(sessionId, token);
        if (session != null) {
            return session.optString("client", "Cliente MCP");
        }
        return token.optString("name", "Cliente MCP");
    }

    /** Sessão só vale para o token dono dela. */
    private JSONObject ownedSession(String sessionId, JSONObject token) {
        if (sessionId == null || sessionId.isEmpty() || token == null) {
            return null;
        }
        JSONObject session = sessions.get(sessionId);
        if (session == null) return null;
        if (!token.optString("id").equals(session.optString("tokenId"))) {
            return null;
        }
        if (isExpired(session, System.currentTimeMillis())) {
            sessions.remove(sessionId, session);
            return null;
        }
        return session;
    }

    /** Lista honesta: expira inativos e devolve cópias ordenadas. */
    public List<JSONObject> list() {
        pruneExpired();
        List<JSONObject> out = new ArrayList<JSONObject>();
        for (JSONObject session : sessions.values()) {
            try {
                synchronized (session) {
                    out.add(new JSONObject(session.toString()));
                }
            } catch (Throwable ignored) {}
        }
        Collections.sort(out, new Comparator<JSONObject>() {
            @Override public int compare(JSONObject a, JSONObject b) {
                long x = a.optLong("connectedAt");
                long y = b.optLong("connectedAt");
                return x < y ? -1 : (x > y ? 1 : 0);
            }
        });
        return out;
    }

    public int count() {
        pruneExpired();
        return sessions.size();
    }

    /**
     * Remove a sessão do registro. O token continua válido;
     * revogar é outra ação.
     */
    public boolean disconnect(String sessionId) {
        boolean removed = sessionId != null
                && sessions.remove(sessionId) != null;
        if (removed) manager.notifyChanged();
        return removed;
    }

    /** Derruba todas as sessões de um token (revogar/desativar). */
    public void disconnectToken(String tokenId) {
        if (tokenId == null) return;
        boolean removed = false;
        for (Map.Entry<String, JSONObject> entry : sessions.entrySet()) {
            if (tokenId.equals(entry.getValue().optString("tokenId"))) {
                removed |= sessions.remove(entry.getKey(),
                        entry.getValue());
            }
        }
        if (removed) manager.notifyChanged();
    }

    public void clear() {
        sessions.clear();
    }

    private boolean isExpired(JSONObject session, long now) {
        long last = session.optLong("lastActivity",
                session.optLong("connectedAt", now));
        return now - last > IDLE_TIMEOUT_MS;
    }

    private void pruneExpired() {
        long now = System.currentTimeMillis();
        for (Map.Entry<String, JSONObject> entry : sessions.entrySet()) {
            if (isExpired(entry.getValue(), now)) {
                sessions.remove(entry.getKey(), entry.getValue());
            }
        }
    }

    private void evictOldestIfNeeded() {
        while (sessions.size() > MAX_SESSIONS) {
            String oldestId = null;
            long oldest = Long.MAX_VALUE;
            for (Map.Entry<String, JSONObject> entry
                    : sessions.entrySet()) {
                long last = entry.getValue().optLong("lastActivity", 0);
                if (last < oldest) {
                    oldest = last;
                    oldestId = entry.getKey();
                }
            }
            if (oldestId == null || sessions.remove(oldestId) == null) {
                break;
            }
        }
    }

    private void recordConnection(String client, JSONObject token) {
        synchronized (state) {
            try {
                JSONArray connections =
                        state.data.optJSONArray("connections");
                if (connections == null) {
                    connections = new JSONArray();
                    state.data.put("connections", connections);
                }
                JSONObject entry = new JSONObject();
                entry.put("client", client);
                entry.put("tokenId", token.optString("id"));
                entry.put("at", System.currentTimeMillis());
                connections.put(entry);
                while (connections.length() > 100) connections.remove(0);
                state.save();
            } catch (Throwable ignored) {}
        }
    }

    public JSONArray connections() {
        synchronized (state) {
            JSONArray connections = state.data.optJSONArray("connections");
            if (connections == null) return new JSONArray();
            try {
                return new JSONArray(connections.toString());
            } catch (Throwable t) {
                return new JSONArray();
            }
        }
    }
}
