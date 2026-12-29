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
 * Intercept de chamadas com token do guest:
 * finish, orientacao (toggle do Ambiente virtual),
 * permissao e start contidos na sessao.
 */
final class SandboxTokenIntercept {

    final SandboxServiceProxies proxies;

    SandboxTokenIntercept(SandboxServiceProxies proxies) {
        this.proxies = proxies;
    }

    SandboxEntry entryByToken(Object token) {
        if (token == null) return null;
        for (SandboxEntry entry : proxies.r.stack) {
            if (entry.token == token) return entry;
        }
        return null;
    }

    Object interceptServiceCall(Method method,
                                        Object[] args) {
        if (!proxies.r.sessionActive || args == null) return proxies.r.NOT_HANDLED;
        try {
            for (Object arg : args) {
                SandboxEntry entry = entryByToken(arg);
                if (entry != null) {
                    return interceptGuestTokenCall(
                            entry, method, args);
                }
            }
            String name = method.getName();
            if ((name.startsWith("startActivity")
                    || name.startsWith("startActivities"))
                    && proxies.r.manifest != null) {
                Intent intent = null;
                boolean guestCaller = false;
                int requestCode = -1;
                for (Object arg : args) {
                    if (arg instanceof Intent) {
                        intent = (Intent) arg;
                    }
                    if (arg instanceof String
                            && proxies.r.manifest.packageName.equals(arg)) {
                        guestCaller = true;
                    }
                }
                if (guestCaller && intent != null) {
                    final Intent target = intent;
                    final int code = requestCode;
                    proxies.r.mainHandler.post(new Runnable() {
                        @Override public void run() {
                            SandboxEntry top = proxies.r.topEntry();
                            proxies.r.startGuestActivity(
                                    top == null ? null
                                            : top.activity,
                                    target, code, null);
                        }
                    });
                    return defaultServiceValue(
                            method.getReturnType(), true);
                }
            }
            if (name.equals("requestPermissions")
                    && proxies.r.manifest != null) {
                String[] permissions = null;
                boolean guestCaller = false;
                int requestCode = 0;
                for (Object arg : args) {
                    if (arg instanceof String[]) {
                        permissions = (String[]) arg;
                    }
                    if (arg instanceof String
                            && proxies.r.manifest.packageName.equals(arg)) {
                        guestCaller = true;
                    }
                    if (arg instanceof Integer) {
                        requestCode = (Integer) arg;
                    }
                }
                SandboxEntry top = proxies.r.topEntry();
                if (guestCaller && permissions != null
                        && top != null) {
                    proxies.r.dispatchPermissionResult(top.activity,
                            requestCode, permissions);
                    return null;
                }
            }
        } catch (Throwable e) {
            // Token do guest NUNCA delega ao servico real
            // (o servidor nao conhece o token e a resposta
            // dele quebrava o chamador em silencio): padrao
            // contido + erro visivel. Sem token do guest, a
            // chamada e da IDE e delega intacta.
            for (Object arg : args) {
                if (entryByToken(arg) != null) {
                    proxies.r.logGuestError("serviço da sessão "
                            + method.getName(), e);
                    return defaultServiceValue(
                            method.getReturnType(), false);
                }
            }
            android.util.Log.i("OpusSandbox",
                    "interceptacao de servico falhou: "
                            + proxies.r.shortError(e));
        }
        return proxies.r.NOT_HANDLED;
    }

