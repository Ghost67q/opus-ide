package com.opus.engine;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;

import rikka.shizuku.Shizuku;

/**
 * Ponte com o Shizuku só para instalação rápida (silenciosa).
 *
 * Usa a API direta do Rikka (dev.rikka.shizuku:api:13.1.5), que vai
 * dexada dentro do APK da IDE — presença confirmada no build e na
 * tela Configurações > Especiais > Verificar bibliotecas.
 * Se o Shizuku não estiver rodando ou sem permissão, a IDE cai para
 * o instalador nativo do Android (sessão do PackageInstaller).
 */
public final class ShizukuBridge {

    public static final String SHIZUKU_PACKAGE = "moe.shizuku.privileged.api";
    private static final int REQUEST_CODE = 1001;

    public interface PermissionCallback {
        void onResult(boolean granted);
    }

    public interface InstallCallback {
        void onResult(boolean ok, String message);
    }

    private ShizukuBridge() {}

    private static boolean initialized;
    private static volatile boolean binderReceived;
    private static PermissionCallback pendingPermission;

    /**
     * Registra os listeners oficiais do Shizuku (binder recebido/
     * morto e resultado de permissão) uma única vez. Sem isso, pedir
     * permissão antes do binder chegar simplesmente não funcionava.
     */
    public static synchronized void init() {
        if (initialized) return;
        initialized = true;
        try {
            Shizuku.addBinderReceivedListenerSticky(
                    new Shizuku.OnBinderReceivedListener() {
                        @Override public void onBinderReceived() {
                            binderReceived = true;
                        }
                    });
            Shizuku.addBinderDeadListener(
                    new Shizuku.OnBinderDeadListener() {
                        @Override public void onBinderDead() {
                            binderReceived = false;
                        }
                    });
            Shizuku.addRequestPermissionResultListener(
                    new Shizuku.OnRequestPermissionResultListener() {
                        @Override
                        public void onRequestPermissionResult(
                                int requestCode, int grantResult) {
                            PermissionCallback callback = pendingPermission;
                            pendingPermission = null;
                            if (callback != null) {
                                callback.onResult(grantResult
                                        == PackageManager.PERMISSION_GRANTED);
                            }
                        }
                    });
        } catch (Throwable ignored) {}
    }

