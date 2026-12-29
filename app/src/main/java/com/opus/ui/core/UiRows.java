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

/** Cartões, campos e linhas de configuração. */
public final class UiRows {

    private UiRows() {}

    public static LinearLayout card(Context ctx) {
        LinearLayout c = UiLayout.column(ctx);
        UiStyle.tagBackground(c, Theme.ROLE_SURFACE, Theme.RADIUS_CARD, Theme.ROLE_STROKE);
        c.setElevation(Theme.dp(ctx, DesignTokens.ELEVATION_CARD));
        UiLayout.padding(ctx, c, DesignTokens.SPACE_XL, DesignTokens.SPACE_XL, DesignTokens.SPACE_XL, DesignTokens.SPACE_XL);
        return c;
    }

    public static EditText input(Context ctx, String hint, boolean singleLine) {
        EditText e = new EditText(ctx);
        e.setHint(hint);
        Ui.Style style = UiStyle.styleOf(e);
        style.textRole = Theme.ROLE_TEXT;
        style.hintRole = Theme.ROLE_FAINT;
        style.bgRole = Theme.ROLE_SURFACE_2;
        style.strokeRole = Theme.ROLE_SURFACE_2;
        style.radiusDp = Theme.RADIUS_INPUT;
        UiStyle.applyStyle(e);
        e.setTextSize(Theme.sp(DesignTokens.TYPE_BUTTON));
        e.setTypeface(Theme.font(false));
        UiLayout.padding(ctx, e, DesignTokens.SPACE_LG, DesignTokens.SPACE_MD, DesignTokens.SPACE_LG, DesignTokens.SPACE_MD);
        e.setMinHeight(Theme.dp(ctx, DesignTokens.TOUCH_MIN));
        e.setSingleLine(singleLine);
        if (singleLine) {
            e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        }
        return e;
    }

    public static View statusDot(Context ctx, int color) {
        View v = new View(ctx);
        int size = Theme.dp(ctx, 9);
        v.setLayoutParams(UiLayout.lp(size, size));
        Ui.Style style = UiStyle.styleOf(v);
        style.statusDot = true;
        int role = Theme.roleOfColor(color);
        style.bgRole = role == Theme.ROLE_NONE ? Theme.ROLE_ACCENT : role;
        UiStyle.applyStyle(v);
        return v;
    }

    public static LinearLayout statusRow(Context ctx, int dotColor, String label) {
        LinearLayout r = UiLayout.row(ctx);
        r.addView(statusDot(ctx, dotColor));
        TextView t = UiText.muted(ctx, label);
        t.setLayoutParams(UiLayout.withMargins(ctx, UiLayout.matchWrap(), 8, 0, 0, 0));
        r.addView(t);
        return r;
    }

    // ---------- configurações ----------

    public interface ToggleListener {
        void onToggle(boolean checked);
    }

    /** Interruptor desenhado da IDE, já ligado ao listener. */
    public static OpusToggle toggle(Context ctx, boolean checked,
                                    final ToggleListener listener) {
        OpusToggle toggle = new OpusToggle(ctx);
        toggle.setCheckedSilently(checked);
        toggle.setOnCheckedChangeListener(
                new OpusToggle.OnCheckedChangeListener() {
                    @Override public void onCheckedChanged(
                            OpusToggle t, boolean isChecked) {
                        if (listener != null) listener.onToggle(isChecked);
                    }
                });
        return toggle;
    }

    public interface ValueChoiceListener {
        void onChoice(String value);
    }

    /**
     * Lista de botões agrupados (segmented) com indicador deslizante.
     * Pronta para substituir grupos de chips: passe rótulos e valores;
     * o retorno é o OpusSegmented (dá para setSelectedIndex depois).
     */
    public static OpusSegmented segmentedChoice(
            Context ctx, String[] labels, final String[] values,
            String selectedValue, final ValueChoiceListener listener) {
        int selected = 0;
        if (values != null) {
            for (int i = 0; i < values.length; i++) {
                if (values[i] != null && values[i].equals(selectedValue)) {
                    selected = i;
                    break;
                }
            }
        }
        OpusSegmented segmented = new OpusSegmented(ctx, labels, selected,
                new OpusSegmented.OnSelectionListener() {
                    @Override public void onSelected(int index, String label) {
                        if (listener != null && values != null
                                && index < values.length) {
                            listener.onChoice(values[index]);
                        }
                    }
                });
        segmented.setContentDescription(I18n.t("s651"));
        return segmented;
    }

    /** Segmented simples por índice. */
    public static OpusSegmented segmented(
            Context ctx, String[] labels, int selectedIndex,
            OpusSegmented.OnSelectionListener listener) {
        OpusSegmented segmented =
                new OpusSegmented(ctx, labels, selectedIndex, listener);
        segmented.setContentDescription(I18n.t("s651"));
        return segmented;
    }

