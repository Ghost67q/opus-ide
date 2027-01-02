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
 * Clone contido de manager do sistema: classe real
 * do framework com binder trocado por proxy local
 * (SandboxContainedHandler) e identidade do guest.
 */
final class SandboxServiceClone {

    final SandboxContextServices svc;

    SandboxServiceClone(SandboxContextServices svc) {
        this.svc = svc;
    }

    /** Excecoes estreitas de hidden API p/ campos/ctors
     *  dos managers contidos. Inclui os prefixos do runner
     *  porque setHiddenApiExemptions substitui a lista:
     *  chamar so com os daqui removeria os dele. */
    synchronized void tryServiceExemptions() {
        if (svc.ctx.hiddenExemptionsTried) return;
        svc.ctx.hiddenExemptionsTried = true;
        try {
            Class<?> vm = Class.forName(
                    "dalvik.system.VMRuntime");
            java.lang.reflect.Method getRuntime =
                    vm.getDeclaredMethod("getRuntime");
            getRuntime.setAccessible(true);
            Object runtime = getRuntime.invoke(null);
            java.lang.reflect.Method setExemptions =
                    vm.getDeclaredMethod(
                            "setHiddenApiExemptions",
                            String[].class);
            setExemptions.setAccessible(true);
            setExemptions.invoke(runtime, (Object) new String[]{
                    "Ljava/net/PlainSocketImpl;",
                    "Ljava/net/PlainDatagramSocketImpl;",
                    "Landroid/app/ActivityManager;",
                    "Landroid/app/ActivityTaskManager;",
                    "Landroid/app/ActivityClient;",
                    "Landroid/util/Singleton;",
                    "Landroid/view/WindowManagerGlobal;",
                    "Landroid/app/Activity;",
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
                    "Landroid/net/ConnectivityManager;",
                    "Landroid/net/IConnectivityManager;",
                    "Landroid/net/wifi/WifiManager;",
                    "Landroid/net/wifi/IWifiManager;",
                    "Landroid/net/wifi/WifiInfo;",
                    "Landroid/os/PowerManager;",
                    "Landroid/os/IPowerManager;",
                    "Landroid/os/IThermalService;",
                    "Landroid/content/pm/ShortcutManager;",
                    "Landroid/content/pm/IShortcutService;",
                    "Landroid/content/pm/LauncherApps;",
                    "Landroid/content/pm/ILauncherApps;",
                    "Landroid/os/UserManager;",
                    "Landroid/os/IUserManager;",
                    "Landroid/os/storage/StorageManager;",
                    "Landroid/os/storage/IStorageManager;",
                    "Landroid/hardware/usb/UsbManager;",
                    "Landroid/hardware/usb/IUsbManager;",
                    "Landroid/print/PrintManager;",
                    "Landroid/print/IPrintManager;",
                    "Landroid/hardware/ConsumerIrManager;",
                    "Landroid/hardware/IConsumerIrService;",
                    "Landroid/content/RestrictionsManager;",
                    "Landroid/content/IRestrictionsManager;",
                    "Landroid/media/tv/TvInputManager;",
                    "Landroid/media/tv/ITvInputManager;",
                    "Landroid/companion/CompanionDeviceManager;",
                    "Landroid/companion/ICompanionDeviceManager;",
                    "Landroid/content/pm/CrossProfileApps;",
                    "Landroid/content/pm/ICrossProfileApps;",
                    "Landroid/app/role/RoleManager;",
                    "Landroid/app/role/IRoleManager;",
                    "Landroid/permission/PermissionManager;",
                    "Landroid/permission/IPermissionManager;",
                    "Landroid/appwidget/AppWidgetManager;",
                    "Landroid/appwidget/IAppWidgetService;",
                    "Lcom/android/internal/appwidget/IAppWidgetService;",
                    "Landroid/media/session/MediaSessionManager;",
                    "Landroid/media/session/ISessionManager;",
                    "Landroid/media/projection/MediaProjectionManager;",
                    "Landroid/media/projection/IMediaProjectionManager;",
                    "Landroid/app/SearchManager;",
                    "Landroid/app/ISearchManager;",
                    "Landroid/app/KeyguardManager;",
                    "Landroid/app/IActivityManager;",
                    "Landroid/view/IWindowManager;",
                    "Landroid/view/accessibility/AccessibilityManager;",
                    "Landroid/view/accessibility/IAccessibilityManager;",
                    "Landroid/app/usage/UsageStatsManager;",
                    "Landroid/app/usage/IUsageStatsManager;",
                    "Landroid/app/usage/StorageStatsManager;",
                    "Landroid/app/usage/IStorageStatsManager;",
                    "Landroid/hardware/biometrics/BiometricManager;",
                    "Landroid/hardware/biometrics/IAuthService;",
                    "Landroid/hardware/fingerprint/FingerprintManager;",
                    "Landroid/hardware/fingerprint/IFingerprintService;",
                    "Landroid/credentials/CredentialManager;",
                    "Landroid/credentials/ICredentialManager;",
                    "Landroid/media/midi/MidiManager;",
                    "Landroid/media/midi/IMidiManager;",
                    "Landroid/net/EthernetManager;",
                    "Landroid/net/nsd/NsdManager;",
                    "Landroid/net/wifi/p2p/WifiP2pManager;",
                    "Landroid/net/wifi/aware/WifiAwareManager;",
                    "Landroid/net/wifi/rtt/WifiRttManager;",
                    "Landroid/content/res/AssetManager;",
                    "Landroid/content/res/ApkAssets;",
                    "Lcom/android/internal/util/"
                            + "SyncResultReceiver;",
                    "Lcom/android/internal/os/"
                            + "IResultReceiver;",
                    "Landroid/os/RemoteCallback;"});
        } catch (Throwable ignored) {}
    }

