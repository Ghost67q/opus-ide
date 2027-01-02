package com.opus.ide.core;

import android.app.Activity;
import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.Window;
import android.view.inputmethod.InputMethodManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import com.opus.engine.CrashLogger;
import com.opus.engine.InstallReceiver;
import com.opus.engine.Installer;
import com.opus.engine.Files;
import com.opus.engine.Models;
import com.opus.engine.Prefs;
import com.opus.engine.ProjectManager;
import com.opus.engine.ShizukuBridge;
import com.opus.engine.Toolchain;
import com.opus.engine.mcp.McpHost;
import com.opus.engine.mcp.McpManager;
import com.opus.ui.core.I18n;
import com.opus.ui.components.BottomNav;
import com.opus.ui.components.Dialogs;
import com.opus.ui.theme.Theme;
import com.opus.ui.core.Ui;
import java.io.File;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import com.opus.ide.screens.build.BuildSettingsScreen;
import com.opus.ide.screens.editor.EditorScreen;
import com.opus.ide.navigation.FlatNavButton;
import com.opus.ide.components.Help;
import com.opus.ide.screens.project.ProjectScreen;
import com.opus.ide.screens.projects.ProjectsScreen;
import com.opus.ide.screens.settings.SettingsScreen;
import com.opus.ui.core.UiLayout;

/** Idioma da IDE. */
public final class LanguageActions {

    public final MainActivity activity;

    public LanguageActions(MainActivity activity) {
        this.activity = activity;
    }

    /** Troca idioma e redesenha as telas sem recriar o app. */
    public void setLanguage(String code) {
        Prefs.setLanguage(activity, code);
        com.opus.ui.core.I18n.load(activity, code);
        // Notificações seguem o idioma na hora.
        KeepAliveService.refresh(activity);
        McpNotifications.refreshLanguage(activity);
        String screen = activity.currentScreen;
        activity.content.removeAllViews();
        activity.screenThemeVersions.clear();
        activity.projectsScreen = new ProjectsScreen(activity);
        activity.projectScreen = new ProjectScreen(activity);
        activity.editorScreen = new EditorScreen(activity);
        activity.settingsScreen = new SettingsScreen(activity);
        activity.buildSettingsScreen = new BuildSettingsScreen(activity);
        activity.addScreen(activity.projectsScreen.root());
        activity.addScreen(activity.projectScreen.root());
        activity.addScreen(activity.editorScreen.root());
        activity.addScreen(activity.settingsScreen.root());
        activity.addScreen(activity.buildSettingsScreen.root());
        int navIndex = activity.root.indexOfChild(activity.nav);
        android.view.ViewGroup.LayoutParams navParams =
                activity.nav.getLayoutParams();
        activity.root.removeView(activity.nav);
        activity.nav = new BottomNav(activity,
                new String[]{com.opus.ui.core.I18n.t("s_nav_projects"),
                        com.opus.ui.core.I18n.t("s_nav_settings")},
                new String[]{"layout-grid", "settings"},
                "settings".equals(screen) ? activity.TAB_SETTINGS : activity.TAB_PROJECTS,
                new BottomNav.Listener() {
                    @Override public void onSelect(int index) {
                        if (index == activity.TAB_PROJECTS) activity.showProjects();
                        else activity.showSettings();
                    }
                });
        activity.root.addView(activity.nav, navIndex, navParams);
        // O flat mora na raiz (camada flutuante), não no
        // conteúdo: remover/adicionar no content deixava o
        // botão antigo na tela, com idioma e tela velhos, e
        // o novo escondido embaixo dele.
        if (activity.flatNav != null
                && activity.flatNav.getParent()
                        instanceof android.view.ViewGroup) {
            ((android.view.ViewGroup) activity.flatNav.getParent())
                    .removeView(activity.flatNav);
        }
        activity.flatNav = activity.navTheme.createFlatNav();
        activity.root.addView(activity.flatNav,
                activity.navTheme.flatNavParams());
        activity.nav.bringToFront();
        activity.flatNav.bringToFront();
        activity.currentScreen = "";
        if ("project".equals(screen) && activity.currentProject != null) {
            activity.showProject(activity.currentProject);
        } else if ("settings".equals(screen)) {
            activity.showSettings();
            activity.settingsScreen.openCategory("language");
        } else {
            activity.showProjects();
        }
        activity.navTheme.applyThemeInPlace();
    }

    public void pickLanguageFile() {
        try {
            android.content.Intent intent = new android.content.Intent(
                    android.content.Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(android.content.Intent.CATEGORY_OPENABLE);
            intent.setType("application/json");
            activity.startActivityForResult(intent, 4712);
        } catch (Throwable t) {
            activity.notice(I18n.t("s661"));
        }
    }

    void importLanguage(android.net.Uri uri) {
        activity.runAsync(new Runnable() {
            @Override public void run() {
                try {
                    java.io.InputStream in = activity.getContentResolver()
                            .openInputStream(uri);
                    java.io.ByteArrayOutputStream buffer =
                            new java.io.ByteArrayOutputStream();
                    byte[] chunk = new byte[8192];
                    int read;
                    while ((read = in.read(chunk)) > 0) {
                        buffer.write(chunk, 0, read);
                    }
                    in.close();
                    final com.opus.ui.core.I18n.Language language =
                            com.opus.ui.core.I18n.importBundle(
                                    activity,
                                    new String(buffer.toByteArray(),
                                            "UTF-8"));
                    activity.postUi(new Runnable() {
                        @Override public void run() {
                            activity.notice(I18n.t("s662")
                                    + language.flag + " " + language.name);
                            setLanguage(language.code);
                        }
                    });
                } catch (final Throwable t) {
                    activity.notice(I18n.t("s663") + activity.messageOf(t));
                }
            }
        });
    }
}
