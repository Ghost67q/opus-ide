package com.opus.ide.screens.editor.sora.syntax;

import java.util.List;

/**
 * Colorizador de uma linha. Recebe o estado vindo da
 * linha anterior e devolve os trechos da linha mais o
 * estado para a próxima. Sem regex e sem olhar o
 * arquivo inteiro: é isso que mantém a edição leve.
 */
public interface LineTokenizer {

    final class Result {
        public final SyntaxState state;
        public final List<SyntaxToken> tokens;

        public Result(SyntaxState state, List<SyntaxToken> tokens) {
            this.state = state;
            this.tokens = tokens;
        }
    }

    Result tokenize(CharSequence line, SyntaxState state);
}
