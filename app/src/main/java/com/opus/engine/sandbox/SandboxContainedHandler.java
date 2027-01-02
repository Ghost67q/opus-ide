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
 * Proxy do binder de servico contido. Consulta
 * responde como app instalado; acao fica local.
 * DevicePolicy/Location/Vibrator delegam ao servico
 * real (verdade do aparelho) com SecurityException
 * por permissao da IDE virando resposta vazia.
 */
final class SandboxContainedHandler
        implements java.lang.reflect.InvocationHandler {

    final ContainedIdentityServices identity = new ContainedIdentityServices(this);
    final ContainedLocalServices local = new ContainedLocalServices(this);
    final ContainedPermissionServices permission = new ContainedPermissionServices(this);

    final SandboxContext ctx;
    final String service;
    final Object realService;
    final java.util.Map<String, Object> channels =
            new java.util.LinkedHashMap<String, Object>();
    final java.util.Map<String, Object> groups =
            new java.util.LinkedHashMap<String, Object>();
    final java.util.Map<Integer, Object> jobs =
            new java.util.LinkedHashMap<Integer, Object>();
    final List<Object[]> alarms =
            new ArrayList<Object[]>();
    final List<Object> clipListeners =
            new ArrayList<Object>();
    android.content.ClipData clip;
    Object nextAlarmClock;

    SandboxContainedHandler(SandboxContext ctx,
            String service, Object realService) {
        this.ctx = ctx;
        this.service = service;
        this.realService = realService;
    }

    @Override public Object invoke(Object proxy,
            java.lang.reflect.Method method, Object[] args)
            throws Throwable {
        String name = method.getName();
        if ("asBinder".equals(name)) {
            return new android.os.Binder();
        }
        if ("toString".equals(name)) {
            return "OpusSandboxService(" + service + ")";
        }
        if ("hashCode".equals(name)) {
            return System.identityHashCode(proxy);
        }
        if ("equals".equals(name)) {
            return proxy == (args == null ? null : args[0]);
        }
        if (args == null) args = new Object[0];
        try {
            Object handled = handle(name, method, args);
            if (handled != SandboxContext.NOT_HANDLED) {
                completeSyncReceivers(method, args);
                return handled;
            }
        } catch (SecurityException e) {
            throw e;
        } catch (Throwable e) {
            ctx.logContainedOnce(
                    "service-method-fail|" + service
                            + "|" + name,
                    "Stub local de " + service + "."
                            + name + " falhou: " + e
                            + " (resposta vazia)");
            completeSyncReceivers(method, args);
            return defaultValue(method.getReturnType());
        }
        if (delegates()) {
            Object result = delegate(method, args);
            // VibratorManager devolve IVibrator real:
            // embrulha p/ vibrate nao cair na permissao
            // da IDE fora do proxy.
            if ("vibrator_manager".equals(service)
                    && result != null
                    && method.getReturnType().isInterface()) {
                return java.lang.reflect.Proxy
                        .newProxyInstance(
                                method.getReturnType()
                                        .getClassLoader(),
                                new Class<?>[]{method
                                        .getReturnType()},
                                new SandboxContainedHandler(ctx,
                                        Context
                                                .VIBRATOR_SERVICE,
                                        result));
            }
            return result;
        }
        ctx.logContainedOnce("service-method|" + service
                        + "|" + name,
                "Servico contido " + service + "."
                        + name + " sem semantica local: "
                        + "resposta vazia como servico "
                        + "indisponivel");
        completeSyncReceivers(method, args);
        return defaultValue(method.getReturnType());
    }

    /**
     * Receiver sincrono de servico contido precisa ser
     * concluido localmente: manager do framework
     * (AutofillManager.addClient no foco do EditText,
     * credential, content capture...) cria
     * SyncResultReceiver, chama o binder e bloqueia a
     * thread principal em getIntResult() ate o servico
     * responder. Proxy que so devolve default sem
     * responder = main parada ate o timeout (5s no
     * autofill) a cada foco/digitacao, nos dois modos
     * de preview. Responder 0/null = servico sem
     * recurso/desabilitado, semantica do stub.
     * So nos caminhos locais: delegate() ao servico
     * real responde sozinho e nao passa por aqui.
     */
    void completeSyncReceivers(
            java.lang.reflect.Method method,
            Object[] args) {
        Class<?>[] params = method.getParameterTypes();
        for (int i = 0; i < args.length
                && i < params.length; i++) {
            Object arg = args[i];
            if (arg == null) continue;
            String type = params[i].getName();
            try {
                if (type.endsWith("IResultReceiver")
                        || "android.os.ResultReceiver"
                                .equals(type)) {
                    arg.getClass().getMethod("send",
                            int.class,
                            android.os.Bundle.class)
                            .invoke(arg, 0, null);
                    ctx.logContainedOnce(
                            "sync-receiver|" + service
                                    + "|" + method
                                            .getName(),
                            "Servico contido " + service
                                    + "." + method
                                            .getName()
                                    + ": receiver sincrono"
                                    + " concluido local"
                                    + " (0 = sem recurso),"
                                    + " sem bloquear a"
                                    + " thread principal");
                } else if ("android.os.RemoteCallback"
                        .equals(type)) {
                    arg.getClass().getMethod(
                            "sendResult",
                            android.os.Bundle.class)
                            .invoke(arg,
                                    (Object) null);
                }
            } catch (Throwable ignored) {}
        }
    }

    boolean delegates() {
        // Clipboard/notificacao reais so com o toggle do
        // Ambiente virtual ligado; desligado, o stub
        // local responde e nada sai da sessao.
        if (Context.CLIPBOARD_SERVICE.equals(service)) {
            return ctx.permissions.clipboardAllowed();
        }
        if (Context.NOTIFICATION_SERVICE.equals(service)) {
            return ctx.permissions.notificationsAllowed();
        }
        return Context.DEVICE_POLICY_SERVICE
                        .equals(service)
                || Context.ACTIVITY_SERVICE.equals(service)
                || Context.LOCATION_SERVICE.equals(service)
                || Context.AUDIO_SERVICE.equals(service)
                || Context.VIBRATOR_SERVICE.equals(service)
                || "vibrator_manager".equals(service);
    }

    Object delegate(
            java.lang.reflect.Method method, Object[] args)
            throws Throwable {
        if (realService == null) {
            return defaultValue(method.getReturnType());
        }
        try {
            return method.invoke(realService, args);
        } catch (java.lang.reflect
                .InvocationTargetException e) {
            Throwable cause = e.getCause();
            if (cause instanceof SecurityException) {
                // Permissao e da IDE, nao do toggle do
                // guest: crash aqui seria artefato do
                // preview, nao do app instalado.
                ctx.logContainedOnce("service-security|"
                                + service + "|"
                                + method.getName(),
                        "Servico " + service + "."
                                + method.getName()
                                + " negado p/ a IDE "
                                + "(toggle do guest nao "
                                + "vale no sistema): "
                                + "resposta vazia");
                return defaultValue(
                        method.getReturnType());
            }
            if (cause instanceof RuntimeException) {
                throw cause;
            }
            if (cause instanceof Error) throw cause;
            return defaultValue(method.getReturnType());
        }
    }

    Object handle(String name,
            java.lang.reflect.Method method, Object[] args) {
        if (Context.NOTIFICATION_SERVICE.equals(service)) {
            return handleNotification(name, method, args);
        }
        if (Context.ALARM_SERVICE.equals(service)) {
            return handleAlarm(name, method, args);
        }
        if (Context.CLIPBOARD_SERVICE.equals(service)) {
            return handleClipboard(name, method, args);
        }
        if (Context.JOB_SCHEDULER_SERVICE.equals(service)) {
            return handleJob(name, method, args);
        }
        if (Context.APP_OPS_SERVICE.equals(service)) {
            return handleAppOps(name, method, args);
        }
        if (Context.ACCOUNT_SERVICE.equals(service)) {
            return handleAccount(name, method, args);
        }
        if ("autofill".equals(service)) {
            if ("isEnabled".equals(name)
                    || "isServiceEnabled".equals(name)
                    || "hasEnabledAutofillServices"
                            .equals(name)) {
                return false;
            }
            return defaultValue(method.getReturnType());
        }
        if ("package_installer".equals(service)) {
            return handleInstaller(name, method, args);
        }
        if (Context.DEVICE_POLICY_SERVICE.equals(service)) {
            if ("getActiveAdmins".equals(name)
                    || "getActiveAdminsAsUser".equals(name)) {
                return new ArrayList<Object>();
            }
            if (("isAdminActive".equals(name)
                    || "isDeviceOwnerApp".equals(name)
                    || "isProfileOwnerApp".equals(name))
                    && args.length > 0
                    && String.valueOf(args[0]).contains(
                            ctx.getPackageName())) {
                return false;
            }
            return SandboxContext.NOT_HANDLED;
        }
        if (Context.ACTIVITY_SERVICE.equals(service)) {
            return handleActivityIdentity(name, method, args);
        }
        if (Context.LOCATION_SERVICE.equals(service)) {
            return handleLocation(name, method, args);
        }
        if ("bluetooth".equals(service)) {
            return SandboxResourceAdapters
                    .handleBluetooth(ctx, name, method,
                            args);
        }
        if (Context.SENSOR_SERVICE.equals(service)) {
            return handleSensor(name, method, args);
        }
        if (Context.AUDIO_SERVICE.equals(service)) {
            return handleAudio(name, method, args);
        }
        if (Context.VIBRATOR_SERVICE.equals(service)
                || "vibrator_manager".equals(service)) {
            return handleVibration(name, method, args);
        }
        if ("connectivity".equals(service)
                || "wifi".equals(service)) {
            return handleNoNetwork(name, method, args);
        }
        if ("power".equals(service)) {
            return handlePower(name, method, args);
        }
        if ("permission".equals(service)) {
            return handlePermissionService(
                    name, method, args);
        }
        if ("user".equals(service)
                || "launcher_apps".equals(service)
                || "storage_stats".equals(service)
                || "storage".equals(service)) {
            return handleDeviceTruth(name, method, args);
        }
        if ("biometric".equals(service)
                || "fingerprint".equals(service)) {
            return handleBiometric(name, method, args);
        }
        return SandboxContext.NOT_HANDLED;
    }

    Object handleActivityIdentity(String name,
    java.lang.reflect.Method method, Object[] args) { return identity.handleActivityIdentity(name, method, args); }

    boolean isLocationReveal(String name) { return identity.isLocationReveal(name); }

    Object handleLocation(String name,
    java.lang.reflect.Method method,
    Object[] args) { return identity.handleLocation(name, method, args); }

    Object fuzzLocation(Object result) { return identity.fuzzLocation(result); }

    Object handleNoNetwork(String name,
    java.lang.reflect.Method method,
    Object[] args) { return identity.handleNoNetwork(name, method, args); }

    void notifyNetworkUnavailable(
    final Object[] args) { identity.notifyNetworkUnavailable(args); }

    Object handlePower(String name,
    java.lang.reflect.Method method,
    Object[] args) { return identity.handlePower(name, method, args); }

    Object handlePermissionService(String name,
    java.lang.reflect.Method method,
    Object[] args) { return identity.handlePermissionService(name, method, args); }

    Object handleDeviceTruth(String name,
    java.lang.reflect.Method method,
    Object[] args) { return identity.handleDeviceTruth(name, method, args); }

    Object handleBiometric(String name,
    java.lang.reflect.Method method,
    Object[] args) { return identity.handleBiometric(name, method, args); }

    void notifyBiometricError(
    final Object[] args) { identity.notifyBiometricError(args); }

    boolean notificationsEnabled() { return local.notificationsEnabled(); }

    Object handleNotification(String name,
    java.lang.reflect.Method method, Object[] args) { return local.handleNotification(name, method, args); }

    void putChannel(Object channel) { local.putChannel(channel); }

    void putGroup(Object group) { local.putGroup(group); }

    String lastString(Object[] args) { return local.lastString(args); }

    Object handleAlarm(String name,
    java.lang.reflect.Method method, Object[] args) { return local.handleAlarm(name, method, args); }

    void scheduleAlarm(Object[] args) { local.scheduleAlarm(args); }

    void cancelAlarm(Object[] args) { local.cancelAlarm(args); }

    boolean hasMethod(Class<?> clazz,
    String name) { return local.hasMethod(clazz, name); }

    Object handleClipboard(String name,
    java.lang.reflect.Method method, Object[] args) { return local.handleClipboard(name, method, args); }

    void notifyClipListeners() { local.notifyClipListeners(); }

    Object handleJob(String name,
    java.lang.reflect.Method method, Object[] args) { return local.handleJob(name, method, args); }

    Object handleAppOps(String name,
    java.lang.reflect.Method method, Object[] args) { return permission.handleAppOps(name, method, args); }

    int appOpMode(Object[] args) { return permission.appOpMode(args); }

    String permissionForOpString(String op) { return permission.permissionForOpString(op); }

    String permissionForOpCode(int code) { return permission.permissionForOpCode(code); }

    Object handleAccount(String name,
    java.lang.reflect.Method method, Object[] args) { return permission.handleAccount(name, method, args); }

    Object handleInstaller(String name,
    java.lang.reflect.Method method, Object[] args) { return permission.handleInstaller(name, method, args); }

    /** Binder devolve ParceledListSlice, nao List:
     *  manager chama .getList() no retorno. */
    Object parceledList(List<Object> list) {
        try {
            Class<?> slice = Class.forName(
                    "android.content.pm.ParceledListSlice");
            java.lang.reflect.Constructor<?> ctor =
                    slice.getConstructor(List.class);
            ctor.setAccessible(true);
            return ctor.newInstance(list);
        } catch (Throwable e) {
            return list;
        }
    }

    /** Sensores desligados: aparelho sem sensores.
     *  Lista vazia = getDefaultSensor null, guest nao
     *  registra listener; registro direto responde
     *  vazio/false sem evento nenhum. */
    Object handleSensor(String name,
            java.lang.reflect.Method method, Object[] args) {
        if (name.startsWith("getSensorList")
                || name.startsWith("getFullSensorList")
                || name.startsWith("getDynamicSensorList")) {
            return new ArrayList<Object>();
        }
        if ("isDynamicSensorDiscoverySupported"
                .equals(name)
                || "isDataInjectionEnabled".equals(name)) {
            return false;
        }
        // createEventQueue/enableSensor/register*: sem
        // fila de eventos, resposta vazia do tipo.
        return defaultValue(method.getReturnType());
    }

    /** Som/volume desligados no AudioManager contido.
     *  Mudo: sem efeito sonoro, sem foco, volume lido
     *  0/mudo. Volume travado: set/adjust nao agem.
     *  Resto (leitura de dispositivos/modo) delega. */
    Object handleAudio(String name,
            java.lang.reflect.Method method, Object[] args) {
        boolean sound = ctx.permissions.soundAllowed();
        boolean volume = ctx.permissions.volumeAllowed();
        if (sound && volume) return SandboxContext.NOT_HANDLED;
        boolean volumeChange = name.startsWith("setStreamVolume")
                || name.startsWith("adjustStreamVolume")
                || name.startsWith("adjustSuggestedStreamVolume")
                || name.startsWith("adjustVolume")
                || name.startsWith("setStreamMute")
                || name.startsWith("setRingerMode")
                || name.startsWith("setMode")
                || name.startsWith("setSpeakerphoneOn")
                || name.startsWith("setBluetoothScoOn")
                || name.startsWith("setMicrophoneMute");
        if (!volume && volumeChange) {
            ctx.logContainedOnce("env-toggle|volume-call",
                    "AudioManager." + name + " contido: "
                            + "volume desligado no "
                            + "Ambiente virtual");
            return defaultValue(method.getReturnType());
        }
        if (!sound) {
            if (name.startsWith("playSoundEffect")
                    || name.startsWith("dispatchMediaKeyEvent")
                    || name.startsWith("setStreamMute")) {
                return defaultValue(method.getReturnType());
            }
            if (name.startsWith("requestAudioFocus")) {
                // AUDIOFOCUS_REQUEST_FAILED: sem foco,
                // como app que nao pode tocar agora.
                return 0;
            }
            if (name.startsWith("isStreamMute")) {
                return true;
            }
            if (name.startsWith("getStreamVolume")) {
                return 0;
            }
            if (name.startsWith("isMusicActive")) {
                return false;
            }
            if (name.startsWith("getRingerMode")) {
                // RINGER_MODE_SILENT no mundo mudo.
                return 0;
            }
        }
        return SandboxContext.NOT_HANDLED;
    }

    /** Vibracao desligada: aparelho sem vibrador.
     *  Cancelar segue real (parar e seguro); vibrar
     *  nao age. Ligada: delega como antes. Limite:
     *  haptic de View (performHapticFeedback) nao passa
     *  pelo Vibrator do contexto. */
    Object handleVibration(String name,
            java.lang.reflect.Method method, Object[] args) {
        if (ctx.permissions.vibrationAllowed()) {
            return SandboxContext.NOT_HANDLED;
        }
        if (name.startsWith("cancel")) return SandboxContext.NOT_HANDLED;
        // IVibrator real embrulhado pelo invoke():
        // vibrate/hasVibrator caem neste handler.
        if ("getVibrator".equals(name)
                || "getDefaultVibrator".equals(name)) {
            return SandboxContext.NOT_HANDLED;
        }
        ctx.logContainedOnce("env-toggle|vibration",
                "Vibracao desligada no Ambiente virtual: "
                        + name + " nao age (hasVibrator "
                        + "false); haptic de View e "
                        + "limite fora do Vibrator");
        if (name.startsWith("hasVibrator")
                || name.startsWith("hasAmplitudeControl")) {
            return false;
        }
        if (name.startsWith("getVibratorIds")) {
            return new int[0];
        }
        if (name.startsWith("getDefaultVibratorId")) {
            return -1;
        }
        return defaultValue(method.getReturnType());
    }

    Object defaultValue(Class<?> type) {
        if (type == void.class || type == Void.class) {
            return null;
        }
        if (type == boolean.class || type == Boolean.class) {
            return false;
        }
        if (type == int.class || type == Integer.class
                || type == short.class
                || type == Short.class
                || type == byte.class
                || type == Byte.class) {
            return 0;
        }
        if (type == long.class || type == Long.class) {
            return 0L;
        }
        if (type == float.class || type == Float.class) {
            return 0f;
        }
        if (type == double.class || type == Double.class) {
            return 0d;
        }
        if (type == char.class || type == Character.class) {
            return (char) 0;
        }
        if (List.class.isAssignableFrom(type)) {
            return new ArrayList<Object>();
        }
        if (java.util.Map.class.isAssignableFrom(type)) {
            return new java.util.HashMap<Object, Object>();
        }
        if (java.util.Set.class.isAssignableFrom(type)) {
            return new java.util.HashSet<Object>();
        }
        if (type.isArray()) {
            return java.lang.reflect.Array.newInstance(
                    type.getComponentType(), 0);
        }
        if (type == Bundle.class) {
            return new Bundle();
        }
        if (type == String.class) {
            return "";
        }
        if (type == android.os.IBinder.class) {
            return new android.os.Binder();
        }
        if (type.getName().endsWith(
                "ParceledListSlice")) {
            return parceledList(
                    new ArrayList<Object>());
        }
        if (type.getName().equals(
                "android.os.PersistableBundle")) {
            return new android.os.PersistableBundle();
        }
        if (type == android.database.Cursor.class) {
            return new android.database.MatrixCursor(
                    new String[0]);
        }
        return null;
    }
}
