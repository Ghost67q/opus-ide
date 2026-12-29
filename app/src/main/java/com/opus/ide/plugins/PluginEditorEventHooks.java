package com.opus.ide.plugins;

import android.content.Context;

import com.opus.engine.Models;

import org.json.JSONObject;

import java.io.File;

/**
 * editor.open/save/change/selection pros plugins, dos
 * pontos reais do EditorScreen. change/selection com
 * payload enxuto (caminho, posicao, tamanho; nunca o
 * texto); debounce/tetos sao da engine.
 */
final class PluginEditorEventHooks {

    private PluginEditorEventHooks() {}

    static void editorOpened(Context ctx,
            Models.ProjectInfo project, File file) {
        try {
            PluginManager manager =
                    PluginEventSupport.currentManager(ctx, project);
            if (manager == null || file == null) return;
            manager.sendEvent(
                    com.opus.engine.plugin.PluginEvents
                            .EDITOR_OPEN,
                    PluginEventSupport.fileData(project, file));
        } catch (Throwable ignored) {}
    }

    static void editorSaved(Context ctx,
            Models.ProjectInfo project, File file) {
        try {
            PluginManager manager =
                    PluginEventSupport.currentManager(ctx, project);
            if (manager == null || file == null) return;
            manager.sendEvent(
                    com.opus.engine.plugin.PluginEvents
                            .EDITOR_SAVE,
                    PluginEventSupport.fileData(project, file));
        } catch (Throwable ignored) {}
    }

    static void editorChanged(Context ctx,
            Models.ProjectInfo project, File file,
            int length) {
        try {
            PluginManager manager =
                    PluginEventSupport.currentManager(ctx, project);
            if (manager == null || file == null) return;
            JSONObject data = PluginEventSupport.fileData(project, file);
            data.put("length", length);
            data.put("dirty", true);
            manager.sendEvent(
                    com.opus.engine.plugin.PluginEvents
                            .EDITOR_CHANGE, data);
        } catch (Throwable ignored) {}
    }

    /** range 0-based {linhaIni, colIni, linhaFim, colFim}. */
    static void editorSelection(Context ctx,
            Models.ProjectInfo project, File file,
            int[] range) {
        try {
            PluginManager manager =
                    PluginEventSupport.currentManager(ctx, project);
            if (manager == null || file == null
                    || range == null || range.length < 4) {
                return;
            }
            JSONObject data = PluginEventSupport.fileData(project, file);
            data.put("line", range[0] + 1);
            data.put("column", range[1] + 1);
            data.put("endLine", range[2] + 1);
            data.put("endColumn", range[3] + 1);
            data.put("empty", range[0] == range[2]
                    && range[1] == range[3]);
            manager.sendEvent(
                    com.opus.engine.plugin.PluginEvents
                            .EDITOR_SELECTION, data);
        } catch (Throwable ignored) {}
    }
}
