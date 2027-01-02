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
 * Guarda do Looper principal: mensagem do guest que
 * crasha nao derruba a IDE; fila principal nao para.
 */
final class SandboxLooperGuard {

    final SandboxCrashShield shield;

    SandboxLooperGuard(SandboxCrashShield shield) {
        this.shield = shield;
    }

    /** Handler por thread na principal so serviria pro
     *  guest engolir/matar crash que a guarda relanca como
     *  da IDE: removido, quem contem e a guarda. */
    void clearMainThreadHandler() {
        Thread main = Looper.getMainLooper().getThread();
        Thread.UncaughtExceptionHandler removed =
                main.getUncaughtExceptionHandler();
        if (removed != null) {
            main.setUncaughtExceptionHandler(null);
            // Classe do handler removido no log: sem ela,
            // nao da pra saber se era o do guest, de uma
            // biblioteca ou da propria IDE.
            shield.r.shieldLog("mainHandlerRemoved|"
                            + removed.getClass().getName(),
                    "handler de crash instalado na thread "
                    + "principal removido: "
                    + removed.getClass().getName()
                    + " (quem contem crash na fila principal"
                    + " e a guarda da sessao)");
        }
    }

    /** Main sem responder com preview aberto: pilha dele
     *  na caixa-preta (launch lento, travamento do guest
     *  ou ANR em formacao). Nao declara morte: processo
     *  vivo neste instante, heartbeat/etapa confirmam. */
    void checkMainStuck() {
        if (!shield.r.sessionActive || shield.r.mainAliveAtMs <= 0) return;
        long now = System.currentTimeMillis();
        long stale = now - shield.r.mainAliveAtMs;
        if (stale < 6000
                || now - shield.r.mainStuckLoggedAtMs < 15000) {
            return;
        }
        shield.r.mainStuckLoggedAtMs = now;
        Thread main = Looper.getMainLooper().getThread();
        shield.r.blackBox("thread principal sem responder ha "
                + (stale / 1000) + "s com preview aberto "
                + "(launch/provider/Application bloqueando, "
                + "travamento do guest ou ANR em formacao; "
                + "processo vivo neste instante) · pilha do "
                + "main: " + framesSummary(main.getStackTrace())
                + " · " + SandboxBlackBox.heapLine());
        // Dump completo 1x por travamento: a pilha truncada
        // de 8 frames nao mostra quem segura o lock nem a
        // thread que o main espera (caso WebView/Chromium).
        try {
            StringBuilder dump = new StringBuilder();
            for (java.util.Map.Entry<Thread, StackTraceElement[]>
                    entry : Thread.getAllStackTraces()
                            .entrySet()) {
                Thread t = entry.getKey();
                StackTraceElement[] frames = entry.getValue();
                if (frames == null || frames.length == 0) {
                    continue;
                }
                dump.append("\n  [").append(t.getName())
                        .append("] ").append(t.getState());
                int limit = Math.min(frames.length, 24);
                for (int i = 0; i < limit; i++) {
                    dump.append("\n    at ")
                            .append(frames[i]);
                }
                if (dump.length() > 12000) break;
            }
            shield.r.blackBox("dump de threads do travamento:"
                    + dump);
        } catch (Throwable ignored) {}
    }

