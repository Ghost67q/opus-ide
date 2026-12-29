package com.opus.engine.buildgradler;

import com.opus.engine.BuildEngine;

import android.content.Context;

import java.io.File;
import java.util.List;

/**
 * Fachada da preparacao das ferramentas do Gradle.
 * Cada responsabilidade mora no seu arquivo, esta
 * classe so delega mantendo a API que o GradleEngine
 * ja chama:
 *
 * - GradleDistribution: distribuicao oficial e o pool
 *   de versoes em cache da faixa compativel.
 * - SdkManifest + SdkInstall: platform/build-tools do
 *   manifesto oficial do Google, package.xml, licencas
 *   e aapt2 ARM.
 * - JdkInstall: JDK 17/21 e cacerts JKS do Termux.
 * - NativeLibsInstall: fecho de .so do JDK.
 * - GitInstall: git + fecho de .so, pager opcional.
 * - SqliteNative: .so Android do sqlite-jdbc.
 * - TermuxPackages: pacotes Termux resolvidos pelo
 *   indice (Packages), sem URL com versao pinada --
 *   o pool e rolante e versao antiga sai dele (404).
 * - ToolchainPreflight: nomeia o que falta antes de
 *   baixar. ToolchainFiles: pecas compartilhadas.
 */
final class GradleToolchain {

    private GradleToolchain() {}

    static File ensureGradle(File tools, String version,
            BuildEngine.Listener log) throws Exception {
        return GradleDistribution.ensureGradle(
                tools, version, log);
    }

    static List<String> cachedGradleVersions(File tools) {
        return GradleDistribution.cachedGradleVersions(tools);
    }

    static void preflight(Context ctx, File tools,
            String gradleVersion, int jdkVersion,
            String agpVersion, int compileSdk, int minor,
            String buildToolsVersion,
            BuildEngine.Listener log) {
        ToolchainPreflight.preflight(ctx, tools, gradleVersion,
                jdkVersion, agpVersion, compileSdk, minor,
                buildToolsVersion, log);
    }

    static File ensureSdk(Context ctx, File tools,
            int compileSdk, int minor,
            String buildToolsVersion,
            BuildEngine.Listener log) throws Exception {
        return SdkInstall.ensureSdk(ctx, tools, compileSdk,
                minor, buildToolsVersion, log);
    }

    static File jdkDir(File tools, int version) {
        return JdkInstall.jdkDir(tools, version);
    }

    static boolean jdkOk(File tools, int version) {
        return JdkInstall.jdkOk(tools, version);
    }

    static File ensureJdk(Context ctx, File tools, int version,
            BuildEngine.Listener log) throws Exception {
        return JdkInstall.ensureJdk(ctx, tools, version, log);
    }

    static String installedJdkPaths(File tools) {
        return JdkInstall.installedJdkPaths(tools);
    }

    static void ensureNativeLibs(Context ctx, File tools,
            BuildEngine.Listener log) throws Exception {
        NativeLibsInstall.ensureNativeLibs(ctx, tools, log);
    }

    static void ensureTrustStore(Context ctx, File tools,
            File jdk, BuildEngine.Listener log)
            throws Exception {
        JdkInstall.ensureTrustStore(ctx, tools, jdk, log);
    }

    static boolean gitOk(File tools) {
        return GitInstall.gitOk(tools);
    }

    static File ensureGit(Context ctx, File tools,
            BuildEngine.Listener log) throws Exception {
        return GitInstall.ensureGit(ctx, tools, log);
    }

    static File ensureSqliteAndroidNative(File tools,
            BuildEngine.Listener log) throws Exception {
        return SqliteNative.ensureSqliteAndroidNative(
                tools, log);
    }

    static File firstDirectory(File dir) {
        return ToolchainFiles.firstDirectory(dir);
    }

    static String packageName(String path) {
        return ToolchainFiles.packageName(path);
    }

    static boolean isSharedLibrary(String name) {
        return ToolchainFiles.isSharedLibrary(name);
    }

    static void markExecutable(File dir) {
        ToolchainFiles.markExecutable(dir);
    }
}
