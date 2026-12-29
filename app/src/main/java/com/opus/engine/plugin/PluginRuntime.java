package com.opus.engine.plugin;

import com.opus.engine.linux.LinuxConsole;
import com.opus.engine.linux.LinuxRuntime;
import com.opus.engine.process.ExecEnvironment;
import com.opus.engine.process.ExternalProcess;

import org.json.JSONObject;

import java.io.File;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Motor de plugins: um processo isolado por plugin dentro
 * do guest Linux (proot + QuickJS/qjs instalado via apt),
 * JSON por linha em stdin/stdout. Thread propria por
 * plugin (leitura, stderr, watchdog): plugin travado ou
 * em loop nao derruba a IDE.
 *
 * O projeto NAO e montado no guest: arquivo do projeto so
 * via opus.files.* (host, com permissao). A pasta do
 * proprio plugin e montada no mesmo caminho logico (o
 * main e os imports relativos rodam dela). Excecao:
 * terminal.execute roda comando no guest com o projeto
 * montado como cwd (mesmo caminho do Console Linux),
 * atras da permissao terminal.execute.
 *
 * Permissao e trava da API opus.*, nao sandbox do guest:
 * o JS roda no Linux com os modulos std/os do QuickJS e
 * enxerga o rootfs, a home do guest (/root) e a pasta do
 * proprio plugin. Ver limites em docs/PLUGINS.md.
 *
 * Protocolo (timeout, comandos, servicos, eventos,
 * storage) mora no PluginProtocol; aqui fica processo,
 * ciclo de vida e watchdog.
 */
public final class PluginRuntime {

    public interface Listener {
        void onUiHtml(String pluginId, String html);
        void onUiMessage(String pluginId, String message);
        void onLog(String pluginId, String line);
        /** Uso pesado sustentado (uma vez por execucao). */
        void onHeavyUse(String pluginId, long cpuMs);
        /**
         * Processo terminou sozinho ou foi morto pelo
         * watchdog. stop() intencional nao chama.
         */
        void onExit(String pluginId, int code, String error);
    }

    /** Mudanca de estado (starting/running/stopping/...). */
    public interface StateListener {
        void onState(String pluginId, String state);
    }

    /** Pacote Debian do motor JS. */
    public static final String ENGINE_PACKAGE = "quickjs";
    public static final String ENGINE_BINARY = "/usr/bin/qjs";

    /** Teto de uma linha do protocolo (UI HTML cabe). */
    public static final int MAX_LINE_BYTES = 4 * 1024 * 1024;
    /** RSS da arvore: avisa / mata. */
    public static final long RSS_WARN_BYTES = 256L * 1024 * 1024;
    public static final long RSS_KILL_BYTES = 512L * 1024 * 1024;
    /** CPU sustentada: avisa / mata (fatia de 1 nucleo). */
    public static final long CPU_WARN_WINDOW_MS = 5000;
    public static final double CPU_WARN_RATE = 0.80;
    public static final double CPU_KILL_RATE = 0.90;
    public static final long CPU_KILL_SUSTAINED_MS = 20000;
    public static final long CPU_TOTAL_KILL_MS = 600000;
    /** Prazo padrao pro plugin limpar no dispose. */
    public static final long DEFAULT_DISPOSE_GRACE_MS = 1500;

    static final Charset UTF8 = Charset.forName("UTF-8");
    private static final String BOOTSTRAP_GUEST =
            LinuxRuntime.GUEST_HOME + "/.opus-plugin-bootstrap.js";

    final LinuxConsole linux;
    final PluginStore store;
    final PluginProtocol protocol;
    final Map<String, PluginRunning> running =
            new LinkedHashMap<String, PluginRunning>();
    final Map<String, String> lastState =
            new LinkedHashMap<String, String>();
    private volatile StateListener stateListener;
    final PluginEngine engine;
    volatile long disposeGraceMs =
            DEFAULT_DISPOSE_GRACE_MS;

    public PluginRuntime(LinuxConsole linux, PluginStore store) {
        this.linux = linux;
        this.store = store;
        this.protocol = new PluginProtocol(store);
        this.engine = new PluginEngine(this);
    }

    public PluginProtocol protocol() {
        return protocol;
    }

    public void setStateListener(StateListener listener) {
        this.stateListener = listener;
    }

