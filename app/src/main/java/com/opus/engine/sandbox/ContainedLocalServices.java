package com.opus.engine.sandbox;

import com.opus.engine.EngineTexts;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.AssetManager;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.database.sqlite.SQLiteDatabase;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.UserHandle;
import android.util.AttributeSet;
import android.view.Display;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Servicos contidos locais da sessao: notificacao,
 * alarme, clipboard e job (acao fica local).
 */
final class ContainedLocalServices {

    final SandboxContainedHandler h;

    ContainedLocalServices(SandboxContainedHandler h) {
        this.h = h;
    }

    // ---- notificacao ----

    boolean notificationsEnabled() {
        // Consentido (simulado ou real) = habilitado
        // pro guest; simulado posta local contido,
        // real posta como IDE. Desativado/sem
        // consentimento = desabilitado.
        if (!h.ctx.permissions
                .resourceEnabled("notifications")
                || !h.ctx.permissions
                        .resourceGranted(
                                "notifications")) {
            return false;
        }
        if (h.ctx.getApplicationInfo().targetSdkVersion < 33) {
            return true;
        }
        return h.ctx.checkSelfPermission(
                "android.permission.POST_NOTIFICATIONS")
                == PackageManager.PERMISSION_GRANTED;
    }

    Object handleNotification(String name,
            java.lang.reflect.Method method, Object[] args) {
        // Toggle ligado: notificacao real fora do
        // ambiente (delegada; posta como IDE, mesmo uid).
        if (h.ctx.permissions.notificationsAllowed()) {
            h.ctx.logContainedOnce("env-toggle|notifications",
                    "Notificacoes reais ligadas no Ambiente "
                            + "virtual: guest posta fora do "
                            + "preview, como IDE (mesmo uid)");
            return SandboxContext.NOT_HANDLED;
        }
        if (name.startsWith("enqueueNotification")
                || name.startsWith("cancelNotification")
                || name.startsWith("cancelAllNotifications")
                || "setNotificationsEnabledForPackage"
                        .equals(name)
                || "setNotificationDelegate".equals(name)
                || "requestBindListener".equals(name)
                || "requestUnbindListener".equals(name)) {
            h.ctx.logContainedOnce("notify-action",
                    "Notificacao do guest contida no "
                            + "preview (nao posta como "
                            + "IDE): " + name);
            return h.defaultValue(method.getReturnType());
        }
        if (name.contains("createNotificationChannels")) {
            for (Object arg : args) {
                if (arg instanceof List) {
                    for (Object channel : (List<?>) arg) {
                        putChannel(channel);
                    }
                }
            }
            return null;
        }
        if (name.contains("createNotificationChannelGroups")
                || name.contains(
                        "createNotificationChannelGroup")) {
            for (Object arg : args) {
                if (arg instanceof List) {
                    for (Object group : (List<?>) arg) {
                        putGroup(group);
                    }
                } else {
                    putGroup(arg);
                }
            }
            return null;
        }
        if ("getNotificationChannel".equals(name)
                || "getNotificationChannelForPackage"
                        .equals(name)) {
            String id = lastString(args);
            return id == null ? null : h.channels.get(id);
        }
        if (name.contains("getNotificationChannels")) {
            return h.parceledList(new ArrayList<Object>(
                    h.channels.values()));
        }
        if ("getNotificationChannelGroup".equals(name)) {
            String id = lastString(args);
            return id == null ? null : h.groups.get(id);
        }
        if (name.contains("getNotificationChannelGroups")) {
            return h.parceledList(new ArrayList<Object>(
                    h.groups.values()));
        }
        if (name.contains("deleteNotificationChannelGroup")) {
            String id = lastString(args);
            if (id != null) h.groups.remove(id);
            return null;
        }
        if (name.contains("deleteNotificationChannel")) {
            String id = lastString(args);
            if (id != null) h.channels.remove(id);
            return null;
        }
        if ("areNotificationsEnabled".equals(name)
                || "areNotificationsEnabledForPackage"
                        .equals(name)) {
            return notificationsEnabled();
        }
        if ("getImportance".equals(name)
                || "getPackageImportance".equals(name)) {
            return notificationsEnabled() ? 3 : 0;
        }
        if ("getCurrentInterruptionFilter".equals(name)) {
            return 1;
        }
        if ("getNotificationPolicy".equals(name)) {
            return new android.app.NotificationManager
                    .Policy(0, 0, 0);
        }
        if ("isNotificationPolicyAccessGranted"
                .equals(name)
                || "isNotificationListenerAccessGranted"
                        .equals(name)
                || "isNotificationAssistantAccessGranted"
                        .equals(name)
                || "isNotificationCompanionApp"
                        .equals(name)) {
            return false;
        }
        if (name.contains("getActiveNotifications")
                || name.contains(
                        "getAppActiveNotifications")) {
            return new android.service.notification
                    .StatusBarNotification[0];
        }
        if ("getNotificationDelegate".equals(name)
                || "getNotificationAssistant".equals(name)
                || "getNotificationListener".equals(name)) {
            return null;
        }
        return SandboxContext.NOT_HANDLED;
    }

