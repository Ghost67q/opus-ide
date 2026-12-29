package com.opus.engine.plugin;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** services.register/unregister/list/get/call. */
final class PluginServiceDispatch {

    private final PluginProtocol protocol;
    private final PluginProtocol.Session session;

    PluginServiceDispatch(PluginProtocol protocol,
            PluginProtocol.Session session) {
        this.protocol = protocol;
        this.session = session;
    }

    JSONObject dispatchServices(String method,
            JSONObject params) throws Exception {
        if ("services.register".equals(method)) {
            String name =
                    params.optString("name", "").trim();
            PluginDispatch.checkSlug(name, "servico");
            List<String> methods =
                    new ArrayList<String>();
            JSONArray array =
                    params.optJSONArray("methods");
            if (array != null) {
                if (array.length() > 50) {
                    throw new Exception("Serviço com "
                            + "metodos demais: " + name);
                }
                for (int i = 0; i < array.length(); i++) {
                    String m = array.optString(i, "")
                            .trim();
                    if (m.length() == 0
                            || m.length() > 64) {
                        throw new Exception("Método de "
                                + "servico inválido: "
                                + name);
                    }
                    if (!methods.contains(m)) {
                        methods.add(m);
                    }
                }
            }
            synchronized (protocol.services) {
                PluginProtocol.ServiceEntry existing = protocol.services.get(name);
                if (existing != null
                        && existing.session != session) {
                    throw new Exception("Serviço já "
                            + "registrado por outro "
                            + "plugin (" + existing.session
                                    .pluginId + "): "
                            + name);
                }
                PluginProtocol.ServiceEntry entry = new PluginProtocol.ServiceEntry();
                entry.name = name;
                entry.methods = methods;
                entry.session = session;
                protocol.services.put(name, entry);
            }
            return new JSONObject();
        }
        if ("services.unregister".equals(method)) {
            String name =
                    params.optString("name", "").trim();
            synchronized (protocol.services) {
                PluginProtocol.ServiceEntry existing = protocol.services.get(name);
                if (existing != null
                        && existing.session == session) {
                    protocol.services.remove(name);
                }
            }
            return new JSONObject();
        }
        if ("services.list".equals(method)) {
            JSONArray array = new JSONArray();
            List<PluginProtocol.Service> list = protocol.listServices();
            for (int i = 0; i < list.size(); i++) {
                array.put(serviceJson(list.get(i)));
            }
            JSONObject out = new JSONObject();
            out.put("services", array);
            return out;
        }
        if ("services.get".equals(method)) {
            String name =
                    params.optString("name", "").trim();
            JSONObject out = new JSONObject();
            PluginProtocol.ServiceEntry entry;
            synchronized (protocol.services) {
                entry = protocol.services.get(name);
            }
            if (entry == null) {
                out.put("service", JSONObject.NULL);
            } else {
                out.put("service",
                        serviceJson(PluginProtocol.toService(entry)));
            }
            return out;
        }
        // protocol.services.call
        String name = params.optString("name", "").trim();
        String serviceMethod =
                params.optString("method", "").trim();
        PluginProtocol.ServiceEntry entry;
        synchronized (protocol.services) {
            entry = protocol.services.get(name);
        }
        if (entry == null) {
            throw new Exception("Serviço não disponível: "
                    + name + " (plugin parado ou sem "
                    + "registrar)");
        }
        if (!entry.methods.isEmpty()
                && !entry.methods.contains(serviceMethod)) {
            throw new Exception("Serviço " + name
                    + " não tem método " + serviceMethod);
        }
        JSONObject invoke = new JSONObject();
        invoke.put("kind", "service");
        invoke.put("name", name);
        invoke.put("method", serviceMethod);
        if (params.has("args")) {
            invoke.put("args", params.get("args"));
        }
        Object value = entry.session.invoke(invoke,
                PluginProtocol.clampInvoke(params.optLong(
                        "timeoutMs", 0)));
        JSONObject out = new JSONObject();
        out.put("value", value == null
                ? JSONObject.NULL : value);
        return out;
    }

    private JSONObject serviceJson(PluginProtocol.Service s)
            throws Exception {
        JSONObject item = new JSONObject();
        item.put("name", s.name);
        item.put("pluginId", s.pluginId);
        item.put("methods", new JSONArray(s.methods));
        return item;
    }

}
