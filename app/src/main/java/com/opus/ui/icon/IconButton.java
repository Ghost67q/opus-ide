package com.opus.ui.icon;

import android.content.Context;
import android.view.Gravity;
import android.widget.FrameLayout;

import com.opus.ui.theme.Theme;
import com.opus.ui.core.Ui;
import com.opus.ui.core.UiStyle;

/**
 * Botão compacto só de ícone (pill discreto do padrão da
 * IDE): fundo e ícone seguem o tema, repintando no
 * applyTheme sem reconstruir.
 */
public class IconButton extends FrameLayout implements Theme.Aware {

    private final Icon icon;

    public IconButton(Context ctx, String iconName,
                      String description, OnClickListener click) {
        super(ctx);
        // Ícone ANTES do applyStyle: ele chama applyTheme()
        // nesta view, que repinta o ícone.
        icon = new Icon(ctx, iconName, 16, Theme.ROLE_TEXT);
        setContentDescription(description);
        setClickable(true);
        setFocusable(true);
        Ui.Style style = UiStyle.styleOf(this);
        style.bgRole = Theme.ROLE_SURFACE;
        style.strokeRole = Theme.ROLE_STROKE;
        style.radiusDp = 999;
        style.ripple = true;
        UiStyle.applyStyle(this);
        int size = Theme.dp(ctx, 32);
        setMinimumWidth(size);
        setMinimumHeight(size);
        setLayoutParams(new android.widget.LinearLayout.LayoutParams(
                size, size));
        setElevation(0);
        LayoutParams params = new LayoutParams(
                Theme.dp(ctx, 16), Theme.dp(ctx, 16));
        params.gravity = Gravity.CENTER;
        addView(icon, params);
        if (click != null) setOnClickListener(click);
    }

    /** Troca o ícone (ex.: plus/minus, maximize/minimize). */
    public void setIcon(String iconName) {
        icon.setName(iconName);
    }

    public Icon icon() { return icon; }

    @Override public void applyTheme() {
        if (icon != null) icon.applyTheme();
    }
}
