package com.opus.engine.mcp;

import cloudfare.url.CloudflareTunnel;
import cloudfare.url.TunnelException;
import cloudfare.url.TunnelListener;
import cloudfare.url.TunnelOptions;
import cloudfare.url.TunnelState;

/**
 * Acesso público pelo Cloudflare, com a biblioteca cloudfare-java-url
 * (Java puro, sem binário externo). Não precisa de conta.
 *
 * A sessão exportada vive só em memória, enquanto a Opus
 * está aberta: ela serve pra reconectar na mesma URL numa
 * queda dentro da mesma sessão da IDE, e nunca é gravada em
 * disco. Fechar a IDE ou lançar um processo novo limpa a
 * sessão e a próxima abertura gera autenticação e URL novas
 * — reutilizar credencial de processo anterior é o que
 * causava unauthorized no edge. Quedas de conexão são
 * tratadas pela própria biblioteca (autoReconnect).
 */
public final class McpCloudflare implements McpPublicTunnel {

    private static final String SESSION_KEY = "cloudflareSession";
    private static final long RATE_LIMIT_MAX_WAIT_MS = 10L * 60L * 1000L;
    private static final long RETRY_MS = 15000L;

    private final McpManager manager;
    private final Object lock = new Object();
    private int generation;
    private int localPort;
    private Thread thread;
    private volatile CloudflareTunnel tunnel;
    private volatile String status = STOPPED;
    private volatile String url = "";
    private volatile String lastError = "";
    // Sessão só em memória (ver classe): nunca vai pro disco.
    private volatile String sessionMemory = "";

    McpCloudflare(McpManager manager) {
        this.manager = manager;
        // Processo novo: apaga a sessão que versões anteriores
        // persistiam no state.json (e no .bak na próxima
        // gravação), pra ela nunca ser restaurada.
        synchronized (manager.state) {
            if (manager.state.data.has(SESSION_KEY)) {
                manager.state.data.remove(SESSION_KEY);
                manager.state.save();
                // 2a gravacao: o .bak da 1a ainda era a copia
                // com a sessao; agora o .bak tambem fica limpo.
                manager.state.save();
            }
        }
    }

    /** Fechar a IDE: esquece a sessão; próxima abertura gera URL nova. */
    void clearSession() {
        sessionMemory = "";
        url = "";
    }

    @Override public String status() { return status; }

    @Override public String url() { return url; }

    @Override public String lastError() { return lastError; }

    @Override
    public boolean healthy() {
        CloudflareTunnel current = tunnel;
        if (current != null) {
            TunnelState state = current.state();
            return state != TunnelState.CLOSED
                    && state != TunnelState.FAILED;
        }
        Thread currentThread = thread;
        return currentThread != null && currentThread.isAlive();
    }

    @Override
    public void start(int port) {
        synchronized (lock) {
            if (localPort == port && healthy()) return;
            stopLocked();
            localPort = port;
            final int gen = generation;
            url = "";
            lastError = "";
            status = CONNECTING;
            thread = new Thread(new Runnable() {
                @Override public void run() { loop(gen, port); }
            }, "opus-mcp-cloudflare");
            thread.setDaemon(true);
            thread.start();
        }
        manager.notifyChanged();
    }

    @Override
    public void stopNow() {
        synchronized (lock) {
            stopLocked();
        }
        url = "";
        lastError = "";
        status = STOPPED;
        manager.notifyChanged();
    }

    /** Chamar com o lock preso. Invalida o laço e fecha o túnel em segundo plano. */
    private void stopLocked() {
        generation++;
        final CloudflareTunnel current = tunnel;
        tunnel = null;
        if (current != null) {
            // close() faz o unregister no edge e pode demorar: fora da thread chamadora.
            Thread closer = new Thread(new Runnable() {
                @Override public void run() { current.close(); }
            }, "opus-mcp-cloudflare-close");
            closer.setDaemon(true);
            closer.start();
        }
        if (thread != null) {
            thread.interrupt();
            thread = null;
        }
    }

    private boolean isCurrent(int gen) {
        synchronized (lock) {
            return gen == generation;
        }
    }

    private void setState(String newStatus, String newUrl, String error) {
        status = newStatus;
        url = newUrl;
        lastError = error;
        manager.notifyChanged();
    }

