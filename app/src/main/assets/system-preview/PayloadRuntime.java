package opus.systempreview;

import android.app.Application;
import android.app.Instrumentation;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.ContentProvider;
import android.content.Context;
import android.content.pm.ProviderInfo;
import android.content.res.AssetManager;
import android.content.res.Resources;
import android.os.IBinder;

import dalvik.system.DexClassLoader;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Payload carregado neste processo, compartilhado por
 * activity/service/receiver/provider do projeto: um
 * classloader, uma Application real, recursos do APK
 * compilado. So existe depois do handshake com a IDE;
 * componente que o sistema inicia a frio (sem IDE) nao
 * executa codigo velho.
 */
final class PayloadRuntime {

    static PayloadRuntime current;

    final File payloadApk;
    final String payloadHash;
    String originalPackage = "";
    String previewPackage = "";
    String launcherClass = "";
    String applicationClass = "";
    String libName = "";
    String themeRef = "";
    String iconRef = "";
    String iconHash = "";
    final Map<String, String> aliasTargets =
            new HashMap<String, String>();
    final Map<String, String> activityThemes =
            new HashMap<String, String>();
    final Map<String, String> stubs =
            new HashMap<String, String>();

    ClassLoader loader;
    Resources resources;
    Application realApp;
    PayloadContext appContext;
    File nativeDir;
    PayloadInstrumentation instrumentation;

    private PayloadRuntime(File payloadApk,
                           String payloadHash) {
        this.payloadApk = payloadApk;
        this.payloadHash = payloadHash;
    }

    String stubFor(String className) {
        return stubs.get(className);
    }

    static synchronized PayloadRuntime load(
            Context ctx, File payloadApk, String meta,
            String payloadHash) throws Exception {
        if (current != null
                && current.payloadHash.equals(
                        payloadHash)) {
            return current;
        }
        PayloadRuntime runtime = new PayloadRuntime(
                payloadApk, payloadHash);
        runtime.parseMeta(meta);
        if (runtime.previewPackage.isEmpty()) {
            runtime.previewPackage =
                    ctx.getPackageName();
        }
        runtime.nativeDir = runtime.extractNative(ctx);
        File optimized = new File(ctx.getFilesDir(),
                "payload/optimized");
        optimized.mkdirs();
        runtime.loader = new DexClassLoader(
                payloadApk.getAbsolutePath(),
                optimized.getAbsolutePath(),
                runtime.nativeDir.getAbsolutePath(),
                ctx.getClassLoader());
        runtime.addNativeDirToHostLoader(ctx);
        runtime.resources =
                runtime.payloadResources(ctx);
        runtime.instrumentation =
                new PayloadInstrumentation(runtime);
        runtime.appContext = new PayloadContext(
                ctx.getApplicationContext(), runtime);
        if (runtime.applicationClass != null
                && !runtime.applicationClass.isEmpty()) {
            Class<?> appClass = Class.forName(
                    runtime.applicationClass, true,
                    runtime.loader);
            runtime.realApp = runtime.instrumentation
                    .newApplication(appClass,
                            runtime.appContext);
            runtime.realApp.onCreate();
        } else {
            runtime.realApp =
                    (Application) ctx
                            .getApplicationContext();
        }
        current = runtime;
        return runtime;
    }

    private void parseMeta(String meta) {
        if (meta == null) return;
        for (String part : meta.split("\n")) {
            int eq = part.indexOf('=');
            if (eq < 0) continue;
            String key = part.substring(0, eq);
            String value = part.substring(eq + 1);
            if ("package".equals(key)) {
                originalPackage = value;
            } else if ("preview".equals(key)) {
                previewPackage = value;
            } else if ("launcher".equals(key)) {
                launcherClass = value;
            } else if ("application".equals(key)) {
                applicationClass = value;
            } else if ("lib".equals(key)) {
                libName = value;
            } else if ("theme".equals(key)) {
                themeRef = value;
            } else if ("icon".equals(key)) {
                iconRef = value;
            } else if ("iconHash".equals(key)) {
                iconHash = value;
            } else if (key.startsWith("alias.")) {
                aliasTargets.put(key.substring(6),
                        value);
            } else if (key.startsWith(
                    "activityTheme.")) {
                activityThemes.put(
                        key.substring(14), value);
            } else if (key.startsWith("stub.")) {
                stubs.put(key.substring(5), value);
            }
        }
    }

    String resolveActivity(String className) {
        if (className == null || className.isEmpty()
                || className.equals(
                        "opus.systempreview."
                                + "BootstrapActivity")) {
            return launcherClass;
        }
        String target = aliasTargets.get(className);
        return target != null ? target : className;
    }

    int themeIdFor(String className) {
        String ref = activityThemes.get(className);
        if (ref == null || ref.isEmpty()) {
            ref = themeRef;
        }
        return resolveTheme(ref);
    }

    int resolveTheme(String ref) {
        if (ref == null || ref.isEmpty()) return 0;
        try {
            if (ref.startsWith("@android:style/")) {
                String name = ref.substring(15)
                        .replace('.', '_');
                Field field = android.R.style.class
                        .getField(name);
                return field.getInt(null);
            }
            if (ref.startsWith("@style/")) {
                return resources.getIdentifier(
                        ref.substring(7), "style",
                        originalPackage);
            }
        } catch (Throwable ignored) {}
        return 0;
    }

    // --- componentes delegados ---

    Service createService(Service stub,
                          String targetClass)
            throws Exception {
        Class<?> cls = Class.forName(
                targetClass, true, loader);
        Service service = (Service) cls
                .getDeclaredConstructor()
                .newInstance();
        attachService(stub, service, targetClass);
        return service;
    }

