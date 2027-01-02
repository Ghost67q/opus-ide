package com.opus.ide.core;

import com.opus.engine.Models;
import com.opus.engine.Prefs;
import com.opus.engine.mcp.McpHost;
import com.opus.ui.components.Dialogs;
import com.opus.ui.core.I18n;
import com.opus.ui.core.UiText;
import com.opus.ui.theme.Theme;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Host MCP da IDE (implementacao): o que o servidor MCP
 * pode pedir a tela, incluindo preview run/stop/status e
 * inspect/find/action. Ponte fina pras estruturas reais;
 * helpers estaticos ficam no McpHostSetup.
 */
final class McpHostBridge implements McpHost {

    private final MainActivity activity;

    McpHostBridge(MainActivity activity) {
        this.activity = activity;
    }

    @Override public String currentProjectPath() {
        return activity.currentProject == null ? null
                : activity.currentProject.dir.getAbsolutePath();
    }

    @Override public void openProject(final String projectPath) {
        final Models.ProjectInfo project = McpHostSetup.findProject(activity,
                projectPath);
        if (project == null) return;
        activity.postUi(new Runnable() {
            @Override public void run() {
                activity.showProject(project);
            }
        });
    }

    /**
     * Honesto: quem cria é o motor (projects_create já
     * cria e abre em seguida). Aqui é só o aviso de quem
     * está criando o quê — nenhum assistente pré-preenchido
     * é mostrado, então nada de fingir que foi.
     */
    @Override public void showCreateProject(JSONObject config,
                                            String clientName) {
        String name = config == null ? ""
                : config.optString("name", "");
        activity.notice(clientName + I18n.t("s209") + name);
    }

    /** Confirmação aguardando: dialog só em foreground;
     *  fora, notificação com Aprovar/Recusar. */
    private static final class PendingConfirm {
        final JSONObject info;
        final ConfirmationCallback callback;
        boolean shown;
        boolean decided;
        PendingConfirm(JSONObject info,
                       ConfirmationCallback callback) {
            this.info = info;
            this.callback = callback;
        }
    }

    private final java.util.Map<String, PendingConfirm> pending =
            new java.util.LinkedHashMap<String, PendingConfirm>();

    @Override public void requestConfirmation(
            final JSONObject info,
            final ConfirmationCallback callback) {
        final String id = info.optString("confirmationId");
        synchronized (pending) {
            pending.put(id, new PendingConfirm(info, callback));
        }
        McpNotifications.confirmationPending(activity, info);
        if (McpNotifications.isForeground()) showConfirm(id);
    }

    private void showConfirm(final String id) {
        activity.postUi(new Runnable() {
            @Override public void run() {
                final PendingConfirm entry;
                synchronized (pending) {
                    entry = pending.get(id);
                    if (entry == null || entry.decided
                            || entry.shown) return;
                    if (!activity.isAlive()) {
                        entry.decided = true;
                        pending.remove(id);
                    } else {
                        entry.shown = true;
                    }
                }
                if (!activity.isAlive()) {
                    entry.callback.onDecision(false);
                    return;
                }
                android.app.AlertDialog dialog =
                        McpConfirmDialog.show(activity, entry.info,
                        new Runnable() {
                            @Override public void run() {
                                decideFromDialog(id, entry, true);
                            }
                        }, new Runnable() {
                            @Override public void run() {
                                decideFromDialog(id, entry, false);
                            }
                        });
                McpNotifications.registerDialog(id, dialog);
            }
        });
    }

    private void decideFromDialog(String id,
                                  PendingConfirm entry,
                                  boolean approved) {
        synchronized (pending) {
            if (entry.decided) return;
            entry.decided = true;
            pending.remove(id);
        }
        McpNotifications.confirmationDecided(activity, id);
        entry.callback.onDecision(approved);
    }

    @Override public void confirmationDecided(String id) {
        synchronized (pending) {
            PendingConfirm entry = pending.remove(id);
            if (entry != null) entry.decided = true;
        }
        McpNotifications.confirmationDecided(activity, id);
    }

    @Override public void onIdeForeground() {
        java.util.List<String> ids;
        synchronized (pending) {
            ids = new java.util.ArrayList<String>(pending.keySet());
        }
        for (String id : ids) showConfirm(id);
    }

    @Override public void mcpActivity(String client, String tool,
                                      boolean running) {
        KeepAliveService.setMcpActivity(
                activity, client, tool, running);
    }

