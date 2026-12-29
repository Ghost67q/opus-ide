package com.opus.ide.screens.project;

import android.annotation.SuppressLint;
import android.graphics.Bitmap;
import android.view.View;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;

import com.opus.ide.core.MainActivity;

import org.json.JSONObject;

import java.io.ByteArrayInputStream;

/**
 * O ÚNICO WebView da aba Plugins, compartilhado por
 * todos os plugins — nunca um por plugin. Sem internet:
 * http/https/ws/wss/file/content são interceptados e
 * negados, sem acesso a arquivo/conteúdo. A ponte é
 * mínima: window.opusUi.postMessage(msg) chama a aba e
 * mensagens do plugin chegam em window.onOpusMessage,
 * se a página definir.
 *
 * Fora da aba o WebView desativa por completo (onPause,
 * timers/JS parados, about:blank) pra não gastar memória
 * nem CPU; o HTML guardado pela aba recarrega na volta.
 */
final class PluginWebViewHost {

    interface Listener {
        String selectedPluginId();
        void sendUiMessage(String pluginId, String message);
    }

    private final MainActivity activity;
    private final Listener listener;
    private WebView pluginWebView;
    private boolean webViewLive;
    private String loadedPluginId;

    PluginWebViewHost(MainActivity activity,
                      Listener listener) {
        this.activity = activity;
        this.listener = listener;
    }

    boolean isLive() {
        return webViewLive && pluginWebView != null;
    }

    /** HTML novo do plugin aberto: força recarregar. */
    void invalidateLoaded() {
        loadedPluginId = null;
    }

    /** Mensagem do plugin pra página aberta. */
    void deliverMessage(String message) {
        if (!isLive()) return;
        pluginWebView.evaluateJavascript(
                "window.onOpusMessage&&"
                        + "window.onOpusMessage("
                        + JSONObject.quote(message)
                        + ");", null);
    }

    @SuppressLint("SetJavaScriptEnabled")
    private WebView ensureWebView() {
        if (pluginWebView != null) return pluginWebView;
        WebView webView = new WebView(activity);
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(false);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setAllowFileAccessFromFileURLs(false);
        settings.setAllowUniversalAccessFromFileURLs(false);
        settings.setMixedContentMode(
                WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setSupportMultipleWindows(false);
        settings.setJavaScriptCanOpenWindowsAutomatically(
                false);
        webView.addJavascriptInterface(new UiBridge(),
                "opusUi");
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(
                    WebView view, WebResourceRequest request) {
                String scheme = request.getUrl() == null
                        ? "" : request.getUrl().getScheme();
                if ("http".equals(scheme)
                        || "https".equals(scheme)
                        || "ws".equals(scheme)
                        || "wss".equals(scheme)
                        || "file".equals(scheme)
                        || "content".equals(scheme)) {
                    // Sem internet na UI do plugin.
                    return new WebResourceResponse(
                            "text/plain", "UTF-8",
                            new ByteArrayInputStream(
                                    new byte[0]));
                }
                return null;
            }

            @Override
            public boolean shouldOverrideUrlLoading(
                    WebView view, WebResourceRequest request) {
                String url = request.getUrl() == null
                        ? "" : request.getUrl().toString();
                // Navegação pra fora nunca; about:blank é
                // a nossa própria desativação.
                return !"about:blank".equals(url);
            }

            @Override
            public void onPageStarted(WebView view,
                                      String url,
                                      Bitmap favicon) {}
        });
        pluginWebView = webView;
        return webView;
    }

    /** Ponte mínima da página: só postMessage. */
    public final class UiBridge {
        @JavascriptInterface
        public void postMessage(final String message) {
            final String pluginId =
                    listener.selectedPluginId();
            if (pluginId == null || message == null) return;
            activity.postUi(new Runnable() {
                @Override public void run() {
                    listener.sendUiMessage(pluginId,
                            message);
                }
            });
        }
    }

    void show(FrameLayout box, String pluginId,
              String html) {
        WebView webView = ensureWebView();
        if (webView.getParent() != box) {
            if (webView.getParent() != null) {
                ((android.view.ViewGroup)
                        webView.getParent())
                        .removeView(webView);
            }
            box.addView(webView,
                    new FrameLayout.LayoutParams(
                            FrameLayout.LayoutParams
                                    .MATCH_PARENT,
                            FrameLayout.LayoutParams
                                    .MATCH_PARENT));
        }
        webView.setVisibility(View.VISIBLE);
        webView.onResume();
        webView.resumeTimers();
        webViewLive = true;
        if (!pluginId.equals(loadedPluginId)) {
            loadedPluginId = pluginId;
            webView.loadDataWithBaseURL("about:blank",
                    html, "text/html", "UTF-8", null);
        }
    }

    /**
     * WebView totalmente inativo fora da aba: pausa,
     * para timers/JS e limpa a página. O HTML fica
     * guardado na aba pra recarregar na volta, sem pedir
     * de novo ao plugin.
     */
    void deactivate() {
        loadedPluginId = null;
        if (pluginWebView == null || !webViewLive) {
            if (pluginWebView != null) {
                pluginWebView.setVisibility(View.GONE);
            }
            return;
        }
        webViewLive = false;
        try {
            pluginWebView.loadUrl("about:blank");
            pluginWebView.stopLoading();
            pluginWebView.onPause();
            pluginWebView.pauseTimers();
            pluginWebView.clearHistory();
        } catch (Throwable ignored) {}
        pluginWebView.setVisibility(View.GONE);
    }

}
