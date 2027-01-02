package com.opus.engine.web.window;

import android.content.Context;
import android.graphics.PixelFormat;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.WindowManager;
import android.webkit.WebView;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import com.opus.ui.core.I18n;
import com.opus.ui.theme.Theme;

/**
 * Janela WebView em tela cheia. Barra superior: chip com a URL (largura e
 * linhas limitadas, com reticencias) e, ao lado, uma area com rolagem
 * horizontal onde ficam os chips de acao (Recarregar, Minimizar, Fechar).
 * Esta classe so monta e troca views; quem decide quando mostrar e o
 * WindowController.
 */
public final class WebWindow {

    /** Maximo de caracteres exibidos da URL; o resto vira reticencias. */
    public static final int MAX_URL_CHARS = 120;

    /** Fracao da largura da tela que o chip de URL pode ocupar. */
    private static final float URL_WIDTH_FRACTION = 0.42f;

    private final String instanceId;
    private final FrameLayout root;
    private final LinearLayout column;
    private final LinearLayout bar;
    private final TextView title;
    private final ProgressBar progress;
    private final HorizontalScrollView actionsScroll;
    private WebView webView;

    public WebWindow(Context context, WindowHost callbacks,
                     String instanceId, String url) {
        this.instanceId = instanceId;

        root = new FrameLayout(context);
        root.setFitsSystemWindows(true);

        column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setBackgroundColor(Theme.BG);

        bar = new LinearLayout(context);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(Theme.SURFACE);
        int pad = Theme.dp(context, 8);
        bar.setPadding(pad, pad, pad, pad);

        DisplayMetrics metrics = context.getResources().getDisplayMetrics();
        int urlMaxWidth = (int) (metrics.widthPixels * URL_WIDTH_FRACTION);
        title = BrowserChips.info(context, shorten(url), urlMaxWidth);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        titleParams.setMarginEnd(Theme.dp(context, 8));
        bar.addView(title, titleParams);

        LinearLayout actions = new LinearLayout(context);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER_VERTICAL);
        actions.addView(BrowserChips.action(context, I18n.t("s_browser_reload"),
                v -> callbacks.onReload(instanceId)), chipParams(context));
        actions.addView(BrowserChips.action(context, I18n.t("s_browser_minimize"),
                v -> callbacks.onMinimize(instanceId)), chipParams(context));
        actions.addView(BrowserChips.action(context, I18n.t("s_browser_close"),
                v -> callbacks.onClose(instanceId)), chipParams(context));

        actionsScroll = new HorizontalScrollView(context);
        actionsScroll.setHorizontalScrollBarEnabled(false);
        actionsScroll.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        actionsScroll.addView(actions);
        bar.addView(actionsScroll, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        column.addView(bar, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        progress = new ProgressBar(context, null,
                android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        column.addView(progress, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                Theme.dp(context, 3)));

        root.addView(column, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
    }

    private static LinearLayout.LayoutParams chipParams(Context context) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        params.setMarginStart(Theme.dp(context, 4));
        params.setMarginEnd(Theme.dp(context, 4));
        return params;
    }

    /** Corta a URL em MAX_URL_CHARS caracteres, com reticencias. */
    static String shorten(String url) {
        String value = url == null ? "" : url.trim();
        if (value.length() <= MAX_URL_CHARS) {
            return value;
        }
        return value.substring(0, MAX_URL_CHARS - 1) + "\u2026";
    }

    /** Parametros da janela em tela cheia (overlay, sem foco de teclado). */
    public static WindowManager.LayoutParams fullscreenParams() {
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.START;
        params.softInputMode =
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE;
        return params;
    }

    public String instanceId() {
        return instanceId;
    }

    public FrameLayout root() {
        return root;
    }

    public LinearLayout bar() {
        return bar;
    }

    public TextView title() {
        return title;
    }

    public ProgressBar progress() {
        return progress;
    }

    public HorizontalScrollView actionsScroll() {
        return actionsScroll;
    }

    public void showUrl(String url) {
        title.setText(shorten(url));
    }

    /** Coloca o WebView na coluna, tirando-o do lugar onde estiver. */
    public void attach(WebView view) {
        webView = view;
        removeFromParent(view);
        column.addView(view, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
    }

    /** Tira o WebView da coluna. Ele continua vivo para ser realocado. */
    public void detach() {
        if (webView != null) {
            removeFromParent(webView);
        }
    }

    static void removeFromParent(View view) {
        ViewParent parent = view.getParent();
        if (parent instanceof ViewGroup) {
            ((ViewGroup) parent).removeView(view);
        }
    }
}
