package opus.systempreview;

import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;

/**
 * Stub de receiver do projeto. Delega pro receiver real
 * do payload com a sessao da IDE viva; a frio, nao
 * executa codigo velho.
 */
public abstract class PayloadReceiver
        extends BroadcastReceiver {

    protected abstract String targetClass();

    @Override public void onReceive(
            Context context, Intent intent) {
        PayloadRuntime runtime = PayloadRuntime.current;
        if (runtime == null) return;
        try {
            BroadcastReceiver delegate =
                    runtime.createReceiver(targetClass());
            Intent copy = intent == null ? null
                    : new Intent(intent);
            if (copy != null
                    && copy.getComponent() != null) {
                copy.setComponent(new ComponentName(
                        runtime.originalPackage,
                        targetClass()));
            }
            delegate.onReceive(
                    new PayloadContext(context, runtime),
                    copy);
        } catch (Throwable ignored) {}
    }
}