    /**
     * Chamada de servico com o token proprio do guest:
     * respondida pela sessao, nunca delegada (o servidor
     * nao conhece o token e a IDE nao pode ser alvo).
     * finish/back encerram a tela do guest, orientacao e
     * task ficam contidos, o resto devolve o padrao do
     * tipo de retorno.
     */
    Object interceptGuestTokenCall(
            final SandboxEntry entry, Method method, Object[] args) {
        String name = method.getName();
        if (name.equals("finishActivity")
                || name.equals("navigateUpTo")) {
            proxies.r.mainHandler.post(new Runnable() {
                @Override public void run() {
                    try {
                        proxies.r.finishEntry(entry,
                                name + " do guest");
                    } catch (Throwable e) {
                        proxies.r.logGuestError(name + " do guest", e);
                    }
                }
            });
            return Boolean.TRUE;
        }
        if (name.equals("finishActivityAffinity")) {
            proxies.r.mainHandler.post(new Runnable() {
                @Override public void run() {
                    try {
                        while (!proxies.r.stack.isEmpty()) {
                            proxies.r.destroyEntry(
                                    proxies.r.stack.get(proxies.r.stack.size() - 1),
                                    false);
                        }
                        proxies.r.finishSession("finishAffinity do guest");
                    } catch (Throwable e) {
                        proxies.r.logGuestError(
                                "finishAffinity do guest", e);
                    }
                }
            });
            return Boolean.TRUE;
        }
        if (name.equals("finishSubActivity")) {
            int requestCode = -1;
            for (Object arg : args) {
                if (arg instanceof Integer) {
                    requestCode = (Integer) arg;
                }
            }
            final int code = requestCode;
            proxies.r.mainHandler.post(new Runnable() {
                @Override public void run() {
                    try {
                        for (SandboxEntry candidate
                                : new java.util.ArrayList<SandboxEntry>(
                                        proxies.r.stack)) {
                            if (candidate.caller
                                            == entry.activity
                                    && candidate.requestCode
                                            == code) {
                                proxies.r.finishEntry(candidate,
                                        "finishSubActivity"
                                                + " do guest");
                                return;
                            }
                        }
                    } catch (Throwable e) {
                        proxies.r.logGuestError(
                                "finishSubActivity do guest",
                                e);
                    }
                }
            });
            return null;
        }
        if (name.equals("onBackPressed")) {
            // Back preditivo/dispatcher sem callback: o
            // sistema pediria finish; aqui encerra a tela
            // do guest, nunca a IDE.
            proxies.r.mainHandler.post(new Runnable() {
                @Override public void run() {
                    try {
                        proxies.r.finishEntry(entry,
                                "onBackPressed do sistema");
                    } catch (Throwable e) {
                        proxies.r.logGuestError(
                                "onBackPressed do sistema", e);
                    }
                }
            });
            return null;
        }
        if (name.equals("moveActivityTaskToBack")) {
            proxies.r.detailOnce("moveTaskToBack",
                    "moveTaskToBack do guest contido: preview "
                            + "segue visível na IDE (sem task "
                            + "própria para mandar ao fundo)");
            return Boolean.TRUE;
        }
        if (name.equals("setRequestedOrientation")) {
            if (proxies.r.sessionPermissions != null
                    && !proxies.r.sessionPermissions
                            .orientationAllowed()) {
                proxies.r.detailOnce("env-toggle|orientation",
                        "Orientacao desligada no "
                                + "Ambiente virtual: "
                                + "setRequestedOrientation "
                                + "do guest ignorado, "
                                + "orientacao pedida segue "
                                + "UNSPECIFIED");
                return null;
            }
            for (Object arg : args) {
                if (arg instanceof Integer) {
                    entry.requestedOrientation =
                            (Integer) arg;
                }
            }
            return null;
        }
        if (name.equals("getRequestedOrientation")) {
            return Integer.valueOf(entry.requestedOrientation);
        }
        if (name.equals("getTaskForActivity")) {
            // Id estavel e positivo como no Android real:
            // -1 fazia app que confere getTaskId() tratar a
            // tela como fora de task e encerrar sozinho.
            return Integer.valueOf(guestTaskId());
        }
        if (name.equals("getDisplayId")) {
            return Integer.valueOf(hostDisplayId());
        }
        if (name.equals("isTopOfTask")) {
            return Boolean.valueOf(proxies.r.topEntry() == entry);
        }
        if (name.equals("willActivityBeVisible")) {
            return Boolean.TRUE;
        }
        if (name.equals("getCallingActivity")) {
            return entry.caller == null || proxies.r.manifest == null
                    ? null : new ComponentName(
                            proxies.r.manifest.packageName,
                            entry.caller.getClass().getName());
        }
        if (name.equals("getCallingPackage")
                || name.equals("getLaunchedFromPackage")
                || name.equals("getActivityCallerPackage")) {
            return proxies.r.manifest == null ? null
                    : proxies.r.manifest.packageName;
        }
        if (name.equals("getActivityCallerUid")
                || name.equals("getLaunchedFromUid")) {
            return Integer.valueOf(
                    android.os.Process.myUid());
        }
        if (name.equals("checkActivityCallerContentUriPermission")) {
            return Integer.valueOf(
                    PackageManager.PERMISSION_DENIED);
        }
        if (name.equals("getActivityTokenBelow")) {
            int index = proxies.r.stack.indexOf(entry);
            return index > 0
                    ? proxies.r.stack.get(index - 1).token : null;
        }
        if (name.equals("getTaskConfiguration")) {
            return proxies.r.lastConfiguration == null ? null
                    : new Configuration(proxies.r.lastConfiguration);
        }
        if (name.equals("requestPermissions")) {
            String[] permissions = null;
            int requestCode = 0;
            for (Object arg : args) {
                if (arg instanceof String[]) {
                    permissions = (String[]) arg;
                }
                if (arg instanceof Integer) {
                    requestCode = (Integer) arg;
                }
            }
            if (permissions != null) {
                proxies.r.dispatchPermissionResult(entry.activity,
                        requestCode, permissions);
            }
            return null;
        }
        if (name.startsWith("startActivity")
                || name.startsWith("startActivities")) {
            Intent intent = null;
            for (Object arg : args) {
                if (arg instanceof Intent) {
                    intent = (Intent) arg;
                    break;
                }
            }
            if (intent != null) {
                final Intent target = intent;
                // IActivityTaskManager.startActivity:
                // requestCode na posicao 7 da assinatura.
                final int code = args.length > 7
                        && args[7] instanceof Integer
                        ? (Integer) args[7] : -1;
                proxies.r.mainHandler.post(new Runnable() {
                    @Override public void run() {
                        proxies.r.startGuestActivity(entry.activity,
                                target, code, null);
                    }
                });
            }
            return defaultServiceValue(
                    method.getReturnType(), true);
        }
        // Chamada com token do guest sem resposta real da
        // sessao: padrao do tipo, gravado na caixa-preta
        // 1x por metodo — API que o app chama no
        // carregamento e recebe null/false nao some do
        // diagnostico, mas nao despeja no console.
        proxies.r.detailOnce("serviceDefault|" + name,
                "Serviço da sessão sem resposta real para "
                        + name + " do guest: devolvido padrão "
                        + "contido (null/0/false)");
        return defaultServiceValue(method.getReturnType(),
                false);
    }

