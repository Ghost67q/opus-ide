package com.opus.ide.core;

import android.app.Service;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;

import com.opus.engine.Prefs;
import com.opus.engine.preview.PreviewInspector;
import com.opus.ui.core.I18n;
import com.opus.engine.sandbox.PreviewProtocol;
import com.opus.engine.sandbox.SandboxRunner;

import org.json.JSONObject;

/**
 * Porta IPC do processo :preview (Messenger, sem AIDL).
 * A IDE faz bind aqui; o binder vivo é o sinal de vida do
 * processo do guest — morte por sinal/System.exit/OOM
 * derruba este processo e a IDE detecta por linkToDeath /
 * onServiceDisconnected, com a IDE aberta no projeto.
 *
 * LAUNCH guarda a config como pendente (token explícito) e
 * abre a PreviewActivity, que consome o token e roda o
 * guest. STOP/BACK/SIMULATE_CRASH/QUERY_STATUS vão pra
 * sessão atual. Nenhum branch por app: o guest é quem a
 * config disser.
 */
public class PreviewService extends Service {

    private final Handler main =
            new Handler(Looper.getMainLooper());

    private final Messenger messenger =
            new Messenger(new Handler(Looper.getMainLooper()) {
                @Override public void handleMessage(
                        Message message) {
                    handle(message);
                }
            });

    @Override
    public IBinder onBind(Intent intent) {
        return messenger.getBinder();
    }

    @Override
    public boolean onUnbind(Intent intent) {
        // Rebind da mesma IDE (nova sessão) reutiliza o
        // serviço; sessão rodando não para por unbind —
        // quem encerra guest órfão é a morte do cliente
        // (DeathRecipient na PreviewSession) ou STOP.
        return true;
    }

    private void handle(Message message) {
        if (message.replyTo != null) {
            PreviewSession.setClient(message.replyTo);
        }
        Bundle data = message.getData();
        switch (message.what) {
            case PreviewProtocol.MSG_LAUNCH:
                launch(data);
                break;
            case PreviewProtocol.MSG_STOP:
                stop(data);
                break;
            case PreviewProtocol.MSG_BACK:
                back();
                break;
            case PreviewProtocol.MSG_SIMULATE_CRASH:
                simulateCrash();
                break;
            case PreviewProtocol.MSG_QUERY_STATUS:
                PreviewSession.sendStatus();
                break;
            case PreviewProtocol.MSG_INSPECT:
                inspect(data, PreviewProtocol.MSG_INSPECT_RESULT);
                break;
            case PreviewProtocol.MSG_FIND:
                inspect(data, PreviewProtocol.MSG_FIND_RESULT);
                break;
            case PreviewProtocol.MSG_ACTION:
                inspect(data, PreviewProtocol.MSG_ACTION_RESULT);
                break;
            case PreviewProtocol.MSG_SET_NETWORK:
                setNetwork(data);
                break;
            default:
                PreviewSession.sendStatus();
                break;
        }
    }

    private void launch(Bundle config) {
        if (config == null) {
            failLaunch("launch sem config", null);
            return;
        }
        String token = config.getString(
                PreviewProtocol.KEY_TOKEN);
        if (token == null || token.isEmpty()) {
            failLaunch("launch sem token de sessao", null);
            return;
        }
        // Pendente antes de abrir a tela: a Activity só
        // lança guest consumindo este token (anti-loop).
        PreviewSession.pendingConfig = new Bundle(config);
        PreviewSession.pendingToken = token;
        PreviewSession.launching = true;
        String language = config.getString(
                PreviewProtocol.KEY_LANGUAGE);
        I18n.load(this, language == null
                || language.isEmpty()
                ? Prefs.language(this) : language);
        PreviewSession.sendStatus();
        if (!openPreviewScreen(token)) {
            PreviewSession.pendingConfig = null;
            PreviewSession.pendingToken = null;
            PreviewSession.launching = false;
            failLaunch(I18n.t(
                    "s_preview_connect_failed"), token);
            return;
        }
        // startActivity de servico em segundo plano pode
        // ser segurado pelo sistema sem excecao (IDE fora
        // da frente no fim de um build longo): se a tela
        // nao consumir o token, tenta abrir de novo com
        // a etapa nomeada, em vez de pendurar o launch.
        scheduleScreenOpenRetry(token, 2500);
        scheduleScreenOpenRetry(token, 7000);
    }

