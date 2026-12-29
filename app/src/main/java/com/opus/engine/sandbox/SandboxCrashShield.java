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
 * Blindagem de crash do preview: handler global,
 * watchdog, guarda do Looper principal e
 * classificacao crash do guest x crash da IDE.
 */
final class SandboxCrashShield {

    final SandboxLooperGuard looperOps = new SandboxLooperGuard(this);

    final SandboxRunner r;

    SandboxCrashShield(SandboxRunner r) {
        this.r = r;
    }

    // ---------- crash: guest x IDE ----------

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
    void installGuestCrashHandler(final SandboxRunner.Log log) {
        SandboxRunner.lastRunner = r;
        if (r.manifest != null && r.manifest.packageName != null) {
            r.guestPackageName = r.manifest.packageName;
        }
        if (r.loader != null) {
            r.crashLoaderRef =
                    new java.lang.ref.WeakReference<ClassLoader>(
                            r.loader);
        }
        synchronized (SandboxRunner.class) {
            if (SandboxRunner.shieldHandler == null) {
                SandboxRunner.ideHandler = Thread
                        .getDefaultUncaughtExceptionHandler();
                SandboxRunner.shieldHandler =
                        new Thread.UncaughtExceptionHandler() {
                    @Override public void uncaughtException(
                            Thread thread, Throwable error) {
                        handleUncaught(thread, error, false);
                    }
                };
                Thread.setDefaultUncaughtExceptionHandler(
                        SandboxRunner.shieldHandler);
                startShieldWatchdogLocked();
            }
        }
        r.previousHandler = SandboxRunner.ideHandler;
        r.guestHandler = SandboxRunner.shieldHandler;
        // Handler que sobrou de sessao anterior ou que o
        // guest instalou antes deste launch: envolve ja.
        wrapGuestHandlerIfNeeded();
    }

    /**
     * Crash nao tratado em qualquer thread (principal sem
     * guarda, fundo, binder, pool, render): classifica
     * guest x IDE e contem o do guest sem delegar pra
     * handler que encerra processo. Principal: a guarda do
     * Looper e quem contem na fila; chegar aqui e excecao
     * que escapou do loop, entao registro sincrono + fim
     * de sessao sincrono gravam motivo/FIM antes da morte
     * da thread (thread principal que saiu do loop nao se
     * salva em Java). Fundo com sessao viva: erro visivel
     * e sessao segue, exceto OOM, que encerra a sessao
     * pra liberar o heap compartilhado antes da IDE cair.
     */
    static void handleUncaught(Thread thread,
            Throwable error, boolean fromGuestHandler) {
        SandboxRunner runner = SandboxRunner.active != null ? SandboxRunner.active
                : SandboxRunner.lastRunner;
        if (runner == null || error == null) {
            delegateToIde(thread, error);
            return;
        }
        boolean guest;
        try {
            guest = runner.isGuestCrash(thread, error);
        } catch (Throwable e) {
            guest = runner.sessionActive;
        }
        if (runner.sessionActive || runner.blackBoxOpen) {
            try {
                runner.blackBox("CRASH nao tratado na thread "
                        + (thread == null ? "?"
                                : thread.getName())
                        + ": " + SandboxRunner.causeChain(error) + " · "
                        + stackSummary(error) + " · "
                        + SandboxBlackBox.heapLine()
                        + (fromGuestHandler
                                ? " · handler do app nao"
                                        + " acionado (contido"
                                        + " pela sessao)"
                                : ""));
            } catch (Throwable ignored) {}
        }
        if (!guest) {
            delegateToIde(thread, error);
            return;
        }
        boolean mainThread = thread != null
                && thread == Looper.getMainLooper().getThread();
        if (mainThread) {
            if (runner.sessionActive) {
                try {
                    runner.handleGuestCrash(error);
                } catch (Throwable ignored) {}
            } else {
                runner.logLateGuestCrash(thread, error);
            }
            return;
        }
        if (!runner.sessionActive) {
            runner.logLateGuestCrash(thread, error);
            return;
        }
        final SandboxRunner target = runner;
        final String threadName = thread == null ? "?"
                : thread.getName();
        final boolean fatal =
                error instanceof OutOfMemoryError;
        new Handler(Looper.getMainLooper()).post(
                new Runnable() {
            @Override public void run() {
                if (!target.sessionActive) {
                    target.logLateGuestCrash(
                            Thread.currentThread(), error);
                    return;
                }
                if (fatal) {
                    target.handleGuestCrash(error);
                } else {
                    target.logGuestError("thread de fundo \""
                            + threadName + "\"", error);
                }
            }
        });
    }

