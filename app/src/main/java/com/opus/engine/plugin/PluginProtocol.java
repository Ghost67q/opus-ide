package com.opus.engine.plugin;

import org.json.JSONObject;

import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicLong;


/**
 * Protocolo plugin <-> host, sem processo: o
 * PluginRuntime liga isto ao stdin/stdout do qjs, e a
 * fixture liga a um sink falso na JVM. Uma linha JSON
 * por mensagem:
 *
 *   plugin -> host  {id, method, params}     chamada opus.*
 *   host -> plugin  {id, result} | {id, error}
 *   host -> plugin  {event, data, seq}       opus.on
 *   host -> plugin  {uiMessage}
 *   host -> plugin  {invoke:{kind, callId, ...}}
 *                   comando/servico: executar callback JS
 *   plugin -> host  {invokeResult:{callId, result|error}}
 *   plugin -> host  {log}
 *
 * Chamada opus.* roda fora da thread de leitura com
 * timeout por metodo: host lento vira erro JS claro,
 * resultado tardio e descartado e a proxima chamada
 * funciona (a thread abandonada e daemon de pool).
 */
public final class PluginProtocol {

    /** Escreve uma linha pro processo do plugin. */
    public interface Sink {
        void send(String pluginId, JSONObject message);
    }

    /** Efeitos internos que nao vao pro PluginHost. */
    public interface Listener {
        void onUiHtml(String pluginId, String html);
        void onUiMessage(String pluginId, String message);
        void onLog(String pluginId, String line);
    }

    /** terminal.execute real (guest Linux) ou fake. */
    public interface Terminal {
        JSONObject execute(String pluginId, JSONObject params)
                throws Exception;
    }

    /** Comando registrado por um plugin rodando. */
    public static final class Command {
        public String id;
        public String pluginId;
        public String title;
        public String category;
    }

    /** Servico registrado por um plugin rodando. */
    public static final class Service {
        public String name;
        public String pluginId;
        public List<String> methods =
                new ArrayList<String>();
    }

    public static final long DEFAULT_TIMEOUT_MS = 30000;
    public static final long LONG_TIMEOUT_MS = 600000;
    public static final long DEFAULT_INVOKE_TIMEOUT_MS = 30000;
    public static final long MAX_INVOKE_TIMEOUT_MS = 120000;

    static final Charset UTF8 = Charset.forName("UTF-8");

    final PluginStore store;
    final ExecutorService pool =
            Executors.newCachedThreadPool(daemonFactory(
                    "plugin-protocol"));
    final ScheduledExecutorService scheduler =
            Executors.newSingleThreadScheduledExecutor(
                    daemonFactory("plugin-events"));
    private final Map<String, Long> methodTimeouts =
            new LinkedHashMap<String, Long>();
    final Map<String, CommandEntry> commands =
            new LinkedHashMap<String, CommandEntry>();
    final Map<String, ServiceEntry> services =
            new LinkedHashMap<String, ServiceEntry>();
    final AtomicLong nextCallId = new AtomicLong(1);

    public PluginProtocol(PluginStore store) {
        this.store = store;
        methodTimeouts.put("build.run",
                Long.valueOf(LONG_TIMEOUT_MS));
        methodTimeouts.put("preview.run",
                Long.valueOf(LONG_TIMEOUT_MS));
        methodTimeouts.put("net.fetch", Long.valueOf(60000));
    }

    /** Timeout de um metodo (ms); <=0 volta ao padrao. */
    public synchronized void setMethodTimeout(String method,
            long timeoutMs) {
        if (method == null) return;
        if (timeoutMs <= 0) methodTimeouts.remove(method);
        else methodTimeouts.put(method,
                Long.valueOf(timeoutMs));
    }

    public synchronized long methodTimeout(String method) {
        Long value = methodTimeouts.get(method);
        if (value != null) return value.longValue();
        long fromProperty = longProperty(
                "opus.plugin.timeout." + method, -1);
        if (fromProperty > 0) return fromProperty;
        return longProperty("opus.plugin.timeout.default",
                DEFAULT_TIMEOUT_MS);
    }

    public Session newSession(String pluginId, PluginHost host,
            Listener listener, Sink sink, Terminal terminal) {
        return new Session(pluginId, host, listener, sink,
                terminal);
    }

    /** Comandos de plugins rodando (pra UI/paleta). */
    public List<Command> listCommands() {
        List<Command> out = new ArrayList<Command>();
        synchronized (commands) {
            for (CommandEntry e : commands.values()) {
                Command c = new Command();
                c.id = e.id;
                c.pluginId = e.session.pluginId;
                c.title = e.title;
                c.category = e.category;
                out.add(c);
            }
        }
        return out;
    }

    /** Servicos de plugins rodando (descoberta). */
    public List<Service> listServices() {
        List<Service> out = new ArrayList<Service>();
        synchronized (services) {
            for (ServiceEntry e : services.values()) {
                out.add(toService(e));
            }
        }
        return out;
    }

