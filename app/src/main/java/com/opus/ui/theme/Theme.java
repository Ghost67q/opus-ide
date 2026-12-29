package com.opus.ui.theme;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.util.TypedValue;

/**
 * Tema visual do Opus, trocável nas configurações da IDE.
 * Biblioteca de UI separada do app: para mudar a cara da IDE,
 * mexa aqui e nos componentes deste pacote.
 * Java puro, sem Kotlin e sem AndroidX.
 */
public final class Theme {

    private Theme() {}

    /** View que sabe se repintar quando o tema muda, sem ser reconstruída. */
    public interface Aware {
        void applyTheme();
    }

    // Papéis de cor: as views guardam o papel, não a cor congelada.
    // Assim trocar o tema só repinta o que já existe na tela.
    public static final int ROLE_NONE = 0;
    public static final int ROLE_BG = 1;
    public static final int ROLE_SURFACE = 2;
    public static final int ROLE_SURFACE_2 = 3;
    public static final int ROLE_SURFACE_3 = 4;
    public static final int ROLE_STROKE = 5;
    public static final int ROLE_CODE_BG = 6;
    public static final int ROLE_TEXT = 7;
    public static final int ROLE_MUTED = 8;
    public static final int ROLE_FAINT = 9;
    public static final int ROLE_ACCENT = 10;
    public static final int ROLE_ACCENT_DARK = 11;
    public static final int ROLE_ACCENT_2 = 12;
    public static final int ROLE_SUCCESS = 13;
    public static final int ROLE_WARNING = 14;
    public static final int ROLE_DANGER = 15;
    public static final int ROLE_ON_ACCENT = 16;
    public static final int ROLE_SYN_TEXT = 17;
    public static final int ROLE_SELECTED = 18;

    public static final String MODE_DARK = "dark";
    public static final String MODE_LIGHT = "light";
    public static final String MODE_AMOLED = "amoled";
    public static final String MODE_SYSTEM = "system";

    // Fundo e superfícies — visual minimalista estilo iOS/HyperOS:
    // fundo agrupado, cartões sem borda pesada, separadores finos.
    public static int BG = Color.parseColor("#000000");
    public static int SURFACE = Color.parseColor("#1C1C1E");
    public static int SURFACE_2 = Color.parseColor("#2C2C2E");
    public static int SURFACE_3 = Color.parseColor("#3A3A3C");
    public static int STROKE = Color.parseColor("#38383A");
    public static int CODE_BG = Color.parseColor("#0A0A0C");
    public static int SELECTED = Color.parseColor("#48484A");

    // Texto
    public static int TEXT = Color.parseColor("#F5F5F7");
    public static int MUTED = Color.parseColor("#98989F");
    public static int FAINT = Color.parseColor("#636366");

    // Destaques (azul iOS por padrão)
    public static int glassOpacity = 85;
    public static int glassBlur = 12;
    // Tonalidade escolhida: -40 (escura) a +40 (clara), 0 = padrão.
    public static int accentTonePrimary = 0;
    public static int accentToneSecondary = 0;
    public static int ACCENT = Color.parseColor("#0A84FF");
    public static int ACCENT_DARK = Color.parseColor("#0A84FF");
    public static int ACCENT_2 = Color.parseColor("#30D158");
    public static int SUCCESS = Color.parseColor("#30D158");
    public static int WARNING = Color.parseColor("#FF9F0A");
    public static int DANGER = Color.parseColor("#FF453A");
    public static int ON_ACCENT = Color.parseColor("#FFFFFF");

    // Sintaxe do editor de código
    public static int SYN_KEYWORD = Color.parseColor("#C792EA");
    public static int SYN_STRING = Color.parseColor("#9ECE6A");
    public static int SYN_COMMENT = Color.parseColor("#5C6B7D");
    public static int SYN_NUMBER = Color.parseColor("#FF9E64");
    public static int SYN_ANNOTATION = Color.parseColor("#2DD4BF");
    public static int SYN_TEXT = Color.parseColor("#D6DEEB");

    // Raios vêm dos DesignTokens (fonte única do padrão visual).
    public static final float RADIUS_CARD = DesignTokens.RADIUS_LG;
    public static final float RADIUS_BUTTON = DesignTokens.RADIUS_PILL;
    public static final float RADIUS_INPUT = DesignTokens.RADIUS_MD;

    private static String mode = MODE_DARK;

    public static String mode() {
        return mode;
    }

    public static boolean isLight() {
        return MODE_LIGHT.equals(mode);
    }

