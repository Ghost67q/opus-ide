package com.opus.ide.core;

import android.app.Activity;
import android.content.pm.PackageManager;
import android.os.Build;

import com.opus.engine.sandbox.SandboxPermissions;
import com.opus.ui.components.Dialogs;
import com.opus.ui.core.I18n;
import com.opus.ui.core.UiText;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Dialog da IDE pro pedido de permissao de recurso do
 * guest (embutido e isolado): mostra o(s) recurso(s),
 * Negar/Permitir, fechar tambem nega. Recurso em modo
 * real (!simulated) exige a permissao do sistema pra
 * propria IDE: ao Permitir, se a IDE ainda nao tem,
 * pede ao Android (activity.requestPermissions) e so
 * depois chama onAllow/onDeny — sistema negou, guest
 * negado, nada real vaza. Simulado nao pede nada ao
 * sistema. O resultado do sistema volta pelo
 * onRequestPermissionsResult da Activity hospedeira
 * (MainActivity/PreviewActivity), roteado pra
 * handleResult com REQUEST_CODE proprio, sem tocar
 * nos fluxos de permissao que ja existiam.
 */
public final class GuestPermissionDialog {

    /** Codigo proprio: PermissionFlow usa 100 e
     *  Configuracoes usa 42. */
    public static final int REQUEST_CODE = 24117;

    private static final Map<Activity, Pending> PENDING =
            new WeakHashMap<Activity, Pending>();

    private GuestPermissionDialog() {}

    private static final class Pending {
        String[] resourceIds;
        String[] permissions;
        SandboxPermissions state;
        Runnable onAllow;
        Runnable onDeny;
    }

    /**
     * Mostra o dialog; retorna Runnable que fecha sem
     * decidir (sessao parou/trocou; tambem descarta um
     * pedido ao sistema ainda em voo), ou null se nao
     * mostrou (Activity fechando) — quem chama nega.
     * state = SandboxPermissions da sessao (prefs no
     * embutido, snapshot no isolado); null trata todo
     * recurso como real (lado seguro).
     */
    public static Runnable show(final Activity activity,
            final SandboxPermissions state,
            final String[] resourceIds,
            final String[] permissions,
            final Runnable onAllow,
            final Runnable onDeny) {
        if (activity == null || activity.isFinishing()
                || activity.isDestroyed()) {
            return null;
        }
        final AtomicBoolean decided =
                new AtomicBoolean();
        StringBuilder names = new StringBuilder();
        for (String id : resourceIds) {
            if (names.length() > 0) names.append(", ");
            names.append(I18n.t("s_res_" + id));
        }
        String body = I18n.t("s_res_perm_body") + names;
        if (!missingSystemPermissions(activity, state,
                resourceIds, permissions).isEmpty()) {
            body += "\n\n"
                    + I18n.t("s_res_perm_real_note");
        }
        final android.app.AlertDialog dialog =
                Dialogs.decision(activity,
                        I18n.t("s_res_perm_title"),
                        UiText.muted(activity, body),
                        I18n.t("s_res_perm_allow"),
                        I18n.t("s_res_perm_deny"),
                        new Runnable() {
                            @Override public void run() {
                                if (!decided.compareAndSet(
                                        false, true)) {
                                    return;
                                }
                                allow(activity, state,
                                        resourceIds,
                                        permissions,
                                        onAllow, onDeny);
                            }
                        },
                        new Runnable() {
                            @Override public void run() {
                                if (decided.compareAndSet(
                                        false, true)) {
                                    onDeny.run();
                                }
                            }
                        });
        if (dialog == null) return null;
        return new Runnable() {
            @Override public void run() {
                decided.set(true);
                synchronized (PENDING) {
                    PENDING.remove(activity);
                }
                try {
                    dialog.dismiss();
                } catch (Throwable ignored) {}
            }
        };
    }

