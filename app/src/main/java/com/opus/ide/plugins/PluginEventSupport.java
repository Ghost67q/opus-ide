package com.opus.ide.plugins;

import android.content.Context;

import com.opus.engine.Models;
import com.opus.engine.ProjectManager;

import org.json.JSONObject;

import java.io.File;

/**
 * Base dos ganchos de evento: so o manager do projeto
 * atual recebe (evento de projeto que nao e o atual nao
 * vaza pros plugins do projeto novo) e o payload base
 * de projeto/arquivo, sem duplicar por area.
 */
final class PluginEventSupport {

    private PluginEventSupport() {}

    static PluginManager currentManager(
            Context ctx, Models.ProjectInfo project) {
        if (ctx == null || project == null) return null;
        PluginManager manager = PluginManager.get(ctx);
        Models.ProjectInfo current = manager.project();
        if (current == null
                || !current.dir.getAbsolutePath().equals(
                        project.dir.getAbsolutePath())) {
            return null;
        }
        return manager;
    }

    static JSONObject base(
            Models.ProjectInfo project) {
        JSONObject data = PluginManager.projectData(project);
        return data;
    }

    static JSONObject fileData(
            Models.ProjectInfo project, File file) {
        JSONObject data = base(project);
        try {
            data.put("path", file == null ? ""
                    : ProjectManager.relativePath(
                            project.dir, file));
            data.put("name",
                    file == null ? "" : file.getName());
        } catch (Throwable ignored) {}
        return data;
    }

}
