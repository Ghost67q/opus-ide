package com.opus.ide.screens.project;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;

/**
 * Toggles do Ambiente virtual: o que o preview recebe e
 * emite (sensores, volume, som, vibracao, orientacao,
 * area de transferencia, notificacoes), por projeto.
 *
 * Contrato com a engine (trava no guest): mesmo arquivo
 * e prefixo do SandboxPermissions — SharedPreferences
 * "opus_sandbox", chave sandboxKey + ":__env_<nome>".
 * Defaults = comportamento de antes dos toggles:
 * sensores/volume/som/orientacao ligados (ponte real /
 * host livre); vibracao/clipboard/notificacoes desligados
 * (contidos locais, como ja eram). Toggle mexido com o
 * preview rodando vale no proximo launch nos itens da
 * engine (snapshot, igual permissoes/rede/limites);
 * volume/orientacao/som o host aplica ao abrir/retomar.
 *
 * No launch isolado os valores vao no Bundle (env*),
 * porque SharedPreferences nao sincroniza entre
 * processos. MCP sandbox_permissions_get/set acompanha
 * as mesmas chaves no lado da engine.
 */
public final class PreviewEnvironmentPrefs {

    public static final String SENSORS = "sensors";
    public static final String VOLUME_KEYS = "volume_keys";
    public static final String SOUND = "sound";
    public static final String VIBRATION = "vibration";
    public static final String ORIENTATION = "orientation";
    public static final String CLIPBOARD = "clipboard";
    public static final String NOTIFICATIONS =
            "notifications";

    private PreviewEnvironmentPrefs() {}

    /** Padrao de cada toggle (comportamento anterior). */
    public static boolean defaultOf(String name) {
        return SENSORS.equals(name)
                || VOLUME_KEYS.equals(name)
                || SOUND.equals(name)
                || ORIENTATION.equals(name);
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences("opus_sandbox",
                Context.MODE_PRIVATE);
    }

    public static boolean enabled(Context ctx,
                                  String sandboxKey,
                                  String name) {
        if (ctx == null || sandboxKey == null) {
            return defaultOf(name);
        }
        return prefs(ctx).getBoolean(
                sandboxKey + ":__env_" + name,
                defaultOf(name));
    }

    public static void setEnabled(Context ctx,
                                  String sandboxKey,
                                  String name,
                                  boolean value) {
        if (ctx == null || sandboxKey == null) return;
        prefs(ctx).edit().putBoolean(
                sandboxKey + ":__env_" + name, value)
                .apply();
    }

    public static boolean volumeKeys(Context ctx,
                                     String sandboxKey) {
        return enabled(ctx, sandboxKey, VOLUME_KEYS);
    }

    public static boolean sound(Context ctx,
                                String sandboxKey) {
        return enabled(ctx, sandboxKey, SOUND);
    }

    public static boolean orientation(Context ctx,
                                      String sandboxKey) {
        return enabled(ctx, sandboxKey, ORIENTATION);
    }

    /** Snapshot pro launch isolado (chaves env*). */
    public static void putIntoBundle(Bundle bundle,
                                     Context ctx,
                                     String sandboxKey) {
        if (bundle == null) return;
        bundle.putBoolean("envSensors",
                enabled(ctx, sandboxKey, SENSORS));
        bundle.putBoolean("envVolumeKeys",
                enabled(ctx, sandboxKey, VOLUME_KEYS));
        bundle.putBoolean("envSound",
                enabled(ctx, sandboxKey, SOUND));
        bundle.putBoolean("envVibration",
                enabled(ctx, sandboxKey, VIBRATION));
        bundle.putBoolean("envOrientation",
                enabled(ctx, sandboxKey, ORIENTATION));
        bundle.putBoolean("envClipboard",
                enabled(ctx, sandboxKey, CLIPBOARD));
        bundle.putBoolean("envNotifications",
                enabled(ctx, sandboxKey, NOTIFICATIONS));
    }

    public static boolean volumeKeys(Bundle config) {
        return config == null
                || config.getBoolean("envVolumeKeys", true);
    }

    public static boolean sound(Bundle config) {
        return config == null
                || config.getBoolean("envSound", true);
    }

    public static boolean orientation(Bundle config) {
        return config == null
                || config.getBoolean("envOrientation", true);
    }
}
