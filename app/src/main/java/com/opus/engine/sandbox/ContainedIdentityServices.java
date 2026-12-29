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
 * Servicos contidos de identidade/verdade do
 * aparelho: activity, location, rede negada, power,
 * permission, user/launcher e biometric.
 */
final class ContainedIdentityServices {

    final SandboxContainedHandler h;

    ContainedIdentityServices(SandboxContainedHandler h) {
        this.h = h;
    }

    /** Identidade de processo do guest: biblioteca que
     *  le processo atual nao pode enxergar a IDE como
     *  processo do app. Delega ao servico real e troca
     *  a entrada deste processo pela identidade do
     *  guest; o resto do ActivityManager segue real. */
    Object handleActivityIdentity(String name,
            java.lang.reflect.Method method, Object[] args) {
        if (!name.contains("RunningAppProcess")) {
            return SandboxContext.NOT_HANDLED;
        }
        Object result;
        try {
            result = h.delegate(method, args);
        } catch (Throwable e) {
            result = null;
        }
        List<android.app.ActivityManager
                .RunningAppProcessInfo> out =
                new ArrayList<android.app.ActivityManager
                        .RunningAppProcessInfo>();
        boolean mine = false;
        if (result instanceof List) {
            for (Object item : (List<?>) result) {
                if (!(item instanceof android.app
                        .ActivityManager
                        .RunningAppProcessInfo)) {
                    continue;
                }
                android.app.ActivityManager
                        .RunningAppProcessInfo info =
                        (android.app.ActivityManager
                                .RunningAppProcessInfo) item;
                if (info.pid == android.os.Process.myPid()) {
                    info.processName = h.ctx.getPackageName();
                    info.pkgList = new String[]{
                            h.ctx.getPackageName()};
                    mine = true;
                } else if (h.ctx.shared.hostPackageName != null
                        && h.ctx.shared.hostPackageName.equals(
                                info.processName)) {
                    continue;
                }
                out.add(info);
            }
        }
        if (!mine) {
            android.app.ActivityManager
                    .RunningAppProcessInfo info =
                    new android.app.ActivityManager
                            .RunningAppProcessInfo();
            info.pid = android.os.Process.myPid();
            info.uid = android.os.Process.myUid();
            info.processName = h.ctx.getPackageName();
            info.pkgList = new String[]{h.ctx.getPackageName()};
            info.importance = android.app.ActivityManager
                    .RunningAppProcessInfo
                    .IMPORTANCE_FOREGROUND;
            out.add(0, info);
        }
        return out;
    }

    boolean isLocationReveal(String name) {
        return name.contains("LastKnownLocation")
                || name.contains("LastLocation")
                || name.contains("requestLocationUpdates")
                || name.contains("getCurrentLocation")
                || name.contains("addProximityAlert")
                || name.contains("registerGnss")
                || name.contains("addNmeaListener")
                || name.contains("requestGeofence")
                || name.contains("addGeofences")
                || name.contains("registerAntennaInfo")
                || "sendExtraCommand".equals(name);
    }

    /** Localizacao pelo toggle, como Android real:
     *  sem permissao, metodo que revela posicao lanca
     *  SecurityException (nao devolve null); so coarse,
     *  ultima posicao sai borrada e updates nao
     *  entregam posicao fina; fine concedido delega e
     *  a parede do sistema (IDE sem localizacao real)
     *  vira resposta vazia logada em delegate(). */
    Object handleLocation(String name,
            java.lang.reflect.Method method,
            Object[] args) {
        if (!isLocationReveal(name)) {
            return SandboxContext.NOT_HANDLED;
        }
        boolean fine = h.ctx.checkSelfPermission(
                "android.permission"
                        + ".ACCESS_FINE_LOCATION")
                == PackageManager.PERMISSION_GRANTED;
        boolean coarse = h.ctx.checkSelfPermission(
                "android.permission"
                        + ".ACCESS_COARSE_LOCATION")
                == PackageManager.PERMISSION_GRANTED;
        if (!fine && !coarse) {
            h.ctx.logContainedOnce("location-toggle",
                    EngineTexts.t("s_tx_eng_112", "Localizacao negada pelo toggle: {0}", name));
            throw new SecurityException(
                    "Permission Denial: " + name
                            + " requires "
                            + "ACCESS_FINE_LOCATION or "
                            + "ACCESS_COARSE_LOCATION");
        }
        if (!fine) {
            if (name.contains("LastLocation")
                    || name.contains(
                            "LastKnownLocation")) {
                try {
                    Object result =
                            h.delegate(method, args);
                    return fuzzLocation(result);
                } catch (Throwable e) {
                    return null;
                }
            }
            h.ctx.logContainedOnce("location-coarse",
                    "Location so coarse no preview: "
                            + name
                            + " sem entrega fina "
                            + "(ultima posicao borrada)");
            return h.defaultValue(method.getReturnType());
        }
        return SandboxContext.NOT_HANDLED;
    }