    /** Stub local cacheado por sessao, ou null se nao
     *  materializou (chamador decide real x null). */
    Object containedService(String name) {
        synchronized (svc.ctx.shared.containedServices) {
            Object cached = svc.ctx.shared.containedServices.get(name);
            if (cached != null) return cached;
        }
        Object real = svc.ctx.hostSystemService(name);
        if (real == null) return null;
        try {
            Object stub = cloneWithLocalService(name, real);
            if ("camera".equals(name)) {
                verifyContainedCamera(stub);
            } else if ("bluetooth".equals(name)) {
                containBluetoothAdapter(stub);
            }
            synchronized (svc.ctx.shared.containedServices) {
                svc.ctx.shared.containedServices.put(name, stub);
            }
            svc.ctx.logContainedService(name);
            return stub;
        } catch (Throwable e) {
            svc.ctx.logContainedOnce("service-stub-fail|" + name,
                    "Stub local de " + name
                            + " nao materializou: " + e);
            return null;
        }
    }

    /** PackageInstaller contido p/ o PM do guest: sessoes
     *  vazias, instalar nao age como IDE. */
    Object containedPackageInstaller(Object real) {
        String key = "package_installer";
        synchronized (svc.ctx.shared.containedServices) {
            Object cached = svc.ctx.shared.containedServices.get(key);
            if (cached != null) return cached;
        }
        if (real == null) return null;
        try {
            Object stub = cloneWithLocalService(key, real);
            synchronized (svc.ctx.shared.containedServices) {
                svc.ctx.shared.containedServices.put(key, stub);
            }
            svc.ctx.logContainedOnce("service|package_installer",
                    "PackageInstaller contido no preview: "
                            + "sessoes locais vazias, instalar "
                            + "nao age como IDE");
            return stub;
        } catch (Throwable e) {
            svc.ctx.logContainedOnce("service-stub-fail|installer",
                    "Stub de PackageInstaller nao "
                            + "materializou: " + e);
            return null;
        }
    }

    /**
     * Clone da classe real do manager com contexto do
     * guest e binder do servico trocado por proxy local.
     * Subclasse nao compila (ctor do framework e oculto e
     * AutofillManager e final); proxy de interface nao
     * passa no cast p/ a classe concreta. Clone+proxy e
     * o caminho que mantem tipo e semantica.
     */
    Object cloneWithLocalService(String name,
                                         Object real)
            throws Exception {
        tryServiceExemptions();
        java.lang.reflect.Field serviceField =
                findServiceField(real.getClass());
        Object proxy = null;
        Object realService = null;
        if (serviceField != null) {
            serviceField.setAccessible(true);
            realService = serviceField.get(real);
            Class<?> iface = serviceField.getType();
            proxy = java.lang.reflect.Proxy.newProxyInstance(
                    iface.getClassLoader(),
                    new Class<?>[]{iface},
                    new SandboxContainedHandler(svc.ctx, name, realService));
        }
        // Manager sem campo de servico: clone seria o real
        // disfarcado (metodo chama servico estatico). So
        // passa onde a acao ja e barrada fora do clone:
        // activity/notification pelo pacote/permissao do
        // sistema, download pelo ContentResolver contido,
        // vibrator pelo VibratorManager contido trocado em
        // replaceIdentityFields. O resto vira null logado
        // (sem recurso) em vez de vazar real.
        if (proxy == null
                && !Context.ACTIVITY_SERVICE.equals(name)
                && !Context.NOTIFICATION_SERVICE.equals(name)
                && !Context.DOWNLOAD_SERVICE.equals(name)
                && !Context.VIBRATOR_SERVICE.equals(name)
                && !Context.JOB_SCHEDULER_SERVICE
                        .equals(name)
                && !"camera".equals(name)
                && !"bluetooth".equals(name)) {
            throw new IllegalStateException(
                    "manager sem campo de servico para "
                            + "stub local: "
                            + real.getClass().getName());
        }
        Object clone = constructClone(name, real, proxy);
        if (clone == null) {
            clone = allocateClone(real);
            copyFields(real, clone);
        }
        if (serviceField != null && proxy != null) {
            // Ctor pode ignorar o proxy e buscar o servico
            // real estatico: confere e troca na marra; se
            // nao trocar, stub nao materializou.
            serviceField.setAccessible(true);
            if (serviceField.get(clone) != proxy) {
                try {
                    serviceField.set(clone, proxy);
                } catch (Throwable ignored) {}
            }
            if (serviceField.get(clone) != proxy) {
                throw new IllegalStateException(
                        "campo de servico nao trocou");
            }
        }
        replaceIdentityFields(clone);
        return clone;
    }

