package com.opus.ide.screens.project;

import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.opus.engine.AndroidLogger;
import com.opus.engine.BuildEngine;
import com.opus.engine.Models;
import com.opus.engine.Prefs;
import com.opus.engine.ProjectConfig;
import com.opus.ui.core.I18n;
import com.opus.ui.components.ConsoleView;
import com.opus.ui.components.OpusProgress;


import java.io.File;
import com.opus.ide.core.MainActivity;
import com.opus.ide.components.Widgets;
import com.opus.ui.core.UiLayout;
import com.opus.ui.core.UiText;
import com.opus.ui.core.UiButtons;

/** Aba do projeto: ProjectBuildTab. */
public abstract class ProjectBuildTab extends ProjectFilesTab {

    public final BuildMenu buildMenu = new BuildMenu(this);

    public final BuildInstallBox buildInstallBox = new BuildInstallBox(this);

    final BuildTabBuildRunner buildRunner =
            new BuildTabBuildRunner(this);

    final BuildSessionMirror buildMirror =
            new BuildSessionMirror(this);

    public TextView buildOriginView;

    @Override public void onBuildSessionEvent(
            com.opus.engine.build.BuildSession.Session session,
            String event) {
        buildMirror.apply(session, event);
    }

    public ProjectBuildTab(MainActivity activity) { super(activity); }

    public void startBuild() {
        buildRunner.startBuild();
    }