    /** Abre o túnel; se falhar, espera e tenta de novo até ser parado. */
    private void loop(int gen, int port) {
        while (isCurrent(gen)) {
            try {
                CloudflareTunnel opened = CloudflareTunnel.open(port, options(gen));
                if (!isCurrent(gen)) {
                    opened.close();
                    return;
                }
                tunnel = opened;
                sessionMemory = opened.exportSession();
                setState(CONNECTED, opened.publicUrl(), "");
                // A biblioteca reconecta sozinha nas quedas, mas
                // se ela fechar/falhar de vez (CLOSED/FAILED)
                // ninguem reabria: status ficava CONNECTED com
                // URL defasada e nada respondia. Supervisiona e
                // reabre com a sessao em memoria (mesma URL).
                while (isCurrent(gen)) {
                    TunnelState state = opened.state();
                    if (state == TunnelState.CLOSED
                            || state == TunnelState.FAILED) {
                        break;
                    }
                    sleepQuietly(5000);
                }
                if (!isCurrent(gen)) return;
                tunnel = null;
                try { opened.close(); } catch (Throwable ignored) {}
                setState(RECONNECTING, url,
                        "tunel Cloudflare encerrou; reabrindo");
                sleepQuietly(RETRY_MS);
            } catch (TunnelException e) {
                if (!isCurrent(gen)) return;
                if (isStaleSession(e)) {
                    // Edge recusou a credencial (unauthorized):
                    // esquece a sessao e tenta de novo ja, com
                    // autenticacao nova e URL nova, em vez de
                    // insistir na credencial velha a cada retry.
                    sessionMemory = "";
                    setState(RECONNECTING, "",
                            "sessao Cloudflare recusada; gerando URL nova");
                    sleepQuietly(1000);
                    continue;
                }
                if (!e.isRetryable()) sessionMemory = "";
                setState(RECONNECTING, "", describe(e));
                sleepQuietly(e.getRetryAfterMs() > 0 ? e.getRetryAfterMs() : RETRY_MS);
            } catch (Throwable t) {
                if (!isCurrent(gen)) return;
                setState(RECONNECTING, "", describe(t));
                sleepQuietly(RETRY_MS);
            }
        }
    }

    private TunnelOptions options(final int gen) {
        TunnelOptions.Builder builder = TunnelOptions.builder()
                .localHost("127.0.0.1")
                .autoReconnect(true)
                .rateLimitMaxWaitMs(RATE_LIMIT_MAX_WAIT_MS)
                .listener(new TunnelListener.Adapter() {
                    @Override public void onState(TunnelState state, String publicUrl) {
                        if (!isCurrent(gen)) return;
                        if (state == TunnelState.CONNECTED) {
                            setState(CONNECTED, publicUrl == null ? url : publicUrl, "");
                        } else if (state == TunnelState.RECONNECTING
                                || state == TunnelState.CLOSED
                                || state == TunnelState.FAILED) {
                            // Nunca deixar CONNECTED defasado na UI.
                            setState(RECONNECTING, url, lastError);
                        }
                    }

                    @Override public void onDisconnected(TunnelException reason, long retryInMs) {
                        if (isCurrent(gen)) setState(RECONNECTING, url, describe(reason));
                    }

                    @Override public void onWaiting(long waitMs, TunnelException reason) {
                        if (isCurrent(gen)) {
                            setState(RECONNECTING, url,
                                    "aguardando " + (waitMs / 1000L) + "s: " + describe(reason));
                        }
                    }
                });
        String saved = sessionMemory;
        if (saved != null && !saved.isEmpty()) builder.session(saved);
        return builder.build();
    }

    /** Credencial recusada pelo edge: sessao velha nao serve mais. */
    private static boolean isStaleSession(TunnelException e) {
        if (e.getCode() == TunnelException.Code.EDGE_REJECTED) {
            return true;
        }
        String message = describe(e).toLowerCase(java.util.Locale.US);
        return message.contains("unauthorized")
                || message.contains("401")
                || message.contains("403");
    }

    private static String describe(Throwable t) {
        String message = t.getMessage();
        return message == null || message.trim().isEmpty()
                ? t.getClass().getSimpleName() : message;
    }

    private static void sleepQuietly(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }
}
