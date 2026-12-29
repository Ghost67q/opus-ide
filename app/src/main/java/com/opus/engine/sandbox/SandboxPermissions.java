package com.opus.engine.sandbox;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Collection;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Permissões controladas do ambiente: só valem as declaradas no
 * manifest e concedidas aqui pelo usuário, sem tocar nas
 * permissões reais do Android.
 *
 * Dois modos:
 *  - IDE (processo principal): lê/escreve o SharedPreferences
 *    dos toggles, como sempre.
 *  - Snapshot (processo :preview): cópia em memória enviada
 *    pela IDE no launch. SharedPreferences não sincroniza
 *    entre processos — ler o arquivo no :preview mostraria
 *    toggle velho e escrever nele brigaria com a IDE. Toggle
 *    mexido com o preview rodando vale no próximo launch
 *    (declarado no log da IDE; sincronizar ao vivo é etapa 2).
 */
public final class SandboxPermissions {

    final SharedPreferences prefs;
    final String prefix;
    /** Snapshot: null no modo IDE. */
    final Set<String> snapshotGranted;
    boolean snapshotNetwork;
    /** Limites do ambiente (0 = sem limite). Snapshot
     *  carrega os valores do launch isolado. */
    int snapshotCacheLimitMb;
    int snapshotRamLimitMb;
    /** Toggles do Ambiente virtual (padrao ligado =
     *  comportamento atual). Snapshot carrega os do
     *  launch isolado; IDE le/escreve as prefs. */
    boolean snapshotSensors = true;
    boolean snapshotVibration = false;
    boolean snapshotSound = true;
    boolean snapshotVolume = true;
    boolean snapshotOrientation = true;
    boolean snapshotClipboard = false;
    boolean snapshotNotifications = false;

    public SandboxPermissions(Context ctx, String projectKey) {
        prefs = ctx.getSharedPreferences("opus_sandbox", Context.MODE_PRIVATE);
        prefix = projectKey + ":";
        snapshotGranted = null;
    }

    /** Snapshot em memória pro processo :preview. */
    public SandboxPermissions(Collection<String> granted,
                              boolean networkAllowed) {
        this(granted, networkAllowed, 0, 0,
                true, false, true, true, true,
                false, false);
    }

    public SandboxPermissions(Collection<String> granted,
                              boolean networkAllowed,
                              int cacheLimitMb, int ramLimitMb,
                              boolean sensors, boolean vibration,
                              boolean sound, boolean volume,
                              boolean orientation) {
        this(granted, networkAllowed, cacheLimitMb,
                ramLimitMb, sensors, vibration, sound,
                volume, orientation, false, false);
    }

    /** Snapshot completo: toggles do Ambiente virtual na
     *  ordem do contrato (bundle env* do launch isolado). */
    public SandboxPermissions(Collection<String> granted,
                              boolean networkAllowed,
                              int cacheLimitMb, int ramLimitMb,
                              boolean sensors, boolean vibration,
                              boolean sound, boolean volume,
                              boolean orientation,
                              boolean clipboard,
                              boolean notifications) {
        prefs = null;
        prefix = "";
        snapshotGranted = new HashSet<String>();
        if (granted != null) snapshotGranted.addAll(granted);
        snapshotNetwork = networkAllowed;
        snapshotCacheLimitMb = Math.max(0, cacheLimitMb);
        snapshotRamLimitMb = Math.max(0, ramLimitMb);
        snapshotSensors = sensors;
        snapshotVibration = vibration;
        snapshotSound = sound;
        snapshotVolume = volume;
        snapshotOrientation = orientation;
        snapshotClipboard = clipboard;
        snapshotNotifications = notifications;
        // INTERNET tem fonte única (o toggle de rede): o
        // snapshot guarda os dois coerentes.
        if (networkAllowed) {
            snapshotGranted.add("android.permission.INTERNET");
        } else {
            snapshotGranted.remove("android.permission.INTERNET");
        }
    }

    /** Snapshot sem toggles do ambiente: padroes do
     *  contrato (comportamento anterior aos toggles). */
    public SandboxPermissions(Collection<String> granted,
                              boolean networkAllowed,
                              int cacheLimitMb, int ramLimitMb) {
        this(granted, networkAllowed, cacheLimitMb,
                ramLimitMb, true, false, true, true, true,
                false, false);
    }

    public boolean isSnapshot() {
        return snapshotGranted != null;
    }

