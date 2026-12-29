package com.opus.ide.screens.settings;

import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.opus.engine.ProjectIcon;
import com.opus.engine.ProjectTheme;
import com.opus.ui.core.I18n;
import com.opus.ui.components.Dialogs;
import com.opus.ui.theme.Theme;
import com.opus.ui.core.Ui;

import java.io.File;
import java.util.Locale;
import com.opus.ide.core.MainActivity;
import com.opus.ide.components.Widgets;
import com.opus.ui.core.UiStyle;
import com.opus.ui.core.UiLayout;
import com.opus.ui.core.UiText;

/**
 * Editor do tema do aplicativo: prévia fixa de uma tela do
 * app enquanto o usuário escolhe modo e cores. Pode seguir
 * o tema da própria IDE.
 */
public final class ThemeEditor {

    public interface Callback {
        void onDone(ProjectTheme theme);
    }

    private static final String[] COLORS = {
            "#6E56CF", "#8B7CFF", "#2DD4BF", "#22C55E", "#84CC16",
            "#EAB308", "#F97316", "#EF4444", "#EC4899", "#3B82F6",
            "#06B6D4", "#0B0F14", "#1C1C1E", "#2C2C2E", "#64748B",
            "#F5F5F7", "#FFFFFF", "#000000"
    };

    private final MainActivity activity;
    private final File projectDir;      // null na criação
    private final boolean useDx;
    private final Callback callback;
    private ProjectTheme theme;

    private LinearLayout mockScreen;
    private TextView mockTitle;
    private TextView mockBody;
    private Button mockButton;
    private LinearLayout mockCard;
    private TextView mockCardText;

    private ThemeEditor(MainActivity activity, File projectDir,
                        boolean useDx, ProjectTheme initial,
                        Callback callback) {
        this.activity = activity;
        this.projectDir = projectDir;
        this.useDx = useDx;
        this.callback = callback;
        this.theme = initial == null
                ? ProjectTheme.fromIde(!Theme.isLight(), ideAccentHex())
                : initial.copy();
    }

    public static void show(MainActivity activity, File projectDir,
                     boolean useDx, ProjectTheme initial,
                     Callback callback) {
        new ThemeEditor(activity, projectDir, useDx, initial, callback)
                .open();
    }

    public static String ideAccentHex() {
        return String.format(Locale.US, "#%06X", Theme.ACCENT & 0xFFFFFF);
    }

    private void refreshPreview() {
        int bg = ProjectIcon.parseColor(theme.background, 0xFF0B0F14);
        int surface = ProjectIcon.parseColor(theme.surface, 0xFF1C1C1E);
        int text = ProjectIcon.parseColor(theme.text, 0xFFF5F5F7);
        int primary = ProjectIcon.parseColor(theme.primary, Theme.ACCENT);
        mockScreen.setBackground(UiStyle.bg(activity, bg, 18));
        mockTitle.setTextColor(text);
        mockBody.setTextColor(text);
        mockCard.setBackground(UiStyle.bg(activity, surface, 14));
        mockCardText.setTextColor(text);
        mockButton.setBackground(UiStyle.bg(activity, primary, 12));
        mockButton.setTextColor(0xFFFFFFFF);
    }

