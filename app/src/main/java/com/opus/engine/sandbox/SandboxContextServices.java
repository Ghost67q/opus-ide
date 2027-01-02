package com.opus.engine.sandbox;

import com.opus.engine.EngineTexts;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.AssetManager;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.database.sqlite.SQLiteDatabase;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.UserHandle;
import android.util.AttributeSet;
import android.view.Display;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Servicos do sistema do guest: ponte real auditada,
 * stub contido local, inflater do guest e toggles do
 * Ambiente virtual (sensores, som/volume, vibracao).
 */
final class SandboxContextServices {

    final SandboxServiceClone cloneOps = new SandboxServiceClone(this);

    final SandboxContext ctx;

    SandboxContextServices(SandboxContext ctx) {
        this.ctx = ctx;
    }

    // ---------- serviços do sistema: allowlist ----------

    /**
     * Ponte de servicos do sistema (intermediario
     * invisivel, IDE imparcial, nenhum branch por app):
     *
     * - CONTIDO (padrao): stub local da sessao, classe
     *   real do framework com o binder trocado por proxy
     *   local. Consulta responde como app instalado sem
     *   recurso/sem permissao (lista vazia, false, objeto
     *   vazio), acao fica local e logada 1x. Vale para
     *   notificacao, alarme, clipboard, download, appops,
     *   autofill, contas, device policy, job, vibrator,
     *   location, activity, power, connectivity/wifi sem
     *   rede, shortcut, launcher_apps, user, storage,
     *   usb, print, consumer_ir, restrictions, tv_input,
     *   companion_device, cross_profile_apps, role,
     *   permission, appwidget, media_session,
     *   media_projection, search, keyguard, accessibility,
     *   usage_stats, storage_stats, biometric,
     *   fingerprint, credential, midi, ethernet, nsd,
     *   wifi_p2p/aware/rtt, vpn, ipsec e qualquer servico
     *   desconhecido/futuro: servico novo nao vaza real
     *   por omissao. Stub que nao materializa (manager sem
     *   campo de servico para trocar, reflexao barrada)
     *   volta null logado = aparelho sem o recurso, nunca
     *   o real agindo como IDE. Excecao: location, onde o
     *   sistema barra pela permissao real da IDE
     *   (SecurityException = sem permissao) e null
     *   quebraria quem nao faz null-check.
     * - PONTE REAL auditada (isBridgeService): verdade do
     *   aparelho necessaria para o guest funcionar como
     *   app (sensor e audio so com os toggles do Ambiente
     *   virtual ligados; desligados viram stub contido,
     *   display, input, captioning,
     *   input_method, battery, thermal,
     *   hardware_properties) ou manager sem campo de
     *   servico onde clone seria o real disfarcado e a
     *   acao ja e barrada pelo sistema sem permissao real
     *   da IDE (camera, audio, telephony, bluetooth, nfc,
     *   backup, telecom, carrier_config, euicc). Nao
     *   pedimos permissao complexa para a IDE simular:
     *   toggle ligado sem permissao real da IDE responde
     *   como sem recurso, logado 1x.
     * - connectivity/wifi: rede concedida segue real
     *   como antes; rede negada vira stub sem rede.
     * - wallpaper/isms: null logado (wallpaper real
     *   vazaria a imagem do usuario; ISms cru enviaria
     *   SMS como IDE). SmsManager estatico e limite
     *   declarado no log de telephony.
     */
    static boolean isBridgeService(String name) {
        return "sensor".equals(name)
                || "display".equals(name)
                || "input".equals(name)
                || "captioning".equals(name)
                // TextClassifier real: stub contido
                // devolvia null em suggestSelection e o
                // Chromium estourava NPE em
                // TextSelection.getSelectionStartIndex()
                // ao selecionar texto (caixa-preta
                // Portfolio). Servico do aparelho, sem
                // permissao, igual app instalado.
                || "textclassification".equals(name)
                || "input_method".equals(name)
                || "battery".equals(name)
                || "thermal".equals(name)
                || "hardware_properties".equals(name)
                || "audio".equals(name)
                || "camera".equals(name)
                || "telephony".equals(name)
                || "telephony_subscription_service"
                        .equals(name)
                || "bluetooth".equals(name)
                || "nfc".equals(name)
                || "backup".equals(name)
                || "telecom".equals(name)
                || "carrier_config".equals(name)
                || "euicc".equals(name);
    }

