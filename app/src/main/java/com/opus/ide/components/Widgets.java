package com.opus.ide.components;

import com.opus.ui.core.I18n;

import android.content.Context;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.opus.ui.theme.Theme;
import com.opus.ui.core.Ui;

import java.util.ArrayList;
import java.util.List;
import com.opus.ui.components.OpusSegmented;
import com.opus.ui.core.UiStyle;
import com.opus.ui.core.UiLayout;
import com.opus.ui.core.UiText;
import com.opus.ui.core.UiButtons;
import com.opus.ui.core.UiRows;

/** Ajudantes de tela do app (a ui-lib continua separada). */
public final class Widgets {

    private Widgets() {}

    public interface ChoiceListener {
        void onChoice(String value);
    }

    /** Permite trocar a seleção dos chips sem reconstruir a linha. */
    public static final class ChoiceController {
        private final String[] values;
        private final List<Button> buttons;

        ChoiceController(String[] values, List<Button> buttons) {
            this.values = values;
            this.buttons = buttons;
        }

        void setSelected(String value) {
            for (int i = 0; i < buttons.size(); i++) {
                UiStyle.setChipSelected(buttons.get(i), values[i].equals(value));
            }
        }
    }

    public static void setChoice(View chipChoiceView, String value) {
        if (chipChoiceView instanceof com.opus.ui.components.OpusSegmented
                && chipChoiceView.getTag() instanceof String[]) {
            String[] values = (String[]) chipChoiceView.getTag();
            for (int i = 0; i < values.length; i++) {
                if (values[i].equals(value)) {
                    ((com.opus.ui.components.OpusSegmented) chipChoiceView)
                            .setSelectedIndex(i, true);
                    return;
                }
            }
        }
    }

    /** Grupo de botões segmentado (ui-lib OpusSegmented). */
    public static View chipChoice(Context ctx, String[] labels, String[] values,
                           String selected, final ChoiceListener listener) {
        com.opus.ui.components.OpusSegmented segmented = UiRows.segmentedChoice(
                ctx, labels, values, selected,
                new UiRows.ValueChoiceListener() {
                    @Override public void onChoice(String value) {
                        if (listener != null) listener.onChoice(value);
                    }
                });
        segmented.setTag(values);
        return segmented;
    }

    public static android.widget.EditText input(Context ctx, String hint,
                                         String initial) {
        android.widget.EditText field = UiRows.input(ctx, hint, true);
        if (initial != null) field.setText(initial);
        return field;
    }

    public static LinearLayout labeled(Context ctx, String label, View field) {
        LinearLayout box = UiLayout.column(ctx);
        // Respiro do bloco inteiro: separa este campo do anterior
        // e do próximo em qualquer tela/sessão, sem depender de
        // spacer manual de quem monta a tela.
        UiLayout.padding(ctx, box, 0, 4, 0, 7);
        box.addView(UiText.caption(ctx, label));
        box.addView(UiLayout.spacer(ctx, 7));
        box.addView(field, UiLayout.matchWrap());
        return box;
    }

    public static LinearLayout section(Context ctx, String title, String subtitle) {
        LinearLayout card = UiRows.card(ctx);
        card.addView(UiText.heading(ctx, title));
        if (subtitle != null && !subtitle.isEmpty()) {
            card.addView(UiLayout.spacer(ctx, 4));
            card.addView(UiText.muted(ctx, subtitle));
        }
        card.addView(UiLayout.spacer(ctx, 14));
        return card;
    }

    public static String dateText(long time) {
        if (time <= 0) return "—";
        return new java.text.SimpleDateFormat("dd/MM/yyyy",
                java.util.Locale.US).format(new java.util.Date(time));
    }

    public static void addSpaced(Context ctx, LinearLayout parent, View child, int topDp) {
        LinearLayout.LayoutParams p = UiLayout.matchWrap();
        if (topDp > 0) UiLayout.withMargins(ctx, p, 0, topDp, 0, 0);
        parent.addView(child, p);
    }

