package com.opus.ide.core;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;
import com.opus.engine.sandbox.PreviewProtocol;
import com.opus.engine.sandbox.SandboxBlackBox;
import com.opus.engine.sandbox.SandboxManifest;
import com.opus.engine.sandbox.SandboxPermissions;
import com.opus.engine.sandbox.SandboxRunner;
import com.opus.engine.sandbox.SandboxStorage;
import com.opus.ui.components.Dialogs;
import com.opus.ui.core.I18n;
import com.opus.ui.core.I18n;
import com.opus.ui.core.UiText;
import java.io.File;
import java.util.ArrayList;

/**
 * Launch do guest no :preview: prepare fora da principal
 * com a sessao anterior viva, troca so com a nova pronta,
 * falha restaurando a antiga e listeners do runner
 * (decor/crash/intent externo). Estado na PreviewActivity.
 */
final class PreviewActivityLaunch {

    private final PreviewActivity owner;

    PreviewActivityLaunch(PreviewActivity owner) {
        this.owner = owner;
    }

    /**
     * Prepare pesado fora da thread principal neste
     * processo, progresso/log por IPC; launch do guest na
     * thread principal daqui, como no modo embutido.
     */
    void startLaunch(final Bundle config) {
        final String launchToken = owner.token;
        final SandboxRunner newRunner = new SandboxRunner();
        newRunner.setIsolatedProcess(true);
        if (owner.keptRunner != null) {
            // Troca: status/diagnostico/back seguem na
            // sessao viva ate a nova estar pronta.
            owner.preparingRunner = newRunner;
        } else {
            owner.runner = newRunner;
            PreviewSession.runner = newRunner;
        }
        // Estado de recursos/permissoes desta sessao:
        // nasce no prepare, o dialog de recurso le dele
        // (simulado x real) e devolve o consentimento.
        final SandboxPermissions[] sessionState =
                new SandboxPermissions[1];
        installListeners(newRunner, launchToken,
                sessionState);
        final String projectKey = config.getString(
                PreviewProtocol.KEY_PROJECT_KEY);
        final String projectDirPath = config.getString(
                PreviewProtocol.KEY_PROJECT_DIR);
        // Caixa-preta nasce neste processo, registrada com
        // label/pasta do projeto: espelho
        // <projeto>/.opus/preview-blackbox.log mantido.
        if (projectDirPath != null) {
            File projectDir = new File(projectDirPath);
            SandboxBlackBox.registerProjectLabel(projectKey,
                    projectDir.getName());
            SandboxBlackBox.registerProjectDir(projectKey,
                    projectDir);
        }
        // Sem linha explicativa daqui: pid/limites vao na
        // caixa-preta (INICIO + logHonesty do runner) e o
        // console da IDE fica com cache + rodando.
        PreviewSession.sendStatus();
        final Thread previousPrepare =
                PreviewSession.prepareThread;
        Thread thread = new Thread(new Runnable() {
            @Override public void run() {
                prepareAndLaunch(config, newRunner,
                        launchToken, previousPrepare,
                        sessionState);
            }
        }, "opus-preview-prepare");
        thread.setDaemon(true);
        PreviewSession.prepareThread = thread;
        thread.start();
    }

