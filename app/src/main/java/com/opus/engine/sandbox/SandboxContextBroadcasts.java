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
 * Broadcasts e receivers do guest contidos na
 * sessao: nada vaza pro sistema como IDE.
 */
final class SandboxContextBroadcasts {

    final SandboxContext ctx;

    SandboxContextBroadcasts(SandboxContext ctx) {
        this.ctx = ctx;
    }

    // ---------- broadcasts contidos ----------

    public void sendBroadcast(Intent intent) {
        sendLocal(intent, false, null, null, 0, null, null);
    }

    void sendLocal(Intent intent, boolean ordered,
                           BroadcastReceiver resultReceiver,
                           Handler scheduler, int initialCode,
                           String initialData, Bundle initialExtras) {
        if (ctx.shared.host != null) {
            ctx.shared.host.sendGuestBroadcast(intent, ordered,
                    resultReceiver, scheduler, initialCode,
                    initialData, initialExtras);
            return;
        }
        ctx.logContained("sendBroadcast", intent);
    }

    /** Receivers dinamicos do guest que casam com o intent. */
    public java.util.List<BroadcastReceiver> localReceiversFor(
            Intent intent) {
        java.util.List<BroadcastReceiver> out =
                new ArrayList<BroadcastReceiver>();
        synchronized (ctx.shared.localReceivers) {
            for (Object[] pair : ctx.shared.localReceivers) {
                IntentFilter filter = (IntentFilter) pair[1];
                if (filter != null && intent != null
                        && filter.matchAction(intent.getAction())
                        && filter.matchCategories(
                                intent.getCategories()) == null) {
                    out.add((BroadcastReceiver) pair[0]);
                }
            }
        }
        return out;
    }

    public void sendBroadcast(Intent intent,
                                        String receiverPermission) {
        sendLocal(intent, false, null, null, 0, null, null);
    }

    public void sendBroadcast(Intent intent,
                                        String receiverPermission,
                                        Bundle options) {
        sendLocal(intent, false, null, null, 0, null, null);
    }

    public void sendOrderedBroadcast(Intent intent,
                                               String receiverPermission) {
        sendLocal(intent, true, null, null, 0, null, null);
    }

    public void sendOrderedBroadcast(
            Intent intent, String receiverPermission,
            BroadcastReceiver resultReceiver, Handler scheduler,
            int initialCode, String initialData, Bundle initialExtras) {
        sendLocal(intent, true, resultReceiver, scheduler,
                initialCode, initialData, initialExtras);
    }

    public void sendOrderedBroadcast(
            Intent intent, int appOp, String receiverPermission,
            BroadcastReceiver resultReceiver, Handler scheduler,
            int initialCode, String initialData, Bundle initialExtras) {
        sendLocal(intent, true, resultReceiver, scheduler, initialCode, initialData, initialExtras);
    }

    public void sendOrderedBroadcast(
            Intent intent, String receiverPermission, Bundle options,
            BroadcastReceiver resultReceiver, Handler scheduler,
            int initialCode, String initialData, Bundle initialExtras) {
        sendLocal(intent, true, resultReceiver, scheduler, initialCode, initialData, initialExtras);
    }

    public void sendStickyBroadcast(Intent intent) {
        sendLocal(intent, false, null, null, 0, null, null);
    }

    public void sendStickyOrderedBroadcast(
            Intent intent, BroadcastReceiver resultReceiver,
            Handler scheduler, int initialCode, String initialData,
            Bundle initialExtras) {
        sendLocal(intent, true, resultReceiver, scheduler, initialCode, initialData, initialExtras);
    }

    public void removeStickyBroadcast(Intent intent) {
        ctx.logContained("removeStickyBroadcast", intent);
    }

    public void sendBroadcastAsUser(Intent intent,
                                              UserHandle user) {
        sendLocal(intent, false, null, null, 0, null, null);
    }

    public void sendBroadcastAsUser(
            Intent intent, UserHandle user,
            String receiverPermission) {
        sendLocal(intent, false, null, null, 0, null, null);
    }

    public void sendOrderedBroadcastAsUser(
            Intent intent, UserHandle user,
            String receiverPermission,
            BroadcastReceiver resultReceiver, Handler scheduler,
            int initialCode, String initialData, Bundle initialExtras) {
        sendLocal(intent, true, resultReceiver, scheduler, initialCode, initialData, initialExtras);
    }

    public void sendStickyBroadcastAsUser(Intent intent,
                                                    UserHandle user) {
        sendLocal(intent, false, null, null, 0, null, null);
    }

    public void sendStickyOrderedBroadcastAsUser(
            Intent intent, UserHandle user,
            BroadcastReceiver resultReceiver, Handler scheduler,
            int initialCode, String initialData, Bundle initialExtras) {
        sendLocal(intent, true, resultReceiver, scheduler, initialCode, initialData, initialExtras);
    }

    public void removeStickyBroadcastAsUser(
            Intent intent, UserHandle user) {
        ctx.logContained("removeStickyBroadcastAsUser", intent);
    }

    // ---------- receivers rastreados na sessão ----------

