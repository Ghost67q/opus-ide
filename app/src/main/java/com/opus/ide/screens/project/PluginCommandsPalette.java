package com.opus.ide.screens.project;

import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;

import com.opus.ide.core.MainActivity;
import com.opus.ide.plugins.PluginManager;
import com.opus.ui.core.I18n;
import com.opus.ui.core.UiButtons;
import com.opus.ui.core.UiLayout;
import com.opus.ui.core.UiStyle;
import com.opus.ui.core.UiText;

/**
 * Paleta de comandos da aba Plugins: comandos declarados
 * em contributes.commands (tocar inicia o plugin antes),
 * executados fora da UI com retorno/erro no estado da aba
 * via Listener.
 */
final class PluginCommandsPalette {

    interface Listener {
        void setFeedback(String feedback);
        void updateState();
        void refresh();
    }

    private final MainActivity activity;
    private final Listener listener;

    PluginCommandsPalette(MainActivity activity,
                          Listener listener) {
        this.activity = activity;
        this.listener = listener;
    }

    /**
     * Paleta de comandos na aba: rodando + declarados em
     * contributes.commands (tocar inicia o plugin antes).
     * Executa fora da UI, com retorno/erro no estado.
     */
    void render(LinearLayout box) {
        box.removeAllViews();
        java.util.List<PluginManager.CommandEntry> commands;
        try {
            commands = PluginManager.get(activity)
                    .listCommands();
        } catch (Throwable t) {
            commands = null;
        }
        if (commands == null || commands.isEmpty()) return;
        box.addView(
                UiLayout.spacer(activity, 10));
        box.addView(UiText.sectionLabel(
                activity, I18n.t("s_plugin_commands")));
        for (final PluginManager.CommandEntry command
                : commands) {
            String label = command.title;
            String detail = command.pluginName == null
                    ? "" : command.pluginName;
            if (command.category != null
                    && !command.category.isEmpty()) {
                detail += (detail.isEmpty() ? "" : " · ")
                        + command.category;
            }
            if (!command.running) {
                detail += (detail.isEmpty() ? "" : " · ")
                        + I18n.t("s_plugin_command_starts");
            }
            if (!detail.isEmpty()) {
                label += " · " + detail;
            }
            Button button = UiButtons.ghost(activity, label,
                    new View.OnClickListener() {
                        @Override public void onClick(
                                View v) {
                            invokeCommand(command);
                        }
                    });
            box.addView(button,
                    UiLayout.matchWrap());
            box.addView(
                    UiLayout.spacer(activity, 6));
        }
        UiStyle.applyTheme(box);
    }

    private void invokeCommand(
            final PluginManager.CommandEntry command) {
        listener.setFeedback(command.title + "…");
        listener.updateState();
        PluginManager.get(activity).invokeCommandAsync(
                command,
                new PluginManager.CommandCallback() {
            @Override public void onResult(
                    PluginManager.CommandEntry done,
                    Object value) {
                String result = value == null ? ""
                        : String.valueOf(value).trim();
                if (result.length() > 200) {
                    result = result.substring(0, 200) + "…";
                }
                String feedback = result.isEmpty()
                        ? I18n.t("s_plugin_command_done")
                                .replace("{0}", done.title)
                        : done.title + ": " + result;
                listener.setFeedback(feedback);
                activity.notice(feedback);
                listener.refresh();
            }

            @Override public void onError(
                    PluginManager.CommandEntry done,
                    String error) {
                String feedback = I18n.t(
                        "s_plugin_command_error")
                        .replace("{0}", done.title)
                        + " " + (error == null ? "" : error);
                listener.setFeedback(feedback);
                activity.notice(feedback);
                listener.refresh();
            }
        });
    }

}