    void putChannel(Object channel) {
        if (channel instanceof android.app
                .NotificationChannel) {
            android.app.NotificationChannel typed =
                    (android.app.NotificationChannel)
                            channel;
            h.channels.put(typed.getId(), typed);
        }
    }

    void putGroup(Object group) {
        if (group instanceof android.app
                .NotificationChannelGroup) {
            android.app.NotificationChannelGroup typed =
                    (android.app.NotificationChannelGroup)
                            group;
            h.groups.put(typed.getId(), typed);
        }
    }

    String lastString(Object[] args) {
        String found = null;
        for (Object arg : args) {
            if (arg instanceof String) found = (String) arg;
        }
        return found;
    }

    // ---- alarme local ----

    Object handleAlarm(String name,
            java.lang.reflect.Method method, Object[] args) {
        if ("canScheduleExactAlarms".equals(name)) {
            return h.ctx.permissions.isGranted(
                    "android.permission"
                            + ".SCHEDULE_EXACT_ALARM")
                    || h.ctx.checkSelfPermission(
                            "android.permission"
                                    + ".USE_EXACT_ALARM")
                            == PackageManager
                                    .PERMISSION_GRANTED;
        }
        if ("getNextAlarmClock".equals(name)) {
            return h.nextAlarmClock;
        }
        if (name.startsWith("set") && args.length >= 3
                && args[1] instanceof Integer
                && args[2] instanceof Long) {
            scheduleAlarm(args);
            return null;
        }
        if ("remove".equals(name) || "cancel".equals(name)) {
            cancelAlarm(args);
            return null;
        }
        if ("setTime".equals(name)
                || "setTimeZone".equals(name)) {
            h.ctx.logContainedOnce("alarm-settime",
                    "AlarmManager." + name
                            + " contido no preview");
            return null;
        }
        return SandboxContext.NOT_HANDLED;
    }

    void scheduleAlarm(Object[] args) {
        int type = (Integer) args[1];
        long trigger = (Long) args[2];
        android.app.PendingIntent operation = null;
        Object listener = null;
        Handler handler = null;
        for (Object arg : args) {
            if (arg instanceof android.app.PendingIntent) {
                operation = (android.app.PendingIntent) arg;
            } else if (arg instanceof Handler) {
                handler = (Handler) arg;
            } else if (arg != null && arg.getClass()
                    .getName().contains("AlarmClockInfo")) {
                h.nextAlarmClock = arg;
            } else if (arg != null && hasMethod(
                    arg.getClass(), "onAlarm")) {
                listener = arg;
            }
        }
        boolean elapsed = type == 2 || type == 3;
        long now = elapsed
                ? android.os.SystemClock
                        .elapsedRealtime()
                : System.currentTimeMillis();
        long delay = trigger - now;
        if (delay < 0) delay = 0;
        final android.app.PendingIntent fireOperation =
                operation;
        final Object fireListener = listener;
        Runnable fire = new Runnable() {
            @Override public void run() {
                try {
                    if (fireOperation != null) {
                        fireOperation.send();
                    }
                } catch (Throwable e) {
                    h.ctx.logContainedOnce("alarm-fire-fail",
                            EngineTexts.t("s_tx_eng_113", "Alarme do guest falhou: {0}", e));
                }
                if (fireListener != null) {
                    try {
                        fireListener.getClass()
                                .getMethod("onAlarm")
                                .invoke(fireListener);
                    } catch (Throwable ignored) {}
                }
            }
        };
        Handler target = handler != null ? handler
                : new Handler(
                        android.os.Looper.getMainLooper());
        synchronized (h.alarms) {
            h.alarms.add(new Object[]{operation, listener,
                    fire, target});
        }
        // Alarme distante fica registrado sem timer:
        // sessao de preview nao vive dias.
        if (delay <= 7L * 24 * 3600 * 1000) {
            target.postDelayed(fire, delay);
        }
        h.ctx.logContainedOnce("alarm-local",
                "Alarme do guest agendado local na "
                        + "sessao (nao no sistema)");
    }

