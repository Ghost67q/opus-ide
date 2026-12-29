package com.opus.ide.plugins;

import com.opus.engine.Models;
import com.opus.engine.plugin.PluginEvents;
import com.opus.engine.plugin.PluginInfo;
import com.opus.engine.plugin.PluginProtocol;
import com.opus.ide.core.MainActivity;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Comandos de plugin pra paleta/menu do editor:
 * listagem (rodando + declarado em
 * contributes.commands/menus) e invocacao fora da UI,
 * iniciando o plugin parado antes e esperando o
 * registro do comando.
 */
final class PluginCommands {

    private final PluginManager manager;

    PluginCommands(PluginManager manager) {
        this.manager = manager;
    }

    /**
     * Comandos de plugins rodando + declarados em
     * contributes.commands de instalados nao bloqueados
     * (rodando ganha no id repetido). Sem plugins
     * ativados no projeto, lista vazia: comando nao
     * aparece onde nao pode rodar.
     */
    List<PluginManager.CommandEntry> listCommands() {
        List<PluginManager.CommandEntry> out =
                new ArrayList<PluginManager.CommandEntry>();
        if (!manager.pluginsEnabledForProject()) return out;
        Set<String> seen = new LinkedHashSet<String>();
        try {
            for (PluginProtocol.Command command
                    : manager.runtime.listCommands()) {
                if (command.id == null
                        || !seen.add(command.id)) {
                    continue;
                }
                PluginManager.CommandEntry entry =
                        new PluginManager.CommandEntry();
                entry.id = command.id;
                entry.title = command.title == null
                        || command.title.isEmpty()
                        ? command.id : command.title;
                entry.category = command.category == null
                        ? "" : command.category;
                entry.pluginId = command.pluginId;
                entry.pluginName = pluginName(command.pluginId);
                entry.running = true;
                out.add(entry);
            }
        } catch (Throwable ignored) {}
        try {
            for (PluginInfo info : manager.store.list()) {
                if (info == null || info.blocked
                        || info.manifest == null
                        || info.manifest.commands == null) {
                    continue;
                }
                for (JSONObject declared
                        : info.manifest.commands) {
                    String id = declared.optString(
                            "id", "").trim();
                    if (id.isEmpty() || !seen.add(id)) {
                        continue;
                    }
                    PluginManager.CommandEntry entry =
                        new PluginManager.CommandEntry();
                    entry.id = id;
                    entry.title = declared.optString(
                            "title", id);
                    entry.category = declared.optString(
                            "category", "");
                    entry.pluginId = info.manifest.id;
                    entry.pluginName = info.manifest.name;
                    entry.running = manager.runtime.isRunning(
                            info.manifest.id);
                    out.add(entry);
                }
            }
        } catch (Throwable ignored) {}
        return out;
    }

    /**
     * contributes.menus com command que existe (rodando
     * ou declarado): superficie real e o menu do editor.
     * Menu sem command executavel nao aparece.
     */
    List<PluginManager.CommandEntry> listMenuCommands() {
        List<PluginManager.CommandEntry> out =
                new ArrayList<PluginManager.CommandEntry>();
        List<PluginManager.CommandEntry> commands = listCommands();
        if (commands.isEmpty()) return out;
        Map<String, PluginManager.CommandEntry> byId =
                new LinkedHashMap<String, PluginManager.CommandEntry>();
        for (PluginManager.CommandEntry command : commands) {
            byId.put(command.id, command);
        }
        Set<String> seen = new LinkedHashSet<String>();
        try {
            for (PluginInfo info : manager.store.list()) {
                if (info == null || info.blocked
                        || info.manifest == null
                        || info.manifest.menus == null) {
                    continue;
                }
                for (JSONObject menu : info.manifest.menus) {
                    String commandId = menu.optString(
                            "command", "").trim();
                    PluginManager.CommandEntry command =
                        byId.get(commandId);
                    if (command == null
                            || !seen.add(commandId)) {
                        continue;
                    }
                    String title = menu.optString(
                            "title", "").trim();
                    if (!title.isEmpty()) {
                        PluginManager.CommandEntry copy =
                                new PluginManager.CommandEntry();
                        copy.id = command.id;
                        copy.title = title;
                        copy.category = command.category;
                        copy.pluginId = command.pluginId;
                        copy.pluginName =
                                command.pluginName;
                        copy.running = command.running;
                        out.add(copy);
                    } else {
                        out.add(command);
                    }
                }
            }
        } catch (Throwable ignored) {}
        return out;
    }

