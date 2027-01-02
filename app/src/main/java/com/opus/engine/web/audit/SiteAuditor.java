package com.opus.engine.web.audit;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.net.URI;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

import com.opus.engine.web.context.Domains;

/**
 * Auditoria passiva de uma pagina a partir das requisicoes ja capturadas pelo
 * WebView: dominios de terceiros, rastreadores conhecidos, trafego sem HTTPS
 * e nomes de parametros sensiveis na URL.
 *
 * Nunca devolve valores de parametros, so os nomes. Nao faz requisicoes novas:
 * a analise usa apenas o que a pagina ja enviou.
 */
public final class SiteAuditor {

    /** Fragmentos de dominios conhecidos de analytics, anuncios e rastreamento. */
    private static final String[] TRACKER_HINTS = {
            "google-analytics.com", "googletagmanager.com", "doubleclick.net",
            "facebook.net", "connect.facebook", "hotjar.com", "segment.io",
            "segment.com", "mixpanel.com", "criteo.com", "taboola.com",
            "outbrain.com", "clarity.ms", "analytics.tiktok.com",
            "scorecardresearch.com", "amplitude.com", "newrelic.com"};

    /** Nomes de parametro que costumam carregar credencial ou identidade. */
    private static final List<String> SENSITIVE_KEYS = Arrays.asList(
            "token", "access_token", "auth", "authorization", "password",
            "passwd", "pwd", "secret", "session", "sessionid", "sid",
            "email", "e-mail", "cpf", "apikey", "api_key", "key");

    private static final int MANY_THIRD_PARTIES = 10;

    private SiteAuditor() {
    }

    /**
     * Monta o relatorio. records vem de WebEngine.network(id): cada registro
     * tem "url" (ja redigida pelo motor).
     */
    public static JSONObject report(String pageUrl, List<JSONObject> records)
            throws JSONException {
        String firstParty = Domains.hostOf(pageUrl);
        boolean pageHttps = startsWithIgnoreCase(pageUrl, "https://");

        int total = 0;
        int firstPartyCount = 0;
        int insecure = 0;
        Map<String, Integer> thirdParty = new TreeMap<>();
        Map<String, Boolean> thirdPartyHttps = new TreeMap<>();
        Map<String, TreeSet<String>> sensitive = new TreeMap<>();
        TreeSet<String> trackers = new TreeSet<>();

        for (JSONObject record : records) {
            String url = record.optString("url", "");
            if (url.isEmpty()) {
                continue;
            }
            total++;
            String host = Domains.hostOf(url);
            boolean https = startsWithIgnoreCase(url, "https://");
            if (!https) {
                insecure++;
            }
            if (!host.isEmpty() && Domains.matches(firstParty, host)) {
                firstPartyCount++;
            } else if (!host.isEmpty()) {
                thirdParty.merge(host, 1, Integer::sum);
                thirdPartyHttps.merge(host, https, Boolean::logicalAnd);
                if (isTracker(host)) {
                    trackers.add(host);
                }
            }
            TreeSet<String> keys = sensitiveKeys(url);
            if (!keys.isEmpty()) {
                sensitive.computeIfAbsent(host.isEmpty() ? "?" : host,
                        k -> new TreeSet<>()).addAll(keys);
            }
        }

        JSONObject out = new JSONObject();
        JSONObject page = new JSONObject();
        page.put("url", pageUrl == null ? "" : com.opus.engine.web.context.Redactor.url(pageUrl));
        page.put("host", firstParty);
        page.put("https", pageHttps);
        out.put("page", page);
        out.put("requests", total);
        out.put("firstPartyRequests", firstPartyCount);
        out.put("insecureRequests", insecure);
        out.put("thirdPartyDomains", thirdPartyArray(thirdParty, thirdPartyHttps,
                trackers));
        out.put("sensitiveParams", sensitiveArray(sensitive));
        out.put("findings", findings(pageHttps, insecure, sensitive, trackers,
                thirdParty.size()));
        return out;
    }

    /** Nomes dos parametros de query que batem com SENSITIVE_KEYS (sem valores). */
    static TreeSet<String> sensitiveKeys(String url) {
        TreeSet<String> found = new TreeSet<>();
        try {
            String query = new URI(url).getRawQuery();
            if (query == null || query.isEmpty()) {
                return found;
            }
            for (String pair : query.split("&")) {
                int eq = pair.indexOf('=');
                String name = (eq < 0 ? pair : pair.substring(0, eq))
                        .trim().toLowerCase(Locale.ROOT);
                if (SENSITIVE_KEYS.contains(name)) {
                    found.add(name);
                }
            }
        } catch (Exception ignored) {
            // URL malformada: nada a extrair.
        }
        return found;
    }

    static boolean isTracker(String host) {
        for (String hint : TRACKER_HINTS) {
            if (host.contains(hint)) {
                return true;
            }
        }
        return false;
    }

    private static JSONArray thirdPartyArray(Map<String, Integer> counts,
                                             Map<String, Boolean> https,
                                             TreeSet<String> trackers)
            throws JSONException {
        List<Map.Entry<String, Integer>> sorted = new ArrayList<>(counts.entrySet());
        sorted.sort(Comparator.comparing((Map.Entry<String, Integer> e) -> e.getValue())
                .reversed().thenComparing(Map.Entry::getKey));
        JSONArray array = new JSONArray();
        for (Map.Entry<String, Integer> entry : sorted) {
            JSONObject item = new JSONObject();
            item.put("domain", entry.getKey());
            item.put("requests", entry.getValue());
            item.put("https", https.get(entry.getKey()));
            item.put("tracker", trackers.contains(entry.getKey()));
            array.put(item);
        }
        return array;
    }

    private static JSONArray sensitiveArray(Map<String, TreeSet<String>> sensitive)
            throws JSONException {
        JSONArray array = new JSONArray();
        for (Map.Entry<String, TreeSet<String>> entry : sensitive.entrySet()) {
            JSONObject item = new JSONObject();
            item.put("domain", entry.getKey());
            item.put("paramNames", new JSONArray(entry.getValue()));
            array.put(item);
        }
        return array;
    }

    private static JSONArray findings(boolean pageHttps, int insecure,
                                      Map<String, TreeSet<String>> sensitive,
                                      TreeSet<String> trackers, int thirdPartyCount)
            throws JSONException {
        JSONArray list = new JSONArray();
        if (insecure > 0) {
            String mixed = pageHttps ? " (conteudo misto numa pagina HTTPS)" : "";
            list.put(finding("high", insecure
                    + " requisicoes sem HTTPS" + mixed));
        }
        if (!sensitive.isEmpty()) {
            list.put(finding("high", "parametros sensiveis na URL em "
                    + sensitive.size() + " dominio(s): so nomes registrados"));
        }
        if (!trackers.isEmpty()) {
            list.put(finding("medium", trackers.size()
                    + " dominio(s) de rastreamento/analytics: "
                    + String.join(", ", trackers)));
        }
        if (thirdPartyCount > MANY_THIRD_PARTIES) {
            list.put(finding("info", thirdPartyCount
                    + " dominios de terceiros contatados"));
        }
        if (list.length() == 0) {
            list.put(finding("info", "nenhum achado nas requisicoes capturadas"));
        }
        return list;
    }

    private static JSONObject finding(String severity, String message)
            throws JSONException {
        JSONObject item = new JSONObject();
        item.put("severity", severity);
        item.put("message", message);
        return item;
    }

    private static boolean startsWithIgnoreCase(String value, String prefix) {
        return value != null && value.regionMatches(true, 0, prefix, 0, prefix.length());
    }
}