    static boolean isContainedService(String name) {
        return name != null && !isBridgeService(name)
                && !Context.LAYOUT_INFLATER_SERVICE
                        .equals(name)
                && !Context.WINDOW_SERVICE.equals(name);
    }

    /** Limite honesto da ponte real, 1x por servico e
     *  estado do toggle: o que o sistema barra e o que
     *  passa por fora do contexto (classe estatica/direta
     *  no mesmo processo). */
    void logBridgeLimit(String name) {
        String permission = null;
        String detail = null;
        if ("camera".equals(name)) {
            permission = "android.permission.CAMERA";
            detail = "recurso camera real consentido"
                    + " e IDE com CAMERA: abre de"
                    + " verdade como IDE (mesmo uid);"
                    + " guest fecha o que abrir";
        } else if ("audio".equals(name)) {
            permission = "android.permission.RECORD_AUDIO";
            detail = "volume/foco/modo sao ponte do"
                    + " aparelho; microfone pelo estado"
                    + " do recurso microphone"
                    + " (AudioRecord direto nao passa"
                    + " pelo contexto, limite"
                    + " declarado)";
        } else if ("telephony".equals(name)
                || "telephony_subscription_service"
                        .equals(name)) {
            permission =
                    "android.permission.READ_PHONE_STATE";
            detail = "identidade/linha/celula sao "
                    + "barrados pelo sistema sem permissao "
                    + "real da IDE, mesmo com o toggle "
                    + "ligado; operadora/tipo de rede e o "
                    + "que app sem permissao ve; "
                    + "SmsManager estatico nao passa pelo "
                    + "contexto e enviar SMS e barrado "
                    + "pelo sistema (IDE sem SEND_SMS)";
        } else if ("bluetooth".equals(name)) {
            permission =
                    "android.permission.BLUETOOTH_CONNECT";
            detail = "recurso bluetooth real"
                    + " consentido e IDE com permissao:"
                    + " estado/pareados/descoberta"
                    + " reais como IDE;"
                    + " BluetoothAdapter estatico nao"
                    + " passa pelo contexto";
        } else if ("nfc".equals(name)) {
            permission = "android.permission.NFC";
            detail = "so estado passa; acao NFC e "
                    + "barrada pelo sistema/pacote da IDE";
        }
        if (detail == null) return;
        boolean granted = ctx.checkSelfPermission(permission)
                == PackageManager.PERMISSION_GRANTED;
        ctx.logContainedOnce("bridge|" + name + "|" + granted,
                "getSystemService(" + name + ") ponte "
                        + "limitada (toggle "
                        + (granted ? "ligado" : "negado")
                        + "): " + detail);
    }

    android.view.LayoutInflater guestInflater() {
        // Cache por contexto: clone novo a cada chamada
        // perdia o Factory2 que o AppCompatDelegate instala
        // no inflater da tela (installViewFactory) — a
        // inflacao seguinte vinha sem substituicao
        // AppCompat e sem o contexto da tela. No Android
        // real o inflater e um por Activity/contexto.
        if (ctx.cachedInflater != null) return ctx.cachedInflater;
        android.view.LayoutInflater inflater =
                (android.view.LayoutInflater) ctx.hostSystemService(
                        Context.LAYOUT_INFLATER_SERVICE);
        if (inflater == null) return null;
        android.view.LayoutInflater cloned =
                new SandboxGuestLayoutInflater(inflater, ctx, ctx);
        if (ctx.shared.guestClassLoader != null) {
            try {
                java.lang.reflect.Field field =
                        android.view.LayoutInflater.class
                                .getDeclaredField("mClassLoader");
                field.setAccessible(true);
                field.set(cloned, ctx.shared.guestClassLoader);
            } catch (Throwable ignored) {}
        }
        ctx.cachedInflater = cloned;
        return cloned;
    }

