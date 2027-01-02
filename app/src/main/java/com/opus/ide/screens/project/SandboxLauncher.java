package com.opus.ide.screens.project;

import com.opus.engine.BuildEngine;
import com.opus.engine.Models;
import com.opus.engine.Prefs;
import com.opus.engine.ProjectManager;
import com.opus.ui.core.I18n;
import com.opus.ui.components.Dialogs;
import java.io.File;
import com.opus.ui.core.UiText;

/** Execução do projeto no sandbox. */
public final class SandboxLauncher {

    public final ProjectExecutionTab host;

    /** Preparacao/lancamento do preview em andamento (so
     *  thread principal mexe): sem isso, dois toques com o
     *  APK em cache preparavam o pacote em paralelo. */
    boolean launching;

    /** Cliente IPC do preview isolado (:preview). */
    public final IsolatedPreviewClient isolatedClient;

    /** Ultimo launch pedido: botao "tentar embutido"
     *  relanca o mesmo APK/projeto sem recompilar. */
    Models.ProjectInfo lastTarget;
    File lastApk;
    /** Falha/morte do isolado aguardando decisao do
     *  usuario: card mostra "Tentar embutido". Nunca cai
     *  pro embutido sozinho. */
    boolean isolatedFailure;
    /** Morte do isolado classificada pelo sistema como
     *  crash nativo/sinal (CRASH_NATIVE/SIGNALED na
     *  caixa-preta): o mesmo vetor no embutido mata o
     *  processo da IDE, entao o aviso e especifico e a
     *  confirmacao e consciente, nao o texto generico. */
    String isolatedFailureNativeReason;
    /** Embutido pedido com isolado ainda parando: espera
     *  o fim confirmado pra nao preparar o mesmo storage
     *  em dois processos. */
    Models.ProjectInfo pendingEmbeddedTarget;
    File pendingEmbeddedApk;
    /** Rebuild completo automatico ja usado nesta
     *  tentativa do usuario (preflight reprovou pacote com
     *  dex incompleto): uma vez so, sem loop. Zerada em
     *  runInSandbox manual que de fato prossegue; o
     *  relancamento pos-rebuild e o "tentar embutido" nao
     *  zeram. */
    boolean preflightRebuildUsed;
    /** Modo do ultimo launch (escolha explicita de
     *  embutido): relancamento pos-rebuild volta no mesmo
     *  modo; sem escolha, o toggle decide de novo. */
    boolean lastForceEmbedded;
    /** Override de modo do ultimo launch (MCP preview_run
     *  mode=isolated/embedded): TRUE isolado, FALSE embutido,
     *  null = toggle das preferencias. Nao muda a pref. */
    Boolean lastIsolatedOverride;
    /** Runner embutido preparando a nova versao com a
     *  sessao anterior viva (troca): Parar cancela ele
     *  tambem, nao so o runner da sessao atual. */
    com.opus.engine.sandbox.SandboxRunner
            preparingRunner;
    /** Parar pedido durante o build da nova versao: o
     *  build termina, mas nao lanca nem ressuscita o
     *  preview que o usuario encerrou. */
    boolean stopDuringBuild;
    /** MCP preview_run mode=system: so nesta chamada. */
    public boolean systemOverrideNext;

    /** Consome o Parar-durante-build (1x, sem envenenar
     *  o proximo launch). */
    boolean consumeStopDuringBuild() {
        boolean stop = stopDuringBuild;
        stopDuringBuild = false;
        return stop;
    }

    // Caminhos do launch por responsabilidade; estado
    // fica nesta fachada, helpers delegam de volta.
    final PreviewIsolatedLaunch isolated;
    final PreviewEmbeddedLaunch embedded;
    final PreviewLaunchRecovery recovery;

    public SandboxLauncher(ProjectExecutionTab host) {
        this.host = host;
        this.isolated = new PreviewIsolatedLaunch(this);
        this.embedded = new PreviewEmbeddedLaunch(this);
        this.recovery = new PreviewLaunchRecovery(this);
        this.isolatedClient = new IsolatedPreviewClient(
                host.activity, isolated.isolatedListener());
    }

    // Delegados internos (helpers chamam pelo owner).
    void launchIsolated(Models.ProjectInfo target, File apk) {
        isolated.launchIsolated(target, apk);
    }

    void launchEmbedded(Models.ProjectInfo target, File apk) {
        embedded.launchEmbedded(target, apk);
    }

    boolean maybePreflightRebuild(String reason) {
        return recovery.maybePreflightRebuild(reason);
    }

