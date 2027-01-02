package com.opus.engine.web.context;

import java.net.URI;
import java.util.Locale;

/** Dominios/origens (0.7.0): normalizacao e casamento estrito. Puro. */
public final class Domains {

    private Domains() {
    }

    /** Host normalizado de uma URL, "" se nao der para extrair. */
    public static String hostOf(String url) {
        if (url == null || url.trim().isEmpty()) {
            return "";
        }
        try {
            URI uri = new URI(url.trim());
            String host = uri.getHost();
            if (host != null) {
                return normalize(host);
            }
        } catch (Exception ignored) {
            // Cai para a extracao manual abaixo.
        }
        String rest = url.trim();
        int scheme = rest.indexOf("://");
        if (scheme >= 0) {
            rest = rest.substring(scheme + 3);
        }
        int end = rest.length();
        for (char c : new char[]{'/', '?', '#', ':'}) {
            int i = rest.indexOf(c);
            if (i >= 0 && i < end) {
                end = i;
            }
        }
        String host = rest.substring(0, end);
        int at = host.lastIndexOf('@');
        if (at >= 0) {
            host = host.substring(at + 1);
        }
        return normalize(host);
    }

    /** Dominio digitado pelo chamador: aceita URL ou host puro. */
    public static String normalizeDomainInput(String input) {
        if (input == null) {
            return "";
        }
        String value = input.trim();
        if (value.contains("://") || value.contains("/")) {
            return hostOf(value);
        }
        return normalize(value);
    }

    public static String normalize(String host) {
        if (host == null) {
            return "";
        }
        String out = host.trim().toLowerCase(Locale.US);
        while (out.startsWith(".")) {
            out = out.substring(1);
        }
        while (out.endsWith(".")) {
            out = out.substring(0, out.length() - 1);
        }
        return out;
    }

    public static boolean isValidDomain(String domain) {
        if (domain == null || domain.isEmpty() || domain.length() > 253) {
            return false;
        }
        if (domain.equals("localhost")) {
            return true;
        }
        return domain.matches("[a-z0-9]([a-z0-9-]*[a-z0-9])?"
                + "(\\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)+");
    }

    /**
     * Casamento de dominio autorizado: exato ou subdominio do padrao.
     * Padrao "*.exemplo.com" casa subdominios (nao o apex); "*"
     * casa qualquer host nao vazio. Sem padrao = sem restricao aqui;
     * quem chama decide.
     */
    public static boolean matches(String pattern, String host) {
        String p = normalize(pattern == null ? "" : pattern.trim());
        String h = normalize(host);
        if (p.isEmpty() || h.isEmpty()) {
            return false;
        }
        if (p.equals("*")) {
            return true;
        }
        if (p.startsWith("*.")) {
            String suffix = p.substring(2);
            return h.endsWith("." + suffix);
        }
        return h.equals(p) || h.endsWith("." + p);
    }

    public static boolean matchesAny(Iterable<String> patterns, String host) {
        if (patterns == null) {
            return false;
        }
        for (String pattern : patterns) {
            if (matches(pattern, host)) {
                return true;
            }
        }
        return false;
    }

    /** Origem scheme://host[:porta] de uma URL, "" se invalida. */
    public static String originOf(String url) {
        if (url == null) {
            return "";
        }
        try {
            URI uri = new URI(url.trim());
            if (uri.getScheme() == null || uri.getHost() == null) {
                return "";
            }
            StringBuilder sb = new StringBuilder();
            sb.append(uri.getScheme().toLowerCase(Locale.US)).append("://")
                    .append(normalize(uri.getHost()));
            if (uri.getPort() > 0) {
                sb.append(':').append(uri.getPort());
            }
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    /** URL http/https valida para abrir no WebView. */
    public static boolean isWebUrl(String url) {
        if (url == null) {
            return false;
        }
        String value = url.trim();
        String lower = value.toLowerCase(Locale.US);
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
            return false;
        }
        return !hostOf(value).isEmpty();
    }
}