    java.lang.reflect.Field findServiceField(
            Class<?> clazz) {
        java.lang.reflect.Field fallback = null;
        java.lang.reflect.Field named = null;
        String simple = clazz.getSimpleName();
        for (Class<?> current = clazz; current != null;
                current = current.getSuperclass()) {
            for (java.lang.reflect.Field field
                    : current.getDeclaredFields()) {
                if (java.lang.reflect.Modifier.isStatic(
                        field.getModifiers())
                        || !field.getType().isInterface()) {
                    continue;
                }
                String fieldName = field.getName();
                if ("mService".equals(fieldName)
                        || "mBinder".equals(fieldName)
                        || "mInstaller".equals(fieldName)) {
                    return field;
                }
                String type = field.getType().getName();
                if (!type.startsWith("android.")
                        && !type.startsWith(
                                "com.android.")) {
                    continue;
                }
                // Interface do proprio manager antes de
                // qualquer outra (PermissionManager tem
                // IPackageManager e IPermissionManager;
                // StorageManager, IStorageManager).
                if (field.getType().getSimpleName()
                        .equals("I" + simple)) {
                    named = field;
                } else if (fallback == null) {
                    fallback = field;
                }
            }
        }
        return named != null ? named : fallback;
    }

    Object constructClone(String name, Object real,
                                  Object proxy) {
        java.lang.reflect.Constructor<?>[] ctors =
                real.getClass().getDeclaredConstructors();
        // Mais parametros primeiro: ctor completo do
        // framework antes do vazio de teste.
        java.util.Arrays.sort(ctors,
                new java.util.Comparator<
                        java.lang.reflect.Constructor<?>>() {
                    @Override public int compare(
                            java.lang.reflect.Constructor<?> a,
                            java.lang.reflect.Constructor<?> b) {
                        return b.getParameterTypes().length
                                - a.getParameterTypes().length;
                    }
                });
        for (java.lang.reflect.Constructor<?> ctor : ctors) {
            Class<?>[] params = ctor.getParameterTypes();
            if (params.length == 0) continue;
            Object[] args = new Object[params.length];
            boolean fillable = true;
            for (int i = 0; i < params.length; i++) {
                args[i] = constructorArg(name, real, proxy,
                        params[i]);
                if (args[i] == null && params[i].isPrimitive()) {
                    fillable = false;
                    break;
                }
            }
            if (!fillable) continue;
            try {
                ctor.setAccessible(true);
                return ctor.newInstance(args);
            } catch (Throwable ignored) {}
        }
        return null;
    }