    /**
     * Receiver do guest registrado via wrapper: o sistema
     * entrega o contexto da IDE no onReceive, o wrapper troca
     * pelo sandbox. Tudo rastreado para desregistrar no stop.
     */
    BroadcastReceiver wrapReceiver(
            final BroadcastReceiver receiver) {
        BroadcastReceiver wrapper = new BroadcastReceiver() {
            @Override public void onReceive(Context context,
                                            Intent intent) {
                ClassLoader previous = Thread.currentThread()
                        .getContextClassLoader();
                if (ctx.shared.guestClassLoader != null) {
                    Thread.currentThread().setContextClassLoader(
                            ctx.shared.guestClassLoader);
                }
                try {
                    receiver.onReceive(ctx, intent);
                } finally {
                    Thread.currentThread()
                            .setContextClassLoader(previous);
                }
            }
        };
        synchronized (ctx.shared.receivers) {
            ctx.shared.receivers.add(new Object[]{receiver, wrapper});
        }
        return wrapper;
    }

    Intent registerWrapped(BroadcastReceiver receiver,
                                   IntentFilter filter,
                                   String broadcastPermission,
                                   Handler scheduler, int flags) {
        if (receiver == null) {
            // So consulta sticky: nao registra nada. Antes
            // registrava wrapper que chamava receiver null
            // no onReceive e crashava o processo da IDE.
            try {
                return ctx.hostBase().registerReceiver(null,
                        filter, broadcastPermission, scheduler);
            } catch (Throwable e) {
                return null;
            }
        }
        if (filter != null) {
            synchronized (ctx.shared.localReceivers) {
                ctx.shared.localReceivers.add(
                        new Object[]{receiver, filter});
            }
        }
        BroadcastReceiver wrapper = wrapReceiver(receiver);
        try {
            if (flags >= 0) {
                return ctx.hostBase().registerReceiver(wrapper, filter,
                        broadcastPermission, scheduler, flags);
            }
            return ctx.hostBase().registerReceiver(wrapper, filter,
                    broadcastPermission, scheduler);
        } catch (SecurityException e) {
            // Android 14 exige flag de exportação: receiver do
            // guest nasce não-exportado no ambiente.
            try {
                return ctx.hostBase().registerReceiver(wrapper, filter,
                        broadcastPermission, scheduler,
                        Context.RECEIVER_NOT_EXPORTED);
            } catch (Throwable e2) {
                android.util.Log.i("OpusSandbox",
                        "registerReceiver contido: " + e2);
                return null;
            }
        } catch (Throwable e) {
            android.util.Log.i("OpusSandbox",
                    "registerReceiver contido: " + e);
            return null;
        }
    }

    public Intent registerReceiver(BroadcastReceiver receiver,
                                   IntentFilter filter) {
        return registerWrapped(receiver, filter, null, null, -1);
    }

    public Intent registerReceiver(BroadcastReceiver receiver,
                                   IntentFilter filter, int flags) {
        return registerWrapped(receiver, filter, null, null, flags);
    }

    public Intent registerReceiver(BroadcastReceiver receiver,
                                   IntentFilter filter,
                                   String broadcastPermission,
                                   Handler scheduler) {
        return registerWrapped(receiver, filter,
                broadcastPermission, scheduler, -1);
    }

    public Intent registerReceiver(BroadcastReceiver receiver,
                                   IntentFilter filter,
                                   String broadcastPermission,
                                   Handler scheduler, int flags) {
        return registerWrapped(receiver, filter,
                broadcastPermission, scheduler, flags);
    }

    public void unregisterReceiver(BroadcastReceiver receiver) {
        synchronized (ctx.shared.localReceivers) {
            for (int i = ctx.shared.localReceivers.size() - 1;
                    i >= 0; i--) {
                if (ctx.shared.localReceivers.get(i)[0] == receiver) {
                    ctx.shared.localReceivers.remove(i);
                }
            }
        }
        BroadcastReceiver wrapper = null;
        synchronized (ctx.shared.receivers) {
            for (int i = ctx.shared.receivers.size() - 1; i >= 0; i--) {
                if (ctx.shared.receivers.get(i)[0] == receiver) {
                    wrapper = (BroadcastReceiver)
                            ctx.shared.receivers.get(i)[1];
                    ctx.shared.receivers.remove(i);
                    break;
                }
            }
        }
        if (wrapper == null) return;
        try {
            ctx.hostBase().unregisterReceiver(wrapper);
        } catch (Throwable ignored) {}
    }

    /** Stop da sessão: desregistra tudo que o guest registrou. */
    public void unregisterAllReceivers() {
        synchronized (ctx.shared.localReceivers) {
            ctx.shared.localReceivers.clear();
        }
        List<Object[]> copy;
        synchronized (ctx.shared.receivers) {
            copy = new ArrayList<Object[]>(ctx.shared.receivers);
            ctx.shared.receivers.clear();
        }
        for (Object[] pair : copy) {
            try {
                ctx.hostBase().unregisterReceiver(
                        (BroadcastReceiver) pair[1]);
            } catch (Throwable ignored) {}
        }
    }

    // ---------- URI permissions contidas ----------

    public void grantUriPermission(String toPackage, Uri uri,
                                   int modeFlags) {
        ctx.logContained("grantUriPermission", null);
    }

    public void revokeUriPermission(Uri uri, int modeFlags) {
        ctx.logContained("revokeUriPermission", null);
    }

    public void revokeUriPermission(String toPackage, Uri uri,
                                    int modeFlags) {
        ctx.logContained("revokeUriPermission", null);
    }
}
