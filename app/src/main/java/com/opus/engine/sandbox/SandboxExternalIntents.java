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
 * Intents do guest: tela interna sobe na sessao;
 * externo so com dialogo/aprovacao do usuario.
 */
final class SandboxExternalIntents {

    final SandboxRunner r;

    SandboxExternalIntents(SandboxRunner r) {
        this.r = r;
    }

    public boolean startGuestActivity(
            Activity caller, Intent intent,
            int requestCode, Bundle options) {
        return startGuestActivity(caller, null, intent,
                requestCode, options);
    }

    public boolean startGuestActivity(
            final Activity caller, final String resultWho,
            final Intent intent, final int requestCode,
            Bundle options) {
        if (!r.sessionActive) return false;
        // Navegacao sempre na thread principal.
        if (Looper.myLooper() != Looper.getMainLooper()) {
            r.mainHandler.post(new Runnable() {
                @Override public void run() {
                    startGuestActivity(caller, resultWho,
                            intent, requestCode, null);
                }
            });
            return true;
        }
        try {
            // Pedido de permissao que chegou sem passar pela
            // instrumentation (contexto/start direto):
            // responde pelo estado/dialog de recurso, nao
            // abre tela externa.
            String[] permissionNames = SandboxActivityStack
                    .permissionRequestNames(intent);
            if (permissionNames != null) {
                // Mesmo roteamento da instrumentation,
                // preservando resultWho (Fragment/AndroidX
                // recebe no callback dele, nao so na
                // Activity) e o dialog de recurso.
                if (caller != null && requestCode >= 0) {
                    r.handlePermissionRequest(caller,
                            resultWho, intent, requestCode);
                }
                return true;
            }
            // O virtual nunca manda pra tela de
            // configuracoes: quem tem a permissao real
            // e a IDE, que pede ao sistema na hora do
            // uso (recurso real) ou entrega dado
            // simulado. Guest abrindo configuracoes
            // (app, localizacao, notificacao, fontes
            // desconhecidas...) e contido aqui, sem
            // dialog externo e sem sair do preview.
            if (isSettingsIntent(intent)) {
                return blockSettingsIntent(caller,
                        resultWho, intent, requestCode);
            }
            String className = r.resolveGuestActivityClass(intent);
            if (className == null) {
                // Fora do guest: diálogo da IDE decide
                // (Abrir/Cancelar); sem handler real, false
                // e quem chamou lança
                // ActivityNotFoundException. Resultado
                // cancelado sai uma vez só no cancelamento,
                // nunca duplicado aqui.
                return handleExternalIntent(caller, resultWho,
                        intent, requestCode);
            }
            int flags = intent.getFlags();
            if ((flags & Intent.FLAG_ACTIVITY_CLEAR_TASK) != 0) {
                while (!r.stack.isEmpty()) {
                    r.destroyEntry(r.stack.get(r.stack.size() - 1),
                            false);
                }
            }
            SandboxEntry existing = null;
            for (SandboxEntry entry : r.stack) {
                if (entry.info != null
                        && className.equals(entry.info.name)) {
                    existing = entry;
                }
            }
            ActivityInfo info = r.activityInfoFor(className);
            boolean singleTop = info.launchMode
                    == ActivityInfo.LAUNCH_SINGLE_TOP
                    || (flags
                            & Intent.FLAG_ACTIVITY_SINGLE_TOP) != 0;
            boolean clearTop = (flags
                    & Intent.FLAG_ACTIVITY_CLEAR_TOP) != 0
                    || info.launchMode
                            == ActivityInfo.LAUNCH_SINGLE_TASK
                    || info.launchMode
                            == ActivityInfo.LAUNCH_SINGLE_INSTANCE;
            if (existing != null && clearTop) {
                while (r.topEntry() != existing) {
                    r.destroyEntry(r.topEntry(), false);
                }
                r.deliverNewIntent(existing, intent);
                r.resumeEntry(existing);
                r.notifyDecor();
                return true;
            }
            if (existing != null && singleTop
                    && r.topEntry() == existing) {
                r.deliverNewIntent(existing, intent);
                return true;
            }
            r.pushActivity(intent, caller, requestCode, null);
            return true;
        } catch (Throwable e) {
            r.handleGuestCrash(e);
            return true;
        }
    }

