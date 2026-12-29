package com.opus.ide.screens.editor.sora.syntax;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Colorizador básico de C, C++ e Kotlin: comentários,
 * strings, caracteres, números, palavras-chave, tipos,
 * funções, anotações e preprocessor. Uma passada por
 * linha, sem regex; o estado carrega comentário de
 * bloco, string crua C++ e string tripla do Kotlin.
 */
public final class CLikeTokenizer implements LineTokenizer {

    private final SyntaxKind kind;
    private final Set<String> keywords;

    public CLikeTokenizer(SyntaxKind kind) {
        this.kind = kind;
        this.keywords = kind == SyntaxKind.C
                ? Keywords.C_KEYWORDS
                : kind == SyntaxKind.KOTLIN
                        ? Keywords.KOTLIN_KEYWORDS
                        : Keywords.CPP_KEYWORDS;
    }

    @Override
    public Result tokenize(CharSequence line, SyntaxState state) {
        List<SyntaxToken> tokens = new ArrayList<>();
        int n = line.length();
        int i = 0;
        int depth = state.mode == SyntaxState.BLOCK_COMMENT
                ? Math.max(1, state.depth) : 0;
        String rawDelim = state.mode == SyntaxState.RAW_STRING
                ? state.delimiter : null;
        boolean triple = state.mode == SyntaxState.TRIPLE_STRING;
        boolean lineStart = true;

        while (i < n) {
            if (depth > 0) {
                int start = i;
                while (i < n && depth > 0) {
                    if (line.charAt(i) == '*'
                            && i + 1 < n
                            && line.charAt(i + 1) == '/') {
                        depth--;
                        i += 2;
                    } else if (kind == SyntaxKind.KOTLIN
                            && line.charAt(i) == '/'
                            && i + 1 < n
                            && line.charAt(i + 1) == '*') {
                        depth++;
                        i += 2;
                    } else {
                        i++;
                    }
                }
                emit(tokens, start, TokenType.COMMENT);
                lineStart = false;
                continue;
            }
            if (rawDelim != null) {
                String close = ")" + rawDelim + "\"";
                int end = indexOf(line, close, i);
                emit(tokens, i, TokenType.STRING);
                if (end < 0) {
                    i = n;
                } else {
                    i = end + close.length();
                    rawDelim = null;
                }
                lineStart = false;
                continue;
            }
            if (triple) {
                int end = indexOf(line, "\"\"\"", i);
                emit(tokens, i, TokenType.STRING);
                if (end < 0) {
                    i = n;
                } else {
                    i = end + 3;
                    triple = false;
                }
                lineStart = false;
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
                depth = 1;
                i += 2;
                lineStart = false;
                continue;
            }
            if (c == '#' && lineStart
                    && kind != SyntaxKind.KOTLIN) {
                i = preprocessor(line, i, tokens);
                lineStart = false;
                continue;
            }
            lineStart = false;

            if (c == '"') {
                if (kind == SyntaxKind.KOTLIN
                        && startsWith(line, "\"\"\"", i)) {
                    emit(tokens, i, TokenType.STRING);
                    triple = true;
                    i += 3;
                } else {
                    emit(tokens, i, TokenType.STRING);
                    i = scanQuoted(line, i, '"');
                }
                continue;
            }
            if (c == '\'') {
                int end = scanCharLiteral(line, i);
                if (end > i) {
                    emit(tokens, i, TokenType.STRING);
                    i = end;
                } else {
                    emit(tokens, i, TokenType.OPERATOR);
                    i++;
                }
                continue;
            }
            if (Character.isDigit(c)) {
                emit(tokens, i, TokenType.NUMBER);
                i = scanNumber(line, i);
                continue;
            }
            if (c == '@' && i + 1 < n
                    && isIdentStart(line.charAt(i + 1))) {
                int start = i;
                i++;
                while (i < n && isIdentPart(line.charAt(i))) i++;
                emit(tokens, start, TokenType.ANNOTATION);
                continue;
            }
            if (isIdentStart(c)) {
                int start = i;
                while (i < n && isIdentPart(line.charAt(i))) i++;
                String word = line.subSequence(start, i).toString();
                // Prefixos de string: u8".." L'..' R"delim(..)delim"
                if (i < n && (line.charAt(i) == '"'
                        || line.charAt(i) == '\'')) {
                    if (word.endsWith("R")
                            && line.charAt(i) == '"') {
                        int open = indexOf(line, "(", i);
                        if (open > i && open - i <= 18) {
                            rawDelim = line.subSequence(
                                    i + 1, open).toString();
                            emit(tokens, start, TokenType.STRING);
                            i = open + 1;
                            continue;
                        }
                    }
                    if (word.equals("u8") || word.equals("u")
                            || word.equals("U")
                            || word.equals("L")) {
                        emit(tokens, start, TokenType.STRING);
                        i = line.charAt(i) == '"'
                                ? scanQuoted(line, i, '"')
                                : Math.max(i + 1,
                                        scanCharLiteral(line, i));
                        continue;
                    }
                }
                emit(tokens, start, classify(line, word, i));
                continue;
            }
            int start = i;
            while (i < n && isOperator(line.charAt(i))) i++;
            if (i == start) i++;
            emit(tokens, start, TokenType.OPERATOR);
        }

        SyntaxState next;
        if (depth > 0) {
            next = new SyntaxState(
                    SyntaxState.BLOCK_COMMENT, depth, null);
        } else if (rawDelim != null) {
            next = new SyntaxState(
                    SyntaxState.RAW_STRING, 0, rawDelim);
        } else if (triple) {
            next = SyntaxState.of(SyntaxState.TRIPLE_STRING);
        } else {
            next = SyntaxState.INITIAL;
        }
        return new Result(next, tokens);
    }

