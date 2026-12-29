package com.opus.engine.buildgradler;

import com.opus.engine.Files;

import java.io.File;


/**
 * Arquivos injetados pela IDE na copia de debug
 * (ferramenta de debug): o que o sync preserva em vez
 * de apagar como stale, e o manifest ja mesclado que
 * nao precisa recopiar a cada build.
 */
final class GradleSyncDebug {

    private GradleSyncDebug() {}

    // Bloco injetado no manifest de debug da copia:
    // marcado pra o sync preservar sem apagar como
    // stale e sem recopiar por cima a cada build.
    static final String DEBUG_MARKER_START =
            "<!-- opus-debug-injected:start -->";
    static final String DEBUG_MARKER_END =
            "<!-- opus-debug-injected:end -->";

    // Fontes da ferramenta em src/debug/java/opus/debug:
    // so estes tres nomes sao preservados; arquivo do
    // usuario apagado de verdade (mesmo nessa pasta)
    // continua saindo.
    private static final String[] DEBUG_SOURCES = {
            "OpusDebugProvider.java", "DebugCore.java",
            "OpusDebugActivity.java"
    };

    /**
     * Segmentos depois do modulo: [src, debug, ...].
     * Modulo e o primeiro segmento, salvo projeto de
     * modulo unico com src/ na raiz. Null fora do
     * padrao src/debug.
     */
    private static String[] debugSegments(String rel) {
        String[] parts = rel.split("/");
        int start = parts[0].equals("src") ? 0 : 1;
        if (parts.length - start < 2
                || !parts[start].equals("src")
                || !parts[start + 1].equals("debug")) {
            return null;
        }
        String[] out = new String[parts.length - start];
        System.arraycopy(parts, start, out, 0, out.length);
        return out;
    }

    /** Caminho exato de arquivo injetado pela IDE. */
    static boolean isInjectedFile(File file, String rel) {
        if (!file.isFile()) return false;
        String[] seg = debugSegments(rel);
        if (seg == null) return false;
        if (seg.length == 3
                && seg[2].equals("AndroidManifest.xml")) {
            // So preserva o manifest marcado como nosso;
            // o do usuario apagado da fonte sai da copia.
            try {
                return Files.readText(file)
                        .contains(DEBUG_MARKER_START);
            } catch (Exception e) {
                return false;
            }
        }
        if (seg.length == 6 && seg[2].equals("java")
                && seg[3].equals("opus")
                && seg[4].equals("debug")) {
            for (String name : DEBUG_SOURCES) {
                if (name.equals(seg[5])) return true;
            }
        }
        return false;
    }

    /** Pasta no caminho ate o injetado (poda, nao apaga tudo). */
    static boolean mayContainInjected(String rel) {
        String[] parts = rel.split("/");
        // Modulo (1 nivel) ou src/ da raiz: pode conter.
        if (parts.length == 1) return true;
        String[] seg = debugSegments(rel);
        if (seg == null) return false;
        String[] path = {"src", "debug", "java", "opus",
                "debug"};
        if (seg.length > path.length) return false;
        for (int i = 0; i < seg.length; i++) {
            if (!seg[i].equals(path[i])) return false;
        }
        return true;
    }

    private static boolean isDebugManifestRel(String rel) {
        String[] seg = debugSegments(rel);
        return seg != null && seg.length == 3
                && seg[2].equals("AndroidManifest.xml");
    }

    /** Copia ja e o manifest do usuario + bloco da IDE? */
    static boolean isMergedDebugManifest(File source,
            File target, String rel) {
        if (!isDebugManifestRel(rel) || !target.isFile()) {
            return false;
        }
        try {
            String merged = Files.readText(target);
            if (!merged.contains(DEBUG_MARKER_START)) {
                return false;
            }
            return normalizeXml(stripInjected(merged)).equals(
                    normalizeXml(Files.readText(source)));
        } catch (Exception e) {
            return false;
        }
    }

    /** Remove o bloco marcado da IDE de um manifest mesclado. */
    static String stripInjected(String xml) {
        if (xml == null) return null;
        int start = xml.indexOf(DEBUG_MARKER_START);
        if (start < 0) return xml;
        int end = xml.indexOf(DEBUG_MARKER_END, start);
        if (end < 0) return xml;
        return xml.substring(0, start)
                + xml.substring(end + DEBUG_MARKER_END.length());
    }

    private static String normalizeXml(String xml) {
        return xml.replaceAll("\\s+", "");
    }
}
