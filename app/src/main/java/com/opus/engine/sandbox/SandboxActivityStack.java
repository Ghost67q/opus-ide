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
 * Pilha de telas do guest: push/pause/resume/
 * destroy/finish, resultado, permissao e fim da
 * sessao, tudo contido no preview.
 */
final class SandboxActivityStack {

    final SandboxEntryLifecycle entryOps = new SandboxEntryLifecycle(this);

    final SandboxRunner r;

    SandboxActivityStack(SandboxRunner r) {
        this.r = r;
    }

    void deliverNewIntent(final SandboxEntry entry,
    final Intent intent) { entryOps.deliverNewIntent(entry, intent); }

    SandboxEntry pushActivity(final Intent intent,
    Activity caller, int requestCode,
    Bundle savedState) throws Exception { return entryOps.pushActivity(intent, caller, requestCode, savedState); }

    void pauseEntry(SandboxEntry entry) { entryOps.pauseEntry(entry); }

    void stopEntry(SandboxEntry entry) { entryOps.stopEntry(entry); }

    void saveEntryState(SandboxEntry entry) { entryOps.saveEntryState(entry); }

    void resumeEntry(SandboxEntry entry) { entryOps.resumeEntry(entry); }

    void destroyEntry(SandboxEntry entry, boolean quiet) { entryOps.destroyEntry(entry, quiet); }

    void cleanupGuestWindows(Activity onlyActivity) { entryOps.cleanupGuestWindows(onlyActivity); }

    boolean contextChainContains(Context context,
    Activity target) { return entryOps.contextChainContains(context, target); }

    boolean contextChainIsGuest(Context context) { return entryOps.contextChainIsGuest(context); }

    void deliverResult(final Activity caller,
                               final int requestCode,
                               final int resultCode,
                               final Intent data) {
        r.withGuestClassLoader(new Runnable() {
            @Override public void run() {
                try {
                    Method method = r.findMethod(caller.getClass(),
                            "onActivityResult", int.class,
                            int.class, Intent.class);
                    method.setAccessible(true);
                    method.invoke(caller, requestCode, resultCode,
                            data);
                } catch (Throwable e) {
                    r.logGuestError("onActivityResult", e);
                }
            }
        });
    }

    int resultCodeOf(Activity activity) {
        try {
            java.lang.reflect.Field field = Activity.class
                    .getDeclaredField("mResultCode");
            field.setAccessible(true);
            return field.getInt(activity);
        } catch (Throwable e) {
            return Activity.RESULT_CANCELED;
        }
    }

    Intent resultDataOf(Activity activity) {
        try {
            java.lang.reflect.Field field = Activity.class
                    .getDeclaredField("mResultData");
            field.setAccessible(true);
            Object data = field.get(activity);
            return data instanceof Intent ? (Intent) data : null;
        } catch (Throwable e) {
            return null;
        }
    }

    void finishEntry(SandboxEntry entry) {
        finishEntry(entry, "finish/back do guest");
    }