    @Override public String postUserNotification(String client,
                                                 String title,
                                                 String message) {
        return McpNotifications.postNotice(
                activity, client, title, message);
    }

    @Override public void showBuild(final String projectPath,
                                    final String client,
                                    final String tool,
                                    final String variant) {
        final Models.ProjectInfo project =
                McpHostSetup.findProject(activity, projectPath);
        if (project == null) return;
        activity.postUi(new Runnable() {
            @Override public void run() {
                // Mesma tela do toque manual: projeto aberto
                // na aba Build, log ao vivo da sessao unica.
                activity.showProjectBuild(project, false);
                activity.notice("MCP"
                        + (client == null || client.isEmpty()
                                ? "" : " · " + client)
                        + " · " + tool
                        + (variant == null || variant.isEmpty()
                                ? "" : " · " + variant));
            }
        });
    }

    @Override public void installApk(final File apk) {
        activity.postUi(new Runnable() {
            @Override public void run() {
                activity.installActions.installApk(apk);
            }
        });
    }

    @Override public void notifyUser(String message) {
        activity.notice(message);
    }

    @Override public JSONObject runPreview(
            final String projectPath, final boolean fullscreen,
            final String mode) {
        final String resolvedMode = "isolated".equals(mode)
                ? "isolated"
                : "embedded".equals(mode) ? "embedded"
                : Prefs.isolatedPreview(activity)
                        ? "isolated" : "embedded";
        JSONObject out = new JSONObject();
        try {
            out.put("mode", resolvedMode);
            out.put("project", projectPath == null
                    ? JSONObject.NULL : projectPath);
            out.put("fullscreen", fullscreen);
        } catch (Throwable ignored) {}
        final Models.ProjectInfo project = McpHostSetup.findProject(activity,
                projectPath);
        if (project == null || !activity.isAlive()
                || activity.projectScreen == null) {
            return McpHostSetup.failed(out, "Project not openable in the IDE: "
                    + projectPath);
        }
        // Roda na UI e espera o aceite real: status não é
        // chute — building/running sai do estado depois
        // de iniciar, failed se a tela recusou (build ou
        // launch já em andamento, projeto trocou etc.).
        final AtomicReference<String> status =
                new AtomicReference<String>("failed");
        boolean ran = McpHostSetup.runOnUiAndWait(activity, new Runnable() {
            @Override public void run() {
                if (!project.dir.getAbsolutePath().equals(
                        currentProjectPath())) {
                    activity.showProject(project);
                }
                if (!activity.projectScreen.mcpRunPreview(
                        fullscreen, resolvedMode)) {
                    status.set("failed");
                    return;
                }
                String detail = activity.projectScreen
                        .mcpPreviewStatusDetail()
                        .optString("status", "stopped");
                status.set("building".equals(detail)
                        ? "building"
                        : "stopped".equals(detail)
                                ? "failed" : "running");
            }
        });
        if (!ran) {
            return McpHostSetup.failed(out, "IDE screen did not answer");
        }
        try {
            out.put("status", status.get());
            if ("failed".equals(status.get())) {
                out.put("error", "Preview did not start"
                        + " (build/launch already in progress?)");
            }
        } catch (Throwable ignored) {}
        return out;
    }

    @Override public void stopPreview() {
        activity.postUi(new Runnable() {
            @Override public void run() {
                if (activity.projectScreen != null) {
                    activity.projectScreen.mcpStopPreview();
                }
            }
        });
    }

    @Override public void previewFullscreen() {
        activity.postUi(new Runnable() {
            @Override public void run() {
                if (activity.projectScreen != null) {
                    activity.projectScreen
                            .mcpPreviewFullscreen();
                }
            }
        });
    }

    @Override public void previewMinimize(
            final boolean minimize) {
        activity.postUi(new Runnable() {
            @Override public void run() {
                if (activity.projectScreen != null) {
                    activity.projectScreen
                            .mcpPreviewMinimize(minimize);
                }
            }
        });
    }

    @Override public JSONObject previewStatusDetail() {
        if (activity.projectScreen == null) {
            JSONObject out = new JSONObject();
            try {
                out.put("status", "stopped");
                out.put("mode", "none");
                out.put("isolated", false);
                out.put("pid", JSONObject.NULL);
                out.put("stackSize", 0);
                out.put("topActivity", JSONObject.NULL);
                out.put("uptimeMs", 0);
                out.put("project", JSONObject.NULL);
                out.put("fullscreen", false);
                out.put("minimized", false);
            } catch (Throwable ignored) {}
            return out;
        }
        return activity.projectScreen.mcpPreviewStatusDetail();
    }

