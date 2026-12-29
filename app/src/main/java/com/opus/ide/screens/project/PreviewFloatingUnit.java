package com.opus.ide.screens.project;

import com.opus.ui.core.I18n;

import android.content.Context;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.opus.ui.core.Ui;
import com.opus.ui.core.UiButtons;
import com.opus.ui.core.UiLayout;
import com.opus.ui.core.UiStyle;
import com.opus.ui.core.UiText;
import com.opus.ui.theme.DesignTokens;
import com.opus.ui.theme.Theme;

/**
 * Unidade flutuante do preview, a mesma no embutido (tela
 * cheia dentro da IDE) e no isolado (PreviewActivity no
 * processo :preview): barra compacta arrastável (nome +
 * diagnóstico + girar + sair) e, embaixo dela, o card de
 * diagnóstico. Arrastar pelo nome ou pelo fundo da barra
 * move os dois juntos.
 *
 * Invariante dura: quando a barra cabe no pai, ela fica
 * INTEIRA dentro da área visível após qualquer sequência
 * de arrasto/rotação — o arrasto já para na borda (clamp
 * duro do PreviewFloatingClamp, o mesmo da projeção) e a
 * âncora gravada é a desse pixel dentro, com o tamanho do
 * pai da orientação atual. Girar/redimensionar só projeta
 * a âncora no tamanho novo, síncrono no layout do pai, sem
 * timer; arrastar de novo substitui a âncora por completo,
 * sem memória da posição anterior. Com o card aberto e
 * cabendo na tela, a unidade inteira fica dentro pra o
 * painel abrir legível; o card rola se for mais alto que
 * o espaço disponível.
 *
 * Tamanho pra clamp é sempre o NATURAL (measure sem
 * restrição): o medido no layout vem espremido quando a
 * margem é grande (WRAP_CONTENT mede AT_MOST pai menos
 * margem) e clamp com tamanho espremido deixava a barra
 * real fora da tela nas rotações seguintes.
 */
public final class PreviewFloatingUnit {

    /** Ações que mudam por hospedeiro; o resto é igual. */
    public interface Actions {
        void onRotate();
        void onExit();
        /** Rodapé extra do card (ex.: parar/crash no
         *  isolado), ou null. Montado a cada abertura. */
        View buildCardFooter(Context ctx);
    }

    // Âncora inicial (sem arrasto): canto superior direito.
    static final int CORNER_RIGHT_DP = 8;
    static final int CORNER_TOP_DP = 12;

    final Context ctx;
    final PreviewDiagnostics diagnostics;
    final Actions actions;
    final LinearLayout floating;
    final LinearLayout bar;
    final TextView label;
    final PreviewFloatingScrollView cardHolder;
    final LinearLayout cardInner;
    final FrameLayout.LayoutParams params;
    FrameLayout parent;
    boolean positioned;
    boolean cardOpen;
    // Posição/âncora do usuário (PreviewFloatingClamp.
    // Position): SÓ o arrasto grava âncora, já clampada
    // dura no pai da orientação atual; rotação/resize só
    // projeta, síncrono no layout, sem timer.
    final PreviewFloatingClamp.Position position =
            new PreviewFloatingClamp.Position();
    boolean dragging;
    // Projeção pedida durante o arrasto (rotação no meio):
    // aplica ao soltar, sem depender de timer cancelável.
    boolean pendingProject;
    FrameLayout listenerParent;

