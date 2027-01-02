package com.opus.ide.screens.project;

import android.view.View;

import com.opus.engine.build.BuildSession;
import com.opus.ui.core.I18n;

import java.io.File;

/**
 * Espelho da sessao unica de build na aba Build: manual,
 * MCP e preview caem aqui pelo mesmo caminho, entao o
 * que o usuario ve (etapa, progresso, log ao vivo,
 * versao/prova no fim) e o que a tool devolve. Log vem
 * da sessao inteira, nunca somado por cima do buffer da
 * tela (sem duplicar linha do build manual).
 */
final class BuildSessionMirror {

    private final ProjectBuildTab owner;
    private long lastPaintMs;
    private boolean paintPending;
    private long lastApplyMs;
    private boolean applyPending;
    private BuildSession.Session pendingSession;
    private String pendingEvent;

    BuildSessionMirror(ProjectBuildTab owner) {
        this.owner = owner;
    }

    /** Linha curta de origem: MCP cliente tool variante. */
    static String originLine(BuildSession.Session session) {
        if (session == null) return "";
        StringBuilder sb = new StringBuilder();
        if ("mcp".equals(session.origin.origin)) {
            sb.append("MCP");
            if (!session.origin.client.isEmpty()) {
                sb.append(" · ").append(session.origin.client);
            }
            if (!session.origin.tool.isEmpty()) {
                sb.append(" · ").append(session.origin.tool);
            }
        } else if ("preview".equals(session.origin.origin)
                || session.preview) {
            sb.append(I18n.t("s_build_origin_preview"));
        } else {
            sb.append(I18n.t("s_build_origin_manual"));
        }
        if (!session.origin.variant.isEmpty()) {
            sb.append(" · ").append(session.origin.variant);
        }
        sb.append(" · ").append(session.configVersionName)
                .append(" (").append(session.configVersionCode)
                .append(")");
        return sb.toString();
    }

    void apply(final BuildSession.Session session,
               final String event) {
        if (session == null || owner.project == null) return;
        if (!session.projectPath.equals(
                owner.project.dir.getAbsolutePath())) {
            return;
        }
        // Log/etapa em rajada: no maximo um apply a cada
        // 120ms, sempre com o estado mais novo da sessao.
        synchronized (this) {
            pendingSession = session;
            pendingEvent = event;
            long now = android.os.SystemClock.uptimeMillis();
            boolean urgent = "started".equals(event)
                    || "finished".equals(event);
            if (!urgent && now - lastApplyMs < 120) {
                if (applyPending) return;
                applyPending = true;
                owner.rootView.postDelayed(new Runnable() {
                    @Override public void run() {
                        flushPending();
                    }
                }, 120);
                return;
            }
            lastApplyMs = now;
        }
        owner.activity.postUi(new Runnable() {
            @Override public void run() {
                flushPending();
            }
        });
    }

    private void flushPending() {
        BuildSession.Session session;
        String event;
        synchronized (this) {
            session = pendingSession;
            event = pendingEvent;
            pendingSession = null;
            pendingEvent = null;
            applyPending = false;
            lastApplyMs =
                    android.os.SystemClock.uptimeMillis();
        }
        if (session != null) applyOnUi(session, event);
    }

    private void applyOnUi(BuildSession.Session session,
                           String event) {
        if (owner.project == null
                || !session.projectPath.equals(
                        owner.project.dir.getAbsolutePath())) {
            return;
        }
        boolean running = session.running();
        ProjectScreenBase.building = running;
        ProjectScreenBase.buildingProjectPath =
                running ? session.projectPath : null;
        // Buffer da tela = log da sessao (fonte unica).
        owner.buildLog.setLength(0);
        owner.buildLog.append(session.logText());
        if (owner.buildOriginView != null) {
            owner.buildOriginView.setText(
                    originLine(session));
            owner.buildOriginView.setVisibility(View.VISIBLE);
        }
        if (owner.buildProgressBox != null) {
            owner.buildProgressBox.setVisibility(
                    View.VISIBLE);
        }
        String step = session.step == null
                || session.step.isEmpty()
                ? I18n.t("s_ui_building") : session.step;
        if (!running) {
            step = "completed".equals(session.status)
                    ? I18n.t("s_build_done") + " · "
                            + versionLine(session)
                    : "cancelled".equals(session.status)
                            ? I18n.t("s_ui_build_cancelled")
                            : I18n.t("s_build_failed")
                                    + (session.error.isEmpty()
                                            ? "" : " · "
                                                    + session.error);
        }
        if (owner.stepView != null) {
            owner.stepView.setText(step);
        }
        if (owner.buildStepView != null) {
            owner.buildStepView.setText("● " + step);
        }
        if (owner.progress != null) {
            owner.progress.setPercent(running
                    ? Math.max(0.02f, session.progress)
                    : "completed".equals(session.status)
                            ? 1f : 0f);
        }
        owner.updateMainButton();
        if (owner.buildConsole != null) {
            owner.buildConsole.setSectionState(
                    com.opus.ui.core.SectionState.AUTO,
                    I18n.t("s346"));
            paintLog(session, "finished".equals(event)
                    || "started".equals(event));
        }
        if ("finished".equals(event)) {
            if ("completed".equals(session.status)
                    && !session.artifactPath.isEmpty()) {
                File artifact =
                        new File(session.artifactPath);
                if (artifact.isFile()) {
                    owner.lastApk = artifact;
                    if (owner.buildBuilt
                            && owner.installBox != null
                            && owner.installBox.getParent()
                                    != null) {
                        owner.buildInstallBox
                                .renderInstallBox(artifact);
                    }
                }
            }
            // Aviso so do build que ele nao tocou: manual
            // ja avisa no runner, preview avisa ao lancar.
            if ("mcp".equals(session.origin.origin)) {
                owner.activity.notice(
                        "completed".equals(session.status)
                                ? I18n.t("s_build_done")
                                        + " · "
                                        + versionLine(session)
                                : step);
            }
        }
    }

    static String versionLine(
            BuildSession.Session session) {
        String name = session.configVersionName;
        int code = session.configVersionCode;
        String sha = "";
        if (session.proof != null) {
            name = session.proof.optString("versionName",
                    name);
            code = session.proof.optInt("versionCode", code);
            sha = session.proof.optString("sha256", "");
        }
        return name + " (" + code + ")"
                + (sha.length() >= 12
                        ? " · sha256 " + sha.substring(0, 12)
                        : "");
    }

    /** Coalesce igual ao console: log grande nao congela. */
    private void paintLog(
            final BuildSession.Session session,
            boolean force) {
        long now = android.os.SystemClock.uptimeMillis();
        if (!force && now - lastPaintMs < 200) {
            if (!paintPending
                    && owner.buildConsole != null) {
                paintPending = true;
                owner.buildConsole.postDelayed(
                        new Runnable() {
                            @Override public void run() {
                                paintPending = false;
                                lastPaintMs = android.os
                                        .SystemClock
                                        .uptimeMillis();
                                if (owner.buildConsole
                                        != null) {
                                    owner.buildConsole
                                            .setLogText(session
                                                    .logText());
                                }
                            }
                        }, 200);
            }
            return;
        }
        lastPaintMs = now;
        if (owner.buildConsole != null) {
            owner.buildConsole.setLogText(session.logText());
        }
    }
}
