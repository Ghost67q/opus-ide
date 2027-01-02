package com.opus.ide.core;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.app.AlertDialog;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import com.opus.ui.core.I18n;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Notificações do MCP fora da IDE.
 *
 * Dentro da IDE quem decide é o dialog nativo; fora, a
 * confirmação pendente vira notificação com Aprovar/Recusar
 * direto nela. A decisão cai no mesmo
 * McpConfirmations.decide (idempotente por status), então
 * aprovar na notificação e abrir a IDE depois não mostra
 * dialog velho nem executa duas vezes.
 *
 * Também posta o aviso opcional da IA (tool notify_user),
 * com coalescência pra não virar spam: mesmo título+texto
 * em 30s não reposta, e no máximo um aviso a cada 5s
 * (o excedente é recusado nomeado, não enfileirado).
 */
final class McpNotifications {

    static final String ACTION_DECIDE = "opus.mcp.decide";
    static final String EXTRA_ID = "opus.mcp.confirmationId";
    static final String EXTRA_APPROVED = "opus.mcp.approved";

    private static final String CHANNEL_CONFIRM = "mcp-confirm";
    private static final String CHANNEL_NOTICE = "mcp-notice";
    private static final int ID_CONFIRM_BASE = 4400;
    private static final int ID_NOTICE = 4499;
    private static final long NOTICE_MIN_GAP_MS = 5000L;
    private static final long NOTICE_SAME_MS = 30000L;

    /** IDE em primeiro plano (MainActivity resumed). */
    private static volatile boolean foreground = true;
    /** Confirmações aguardando decisão, por id. */
    private static final Map<String, JSONObject> PENDING =
            new LinkedHashMap<String, JSONObject>();
    private static final Map<String, AlertDialog> DIALOGS =
            new LinkedHashMap<String, AlertDialog>();
    private static long lastNoticeAt;
    private static String lastNoticeKey = "";

    private McpNotifications() {}

    static boolean isForeground() {
        return foreground;
    }

    /** MainActivity onResume/onPause. Voltar cancela as
     *  notificações de permissão (o dialog assume) e sair
     *  posta as que estiverem pendentes. */
    static void setForeground(Context ctx, boolean fg) {
        foreground = fg;
        synchronized (PENDING) {
            for (Map.Entry<String, JSONObject> e
                    : PENDING.entrySet()) {
                if (fg) {
                    cancel(ctx, confirmId(e.getKey()));
                } else {
                    postConfirm(ctx, e.getValue());
                }
            }
        }
    }

    /** Nova confirmação: registra; fora da IDE, notifica. */
    static void confirmationPending(Context ctx, JSONObject info) {
        String id = info.optString("confirmationId");
        if (id.isEmpty()) return;
        synchronized (PENDING) {
            PENDING.put(id, info);
        }
        if (!foreground) postConfirm(ctx, info);
    }

    /** Decisão tomada (dialog, notificação ou expiração). */
    static void confirmationDecided(Context ctx, String id) {
        AlertDialog dialog;
        synchronized (PENDING) {
            PENDING.remove(id);
            dialog = DIALOGS.remove(id);
        }
        if (dialog != null) dismiss(dialog);
        cancel(ctx, confirmId(id));
    }

    /** Dialog nativo aberto pra esta confirmação: se a
     *  decisão vier da notificação, ele fecha junto. */
    static void registerDialog(String id, AlertDialog dialog) {
        if (id == null || dialog == null) return;
        synchronized (PENDING) {
            if (PENDING.containsKey(id)) DIALOGS.put(id, dialog);
            else dismiss(dialog);
        }
    }

    private static void dismiss(final AlertDialog dialog) {
        new Handler(Looper.getMainLooper()).post(new Runnable() {
            @Override public void run() {
                try { dialog.dismiss(); } catch (Throwable ignored) {}
            }
        });
    }

    static boolean hasPending(String id) {
        synchronized (PENDING) {
            return PENDING.containsKey(id);
        }
    }

    /** Reposta no idioma atual (troca de idioma). */
    static void refreshLanguage(Context ctx) {
        ensureChannels(ctx);
        if (!foreground) {
            synchronized (PENDING) {
                for (JSONObject info : PENDING.values()) {
                    postConfirm(ctx, info);
                }
            }
        }
    }

    /**
     * Aviso opcional da IA. Retorna "posted", "coalesced"
     * (mesmo aviso recente), "rate_limited" ou
     * "notifications_off" (permissão negada).
     */
    static String postNotice(Context ctx, String client,
                             String title, String message) {
        if (!canPost(ctx)) return "notifications_off";
        String cleanTitle = clean(title, 80);
        String cleanMessage = clean(message, 240);
        if (cleanTitle.isEmpty()) cleanTitle = "Opus IDE";
        if (cleanMessage.isEmpty()) return "empty";
        String key = cleanTitle + "\n" + cleanMessage;
        long now = System.currentTimeMillis();
        synchronized (McpNotifications.class) {
            if (key.equals(lastNoticeKey)
                    && now - lastNoticeAt < NOTICE_SAME_MS) {
                return "coalesced";
            }
            if (now - lastNoticeAt < NOTICE_MIN_GAP_MS) {
                return "rate_limited";
            }
            lastNoticeAt = now;
            lastNoticeKey = key;
        }
        ensureChannels(ctx);
        Notification.Builder builder = builder(ctx, CHANNEL_NOTICE);
        builder.setContentTitle(cleanTitle)
                .setContentText(cleanMessage)
                .setStyle(new Notification.BigTextStyle()
                        .bigText(cleanMessage))
                .setSubText(client == null ? "" : clean(client, 40))
                .setCategory(Notification.CATEGORY_MESSAGE)
                .setAutoCancel(true)
                .setContentIntent(openAppIntent(ctx));
        NotificationManager nm = manager(ctx);
        if (nm == null) return "notifications_off";
        nm.notify(ID_NOTICE, builder.build());
        return "posted";
    }

