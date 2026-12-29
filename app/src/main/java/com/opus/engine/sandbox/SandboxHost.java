package com.opus.engine.sandbox;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.ContentProvider;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Bundle;
import android.os.Handler;

/**
 * Ponte sessão (SandboxRunner) x contexto do guest: navegação,
 * serviços, broadcasts locais e providers são do runner; o
 * SandboxContext só delega aqui. Sem host instalado (antes do
 * launch / depois do stop) tudo volta ao comportamento contido
 * da parte 1: log + nada abre fora.
 */
public interface SandboxHost {

    /**
     * startActivity/startActivityForResult do guest. Componente
     * do guest abre dentro do preview; externo com handler
     * real só abre com aprovação do usuário no diálogo da IDE
     * (cancelar entrega resultado cancelado uma vez só);
     * sem handler retorna false e quem chamou lança
     * ActivityNotFoundException, como no Android real.
     * requestCode &lt; 0 = sem resultado. Retorna true se
     * tratado pela sessão.
     */
    boolean startGuestActivity(Activity caller, Intent intent,
                               int requestCode, Bundle options);

    /** Mesmo caminho com o resultWho do
     *  startActivityForResult (prefixo de fragmento), para o
     *  resultado cancelado do intent externo cair no lugar
     *  certo uma vez só. */
    boolean startGuestActivity(Activity caller, String resultWho,
                               Intent intent, int requestCode,
                               Bundle options);

    void startGuestActivities(Activity caller, Intent[] intents,
                              Bundle options);

    ComponentName startGuestService(Intent intent,
                                    boolean foreground);

    boolean stopGuestService(Intent intent);

    boolean bindGuestService(Intent intent,
                             ServiceConnection connection,
                             int flags);

    void unbindGuestService(ServiceConnection connection);

    /** Broadcast local: só componentes do guest recebem. */
    void sendGuestBroadcast(Intent intent, boolean ordered,
                            BroadcastReceiver resultReceiver,
                            Handler scheduler, int initialCode,
                            String initialData, Bundle initialExtras);

    /**
     * Intent de pedido de permissao do guest
     * (ACTION_REQUEST_PERMISSIONS): entrega o resultado
     * com os grants do toggle direto na Activity dele
     * (dispatchActivityResult assincrono; o token do guest
     * nao esta no ActivityThread, resultado via
     * Instrumentation.ActivityResult cairia no vazio).
     * resultWho e o who do startActivityForResult (prefixo
     * de permissoes/fragmento) ou null. True se era pedido
     * de permissao.
     */
    boolean handlePermissionRequest(Activity caller,
                                    String resultWho,
                                    Intent intent,
                                    int requestCode);

    /** Resultado cancelado de start externo (usuário
     *  cancelou no diálogo da IDE ou a abertura aprovada
     *  falhou), entregue na Activity do guest uma vez só. */
    void deliverCancelledResult(Activity caller,
                                String resultWho,
                                int requestCode);

    /** WindowManager da tela atual do guest (token real do
     *  host), ou null fora de sessao. */
    android.view.WindowManager guestWindowManager();

    /** Provider do guest por authority, ou null. */
    ContentProvider providerForAuthority(String authority);

    boolean isGuestAuthority(String authority);

    void log(String line);

    /**
     * Detalhe de contencao/diagnostico: vai so pra
     * caixa-preta da sessao, nunca pro console. Console e
     * etapa/tempo/erro limpo/aviso que muda decisao; o
     * resto (servico contido, ponte limitada, identidade,
     * estrutura) fica gravado aqui pra diagnostico sem
     * despejar dezenas de linhas explicativas a cada
     * launch.
     */
    void detail(String line);
}