    /** finish/back: volta na pilha; na raiz para o preview
     *  sem fechar a IDE. Origem no log: quem pediu o fim
     *  (poll isFinishing, finishActivity, back) e qual
     *  tela — splash que fecha sem abrir a proxima deixa
     *  rastro em vez de sumir em silencio. */
    void finishEntry(SandboxEntry entry, String origin) {
        if (entry == null || entry.destroyed) return;
        r.log(EngineTexts.t("s_tx_eng_100", "Tela encerrada: {0} ({1}) · pilha {2}",
                entry.activity.getClass().getName(), origin,
                r.stack.size()));
        int resultCode = resultCodeOf(entry.activity);
        Intent resultData = resultDataOf(entry.activity);
        Activity caller = entry.caller;
        int requestCode = entry.requestCode;
        boolean wasTop = r.topEntry() == entry;
        if (wasTop && r.stack.size() > 1) {
            // Ordem real: pause de quem sai, resultado,
            // start/resume de quem volta, stop/destroy.
            pauseEntry(entry);
            SandboxEntry next = r.stack.get(r.stack.size() - 2);
            if (caller != null && requestCode >= 0
                    && r.entryOf(caller) != null) {
                deliverResult(caller, requestCode, resultCode,
                        resultData);
            }
            resumeEntry(next);
            destroyEntry(entry, false);
            notifyDecor();
            return;
        }
        // Raiz: o fim e intencional (back/finish do
        // usuario). Marca ANTES do destroy: guest nativo
        // pode derrubar o processo no onDestroy e a IDE
        // nao pode ler isso como crash. Excecao Java no
        // destroy tambem nao deixa a sessao pendurada:
        // finishSession roda no finally.
        boolean root = r.stack.size() == 1;
        if (root) {
            r.markManualEnd("finish/back do guest na tela "
                    + "principal (" + origin + ")");
        }
        try {
            destroyEntry(entry, false);
        } finally {
            if (root && r.stack.isEmpty()
                    && r.sessionActive) {
                finishSession("finish/back do guest na tela "
                        + "principal (" + origin + ")");
            }
        }
        if (r.stack.isEmpty()) {
            return;
        }
        SandboxEntry top = r.topEntry();
        if (caller != null && requestCode >= 0
                && r.entryOf(caller) != null) {
            deliverResult(caller, requestCode, resultCode,
                    resultData);
        }
        if (wasTop) {
            resumeEntry(top);
            notifyDecor();
        }
    }

    void checkFinishing() {
        java.util.List<SandboxEntry> copy =
                new java.util.ArrayList<SandboxEntry>(r.stack);
        for (SandboxEntry entry : copy) {
            if (!entry.destroyed
                    && entry.activity.isFinishing()) {
                try {
                    finishEntry(entry,
                            "poll isFinishing");
                } catch (Throwable e) {
                    r.logGuestError("finish da tela "
                            + entry.activity.getClass()
                                    .getSimpleName(), e);
                    if (r.stack.isEmpty() && r.sessionActive) {
                        finishSession("finish do guest "
                                + "(poll isFinishing)");
                    }
                }
                return;
            }
        }
    }

    /**
     * Back do aparelho: oferecido ao guest primeiro quando o
     * preview esta visivel. Retorna true se consumido (a IDE
     * nao fecha nem sai da tela).
     */
    public boolean handleBackPressed() {
        SandboxEntry top = r.topEntry();
        if (!r.sessionActive || top == null) return false;
        try {
            final Activity activity = top.activity;
            final boolean[] handled = new boolean[1];
            r.withGuestClassLoader(new Runnable() {
                @Override public void run() {
                    boolean down = activity.dispatchKeyEvent(
                            new KeyEvent(KeyEvent.ACTION_DOWN,
                                    KeyEvent.KEYCODE_BACK));
                    boolean up = activity.dispatchKeyEvent(
                            new KeyEvent(KeyEvent.ACTION_UP,
                                    KeyEvent.KEYCODE_BACK));
                    handled[0] = down || up;
                }
            });
            if (activity.isFinishing()) {
                finishEntry(top, "back do aparelho");
                return true;
            }
            if (handled[0]) return true;
            finishEntry(top, "back do aparelho");
            return true;
        } catch (Throwable e) {
            r.logGuestError("back do aparelho", e);
            return true;
        }
    }

    void notifyDecor() {
        SandboxEntry top = r.topEntry();
        if (top == null) return;
        r.guest = top.activity;
        if (top.decor == null && top.activity.getWindow() != null) {
            top.decor = top.activity.getWindow().getDecorView();
        }
        SandboxRunner.DecorListener listener = r.decorListener;
        if (listener != null && top.decor != null) {
            try {
                listener.onDecorChanged(top.decor);
            } catch (Throwable e) {
                android.util.Log.e("OpusSandbox",
                        "onDecorChanged da tela falhou: "
                                + r.causeChain(e));
            }
        }
    }

