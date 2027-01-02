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
    /** Estado dos recursos no snapshot (:preview), na
     *  ordem de RESOURCE_IDS: enabled/simulated/granted.
     *  Padroes: ativado, simulado (contido), sem
     *  consentimento. Modo IDE le/escreve as prefs. */
    final boolean[] snapshotResEnabled =
            {true, true, true, true, true};
    final boolean[] snapshotResSimulated =
            {true, true, true, true, true};
    final boolean[] snapshotResGranted = new boolean[5];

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
        // Migracao: permissao de recurso na lista concedida
        // (toggle antigo) = recurso ativado+consentido.
        for (int i = 0; i < RESOURCE_IDS.length; i++) {
            for (String permission
                    : RESOURCE_PERMISSIONS[i]) {
                if (snapshotGranted.contains(permission)) {
                    snapshotResGranted[i] = true;
                }
            }
            syncSnapshotResource(i);
        }
        // Env notifications antigo ligado = real consentido
        // (compat setNotificationsAllowed). O resourceState
        // do launch, aplicado depois, manda mais que isto.
        if (notifications) setNotificationsAllowed(true);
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
        String resource = resourceForPermission(permission);
        if (resource != null) {
            return resourceEnabled(resource)
                    && resourceGranted(resource);
        }
        if (snapshotGranted != null) {
            return snapshotGranted.contains(permission);
        }
        return prefs.getBoolean(prefix + permission, false);
    }

    public void setGranted(String permission, boolean granted) {
        String resource = resourceForPermission(permission);
        if (resource != null) {
            // Compat toggle antigo/MCP: ligar = recurso
            // ativado+consentido; desligar = so revoga o
            // consentimento (enabled/simulated intactos).
            if (granted) setResourceEnabled(resource, true);
            setResourceGranted(resource, granted);
            return;
        }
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

    /** Notificacoes reais fora do ambiente: so com o
     *  recurso notifications ativado, consentido e em
     *  modo real (!simulated). Simulado (padrao) =
     *  contidas locais, nunca postam. */
    public boolean notificationsAllowed() {
        return resourceEnabled("notifications")
                && resourceGranted("notifications")
                && !resourceSimulated("notifications");
    }

    /** Compat toggle antigo: ligado = ativado+
     *  consentido+real; desligado = volta a contido
     *  (simulado), sem mexer enabled/granted. A chave
     *  __env_notifications acompanha pra UI/bundle
     *  antigos; quem manda e o estado do recurso. */
    public void setNotificationsAllowed(boolean allowed) {
        snapshotNotifications = allowed;
        if (allowed) {
            setResourceEnabled("notifications", true);
            setResourceGranted("notifications", true);
            setResourceSimulated("notifications", false);
        } else {
            setResourceSimulated("notifications", true);
        }
        if (snapshotGranted == null) {
            prefs.edit().putBoolean(
                    prefix + "__env_notifications", allowed)
                    .apply();
        }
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
        Set<String> out;
        if (snapshotGranted != null) {
            out = new HashSet<String>(snapshotGranted);
        } else {
            out = new HashSet<String>();
            Map<String, ?> all = prefs.getAll();
            for (Map.Entry<String, ?> entry
                    : all.entrySet()) {
                String key = entry.getKey();
                if (key == null
                        || !key.startsWith(prefix)) {
                    continue;
                }
                String permission = key.substring(
                        prefix.length());
                if (permission.startsWith("__")) continue;
                if (Boolean.TRUE.equals(entry.getValue())) {
                    out.add(permission);
                }
            }
        }
        // Recurso manda pelo estado proprio: toggle antigo
        // guardado nao concede recurso desativado ou sem
        // consentimento; consentido entra inteiro.
        for (String id : RESOURCE_IDS) {
            for (String permission
                    : permissionsForResource(id)) {
                out.remove(permission);
            }
            if (resourceEnabled(id)
                    && resourceGranted(id)) {
                for (String permission
                        : permissionsForResource(id)) {
                    out.add(permission);
                }
            }
        }
        if (networkAllowed()) {
            out.add("android.permission.INTERNET");
        } else {
            out.remove("android.permission.INTERNET");
        }
        return out;
    }

    // ---------- recursos (location/camera/...) ----------
    // Tres eixos independentes por recurso: enabled
    // (recurso existe pro guest; desativado = permissao
    // negada sem dialog), simulated (true = contido/
    // simulado, padrao, inclusive notifications; false =
    // real do aparelho, exige permissao do sistema pra
    // IDE) e granted (consentimento do usuario, dado no
    // dialog do pedido do guest ou na configuracao).
    // Desativar limpa o consentimento. Persistencia IDE:
    // prefs "opus_sandbox", prefixo do projeto, chaves
    // __res_<id>_enabled/_simulated/_granted. Snapshot
    // (:preview): arrays em memoria, mesmos eixos.
    // Migracao: chave nova ausente + toggle antigo da
    // permissao (prefix+permission) ligado = enabled+
    // granted; notifications tambem migra do toggle
    // __env_notifications (ligado = enabled+granted+
    // real). Defaults: enabled=true, simulated=true,
    // granted=false.

    public static final String[] RESOURCE_IDS = {
            "location", "camera", "microphone",
            "bluetooth", "notifications"};

    private static final String[][] RESOURCE_PERMISSIONS = {
            {"android.permission.ACCESS_FINE_LOCATION",
             "android.permission.ACCESS_COARSE_LOCATION"},
            {"android.permission.CAMERA"},
            {"android.permission.RECORD_AUDIO"},
            {"android.permission.BLUETOOTH_CONNECT",
             "android.permission.BLUETOOTH_SCAN",
             "android.permission.BLUETOOTH_ADVERTISE"},
            {"android.permission.POST_NOTIFICATIONS"}};

    /** Recurso dono da permissao, ou null se nao e
     *  permissao de recurso. */
    public static String resourceForPermission(
            String permission) {
        int index = resourceIndexForPermission(permission);
        return index < 0 ? null : RESOURCE_IDS[index];
    }

    /** Permissoes do recurso (copia); id desconhecido
     *  devolve array vazio. */
    public static String[] permissionsForResource(
            String id) {
        int index = resourceIndex(id);
        return index < 0 ? new String[0]
                : RESOURCE_PERMISSIONS[index].clone();
    }

    private static int resourceIndex(String id) {
        if (id == null) return -1;
        for (int i = 0; i < RESOURCE_IDS.length; i++) {
            if (RESOURCE_IDS[i].equals(id)) return i;
        }
        return -1;
    }

    private static int resourceIndexForPermission(
            String permission) {
        if (permission == null) return -1;
        for (int i = 0;
                i < RESOURCE_PERMISSIONS.length; i++) {
            for (String one : RESOURCE_PERMISSIONS[i]) {
                if (one.equals(permission)) return i;
            }
        }
        return -1;
    }

    public boolean resourceEnabled(String id) {
        int index = resourceIndex(id);
        if (index < 0) return false;
        if (snapshotGranted != null) {
            return snapshotResEnabled[index];
        }
        return prefs.getBoolean(
                prefix + "__res_" + id + "_enabled", true);
    }

    /** Desativar limpa o consentimento. */
    public void setResourceEnabled(String id,
                                   boolean enabled) {
        int index = resourceIndex(id);
        if (index < 0) return;
        if (snapshotGranted != null) {
            snapshotResEnabled[index] = enabled;
            if (!enabled) {
                snapshotResGranted[index] = false;
            }
            syncSnapshotResource(index);
            return;
        }
        SharedPreferences.Editor editor = prefs.edit()
                .putBoolean(prefix + "__res_" + id
                        + "_enabled", enabled);
        if (!enabled) {
            editor.putBoolean(prefix + "__res_" + id
                    + "_granted", false);
        }
        editor.apply();
    }

    public boolean resourceSimulated(String id) {
        int index = resourceIndex(id);
        if (index < 0) return true;
        if (snapshotGranted != null) {
            return snapshotResSimulated[index];
        }
        String key = prefix + "__res_" + id + "_simulated";
        if (prefs.contains(key)) {
            return prefs.getBoolean(key, true);
        }
        // Migracao: toggle antigo de notificacoes ligado
        // postava de verdade = modo real.
        if ("notifications".equals(id)
                && prefs.getBoolean(
                        prefix + "__env_notifications",
                        false)) {
            return false;
        }
        return true;
    }

    public void setResourceSimulated(String id,
                                     boolean simulated) {
        int index = resourceIndex(id);
        if (index < 0) return;
        if (snapshotGranted != null) {
            snapshotResSimulated[index] = simulated;
            return;
        }
        prefs.edit().putBoolean(
                prefix + "__res_" + id + "_simulated",
                simulated).apply();
    }

    /** Consentimento do usuario pro recurso. */
    public boolean resourceGranted(String id) {
        int index = resourceIndex(id);
        if (index < 0) return false;
        if (snapshotGranted != null) {
            return snapshotResGranted[index];
        }
        String key = prefix + "__res_" + id + "_granted";
        if (prefs.contains(key)) {
            return prefs.getBoolean(key, false);
        }
        // Migracao: toggle antigo de qualquer permissao
        // do recurso ligado = consentimento ja dado.
        for (String permission
                : RESOURCE_PERMISSIONS[index]) {
            if (prefs.getBoolean(prefix + permission,
                    false)) {
                return true;
            }
        }
        return "notifications".equals(id)
                && prefs.getBoolean(
                        prefix + "__env_notifications",
                        false);
    }

    public void setResourceGranted(String id,
                                   boolean granted) {
        int index = resourceIndex(id);
        if (index < 0) return;
        if (snapshotGranted != null) {
            snapshotResGranted[index] = granted;
            syncSnapshotResource(index);
            return;
        }
        prefs.edit().putBoolean(
                prefix + "__res_" + id + "_granted",
                granted).apply();
    }

    /**
     * Rationale do guest: negacao no preview nunca e
     * permanente. Recurso sem consentimento pode ser
     * pedido de novo (dialog da IDE decide; real pede
     * a permissao da IDE ao sistema, simulado nao pede
     * nada). Retornar false aqui fazia o guest achar
     * "negado pra sempre" e mandar o usuario pra tela
     * de configuracoes do Android — o virtual nunca
     * manda pra configuracoes; quem tem a permissao
     * real e a IDE. Concedido nao precisa rationale.
     */
    public boolean shouldShowRationale(
            String permission) {
        String id = resourceForPermission(permission);
        return id != null
                && !(resourceEnabled(id)
                        && resourceGranted(id));
    }

    /** Snapshot em memoria coerente: permissoes do
     *  recurso no conjunto concedido so com enabled+
     *  granted. */
    private void syncSnapshotResource(int index) {
        boolean granted = snapshotResEnabled[index]
                && snapshotResGranted[index];
        for (String permission
                : RESOURCE_PERMISSIONS[index]) {
            if (granted) {
                snapshotGranted.add(permission);
            } else {
                snapshotGranted.remove(permission);
            }
        }
    }

    /**
     * Estado dos recursos numa linha, pro launch isolado
     * e pro retorno de consentimento do :preview:
     * "location:1,1,0;camera:1,1,0;..." na ordem de
     * RESOURCE_IDS, valores enabled,simulated,granted
     * (1/0). A aplicacao aceita subconjunto (id ausente
     * mantem o estado atual) e ignora id/valor
     * desconhecido.
     */
    public String resourceStateSnapshot() {
        StringBuilder out = new StringBuilder();
        for (String id : RESOURCE_IDS) {
            if (out.length() > 0) out.append(';');
            out.append(id).append(':')
                    .append(resourceEnabled(id) ? '1' : '0')
                    .append(',')
                    .append(resourceSimulated(id)
                            ? '1' : '0')
                    .append(',')
                    .append(resourceGranted(id) ? '1' : '0');
        }
        return out.toString();
    }

    /** Aplica o estado inteiro do snapshot (launch). */
    public void applyResourceStateSnapshot(
            String snapshot) {
        applyResourceSnapshot(snapshot, false);
    }

    /** So os consentimentos (granted=1) de um snapshot,
     *  sem tocar enabled/simulated: o retorno do dialog
     *  no :preview nao sobrescreve toggle mexido na IDE
     *  depois do launch, e recurso desativado na IDE nao
     *  recebe consentimento atrasado. */
    public void applyResourceGrantedSnapshot(
            String snapshot) {
        applyResourceSnapshot(snapshot, true);
    }

    private void applyResourceSnapshot(String snapshot,
                                       boolean grantedOnly) {
        if (snapshot == null || snapshot.isEmpty()) return;
        SharedPreferences.Editor editor = null;
        for (String entry : snapshot.split(";")) {
            int colon = entry.indexOf(':');
            if (colon <= 0) continue;
            String id = entry.substring(0, colon).trim();
            int index = resourceIndex(id);
            if (index < 0) continue;
            String[] values = entry.substring(colon + 1)
                    .split(",");
            if (values.length < 3) continue;
            boolean enabled =
                    "1".equals(values[0].trim());
            boolean simulated =
                    "1".equals(values[1].trim());
            boolean granted =
                    "1".equals(values[2].trim());
            if (grantedOnly) {
                if (granted && resourceEnabled(id)) {
                    setResourceGranted(id, true);
                }
                continue;
            }
            if (snapshotGranted != null) {
                snapshotResEnabled[index] = enabled;
                snapshotResSimulated[index] = simulated;
                snapshotResGranted[index] = granted;
                syncSnapshotResource(index);
            } else {
                if (editor == null) editor = prefs.edit();
                editor.putBoolean(prefix + "__res_" + id
                        + "_enabled", enabled);
                editor.putBoolean(prefix + "__res_" + id
                        + "_simulated", simulated);
                editor.putBoolean(prefix + "__res_" + id
                        + "_granted", granted);
            }
        }
        if (editor != null) editor.apply();
    }
}
