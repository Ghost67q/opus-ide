package com.opus.ui.components;

/** Paleta de cores ANSI (0-15, 256 e clamp RGB) do
 *  AnsiText: funcoes puras, sem estado do parser. */
final class AnsiPalette {

    private AnsiPalette() {}

    static int clamp255(int v) {
        return Math.max(0, Math.min(255, v));
    }

    /** Paleta ANSI 0-15 (tons legiveis em fundo escuro). */
    static int palette(int index) {
        switch (index) {
            case 0: return 0x4C4C4C;
            case 1: return 0xFF453A;
            case 2: return 0x30D158;
            case 3: return 0xFFD60A;
            case 4: return 0x0A84FF;
            case 5: return 0xBF5AF2;
            case 6: return 0x64D2FF;
            case 7: return 0xE8E8E8;
            case 8: return 0x8E8E93;
            case 9: return 0xFF6961;
            case 10: return 0x5BE584;
            case 11: return 0xFFE45C;
            case 12: return 0x409CFF;
            case 13: return 0xDA8FFF;
            case 14: return 0x7DE3FF;
            default: return 0xFFFFFF;
        }
    }

    static int palette256(int index) {
        int n = Math.max(0, Math.min(255, index));
        if (n < 16) return palette(n);
        if (n >= 232) {
            int v = 8 + (n - 232) * 10;
            return (v << 16) | (v << 8) | v;
        }
        int c = n - 16;
        int r = c / 36;
        int g = (c % 36) / 6;
        int b = c % 6;
        return (cube(r) << 16) | (cube(g) << 8) | cube(b);
    }

    static int cube(int v) {
        return v == 0 ? 0 : 55 + v * 40;
    }
}
