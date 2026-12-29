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
 * Servicos e broadcasts do guest na sessao local:
 * start/bind/stop e receivers do manifest.
 */
final class SandboxGuestServices {

    final SandboxRunner r;

    SandboxGuestServices(SandboxRunner r) {
        this.r = r;
    }

    // ---------- services locais do guest ----------

    String resolveGuestServiceClass(Intent intent) {
        if (intent == null) return null;
        ComponentName component = intent.getComponent();
        if (component != null) {
            if (r.manifest.packageName.equals(
                    component.getPackageName())) {
                return component.getClassName();
            }
            // Mesmo criterio das activities: classe
            // declarada do guest e servico interno mesmo
            // com pacote do intent divergente.
            String className = component.getClassName();
            return r.manifest.services.contains(className)
                    || r.manifest.archiveService(className)
                            != null ? className : null;
        }
        if (intent.getPackage() != null
                && r.manifest.packageName.equals(
                        intent.getPackage())
                && r.manifest.services.size() == 1) {
            return r.manifest.services.get(0);
        }
        return null;
    }

    SandboxServiceEntry ensureService(final String className,
                                       final Intent intent)
            throws Exception {
        SandboxServiceEntry existing = r.services.get(className);
        if (existing != null) return existing;
        Service service = r.withGuestClassLoader(
                new java.util.concurrent.Callable<Service>() {
                    @Override public Service call()
                            throws Exception {
                        return r.componentFactory
                                .instantiateService(r.loader,
                                        className, intent);
                    }
                });
        final SandboxServiceEntry entry = new SandboxServiceEntry();
        entry.service = service;
        ServiceInfo archive = r.manifest.archiveService(className);
        entry.info = archive != null
                ? new ServiceInfo(archive) : new ServiceInfo();
        entry.info.packageName = r.manifest.packageName;
        entry.info.name = className;
        entry.info.applicationInfo = r.sandbox.getApplicationInfo();
        r.withGuestClassLoader(new Runnable() {
            @Override public void run() {
                try {
                    Method attachBase = r.findMethod(
                            entry.service.getClass(),
                            "attachBaseContext", Context.class);
                    attachBase.setAccessible(true);
                    attachBase.invoke(entry.service, r.sandbox);
                } catch (Exception e) {
                    throw new IllegalStateException(
                            "attachBaseContext do service "
                                    + "falhou: " + r.causeChain(e), e);
                }
                setFieldQuiet(entry.service, "mApplication",
                        r.guestApplication);
                setFieldQuiet(entry.service, "mClassName",
                        className);
                setFieldQuiet(entry.service, "mToken",
                        new android.os.Binder());
            }
        });
        r.services.put(className, entry);
        r.callGuest(service, "onCreate", new Class<?>[0]);
        r.detail("Service do guest criado: " + className);
        return entry;
    }

    void setFieldQuiet(Object target, String name,
                               Object value) {
        try {
            Class<?> clazz = target.getClass();
            while (clazz != null) {
                try {
                    java.lang.reflect.Field field =
                            clazz.getDeclaredField(name);
                    field.setAccessible(true);
                    field.set(target, value);
                    return;
                } catch (NoSuchFieldException e) {
                    clazz = clazz.getSuperclass();
                }
            }
        } catch (Throwable ignored) {}
    }

    public ComponentName startGuestService(
            Intent intent, boolean foreground) {
        if (!r.sessionActive) return null;
        String className = resolveGuestServiceClass(intent);
        if (className == null) {
            r.detailOnce("startServiceExterno|" + intent,
                    "startService externo contido no "
                            + "preview: " + intent);
            return null;
        }
        try {
            SandboxServiceEntry entry = ensureService(className, intent);
            entry.started = true;
            final int startId = ++entry.startId;
            final Intent serviceIntent = intent;
            final Service service = entry.service;
            r.withGuestClassLoader(new Runnable() {
                @Override public void run() {
                    service.onStartCommand(serviceIntent, 0,
                            startId);
                }
            });
            if (foreground) {
                r.detailOnce("foregroundLocal|" + className,
                        "startForegroundService local: "
                                + className
                                + " (notificação de "
                                + "foreground não é postada "
                                + "no preview)");
            }
            return new ComponentName(r.manifest.packageName,
                    className);
        } catch (Throwable e) {
            // Service que quebra no carregamento nao fecha
            // o app inteiro: erro visivel, sessao segue.
            r.logGuestError("startService " + className, e);
            return null;
        }
    }

    public boolean stopGuestService(Intent intent) {
        String className = resolveGuestServiceClass(intent);
        if (className == null) return false;
        SandboxServiceEntry entry = r.services.get(className);
        if (entry == null || !entry.started) return false;
        entry.started = false;
        if (entry.bindings.isEmpty()) {
            destroyService(className, entry);
        }
        return true;
    }

    void destroyService(String className,
                                SandboxServiceEntry entry) {
        r.services.remove(className);
        try {
            r.callGuest(entry.service, "onDestroy",
                    new Class<?>[0]);
        } catch (Throwable e) {
            android.util.Log.i("OpusSandbox",
                    "onDestroy do service " + className
                            + " falhou: " + r.causeChain(e));
        }
    }

