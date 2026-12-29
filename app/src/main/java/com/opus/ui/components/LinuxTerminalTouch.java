package com.opus.ui.components;

import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.ViewConfiguration;

import com.opus.ui.theme.Theme;

/**
 * Gesto inteiro da superficie do terminal: rolagem nos
 * dois eixos, pinca de zoom e toque longo pra selecionar.
 * Um dono so: nenhum evento e repassado pra um pai rolar,
 * entao pinca nao entrega ponteiro invalido pra
 * ScrollView nenhum.
 */
final class LinuxTerminalTouch {

    private final LinuxTerminalView owner;
    private final LinuxTerminalSurface surface;

    LinuxTerminalTouch(LinuxTerminalView owner,
            LinuxTerminalSurface surface) {
        this.owner = owner;
        this.surface = surface;
    }

    // Gesto: um dono so (esta View). Pinca consome o
    // stream inteiro; ao soltar um dedo, o outro vira
    // ancora sem virar toque/rolagem fantasma.
    private VelocityTracker velocity;
    private int activePointer = -1;
    private float lastX;
    private float lastY;
    private float downX;
    private float downY;
    private long downAt;
    private boolean moved;
    private boolean longPressed;
    private boolean pinching;
    private boolean gestureConsumed;
    private float pinchDistance;
    private int dragHandle; // 0 nenhum, 1 inicio, 2 fim
    private final Runnable longPressRunnable =
            new Runnable() {
                @Override public void run() {
                    if (pinching || moved
                            || activePointer < 0) return;
                    longPressed = true;
                    surface.selectWordAt(downX, downY);
                    surface.performHapticFeedback(
                            HapticFeedbackConstants
                                    .LONG_PRESS);
                }
            };


    boolean onTouchEvent(
            MotionEvent event) {
        // O gesto inteiro e desta View: pai nenhum
        // intercepta no meio (nem pra rolar a tela).
        if (surface.getParent() != null) {
            surface.getParent().requestDisallowInterceptTouchEvent(
                    true);
        }
        int action = event.getActionMasked();
        switch (action) {
            case MotionEvent.ACTION_DOWN:
                return onDown(event);
            case MotionEvent.ACTION_POINTER_DOWN:
                return onPointerDown(event);
            case MotionEvent.ACTION_MOVE:
                return onMove(event);
            case MotionEvent.ACTION_POINTER_UP:
                return onPointerUp(event);
            case MotionEvent.ACTION_UP:
                return onUp(event, false);
            case MotionEvent.ACTION_CANCEL:
                return onUp(event, true);
            default:
                return true;
        }
    }

    boolean onDown(MotionEvent event) {
        surface.scroller.abortAnimation();
        activePointer = event.getPointerId(0);
        lastX = downX = event.getX(0);
        lastY = downY = event.getY(0);
        downAt = event.getEventTime();
        moved = false;
        longPressed = false;
        pinching = false;
        gestureConsumed = false;
        dragHandle = handleAt(downX, downY);
        owner.onTouchStart();
        if (velocity != null) velocity.recycle();
        velocity = VelocityTracker.obtain();
        velocity.addMovement(event);
        if (dragHandle == 0) {
            surface.postDelayed(longPressRunnable,
                    ViewConfiguration.getLongPressTimeout());
        }
        return true;
    }

    boolean onPointerDown(MotionEvent event) {
        surface.removeCallbacks(longPressRunnable);
        if (event.getPointerCount() >= 2) {
            // Pinca assume o stream: rolagem/selecao
            // param aqui e nenhum evento sai daqui.
            pinching = true;
            gestureConsumed = true;
            dragHandle = 0;
            pinchDistance = pointerDistance(event);
        }
        return true;
    }

