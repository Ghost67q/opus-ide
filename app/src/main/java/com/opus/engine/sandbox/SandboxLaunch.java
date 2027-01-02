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
 * Lancamento do guest na thread principal: debug
 * injetado, Application, tema, ciclo de vida e
 * limites honestos da sessao.
 */
final class SandboxLaunch {

    final SandboxRunner r;

    SandboxLaunch(SandboxRunner r) {
        this.r = r;
    }

    View launchPreparedInner(SandboxRunner.Prepared prepared, SandboxRunner.Log log)
            throws Exception {
        r.hostContext = prepared.host;
        r.apkFile = prepared.apk;
        r.manifest = prepared.manifest;
        r.sandbox = prepared.sandbox;
        r.sessionPermissions = prepared.permissions;
        r.pkg = prepared.pkg;
        r.nativeDir = prepared.nativeDir;
        r.projectKey = prepared.projectKey;
        r.sessionLog = log;
        r.guestPackageName = r.manifest.packageName == null
                ? "" : r.manifest.packageName;
        r.crashLoaderRef =
                new java.lang.ref.WeakReference<ClassLoader>(
                        r.loader);
        r.mainAliveAtMs = System.currentTimeMillis();
        r.mainStuckLoggedAtMs = 0;
        r.sessionActive = true;
        r.startVirtualLimits(prepared);
        r.mainHandler.removeCallbacks(r.finishPoll);
        r.mainHandler.postDelayed(r.finishPoll, 60);
        r.stage("launch: contencao e identidade do guest");
        releaseIdeMemory(log);
        r.loggedOnce.clear();
        r.detailOnce.clear();
        r.endReasonLogged = false;
        r.lastEndReason = null;
        r.manualEndMarked = false;
        SandboxContext.resetContainmentLog();
        r.lastConfiguration = new Configuration(r.hostContext
                .getResources().getConfiguration());
        r.installGuestCrashHandler(log);
        r.installLooperGuard();
        android.view.Choreographer.getInstance()
                .postFrameCallback(r.assetsFrameGuard);
        tryWebViewSuffix(log);
        if (prepared.usesWebView) prewarmWebView(log);
        // Identidade/tema do guest nos recursos dele, sem
        // carregar classe nenhuma do guest ainda.
        r.guestRes = r.resolveGuestRes(r.sandbox, r.manifest, log);
        r.windowTokenLogged = false;
        // Contencao antes de qualquer codigo do guest rodar
        // (Application.onCreate ja pode pedir permissao,
        // abrir tela ou chamar finish).
        r.installInstrumentation(log);
        r.installSessionServiceProxies(log);
        // Ordem real do Android: factory -> Application
        // (attachBaseContext) -> providers por initOrder ->
        // Application.onCreate. So depois a Activity.
        r.stage("launch: appComponentFactory do guest");
        r.componentFactory = r.instantiateFactory(log);
        r.guestApplication = r.createGuestApplication(log);
        r.wrapGuestHandlerIfNeeded();
        r.blackBox("Application do guest executada: "
                + (r.guestApplication == null ? "(nenhuma)"
                        : r.guestApplication.getClass().getName()));
        // DebugCore depois da Application registrada e criada:
        // o provider de debug no preview nao sobe sozinho
        // (processo e o da IDE), entao o runner sobe explicito.
        r.stage("launch: debug injetado");
        r.startDebugCore(r.sandbox, log);
        logHonesty(log);
        Intent launch = new Intent(Intent.ACTION_MAIN);
        launch.addCategory(Intent.CATEGORY_LAUNCHER);
        launch.setComponent(new ComponentName(
                r.manifest.packageName, r.manifest.launcherActivity));
        Bundle saved = null;
        if (r.relaunchState != null
                && r.manifest.launcherActivity.equals(
                        r.relaunchActivity)) {
            saved = r.relaunchState;
            r.blackBox("Estado salvo restaurado no relancamento");
        }
        r.relaunchState = null;
        r.relaunchActivity = "";
        r.stage("launch: tela inicial "
                + r.manifest.launcherActivity);
        SandboxEntry entry = r.pushActivity(launch, null, -1, saved);
        if (!r.sessionActive) {
            // Guest encerrou ja na abertura (finish no
            // onCreate): motivo ja logado, sem erro falso
            // de "nao criou tela" nem decor pra anexar.
            return null;
        }
        if (entry == null || entry.decor == null) {
            throw new IllegalStateException(
                    EngineTexts.t("s_tx_eng_84", "Activity sem tela (setContentView)"));
        }
        r.stage("preview rodando: "
                + r.manifest.launcherActivity);
        r.startedAtMs = System.currentTimeMillis();
        r.startupMs = r.startedAtMs - prepared.runStarted;
        r.blackBox("Activity principal executada no ambiente controlado");
        r.mainHandler.removeCallbacks(r.finishPoll);
        r.mainHandler.postDelayed(r.finishPoll, 60);
        return entry.decor;
    }

