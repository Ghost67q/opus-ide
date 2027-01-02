package com.opus.engine;

import android.content.Context;

import com.android.tools.r8.CompilationMode;
import com.android.tools.r8.D8;
import com.android.tools.r8.D8Command;
import com.android.tools.r8.R8;
import com.android.tools.r8.R8Command;
import com.android.tools.r8.OutputMode;


import java.io.File;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;

/**
 * Fachada do motor de build da Opus IDE (etapas em com.opus.engine.build), 100% Java e dentro do próprio app.
 * Sem JavaScript, sem servidor, sem Termux.
 *
 * Pipeline:
 *   1. dependências do libs.json (Maven, em Java)
 *   2. recursos com o aapt2 nativo integrado (compile + link, gera R.java)
 *   3. Kotlin com K2JVMCompiler, se embutido (ver KotlinCompiler)
 *   4. Java com ECJ em processo (versão do Java configurável)
 *   5. dex com D8 em processo
 *   6. empacotamento com zipalign em Java (ApkPackager)
 *   7. assinatura com apksig em processo (debug.keystore integrada)
 */
public final class BuildEngine {

    public interface Listener {
        void onStep(String step, float fraction);
        void onLog(String line);
    }

    private static volatile boolean cancelled;

    public static void requestCancel() {
        cancelled = true;
        com.opus.engine.buildgradler.GradleEngine.cancelRunning();
    }

    public static void clearCancel() { cancelled = false; }

    public static boolean isCancelled() { return cancelled; }

    public static void checkCancelled() {
        if (cancelled) {
            throw new RuntimeException("Build cancelado");
        }
    }

    private BuildEngine() {}

    public static Models.BuildResult build(Context ctx, Models.ProjectInfo project,
                                           Listener listener) throws Exception {
        return buildInternal(ctx, project, listener, false,
                false);
    }

    /**
     * Build rapido do "Executar aqui": sem assinar, sem
     * zipalign e sem verificar APK (sandbox le direto).
     */
    public static Models.BuildResult buildPreview(Context ctx,
                                                  Models.ProjectInfo project,
                                                  Listener listener)
            throws Exception {
        return buildInternal(ctx, project, listener, true,
                false);
    }

    /**
     * Rebuild completo do preview (preflight reprovou o
     * pacote por dex incompleto): Gradle roda
     * assembleDebug completo, sem caminho enxuto, com debug
     * injetado como no preview; projeto nativo nao tem
     * caminho enxuto, entao e o buildPreview normal sem
     * reaproveitar o cache do preview (quem chama nao le a
     * chave/APK em cache pra decidir).
     */
    public static Models.BuildResult buildPreviewFull(
            Context ctx, Models.ProjectInfo project,
            Listener listener) throws Exception {
        return buildInternal(ctx, project, listener, true,
                true);
    }