    public void startGuestActivities(Activity caller,
                                               Intent[] intents,
                                               Bundle options) {
        if (intents == null) return;
        for (Intent intent : intents) {
            startGuestActivity(caller, intent, -1, options);
        }
    }

    // ---------- intent externo: diálogo da IDE ----------

    /**
     * Intent fora do guest: com handler real, não sai da tela
     * sem decisão do usuário — diálogo da IDE (Abrir/Cancelar,
     * padrão seguro cancelar, inclusive back/dismiss) e só a
     * aprovação abre de verdade pela Activity da IDE. Sem
     * handler real retorna false e quem chamou lança
     * ActivityNotFoundException, como no Android real, sem
     * diálogo. Retorna true quando o pedido foi assumido
     * (diálogo na tela ou na fila).
     */
    boolean handleExternalIntent(Activity caller,
                                         String resultWho,
                                         Intent intent,
                                         int requestCode) {
        if (intent == null) return false;
        if (isSettingsIntent(intent)) {
            return blockSettingsIntent(caller,
                    resultWho, intent, requestCode);
        }
        if (!hasRealHandler(intent)) {
            r.log(EngineTexts.t("s_tx_eng_87", "Intent externo sem handler: componente={0} action={1} pacote={2} dados={3}", intent.getComponent(),
                    intent.getAction(), intent.getPackage(),
                    safeDataForLog(intent.getData())));
            return false;
        }
        SandboxExternalRequest request = new SandboxExternalRequest();
        request.caller = caller;
        request.resultWho = resultWho;
        // Cópia: guest mutando o intent depois não muda o
        // destino que o usuário viu/aprovou.
        request.intent = new Intent(intent);
        request.requestCode = requestCode;
        request.description = describeExternalIntent(intent,
                false);
        request.logDescription = describeExternalIntent(intent,
                true);
        request.generation = r.generation.get();
        r.detail("Intent externo do preview aguardando "
                + "decisão do usuário (nada abriu ainda): "
                + oneLine(request.logDescription));
        synchronized (r.externalQueue) {
            r.externalQueue.add(request);
        }
        showNextExternalIntent();
        return true;
    }

    /** Tela de configuracoes do Android, por acao ou
     *  por pacote/componente explicito. */
    static boolean isSettingsIntent(Intent intent) {
        if (intent == null) return false;
        String action = intent.getAction();
        if (action != null
                && action.startsWith("android.settings.")) {
            return true;
        }
        if ("com.android.settings".equals(
                intent.getPackage())) {
            return true;
        }
        ComponentName component = intent.getComponent();
        return component != null
                && "com.android.settings".equals(
                        component.getPackageName());
    }

    /** Configuracoes contido: loga, responde cancelado
     *  uma vez e nao abre nada fora do preview. */
    boolean blockSettingsIntent(Activity caller,
                                         String resultWho,
                                         Intent intent,
                                         int requestCode) {
        r.detail("Intent de configuracoes do guest "
                + "contido no preview (quem pede "
                + "permissao real ao sistema e a IDE): "
                + intent.getAction());
        if (caller != null && requestCode >= 0) {
            r.deliverActivityResult(caller, resultWho,
                    requestCode, Activity.RESULT_CANCELED,
                    null);
        }
        return true;
    }

    /** Handler real no aparelho, pelo PackageManager da IDE
     *  (nunca o do guest, que simula o mundo dele). */
    boolean hasRealHandler(Intent intent) {
        if (r.hostContext == null) return false;
        try {
            PackageManager pm = r.hostContext.getPackageManager();
            ResolveInfo info = pm.resolveActivity(
                    probeIntent(intent), 0);
            if (info == null || info.activityInfo == null) {
                return false;
            }
            if (!isSystemResolver(info)) return true;
            // Chooser/SEND resolvem pro seletor do sistema
            // mesmo sem app de destino: handler real é quem
            // está atrás do seletor.
            Intent target = chooserTarget(intent);
            java.util.List<ResolveInfo> all =
                    pm.queryIntentActivities(
                            probeIntent(target != null
                                    ? target : intent), 0);
            if (all != null) {
                for (ResolveInfo candidate : all) {
                    if (candidate != null
                            && candidate.activityInfo != null
                            && !isSystemResolver(candidate)) {
                        return true;
                    }
                }
            }
            return false;
        } catch (Throwable e) {
            r.log(EngineTexts.t("s_tx_eng_88", "Handler do intent externo nao conferido ({0})", r.shortError(e)));
            return false;
        }
    }

