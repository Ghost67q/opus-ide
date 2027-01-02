package com.opus.engine.sandbox;

import com.opus.engine.EngineTexts;
import com.opus.engine.preview.PreviewInspector;
import android.app.Activity;
import android.app.AppComponentFactory;
import android.app.Instrumentation;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.ContentProvider;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.content.res.AssetManager;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.view.Window;
import java.io.File;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import dalvik.system.DexClassLoader;

/**
 * Preparacao pesada do pacote do guest fora da
 * thread principal: extracao, dex, recursos,
 * preflight nativo e poda de execucoes.
 */
final class SandboxPrepare {

    final SandboxRunner r;

    SandboxPrepare(SandboxRunner r) {
        this.r = r;
    }

    static void reportProgress(SandboxRunner.Progress progress,
                                       String step, float fraction) {
        if (progress != null) progress.onProgress(step, fraction);
    }

    /** AssetManager do guest pelo caminho do app instalado:
     *  ApkAssets.loadFromPath (string block inicializado no
     *  ctor) + AssetManager.Builder, que junta os system
     *  ApkAssets do zygote (framework + overlays) com o
     *  pacote do guest numa unica setApkAssets. Fallback
     *  addAssetPath so se a reflexao for barrada. */
    AssetManager buildGuestAssetManager(String path)
            throws Exception {
        try {
            r.tryHiddenApiExemptions();
            Class<?> apkAssetsClass = Class.forName(
                    "android.content.res.ApkAssets");
            Object guestApkAssets = apkAssetsClass
                    .getMethod("loadFromPath", String.class)
                    .invoke(null, path);
            Class<?> builderClass = Class.forName(
                    "android.content.res.AssetManager$Builder");
            Object builder = builderClass
                    .getDeclaredConstructor().newInstance();
            builderClass.getMethod("addApkAssets",
                    apkAssetsClass).invoke(builder,
                    guestApkAssets);
            return (AssetManager) builderClass
                    .getMethod("build").invoke(builder);
        } catch (Throwable e) {
            r.blackBox("Builder de AssetManager indisponivel ("
                    + r.shortError(e) + "): fallback "
                    + "addAssetPath");
            AssetManager assets =
                    AssetManager.class.newInstance();
            Method addAssetPath = AssetManager.class
                    .getMethod("addAssetPath", String.class);
            int cookie = (Integer) addAssetPath.invoke(
                    assets, path);
            if (cookie == 0) {
                throw new IllegalStateException(
                        "addAssetPath recusou " + path);
            }
            return assets;
        }
    }

    static int apkAssetsCount(AssetManager assets) {
        try {
            Object[] apkAssets = (Object[]) AssetManager.class
                    .getMethod("getApkAssets").invoke(assets);
            return apkAssets == null ? 0 : apkAssets.length;
        } catch (Throwable e) {
            return 0;
        }
    }

    /** Refs extras da sessao no AssetManager: tema/block/
     *  stream finalizado decrementa refs; se a contagem
     *  zerar, o framework destroi o nativo e esvazia
     *  mApkAssets, e resolveAttribute de valor string
     *  estoura AIOOBE no layout. App instalado tem o
     *  LoadedApk/ResourcesManager segurando; aqui quem
     *  segura e a sessao. */
    void holdAssetManagerRefs(AssetManager assets) {
        try {
            Method inc = AssetManager.class
                    .getDeclaredMethod("incRefsLocked",
                            long.class);
            inc.setAccessible(true);
            synchronized (assets) {
                for (int i = 0; i < 16; i++) {
                    inc.invoke(assets,
                            (long) assets.hashCode());
                }
            }
        } catch (Throwable e) {
            r.blackBox("refs do AssetManager nao seguradas: "
                    + r.shortError(e));
        }
    }

