package com.opus.engine.sandbox;

import android.os.Bundle;
import android.os.Message;

import java.util.ArrayList;
import java.util.Collection;

/**
 * Protocolo IPC do preview isolado (Messenger, sem AIDL):
 * a IDE (processo principal) conversa com o processo
 * :preview, onde o guest roda de verdade. Morte por sinal
 * (crash/abort nativo, System.exit, OOM-kill) dentro do
 * guest nao e interceptavel em processo — provado 3/3 sem
 * excecao Java nem shutdown hook — entao quem morre e so
 * o :preview e a IDE detecta pelo binder (linkToDeath /
 * onServiceDisconnected), nunca fecha junto.
 *
 * IDE -> :preview: LAUNCH (config completa no Bundle),
 * STOP, BACK, SIMULATE_CRASH, QUERY_STATUS.
 * :preview -> IDE: LOG, PROGRESS, STARTED, STACK_CHANGED,
 * FINISHED (reason; failed=true quando o launch falhou),
 * CRASH (detail), STATUS.
 *
 * Toda sessao tem token explicito gerado pela IDE: a
 * PreviewActivity so lanca guest com token pendente nao
 * consumido (anti-loop de recriacao/morte relancando o
 * guest sozinho). Token nao e segredo: e trava de sessao
 * dentro do mesmo uid.
 */
public final class PreviewProtocol {

    private PreviewProtocol() {}

    // IDE -> :preview
    public static final int MSG_LAUNCH = 1;
    public static final int MSG_STOP = 2;
    public static final int MSG_BACK = 3;
    public static final int MSG_SIMULATE_CRASH = 4;
    public static final int MSG_QUERY_STATUS = 5;
    /** Inspecao/interacao MCP da tela do guest
     *  (PreviewInspector no :preview): payload JSON em
     *  KEY_PAYLOAD, resposta correlacionada por
     *  KEY_REQUEST_ID. */
    public static final int MSG_INSPECT = 6;
    public static final int MSG_FIND = 7;
    public static final int MSG_ACTION = 8;
    /** IDE -> :preview: trava de internet ao vivo
     *  (KEY_NETWORK), sem reiniciar a sessao. */
    public static final int MSG_SET_NETWORK = 9;

    // :preview -> IDE
    public static final int MSG_LOG = 101;
    public static final int MSG_PROGRESS = 102;
    public static final int MSG_STARTED = 103;
    public static final int MSG_STACK_CHANGED = 104;
    public static final int MSG_FINISHED = 105;
    public static final int MSG_CRASH = 106;
    public static final int MSG_STATUS = 107;
    /** Launch novo falhou na preparacao e a sessao
     *  anterior segue rodando no :preview: nao e fim de
     *  sessao, a IDE nao desbinda nem oferece embutido. */
    public static final int MSG_LAUNCH_FAILED_KEPT = 108;
    public static final int MSG_INSPECT_RESULT = 109;
    public static final int MSG_FIND_RESULT = 110;
    public static final int MSG_ACTION_RESULT = 111;
    /** Toggle Internet mexido no painel de diagnostico
     *  do :preview (KEY_NETWORK + KEY_PROJECT_KEY): a
     *  trava ja valeu ao vivo la; a IDE persiste a
     *  preferencia do projeto. */
    public static final int MSG_NETWORK_CHANGED = 112;
    /** Consentimento de recurso dado no dialog do
     *  :preview (KEY_PROJECT_KEY + KEY_RESOURCES com o
     *  estado): a IDE persiste so os granted, sem
     *  sobrescrever toggle mexido depois do launch. */
    public static final int MSG_RESOURCE_GRANTED = 113;

