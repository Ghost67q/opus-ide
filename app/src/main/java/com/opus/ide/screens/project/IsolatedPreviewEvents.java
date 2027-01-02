package com.opus.ide.screens.project;

import android.os.Bundle;
import android.os.Message;
import com.opus.engine.sandbox.PreviewProtocol;
import org.json.JSONObject;
import java.util.Map;

/**
 * Eventos do :preview no cliente IPC: fim/crash/morte do
 * processo, status, respostas de inspect/find/action e
 * desbind. Estado do cliente vive no IsolatedPreviewClient.
 */
final class IsolatedPreviewEvents {

    private final IsolatedPreviewClient owner;

    IsolatedPreviewEvents(IsolatedPreviewClient owner) {
        this.owner = owner;
    }

    void handleEvent(Message message) {
        Bundle data = message.getData();
        if (data == null) data = new Bundle();
        if (message.what
                == PreviewProtocol.MSG_INSPECT_RESULT
                || message.what
                        == PreviewProtocol.MSG_FIND_RESULT
                || message.what
                        == PreviewProtocol.MSG_ACTION_RESULT) {
            String requestId = data.getString(
                    PreviewProtocol.KEY_REQUEST_ID);
            IsolatedPreviewClient.PendingRequest pending = requestId == null ? null
                    : owner.pendingRequests.remove(requestId);
            if (pending != null) {
                String payload = data.getString(
                        PreviewProtocol.KEY_PAYLOAD);
                try {
                    pending.result = payload == null
                            ? new JSONObject()
                            : new JSONObject(payload);
                } catch (Throwable e) {
                    JSONObject fallback = new JSONObject();
                    try {
                        fallback.put("ok", false);
                        fallback.put("error",
                                "invalid inspect payload"
                                + " from :preview");
                    } catch (Throwable ignored) {}
                    pending.result = fallback;
                }
                pending.done.countDown();
            }
            return;
        }
        String eventToken = data.getString(
                PreviewProtocol.KEY_TOKEN);
        if (owner.token != null && eventToken != null
                && !owner.token.equals(eventToken)
                && message.what
                        != PreviewProtocol.MSG_STATUS) {
            // Evento de sessão substituída: não mistura
            // com a atual.
            return;
        }
        switch (message.what) {
            case PreviewProtocol.MSG_LOG: {
                // Sinal de vida da preparacao: rearma a
                // janela de silencio em vez de desarmar o
                // watchdog pra sempre no primeiro log.
                owner.signalReceived = true;
                if (owner.launching) {
                    owner.armLaunchWatchdog();
                }
                String line = data.getString(
                        PreviewProtocol.KEY_LINE);
                if (line != null) owner.listener.onLog(line);
                break;
            }
            case PreviewProtocol.MSG_PROGRESS: {
                if (!data.getBoolean(
                        PreviewProtocol.KEY_CONNECT_STAGE)) {
                    owner.signalReceived = true;
                }
                if (owner.launching) {
                    owner.armLaunchWatchdog();
                }
                owner.listener.onProgress(
                        data.getString(
                                PreviewProtocol.KEY_STEP),
                        data.getFloat(
                                PreviewProtocol.KEY_FRACTION));
                break;
            }
            case PreviewProtocol.MSG_STARTED:
                owner.signalReceived = true;
                owner.main.removeCallbacks(owner.launchWatchdog);
                applyStatus(data);
                owner.launching = false;
                owner.running = true;
                owner.listener.onStarted();
                break;
            case PreviewProtocol.MSG_NETWORK_CHANGED: {
                // Toggle Internet do painel no :preview:
                // a trava ja valeu ao vivo la; aqui so
                // persiste a preferencia do projeto.
                String key = data.getString(
                        PreviewProtocol.KEY_PROJECT_KEY);
                if (key != null && !key.isEmpty()
                        && owner.activity != null) {
                    new com.opus.engine.sandbox
                            .SandboxPermissions(
                                    owner.activity, key)
                            .setNetworkAllowed(data
                                    .getBoolean(
                                            PreviewProtocol
                                                    .KEY_NETWORK));
                }
                break;
            }
            case PreviewProtocol.MSG_RESOURCE_GRANTED: {
                // Consentimento dado no dialog do
                // :preview: persiste so os granted, sem
                // sobrescrever enabled/simulated mexidos
                // na IDE depois do launch.
                String key = data.getString(
                        PreviewProtocol.KEY_PROJECT_KEY);
                String resources = data.getString(
                        PreviewProtocol.KEY_RESOURCES);
                if (key != null && !key.isEmpty()
                        && resources != null
                        && owner.activity != null) {
                    new com.opus.engine.sandbox
                            .SandboxPermissions(
                                    owner.activity, key)
                            .applyResourceGrantedSnapshot(
                                    resources);
                }
                break;
            }
            case PreviewProtocol.MSG_STACK_CHANGED:
                applyStatus(data);
                owner.listener.onStackChanged();
                break;
            case PreviewProtocol.MSG_STATUS:
                applyStatus(data);
                owner.listener.onStackChanged();
                break;
            case PreviewProtocol.MSG_FINISHED: {
                owner.main.removeCallbacks(owner.launchWatchdog);
                String reason = data.getString(
                        PreviewProtocol.KEY_REASON);
                boolean failed = data.getBoolean(
                        PreviewProtocol.KEY_FAILED);
                owner.launching = false;
                owner.running = false;
                owner.foreground = false;
                owner.endReceived = true;
                unbindQuietly();
                owner.listener.onFinished(
                        reason == null
                                ? "sessao encerrada" : reason,
                        failed);
                break;
            }
            case PreviewProtocol.MSG_LAUNCH_FAILED_KEPT: {
                // Preparacao da nova falhou; sessao
                // anterior continua no :preview. Volta o
                // token dela: eventos seguintes sao dela.
                owner.main.removeCallbacks(owner.launchWatchdog);
                applyStatus(data);
                owner.launching = false;
                owner.running = true;
                owner.endReceived = false;
                String restoredToken = data.getString(
                        PreviewProtocol.KEY_KEPT_TOKEN);
                if (restoredToken != null) {
                    owner.token = restoredToken;
                } else if (owner.keptToken != null) {
                    owner.token = owner.keptToken;
                }
                String keptReason = data.getString(
                        PreviewProtocol.KEY_REASON);
                String keptDetail = data.getString(
                        PreviewProtocol.KEY_DETAIL);
                owner.listener.onLaunchFailedKept(
                        keptReason == null
                                ? "falha ao preparar a nova"
                                        + " versao do preview"
                                : keptReason,
                        keptDetail == null
                                ? keptReason : keptDetail);
                break;
            }
            case PreviewProtocol.MSG_CRASH: {
                owner.main.removeCallbacks(owner.launchWatchdog);
                String detail = data.getString(
                        PreviewProtocol.KEY_DETAIL);
                owner.launching = false;
                owner.running = false;
                owner.foreground = false;
                owner.endReceived = true;
                unbindQuietly();
                owner.listener.onCrash(detail == null
                        ? "crash do app no preview" : detail);
                break;
            }
            default:
                break;
        }
    }

