package com.opus.ide.components;

import com.opus.engine.plugin.PluginPermissions;
import com.opus.ui.core.I18n;

/**
 * Rótulo e descrição de cada permissão de plugin, pelo
 * nome exato do motor. Permissão desconhecida aparece
 * como veio, sem descrição.
 */
public final class PluginPermissionLabels {

    private PluginPermissionLabels() {}

    /** Rótulo curto da permissão (nome exato do motor). */
    public static String permissionLabel(String permission) {
        String p = PluginLabels.safe(permission).trim();
        if (PluginPermissions.FILES_READ.equals(p)) {
            return I18n.t("s_plugin_perm_files_read");
        }
        if (PluginPermissions.FILES_WRITE.equals(p)) {
            return I18n.t("s_plugin_perm_files_write");
        }
        if (PluginPermissions.EDITOR_SYNTAX.equals(p)) {
            return I18n.t("s_plugin_perm_editor");
        }
        if (PluginPermissions.BUILD_RUN.equals(p)) {
            return I18n.t("s_plugin_perm_build");
        }
        if (PluginPermissions.PROJECT_CONFIG.equals(p)) {
            return I18n.t("s_plugin_perm_project");
        }
        if (PluginPermissions.PREVIEW_RUN.equals(p)) {
            return I18n.t("s_plugin_perm_preview");
        }
        if (PluginPermissions.LOGS_READ.equals(p)) {
            return I18n.t("s_plugin_perm_logs");
        }
        if (PluginPermissions.INTERNET.equals(p)) {
            return I18n.t("s_plugin_perm_network");
        }
        if (PluginPermissions.UI.equals(p)) {
            return I18n.t("s_plugin_perm_ui");
        }
        if (PluginPermissions.PLUGIN_META.equals(p)) {
            return I18n.t("s_plugin_perm_meta");
        }
        if (PluginPermissions.STORAGE.equals(p)) {
            return I18n.t("s_plugin_perm_storage");
        }
        if (PluginPermissions.TERMINAL_EXECUTE.equals(p)) {
            return I18n.t("s_plugin_perm_linux");
        }
        if (PluginPermissions.EDITOR_READ.equals(p)) {
            return I18n.t("s_plugin_perm_editor_read");
        }
        if (PluginPermissions.EDITOR_WRITE.equals(p)) {
            return I18n.t("s_plugin_perm_editor_write");
        }
        if (PluginPermissions.COMMANDS.equals(p)) {
            return I18n.t("s_plugin_perm_commands");
        }
        if (PluginPermissions.NOTIFICATIONS.equals(p)) {
            return I18n.t("s_plugin_perm_notifications");
        }
        if (PluginPermissions.SERVICES.equals(p)) {
            return I18n.t("s_plugin_perm_services");
        }
        return PluginLabels.safe(permission);
    }
    /** Descrição curta do que a permissão libera. */
    public static String permissionDescription(String permission) {
        String p = PluginLabels.safe(permission).trim();
        if (PluginPermissions.FILES_READ.equals(p)) {
            return I18n.t("s_plugin_perm_files_read_desc");
        }
        if (PluginPermissions.FILES_WRITE.equals(p)) {
            return I18n.t("s_plugin_perm_files_write_desc");
        }
        if (PluginPermissions.EDITOR_SYNTAX.equals(p)) {
            return I18n.t("s_plugin_perm_editor_desc");
        }
        if (PluginPermissions.BUILD_RUN.equals(p)) {
            return I18n.t("s_plugin_perm_build_desc");
        }
        if (PluginPermissions.PROJECT_CONFIG.equals(p)) {
            return I18n.t("s_plugin_perm_project_desc");
        }
        if (PluginPermissions.PREVIEW_RUN.equals(p)) {
            return I18n.t("s_plugin_perm_preview_desc");
        }
        if (PluginPermissions.LOGS_READ.equals(p)) {
            return I18n.t("s_plugin_perm_logs_desc");
        }
        if (PluginPermissions.INTERNET.equals(p)) {
            return I18n.t("s_plugin_perm_network_desc");
        }
        if (PluginPermissions.UI.equals(p)) {
            return I18n.t("s_plugin_perm_ui_desc");
        }
        if (PluginPermissions.PLUGIN_META.equals(p)) {
            return I18n.t("s_plugin_perm_meta_desc");
        }
        if (PluginPermissions.STORAGE.equals(p)) {
            return I18n.t("s_plugin_perm_storage_desc");
        }
        if (PluginPermissions.TERMINAL_EXECUTE.equals(p)) {
            return I18n.t("s_plugin_perm_linux_desc");
        }
        if (PluginPermissions.EDITOR_READ.equals(p)) {
            return I18n.t("s_plugin_perm_editor_read_desc");
        }
        if (PluginPermissions.EDITOR_WRITE.equals(p)) {
            return I18n.t("s_plugin_perm_editor_write_desc");
        }
        if (PluginPermissions.COMMANDS.equals(p)) {
            return I18n.t("s_plugin_perm_commands_desc");
        }
        if (PluginPermissions.NOTIFICATIONS.equals(p)) {
            return I18n.t("s_plugin_perm_notifications_desc");
        }
        if (PluginPermissions.SERVICES.equals(p)) {
            return I18n.t("s_plugin_perm_services_desc");
        }
        return "";
    }
}
