package com.opus.engine.sandbox;

import com.opus.engine.EngineTexts;
import com.opus.engine.preview.PreviewInspector;
import android.app.Activity;
import android.app.AppComponentFactory;
import android.app.Instrumentation;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.ContentProvider;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.content.res.AssetManager;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.view.Window;
import java.io.File;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import dalvik.system.DexClassLoader;

/**
 * Proxies de servico do sistema da sessao:
 * instrumentation, ActivityTaskManager e intercept
 * de chamadas com token do guest (finish, orientacao,
 * permissao, start), restaurados no stop.
 */
final class SandboxServiceProxies {

    final SandboxTokenIntercept tokenOps = new SandboxTokenIntercept(this);

    final SandboxRunner r;

    SandboxServiceProxies(SandboxRunner r) {
        this.r = r;
    }

    // ---------- instrumentation + ActivityManager ----------

    Object activityThread() {
        try {
            Class<?> threadClass = Class.forName(
                    "android.app.ActivityThread");
            return threadClass.getMethod("currentActivityThread")
                    .invoke(null);
        } catch (Throwable e) {
            return null;
        }
    }

    void installInstrumentation(SandboxRunner.Log log) {
        try {
            Object thread = activityThread();
            if (thread == null) return;
            java.lang.reflect.Field field = thread.getClass()
                    .getDeclaredField("mInstrumentation");
            field.setAccessible(true);
            Object current = field.get(thread);
            r.originalInstrumentation =
                    current instanceof Instrumentation
                            ? (Instrumentation) current : null;
            r.instrumentation = new SandboxInstrumentation(r,
                    r.originalInstrumentation, r.guestActivities);
            field.set(thread, r.instrumentation);
        } catch (Throwable e) {
            String line = "Instrumentation da sessão não "
                    + "instalada (navegação via Activity "
                    + "pode sair do preview): " + e;
            log.onLog(line);
            r.blackBox(line);
            r.instrumentation = null;
        }
    }

    void restoreInstrumentation() {
        if (r.instrumentation == null) return;
        try {
            Object thread = activityThread();
            if (thread != null) {
                java.lang.reflect.Field field = thread.getClass()
                        .getDeclaredField("mInstrumentation");
                field.setAccessible(true);
                if (field.get(thread) == r.instrumentation) {
                    field.set(thread, r.originalInstrumentation);
                }
            }
        } catch (Throwable ignored) {}
        r.instrumentation = null;
        r.originalInstrumentation = null;
    }

    /**
     * Proxies best-effort dos servicos de Activity da sessao.
     * No Android atual o finish do guest nao passa pelo
     * IActivityManager: Activity.finish() chama
     * ActivityClient -> IActivityClientController (cacheado
     * em ActivityClient.INTERFACE_SINGLETON), e start passa
     * pelo IActivityTaskManager. Os tres singletons sao
     * proxados; chamada com o token proprio do guest e
     * respondida pela sessao e nunca chega ao sistema (o
     * token nao existe la, e o da IDE nunca e usado), o
     * resto (IDE) delega intacto ao servico real.
     * Nomes de campo conferidos no framework do aparelho
     * (Android 15): IActivityManagerSingleton e
     * IActivityTaskManagerSingleton, sem o prefixo "s" das
     * versoes antigas (mantido como fallback).
     * Se a reflexao for barrada, log curto do limite e a
     * contencao restante segura: back pela tela, poll de
     * isFinishing, permissoes pelo intent da
     * instrumentation. finish() programatico sem proxy e
     * o limite conhecido (servidor responde false e o
     * mFinished nem liga).
     */
    void installSessionServiceProxies(SandboxRunner.Log log) {
        restoreSessionServiceProxies();
        tryHiddenApiExemptions();
        java.util.List<String> installed =
                new java.util.ArrayList<String>();
        if (installServiceProxy("android.app.ActivityClient",
                new String[]{"INTERFACE_SINGLETON"},
                "android.app.IActivityClientController", true)) {
            installed.add("ActivityClient");
        }
        if (installServiceProxy(
                "android.app.ActivityTaskManager",
                new String[]{"IActivityTaskManagerSingleton",
                        "sIActivityTaskManagerSingleton"},
                "android.app.IActivityTaskManager", false)) {
            installed.add("ActivityTaskManager");
        }
        if (installServiceProxy("android.app.ActivityManager",
                new String[]{"IActivityManagerSingleton",
                        "sIActivityManagerSingleton"},
                "android.app.IActivityManager", false)) {
            installed.add("ActivityManager");
        }
        if (!installed.isEmpty()) {
            r.blackBox("Servicos da sessao interceptados ("
                    + installed + "): finish/back/permissoes/"
                    + "start do guest contidos pelo token "
                    + "proprio, IDE delegada ao servico real");
        } else {
            String line = "Servicos da sessao nao "
                    + "interceptados (reflexao barrada "
                    + "neste Android): back e permissoes "
                    + "contidos pela tela/instrumentation, "
                    + "finish() programatico pode nao "
                    + "encerrar a tela do guest";
            log.onLog(line);
            r.blackBox(line);
        }
    }