    /** Aplica o tema, resolvendo "system" pelo modo do Android. */
    public static void apply(Context ctx, String newMode, String accentName,
                             int tonePrimary, int toneSecondary) {
        accentTonePrimary = clampTone(tonePrimary);
        accentToneSecondary = clampTone(toneSecondary);
        if (MODE_SYSTEM.equals(newMode) && ctx != null) {
            int night = ctx.getResources().getConfiguration().uiMode
                    & android.content.res.Configuration.UI_MODE_NIGHT_MASK;
            apply(night == android.content.res.Configuration.UI_MODE_NIGHT_YES
                    ? MODE_DARK : MODE_LIGHT, accentName);
            mode = MODE_SYSTEM;
            return;
        }
        apply(newMode, accentName);
    }

    private static int clampTone(int tone) {
        return Math.max(-40, Math.min(40, tone));
    }

    public static boolean isDarkResolved() {
        return !MODE_LIGHT.equals(mode);
    }

    /** Aplica o tema escolhido. Chame antes de montar as telas. */
    public static void apply(String newMode, String accentName) {
        mode = newMode == null ? MODE_DARK : newMode;
        if (MODE_LIGHT.equals(mode)) {
            BG = c("#F2F2F7"); SURFACE = c("#FFFFFF"); SURFACE_2 = c("#EDEDF0");
            SURFACE_3 = c("#DCDCE1"); STROKE = c("#D9D9DE"); CODE_BG = c("#FAFAFC");
            SELECTED = c("#FFFFFF");
            TEXT = c("#111113"); MUTED = c("#5F5F66"); FAINT = c("#9C9CA3");
            SYN_KEYWORD = c("#7C3AED"); SYN_STRING = c("#3F7A1F");
            SYN_COMMENT = c("#8496AB"); SYN_NUMBER = c("#C2410C");
            SYN_ANNOTATION = c("#0F766E"); SYN_TEXT = c("#1E293B");
        } else if (MODE_AMOLED.equals(mode)) {
            BG = c("#000000"); SURFACE = c("#101012"); SURFACE_2 = c("#1C1C1E");
            SURFACE_3 = c("#2C2C2E"); STROKE = c("#262628"); CODE_BG = c("#000000");
            SELECTED = c("#2C2C2E");
            TEXT = c("#F5F5F7"); MUTED = c("#98989F"); FAINT = c("#636366");
            darkSyntax();
        } else {
            mode = MODE_DARK;
            BG = c("#0B0B0D"); SURFACE = c("#1A1A1C"); SURFACE_2 = c("#262628");
            SURFACE_3 = c("#3A3A3C"); STROKE = c("#38383A"); CODE_BG = c("#0A0A0C");
            SELECTED = c("#48484A");
            TEXT = c("#F5F5F7"); MUTED = c("#98989F"); FAINT = c("#636366");
            darkSyntax();
        }
        applyAccent(accentName);
    }

    private static void darkSyntax() {
        SYN_KEYWORD = c("#BF5AF2"); SYN_STRING = c("#30D158");
        SYN_COMMENT = c("#636366"); SYN_NUMBER = c("#FF9F0A");
        SYN_ANNOTATION = c("#64D2FF"); SYN_TEXT = c("#E8E8ED");
    }

