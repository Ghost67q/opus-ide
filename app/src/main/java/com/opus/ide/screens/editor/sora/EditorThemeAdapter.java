package com.opus.ide.screens.editor.sora;

import android.graphics.Color;

import com.opus.ui.theme.Theme;

import io.github.rosemoe.sora.widget.schemes.EditorColorScheme;

/**
 * Converte o tema nativo da IDE para o esquema de cores do
 * Sora Editor. Nenhuma cor nova nasce aqui: tudo sai dos
 * campos do Theme (fundo, superfícies, texto, accent e a
 * paleta de sintaxe), então claro, escuro, AMOLED e accent
 * repintam o editor junto com o resto da IDE.
 */
public final class EditorThemeAdapter {

    private EditorThemeAdapter() {}

    public static EditorColorScheme build() {
        EditorColorScheme scheme = new EditorColorScheme();
        scheme.applyDefault();

        // Fundo, texto e seleção.
        scheme.setColor(EditorColorScheme.WHOLE_BACKGROUND, Theme.CODE_BG);
        scheme.setColor(EditorColorScheme.TEXT_NORMAL, Theme.SYN_TEXT);
        scheme.setColor(EditorColorScheme.SELECTED_TEXT_BACKGROUND,
                withAlpha(Theme.ACCENT, 0x55));
        scheme.setColor(EditorColorScheme.SELECTED_TEXT_BORDER,
                Theme.ACCENT);
        scheme.setColor(EditorColorScheme.TEXT_SELECTED, Theme.SYN_TEXT);
        scheme.setColor(EditorColorScheme.SELECTION_INSERT, Theme.ACCENT);
        scheme.setColor(EditorColorScheme.SELECTION_HANDLE, Theme.ACCENT);
        scheme.setColor(EditorColorScheme.CURRENT_LINE,
                withAlpha(Theme.SURFACE_2, 0x66));
        scheme.setColor(EditorColorScheme.CURRENT_ROW_BORDER,
                Theme.STROKE);

        // Números de linha e guias.
        scheme.setColor(EditorColorScheme.LINE_NUMBER_BACKGROUND,
                Theme.CODE_BG);
        scheme.setColor(EditorColorScheme.LINE_NUMBER, Theme.FAINT);
        scheme.setColor(EditorColorScheme.LINE_NUMBER_CURRENT, Theme.TEXT);
        scheme.setColor(EditorColorScheme.LINE_DIVIDER, Theme.STROKE);
        scheme.setColor(EditorColorScheme.BLOCK_LINE,
                withAlpha(Theme.FAINT, 0x55));
        scheme.setColor(EditorColorScheme.BLOCK_LINE_CURRENT, Theme.ACCENT);
        scheme.setColor(EditorColorScheme.SIDE_BLOCK_LINE, Theme.STROKE);
        scheme.setColor(EditorColorScheme.NON_PRINTABLE_CHAR, Theme.FAINT);
        scheme.setColor(EditorColorScheme.HARD_WRAP_MARKER, Theme.FAINT);

        // Rolagem.
        scheme.setColor(EditorColorScheme.SCROLL_BAR_TRACK,
                Color.TRANSPARENT);
        scheme.setColor(EditorColorScheme.SCROLL_BAR_THUMB,
                withAlpha(Theme.FAINT, 0x88));
        scheme.setColor(EditorColorScheme.SCROLL_BAR_THUMB_PRESSED,
                Theme.ACCENT);

        // Sintaxe: a paleta que a IDE já usa.
        scheme.setColor(EditorColorScheme.KEYWORD, Theme.SYN_KEYWORD);
        scheme.setColor(EditorColorScheme.LITERAL, Theme.SYN_STRING);
        scheme.setColor(EditorColorScheme.COMMENT, Theme.SYN_COMMENT);
        scheme.setColor(EditorColorScheme.ANNOTATION,
                Theme.SYN_ANNOTATION);
        scheme.setColor(EditorColorScheme.FUNCTION_NAME, Theme.ACCENT);
        scheme.setColor(EditorColorScheme.IDENTIFIER_NAME, Theme.SYN_TEXT);
        scheme.setColor(EditorColorScheme.IDENTIFIER_VAR, Theme.SYN_TEXT);
        scheme.setColor(EditorColorScheme.OPERATOR, Theme.MUTED);
        scheme.setColor(EditorColorScheme.ATTRIBUTE_NAME,
                Theme.SYN_ANNOTATION);
        scheme.setColor(EditorColorScheme.ATTRIBUTE_VALUE,
                Theme.SYN_STRING);
        scheme.setColor(EditorColorScheme.HTML_TAG, Theme.SYN_KEYWORD);

        // Delimitadores correspondentes e busca.
        scheme.setColor(EditorColorScheme.HIGHLIGHTED_DELIMITERS_FOREGROUND,
                Theme.ACCENT);
        scheme.setColor(EditorColorScheme.HIGHLIGHTED_DELIMITERS_BACKGROUND,
                withAlpha(Theme.ACCENT, 0x33));
        scheme.setColor(EditorColorScheme.HIGHLIGHTED_DELIMITERS_BORDER,
                Theme.ACCENT);
        scheme.setColor(EditorColorScheme.HIGHLIGHTED_DELIMITERS_UNDERLINE,
                Theme.ACCENT);
        scheme.setColor(EditorColorScheme.MATCHED_TEXT_BACKGROUND,
                withAlpha(Theme.WARNING, 0x55));
        scheme.setColor(EditorColorScheme.MATCHED_TEXT_BORDER,
                Theme.WARNING);
        scheme.setColor(EditorColorScheme.TEXT_HIGHLIGHT_BACKGROUND,
                withAlpha(Theme.ACCENT, 0x33));
        scheme.setColor(EditorColorScheme.TEXT_HIGHLIGHT_BORDER,
                Theme.ACCENT);
        scheme.setColor(EditorColorScheme.TEXT_HIGHLIGHT_STRONG_BACKGROUND,
                withAlpha(Theme.ACCENT, 0x55));
        scheme.setColor(EditorColorScheme.TEXT_HIGHLIGHT_STRONG_BORDER,
                Theme.ACCENT);

        // Autocompletar e diagnósticos.
        scheme.setColor(EditorColorScheme.COMPLETION_WND_BACKGROUND,
                Theme.SURFACE);
        scheme.setColor(EditorColorScheme.COMPLETION_WND_CORNER,
                Theme.STROKE);
        scheme.setColor(EditorColorScheme.COMPLETION_WND_TEXT_PRIMARY,
                Theme.TEXT);
        scheme.setColor(EditorColorScheme.COMPLETION_WND_TEXT_SECONDARY,
                Theme.MUTED);
        scheme.setColor(EditorColorScheme.COMPLETION_WND_TEXT_MATCHED,
                Theme.ACCENT);
        scheme.setColor(EditorColorScheme.COMPLETION_WND_ITEM_CURRENT,
                Theme.SURFACE_2);
        scheme.setColor(EditorColorScheme.DIAGNOSTIC_TOOLTIP_BACKGROUND,
                Theme.SURFACE);
        scheme.setColor(EditorColorScheme.DIAGNOSTIC_TOOLTIP_BRIEF_MSG,
                Theme.TEXT);
        scheme.setColor(EditorColorScheme.DIAGNOSTIC_TOOLTIP_DETAILED_MSG,
                Theme.MUTED);
        scheme.setColor(EditorColorScheme.DIAGNOSTIC_TOOLTIP_ACTION,
                Theme.ACCENT);
        scheme.setColor(EditorColorScheme.PROBLEM_ERROR, Theme.DANGER);
        scheme.setColor(EditorColorScheme.PROBLEM_WARNING, Theme.WARNING);
        scheme.setColor(EditorColorScheme.PROBLEM_TYPO, Theme.MUTED);
        scheme.setColor(EditorColorScheme.UNDERLINE, Theme.ACCENT);
        return scheme;
    }

    private static int withAlpha(int color, int alpha) {
        return Color.argb(alpha, Color.red(color), Color.green(color),
                Color.blue(color));
    }
}