    SandboxRunner.Prepared prepareInner(Context host, File apk,
                            SandboxManifest manifest,
                            SandboxStorage storage,
                            SandboxPermissions permissions,
                            String projectKey, SandboxRunner.Log log,
                            SandboxRunner.Progress progress,
                            boolean keepCurrentSession,
                            String packageSlot) throws Exception {
        if (keepCurrentSession) {
            // Troca: caixa-preta da nova abre so no
            // launch (launchPrepared), depois da antiga
            // parar e fechar a dela com FIM. Ate la as
            // linhas da preparacao ficam no buffer.
            r.deferBlackBox = true;
            r.deferredBlackBox.clear();
            r.deferredStage = null;
        } else {
            // Caixa-preta abre ja na preparacao: morte do
            // processo em qualquer ponto (extracao,
            // analise, launch, carregamento do guest)
            // deixa rastro, e sessao anterior sem FIM e
            // reportada aqui.
            r.blackBoxFile = SandboxBlackBox.begin(host,
                    projectKey, log);
            r.blackBoxOpen = true;
            r.installShutdownHook();
        }
        // Guarda da fila principal antes do launch: postada
        // daqui (background), ela entra no loop aninhado
        // enquanto a preparacao roda; postada so no launch,
        // so valeria depois da mensagem de launch voltar.
        r.installLooperGuard();
        SandboxRunner.Prepared prepared = new SandboxRunner.Prepared();
        prepared.blackBoxDeferred = keepCurrentSession;
        prepared.generation = r.generation.incrementAndGet();
        prepared.runStarted = System.currentTimeMillis();
        prepared.host = host;
        prepared.apk = apk;
        prepared.permissions = permissions;
        prepared.storage = storage;
        prepared.manifest = manifest;
        prepared.projectKey = projectKey;
        if (!apk.isFile()) throw new IllegalStateException(EngineTexts.t("s_tx_eng_79", "APK de preview nao encontrado"));
        if (manifest.launcherActivity.isEmpty()) {
            throw new IllegalStateException(
                    EngineTexts.t("s_tx_eng_80", "Sem Activity principal no manifest"));
        }
        storage.ensure();
        // Limite de cache vale ja na preparacao: poda o
        // mais antigo ate caber (0 = sem limite).
        if (permissions.cacheLimitMb() > 0) {
            long removed = storage.pruneCache(
                    permissions.cacheLimitMb() * 1048576L);
            if (removed > 0) {
                r.blackBox("cache podado pro limite de "
                        + permissions.cacheLimitMb() + " MB: "
                        + com.opus.engine.Files.humanSize(removed)
                        + " apagados");
            }
        }
        // Pacote/identidade reais do APK compilado: manifest
        // fonte Gradle nao tem package= (namespace no
        // build.gradle) e o config pode estar velho num
        // projeto importado. O manifest binario do APK e a
        // verdade; sem isso getIdentifier roda com pacote
        // vazio/errado e icone/label/tema nao resolvem.
        reportProgress(progress, EngineTexts.t("s_tx_eng_81", "Preparando preview…"), 0.05f);
        r.stage("preparacao: identidade do APK (manifest"
                + " binario)");
        r.enrichFromArchive(host, apk, manifest, log);
        // 1) Filtra o APK para a estrutura padronizada do ambiente:
        //    dex/, assets/, res/ (XMLs), resources.arsc, manifest.
        //    Nada executa "o APK direto".
        reportProgress(progress, "Extraindo pacote do preview…", 0.15f);
        r.stage("preparacao: extraindo estrutura do APK");
        SandboxPackage pkg = SandboxPackage.extract(apk,
                storage.root, packageSlot);
        // Estrutura/dex/XMLs/classe inicial: detalhe de
        // diagnostico, so caixa-preta. Console fica com
        // etapa (progresso), erro e aviso de decisao.
        r.blackBox("Estrutura do ambiente: " + pkg.summary()
                + (pkg.fromCache
                        ? " · cache reaproveitado (nada mudou)"
                        : " · extraída agora"));
        for (File dex : pkg.dexFiles) {
            r.blackBox("  dex: " + dex.getName()
                    + " (" + com.opus.engine.Files.humanSize(dex.length()) + ")");
        }
        if (!pkg.xmlEntries.isEmpty()) {
            r.blackBox("  XMLs: " + pkg.xmlEntries.size()
                    + " (ex.: " + pkg.xmlEntries.get(0) + ")");
        }
        r.blackBox("Classe inicial (manifest): "
                + manifest.launcherActivity);
        r.blackBox("preparacao: estrutura extraida · "
                + pkg.summary() + " · tela inicial "
                + manifest.launcherActivity);
        // 0 assets na estrutura com assets no APK e erro
        // de montagem/cache, nao linha normal: o app
        // crasha no primeiro asset sem rastro.
        int apkAssets = r.countApkAssets(apk);
        if (apkAssets > 0 && pkg.assetEntries.isEmpty()) {
            String line = "ERRO: APK do preview tem "
                    + apkAssets + " asset(s) mas a estrutura"
                    + " extraida tem 0 — cache/montagem"
                    + " desatualizada, asset vai faltar no"
                    + " guest";
            log.onLog(line);
            r.blackBox(line);
        } else if (pkg.assetEntries.isEmpty()) {
            r.blackBox("preparacao: APK sem assets (0 na"
                    + " estrutura, 0 no APK)");
        }
        // Auto-API: reconhece chamadas/permissões nos dexes e
        // avisa o que será controlado. Não concede nada:
        // permissão vale pelo toggle do usuário, padrão negado
        // (auto-grant sobrescrevia o toggle a cada launch).
        reportProgress(progress, "Analisando dexes do preview ("
                + pkg.dexFiles.size() + ")…", 0.55f);
        r.stage("preparacao: analisando dexes ("
                + pkg.dexFiles.size() + ")");
        SandboxApiScanner scanner = SandboxApiScanner.scan(pkg,
                new File(storage.root, "api-scan-cache.txt"));
        r.blackBox("Auto-API: " + scanner.summary());
        StringBuilder undeclared = new StringBuilder();
        for (String permission : scanner.permissions) {
            boolean declared = manifest.permissions.contains(permission);
            r.blackBox("  permissão no código: " + permission
                    + (declared ? " (declarada no manifest)"
                            : " (NÃO declarada no manifest)")
                    + (permissions.isGranted(permission)
                            ? " · concedida no toggle"
                            : " · negada (toggle)"));
            if (!declared) {
                if (undeclared.length() > 0) {
                    undeclared.append(", ");
                }
                undeclared.append(permission);
            }
        }
        prepared.usesWebView = scanner.calls.contains("WebView")
                || scanner.calls.contains("loadUrl");
        if (!scanner.calls.isEmpty()) {
            r.blackBox("  chamadas: " + scanner.calls);
        }
        // Permissao usada no codigo sem declarar no
        // manifest muda decisao (app recebe negada sem
        // toggle pra ligar): 1 linha-resumo no console,
        // detalhe por permissao na caixa-preta acima.
        if (undeclared.length() > 0) {
            String line = "Aviso: permissão no código não "
                    + "declarada no manifest: " + undeclared;
            log.onLog(line);
            r.blackBox(line);
        }
        // 2) Carrega só os dexes extraídos.
        // Dex otimizado em cache por impressão digital: compilações
        // seguintes com o mesmo dex não reotimizam nada.
        File odex = new File(storage.odexDir, pkg.fingerprint);
        odex.mkdirs();
        pruneOdex(storage.odexDir, odex);
        // Bibliotecas nativas isoladas por execução: a mesma
        // .so (mesmo caminho) não pode ser aberta por dois
        // ClassLoaders no processo — executar de novo dava
        // UnsatisfiedLinkError "already opened by ClassLoader".
        // Cada execução carrega de uma cópia em caminho
        // próprio; as cópias das execuções anteriores são
        // podadas aqui (o guest anterior já foi parado).
        File runsRoot = new File(storage.root, "native-runs");
        // Troca com sessao viva: nao podar as copias .so
        // das execucoes anteriores — a viva pode carregar
        // lib sob demanda do diretorio dela. A poda sai
        // no launch, com a antiga ja parada.
        if (!keepCurrentSession) pruneNativeRuns(runsRoot);
        prepared.nativeRunsRoot = runsRoot;
        String runId = System.currentTimeMillis() + "-"
                + r.RUN_SEQ.incrementAndGet();
        File runNativeDir = pkg.prepareRunNativeLibDir(
                runsRoot, runId);
        String nativeDir = runNativeDir != null
                ? runNativeDir.getAbsolutePath()
                : pkg.nativeLibDir();
        if (runNativeDir != null) {
            r.blackBox("Bibliotecas nativas isoladas para esta "
                    + "execução: " + pkg.nativeLibFiles().size()
                    + " .so");
        }
        reportProgress(progress, "Carregando dexes do preview…", 0.75f);
        r.stage("preparacao: classloader e bibliotecas"
                + " nativas do guest");
        // Parent = pai do classloader do app da IDE
        // (BootClassLoader do framework): guest enxerga
        // android.* com a identidade do host e as androidx
        // dele, sem alcançar com.opus.*/Shizuku da IDE.
        // Parent null (boot puro) não tem framework e
        // nenhuma classe do guest carregava (18.114).
        // Loader definidor serve META-INF/services e
        // recursos de classpath extraidos.
        DexClassLoader preparedLoader = new SandboxClassLoader(
                pkg.dexPath(), odex.getAbsolutePath(), nativeDir,
                pkg.classpathDir,
                SandboxClassLoader.frameworkParent(
                        host.getClassLoader()));
        r.verifyGuestClassLoader(preparedLoader, log);
        prepared.loader = preparedLoader;
        SandboxContext sandbox = new SandboxContext(host, storage,
                permissions, manifest.packageName, projectKey);
        sandbox.setGuestPaths(apk.getAbsolutePath(), nativeDir);
        sandbox.setGuestManifest(manifest, r);
        // 3) Recursos/assets da estrutura extraída.
        reportProgress(progress, "Carregando recursos do preview…", 0.9f);
        r.stage("preparacao: recursos/assets do guest");
        try {
            // Montagem pelo caminho do app instalado:
            // ApkAssets.loadFromPath + AssetManager.Builder
            // (system ApkAssets do zygote + pacote do guest
            // numa unica chamada setApkAssets, string block
            // inicializado no ctor do ApkAssets). O caminho
            // antigo (new AssetManager + addAssetPath de
            // framework duplicado + zip) deixava o guest
            // com cookie 28 e, ao fechar o AssetManager,
            // getApkAssets() vazio: resolveAttribute de
            // valor string (interpolator Material) estourava
            // AIOOBE length=0 index=27 no layout.
            String resourcesPath = pkg.resourcesZip()
                    .getAbsolutePath();
            AssetManager assets = buildGuestAssetManager(
                    resourcesPath);
            int apkAssetsCount = apkAssetsCount(assets);
            int cookie = apkAssetsCount;
            r.blackBox("recursos do guest: AssetManager@"
                    + Integer.toHexString(
                            System.identityHashCode(assets))
                    + " apkAssets=" + apkAssetsCount
                    + " guestCookie=" + cookie
                    + " caminho=" + resourcesPath);
            if (cookie == 0) {
                throw new IllegalStateException(
                        "estrutura extraída sem recursos legíveis");
            }
            holdAssetManagerRefs(assets);
            // Copia de config/metrics: objeto compartilhado com
            // o host vazava mudanca da IDE para o guest (e o
            // guest mutando config mexia na IDE).
            android.util.DisplayMetrics metrics =
                    new android.util.DisplayMetrics();
            metrics.setTo(host.getResources().getDisplayMetrics());
            Resources resources = new Resources(assets, metrics,
                    new Configuration(host.getResources()
                            .getConfiguration()));
            sandbox.setGuestResources(resources, assets);
            sandbox.setGuestClassLoader(preparedLoader);
            r.blackBox("Recursos carregados da estrutura "
                    + "(res + assets)");
        } catch (Throwable e) {
            String line = "Recursos da estrutura "
                    + "indisponíveis: " + r.causeChain(e);
            log.onLog(line);
            r.blackBox(line);
        }
        prepared.sandbox = sandbox;
        prepared.pkg = pkg;
        prepared.nativeDir = nativeDir;
        r.stage("preparacao: preflight do pacote");
        preflight(host, pkg, storage, log);
        r.stage("preparacao: preflight nativo/dex do guest");
        nativePreflight(host, pkg, preparedLoader, nativeDir,
                log);
        r.stage("preparacao: aquecendo classes do guest");
        warmUpClasses(preparedLoader, manifest, log);
        r.stage("preparacao concluida, aguardando launch");
        if (prepared.generation != r.generation.get()) {
            if (r.blackBoxOpen) {
                r.blackBoxOpen = false;
                r.removeShutdownHook();
                SandboxBlackBox.end(r.blackBoxFile, projectKey,
                        "preparacao cancelada antes do launch");
            }
            throw new IllegalStateException(
                    EngineTexts.t("s_tx_eng_82", "Preview cancelado na preparacao"));
        }
        return prepared;
    }

