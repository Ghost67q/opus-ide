package com.opus.ui.components;

import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.text.style.UnderlineSpan;
import com.opus.ui.theme.Theme;

/** Renderizacao do texto do ConsoleView: cor por linha do
 *  log comum e spans do buffer ANSI + linha em edicao.
 *  Funcoes puras sobre o estado recebido; quem guarda o
 *  estado e o ConsoleView. */
final class ConsoleLogColor {

    private ConsoleLogColor() {}

    static int blend(int color, int toward,
                             float amount) {
        int r = (int) (((color >> 16) & 0xFF) * (1 - amount)
                + ((toward >> 16) & 0xFF) * amount);
        int g = (int) (((color >> 8) & 0xFF) * (1 - amount)
                + ((toward >> 8) & 0xFF) * amount);
        int b = (int) ((color & 0xFF) * (1 - amount)
                + (toward & 0xFF) * amount);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    static String lastLine(String text) {
        if (text == null || text.isEmpty()) return "";
        String[] lines = text.split("\n");
        for (int i = lines.length - 1; i >= 0; i--) {
            if (!lines[i].trim().isEmpty()) return lines[i].trim();
        }
        return "";
    }

    /**
     * Hierarquia do log (cores do tema, claro/escuro):
     * etapa em negrito com marcador, detalhe discreto,
     * sucesso/erro/aviso semanticos, tempo/memoria apagados,
     * diagnostico menor. O texto copiado nao muda.
     */
    static CharSequence colorize(String text) {
        SpannableStringBuilder builder = new SpannableStringBuilder(text);
        int start = 0;
        while (start < text.length()) {
            int end = text.indexOf('\n', start);
            if (end < 0) end = text.length();
            if (end > start) {
                styleLine(builder, text.substring(start, end), start, end);
            }
            start = end + 1;
        }
        return builder;
    }

    static void span(SpannableStringBuilder b, int color,
            int from, int to) {
        if (to > from) {
            b.setSpan(new ForegroundColorSpan(color), from, to,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
    }

    static void styleLine(SpannableStringBuilder b, String line,
            int start, int end) {
        String trimmed = line.trim();
        String lower = trimmed.toLowerCase(java.util.Locale.ROOT);
        int indent = line.length() - line.replaceFirst("^ +", "").length();

        // Diagnostico: acessivel, mas nao compete com o erro.
        if (trimmed.startsWith("[diag]")) {
            span(b, Theme.FAINT, start, end);
            b.setSpan(new RelativeSizeSpan(0.85f), start, end,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            return;
        }
        // Etapa: marcador accent + titulo em negrito; o
        // sufixo (memoria/tempo) fica apagado e menor.
        if (trimmed.startsWith("▸") || trimmed.startsWith("—")
                || trimmed.startsWith("---")) {
            int marker = start + indent;
            span(b, Theme.ACCENT, marker, Math.min(marker + 1, end));
            span(b, Theme.TEXT, marker + 1, end);
            b.setSpan(new StyleSpan(Typeface.BOLD), marker, end,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            int suffix = line.lastIndexOf(" · ");
            if (suffix < 0) suffix = line.lastIndexOf(" (");
            if (suffix > indent) {
                span(b, Theme.FAINT, start + suffix, end);
                b.setSpan(new RelativeSizeSpan(0.85f),
                        start + suffix, end,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            return;
        }
        // Diagnostico do clang: caminho:linha:coluna discreto,
        // "error:"/"warning:" e mensagem em destaque; trecho
        // e caret apagados.
        int diagAt = Math.max(line.indexOf(": error:"),
                line.indexOf(": warning:"));
        if (diagAt > indent) {
            boolean warn = line.indexOf(": warning:") == diagAt;
            int msgAt = line.indexOf(": ", diagAt + 2);
            span(b, Theme.MUTED, start, start + diagAt + 1);
            span(b, warn ? Theme.WARNING : Theme.DANGER,
                    start + diagAt + 1,
                    msgAt > 0 ? start + msgAt + 1 : end);
            b.setSpan(new StyleSpan(Typeface.BOLD),
                    start + diagAt + 1, end,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            if (msgAt > 0) {
                span(b, Theme.TEXT, start + msgAt + 1, end);
            }
            return;
        }
        if (trimmed.startsWith("|")
                || trimmed.matches("^[0-9]+ \\|.*")
                || trimmed.matches("^[0-9]+ errors? generated\\.$")) {
            span(b, Theme.FAINT, start, end);
            return;
        }
        boolean error = trimmed.startsWith("ERRO")
                || lower.startsWith("error:")
                || lower.contains(": error:")
                || lower.contains("cannot link")
                || lower.contains("exception");
        if (error) {
            span(b, Theme.DANGER, start, end);
            if (trimmed.startsWith("ERRO")) {
                b.setSpan(new StyleSpan(Typeface.BOLD), start, end,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            return;
        }
        if (lower.startsWith("aviso") || lower.contains("warning:")) {
            span(b, Theme.WARNING, start, end);
            return;
        }
        boolean success = trimmed.startsWith("✓")
                || lower.startsWith("apk pronto")
                || lower.contains("build conclu")
                || lower.endsWith("pronto")
                || lower.contains(" pronto:");
        if (success) {
            span(b, Theme.SUCCESS, start, end);
            return;
        }
        // Detalhe indentado discreto; rotulo "Chave:" em
        // destaque leve e valor normal.
        if (indent >= 2) {
            span(b, Theme.MUTED, start, end);
        } else {
            int colon = line.indexOf(": ");
            if (colon > 0 && colon < 24) {
                span(b, Theme.MUTED, start, start + colon + 1);
                span(b, Theme.TEXT, start + colon + 1, end);
            }
        }
        // Tempo/tamanho no fim da linha: apagado.
        int time = Math.max(line.lastIndexOf(" em "),
                line.lastIndexOf(" · "));
        if (time > indent && (line.endsWith(" ms")
                || line.endsWith("s") || line.contains(" MB"))) {
            span(b, Theme.FAINT, start + time, end);
        }
        // Contador de repeticao (xN) apagado.
        if (line.endsWith(")") && line.contains(" (x")) {
            span(b, Theme.FAINT, start + line.lastIndexOf(" (x"), end);
        }
    }

    static CharSequence renderLog(boolean ansiMode, String logText,
        AnsiText ansi, String editLineText, int editLineCursor,
        boolean editLineVisible) {
        if (!ansiMode) return colorize(logText);
        SpannableStringBuilder builder =
                new SpannableStringBuilder();
        java.util.List<java.util.List<AnsiText.Run>> snapshot =
                ansi.snapshot();
        for (int r = 0; r < snapshot.size(); r++) {
            if (r > 0) builder.append('\n');
            for (AnsiText.Run run : snapshot.get(r)) {
                int from = builder.length();
                builder.append(run.text);
                int to = builder.length();
                if (to <= from) continue;
                int fg = run.inverse
                        ? (run.bg == -1 ? Theme.CODE_BG
                                : 0xFF000000 | run.bg)
                        : (run.fg == -1 ? Theme.SYN_TEXT
                                : 0xFF000000 | run.fg);
                if (run.dim) {
                    fg = blend(fg, Theme.CODE_BG, 0.45f);
                }
                builder.setSpan(new ForegroundColorSpan(fg),
                        from, to,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                int bg = run.inverse
                        ? (run.fg == -1 ? Theme.SYN_TEXT
                                : 0xFF000000 | run.fg)
                        : (run.bg == -1 ? -1
                                : 0xFF000000 | run.bg);
                if (bg != -1) {
                    builder.setSpan(
                            new BackgroundColorSpan(bg),
                            from, to,
                            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
                if (run.bold || run.italic) {
                    int style = run.bold && run.italic
                            ? Typeface.BOLD_ITALIC
                            : run.bold ? Typeface.BOLD
                            : Typeface.ITALIC;
                    builder.setSpan(new StyleSpan(style),
                            from, to,
                            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
                if (run.underline) {
                    builder.setSpan(new UnderlineSpan(),
                            from, to,
                            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
            }
        }
        appendEditLine(builder, ansiMode, editLineText, editLineCursor,
                editLineVisible);
        return builder;
    }


    /** Linha em edicao + cursor bloco, depois da saida. */
    static void appendEditLine(SpannableStringBuilder b,
        boolean ansiMode, String editLineText,
        int editLineCursor, boolean editLineVisible) {
        if (!ansiMode || !editLineVisible) return;
        int from = b.length();
        b.append(editLineText);
        int cursorAt = from + Math.max(0, Math.min(
                editLineText.length(), editLineCursor));
        if (cursorAt >= b.length()) {
            b.append("\u2588");
            b.setSpan(new ForegroundColorSpan(Theme.SUCCESS),
                    cursorAt, cursorAt + 1,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        } else {
            b.setSpan(new BackgroundColorSpan(Theme.SUCCESS),
                    cursorAt, cursorAt + 1,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            b.setSpan(new ForegroundColorSpan(Theme.CODE_BG),
                    cursorAt, cursorAt + 1,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
    }

}
