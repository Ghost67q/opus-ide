package com.opus.ui.core;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import com.opus.ui.components.BottomNav;
import com.opus.ui.theme.DesignTokens;
import com.opus.ui.components.OpusNotice;
import com.opus.ui.components.OpusSegmented;
import com.opus.ui.components.OpusToggle;
import com.opus.ui.theme.Theme;

/** Botões e ações compactas. */
public final class UiButtons {

    private UiButtons() {}

    private static Button baseButton(Context ctx, String label) {
        Button b = new Button(ctx);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(Theme.sp(DesignTokens.TYPE_BUTTON));
        b.setTypeface(Theme.font(true));
        b.setMinHeight(Theme.dp(ctx, DesignTokens.BUTTON_HEIGHT));
        b.setMinimumWidth(Theme.dp(ctx, DesignTokens.TOUCH_MIN));
        UiLayout.padding(ctx, b, DesignTokens.SPACE_XL, DesignTokens.SPACE_SM,
                DesignTokens.SPACE_XL, DesignTokens.SPACE_SM);
        b.setStateListAnimator(null);
        b.setContentDescription(label);
        return b;
    }

    public static Button primary(Context ctx, String label, View.OnClickListener click) {
        Button b = baseButton(ctx, label);
        Ui.Style style = UiStyle.styleOf(b);
        style.buttonVariant = Ui.BUTTON_PRIMARY;
        style.textRole = Theme.ROLE_ON_ACCENT;
        style.bgRole = Theme.ROLE_ACCENT_DARK;
        style.radiusDp = Theme.RADIUS_BUTTON;
        style.ripple = true;
        UiStyle.applyStyle(b);
        b.setOnClickListener(click);
        return b;
    }

    /**
     * Botão de ícone compacto e minimalista (32dp, pill discreto):
     * padrão para minimizar/maximizar/tela cheia no canto superior
     * direito, sem ocupar espaço da tela.
     */
    /** Ícone por nome (Lucide/Iconify) no papel de cor do tema. */
    public static com.opus.ui.icon.Icon icon(Context ctx, String name,
                                             float sizeDp, int tintRole) {
        return new com.opus.ui.icon.Icon(ctx, name, sizeDp, tintRole);
    }

    /**
     * Botão compacto de ícone por nome ("ellipsis-vertical",
     * "maximize", "x"...): pill discreto, ícone e fundo no tema.
     */
    public static com.opus.ui.icon.IconButton compactIconButton(
            Context ctx, String iconName, String description,
            View.OnClickListener click) {
        return new com.opus.ui.icon.IconButton(
                ctx, iconName, description, click);
    }

    /**
     * Botão só de ícone, tamanho e papéis de cor do tema
     * (ex.: botão flutuante, opções, excluir).
     */
    public static android.widget.FrameLayout iconButton(
            Context ctx, String iconName, String description,
            int bgRole, int iconRole, float sizeDp, float iconDp,
            View.OnClickListener click) {
        android.widget.FrameLayout button =
                new android.widget.FrameLayout(ctx);
        button.setContentDescription(description);
        button.setClickable(true);
        button.setFocusable(true);
        Ui.Style style = UiStyle.styleOf(button);
        style.bgRole = bgRole;
        style.strokeRole = bgRole;
        style.radiusDp = 999;
        style.ripple = true;
        UiStyle.applyStyle(button);
        com.opus.ui.icon.Icon icon = icon(ctx, iconName, iconDp, iconRole);
        android.widget.FrameLayout.LayoutParams params =
                new android.widget.FrameLayout.LayoutParams(
                        Theme.dp(ctx, iconDp), Theme.dp(ctx, iconDp));
        params.gravity = Gravity.CENTER;
        button.addView(icon, params);
        button.setMinimumWidth(Theme.dp(ctx, sizeDp));
        button.setMinimumHeight(Theme.dp(ctx, sizeDp));
        if (click != null) button.setOnClickListener(click);
        return button;
    }

    /**
     * Grupo de botões compactos com respiro fixo de 8dp entre eles,
     * alinhado à direita — padrão global para ações de ícone
     * (console, preview, cabeçalhos), sem ficar agrupado/amassado.
     */
    public static LinearLayout compactActionRow(Context ctx,
                                                View... buttons) {
        LinearLayout row = UiLayout.row(ctx);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL
                | android.view.Gravity.END);
        for (int i = 0; i < buttons.length; i++) {
            if (buttons[i] == null) continue;
            LinearLayout.LayoutParams params = UiLayout.lp(
                    Theme.dp(ctx, 32), Theme.dp(ctx, 32));
            if (i > 0) UiLayout.withMargins(ctx, params, 8, 0, 0, 0);
            row.addView(buttons[i], params);
        }
        return row;
    }

    public static Button ghost(Context ctx, String label, View.OnClickListener click) {
        Button b = baseButton(ctx, label);
        Ui.Style style = UiStyle.styleOf(b);
        style.buttonVariant = Ui.BUTTON_GHOST;
        style.textRole = Theme.ROLE_TEXT;
        style.bgRole = Theme.ROLE_SURFACE_2;
        style.strokeRole = Theme.ROLE_SURFACE_2;
        style.radiusDp = Theme.RADIUS_BUTTON;
        style.ripple = true;
        UiStyle.applyStyle(b);
        b.setOnClickListener(click);
        return b;
    }

    public static Button danger(Context ctx, String label, View.OnClickListener click) {
        Button b = baseButton(ctx, label);
        Ui.Style style = UiStyle.styleOf(b);
        style.buttonVariant = Ui.BUTTON_DANGER;
        style.textRole = Theme.ROLE_DANGER;
        style.bgRole = Theme.ROLE_SURFACE_2;
        style.strokeRole = Theme.ROLE_SURFACE_2;
        style.radiusDp = Theme.RADIUS_BUTTON;
        style.ripple = true;
        UiStyle.applyStyle(b);
        b.setOnClickListener(click);
        return b;
    }

    public static Button chip(Context ctx, String label, boolean selected, View.OnClickListener click) {
        Button b = baseButton(ctx, label);
        b.setTextSize(Theme.sp(DesignTokens.TYPE_BODY_SMALL));
        b.setMinHeight(Theme.dp(ctx, DesignTokens.CHIP_HEIGHT));
        UiLayout.padding(ctx, b, DesignTokens.SPACE_LG, DesignTokens.SPACE_SM,
                DesignTokens.SPACE_LG, DesignTokens.SPACE_SM);
        Ui.Style style = UiStyle.styleOf(b);
        style.buttonVariant = Ui.BUTTON_CHIP;
        style.chip = true;
        style.selected = selected;
        UiStyle.applyStyle(b);
        b.setOnClickListener(click);
        return b;
    }

    // ---------- cartões e campos ----------
}
