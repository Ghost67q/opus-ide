package com.opus.ide.screens.project;

import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import com.opus.engine.AndroidLogger;
import com.opus.engine.BuildEngine;
import com.opus.engine.Files;
import com.opus.engine.Models;
import com.opus.engine.Prefs;
import com.opus.engine.ProjectConfig;
import com.opus.engine.ProjectManager;
import com.opus.engine.Templates;
import com.opus.ui.core.I18n;
import com.opus.ui.components.ConsoleView;
import com.opus.ui.components.Dialogs;
import com.opus.ui.components.OpusProgress;
import com.opus.ui.theme.Theme;
import com.opus.ui.core.Ui;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import com.opus.ide.core.MainActivity;
import com.opus.ide.components.Widgets;
import com.opus.ui.core.UiStyle;
import com.opus.ui.core.UiLayout;
import com.opus.ui.core.UiText;
import com.opus.ui.core.UiButtons;
import com.opus.ui.core.UiRows;

/** Caixa de instalação e log do build. */
public final class BuildInstallBox {

    public final ProjectBuildTab host;

    public BuildInstallBox(ProjectBuildTab host) {
        this.host = host;
    }

    public String readSavedLog() {
        if (host.buildLog.length() > 0) return host.buildLog.toString();
        try {
            File log = AndroidLogger.buildLogFile(host.activity, host.project.dir);
            if (log.isFile()) {
                String text = Files.readText(log);
                return text.length() > 60000
                        ? text.substring(text.length() - 60000) : text;
            }
        } catch (Throwable ignored) {}
        // Sem log salvo: vazio de verdade, para o console ficar
        // compacto com o placeholder s359 (antes o placeholder
        // contava como log e expandia o console inteiro).
        return "";
    }

    public File existingApk() {
        if (host.project == null) return null;
        if (host.lastApk != null && host.lastApk.isFile()) return host.lastApk;
        File out = ProjectManager.projectOutputsDir(host.activity, host.project.dir);
        File named = new File(out,
                ProjectManager.sanitizeFolder(host.project.config.name) + ".apk");
        if (named.isFile()) return named;
        File app = new File(out, "app.apk");
        return app.isFile() ? app : null;
    }

