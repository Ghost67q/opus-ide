package com.opus.engine.mcp;

import android.content.Context;
import android.content.pm.PackageInfo;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Fachada do subsistema MCP nativo da Opus IDE.
 *
 * Arquitetura modular (cada módulo, uma responsabilidade):
 *   McpState         persistência (state.json, history.jsonl)
 *   McpAuth          tokens Bearer por cliente (hash, máscara)
 *   McpPermissions   allow/confirm/block por categoria/cliente/tool
 *   McpClients       sessões e histórico de conexões
 *   McpConfirmations confirmações assíncronas com diálogo nativo
 *   McpTasks         tarefas assíncronas (build, downloads)
 *   McpHistory       histórico persistente / atividade por projeto
 *   McpToolRegistry  registro e schemas das ferramentas
 *   McpTools         despacho para os módulos em tools/
 *   McpProtocol      JSON-RPC do protocolo MCP
 *   McpServer        transporte HTTP em 127.0.0.1 (/mcp, /tools)
 *   McpHost          ponte com a interface da IDE
 *
 * Superfície para a IA (erros de ferramenta/protocolo) em inglês;
 * textos que a interface mostra ao usuário seguem em português.
 */
public final class McpManager {

    public static final String[] CATEGORIES = {
            "projects", "files", "build", "libraries", "execution",
            "console", "browser", "internal"};
    public static final String[] CATEGORY_LABELS = {
            "Projetos", "Arquivos", "Compilação", "Bibliotecas",
            "Execução", "Console Linux", "Navegador", "Ferramentas internas"};
    public static final String ALLOW = "allow";
    public static final String CONFIRM = "confirm";
    public static final String BLOCK = "block";
    public static final int DEFAULT_PORT = 8765;

    private static McpManager instance;

    public static synchronized McpManager get(Context ctx) {
        if (instance == null) {
            instance = new McpManager(ctx.getApplicationContext());
        }
        return instance;
    }

    public final Context ctx;
    public McpHost host;
    public final McpState state;
    public final McpAuth auth;
    public final McpPermissions permissions;
    public final McpClients clients;
    public final McpConfirmations confirmations;
    public final McpTasks tasks;
    public final McpHistory history;
    public final McpProtocol protocol;
    public final McpServer server;
    public final McpTunnel tunnel;
    public final McpCloudflare cloudflare;
    private final List<Runnable> listeners =
            Collections.synchronizedList(new ArrayList<Runnable>());
    private String cachedIdeVersion;
    // Ciclo de vida desejado (nao confundir com enabled
    // persistido: fechar a IDE mantem enabled pra proxima
    // abertura, mas nao e pra watchdog ressuscitar agora).
    private volatile boolean desiredRunning;
    private Thread watchdogThread;

    private McpManager(Context ctx) {
        this.ctx = ctx;
        this.state = new McpState(ctx);
        this.auth = new McpAuth(state);
        this.permissions = new McpPermissions(state);
        this.clients = new McpClients(this, state);
        this.confirmations = new McpConfirmations(this);
        this.tasks = new McpTasks(this);
        this.history = new McpHistory(this, state);
        this.protocol = new McpProtocol(this);
        this.server = new McpServer(this);
        this.tunnel = new McpTunnel(this);
        this.cloudflare = new McpCloudflare(this);
    }

    public void setHost(McpHost host) {
        this.host = host;
    }

    public void addListener(Runnable listener) {
        if (listener != null && !listeners.contains(listener)) {
            listeners.add(listener);
        }
    }

    /** Remove o listener (tela saiu/detach): sem isso a tela
     *  e a Activity dela vazavam no singleton. */
    public void removeListener(Runnable listener) {
        listeners.remove(listener);
    }

    public void notifyChanged() {
        for (Runnable listener : new ArrayList<Runnable>(listeners)) {
            try { listener.run(); } catch (Throwable ignored) {}
        }
    }

    public String currentProjectPath() {
        return host == null || host.currentProjectPath() == null
                ? "" : host.currentProjectPath();
    }