    /**
     * Apaga as cópias de .so das execuções anteriores. A
     * biblioteca já carregada continua mapeada no processo
     * mesmo sem o arquivo; o que não pode é o caminho se
     * repetir num ClassLoader novo.
     */
    void pruneNativeRuns(File runsRoot) {
        File[] runs = runsRoot.listFiles();
        if (runs == null) return;
        for (File run : runs) {
            com.opus.engine.Files.deleteRecursive(run);
        }
    }

    /** Poda pos-troca: apaga as copias .so anteriores
     *  menos a execucao que esta lancando (nativeDir e
     *  <runsRoot>/<runId>/<abi>). */
    void pruneNativeRunsExcept(File runsRoot,
                                       String nativeDir) {
        if (runsRoot == null) return;
        File[] runs = runsRoot.listFiles();
        if (runs == null) return;
        String keep = null;
        if (nativeDir != null) {
            File abiDir = new File(nativeDir);
            File runDir = abiDir.getParentFile();
            if (runDir != null) {
                keep = runDir.getAbsolutePath();
            }
        }
        for (File run : runs) {
            if (keep != null
                    && keep.equals(run.getAbsolutePath())) {
                continue;
            }
            com.opus.engine.Files.deleteRecursive(run);
        }
    }

    // ---------- preflight / warm-up / poda ----------