    /** Crash de thread residua apos o fim da sessao:
     *  contido e visivel, sem reabrir sessao nem matar IDE. */
    void logLateGuestCrash(Thread thread,
                                   Throwable error) {
        String line = "Crash tardio do app em preview "
                + "contido (sessao ja encerrada, IDE viva) "
                + "na thread \""
                + (thread == null ? "?" : thread.getName())
                + "\": " + SandboxRunner.causeChain(error);
        android.util.Log.e("OpusSandbox", line);
        r.log(line);
    }

    static void delegateToIde(Thread thread,
                                      Throwable error) {
        Thread.UncaughtExceptionHandler ide = SandboxRunner.ideHandler;
        if (ide != null && ide != SandboxRunner.shieldHandler
                && ide != SandboxRunner.shieldWrappingHandler) {
            ide.uncaughtException(thread, error);
        }
    }

    /**
     * Watchdog da blindagem (100ms, daemon, TCCL da IDE):
     * guest trocando o handler padrao, handler por thread
     * dele ou handler na thread principal sao envolvidos/
     * removidos mesmo com a thread principal ocupada no
     * launch (provider/Application bloqueando o poll) e
     * depois do stop. Tambem grava a pilha do main se ele
     * parar de responder com preview aberto: morte por
     * hang/ANR deixa onde estava, nao so a ultima etapa.
     */
    static void startShieldWatchdogLocked() {
        if (SandboxRunner.shieldWatchdogStarted) return;
        SandboxRunner.shieldWatchdogStarted = true;
        Thread watchdog = new Thread(new Runnable() {
            @Override public void run() {
                int tick = 0;
                while (true) {
                    try {
                        Thread.sleep(100);
                    } catch (InterruptedException e) {
                        // segue: watchdog nao morre
                    }
                    try {
                        SandboxRunner runner = SandboxRunner.active != null
                                ? SandboxRunner.active : SandboxRunner.lastRunner;
                        if (runner == null) continue;
                        runner.wrapGuestHandlerIfNeeded();
                        runner.clearMainThreadHandler();
                        if (++tick % 5 == 0) {
                            runner.wrapGuestThreadHandlers();
                        }
                        runner.checkMainStuck();
                    } catch (Throwable ignored) {
                        // erro proprio nao mata o watchdog
                    }
                }
            }
        }, "opus-preview-crash-shield");
        watchdog.setDaemon(true);
        watchdog.setPriority(Math.max(Thread.MIN_PRIORITY,
                Thread.NORM_PRIORITY - 1));
        watchdog.setContextClassLoader(
                SandboxRunner.class.getClassLoader());
        watchdog.start();
    }

    void clearMainThreadHandler() { looperOps.clearMainThreadHandler(); }

