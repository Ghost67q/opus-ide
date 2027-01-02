package com.opus.ide.navigation;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.PopupWindow;

import com.opus.ui.components.AnchoredMenu;
import com.opus.ui.core.I18n;
import com.opus.ui.core.UiButtons;
import com.opus.ui.theme.DesignTokens;
import com.opus.ui.theme.Theme;

/**
 * NavBar "flat": botão flutuante arredondado no canto direito
 * da tela, no lugar da barra inferior.
 *
 * Um toque abre as opções no mesmo AnchoredMenu dos três
 * pontinhos dentro do projeto, acima do botão (ele fica
 * no fim da tela), ancorado nele (criar novo
 * projeto e ir para a outra tela). A opção da tela atual não
 * aparece: em projetos não sugere projetos, em configurações
 * não sugere configurações. Toque duplo pula direto para
 * criar um novo projeto (ação padrão do botão).
 */
public final class FlatNavButton extends LinearLayout {

    public interface Listener {
        void onCreateProject();
        void onProjects();
        void onSettings();
    }

    private static final long DOUBLE_TAP_MS = 320;
    /** Altura reservada no fim do conteúdo (bolinha + respiro). */
    public static final int CONTENT_BOTTOM_SPACE_DP = 92;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Listener listener;
    private final View button;
    private PopupWindow optionsPopup;
    private String currentScreen;
    private Runnable pendingSingleTap;
    private long lastTapAt;

    public FlatNavButton(Context ctx, final Listener listener) {
        super(ctx);
        this.listener = listener;
        setOrientation(VERTICAL);
        setGravity(Gravity.END);

        button = UiButtons.iconButton(ctx,
                "plus", I18n.t("s_navbar_flat"),
                Theme.ROLE_ACCENT_DARK, Theme.ROLE_ON_ACCENT,
                58, 26, null);
        button.setElevation(Theme.dp(ctx,
                DesignTokens.ELEVATION_FLOATING));
        button.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                long now = System.currentTimeMillis();
                if (now - lastTapAt <= DOUBLE_TAP_MS) {
                    // Toque duplo: cancela o toque simples e
                    // já inicia a criação do projeto.
                    lastTapAt = 0;
                    if (pendingSingleTap != null) {
                        handler.removeCallbacks(pendingSingleTap);
                        pendingSingleTap = null;
                    }
                    hideOptions();
                    if (listener != null) {
                        listener.onCreateProject();
                    }
                    return;
                }
                lastTapAt = now;
                // O toque fora do popup já o fecha antes do
                // toque simples confirmar: guardar o estado
                // da hora do toque pra não reabrir ao fechar.
                final boolean wasShowing = isOptionsShowing();
                pendingSingleTap = new Runnable() {
                    @Override public void run() {
                        pendingSingleTap = null;
                        if (wasShowing) {
                            hideOptions();
                        } else {
                            showOptions();
                        }
                    }
                };
                handler.postDelayed(pendingSingleTap, DOUBLE_TAP_MS);
            }
        });
        int size = Theme.dp(ctx, 58);
        addView(button, new LayoutParams(size, size));
    }

    /**
     * Opção da tela atual some do menu: quem já está em
     * projetos só vê criar + configurações, e vice-versa.
     */
    public void setCurrentScreen(String screen) {
        currentScreen = screen;
    }

    private boolean isOptionsShowing() {
        return optionsPopup != null && optionsPopup.isShowing();
    }

    private void showOptions() {
        if (isOptionsShowing()) return;
        boolean onProjects = "projects".equals(currentScreen);
        boolean onSettings = "settings".equals(currentScreen);
        final PopupWindow popup = AnchoredMenu.show(button,
                AnchoredMenu.Placement.ABOVE,
                new AnchoredMenu.Item(
                        I18n.t("s449"), false,
                        new Runnable() {
                            @Override public void run() {
                                if (listener != null) {
                                    listener.onCreateProject();
                                }
                            }
                        }),
                onProjects ? null : new AnchoredMenu.Item(
                        I18n.t("s_nav_projects"), false,
                        new Runnable() {
                            @Override public void run() {
                                if (listener != null) {
                                    listener.onProjects();
                                }
                            }
                        }),
                onSettings ? null : new AnchoredMenu.Item(
                        I18n.t("s_nav_settings"), false,
                        new Runnable() {
                            @Override public void run() {
                                if (listener != null) {
                                    listener.onSettings();
                                }
                            }
                        }));
        optionsPopup = popup;
        popup.setOnDismissListener(
                new PopupWindow.OnDismissListener() {
                    @Override public void onDismiss() {
                        if (optionsPopup == popup) {
                            optionsPopup = null;
                        }
                    }
                });
    }

    public void hideOptions() {
        if (optionsPopup != null) {
            optionsPopup.dismiss();
            optionsPopup = null;
        }
    }

    @Override protected void onDetachedFromWindow() {
        if (pendingSingleTap != null) {
            handler.removeCallbacks(pendingSingleTap);
            pendingSingleTap = null;
        }
        hideOptions();
        super.onDetachedFromWindow();
    }
}
