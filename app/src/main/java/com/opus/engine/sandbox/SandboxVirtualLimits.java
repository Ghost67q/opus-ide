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
 * Limites do Ambiente virtual na sessao: internet
 * (trava de socket), cache e RAM (watchdog), e o
 * registro dos toggles na caixa-preta.
 */
final class SandboxVirtualLimits {

    final SandboxRunner r;

    SandboxVirtualLimits(SandboxRunner r) {
        this.r = r;
    }

    /**
     * Internet + limites da sessao: registra a trava de
     * socket e o watchdog de RAM/cache. Baseline de heap
     * e o usado antes do guest rodar (embutido: delta
     * aproximado do guest; isolado: processo e so dele).
     */
    void startVirtualLimits(SandboxRunner.Prepared prepared) {
        try {
            SandboxPermissions perms = prepared.permissions;
            if (perms == null) return;
            r.virtualGuardLoader = prepared.loader;
            boolean guardActive = SandboxNetworkGuard.register(
                    prepared.loader, perms.networkAllowed(),
                    r.isolatedProcess);
            r.blackBox("internet do ambiente: "
                    + (perms.networkAllowed() ? "ligada"
                            : "desligada")
                    + " · trava de socket "
                    + (guardActive ? "ativa (TCP"
                            + (SandboxNetworkGuard.udpActive()
                                    ? "+UDP" : "") + ")"
                            : "indisponivel neste aparelho"
                                    + " (delegate da plataforma"
                                    + " nao materializou)")
                    + " · limite cache "
                    + (perms.cacheLimitMb() > 0
                            ? perms.cacheLimitMb() + " MB"
                            : "sem limite")
                    + " · limite RAM "
                    + (perms.ramLimitMb() > 0
                            ? perms.ramLimitMb() + " MB"
                            : "sem limite")
                    + " · sensores "
                    + onOff(perms.sensorsAllowed())
                    + " · vibracao "
                    + onOff(perms.vibrationAllowed())
                    + " · som " + onOff(perms.soundAllowed())
                    + " · volume "
                    + onOff(perms.volumeAllowed())
                    + " · orientacao "
                    + onOff(perms.orientationAllowed())
                    + " · clipboard "
                    + onOff(perms.clipboardAllowed())
                    + " · notificacoes "
                    + onOff(perms.notificationsAllowed()));
            if (perms.cacheLimitMb() <= 0
                    && perms.ramLimitMb() <= 0) {
                return;
            }
            r.virtualHeapBaseline = usedHeap();
            final SandboxStorage storage = prepared.storage;
            final int cacheMb = perms.cacheLimitMb();
            final int ramMb = perms.ramLimitMb();
            Thread thread = new Thread(new Runnable() {
                @Override public void run() {
                    while (r.sessionActive
                            && r.virtualLimitsThread
                                    == Thread.currentThread()) {
                        try {
                            Thread.sleep(2000);
                        } catch (InterruptedException e) {
                            return;
                        }
                        if (!r.sessionActive) return;
                        try {
                            if (cacheMb > 0 && storage != null) {
                                storage.pruneCache(
                                        cacheMb * 1048576L);
                            }
                            if (ramMb > 0) {
                                long used = usedHeap()
                                        - r.virtualHeapBaseline;
                                if (used > ramMb * 1048576L) {
                                    final String reason =
                                            "limite de RAM do"
                                            + " ambiente virtual"
                                            + " atingido ("
                                            + ramMb + " MB)";
                                    r.blackBox(reason + ": heap"
                                            + " do ambiente ~"
                                            + (used / 1048576L)
                                            + " MB");
                                    r.mainHandler.post(
                                            new Runnable() {
                                        @Override
                                        public void run() {
                                            if (r.sessionActive) {
                                                r.stopWithReason(
                                                        reason);
                                            }
                                        }
                                    });
                                    return;
                                }
                            }
                        } catch (Throwable ignored) {}
                    }
                }
            }, "opus-virtual-limits");
            thread.setDaemon(true);
            r.virtualLimitsThread = thread;
            thread.start();
        } catch (Throwable e) {
            r.blackBox("limites do ambiente nao aplicados: " + e);
        }
    }

    void stopVirtualLimits() {
        Thread thread = r.virtualLimitsThread;
        r.virtualLimitsThread = null;
        if (thread != null) thread.interrupt();
        if (r.virtualGuardLoader != null) {
            SandboxNetworkGuard.unregister(r.virtualGuardLoader);
            r.virtualGuardLoader = null;
        }
    }

    private static String onOff(boolean allowed) {
        return allowed ? "ligado" : "desligado";
    }

    static long usedHeap() {
        Runtime runtime = Runtime.getRuntime();
        return runtime.totalMemory() - runtime.freeMemory();
    }
}