    /** Handler por thread instalado pelo guest nas threads
     *  dele (TCCL = loader do guest ou filho): envolvido
     *  sem delegar, igual ao handler padrao. */
    void wrapGuestThreadHandlers() {
        ClassLoader guestLoader = crashLoader();
        if (guestLoader == null) return;
        Thread[] all = r.allThreads();
        int count = all.length;
        Thread main = Looper.getMainLooper().getThread();
        for (int i = 0; i < count; i++) {
            final Thread thread = all[i];
            if (thread == null || thread == main
                    || thread == Thread.currentThread()) {
                continue;
            }
            if (!isGuestLoader(
                    thread.getContextClassLoader(),
                    guestLoader)) {
                continue;
            }
            Thread.UncaughtExceptionHandler current =
                    thread.getUncaughtExceptionHandler();
            if (current == null
                    || r.shieldedThreadHandlers.get(thread)
                            == current) {
                continue;
            }
            Thread.UncaughtExceptionHandler wrapper =
                    new Thread.UncaughtExceptionHandler() {
                @Override public void uncaughtException(
                        Thread t, Throwable error) {
                    handleUncaught(t, error, true);
                }
            };
            r.shieldedThreadHandlers.put(thread, wrapper);
            thread.setUncaughtExceptionHandler(wrapper);
            shieldLog("threadHandlerWrapped",
                    "handler de crash por thread do guest "
                    + "envolvido na thread \""
                    + thread.getName()
                    + "\" (contido sem delegar; "
                    + "resumo 1x por sessao)");
        }
    }

    /**
     * Linha da blindagem: detalhe so na caixa-preta, 1x
     * por chave na sessao (handler removido aparecia 2x
     * no console a cada launch), com teto de flood pra
     * guest trocando handler em loop nao encher o
     * arquivo. Console nao ve blindagem funcionando;
     * crash contido em si continua linha de erro.
     */
    void shieldLog(String key, String line) {
        long now = System.currentTimeMillis();
        if (now - r.lastShieldLogMs < 5000
                && r.detailOnce.contains(key)) {
            android.util.Log.i("OpusSandbox", line);
            return;
        }
        r.lastShieldLogMs = now;
        if (r.sessionActive || r.blackBoxOpen) {
            r.detailOnce(key, line);
        } else {
            android.util.Log.i("OpusSandbox", line);
        }
    }

    void checkMainStuck() { looperOps.checkMainStuck(); }

    static void installLooperGuard() { SandboxLooperGuard.installLooperGuard(); }

    static boolean resetMainQueueQuitting() { return SandboxLooperGuard.resetMainQueueQuitting(); }

    static boolean shouldWrapHandler(boolean currentIsShield,
    boolean currentIsWrapping, boolean currentIsIde,
    boolean currentIsNull) { return SandboxLooperGuard.shouldWrapHandler(currentIsShield, currentIsWrapping, currentIsIde, currentIsNull); }

    static String framesSummary(
    StackTraceElement[] frames) { return SandboxLooperGuard.framesSummary(frames); }

    static String stackSummary(Throwable error) { return SandboxLooperGuard.stackSummary(error); }

