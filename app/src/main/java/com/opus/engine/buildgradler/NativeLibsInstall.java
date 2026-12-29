package com.opus.engine.buildgradler;

import com.opus.engine.BuildEngine;
import com.opus.engine.EngineTexts;
import com.opus.engine.Files;
import com.opus.engine.NativeBin;

import android.content.Context;

import java.io.File;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Libs que o JDK do Termux depende (zlib, android-* e o
 * fecho completo das .so, readelf NEEDED), resolvidas
 * pelo indice Termux. Falha de um pacote nao derruba o
 * conjunto: os demais instalam, o erro final nomeia o
 * que faltou e o que ja baixou fica no cache pra
 * retomada.
 */
final class NativeLibsInstall {

    private NativeLibsInstall() {}

    // Nomes de pacote no indice; a versao atual vem de la.
    private static final String[] PACKAGES = {
        "zlib",
        "libandroid-support",
        "libandroid-execinfo",
        "libandroid-glob",
        "libandroid-posix-semaphore",
        "libandroid-shmem",
        "libandroid-spawn",
        "libandroid-sysv-semaphore",
        "libandroid-utimes",
        // Fecho completo das .so do JDK (readelf NEEDED).
        "libc++",
        "freetype",
        "giflib",
        "libiconv",
        "libjpeg-turbo",
        "littlecms",
        "libpng",
        "brotli",
        // libbz2, nao bzip2: o pacote bzip2 e so o binario,
        // sem nenhuma .so (conferido no .deb real); a lib
        // mora no libbz2 (libbz2.so.1.0.8 + symlinks
        // libbz2.so e libbz2.so.1.0, que e o DT_NEEDED).
        "libbz2",
    };

    static void ensureNativeLibs(Context ctx, File tools,
            BuildEngine.Listener log) throws Exception {
        File lib = new File(tools, "lib");
        File marker = new File(tools, ".native-libs-ok");
        // So o marcador (gravado apos os 18 pacotes) prova o
        // conjunto; antes 1 .so presente = "pronto" pra sempre.
        // Nomes que o linker procura (DT_NEEDED/SONAME, readelf
        // no Termux): libz.so.1, libbz2.so.1.0, libgif.so.7,
        // libjpeg.so.8 -- sao os nomes de symlink versionado,
        // nao o arquivo real. Cache parcial sem eles refaz.
        if (marker.isFile()
                && ToolchainFiles.ok(
                        new File(lib, "libc++_shared.so"), 10000)
                && ToolchainFiles.ok(
                        new File(lib, "libz.so.1"), 1000)
                && ToolchainFiles.ok(
                        new File(lib, "libbz2.so.1.0"), 1000)
                && ToolchainFiles.ok(
                        new File(lib, "libgif.so.7"), 1000)
                && ToolchainFiles.ok(
                        new File(lib, "libjpeg.so.8"), 1000)
                && ToolchainFiles.ok(
                        new File(lib, "libpng16.so"), 1000)
                && ToolchainFiles.ok(
                        new File(lib, "libfreetype.so"), 1000)) {
            // Nome-sombra de lib do sistema (libz.so com
            // SONAME libz.so.1 etc.) de instalacao antiga
            // sai: no LD_LIBRARY_PATH ele vence a do
            // sistema e quebra dlopen de quem pede a do
            // sistema (liblzma.so/Xzs_Construct provado).
            NativeBin.pruneSystemShadowLibs(lib);
            return;
        }
        marker.delete();
        lib.mkdirs();
        log.onLog(EngineTexts.t("s_tx_eng_64", "  bibliotecas nativas do JDK ({0} pacotes)", PACKAGES.length));
        List<String> failed = new ArrayList<String>();
        for (String name : PACKAGES) {
            try {
                installPackage(ctx, tools, lib, name, log);
            } catch (Exception e) {
                // Isolado: o resto do conjunto instala e o
                // erro final nomeia so o que faltou.
                failed.add(name);
                log.onLog("  biblioteca nativa " + name
                        + " falhou: "
                        + ToolchainFiles.shortReason(e)
                        + "; seguindo com as demais");
            }
        }
        if (!failed.isEmpty()) {
            throw new IllegalStateException(
                    "bibliotecas nativas nao instalaram: "
                    + join(failed)
                    + "; rode a preparacao de novo, o que ja"
                    + " baixou fica em cache");
        }
        ToolchainFiles.require(
                new File(lib, "libc++_shared.so"), 10000,
                "biblioteca nativa libc++");
        Files.writeText(marker, "ok");
        TermuxPackages.clearDebCache(tools, PACKAGES);
    }

    private static void installPackage(Context ctx, File tools,
            File lib, String name, BuildEngine.Listener log)
            throws Exception {
        TermuxPackages.Deb deb = TermuxPackages.downloadDeb(
                tools, name, name, "biblioteca nativa", log);
        File dataTar = GradleArchive.extractDebData(
                deb.file, tools);
        InputStream xz = GradleArchive.openXz(
                ctx, tools, dataTar, log);
        File staging = new File(tools, "lib-staging");
        Files.deleteRecursive(staging);
        staging.mkdirs();
        try {
            GradleArchive.untar(xz, staging);
            dataTar.delete();
            File usrLib = new File(staging,
                    "data/data/com.termux/files/usr/lib");
            int copied = ToolchainFiles.installSharedLibs(
                    usrLib, lib, true, name);
            if (copied == 0) {
                throw new IllegalStateException(EngineTexts.t("s_tx_eng_66", "biblioteca nativa {0} sem .so",
                        name));
            }
        } finally {
            Files.deleteRecursive(staging);
        }
    }

    static String join(List<String> names) {
        StringBuilder out = new StringBuilder();
        for (String name : names) {
            if (out.length() > 0) out.append(", ");
            out.append(name);
        }
        return out.toString();
    }
}
