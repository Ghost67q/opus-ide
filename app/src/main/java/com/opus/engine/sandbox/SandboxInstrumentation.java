package com.opus.engine.sandbox;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.IBinder;

/**
 * Instrumentation escopada a sessao do preview: intercepta
 * execStartActivity/execStartActivities quando quem chama e
 * uma Activity do guest e roteia para a pilha interna do
 * runner (componente do guest abre no preview; externo vai
 * pro dialogo da IDE, Abrir/Cancelar). Chamador que nao e guest
 * (a propria IDE) delega a instrumentation original.
 *
 * Os metodos execStart* sao ocultos no SDK: declarados aqui
 * com a assinatura exata do framework, o despacho virtual em
 * runtime cai neles mesmo sem @Override em tempo de
 * compilacao. Instalada em ActivityThread.mInstrumentation
 * durante a sessao e restaurada no stop pelo runner.
 */
public final class SandboxInstrumentation extends Instrumentation {

    final SandboxHost host;
    final Instrumentation original;
    final java.util.Set<Activity> guestActivities;

    public SandboxInstrumentation(SandboxHost host,
                                  Instrumentation original,
                                  java.util.Set<Activity>
                                          guestActivities) {
        this.host = host;
        this.original = original;
        this.guestActivities = guestActivities;
    }

    private boolean isGuest(Activity activity) {
        return activity != null
                && guestActivities.contains(activity);
    }

    private ActivityResult cancelled() {
        return new ActivityResult(Activity.RESULT_CANCELED, null);
    }

    // Assinatura oculta do framework (Activity.startActivity*
    // chama esta). Retornar ActivityResult nao-nulo faz o
    // framework entregar onActivityResult na hora; o runner
    // devolve null quando o resultado vem depois (pilha) e
    // entrega ele mesmo no finish.
    public ActivityResult execStartActivity(
            Context who, IBinder contextThread, IBinder token,
            Activity target, Intent intent, int requestCode,
            Bundle options) {
        if (isGuest(target) || isGuestActivityContext(who)) {
            Activity caller = target != null ? target
                    : (Activity) who;
            // requestPermissions atual chega como intent:
            // host entrega o resultado assincrono direto na
            // Activity (dispatchActivityResult), que chama
            // onRequestPermissionsResult e limpa a trava.
            if (host.handlePermissionRequest(caller, null,
                    intent, requestCode)) {
                return null;
            }
            boolean handled = host.startGuestActivity(caller,
                    null, intent, requestCode, options);
            if (!handled) {
                // Nao tratado = sem handler no aparelho (ou
                // sessao morta): Android real lanca
                // ActivityNotFoundException (app tem catch),
                // sem dialogo. Externo com handler o host
                // assume e mostra o dialogo da IDE; cancelar
                // entrega o resultado cancelado uma vez so.
                throwIfNoHandler(caller, intent);
                if (requestCode >= 0) {
                    host.deliverCancelledResult(caller, null,
                            requestCode);
                }
            }
            return null;
        }
        return delegateExecStart(who, contextThread, token, target,
                intent, requestCode, options);
    }

    public ActivityResult execStartActivity(
            Context who, IBinder contextThread, IBinder token,
            String target, Intent intent, int requestCode,
            Bundle options) {
        if (isGuestActivityContext(who)) {
            if (host.handlePermissionRequest((Activity) who,
                    target, intent, requestCode)) {
                return null;
            }
            boolean handled = host.startGuestActivity(
                    (Activity) who, target, intent,
                    requestCode, options);
            if (!handled) {
                throwIfNoHandler((Activity) who, intent);
                if (requestCode >= 0) {
                    host.deliverCancelledResult((Activity) who,
                            target, requestCode);
                }
            }
            return null;
        }
        return delegateExecStart(who, contextThread, token, null,
                intent, requestCode, options);
    }

    public ActivityResult execStartActivity(
            Context who, IBinder contextThread, IBinder token,
            Activity target, Intent intent, int requestCode) {
        return execStartActivity(who, contextThread, token, target,
                intent, requestCode, null);
    }

    public void execStartActivities(
            Context who, IBinder contextThread, IBinder token,
            Activity target, Intent[] intents, Bundle options) {
        if (isGuest(target) || isGuestActivityContext(who)) {
            Activity caller = target != null ? target
                    : (Activity) who;
            if (intents != null) {
                for (Intent intent : intents) {
                    throwIfNoHandler(caller, intent);
                }
            }
            host.startGuestActivities(caller, intents, options);
            return;
        }
        delegateExecStarts(who, contextThread, token, target,
                intents, options);
    }

    private void throwIfNoHandler(Activity caller,
                                  Intent intent) {
        if (caller == null || intent == null) return;
        Context context = caller.getBaseContext();
        if (context instanceof SandboxContext) {
            ((SandboxContext) context).throwIfNoHandler(intent);
            return;
        }
        try {
            if (caller.getPackageManager()
                    .resolveActivity(intent, 0) == null) {
                throw new android.content
                        .ActivityNotFoundException(
                        "No Activity found to handle "
                                + intent);
            }
        } catch (android.content.ActivityNotFoundException e) {
            throw e;
        } catch (Throwable ignored) {}
    }

