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

import com.opus.engine.Prefs;
import com.opus.ui.core.I18n;

/**
 * Sessão da IDE viva em segundo plano.
 *
 * Serviço foreground (specialUse) discreto: sair do app não
 * deixa o processo como cache descartável, então voltar
 * encontra projeto, editor, build e preview onde estavam.
 * Sem wakelock e sem trabalho periódico: quem segura é só
 * a prioridade de foreground service, sem gasto fingido.
 *
 * Não duplica os vizinhos: o CloneService para quando a
 * fila esvazia (clone é tarefa, não sessão) e o
 * PreviewService é IPC do processo :preview. Build segue
 * com as notificações próprias (BuildNotifications).
 *
 * Parada honesta: swipe nos recentes (onTaskRemoved),
 * fechar a IDE (MainActivity isFinishing), ação Fechar da
 * notificação ou desligar nas configurações. START_NOT_
 * STICKY: se o sistema/HyperOS matar mesmo assim, nada de
 * notificação zumbi sem tela; a volta restaura a sessão
 * salva (MainActivity.saveSessionState).
 *
 * POST_NOTIFICATIONS negada não trava: o serviço sobe e a
 * notificação só fica oculta, como manda o Android.
 */
public final class KeepAliveService extends Service {

    public static final String ACTION_CLOSE = "opus.keepalive.close";

    private static final int ID_SESSION = 4301;
    private static final String CHANNEL = "ide-session";

    /** Fechou nesta sessão: onResume não ressuscita. */
    private static volatile boolean userStopped;
    /** Serviço de pé: só então a notificação é atualizável
     *  sem startForegroundService (restrito em background). */
    private static volatile boolean running;
    /** O que a IA está fazendo agora (MCP), ou vazio. */
    private static String mcpClient = "";
    private static String mcpTool = "";
    private static int mcpRunning;

    // Sem construtor explícito: o Android instancia
    // Service por reflexão (construtor público vazio).

    // ---------- API da IDE ----------

    /**
     * Liga se a preferência mandar (padrão ligado).
     * Idempotente: chamar no onCreate/onResume reposta a
     * notificação com idioma/permissão atuais.
     */
    public static void sync(Context ctx) {
        if (ctx == null || userStopped) return;
        if (!Prefs.keepAlive(ctx)) return;
        if (OpusApplication.isPreviewProcess(ctx)) return;
        start(ctx);
    }

    /** Toggle das configurações: vale na hora. */
    public static void setEnabled(Context ctx, boolean enabled) {
        Prefs.setKeepAlive(ctx, enabled);
        if (enabled) {
            userStopped = false;
            start(ctx);
        } else {
            stop(ctx);
        }
    }

    /** Fechar de verdade: para e não volta nesta sessão. */
    public static void stop(Context ctx) {
        userStopped = true;
        if (ctx == null) return;
        try {
            ctx.stopService(new Intent(ctx, KeepAliveService.class));
        } catch (Throwable ignored) {}
    }

    /**
     * IA chamando tool: a mesma notificação de sessão passa
     * a mostrar cliente + tool, atualizada no lugar (sem
     * notificação nova). Terminou tudo, volta ao texto
     * normal. Sem serviço de pé, nada é ressuscitado.
     */
    public static void setMcpActivity(Context ctx, String client,
                                      String tool,
                                      boolean active) {
        synchronized (KeepAliveService.class) {
            if (active) {
                mcpRunning++;
                mcpClient = client == null ? "" : client;
                mcpTool = tool == null ? "" : tool;
            } else {
                mcpRunning = Math.max(0, mcpRunning - 1);
                if (mcpRunning == 0) {
                    mcpClient = "";
                    mcpTool = "";
                }
            }
        }
        refresh(ctx);
    }

    /** Reposta a notificação no idioma/estado atuais. */
    public static void refresh(Context ctx) {
        if (ctx == null || !running) return;
        // Canal recriado com o mesmo id atualiza o nome.
        KeepAliveService probe = new KeepAliveService();
        probe.attachBaseContext(ctx.getApplicationContext());
        probe.ensureChannel();
        NotificationManager nm = probe.manager();
        if (nm != null) {
            nm.notify(ID_SESSION, probe.sessionNotification());
        }
    }