    /** Linha de configuração com título, descrição e interruptor. */
    public static LinearLayout switchRow(Context ctx, String title, String description,
                                         boolean checked, final ToggleListener listener) {
        LinearLayout row = UiLayout.row(ctx);
        row.setMinimumHeight(Theme.dp(ctx, DesignTokens.ROW_MIN_HEIGHT));
        // Respiro vertical: cada interruptor é um bloco próprio,
        // não gruda no vizinho de cima/baixo.
        UiLayout.padding(ctx, row, 0, 6, 0, 6);
        LinearLayout texts = UiLayout.column(ctx);
        texts.addView(UiText.body(ctx, title));
        if (description != null && !description.isEmpty()) {
            TextView desc = UiText.caption(ctx, description);
            desc.setLayoutParams(UiLayout.withMargins(ctx,
                    UiLayout.matchWrap(), 0, 2, 0, 0));
            texts.addView(desc);
        }
        row.addView(texts, UiLayout.weight(1));
        final OpusToggle toggle = toggle(ctx, checked, listener);
        toggle.setContentDescription(title);
        LinearLayout.LayoutParams toggleParams = UiLayout.lp(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        UiLayout.withMargins(ctx, toggleParams, DesignTokens.SPACE_MD, 0, 0, 0);
        row.addView(toggle, toggleParams);
        row.setClickable(true);
        row.setContentDescription(title);
        row.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (toggle.isEnabled()) {
                    toggle.setChecked(!toggle.isChecked(), true);
                }
            }
        });
        return row;
    }

    /** Linha de configuração que abre algo ao tocar, com valor à direita. */
    public static LinearLayout valueRow(Context ctx, String title, String description,
                                        String value, View.OnClickListener click) {
        return valueRow(ctx, null, title, description, value, click);
    }

    /** Mesma linha, com ícone por nome antes do texto. */
    public static LinearLayout valueRow(Context ctx, String iconName,
                                        String title, String description,
                                        String value, View.OnClickListener click) {
        LinearLayout row = UiLayout.row(ctx);
        row.setMinimumHeight(Theme.dp(ctx, DesignTokens.ROW_MIN_HEIGHT));
        row.setContentDescription(title);
        if (iconName != null && !iconName.isEmpty()) {
            com.opus.ui.icon.Icon icon = UiButtons.icon(ctx, iconName, 22,
                    Theme.ROLE_ACCENT);
            icon.setLayoutParams(UiLayout.withMargins(ctx, UiLayout.lp(
                    Theme.dp(ctx, 22), Theme.dp(ctx, 22)), 0, 0, 12, 0));
            row.addView(icon);
        }
        LinearLayout texts = UiLayout.column(ctx);
        texts.addView(UiText.body(ctx, title));
        if (description != null && !description.isEmpty()) {
            TextView desc = UiText.caption(ctx, description);
            desc.setLayoutParams(UiLayout.withMargins(ctx,
                    UiLayout.matchWrap(), 0, 2, 0, 0));
            texts.addView(desc);
        }
        if (value != null && !value.isEmpty()) {
            // Valor embaixo do texto, ocupando a largura:
            // nome/pacote longo nao fica espremido do lado.
            TextView v = UiText.muted(ctx, value);
            v.setLayoutParams(UiLayout.withMargins(ctx, UiLayout.lp(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT), 0, 4, 0, 0));
            texts.addView(v);
        }
        row.addView(texts, UiLayout.weight(1));
        // Seta, clique e ripple só quando a linha faz algo de
        // verdade: linha só de leitura (versão, ferramentas)
        // não pode fingir que é botão.
        boolean interactive = click != null;
        if (interactive) {
            TextView arrow = UiText.text(ctx, "›", 20, Theme.FAINT, false);
            arrow.setLayoutParams(UiLayout.withMargins(ctx, UiLayout.lp(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT),
                    6, 0, 0, 0));
            row.addView(arrow);
            row.setClickable(true);
            row.setOnClickListener(click);
        }
        UiLayout.padding(ctx, row, DesignTokens.SPACE_SM, 10,
                DesignTokens.SPACE_SM, 10);
        Ui.Style rowStyle = UiStyle.styleOf(row);
        rowStyle.bgRole = Theme.ROLE_SURFACE;
        rowStyle.strokeRole = Theme.ROLE_SURFACE;
        rowStyle.radiusDp = DesignTokens.RADIUS_MD;
        // Ripple recortado para a linha responder ao toque.
        rowStyle.ripple = interactive;
        UiStyle.applyStyle(row);
        return row;
    }

    // ---------- utilidades ----------

    /** Aviso limpo no tema da IDE (OpusNotice), sem Toast. */
    public static void notice(Context ctx, String message) {
        OpusNotice.show(ctx, message);
    }

    public static void copy(Context ctx, String label, String value) {
        ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText(label, value));
            notice(ctx, I18n.t("s_ui_copied"));
        }
    }
}
