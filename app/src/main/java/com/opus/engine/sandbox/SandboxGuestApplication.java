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
 * Factory, Application e providers do guest na
 * ordem real do Android.
 */
final class SandboxGuestApplication {

    final SandboxGuestResources res;

    SandboxGuestApplication(SandboxGuestResources res) {
        this.res = res;
    }

    AppComponentFactory instantiateFactory(SandboxRunner.Log log) {
        String name = res.r.manifest.appComponentFactory;
        if (name == null || name.isEmpty()) {
            return new AppComponentFactory();
        }
        try {
            final String factoryName = res.r.manifest.qualify(name);
            res.r.stage("launch: instanciando appComponentFactory "
                    + factoryName);
            Object factory = res.r.withGuestClassLoader(
                    new java.util.concurrent.Callable<Object>() {
                        @Override public Object call()
                                throws Exception {
                            Class<?> clazz = Class.forName(
                                    factoryName, true, res.r.loader);
                            return clazz.newInstance();
                        }
                    });
            res.r.blackBox("appComponentFactory do guest: "
                    + factoryName);
            return (AppComponentFactory) factory;
        } catch (Throwable e) {
            String line = "appComponentFactory não "
                    + "instanciou (" + res.r.causeChain(e)
                    + "): usando a padrão";
            log.onLog(line);
            res.r.blackBox(line);
            return new AppComponentFactory();
        }
    }

    /**
     * Application do guest com o contrato do Android real:
     * instantiate via factory, attachBaseContext(sandbox),
     * registro no sandbox, providers por initOrder
     * decrescente e só então onCreate, uma única vez.
     * Registrar antes faz getApplicationContext() devolver
     * esta instância em qualquer contexto do guest.
     */
    android.app.Application createGuestApplication(
            SandboxRunner.Log log) throws Exception {
        final boolean plain = res.r.manifest.applicationClass == null
                || res.r.manifest.applicationClass.isEmpty();
        android.app.Application app;
        boolean degraded = false;
        res.r.stage("launch: instanciando Application "
                + (plain ? "(padrao do manifest)"
                        : res.r.manifest.applicationClass));
        if (plain) {
            app = new android.app.Application();
        } else {
            try {
                app = res.r.withGuestClassLoader(
                        new java.util.concurrent.Callable<
                                android.app.Application>() {
                            @Override public android.app.Application
                                    call() throws Exception {
                                return res.r.componentFactory
                                        .instantiateApplication(
                                                res.r.loader,
                                                res.r.manifest
                                                        .applicationClass);
                            }
                        });
            } catch (Throwable e) {
                String line = "Application do app não "
                        + "instanciou (" + res.r.causeChain(e)
                        + "): usando Application pura no "
                        + "sandbox, sessão degradada";
                log.onLog(line);
                res.r.blackBox(line);
                app = new android.app.Application();
                degraded = true;
            }
        }
        final android.app.Application guestApp = app;
        res.r.stage("launch: attachBaseContext da Application");
        res.r.withGuestClassLoader(new Runnable() {
            @Override public void run() {
                try {
                    Method attachBase = res.r.findMethod(
                            guestApp.getClass(),
                            "attachBaseContext", Context.class);
                    attachBase.setAccessible(true);
                    attachBase.invoke(guestApp, res.r.sandbox);
                } catch (Exception e) {
                    throw new IllegalStateException(
                            "attachBaseContext da Application "
                                    + "falhou: " + res.r.causeChain(e), e);
                }
            }
        });
        res.r.sandbox.setGuestApplication(guestApp);
        createProviders(log);
        res.r.stage("launch: Application.onCreate "
                + guestApp.getClass().getName());
        try {
            res.r.withGuestClassLoader(new Runnable() {
                @Override public void run() {
                    guestApp.onCreate();
                }
            });
        } catch (Throwable e) {
            res.r.recordDebugCrash(e);
            throw new IllegalStateException(
                    "Application do app crashou no onCreate: "
                            + res.r.causeChain(e), e);
        }
        // Executada/padrao e detalhe (caixa-preta);
        // degradada ja avisou acima quando nao instanciou.
        res.r.blackBox(plain
                ? "Application padrão criada no ambiente "
                        + "(manifest sem classe)"
                : degraded
                        ? "Application pura degradada no sandbox"
                        : "Application do app executada: "
                                + res.r.manifest.applicationClass);
        return guestApp;
    }