    private void attachService(Service stub,
                               Service service,
                               String targetClass)
            throws Exception {
        Method attach = null;
        for (Method m : Service.class
                .getDeclaredMethods()) {
            if ("attach".equals(m.getName())) {
                attach = m;
                break;
            }
        }
        if (attach == null) return;
        attach.setAccessible(true);
        Class<?>[] types = attach.getParameterTypes();
        Object[] args = new Object[types.length];
        for (int i = 0; i < types.length; i++) {
            args[i] = serviceArg(types[i], stub,
                    targetClass);
        }
        attach.invoke(service, args);
    }

    private Object serviceArg(Class<?> type,
                              Service stub,
                              String targetClass) {
        String name = type.getName();
        if (type == Context.class) return appContext;
        if (name.equals(
                "android.app.ActivityThread")) {
            return activityThread();
        }
        if (type == String.class) return targetClass;
        if (type == IBinder.class) {
            return field(stub, "mToken");
        }
        if (type == Application.class) return realApp;
        if (name.equals(
                "android.app.IActivityManager")) {
            try {
                Method getService = Class.forName(
                        "android.app.ActivityManager")
                        .getDeclaredMethod("getService");
                getService.setAccessible(true);
                return getService.invoke(null);
            } catch (Throwable ignored) {
                return null;
            }
        }
        return null;
    }

    BroadcastReceiver createReceiver(
            String targetClass) throws Exception {
        Class<?> cls = Class.forName(
                targetClass, true, loader);
        return (BroadcastReceiver) cls
                .getDeclaredConstructor()
                .newInstance();
    }

    ContentProvider createProvider(
            ContentProvider stub, String targetClass)
            throws Exception {
        Class<?> cls = Class.forName(
                targetClass, true, loader);
        ContentProvider provider = (ContentProvider)
                cls.getDeclaredConstructor()
                        .newInstance();
        ProviderInfo info = (ProviderInfo)
                field(stub, "mInfo");
        // attachInfo chama onCreate do provider real,
        // com a autoridade verbatim do manifesto.
        provider.attachInfo(appContext, info);
        return provider;
    }

    static Object activityThread() {
        try {
            Method current = Class.forName(
                    "android.app.ActivityThread")
                    .getDeclaredMethod(
                            "currentActivityThread");
            current.setAccessible(true);
            return current.invoke(null);
        } catch (Throwable ignored) {
            return null;
        }
    }

    static Object field(Object target, String name) {
        Class<?> cls = target.getClass();
        while (cls != null) {
            try {
                Field f = cls.getDeclaredField(name);
                f.setAccessible(true);
                return f.get(target);
            } catch (Throwable ignored) {
                cls = cls.getSuperclass();
            }
        }
        return null;
    }

    // --- payload: nativo e recursos ---

    private File extractNative(Context ctx)
            throws Exception {
        String abi = android.os.Build.SUPPORTED_ABIS[0];
        File dir = new File(ctx.getFilesDir(),
                "payload/native-"
                        + System.nanoTime());
        dir.mkdirs();
        ZipFile zip = new ZipFile(payloadApk);
        java.util.Enumeration<? extends ZipEntry>
                entries = zip.entries();
        byte[] buf = new byte[65536];
        while (entries.hasMoreElements()) {
            ZipEntry entry = entries.nextElement();
            String name = entry.getName();
            if (!name.startsWith("lib/" + abi + "/")
                    || !name.endsWith(".so")) {
                continue;
            }
            File out = new File(dir, name.substring(
                    name.lastIndexOf('/') + 1));
            java.io.InputStream in =
                    zip.getInputStream(entry);
            FileOutputStream fos =
                    new FileOutputStream(out);
            int n;
            while ((n = in.read(buf)) != -1) {
                fos.write(buf, 0, n);
            }
            fos.close();
            in.close();
            out.setReadOnly();
        }
        zip.close();
        pruneOldNative(dir);
        return dir;
    }

    private void pruneOldNative(File keep) {
        File parent = keep.getParentFile();
        File[] files = parent == null
                ? null : parent.listFiles();
        if (files == null) return;
        for (File file : files) {
            if (file.isDirectory()
                    && file.getName()
                            .startsWith("native-")
                    && !file.equals(keep)) {
                deleteTree(file);
            }
        }
    }

    private void deleteTree(File file) {
        File[] children = file.listFiles();
        if (children != null) {
            for (File child : children) {
                deleteTree(child);
            }
        }
        file.setWritable(true);
        file.delete();
    }

    private Resources payloadResources(Context ctx)
            throws Exception {
        AssetManager assets = AssetManager.class
                .getDeclaredConstructor()
                .newInstance();
        Method addAssetPath = AssetManager.class
                .getDeclaredMethod("addAssetPath",
                        String.class);
        addAssetPath.setAccessible(true);
        addAssetPath.invoke(assets,
                payloadApk.getAbsolutePath());
        Resources hostRes = ctx.getResources();
        return new Resources(assets,
                hostRes.getDisplayMetrics(),
                hostRes.getConfiguration());
    }

    /** .so do payload achavel por loadLibrary. */
    private void addNativeDirToHostLoader(
            Context ctx) {
        try {
            ClassLoader cl = ctx.getClassLoader();
            Field pathListField = cl.getClass()
                    .getSuperclass()
                    .getDeclaredField("pathList");
            pathListField.setAccessible(true);
            Object pathList = pathListField.get(cl);
            Field dirsField = pathList.getClass()
                    .getDeclaredField(
                            "nativeLibraryDirectories");
            dirsField.setAccessible(true);
            List<File> dirs = new ArrayList<File>(
                    (List<File>) dirsField.get(pathList));
            dirs.add(0, nativeDir);
            dirsField.set(pathList, dirs);
        } catch (Throwable ignored) {}
    }
}