    // Chaves do Bundle de config (LAUNCH) e dos eventos.
    public static final String KEY_TOKEN = "token";
    public static final String KEY_APK = "apk";
    public static final String KEY_PROJECT_DIR = "projectDir";
    public static final String KEY_PROJECT_KEY = "projectKey";
    public static final String KEY_MANIFEST_FILE = "manifestFile";
    public static final String KEY_PACKAGE_NAME = "packageName";
    public static final String KEY_LABEL = "label";
    public static final String KEY_GRANTED = "grantedPermissions";
    public static final String KEY_NETWORK = "networkAllowed";
    public static final String KEY_CACHE_LIMIT_MB = "cacheLimitMb";
    public static final String KEY_RAM_LIMIT_MB = "ramLimitMb";
    /** Toggles do Ambiente virtual no snapshot isolado
     *  (boolean, padrao true quando ausente). */
    public static final String KEY_SENSORS = "envSensors";
    public static final String KEY_VIBRATION = "envVibration";
    public static final String KEY_SOUND = "envSound";
    public static final String KEY_VOLUME = "envVolumeKeys";
    public static final String KEY_ORIENTATION = "envOrientation";
    public static final String KEY_CLIPBOARD = "envClipboard";
    public static final String KEY_NOTIFICATIONS =
            "envNotifications";
    /** Estado dos recursos (SandboxPermissions
     *  .resourceStateSnapshot): vai no launch e volta
     *  no MSG_RESOURCE_GRANTED. */
    public static final String KEY_RESOURCES =
            "resourceState";
    public static final String KEY_THEME_MODE = "themeMode";
    public static final String KEY_ACCENT = "accent";
    public static final String KEY_ACCENT_TONE_PRIMARY = "accentTonePrimary";
    public static final String KEY_ACCENT_TONE_SECONDARY = "accentToneSecondary";
    public static final String KEY_LANGUAGE = "language";
    public static final String KEY_UI_SCALE = "uiScalePercent";
    public static final String KEY_LINE = "line";
    public static final String KEY_STEP = "step";
    public static final String KEY_FRACTION = "fraction";
    /** Progresso da fase de conexao (abertura da tela),
     *  nao da preparacao do guest: rearma o watchdog da
     *  IDE sem virar sinal de guest vivo. */
    public static final String KEY_CONNECT_STAGE =
            "connectStage";
    public static final String KEY_STACK_SIZE = "stackSize";
    public static final String KEY_TOP_ACTIVITY = "topActivity";
    public static final String KEY_REASON = "reason";
    public static final String KEY_DETAIL = "detail";
    public static final String KEY_FAILED = "failed";
    public static final String KEY_RUNNING = "running";
    public static final String KEY_LAUNCHING = "launching";
    public static final String KEY_FOREGROUND = "foreground";
    public static final String KEY_STARTED_AT = "startedAtMs";
    public static final String KEY_STARTUP_MS = "startupMs";
    public static final String KEY_PID = "pid";
    public static final String KEY_PROCESS = "processName";
    public static final String KEY_REQUEST_ID = "requestId";
    public static final String KEY_PAYLOAD = "payload";
    /** Token da sessao que continua viva apos falha de
     *  preparacao da nova (MSG_LAUNCH_FAILED_KEPT). */
    public static final String KEY_KEPT_TOKEN = "keptToken";

    /** Extra do Intent que traz a PreviewActivity pra frente
     *  ou entrega um launch novo (onNewIntent). */
    public static final String EXTRA_TOKEN =
            "com.opus.ide.preview.TOKEN";
    public static final String EXTRA_BRING_FRONT =
            "com.opus.ide.preview.BRING_FRONT";

    /** Token de sessao novo (UUID). */
    public static String newToken() {
        return java.util.UUID.randomUUID().toString();
    }

    /**
     * Decisao pura do anti-loop (fixture): so vale token
     * nao vazio identico ao pendente. Recriacao da Activity
     * (processo morto e restaurado pelo sistema, rotacao
     * fora de configChanges) chega sem token pendente ou
     * com token ja consumido: nao relanca guest.
     */
    public static boolean tokenMatches(String expected,
                                       String provided) {
        return expected != null && !expected.isEmpty()
                && expected.equals(provided);
    }

