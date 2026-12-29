package com.opus.ui.components;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.PopupWindow;

import com.opus.ui.core.I18n;
import com.opus.ui.core.UiButtons;
import com.opus.ui.core.UiLayout;
import com.opus.ui.core.UiStyle;
import com.opus.ui.theme.Theme;

/**
 * Barra de opcoes da selecao e menu de tres pontinhos do
 * terminal Linux: popup ancorado no visual da IDE, sem
 * sheet e sem o menu de selecao do Android.
 */
final class LinuxTerminalMenus {

    private final LinuxTerminalView owner;
    HorizontalScrollView selectionBar;
    private PopupWindow optionsPopup;

    LinuxTerminalMenus(LinuxTerminalView owner) {
        this.owner = owner;
    }

    /** Topo direito: fullscreen + tres pontinhos. */
    LinearLayout buildHeader(final Context ctx) {
        LinearLayout header = UiLayout.row(ctx);
        header.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
        header.addView(UiButtons.compactActionRow(ctx,
                owner.maximizeButton = UiButtons.compactIconButton(
                        ctx, "maximize", I18n.t("s_tx_ui_2"),
                        new View.OnClickListener() {
                            @Override public void onClick(View v) {
                                dismissOptionsMenu();
                                if (owner.isFullscreen()) {
                                    owner.closeFullscreen();
                                } else {
                                    owner.maximize();
                                }
                            }
                        }),
                UiButtons.compactIconButton(ctx,
                        "ellipsis-vertical",
                        I18n.t("s_linux_more"),
                        new View.OnClickListener() {
                            @Override public void onClick(View v) {
                                showOptionsMenu(v);
                            }
                        })));
        return header;
    }

    void applyTheme() {
        UiStyle.tagBackground(selectionBar,
                Theme.ROLE_SURFACE_2, 999, Theme.ROLE_STROKE);
    }

    HorizontalScrollView buildSelectionBar(
            final Context ctx) {
        LinearLayout row = UiLayout.row(ctx);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(barButton(ctx, I18n.t("s_linux_copy"),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        owner.text.copySelection();
                    }
                }));
        row.addView(barButton(ctx, I18n.t("s_linux_paste"),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        owner.text.hideSelection();
                        if (owner.onPasteListener != null) {
                            owner.onPasteListener.run();
                        } else {
                            owner.text.pasteFromClipboard();
                        }
                        owner.focusTerminal();
                    }
                }));
        row.addView(barButton(ctx,
                I18n.t("s_linux_select_all"),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        owner.text.selectAll();
                    }
                }));
        row.addView(barButton(ctx,
                I18n.t("s_linux_clear_terminal"),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        owner.clearTerminal();
                        if (owner.inputEnabled) owner.focusTerminal();
                    }
                }));
        HorizontalScrollView bar = new HorizontalScrollView(ctx);
        bar.setHorizontalScrollBarEnabled(false);
        bar.setOverScrollMode(View.OVER_SCROLL_NEVER);
        bar.addView(row);
        UiStyle.tagBackground(bar, Theme.ROLE_SURFACE_2, 999,
                Theme.ROLE_STROKE);
        UiLayout.padding(ctx, bar, 6, 4, 6, 4);
        bar.setElevation(Theme.dp(ctx, 6));
        return bar;
    }

    private Button barButton(Context ctx, String label,
            View.OnClickListener click) {
        Button button = UiButtons.ghost(ctx, label, click);
        button.setTextSize(12);
        button.setMinHeight(Theme.dp(ctx, 34));
        UiLayout.padding(ctx, button, 12, 4, 12, 4);
        return button;
    }

    // ---------- menu de opcoes (tres pontinhos) ----------

    /** Opcoes adicionais ancoradas no botao, ali mesmo:
     *  popup no visual da IDE, sem sheet subindo. */
    void showOptionsMenu(View anchor) {
        dismissOptionsMenu();
        optionsPopup = AnchoredMenu.show(anchor,
                new AnchoredMenu.Item(
                        I18n.t("s_linux_copy_all"), false,
                        new Runnable() {
                            @Override public void run() {
                                owner.text.copyAll();
                                if (owner.inputEnabled) {
                                    owner.focusTerminal();
                                }
                            }
                        }),
                new AnchoredMenu.Item(
                        I18n.t("s_linux_paste"), false,
                        new Runnable() {
                            @Override public void run() {
                                owner.text.hideSelection();
                                if (owner.onPasteListener != null) {
                                    owner.onPasteListener.run();
                                } else {
                                    owner.text.pasteFromClipboard();
                                }
                                owner.focusTerminal();
                            }
                        }),
                new AnchoredMenu.Item(
                        I18n.t("s_linux_select_all"), false,
                        new Runnable() {
                            @Override public void run() {
                                owner.text.selectAll();
                            }
                        }),
                new AnchoredMenu.Item(
                        I18n.t("s_linux_clear_terminal"),
                        false, new Runnable() {
                            @Override public void run() {
                                owner.clearTerminal();
                                if (owner.inputEnabled) {
                                    owner.focusTerminal();
                                }
                            }
                        }),
                owner.extraActions == null ? null
                        : new AnchoredMenu.Item(
                                I18n.t("s_linux_details"),
                                false, new Runnable() {
                                    @Override public void run() {
                                        owner.extraActions.onDetails();
                                    }
                                }),
                owner.extraActions == null ? null
                        : new AnchoredMenu.Item(
                                I18n.t("s_linux_uninstall_keep"),
                                true, new Runnable() {
                                    @Override public void run() {
                                        owner.extraActions
                                                .onUninstall(true);
                                    }
                                }),
                owner.extraActions == null ? null
                        : new AnchoredMenu.Item(
                                I18n.t("s_linux_uninstall_all"),
                                true, new Runnable() {
                                    @Override public void run() {
                                        owner.extraActions
                                                .onUninstall(false);
                                    }
                                }));
    }

    void dismissOptionsMenu() {
        if (optionsPopup != null) {
            try { optionsPopup.dismiss(); }
            catch (Throwable ignored) {}
            optionsPopup = null;
        }
    }

}
