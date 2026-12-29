package com.opus.ide.core;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

import com.opus.engine.GithubImport;
import com.opus.engine.Models;
import com.opus.ui.core.I18n;

/**
 * Clone do GitHub em segundo plano de verdade.
 *
 * Serviço foreground (dataSync): sair da tela ou do app não
 * encerra o clone. Executa a fila do CloneJobs um job por
 * vez, publica o progresso na notificação e para sozinho
 * quando a fila esvazia. Sucesso/erro fora do app viram
 * notificação tocável; dentro do app quem avisa é a tela.
 */
public final class CloneService extends Service {

    public static final String ACTION_CANCEL = "opus.clone.cancel";
    public static final String EXTRA_JOB_ID = "opus.clone.job";

    private static final int ID_PROGRESS = 4201;
    private static final int ID_DONE = 4202;
    private static final String CHANNEL_PROGRESS = "clone-progress";
    private static final String CHANNEL_DONE = "clone-done";
    private static final long NOTIF_THROTTLE_MS = 400;

    private final Object lock = new Object();
    private Thread worker;
    private long lastNotifAt;
    private String lastNotifKey = "";

    @Override
    public void onCreate() {
        super.onCreate();
        ensureChannels();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        // Foreground já na entrada: startForegroundService exige
        // a notificação em poucos segundos, mesmo se o pedido
        // for só cancelar.
        startForegroundWith(CloneJobs.current());
        if (intent != null && ACTION_CANCEL.equals(intent.getAction())) {
            CloneJobs.cancel(intent.getLongExtra(EXTRA_JOB_ID, -1));
        }
        synchronized (lock) {
            if (worker == null && CloneJobs.hasActive()) {
                worker = new Thread(new Runnable() {
                    @Override public void run() {
                        runQueue();
                    }
                }, "opus-clone");
                worker.start();
            }
        }
        if (!CloneJobs.hasActive()) {
            stopForegroundCompat();
            stopSelf();
        }
        return START_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    // ---------- fila ----------

    private void runQueue() {
        try {
            while (true) {
                CloneJobs.Job job = CloneJobs.nextQueued();
                if (job == null) {
                    synchronized (lock) {
                        // Job novo pode ter entrado entre o fim
                        // da fila e este ponto: só para se a
                        // fila continuar vazia.
                        if (!CloneJobs.hasQueued()) {
                            worker = null;
                            break;
                        }
                    }
                    continue;
                }
                runJob(job);
            }
        } finally {
            boolean stop;
            synchronized (lock) {
                if (worker == Thread.currentThread()) worker = null;
                stop = worker == null && !CloneJobs.hasActive();
            }
            if (stop) {
                stopForegroundCompat();
                stopSelf();
            }
        }
    }

    private void runJob(final CloneJobs.Job job) {
        startForegroundWith(job);
        String branch = job.branch;
        CloneJobs.updateProgress(job, "metadata", 0, 0);
        try {
            // Metadados primeiro: nome e ícone reais no card
            // antes do download. Se falhar, o clone tenta
            // mesmo assim e o erro dele é o que aparece.
            try {
                GithubImport.Metadata meta =
                        GithubImport.fetchMetadata(job.url, job.branch);
                CloneJobs.applyMetadata(job, meta);
                if (branch.isEmpty() && meta != null
                        && meta.branch != null
                        && !meta.branch.trim().isEmpty()) {
                    branch = meta.branch.trim();
                }
            } catch (Throwable ignored) {
                if (job.cancel.get()) {
                    CloneJobs.finishCancelled(job);
                    return;
                }
            }
            if (job.cancel.get()) {
                CloneJobs.finishCancelled(job);
                return;
            }
            Models.ProjectInfo project = GithubImport.cloneNative(
                    getApplicationContext(), job.url, branch,
                    new GithubImport.Progress() {
                        @Override
                        public void update(String phase,
                                           long done, long total) {
                            CloneJobs.updateProgress(
                                    job, phase, done, total);
                            updateNotification(job);
                        }
                    }, job.cancel);
            CloneJobs.finishSuccess(job, project);
            if (!CloneJobs.isAppForeground()) {
                postDone(I18n.t("s_clone_done") + job.name,
                        job.detail, false);
            }
        } catch (Throwable t) {
            if (job.cancel.get()) {
                CloneJobs.finishCancelled(job);
            } else {
                String message = MainActivity.messageOf(t);
                CloneJobs.finishFailure(job, message);
                if (!CloneJobs.isAppForeground()) {
                    postDone(I18n.t("s_clone_failed") + " · " + job.name,
                            message, true);
                }
            }
        }
        // Próximo da fila assume a notificação; sem próximo,
        // o fim do runQueue tira o foreground.
        CloneJobs.Job next = CloneJobs.current();
        if (next != null) startForegroundWith(next);
    }

    // ---------- notificação ----------

    private void ensureChannels() {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = manager();
        if (nm == null) return;
        NotificationChannel progress = new NotificationChannel(
                CHANNEL_PROGRESS, I18n.t("s_clone_channel"),
                NotificationManager.IMPORTANCE_LOW);
        progress.setShowBadge(false);
        nm.createNotificationChannel(progress);
        NotificationChannel done = new NotificationChannel(
                CHANNEL_DONE, I18n.t("s_clone_channel_done"),
                NotificationManager.IMPORTANCE_DEFAULT);
        nm.createNotificationChannel(done);
    }

    private NotificationManager manager() {
        return (NotificationManager) getSystemService(
                Context.NOTIFICATION_SERVICE);
    }

    private int smallIcon() {
        int id = getResources().getIdentifier(
                "ic_launcher", "drawable", getPackageName());
        return id != 0 ? id : android.R.drawable.stat_sys_download;
    }

    private PendingIntent openAppIntent() {
        Intent intent = new Intent(this, MainActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }
        return PendingIntent.getActivity(this, 41, intent, flags);
    }

    private PendingIntent cancelIntent(long jobId) {
        Intent intent = new Intent(this, CloneService.class);
        intent.setAction(ACTION_CANCEL);
        intent.putExtra(EXTRA_JOB_ID, jobId);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }
        return PendingIntent.getService(this,
                4200 + (int) (jobId % 1000), intent, flags);
    }

