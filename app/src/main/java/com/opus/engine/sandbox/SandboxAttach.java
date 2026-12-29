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
 * Attach da Activity do guest: token de janela do
 * host, WindowManager e resolucao de argumentos do
 * Activity.attach sem vazar a IDE.
 */
final class SandboxAttach {

    final SandboxRunner r;

    SandboxAttach(SandboxRunner r) {
        this.r = r;
    }

    /**
     * Attach como no Android real, com dois tokens separados:
     * o token de identidade (entry.token, Binder proprio) vai
     * no attach e segura finish/permissoes/start na sessao;
     * o token de JANELA e religado depois ao token real do
     * host do preview (bindGuestWindow), porque e ele que o
     * WindowManager valida ao abrir dialogo/popup do guest
     * (Window.adjustLayoutParamsForSubWindow usa o mAppToken
     * da janela do guest; com Binder proprio era BadToken).
     * Sem janela preservada: primeira abertura no Android
     * real tambem passa window=null e o framework cria a
     * PhoneWindow do guest com o contexto dele.
     */
    void attachGuest(SandboxEntry entry) throws Exception {
        Activity activity = entry.activity;
        Method attach = null;
        for (Method m : Activity.class.getDeclaredMethods()) {
            if ("attach".equals(m.getName())
                    && m.getParameterTypes().length >= 10) {
                attach = m;
                break;
            }
        }
        if (attach == null) {
            throw new IllegalStateException("attach indisponível");
        }
        attach.setAccessible(true);
        Class<?>[] types = attach.getParameterTypes();
        Object[] args = new Object[types.length];
        for (int i = 0; i < types.length; i++) {
            args[i] = resolveAttachArg(types[i], entry);
            if (args[i] != null && !types[i].isInstance(args[i])
                    && !types[i].isPrimitive()) {
                args[i] = null;
            }
        }
        try {
            attach.invoke(activity, args);
        } catch (java.lang.reflect.InvocationTargetException e) {
            Throwable cause = e.getCause() == null ? e : e.getCause();
            throw new IllegalStateException(
                    "Falha ao montar a Activity no ambiente: "
                            + r.causeChain(cause), cause);
        }
        bindGuestWindow(entry);
    }

