package com.opus.ide.components;

import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;

import com.opus.engine.plugin.PluginInfo;
import com.opus.ide.core.MainActivity;
import com.opus.ide.plugins.PluginManager;
import com.opus.ui.components.Dialogs;
import com.opus.ui.core.I18n;
import com.opus.ui.core.UiButtons;
import com.opus.ui.core.UiLayout;
import com.opus.ui.core.UiText;

/**
 * Diálogos de decisão sobre um plugin: aviso de uso
 * pesado, apagar o plugin e apagar só os dados — sempre
 * com confirmação, no mesmo sheet da IDE.
 */
public final class PluginDialogs {

    private PluginDialogs() {}

    /**
     * Aviso de plugin pesado (onHeavyUse): bloquear a
     * execução, remover o plugin ou manter. Mesmo sheet
     * de decisão da IDE, com as ações no conteúdo.
     */
    public static void showHeavyWarning(
            final MainActivity activity,
            final PluginInfo info, String detail,
            final Runnable onChanged) {
        if (activity == null || info == null) return;
        final String id = PluginLabels.idOf(info);
        LinearLayout content = UiLayout.column(activity);
        String message = I18n.t("s_plugin_heavy_msg")
                .replace("{0}", PluginLabels.nameOf(info));
        content.addView(UiText.muted(activity, message));
        if (PluginLabels.notEmpty(detail)) {
            content.addView(UiLayout.spacer(activity, 8));
            content.addView(UiText.caption(activity,
                    detail.trim()));
        }
        content.addView(UiLayout.spacer(activity, 14));
        final android.app.AlertDialog[] holder =
                new android.app.AlertDialog[1];
        Button block = UiButtons.danger(activity,
                I18n.t("s_plugin_heavy_block"),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        dismiss(holder);
                        PluginManager manager =
                                PluginManager.get(activity);
                        manager.store().setBlocked(id, true);
                        manager.runtime().stop(id);
                        if (onChanged != null) onChanged.run();
                    }
                });
        content.addView(block, UiLayout.matchWrap());
        content.addView(UiLayout.spacer(activity, 8));
        Button remove = UiButtons.ghost(activity,
                I18n.t("s_plugin_heavy_remove"),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        dismiss(holder);
                        confirmDelete(activity, info,
                                onChanged);
                    }
                });
        content.addView(remove, UiLayout.matchWrap());
        content.addView(UiLayout.spacer(activity, 8));
        Button keep = UiButtons.ghost(activity,
                I18n.t("s_plugin_heavy_keep"),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        dismiss(holder);
                    }
                });
        content.addView(keep, UiLayout.matchWrap());
        holder[0] = Dialogs.customFitActions(activity,
                I18n.t("s_plugin_heavy_title"), content);
    }

    /** Apagar plugin sempre com confirmação. */
    public static void confirmDelete(
            final MainActivity activity,
            final PluginInfo info,
            final Runnable onChanged) {
        if (activity == null || info == null) return;
        final String id = PluginLabels.idOf(info);
        Dialogs.confirm(activity,
                I18n.t("s_plugin_delete_title"),
                I18n.t("s_plugin_delete_msg")
                        .replace("{0}", PluginLabels.nameOf(info)),
                I18n.t("s_plugin_delete"),
                new Runnable() {
                    @Override public void run() {
                        PluginManager manager =
                                PluginManager.get(activity);
                        manager.runtime().stop(id);
                        manager.store().delete(id);
                        if (onChanged != null) onChanged.run();
                    }
                });
    }

    /**
     * Apagar só os dados (storage), separado de apagar o
     * plugin: para o plugin, apaga plugin-data e avisa.
     * O plugin continua instalado.
     */
    public static void confirmDeleteData(
            final MainActivity activity,
            final PluginInfo info,
            final Runnable onChanged) {
        if (activity == null || info == null) return;
        final String id = PluginLabels.idOf(info);
        Dialogs.confirm(activity,
                I18n.t("s_plugin_delete_data_title"),
                I18n.t("s_plugin_delete_data_msg")
                        .replace("{0}", PluginLabels.nameOf(info)),
                I18n.t("s_plugin_delete_data"),
                new Runnable() {
                    @Override public void run() {
                        PluginManager manager =
                                PluginManager.get(activity);
                        manager.runtime().stop(id);
                        manager.store().deleteData(id);
                        activity.notice(I18n.t(
                                "s_plugin_delete_data_done"));
                        if (onChanged != null) onChanged.run();
                    }
                });
    }

    private static void dismiss(
            android.app.AlertDialog[] holder) {
        if (holder[0] != null) holder[0].dismiss();
    }

}
