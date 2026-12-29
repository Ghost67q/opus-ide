package com.opus.engine.buildgradler;

import com.opus.engine.EngineTexts;
import com.opus.engine.GitSubmodules;
import com.opus.engine.BuildEngine;
import com.opus.engine.Files;
import com.opus.engine.Models;
import android.content.Context;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import com.opus.engine.Toolchain;

/**
 * Preparacao do build: versoes pela faixa compativel
 * (GradleDetect), ferramentas oficiais (GradleToolchain),
 * copia de trabalho sincronizada, debug injetado e
 * decisao preview enxuto x assembleDebug completo.
 */
final class GradleBuildPrepare {

    private GradleBuildPrepare() {}

    static GradleBuildPlan prepare(Context ctx,
            Models.ProjectInfo project,
            BuildEngine.Listener log, boolean preview,
            boolean forceFullPreview) throws Exception {
        synchronized (GradleRunState.preparationWarnings) {
            GradleRunState.preparationWarnings.clear();
        }
        GradleRunState.preparationWarningsShown = false;
        final BuildEngine.Listener delegate = log;
        BuildEngine.Listener recording =
                new BuildEngine.Listener() {
            public void onStep(String step,
                    float fraction) {
                delegate.onStep(step, fraction);
            }
            public void onLog(String line) {
                String shown = line == null ? ""
                        : line.trim();
                if (shown.startsWith("aviso:")
                        || shown.startsWith("warning:")) {
                    synchronized (GradleRunState
                            .preparationWarnings) {
                        if (!GradleRunState
                                .preparationWarnings
                                .contains(shown)
                                && GradleRunState
                                        .preparationWarnings
                                        .size() < 20) {
                            GradleRunState
                                    .preparationWarnings
                                    .add(shown);
                        }
                    }
                }
                delegate.onLog(line);
            }
        };
        GradleBuildPlan plan = new GradleBuildPlan(ctx,
                project, recording, preview,
                forceFullPreview);
        GradleRunState.cancelRequested = false;
        plan.started = System.currentTimeMillis();
        plan.projectDir = plan.project.dir;
        // Raiz Gradle efetiva: num monorepo, o subprojeto
        // escolhido (config.gradleRoot); o repo inteiro nao
        // e sincronizado nem compilado, so o subprojeto.
        plan.sourceRoot = plan.project.buildRoot();
        plan.log.onStep(EngineTexts.t("s_tx_eng_190", "Gradle · preparando ferramentas"), -1f);
        if (plan.project.config.gradleRoot != null
                && !plan.project.config.gradleRoot.isEmpty()) {
            plan.log.onLog(EngineTexts.t("s_tx_eng_191", "  subprojeto Gradle: {0}{1}",
                    plan.project.config.gradleRoot,
                    plan.project.config.gradleModule == null
                            || plan.project.config.gradleModule.isEmpty()
                            ? ""
                            : " (" + plan.project.config.gradleModule + ")"));
        }
        plan.tools = new File(plan.ctx.getFilesDir(), "gradle-tools");
        plan.tools.mkdirs();
        if (!plan.tools.isDirectory()) {
            throw new IllegalStateException(
                    "pasta de ferramentas do Gradle"
                            + " nao gravavel: " + plan.tools);
        }
        // debug.keystore padrao pronta no
        // ANDROID_USER_HOME antes do build, como o
        // Studio mantem: o AGP so valida/assina e nao
        // cria no meio do build com o BouncyCastle do
        // classpath do projeto (versao desencontrada
        // quebrava validateSigningDebug).
        GradleDebugKeystore.ensure(plan.ctx, plan.tools,
                plan.log);
        // Marcador aprendido: projeto que ja bateu em
        // processador com nativo glibc liga a correcao
        // antes do comando, sem pagar a primeira falha
        // de novo. Sem marcador, nada muda no comando.
        GradleRunState.nativeFixToolsDir = plan.tools;
        GradleRunState.nativeFixTmpDir = plan.ctx.getCacheDir();
        GradleRunState.nativeFixMarkerFile = new File(plan.tools, "native-fix-"
                + Integer.toHexString(plan.sourceRoot
                        .getAbsolutePath().hashCode())
                + ".txt");
        GradleRunState.nativeFixRetried = false;
        GradleRunState.nativeFixApplied = GradleRunState.nativeFixMarkerFile.isFile();
        if (GradleRunState.nativeFixApplied) {
            plan.log.onLog(EngineTexts.t("s_tx_eng_4", "  sqlite-jdbc Android: correcao ligada"));
        }
        String detectionError = GradleDetect
                .detectionError(plan.sourceRoot);
        if (detectionError != null) {
            throw new IllegalStateException(detectionError);
        }
        String wrapperVersion = GradleDetect
                .wrapperVersion(plan.sourceRoot);
        plan.agpVersion = GradleDetect.agpVersion(plan.sourceRoot);
        plan.agpMajor = plan.agpVersion == null ? 0
                : GradleDetect.parseVersion(plan.agpVersion)[0];
        int criteriaJdk = GradleDetect
                .daemonCriteriaJdk(plan.sourceRoot);
        // Nivel Java declarado pelo projeto (jvmTarget/
        // compileOptions/toolchain): daemon acima dele
        // quebra modulo que declara so o jvmTarget do
        // Kotlin (compileJava herda o nivel do daemon).
        int declaredJava = GradleDetect
                .declaredJavaLevel(plan.sourceRoot);
        // Melhor caminho de download: versao em cache
        // dentro da faixa compativel (AGP + JDK) serve,
        // sem baixar a exata do wrapper por projeto.
        // Nunca forca Gradle novo em AGP antigo: o teto
        // da faixa e o major do AGP. Nenhuma em cache
        // compativel: baixa a do wrapper, como antes.
        List<String> cachedGradles = GradleToolchain
                .cachedGradleVersions(plan.tools);
        String cachedChoice = GradleDetect
                .chooseCachedGradle(wrapperVersion,
                        plan.agpVersion, criteriaJdk,
                        declaredJava, cachedGradles);
        plan.gradleVersion = cachedChoice != null
                ? cachedChoice : wrapperVersion;
        // Matriz Gradle x JDK: daemon no JDK que o Gradle
        // escolhido aceita (7.5 para no 18; com 21 morre
        // no settings.gradle) e que o AGP exige no minimo.
        // Criterio do projeto e nivel Java declarado
        // respeitados quando compativeis, nessa ordem.
        plan.jdkVersion = GradleDetect.chooseJdk(
                plan.gradleVersion, plan.agpMajor,
                criteriaJdk, declaredJava);
        GradleRunState.currentGradleVersion = plan.gradleVersion;
        GradleRunState.currentJdkVersion = plan.jdkVersion;
        // Cabecalho em uma linha: versoes que decidem o
        // build. Desvio do wrapper e download aparecem;
        // matriz detalhada so quando o criterio do projeto
        // nao foi o JDK escolhido.
        plan.log.onLog("Gradle " + plan.gradleVersion
                + " · AGP " + (plan.agpVersion == null
                        ? EngineTexts.t("s_tx_eng_3", "nao detectado") : plan.agpVersion)
                + " · JDK " + (plan.jdkVersion > 0
                        ? String.valueOf(plan.jdkVersion)
                        : "nenhum compativel")
                + (cachedChoice != null
                        && !cachedChoice.equals(wrapperVersion)
                        ? EngineTexts.t("s_tx_eng_204", " · cache (wrapper pede {0})", wrapperVersion)
                        : cachedChoice == null
                                ? EngineTexts.t("s_tx_eng_205", " · baixando distribuicao")
                                : "")
                + (criteriaJdk > 0 && criteriaJdk != plan.jdkVersion
                        ? EngineTexts.t("s_tx_eng_206", " · criterio do projeto: JDK {0}", criteriaJdk)
                        : "")
                + (declaredJava > 0
                        && declaredJava == plan.jdkVersion
                        && declaredJava != GradleDetect.chooseJdk(
                                plan.gradleVersion,
                                plan.agpMajor, criteriaJdk, 0)
                        ? EngineTexts.t("s_tx_eng_227", " · Java {0} declarado", declaredJava)
                        : ""));
        if (plan.jdkVersion < 0) {
            throw new IllegalStateException(EngineTexts.t("s_tx_eng_5", "Gradle {0} sem JDK compativel (aceita ate {1}; AGP {2} pede JDK {3}+). Atualize o Gradle: 7.3+ p/ JDK 17, 8.5+ p/ 21.",
                    plan.gradleVersion,
                    GradleDetect.maxDaemonJdk(plan.gradleVersion),
                    plan.agpVersion == null ? "" : plan.agpVersion,
                    GradleDetect.minAgpJdk(plan.agpMajor)));
        }
        plan.compileSdk = GradleDetect.compileSdk(plan.sourceRoot);
        int compileSdkMinor =
                GradleDetect.compileSdkMinor(plan.sourceRoot);
        String buildToolsVersion = GradleDetect
                .buildToolsVersion(plan.sourceRoot, plan.compileSdk);
        // Preflight nomeia cada peca e o que falta antes
        // de baixar qualquer coisa ou chamar o Gradle.
        GradleToolchain.preflight(plan.ctx, plan.tools, plan.gradleVersion,
                plan.jdkVersion, plan.agpVersion,
                plan.compileSdk, compileSdkMinor,
                buildToolsVersion, plan.log);
        plan.jdk = GradleToolchain.ensureJdk(plan.ctx, plan.tools,
                plan.jdkVersion, plan.log);
        // Troca de projeto com JDK diferente nao reaproveita
        // daemon do JDK anterior: encerra e o proximo sobe
        // no JDK escolhido (cliente e daemon no mesmo).
        GradleRunState.gradleHomeDir = plan.tools;
        File daemonJdkFile = new File(plan.tools, ".daemon-jdk");
        try {
            String lastJdk = daemonJdkFile.isFile()
                    ? Files.readText(daemonJdkFile).trim() : "";
            if (!lastJdk.isEmpty()
                    && !lastJdk.equals(
                            String.valueOf(plan.jdkVersion))) {
                GradleProcessControl.killDaemons();
                plan.log.onLog(EngineTexts.t("s_tx_eng_6", "  daemon reinicia: JDK {0} -> {1}", lastJdk, plan.jdkVersion));
            }
            GradleWorkCopy.writeIfChanged(daemonJdkFile,
                    String.valueOf(plan.jdkVersion));
        } catch (Exception e) {
            plan.log.onLog("  aviso: marcador do daemon"
                    + " nao gravado (" + e.getMessage() + ")");
        }
        GradleToolchain.ensureNativeLibs(plan.ctx, plan.tools, plan.log);
        GradleToolchain.ensureTrustStore(plan.ctx, plan.tools, plan.jdk, plan.log);
        // Git de verdade no PATH do daemon: projeto que
        // chama git no build.gradle (rev-parse pra
        // GIT_HASH) morria na avaliacao sem o binario.
        boolean gitWasReady = GradleToolchain.gitOk(plan.tools);
        plan.git = GradleToolchain.ensureGit(plan.ctx, plan.tools, plan.log);
        if (!gitWasReady) {
            // Daemon de build anterior nao tem o PATH novo
            // no ambiente (o aviso de variaveis do daemon):
            // encerra uma vez, o proximo sobe herdando.
            GradleProcessControl.killDaemons();
            plan.log.onLog(EngineTexts.t("s_tx_eng_192", "  git instalado; daemon reinicia"));
        }
        plan.gradle = GradleToolchain.ensureGradle(plan.tools, plan.gradleVersion, plan.log);
        plan.sdk = GradleToolchain.ensureSdk(plan.ctx, plan.tools,
                plan.compileSdk, compileSdkMinor,
                buildToolsVersion, plan.log);
        // Autoadaptacao antes do build: o que a estrutura
        // exige (AIDL/RenderScript/NDK/protobuf/composite/
        // submodulos) e detectado aqui e a peca garantida
        // agora — ferramenta ARM, emulador x86-64 pro host
        // que so existe x86_64, guest glibc. Falta peca que
        // o projeto exige: erro nomeado na preparacao, nao
        // no meio do build depois de centenas de tarefas.
        GradleFeatureScan.Features features =
                GradleFeatureScan.scan(plan.sourceRoot);
        if (!features.summary().isEmpty()) {
            plan.log.onLog(EngineTexts.t("s_tx_eng_232",
                    "  estrutura do projeto: {0}",
                    features.summary()));
        }
        boolean x86Ready = X86ExecInstall.ensure(
                plan.ctx, plan.tools, plan.log);
        // Interpretador host (bash + uname linux-x86_64):
        // script de SDK/NDK/plugin com shebang padrao
        // executa; sem ele o ndk-build morria com cara de
        // arquivo ausente (exit 126).
        boolean interpretersReady = HostInterpretersInstall
                .ensure(plan.ctx, plan.tools, plan.log);
        File buildToolsDir = new File(plan.sdk,
                "build-tools/" + buildToolsVersion);
        if (features.aidl
                && !SdkHostTools.aidlReady(buildToolsDir)
                && !x86Ready) {
            throw new IllegalStateException(EngineTexts.t(
                    "s_tx_eng_233",
                    "projeto usa AIDL mas o aidl ARM nao"
                    + " instalou e o emulador x86-64 tambem"
                    + " nao; verifique a rede e tente de"
                    + " novo"));
        }
        if (features.nativeBuild && !interpretersReady) {
            throw new IllegalStateException(EngineTexts.t(
                    "s_tx_eng_237",
                    "projeto usa NDK/CMake mas os"
                    + " interpretadores host (bash) nao"
                    + " instalaram; verifique a rede e"
                    + " tente de novo"));
        }
        if ((features.renderScript || features.nativeBuild)
                && !x86Ready) {
            throw new IllegalStateException(EngineTexts.t(
                    "s_tx_eng_234",
                    "projeto usa {0} (ferramenta host"
                    + " x86_64) mas o emulador x86-64 nao"
                    + " instalou; verifique a rede e tente"
                    + " de novo",
                    features.renderScript
                            ? "RenderScript" : "NDK/CMake"));
        }
        // NDK garantido aqui, nao pelo AGP no meio do
        // build: declarado instala, instalado
        // incompleto reinstala nomeando a peca que
        // faltava (header ausente morria no clang).
        if (features.nativeBuild) {
            NdkInstall.ensure(plan.tools, plan.sdk,
                    features.ndkVersion, plan.log);
        }
        // Preflight ja garantiu o aapt2 ARM da IDE.
        plan.armAapt2 = Toolchain.aapt2(plan.ctx);
        GradleRunState.checkCancelled();
        // Projeto compila em copia interna persistente:
        // incremental entre builds e sem limite do storage.
        plan.work = GradleWorkCopy.workDir(plan.tools, plan.sourceRoot);
        // Submodulo vazio (clone por zip): busca o
        // conteudo declarado no .gitmodules na fonte,
        // antes de sincronizar. Sem isso o composite
        // build compila jar vazio e o javac morre longe
        // da causa. Raiz do repo pode estar acima do
        // subprojeto Gradle escolhido.
        File submoduleRoot = plan.sourceRoot;
        while (submoduleRoot != null
                && !new File(submoduleRoot,
                        ".gitmodules").isFile()
                && !submoduleRoot.equals(plan.projectDir)) {
            submoduleRoot = submoduleRoot.getParentFile();
        }
        if (submoduleRoot != null) {
            GitSubmodules.fetchMissing(plan.ctx, plan.tools,
                    plan.git, submoduleRoot, plan.log);
        }
        plan.log.onStep("Gradle \u00b7 sincronizando projeto", -1f);
        if (GradleSync.syncMarkerOutdated(plan.work)) {
            plan.log.onLog(EngineTexts.t("s_tx_eng_244",
                    "  copia de trabalho de versao anterior"
                    + " da IDE; verificacao completa da"
                    + " copia"));
        }
        GradleSync.syncProject(plan.sourceRoot, plan.work,
                plan.log);
        // Completude sempre, independente do sync ter
        // copiado, sido incremental ou um dia ser
        // pulado: arquivo faltando/divergindo na copia
        // e recopiado com aviso nomeado aqui, e o que
        // continuar faltando falha a preparacao
        // nomeando — nunca o make no meio do build.
        GradleSync.verifyProject(plan.sourceRoot,
                plan.work, plan.log);
        GradleSync.writeSyncMarker(plan.work);
        try {
            // Gerado da fonte (sync nao copia a raiz
            // IDE-managed): chaves do usuario da fonte
            // + sdk.dir, deterministico entre builds.
            GradleWorkCopy.writeLocalProperties(
                    plan.sourceRoot, plan.work, plan.sdk);
            // Base do gradle.properties se a copia
            // ainda nao tem; a forma final (override +
            // jvmargs) o comando gera da fonte.
            GradleWorkCopy.ensureWorkGradleProperties(
                    plan.sourceRoot, plan.work);
        } catch (Exception e) {
            plan.log.onLog(EngineTexts.t("s_tx_eng_223",
                    "  aviso: local.properties nao gravado"
                            + " ({0})",
                    e.getMessage()));
        }
        GradleAndroidJar.supplyMissing(plan.work, plan.sdk,
                plan.compileSdk, compileSdkMinor, plan.log);
        GradleWorkCopy.adaptDaemonJvmCriteria(plan.work, plan.jdkVersion, plan.log);
        GradleRunState.checkCancelled();
        plan.task = plan.preview || plan.project.config.isDebug()
                ? "assembleDebug" : "assembleRelease";
        // Ferramenta de debug pelo build real (task), nao por
        // config velho: preview e sempre debug. Injecao so na
        // copia de trabalho, no source set debug do modulo
        // app: o AGP mescla so na variante debug e o release
        // sai limpo, sem tocar na fonte do usuario.
        if ("assembleDebug".equals(plan.task)) {
            GradleDebugInject.injectDebugTool(plan.ctx, plan.project, plan.sourceRoot, plan.work, plan.log);
        }
        // Preview (ambiente virtual) enxuto: o sandbox le
        // dex + resources.arsc/res + manifest + assets/libs,
        // nao precisa APK assinado/zipalign/package nem copia
        // em build/. Roda so as tarefas que produzem isso e
        // monta o pacote do preview sem assinatura, igual ao
        // preview do motor nativo. Flavor/modulo nao achado:
        // assembleDebug completo (fallback honesto).
        plan.appModule = GradleDebugInject.findAppModule(
                plan.work, plan.project.config.gradleModule);
        // Tarefa qualificada pelo modulo app, como o Run
        // do Studio (:core:app:assembleDebug). Sem
        // qualificar, o Gradle roda assembleDebug em
        // TODOS os subprojetos: modulo de teste/biblioteca
        // que nao e dependencia do app compila junto e
        // pode derrubar o build do APK (ex.: androidTest
        // com referencia nao resolvida). So qualifica com
        // modulo confiavel: registrado na deteccao ou com
        // plugin de aplicacao no build file; sem isso,
        // comportamento antigo (sem qualificar).
        if (plan.appModule != null) {
            String preferred = plan.project.config.gradleModule;
            boolean registered = preferred != null
                    && !preferred.trim().isEmpty()
                    && new File(plan.work, preferred)
                            .equals(plan.appModule);
            String moduleBuild = GradleModuleFiles.readQuiet(
                    new File(plan.appModule, "build.gradle"))
                    + GradleModuleFiles.readQuiet(new File(
                            plan.appModule, "build.gradle.kts"));
            boolean application = moduleBuild.contains(
                    "com.android.application")
                    || moduleBuild.contains(
                            "android.application")
                    || moduleBuild.contains(
                            "androidApplication");
            if (registered || application) {
                String rel = GradleModuleFiles.relativePath(
                        plan.work, plan.appModule);
                plan.task = (rel.isEmpty() ? ":"
                        : ":" + rel.replace('/', ':') + ":")
                        + plan.task;
            }
        }
        plan.previewLean = plan.preview && !plan.forceFullPreview
                && plan.appModule != null
                && !GradlePreviewTasks.hasProductFlavors(plan.appModule);
        if (plan.preview && plan.forceFullPreview) {
            plan.log.onLog(EngineTexts.t("s_tx_eng_7", "  preview: assembleDebug completo (forcado)"));
        } else if (plan.preview && !plan.previewLean) {
            plan.log.onLog(EngineTexts.t("s_tx_eng_8", "  preview: assembleDebug completo (estrutura nao coberta)"));
        }
        // Lista enxuta derivada do AGP real e do
        // desugaring real, antes de rodar: global
        // synthetics so entra com coreLibraryDesugaring
        // ligado -- sem ele a tarefa nao existe (AGP 7.4
        // sem desugaring: pedir mergeDebugGlobalSynthetics
        // gastava ~2 min de configuracao pra cair no
        // assembleDebug). Major do AGP decide o nome:
        // AGP 9 renomeou merge pra generate.
        plan.previewAgpMajor = plan.previewLean ? plan.agpMajor : 0;
        boolean previewDesugaring = plan.previewLean
                && GradlePreviewTasks.coreLibraryDesugaringEnabled(plan.appModule);
        plan.gradleTasks = new ArrayList<String>();
        if (plan.previewLean) {
            String moduleRel = GradleModuleFiles.relativePath(plan.work, plan.appModule);
            String prefix = moduleRel.isEmpty() ? ":"
                    : ":" + moduleRel.replace('/', ':') + ":";
            for (String name : GradlePreviewTasks.previewLeanTasks(
                    plan.previewAgpMajor, previewDesugaring)) {
                plan.gradleTasks.add(prefix + name);
            }
        } else {
            plan.gradleTasks.add(plan.task);
        }
        if (plan.previewLean) {
            // O log nomeia o elo: tarefas pedidas, major do
            // AGP e desugaring detectado, antes de rodar.
            plan.log.onLog(EngineTexts.t("s_tx_eng_9", "  preview enxuto: AGP {0} · tarefas {1} · desugaring {2}",
                    plan.agpVersion == null
                            ? EngineTexts.t("s_tx_eng_3", "nao detectado")
                            : plan.agpVersion, plan.gradleTasks,
                    previewDesugaring
                            ? EngineTexts.t("s_tx_eng_1", "sim")
                            : EngineTexts.t("s_tx_eng_2", "nao")));
        } else if (plan.preview) {
            // Preview nao-enxuto gera assembleDebug completo,
            // mas um preview.apk velho (incompleto) na saida
            // era preferido pelo cache do launcher na proxima
            // abertura: o pacote usado voltava a ser o velho
            // mesmo com o build completo certo. Apagar aqui.
            GradlePreviewTasks.deleteStalePreviewPackage(plan.ctx, plan.projectDir, plan.log,
                    "preview sem caminho enxuto");
        }
        GradleRunState.checkCancelled();
        return plan;
    }
}
