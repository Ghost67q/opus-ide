package com.opus.ide.plugins;

/**
 * CharSequence com orcamento de acessos: regex
 * catastrofica (backtracking) estoura o orcamento, a
 * regra e abandonada naquela linha e o resto segue.
 * Regra lenta de plugin nao trava o editor.
 */
final class PluginSyntaxBoundedText
        implements CharSequence {

    private final CharSequence inner;
    private int budget = 200000;

    PluginSyntaxBoundedText(CharSequence inner) {
        this.inner = inner;
    }

    @Override public int length() {
        return inner.length();
    }

    @Override public char charAt(int index) {
        if (--budget < 0) {
            throw new IllegalStateException(
                    "regex de plugin estourou o orcamento");
        }
        return inner.charAt(index);
    }

    @Override public CharSequence subSequence(
            int start, int end) {
        // Sem orcamento no trecho: o matcher ja pagou
        // o custo pra chegar aqui.
        return inner.subSequence(start, end);
    }

    @Override public String toString() {
        return inner.toString();
    }
}
