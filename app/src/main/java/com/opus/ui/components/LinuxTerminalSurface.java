package com.opus.ui.components;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.KeyEvent;
import android.widget.OverScroller;

import com.opus.ui.theme.Theme;

/**
 * Superficie do terminal Linux: desenha as linhas ANSI, a
 * linha de edicao junto do prompt, a selecao propria com
 * alcas, e rola nos dois eixos. Toque e teclado moram em
 * LinuxTerminalTouch/LinuxTerminalInput.
 */
final class LinuxTerminalSurface extends View {
    private final LinuxTerminalView owner;
    final LinuxTerminalTouch touch;
    private final Paint paint = new Paint(
            Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(
            Paint.ANTI_ALIAS_FLAG);
    final OverScroller scroller;
    float scrollX;
    float scrollY;
    float charW = 1f;
    float lineH = 1f;
    private float baseline;

    LinuxTerminalSurface(LinuxTerminalView owner,
            Context ctx) {
        super(ctx);
        this.owner = owner;
        this.touch = new LinuxTerminalTouch(owner, this);
        scroller = new OverScroller(ctx);
        setFocusable(true);
        setFocusableInTouchMode(true);
        setClickable(true);
        updateMetrics();
    }

    void onFontChanged() {
        updateMetrics();
        clampScroll();
        invalidate();
    }

    private void updateMetrics() {
        paint.setTypeface(Theme.mono());
        paint.setTextSize(owner.fontSp * getResources()
                .getDisplayMetrics().scaledDensity);
        charW = Math.max(1f, paint.measureText("M"));
        Paint.FontMetrics fm = paint.getFontMetrics();
        lineH = (fm.descent - fm.ascent) * 1.18f
                + Theme.dp(getContext(), 2);
        baseline = -fm.ascent
                + (lineH - (fm.descent - fm.ascent)) / 2f;
    }

    float charWidth() {
        return charW;
    }

    int pad() {
        return Theme.dp(getContext(), 4);
    }

    float contentWidth() {
        return pad() * 2 + owner.maxCols * charW;
    }

    float contentHeight() {
        return pad() * 2
                + Math.max(1, owner.lines.size()) * lineH;
    }

    void clampScroll() {
        scrollX = Math.max(0, Math.min(scrollX,
                Math.max(0, contentWidth() - getWidth())));
        scrollY = Math.max(0, Math.min(scrollY,
                Math.max(0, contentHeight() - getHeight())));
    }

    void resetScroll() {
        scroller.abortAnimation();
        scrollX = 0;
        scrollY = 0;
    }

    void scrollToBottom() {
        post(new Runnable() {
            @Override public void run() {
                scrollY = Math.max(0,
                        contentHeight() - getHeight());
                clampScroll();
                invalidate();
            }
        });
    }

    boolean isFlinging() {
        return !scroller.isFinished();
    }

    @Override protected void onSizeChanged(int w, int h,
            int oldW, int oldH) {
        super.onSizeChanged(w, h, oldW, oldH);
        clampScroll();
        if (owner.follow && !owner.touching) scrollToBottom();
        owner.notifyColumns();
        owner.text.positionSelectionBar();
    }

    @Override public void computeScroll() {
        if (scroller.computeScrollOffset()) {
            scrollX = scroller.getCurrX();
            scrollY = scroller.getCurrY();
            clampScroll();
            invalidate();
            owner.text.positionSelectionBar();
            postInvalidateOnAnimation();
        }
    }

    // ----- desenho -----

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int firstLine = Math.max(0,
                (int) ((scrollY - pad()) / lineH));
        int lastLine = Math.min(owner.lines.size() - 1,
                (int) ((scrollY + getHeight()) / lineH) + 1);
        for (int i = firstLine; i <= lastLine; i++) {
            float top = pad() + i * lineH - scrollY;
            drawSelection(canvas, i, top);
            int col = 0;
            for (AnsiText.Run run : owner.lines.get(i)) {
                drawRun(canvas, run, col, top);
                col += run.text.length();
            }
            if (i == owner.lines.size() - 1 && owner.editVisible) {
                drawEditLine(canvas, col, top);
            }
        }
        drawHandles(canvas);
    }

