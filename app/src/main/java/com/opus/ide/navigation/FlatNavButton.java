package com.opus.ide.navigation;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.opus.ui.core.I18n;
import com.opus.ui.core.Ui;
import com.opus.ui.core.UiLayout;
import com.opus.ui.core.UiStyle;
import com.opus.ui.core.UiText;
import com.opus.ui.icon.Icon;
import com.opus.ui.theme.DesignTokens;
import com.opus.ui.theme.Theme;

/**
 * NavBar "flat": botão flutuante arredondado no canto direito
 * da tela, no lugar da barra inferior.
 *
 * Um toque abre as opções flutuantes logo acima do botão
 * (criar novo projeto e ir para a outra tela) — painel na
 * própria tela, sem diálogo/sheet. A opção da tela atual
 * não aparece: em projetos não sugere projetos, em
 * configurações não sugere configurações. Toque duplo pula
 * direto para criar um novo projeto (ação padrão do botão).
 */
public final class FlatNavButton extends LinearLayout {

    public interface Listener {
        void onCreateProject();
        void onProjects();
        void onSettings();
    }

    private static final long DOUBLE_TAP_MS = 320;
    /** Altura reservada no fim do conteúdo (bolinha + respiro). */
    public static final int CONTENT_BOTTOM_SPACE_DP = 92;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final LinearLayout optionsPanel;
    private final View projectsOption;
    private final View projectsDivider;
    private final View settingsOption;
    private final View settingsDivider;
    private Runnable pendingSingleTap;
    private long lastTapAt;

