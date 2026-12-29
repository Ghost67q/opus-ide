package com.opus.engine.buildgradler;

import com.opus.engine.BuildEngine;
import java.io.File;
import java.util.List;

/**
 * Correcao de processador com nativo glibc: props do
 * loader oficial do sqlite-jdbc, init script que sobe
 * a versao no classpath de processador e aplicacao no
 * builder que ja falhou.
 */
final class GradleNativeFix {

    private GradleNativeFix() {}

    /** Props oficiais do loader do sqlite-jdbc. */
    static String sqliteNativeProps(File nativeDir,
            File tmpDir) {
        return "-Dorg.sqlite.lib.path="
                + nativeDir.getAbsolutePath()
                + " -Dorg.sqlite.lib.name=libsqlitejdbc.so"
                + " -Dorg.sqlite.tmpdir="
                + tmpDir.getAbsolutePath();
    }

    /**
     * Init script da correcao, fora da copia de trabalho
     * (tools/, sobrevive a sync e nao polui o projeto).
     * So classpath de processador: sobe sqlite-jdbc
     * antigo (< 3.41.2.2, sem .so Android aarch64) pra
     * versao que o Room atual adota e que traz o nativo
     * bionic no jar. Runtime/implementation intocados:
     * o APK nao muda. mavenCentral ao fim dos repos
     * (projeto antigo pode so declarar google/jcenter);
     * com FAIL_ON_PROJECT_REPOS a adicao falha e e
     * ignorada, sem derrubar a configuracao.
     */
    static File writeProcessorNativeInitScript(
            File tools) throws Exception {
        File script = new File(tools,
                "opus-processor-native.init.gradle");
        String content =
                "// Gerado pela Opus IDE: processador com"
                + " nativo glibc no Android.\n"
                + "def opusVersionLess = { String a,"
                + " String b ->\n"
                + "    def pa = a.split('\\\\.')"
                + ".collect { it.replaceAll('[^0-9].*', '')"
                + " ?: '0' }\n"
                + "    def pb = b.split('\\\\.')"
                + ".collect { it.replaceAll('[^0-9].*', '')"
                + " ?: '0' }\n"
                + "    for (int i = 0;"
                + " i < Math.max(pa.size(), pb.size());"
                + " i++) {\n"
                + "        int va = i < pa.size()"
                + " ? pa[i].toInteger() : 0\n"
                + "        int vb = i < pb.size()"
                + " ? pb[i].toInteger() : 0\n"
                + "        if (va != vb) return va < vb\n"
                + "    }\n"
                + "    return false\n"
                + "}\n"
                + "allprojects {\n"
                + "    afterEvaluate {\n"
                + "        try { repositories"
                + " { mavenCentral() } }"
                + " catch (Exception ignored) {}\n"
                + "    }\n"
                + "    configurations.configureEach"
                + " { cfg ->\n"
                + "        def n = cfg.name"
                + ".toLowerCase()\n"
                + "        if (n.contains('annotationprocessor')"
                + " || n.contains('kapt')"
                + " || n.contains('ksp')) {\n"
                + "            cfg.resolutionStrategy"
                + ".eachDependency { d ->\n"
                + "                if (d.requested.group"
                + " == 'org.xerial'"
                + " && d.requested.name"
                + " == 'sqlite-jdbc'"
                + " && d.requested.version != null"
                + " && opusVersionLess("
                + "d.requested.version, '3.41.2.2')) {\n"
                + "                    d.useVersion("
                + "'3.41.2.2')\n"
                + "                    d.because('Opus:"
                + " sqlite-jdbc antigo so traz nativo"
                + " glibc; 3.41.2.2 traz o Android"
                + " (bionic)')\n"
                + "                }\n"
                + "            }\n"
                + "        }\n"
                + "    }\n"
                + "}\n";
        GradleWorkCopy.writeIfChanged(script, content);
        return script;
    }

    /**
     * Liga a correcao no builder que ja falhou: init
     * script antes do -p (sem duplicar), props no
     * JAVA_TOOL_OPTIONS e daemon encerrado (o velho tem
     * env/classpath velhos e pode ter cacheado o erro
     * de inicializacao da classe do processador).
     */
    static void applyProcessorNativeFix(
            ProcessBuilder builder,
            BuildEngine.Listener log) throws Exception {
        File tools = GradleRunState.nativeFixToolsDir;
        File nativeDir = GradleToolchain
                .ensureSqliteAndroidNative(tools, log);
        String props = GradleNativeFix.sqliteNativeProps(nativeDir,
                GradleRunState.nativeFixTmpDir);
        List<String> cmd = builder.command();
        File script = GradleNativeFix.writeProcessorNativeInitScript(tools);
        if (!cmd.contains(script.getAbsolutePath())) {
            int at = cmd.indexOf("-p");
            cmd.add(at < 0 ? cmd.size() : at,
                    script.getAbsolutePath());
            cmd.add(at < 0 ? cmd.size() - 1 : at,
                    "--init-script");
        }
        String toolOptions = builder.environment()
                .get("JAVA_TOOL_OPTIONS");
        if (toolOptions == null) toolOptions = "";
        if (!toolOptions.contains("org.sqlite.lib.path")) {
            builder.environment().put("JAVA_TOOL_OPTIONS",
                    (toolOptions + " " + props).trim());
        }
        GradleProcessControl.killDaemons();
        GradleRunState.nativeFixApplied = true;
    }
}
