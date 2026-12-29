package com.opus.ide.screens.project;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.view.View;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.opus.ide.core.MainActivity;
import com.opus.ui.core.I18n;
import com.opus.ui.core.UiButtons;
import com.opus.ui.core.UiLayout;
import com.opus.ui.core.UiStyle;
import com.opus.ui.core.UiText;
import com.opus.ui.theme.Theme;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.util.Locale;

/**
 * Peças do visualizador interno: imagem com zoom, SVG e
 * texto somente leitura, tudo no tema da IDE e em tela
 * cheia sobre o explorador (que fica vivo embaixo, com
 * caminho, expansão e rolagem intactos ao voltar).
 */
public final class FileViewer {

    /** Maior lado/pixels do bitmap decodificado. */
    private static final int MAX_IMAGE_SIDE = 2048;
    private static final long MAX_IMAGE_PIXELS = 4L * 1024 * 1024;

    private FileViewer() {}

    /** Raiz em tela cheia: fundo do tema, respiro padrão. */
    public static LinearLayout root(MainActivity activity) {
        LinearLayout root = UiLayout.column(activity);
        UiLayout.padding(activity, root, 18, 18, 18, 18);
        UiStyle.tagSolidBackground(root, Theme.ROLE_BG);
        return root;
    }

    /**
     * Cabeçalho: voltar, título/caminho e fechar (quando
     * fechar é diferente de voltar, ex.: sair do zip).
     */
    public static View header(MainActivity activity, String title,
                              String subtitle,
                              final Runnable onBack,
                              final Runnable onClose) {
        LinearLayout column = UiLayout.column(activity);
        LinearLayout row = UiLayout.row(activity);
        row.addView(UiButtons.compactIconButton(activity,
                "arrow-left", I18n.t("s_viewer_back"),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        if (onBack != null) onBack.run();
                    }
                }), UiLayout.lp(LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT));
        TextView titleView = UiText.heading(activity, title);
        titleView.setSingleLine(true);
        titleView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams titleParams = UiLayout.weight(1);
        UiLayout.withMargins(activity, titleParams, 8, 0, 8, 0);
        row.addView(titleView, titleParams);
        if (onClose != null) {
            row.addView(UiButtons.compactIconButton(activity,
                    "x", I18n.t("s_viewer_close"),
                    new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            onClose.run();
                        }
                    }), UiLayout.lp(
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT));
        }
        column.addView(row, UiLayout.matchWrap());
        if (subtitle != null && !subtitle.isEmpty()) {
            TextView sub = UiText.caption(activity, subtitle);
            sub.setSingleLine(true);
            sub.setEllipsize(
                    android.text.TextUtils.TruncateAt.START);
            LinearLayout.LayoutParams subParams = UiLayout.matchWrap();
            UiLayout.withMargins(activity, subParams, 40, 2, 0, 0);
            column.addView(sub, subParams);
        }
        column.addView(UiLayout.spacer(activity, 12));
        return column;
    }

    /** Imagem raster com pinça; bitmap já amostrado. */
    public static View imageBody(MainActivity activity,
                                 Bitmap bitmap) {
        ZoomImageView view = new ZoomImageView(activity);
        view.setBitmap(bitmap);
        UiStyle.tagBackground(view, Theme.ROLE_SURFACE, 12,
                Theme.ROLE_SURFACE);
        return view;
    }

    /**
     * SVG em WebView sem JavaScript, sem arquivo e sem
     * rede: referência externa dentro do SVG não carrega.
     * Zoom por pinça é o do próprio WebView.
     */
    public static View svgBody(MainActivity activity, String svg) {
        final WebView web = new WebView(activity);
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(false);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setSupportZoom(true);
        settings.setBuiltInZoomControls(true);
        settings.setDisplayZoomControls(false);
        settings.setLoadWithOverviewMode(true);
        settings.setUseWideViewPort(true);
        web.setWebViewClient(new WebViewClient() {
            @Override public WebResourceResponse shouldInterceptRequest(
                    WebView view, WebResourceRequest request) {
                String scheme = request.getUrl().getScheme();
                if ("http".equals(scheme) || "https".equals(scheme)
                        || "file".equals(scheme)
                        || "content".equals(scheme)) {
                    return new WebResourceResponse(
                            "text/plain", "UTF-8",
                            new ByteArrayInputStream(new byte[0]));
                }
                return null;
            }
        });
        web.setBackgroundColor(Theme.SURFACE);
        String bg = String.format(Locale.US, "#%06X",
                Theme.SURFACE & 0xFFFFFF);
        String html = "<!DOCTYPE html><html><head>"
                + "<meta name=\"viewport\" content=\"width=device-width,"
                + "initial-scale=1\">"
                + "<style>html,body{margin:0;padding:0;height:100%;"
                + "background:" + bg + "}"
                + "body{display:flex;align-items:center;"
                + "justify-content:center}"
                + "svg{max-width:100vw;max-height:100vh;"
                + "width:auto;height:auto}</style></head><body>"
                + svg + "</body></html>";
        web.loadDataWithBaseURL(null, html, "text/html",
                "UTF-8", null);
        web.addOnAttachStateChangeListener(
                new View.OnAttachStateChangeListener() {
                    @Override public void onViewAttachedToWindow(
                            View v) {}
                    @Override public void onViewDetachedFromWindow(
                            View v) {
                        web.stopLoading();
                        web.destroy();
                    }
                });
        return web;
    }

    /** SVG completo o bastante para renderizar. */
    public static boolean isCompleteSvg(String svg) {
        if (svg == null) return false;
        String lower = svg.toLowerCase(Locale.US);
        int open = lower.indexOf("<svg");
        if (open < 0) return false;
        int closeTag = lower.indexOf("</svg>", open);
        if (closeTag >= 0) return true;
        int tagEnd = lower.indexOf('>', open);
        return tagEnd > open && lower.charAt(tagEnd - 1) == '/';
    }

    /** Texto somente leitura, selecionável para copiar. */
    public static View textBody(MainActivity activity, String text) {
        TextView view = UiText.mono(activity, text, 13, Theme.TEXT);
        view.setTextIsSelectable(true);
        UiLayout.padding(activity, view, 12, 12, 12, 12);
        ScrollView scroll = UiLayout.scroll(activity, view);
        UiStyle.tagBackground(scroll, Theme.ROLE_CODE_BG, 12,
                Theme.ROLE_CODE_BG);
        return scroll;
    }

    /** Decodifica arquivo amostrando para não estourar RAM. */
    public static Bitmap decodeSampled(File file) {
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                return null;
            }
            BitmapFactory.Options options =
                    new BitmapFactory.Options();
            options.inSampleSize = sampleFor(
                    bounds.outWidth, bounds.outHeight);
            return BitmapFactory.decodeFile(
                    file.getAbsolutePath(), options);
        } catch (Throwable t) {
            return null;
        }
    }

    /** Decodifica bytes (entrada de zip) amostrando igual. */
    public static Bitmap decodeSampled(byte[] bytes) {
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(bytes, 0, bytes.length,
                    bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                return null;
            }
            BitmapFactory.Options options =
                    new BitmapFactory.Options();
            options.inSampleSize = sampleFor(
                    bounds.outWidth, bounds.outHeight);
            return BitmapFactory.decodeByteArray(bytes, 0,
                    bytes.length, options);
        } catch (Throwable t) {
            return null;
        }
    }

    private static int sampleFor(int width, int height) {
        int sample = 1;
        while (width / sample > MAX_IMAGE_SIDE
                || height / sample > MAX_IMAGE_SIDE
                || (long) (width / sample) * (height / sample)
                        > MAX_IMAGE_PIXELS) {
            sample *= 2;
        }
        return sample;
    }
}