    void prepareAndLaunch(final Bundle config,
            final SandboxRunner launchRunner,
            final String launchToken, Thread previous,
            final SandboxPermissions[] sessionState) {
        // Preparação anterior cancelada ainda saindo: espera
        // ela terminar pra não extrair o mesmo pacote em
        // paralelo no mesmo storage.
        if (previous != null
                && previous != Thread.currentThread()
                && previous.isAlive()) {
            // Etapa nomeada antes da espera: sem sinal, o
            // watchdog da IDE declarava falha no meio da
            // espera legitima da preparacao anterior.
            Bundle waiting = new Bundle();
            waiting.putString(PreviewProtocol.KEY_TOKEN,
                    launchToken);
            waiting.putString(PreviewProtocol.KEY_STEP,
                    I18n.t("s_preview_waiting_prepare"));
            waiting.putFloat(
                    PreviewProtocol.KEY_FRACTION, 0.1f);
            PreviewSession.send(
                    PreviewProtocol.MSG_PROGRESS, waiting);
            owner.setPlaceholder(
                    I18n.t("s_preview_waiting_prepare"));
            try {
                previous.join(30000);
            } catch (Throwable ignored) {}
        }
        final SandboxRunner.Log log =
                new SandboxRunner.Log() {
                    @Override public void onLog(String line) {
                        if (launchToken.equals(
                                PreviewSession.activeToken)) {
                            PreviewSession.sendLog(line);
                        }
                    }
                };
        try {
            String apkPath = config.getString(
                    PreviewProtocol.KEY_APK);
            String manifestPath = config.getString(
                    PreviewProtocol.KEY_MANIFEST_FILE);
            String packageName = config.getString(
                    PreviewProtocol.KEY_PACKAGE_NAME);
            String projectKey = config.getString(
                    PreviewProtocol.KEY_PROJECT_KEY);
            SandboxManifest manifest = SandboxManifest.read(
                    new File(manifestPath), packageName);
            ArrayList<String> granted = config
                    .getStringArrayList(
                            PreviewProtocol.KEY_GRANTED);
            SandboxPermissions permissions =
                    new SandboxPermissions(granted,
                            config.getBoolean(
                                    PreviewProtocol
                                            .KEY_NETWORK),
                            config.getInt(
                                    PreviewProtocol
                                            .KEY_CACHE_LIMIT_MB),
                            config.getInt(
                                    PreviewProtocol
                                            .KEY_RAM_LIMIT_MB),
                            // Toggles do Ambiente virtual
                            // (bundle env*, contrato unico).
                            config.getBoolean(
                                    PreviewProtocol.KEY_SENSORS,
                                    true),
                            config.getBoolean(
                                    PreviewProtocol
                                            .KEY_VIBRATION,
                                    false),
                            config.getBoolean(
                                    PreviewProtocol.KEY_SOUND,
                                    true),
                            config.getBoolean(
                                    PreviewProtocol.KEY_VOLUME,
                                    true),
                            config.getBoolean(
                                    PreviewProtocol
                                            .KEY_ORIENTATION,
                                    true),
                            config.getBoolean(
                                    PreviewProtocol
                                            .KEY_CLIPBOARD,
                                    false),
                            config.getBoolean(
                                    PreviewProtocol
                                            .KEY_NOTIFICATIONS,
                                    false));
            // Estado de recursos do launch manda mais que
            // a migracao do construtor.
            String resourceState = config.getString(
                    PreviewProtocol.KEY_RESOURCES);
            if (resourceState != null) {
                permissions.applyResourceStateSnapshot(
                        resourceState);
            }
            sessionState[0] = permissions;
            final SandboxRunner kept = owner.keptRunner;
            final SandboxRunner.Prepared prepared =
                    launchRunner.prepare(owner,
                            new File(apkPath), manifest,
                            new SandboxStorage(owner,
                                    projectKey),
                            permissions, projectKey, log,
                            new SandboxRunner.Progress() {
                                @Override public void
                                        onProgress(String step,
                                                float fraction) {
                                    if (!launchToken.equals(
                                            PreviewSession
                                                    .activeToken)) {
                                        return;
                                    }
                                    Bundle bundle =
                                            new Bundle();
                                    bundle.putString(
                                            PreviewProtocol
                                                    .KEY_STEP,
                                            step);
                                    bundle.putFloat(
                                            PreviewProtocol
                                                    .KEY_FRACTION,
                                            fraction);
                                    PreviewSession.send(
                                            PreviewProtocol
                                                    .MSG_PROGRESS,
                                            bundle);
                                    owner.setPlaceholder(step);
                                }
                            },
                            kept != null,
                            com.opus.engine.sandbox
                                    .PreviewSwap
                                    .alternateSlot(kept == null
                                            ? null
                                            : kept
                                                    .packageSlot()));
            owner.main.post(new Runnable() {
                @Override public void run() {
                    if (!launchToken.equals(
                            PreviewSession.activeToken)
                            || owner.finishedSent) {
                        // Stop/troca durante o prepare:
                        // launch cancelado não sobe guest.
                        // Se esta sessão ainda é a atual,
                        // fecha a caixa-preta que o prepare
                        // abriu depois do stop (sem FIM ela
                        // viraria morte falsa); se já foi
                        // substituída, o begin da nova
                        // fechou a anterior.
                        if (PreviewSession.runner
                                == launchRunner
                                || owner.preparingRunner
                                        == launchRunner) {
                            try {
                                launchRunner.stopWithReason(
                                        "lancamento do preview"
                                                + " cancelado"
                                                + " durante a"
                                                + " preparacao");
                            } catch (Throwable ignored) {}
                        }
                        if (owner.preparingRunner == launchRunner) {
                            owner.preparingRunner = null;
                        }
                        return;
                    }
                    try {
                        if (owner.keptRunner != null) {
                            // Nova pronta pra abrir: troca
                            // agora. Antiga para com FIM na
                            // caixa dela; a nova abre a dela
                            // no launchPrepared. Falha
                            // executando o guest novo ja e
                            // depois da troca (dois guests
                            // nao executam no mesmo
                            // sandbox/processo).
                            SandboxRunner old = owner.keptRunner;
                            owner.keptRunner = null;
                            owner.keptToken = null;
                            owner.keptConfig = null;
                            owner.preparingRunner = null;
                            try {
                                old.cancelPending();
                            } catch (Throwable ignored) {}
                            try {
                                old.stopManualWithReason(
                                        "sessao substituida"
                                                + " por novo"
                                                + " launch");
                            } catch (Throwable ignored) {}
                            owner.clearDecor();
                            owner.runner = launchRunner;
                            PreviewSession.runner =
                                    launchRunner;
                            if (owner.floatingUnit != null) {
                                owner.floatingUnit.setLabel(
                                        owner.labelOf(config));
                                owner.floatingUnit
                                        .setCardOpen(false);
                            }
                        }
                        owner.setPlaceholder(
                                I18n.t("s_tx_cfg_3"));
                        View decor = launchRunner
                                .launchPrepared(prepared, log);
                        if (decor == null) {
                            // Guest encerrou já na abertura;
                            // o listener de fim já avisou a
                            // IDE e fechou a tela.
                            return;
                        }
                        owner.attachDecor(decor);
                        // Sessão nova: histórico do diagnóstico
                        // recomeça com o startedAt real dela.
                        if (owner.diagnostics != null) {
                            owner.diagnostics.start();
                        }
                        PreviewSession.launching = false;
                        PreviewSession.running = true;
                        PreviewSession.send(
                                PreviewProtocol.MSG_STARTED,
                                PreviewSession.statusBundle());
                        PreviewSession.sendStackChanged();
                    } catch (Throwable e) {
                        failLaunch(launchToken, e);
                    }
                }
            });
        } catch (final Throwable e) {
            owner.main.post(new Runnable() {
                @Override public void run() {
                    failLaunch(launchToken, e);
                }
            });
        }
    }

