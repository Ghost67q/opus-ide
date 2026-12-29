package com.opus.ide.screens.project;

import android.content.Context;
import android.graphics.Outline;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.ScrollView;
import com.opus.ui.core.Ui;
import com.opus.ui.core.UiStyle;
import com.opus.ui.theme.DesignTokens;
import com.opus.ui.theme.Theme;

    /**
     * Scroll do card com teto de largura e altura: o
     * painel fica contido na tela e o conteudo excedente
     * rola dentro, em retrato e paisagem.
     *
     * A moldura e fixa e arredondada: quem pinta o fundo
     * e recorta e este holder (raio 20, clipToOutline),
     * o conteudo rola dentro dela. Antes o fundo era do
     * card rolavel: ao rolar, as extremidades sumiam
     * cortadas retas na borda do viewport.
     */
    final class PreviewFloatingScrollView
            extends ScrollView {
        int maxWidthPx;
        int maxHeightPx;

        PreviewFloatingScrollView(final Context ctx) {
            super(ctx);
            setVerticalScrollBarEnabled(false);
            setVerticalFadingEdgeEnabled(false);
            setOverScrollMode(OVER_SCROLL_NEVER);
            setClipToPadding(true);
            setClipChildren(true);
            Ui.Style style = UiStyle.styleOf(this);
            style.bgRole = Theme.ROLE_SURFACE;
            style.radiusDp = 20;
            UiStyle.applyStyle(this);
            setElevation(Theme.dp(ctx,
                    DesignTokens.ELEVATION_FLOATING));
            setOutlineProvider(new ViewOutlineProvider() {
                @Override public void getOutline(View view,
                        Outline outline) {
                    outline.setRoundRect(0, 0,
                            view.getWidth(),
                            view.getHeight(),
                            Theme.dp(ctx, 20));
                }
            });
            setClipToOutline(true);
        }

        @Override protected void onMeasure(
                int widthSpec, int heightSpec) {
            if (maxWidthPx > 0) {
                int mode = MeasureSpec.getMode(widthSpec);
                if (mode == MeasureSpec.UNSPECIFIED
                        || MeasureSpec.getSize(widthSpec)
                                > maxWidthPx) {
                    widthSpec = MeasureSpec.makeMeasureSpec(
                            maxWidthPx, MeasureSpec.AT_MOST);
                }
            }
            if (maxHeightPx > 0) {
                int capped = MeasureSpec.makeMeasureSpec(
                        maxHeightPx, MeasureSpec.AT_MOST);
                int mode = MeasureSpec.getMode(heightSpec);
                if (mode == MeasureSpec.UNSPECIFIED
                        || MeasureSpec.getSize(heightSpec)
                                > maxHeightPx) {
                    heightSpec = capped;
                }
            }
            super.onMeasure(widthSpec, heightSpec);
        }
    }