    void handleLaunchError(Throwable e, boolean keepCurrent) {
        recovery.handleLaunchError(e, keepCurrent);
    }

    BuildEngine.Listener previewBuildListener(
            boolean[] engineLoggedError) {
        return recovery.previewBuildListener(
                engineLoggedError);
    }

    static boolean isPreflightDexIncomplete(String reason) {
        return PreviewLaunchRecovery
                .isPreflightDexIncomplete(reason);
    }

    public boolean isolatedActive() {
        return isolatedClient.isActive();
    }

    /** Launch em andamento (prepare embutido incluso):
     *  card da caixa-preta nao ressuscita durante ele. */
    public boolean isLaunching() {
        return launching;
    }

    public boolean isolatedRunning() {
        return isolatedClient.isRunning();
    }

    /** Override de modo do ultimo launch (null = pref). */
    public Boolean lastIsolatedOverride() {
        return lastIsolatedOverride;
    }

    public boolean isolatedFailureAvailable() {
        return isolatedFailure && !isolatedClient.isActive()
                && lastTarget != null && lastApk != null;
    }

    /** Falha aguardando decisao foi crash nativo/sinal
     *  conhecido: card e dialogo avisam que o embutido
     *  provavelmente fecha a IDE pelo mesmo vetor. */
    public boolean isolatedFailureNative() {
        return isolatedFailureNativeReason != null;
    }

    /** Parar a sessao isolada (troca de projeto, Parar,
     *  apagar sandbox, fechar a IDE). */
    public void stopIsolated(String reason) {
        if (isolatedClient.isActive()) {
            isolatedClient.stop(reason);
        }
    }

    /** Tentar embutido: escolha explicita do usuario apos
     *  falha do isolado, com o risco declarado no log.
     *  Crash nativo/sinal conhecido exige confirmacao
     *  consciente aqui, valha o toque no dialogo de falha
     *  ou no card: o mesmo vetor no processo da IDE
     *  provavelmente fecha a IDE inteira. Cancelar nao
     *  consome a falha (card/opcao continuam la). */
    public void retryEmbedded() {
        if (lastTarget == null || lastApk == null) {
            host.execLog("Sem APK do ultimo preview pra"
                    + " tentar embutido; execute de novo");
            return;
        }
        if (isolatedFailureNativeReason != null) {
            Dialogs.decision(host.activity,
                    I18n.t("s_tx_app_65"),
                    UiText.muted(host.activity,
                            I18n.t("s_tx_app_66")
                                    + isolatedFailureNativeReason
                                    + I18n.t("s_tx_app_67")),
                    I18n.t("s_tx_app_68"), I18n.t("s_explorer_cancel"),
                    new Runnable() {
                        @Override public void run() {
                            retryEmbeddedConfirmed();
                        }
                    }, null);
            return;
        }
        retryEmbeddedConfirmed();
    }

    private void retryEmbeddedConfirmed() {
        isolatedFailure = false;
        isolatedFailureNativeReason = null;
        host.hidePreviewEndCard();
        host.execLog("Preview embutido por escolha sua: "
                + "mesmo processo da IDE, crash nativo do "
                + "guest derruba a IDE junto");
        launchInSandbox(lastTarget, lastApk, true);
    }

    /**
     * Prepara o pacote fora da thread principal (extracao e
     * analise de pacote grande, ex. 33 dex, nao travam a UI)
     * com progresso na barra/status, e lanca o guest na
     * thread principal. A sessao anterior para aqui, na
     * thread principal, antes da preparacao — onDestroy do
     * guest nao roda em background.
     */
    public void launchInSandbox(final Models.ProjectInfo target,
                                 final File apk) {
        launchInSandbox(target, apk, (Boolean) null);
    }

    /** Launch com modo forcado so nesta chamada (MCP):
     *  TRUE isolado, FALSE embutido, null = pref. */
    public void launchInSandbox(final Models.ProjectInfo target,
                                 final File apk,
                                 Boolean isolatedOverride) {
        launchInSandboxMode(target, apk, isolatedOverride);
    }

    /**
     * Rota do launch: isolado (:preview) e o padrao;
     * embutido so com o toggle desligado ou escolha
     * explicita apos falha do isolado (forceEmbedded).
     * Build ja rodou na IDE; prepare+guest vao pro
     * processo escolhido.
     */
    public void launchInSandbox(final Models.ProjectInfo target,
                                 final File apk,
                                 boolean forceEmbedded) {
        launchInSandboxMode(target, apk,
                forceEmbedded ? Boolean.FALSE : null);
    }