    /** Memória/espaço antes do launch: aviso honesto no log. */
    void preflight(Context host, SandboxPackage pkg,
                           SandboxStorage storage, SandboxRunner.Log log) {
        try {
            long dexBytes = 0;
            for (File dex : pkg.dexFiles) dexBytes += dex.length();
            Runtime runtime = Runtime.getRuntime();
            long heapFree = runtime.maxMemory()
                    - (runtime.totalMemory() - runtime.freeMemory());
            long usable = storage.root.getUsableSpace();
            r.blackBox("Preflight: dex "
                    + com.opus.engine.Files.humanSize(dexBytes)
                    + " · heap livre ~"
                    + com.opus.engine.Files.humanSize(
                            Math.max(0, heapFree))
                    + " · espaço livre "
                    + com.opus.engine.Files.humanSize(
                            Math.max(0, usable)));
            if (heapFree < dexBytes) {
                String line = "Aviso: heap livre menor que "
                        + "os dexes; o preview pode faltar "
                        + "memória (OOM) ao carregar classes";
                log.onLog(line);
                r.blackBox(line);
            }
            if (usable > 0 && usable < 64L * 1024 * 1024) {
                String line = "Aviso: pouco espaço livre no "
                        + "aparelho para o sandbox";
                log.onLog(line);
                r.blackBox(line);
            }
        } catch (Throwable ignored) {}
    }