    static boolean isSystemResolver(ResolveInfo info) {
        return info.activityInfo != null
                && "android".equals(info.activityInfo.packageName)
                && info.activityInfo.name != null
                && info.activityInfo.name.contains(
                        "ResolverActivity");
    }

    /** Cópia de sondagem: startActivity soma
     *  CATEGORY_DEFAULT na resolução implícita;
     *  resolveActivity não. */
    static Intent probeIntent(Intent intent) {
        Intent probe = new Intent(intent);
        if (probe.getComponent() == null) {
            probe.addCategory(Intent.CATEGORY_DEFAULT);
        }
        return probe;
    }

    static Intent chooserTarget(Intent intent) {
        if (intent == null
                || !Intent.ACTION_CHOOSER.equals(
                        intent.getAction())) {
            return null;
        }
        try {
            Object extra = intent.getParcelableExtra(
                    Intent.EXTRA_INTENT);
            return extra instanceof Intent
                    ? (Intent) extra : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** Um diálogo por vez, na ordem dos pedidos. */
    void showNextExternalIntent() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            r.mainHandler.post(new Runnable() {
                @Override public void run() {
                    showNextExternalIntent();
                }
            });
            return;
        }
        final SandboxExternalRequest request;
        synchronized (r.externalQueue) {
            if (r.externalShowing != null
                    || r.externalQueue.isEmpty()) {
                return;
            }
            request = r.externalQueue.poll();
            r.externalShowing = request;
        }
        if (!r.sessionActive
                || request.generation != r.generation.get()) {
            // Sessão parou/trocou com pedido na fila: não
            // mostra diálogo de sessão morta nem abre nada.
            if (request.settled.compareAndSet(false, true)) {
                r.log(EngineTexts.t("s_tx_eng_89", "Intent externo descartado (sessao acabou): {0}",
                        oneLine(request.logDescription)));
            }
            clearExternalShowing(request);
            showNextExternalIntent();
            return;
        }
        SandboxRunner.ExternalIntentListener listener = r.externalIntentListener;
        Runnable dismiss = null;
        if (listener != null) {
            try {
                // Diálogo é da IDE: classloader dela, nunca o
                // do guest (tema/classe do guest não vazam).
                dismiss = r.withIdeClassLoader(
                        new java.util.concurrent.Callable<Runnable>() {
                            @Override public Runnable call() {
                                return listener.onExternalIntent(
                                        request.description,
                                        new Runnable() {
                                            @Override public void run() {
                                                settleExternalOpen(
                                                        request);
                                            }
                                        },
                                        new Runnable() {
                                            @Override public void run() {
                                                settleExternalCancel(
                                                        request);
                                            }
                                        });
                            }
                        });
            } catch (Throwable e) {
                r.log(EngineTexts.t("s_tx_eng_90", "Dialogo de intent externo falhou ({0}); cancelado", r.shortError(e)));
                dismiss = null;
            }
        }
        if (dismiss == null) {
            // Sem listener/diálogo na tela: padrão seguro
            // cancela, nunca abre direto.
            if (listener == null) {
                r.log(EngineTexts.t("s_tx_eng_91", "Intent externo sem dialogo da IDE; cancelado"));
            }
            settleExternalCancel(request);
            return;
        }
        request.dismissDialog = dismiss;
        if (request.settled.get()) {
            // Decidiu durante a abertura (callback síncrono):
            // fecha o diálogo que acabou de nascer.
            try { dismiss.run(); } catch (Throwable ignored) {}
        }
    }