    void failLaunch(String launchToken,
                            Throwable error) {
        if (!launchToken.equals(PreviewSession.activeToken)
                || owner.finishedSent) {
            // Cancelado/trocado: quem pediu já recebeu o fim.
            return;
        }
        String detail = SandboxRunner.causeChain(error);
        boolean cancelled = detail != null
                && detail.contains("cancelado");
        if (cancelled) {
            owner.stopSession("lancamento do preview cancelado",
                    true);
            return;
        }
        if (com.opus.engine.sandbox.PreviewSwap
                .keepCurrentOnLaunchFailure(
                        owner.keptRunner != null,
                        owner.keptRunner != null
                                && owner.keptRunner.isRunning(),
                        false)) {
            // Preparacao da nova falhou e a anterior
            // segue viva: restaura token/config dela e
            // avisa a IDE sem fim de sessao (sem desbind,
            // sem oferecer embutido por cima dela).
            String restoredToken = owner.keptToken;
            owner.token = restoredToken;
            PreviewSession.activeToken = restoredToken;
            PreviewSession.activeConfig = owner.keptConfig;
            PreviewSession.launching = false;
            PreviewSession.running = true;
            owner.runner = owner.keptRunner;
            PreviewSession.runner = owner.keptRunner;
            owner.keptRunner = null;
            owner.keptToken = null;
            owner.keptConfig = null;
            owner.preparingRunner = null;
            owner.finishedSent = false;
            if (owner.guestDecor != null && owner.placeholder != null) {
                owner.placeholder.setVisibility(View.GONE);
            }
            Bundle keptBundle =
                    PreviewSession.statusBundle();
            keptBundle.putString(
                    PreviewProtocol.KEY_TOKEN, launchToken);
            keptBundle.putString(
                    PreviewProtocol.KEY_KEPT_TOKEN,
                    restoredToken);
            keptBundle.putString(
                    PreviewProtocol.KEY_REASON,
                    "falha ao preparar a nova versao do"
                            + " preview isolado: " + detail);
            keptBundle.putString(
                    PreviewProtocol.KEY_DETAIL, detail);
            keptBundle.putBoolean(
                    PreviewProtocol.KEY_FAILED, true);
            PreviewSession.send(
                    PreviewProtocol.MSG_LAUNCH_FAILED_KEPT,
                    keptBundle);
            return;
        }
        if (owner.keptRunner != null) {
            // Antiga encerrou durante a preparacao e a
            // nova tambem falhou: motivo da nova vai no
            // FIM; a antiga nao some calada do console.
            PreviewSession.sendLog(
                    "Sessao anterior encerrou durante a"
                            + " preparacao da nova versao");
            owner.keptRunner = null;
            owner.keptToken = null;
            owner.keptConfig = null;
            owner.preparingRunner = null;
        }
        owner.finishedSent = true;
        PreviewSession.launching = false;
        PreviewSession.running = false;
        Bundle bundle = new Bundle();
        bundle.putString(PreviewProtocol.KEY_REASON,
                "falha ao iniciar o preview isolado: "
                        + detail);
        bundle.putString(PreviewProtocol.KEY_DETAIL, detail);
        bundle.putBoolean(PreviewProtocol.KEY_FAILED, true);
        PreviewSession.send(
                PreviewProtocol.MSG_FINISHED, bundle);
        owner.finishBringingIde();
    }