    /** INTERNET tem uma fonte so: o toggle de rede. A lista
     *  de permissoes e o toggle "Rede" mostravam estados
     *  divergentes (lista ligada, rede desligada) e o
     *  checkPermission respondia por um deles. */
    private static boolean isInternet(String permission) {
        return "android.permission.INTERNET".equals(permission);
    }

    public boolean isGranted(String permission) {
        if (isInternet(permission)) return networkAllowed();
        if (snapshotGranted != null) {
            return snapshotGranted.contains(permission);
        }
        return prefs.getBoolean(prefix + permission, false);
    }

    public void setGranted(String permission, boolean granted) {
        if (snapshotGranted != null) {
            // Só em memória nesta sessão: nada volta pras
            // prefs da IDE por aqui (quem manda é o toggle).
            if (granted) snapshotGranted.add(permission);
            else snapshotGranted.remove(permission);
            if (isInternet(permission)) {
                snapshotNetwork = granted;
            }
            return;
        }
        prefs.edit().putBoolean(prefix + permission, granted).apply();
        if (isInternet(permission)) setNetworkAllowed(granted);
    }

    public boolean networkAllowed() {
        if (snapshotGranted != null) return snapshotNetwork;
        return prefs.getBoolean(prefix + "__network", false);
    }

    public void setNetworkAllowed(boolean allowed) {
        if (snapshotGranted != null) {
            snapshotNetwork = allowed;
            if (allowed) {
                snapshotGranted.add(
                        "android.permission.INTERNET");
            } else {
                snapshotGranted.remove(
                        "android.permission.INTERNET");
            }
            return;
        }
        prefs.edit().putBoolean(prefix + "__network", allowed).apply();
    }

    /** Limite de cache do sandbox em MB (0 = sem limite). */
    public int cacheLimitMb() {
        if (snapshotGranted != null) return snapshotCacheLimitMb;
        return Math.max(0, prefs.getInt(prefix + "__cacheMb", 0));
    }

    public void setCacheLimitMb(int mb) {
        if (snapshotGranted != null) {
            snapshotCacheLimitMb = Math.max(0, mb);
            return;
        }
        prefs.edit().putInt(prefix + "__cacheMb",
                Math.max(0, mb)).apply();
    }

    /** Limite de RAM do ambiente em MB (0 = sem limite).
     *  Heap acima do limite encerra a sessao (watchdog do
     *  runner); nao e teto de heap do processo. */
    public int ramLimitMb() {
        if (snapshotGranted != null) return snapshotRamLimitMb;
        return Math.max(0, prefs.getInt(prefix + "__ramMb", 0));
    }

    public void setRamLimitMb(int mb) {
        if (snapshotGranted != null) {
            snapshotRamLimitMb = Math.max(0, mb);
            return;
        }
        prefs.edit().putInt(prefix + "__ramMb",
                Math.max(0, mb)).apply();
    }

    // ---------- toggles do Ambiente virtual ----------
    // Contrato unico com a UI (PreviewEnvironmentPrefs):
    // chave opus_sandbox = sandboxKey + ":__env_<nome>",
    // nome em sensors, volume_keys, sound, vibration,
    // orientation, clipboard, notifications. Padroes =
    // comportamento anterior: sensores/volume/som/
    // orientacao ligados; vibracao/clipboard/notificacoes
    // desligados (contidos locais). Launch isolado leva
    // os mesmos valores no bundle env* pro snapshot.

    /** Eventos de sensores pro guest. Desligado:
     *  SensorManager contido sem sensores/eventos. */
    public boolean sensorsAllowed() {
        if (snapshotGranted != null) return snapshotSensors;
        return prefs.getBoolean(prefix + "__env_sensors", true);
    }

    public void setSensorsAllowed(boolean allowed) {
        if (snapshotGranted != null) {
            snapshotSensors = allowed;
            return;
        }
        prefs.edit().putBoolean(prefix + "__env_sensors",
                allowed).apply();
    }

    /** Vibracao do guest (Vibrator/VibratorManager).
     *  Desligado: hasVibrator false, vibrate nao age. */
    public boolean vibrationAllowed() {
        if (snapshotGranted != null) return snapshotVibration;
        return prefs.getBoolean(prefix + "__env_vibration", false);
    }

    public void setVibrationAllowed(boolean allowed) {
        if (snapshotGranted != null) {
            snapshotVibration = allowed;
            return;
        }
        prefs.edit().putBoolean(prefix + "__env_vibration",
                allowed).apply();
    }

