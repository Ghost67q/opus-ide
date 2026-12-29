package com.opus.ide.components;

import com.opus.engine.plugin.PluginInfo;
import com.opus.ui.core.I18n;
import com.opus.ui.theme.Theme;

/**
 * Rótulos de identidade e estado do plugin (nome, versão,
 * estado ao vivo e cor), compartilhados entre a seção nas
 * configurações de build e a aba Plugins. Só apresentação:
 * a lógica mora no motor e no PluginManager.
 */
public final class PluginLabels {

    private PluginLabels() {}

    public static String idOf(PluginInfo info) {
        return info == null || info.manifest == null
                ? "" : safe(info.manifest.id);
    }

    public static String nameOf(PluginInfo info) {
        if (info != null && info.manifest != null
                && notEmpty(info.manifest.name)) {
            return info.manifest.name.trim();
        }
        String id = idOf(info);
        return id.isEmpty() ? "?" : id;
    }

    public static String descriptionOf(PluginInfo info) {
        if (info == null) return "";
        if (notEmpty(info.description)) {
            return info.description.trim();
        }
        if (info.manifest != null
                && notEmpty(info.manifest.description)) {
            return info.manifest.description.trim();
        }
        return "";
    }

    public static String versionOf(PluginInfo info) {
        return info == null || info.manifest == null
                ? "" : safe(info.manifest.version).trim();
    }

    public static boolean hasUi(PluginInfo info) {
        return info != null && info.manifest != null
                && notEmpty(info.manifest.ui);
    }

    /** Rótulo do estado ao vivo do plugin. */
    public static String stateLabel(String state) {
        String value = safe(state);
        if (PluginInfo.STATE_RUNNING.equals(value)) {
            return I18n.t("s_plugin_running");
        }
        if (PluginInfo.STATE_STARTING.equals(value)) {
            return I18n.t("s_plugin_state_starting");
        }
        if (PluginInfo.STATE_STOPPING.equals(value)) {
            return I18n.t("s_plugin_state_stopping");
        }
        if (PluginInfo.STATE_CRASHED.equals(value)) {
            return I18n.t("s_plugin_state_crashed");
        }
        if (PluginInfo.STATE_BLOCKED.equals(value)) {
            return I18n.t("s_plugin_blocked");
        }
        if (PluginInfo.STATE_UPDATING.equals(value)) {
            return I18n.t("s_plugin_state_updating");
        }
        if (PluginInfo.STATE_INSTALLED.equals(value)) {
            return I18n.t("s_plugin_state_installed");
        }
        if (PluginInfo.STATE_ENABLED.equals(value)) {
            return I18n.t("s_plugin_state_enabled");
        }
        return I18n.t("s_plugin_stopped");
    }

    public static int stateColor(String state) {
        String value = safe(state);
        if (PluginInfo.STATE_RUNNING.equals(value)) {
            return Theme.SUCCESS;
        }
        if (PluginInfo.STATE_BLOCKED.equals(value)
                || PluginInfo.STATE_CRASHED.equals(value)) {
            return Theme.DANGER;
        }
        if (PluginInfo.STATE_STARTING.equals(value)
                || PluginInfo.STATE_STOPPING.equals(value)
                || PluginInfo.STATE_UPDATING.equals(value)) {
            return Theme.WARNING;
        }
        return Theme.MUTED;
    }

    static boolean notEmpty(String value) {
        return value != null && !value.trim().isEmpty();
    }

    static String safe(String value) {
        return value == null ? "" : value;
    }}
