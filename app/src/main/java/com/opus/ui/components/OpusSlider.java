package com.opus.ui.components;

import com.opus.ui.core.I18n;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.MotionEvent;
import android.view.View;
import com.opus.ui.theme.Theme;

/**
 * Slider próprio da ui-lib (sem AndroidX): trilha, preenchimento
 * na cor de destaque e bolinha arrastável, com passos discretos.
 * Avisa mudança durante o arrasto e confirma ao soltar.
 */
public final class OpusSlider extends View implements Theme.Aware {

    public interface Listener {
        void onSlide(int value);
        void onRelease(int value);
    }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int min;
    private int max;
    private int step;
    private int value;
    private int tintRole = Theme.ROLE_ACCENT;
    private Listener listener;

    /** Cor do preenchimento/bolinha por papel do tema. */
    public void setTintRole(int role) {
        tintRole = role;
        invalidate();
    }

    public OpusSlider(Context ctx, int min, int max, int step, int value) {
        super(ctx);
        this.min = min;
        this.max = max;
        this.step = Math.max(1, step);
        this.value = clamp(value);
        setMinimumHeight(Theme.dp(ctx, 48));
        setContentDescription(I18n.t("s_ui_slider"));
    }

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    public int value() {
        return value;
    }

    private int clamp(int v) {
        int snapped = min + Math.round((v - min) / (float) step) * step;
        return Math.max(min, Math.min(max, snapped));
    }

    private float fraction() {
        return max == min ? 0f : (value - min) / (float) (max - min);
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec);
        setMeasuredDimension(width, Theme.dp(getContext(), 48));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float pad = Theme.dp(getContext(), 14);
        float cy = getHeight() / 2f;
        float trackH = Theme.dp(getContext(), 6);
        float left = pad;
        float right = getWidth() - pad;
        float thumbX = left + (right - left) * fraction();
        paint.setColor(Theme.SURFACE_3);
        canvas.drawRoundRect(left, cy - trackH / 2, right, cy + trackH / 2,
                trackH / 2, trackH / 2, paint);
        paint.setColor(Theme.colorForRole(tintRole));
        canvas.drawRoundRect(left, cy - trackH / 2, thumbX, cy + trackH / 2,
                trackH / 2, trackH / 2, paint);
        paint.setColor(Theme.SURFACE);
        canvas.drawCircle(thumbX, cy, Theme.dp(getContext(), 13), paint);
        paint.setColor(Theme.colorForRole(tintRole));
        canvas.drawCircle(thumbX, cy, Theme.dp(getContext(), 9), paint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        float pad = Theme.dp(getContext(), 14);
        float left = pad;
        float right = Math.max(left + 1, getWidth() - pad);
        float f = (event.getX() - left) / (right - left);
        int newValue = clamp(min + Math.round(f * (max - min)));
        switch (event.getAction()) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_MOVE:
                getParent().requestDisallowInterceptTouchEvent(true);
                if (newValue != value) {
                    value = newValue;
                    invalidate();
                    if (listener != null) listener.onSlide(value);
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                value = newValue;
                invalidate();
                if (listener != null) listener.onRelease(value);
                performClick();
                return true;
            default:
                return super.onTouchEvent(event);
        }
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }

    @Override
    public void applyTheme() {
        invalidate();
    }
}
