package com.opus.engine.plugin;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Eventos host -> plugin (alias antigo, debounce, tetos)
 * e tirar comandos/servicos do ar.
 */
final class PluginSessionEvents {

    private final PluginProtocol protocol;
    private final PluginProtocol.Session session;

    PluginSessionEvents(PluginProtocol protocol,
            PluginProtocol.Session session) {
        this.protocol = protocol;
        this.session = session;
    }


    /**
     * Evento com alias antigo, debounce de frequente,
     * teto de payload e de frequencia. Descartado
     * conta em session.droppedEvents e nao trava quem manda.
     */
    void sendEvent(String event, JSONObject data) {
        if (session.closed || event == null) return;
        String canonical = PluginEvents.canonical(event);
        JSONObject payload = capPayload(canonical, data);
        if (PluginEvents.isFrequent(canonical)) {
            synchronized (session.debounced) {
                session.debounced.put(canonical, payload);
                if (!session.debounceArmed.contains(canonical)) {
                    session.debounceArmed.add(canonical);
                    final String name = canonical;
                    protocol.scheduler.schedule(new Runnable() {
                        @Override public void run() {
                            flushDebounced(name);
                        }
                    }, PluginEvents.DEBOUNCE_MS,
                            TimeUnit.MILLISECONDS);
                }
            }
            return;
        }
        deliver(canonical, payload);
    }

    private void flushDebounced(String canonical) {
        JSONObject payload;
        synchronized (session.debounced) {
            payload = session.debounced.remove(canonical);
            session.debounceArmed.remove(canonical);
        }
        if (payload != null && !session.closed) {
            deliver(canonical, payload);
        }
    }

    private JSONObject capPayload(String canonical,
            JSONObject data) {
        JSONObject payload = data == null
                ? new JSONObject() : data;
        int bytes = payload.toString()
                .getBytes(PluginProtocol.UTF8).length;
        int cap = PluginEvents.payloadCap(canonical);
        if (bytes <= cap) return payload;
        JSONObject truncated = new JSONObject();
        try {
            truncated.put("truncated", true);
            truncated.put("bytes", bytes);
            truncated.put("event", canonical);
        } catch (Exception ignored) {}
        return truncated;
    }

    private void deliver(String canonical,
            JSONObject payload) {
        // Ciclo de vida nao cai no teto de frequencia.
        boolean lifecycle =
                canonical.startsWith("plugin.");
        synchronized (session) {
            long now = System.currentTimeMillis();
            if (now - session.rateWindowStart >= 1000) {
                session.rateWindowStart = now;
                session.rateCount = 0;
            }
            if (!lifecycle && session.rateCount >= PluginEvents
                    .MAX_EVENTS_PER_SECOND) {
                session.droppedEvents++;
                return;
            }
            session.rateCount++;
            session.eventSeq++;
        }
        long seq;
        synchronized (session) {
            seq = session.eventSeq;
        }
        sendEventLine(canonical, payload, seq);
        String alias = PluginEvents.legacyAlias(canonical);
        if (alias != null) {
            sendEventLine(alias, payload, seq);
        }
    }

    private void sendEventLine(String event,
            JSONObject payload, long seq) {
        try {
            JSONObject msg = new JSONObject();
            msg.put("event", event);
            msg.put("data", payload);
            msg.put("seq", seq);
            session.sink.send(session.pluginId, msg);
        } catch (Exception ignored) {}
    }

    void sendUiMessage(String message) {
        if (session.closed) return;
        try {
            JSONObject msg = new JSONObject();
            msg.put("uiMessage",
                    message == null ? "" : message);
            session.sink.send(session.pluginId, msg);
        } catch (Exception ignored) {}
    }

    // ---------- fim ----------

    /** Tira comandos/servicos do ar (parada comecando). */
    void unregisterAll() {
        synchronized (protocol.commands) {
            List<String> mine =
                    new ArrayList<String>();
            for (Map.Entry<String, PluginProtocol.CommandEntry> e
                    : protocol.commands.entrySet()) {
                if (e.getValue().session == session) {
                    mine.add(e.getKey());
                }
            }
            for (int i = 0; i < mine.size(); i++) {
                protocol.commands.remove(mine.get(i));
            }
        }
        synchronized (protocol.services) {
            List<String> mine =
                    new ArrayList<String>();
            for (Map.Entry<String, PluginProtocol.ServiceEntry> e
                    : protocol.services.entrySet()) {
                if (e.getValue().session == session) {
                    mine.add(e.getKey());
                }
            }
            for (int i = 0; i < mine.size(); i++) {
                protocol.services.remove(mine.get(i));
            }
        }
    }
}