    String pluginName(String pluginId) {
        try {
            PluginInfo info = manager.store.get(pluginId);
            if (info != null && info.manifest != null
                    && info.manifest.name != null) {
                return info.manifest.name;
            }
        } catch (Throwable ignored) {}
        return pluginId == null ? "" : pluginId;
    }

    /**
     * Invoca comando fora da UI: plugin parado (so
     * declarado) inicia antes e ganha project.open;
     * espera o registro do comando e chama com timeout.
     * Callback sempre na thread da UI.
     */
    void invokeCommandAsync(
            final PluginManager.CommandEntry command,
            final PluginManager.CommandCallback callback) {
        Thread thread = new Thread(new Runnable() {
            @Override public void run() {
                try {
                    Object value = invokeCommandBlocking(
                            command);
                    postCommandResult(command, value,
                            null, callback);
                } catch (Throwable t) {
                    postCommandResult(command, null,
                            PluginManager.messageOf(t), callback);
                }
            }
        }, "opus-plugin-command");
        thread.setDaemon(true);
        thread.start();
    }

    private Object invokeCommandBlocking(
            PluginManager.CommandEntry command)
            throws Exception {
        Models.ProjectInfo target = manager.project();
        if (target == null) {
            throw new Exception("nenhum projeto aberto");
        }
        if (!manager.pluginsEnabledForProject()) {
            throw new Exception(
                    "plugins desativados neste projeto");
        }
        if (!manager.runtime.isRunning(command.pluginId)) {
            PluginInfo info = manager.store.get(command.pluginId);
            if (info == null) {
                throw new Exception("plugin nao instalado: "
                        + command.pluginId);
            }
            if (info.blocked) {
                throw new Exception("plugin bloqueado: "
                        + pluginName(command.pluginId));
            }
            if (manager.startOneBlocking(info, target)) {
                manager.runtime.sendEvent(command.pluginId,
                        PluginEvents.PROJECT_OPEN,
                        PluginManager.projectData(target));
            }
        }
        // O registro acontece no main do plugin, que roda
        // depois do start: espera curta pelo comando.
        long deadline = System.currentTimeMillis() + 8000;
        boolean registered = false;
        while (System.currentTimeMillis() < deadline) {
            for (PluginProtocol.Command live
                    : manager.runtime.listCommands()) {
                if (command.id.equals(live.id)) {
                    registered = true;
                    break;
                }
            }
            if (registered) break;
            if (!manager.runtime.isRunning(command.pluginId)) break;
            Thread.sleep(100);
        }
        if (!registered) {
            throw new Exception("comando nao registrado "
                    + "pelo plugin: " + command.id);
        }
        return manager.runtime.invokeCommand(command.id, null,
                PluginProtocol.DEFAULT_INVOKE_TIMEOUT_MS);
    }

    private void postCommandResult(
            final PluginManager.CommandEntry command,
            final Object value, final String error,
            final PluginManager.CommandCallback callback) {
        if (callback == null) return;
        MainActivity current = manager.activity();
        Runnable task = new Runnable() {
            @Override public void run() {
                if (error == null) {
                    callback.onResult(command, value);
                } else {
                    callback.onError(command, error);
                }
            }
        };
        if (current != null) {
            current.postUi(task);
        } else {
            task.run();
        }
    }
}
