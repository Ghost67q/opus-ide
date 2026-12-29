package com.opus.ide.screens.editor.sora.syntax;

import java.util.ArrayList;
import java.util.List;

import io.github.rosemoe.sora.lang.styling.Span;
import io.github.rosemoe.sora.lang.styling.TextStyle;
import io.github.rosemoe.sora.widget.schemes.EditorColorScheme;

/**
 * Traduz categorias para estilos do Sora usando só IDs
 * do esquema de cores. Quem pinta esses IDs é o
 * EditorThemeAdapter, com o tema nativo da IDE: trocar
 * tema ou accent repinta a sintaxe junto, sem o
 * colorizador saber que tema existe.
 */
public final class SyntaxStyles {

    private SyntaxStyles() {}

    public static long styleOf(TokenType type) {
        switch (type) {
            case KEYWORD:
                return TextStyle.makeStyle(
                        EditorColorScheme.KEYWORD, true);
            case TYPE:
            case ANNOTATION:
                return TextStyle.makeStyle(
                        EditorColorScheme.ANNOTATION);
            case STRING:
            case NUMBER:
                return TextStyle.makeStyle(
                        EditorColorScheme.LITERAL);
            case COMMENT:
                return TextStyle.makeStyle(
                        EditorColorScheme.COMMENT);
            case FUNCTION:
                return TextStyle.makeStyle(
                        EditorColorScheme.FUNCTION_NAME);
            case OPERATOR:
                return TextStyle.makeStyle(
                        EditorColorScheme.OPERATOR);
            case TAG:
                return TextStyle.makeStyle(
                        EditorColorScheme.HTML_TAG, true);
            case ATTRIBUTE:
            case PROPERTY:
                return TextStyle.makeStyle(
                        EditorColorScheme.ATTRIBUTE_NAME);
            case VALUE:
                return TextStyle.makeStyle(
                        EditorColorScheme.ATTRIBUTE_VALUE);
            case NORMAL:
            default:
                return TextStyle.makeStyle(
                        EditorColorScheme.TEXT_NORMAL);
        }
    }

    /**
     * Trechos da linha viram spans do Sora: sempre começa
     * na coluna 0 e trechos vizinhos com o mesmo estilo
     * são fundidos, para não gerar span à toa.
     */
    public static List<Span> toSpans(List<SyntaxToken> tokens) {
        List<Span> spans = new ArrayList<>(tokens.size() + 1);
        long lastStyle = -1;
        for (SyntaxToken token : tokens) {
            long style = styleOf(token.type);
            if (!spans.isEmpty() && style == lastStyle) continue;
            if (spans.isEmpty() && token.column > 0) {
                spans.add(Span.obtain(0,
                        styleOf(TokenType.NORMAL)));
                lastStyle = styleOf(TokenType.NORMAL);
                if (style == lastStyle) continue;
            }
            spans.add(Span.obtain(token.column, style));
            lastStyle = style;
        }
        if (spans.isEmpty()) {
            spans.add(Span.obtain(0, styleOf(TokenType.NORMAL)));
        }
        return spans;
    }
}
