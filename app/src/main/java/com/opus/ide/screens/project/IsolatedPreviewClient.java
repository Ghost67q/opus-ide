package com.opus.ide.screens.project;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.RemoteException;

import com.opus.engine.sandbox.PreviewProtocol;
import com.opus.ui.core.I18n;
import com.opus.ide.core.MainActivity;
import com.opus.ide.core.PreviewActivity;
import com.opus.ide.core.PreviewService;

import org.json.JSONObject;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Cliente IPC do preview isolado na IDE: bind no
 * PreviewService (:preview), LAUNCH/STOP/BACK/
 * SIMULATE_CRASH/QUERY_STATUS por Messenger e cache do
 * estado (rodando, telas, frente) pros cartões da aba.
 *
 * Morte do :preview sem evento (crash nativo/abort,
 * System.exit, OOM-kill) é detectada por linkToDeath +
 * onServiceDisconnected: vira onProcessDied uma vez só, a
 * IDE segue aberta e o motivo sai da caixa-preta (sem
 * FIM) + razão histórica do sistema. Fim tratado
 * (FINISHED/CRASH) desbinda sem virar "processo caiu".
 */
public final class IsolatedPreviewClient {

    public interface Listener {
        void onLog(String line);
        void onProgress(String step, float fraction);
        void onStarted();
        void onStackChanged();
        /** Fim tratado; failed = launch isolado falhou. */
        void onFinished(String reason, boolean failed);
        /** Nova versao falhou na preparacao; a sessao
         *  anterior segue rodando no :preview. */
        void onLaunchFailedKept(String reason,
                                String detail);
        void onCrash(String detail);
        /** Processo :preview morreu sem evento de fim. */
        void onProcessDied(boolean wasForeground);
    }

    final MainActivity activity;
    final Listener listener;
    final Handler main =
            new Handler(Looper.getMainLooper());
    final Messenger replyMessenger =
            new Messenger(new Handler(Looper.getMainLooper()) {
                @Override public void handleMessage(
                        Message message) {
                    handleEvent(message);
                }
            });

    Messenger service;
    IBinder serviceBinder;
    boolean bound;
    boolean binding;
    Bundle pendingLaunch;
    String token;
    /** Token da sessao viva durante a troca: se a nova
     *  falhar na preparacao, os eventos voltam a ser
     *  dela sem desbindar. */
    String keptToken;
    boolean launching;
    boolean running;
    boolean foreground;
    int stackSize;
    String topActivity = "";
    long startedAtMs;
    long startupMs;
    int pid;
    /** Fim tratado já recebido: morte do binder depois
     *  disso é o desbind/processo vazio, não queda. */
    boolean endReceived;
    /** Pedidos de inspecao/acao MCP aguardando resposta
     *  do :preview, por requestId. */
    final Map<String, PendingRequest> pendingRequests =
            new ConcurrentHashMap<String, PendingRequest>();
    final AtomicLong requestSeq = new AtomicLong();