    /** Task id estavel da sessao (positivo, como o real). */
    int guestTaskId() {
        return 100000 + (int) (proxies.r.generation.get() % 100000);
    }

    Object defaultServiceValue(Class<?> type,
                                       boolean success) {
        if (type == boolean.class) {
            return Boolean.valueOf(success);
        }
        if (type == int.class) return Integer.valueOf(0);
        if (type == long.class) return Long.valueOf(0L);
        if (type == float.class) return Float.valueOf(0f);
        if (type == double.class) return Double.valueOf(0d);
        if (type == short.class) return Short.valueOf((short) 0);
        if (type == byte.class) return Byte.valueOf((byte) 0);
        if (type == char.class) return Character.valueOf('\0');
        return null;
    }

    int hostDisplayId() {
        try {
            if (proxies.r.hostContext instanceof Activity) {
                View decor = ((Activity) proxies.r.hostContext)
                        .getWindow().peekDecorView();
                if (decor != null && decor.getDisplay() != null) {
                    return decor.getDisplay().getDisplayId();
                }
            }
        } catch (Throwable ignored) {}
        return 0;
    }

    Object activityThreadField(Context host, String field) {
        try {
            Object thread = proxies.r.activityThread();
            if (thread == null) return null;
            java.lang.reflect.Field f =
                    thread.getClass().getDeclaredField(field);
            f.setAccessible(true);
            return f.get(thread);
        } catch (Throwable ignored) {
            return null;
        }
    }

    /**
     * Prova do parent do guest no launch: framework Android
     * visível (mesma classe do host) e classe da IDE fora.
     * Framework invisível falha cedo com causa curta, em vez
     * de despejar ClassNotFound de cada classe do guest.
     */
    void verifyGuestClassLoader(DexClassLoader guestLoader,
                                        SandboxRunner.Log log) {
        try {
            Class<?> app = guestLoader.loadClass(
                    "android.app.Application");
            if (app != android.app.Application.class) {
                throw new IllegalStateException(
                        "framework do guest com identidade "
                                + "diferente do host");
            }
        } catch (ClassNotFoundException e) {
            throw new IllegalStateException(
                    "classloader do guest sem framework Android: "
                            + proxies.r.causeChain(e), e);
        }
        boolean ideVisible;
        try {
            guestLoader.loadClass(SandboxRunner.class.getName());
            ideVisible = true;
        } catch (Throwable e) {
            ideVisible = false;
        }
        String line = "Classloader do guest: framework "
                + "Android visível, classes da IDE "
                + (ideVisible ? "VISÍVEIS (contenção falhou)"
                        : "fora do ambiente");
        proxies.r.blackBox(line);
        if (ideVisible) log.onLog("ERRO: " + line);
    }
}
