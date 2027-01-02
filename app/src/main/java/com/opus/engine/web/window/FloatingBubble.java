package com.opus.engine.web.window;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import java.util.Locale;

import com.opus.ui.theme.Theme;

/**
 * Botao flutuante com o favicon do site atual. Toque reabre a janela;
 * arrastar move o botao. Criado uma vez e so mostrado quando minimizado.
 */
public final class FloatingBubble {

    public interface Listener {
        void onTap();
    }

    public static final int SIZE_DP = 56;
    private static final int ICON_PADDING_DP = 10;

    private final Context context;
    private final WindowManager windowManager;
    private final Listener listener;
    private final int size;
    private final int slop;
    private final FrameLayout container;
    private final ImageView icon;
    private final TextView letter;
    private final WindowManager.LayoutParams params;

    private boolean attached;
    private boolean dragging;
    private float downRawX;
    private float downRawY;
    private int downX;
    private int downY;

    public FloatingBubble(Context context, WindowManager windowManager,
                          int x, int y, Listener listener) {
        this.context = context;
        this.windowManager = windowManager;
        this.listener = listener;
        this.size = Theme.dp(context, SIZE_DP);
        this.slop = ViewConfiguration.get(context).getScaledTouchSlop();

        GradientDrawable ring = new GradientDrawable();
        ring.setShape(GradientDrawable.OVAL);
        ring.setColor(Theme.SURFACE);

        container = new FrameLayout(context);
        container.setBackground(ring);
        container.setElevation(Theme.dp(context, 6));
        container.setClipToOutline(true);
        container.setContentDescription("Abrir WebView");

        icon = new ImageView(context);
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int pad = Theme.dp(context, ICON_PADDING_DP);
        icon.setPadding(pad, pad, pad, pad);
        icon.setVisibility(View.GONE);
        container.addView(icon, new FrameLayout.LayoutParams(size, size));

        letter = new TextView(context);
        letter.setGravity(Gravity.CENTER);
        letter.setTextColor(Color.WHITE);
        letter.setTextSize(20);
        container.addView(letter, new FrameLayout.LayoutParams(size, size));

        container.setOnTouchListener((v, event) -> onTouch(event));

        params = new WindowManager.LayoutParams(
                size, size,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.START;
        params.x = x;
        params.y = y;
    }

    private boolean onTouch(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downRawX = event.getRawX();
                downRawY = event.getRawY();
                downX = params.x;
                downY = params.y;
                dragging = false;
                return true;
            case MotionEvent.ACTION_MOVE:
                float dx = event.getRawX() - downRawX;
                float dy = event.getRawY() - downRawY;
                if (!dragging && (Math.abs(dx) > slop || Math.abs(dy) > slop)) {
                    dragging = true;
                }
                if (dragging) {
                    moveTo(downX + (int) dx, downY + (int) dy);
                }
                return true;
            case MotionEvent.ACTION_UP:
                if (!dragging) {
                    listener.onTap();
                }
                dragging = false;
                return true;
            case MotionEvent.ACTION_CANCEL:
                dragging = false;
                return true;
            default:
                return false;
        }
    }

    private void moveTo(int x, int y) {
        DisplayMetrics metrics = context.getResources().getDisplayMetrics();
        int maxX = Math.max(0, metrics.widthPixels - size);
        int maxY = Math.max(0, metrics.heightPixels - size);
        params.x = Math.min(Math.max(0, x), maxX);
        params.y = Math.min(Math.max(0, y), maxY);
        if (attached) {
            windowManager.updateViewLayout(container, params);
        }
    }

    /** Mostra o botao. Idempotente. */
    public void show() {
        if (attached) {
            return;
        }
        windowManager.addView(container, params);
        attached = true;
    }

    /** Remove o botao da tela. Idempotente. */
    public void hide() {
        if (!attached) {
            return;
        }
        try {
            windowManager.removeView(container);
        } catch (RuntimeException ignored) {
            // Ja removido pelo sistema.
        }
        attached = false;
    }

    public boolean isShown() {
        return attached;
    }

    public int x() {
        return params.x;
    }

    public int y() {
        return params.y;
    }

    /** Atualiza o icone. Sem favicon, mostra a inicial do host. */
    public void setIcon(Bitmap bitmap, String host) {
        if (bitmap != null) {
            icon.setImageBitmap(bitmap);
            icon.setVisibility(View.VISIBLE);
            letter.setVisibility(View.GONE);
        } else {
            icon.setImageDrawable(null);
            icon.setVisibility(View.GONE);
            letter.setText(initialOf(host));
            letter.setVisibility(View.VISIBLE);
        }
    }

    static String initialOf(String host) {
        String value = host == null ? "" : host;
        if (value.startsWith("www.")) {
            value = value.substring(4);
        }
        return value.isEmpty()
                ? "?"
                : value.substring(0, 1).toUpperCase(Locale.ROOT);
    }
}
