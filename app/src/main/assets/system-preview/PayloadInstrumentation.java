package opus.systempreview;

import android.app.Activity;
import android.app.Fragment;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.IBinder;

import java.lang.reflect.Method;

/**
 * Activity.startActivity nao passa pelo contexto: passa
 * por aqui. Reescreve o componente original pro alias
 * que existe no APK preview e entrega pro sistema;
 * intent externo segue intacto, como app normal.
 * execStart* e oculto no SDK: assinatura exata do
 * framework, sem @Override, delegando por reflexao pra
 * uma Instrumentation comum.
 */
final class PayloadInstrumentation
        extends Instrumentation {

    private final PayloadRuntime runtime;
    private final Instrumentation delegate =
            new Instrumentation();

    PayloadInstrumentation(PayloadRuntime runtime) {
        this.runtime = runtime;
    }

    private Intent rewrite(Intent intent) {
        return runtime.appContext == null ? intent
                : runtime.appContext.rewrite(intent);
    }

    public ActivityResult execStartActivity(
            Context who, IBinder contextThread,
            IBinder token, Activity target,
            Intent intent, int requestCode,
            Bundle options) {
        return delegateStart(Activity.class, who,
                contextThread, token, target,
                rewrite(intent), requestCode, options);
    }

    public ActivityResult execStartActivity(
            Context who, IBinder contextThread,
            IBinder token, String target,
            Intent intent, int requestCode,
            Bundle options) {
        return delegateStart(String.class, who,
                contextThread, token, target,
                rewrite(intent), requestCode, options);
    }

    public ActivityResult execStartActivity(
            Context who, IBinder contextThread,
            IBinder token, Fragment target,
            Intent intent, int requestCode,
            Bundle options) {
        return delegateStart(Fragment.class, who,
                contextThread, token, target,
                rewrite(intent), requestCode, options);
    }

    public ActivityResult execStartActivity(
            Context who, IBinder contextThread,
            IBinder token, Activity target,
            Intent intent, int requestCode) {
        return execStartActivity(who, contextThread,
                token, target, intent, requestCode,
                null);
    }

    public void execStartActivities(
            Context who, IBinder contextThread,
            IBinder token, Activity target,
            Intent[] intents, Bundle options) {
        for (Intent intent : intents) rewrite(intent);
        try {
            Method method = Instrumentation.class
                    .getDeclaredMethod(
                            "execStartActivities",
                            Context.class, IBinder.class,
                            IBinder.class, Activity.class,
                            Intent[].class, Bundle.class);
            method.setAccessible(true);
            method.invoke(delegate, who, contextThread,
                    token, target, intents, options);
        } catch (Throwable e) {
            Throwable cause = e.getCause() != null
                    ? e.getCause() : e;
            if (cause instanceof RuntimeException) {
                throw (RuntimeException) cause;
            }
            throw new RuntimeException(cause);
        }
    }

    private ActivityResult delegateStart(
            Class<?> targetType, Context who,
            IBinder contextThread, IBinder token,
            Object target, Intent intent,
            int requestCode, Bundle options) {
        try {
            Method method = Instrumentation.class
                    .getDeclaredMethod(
                            "execStartActivity",
                            Context.class, IBinder.class,
                            IBinder.class, targetType,
                            Intent.class, int.class,
                            Bundle.class);
            method.setAccessible(true);
            Object result = method.invoke(delegate,
                    who, contextThread, token, target,
                    intent, requestCode, options);
            return result instanceof ActivityResult
                    ? (ActivityResult) result : null;
        } catch (Throwable e) {
            Throwable cause = e.getCause() != null
                    ? e.getCause() : e;
            if (cause instanceof RuntimeException) {
                throw (RuntimeException) cause;
            }
            throw new RuntimeException(cause);
        }
    }
}
