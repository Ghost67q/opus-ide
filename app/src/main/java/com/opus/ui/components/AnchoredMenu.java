package com.opus.ui.components;

import android.content.Context;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.PopupWindow;

import com.opus.ui.core.UiButtons;
import com.opus.ui.core.UiLayout;
import com.opus.ui.core.UiStyle;
import com.opus.ui.theme.Theme;

/**
 * Menu de opcoes ancorado no botao que abriu (tres
 * pontinhos): popup leve no visual da IDE, alinhado a
 * direita do anchor, sem sheet subindo da tela. Abre
 * abaixo do anchor por padrao; anchor no fim da tela
 * (botao flutuante) pede ABOVE e o menu abre acima
 * dele, sempre dentro da janela.
 */
public final class AnchoredMenu {

    public static final class Item {
        final String label;
        final boolean danger;
        final Runnable action;

        public Item(String label, boolean danger,
                Runnable action) {
            this.label = label;
            this.danger = danger;
            this.action = action;
        }
    }

    /** Lado do anchor em que o menu abre. */
    public enum Placement { BELOW, ABOVE }

    private AnchoredMenu() {}

    public static PopupWindow show(final View anchor,
            Item... items) {
        return show(anchor, Placement.BELOW, items);
    }

    public static PopupWindow show(final View anchor,
            Placement placement, Item... items) {
        final Context ctx = anchor.getContext();
        LinearLayout column = UiLayout.column(ctx);
        UiStyle.tagBackground(column, Theme.ROLE_SURFACE_2,
                16, Theme.ROLE_STROKE);
        UiLayout.padding(ctx, column, 6, 6, 6, 6);
        column.setElevation(Theme.dp(ctx, 8));
        final PopupWindow popup = new PopupWindow(column,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, true);
        for (final Item item : items) {
            if (item == null) continue;
            Button button = item.danger
                    ? UiButtons.danger(ctx, item.label,
                            new View.OnClickListener() {
                                @Override public void onClick(
                                        View v) {
                                    popup.dismiss();
                                    if (item.action != null) {
                                        item.action.run();
                                    }
                                }
                            })
                    : UiButtons.ghost(ctx, item.label,
                            new View.OnClickListener() {
                                @Override public void onClick(
                                        View v) {
                                    popup.dismiss();
                                    if (item.action != null) {
                                        item.action.run();
                                    }
                                }
                            });
            button.setTextSize(13);
            button.setMinHeight(Theme.dp(ctx, 38));
            button.setGravity(Gravity.CENTER_VERTICAL
                    | Gravity.START);
            UiLayout.padding(ctx, button, 12, 4, 16, 4);
            column.addView(button, UiLayout.matchWrap());
        }
        popup.setBackgroundDrawable(
                new ColorDrawable(0x00000000));
        popup.setOutsideTouchable(true);
        popup.setElevation(Theme.dp(ctx, 8));
        column.measure(
                View.MeasureSpec.makeMeasureSpec(0,
                        View.MeasureSpec.UNSPECIFIED),
                View.MeasureSpec.makeMeasureSpec(0,
                        View.MeasureSpec.UNSPECIFIED));
        int gap = Theme.dp(ctx, 4);
        int popupWidth = column.getMeasuredWidth();
        int popupHeight = column.getMeasuredHeight();
        // showAsDropDown mede xOff da esquerda do anchor e
        // yOff de baixo dele: acima e subir a altura do
        // anchor, a do menu e o respiro.
        int xOff = anchor.getWidth() - popupWidth;
        int yOff = placement == Placement.ABOVE
                ? -(anchor.getHeight() + popupHeight + gap)
                : gap;
        // Trava dentro da janela nos dois eixos, sem
        // sair da tela mesmo com anchor na borda.
        View root = anchor.getRootView();
        int windowWidth = root == null ? 0 : root.getWidth();
        int windowHeight = root == null ? 0 : root.getHeight();
        if (windowWidth > 0 && windowHeight > 0) {
            int[] loc = new int[2];
            anchor.getLocationInWindow(loc);
            int left = loc[0] + xOff;
            int clampedLeft = Math.max(0, Math.min(left,
                    windowWidth - popupWidth));
            xOff += clampedLeft - left;
            int top = loc[1] + anchor.getHeight() + yOff;
            int clampedTop = Math.max(0, Math.min(top,
                    windowHeight - popupHeight));
            yOff += clampedTop - top;
        }
        popup.showAsDropDown(anchor, xOff, yOff);
        return popup;
    }
}
