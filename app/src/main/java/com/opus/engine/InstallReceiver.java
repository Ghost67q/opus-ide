package com.opus.engine;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;

/**
 * Recebe o resultado da sessão de instalação do Android
 * (PackageInstaller) e abre a tela de confirmação quando o sistema pede.
 */
public class InstallReceiver extends BroadcastReceiver {

    public interface Listener {
        void onPendingUserAction();
        void onSuccess(String message);
        void onFailure(String message);
    }

    private static Listener listener;

    public static void setListener(Listener l) {
        listener = l;
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) return;
        int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, -999);
        String message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);

        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT);
            if (confirm != null) {
                try {
                    confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    context.startActivity(confirm);
                } catch (Throwable ignored) {}
            }
            if (listener != null) listener.onPendingUserAction();
        } else if (status == PackageInstaller.STATUS_SUCCESS) {
            if (listener != null) listener.onSuccess(message == null ? "Instalado" : message);
            // Sem tela ouvindo: logcat e o unico destino
            // possivel (sem projeto conhecido pra fonte ide).
            else android.util.Log.i("OpusIDE",
                    "[install] Aplicativo instalado");
        } else {
            InstallFailure.Kind kind = InstallFailure
                    .classifySessionStatus(status, message);
            String detail = message == null ? "" : message;
            String msg = kind == InstallFailure.Kind.CANCELLED
                    ? "Instalação cancelada"
                    : "Falha na instalação (" + kind.name()
                            + (detail.isEmpty() ? ""
                                    : ": " + detail) + ")";
            if (listener != null) listener.onFailure(msg);
            else android.util.Log.w("OpusIDE", "[install] " + msg);
        }
    }
}