    /**
     * Limites honestos da sessao (isolado x embutido,
     * uid/socket, token/janela, externo com aprovacao):
     * texto integral na caixa-preta, nada no console —
     * despejar as 4 linhas explicativas a cada launch
     * era o flood. No console fica 1 linha de etapa
     * (rodando + modo, de quem hospeda) e, no embutido,
     * o aviso curto de risco de quem lancou.
     */
    void logHonesty(SandboxRunner.Log log) {
        if (r.isolatedProcess) {
            r.blackBox("Preview isolado: guest no processo "
                    + ":preview, separado da IDE; crash "
                    + "nativo/abort, System.exit/killProcess, "
                    + "OOM-kill e ANR derrubam so o preview "
                    + "— a IDE detecta pelo binder e continua "
                    + "aberta no projeto (caixa-preta guarda "
                    + "a ultima etapa)");
            r.blackBox("Preview isolado: mesmo uid da IDE — "
                    + "processo separa morte, nao separa "
                    + "permissao real do Android, socket cru "
                    + "nem arquivos; permissoes sao simulacao "
                    + "de checkSelfPermission na ponte e rede "
                    + "negada responde sem rede na ponte, "
                    + "socket cru segue limite declarado");
        } else {
            r.blackBox("Preview embutido (fallback): mesmo "
                    + "processo/uid da IDE; permissões "
                    + "são simulação de checkSelfPermission e o "
                    + "rede negada responde sem rede na ponte, "
                    + "mas socket cru no mesmo processo e limite "
                    + "declarado");
            r.blackBox("Preview embutido: crash Java do guest "
                    + "(thread principal, fundo, binder, "
                    + "layout/input, classe/link, OOM "
                    + "recuperavel) e contido: sessao encerra "
                    + "com motivo e a IDE segue viva; crash "
                    + "nativo (SIGSEGV), System.exit/"
                    + "killProcess, OOM-kill do sistema e ANR "
                    + "nao sao interceptaveis em Java no mesmo "
                    + "processo e derrubam junto com a IDE — "
                    + "ligue o preview isolado pra separar");
        }
        r.blackBox("Preview: navegação/serviços/broadcast do "
                + "guest são locais; externo so abre com "
                + "aprovacao no dialogo da IDE");
        r.blackBox("Preview: dialogo/popup do guest abre como "
                + "janela filha da janela do host (sobre a "
                + "tela inteira, sem recorte da caixa do "
                + "preview); finish/back/permissoes contidos "
                + "no token proprio do guest");
    }

    void tryWebViewSuffix(SandboxRunner.Log log) {
        if (r.webViewSuffixTried) return;
        r.webViewSuffixTried = true;
        try {
            String suffix = r.projectKey == null ? "preview"
                    : r.projectKey.replaceAll("[^A-Za-z0-9_.-]", "_");
            android.webkit.WebView.setDataDirectorySuffix(
                    "opus-preview-" + suffix);
            r.blackBox("WebView: dados isolados por projeto "
                    + "(suffix opus-preview-" + suffix + ")");
        } catch (Throwable e) {
            // Ja houve WebView no processo (IDE ou preview
            // anterior): suffix nao pode mais mudar.
            String line = "WebView: suffix por projeto não "
                    + "aplicado (WebView já usada no "
                    + "processo); dados compartilhados com "
                    + "a IDE: " + e;
            log.onLog(line);
            r.blackBox(line);
        }
    }

    static boolean webViewWarmed;
    static android.webkit.WebView webViewWarmInstance;
    static volatile boolean webViewReady;
    static SandboxWebViewContext webViewContext;

