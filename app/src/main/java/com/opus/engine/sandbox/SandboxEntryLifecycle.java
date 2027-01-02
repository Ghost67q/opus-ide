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
 * Ciclo de vida de uma tela do guest: push, pause,
 * resume, destroy e limpeza de janelas.
 */
final class SandboxEntryLifecycle {

    final SandboxActivityStack stack;

    SandboxEntryLifecycle(SandboxActivityStack stack) {
        this.stack = stack;
    }

    void deliverNewIntent(final SandboxEntry entry,
                                  final Intent intent) {
        stack.r.withGuestClassLoader(new Runnable() {
            @Override public void run() {
                entry.activity.setIntent(intent);
                entry.intent = intent;
            }
        });
        stack.r.callGuest(entry.activity, "onNewIntent",
                new Class<?>[]{Intent.class}, intent);
        try {
            Method method = stack.r.findMethod(
                    stack.r.guestApplication.getClass(),
                    "dispatchActivityNewIntent", Activity.class,
                    Intent.class);
            method.setAccessible(true);
            method.invoke(stack.r.guestApplication, entry.activity,
                    intent);
        } catch (Throwable ignored) {}
    }

    SandboxEntry pushActivity(final Intent intent,
                               Activity caller, int requestCode,
                               Bundle savedState) throws Exception {
        final String className =
                stack.r.resolveGuestActivityClass(intent);
        if (className == null) {
            throw new IllegalStateException(
                    "Activity fora do guest: " + intent);
        }
        SandboxEntry previous = stack.r.topEntry();
        if (previous != null && previous.resumed) {
            pauseEntry(previous);
            saveEntryState(previous);
        }
        final SandboxEntry entry = new SandboxEntry();
        entry.intent = intent;
        entry.caller = caller;
        entry.requestCode = requestCode;
        entry.savedState = savedState;
        entry.info = stack.r.activityInfoFor(className);
        stack.r.stage("tela criando: " + className);
        Activity activity;
        try {
            activity = stack.r.withGuestClassLoader(
                    new java.util.concurrent.Callable<Activity>() {
                        @Override public Activity call()
                                throws Exception {
                            return stack.r.componentFactory
                                    .instantiateActivity(stack.r.loader,
                                            className, intent);
                        }
                    });
        } catch (Throwable e) {
            // Causa real primeiro: classe existe mas o
            // inicializador/ctor falhou nao e "classe nao
            // encontrada" — embrulho enganoso escondia a
            // causa (ex.: biblioteca nao inicializada).
            boolean missing = e instanceof ClassNotFoundException
                    || e.getCause() instanceof
                            ClassNotFoundException;
            throw new IllegalStateException(missing
                    ? EngineTexts.t("s_tx_eng_98", "Classe nao encontrada no app: {0} ({1})", className, stack.r.causeChain(e))
                    : EngineTexts.t("s_tx_eng_99", "Falha ao criar a tela {0}: {1}",
                            className, stack.r.causeChain(e)), e);
        }
        entry.activity = activity;
        stack.r.guestActivities.add(activity);
        stack.r.stack.add(entry);
        stack.r.guest = activity;
        // Tema da tela resolvido ANTES do attach, como no
        // Android real (ActivityInfo.theme ou, sem ele, o
        // tema da application — nunca o tema da tela
        // inicial). Attach cria a PhoneWindow com esse tema
        // e a base da tela carrega o mesmo: dialogo criado
        // da tela resolve windowNoTitle/windowActionBar/
        // alertDialogTheme da cadeia certa. Antes o tema
        // era reaplicado depois do attach sobre um contexto
        // base compartilhado com tema unico da sessao, e
        // dialogo Material/AppCompat podia montar decor de
        // titulo com FEATURE_ACTION_BAR setada e sem
        // action_bar no layout: NPE em
        // WindowDecorActionBar.getDecorToolbar.
        int theme = entry.info.theme != 0 ? entry.info.theme
                : stack.r.sandbox.getApplicationInfo().theme;
        if (theme == 0 && stack.r.guestRes != null) {
            theme = stack.r.guestRes.appTheme;
        }
        entry.theme = theme;
        entry.themeOrigin = SandboxBlackBox.themeOriginLabel(
                entry.info.theme,
                stack.r.sandbox.getApplicationInfo().theme, theme);
        entry.info.theme = theme;
        entry.baseContext = stack.r.sandbox.forActivity(theme);
        stack.r.stage("tela attach: " + className);
        stack.r.attachGuest(entry);
        stack.r.logThemeAttrs(entry, "pre-onCreate");
        // create/postCreate/start/restore/resume/postResume:
        // excecao propaga como crash de abertura.
        stack.r.blackBox("tela abrindo: " + className
                + " · pilha " + stack.r.stack.size());
        stack.r.stage("tela onCreate: " + className);
        // Callback principal (created/started/resumed/...)
        // quem despacha e o proprio framework dentro de
        // Activity.onCreate/onStart/... (super chamada pelo
        // guest). O runner so despacha pre/post, que no
        // Android real vem do perform* que aqui e bypass.
        // Despachar os dois duplicava todo lifecycle no
        // Logger (started x2, resumed x3 com debugEvent).
        stack.r.dispatchAppCallback("dispatchActivityPreCreated",
                activity, savedState);
        stack.r.callGuest(activity, "onCreate",
                new Class<?>[]{Bundle.class}, savedState);
        stack.r.wrapGuestHandlerIfNeeded();
        // Troca de tema em runtime (splash ->
        // postSplashScreenTheme, setTheme, delegate
        // AppCompat) tem que valer aqui: log pos-onCreate
        // mostra a cadeia que a inflacao vai usar.
        if (stack.r.sandbox != null) {
            stack.r.sandbox.ensureGuestAssetsOpen();
        }
        stack.r.logThemeAttrs(entry, "pos-onCreate");
        if (activity.isFinishing() && !entry.destroyed) {
            // Ordem real do Android: finish no onCreate
            // (splash/redirecionamento) vai direto pro
            // onDestroy, sem onStart/onResume — chamar os
            // dois fazia o app carregar numa tela ja
            // encerrada e fechar sem rastro. Se ele abriu a
            // proxima tela antes do finish, ela fica.
            stack.r.log("Tela do guest chamou finish no onCreate: "
                    + className);
            destroyEntry(entry, false);
            if (stack.r.stack.isEmpty() && stack.r.sessionActive) {
                stack.r.finishSession("finish do guest no onCreate "
                        + "da tela principal (" + className
                        + ")");
            } else {
                stack.r.notifyDecor();
            }
            return entry;
        }
        stack.r.callGuest(activity, "onPostCreate",
                new Class<?>[]{Bundle.class}, savedState);
        stack.r.stage("tela onStart: " + className);
        stack.r.dispatchAppCallback("dispatchActivityPreStarted",
                activity, null);
        stack.r.callLifecycle(activity, "onStart");
        entry.started = true;
        stack.r.dispatchAppCallback("dispatchActivityPostStarted",
                activity, null);
        if (savedState != null) {
            stack.r.callGuest(activity, "onRestoreInstanceState",
                    new Class<?>[]{Bundle.class}, savedState);
        }
        stack.r.stage("tela onResume: " + className);
        stack.r.dispatchAppCallback("dispatchActivityPreResumed",
                activity, null);
        stack.r.callLifecycle(activity, "onResume");
        entry.resumed = true;
        stack.r.callLifecycle(activity, "onPostResume");
        stack.r.dispatchAppCallback("dispatchActivityPostResumed",
                activity, null);
        stack.r.callGuest(activity, "onWindowFocusChanged",
                new Class<?>[]{boolean.class}, true);
        Window window = activity.getWindow();
        entry.decor = window == null ? null
                : window.getDecorView();
        // Janela que tomou a superficie dela
        // (NativeActivity/nativo): sem ponte o callback
        // nunca chega e a tela fica no fundo do tema.
        SandboxWindowSurface.attachIfNeeded(stack.r, entry);
        if (previous != null && previous != entry
                && previous.started) {
            stopEntry(previous);
        }
        // Tela aberta e etapa da caixa-preta; no console
        // so a linha de rodando/fim, sem uma por navegacao.
        stack.r.stage("tela aberta: " + className
                + " · pilha " + stack.r.stack.size());
        stack.r.notifyDecor();
        return entry;
    }

