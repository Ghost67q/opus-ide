package com.opus.ide.screens.settings;

import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.opus.engine.AndroidLogger;
import com.opus.engine.CrashLogger;
import com.opus.engine.Files;
import com.opus.engine.Installer;
import com.opus.engine.MavenSync;
import com.opus.engine.Models;
import com.opus.engine.Prefs;
import com.opus.engine.ProjectConfig;
import com.opus.engine.ProjectManager;
import com.opus.engine.ShizukuBridge;
import com.opus.engine.SignatureManager;
import com.opus.engine.Toolchain;
import com.opus.ui.core.I18n;
import com.opus.ui.components.Dialogs;
import com.opus.ui.theme.Theme;
import com.opus.ui.core.Ui;
import java.io.File;
import java.util.List;
import com.opus.ide.components.Help;
import com.opus.ide.core.MainActivity;
import com.opus.ide.components.Widgets;
import com.opus.ui.core.UiStyle;
import com.opus.ui.core.UiLayout;
import com.opus.ui.core.UiText;
import com.opus.ui.core.UiButtons;

/** Configurações: aparência, tema, glass e escala. */
public final class SettingsAppearanceSection {

    public final SettingsScreen host;

    // Remontagem da seção já agendada (coalesce pedidos seguidos).
    private boolean refreshQueued;

    public SettingsAppearanceSection(SettingsScreen host) {
        this.host = host;
    }

