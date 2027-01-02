package com.opus.engine.sandbox;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Looper;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Pedido de permissao do guest com recurso no meio:
 * recurso ativado e ainda sem consentimento nao
 * responde na hora — o dialog da IDE
 * (PermissionRequestListener) decide, um por vez, na
 * ordem dos pedidos. Desativado, ja consentido ou
 * permissao fora de recurso responde imediato pelo
 * estado, como sempre (desativado = negado sem
 * dialog). Sem listener: negado (seguro), logado.
 * Permitir grava o consentimento
 * (setResourceGranted) antes de responder; negar/
 * fechar responde negado e o consentimento segue
 * false. Embutido persiste nas prefs (SandboxPermissions
 * modo IDE); isolado e snapshot em memoria e quem
 * persiste e a IDE, avisada pelo listener da tela
 * (MSG_RESOURCE_GRANTED).
 */
final class SandboxPermissionRequests {

    private final SandboxRunner r;
    private final ArrayDeque<Request> queue =
            new ArrayDeque<Request>();
    private Request showing;

    SandboxPermissionRequests(SandboxRunner r) {
        this.r = r;
    }

    private static final class Request {
        Activity caller;
        String resultWho;
        int requestCode;
        String[] permissions;
        String[] resourceIds;
        boolean viaIntent;
        long generation;
        final AtomicBoolean settled =
                new AtomicBoolean();
        Runnable dismissDialog;
    }

    SandboxPermissions permissions() {
        SandboxPermissions perms = r.sessionPermissions;
        if (perms != null) return perms;
        return r.sandbox == null ? null
                : r.sandbox.permissions;
    }

    /** Recursos do pedido aguardando consentimento:
     *  ativados e ainda sem granted. */
    String[] pendingResources(String[] permissions) {
        SandboxPermissions perms = permissions();
        List<String> out = new ArrayList<String>();
        if (perms == null || permissions == null) {
            return new String[0];
        }
        for (String permission : permissions) {
            String id = SandboxPermissions
                    .resourceForPermission(permission);
            if (id == null || out.contains(id)) continue;
            if (perms.resourceEnabled(id)
                    && !perms.resourceGranted(id)) {
                out.add(id);
            }
        }
        return out.toArray(new String[0]);
    }

    /** Resultado por permissao: recurso manda pelo
     *  estado proprio (desativado/sem consentimento
     *  nega mesmo se outra regra concederia); demais
     *  pelo checkSelfPermission contido de sempre. */
    int[] computeGrants(String[] permissions) {
        int[] grants = new int[permissions.length];
        SandboxPermissions perms = permissions();
        for (int i = 0; i < permissions.length; i++) {
            String id = SandboxPermissions
                    .resourceForPermission(permissions[i]);
            if (id != null) {
                grants[i] = perms != null
                        && perms.resourceEnabled(id)
                        && perms.resourceGranted(id)
                        ? PackageManager.PERMISSION_GRANTED
                        : PackageManager.PERMISSION_DENIED;
            } else {
                grants[i] = r.sandbox == null
                        ? PackageManager.PERMISSION_DENIED
                        : r.sandbox.checkSelfPermission(
                                permissions[i]);
            }
        }
        return grants;
    }

    /**
     * Entrada unica do pedido do guest. viaIntent =
     * ACTION_REQUEST_PERMISSIONS (resultado via
     * deliverActivityResult, contrato AndroidX);
     * direto = onRequestPermissionsResult na Activity.
     */
    void request(Activity caller, String resultWho,
                 int requestCode, String[] permissions,
                 boolean viaIntent) {
        String[] perms = permissions == null
                ? new String[0] : permissions;
        String[] pending = pendingResources(perms);
        if (pending.length == 0) {
            deliver(caller, resultWho, requestCode, perms,
                    viaIntent, false);
            return;
        }
        Request request = new Request();
        request.caller = caller;
        request.resultWho = resultWho;
        request.requestCode = requestCode;
        request.permissions = perms;
        request.resourceIds = pending;
        request.viaIntent = viaIntent;
        request.generation = r.generation.get();
        synchronized (queue) {
            queue.add(request);
        }
        r.detail("requestPermissions do guest aguarda "
                + "dialog de recurso: "
                + java.util.Arrays.toString(pending));
        showNext();
    }

    private void deliver(final Activity caller,
            String resultWho, int requestCode,
            String[] permissions, boolean viaIntent,
            boolean async) {
        if (viaIntent) {
            Intent data = new Intent();
            data.putExtra("android.content.pm.extra"
                    + ".REQUEST_PERMISSIONS_NAMES",
                    permissions);
            data.putExtra("android.content.pm.extra"
                    + ".REQUEST_PERMISSIONS_RESULTS",
                    computeGrants(permissions));
            if (caller != null && requestCode >= 0) {
                r.deliverActivityResult(caller, resultWho,
                        requestCode, Activity.RESULT_OK,
                        data);
            }
            return;
        }
        if (!async) {
            r.stackOps.dispatchPermissionResultNow(caller,
                    requestCode, permissions);
            return;
        }
        final int code = requestCode;
        final String[] perms = permissions;
        r.mainHandler.post(new Runnable() {
            @Override public void run() {
                if (!r.sessionActive
                        || r.entryOf(caller) == null) {
                    return;
                }
                r.stackOps.dispatchPermissionResultNow(
                        caller, code, perms);
            }
        });
    }

