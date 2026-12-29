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
        SandboxContext.resetContainmentLog();
        r.lastConfiguration = new Configuration(r.hostContext
                .getResources().getConfiguration());
        r.installGuestCrashHandler(log);
        r.installLooperGuard();
        android.view.Choreographer.getInstance()
                .postFrameCallback(r.assetsFrameGuard);
        tryWebViewSuffix(log);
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
