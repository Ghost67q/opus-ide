package com.opus.ui.components;

/**
 * Linha de edicao do terminal: texto e cursor separados da
 * saida. Print novo entra no buffer de saida e nunca apaga
 * nem mistura o que esta sendo digitado; a tela desenha
 * esta linha depois da saida, junto do prompt.
 * Logica pura (sem Android) pra fixture direta.
 */
public final class TerminalLineEditor {

    private final StringBuilder text = new StringBuilder();
    private int cursor;
    private int composingStart = -1;
    private int composingLength;

    public String text() { return text.toString(); }
    public int cursor() { return cursor; }
    public boolean isEmpty() { return text.length() == 0; }

    public void setText(String value) {
        text.setLength(0);
        if (value != null) text.append(value);
        cursor = text.length();
        composingStart = -1;
        composingLength = 0;
    }

    public void clear() { setText(""); }

    /** Insere no cursor (sem quebra de linha: quem chama
     *  separa linhas antes). */
    public void insert(String value) {
        if (value == null || value.isEmpty()) return;
        finishComposing();
        text.insert(cursor, value);
        cursor += value.length();
    }

    /** Composicao do teclado (acento etc.): aparece na
     *  linha e a proxima composicao/commit substitui. */
    public void setComposing(String value) {
        if (composingStart < 0) {
            composingStart = cursor;
            composingLength = 0;
        }
        text.replace(composingStart,
                composingStart + composingLength,
                value == null ? "" : value);
        composingLength = value == null ? 0 : value.length();
        cursor = composingStart + composingLength;
    }

    public void finishComposing() {
        composingStart = -1;
        composingLength = 0;
    }

    public void commit(String value) {
        if (composingStart >= 0) {
            text.replace(composingStart,
                    composingStart + composingLength,
                    value == null ? "" : value);
            cursor = composingStart
                    + (value == null ? 0 : value.length());
            finishComposing();
        } else {
            insert(value);
        }
    }

    /** Backspace: apaga da linha, nunca da saida. */
    public void deleteBefore(int count) {
        finishComposing();
        int n = Math.min(Math.max(0, count), cursor);
        if (n == 0) return;
        text.delete(cursor - n, cursor);
        cursor -= n;
    }

    public void deleteAfter(int count) {
        finishComposing();
        int n = Math.min(Math.max(0, count),
                text.length() - cursor);
        if (n == 0) return;
        text.delete(cursor, cursor + n);
    }

    public void moveCursor(int delta) {
        finishComposing();
        cursor = Math.max(0, Math.min(text.length(),
                cursor + delta));
    }

    public void cursorHome() { finishComposing(); cursor = 0; }
    public void cursorEnd() {
        finishComposing();
        cursor = text.length();
    }

    /** Ctrl+U: apaga a linha inteira. */
    public void deleteLine() { clear(); }

    /** Ctrl+K: apaga do cursor ate o fim. */
    public void deleteToEnd() {
        finishComposing();
        text.setLength(cursor);
    }

    /** Ctrl+W: apaga a palavra antes do cursor. */
    public void deleteWordBefore() {
        finishComposing();
        int at = cursor;
        while (at > 0 && text.charAt(at - 1) == ' ') at--;
        while (at > 0 && text.charAt(at - 1) != ' ') at--;
        text.delete(at, cursor);
        cursor = at;
    }
}