    static final class PendingRequest {
        final CountDownLatch done = new CountDownLatch(1);
        volatile JSONObject result;
    }
    boolean deathReported;
    /** Parada pedida pela IDE aguardando confirmacao:
     *  processo que morre durante esse teardown e
     *  fechamento manual, nao queda. */
    boolean stopRequested;
    String stopReason;
    /** Sinal de preparacao do guest ja recebido neste
     *  launch (log/progresso/iniciado): separa falha de
     *  conexao (retry automatico) de crash do guest. */
    boolean signalReceived;
    int connectRetries;
    /** Retry agendado: o segundo aviso da mesma morte
     *  (linkToDeath + onServiceDisconnected) nao reporta
     *  fim por cima dele. */
    boolean connectRetryPending;
    Bundle lastLaunchConfig;
    final Runnable connectRetry = new Runnable() {
        @Override public void run() {
            if (!launching || endReceived
                    || lastLaunchConfig == null) {
                return;
            }
            launchInternal(lastLaunchConfig);
        }
    };
    final Runnable launchWatchdog = new Runnable() {
        @Override public void run() {
            if (!launching || endReceived) return;
            // Silencio total na fase de conexao (bind ou
            // abertura da tela bloqueada): um retry
            // automatico antes de declarar falha.
            if (!signalReceived
                    && maybeRetryConnection()) {
                return;
            }
            // Bind/LAUNCH sem nenhum sinal da tela do
            // preview: abertura bloqueada pelo sistema ou
            // processo travado. Falha declarada com botão
            // de tentar embutido, nunca espera infinita.
            // Na troca, a sessao anterior segue viva la:
            // nao desbinda nem declara fim dela.
            launching = false;
            if (running && keptToken != null) {
                token = keptToken;
                listener.onLaunchFailedKept(
                        "preview isolado nao respondeu ao"
                                + " launch da nova versao",
                        "preview isolado nao respondeu ao"
                                + " launch da nova versao"
                                + " (tela do :preview nao"
                                + " abriu)");
                return;
            }
            running = false;
            endReceived = true;
            unbindQuietly();
            listener.onFinished(
                    I18n.t("s_preview_connect_timeout"),
                    true);
        }
    };

    final IBinder.DeathRecipient deathRecipient =
            new IBinder.DeathRecipient() {
                @Override public void binderDied() {
                    main.post(new Runnable() {
                        @Override public void run() {
                            processDied();
                        }
                    });
                }
            };

    final ServiceConnection connection =
            new ServiceConnection() {
                @Override public void onServiceConnected(
                        ComponentName name, IBinder binder) {
                    service = new Messenger(binder);
                    serviceBinder = binder;
                    bound = true;
                    binding = false;
                    try {
                        binder.linkToDeath(deathRecipient, 0);
                    } catch (Throwable ignored) {}
                    if (pendingLaunch != null) {
                        Bundle launch = pendingLaunch;
                        pendingLaunch = null;
                        send(PreviewProtocol.MSG_LAUNCH,
                                launch);
                        armLaunchWatchdog();
                    } else {
                        send(PreviewProtocol
                                .MSG_QUERY_STATUS, null);
                    }
                }

                @Override public void onServiceDisconnected(
                        ComponentName name) {
                    // Processo :preview morreu (ou foi morto
                    // pelo sistema): mesmo caminho do
                    // linkToDeath, dedupe em processDied.
                    processDied();
                }
            };

    final IsolatedPreviewEvents events =
            new IsolatedPreviewEvents(this);

    public IsolatedPreviewClient(MainActivity activity,
                                 Listener listener) {
        this.activity = activity;
        this.listener = listener;
    }

    public boolean isLaunching() { return launching; }
    public boolean isRunning() { return running; }
    public boolean isActive() { return launching || running; }
    public boolean isForeground() { return foreground; }
    public int stackSize() { return stackSize; }
    public String topActivity() { return topActivity; }
    public long startedAtMs() { return startedAtMs; }
    public long startupMs() { return startupMs; }
    public int pid() { return pid; }
    public String token() { return token; }

    /**
     * Lança (ou relança, substituindo a sessão) o guest no
     * :preview com a config completa. Bind sob demanda:
     * processo nasce aqui, morre sem derrubar a IDE.
     */
    public void launch(Bundle config) {
        connectRetries = 0;
        launchInternal(config);
    }

