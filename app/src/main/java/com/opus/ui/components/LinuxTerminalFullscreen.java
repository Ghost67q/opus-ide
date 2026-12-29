package com.opus.ui.components;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;

import com.opus.ui.core.I18n;
import com.opus.ui.core.UiLayout;
import com.opus.ui.core.UiStyle;
import com.opus.ui.theme.Theme;

/**
 * Fullscreen do terminal Linux: move o mesmo componente
 * pro dialogo (com o rodape emprestado do dono) e devolve
 * no fechar -- estado, rolagem, selecao e digitacao sao
 * os mesmos nos dois.
 */
final class LinuxTerminalFullscreen {

    private final LinuxTerminalView owner;
    private Dialog dialog;
    private View footerView;
    private ViewGroup homeParent;
    private int homeIndex;
    private ViewGroup.LayoutParams homeParams;
    boolean fullscreen;

    LinuxTerminalFullscreen(LinuxTerminalView owner) {
        this.owner = owner;
    }

    void maximize() {
        Context ctx = owner.getContext();
        if (!(ctx instanceof Activity) || fullscreen) return;
        Activity activity = (Activity) ctx;
        if (activity.isFinishing()) return;
        ViewGroup parent = (ViewGroup) owner.getParent();
        if (parent == null) return;
        homeParent = parent;
        homeIndex = parent.indexOfChild(owner);
        homeParams = owner.getLayoutParams();
        parent.removeView(owner);

        LinearLayout root = UiLayout.column(ctx);
        UiStyle.tagBackground(root, Theme.ROLE_CODE_BG, 0,
                Theme.ROLE_CODE_BG);
        UiLayout.padding(ctx, root, 10, 8, 10, 10);
        root.addView(owner, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        if (owner.fullscreenFooter != null) {
            footerView = owner.fullscreenFooter.createFooter();
            if (footerView != null) {
                ViewGroup footerParent =
                        (ViewGroup) footerView.getParent();
                if (footerParent != null) {
                    footerParent.removeView(footerView);
                }
                LinearLayout.LayoutParams footerParams =
                        new LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.MATCH_PARENT,
                                LinearLayout.LayoutParams.WRAP_CONTENT);
                footerParams.topMargin = Theme.dp(ctx, 8);
                root.addView(footerView, footerParams);
            }
        }

        fullscreen = true;
        owner.maximizeButton.setIcon("x");
        owner.maximizeButton.setContentDescription(I18n.t("s646"));
        dialog = new Dialog(ctx);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(root);
        dialog.setOnDismissListener(
                new android.content.DialogInterface
                        .OnDismissListener() {
                    @Override public void onDismiss(
                            android.content.DialogInterface d) {
                        restoreFromFullscreen();
                    }
                });
        Window window = dialog.getWindow();
        if (window != null) {
            window.setLayout(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT);
            window.setBackgroundDrawable(
                    new android.graphics.drawable.ColorDrawable(
                            Theme.CODE_BG));
            // Teclado encolhe o terminal; barra de teclas
            // fica acima dele, visivel e tocavel.
            window.setSoftInputMode(WindowManager.LayoutParams
                    .SOFT_INPUT_ADJUST_RESIZE);
        }
        try {
            dialog.show();
            owner.lastColumns = 0;
            owner.notifyColumns();
            if (owner.inputEnabled) owner.focusTerminal();
        } catch (Throwable ignored) {
            restoreFromFullscreen();
        }
    }

    void closeFullscreen() {
        if (dialog != null) {
            dialog.dismiss();
        } else {
            restoreFromFullscreen();
        }
    }

    void restoreFromFullscreen() {
        if (!fullscreen) return;
        fullscreen = false;
        dialog = null;
        owner.maximizeButton.setIcon("owner.maximize");
        owner.maximizeButton.setContentDescription(
                I18n.t("s_tx_ui_2"));
        ViewGroup parent = (ViewGroup) owner.getParent();
        if (parent != null) parent.removeView(owner);
        if (footerView != null) {
            ViewGroup footerParent =
                    (ViewGroup) footerView.getParent();
            if (footerParent != null) {
                footerParent.removeView(footerView);
            }
            if (owner.fullscreenFooter != null) {
                owner.fullscreenFooter.footerRemoved(footerView);
            }
            footerView = null;
        }
        if (homeParent != null) {
            int index = Math.min(homeIndex,
                    homeParent.getChildCount());
            homeParent.addView(owner, index, homeParams);
        }
        homeParent = null;
        owner.lastColumns = 0;
        owner.notifyColumns();
        owner.applyTheme();
        if (owner.inputEnabled) owner.focusTerminal();
    }

}