    /**
     * Entrada unica de build (nativo, Gradle e biblioteca):
     * gera o id da execucao, captura a saida do console e
     * grava as fontes build/ide com o mesmo id, qualquer
     * que seja o motor. Antes so o motor nativo salvava o
     * log em arquivo; build Gradle sumia ao fechar a tela
     * e nenhuma fonte tinha como ser correlacionada.
     * O id entra no fim da primeira linha do console (sem
     * linha extra) e em cada registro da fonte ide.
     */
    private static Models.BuildResult buildInternal(
            Context ctx, Models.ProjectInfo project,
            Listener listener, boolean preview,
            boolean forceFullPreview) throws Exception {
        final String buildId = LogFormat.newSessionId("build");
        // Sessao unica: tela, notificacao e MCP leem o
        // mesmo estado/log; segundo build simultaneo e
        // recusado aqui nomeando o que esta rodando.
        final com.opus.engine.build.BuildSession.Session session =
                com.opus.engine.build.BuildSession.begin(
                        buildId, project, preview);
        final StringBuilder captured = new StringBuilder();
        final boolean[] tagged = new boolean[1];
        Listener capturing = new Listener() {
            @Override public void onStep(String step,
                                         float fraction) {
                com.opus.engine.build.BuildSession.step(
                        session, step, fraction);
                if (listener != null) {
                    listener.onStep(step, fraction);
                }
            }
            @Override public void onLog(String line) {
                if (line == null) return;
                String out = line;
                if (!tagged[0] && !line.startsWith("\r")
                        && !line.trim().isEmpty()) {
                    tagged[0] = true;
                    out = line + " " + LogFormat.tag(buildId);
                }
                if (out.startsWith("\r")) {
                    int cut = captured.lastIndexOf("\n",
                            Math.max(0, captured.length() - 2));
                    String last = captured.substring(
                            cut >= 0 ? cut + 1 : 0).trim();
                    boolean progress = last.startsWith("compilando ")
                            || last.startsWith("baixando ")
                            || last.startsWith(
                                    "compilação interrompida");
                    if (progress || last.isEmpty()) {
                        captured.setLength(cut >= 0 ? cut + 1 : 0);
                    }
                    captured.append(out.substring(1)).append('\n');
                } else {
                    captured.append(out).append('\n');
                }
                if (captured.length() > 200000) {
                    captured.delete(0, captured.length() - 200000);
                }
                com.opus.engine.build.BuildSession.log(
                        session, out);
                if (listener != null) listener.onLog(out);
            }
        };
        try {
            Models.BuildResult result = buildInternalRaw(ctx,
                    project, capturing, preview,
                    forceFullPreview);
            AndroidLogger.append(ctx, project.dir, "I", buildId,
                    "Build OK: " + project.config.name + " "
                            + project.config.versionName
                            + (result != null && result.apk != null
                                    ? " (" + Files.humanSize(
                                            result.apk.length())
                                            + ")"
                                    : ""));
            AndroidLogger.saveBuildLog(ctx, project.dir,
                    captured.toString());
            com.opus.engine.build.BuildSession.finish(
                    ctx, session, project, result);
            return result;
        } catch (Throwable t) {
            String message = com.opus.engine.build.BuildLog
                    .shortMessage(t.getMessage() == null
                            ? t.getClass().getSimpleName()
                            : t.getMessage());
            // Arquivo completo mesmo quando o motor so
            // lanca (Gradle/biblioteca): a linha ERRO final
            // entra no salvo; no console quem mostra e a
            // tela, uma vez (appendLog dedupe).
            if (captured.indexOf("ERRO: " + message) < 0) {
                captured.append(isCancelled()
                        ? "Build cancelado\n"
                        : "ERRO: " + message + "\n");
            }
            AndroidLogger.append(ctx, project.dir,
                    isCancelled() ? "W" : "E", buildId,
                    isCancelled() ? "Build cancelado"
                            : "Build falhou: " + message);
            AndroidLogger.saveBuildLog(ctx, project.dir,
                    captured.toString());
            com.opus.engine.build.BuildSession.fail(
                    session, message, isCancelled());
            if (t instanceof Exception) throw (Exception) t;
            throw new IllegalStateException(message, t);
        }
    }