    void launchInternal(Bundle config) {
        connectRetryPending = false;
        lastLaunchConfig = config;
        signalReceived = false;
        keptToken = running ? token : null;
        token = config.getString(PreviewProtocol.KEY_TOKEN);
        launching = true;
        // Troca com sessao viva: a antiga segue rodando
        // durante build/preparacao da nova; status nao
        // finge parado nem zera a pilha dela. A troca so
        // acontece com a nova pronta (MSG_STARTED).
        if (!running) {
            foreground = false;
            stackSize = 0;
            topActivity = "";
        }
        endReceived = false;
        deathReported = false;
        stopRequested = false;
        stopReason = null;
        // Watchdog cobre bind + abertura da tela, nao so
        // depois do LAUNCH entregue: bind preso (processo
        // morto no meio, sistema segurando) nao deixa o
        // launch pendurado nem o botao morto.
        armLaunchWatchdog();
        if (service != null && bound) {
            send(PreviewProtocol.MSG_LAUNCH, config);
            armLaunchWatchdog();
            return;
        }
        pendingLaunch = config;
        if (!binding) {
            binding = true;
            Intent intent = new Intent(activity,
                    PreviewService.class);
            boolean ok = false;
            try {
                // BIND_IMPORTANT: :preview com a importancia
                // da IDE enquanto ligado; processo recem-
                // nascido nao e o primeiro a cair sob
                // pressao de memoria (HyperOS) no startup.
                ok = activity.bindService(intent, connection,
                        Context.BIND_AUTO_CREATE
                                | Context.BIND_IMPORTANT);
            } catch (Throwable e) {
                listener.onLog("Bind no preview isolado"
                        + " falhou: " + e);
            }
            if (!ok) {
                binding = false;
                pendingLaunch = null;
                if (maybeRetryConnection()) return;
                launching = false;
                endReceived = true;
                main.removeCallbacks(launchWatchdog);
                listener.onFinished(
                        I18n.t("s_preview_connect_failed"),
                        true);
            }
        }
    }

    public void stop(String reason) {
        stopRequested = true;
        stopReason = reason;
        main.removeCallbacks(connectRetry);
        main.removeCallbacks(launchWatchdog);
        connectRetryPending = false;
        lastLaunchConfig = null;
        if (!isActive() && service == null) return;
        Bundle bundle = new Bundle();
        bundle.putString(PreviewProtocol.KEY_TOKEN, token);
        bundle.putString(PreviewProtocol.KEY_REASON, reason);
        if (pendingLaunch != null) {
            // Ainda conectando: cancela o launch pendente e
            // desbinda; nada chegou a rodar.
            pendingLaunch = null;
            launching = false;
            running = false;
            endReceived = true;
            unbindQuietly();
            listener.onFinished(reason, false);
            return;
        }
        if (service == null && !running) {
            // Entre tentativas de conexao: nada do outro
            // lado pra confirmar, fim local imediato.
            launching = false;
            endReceived = true;
            unbindQuietly();
            listener.onFinished(reason, false);
            return;
        }
        send(PreviewProtocol.MSG_STOP, bundle);
        final String stopToken = token;
        // Sem resposta (processo travado), o watchdog de
        // launch não cobre parada: força o fim local em
        // 8s e desbinda — guest órfão morre pela morte do
        // cliente no lado :preview quando o binder cair.
        main.postDelayed(new Runnable() {
            @Override public void run() {
                if (!endReceived && !running && !launching) {
                    return;
                }
                if (endReceived) return;
                launching = false;
                running = false;
                endReceived = true;
                unbindQuietly();
                listener.onFinished(
                        "parada do preview isolado sem"
                                + " confirmacao (processo"
                                + " nao respondeu)", false);
            }
        }, 8000);
    }

    public void back() {
        send(PreviewProtocol.MSG_BACK, null);
    }

    public void simulateCrash() {
        send(PreviewProtocol.MSG_SIMULATE_CRASH, null);
    }

    public void queryStatus() {
        send(PreviewProtocol.MSG_QUERY_STATUS, null);
    }

    /** Trava de internet ao vivo no :preview. */
    public void setNetworkAllowed(boolean allowed) {
        Bundle bundle = new Bundle();
        bundle.putBoolean(PreviewProtocol.KEY_NETWORK, allowed);
        send(PreviewProtocol.MSG_SET_NETWORK, bundle);
    }

