package com.opus.engine.web.context;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Barramento de eventos (0.7.0): browser.*, network.*, javascript.*,
 * context.*, plugin.* com cursor monotonico paginavel. Retencao em
 * memoria com teto; plugins assinam via Listener (dispatch fora daqui).
 */
public final class EventBus {

    public static final int MAX_EVENTS = 2000;

    public interface Listener {
        void onEvent(JSONObject event);
    }

    private final Deque<JSONObject> events = new ArrayDeque<>();
    private final List<Listener> listeners = new CopyOnWriteArrayList<>();
    private long nextSeq = 1;

    public void addListener(Listener listener) {
        if (listener != null) {
            listeners.add(listener);
        }
    }

    /** Emite evento; data e redigido pelo chamador quando necessario. */
    public JSONObject emit(String type, String origin, String sessionId,
                           String instanceId, int generation, String domain,
                           JSONObject data) {
        JSONObject event = new JSONObject();
        synchronized (this) {
            try {
                event.put("seq", nextSeq++);
                event.put("cursor", nextSeq - 1);
                event.put("id", UUID.randomUUID().toString());
                event.put("type", type == null ? "" : type);
                event.put("timestampMs", System.currentTimeMillis());
                event.put("origin", origin == null ? "" : origin);
                event.put("sessionId", sessionId == null ? "" : sessionId);
                event.put("instanceId", instanceId == null ? "" : instanceId);
                event.put("generation", generation);
                event.put("domain", domain == null ? "" : domain);
                event.put("data", data == null ? new JSONObject() : data);
            } catch (JSONException ignored) {
                // Nao falha em memoria.
            }
            events.addLast(event);
            while (events.size() > MAX_EVENTS) {
                events.pollFirst();
            }
        }
        for (Listener listener : listeners) {
            try {
                listener.onEvent(event);
            } catch (RuntimeException ignored) {
                // Assinante nao derruba quem emite.
            }
        }
        return event;
    }

    /**
     * Eventos apos o cursor (seq), filtrados. Retorna pagina com
     * nextCursor para a proxima leitura.
     */
    public JSONObject query(long cursor, String sessionId, String type,
                            String domain, int limit) {
        int safeLimit = Paging.limit(limit);
        List<JSONObject> matched = new ArrayList<>();
        long lastSeq = cursor;
        synchronized (this) {
            for (JSONObject event : events) {
                long seq = event.optLong("seq", 0);
                if (seq <= cursor) {
                    continue;
                }
                if (sessionId != null && !sessionId.isEmpty()
                        && !sessionId.equals(event.optString("sessionId"))) {
                    continue;
                }
                if (type != null && !type.isEmpty()
                        && !typeMatches(type, event.optString("type"))) {
                    continue;
                }
                if (domain != null && !domain.isEmpty()
                        && !Domains.matches(domain, event.optString("domain"))) {
                    continue;
                }
                matched.add(event);
                lastSeq = seq;
                if (matched.size() >= safeLimit) {
                    break;
                }
            }
        }
        JSONObject page = Paging.page(matched, safeLimit, 0, "events");
        try {
            page.put("cursor", cursor);
            page.put("nextCursor", matched.isEmpty() ? cursor : lastSeq);
            page.put("retained", size());
        } catch (JSONException ignored) {
            // Nao falha.
        }
        return page;
    }

    /** type exato ou prefixo com ".*" (ex.: network.*). */
    public static boolean typeMatches(String filter, String type) {
        if (filter == null || filter.isEmpty()) {
            return true;
        }
        if (filter.endsWith(".*")) {
            return type != null
                    && type.startsWith(filter.substring(0, filter.length() - 1));
        }
        return filter.equals(type);
    }

    public synchronized int size() {
        return events.size();
    }

    public synchronized List<JSONObject> snapshot() {
        return new ArrayList<>(events);
    }
}
