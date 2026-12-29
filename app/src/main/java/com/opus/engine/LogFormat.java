package com.opus.engine;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Formato comum dos logs da IDE (Java puro, testavel fora
 * do aparelho). Mapa completo em docs/LOGS.md.
 *
 * Padrao: toda execucao tem um id de sessao curto
 * (build-1227-202501-3f9a, preview-..., crash-...,
 * mcp-..., app-<pid>-<inicio>) e cada registro em arquivo
 * carrega esse id entre colchetes, pra correlacionar
 * console, arquivo, caixa-preta e historico MCP da mesma
 * execucao. O console continua curto: o id aparece uma
 * vez (cabecalho/linha de estado), o detalhe fica no
 * arquivo com o id em cada linha.
 *
 * Fontes (separadas de verdade, nunca misturadas):
 *  build   - saida do build do projeto (log.txt)
 *  ide     - eventos da IDE sobre o projeto
 *            (androidlogger.txt)
 *  app     - eventos do app em execucao, via debug
 *            injetado (opus-debug/events.log)
 *  preview - caixa-preta da sessao de preview
 *            (.opus/preview-blackbox.log)
 *  crash   - crash da propria IDE (crash-last.txt)
 *  mcp     - historico de chamadas MCP (history.jsonl)
 */
public final class LogFormat {

    private LogFormat() {}

    private static final AtomicInteger SEQUENCE =
            new AtomicInteger();
    private static final Pattern SESSION_TAG = Pattern
            .compile("\\[((?:build|preview|crash|mcp|app)"
                    + "-[A-Za-z0-9-]+)\\]");

    /** Id novo de execucao: kind-MMdd-HHmmss-xxxx. */
    public static String newSessionId(String kind) {
        long now = System.currentTimeMillis();
        String stamp = new SimpleDateFormat(
                "MMdd-HHmmss", Locale.US).format(new Date(now));
        int seq = SEQUENCE.incrementAndGet() & 0xFFFF;
        int mix = (int) (now ^ (now >>> 16)) & 0xFFFF;
        return kind + "-" + stamp + "-"
                + String.format(Locale.US, "%04x", seq ^ mix);
    }

    /** Hora com milissegundos: HH:mm:ss.SSS. */
    public static String stamp(long atMs) {
        return new SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
                .format(new Date(atMs));
    }

    /** Data e hora: yyyy-MM-dd HH:mm:ss.SSS. */
    public static String dateStamp(long atMs) {
        return new SimpleDateFormat(
                "yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
                .format(new Date(atMs));
    }

    /** "[build-...]" ou "" sem id. */
    public static String tag(String sessionId) {
        return sessionId == null || sessionId.isEmpty()
                ? "" : "[" + sessionId + "]";
    }

    /** Id de sessao gravado numa linha, ou null. */
    public static String sessionIdOf(String line) {
        if (line == null) return null;
        Matcher matcher = SESSION_TAG.matcher(line);
        return matcher.find() ? matcher.group(1) : null;
    }

    /** Normaliza nivel pra V/D/I/W/E ("" = todos). */
    public static String normalizeLevel(String level) {
        if (level == null) return "";
        String value = level.trim().toUpperCase(Locale.US);
        if (value.isEmpty()) return "";
        if (value.equals("VERBOSE")) return "V";
        if (value.equals("DEBUG")) return "D";
        if (value.equals("INFO")) return "I";
        if (value.equals("WARN") || value.equals("WARNING")) {
            return "W";
        }
        if (value.equals("ERROR") || value.equals("ERR")) {
            return "E";
        }
        if (value.length() == 1
                && "VDIWE".indexOf(value.charAt(0)) >= 0) {
            return value;
        }
        return "";
    }

    /** Peso do nivel: V=0 D=1 I=2 W=3 E=4. */
    public static int levelRank(String level) {
        if ("E".equals(level)) return 4;
        if ("W".equals(level)) return 3;
        if ("I".equals(level)) return 2;
        if ("D".equals(level)) return 1;
        return 0;
    }

    /**
     * Nivel de uma linha de log em texto; linha sem marca
     * conta como I. Reconhece o formato do AndroidLogger
     * ("MM-dd HH:mm:ss L OpusIDE [sessao]: msg"), o do
     * debug formatado ("HH:mm:ss L kind: texto") e marcas
     * de erro/aviso no corpo (build/caixa-preta).
     */
    public static String lineLevel(String line) {
        if (line == null) return "I";
        Matcher marker = Pattern.compile(
                "^\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}"
                        + " ([VDIWE]) ").matcher(line);
        if (marker.find()) return marker.group(1);
        marker = Pattern.compile(
                "^\\d{2}:\\d{2}:\\d{2}(?:\\.\\d{3})?"
                        + " (?:\\[[^\\]]+\\] )?([VDIWE]) ")
                .matcher(line);
        if (marker.find()) return marker.group(1);
        String lower = line.toLowerCase(Locale.US);
        if (lower.contains("error") || lower.contains("erro:")
                || lower.contains(" erro ")
                || lower.contains("exception")
                || lower.contains("failed")
                || lower.contains("falhou")
                || lower.contains("fatal")
                || lower.contains("crash")) {
            return "E";
        }
        if (lower.contains("warning") || lower.contains("aviso")
                || lower.startsWith("w/")) {
            return "W";
        }
        return "I";
    }

    /** Ultimas maxLines linhas do texto (maxLines<=0: tudo). */
    public static String tail(String text, int maxLines) {
        if (text == null) return "";
        if (maxLines <= 0) return text;
        String[] lines = text.split("\n");
        if (lines.length <= maxLines) return text;
        StringBuilder out = new StringBuilder();
        for (int i = lines.length - maxLines;
                i < lines.length; i++) {
            out.append(lines[i]).append('\n');
        }
        return out.toString();
    }
}
