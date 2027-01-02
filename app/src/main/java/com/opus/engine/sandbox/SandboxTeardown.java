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
 * Parada da sessao e debug injetado: stop completo
 * sem zumbi, threads/mensagens do guest e canal
 * opus-debug da sessao.
 */
final class SandboxTeardown {

    final SandboxRunner r;

    SandboxTeardown(SandboxRunner r) {
        this.r = r;
    }

    void startDebugCore(SandboxContext sandbox, SandboxRunner.Log log) {
        r.debugCoreClass = null;
        try {
            r.debugCoreClass = Class.forName("opus.debug.DebugCore",
                    true, r.loader);
            final Method start = r.debugCoreClass.getMethod("start",
                    Context.class);
            final SandboxContext debugContext = sandbox;
            r.withGuestClassLoader(new Runnable() {
                @Override public void run() {
                    try {
                        start.invoke(null, debugContext);
                    } catch (Exception e) {
                        throw new IllegalStateException(e);
                    }
                }
            });
            r.blackBox("Ferramenta de debug ativa no preview "
                    + "(Logger lê do canal local)");
        } catch (ClassNotFoundException e) {
            String line = "Sem ferramenta de debug neste "
                    + "APK: Logger sem coleta";
            log.onLog(line);
            r.blackBox(line);
        } catch (Throwable e) {
            String line = "Ferramenta de debug não subiu: "
                    + r.causeChain(e);
            log.onLog(line);
            r.blackBox(line);
        }
    }

    void recordDebugCrash(Throwable cause) {
        if (r.debugCoreClass == null) return;
        try {
            java.io.StringWriter writer = new java.io.StringWriter();
            cause.printStackTrace(new java.io.PrintWriter(writer));
            r.debugCoreClass.getMethod("crash", String.class)
                    .invoke(null, writer.toString());
        } catch (Throwable ignored) {}
    }

    void debugEvent(String kind, String text) {
        if (r.debugCoreClass == null) return;
        try {
            r.debugCoreClass.getMethod("event", String.class,
                    String.class).invoke(null, kind, text);
        } catch (Throwable ignored) {}
    }

    void stopDebugCore() {
        if (r.debugCoreClass == null) return;
        try {
            r.debugCoreClass.getMethod("stop").invoke(null);
        } catch (Throwable ignored) {}
        r.debugCoreClass = null;
    }

    /** FIM em todo fim tratado: destroy do guest que
     *  lanca no meio do stop nao pode deixar a sessao
     *  sem FIM (viraria morte falsa) nem engolir o
     *  motivo. O finally fecha a caixa-preta sempre. */
    void stopInternal() {
        // Runner de preparacao parado antes do launch:
        // buffer adiado nao vaza pra proxima sessao.
        r.deferBlackBox = false;
        r.deferredBlackBox.clear();
        r.deferredStage = null;
        try {
            stopInternalInner();
        } finally {
            if (r.blackBoxOpen) {
                r.blackBoxOpen = false;
                r.removeShutdownHook();
                SandboxBlackBox.end(r.blackBoxFile, r.projectKey,
                        r.lastEndReason != null ? r.lastEndReason
                                : r.endReasonLogged
                                ? "sessao encerrada com"
                                        + " motivo acima"
                                : "sessao encerrada"
                                        + " (stop interno)");
            }
        }
    }

    void stopInternalInner() {
        r.stopVirtualLimits();
        // Diálogo de intent externo aberto/na fila fecha sem
        // abrir nada, ainda com a caixa-preta aberta pro
        // rastro; aprovação tardia não abre depois.
        r.dismissExternalIntents("sessão parando");
        r.dismissPermissionRequests("sessão parando");
        // FIM so DEPOIS do destroy (fim do metodo): gravar
        // no inicio calava o log do destroy e mascarava
        // morte durante o stop como fim limpo.
        if (r.blackBoxOpen) {
            r.stage("encerrando sessao: destroy do guest");
        }
        r.generation.incrementAndGet();
        if (r.active == r) r.active = null;
        r.sessionActive = false;
        // Chromium volta a delegar pro host: WebView da
        // IDE depois do preview nao herda asset do guest.
        if (SandboxWebViewContext.guest == r.sandbox) {
            SandboxWebViewContext.guest = null;
        }
        r.mainHandler.removeCallbacks(r.finishPoll);
        try {
            android.view.Choreographer.getInstance()
                    .removeFrameCallback(r.assetsFrameGuard);
        } catch (Throwable ignored) {}
        // Pilha inteira, de cima para baixo.
        while (!r.stack.isEmpty()) {
            r.destroyEntry(r.stack.get(r.stack.size() - 1), true);
        }
        r.cleanupGuestWindows(null);
        r.guest = null;
        r.guestActivities.clear();
        // Services e r.providers da sessao.
        java.util.List<String> serviceNames =
                new java.util.ArrayList<String>(r.services.keySet());
        for (String name : serviceNames) {
            SandboxServiceEntry entry = r.services.get(name);
            if (entry != null) r.destroyService(name, entry);
        }
        r.services.clear();
        r.stage("encerrando sessao: shutdown dos r.providers");
        for (ContentProvider provider : r.providers) {
            try {
                r.withGuestClassLoader(new Runnable() {
                    @Override public void run() {
                        provider.shutdown();
                    }
                });
            } catch (Throwable e) {
                android.util.Log.i("OpusSandbox",
                        "shutdown de provider falhou: "
                                + r.causeChain(e));
            }
        }
        r.providers.clear();
        r.providersByAuthority.clear();
        if (r.guestApplication != null) {
            r.stage("encerrando sessao:"
                    + " Application.onTerminate");
            final android.app.Application app = r.guestApplication;
            try {
                r.withGuestClassLoader(new Runnable() {
                    @Override public void run() {
                        app.onTerminate();
                    }
                });
            } catch (Throwable e) {
                android.util.Log.i("OpusSandbox",
                        "onTerminate falhou: " + r.causeChain(e));
            }
            r.guestApplication = null;
        }
        if (r.sandbox != null) {
            try { r.sandbox.unregisterAllReceivers(); }
            catch (Throwable ignored) {}
        }
        r.restoreInstrumentation();
        r.restoreSessionServiceProxies();
        interruptGuestThreads();
        purgeGuestMainMessages();
        stopDebugCore();
        r.restoreCrashHandler();
        if (r.sandbox != null) {
            try { r.sandbox.closeGuestResources(); }
            catch (Throwable ignored) {}
            r.sandbox = null;
        }
        r.componentFactory = null;
        r.loader = null;
        r.startedAtMs = 0;
        // FIM quem grava e o finally do stopInternal.
    }

