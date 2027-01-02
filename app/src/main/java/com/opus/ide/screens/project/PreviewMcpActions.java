package com.opus.ide.screens.project;

import com.opus.engine.preview.PreviewInspector;
import com.opus.engine.sandbox.PreviewProtocol;

/**
 * Ponte MCP do preview na aba: run/stop/fullscreen/
 * minimize/crash, status detalhado e inspect/find/action
 * nos dois modos (isolado por IPC, embutido direto).
 * Quem inspeciona e o PreviewInspector da engine; aqui
 * so a orquestracao da tela.
 */
final class PreviewMcpActions {

    private final ProjectExecutionTab owner;

    PreviewMcpActions(ProjectExecutionTab owner) {
        this.owner = owner;
    }

    /**
     * MCP preview_run: mesmo fluxo do Executar, modo forçado
     * só nesta chamada sem mexer na pref. True = build/launch
     * assumiu; false = barrado, nada novo começou.
     */
    boolean mcpRunPreview(boolean fullscreen, String mode) {
        if (owner.project == null) return false;
        if (fullscreen) {
            owner.pendingPreviewFullscreen = true;
        }
        owner.hidePreviewEndCard();
        // Build do preview visivel: aba Build na frente,
        // log ao vivo da sessao unica.
        owner.selectTab(owner.TAB_BUILD);
        Boolean override = "isolated".equals(mode) ? Boolean.TRUE
                : "embedded".equals(mode) ? Boolean.FALSE : null;
        if ("system".equals(mode)) {
            owner.sandboxLauncher.systemOverrideNext = true;
        }
        boolean accepted = owner.sandboxLauncher.runInSandbox(
                override, "mcp", "preview_run");
        if (!accepted && fullscreen) {
            owner.pendingPreviewFullscreen = false;
        }
        return accepted;
    }

    void mcpStopPreview() {
        owner.stopPreviewInstance();
        owner.renderExecution();
    }

    void mcpPreviewFullscreen() {
        if (owner.sandboxLauncher.isolatedActive()) {
            owner.previewMinimized = false;
            owner.sandboxLauncher.isolatedClient.bringToFront();
            return;
        }
        owner.previewFullscreenSection.openPreviewFullscreen();
    }

    void mcpPreviewMinimize(boolean minimize) {
        owner.previewMinimized = minimize;
        if (owner.sandboxLauncher.isolatedActive()) {
            if (minimize) {
                owner.sandboxLauncher.isolatedClient
                        .bringIdeToFront();
            } else {
                owner.sandboxLauncher.isolatedClient
                        .bringToFront();
            }
        }
        owner.renderExecution();
    }

    /** Internet ao vivo nos dois modos, sem reiniciar. */
    org.json.JSONObject mcpSetInternetLive(boolean allowed) {
        org.json.JSONObject out = new org.json.JSONObject();
        boolean isolated = owner.sandboxLauncher.isolatedActive();
        boolean applied = false;
        if (isolated) {
            owner.sandboxLauncher.isolatedClient
                    .setNetworkAllowed(allowed);
            applied = owner.sandboxLauncher.isolatedRunning();
        } else if (owner.sandboxRunner.isRunning()) {
            owner.sandboxRunner.setNetworkAllowedLive(allowed);
            applied = true;
        }
        try {
            out.put("appliedLive", applied);
            out.put("mode", isolated ? "isolated" : "embedded");
            out.put("internet", allowed);
            if (!applied) {
                out.put("appliesOn", "next preview launch");
            }
        } catch (Throwable ignored) {}
        return out;
    }

    /** Para e relanca no modo atual da sessao. */
    boolean mcpRestartPreview() {
        boolean isolated = owner.sandboxLauncher.isolatedActive();
        owner.stopPreviewInstance();
        return mcpRunPreview(false,
                isolated ? "isolated" : "embedded");
    }

    void mcpSimulateCrash() {
        if (owner.sandboxLauncher.isolatedActive()) {
            owner.sandboxLauncher.isolatedClient.simulateCrash();
            return;
        }
        owner.sandboxRunner.simulateCrash();
    }

