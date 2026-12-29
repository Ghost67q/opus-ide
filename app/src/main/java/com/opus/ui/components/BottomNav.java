package com.opus.ui.components;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import com.opus.ui.theme.Theme;
import com.opus.ui.core.Ui;
import com.opus.ui.core.UiStyle;
import com.opus.ui.core.UiLayout;
import com.opus.ui.core.UiText;
import com.opus.ui.core.UiButtons;
import com.opus.ui.theme.DesignTokens;

/** Barra de navegação inferior simples, só com texto e indicador. */
public class BottomNav extends LinearLayout implements Theme.Aware {

    public interface Listener {
        void onSelect(int index);
    }

    private final List<TextView> labels = new ArrayList<TextView>();
    private final List<com.opus.ui.icon.Icon> icons =
            new ArrayList<com.opus.ui.icon.Icon>();
    private final List<View> pills = new ArrayList<View>();
    private final List<View> items = new ArrayList<View>();
    private int selected;

    public BottomNav(Context ctx, String[] items, int initial, Listener listener) {
        this(ctx, items, null, initial, listener);
    }

    /**
     * Navbar estilo iOS/HyperOS: ícone + rótulo, pill de destaque
     * atrás do item selecionado e área de toque confortável.
     */
    public BottomNav(Context ctx, String[] items, String[] iconNames,
                     int initial, final Listener listener) {
        super(ctx);
        setOrientation(HORIZONTAL);
        UiStyle.tagSolidBackground(this, Theme.ROLE_SURFACE);
        setElevation(Theme.dp(ctx, DesignTokens.ELEVATION_FLOATING));
        UiLayout.padding(ctx, this, 18, 8, 18, 10);

        for (int i = 0; i < items.length; i++) {
            final int index = i;
            LinearLayout item = UiLayout.column(ctx);
            item.setGravity(Gravity.CENTER);
            item.setClickable(true);
            UiLayout.padding(ctx, item, 8, 6, 8, 6);
            Ui.Style itemStyle = UiStyle.styleOf(item);
            itemStyle.bgRole = Theme.ROLE_SURFACE;
            itemStyle.radiusDp = 18;
            itemStyle.ripple = true;
            UiStyle.applyStyle(item);

            com.opus.ui.icon.Icon icon = UiButtons.icon(ctx,
                    iconNames != null && i < iconNames.length
                            ? iconNames[i] : "circle",
                    22, Theme.ROLE_MUTED);
            LinearLayout.LayoutParams iconParams =
                    new LinearLayout.LayoutParams(
                            Theme.dp(ctx, 22), Theme.dp(ctx, 22));
            iconParams.gravity = Gravity.CENTER_HORIZONTAL;
            item.addView(icon, iconParams);

            TextView label = UiText.text(ctx, items[i], 12, Theme.MUTED, true);
            label.setGravity(Gravity.CENTER);
            label.setLayoutParams(UiLayout.withMargins(ctx, UiLayout.matchWrap(), 0, 3, 0, 0));
            item.addView(label);

            item.setOnClickListener(new OnClickListener() {
                @Override public void onClick(View v) {
                    setSelected(index);
                    if (listener != null) listener.onSelect(index);
                }
            });
            labels.add(label);
            icons.add(icon);
            pills.add(item);
            this.items.add(item);
            addView(item, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        }
        setSelected(initial);
    }

    public void setSelected(int index) {
        selected = index;
        for (int i = 0; i < labels.size(); i++) {
            boolean active = i == selected;
            UiStyle.setTextRole(labels.get(i),
                    active ? Theme.ROLE_ACCENT : Theme.ROLE_MUTED);
            icons.get(i).setTintRole(
                    active ? Theme.ROLE_ACCENT : Theme.ROLE_MUTED);
            Ui.Style style = UiStyle.styleOf(pills.get(i));
            style.radiusDp = 18;
            style.ripple = true;
            if (active) {
                style.bgRole = Theme.ROLE_SELECTED;
                style.strokeRole = Theme.ROLE_SELECTED;
                UiStyle.applyStyle(pills.get(i));
            } else {
                // Inativo sem box: só ícone e rótulo sobre o
                // conteúdo, ripple transparente ao toque.
                style.bgRole = Theme.ROLE_NONE;
                style.strokeRole = Theme.ROLE_NONE;
                android.graphics.drawable.GradientDrawable mask =
                        new android.graphics.drawable
                                .GradientDrawable();
                mask.setColor(0xFFFFFFFF);
                mask.setCornerRadius(Theme.dp(getContext(), 18));
                pills.get(i).setBackground(
                        new android.graphics.drawable.RippleDrawable(
                                android.content.res.ColorStateList
                                        .valueOf(Theme.SELECTED),
                                null, mask));
            }
        }
    }

    /** Repinta a barra no tema atual, sem reconstruir nada. */
    @Override public void applyTheme() {
        // Direto, sem tagSolidBackground: aquilo chamava applyStyle,
        // que chamava applyTheme de novo (StackOverflowError).
        Ui.Style style = UiStyle.styleOf(this);
        style.bgRole = Theme.ROLE_SURFACE;
        style.solid = true;
        style.ripple = false;
        applyNavStyle();
        for (View item : items) UiStyle.applyStyle(item);
        setSelected(selected);
    }

    /** iOS flutuante com glass (único estilo da barra). */
    public void applyNavStyle() {
        android.graphics.drawable.GradientDrawable bg =
                new android.graphics.drawable.GradientDrawable();
        int alpha = Math.max(0, Math.min(255,
                Theme.glassOpacity * 255 / 100));
        int color = (alpha << 24) | (Theme.SURFACE & 0x00FFFFFF);
        // Só a pílula glass translúcida, vendo o conteúdo atrás.
        bg.setColor(color);
        bg.setCornerRadius(Theme.dp(getContext(), 28));
        bg.setStroke(Theme.dp(getContext(), 1), Theme.STROKE);
        setBackground(bg);
        setElevation(Theme.dp(getContext(),
                DesignTokens.ELEVATION_FLOATING));
        UiLayout.padding(getContext(), this, 18, 8, 18, 8);
        if (android.os.Build.VERSION.SDK_INT >= 31
                && Theme.glassBlur > 0) {
            setRenderEffect(android.graphics.RenderEffect
                    .createBlurEffect(0.01f, 0.01f,
                            android.graphics.Shader.TileMode.CLAMP));
        } else if (android.os.Build.VERSION.SDK_INT >= 31) {
            setRenderEffect(null);
        }
    }

    public int getSelected() {
        return selected;
    }
}
