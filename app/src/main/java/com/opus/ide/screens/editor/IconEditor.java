package com.opus.ide.screens.editor;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.opus.engine.Files;
import com.opus.engine.ProjectIcon;
import com.opus.ui.core.I18n;
import com.opus.ui.components.Dialogs;
import com.opus.ui.components.OpusSlider;
import com.opus.ui.theme.Theme;
import com.opus.ui.core.Ui;

import java.io.File;
import java.io.InputStream;
import com.opus.ide.core.MainActivity;
import com.opus.ide.components.Widgets;
import com.opus.ui.core.UiStyle;
import com.opus.ui.core.UiLayout;
import com.opus.ui.core.UiText;
import com.opus.ui.core.UiButtons;
import com.opus.ui.core.UiRows;

/**
 * Editor da foto do projeto: criar por XML (forma, bordas,
 * cores, gradiente, símbolo, sliders), importar imagem ou
 * apagar a foto. Não é obrigatório ter foto.
 */
public final class IconEditor {

    public final IconSymbolsSection symbolsSection = new IconSymbolsSection(this);
    static final String[] SYMBOL_NAMES = {
            I18n.t("s_ui_diamond"), I18n.t("s176"), I18n.t("s_ui_square"), I18n.t("s187"),
            I18n.t("s_ui_star"), I18n.t("s188"), I18n.t("s_ui_bolt"), I18n.t("s_ui_moon"), I18n.t("s_ui_none")
    };
    String customXmlText;
    public final IconImageActions imageActions = new IconImageActions(this);

    public interface Callback {
        /** icon null = foto apagada/padrão. */
        void onDone(ProjectIcon icon, byte[] imageBytes);
    }

    static final String[] COLORS = {
            "#6E56CF", "#8B7CFF", "#2DD4BF", "#22C55E", "#84CC16",
            "#EAB308", "#F97316", "#EF4444", "#EC4899", "#3B82F6",
            "#06B6D4", "#0B0F14", "#1F2937", "#64748B", "#FFFFFF",
            "#000000"
    };

    final MainActivity activity;
    final File projectDir;      // null na criação
    final Callback callback;
    ProjectIcon icon;
    byte[] imageBytes;
    Bitmap imageBitmap;
    IconPreviewView preview;
    IconPreviewView previewList;
    IconPreviewView previewLauncher;
    TextView modeLabel;
    LinearLayout customSymbolsBox;
    LinearLayout symbolPickerBox;

    IconEditor(MainActivity activity, File projectDir,
                       ProjectIcon initial, Callback callback) {
        this.activity = activity;
        this.projectDir = projectDir;
        this.callback = callback;
        this.icon = initial == null ? new ProjectIcon() : initial.copy();
        if (projectDir != null && this.icon.image) {
            File original = ProjectIcon.originalImageFile(projectDir);
            File file = original.isFile() ? original
                    : ProjectIcon.imageFile(projectDir);
            if (file.isFile()) {
                imageBitmap = BitmapFactory.decodeFile(
                        file.getAbsolutePath());
                try {
                    imageBytes = Files.readBytes(file);
                } catch (Exception ignored) {
                }
            }
        }
    }

    public static void show(MainActivity activity, File projectDir,
                     ProjectIcon initial, Callback callback) {
        new IconEditor(activity, projectDir, initial, callback).open();
    }

    void refreshPreview() {
        android.graphics.Bitmap bitmap =
                icon.image ? imageBitmap : null;
        preview.setIcon(icon, bitmap);
        if (previewList != null) previewList.setIcon(icon, bitmap);
        if (previewLauncher != null) {
            previewLauncher.setIcon(icon, bitmap);
        }
        modeLabel.setText(icon.image
                ? I18n.t("s_ui_imported_photo_image")
                : I18n.t("s_ui_photo_created_by_xml_vector_drawable"));
    }