    /**
     * Decor de janela AppCompat sem action_bar interno nao
     * pode reter FEATURE_ACTION_BAR do framework.
     *
     * No app instalado o tema AppCompat/Material herda do
     * pai de framework NoActionBar (android:windowNoTitle
     * =true, android:windowActionBar=false), o PhoneWindow
     * pede FEATURE_NO_TITLE e Dialog.show nao constroi o
     * WindowDecorActionBar do framework. No preview a tela
     * resolve android:windowActionBar=true/windowNoTitle
     * =false (caixa-preta pos-onCreate) mesmo com
     * alertDialogTheme certo: o overlay do dialogo so
     * define windowActionBar AppCompat=false e
     * windowIsFloating=true, herda os attrs de framework
     * da tela, o decor flutuante de titulo nao tem
     * com.android.internal.R.id.action_bar e Dialog.show
     * estoura NPE em WindowDecorActionBar.getDecorToolbar
     * (findViewById(action_bar) null). O delegate AppCompat
     * nao repassa o FEATURE_NO_TITLE do AlertController
     * pro PhoneWindow, entao ninguem limpa a feature.
     *
     * Aqui, logo depois que o PhoneWindow infla o decor e
     * antes de Dialog.show consultar hasFeature, pede
     * FEATURE_NO_TITLE na janela -- o mesmo efeito do tema
     * instalado: PhoneWindow.requestFeature remove
     * FEATURE_ACTION_BAR e o titulo de framework fica
     * escondido, com o subDecor AppCompat dono do titulo.
     * So vale pra tema com attr AppCompat windowActionBar
     * (descendente AppCompat/Material) e decor sem
     * action_bar interno: tema so de framework com action
     * bar de verdade e decor com action_bar nao mudam.
     */
    void afterGuestDecorInflate(int resource,
                                        ViewGroup root,
                                        View view) {
        try {
            if (root == null || view == null) return;
            if (!root.getClass().getName().endsWith(
                    ".DecorView")) {
                return;
            }
            int internalActionBar = ctx.hostBase().getResources()
                    .getIdentifier("action_bar", "id",
                            "android");
            if (internalActionBar == 0) {
                // com.android.internal.R.id.action_bar,
                // id de framework estavel no framework-res.
                internalActionBar = 0x010201c2;
            }
            if ((root.findViewById(internalActionBar)
                            != null
                    || view.findViewById(internalActionBar)
                            != null)) {
                return;
            }
            int appCompatActionBar = ctx.getResources()
                    .getIdentifier("windowActionBar", "attr",
                            ctx.projectPackage);
            if (appCompatActionBar == 0) return;
            Context decorContext = root.getContext();
            if (decorContext == null) return;
            android.util.TypedValue value =
                    new android.util.TypedValue();
            if (!decorContext.getTheme().resolveAttribute(
                    appCompatActionBar, value, true)) {
                return;
            }
            Window window = decorWindow(root);
            if (window == null || !window.hasFeature(
                    Window.FEATURE_ACTION_BAR)) {
                return;
            }
            window.requestFeature(Window.FEATURE_NO_TITLE);
            if (window.hasFeature(Window.FEATURE_ACTION_BAR)) {
                try {
                    java.lang.reflect.Method remove = window
                            .getClass().getMethod(
                                    "removeFeature", int.class);
                    remove.setAccessible(true);
                    remove.invoke(window,
                            Window.FEATURE_ACTION_BAR);
                } catch (Throwable ignored) {}
            }
            String layoutName;
            try {
                layoutName = ctx.getResources()
                        .getResourceName(resource);
            } catch (Throwable e) {
                layoutName = "0x"
                        + Integer.toHexString(resource);
            }
            ctx.logContainedOnce("guest-decor-no-title",
                    "decor do guest sem action_bar interno "
                    + "com FEATURE_ACTION_BAR de framework ("
                    + layoutName + "): FEATURE_NO_TITLE "
                    + "aplicado como no tema AppCompat "
                    + "instalado, dialogo/bottom sheet abre "
                    + "sem WindowDecorActionBar do framework");
        } catch (Throwable e) {
            ctx.logContainedOnce("guest-decor-no-title-fail",
                    "decor do guest: nao deu pra limpar "
                    + "FEATURE_ACTION_BAR sem action_bar "
                    + "interno: " + e);
        }
    }

