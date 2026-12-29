package com.opus.engine.buildgradler;

import com.opus.engine.BuildEngine;

import android.content.Context;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;


/**
 * Fachada de arquivo/download da toolchain Gradle:
 * deb (ArchiveDeb), XZ (ArchiveXz), tar (ArchiveTar),
 * zip (ArchiveZip), download verificado
 * (ArchiveDownload) e primitivas (ArchiveIo).
 * API publica identica a de antes.
 */
public final class GradleArchive {

    private GradleArchive() {}

    public static File extractDebData(File deb, File tools)
            throws Exception {
        return ArchiveDeb.extractDebData(deb, tools);
    }

    /** XZ via jar oficial dexificado na hora com o D8 da IDE. */
    public static InputStream openXz(Context ctx, File tools,
            File xzFile, BuildEngine.Listener log)
            throws Exception {
        return ArchiveXz.openXz(ctx, tools, xzFile, log);
    }

    /** Tamanho legivel: nunca "0 MB" pra arquivo pequeno. */
    static String humanSize(long bytes) {
        return ArchiveIo.humanSize(bytes);
    }

    /** Destino de uma entrada do tar, ou null pra pular. */
    public interface TarMapper {
        File map(String name);
    }

    public static void untar(InputStream in, File target)
            throws Exception {
        ArchiveTar.untar(in, target);
    }

    /** Extrai só o que o mapper aceitar, no destino dele. */
    public static void untarMapped(InputStream in,
            TarMapper mapper) throws Exception {
        ArchiveTar.untarMapped(in, mapper);
    }

    static long padded(long size) {
        return ArchiveTar.padded(size);
    }

    static String tarString(byte[] data, int offset,
            int length) throws Exception {
        return ArchiveTar.tarString(data, offset, length);
    }

    static long tarOctal(byte[] data, int offset,
            int length) {
        return ArchiveTar.tarOctal(data, offset, length);
    }

    /**
     * Download com nome real da peca, progresso e
     * fechamento na MESMA linha (\r), tamanho legivel e
     * verificacao de total contra Content-Length.
     */
    public static void download(String url, File target,
            String label, BuildEngine.Listener log)
            throws Exception {
        ArchiveDownload.download(url, target, label, log);
    }

    static void unzip(File zip, File target)
            throws Exception {
        ArchiveZip.unzip(zip, target);
    }

    static boolean readFully(InputStream in, byte[] data)
            throws Exception {
        return ArchiveIo.readFully(in, data);
    }

    static void skipFully(InputStream in, long count)
            throws Exception {
        ArchiveIo.skipFully(in, count);
    }

    static void copyBytes(InputStream in,
            FileOutputStream out, long count)
            throws Exception {
        ArchiveIo.copyBytes(in, out, count);
    }
}
