package com.opus.engine.sandbox;

/**
 * Decisoes puras da troca de sessao do preview (build com
 * preview rodando): a sessao antiga segue viva durante o
 * build e a preparacao da nova; a troca so acontece com o
 * pacote novo preparado, no launch. Falha antes da troca
 * mantem a antiga; falha executando o guest novo ja e
 * depois da troca (dois guests nao executam ao mesmo
 * tempo no mesmo sandbox/processo).
 */
public final class PreviewSwap {

    public static final String SLOT_MAIN = "package";
    public static final String SLOT_ALT = "package-b";

    private PreviewSwap() {}

    /** Slot de extracao valido: so os dois conhecidos. */
    public static String validSlot(String slot) {
        return SLOT_ALT.equals(slot) ? SLOT_ALT : SLOT_MAIN;
    }

    /**
     * Slot da nova preparacao sem apagar a estrutura que a
     * sessao viva ainda pode abrir por caminho (classpath,
     * libs): alterna entre package/ e package-b/. Sem
     * sessao viva (null/desconhecido), o principal.
     */
    public static String alternateSlot(String currentSlot) {
        if (SLOT_MAIN.equals(currentSlot)) return SLOT_ALT;
        if (SLOT_ALT.equals(currentSlot)) return SLOT_MAIN;
        return SLOT_MAIN;
    }

    /** Falha de launch mantem a sessao anterior rodando:
     *  so quando ela existe, segue viva e nao foi parada
     *  pedida pelo usuario (cancelamento encerra tudo). */
    public static boolean keepCurrentOnLaunchFailure(
            boolean hasCurrent, boolean currentRunning,
            boolean cancelled) {
        return hasCurrent && currentRunning && !cancelled;
    }

    /** Depois do build, lanca a nova versao: nao se o
     *  usuario parou o preview durante o build, se o
     *  projeto trocou ou se o build foi cancelado. */
    public static boolean shouldLaunchAfterBuild(
            boolean stopRequestedDuringBuild,
            boolean sameProject, boolean cancelled) {
        return !stopRequestedDuringBuild && sameProject
                && !cancelled;
    }
}