    void settleExternalOpen(SandboxExternalRequest request) {
        if (!request.settled.compareAndSet(false, true)) {
            return;
        }
        clearExternalShowing(request);
        if (!r.sessionActive
                || request.generation != r.generation.get()) {
            r.log(EngineTexts.t("s_tx_eng_92", "Intent externo aprovado apos o fim da sessao; nada abriu: {0}",
                    oneLine(request.logDescription)));
            showNextExternalIntent();
            return;
        }
        Activity host = r.hostContext instanceof Activity
                ? (Activity) r.hostContext : null;
        if (host == null || host.isFinishing()
                || host.isDestroyed()) {
            r.log(EngineTexts.t("s_tx_eng_93", "Intent externo aprovado, IDE fechada; nada abriu: {0}",
                    oneLine(request.logDescription)));
            deliverExternalCancelled(request);
            showNextExternalIntent();
            return;
        }
        try {
            final Activity ide = host;
            final Intent target = new Intent(request.intent);
            r.withIdeClassLoader(new Runnable() {
                @Override public void run() {
                    // Pela Activity da IDE: a instrumentation
                    // delega (não é guest) e o app externo
                    // abre de verdade, fora do preview.
                    ide.startActivity(target);
                }
            });
            r.log(EngineTexts.t("s_tx_eng_94", "Intent externo aberto: {0}",
                    oneLine(request.logDescription)));
        } catch (Throwable e) {
            r.log(EngineTexts.t("s_tx_eng_95", "Falha ao abrir intent externo: {0} · {1}",
                    oneLine(request.logDescription), r.shortError(e)));
            deliverExternalCancelled(request);
        }
        showNextExternalIntent();
    }

    void settleExternalCancel(SandboxExternalRequest request) {
        if (!request.settled.compareAndSet(false, true)) {
            return;
        }
        clearExternalShowing(request);
        r.log(EngineTexts.t("s_tx_eng_96", "Intent externo cancelado: {0}",
                oneLine(request.logDescription)));
        deliverExternalCancelled(request);
        showNextExternalIntent();
    }

    /** Resultado cancelado uma vez só: quem chama já venceu
     *  a trava settled do pedido. */
    void deliverExternalCancelled(
            SandboxExternalRequest request) {
        if (request.requestCode >= 0 && request.caller != null) {
            r.deliverCancelledResult(request.caller,
                    request.resultWho, request.requestCode);
        }
    }

    void clearExternalShowing(SandboxExternalRequest request) {
        synchronized (r.externalQueue) {
            if (r.externalShowing == request) {
                r.externalShowing = null;
            }
        }
    }

    /** Sessão parando/trocando com diálogo aberto ou pedido
     *  na fila: fecha sem abrir; aprovação tardia cai na
     *  trava settled/generation e não abre nada depois. */
    void dismissExternalIntents(String why) {
        java.util.List<SandboxExternalRequest> pending =
                new java.util.ArrayList<SandboxExternalRequest>();
        synchronized (r.externalQueue) {
            if (r.externalShowing != null) {
                pending.add(r.externalShowing);
                r.externalShowing = null;
            }
            pending.addAll(r.externalQueue);
            r.externalQueue.clear();
        }
        for (SandboxExternalRequest request : pending) {
            if (!request.settled.compareAndSet(false, true)) {
                continue;
            }
            r.log(EngineTexts.t("s_tx_eng_97", "Dialogo de intent externo fechado ({0}): {1}", why,
                    oneLine(request.logDescription)));
            // Na parada da sessão a entrega assíncrona cai no
            // vazio (guest destruído); no cancelamento de
            // lançamento com sessão viva, o guest recebe o
            // cancelado uma vez só.
            deliverExternalCancelled(request);
            if (request.dismissDialog != null) {
                try {
                    request.dismissDialog.run();
                } catch (Throwable ignored) {}
            }
        }
    }

    static String oneLine(String text) {
        return text == null ? ""
                : text.replace("\n", " · ");
    }

