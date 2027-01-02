package opus.systempreview;

import android.app.Service;
import android.content.Intent;
import android.content.res.Configuration;
import android.os.IBinder;

/**
 * Stub de service do projeto no manifesto do preview.
 * Delega pro service real do payload enquanto a sessao
 * com a IDE vive; iniciado a frio pelo sistema, encerra
 * sem executar codigo velho.
 */
public abstract class PayloadService extends Service {

    protected abstract String targetClass();

    private Service delegate;

    @Override public void onCreate() {
        super.onCreate();
        PayloadRuntime runtime = PayloadRuntime.current;
        if (runtime == null) return;
        try {
            delegate = runtime.createService(
                    this, targetClass());
            delegate.onCreate();
        } catch (Throwable ignored) {
            delegate = null;
        }
    }

    @Override public int onStartCommand(
            Intent intent, int flags, int startId) {
        if (delegate == null) {
            stopSelf();
            return START_NOT_STICKY;
        }
        return delegate.onStartCommand(
                intent, flags, startId);
    }

    @Override public IBinder onBind(Intent intent) {
        return delegate == null ? null
                : delegate.onBind(intent);
    }

    @Override public boolean onUnbind(Intent intent) {
        return delegate != null
                && delegate.onUnbind(intent);
    }

    @Override public void onRebind(Intent intent) {
        if (delegate != null) delegate.onRebind(intent);
    }

    @Override public void onTaskRemoved(
            Intent rootIntent) {
        if (delegate != null) {
            delegate.onTaskRemoved(rootIntent);
        }
        super.onTaskRemoved(rootIntent);
    }

    @Override public void onConfigurationChanged(
            Configuration newConfig) {
        if (delegate != null) {
            delegate.onConfigurationChanged(newConfig);
        }
        super.onConfigurationChanged(newConfig);
    }

    @Override public void onDestroy() {
        if (delegate != null) delegate.onDestroy();
        super.onDestroy();
    }
}