    void pauseEntry(SandboxEntry entry) {
        if (!entry.resumed) return;
        stack.r.callGuest(entry.activity, "onWindowFocusChanged",
                new Class<?>[]{boolean.class}, false);
        stack.r.dispatchAppCallback("dispatchActivityPrePaused",
                entry.activity, null);
        stack.r.callLifecycle(entry.activity, "onPause");
        entry.resumed = false;
        stack.r.dispatchAppCallback("dispatchActivityPostPaused",
                entry.activity, null);
    }

    void stopEntry(SandboxEntry entry) {
        if (!entry.started) return;
        stack.r.dispatchAppCallback("dispatchActivityPreStopped",
                entry.activity, null);
        stack.r.callLifecycle(entry.activity, "onStop");
        entry.started = false;
        stack.r.dispatchAppCallback("dispatchActivityPostStopped",
                entry.activity, null);
    }

    void saveEntryState(SandboxEntry entry) {
        if (entry.activity.isFinishing()) return;
        Bundle state = new Bundle();
        try {
            stack.r.dispatchAppCallback(
                    "dispatchActivityPreSaveInstanceState",
                    entry.activity, state);
            stack.r.callGuest(entry.activity, "onSaveInstanceState",
                    new Class<?>[]{Bundle.class}, state);
            entry.savedState = state;
            stack.r.dispatchAppCallback(
                    "dispatchActivityPostSaveInstanceState",
                    entry.activity, state);
        } catch (Throwable e) {
            android.util.Log.i("OpusSandbox",
                    "onSaveInstanceState falhou: "
                            + stack.r.causeChain(e));
        }
    }