    /**
     * Chromium inicializa uma vez por processo, mas a
     * inicializacao e assincrona: o construtor da primeira
     * WebView posta o startup na fila principal e retorna
     * (provado: aquecimento da 18.223 levou 0,4s e o guest,
     * lancado na mesma mensagem, travou pra sempre em
     * WebViewChromium.init esperando um startup cuja tarefa
     * estava atras da mensagem de launch na fila — deadlock
     * na thread principal, ANR). Aquecer nao basta: precisa
     * deixar a fila principal drenar ate o Chromium ficar
     * pronto de verdade (callback de evaluateJavascript de
     * uma pagina em branco) antes de qualquer codigo do
     * guest rodar. A bomba abaixo despacha mensagens da
     * fila principal ate o pronto ou timeout nomeado; sem
     * pronto no timeout, segue e o watchdog grava o dump.
     */
    void prewarmWebView(SandboxRunner.Log log) {
        if (r.hostContext == null) return;
        // Delegado da sessao atual no wrapper que vira
        // base do contexto guardado do Chromium (ver
        // pointChromiumAtGuestContext): android_asset
        // resolve nos assets do guest, nao nos da IDE.
        // Atualiza mesmo com Chromium ja pronto (troca
        // de projeto no mesmo processo).
        SandboxWebViewContext.guest = r.sandbox;
        if (webViewReady) {
            pointChromiumAtGuestContext(log);
            return;
        }
        r.stage("launch: aquecendo WebView (Chromium)");
        ClassLoader previous = Thread.currentThread()
                .getContextClassLoader();
        try {
            Thread.currentThread().setContextClassLoader(
                    SandboxLaunch.class.getClassLoader());
            if (!webViewWarmed) {
                webViewWarmed = true;
                Context hostApp =
                        r.hostContext.getApplicationContext();
                if (webViewContext == null) {
                    webViewContext = new SandboxWebViewContext(
                            hostApp != null ? hostApp
                                    : r.hostContext);
                }
                android.webkit.WebView warm =
                        new android.webkit.WebView(
                                webViewContext);
                webViewWarmInstance = warm;
                warm.getSettings().setJavaScriptEnabled(true);
                warm.setWebViewClient(
                        new android.webkit.WebViewClient() {
                    @Override public void onPageFinished(
                            android.webkit.WebView view,
                            String url) {
                        webViewReady = true;
                    }
                });
                warm.loadUrl("about:blank");
                warm.evaluateJavascript("1",
                        new android.webkit.ValueCallback<String>() {
                    @Override public void onReceiveValue(
                            String value) {
                        webViewReady = true;
                    }
                });
            }
            long start = System.currentTimeMillis();
            boolean ready = pumpMainUntilWebViewReady(15000);
            long took = System.currentTimeMillis() - start;
            if (ready) {
                // Provider guardou a Application da IDE,
                // nao este contexto: instala o wrapper do
                // guest como base do contexto guardado.
                pointChromiumAtGuestContext(log);
                r.blackBox("WebView: Chromium pronto antes "
                        + "do guest (" + took + "ms de fila "
                        + "principal drenada)");
                // Sem destroy: destruir a unica WebView
                // agenda teardown do Chromium e o guest
                // cria a dele logo em seguida. A instancia
                // de aquecimento fica viva no processo
                // (contexto de aplicacao, sem vazar tela).
            } else {
                String line = "WebView: Chromium nao ficou "
                        + "pronto em 15s de aquecimento; "
                        + "seguindo pro guest mesmo assim";
                log.onLog(line);
                r.blackBox(line);
            }
        } catch (Throwable e) {
            String line = "WebView: aquecimento falhou: " + e;
            log.onLog(line);
            r.blackBox(line);
        } finally {
            Thread.currentThread()
                    .setContextClassLoader(previous);
        }
    }

