package com.opus.engine;

import android.content.Context;
import java.io.File;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Filtro de ruido/nivel dos eventos do debug
 * injetado (canal opus-debug).
 */
final class DebugEventFilter {

    private DebugEventFilter() {}

    /** Foto do canal: eventos mesclados, estado e crash recentes. */
    /** Tags de sistema/MIUI/framework: ruido do processo, nao do app.
     *  Tag desconhecida (do app) sempre passa. Mesmo filtro do
     *  DebugCore, aplicado na leitura pra limpar events.log antigo
     *  (guest em cache que lia o logcat do processo inteiro). */
    static final String[] NOISE_TAGS = {
            "libc", "nativeloader", "MessageMonitor",
            "CompatChangeReporter", "ActivityThread", "Perf",
            "GraphicsEnvironment", "HWUI", "libMiGL", "libEGL",
            "EGL_emulation", "libprocessgroup", "ImeTracker",
            "SecurityManager", "FramePredict", "RenderInspector",
            "MirrorManager", "MiInputConsumer", "SurfaceView",
            "Choreographer", "InteractionJankMonitor",
            "EpFrameworkFactory", "Editor", "LB",
            "AudioRepeatStartCheck", "IS_CTS_MODE",
            "MULTI_WINDOW_SWITCH_ENABLED", "InputMethodManager",
            "ScrollerOptimizationManager", "SplineOverScroller",
            "CodeEditor", "com.opus.ide"
    };

    static final String[] NOISE_PREFIX = {
            "Miui", "MIUI", "Adreno", "AudioTrack", "VRI",
            "ViewRootImpl", "ForceDark", "AppScout", "Spline",
            "Scroller", "libMi"
    };

    static boolean noise(String text) {
        if (text.contains("FATAL EXCEPTION")) return false;
        if (text.contains("com.opus.ide")
                || text.contains("CodeEditor")
                || text.contains("OpusSandbox")
                || text.contains("OpusDebug")
                || text.contains("DEBUG_EVENT")
                || text.contains("contido no ambiente")
                || text.startsWith("--------- beginning of")) {
            return true;
        }
        if (text.contains("MainActivity")
                && (text.contains("VRI") || text.contains("windowName"))) {
            return true;
        }
        String tag = logTag(text);
        if (tag == null) return false;
        if (tag.endsWith("StubImpl")) return true;
        for (String t : NOISE_TAGS) if (t.equals(tag)) return true;
        for (String p : NOISE_PREFIX) if (tag.startsWith(p)) return true;
        return false;
    }

    /** Tag de linha logcat brief "I/tag (pid): msg", ou null. */
    static String logTag(String text) {
        if (text.length() < 4 || text.charAt(1) != '/'
                || "VDIWEF".indexOf(text.charAt(0)) < 0) {
            return null;
        }
        int paren = text.indexOf('(');
        if (paren < 3) return null;
        return text.substring(2, paren).trim();
    }

    /** Evento gravado que e ruido da IDE/sistema, nao do app.
     *  Crash/ANR e core/lifecycle/perf do guest nunca caem. */
    static boolean noiseEvent(String kind, String text) {
        if (kind == null || text == null) return false;
        if (kind.startsWith("crash") || kind.startsWith("anr")) {
            return false;
        }
        if (kind.startsWith("log")) return noise(text);
        return text.contains("OpusSandbox")
                || text.contains("DEBUG_EVENT")
                || text.contains("contido no ambiente");
    }

    /** Filtra ruido e colapsa repeticao seguida de um events.log. */
    static String cleanEvents(String text) {
        StringBuilder sb = new StringBuilder();
        String lastKey = null;
        int repeated = 0;
        for (String line : text.split("\n")) {
            if (line.trim().isEmpty()) continue;
            String[] parts = line.split(" ", 3);
            String kind = parts.length > 1 ? parts[1] : "";
            String body = parts.length > 2 ? parts[2] : line;
            if (noiseEvent(kind, body)) continue;
            String key = kind + " " + body;
            if (key.equals(lastKey)) {
                repeated++;
                continue;
            }
            if (repeated > 0) {
                sb.append(" (x").append(repeated + 1).append(")");
                repeated = 0;
            }
            if (sb.length() > 0) sb.append('\n');
            sb.append(line);
            lastKey = key;
        }
        if (repeated > 0) {
            sb.append(" (x").append(repeated + 1).append(")");
        }
        return sb.toString();
    }

    static int levelRank(String level) {
        if ("E".equals(level)) return 3;
        if ("W".equals(level)) return 2;
        if ("I".equals(level)) return 1;
        return 0;
    }

    /** Filtra eventos do debug por nível/busca e formata a hora. */
    public static String filterEvents(String raw, String level,
                                      String query, int maxLines) {
        if (raw == null || raw.trim().isEmpty()) return "";
        String q = query == null ? ""
                : query.trim().toLowerCase(java.util.Locale.US);
        java.util.List<String> kept = new java.util.ArrayList<String>();
        java.text.SimpleDateFormat fmt = new java.text.SimpleDateFormat(
                "HH:mm:ss", java.util.Locale.US);
        for (String line : raw.split("\n")) {
            String[] parts = line.split(" ", 3);
            String kind = parts.length > 1 ? parts[1] : "";
            String text = parts.length > 2 ? parts[2] : line;
            String lvl = "I";
            if (kind.startsWith("crash") || kind.startsWith("anr")
                    || kind.endsWith("-e")) lvl = "E";
            else if (kind.endsWith("-w")) lvl = "W";
            else if (kind.equals("lifecycle")
                    || kind.equals("perf")) lvl = "D";
            if (levelRank(lvl) < levelRank(level)) continue;
            if (!q.isEmpty() && !line.toLowerCase(
                    java.util.Locale.US).contains(q)) continue;
            String time = "";
            try {
                time = fmt.format(new java.util.Date(
                        Long.parseLong(parts[0]))) + " ";
            } catch (Throwable ignored) {}
            kept.add(time + lvl + " " + kind + ": " + text);
        }
        StringBuilder sb = new StringBuilder();
        int start = maxLines > 0
                ? Math.max(0, kept.size() - maxLines) : 0;
        for (int i = start; i < kept.size(); i++) {
            sb.append(kept.get(i)).append('\n');
        }
        return sb.toString();
    }
}
