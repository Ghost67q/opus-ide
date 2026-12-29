package com.opus.ide.plugins;

import com.opus.engine.AndroidLogger;
import com.opus.engine.Models;
import com.opus.engine.plugin.PluginInfo;
import com.opus.engine.plugin.PluginRuntime;
import com.opus.ide.core.MainActivity;

import java.util.ArrayList;
import java.util.List;

/**
 * Ponte com a UI: ouvintes de estado por chave, estado
 * exibido, listener de HTML/mensagens do plugin,
 * notifications.show (notice + log do projeto),
 * sendUiMessage e o listener interno que o runtime
 * recebe (repassa pra UI e registra no log do projeto).
 */
final class PluginUiBridge {

    private final PluginManager manager;

    PluginUiBridge(PluginManager manager) {
        this.manager = manager;
    }

    /** Estado ao vivo pra UI (chave substitui a anterior). */
    void setStateListener(String key,
            PluginRuntime.StateListener listener) {
        synchronized (manager.stateListeners) {
            if (listener == null) {
                manager.stateListeners.remove(key);
            } else {
                manager.stateListeners.put(key, listener);
            }
        }
    }

    void notifyStateListeners(String pluginId,
            String state) {
        List<PluginRuntime.StateListener> listeners;
        synchronized (manager.stateListeners) {
            listeners = new ArrayList<
                    PluginRuntime.StateListener>(
                    manager.stateListeners.values());
        }
        for (PluginRuntime.StateListener listener : listeners) {
            try {
                listener.onState(pluginId, state);
            } catch (Throwable ignored) {}
        }
    }

    /** Estado exibido: runtime manda, store completa. */
    String stateOf(PluginInfo info) {
        if (info == null) return PluginInfo.STATE_STOPPED;
        String id = info.manifest == null
                ? "" : info.manifest.id;
        try {
            return manager.runtime.state(id);
        } catch (Throwable t) {
            return info.state == null
                    ? PluginInfo.STATE_INSTALLED : info.state;
        }
    }

    /**
     * notifications.show: aviso interno da IDE (pill do
     * notice, padrao atual) com o nome do plugin, e linha
     * no log do projeto. Sem activity viva, so o log.
     */
    void notifyPlugin(String pluginId, String title,
            String body) {
        String name = manager.pluginName(pluginId);
        StringBuilder text = new StringBuilder();
        if (!name.isEmpty()) text.append(name);
        if (title != null && !title.trim().isEmpty()) {
            if (text.length() > 0) text.append(": ");
            text.append(title.trim());
        }
        if (body != null && !body.trim().isEmpty()) {
            if (text.length() > 0) text.append(" — ");
            text.append(body.trim());
        }
        Models.ProjectInfo current = manager.project();
        try {
            AndroidLogger.append(manager.appContext,
                    current == null ? null : current.dir,
                    "I", "plugin " + pluginId
                            + " notificou: " + text);
        } catch (Throwable ignored) {}
        MainActivity currentActivity = manager.activity();
        if (currentActivity != null && text.length() > 0) {
            // Pill do notice e curto; texto inteiro fica
            // no log do projeto (linha acima).
            String shown = text.length() > 240
                    ? text.substring(0, 240) + "…"
                    : text.toString();
            currentActivity.notice(shown);
        }
    }

    void setUiListener(
            PluginRuntime.Listener listener) {
        manager.uiListener = listener;
    }

    void sendUiMessage(String pluginId,
            String message) {
        try {
            manager.runtime.sendUiMessage(pluginId, message);
        } catch (Throwable ignored) {}
    }

    /**
     * Listener que o runtime recebe: repassa tudo pra UI
     * registrada e registra log/saida no log da IDE do
     * projeto (fonte real, sem duplicar console).
     */
    final PluginRuntime.Listener internalListener =
            new PluginRuntime.Listener() {
        @Override public void onUiHtml(String pluginId,
                String html) {
            PluginRuntime.Listener listener = manager.uiListener;
            if (listener != null) {
                listener.onUiHtml(pluginId, html);
            }
        }

        @Override public void onUiMessage(String pluginId,
                String message) {
            PluginRuntime.Listener listener = manager.uiListener;
            if (listener != null) {
                listener.onUiMessage(pluginId, message);
            }
        }

        @Override public void onLog(String pluginId,
                String line) {
            Models.ProjectInfo current = manager.project();
            try {
                AndroidLogger.append(manager.appContext,
                        current == null ? null : current.dir,
                        "I", "plugin " + pluginId + ": " + line);
            } catch (Throwable ignored) {}
            PluginRuntime.Listener listener = manager.uiListener;
            if (listener != null) {
                listener.onLog(pluginId, line);
            }
        }

        @Override public void onHeavyUse(String pluginId,
                long cpuMs) {
            PluginRuntime.Listener listener = manager.uiListener;
            if (listener != null) {
                listener.onHeavyUse(pluginId, cpuMs);
            }
        }

        @Override public void onExit(String pluginId,
                int code, String error) {
            synchronized (manager) {
                manager.runningIds.remove(pluginId);
            }
            PluginRuntime.Listener listener = manager.uiListener;
            if (listener != null) {
                listener.onExit(pluginId, code, error);
            }
        }
    };
}
