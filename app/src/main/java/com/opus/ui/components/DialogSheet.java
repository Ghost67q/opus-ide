package com.opus.ui.components;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import com.opus.ui.core.I18n;
import com.opus.ui.theme.Theme;
import com.opus.ui.core.Ui;
import com.opus.ui.core.UiStyle;
import com.opus.ui.core.UiLayout;
import com.opus.ui.core.UiText;
import com.opus.ui.core.UiButtons;

/** Construcao da sheet dos Dialogs (sobe de baixo, titulo
 *  e botoes fixos, so o meio rola). Fachada publica e o
 *  Dialogs; aqui mora so o montar da janela. */
final class DialogSheet {

    private DialogSheet() {}

    static AlertDialog sheet(Context ctx, String title, View content,
                                     String positiveLabel, final Runnable onPositive,
                                     boolean showCancel) {
        return sheet(ctx, title, content, positiveLabel, onPositive,
                showCancel, null);
    }

    static AlertDialog sheet(Context ctx, String title, View content,
                                     String positiveLabel, final Runnable onPositive,
                                     boolean showCancel,
                                     final Runnable onNegative) {
        return sheet(ctx, title, null, content, positiveLabel,
                onPositive, showCancel, onNegative, 0f);
    }

    static AlertDialog sheet(Context ctx, String title, View header,
                                     View content,
                                     String positiveLabel, final Runnable onPositive,
                                     boolean showCancel,
                                     final Runnable onNegative) {
        return sheet(ctx, title, header, content, positiveLabel,
                onPositive, showCancel, onNegative, 0f);
    }

    static AlertDialog sheet(Context ctx, String title, View header,
                                     View content,
                                     String positiveLabel, final Runnable onPositive,
                                     boolean showCancel,
                                     final Runnable onNegative,
                                     float heightFraction) {
        return sheet(ctx, title, header, content, positiveLabel,
                onPositive, showCancel, onNegative, heightFraction, null);
    }

    static AlertDialog sheet(Context ctx, String title, View header,
                                     View content,
                                     String positiveLabel, final Runnable onPositive,
                                     boolean showCancel,
                                     final Runnable onNegative,
                                     float heightFraction,
                                     String negativeLabel) {
        if (ctx instanceof android.app.Activity) {
            android.app.Activity activity = (android.app.Activity) ctx;
            if (activity.isFinishing() || activity.isDestroyed()) return null;
        }
        LinearLayout root = UiLayout.column(ctx);
        UiStyle.tagBackground(root, Theme.ROLE_SURFACE, 28, Theme.ROLE_SURFACE);
        UiLayout.padding(ctx, root, 20, 12, 20, 20);

        // Alça de sheet.
        View handle = new View(ctx);
        UiStyle.tagBackground(handle, Theme.ROLE_SURFACE_3, 999, Theme.ROLE_SURFACE_3);
        LinearLayout.LayoutParams handleParams = new LinearLayout.LayoutParams(
                Theme.dp(ctx, 40), Theme.dp(ctx, 5));
        handleParams.gravity = Gravity.CENTER_HORIZONTAL;
        root.addView(handle, handleParams);
        root.addView(UiLayout.spacer(ctx, 14));
        root.addView(UiText.heading(ctx, title));
        root.addView(UiLayout.spacer(ctx, 14));
        if (header != null) {
            root.addView(header, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT));
            root.addView(UiLayout.spacer(ctx, 12));
            root.addView(UiLayout.divider(ctx));
            root.addView(UiLayout.spacer(ctx, 12));
        }

        if (content != null && heightFraction < 0f) {
            // Altura do conteudo: direto, sem ScrollView por
            // cima (o conteudo limita a area rolavel dele).
            root.addView(content, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT));
        } else if (content != null && heightFraction > 0f) {
            // Expandido: altura forçada até quase o topo e
            // conteúdo direto (sem ScrollView por cima da
            // lista interna, que se media curta e sumia).
            int height = (int) (ctx.getResources()
                    .getDisplayMetrics().heightPixels
                    * heightFraction);
            root.addView(content, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, height));
        } else if (content != null) {
            ScrollView scroll = new ScrollView(ctx);
            scroll.setVerticalScrollBarEnabled(false);
            scroll.setHorizontalScrollBarEnabled(false);
            scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
            scroll.setVerticalFadingEdgeEnabled(true);
            scroll.setFadingEdgeLength(Theme.dp(ctx, 24));
            scroll.setFillViewport(false);
            scroll.addView(content);
            int maxHeight = (int) (ctx.getResources()
                    .getDisplayMetrics().heightPixels
                    * (header == null ? 0.58f : 0.46f));
            int widthSpec = View.MeasureSpec.makeMeasureSpec(
                    (int) (ctx.getResources()
                            .getDisplayMetrics().widthPixels * 0.88f),
                    View.MeasureSpec.AT_MOST);
            content.measure(widthSpec,
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            int height = Math.min(content.getMeasuredHeight(), maxHeight);
            root.addView(scroll, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, height));
        }
        if (showCancel || positiveLabel != null) {
            root.addView(UiLayout.spacer(ctx, 18));
        }

        final AlertDialog dialog = new AlertDialog.Builder(ctx).setView(root).create();

        LinearLayout buttons = UiLayout.row(ctx);
        if (showCancel) {
            Button cancel = UiButtons.ghost(ctx, negativeLabel != null
                    ? negativeLabel
                    : onNegative == null ? I18n.t("s_clone_cancel") : I18n.t("s_ui_decline"),
                    new View.OnClickListener() {
                @Override public void onClick(View v) {
                    dialog.dismiss();
                    if (onNegative != null) onNegative.run();
                }
            });
            buttons.addView(cancel, UiLayout.weight(1));
        }
        if (positiveLabel != null) {
            Button ok = UiButtons.primary(ctx, positiveLabel, new View.OnClickListener() {
                @Override public void onClick(View v) {
                    dialog.dismiss();
                    if (onPositive != null) onPositive.run();
                }
            });
            LinearLayout.LayoutParams p = UiLayout.weight(1);
            if (showCancel) UiLayout.withMargins(ctx, p, 10, 0, 0, 0);
            buttons.addView(ok, p);
        }
        if (showCancel || positiveLabel != null) {
            root.addView(buttons, UiLayout.matchWrap());
        }

        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setSoftInputMode(
                    WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        if (onNegative != null) {
            dialog.setOnCancelListener(
                    new android.content.DialogInterface.OnCancelListener() {
                        @Override public void onCancel(
                                android.content.DialogInterface d) {
                            onNegative.run();
                        }
                    });
        }
        try {
            dialog.show();
        } catch (Throwable t) {
            // Activity fechando no meio do caminho: sem diálogo, sem crash.
            return null;
        }
        if (window != null) {
            int width = (int) (ctx.getResources()
                    .getDisplayMetrics().widthPixels * 0.96f);
            window.setLayout(width, WindowManager.LayoutParams.WRAP_CONTENT);
            window.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            WindowManager.LayoutParams attrs = window.getAttributes();
            attrs.y = Theme.dp(ctx, 12);
            attrs.dimAmount = 0.45f;
            window.setAttributes(attrs);
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        }
        return dialog;
    }
}