    public void renderInstallBox(final File apk) {
        if (host.installBox == null) return;
        host.installBox.removeAllViews();
        if (apk == null) return;
        host.lastApk = apk;
        host.installBox.addView(UiLayout.spacer(host.activity, 16));
        host.installBox.addView(UiLayout.divider(host.activity));
        host.installBox.addView(UiLayout.spacer(host.activity, 14));
        host.installBox.addView(UiText.heading(host.activity, I18n.t("s_ui_apk_generated_2")));
        host.installBox.addView(UiLayout.spacer(host.activity, 4));
        host.installBox.addView(UiText.muted(host.activity, apk.getName() + " · "
                + Models.humanSize(apk.length()) + "\n" + apk.getAbsolutePath()));
        // Versao/data/hash e se e o codigo atual: prova
        // calculada fora da UI (hash+fingerprint), linha
        // entra quando pronta sem travar a aba.
        final TextView proofView = UiText.caption(
                host.activity, I18n.t("s_build_proof_checking"));
        host.installBox.addView(UiLayout.spacer(host.activity, 4));
        host.installBox.addView(proofView, UiLayout.matchWrap());
        final Models.ProjectInfo proofProject = host.project;
        final File proofApk = apk;
        new Thread(new Runnable() {
            @Override public void run() {
                final org.json.JSONObject proof =
                        com.opus.engine.build.ArtifactProof
                                .describe(host.activity,
                                        proofProject, proofApk);
                host.activity.postUi(new Runnable() {
                    @Override public void run() {
                        if (proofView.getParent() == null) {
                            return;
                        }
                        proofView.setText(proofLine(proof));
                    }
                });
            }
        }, "opus-artifact-proof").start();
        host.installBox.addView(UiLayout.spacer(host.activity, 12));

        String method = Prefs.installMethod(host.activity);
        String primaryLabel = Prefs.METHOD_SHIZUKU.equals(method)
                ? I18n.t("s360")
                : Prefs.METHOD_SESSION.equals(method)
                ? I18n.t("s361")
                : I18n.t("s362");
        Button install = UiButtons.primary(host.activity, primaryLabel, new View.OnClickListener() {
            @Override public void onClick(View v) {
                confirmReleaseInstall(new Runnable() {
                    @Override public void run() {
                        host.activity.installActions.installApk(apk);
                    }
                });
            }
        });
        host.installBox.addView(install, UiLayout.matchWrap());
        host.installBox.addView(UiLayout.spacer(host.activity, 10));
        host.installBox.addView(UiRows.switchRow(host.activity,
                I18n.t("s240"),
                I18n.t("s363"),
                Prefs.launchAfterInstall(host.activity),
                new UiRows.ToggleListener() {
                    @Override public void onToggle(boolean checked) {
                        Prefs.setLaunchAfterInstall(host.activity, checked);
                    }
                }));

        LinearLayout row = UiLayout.row(host.activity);
        Button shizuku = UiButtons.ghost(host.activity, "Shizuku", new View.OnClickListener() {
            @Override public void onClick(View v) {
                host.activity.installActions.installWithShizuku(apk, false);
            }
        });
        row.addView(shizuku, UiLayout.weight(1));
        Button session = UiButtons.ghost(host.activity, I18n.t("s666"),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        host.activity.installActions.installWithSession(apk);
                    }
                });
        LinearLayout.LayoutParams sessionParams = UiLayout.weight(1);
        UiLayout.withMargins(host.activity, sessionParams, 10, 0, 0, 0);
        row.addView(session, sessionParams);
        Widgets.addSpaced(host.activity, host.installBox, row, 10);

        LinearLayout row2 = UiLayout.row(host.activity);
        Button open = UiButtons.ghost(host.activity, I18n.t("s364"), new View.OnClickListener() {
            @Override public void onClick(View v) { host.activity.installActions.openApk(apk); }
        });
        row2.addView(open, UiLayout.weight(1));
        Button share = UiButtons.ghost(host.activity, I18n.t("s_explorer_share"), new View.OnClickListener() {
            @Override public void onClick(View v) { host.activity.installActions.shareApk(apk); }
        });
        LinearLayout.LayoutParams shareParams = UiLayout.weight(1);
        UiLayout.withMargins(host.activity, shareParams, 10, 0, 0, 0);
        row2.addView(share, shareParams);
        Widgets.addSpaced(host.activity, host.installBox, row2, 10);
    }

    /**
     * Release com APK preview system instalado: pergunta
     * se apaga o preview antes de instalar o final (sem
     * estrutura de hot reload). Debug nao pergunta.
     */
    void confirmReleaseInstall(final Runnable install) {
        if (host.project == null
                || host.project.config.isDebug()) {
            install.run();
            return;
        }
        final com.opus.engine.systempreview
                .SystemPreviewInfo info;
        try {
            info = com.opus.engine.systempreview
                    .SystemPreviewInfo.read(host.project);
        } catch (Exception e) {
            install.run();
            return;
        }
        if (!info.installed(host.activity)) {
            install.run();
            return;
        }
        Dialogs.decision(host.activity,
                I18n.t("s_preview_system_delete_title"),
                UiText.muted(host.activity,
                        I18n.t("s_preview_system_delete_sub")
                                + info.previewPackage),
                I18n.t("s_preview_system_delete_yes"),
                I18n.t("s_preview_system_delete_no"),
                new Runnable() {
                    @Override public void run() {
                        android.content.Intent delete =
                                new android.content.Intent(
                                        android.content.Intent
                                                .ACTION_DELETE,
                                        android.net.Uri.parse(
                                                "package:"
                                                + info.previewPackage));
                        host.activity.startActivity(delete);
                        install.run();
                    }
                },
                new Runnable() {
                    @Override public void run() {
                        install.run();
                    }
                });
    }

    /** Versao do APK + data + hash curto + atual/defasado. */
    static String proofLine(org.json.JSONObject proof) {
        if (proof == null) return "";
        StringBuilder sb = new StringBuilder();
        String version = proof.optString("versionName", "");
        if (!version.isEmpty()) {
            sb.append(version).append(" (")
                    .append(proof.optInt("versionCode", 0))
                    .append(") · ");
        }
        long builtAt = proof.optLong("builtAt", 0);
        if (builtAt > 0) {
            sb.append(new java.text.SimpleDateFormat(
                    "dd/MM HH:mm:ss", Locale.US)
                    .format(new java.util.Date(builtAt)));
        }
        String sha = proof.optString("sha256", "");
        if (sha.length() >= 12) {
            sb.append(" · sha256 ")
                    .append(sha.substring(0, 12));
        }
        String freshness = proof.optString("freshness", "");
        sb.append("\n").append(
                "current".equals(freshness)
                        ? I18n.t("s_build_current")
                        : "stale".equals(freshness)
                                ? I18n.t("s_build_stale")
                                : I18n.t("s_build_unknown"));
        if ("stale".equals(freshness)) {
            String newest = proof.optString(
                    "sourceNewestPath", "");
            if (!newest.isEmpty()) {
                sb.append(" · ").append(newest);
            }
        }
        if (proof.optBoolean("sourceChangedDuringBuild",
                false)) {
            sb.append("\n").append(
                    I18n.t("s_build_changed_during"));
        }
        return sb.toString();
    }

    /** Explicação simples do erro de build, para usuário leigo. */
    public String friendlyBuildError(Throwable t) {
        String message = MainActivity.messageOf(t);
        String lower = message == null ? "" : message.toLowerCase(java.util.Locale.US);
        if (lower.contains("failed resolution") || lower.contains("no static method")
                || lower.contains("noclassdef") || lower.contains("nosuchmethod")) {
            return I18n.t("s373")
                    + I18n.t("s374")
                    + I18n.t("s375");
        }
        if (lower.contains("aapt") || lower.contains("resource")
                || lower.contains("androidmanifest")) {
            return I18n.t("s376")
                    + I18n.t("s377")
                    + I18n.t("s_ui_in_res_or_in_the_manifest");
        }
        if (lower.contains("ecj") || lower.contains(".java")
                || lower.contains("error:") || lower.contains("cannot find symbol")) {
            return I18n.t("s378")
                    + I18n.t("s379");
        }
        if (lower.contains("network") || lower.contains("timeout")
                || lower.contains("unable to resolve host")
                || lower.contains("failed to download")) {
            return I18n.t("s380")
                    + I18n.t("s381");
        }
        if (lower.contains("outofmemory") || lower.contains("out of memory")) {
            return I18n.t("s382")
                    + I18n.t("s383");
        }
        return I18n.t("s384")
                + I18n.t("s385");
    }

    private long lastLogPaintMs;
    private boolean logPaintPending;

    private String lastTemplate = "";
    private int repeatCount;

    public void appendLog(String line, Models.ProjectInfo source) {
        if (line == null) return;
        // O motor ja loga "ERRO: ..." e relanca; a tela
        // logava de novo e o erro aparecia duas vezes.
        if (line.startsWith("ERRO: ")) {
            String current = host.buildLog.toString().trim();
            String first = line.split("\n")[0].trim();
            if (current.endsWith(line.trim())
                    || current.contains("\n" + first)
                    || current.startsWith(first)) {
                return;
            }
        }
        // Linha de progresso (\r) substitui a ultima SO se ela
        // tambem for progresso; nunca apaga linha de erro.
        if (line.startsWith("\r")) {
            String replacement = line.substring(1);
            int cut = host.buildLog.lastIndexOf("\n");
            String last = host.buildLog.substring(
                    cut >= 0 ? cut + 1 : 0).trim();
            boolean progress = last.startsWith("compilando ")
                    || last.startsWith("baixando ")
                    || last.startsWith("compilação interrompida");
            if (progress || last.isEmpty()) {
                host.buildLog.setLength(cut >= 0 ? cut + 1 : 0);
            } else if (host.buildLog.length() > 0) {
                host.buildLog.append('\n');
            }
            host.buildLog.append(replacement);
            lastTemplate = templateOf(replacement);
            repeatCount = 1;
        } else {
            // Mesma linha repetida (so numero muda): contador
            // na mesma linha, sem poluir o console.
            String template = templateOf(line);
            if (template.equals(lastTemplate)
                    && host.buildLog.length() > 0) {
                repeatCount++;
                int cut = host.buildLog.lastIndexOf("\n");
                host.buildLog.setLength(cut >= 0 ? cut + 1 : 0);
                host.buildLog.append(line).append(" (x")
                        .append(repeatCount).append(")");
            } else {
                lastTemplate = template;
                repeatCount = 1;
                if (host.buildLog.length() > 0) {
                    host.buildLog.append('\n');
                }
                host.buildLog.append(line);
            }
        }
        if (host.buildLog.length() > 100000) {
            host.buildLog.delete(0, host.buildLog.length() - 100000);
        }
        if (!host.sameProject(source) || host.buildConsole == null) return;
        // Coalesce: redesenhar o log inteiro a cada linha
        // congela a interface em etapa pesada (libs/kapt/dex).
        long now = android.os.SystemClock.uptimeMillis();
        if (now - lastLogPaintMs < 200) {
            if (!logPaintPending) {
                logPaintPending = true;
                host.buildConsole.postDelayed(new Runnable() {
                    @Override public void run() {
                        logPaintPending = false;
                        lastLogPaintMs =
                                android.os.SystemClock.uptimeMillis();
                        if (host.buildConsole != null) {
                            host.buildConsole.setLogText(
                                    host.buildLog.toString());
                        }
                    }
                }, 200);
            }
            return;
        }
        lastLogPaintMs = now;
        host.buildConsole.setLogText(host.buildLog.toString());
    }

    private static String templateOf(String line) {
        return line.replaceAll("[0-9]+", "#");
    }

    // ---------- logger ----------

}