    /** Destino legível pro diálogo (PT curto): o que o app
     *  tentou abrir fora, sem despejar extras do guest. Na
     *  versão de log, link vai sem query/fragmento. */
    static String describeExternalIntent(Intent intent,
                                                 boolean forLog) {
        Intent target = chooserTarget(intent);
        boolean chooser = target != null;
        Intent shown = chooser ? target : intent;
        StringBuilder out = new StringBuilder();
        if (chooser) {
            out.append(Intent.ACTION_SEND.equals(
                            shown.getAction())
                    || Intent.ACTION_SEND_MULTIPLE.equals(
                            shown.getAction())
                    ? "Escolher app para compartilhar"
                    : "Escolher app externo");
        }
        String destination = externalDestination(shown, forLog);
        if (destination != null) {
            if (out.length() > 0) out.append('\n');
            out.append(destination);
        }
        if (out.length() == 0) {
            out.append("Outro app");
        }
        out.append("\nAção: ")
                .append(readableAction(shown.getAction()));
        ComponentName component = shown.getComponent();
        if (component != null) {
            out.append("\nApp: ")
                    .append(component.getPackageName());
            out.append("\nTela: ").append(shortClassName(
                    component.getClassName()));
        } else if (shown.getPackage() != null) {
            out.append("\nApp: ").append(shown.getPackage());
        }
        if (shown.getType() != null) {
            out.append("\nTipo: ").append(shown.getType());
        }
        return out.toString();
    }

    static String externalDestination(Intent intent,
                                              boolean forLog) {
        String action = intent.getAction();
        Uri data = intent.getData();
        if (Intent.ACTION_SEND.equals(action)
                || Intent.ACTION_SEND_MULTIPLE.equals(action)) {
            return "Compartilhar com outro app";
        }
        if (action != null
                && action.startsWith("android.settings.")) {
            return "Configurações do Android";
        }
        if (data != null) {
            String scheme = data.getScheme();
            if ("http".equals(scheme) || "https".equals(scheme)) {
                String host = data.getHost();
                String link = forLog
                        ? safeDataForLog(data)
                        : truncate(String.valueOf(data), 180);
                return "Link: " + (host == null ? scheme : host)
                        + "\n" + link;
            }
            if ("tel".equals(scheme)) {
                return (Intent.ACTION_CALL.equals(action)
                        ? "Ligar para: " : "Discar: ")
                        + data.getSchemeSpecificPart();
            }
            if ("mailto".equals(scheme)) {
                return "E-mail para: "
                        + data.getSchemeSpecificPart();
            }
            if ("sms".equals(scheme) || "smsto".equals(scheme)) {
                return "SMS para: "
                        + data.getSchemeSpecificPart();
            }
            if ("geo".equals(scheme)) {
                return "Local no mapa: " + truncate(
                        data.getSchemeSpecificPart(), 120);
            }
            if ("market".equals(scheme)) {
                return "Loja de apps: " + truncate(
                        String.valueOf(data), 120);
            }
            return "Abrir: " + (forLog
                    ? safeDataForLog(data)
                    : truncate(String.valueOf(data), 180));
        }
        if (Intent.ACTION_DIAL.equals(action)) {
            return "Discador do telefone";
        }
        if (Intent.ACTION_CALL.equals(action)) {
            return "Ligação telefônica";
        }
        return null;
    }

    static String readableAction(String action) {
        if (action == null) {
            return "abrir tela (componente explícito)";
        }
        String[] prefixes = {"android.intent.action.",
                "android.settings.", "android.provider."};
        for (String prefix : prefixes) {
            if (action.startsWith(prefix)) {
                return action.substring(prefix.length());
            }
        }
        return truncate(action, 80);
    }

    static String shortClassName(String className) {
        if (className == null) return "";
        int dot = className.lastIndexOf('.');
        return dot >= 0 && dot + 1 < className.length()
                ? className.substring(dot + 1) : className;
    }

    static String safeDataForLog(Uri data) {
        if (data == null) return null;
        // Caixa-preta sem query/fragmento: link pode levar
        // token; esquema+host+caminho bastam pro rastro.
        String scheme = data.getScheme();
        if ("http".equals(scheme) || "https".equals(scheme)) {
            return scheme + "://" + data.getHost()
                    + truncate(data.getPath() == null
                            ? "" : data.getPath(), 80);
        }
        return scheme == null ? "dados" : scheme + ":…";
    }

    static String truncate(String text, int max) {
        if (text == null) return "";
        return text.length() <= max ? text
                : text.substring(0, max) + "…";
    }
}