    /**
     * O provider do WebView ignora o contexto passado
     * pra WebView: na inicializacao ele pega a
     * Application real do processo (a da IDE) via
     * WebViewDelegate.getApplication(), embrulha em
     * ClassLoaderContextWrapper e guarda em
     * ContextUtils.sApplicationContext. Aquecer com
     * wrapper nao muda isso — provado na 18.226: asset
     * do guest nao carregava e o reapontamento falhava
     * em getProviderClassLoader, metodo que nao existe
     * no WebViewFactory. E
     * AndroidProtocolHandler.openAsset resolve
     * file:///android_asset/ em
     * ContextUtils.getApplicationContext().getAssets(),
     * ou seja, nos assets da IDE, onde o arquivo do
     * guest nao existe. O empacotamento estava certo:
     * resources.zip leva assets/<arquivo> e o
     * AssetManager do guest abre (prova abaixo).
     *
     * Correcao: achar o classloader real do provider
     * (mProvider da WebView aquecida,
     * WebViewFactory.sProviderInstance ou getProvider()),
     * ler o contexto guardado e trocar a BASE dele
     * (ContextWrapper.mBase) pelo wrapper dinamico do
     * guest. O wrapper do Chromium fica por fora
     * (classloader e recursos de UI dele intactos) e
     * getAssets() passa a delegar pro guest da sessao.
     * Sem sessao o wrapper delega pro host, entao a
     * troca nao vaza asset do guest pra IDE depois.
     */
    void pointChromiumAtGuestContext(
            SandboxRunner.Log log) {
        try {
            r.tryHiddenApiExemptions();
            if (webViewContext == null) {
                Context hostApp =
                        r.hostContext.getApplicationContext();
                webViewContext = new SandboxWebViewContext(
                        hostApp != null ? hostApp
                                : r.hostContext);
            }
            StringBuilder failures = new StringBuilder();
            ClassLoader providerLoader =
                    webViewProviderLoader(failures);
            if (providerLoader == null) {
                r.blackBox("WebView: nao deu pra achar o "
                        + "classloader do provider do "
                        + "WebView: " + failures);
                probeChromiumAssets(null);
                return;
            }
            // Nome da classe nao e estavel: provider
            // Google ofusca (18.227: ContextUtils deu
            // ClassNotFoundException pelo classloader
            // certo e nada executou). Descoberta le o
            // dex do provider e acha o campo Context
            // que AndroidProtocolHandler le.
            StringBuilder detail = new StringBuilder();
            java.lang.reflect.Field field =
                    SandboxChromiumContext
                            .applicationContextField(
                                    providerLoader, detail,
                                    webViewProviderFiles());
            r.blackBox("WebView: classloader do "
                    + "provider=" + providerLoader
                    + " · " + detail);
            if (field == null) {
                probeChromiumAssets(null);
                return;
            }
            Context current = (Context) field.get(null);
            if (current == null) {
                field.set(null, webViewContext);
                r.blackBox("WebView: contexto do Chromium "
                        + "estava nulo, wrapper do guest "
                        + "instalado (android_asset)");
            } else if (current == webViewContext) {
                r.blackBox("WebView: contexto do Chromium "
                        + "ja e o wrapper do guest "
                        + "(android_asset)");
            } else if (current instanceof
                    android.content.ContextWrapper) {
                android.content.ContextWrapper wrapper =
                        (android.content.ContextWrapper)
                                current;
                if (wrapper.getBaseContext()
                        != webViewContext) {
                    java.lang.reflect.Field mBase =
                            android.content.ContextWrapper
                                    .class
                                    .getDeclaredField("mBase");
                    mBase.setAccessible(true);
                    mBase.set(wrapper, webViewContext);
                    // Cache de getApplicationContext() do
                    // wrapper do Chromium apontava pro
                    // contexto velho (IDE): limpa pra
                    // recalcular sobre a base nova. O
                    // cache e campo do mesmo tipo do
                    // wrapper (nome ofuscado, nao
                    // mApplicationContext); campo de
                    // outro tipo (override de recursos do
                    // provider) fica intacto.
                    for (java.lang.reflect.Field cached
                            : wrapper.getClass()
                                    .getDeclaredFields()) {
                        try {
                            if (cached.getType()
                                    != wrapper.getClass()
                                    || java.lang.reflect
                                            .Modifier.isStatic(
                                                    cached
                                                    .getModifiers())) {
                                continue;
                            }
                            cached.setAccessible(true);
                            Object value = cached.get(wrapper);
                            if (value != null
                                    && value != wrapper) {
                                cached.set(wrapper, null);
                            }
                        } catch (Throwable ignored) {}
                    }
                    r.blackBox("WebView: base do contexto "
                            + "do Chromium trocada pro "
                            + "guest ("
                            + current.getClass().getName()
                            + " -> pacote "
                            + webViewContext.getPackageName()
                            + ", android_asset)");
                }
            } else {
                field.set(null, webViewContext);
                r.blackBox("WebView: contexto do Chromium "
                        + "substituido pelo wrapper do "
                        + "guest (android_asset)");
            }
            probeChromiumAssets((Context) field.get(null));
        } catch (Throwable e) {
            r.blackBox("WebView: reapontar contexto "
                    + "falhou: " + e);
        }
    }