    /** Um dialog por vez, na ordem dos pedidos. */
    private void showNext() {
        if (Looper.myLooper()
                != Looper.getMainLooper()) {
            r.mainHandler.post(new Runnable() {
                @Override public void run() {
                    showNext();
                }
            });
            return;
        }
        final Request request;
        synchronized (queue) {
            if (showing != null || queue.isEmpty()) {
                return;
            }
            request = queue.poll();
            showing = request;
        }
        if (!r.sessionActive
                || request.generation
                        != r.generation.get()) {
            settle(request, false,
                    "sessao acabou antes do dialog");
            return;
        }
        // Consentimento pode ter chegado enquanto
        // esperava na fila (outro pedido do mesmo
        // recurso): nao mostra dialog a toa.
        String[] stillPending =
                pendingResources(request.permissions);
        if (stillPending.length == 0) {
            settle(request, true, "ja consentido");
            return;
        }
        request.resourceIds = stillPending;
        SandboxRunner.PermissionRequestListener listener =
                r.permissionRequestListener;
        Runnable dismiss = null;
        if (listener != null) {
            try {
                // Dialogo e da IDE: classloader dela,
                // nunca o do guest.
                dismiss = r.withIdeClassLoader(
                        new java.util.concurrent
                                .Callable<Runnable>() {
                            @Override public Runnable
                                    call() {
                                return listener
                                        .onPermissionRequest(
                                                request
                                                        .resourceIds,
                                                request
                                                        .permissions,
                                                new Runnable() {
                                                    @Override
                                                    public void
                                                            run() {
                                                        settle(
                                                                request,
                                                                true,
                                                                null);
                                                    }
                                                },
                                                new Runnable() {
                                                    @Override
                                                    public void
                                                            run() {
                                                        settle(
                                                                request,
                                                                false,
                                                                null);
                                                    }
                                                });
                            }
                        });
            } catch (Throwable e) {
                r.log("Dialogo de permissao de recurso "
                        + "falhou (" + r.shortError(e)
                        + "); negado");
                dismiss = null;
            }
        }
        if (dismiss == null) {
            if (listener == null) {
                r.log("Permissao de recurso sem dialog "
                        + "da IDE; negado: "
                        + java.util.Arrays.toString(
                                request.resourceIds));
            }
            settle(request, false, null);
            return;
        }
        request.dismissDialog = dismiss;
        if (request.settled.get()) {
            // Decidiu durante a abertura (callback
            // sincrono): fecha o dialogo que nasceu.
            try {
                dismiss.run();
            } catch (Throwable ignored) {}
        }
    }

    private void settle(Request request, boolean allow,
                        String why) {
        if (!request.settled.compareAndSet(false, true)) {
            return;
        }
        synchronized (queue) {
            if (showing == request) showing = null;
        }
        boolean alive = r.sessionActive
                && request.generation
                        == r.generation.get();
        if (allow && alive && why == null) {
            SandboxPermissions perms = permissions();
            if (perms != null) {
                for (String id : request.resourceIds) {
                    perms.setResourceGranted(id, true);
                }
            }
            r.log("Recurso permitido pelo usuario: "
                    + java.util.Arrays.toString(
                            request.resourceIds));
        } else if (!allow || why != null) {
            r.detail("Recurso "
                    + (allow ? "respondido" : "negado")
                    + (why == null ? "" : " (" + why + ")")
                    + ": " + java.util.Arrays.toString(
                            request.resourceIds));
        }
        if (alive) {
            deliver(request.caller, request.resultWho,
                    request.requestCode,
                    request.permissions,
                    request.viaIntent, true);
        }
        showNext();
    }

    /** Sessao parando/trocando com dialog aberto ou
     *  pedido na fila: fecha sem conceder; guest vivo
     *  recebe negado uma vez, nao fica esperando. */
    void dismissAll(String why) {
        List<Request> pending =
                new ArrayList<Request>();
        synchronized (queue) {
            if (showing != null) {
                pending.add(showing);
                showing = null;
            }
            pending.addAll(queue);
            queue.clear();
        }
        for (Request request : pending) {
            if (!request.settled.compareAndSet(false,
                    true)) {
                continue;
            }
            r.detail("Dialogo de permissao de recurso "
                    + "fechado (" + why + "): "
                    + java.util.Arrays.toString(
                            request.resourceIds));
            deliver(request.caller, request.resultWho,
                    request.requestCode,
                    request.permissions,
                    request.viaIntent, true);
            if (request.dismissDialog != null) {
                try {
                    request.dismissDialog.run();
                } catch (Throwable ignored) {}
            }
        }
    }
}