    /**
     * Fim da sessao SEMPRE com motivo em uma linha no
     * console (quem pediu: finish/back do guest, crash
     * fatal, stop da IDE), antes de fechar. Fechamento
     * silencioso e bug por si so.
     */
    void finishSession(String reason) {
        // Fim pelo proprio guest (finish/back/
        // finishAffinity): intencional, marcado antes do
        // teardown pelo mesmo motivo do finishEntry.
        r.markManualEnd(reason);
        r.lastEndReason = reason;
        if (!r.endReasonLogged) {
            r.endReasonLogged = true;
            r.log("Preview encerrado: " + reason);
        }
        try {
            r.stopInternal();
        } catch (Throwable e) {
            r.blackBox("stop apos finish falhou: "
                    + r.causeChain(e));
        }
        SandboxRunner.DecorListener listener = r.decorListener;
        if (listener != null) {
            try {
                listener.onSessionFinished(reason);
            } catch (Throwable e) {
                android.util.Log.e("OpusSandbox",
                        "onSessionFinished da tela falhou: "
                                + r.causeChain(e));
            }
        }
    }

    /** Crash fatal (thread principal / abertura de tela):
     *  motivo no console, dialog na tela, IDE viva. */
    void handleGuestCrash(Throwable e) {
        r.recordDebugCrash(e);
        String detail = r.causeChain(e);
        android.util.Log.e("OpusSandbox",
                "Crash do app em preview (IDE viva): " + detail);
        String where = e instanceof OutOfMemoryError
                ? EngineTexts.t("s_tx_eng_101", "falta de memoria (OOM)")
                : EngineTexts.t("s_tx_eng_102", "crash do app na thread principal");
        r.lastEndReason = where + " · " + detail;
        if (!r.endReasonLogged) {
            r.endReasonLogged = true;
            r.log(EngineTexts.t("s_tx_eng_103", "Preview encerrado: {0} · {1}", where, detail));
        }
        try {
            r.stopInternal();
        } catch (Throwable stopError) {
            r.blackBox("stop apos crash falhou: "
                    + r.causeChain(stopError));
        }
        SandboxRunner.CrashListener listener = r.crashListener;
        if (listener != null) {
            try {
                listener.onGuestCrash(detail);
            } catch (Throwable listenerError) {
                // Dialog/card do crash quebrado nao pode
                // derrubar a IDE depois do crash contido.
                android.util.Log.e("OpusSandbox",
                        "onGuestCrash da tela falhou: "
                                + r.causeChain(listenerError));
            }
        }
    }

    void saveRelaunchState() {
        SandboxEntry top = r.topEntry();
        if (top == null || top.info == null) return;
        saveEntryState(top);
        r.relaunchState = top.savedState;
        r.relaunchActivity = top.info.name;
    }