    /**
     * APK(s) do provider do WebView pela fonte
     * confiavel: PackageInfo do provider atual
     * (sourceDir + splits). Fallback da descoberta
     * no dex, sem depender de campo interno do
     * classloader.
     */
    java.util.List<File> webViewProviderFiles() {
        java.util.List<File> out =
                new java.util.ArrayList<File>();
        try {
            PackageInfo info = android.webkit.WebView
                    .getCurrentWebViewPackage();
            ApplicationInfo app = info == null
                    ? null : info.applicationInfo;
            if (app != null) {
                if (app.sourceDir != null) {
                    out.add(new File(app.sourceDir));
                }
                if (app.splitSourceDirs != null) {
                    for (String split
                            : app.splitSourceDirs) {
                        out.add(new File(split));
                    }
                }
            }
        } catch (Throwable ignored) {}
        return out;
    }

    /**
     * Classloader real do provider do WebView (onde
     * org.chromium.* mora). Nao existe
     * WebViewFactory.getProviderClassLoader: o caminho
     * e o objeto provider ja criado no processo.
     */
    ClassLoader webViewProviderLoader(
            StringBuilder failures) {
        try {
            if (webViewWarmInstance != null) {
                java.lang.reflect.Field f =
                        android.webkit.WebView.class
                                .getDeclaredField("mProvider");
                f.setAccessible(true);
                Object provider = f.get(webViewWarmInstance);
                if (provider != null) {
                    return provider.getClass()
                            .getClassLoader();
                }
                failures.append("mProvider nulo; ");
            }
        } catch (Throwable e) {
            failures.append("mProvider: ").append(e)
                    .append("; ");
        }
        try {
            Class<?> factory = Class.forName(
                    "android.webkit.WebViewFactory");
            try {
                java.lang.reflect.Field f = factory
                        .getDeclaredField(
                                "sProviderInstance");
                f.setAccessible(true);
                Object provider = f.get(null);
                if (provider != null) {
                    return provider.getClass()
                            .getClassLoader();
                }
                failures.append("sProviderInstance nulo; ");
            } catch (Throwable e) {
                failures.append("sProviderInstance: ")
                        .append(e).append("; ");
            }
            java.lang.reflect.Method getProvider = factory
                    .getDeclaredMethod("getProvider");
            getProvider.setAccessible(true);
            Object provider = getProvider.invoke(null);
            if (provider != null) {
                return provider.getClass().getClassLoader();
            }
            failures.append("getProvider nulo; ");
        } catch (Throwable e) {
            failures.append("WebViewFactory: ").append(e)
                    .append("; ");
        }
        return null;
    }

    /**
     * Prova na caixa-preta onde o asset se perde:
     * empacotamento (guest abre o primeiro asset do
     * pacote) x resolucao do Chromium (contexto
     * guardado abre o mesmo arquivo). Sem asset no
     * projeto, so identidade/pacote.
     */
    void probeChromiumAssets(Context chromiumContext) {
        try {
            AssetManager guestAssets = r.sandbox != null
                    ? r.sandbox.getAssets() : null;
            // Fonte da prova: AssetManager do guest.
            // pkg.assetEntries e limpada em
            // releaseIdeMemory antes do launch — era
            // por isso que a prova dizia "sem asset"
            // com asset no pacote (18.228).
            String first = firstGuestAsset(
                    guestAssets, "");
            // AndroidProtocolHandler desembrulha o
            // wrapper do Chromium pra base antes de
            // getAssets(): a prova mede o mesmo
            // caminho, nao o getAssets() do embrulho
            // (que resolve no override do provider).
            Context effective = chromiumContext;
            if (effective instanceof
                    android.content.ContextWrapper
                    && ((android.content.ContextWrapper)
                            effective).getBaseContext()
                            == webViewContext) {
                effective = webViewContext;
            }
            StringBuilder line = new StringBuilder(
                    "WebView: prova de assets · pacote do "
                            + "contexto do Chromium=");
            line.append(effective == null ? "null"
                    : effective.getPackageName());
            line.append(" · assets do Chromium == assets "
                    + "do guest: ")
                    .append(effective != null
                            && guestAssets != null
                            && effective.getAssets()
                                    == guestAssets);
            if (first != null) {
                line.append(" · guest abre ").append(first)
                        .append(": ")
                        .append(canOpenAsset(guestAssets,
                                first));
                line.append(" · Chromium abre ")
                        .append(first).append(": ")
                        .append(effective != null
                                && canOpenAsset(
                                        effective.getAssets(),
                                        first));
            } else {
                line.append(" · projeto sem asset pra "
                        + "provar");
            }
            r.blackBox(line.toString());
        } catch (Throwable e) {
            r.blackBox("WebView: prova de assets falhou: "
                    + e);
        }
    }

