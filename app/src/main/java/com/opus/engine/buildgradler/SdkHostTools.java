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
 * Ferramentas host do build-tools em ARM64. O zip oficial
 * do SDK (dl.google.com) so traz binario x86_64: aapt,
 * aapt2, aidl, zipalign, dexdump, split-select,
 * llvm-rs-cc, bcc_compat e lld-bin/lld sao EM_X86_64
 * (conferido no build-tools_r34-linux.zip). O AGP executa
 * aidl (compileDebugAidl), aapt2 (override ARM ja
 * existente) e, com RenderScript, llvm-rs-cc/bcc_compat;
 * zipalign/dexdump/split-select/aapt ele nao chama
 * (alinhamento e assinatura sao Java no AGP, sem a string
 * do binario nos jars builder/gradle 8.5.2). Sem
 * equivalente ARM, projeto com AIDL morre no meio do
 * build com "EM_X86_64 instead of EM_AARCH64".
 *
 * Equivalente oficial aarch64 vem dos pacotes Termux
 * aidl e aapt (o pacote aapt traz aapt e zipalign),
 * resolvidos pelo indice como o git, com o fecho de .so
 * conferido por readelf NEEDED nos .deb reais:
 * aidl -> libgtest/libfmt/libc++_shared; aapt ->
 * libz.so.1/libpng16/libexpat.so.1/libc++_shared;
 * zipalign -> libz.so.1/libc++_shared. Binarios em
 * tools/sdk-host-tools/bin, .so em tools/lib (mesmo
 * LD_LIBRARY_PATH do daemon); na preparacao do SDK os
 * tres copiam por cima dos x86_64 dentro do build-tools
 * instalado, igual ao aapt2 ARM. Qualquer projeto com
 * AIDL funciona, sem branch por projeto.
 *
 * Sem equivalente oficial ARM: dexdump, split-select,
 * llvm-rs-cc e bcc_compat (RenderScript) seguem x86_64
 * no pacote; o AGP nao chama os dois primeiros e
 * RenderScript e legado removido do AGP novo.
 */
final class SdkHostTools {

    private SdkHostTools() {}

    // Nomes de pacote no indice Termux; versao vem de la.
    private static final String[] PACKAGES = {
        "aidl",
        "aapt",
        "googletest",
        "fmt",
        "libc++",
        "libexpat",
        "libpng",
        "libzopfli",
        "zlib",
    };

    // Binarios host com equivalente ARM que entram no
    // build-tools. aapt2 ja tem o caminho dele
    // (NativeBin + override), nao duplica aqui.
    private static final String[] TOOLS = {
        "aidl", "aapt", "zipalign",
    };

    static File binDir(File tools) {
        return new File(tools, "sdk-host-tools/bin");
    }

    /** Pronto: marcador + binarios + fecho de .so. */
    static boolean hostToolsOk(File tools) {
        File marker = new File(tools, ".sdk-host-tools-ok");
        try {
            if (!marker.isFile()
                    || Files.readText(marker).trim()
                            .isEmpty()) {
                return false;
            }
        } catch (Exception e) {
            return false;
        }
        for (String tool : TOOLS) {
            if (!ToolchainFiles.ok(
                    new File(binDir(tools), tool), 10000)) {
                return false;
            }
        }
        return missingLibs(tools).isEmpty();
    }

    /** .so do fecho que faltam, nomeadas pro log. */
    private static List<String> missingLibs(File tools) {
        File lib = new File(tools, "lib");
        String[][] needed = {
            {"libgtest.so", "10000"},
            {"libfmt.so", "10000"},
            {"libc++_shared.so", "100000"},
            {"libz.so.1", "10000"},
            {"libpng16.so", "10000"},
            {"libexpat.so.1", "10000"},
        };
        List<String> missing = new ArrayList<String>();
        for (String[] entry : needed) {
            if (!ToolchainFiles.ok(new File(lib, entry[0]),
                    Long.parseLong(entry[1]))) {
                missing.add(entry[0]);
            }
        }
        return missing;
    }

    /**
     * Garante os equivalentes ARM e copia pra dentro do
     * build-tools instalado. Falha de download nao
     * derruba a preparacao: projeto sem AIDL buildava
     * antes e segue buildando offline; o aviso nomeia a
     * causa e o proximo build online instala. Projeto
     * com AIDL sem a peca falha no aidl x86_64 como
     * antes, com o aviso no comeco do log.
     */
    static boolean ensure(Context ctx, File tools,
            File buildTools, BuildEngine.Listener log) {
        try {
            if (!hostToolsOk(tools)) {
                install(ctx, tools, log);
            }
        } catch (Exception e) {
            log.onLog(EngineTexts.t("s_tx_eng_229",
                    "  aviso: ferramentas ARM do build-tools"
                            + " (aidl/aapt/zipalign) nao"
                            + " instaladas: {0}; projeto com"
                            + " AIDL pode falhar",
                    ToolchainFiles.shortReason(e)));
        } finally {
            // Aplica o que ja baixou mesmo se um pacote do
            // fecho falhou: antes a excecao pulava o apply
            // e o aidl x86_64 ficava no build-tools com o
            // ARM ja em disco (falha da 18.198).
            try {
                applyTo(tools, buildTools);
            } catch (Exception ignored) {
            }
        }
        return aidlReady(buildTools);
    }

