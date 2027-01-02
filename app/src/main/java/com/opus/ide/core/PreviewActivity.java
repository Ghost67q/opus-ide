package com.opus.ide.core;

import android.app.Activity;
import android.content.Intent;
import android.content.res.Configuration;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import com.opus.engine.Prefs;
import com.opus.engine.sandbox.PreviewProtocol;
import com.opus.engine.sandbox.SandboxRunner;
import com.opus.ide.screens.project.PreviewDiagnostics;
import com.opus.ide.screens.project.PreviewFloatingUnit;
import com.opus.ui.core.I18n;
import com.opus.ui.theme.Theme;

import java.lang.ref.WeakReference;

/**
 * Tela do preview isolado (processo :preview): hospeda o
 * SandboxRunner com o decor do guest em tela cheia e a
 * mesma unidade flutuante do embutido (barra arrastável +
 * card de diagnóstico com métricas reais deste processo;
 * X volta pra IDE sem parar o guest). Tudo que o
 * guest faz — providers, tema, navegação interna, diálogo
 * externo, permissões/ponte, debug injetado por arquivo —
 * é o mesmo runner do modo embutido, só que a morte por
 * sinal/System.exit/OOM dele derruba este processo, nunca
 * a IDE.
 *
 * Anti-loop: só lança guest com token de sessão explícito
 * pendente (guardado pelo PreviewService no LAUNCH) e
 * consumido aqui. Recriação sem token (processo restaurado
 * pelo sistema depois de morte, config fora de
 * configChanges) encerra a sessão com motivo e fecha —
 * nunca relança o guest sozinha.
 */
public class PreviewActivity extends Activity {

    final Handler main =
            new Handler(Looper.getMainLooper());
    FrameLayout container;
    TextView placeholder;
    PreviewFloatingUnit floatingUnit;
    PreviewDiagnostics diagnostics;
    View guestDecor;
    SandboxRunner runner;
    /** Troca de sessao: runner da nova versao preparando
     *  enquanto a anterior (keptRunner, em runner) segue
     *  viva. A antiga so para com a nova pronta, no
     *  launch; falha de preparacao restaura a antiga. */
    SandboxRunner preparingRunner;
    SandboxRunner keptRunner;
    String keptToken;
    Bundle keptConfig;
    String token;
    boolean finishedSent;
    boolean resumed;

    // Toggles do Ambiente virtual (snapshot do launch):
    // volume/orientacao/som travados aqui no host;
    // sensores/vibracao/clipboard/notificacoes na engine.
    boolean envVolumeKeys = true;
    boolean envOrientation = true;
    boolean envSound = true;

    final PreviewActivityUi ui = new PreviewActivityUi(this);
    final PreviewActivityLaunch launch =
            new PreviewActivityLaunch(this);

    String labelOf(Bundle config) {
        return ui.labelOf(config);
    }

    void buildUi(Bundle config) {
        ui.buildUi(config);
    }

    void startLaunch(Bundle config) {
        launch.startLaunch(config);
    }

    void attachDecor(View decor) {
        ui.attachDecor(decor);
    }

    void clearDecor() {
        ui.clearDecor();
    }

