package com.opus.ide.plugins;

import android.content.Context;

import com.opus.engine.Models;

import java.io.File;


/**
 * Ganchos de evento da IDE pros plugins, chamados dos
 * pontos reais (sem duplicar fluxo). So nomes oficiais
 * saem daqui; alias antigo (project.opened,
 * build.finished) quem entrega e a engine.
 *
 * project.open/close — PluginManager (startEnabled/
 *   attach/detach), antes de parar os plugins.
 * editor.open/save/change/selection — EditorScreen.
 *   change/selection com payload enxuto (caminho,
 *   posicao, tamanho; nunca o texto); debounce/tetos
 *   sao da engine.
 * build.start/success/error — build de APK no
 *   ProjectBuildTab. O compile do preview nao emite
 *   build.*: ele emite preview.start quando o guest
 *   sobe (limite declarado, nao evento inventado).
 * preview.start/stop — SandboxLauncher (isolado
 *   onStarted / decor embutido anexado; fim de sessao,
 *   crash, morte do processo e Parar), com dedupe no
 *   PluginManager.
 *
 * Evento de projeto que nao e o atual nao vaza pros
 * plugins do projeto novo.
 */
public final class PluginEvents {

    private PluginEvents() {}

    public static void editorOpened(Context ctx,
            Models.ProjectInfo project, File file) {
        PluginEditorEventHooks.editorOpened(ctx, project, file);
    }

    public static void editorSaved(Context ctx,
            Models.ProjectInfo project, File file) {
        PluginEditorEventHooks.editorSaved(ctx, project, file);
    }

    public static void editorChanged(Context ctx,
            Models.ProjectInfo project, File file,
            int length) {
        PluginEditorEventHooks.editorChanged(
                ctx, project, file, length);
    }

    /** range 0-based {linhaIni, colIni, linhaFim, colFim}. */
    public static void editorSelection(Context ctx,
            Models.ProjectInfo project, File file,
            int[] range) {
        PluginEditorEventHooks.editorSelection(
                ctx, project, file, range);
    }

    public static void buildStarted(Context ctx,
            Models.ProjectInfo project) {
        PluginBuildEventHooks.buildStarted(ctx, project);
    }

    /** Fim do build de APK (PluginBuildEventHooks). */
    public static void buildFinished(Context ctx,
            Models.ProjectInfo project, boolean success,
            boolean cancelled, String detail) {
        PluginBuildEventHooks.buildFinished(
                ctx, project, success, cancelled, detail);
    }

    /** mode: "isolated" ou "embedded". */
    public static void previewStarted(Context ctx,
            Models.ProjectInfo project, String mode) {
        PluginPreviewEventHooks.previewStarted(
                ctx, project, mode);
    }

    /** Parada de preview (PluginPreviewEventHooks). */
    public static void previewStopped(Context ctx,
            Models.ProjectInfo project, String reason) {
        PluginPreviewEventHooks.previewStopped(
                ctx, project, reason);
    }
}
