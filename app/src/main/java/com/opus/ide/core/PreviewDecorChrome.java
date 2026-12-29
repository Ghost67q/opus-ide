package com.opus.ide.core;

import android.content.res.Resources;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.TextView;

/**
 * Chrome da janela do guest no preview: a faixa de
 * titulo/action bar do decor do framework nao faz parte
 * do app em preview (quem mostra nome/diagnostico/fechar
 * e a pill compacta do host). Guest com tema NoActionBar
 * (ex.: Theme.OpusApp do template) ainda assim montava
 * decor com action bar e titulo = pacote (attach sem
 * label resolvido cai no packageName), uma faixa preta
 * gigante no topo em paisagem (action bar ~56dp + barra
 * de status do host, ~20% da altura). O host esconde
 * esse chrome ao anexar o decor, nos dois caminhos
 * (isolado e embutido/tela cheia), e o conteudo do guest
 * (android.R.id.content, com weight no layout do decor)
 * ocupa a area toda.
 *
 * Nunca entra no conteudo do guest: Toolbar/action bar
 * que o proprio app infla dentro do content (AppCompat/
 * Material) fica intacta. So sai o chrome que o
 * PhoneWindow do guest gerou fora do content
 * (action_bar_container ou o titulo de screen_title).
 */
public final class PreviewDecorChrome {

    private PreviewDecorChrome() {}

    /**
     * Esconde a faixa de titulo/action bar do decor do
     * guest. Devolve a descricao do que saiu (com o
     * titulo que estava na faixa, pra log provar a
     * identidade dela) ou null se nao havia chrome
     * visivel (decor simples ou ja escondido).
     */
    public static String stripTitleChrome(View decor) {
        if (decor == null) return null;
        try {
            Resources res = decor.getResources();
            int containerId = res.getIdentifier(
                    "action_bar_container", "id", "android");
            int titleId = res.getIdentifier(
                    "title", "id", "android");
            View chrome = findChrome(decor, containerId,
                    titleId, 0);
            if (chrome == null
                    || chrome.getVisibility() == View.GONE) {
                return null;
            }
            String title = titleTextOf(chrome, res);
            chrome.setVisibility(View.GONE);
            if (chrome.getParent() instanceof ViewGroup) {
                ((ViewGroup) chrome.getParent())
                        .requestLayout();
            }
            String name = chrome.getId() == containerId
                    ? "action_bar_container" : "title";
            return name + (title == null || title.isEmpty()
                    ? "" : " (titulo \"" + title + "\")");
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** Busca fora do content do guest, so na estrutura
     *  que o PhoneWindow gera (decor > decor_content_
     *  parent > chrome + content). */
    private static View findChrome(View view,
            int containerId, int titleId, int depth) {
        if (view == null || depth > 4
                || view.getId() == android.R.id.content) {
            return null;
        }
        if (depth > 0 && containerId != 0
                && view.getId() == containerId) {
            return view;
        }
        if (depth > 0 && titleId != 0
                && view.getId() == titleId
                && view instanceof TextView
                && hasContentSibling(view)) {
            return view;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = findChrome(group.getChildAt(i),
                        containerId, titleId, depth + 1);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static boolean hasContentSibling(View view) {
        if (!(view.getParent() instanceof ViewGroup)) {
            return false;
        }
        ViewGroup parent = (ViewGroup) view.getParent();
        for (int i = 0; i < parent.getChildCount(); i++) {
            if (parent.getChildAt(i).getId()
                    == android.R.id.content) {
                return true;
            }
        }
        return false;
    }

    private static String titleTextOf(View chrome,
            Resources res) {
        if (chrome instanceof TextView) {
            CharSequence text = ((TextView) chrome).getText();
            return text == null ? null : text.toString();
        }
        int actionTitleId = res.getIdentifier(
                "action_bar_title", "id", "android");
        if (actionTitleId != 0) {
            View title = chrome.findViewById(actionTitleId);
            if (title instanceof TextView) {
                CharSequence text =
                        ((TextView) title).getText();
                return text == null ? null : text.toString();
            }
        }
        return null;
    }

    /**
     * Janela do host do preview externo em tela cheia de
     * verdade, retrato e paisagem: sem barra de status/
     * navegacao ocupando area (o guest pede immersive no
     * decor dele, mas aquele decor nao e janela real e o
     * pedido nao alcanca o sistema; quem esconde e o
     * host). Barras voltam transientes no swipe. Cutout
     * nas bordas curtas pra paisagem nao ganhar faixa
     * preta lateral do recorte.
     */
    public static void applyFullscreen(Window window) {
        if (window == null) return;
        try {
            if (android.os.Build.VERSION.SDK_INT >= 28) {
                android.view.WindowManager.LayoutParams
                        attrs = window.getAttributes();
                attrs.layoutInDisplayCutoutMode =
                        android.view.WindowManager
                                .LayoutParams
                                .LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
                window.setAttributes(attrs);
            }
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                window.setDecorFitsSystemWindows(false);
                android.view.WindowInsetsController
                        controller =
                        window.getInsetsController();
                if (controller != null) {
                    controller.setSystemBarsBehavior(
                            android.view
                                    .WindowInsetsController
                                    .BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                    controller.hide(android.view.WindowInsets
                            .Type.systemBars());
                }
            } else {
                window.addFlags(android.view.WindowManager
                        .LayoutParams.FLAG_FULLSCREEN);
                window.getDecorView().setSystemUiVisibility(
                        View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                                | View.SYSTEM_UI_FLAG_FULLSCREEN
                                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
            }
        } catch (Throwable ignored) {}
    }
}
