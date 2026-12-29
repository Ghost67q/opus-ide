package com.opus.ui.theme;

import android.graphics.Color;

/**
 * Tokens do padrão visual da Opus IDE: uma única fonte para
 * espaçamento, raios, tipografia, tamanhos de toque e movimento.
 * Componentes novos devem usar estes valores em vez de números
 * soltos, para a interface crescer consistente.
 */
public final class DesignTokens {

    private DesignTokens() {}

    // Escala de espaçamento (grade de 4dp)
    public static final int SPACE_XS = 4;
    public static final int SPACE_SM = 8;
    public static final int SPACE_MD = 12;
    public static final int SPACE_LG = 16;
    public static final int SPACE_XL = 20;
    public static final int SPACE_2XL = 24;
    public static final int SPACE_3XL = 32;

    // Raios de canto
    public static final float RADIUS_SM = 10f;
    public static final float RADIUS_MD = 14f;
    public static final float RADIUS_LG = 20f;
    public static final float RADIUS_PILL = 999f;

    // Tipografia (sp)
    public static final float TYPE_CAPTION = 12f;
    public static final float TYPE_BODY_SMALL = 13.5f;
    public static final float TYPE_BODY = 15f;
    public static final float TYPE_BUTTON = 14.5f;
    public static final float TYPE_HEADING = 17f;
    public static final float TYPE_TITLE = 28f;
    public static final float LINE_HEIGHT = 1.18f;

    // Toque e tamanhos de componentes (dp)
    public static final int TOUCH_MIN = 48;
    public static final int BUTTON_HEIGHT = 52;
    public static final int CHIP_HEIGHT = 48;
    public static final int SEGMENTED_HEIGHT = 48;
    public static final int ROW_MIN_HEIGHT = 56;
    public static final int TOGGLE_TRACK_W = 52;
    public static final int TOGGLE_TRACK_H = 32;
    public static final int TOGGLE_THUMB = 26;

    // Movimento (ms): curto e discreto, sem chamar atenção
    public static final long MOTION_FAST = 140;
    public static final long MOTION_NORMAL = 220;

    // Elevação sutil de cartões/indicadores (dp)
    /** Cartão: sem sombra, separação pela borda (tema claro). */
    public static final int ELEVATION_CARD = 0;
    /** Elemento elevado discreto. */
    public static final int ELEVATION_RAISED = 2;
    /** Flutuante (nav, painel): sombra curta, sem corte duro. */
    public static final int ELEVATION_FLOATING = 3;

    /** Cor de estado pressionado: escurece no claro, clareia no escuro. */
    public static int pressed(int color) {
        return Theme.isLight() ? darken(color, 0.10f) : lighten(color, 0.10f);
    }

    /** Cor de estado desativado: mesma cor, bem apagada. */
    public static int disabled(int color) {
        return withAlpha(color, 0.38f);
    }

    public static int darken(int color, float fraction) {
        float f = clamp01(1f - fraction);
        return Color.argb(Color.alpha(color),
                Math.round(Color.red(color) * f),
                Math.round(Color.green(color) * f),
                Math.round(Color.blue(color) * f));
    }

    public static int lighten(int color, float fraction) {
        float f = clamp01(fraction);
        return Color.argb(Color.alpha(color),
                Math.round(Color.red(color) + (255 - Color.red(color)) * f),
                Math.round(Color.green(color) + (255 - Color.green(color)) * f),
                Math.round(Color.blue(color) + (255 - Color.blue(color)) * f));
    }

    public static int withAlpha(int color, float alpha) {
        return Color.argb(Math.round(255f * clamp01(alpha)),
                Color.red(color), Color.green(color), Color.blue(color));
    }

    /** Mistura duas cores (0 = só a primeira, 1 = só a segunda). */
    public static int blend(int from, int to, float fraction) {
        float f = clamp01(fraction);
        return Color.argb(
                Math.round(Color.alpha(from) + (Color.alpha(to) - Color.alpha(from)) * f),
                Math.round(Color.red(from) + (Color.red(to) - Color.red(from)) * f),
                Math.round(Color.green(from) + (Color.green(to) - Color.green(from)) * f),
                Math.round(Color.blue(from) + (Color.blue(to) - Color.blue(from)) * f));
    }

    private static float clamp01(float value) {
        return value < 0f ? 0f : value > 1f ? 1f : value;
    }
}
