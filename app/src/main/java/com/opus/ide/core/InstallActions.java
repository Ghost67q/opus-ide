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

/** Instalar, abrir e compartilhar APK. */
public final class InstallActions {

    public final MainActivity activity;

    public InstallActions(MainActivity activity) {
        this.activity = activity;
    }

    /** I18n.t("s240"): abre o app recem-instalado. */
    public void launchInstalledAppIfEnabled() {
        if (!Prefs.launchAfterInstall(activity)) return;
        // Package real do APK instalado (o config pode divergir
        // do manifest em projeto importado/editado); sem APK,
        // cai para o package do projeto atual.
        String fromApk = archivePackageName(activity.lastInstallApk);
        final String packageName = fromApk != null ? fromApk
                : activity.currentProject != null
                        ? activity.currentProject.config.packageName : null;
        if (packageName == null || packageName.isEmpty()) return;
        // O pacote pode demorar a aparecer apos instalar:
        // tenta algumas vezes resolvendo MAIN/LAUNCHER e
        // LEANBACK_LAUNCHER direto no PackageManager.
        final int[] attempt = {0};
        final Runnable[] retry = new Runnable[1];
        retry[0] = new Runnable() {
            @Override public void run() {
                attempt[0]++;
                android.content.Intent intent =
                        resolveLaunchIntent(packageName);
                if (intent != null) {
                    try {
                        intent.addFlags(android.content.Intent
                                .FLAG_ACTIVITY_NEW_TASK);
                        activity.startActivity(intent);
                        return;
                    } catch (Throwable ignored) {
                    }
                }
                if (attempt[0] < 12) {
                    activity.handler.postDelayed(retry[0], 700);
                } else {
                    activity.notice(I18n.t("s241") + packageName);
                }
            }
        };
        activity.handler.postDelayed(retry[0], 400);
    }

    android.content.Intent resolveLaunchIntent(
            String packageName) {
        android.content.pm.PackageManager pm = activity.getPackageManager();
        android.content.Intent intent =
                pm.getLaunchIntentForPackage(packageName);
        if (intent != null) return intent;
        intent = pm.getLeanbackLaunchIntentForPackage(packageName);
        if (intent != null) return intent;
        String[] categories = {
                android.content.Intent.CATEGORY_LAUNCHER,
                "android.intent.category.LEANBACK_LAUNCHER"};
        for (String category : categories) {
            android.content.Intent query =
                    new android.content.Intent(
                            android.content.Intent.ACTION_MAIN);
            query.addCategory(category);
            query.setPackage(packageName);
            java.util.List<android.content.pm.ResolveInfo> found =
                    pm.queryIntentActivities(query, 0);
            if (found != null && !found.isEmpty()) {
                android.content.pm.ActivityInfo info =
                        found.get(0).activityInfo;
                android.content.Intent launch =
                        new android.content.Intent(
                                android.content.Intent.ACTION_MAIN);
                launch.addCategory(category);
                launch.setComponent(
                        new android.content.ComponentName(
                                info.packageName, info.name));
                return launch;
            }
        }
        // Último recurso: activity inicial declarada no APK
        // instalado (MainActivity/HomeActivity/Launcher),
        // conferindo se ela existe e está exportada no aparelho.
        android.content.pm.PackageInfo archive = archiveInfo(activity.lastInstallApk);
        if (archive != null && archive.activities != null
                && packageName.equals(archive.packageName)) {
            for (android.content.pm.ActivityInfo info
                    : archive.activities) {
                String name = info.name == null ? "" : info.name;
                if (!name.endsWith("MainActivity")
                        && !name.endsWith("HomeActivity")
                        && !name.endsWith("LauncherActivity")) {
                    continue;
                }
                try {
                    android.content.pm.ActivityInfo installed =
                            pm.getActivityInfo(
                                    new android.content.ComponentName(
                                            packageName, name), 0);
                    if (installed != null && installed.exported
                            && installed.enabled) {
                        android.content.Intent launch =
                                new android.content.Intent(
                                        android.content.Intent.ACTION_MAIN);
                        launch.addCategory(
                                android.content.Intent.CATEGORY_LAUNCHER);
                        launch.setComponent(
                                new android.content.ComponentName(
                                        packageName, name));
                        return launch;
                    }
                } catch (Throwable ignored) {}
            }
        }
        return null;
    }

    android.content.pm.PackageInfo archiveInfo(File apk) {
        if (apk == null || !apk.isFile()) return null;
        try {
            return activity.getPackageManager().getPackageArchiveInfo(
                    apk.getAbsolutePath(),
                    android.content.pm.PackageManager.GET_ACTIVITIES);
        } catch (Throwable ignored) {
            return null;
        }
    }

