package com.opus.ide.core;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;

import com.opus.engine.Prefs;
import com.opus.ui.core.I18n;

import java.io.File;

/**
 * Notificações de build.
 *
 * Dentro do app: nada (a barra da tela de build basta).
 * Saiu do app com build rodando: notificação com a barra
 * de progresso e a etapa atual. Voltou: a notificação some.
 * Build terminou fora do app: a notificação vira o resumo
 * do aplicativo gerado e tocar nela instala do jeito
 * configurado (e abre, se "instalar e iniciar" estiver
 * ligado — quem instala/abre é o MainActivity).
 */
public final class BuildNotifications {

    public static final String EXTRA_ACTION = "opus.build.action";
    public static final String ACTION_OPEN_BUILD = "open-build";
    public static final String ACTION_INSTALL = "install";
    public static final String EXTRA_APK = "opus.build.apk";

    private static final int ID_PROGRESS = 4101;
    private static final int ID_DONE = 4102;
    private static final String CHANNEL_PROGRESS = "build-progress";
    private static final String CHANNEL_DONE = "build-done";

    private final Context ctx;
    private boolean foreground = true;
    private boolean building;
    private String projectName = "";
    private String step = "";
    private int percent;
    private File doneApk;
    private String doneTitle = "";
    private String doneText = "";
    private boolean doneIsError;

    public BuildNotifications(Context ctx) {
        this.ctx = ctx.getApplicationContext();
        ensureChannels();
    }

    private boolean enabled() {
        if (!Prefs.buildNotifications(ctx)) return false;
        if (android.os.Build.VERSION.SDK_INT >= 33
                && ctx.checkSelfPermission(
                        android.Manifest.permission.POST_NOTIFICATIONS)
                        != android.content.pm.PackageManager
                                .PERMISSION_GRANTED) {
            return false;
        }
        return true;
    }

    private NotificationManager manager() {
        return (NotificationManager) ctx.getSystemService(
                Context.NOTIFICATION_SERVICE);
    }