    private void launchInSandboxMode(final Models.ProjectInfo target,
                                 final File apk,
                                 Boolean isolatedOverride) {
        if (launching) {
            host.execLog("Preview já está iniciando…");
            return;
        }
        lastTarget = target;
        lastApk = apk;
        // Preview system: separado do virtual, nao
        // passa pelo sandbox. Build ja rodou (dex pronto
        // reaproveitado); aqui so payload incremental.
        boolean systemMode = systemOverrideNext
                || (isolatedOverride == null
                        && com.opus.engine.systempreview
                                .SystemPreviewPrefs.isSystem(
                                        host.activity,
                                        target.dir));
        systemOverrideNext = false;
        if (systemMode) {
            launching = false;
            SystemPreviewLaunch.launch(host, target, apk);
            return;
        }
        lastForceEmbedded = Boolean.FALSE.equals(isolatedOverride);
        lastIsolatedOverride = isolatedOverride;
        boolean isolated = isolatedOverride != null
                ? isolatedOverride.booleanValue()
                : Prefs.isolatedPreview(host.activity);
        if (isolated) {
            launchIsolated(target, apk);
            return;
        }
        if (isolatedOverride == null) {
            host.execLog("Preview embutido (isolado "
                    + "desligado): mesmo processo da IDE, "
                    + "crash nativo do guest derruba a IDE "
                    + "junto");
        }
        if (isolatedClient.isActive()) {
            pendingEmbeddedTarget = target;
            pendingEmbeddedApk = apk;
            host.execLog("Parando preview isolado antes do"
                    + " embutido (mesmo storage)…");
            isolatedClient.stop("parada pedida na IDE"
                    + " (troca pro preview embutido)");
            return;
        }
        launchEmbedded(target, apk);
    }

    /** Erro/morte do preview: console expandido com o
     *  motivo visivel, nao colapsado atras do fullscreen.
     *  Fim normal/parada pedida nunca chama isto. */
    void showSessionEndInConsole() {
        try {
            if (host.buildConsole != null) {
                host.buildConsole.setSectionState(
                        com.opus.ui.core.SectionState.EXPANDED,
                        I18n.t("s346"));
                host.buildConsole.setLogText(
                        host.buildLog.toString());
            }
        } catch (Throwable ignored) {}
    }

    /** Etapa atual na barra de progresso e no status do
     *  preview (thread principal). */
    void showLaunchStep(String step, float fraction) {
        if (host.stepView != null) host.stepView.setText(step);
        if (host.progress != null) host.progress.setPercent(fraction);
        // Sessao anterior viva (troca): status segue
        // "rodando"; etapa vai na barra/stepView.
        if (host.previewStatus != null
                && !host.sandboxRunner.isRunning()
                && !isolatedClient.isRunning()) {
            host.previewStatus.setText(step);
        }
    }

    /** Parar/trocar de projeto durante o prepare cancela o
     *  lançamento pendente (token de geração do runner). */
    public void cancelPendingLaunch() {
        // Parar durante o build: a nova versao nao
        // lanca quando o build terminar.
        if (host.building) stopDuringBuild = true;
        host.sandboxRunner.cancelPending();
        if (preparingRunner != null) {
            preparingRunner.cancelPending();
        }
        if (isolatedClient.isActive()) {
            isolatedClient.stop("parada pedida na IDE"
                    + " (stop/troca de projeto/"
                    + "relançamento)");
        }
        launching = false;
        host.updateMainButton();
    }

    public void runInSandbox() {
        runInSandbox(null);
    }

    /**
     * Mesmo fluxo do botão Executar, com modo forçado só nesta
     * chamada (MCP preview_run): TRUE isolado, FALSE embutido,
     * null = pref. True = build/launch assumiu; false = barrado
     * (build ou launch já em andamento), nada novo começou.
     */
    public boolean runInSandbox(final Boolean isolatedOverride) {
        return runInSandbox(isolatedOverride, "preview", "");
    }