    /** Primeiro arquivo de asset do guest (recursivo). */
    String firstGuestAsset(AssetManager assets,
            String dir) {
        if (assets == null) return null;
        try {
            String[] names = assets.list(dir);
            if (names == null) return null;
            java.util.Arrays.sort(names);
            for (String name : names) {
                String path = dir.isEmpty()
                        ? name : dir + "/" + name;
                String[] children = assets.list(path);
                if (children == null
                        || children.length == 0) {
                    if (canOpenAsset(assets, path)) {
                        return path;
                    }
                } else {
                    String found = firstGuestAsset(
                            assets, path);
                    if (found != null) return found;
                }
            }
        } catch (Throwable ignored) {}
        return null;
    }

    boolean canOpenAsset(AssetManager assets, String name) {
        if (assets == null) return false;
        java.io.InputStream in = null;
        try {
            in = assets.open(name);
            return true;
        } catch (Throwable e) {
            return false;
        } finally {
            if (in != null) {
                try { in.close(); } catch (Throwable ignored) {}
            }
        }
    }

    /**
     * Despacha mensagens da fila principal ate o Chromium
     * sinalizar pronto ou o timeout. So na thread
     * principal, antes do guest: as mensagens despachadas
     * sao as do startup do Chromium e da UI do host.
     * MessageQueue.next() e hidden API; reflexao barrada
     * devolve false e o launch segue como antes.
     */
    boolean pumpMainUntilWebViewReady(long timeoutMs) {
        if (webViewReady) return true;
        if (Looper.myLooper() != Looper.getMainLooper()) {
            return false;
        }
        try {
            android.os.MessageQueue queue = Looper.myQueue();
            java.lang.reflect.Method next =
                    android.os.MessageQueue.class
                            .getDeclaredMethod("next");
            next.setAccessible(true);
            java.lang.reflect.Method recycle =
                    android.os.Message.class
                            .getDeclaredMethod("recycleUnchecked");
            recycle.setAccessible(true);
            Handler handler = new Handler(Looper.getMainLooper());
            final boolean[] timedOut = new boolean[1];
            handler.postDelayed(new Runnable() {
                @Override public void run() {
                    timedOut[0] = true;
                }
            }, timeoutMs);
            while (!webViewReady && !timedOut[0]) {
                android.os.Message msg =
                        (android.os.Message) next.invoke(queue);
                if (msg == null) break;
                try {
                    if (msg.getTarget() != null) {
                        msg.getTarget().dispatchMessage(msg);
                    }
                } catch (Throwable ignored) {
                    // Mensagem da fila durante o aquecimento:
                    // erro dela nao pode derrubar o launch.
                } finally {
                    try { recycle.invoke(msg); }
                    catch (Throwable ignored) {}
                }
            }
            return webViewReady;
        } catch (Throwable e) {
            r.blackBox("WebView: bomba da fila principal "
                    + "indisponivel: " + e);
            return webViewReady;
        }
    }

    /** TCCL do guest em todo ponto de entrada. */
    <T> T withGuestClassLoader(
            java.util.concurrent.Callable<T> call) throws Exception {
        ClassLoader previous = Thread.currentThread()
                .getContextClassLoader();
        if (r.loader != null) {
            Thread.currentThread().setContextClassLoader(r.loader);
        }
        try {
            return call.call();
        } finally {
            Thread.currentThread().setContextClassLoader(previous);
            // Guest pode ter trocado o handler de crash
            // dentro da chamada (provider/Application/
            // lifecycle/service): envolve ja na saida, sem
            // esperar o poll/watchdog.
            r.wrapGuestHandlerIfNeeded();
        }
    }

    void withGuestClassLoader(final Runnable call) {
        ClassLoader previous = Thread.currentThread()
                .getContextClassLoader();
        if (r.loader != null) {
            Thread.currentThread().setContextClassLoader(r.loader);
        }
        try {
            call.run();
        } finally {
            Thread.currentThread().setContextClassLoader(previous);
            r.wrapGuestHandlerIfNeeded();
        }
    }