    Object constructorArg(String name, Object real,
                                  Object proxy,
                                  Class<?> type) {
        if (type == Context.class
                || type.isInstance(svc.ctx)) {
            return svc.ctx;
        }
        if (proxy != null && type.isInstance(proxy)) {
            return proxy;
        }
        if (type == android.content.ContentResolver.class) {
            return svc.ctx.getContentResolver();
        }
        if (type == int.class || type == Integer.class) {
            if (name.contains("alarm")
                    || name.contains("wifi")) {
                return svc.ctx.getApplicationInfo().targetSdkVersion;
            }
            if (name.contains("vibrator")) return -1;
            return 0;
        }
        if (type == long.class || type == Long.class) {
            return 0L;
        }
        if (type == boolean.class || type == Boolean.class) {
            return false;
        }
        if (type == String.class) {
            return name.contains("job") ? null
                    : svc.ctx.getPackageName();
        }
        if (type == android.os.UserHandle.class) {
            return android.os.Process.myUserHandle();
        }
        if (type == Handler.class) {
            return new Handler(
                    android.os.Looper.getMainLooper());
        }
        if (type == android.os.Looper.class) {
            return android.os.Looper.getMainLooper();
        }
        if (type == java.util.concurrent.Executor.class) {
            return svc.ctx.hostBase().getMainExecutor();
        }
        // Valor real de campo do mesmo tipo (ex.: Uri base
        // do DownloadManager), sem identidade de pacote.
        for (Class<?> current = real.getClass();
                current != null;
                current = current.getSuperclass()) {
            for (java.lang.reflect.Field field
                    : current.getDeclaredFields()) {
                if (field.getType() == type
                        && !java.lang.reflect.Modifier
                                .isStatic(field.getModifiers())) {
                    try {
                        field.setAccessible(true);
                        return field.get(real);
                    } catch (Throwable ignored) {}
                }
            }
        }
        return null;
    }

    Object allocateClone(Object real) throws Exception {
        Class<?> unsafeClass =
                Class.forName("sun.misc.Unsafe");
        java.lang.reflect.Field theUnsafe =
                unsafeClass.getDeclaredField("theUnsafe");
        theUnsafe.setAccessible(true);
        Object unsafe = theUnsafe.get(null);
        java.lang.reflect.Method allocate =
                unsafeClass.getMethod("allocateInstance",
                        Class.class);
        return allocate.invoke(unsafe, real.getClass());
    }

    void copyFields(Object from, Object to) {
        for (Class<?> current = from.getClass();
                current != null;
                current = current.getSuperclass()) {
            for (java.lang.reflect.Field field
                    : current.getDeclaredFields()) {
                if (java.lang.reflect.Modifier.isStatic(
                        field.getModifiers())) {
                    continue;
                }
                try {
                    field.setAccessible(true);
                    field.set(to, field.get(from));
                } catch (Throwable ignored) {}
            }
        }
    }

    /** Camera contida/simulada: clone com contexto do
     *  guest. Lista/caracteristicas sao as publicas do
     *  aparelho (o que app sem CAMERA ve); abrir passa
     *  o pacote do guest ao sistema, que barra sem
     *  permissao real daquele pacote — nunca abre
     *  como IDE. Sem frame falso Camera2 (limite
     *  declarado). Se o contexto do clone nao for o
     *  do guest, nao materializou: null logado em vez
     *  de manager real disfarcado. */
    void verifyContainedCamera(Object clone)
            throws Exception {
        boolean guestContext = false;
        for (Class<?> current = clone.getClass();
                current != null;
                current = current.getSuperclass()) {
            for (java.lang.reflect.Field field
                    : current.getDeclaredFields()) {
                if (java.lang.reflect.Modifier.isStatic(
                        field.getModifiers())
                        || field.getType()
                                != Context.class) {
                    continue;
                }
                field.setAccessible(true);
                if (field.get(clone) == svc.ctx) {
                    guestContext = true;
                }
            }
        }
        if (!guestContext) {
            throw new IllegalStateException(
                    "CameraManager clone sem contexto"
                            + " do guest");
        }
    }

