package com.opus.engine;

/**
 * Textos visiveis do engine (console de build/preview,
 * progresso de setup, erros) com i18n sem depender da
 * ui-lib: o engine compila antes e sem ela no classpath
 * (build.js), entao quem tem o bundle de idiomas e o app.
 * O app injeta o provedor uma vez na abertura:
 *
 *   EngineTexts.setProvider(new EngineTexts.Provider() {
 *       public String t(String key) { return I18n.t(key); }
 *   });
 *
 * Sem provedor (ou chave ausente no bundle), vale o
 * fallback pt curto embutido na chamada. Chaves
 * s_tx_eng_N moram nos bundles assets/i18n (pt-BR/en).
 * Placeholders {0}, {1}... sao trocados pelos args.
 */
public final class EngineTexts {

    public interface Provider {
        String t(String key);
    }

    private static volatile Provider provider;

    private EngineTexts() {}

    public static void setProvider(Provider value) {
        provider = value;
    }

    public static String t(String key, String ptFallback,
                           Object... args) {
        String text = null;
        Provider current = provider;
        if (current != null) {
            try {
                text = current.t(key);
            } catch (Throwable ignored) {
                text = null;
            }
        }
        if (text == null || text.isEmpty() || text.equals(key)) {
            text = ptFallback;
        }
        if (args != null) {
            for (int i = 0; i < args.length; i++) {
                text = text.replace("{" + i + "}",
                        String.valueOf(args[i]));
            }
        }
        return text;
    }
}
