package com.opus.engine.buildgradler;

import com.opus.engine.BuildEngine;
import com.opus.engine.EngineTexts;
import com.opus.engine.Files;
import com.opus.engine.NativeBin;

import android.content.Context;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/**
 * Execucao x86-64 emulada: o zip oficial do SDK/NDK so
 * traz host x86_64 (aidl, llvm-rs-cc, clang do NDK,
 * dexdump) e plugin baixa binario linux-x86_64; sem
 * emulador, qualquer um morre no meio do build com
 * EM_X86_64. qemu-user-x86-64 oficial do Termux (binario
 * bionic, fecho de .so conferido por readelf NEEDED) +
 * sysroot amd64 do Debian resolvido pelo indice
 * Packages (nunca URL pinada): alem da libc, o guest e
 * um Linux minimo de verdade (dash/bash/coreutils +
 * fecho NEEDED conferido), porque ferramenta x86 chama
 * filho x86 (/bin/sh da receita do make, clang ->
 * ld.lld) e script chama coreutils — sem binfmt_misc
 * quem re-roteia e o preload x86 opus-x86-exec.so
 * dentro do guest, com o sysroot como raiz do proot
 * (/tmp gravavel incluso). Provado no aparelho: aidl
 * x86_64 compilando AIDL e ndk-build real gerando .so
 * ARM64 (make -> clang -> ld.lld -> install/strip).
 */
final class X86ExecInstall {

    private X86ExecInstall() {}

    // Fecho NEEDED real do qemu-x86_64 (readelf recursivo).
    private static final String[] PACKAGES = {
        "qemu-user-x86-64", "glib", "libandroid-shmem",
        "libandroid-support", "argp", "libbz2", "libdw",
        "libelf", "libffi", "libgmp", "libgnutls",
        "libnettle", "libiconv", "libidn2", "liblzma",
        "p11-kit", "pcre2", "libpixman", "libtasn1",
        "libunistring", "zlib", "zstd",
    };

    // Fecho NEEDED conferido no aparelho: dash/bash/
    // coreutils e as libs que clang/ld.lld do NDK pedem
    // (zlib1g, libxml2 + icu/lzma). libsystemd0 fica
    // fora: so who/pinky/users pedem, build nao usa.
    private static final String[] SYSROOT_PACKAGES = {
        "libc6", "libstdc++6", "libgcc-s1",
        "dash", "bash", "libtinfo6",
        "coreutils", "libselinux1", "libpcre2-8-0",
        "libacl1", "libattr1", "libcap2", "libgmp10",
        "libssl3t64",
        "zlib1g", "libxml2", "libicu76", "liblzma5",
    };

    private static final String DEBIAN =
            "https://deb.debian.org/debian/";
    private static final String DEBIAN_INDEX = DEBIAN
            + "dists/trixie/main/binary-amd64/Packages.gz";

    static File qemuBin(File tools) {
        return new File(tools, "qemu/bin/qemu-x86_64");
    }

    static File sysroot(File tools) {
        return new File(tools, "x86-sysroot");
    }

    static boolean x86Ok(File tools) {
        // Marcador v2: instalacao da rodada anterior (so
        // libc no sysroot) atualiza sozinha na preparacao.
        try {
            if (!"v2".equals(Files.readText(new File(tools,
                    ".x86-exec-ok")).trim())) {
                return false;
            }
        } catch (Exception e) {
            return false;
        }
        File root = sysroot(tools);
        return ToolchainFiles.ok(qemuBin(tools), 100000)
                && ToolchainFiles.ok(new File(root,
                        "lib64/ld-linux-x86-64.so.2"), 10000)
                && ToolchainFiles.ok(new File(root,
                        "usr/lib/x86_64-linux-gnu/libc.so.6"),
                        100000)
                && ToolchainFiles.ok(new File(root, "bin/sh"),
                        10000)
                && ToolchainFiles.ok(new File(root,
                        "bin/bash"), 100000)
                && ToolchainFiles.ok(new File(root,
                        "usr/bin/env"), 10000)
                && ToolchainFiles.ok(new File(root,
                        "usr/lib/x86_64-linux-gnu/libz.so.1"),
                        10000)
                && ToolchainFiles.ok(new File(root,
                        "usr/lib/x86_64-linux-gnu/"
                                + "opus-x86-exec.so"),
                        1000);
    }

