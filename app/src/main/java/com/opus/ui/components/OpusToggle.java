package com.opus.ui.components;

import com.opus.ui.core.I18n;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.view.accessibility.AccessibilityNodeInfo;
import com.opus.ui.theme.DesignTokens;
import com.opus.ui.theme.Theme;

/**
 * Interruptor desenhado da Opus IDE (substitui o Switch do sistema,
 * que muda de cara a cada fabricante): trilho arredondado, botão
 * deslizante animado, sombra sutil e cores do tema atual.
 * Alvo de toque de 48dp mesmo com o trilho visual menor.
 */
public class OpusToggle extends View implements Theme.Aware {

    public interface OnCheckedChangeListener {
        void onCheckedChanged(OpusToggle toggle, boolean checked);
    }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF track = new RectF();
    private boolean checked;
    private float fraction; // 0 = desligado, 1 = ligado (animado)
    private ValueAnimator animator;
    private OnCheckedChangeListener listener;

    public OpusToggle(Context ctx) {
        super(ctx);
        setClickable(true);
        setFocusable(true);
        setContentDescription(I18n.t("s_ui_switch"));
        setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                setChecked(!checked, true);
            }
        });
    }

    public boolean isChecked() {
        return checked;
    }

    public void setChecked(boolean value) {
        setChecked(value, true);
    }

    /** Sem disparar o listener (ex.: ao montar a tela). */
    public void setCheckedSilently(boolean value) {
        checked = value;
        cancelAnimator();
        fraction = value ? 1f : 0f;
        invalidate();
    }

    public void setChecked(boolean value, boolean notify) {
        if (checked == value && fraction == (value ? 1f : 0f)) return;
        checked = value;
        animateTo(value ? 1f : 0f);
        if (notify && listener != null) {
            listener.onCheckedChanged(this, value);
        }
    }

    public void setOnCheckedChangeListener(OnCheckedChangeListener listener) {
        this.listener = listener;
    }

    @Override
    public void applyTheme() {
        invalidate();
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int width = Theme.dp(getContext(),
                Math.max(DesignTokens.TOUCH_MIN, DesignTokens.TOGGLE_TRACK_W));
        int height = Theme.dp(getContext(), DesignTokens.TOUCH_MIN);
        setMeasuredDimension(
                resolveSize(width, widthSpec),
                resolveSize(height, heightSpec));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        Context ctx = getContext();
        float trackW = Theme.dp(ctx, DesignTokens.TOGGLE_TRACK_W);
        float trackH = Theme.dp(ctx, DesignTokens.TOGGLE_TRACK_H);
        float left = (getWidth() - trackW) / 2f;
        float top = (getHeight() - trackH) / 2f;
        track.set(left, top, left + trackW, top + trackH);

        int offColor = Theme.isLight() ? Theme.SURFACE_3 : Theme.SURFACE_3;
        int onColor = Theme.SUCCESS;
        int trackColor = DesignTokens.blend(offColor, onColor, fraction);
        if (!isEnabled()) trackColor = DesignTokens.disabled(trackColor);
        if (isPressed()) trackColor = DesignTokens.pressed(trackColor);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(trackColor);
        canvas.drawRoundRect(track, trackH / 2f, trackH / 2f, paint);

        float thumb = Theme.dp(ctx, DesignTokens.TOGGLE_THUMB);
        float inset = (trackH - thumb) / 2f;
        float travel = trackW - thumb - inset * 2f;
        // Ao pressionar, o botão estica um pouco (feedback tátil visual).
        float stretch = isPressed() ? Theme.dp(ctx, 3) : 0f;
        float thumbLeft = left + inset + travel * fraction
                - (checked ? stretch : 0f);
        RectF thumbRect = new RectF(thumbLeft, top + inset,
                thumbLeft + thumb + stretch, top + inset + thumb);
        paint.setColor(0xFFFFFFFF);
        if (!isEnabled()) paint.setColor(DesignTokens.disabled(0xFFFFFFFF));
        paint.setShadowLayer(Theme.dp(ctx, 2), 0, Theme.dp(ctx, 1),
                DesignTokens.withAlpha(0xFF000000, 0.25f));
        canvas.drawRoundRect(thumbRect, thumb / 2f, thumb / 2f, paint);
        paint.clearShadowLayer();
    }

    @Override
    public void setPressed(boolean pressed) {
        super.setPressed(pressed);
        invalidate();
    }

    @Override
    public void setEnabled(boolean enabled) {
        super.setEnabled(enabled);
        setAlpha(enabled ? 1f : 0.55f);
        invalidate();
    }

    @Override
    public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        info.setClassName("android.widget.Switch");
        info.setCheckable(true);
        info.setChecked(checked);
    }

    private void animateTo(float target) {
        cancelAnimator();
        animator = ValueAnimator.ofFloat(fraction, target);
        animator.setDuration(DesignTokens.MOTION_NORMAL);
        animator.setInterpolator(new DecelerateInterpolator());
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator animation) {
                fraction = (Float) animation.getAnimatedValue();
                invalidate();
            }
        });
        animator.start();
    }

    private void cancelAnimator() {
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        cancelAnimator();
        fraction = checked ? 1f : 0f;
        super.onDetachedFromWindow();
    }
}