    /** aidl do build-tools executavel neste aparelho. */
    static boolean aidlReady(File buildTools) {
        return elfMachine(new File(buildTools, "aidl"))
                == 183;
    }

    /** e_machine do ELF; -1 se nao for ELF legivel. */
    static int elfMachine(File file) {
        java.io.FileInputStream in = null;
        try {
            in = new java.io.FileInputStream(file);
            byte[] head = new byte[20];
            int total = 0;
            int n;
            while (total < head.length
                    && (n = in.read(head, total,
                            head.length - total)) > 0) {
                total += n;
            }
            if (total < 20 || head[0] != 0x7f
                    || head[1] != 'E' || head[2] != 'L'
                    || head[3] != 'F') {
                return -1;
            }
            return (head[18] & 0xff)
                    | ((head[19] & 0xff) << 8);
        } catch (Exception e) {
            return -1;
        } finally {
            if (in != null) {
                try { in.close(); } catch (Exception e) {}
            }
        }
    }

    private static void install(Context ctx, File tools,
            BuildEngine.Listener log) throws Exception {
        File marker = new File(tools, ".sdk-host-tools-ok");
        marker.delete();
        File lib = new File(tools, "lib");
        lib.mkdirs();
        binDir(tools).mkdirs();
        log.onLog(EngineTexts.t("s_tx_eng_228",
                "  ferramentas ARM do build-tools"
                        + " (aidl/aapt/zipalign, {0} pacotes)",
                PACKAGES.length));
        List<String> failed = new ArrayList<String>();
        String aidlVersion = null;
        for (String name : PACKAGES) {
            try {
                String version = installPackage(
                        ctx, tools, lib, name, log);
                if ("aidl".equals(name)) {
                    aidlVersion = version;
                }
            } catch (Exception e) {
                // Isolado como no git: o resto instala e o
                // erro final nomeia so o que faltou; o
                // cache segura o que ja baixou.
                failed.add(name);
                log.onLog("  " + name
                        + " (ferramenta do build-tools)"
                        + " falhou: "
                        + ToolchainFiles.shortReason(e)
                        + "; seguindo com os demais");
            }
        }
        if (!failed.isEmpty()) {
            throw new IllegalStateException(
                    "ferramentas ARM nao instalaram: "
                    + NativeLibsInstall.join(failed));
        }
        for (String tool : TOOLS) {
            ToolchainFiles.require(
                    new File(binDir(tools), tool), 10000,
                    tool + " ARM");
            new File(binDir(tools), tool)
                    .setExecutable(true);
        }
        NativeBin.pruneSystemShadowLibs(lib);
        Files.writeText(marker,
                aidlVersion == null ? "ok" : aidlVersion);
        if (!hostToolsOk(tools)) {
            marker.delete();
            throw new IllegalStateException(
                    "ferramentas ARM incompletas (.so"
                    + " faltando): "
                    + NativeLibsInstall.join(
                            missingLibs(tools)));
        }
        TermuxPackages.clearDebCache(tools, PACKAGES);
    }

    /**
     * Copia os ARM por cima dos x86_64 do build-tools,
     * mesmo criterio do aapt2: tamanho diferente copia,
     * igual nao toca (build seguinte nao reescreve).
     */
    static void applyTo(File tools,
            File buildTools) throws Exception {
        for (String tool : TOOLS) {
            File arm = new File(binDir(tools), tool);
            if (!ToolchainFiles.ok(arm, 10000)) continue;
            File dest = new File(buildTools, tool);
            // Criterio e arquitetura, nao tamanho: x86_64
            // no destino sempre sai, ARM igual nao toca.
            if (!ToolchainFiles.ok(dest, 10000)
                    || elfMachine(dest) != 183
                    || dest.length() != arm.length()) {
                Files.copy(arm, dest);
            }
            if (dest.isFile() && !dest.canExecute()) {
                dest.setExecutable(true);
            }
        }
    }

    /** Baixa e instala um pacote; devolve a versao. */
    private static String installPackage(Context ctx,
            File tools, File lib, String name,
            BuildEngine.Listener log) throws Exception {
        TermuxPackages.Deb deb = TermuxPackages.downloadDeb(
                tools, name, name,
                "aidl".equals(name) || "aapt".equals(name)
                        ? "Termux"
                        : "biblioteca do aidl/aapt",
                log);
        File dataTar = GradleArchive.extractDebData(
                deb.file, tools);
        InputStream xz = GradleArchive.openXz(
                ctx, tools, dataTar, log);
        File staging = new File(tools,
                "sdk-host-tools-staging");
        Files.deleteRecursive(staging);
        staging.mkdirs();
        try {
            GradleArchive.untar(xz, staging);
            dataTar.delete();
            File usr = new File(staging,
                    "data/data/com.termux/files/usr");
            File usrBin = new File(usr, "bin");
            for (String tool : TOOLS) {
                File bin = new File(usrBin, tool);
                if (bin.isFile()) {
                    File dest = new File(binDir(tools),
                            tool);
                    dest.delete();
                    Files.copy(bin, dest);
                    dest.setExecutable(true);
                }
            }
            ToolchainFiles.installSharedLibs(
                    new File(usr, "lib"), lib, false, name);
        } finally {
            Files.deleteRecursive(staging);
        }
        return deb.version;
    }
}
