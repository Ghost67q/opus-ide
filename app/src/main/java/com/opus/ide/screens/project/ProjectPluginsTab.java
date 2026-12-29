package com.opus.ide.screens.project;

import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.opus.engine.plugin.PluginInfo;
import com.opus.engine.plugin.PluginRuntime;
import com.opus.ide.components.PluginWidgets;
import com.opus.ide.core.MainActivity;
import com.opus.ide.plugins.PluginManager;
import com.opus.ui.core.I18n;
import com.opus.ui.core.UiLayout;
import com.opus.ui.core.UiStyle;
import com.opus.ui.core.UiText;
import com.opus.ui.theme.Theme;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Aba Plugins do projeto (só aparece com plugins ativados
 * no projeto): lista os plugins ativos e abre a UI do
 * plugin escolhido num ÚNICO WebView compartilhado por
 * todos — nunca um por plugin.
 *
 * Esta classe orquestra a aba e guarda o estado (seleção,
 * HTML/log por plugin, feedback de comando); as peças
 * moram em PluginChipsBar (chips), PluginCommandsPalette
 * (comandos declarados) e PluginWebViewHost (o WebView
 * sem internet, desativado por completo fora da aba).
 */
public abstract class ProjectPluginsTab
        extends ProjectConsoleTab {

    private final PluginChipsBar chipsBar;
    private final PluginCommandsPalette commandsPalette;
    private final PluginWebViewHost webViewHost;

    private LinearLayout pluginsListBox;
    private LinearLayout pluginsCommandsBox;
    private TextView pluginsStateView;
    private String commandFeedback = "";
    private FrameLayout pluginsWebBox;
    private boolean pluginsTabActive;
    private String selectedPluginId;
    private final Map<String, String> htmlByPlugin =
            new HashMap<String, String>();
    private final Map<String, String> lastLogByPlugin =
            new HashMap<String, String>();
    private final Set<String> heavyWarned =
            new HashSet<String>();

    public ProjectPluginsTab(MainActivity activity) {
        super(activity);
        chipsBar = new PluginChipsBar(activity,
                new PluginChipsBar.OnSelect() {
                    @Override public void onSelect(
                            PluginInfo info) {
                        selectPlugin(info);
                    }
                });
        commandsPalette = new PluginCommandsPalette(
                activity,
                new PluginCommandsPalette.Listener() {
                    @Override public void setFeedback(
                            String feedback) {
                        commandFeedback = feedback;
                    }
                    @Override public void updateState() {
                        updatePluginsState();
                    }
                    @Override public void refresh() {
                        renderPluginList();
                        renderCommands();
                        updatePluginsState();
                    }
                });
        webViewHost = new PluginWebViewHost(activity,
                new PluginWebViewHost.Listener() {
                    @Override public String
                            selectedPluginId() {
                        return selectedPluginId;
                    }
                    @Override public void sendUiMessage(
                            String pluginId,
                            String message) {
                        manager().sendUiMessage(pluginId,
                                message);
                    }
                });
        PluginManager.get(activity).setUiListener(
                new PluginRuntime.Listener() {
                    @Override public void onUiHtml(
                            String pluginId, String html) {
                        onPluginUiHtml(pluginId, html);
                    }
                    @Override public void onUiMessage(
                            String pluginId, String message) {
                        onPluginUiMessage(pluginId, message);
                    }
                    @Override public void onLog(
                            String pluginId, String line) {
                        onPluginLog(pluginId, line);
                    }
                    @Override public void onHeavyUse(
                            String pluginId, long cpuMs) {
                        onPluginHeavyUse(pluginId, cpuMs);
                    }
                    @Override public void onExit(
                            String pluginId, int exitCode,
                            String error) {
                        onPluginExit(pluginId, exitCode,
                                error);
                    }
                });
        // Estado ao vivo nos chips/comandos, sem sair da aba.
        PluginManager.get(activity).setStateListener(
                "plugins-tab",
                new PluginRuntime.StateListener() {
            @Override public void onState(String pluginId,
                    String state) {
                if (!pluginsTabActive) return;
                activity.postUi(new Runnable() {
                    @Override public void run() {
                        if (!pluginsTabActive) return;
                        renderPluginList();
                        renderCommands();
                    }
                });
            }
        });
    }

    private PluginManager manager() {
        return PluginManager.get(activity);
    }

    // ---------- montagem da aba ----------

    @Override
    void renderPlugins() {
        pluginsBox.removeAllViews();
        pluginsListBox = UiLayout.column(activity);
        pluginsBox.addView(pluginsListBox,
                UiLayout.matchWrap());
        pluginsCommandsBox = UiLayout.column(activity);
        pluginsBox.addView(pluginsCommandsBox,
                UiLayout.matchWrap());
        pluginsBox.addView(UiLayout.spacer(activity, 10));
        pluginsStateView = UiText.muted(activity, "");
        pluginsBox.addView(pluginsStateView,
                UiLayout.matchWrap());
        pluginsBox.addView(UiLayout.spacer(activity, 10));
        pluginsWebBox = new FrameLayout(activity);
        UiStyle.tagBackground(pluginsWebBox,
                Theme.ROLE_SURFACE, 14, Theme.ROLE_STROKE);
        pluginsBox.addView(pluginsWebBox,
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        0, 1f));
        renderPluginList();
        renderCommands();
        updatePluginsState();
        if (pluginsTabActive) showSelectedUi();
    }

    private List<PluginInfo> activePlugins() {
        try {
            return manager().store().list();
        } catch (Throwable t) {
            return null;
        }
    }

    private void renderPluginList() {
        if (pluginsListBox == null) return;
        chipsBar.render(pluginsListBox, manager(),
                activePlugins(), selectedPluginId);
    }

    private void renderCommands() {
        if (pluginsCommandsBox == null) return;
        commandsPalette.render(pluginsCommandsBox);
    }

    private void selectPlugin(PluginInfo info) {
        commandFeedback = "";
        String id = PluginWidgets.idOf(info);
        if (!PluginWidgets.hasUi(info)) {
            selectedPluginId = null;
            webViewHost.deactivate();
            if (pluginsStateView != null) {
                pluginsStateView.setText(
                        PluginWidgets.nameOf(info) + " · "
                                + I18n.t("s_plugin_no_ui"));
            }
            renderPluginList();
            return;
        }
        selectedPluginId = id;
        renderPluginList();
        updatePluginsState();
        if (pluginsTabActive) showSelectedUi();
    }

    private PluginInfo selectedInfo() {
        if (selectedPluginId == null) return null;
        try {
            return manager().store().get(selectedPluginId);
        } catch (Throwable t) {
            return null;
        }
    }

    private void updatePluginsState() {
        if (pluginsStateView == null) return;
        if (!commandFeedback.isEmpty()) {
            pluginsStateView.setText(commandFeedback);
            return;
        }
        PluginInfo info = selectedInfo();
        if (info == null) {
            pluginsStateView.setText(
                    I18n.t("s_plugin_select_ui"));
            return;
        }
        String log = lastLogByPlugin.get(selectedPluginId);
        if (log != null && !log.trim().isEmpty()) {
            pluginsStateView.setText(log.trim());
            return;
        }
        pluginsStateView.setText(
                htmlByPlugin.containsKey(selectedPluginId)
                        ? PluginWidgets.nameOf(info)
                        : I18n.t("s_plugin_waiting_ui"));
    }

    // ---------- WebView único ----------

    private void showSelectedUi() {
        if (pluginsWebBox == null
                || selectedPluginId == null) {
            return;
        }
        String html = htmlByPlugin.get(selectedPluginId);
        if (html == null) {
            updatePluginsState();
            return;
        }
        webViewHost.show(pluginsWebBox, selectedPluginId,
                html);
        updatePluginsState();
    }

    @Override
    void onPluginsHidden() {
        pluginsTabActive = false;
        webViewHost.deactivate();
    }

    @Override
    void onPluginsShown() {
        pluginsTabActive = true;
        if (pluginsListBox == null) {
            renderPlugins();
            return;
        }
        renderPluginList();
        renderCommands();
        // Sem seleção, abre o primeiro plugin com UI.
        if (selectedPluginId == null) {
            List<PluginInfo> plugins = activePlugins();
            if (plugins != null) {
                for (PluginInfo info : plugins) {
                    if (PluginWidgets.hasUi(info)
                            && !info.blocked) {
                        selectedPluginId =
                                PluginWidgets.idOf(info);
                        renderPluginList();
                        break;
                    }
                }
            }
        }
        updatePluginsState();
        showSelectedUi();
    }

    @Override
    void resetPlugins() {
        pluginsTabActive = false;
        selectedPluginId = null;
        commandFeedback = "";
        htmlByPlugin.clear();
        lastLogByPlugin.clear();
        heavyWarned.clear();
        webViewHost.deactivate();
    }

    // ---------- eventos do motor ----------

    private void onPluginUiHtml(final String pluginId,
                                final String html) {
        if (pluginId == null || html == null) return;
        activity.postUi(new Runnable() {
            @Override public void run() {
                htmlByPlugin.put(pluginId, html);
                if (selectedPluginId == null
                        && pluginsTabActive) {
                    selectedPluginId = pluginId;
                    renderPluginList();
                }
                if (pluginsTabActive
                        && pluginId.equals(
                                selectedPluginId)) {
                    // HTML novo do plugin aberto recarrega.
                    webViewHost.invalidateLoaded();
                    showSelectedUi();
                }
            }
        });
    }

    private void onPluginUiMessage(final String pluginId,
                                   final String message) {
        if (pluginId == null || message == null) return;
        activity.postUi(new Runnable() {
            @Override public void run() {
                if (!pluginsTabActive
                        || !pluginId.equals(
                                selectedPluginId)) {
                    return;
                }
                webViewHost.deliverMessage(message);
            }
        });
    }

    private void onPluginLog(final String pluginId,
                             final String line) {
        if (pluginId == null || line == null) return;
        activity.postUi(new Runnable() {
            @Override public void run() {
                lastLogByPlugin.put(pluginId, line);
                if (pluginsTabActive
                        && pluginId.equals(
                                selectedPluginId)) {
                    updatePluginsState();
                }
            }
        });
    }

    private void onPluginHeavyUse(final String pluginId,
                                  final long cpuMs) {
        final String detail = cpuMs > 0
                ? "CPU: " + (cpuMs / 1000) + "s" : "";
        if (pluginId == null) return;
        activity.postUi(new Runnable() {
            @Override public void run() {
                // Um aviso por plugin até ele sair/ser
                // tratado; repetir a cada medição vira spam.
                if (!heavyWarned.add(pluginId)) return;
                PluginInfo info = null;
                try {
                    info = manager().store().get(pluginId);
                } catch (Throwable ignored) {}
                if (info == null) return;
                PluginWidgets.showHeavyWarning(activity,
                        info, detail, new Runnable() {
                            @Override public void run() {
                                heavyWarned.remove(pluginId);
                                if (pluginId.equals(
                                        selectedPluginId)) {
                                    selectedPluginId = null;
                                    webViewHost.deactivate();
                                }
                                if (pluginsTabActive) {
                                    renderPluginList();
                                    updatePluginsState();
                                }
                            }
                        });
            }
        });
    }

    private void onPluginExit(final String pluginId,
                              int exitCode,
                              final String error) {
        if (pluginId == null) return;
        activity.postUi(new Runnable() {
            @Override public void run() {
                heavyWarned.remove(pluginId);
                if (error != null
                        && !error.trim().isEmpty()) {
                    lastLogByPlugin.put(pluginId,
                            error.trim());
                }
                if (pluginsTabActive) {
                    renderPluginList();
                    updatePluginsState();
                }
            }
        });
    }
}