    public static LinearLayout header(Context ctx, String title, String subtitle,
                               String backLabel, View.OnClickListener backClick) {
        LinearLayout box = UiLayout.column(ctx);
        if (backLabel != null) {
            // Voltar estilo iOS: só texto na cor de destaque.
            TextView back = UiText.text(ctx, "‹  " + backLabel, 16, Theme.ACCENT, false);
            back.setClickable(true);
            back.setOnClickListener(backClick);
            UiLayout.padding(ctx, back, 0, 4, 12, 4);
            LinearLayout row = UiLayout.row(ctx);
            row.addView(back, UiLayout.lp(LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT));
            box.addView(row);
            box.addView(UiLayout.spacer(ctx, 8));
        }
        box.addView(UiText.title(ctx, title));
        if (subtitle != null && !subtitle.isEmpty()) {
            box.addView(UiLayout.spacer(ctx, 4));
            box.addView(UiText.muted(ctx, subtitle));
        }
        return box;
    }

    public static TextView badge(Context ctx, String label, int color) {
        TextView badge = UiText.text(ctx, label, 11.5f, color, true);
        UiStyle.tagBackground(badge, Theme.ROLE_SURFACE_2, 999, Theme.ROLE_SURFACE_2);
        UiLayout.padding(ctx, badge, 9, 3, 9, 3);
        return badge;
    }

    /** Quadrado arredondado com inicial, estilo ícone de app (Xiaomi/iOS). */
    public static TextView avatar(Context ctx, String label, int colorRole) {
        String initial = label == null || label.trim().isEmpty()
                ? "?" : label.trim().substring(0, 1).toUpperCase();
        TextView avatar = UiText.text(ctx, initial, 20, Theme.ON_ACCENT, true);
        avatar.setGravity(android.view.Gravity.CENTER);
        UiStyle.tagBackground(avatar, colorRole, 14, colorRole);
        int size = Theme.dp(ctx, 48);
        avatar.setLayoutParams(UiLayout.lp(size, size));
        return avatar;
    }

    public interface StepperListener {
        void onValue(int value);
    }

    public static LinearLayout stepper(final Context ctx, String label, final int initial,
                                final int min, final int max, final int step,
                                final StepperListener listener) {
        LinearLayout row = UiLayout.row(ctx);
        UiLayout.padding(ctx, row, 0, 5, 0, 5);
        android.widget.TextView labelView = UiText.body(ctx, label);
        UiLayout.padding(ctx, labelView, 0, 0, 6, 0);
        row.addView(labelView, UiLayout.weight(1));
        final int[] value = new int[]{initial};
        final TextView display = UiText.text(ctx, String.valueOf(initial), 15, Theme.TEXT, true);
        display.setGravity(android.view.Gravity.CENTER);
        View minus = UiButtons.compactIconButton(ctx, "minus", I18n.t("s_ui_decrease"), null);
        View plus = UiButtons.compactIconButton(ctx, "plus", I18n.t("s_ui_increase"), null);
        minus.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                value[0] = Math.max(min, value[0] - step);
                display.setText(String.valueOf(value[0]));
                if (listener != null) listener.onValue(value[0]);
            }
        });
        plus.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                value[0] = Math.min(max, value[0] + step);
                display.setText(String.valueOf(value[0]));
                if (listener != null) listener.onValue(value[0]);
            }
        });
        row.addView(minus, UiLayout.lp(Theme.dp(ctx, 32), Theme.dp(ctx, 32)));
        LinearLayout.LayoutParams p = UiLayout.lp(Theme.dp(ctx, 56),
                LinearLayout.LayoutParams.WRAP_CONTENT);
        row.addView(display, p);
        row.addView(plus, UiLayout.lp(Theme.dp(ctx, 32), Theme.dp(ctx, 32)));
        return row;
    }
}
