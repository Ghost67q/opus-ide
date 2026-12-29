package com.opus.engine.buildgradler;

import com.opus.engine.BuildEngine;
import com.opus.engine.EngineTexts;
import com.opus.engine.Files;

import java.io.File;

/**
 * NDK garantido pela IDE na preparacao, igual platform
 * e build-tools: pacote oficial do manifesto do SDK,
 * extracao verificada entrada a entrada (ArchiveZip) e
 * package.xml. Antes quem baixava era o AGP no meio do
 * build, e instalacao incompleta (header
 * __type_traits/is_trivially_constructible.h ausente)
 * nunca se reparava: o AGP via a pasta e seguia, o
 * clang morria centenas de tarefas depois. Instalacao
 * existente incompleta e reinstalada aqui, nomeando o
 * que faltava; completa nao baixa nada.
 */
final class NdkInstall {

    private NdkInstall() {}

    /**
     * Garante o NDK que o projeto usa: o declarado, ou
     * qualquer um ja instalado (repara o incompleto).
     * Sem declarado e sem instalado, o AGP baixa o
     * padrao dele no build e a proxima preparacao
     * confere/repara esse.
     */
    static void ensure(File tools, File sdk,
            String declaredVersion,
            BuildEngine.Listener log) throws Exception {
        File ndkRoot = new File(sdk, "ndk");
        if (declaredVersion != null
                && !declaredVersion.isEmpty()) {
            ensureVersion(tools, ndkRoot, declaredVersion,
                    log);
            return;
        }
        File[] installed = ndkRoot.listFiles();
        if (installed == null) return;
        for (File dir : installed) {
            if (dir.isDirectory()) {
                ensureVersion(tools, ndkRoot,
                        dir.getName(), log);
            }
        }
    }

    private static void ensureVersion(File tools,
            File ndkRoot, String version,
            BuildEngine.Listener log) throws Exception {
        File dir = new File(ndkRoot, version);
        String missing = missingPiece(dir, version);
        if (missing == null) {
            // Completo sem marcador (veio do AGP): marca
            // pra nao reconferir sentinela a cada build.
            writeMarker(dir);
            return;
        }
        if (dir.isDirectory()) {
            log.onLog(EngineTexts.t("s_tx_eng_246",
                    "  NDK {0} incompleto ({1}); reinstalando",
                    version, missing));
        }
        install(tools, ndkRoot, version, log);
        String stillMissing = missingPiece(dir, version);
        if (stillMissing != null) {
            throw new IllegalStateException(EngineTexts.t(
                    "s_tx_eng_247",
                    "NDK {0} baixou mas nao conferiu ({1}); tente de novo",
                    version, stillMissing));
        }
        writeMarker(dir);
    }

    /**
     * Primeira peca essencial ausente, ou null se a
     * instalacao esta completa. Sentinelas do que o
     * build realmente chama: ndk-build e seu make,
     * clang/ld.lld host, sysroot com headers C++
     * (inclusive __type_traits) e libs por ABI, e a
     * revisao batendo com a pasta. Marcador da IDE so
     * vale com as sentinelas de pe.
     */
    static String missingPiece(File dir, String version) {
        if (!dir.isDirectory()) return "pasta ausente";
        String[] required = {
                "ndk-build",
                "build/ndk-build",
                "build/core/build-binary.mk",
                "source.properties",
                "toolchains/llvm/prebuilt/linux-x86_64"
                        + "/bin/clang",
                "toolchains/llvm/prebuilt/linux-x86_64"
                        + "/bin/ld.lld",
                "toolchains/llvm/prebuilt/linux-x86_64"
                        + "/sysroot/usr/include/c++/v1"
                        + "/sstream",
                "toolchains/llvm/prebuilt/linux-x86_64"
                        + "/sysroot/usr/include/c++/v1"
                        + "/__type_traits"
                        + "/is_trivially_constructible.h",
                "toolchains/llvm/prebuilt/linux-x86_64"
                        + "/sysroot/usr/lib"
                        + "/aarch64-linux-android"
                        + "/libc++_static.a",
        };
        for (String path : required) {
            File file = new File(dir, path);
            if (!file.exists() || file.length() == 0) {
                return path;
            }
        }
        File typeTraits = new File(dir,
                "toolchains/llvm/prebuilt/linux-x86_64"
                        + "/sysroot/usr/include/c++/v1"
                        + "/__type_traits");
        String[] headers = typeTraits.list();
        if (headers == null || headers.length < 50) {
            return "__type_traits com "
                    + (headers == null ? 0 : headers.length)
                    + " headers";
        }
        try {
            String props = Files.readText(
                    new File(dir, "source.properties"));
            if (!props.contains("Pkg.Revision = " + version)
                    && !props.contains(
                            "Pkg.Revision=" + version)) {
                return "source.properties de outra revisao";
            }
        } catch (Exception e) {
            return "source.properties ilegivel";
        }
        return null;
    }

    private static void writeMarker(File dir) {
        try {
            File marker = new File(dir, ".opus-ndk-ok");
            if (!marker.isFile()) {
                Files.writeText(marker, "ok\n");
            }
        } catch (Exception ignored) {}
    }

    /**
     * Baixa o pacote ndk;versao do manifesto oficial,
     * confere tamanho/SHA-1, extrai verificado em
     * staging e troca a pasta inteira (instalacao
     * quebrada nao mistura com a nova).
     */
    private static void install(File tools, File ndkRoot,
            String version, BuildEngine.Listener log)
            throws Exception {
        String xml = SdkManifest.sdkManifest(tools, log);
        SdkManifest.SdkPackage pkg =
                SdkManifest.findSdkPackage(xml,
                        "ndk;" + version);
        if (pkg == null) {
            throw new IllegalStateException(EngineTexts.t(
                    "s_tx_eng_248",
                    "NDK {0} nao existe no manifesto do SDK; ajuste o ndkVersion",
                    version));
        }
        String label = "Android NDK " + version;
        File zip = new File(tools, pkg.fileName);
        for (int attempt = 0; attempt < 2; attempt++) {
            try {
                GradleArchive.download(
                        "https://dl.google.com/android"
                                + "/repository/"
                                + pkg.fileName,
                        zip, SdkManifest.packageLabel(
                                label, pkg),
                        log);
                SdkManifest.verifyDownload(zip, pkg, label);
                break;
            } catch (Exception e) {
                if (attempt == 1) throw e;
                log.onLog("  " + label + ": "
                        + ToolchainFiles.shortReason(e)
                        + "; tentando de novo");
            }
        }
        File staging = new File(tools, "ndk-staging");
        Files.deleteRecursive(staging);
        staging.mkdirs();
        try {
            GradleArchive.unzip(zip, staging);
        } finally {
            zip.delete();
        }
        File extracted =
                ToolchainFiles.firstDirectory(staging);
        File dir = new File(ndkRoot, version);
        ndkRoot.mkdirs();
        Files.deleteRecursive(dir);
        if (extracted == null
                || !extracted.renameTo(dir)) {
            Files.deleteRecursive(staging);
            throw new IllegalStateException(
                    label + " nao extraiu");
        }
        Files.deleteRecursive(staging);
        SdkManifest.writePackageXml(dir, pkg);
    }
}
