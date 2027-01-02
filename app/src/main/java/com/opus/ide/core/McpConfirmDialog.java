package com.opus.ide.core;

import android.content.Context;
import android.view.View;
import android.widget.LinearLayout;

import com.opus.ui.components.Dialogs;
import com.opus.ui.core.I18n;
import com.opus.ui.core.UiLayout;
import com.opus.ui.core.UiRows;
import com.opus.ui.core.UiText;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Dialog de confirmacao MCP organizado: quem pede, acao,
 * itens afetados um a um, detalhes e impacto. Nada de
 * JSON bruto na tela.
 */
final class McpConfirmDialog {

    private McpConfirmDialog() {}

    static android.app.AlertDialog show(Context ctx, JSONObject info,
                     Runnable onAllow, Runnable onDeny) {
        LinearLayout content = UiLayout.column(ctx);
        content.addView(UiText.body(ctx,
                info.optString("operation")));
        content.addView(UiLayout.spacer(ctx, 12));

        LinearLayout head = UiRows.card(ctx);
        row(ctx, head, I18n.t("s_mcp_confirm_client"),
                info.optString("client"));
        String project = info.optString("project");
        if (!project.isEmpty()) {
            row(ctx, head, I18n.t("s_mcp_confirm_project"),
                    project);
        }
        row(ctx, head, I18n.t("s_mcp_confirm_action"),
                info.optString("tool"));
        content.addView(head);

        JSONArray items = info.optJSONArray("items");
        if (items != null && items.length() > 0) {
            content.addView(UiLayout.spacer(ctx, 14));
            content.addView(UiText.sectionLabel(ctx,
                    I18n.t("s_mcp_confirm_items")
                            + " (" + items.length() + ")"));
            content.addView(UiLayout.spacer(ctx, 6));
            LinearLayout card = UiRows.card(ctx);
            for (int i = 0; i < items.length(); i++) {
                JSONObject item = items.optJSONObject(i);
                if (item == null) continue;
                if (i > 0) card.addView(UiLayout.divider(ctx));
                card.addView(UiText.mono(ctx,
                        item.optString("value"), 12,
                        com.opus.ui.theme.Theme.TEXT));
            }
            content.addView(card);
        }

        JSONArray details = info.optJSONArray("details");
        if (details != null && details.length() > 0) {
            content.addView(UiLayout.spacer(ctx, 14));
            content.addView(UiText.sectionLabel(ctx,
                    I18n.t("s_mcp_confirm_details")));
            content.addView(UiLayout.spacer(ctx, 6));
            LinearLayout card = UiRows.card(ctx);
            for (int i = 0; i < details.length(); i++) {
                JSONObject detail = details.optJSONObject(i);
                if (detail == null) continue;
                if (i > 0) card.addView(UiLayout.divider(ctx));
                row(ctx, card, detail.optString("label"),
                        detail.optString("value"));
            }
            content.addView(card);
        }

        String consequences = info.optString("consequences");
        if (!consequences.isEmpty()) {
            content.addView(UiLayout.spacer(ctx, 14));
            content.addView(UiText.sectionLabel(ctx,
                    I18n.t("s_mcp_confirm_impact")));
            content.addView(UiLayout.spacer(ctx, 6));
            content.addView(UiText.muted(ctx, consequences));
        }
        if (info.optBoolean("ideLogs", false)) {
            content.addView(UiLayout.spacer(ctx, 10));
            content.addView(UiText.body(ctx,
                    I18n.t("s_mcp_ide_logs_confirm").trim()));
        }
        return Dialogs.decision(ctx, I18n.t("s212"), content,
                I18n.t("s_ui_allow"), onAllow, onDeny);
    }

    private static void row(Context ctx, LinearLayout card,
                            String label, String value) {
        LinearLayout line = UiLayout.row(ctx);
        android.widget.TextView name =
                UiText.muted(ctx, label);
        name.setLayoutParams(UiLayout.weight(1f));
        line.addView(name);
        android.widget.TextView val = UiText.body(ctx, value);
        val.setGravity(android.view.Gravity.END);
        line.addView(val);
        card.addView(line);
    }
}
