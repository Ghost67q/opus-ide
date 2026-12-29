package com.opus.engine.buildgradler;

import com.opus.engine.BuildEngine;
import com.opus.engine.EngineTexts;
import com.opus.engine.Toolchain;

import android.content.Context;

import java.io.File;

/**
 * Preflight da configuracao inicial: nomeia cada peca
 * e o que falta/quebrou antes de chamar o Gradle; o
 * reparo (download/reinstalacao) vem logo em seguida
 * nos ensure*. aapt2 ARM ausente falha aqui, antes de
 * baixar SDK a toa.
 */
final class ToolchainPreflight {

    private ToolchainPreflight() {}

    static void preflight(Context ctx, File tools,
            String gradleVersion, int jdkVersion,
            String agpVersion, int compileSdk, int minor,
            String buildToolsVersion,
            BuildEngine.Listener log) {
        File sdkRoot = new File(tools, "sdk");
        File armAapt2 = Toolchain.aapt2(ctx);
        boolean aapt2Ok = armAapt2 != null
                && ToolchainFiles.ok(armAapt2, 10000);
        boolean jdkReady = JdkInstall.jdkOk(tools, jdkVersion);
        boolean gradleReady = GradleDistribution.gradleOk(
                tools, gradleVersion);
        boolean platformReady = SdkInstall.platformDir(
                sdkRoot, compileSdk, minor) != null;
        boolean buildToolsReady = SdkInstall.buildToolsValid(
                new File(sdkRoot,
                        "build-tools/" + buildToolsVersion));
        boolean gitReady = GitInstall.gitOk(tools);
        if (jdkReady && gradleReady && platformReady
                && buildToolsReady && gitReady && aapt2Ok) {
            log.onLog(EngineTexts.t("s_tx_eng_49", "  ferramentas Gradle prontas"));
        } else {
            // Faltando peca: nomeia cada uma e o que vai
            // baixar, antes de baixar.
            log.onLog(EngineTexts.t("s_tx_eng_50", "  configuracao inicial:") + " JDK "
                    + jdkVersion + " " + state(jdkReady)
                    + " \u00b7 Gradle " + gradleVersion + " "
                    + state(gradleReady)
                    + " \u00b7 AGP " + (agpVersion == null
                            ? EngineTexts.t("s_tx_eng_3", "nao detectado") : agpVersion)
                    + " \u00b7 platform " + compileSdk
                    + (minor > 0 ? "." + minor : "") + " "
                    + state(platformReady)
                    + " \u00b7 build-tools " + buildToolsVersion
                    + " " + state(buildToolsReady)
                    + " \u00b7 git " + state(gitReady)
                    + " \u00b7 aapt2 ARM " + state(aapt2Ok));
        }
        if (!aapt2Ok) {
            throw new IllegalStateException(
                    EngineTexts.t("s_tx_eng_52", "aapt2 ARM nao baixado; rode o setup da IDE"));
        }
    }

    private static String state(boolean ready) {
        return ready ? "ok"
                : EngineTexts.t("s_tx_eng_53", "baixando");
    }
}
