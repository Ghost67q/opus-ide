package com.opus.ide.screens.project;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;

/**
 * Imagem com pinça para zoom, arrastar e toque duplo.
 * Desenha o bitmap já amostrado por quem chama: aqui só
 * a matriz de exibição muda, nenhum pixel novo é criado.
 */
public final class ZoomImageView extends View {

    private static final float MAX_SCALE = 8f;

    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Matrix matrix = new Matrix();
    private final ScaleGestureDetector scaleDetector;
    private final GestureDetector gestureDetector;
    private Bitmap bitmap;
    private float baseScale = 1f;
    private float scale = 1f;
    private float translateX;
    private float translateY;
    private boolean fitted;

    public ZoomImageView(Context context) {
        super(context);
        scaleDetector = new ScaleGestureDetector(context,
                new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                    @Override public boolean onScale(
                            ScaleGestureDetector detector) {
                        zoom(detector.getScaleFactor(),
                                detector.getFocusX(),
                                detector.getFocusY());
                        return true;
                    }
                });
        gestureDetector = new GestureDetector(context,
                new GestureDetector.SimpleOnGestureListener() {
                    @Override public boolean onDown(MotionEvent e) {
                        return true;
                    }

                    @Override public boolean onScroll(MotionEvent e1,
                            MotionEvent e2, float distanceX,
                            float distanceY) {
                        if (scale <= 1.01f) return false;
                        translateX -= distanceX;
                        translateY -= distanceY;
                        clampTranslation();
                        invalidate();
                        return true;
                    }

                    @Override public boolean onDoubleTap(MotionEvent e) {
                        if (scale > 1.01f) {
                            resetZoom();
                        } else {
                            zoom(2.5f, e.getX(), e.getY());
                        }
                        return true;
                    }
                });
    }

    public void setBitmap(Bitmap value) {
        bitmap = value;
        fitted = false;
        scale = 1f;
        translateX = 0f;
        translateY = 0f;
        requestLayout();
        invalidate();
    }

    @Override protected void onSizeChanged(int w, int h,
            int oldW, int oldH) {
        super.onSizeChanged(w, h, oldW, oldH);
        fitted = false;
    }

    private void fit() {
        if (bitmap == null || getWidth() == 0 || getHeight() == 0) {
            return;
        }
        baseScale = Math.min(
                (float) getWidth() / bitmap.getWidth(),
                (float) getHeight() / bitmap.getHeight());
        fitted = true;
        clampTranslation();
    }

    private void zoom(float factor, float focusX, float focusY) {
        if (bitmap == null) return;
        if (!fitted) fit();
        float target = Math.max(1f,
                Math.min(MAX_SCALE, scale * factor));
        float applied = target / scale;
        if (applied == 1f) return;
        // Mantém o ponto sob os dedos parado na tela.
        translateX = focusX - (focusX - translateX) * applied;
        translateY = focusY - (focusY - translateY) * applied;
        scale = target;
        if (scale <= 1.01f) {
            scale = 1f;
            translateX = 0f;
            translateY = 0f;
        }
        clampTranslation();
        invalidate();
    }

    private void resetZoom() {
        scale = 1f;
        translateX = 0f;
        translateY = 0f;
        invalidate();
    }

    /** Não deixa a imagem fugir da tela ao arrastar/ampliar. */
    private void clampTranslation() {
        if (bitmap == null || !fitted) return;
        float drawnW = bitmap.getWidth() * baseScale * scale;
        float drawnH = bitmap.getHeight() * baseScale * scale;
        float originX = (getWidth() - drawnW) / 2f;
        float originY = (getHeight() - drawnH) / 2f;
        translateX = clampAxis(translateX, originX, drawnW, getWidth());
        translateY = clampAxis(translateY, originY, drawnH, getHeight());
    }

    private float clampAxis(float translate, float origin,
                            float drawn, float view) {
        if (drawn <= view) return 0f;
        float min = view - drawn - origin;
        float max = -origin;
        return Math.max(min, Math.min(max, translate));
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (bitmap == null) return;
        if (!fitted) fit();
        float total = baseScale * scale;
        float originX = (getWidth() - bitmap.getWidth() * total) / 2f
                + translateX;
        float originY = (getHeight() - bitmap.getHeight() * total) / 2f
                + translateY;
        matrix.reset();
        matrix.postScale(total, total);
        matrix.postTranslate(originX, originY);
        canvas.drawBitmap(bitmap, matrix, paint);
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        boolean handled = scaleDetector.onTouchEvent(event);
        handled = gestureDetector.onTouchEvent(event) || handled;
        if (event.getActionMasked() == MotionEvent.ACTION_UP
                || event.getActionMasked()
                        == MotionEvent.ACTION_CANCEL) {
            performClick();
        }
        return handled || super.onTouchEvent(event);
    }

    @Override public boolean performClick() {
        super.performClick();
        return true;
    }
}
