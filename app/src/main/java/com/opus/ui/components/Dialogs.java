package com.opus.ui.components;

import android.app.AlertDialog;
import android.content.Context;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import com.opus.ui.core.I18n;
import com.opus.ui.theme.Theme;
import com.opus.ui.core.Ui;
import com.opus.ui.core.UiStyle;
import com.opus.ui.core.UiLayout;
import com.opus.ui.core.UiText;
import com.opus.ui.core.UiButtons;
import com.opus.ui.core.UiRows;

/**
 * Diálogos no tema do Opus, estilo sheet (iOS/HyperOS):
 * sobem de baixo, título e botões fixos, só o meio rola —
 * sem barra de rolagem, sem overscroll, altura confortável.
 */
public final class Dialogs {

    private Dialogs() {}

    public interface TextCallback {
        void onText(String value);
    }

    public static AlertDialog custom(Context ctx, String title, View content,
                                     String positiveLabel, final Runnable onPositive) {
        return DialogSheet.sheet(ctx, title, content, positiveLabel, onPositive, true);
    }

    /**
     * Sheet com cabecalho fixo (previa) sempre visivel e
     * controles rolando embaixo: o usuario ve o resultado
     * enquanto mexe nos sliders.
     */
    /**
     * Sheet expandido até quase o topo da tela, para
     * conteúdo de navegação (explorador de arquivos).
     */
    public static AlertDialog customExpanded(Context ctx, String title,
                                             View content) {
        return DialogSheet.sheet(ctx, title, null, content, null, null, true,
                null, 0.80f);
    }

    /**
     * Sheet sem botoes proprios e altura do conteudo: o
     * conteudo traz as acoes (ex.: caixa-preta com
     * copiar/deletar/fechar) e limita a propria area
     * rolavel; sheet curto nao ocupa tela a toa.
     */
    public static AlertDialog customFitActions(
            Context ctx, String title, View content) {
        return DialogSheet.sheet(ctx, title, null, content, null, null, false,
                null, -1f);
    }

    public static AlertDialog customPinned(Context ctx, String title,
            View header, View content, String positiveLabel,
            final Runnable onPositive) {
        return DialogSheet.sheet(ctx, title, header, content, positiveLabel,
                onPositive, true, null);
    }

    /** Sheet informativa com um botão só (ajuda, boas-vindas). */
    public static AlertDialog info(Context ctx, String title, View content,
                                   String okLabel) {
        return DialogSheet.sheet(ctx, title, content,
                okLabel == null ? I18n.t("s_clone_ok") : okLabel, null, false);
    }

    /** Sheet de decisão: Permitir/Recusar, fechar também recusa. */
    public static AlertDialog decision(Context ctx, String title, View content,
                                       String positiveLabel,
                                       final Runnable onPositive,
                                       final Runnable onNegative) {
        return DialogSheet.sheet(ctx, title, content, positiveLabel, onPositive, true,
                onNegative);
    }

    /** Sheet de decisão com rótulo próprio no botão negativo
     *  (ex.: Abrir/Cancelar); fechar (back/fora) também
     *  chama onNegative, como na decisão padrão. */
    public static AlertDialog decision(Context ctx, String title, View content,
                                       String positiveLabel,
                                       String negativeLabel,
                                       final Runnable onPositive,
                                       final Runnable onNegative) {
        return DialogSheet.sheet(ctx, title, null, content, positiveLabel, onPositive,
                true, onNegative, 0f, negativeLabel);
    }

    /**
     * Dialog de crash: resumo legível, erro completo selecionável
     * em caixa de código e botão para copiar os erros.
     */
    public static void crash(final Context ctx, final String report) {
        LinearLayout content = UiLayout.column(ctx);
        content.addView(UiText.muted(ctx,
                I18n.t("s648")
                        + I18n.t("s649")));
        content.addView(UiLayout.spacer(ctx, 12));
        LinearLayout codeBox = UiLayout.column(ctx);
        UiStyle.tagBackground(codeBox, Theme.ROLE_CODE_BG, 16, Theme.ROLE_CODE_BG);
        UiLayout.padding(ctx, codeBox, 12, 12, 12, 12);
        android.widget.TextView error = UiText.mono(ctx,
                report == null ? "" : report, 11.5f, Theme.MUTED);
        error.setTextIsSelectable(true);
        codeBox.addView(error);
        content.addView(codeBox, UiLayout.matchWrap());
        custom(ctx, I18n.t("s650"), content,
                I18n.t("s_ui_copy_errors"), new Runnable() {
                    @Override public void run() {
                        UiRows.copy(ctx, "Opus IDE crash", report == null ? "" : report);
                    }
                });
    }

    /** Menu rápido estilo sheet: lista de ações tocáveis. */
    public static void menu(Context ctx, String title,
                            String[] labels, final Runnable[] actions) {
        menu(ctx, title, null, labels, actions);
    }

    /** Mesmo menu, com ícone por nome em cada ação. */
    public static void menu(Context ctx, String title,
                            String[] iconNames, String[] labels,
                            final Runnable[] actions) {
        LinearLayout content = UiLayout.column(ctx);
        final android.app.AlertDialog[] holder = new android.app.AlertDialog[1];
        for (int i = 0; i < labels.length; i++) {
            final int index = i;
            content.addView(UiRows.valueRow(ctx,
                    iconNames != null && i < iconNames.length
                            ? iconNames[i] : null,
                    labels[i], "", "",
                    new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            if (holder[0] != null) holder[0].dismiss();
                            if (actions != null && index < actions.length
                                    && actions[index] != null) {
                                actions[index].run();
                            }
                        }
                    }), UiLayout.matchWrap());
            if (i < labels.length - 1) content.addView(UiLayout.divider(ctx));
        }
        holder[0] = custom(ctx, title, content, null, null);
    }

    public static void confirm(Context ctx, String title, String message,
                               String positiveLabel, Runnable onPositive) {
        custom(ctx, title, UiText.muted(ctx, message), positiveLabel, onPositive);
    }

    public static void input(Context ctx, String title, String hint, String initial,
                             final TextCallback callback) {
        final EditText field = UiRows.input(ctx, hint, true);
        if (initial != null) {
            field.setText(initial);
            field.setSelection(field.getText().length());
        }
        custom(ctx, title, field, "OK", new Runnable() {
            @Override public void run() {
                if (callback != null) {
                    callback.onText(field.getText().toString().trim());
                }
            }
        });
        field.requestFocus();
    }
}
