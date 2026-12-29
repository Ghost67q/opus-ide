package com.opus.ui.components;

import android.content.Context;
import android.view.MotionEvent;
import android.widget.ScrollView;

/**
 * Trava de direcao: ScrollView (vertical) e
 * HorizontalScrollView (lateral) aninhados disputam o
 * gesto; sem trava, arrasto lateral com um pouco de
 * diagonal era interceptado pelo vertical (ele checa
 * primeiro) e o lateral morria/travava. Cada um so
 * intercepta quando o eixo dele domina o gesto.
 */
final class ConsoleScrollView extends ScrollView {
    private float downX;
    private float downY;
    ConsoleScrollView(Context ctx) { super(ctx); }
    @Override public boolean onInterceptTouchEvent(
            MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            downX = event.getX();
            downY = event.getY();
            return super.onInterceptTouchEvent(event);
        }
        if (action == MotionEvent.ACTION_MOVE) {
            float dx = Math.abs(event.getX() - downX);
            float dy = Math.abs(event.getY() - downY);
            int slop = android.view.ViewConfiguration
                    .get(getContext()).getScaledTouchSlop();
            if (dy > slop && dy > dx) return true;
            return false;
        }
        return super.onInterceptTouchEvent(event);
    }
}

final class ConsoleHScrollView
        extends android.widget.HorizontalScrollView {
    private float downX;
    private float downY;
    ConsoleHScrollView(Context ctx) { super(ctx); }
    @Override public boolean onInterceptTouchEvent(
            MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            downX = event.getX();
            downY = event.getY();
            return super.onInterceptTouchEvent(event);
        }
        if (action == MotionEvent.ACTION_MOVE) {
            float dx = Math.abs(event.getX() - downX);
            float dy = Math.abs(event.getY() - downY);
            int slop = android.view.ViewConfiguration
                    .get(getContext()).getScaledTouchSlop();
            if (dx > slop && dx >= dy) return true;
            return false;
        }
        return super.onInterceptTouchEvent(event);
    }
}