    private void ensureChannels() {
        if (android.os.Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = manager();
        if (nm == null) return;
        NotificationChannel progress = new NotificationChannel(
                CHANNEL_PROGRESS, I18n.t("s_notif_channel_progress"),
                NotificationManager.IMPORTANCE_LOW);
        progress.setShowBadge(false);
        nm.createNotificationChannel(progress);
        NotificationChannel done = new NotificationChannel(
                CHANNEL_DONE, I18n.t("s_notif_channel_done"),
                NotificationManager.IMPORTANCE_DEFAULT);
        nm.createNotificationChannel(done);
    }

    private int smallIcon(boolean done) {
        int id = ctx.getResources().getIdentifier(
                "ic_launcher", "drawable", ctx.getPackageName());
        if (id != 0) return id;
        return done ? android.R.drawable.stat_sys_download_done
                : android.R.drawable.stat_sys_download;
    }

    private PendingIntent openIntent(String action, File apk) {
        Intent intent = new Intent(ctx, MainActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        intent.putExtra(EXTRA_ACTION, action);
        if (apk != null) intent.putExtra(EXTRA_APK, apk.getAbsolutePath());
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (android.os.Build.VERSION.SDK_INT >= 23) {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }
        return PendingIntent.getActivity(ctx,
                ACTION_INSTALL.equals(action) ? 2 : 1, intent, flags);
    }

    // ---------- ciclo de vida do app ----------

    public void setForeground(boolean foreground) {
        this.foreground = foreground;
        if (foreground) {
            // Voltou: some a notificação, acompanha na tela.
            cancelAll();
            doneApk = null;
        } else if (building) {
            postProgress();
        } else if (doneApk != null || doneIsError) {
            postDone();
        }
    }

    public boolean isForeground() { return foreground; }

    // ---------- eventos do build ----------

    public void onBuildStarted(String projectName) {
        building = true;
        this.projectName = projectName == null ? "" : projectName;
        step = I18n.t("s341");
        percent = 2;
        doneApk = null;
        doneIsError = false;
        if (!foreground) postProgress();
    }

    public void onProgress(String step, float fraction) {
        if (!building) return;
        boolean stepChanged = step != null && !step.isEmpty()
                && !step.equals(this.step);
        if (step != null && !step.isEmpty()) this.step = step;
        // Fracao negativa = indeterminado (Gradle nao sabe
        // o total de tarefas): barra indeterminada com o
        // rotulo da tarefa atual, sem percentual inventado.
        int next = fraction < 0 ? -1 : Math.max(0,
                Math.min(100, Math.round(fraction * 100f)));
        if (next == percent && !stepChanged && !foreground) {
            // Mesmo percentual e rotulo: não reposta à toa.
            return;
        }
        percent = next;
        if (!foreground) postProgress();
    }

    /**
     * Build ok. Retorna true se a instalação deve esperar o
     * toque na notificação (fora do app + notificações
     * ligadas); false para seguir o fluxo normal na tela.
     */
    public boolean onBuildFinished(File apk, String appName, String packageName,
                            String versionName, long durationMs) {
        building = false;
        cancel(ID_PROGRESS);
        doneApk = apk;
        doneIsError = false;
        doneTitle = appName + " " + I18n.t("s_notif_done_title");
        StringBuilder text = new StringBuilder();
        if (packageName != null && !packageName.isEmpty()) {
            text.append(packageName);
        }
        if (versionName != null && !versionName.isEmpty()) {
            if (text.length() > 0) text.append(" · ");
            text.append("v").append(versionName);
        }
        if (apk != null) {
            if (text.length() > 0) text.append(" · ");
            text.append(String.format(java.util.Locale.US, "%.1f MB",
                    apk.length() / 1048576f));
        }
        text.append(" · ").append(String.format(java.util.Locale.US,
                "%.1fs", durationMs / 1000f));
        text.append("\n").append(I18n.t(Prefs.launchAfterInstall(ctx)
                ? "s_notif_tap_install_open" : "s_notif_tap_install"));
        doneText = text.toString();
        if (!foreground && enabled()) {
            postDone();
            return true;
        }
        return false;
    }

    public void onBuildFailed(String message) {
        building = false;
        cancel(ID_PROGRESS);
        doneApk = null;
        doneIsError = true;
        doneTitle = projectName + " " + I18n.t("s_notif_failed_title");
        doneText = message == null ? "" : message;
        if (!foreground) postDone();
    }

    // ---------- postagem ----------

    private void postProgress() {
        if (!enabled()) return;
        NotificationManager nm = manager();
        if (nm == null) return;
        Notification.Builder builder = builder(CHANNEL_PROGRESS);
        builder.setSmallIcon(smallIcon(false))
                .setContentTitle(projectName + " · "
                        + I18n.t("s_notif_building"))
                .setContentText(percent < 0 ? step
                        : step + " · " + percent + "%")
                .setProgress(100, Math.max(0, percent),
                        percent < 0)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(openIntent(ACTION_OPEN_BUILD, null));
        nm.notify(ID_PROGRESS, builder.build());
    }

    private void postDone() {
        if (!enabled()) return;
        NotificationManager nm = manager();
        if (nm == null) return;
        Notification.Builder builder = builder(CHANNEL_DONE);
        builder.setSmallIcon(smallIcon(true))
                .setContentTitle(doneTitle)
                .setContentText(doneText)
                .setStyle(new Notification.BigTextStyle()
                        .bigText(doneText))
                .setAutoCancel(true)
                .setContentIntent(doneIsError
                        ? openIntent(ACTION_OPEN_BUILD, null)
                        : openIntent(ACTION_INSTALL, doneApk));
        nm.notify(ID_DONE, builder.build());
    }

    private Notification.Builder builder(String channel) {
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            return new Notification.Builder(ctx, channel);
        }
        return new Notification.Builder(ctx);
    }

    private void cancel(int id) {
        NotificationManager nm = manager();
        if (nm != null) nm.cancel(id);
    }

    public void cancelAll() {
        cancel(ID_PROGRESS);
        cancel(ID_DONE);
    }
}
