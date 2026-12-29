package com.opus.ui.components;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.TextView;
import com.opus.ui.theme.DesignTokens;
import com.opus.ui.theme.Theme;

/**
 * Lista de botões agrupados (segmented control) da Opus IDE:
 * trilho único arredondado, indicador que desliza até a opção
 * escolhida e alvo de toque de 48dp.
 *
 * O rótulo da opção é sempre legível: a fonte encolhe conforme
 * a quantidade de opções e, quando não cabe numa linha só
 * (ex.: 6 opções de otimização, "O2 recomendada"), as opções
 * quebram em 2+ linhas de grade e o rótulo pode ocupar até
 * 2 linhas dentro do segmento. Nunca ellipsis em opção.
 * Reutilizável em qualquer tela via UiRows.segmented(...).
 */
public class OpusSegmented extends ViewGroup implements Theme.Aware {

    public interface OnSelectionListener {
        void onSelected(int index, String label);
    }

    private static final float MAX_TEXT_SP = DesignTokens.TYPE_BODY_SMALL;
    private static final float MIN_TEXT_SP = 11.5f;
    private static final int SEG_PAD_DP = 4;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint measurePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF indicator = new RectF();
    private final RectF indicatorFrom = new RectF();
    private final RectF indicatorTo = new RectF();
    private String[] labels = new String[0];
    private int selectedIndex;
    private int columns = 1;
    private int rows = 1;
    private int rowHeight;
    private float textSp = MAX_TEXT_SP;
    private ValueAnimator animator;
    private OnSelectionListener listener;

    public OpusSegmented(Context ctx) {
        super(ctx);
        setWillNotDraw(false);
        int pad = Theme.dp(ctx, 3);
        setPadding(pad, pad, pad, pad);
        setMinimumHeight(Theme.dp(ctx, DesignTokens.SEGMENTED_HEIGHT));
        measurePaint.setTypeface(Theme.font(true));
    }

    public OpusSegmented(Context ctx, String[] labels, int selectedIndex,
                         OnSelectionListener listener) {
        this(ctx);
        this.listener = listener;
        setLabels(labels, selectedIndex);
    }

    public void setOnSelectionListener(OnSelectionListener listener) {
        this.listener = listener;
    }

    public void setLabels(String[] labels, int selectedIndex) {
        this.labels = labels == null ? new String[0] : labels;
        this.selectedIndex = clampIndex(selectedIndex);
        cancelAnimator();
        indicator.setEmpty();
        rebuildSegments();
        requestLayout();
        invalidate();
    }

    public int getSelectedIndex() {
        return selectedIndex;
    }

    public String getSelectedLabel() {
        return labels.length == 0 ? "" : labels[selectedIndex];
    }

    public void setSelectedIndex(int index, boolean animate) {
        int target = clampIndex(index);
        if (target == selectedIndex && !indicator.isEmpty()
                && indicator.equals(segmentRect(target))) return;
        selectedIndex = target;
        paintLabels();
        RectF dest = segmentRect(target);
        if (animate && !indicator.isEmpty() && !dest.isEmpty()) {
            animateIndicatorTo(dest);
        } else {
            cancelAnimator();
            indicator.set(dest);
            invalidate();
        }
    }

    @Override
    public void applyTheme() {
        paintLabels();
        invalidate();
    }

    private int clampIndex(int index) {
        if (labels.length == 0) return 0;
        return Math.max(0, Math.min(labels.length - 1, index));
    }

    private void rebuildSegments() {
        removeAllViews();
        Context ctx = getContext();
        int padH = Theme.dp(ctx, SEG_PAD_DP);
        for (int i = 0; i < labels.length; i++) {
            final int index = i;
            TextView segment = new TextView(ctx);
            segment.setText(labels[i]);
            segment.setTextSize(Theme.sp(textSp));
            segment.setTypeface(Theme.font(true));
            segment.setGravity(Gravity.CENTER);
            // Sem ellipsis: rótulo curto sempre inteiro, quebrando
            // em até 2 linhas quando a opção é uma frase curta.
            segment.setSingleLine(false);
            segment.setMaxLines(2);
            segment.setEllipsize(null);
            segment.setIncludeFontPadding(false);
            segment.setLineSpacing(0, 1.05f);
            segment.setClickable(true);
            segment.setFocusable(true);
            segment.setContentDescription(labels[i]);
            segment.setPadding(padH, Theme.dp(ctx, 4),
                    padH, Theme.dp(ctx, 4));
            segment.setOnClickListener(new OnClickListener() {
                @Override public void onClick(View v) {
                    boolean changed = index != selectedIndex;
                    setSelectedIndex(index, true);
                    if (changed && listener != null) {
                        listener.onSelected(index, labels[index]);
                    }
                }
            });
            addView(segment, new LayoutParams(
                    LayoutParams.WRAP_CONTENT,
                    LayoutParams.WRAP_CONTENT));
        }
        paintLabels();
    }