    /** Prazo de limpeza no stop (plugin.dispose). */
    public void setDisposeGraceMs(long graceMs) {
        if (graceMs >= 0) this.disposeGraceMs = graceMs;
    }

    /** Timeout de chamada opus.* por metodo (ms). */
    public void setMethodTimeout(String method, long timeoutMs) {
        protocol.setMethodTimeout(method, timeoutMs);
    }


    /** So checa presenca: Linux pronto + qjs no rootfs. */
    public boolean engineReady() {
        return engine.engineReady();
    }

    /**
     * Instala o motor JS via apt se faltar. Bloqueante
     * (rede): chamar de thread de fundo, nunca da UI.
     */
    public boolean ensureEngine() throws Exception {
        return engine.ensureEngine();
    }

    /**
     * Sobe o plugin. Ja rodando = reinicia. Bloqueado,
     * incompativel (engines.opus), conteudo alterado
     * (integridade), sem Linux ou sem motor JS = Exception
     * curta, nada sobe. projectDir nao e montado no guest
     * pro processo do plugin (so contexto pro host e cwd
     * do terminal.execute); pode ser null.
     */
    public void start(PluginInfo info, File projectDir,
            PluginHost host, Listener listener)
            throws Exception {
        if (info == null || info.manifest == null
                || info.dir == null) {
            throw new Exception("Plugin inválido");
        }
        if (host == null || listener == null) {
            throw new Exception("Plugin sem host/listener");
        }
        String id = info.manifest.id;
        // Estado fresco: bloqueio vale na hora do start.
        PluginInfo fresh = store != null ? store.get(id) : info;
        if (fresh != null && fresh.blocked) {
            setState(id, PluginInfo.STATE_BLOCKED);
            throw new Exception("Plugin bloqueado: "
                    + info.manifest.name);
        }
        if (store != null) {
            PluginManifest manifest = fresh != null
                    ? fresh.manifest : info.manifest;
            store.checkCompatible(manifest);
            // Hash divergiu = nao inicia (erro nomeado).
            // Legado sem hash grava o atual aqui.
            store.verifyIntegrity(id);
        }
        if (linux == null || !linux.runtime().isReady()) {
            throw new Exception("Linux não instalado");
        }
        if (!engineReady()) {
            throw new Exception("Motor JS não instalado");
        }
        File mainFile = PluginPaths.canonicalInside(
                info.dir, info.manifest.main);
        if (mainFile == null || !mainFile.isFile()) {
            throw new Exception("Arquivo main não existe: "
                    + info.manifest.main);
        }
        setState(id, PluginInfo.STATE_STARTING);
        try {
            stop(id);
            engine.writeBootstrap();
            List<String> argv = new ArrayList<String>();
            argv.add(ENGINE_BINARY);
            argv.add(BOOTSTRAP_GUEST);
            argv.add(new File(info.dir,
                    info.manifest.main).getAbsolutePath());
            argv.add(id);
            // buildCommand monta o "projeto" no mesmo
            // caminho: aqui o montado e a pasta do plugin.
            List<String> command = linux.runtime().buildCommand(
                    info.dir, info.dir.getAbsolutePath(), argv);
            // Guest isolado: ambiente limpo (create) so com
            // o env guest, nada do host entra. Comando e o
            // proot+qjs ja montado; camada central so lanca.
            // stderr separado (protocolo le stdout puro).
            ExecEnvironment env = ExecEnvironment.create();
            for (Map.Entry<String, String> e
                    : linux.runtime().environment(0, 0)
                            .entrySet()) {
                env.env(e.getKey(), e.getValue());
            }
            Process process;
            try {
                process = ExternalProcess.builder()
                        .program(command.get(0))
                        .args(command.subList(1,
                                command.size()))
                        .environment(env)
                        .redirectErrorStream(false)
                        .start();
            } catch (java.io.IOException e) {
                // Diagnostico generico nomeado no log do
                // plugin; estado crashed segue no catch geral.
                listener.onLog(id, e.getMessage());
                throw e;
            }
            PluginRunning run = new PluginRunning(this, id, info, projectDir,
                    host, listener, process);
            synchronized (running) {
                running.put(id, run);
            }
            run.begin();
            setState(id, PluginInfo.STATE_RUNNING);
            JSONObject data = new JSONObject();
            data.put("id", id);
            data.put("version", info.manifest.version == null
                    ? "" : info.manifest.version);
            run.session.sendEvent(PluginEvents.PLUGIN_START,
                    data);
        } catch (Exception e) {
            setState(id, PluginInfo.STATE_CRASHED);
            throw e;
        }
    }

