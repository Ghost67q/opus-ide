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

/** Permissões iniciais da IDE. */
public final class PermissionFlow {

    public final MainActivity activity;

    public PermissionFlow(MainActivity activity) {
        this.activity = activity;
    }

    /**
     * Primeira abertura: pede todas as permissões iniciais em cadeia —
     * notificações, acesso a todos os arquivos (pasta activity.root no storage),
     * instalar aplicativos e Shizuku. Cada passo é salvo, então voltar
     * das configurações do Android continua de onde parou.
     */
    void continueInitialPermissions() {
        if (!activity.isAlive()) return;
        int step = Prefs.initialPermissionStep(activity);
        if (step >= 5) return;
        if (step == 0) {
            Prefs.setInitialPermissionStep(activity, 1);
            Dialogs.confirm(activity, I18n.t("s217"),
                    I18n.t("s218")
                            + I18n.t("s219")
                            + I18n.t("s220")
                            + I18n.t("s221")
                            + I18n.t("s222")
                            + I18n.t("s223")
                            + I18n.t("s224"),
                    I18n.t("s_ui_continue"), new Runnable() {
                        @Override public void run() {
                            continueInitialPermissions();
                        }
                    });
            return;
        }
        if (step == 1) {
            Prefs.setInitialPermissionStep(activity, 2);
            if (android.os.Build.VERSION.SDK_INT >= 33
                    && activity.checkSelfPermission(
                            android.Manifest.permission.POST_NOTIFICATIONS)
                    != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                activity.requestPermissions(new String[]{
                        android.Manifest.permission.POST_NOTIFICATIONS}, 100);
            } else {
                continueInitialPermissions();
            }
            return;
        }
        if (step == 2) {
            Prefs.setInitialPermissionStep(activity, 3);
            if (!ProjectManager.hasAllFilesAccess()) {
                activity.awaitingPermissionSettings = true;
                Dialogs.confirm(activity, I18n.t("s225"),
                        I18n.t("s226")
                                + "storage (" + ProjectManager.configuredRoot(activity)
                                .getAbsolutePath() + I18n.t("s227")
                                + I18n.t("s228"),
                        I18n.t("s229"), new Runnable() {
                            @Override public void run() {
                                openAllFilesSettings();
                            }
                        });
            } else {
                continueInitialPermissions();
            }
            return;
        }
        if (step == 3) {
            Prefs.setInitialPermissionStep(activity, 4);
            if (!Installer.canRequestInstalls(activity)) {
                activity.awaitingPermissionSettings = true;
                Dialogs.confirm(activity, I18n.t("s230"),
                        I18n.t("s231")
                                + I18n.t("s657"),
                        I18n.t("s229"), new Runnable() {
                            @Override public void run() {
                                try {
                                    Installer.openInstallPermissionSettings(
                                            activity);
                                } catch (Throwable t) {
                                    activity.notice(activity.messageOf(t));
                                }
                            }
                        });
            } else {
                continueInitialPermissions();
            }
            return;
        }
        // step == 4: Shizuku — pede só com toque do usuário, nunca
        // automático ao abrir (era caminho de fechamento da IDE).
        Prefs.setInitialPermissionStep(activity, 5);
        if (ShizukuBridge.isBinderAlive() && !ShizukuBridge.hasPermission()) {
            Dialogs.confirm(activity, I18n.t("s232"),
                    I18n.t("s233")
                            + I18n.t("s234"),
                    I18n.t("s_ui_authorize"), new Runnable() {
                        @Override public void run() {
                            requestShizukuPermission();
                        }
                    });
        } else {
            activity.notice(I18n.t("s235"));
            activity.refreshProjects();
        }
    }

    void requestShizukuPermission() {
        ShizukuBridge.requestPermission(activity,
                new ShizukuBridge.PermissionCallback() {
                    @Override public void onResult(final boolean granted) {
                        activity.postUi(new Runnable() {
                            @Override public void run() {
                                activity.notice(granted
                                        ? I18n.t("s_ui_shizuku_authorized_ide_ready")
                                        : I18n.t("s236")
                                        + I18n.t("s237"));
                                activity.refreshProjects();
                                if ("settings".equals(activity.currentScreen)) {
                                    activity.settingsScreen.refreshDynamic();
                                }
                            }
                        });
                    }
                });
    }

    void openAllFilesSettings() {
        try {
            android.content.Intent intent;
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                intent = new android.content.Intent(
                        android.provider.Settings
                                .ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        android.net.Uri.parse("package:" + activity.getPackageName()));
            } else {
                intent = new android.content.Intent(
                        android.provider.Settings
                                .ACTION_APPLICATION_DETAILS_SETTINGS,
                        android.net.Uri.parse("package:" + activity.getPackageName()));
            }
            activity.startActivity(intent);
        } catch (Throwable t) {
            activity.notice(I18n.t("s127") + activity.messageOf(t));
        }
    }
}
