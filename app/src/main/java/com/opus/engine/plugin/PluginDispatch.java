package com.opus.engine.plugin;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * Entrada do protocolo: linha JSON do plugin, permissao,
 * timeout por metodo e dispatch opus.* (log/ui/plugin/
 * storage/terminal/comandos; servicos no
 * PluginServiceDispatch, resto no PluginHost).
 */
final class PluginDispatch {

    private final PluginProtocol protocol;
    private final PluginProtocol.Session session;

    PluginDispatch(PluginProtocol protocol,
            PluginProtocol.Session session) {
        this.protocol = protocol;
        this.session = session;
    }


    /**
     * Linha vinda do plugin. Nao bloqueia a thread de
     * leitura: chamada roda no protocol.pool com timeout.
     */
    void handleLine(String text) {
        if (text == null) return;
        String trimmed = text.trim();
        if (trimmed.length() == 0) return;
        JSONObject msg;
        try {
            msg = new JSONObject(trimmed);
        } catch (Exception e) {
            session.safeLog(trimmed);
            return;
        }
        if (msg.has("log") && !msg.has("method")) {
            session.safeLog(msg.optString("log", ""));
            return;
        }
        JSONObject invokeResult =
                msg.optJSONObject("invokeResult");
        if (invokeResult != null) {
            session.invoker.completeInvoke(invokeResult);
            return;
        }
        final String method = msg.optString("method", "");
        final boolean hasId = msg.has("id");
        final long requestId = msg.optLong("id", -1);
        JSONObject params = msg.optJSONObject("params");
        final JSONObject callParams = params == null
                ? new JSONObject() : params;
        if (!PluginPermissions.isKnownMethod(method)) {
            if (hasId) {
                session.respondError(requestId,
                        "Método desconhecido: " + method);
            }
            return;
        }
        String permission =
                PluginPermissions.forMethod(method);
        if (permission != null && (protocol.store == null
                || !protocol.store.isGranted(session.pluginId,
                        permission))) {
            if (hasId) {
                session.respondError(requestId,
                        "Permissão negada: " + permission
                        + " (conceda nas configurações "
                        + "do plugin)");
            }
            return;
        }
        protocol.pool.execute(new Runnable() {
            @Override public void run() {
                runCall(method, callParams, hasId,
                        requestId);
            }
        });
    }

    private void runCall(final String method,
            final JSONObject params, boolean hasId,
            long requestId) {
        long timeout = timeoutFor(method, params);
        Future<JSONObject> future = protocol.pool.submit(
                new Callable<JSONObject>() {
                    @Override public JSONObject call()
                            throws Exception {
                        return dispatch(method, params);
                    }
                });
        try {
            JSONObject result = future.get(timeout,
                    TimeUnit.MILLISECONDS);
            if (hasId) {
                session.respondResult(requestId, result == null
                        ? new JSONObject() : result);
            }
        } catch (java.util.concurrent.TimeoutException e) {
            // Nao interrompe o host (build continua);
            // resultado tardio cai no vazio porque
            // ninguem mais le este Future.
            future.cancel(false);
            if (hasId) {
                session.respondError(requestId, "Timeout: "
                        + method + " não respondeu em "
                        + (timeout / 1000) + "s");
            }
        } catch (Exception e) {
            Throwable cause = e;
            if (e instanceof
                    java.util.concurrent
                            .ExecutionException
                    && e.getCause() != null) {
                cause = e.getCause();
            }
            if (hasId) {
                String message = cause.getMessage();
                session.respondError(requestId, message == null
                        || message.length() == 0
                        ? cause.getClass().getSimpleName()
                        : message);
            }
        }
    }

    private long timeoutFor(String method,
            JSONObject params) {
        if ("terminal.execute".equals(method)) {
            long asked = params.optLong("timeoutMs", 30000);
            if (asked <= 0) asked = 30000;
            return Math.min(asked, 120000) + 10000;
        }
        if ("services.call".equals(method)
                || "commands.execute".equals(method)) {
            return PluginProtocol.clampInvoke(params.optLong(
                    "timeoutMs", 0)) + 5000;
        }
        return protocol.methodTimeout(method);
    }