    /** Token real da janela do host do preview (a Activity
     *  da IDE que hospeda o decor, embutido ou tela cheia:
     *  os dois vivem na mesma janela dela). Nunca entrega a
     *  Activity do host ao guest: so o Binder da janela,
     *  que o guest ja enxergaria via decor.getWindowToken()
     *  com o decor anexado. */
    IBinder hostWindowToken() {
        if (!(r.hostContext instanceof Activity)) return null;
        Activity host = (Activity) r.hostContext;
        try {
            Window window = host.getWindow();
            if (window != null) {
                if (window.getAttributes().token != null) {
                    return window.getAttributes().token;
                }
                View decor = window.peekDecorView();
                if (decor != null
                        && decor.getWindowToken() != null) {
                    return decor.getWindowToken();
                }
            }
        } catch (Throwable ignored) {}
        try {
            java.lang.reflect.Field field = Activity.class
                    .getDeclaredField("mToken");
            field.setAccessible(true);
            Object token = field.get(host);
            return token instanceof IBinder
                    ? (IBinder) token : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /**
     * Religa a janela do guest ao token real do host depois
     * do attach (o attach gravou o token proprio como
     * mAppToken da janela). Dialogo com contexto da Activity
     * do guest, AlertDialog/AppCompat/Material, popup e menu
     * passam a abrir como janela filha da janela do host,
     * sobre o preview embutido e em tela cheia, sem
     * BadToken. O mToken da Activity continua o proprio:
     * finish/back/permissoes nao alcancam a IDE. Trocar de
     * tela do guest religa a nova entrada ao mesmo token;
     * rotacionar nao troca o token (host trata
     * orientation/screenSize sem recriar); parar limpa as
     * janelas do guest (cleanupGuestWindows).
     */
    void bindGuestWindow(SandboxEntry entry) {
        Activity activity = entry.activity;
        Window window = activity == null ? null
                : activity.getWindow();
        if (window == null) return;
        IBinder hostToken = hostWindowToken();
        entry.windowToken = hostToken;
        if (hostToken == null) {
            if (!r.windowTokenLogged) {
                r.windowTokenLogged = true;
                r.log(EngineTexts.t("s_tx_eng_85", "Janela do guest sem token: dialogo pode falhar (BadToken)"));
            }
            return;
        }
        window.getAttributes().token = hostToken;
        if (r.hostContext instanceof Activity) {
            boolean hardware = entry.info != null
                    && (entry.info.flags
                    & ActivityInfo.FLAG_HARDWARE_ACCELERATED)
                    != 0;
            window.setWindowManager(
                    ((Activity) r.hostContext).getWindowManager(),
                    hostToken,
                    r.manifest.packageName + "/"
                            + (entry.info == null ? ""
                            : entry.info.name),
                    hardware);
            // Activity.getWindowManager()/getSystemService(
            // WINDOW) leem o campo capturado no attach:
            // aponta pro WindowManager local novo (pai =
            // janela do guest, token = host). Se a reflexao
            // for barrada, o antigo tambem resolve pelo pai.
            r.setFieldQuiet(activity, "mWindowManager",
                    window.getWindowManager());
        }
        if (!r.windowTokenLogged) {
            r.windowTokenLogged = true;
            r.detail("Janela do guest ligada ao token real "
                    + "do host: dialogo/popup abrem sem "
                    + "BadToken; finish/back/permissoes "
                    + "seguem no token proprio do guest");
        }
    }

    /** WindowManager da tela atual do guest p/ contexto
     *  sem Activity (Application/dialogo via app context):
     *  mesmo pai/token da tela, em vez do WindowManager da
     *  IDE. Null fora de sessao: chamador cai no host. */
    public android.view.WindowManager
            guestWindowManager() {
        SandboxEntry top = r.topEntry();
        if (!r.sessionActive || top == null
                || top.activity == null) {
            return null;
        }
        Window window = top.activity.getWindow();
        return window == null ? null
                : window.getWindowManager();
    }

    Object resolveAttachArg(Class<?> type, SandboxEntry entry) {
        String name = type.getName();
        if (type == Activity.class) return null;
        if (type == android.app.Application.class) {
            return r.guestApplication;
        }
        if (type == Window.class) return null;
        if (type == Intent.class) return entry.intent;
        if (type == ActivityInfo.class) return entry.info;
        if (type == Configuration.class) {
            return new Configuration(r.sandbox.getResources()
                    .getConfiguration());
        }
        if (type == CharSequence.class) {
            return entry.info.nonLocalizedLabel != null
                    ? entry.info.nonLocalizedLabel
                    : r.manifest.packageName;
        }
        if (type == String.class) return r.manifest.packageName;
        if (name.endsWith("Instrumentation")) {
            return r.instrumentation != null ? r.instrumentation
                    : r.originalInstrumentation;
        }
        if (name.endsWith("ActivityThread")) {
            try {
                Class<?> threadClass = Class.forName(
                        "android.app.ActivityThread");
                return threadClass
                        .getMethod("currentActivityThread")
                        .invoke(null);
            } catch (Throwable ignored) {
                return null;
            }
        }
        if (type == IBinder.class) {
            // Token proprio do guest: finish/requestPermissions
            // dele nunca alcancam a Activity da IDE.
            return entry.token;
        }
        if (type == int.class) return 0;
        if (type == boolean.class) return false;
        if (type == Context.class) return entry.baseContext != null
                ? entry.baseContext : r.sandbox;
        return null;
    }

    /** ActivityInfo real de arquivo p/ a classe, com
     *  applicationInfo do guest e tema resolvido. */
    ActivityInfo activityInfoFor(String className) {
        ActivityInfo archive = r.manifest.archiveActivity(className);
        ActivityInfo info = archive != null
                ? new ActivityInfo(archive) : new ActivityInfo();
        info.packageName = r.manifest.packageName;
        info.name = className;
        info.applicationInfo = r.sandbox.getApplicationInfo();
        if (archive == null) {
            // Tema declarado DESTA tela; sem ele, o da
            // application (Android real). Antes caia no
            // tema do launcher p/ toda tela: tela comum
            // herdava o tema Starting (sem AppCompat) e
            // componente Material/AppCompat quebrava na
            // inflacao/interacao.
            int declared = 0;
            try {
                declared = r.resolveRef(r.sandbox.getResources(),
                        r.manifest.activityThemes.get(className),
                        "style", r.manifest);
            } catch (Throwable ignored) {}
            info.theme = declared != 0 ? declared
                    : r.guestRes == null ? 0
                    : r.guestRes.appTheme != 0
                    ? r.guestRes.appTheme
                    : r.guestRes.effectiveTheme;
            info.icon = r.guestRes == null ? 0
                    : r.guestRes.activityIcon;
            info.labelRes = r.guestRes == null ? 0
                    : r.guestRes.activityLabelRes;
            info.nonLocalizedLabel = r.guestRes == null ? null
                    : r.guestRes.activityLabelText;
            info.configChanges = 0xFFFF;
            info.launchMode = ActivityInfo.LAUNCH_MULTIPLE;
            info.screenOrientation =
                    ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED;
            info.enabled = true;
            info.exported = true;
        }
        if (info.processName == null) {
            info.processName = r.manifest.packageName;
        }
        if (info.taskAffinity == null) {
            info.taskAffinity = r.manifest.packageName;
        }
        return info;
    }

    String resolveGuestActivityClass(Intent intent) {
        if (intent == null) return null;
        ComponentName component = intent.getComponent();
        if (component != null) {
            String className = component.getClassName();
            if (r.manifest.packageName.equals(
                    component.getPackageName())) {
                // activity-alias: archive traz o alias;
                // destino real nao vem no PackageInfo. Se a
                // classe nao existe nos dexes, pushActivity
                // falha honesto.
                return className;
            }
            // Pacote do intent divergente (namespace x
            // applicationId, sufixo de flavor, config velho
            // de projeto importado) mas classe declarada
            // como activity do guest: e navegacao interna,
            // nao externo. Conter aqui fazia splash fechar
            // sem abrir a proxima tela, em silencio.
            if (r.manifest.activities.contains(className)
                    || r.manifest.archiveActivity(className)
                            != null) {
                r.detailOnce("componentPkg|" + className,
                        "Componente do guest aceito pela "
                                + "classe declarada (pacote do "
                                + "intent "
                                + component.getPackageName()
                                + " ≠ pacote da sessão "
                                + r.manifest.packageName + "): "
                                + className);
                return className;
            }
            return null;
        }
        if (intent.getPackage() != null
                && !r.manifest.packageName.equals(
                        intent.getPackage())) {
            return null;
        }
        if (Intent.ACTION_MAIN.equals(intent.getAction())) {
            return r.manifest.launcherActivity;
        }
        // Intent implicito interno: action declarada no
        // intent-filter de uma activity do guest abre no
        // preview (unica dona da action; empate contem
        // com log, sem escolher no escuro).
        String action = intent.getAction();
        if (action != null) {
            String found = null;
            for (java.util.Map.Entry<String,
                    java.util.List<String>> entry
                    : r.manifest.activityActions.entrySet()) {
                if (entry.getValue().contains(action)) {
                    if (found != null
                            && !found.equals(entry.getKey())) {
                        r.logOnce("implicitAmbiguous|" + action,
                                EngineTexts.t("s_tx_eng_86", "Intent ambiguo contido: {0}", action));
                        return null;
                    }
                    found = entry.getKey();
                }
            }
            if (found != null) return found;
        }
        return null;
    }

    boolean isGuestComponent(Intent intent) {
        return resolveGuestActivityClass(intent) != null;
    }
}