    public boolean runInSandbox(final Boolean isolatedOverride,
                                final String buildOrigin,
                                final String buildTool) {
        if (host.building) {
            host.activity.notice(I18n.t("s442"));
            return false;
        }
        if (launching) {
            host.activity.notice(I18n.t("s_tx_app_86"));
            return false;
        }
        // Tentativa manual nova que prossegue: rebuild
        // completo automatico volta a valer uma vez. Toque
        // barrado acima (build/launch em andamento) nao
        // zera, senao reabriria o loop no meio da tentativa.
        preflightRebuildUsed = false;
        stopDuringBuild = false;
        // Cache de build: a chave cobre Java, Kotlin, C/C++
        // (app/ + jni/ e cpp/ da raiz), recursos, libs e
        // config. Nada mudou: reaproveita o APK. Mudou
        // qualquer arquivo necessário: compila a atualização
        // reaproveitando as etapas sem mudança (Java/Kotlin/
        // recursos/dex/nativo incrementais) e roda a nova
        // instância — nunca um APK desatualizado.
        File previewApk = new File(
                ProjectManager.projectOutputsDir(
                        host.activity, host.project.dir),
                "preview.apk");
        // Hit so com o preview.apk montado pelo preview:
        // cair pro APK normal (app.apk/nomeado, outra
        // variante sem debug injetado) entregava artefato
        // que nao era o da chave gravada.
        File cachedApk = previewApk.isFile()
                ? previewApk : null;
        final String buildKey =
                host.previewKeys.previewBuildKey(host.project);
        if (cachedApk != null && buildKey.equals(host.previewKeys.readPreviewKey())) {
            // Hit em 1 linha curta; chave/mecanismo fora
            // do console (PreviewKeys nao loga mais).
            host.execLog(I18n.t("s443")
                    + cachedApk.getName());
            launchInSandbox(host.project, cachedApk,
                    isolatedOverride);
            return true;
        }
        host.building = true;
        // Botao principal vira Parar build (cancelar a
        // compilacao), nunca Parar preview.
        host.updateMainButton();
        host.execLog("Mudanças detectadas — compilando "
                + "atualização (reaproveitando o que não mudou)");
        final Models.ProjectInfo target = host.project;
        final boolean[] engineLoggedError = {false};
        host.activity.runAsync(new Runnable() {
            @Override public void run() {
                // Build pesado nao pode disputar CPU com a UI.
                android.os.Process.setThreadPriority(
                        android.os.Process.THREAD_PRIORITY_BACKGROUND);
                com.opus.engine.build.BuildSession.OriginScope
                        scope = com.opus.engine.build
                                .BuildSession.markOrigin(
                                        buildOrigin, "",
                                        buildTool, "preview",
                                        "");
                try {
                    Models.BuildResult result = BuildEngine.buildPreview(
                            host.activity, target,
                            previewBuildListener(
                                    engineLoggedError));
                    final File apk = result.apk;
                    host.activity.postUi(new Runnable() {
                        @Override public void run() {
                            host.building = false;
                            host.updateMainButton();
                            boolean stopRequested =
                                    consumeStopDuringBuild();
                            if (!com.opus.engine.sandbox
                                    .PreviewSwap
                                    .shouldLaunchAfterBuild(
                                            stopRequested,
                                            host.project
                                                    == target,
                                            BuildEngine
                                                    .isCancelled())) {
                                host.execLog(stopRequested
                                        ? "Preview parado"
                                                + " durante o"
                                                + " build; nova"
                                                + " versao nao"
                                                + " lancada"
                                        : "Build pronto, mas"
                                                + " o projeto"
                                                + " trocou"
                                                + " durante a"
                                                + " compilacao;"
                                                + " preview nao"
                                                + " lancado");
                                host.updatePreviewStatus();
                                return;
                            }
                            host.lastApk = apk;
                            // Chave de antes do build: edição feita
                            // durante a compilação não entra nela
                            // e dispara nova atualização no
                            // próximo iniciar.
                            host.previewKeys.writePreviewKey(buildKey);
                            launchInSandbox(target, apk,
                                    isolatedOverride);
                        }
                    });
                } catch (final Exception e) {
                    host.activity.postUi(new Runnable() {
                        @Override public void run() {
                            host.building = false;
                            host.updateMainButton();
                            consumeStopDuringBuild();
                            if (BuildEngine.isCancelled()) {
                                host.execLog("Build cancelado.");
                                if (host.previewRunning()) {
                                    host.execLog(I18n.t(
                                            "s_ui_preview_kept"));
                                }
                                host.updatePreviewStatus();
                                return;
                            }
                            // Motor ja logou "ERRO: ..." completo;
                            // repetir aqui duplicava erro e diag.
                            // Build falhando nao toca na
                            // sessao que ja estava rodando.
                            if (engineLoggedError[0]) {
                                host.execLog(I18n.t("s333").trim());
                            } else {
                                host.execLog(I18n.t("s333")
                                        + e.getMessage());
                            }
                            if (host.previewRunning()) {
                                host.execLog(I18n.t(
                                        "s_ui_preview_kept"));
                            }
                            host.updatePreviewStatus();
                        }
                    });
                } finally {
                    scope.close();
                }
            }
        });
        return true;
    }

    // ---------- build ----------


}