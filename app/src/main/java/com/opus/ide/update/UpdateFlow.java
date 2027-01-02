package com.opus.ide.update;

import android.content.Context;

import com.opus.engine.Prefs;
import com.opus.engine.update.UpdateChecker;
import com.opus.engine.update.UpdateDownloader;
import com.opus.engine.update.UpdateRelease;
import com.opus.ide.core.MainActivity;

/**
 * Checagem de update na tela inicial: uma vez por abertura,
 * rede fora do caminho da UI, falha em silencio e versao
 * recusada so volta depois de uma semana ou se sair outra.
 */
public final class UpdateFlow {

    private static final long DISMISS_QUIET_MS =
            7L * 24 * 60 * 60 * 1000;
    private static boolean checkedThisLaunch;

    private UpdateFlow() {}

    public static void checkOnHome(MainActivity activity) {
        UpdateDownloader.cleanStale(activity);
        if (checkedThisLaunch) return;
        checkedThisLaunch = true;
        final String installed = installedVersion(activity);
        if (installed.isEmpty()) return;
        new Thread(() -> {
            UpdateRelease release;
            try {
                release = UpdateChecker.check(installed);
            } catch (Exception offline) {
                return;
            }
            if (release == null || isDismissed(activity, release.tag)) {
                return;
            }
            activity.runOnUiThread(() -> {
                if (activity.isAlive() && activity.onProjectsScreen()) {
                    new UpdateDialog(activity, release, installed).show();
                }
            });
        }, "opus-update-check").start();
    }

    static void rememberDismissed(Context ctx, String tag) {
        Prefs.setUpdateDismissed(ctx, tag, System.currentTimeMillis());
    }

    private static boolean isDismissed(Context ctx, String tag) {
        return tag.equals(Prefs.updateDismissedTag(ctx))
                && System.currentTimeMillis()
                        - Prefs.updateDismissedAt(ctx)
                        < DISMISS_QUIET_MS;
    }

    private static String installedVersion(Context ctx) {
        try {
            String version = ctx.getPackageManager()
                    .getPackageInfo(ctx.getPackageName(), 0).versionName;
            return version == null ? "" : version;
        } catch (Exception e) {
            return "";
        }
    }
}