    Object fuzzLocation(Object result) {
        if (!(result instanceof android.location
                .Location)) {
            return result;
        }
        android.location.Location real =
                (android.location.Location) result;
        android.location.Location fuzzed =
                new android.location.Location(
                        real.getProvider());
        fuzzed.setLatitude(Math.round(
                real.getLatitude() * 100.0) / 100.0);
        fuzzed.setLongitude(Math.round(
                real.getLongitude() * 100.0) / 100.0);
        fuzzed.setAccuracy(Math.max(1000f,
                real.getAccuracy()));
        fuzzed.setTime(real.getTime());
        fuzzed.setElapsedRealtimeNanos(
                real.getElapsedRealtimeNanos());
        return fuzzed;
    }

    /** Sem rede (toggle desligado): connectivity/wifi
     *  respondem como aparelho sem rede. Callback de
     *  requestNetwork recebe onUnavailable; registro
     *  de callback fica silencioso, como sem rede. */
    Object handleNoNetwork(String name,
            java.lang.reflect.Method method,
            Object[] args) {
        if (name.contains("requestNetwork")) {
            notifyNetworkUnavailable(args);
            return h.defaultValue(method.getReturnType());
        }
        if ("getRestrictBackgroundStatus".equals(name)) {
            return 3;
        }
        if ("getWifiApState".equals(name)) {
            return 11;
        }
        if ("getWifiState".equals(name)) {
            return 1;
        }
        if ("getConnectionInfo".equals(name)) {
            try {
                java.lang.reflect.Constructor<?> ctor =
                        android.net.wifi.WifiInfo.class
                                .getDeclaredConstructor();
                ctor.setAccessible(true);
                return ctor.newInstance();
            } catch (Throwable e) {
                return null;
            }
        }
        if (name.contains("bindProcessToNetwork")
                || name.contains(
                        "setProcessDefaultNetwork")) {
            return false;
        }
        return h.defaultValue(method.getReturnType());
    }

    void notifyNetworkUnavailable(
            final Object[] args) {
        new Handler(android.os.Looper.getMainLooper())
                .postDelayed(new Runnable() {
            @Override public void run() {
                for (Object arg : args) {
                    if (arg == null) continue;
                    try {
                        arg.getClass().getMethod(
                                "onUnavailable")
                                .invoke(arg);
                    } catch (Throwable ignored) {}
                }
            }
        }, 200);
    }

    /** Power local: tela ligada (verdade), wake lock
     *  aceito sem drenar como IDE, reboot/dormir
     *  barrados como sem permissao de assinatura. */
    Object handlePower(String name,
            java.lang.reflect.Method method,
            Object[] args) {
        if ("isInteractive".equals(name)
                || "isScreenOn".equals(name)
                || "isWakeLockLevelSupported"
                        .equals(name)) {
            return true;
        }
        if ("isIgnoringBatteryOptimizations"
                .equals(name)) {
            return h.ctx.checkSelfPermission(
                    "android.permission"
                            + ".REQUEST_IGNORE"
                            + "_BATTERY_OPTIMIZATIONS")
                    == PackageManager
                            .PERMISSION_GRANTED;
        }
        if ("reboot".equals(name)
                || "shutdown".equals(name)
                || "goToSleep".equals(name)
                || "wakeUp".equals(name)
                || "userActivity".equals(name)) {
            throw new SecurityException(
                    "Permission Denial: " + name
                            + " requires signature "
                            + "permission");
        }
        if (name.contains("WakeLock")) {
            h.ctx.logContainedOnce("power-wakelock",
                    "WakeLock do guest local na "
                            + "sessao (nao segura o "
                            + "aparelho como IDE)");
            return h.defaultValue(method.getReturnType());
        }
        return h.defaultValue(method.getReturnType());
    }