    /**
     * Inspecao/busca/acao MCP no :preview: envia payload
     * JSON e espera a resposta correlacionada (timeout
     * nomeado, nunca espera infinita). Chamado fora da
     * thread principal (worker MCP); na principal recusa
     * pra nao travar a tela.
     */
    public JSONObject requestPreview(int what,
                                     JSONObject payload) {
        JSONObject out = new JSONObject();
        try {
            if (Looper.myLooper() == Looper.getMainLooper()) {
                out.put("ok", false);
                out.put("error", "preview request cannot"
                        + " block the IDE main thread");
                return out;
            }
            if (!isActive() || service == null || !bound) {
                out.put("ok", false);
                out.put("error", "preview not running:"
                        + " start it with preview_run first");
                return out;
            }
            String requestId = "inspect-"
                    + requestSeq.incrementAndGet();
            PendingRequest pending = new PendingRequest();
            pendingRequests.put(requestId, pending);
            Bundle bundle = new Bundle();
            bundle.putString(PreviewProtocol.KEY_REQUEST_ID,
                    requestId);
            bundle.putString(PreviewProtocol.KEY_PAYLOAD,
                    payload == null ? "{}"
                            : payload.toString());
            send(what, bundle);
            boolean answered = pending.done.await(
                    10, TimeUnit.SECONDS);
            pendingRequests.remove(requestId);
            if (!answered || pending.result == null) {
                out.put("ok", false);
                out.put("error", "isolated preview did not"
                        + " answer the inspect/action request"
                        + " within 10s (guest main thread"
                        + " busy or process died)");
                return out;
            }
            return pending.result;
        } catch (Throwable e) {
            try {
                out.put("ok", false);
                out.put("error", "preview request failed: "
                        + e.getClass().getName() + ": "
                        + e.getMessage());
            } catch (Throwable ignored) {}
            return out;
        }
    }

    /** Abrir: traz a task do :preview pra frente. */
    public void bringToFront() {
        if (!isActive()) return;
        try {
            Intent intent = new Intent(activity,
                    PreviewActivity.class);
            intent.putExtra(PreviewProtocol.EXTRA_TOKEN,
                    token);
            intent.putExtra(
                    PreviewProtocol.EXTRA_BRING_FRONT, true);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                    | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            activity.startActivity(intent);
        } catch (Throwable e) {
            listener.onLog("Nao foi possivel abrir o preview"
                    + " isolado: " + e);
        }
    }

    /** Minimizar: traz a IDE pra frente, guest segue. */
    public void bringIdeToFront() {
        try {
            Intent intent = new Intent(activity,
                    MainActivity.class);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                    | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            activity.startActivity(intent);
        } catch (Throwable ignored) {}
    }

    /** Um retry automatico da fase de conexao: desbinda,
     *  limpa estado velho e relanca a mesma config. True
     *  se assumiu (quem chamou nao declara fim). */
    boolean maybeRetryConnection() {
        if (!PreviewConnectPolicy.shouldRetry(
                connectRetries, signalReceived,
                running && keptToken != null,
                lastLaunchConfig != null)) {
            return false;
        }
        connectRetries++;
        connectRetryPending = true;
        listener.onLog(
                I18n.t("s_preview_connect_retry"));
        unbindQuietly();
        pendingLaunch = null;
        launching = true;
        endReceived = false;
        deathReported = false;
        main.removeCallbacks(launchWatchdog);
        main.removeCallbacks(connectRetry);
        main.postDelayed(connectRetry, 800);
        return true;
    }

    void armLaunchWatchdog() {
        main.removeCallbacks(launchWatchdog);
        main.postDelayed(launchWatchdog,
                PreviewConnectPolicy
                        .LAUNCH_INACTIVITY_MS);
    }

    void send(int what, Bundle bundle) {
        Messenger target = service;
        if (target == null) return;
        Message message = PreviewProtocol.message(what,
                bundle);
        message.replyTo = replyMessenger;
        try {
            target.send(message);
        } catch (RemoteException e) {
            processDied();
        } catch (Throwable ignored) {}
    }

    void handleEvent(Message message) {
        events.handleEvent(message);
    }

    void processDied() {
        events.processDied();
    }

    void unbindQuietly() {
        events.unbindQuietly();
    }
}
