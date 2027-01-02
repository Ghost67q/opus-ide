package com.opus.engine;

import android.app.PendingIntent;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * Instalação de APK pelo caminho oficial do Android:
 * sessão do PackageInstaller (rápida, dentro do app, uma confirmação),
 * com abertura/compartilhamento do arquivo como alternativa.
 */
public final class Installer {

    public static final String ACTION_INSTALL_STATUS = "com.opus.ide.INSTALL_STATUS";

    private Installer() {}

    public static boolean canRequestInstalls(Context ctx) {
        if (Build.VERSION.SDK_INT < 26) return true;
        return ctx.getPackageManager().canRequestPackageInstalls();
    }

    public static void openInstallPermissionSettings(Context ctx) {
        Intent intent;
        if (Build.VERSION.SDK_INT >= 26) {
            intent = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + ctx.getPackageName()));
        } else {
            intent = new Intent(Settings.ACTION_SECURITY_SETTINGS);
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        ctx.startActivity(intent);
    }

    /**
     * Instala usando uma sessão do PackageInstaller.
     * O resultado chega no InstallReceiver.
     */
    public static void installWithSession(Context ctx, File apk) throws IOException {
        if (!apk.isFile()) throw new IOException("APK não encontrado: " + apk.getName());
        PackageInstaller installer = ctx.getPackageManager().getPackageInstaller();
        // Sessao antiga abandonada/incompleta da propria IDE
        // nao pode travar a nova instalacao.
        try {
            for (PackageInstaller.SessionInfo info
                    : installer.getMySessions()) {
                if (!info.isActive()) {
                    try { installer.abandonSession(
                            info.getSessionId()); }
                    catch (Throwable ignored) {}
                }
            }
        } catch (Throwable ignored) {}
        PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(
                PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        try {
            android.content.pm.PackageInfo archive = ctx
                    .getPackageManager().getPackageArchiveInfo(
                            apk.getAbsolutePath(), 0);
            if (archive != null && archive.packageName != null) {
                params.setAppPackageName(archive.packageName);
            }
        } catch (Throwable ignored) {}
        params.setSize(apk.length());
        if (Build.VERSION.SDK_INT >= 31) {
            params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED);
        }
        int sessionId = installer.createSession(params);
        PackageInstaller.Session session = null;
        try {
            session = installer.openSession(sessionId);
            OutputStream out = session.openWrite("app.apk", 0, apk.length());
            InputStream in = new FileInputStream(apk);
            byte[] buf = new byte[65536];
            int n;
            try {
                while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
                session.fsync(out);
            } finally {
                try { in.close(); } catch (Exception ignored) {}
                try { out.close(); } catch (Exception ignored) {}
            }

            Intent statusIntent = new Intent(ctx, InstallReceiver.class);
            statusIntent.setAction(ACTION_INSTALL_STATUS);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 31) flags |= PendingIntent.FLAG_MUTABLE;
            PendingIntent pending = PendingIntent.getBroadcast(ctx, sessionId, statusIntent, flags);
            session.commit(pending.getIntentSender());
        } catch (IOException e) {
            if (session != null) {
                try { session.abandon(); } catch (Exception ignored) {}
            }
            throw e;
        } catch (RuntimeException e) {
            if (session != null) {
                try { session.abandon(); } catch (Exception ignored) {}
            }
            throw new IOException(e.getMessage());
        } finally {
            if (session != null) {
                try { session.close(); } catch (Exception ignored) {}
            }
        }
    }

    /**
     * Melhor caminho disponivel: Shizuku pronto instala
     * silencioso; qualquer falha dele cai pra sessao do
     * Android uma unica vez. Quem chama confirma o pacote
     * instalado (poll), entao sucesso nunca e presumido.
     */
    public static void installBest(final Context ctx,
            final File apk) throws IOException {
        if (!apk.isFile()) {
            throw new IOException("APK não encontrado: "
                    + apk.getName());
        }
        if (ShizukuBridge.isBinderAlive()
                && ShizukuBridge.hasPermission()) {
            ShizukuBridge.installSilently(ctx,
                    apk.getAbsolutePath(),
                    new ShizukuBridge.InstallCallback() {
                        @Override public void onResult(
                                boolean ok, String message) {
                            if (ok) return;
                            try {
                                installWithSession(ctx, apk);
                            } catch (Throwable t) {
                                try { openApk(ctx, apk); }
                                catch (Throwable ignored) {}
                            }
                        }
                    });
            return;
        }
        try {
            installWithSession(ctx, apk);
        } catch (IOException e) {
            openApk(ctx, apk);
        }
    }

    /** Uri content:// para um APK das pastas que a IDE conhece. */
    public static Uri apkUri(Context ctx, File apk) throws IOException {
        File external = android.os.Environment.getExternalStorageDirectory();
        File[][] roots = {
                {ctx.getFilesDir(), null},
                {ctx.getExternalFilesDir(null), null},
                {new File(external, "OpusProjects"), null},
                {new File(external, "Download"), null},
        };
        String[] names = {"internal", "app", "opus", "download"};
        String filePath = apk.getCanonicalPath();
        for (int i = 0; i < roots.length; i++) {
            File base = roots[i][0];
            if (base == null) continue;
            String basePath = base.getCanonicalPath();
            if (!filePath.startsWith(basePath + File.separator)) continue;
            String relative = filePath.substring(basePath.length() + 1);
            Uri.Builder builder = new Uri.Builder()
                    .scheme("content")
                    .authority(ctx.getPackageName() + ".apkprovider")
                    .appendPath(names[i]);
            for (String segment : relative.split(File.separator)) {
                builder.appendPath(segment);
            }
            return builder.build();
        }
        throw new IOException("APK fora das pastas da IDE: " + apk.getAbsolutePath());
    }

    public static void openApk(Context ctx, File apk) throws IOException {
        Uri uri = apkUri(ctx, apk);
        Intent intent = new Intent(Intent.ACTION_VIEW);
        intent.setDataAndType(uri, ApkFileProvider.MIME_APK);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_GRANT_READ_URI_PERMISSION);
        intent.setClipData(ClipData.newRawUri("apk", uri));
        ctx.startActivity(intent);
    }

    public static void shareApk(Context ctx, File apk) throws IOException {
        Uri uri = apkUri(ctx, apk);
        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType(ApkFileProvider.MIME_APK);
        intent.putExtra(Intent.EXTRA_STREAM, uri);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        intent.setClipData(ClipData.newRawUri("apk", uri));
        Intent chooser = Intent.createChooser(intent, "Compartilhar APK");
        chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        ctx.startActivity(chooser);
    }
}
