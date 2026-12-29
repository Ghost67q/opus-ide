package com.opus.engine.buildgradler;

import com.opus.engine.BuildEngine;

import android.content.Context;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;


/**
 * XZ via jar oficial dexificado na hora com o D8 da
 * IDE (peca oficial, fora do APK, cache em tools).
 */
final class ArchiveXz {

    private ArchiveXz() {}

    private static final String XZ_URL =
            "https://repo1.maven.org/maven2/"
            + "org/tukaani/xz/1.10/xz-1.10.jar";
    private static final String XZ_LABEL =
            "descompressor XZ (xz-1.10.jar)";

    static InputStream openXz(Context ctx, File tools,
            File xzFile, BuildEngine.Listener log)
            throws Exception {
        File jar = new File(tools, "xz.jar");
        File dex = new File(tools, "xz-dex.jar");
        // Cache quebrado (download cortado) nao fica pra
        // sempre: jar/dex pequeno demais e refeito.
        if (jar.isFile() && jar.length() < 50000) {
            jar.delete();
        }
        if (dex.isFile() && dex.length() < 10000) {
            dex.delete();
        }
        if (!jar.isFile()) {
            ArchiveDownload.download(XZ_URL, jar, XZ_LABEL,
                    log);
        }
        if (!dex.isFile()) {
            try {
                dexifyXz(jar, dex);
            } catch (Exception e) {
                // Jar corrompido em cache: baixa de novo
                // uma vez.
                dex.delete();
                jar.delete();
                ArchiveDownload.download(XZ_URL, jar,
                        XZ_LABEL, log);
                dexifyXz(jar, dex);
            }
        }
        if (!dex.isFile() || dex.length() < 10000) {
            dex.delete();
            throw new IllegalStateException(
                    "descompressor XZ nao dexificou");
        }
        dex.setReadOnly();
        File oat = new File(tools, "xz-oat");
        oat.mkdirs();
        ClassLoader loader = new dalvik.system.DexClassLoader(
                dex.getAbsolutePath(), oat.getAbsolutePath(),
                null, GradleEngine.class.getClassLoader());
        Class<?> type = Class.forName(
                "org.tukaani.xz.XZInputStream", true, loader);
        Object stream = type.getConstructor(InputStream.class)
                .newInstance(new BufferedInputStream(
                        new FileInputStream(xzFile)));
        return (InputStream) stream;
    }

    private static void dexifyXz(File jar, File dex)
            throws Exception {
        com.android.tools.r8.D8.run(
                com.android.tools.r8.D8Command.builder()
                        .addProgramFiles(jar.toPath())
                        .setMinApiLevel(26)
                        .setOutput(dex.toPath(),
                                com.android.tools.r8.OutputMode
                                        .DexIndexed)
                        .build());
    }
}
