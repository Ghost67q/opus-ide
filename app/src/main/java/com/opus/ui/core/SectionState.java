package com.opus.ui.core;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Estado declarativo de seções expansíveis da ui-lib.
 *
 * Separa três coisas que não devem se confundir:
 * - estado inicial declarado pelo app;
 * - estado automático conforme o conteúdo;
 * - preferência manual do usuário.
 *
 * AUTO: decide conforme o conteúdo (vazio fechado, com
 * conteúdo aberto); a escolha manual da sessão prevalece.
 * EXPANDED: começa aberto, independente do conteúdo.
 * COLLAPSED: começa fechado, independente do conteúdo.
 * USER: respeita exclusivamente a última escolha manual,
 * persistida por chave entre sessões; sem escolha anterior,
 * cai para a decisão automática pelo conteúdo.
 */
public enum SectionState {
    AUTO,
    EXPANDED,
    COLLAPSED,
    USER;

    private static final String PREFS = "opus_ui_section_state";

    /**
     * Resolve se a seção deve estar expandida.
     *
     * @param hasContent há conteúdo para mostrar
     * @param userChoice escolha manual desta sessão (null = nenhuma)
     * @param savedChoice última escolha manual persistida (USER)
     */
    public boolean resolveExpanded(boolean hasContent,
                                   Boolean userChoice,
                                   Boolean savedChoice) {
        switch (this) {
            case EXPANDED:
                return userChoice != null ? userChoice : true;
            case COLLAPSED:
                return userChoice != null ? userChoice : false;
            case USER:
                if (userChoice != null) return userChoice;
                if (savedChoice != null) return savedChoice;
                return hasContent;
            case AUTO:
            default:
                return userChoice != null ? userChoice : hasContent;
        }
    }

    /** Última escolha manual persistida para a chave, ou null. */
    public static Boolean savedChoice(Context ctx, String key) {
        if (ctx == null || key == null || key.isEmpty()) return null;
        SharedPreferences prefs =
                ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (!prefs.contains(key)) return null;
        return prefs.getBoolean(key, false);
    }

    /** Persiste a escolha manual do usuário para a chave. */
    public static void saveChoice(Context ctx, String key, boolean expanded) {
        if (ctx == null || key == null || key.isEmpty()) return;
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putBoolean(key, expanded).apply();
    }
}