    /** Som emitido pelo preview. Desligado = mudo no
     *  caminho do AudioManager contido (efeitos, foco,
     *  volume lido 0/mudo); reproducao direta
     *  (MediaPlayer/AudioTrack/nativo/WebView) e limite
     *  de mesmo uid, declarado no log. */
    public boolean soundAllowed() {
        if (snapshotGranted != null) return snapshotSound;
        return prefs.getBoolean(prefix + "__env_sound", true);
    }

    public void setSoundAllowed(boolean allowed) {
        if (snapshotGranted != null) {
            snapshotSound = allowed;
            return;
        }
        prefs.edit().putBoolean(prefix + "__env_sound",
                allowed).apply();
    }

    /** Guest mudar volume do aparelho pelo AudioManager.
     *  Desligado: set/adjust de volume nao agem (leitura
     *  segue real, salvo mudo). */
    public boolean volumeAllowed() {
        if (snapshotGranted != null) return snapshotVolume;
        return prefs.getBoolean(prefix + "__env_volume_keys", true);
    }

    public void setVolumeAllowed(boolean allowed) {
        if (snapshotGranted != null) {
            snapshotVolume = allowed;
            return;
        }
        prefs.edit().putBoolean(prefix + "__env_volume_keys",
                allowed).apply();
    }

    /** Guest pedir orientacao (setRequestedOrientation).
     *  Desligado: pedido ignorado, orientacao pedida
     *  segue UNSPECIFIED como no manifest do preview. */
    public boolean orientationAllowed() {
        if (snapshotGranted != null) {
            return snapshotOrientation;
        }
        return prefs.getBoolean(prefix + "__env_orientation",
                true);
    }

    public void setOrientationAllowed(boolean allowed) {
        if (snapshotGranted != null) {
            snapshotOrientation = allowed;
            return;
        }
        prefs.edit().putBoolean(prefix + "__env_orientation",
                allowed).apply();
    }

    /** Area de transferencia real do aparelho.
     *  Desligado (padrao): clipboard local da sessao.
     *  Ligado: delega ao clipboard real, compartilhado. */
    public boolean clipboardAllowed() {
        if (snapshotGranted != null) return snapshotClipboard;
        return prefs.getBoolean(prefix + "__env_clipboard",
                false);
    }

    public void setClipboardAllowed(boolean allowed) {
        if (snapshotGranted != null) {
            snapshotClipboard = allowed;
            return;
        }
        prefs.edit().putBoolean(prefix + "__env_clipboard",
                allowed).apply();
    }

    /** Notificacoes reais fora do ambiente. Desligado
     *  (padrao): contidas locais, nunca postam. Ligado:
     *  delega ao NotificationManager real (posta como
     *  IDE, mesmo uid). */
    public boolean notificationsAllowed() {
        if (snapshotGranted != null) {
            return snapshotNotifications;
        }
        return prefs.getBoolean(
                prefix + "__env_notifications", false);
    }

    public void setNotificationsAllowed(boolean allowed) {
        if (snapshotGranted != null) {
            snapshotNotifications = allowed;
            return;
        }
        prefs.edit().putBoolean(
                prefix + "__env_notifications",
                allowed).apply();
    }

    public Set<String> grantedOf(java.util.List<String> declared) {
        Set<String> out = new HashSet<String>();
        for (String p : declared) if (isGranted(p)) out.add(p);
        return out;
    }

    /**
     * Todas as concedidas deste projeto, pra montar o
     * snapshot do launch isolado (inclusive permissão que o
     * manifest fonte não lista mais mas o toggle guardou).
     */
    public Set<String> grantedSnapshot() {
        if (snapshotGranted != null) {
            return new HashSet<String>(snapshotGranted);
        }
        Set<String> out = new HashSet<String>();
        Map<String, ?> all = prefs.getAll();
        for (Map.Entry<String, ?> entry : all.entrySet()) {
            String key = entry.getKey();
            if (key == null || !key.startsWith(prefix)) continue;
            String permission = key.substring(prefix.length());
            if (permission.startsWith("__")) continue;
            if (Boolean.TRUE.equals(entry.getValue())) {
                out.add(permission);
            }
        }
        if (networkAllowed()) {
            out.add("android.permission.INTERNET");
        } else {
            out.remove("android.permission.INTERNET");
        }
        return out;
    }
}
