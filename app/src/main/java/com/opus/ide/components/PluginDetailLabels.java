package com.opus.ide.components;

import com.opus.engine.plugin.PluginInfo;
import com.opus.ui.core.I18n;

import org.json.JSONObject;

import java.text.DateFormat;
import java.util.Date;
import java.util.List;

/**
 * Detalhes resumidos do plugin instalado pra tela: hash
 * curto, datas, origem, contribuições declaradas e
 * histórico de versões. Linha vazia não aparece.
 */
public final class PluginDetailLabels {

    private PluginDetailLabels() {}

    /** Hash curto pra tela (12 hex), "" sem hash. */
    public static String shortHash(String hash) {
        if (!PluginLabels.notEmpty(hash)) return "";
        String value = hash.trim();
        return value.length() > 12
                ? value.substring(0, 12) + "…" : value;
    }

    /** Data curta localizada, "" sem data. */
    public static String dateLabel(long epochMs) {
        if (epochMs <= 0) return "";
        return DateFormat.getDateInstance(
                DateFormat.SHORT).format(new Date(epochMs));
    }

    /** Origem resumida: zip pelo nome, link sem query. */
    public static String originLabel(PluginInfo info) {
        if (info == null || info.origin == null) return "";
        String type = info.origin.optString("type", "");
        if ("zip".equals(type)) {
            String name = info.origin.optString("name", "");
            return I18n.t("s_plugin_origin_zip")
                    + (name.isEmpty() ? "" : " · " + name);
        }
        if ("url".equals(type)) {
            String url = info.origin.optString("url", "");
            return I18n.t("s_plugin_origin_url")
                    + (url.isEmpty() ? "" : " · " + url);
        }
        return type;
    }

    /**
     * Contribuições declaradas, resumidas por tipo com os
     * títulos reais. "" sem contributes.
     */
    public static String contributesLabel(PluginInfo info) {
        if (info == null || info.manifest == null) return "";
        StringBuilder out = new StringBuilder();
        appendContributes(out,
                I18n.t("s_plugin_commands"),
                titlesOf(info.manifest.commands, "title"));
        appendContributes(out,
                I18n.t("s_plugin_panels"),
                titlesOf(info.manifest.panels, "title"));
        appendContributes(out,
                I18n.t("s_plugin_menus"),
                titlesOf(info.manifest.menus, "title"));
        appendContributes(out,
                I18n.t("s_plugin_languages"),
                titlesOf(info.manifest.languages, "id"));
        return out.toString();
    }

    private static void appendContributes(
            StringBuilder out, String label, String titles) {
        if (titles.isEmpty()) return;
        if (out.length() > 0) out.append("\n");
        out.append(label).append(": ").append(titles);
    }

    private static String titlesOf(
            List<JSONObject> items, String key) {
        if (items == null || items.isEmpty()) return "";
        StringBuilder out = new StringBuilder();
        for (JSONObject item : items) {
            String title = item.optString(key, "").trim();
            if (title.isEmpty()) {
                title = item.optString("id", "").trim();
            }
            if (title.isEmpty()) {
                title = item.optString("command", "").trim();
            }
            if (title.isEmpty()) continue;
            if (out.length() > 0) out.append(", ");
            out.append(title);
        }
        return out.toString();
    }

    /** Histórico resumido: versões recentes com data. */
    public static String historyLabel(PluginInfo info) {
        if (info == null || info.history == null
                || info.history.isEmpty()) {
            return "";
        }
        StringBuilder out = new StringBuilder();
        int total = info.history.size();
        int from = Math.max(0, total - 3);
        for (int i = total - 1; i >= from; i--) {
            JSONObject item = info.history.get(i);
            if (out.length() > 0) out.append(" · ");
            out.append(item.optString("version", "?"));
            String date = dateLabel(item.optLong("at", 0));
            if (!date.isEmpty()) {
                out.append(" (").append(date).append(")");
            }
        }
        if (total > 3) {
            out.append(" · +").append(total - 3);
        }
        return out.toString();
    }

}
