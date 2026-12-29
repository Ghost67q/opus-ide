package com.opus.engine.buildgradler;

import java.util.ArrayList;
import java.util.List;

/**
 * Leitura de gradle.properties como o Gradle le:
 * linha logica com continuacao (barra invertida no
 * fim da linha fisica junta a proxima), CRLF, chave
 * com separador = : ou espaco e escapes do formato
 * properties. Ler so a primeira linha fisica de um
 * org.gradle.jvmargs multilinha deixava a barra de
 * continuacao como argumento solto do daemon:
 * "java \ --add-opens=..." e o Java tentava carregar
 * a classe principal "\".
 */
final class GradleProperties {

    private GradleProperties() {}

    /**
     * Linhas logicas do arquivo: continuacao resolvida
     * (a barra final sai e a proxima linha entra sem o
     * recuo), comentario e linha em branco nao
     * continuam. O resto do conteudo e preservado.
     */
    static List<String> logicalLines(String text) {
        List<String> out = new ArrayList<String>();
        if (text == null) return out;
        StringBuilder current = null;
        boolean currentContinues = false;
        String[] physicalLines = text.split("\n", -1);
        for (int n = 0; n < physicalLines.length; n++) {
            String physical = physicalLines[n];
            if (n == physicalLines.length - 1
                    && physical.isEmpty() && current == null) {
                continue;
            }
            String line = physical.endsWith("\r")
                    ? physical.substring(0,
                            physical.length() - 1)
                    : physical;
            if (current == null) {
                String trimmed = line.trim();
                if (trimmed.isEmpty()
                        || trimmed.startsWith("#")
                        || trimmed.startsWith("!")) {
                    out.add(line);
                    continue;
                }
                current = new StringBuilder(line);
            } else {
                current.append(stripLeadingWhitespace(line));
            }
            currentContinues = endsWithContinuation(current);
            if (currentContinues) {
                current.setLength(current.length() - 1);
            } else {
                out.add(current.toString());
                current = null;
            }
        }
        if (current != null) {
            out.add(current.toString());
        }
        return out;
    }

    /** Chave de uma linha logica; "" se nao e propriedade. */
    static String keyOf(String logicalLine) {
        if (logicalLine == null) return "";
        int i = skipWhitespace(logicalLine, 0);
        if (i >= logicalLine.length()
                || logicalLine.charAt(i) == '#'
                || logicalLine.charAt(i) == '!') {
            return "";
        }
        StringBuilder key = new StringBuilder();
        while (i < logicalLine.length()) {
            char c = logicalLine.charAt(i);
            if (c == '\\' && i + 1 < logicalLine.length()) {
                i = appendDecoded(logicalLine, i, key);
                continue;
            }
            if (c == '=' || c == ':'
                    || Character.isWhitespace(c)) {
                break;
            }
            key.append(c);
            i++;
        }
        return key.toString();
    }

    /**
     * Valor da chave (ultima ocorrencia vence, como no
     * Gradle), com escapes do formato properties
     * decodificados; null se a chave nao existe.
     */
    static String value(String text, String wantedKey) {
        String found = null;
        for (String line : logicalLines(text)) {
            if (!wantedKey.equals(keyOf(line))) continue;
            int i = skipWhitespace(line, 0);
            while (i < line.length()) {
                char c = line.charAt(i);
                if (c == '\\' && i + 1 < line.length()) {
                    i += 2;
                    continue;
                }
                if (c == '=' || c == ':'
                        || Character.isWhitespace(c)) {
                    break;
                }
                i++;
            }
            i = skipWhitespace(line, i);
            if (i < line.length()
                    && (line.charAt(i) == '='
                            || line.charAt(i) == ':')) {
                i++;
                i = skipWhitespace(line, i);
            }
            found = decode(line.substring(i)).trim();
        }
        return found;
    }

    /**
     * Argumentos de JVM sem barra invertida solta: token
     * so de barras (continuacao que vazou ou config do
     * usuario) sai, barra solta no fim de um token sai.
     * Aspas e escapes dentro do token sao preservados.
     */
    static String sanitizeJvmArgs(String args) {
        if (args == null) return "";
        StringBuilder out = new StringBuilder();
        for (String token : tokens(args)) {
            String clean = cleanToken(token);
            if (clean.isEmpty()) continue;
            if (out.length() > 0) out.append(' ');
            out.append(clean);
        }
        return out.toString();
    }