    /**
     * Invoca comando registrado (UI/paleta). Devolve o
     * retorno do callback JS (qualquer JSON) ou lanca com
     * mensagem clara (desconhecido, plugin parado,
     * timeout, erro do callback).
     */
    public Object invokeCommand(String commandId, Object args,
            long timeoutMs) throws Exception {
        CommandEntry entry;
        synchronized (commands) {
            entry = commands.get(commandId);
        }
        if (entry == null) {
            throw new Exception("Comando não registrado: "
                    + commandId
                    + " (plugin parado ou sem registrar)");
        }
        JSONObject invoke = new JSONObject();
        invoke.put("kind", "command");
        invoke.put("id", commandId);
        if (args != null) invoke.put("args", args);
        return entry.session.invoke(invoke, clampInvoke(
                timeoutMs));
    }

    static Service toService(ServiceEntry e) {
        Service s = new Service();
        s.name = e.name;
        s.pluginId = e.session.pluginId;
        s.methods.addAll(e.methods);
        return s;
    }

    static long clampInvoke(long timeoutMs) {
        if (timeoutMs <= 0) return DEFAULT_INVOKE_TIMEOUT_MS;
        return Math.min(timeoutMs, MAX_INVOKE_TIMEOUT_MS);
    }

    private static ThreadFactory daemonFactory(
            final String prefix) {
        return new ThreadFactory() {
            private int count;
            @Override public Thread newThread(Runnable r) {
                Thread t = new Thread(r,
                        prefix + "-" + (++count));
                t.setDaemon(true);
                return t;
            }
        };
    }

    private static long longProperty(String name,
            long fallback) {
        try {
            String value = System.getProperty(name);
            if (value != null) {
                return Long.parseLong(value.trim());
            }
        } catch (Exception ignored) {}
        return fallback;
    }

    static final class CommandEntry {
        String id;
        String title;
        String category;
        Session session;
    }

    static final class ServiceEntry {
        String name;
        List<String> methods = new ArrayList<String>();
        Session session;
    }

    static final class PendingInvoke {
        Object result;
        String error;
        boolean done;
    }


    /** Um plugin conectado ao protocolo. */
    public final class Session {
        public final String pluginId;
        final PluginHost host;
        final Listener listener;
        final Sink sink;
        final Terminal terminal;
        final Map<Long, PendingInvoke> pendingInvokes =
                new LinkedHashMap<Long, PendingInvoke>();
        final Map<String, JSONObject> debounced =
                new LinkedHashMap<String, JSONObject>();
        final java.util.Set<String> debounceArmed =
                new java.util.HashSet<String>();
        volatile boolean closed;
        long eventSeq;
        long rateWindowStart;
        int rateCount;
        long droppedEvents;
        final PluginDispatch dispatch;
        final PluginServiceDispatch serviceDispatch;
        final PluginSessionInvoke invoker;
        final PluginSessionEvents events;

        Session(String pluginId, PluginHost host,
                Listener listener, Sink sink,
                Terminal terminal) {
            this.pluginId = pluginId;
            this.host = host;
            this.listener = listener;
            this.sink = sink;
            this.terminal = terminal;
            this.dispatch = new PluginDispatch(
                    PluginProtocol.this, this);
            this.serviceDispatch = new PluginServiceDispatch(
                    PluginProtocol.this, this);
            this.invoker = new PluginSessionInvoke(
                    PluginProtocol.this, this);
            this.events = new PluginSessionEvents(
                    PluginProtocol.this, this);
        }

        public boolean isClosed() {
            return closed;
        }

        public long droppedEvents() {
            return droppedEvents;
        }

        /** Linha vinda do plugin (ver PluginDispatch). */
        public void handleLine(String text) {
            dispatch.handleLine(text);
        }

        /**
         * Executa callback no plugin e espera o
         * invokeResult. Timeout/erro viram Exception.
         */
        public Object invoke(JSONObject invoke,
                long timeoutMs) throws Exception {
            return invoker.invoke(invoke, timeoutMs);
        }

        /**
         * Evento com alias antigo, debounce de frequente,
         * teto de payload e de frequencia. Descartado
         * conta em droppedEvents e nao trava quem manda.
         */
        public void sendEvent(String event, JSONObject data) {
            events.sendEvent(event, data);
        }

        public void sendUiMessage(String message) {
            events.sendUiMessage(message);
        }

        /** Tira comandos/servicos do ar (parada comecando). */
        public void unregisterAll() {
            events.unregisterAll();
        }

        /**
         * Sessao encerrada: comandos/servicos fora,
         * invoke pendente falha na hora, evento nao sai.
         */
        public void close() {
            closed = true;
            events.unregisterAll();
            synchronized (debounced) {
                debounced.clear();
                debounceArmed.clear();
            }
            invoker.failAll();
        }

        void respondResult(long requestId,
                JSONObject result) {
            try {
                JSONObject msg = new JSONObject();
                msg.put("id", requestId);
                msg.put("result", result);
                sink.send(pluginId, msg);
            } catch (Exception ignored) {}
        }

        void respondError(long requestId,
                String error) {
            try {
                JSONObject msg = new JSONObject();
                msg.put("id", requestId);
                msg.put("error", error);
                sink.send(pluginId, msg);
            } catch (Exception ignored) {}
        }

        void safeLog(String line) {
            try {
                if (listener != null) {
                    listener.onLog(pluginId, line);
                }
            } catch (Exception ignored) {}
        }
    }
}