    public FlatNavButton(Context ctx, final Listener listener) {
        super(ctx);
        setOrientation(VERTICAL);
        setGravity(Gravity.END);

        optionsPanel = UiLayout.column(ctx);
        UiStyle.tagBackground(optionsPanel, Theme.ROLE_SURFACE, 22,
                Theme.ROLE_STROKE);
        optionsPanel.setElevation(Theme.dp(ctx,
                DesignTokens.ELEVATION_FLOATING));
        UiLayout.padding(ctx, optionsPanel, 6, 6, 6, 6);
        optionsPanel.addView(option(ctx, "plus", I18n.t("s449"),
                new OnClickListener() {
                    @Override public void onClick(View v) {
                        hideOptions();
                        if (listener != null) {
                            listener.onCreateProject();
                        }
                    }
                }), UiLayout.matchWrap());
        projectsDivider = UiLayout.divider(ctx);
        optionsPanel.addView(projectsDivider);
        projectsOption = option(ctx, "layout-grid",
                I18n.t("s_nav_projects"),
                new OnClickListener() {
                    @Override public void onClick(View v) {
                        hideOptions();
                        if (listener != null) listener.onProjects();
                    }
                });
        optionsPanel.addView(projectsOption, UiLayout.matchWrap());
        settingsDivider = UiLayout.divider(ctx);
        optionsPanel.addView(settingsDivider);
        settingsOption = option(ctx, "settings",
                I18n.t("s_nav_settings"),
                new OnClickListener() {
                    @Override public void onClick(View v) {
                        hideOptions();
                        if (listener != null) listener.onSettings();
                    }
                });
        optionsPanel.addView(settingsOption, UiLayout.matchWrap());
        optionsPanel.setVisibility(GONE);
        LayoutParams panelParams = new LayoutParams(
                Theme.dp(ctx, 252), LayoutParams.WRAP_CONTENT);
        panelParams.bottomMargin = Theme.dp(ctx, 12);
        addView(optionsPanel, panelParams);

        View button = com.opus.ui.core.UiButtons.iconButton(ctx,
                "plus", I18n.t("s_navbar_flat"),
                Theme.ROLE_ACCENT_DARK, Theme.ROLE_ON_ACCENT,
                58, 26, null);
        button.setElevation(Theme.dp(ctx,
                DesignTokens.ELEVATION_FLOATING));
        button.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                long now = System.currentTimeMillis();
                if (now - lastTapAt <= DOUBLE_TAP_MS) {
                    // Toque duplo: cancela o toque simples e
                    // já inicia a criação do projeto.
                    lastTapAt = 0;
                    if (pendingSingleTap != null) {
                        handler.removeCallbacks(pendingSingleTap);
                        pendingSingleTap = null;
                    }
                    hideOptions();
                    if (listener != null) {
                        listener.onCreateProject();
                    }
                    return;
                }
                lastTapAt = now;
                pendingSingleTap = new Runnable() {
                    @Override public void run() {
                        pendingSingleTap = null;
                        toggleOptions();
                    }
                };
                handler.postDelayed(pendingSingleTap, DOUBLE_TAP_MS);
            }
        });
        int size = Theme.dp(ctx, 58);
        addView(button, new LayoutParams(size, size));
    }

    /**
     * Opção da tela atual some do painel: quem já está em
     * projetos só vê criar + configurações, e vice-versa.
     */
    public void setCurrentScreen(String screen) {
        boolean onProjects = "projects".equals(screen);
        boolean onSettings = "settings".equals(screen);
        projectsOption.setVisibility(
                onProjects ? GONE : VISIBLE);
        projectsDivider.setVisibility(
                onProjects ? GONE : VISIBLE);
        settingsOption.setVisibility(
                onSettings ? GONE : VISIBLE);
        settingsDivider.setVisibility(
                onSettings ? GONE : VISIBLE);
    }

    /** Linha de opção: ícone em chip, rótulo e seta. */
    private View option(Context ctx, String iconName,
                        String label, OnClickListener click) {
        LinearLayout row = UiLayout.row(ctx);
        row.setMinimumHeight(Theme.dp(ctx, 56));
        row.setContentDescription(label);
        UiLayout.padding(ctx, row, 10, 8, 12, 8);

        FrameLayout chip = new FrameLayout(ctx);
        UiStyle.tagBackground(chip, Theme.ROLE_SELECTED, 12,
                Theme.ROLE_SELECTED);
        Icon icon = new Icon(ctx, iconName, 20, Theme.ROLE_ACCENT);
        FrameLayout.LayoutParams iconParams =
                new FrameLayout.LayoutParams(
                        Theme.dp(ctx, 20), Theme.dp(ctx, 20));
        iconParams.gravity = Gravity.CENTER;
        chip.addView(icon, iconParams);
        LinearLayout.LayoutParams chipParams =
                new LinearLayout.LayoutParams(
                        Theme.dp(ctx, 40), Theme.dp(ctx, 40));
        chipParams.rightMargin = Theme.dp(ctx, 12);
        row.addView(chip, chipParams);

        TextView text = UiText.text(ctx, label, 15, Theme.TEXT,
                true);
        row.addView(text, UiLayout.weight(1));

        TextView arrow = UiText.text(ctx, "›", 20, Theme.FAINT,
                false);
        row.addView(arrow);

        Ui.Style rowStyle = UiStyle.styleOf(row);
        rowStyle.bgRole = Theme.ROLE_SURFACE;
        rowStyle.strokeRole = Theme.ROLE_SURFACE;
        rowStyle.radiusDp = 16;
        rowStyle.ripple = true;
        UiStyle.applyStyle(row);
        row.setClickable(true);
        row.setOnClickListener(click);
        return row;
    }

    public void hideOptions() {
        if (optionsPanel.getVisibility() != VISIBLE) return;
        optionsPanel.animate().cancel();
        optionsPanel.setVisibility(GONE);
    }

    private void toggleOptions() {
        if (optionsPanel.getVisibility() == VISIBLE) {
            hideOptions();
            return;
        }
        optionsPanel.setVisibility(VISIBLE);
        optionsPanel.setAlpha(0f);
        optionsPanel.setTranslationY(Theme.dp(getContext(), 12));
        optionsPanel.animate().alpha(1f).translationY(0f)
                .setDuration(180).start();
    }

    @Override protected void onDetachedFromWindow() {
        if (pendingSingleTap != null) {
            handler.removeCallbacks(pendingSingleTap);
            pendingSingleTap = null;
        }
        super.onDetachedFromWindow();
    }
}
