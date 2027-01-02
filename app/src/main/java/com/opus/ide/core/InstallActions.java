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
import com.opus.engine.InstallFailure;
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
    private boolean shizukuInFlight;
    private File pendingSessionApk;
    private long pendingSessionAt;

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
                    android.content.pm.PackageManager.GET_ACTIVITIES
                            | android.content.pm.PackageManager.GET_META_DATA);
        } catch (Throwable ignored) {
            return null;
        }
    }

    String archivePackageName(File apk) {
        android.content.pm.PackageInfo info = archiveInfo(apk);
        return info == null ? null : info.packageName;
    }

    public void installApk(final File apk) {
        if (!precheck(apk)) return;
        activity.lastInstallApk = apk;
        String method = Prefs.installMethod(activity);
        if (Prefs.METHOD_SESSION.equals(method)) {
            installWithSession(apk);
            return;
        }
        boolean explicit = Prefs.METHOD_SHIZUKU.equals(method);
        if (!ShizukuBridge.isBinderAlive()) {
            if (explicit) {
                Dialogs.confirm(activity, I18n.t("s244"),
                        ShizukuBridge.statusText(activity)
                                + I18n.t("s245"),
                        I18n.t("s658"),
                        new Runnable() {
                            @Override public void run() {
                                installWithSession(apk);
                            }
                        });
            } else {
                installWithSession(apk);
            }
            return;
        }
        if (ShizukuBridge.hasPermission()) {
            installWithShizuku(apk, !explicit);
            return;
        }
        // Shizuku rodando sem permissao: pede agora, em vez
        // de cair calado ou ficar tentando. Negou, nativo.
        activity.notice(I18n.t("s_install_shizuku_permission"));
        ShizukuBridge.requestPermission(activity,
                new ShizukuBridge.PermissionCallback() {
                    @Override public void onResult(boolean granted) {
                        activity.postUi(new Runnable() {
                            @Override public void run() {
                                if (granted) {
                                    installWithShizuku(
                                            apk, !explicit);
                                } else {
                                    activity.notice(I18n.t(
                                            "s_install_shizuku_denied"));
                                    installWithSession(apk);
                                }
                            }
                        });
                    }
                });
    }

    /**
     * Situacao que nenhum instalador resolve: avisa a causa
     * exata antes de tentar, sem loop e sem falso sucesso.
     */
    boolean precheck(File apk) {
        if (apk == null || !apk.isFile() || apk.length() == 0) {
            activity.notice(I18n.t("s243"));
            return false;
        }
        android.content.pm.PackageInfo archive = archiveInfo(apk);
        if (archive == null || archive.packageName == null) {
            activity.notice(I18n.t("s_install_invalid_apk"));
            return false;
        }
        if (archive.splitNames != null
                && archive.splitNames.length > 0) {
            activity.notice(I18n.t("s_install_split_missing"));
            return false;
        }
        if (archive.applicationInfo != null
                && archive.applicationInfo.minSdkVersion
                        > android.os.Build.VERSION.SDK_INT) {
            activity.notice(I18n.t("s_install_sdk_newer"));
            return false;
        }
        if (!abiCompatible(apk)) {
            activity.notice(I18n.t("s_install_abi_mismatch"));
            return false;
        }
        try {
            long free = new android.os.StatFs(
                    activity.getFilesDir().getAbsolutePath())
                    .getAvailableBytes();
            if (free < apk.length()) {
                activity.notice(I18n.t("s_install_no_storage"));
                return false;
            }
        } catch (Throwable ignored) {}
        return true;
    }

    private boolean abiCompatible(File apk) {
        boolean hasNative = false;
        java.util.zip.ZipFile zip = null;
        try {
            zip = new java.util.zip.ZipFile(apk);
            java.util.Enumeration<? extends java.util.zip.ZipEntry>
                    entries = zip.entries();
            while (entries.hasMoreElements()) {
                String name = entries.nextElement().getName();
                if (!name.startsWith("lib/")
                        || !name.endsWith(".so")) continue;
                hasNative = true;
                String abi = name.substring(4,
                        name.indexOf('/', 4));
                for (String supported
                        : android.os.Build.SUPPORTED_ABIS) {
                    if (supported.equals(abi)) return true;
                }
            }
        } catch (Throwable ignored) {
            return true;
        } finally {
            if (zip != null) {
                try { zip.close(); } catch (Throwable ignored) {}
            }
        }
        return !hasNative;
    }

    /** Sucesso so com a versao do APK presente no aparelho. */
    boolean verifyInstalled(File apk) {
        android.content.pm.PackageInfo archive = archiveInfo(apk);
        if (archive == null || archive.packageName == null) {
            return false;
        }
        try {
            android.content.pm.PackageInfo installed = activity
                    .getPackageManager().getPackageInfo(
                            archive.packageName, 0);
            long want = android.os.Build.VERSION.SDK_INT >= 28
                    ? archive.getLongVersionCode()
                    : archive.versionCode;
            long got = android.os.Build.VERSION.SDK_INT >= 28
                    ? installed.getLongVersionCode()
                    : installed.versionCode;
            return want == got;
        } catch (Throwable t) {
            return false;
        }
    }

    public void installWithShizuku(final File apk,
            final boolean fallbackToSession) {
        if (!precheck(apk)) return;
        if (shizukuInFlight) {
            activity.notice(I18n.t("s_install_in_progress"));
            return;
        }
        shizukuInFlight = true;
        activity.lastInstallApk = apk;
        activity.notice(I18n.t("s_ui_installing_via_shizuku"));
        activity.runAsync(new Runnable() {
            @Override public void run() {
                File staged = apk;
                try {
                    String privatePath = activity.getFilesDir()
                            .getCanonicalPath();
                    if (apk.getCanonicalPath()
                            .startsWith(privatePath)) {
                        File dir = new File(activity
                                .getExternalFilesDir(null),
                                "install");
                        if (!dir.exists()) dir.mkdirs();
                        staged = new File(dir, apk.getName());
                        Files.copy(apk, staged);
                    }
                } catch (Throwable ignored) {}
                final File installFile = staged;
                activity.postUi(new Runnable() {
                    @Override public void run() {
                        installWithShizukuFile(
                                installFile, fallbackToSession);
                    }
                });
            }
        });
    }

    void installWithShizukuFile(final File apk,
            final boolean fallbackToSession) {
        ShizukuBridge.installSilently(activity,
                apk.getAbsolutePath(),
                new ShizukuBridge.InstallCallback() {
                    @Override
                    public void onResult(final boolean ok,
                            final String message) {
                        activity.postUi(new Runnable() {
                            @Override public void run() {
                                shizukuInFlight = false;
                                if (ok && verifyInstalled(apk)) {
                                    activity.notice(I18n.t(
                                            "s_ui_installed_via_shizuku"));
                                    launchInstalledAppIfEnabled();
                                    return;
                                }
                                String detail = ok
                                        ? I18n.t("s_install_not_verified")
                                        : message;
                                InstallFailure.Kind kind =
                                        InstallFailure.classify(detail);
                                // Erro do canal: nativo direto,
                                // sem dialog e sem repetir Shizuku.
                                if (InstallFailure
                                        .fallbackUseful(kind)) {
                                    activity.notice(I18n.t("s659")
                                            + " (" + kind.name() + ")");
                                    installWithSession(apk);
                                    return;
                                }
                                // Erro do pacote: nativo repete
                                // igual, entao causa + proximo
                                // passo, com nativo opcional.
                                Dialogs.confirm(activity,
                                        I18n.t("s_ui_shizuku_failed"),
                                        detail + "\n\n"
                                                + nextStep(kind)
                                                + I18n.t("s660"),
                                        I18n.t("s658"),
                                        new Runnable() {
                                            @Override public void run() {
                                                installWithSession(apk);
                                            }
                                        });
                            }
                        });
                    }
                });
    }

    private String nextStep(InstallFailure.Kind kind) {
        switch (kind) {
            case SIGNATURE:
                return I18n.t("s_install_next_signature");
            case DOWNGRADE:
                return I18n.t("s_install_next_downgrade");
            case CONFLICT:
                return I18n.t("s_install_next_conflict");
            case INCOMPATIBLE:
                return I18n.t("s_install_next_incompatible");
            case STORAGE:
                return I18n.t("s_install_next_storage");
            case INVALID_APK:
                return I18n.t("s_install_next_invalid");
            case BLOCKED:
            case CANCELLED:
                return I18n.t("s_install_next_blocked");
            default:
                return I18n.t("s_install_next_unknown");
        }
    }

    /** Voltou das configuracoes: retoma a instalacao pedida. */
    public void resumePendingInstall() {
        if (pendingSessionApk == null) return;
        if (System.currentTimeMillis() - pendingSessionAt
                > 10 * 60 * 1000L) {
            pendingSessionApk = null;
            return;
        }
        if (!Installer.canRequestInstalls(activity)) return;
        File apk = pendingSessionApk;
        pendingSessionApk = null;
        installWithSession(apk);
    }

    public void installWithSession(final File apk) {
        if (!precheck(apk)) return;
        activity.lastInstallApk = apk;
        if (!Installer.canRequestInstalls(activity)) {
            pendingSessionApk = apk;
            pendingSessionAt = System.currentTimeMillis();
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
