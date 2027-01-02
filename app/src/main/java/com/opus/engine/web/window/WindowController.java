package com.opus.engine.web.window;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.webkit.WebView;
import android.widget.FrameLayout;

import java.util.HashMap;
import java.util.Map;

import com.opus.engine.web.context.Domains;
import com.opus.ui.theme.Theme;

/**
 * Decide em qual janela cada WebView esta: tela cheia, ou minimizado. Minimizado
 * significa WebView pausado dentro de uma janela 1x1 invisivel (continua vivo
 * para inspecao de rede/JS) mais um FloatingBubble com o favicon do site.
 *
 * Toda chamada publica deve ocorrer na thread principal.
 */
public final class WindowController {

    private static final class Entry {
        final String id;
        final WebView webView;
        final WebWindow window;
        String host;
        FrameLayout holder;
        FloatingBubble bubble;
        boolean fullscreen;
        boolean rootAdded;
        boolean holderAdded;
        int bubbleX;
        int bubbleY;

        Entry(String id, WebView webView, WebWindow window, String host) {
            this.id = id;
            this.webView = webView;
            this.window = window;
            this.host = host;
        }
    }

    private final Context context;
    private final WindowManager windowManager;
    private final WindowHost callbacks;
    private final FaviconCache icons = new FaviconCache();
    private final Map<String, Entry> entries = new HashMap<>();
    private final int defaultBubbleX;
    private final int defaultBubbleY;

    public WindowController(Context context, WindowHost callbacks) {
        this.context = context;
        this.windowManager = (WindowManager)
                context.getSystemService(Context.WINDOW_SERVICE);
        this.callbacks = callbacks;
        this.defaultBubbleX = Theme.dp(context, 16);
        this.defaultBubbleY = Theme.dp(context, 200);
    }

    /**
     * Registra um WebView novo. fullscreen=true abre em tela cheia; false
     * deixa o WebView em espera (sem janela visivel, sem botao).
     */
    public WebWindow register(String id, WebView webView, String url,
                              boolean fullscreen) {
        WebWindow window = new WebWindow(context, callbacks, id, url);
        window.attach(webView);
        Entry entry = new Entry(id, webView, window, Domains.hostOf(url));
        entry.bubbleX = defaultBubbleX;
        entry.bubbleY = defaultBubbleY;
        entries.put(id, entry);
        if (fullscreen) {
            showFullscreen(entry);
        } else {
            holdHidden(entry);
        }
        return window;
    }

    /** Volta para tela cheia e some com o botao flutuante. */
    public void restore(String id) {
        Entry entry = entries.get(id);
        if (entry != null) {
            showFullscreen(entry);
        }
    }

    /**
     * Minimiza: se estava em tela cheia, mostra o botao com o favicon.
     * Se estava em espera, continua em espera sem botao.
     */
    public void minimize(String id) {
        Entry entry = entries.get(id);
        if (entry == null) {
            return;
        }
        boolean wasFullscreen = entry.fullscreen;
        holdHidden(entry);
        if (wasFullscreen) {
            showBubble(entry);
        }
    }

    /** Atualiza o host (site atual) quando a pagina comeca a carregar. */
    public void onNavigate(String id, String url) {
        Entry entry = entries.get(id);
        if (entry == null) {
            return;
        }
        entry.window.showUrl(url);
        entry.host = Domains.hostOf(url);
        if (entry.bubble != null && entry.bubble.isShown()) {
            entry.bubble.setIcon(icons.get(entry.host), entry.host);
        }
    }

    /** Favicon recebido do WebView. Serve ao cache e ao botao, se for o site atual. */
    public void onFavicon(String id, String url, Bitmap icon) {
        String host = Domains.hostOf(url);
        icons.put(host, icon);
        Entry entry = entries.get(id);
        if (entry == null || entry.bubble == null || !host.equals(entry.host)) {
            return;
        }
        if (entry.bubble.isShown()) {
            entry.bubble.setIcon(icons.get(host), host);
        }
    }

    /** Remove todas as janelas da instancia. O WebView fica sem pai para ser destruido. */
    public void release(String id) {
        Entry entry = entries.remove(id);
        if (entry == null) {
            return;
        }
        if (entry.bubble != null) {
            entry.bubble.hide();
        }
        if (entry.rootAdded) {
            removeView(entry.window.root());
            entry.rootAdded = false;
        }
        if (entry.holderAdded) {
            removeView(entry.holder);
            entry.holderAdded = false;
        }
        entry.window.detach();
    }

    private void showFullscreen(Entry entry) {
        if (entry.holderAdded) {
            removeView(entry.holder);
            entry.holderAdded = false;
        }
        entry.window.attach(entry.webView);
        if (!entry.rootAdded) {
            windowManager.addView(entry.window.root(),
                    WebWindow.fullscreenParams());
            entry.rootAdded = true;
        }
        hideBubble(entry);
        entry.webView.onResume();
        entry.fullscreen = true;
    }

    private void holdHidden(Entry entry) {
        if (!entry.fullscreen && entry.holderAdded) {
            return;
        }
        if (entry.rootAdded) {
            removeView(entry.window.root());
            entry.rootAdded = false;
        }
        entry.window.detach();
        if (entry.holder == null) {
            entry.holder = new FrameLayout(context);
        }
        entry.holder.addView(entry.webView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
        if (!entry.holderAdded) {
            windowManager.addView(entry.holder, hiddenParams());
            entry.holderAdded = true;
        }
        entry.webView.onPause();
        entry.fullscreen = false;
    }

    private void showBubble(Entry entry) {
        if (entry.bubble == null) {
            final String id = entry.id;
            entry.bubble = new FloatingBubble(context, windowManager,
                    entry.bubbleX, entry.bubbleY,
                    () -> callbacks.onRestore(id));
        }
        entry.bubble.setIcon(icons.get(entry.host), entry.host);
        entry.bubble.show();
    }

    private void hideBubble(Entry entry) {
        if (entry.bubble == null) {
            return;
        }
        entry.bubbleX = entry.bubble.x();
        entry.bubbleY = entry.bubble.y();
        entry.bubble.hide();
    }

    private void removeView(View view) {
        try {
            windowManager.removeView(view);
        } catch (RuntimeException ignored) {
            // Janela ja removida pelo sistema.
        }
    }

    /** Janela 1x1 transparente, nao focavel e nao tocavel: so mantem o WebView vivo. */
    private static WindowManager.LayoutParams hiddenParams() {
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                1, 1,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.START;
        params.alpha = 0f;
        return params;
    }
}