    String archivePackageName(File apk) {
        android.content.pm.PackageInfo info = archiveInfo(apk);
        return info == null ? null : info.packageName;
    }

    public void installApk(final File apk) {
        if (apk == null || !apk.isFile()) {
            activity.notice(I18n.t("s243"));
            return;
        }
        activity.lastInstallApk = apk;
        String method = Prefs.installMethod(activity);
        boolean shizukuReady = ShizukuBridge.isBinderAlive()
                && ShizukuBridge.hasPermission();
        if (Prefs.METHOD_SHIZUKU.equals(method) && shizukuReady) {
            installWithShizuku(apk, false);
        } else if (Prefs.METHOD_AUTO.equals(method) && shizukuReady) {
            installWithShizuku(apk, true);
        } else if (Prefs.METHOD_SHIZUKU.equals(method)) {
            Dialogs.confirm(activity, I18n.t("s244"),
                    ShizukuBridge.statusText(activity)
                            + I18n.t("s245"),
                    I18n.t("s658"),
                    new Runnable() {
                        @Override public void run() { installWithSession(apk); }
                    });
        } else {
            installWithSession(apk);
        }
    }

    public void installWithShizuku(final File apk, final boolean fallbackToSession) {
        if (apk == null || !apk.isFile()) {
            activity.notice(I18n.t("s243"));
            return;
        }
        activity.lastInstallApk = apk;
        activity.notice(I18n.t("s_ui_installing_via_shizuku"));
        // O APK gerado fica na pasta privada do app, que o shell do
        // Shizuku não lê. Copia para uma pasta legível antes do pm install.
        activity.runAsync(new Runnable() {
            @Override public void run() {
                File staged = apk;
                try {
                    String privatePath = activity.getFilesDir().getCanonicalPath();
                    if (apk.getCanonicalPath().startsWith(privatePath)) {
                        File dir = new File(activity.getExternalFilesDir(null), "install");
                        if (!dir.exists()) dir.mkdirs();
                        staged = new File(dir, apk.getName());
                        Files.copy(apk, staged);
                    }
                } catch (Throwable ignored) {}
                final File installFile = staged;
                activity.postUi(new Runnable() {
                    @Override public void run() {
                        installWithShizukuFile(installFile, fallbackToSession);
                    }
                });
            }
        });
    }

    void installWithShizukuFile(final File apk,
                                        final boolean fallbackToSession) {
        ShizukuBridge.installSilently(activity, apk.getAbsolutePath(),
                new ShizukuBridge.InstallCallback() {
                    @Override
                    public void onResult(final boolean ok, final String message) {
                        activity.postUi(new Runnable() {
                            @Override public void run() {
                                if (ok) {
                                    activity.notice(I18n.t("s_ui_installed_via_shizuku"));
                                    launchInstalledAppIfEnabled();
                                } else if (fallbackToSession) {
                                    activity.notice(I18n.t("s659"));
                                    installWithSession(apk);
                                } else {
                                    Dialogs.confirm(activity,
                                            I18n.t("s_ui_shizuku_failed"), message
                                                    + I18n.t("s660"),
                                            I18n.t("s658"),
                                            new Runnable() {
                                                @Override public void run() {
                                                    installWithSession(apk);
                                                }
                                            });
                                }
                            }
                        });
                    }
                });
    }

    public void installWithSession(final File apk) {
        if (apk == null || !apk.isFile()) {
            activity.notice(I18n.t("s243"));
            return;
        }
        activity.lastInstallApk = apk;
        if (!Installer.canRequestInstalls(activity)) {
            Dialogs.confirm(activity, I18n.t("s246"),
                    I18n.t("s247")
                            + I18n.t("s248"),
                    I18n.t("s229"),
                    new Runnable() {
                        @Override public void run() {
                            try {
                                Installer.openInstallPermissionSettings(activity);
                            } catch (Throwable t) {
                                activity.notice(I18n.t("s127") + activity.messageOf(t));
                            }
                        }
                    });
            return;
        }
        // Copiar o APK para a sessão pode demorar: fora da tela.
        activity.runAsync(new Runnable() {
            @Override public void run() {
                try {
                    Installer.installWithSession(activity, apk);
                    activity.notice(I18n.t("s_ui_installing_via_android"));
                } catch (Throwable t) {
                    activity.notice(I18n.t("s249") + activity.messageOf(t));
                }
            }
        });
    }

    public void openApk(File apk) {
        try {
            Installer.openApk(activity, apk);
        } catch (Throwable t) {
            activity.notice(activity.messageOf(t));
        }
    }

    public void shareApk(File apk) {
        try {
            Installer.shareApk(activity, apk);
        } catch (Throwable t) {
            activity.notice(activity.messageOf(t));
        }
    }


}