    /** True se sanitizeJvmArgs removeria alguma barra. */
    static boolean hasStrayBackslash(String args) {
        if (args == null) return false;
        for (String token : tokens(args)) {
            if (!cleanToken(token).equals(token)) {
                return true;
            }
        }
        return false;
    }

    private static String cleanToken(String token) {
        boolean onlyBackslashes = token.length() > 0;
        for (int i = 0; i < token.length(); i++) {
            if (token.charAt(i) != '\\') {
                onlyBackslashes = false;
                break;
            }
        }
        if (onlyBackslashes) return "";
        int trailing = 0;
        for (int i = token.length() - 1; i >= 0
                && token.charAt(i) == '\\'; i--) {
            trailing++;
        }
        if (trailing % 2 == 1) {
            return token.substring(0, token.length() - 1);
        }
        return token;
    }

    /** Tokens separados por espaco, respeitando aspas. */
    static List<String> tokens(String args) {
        List<String> out = new ArrayList<String>();
        StringBuilder token = null;
        char quote = 0;
        for (int i = 0; i < args.length(); i++) {
            char c = args.charAt(i);
            if (quote != 0) {
                token.append(c);
                if (c == '\\' && i + 1 < args.length()) {
                    token.append(args.charAt(++i));
                } else if (c == quote) {
                    quote = 0;
                }
                continue;
            }
            if (Character.isWhitespace(c)) {
                if (token != null) {
                    out.add(token.toString());
                    token = null;
                }
                continue;
            }
            if (token == null) token = new StringBuilder();
            token.append(c);
            if (c == '"' || c == '\'') {
                quote = c;
            } else if (c == '\\'
                    && i + 1 < args.length()
                    && (!Character.isWhitespace(
                                    args.charAt(i + 1))
                            || token.indexOf("=") >= 0)) {
                // Escape dentro do token; espaco escapado
                // so em valor (token com =). Barra antes
                // de espaco fora de valor e continuacao
                // que vazou: token fecha e o cleanToken
                // tira a barra.
                token.append(args.charAt(++i));
            }
        }
        if (token != null) out.add(token.toString());
        return out;
    }

    private static boolean endsWithContinuation(
            CharSequence line) {
        int trailing = 0;
        for (int i = line.length() - 1; i >= 0
                && line.charAt(i) == '\\'; i--) {
            trailing++;
        }
        return trailing % 2 == 1;
    }

    private static String stripLeadingWhitespace(
            String line) {
        int i = skipWhitespace(line, 0);
        return line.substring(i);
    }

    private static int skipWhitespace(String s, int i) {
        while (i < s.length()
                && Character.isWhitespace(s.charAt(i))) {
            i++;
        }
        return i;
    }

    private static String decode(String raw) {
        StringBuilder out = new StringBuilder();
        int i = 0;
        while (i < raw.length()) {
            char c = raw.charAt(i);
            if (c == '\\' && i + 1 < raw.length()) {
                i = appendDecoded(raw, i, out);
            } else {
                out.append(c);
                i++;
            }
        }
        return out.toString();
    }

    /** Decodifica um escape properties; devolve o proximo indice. */
    private static int appendDecoded(String s, int i,
            StringBuilder out) {
        char c = s.charAt(i + 1);
        switch (c) {
            case 't': out.append('\t'); return i + 2;
            case 'n': out.append('\n'); return i + 2;
            case 'r': out.append('\r'); return i + 2;
            case 'f': out.append('\f'); return i + 2;
            case 'u': {
                int j = i + 1;
                while (j < s.length()
                        && s.charAt(j) == 'u') {
                    j++;
                }
                if (j + 4 <= s.length()) {
                    try {
                        out.append((char) Integer.parseInt(
                                s.substring(j, j + 4), 16));
                        return j + 4;
                    } catch (NumberFormatException ignored) {}
                }
                out.append('u');
                return i + 2;
            }
            default:
                out.append(c);
                return i + 2;
        }
    }
}
