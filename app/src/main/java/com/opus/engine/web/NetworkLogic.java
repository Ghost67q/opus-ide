package com.opus.engine.web;

import java.util.Locale;

import com.opus.engine.web.context.Domains;

/**
 * Classificacao de rede (0.7.0; categoria sse em 0.8.0), logica pura:
 * categoria por extensao/content-type/destino e casamento de filtros.
 */
public final class NetworkLogic {

    private NetworkLogic() {
    }

    public static String category(String url, String acceptHeader,
                                  boolean mainFrame, String initiatorType) {
        if (initiatorType != null && !initiatorType.isEmpty()) {
            switch (initiatorType.toLowerCase(Locale.US)) {
                case "eventsource":
                case "sse":
                    return "sse";
                case "fetch":
                    return "fetch";
                case "xmlhttprequest":
                    return "xhr";
                case "script":
                    return "script";
                case "link":
                case "css":
                    return "stylesheet";
                case "img":
                case "image":
                    return "image";
                case "font":
                    return "font";
                case "video":
                case "audio":
                case "media":
                    return "media";
                case "navigation":
                case "document":
                case "iframe":
                    return "document";
                default:
                    break;
            }
        }
        if (SseLogic.acceptsEventStream(acceptHeader)) {
            return "sse";
        }
        if (mainFrame) {
            return "document";
        }
        String path = pathOf(url).toLowerCase(Locale.US);
        if (endsWithAny(path, ".js", ".mjs")) {
            return "script";
        }
        if (path.endsWith(".css")) {
            return "stylesheet";
        }
        if (endsWithAny(path, ".png", ".jpg", ".jpeg", ".gif", ".webp",
                ".svg", ".ico", ".avif", ".bmp")) {
            return "image";
        }
        if (endsWithAny(path, ".woff", ".woff2", ".ttf", ".otf", ".eot")) {
            return "font";
        }
        if (endsWithAny(path, ".mp4", ".webm", ".mp3", ".wav", ".ogg",
                ".m4a", ".m3u8", ".ts")) {
            return "media";
        }
        if (endsWithAny(path, ".html", ".htm", ".xhtml") || path.endsWith("/")) {
            return "document";
        }
        if (acceptHeader != null) {
            String accept = acceptHeader.toLowerCase(Locale.US);
            if (SseLogic.isEventStream(accept)) {
                return "sse";
            }
            if (accept.contains("text/html")) {
                return "document";
            }
            if (accept.contains("application/json")) {
                return "fetch";
            }
            if (accept.contains("image/")) {
                return "image";
            }
            if (accept.contains("font")) {
                return "font";
            }
        }
        return "other";
    }

    public static String pathOf(String url) {
        if (url == null) {
            return "";
        }
        String rest = url;
        int scheme = rest.indexOf("://");
        if (scheme >= 0) {
            int slash = rest.indexOf('/', scheme + 3);
            rest = slash >= 0 ? rest.substring(slash) : "/";
        }
        int q = rest.indexOf('?');
        if (q >= 0) {
            rest = rest.substring(0, q);
        }
        int hash = rest.indexOf('#');
        if (hash >= 0) {
            rest = rest.substring(0, hash);
        }
        return rest;
    }

    /** Filtro de status: "200", "2xx", "4xx", "error" (>=400 ou -1). */
    public static boolean statusMatches(String filter, int status) {
        if (filter == null || filter.isEmpty()) {
            return true;
        }
        String value = filter.trim().toLowerCase(Locale.US);
        if (value.equals("error")) {
            return status >= 400 || status < 0;
        }
        if (value.length() == 3 && value.endsWith("xx")) {
            int hundreds = value.charAt(0) - '0';
            return status / 100 == hundreds;
        }
        try {
            return status == Integer.parseInt(value);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("status invalido: " + filter);
        }
    }

    public static boolean domainMatches(String filter, String urlOrDomain) {
        if (filter == null || filter.isEmpty()) {
            return true;
        }
        String host = urlOrDomain != null && urlOrDomain.contains("://")
                ? Domains.hostOf(urlOrDomain)
                : Domains.normalize(urlOrDomain);
        return Domains.matches(filter, host);
    }

    private static boolean endsWithAny(String value, String... suffixes) {
        for (String suffix : suffixes) {
            if (value.endsWith(suffix)) {
                return true;
            }
        }
        return false;
    }
}