    private Activity firstGuest() {
        for (Activity activity : guestActivities) {
            return activity;
        }
        return null;
    }

    // Contexto/processo da sessao sao do guest, nao null
    // nem IDE: biblioteca que le instrumentation concluia
    // "sem app" com null.
    @Override public Context getTargetContext() {
        Activity guest = firstGuest();
        if (guest != null) return guest.getApplicationContext();
        return original != null
                ? original.getTargetContext()
                : super.getTargetContext();
    }

    @Override public Context getContext() {
        Activity guest = firstGuest();
        if (guest != null) return guest.getApplicationContext();
        return original != null ? original.getContext()
                : super.getContext();
    }

    @Override public String getProcessName() {
        Activity guest = firstGuest();
        if (guest != null) return guest.getPackageName();
        return original != null ? original.getProcessName()
                : super.getProcessName();
    }

    @Override public android.content.ComponentName
            getComponentName() {
        Activity guest = firstGuest();
        if (guest != null) {
            return new android.content.ComponentName(
                    guest.getPackageName(),
                    SandboxInstrumentation.class.getName());
        }
        return original != null ? original.getComponentName()
                : super.getComponentName();
    }

    private boolean isGuestActivityContext(Context who) {
        return who instanceof Activity && isGuest((Activity) who);
    }

    private ActivityResult delegateExecStart(
            Context who, IBinder contextThread, IBinder token,
            Activity target, Intent intent, int requestCode,
            Bundle options) {
        if (original == null) return cancelled();
        try {
            java.lang.reflect.Method method = findExecStart(
                    original.getClass());
            Object result = method.invoke(original, who,
                    contextThread, token, target, intent,
                    requestCode, options);
            return result instanceof ActivityResult
                    ? (ActivityResult) result : null;
        } catch (Throwable e) {
            android.util.Log.i("OpusSandbox",
                    "execStartActivity delegado falhou: " + e);
            return cancelled();
        }
    }

    private void delegateExecStarts(
            Context who, IBinder contextThread, IBinder token,
            Activity target, Intent[] intents, Bundle options) {
        if (original == null) return;
        try {
            java.lang.reflect.Method method =
                    Instrumentation.class.getDeclaredMethod(
                            "execStartActivities", Context.class,
                            IBinder.class, IBinder.class,
                            Activity.class, Intent[].class,
                            Bundle.class);
            method.setAccessible(true);
            method.invoke(original, who, contextThread, token,
                    target, intents, options);
        } catch (Throwable e) {
            android.util.Log.i("OpusSandbox",
                    "execStartActivities delegado falhou: " + e);
        }
    }

    private java.lang.reflect.Method findExecStart(Class<?> clazz)
            throws Exception {
        java.lang.reflect.Method method =
                Instrumentation.class.getDeclaredMethod(
                        "execStartActivity", Context.class,
                        IBinder.class, IBinder.class, Activity.class,
                        Intent.class, int.class, Bundle.class);
        method.setAccessible(true);
        return method;
    }

    // Lifecycle chamado pelo framework (se chamar): delega ao
    // original para nao quebrar a IDE; o runner conduz o
    // lifecycle do guest ele mesmo.
    @Override public void callActivityOnCreate(Activity activity,
                                               Bundle state) {
        if (isGuest(activity)) {
            // Runner ja chamou onCreate; framework nao deve
            // chamar de novo.
            return;
        }
        if (original != null) {
            original.callActivityOnCreate(activity, state);
        } else {
            super.callActivityOnCreate(activity, state);
        }
    }

    @Override public void callActivityOnDestroy(Activity activity) {
        if (isGuest(activity)) return;
        if (original != null) {
            original.callActivityOnDestroy(activity);
        } else {
            super.callActivityOnDestroy(activity);
        }
    }

    @Override public void callActivityOnCreate(
            Activity activity, Bundle state,
            android.os.PersistableBundle persistentState) {
        if (isGuest(activity)) return;
        if (original != null) {
            original.callActivityOnCreate(activity, state,
                    persistentState);
        } else {
            super.callActivityOnCreate(activity, state,
                    persistentState);
        }
    }

    @Override public void callActivityOnRestoreInstanceState(
            Activity activity, Bundle state,
            android.os.PersistableBundle persistentState) {
        if (isGuest(activity)) return;
        if (original != null) {
            original.callActivityOnRestoreInstanceState(
                    activity, state, persistentState);
        } else {
            super.callActivityOnRestoreInstanceState(
                    activity, state, persistentState);
        }
    }

    @Override public void callActivityOnPostCreate(
            Activity activity, Bundle state,
            android.os.PersistableBundle persistentState) {
        if (isGuest(activity)) return;
        if (original != null) {
            original.callActivityOnPostCreate(activity, state,
                    persistentState);
        } else {
            super.callActivityOnPostCreate(activity, state,
                    persistentState);
        }
    }
}