    void resumeEntry(SandboxEntry entry) {
        if (!entry.started) {
            stack.r.callLifecycle(entry.activity, "onRestart");
            stack.r.dispatchAppCallback("dispatchActivityPreStarted",
                    entry.activity, null);
            stack.r.callLifecycle(entry.activity, "onStart");
            entry.started = true;
            stack.r.dispatchAppCallback("dispatchActivityPostStarted",
                    entry.activity, null);
        }
        if (!entry.resumed) {
            stack.r.dispatchAppCallback("dispatchActivityPreResumed",
                    entry.activity, null);
            stack.r.callLifecycle(entry.activity, "onResume");
            entry.resumed = true;
            stack.r.callLifecycle(entry.activity, "onPostResume");
            stack.r.dispatchAppCallback("dispatchActivityPostResumed",
                    entry.activity, null);
            stack.r.callGuest(entry.activity, "onWindowFocusChanged",
                    new Class<?>[]{boolean.class}, true);
        }
        stack.r.guest = entry.activity;
    }

    void destroyEntry(SandboxEntry entry, boolean quiet) {
        if (entry == null || entry.destroyed) return;
        stack.r.stage("tela encerrando: "
                + (entry.info == null ? "?"
                        : entry.info.name));
        entry.destroyed = true;
        stack.r.stack.remove(entry);
        stack.r.guestActivities.remove(entry.activity);
        try {
            if (entry.resumed) {
                if (quiet) {
                    stack.r.callLifecycleQuiet(entry.activity, "onPause");
                } else {
                    pauseEntry(entry);
                }
                entry.resumed = false;
            }
            if (entry.started) {
                if (quiet) {
                    stack.r.callLifecycleQuiet(entry.activity, "onStop");
                } else {
                    stopEntry(entry);
                }
                entry.started = false;
            }
            if (entry.windowSurface != null) {
                entry.windowSurface.destroy();
                entry.windowSurface = null;
            }
            stack.r.dispatchAppCallback("dispatchActivityPreDestroyed",
                    entry.activity, null);
            if (quiet) {
                stack.r.callLifecycleQuiet(entry.activity, "onDestroy");
            } else {
                stack.r.callLifecycle(entry.activity, "onDestroy");
            }
            stack.r.dispatchAppCallback("dispatchActivityPostDestroyed",
                    entry.activity, null);
        } finally {
            // Dialogo/popup do guest e janela filha do host:
            // sem isto vazava sobre a IDE/next tela ao sair
            // (o WMS so limpa janela de token que morreu, e
            // o token aqui e o do host, vivo).
            cleanupGuestWindows(entry.activity);
            if (stack.r.guest == entry.activity) {
                SandboxEntry top = stack.r.topEntry();
                stack.r.guest = top == null ? null : top.activity;
            }
        }
    }