    public static boolean isInstalled(Context ctx) {
        try {
            ctx.getPackageManager().getPackageInfo(SHIZUKU_PACKAGE, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    /** true quando o serviço do Shizuku está rodando e respondeu ao app. */
    public static boolean isBinderAlive() {
        try {
            return Shizuku.pingBinder();
        } catch (Throwable t) {
            return false;
        }
    }

    public static boolean isBinderReceived() {
        return binderReceived || isBinderAlive();
    }

    public static boolean hasPermission() {
        try {
            return Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) {
            return false;
        }
    }

    public static int uid() {
        try {
            return Shizuku.getUid();
        } catch (Throwable t) {
            return -1;
        }
    }

    public static int apiVersion() {
        try {
            return Shizuku.getVersion();
        } catch (Throwable t) {
            return -1;
        }
    }

    public static String statusText(Context ctx) {
        if (!isInstalled(ctx)) return "Shizuku não instalado";
        if (!isBinderAlive()) return "Shizuku instalado, mas não está rodando";
        if (!hasPermission()) return "Shizuku rodando, sem permissão para a IDE";
        int uid = uid();
        return "Shizuku conectado e autorizado"
                + (uid == 0 ? " (root)" : uid == 2000 ? " (shell)" : " (uid " + uid + ")");
    }

    public static void openShizukuApp(Context ctx) {
        try {
            Intent intent = ctx.getPackageManager()
                    .getLaunchIntentForPackage(SHIZUKU_PACKAGE);
            if (intent != null) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(intent);
            }
        } catch (Throwable ignored) {}
    }

    public static void requestPermission(Activity activity,
                                         final PermissionCallback callback) {
        if (callback == null) return;
        init();
        if (hasPermission()) {
            callback.onResult(true);
            return;
        }
        if (isBinderAlive()) {
            doRequestPermission(callback);
            return;
        }
        // Binder ainda não chegou (Shizuku ligando): espera o
        // listener sticky por até 15s em vez de falhar na hora.
        final Handler handler = new Handler(Looper.getMainLooper());
        final boolean[] finished = new boolean[]{false};
        final Shizuku.OnBinderReceivedListener[] holder =
                new Shizuku.OnBinderReceivedListener[1];
        final Runnable timeout = new Runnable() {
            @Override public void run() {
                synchronized (finished) {
                    if (finished[0]) return;
                    finished[0] = true;
                }
                try {
                    Shizuku.removeBinderReceivedListener(holder[0]);
                } catch (Throwable ignored) {}
                callback.onResult(false);
            }
        };
        Shizuku.OnBinderReceivedListener listener =
                new Shizuku.OnBinderReceivedListener() {
                    @Override public void onBinderReceived() {
                        synchronized (finished) {
                            if (finished[0]) return;
                            finished[0] = true;
                        }
                        handler.removeCallbacks(timeout);
                        try {
                            Shizuku.removeBinderReceivedListener(holder[0]);
                        } catch (Throwable ignored) {}
                        handler.post(new Runnable() {
                            @Override public void run() {
                                if (hasPermission()) callback.onResult(true);
                                else doRequestPermission(callback);
                            }
                        });
                    }
                };
        holder[0] = listener;
        try {
            Shizuku.addBinderReceivedListener(listener);
            handler.postDelayed(timeout, 15000);
            // Se o binder chegou entre a checagem e o registro:
            if (isBinderAlive()) listener.onBinderReceived();
        } catch (Throwable t) {
            handler.removeCallbacks(timeout);
            callback.onResult(false);
        }
    }

    private static void doRequestPermission(final PermissionCallback callback) {
        try {
            if (Shizuku.isPreV11()) {
                callback.onResult(false);
                return;
            }
            final PermissionCallback previous =
                    pendingPermission;
            pendingPermission = previous == null ? callback
                    : new PermissionCallback() {
                        @Override public void onResult(
                                boolean granted) {
                            previous.onResult(granted);
                            callback.onResult(granted);
                        }
                    };
            Shizuku.requestPermission(REQUEST_CODE);
            // Rede de segurança: se o Shizuku não responder em 60s,
            // devolve o estado atual em vez de travar a tela.
            new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
                @Override public void run() {
                    if (pendingPermission != null) {
                        PermissionCallback pending =
                                pendingPermission;
                        pendingPermission = null;
                        pending.onResult(hasPermission());
                    }
                }
            }, 60000);
        } catch (Throwable t) {
            pendingPermission = null;
            callback.onResult(false);
        }
    }

    /**
     * Instala o APK pelo Shizuku (pm install no processo dele).
     * O caminho precisa ser legível pelo shell; o serviço copia para
     * /data/local/tmp antes de instalar.
     */
    public static void installSilently(Context ctx, String apkAbsolutePath,
                                       InstallCallback callback) {
        long size = 0;
        try {
            size = new java.io.File(apkAbsolutePath).length();
        } catch (Throwable ignored) {}
        // APK grande precisa de mais tempo que o fixo antigo;
        // bind travado, ao contrario, falha rapido abaixo.
        long installTimeout = Math.min(900000L,
                120000L + size / (1024L * 1024L) * 1000L);
        transact(ctx, InstallUserService.TRANSACTION_INSTALL,
                new String[]{apkAbsolutePath}, callback,
                installTimeout);
    }