    void open() {
        LinearLayout form = UiLayout.column(activity);

        // Cabecalho fixo: previa sempre visivel enquanto os
        // controles rolam embaixo.
        LinearLayout header = UiLayout.column(activity);
        LinearLayout previewRow = UiLayout.row(activity);
        previewRow.setGravity(Gravity.CENTER_VERTICAL);
        preview = new IconPreviewView(activity);
        int previewSize = Theme.dp(activity, 96);
        preview.setLayoutParams(UiLayout.lp(previewSize, previewSize));
        previewRow.addView(preview);

        LinearLayout side = UiLayout.column(activity);
        LinearLayout minis = UiLayout.row(activity);
        previewList = new IconPreviewView(activity);
        int listSize = Theme.dp(activity, 44);
        previewList.setLayoutParams(UiLayout.lp(listSize, listSize));
        minis.addView(previewList);
        LinearLayout launcherBox = UiLayout.column(activity);
        launcherBox.setGravity(Gravity.CENTER_HORIZONTAL);
        previewLauncher = new IconPreviewView(activity);
        int launcherSize = Theme.dp(activity, 44);
        previewLauncher.setLayoutParams(
                UiLayout.lp(launcherSize, launcherSize));
        launcherBox.addView(previewLauncher);
        launcherBox.addView(UiText.caption(activity, "App"));
        LinearLayout.LayoutParams launcherParams =
                UiLayout.lp(LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
        UiLayout.withMargins(activity, launcherParams, 16, 0, 0, 0);
        minis.addView(launcherBox, launcherParams);
        side.addView(minis, UiLayout.matchWrap());
        side.addView(UiLayout.spacer(activity, 4));
        side.addView(UiText.caption(activity,
                I18n.t("s171")), UiLayout.matchWrap());
        modeLabel = UiText.caption(activity, "");
        side.addView(modeLabel, UiLayout.matchWrap());
        LinearLayout.LayoutParams sideParams = UiLayout.weight(1);
        UiLayout.withMargins(activity, sideParams, 16, 0, 0, 0);
        previewRow.addView(side, sideParams);
        header.addView(previewRow, UiLayout.matchWrap());

        LinearLayout actions = UiLayout.row(activity);
        Button importButton = UiButtons.ghost(activity, I18n.t("s655"),
                new View.OnClickListener() {
                    @Override public void onClick(View v) { imageActions.importImage(); }
                });
        actions.addView(importButton, UiLayout.weight(1));
        Button xmlButton = UiButtons.ghost(activity, I18n.t("s172"),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        icon.image = false;
                        refreshPreview();
                    }
                });
        LinearLayout.LayoutParams xmlParams = UiLayout.weight(1);
        UiLayout.withMargins(activity, xmlParams, 10, 0, 0, 0);
        actions.addView(xmlButton, xmlParams);
        form.addView(actions, UiLayout.matchWrap());
        form.addView(UiLayout.spacer(activity, 10));
        Button editXml = UiButtons.ghost(activity, I18n.t("s656"),
                new View.OnClickListener() {
                    @Override public void onClick(View v) { symbolsSection.showXmlEditor(); }
                });
        form.addView(editXml, UiLayout.matchWrap());
        form.addView(UiLayout.spacer(activity, 6));
        form.addView(UiText.caption(activity,
                I18n.t("s173")
                        + I18n.t("s174")), UiLayout.matchWrap());
        form.addView(UiLayout.spacer(activity, 16));

        form.addView(UiText.sectionLabel(activity, I18n.t("s_ui_imported_image")));
        form.addView(UiLayout.spacer(activity, 8));
        form.addView(Widgets.chipChoice(activity,
                new String[]{I18n.t("s175"), I18n.t("s_ui_fit_whole"),
                        I18n.t("s_ui_stretch")},
                new String[]{"crop", "fit", "stretch"},
                icon.imageFit,
                new Widgets.ChoiceListener() {
                    @Override public void onChoice(String value) {
                        icon.imageFit = value;
                        if (imageBitmap != null) icon.image = true;
                        refreshPreview();
                    }
                }), UiLayout.matchWrap());
        form.addView(UiLayout.spacer(activity, 8));
        form.addView(slider(I18n.t("s_ui_image_zoom"),
                50, 300, 5, icon.imageScale,
                new SliderAction() {
                    @Override public void apply(int value) {
                        icon.imageScale = value;
                        if (imageBitmap != null) icon.image = true;
                    }
                }, false), UiLayout.matchWrap());
        form.addView(slider(I18n.t("s_ui_move_image"),
                -54, 54, 1, icon.imageOffsetX,
                new SliderAction() {
                    @Override public void apply(int value) {
                        icon.imageOffsetX = value;
                        if (imageBitmap != null) icon.image = true;
                    }
                }, false), UiLayout.matchWrap());
        form.addView(slider(I18n.t("s_ui_move_image_2"),
                -54, 54, 1, icon.imageOffsetY,
                new SliderAction() {
                    @Override public void apply(int value) {
                        icon.imageOffsetY = value;
                        if (imageBitmap != null) icon.image = true;
                    }
                }, false), UiLayout.matchWrap());
        form.addView(UiLayout.spacer(activity, 16));

        form.addView(UiText.sectionLabel(activity, I18n.t("s_ui_shape")));
        form.addView(UiLayout.spacer(activity, 8));
        form.addView(Widgets.chipChoice(activity,
                new String[]{I18n.t("s_ui_rounded"), I18n.t("s_ui_square_2"), I18n.t("s176")},
                new String[]{ProjectIcon.SHAPE_ROUNDED,
                        ProjectIcon.SHAPE_SQUARE,
                        ProjectIcon.SHAPE_CIRCLE},
                icon.shape,
                new Widgets.ChoiceListener() {
                    @Override public void onChoice(String value) {
                        icon.shape = value;
                        refreshPreview();
                    }
                }), UiLayout.matchWrap());
        form.addView(UiLayout.spacer(activity, 14));

