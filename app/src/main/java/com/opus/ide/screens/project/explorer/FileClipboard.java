package com.opus.ide.screens.project.explorer;

import java.io.File;

/**
 * Área de transferência interna do Explorer.
 *
 * Guarda o arquivo/pasta marcado para copiar ou recortar e
 * de qual projeto ele veio, para colar só dentro do mesmo
 * projeto. Sobrevive à troca de aba porque é estático, e a
 * barra do Explorer mostra o que está pendente.
 */
public final class FileClipboard {

    private static File source;
    private static boolean cut;
    private static String projectRoot;

    private FileClipboard() {}

    public static void set(File file, boolean isCut, String root) {
        source = file;
        cut = isCut;
        projectRoot = root;
    }

    public static void clear() {
        source = null;
        cut = false;
        projectRoot = null;
    }

    public static boolean has(String root) {
        return source != null && root != null && root.equals(projectRoot)
                && source.exists();
    }

    public static File source() {
        return source;
    }

    public static boolean isCut() {
        return cut;
    }
}
