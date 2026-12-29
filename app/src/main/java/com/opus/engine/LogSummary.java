package com.opus.engine;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Resumo curto de log de build pra colar fora da IDE:
 * resultado, bloco do erro, causa raiz, linhas de
 * APK/split/assinatura/ABI, avisos repetidos como
 * contagem e cauda curta. Mesma logica do script
 * resumo-log.py validado nos logs reais; teto de
 * 120 linhas (rodape incluso), sem duplicar linha.
 * Java 8, sem Android: testavel fora do aparelho.
 */
public final class LogSummary {

    private static final int MAX_LINES = 120;
    private static final int ERROR_BLOCK_LINES = 25;
    private static final int TAIL_LINES = 15;
    private static final int TOP_WARNINGS = 3;

    private static final Pattern RESULT = Pattern.compile(
            "BUILD (SUCCESSFUL|FAILED)|actionable tasks|ERRO:|exit \\d+");
    private static final Pattern ERROR_MARK = Pattern.compile(
            "What went wrong|FAILURE:|Execution failed|Could not|error:",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern STOP_MARK = Pattern.compile(
            "\\s*\\* (Try|Get more help)");
    private static final Pattern APK_LINE = Pattern.compile(
            "\\.apk\\b|split|assinatur|signing|arm64|armeabi|x86_64",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern WARNING = Pattern.compile(
            "\\b(warning|deprecat)", Pattern.CASE_INSENSITIVE);

    private LogSummary() {
    }

    /** Resumo do log; vazio se o log nao tem linha util. */
    public static String summarize(String log) {
        if (log == null || log.trim().isEmpty()) {
            return "";
        }
        String[] lines = splitLines(log);
        List<String> out = new ArrayList<String>();
        LinkedHashSet<String> seen = new LinkedHashSet<String>();
        // 1) resultado e contagem de tarefas
        for (String line : lines) {
            if (RESULT.matcher(line).find()) {
                add(out, seen, line);
            }
        }
        // 2) bloco do erro (ate 25 linhas apos o marcador)
        for (int i = 0; i < lines.length; i++) {
            if (ERROR_MARK.matcher(lines[i]).find()) {
                int end = Math.min(i + ERROR_BLOCK_LINES, lines.length);
                for (int j = i; j < end; j++) {
                    if (j > i && STOP_MARK.matcher(lines[j]).lookingAt()) {
                        break;
                    }
                    add(out, seen, lines[j]);
                }
                break;
            }
        }
        // 3) primeira causa raiz
        for (String line : lines) {
            if (line.contains("Caused by:")) {
                add(out, seen, line);
                break;
            }
        }
        // 4) APK/split/assinatura/ABI (decide instalavel)
        for (String line : lines) {
            if (APK_LINE.matcher(line).find()
                    && !line.contains("Transforming")) {
                add(out, seen, line);
            }
        }
        // 5) avisos repetidos viram contagem (top 3)
        Map<String, Integer> warns =
                new LinkedHashMap<String, Integer>();
        for (String line : lines) {
            String trimmed = line.trim();
            if (!trimmed.isEmpty() && WARNING.matcher(line).find()) {
                Integer n = warns.get(trimmed);
                warns.put(trimmed, n == null ? 1 : n + 1);
            }
        }
        List<Map.Entry<String, Integer>> top =
                new ArrayList<Map.Entry<String, Integer>>(warns.entrySet());
        Collections.sort(top, new Comparator<Map.Entry<String, Integer>>() {
            @Override
            public int compare(Map.Entry<String, Integer> a,
                               Map.Entry<String, Integer> b) {
                return b.getValue().compareTo(a.getValue());
            }
        });
        for (int i = 0; i < Math.min(TOP_WARNINGS, top.size()); i++) {
            Map.Entry<String, Integer> e = top.get(i);
            add(out, seen, "[" + e.getValue() + "x] " + e.getKey());
        }
        // 6) cauda curta pra contexto final
        for (int i = Math.max(0, lines.length - TAIL_LINES);
                i < lines.length; i++) {
            add(out, seen, lines[i]);
        }
        if (out.isEmpty()) {
            return "";
        }
        // Rodape incluso no teto: quem cola mostra que e
        // resumo e o tamanho do log original.
        out.add("[resumo: " + out.size() + " linhas de "
                + lines.length + " do log original]");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < out.size(); i++) {
            if (i > 0) {
                sb.append('\n');
            }
            sb.append(out.get(i));
        }
        return sb.toString();
    }

    private static void add(List<String> out,
                            LinkedHashSet<String> seen, String line) {
        String trimmed = line.trim();
        // -1 reserva a ultima linha pro rodape (teto 120).
        if (!trimmed.isEmpty() && !seen.contains(trimmed)
                && out.size() < MAX_LINES - 1) {
            seen.add(trimmed);
            out.add(trimmed);
        }
    }

    private static String[] splitLines(String log) {
        String[] lines = log.split("\r\n|\r|\n", -1);
        if (lines.length > 0 && lines[lines.length - 1].isEmpty()
                && (log.endsWith("\n") || log.endsWith("\r"))) {
            String[] cut = new String[lines.length - 1];
            System.arraycopy(lines, 0, cut, 0, cut.length);
            return cut;
        }
        return lines;
    }
}
