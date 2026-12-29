package com.opus.engine.plugin;

/**
 * Nomes oficiais de evento host -> plugin (opus.on).
 * Evento antigo ja enviado pela IDE (project.opened,
 * build.finished) vira alias: o runtime entrega o nome
 * oficial E o antigo com o mesmo seq, e o bootstrap
 * roda so um dos dois handlers (o primeiro que existir),
 * entao plugin velho e novo funcionam sem duplicar.
 */
public final class PluginEvents {

    public static final String PLUGIN_START = "plugin.start";
    public static final String PLUGIN_STOP = "plugin.stop";
    public static final String PLUGIN_DISPOSE =
            "plugin.dispose";

    public static final String PROJECT_OPEN = "project.open";
    public static final String PROJECT_CLOSE =
            "project.close";
    public static final String EDITOR_OPEN = "editor.open";
    public static final String EDITOR_SAVE = "editor.save";
    public static final String EDITOR_CHANGE =
            "editor.change";
    public static final String EDITOR_SELECTION =
            "editor.selection";
    public static final String BUILD_START = "build.start";
    public static final String BUILD_SUCCESS =
            "build.success";
    public static final String BUILD_ERROR = "build.error";
    public static final String PREVIEW_START =
            "preview.start";
    public static final String PREVIEW_STOP = "preview.stop";
    public static final String UI_MESSAGE = "ui.message";

    // Aliases antigos (compatibilidade, nao usar em codigo
    // novo do app: mande o nome oficial).
    public static final String LEGACY_PROJECT_OPENED =
            "project.opened";
    public static final String LEGACY_BUILD_FINISHED =
            "build.finished";

    /** Janela de coalescencia de evento frequente. */
    public static final long DEBOUNCE_MS = 150;
    /** Teto de payload de evento frequente (bytes JSON). */
    public static final int MAX_FREQUENT_PAYLOAD_BYTES =
            64 * 1024;
    /** Teto de payload de evento comum (bytes JSON). */
    public static final int MAX_PAYLOAD_BYTES =
            256 * 1024;
    /** Teto de eventos entregues por segundo por plugin. */
    public static final int MAX_EVENTS_PER_SECOND = 200;

    private PluginEvents() {}

    /** Nome oficial de um evento (alias antigo -> oficial). */
    public static String canonical(String event) {
        if (event == null) return null;
        if (LEGACY_PROJECT_OPENED.equals(event)) {
            return PROJECT_OPEN;
        }
        // build.finished fica ele mesmo: nao dizia
        // sucesso/erro no nome, entao nao vira success.
        // O caminho oficial e o app mandar build.success/
        // build.error, que tambem entregam o alias antigo.
        return event;
    }

    /** Alias antigo de um evento oficial, ou null. */
    public static String legacyAlias(String canonicalEvent) {
        if (PROJECT_OPEN.equals(canonicalEvent)) {
            return LEGACY_PROJECT_OPENED;
        }
        if (BUILD_SUCCESS.equals(canonicalEvent)
                || BUILD_ERROR.equals(canonicalEvent)) {
            return LEGACY_BUILD_FINISHED;
        }
        return null;
    }

    /** Evento frequente: coalescido com debounce. */
    public static boolean isFrequent(String canonicalEvent) {
        return EDITOR_CHANGE.equals(canonicalEvent)
                || EDITOR_SELECTION.equals(canonicalEvent);
    }

    public static int payloadCap(String canonicalEvent) {
        return isFrequent(canonicalEvent)
                ? MAX_FREQUENT_PAYLOAD_BYTES
                : MAX_PAYLOAD_BYTES;
    }
}
