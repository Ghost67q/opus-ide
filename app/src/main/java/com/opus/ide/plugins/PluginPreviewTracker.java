package com.opus.ide.plugins;

import com.opus.engine.Models;
import com.opus.engine.plugin.PluginEvents;

import org.json.JSONObject;

/**
 * preview.start/stop pros plugins com dedupe por
 * projeto: troca de sessao no mesmo projeto emite
 * stop(replaced) antes do novo start; parada sem start
 * marcado nao emite nada.
 */
final class PluginPreviewTracker {

    private final PluginManager manager;

    PluginPreviewTracker(PluginManager manager) {
        this.manager = manager;
    }

    /**
     * Preview comecou de verdade (isolado onStarted ou
     * decor embutido anexado). Troca de sessao no mesmo
     * projeto emite stop(replaced) antes do novo start.
     */
    void previewStarted(
            Models.ProjectInfo target, String mode) {
        if (target == null) return;
        String path = target.dir.getAbsolutePath();
        synchronized (manager) {
            if (path.equals(manager.previewProjectPath)) {
                manager.sendEvent(PluginEvents.PREVIEW_STOP,
                        previewData(target, "replaced"));
            }
            manager.previewProjectPath = path;
        }
        JSONObject data = previewData(target, null);
        try {
            data.put("mode", mode == null ? "" : mode);
        } catch (Throwable ignored) {}
        manager.sendEvent(PluginEvents.PREVIEW_START, data);
    }

    /** Preview parou; sem start marcado, nada emite. */
    void previewStopped(
            Models.ProjectInfo target, String reason) {
        if (target == null) return;
        String path = target.dir.getAbsolutePath();
        synchronized (manager) {
            if (!path.equals(manager.previewProjectPath)) return;
            manager.previewProjectPath = null;
        }
        manager.sendEvent(PluginEvents.PREVIEW_STOP,
                previewData(target, reason));
    }

    private JSONObject previewData(
            Models.ProjectInfo target, String reason) {
        JSONObject data = PluginManager.projectData(target);
        try {
            if (reason != null && !reason.isEmpty()) {
                data.put("reason", reason);
            }
        } catch (Throwable ignored) {}
        return data;
    }
}