    /** Todas as threads do processo, inclusive grupos
     *  criados pelo guest (Thread.enumerate so ve o grupo
     *  da thread atual). */
    static Thread[] allThreads() {
        ThreadGroup root = Thread.currentThread()
                .getThreadGroup();
        while (root != null && root.getParent() != null) {
            root = root.getParent();
        }
        if (root == null) return new Thread[0];
        Thread[] all = new Thread[Math.max(16,
                root.activeCount() * 2)];
        int count = root.enumerate(all, true);
        if (count == all.length) {
            Thread[] bigger = new Thread[all.length * 2];
            count = root.enumerate(bigger, true);
            all = bigger;
        }
        Thread[] out = new Thread[count];
        System.arraycopy(all, 0, out, 0, count);
        return out;
    }

    /** Threads vivas cujo TCCL é o loader do guest. */
    java.util.List<Thread> guestThreads() {
        java.util.List<Thread> out =
                new java.util.ArrayList<Thread>();
        if (r.loader == null) return out;
        Thread[] all = allThreads();
        int count = all.length;
        for (int i = 0; i < count; i++) {
            Thread thread = all[i];
            if (thread != null
                    && thread != Thread.currentThread()
                    && r.isGuestLoader(
                            thread.getContextClassLoader(),
                            r.loader)) {
                out.add(thread);
            }
        }
        return out;
    }

    void interruptGuestThreads() {
        java.util.List<Thread> before = guestThreads();
        for (Thread thread : before) {
            try { thread.interrupt(); } catch (Throwable ignored) {}
        }
        java.util.List<Thread> after = guestThreads();
        java.util.List<String> residue =
                new java.util.ArrayList<String>();
        for (Thread thread : after) {
            if (thread.isAlive()) residue.add(thread.getName());
        }
        if (!residue.isEmpty()) {
            android.util.Log.i("OpusSandbox",
                    "stop: threads do guest interrompidas, "
                            + "resíduo vivo: " + residue);
        }
    }

    /**
     * Remove mensagens pendentes do guest na fila principal:
     * callback cuja classe foi carregada pelo loader do guest.
     * Reflexão defensiva: qualquer falha só loga e segue.
     */
    void purgeGuestMainMessages() {
        if (r.loader == null) return;
        try {
            android.os.Looper main = android.os.Looper.getMainLooper();
            java.lang.reflect.Field queueField =
                    android.os.Looper.class
                            .getDeclaredField("mQueue");
            queueField.setAccessible(true);
            Object queue = queueField.get(main);
            java.lang.reflect.Field messagesField = queue.getClass()
                    .getDeclaredField("mMessages");
            messagesField.setAccessible(true);
            synchronized (queue) {
                Object message = messagesField.get(queue);
                Object previous = null;
                int removed = 0;
                while (message != null) {
                    java.lang.reflect.Field nextField =
                            message.getClass()
                                    .getDeclaredField("next");
                    nextField.setAccessible(true);
                    Object next = nextField.get(message);
                    if (isGuestMessage(message)) {
                        if (previous == null) {
                            messagesField.set(queue, next);
                        } else {
                            nextField.set(previous, next);
                        }
                        removed++;
                    } else {
                        previous = message;
                    }
                    message = next;
                }
                if (removed > 0) {
                    android.util.Log.i("OpusSandbox",
                            "stop: " + removed + " mensagem(ns) do "
                                    + "guest removida(s) do main looper");
                }
            }
        } catch (Throwable e) {
            android.util.Log.i("OpusSandbox",
                    "stop: fila principal não purgável: " + e);
        }
    }

    boolean isGuestMessage(Object message) {
        try {
            java.lang.reflect.Field callbackField =
                    message.getClass().getDeclaredField("callback");
            callbackField.setAccessible(true);
            Object callback = callbackField.get(message);
            return callback != null && r.isGuestLoader(
                    callback.getClass().getClassLoader(),
                    r.loader);
        } catch (Throwable e) {
            return false;
        }
    }
}
