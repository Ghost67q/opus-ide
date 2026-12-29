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
import com.opus.ui.core.UiStyle;
import com.opus.ui.core.UiLayout;

/** Navegação e tema da janela principal. */
public final class NavThemeController {

    public final MainActivity activity;

    public NavThemeController(MainActivity activity) {
        this.activity = activity;
    }

    void applyWindowTheme() {
        Window window = activity.getWindow();
        if (window == null) return;
        window.setStatusBarColor(Theme.BG);
        window.setNavigationBarColor(Theme.SURFACE);
        if (android.os.Build.VERSION.SDK_INT >= 23) {
            int flags = window.getDecorView().getSystemUiVisibility();
            if (Theme.isLight()) {
                flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            } else {
                flags &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            }
            window.getDecorView().setSystemUiVisibility(flags);
        }
    }

    /**
     * Troca o tema repintando tudo o que já existe:
     * nenhuma tela é reconstruída e a Activity não recria.
     */
    /**
     * Nova escala exige remontar as telas nos novos tamanhos,
     * mas volta para a tela de onde o usuário estava.
     */
    public void applyUiScale(String restore) {
        com.opus.ui.core.I18n.load(activity, Prefs.language(activity));
        Theme.setUiScale(Prefs.uiScalePercent(activity) / 100f);
        activity.getSharedPreferences("opus_ide", android.content.Context.MODE_PRIVATE).edit()
                .putString("ui_restore", restore).commit();
        activity.recreate();
    }


    /** Botão flutuante da NavBar flat, sobre o conteúdo. */
    FlatNavButton createFlatNav() {
        FlatNavButton button = new FlatNavButton(activity,
                new FlatNavButton.Listener() {
                    @Override public void onCreateProject() {
                        activity.showProjects();
                        activity.projectsScreen.dialogs.showCreateDialog();
                    }
                    @Override public void onProjects() {
                        activity.showProjects();
                    }
                    @Override public void onSettings() {
                        activity.showSettings();
                    }
                });
        button.setVisibility(View.GONE);
        return button;
    }

    FrameLayout.LayoutParams flatNavParams() {
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT);
        params.gravity = android.view.Gravity.BOTTOM
                | android.view.Gravity.END;
        params.rightMargin = Theme.dp(activity, 18);
        params.bottomMargin = Theme.dp(activity, 22);
        return params;
    }

    public void applyNavStyle() {
        String style = Prefs.navStyle(activity);
        boolean flat = "flat".equals(style);
        com.opus.ui.theme.Theme.glassOpacity = Prefs.glassOpacity(activity);
        com.opus.ui.theme.Theme.glassBlur = Prefs.glassBlur(activity);
        // Exclusivo de verdade: flat mostra só a bolinha, os
        // outros estilos só a barra — e nenhum dos dois nas
        // telas sem navegação (projeto, editor, build).
        boolean show = activity.navForScreen;
        if (activity.flatNav != null) {
            activity.flatNav.setVisibility(
                    flat && show ? View.VISIBLE : View.GONE);
            if (!flat || !show) activity.flatNav.hideOptions();
            activity.flatNav.setCurrentScreen(
                    activity.currentScreen);
        }
        // A navegação flutua sobre o conteúdo, sem box de
        // fundo atrás. O respiro do fim da lista fica
        // DENTRO da rolagem de cada tela com navegação
        // (padding inferior do ScrollView, sem recorte):
        // a tela ocupa a altura toda, o conteúdo passa
        // atrás da barra/bolinha e nenhuma área segura
        // pintada aparece no arrasto. Encolher o conteúdo
        // com padding cortava o card reto e pintava a
        // faixa embaixo — era o box dos prints.
        if (activity.content != null) {
            activity.content.setPadding(0, 0, 0, 0);
            activity.content.setBackgroundColor(
                    android.graphics.Color.TRANSPARENT);
        }
        int spaceDp = 0;
        if (show && flat) {
            spaceDp = FlatNavButton.CONTENT_BOTTOM_SPACE_DP;
        } else if (show) {
            spaceDp = 96;
        }
        int space = Theme.dp(activity, spaceDp);
        View[] navScreens = {
                activity.projectsScreen.root(),
                activity.settingsScreen.root()};
        for (View screen : navScreens) {
            if (screen == null) continue;
            screen.setPadding(0, 0, 0, space);
            if (screen instanceof android.view.ViewGroup) {
                ((android.view.ViewGroup) screen)
                        .setClipToPadding(false);
            }
        }
        if (activity.flatNav != null) {
            activity.flatNav.bringToFront();
        }
        if (activity.nav == null) return;
        activity.nav.setVisibility(
                !flat && show ? View.VISIBLE : View.GONE);
        FrameLayout.LayoutParams params =
                new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.WRAP_CONTENT);
        params.gravity = android.view.Gravity.BOTTOM;
        params.leftMargin = Theme.dp(activity, 16);
        params.rightMargin = Theme.dp(activity, 16);
        params.bottomMargin = Theme.dp(activity, 14);
        activity.nav.setLayoutParams(params);
        activity.nav.bringToFront();
        activity.nav.applyNavStyle();
    }

    public void applyThemeInPlace() {
        Theme.apply(activity, Prefs.themeMode(activity), Prefs.accent(activity),
                Prefs.accentTonePrimary(activity),
                Prefs.accentToneSecondary(activity));
        applyWindowTheme();
        activity.themeVersion++;
        final int version = activity.themeVersion;
        // Raiz/fundo geral tambem repinta (antes ficava a cor
        // antiga atras das telas).
        if (activity.root != null) UiStyle.applyStyle(activity.root);
        if (activity.content != null) {
            // Transparente: quem pinta o fundo é a raiz; o
            // conteúdo não pode pintar a área atrás da
            // navegação flutuante.
            activity.content.setBackgroundColor(
                    android.graphics.Color.TRANSPARENT);
        }
        View visible = visibleScreenRoot();
        if (visible != null) {
            UiStyle.applyTheme(visible);
            activity.screenThemeVersions.put(visible, version);
        }
        activity.nav.applyTheme();
        if (activity.flatNav != null) UiStyle.applyTheme(activity.flatNav);
        applyNavStyle();
        // Telas ocultas repintam logo depois, uma por vez no
        // idle: tema 100% propagado sem travar a troca.
        final View[] roots = {activity.projectsScreen.root(),
                activity.projectScreen.root(), activity.editorScreen.root(),
                activity.settingsScreen.root(), activity.buildSettingsScreen.root()};
        for (final View screenRoot : roots) {
            if (screenRoot == visible) continue;
            activity.handler.post(new Runnable() {
                @Override public void run() {
                    if (version != activity.themeVersion) return;
                    UiStyle.applyTheme(screenRoot);
                    activity.screenThemeVersions.put(screenRoot, version);
                }
            });
        }
        // Lista de arquivos: força o rebind das linhas visíveis,
        // que repintam fundo e textos no tema novo ao reutilizar.
        if (activity.projectScreen != null
                && activity.projectScreen.fileAdapter != null) {
            activity.projectScreen.fileAdapter.notifyDataSetChanged();
        }
    }

    View visibleScreenRoot() {
        View[] roots = {activity.projectsScreen.root(), activity.projectScreen.root(),
                activity.editorScreen.root(), activity.settingsScreen.root(),
                activity.buildSettingsScreen.root()};
        for (View rootView : roots) {
            if (rootView.getVisibility() == View.VISIBLE) return rootView;
        }
        return null;
    }
}
