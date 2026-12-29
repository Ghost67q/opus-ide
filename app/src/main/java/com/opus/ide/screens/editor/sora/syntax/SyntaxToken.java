package com.opus.ide.screens.editor.sora.syntax;

/** Trecho de uma linha: a partir da coluna, vale o tipo. */
public final class SyntaxToken {
    public final int column;
    public final TokenType type;

    public SyntaxToken(int column, TokenType type) {
        this.column = column;
        this.type = type;
    }
}