    @Override public JSONObject previewInspect(
            JSONObject options) {
        return McpHostSetup.previewRequest(activity, 0, options);
    }

    @Override public JSONObject previewFind(
            JSONObject query) {
        return McpHostSetup.previewRequest(activity, 1, query);
    }

    @Override public JSONObject previewAction(
            JSONObject request) {
        return McpHostSetup.previewRequest(activity, 2, request);
    }

    @Override public JSONObject previewSetInternetLive(
            final boolean allowed) {
        final java.util.concurrent.atomic.AtomicReference<JSONObject>
                result = new java.util.concurrent.atomic
                        .AtomicReference<JSONObject>();
        McpHostSetup.runOnUiAndWait(activity, new Runnable() {
            @Override public void run() {
                if (activity.projectScreen != null) {
                    result.set(activity.projectScreen
                            .mcpSetInternetLive(allowed));
                }
            }
        });
        JSONObject out = result.get();
        if (out == null) {
            out = new JSONObject();
            try {
                out.put("appliedLive", false);
                out.put("internet", allowed);
                out.put("appliesOn", "next preview launch");
            } catch (Throwable ignored) {}
        }
        return out;
    }

    @Override public JSONObject previewRestart() {
        final java.util.concurrent.atomic.AtomicBoolean accepted =
                new java.util.concurrent.atomic.AtomicBoolean();
        McpHostSetup.runOnUiAndWait(activity, new Runnable() {
            @Override public void run() {
                if (activity.projectScreen != null) {
                    accepted.set(activity.projectScreen
                            .mcpRestartPreview());
                }
            }
        });
        JSONObject out = new JSONObject();
        try {
            out.put("restarted", accepted.get());
            out.put("status", accepted.get()
                    ? "building" : "failed");
            if (!accepted.get()) {
                out.put("error", "Preview did not restart"
                        + " (build/launch already in progress?)");
            }
        } catch (Throwable ignored) {}
        return out;
    }

    @Override public void simulateCrash() {
        activity.postUi(new Runnable() {
            @Override public void run() {
                if (activity.projectScreen != null) {
                    activity.projectScreen.mcpSimulateCrash();
                }
            }
        });
    }

    @Override public JSONObject ideTheme() {
        JSONObject out = new JSONObject();
        try {
            out.put("mode", Prefs.themeMode(activity));
            out.put("dark", !Theme.isLight());
            out.put("accent", String.format(Locale.US, "#%06X",
                    Theme.ACCENT & 0xFFFFFF));
            out.put("accentName", Prefs.accent(activity));
            out.put("scale", Prefs.uiScalePercent(activity));
            JSONArray accents = new JSONArray();
            for (String[] accent : Theme.ACCENTS) {
                accents.put(new JSONObject()
                        .put("name", accent[0])
                        .put("label", accent[1])
                        .put("hex", accent[2]));
            }
            out.put("accents", accents);
        } catch (Throwable ignored) {}
        return out;
    }

    @Override public JSONObject ideSettings() {
        JSONObject out = ideTheme();
        try {
            // "accent" é o nome (o que applyIdeSettings
            // aceita); o hex vai em accentHex.
            out.put("accentHex", out.optString("accent"));
            out.put("accent", Prefs.accent(activity));
            out.put("keepAlive", Prefs.keepAlive(activity));
            out.put("isolatedPreview",
                    Prefs.isolatedPreview(activity));
            out.put("navStyle", Prefs.navStyle(activity));
            out.put("glassOpacity",
                    Prefs.glassOpacity(activity));
            out.put("glassBlur", Prefs.glassBlur(activity));
            out.put("accentTonePrimary",
                    Prefs.accentTonePrimary(activity));
            out.put("accentToneSecondary",
                    Prefs.accentToneSecondary(activity));
            out.put("language", Prefs.language(activity));
        } catch (Throwable ignored) {}
        return out;
    }

    @Override public void applyIdeSettings(
            final JSONObject settings) {
        if (settings == null) return;
        // Síncrono na UI: quem chamou lê ideSettings()
        // logo depois e precisa ver o valor aplicado.
        McpHostSetup.runOnUiAndWait(activity, new Runnable() {
            @Override public void run() {
                McpHostSetup.applySettings(activity, settings);
            }
        });
    }
}