    JSONObject dispatch(String method,
            JSONObject params) throws Exception {
        if ("log".equals(method)) {
            session.safeLog(params.optString("message", ""));
            return new JSONObject();
        }
        if ("ui.setHtml".equals(method)) {
            String html = params.optString("html", "");
            if (html.length() > 4 * 1024 * 1024) {
                throw new Exception("HTML grande demais");
            }
            if (session.listener != null) {
                session.listener.onUiHtml(session.pluginId, html);
            }
            return new JSONObject();
        }
        if ("ui.postMessage".equals(method)) {
            if (session.listener != null) {
                session.listener.onUiMessage(session.pluginId,
                        params.optString("message", ""));
            }
            return new JSONObject();
        }
        if ("plugin.setDescription".equals(method)) {
            if (protocol.store != null) {
                protocol.store.updateMeta(session.pluginId,
                        params.optString("description",
                                null), null);
            }
            return new JSONObject();
        }
        if ("plugin.setIcon".equals(method)) {
            if (protocol.store != null) {
                protocol.store.updateMeta(session.pluginId, null,
                        params.optString("icon", null));
            }
            return new JSONObject();
        }
        if (method.startsWith("storage.")) {
            return dispatchStorage(method, params);
        }
        if ("terminal.execute".equals(method)) {
            if (session.terminal == null) {
                throw new Exception("Terminal não "
                        + "disponivel (Linux não instalado?)");
            }
            JSONObject result =
                    session.terminal.execute(session.pluginId, params);
            return result == null ? new JSONObject()
                    : result;
        }
        if (method.startsWith("commands.")) {
            return dispatchCommands(method, params);
        }
        if (method.startsWith("services.")) {
            return session.serviceDispatch.dispatchServices(method, params);
        }
        if (session.host == null) {
            throw new Exception("Método sem host: "
                    + method);
        }
        JSONObject result = session.host.call(session.pluginId, method,
                params);
        return result == null ? new JSONObject() : result;
    }

    JSONObject dispatchStorage(String method,
            JSONObject params) throws Exception {
        if (protocol.store == null) {
            throw new Exception("Storage indisponível");
        }
        PluginStorage storage = protocol.store.storage(session.pluginId);
        String key = params.optString("key", null);
        if ("storage.get".equals(method)) {
            return storage.get(key);
        }
        if ("storage.set".equals(method)) {
            if (!params.has("value")) {
                throw new Exception(
                        "storage.set sem valor");
            }
            return storage.set(key, params.get("value"));
        }
        if ("storage.remove".equals(method)) {
            return storage.remove(key);
        }
        if ("storage.clear".equals(method)) {
            return storage.clear();
        }
        return storage.keys();
    }

    JSONObject dispatchCommands(String method,
            JSONObject params) throws Exception {
        if ("commands.register".equals(method)) {
            String id = params.optString("id", "").trim();
            String title =
                    params.optString("title", "").trim();
            String category = params.optString(
                    "category", "").trim();
            checkSlug(id, "comando");
            if (title.length() == 0
                    || title.length() > 80) {
                throw new Exception("Comando sem título "
                        + "válido: " + id);
            }
            if (category.length() > 40) {
                throw new Exception("Categoria longa "
                        + "demais: " + id);
            }
            synchronized (protocol.commands) {
                PluginProtocol.CommandEntry existing = protocol.commands.get(id);
                if (existing != null
                        && existing.session != session) {
                    throw new Exception("Comando ja "
                            + "registrado por outro "
                            + "plugin (" + existing.session
                                    .pluginId + "): " + id);
                }
                PluginProtocol.CommandEntry entry = new PluginProtocol.CommandEntry();
                entry.id = id;
                entry.title = title;
                entry.category = category.length() == 0
                        ? null : category;
                entry.session = session;
                protocol.commands.put(id, entry);
            }
            return new JSONObject();
        }
        if ("commands.unregister".equals(method)) {
            String id = params.optString("id", "").trim();
            synchronized (protocol.commands) {
                PluginProtocol.CommandEntry existing = protocol.commands.get(id);
                if (existing != null
                        && existing.session == session) {
                    protocol.commands.remove(id);
                }
            }
            return new JSONObject();
        }
        if ("commands.list".equals(method)) {
            JSONArray array = new JSONArray();
            List<PluginProtocol.Command> list = protocol.listCommands();
            for (int i = 0; i < list.size(); i++) {
                PluginProtocol.Command c = list.get(i);
                JSONObject item = new JSONObject();
                item.put("id", c.id);
                item.put("pluginId", c.pluginId);
                item.put("title", c.title);
                if (c.category != null) {
                    item.put("category", c.category);
                }
                array.put(item);
            }
            JSONObject out = new JSONObject();
            out.put("commands", array);
            return out;
        }
        // protocol.commands.execute
        String id = params.optString("id", "").trim();
        Object args = params.has("args")
                ? params.get("args") : null;
        Object value = protocol.invokeCommand(id, args,
                params.optLong("timeoutMs", 0));
        JSONObject out = new JSONObject();
        out.put("value", value == null
                ? JSONObject.NULL : value);
        return out;
    }


    static void checkSlug(String id, String what)
            throws Exception {
        if (id == null || id.length() == 0
                || id.length() > 128
                || id.contains("..")) {
            throw new Exception("Id de " + what
                    + " inválido: " + id);
        }
        for (int i = 0; i < id.length(); i++) {
            char c = id.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z')
                    || (c >= '0' && c <= '9')
                    || (i > 0 && (c == '.' || c == '_'
                            || c == '-'));
            if (!ok) {
                throw new Exception("Id de " + what
                        + " inválido: " + id);
            }
        }
    }
}
