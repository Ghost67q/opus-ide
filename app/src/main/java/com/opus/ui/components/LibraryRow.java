package com.opus.ui.components;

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

/**
 * Linha de biblioteca reutilizavel: icone real (Iconify/
 * Simple Icons por grupo), nome, coordenada e estado
 * (instalar/instalada/atualizar) como selo.
 */
public final class LibraryRow {

    private LibraryRow() {}

    public static String iconFor(String group, String artifact) {
        String g = group == null ? "" : group;
        if (g.startsWith("androidx.compose")) return "simple-icons:jetpackcompose";
        if (g.startsWith("androidx")) return "simple-icons:android";
        if (g.contains("firebase")) return "simple-icons:firebase";
        if (g.contains("google")) return "simple-icons:google";
        if (g.contains("kotlin")) return "simple-icons:kotlin";
        if (g.contains("squareup")) return "simple-icons:square";
        if (g.contains("apache")) return "simple-icons:apache";
        if (g.contains("jetbrains")) return "simple-icons:jetbrains";
        if (g.contains("github")) return "simple-icons:github";
        return "package";
    }

    public static View create(Context ctx, String group,
                              String artifact, String subtitle,
                              String state, boolean update,
                              View.OnClickListener click) {
        LinearLayout row = UiLayout.row(ctx);
        Icon icon = UiButtons.icon(ctx, iconFor(group, artifact),
                26, Theme.ROLE_ACCENT);
        icon.setLayoutParams(UiLayout.withMargins(ctx, UiLayout.lp(
                Theme.dp(ctx, 26), Theme.dp(ctx, 26)), 0, 0, 12, 0));
        row.addView(icon);
        LinearLayout texts = UiLayout.column(ctx);
        texts.addView(UiText.body(ctx, artifact));
        texts.addView(UiText.caption(ctx, subtitle));
        row.addView(texts, UiLayout.weight(1));
        TextView badge = UiText.text(ctx, state, 12,
                update ? Theme.ACCENT : Theme.MUTED, true);
        UiStyle.tagBackground(badge, Theme.ROLE_SURFACE_2, 999,
                Theme.ROLE_SURFACE_2);
        UiLayout.padding(ctx, badge, 10, 4, 10, 4);
        row.addView(badge);
        row.setClickable(true);
        row.setOnClickListener(click);
        UiLayout.padding(ctx, row, 8, 10, 8, 10);
        return row;
    }
}
