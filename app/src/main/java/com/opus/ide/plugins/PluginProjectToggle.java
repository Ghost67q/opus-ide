package com.opus.ide.plugins;

import com.opus.engine.Files;
import com.opus.engine.Models;

import org.json.JSONObject;

import java.io.File;

/**
 * Liga/desliga de plugins por projeto, persistido em
 * <projeto>/.opus/plugins.json (padrao desligado).
 * Desligar para os plugins rodando. Os metodos
 * sincronizados sao os da fachada (PluginManager).
 */
final class PluginProjectToggle {

    private final PluginManager manager;

    PluginProjectToggle(PluginManager manager) {
        this.manager = manager;
    }

    /**
     * Liga/desliga persistido por projeto em
     * <projeto>/.opus/plugins.json. Sem projeto
     * anexado, devolve o padrao (desligado).
     */
    boolean pluginsEnabledForProject() {
        Models.ProjectInfo current = manager.project;
        if (current == null) return false;
        try {
            File file = projectToggleFile(current);
            if (!file.isFile()) return false;
            JSONObject root = new JSONObject(
                    Files.readText(file));
            return root.optBoolean("enabled", false);
        } catch (Throwable ignored) {
            return false;
        }
    }

    void setPluginsEnabledForProject(
            boolean enabled) {
        Models.ProjectInfo current = manager.project;
        if (current == null) return;
        try {
            File file = projectToggleFile(current);
            File parent = file.getParentFile();
            if (parent != null && !parent.exists()) {
                parent.mkdirs();
            }
            JSONObject root = new JSONObject();
            root.put("enabled", enabled);
            Files.writeText(file, root.toString());
        } catch (Throwable t) {
            manager.logError(current, "salvar toggle de plugins"
                    + " falhou: " + PluginManager.messageOf(t));
            return;
        }
        if (!enabled) {
            manager.stopAllLocked();
        }
    }

    private static File projectToggleFile(
            Models.ProjectInfo project) {
        return new File(new File(project.dir, ".opus"),
                "plugins.json");
    }
}
