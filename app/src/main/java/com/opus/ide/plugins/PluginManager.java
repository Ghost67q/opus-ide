package com.opus.ide.plugins;

import android.content.Context;

import com.opus.engine.AndroidLogger;
import com.opus.engine.Models;
import com.opus.engine.linux.LinuxConsole;
import com.opus.engine.plugin.PluginHost;
import com.opus.engine.plugin.PluginInfo;
import com.opus.engine.plugin.PluginRuntime;
import com.opus.engine.plugin.PluginStore;
import com.opus.ide.core.MainActivity;
import com.opus.ide.screens.project.ProjectScreen;

import org.json.JSONObject;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import java.util.Map;
import java.util.Set;

/**
 * Integracao host dos plugins no app: liga o motor
 * (com.opus.engine.plugin) na IDE real — projeto atual,
 * build/preview/logs/config existentes, editor.
 *
 * A UI de plugins fala so com esta fachada:
 * get/store/runtime pra listar/instalar/bloquear,
 * attach/detach ao abrir/fechar projeto (com
 * project.open/close), startEnabled pra subir os
 * plugins do projeto, setUiListener pra receber
 * HTML/mensagens, toggle por projeto, sendUiMessage
 * pra responder a UI do plugin, listCommands/
 * invokeCommandAsync pra paleta/menu e
 * previewStarted/Stopped com dedupe.
 *
 * Permissao por metodo, ui.* e plugin.setDescription/
 * setIcon sao do runtime; o resto das chamadas do
 * plugin chega no PluginHost daqui (PluginHostImpl).
 *
 * Plugins moram em filesDir/plugins (PluginStore).
 * O liga/desliga por projeto mora em
 * <projeto>/.opus/plugins.json (mesma pasta .opus da
 * caixa-preta), padrao desligado: o usuario ativa nas
 * configuracoes de build e so entao a aba aparece.
 */
public final class PluginManager {

    private static PluginManager instance;

    final Context appContext;
    final PluginStore store;
    final PluginRuntime runtime;
    final PluginHost host;

    private final PluginLifecycle lifecycle;
    private final PluginCommands commands;
    private final PluginPreviewTracker previewTracker;
    private final PluginUiBridge uiBridge;
    private final PluginProjectToggle projectToggle;

    /** Comando pra paleta/menu: registrado (rodando) ou
     *  so declarado em contributes.commands (parado:
     *  invocar inicia o plugin antes). */
    public static final class CommandEntry {
        public String id;
        public String title;
        public String category;
        public String pluginId;
        public String pluginName;
        public boolean running;
    }

    /** Resultado de comando invocado pela UI. */
    public interface CommandCallback {
        void onResult(CommandEntry command, Object value);
        void onError(CommandEntry command, String error);
    }

    MainActivity activity;
    Models.ProjectInfo project;
    PluginRuntime.Listener uiListener;
    boolean starting;
    /** Ouvintes de estado por chave (aba/secao): registrar
     *  de novo com a mesma chave substitui, sem acumular. */
    final Map<String, PluginRuntime.StateListener>
            stateListeners =
            new LinkedHashMap<String,
                    PluginRuntime.StateListener>();
    /** Projeto com preview rodando (dedupe start/stop). */
    String previewProjectPath;
    /** Plugins que este manager subiu (broadcast de evento). */
    final Set<String> runningIds =
            new LinkedHashSet<String>();

    private PluginManager(Context ctx) {
        appContext = ctx.getApplicationContext();
        // O store cria filesDir/plugins sozinho. A versao
        // real do app alimenta engines.opus/compatibilidade
        // (nada de numero fixo no codigo).
        store = new PluginStore(appContext.getFilesDir(),
                ideVersion(appContext));
        runtime = new PluginRuntime(
                LinuxConsole.get(appContext), store);
        lifecycle = new PluginLifecycle(this);
        commands = new PluginCommands(this);
        previewTracker = new PluginPreviewTracker(this);
        uiBridge = new PluginUiBridge(this);
        projectToggle = new PluginProjectToggle(this);
        runtime.setStateListener(
                new PluginRuntime.StateListener() {
            @Override public void onState(String pluginId,
                    String state) {
                uiBridge.notifyStateListeners(pluginId, state);
            }
        });
        host = new PluginHostImpl(this);
    }

    public static synchronized PluginManager get(Context ctx) {
        if (instance == null) {
            instance = new PluginManager(ctx);
        }
        return instance;
    }

    public PluginStore store() {
        return store;
    }

    public PluginRuntime runtime() {
        return runtime;
    }

    /** Versao instalada da IDE (PackageManager). */
    static String ideVersion(Context ctx) {
        try {
            String version = ctx.getPackageManager()
                    .getPackageInfo(ctx.getPackageName(), 0)
                    .versionName;
            return version == null ? "" : version;
        } catch (Throwable t) {
            return "";
        }
    }