    /** Config do host mudou: Resources do guest com copia,
     *  onConfigurationChanged ou recriacao com estado salvo. */
    public void onHostConfigurationChanged(
            Configuration newConfig) {
        if (!r.sessionActive || newConfig == null) return;
        final Configuration copy = new Configuration(newConfig);
        int diff = 0;
        try {
            Method method = Configuration.class
                    .getMethod("diff", Configuration.class);
            Object result = method.invoke(
                    r.lastConfiguration == null
                            ? copy : r.lastConfiguration, copy);
            if (result instanceof Integer) {
                diff = (Integer) result;
            }
        } catch (Throwable ignored) {}
        r.lastConfiguration = copy;
        // Rotacao nao troca o token do host (configChanges
        // dele), mas se a janela do host trocou, religa as
        // telas vivas do guest ao token atual.
        IBinder currentHostToken = r.hostWindowToken();
        if (currentHostToken != null) {
            for (SandboxEntry entry
                    : new java.util.ArrayList<SandboxEntry>(r.stack)) {
                if (entry.windowToken != currentHostToken) {
                    r.bindGuestWindow(entry);
                }
            }
        }
        if (r.sandbox != null && r.sandbox.getResources() != null) {
            android.util.DisplayMetrics metrics =
                    new android.util.DisplayMetrics();
            metrics.setTo(r.hostContext == null
                    ? r.sandbox.getResources().getDisplayMetrics()
                    : r.hostContext.getResources()
                            .getDisplayMetrics());
            r.sandbox.getResources().updateConfiguration(
                    new Configuration(copy), metrics);
        }
        r.withGuestClassLoader(new Runnable() {
            @Override public void run() {
                try {
                    if (r.guestApplication != null) {
                        r.guestApplication
                                .onConfigurationChanged(copy);
                    }
                } catch (Throwable e) {
                    android.util.Log.i("OpusSandbox",
                            "onConfigurationChanged da "
                                    + "Application falhou: "
                                    + r.causeChain(e));
                }
                for (ContentProvider provider : r.providers) {
                    try {
                        provider.onConfigurationChanged(copy);
                    } catch (Throwable ignored) {}
                }
            }
        });
        SandboxEntry top = r.topEntry();
        if (top == null) return;
        int handled = top.info == null ? 0
                : top.info.configChanges;
        try {
            if (diff == 0 || (diff & ~handled) == 0) {
                r.callGuest(top.activity, "onConfigurationChanged",
                        new Class<?>[]{Configuration.class}, copy);
            } else {
                // Nao trata: recria com estado salvo, como o
                // Android real.
                saveEntryState(top);
                Bundle saved = top.savedState;
                Intent intent = top.intent;
                Activity caller = top.caller;
                int requestCode = top.requestCode;
                destroyEntry(top, false);
                pushActivity(intent, caller, requestCode, saved);
            }
        } catch (Throwable e) {
            r.logGuestError("onConfigurationChanged", e);
        }
    }

    public void onHostWindowFocusChanged(boolean hasFocus) {
        SandboxEntry top = r.topEntry();
        if (!r.sessionActive || top == null) return;
        try {
            r.callGuest(top.activity, "onWindowFocusChanged",
                    new Class<?>[]{boolean.class}, hasFocus);
        } catch (Throwable e) {
            r.logGuestError("onWindowFocusChanged", e);
        }
    }

    /**
     * Pedido de permissao do guest (chamada direta):
     * recurso ativado sem consentimento aguarda o dialog
     * da IDE; o resto responde imediato pelo estado.
     */
    public void dispatchPermissionResult(
            Activity activity, int requestCode,
            String[] permissions) {
        if (activity == null || permissions == null) return;
        r.permissionOps.request(activity, null, requestCode,
                permissions, false);
    }

    /** Entrega imediata do resultado ja decidido, sem
     *  dialog (fallback da entrega e resposta do
     *  SandboxPermissionRequests). */
    void dispatchPermissionResultNow(
            Activity activity, int requestCode,
            String[] permissions) {
        if (activity == null || permissions == null) return;
        int[] grants =
                r.permissionOps.computeGrants(permissions);
        final int[] result = grants;
        final String[] perms = permissions;
        final Activity target = activity;
        final int code = requestCode;
        try {
        r.withGuestClassLoader(new Runnable() {
            @Override public void run() {
                // Framework limpa a trava antes do callback
                // (dispatchRequestPermissionsResult); sem
                // isto o proximo requestPermissions do guest
                // caia em "only one at a time" com vazio.
                r.setFieldQuiet(target,
                        "mHasCurrentPermissionsRequest",
                        Boolean.FALSE);
                target.onRequestPermissionsResult(code, perms,
                        result);
            }
        });
        } catch (Throwable e) {
            r.logGuestError("onRequestPermissionsResult", e);
        }
    }

