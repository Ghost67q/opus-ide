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

/** Editor de ícone: símbolos e XML. */
public final class IconSymbolsSection {

    public final IconEditor host;

    public IconSymbolsSection(IconEditor host) {
        this.host = host;
    }

    /**
     * Grade de miniaturas reais dos símbolos, com padrão
     * fixo: 5 colunas de largura igual (última linha
     * completada com espaços), célula de altura fixa,
     * miniatura fixa e nome em uma linha só.
     */
    void renderSymbolPicker() {
        if (host.symbolPickerBox == null) return;
        host.symbolPickerBox.removeAllViews();
        final int columns = 5;
        int cellHeight = Theme.dp(host.activity, 86);
        LinearLayout row = null;
        for (int i = 0; i < ProjectIcon.SYMBOLS.length; i++) {
            if (i % columns == 0) {
                row = UiLayout.row(host.activity);
                host.symbolPickerBox.addView(row, UiLayout.matchWrap());
                host.symbolPickerBox.addView(UiLayout.spacer(host.activity, 8));
            }
            final String symbol = ProjectIcon.SYMBOLS[i];
            LinearLayout cell = UiLayout.column(host.activity);
            cell.setGravity(Gravity.CENTER_HORIZONTAL
                    | Gravity.CENTER_VERTICAL);
            boolean selected = symbol.equals(host.icon.symbol)
                    && !host.icon.image;
            UiLayout.padding(host.activity, cell, 4, 6, 4, 6);
            cell.setBackground(selected
                    ? UiStyle.bgStroke(host.activity, Theme.SURFACE_2, 14,
                            Theme.ACCENT)
                    : UiStyle.bg(host.activity, Theme.SURFACE_2, 14));
            IconPreviewView mini = new IconPreviewView(host.activity);
            int size = Theme.dp(host.activity, 44);
            mini.setLayoutParams(UiLayout.lp(size, size));
            ProjectIcon miniIcon = host.icon.copy();
            miniIcon.image = false;
            miniIcon.symbol = symbol;
            miniIcon.symbolSize = 56;
            miniIcon.padding = 0;
            miniIcon.borderWidth = 0;
            mini.setIcon(miniIcon, null);
            cell.addView(mini);
            android.widget.TextView label = UiText.caption(host.activity,
                    host.SYMBOL_NAMES[i]);
            label.setSingleLine(true);
            label.setEllipsize(android.text.TextUtils
                    .TruncateAt.END);
            label.setGravity(Gravity.CENTER);
            label.setIncludeFontPadding(false);
            LinearLayout.LayoutParams labelParams =
                    UiLayout.lp(LinearLayout.LayoutParams.MATCH_PARENT,
                            Theme.dp(host.activity, 18));
            UiLayout.withMargins(host.activity, labelParams, 0, 4, 0, 0);
            cell.addView(label, labelParams);
            cell.setClickable(true);
            cell.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    host.icon.symbol = symbol;
                    host.icon.image = false;
                    host.refreshPreview();
                    renderSymbolPicker();
                    renderCustomSymbols();
                }
            });
            LinearLayout.LayoutParams params =
                    new LinearLayout.LayoutParams(0, cellHeight, 1f);
            if (i % columns != 0) {
                UiLayout.withMargins(host.activity, params, 8, 0, 0, 0);
            }
            row.addView(cell, params);
        }
        // Completa a ultima linha para as larguras nao mudarem.
        int remainder = ProjectIcon.SYMBOLS.length % columns;
        if (remainder != 0 && row != null) {
            for (int i = remainder; i < columns; i++) {
                LinearLayout.LayoutParams params =
                        new LinearLayout.LayoutParams(0, cellHeight, 1f);
                UiLayout.withMargins(host.activity, params, 8, 0, 0, 0);
                row.addView(new View(host.activity), params);
            }
        }
    }

    // ---------- símbolos próprios ----------

    private static final class SavedSymbol {
        String name;
        String path;
    }

    File symbolsFile() {
        return new File(host.activity.getFilesDir(), "custom-symbols.json");
    }

    java.util.List<SavedSymbol> loadSymbols() {
        java.util.List<SavedSymbol> out =
                new java.util.ArrayList<SavedSymbol>();
        try {
            File file = symbolsFile();
            if (!file.isFile()) return out;
            org.json.JSONArray array =
                    new org.json.JSONArray(Files.readText(file));
            for (int i = 0; i < array.length(); i++) {
                org.json.JSONObject item = array.getJSONObject(i);
                SavedSymbol symbol = new SavedSymbol();
                symbol.name = item.optString("name", I18n.t("s180"));
                symbol.path = item.optString("path", "");
                if (!symbol.path.isEmpty()) out.add(symbol);
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    void saveSymbols(java.util.List<SavedSymbol> symbols) {
        try {
            org.json.JSONArray array = new org.json.JSONArray();
            for (SavedSymbol symbol : symbols) {
                org.json.JSONObject item = new org.json.JSONObject();
                item.put("name", symbol.name);
                item.put("path", symbol.path);
                array.put(item);
            }
            Files.writeText(symbolsFile(), array.toString(2));
        } catch (Exception e) {
            host.activity.notice(MainActivity.messageOf(e));
        }
    }

    void renderCustomSymbols() {
        if (host.customSymbolsBox == null) return;
        host.customSymbolsBox.removeAllViews();
        java.util.List<SavedSymbol> symbols = loadSymbols();
        if (symbols.isEmpty()) {
            host.customSymbolsBox.addView(UiText.caption(host.activity,
                    I18n.t("s189")
                            + I18n.t("s_ui_the_xml_pathdata_and_it_stays_saved_here")
                            + I18n.t("s190")));
            host.customSymbolsBox.addView(UiLayout.spacer(host.activity, 8));
            return;
        }
        for (final SavedSymbol symbol : symbols) {
            LinearLayout row = UiLayout.row(host.activity);
            IconPreviewView mini = new IconPreviewView(host.activity);
            int size = Theme.dp(host.activity, 44);
            mini.setLayoutParams(UiLayout.lp(size, size));
            ProjectIcon miniIcon = host.icon.copy();
            miniIcon.image = false;
            miniIcon.symbol = "custom";
            miniIcon.customSymbolPath = symbol.path;
            mini.setIcon(miniIcon, null);
            row.addView(mini);
            LinearLayout texts = UiLayout.column(host.activity);
            texts.addView(UiText.body(host.activity, symbol.name));
            texts.addView(UiText.caption(host.activity,
                    "custom".equals(host.icon.symbol)
                            && symbol.path.equals(host.icon.customSymbolPath)
                            ? I18n.t("s_ui_in_use_now") : I18n.t("s191")));
            LinearLayout.LayoutParams textParams = UiLayout.weight(1);
            UiLayout.withMargins(host.activity, textParams, 12, 0, 0, 0);
            row.addView(texts, textParams);
            row.addView(UiButtons.compactIconButton(host.activity, "x", I18n.t("s192"),
                    new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            Dialogs.confirm(host.activity, I18n.t("s192"),
                                    I18n.t("s_ui_delete") + symbol.name + "\"?",
                                    I18n.t("s_ui_delete_2"), new Runnable() {
                                        @Override public void run() {
                                            java.util.List<SavedSymbol> all =
                                                    loadSymbols();
                                            for (int i = all.size() - 1;
                                                    i >= 0; i--) {
                                                if (all.get(i).path.equals(
                                                        symbol.path)
                                                        && all.get(i).name
                                                                .equals(symbol.name)) {
                                                    all.remove(i);
                                                }
                                            }
                                            saveSymbols(all);
                                            renderCustomSymbols();
                                        }
                                    });
                        }
                    }));
            row.setClickable(true);
            row.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    host.icon.symbol = "custom";
                    host.icon.customSymbolPath = symbol.path;
                    host.icon.customSymbolName = symbol.name;
                    host.icon.image = false;
                    host.refreshPreview();
                    renderCustomSymbols();
                }
            });
            host.customSymbolsBox.addView(row, UiLayout.matchWrap());
            host.customSymbolsBox.addView(UiLayout.spacer(host.activity, 8));
        }
    }

    void showSymbolCreator() {
        LinearLayout form = UiLayout.column(host.activity);
        form.addView(UiText.caption(host.activity,
                I18n.t("s193")
                        + I18n.t("s194")
                        + I18n.t("s195")
                        + I18n.t("s196")));
        form.addView(UiLayout.spacer(host.activity, 10));
        final android.widget.EditText name =
                Widgets.input(host.activity, I18n.t("s197"), "");
        form.addView(Widgets.labeled(host.activity, I18n.t("s7"), name),
                UiLayout.matchWrap());
        form.addView(UiLayout.spacer(host.activity, 10));
        final android.widget.EditText xml =
                UiRows.input(host.activity,
                        "<path android:pathData=\"M54,14 L90,90 L18,90 Z\" />",
                        false);
        xml.setTextSize(12);
        xml.setTypeface(android.graphics.Typeface.MONOSPACE);
        xml.setMinLines(5);
        form.addView(Widgets.labeled(host.activity, I18n.t("s198"), xml),
                UiLayout.matchWrap());
        Dialogs.custom(host.activity, I18n.t("s199"), form,
                I18n.t("s200"), new Runnable() {
                    @Override public void run() {
                        String path = extractPathData(
                                xml.getText().toString());
                        if (path == null || path.trim().isEmpty()) {
                            host.activity.notice(I18n.t("s201")
                                    + I18n.t("s_ui_in_this_xml"));
                            return;
                        }
                        String symbolName = name.getText().toString()
                                .trim();
                        if (symbolName.isEmpty()) {
                            symbolName = I18n.t("s202");
                        }
                        java.util.List<SavedSymbol> all = loadSymbols();
                        SavedSymbol symbol = new SavedSymbol();
                        symbol.name = symbolName;
                        symbol.path = path.trim();
                        all.add(symbol);
                        saveSymbols(all);
                        host.icon.symbol = "custom";
                        host.icon.customSymbolPath = symbol.path;
                        host.icon.customSymbolName = symbol.name;
                        host.icon.image = false;
                        host.refreshPreview();
                        renderCustomSymbols();
                        host.activity.notice(I18n.t("s203"));
                    }
                });
    }

    static String extractPathData(String xml) {
        if (xml == null) return null;
        java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("pathData\\s*=\\s*\"([^\"]+)\"")
                .matcher(xml);
        if (matcher.find()) return matcher.group(1);
        String trimmed = xml.trim();
        if (trimmed.matches("(?s)[Mm].*")) return trimmed;
        return null;
    }


    void showXmlEditor() {
        LinearLayout form = UiLayout.column(host.activity);
        form.addView(UiText.caption(host.activity,
                I18n.t("s204")
                        + I18n.t("s_ui_edit_directly_and_save_moving_the_sliders_later")
                        + I18n.t("s205")));
        form.addView(UiLayout.spacer(host.activity, 10));
        final android.widget.EditText editor =
                UiRows.input(host.activity, "<vector ...>", false);
        editor.setText(host.icon.currentXml(host.projectDir));
        editor.setTextSize(12);
        editor.setTypeface(android.graphics.Typeface.MONOSPACE);
        editor.setMinLines(12);
        form.addView(editor, UiLayout.matchWrap());
        Dialogs.custom(host.activity, I18n.t("s_ui_photo_xml"), form, I18n.t("s_ui_use_this_xml"),
                new Runnable() {
                    @Override public void run() {
                        String xml = editor.getText().toString().trim();
                        if (!xml.contains("<vector")
                                && !xml.contains("<shape")
                                && !xml.contains("<layer-list")
                                && !xml.contains("<adaptive-host.icon")) {
                            host.activity.notice(I18n.t("s206")
                                    + I18n.t("s_ui_vector_shape_or_layer_list"));
                            return;
                        }
                        host.customXmlText = xml;
                        host.icon.customXmlText = xml;
                        host.icon.customXml = true;
                        host.icon.image = false;
                        host.modeLabel.setText(I18n.t("s_ui_photo_from_custom_xml"));
                        host.activity.notice(I18n.t("s207"));
                    }
                });
    }
}