    private static Models.BuildResult buildInternalRaw(
            Context ctx, Models.ProjectInfo project,
            Listener listener, boolean preview,
            boolean forceFullPreview) throws Exception {
        // Projeto Gradle/Android Studio: motor Gradle nativo,
        // sem conversao. Projeto nativo segue no motor da IDE.
        // Config velho dizendo nativo numa estrutura Gradle
        // (monorepo clonado antes da deteccao) se repara aqui
        // tambem, sem depender de passar pela lista.
        if (!project.config.gradle) {
            ProjectConfig detected = GithubImport.detectConfig(
                    project.dir, project.dir.getName());
            if (detected.gradle) {
                project.config.gradle = true;
                project.config.gradleRoot = detected.gradleRoot;
                project.config.gradleModule = detected.gradleModule;
            }
        }
        if (project.config.gradle
                || com.opus.engine.buildgradler.GradleEngine
                        .isGradleProject(project.buildRoot())) {
            return com.opus.engine.buildgradler.GradleEngine.build(ctx, project, listener,
                    preview, forceFullPreview);
        }
        if (forceFullPreview && listener != null) {
            listener.onLog("  preview: projeto sem Gradle;"
                    + " rebuild completo = buildPreview"
                    + " normal sem cache do preview (sem"
                    + " caminho enxuto pra desligar)");
        }
        long started = System.currentTimeMillis();
        ProjectConfig config = project.config;
        if (!"app".equals(config.kind)) {
            return com.opus.engine.build.LibraryStage.build(
                    ctx, project, config, listener);
        }
        ProjectManager.validate(config);
        File projectDir = project.dir;
        File appDir = project.appDir();
        File srcMain = project.srcMain();
        File manifest = new File(srcMain, "AndroidManifest.xml");
        if (!manifest.isFile()) {
            throw new IllegalStateException("AndroidManifest.xml não encontrado em "
                    + srcMain.getAbsolutePath());
        }

        // Execução 100% dentro do app: build/cache/gen/APK ficam na
        // pasta privada da IDE, nunca dentro do projeto no storage.
        File workDir = ProjectManager.projectWorkDir(ctx, projectDir);
        File buildDir = new File(workDir, "build");
        File cacheDir = new File(buildDir, "cache");
        File genDir = new File(buildDir, "gen");
        File outDir = ProjectManager.projectOutputsDir(ctx, projectDir);
        cacheDir.mkdirs();
        genDir.mkdirs();
        outDir.mkdirs();

        // Captura/id/arquivo: wrapper buildInternal. Aqui
        // so o cancelamento entre etapas.
        Listener log = new Listener() {
            @Override public void onStep(String step, float fraction) {
                checkCancelled();
                if (listener != null) listener.onStep(step, fraction);
            }
            @Override public void onLog(String line) {
                if (line != null && listener != null) {
                    listener.onLog(line);
                }
            }
        };

        try {
            com.opus.engine.build.BuildChecks.resetStages();
            // Cabecalho em 2 linhas: identidade + modo, e o
            // que muda decisao (tipo/Java/SDK). Motor, fonte
            // e pasta de execucao nao se repetem a cada build.
            log.onLog(config.name + " · " + config.packageName
                    + " · " + config.versionName
                    + " (" + config.versionCode + ") · "
                    + config.buildModeLabel()
                    + (!config.isDebug() && config.minify
                            ? " · minify R8"
                                    + (config.obfuscate
                                            ? " + ofuscação" : "")
                            : ""));
            log.onLog("  " + config.typeLabel()
                    + (config.useDx ? " · AndroidX" : "")
                    + " · Java " + config.javaVersion
                    + " · minSdk " + config.minSdk
                    + " · targetSdk " + config.targetSdk);
            com.opus.engine.build.BuildChecks.preflight(ctx, project, manifest, log);

            com.opus.engine.build.BuildChecks.step(log, EngineTexts.t("s_tx_eng_137", "Preparando ferramentas"), 0.03f);
            Toolchain.ensureExtracted(ctx, new Toolchain.Progress() {
                @Override public void onProgress(String message, float fraction) {
                    // "Ferramentas prontas" a cada build e
                    // ruido: a etapa ja diz. Extracao/download
                    // de verdade continua aparecendo.
                    if (!EngineTexts.t("s_tx_eng_149", "Ferramentas prontas").equals(message)) {
                        log.onLog(message);
                    }
                }
            });

            File nativeJniLibs = null;
            if (config.nativeEnabled
                    && com.opus.engine.build.NativeStage.hasNativeCode(
                            projectDir, appDir)) {
                com.opus.engine.build.BuildChecks.step(log,
                        "Nativo C/C++ (Clang " + Toolchain.CLANG_VERSION + ")",
                        0.06f);
                nativeJniLibs = com.opus.engine.build.NativeStage.compile(
                        ctx, projectDir, appDir, config, buildDir, log);
            }
            File packJniLibs = mergedJniLibs(
                    new File(srcMain, "jniLibs"), nativeJniLibs, buildDir);

            com.opus.engine.build.BuildChecks.step(log, "Dependências (libs.json)", 0.10f);
            MavenSync.Result libs = MavenSync.sync(ctx, appDir, config,
                    new MavenSync.Log() {
                @Override public void line(String message) { log.onLog("  " + message); }
            });
            List<File> compileJars = new ArrayList<File>(libs.compileJars());
            List<File> bundleJars = new ArrayList<File>(libs.bundleJars());
            boolean wantsKotlin = config.hasKotlin()
                    || !com.opus.engine.build.BuildChecks.kotlinSources(srcMain).isEmpty();
            if (wantsKotlin && !libs.hasKotlinStdlib()) {
                File stdlib = Toolchain.kotlinStdlib(ctx);
                compileJars.add(stdlib);
                bundleJars.add(stdlib);
                log.onLog("  kotlin-stdlib integrada " + Toolchain.KOTLIN_STDLIB_VERSION);
            }

            // Codigo gerado pelo Dagger usa Guava em runtime,
            // mas ela so chega como dependencia do compilador
            // (compileOnly). Sem empacotar, NoClassDefFoundError
            // ImmutableMap ao abrir.
            boolean hasDaggerCompiler = false;
            for (MavenSync.Lib lib : libs.libs) {
                if (lib.coordinate.contains("dagger-compiler")
                        || lib.coordinate.contains("hilt-compiler")) {
                    hasDaggerCompiler = true;
                }
            }
            if (hasDaggerCompiler) {
                // Variante android oficial: a jre quebra o D8
                // (ListenableFuture) e nao e pra Android.
                String guavaCoord = null;
                for (MavenSync.Lib lib : libs.libs) {
                    if (lib.coordinate.startsWith(
                            "com.google.guava:guava:")) {
                        guavaCoord = lib.coordinate;
                    }
                }
                if (guavaCoord != null) {
                    String androidCoord = guavaCoord
                            .replace("-jre", "-android");
                    if (!androidCoord.endsWith("-android")) {
                        androidCoord = androidCoord + "-android";
                    }
                    MavenSync.Lib guavaLib = com.opus.engine
                            .maven.MavenResolver.syncDep(ctx,
                            com.opus.engine.maven.MavenResolver
                                    .parseCoordinate(androidCoord,
                                            true, 0),
                            libs.repositories,
                            null);
                    if (guavaLib != null && guavaLib.jar != null
                            && !bundleJars.contains(guavaLib.jar)) {
                        bundleJars.add(guavaLib.jar);
                        log.onLog("  guava empacotada: "
                                + guavaLib.jar.getName());
                    }
                }
            }

            File mergedManifest = com.opus.engine.build
                    .ManifestMerge.merge(manifest, libs,
                            cacheDir, config);
            File preparedManifest = DebugInjector.prepareManifest(
                    ctx, mergedManifest, cacheDir, config, config.isDebug());
            // A ferramenta de debug é gerada DEPOIS dos recursos:
            // compileResources apaga a pasta gen inteira, e gerar
            // antes fazia o manifesto apontar para classes que não
            // existiam no APK — o app final crashava ao abrir, sem
            // dialog nenhum para explicar.

            com.opus.engine.build.BuildChecks.step(log, "Recursos (aapt2)", 0.22f);
            File baseApk = com.opus.engine.build.ResourcesStage.compileResources(ctx, project, libs, cacheDir,
                    genDir, preparedManifest, log);
            if (com.opus.engine.build.ViewBindingGen.needed(srcMain)) {
                com.opus.engine.build.ViewBindingGen.generate(
                        srcMain, genDir, config.packageName, log);
            } else {
                com.opus.engine.build.ViewBindingGen.prune(
                        genDir, config.packageName);
            }
            File debugSources = config.isDebug()
                    ? DebugInjector.generateSources(ctx, cacheDir, config)
                    : null;

            List<File> kotlinSources = com.opus.engine.build.BuildChecks.kotlinSources(srcMain);
            File kotlinClasses = new File(buildDir, "kotlin-classes");
            if (kotlinSources.isEmpty()) {
                // Apagou o ultimo .kt: classe velha nao pode
                // continuar entrando no dex.
                Files.deleteRecursive(kotlinClasses);
                new File(cacheDir, "kotlin.key").delete();
            }
            if (!kotlinSources.isEmpty()) {
                com.opus.engine.build.BuildChecks.step(log, "Kotlin (kotlinc)", 0.38f);
                // Kotlin le as fontes Java do projeto: API
                // Java mudou, Kotlin recompila junto. Chave
                // sem isso reaproveitava classe defasada.
                String kotlinKey = BuildCache.sha256(
                        BuildCache.hashTree(
                                new File(srcMain, "java"),
                                ".kt") + "|"
                                + BuildCache.hashTree(
                                        new File(srcMain,
                                                "kotlin"),
                                        ".kt") + "|"
                                + BuildCache.hashFiles(compileJars) + "|"
                                + BuildCache.stampFile(
                                        Toolchain
                                                .androidJar(ctx))
                                + "|"
                                + BuildCache.hashTree(
                                        new File(srcMain, "java"),
                                        ".java") + "|"
                                + BuildCache.hashTree(
                                        new File(srcMain,
                                                "kotlin"),
                                        ".java") + "|"
                                + BuildCache.hashTree(genDir, ".java")
                                + "|" + BuildCache.hashFiles(
                                        libs.processorJars())
                                + "|" + BuildCache.hashFiles(
                                        libs.kotlinPluginJars)
                                + "|" + libs.kotlinPlugins + "|meta20skip"
                                + "|mod=" + Toolchain
                                        .kotlinCompilerZip(ctx)
                                        .length()
                                + "|java=" + config.javaVersion
                                + "|minSdk=" + config.minSdk);
                File kotlinKeyFile = new File(cacheDir, "kotlin.key");
                String storedKotlinKey = kotlinKeyFile.isFile()
                        ? Files.readText(kotlinKeyFile).trim()
                        : "";
                int storedKotlinClasses = -1;
                int kotlinKeyCut = storedKotlinKey
                        .lastIndexOf(':');
                if (kotlinKeyCut > 0) {
                    try {
                        storedKotlinClasses = Integer.parseInt(
                                storedKotlinKey.substring(
                                        kotlinKeyCut + 1));
                        storedKotlinKey = storedKotlinKey
                                .substring(0, kotlinKeyCut);
                    } catch (Exception ignored) {
                    }
                }
                if (kotlinClasses.isDirectory()
                        && storedKotlinClasses > 0
                        && Files.listRecursive(kotlinClasses,
                                ".class").size()
                                == storedKotlinClasses
                        && kotlinKey.equals(storedKotlinKey)) {
                    log.onLog(EngineTexts.t("s_tx_eng_138", "  cache: Kotlin reaproveitado"));
                } else {
                // Chave invalidada antes de mutar e kapt
                // limpo: interrupcao nao deixa chave velha
                // casando com classe parcial, e stub de
                // classe Kotlin apagada nao volta pelo
                // incremental do kapt.
                kotlinKeyFile.delete();
                Files.deleteRecursive(new File(buildDir,
                        "kapt"));
                Files.deleteRecursive(kotlinClasses);
                kotlinClasses.mkdirs();
                List<File> classpath = new ArrayList<File>();
                classpath.add(Toolchain.androidJar(ctx));
                classpath.addAll(compileJars);
                List<File> javaRoots = new ArrayList<File>();
                javaRoots.add(new File(srcMain, "java"));
                javaRoots.add(genDir);
                com.opus.engine.build.KotlinStage.processorJars = libs.processorJars();
                com.opus.engine.build.KotlinStage.compile(ctx, kotlinSources, javaRoots, classpath,
                        libs.kotlinPluginJars,
                        kotlinClasses, new com.opus.engine.build.KotlinStage.Log() {
                            @Override public void line(String message) {
                                log.onLog(message);
                            }
                        });
                java.io.File kaptStubs = new java.io.File(
                        new java.io.File(buildDir, "kapt"), "stubs");
                if (kaptStubs.isDirectory()) {
                    java.io.File target = new java.io.File(
                            genDir, "kapt-stubs");
                    Files.deleteRecursive(target);
                    target.mkdirs();
                    for (java.io.File stub : Files.listRecursive(
                            kaptStubs, ".java")) {
                        String relative = kaptStubs.toPath()
                                .relativize(stub.toPath()).toString();
                        java.io.File dest =
                                new java.io.File(target, relative);
                        if (relative.startsWith("error/")) {
                            continue;
                        }
                        java.io.File parent = dest.getParentFile();
                        if (parent != null) parent.mkdirs();
                        // Stub fiel a fonte original: sem
                        // injecao artificial de Hilt_*.class
                        // (Fase 2.2; referencia inexistente
                        // quebrava o processador).
                        Files.writeText(dest,
                                Files.readText(stub));
                    }
                    int kaptStubsCount = Files.listRecursive(
                            target, ".java").size();
                    if (kaptStubsCount > 0) {
                        log.onLog("  kapt: " + kaptStubsCount
                                + " stub(s)");
                    }
                }
                Files.writeText(kotlinKeyFile, kotlinKey + ":"
                        + Files.listRecursive(kotlinClasses,
                                ".class").size() + "\n");
                log.onLog(EngineTexts.t("s_tx_eng_139", "  {0} arquivo(s) Kotlin compilado(s)", kotlinSources.size()));
                }
            }

            com.opus.engine.build.KotlinStage.releaseLoader();
            com.opus.engine.build.BuildChecks.step(log, "Java (ECJ " + Toolchain.ECJ_VERSION + ")", 0.50f);
            File classesDir = new File(buildDir, "classes");
            com.opus.engine.build.JavaStage.compileJava(ctx, project, compileJars,
                    libs.processorJars(), kotlinClasses, genDir,
                    debugSources, classesDir, cacheDir, log);
            if (config.isDebug()) {
                File providerClass = new File(classesDir,
                        "opus/debug/OpusDebugProvider.class");
                File activityClass = new File(classesDir,
                        "opus/debug/OpusDebugActivity.class");
                File coreClass = new File(classesDir,
                        "opus/debug/DebugCore.class");
                if (!providerClass.isFile() || !activityClass.isFile()
                        || !coreClass.isFile()) {
                    throw new IllegalStateException(
                            EngineTexts.t("s_tx_eng_140", "Ferramenta de debug nao compilou; build interrompido"));
                }
            }

            com.opus.engine.build.BuildChecks.step(log, config.minify && !config.isDebug()
                    ? "Dex + minify (R8 " + Toolchain.D8_VERSION + ")"
                    : "Dex (D8 " + Toolchain.D8_VERSION + ")", 0.68f);
            com.opus.engine.build.HiltTransform.apply(
                    kotlinClasses, classesDir, log);
            List<File> dexFiles = com.opus.engine.build.DexStage.dex(ctx, project, classesDir, kotlinClasses,
                    bundleJars, compileJars, cacheDir, log);

            File named;
            if (preview) {
                com.opus.engine.build.BuildChecks.step(log, EngineTexts.t("s_tx_eng_141", "Empacotando preview"),
                        0.90f);
                named = new File(outDir, "preview.apk");
                ApkPackager.packFast(baseApk, dexFiles,
                        packJniLibs, bundleJars,
                        new File(srcMain, "resources"), libs.jniDirs(),
                        named);
                log.onLog(EngineTexts.t("s_tx_eng_142", "  preview pronto ({0})",
                        Files.humanSize(named.length())));
            } else {
                com.opus.engine.build.BuildChecks.step(log, EngineTexts.t("s_tx_eng_143", "Empacotando APK"), 0.84f);
                File unsigned = new File(cacheDir, "unsigned.apk");
                ApkPackager.pack(baseApk, dexFiles,
                        packJniLibs, bundleJars,
                        new File(srcMain, "resources"), libs.jniDirs(),
                        unsigned);
                log.onLog("  " + dexFiles.size()
                        + " dex · APK sem assinatura "
                        + Files.humanSize(unsigned.length()));

                com.opus.engine.build.BuildChecks.step(log, EngineTexts.t("s_tx_eng_144", "Assinando APK"), 0.90f);
                File apk = new File(outDir, "app.apk");
                com.opus.engine.build.SignStage.sign(ctx, project, config, unsigned, apk);
                named = new File(outDir,
                        ProjectManager.sanitizeFolder(config.name) + ".apk");
                Files.copy(apk, named);

                com.opus.engine.build.BuildChecks.step(log, EngineTexts.t("s_tx_eng_145", "Verificando APK"), 0.97f);
                com.opus.engine.build.BuildChecks.verifyApk(ctx, config, named, log);

                // Opcional: cópia visível em <projeto>/build/ no
                // storage (aplications/<projeto>/build), para
                // abrir/compartilhar/copiar pelo gerenciador de
                // arquivos. Falha aqui não derruba o build.
                if (Prefs.copyApkToProjectBuild(ctx)) {
                    try {
                        File visibleDir = new File(projectDir, "build");
                        visibleDir.mkdirs();
                        File visible = new File(visibleDir, named.getName());
                        Files.copy(named, visible);
                        log.onLog(EngineTexts.t("s_tx_eng_202", "  copia em build/: {0}",
                                visible.getAbsolutePath()));
                    } catch (Throwable copyError) {
                        log.onLog(EngineTexts.t("s_tx_eng_146", "  aviso: copia p/ build/ falhou ({0})",
                                copyError.getMessage()));
                    }
                }
            }

            long duration = System.currentTimeMillis() - started;
            String summary = com.opus.engine.build.BuildChecks
                    .stageSummary();
            if (!summary.isEmpty()) log.onLog(summary);
            com.opus.engine.build.BuildChecks.step(log, EngineTexts.t("s_tx_eng_147", "Build concluido"), 1f);
            log.onLog(EngineTexts.t("s_tx_eng_148", "✓ APK pronto: {0} · {1}", named.getName(),
                    Files.humanSize(named.length()))
                    + " · " + com.opus.engine.build.BuildLog
                            .elapsed(duration));
            log.onLog("  " + named.getAbsolutePath());
            // Fontes build/ide: quem grava e o wrapper
            // buildInternal (id unico p/ todos os motores).
            return new Models.BuildResult(named, duration, config.name, config.packageName);
        } catch (Throwable t) {
            // Inclui Error de ECJ/D8/apksig (memória, classe faltando):
            // vira erro de build legível, não fecha a IDE.
            // Diagnostico ja saiu limpo na etapa; aqui so o
            // rotulo curto, uma vez. A tela nao repete.
            String message = com.opus.engine.build.BuildLog
                    .shortMessage(t.getMessage() == null
                            ? t.getClass().getSimpleName()
                            : t.getMessage());
            log.onLog("ERRO: " + message);
            String summary = com.opus.engine.build.BuildChecks
                    .stageSummary();
            if (!summary.isEmpty()) log.onLog(summary);
            if (t instanceof Exception) throw (Exception) t;
            throw new IllegalStateException(message, t);
        }
    }

    public static void clean(Context ctx, Models.ProjectInfo project) {
        Files.deleteRecursive(ProjectManager.projectWorkDir(ctx, project.dir));
    }





    // ---------- recursos: aapt2 nativo ----------


    // ---------- Java: ECJ em processo ----------





    // ---------- dex: D8 em processo ----------




    // ---------- assinatura: apksig em processo ----------

    /** Junta jniLibs do projeto com as .so geradas pelo Clang. */
    private static File mergedJniLibs(File projectJniLibs, File generated,
                                      File buildDir) throws Exception {
        if (generated == null) return projectJniLibs;
        File merged = new File(buildDir, "pack-jniLibs");
        Files.deleteRecursive(merged);
        merged.mkdirs();
        for (File root : new File[]{projectJniLibs, generated}) {
            if (root == null || !root.isDirectory()) continue;
            for (File so : Files.listRecursive(root, ".so")) {
                String relative = ProjectManager.relativePath(root, so);
                File target = new File(merged, relative);
                target.getParentFile().mkdirs();
                Files.copy(so, target);
            }
        }
        return merged;
    }
}