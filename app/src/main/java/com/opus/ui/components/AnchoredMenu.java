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
 * direita do anchor, sem sheet subindo da tela.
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

    private AnchoredMenu() {}

    public static PopupWindow show(final View anchor,
            Item... items) {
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
        int xOff = anchor.getWidth()
                - column.getMeasuredWidth();
        popup.showAsDropDown(anchor, xOff, Theme.dp(ctx, 4));
        return popup;
    }
}
