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
 * Ciclo de vida do guest: chamadas de lifecycle,
 * callbacks de Application/componentes e pilha.
 */
final class SandboxLifecycle {

    final SandboxRunner r;

    SandboxLifecycle(SandboxRunner r) {
        this.r = r;
    }

    // ---------- lifecycle com TCCL e exceção propagada ----------

    void callGuest(final Object target, final String name,
                           final Class<?>[] types,
                           final Object... args) {
        r.withGuestClassLoader(new Runnable() {
            @Override public void run() {
                try {
                    Method method = r.findMethod(target.getClass(),
                            name, types);
                    method.setAccessible(true);
                    method.invoke(target, args);
                } catch (java.lang.reflect.InvocationTargetException e) {
                    Throwable cause = e.getCause() == null
                            ? e : e.getCause();
                    if (cause instanceof RuntimeException) {
                        throw (RuntimeException) cause;
                    }
                    if (cause instanceof Error) {
                        throw (Error) cause;
                    }
                    throw new IllegalStateException(
                            name + " do guest falhou: "
                                    + r.causeChain(cause), cause);
                } catch (NoSuchMethodException e) {
                    // Método opcional ausente: nada a chamar.
                } catch (Exception e) {
                    throw new IllegalStateException(
                            name + " do guest falhou: "
                                    + r.causeChain(e), e);
                }
            }
        });
    }

    void callLifecycle(Activity activity, String name) {
        callGuest(activity, name, new Class<?>[0]);
    }

    /** Stop/destroy: exceção é logada, nunca engolida muda. */
    void callLifecycleQuiet(Activity activity,
                                    String name) {
        try {
            callLifecycle(activity, name);
        } catch (Throwable e) {
            r.log(name + " de "
                    + activity.getClass().getName()
                    + " falhou no stop: " + r.causeChain(e));
        }
    }

    /** dispatch* com Bundle mesmo quando o estado e null
     *  (created/postCreated/save): escolher a assinatura
     *  pelo estado null gerava NoSuchMethodException e o
     *  callback sumia. */
    static boolean dispatchNeedsBundle(String dispatchName) {
        return dispatchName.endsWith("Created")
                || dispatchName.endsWith("SaveInstanceState");
    }

    void dispatchAppCallback(String dispatchName,
                                     Activity activity,
                                     Bundle state) {
        if (r.guestApplication == null) return;
        try {
            boolean bundle = dispatchNeedsBundle(dispatchName);
            Method method = r.findMethod(
                    r.guestApplication.getClass(), dispatchName,
                    bundle
                            ? new Class<?>[]{Activity.class,
                                    Bundle.class}
                            : new Class<?>[]{Activity.class});
            method.setAccessible(true);
            if (bundle) {
                method.invoke(r.guestApplication, activity, state);
            } else {
                method.invoke(r.guestApplication, activity);
            }
        } catch (java.lang.reflect.InvocationTargetException e) {
            // Callback registrado pelo guest quebrou: erro
            // dele, visivel, sessao segue (antes sumia).
            r.logGuestError("callback " + dispatchName,
                    e.getCause() == null ? e : e.getCause());
        } catch (Throwable e) {
            // dispatch* é oculto; sem ele, callbacks registrados
            // pelo guest não são chamados pelo framework aqui.
            r.detailOnce("dispatch|" + dispatchName,
                    "Callback " + dispatchName + " da "
                            + "Application indisponível no "
                            + "preview: " + r.shortError(e));
        }
    }

    /** Assets dentro do APK do preview (entradas assets/). */
    static int countApkAssets(File apk) {
        java.util.zip.ZipFile zip = null;
        try {
            zip = new java.util.zip.ZipFile(apk);
            int count = 0;
            java.util.Enumeration<? extends
                    java.util.zip.ZipEntry> e = zip.entries();
            while (e.hasMoreElements()) {
                java.util.zip.ZipEntry entry = e.nextElement();
                if (!entry.isDirectory()
                        && entry.getName().startsWith(
                                "assets/")) {
                    count++;
                }
            }
            return count;
        } catch (Throwable e) {
            return -1;
        } finally {
            if (zip != null) {
                try { zip.close(); } catch (Throwable ignored) {}
            }
        }
    }

