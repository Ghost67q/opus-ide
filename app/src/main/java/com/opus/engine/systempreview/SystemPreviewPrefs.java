package com.opus.engine.systempreview;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.File;
import java.security.SecureRandom;

/**
 * Modo de preview por projeto: virtual (padrao, como
 * sempre) ou system (APK preview instalado). Separado
 * do ambiente virtual: nenhuma chave dele e tocada.
 */
public final class SystemPreviewPrefs {

    public static final String MODE_VIRTUAL = "virtual";
    public static final String MODE_SYSTEM = "system";

    private SystemPreviewPrefs() {}

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(
                "opus_system_preview", Context.MODE_PRIVATE);
    }

    private static String key(File projectDir) {
        return projectDir == null ? ""
                : projectDir.getAbsolutePath();
    }

    public static String mode(Context ctx, File dir) {
        if (ctx == null) return MODE_VIRTUAL;
        return prefs(ctx).getString(
                key(dir) + ":mode", MODE_VIRTUAL);
    }

    public static boolean isSystem(Context ctx, File dir) {
        return MODE_SYSTEM.equals(mode(ctx, dir));
    }

    public static void setMode(Context ctx, File dir,
                               String mode) {
        if (ctx == null) return;
        prefs(ctx).edit().putString(
                key(dir) + ":mode",
                MODE_SYSTEM.equals(mode)
                        ? MODE_SYSTEM : MODE_VIRTUAL)
                .apply();
    }

    /** Token do canal local, por projeto. */
    public static String token(Context ctx, File dir) {
        SharedPreferences prefs = prefs(ctx);
        String token = prefs.getString(
                key(dir) + ":token", "");
        if (token == null || token.isEmpty()) {
            byte[] bytes = new byte[24];
            new SecureRandom().nextBytes(bytes);
            StringBuilder sb = new StringBuilder();
            for (byte b : bytes) {
                sb.append(String.format("%02x", b & 0xff));
            }
            token = sb.toString();
            prefs.edit().putString(
                    key(dir) + ":token", token).apply();
        }
        return token;
    }

    public static String manifestHash(Context ctx,
                                      File dir) {
        return prefs(ctx).getString(
                key(dir) + ":manifestHash", "");
    }

    public static void setManifestHash(Context ctx,
                                       File dir,
                                       String hash) {
        prefs(ctx).edit().putString(
                key(dir) + ":manifestHash", hash).apply();
    }

    /** Hash/versao gerados aguardando instalacao. */
    public static String pendingHash(Context ctx,
                                     File dir) {
        return prefs(ctx).getString(
                key(dir) + ":pendingHash", "");
    }

    public static int pendingVersion(Context ctx,
                                     File dir) {
        return prefs(ctx).getInt(
                key(dir) + ":pendingVersion", 0);
    }

    public static void setPending(Context ctx, File dir,
                                  String hash,
                                  int version) {
        prefs(ctx).edit()
                .putString(key(dir) + ":pendingHash",
                        hash)
                .putInt(key(dir) + ":pendingVersion",
                        version)
                .apply();
    }

    public static int nextVersionCode(Context ctx,
                                      File dir) {
        SharedPreferences prefs = prefs(ctx);
        int code = prefs.getInt(
                key(dir) + ":versionCode", 0) + 1;
        prefs.edit().putInt(
                key(dir) + ":versionCode", code).apply();
        return code;
    }
}