    /** Excecoes estreitas de hidden API p/ os singletons e
     *  campos que a sessao le/escreve. Best-effort: barrado,
     *  os proxies caem no limite logado acima. */
    void tryHiddenApiExemptions() {
        try {
            Class<?> vm = Class.forName(
                    "dalvik.system.VMRuntime");
            Method getRuntime = vm.getDeclaredMethod(
                    "getRuntime");
            getRuntime.setAccessible(true);
            Object runtime = getRuntime.invoke(null);
            Method setExemptions = vm.getDeclaredMethod(
                    "setHiddenApiExemptions", String[].class);
            setExemptions.setAccessible(true);
            // Lista completa (runner + servicos contidos):
            // setHiddenApiExemptions substitui, entao lista
            // parcial aqui apagaria as exemptions dos stubs.
            setExemptions.invoke(runtime, (Object) new String[]{
                    "Ljava/net/PlainSocketImpl;",
                    "Ljava/net/PlainDatagramSocketImpl;",
                    "Landroid/app/ActivityManager;",
                    "Landroid/app/ActivityTaskManager;",
                    "Landroid/app/ActivityClient;",
                    "Landroid/util/Singleton;",
                    "Landroid/view/WindowManagerGlobal;",
                    "Landroid/app/Activity;",
                    "Landroid/content/res/AssetManager;",
                    "Landroid/content/res/ApkAssets;",
                    "Landroid/app/NotificationManager;",
                    "Landroid/app/INotificationManager;",
                    "Landroid/app/AlarmManager;",
                    "Landroid/app/IAlarmManager;",
                    "Landroid/content/ClipboardManager;",
                    "Landroid/content/IClipboard;",
                    "Landroid/app/DownloadManager;",
                    "Landroid/app/AppOpsManager;",
                    "Landroid/app/IAppOpsService;",
                    "Landroid/view/autofill/AutofillManager;",
                    "Landroid/view/autofill/IAutoFillManager;",
                    "Landroid/accounts/AccountManager;",
                    "Landroid/accounts/IAccountManager;",
                    "Landroid/app/admin/DevicePolicyManager;",
                    "Landroid/app/admin/IDevicePolicyManager;",
                    "Landroid/app/job/JobScheduler;",
                    "Landroid/app/job/SystemJobScheduler;",
                    "Landroid/app/job/IJobScheduler;",
                    "Landroid/os/Vibrator;",
                    "Landroid/os/SystemVibrator;",
                    "Landroid/os/IVibrator;",
                    "Landroid/os/VibratorManager;",
                    "Landroid/os/SystemVibratorManager;",
                    "Landroid/os/IVibratorManager;",
                    "Landroid/location/LocationManager;",
                    "Landroid/location/ILocationManager;",
                    "Landroid/hardware/camera2/CameraManager;",
                    "Landroid/hardware/ICameraService;",
                    "Landroid/bluetooth/BluetoothManager;",
                    "Landroid/bluetooth/BluetoothAdapter;",
                    "Landroid/bluetooth/IBluetooth;",
                    "Landroid/bluetooth/IBluetoothManager;",
                    "Landroid/media/AudioManager;",
                    "Landroid/media/IAudioService;",
                    "Landroid/hardware/SensorManager;",
                    "Landroid/hardware/ISensorManager;",
                    "Landroid/content/pm/PackageInstaller;",
                    "Landroid/content/pm/IPackageInstaller;",
                    "Landroid/os/Looper;",
                    "Landroid/os/MessageQueue;",
                    "Lcom/android/internal/util/"
                            + "SyncResultReceiver;",
                    "Lcom/android/internal/os/"
                            + "IResultReceiver;",
                    "Landroid/os/RemoteCallback;",
                    "Landroid/view/Window;",
                    "Landroid/view/InputQueue;",
                    "Lcom/android/internal/policy/PhoneWindow;",
                    "Landroid/webkit/WebView;",
                    "Landroid/webkit/WebViewFactory;",
                    "Landroid/content/ContextWrapper;"});
        } catch (Throwable ignored) {}
    }