    void cancelAlarm(Object[] args) {
        synchronized (h.alarms) {
            for (int i = h.alarms.size() - 1; i >= 0; i--) {
                Object[] alarm = h.alarms.get(i);
                boolean match = args.length == 0;
                for (Object arg : args) {
                    if (arg != null && (arg.equals(alarm[0])
                            || arg == alarm[1])) {
                        match = true;
                    }
                }
                if (match) {
                    ((Handler) alarm[3]).removeCallbacks(
                            (Runnable) alarm[2]);
                    h.alarms.remove(i);
                }
            }
            if (h.alarms.isEmpty()) h.nextAlarmClock = null;
        }
    }

    boolean hasMethod(Class<?> clazz,
                              String name) {
        for (Class<?> current = clazz; current != null;
                current = current.getSuperclass()) {
            for (java.lang.reflect.Method candidate
                    : current.getDeclaredMethods()) {
                if (name.equals(candidate.getName())) {
                    return true;
                }
            }
            for (Class<?> iface : current.getInterfaces()) {
                if (hasMethod(iface, name)) return true;
            }
        }
        return false;
    }

    // ---- clipboard da sessao ----

    Object handleClipboard(String name,
            java.lang.reflect.Method method, Object[] args) {
        // Toggle ligado: clipboard real do aparelho,
        // compartilhado com a IDE e outros apps.
        if (h.ctx.permissions.clipboardAllowed()) {
            h.ctx.logContainedOnce("env-toggle|clipboard",
                    "Clipboard real ligado no Ambiente "
                            + "virtual: guest le/escreve a "
                            + "area de transferencia do "
                            + "aparelho");
            return SandboxContext.NOT_HANDLED;
        }
        if (name.startsWith("setPrimaryClip")) {
            for (Object arg : args) {
                if (arg instanceof android.content
                        .ClipData) {
                    h.clip = (android.content.ClipData) arg;
                }
            }
            notifyClipListeners();
            return null;
        }
        if (name.startsWith("clearPrimaryClip")) {
            h.clip = null;
            notifyClipListeners();
            return null;
        }
        if ("getPrimaryClip".equals(name)) {
            return h.clip;
        }
        if ("getPrimaryClipDescription".equals(name)) {
            return h.clip == null ? null
                    : h.clip.getDescription();
        }
        if ("hasPrimaryClip".equals(name)) {
            return h.clip != null;
        }
        if (name.contains("addPrimaryClipChangedListener")
                || name.contains(
                        "registerPrimaryClipChangedListener")) {
            for (Object arg : args) {
                if (arg != null && hasMethod(
                        arg.getClass(),
                        "dispatchPrimaryClipChanged")) {
                    synchronized (h.clipListeners) {
                        h.clipListeners.add(arg);
                    }
                }
            }
            return null;
        }
        if (name.contains(
                "removePrimaryClipChangedListener")
                || name.contains(
                        "unregisterPrimaryClipChangedListener")) {
            for (Object arg : args) {
                synchronized (h.clipListeners) {
                    h.clipListeners.remove(arg);
                }
            }
            return null;
        }
        return SandboxContext.NOT_HANDLED;
    }

    void notifyClipListeners() {
        List<Object> copy;
        synchronized (h.clipListeners) {
            copy = new ArrayList<Object>(h.clipListeners);
        }
        for (Object listener : copy) {
            try {
                listener.getClass().getMethod(
                        "dispatchPrimaryClipChanged")
                        .invoke(listener);
            } catch (Throwable ignored) {}
        }
    }

    // ---- jobs locais ----

    Object handleJob(String name,
            java.lang.reflect.Method method, Object[] args) {
        if ("schedule".equals(name)
                || "enqueue".equals(name)) {
            for (Object arg : args) {
                if (arg instanceof android.app.job
                        .JobInfo) {
                    android.app.job.JobInfo job =
                            (android.app.job.JobInfo) arg;
                    synchronized (h.jobs) {
                        h.jobs.put(job.getId(), job);
                    }
                }
            }
            h.ctx.logContainedOnce("job-local",
                    "Job do guest aceito local na "
                            + "sessao (RESULT_SUCCESS; "
                            + "nao roda no sistema)");
            return 1;
        }
        if ("cancel".equals(name)) {
            for (Object arg : args) {
                if (arg instanceof Integer) {
                    synchronized (h.jobs) {
                        h.jobs.remove(arg);
                    }
                }
            }
            return null;
        }
        if ("cancelAll".equals(name)) {
            synchronized (h.jobs) {
                h.jobs.clear();
            }
            return null;
        }
        if ("getAllPendingJobs".equals(name)) {
            synchronized (h.jobs) {
                return new ArrayList<Object>(
                        h.jobs.values());
            }
        }
        if ("getPendingJob".equals(name)) {
            for (Object arg : args) {
                if (arg instanceof Integer) {
                    synchronized (h.jobs) {
                        return h.jobs.get(arg);
                    }
                }
            }
            return null;
        }
        return SandboxContext.NOT_HANDLED;
    }
}
