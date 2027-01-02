package com.opus.ide.core;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import com.opus.engine.mcp.McpManager;

/**
 * Ação Aprovar/Recusar da notificação de permissão MCP.
 * Cai no mesmo McpConfirmations.decide do dialog nativo
 * (revalida token/permissão e é idempotente por status):
 * decidir aqui não executa de novo ao abrir a IDE.
 */
public final class McpNotificationReceiver
        extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null
                || !McpNotifications.ACTION_DECIDE.equals(
                        intent.getAction())) {
            return;
        }
        String id = intent.getStringExtra(
                McpNotifications.EXTRA_ID);
        boolean approved = intent.getBooleanExtra(
                McpNotifications.EXTRA_APPROVED, false);
        if (id == null || id.isEmpty()) return;
        McpNotifications.confirmationDecided(context, id);
        // Executar a tool aprovada pode demorar: fora da
        // thread do receiver, como no caminho do dialog
        // (decide roda na thread de quem chamou).
        final Context app = context.getApplicationContext();
        new Thread(new Runnable() {
            @Override public void run() {
                McpManager.get(app).confirmations
                        .decide(id, approved);
            }
        }, "mcp-confirm-decide").start();
    }
}