    /**
     * Nome da razao de saida do sistema
     * (ApplicationExitInfo.getReason, API 30+), pelos
     * valores oficiais. Puro (fixture): a leitura em si e
     * por reflexao na caixa-preta, sem referenciar a classe
     * nova em aparelho antigo (minSdk 26).
     */
    public static String exitReasonName(int reason) {
        switch (reason) {
            case 0: return "UNKNOWN";
            case 1: return "EXIT_SELF";
            case 2: return "SIGNALED";
            case 3: return "LOW_MEMORY";
            case 4: return "CRASH";
            case 5: return "CRASH_NATIVE";
            case 6: return "ANR";
            case 7: return "INITIALIZATION_FAILURE";
            case 8: return "PERMISSION_CHANGE";
            case 9: return "EXCESSIVE_RESOURCE_USAGE";
            case 10: return "USER_REQUESTED";
            case 11: return "USER_STOPPED";
            case 12: return "DEPENDENCY_DIED";
            case 13: return "OTHER";
            case 14: return "FREEZER";
            case 15: return "PACKAGE_STATE_CHANGE";
            case 16: return "PACKAGE_UPDATED";
            default: return "REASON_" + reason;
        }
    }

    /** Razoes que explicam morte sem FIM (fixture): parada
     *  pedida pelo usuario/sistema depois de um fim limpo
     *  nao vira "processo caiu". */
    public static boolean exitReasonIsDeath(int reason) {
        return reason == 2 || reason == 3 || reason == 4
                || reason == 5 || reason == 6 || reason == 7;
    }

    /**
     * Config completa do launch: tudo que o :preview
     * precisa sem ler SharedPreferences da IDE (que nao
     * sincroniza entre processos). Permissoes+rede vao como
     * snapshot em memoria; toggle mexido com o preview
     * rodando vale no proximo launch.
     */
    public static Bundle launchBundle(String token, String apk,
            String projectDir, String projectKey,
            String manifestFile, String packageName,
            String label, Collection<String> granted,
            boolean networkAllowed, String themeMode,
            String accent, String language, int uiScalePercent,
            int accentTonePrimary, int accentToneSecondary) {
        return launchBundle(token, apk, projectDir, projectKey,
                manifestFile, packageName, label, granted,
                networkAllowed, themeMode, accent, language,
                uiScalePercent, accentTonePrimary,
                accentToneSecondary, 0, 0);
    }

    public static Bundle launchBundle(String token, String apk,
            String projectDir, String projectKey,
            String manifestFile, String packageName,
            String label, Collection<String> granted,
            boolean networkAllowed, String themeMode,
            String accent, String language, int uiScalePercent,
            int accentTonePrimary, int accentToneSecondary,
            int cacheLimitMb, int ramLimitMb) {
        Bundle bundle = new Bundle();
        bundle.putString(KEY_TOKEN, token);
        bundle.putString(KEY_APK, apk);
        bundle.putString(KEY_PROJECT_DIR, projectDir);
        bundle.putString(KEY_PROJECT_KEY, projectKey);
        bundle.putString(KEY_MANIFEST_FILE, manifestFile);
        bundle.putString(KEY_PACKAGE_NAME, packageName);
        bundle.putString(KEY_LABEL, label);
        bundle.putStringArrayList(KEY_GRANTED,
                granted == null ? new ArrayList<String>()
                        : new ArrayList<String>(granted));
        bundle.putBoolean(KEY_NETWORK, networkAllowed);
        bundle.putInt(KEY_CACHE_LIMIT_MB, Math.max(0, cacheLimitMb));
        bundle.putInt(KEY_RAM_LIMIT_MB, Math.max(0, ramLimitMb));
        bundle.putString(KEY_THEME_MODE, themeMode);
        bundle.putString(KEY_ACCENT, accent);
        bundle.putInt(KEY_ACCENT_TONE_PRIMARY, accentTonePrimary);
        bundle.putInt(KEY_ACCENT_TONE_SECONDARY, accentToneSecondary);
        bundle.putString(KEY_LANGUAGE, language);
        bundle.putInt(KEY_UI_SCALE, uiScalePercent);
        return bundle;
    }