    /**
     * Guarda da fila principal: excecao do guest durante
     * traversal/layout/input/callback (fora de callGuest)
     * ia pro uncaught handler e a thread principal morria
     * mesmo com o handler retornando. O loop aninhado
     * captura, classifica guest x IDE e so contem crash
     * do guest (motivo + caixa-preta + dialog, IDE viva),
     * inclusive crash tardio apos o stop (decor/callback
     * residual); crash da IDE relanca intacto. Erro
     * secundario na contencao nunca volta pra fila.
     * Looper.loop() retornando = quit/quitSafely na fila
     * principal: a fila e reaberta (mensagens removidas
     * pelo quit se perdem) em vez de spin/morte da UI.
     * Instalada uma vez por processo, ja na preparacao.
     */
    static synchronized void installLooperGuard() {
        if (SandboxRunner.looperGuardInstalled) return;
        SandboxRunner.looperGuardInstalled = true;
        new Handler(Looper.getMainLooper()).post(
                new Runnable() {
            @Override public void run() {
                while (true) {
                    try {
                        Looper.loop();
                    } catch (Throwable e) {
                        SandboxRunner runner = SandboxRunner.active != null
                                ? SandboxRunner.active : SandboxRunner.lastRunner;
                        Thread main = Looper.getMainLooper()
                                .getThread();
                        boolean guest = false;
                        if (runner != null) {
                            try {
                                guest = runner.isGuestCrash(
                                        main, e);
                            } catch (Throwable ignored) {
                                guest = runner.sessionActive;
                            }
                        }
                        if (!guest) {
                            if (e instanceof RuntimeException) {
                                throw (RuntimeException) e;
                            }
                            if (e instanceof Error) {
                                throw (Error) e;
                            }
                            throw new RuntimeException(e);
                        }
                        try {
                            runner.blackBox("CRASH do guest "
                                    + "na fila principal "
                                    + "(interacao/layout/"
                                    + "input/callback): "
                                    + SandboxRunner.causeChain(e) + " · "
                                    + stackSummary(e));
                            if (runner.sessionActive) {
                                runner.handleGuestCrash(e);
                            } else {
                                runner.logLateGuestCrash(
                                        main, e);
                            }
                        } catch (Throwable secondary) {
                            android.util.Log.e("OpusSandbox",
                                    "contencao de crash do "
                                            + "guest falhou: "
                                            + SandboxRunner.causeChain(
                                                    secondary)
                                            + " · crash original: "
                                            + SandboxRunner.causeChain(e));
                            try {
                                if (runner.sessionActive) {
                                    runner.stopInternal();
                                }
                            } catch (Throwable ignored) {}
                        }
                        continue;
                    }
                    // loop retornou sem excecao: quit.
                    SandboxRunner runner = SandboxRunner.active != null
                            ? SandboxRunner.active : SandboxRunner.lastRunner;
                    boolean reopened =
                            resetMainQueueQuitting();
                    String line = "Fila principal encerrada "
                            + "(quit/quitSafely) com preview "
                            + (runner != null
                                    && runner.sessionActive
                                    ? "aberto" : "ja encerrado")
                            + ": " + (reopened
                                    ? "fila reaberta pela "
                                            + "blindagem, IDE "
                                            + "viva (mensagens "
                                            + "pendentes "
                                            + "removidas pelo "
                                            + "quit se perderam)"
                                    : "nao foi possivel reabrir "
                                            + "a fila por "
                                            + "reflexao; IDE pode "
                                            + "ficar sem responder "
                                            + "(limite)");
                    android.util.Log.e("OpusSandbox", line);
                    if (runner != null) {
                        try {
                            runner.log(line);
                        } catch (Throwable ignored) {}
                        if (reopened && runner.sessionActive) {
                            runner.mainHandler.postDelayed(
                                    runner.finishPoll, 60);
                        }
                    }
                    if (!reopened) {
                        try {
                            Thread.sleep(250);
                        } catch (InterruptedException ignored) {}
                    }
                }
            }
        });
    }

    /** Desfaz mQuitting da fila principal apos quit do
     *  guest. Reflexao barrada = false (limite logado). */
    static boolean resetMainQueueQuitting() {
        try {
            Looper main = Looper.getMainLooper();
            java.lang.reflect.Field queueField =
                    Looper.class.getDeclaredField("mQueue");
            queueField.setAccessible(true);
            Object queue = queueField.get(main);
            java.lang.reflect.Field quittingField =
                    queue.getClass()
                            .getDeclaredField("mQuitting");
            quittingField.setAccessible(true);
            synchronized (queue) {
                quittingField.setBoolean(queue, false);
            }
            return true;
        } catch (Throwable e) {
            return false;
        }
    }

    /** Decisao pura do wrap (fixture): so envolve handler
     *  novo do guest, nunca o escudo nem o da IDE. */
    static boolean shouldWrapHandler(boolean currentIsShield,
            boolean currentIsWrapping, boolean currentIsIde,
            boolean currentIsNull) {
        return !currentIsNull && !currentIsShield
                && !currentIsWrapping && !currentIsIde;
    }

    static String framesSummary(
            StackTraceElement[] frames) {
        if (frames == null || frames.length == 0) return "";
        StringBuilder sb = new StringBuilder();
        int limit = Math.min(frames.length, 8);
        for (int i = 0; i < limit; i++) {
            if (sb.length() > 0) sb.append(" <- ");
            sb.append(frames[i].getClassName()).append('.')
                    .append(frames[i].getMethodName())
                    .append(':').append(frames[i].getLineNumber());
        }
        return sb.toString();
    }

    static String stackSummary(Throwable error) {
        if (error == null) return "";
        StringBuilder sb = new StringBuilder(
                framesSummary(error.getStackTrace()));
        Throwable cause = error.getCause();
        if (cause != null && cause != error) {
            sb.append(" · causa: ").append(SandboxRunner.causeChain(cause));
        }
        return sb.toString();
    }
}