    boolean installServiceProxy(String ownerClass,
                                        String[] fieldNames,
                                        String ifaceName,
                                        boolean preferKnown) {
        try {
            Class<?> owner = Class.forName(ownerClass);
            Object singleton = null;
            for (String fieldName : fieldNames) {
                try {
                    java.lang.reflect.Field field = owner
                            .getDeclaredField(fieldName);
                    field.setAccessible(true);
                    singleton = field.get(null);
                    if (singleton != null) break;
                } catch (Throwable ignored) {}
            }
            if (singleton == null) return false;
            // Campo da instancia: mKnownInstance (ActivityClient
            // prefere ele ao Singleton.get()) ou mInstance do
            // android.util.Singleton.
            java.lang.reflect.Field instanceField = null;
            if (preferKnown) {
                instanceField = findFieldInHierarchy(
                        singleton.getClass(), "mKnownInstance");
            }
            if (instanceField == null) {
                instanceField = findFieldInHierarchy(
                        singleton.getClass(), "mInstance");
            }
            if (instanceField == null) return false;
            instanceField.setAccessible(true);
            Object real = instanceField.get(singleton);
            if (real == null) {
                // Forca a criacao real (Singleton.get()).
                try {
                    Method get = singleton.getClass()
                            .getMethod("get");
                    real = get.invoke(singleton);
                } catch (Throwable ignored) {}
            }
            if (real == null) return false;
            for (SandboxServiceProxy installed : r.serviceProxies) {
                if (installed.proxy == real) return true;
            }
            Class<?> iface = Class.forName(ifaceName);
            if (!iface.isInstance(real)) return false;
            final Object delegate = real;
            Object proxy = java.lang.reflect.Proxy
                    .newProxyInstance(
                            SandboxRunner.class.getClassLoader(),
                            new Class<?>[]{iface},
                            new java.lang.reflect
                                    .InvocationHandler() {
                                @Override public Object invoke(
                                        Object p, Method method,
                                        Object[] args)
                                        throws Throwable {
                                    Object handled =
                                            interceptServiceCall(
                                                    method, args);
                                    if (handled != SandboxRunner.NOT_HANDLED) {
                                        return handled;
                                    }
                                    try {
                                        return method.invoke(
                                                delegate, args);
                                    } catch (java.lang.reflect
                                            .InvocationTargetException
                                            e) {
                                        throw e.getCause();
                                    }
                                }
                            });
            SandboxServiceProxy record = new SandboxServiceProxy();
            record.singleton = singleton;
            record.instanceField = instanceField;
            record.original = instanceField.get(singleton);
            record.proxy = proxy;
            instanceField.set(singleton, proxy);
            r.serviceProxies.add(record);
            return true;
        } catch (Throwable e) {
            android.util.Log.i("OpusSandbox",
                    "proxy de sessao nao instalado ("
                            + ownerClass + "): " + r.shortError(e));
            return false;
        }
    }

    java.lang.reflect.Field findFieldInHierarchy(
            Class<?> clazz, String name) {
        Class<?> current = clazz;
        while (current != null) {
            try {
                return current.getDeclaredField(name);
            } catch (Throwable ignored) {
                current = current.getSuperclass();
            }
        }
        return null;
    }

    void restoreSessionServiceProxies() {
        for (int i = r.serviceProxies.size() - 1; i >= 0; i--) {
            SandboxServiceProxy record = r.serviceProxies.get(i);
            try {
                if (record.instanceField.get(record.singleton)
                        == record.proxy) {
                    record.instanceField.set(record.singleton,
                            record.original);
                }
            } catch (Throwable ignored) {}
        }
        r.serviceProxies.clear();
    }

    SandboxEntry entryByToken(Object token) { return tokenOps.entryByToken(token); }

    Object interceptServiceCall(Method method,
    Object[] args) { return tokenOps.interceptServiceCall(method, args); }

    Object interceptGuestTokenCall(
    final SandboxEntry entry, Method method, Object[] args) { return tokenOps.interceptGuestTokenCall(entry, method, args); }

    int guestTaskId() { return tokenOps.guestTaskId(); }

    Object defaultServiceValue(Class<?> type,
    boolean success) { return tokenOps.defaultServiceValue(type, success); }

    int hostDisplayId() { return tokenOps.hostDisplayId(); }

    Object activityThreadField(Context host, String field) { return tokenOps.activityThreadField(host, field); }

    void verifyGuestClassLoader(DexClassLoader guestLoader,
    SandboxRunner.Log log) { tokenOps.verifyGuestClassLoader(guestLoader, log); }
}