    private boolean openPreviewScreen(String token) {
        Intent intent = new Intent(this,
                PreviewActivity.class);
        intent.putExtra(PreviewProtocol.EXTRA_TOKEN, token);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(intent);
            return true;
        } catch (Throwable e) {
            return false;
        }
    }

    private void scheduleScreenOpenRetry(
            final String token, long delayMs) {
        main.postDelayed(new Runnable() {
            @Override public void run() {
                if (!token.equals(
                        PreviewSession.pendingToken)) {
                    return;
                }
                Bundle bundle = new Bundle();
                bundle.putString(
                        PreviewProtocol.KEY_TOKEN, token);
                bundle.putString(PreviewProtocol.KEY_STEP,
                        I18n.t(
                                "s_preview_opening_screen"));
                bundle.putFloat(
                        PreviewProtocol.KEY_FRACTION, 0.08f);
                bundle.putBoolean(
                        PreviewProtocol.KEY_CONNECT_STAGE,
                        true);
                PreviewSession.send(
                        PreviewProtocol.MSG_PROGRESS, bundle);
                openPreviewScreen(token);
            }
        }, delayMs);
    }

    private void failLaunch(String reason, String token) {
        Bundle bundle = new Bundle();
        // Token explicito: sem ele o cliente aceita a
        // falha mesmo sendo de launch ja substituido.
        if (token != null) {
            bundle.putString(
                    PreviewProtocol.KEY_TOKEN, token);
        }
        bundle.putString(PreviewProtocol.KEY_REASON, reason);
        bundle.putBoolean(PreviewProtocol.KEY_FAILED, true);
        PreviewSession.send(
                PreviewProtocol.MSG_FINISHED, bundle);
    }

    private void stop(Bundle data) {
        String reason = data == null ? null
                : data.getString(PreviewProtocol.KEY_REASON);
        if (reason == null || reason.isEmpty()) {
            reason = "parada pedida na IDE"
                    + " (stop/troca de projeto/relançamento)";
        }
        if (PreviewSession.pendingToken != null
                && !PreviewSession.running) {
            // Launch ainda nao consumido pela tela: cancela
            // o pendente pra Activity nao subir guest orfao
            // depois do STOP (corrida bind->tela).
            String pendingToken = PreviewSession.pendingToken;
            PreviewSession.pendingToken = null;
            PreviewSession.pendingConfig = null;
            PreviewSession.launching = false;
            Bundle bundle = new Bundle();
            bundle.putString(PreviewProtocol.KEY_TOKEN,
                    pendingToken);
            bundle.putString(PreviewProtocol.KEY_REASON,
                    reason);
            PreviewSession.send(
                    PreviewProtocol.MSG_FINISHED, bundle);
            return;
        }
        if (PreviewSession.pendingToken != null) {
            // STOP com sessao viva e launch novo pendente:
            // parar e parar tudo, nao so cancelar a nova
            // versao deixando a antiga orfa da IDE.
            PreviewSession.pendingToken = null;
            PreviewSession.pendingConfig = null;
        }
        PreviewActivity activity = PreviewSession.activity();
        if (activity != null) {
            activity.stopSession(reason, true);
            return;
        }
        if (PreviewSession.runner != null
                && (PreviewSession.running
                        || PreviewSession.launching)) {
            try {
                PreviewSession.runner
                        .stopManualWithReason(reason);
            } catch (Throwable ignored) {}
            PreviewSession.running = false;
            PreviewSession.launching = false;
            Bundle bundle = new Bundle();
            bundle.putString(PreviewProtocol.KEY_REASON,
                    reason);
            PreviewSession.send(
                    PreviewProtocol.MSG_FINISHED, bundle);
            return;
        }
        // Nada rodando: confirma o fim pra IDE desbindar
        // sem esperar timeout.
        PreviewSession.launching = false;
        PreviewSession.running = false;
        Bundle bundle = new Bundle();
        bundle.putString(PreviewProtocol.KEY_REASON,
                "preview ja estava parado");
        PreviewSession.send(
                PreviewProtocol.MSG_FINISHED, bundle);
    }

    private void back() {
        PreviewActivity activity = PreviewSession.activity();
        if (activity != null) {
            activity.handleBackFromIde();
        } else {
            PreviewSession.sendStatus();
        }
    }

    /** Internet ao vivo pedida pela IDE (MCP/painel). */
    private void setNetwork(Bundle data) {
        SandboxRunner runner = PreviewSession.runner;
        if (runner == null || data == null) return;
        runner.setNetworkAllowedLive(data.getBoolean(
                PreviewProtocol.KEY_NETWORK, true));
    }

    /**
     * Inspecao/busca/acao MCP: delega pra classe propria
     * (PreviewInspector) sobre a sessao viva. Sem sessao ou
     * com excecao, responde erro nomeado correlacionado —
     * nunca derruba o :preview nem a IDE.
     */
    private void inspect(Bundle data, int resultWhat) {
        String requestId = data == null ? null
                : data.getString(
                        PreviewProtocol.KEY_REQUEST_ID);
        String payload = data == null ? null
                : data.getString(PreviewProtocol.KEY_PAYLOAD);
        JSONObject result;
        try {
            SandboxRunner runner = PreviewSession.runner;
            JSONObject request = payload == null
                    || payload.isEmpty() ? new JSONObject()
                    : new JSONObject(payload);
            if (runner == null || !PreviewSession.running) {
                result = new JSONObject();
                result.put("ok", false);
                result.put("error", "preview not running:"
                        + " start it with preview_run first");
            } else {
                PreviewInspector inspector =
                        new PreviewInspector(runner);
                if (resultWhat
                        == PreviewProtocol.MSG_INSPECT_RESULT) {
                    result = inspector.inspect(request);
                } else if (resultWhat
                        == PreviewProtocol.MSG_FIND_RESULT) {
                    result = inspector.find(request);
                } else {
                    result = inspector.action(request);
                }
            }
        } catch (Throwable e) {
            result = new JSONObject();
            try {
                result.put("ok", false);
                result.put("error", "preview inspect failed: "
                        + e.getClass().getName() + ": "
                        + e.getMessage());
            } catch (Throwable ignored) {}
        }
        Bundle bundle = new Bundle();
        bundle.putString(PreviewProtocol.KEY_REQUEST_ID,
                requestId);
        bundle.putString(PreviewProtocol.KEY_PAYLOAD,
                result.toString());
        PreviewSession.send(resultWhat, bundle);
    }

    private void simulateCrash() {
        PreviewActivity activity = PreviewSession.activity();
        if (activity != null) {
            activity.simulateCrash();
        } else if (PreviewSession.runner != null
                && PreviewSession.running) {
            PreviewSession.runner.simulateProcessCrash();
        } else {
            PreviewSession.sendStatus();
        }
    }
}
