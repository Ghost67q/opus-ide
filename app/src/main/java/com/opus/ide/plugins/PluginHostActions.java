package com.opus.ide.plugins;

import com.opus.engine.Prefs;
import com.opus.ide.screens.project.ProjectScreen;

import org.json.JSONObject;

import java.util.concurrent.Callable;

/**
 * Acoes do host sobre a IDE viva: notifications.show
 * (aviso interno com o nome do plugin), build.run
 * (startBuild real da tela do projeto) e preview.run
 * (mcpRunPreview real, mesmo fluxo do Executar/MCP).
 */
final class PluginHostActions {

    private final PluginHostSupport support;

    PluginHostActions(PluginHostSupport support) {
        this.support = support;
    }

    JSONObject notificationsShow(String pluginId,
            JSONObject p) throws Exception {
        String title = p.optString("title", "").trim();
        String body = p.optString("body", "").trim();
        if (title.length() > 120) {
            title = title.substring(0, 120);
        }
        if (body.length() > 500) {
            body = body.substring(0, 500);
        }
        if (title.isEmpty() && body.isEmpty()) {
            throw new Exception(
                    "notificacao sem titulo nem texto");
        }
        support.manager.notifyPlugin(pluginId, title, body);
        JSONObject out = new JSONObject();
        out.put("shown", true);
        return out;
    }

    // ---------- build.run / preview.run ----------

    JSONObject buildRun() throws Exception {
        support.requireProject();
        final ProjectScreen screen = support.manager.screen();
        if (screen == null) {
            throw new Exception("tela do projeto indisponivel");
        }
        if (ProjectScreen.building) {
            JSONObject out = new JSONObject();
            out.put("started", false);
            out.put("reason", "build ja em andamento");
            return out;
        }
        // Mesmo startBuild do botao principal: com destino
        // local ligado ele abre o preview em tela cheia,
        // senao compila o APK. O retorno diz qual foi.
        final boolean local = Prefs.runLocal(
                support.manager.appContext());
        support.runOnUi(new Callable<Void>() {
            @Override public Void call() {
                screen.startBuild();
                return null;
            }
        });
        JSONObject out = new JSONObject();
        out.put("started", true);
        out.put("target", local ? "preview" : "apk");
        return out;
    }

    JSONObject previewRun(final JSONObject p)
            throws Exception {
        support.requireProject();
        final ProjectScreen screen = support.manager.screen();
        if (screen == null) {
            throw new Exception("tela do projeto indisponivel");
        }
        final boolean fullscreen =
                p.optBoolean("fullscreen", false);
        final String mode = p.optString("mode", "");
        Boolean accepted = support.runOnUi(new Callable<Boolean>() {
            @Override public Boolean call() {
                return screen.mcpRunPreview(fullscreen, mode);
            }
        });
        JSONObject out = new JSONObject();
        out.put("started", Boolean.TRUE.equals(accepted));
        if (!Boolean.TRUE.equals(accepted)) {
            out.put("reason",
                    "preview barrado (build em andamento"
                            + " ou projeto nao executavel)");
        }
        return out;
    }
}
