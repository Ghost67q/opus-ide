package com.opus.engine.buildgradler;

import com.opus.engine.EngineTexts;
import com.opus.engine.ProjectConfig;
import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Comando do cliente Gradle: linker64 + java do JDK
 * escolhido, VFORK, heap, aapt2 ARM via -P e
 * gradle.properties, toolchain so local, trust store
 * JKS oficial no daemon e flags do projeto.
 */
final class GradleCommand {

    private GradleCommand() {}

    static ProcessBuilder create(GradleBuildPlan plan)
            throws Exception {
        List<String> command = new ArrayList<String>();
        // Android bloqueia executar binario da pasta do app;
        // o linker do sistema executa sem esse bloqueio.
        command.add("/system/bin/linker64");
        command.add(new File(plan.jdk, "bin/java").getAbsolutePath());
        // Heap efetivo: maior entre config da IDE, -Xmx
        // do gradle.properties do projeto e heap aprendido
        // de OOM anterior, limitado pela RAM do aparelho.
        // Antes a config (1024) vencia o -Xmx4096m do
        // projeto via -Dorg.gradle.jvmargs e o D8 morria
        // com OutOfMemoryError dexando jar grande.
        String projectJvmArgs = GradleHeap.projectJvmArgs(plan.sourceRoot);
        if (GradleProperties.hasStrayBackslash(projectJvmArgs)) {
            plan.log.onLog(EngineTexts.t("s_tx_eng_203", "  barra invertida solta removida dos argumentos do Gradle"));
        }
        int projectHeap = GradleHeap.parseXmxMb(projectJvmArgs);
        GradleRunState.projectJvmExtra = GradleHeap.stripXmx(projectJvmArgs);
        int ramMb = GradleHeap.totalRamMb(plan.ctx);
        GradleRunState.heapCapMb = GradleHeap.heapCapMb(ramMb);
        GradleRunState.heapLearnedFile = new File(plan.tools, "heap-"
                + Integer.toHexString(plan.sourceRoot
                        .getAbsolutePath().hashCode())
                + ".txt");
        int learnedHeap = GradleHeap.readLearnedHeap(GradleRunState.heapLearnedFile);
        int configHeap = Math.max(256,
                plan.project.config.gradleHeapMb);
        int heap = GradleHeap.chooseHeapMb(configHeap, projectHeap,
                learnedHeap, ramMb);
        GradleRunState.currentHeapMb = heap;
        GradleRunState.heapWorkDir = plan.work;
        GradleRunState.oomRetried = false;
        GradleRunState.resolutionRetried = false;
        GradleRunState.nativeOutputRetried = false;
        String heapSource = learnedHeap >= projectHeap
                && learnedHeap >= configHeap && learnedHeap > 0
                ? "aprendido de OOM anterior"
                : projectHeap > configHeap
                ? "gradle.properties do projeto"
                : "config da IDE";
        int wantedHeap = Math.max(configHeap,
                Math.max(projectHeap, learnedHeap));
        if (heap < wantedHeap
                || "aprendido de OOM anterior".equals(heapSource)) {
            plan.log.onLog(EngineTexts.t("s_tx_eng_10", "  heap do daemon: {0} MB ({1}{2})", heap, heapSource,
                    heap < wantedHeap ? ", RAM " + ramMb + " MB" : ""));
        }
        command.add("-Xmx" + heap + "m");
        // Cliente e processo curto (so fala com o daemon):
        // JIT nivel 1 sobe mais rapido. O daemon mantem o
        // JIT completo (org.gradle.jvmargs sem isto).
        command.add("-XX:TieredStopAtLevel=1");
        command.add("-Dfile.encoding=UTF-8");
        // Spawn helper do JDK nao executa no app; VFORK
        // usa execve direto, que o shim redireciona.
        command.add("-Djdk.lang.Process.launchMechanism=VFORK");
        command.add("-Djava.io.tmpdir="
                + plan.ctx.getCacheDir().getAbsolutePath());
        command.add("-Duser.home=" + plan.tools.getAbsolutePath());
        command.add("-cp");
        command.add(new File(plan.gradle,
                "lib/gradle-launcher-" + plan.gradleVersion + ".jar")
                .getAbsolutePath());
        command.add("org.gradle.launcher.GradleMain");
        command.add("-Djdk.lang.Process.launchMechanism=VFORK");
        // O AGP le android.aapt2FromMavenOverride como
        // propriedade de PROJETO. Como -D de sistema ou
        // systemProp.* ele ignora e baixa o aapt2 x86_64 do
        // Maven, que nao executa no aparelho. Canais certos:
        // gradle.properties (sem prefixo) do gradle-home e da
        // copia de trabalho + -P na linha de comando.
        plan.aapt2Path = plan.armAapt2.getAbsolutePath();
        // Toolchain so local: registra os JDKs instalados
        // da IDE (17 e 21, cache por versao) como
        // instalacoes conhecidas e desliga o auto-download:
        // daemon roda no JDK escolhido pra este projeto e
        // toolchain pedindo o outro resolve local. Baixar
        // JDK (foojay) no Android morre mascarado: o
        // provisioning pede o servico nativo SystemInfo,
        // que nao existe no bionic, e a causa real some.
        // Vale no gradle-home e na copia de trabalho (a
        // fonte do usuario nao e tocada).
        String jdkPaths = GradleToolchain
                .installedJdkPaths(plan.tools);
        if (jdkPaths.isEmpty()) {
            jdkPaths = plan.jdk.getAbsolutePath();
        }
        String prop = "android.aapt2FromMavenOverride="
                + plan.aapt2Path + "\n"
                + "org.gradle.java.installations.paths="
                + jdkPaths + "\n"
                + "org.gradle.java.installations.auto-download"
                + "=false\n";
        try {
            File homeProps = new File(plan.tools,
                    "gradle-home/gradle.properties");
            homeProps.getParentFile().mkdirs();
            GradleRunState.gradleHomeDir = plan.tools;
            GradleWorkCopy.writeOverride(homeProps, prop, false);
            // Copia de trabalho: gerada da fonte numa
            // escrita so, junto do jvmargs efetivo
            // (abaixo). Escrever override aqui e jvmargs
            // depois, sobre arquivo recopiado pelo sync,
            // oscilava o gradle.properties da copia a
            // cada build.
        } catch (Exception e) {
            plan.log.onLog("  aviso: override do aapt2/"
                    + "toolchain nao gravado ("
                    + e.getMessage() + "); build segue e"
                    + " pode baixar aapt2 nao-ARM");
        }
        for (String gradleTask : plan.gradleTasks) {
            command.add(gradleTask);
        }
        command.add("-Pandroid.aapt2FromMavenOverride="
                + plan.aapt2Path);
        // Trust store explicito no cacerts JKS oficial que
        // ensureTrustStore instalou e verificou (rede direta,
        // sem proxy). Sem ele o daemon nao resolve plugin.
        File trustStore = new File(plan.jdk, "lib/security/cacerts");
        String trustArgs = " -Djavax.net.ssl.trustStore="
                + trustStore.getAbsolutePath()
                + " -Djavax.net.ssl.trustStoreType=JKS"
                + " -Djavax.net.ssl.trustStorePassword=changeit";
        String proxyArgs = trustArgs;
        // Correcao de processador glibc (marcador): props
        // do loader oficial do sqlite-jdbc apontando pra
        // .so Android extraida do artefato oficial. Vai
        // no jvmargs do daemon e no JAVA_TOOL_OPTIONS
        // (cliente/daemon/worker/kapt), caminho estavel
        // em tools/ pra nao trocar daemon a cada build.
        String nativeFixProps = "";
        File nativeFixInitScript = null;
        if (GradleRunState.nativeFixApplied) {
            File nativeDir = GradleToolchain
                    .ensureSqliteAndroidNative(plan.tools, plan.log);
            nativeFixProps = GradleNativeFix.sqliteNativeProps(nativeDir,
                    plan.ctx.getCacheDir());
            nativeFixInitScript =
                    GradleNativeFix.writeProcessorNativeInitScript(plan.tools);
        }
        // Args do projeto preservados (metaspace, GC,
        // encoding, flags) antes dos nossos, que vencem
        // no que e do ambiente (VFORK, tmpdir, home, TLS).
        // A copia de trabalho recebe o jvmargs efetivo:
        // fonte intacta, daemon enxerga o mesmo nos dois
        // canais (-D e gradle.properties da copia).
        String daemonJvmArgs = "-Xmx" + heap + "m"
                + (GradleRunState.projectJvmExtra.isEmpty() ? ""
                        : " " + GradleRunState.projectJvmExtra)
                + " -Dfile.encoding=UTF-8"
                + " -Djdk.lang.Process.launchMechanism=VFORK"
                + " -Djava.io.tmpdir="
                + plan.ctx.getCacheDir().getAbsolutePath()
                + " -Duser.home=" + plan.tools.getAbsolutePath()
                + proxyArgs
                + (nativeFixProps.isEmpty() ? ""
                        : " " + nativeFixProps);
        try {
            // Forma final da copia, da fonte: props do
            // usuario + override + jvmargs efetivo,
            // proxy fora, writeIfChanged. Sem mudanca
            // real, arquivo e mtime ficam: daemon
            // reaproveitado nao reconfigura a toa.
            GradleWorkCopy.writeWorkGradleProperties(
                    plan.sourceRoot, plan.work, prop,
                    "org.gradle.jvmargs=" + daemonJvmArgs);
        } catch (Exception e) {
            plan.log.onLog("  aviso: gradle.properties da"
                    + " copia nao gerado (" + e.getMessage()
                    + "); vale o -D da linha de comando");
        }
        command.add("-Dorg.gradle.jvmargs=" + daemonJvmArgs);
        // Workers multiplicam memoria (dexing paralelo
        // em processo/heap proprio): teto pela RAM, sem
        // limitar quem ja esta abaixo dele.
        int workersWanted = Math.max(1,
                plan.project.config.gradleWorkers);
        int workers = Math.min(workersWanted,
                GradleHeap.workersCap(ramMb));
        if (workers < workersWanted) {
            plan.log.onLog(EngineTexts.t("s_tx_eng_193", "  workers: {0} -> {1} (RAM)", workersWanted,
                    workers));
        }
        command.add("-Dorg.gradle.workers.max=" + workers);
        command.add("--console=plain");
        ProjectConfig cfg = plan.project.config;
        if (cfg.gradleStacktrace) command.add("--stacktrace");
        if (cfg.gradleInfo) command.add("--info");
        if (cfg.gradleOffline) {
            command.add("--offline");
            // Offline invisivel no log transformava
            // artefato fora do cache em "plugin nao
            // encontrado nos repositorios", sem causa.
            plan.log.onLog(EngineTexts.t("s_tx_eng_211",
                    "  offline ligado (--offline): sem download de plugin/dependencia"));
        }
        if (cfg.gradleParallel) command.add("--parallel");
        if (cfg.gradleFlags != null
                && !cfg.gradleFlags.trim().isEmpty()) {
            if (GradleProperties.hasStrayBackslash(
                    cfg.gradleFlags)) {
                plan.log.onLog(EngineTexts.t("s_tx_eng_203", "  barra invertida solta removida dos argumentos do Gradle"));
            }
            String flags = GradleProperties
                    .sanitizeJvmArgs(cfg.gradleFlags.trim());
            if (!flags.isEmpty()) {
                for (String flag : flags.split("\\s+")) {
                    if (!flag.isEmpty()) command.add(flag);
                }
            }
        }
        // Depois das flags do usuario: toolchain nunca
        // baixa JDK no aparelho, nem se a flag pedir.
        command.add("-Dorg.gradle.java.installations.paths="
                + jdkPaths);
        command.add("-Dorg.gradle.java.installations"
                + ".auto-download=false");
        command.add("-Pkotlin.compiler.execution.strategy"
                + "=in-process");
        // pluginManagement padrao (portal + google +
        // mavenCentral) pra build que nao declara
        // repositorio de plugin -- raiz, composite/
        // included e buildSrc, via init script. Quem
        // declara nao e tocado. Sem isto, included
        // build sem pluginManagement so busca no
        // portal e plugin que existe no mavenCentral
        // vira "nao encontrado" se o portal falha ou
        // fica em cache negativo.
        try {
            File pluginReposInit = GradlePluginRepos
                    .writeInitScript(plan.tools);
            command.add("--init-script");
            command.add(pluginReposInit
                    .getAbsolutePath());
        } catch (Exception e) {
            plan.log.onLog(EngineTexts.t("s_tx_eng_210",
                    "  aviso: repositorios de plugin padrao nao aplicados ({0})",
                    e.getMessage()));
        }
        // ABIs e assinatura configuradas nas
        // Configuracoes de build (mesma configuracao do
        // motor nativo), via init script: sem selecao e
        // sem keystore custom, nada e aplicado.
        plan.signPropsFile = GradleIdeInit.apply(plan,
                command);
        if (nativeFixInitScript != null) {
            command.add("--init-script");
            command.add(nativeFixInitScript
                    .getAbsolutePath());
        }
        command.add("-p");
        command.add(plan.work.getAbsolutePath());
        plan.builder = new ProcessBuilder(command);
        GradleEnvironment.apply(plan, nativeFixProps);
        return plan.builder;
    }
}
