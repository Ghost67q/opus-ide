package com.opus.ui.components;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.view.View;
import android.widget.FrameLayout;

import com.opus.ui.core.I18n;
import com.opus.ui.theme.Theme;

import java.util.List;

/**
 * Texto do terminal: linhas ANSI desenhadas, texto puro
 * alinhado aos offsets da selecao propria, barra flutuando
 * sobre a selecao e copiar/colar.
 */
final class LinuxTerminalText {

    private final LinuxTerminalView owner;

    LinuxTerminalText(LinuxTerminalView owner) {
        this.owner = owner;
    }

    void copyAll() {
        copyToClipboard(owner.plainText);
    }

    void selectAll() {
        int length = selectableLength();
        if (length == 0) return;
        owner.selStart = 0;
        owner.selEnd = length;
        owner.surface.invalidate();
        showSelectionBar();
    }

    void copySelection() {
        String text = selectedText();
        if (text.isEmpty()) text = owner.plainText;
        copyToClipboard(text);
        hideSelection();
        owner.focusTerminal();
    }

    void copyToClipboard(String text) {
        try {
            ClipboardManager clipboard = (ClipboardManager)
                    owner.getContext().getSystemService(
                            Context.CLIPBOARD_SERVICE);
            if (clipboard != null) {
                clipboard.setPrimaryClip(ClipData
                        .newPlainText("Opus IDE terminal", text));
                OpusNotice.show(owner.getContext(),
                        I18n.t("s_ui_copied"));
            }
        } catch (Throwable ignored) {}
    }

    void pasteFromClipboard() {
        try {
            ClipboardManager clipboard = (ClipboardManager)
                    owner.getContext().getSystemService(
                            Context.CLIPBOARD_SERVICE);
            if (clipboard == null
                    || !clipboard.hasPrimaryClip()) return;
            ClipData clip = clipboard.getPrimaryClip();
            if (clip == null || clip.getItemCount() == 0) return;
            CharSequence text = clip.getItemAt(0)
                    .coerceToText(owner.getContext());
            if (text != null && owner.inputListener != null) {
                owner.inputListener.onCommit(text.toString());
            }
        } catch (Throwable ignored) {}
    }

    void rebuildLines() {
        owner.lines = owner.ansi.snapshot();
        // Texto puro montado das mesmas linhas desenhadas:
        // offsets da selecao alinham com o desenho (o
        // owner.plainText do parser apara espacos do fim).
        StringBuilder plain = new StringBuilder();
        for (int i = 0; i < owner.lines.size(); i++) {
            if (i > 0) plain.append('\n');
            for (AnsiText.Run run : owner.lines.get(i)) {
                plain.append(run.text);
            }
        }
        owner.plainText = plain.toString();
        owner.maxCols = 0;
        for (List<AnsiText.Run> line : owner.lines) {
            int cols = 0;
            for (AnsiText.Run run : line) {
                cols += run.text.length();
            }
            if (cols > owner.maxCols) owner.maxCols = cols;
        }
        if (owner.editVisible) {
            owner.maxCols = Math.max(owner.maxCols,
                    lastLineLength() + owner.editText.length() + 1);
        }
        // Saida nova pode encolher o texto (clear, \r):
        // selecao fora do texto some em vez de apontar
        // pra lugar errado.
        if (owner.selEnd > selectableLength()) hideSelection();
    }

    int lastLineLength() {
        if (owner.lines.isEmpty()) return 0;
        int cols = 0;
        for (AnsiText.Run run : owner.lines.get(owner.lines.size() - 1)) {
            cols += run.text.length();
        }
        return cols;
    }

    int selectableLength() {
        return owner.plainText.length()
                + (owner.editVisible ? owner.editText.length() : 0);
    }

    String selectableText() {
        return owner.editVisible ? owner.plainText + owner.editText : owner.plainText;
    }

    String selectedText() {
        if (owner.selStart < 0 || owner.selEnd <= owner.selStart) return "";
        String text = selectableText();
        int from = Math.max(0, Math.min(owner.selStart,
                text.length()));
        int to = Math.max(from, Math.min(owner.selEnd,
                text.length()));
        return text.substring(from, to);
    }

    void hideSelection() {
        owner.selStart = -1;
        owner.selEnd = -1;
        if (owner.menus.selectionBar != null) {
            owner.menus.selectionBar.setVisibility(View.GONE);
        }
        if (owner.surface != null) owner.surface.invalidate();
    }

    void showSelectionBar() {
        owner.menus.selectionBar.setVisibility(View.VISIBLE);
        owner.menus.selectionBar.bringToFront();
        positionSelectionBar();
    }

    /** Barra flutua sobre o comeco da selecao, dentro do
     *  componente; selecao fora da tela fixa no topo. */
    void positionSelectionBar() {
        if (owner.menus.selectionBar.getVisibility() != View.VISIBLE) return;
        owner.post(new Runnable() {
            @Override public void run() {
                if (owner.menus.selectionBar.getVisibility() != View.VISIBLE
                        || owner.getWidth() == 0) return;
                int barWidth = Math.min(
                        owner.menus.selectionBar.getMeasuredWidth() > 0
                                ? owner.menus.selectionBar.getMeasuredWidth()
                                : owner.getWidth(),
                        owner.getWidth() - Theme.dp(owner.getContext(), 16));
                owner.menus.selectionBar.measure(
                        View.MeasureSpec.makeMeasureSpec(
                                owner.getWidth()
                                        - Theme.dp(owner.getContext(), 16),
                                View.MeasureSpec.AT_MOST),
                        View.MeasureSpec.makeMeasureSpec(0,
                                View.MeasureSpec.UNSPECIFIED));
                barWidth = owner.menus.selectionBar.getMeasuredWidth();
                int barHeight = owner.menus.selectionBar.getMeasuredHeight();
                float[] point = owner.surface.pointForOffset(
                        Math.max(0, owner.selStart));
                int x = (int) point[0] - barWidth / 2;
                int y = (int) point[1] - barHeight
                        - Theme.dp(owner.getContext(), 14);
                int pad = Theme.dp(owner.getContext(), 8);
                x = Math.max(pad, Math.min(x,
                        owner.getWidth() - barWidth - pad));
                if (y < pad) {
                    y = (int) point[1]
                            + Theme.dp(owner.getContext(), 22);
                }
                y = Math.max(pad, Math.min(y,
                        owner.getHeight() - barHeight - pad));
                FrameLayout.LayoutParams params =
                        (FrameLayout.LayoutParams)
                                owner.menus.selectionBar.getLayoutParams();
                params.width = barWidth;
                params.leftMargin = x;
                params.topMargin = y;
                owner.menus.selectionBar.setLayoutParams(params);
            }
        });
    }

}
