package com.opus.engine.buildgradler;

import com.opus.engine.BuildEngine;
import com.opus.engine.Models;
import android.content.Context;
import java.io.File;
import java.util.List;

/**
 * Fachada do motor Gradle nativo (buildgradler).
 * Modulos: GradleDetect, GradleSync, GradleToolchain,
 * GradleArchive e, do antigo GradleEngine monolito,
 * GradleBuildPrepare/GradleCommand/GradleEnvironment/
 * GradleBuild/GradlePackaging (fases), GradleRunner/
 * GradleOutput/GradleProcessControl/GradleRunState
 * (execucao), GradleHeap/GradleNativeFix (auto-config),
 * GradlePreviewTasks/GradlePreviewPaths/
 * GradlePreviewPackage/GradlePreviewZip/GradleDexScan
 * (preview enxuto), GradleDebugInject/
 * GradleDebugManifest/GradleModuleFiles (debug na copia),
 * GradleWorkCopy (copia de trabalho) e GradleInfoQuery.
 */
public final class GradleEngine {

    private GradleEngine() {}

    /** Snapshot of Gradle facts for MCP gradle_info. */
    public static final class Info {
        public boolean gradleProject;
        public String wrapperVersion;
        public String agpVersion;
        public int compileSdk;
        public int compileSdkMinor;
        public String buildToolsVersion;
        public String agpMinGradle;
        public int daemonCriteriaJdk;
        public int minDaemonJdk;
        public int maxDaemonJdk;
        public int chosenJdk;
        public boolean running;
        public boolean cancelRequested;
    }

    public static void cancelRunning() {
        GradleProcessControl.cancelRunning();
    }

    public static Info gradleInfo(File buildRoot) {
        return GradleInfoQuery.gradleInfo(buildRoot);
    }

    public static List<String> declaredDependencies(
            File buildRoot) {
        return GradleInfoQuery.declaredDependencies(buildRoot);
    }

    public static boolean isGradleProject(File dir) {
        return GradleInfoQuery.isGradleProject(dir);
    }

    public static Models.BuildResult build(Context ctx,
            Models.ProjectInfo project,
            BuildEngine.Listener log, boolean preview)
            throws Exception {
        return build(ctx, project, log, preview, false);
    }


    /**
     * forceFullPreview: preview com assembleDebug completo
     * forcado, sem caminho enxuto (rebuild automatico apos
     * preflight reprovar pacote com dex incompleto). Debug
     * injetado como no preview normal: preview=true mantem
     * task assembleDebug e a injecao no source set debug.
     */
    public static Models.BuildResult build(Context ctx,
            Models.ProjectInfo project,
            BuildEngine.Listener log, boolean preview,
            boolean forceFullPreview) throws Exception {
        return GradleBuild.build(ctx, project, log, preview,
                forceFullPreview);
    }

    public static void cleanWork(Context ctx, File projectDir) {
        GradleWorkCopy.cleanWork(ctx, projectDir);
    }

    // ---- Compatibilidade package-private ----
    // Fixtures e testes do pacote chamam estes nomes em
    // GradleEngine; a implementacao mora nos modulos.

    /** Scan de um dex coletado: crc (dedupe) + j$. */
    static final class DexScan {
        long crc;
        final java.util.Set<String> jRefs =
                new java.util.HashSet<String>();
        final java.util.Set<String> jDefined =
                new java.util.HashSet<String>();
    }

    static String[] previewLeanTasks(int agpMajor,
            boolean desugaring) {
        return GradlePreviewTasks.previewLeanTasks(agpMajor,
                desugaring);
    }

    static boolean isPreviewDexPath(String lower, int agpMajor) {
        return GradlePreviewPaths.isPreviewDexPath(lower,
                agpMajor);
    }

    static boolean isSyntheticsPath(String lower) {
        return GradlePreviewPaths.isSyntheticsPath(lower);
    }

    static boolean isPreviewSyntheticsArchive(String lower) {
        return GradlePreviewPaths.isPreviewSyntheticsArchive(
                lower);
    }

    static String syntheticsRejectReason(String lower) {
        return GradlePreviewPaths.syntheticsRejectReason(lower);
    }

    static boolean isPreviewResourcesAp(String lower) {
        return GradlePreviewPaths.isPreviewResourcesAp(lower);
    }

    static int previewAssetTier(String path) {
        return GradlePreviewPaths.previewAssetTier(path);
    }

    static String previewAssetRel(String path) {
        return GradlePreviewPaths.previewAssetRel(path);
    }

    static boolean coreLibraryDesugaringEnabled(File module) {
        return GradlePreviewTasks
                .coreLibraryDesugaringEnabled(module);
    }

    static int countSourceAssets(File module) {
        return GradlePreviewPackage.countSourceAssets(module);
    }

    static DexScan scanDex(File file) throws Exception {
        return GradleDexScan.scanDex(file);
    }

    static java.util.Set<String> jDollarRefs(byte[] data) {
        return GradleDexScan.jDollarRefs(data);
    }

    static java.util.Set<String> jDollarDefined(byte[] data) {
        return GradleDexScan.jDollarDefined(data);
    }

    static java.util.Set<String> missingJDollar(
            List<DexScan> scans) {
        return GradleDexScan.missingJDollar(scans);
    }

    static int heapCapMb(int ramMb) {
        return GradleHeap.heapCapMb(ramMb);
    }

    static int chooseHeapMb(int configMb, int projectMb,
            int learnedMb, int ramMb) {
        return GradleHeap.chooseHeapMb(configMb, projectMb,
                learnedMb, ramMb);
    }

    static int nextHeapMb(int heapMb, int capMb) {
        return GradleHeap.nextHeapMb(heapMb, capMb);
    }

    static int workersCap(int ramMb) {
        return GradleHeap.workersCap(ramMb);
    }

    static int parseXmxMb(String jvmArgs) {
        return GradleHeap.parseXmxMb(jvmArgs);
    }

    static String stripXmx(String jvmArgs) {
        return GradleHeap.stripXmx(jvmArgs);
    }

    // Reflexao das fixtures (lean-assets/native-fix)
    // procura estes privados em GradleEngine.
    private static File assemblePreviewPackage(File module,
            File out, int agpMajor,
            BuildEngine.Listener log) {
        return GradlePreviewPackage.assemblePreviewPackage(
                module, out, agpMajor, log);
    }

    private static File writeProcessorNativeInitScript(
            File tools) throws Exception {
        return GradleNativeFix
                .writeProcessorNativeInitScript(tools);
    }

    private static String sqliteNativeProps(File nativeDir,
            File tmpDir) {
        return GradleNativeFix.sqliteNativeProps(nativeDir,
                tmpDir);
    }

    static File workDir(File tools, File projectDir) {
        return GradleWorkCopy.workDir(tools, projectDir);
    }
}