    View themeSection() {
        LinearLayout card = Widgets.section(host.activity, I18n.t("s489"),
                I18n.t("s526"));
        card.addView(themePreview(), UiLayout.matchWrap());
        card.addView(UiLayout.spacer(host.activity, 14));
        card.addView(Widgets.labeled(host.activity, I18n.t("s_ui_mode_2"),
                Widgets.chipChoice(host.activity,
                        new String[]{I18n.t("s_ui_system"), I18n.t("s_ui_dark"), I18n.t("s_ui_light"), "AMOLED"},
                        new String[]{Theme.MODE_SYSTEM, Theme.MODE_DARK,
                                Theme.MODE_LIGHT, Theme.MODE_AMOLED},
                        Prefs.themeMode(host.activity),
                        new Widgets.ChoiceListener() {
                            @Override public void onChoice(String value) {
                                Prefs.setThemeMode(host.activity, value);
                                host.activity.navTheme.applyThemeInPlace();
                                refreshThemeSection();
                            }
                        })), UiLayout.matchWrap());
        card.addView(UiLayout.spacer(host.activity, 14));
        card.addView(UiText.caption(host.activity, I18n.t("s527")));
        card.addView(UiLayout.spacer(host.activity, 8));
        card.addView(accentSwatches(), UiLayout.matchWrap());
        card.addView(UiLayout.spacer(host.activity, 18));
        card.addView(UiText.caption(host.activity, I18n.t("s_tone")));
        addToneSlider(card, true);
        addToneSlider(card, false);
        LinearLayout toneEnds = UiLayout.row(host.activity);
        toneEnds.addView(UiText.caption(host.activity,
                I18n.t("s_ui_dark")), UiLayout.weight(1));
        android.widget.Button toneReset = UiButtons.ghost(host.activity,
                I18n.t("s277"), new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        Prefs.setAccentTonePrimary(host.activity, 0);
                        Prefs.setAccentToneSecondary(host.activity, 0);
                        host.activity.navTheme.applyThemeInPlace();
                        refreshThemeSection();
                    }
                });
        toneReset.setEnabled(Prefs.accentTonePrimary(host.activity) != 0
                || Prefs.accentToneSecondary(host.activity) != 0);
        toneEnds.addView(toneReset, UiLayout.weight(1));
        TextView toneLight = UiText.caption(host.activity,
                I18n.t("s_ui_light"));
        toneLight.setGravity(android.view.Gravity.END);
        toneEnds.addView(toneLight, UiLayout.weight(1));
        card.addView(toneEnds, UiLayout.matchWrap());
        card.addView(UiLayout.spacer(host.activity, 18));
        card.addView(UiText.caption(host.activity, I18n.t("s_ui_interface_size")));
        card.addView(UiLayout.spacer(host.activity, 4));
        final TextView scaleLabel = UiText.muted(host.activity, "");
        card.addView(scaleLabel);
        final com.opus.ui.components.OpusSlider slider = new com.opus.ui.components.OpusSlider(
                host.activity, 85, 125, 5, Prefs.uiScalePercent(host.activity));
        scaleLabel.setText(scaleText(Prefs.uiScalePercent(host.activity)));
        slider.setListener(new com.opus.ui.components.OpusSlider.Listener() {
            @Override public void onSlide(int value) {
                scaleLabel.setText(scaleText(value));
            }
            @Override public void onRelease(int value) {
                if (value == Prefs.uiScalePercent(host.activity)) return;
                Prefs.setUiScalePercent(host.activity, value);
                // Remonta nos novos tamanhos voltando para esta
                // mesma tela (Aparência), sem cair na inicial.
                host.activity.navTheme.applyUiScale("settings:theme");
            }
        });
        card.addView(slider, UiLayout.matchWrap());
        LinearLayout scaleEnds = UiLayout.row(host.activity);
        scaleEnds.addView(UiText.caption(host.activity, I18n.t("s_ui_smaller")), UiLayout.weight(1));
        TextView auto = UiText.caption(host.activity, I18n.t("s528"));
        auto.setGravity(android.view.Gravity.CENTER);
        scaleEnds.addView(auto, UiLayout.weight(1));
        TextView bigger = UiText.caption(host.activity, I18n.t("s_ui_larger"));
        bigger.setGravity(android.view.Gravity.END);
        scaleEnds.addView(bigger, UiLayout.weight(1));
        card.addView(scaleEnds, UiLayout.matchWrap());
        card.addView(UiLayout.spacer(host.activity, 18));
        card.addView(UiText.caption(host.activity, I18n.t("s_navbar")));
        card.addView(UiLayout.spacer(host.activity, 8));
        card.addView(Widgets.labeled(host.activity, I18n.t("s_navbar_style"),
                Widgets.chipChoice(host.activity,
                        new String[]{I18n.t("s_navbar_floating"),
                                I18n.t("s_navbar_flat")},
                        new String[]{"floating", "flat"},
                        Prefs.navStyle(host.activity),
                        new Widgets.ChoiceListener() {
                            @Override public void onChoice(String value) {
                                Prefs.setNavStyle(host.activity, value);
                                host.activity.navTheme.applyNavStyle();
                                refreshThemeSection();
                            }
                        })), UiLayout.matchWrap());
        final TextView opacityLabel = UiText.muted(host.activity, "");
        card.addView(UiLayout.spacer(host.activity, 12));
        card.addView(opacityLabel);
        final com.opus.ui.components.OpusSlider opacity =
                new com.opus.ui.components.OpusSlider(host.activity, 20, 100, 5,
                        Prefs.glassOpacity(host.activity));
        opacityLabel.setText(I18n.t("s_glass_opacity")
                + Prefs.glassOpacity(host.activity) + "%");
        opacity.setListener(new com.opus.ui.components.OpusSlider.Listener() {
            @Override public void onSlide(int value) {
                opacityLabel.setText(I18n.t("s_glass_opacity")
                        + value + "%");
                Prefs.setGlassOpacity(host.activity, value);
                host.activity.navTheme.applyNavStyle();
                updateGlassPreview();
            }
            @Override public void onRelease(int value) {}
        });
        card.addView(opacity, UiLayout.matchWrap());
        final TextView blurLabel = UiText.muted(host.activity, "");
        card.addView(UiLayout.spacer(host.activity, 8));
        card.addView(blurLabel);
        final com.opus.ui.components.OpusSlider blur =
                new com.opus.ui.components.OpusSlider(host.activity, 0, 40, 2,
                        Prefs.glassBlur(host.activity));
        blurLabel.setText(I18n.t("s_glass_blur")
                + Prefs.glassBlur(host.activity));
        blur.setListener(new com.opus.ui.components.OpusSlider.Listener() {
            @Override public void onSlide(int value) {
                blurLabel.setText(I18n.t("s_glass_blur") + value);
                Prefs.setGlassBlur(host.activity, value);
                host.activity.navTheme.applyNavStyle();
                updateGlassPreview();
            }
            @Override public void onRelease(int value) {}
        });
        card.addView(blur, UiLayout.matchWrap());
        card.addView(UiLayout.spacer(host.activity, 12));
        card.addView(glassPreview(), UiLayout.matchWrap());
        return card;
    }


    /** Slider de tonalidade da cor principal ou secundária. */
    void addToneSlider(LinearLayout card, final boolean primary) {
        final TextView label = UiText.muted(host.activity, "");
        card.addView(UiLayout.spacer(host.activity, 8));
        card.addView(label);
        int current = primary
                ? Prefs.accentTonePrimary(host.activity)
                : Prefs.accentToneSecondary(host.activity);
        label.setText(toneText(primary, current));
        final com.opus.ui.components.OpusSlider slider =
                new com.opus.ui.components.OpusSlider(
                        host.activity, -40, 40, 5, current);
        slider.setTintRole(primary
                ? Theme.ROLE_ACCENT : Theme.ROLE_ACCENT_2);
        slider.setListener(new com.opus.ui.components.OpusSlider.Listener() {
            @Override public void onSlide(int value) {
                label.setText(toneText(primary, value));
                if (primary) {
                    Prefs.setAccentTonePrimary(host.activity, value);
                } else {
                    Prefs.setAccentToneSecondary(host.activity, value);
                }
                // Ao vivo no tema inteiro, sem remontar a tela.
                host.activity.navTheme.applyThemeInPlace();
            }
            @Override public void onRelease(int value) {
                // Remonta pra bolinha da cor e o Padrão
                // acompanharem o valor final.
                refreshThemeSection();
            }
        });
        card.addView(slider, UiLayout.matchWrap());
    }

    String toneText(boolean primary, int value) {
        return I18n.t(primary ? "s_tone_primary" : "s_tone_secondary")
                + (value == 0 ? I18n.t("s277")
                        : (value > 0 ? "+" : "") + value);
    }

    /** Preview em tempo real do glass (nav + aviso). */
    View glassPreview() {
        LinearLayout preview = UiLayout.column(host.activity);
        UiLayout.padding(host.activity, preview, 16, 14, 16, 14);
        Ui.Style style = UiStyle.styleOf(preview);
        style.bgRole = Theme.ROLE_ACCENT;
        style.radiusDp = 18;
        UiStyle.applyStyle(preview);
        preview.addView(UiText.text(host.activity, I18n.t("s_glass_preview"),
                14, Theme.ON_ACCENT, true));
        preview.addView(UiLayout.spacer(host.activity, 10));
        host.glassPreviewNotice = UiText.text(host.activity,
                I18n.t("s_glass_notice"), 13, Theme.TEXT, false);
        host.glassPreviewNotice.setGravity(android.view.Gravity.CENTER);
        UiLayout.padding(host.activity, host.glassPreviewNotice, 16, 10, 16, 10);
        preview.addView(host.glassPreviewNotice, UiLayout.matchWrap());
        preview.addView(UiLayout.spacer(host.activity, 10));
        host.glassPreviewNav = UiLayout.row(host.activity);
        host.glassPreviewNav.setGravity(android.view.Gravity.CENTER);
        UiLayout.padding(host.activity, host.glassPreviewNav, 16, 10, 16, 10);
        host.glassPreviewNav.addView(UiText.text(host.activity, "▦  "
                + I18n.t("s_nav_projects"), 13, Theme.ACCENT, true),
                UiLayout.weight(1));
        host.glassPreviewNav.addView(UiText.text(host.activity, "⚙  "
                + I18n.t("s_nav_settings"), 13, Theme.MUTED, true),
                UiLayout.weight(1));
        preview.addView(host.glassPreviewNav, UiLayout.matchWrap());
        host.glassPreviewBox = preview;
        updateGlassPreview();
        return preview;
    }

    void updateGlassPreview() {
        if (host.glassPreviewNotice == null) return;
        int alpha = Math.max(0, Math.min(255,
                Prefs.glassOpacity(host.activity) * 255 / 100));
        int color = (alpha << 24) | (Theme.SURFACE & 0x00FFFFFF);
        for (View view : new View[]{host.glassPreviewNotice,
                host.glassPreviewNav}) {
            android.graphics.drawable.GradientDrawable bg =
                    new android.graphics.drawable.GradientDrawable();
            bg.setColor(color);
            bg.setCornerRadius(Theme.dp(host.activity, 999));
            bg.setStroke(Theme.dp(host.activity, 1), Theme.STROKE);
            view.setBackground(bg);
            if (android.os.Build.VERSION.SDK_INT >= 31
                    && Prefs.glassBlur(host.activity) > 0) {
                view.setRenderEffect(android.graphics.RenderEffect
                        .createBlurEffect(0.01f, 0.01f,
                                android.graphics.Shader.TileMode.CLAMP));
            }
        }
    }

    String scaleText(int percent) {
        return percent == 100
                ? I18n.t("s529")
                : percent + I18n.t("s530");
    }

    void refreshThemeSection() {
        // Reabre a categoria inteira: o botão I18n.t("s531") é
        // criado pelo host.openCategory, então remover as views aqui
        // fazia o voltar sumir ao trocar cor ou modo do tema.
        //
        // Adiado pra depois do dispatch atual: quem pede é o
        // onRelease do slider de tonalidade (dentro do
        // onTouchEvent, com a subárvore dele ainda sendo o alvo
        // do toque nos ancestrais) e os cliques de modo/cor/
        // NavBar/Padrão. Remontar síncrono ali removia a árvore
        // no meio do dispatch e a repintura do openCategory
        // encontrava filho nulo na travessia (NPE em
        // UiStyle.applyTheme ao soltar o slider). Postado, o
        // toque termina, a árvore assenta e só então remonta.
        if (refreshQueued) return;
        refreshQueued = true;
        host.activity.handler.post(new Runnable() {
            @Override public void run() {
                refreshQueued = false;
                if ("theme".equals(host.openCategory)) {
                    host.openCategory("theme");
                }
            }
        });
    }

    /** Miniatura ao vivo: fundo, cartão, texto, botão e código. */
    View themePreview() {
        LinearLayout preview = UiLayout.column(host.activity);
        UiLayout.padding(host.activity, preview, 16, 14, 16, 14);
        Ui.Style previewStyle = UiStyle.styleOf(preview);
        previewStyle.bgRole = Theme.ROLE_BG;
        previewStyle.strokeRole = Theme.ROLE_STROKE;
        previewStyle.radiusDp = 18;
        UiStyle.applyStyle(preview);
        preview.addView(UiText.text(host.activity, "Opus IDE", 18, Theme.TEXT, true));
        preview.addView(UiText.caption(host.activity,
                I18n.t("s532") + Prefs.themeMode(host.activity)
                        + " · " + Prefs.accent(host.activity)));
        preview.addView(UiLayout.spacer(host.activity, 10));
        LinearLayout inner = UiLayout.column(host.activity);
        UiLayout.padding(host.activity, inner, 14, 12, 14, 12);
        Ui.Style innerStyle = UiStyle.styleOf(inner);
        innerStyle.bgRole = Theme.ROLE_SURFACE;
        innerStyle.radiusDp = 14;
        UiStyle.applyStyle(inner);
        inner.addView(UiText.body(host.activity, I18n.t("s533")));
        inner.addView(UiText.caption(host.activity, I18n.t("s534")));
        inner.addView(UiLayout.spacer(host.activity, 10));
        LinearLayout buttons = UiLayout.row(host.activity);
        buttons.addView(UiButtons.primary(host.activity, I18n.t("s466"), null), UiLayout.weight(1));
        android.widget.Button ghost = UiButtons.ghost(host.activity, I18n.t("s296"), null);
        LinearLayout.LayoutParams ghostParams = UiLayout.weight(1);
        UiLayout.withMargins(host.activity, ghostParams, 10, 0, 0, 0);
        buttons.addView(ghost, ghostParams);
        inner.addView(buttons, UiLayout.matchWrap());
        preview.addView(inner, UiLayout.matchWrap());
        preview.addView(UiLayout.spacer(host.activity, 10));
        LinearLayout code = UiLayout.column(host.activity);
        UiLayout.padding(host.activity, code, 14, 10, 14, 10);
        Ui.Style codeStyle = UiStyle.styleOf(code);
        codeStyle.bgRole = Theme.ROLE_CODE_BG;
        codeStyle.radiusDp = 14;
        UiStyle.applyStyle(code);
        android.widget.TextView codeText = UiText.mono(host.activity,
                "public class MainActivity {\n"
                        + I18n.t("s670"),
                12, Theme.SYN_TEXT);
        code.addView(codeText);
        preview.addView(code, UiLayout.matchWrap());
        return preview;
    }

    /** Bolinhas de cor tocáveis, com anel na selecionada. */
    View accentSwatches() {
        // Grade de 4 por linha: com 16 cores, uma linha só
        // espremia tudo (a rolagem horizontal escondia o resto).
        LinearLayout grid = UiLayout.column(host.activity);
        String selected = Prefs.accent(host.activity);
        int porLinha = 4;
        LinearLayout row = null;
        for (int i = 0; i < Theme.ACCENTS.length; i++) {
            final String[] accent = Theme.ACCENTS[i];
            if (i % porLinha == 0) {
                if (row != null) {
                    grid.addView(row, UiLayout.matchWrap());
                    grid.addView(UiLayout.spacer(host.activity, 14));
                }
                row = UiLayout.row(host.activity);
            }
            LinearLayout item = UiLayout.column(host.activity);
            item.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
            item.setClickable(true);
            item.setContentDescription(I18n.t("s_ui_color") + accent[1]);
            android.view.View dot = new android.view.View(host.activity);
            int size = Theme.dp(host.activity, 44);
            android.graphics.drawable.GradientDrawable circle =
                    new android.graphics.drawable.GradientDrawable();
            circle.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            circle.setColor(accent[0].equals(selected)
                    ? Theme.ACCENT
                    : android.graphics.Color.parseColor(accent[2]));
            if (accent[0].equals(selected)) {
                circle.setStroke(Theme.dp(host.activity, 3), Theme.TEXT);
            }
            dot.setBackground(circle);
            item.addView(dot, new LinearLayout.LayoutParams(size, size));
            item.addView(UiLayout.spacer(host.activity, 4));
            item.addView(UiText.caption(host.activity, accent[1]));
            item.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    Prefs.setAccent(host.activity, accent[0]);
                    host.activity.navTheme.applyThemeInPlace();
                    refreshThemeSection();
                }
            });
            row.addView(item, UiLayout.weight(1));
        }
        if (row != null) grid.addView(row, UiLayout.matchWrap());
        return grid;
    }

    // ---------- pasta host.root de projetos ----------
}