    public PreviewFloatingUnit(Context ctx,
            PreviewDiagnostics diagnostics, String labelText,
            String exitDescription, Actions actions) {
        this.ctx = ctx;
        this.diagnostics = diagnostics;
        this.actions = actions;

        floating = UiLayout.column(ctx);
        floating.setGravity(android.view.Gravity.END);

        // Barra compacta: 36dp de altura (botão de 32 + 2+2
        // de padding), nome curto em uma linha com
        // reticências, sem roubar área do guest.
        bar = UiLayout.row(ctx);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(android.view.Gravity.CENTER_VERTICAL);
        UiLayout.padding(ctx, bar, 10, 2, 4, 2);
        Ui.Style barStyle = UiStyle.styleOf(bar);
        barStyle.bgRole = Theme.ROLE_SURFACE;
        barStyle.radiusDp = 999;
        UiStyle.applyStyle(bar);
        bar.setElevation(Theme.dp(ctx,
                DesignTokens.ELEVATION_FLOATING));
        label = UiText.text(ctx, labelText, 12,
                Theme.MUTED, false);
        label.setSingleLine(true);
        label.setEllipsize(
                android.text.TextUtils.TruncateAt.END);
        label.setMaxWidth(Theme.dp(ctx, 120));
        // Padding vertical no nome = alvo de arrastar maior
        // sem crescer a barra (quem manda na altura é o
        // botão de 32dp).
        UiLayout.padding(ctx, label, 2, 6, 6, 6);
        bar.addView(label);
        bar.addView(UiButtons.compactIconButton(ctx,
                "activity", I18n.t("s_ui_environment_diagnostics"),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        setCardOpen(!cardOpen);
                    }
                }));
        bar.addView(UiButtons.compactIconButton(ctx,
                "rotate-cw", I18n.t("s_ui_rotate_screen"),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        if (actions != null) actions.onRotate();
                    }
                }), sideParams());
        bar.addView(UiButtons.compactIconButton(ctx, "x",
                exitDescription, new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        if (actions != null) actions.onExit();
                    }
                }), sideParams());
        // Arrastar pelo nome ou pelo fundo da barra (os
        // botões consomem o próprio toque): se a barra vazar
        // e o nome sair, o pedaço visível continua pegável.
        View.OnTouchListener drag = new PreviewFloatingDrag(this);
        label.setOnTouchListener(drag);
        bar.setOnTouchListener(drag);
        floating.addView(bar, UiLayout.lp(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        cardInner = UiLayout.column(ctx);
        cardHolder = new PreviewFloatingScrollView(ctx);
        cardHolder.setVisibility(View.GONE);
        cardHolder.addView(cardInner,
                new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams cardParams = UiLayout.lp(
                Theme.dp(ctx, 300),
                LinearLayout.LayoutParams.WRAP_CONTENT);
        UiLayout.withMargins(ctx, cardParams, 0, 8, 0, 0);
        floating.addView(cardHolder, cardParams);

        params = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT);
        params.gravity = android.view.Gravity.TOP
                | android.view.Gravity.END;
        params.topMargin = Theme.dp(ctx, CORNER_TOP_DP);
        params.rightMargin = Theme.dp(ctx, CORNER_RIGHT_DP);

        // Card abre/fecha ou nome troca: tamanho mudou,
        // reclampa pra nada ficar fora da tela.
        floating.addOnLayoutChangeListener(
                new View.OnLayoutChangeListener() {
                    @Override public void onLayoutChange(
                            View v, int left, int top,
                            int right, int bottom,
                            int oldLeft, int oldTop,
                            int oldRight, int oldBottom) {
                        if (right - left != oldRight - oldLeft
                                || bottom - top
                                        != oldBottom - oldTop) {
                            reclampSoon();
                        }
                    }
                });
    }

    private LinearLayout.LayoutParams sideParams() {
        LinearLayout.LayoutParams p = UiLayout.lp(
                Theme.dp(ctx, 32), Theme.dp(ctx, 32));
        UiLayout.withMargins(ctx, p, 4, 0, 0, 0);
        return p;
    }

    public View view() { return floating; }

    public FrameLayout.LayoutParams layoutParams() {
        return params;
    }

    public void setLabel(String text) {
        label.setText(text == null ? "" : text);
    }

    public boolean isCardOpen() { return cardOpen; }

    /** Põe a unidade no pai (tela cheia) e passa a
     *  projetar a âncora a cada resize/rotação dele,
     *  síncrono no layout. */
    public void attachTo(FrameLayout newParent) {
        parent = newParent;
        if (floating.getParent() instanceof android.view.ViewGroup) {
            ((android.view.ViewGroup) floating.getParent())
                    .removeView(floating);
        }
        newParent.addView(floating, params);
        if (listenerParent != newParent) {
            listenerParent = newParent;
            newParent.addOnLayoutChangeListener(
                    new View.OnLayoutChangeListener() {
                        @Override public void onLayoutChange(
                                View v, int left, int top,
                                int right, int bottom,
                                int oldLeft, int oldTop,
                                int oldRight, int oldBottom) {
                            if (v != parent) return;
                            int newWidth = right - left;
                            int newHeight = bottom - top;
                            if (newWidth != oldRight - oldLeft
                                    || newHeight
                                            != oldBottom
                                                    - oldTop) {
                                // Síncrono, com o tamanho
                                // novo do listener: cada
                                // tamanho intermediário da
                                // rotação já projeta a
                                // âncora com clamp duro, o
                                // tamanho final idem. Sem
                                // timer: alternância rápida
                                // não cancela garantia
                                // nenhuma.
                                project(newWidth, newHeight);
                            }
                        }
                    });
        }
        floating.bringToFront();
        capCardToParent();
        if (position.hasAnchor() || positioned || cardOpen) {
            reclampSoon();
        }
    }

    public void setCardOpen(boolean open) {
        cardOpen = open;
        if (open) {
            // Teto antes de aparecer: nenhum frame com o
            // painel expandido ate o fim da tela.
            capCardToParent();
            cardInner.removeAllViews();
            cardInner.addView(diagnostics.buildCard(ctx),
                    UiLayout.lp(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT));
            View footer = actions == null ? null
                    : actions.buildCardFooter(ctx);
            if (footer != null) {
                LinearLayout.LayoutParams footerParams =
                        UiLayout.lp(
                                LinearLayout.LayoutParams
                                        .MATCH_PARENT,
                                LinearLayout.LayoutParams
                                        .WRAP_CONTENT);
                UiLayout.withMargins(ctx, footerParams,
                        0, 8, 0, 0);
                cardInner.addView(footer, footerParams);
            }
        }
        cardHolder.setVisibility(open
                ? View.VISIBLE : View.GONE);
        diagnostics.setCardOpen(open);
        reclampSoon();
    }

    final PreviewFloatingPlacement placement =
            new PreviewFloatingPlacement(this);

    private void capCardToParent() {
        if (parent == null || parent.getWidth() <= 0
                || parent.getHeight() <= 0) return;
        int barHeight = bar.getHeight() > 0
                ? bar.getHeight() : Theme.dp(ctx, 36);
        placement.updateCardSize(parent.getWidth(),
                parent.getHeight(), barHeight);
    }

    void reclampSoon() {
        placement.reclampSoon();
    }

    /** Reprojeta a ancora no tamanho atual do pai. */
    public void reclamp() {
        placement.reclamp();
    }

    void project(int parentWidth, int parentHeight) {
        placement.project(parentWidth, parentHeight);
    }
}
