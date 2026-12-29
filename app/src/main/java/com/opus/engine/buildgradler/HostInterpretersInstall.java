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
 * Interpretadores host nativos: script de SDK/NDK/plugin
 * com shebang padrao (#!/usr/bin/env bash, #!/bin/bash)
 * precisa do interpretador no PATH do daemon — sem bash,
 * o ndk-build morria na linha 3 com "build/ndk-build: No
 * such file or directory" (exit 126), cara de arquivo
 * ausente sendo interpretador ausente. bash ARM oficial
 * do Termux (fecho NEEDED conferido: readline, ncurses,
 * libandroid-support, libiconv) em tools/interpreters/bin,
 * libs em tools/lib. Junto vai o wrapper uname/arch: o
 * host que o build enxerga e linux-x86_64 (e a
 * arquitetura das ferramentas que SDK/NDK entregam e o
 * emulador executa); script que detecta host pra
 * escolher prebuilt (ndk-build: HOST_TAG) precisa desse
 * valor, nao do aarch64 do aparelho.
 */
final class HostInterpretersInstall {

    private HostInterpretersInstall() {}

    private static final String[] PACKAGES = {
        "bash", "readline", "ncurses",
        "libandroid-support", "libiconv",
    };

    private static final String UNAME =
            "#!/system/bin/sh\n"
            + "# Host apresentado como Linux x86_64: e a\n"
            + "# arquitetura das ferramentas host que\n"
            + "# SDK/NDK/plugin trazem e que o emulador\n"
            + "# executa. Script que detecta host pra\n"
            + "# escolher prebuilt (ndk-build: HOST_TAG)\n"
            + "# precisa desse valor.\n"
            + "s=Linux; m=x86_64; r=6.1.0; v=\"#1 SMP\";"
            + " n=localhost; o=GNU/Linux\n"
            + "if [ $# -eq 0 ]; then echo \"$s\"; exit 0; fi\n"
            + "out=\"\"\n"
            + "for a in \"$@\"; do\n"
            + "  case \"$a\" in\n"
            + "    -a|--all)"
            + " out=\"$s $n $r $v $m $m $m $o\";;\n"
            + "    -s|--kernel-name) out=\"$out $s\";;\n"
            + "    -m|--machine|-p|--processor"
            + "|-i|--hardware-platform) out=\"$out $m\";;\n"
            + "    -r|--kernel-release) out=\"$out $r\";;\n"
            + "    -v|--kernel-version) out=\"$out $v\";;\n"
            + "    -n|--nodename) out=\"$out $n\";;\n"
            + "    -o|--operating-system) out=\"$out $o\";;\n"
            + "    -*) ;;\n"
            + "    *) out=\"$out $s\";;\n"
            + "  esac\n"
            + "done\n"
            + "echo ${out# }\n";

    private static final String ARCH =
            "#!/system/bin/sh\n"
            + "echo x86_64\n";

    static File binDir(File tools) {
        return new File(tools, "interpreters/bin");
    }

    static boolean interpretersOk(File tools) {
        File lib = new File(tools, "lib");
        return new File(tools, ".interpreters-ok").isFile()
                && ToolchainFiles.ok(
                        new File(binDir(tools), "bash"),
                        100000)
                && ToolchainFiles.ok(
                        new File(binDir(tools), "uname"), 100)
                && ToolchainFiles.ok(
                        new File(binDir(tools), "arch"), 10)
                && ToolchainFiles.ok(new File(lib,
                        "libreadline.so.8"), 10000)
                && ToolchainFiles.ok(new File(lib,
                        "libncursesw.so.6"), 10000)
                && ToolchainFiles.ok(new File(lib,
                        "libiconv.so"), 10000)
                && ToolchainFiles.ok(new File(lib,
                        "libandroid-support.so"), 1000);
    }

    /**
     * Garante bash + uname na preparacao, antes do build.
     * Falha nao derruba projeto que nao precisa: aviso
     * nomeado e quem precisa (feature scan) decide.
     */
    static boolean ensure(Context ctx, File tools,
            BuildEngine.Listener log) {
        if (interpretersOk(tools)) return true;
        try {
            install(ctx, tools, log);
            return interpretersOk(tools);
        } catch (Exception e) {
            log.onLog(EngineTexts.t("s_tx_eng_236",
                    "  aviso: interpretadores host (bash)"
                            + " nao instalados: {0}; script"
                            + " com shebang bash pode falhar",
                    ToolchainFiles.shortReason(e)));
            return false;
        }
    }

    private static void install(Context ctx, File tools,
            BuildEngine.Listener log) throws Exception {
        new File(tools, ".interpreters-ok").delete();
        File lib = new File(tools, "lib");
        lib.mkdirs();
        binDir(tools).mkdirs();
        log.onLog(EngineTexts.t("s_tx_eng_235",
                "  interpretadores host (bash, {0} pacotes)",
                PACKAGES.length));
        List<String> failed = new ArrayList<String>();
        for (String name : PACKAGES) {
            try {
                installPackage(ctx, tools, lib, name, log);
            } catch (Exception e) {
                failed.add(name);
                log.onLog("  " + name
                        + " (interpretadores host) falhou: "
                        + ToolchainFiles.shortReason(e)
                        + "; seguindo com os demais");
            }
        }
        if (!failed.isEmpty()) {
            throw new IllegalStateException(
                    "interpretadores host nao instalaram: "
                    + NativeLibsInstall.join(failed));
        }
        ToolchainFiles.require(
                new File(binDir(tools), "bash"), 100000,
                "bash");
        writeWrapper(new File(binDir(tools), "uname"),
                UNAME);
        writeWrapper(new File(binDir(tools), "arch"), ARCH);
        NativeBin.pruneSystemShadowLibs(lib);
        Files.writeText(new File(tools, ".interpreters-ok"),
                "v1");
        if (!interpretersOk(tools)) {
            new File(tools, ".interpreters-ok").delete();
            throw new IllegalStateException(
                    "interpretadores host incompletos");
        }
        TermuxPackages.clearDebCache(tools, PACKAGES);
    }

    private static void writeWrapper(File file, String text)
            throws Exception {
        Files.writeText(file, text);
        file.setExecutable(true);
    }

    private static void installPackage(Context ctx,
            File tools, File lib, String name,
            BuildEngine.Listener log) throws Exception {
        TermuxPackages.Deb deb = TermuxPackages.downloadDeb(
                tools, name, name,
                "bash".equals(name)
                        ? "Termux" : "biblioteca do bash",
                log);
        File dataTar = GradleArchive.extractDebData(
                deb.file, tools);
        InputStream xz = GradleArchive.openXz(
                ctx, tools, dataTar, log);
        File staging = new File(tools,
                "interpreters-staging");
        Files.deleteRecursive(staging);
        staging.mkdirs();
        try {
            GradleArchive.untar(xz, staging);
            dataTar.delete();
            File usr = new File(staging,
                    "data/data/com.termux/files/usr");
            File bin = new File(usr, "bin/bash");
            if (bin.isFile()) {
                File dest = new File(binDir(tools), "bash");
                dest.delete();
                Files.copy(bin, dest);
                dest.setExecutable(true);
            }
            ToolchainFiles.installSharedLibs(
                    new File(usr, "lib"), lib, false, name);
        } finally {
            Files.deleteRecursive(staging);
        }
    }
}