    /**
     * Pedido de permissao no mecanismo atual do Android:
     * Activity.requestPermissions e o contrato
     * RequestPermission do AndroidX montam um intent
     * ACTION_REQUEST_PERMISSIONS e esperam o resultado via
     * startActivityForResult (nao e mais chamada direta ao
     * ActivityManager). O resultado nasce do estado do
     * ambiente (toggle/recurso), sem dialogo do sistema
     * pro guest. Retorna null se nao e pedido de
     * permissao. Recurso aguardando consentimento nao
     * passa por aqui: quem decide e o dialog da IDE via
     * handlePermissionRequest/SandboxPermissionRequests.
     */
    Intent permissionRequestResult(
            Activity caller, Intent intent) {
        String[] permissions =
                permissionRequestNames(intent);
        if (permissions == null) return null;
        Intent data = new Intent();
        data.putExtra("android.content.pm.extra"
                + ".REQUEST_PERMISSIONS_NAMES", permissions);
        data.putExtra("android.content.pm.extra"
                + ".REQUEST_PERMISSIONS_RESULTS",
                r.permissionOps.computeGrants(permissions));
        r.detail("requestPermissions do guest respondido "
                + "pelo estado do preview: "
                + java.util.Arrays.toString(permissions));
        return data;
    }

    /** Permissoes de um intent ACTION_REQUEST_PERMISSIONS,
     *  ou null se o intent nao e pedido de permissao. */
    static String[] permissionRequestNames(Intent intent) {
        if (intent == null
                || !"android.content.pm.action.REQUEST_PERMISSIONS"
                        .equals(intent.getAction())) {
            return null;
        }
        String[] permissions = intent.getStringArrayExtra(
                "android.content.pm.extra"
                        + ".REQUEST_PERMISSIONS_NAMES");
        return permissions == null
                ? new String[0] : permissions;
    }

    public boolean handlePermissionRequest(
            Activity caller, String resultWho, Intent intent,
            int requestCode) {
        String[] permissions =
                permissionRequestNames(intent);
        if (permissions == null) return false;
        r.permissionOps.request(caller, resultWho,
                requestCode, permissions, true);
        return true;
    }

    public void deliverCancelledResult(
            Activity caller, String resultWho,
            int requestCode) {
        if (caller == null || requestCode < 0) return;
        deliverActivityResult(caller, resultWho, requestCode,
                Activity.RESULT_CANCELED, null);
    }

    /**
     * Entrega resultado direto na Activity do guest, como
     * o ActivityThread faria: dispatchActivityResult(who)
     * roteia p/ onRequestPermissionsResult (prefixo),
     * fragmento ou onActivityResult/registry AndroidX.
     * Assincrono: requestPermissions liga a trava dele
     * depois do startActivityForResult voltar, e a entrega
     * precisa limpar depois disso. Resultado via
     * Instrumentation.ActivityResult nao serve: o
     * framework manda pelo ActivityThread com o token do
     * guest, que nao esta registrado la e cai no vazio.
     */
    void deliverActivityResult(
            final Activity caller, final String resultWho,
            final int requestCode, final int resultCode,
            final Intent data) {
        r.mainHandler.post(new Runnable() {
            @Override public void run() {
                if (!r.sessionActive
                        || r.entryOf(caller) == null) {
                    return;
                }
                r.withGuestClassLoader(new Runnable() {
                    @Override public void run() {
                        try {
                            Method method = r.findMethod(
                                    caller.getClass(),
                                    "dispatchActivityResult",
                                    String.class, int.class,
                                    int.class, Intent.class,
                                    String.class);
                            method.setAccessible(true);
                            method.invoke(caller, resultWho,
                                    requestCode, resultCode,
                                    data, "sandbox-preview");
                        } catch (Throwable e) {
                            android.util.Log.i("OpusSandbox",
                                    "dispatchActivityResult "
                                            + "falhou: "
                                            + r.shortError(e));
                            // Fallback honesto p/ permissao:
                            // callback direto + trava limpa.
                            if (data != null) {
                                String[] permissions = data
                                        .getStringArrayExtra(
                                                "android.content"
                                                + ".pm.extra"
                                                + ".REQUEST_PERMISSIONS_NAMES");
                                if (permissions != null) {
                                    dispatchPermissionResultNow(
                                            caller, requestCode,
                                            permissions);
                                }
                            }
                        }
                    }
                });
            }
        });
    }
}