    boolean onMove(MotionEvent event) {
        if (velocity != null) velocity.addMovement(event);
        if (pinching && event.getPointerCount() >= 2) {
            float distance = pointerDistance(event);
            if (pinchDistance > 0 && distance > 0) {
                owner.applyFont(owner.fontSp * distance
                        / pinchDistance, false);
            }
            pinchDistance = distance;
            return true;
        }
        int index = event.findPointerIndex(activePointer);
        if (index < 0) return true;
        float x = event.getX(index);
        float y = event.getY(index);
        float dx = x - lastX;
        float dy = y - lastY;
        if (!moved && Math.hypot(x - downX, y - downY)
                > ViewConfiguration.get(surface.getContext())
                        .getScaledTouchSlop()) {
            moved = true;
            surface.removeCallbacks(longPressRunnable);
        }
        if (dragHandle != 0) {
            int offset = surface.offsetAt(x, y);
            if (dragHandle == 1) {
                owner.selStart = Math.min(offset, owner.selEnd - 1);
            } else {
                owner.selEnd = Math.max(offset, owner.selStart + 1);
            }
            surface.invalidate();
            owner.text.positionSelectionBar();
        } else if (longPressed && owner.selStart >= 0) {
            // Arrastar depois do toque longo estende a
            // selecao a partir da palavra inicial.
            int offset = surface.offsetAt(x, y);
            owner.selEnd = Math.max(offset, owner.selStart + 1);
            surface.invalidate();
            owner.text.positionSelectionBar();
        } else if (moved && !longPressed) {
            surface.scrollX -= dx;
            surface.scrollY -= dy;
            surface.clampScroll();
            surface.invalidate();
            owner.text.positionSelectionBar();
        }
        lastX = x;
        lastY = y;
        return true;
    }

    boolean onPointerUp(MotionEvent event) {
        // Um dedo da pinca soltou: o que ficou vira
        // ancora silenciosa ate soltar tambem. Nada
        // de toque/rolagem fantasma, nada repassado.
        int upIndex = event.getActionIndex();
        int upId = event.getPointerId(upIndex);
        if (pinching) {
            owner.applyFont(owner.fontSp, true);
            if (event.getPointerCount() <= 2) {
                pinching = false;
            }
        }
        if (upId == activePointer) {
            activePointer = -1;
            for (int i = 0; i < event.getPointerCount();
                    i++) {
                if (i != upIndex) {
                    activePointer = event.getPointerId(i);
                    lastX = event.getX(i);
                    lastY = event.getY(i);
                    break;
                }
            }
        }
        gestureConsumed = true;
        moved = true;
        surface.removeCallbacks(longPressRunnable);
        return true;
    }

    boolean onUp(MotionEvent event,
            boolean cancelled) {
        surface.removeCallbacks(longPressRunnable);
        boolean wasPinching = pinching;
        pinching = false;
        activePointer = -1;
        dragHandle = 0;
        if (!cancelled && !wasPinching
                && !gestureConsumed && !moved
                && !longPressed
                && event.getEventTime() - downAt < 400) {
            // Toque curto: com selecao, limpa; sem
            // selecao, abre o teclado pra digitar.
            if (owner.selStart >= 0) {
                owner.text.hideSelection();
            } else if (owner.inputEnabled) {
                owner.focusTerminal();
            }
        } else if (!cancelled && moved && !longPressed
                && velocity != null) {
            velocity.computeCurrentVelocity(1000);
            int vx = (int) -velocity.getXVelocity();
            int vy = (int) -velocity.getYVelocity();
            int min = ViewConfiguration.get(surface.getContext())
                    .getScaledMinimumFlingVelocity();
            if (Math.abs(vx) > min || Math.abs(vy) > min) {
                surface.scroller.fling((int) surface.scrollX, (int) surface.scrollY,
                        vx, vy, 0,
                        (int) Math.max(0, surface.contentWidth()
                                - surface.getWidth()),
                        0, (int) Math.max(0, surface.contentHeight()
                                - surface.getHeight()));
                surface.postInvalidateOnAnimation();
            }
        }
        if (velocity != null) {
            velocity.recycle();
            velocity = null;
        }
        owner.onTouchEnd();
        return true;
    }

    private float pointerDistance(MotionEvent event) {
        if (event.getPointerCount() < 2) return 0;
        return (float) Math.hypot(
                event.getX(0) - event.getX(1),
                event.getY(0) - event.getY(1));
    }

    private int handleAt(float x, float y) {
        if (owner.selStart < 0 || owner.selEnd <= owner.selStart) return 0;
        float radius = Theme.dp(surface.getContext(), 28);
        float[] start = surface.pointForOffset(owner.selStart);
        float[] end = surface.pointForOffset(owner.selEnd);
        float sx = start[0] - surface.getLeft()
                + owner.getPaddingLeft();
        float sy = start[1] - surface.getTop()
                + owner.getPaddingTop();
        float ex = end[0] - surface.getLeft()
                + owner.getPaddingLeft();
        float ey = end[1] - surface.getTop()
                + owner.getPaddingTop()
                + surface.lineH;
        if (Math.hypot(x - sx, y - sy) <= radius) return 1;
        if (Math.hypot(x - ex, y - ey) <= radius) return 2;
        return 0;
    }

}
