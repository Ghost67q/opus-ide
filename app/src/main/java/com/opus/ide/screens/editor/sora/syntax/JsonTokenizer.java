package com.opus.ide.screens.editor.sora.syntax;

import java.util.ArrayList;
import java.util.List;

/**
 * Colorizador básico de JSON: chave separada do valor
 * em texto, números, true/false/null e pontuação.
 * Comentário // e de bloco também colorem, para os
 * arquivos de configuração que aceitam.
 */
public final class JsonTokenizer implements LineTokenizer {

    @Override
    public Result tokenize(CharSequence line, SyntaxState state) {
        List<SyntaxToken> tokens = new ArrayList<>();
        int n = line.length();
        int i = 0;
        boolean blockComment =
                state.mode == SyntaxState.BLOCK_COMMENT;

        while (i < n) {
            if (blockComment) {
                int end = indexOf(line, "*/", i);
                emit(tokens, i, TokenType.COMMENT);
                if (end < 0) {
                    i = n;
                } else {
                    i = end + 2;
                    blockComment = false;
                }
                continue;
            }
            char c = line.charAt(i);
            if (c == ' ' || c == '\t') {
                int start = i;
                while (i < n && (line.charAt(i) == ' '
                        || line.charAt(i) == '\t')) i++;
                emit(tokens, start, TokenType.NORMAL);
                continue;
            }
            if (c == '/' && i + 1 < n
                    && line.charAt(i + 1) == '/') {
                emit(tokens, i, TokenType.COMMENT);
                i = n;
                break;
            }
            if (c == '/' && i + 1 < n
                    && line.charAt(i + 1) == '*') {
                emit(tokens, i, TokenType.COMMENT);
                blockComment = true;
                i += 2;
                continue;
            }
            if (c == '"') {
                int start = i;
                i = scanString(line, i);
                // Texto seguido de ':' é chave do objeto.
                int j = i;
                while (j < n && (line.charAt(j) == ' '
                        || line.charAt(j) == '\t')) j++;
                emit(tokens, start, j < n
                        && line.charAt(j) == ':'
                        ? TokenType.PROPERTY
                        : TokenType.STRING);
                continue;
            }
            if (Character.isDigit(c)
                    || (c == '-' && i + 1 < n
                            && Character.isDigit(
                                    line.charAt(i + 1)))) {
                emit(tokens, i, TokenType.NUMBER);
                i = scanNumber(line, i);
                continue;
            }
            if (Character.isLetter(c)) {
                int start = i;
                while (i < n
                        && Character.isLetter(line.charAt(i))) {
                    i++;
                }
                String word = line.subSequence(start, i)
                        .toString();
                emit(tokens, start,
                        word.equals("true")
                                || word.equals("false")
                                || word.equals("null")
                                ? TokenType.KEYWORD
                                : TokenType.NORMAL);
                continue;
            }
            emit(tokens, i, TokenType.OPERATOR);
            i++;
        }
        return new Result(blockComment
                ? SyntaxState.of(SyntaxState.BLOCK_COMMENT)
                : SyntaxState.INITIAL, tokens);
    }

    private static int scanString(CharSequence line, int i) {
        int n = line.length();
        i++;
        while (i < n) {
            char c = line.charAt(i);
            if (c == '\\') {
                i += 2;
            } else if (c == '"') {
                return i + 1;
            } else {
                i++;
            }
        }
        return n;
    }

    private static int scanNumber(CharSequence line, int i) {
        int n = line.length();
        if (i < n && line.charAt(i) == '-') i++;
        while (i < n) {
            char c = line.charAt(i);
            if (Character.isDigit(c) || c == '.' || c == 'e'
                    || c == 'E' || c == '+' || c == '-') {
                i++;
            } else {
                break;
            }
        }
        return i;
    }

    private static int indexOf(CharSequence line, String target,
            int from) {
        int max = line.length() - target.length();
        for (int i = Math.max(0, from); i <= max; i++) {
            boolean match = true;
            for (int k = 0; k < target.length(); k++) {
                if (line.charAt(i + k) != target.charAt(k)) {
                    match = false;
                    break;
                }
            }
            if (match) return i;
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
