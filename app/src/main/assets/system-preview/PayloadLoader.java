package opus.systempreview;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.IBinder;
import android.view.View;
import android.view.ViewGroup;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Hospeda uma activity do projeto nesta janela real:
 * instancia do payload, attach com token/instrumentacao
 * reais, tema do guest, decor como conteudo. Sem top
 * bar do bootstrap; se o tema do guest tem barra, e a
 * dele, como num app normal.
 */
final class PayloadLoader {

    final Activity host;
    final PayloadRuntime runtime;
    Activity real;
    String targetClass = "";

    PayloadLoader(Activity host,
                  PayloadRuntime runtime) {
        this.host = host;
        this.runtime = runtime;
    }

    void load(String requestedClass, Intent intent)
            throws Exception {
        targetClass = runtime.resolveActivity(
                requestedClass);
        boolean nativeActivity = "android.app."
                .concat("NativeActivity")
                .equals(targetClass);
        Class<?> activityClass = nativeActivity
                ? android.app.NativeActivity.class
                : Class.forName(targetClass, true,
                        runtime.loader);
        if (android.app.NativeActivity.class
                .isAssignableFrom(activityClass)) {
            nativeActivity = true;
        }
        real = (Activity) activityClass
                .getDeclaredConstructor()
                .newInstance();
        if (nativeActivity && runtime.libName != null
                && !runtime.libName.isEmpty()) {
            File so = new File(runtime.nativeDir,
                    "lib" + runtime.libName + ".so");
            if (so.isFile()) {
                System.load(so.getAbsolutePath());
            }
        }
        int themeId = runtime.themeIdFor(targetClass);
        if (themeId != 0) {
            try {
                host.setTheme(themeId);
            } catch (Throwable ignored) {}
        }
        attachReal(intent, nativeActivity, themeId);
        if (themeId != 0) {
            try {
                real.setTheme(themeId);
            } catch (Throwable ignored) {}
        }
        applyIconOnce();
        runtime.instrumentation
                .callActivityOnCreate(real,
                        new Bundle());
        View decor = real.getWindow() == null
                ? null : real.getWindow()
                        .getDecorView();
        if (decor != null) {
            ViewGroup parent =
                    (ViewGroup) decor.getParent();
            if (parent != null) {
                parent.removeView(decor);
            }
            host.setContentView(decor);
        }
        runtime.instrumentation
                .callActivityOnResume(real);
    }

    /**
     * Foto do projeto nos recentes: aplica uma vez por
     * hash do icone, so reaplica quando mudar. Icone do
     * launcher entra na geracao do APK preview.
     */
    private void applyIconOnce() {
        if (runtime.iconHash == null
                || runtime.iconHash.isEmpty()
                || runtime.iconRef == null
                || !runtime.iconRef.startsWith("@")) {
            return;
        }
        SharedPreferences prefs = host
                .getSharedPreferences(
                        "opus_system_preview",
                        Context.MODE_PRIVATE);
        if (runtime.iconHash.equals(prefs.getString(
                "iconHash", ""))) {
            return;
        }
        try {
            int slash = runtime.iconRef.indexOf('/');
            String type = runtime.iconRef
                    .substring(1, slash);
            String name = runtime.iconRef
                    .substring(slash + 1);
            int id = runtime.resources.getIdentifier(
                    name, type,
                    runtime.originalPackage);
            if (id == 0) return;
            Drawable drawable = runtime.resources
                    .getDrawable(id, host.getTheme());
            int size = 192;
            Bitmap bitmap = Bitmap.createBitmap(
                    size, size,
                    Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bitmap);
            drawable.setBounds(0, 0, size, size);
            drawable.draw(canvas);
            host.setTaskDescription(
                    new ActivityManager.TaskDescription(
                            host.getTitle() == null
                                    ? null
                                    : host.getTitle()
                                            .toString(),
                            bitmap));
            prefs.edit().putString("iconHash",
                    runtime.iconHash).apply();
        } catch (Throwable ignored) {}
    }

    private void attachReal(Intent intent,
                            boolean nativeActivity,
                            int themeId) throws Exception {
        Method attach = null;
        for (Method m : Activity.class
                .getDeclaredMethods()) {
            if ("attach".equals(m.getName())
                    && m.getParameterTypes().length
                            >= 10) {
                attach = m;
                break;
            }
        }
        if (attach == null) {
            throw new IllegalStateException(
                    "attach indisponivel");
        }
        attach.setAccessible(true);
        Class<?>[] types = attach.getParameterTypes();
        Object[] args = new Object[types.length];
        ActivityInfo info = activityInfo(
                nativeActivity, themeId);
        Context context = new PayloadContext(
                host, runtime);
        Intent guestIntent = guestIntent(intent);
        for (int i = 0; i < types.length; i++) {
            args[i] = resolveArg(types[i], context,
                    info, guestIntent);
            if (args[i] != null
                    && !types[i].isInstance(args[i])
                    && !types[i].isPrimitive()) {
                args[i] = null;
            }
        }
        attach.invoke(real, args);
        try {
            IBinder token = hostToken();
            if (token != null
                    && real.getWindow() != null) {
                real.getWindow().getAttributes().token =
                        token;
                real.getWindow().setWindowManager(
                        host.getWindowManager(), token,
                        runtime.previewPackage + "/"
                                + targetClass, true);
            }
        } catch (Throwable ignored) {}
    }

    private Intent guestIntent(Intent intent) {
        Intent guest = intent == null
                ? new Intent() : new Intent(intent);
        guest.removeExtra("opus_port");
        guest.removeExtra("opus_token");
        guest.setComponent(new ComponentName(
                runtime.originalPackage, targetClass));
        return guest;
    }

    private ActivityInfo activityInfo(
            boolean nativeActivity, int themeId) {
        ActivityInfo info = new ActivityInfo();
        try {
            info = host.getPackageManager()
                    .getActivityInfo(new ComponentName(
                            host, host.getClass()), 0);
        } catch (Exception ignored) {}
        info.name = targetClass;
        info.packageName = runtime.previewPackage;
        info.applicationInfo =
                runtime.appContext
                        .getApplicationInfo();
        if (themeId != 0) info.theme = themeId;
        if (nativeActivity && runtime.libName != null
                && !runtime.libName.isEmpty()) {
            if (info.metaData == null) {
                info.metaData = new Bundle();
            }
            info.metaData.putString(
                    "android.app.lib_name",
                    runtime.libName);
        }
        return info;
    }

    private IBinder hostToken() {
        try {
            Field field = Activity.class
                    .getDeclaredField("mToken");
            field.setAccessible(true);
            Object token = field.get(host);
            return token instanceof IBinder
                    ? (IBinder) token : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private Object resolveArg(Class<?> type,
                              Context context,
                              ActivityInfo info,
                              Intent intent) {
        String name = type.getName();
        if (type == Context.class) return context;
        if (name.equals(
                "android.app.ActivityThread")) {
            return PayloadRuntime.activityThread();
        }
        if (name.equals(
                "android.app.Instrumentation")) {
            return runtime.instrumentation;
        }
        if (type == IBinder.class) return hostToken();
        if (name.equals("android.app.Application")) {
            return runtime.realApp;
        }
        if (type == Intent.class) return intent;
        if (type == ActivityInfo.class) return info;
        if (type == CharSequence.class) {
            return host.getTitle();
        }
        if (name.equals(
                "android.content.res.Configuration")) {
            return host.getResources()
                    .getConfiguration();
        }
        if (type == int.class) return 0;
        if (type == boolean.class) return false;
        return null;
    }
}