    private void paintLabels() {
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (child instanceof TextView) {
                boolean selected = i == selectedIndex;
                ((TextView) child).setTextColor(
                        selected ? Theme.TEXT : Theme.MUTED);
                child.setSelected(selected);
            }
        }
    }

    // ---------- medida: fonte e colunas conforme o espaço ----------

    /** Largura do maior pedaço indivisível (palavra) dos rótulos. */
    private float longestWordWidth(float sp) {
        Context ctx = getContext();
        float px = sp * Theme.uiScale()
                * ctx.getResources().getDisplayMetrics().scaledDensity;
        measurePaint.setTextSize(px);
        float max = 0;
        for (String label : labels) {
            if (label == null) continue;
            for (String word : label.split("\\s+")) {
                max = Math.max(max, measurePaint.measureText(word));
            }
        }
        return max;
    }

    /** Largura do maior rótulo inteiro numa linha só. */
    private float longestLabelWidth(float sp) {
        Context ctx = getContext();
        float px = sp * Theme.uiScale()
                * ctx.getResources().getDisplayMetrics().scaledDensity;
        measurePaint.setTextSize(px);
        float max = 0;
        for (String label : labels) {
            if (label == null) continue;
            max = Math.max(max, measurePaint.measureText(label));
        }
        return max;
    }

    /**
     * Escolhe colunas/fonte: prefere uma linha só encolhendo a
     * fonte até o mínimo legível; se nem assim couber, quebra
     * em grade (rótulo em até 2 linhas) em vez de truncar.
     */
    private void plan(int availWidth) {
        int n = Math.max(1, labels.length);
        int padH = Theme.dp(getContext(), SEG_PAD_DP) * 2;
        // 1) Uma linha: maior fonte que faz o maior rótulo caber.
        for (float sp = MAX_TEXT_SP; sp >= MIN_TEXT_SP; sp -= 0.5f) {
            float need = longestLabelWidth(sp) + padH;
            if (need * n <= availWidth) {
                columns = n;
                textSp = sp;
                rows = 1;
                rowHeight = rowHeightFor(false);
                return;
            }
        }
        // 2) Grade: menos linhas possível com a maior palavra
        //    cabendo (rótulo quebra entre palavras, até 2 linhas).
        //    1 linha com rótulo em 2 linhas vem antes de 2 linhas
        //    de grade; linhas equilibradas (6 opções = 3+3).
        for (int r = 1; r <= n; r++) {
            int cols = (n + r - 1) / r;
            if (r > 1 && cols < 2) break;
            for (float sp = MAX_TEXT_SP; sp >= MIN_TEXT_SP; sp -= 0.5f) {
                float need = longestWordWidth(sp) + padH;
                if (need * cols <= availWidth) {
                    columns = cols;
                    rows = r;
                    textSp = sp;
                    rowHeight = rowHeightFor(
                            needsTwoLines(availWidth));
                    return;
                }
            }
        }
        // 3) Estreito demais: 1 coluna, fonte mínima.
        columns = 1;
        rows = n;
        textSp = MIN_TEXT_SP;
        rowHeight = rowHeightFor(true);
    }

    private boolean needsTwoLines(int availWidth) {
        float segW = (float) availWidth / Math.max(1, columns);
        int padH = Theme.dp(getContext(), SEG_PAD_DP) * 2;
        return longestLabelWidth(textSp) + padH > segW;
    }

    private int rowHeightFor(boolean twoLines) {
        int base = DesignTokens.SEGMENTED_HEIGHT - 6;
        if (twoLines) base += 16;
        return Theme.dp(getContext(), base);
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int widthMode = MeasureSpec.getMode(widthSpec);
        int widthSize = MeasureSpec.getSize(widthSpec);
        int avail;
        if (widthMode == MeasureSpec.UNSPECIFIED || widthSize <= 0) {
            avail = getContext().getResources()
                    .getDisplayMetrics().widthPixels
                    - Theme.dp(getContext(), 72);
        } else {
            avail = widthSize - getPaddingLeft() - getPaddingRight();
        }
        plan(Math.max(1, avail));
        // Aplica a fonte planejada (só quando muda, sem loop).
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (child instanceof TextView) {
                float want = Theme.sp(textSp)
                        * getContext().getResources()
                                .getDisplayMetrics().scaledDensity;
                if (Math.abs(((TextView) child).getTextSize()
                        - want) > 0.5f) {
                    ((TextView) child).setTextSize(Theme.sp(textSp));
                }
            }
        }
        int contentW = avail;
        int segW = contentW / Math.max(1, columns);
        for (int i = 0; i < getChildCount(); i++) {
            getChildAt(i).measure(
                    MeasureSpec.makeMeasureSpec(segW,
                            MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(rowHeight,
                            MeasureSpec.EXACTLY));
        }
        int height = getPaddingTop() + getPaddingBottom()
                + rows * rowHeight;
        height = Math.max(height, getSuggestedMinimumHeight());
        setMeasuredDimension(
                resolveSize(widthSize > 0 ? widthSize : contentW
                        + getPaddingLeft() + getPaddingRight(),
                        widthSpec),
                resolveSize(height, heightSpec));
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int contentW = getWidth() - getPaddingLeft()
                - getPaddingRight();
        int n = getChildCount();
        for (int i = 0; i < n; i++) {
            int row = i / Math.max(1, columns);
            int col = i % Math.max(1, columns);
            int inRow = Math.min(columns, n - row * columns);
            // Última linha com menos opções estica pra largura toda.
            int segW = contentW / Math.max(1, inRow);
            int left = getPaddingLeft() + col * segW;
            int right = col == inRow - 1
                    ? getPaddingLeft() + contentW : left + segW;
            int top = getPaddingTop() + row * rowHeight;
            getChildAt(i).layout(left, top, right, top + rowHeight);
        }
        if (animator == null) {
            indicator.set(segmentRect(selectedIndex));
        }
    }

    private RectF segmentRect(int index) {
        if (index < 0 || index >= getChildCount()) return new RectF();
        View child = getChildAt(index);
        if (child.getWidth() == 0) return new RectF();
        return new RectF(child.getLeft(), child.getTop(),
                child.getRight(), child.getBottom());
    }

    @Override
    protected void onDraw(Canvas canvas) {
        Context ctx = getContext();
        float radius = Theme.dp(ctx, DesignTokens.RADIUS_MD);
        // Trilho
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Theme.SURFACE_2);
        canvas.drawRoundRect(new RectF(0, 0, getWidth(), getHeight()),
                radius, radius, paint);
        // Indicador deslizante da opção escolhida
        if (!indicator.isEmpty()) {
            paint.setColor(Theme.SELECTED);
            paint.setShadowLayer(Theme.dp(ctx, 2), 0, Theme.dp(ctx, 1),
                    DesignTokens.withAlpha(0xFF000000,
                            Theme.isLight() ? 0.14f : 0.35f));
            float inset = Theme.dp(ctx, 3);
            canvas.drawRoundRect(indicator,
                    radius - inset, radius - inset, paint);
            paint.clearShadowLayer();
        }
        super.onDraw(canvas);
    }

    private void animateIndicatorTo(RectF dest) {
        cancelAnimator();
        indicatorFrom.set(indicator);
        indicatorTo.set(dest);
        animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(DesignTokens.MOTION_NORMAL);
        animator.setInterpolator(new DecelerateInterpolator());
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator animation) {
                float f = (Float) animation.getAnimatedValue();
                indicator.set(
                        indicatorFrom.left
                                + (indicatorTo.left
                                        - indicatorFrom.left) * f,
                        indicatorFrom.top
                                + (indicatorTo.top
                                        - indicatorFrom.top) * f,
                        indicatorFrom.right
                                + (indicatorTo.right
                                        - indicatorFrom.right) * f,
                        indicatorFrom.bottom
                                + (indicatorTo.bottom
                                        - indicatorFrom.bottom) * f);
                invalidate();
            }
        });
        animator.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(
                    android.animation.Animator animation) {
                animator = null;
                indicator.set(indicatorTo);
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
        indicator.set(segmentRect(selectedIndex));
        super.onDetachedFromWindow();
    }
}
