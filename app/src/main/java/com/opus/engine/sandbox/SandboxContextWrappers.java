package com.opus.engine.sandbox;

import android.content.Context;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.os.Bundle;
import android.view.Display;

/**
 * Wrappers create*Context: outro SandboxContext
 * compartilhando o mesmo estado da sessao; IDE e
 * Shizuku nunca viram contexto do guest.
 */
final class SandboxContextWrappers {

    final SandboxContext ctx;

    SandboxContextWrappers(SandboxContext ctx) {
        this.ctx = ctx;
    }

    public Context createPackageContext(
            String packageName, int flags)
            throws PackageManager.NameNotFoundException {
        if (packageName != null
                && packageName.equals(ctx.getPackageName())) {
            return ctx;
        }
        if ("android".equals(packageName)) {
            return ctx.hostBase().createPackageContext(
                    packageName, flags);
        }
        // IDE e Shizuku nunca viram contexto do guest.
        if (packageName != null
                && (packageName.equals(ctx.shared.hostPackageName)
                || packageName.startsWith("moe.shizuku"))) {
            throw new PackageManager.NameNotFoundException(
                    String.valueOf(packageName));
        }
        // Outro app instalado: contexto real dele, como no
        // aparelho (recursos/identidade dele, dados dele
        // continuam protegidos pelo uid). Antes lancava
        // NameNotFound p/ app instalado e splash que le
        // recurso de app companheiro fechava.
        ctx.logContainedOnce("createPackageContext|" + packageName,
                "createPackageContext de outro app no "
                        + "preview: " + packageName
                        + " (contexto real dele, sem IDE)");
        return ctx.hostBase().createPackageContext(
                packageName, flags);
    }

    // ---------- create*Context: wrapper sandbox ----------

    public Context createConfigurationContext(
            Configuration overrideConfiguration) {
        Context base = ctx.hostBase().createConfigurationContext(
                overrideConfiguration);
        SandboxContext wrapper =
                new SandboxContext(base, ctx, ctx.deviceProtected);
        // Sem Resources novo: config nova (uiMode/rotação)
        // atualiza o Resources unico da sessao, como
        // updateConfiguration do Android real. Resources
        // paralelo com o mesmo AssetManager fazia tema de
        // um resolver valor/cookie do outro.
        if (ctx.shared.guestResources != null
                && overrideConfiguration != null) {
            android.util.DisplayMetrics metrics =
                    new android.util.DisplayMetrics();
            metrics.setTo(
                    ctx.shared.guestResources.getDisplayMetrics());
            ctx.shared.guestResources.updateConfiguration(
                    new Configuration(overrideConfiguration),
                    metrics);
        }
        return wrapper;
    }

    public Context createDisplayContext(Display display) {
        Context base = ctx.hostBase().createDisplayContext(display);
        return new SandboxContext(base, ctx, ctx.deviceProtected);
    }

    public Context createDeviceProtectedStorageContext() {
        return new SandboxContext(ctx.hostBase(), ctx, true);
    }

    public Context createCredentialProtectedStorageContext() {
        return new SandboxContext(ctx.hostBase(), ctx, false);
    }

    public Context createAttributionContext(
            String attributionTag) {
        Context base;
        try {
            base = ctx.hostBase().createAttributionContext(attributionTag);
        } catch (Throwable e) {
            base = ctx.hostBase();
        }
        SandboxContext wrapper =
                new SandboxContext(base, ctx, ctx.deviceProtected);
        wrapper.attributionTag = attributionTag;
        return wrapper;
    }

    public Context createWindowContext(int type,
                                                 Bundle options) {
        Context base;
        try {
            base = ctx.hostBase().createWindowContext(type, options);
        } catch (Throwable e) {
            base = ctx.hostBase();
        }
        return new SandboxContext(base, ctx, ctx.deviceProtected);
    }

    /** createContextForSplit pode não existir em toda API:
     *  reflexão na base, wrapper sandbox de qualquer forma. */
    public Context createContextForSplit(String splitName) {
        Context base = ctx.hostBase();
        try {
            java.lang.reflect.Method method = base.getClass()
                    .getMethod("createContextForSplit", String.class);
            Object result = method.invoke(base, splitName);
            if (result instanceof Context) base = (Context) result;
        } catch (Throwable ignored) {}
        return new SandboxContext(base, ctx, ctx.deviceProtected);
    }
}