    void applyStatus(Bundle data) {
        if (data.containsKey(PreviewProtocol.KEY_RUNNING)) {
            owner.running = data.getBoolean(
                    PreviewProtocol.KEY_RUNNING);
        }
        if (data.containsKey(PreviewProtocol.KEY_LAUNCHING)) {
            owner.launching = data.getBoolean(
                    PreviewProtocol.KEY_LAUNCHING);
        }
        owner.foreground = data.getBoolean(
                PreviewProtocol.KEY_FOREGROUND, owner.foreground);
        owner.stackSize = data.getInt(
                PreviewProtocol.KEY_STACK_SIZE, owner.stackSize);
        String top = data.getString(
                PreviewProtocol.KEY_TOP_ACTIVITY);
        if (top != null) owner.topActivity = top;
        owner.startedAtMs = data.getLong(
                PreviewProtocol.KEY_STARTED_AT, owner.startedAtMs);
        owner.startupMs = data.getLong(
                PreviewProtocol.KEY_STARTUP_MS, owner.startupMs);
        owner.pid = data.getInt(PreviewProtocol.KEY_PID, owner.pid);
    }

    void processDied() {
        if (owner.connectRetryPending) return;
        if (owner.endReceived || owner.deathReported) {
            unbindQuietly();
            return;
        }
        if (!owner.launching && !owner.running && owner.pendingLaunch == null) {
            unbindQuietly();
            return;
        }
        // Morte antes de qualquer sinal do guest e falha
        // de conexao (processo morto no startup), nao
        // crash do app: um retry automatico. Com sinal
        // recebido, e morte real e reporta como sempre.
        if (owner.launching && !owner.signalReceived
                && owner.maybeRetryConnection()) {
            return;
        }
        if (owner.stopRequested) {
            // Morte durante a parada pedida: fim manual
            // confirmado pela morte do processo, sem
            // card/dialogo de caixa-preta.
            owner.main.removeCallbacks(
                    owner.launchWatchdog);
            owner.launching = false;
            owner.running = false;
            owner.foreground = false;
            owner.pendingLaunch = null;
            owner.endReceived = true;
            unbindQuietly();
            owner.listener.onFinished(
                    owner.stopReason == null
                            ? "sessao encerrada"
                            : owner.stopReason, false);
            return;
        }
        owner.deathReported = true;
        owner.main.removeCallbacks(owner.launchWatchdog);
        boolean wasForeground = owner.foreground;
        owner.launching = false;
        owner.running = false;
        owner.foreground = false;
        owner.pendingLaunch = null;
        unbindQuietly();
        owner.listener.onProcessDied(wasForeground);
    }

    /** Resposta que nunca vem (morte/fim) nao deixa o
     *  worker MCP esperando o timeout inteiro. */
    void failPendingRequests(String reason) {
        for (Map.Entry<String, IsolatedPreviewClient.PendingRequest> entry
                : owner.pendingRequests.entrySet()) {
            IsolatedPreviewClient.PendingRequest pending =
                    owner.pendingRequests.remove(entry.getKey());
            if (pending == null) continue;
            JSONObject out = new JSONObject();
            try {
                out.put("ok", false);
                out.put("error", reason);
            } catch (Throwable ignored) {}
            pending.result = out;
            pending.done.countDown();
        }
    }

    void unbindQuietly() {
        failPendingRequests("isolated preview session"
                + " ended before answering");
        if (owner.serviceBinder != null) {
            try {
                owner.serviceBinder.unlinkToDeath(
                        owner.deathRecipient, 0);
            } catch (Throwable ignored) {}
        }
        if (owner.bound || owner.binding) {
            try {
                owner.activity.unbindService(owner.connection);
            } catch (Throwable ignored) {}
        }
        owner.bound = false;
        owner.binding = false;
        owner.service = null;
        owner.serviceBinder = null;
    }
}