    /**
     * Preflight nativo/dex antes do launch: biblioteca JNI
     * que registra classe que nao linka (supertipo fora do
     * conjunto de dex, ex. global synthetics/desugar
     * faltando) aborta o processo no JNI_OnLoad, sem
     * excecao Java. Detectavel aqui vira motivo nomeado na
     * caixa-preta e launch parado controlado, nao abort
     * silencioso no provider. Sem .so do guest, so a
     * completude de dex e registrada.
     */
    void nativePreflight(Context host,
            SandboxPackage pkg, DexClassLoader guestLoader,
            String nativeDir, SandboxRunner.Log log) {
        java.util.List<File> libs =
                new java.util.ArrayList<File>();
        if (nativeDir != null) {
            File[] files = new File(nativeDir).listFiles();
            if (files != null) {
                for (File file : files) {
                    if (file.isFile()
                            && file.getName().endsWith(".so")) {
                        libs.add(file);
                    }
                }
            }
        }
        if (libs.isEmpty()) libs = pkg.nativeLibFiles();
        SandboxNativePreflight.Result result =
                SandboxNativePreflight.check(pkg.dexFiles, libs,
                        SandboxClassLoader.frameworkParent(
                                host.getClassLoader()),
                        guestLoader);
        String summary = "Preflight nativo/dex: "
                + result.summary();
        r.blackBox(summary);
        for (String problem : result.problems) {
            r.blackBox("  " + problem);
        }
        // Problema nao fatal: 1 linha-resumo no console.
        // Fatal nao loga aqui: o throw abaixo vira a linha
        // de erro uma vez so, sem duplicar summary+motivo.
        if (!result.problems.isEmpty()
                && result.fatal.isEmpty()) {
            log.onLog(EngineTexts.t("s_tx_eng_104", "Aviso: {0} problema(s) nao fatais (caixa-preta)",
                    result.problems.size()));
        }
        if (!result.fatal.isEmpty()) {
            String reason = result.fatal.get(0);
            r.blackBox("launch parado no preflight nativo: "
                    + reason);
            throw new IllegalStateException(
                    EngineTexts.t("s_tx_eng_105", "Preview nao sobe: {0}", reason));
        }
    }