    /**
     * Garante qemu + sysroot na preparacao, antes do
     * build. Falha nao derruba projeto que nao precisa:
     * aviso nomeado e quem precisa (feature scan) decide.
     * Devolve true se pronto.
     */
    static boolean ensure(Context ctx, File tools,
            BuildEngine.Listener log) {
        if (x86Ok(tools)) return true;
        try {
            install(ctx, tools, log);
            return x86Ok(tools);
        } catch (Exception e) {
            log.onLog(EngineTexts.t("s_tx_eng_231",
                    "  aviso: emulador x86-64 nao instalado:"
                            + " {0}; ferramenta host x86_64"
                            + " pode falhar",
                    ToolchainFiles.shortReason(e)));
            return false;
        }
    }

    private static void install(Context ctx, File tools,
            BuildEngine.Listener log) throws Exception {
        new File(tools, ".x86-exec-ok").delete();
        File lib = new File(tools, "lib");
        lib.mkdirs();
        qemuBin(tools).getParentFile().mkdirs();
        log.onLog(EngineTexts.t("s_tx_eng_230",
                "  emulador x86-64 (qemu-user, {0} pacotes)",
                PACKAGES.length));
        List<String> failed = new ArrayList<String>();
        for (String name : PACKAGES) {
            try {
                installTermuxPackage(ctx, tools, lib, name,
                        log);
            } catch (Exception e) {
                failed.add(name);
                log.onLog("  " + name
                        + " (emulador x86-64) falhou: "
                        + ToolchainFiles.shortReason(e)
                        + "; seguindo com os demais");
            }
        }
        if (!failed.isEmpty()) {
            throw new IllegalStateException(
                    "emulador x86-64 nao instalou: "
                    + NativeLibsInstall.join(failed));
        }
        ToolchainFiles.require(qemuBin(tools), 100000,
                "qemu-x86_64");
        qemuBin(tools).setExecutable(true);
        NativeBin.pruneSystemShadowLibs(lib);
        installSysroot(ctx, tools, log);
        Files.writeText(new File(tools, ".x86-exec-ok"),
                "v2");
        if (!x86Ok(tools)) {
            new File(tools, ".x86-exec-ok").delete();
            throw new IllegalStateException(
                    "emulador x86-64 incompleto");
        }
        TermuxPackages.clearDebCache(tools, PACKAGES);
    }

    private static void installTermuxPackage(Context ctx,
            File tools, File lib, String name,
            BuildEngine.Listener log) throws Exception {
        TermuxPackages.Deb deb = TermuxPackages.downloadDeb(
                tools, name, name,
                "qemu-user-x86-64".equals(name)
                        ? "Termux" : "biblioteca do qemu",
                log);
        File dataTar = GradleArchive.extractDebData(
                deb.file, tools);
        InputStream xz = GradleArchive.openXz(
                ctx, tools, dataTar, log);
        File staging = new File(tools, "qemu-staging");
        Files.deleteRecursive(staging);
        staging.mkdirs();
        try {
            GradleArchive.untar(xz, staging);
            dataTar.delete();
            File usr = new File(staging,
                    "data/data/com.termux/files/usr");
            File bin = new File(usr, "bin/qemu-x86_64");
            if (bin.isFile()) {
                qemuBin(tools).delete();
                Files.copy(bin, qemuBin(tools));
                qemuBin(tools).setExecutable(true);
            }
            ToolchainFiles.installSharedLibs(
                    new File(usr, "lib"), lib, false, name);
        } finally {
            Files.deleteRecursive(staging);
        }
    }