    /** Permitir no dialog: recurso real sem permissao
     *  do sistema pede ao Android antes de conceder. */
    private static void allow(Activity activity,
            SandboxPermissions state,
            String[] resourceIds, String[] permissions,
            Runnable onAllow, Runnable onDeny) {
        List<String> missing = missingSystemPermissions(
                activity, state, resourceIds, permissions);
        if (missing.isEmpty()) {
            onAllow.run();
            return;
        }
        Pending pending = new Pending();
        pending.resourceIds = resourceIds;
        pending.permissions = permissions;
        pending.state = state;
        pending.onAllow = onAllow;
        pending.onDeny = onDeny;
        synchronized (PENDING) {
            PENDING.put(activity, pending);
        }
        try {
            activity.requestPermissions(
                    missing.toArray(new String[0]),
                    REQUEST_CODE);
        } catch (Throwable e) {
            synchronized (PENDING) {
                PENDING.remove(activity);
            }
            onDeny.run();
        }
    }

    /**
     * Resultado do pedido ao sistema, roteado pela
     * Activity hospedeira. True se era nosso (consome,
     * mesmo sem pendente — sessao pode ter parado com o
     * dialogo do sistema aberto). Concede o guest so se
     * todo recurso real ficou com ao menos uma das
     * permissoes pedidas concedida pra IDE (ex.:
     * localizacao aproximada concede COARSE sem FINE).
     */
    public static boolean handleResult(Activity activity,
            int requestCode, String[] permissions,
            int[] grantResults) {
        if (requestCode != REQUEST_CODE) return false;
        Pending pending;
        synchronized (PENDING) {
            pending = PENDING.remove(activity);
        }
        if (pending == null) return true;
        boolean ok = grantResults != null
                && grantResults.length > 0
                && realResourcesSatisfied(activity,
                        pending.state, pending.resourceIds,
                        pending.permissions);
        if (ok) {
            pending.onAllow.run();
        } else {
            pending.onDeny.run();
        }
        return true;
    }

    private static boolean isReal(SandboxPermissions state,
                                  String id) {
        return state == null
                || !state.resourceSimulated(id);
    }

    /** Permissoes do sistema que faltam pra IDE pros
     *  recursos reais pedidos (so as que o guest
     *  pediu). Permissao que nao existe nesta versao do
     *  Android (Bluetooth novo < 31, notificacao < 33)
     *  nao e pedida: la ela e normal/inexistente. */
    private static List<String> missingSystemPermissions(
            Activity activity, SandboxPermissions state,
            String[] resourceIds, String[] permissions) {
        List<String> missing = new ArrayList<String>();
        if (permissions == null) return missing;
        for (String permission : permissions) {
            String id = SandboxPermissions
                    .resourceForPermission(permission);
            if (id == null || !contains(resourceIds, id)) {
                continue;
            }
            if (!isReal(state, id)) continue;
            if (!existsOnThisAndroid(permission)) continue;
            if (activity.checkSelfPermission(permission)
                    == PackageManager.PERMISSION_GRANTED) {
                continue;
            }
            if (!missing.contains(permission)) {
                missing.add(permission);
            }
        }
        return missing;
    }

    private static boolean realResourcesSatisfied(
            Activity activity, SandboxPermissions state,
            String[] resourceIds, String[] permissions) {
        for (String id : resourceIds) {
            if (!isReal(state, id)) continue;
            boolean any = false;
            boolean asked = false;
            if (permissions != null) {
                for (String permission : permissions) {
                    if (!id.equals(SandboxPermissions
                            .resourceForPermission(
                                    permission))) {
                        continue;
                    }
                    asked = true;
                    if (!existsOnThisAndroid(permission)
                            || activity.checkSelfPermission(
                                    permission)
                                    == PackageManager
                                            .PERMISSION_GRANTED) {
                        any = true;
                    }
                }
            }
            if (asked && !any) return false;
        }
        return true;
    }

    private static boolean existsOnThisAndroid(
            String permission) {
        if ("android.permission.BLUETOOTH_CONNECT"
                        .equals(permission)
                || "android.permission.BLUETOOTH_SCAN"
                        .equals(permission)
                || "android.permission.BLUETOOTH_ADVERTISE"
                        .equals(permission)) {
            return Build.VERSION.SDK_INT >= 31;
        }
        if ("android.permission.POST_NOTIFICATIONS"
                .equals(permission)) {
            return Build.VERSION.SDK_INT >= 33;
        }
        return true;
    }

    private static boolean contains(String[] values,
                                    String wanted) {
        if (values == null) return false;
        for (String value : values) {
            if (wanted.equals(value)) return true;
        }
        return false;
    }
}
