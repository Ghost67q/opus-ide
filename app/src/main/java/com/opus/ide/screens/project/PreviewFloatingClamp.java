package com.opus.ide.screens.project;

/**
 * Clamp puro (sem Android) da unidade flutuante do preview.
 * Invariante dura: quando a barra cabe no pai, ela fica
 * INTEIRA dentro da área visível após qualquer sequência
 * de arrasto/rotação/resize; com o card de diagnóstico
 * aberto e cabendo, a unidade inteira fica dentro. Se o
 * card não cabe, volta a regra da barra.
 *
 * Coordenadas: left/top são a posição da unidade no pai;
 * barOffsetX/barWidth/barHeight descrevem a barra dentro da
 * unidade (a barra fica no topo, alinhada ao fim). Os
 * tamanhos têm que ser os NATURAIS da barra/unidade: o
 * medido com margem grande vem espremido pelo Android
 * (WRAP_CONTENT mede AT_MOST pai menos margem) e clamp
 * com tamanho espremido deixa a barra real fora da tela.
 *
 * Âncora do usuário: onde a BARRA está em relação ao
 * tamanho do pai em que ele arrastou. O arrasto já clampa
 * duro antes de gravar, então a âncora nasce sempre
 * dentro — nunca guarda posição vazando pra rotação
 * seguinte restaurar. A âncora só muda por arrasto (e o
 * arrasto novo substitui a anterior por completo, sem
 * memória); rotação/resize só projeta com clamp duro,
 * nunca regrava a partir do pixel projetado. Voltar ao
 * tamanho do arrasto devolve o pixel arrastado exato.
 */
public final class PreviewFloatingClamp {

    private PreviewFloatingClamp() {}

    /** Âncora horizontal do usuário: posição da barra
     *  (left da unidade + offset da barra) sobre a largura
     *  do pai em que ele arrastou. Quem chama passa o
     *  pixel já clampado duro (Position.drag), então a
     *  âncora fica sempre na faixa de barra inteira
     *  dentro. */
    public static double anchorLeft(int left, int barOffsetX,
            int parentWidth) {
        if (parentWidth <= 0) return 0;
        return (double) (left + barOffsetX) / parentWidth;
    }

    /** Projeta a âncora neste pai: pixel proporcional já
     *  com clamp duro (barra inteira dentro quando cabe).
     *  No pai original devolve o left original exato se ele
     *  estava inteiro dentro. */
    public static int projectedLeft(double anchor,
            int unitWidth, int barOffsetX, int barWidth,
            int parentWidth, boolean cardOpen) {
        if (parentWidth <= 0 || barWidth <= 0) return 0;
        int left = (int) Math.round(anchor * parentWidth)
                - barOffsetX;
        return fullyInsideLeft(left, unitWidth, barOffsetX,
                barWidth, parentWidth, cardOpen);
    }

    /** Âncora vertical do usuário: top já clampado duro
     *  sobre a altura do pai em que ele arrastou. */
    public static double anchorTop(int top, int parentHeight) {
        if (parentHeight <= 0) return 0;
        return (double) top / parentHeight;
    }

    /** Projeta a âncora vertical neste pai, clamp duro. */
    public static int projectedTop(double anchor,
            int unitHeight, int barHeight, int parentHeight,
            boolean cardOpen) {
        if (parentHeight <= 0 || barHeight <= 0) return 0;
        int top = (int) Math.round(anchor * parentHeight);
        return fullyInsideTop(top, unitHeight, barHeight,
                parentHeight, cardOpen);
    }

    /** Clamp duro, o mesmo no arrasto e na projeção:
     *  barra inteira dentro do pai quando ela cabe (senão
     *  encosta na esquerda). Card aberto só manda na faixa
     *  se a unidade couber; senão vale a regra da barra,
     *  pra barra continuar inteira mesmo com card maior
     *  que o pai. */
    public static int fullyInsideLeft(int left, int unitWidth,
            int barOffsetX, int barWidth, int parentWidth,
            boolean cardOpen) {
        if (parentWidth <= 0 || barWidth <= 0) return left;
        boolean cardFits = cardOpen && unitWidth > 0
                && unitWidth <= parentWidth;
        int width = cardFits
                ? unitWidth : barOffsetX + barWidth;
        int min = cardFits ? 0 : -barOffsetX;
        int max = parentWidth - width;
        if (max < min) return min;
        return clamp(left, min, max);
    }