    public void renderBuild() {
        final Models.ProjectInfo buildProject = project;
        final ProjectConfig config = buildProject.config;

        buildBox.addView(buildMenu.buildTopBar(buildProject), UiLayout.matchWrap());
        buildBox.addView(UiLayout.spacer(activity, 14));

        // Sem cartão de resumo repetindo o cabeçalho: só o essencial
        // para decidir (versão do Java e AndroidX) numa linha.
        buildBox.addView(UiText.caption(activity,
                I18n.t("s_ui_mode") + config.buildModeLabel()
                        + (config.isDebug() ? I18n.t("s334")
                                : config.minify ? " (minify R8)" : "")
                        + " · Java " + config.javaVersion + I18n.t("s294")
                        + config.versionName + " (" + config.versionCode + ")"
                        + (config.useDx ? I18n.t("s335") : I18n.t("s336"))
                        + I18n.t("s337")));
        buildBox.addView(UiLayout.spacer(activity, 12));

        LinearLayout buildCard = Widgets.section(activity, I18n.t("s338"),
                I18n.t("s339")
                        + I18n.t("s340"));
        boolean lib = !"app".equals(project.config.kind);
        boolean virtual = !lib && Prefs.runLocal(activity);
        if (!lib) buildCard.addView(Widgets.chipChoice(activity,
                new String[]{"APK", "Virtual"},
                new String[]{"device", "local"},
                virtual ? "local" : "device",
                new Widgets.ChoiceListener() {
                    @Override public void onChoice(String value) {
                        Prefs.setRunTarget(activity, value);
                        buildBox.removeAllViews();
                        renderBuild();
                    }
                }), UiLayout.matchWrap());
        buildCard.addView(UiLayout.spacer(activity, 12));
        buildButton = UiButtons.primary(activity,
                mainButtonLabel(),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        onMainButton();
                    }
                });
        buildCard.addView(buildButton, UiLayout.matchWrap());
        // Origem do build (manual/MCP cliente tool/preview)
        // + versao: quem chamou fica visivel na tela.
        buildOriginView = UiText.caption(activity, "");
        buildOriginView.setVisibility(View.GONE);
        buildCard.addView(buildOriginView,
                UiLayout.matchWrap());
        // Barra de progresso ("Pronto para criar o aplicativo")
        // só aparece quando o build inicia.
        buildProgressBox = UiLayout.column(activity);
        buildProgressBox.addView(UiLayout.spacer(activity, 14));
        stepView = UiText.muted(activity, building ? I18n.t("s341") : I18n.t("s343"));
        buildProgressBox.addView(stepView);
        buildProgressBox.addView(UiLayout.spacer(activity, 8));
        progress = new OpusProgress(activity);
        progress.setPercent(building ? -1 : 0);
        buildProgressBox.addView(progress, UiLayout.matchWrap());
        buildProgressBox.addView(UiLayout.spacer(activity, 12));
        buildProgressBox.setVisibility(building ? View.VISIBLE : View.GONE);
        buildCard.addView(buildProgressBox, UiLayout.matchWrap());

        buildCard.addView(UiLayout.spacer(activity, 14));
        buildCard.addView(UiText.caption(activity,
                I18n.t("s344")));
        buildCard.addView(UiLayout.spacer(activity, 6));
        buildStepView = UiText.caption(activity, building
                ? I18n.t("s_ui_building") : I18n.t("s_ui_ready"));
        buildCard.addView(buildStepView, UiLayout.matchWrap());
        buildCard.addView(UiLayout.spacer(activity, 6));
        buildConsole = new ConsoleView(activity, I18n.t("s345"));
        buildConsole.setEmptyText(I18n.t("s359"));
        // Botao limpar do console limpa a fonte junto:
        // buffer em memoria e log salvo, senao reabrir a
        // aba (ou o proximo print) traz o texto de volta.
        buildConsole.setOnClearListener(new Runnable() {
            @Override public void run() {
                buildLog.setLength(0);
                try {
                    java.io.File saved = AndroidLogger
                            .buildLogFile(activity, project.dir);
                    if (saved.exists()) saved.delete();
                } catch (Throwable ignored) {}
            }
        });
        // Detalhes técnicos compactos e fechados: sem log, só
        // o placeholder ("Saída do build aparece aqui.") e sem
        // ícones; log antigo fica fechado na última linha. Ao
        // iniciar o build, o console abre e mostra a saída.
        buildConsole.setSectionState(building
                        ? com.opus.ui.core.SectionState.AUTO
                        : com.opus.ui.core.SectionState.COLLAPSED,
                I18n.t("s346"));
        buildConsole.setLogText(buildInstallBox.readSavedLog());
        buildCard.addView(buildConsole, UiLayout.matchWrap());

        installBox = UiLayout.column(activity);
        if (!lib && !Prefs.runLocal(activity)) {
            buildCard.addView(installBox, UiLayout.matchWrap());
            buildInstallBox.renderInstallBox(
                    buildInstallBox.existingApk());
        }
        buildBox.addView(buildCard, UiLayout.matchWrap());
        // Remontou no meio do build (troca de aba/projeto):
        // estado atual da sessao entra na hora, sem esperar
        // a proxima linha nem sair-e-entrar.
        com.opus.engine.build.BuildSession.Session session =
                com.opus.engine.build.BuildSession.forProject(
                        buildProject.dir.getAbsolutePath());
        if (session != null) {
            // "step" mesmo terminado: remontar a aba nao
            // repete o aviso de fim.
            buildMirror.apply(session, "step");
        }
        if (!lib && Prefs.runLocal(activity)) {
            buildBox.addView(UiLayout.spacer(activity, 14));
            if (execBox.getParent() != null) {
                ((android.view.ViewGroup) execBox.getParent())
                        .removeView(execBox);
            }
            buildBox.addView(execBox, UiLayout.matchWrap());
            renderExecution();
            execBuilt = true;
        }
    }

    public android.widget.TextView buildStepView;

    public abstract void renderExecution();
    public abstract void stopPreviewInstance();
    public abstract boolean previewRunning();

    public String mainButtonLabel() {
        if (building) return I18n.t("s_ui_stop_build");
        if (!"app".equals(project.config.kind)) {
            return I18n.t("s_ui_build_library");
        }
        if (Prefs.runLocal(activity)) {
            // Preview rodando nao vira "Parar preview":
            // apertar recompila e troca a sessao com a
            // nova pronta. Parar e na area do preview.
            return I18n.t("s_ui_run");
        }
        return "Build";
    }

    public void updateMainButton() {
        if (buildButton != null) {
            buildButton.setText(mainButtonLabel());
            buildButton.setEnabled(true);
        }
    }

    public void onMainButton() {
        if (building) {
            com.opus.engine.BuildEngine.requestCancel();
            buildInstallBox.appendLog(
                    I18n.t("s_ui_cancelling_build"), project);
            return;
        }
        // Com preview rodando, build inicia direto: a
        // sessao antiga segue durante o build e a nova
        // entra no lugar quando estiver pronta (falha de
        // build/preparacao mantem a antiga). Encerrar e
        // pelos botoes da area do preview (pill/Parar).
        startBuild();
    }








    /** Implementado na aba de execução (hierarquia das abas). */
    public abstract void runLocalFullscreen();

    @Override public java.io.File existingApk() {
        return buildInstallBox.existingApk();
    }

    @Override public void renderInstallBox(java.io.File apk) {
        buildInstallBox.renderInstallBox(apk);
    }
}
