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
 * Executa a Activity principal dentro da IDE, sem instalar e
 * sem executar o APK direto: o SandboxPackage filtra dexes,
 * assets, res/XML e manifest para a estrutura padronizada, o
 * runner carrega os dexes extraídos, entrega o contexto
 * sandbox e captura a view criada para exibir no preview.
 * Ambiente de desenvolvimento: apps que dependem de serviços
 * do sistema instalados podem não rodar por completo aqui.
 */
public final class SandboxRunner implements SandboxHost,
        PreviewInspector.Session {

    final SandboxPrepare prepareOps = new SandboxPrepare(this);
    final SandboxLaunch launchOps = new SandboxLaunch(this);
    final SandboxVirtualLimits limitsOps = new SandboxVirtualLimits(this);
    final SandboxGuestResources resourcesOps = new SandboxGuestResources(this);
    final SandboxLifecycle lifecycleOps = new SandboxLifecycle(this);
    final SandboxAttach attachOps = new SandboxAttach(this);
    final SandboxExternalIntents externalOps = new SandboxExternalIntents(this);
    final SandboxActivityStack stackOps = new SandboxActivityStack(this);
    final SandboxPermissionRequests permissionOps =
            new SandboxPermissionRequests(this);
    final SandboxGuestServices guestServicesOps = new SandboxGuestServices(this);
    final SandboxServiceProxies proxyOps = new SandboxServiceProxies(this);
    final SandboxCrashShield crashOps = new SandboxCrashShield(this);
    final SandboxTeardown stopOps = new SandboxTeardown(this);

    public interface Log {
        void onLog(String line);
    }

    Activity guest;
    volatile DexClassLoader loader;
    Class<?> debugCoreClass;
    SandboxContext sandbox;
    /** Permissoes/toggles da sessao viva (orientacao e
     *  demais toggles do Ambiente virtual). */
    volatile SandboxPermissions sessionPermissions;
    android.app.Application guestApplication;

    // ---- sessao de app real (parte 2) ----
    Context hostContext;
    File apkFile;
    SandboxManifest manifest;
    SandboxPackage pkg;
    String nativeDir;
    String projectKey = "";
    SandboxGuestRes guestRes;
    Log sessionLog;
    /** Volatile: watchdog da blindagem e handler de crash
     *  leem fora da thread principal. */
    volatile boolean sessionActive;
    /** True quando a sessao roda no processo :preview
     *  (preview isolado): morte por sinal/System.exit/OOM
     *  derruba so aquele processo. False = embutido, mesmo
     *  processo da IDE (fallback declarado). Quem hospeda
     *  declara; o runner nao adivinha pelo nome. */
    volatile boolean isolatedProcess;

    public void setIsolatedProcess(boolean isolated) {
        isolatedProcess = isolated;
    }

    public boolean isIsolatedProcess() {
        return isolatedProcess;
    }
    /** Pacote do guest retido apos o stop: crash tardio de
     *  thread residua ainda classifica como guest. */
    volatile String guestPackageName = "";
    /** Loader do guest p/ classificar crash apos o stop
     *  (loader da sessao e anulado no stop): fraco, nao
     *  segura as classes do guest vivas sozinho. */
    volatile java.lang.ref.WeakReference<ClassLoader>
            crashLoaderRef;
    /** Ultimo sinal da thread principal (finishPoll):
     *  watchdog grava a pilha do main se ela travar com
     *  preview aberto (launch/provider/hang). */
    volatile long mainAliveAtMs;
    volatile long mainStuckLoggedAtMs;
    /** Linhas de diagnostico ja mostradas nesta sessao
     *  (contencao/proxy/trim): 1x por chave, sem flood e
     *  sem sumir — fechamento silencioso e bug. */
    final java.util.Set<String> loggedOnce =
            java.util.Collections.synchronizedSet(
                    new java.util.HashSet<String>());
    /** Detalhe (so caixa-preta) ja gravado nesta sessao:
     *  1x por chave, sem flood nem no arquivo. */
    final java.util.Set<String> detailOnce =
            java.util.Collections.synchronizedSet(
                    new java.util.HashSet<String>());
    /** Motivo do fim ja logado: stop interno nao duplica. */
    boolean endReasonLogged;
    /** Motivo real do fim (finish/crash/parada/falha):
     *  vai pra linha FIM da caixa-preta e pro card da aba
     *  Build, nao so pro console. */
    String lastEndReason;
    /** Encerramento intencional ja marcado na caixa-preta
     *  (back/finish na raiz, parada pedida, troca): se o
     *  processo morrer durante o destroy do guest, a IDE
     *  le o marcador e trata como fechamento manual, nao
     *  como crash. 1x por sessao. */
    boolean manualEndMarked;
    /** Ultimo erro do guest (inspecao MCP le daqui). */
    volatile String lastGuestError = "";
    volatile long lastGuestErrorAtMs;
    /** Caixa-preta da sessao (arquivo sincronizado): o
     *  console vive em memoria e morre com o processo;
     *  aqui o rastro sobrevive a OOM/crash nativo/exit. */
    File blackBoxFile;
    volatile boolean blackBoxOpen;
    /** Preparacao da nova versao com a sessao anterior
     *  viva (troca de sessao): a caixa-preta da nova so
     *  abre no launch, depois da antiga parar — abrir na
     *  preparacao fecharia/rotacionaria a da antiga e
     *  misturaria as duas. Linhas da preparacao ficam
     *  neste buffer e entram na caixa nova ao abrir. */
    volatile boolean deferBlackBox;
    final java.util.List<String> deferredBlackBox =
            java.util.Collections.synchronizedList(
                    new java.util.ArrayList<String>());
    volatile String deferredStage;
    Thread shutdownHook;
    AppComponentFactory componentFactory;
    Instrumentation originalInstrumentation;
    SandboxInstrumentation instrumentation;
    final java.util.List<SandboxServiceProxy> serviceProxies =
            new java.util.ArrayList<SandboxServiceProxy>();
    boolean windowTokenLogged;
    Configuration lastConfiguration;
    Bundle relaunchState;
    String relaunchActivity = "";
    static boolean webViewSuffixTried;

    /** Troca de decor (navegacao interna) e fim da sessao
     *  pelo proprio guest (finish/back na raiz). */
    public interface DecorListener {
        void onDecorChanged(View decor);
        void onSessionFinished(String reason);
    }

    DecorListener decorListener;

    public void setDecorListener(DecorListener listener) {
        decorListener = listener;
    }

    /**
     * Diálogo da IDE para intent externo do guest: quem
     * mostra é a tela (ui-lib, tema da IDE — engine não
     * conhece ui-lib e o guest não empresta tema/classe).
     * Retorna um Runnable que fecha o diálogo sem decidir
     * (sessão parou/trocou), ou null se não mostrou — aí o
     * padrão seguro cancela, nunca abre direto.
     */
    public interface ExternalIntentListener {
        Runnable onExternalIntent(String description,
                                  Runnable onOpen,
                                  Runnable onCancel);
    }

    ExternalIntentListener externalIntentListener;

    public void setExternalIntentListener(
            ExternalIntentListener listener) {
        externalIntentListener = listener;
    }

    /**
     * Dialogo da IDE para pedido de permissao de recurso
     * do guest (ativado, ainda sem consentimento): quem
     * mostra e a tela (ui-lib, tema da IDE), como o
     * intent externo. resourceIds = recursos aguardando
     * consentimento; permissions = pedido inteiro do
     * guest. onAllow/onDeny decidem uma vez so; fechar o
     * dialogo sem permitir e negar. Retorna Runnable que
     * fecha o dialogo sem decidir (sessao parou/trocou),
     * ou null se nao mostrou — ai o padrao seguro nega.
     * Sem listener: negado, logado.
     */
    public interface PermissionRequestListener {
        Runnable onPermissionRequest(String[] resourceIds,
                                     String[] permissions,
                                     Runnable onAllow,
                                     Runnable onDeny);
    }

    PermissionRequestListener permissionRequestListener;

    public void setPermissionRequestListener(
            PermissionRequestListener listener) {
        permissionRequestListener = listener;
    }

    final java.util.ArrayDeque<SandboxExternalRequest>
            externalQueue =
            new java.util.ArrayDeque<SandboxExternalRequest>();
    SandboxExternalRequest externalShowing;

    final java.util.List<SandboxEntry> stack =
            new java.util.ArrayList<SandboxEntry>();
    final java.util.Set<Activity> guestActivities =
            java.util.Collections.newSetFromMap(
                    new java.util.IdentityHashMap<Activity,
                            Boolean>());
    final java.util.Map<String, ContentProvider>
            providersByAuthority =
            new java.util.LinkedHashMap<String, ContentProvider>();
    final java.util.List<ContentProvider> providers =
            new java.util.ArrayList<ContentProvider>();

    final java.util.Map<String, SandboxServiceEntry> services =
            new java.util.LinkedHashMap<String, SandboxServiceEntry>();
    final Handler mainHandler =
            new Handler(Looper.getMainLooper());
    /** Guarda por frame: se codigo do guest/biblioteca
     *  fechar o AssetManager da sessao, reabre antes do
     *  proximo traversal/layout resolver attr string. */
    final android.view.Choreographer.FrameCallback
            assetsFrameGuard =
            new android.view.Choreographer.FrameCallback() {
                @Override public void doFrame(long frameTime) {
                    if (!sessionActive) return;
                    try {
                        if (sandbox != null) {
                            sandbox.ensureGuestAssetsOpen();
                        }
                        android.view.Choreographer.getInstance()
                                .postFrameCallback(this);
                    } catch (Throwable ignored) {}
                }
            };

    final Runnable finishPoll = new Runnable() {
        @Override public void run() {
            mainAliveAtMs = System.currentTimeMillis();
            if (!sessionActive) return;
            if (sandbox != null) {
                sandbox.ensureGuestAssetsOpen();
            }
            wrapGuestHandlerIfNeeded();
            checkFinishing();
            if (sessionActive) {
                // Heartbeat nao mora mais aqui: postado no
                // mainHandler, ele nao rodava durante o
                // launch sincrono (provider/Application/
                // onCreate bloqueiam a thread principal) —
                // justamente onde o processo morre. Agora
                // e thread da caixa-preta desde o begin(),
                // com a etapa em andamento.
                mainHandler.postDelayed(this, 60);
            }
        }
    };

    /** Token de geração: stop/troca durante o prepare cancela
     *  o lançamento pendente (launchPrepared confere). */
    final java.util.concurrent.atomic.AtomicLong
            generation = new java.util.concurrent.atomic.AtomicLong();

    /** Crash do guest (não da IDE): tela limpa o preview e
     *  mostra o erro com a IDE viva. */
    public interface CrashListener {
        void onGuestCrash(String detail);
    }

    CrashListener crashListener;
    Thread.UncaughtExceptionHandler previousHandler;
    Thread.UncaughtExceptionHandler guestHandler;
    /** Handler que o proprio guest instalou (tela de erro
     *  dele): envolvido pela sessao p/ o crash original
     *  nao sumir atras do fluxo dele. */
    Thread.UncaughtExceptionHandler guestInstalledHandler;
    Thread.UncaughtExceptionHandler wrappingHandler;

    /** Sessão ativa para o onTrimMemory do host. */
    static volatile SandboxRunner active;

    // ---- blindagem de crash (processo inteiro) ----
    /** Ultimo runner que rodou preview: crash tardio de
     *  thread residua do guest, depois do stop, ainda e
     *  classificado e contido em vez de cair no handler
     *  da IDE que encerra o processo. */
    static volatile SandboxRunner lastRunner;
    /** Handler da IDE capturado na 1a instalacao do escudo
     *  (CrashLogger): crash genuino da IDE delega pra ele. */
    static volatile Thread.UncaughtExceptionHandler
            ideHandler;
    /** Escudo permanente: instalado na 1a sessao e nunca
     *  removido. Restaurar o handler da IDE no stop era o
     *  furo do crash tardio do guest matando a IDE. */
    static volatile Thread.UncaughtExceptionHandler
            shieldHandler;
    /** Wrapper sobre handler instalado pelo guest: contem
     *  sem delegar (handler do app costuma killProcess). */
    static volatile Thread.UncaughtExceptionHandler
            shieldWrappingHandler;
    static volatile Thread.UncaughtExceptionHandler
            shieldGuestInstalledHandler;
    static boolean shieldWatchdogStarted;
    /** Handlers por thread do guest ja envolvidos. */
    static final java.util.Map<Thread,
            Thread.UncaughtExceptionHandler>
            shieldedThreadHandlers =
            java.util.Collections.synchronizedMap(
                    new java.util.WeakHashMap<Thread,
                            Thread.UncaughtExceptionHandler>());
    static volatile long lastShieldLogMs;

    public void setCrashListener(CrashListener listener) {
        crashListener = listener;
    }

    /** Pressão de memória do host: solta o guest limpo. */
    public static void trimActive(int level) {
        SandboxRunner runner = active;
        if (runner != null) runner.onTrimMemory(level);
    }

    public static void lowMemoryActive() {
        SandboxRunner runner = active;
        if (runner != null) runner.onLowMemory();
    }

    public void onLowMemory() {
        if (!sessionActive) return;
        logOnce("lowMemory", EngineTexts.t("s_tx_eng_77", "Pressao de memoria: preview segue"));
        dispatchComponentCallbacks("onLowMemory", 0);
    }

    /**
     * Pressao de memoria NUNCA fecha a sessao: no Android
     * real onTrimMemory e aviso (RUNNING_CRITICAL=15,
     * UI_HIDDEN=20, BACKGROUND=40+), quem mata processo e
     * o sistema, nao o app nem o ambiente. App grande
     * carregando gera nivel critico com heap apertado e a
     * versao anterior parava o preview aqui, sem linha no
     * console — "abre e fecha sozinho". Agora: callback
     * real entregue ao guest em qualquer nivel, linha
     * curta no console 1x por nivel, sessao segue. So
     * finish real, stop do usuario ou crash fatal na
     * thread principal encerram o preview.
     */
    public void onTrimMemory(int level) {
        if (!sessionActive) return;
        if (level >= 15) {
            logOnce("trim|" + level,
                    EngineTexts.t("s_tx_eng_78", "Pressao de memoria ({0}): preview segue", level));
        }
        dispatchComponentCallbacks("onTrimMemory", level);
    }

    /** Cancela lançamento em preparação sem parar sessão viva
     *  já lançada de outra geração. */
    public void cancelPending() {
        generation.incrementAndGet();
        dismissExternalIntents(
                "lançamento cancelado/troca de sessão");
        permissionOps.dismissAll(
                "lançamento cancelado/troca de sessão");
    }

    /** Quando a sessão atual subiu e quanto levou para abrir
     *  (diagnóstico do preview). */
    long startedAtMs;
    long startupMs;

    /** Sequência das execuções, para isolar as .so de cada uma. */
    static final java.util.concurrent.atomic.AtomicLong
            RUN_SEQ = new java.util.concurrent.atomic.AtomicLong();

    /** Etapa da preparacao pesada, para a tela mostrar
     *  progresso sem travar: fracao de 0 a 1. */
    public interface Progress {
        void onProgress(String step, float fraction);
    }

    /**
     * Pacote ja preparado (extraido, analisado, dexes e
     * recursos carregados) fora da thread principal. So o
     * lancamento — debug, Application, Activity e ciclo de
     * vida do guest — roda na thread principal, como no
     * Android real.
     */
    public static final class Prepared {
        Context host;
        File apk;
        SandboxManifest manifest;
        SandboxContext sandbox;
        SandboxPackage pkg;
        String nativeDir;
        long runStarted;
        long generation;
        DexClassLoader loader;
        String projectKey = "";
        SandboxPermissions permissions;
        SandboxStorage storage;
        /** Caixa-preta adiada (troca com sessao viva):
         *  abre no launchPrepared, apos a antiga parar. */
        boolean blackBoxDeferred;
        boolean usesWebView;
        File nativeRunsRoot;
        Prepared() {}
    }

    static void reportProgress(Progress progress,
    String step, float fraction) { SandboxPrepare.reportProgress(progress, step, fraction); }

    AssetManager buildGuestAssetManager(String path)
    throws Exception { return prepareOps.buildGuestAssetManager(path); }

    static int apkAssetsCount(AssetManager assets) { return SandboxPrepare.apkAssetsCount(assets); }

    void holdAssetManagerRefs(AssetManager assets) { prepareOps.holdAssetManagerRefs(assets); }

    /** Caminho sincrono completo (prepara e lanca na mesma
     *  thread). Quem chama da tela usa prepare fora da thread
     *  principal e launchPrepared nela. */
    public View run(Context host, File apk, SandboxManifest manifest,
                    SandboxStorage storage, SandboxPermissions permissions,
                    String projectKey, Log log) throws Exception {
        stop();
        Prepared prepared = prepare(host, apk, manifest, storage,
                permissions, projectKey, log, null);
        return launchPrepared(prepared, log);
    }

    /**
     * Preparacao pesada do pacote: identidade do APK,
     * extracao da estrutura, analise dos dexes, copia das
     * .so, DexClassLoader e recursos. Nao cria nem executa
     * codigo do guest e nao toca em View: pode (e deve, em
     * pacote grande) rodar fora da thread principal. A
     * sessao anterior precisa ja ter sido parada na thread
     * principal (stop), como o run sincrono faz.
     */
    public Prepared prepare(Context host, File apk,
                            SandboxManifest manifest,
                            SandboxStorage storage,
                            SandboxPermissions permissions,
                            String projectKey, Log log,
                            Progress progress) throws Exception {
        return prepare(host, apk, manifest, storage,
                permissions, projectKey, log, progress,
                false, PreviewSwap.SLOT_MAIN);
    }

    /**
     * Preparacao para troca de sessao: keepCurrentSession
     * prepara a nova versao (slot alternado, caixa-preta
     * adiada, sem podar as .so da execucao viva) enquanto
     * a sessao anterior segue rodando em outro runner. A
     * antiga so para no launch, com o pacote pronto;
     * falha aqui nao toca nela.
     */
    public Prepared prepare(Context host, File apk,
                            SandboxManifest manifest,
                            SandboxStorage storage,
                            SandboxPermissions permissions,
                            String projectKey, Log log,
                            Progress progress,
                            boolean keepCurrentSession,
                            String packageSlot) throws Exception {
        lastEndReason = null;
        endReasonLogged = false;
        manualEndMarked = false;
        try {
            return prepareInner(host, apk, manifest, storage,
                    permissions, projectKey, log, progress,
                    keepCurrentSession, packageSlot);
        } catch (Throwable e) {
            if (deferBlackBox) {
                // Nova versao nao lancou: buffer da
                // preparacao nao entra na caixa da antiga
                // nem vaza pra proxima sessao. O motivo vai
                // pra tela/console por quem chamou.
                deferBlackBox = false;
                deferredBlackBox.clear();
                deferredStage = null;
            }
            // Falha na preparacao tambem fecha a caixa-preta
            // com motivo: sem FIM, a proxima abertura
            // reportava morte do processo que nao houve, e
            // o card ficava sem a causa.
            if (blackBoxOpen) {
                blackBoxOpen = false;
                removeShutdownHook();
                lastEndReason = "falha na preparação do"
                        + " preview: " + causeChain(e);
                SandboxBlackBox.end(blackBoxFile, projectKey,
                        lastEndReason);
            }
            if (e instanceof Exception) throw (Exception) e;
            throw new IllegalStateException(String.valueOf(e));
        }
    }

    Prepared prepareInner(Context host, File apk,
    SandboxManifest manifest,
    SandboxStorage storage,
    SandboxPermissions permissions,
    String projectKey, Log log,
    Progress progress,
    boolean keepCurrentSession,
    String packageSlot) throws Exception { return prepareOps.prepareInner(host, apk, manifest, storage, permissions, projectKey, log, progress, keepCurrentSession, packageSlot); }

    /**
     * Lancamento do guest na thread principal: debug injetado,
     * Application, attach, tema e ciclo de vida da Activity.
     * Codigo do guest nunca roda fora da thread principal.
     */
    public View launchPrepared(Prepared prepared, Log log)
            throws Exception {
        if (prepared.generation != generation.get()) {
            // Cancelamento tratado tambem fecha com FIM:
            // caixa-preta aberta sem FIM viraria "morte
            // do processo" falsa na proxima abertura.
            // Adiada nem abriu: so descarta o buffer.
            deferBlackBox = false;
            deferredBlackBox.clear();
            deferredStage = null;
            if (blackBoxOpen) {
                blackBoxOpen = false;
                removeShutdownHook();
                SandboxBlackBox.end(blackBoxFile, projectKey,
                        "launch cancelado antes de iniciar");
            }
            throw new IllegalStateException(
                    EngineTexts.t("s_tx_eng_83", "Preview cancelado antes de iniciar"));
        }
        if (prepared.blackBoxDeferred) {
            // Troca de sessao: quem chamou ja parou a
            // antiga (FIM na caixa dela); a nova abre
            // agora, rotaciona a anterior e recebe as
            // linhas da preparacao — sem misturar.
            blackBoxFile = SandboxBlackBox.begin(
                    prepared.host, prepared.projectKey, log);
            blackBoxOpen = true;
            installShutdownHook();
            deferBlackBox = false;
            synchronized (deferredBlackBox) {
                for (String line : deferredBlackBox) {
                    SandboxBlackBox.event(blackBoxFile, line);
                }
                deferredBlackBox.clear();
            }
            if (deferredStage != null) {
                SandboxBlackBox.stage(blackBoxFile,
                        deferredStage);
                deferredStage = null;
            }
            // Antiga parada: poda as copias .so das
            // execucoes anteriores, menos a desta.
            pruneNativeRunsExcept(prepared.nativeRunsRoot,
                    prepared.nativeDir);
        }
        loader = prepared.loader;
        sandbox = prepared.sandbox;
        active = this;
        try {
            return launchPreparedInner(prepared, log);
        } catch (Throwable e) {
            // Falha em qualquer ponto: stop completo, sem zumbi
            // (Application/Activity/receivers/threads/debug).
            // Erro sobe pra tela com causa; sem motivo falso
            // de "parada pedida" no console.
            if (lastEndReason == null) {
                lastEndReason = "falha ao iniciar o preview: "
                        + causeChain(e);
            }
            try { stopInternal(); } catch (Throwable ignored) {}
            if (e instanceof Exception) throw (Exception) e;
            throw new IllegalStateException(String.valueOf(e));
        }
    }

    View launchPreparedInner(Prepared prepared, Log log)
    throws Exception { return launchOps.launchPreparedInner(prepared, log); }

    void logHonesty(Log log) { launchOps.logHonesty(log); }

    void tryWebViewSuffix(Log log) { launchOps.tryWebViewSuffix(log); }

    <T> T withGuestClassLoader(
    java.util.concurrent.Callable<T> call) throws Exception { return launchOps.withGuestClassLoader(call); }

    void withGuestClassLoader(final Runnable call) { launchOps.withGuestClassLoader(call); }

    <T> T withIdeClassLoader(
    java.util.concurrent.Callable<T> call) throws Exception { return launchOps.withIdeClassLoader(call); }

    void withIdeClassLoader(final Runnable call) { launchOps.withIdeClassLoader(call); }

    @Override public void log(String line) { launchOps.log(line); }

    void installShutdownHook() { launchOps.installShutdownHook(); }

    void removeShutdownHook() { launchOps.removeShutdownHook(); }

    void releaseIdeMemory(Log log) { launchOps.releaseIdeMemory(log); }

    // ---------- limites do ambiente virtual ----------

    volatile Thread virtualLimitsThread;
    volatile ClassLoader virtualGuardLoader;
    volatile long virtualHeapBaseline;

    void startVirtualLimits(Prepared prepared) { limitsOps.startVirtualLimits(prepared); }

    void stopVirtualLimits() { limitsOps.stopVirtualLimits(); }

    static long usedHeap() { return SandboxVirtualLimits.usedHeap(); }

    /** Evento so na caixa-preta (sem poluir o console). */
    void blackBox(String event) {
        if (deferBlackBox) {
            deferredBlackBox.add(event);
        } else if (blackBoxOpen) {
            SandboxBlackBox.event(blackBoxFile, event);
        }
    }

    /** Etapa em andamento gravada ANTES de executar o
     *  passo (fsync nos dois arquivos): morte no meio
     *  aponta este passo, nao o anterior concluido. */
    void stage(String stage) {
        if (deferBlackBox) {
            deferredStage = stage;
            deferredBlackBox.add("ETAPA " + stage);
        } else if (blackBoxOpen) {
            SandboxBlackBox.stage(blackBoxFile, stage);
        }
    }

    /** Linha de diagnostico 1x por chave na sessao: erro e
     *  aviso que muda decisao aparecem no console, sem
     *  flood. Contencao que funciona (stub/ponte) e
     *  explicacao de launch vao pro detail(), nao aqui:
     *  console do preview e etapa/tempo/erro limpo, no
     *  maximo 2 linhas de explicacao por launch. */
    void logOnce(String key, String line) {
        if (loggedOnce.add(key)) log(line);
    }

    /** Detalhe de contencao/diagnostico do contexto do
     *  guest: so caixa-preta, nunca console (ver
     *  SandboxHost.detail). Sem sessao/caixa aberta cai
     *  no Log.i, nunca some nem lanca. */
    @Override public void detail(String line) {
        try {
            if (deferBlackBox) {
                deferredBlackBox.add(line);
            } else if (blackBoxOpen) {
                SandboxBlackBox.event(blackBoxFile, line);
            } else {
                android.util.Log.i("OpusSandbox", line);
            }
        } catch (Throwable ignored) {}
    }

    /** Detalhe 1x por chave na sessao (servico contido,
     *  handler removido, metodo sem resposta real...):
     *  repeticao vira nada, nem no console nem no arquivo. */
    void detailOnce(String key, String line) {
        if (detailOnce.add(key)) detail(line);
    }

    /**
     * Excecao recuperavel do guest (thread de fundo,
     * service, broadcast, callback): causa curta + onde
     * foi no console e no Logger, sessao segue. Erro do
     * guest nunca some; so crash fatal na thread
     * principal encerra o preview.
     */
    void logGuestError(String where, Throwable e) {
        lastGuestError = where + ": " + causeChain(e);
        lastGuestErrorAtMs = System.currentTimeMillis();
        recordDebugCrash(e);
        String line = EngineTexts.t("s_tx_eng_201", "Erro do app no preview ({0}), sessao continua: {1}", where,
                causeChain(e));
        android.util.Log.e("OpusSandbox", line);
        logOnce("guestError|" + where + "|" + causeChain(e),
                line);
    }

    SandboxGuestRes resolveGuestRes(SandboxContext sandbox,
    SandboxManifest manifest,
    Log log) { return resourcesOps.resolveGuestRes(sandbox, manifest, log); }

    void enrichFromArchive(Context host, File apk,
    SandboxManifest manifest,
    Log log) { resourcesOps.enrichFromArchive(host, apk, manifest, log); }

    void readMergedManifest(File apk,
    SandboxManifest manifest,
    Log log) { resourcesOps.readMergedManifest(apk, manifest, log); }

    static int validGuestId(Resources res, int id) { return SandboxGuestResources.validGuestId(res, id); }

    static boolean isRef(String value) { return SandboxGuestResources.isRef(value); }

    static String hex(int id) { return SandboxGuestResources.hex(id); }

    int resolveRef(Resources res, String ref,
    String defaultType,
    SandboxManifest manifest) { return resourcesOps.resolveRef(res, ref, defaultType, manifest); }

    void applyGuestTheme(Activity guest, SandboxGuestRes guestRes,
    Log log) { resourcesOps.applyGuestTheme(guest, guestRes, log); }

    AppComponentFactory instantiateFactory(Log log) { return resourcesOps.instantiateFactory(log); }

    android.app.Application createGuestApplication(
    Log log) throws Exception { return resourcesOps.createGuestApplication(log); }

    /** Meta-data @tipo/nome do manifest texto vira ID
    *  nos recursos do guest, como no arquivo binario. */
    void resolveMetaDataRefs(ProviderInfo info) { resourcesOps.resolveMetaDataRefs(info); }

    void createProviders(Log log) throws Exception { resourcesOps.createProviders(log); }

    @Override public ContentProvider providerForAuthority(
    String authority) { return resourcesOps.providerForAuthority(authority); }

    @Override public boolean isGuestAuthority(String authority) { return resourcesOps.isGuestAuthority(authority); }

    void callGuest(final Object target, final String name,
    final Class<?>[] types,
    final Object... args) { lifecycleOps.callGuest(target, name, types, args); }

    void callLifecycle(Activity activity, String name) { lifecycleOps.callLifecycle(activity, name); }

    void callLifecycleQuiet(Activity activity,
    String name) { lifecycleOps.callLifecycleQuiet(activity, name); }

    static boolean dispatchNeedsBundle(String dispatchName) { return SandboxLifecycle.dispatchNeedsBundle(dispatchName); }

    void dispatchAppCallback(String dispatchName,
    Activity activity,
    Bundle state) { lifecycleOps.dispatchAppCallback(dispatchName, activity, state); }

    static int countApkAssets(File apk) { return SandboxLifecycle.countApkAssets(apk); }

    void logThemeAttrs(SandboxEntry entry, String phase) { lifecycleOps.logThemeAttrs(entry, phase); }

    void dispatchComponentCallbacks(String name, int level) { lifecycleOps.dispatchComponentCallbacks(name, level); }

    SandboxEntry topEntry() { return lifecycleOps.topEntry(); }

    SandboxEntry entryOf(Activity activity) { return lifecycleOps.entryOf(activity); }

    public boolean isGuestActivity(Activity activity) { return lifecycleOps.isGuestActivity(activity); }

    void attachGuest(SandboxEntry entry) throws Exception { attachOps.attachGuest(entry); }

    IBinder hostWindowToken() { return attachOps.hostWindowToken(); }

    void bindGuestWindow(SandboxEntry entry) { attachOps.bindGuestWindow(entry); }

    @Override public android.view.WindowManager
    guestWindowManager() { return attachOps.guestWindowManager(); }

    Object resolveAttachArg(Class<?> type, SandboxEntry entry) { return attachOps.resolveAttachArg(type, entry); }

    ActivityInfo activityInfoFor(String className) { return attachOps.activityInfoFor(className); }

    String resolveGuestActivityClass(Intent intent) { return attachOps.resolveGuestActivityClass(intent); }

    boolean isGuestComponent(Intent intent) { return attachOps.isGuestComponent(intent); }

    @Override public boolean startGuestActivity(
    Activity caller, Intent intent,
    int requestCode, Bundle options) { return externalOps.startGuestActivity(caller, intent, requestCode, options); }

    @Override public boolean startGuestActivity(
    final Activity caller, final String resultWho,
    final Intent intent, final int requestCode,
    Bundle options) { return externalOps.startGuestActivity(caller, resultWho, intent, requestCode, options); }

    @Override public void startGuestActivities(Activity caller,
    Intent[] intents,
    Bundle options) { externalOps.startGuestActivities(caller, intents, options); }

    /**
    * Intent fora do guest: com handler real, não sai da tela
    * sem decisão do usuário — diálogo da IDE (Abrir/Cancelar,
    * padrão seguro cancelar, inclusive back/dismiss) e só a
    * aprovação abre de verdade pela Activity da IDE. Sem
    * handler real retorna false e quem chamou lança
    * ActivityNotFoundException, como no Android real, sem
    * diálogo. Retorna true quando o pedido foi assumido
    * (diálogo na tela ou na fila).
    */
    boolean handleExternalIntent(Activity caller,
    String resultWho,
    Intent intent,
    int requestCode) { return externalOps.handleExternalIntent(caller, resultWho, intent, requestCode); }

    boolean hasRealHandler(Intent intent) { return externalOps.hasRealHandler(intent); }

    static boolean isSystemResolver(ResolveInfo info) { return SandboxExternalIntents.isSystemResolver(info); }

    static Intent probeIntent(Intent intent) { return SandboxExternalIntents.probeIntent(intent); }

    static Intent chooserTarget(Intent intent) { return SandboxExternalIntents.chooserTarget(intent); }

    void showNextExternalIntent() { externalOps.showNextExternalIntent(); }

    void settleExternalOpen(SandboxExternalRequest request) { externalOps.settleExternalOpen(request); }

    void settleExternalCancel(SandboxExternalRequest request) { externalOps.settleExternalCancel(request); }

    void deliverExternalCancelled(
    SandboxExternalRequest request) { externalOps.deliverExternalCancelled(request); }

    void clearExternalShowing(SandboxExternalRequest request) { externalOps.clearExternalShowing(request); }

    void dismissExternalIntents(String why) { externalOps.dismissExternalIntents(why); }

    void dismissPermissionRequests(String why) {
        permissionOps.dismissAll(why);
    }

    static String oneLine(String text) { return SandboxExternalIntents.oneLine(text); }

    static String describeExternalIntent(Intent intent,
    boolean forLog) { return SandboxExternalIntents.describeExternalIntent(intent, forLog); }

    static String externalDestination(Intent intent,
    boolean forLog) { return SandboxExternalIntents.externalDestination(intent, forLog); }

    static String readableAction(String action) { return SandboxExternalIntents.readableAction(action); }

    static String shortClassName(String className) { return SandboxExternalIntents.shortClassName(className); }

    static String safeDataForLog(Uri data) { return SandboxExternalIntents.safeDataForLog(data); }

    static String truncate(String text, int max) { return SandboxExternalIntents.truncate(text, max); }

    void deliverNewIntent(final SandboxEntry entry,
    final Intent intent) { stackOps.deliverNewIntent(entry, intent); }

    SandboxEntry pushActivity(final Intent intent,
    Activity caller, int requestCode,
    Bundle savedState) throws Exception { return stackOps.pushActivity(intent, caller, requestCode, savedState); }

    void pauseEntry(SandboxEntry entry) { stackOps.pauseEntry(entry); }

    void stopEntry(SandboxEntry entry) { stackOps.stopEntry(entry); }

    void saveEntryState(SandboxEntry entry) { stackOps.saveEntryState(entry); }

    void resumeEntry(SandboxEntry entry) { stackOps.resumeEntry(entry); }

    void destroyEntry(SandboxEntry entry, boolean quiet) { stackOps.destroyEntry(entry, quiet); }

    void cleanupGuestWindows(Activity onlyActivity) { stackOps.cleanupGuestWindows(onlyActivity); }

    boolean contextChainContains(Context context,
    Activity target) { return stackOps.contextChainContains(context, target); }

    boolean contextChainIsGuest(Context context) { return stackOps.contextChainIsGuest(context); }

    void deliverResult(final Activity caller,
    final int requestCode,
    final int resultCode,
    final Intent data) { stackOps.deliverResult(caller, requestCode, resultCode, data); }

    int resultCodeOf(Activity activity) { return stackOps.resultCodeOf(activity); }

    Intent resultDataOf(Activity activity) { return stackOps.resultDataOf(activity); }

    void finishEntry(SandboxEntry entry) { stackOps.finishEntry(entry); }

    void finishEntry(SandboxEntry entry, String origin) { stackOps.finishEntry(entry, origin); }

    void checkFinishing() { stackOps.checkFinishing(); }

    public boolean handleBackPressed() { return stackOps.handleBackPressed(); }

    void notifyDecor() { stackOps.notifyDecor(); }

    void finishSession(String reason) { stackOps.finishSession(reason); }

    void handleGuestCrash(Throwable e) { stackOps.handleGuestCrash(e); }

    void saveRelaunchState() { stackOps.saveRelaunchState(); }

    public void onHostConfigurationChanged(
    Configuration newConfig) { stackOps.onHostConfigurationChanged(newConfig); }

    public void onHostWindowFocusChanged(boolean hasFocus) { stackOps.onHostWindowFocusChanged(hasFocus); }

    public void dispatchPermissionResult(
    Activity activity, int requestCode,
    String[] permissions) { stackOps.dispatchPermissionResult(activity, requestCode, permissions); }

    Intent permissionRequestResult(
    Activity caller, Intent intent) { return stackOps.permissionRequestResult(caller, intent); }

    @Override public boolean handlePermissionRequest(
    Activity caller, String resultWho, Intent intent,
    int requestCode) { return stackOps.handlePermissionRequest(caller, resultWho, intent, requestCode); }

    @Override public void deliverCancelledResult(
    Activity caller, String resultWho,
    int requestCode) { stackOps.deliverCancelledResult(caller, resultWho, requestCode); }

    void deliverActivityResult(
    final Activity caller, final String resultWho,
    final int requestCode, final int resultCode,
    final Intent data) { stackOps.deliverActivityResult(caller, resultWho, requestCode, resultCode, data); }

    String resolveGuestServiceClass(Intent intent) { return guestServicesOps.resolveGuestServiceClass(intent); }

    SandboxServiceEntry ensureService(final String className,
    final Intent intent)
    throws Exception { return guestServicesOps.ensureService(className, intent); }

    void setFieldQuiet(Object target, String name,
    Object value) { guestServicesOps.setFieldQuiet(target, name, value); }

    @Override public ComponentName startGuestService(
    Intent intent, boolean foreground) { return guestServicesOps.startGuestService(intent, foreground); }

    @Override public boolean stopGuestService(Intent intent) { return guestServicesOps.stopGuestService(intent); }

    void destroyService(String className,
    SandboxServiceEntry entry) { guestServicesOps.destroyService(className, entry); }

    @Override public boolean bindGuestService(
    final Intent intent,
    final ServiceConnection connection, int flags) { return guestServicesOps.bindGuestService(intent, connection, flags); }

    @Override public void unbindGuestService(
    ServiceConnection connection) { guestServicesOps.unbindGuestService(connection); }

    @Override public void sendGuestBroadcast(
    final Intent intent, boolean ordered,
    BroadcastReceiver resultReceiver, Handler scheduler,
    int initialCode, String initialData,
    Bundle initialExtras) { guestServicesOps.sendGuestBroadcast(intent, ordered, resultReceiver, scheduler, initialCode, initialData, initialExtras); }

    void deliverBroadcast(Intent intent, boolean ordered,
    BroadcastReceiver resultReceiver,
    int initialCode,
    String initialData,
    Bundle initialExtras) { guestServicesOps.deliverBroadcast(intent, ordered, resultReceiver, initialCode, initialData, initialExtras); }

    BroadcastReceiver instantiateReceiver(
    final String className, final Intent intent) { return guestServicesOps.instantiateReceiver(className, intent); }

    Object activityThread() { return proxyOps.activityThread(); }

    void installInstrumentation(Log log) { proxyOps.installInstrumentation(log); }

    void restoreInstrumentation() { proxyOps.restoreInstrumentation(); }

    void installSessionServiceProxies(Log log) { proxyOps.installSessionServiceProxies(log); }

    void tryHiddenApiExemptions() { proxyOps.tryHiddenApiExemptions(); }

    boolean installServiceProxy(String ownerClass,
    String[] fieldNames,
    String ifaceName,
    boolean preferKnown) { return proxyOps.installServiceProxy(ownerClass, fieldNames, ifaceName, preferKnown); }

    java.lang.reflect.Field findFieldInHierarchy(
    Class<?> clazz, String name) { return proxyOps.findFieldInHierarchy(clazz, name); }

    void restoreSessionServiceProxies() { proxyOps.restoreSessionServiceProxies(); }

    static final Object NOT_HANDLED = new Object();

    SandboxEntry entryByToken(Object token) { return proxyOps.entryByToken(token); }

    Object interceptServiceCall(Method method,
    Object[] args) { return proxyOps.interceptServiceCall(method, args); }

    Object interceptGuestTokenCall(
    final SandboxEntry entry, Method method, Object[] args) { return proxyOps.interceptGuestTokenCall(entry, method, args); }

    int guestTaskId() { return proxyOps.guestTaskId(); }

    Object defaultServiceValue(Class<?> type,
    boolean success) { return proxyOps.defaultServiceValue(type, success); }

    int hostDisplayId() { return proxyOps.hostDisplayId(); }

    Object activityThreadField(Context host, String field) { return proxyOps.activityThreadField(host, field); }

    void verifyGuestClassLoader(DexClassLoader guestLoader,
    Log log) { proxyOps.verifyGuestClassLoader(guestLoader, log); }

    public static String causeChain(Throwable error) {
        StringBuilder sb = new StringBuilder();
        Throwable current = error;
        // Causa ciclica montada pelo guest (a->b->a) nao
        // pode travar quem so quer logar o crash.
        java.util.Set<Throwable> seen =
                java.util.Collections.newSetFromMap(
                        new java.util.IdentityHashMap<
                                Throwable, Boolean>());
        while (current != null && seen.add(current)
                && seen.size() <= 16) {
            if (sb.length() > 0) sb.append(" <- ");
            sb.append(shortError(current));
            current = current.getCause();
        }
        return sb.toString();
    }

    /**
     * Erro curto pro console: tipo + mensagem sem o
     * DexPathList inteiro que o ClassNotFound do Android
     * embute ("Didn't find class X on path: DexPathList
     * [[33 dex...]]" repetido por classe). Nome da classe
     * e causa ficam, path list sai.
     */
    static String shortError(Throwable error) {
        String message = error.getMessage();
        if (message == null) message = "";
        int cut = message.indexOf(" on path:");
        if (cut < 0) cut = message.indexOf(" DexPathList");
        if (cut < 0) cut = message.indexOf("DexPathList");
        if (cut >= 0) message = message.substring(0, cut);
        message = message.replaceAll("\\s+", " ").trim();
        if (message.length() > 240) {
            message = message.substring(0, 240) + "…";
        }
        String type = error.getClass().getName();
        return message.isEmpty() ? type : type + ": " + message;
    }

    Method findMethod(Class<?> clazz, String name, Class<?>... params)
            throws Exception {
        Class<?> current = clazz;
        while (current != null) {
            try {
                return current.getDeclaredMethod(name, params);
            } catch (NoSuchMethodException e) {
                current = current.getSuperclass();
            }
        }
        throw new NoSuchMethodException(name);
    }

    public void simulateCrash() {
        throw new RuntimeException("Crash simulado no ambiente de execução");
    }

    /**
     * Crash simulado do preview isolado: morte por sinal
     * (SIGABRT) deste processo, o vetor real do abort
     * nativo — sem excecao Java, sem shutdown hook, sem
     * FIM na caixa-preta. So faz sentido no :preview: no
     * embutido derrubaria a IDE junto, entao la recusa.
     * A linha vai pra caixa-preta sincronizada antes do
     * sinal; a IDE detecta pelo binder.
     */
    public void simulateProcessCrash() {
        if (!isolatedProcess) {
            throw new IllegalStateException(
                    "crash por sinal so no preview isolado");
        }
        blackBox("ETAPA crash simulado por sinal"
                + " (SIGABRT) no processo :preview");
        try {
            android.os.Process.sendSignal(
                    android.os.Process.myPid(), 6);
        } catch (Throwable ignored) {}
        // Sinal nao derrubou (raro): killProcess e o mesmo
        // fim sem FIM, nunca retorno silencioso.
        android.os.Process.killProcess(
                android.os.Process.myPid());
        System.exit(134);
    }

    void pruneNativeRuns(File runsRoot) { prepareOps.pruneNativeRuns(runsRoot); }

    void pruneNativeRunsExcept(File runsRoot,
    String nativeDir) { prepareOps.pruneNativeRunsExcept(runsRoot, nativeDir); }

    /** Sessao viva neste runner (Application/pilha),
     *  mesmo sem Activity na pilha neste instante. */
    public boolean hasActiveSession() {
        return sessionActive;
    }

    /** Slot de extracao da sessao atual (package ou
     *  package-b), pra preparacao da troca alternar. */
    public String packageSlot() {
        return pkg == null || pkg.root == null ? null
                : pkg.root.getName();
    }

    void startDebugCore(SandboxContext sandbox, Log log) { stopOps.startDebugCore(sandbox, log); }

    void recordDebugCrash(Throwable cause) { stopOps.recordDebugCrash(cause); }

    void debugEvent(String kind, String text) { stopOps.debugEvent(kind, text); }

    void stopDebugCore() { stopOps.stopDebugCore(); }

    /**
     * Stop de verdade: ciclo de vida completo do guest,
     * receivers da sessão desregistrados, threads do guest
     * interrompidas, mensagens pendentes dele no main looper
     * removidas quando identificáveis, debug parado (streams
     * restaurados), handler de crash da IDE restaurado e
     * recursos fechados. Resíduo é logado, não escondido.
     */
    /** Stop pedido de fora (botao Parar, troca de projeto,
     *  relancamento): motivo no console se havia sessao. */
    public void stop() {
        stopManualWithReason("parada pedida na IDE"
                + " (stop/troca de projeto/relançamento)");
    }

    /** Marca o encerramento como intencional na
     *  caixa-preta ANTES de qualquer destroy do guest
     *  (append+fsync): guest nativo pode derrubar o
     *  processo no onDestroy ao sair pelo back, e sem o
     *  marcador a IDE so via morte sem FIM e mostrava
     *  caixa-preta de crash pra um fechamento manual.
     *  Crash sem marcador continua reportado como antes. */
    public void markManualEnd(String reason) {
        if (manualEndMarked || !blackBoxOpen) return;
        manualEndMarked = true;
        blackBox("ENCERRAMENTO MANUAL " + reason);
    }

    /** Parada intencional (stop/troca/recriacao): marca
     *  antes do teardown e para com o motivo de sempre. */
    public void stopManualWithReason(String reason) {
        markManualEnd(reason);
        stopWithReason(reason);
    }

    /** Stop com motivo proprio (preview isolado: parada,
     *  recriacao da tela, IDE encerrou): o motivo vai pro
     *  console, pra linha FIM da caixa-preta e pro card,
     *  sem fingir "parada pedida" quando nao foi. */
    public void stopWithReason(String reason) {
        if (sessionActive && !endReasonLogged) {
            endReasonLogged = true;
            lastEndReason = reason;
            log("Preview encerrado: " + reason);
        } else if (lastEndReason == null) {
            lastEndReason = reason;
        }
        stopInternal();
    }

    void stopInternal() { stopOps.stopInternal(); }

    void stopInternalInner() { stopOps.stopInternalInner(); }

    static Thread[] allThreads() { return SandboxTeardown.allThreads(); }

    java.util.List<Thread> guestThreads() { return stopOps.guestThreads(); }

    void interruptGuestThreads() { stopOps.interruptGuestThreads(); }

    void purgeGuestMainMessages() { stopOps.purgeGuestMainMessages(); }

    boolean isGuestMessage(Object message) { return stopOps.isGuestMessage(message); }

    /**
    * Escudo de crash do preview, permanente no processo.
    * Ordem: crash/falta de suporte do guest NUNCA fecha o
    * processo da IDE. Crash Java do guest vira fim de
    * sessao tratado (motivo + caixa-preta + dialog/card,
    * volta pra tela do projeto) ou erro visivel com a
    * sessao viva (thread de fundo); crash genuino da IDE
    * delega pro handler dela (CrashLogger), com ou sem
    * sessao. O escudo nao sai no stop: thread residua do
    * guest crashando depois do fim ainda e contida.
    * Limites honestos, nao interceptaveis em Java no
    * mesmo processo/uid: SIGSEGV/crash nativo, System.exit
    * e killProcess do guest, OOM-kill do sistema, ANR com
    * kill, e a janela curta entre o guest trocar o handler
    * de crash e o watchdog envolver (pontos de entrada e
    * poll de 100ms estreitam, nao zeram).
    */
    void installGuestCrashHandler(final Log log) { crashOps.installGuestCrashHandler(log); }

    static void handleUncaught(Thread thread,
    Throwable error, boolean fromGuestHandler) { SandboxCrashShield.handleUncaught(thread, error, fromGuestHandler); }

    void logLateGuestCrash(Thread thread,
    Throwable error) { crashOps.logLateGuestCrash(thread, error); }

    static void delegateToIde(Thread thread,
    Throwable error) { SandboxCrashShield.delegateToIde(thread, error); }

    static void startShieldWatchdogLocked() { SandboxCrashShield.startShieldWatchdogLocked(); }

    void clearMainThreadHandler() { crashOps.clearMainThreadHandler(); }

    void wrapGuestThreadHandlers() { crashOps.wrapGuestThreadHandlers(); }

    void shieldLog(String key, String line) { crashOps.shieldLog(key, line); }

    void checkMainStuck() { crashOps.checkMainStuck(); }

    static boolean looperGuardInstalled;

    static void installLooperGuard() { SandboxCrashShield.installLooperGuard(); }

    static boolean resetMainQueueQuitting() { return SandboxCrashShield.resetMainQueueQuitting(); }

    static boolean shouldWrapHandler(boolean currentIsShield,
    boolean currentIsWrapping, boolean currentIsIde,
    boolean currentIsNull) { return SandboxCrashShield.shouldWrapHandler(currentIsShield, currentIsWrapping, currentIsIde, currentIsNull); }

    static String framesSummary(
    StackTraceElement[] frames) { return SandboxCrashShield.framesSummary(frames); }

    static String stackSummary(Throwable error) { return SandboxCrashShield.stackSummary(error); }

    void wrapGuestHandlerIfNeeded() { crashOps.wrapGuestHandlerIfNeeded(); }

    void restoreCrashHandler() { crashOps.restoreCrashHandler(); }

    ClassLoader crashLoader() { return crashOps.crashLoader(); }

    static boolean isGuestLoader(
    ClassLoader candidate, ClassLoader guestLoader) { return SandboxCrashShield.isGuestLoader(candidate, guestLoader); }

    static boolean classifyGuestCrash(boolean sessionActive,
    boolean tcclGuest, boolean guestFrame,
    boolean sandboxFrame, boolean ideFrame,
    boolean vmError) { return SandboxCrashShield.classifyGuestCrash(sessionActive, tcclGuest, guestFrame, sandboxFrame, ideFrame, vmError); }

    boolean isGuestCrash(Thread thread,
    Throwable error) { return crashOps.isGuestCrash(thread, error); }

    static volatile java.lang.reflect.Method
            findLoadedClassMethod;

    boolean isGuestClass(String className,
    ClassLoader guestLoader) { return crashOps.isGuestClass(className, guestLoader); }

    /** Memória/espaço antes do launch: aviso honesto no log. */
    void preflight(Context host, SandboxPackage pkg,
    SandboxStorage storage, Log log) { prepareOps.preflight(host, pkg, storage, log); }

    void nativePreflight(Context host,
    SandboxPackage pkg, DexClassLoader guestLoader,
    String nativeDir, Log log) { prepareOps.nativePreflight(host, pkg, guestLoader, nativeDir, log); }

    void warmUpClasses(DexClassLoader preparedLoader,
    SandboxManifest manifest, Log log) { prepareOps.warmUpClasses(preparedLoader, manifest, log); }

    void pruneOdex(File odexDir, File keep) { prepareOps.pruneOdex(odexDir, keep); }

    /** Início da sessão atual (0 = nada rodando). */
    public long startedAtMs() { return startedAtMs; }

    /** Tempo de abertura da última sessão, em ms. */
    public long startupMs() { return startupMs; }

    /** Internet da sessao viva (toggle do Ambiente
     *  virtual). Sem sessao, desligada. */
    public boolean networkAllowed() {
        SandboxPermissions perms = sessionPermissions;
        if (perms != null) return perms.networkAllowed();
        Boolean live = SandboxNetworkGuard.allowedFor(
                virtualGuardLoader);
        return live != null && live.booleanValue();
    }

    /** Trava de socket ativa neste processo. */
    public boolean networkGuardActive() {
        return SandboxNetworkGuard.tcpActive();
    }

    /**
     * Liga/desliga a internet AGORA, sem reiniciar:
     * permissoes da sessao (embutido persiste nas prefs
     * do projeto; isolado e snapshot em memoria e quem
     * persiste e a IDE, avisada pelo protocolo) + trava
     * de socket da sessao viva. Conexao ja aberta nao e
     * cortada; o proximo connect/listen/send ja obedece.
     */
    public void setNetworkAllowedLive(boolean allowed) {
        SandboxPermissions perms = sessionPermissions;
        if (perms != null) perms.setNetworkAllowed(allowed);
        SandboxNetworkGuard.setNetworkAllowed(
                virtualGuardLoader, allowed);
        blackBox("internet do ambiente "
                + (allowed ? "ligada" : "desligada")
                + " ao vivo pelo painel de diagnostico");
    }

    public boolean isRunning() {
        return sessionActive && !stack.isEmpty();
    }

    /** Motivo real do ultimo fim de sessao (card da aba
     *  Build le daqui e do SandboxBlackBox.lastEnd). */
    public String lastEndReason() {
        return lastEndReason;
    }

    /** Arquivo principal da caixa-preta da sessao. */
    public File blackBoxFile() {
        return blackBoxFile;
    }

    /** Pilha atual (diagnostico/status). */
    public int activityStackSize() {
        return stack.size();
    }

    public String topActivityName() {
        SandboxEntry top = topEntry();
        return top == null || top.info == null ? ""
                : top.info.name;
    }

    // ---- PreviewInspector.Session: exposicao minima ----
    // A logica de inspecao/interacao mora na classe
    // propria (com.opus.engine.preview.PreviewInspector);
    // aqui so a sessao viva, sem tratamento.

    @Override public boolean running() {
        return sessionActive && !stack.isEmpty();
    }

    @Override public View decor() {
        SandboxEntry top = topEntry();
        if (top == null) return null;
        if (top.decor == null && top.activity != null
                && top.activity.getWindow() != null) {
            top.decor = top.activity.getWindow()
                    .getDecorView();
        }
        return top.decor;
    }

    @Override public Activity activity() {
        SandboxEntry top = topEntry();
        return top == null ? null : top.activity;
    }

    @Override public java.util.List<String> stackNames() {
        java.util.List<String> names =
                new java.util.ArrayList<String>();
        for (SandboxEntry entry : stack) {
            names.add(entry.info == null ? ""
                    : entry.info.name);
        }
        return names;
    }

    @Override public ClassLoader guestClassLoader() {
        return loader;
    }

    @Override public boolean back() {
        return handleBackPressed();
    }

    @Override public String lastError() {
        return lastGuestError;
    }

    @Override public long lastErrorAtMs() {
        return lastGuestErrorAtMs;
    }

    @Override public String mode() {
        return isolatedProcess ? "isolated" : "embedded";
    }
}
