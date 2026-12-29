package com.opus.engine.buildgradler;

import com.opus.engine.BuildEngine;

import java.io.File;
import java.util.List;


/**
 * Fachada da copia de build: sincronizacao incremental
 * fonte -> copia (GradleSyncTree), preservacao do
 * injetado de debug (GradleSyncDebug) e busca do APK
 * gerado (GradleApkFind). API identica a de antes.
 */
final class GradleSync {

    private GradleSync() {}

    static final String DEBUG_MARKER_START =
            GradleSyncDebug.DEBUG_MARKER_START;
    static final String DEBUG_MARKER_END =
            GradleSyncDebug.DEBUG_MARKER_END;

    static void syncProject(File from, File to,
            BuildEngine.Listener log) throws Exception {
        GradleSyncTree.syncProject(from, to, log);
    }

    /**
     * Completude da copia, sempre, independente do
     * sync: recopia o que faltar/divergir com aviso
     * nomeado e falha nomeando o que continuar
     * faltando. Devolve quantos foram recopiados.
     */
    static int verifyProject(File from, File to,
            BuildEngine.Listener log) throws Exception {
        return GradleSyncTree.verifyProject(from, to, log);
    }

    static boolean syncMarkerOutdated(File work) {
        return GradleSyncTree.syncMarkerOutdated(work);
    }

    static void writeSyncMarker(File work) {
        GradleSyncTree.writeSyncMarker(work);
    }

    /** Remove o bloco marcado da IDE de um manifest mesclado. */
    static String stripInjected(String xml) {
        return GradleSyncDebug.stripInjected(xml);
    }

    static File findApk(File dir, String task) {
        return GradleApkFind.findApk(dir, task);
    }

    static void collectApks(File dir, String kind,
            List<File> found, int depth) {
        GradleApkFind.collectApks(dir, kind, found, depth);
    }
}
