package com.opus.ide.plugins;

import android.content.Context;

import com.opus.engine.Models;

import org.json.JSONObject;

/**
 * build.start/success/error do build de APK
 * (ProjectBuildTab). O compile do preview nao emite
 * build.*: ele emite preview.start quando o guest sobe
 * (limite declarado, nao evento inventado).
 */
final class PluginBuildEventHooks {

    private PluginBuildEventHooks() {}

    static void buildStarted(Context ctx,
            Models.ProjectInfo project) {
        try {
            PluginManager manager =
                    PluginEventSupport.currentManager(ctx, project);
            if (manager == null) return;
            manager.sendEvent(
                    com.opus.engine.plugin.PluginEvents
                            .BUILD_START, PluginEventSupport.base(project));
        } catch (Throwable ignored) {}
    }

    /**
     * Fim do build de APK: sucesso vira build.success,
     * erro/cancelamento build.error (cancelled no
     * payload); a engine entrega o alias build.finished
     * pros plugins antigos, sem duplicar aqui.
     */
    static void buildFinished(Context ctx,
            Models.ProjectInfo project, boolean success,
            boolean cancelled, String detail) {
        try {
            PluginManager manager =
                    PluginEventSupport.currentManager(ctx, project);
            if (manager == null) return;
            JSONObject data = PluginEventSupport.base(project);
            data.put("success", success);
            data.put("cancelled", cancelled);
            if (detail != null && !detail.isEmpty()) {
                String text = detail.length() > 500
                        ? detail.substring(0, 500) : detail;
                data.put("detail", text);
            }
            manager.sendEvent(success
                    ? com.opus.engine.plugin.PluginEvents
                            .BUILD_SUCCESS
                    : com.opus.engine.plugin.PluginEvents
                            .BUILD_ERROR, data);
        } catch (Throwable ignored) {}
    }
}
