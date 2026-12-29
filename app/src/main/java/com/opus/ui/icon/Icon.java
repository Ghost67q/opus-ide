package com.opus.ui.icon;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.RectF;
import android.view.View;

import com.opus.ui.theme.Theme;

/**
 * Ícone por nome (Iconify/Lucide, baixado em runtime),
 * adaptado ao sistema de tema da ui-lib: a view guarda o
 * PAPEL de cor (Theme.ROLE_*), não a cor congelada. O
 * bitmap é branco e o tingimento acontece no desenho,
 * então trocar o tema só repinta (applyTheme), sem baixar
 * nem renderizar de novo.
 */
public class Icon extends View implements Theme.Aware {

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG
            | Paint.FILTER_BITMAP_FLAG);
    private String name;
    private Bitmap bitmap;
    private int tintRole = Theme.ROLE_TEXT;
    private int tintColor;
    private boolean hasTintColor;
    private final int sizePx;

    public Icon(Context context, String name, float sizeDp) {
        this(context, name, sizeDp, Theme.ROLE_TEXT);
    }

    public Icon(Context context, String name, float sizeDp,
                int tintRole) {
        super(context);
        this.tintRole = tintRole;
        sizePx = Theme.dp(context, sizeDp);
        setMinimumWidth(sizePx);
        setMinimumHeight(sizePx);
        setName(name);
    }

    /** Troca o ícone (ex.: plus/minus) reusando a view. */
    public void setName(String name) {
        this.name = name;
        bitmap = null;
        invalidate();
        if (name == null) return;
        final String requested = name;
        Icons.load(getContext(), name, new Icons.Callback() {
            @Override public void onIcon(Bitmap loaded) {
                if (!requested.equals(Icon.this.name)) return;
                bitmap = loaded;
                invalidate();
            }
        });
    }

    public String getName() { return name; }

    /** Cor pelo papel do tema (repinta ao trocar o tema). */
    public Icon setTintRole(int role) {
        tintRole = role;
        hasTintColor = false;
        invalidate();
        return this;
    }

    /** Cor fixa, fora do tema (uso raro). */
    public Icon setTintColor(int color) {
        tintColor = color;
        hasTintColor = true;
        invalidate();
        return this;
    }

    @Override public void applyTheme() {
        invalidate();
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        // Quadrado no tamanho pedido: pai largo (MATCH_PARENT
        // de LinearLayout vertical) não estica o ícone.
        int size = sizePx;
        if (MeasureSpec.getMode(widthSpec) == MeasureSpec.EXACTLY) {
            size = Math.min(size, MeasureSpec.getSize(widthSpec));
        }
        if (MeasureSpec.getMode(heightSpec) == MeasureSpec.EXACTLY) {
            size = Math.min(size, MeasureSpec.getSize(heightSpec));
        }
        setMeasuredDimension(size, size);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (bitmap == null) return;
        int color = hasTintColor ? tintColor
                : Theme.colorForRole(tintRole);
        paint.setColorFilter(new PorterDuffColorFilter(
                color, PorterDuff.Mode.SRC_IN));
        int side = Math.min(getWidth(), getHeight());
        float left = (getWidth() - side) / 2f;
        float top = (getHeight() - side) / 2f;
        canvas.drawBitmap(bitmap, null,
                new RectF(left, top, left + side, top + side), paint);
    }
}
