package com.opus.engine.web;

import java.util.Locale;

/**
 * Reconhecimento SSE (0.8.0), logica pura: content-type/accept
 * text/event-stream, estados do EventSource e tetos de registro.
 * Sem Android, no mesmo padrao de NetworkLogic.
 */
public final class SseLogic {

    /** Teto do data de cada mensagem SSE registrada. */
    public static final int MAX_DATA_CHARS = 8192;
    /** Teto do data incluido no evento sse.message (retencao maior). */
    public static final int MAX_EVENT_DATA_CHARS = 2048;
    /** Retencao por instancia. */
    public static final int MAX_CONNECTIONS_PER_INSTANCE = 100;
    public static final int MAX_MESSAGES_PER_INSTANCE = 1000;

    private SseLogic() {
    }

    /** true se o content-type e o stream de eventos do servidor. */
    public static boolean isEventStream(String contentType) {
        return contentType != null && contentType.toLowerCase(Locale.US)
                .contains("text/event-stream");
    }

    /** true se o Accept pede SSE (o que o EventSource nativo envia). */
    public static boolean acceptsEventStream(String acceptHeader) {
        return isEventStream(acceptHeader);
    }

    /** Nome estavel do readyState do EventSource (0/1/2). */
    public static String readyStateName(int readyState) {
        switch (readyState) {
            case 0:
                return "connecting";
            case 1:
                return "open";
            case 2:
                return "closed";
            default:
                return "unknown";
        }
    }

    /**
     * Estado da conexao a partir do tipo de reporte da instrumentacao
     * (connecting/open/message/error/close) e do readyState atual.
     * Erro com readyState CONNECTING e reconexao automatica do
     * EventSource, nao fechamento: o estado volta a connecting.
     */
    public static String connectionState(String kind, int readyState) {
        if (kind == null) {
            return readyStateName(readyState);
        }
        switch (kind) {
            case "connecting":
                return "connecting";
            case "open":
            case "message":
                return "open";
            case "close":
                return "closed";
            case "error":
                return readyState == 2 ? "closed" : "connecting";
            default:
                return readyStateName(readyState);
        }
    }

    /** Tipo de evento SSE normalizado (padrao "message"). */
    public static String eventType(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return "message";
        }
        String type = raw.trim();
        return type.length() > 128 ? type.substring(0, 128) : type;
    }
}