    /**
     * Estado estruturado do preview pro MCP, só de fontes
     * reais: cliente isolado (:preview) ou SandboxRunner
     * embutido (pid = processo da IDE, é onde ele roda).
     */
    org.json.JSONObject mcpPreviewStatusDetail() {
        org.json.JSONObject out = new org.json.JSONObject();
        boolean isolated = owner.sandboxLauncher.isolatedActive();
        boolean embeddedRunning = owner.sandboxRunner.isRunning()
                || owner.previewDecor != null;
        boolean running = isolated
                ? owner.sandboxLauncher.isolatedRunning()
                : embeddedRunning;
        boolean preparing = owner.building
                || owner.sandboxLauncher.isLaunching()
                || (isolated && !running);
        boolean fullscreen = running && !owner.previewMinimized
                && (owner.previewFullscreen != null
                        || (isolated && owner.sandboxLauncher
                                .isolatedClient.isForeground()));
        String status = preparing ? "building"
                : !running ? "stopped"
                : fullscreen ? "fullscreen"
                : owner.previewMinimized ? "minimized" : "running";
        try {
            out.put("status", status);
            Boolean override = owner.sandboxLauncher
                    .lastIsolatedOverride();
            out.put("mode", isolated
                    || (preparing && Boolean.TRUE.equals(override))
                            ? "isolated"
                    : embeddedRunning || preparing
                            ? "embedded" : "none");
            out.put("isolated", isolated);
            if (isolated) {
                // Atualiza stack/top/pid pro próximo status;
                // este responde com o último estado conhecido.
                owner.sandboxLauncher.isolatedClient.queryStatus();
                int pid = owner.sandboxLauncher.isolatedClient.pid();
                out.put("pid", pid > 0 ? pid : org.json.JSONObject.NULL);
                out.put("stackSize", owner.sandboxLauncher
                        .isolatedClient.stackSize());
                String top = owner.sandboxLauncher.isolatedClient
                        .topActivity();
                out.put("topActivity", top == null || top.isEmpty()
                        ? org.json.JSONObject.NULL : top);
                long started = owner.sandboxLauncher.isolatedClient
                        .startedAtMs();
                out.put("uptimeMs", started > 0
                        ? Math.max(0, System.currentTimeMillis()
                                - started) : 0);
            } else if (embeddedRunning) {
                out.put("pid", android.os.Process.myPid());
                out.put("stackSize",
                        owner.sandboxRunner.activityStackSize());
                String top = owner.sandboxRunner.topActivityName();
                out.put("topActivity", top == null || top.isEmpty()
                        ? org.json.JSONObject.NULL : top);
                long started = owner.sandboxRunner.startedAtMs();
                out.put("uptimeMs", started > 0
                        ? Math.max(0, System.currentTimeMillis()
                                - started) : 0);
            } else {
                out.put("pid", org.json.JSONObject.NULL);
                out.put("stackSize", 0);
                out.put("topActivity", org.json.JSONObject.NULL);
                out.put("uptimeMs", 0);
            }
            out.put("project", (running || preparing)
                    && owner.project != null
                    ? owner.project.dir.getAbsolutePath()
                    : org.json.JSONObject.NULL);
            out.put("fullscreen", fullscreen);
            out.put("minimized", running && owner.previewMinimized);
        } catch (Throwable ignored) {}
        return out;
    }

    /**
     * MCP preview_inspect/find/action: ponte fina pra
     * classe propria (PreviewInspector). Isolado vai por
     * IPC pro :preview; embutido roda aqui — quem chama
     * garante a thread principal no embutido (host MCP) e
     * fora dela no isolado (espera a resposta).
     */
    org.json.JSONObject mcpPreviewInspect(
            org.json.JSONObject options) {
        if (owner.sandboxLauncher.isolatedActive()) {
            return owner.sandboxLauncher.isolatedClient
                    .requestPreview(
                            PreviewProtocol.MSG_INSPECT,
                            options);
        }
        return new PreviewInspector(owner.sandboxRunner)
                .inspect(options);
    }

    org.json.JSONObject mcpPreviewFind(
            org.json.JSONObject query) {
        if (owner.sandboxLauncher.isolatedActive()) {
            return owner.sandboxLauncher.isolatedClient
                    .requestPreview(PreviewProtocol.MSG_FIND,
                            query);
        }
        return new PreviewInspector(owner.sandboxRunner)
                .find(query);
    }

    org.json.JSONObject mcpPreviewAction(
            org.json.JSONObject request) {
        if (owner.sandboxLauncher.isolatedActive()) {
            return owner.sandboxLauncher.isolatedClient
                    .requestPreview(
                            PreviewProtocol.MSG_ACTION,
                            request);
        }
        return new PreviewInspector(owner.sandboxRunner)
                .action(request);
    }

    /** Isolado ativo: host nao pode bloquear a principal. */
    boolean mcpPreviewIsolatedActive() {
        return owner.sandboxLauncher.isolatedActive();
    }
}