    private void open() {
        // Prévia fixa: mock de tela do aplicativo gerado.
        LinearLayout header = UiLayout.column(activity);
        mockScreen = UiLayout.column(activity);
        UiLayout.padding(activity, mockScreen, 16, 14, 16, 14);
        mockTitle = UiText.heading(activity, I18n.t("s636"));
        mockScreen.addView(mockTitle, UiLayout.matchWrap());
        mockScreen.addView(UiLayout.spacer(activity, 4));
        mockBody = UiText.body(activity,
                I18n.t("s637"));
        mockScreen.addView(mockBody, UiLayout.matchWrap());
        mockScreen.addView(UiLayout.spacer(activity, 12));
        mockCard = UiLayout.column(activity);
        UiLayout.padding(activity, mockCard, 12, 10, 12, 10);
        mockCardText = UiText.body(activity, I18n.t("s638"));
        mockCard.addView(mockCardText, UiLayout.matchWrap());
        mockScreen.addView(mockCard, UiLayout.matchWrap());
        mockScreen.addView(UiLayout.spacer(activity, 12));
        mockButton = new Button(activity);
        mockButton.setText(I18n.t("s639"));
        mockButton.setAllCaps(false);
        mockScreen.addView(mockButton, UiLayout.matchWrap());
        header.addView(mockScreen, UiLayout.matchWrap());

        LinearLayout form = UiLayout.column(activity);
        form.addView(UiText.caption(activity,
                I18n.t("s640")
                        + I18n.t("s679")),
                UiLayout.matchWrap());
        form.addView(UiLayout.spacer(activity, 14));
        form.addView(UiText.sectionLabel(activity, I18n.t("s641")));
        form.addView(UiLayout.spacer(activity, 8));
        form.addView(Widgets.chipChoice(activity,
                new String[]{I18n.t("s_ui_follow_the_ide"), I18n.t("s_ui_dark"), I18n.t("s_ui_light"),
                        I18n.t("s_ui_custom")},
                new String[]{ProjectTheme.MODE_IDE,
                        ProjectTheme.MODE_DARK, ProjectTheme.MODE_LIGHT,
                        ProjectTheme.MODE_CUSTOM},
                theme.mode,
                new Widgets.ChoiceListener() {
                    @Override public void onChoice(String value) {
                        theme.applyMode(value, !Theme.isLight(),
                                ideAccentHex());
                        refreshPreview();
                    }
                }), UiLayout.matchWrap());
        form.addView(UiLayout.spacer(activity, 16));
        form.addView(colorRow(I18n.t("s_ui_main_color_accent"),
                new ColorAction() {
                    @Override public void apply(String hex) {
                        theme.primary = hex;
                        theme.mode = ProjectTheme.MODE_CUSTOM;
                    }
                }));
        form.addView(colorRow(I18n.t("s183"), new ColorAction() {
            @Override public void apply(String hex) {
                theme.background = hex;
                theme.mode = ProjectTheme.MODE_CUSTOM;
            }
        }));
        form.addView(colorRow(I18n.t("s642"), new ColorAction() {
            @Override public void apply(String hex) {
                theme.surface = hex;
                theme.mode = ProjectTheme.MODE_CUSTOM;
            }
        }));
        form.addView(colorRow(I18n.t("s_ui_text_color"), new ColorAction() {
            @Override public void apply(String hex) {
                theme.text = hex;
                theme.mode = ProjectTheme.MODE_CUSTOM;
            }
        }));

        refreshPreview();
        Dialogs.customPinned(activity, I18n.t("s24"), header, form,
                I18n.t("s643"), new Runnable() {
                    @Override public void run() { save(); }
                });
    }

    private interface ColorAction {
        void apply(String hex);
    }

    private View colorRow(String label, final ColorAction action) {
        LinearLayout box = UiLayout.column(activity);
        box.addView(UiText.body(activity, label), UiLayout.matchWrap());
        box.addView(UiLayout.spacer(activity, 8));
        LinearLayout row = UiLayout.row(activity);
        for (final String hex : COLORS) {
            View swatch = new View(activity);
            int size = Theme.dp(activity, 30);
            LinearLayout.LayoutParams params = UiLayout.lp(size, size);
            UiLayout.withMargins(activity, params, 0, 0, 8, 8);
            swatch.setLayoutParams(params);
            swatch.setBackground(UiStyle.bgStroke(activity,
                    ProjectIcon.parseColor(hex, 0xFF000000), 15,
                    Theme.STROKE));
            swatch.setContentDescription(hex);
            swatch.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    action.apply(hex);
                    refreshPreview();
                }
            });
            row.addView(swatch);
        }
        android.widget.HorizontalScrollView scroll =
                new android.widget.HorizontalScrollView(activity);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.addView(row);
        box.addView(scroll, UiLayout.matchWrap());
        box.addView(UiLayout.spacer(activity, 10));
        return box;
    }

    private void save() {
        if (projectDir == null) {
            callback.onDone(theme.copy());
            return;
        }
        final ProjectTheme toSave = theme.copy();
        activity.runAsync(new Runnable() {
            @Override public void run() {
                try {
                    toSave.apply(projectDir, useDx);
                    activity.postUi(new Runnable() {
                        @Override public void run() {
                            callback.onDone(toSave);
                            activity.notice(I18n.t("s644"));
                        }
                    });
                } catch (final Exception e) {
                    activity.postUi(new Runnable() {
                        @Override public void run() {
                            activity.notice(MainActivity.messageOf(e));
                        }
                    });
                }
            }
        });
    }
}
