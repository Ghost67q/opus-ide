package com.opus.ide.plugins;

import android.content.Context;

import com.opus.engine.Models;

/**
 * preview.start/stop pros plugins (SandboxLauncher:
 * isolado onStarted / decor embutido anexado; fim de
 * sessao, crash, morte do processo e Parar), com
 * dedupe no PluginManager.
 */
final class PluginPreviewEventHooks {

    private PluginPreviewEventHooks() {}

    /** mode: "isolated" ou "embedded". */
    static void previewStarted(Context ctx,
            Models.ProjectInfo project, String mode) {
        try {
            PluginManager manager =
                    PluginEventSupport.currentManager(ctx, project);
            if (manager == null) return;
            manager.previewStarted(project, mode);
        } catch (Throwable ignored) {}
    }

    /**
     * Parada pode chegar depois da troca de projeto: o
     * dedupe do manager (projeto marcado no start)
     * decide, sem exigir projeto atual.
     */
    static void previewStopped(Context ctx,
            Models.ProjectInfo project, String reason) {
        try {
            if (ctx == null || project == null) return;
            PluginManager.get(ctx)
                    .previewStopped(project, reason);
        } catch (Throwable ignored) {}
    }
}