    private static void start(Context ctx) {
        try {
            Intent intent = new Intent(ctx, KeepAliveService.class);
            if (Build.VERSION.SDK_INT >= 26) {
                ctx.startForegroundService(intent);
            } else {
                ctx.startService(intent);
            }
        } catch (Throwable ignored) {
            // Restrição de background ou OEM: a IDE não cai
            // por causa do keepalive; o próximo onResume
            // tenta de novo e a sessão salva cobre a volta.
        }
    }

    // ---------- serviço ----------

    @Override
    public void onCreate() {
        super.onCreate();
        // Mesmo processo da IDE: idioma já carregado pelo
        // MainActivity. Recarregar garante texto certo se
        // o serviço nascer antes de qualquer tela.
        I18n.load(this, Prefs.language(this));
        ensureChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_CLOSE.equals(intent.getAction())) {
            userStopped = true;
            stopForegroundCompat();
            stopSelf();
            return START_NOT_STICKY;
        }
        if (!Prefs.keepAlive(this)) {
            stopForegroundCompat();
            stopSelf();
            return START_NOT_STICKY;
        }
        running = true;
        // Foreground já na entrada: startForegroundService
        // exige a notificação em poucos segundos.
        startForegroundWith();
        return START_NOT_STICKY;
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        // Swipe nos recentes é fechar de verdade. Clone
        // tem serviço próprio e não é afetado; a sessão
        // salva continua valendo na próxima abertura,
        // como já valia o último projeto.
        userStopped = true;
        stopForegroundCompat();
        stopSelf();
        super.onTaskRemoved(rootIntent);
    }

    @Override
    public void onDestroy() {
        running = false;
        stopForegroundCompat();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    // ---------- notificação ----------

    private void ensureChannel() {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = manager();
        if (nm == null) return;
        NotificationChannel channel = new NotificationChannel(
                CHANNEL, I18n.t("s_keepalive_channel"),
                NotificationManager.IMPORTANCE_LOW);
        channel.setShowBadge(false);
        channel.setLockscreenVisibility(Notification.VISIBILITY_SECRET);
        nm.createNotificationChannel(channel);
    }

    private NotificationManager manager() {
        return (NotificationManager) getSystemService(
                Context.NOTIFICATION_SERVICE);
    }

    private int smallIcon() {
        int id = getResources().getIdentifier(
                "ic_launcher", "drawable", getPackageName());
        return id != 0 ? id : android.R.drawable.stat_notify_sync;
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
        return PendingIntent.getActivity(this, 43, intent, flags);
    }

    private PendingIntent closeIntent() {
        Intent intent = new Intent(this, KeepAliveService.class);
        intent.setAction(ACTION_CLOSE);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }
        return PendingIntent.getService(this, 4300, intent, flags);
    }

    private Notification sessionNotification() {
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL)
                : new Notification.Builder(this);
        String text = I18n.t("s_keepalive_text");
        synchronized (KeepAliveService.class) {
            if (mcpRunning > 0 && !mcpTool.isEmpty()) {
                text = I18n.t("s_mcp_activity_text")
                        .replace("%1$s", mcpClient)
                        .replace("%2$s", mcpTool);
            }
        }
        builder.setSmallIcon(smallIcon())
                .setContentTitle("Opus IDE")
                .setContentText(text)
                .setCategory(Notification.CATEGORY_SERVICE)
                .setVisibility(Notification.VISIBILITY_SECRET)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setContentIntent(openAppIntent())
                .addAction(android.R.drawable.ic_menu_close_clear_cancel,
                        I18n.t("s293"), closeIntent());
        if (Build.VERSION.SDK_INT < 26) {
            builder.setPriority(Notification.PRIORITY_LOW);
        }
        return builder.build();
    }

    private void startForegroundWith() {
        Notification notification = sessionNotification();
        if (Build.VERSION.SDK_INT >= 34) {
            // specialUse: sessão de IDE não é dataSync (sem
            // sincronização e sem o teto de 6h do Android 15
            // para dataSync) nem mídia/localização.
            startForeground(ID_SESSION, notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(ID_SESSION, notification);
        }
    }

    private void stopForegroundCompat() {
        try {
            if (Build.VERSION.SDK_INT >= 24) {
                stopForeground(STOP_FOREGROUND_REMOVE);
            } else {
                stopForeground(true);
            }
        } catch (Throwable ignored) {}
    }
}
