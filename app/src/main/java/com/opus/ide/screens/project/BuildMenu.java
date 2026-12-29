package com.opus.ide.screens.project;

import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import com.opus.engine.AndroidLogger;
import com.opus.engine.BuildEngine;
import com.opus.engine.Files;
import com.opus.engine.LogSummary;
import com.opus.engine.Models;
import com.opus.engine.Prefs;
import com.opus.engine.ProjectConfig;
import com.opus.engine.ProjectManager;
import com.opus.engine.Templates;
import com.opus.ui.core.I18n;
import com.opus.ui.components.ConsoleView;
import com.opus.ui.components.Dialogs;
import com.opus.ui.components.OpusProgress;
import com.opus.ui.theme.Theme;
import com.opus.ui.core.Ui;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import com.opus.ide.core.MainActivity;
import com.opus.ide.components.Widgets;
import com.opus.ui.core.UiStyle;
import com.opus.ui.core.UiLayout;
import com.opus.ui.core.UiText;
import com.opus.ui.core.UiButtons;
import com.opus.ui.core.UiRows;

/** Barra e menu rápido da aba Build. */
public final class BuildMenu {

    public final ProjectBuildTab host;

    public BuildMenu(ProjectBuildTab host) {
        this.host = host;
    }

    /** Topbar da área de build. */
    public View buildTopBar(final Models.ProjectInfo buildProject) {
        LinearLayout bar = UiLayout.column(host.activity);
        UiStyle.tagBackground(bar, Theme.ROLE_SURFACE, 18, Theme.ROLE_SURFACE);
        UiLayout.padding(host.activity, bar, 16, 12, 12, 12);

        // Titulo acima, largura total:
        // Opus IDE \u2022 [icone APK] nome do aplicativo
        LinearLayout title = UiLayout.row(host.activity);
        title.setGravity(android.view.Gravity.CENTER_VERTICAL);
        title.addView(UiText.text(host.activity,
                "Opus IDE \u2022 ", 17, Theme.TEXT, true));
        com.opus.ide.screens.editor.IconPreviewView apkIcon =
                new com.opus.ide.screens.editor.IconPreviewView(
                        host.activity);
        apkIcon.setLayoutParams(UiLayout.lp(
                Theme.dp(host.activity, 22),
                Theme.dp(host.activity, 22)));
        apkIcon.loadProject(buildProject.buildRoot(),
                buildProject.appDir(),
                buildProject.config.name);
        title.addView(apkIcon);
        title.addView(UiText.text(host.activity,
                " " + buildProject.config.name, 17,
                Theme.TEXT, true));
        // ⋮ na mesma linha do titulo, a direita. Configuracoes
        // de build moram no menu do topo do projeto.
        title.addView(UiLayout.flexSpacer(host.activity));
        View dots = UiButtons.compactIconButton(host.activity, "ellipsis-vertical",
                I18n.t("s348"), new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        showBuildQuickMenu(buildProject);
                    }
                });
        LinearLayout.LayoutParams dotsParams = UiLayout.lp(
                Theme.dp(host.activity, 40), Theme.dp(host.activity, 40));
        UiLayout.withMargins(host.activity, dotsParams, 0, 0, 0, 0);
        title.addView(dots, dotsParams);
        bar.addView(title, UiLayout.matchWrap());
        return bar;
    }

    /** Menu ⋮: ações rápidas do build. */
    public void showBuildQuickMenu(final Models.ProjectInfo buildProject) {
        final ProjectConfig config = buildProject.config;
        Dialogs.menu(host.activity, I18n.t("s348"),
                new String[]{
                        "Java " + config.javaVersion + I18n.t("s349"),
                        I18n.t("s_ui_mode") + config.buildModeLabel()
                                + I18n.t("s350")
                                + (config.isDebug() ? "Release" : "Debug"),
                        Prefs.installAfterBuild(host.activity)
                                ? I18n.t("s351")
                                : I18n.t("s352"),
                        I18n.t("s353"),
                        I18n.t("s_copy_log_summary"),
                        I18n.t("s354"),
                        I18n.t("s355")},
                new Runnable[]{
                        new Runnable() {
                            @Override public void run() {
                                Dialogs.menu(host.activity, I18n.t("s56"),
                                        new String[]{"Java 8", "Java 11",
                                                "Java 17", "Java 21"},
                                        new Runnable[]{
                                                javaVersionAction(buildProject, "8"),
                                                javaVersionAction(buildProject, "11"),
                                                javaVersionAction(buildProject, "17"),
                                                javaVersionAction(buildProject, "21")});
                            }
                        },
                        new Runnable() {
                            @Override public void run() {
                                config.buildMode = config.isDebug()
                                        ? com.opus.engine.ProjectConfig.MODE_RELEASE
                                        : com.opus.engine.ProjectConfig.MODE_DEBUG;
                                ProjectManager.saveConfig(buildProject);
                                host.activity.notice(I18n.t("s_ui_mode") + config.buildModeLabel()
                                        + I18n.t("s57"));
                                if (host.buildBuilt) {
                                    host.buildBox.removeAllViews();
                                    host.renderBuild();
                                }
                            }
                        },
                        new Runnable() {
                            @Override public void run() {
                                boolean next = !Prefs.installAfterBuild(host.activity);
                                Prefs.setInstallAfterBuild(host.activity, next);
                                host.activity.notice(next
                                        ? I18n.t("s356")
                                        : I18n.t("s357"));
                            }
                        },
                        new Runnable() {
                            @Override public void run() {
                                String text = host.buildConsole == null
                                        ? host.buildInstallBox.readSavedLog() : host.buildConsole.logText();
                                UiRows.copy(host.activity, I18n.t("s358"), text);
                            }
                        },
                        new Runnable() {
                            @Override public void run() {
                                String text = host.buildConsole == null
                                        ? host.buildInstallBox.readSavedLog() : host.buildConsole.logText();
                                UiRows.copy(host.activity, I18n.t("s358"),
                                        LogSummary.summarize(text));
                            }
                        },
                        new Runnable() {
                            @Override public void run() { cleanBuild(); }
                        },
                        new Runnable() {
                            @Override public void run() {
                                host.activity.runAsync(new Runnable() {
                                    @Override public void run() {
                                        com.opus.engine.Files.deleteRecursive(
                                                com.opus.engine.MavenSync
                                                        .cacheDir(host.activity));
                                        host.activity.notice(I18n.t("s79"));
                                    }
                                });
                            }
                        }});
    }

    public Runnable javaVersionAction(final Models.ProjectInfo buildProject,
                                       final String version) {
        return new Runnable() {
            @Override public void run() {
                buildProject.config.javaVersion = version;
                ProjectManager.saveConfig(buildProject);
                host.activity.notice("Java " + version + I18n.t("s57"));
                if (host.buildBuilt) {
                    host.buildBox.removeAllViews();
                    host.renderBuild();
                }
            }
        };
    }

    public void cleanBuild() {
        if (host.building) {
            host.activity.notice(I18n.t("s111"));
            return;
        }
        final Models.ProjectInfo target = host.project;
        host.activity.runAsync(new Runnable() {
            @Override public void run() {
                BuildEngine.clean(host.activity, target);
                host.activity.postUi(new Runnable() {
                    @Override public void run() {
                        if (host.sameProject(target)) {
                            host.lastApk = null;
                            host.buildLog.setLength(0);
                            if (host.buildConsole != null) {
                                host.buildConsole.setLogText("");
                            }
                            host.buildInstallBox.renderInstallBox(null);
                        }
                        host.activity.notice(I18n.t("s112"));
                    }
                });
            }
        });
    }
}