    void setPlaceholder(String text) {
        ui.setPlaceholder(text);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String intentToken = getIntent() == null ? null
                : getIntent().getStringExtra(
                        PreviewProtocol.EXTRA_TOKEN);
        Bundle pending = PreviewSession.pendingConfig;
        if (!PreviewProtocol.tokenMatches(
                PreviewSession.pendingToken, intentToken)
                || pending == null) {
            if (pending != null
                    && PreviewSession.pendingToken != null) {
                // Instancia velha recriada com launch novo
                // aguardando consumo: fecha so esta, sem
                // parar a sessao anterior nem o launch
                // pendente (o servico reabre a tela com o
                // token certo).
                finish();
                return;
            }
            // Recriação/restauração sem launch explícito:
            // sessão anterior (se havia) encerra com motivo
            // e a tela fecha sem relançar guest.
            PreviewActivity previous =
                    PreviewSession.activity();
            if (previous != null && previous != this
                    && (PreviewSession.running
                            || PreviewSession.launching)) {
                previous.stopSession(
                        "tela do preview recriada sem token"
                                + " de sessao (guest nao"
                                + " relancado)", true);
            } else if (PreviewSession.runner != null
                    && (PreviewSession.running
                            || PreviewSession.launching)) {
                try {
                    PreviewSession.runner.stopWithReason(
                            "tela do preview recriada sem"
                                    + " token de sessao (guest"
                                    + " nao relancado)");
                } catch (Throwable ignored) {}
                PreviewSession.running = false;
                PreviewSession.launching = false;
                Bundle bundle = new Bundle();
                bundle.putString(PreviewProtocol.KEY_REASON,
                        "tela do preview recriada sem token"
                                + " de sessao (guest nao"
                                + " relancado)");
                PreviewSession.send(
                        PreviewProtocol.MSG_FINISHED, bundle);
            }
            finish();
            return;
        }
        Bundle config = consumePending(intentToken);
        applyIdeTheme(config);
        // Tela cheia de verdade no host (retrato e
        // paisagem): sem barra de status/navegacao
        // ocupando area sobre o guest; so o app e a
        // pill compacta. O immersive que o guest pede
        // no decor dele nao alcanca o sistema.
        PreviewDecorChrome.applyFullscreen(getWindow());
        buildUi(config);
        PreviewSession.activityRef =
                new WeakReference<PreviewActivity>(this);
        startLaunch(config);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        String intentToken = intent == null ? null
                : intent.getStringExtra(
                        PreviewProtocol.EXTRA_TOKEN);
        boolean bringFront = intent != null && intent
                .getBooleanExtra(
                        PreviewProtocol.EXTRA_BRING_FRONT,
                        false);
        if (bringFront && PreviewProtocol.tokenMatches(
                PreviewSession.activeToken, intentToken)) {
            // Abrir/minimizar: só traz a task pra frente,
            // sessão segue como está.
            PreviewSession.sendStatus();
            return;
        }
        Bundle pending = PreviewSession.pendingConfig;
        if (PreviewProtocol.tokenMatches(
                PreviewSession.pendingToken, intentToken)
                && pending != null) {
            // Launch novo com a tela ja aberta e sessao
            // viva: a anterior segue rodando durante a
            // preparacao da nova e so para com ela pronta
            // pra abrir (troca em prepareAndLaunch). Sem
            // sessao viva, caminho de sempre.
            boolean keepCurrent = runner != null
                    && PreviewSession.running
                    && runner.isRunning();
            if (keepCurrent) {
                keptRunner = runner;
                keptToken = token;
                keptConfig = PreviewSession.activeConfig;
            }
            Bundle config = consumePending(intentToken);
            applyIdeTheme(config);
            finishedSent = false;
            if (keepCurrent) {
                // consumePending marcou running=false;
                // a antiga continua viva ate a troca.
                PreviewSession.running = true;
            } else {
                stopRunnerQuietly(
                        "sessao substituida por novo launch");
                clearDecor();
                if (floatingUnit != null) {
                    floatingUnit.setLabel(labelOf(config));
                    floatingUnit.setCardOpen(false);
                }
                if (diagnostics != null) diagnostics.start();
            }
            startLaunch(config);
            return;
        }
        PreviewSession.sendStatus();
    }