    /** Versão real da IDE instalada (PackageManager), sem duplicar. */
    public String ideVersion() {
        if (cachedIdeVersion != null) return cachedIdeVersion;
        String version = null;
        try {
            PackageInfo info = ctx.getPackageManager()
                    .getPackageInfo(ctx.getPackageName(), 0);
            version = info == null ? null : info.versionName;
        } catch (Throwable ignored) {}
        cachedIdeVersion = version == null || version.trim().isEmpty()
                ? McpProtocol.FALLBACK_SERVER_VERSION : version.trim();
        return cachedIdeVersion;
    }

    private byte[] cachedIconPng;

    /** Ícone PNG 192px do launcher (bytes), servido em /icon.png. */
    public synchronized byte[] ideIconPng() {
        if (cachedIconPng != null) return cachedIconPng;
        try {
            int id = ctx.getResources().getIdentifier("ic_launcher", "drawable", ctx.getPackageName());
            if (id == 0) return null;
            android.graphics.Bitmap bitmap = android.graphics.BitmapFactory.decodeResource(ctx.getResources(), id);
            if (bitmap == null) return null;
            android.graphics.Bitmap small = android.graphics.Bitmap.createScaledBitmap(bitmap, 192, 192, true);
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            small.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out);
            cachedIconPng = out.toByteArray();
        } catch (Throwable ignored) {
            return null;
        }
        return cachedIconPng;
    }

    private String cachedIconDataUri;

    /** Ícone do launcher como PNG 192px em data URI, para os metadados do MCP. */
    public synchronized String ideIconDataUri() {
        if (cachedIconDataUri != null) return cachedIconDataUri;
        try {
            int id = ctx.getResources().getIdentifier("ic_launcher", "drawable", ctx.getPackageName());
            if (id == 0) return null;
            android.graphics.Bitmap bitmap = android.graphics.BitmapFactory.decodeResource(ctx.getResources(), id);
            if (bitmap == null) return null;
            android.graphics.Bitmap small = android.graphics.Bitmap.createScaledBitmap(bitmap, 192, 192, true);
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            small.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out);
            cachedIconDataUri = "data:image/png;base64,"
                    + android.util.Base64.encodeToString(out.toByteArray(), android.util.Base64.NO_WRAP);
        } catch (Throwable ignored) {
            return null;
        }
        return cachedIconDataUri;
    }

    // ---------- servidor / túnel ----------

    public int port() { return state.port(); }

    public void setPort(int port) {
        if (port < 1024 || port > 65535) return;
        state.put("port", port);
        notifyChanged();
    }

    public boolean enabled() { return state.enabled(); }
    /** Saude real do socket/accept, nao so a flag. */
    public boolean isRunning() { return server.isHealthy(); }
    public long uptimeMs() { return server.uptimeMs(); }
    public String lastError() { return server.lastError; }
    /** Porta real do servidor (fallback se a configurada estava
     *  ocupada por outro servidor local); configurada se parado.
     *  Tunel e UI usam esta, nunca a configurada as cegas. */
    public int boundPort() {
        int bound = server.boundPort();
        return bound > 0 ? bound : port();
    }

    public String address() {
        return "http://127.0.0.1:" + boundPort() + "/mcp";
    }
    public String start() {
        desiredRunning = true;
        String result = server.start();
        if (isRunning() && publicEnabled()) publicTunnel().start(boundPort());
        ensureWatchdog();
        return result;
    }

    public String stop() {
        desiredRunning = false;
        stopAllTunnels();
        return server.stop();
    }

    /**
     * Watchdog do ciclo de vida: servidor ou tunel que morrer
     * com a IDE viva volta sozinho, sem reiniciar o app.
     * So age quando o usuario quer o MCP ligado nesta sessao
     * (desiredRunning) e a IDE esta aberta (host presente).
     */
    private synchronized void ensureWatchdog() {
        if (watchdogThread != null && watchdogThread.isAlive()) return;
        watchdogThread = new Thread(new Runnable() {
            @Override public void run() { watchdogLoop(); }
        }, "opus-mcp-watchdog");
        watchdogThread.setDaemon(true);
        watchdogThread.start();
    }

    private void watchdogLoop() {
        while (true) {
            try {
                Thread.sleep(15000);
            } catch (InterruptedException interrupted) {
                return;
            }
            try {
                if (!desiredRunning || host == null) continue;
                if (!server.isHealthy()) {
                    history.log("server",
                            "MCP watchdog: server down, restarting");
                    boolean wasEnabled = enabled();
                    server.restart();
                    if (wasEnabled && !isRunning()) {
                        state.put("enabled", true);
                    }
                    notifyChanged();
                }
                if (isRunning() && publicEnabled()) {
                    // start() e no-op se ja esta saudavel na
                    // mesma porta; se o servidor voltou noutra
                    // porta (fallback) ou o tunel caiu, ele
                    // reaponta/reabre. Sem isso o tunel seguia
                    // encaminhando pra porta velha: timeout.
                    boolean wasHealthy = publicTunnel().healthy();
                    publicTunnel().start(boundPort());
                    if (!wasHealthy) {
                        history.log("server",
                                "MCP watchdog: public tunnel down,"
                                        + " restarting");
                    }
                }
            } catch (Throwable ignored) {
                // Watchdog nunca morre por um ciclo ruim.
            }
        }
    }

    /** Chamada ao voltar pra IDE: confere e revive na hora. */
    public void healthKick() {
        if (!enabled() || host == null) return;
        desiredRunning = true;
        ensureWatchdog();
        if (!isRunning()) {
            start();
        } else if (publicEnabled()) {
            // No-op se saudavel na porta real; reaponta se mudou.
            publicTunnel().start(boundPort());
        }
    }

    /** Derruba os dois provedores (srv.us e Cloudflare). */
    public void stopAllTunnels() {
        tunnel.stopNow();
        cloudflare.stopNow();
    }

    /** Provedor escolhido: "srvus" (padrão) ou "cloudflare". */
    public String publicProvider() {
        return "cloudflare".equals(state.data.optString("publicProvider", "srvus"))
                ? "cloudflare" : "srvus";
    }

    /** Provedor ativo agora. */
    public McpPublicTunnel publicTunnel() {
        if ("cloudflare".equals(publicProvider())) return cloudflare;
        return tunnel;
    }

    /** Troca o provedor. Se o acesso público está ligado, reabre no novo. */
    public String setPublicProvider(String provider) {
        String value = "cloudflare".equals(provider) ? "cloudflare" : "srvus";
        state.put("publicProvider", value);
        stopAllTunnels();
        if (publicEnabled() && isRunning()) {
            publicTunnel().start(boundPort());
        }
        notifyChanged();
        return "cloudflare".equals(value)
                ? "Provedor: Cloudflare." : "Provedor: srv.us.";
    }

    // ---------- acesso público (srv.us) ----------

    public boolean publicEnabled() {
        return state.data.optBoolean("publicEnabled", false);
    }

    /**
     * Liga o servidor se preciso e abre o túnel. Nenhum token é
     * criado ou embutido aqui: a URL com token só nasce quando o
     * usuário escolhe um cliente já criado na tela de ajustes.
     */
    public String startPublic() {
        if (!isRunning()) start();
        if (!isRunning()) {
            return "Não consegui abrir o servidor MCP: " + lastError();
        }
        state.put("publicEnabled", true);
        desiredRunning = true;
        publicTunnel().start(boundPort());
        ensureWatchdog();
        return "Acesso público iniciando.";
    }

    public String stopPublic() {
        state.put("publicEnabled", false);
        stopAllTunnels();
        return "Acesso público desligado.";
    }

    /** Base pública do túnel (sem token); vazia sem túnel no ar. */
    public String publicBaseUrl() {
        return publicTunnel().url();
    }

    /**
     * True quando a URL deste cliente já pode ser montada sem
     * renovar o token (token cru guardado na criação/renovação).
     * Cliente antigo, criado antes disso, só tinha o hash: a tela
     * pede confirmação e renova preservando nome e permissões.
     */
    public boolean publicUrlReady(String tokenId) {
        return auth.isActive(tokenId) && !storedRawToken(tokenId).isEmpty();
    }

    /**
     * URL pública com o token do cliente escolhido no caminho
     * (/mcp/<token>, mesmo caminho que o servidor já autentica
     * igual ao Bearer, com as permissões daquele cliente).
     * Vazia sem túnel, cliente inativo ou token cru desconhecido.
     * O token nunca vai pra log nem histórico: só pra área de
     * transferência, na mão do usuário.
     */
    public String publicUrlForToken(String tokenId) {
        String base = publicBaseUrl();
        if (base.isEmpty() || !auth.isActive(tokenId)) return "";
        String raw = storedRawToken(tokenId);
        if (raw.isEmpty()) return "";
        return base + "/mcp/" + raw;
    }

    /**
     * Renova o token do cliente (nome e permissões intactos) e
     * devolve a URL pública já com o token novo. O token antigo
     * daquele cliente deixa de valer — a tela confirma antes.
     */
    public String renewAndPublicUrl(String tokenId) {
        if (publicBaseUrl().isEmpty() || !auth.isActive(tokenId)) return "";
        String raw = renewToken(tokenId);
        if (raw == null || raw.isEmpty()) return "";
        return publicUrlForToken(tokenId);
    }

    /**
     * Token cru guardado só no state privado do app, fora do
     * objeto do token: tokens()/snapshots e as tools nunca o
     * enxergam. Migra o token público automático antigo
     * (publicToken/publicTokenId) pra cá e apaga as chaves velhas.
     */
    private String storedRawToken(String tokenId) {
        if (tokenId == null || tokenId.isEmpty()) return "";
        synchronized (state) {
            migrateLegacyPublicTokenLocked();
            JSONObject raws = state.data.optJSONObject("tokenRaws");
            return raws == null ? "" : raws.optString(tokenId, "");
        }
    }

    private void storeRawToken(String tokenId, String raw) {
        if (tokenId == null || tokenId.isEmpty()
                || raw == null || raw.isEmpty()) return;
        synchronized (state) {
            migrateLegacyPublicTokenLocked();
            try {
                JSONObject raws = state.data.optJSONObject("tokenRaws");
                if (raws == null) {
                    raws = new JSONObject();
                    state.data.put("tokenRaws", raws);
                }
                raws.put(tokenId, raw);
            } catch (Throwable ignored) {}
            state.save();
        }
    }

    private void forgetRawToken(String tokenId) {
        if (tokenId == null || tokenId.isEmpty()) return;
        synchronized (state) {
            JSONObject raws = state.data.optJSONObject("tokenRaws");
            if (raws != null) raws.remove(tokenId);
            if (tokenId.equals(state.data.optString("publicTokenId", ""))) {
                state.data.remove("publicTokenId");
                state.data.remove("publicToken");
            }
            state.save();
        }
    }

    /** Chamador já segura synchronized(state). */
    private void migrateLegacyPublicTokenLocked() {
        String id = state.data.optString("publicTokenId", "");
        String raw = state.data.optString("publicToken", "");
        if (id.isEmpty() && raw.isEmpty()) return;
        try {
            if (!id.isEmpty() && !raw.isEmpty()) {
                JSONObject raws = state.data.optJSONObject("tokenRaws");
                if (raws == null) {
                    raws = new JSONObject();
                    state.data.put("tokenRaws", raws);
                }
                if (raws.optString(id, "").isEmpty()) raws.put(id, raw);
            }
        } catch (Throwable ignored) {}
        state.data.remove("publicTokenId");
        state.data.remove("publicToken");
        state.save();
    }

    /**
     * Restart que não perde o auto-start: se a porta nova não
     * abrir, o enabled persistido continua como estava (a
     * próxima abertura da IDE tenta de novo) em vez de o
     * stop interno desligar pra sempre.
     */
    public String restart() {
        desiredRunning = true;
        boolean wasEnabled = enabled();
        stopAllTunnels();
        String result = server.restart();
        if (wasEnabled && !isRunning()) {
            state.put("enabled", true);
        }
        if (isRunning() && publicEnabled()) publicTunnel().start(boundPort());
        ensureWatchdog();
        return result;
    }

    /**
     * Fechar a IDE de verdade: para o servidor agora, mas
     * mantém o enabled persistido — quem ligou o MCP quer ele
     * de volta na próxima abertura (auto-start), não desligado
     * calado pelo fechamento.
     */
    public void stopForIdeClose() {
        desiredRunning = false;
        boolean wasEnabled = enabled();
        stopAllTunnels();
        // Fechar a IDE limpa a sessao Cloudflare: proxima
        // abertura gera autenticacao e URL novas.
        cloudflare.clearSession();
        server.stop();
        if (wasEnabled) state.put("enabled", true);
    }


    // ---------- tokens / permissões / clientes ----------

    public JSONObject createToken(String name, JSONObject categoryLevels) {
        JSONObject created = auth.createToken(name, categoryLevels);
        if (created != null) {
            storeRawToken(created.optString("id", ""),
                    created.optString("token", ""));
        }
        notifyChanged();
        return created;
    }

    public String renewToken(String tokenId) {
        String raw = auth.renewToken(tokenId);
        if (raw != null) storeRawToken(tokenId, raw);
        notifyChanged();
        return raw;
    }

    /** Revogar corta tudo: token, sessões e confirmações pendentes. */
    public void revokeToken(String tokenId) {
        forgetRawToken(tokenId);
        auth.revokeToken(tokenId);
        clients.disconnectToken(tokenId);
        confirmations.rejectForToken(tokenId);
        notifyChanged();
    }

    public void setTokenEnabled(String tokenId, boolean enabled) {
        auth.setTokenEnabled(tokenId, enabled);
        if (!enabled) {
            clients.disconnectToken(tokenId);
            confirmations.rejectForToken(tokenId);
        }
        notifyChanged();
    }

    public List<JSONObject> tokens() { return auth.tokens(); }

    public String categoryLevel(String category) {
        return permissions.categoryLevel(category);
    }

    public void setCategoryLevel(String category, String level) {
        permissions.setCategoryLevel(category, level);
        notifyChanged();
    }

    /**
     * Nível de uma categoria só pra este token (cliente).
     * level null/vazio = herda o global/padrão da ferramenta.
     * Precedência na chamada: exceção da tool > token >
     * categoria global > padrão (McpPermissions.levelFor).
     * False = token não existe mais, nada foi gravado.
     */
    public boolean setTokenCategoryLevel(String tokenId,
                                         String category,
                                         String level) {
        synchronized (state) {
            JSONObject token = auth.tokenById(tokenId);
            if (token == null || category == null) return false;
            try {
                JSONObject levels = token.optJSONObject("permissions");
                if (levels == null) {
                    levels = new JSONObject();
                    token.put("permissions", levels);
                }
                if (level == null || level.trim().isEmpty()) {
                    levels.remove(category);
                } else {
                    levels.put(category, McpPermissions.normalize(
                            level, CONFIRM));
                }
                state.save();
            } catch (Throwable t) {
                return false;
            }
        }
        notifyChanged();
        return true;
    }

    public void setToolException(String tool, String level) {
        permissions.setToolException(tool, level);
        notifyChanged();
    }

    public String permissionFor(JSONObject token, McpToolRegistry.Tool tool) {
        return permissions.levelFor(token, tool);
    }

    public List<JSONObject> clients() { return clients.list(); }

    public int clientCount() { return clients.count(); }

    /**
     * Desconecta a sessão do registro. O token segue válido —
     * revogar/desativar é a ação que corta o acesso.
     */
    public boolean disconnectClient(String sessionId) {
        return clients.disconnect(sessionId);
    }

    public JSONArray connections() { return clients.connections(); }

    public List<JSONObject> pendingConfirmations() {
        return confirmations.pendingList();
    }

    public List<JSONObject> history(String projectPath, String client,
                                    int limit) {
        return history.query(projectPath, client, limit);
    }

    public void clearHistory() {
        history.clear();
        notifyChanged();
    }

    // ---------- chamada de ferramenta ----------

    public JSONObject callTool(JSONObject token, String sessionId,
                        String name, JSONObject args) {
        McpToolRegistry.Tool tool = McpToolRegistry.byName(name);
        long started = System.currentTimeMillis();
        if (tool == null) {
            return toolError("Unknown MCP tool: " + name
                    + ". Use tools/list to see the available tools.");
        }
        if (token == null || !auth.isActive(token.optString("id"))) {
            return toolError("Token was revoked or disabled.");
        }
        String client = clients.clientName(sessionId, token);
        // Internal IDE-log approval marker: only a confirmed
        // call may carry it; external calls never forge it.
        if (args != null) {
            args.remove(com.opus.engine.mcp.tools.LogTools
                    .IDE_LOGS_APPROVED);
        }
        // McpPermissions já normaliza; qualquer resíduo inválido
        // cai em confirm (fail-closed), nunca em allow direto.
        String level = McpPermissions.normalize(
                permissionFor(token, tool), CONFIRM);
        if (BLOCK.equals(level)) {
            history.record(token, client, tool, args, "blocked",
                    "Blocked by MCP permissions", started);
            return toolError("Operation blocked by MCP permissions: "
                    + tool.name + " (category " + tool.category + ")");
        }
        if (CONFIRM.equals(level) || tool.alwaysConfirm) {
            // The user approves this call seeing its args
            // (including includeIdeLogs / category=ide) and
            // the IDE-log line in the dialog, so that single
            // approval also releases the IDE log.
            if (args != null && com.opus.engine.mcp.tools
                    .LogTools.wantsIdeLogs(args)) {
                try {
                    args.put(com.opus.engine.mcp.tools.LogTools
                            .IDE_LOGS_APPROVED, true);
                } catch (Throwable ignored) {}
            }
            return confirmations.request(token, client, tool, args);
        }
        return execute(token, client, tool, args, started);
    }

    public JSONObject execute(JSONObject token, String client,
                       McpToolRegistry.Tool tool, JSONObject args,
                       long started) {
        if (host != null) {
            try { host.mcpActivity(client, tool.name, true); }
            catch (Throwable ignored) {}
        }
        try {
            JSONObject payload = McpTools.execute(this, token, client, tool, args);
            // O histórico grava resumo redigido (McpHistory.record).
            history.record(token, client, tool, args, "completed",
                    McpHistory.truncate(
                            McpHistory.redactArgs(payload).toString(), 500),
                    started);
            JSONObject out = new JSONObject();
            out.put("content", new JSONArray().put(new JSONObject()
                    .put("type", "text").put("text", payload.toString())));
            out.put("structuredContent", payload);
            notifyChanged();
            return out;
        } catch (Throwable t) {
            String message = t.getMessage() == null
                    ? t.getClass().getSimpleName() : t.getMessage();
            history.record(token, client, tool, args, "failed", message, started);
            notifyChanged();
            return toolError(message);
        } finally {
            if (host != null) {
                try { host.mcpActivity(client, tool.name, false); }
                catch (Throwable ignored) {}
            }
        }
    }

    public JSONObject toolError(String message) {
        JSONObject out = new JSONObject();
        try {
            out.put("isError", true);
            out.put("content", new JSONArray().put(new JSONObject()
                    .put("type", "text").put("text", message)));
            out.put("structuredContent",
                    new JSONObject().put("error", message));
        } catch (Throwable ignored) {}
        return out;
    }
}