    /**
     * Providers do guest na ordem real: initOrder decrescente,
     * attachInfo com o ProviderInfo de arquivo (authorities
     * do guest). attachInfo chama onCreate do provider.
     * Provider de outro processo é pulado e logado (preview
     * é um processo só, o da IDE).
     */
    /** Meta-data @tipo/nome do manifest texto vira ID
     *  nos recursos do guest, como no arquivo binario. */
    void resolveMetaDataRefs(ProviderInfo info) {
        if (info.metaData == null) return;
        try {
            Resources resources = res.r.sandbox.getResources();
            for (String key : new java.util.ArrayList<String>(
                    info.metaData.keySet())) {
                Object value = info.metaData.get(key);
                if (!(value instanceof String)) continue;
                String ref = ((String) value).trim();
                if (!ref.startsWith("@")) continue;
                String body = ref.substring(1);
                int slash = body.indexOf('/');
                if (slash <= 0) continue;
                int id = resources.getIdentifier(
                        body.substring(slash + 1),
                        body.substring(0, slash),
                        res.r.manifest.packageName);
                if (id != 0) info.metaData.putInt(key, id);
            }
        } catch (Throwable ignored) {}
    }

    void createProviders(SandboxRunner.Log log) throws Exception {
        res.r.providers.clear();
        res.r.providersByAuthority.clear();
        for (final ProviderInfo info
                : res.r.manifest.providersByInitOrder()) {
            if (info.processName != null
                    && !info.processName.equals(
                            res.r.manifest.packageName)) {
                String skipped = "provider pulado (outro "
                        + "processo): " + info.name + " ("
                        + info.processName + ")";
                res.r.blackBox(skipped);
                continue;
            }
            // ETAPA antes de instanciar/attachInfo: o
            // onCreate do provider roda dentro do
            // attachInfo e pode matar o processo (OOM,
            // nativo, System.exit). Sem esta linha o log
            // parava em "provider inicializado" do
            // anterior, sem dizer quem estava subindo.
            res.r.stage("launch: provider subindo: " + info.name
                    + " · authority " + info.authority
                    + " · initOrder " + info.initOrder);
            try {
                ContentProvider provider = res.r.withGuestClassLoader(
                        new java.util.concurrent.Callable<
                                ContentProvider>() {
                            @Override public ContentProvider call()
                                    throws Exception {
                                ContentProvider created =
                                        res.r.componentFactory
                                                .instantiateProvider(
                                                        res.r.loader,
                                                        info.name);
                                // Registry antes do attachInfo:
                                // provider que consulta a si
                                // mesmo no onCreate se acha.
                                res.r.providers.add(created);
                                if (info.authority != null) {
                                    for (String authority : info
                                            .authority.split(";")) {
                                        res.r.providersByAuthority.put(
                                                authority.trim(),
                                                created);
                                    }
                                }
                                ProviderInfo copy =
                                        new ProviderInfo(info);
                                copy.applicationInfo = res.r.sandbox
                                        .getApplicationInfo();
                                resolveMetaDataRefs(copy);
                                created.attachInfo(res.r.sandbox, copy);
                                return created;
                            }
                        });
                String up = "provider inicializado: "
                        + info.name + " · authority "
                        + info.authority + " · initOrder "
                        + info.initOrder;
                res.r.blackBox(up);
            } catch (Throwable e) {
                res.r.recordDebugCrash(e);
                String failed = "provider falhou ao subir: "
                        + info.name + ": " + res.r.causeChain(e);
                // Sem log.onLog aqui: o throw vira a
                // linha de erro do console uma vez so
                // (antes duplicava provider falhou).
                res.r.blackBox(failed);
                throw new IllegalStateException(failed, e);
            }
        }
    }

    public ContentProvider providerForAuthority(
            String authority) {
        return authority == null ? null
                : res.r.providersByAuthority.get(authority);
    }

    public boolean isGuestAuthority(String authority) {
        return authority != null
                && (res.r.providersByAuthority.containsKey(authority)
                        || res.r.manifest != null
                                && res.r.manifest
                                        .archiveProviderByAuthority(
                                                authority) != null);
    }
}
