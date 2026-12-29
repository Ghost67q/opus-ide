package com.opus.ui.core;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import com.opus.ui.components.BottomNav;
import com.opus.ui.theme.DesignTokens;
import com.opus.ui.components.OpusNotice;
import com.opus.ui.components.OpusSegmented;
import com.opus.ui.components.OpusToggle;
import com.opus.ui.theme.Theme;

/** Layout: containers, tamanhos, respiros e rolagem. */
public final class UiLayout {

    private UiLayout() {}

    public static LinearLayout column(Context ctx) {
        LinearLayout l = new LinearLayout(ctx);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    public static LinearLayout row(Context ctx) {
        LinearLayout l = new LinearLayout(ctx);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    public static LinearLayout.LayoutParams lp(int width, int height) {
        return new LinearLayout.LayoutParams(width, height);
    }

    public static LinearLayout.LayoutParams matchWrap() {
        return lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    public static LinearLayout.LayoutParams weight(float w) {
        return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, w);
    }

    /** Espacador flexivel horizontal pra empurrar o resto da linha.
     *  Altura travada em 1px: View pura com WRAP_CONTENT mede a
     *  altura inteira disponivel (getDefaultSize com AT_MOST) e
     *  esticava o card da Build pra tela toda. */
    public static View flexSpacer(Context ctx) {
        View v = new View(ctx);
        v.setLayoutParams(new LinearLayout.LayoutParams(0, 1, 1f));
        return v;
    }

    public static LinearLayout.LayoutParams withMargins(Context ctx, LinearLayout.LayoutParams p,
                                                       int l, int t, int r, int b) {
        p.setMargins(Theme.dp(ctx, l), Theme.dp(ctx, t), Theme.dp(ctx, r), Theme.dp(ctx, b));
        return p;
    }

    public static View spacer(Context ctx, int heightDp) {
        View v = new View(ctx);
        v.setLayoutParams(lp(ViewGroup.LayoutParams.MATCH_PARENT, Theme.dp(ctx, heightDp)));
        return v;
    }

    public static View divider(Context ctx) {
        // Altura travada na medicao: View pura com WRAP_CONTENT
        // mede a altura inteira disponivel (getDefaultSize com
        // AT_MOST devolve o tamanho do spec), entao quem trocar
        // os LayoutParams por matchWrap() transformava a linha
        // de 1dp num retangulo gigante na tela.
        final int height = Math.max(1, Theme.dp(ctx, 1));
        View v = new View(ctx) {
            @Override protected void onMeasure(int widthSpec,
                                               int heightSpec) {
                super.onMeasure(widthSpec,
                        MeasureSpec.makeMeasureSpec(height,
                                MeasureSpec.EXACTLY));
            }
        };
        UiStyle.tagSolidBackground(v, Theme.ROLE_STROKE);
        v.setLayoutParams(lp(ViewGroup.LayoutParams.MATCH_PARENT, height));
        return v;
    }

    public static ScrollView scroll(Context ctx, View child) {
        ScrollView s = new ScrollView(ctx);
        s.setFillViewport(true);
        s.setVerticalScrollBarEnabled(false);
        s.addView(child, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return s;
    }

    public static void padding(Context ctx, View v, int l, int t, int r, int b) {
        v.setPadding(Theme.dp(ctx, l), Theme.dp(ctx, t), Theme.dp(ctx, r), Theme.dp(ctx, b));
    }

    // ---------- textos ----------
}
