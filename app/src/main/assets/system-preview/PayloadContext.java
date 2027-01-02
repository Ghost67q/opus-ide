package opus.systempreview;

import android.content.ComponentName;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.ApplicationInfo;
import android.content.res.AssetManager;
import android.content.res.Resources;
import android.os.Bundle;
import android.os.UserHandle;

/**
 * Contexto do codigo do projeto dentro do APK preview:
 * recursos/classloader do payload, identidade do pacote
 * preview (quem tem concessao e instalacao de verdade),
 * intents internos reescritos pro componente que existe
 * no preview (alias/stub). Intent externo (Termux,
 * Shizuku, settings) vai direto pro sistema, como num
 * app normal.
 */
final class PayloadContext extends ContextWrapper {

    final PayloadRuntime runtime;
    private final Resources resources;
    private final ClassLoader loader;

    PayloadContext(Context base, PayloadRuntime runtime) {
        super(base);
        this.runtime = runtime;
        this.resources = runtime.resources;
        this.loader = runtime.loader;
    }

    @Override public Resources getResources() {
        return resources;
    }

    @Override public AssetManager getAssets() {
        return resources.getAssets();
    }

    @Override public ClassLoader getClassLoader() {
        return loader;
    }

    @Override public String getPackageName() {
        return runtime.previewPackage;
    }

    @Override public String getOpPackageName() {
        return runtime.previewPackage;
    }

    @Override public Context getApplicationContext() {
        return runtime.realApp != null
                ? runtime.realApp
                : super.getApplicationContext();
    }

    @Override public String getPackageCodePath() {
        return runtime.payloadApk.getAbsolutePath();
    }

    @Override public String getPackageResourcePath() {
        return runtime.payloadApk.getAbsolutePath();
    }

    @Override public ApplicationInfo getApplicationInfo() {
        ApplicationInfo info = new ApplicationInfo(
                super.getApplicationInfo());
        info.packageName = runtime.previewPackage;
        if (runtime.applicationClass != null
                && !runtime.applicationClass.isEmpty()) {
            info.className = runtime.applicationClass;
        }
        info.sourceDir =
                runtime.payloadApk.getAbsolutePath();
        info.publicSourceDir =
                runtime.payloadApk.getAbsolutePath();
        if (runtime.nativeDir != null) {
            info.nativeLibraryDir =
                    runtime.nativeDir.getAbsolutePath();
        }
        return info;
    }

    @Override public Context createPackageContext(
            String packageName, int flags)
            throws android.content.pm.PackageManager
                    .NameNotFoundException {
        if (runtime.originalPackage.equals(packageName)
                || runtime.previewPackage
                        .equals(packageName)) {
            return this;
        }
        return super.createPackageContext(
                packageName, flags);
    }

    /** Componente/pacote original -> preview. */
    Intent rewrite(Intent intent) {
        if (intent == null) return null;
        ComponentName component = intent.getComponent();
        if (component != null
                && runtime.originalPackage.equals(
                        component.getPackageName())) {
            String cls = component.getClassName();
            String stub = runtime.stubFor(cls);
            intent.setComponent(new ComponentName(
                    runtime.previewPackage,
                    stub != null ? stub : cls));
        }
        if (runtime.originalPackage.equals(
                intent.getPackage())) {
            intent.setPackage(runtime.previewPackage);
        }
        Intent selector = intent.getSelector();
        if (selector != null) rewrite(selector);
        return intent;
    }

    @Override public void startActivity(Intent intent) {
        super.startActivity(rewrite(intent));
    }

    @Override public void startActivity(
            Intent intent, Bundle options) {
        super.startActivity(rewrite(intent), options);
    }

    @Override public void startActivities(
            Intent[] intents) {
        for (Intent intent : intents) rewrite(intent);
        super.startActivities(intents);
    }

    @Override public void startActivities(
            Intent[] intents, Bundle options) {
        for (Intent intent : intents) rewrite(intent);
        super.startActivities(intents, options);
    }

    @Override public ComponentName startService(
            Intent intent) {
        return super.startService(rewrite(intent));
    }

    @Override public ComponentName
            startForegroundService(Intent intent) {
        return super.startForegroundService(
                rewrite(intent));
    }

    @Override public boolean stopService(Intent intent) {
        return super.stopService(rewrite(intent));
    }

    @Override public boolean bindService(
            Intent intent, ServiceConnection conn,
            int flags) {
        return super.bindService(
                rewrite(intent), conn, flags);
    }

    @Override public boolean bindService(
            Intent intent, int flags,
            java.util.concurrent.Executor executor,
            ServiceConnection conn) {
        return super.bindService(
                rewrite(intent), flags, executor, conn);
    }

    @Override public void sendBroadcast(Intent intent) {
        super.sendBroadcast(rewrite(intent));
    }

    @Override public void sendBroadcast(
            Intent intent, String receiverPermission) {
        super.sendBroadcast(rewrite(intent),
                receiverPermission);
    }

    @Override public void sendBroadcastAsUser(
            Intent intent, UserHandle user) {
        super.sendBroadcastAsUser(
                rewrite(intent), user);
    }

    @Override public void sendOrderedBroadcast(
            Intent intent, String receiverPermission) {
        super.sendOrderedBroadcast(rewrite(intent),
                receiverPermission);
    }
}