        form.addView(slider(I18n.t("s_ui_edges_rounding"),
                0, 54, 1, icon.cornerRadius,
                new SliderAction() {
                    @Override public void apply(int value) {
                        icon.cornerRadius = value;
                    }
                }), UiLayout.matchWrap());
        form.addView(slider(I18n.t("s_ui_border_thickness"),
                0, 12, 1, icon.borderWidth,
                new SliderAction() {
                    @Override public void apply(int value) {
                        icon.borderWidth = value;
                    }
                }), UiLayout.matchWrap());
        form.addView(slider(I18n.t("s_ui_inner_margin"),
                0, 24, 1, icon.padding,
                new SliderAction() {
                    @Override public void apply(int value) {
                        icon.padding = value;
                    }
                }), UiLayout.matchWrap());
        form.addView(slider(I18n.t("s177"),
                16, 96, 2, icon.symbolSize,
                new SliderAction() {
                    @Override public void apply(int value) {
                        icon.symbolSize = value;
                    }
                }), UiLayout.matchWrap());
        form.addView(slider(I18n.t("s178"),
                0, 315, 45, icon.gradientAngle,
                new SliderAction() {
                    @Override public void apply(int value) {
                        icon.gradientAngle = value;
                    }
                }), UiLayout.matchWrap());
        form.addView(UiLayout.spacer(activity, 6));

        form.addView(UiRows.switchRow(activity, I18n.t("s_ui_gradient"),
                I18n.t("s179"),
                icon.gradient, new UiRows.ToggleListener() {
                    @Override public void onToggle(boolean checked) {
                        icon.gradient = checked;
                        refreshPreview();
                    }
                }), UiLayout.matchWrap());
        form.addView(UiLayout.spacer(activity, 14));

        form.addView(UiText.sectionLabel(activity, I18n.t("s180")));
        form.addView(UiLayout.spacer(activity, 8));
        symbolPickerBox = UiLayout.column(activity);
        form.addView(symbolPickerBox, UiLayout.matchWrap());
        symbolsSection.renderSymbolPicker();
        form.addView(UiLayout.spacer(activity, 12));
        form.addView(UiText.body(activity, I18n.t("s181")),
                UiLayout.matchWrap());
        form.addView(UiLayout.spacer(activity, 8));
        customSymbolsBox = UiLayout.column(activity);
        form.addView(customSymbolsBox, UiLayout.matchWrap());
        symbolsSection.renderCustomSymbols();
        Button createSymbol = UiButtons.ghost(activity,
                I18n.t("s182"),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        symbolsSection.showSymbolCreator();
                    }
                });
        form.addView(createSymbol, UiLayout.matchWrap());
        form.addView(UiLayout.spacer(activity, 16));

        form.addView(colorRow(I18n.t("s183"), new ColorAction() {
            @Override public void apply(String hex) {
                icon.background = hex;
            }
        }));
        form.addView(colorRow(I18n.t("s_ui_second_color_gradient"), new ColorAction() {
            @Override public void apply(String hex) {
                icon.background2 = hex;
            }
        }));
        form.addView(colorRow(I18n.t("s_ui_border_color"), new ColorAction() {
            @Override public void apply(String hex) {
                icon.borderColor = hex;
                if (icon.borderWidth == 0) icon.borderWidth = 3;
            }
        }));
        form.addView(colorRow(I18n.t("s184"), new ColorAction() {
            @Override public void apply(String hex) {
                icon.symbolColor = hex;
            }
        }));
        form.addView(UiLayout.spacer(activity, 16));

        Button delete = UiButtons.danger(activity, I18n.t("s_ui_delete_photo"),
                new View.OnClickListener() {
                    @Override public void onClick(View v) { imageActions.deletePhoto(); }
                });
        form.addView(delete, UiLayout.matchWrap());

        refreshPreview();
        Dialogs.customPinned(activity, I18n.t("s23"), header, form,
                I18n.t("s185"),
                new Runnable() {
                    @Override public void run() { imageActions.save(); }
                });
    }

    interface SliderAction {
        void apply(int value);
    }

    View slider(String label, int min, int max, int step,
                        int value, final SliderAction action) {
        return slider(label, min, max, step, value, action, true);
    }

    View slider(String label, int min, int max, int step,
                        int value, final SliderAction action,
                        final boolean xmlMode) {
        LinearLayout box = UiLayout.column(activity);
        LinearLayout row = UiLayout.row(activity);
        row.addView(UiText.body(activity, label), UiLayout.weight(1));
        final TextView valueView = UiText.caption(activity,
                String.valueOf(value));
        row.addView(valueView);
        box.addView(row, UiLayout.matchWrap());
        OpusSlider slider = new OpusSlider(activity, min, max, step, value);
        slider.setListener(new OpusSlider.Listener() {
            @Override public void onSlide(int v) {
                action.apply(v);
                valueView.setText(String.valueOf(v));
                refreshPreview();
            }
            @Override public void onRelease(int v) {
                action.apply(v);
                refreshPreview();
            }
        });
        box.addView(slider, UiLayout.matchWrap());
        return box;
    }

    interface ColorAction {
        void apply(String hex);
    }

    View colorRow(String label, final ColorAction action) {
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
                    symbolsSection.renderSymbolPicker();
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
}
