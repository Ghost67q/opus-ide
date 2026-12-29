package com.opus.ide.screens.project;

import android.view.View;
import com.opus.ui.theme.Theme;

/**
 * Posicao da unidade flutuante: projecao da ancora em
 * rotacao/resize, clamp duro com tamanho natural e
 * arrasto gravando a ancora. Invariante da pill intacta:
 * barra inteira dentro quando cabe. Estado na unidade.
 */
final class PreviewFloatingPlacement {

    private final PreviewFloatingUnit owner;

    PreviewFloatingPlacement(PreviewFloatingUnit owner) {
        this.owner = owner;
    }

    void reclampSoon() {
        owner.floating.post(new Runnable() {
            @Override public void run() { reclamp(); }
        });
    }

    /** Reprojeta a âncora (ou o canto inicial) no tamanho
     *  atual do pai. Nunca grava âncora. */
    void reclamp() {
        if (owner.parent == null) return;
        project(owner.parent.getWidth(), owner.parent.getHeight());
    }

    /**
     * Projeta a posição num tamanho de pai (rotação/resize/
     * card abriu/fechou): âncora do usuário se ele já
     * arrastou, senão canto superior direito. Clamp duro
     * sempre: barra inteira dentro quando cabe, em cada
     * tamanho intermediário e no final. A âncora não muda
     * aqui: voltar ao tamanho original devolve o pixel
     * original exato.
     */
    void project(int parentWidth, int parentHeight) {
        if (owner.parent == null) return;
        if (parentWidth <= 0 || parentHeight <= 0) return;
        if (!owner.positioned && !owner.cardOpen
                && !owner.position.hasAnchor()) return;
        if (owner.dragging) {
            owner.pendingProject = true;
            return;
        }
        int[] sizes = naturalSizes(parentWidth, parentHeight);
        if (sizes[2] <= 0 || sizes[3] <= 0) {
            reclampSoon();
            return;
        }
        int[] pixel = owner.position.project(sizes[0], sizes[1],
                sizes[4], sizes[2], sizes[3],
                parentWidth, parentHeight, owner.cardOpen,
                parentWidth - sizes[0]
                        - Theme.dp(owner.ctx, owner.CORNER_RIGHT_DP),
                Theme.dp(owner.ctx, owner.CORNER_TOP_DP));
        display(pixel[0], pixel[1], parentWidth,
                parentHeight);
    }

    /** Tamanhos NATURAIS {unidadeW, unidadeH, barraW,
     *  barraH, offsetX da barra}: measure sem restrição,
     *  imune ao espremido da margem (WRAP_CONTENT com
     *  margem grande mede AT_MOST pai menos margem — foi
     *  esse tamanho espremido que fazia o clamp duro
     *  deixar a barra real fora da tela). O teto do card
     *  entra antes de medir a unidade. */
    int[] naturalSizes(int parentWidth, int parentHeight) {
        int unspec = View.MeasureSpec.makeMeasureSpec(0,
                View.MeasureSpec.UNSPECIFIED);
        owner.bar.measure(unspec, unspec);
        int barWidth = owner.bar.getMeasuredWidth();
        int barHeight = owner.bar.getMeasuredHeight();
        updateCardSize(parentWidth, parentHeight, barHeight);
        owner.floating.measure(unspec, unspec);
        int unitWidth = Math.max(owner.floating.getMeasuredWidth(),
                barWidth);
        int unitHeight = Math.max(
                owner.floating.getMeasuredHeight(), barHeight);
        int barOffsetX = Math.max(0, unitWidth - barWidth);
        return new int[]{unitWidth, unitHeight, barWidth,
                barHeight, barOffsetX};
    }

    /** Arrasto: único caminho que grava a âncora. Clamp
     *  duro na orientação atual (barra inteira dentro
     *  quando cabe, para na borda) com tamanho natural;
     *  a âncora guarda esse pixel com o tamanho do pai
     *  atual e substitui a anterior por completo. */
    void dragMove(int left, int top) {
        if (owner.parent == null) return;
        int parentWidth = owner.parent.getWidth();
        int parentHeight = owner.parent.getHeight();
        if (parentWidth <= 0 || parentHeight <= 0) return;
        int[] sizes = naturalSizes(parentWidth, parentHeight);
        if (sizes[2] <= 0 || sizes[3] <= 0) return;
        int[] pixel = owner.position.drag(left, top,
                sizes[0], sizes[1], sizes[4], sizes[2],
                sizes[3], parentWidth, parentHeight,
                owner.cardOpen);
        display(pixel[0], pixel[1], parentWidth,
                parentHeight);
    }

    /** Tamanho contido do card neste pai: largura até
     *  300dp/88% da tela, altura 60% retrato/68% paisagem
     *  com teto absoluto (520/420dp). Excedente rola
     *  dentro; mini log e secoes nao esticam o painel. */
    void updateCardSize(int parentWidth, int parentHeight,
            int barHeight) {
        if (parentWidth <= 0 || parentHeight <= 0) return;
        int width = PreviewFloatingClamp.cardWidth(
                parentWidth, Theme.dp(owner.ctx, 300),
                Theme.dp(owner.ctx, 24));
        boolean landscape = parentWidth > parentHeight;
        int height = PreviewFloatingClamp.cardHeight(
                parentWidth, parentHeight, barHeight,
                Theme.dp(owner.ctx, 32),
                Theme.dp(owner.ctx, landscape ? 420 : 520),
                Theme.dp(owner.ctx, 140));
        boolean changed = false;
        if (width != owner.cardHolder.maxWidthPx) {
            owner.cardHolder.maxWidthPx = width;
            changed = true;
        }
        if (height != owner.cardHolder.maxHeightPx) {
            owner.cardHolder.maxHeightPx = height;
            changed = true;
        }
        android.view.ViewGroup.LayoutParams lp =
                owner.cardHolder.getLayoutParams();
        if (lp != null && width > 0 && lp.width != width) {
            lp.width = width;
            owner.cardHolder.setLayoutParams(lp);
            changed = true;
        }
        if (changed && owner.cardOpen) {
            owner.cardHolder.requestLayout();
        }
    }

    /** Aplica o pixel na tela. Não grava âncora. Se a
     *  margem já é essa mas o layout real está em outro
     *  lugar (passada velha da rotação), força relayout em
     *  vez de sair cedo achando que já está certo. */
    void display(int left, int top, int parentWidth,
            int parentHeight) {
        boolean gravityStart = owner.params.gravity
                == (android.view.Gravity.TOP
                        | android.view.Gravity.START);
        if (owner.positioned && gravityStart
                && left == owner.params.leftMargin
                && top == owner.params.topMargin
                && left == owner.floating.getLeft()
                && top == owner.floating.getTop()) {
            return;
        }
        owner.positioned = true;
        owner.params.gravity = android.view.Gravity.TOP
                | android.view.Gravity.START;
        owner.params.leftMargin = left;
        owner.params.topMargin = top;
        owner.params.rightMargin = 0;
        owner.floating.setLayoutParams(owner.params);
        if (owner.parent != null) owner.parent.requestLayout();
    }
}
