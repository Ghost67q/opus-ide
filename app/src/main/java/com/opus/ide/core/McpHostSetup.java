package com.opus.ide.core;

import android.os.Looper;

import com.opus.engine.Models;
import com.opus.engine.Prefs;
import com.opus.engine.ProjectManager;
import com.opus.engine.mcp.McpManager;
import com.opus.ui.theme.Theme;

import org.json.JSONObject;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Host MCP da IDE: o que o servidor MCP pode pedir à tela.
 * Só ponte fina pras estruturas reais (ProjectScreen/
 * SandboxLauncher, Prefs, KeepAliveService, NavThemeController,
 * LanguageActions) — nenhum estado paralelo aqui.
 */
public final class McpHostSetup {

    private McpHostSetup() {}

    public static void install(final MainActivity activity) {
        McpManager.get(activity).setHost(
                new McpHostBridge(activity));
    }

    /**
     * Ponte MCP -> PreviewInspector (logica la, nao aqui).
     * Isolado: chama direto do worker MCP e espera o IPC
     * (principal livre pra receber a resposta). Embutido:
     * roda na principal e espera, com timeout do
     * runOnUiAndWait. Sem tela/sessao: erro nomeado.
     */
    static JSONObject previewRequest(
            final MainActivity activity, final int kind,
            final JSONObject payload) {
        JSONObject out = new JSONObject();
        if (activity.projectScreen == null) {
            try {
                out.put("ok", false);
                out.put("error", "preview not running:"
                        + " no project open in the IDE");
            } catch (Throwable ignored) {}
            return out;
        }
        if (activity.projectScreen
                .mcpPreviewIsolatedActive()) {
            JSONObject result = kind == 0
                    ? activity.projectScreen
                            .mcpPreviewInspect(payload)
                    : kind == 1
                            ? activity.projectScreen
                                    .mcpPreviewFind(payload)
                            : activity.projectScreen
                                    .mcpPreviewAction(payload);
            return result == null ? out : result;
        }
        final AtomicReference<JSONObject> result =
                new AtomicReference<JSONObject>();
        boolean ran = runOnUiAndWait(activity, new Runnable() {
            @Override public void run() {
                result.set(kind == 0
                        ? activity.projectScreen
                                .mcpPreviewInspect(payload)
                        : kind == 1
                                ? activity.projectScreen
                                        .mcpPreviewFind(payload)
                                : activity.projectScreen
                                        .mcpPreviewAction(
                                                payload));
            }
        });
        if (!ran || result.get() == null) {
            try {
                out.put("ok", false);
                out.put("error", "IDE screen did not answer"
                        + " the preview request (main thread"
                        + " busy or preview stopped)");
            } catch (Throwable ignored) {}
            return out;
        }
        return result.get();
    }

    static JSONObject failed(JSONObject out, String error) {
        try {
            out.put("status", "failed");
            out.put("error", error);
        } catch (Throwable ignored) {}
        return out;
    }

    static Models.ProjectInfo findProject(MainActivity activity,
                                                  String projectPath) {
        if (projectPath == null || projectPath.isEmpty()) {
            return activity.currentProject;
        }
        try {
            for (Models.ProjectInfo project
                    : ProjectManager.listProjects(activity)) {
                if (project.dir.getAbsolutePath().equals(projectPath)) {
                    return project;
                }
            }
        } catch (Throwable ignored) {}
        return null;
    }

    /**
     * Executa na thread principal e espera (ferramenta MCP roda
     * em worker do servidor). Já estando na UI, roda direto.
     * False = tela morta/timeout, nada foi aplicado.
     */
    static boolean runOnUiAndWait(MainActivity activity,
                                          final Runnable task) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            if (!activity.isAlive()) return false;
            task.run();
            return true;
        }
        if (!activity.isAlive()) return false;
        final CountDownLatch done = new CountDownLatch(1);
        final boolean[] ran = {false};
        activity.postUi(new Runnable() {
            @Override public void run() {
                try {
                    task.run();
                    ran[0] = true;
                } finally {
                    done.countDown();
                }
            }
        });
        try {
            return done.await(15, TimeUnit.SECONDS) && ran[0];
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /** Aplica o subconjunto presente; inválido é ignorado e o
     *  snapshot seguinte mostra o valor real que ficou. */
    static void applySettings(MainActivity activity,
                                      JSONObject settings) {
        boolean themeChanged = false;
        if (settings.has("mode")) {
            String mode = settings.optString("mode", "");
            if (Theme.MODE_SYSTEM.equals(mode)
                    || Theme.MODE_DARK.equals(mode)
                    || Theme.MODE_LIGHT.equals(mode)
                    || Theme.MODE_AMOLED.equals(mode)) {
                Prefs.setThemeMode(activity, mode);
                themeChanged = true;
            }
        }
        if (settings.has("accent")) {
            String accent = settings.optString("accent", "");
            for (String[] known : Theme.ACCENTS) {
                if (known[0].equals(accent)) {
                    Prefs.setAccent(activity, accent);
                    themeChanged = true;
                    break;
                }
            }
        }
        if (settings.has("accentTonePrimary")) {
            Prefs.setAccentTonePrimary(activity, clamp(
                    settings.optInt("accentTonePrimary", 0), -40, 40));
            themeChanged = true;
        }
        if (settings.has("accentToneSecondary")) {
            Prefs.setAccentToneSecondary(activity, clamp(
                    settings.optInt("accentToneSecondary", 0), -40, 40));
            themeChanged = true;
        }
        if (settings.has("scale")) {
            int scale = clamp(settings.optInt("scale", 100), 85, 125);
            if (scale != Prefs.uiScalePercent(activity)) {
                Prefs.setUiScalePercent(activity, scale);
                Theme.setUiScale(scale / 100f);
                themeChanged = true;
            }
        }
        if (settings.has("keepAlive")) {
            // Mesmo caminho do toggle em Preferências: vale já
            // (liga/desliga o foreground service).
            KeepAliveService.setEnabled(activity,
                    settings.optBoolean("keepAlive",
                            Prefs.keepAlive(activity)));
        }
        if (settings.has("isolatedPreview")) {
            // Vale no próximo launch; sessão rodando não troca.
            Prefs.setIsolatedPreview(activity,
                    settings.optBoolean("isolatedPreview",
                            Prefs.isolatedPreview(activity)));
        }
        if (settings.has("navStyle")) {
            String nav = settings.optString("navStyle", "");
            if ("floating".equals(nav) || "flat".equals(nav)) {
                Prefs.setNavStyle(activity, nav);
                themeChanged = true;
            }
        }
        if (settings.has("glassOpacity")) {
            Prefs.setGlassOpacity(activity, clamp(
                    settings.optInt("glassOpacity", 85), 0, 100));
            themeChanged = true;
        }
        if (settings.has("glassBlur")) {
            Prefs.setGlassBlur(activity, clamp(
                    settings.optInt("glassBlur", 12), 0, 40));
            themeChanged = true;
        }
        if (themeChanged) {
            // Repinta no lugar e reaplica nav/glass (applyNavStyle
            // lê glassOpacity/glassBlur das prefs).
            activity.navTheme.applyThemeInPlace();
        }
        if (settings.has("language")) {
            String language = settings.optString("language", "");
            if (!language.isEmpty()
                    && !language.equals(Prefs.language(activity))) {
                // Reconstrói as telas no idioma novo (mesmo
                // caminho da tela de Idioma).
                activity.languageActions.setLanguage(language);
            }
        }
    }

    static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}