    public static int fullyInsideTop(int top, int unitHeight,
            int barHeight, int parentHeight, boolean cardOpen) {
        if (parentHeight <= 0 || barHeight <= 0) return top;
        boolean cardFits = cardOpen && unitHeight > 0
                && unitHeight <= parentHeight;
        int height = cardFits ? unitHeight : barHeight;
        int max = parentHeight - height;
        if (max < 0) return 0;
        return clamp(top, 0, max);
    }

    /**
     * Largura contida do card: o desejado (300dp), nunca
     * mais que 88% do pai nem encostando nas bordas
     * (margem lateral total). Tela estreita encolhe o
     * painel; tela larga não estica além do desejado.
     */
    public static int cardWidth(int parentWidth,
            int desiredWidth, int sideMargin) {
        if (desiredWidth <= 0) return 0;
        if (parentWidth <= 0) return desiredWidth;
        int cap = Math.min(desiredWidth,
                parentWidth * 88 / 100);
        cap = Math.min(cap, parentWidth - sideMargin);
        return Math.max(0, cap);
    }

    /**
     * Altura contida do card: fração do pai (60% retrato,
     * 68% paisagem, onde a altura é o recurso escasso),
     * teto absoluto e nunca o que sobra inteiro abaixo
     * da barra. O excedente rola dentro do card; o painel
     * não cresce até o fim da tela. Piso de leitura só
     * vale se couber sem cobrir a tela toda.
     */
    public static int cardHeight(int parentWidth,
            int parentHeight, int barHeight,
            int reservedBelowBar, int absoluteMax,
            int minReadable) {
        if (parentHeight <= 0 || absoluteMax <= 0) return 0;
        boolean landscape = parentWidth > parentHeight;
        int cap = parentHeight * (landscape ? 68 : 60) / 100;
        cap = Math.min(cap, absoluteMax);
        int available = parentHeight - barHeight
                - reservedBelowBar;
        if (available > 0) cap = Math.min(cap, available);
        if (cap < minReadable && available >= minReadable) {
            cap = minReadable;
        }
        return Math.max(0, cap);
    }

    /**
     * Estado de posição da unidade (puro, testável sem
     * Android): a âncora do último arrasto e nada mais.
     * drag() é o único caminho que grava âncora — clampa
     * duro no pai ATUAL do arrasto e substitui a âncora
     * anterior por completo. project() só projeta a
     * âncora (ou o canto inicial, sem arrasto) num tamanho
     * de pai, com clamp duro, sem tocar na âncora: voltar
     * ao tamanho do arrasto devolve o pixel arrastado.
     */
    public static final class Position {
        private double anchorX;
        private double anchorY;
        private boolean hasAnchor;

        public boolean hasAnchor() { return hasAnchor; }

        /** Arrasto pra (left, top) neste pai: devolve o
         *  pixel clampado duro e grava a âncora dele,
         *  com o tamanho deste pai. */
        public int[] drag(int left, int top,
                int unitWidth, int unitHeight,
                int barOffsetX, int barWidth, int barHeight,
                int parentWidth, int parentHeight,
                boolean cardOpen) {
            int clampedLeft = fullyInsideLeft(left,
                    unitWidth, barOffsetX, barWidth,
                    parentWidth, cardOpen);
            int clampedTop = fullyInsideTop(top,
                    unitHeight, barHeight, parentHeight,
                    cardOpen);
            anchorX = anchorLeft(clampedLeft, barOffsetX,
                    parentWidth);
            anchorY = anchorTop(clampedTop, parentHeight);
            hasAnchor = true;
            return new int[]{clampedLeft, clampedTop};
        }

        /** Projeção neste pai (rotação/resize/card):
         *  âncora do arrasto se houver, senão o canto
         *  inicial (cornerLeft/cornerTop), sempre clamp
         *  duro. Não grava âncora. */
        public int[] project(int unitWidth, int unitHeight,
                int barOffsetX, int barWidth, int barHeight,
                int parentWidth, int parentHeight,
                boolean cardOpen,
                int cornerLeft, int cornerTop) {
            if (hasAnchor) {
                return new int[]{
                    projectedLeft(anchorX, unitWidth,
                            barOffsetX, barWidth,
                            parentWidth, cardOpen),
                    projectedTop(anchorY, unitHeight,
                            barHeight, parentHeight,
                            cardOpen)};
            }
            return new int[]{
                fullyInsideLeft(cornerLeft, unitWidth,
                        barOffsetX, barWidth, parentWidth,
                        cardOpen),
                fullyInsideTop(cornerTop, unitHeight,
                        barHeight, parentHeight, cardOpen)};
        }
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(value, max));
    }
}
