package com.opus.ide.screens.editor.sora.syntax;

import java.util.Objects;

/**
 * Estado que atravessa linhas (comentário de bloco, tag
 * aberta, string crua...). Imutável: o analisador
 * incremental compara estados para saber até onde uma
 * edição muda a coloração das linhas seguintes.
 */
public final class SyntaxState {
    public static final int NORMAL = 0;
    public static final int BLOCK_COMMENT = 1;
    public static final int XML_COMMENT = 2;
    public static final int CDATA = 3;
    public static final int XML_TAG = 4;
    public static final int RAW_STRING = 5;
    public static final int TRIPLE_STRING = 6;

    public static final SyntaxState INITIAL =
            new SyntaxState(NORMAL, 0, null);

    public final int mode;
    /** Profundidade (comentário aninhado do Kotlin). */
    public final int depth;
    /** Delimitador da string crua C++ R"delim( ... )delim". */
    public final String delimiter;

    public SyntaxState(int mode, int depth, String delimiter) {
        this.mode = mode;
        this.depth = depth;
        this.delimiter = delimiter;
    }

    public static SyntaxState of(int mode) {
        return mode == NORMAL ? INITIAL
                : new SyntaxState(mode, 0, null);
    }

    @Override public boolean equals(Object other) {
        if (this == other) return true;
        if (!(other instanceof SyntaxState)) return false;
        SyntaxState that = (SyntaxState) other;
        return mode == that.mode && depth == that.depth
                && Objects.equals(delimiter, that.delimiter);
    }

    @Override public int hashCode() {
        return Objects.hash(mode, depth, delimiter);
    }
}
