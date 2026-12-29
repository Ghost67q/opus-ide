package com.opus.engine.buildgradler;


/** Texto de fonte de build sem comentario. */
final class GradleSourceText {

    private GradleSourceText() {}

    /**
     * Comentario fora antes de qualquer regex: versao
     * velha comentada (// compileSdk 99, AGP antigo em
     * bloco) nao e declaracao. String fica intacta
     * (URL com // dentro de aspas nao e comentario);
     * quebra de linha preservada pra ancora de linha e
     * limite [^\n] continuarem valendo. TOML/properties
     * comentam com #; script com barra-barra e bloco.
     */
    static String stripComments(String text, String name) {
        boolean hash = name.endsWith(".toml")
                || name.endsWith(".properties");
        StringBuilder out = new StringBuilder(text.length());
        int i = 0;
        int n = text.length();
        while (i < n) {
            char c = text.charAt(i);
            if (c == '"' || c == '\'') {
                int end = stringEnd(text, i, c);
                out.append(text, i, end);
                i = end;
            } else if (!hash && c == '/' && i + 1 < n
                    && text.charAt(i + 1) == '/') {
                i = skipLineComment(text, i, out);
            } else if (!hash && c == '/' && i + 1 < n
                    && text.charAt(i + 1) == '*') {
                i = skipBlockComment(text, i, out);
            } else if (hash && c == '#'
                    && (i == 0 || text.charAt(i - 1) == '\n'
                            || Character.isWhitespace(
                                    text.charAt(i - 1)))) {
                i = skipLineComment(text, i, out);
            } else {
                out.append(c);
                i++;
            }
        }
        return out.toString();
    }

    /** Fim (exclusivo) da string que abre em start. */
    private static int stringEnd(String text, int start,
            char quote) {
        int n = text.length();
        boolean triple = start + 2 < n
                && text.charAt(start + 1) == quote
                && text.charAt(start + 2) == quote;
        int i = start + (triple ? 3 : 1);
        while (i < n) {
            char c = text.charAt(i);
            if (c == '\\' && quote == '"') {
                i += 2;
                continue;
            }
            if (triple && c == quote && i + 2 < n
                    && text.charAt(i + 1) == quote
                    && text.charAt(i + 2) == quote) {
                return i + 3;
            }
            if (!triple && c == quote) return i + 1;
            if (!triple && c == '\n') return i;
            i++;
        }
        return n;
    }

    private static int skipLineComment(String text,
            int start, StringBuilder out) {
        int i = start;
        while (i < text.length() && text.charAt(i) != '\n') {
            out.append(' ');
            i++;
        }
        return i;
    }

    private static int skipBlockComment(String text,
            int start, StringBuilder out) {
        int i = start;
        while (i < text.length()) {
            if (text.charAt(i) == '*'
                    && i + 1 < text.length()
                    && text.charAt(i + 1) == '/') {
                out.append("  ");
                return i + 2;
            }
            out.append(text.charAt(i) == '\n' ? '\n' : ' ');
            i++;
        }
        return i;
    }}