    public static void applyAccent(String accentName) {
        ON_ACCENT = c("#FFFFFF");
        if ("teal".equals(accentName)) {
            ACCENT = c("#40C8E0"); ACCENT_DARK = c("#32ADE6"); ACCENT_2 = c("#30D158");
        } else if ("violet".equals(accentName)) {
            ACCENT = c("#BF5AF2"); ACCENT_DARK = c("#A259E6"); ACCENT_2 = c("#64D2FF");
        } else if ("orange".equals(accentName)) {
            ACCENT = c("#FF9F0A"); ACCENT_DARK = c("#FF8A00"); ACCENT_2 = c("#FFD60A");
        } else if ("green".equals(accentName)) {
            ACCENT = c("#30D158"); ACCENT_DARK = c("#248A3D"); ACCENT_2 = c("#64D2FF");
        } else if ("red".equals(accentName)) {
            ACCENT = c("#FF453A"); ACCENT_DARK = c("#D70015"); ACCENT_2 = c("#FF9F0A");
        } else if ("gold".equals(accentName)) {
            ACCENT = c("#FFD60A"); ACCENT_DARK = c("#B25000"); ACCENT_2 = c("#FF9F0A");
            ON_ACCENT = c("#1C1C1E");
        } else if ("pink".equals(accentName)) {
            ACCENT = c("#FF6482"); ACCENT_DARK = c("#FF375F"); ACCENT_2 = c("#BF5AF2");
        } else if ("indigo".equals(accentName)) {
            ACCENT = c("#5E5CE6"); ACCENT_DARK = c("#3634A3"); ACCENT_2 = c("#64D2FF");
        } else if ("sky".equals(accentName)) {
            ACCENT = c("#64D2FF"); ACCENT_DARK = c("#32ADE6"); ACCENT_2 = c("#0A84FF");
            ON_ACCENT = c("#1C1C1E");
        } else if ("mint".equals(accentName)) {
            ACCENT = c("#63E6BE"); ACCENT_DARK = c("#20B486"); ACCENT_2 = c("#40C8E0");
            ON_ACCENT = c("#1C1C1E");
        } else if ("lime".equals(accentName)) {
            ACCENT = c("#A6D854"); ACCENT_DARK = c("#6FA81C"); ACCENT_2 = c("#30D158");
            ON_ACCENT = c("#1C1C1E");
        } else if ("coral".equals(accentName)) {
            ACCENT = c("#FF7A59"); ACCENT_DARK = c("#E04E2A"); ACCENT_2 = c("#FFD60A");
        } else if ("magenta".equals(accentName)) {
            ACCENT = c("#E93FD8"); ACCENT_DARK = c("#B81FA8"); ACCENT_2 = c("#BF5AF2");
        } else if ("lavender".equals(accentName)) {
            ACCENT = c("#B8A9FF"); ACCENT_DARK = c("#8B7CF0"); ACCENT_2 = c("#FF6482");
            ON_ACCENT = c("#1C1C1E");
        } else if ("graphite".equals(accentName)) {
            ACCENT = c("#8E8E93"); ACCENT_DARK = c("#636366"); ACCENT_2 = c("#0A84FF");
        } else {
            // Azul iOS/HyperOS por padrão.
            ACCENT = c("#0A84FF"); ACCENT_DARK = c("#0A84FF"); ACCENT_2 = c("#30D158");
        }
        // Tonalidade do usuário sobre a cor base: principal
        // mexe em ACCENT/ACCENT_DARK, secundária em ACCENT_2.
        ACCENT = shiftTone(ACCENT, accentTonePrimary);
        ACCENT_DARK = shiftTone(ACCENT_DARK, accentTonePrimary);
        ACCENT_2 = shiftTone(ACCENT_2, accentToneSecondary);
        // Texto sobre a principal: mantém o da cor base e só
        // troca (branco <-> quase-preto) se a tonalidade
        // derrubar o contraste abaixo de 3,0 — legível sem
        // mudar o visual aprovado no padrão.
        if (contrastRatio(ACCENT, ON_ACCENT) < 3.0) {
            int other = ON_ACCENT == c("#FFFFFF")
                    ? c("#1C1C1E") : c("#FFFFFF");
            if (contrastRatio(ACCENT, other)
                    > contrastRatio(ACCENT, ON_ACCENT)) {
                ON_ACCENT = other;
            }
        }
    }

    /**
     * Clareia/escurece mexendo só na luminosidade (HSL):
     * matiz e saturação ficam, então a cor continua a mesma,
     * só mais clara ou mais escura. tone -40..+40 vira
     * -0.20..+0.20 de luminosidade — visível sem virar
     * branco/preto. 0 devolve a cor intacta.
     */
    public static int shiftTone(int color, int tone) {
        if (tone == 0) return color;
        float r = Color.red(color) / 255f;
        float g = Color.green(color) / 255f;
        float b = Color.blue(color) / 255f;
        float max = Math.max(r, Math.max(g, b));
        float min = Math.min(r, Math.min(g, b));
        float l = (max + min) / 2f;
        float d = max - min;
        float h = 0f;
        float s = 0f;
        if (d > 0f) {
            s = l > 0.5f ? d / (2f - max - min) : d / (max + min);
            if (max == r) h = (g - b) / d + (g < b ? 6f : 0f);
            else if (max == g) h = (b - r) / d + 2f;
            else h = (r - g) / d + 4f;
            h /= 6f;
        }
        l = Math.max(0.04f, Math.min(0.96f,
                l + clampTone(tone) / 200f));
        float chroma = (1f - Math.abs(2f * l - 1f)) * s;
        float x = chroma * (1f - Math.abs((h * 6f) % 2f - 1f));
        float m = l - chroma / 2f;
        float rr, gg, bb;
        if (h < 1f / 6f)      { rr = chroma; gg = x;      bb = 0f; }
        else if (h < 2f / 6f) { rr = x;      gg = chroma; bb = 0f; }
        else if (h < 3f / 6f) { rr = 0f;     gg = chroma; bb = x; }
        else if (h < 4f / 6f) { rr = 0f;     gg = x;      bb = chroma; }
        else if (h < 5f / 6f) { rr = x;      gg = 0f;     bb = chroma; }
        else                  { rr = chroma; gg = 0f;     bb = x; }
        return Color.argb(Color.alpha(color),
                Math.round((rr + m) * 255f),
                Math.round((gg + m) * 255f),
                Math.round((bb + m) * 255f));
    }

