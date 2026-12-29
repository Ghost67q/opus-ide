package com.opus.ui.components;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;
import com.opus.ui.theme.Theme;

/** Barra de progresso fina com gradiente do tema. Fração 0..1; -1 = indeterminado. */
public class OpusProgress extends View implements Theme.Aware {

    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float percent;
    private float phase;

    public OpusProgress(Context ctx) {
        super(ctx);
        applyTheme();
        setMinimumHeight(Theme.dp(ctx, 8));
    }

    public void setPercent(float value) {
        // -1 = indeterminado; qualquer outro valor fica em 0..1,
        // para a barra nunca estourar a largura.
        percent = value < 0 ? -1f : Math.max(0f, Math.min(1f, value));
        invalidate();
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec);
        // Altura fixa: nunca cresce nem estoura o cartão.
        setMeasuredDimension(width, Theme.dp(getContext(), 8));
    }

    @Override public void applyTheme() {
        track.setColor(Theme.SURFACE_3);
        invalidate();
    }

    @Override protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        // Para a animação indeterminada fora da tela.
        if (percent < 0) percent = 0;
    }

    public float getPercent() {
        return percent;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = Math.min(getHeight(), Theme.dp(getContext(), 8));
        float top = (getHeight() - h) / 2f;
        float r = h / 2f;
        canvas.save();
        canvas.clipRect(0, 0, w, getHeight());
        canvas.drawRoundRect(new RectF(0, top, w, top + h), r, r, track);
        if (w <= 0) return;

        fill.setShader(new LinearGradient(0, 0, w, 0,
                Theme.ACCENT, Theme.ACCENT_2, Shader.TileMode.CLAMP));

        if (percent < 0) {
            float seg = w * 0.35f;
            float left = phase * (w + seg) - seg;
            canvas.drawRoundRect(
                    new RectF(left, top, left + seg, top + h), r, r, fill);
            phase += 0.012f;
            if (phase > 1f) phase = 0f;
            if (isAttachedToWindow() && getVisibility() == VISIBLE) {
                postInvalidateDelayed(16);
            }
        } else {
            float p = Math.max(0f, Math.min(1f, percent));
            if (p > 0) {
                canvas.drawRoundRect(
                        new RectF(0, top, w * p, top + h), r, r, fill);
            }
        }
        canvas.restore();
    }
}