    private void drawRun(Canvas canvas, AnsiText.Run run,
            int col, float top) {
        float x = pad() + col * charW - scrollX;
        float width = run.text.length() * charW;
        if (x + width < 0 || x > getWidth()) return;
        int bg = run.inverse
                ? (run.fg == -1 ? Theme.SYN_TEXT
                        : 0xFF000000 | run.fg)
                : (run.bg == -1 ? -1
                        : 0xFF000000 | run.bg);
        if (bg != -1) {
            fill.setColor(bg);
            canvas.drawRect(x, top, x + width,
                    top + lineH, fill);
        }
        int fg = run.inverse
                ? (run.bg == -1 ? Theme.CODE_BG
                        : 0xFF000000 | run.bg)
                : (run.fg == -1 ? Theme.SYN_TEXT
                        : 0xFF000000 | run.fg);
        if (run.dim) fg = blend(fg, Theme.CODE_BG, 0.45f);
        paint.setColor(fg);
        paint.setTypeface(run.bold || run.italic
                ? Typeface.create(Theme.mono(),
                        run.bold && run.italic
                                ? Typeface.BOLD_ITALIC
                                : run.bold ? Typeface.BOLD
                                : Typeface.ITALIC)
                : Theme.mono());
        paint.setUnderlineText(run.underline);
        canvas.drawText(run.text, x, top + baseline, paint);
        paint.setUnderlineText(false);
    }

    private void drawEditLine(Canvas canvas, int col,
            float top) {
        float x = pad() + col * charW - scrollX;
        paint.setTypeface(Theme.mono());
        paint.setColor(Theme.SYN_TEXT);
        if (!owner.editText.isEmpty()) {
            canvas.drawText(owner.editText, x, top + baseline,
                    paint);
        }
        int cursor = Math.max(0, Math.min(
                owner.editText.length(), owner.editCursor));
        float cursorX = x + cursor * charW;
        fill.setColor(Theme.SUCCESS);
        canvas.drawRect(cursorX, top + lineH * 0.12f,
                cursorX + charW, top + lineH * 0.92f,
                fill);
        if (cursor < owner.editText.length()) {
            paint.setColor(Theme.CODE_BG);
            canvas.drawText(owner.editText.substring(cursor,
                    cursor + 1), cursorX, top + baseline,
                    paint);
        }
    }

    int lineStartOffset(int line) {
        int offset = 0;
        for (int i = 0; i < line && i < owner.lines.size(); i++) {
            for (AnsiText.Run run : owner.lines.get(i)) {
                offset += run.text.length();
            }
            offset += 1; // \n
        }
        return offset;
    }

    int lineLength(int line) {
        if (line < 0 || line >= owner.lines.size()) return 0;
        int cols = 0;
        for (AnsiText.Run run : owner.lines.get(line)) {
            cols += run.text.length();
        }
        if (line == owner.lines.size() - 1 && owner.editVisible) {
            cols += owner.editText.length();
        }
        return cols;
    }

    private void drawSelection(Canvas canvas, int line,
            float top) {
        if (owner.selStart < 0 || owner.selEnd <= owner.selStart) return;
        int start = lineStartOffset(line);
        int length = lineLength(line);
        int from = Math.max(owner.selStart, start);
        int to = Math.min(owner.selEnd, start + length);
        if (to <= from) return;
        float x = pad() + (from - start) * charW - scrollX;
        float width = (to - from) * charW;
        fill.setColor(withAlpha(Theme.ACCENT, 0x55));
        canvas.drawRect(x, top, x + width, top + lineH,
                fill);
    }

    private void drawHandles(Canvas canvas) {
        if (owner.selStart < 0 || owner.selEnd <= owner.selStart) return;
        drawHandle(canvas, owner.selStart, true);
        drawHandle(canvas, owner.selEnd, false);
    }

