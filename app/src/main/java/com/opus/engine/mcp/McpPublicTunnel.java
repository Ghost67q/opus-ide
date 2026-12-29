package com.opus.engine.mcp;

/**
 * Provedor de acesso público do MCP. Implementado pelo srv.us
 * (McpTunnel, SSH) e pelo Cloudflare (McpCloudflare, biblioteca Java).
 */
public interface McpPublicTunnel {

    String STOPPED = "stopped";
    String CONNECTING = "connecting";
    String CONNECTED = "connected";
    String RECONNECTING = "reconnecting";

    /** Estado atual: uma das constantes acima. */
    String status();

    /** URL HTTPS pública atribuída pelo provedor, ou vazia. */
    String url();

    /** Último erro (vazio quando está tudo certo). */
    String lastError();

    /** Abre o túnel para a porta local. Não faz nada se já está ativo. */
    void start(int port);

    /** Derruba o túnel agora, sem mexer na preferência salva. */
    void stopNow();

    /**
     * Saude real da instancia: tentando/conectado de verdade,
     * nao status velho de uma instancia que ja morreu.
     */
    boolean healthy();
}