    /** Attrs de janela do tema da tela na caixa-preta:
     *  se dialogo ainda quebrar, o log mostra a cadeia
     *  resolvida em vez de so o NPE do decor. */
    void logThemeAttrs(SandboxEntry entry, String phase) {
        try {
            // Attrs AppCompat/Material sao do pacote do
            // guest, nao android.R.attr: ler so os de
            // framework mostrava alertDialogTheme da
            // plataforma e escondia se a cadeia AppCompat
            // (windowActionBar/colorPrimary, o que o
            // checkAppCompatTheme exige na inflacao)
            // resolveu de verdade.
            Resources res = entry.activity.getResources();
            String pkg = r.manifest.packageName;
            int appCompatActionBar = res.getIdentifier(
                    "windowActionBar", "attr", pkg);
            int colorPrimary = res.getIdentifier(
                    "colorPrimary", "attr", pkg);
            int materialDialog = res.getIdentifier(
                    "materialAlertDialogTheme", "attr", pkg);
            int appCompatDialog = res.getIdentifier(
                    "alertDialogTheme", "attr", pkg);
            String themeName;
            try {
                themeName = entry.theme == 0 ? "0"
                        : res.getResourceName(entry.theme);
            } catch (Throwable e) {
                themeName = r.hex(entry.theme)
                        + " (sem nome nos recursos)";
            }
            android.content.res.TypedArray a = entry.activity
                    .obtainStyledAttributes(new int[]{
                            android.R.attr.windowActionBar,
                            android.R.attr.windowNoTitle,
                            appCompatActionBar, colorPrimary,
                            materialDialog, appCompatDialog});
            boolean actionBar = a.getBoolean(0, false);
            boolean noTitle = a.getBoolean(1, false);
            boolean appCompatBar = appCompatActionBar != 0
                    && a.hasValue(2);
            boolean hasColorPrimary = colorPrimary != 0
                    && a.hasValue(3);
            int materialDialogTheme = a.getResourceId(4, 0);
            int appCompatDialogTheme = a.getResourceId(5, 0);
            a.recycle();
            // Attr string do tema (interpolator Material):
            // e o caminho que estourava AIOOBE com
            // AssetManager fechado. Resolver aqui prova
            // pool/cookie antes da interacao.
            String motion = "attr ausente";
            int motionAttr = res.getIdentifier(
                    "motionEasingStandardInterpolator",
                    "attr", pkg);
            if (motionAttr != 0) {
                android.util.TypedValue value =
                        new android.util.TypedValue();
                boolean resolved = entry.activity.getTheme()
                        .resolveAttribute(motionAttr, value,
                                true);
                motion = resolved
                        ? String.valueOf(value.string != null
                        ? value.string
                        : r.hex(value.resourceId))
                        : "nao resolveu";
            }
            r.blackBox("tema da tela (" + phase + ") "
                    + entry.info.name
                    + ": " + themeName
                    + " · windowActionBar=" + actionBar
                    + " · windowNoTitle=" + noTitle
                    + " · appCompatWindowActionBar="
                    + (appCompatActionBar == 0
                            ? "attr ausente"
                            : String.valueOf(appCompatBar))
                    + " · colorPrimary=" + hasColorPrimary
                    + " · materialAlertDialogTheme="
                    + r.hex(materialDialogTheme)
                    + " · alertDialogTheme="
                    + r.hex(appCompatDialogTheme)
                    + " · origemTema=" + entry.themeOrigin
                    + " · motionInterpolator=" + motion
                    + " · apkAssets="
                    + r.sandbox.guestApkAssetsCount()
                    + " · Resources@"
                    + Integer.toHexString(System
                            .identityHashCode(res))
                    + " AssetManager@"
                    + Integer.toHexString(System
                            .identityHashCode(
                                    entry.activity
                                            .getAssets())));
            // Pre-onCreate pode ser tema splash/Starting
            // sem AppCompat (postSplashScreenTheme troca
            // no installSplashScreen/setTheme do app):
            // so e erro se continuar assim pos-onCreate.
            if ("pos-onCreate".equals(phase)
                    && appCompatActionBar != 0
                    && !appCompatBar) {
                r.blackBox("ERRO: tema da tela sem attr"
                        + " AppCompat windowActionBar —"
                        + " componente AppCompat/Material vai"
                        + " falhar na inflacao (tema nao"
                        + " aplicado ou cadeia quebrada)");
            }
        } catch (Throwable e) {
            r.blackBox("tema da tela " + entry.info.name
                    + ": attrs nao lidos (" + r.shortError(e) + ")");
        }
    }

    void dispatchComponentCallbacks(String name, int level) {
        final int trimLevel = level;
        r.withGuestClassLoader(new Runnable() {
            @Override public void run() {
                try {
                    if (r.guestApplication != null) {
                        if ("onTrimMemory".equals(name)) {
                            r.guestApplication.onTrimMemory(
                                    trimLevel);
                        } else {
                            r.guestApplication.onLowMemory();
                        }
                    }
                } catch (Throwable e) {
                    android.util.Log.i("OpusSandbox", name
                            + " da Application falhou: "
                            + r.causeChain(e));
                }
                for (ContentProvider provider : r.providers) {
                    try {
                        if ("onTrimMemory".equals(name)) {
                            provider.onTrimMemory(trimLevel);
                        } else {
                            provider.onLowMemory();
                        }
                    } catch (Throwable ignored) {}
                }
                SandboxEntry top = topEntry();
                if (top != null && top.activity != null) {
                    try {
                        if ("onTrimMemory".equals(name)) {
                            top.activity.onTrimMemory(trimLevel);
                        } else {
                            top.activity.onLowMemory();
                        }
                    } catch (Throwable ignored) {}
                }
            }
        });
    }

    SandboxEntry topEntry() {
        return r.stack.isEmpty() ? null
                : r.stack.get(r.stack.size() - 1);
    }

    SandboxEntry entryOf(Activity activity) {
        for (SandboxEntry entry : r.stack) {
            if (entry.activity == activity) return entry;
        }
        return null;
    }

    public boolean isGuestActivity(Activity activity) {
        return activity != null
                && r.guestActivities.contains(activity);
    }
}