    /**
     * Guest que instala o proprio handler (tela de erro/
     * crash-report dele) substituia o da sessao e o fluxo
     * dele costuma encerrar o processo (killProcess/exit):
     * no preview isso matava a IDE junto. Agora o handler
     * dele e envolvido e NUNCA acionado: crash do guest e
     * contido pela sessao com o original logado (caixa-
     * preta + console + pilha), crash da IDE vai pro
     * handler da IDE. Conferido na saida de todo ponto de
     * entrada do guest, no poll, no watchdog (100ms, vale
     * no launch bloqueado e apos o stop) e no launch.
     * Handler restaurado pra null/IDE por fora do escudo
     * tambem volta pro escudo: bypass nao reabre o furo.
     */
    void wrapGuestHandlerIfNeeded() {
        try {
            if (SandboxRunner.shieldHandler == null) return;
            Thread.UncaughtExceptionHandler current = Thread
                    .getDefaultUncaughtExceptionHandler();
            if (current == null || current == SandboxRunner.ideHandler) {
                Thread.setDefaultUncaughtExceptionHandler(
                        SandboxRunner.shieldHandler);
                shieldLog("defaultHandlerRestored|"
                                + (current == null
                                        ? "null" : "ide"),
                        "handler de crash padrao restaurado "
                        + "pro escudo da sessao (estava "
                        + (current == null ? "null"
                                : "o da IDE sem escudo")
                        + ")");
                return;
            }
            if (!shouldWrapHandler(current == SandboxRunner.shieldHandler,
                    current == SandboxRunner.shieldWrappingHandler,
                    current == SandboxRunner.ideHandler, false)) {
                return;
            }
            String handlerClass = current.getClass().getName();
            if ((handlerClass.startsWith("com.opus.engine.")
                    || handlerClass.startsWith("com.opus.ide.")
                    || handlerClass.startsWith("com.opus.ui."))
                    && (r.guestPackageName.isEmpty()
                            || !handlerClass.startsWith(
                                    r.guestPackageName + "."))) {
                // Handler da propria IDE instalado depois do
                // escudo: ele e o destino do crash genuino,
                // nao handler do guest pra envolver.
                SandboxRunner.ideHandler = current;
                r.previousHandler = current;
                Thread.setDefaultUncaughtExceptionHandler(
                        SandboxRunner.shieldHandler);
                return;
            }
            r.shieldGuestInstalledHandler = current;
            r.guestInstalledHandler = current;
            Thread.UncaughtExceptionHandler wrapping =
                    new Thread.UncaughtExceptionHandler() {
                @Override public void uncaughtException(
                        Thread thread, Throwable error) {
                    handleUncaught(thread, error, true);
                }
            };
            SandboxRunner.shieldWrappingHandler = wrapping;
            r.wrappingHandler = wrapping;
            Thread.setDefaultUncaughtExceptionHandler(wrapping);
            shieldLog("appHandlerWrapped|"
                            + current.getClass().getName(),
                    "handler de crash do app envolvido pela "
                    + "blindagem: crash do guest contido sem "
                    + "acionar o handler do app (ele poderia "
                    + "encerrar o processo da IDE); crash da "
                    + "IDE segue pro handler da IDE");
        } catch (Throwable ignored) {}
    }

    /**
     * Stop nao remove o escudo: restaurar o handler da IDE
     * aqui era o furo do crash tardio (thread residua,
     * callback atrasado, decor residual) matando a IDE
     * depois do preview fechado. So desenrola o wrapper do
     * guest de volta pro escudo; classificacao apos o stop
     * usa pacote/loader retidos e so contem origem guest/
     * sandbox, crash da IDE segue delegando.
     */
    void restoreCrashHandler() {
        try {
            Thread.UncaughtExceptionHandler current = Thread
                    .getDefaultUncaughtExceptionHandler();
            if (SandboxRunner.shieldHandler != null
                    && current != SandboxRunner.shieldHandler) {
                Thread.setDefaultUncaughtExceptionHandler(
                        SandboxRunner.shieldHandler);
            }
        } catch (Throwable ignored) {}
        r.guestHandler = SandboxRunner.shieldHandler;
        r.previousHandler = SandboxRunner.ideHandler;
        r.guestInstalledHandler = null;
        r.wrappingHandler = null;
    }

    ClassLoader crashLoader() {
        DexClassLoader current = r.loader;
        if (current != null) return current;
        java.lang.ref.WeakReference<ClassLoader> ref =
                r.crashLoaderRef;
        return ref == null ? null : ref.get();
    }

    /** Loader do guest ou filho dele (plugin/dinamico). */
    static boolean isGuestLoader(
            ClassLoader candidate, ClassLoader guestLoader) {
        if (candidate == null || guestLoader == null) {
            return false;
        }
        for (ClassLoader cl = candidate; cl != null;
                cl = cl.getParent()) {
            if (cl == guestLoader) return true;
        }
        return false;
    }