    private Notification progressNotification(CloneJobs.Job job) {
        Notification.Builder builder = builder(CHANNEL_PROGRESS);
        String title = job == null
                ? I18n.t("s_clone_github") : job.name;
        String phase = job == null ? ""
                : CloneJobs.phaseLabel(job.phase);
        String text = job != null && job.cancelling
                ? I18n.t("s_clone_cancelling")
                : job != null && job.percent >= 0
                        ? phase + " · " + job.percent + "%"
                        : phase;
        builder.setSmallIcon(smallIcon())
                .setContentTitle(title)
                .setContentText(text)
                .setProgress(100,
                        job == null ? 0 : Math.max(0, job.percent),
                        job == null || job.percent < 0)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(openAppIntent());
        if (job != null) {
            if (job.icon != null) builder.setLargeIcon(job.icon);
            builder.addAction(android.R.drawable.ic_menu_close_clear_cancel,
                    I18n.t("s_clone_cancel"), cancelIntent(job.id));
        }
        return builder.build();
    }

    private void startForegroundWith(CloneJobs.Job job) {
        Notification notification = progressNotification(job);
        lastNotifAt = System.currentTimeMillis();
        lastNotifKey = notifKey(job);
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(ID_PROGRESS, notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        } else {
            startForeground(ID_PROGRESS, notification);
        }
    }

    /** Reposta a notificação sem inundar o sistema a cada chunk. */
    private void updateNotification(CloneJobs.Job job) {
        long now = System.currentTimeMillis();
        String key = notifKey(job);
        if (key.equals(lastNotifKey)
                && now - lastNotifAt < NOTIF_THROTTLE_MS) {
            return;
        }
        lastNotifAt = now;
        lastNotifKey = key;
        NotificationManager nm = manager();
        if (nm != null) {
            nm.notify(ID_PROGRESS, progressNotification(job));
        }
    }

    private String notifKey(CloneJobs.Job job) {
        if (job == null) return "";
        return job.id + "|" + job.phase + "|" + job.percent
                + "|" + job.cancelling;
    }

    private void postDone(String title, String text, boolean error) {
        NotificationManager nm = manager();
        if (nm == null) return;
        Notification.Builder builder = builder(CHANNEL_DONE);
        builder.setSmallIcon(smallIcon())
                .setContentTitle(title)
                .setContentText(text == null ? "" : text)
                .setStyle(new Notification.BigTextStyle()
                        .bigText(text == null ? "" : text))
                .setAutoCancel(true)
                .setContentIntent(openAppIntent());
        nm.notify(ID_DONE, builder.build());
    }

    private Notification.Builder builder(String channel) {
        if (Build.VERSION.SDK_INT >= 26) {
            return new Notification.Builder(this, channel);
        }
        return new Notification.Builder(this);
    }

    private void stopForegroundCompat() {
        if (Build.VERSION.SDK_INT >= 24) {
            stopForeground(STOP_FOREGROUND_REMOVE);
        } else {
            stopForeground(true);
        }
    }
}