    /** Bluetooth contido/simulado: manager clone com
     *  adapter clone cujos binders (IBluetooth/
     *  IBluetoothManager) sao proxy local desligado/
     *  sem pareados. Adapter real dentro do manager
     *  vazaria pareados se a IDE tem BLUETOOTH_CONNECT
     *  de outro projeto. BluetoothAdapter estatico
     *  nao passa pelo contexto: limite declarado. */
    void containBluetoothAdapter(Object clone)
            throws Exception {
        java.lang.reflect.Field adapterField = null;
        for (Class<?> current = clone.getClass();
                current != null && adapterField == null;
                current = current.getSuperclass()) {
            for (java.lang.reflect.Field field
                    : current.getDeclaredFields()) {
                if (!java.lang.reflect.Modifier.isStatic(
                        field.getModifiers())
                        && "android.bluetooth"
                                .concat(".BluetoothAdapter")
                                .equals(field.getType()
                                        .getName())) {
                    adapterField = field;
                    break;
                }
            }
        }
        if (adapterField == null) {
            throw new IllegalStateException(
                    "BluetoothManager sem campo adapter"
                            + " para conter");
        }
        adapterField.setAccessible(true);
        Object realAdapter = adapterField.get(clone);
        if (realAdapter == null) return;
        Object adapter = allocateClone(realAdapter);
        copyFields(realAdapter, adapter);
        for (Class<?> current = adapter.getClass();
                current != null;
                current = current.getSuperclass()) {
            for (java.lang.reflect.Field field
                    : current.getDeclaredFields()) {
                if (java.lang.reflect.Modifier.isStatic(
                        field.getModifiers())) {
                    continue;
                }
                try {
                    field.setAccessible(true);
                    Class<?> type = field.getType();
                    if (type == Context.class) {
                        field.set(adapter, svc.ctx);
                    } else if (type.isInterface()
                            && (type.getName().startsWith(
                                    "android.bluetooth")
                                    || type.getName()
                                            .startsWith(
                                                    "android.os"))) {
                        Object proxy = java.lang.reflect
                                .Proxy.newProxyInstance(
                                        type.getClassLoader(),
                                        new Class<?>[]{type},
                                        new SandboxContainedHandler(
                                                svc.ctx,
                                                "bluetooth",
                                                field.get(adapter)));
                        field.set(adapter, proxy);
                    } else if (type.getName().contains(
                            "BluetoothLeScanner")
                            || type.getName().contains(
                                    "BluetoothLeAdvertiser")
                            || type.getName().contains(
                                    "BluetoothGatt")) {
                        // Desligado coerente: sem scanner/
                        // advertiser/gatt reais cacheados.
                        field.set(adapter, null);
                    }
                } catch (Throwable ignored) {}
            }
        }
        // Confere: nenhum binder real sobrou no adapter.
        for (Class<?> current = adapter.getClass();
                current != null;
                current = current.getSuperclass()) {
            for (java.lang.reflect.Field field
                    : current.getDeclaredFields()) {
                if (java.lang.reflect.Modifier.isStatic(
                        field.getModifiers())
                        || !field.getType().isInterface()
                        || !field.getType().getName()
                                .startsWith(
                                        "android.bluetooth")) {
                    continue;
                }
                field.setAccessible(true);
                Object value = field.get(adapter);
                if (value != null
                        && !java.lang.reflect.Proxy
                                .isProxyClass(
                                        value.getClass())) {
                    throw new IllegalStateException(
                            "binder bluetooth real sobrou"
                                    + " no adapter contido: "
                                    + field.getName());
                }
            }
        }
        adapterField.set(clone, adapter);
        if (adapterField.get(clone) != adapter) {
            throw new IllegalStateException(
                    "adapter contido nao trocou");
        }
    }

    /** Identidade do clone aponta para o guest, nunca
     *  para a IDE: contexto, resolver, PackageManager,
     *  Resources e managers aninhados copiados do real
     *  (LauncherApps.mPm/mUserManager, StorageManager
     *  .mAppOps, SystemVibrator.mVibratorManager...)
     *  viram os contidos da sessao. */
    void replaceIdentityFields(Object clone) {
        for (Class<?> current = clone.getClass();
                current != null;
                current = current.getSuperclass()) {
            for (java.lang.reflect.Field field
                    : current.getDeclaredFields()) {
                if (java.lang.reflect.Modifier.isStatic(
                        field.getModifiers())) {
                    continue;
                }
                try {
                    Class<?> type = field.getType();
                    Object value = null;
                    boolean replace = true;
                    if (type == Context.class) {
                        value = svc.ctx;
                    } else if (type == android.content
                            .ContentResolver.class) {
                        value = svc.ctx.getContentResolver();
                    } else if (type == PackageManager.class) {
                        value = svc.ctx.getPackageManager();
                    } else if (type == Resources.class) {
                        value = svc.ctx.getResources();
                    } else if ("android.os.UserManager"
                            .equals(type.getName())) {
                        value = containedService("user");
                    } else if ("android.os.VibratorManager"
                            .equals(type.getName())) {
                        value = containedService(
                                "vibrator_manager");
                    } else if ("android.app.AppOpsManager"
                            .equals(type.getName())) {
                        value = containedService("appops");
                    } else if ("android.app.ActivityManager"
                            .equals(type.getName())) {
                        value = containedService("activity");
                    } else if (("android.app"
                            + ".NotificationManager")
                            .equals(type.getName())) {
                        value = containedService(
                                "notification");
                    } else if (("android.location"
                            + ".LocationManager")
                            .equals(type.getName())) {
                        value = containedService("location");
                    } else if ("android.os.PowerManager"
                            .equals(type.getName())) {
                        value = containedService("power");
                    } else {
                        replace = false;
                    }
                    if (replace && value != null
                            && type.isInstance(value)) {
                        field.setAccessible(true);
                        field.set(clone, value);
                    }
                } catch (Throwable ignored) {}
            }
        }
    }
}
