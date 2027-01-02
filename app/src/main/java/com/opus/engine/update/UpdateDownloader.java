package com.opus.engine.update;

import android.content.Context;
import android.content.pm.PackageInfo;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Download do APK da release pra pasta privada da IDE.
 * Arquivo parcial nunca vira instalavel e a pasta inteira
 * e limpa na abertura, no cancelamento e apos instalar.
 */
public final class UpdateDownloader {

    public interface Progress {
        void onProgress(long done, long total);
    }

    private UpdateDownloader() {}

    public static File updateDir(Context ctx) {
        return new File(ctx.getFilesDir(), "updates");
    }

    /** Remove APK baixado esquecido (cancelado, falho, ja instalado). */
    public static void cleanStale(Context ctx) {
        File[] files = updateDir(ctx).listFiles();
        if (files == null) return;
        for (File file : files) {
            if (file.isFile()) file.delete();
        }
    }

    public static File download(Context ctx, UpdateRelease release,
                                Progress progress,
                                AtomicBoolean cancelled)
            throws IOException {
        File dir = updateDir(ctx);
        if (!dir.isDirectory() && !dir.mkdirs()) {
            throw new IOException("updates dir");
        }
        cleanStale(ctx);
        File partial = new File(dir, "update-" + release.version + ".part");
        File target = new File(dir, "update-" + release.version + ".apk");
        HttpURLConnection conn = (HttpURLConnection)
                new URL(release.apkUrl).openConnection();
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(30000);
        conn.setInstanceFollowRedirects(true);
        conn.setRequestProperty("User-Agent", "OpusIDE-UpdateCheck");
        try {
            int code = conn.getResponseCode();
            if (code != 200) throw new IOException("HTTP " + code);
            long total = conn.getContentLengthLong();
            if (total <= 0) total = release.apkSize;
            long done = 0;
            long lastReport = 0;
            try (InputStream in = conn.getInputStream();
                 OutputStream out = new FileOutputStream(partial)) {
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) != -1) {
                    if (cancelled != null && cancelled.get()) {
                        throw new IOException("cancelled");
                    }
                    out.write(buf, 0, n);
                    done += n;
                    if (progress != null
                            && (done - lastReport >= 262144
                            || done == total)) {
                        lastReport = done;
                        progress.onProgress(done, total);
                    }
                }
            }
            if (total > 0 && done != total) {
                throw new IOException("incomplete download");
            }
            if (!partial.renameTo(target)) {
                throw new IOException("rename download");
            }
            return target;
        } catch (IOException | RuntimeException e) {
            partial.delete();
            target.delete();
            throw e instanceof IOException
                    ? (IOException) e : new IOException(e.getMessage());
        } finally {
            conn.disconnect();
        }
    }

    /**
     * Confere que o baixado e a propria IDE, mais nova que a
     * instalada. Qualquer divergencia apaga o arquivo.
     */
    public static boolean verify(Context ctx, File apk,
                                 String installedVersion) {
        try {
            PackageInfo info = ctx.getPackageManager()
                    .getPackageArchiveInfo(apk.getAbsolutePath(), 0);
            boolean ok = info != null
                    && ctx.getPackageName().equals(info.packageName)
                    && UpdateRelease.compareVersions(
                            info.versionName, installedVersion) > 0;
            if (!ok) apk.delete();
            return ok;
        } catch (RuntimeException e) {
            apk.delete();
            return false;
        }
    }
}