    Bundle consumePending(String intentToken) {
        Bundle config = PreviewSession.pendingConfig;
        PreviewSession.pendingConfig = null;
        PreviewSession.pendingToken = null;
        token = intentToken;
        PreviewSession.activeToken = intentToken;
        PreviewSession.activeConfig = config;
        PreviewSession.launching = true;
        PreviewSession.running = false;
        finishedSent = false;
        envVolumeKeys = com.opus.ide.screens.project
                .PreviewEnvironmentPrefs.volumeKeys(config);
        envOrientation = com.opus.ide.screens.project
                .PreviewEnvironmentPrefs.orientation(config);
        envSound = com.opus.ide.screens.project
                .PreviewEnvironmentPrefs.sound(config);
        if (!envOrientation) {
            setRequestedOrientation(android.content.pm
                    .ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
        }
        return config;
    }

    /** Tema/idioma da IDE pelo snapshot do launch (prefs
     *  não sincronizam entre processos): diálogo externo e
     *  barra nascem no tema da IDE, nunca no do guest. */
    void applyIdeTheme(Bundle config) {
        String language = config == null ? null
                : config.getString(
                        PreviewProtocol.KEY_LANGUAGE);
        I18n.load(this, language == null || language.isEmpty()
                ? Prefs.language(this) : language);
        com.opus.engine.EngineTexts.setProvider(
                new com.opus.engine.EngineTexts.Provider() {
                    public String t(String key) {
                        return I18n.t(key);
                    }
                });
        int scale = config == null ? 0
                : config.getInt(PreviewProtocol.KEY_UI_SCALE);
        Theme.setUiScale((scale > 0 ? scale
                : Prefs.uiScalePercent(this)) / 100f);
        String mode = config == null ? null
                : config.getString(
                        PreviewProtocol.KEY_THEME_MODE);
        String accent = config == null ? null
                : config.getString(PreviewProtocol.KEY_ACCENT);
        Theme.apply(this,
                mode == null || mode.isEmpty()
                        ? Prefs.themeMode(this) : mode,
                accent == null || accent.isEmpty()
                        ? Prefs.accent(this) : accent,
                config == null ? Prefs.accentTonePrimary(this)
                        : config.getInt(
                                PreviewProtocol.KEY_ACCENT_TONE_PRIMARY,
                                Prefs.accentTonePrimary(this)),
                config == null ? Prefs.accentToneSecondary(this)
                        : config.getInt(
                                PreviewProtocol.KEY_ACCENT_TONE_SECONDARY,
                                Prefs.accentToneSecondary(this)));
    }

    /** Parar a sessão daqui (STOP da IDE, diagnóstico,
     *  morte do cliente, recriação). */
    void stopSession(String reason, boolean notifyIde) {
        if (finishedSent) {
            finishBringingIde();
            return;
        }
        finishedSent = true;
        PreviewSession.launching = false;
        PreviewSession.running = false;
        stopRunnerQuietly(reason);
        if (notifyIde) {
            Bundle bundle = new Bundle();
            bundle.putString(PreviewProtocol.KEY_TOKEN,
                    token);
            bundle.putString(PreviewProtocol.KEY_REASON,
                    reason);
            PreviewSession.send(
                    PreviewProtocol.MSG_FINISHED, bundle);
        }
        if (token != null
                && token.equals(PreviewSession.activeToken)) {
            PreviewSession.activeToken = null;
        }
        finishBringingIde();
    }

    void stopRunnerQuietly(String reason) {
        // Parar na troca encerra as duas: a preparando
        // (cancela o launch pendente) e a viva.
        SandboxRunner preparing = preparingRunner;
        preparingRunner = null;
        if (preparing != null && preparing != runner) {
            try {
                preparing.cancelPending();
            } catch (Throwable ignored) {}
            try {
                preparing.stopManualWithReason(reason);
            } catch (Throwable ignored) {}
        }
        SandboxRunner current = runner;
        if (current == null) return;
        try {
            current.cancelPending();
        } catch (Throwable ignored) {}
        try {
            current.stopManualWithReason(reason);
        } catch (Throwable ignored) {}
    }

    /** Crash simulado isolado = morte por sinal deste
     *  processo, o vetor real (abort nativo). A IDE detecta
     *  pelo binder e mostra o card de processo caído. */
    void simulateCrash() {
        if (runner == null || !PreviewSession.running) {
            PreviewSession.sendStatus();
            return;
        }
        // Linha do console e de quem pediu na IDE; aqui
        // so a etapa na caixa-preta (simulateProcessCrash).
        runner.simulateProcessCrash();
    }

    void handleBackFromIde() {
        onBackPressed();
    }

    /** Resultado do pedido ao sistema do dialog de
     *  recurso (GuestPermissionDialog): codigo proprio,
     *  nao mistura com pedido do guest (contido no
     *  runner, nunca chega aqui). */
    @Override
    public void onRequestPermissionsResult(
            int requestCode, String[] permissions,
            int[] grantResults) {
        super.onRequestPermissionsResult(requestCode,
                permissions, grantResults);
        GuestPermissionDialog.handleResult(this,
                requestCode, permissions, grantResults);
    }

    @Override
    public void onBackPressed() {
        if (runner != null && PreviewSession.running
                && runner.isRunning()) {
            // Back é do guest (pilha interna; na raiz a
            // sessão encerra e o listener fecha a tela).
            runner.handleBackPressed();
            PreviewSession.sendStackChanged();
            return;
        }
        if (PreviewSession.launching) {
            // Preparando: back minimiza pra IDE, launch
            // segue e o cartão Abrir traz de volta.
            bringIdeToFront();
            return;
        }
        finishBringingIde();
    }

    @Override
    public void onConfigurationChanged(
            Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (runner != null) {
            runner.onHostConfigurationChanged(newConfig);
        }
        PreviewSession.sendStackChanged();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            PreviewDecorChrome.applyFullscreen(
                    getWindow());
        }
        if (runner != null) {
            runner.onHostWindowFocusChanged(hasFocus);
        }
    }