    /** Pré-aquece loadClass sem inicializar, em background. */
    void warmUpClasses(DexClassLoader preparedLoader,
                               SandboxManifest manifest, SandboxRunner.Log log) {
        // Activity NAO entra: Application+providers sobem
        // antes de carregar/inicializar a classe dela.
        String[] names = new String[]{
                manifest.applicationClass,
                "opus.debug.DebugCore"};
        for (String name : names) {
            if (name == null || name.isEmpty()) continue;
            try {
                preparedLoader.loadClass(name);
            } catch (Throwable e) {
                r.blackBox("Pré-carga: " + name
                        + " não carregou (" + r.causeChain(e)
                        + ")");
            }
        }
    }

    /** Poda de odex: mantém o atual e o anterior mais novo. */
    void pruneOdex(File odexDir, File keep) {
        File[] dirs = odexDir.listFiles();
        if (dirs == null) return;
        java.util.List<File> others =
                new java.util.ArrayList<File>();
        for (File dir : dirs) {
            if (!dir.getAbsolutePath().equals(
                    keep.getAbsolutePath())) {
                others.add(dir);
            }
        }
        java.util.Collections.sort(others,
                new java.util.Comparator<File>() {
                    @Override public int compare(File a, File b) {
                        long diff = b.lastModified()
                                - a.lastModified();
                        return diff > 0 ? 1 : diff < 0 ? -1 : 0;
                    }
                });
        for (int i = 1; i < others.size(); i++) {
            com.opus.engine.Files.deleteRecursive(others.get(i));
        }
    }
}