    public boolean bindGuestService(
            final Intent intent,
            final ServiceConnection connection, int flags) {
        if (!r.sessionActive || connection == null) return false;
        String className = resolveGuestServiceClass(intent);
        if (className == null) {
            r.detailOnce("bindServiceExterno|" + intent,
                    "bindService externo contido no "
                            + "preview: " + intent);
            return false;
        }
        try {
            if (!r.services.containsKey(className)
                    && (flags & Context.BIND_AUTO_CREATE) == 0) {
                return false;
            }
            final SandboxServiceEntry entry =
                    ensureService(className, intent);
            final IBinder binder = r.withGuestClassLoader(
                    new java.util.concurrent.Callable<IBinder>() {
                        @Override public IBinder call() {
                            return entry.service.onBind(intent);
                        }
                    });
            entry.bindings.put(connection, binder);
            final ComponentName component = new ComponentName(
                    r.manifest.packageName, className);
            r.mainHandler.post(new Runnable() {
                @Override public void run() {
                    try {
                        r.withGuestClassLoader(new Runnable() {
                            @Override public void run() {
                                connection.onServiceConnected(
                                        component, binder);
                            }
                        });
                    } catch (Throwable e) {
                        r.logGuestError(
                                "onServiceConnected", e);
                    }
                }
            });
            return true;
        } catch (Throwable e) {
            r.logGuestError("bindService " + className, e);
            return false;
        }
    }

    public void unbindGuestService(
            ServiceConnection connection) {
        if (connection == null) return;
        java.util.List<String> names =
                new java.util.ArrayList<String>(r.services.keySet());
        for (String className : names) {
            SandboxServiceEntry entry = r.services.get(className);
            if (entry == null
                    || !entry.bindings.containsKey(connection)) {
                continue;
            }
            entry.bindings.remove(connection);
            try {
                r.callGuest(entry.service, "onUnbind",
                        new Class<?>[]{Intent.class},
                        new Intent().setComponent(
                                new ComponentName(
                                        r.manifest.packageName,
                                        className)));
            } catch (Throwable e) {
                android.util.Log.i("OpusSandbox",
                        "onUnbind falhou: " + r.causeChain(e));
            }
            if (entry.bindings.isEmpty() && !entry.started) {
                destroyService(className, entry);
            }
        }
    }

    // ---------- broadcast local entre componentes ----------

    public void sendGuestBroadcast(
            final Intent intent, boolean ordered,
            BroadcastReceiver resultReceiver, Handler scheduler,
            int initialCode, String initialData,
            Bundle initialExtras) {
        if (!r.sessionActive || intent == null) return;
        Runnable deliver = new Runnable() {
            @Override public void run() {
                deliverBroadcast(intent, ordered, resultReceiver,
                        initialCode, initialData, initialExtras);
            }
        };
        if (scheduler != null
                && scheduler.getLooper()
                        != Looper.getMainLooper()) {
            scheduler.post(deliver);
        } else if (Looper.myLooper()
                == Looper.getMainLooper()) {
            deliver.run();
        } else {
            r.mainHandler.post(deliver);
        }
    }

    void deliverBroadcast(Intent intent, boolean ordered,
                                  BroadcastReceiver resultReceiver,
                                  int initialCode,
                                  String initialData,
                                  Bundle initialExtras) {
        try {
            java.util.List<BroadcastReceiver> targets =
                    new java.util.ArrayList<BroadcastReceiver>();
            ComponentName component = intent.getComponent();
            if (component != null
                    && r.manifest.packageName.equals(
                            component.getPackageName())) {
                BroadcastReceiver receiver = instantiateReceiver(
                        component.getClassName(), intent);
                if (receiver != null) targets.add(receiver);
            } else if (component == null) {
                if (r.sandbox != null) {
                    targets.addAll(
                            r.sandbox.localReceiversFor(intent));
                }
                for (String className : r.manifest.receivers) {
                    java.util.List<String> actions =
                            r.manifest.receiverActions
                                    .get(className);
                    if (actions != null
                            && intent.getAction() != null
                            && actions.contains(
                                    intent.getAction())) {
                        BroadcastReceiver receiver =
                                instantiateReceiver(className,
                                        intent);
                        if (receiver != null) {
                            targets.add(receiver);
                        }
                    }
                }
            } else {
                r.detailOnce("broadcastExterno|" + intent,
                        "sendBroadcast externo contido no "
                                + "preview: " + intent);
                return;
            }
            for (final BroadcastReceiver receiver : targets) {
                r.withGuestClassLoader(new Runnable() {
                    @Override public void run() {
                        receiver.onReceive(r.sandbox, intent);
                    }
                });
                if (ordered && receiver.getAbortBroadcast()) {
                    break;
                }
            }
            if (resultReceiver != null) {
                final BroadcastReceiver result = resultReceiver;
                r.withGuestClassLoader(new Runnable() {
                    @Override public void run() {
                        result.onReceive(r.sandbox, intent);
                    }
                });
            }
        } catch (Throwable e) {
            r.logGuestError("broadcast local "
                    + (intent == null ? "?"
                            : String.valueOf(
                                    intent.getAction())), e);
        }
    }

    BroadcastReceiver instantiateReceiver(
            final String className, final Intent intent) {
        try {
            return r.withGuestClassLoader(
                    new java.util.concurrent.Callable<
                            BroadcastReceiver>() {
                        @Override public BroadcastReceiver call()
                                throws Exception {
                            return r.componentFactory
                                    .instantiateReceiver(r.loader,
                                            className, intent);
                        }
                    });
        } catch (Throwable e) {
            r.log("Receiver do guest não instanciou: " + className
                    + " (" + r.causeChain(e) + ")");
            return null;
        }
    }
}