    /** PermissionManager pelo toggle: check responde
     *  o toggle (nunca o 0 padrao = concedido),
     *  metadado de permissao delega (verdade do
     *  sistema), conceder/revogar fica contido. */
    Object handlePermissionService(String name,
            java.lang.reflect.Method method,
            Object[] args) {
        if (name.contains("checkPermission")
                || name.contains("checkUidPermission")) {
            String permission = null;
            for (Object arg : args) {
                if (arg instanceof String
                        && ((String) arg).contains(
                                ".permission.")) {
                    permission = (String) arg;
                    break;
                }
            }
            if (permission == null) {
                return PackageManager
                        .PERMISSION_DENIED;
            }
            return h.ctx.checkSelfPermission(permission);
        }
        if (name.contains("getPermissionInfo")
                || name.contains("getPermissionGroupInfo")
                || name.contains("queryPermissionsByGroup")
                || name.contains("getAllPermissionGroups")) {
            try {
                return h.delegate(method, args);
            } catch (Throwable e) {
                return h.defaultValue(
                        method.getReturnType());
            }
        }
        if (name.contains("shouldShowRequest")) {
            return false;
        }
        if (name.startsWith("grant")
                || name.startsWith("revoke")
                || name.contains("updatePermissionFlags")
                || name.contains("setPermissionPolicy")) {
            h.ctx.logContainedOnce("permission-action",
                    "PermissionManager." + name
                            + " contido no preview "
                            + "(nao concede/revoga "
                            + "como IDE)");
            return h.defaultValue(method.getReturnType());
        }
        return h.defaultValue(method.getReturnType());
    }

    /** Verdades minimas que nao podem cair no padrao
     *  vazio: usuario atual desbloqueado (biblioteca
     *  que le locked adia trabalho para sempre), perfil
     *  atual do launcher e espaco do sandbox. O resto
     *  segue vazio/sem recurso. */
    Object handleDeviceTruth(String name,
            java.lang.reflect.Method method,
            Object[] args) {
        if ("isUserUnlocked".equals(name)
                || "isUserUnlockingOrUnlocked"
                        .equals(name)
                || "isUserRunning".equals(name)
                || "isUserForeground".equals(name)
                || "isUserVisible".equals(name)) {
            return true;
        }
        if ("getProfiles".equals(name)
                && "launcher_apps".equals(h.service)) {
            List<Object> out = new ArrayList<Object>();
            out.add(android.os.Process.myUserHandle());
            return out;
        }
        if (name.contains("FreeBytes")
                || name.contains("getFreeBytes")) {
            return h.ctx.storage.root.getFreeSpace();
        }
        if (name.contains("TotalBytes")
                || name.contains("getTotalBytes")
                || "getCacheQuotaBytes".equals(name)) {
            return h.ctx.storage.root.getTotalSpace();
        }
        if ("isQuotaSupported".equals(name)) {
            return false;
        }
        if ("allocateBytes".equals(name)) {
            for (Object arg : args) {
                if (arg instanceof Long) return arg;
            }
            return 0L;
        }
        if (name.contains("queryStats")) {
            try {
                java.lang.reflect.Constructor<?> ctor =
                        Class.forName("android.app.usage"
                                + ".StorageStats")
                                .getDeclaredConstructor(
                                        long.class,
                                        long.class,
                                        long.class);
                ctor.setAccessible(true);
                return ctor.newInstance(0L, 0L, 0L);
            } catch (Throwable e) {
                return null;
            }
        }
        return h.defaultValue(method.getReturnType());
    }

    /** Biometria sem hardware no preview: canAuthenticate
     *  nao pode cair no 0 padrao (SUCCESS). */
    Object handleBiometric(String name,
            java.lang.reflect.Method method,
            Object[] args) {
        if ("canAuthenticate".equals(name)) {
            return 12;
        }
        if ("authenticate".equals(name)) {
            notifyBiometricError(args);
            return h.defaultValue(method.getReturnType());
        }
        return h.defaultValue(method.getReturnType());
    }

    void notifyBiometricError(
            final Object[] args) {
        new Handler(android.os.Looper.getMainLooper())
                .postDelayed(new Runnable() {
            @Override public void run() {
                for (Object arg : args) {
                    if (arg == null) continue;
                    try {
                        arg.getClass().getMethod(
                                "onError", int.class,
                                int.class, int.class)
                                .invoke(arg, 0, 12, 0);
                        continue;
                    } catch (Throwable ignored) {}
                    try {
                        arg.getClass().getMethod(
                                "onError", int.class,
                                int.class)
                                .invoke(arg, 12, 0);
                    } catch (Throwable ignored) {}
                }
            }
        }, 200);
    }
}
