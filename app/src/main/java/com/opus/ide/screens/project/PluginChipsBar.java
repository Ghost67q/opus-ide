package com.opus.ide.screens.project;

import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;

import com.opus.engine.plugin.PluginInfo;
import com.opus.ide.components.PluginWidgets;
import com.opus.ide.core.MainActivity;
import com.opus.ide.plugins.PluginManager;
import com.opus.ui.core.I18n;
import com.opus.ui.core.UiButtons;
import com.opus.ui.core.UiLayout;
import com.opus.ui.core.UiStyle;
import com.opus.ui.core.UiText;

import org.json.JSONObject;

import java.util.List;

/**
 * Chips horizontais da aba Plugins: um por plugin ativo,
 * com o título do painel quando ele declara painel com UI
 * real. Tocar num chip avisa a aba, que abre a UI do
 * plugin no WebView compartilhado.
 */
final class PluginChipsBar {

    interface OnSelect {
        void onSelect(PluginInfo info);
    }

    private final MainActivity activity;
    private final OnSelect listener;

    PluginChipsBar(MainActivity activity, OnSelect listener) {
        this.activity = activity;
        this.listener = listener;
    }

    void render(LinearLayout box, PluginManager manager,
                List<PluginInfo> plugins,
                String selectedPluginId) {
        box.removeAllViews();
        if (plugins == null || plugins.isEmpty()) {
            box.addView(UiText.muted(activity,
                    I18n.t("s_plugin_active_empty")));
            return;
        }
        // Chips horizontais: um por plugin ativo; tocar
        // num plugin com UI abre a UI dele no WebView
        // compartilhado.
        LinearLayout chips = UiLayout.row(activity);
        chips.setGravity(Gravity.CENTER_VERTICAL);
        for (final PluginInfo info : plugins) {
            final String id = PluginWidgets.idOf(info);
            String state = manager.stateOf(info);
            boolean running = PluginInfo.STATE_RUNNING
                    .equals(state);
            // Painel declarado com UI real vira chip com o
            // titulo do painel, abrindo a UI do plugin na
            // aba. Painel sem UI nao aparece como se
            // funcionasse: cai no chip comum do plugin.
            java.util.List<String> panelTitles =
                    panelTitles(info);
            if (!panelTitles.isEmpty()
                    && PluginWidgets.hasUi(info)) {
                for (String panelTitle : panelTitles) {
                    String label = panelTitle;
                    if (!running) {
                        label += " · " + PluginWidgets
                                .stateLabel(state);
                    }
                    addChip(chips, info, label,
                            selectedPluginId);
                }
                continue;
            }
            String label = PluginWidgets.nameOf(info);
            if (!running) {
                label += " · " + PluginWidgets
                        .stateLabel(state);
            }
            addChip(chips, info, label,
                    selectedPluginId);
        }
        HorizontalScrollView scroll =
                new HorizontalScrollView(activity);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.addView(chips, new HorizontalScrollView
                .LayoutParams(
                HorizontalScrollView.LayoutParams
                        .WRAP_CONTENT,
                HorizontalScrollView.LayoutParams
                        .WRAP_CONTENT));
        box.addView(scroll,
                UiLayout.matchWrap());
        UiStyle.applyTheme(box);
    }

    private void addChip(LinearLayout chips,
            final PluginInfo info, String label,
            String selectedPluginId) {
        String id = PluginWidgets.idOf(info);
        boolean selected = id.equals(selectedPluginId);
        Button chip = UiButtons.chip(activity, label,
                selected, new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        listener.onSelect(info);
                    }
                });
        LinearLayout.LayoutParams params =
                UiLayout.lp(
                        LinearLayout.LayoutParams
                                .WRAP_CONTENT,
                        LinearLayout.LayoutParams
                                .WRAP_CONTENT);
        UiLayout.withMargins(activity, params,
                0, 0, 8, 0);
        chips.addView(chip, params);
    }

    private java.util.List<String> panelTitles(
            PluginInfo info) {
        java.util.List<String> titles =
                new java.util.ArrayList<String>();
        if (info == null || info.manifest == null
                || info.manifest.panels == null) {
            return titles;
        }
        for (JSONObject panel : info.manifest.panels) {
            String title = panel.optString("title", "")
                    .trim();
            if (!title.isEmpty()) titles.add(title);
        }
        return titles;
    }

}