    /** Volume desligado no Ambiente virtual: tecla nao
     *  chega ao guest nem muda o volume do aparelho. */
    @Override
    public boolean dispatchKeyEvent(
            android.view.KeyEvent event) {
        int code = event == null ? 0 : event.getKeyCode();
        if (!envVolumeKeys
                && (code == android.view.KeyEvent
                        .KEYCODE_VOLUME_UP
                    || code == android.view.KeyEvent
                        .KEYCODE_VOLUME_DOWN
                    || code == android.view.KeyEvent
                        .KEYCODE_VOLUME_MUTE)) {
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!envSound) {
            com.opus.ide.screens.project.PreviewSoundMute
                    .apply(this);
        }
        resumed = true;
        PreviewSession.foreground = true;
        PreviewSession.sendStatus();
    }

    @Override
    protected void onPause() {
        com.opus.ide.screens.project.PreviewSoundMute
                .release(this);
        resumed = false;
        PreviewSession.foreground = false;
        PreviewSession.sendStatus();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        if (diagnostics != null) diagnostics.stop();
        PreviewActivity current = PreviewSession.activity();
        if (current == this) {
            PreviewSession.activityRef = null;
        }
        if (!finishedSent
                && (PreviewSession.running
                        || PreviewSession.launching)
                && token != null
                && token.equals(PreviewSession.activeToken)) {
            // Tela destruída com sessão viva (swipe da task,
            // config fora de configChanges): encerra com
            // motivo, sem guest órfão nem relançamento.
            finishedSent = true;
            PreviewSession.launching = false;
            PreviewSession.running = false;
            stopRunnerQuietly(
                    "tela do preview fechada com sessao viva");
            Bundle bundle = new Bundle();
            bundle.putString(PreviewProtocol.KEY_REASON,
                    "tela do preview fechada com sessao viva");
            PreviewSession.send(
                    PreviewProtocol.MSG_FINISHED, bundle);
        }
        super.onDestroy();
    }

    /** Minimizar = trazer a IDE pra frente; guest segue. */
    void bringIdeToFront() {
        try {
            Intent intent = new Intent(this,
                    MainActivity.class);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                    | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            startActivity(intent);
        } catch (Throwable ignored) {}
    }

    /** Fecha a tela; se ela estava na frente, a IDE volta
     *  pra tela do projeto. Stop pedido com a IDE já na
     *  frente (ou outro app) não rouba foco. */
    void finishBringingIde() {
        boolean wasResumed = resumed;
        finish();
        if (wasResumed) bringIdeToFront();
    }

}
