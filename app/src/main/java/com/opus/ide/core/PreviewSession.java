package com.opus.ide.core;

import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Messenger;
import android.os.RemoteException;

import com.opus.engine.sandbox.PreviewProtocol;
import com.opus.engine.sandbox.SandboxRunner;

import java.lang.ref.WeakReference;

/**
 * Estado da sessão do preview isolado, vivo só no processo
 * :preview e compartilhado entre PreviewService (IPC com a
 * IDE) e PreviewActivity (tela do guest). Um guest por vez:
 * launch novo substitui a sessão anterior.
 *
 * Anti-loop: config de launch fica "pendente" com token até
 * a PreviewActivity consumir. Recriação da Activity sem
 * token pendente (processo restaurado pelo sistema, morte
 * anterior) nunca relança guest sozinha.
 */
final class PreviewSession {

    private PreviewSession() {}

    /** Config aguardando a Activity consumir (token dela). */
    static volatile Bundle pendingConfig;
    static volatile String pendingToken;
    /** Sessão em andamento (launching ou rodando). */
    static volatile String activeToken;
    static volatile Bundle activeConfig;
    static volatile boolean launching;
    static volatile boolean running;
    static volatile boolean foreground;
    static volatile SandboxRunner runner;
    static volatile WeakReference<PreviewActivity> activityRef;
    /** Preparação anterior ainda rodando (cancelada): o
     *  próximo prepare espera ela sair, sem duas extrações
     *  brigando no mesmo storage. */
    static volatile Thread prepareThread;

    private static volatile Messenger client;
    private static volatile IBinder clientBinder;
    private static final Handler MAIN =
            new Handler(Looper.getMainLooper());

    private static final IBinder.DeathRecipient CLIENT_DEATH =
            new IBinder.DeathRecipient() {
                @Override public void binderDied() {
                    // IDE morreu/fechou com preview aberto:
                    // guest órfão não fica rodando sem dono.
                    MAIN.post(new Runnable() {
                        @Override public void run() {
                            PreviewActivity activity = activity();
                            if (activity != null) {
                                activity.stopSession(
                                        "IDE encerrou com o"
                                                + " preview aberto",
                                        false);
                            } else if (runner != null) {
                                try {
                                    runner.stopWithReason(
                                            "IDE encerrou com o"
                                                    + " preview"
                                                    + " aberto");
                                } catch (Throwable ignored) {}
                                launching = false;
                                running = false;
                            }
                        }
                    });
                }
            };

    static PreviewActivity activity() {
        WeakReference<PreviewActivity> ref = activityRef;
        return ref == null ? null : ref.get();
    }

    /** Cliente IPC atual (Messenger da IDE) + morte dele. */
    static synchronized void setClient(Messenger messenger) {
        if (messenger == null) return;
        IBinder binder = null;
        try {
            binder = messenger.getBinder();
        } catch (Throwable ignored) {}
        if (binder != null && binder == clientBinder) {
            client = messenger;
            return;
        }
        if (clientBinder != null) {
            try {
                clientBinder.unlinkToDeath(CLIENT_DEATH, 0);
            } catch (Throwable ignored) {}
        }
        client = messenger;
        clientBinder = binder;
        if (binder != null) {
            try {
                binder.linkToDeath(CLIENT_DEATH, 0);
            } catch (Throwable ignored) {}
        }
    }

    static String label() {
        Bundle config = activeConfig != null
                ? activeConfig : pendingConfig;
        String label = config == null ? null
                : config.getString(PreviewProtocol.KEY_LABEL);
        return label == null || label.isEmpty()
                ? "Preview" : label;
    }

    static String projectKey() {
        Bundle config = activeConfig != null
                ? activeConfig : pendingConfig;
        String key = config == null ? null
                : config.getString(
                        PreviewProtocol.KEY_PROJECT_KEY);
        return key == null ? "" : key;
    }

    /** Estado atual pro STATUS/STACK_CHANGED da IDE. */
    static Bundle statusBundle() {
        Bundle bundle = new Bundle();
        SandboxRunner current = runner;
        bundle.putString(PreviewProtocol.KEY_TOKEN,
                activeToken);
        bundle.putBoolean(PreviewProtocol.KEY_RUNNING,
                running && current != null
                        && current.isRunning());
        bundle.putBoolean(PreviewProtocol.KEY_LAUNCHING,
                launching);
        bundle.putBoolean(PreviewProtocol.KEY_FOREGROUND,
                foreground);
        bundle.putInt(PreviewProtocol.KEY_STACK_SIZE,
                current == null ? 0
                        : current.activityStackSize());
        bundle.putString(PreviewProtocol.KEY_TOP_ACTIVITY,
                current == null ? ""
                        : current.topActivityName());
        bundle.putLong(PreviewProtocol.KEY_STARTED_AT,
                current == null ? 0 : current.startedAtMs());
        bundle.putLong(PreviewProtocol.KEY_STARTUP_MS,
                current == null ? 0 : current.startupMs());
        bundle.putInt(PreviewProtocol.KEY_PID,
                android.os.Process.myPid());
        bundle.putString(PreviewProtocol.KEY_PROCESS,
                OpusApplication.processName(
                        activity() == null
                                ? null : activity()));
        bundle.putString(PreviewProtocol.KEY_LABEL, label());
        bundle.putString(PreviewProtocol.KEY_PROJECT_KEY,
                projectKey());
        return bundle;
    }

    /** Evento pra IDE. Cliente morto/ausente não derruba o
     *  preview: a caixa-preta guarda o rastro e a morte do
     *  cliente encerra a sessão pelo DeathRecipient. */
    static void send(int what, Bundle bundle) {
        Messenger target = client;
        if (target == null) return;
        Bundle data = bundle == null ? new Bundle() : bundle;
        if (!data.containsKey(PreviewProtocol.KEY_TOKEN)) {
            data.putString(PreviewProtocol.KEY_TOKEN,
                    activeToken);
        }
        if (!data.containsKey(PreviewProtocol.KEY_PID)) {
            data.putInt(PreviewProtocol.KEY_PID,
                    android.os.Process.myPid());
        }
        try {
            target.send(PreviewProtocol.message(what, data));
        } catch (RemoteException e) {
            android.util.Log.i("OpusIDE",
                    "[preview] IDE nao recebeu evento " + what
                            + " (processo dela caiu?): " + e);
        } catch (Throwable ignored) {}
    }

    static void sendLog(String line) {
        send(PreviewProtocol.MSG_LOG,
                PreviewProtocol.lineBundle(activeToken, line));
    }

    static void sendStatus() {
        send(PreviewProtocol.MSG_STATUS, statusBundle());
    }

    static void sendStackChanged() {
        send(PreviewProtocol.MSG_STACK_CHANGED,
                statusBundle());
    }
}