    /** Estado ao vivo pra UI (chave substitui a anterior). */
    public void setStateListener(String key,
            PluginRuntime.StateListener listener) {
        uiBridge.setStateListener(key, listener);
    }

    /** Estado exibido: runtime manda, store completa. */
    public String stateOf(PluginInfo info) {
        return uiBridge.stateOf(info);
    }

    /** Projeto aberto na IDE (PluginLifecycle.attach). */
    public synchronized void attach(MainActivity activity,
            Models.ProjectInfo project) {
        lifecycle.attach(activity, project);
    }

    /** Fecha o projeto: avisa, para plugins e limpa. */
    public synchronized void detach() {
        lifecycle.detach();
    }

    /** Sobe os plugins nao bloqueados do projeto atual. */
    public synchronized void startEnabled() {
        lifecycle.startEnabled();
    }

    static JSONObject projectData(
            Models.ProjectInfo target) {
        JSONObject data = new JSONObject();
        try {
            data.put("project", target.config == null
                    ? target.folder() : target.config.name);
            data.put("path",
                    target.dir.getAbsolutePath());
        } catch (Throwable ignored) {}
        return data;
    }

    /** Comandos pra paleta (PluginCommands). */
    public List<CommandEntry> listCommands() {
        return commands.listCommands();
    }

    /** Comandos do menu do editor (PluginCommands). */
    public List<CommandEntry> listMenuCommands() {
        return commands.listMenuCommands();
    }

    /** Invoca comando fora da UI (PluginCommands). */
    public void invokeCommandAsync(
            final CommandEntry command,
            final CommandCallback callback) {
        commands.invokeCommandAsync(command, callback);
    }

    /** Preview comecou (dedupe em PluginPreviewTracker). */
    public void previewStarted(
            Models.ProjectInfo target, String mode) {
        previewTracker.previewStarted(target, mode);
    }

    /** Preview parou; sem start marcado, nada emite. */
    public void previewStopped(
            Models.ProjectInfo target, String reason) {
        previewTracker.previewStopped(target, reason);
    }

    /** notifications.show (PluginUiBridge.notifyPlugin). */
    public void notifyPlugin(String pluginId, String title,
            String body) {
        uiBridge.notifyPlugin(pluginId, title, body);
    }

    public synchronized void stopAll() {
        lifecycle.stopAllLocked();
    }

    public synchronized void setUiListener(
            PluginRuntime.Listener listener) {
        uiBridge.setUiListener(listener);
    }

    /** Liga/desliga por projeto (PluginProjectToggle). */
    public synchronized boolean pluginsEnabledForProject() {
        return projectToggle.pluginsEnabledForProject();
    }

    public synchronized void setPluginsEnabledForProject(
            boolean enabled) {
        projectToggle.setPluginsEnabledForProject(enabled);
    }

    public void sendUiMessage(String pluginId,
            String message) {
        uiBridge.sendUiMessage(pluginId, message);
    }

    // ---------- uso interno (host/eventos) ----------

    synchronized MainActivity activity() {
        return activity;
    }

    synchronized Models.ProjectInfo project() {
        return project;
    }

    Context appContext() {
        return appContext;
    }

    /** Tela do projeto atual, ou null fora da IDE. */
    ProjectScreen screen() {
        MainActivity current = activity();
        return current == null ? null
                : current.projectScreen();
    }

    /**
     * Evento oficial pros plugins rodando (broadcast da
     * engine, com alias/debounce/tetos dela). Nome legado
     * nunca sai daqui: quem chama manda o oficial.
     */
    void sendEvent(String name, JSONObject data) {
        try {
            runtime.broadcastEvent(name, data);
        } catch (Throwable ignored) {}
    }

    void logError(Models.ProjectInfo target, String message) {
        try {
            AndroidLogger.append(appContext,
                    target == null ? null : target.dir,
                    "E", "plugins: " + message);
        } catch (Throwable ignored) {}
    }

    static String messageOf(Throwable t) {
        String message = t == null ? null : t.getMessage();
        return message == null || message.trim().isEmpty()
                ? String.valueOf(t) : message;
    }

    /** Sobe um plugin (PluginLifecycle.startOneBlocking). */
    boolean startOneBlocking(PluginInfo info,
            Models.ProjectInfo target) throws Exception {
        return lifecycle.startOneBlocking(info, target);
    }

    /** Para todos; chamador segura o lock do manager. */
    void stopAllLocked() {
        lifecycle.stopAllLocked();
    }

    String pluginName(String pluginId) {
        return commands.pluginName(pluginId);
    }

    PluginRuntime.Listener internalListener() {
        return uiBridge.internalListener;
    }
}