    private void drawHandle(Canvas canvas, int offset,
            boolean start) {
        float[] point = pointForOffset(offset);
        float x = point[0] - getLeft()
                + owner.getPaddingLeft();
        float y = point[1] - getTop()
                + owner.getPaddingTop();
        float r = Theme.dp(getContext(), 7);
        fill.setColor(Theme.ACCENT);
        canvas.drawCircle(x, y + (start ? 0 : lineH), r,
                fill);
        canvas.drawRect(x - Theme.dp(getContext(), 1),
                y, x + Theme.dp(getContext(), 1),
                y + lineH, fill);
    }

    /** Ponto (na tela do componente) de um offset. */
    float[] pointForOffset(int offset) {
        int remaining = Math.max(0, offset);
        int line = 0;
        while (line < owner.lines.size() - 1) {
            int length = lineLength(line) + 1;
            if (remaining < length) break;
            remaining -= length;
            line++;
        }
        float x = getLeft()
                - owner.getPaddingLeft()
                + pad() + remaining * charW - scrollX;
        float y = getTop()
                - owner.getPaddingTop()
                + pad() + line * lineH - scrollY;
        return new float[] {x, y};
    }

    int offsetAt(float x, float y) {
        int line = (int) ((y + scrollY - pad()) / lineH);
        line = Math.max(0,
                Math.min(owner.lines.size() - 1, line));
        int col = Math.round(
                (x + scrollX - pad()) / charW);
        col = Math.max(0, Math.min(lineLength(line), col));
        return lineStartOffset(line) + col;
    }

    void selectWordAt(float x, float y) {
        String text = owner.text.selectableText();
        if (text.isEmpty()) return;
        int offset = Math.min(offsetAt(x, y),
                text.length() - 1);
        int from = offset;
        int to = offset;
        if (isWordChar(text.charAt(offset))) {
            while (from > 0
                    && isWordChar(text.charAt(from - 1))) {
                from--;
            }
            while (to < text.length()
                    && isWordChar(text.charAt(to))) {
                to++;
            }
        } else {
            // Fora de palavra: seleciona a linha inteira.
            from = text.lastIndexOf('\n', offset - 1) + 1;
            to = text.indexOf('\n', offset);
            if (to < 0) to = text.length();
            if (to <= from) {
                from = offset;
                to = offset + 1;
            }
        }
        owner.selStart = from;
        owner.selEnd = to;
        invalidate();
        owner.text.showSelectionBar();
    }

    private boolean isWordChar(char c) {
        return Character.isLetterOrDigit(c)
                || "_-./:~@".indexOf(c) >= 0;
    }

    @Override public boolean onTouchEvent(
            MotionEvent event) {
        return touch.onTouchEvent(event);
    }

    @Override public boolean onCheckIsTextEditor() {
        return LinuxTerminalInput.isTextEditor(owner);
    }

    @Override public InputConnection
            onCreateInputConnection(EditorInfo outAttrs) {
        if (!LinuxTerminalInput.isTextEditor(owner)) {
            return super.onCreateInputConnection(outAttrs);
        }
        return LinuxTerminalInput.create(owner, this,
                outAttrs);
    }

    @Override public boolean onKeyDown(int keyCode,
            KeyEvent event) {
        if (LinuxTerminalInput.onKeyDown(owner, keyCode,
                event)) {
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }
    private static int withAlpha(int color, int alpha) {
        return (alpha << 24) | (color & 0x00FFFFFF);
    }

    private static int blend(int color, int toward,
            float amount) {
        int r = (int) (((color >> 16) & 0xFF) * (1 - amount)
                + ((toward >> 16) & 0xFF) * amount);
        int g = (int) (((color >> 8) & 0xFF) * (1 - amount)
                + ((toward >> 8) & 0xFF) * amount);
        int b = (int) ((color & 0xFF) * (1 - amount)
                + (toward & 0xFF) * amount);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }
}