    /** Razão de contraste WCAG entre duas cores (1 = igual). */
    private static double contrastRatio(int a, int b) {
        double la = relativeLuminance(a);
        double lb = relativeLuminance(b);
        double hi = Math.max(la, lb);
        double lo = Math.min(la, lb);
        return (hi + 0.05) / (lo + 0.05);
    }

    private static double relativeLuminance(int color) {
        return 0.2126 * linear(Color.red(color))
                + 0.7152 * linear(Color.green(color))
                + 0.0722 * linear(Color.blue(color));
    }

    private static double linear(int channel) {
        double v = channel / 255.0;
        return v <= 0.03928 ? v / 12.92
                : Math.pow((v + 0.055) / 1.055, 2.4);
    }

    /** Catálogo de cores de destaque: {valor, rótulo, hex}. */
    public static final String[][] ACCENTS = {
            {"blue", "Azul", "#0A84FF"},
            {"violet", "Violeta", "#BF5AF2"},
            {"teal", "Teal", "#40C8E0"},
            {"green", "Verde", "#30D158"},
            {"orange", "Laranja", "#FF9F0A"},
            {"pink", "Rosa", "#FF6482"},
            {"red", "Vermelho", "#FF453A"},
            {"gold", "Dourado", "#FFD60A"},
            {"indigo", "Índigo", "#5E5CE6"},
            {"sky", "Céu", "#64D2FF"},
            {"mint", "Menta", "#63E6BE"},
            {"lime", "Lima", "#A6D854"},
            {"coral", "Coral", "#FF7A59"},
            {"magenta", "Magenta", "#E93FD8"},
            {"lavender", "Lavanda", "#B8A9FF"},
            {"graphite", "Grafite", "#8E8E93"}};

    public static int colorForRole(int role) {
        switch (role) {
            case ROLE_BG: return BG;
            case ROLE_SURFACE: return SURFACE;
            case ROLE_SURFACE_2: return SURFACE_2;
            case ROLE_SURFACE_3: return SURFACE_3;
            case ROLE_STROKE: return STROKE;
            case ROLE_CODE_BG: return CODE_BG;
            case ROLE_TEXT: return TEXT;
            case ROLE_MUTED: return MUTED;
            case ROLE_FAINT: return FAINT;
            case ROLE_ACCENT: return ACCENT;
            case ROLE_ACCENT_DARK: return ACCENT_DARK;
            case ROLE_ACCENT_2: return ACCENT_2;
            case ROLE_SUCCESS: return SUCCESS;
            case ROLE_WARNING: return WARNING;
            case ROLE_DANGER: return DANGER;
            case ROLE_ON_ACCENT: return ON_ACCENT;
            case ROLE_SYN_TEXT: return SYN_TEXT;
            case ROLE_SELECTED: return SELECTED;
            default: return TEXT;
        }
    }

    /** Descobre o papel de uma cor do tema atual (na criação da view). */
    public static int roleOfColor(int color) {
        if (color == TEXT) return ROLE_TEXT;
        if (color == MUTED) return ROLE_MUTED;
        if (color == FAINT) return ROLE_FAINT;
        if (color == ACCENT) return ROLE_ACCENT;
        if (color == ACCENT_2) return ROLE_ACCENT_2;
        if (color == SUCCESS) return ROLE_SUCCESS;
        if (color == WARNING) return ROLE_WARNING;
        if (color == DANGER) return ROLE_DANGER;
        if (color == ON_ACCENT) return ROLE_ON_ACCENT;
        if (color == SYN_TEXT) return ROLE_SYN_TEXT;
        if (color == BG) return ROLE_BG;
        if (color == SURFACE) return ROLE_SURFACE;
        if (color == SURFACE_2) return ROLE_SURFACE_2;
        if (color == SURFACE_3) return ROLE_SURFACE_3;
        if (color == STROKE) return ROLE_STROKE;
        if (color == CODE_BG) return ROLE_CODE_BG;
        if (color == ACCENT_DARK) return ROLE_ACCENT_DARK;
        if (color == SELECTED) return ROLE_SELECTED;
        return ROLE_NONE;
    }

    private static int c(String hex) {
        return Color.parseColor(hex);
    }

    // Escala de UI escolhida pelo usuário (1.0 = automático/padrão).
    private static float uiScale = 1f;

    public static float uiScale() { return uiScale; }

    public static void setUiScale(float scale) {
        uiScale = Math.max(0.8f, Math.min(1.3f, scale));
    }

    public static float sp(float size) {
        return size * uiScale;
    }

    public static int dp(Context ctx, float value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value * uiScale,
                ctx.getResources().getDisplayMetrics()));
    }

    public static Typeface font(boolean bold) {
        return Typeface.create(bold ? "sans-serif-medium" : "sans-serif",
                bold ? Typeface.BOLD : Typeface.NORMAL);
    }

    public static Typeface mono() {
        return Typeface.create("monospace", Typeface.NORMAL);
    }
}
