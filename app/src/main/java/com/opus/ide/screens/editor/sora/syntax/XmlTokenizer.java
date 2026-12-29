package com.opus.ide.screens.editor.sora.syntax;

import java.util.ArrayList;
import java.util.List;

/**
 * Colorizador básico de XML: tags, atributos, valores,
 * comentários, CDATA, entidades e instruções de
 * processamento. Tag aberta atravessa linhas pelo
 * estado, igual comentário e CDATA.
 */
public final class XmlTokenizer implements LineTokenizer {

    @Override
    public Result tokenize(CharSequence line, SyntaxState state) {
        List<SyntaxToken> tokens = new ArrayList<>();
        int n = line.length();
        int i = 0;
        int mode = state.mode;

        while (i < n) {
            if (mode == SyntaxState.XML_COMMENT) {
                int end = indexOf(line, "-->", i);
                emit(tokens, i, TokenType.COMMENT);
                if (end < 0) {
                    i = n;
                } else {
                    i = end + 3;
                    mode = SyntaxState.NORMAL;
                }
                continue;
            }
            if (mode == SyntaxState.CDATA) {
                int end = indexOf(line, "]]>", i);
                emit(tokens, i, TokenType.STRING);
                if (end < 0) {
                    i = n;
                } else {
                    i = end + 3;
                    mode = SyntaxState.NORMAL;
                }
                continue;
            }
            if (mode == SyntaxState.XML_TAG) {
                i = insideTag(line, i, tokens);
                if (i < n && line.charAt(i) == '>') {
                    emit(tokens, i, TokenType.TAG);
                    i++;
                    mode = SyntaxState.NORMAL;
                }
                continue;
            }

            char c = line.charAt(i);
            if (c == '<') {
                if (startsWith(line, "<!--", i)) {
                    emit(tokens, i, TokenType.COMMENT);
                    mode = SyntaxState.XML_COMMENT;
                    i += 4;
                } else if (startsWith(line, "<![CDATA[", i)) {
                    emit(tokens, i, TokenType.STRING);
                    mode = SyntaxState.CDATA;
                    i += 9;
                } else {
                    // <tag, </tag, <?pi, <!DOCTYPE
                    int start = i;
                    i++;
                    if (i < n && (line.charAt(i) == '/'
                            || line.charAt(i) == '?'
                            || line.charAt(i) == '!')) {
                        i++;
                    }
                    while (i < n && isNameChar(line.charAt(i))) {
                        i++;
                    }
                    emit(tokens, start, TokenType.TAG);
                    mode = SyntaxState.XML_TAG;
                }
                continue;
            }
            if (c == '&') {
                int end = indexOf(line, ";", i);
                if (end > i && end - i <= 12) {
                    emit(tokens, i, TokenType.ANNOTATION);
                    i = end + 1;
                    continue;
                }
            }
            int start = i;
            while (i < n && line.charAt(i) != '<'
                    && line.charAt(i) != '&') i++;
            if (i == start) i++;
            emit(tokens, start, TokenType.NORMAL);
        }
        return new Result(SyntaxState.of(mode), tokens);
    }

    /**
     * Dentro de uma tag: atributo, igual e valor. Para
     * no '>' (quem fecha é o laço principal) ou no fim
     * da linha, mantendo o estado de tag aberta.
     */
    private int insideTag(CharSequence line, int i,
            List<SyntaxToken> tokens) {
        int n = line.length();
        while (i < n) {
            char c = line.charAt(i);
            if (c == '>') return i;
            if (c == '/' && i + 1 < n
                    && line.charAt(i + 1) == '>') {
                emit(tokens, i, TokenType.TAG);
                return i + 1;
            }
            if (c == '?' && i + 1 < n
                    && line.charAt(i + 1) == '>') {
                emit(tokens, i, TokenType.TAG);
                return i + 1;
            }
            if (c == ' ' || c == '\t') {
                int start = i;
                while (i < n && (line.charAt(i) == ' '
                        || line.charAt(i) == '\t')) i++;
                emit(tokens, start, TokenType.NORMAL);
                continue;
            }
            if (c == '"' || c == '\'') {
                emit(tokens, i, TokenType.VALUE);
                i = scanQuoted(line, i, c);
                continue;
            }
            if (c == '=') {
                emit(tokens, i, TokenType.OPERATOR);
                i++;
                continue;
            }
            if (isNameChar(c)) {
                int start = i;
                while (i < n && isNameChar(line.charAt(i))) i++;
                // Nome seguido de '=' é atributo; senão é
                // valor solto ou nome de declaração.
                int j = i;
                while (j < n && (line.charAt(j) == ' '
                        || line.charAt(j) == '\t')) j++;
                emit(tokens, start, j < n
                        && line.charAt(j) == '='
                        ? TokenType.ATTRIBUTE
                        : TokenType.VALUE);
                continue;
            }
            emit(tokens, i, TokenType.OPERATOR);
            i++;
        }
        return i;
    }

    private static int scanQuoted(CharSequence line, int i,
            char quote) {
        int n = line.length();
        i++;
        while (i < n && line.charAt(i) != quote) i++;
        return i < n ? i + 1 : n;
    }

    private static boolean isNameChar(char c) {
        return Character.isLetterOrDigit(c) || c == '_'
                || c == '-' || c == '.' || c == ':';
    }

    private static boolean startsWith(CharSequence line,
            String prefix, int from) {
        if (from + prefix.length() > line.length()) return false;
        for (int k = 0; k < prefix.length(); k++) {
            if (line.charAt(from + k) != prefix.charAt(k)) {
                return false;
            }
        }
        return true;
    }

    private static int indexOf(CharSequence line, String target,
            int from) {
        int max = line.length() - target.length();
        for (int i = Math.max(0, from); i <= max; i++) {
            if (startsWith(line, target, i)) return i;
        }
        return -1;
    }

    private static void emit(List<SyntaxToken> tokens, int column,
            TokenType type) {
        if (!tokens.isEmpty()) {
            SyntaxToken last = tokens.get(tokens.size() - 1);
            if (last.column == column) {
                tokens.set(tokens.size() - 1,
                        new SyntaxToken(column, type));
                return;
            }
            if (last.type == type) return;
        }
        tokens.add(new SyntaxToken(column, type));
    }
}