    /** Remove janelas do WindowManager abertas pelo guest
     *  (dialogo, popup, menu). onlyActivity != null limita
     *  as daquela tela (contexto da janela contem ela);
     *  null limpa todas as do guest (stop/crash). Janela da
     *  IDE (pacote/contexto dela) nunca sai. Best-effort:
     *  reflexao barrada so loga curto. */
    void cleanupGuestWindows(Activity onlyActivity) {
        try {
            Class<?> globalClass = Class.forName(
                    "android.view.WindowManagerGlobal");
            Object global = globalClass
                    .getMethod("getInstance").invoke(null);
            java.lang.reflect.Field viewsField = globalClass
                    .getDeclaredField("mViews");
            java.lang.reflect.Field paramsField = globalClass
                    .getDeclaredField("mParams");
            viewsField.setAccessible(true);
            paramsField.setAccessible(true);
            java.util.List<?> views = new java.util.ArrayList<Object>(
                    (java.util.List<?>) viewsField.get(global));
            java.util.List<?> params =
                    new java.util.ArrayList<Object>(
                            (java.util.List<?>)
                                    paramsField.get(global));
            Method remove = globalClass.getMethod("removeView",
                    View.class, boolean.class);
            remove.setAccessible(true);
            View hostDecor = stack.r.hostContext instanceof Activity
                    ? ((Activity) stack.r.hostContext).getWindow()
                            .peekDecorView() : null;
            int removed = 0;
            for (int i = 0; i < views.size()
                    && i < params.size(); i++) {
                View view = (View) views.get(i);
                Object lp = params.get(i);
                if (view == null || view == hostDecor) continue;
                String pkg = lp instanceof
                        android.view.WindowManager.LayoutParams
                        ? ((android.view.WindowManager
                                .LayoutParams) lp).packageName
                        : null;
                boolean guestPkg = stack.r.manifest != null
                        && stack.r.manifest.packageName.equals(pkg);
                if (onlyActivity != null) {
                    if (!contextChainContains(
                            view.getContext(), onlyActivity)) {
                        continue;
                    }
                } else if (!guestPkg
                        && !contextChainIsGuest(
                                view.getContext())) {
                    continue;
                }
                try {
                    remove.invoke(global, view, true);
                    removed++;
                } catch (Throwable ignored) {}
            }
            if (removed > 0) {
                android.util.Log.i("OpusSandbox",
                        "janelas do guest removidas: "
                                + removed);
            }
        } catch (Throwable e) {
            android.util.Log.i("OpusSandbox",
                    "limpeza de janelas do guest indisponivel: "
                            + stack.r.shortError(e));
        }
    }

    boolean contextChainContains(Context context,
                                         Activity target) {
        Context current = context;
        for (int i = 0; i < 12 && current != null; i++) {
            if (current == target) return true;
            if (!(current instanceof
                    android.content.ContextWrapper)) {
                return false;
            }
            Context base = ((android.content.ContextWrapper)
                    current).getBaseContext();
            if (base == null || base == current) return false;
            current = base;
        }
        return false;
    }

    boolean contextChainIsGuest(Context context) {
        Context current = context;
        for (int i = 0; i < 12 && current != null; i++) {
            if (current instanceof SandboxContext
                    || stack.r.guestActivities.contains(current)
                    || (stack.r.loader != null && current.getClass()
                            .getClassLoader() == stack.r.loader)) {
                return true;
            }
            if (!(current instanceof
                    android.content.ContextWrapper)) {
                return false;
            }
            Context base = ((android.content.ContextWrapper)
                    current).getBaseContext();
            if (base == null || base == current) return false;
            current = base;
        }
        return false;
    }
}
