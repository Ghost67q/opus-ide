package com.opus.engine.web.window;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.TextView;

import com.opus.ui.theme.Theme;

/**
 * Chips da barra do navegador, no tema da Opus: action clicavel
 * (Recarregar/Minimizar/Fechar) e info somente leitura (URL).
 * Adaptado dos chips do navegador original para os tokens da IDE.
 */
final class BrowserChips {

    private BrowserChips() {
    }

    static TextView action(Context context, String text,
                           View.OnClickListener listener) {
        TextView chip = base(context, text);
        chip.setBackground(pill(Theme.SURFACE_2));
        chip.setTextColor(Theme.TEXT);
        chip.setOnClickListener(listener);
        return chip;
    }

    static TextView info(Context context, String text, int maxWidthPx) {
        TextView chip = base(context, text);
        chip.setBackground(pill(Theme.SURFACE_2));
        chip.setTextColor(Theme.MUTED);
        chip.setMaxWidth(maxWidthPx);
        chip.setClickable(false);
        return chip;
    }

    private static GradientDrawable pill(int color) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(Theme.RADIUS_BUTTON);
        return d;
    }

    private static TextView base(Context context, String text) {
        TextView chip = new TextView(context);
        chip.setText(text);
        chip.setTextSize(12);
        chip.setGravity(Gravity.CENTER);
        chip.setSingleLine(true);
        chip.setMaxLines(1);
        chip.setEllipsize(TextUtils.TruncateAt.END);
        int horizontal = Theme.dp(context, 12);
        int vertical = Theme.dp(context, 6);
        chip.setPadding(horizontal, vertical, horizontal, vertical);
        chip.setMinHeight(Theme.dp(context, 32));
        return chip;
    }
}
