package com.opus.ide.components;

import android.view.View;
import android.widget.LinearLayout;

import com.opus.engine.plugin.PluginInfo;
import com.opus.ide.core.MainActivity;

/**
 * Fachada das peças visuais de plugin: mantém a API que
 * as telas já usam e delega pra classe de cada
 * responsabilidade — PluginLabels (identidade/estado),
 * PluginPermissionLabels, PluginDetailLabels,
 * PluginHeaderView (ícone/cabeçalho) e PluginDialogs.
 */
public final class PluginWidgets {

    private PluginWidgets() {}

    public static String idOf(PluginInfo info) {
        return PluginLabels.idOf(info);
    }

    public static String nameOf(PluginInfo info) {
        return PluginLabels.nameOf(info);
    }

    public static String descriptionOf(PluginInfo info) {
        return PluginLabels.descriptionOf(info);
    }

    public static String versionOf(PluginInfo info) {
        return PluginLabels.versionOf(info);
    }

    public static boolean hasUi(PluginInfo info) {
        return PluginLabels.hasUi(info);
    }

    public static View iconView(MainActivity activity,
                                PluginInfo info, int sizeDp) {
        return PluginHeaderView.iconView(activity, info,
                sizeDp);
    }

    public static String permissionLabel(String permission) {
        return PluginPermissionLabels
                .permissionLabel(permission);
    }

    public static String permissionDescription(
            String permission) {
        return PluginPermissionLabels
                .permissionDescription(permission);
    }

    public static String stateLabel(String state) {
        return PluginLabels.stateLabel(state);
    }

    public static int stateColor(String state) {
        return PluginLabels.stateColor(state);
    }

    public static String shortHash(String hash) {
        return PluginDetailLabels.shortHash(hash);
    }

    public static String dateLabel(long epochMs) {
        return PluginDetailLabels.dateLabel(epochMs);
    }

    public static String originLabel(PluginInfo info) {
        return PluginDetailLabels.originLabel(info);
    }

    public static String contributesLabel(PluginInfo info) {
        return PluginDetailLabels.contributesLabel(info);
    }

    public static String historyLabel(PluginInfo info) {
        return PluginDetailLabels.historyLabel(info);
    }

    public static void showHeavyWarning(
            MainActivity activity, PluginInfo info,
            String detail, Runnable onChanged) {
        PluginDialogs.showHeavyWarning(activity, info,
                detail, onChanged);
    }

    public static void confirmDelete(
            MainActivity activity, PluginInfo info,
            Runnable onChanged) {
        PluginDialogs.confirmDelete(activity, info,
                onChanged);
    }

    public static void confirmDeleteData(
            MainActivity activity, PluginInfo info,
            Runnable onChanged) {
        PluginDialogs.confirmDeleteData(activity, info,
                onChanged);
    }

    public static LinearLayout headerRow(
            MainActivity activity, PluginInfo info,
            String stateLabel, int stateColor) {
        return PluginHeaderView.headerRow(activity, info,
                stateLabel, stateColor);
    }
}