    /** Launch completo com toggles do Ambiente virtual. */
    public static Bundle launchBundle(String token, String apk,
            String projectDir, String projectKey,
            String manifestFile, String packageName,
            String label, Collection<String> granted,
            boolean networkAllowed, String themeMode,
            String accent, String language, int uiScalePercent,
            int accentTonePrimary, int accentToneSecondary,
            int cacheLimitMb, int ramLimitMb,
            boolean sensors, boolean vibration,
            boolean sound, boolean volume,
            boolean orientation) {
        Bundle bundle = launchBundle(token, apk, projectDir,
                projectKey, manifestFile, packageName, label,
                granted, networkAllowed, themeMode, accent,
                language, uiScalePercent, accentTonePrimary,
                accentToneSecondary, cacheLimitMb, ramLimitMb);
        bundle.putBoolean(KEY_SENSORS, sensors);
        bundle.putBoolean(KEY_VIBRATION, vibration);
        bundle.putBoolean(KEY_SOUND, sound);
        bundle.putBoolean(KEY_VOLUME, volume);
        bundle.putBoolean(KEY_ORIENTATION, orientation);
        return bundle;
    }

    /** Grava os toggles/limites atuais num Bundle de
     *  launch ja montado (quem lanca nao precisa trocar
     *  a chamada antiga de launchBundle). */
    public static void putEnvironment(Bundle bundle,
            SandboxPermissions permissions) {
        if (bundle == null || permissions == null) return;
        bundle.putInt(KEY_CACHE_LIMIT_MB,
                permissions.cacheLimitMb());
        bundle.putInt(KEY_RAM_LIMIT_MB,
                permissions.ramLimitMb());
        bundle.putBoolean(KEY_SENSORS,
                permissions.sensorsAllowed());
        bundle.putBoolean(KEY_VIBRATION,
                permissions.vibrationAllowed());
        bundle.putBoolean(KEY_SOUND,
                permissions.soundAllowed());
        bundle.putBoolean(KEY_VOLUME,
                permissions.volumeAllowed());
        bundle.putBoolean(KEY_ORIENTATION,
                permissions.orientationAllowed());
        bundle.putBoolean(KEY_CLIPBOARD,
                permissions.clipboardAllowed());
        bundle.putBoolean(KEY_NOTIFICATIONS,
                permissions.notificationsAllowed());
        bundle.putString(KEY_RESOURCES,
                permissions.resourceStateSnapshot());
    }

    /** Snapshot de permissoes/toggles do Bundle de
     *  launch, pro processo :preview (padrao ligado
     *  quando a chave nao veio de launch antigo). */
    public static SandboxPermissions snapshotFrom(
            Bundle config) {
        if (config == null) {
            return new SandboxPermissions(
                    new ArrayList<String>(), false);
        }
        SandboxPermissions permissions =
                new SandboxPermissions(
                        config.getStringArrayList(
                                KEY_GRANTED),
                        config.getBoolean(KEY_NETWORK),
                        config.getInt(KEY_CACHE_LIMIT_MB),
                        config.getInt(KEY_RAM_LIMIT_MB),
                        config.getBoolean(KEY_SENSORS, true),
                        config.getBoolean(KEY_VIBRATION,
                                true),
                        config.getBoolean(KEY_SOUND, true),
                        config.getBoolean(KEY_VOLUME, true),
                        config.getBoolean(KEY_ORIENTATION,
                                true),
                        config.getBoolean(KEY_CLIPBOARD,
                                false),
                        config.getBoolean(KEY_NOTIFICATIONS,
                                false));
        // Estado de recursos do launch manda mais que a
        // migracao do construtor (env notifications/
        // toggle antigo).
        String resources = config.getString(KEY_RESOURCES);
        if (resources != null) {
            permissions.applyResourceStateSnapshot(
                    resources);
        }
        return permissions;
    }

    public static Message message(int what, Bundle data) {
        Message message = Message.obtain(null, what);
        if (data != null) message.setData(data);
        return message;
    }

    public static Bundle lineBundle(String token, String line) {
        Bundle bundle = new Bundle();
        bundle.putString(KEY_TOKEN, token);
        bundle.putString(KEY_LINE, line);
        return bundle;
    }
}
