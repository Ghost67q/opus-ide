package com.opus.ide.screens.project;

import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.opus.engine.DebugInjector;
import com.opus.engine.Models;
import com.opus.engine.Prefs;
import com.opus.ide.components.Widgets;
import com.opus.ide.core.MainActivity;
import com.opus.ui.components.ConsoleView;
import com.opus.ui.components.Dialogs;
import com.opus.ui.core.I18n;
import com.opus.ui.core.UiButtons;
import com.opus.ui.core.UiLayout;
import com.opus.ui.core.UiRows;
import com.opus.ui.core.Ui;
import com.opus.ui.core.UiStyle;
import com.opus.ui.core.UiText;
import com.opus.ui.theme.Theme;

import java.util.Properties;

/**
 * Aba Logger: controla a ferramenta de debug injetada no app
 * (preview sandbox ou APK instalado) pelo canal local de
 * arquivos. Sem logcat, sem Shizuku.
 */
public abstract class ProjectLoggerTab extends ProjectBuildTab {

    public ProjectLoggerTab(MainActivity activity) { super(activity); }

    public void renderLogger() {
        boolean debug = project.config.isDebug();
        LinearLayout card = Widgets.section(activity,
                I18n.t("s_debug_title"),
                project.config.packageName + " · "
                        + project.config.buildModeLabel());
        debugStatusView = UiText.caption(activity, debug
                ? I18n.t("s_debug_waiting")
                : I18n.t("s_debug_release"));
        card.addView(debugStatusView);
        debugMetricsView = UiText.caption(activity, debug
                ? I18n.t("s_debug_metrics_none")
                : I18n.t("s_debug_release_hint"));
        card.addView(UiLayout.spacer(activity, 4));
        card.addView(debugMetricsView);

        if (debug) {
            card.addView(UiLayout.spacer(activity, 10));
            card.addView(UiRows.switchRow(activity,
                    I18n.t("s_debug_collect"),
                    I18n.t("s_debug_collect_desc"),
                    Prefs.debugCollect(activity),
                    new UiRows.ToggleListener() {
                        @Override public void onToggle(boolean v) {
                            Prefs.setDebugCollect(activity, v);
                            applyDebugControl();
                        }
                    }), UiLayout.matchWrap());
            card.addView(UiRows.switchRow(activity,
                    I18n.t("s_debug_pause"),
                    I18n.t("s_debug_pause_desc"),
                    Prefs.debugPaused(activity),
                    new UiRows.ToggleListener() {
                        @Override public void onToggle(boolean v) {
                            Prefs.setDebugPaused(activity, v);
                            applyDebugControl();
                        }
                    }), UiLayout.matchWrap());
            card.addView(UiLayout.spacer(activity, 8));
            card.addView(Widgets.labeled(activity,
                    I18n.t("s_debug_level"),
                    Widgets.chipChoice(activity,
                            new String[]{"Debug", "Info", I18n.t("s_ui_warning"), I18n.t("s_ui_error_2")},
                            new String[]{"D", "I", "W", "E"},
                            Prefs.debugLevel(activity),
                            new Widgets.ChoiceListener() {
                                @Override public void onChoice(String value) {
                                    Prefs.setDebugLevel(activity, value);
                                    applyDebugControl();
                                    showDebugEvents();
                                }
                            })), UiLayout.matchWrap());
            card.addView(UiLayout.spacer(activity, 10));
            loggerSearch = UiRows.input(activity, I18n.t("s390"), true);
            loggerSearch.setText(loggerQuery);
            card.addView(loggerSearch, UiLayout.matchWrap());
            card.addView(UiLayout.spacer(activity, 12));
            loggerConsole = new ConsoleView(activity, "Logger");
            loggerConsole.setOnClearListener(new Runnable() {
                @Override public void run() {
                    clearDebugEvents();
                }
            });
            loggerConsole.setSectionState(
                    com.opus.ui.core.SectionState.AUTO, "console-logger");
            loggerConsole.setLogText(I18n.t("s_debug_empty"));
            card.addView(loggerConsole, UiLayout.matchWrap());
            LinearLayout buttons = UiLayout.row(activity);
            Button crash = UiButtons.ghost(activity,
                    I18n.t("s_debug_crash"), new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            showLastCrash();
                        }
                    });
            buttons.addView(crash, UiLayout.weight(1));
            Button clear = UiButtons.danger(activity,
                    I18n.t("s_debug_clear"), new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            clearDebugEvents();
                        }
                    });
            LinearLayout.LayoutParams clearParams = UiLayout.weight(1);
            UiLayout.withMargins(activity, clearParams, 10, 0, 0, 0);
            buttons.addView(clear, clearParams);
            Widgets.addSpaced(activity, card, buttons, 12);
            loggerSearch.addTextChangedListener(new TextWatcher() {
                private int token;
                @Override public void beforeTextChanged(
                        CharSequence s, int a, int b, int c) {}
                @Override public void onTextChanged(
                        CharSequence s, int a, int b, int c) {}
                @Override public void afterTextChanged(Editable s) {
                    loggerQuery = s.toString();
                    final int current = ++token;
                    loggerSearch.postDelayed(new Runnable() {
                        @Override public void run() {
                            if (current == token) showDebugEvents();
                        }
                    }, 250);
                }
            });
        } else {
            DebugInjector.Snapshot snap = DebugInjector.snapshot(
                    activity, project.dir, project.config.packageName);
            if (snap.crash != null) {
                Widgets.addSpaced(activity, card, UiButtons.ghost(
                        activity, I18n.t("s_debug_crash"),
                        new View.OnClickListener() {
                            @Override public void onClick(View v) {
                                showLastCrash();
                            }
                        }), 12);
            }
        }
        loggerBox.addView(card, UiLayout.matchWrap());
        loggerBox.addView(UiLayout.spacer(activity, 14));
        loggerBox.addView(modulesCard(debug), UiLayout.matchWrap());
        if (debug) {
            applyDebugControl();
            onLoggerShown();
        }
    }

    private LinearLayout modulesCard(boolean debug) {
        LinearLayout card = Widgets.section(activity,
                I18n.t("s_debug_modules"),
                I18n.t(debug ? "s_debug_modules_desc"
                        : "s_debug_modules_next"));
        card.addView(moduleRow(I18n.t("s_debug_log"),
                I18n.t("s_debug_log_desc"), Prefs.debugLog(activity), 0));
        card.addView(moduleRow(I18n.t("s_debug_lifecycle"),
                I18n.t("s_debug_lifecycle_desc"),
                Prefs.debugLifecycle(activity), 1));
        card.addView(moduleRow(I18n.t("s_debug_perf"),
                I18n.t("s_debug_perf_desc"), Prefs.debugPerf(activity), 2));
        card.addView(moduleRow(I18n.t("s_debug_dialog"),
                I18n.t("s_debug_dialog_desc"),
                Prefs.debugDialog(activity), 3));
        return card;
    }

    private View moduleRow(String title, String desc, boolean value,
                           final int which) {
        return UiRows.switchRow(activity, title, desc, value,
                new UiRows.ToggleListener() {
                    @Override public void onToggle(boolean v) {
                        if (which == 0) Prefs.setDebugLog(activity, v);
                        else if (which == 1) {
                            Prefs.setDebugLifecycle(activity, v);
                        } else if (which == 2) {
                            Prefs.setDebugPerf(activity, v);
                        } else {
                            Prefs.setDebugDialog(activity, v);
                        }
                        applyDebugControl();
                    }
                });
    }

    /** Grava o controle no canal do app (preview e instalado). */
    public void applyDebugControl() {
        if (project == null) return;
        final Models.ProjectInfo target = project;
        activity.runAsync(new Runnable() {
            @Override public void run() {
                DebugInjector.writeControl(activity, target.dir,
                        target.config.packageName,
                        Prefs.debugCollect(activity),
                        Prefs.debugPaused(activity),
                        Prefs.debugLevel(activity),
                        Prefs.debugLog(activity),
                        Prefs.debugLifecycle(activity),
                        Prefs.debugPerf(activity),
                        Prefs.debugDialog(activity),
                        Prefs.debugClearSeq(activity));
            }
        });
    }

    private void clearDebugEvents() {
        if (project == null) return;
        Prefs.bumpDebugClearSeq(activity);
        applyDebugControl();
        final Models.ProjectInfo target = project;
        activity.runAsync(new Runnable() {
            @Override public void run() {
                // Limpar a aba Logger limpa so a fonte app
                // (eventos do debug). Build/ide tem limpeza
                // propria (console do build, configuracoes):
                // antes limpar aqui apagava o log do build
                // junto, sem o usuario pedir.
                DebugInjector.clearEvents(activity, target.dir,
                        target.config.packageName);
            }
        });
        lastDebugRaw = "";
        if (loggerConsole != null) {
            loggerConsole.setLogText(I18n.t("s_debug_empty"));
        }
    }

    @Override public void onLoggerShown() {
        if (project == null || !project.config.isDebug()) return;
        if (!debugPolling) {
            debugPolling = true;
            pollDebug();
        }
    }

    /** Estado vivo: relê o canal a cada 1s com a aba aberta. */
    private void pollDebug() {
        if (!debugPolling || project == null) return;
        if (tab != TAB_LOGGER || debugInFlight) {
            scheduleDebugPoll();
            return;
        }
        debugInFlight = true;
        final Models.ProjectInfo target = project;
        activity.runAsync(new Runnable() {
            @Override public void run() {
                final DebugInjector.Snapshot snap =
                        DebugInjector.snapshot(activity, target.dir,
                                target.config.packageName);
                activity.postUi(new Runnable() {
                    @Override public void run() {
                        debugInFlight = false;
                        if (!sameProject(target)) return;
                        showSnapshot(snap);
                        scheduleDebugPoll();
                    }
                });
            }
        });
    }

    private void scheduleDebugPoll() {
        if (!debugPolling || loggerBox == null) return;
        loggerBox.postDelayed(new Runnable() {
            @Override public void run() { pollDebug(); }
        }, 1000);
    }

    private void showSnapshot(DebugInjector.Snapshot snap) {
        if (debugStatusView != null) {
            if (snap.running) {
                String source = "preview".equals(snap.source)
                        ? I18n.t("s_debug_source_preview")
                        : I18n.t("s_debug_source_installed");
                debugStatusView.setText("● "
                        + I18n.t("s_debug_running") + " · " + source
                        + " · " + project.config.packageName
                        + (snap.sessionId == null ? ""
                                : " · " + snap.sessionId));
            } else {
                debugStatusView.setText(I18n.t("s_debug_stopped"));
            }
        }
        if (debugMetricsView != null) {
            debugMetricsView.setText(metricsText(snap.state));
        }
        if (snap.events != null && !snap.events.equals(lastDebugRaw)) {
            lastDebugRaw = snap.events;
            showDebugEvents();
        }
    }

    private String metricsText(Properties state) {
        if (state == null) return I18n.t("s_debug_metrics_none");
        long uptime = 0;
        try {
            uptime = Long.parseLong(state.getProperty("uptimeMs", "0"));
        } catch (Throwable ignored) {}
        long seconds = uptime / 1000;
        String up = seconds >= 60
                ? (seconds / 60) + "m" + (seconds % 60) + "s"
                : seconds + "s";
        return I18n.t("s_debug_uptime") + " " + up
                + " · " + I18n.t("s_debug_mem") + " "
                + state.getProperty("memUsedMb", "?") + "/"
                + state.getProperty("memMaxMb", "?") + " MB"
                + " · " + I18n.t("s_debug_threads") + " "
                + state.getProperty("threads", "?")
                + " · FPS " + state.getProperty("fps", "?")
                + " · " + state.getProperty("version", "");
    }

    public void showDebugEvents() {
        if (loggerConsole == null) return;
        String text = DebugInjector.filterEvents(lastDebugRaw,
                Prefs.debugLevel(activity), loggerQuery,
                Math.max(100, Prefs.loggerMaxLines(activity)));
        loggerConsole.setLogText(text.trim().isEmpty()
                ? I18n.t("s_debug_empty") : text);
    }

    public void showLastCrash() {
        DebugInjector.Snapshot snap = DebugInjector.snapshot(
                activity, project.dir, project.config.packageName);
        if (snap.crash == null) {
            activity.notice(I18n.t("s_debug_no_crash"));
            return;
        }
        Dialogs.crash(activity, snap.crash);
    }

    /**
     * Linha do tempo MCP deste projeto (histórico persistente).
     * Viva pelo listener/poll da ProjectScreenBase — sem botão
     * de atualizar. O project gravado pode vir como caminho
     * absoluto, nome ou pasta (formatos que o resolveProject
     * aceita): filtra aceitando todos, não só o absoluto.
     */
    public void renderMcpActivity() {
        if (project == null) return;
        final int scrollY = mcpScroll instanceof android.widget.ScrollView
                ? ((android.widget.ScrollView) mcpScroll).getScrollY() : 0;
        mcpBox.removeAllViews();
        LinearLayout card = Widgets.section(activity, I18n.t("s_ui_mcp_activity"),
                I18n.t("s396"));
        com.opus.engine.mcp.McpManager manager =
                com.opus.engine.mcp.McpManager.get(activity);
        card.addView(UiText.caption(activity, manager.isRunning()
                ? I18n.t("s_ui_mcp_server_running_at") + manager.address()
                        + " · " + manager.clients().size() + I18n.t("s_ui_client_s")
                : I18n.t("s397")));
        card.addView(UiLayout.spacer(activity, 10));
        com.opus.ui.components.ExpandableBox box = new com.opus.ui.components.ExpandableBox(
                activity, I18n.t("s_ui_timeline"),
                I18n.t("s398"));
        box.setMaxHeightDp(320);
        box.setSectionState(com.opus.ui.core.SectionState.USER, "mcp-timeline");
        card.addView(box, UiLayout.matchWrap());
        LinearLayout list = box.content();
        java.util.List<org.json.JSONObject> history =
                new java.util.ArrayList<org.json.JSONObject>();
        for (org.json.JSONObject entry
                : manager.history("", "", 200)) {
            if (history.size() >= 50) break;
            if (mcpHistoryMatchesProject(
                    entry.optString("project"))) {
                history.add(entry);
            }
        }
        box.setHasContent(!history.isEmpty());
        if (history.isEmpty()) {
            list.addView(UiText.muted(activity,
                    I18n.t("s399")
                            + I18n.t("s400")
                            + I18n.t("s_ui_here_shows_up_in_this_timeline")));
        }
        for (final org.json.JSONObject entry : history) {
            LinearLayout row = UiLayout.column(activity);
            row.setClickable(true);
            UiLayout.padding(activity, row, 10, 10, 10, 10);
            Ui.Style style = UiStyle.styleOf(row);
            style.bgRole = Theme.ROLE_SURFACE_2;
            style.radiusDp = 14;
            style.ripple = true;
            UiStyle.applyStyle(row);
            String status = entry.optString("status");
            String label = "completed".equals(status) ? I18n.t("s401")
                    : "failed".equals(status) ? I18n.t("s_ui_failed")
                    : "awaiting_confirmation".equals(status)
                            ? I18n.t("s402")
                    : "blocked".equals(status) ? I18n.t("s_ui_blocked") : status;
            row.addView(UiText.text(activity,
                    entry.optString("client") + " · "
                            + entry.optString("tool"),
                    14, Theme.TEXT, true));
            row.addView(UiText.caption(activity, label + " · "
                    + new java.text.SimpleDateFormat("dd/MM HH:mm:ss",
                            java.util.Locale.US)
                            .format(new java.util.Date(entry.optLong("at")))
                    + " · " + entry.optLong("durationMs") + "ms"));
            row.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    Dialogs.info(activity, entry.optString("tool"),
                            UiText.muted(activity,
                                    I18n.t("s_ui_client") + entry.optString("client")
                                            + I18n.t("s_ui_status")
                                            + entry.optString("status")
                                            + I18n.t("s_ui_arguments")
                                            + entry.optString("args")
                                            + I18n.t("s_ui_result")
                                            + entry.optString("result")),
                            I18n.t("s293"));
                }
            });
            Widgets.addSpaced(activity, list, row, 8);
        }
        mcpBox.addView(card, UiLayout.matchWrap());
        UiStyle.applyTheme(mcpBox);
        if (scrollY > 0
                && mcpScroll instanceof android.widget.ScrollView) {
            final android.widget.ScrollView scroll =
                    (android.widget.ScrollView) mcpScroll;
            scroll.post(new Runnable() {
                @Override public void run() {
                    scroll.scrollTo(0, scrollY);
                }
            });
        }
    }

    private boolean mcpHistoryMatchesProject(String recorded) {
        if (recorded == null || project == null) return false;
        String value = recorded.trim();
        while (value.length() > 1 && value.endsWith("/")) {
            value = value.substring(0, value.length() - 1);
        }
        if (value.isEmpty()) return false;
        if (value.equals(project.dir.getAbsolutePath())
                || value.equals(project.config.name)
                || value.equals(project.dir.getName())) {
            return true;
        }
        try {
            return new java.io.File(value).getCanonicalPath()
                    .equals(project.dir.getCanonicalPath());
        } catch (Throwable ignored) {
            return false;
        }
    }

    // loadProjectLog saiu: sem chamador e misturava
    // build+ide num console so. Leitura por fonte:
    // LogReader (engine) / AndroidLogger.readBuildLog e
    // readIdeLog separados.
}
