package com.opus.ui.components;

import com.opus.ui.core.I18n;

import android.app.Activity;
import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;
import com.opus.ui.theme.Theme;
import com.opus.ui.theme.DesignTokens;

/**
 * Aviso limpo da Opus (substitui o Toast do Android em toda a IDE):
 * faixa arredondada na parte inferior da tela, no tema da IDE,
 * com entrada/saída suaves e dispensa automática ou por toque.
 * Avisos seguidos substituem o anterior, sem empilhar.
 */
public final class OpusNotice {

    private static TextView current;
    private static final Handler HANDLER = new Handler(Looper.getMainLooper());
    private static Runnable dismissTask;

    private OpusNotice() {}

    public static void show(Context ctx, String message) {
        if (ctx == null) return;
        final String text = message == null || message.isEmpty()
                ? I18n.t("s_ui_something_went_wrong") : message;
        if (Looper.myLooper() != Looper.getMainLooper()) {
            HANDLER.post(new Runnable() {
                @Override public void run() { show(ctx, text); }
            });
            return;
        }
        Activity activity = ctx instanceof Activity ? (Activity) ctx : null;
        if (activity == null || activity.isFinishing()) return;
        try {
            ViewGroup decor = (ViewGroup) activity.getWindow().getDecorView();
            dismissNow(decor);
            TextView view = new TextView(activity);
            view.setText(text);
            view.setTextSize(14);
            view.setTextColor(Theme.TEXT);
            view.setGravity(Gravity.CENTER);
            int padH = Theme.dp(activity, 18);
            int padV = Theme.dp(activity, 12);
            view.setPadding(padH, padV, padH, padV);
            GradientDrawable bg = new GradientDrawable();
            int alpha = Math.max(0, Math.min(255,
                    Theme.glassOpacity * 255 / 100));
            bg.setColor((alpha << 24) | (Theme.SURFACE & 0x00FFFFFF));
            bg.setCornerRadius(Theme.dp(activity, 999));
            bg.setStroke(Theme.dp(activity, 1), Theme.STROKE);
            view.setBackground(bg);
            view.setElevation(Theme.dp(activity, DesignTokens.ELEVATION_FLOATING));
            view.setAlpha(0f);
            view.setTranslationY(Theme.dp(activity, 16));
            FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            params.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
            params.bottomMargin = Theme.dp(activity, 96);
            params.leftMargin = Theme.dp(activity, 24);
            params.rightMargin = Theme.dp(activity, 24);
            decor.addView(view, params);
            current = view;
            view.animate().alpha(1f).translationY(0f).setDuration(220).start();
            view.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { dismiss(view); }
            });
            dismissTask = new Runnable() {
                @Override public void run() { dismiss(view); }
            };
            HANDLER.postDelayed(dismissTask, text.length() > 60 ? 4200 : 2600);
        } catch (Throwable ignored) {}
    }

    private static void dismissNow(ViewGroup decor) {
        if (dismissTask != null) HANDLER.removeCallbacks(dismissTask);
        if (current != null && current.getParent() == decor) {
            decor.removeView(current);
        }
        current = null;
    }

    private static void dismiss(final TextView view) {
        if (current != view) return;
        current = null;
        view.animate().alpha(0f)
                .translationY(Theme.dp(view.getContext(), 12))
                .setDuration(180)
                .withEndAction(new Runnable() {
                    @Override public void run() {
                        if (view.getParent() instanceof ViewGroup) {
                            ((ViewGroup) view.getParent()).removeView(view);
                        }
                    }
                }).start();
    }
}