    /** Window dona do DecorView (campo mWindow do
     *  framework), sem expor a janela do host: decor do
     *  guest tem a janela do guest/dialogo dele. */
    static Window decorWindow(View decor) {
        Class<?> type = decor.getClass();
        while (type != null) {
            try {
                java.lang.reflect.Field field = type
                        .getDeclaredField("mWindow");
                field.setAccessible(true);
                Object window = field.get(decor);
                return window instanceof Window
                        ? (Window) window : null;
            } catch (Throwable e) {
                type = type.getSuperclass();
            }
        }
        return null;
    }

    public Object getSystemService(String name) {
        if (name == null) return null;
        if (Context.LAYOUT_INFLATER_SERVICE.equals(name)) {
            return guestInflater();
        }
        if (Context.WINDOW_SERVICE.equals(name)
                && ctx.shared.host != null) {
            android.view.WindowManager wm =
                    ctx.shared.host.guestWindowManager();
            if (wm != null) return wm;
        }
        // Sem recurso de proposito: wallpaper real vazaria
        // a imagem do usuario (IDE tem acesso a arquivos)
        // e ISms cru enviaria SMS como IDE. Null aqui e o
        // que aparelho sem o servico devolve.
        if ("wallpaper".equals(name)
                || "isms".equals(name)
                || "isms_mms".equals(name)) {
            ctx.logContainedOnce("service-none|" + name,
                    "getSystemService(" + name
                            + ") sem recurso no preview: "
                            + "null (real vazaria/agiria "
                            + "como IDE)");
            return null;
        }
        // Rede: concedida segue real como antes; negada,
        // ConnectivityManager/Wifi respondem sem rede
        // (stub local), nunca o estado real do aparelho.
        if ("connectivity".equals(name)
                || "wifi".equals(name)) {
            if (ctx.permissions.networkAllowed()) {
                return ctx.hostSystemService(name);
            }
            Object stub = containedService(name);
            ctx.logContainedOnce("network-denied-service",
                    "Internet desligada no preview: "
                            + "ConnectivityManager/Wifi sem "
                            + "rede e socket Java do guest "
                            + "bloqueado na trava; nativo, "
                            + "WebView e DNS sao limite "
                            + "(mesmo uid, sem firewall)");
            if (stub != null) return stub;
            ctx.logContainedOnce("service-null|" + name,
                    EngineTexts.t("s_tx_eng_110", "getSystemService({0}) sem rede: null", name));
            return null;
        }
        // Toggles do Ambiente virtual: sensor e audio sao
        // ponte real com o toggle ligado (comportamento
        // atual) e stub contido com ele desligado. A
        // trava e no servico entregue ao guest, nos dois
        // modos (embutido le a pref, isolado le o
        // snapshot do launch).
        if (Context.SENSOR_SERVICE.equals(name)) {
            if (ctx.permissions.sensorsAllowed()) {
                return ctx.hostSystemService(name);
            }
            Object stub = containedService(name);
            ctx.logContainedOnce("env-toggle|sensors",
                    "Sensores desligados no Ambiente "
                            + "virtual: SensorManager sem "
                            + "sensores e sem eventos; "
                            + "leitura de sensor fora do "
                            + "contexto (nativo) e limite "
                            + "de mesmo uid");
            if (stub != null) return stub;
            ctx.logContainedOnce("service-null|sensor",
                    "getSystemService(sensor) sem "
                            + "sensores: null (stub nao "
                            + "materializou)");
            return null;
        }
        if (Context.AUDIO_SERVICE.equals(name)) {
            // Microfone: AudioManager segue som/volume;
            // AudioRecord/MediaRecorder diretos nao
            // passam pelo contexto (limite honesto).
            int micMode = SandboxResourceAdapters.mode(
                    ctx, "microphone");
            SandboxResourceAdapters.logMode(ctx, name,
                    "microphone",
                    micMode == SandboxResourceAdapters
                            .REAL
                            ? "AudioRecord/MediaRecorder"
                                    + " diretos gravam de"
                                    + " verdade (IDE com"
                                    + " RECORD_AUDIO, mesmo"
                                    + " uid)"
                            : "sem gravacao simulada;"
                                    + " AudioRecord direto"
                                    + " nao e interceptavel"
                                    + " e, se a IDE ja tem"
                                    + " RECORD_AUDIO de"
                                    + " outro projeto, o"
                                    + " sistema pode deixar"
                                    + " gravar mesmo sem"
                                    + " consentimento"
                                    + " (limite, mesmo uid);"
                                    + " sem a permissao real"
                                    + " da IDE o sistema"
                                    + " barra");
            if (ctx.permissions.soundAllowed()
                    && ctx.permissions.volumeAllowed()) {
                logBridgeLimit(name);
                return ctx.hostSystemService(name);
            }
            Object stub = containedService(name);
            if (!ctx.permissions.soundAllowed()) {
                ctx.logContainedOnce("env-toggle|sound",
                        "Som do preview desligado "
                                + "(mudo) no Ambiente "
                                + "virtual: AudioManager "
                                + "contido sem efeitos/foco "
                                + "e volume lido mudo; "
                                + "MediaPlayer/AudioTrack/"
                                + "SoundPool/nativo/WebView "
                                + "diretos nao passam pelo "
                                + "AudioManager e sao limite "
                                + "de mesmo uid");
            }
            if (!ctx.permissions.volumeAllowed()) {
                ctx.logContainedOnce("env-toggle|volume",
                        "Volume desligado no Ambiente "
                                + "virtual: guest nao muda "
                                + "o volume do aparelho pelo "
                                + "AudioManager contido");
            }
            if (stub != null) return stub;
            ctx.logContainedOnce("service-null|audio",
                    "getSystemService(audio) contido: "
                            + "null (stub nao materializou, "
                            + "real nao entregue)");
            return null;
        }
        // Recursos: estado manda no servico entregue.
        // Real consentido + IDE com permissao do
        // sistema = manager real; resto = clone
        // contido/simulado, nunca o real disfarcado.
        if (Context.LOCATION_SERVICE.equals(name)
                || "camera".equals(name)
                || "bluetooth".equals(name)) {
            String resource =
                    Context.LOCATION_SERVICE.equals(name)
                            ? "location" : name;
            int mode = SandboxResourceAdapters.mode(
                    ctx, resource);
            if (mode == SandboxResourceAdapters.REAL) {
                SandboxResourceAdapters.logMode(ctx,
                        name, resource,
                        "manager real do aparelho"
                                + " (IDE com permissao do"
                                + " sistema); guest fecha o"
                                + " que abrir, isolado mata"
                                + " no stop, embutido pode"
                                + " segurar camera/mic se o"
                                + " guest nao fechar");
                return ctx.hostSystemService(name);
            }
            String detail;
            if ("location".equals(resource)) {
                detail = mode
                        == SandboxResourceAdapters
                                .SIMULATED
                        ? "posicao falsa gps/network,"
                                + " providers ligados,"
                                + " updates ate"
                                + " removeUpdates/stop"
                        : "sem posicao (SecurityException"
                                + " como sem permissao;"
                                + " real bloqueado responde"
                                + " vazio logado)";
            } else if ("camera".equals(resource)) {
                detail = "lista/caracteristicas publicas"
                        + " do aparelho, abertura contida"
                        + " pelo pacote do guest (nunca"
                        + " abre como IDE); sem frame"
                        + " falso Camera2/CameraX"
                        + " (limite declarado)";
            } else {
                detail = "adapter desligado, sem"
                        + " pareados/descoberta;"
                        + " BluetoothAdapter estatico nao"
                        + " passa pelo contexto (limite,"
                        + " mesmo uid)";
            }
            SandboxResourceAdapters.logMode(ctx, name,
                    resource, detail);
            Object stub = containedService(name);
            if (stub != null) return stub;
            ctx.logContainedOnce("service-null|" + name,
                    "getSystemService(" + name
                            + ") contido: null (stub nao"
                            + " materializou, real nao"
                            + " entregue)");
            return null;
        }
        if (Context.NOTIFICATION_SERVICE.equals(name)) {
            int mode = SandboxResourceAdapters.mode(
                    ctx, "notifications");
            SandboxResourceAdapters.logMode(ctx, name,
                    "notifications",
                    mode == SandboxResourceAdapters.REAL
                            ? "posta fora do preview como"
                                    + " IDE (mesmo uid)"
                            : "contida local, nunca posta"
                                    + " como IDE");
            Object stub = containedService(name);
            if (stub != null) return stub;
            ctx.logContainedOnce(
                    "service-null|notification",
                    "getSystemService(notification)"
                            + " contido: null (stub nao"
                            + " materializou, real nao"
                            + " entregue)");
            return null;
        }
        if (isContainedService(name)) {
            Object stub = containedService(name);
            if (stub != null) return stub;
            // Stub nao materializou: nunca entregar o real
            // agindo como IDE (clipboard/download/location
            // reais vazavam antes neste fallback). Unica
            // excecao: location, barrada pelo sistema sem
            // permissao real da IDE, onde null quebraria
            // quem nao faz null-check e o real responde
            // SecurityException como sem permissao.
            if (Context.LOCATION_SERVICE.equals(name)) {
                ctx.logContainedOnce("service-real|location",
                        "getSystemService(location): stub "
                                + "nao materializou, real "
                                + "entregue barrado pelo "
                                + "sistema (IDE sem "
                                + "localizacao real)");
                return ctx.hostSystemService(name);
            }
            ctx.logContainedOnce("service-null|" + name,
                    EngineTexts.t("s_tx_eng_111", "getSystemService({0}) contido: null", name));
            return null;
        }
        // Ponte real auditada (isBridgeService).
        logBridgeLimit(name);
        return ctx.hostSystemService(name);
    }

    void tryServiceExemptions() { cloneOps.tryServiceExemptions(); }

    Object containedService(String name) { return cloneOps.containedService(name); }

    Object containedPackageInstaller(Object real) { return cloneOps.containedPackageInstaller(real); }

    Object cloneWithLocalService(String name,
    Object real)
    throws Exception { return cloneOps.cloneWithLocalService(name, real); }

    java.lang.reflect.Field findServiceField(
    Class<?> clazz) { return cloneOps.findServiceField(clazz); }

    Object constructClone(String name, Object real,
    Object proxy) { return cloneOps.constructClone(name, real, proxy); }

    Object constructorArg(String name, Object real,
    Object proxy,
    Class<?> type) { return cloneOps.constructorArg(name, real, proxy, type); }

    Object allocateClone(Object real) throws Exception { return cloneOps.allocateClone(real); }

    void copyFields(Object from, Object to) { cloneOps.copyFields(from, to); }

    void replaceIdentityFields(Object clone) { cloneOps.replaceIdentityFields(clone); }
}