    void installListeners(
            final SandboxRunner sessionRunner,
            final String launchToken,
            final SandboxPermissions[] sessionState) {
        sessionRunner.setDecorListener(
                new SandboxRunner.DecorListener() {
                    @Override public void onDecorChanged(
                            View decor) {
                        if (!launchToken.equals(
                                PreviewSession.activeToken)) {
                            return;
                        }
                        if (decor != null
                                && decor != owner.guestDecor) {
                            owner.attachDecor(decor);
                        }
                        PreviewSession.sendStackChanged();
                    }

                    @Override public void onSessionFinished(
                            String reason) {
                        if (!launchToken.equals(
                                PreviewSession.activeToken)
                                || owner.finishedSent) {
                            return;
                        }
                        owner.finishedSent = true;
                        PreviewSession.launching = false;
                        PreviewSession.running = false;
                        Bundle bundle = new Bundle();
                        bundle.putString(
                                PreviewProtocol.KEY_REASON,
                                reason);
                        PreviewSession.send(
                                PreviewProtocol.MSG_FINISHED,
                                bundle);
                        owner.finishBringingIde();
                    }
                });
        sessionRunner.setCrashListener(
                new SandboxRunner.CrashListener() {
                    @Override public void onGuestCrash(
                            String detail) {
                        if (!launchToken.equals(
                                PreviewSession.activeToken)
                                || owner.finishedSent) {
                            return;
                        }
                        owner.finishedSent = true;
                        PreviewSession.launching = false;
                        PreviewSession.running = false;
                        Bundle bundle = new Bundle();
                        bundle.putString(
                                PreviewProtocol.KEY_DETAIL,
                                detail);
                        bundle.putString(
                                PreviewProtocol.KEY_REASON,
                                "crash do app no preview: "
                                        + detail);
                        PreviewSession.send(
                                PreviewProtocol.MSG_CRASH,
                                bundle);
                        owner.finishBringingIde();
                    }
                });
        // Diálogo externo hospedado aqui, tema da IDE
        // (snapshot), contexto desta Activity — nunca do
        // guest. Quem decide/abre é o runner.
        sessionRunner.setExternalIntentListener(
                new SandboxRunner.ExternalIntentListener() {
                    @Override public Runnable
                            onExternalIntent(
                                    String description,
                                    Runnable onOpen,
                                    Runnable onCancel) {
                        final android.app.AlertDialog dialog =
                                Dialogs.decision(
                                        owner,
                                        I18n.t("s_tx_cfg_4"),
                                        UiText.muted(
                                                owner,
                                                I18n.t("s_tx_cfg_5")
                                                        + description),
                                        I18n.t("s_tx_cfg_6"), I18n.t("s_tx_cfg_7"),
                                        onOpen, onCancel);
                        if (dialog == null) return null;
                        return new Runnable() {
                            @Override public void run() {
                                try {
                                    dialog.dismiss();
                                } catch (Throwable ignored) {}
                            }
                        };
                    }
                });
        // Permissao de recurso do guest: dialog da IDE
        // nesta Activity; recurso real pede a permissao
        // do sistema pra IDE antes de conceder
        // (GuestPermissionDialog). Permitir grava o
        // consentimento no snapshot e avisa a IDE pra
        // persistir (prefs nao sincronizam entre
        // processos).
        sessionRunner.setPermissionRequestListener(
                new SandboxRunner
                        .PermissionRequestListener() {
                    @Override public Runnable
                            onPermissionRequest(
                                    String[] resourceIds,
                                    String[] permissions,
                                    final Runnable onAllow,
                                    Runnable onDeny) {
                        return GuestPermissionDialog.show(
                                owner, sessionState[0],
                                resourceIds, permissions,
                                new Runnable() {
                                    @Override public void
                                            run() {
                                        onAllow.run();
                                        SandboxPermissions
                                                state =
                                                sessionState[0];
                                        if (state == null) {
                                            return;
                                        }
                                        Bundle data =
                                                new Bundle();
                                        data.putString(
                                                PreviewProtocol
                                                        .KEY_PROJECT_KEY,
                                                PreviewSession
                                                        .projectKey());
                                        data.putString(
                                                PreviewProtocol
                                                        .KEY_RESOURCES,
                                                state
                                                        .resourceStateSnapshot());
                                        PreviewSession.send(
                                                PreviewProtocol
                                                        .MSG_RESOURCE_GRANTED,
                                                data);
                                    }
                                },
                                onDeny);
                    }
                });
    }
}