    /**
     * Para com graca: plugin.stop + plugin.dispose, prazo
     * de limpeza (disposeGraceMs), depois fecha stdin,
     * destroy e mata a arvore. Nao chama onExit. Nao
     * rodando = nada. Assincrono: nao trava quem chama.
     */
    public void stop(String pluginId) {
        PluginRunning run;
        synchronized (running) {
            run = running.remove(pluginId);
        }
        if (run != null) run.stopIntentional();
    }

    public void stopAll() {
        List<PluginRunning> all;
        synchronized (running) {
            all = new ArrayList<PluginRunning>(running.values());
            running.clear();
        }
        for (int i = 0; i < all.size(); i++) {
            all.get(i).stopIntentional();
        }
    }

    public boolean isRunning(String pluginId) {
        synchronized (running) {
            PluginRunning run = running.get(pluginId);
            return run != null && run.process.isAlive();
        }
    }

    /**
     * Estado atual: processo manda (starting/running/
     * stopping), depois ultimo estado (stopped/crashed),
     * depois o do store (blocked/updating/installed).
     */
    public String state(String pluginId) {
        synchronized (running) {
            PluginRunning run = running.get(pluginId);
            if (run != null && run.process.isAlive()) {
                return run.stopping
                        ? PluginInfo.STATE_STOPPING
                        : PluginInfo.STATE_RUNNING;
            }
        }
        synchronized (lastState) {
            String state = lastState.get(pluginId);
            if (state != null
                    && !PluginInfo.STATE_RUNNING.equals(state)) {
                return state;
            }
        }
        if (store != null) {
            PluginInfo info = store.get(pluginId);
            if (info != null) return info.state;
        }
        return PluginInfo.STATE_STOPPED;
    }

    void setState(String pluginId, String state) {
        synchronized (lastState) {
            lastState.put(pluginId, state);
        }
        StateListener listener = stateListener;
        if (listener != null) {
            try {
                listener.onState(pluginId, state);
            } catch (Exception ignored) {}
        }
    }

    /**
     * Evento host -> plugin (opus.on), com alias antigo,
     * debounce e tetos do PluginProtocol. Nao rodando =
     * nada.
     */
    public void sendEvent(String pluginId, String event,
            JSONObject data) {
        PluginRunning run = current(pluginId);
        if (run == null || event == null) return;
        run.session.sendEvent(event, data);
    }

    /** Evento pra todos os plugins rodando. Retorna quantos. */
    public int broadcastEvent(String event, JSONObject data) {
        List<PluginRunning> all;
        synchronized (running) {
            all = new ArrayList<PluginRunning>(running.values());
        }
        for (int i = 0; i < all.size(); i++) {
            all.get(i).session.sendEvent(event, data);
        }
        return all.size();
    }

    /** Mensagem da UI -> plugin (opus.ui.onMessage). */
    public void sendUiMessage(String pluginId, String message) {
        PluginRunning run = current(pluginId);
        if (run == null) return;
        run.session.sendUiMessage(message);
    }

    /** Comandos registrados por plugins rodando. */
    public List<PluginProtocol.Command> listCommands() {
        return protocol.listCommands();
    }

    /** Servicos registrados por plugins rodando. */
    public List<PluginProtocol.Service> listServices() {
        return protocol.listServices();
    }

    /**
     * Invoca comando de plugin (paleta/menu da UI).
     * Bloqueante ate o callback responder ou timeout:
     * chamar fora da thread de UI.
     */
    public Object invokeCommand(String commandId, Object args,
            long timeoutMs) throws Exception {
        return protocol.invokeCommand(commandId, args,
                timeoutMs);
    }

    /** Eventos descartados por teto de frequencia. */
    public long droppedEvents(String pluginId) {
        PluginRunning run = current(pluginId);
        return run == null ? 0 : run.session.droppedEvents();
    }

    // ---------- interno ----------

    private PluginRunning current(String pluginId) {
        synchronized (running) {
            return running.get(pluginId);
        }
    }

}