    /**
     * Sysroot amd64: pacotes do Debian resolvidos pelo
     * indice (Filename/Size/SHA256), extraidos em
     * x86-sysroot. usrmerge deixa bin/ vazio: bin/sh e
     * bin/bash sao copias reais de usr/bin/dash e
     * usr/bin/bash (receita do make chama /bin/sh).
     * lib64/ld-linux copiado do caminho real (o -L do
     * qemu procura /lib64/...) e o preload do guest
     * (asset x86-exec-shim.so) entra em usr/lib.
     */
    private static void installSysroot(Context ctx,
            File tools, BuildEngine.Listener log)
            throws Exception {
        Map<String, String[]> index = debianIndex(tools,
                log);
        File root = sysroot(tools);
        Files.deleteRecursive(root);
        root.mkdirs();
        for (String name : SYSROOT_PACKAGES) {
            String[] entry = index.get(name);
            if (entry == null) {
                throw new IllegalStateException(
                        "pacote amd64 " + name
                        + " nao esta no indice Debian");
            }
            File deb = new File(tools,
                    "deb-cache/" + name + "-amd64.deb");
            deb.getParentFile().mkdirs();
            GradleArchive.download(DEBIAN + entry[0], deb,
                    name + " amd64 (sysroot x86-64)", log);
            File dataTar = GradleArchive.extractDebData(
                    deb, tools);
            InputStream xz = GradleArchive.openXz(
                    ctx, tools, dataTar, log);
            try {
                GradleArchive.untar(xz, root);
            } finally {
                dataTar.delete();
            }
            deb.delete();
        }
        File ld = new File(root,
                "usr/lib/x86_64-linux-gnu/"
                + "ld-linux-x86-64.so.2");
        File lib64 = new File(root, "lib64");
        lib64.mkdirs();
        File ldDest = new File(lib64,
                "ld-linux-x86-64.so.2");
        ldDest.delete();
        Files.copy(ld, ldDest);
        ldDest.setExecutable(true);
        File bin = new File(root, "bin");
        bin.mkdirs();
        copyExecutable(new File(root, "usr/bin/dash"),
                new File(bin, "sh"));
        copyExecutable(new File(root, "usr/bin/bash"),
                new File(bin, "bash"));
        new File(root, "etc").mkdirs();
        File guestShim = new File(root,
                "usr/lib/x86_64-linux-gnu/opus-x86-exec.so");
        InputStream asset = ctx.getAssets().open(
                "toolchain/x86-exec-shim.so");
        try {
            Files.writeBytes(guestShim,
                    Files.readAll(asset));
        } finally {
            asset.close();
        }
        guestShim.setExecutable(true);
    }

    private static void copyExecutable(File from, File to)
            throws Exception {
        to.delete();
        Files.copy(from, to);
        to.setExecutable(true);
    }

    /** Indice amd64 do Debian: nome -> {Filename}. */
    private static Map<String, String[]> debianIndex(
            File tools, BuildEngine.Listener log)
            throws Exception {
        File gz = new File(tools, "debian-amd64-Packages.gz");
        GradleArchive.download(DEBIAN_INDEX, gz,
                "indice Debian amd64", log);
        Map<String, String[]> out =
                new HashMap<String, String[]>();
        BufferedReader reader = new BufferedReader(
                new InputStreamReader(new GZIPInputStream(
                        new FileInputStream(gz)), "UTF-8"));
        try {
            String name = null;
            String filename = null;
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isEmpty()) {
                    if (name != null && filename != null) {
                        out.put(name,
                                new String[]{filename});
                    }
                    name = null;
                    filename = null;
                } else if (line.startsWith("Package: ")) {
                    name = line.substring(9).trim();
                } else if (line.startsWith("Filename: ")) {
                    filename = line.substring(10).trim();
                }
            }
            if (name != null && filename != null) {
                out.put(name, new String[]{filename});
            }
        } finally {
            reader.close();
            gz.delete();
        }
        return out;
    }
}