    private static void transact(final Context ctx, final int transaction,
                                 final String[] arguments,
                                 final InstallCallback callback,
                                 final long installTimeoutMs) {
        if (callback == null) return;
        if (!isBinderAlive()) {
            callback.onResult(false, "Shizuku não está rodando");
            return;
        }
        if (!hasPermission()) {
            callback.onResult(false, "Sem permissão do Shizuku");
            return;
        }
        try {
            if (Shizuku.isPreV11()) {
                callback.onResult(false,
                        "Shizuku antigo demais (pre-v11)");
                return;
            }
        } catch (Throwable ignored) {}
        try {
            ComponentName component = new ComponentName(ctx, InstallUserService.class);
            final Shizuku.UserServiceArgs args = new Shizuku.UserServiceArgs(component)
                    .daemon(false)
                    .processNameSuffix("installer")
                    .debuggable(false)
                    .version(4);

            final boolean[] finished = new boolean[]{false};
            final boolean[] connected = new boolean[]{false};
            final Handler handler = new Handler(Looper.getMainLooper());
            final ServiceConnection[] holder = new ServiceConnection[1];

            final Runnable timeout = new Runnable() {
                @Override public void run() {
                    finishOnce(finished, callback, false,
                            "Shizuku demorou demais para responder");
                    unbindQuietly(args, holder[0]);
                }
            };

            ServiceConnection connection = new ServiceConnection() {
                @Override
                public void onServiceConnected(ComponentName name, final IBinder binder) {
                    connected[0] = true;
                    handler.removeCallbacks(timeout);
                    handler.postDelayed(timeout, installTimeoutMs);
                    // A transação (pm install) roda fora da tela:
                    // na thread principal ela congelava e o Android
                    // fechava a IDE por ANR.
                    new Thread(new Runnable() {
                        @Override public void run() {
                            String result;
                            Parcel data = Parcel.obtain();
                            Parcel reply = Parcel.obtain();
                            try {
                                data.writeInterfaceToken(InstallUserService.DESCRIPTOR);
                                for (String argument : arguments) data.writeString(argument);
                                binder.transact(transaction, data, reply, 0);
                                reply.readException();
                                result = reply.readString();
                            } catch (Throwable t) {
                                result = "ERR\n" + t.getMessage();
                            } finally {
                                data.recycle();
                                reply.recycle();
                            }
                            handler.removeCallbacks(timeout);
                            boolean ok = result != null && result.startsWith("OK");
                            String message = result == null
                                    ? "Sem resposta do Shizuku"
                                    : result.replaceFirst("^(OK|ERR)\\n?", "").trim();
                            finishOnce(finished, callback, ok,
                                    message.isEmpty()
                                            ? (ok ? "Concluído pelo Shizuku"
                                                  : "Falha no Shizuku")
                                            : message);
                            unbindQuietly(args, holder[0]);
                        }
                    }, "opus-shizuku").start();
                }

                @Override
                public void onServiceDisconnected(ComponentName name) {
                    // Depois de conectado a transacao pode ainda
                    // responder; quem decide e ela ou o timeout.
                    if (connected[0]) return;
                    handler.removeCallbacks(timeout);
                    finishOnce(finished, callback, false,
                            "Serviço do Shizuku desconectou");
                }

                @Override
                public void onBindingDied(ComponentName name) {
                    handler.removeCallbacks(timeout);
                    finishOnce(finished, callback, false,
                            "Serviço do Shizuku morreu");
                }

                @Override
                public void onNullBinding(ComponentName name) {
                    handler.removeCallbacks(timeout);
                    finishOnce(finished, callback, false,
                            "Shizuku devolveu serviço vazio");
                }
            };
            holder[0] = connection;
            Shizuku.bindUserService(args, connection);
            // Bind em 20s ou falha com fallback: era aqui
            // que ficava "tentando instalar" sem sair do lugar.
            handler.postDelayed(timeout, 20000);
        } catch (Throwable t) {
            callback.onResult(false, "Shizuku: " + t.getMessage());
        }
    }

    private static void finishOnce(boolean[] finished, InstallCallback callback,
                                   boolean ok, String message) {
        synchronized (finished) {
            if (finished[0]) return;
            finished[0] = true;
        }
        try {
            callback.onResult(ok, message);
        } catch (Throwable ignored) {}
    }

    private static void unbindQuietly(Shizuku.UserServiceArgs args,
                                      ServiceConnection connection) {
        if (connection == null) return;
        try {
            Shizuku.unbindUserService(args, connection, true);
        } catch (Throwable ignored) {}
    }
}
