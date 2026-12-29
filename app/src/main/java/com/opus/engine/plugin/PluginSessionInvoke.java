package com.opus.engine.plugin;

import org.json.JSONObject;

/**
 * Invoke host -> plugin (comando/servico): manda o
 * callback JS e espera o invokeResult com timeout.
 */
final class PluginSessionInvoke {

    private final PluginProtocol protocol;
    private final PluginProtocol.Session session;

    PluginSessionInvoke(PluginProtocol protocol,
            PluginProtocol.Session session) {
        this.protocol = protocol;
        this.session = session;
    }

    // ---------- invoke host -> plugin ----------

    /**
     * Executa callback no plugin e espera o
     * invokeResult. Timeout/erro viram Exception.
     */
    Object invoke(JSONObject invoke,
            long timeoutMs) throws Exception {
        if (session.closed) {
            throw new Exception("Plugin parado: "
                    + session.pluginId);
        }
        long callId = protocol.nextCallId.getAndIncrement();
        PluginProtocol.PendingInvoke pending = new PluginProtocol.PendingInvoke();
        synchronized (session.pendingInvokes) {
            session.pendingInvokes.put(Long.valueOf(callId),
                    pending);
        }
        try {
            JSONObject body = new JSONObject(
                    invoke.toString());
            body.put("callId", callId);
            JSONObject msg = new JSONObject();
            msg.put("invoke", body);
            session.sink.send(session.pluginId, msg);
        } catch (Exception e) {
            synchronized (session.pendingInvokes) {
                session.pendingInvokes.remove(
                        Long.valueOf(callId));
            }
            throw new Exception("Não foi possível chamar "
                    + "o plugin " + session.pluginId + ": "
                    + e.getMessage());
        }
        long deadline = System.currentTimeMillis()
                + timeoutMs;
        synchronized (pending) {
            while (!pending.done) {
                long wait = deadline
                        - System.currentTimeMillis();
                if (wait <= 0) break;
                try {
                    pending.wait(wait);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
        synchronized (session.pendingInvokes) {
            session.pendingInvokes.remove(Long.valueOf(callId));
        }
        if (!pending.done) {
            throw new Exception("Timeout chamando plugin "
                    + session.pluginId + " (" + (timeoutMs / 1000)
                    + "s)");
        }
        if (pending.error != null) {
            throw new Exception(pending.error);
        }
        return pending.result;
    }

    void completeInvoke(JSONObject result) {
        long callId = result.optLong("callId", -1);
        PluginProtocol.PendingInvoke pending;
        synchronized (session.pendingInvokes) {
            pending = session.pendingInvokes.remove(
                    Long.valueOf(callId));
        }
        if (pending == null) return; // tardio: descarta
        synchronized (pending) {
            if (result.has("error")
                    && !result.isNull("error")) {
                pending.error = result.optString(
                        "error", "erro no plugin");
            } else if (result.has("result")) {
                try {
                    pending.result = result.get("result");
                } catch (Exception ignored) {}
            }
            pending.done = true;
            pending.notifyAll();
        }
    }

    // ---------- eventos host -> plugin ----------

    /**
     * Evento com alias antigo, debounce de frequente,
     * teto de payload e de frequencia. Descartado
     * conta em droppedEvents e nao trava quem manda.

    /** Sessao encerrada: invoke pendente falha na hora. */
    void failAll() {
        java.util.List<PluginProtocol.PendingInvoke> pending;
        synchronized (session.pendingInvokes) {
            pending = new java.util.ArrayList<
                    PluginProtocol.PendingInvoke>(
                    session.pendingInvokes.values());
            session.pendingInvokes.clear();
        }
        for (int i = 0; i < pending.size(); i++) {
            PluginProtocol.PendingInvoke p = pending.get(i);
            synchronized (p) {
                if (!p.done) {
                    p.error = "Plugin parado: "
                            + session.pluginId;
                    p.done = true;
                    p.notifyAll();
                }
            }
        }
    }
}