    // ---------- confirmação ----------

    private static void postConfirm(Context ctx, JSONObject info) {
        if (!canPost(ctx)) return;
        ensureChannels(ctx);
        String id = info.optString("confirmationId");
        String client = info.optString("client");
        String tool = info.optString("tool");
        String project = info.optString("project");
        StringBuilder text = new StringBuilder();
        if (!client.isEmpty()) text.append(client).append(": ");
        text.append(tool);
        if (!project.isEmpty()) {
            text.append(" · ").append(project);
        }
        JSONArray items = info.optJSONArray("items");
        if (items != null && items.length() > 0) {
            text.append("\n");
            int show = Math.min(items.length(), 4);
            for (int i = 0; i < show; i++) {
                JSONObject item = items.optJSONObject(i);
                if (item == null) continue;
                if (i > 0) text.append("\n");
                text.append(item.optString("value"));
            }
            if (items.length() > show) {
                text.append("\n+")
                        .append(items.length() - show);
            }
        }
        Notification.Builder builder = builder(ctx, CHANNEL_CONFIRM);
        builder.setContentTitle(I18n.t("s_mcp_confirm_notif_title"))
                .setContentText(text.toString())
                .setStyle(new Notification.BigTextStyle()
                        .bigText(text.toString()))
                .setCategory(Notification.CATEGORY_CALL)
                .setOngoing(true)
                .setTimeoutAfter(10 * 60 * 1000L)
                .setOnlyAlertOnce(true)
                .setContentIntent(openAppIntent(ctx))
                .addAction(android.R.drawable.ic_menu_close_clear_cancel,
                        I18n.t("s_mcp_reject"),
                        decideIntent(ctx, id, false))
                .addAction(android.R.drawable.checkbox_on_background,
                        I18n.t("s_mcp_approve"),
                        decideIntent(ctx, id, true));
        if (Build.VERSION.SDK_INT < 26) {
            builder.setPriority(Notification.PRIORITY_HIGH);
        }
        NotificationManager nm = manager(ctx);
        if (nm != null) nm.notify(confirmId(id), builder.build());
    }

    private static PendingIntent decideIntent(Context ctx, String id,
                                              boolean approved) {
        Intent intent = new Intent(ctx, McpNotificationReceiver.class);
        intent.setAction(ACTION_DECIDE);
        intent.putExtra(EXTRA_ID, id);
        intent.putExtra(EXTRA_APPROVED, approved);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }
        // RequestCode por id+decisão: aprovar de uma
        // confirmação nunca reaproveita o intent de outra.
        int code = (id + approved).hashCode();
        return PendingIntent.getBroadcast(ctx, code, intent, flags);
    }

    static int confirmId(String confirmationId) {
        return ID_CONFIRM_BASE
                + Math.abs(confirmationId.hashCode() % 90);
    }

    // ---------- base ----------

    static boolean canPost(Context ctx) {
        if (Build.VERSION.SDK_INT >= 33
                && ctx.checkSelfPermission(
                        android.Manifest.permission.POST_NOTIFICATIONS)
                        != android.content.pm.PackageManager
                                .PERMISSION_GRANTED) {
            return false;
        }
        NotificationManager nm = manager(ctx);
        return nm != null && nm.areNotificationsEnabled();
    }

    private static Notification.Builder builder(Context ctx,
                                                String channel) {
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(ctx, channel)
                : new Notification.Builder(ctx);
        int icon = ctx.getResources().getIdentifier(
                "ic_launcher", "drawable", ctx.getPackageName());
        builder.setSmallIcon(icon != 0 ? icon
                : android.R.drawable.stat_notify_chat);
        return builder;
    }

    private static PendingIntent openAppIntent(Context ctx) {
        Intent intent = new Intent(ctx, MainActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }
        return PendingIntent.getActivity(ctx, 44, intent, flags);
    }

    private static void ensureChannels(Context ctx) {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = manager(ctx);
        if (nm == null) return;
        // Recriar com o mesmo id atualiza o nome (idioma).
        NotificationChannel confirm = new NotificationChannel(
                CHANNEL_CONFIRM,
                I18n.t("s_mcp_confirm_channel"),
                NotificationManager.IMPORTANCE_HIGH);
        confirm.setShowBadge(false);
        nm.createNotificationChannel(confirm);
        NotificationChannel notice = new NotificationChannel(
                CHANNEL_NOTICE,
                I18n.t("s_mcp_notice_channel"),
                NotificationManager.IMPORTANCE_DEFAULT);
        notice.setShowBadge(false);
        nm.createNotificationChannel(notice);
    }

    private static NotificationManager manager(Context ctx) {
        return (NotificationManager) ctx.getSystemService(
                Context.NOTIFICATION_SERVICE);
    }

    private static void cancel(Context ctx, int id) {
        NotificationManager nm = manager(ctx);
        if (nm != null) nm.cancel(id);
    }

    private static String clean(String value, int max) {
        if (value == null) return "";
        String text = value.replaceAll("\\s+", " ").trim();
        return text.length() > max
                ? text.substring(0, max) : text;
    }
}