    /** TCCL da IDE: diálogo/abertura externa são da IDE,
     *  classe e tema do guest não vazam pra eles. */
    <T> T withIdeClassLoader(
            java.util.concurrent.Callable<T> call) throws Exception {
        ClassLoader previous = Thread.currentThread()
                .getContextClassLoader();
        Thread.currentThread().setContextClassLoader(
                SandboxRunner.class.getClassLoader());
        try {
            return call.call();
        } finally {
            Thread.currentThread().setContextClassLoader(previous);
        }
    }

    void withIdeClassLoader(final Runnable call) {
        try {
            withIdeClassLoader(
                    new java.util.concurrent.Callable<Object>() {
                        @Override public Object call() {
                            call.run();
                            return null;
                        }
                    });
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    public void log(String line) {
        // Toda linha do console da sessao tambem vai pra
        // caixa-preta: contencao, erro e motivo de fim
        // sobrevivem a morte do processo. Log nunca lanca:
        // console quebrado nao vira crash da sessao/IDE.
        try {
            if (r.deferBlackBox) {
                r.deferredBlackBox.add(line);
            } else if (r.blackBoxOpen) {
                SandboxBlackBox.event(r.blackBoxFile, line);
            }
        } catch (Throwable ignored) {}
        SandboxRunner.Log log = r.sessionLog;
        try {
            if (log != null) log.onLog(line);
            else android.util.Log.i("OpusSandbox", line);
        } catch (Throwable e) {
            android.util.Log.e("OpusSandbox",
                    "console da sessao falhou ao logar: " + e
                            + " · linha: " + line);
        }
    }

    /**
     * System.exit do guest mata o processo junto, mas roda
     * shutdown hooks da VM antes: o hook grava o rastro na
     * caixa-preta sincronizado. Crash nativo/OOM kill nao
     * roda hook — ai vale o heartbeat + ausencia de FIM.
     */
    void installShutdownHook() {
        removeShutdownHook();
        final File file = r.blackBoxFile;
        r.shutdownHook = new Thread(new Runnable() {
            @Override public void run() {
                SandboxBlackBox.event(file,
                        "SHUTDOWN da VM (System.exit do guest "
                                + "ou desligamento) com preview "
                                + "aberto · "
                                + SandboxBlackBox.heapLine());
            }
        }, "opus-preview-blackbox");
        try {
            Runtime.getRuntime().addShutdownHook(r.shutdownHook);
        } catch (Throwable ignored) {
            r.shutdownHook = null;
        }
    }

    void removeShutdownHook() {
        if (r.shutdownHook == null) return;
        try {
            Runtime.getRuntime()
                    .removeShutdownHook(r.shutdownHook);
        } catch (Throwable ignored) {}
        r.shutdownHook = null;
    }

    /**
     * Heap e compartilhado IDE+guest (largeHeap): cache da
     * IDE nao pode competir com app grande carregando.
     * Solta o que e reconstruivel (templates em memoria,
     * listas da estrutura extraida) e pede GC antes do
     * guest subir, com numero no log/caixa-preta.
     */
    void releaseIdeMemory(SandboxRunner.Log log) {
        try {
            long before = r.usedHeap();
            com.opus.engine.TemplateAssets.clearCache();
            if (r.pkg != null) {
                // Listas de nomes da estrutura (milhares de
                // XMLs/assets): ja logadas, nao servem mais
                // depois do launch.
                r.pkg.xmlEntries.clear();
                r.pkg.assetEntries.clear();
                r.pkg.classpathEntries.clear();
            }
            System.gc();
            long after = r.usedHeap();
            String line = (r.isolatedProcess
                    ? "Memória do processo :preview liberada"
                            + " antes do launch: heap usado "
                    : "Memória da IDE liberada antes do "
                            + "launch: heap usado ")
                    + (before / 1048576L)
                    + " MB -> " + (after / 1048576L)
                    + " MB · teto do processo "
                    + (Runtime.getRuntime().maxMemory()
                            / 1048576L) + " MB (largeHeap, "
                    + (r.isolatedProcess
                            ? "heap proprio do :preview)"
                            : "compartilhado IDE+guest)");
            // Numero de heap e diagnostico, nao etapa:
            // so caixa-preta.
            r.blackBox(line);
        } catch (Throwable ignored) {}
    }
}