    private TokenType classify(CharSequence line, String word,
            int after) {
        if (Keywords.TYPE_NAMES.contains(word)) {
            return TokenType.TYPE;
        }
        if (keywords.contains(word)) return TokenType.KEYWORD;
        int j = after;
        while (j < line.length()
                && (line.charAt(j) == ' '
                        || line.charAt(j) == '\t')) j++;
        if (j < line.length() && line.charAt(j) == '(') {
            return TokenType.FUNCTION;
        }
        if (j + 1 < line.length() && line.charAt(j) == ':'
                && line.charAt(j + 1) == ':') {
            return TokenType.TYPE;
        }
        if (!word.isEmpty()
                && Character.isUpperCase(word.charAt(0))) {
            return TokenType.TYPE;
        }
        return TokenType.NORMAL;
    }

    /** Linha de preprocessor: diretiva e caminho de include. */
    private int preprocessor(CharSequence line, int i,
            List<SyntaxToken> tokens) {
        int n = line.length();
        int start = i;
        i++;
        while (i < n && (line.charAt(i) == ' '
                || line.charAt(i) == '\t')) i++;
        while (i < n && isIdentPart(line.charAt(i))) i++;
        emit(tokens, start, TokenType.ANNOTATION);
        while (i < n) {
            char c = line.charAt(i);
            if (c == '"') {
                emit(tokens, i, TokenType.STRING);
                i = scanQuoted(line, i, '"');
            } else if (c == '<') {
                int end = indexOf(line, ">", i);
                emit(tokens, i, TokenType.STRING);
                i = end < 0 ? n : end + 1;
            } else if (c == '/' && i + 1 < n
                    && line.charAt(i + 1) == '/') {
                emit(tokens, i, TokenType.COMMENT);
                return n;
            } else {
                int from = i;
                while (i < n && line.charAt(i) != '"'
                        && line.charAt(i) != '<'
                        && line.charAt(i) != '/') i++;
                if (i == from) i++;
                emit(tokens, from, TokenType.NORMAL);
            }
        }
        return i;
    }

    private static int scanQuoted(CharSequence line, int i,
            char quote) {
        int n = line.length();
        i++;
        while (i < n) {
            char c = line.charAt(i);
            if (c == '\\') {
                i += 2;
            } else if (c == quote) {
                return i + 1;
            } else {
                i++;
            }
        }
        return n;
    }

    private static int scanCharLiteral(CharSequence line, int i) {
        int n = line.length();
        int j = i + 1;
        if (j >= n) return -1;
        if (line.charAt(j) == '\\') {
            j += 2;
            while (j < n && j < i + 12
                    && line.charAt(j) != '\'') j++;
        } else {
            j++;
        }
        return j < n && line.charAt(j) == '\'' && j > i + 1
                ? j + 1 : -1;
    }

    private static int scanNumber(CharSequence line, int i) {
        int n = line.length();
        while (i < n) {
            char c = line.charAt(i);
            if (Character.isLetterOrDigit(c) || c == '_'
                    || c == '.' || c == '\'') {
                i++;
                if ((c == 'e' || c == 'E' || c == 'p'
                        || c == 'P') && i < n
                        && (line.charAt(i) == '+'
                                || line.charAt(i) == '-')) {
                    i++;
                }
            } else {
                break;
            }
        }
        return i;
    }

    private static boolean isIdentStart(char c) {
        return Character.isLetter(c) || c == '_' || c == '$';
    }

    private static boolean isIdentPart(char c) {
        return Character.isLetterOrDigit(c) || c == '_'
                || c == '$';
    }

    private static boolean isOperator(char c) {
        return "+-*/%=<>!&|^~?:;,.()[]{}".indexOf(c) >= 0;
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
