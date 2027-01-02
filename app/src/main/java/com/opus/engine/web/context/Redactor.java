package com.opus.engine.web.context;

import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Redacao de segredos (0.7.0): tokens, cookies, credenciais e parametros
 * sensiveis nunca saem em registros de rede, logs, eventos ou export.
 * Logica pura, sem Android.
 */
public final class Redactor {

    public static final String MASK = "[redacted]";

    private static final Pattern SENSITIVE_KEY = Pattern.compile(
            "(?i)(token|secret|password|passwd|pwd|auth|api[_-]?key|access[_-]?key"
                    + "|session|cookie|credential|private|bearer|signature|sig"
                    + "|code|otp|pin|jwt|refresh|username_or_email|csrf)");
    // Chaves cujo valor nunca sai em claro, em qualquer formato de corpo.
    private static final String KEYS =
            "password|passwd|pwd|username_or_email|csrftoken|csrf[_-]?token"
                    + "|access[_-]?token|refresh[_-]?token|auth[_-]?token|token"
                    + "|secret|api[_-]?key|session[_-]?id|auth|credential|otp";
    private static final Pattern BEARER = Pattern.compile(
            "(?i)Bearer\\s+[A-Za-z0-9._~+/=-]+");
    private static final Pattern BASIC = Pattern.compile(
            "(?i)Basic\\s+[A-Za-z0-9+/=]+");
    private static final Pattern JWT = Pattern.compile(
            "eyJ[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{4,}");
    // "chave":"valor" e a forma url-encoded %22chave%22%3A%22valor%22
    // (JSON aninhado em data= de form-urlencoded, ex.: corpo de login).
    private static final Pattern QUOTED_KV = Pattern.compile(
            "(?is)((?:%22|[\"'])(?:" + KEYS + ")(?:%22|[\"'])\\s*(?:%3A|[:=])\\s*(?:%22|[\"']))"
                    + "(?:\\\\.|(?!(?:%22|[\"'])).)*?"
                    + "((?:%22|[\"']))");
    // %22chave%22%3Avalor / chave%3Dvalor (url-encoded, sem aspas).
    private static final Pattern ENCODED_KV = Pattern.compile(
            "(?i)((?:%22)?(?:" + KEYS + ")(?:%22)?%3[AD])"
                    + "(?:(?!%2[CF]|%7D|&).)+");
    // Chave com ou sem aspas (JSON/form: password=...) + valor mascarado.
    private static final Pattern KV = Pattern.compile(
            "(?i)(\\b(?:" + KEYS + ")\\b[\"']?\\s*[:=]\\s*)"
                    + "(\"(?:\\\\.|[^\"\\\\])*\"|'(?:\\\\.|[^'\\\\])*'|[^\\s&,;\"']+)");

    private Redactor() {
    }

    public static boolean isSensitiveKey(String key) {
        return key != null && SENSITIVE_KEY.matcher(key).find();
    }

    /** Mascara valor se a chave for sensivel; senao redige o conteudo. */
    public static String value(String key, String raw) {
        if (raw == null) {
            return "";
        }
        if (isSensitiveKey(key)) {
            return MASK;
        }
        return text(raw);
    }

    /** Redige segredos embutidos em texto livre (logs, corpos, erros). */
    public static String text(String raw) {
        if (raw == null) {
            return "";
        }
        String out = BEARER.matcher(raw).replaceAll("Bearer " + MASK);
        out = BASIC.matcher(out).replaceAll("Basic " + MASK);
        out = JWT.matcher(out).replaceAll(MASK);
        out = QUOTED_KV.matcher(out).replaceAll("$1" + MASK + "$2");
        out = ENCODED_KV.matcher(out).replaceAll("$1" + MASK);
        out = KV.matcher(out).replaceAll("$1" + MASK);
        return out;
    }

    /** URL com query sensivel mascarada e userinfo removido. */
    public static String url(String raw) {
        if (raw == null) {
            return "";
        }
        String out = raw;
        int scheme = out.indexOf("://");
        if (scheme >= 0) {
            int at = out.indexOf('@', scheme + 3);
            int slash = out.indexOf('/', scheme + 3);
            if (at >= 0 && (slash < 0 || at < slash)) {
                out = out.substring(0, scheme + 3) + MASK + out.substring(at);
            }
        }
        int q = out.indexOf('?');
        if (q >= 0) {
            String head = out.substring(0, q + 1);
            String rest = out.substring(q + 1);
            String fragment = "";
            int hash = rest.indexOf('#');
            if (hash >= 0) {
                fragment = rest.substring(hash);
                rest = rest.substring(0, hash);
            }
            StringBuilder sb = new StringBuilder(head);
            String[] pairs = rest.split("&", -1);
            for (int i = 0; i < pairs.length; i++) {
                if (i > 0) {
                    sb.append('&');
                }
                int eq = pairs[i].indexOf('=');
                if (eq > 0 && isSensitiveKey(pairs[i].substring(0, eq))) {
                    sb.append(pairs[i], 0, eq + 1).append(MASK);
                } else {
                    sb.append(pairs[i]);
                }
            }
            out = sb.toString() + fragment;
        }
        return text(out);
    }

    /** Headers redigidos: Authorization/Cookie/etc viram mascara. */
    public static Map<String, String> headers(Map<String, String> raw) {
        Map<String, String> out = new java.util.LinkedHashMap<>();
        if (raw == null) {
            return out;
        }
        for (Map.Entry<String, String> entry : raw.entrySet()) {
            String key = entry.getKey() == null ? "" : entry.getKey();
            String lower = key.toLowerCase(Locale.US);
            if (lower.equals("authorization") || lower.equals("cookie")
                    || lower.equals("set-cookie") || lower.equals("x-api-key")
                    || isSensitiveKey(key)) {
                out.put(key, MASK);
            } else {
                out.put(key, text(entry.getValue() == null ? "" : entry.getValue()));
            }
        }
        return out;
    }

    /** Corta texto no teto, marcando truncamento. */
    public static String cap(String raw, int maxChars) {
        if (raw == null) {
            return "";
        }
        if (raw.length() <= maxChars) {
            return raw;
        }
        return raw.substring(0, Math.max(0, maxChars));
    }
}
