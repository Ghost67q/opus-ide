package com.opus.engine.linux;

/**
 * Remove so os avisos exatos que shell interativo sem PTY
 * imprime e que nao da pra suprimir na origem:
 *
 *   bash: cannot set terminal process group (<pid>):
 *       Permission denied
 *   bash: no job control in this shell
 *   bash: [<pid>: <job> (<n>)] tcsetattr: Permission denied
 *   sh: <n>: can't access tty; job control turned off
 *
 * Vale a sessao inteira, nao so a abertura: bash/sh
 * aninhado imprime os mesmos avisos de novo, e o tcsetattr
 * aparece quando um job morre por sinal. Filtro por
 * prefixo: segura so bytes que ainda podem virar um dos
 * avisos; divergiu, entrega tudo. Erro real nunca casa o
 * padrao exato com pid, entao nunca some -- so some texto
 * identico ao aviso, byte a byte.
 */
final class LinuxNoiseFilter {

    /** Trecho literal ou corrida de digitos (null). */
    private static final String[][] TEMPLATES = {
        {"bash: cannot set terminal process group (", null,
                "): Permission denied\n"},
        {"bash: no job control in this shell\n"},
        {"bash: [", null, ": ", null, " (", null,
                ")] tcsetattr: Permission denied\n"},
        {"sh: ", null,
                ": can't access tty; job control turned off\n"},
    };

    private final StringBuilder pending = new StringBuilder();

    /** Bytes pra entregar (pode ser vazio). */
    byte[] feed(byte[] data, int length) {
        StringBuilder emit = new StringBuilder();
        for (int i = 0; i < length; i++) {
            char c = (char) (data[i] & 0xFF);
            if (pending.length() == 0 && c != 'b' && c != 's') {
                emit.append(c);
                continue;
            }
            pending.append(c);
            drain(emit, false);
        }
        return bytes(emit);
    }

    /** Fim do stream: parcial segurado nao some. */
    byte[] flush() {
        StringBuilder emit = new StringBuilder();
        drain(emit, true);
        return bytes(emit);
    }

    private void drain(StringBuilder emit, boolean end) {
        while (pending.length() > 0) {
            String cur = pending.toString();
            if (matches(cur, true)) {
                pending.setLength(0);
                return;
            }
            if (!end && matches(cur, false)) return;
            emit.append(cur.charAt(0));
            pending.deleteCharAt(0);
        }
    }

    /** complete=true: aviso inteiro; false: ainda pode virar. */
    private static boolean matches(String cur, boolean complete) {
        for (int t = 0; t < TEMPLATES.length; t++) {
            if (matchesTemplate(cur, TEMPLATES[t], complete)) {
                return true;
            }
        }
        return false;
    }

    private static boolean matchesTemplate(String cur,
            String[] template, boolean complete) {
        int at = 0;
        for (int s = 0; s < template.length; s++) {
            String part = template[s];
            if (part == null) {
                int digits = 0;
                while (at + digits < cur.length()
                        && Character.isDigit(
                                cur.charAt(at + digits))) {
                    digits++;
                }
                if (digits == 0) return false;
                at += digits;
                if (at == cur.length()) {
                    return !complete
                            || s == template.length - 1;
                }
                continue;
            }
            int take = Math.min(part.length(),
                    cur.length() - at);
            if (take <= 0) return !complete;
            if (!part.regionMatches(0, cur, at, take)) {
                return false;
            }
            at += take;
            if (at == cur.length()) {
                return take == part.length()
                        ? (!complete
                                || s == template.length - 1)
                        : !complete;
            }
        }
        return complete && at == cur.length();
    }

    private static byte[] bytes(StringBuilder text) {
        try {
            return text.toString().getBytes("ISO-8859-1");
        } catch (java.io.UnsupportedEncodingException e) {
            return new byte[0];
        }
    }
}
