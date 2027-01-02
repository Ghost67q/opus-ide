package com.opus.engine.web;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Layout da WebView (0.8.0), logica pura: "device" (comportamento
 * movel atual, padrao) ou "desktop" (computador: user-agent desktop,
 * viewport largo e overview). Sem Android, no padrao de NetworkLogic.
 */
public final class WebLayoutLogic {

    public static final String DEVICE = "device";
    public static final String DESKTOP = "desktop";
    /** Largura CSS de referencia do layout desktop. */
    public static final int DESKTOP_VIEWPORT_WIDTH = 1280;

    private static final String DESKTOP_UA_FALLBACK =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";
    private static final Pattern CHROME_VERSION =
            Pattern.compile("Chrome/([0-9]+(?:\\.[0-9]+)*)");

    private WebLayoutLogic() {
    }

    /**
     * Normaliza o layout pedido; vazio = device (padrao atual).
     * Aliases aceitos: computer/pc -> desktop, mobile -> device.
     * Valor desconhecido retorna "" (quem chama rejeita).
     */
    public static String normalize(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return DEVICE;
        }
        switch (raw.trim().toLowerCase(Locale.US)) {
            case DESKTOP:
            case "computer":
            case "pc":
                return DESKTOP;
            case DEVICE:
            case "mobile":
                return DEVICE;
            default:
                return "";
        }
    }

    public static boolean isDesktop(String layout) {
        return DESKTOP.equals(layout);
    }

    /** Viewport largo (useWideViewPort) so no desktop. */
    public static boolean useWideViewPort(String layout) {
        return isDesktop(layout);
    }

    /** Overview (loadWithOverviewMode) so no desktop. */
    public static boolean loadWithOverviewMode(String layout) {
        return isDesktop(layout);
    }

    /** Largura CSS alvo: 1280 no desktop, 0 (natural) no device. */
    public static int viewportWidth(String layout) {
        return isDesktop(layout) ? DESKTOP_VIEWPORT_WIDTH : 0;
    }

    /**
     * User-agent desktop derivado do UA padrao do aparelho: mantem a
     * versao do Chrome/WebKit instalada, troca a plataforma Android
     * por X11/Linux x86_64 e remove o marcador Mobile. Sem UA padrao
     * utilizavel, usa um UA desktop fixo.
     */
    public static String desktopUserAgent(String defaultUserAgent) {
        if (defaultUserAgent == null || defaultUserAgent.trim().isEmpty()) {
            return DESKTOP_UA_FALLBACK;
        }
        String ua = defaultUserAgent.trim();
        Matcher chrome = CHROME_VERSION.matcher(ua);
        String version = chrome.find() ? chrome.group(1) : "120.0.0.0";
        return "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 "
                + "(KHTML, like Gecko) Chrome/" + version
                + " Safari/537.36";
    }

    /** UA a aplicar: desktop derivado ou o padrao do aparelho. */
    public static String userAgent(String layout, String defaultUserAgent) {
        return isDesktop(layout)
                ? desktopUserAgent(defaultUserAgent)
                : (defaultUserAgent == null ? "" : defaultUserAgent);
    }
}
