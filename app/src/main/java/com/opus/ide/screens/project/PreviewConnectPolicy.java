package com.opus.ide.screens.project;

/**
 * Politica de recuperacao da conexao do preview isolado:
 * um retry automatico so na fase de conexao (bind/abertura
 * da tela), antes de qualquer sinal de preparacao do
 * guest. Crash do guest (sinal ja recebido) e troca com
 * sessao anterior viva nunca repetem por aqui: o fim e
 * reportado como sempre.
 */
final class PreviewConnectPolicy {

    /** Silencio maximo durante o launch isolado: cobre
     *  bind, abertura da tela e espera da preparacao
     *  anterior (join de 30s no :preview) com margem.
     *  Log/progresso do :preview rearmam a janela. */
    static final long LAUNCH_INACTIVITY_MS = 45000L;

    static final int MAX_CONNECT_RETRIES = 1;

    private PreviewConnectPolicy() {}

    static boolean shouldRetry(int retriesDone,
                               boolean signalReceived,
                               boolean keptSessionRunning,
                               boolean hasConfig) {
        return hasConfig
                && !signalReceived
                && !keptSessionRunning
                && retriesDone < MAX_CONNECT_RETRIES;
    }
}
