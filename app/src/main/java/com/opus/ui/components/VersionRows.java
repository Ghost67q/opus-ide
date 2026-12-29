package com.opus.ui.components;

import com.opus.ui.core.I18n;

import android.content.Context;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.opus.ui.core.UiButtons;
import com.opus.ui.core.UiLayout;
import com.opus.ui.core.UiStyle;
import com.opus.ui.core.UiText;
import com.opus.ui.icon.Icon;
import com.opus.ui.theme.Theme;

/** Componentes de versionamento: commit, arquivo e diff. */
public final class VersionRows {

    private VersionRows() {}

    public static View commitRow(Context ctx, String message,
                                 String subtitle, String badge,
                                 View.OnClickListener click) {
        LinearLayout row = UiLayout.row(ctx);
        Icon icon = UiButtons.icon(ctx, "history", 24,
                Theme.ROLE_ACCENT);
        icon.setLayoutParams(UiLayout.withMargins(ctx,
                UiLayout.lp(Theme.dp(ctx, 24),
                        Theme.dp(ctx, 24)), 0, 0, 12, 0));
        row.addView(icon);
        LinearLayout texts = UiLayout.column(ctx);
        texts.addView(UiText.body(ctx, message));
        texts.addView(UiText.caption(ctx, subtitle));
        row.addView(texts, UiLayout.weight(1));
        TextView tag = UiText.text(ctx, badge, 12,
                Theme.MUTED, true);
        UiStyle.tagBackground(tag, Theme.ROLE_SURFACE_2, 999,
                Theme.ROLE_SURFACE_2);
        UiLayout.padding(ctx, tag, 10, 4, 10, 4);
        row.addView(tag);
        row.setClickable(true);
        row.setOnClickListener(click);
        UiLayout.padding(ctx, row, 8, 10, 8, 10);
        return row;
    }

    public static View fileRow(Context ctx, String path,
                               String state,
                               View.OnClickListener click) {
        return commitRow(ctx, path, state, I18n.t("s_ui_view"), click);
    }

    /** Diff colorido linha a linha: + verde, - vermelho. */
    public static View diffView(Context ctx, String diff) {
        LinearLayout box = UiLayout.column(ctx);
        UiStyle.tagBackground(box, Theme.ROLE_SURFACE_2, 12,
                Theme.ROLE_SURFACE_2);
        UiLayout.padding(ctx, box, 12, 10, 12, 10);
        for (String line : diff.split("\n")) {
            int color = line.startsWith("+ ") ? 0xFF3FA34D
                    : line.startsWith("- ") ? 0xFFD64545
                    : Theme.MUTED;
            TextView tv = UiText.text(ctx,
                    line.isEmpty() ? " " : line, 12, color, false);
            tv.setTypeface(android.graphics.Typeface.MONOSPACE);
            box.addView(tv);
        }
        return box;
    }
}