    /**
     * Decisao pura guest x IDE (fixture). Origem guest/
     * sandbox contem sempre, inclusive apos o stop (crash
     * tardio). Com sessao ativa, erro de VM (OOM/stack/
     * interno: heap e pilha compartilhados) e pilha so de
     * framework/biblioteca (traversal/layout/input/janela/
     * binder sobre o guest, classe/link do dex dele, API
     * nao suportada respondendo no framework) sao do
     * guest/sessao: contem e encerra/loga com motivo.
     * Pilha com frame da IDE fora do sandbox e sem origem
     * guest e crash genuino da IDE: relanca/delega mesmo
     * com preview aberto. Sem sessao, framework puro e da
     * IDE. Vies declarado: na duvida com sessao ativa,
     * contem (IDE viva) e o motivo fica logado.
     */
    static boolean classifyGuestCrash(boolean sessionActive,
            boolean tcclGuest, boolean guestFrame,
            boolean sandboxFrame, boolean ideFrame,
            boolean vmError) {
        if (tcclGuest || guestFrame || sandboxFrame) {
            return true;
        }
        if (!sessionActive) return false;
        if (vmError) return true;
        if (ideFrame) return false;
        return true;
    }

    boolean isGuestCrash(Thread thread,
                                 Throwable error) {
        if (error == null) return false;
        ClassLoader guestLoader = crashLoader();
        boolean tcclGuest = thread != null && isGuestLoader(
                thread.getContextClassLoader(), guestLoader);
        boolean guestFrame = false;
        boolean sandboxFrame = false;
        boolean ideFrame = false;
        boolean vmError = false;
        java.util.Set<Throwable> seen =
                java.util.Collections.newSetFromMap(
                        new java.util.IdentityHashMap<
                                Throwable, Boolean>());
        Throwable current = error;
        while (current != null && seen.add(current)
                && seen.size() <= 16) {
            if (current instanceof VirtualMachineError) {
                vmError = true;
            }
            StackTraceElement[] frames =
                    current.getStackTrace();
            int limit = Math.min(frames.length, 200);
            for (int i = 0; i < limit; i++) {
                String name = frames[i].getClassName();
                if (name == null) continue;
                if (isGuestClass(name, guestLoader)) {
                    guestFrame = true;
                } else if (name.startsWith(
                        "com.opus.engine.sandbox.")) {
                    sandboxFrame = true;
                } else if (name.startsWith("com.opus.")) {
                    ideFrame = true;
                }
            }
            if (guestFrame || sandboxFrame) return true;
            current = current.getCause();
        }
        return classifyGuestCrash(r.sessionActive, tcclGuest,
                guestFrame, sandboxFrame, ideFrame, vmError);
    }

    boolean isGuestClass(String className,
                                 ClassLoader guestLoader) {
        if (className == null) return false;
        String pkg = r.guestPackageName;
        if (pkg != null && !pkg.isEmpty()
                && (className.equals(pkg)
                        || className.startsWith(pkg + "."))) {
            // Pacote do guest, inclusive classe carregada
            // por loader filho/dinamico que o findLoadedClass
            // do loader principal nao enxerga.
            return true;
        }
        if (guestLoader == null) return false;
        if (className.startsWith("android.")
                || className.startsWith("java.")
                || className.startsWith("dalvik.")
                || className.startsWith(
                        "com.opus.engine.sandbox.")) {
            return false;
        }
        try {
            java.lang.reflect.Method findLoaded =
                    r.findLoadedClassMethod;
            if (findLoaded == null) {
                findLoaded = ClassLoader.class
                        .getDeclaredMethod("findLoadedClass",
                                String.class);
                findLoaded.setAccessible(true);
                r.findLoadedClassMethod = findLoaded;
            }
            Object loaded = findLoaded.invoke(guestLoader,
                    className);
            return loaded instanceof Class && isGuestLoader(
                    ((Class<?>) loaded).getClassLoader(),
                    guestLoader);
        } catch (Throwable e) {
            return false;
        }
    }
}
