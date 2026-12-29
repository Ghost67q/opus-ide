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
 * Navegacao e servicos do guest na sessao local:
 * startActivity/Service/Bind contidos no preview.
 */
final class SandboxContextNavigation {

    final SandboxContext ctx;

    SandboxContextNavigation(SandboxContext ctx) {
        this.ctx = ctx;
    }

    // getSystemService(Class) é final no Context e delega para
    // getSystemService(String) pelo registro de serviços:
    // inflater clonado e contenção por nome valem também para
    // a variante por classe (LayoutInflater.class inclusive).

    // ---------- navegação/serviços: sessão local ----------

    public void startActivity(Intent intent) {
        startActivity(intent, null);
    }

    public void startActivity(Intent intent, Bundle options) {
        if (ctx.shared.host != null) {
            // Sem Activity chamadora: pilha do runner decide
            // (guest abre no preview, externo contido).
            boolean handled = ctx.shared.host.startGuestActivity(
                    null, intent, -1, options);
            if (!handled) ctx.throwIfNoHandler(intent);
            return;
        }
        ctx.logContained("startActivity", intent);
    }

    public void startActivities(Intent[] intents) {
        startActivities(intents, null);
    }

    public void startActivities(Intent[] intents, Bundle options) {
        if (intents != null) {
            for (Intent intent : intents) {
                if (intent != null && ctx.getPackageManager()
                        .resolveActivity(intent, 0) == null) {
                    ctx.throwIfNoHandler(intent);
                }
            }
        }
        if (ctx.shared.host != null && intents != null) {
            ctx.shared.host.startGuestActivities(null, intents,
                    options);
            return;
        }
        ctx.logContained("startActivities",
                intents != null && intents.length > 0
                        ? intents[0] : null);
    }

    public ComponentName startService(Intent intent) {
        if (ctx.shared.host != null) {
            return ctx.shared.host.startGuestService(intent, false);
        }
        ctx.logContained("startService", intent);
        return intent == null ? null : intent.getComponent();
    }

    public ComponentName startForegroundService(Intent intent) {
        if (ctx.shared.host != null) {
            return ctx.shared.host.startGuestService(intent, true);
        }
        ctx.logContained("startForegroundService", intent);
        return intent == null ? null : intent.getComponent();
    }

    public boolean stopService(Intent intent) {
        if (ctx.shared.host != null) {
            return ctx.shared.host.stopGuestService(intent);
        }
        ctx.logContained("stopService", intent);
        return false;
    }

    public boolean bindService(Intent intent,
                               ServiceConnection conn, int flags) {
        if (ctx.shared.host != null) {
            return ctx.shared.host.bindGuestService(intent, conn,
                    flags);
        }
        ctx.logContained("bindService", intent);
        return false;
    }

    public boolean bindService(Intent intent, int flags,
                               java.util.concurrent.Executor executor,
                               ServiceConnection conn) {
        return bindService(intent, conn, flags);
    }

    public void unbindService(ServiceConnection conn) {
        if (ctx.shared.host != null) {
            ctx.shared.host.unbindGuestService(conn);
        }
    }

    /** Sem handler no aparelho, o Android real lanca
     *  ActivityNotFoundException — e o app tem catch p/
     *  isso. Contencao silenciosa fazia o splash seguir
     *  como se tivesse aberto e chamar finish. Handler
     *  existe mas e externo contido: segue contido
     *  logado pelo runner, sem excecao falsa. */
    void throwIfNoHandler(Intent intent) {
        if (intent == null) return;
        // Intent interno do guest (action declarada ou
        // classe declarada): runner resolve, nao e
        // "sem handler" mesmo se o PM externo nao ve.
        SandboxManifest manifest = ctx.shared.manifest;
        if (manifest != null) {
            if (Intent.ACTION_MAIN.equals(intent.getAction())) {
                return;
            }
            if (intent.getComponent() != null
                    && (manifest.activities.contains(
                            intent.getComponent()
                                    .getClassName())
                    || manifest.archiveActivity(
                            intent.getComponent()
                                    .getClassName()) != null)) {
                return;
            }
            String action = intent.getAction();
            if (action != null) {
                for (List<String> actions
                        : manifest.activityActions.values()) {
                    if (actions.contains(action)) return;
                }
            }
        }
        try {
            if (ctx.getPackageManager().resolveActivity(intent, 0)
                    == null) {
                throw new android.content
                        .ActivityNotFoundException(
                        "No Activity found to handle "
                                + intent);
            }
        } catch (android.content.ActivityNotFoundException e) {
            throw e;
        } catch (Throwable ignored) {}
    }
}
