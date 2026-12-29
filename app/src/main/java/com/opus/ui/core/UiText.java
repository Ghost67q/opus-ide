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

/** Texto nos tamanhos e papéis do tema. */
public final class UiText {

    private UiText() {}

    public static TextView text(Context ctx, String s, float sizeSp, int color, boolean bold) {
        TextView t = new TextView(ctx);
        t.setText(s);
        t.setTextSize(Theme.sp(sizeSp));
        t.setTextColor(color);
        int role = Theme.roleOfColor(color);
        if (role != Theme.ROLE_NONE) UiStyle.styleOf(t).textRole = role;
        t.setTypeface(Theme.font(bold));
        t.setLineSpacing(0, DesignTokens.LINE_HEIGHT);
        return t;
    }

    public static TextView title(Context ctx, String s) {
        return text(ctx, s, DesignTokens.TYPE_TITLE, Theme.TEXT, true);
    }

    public static TextView heading(Context ctx, String s) {
        return text(ctx, s, DesignTokens.TYPE_HEADING, Theme.TEXT, true);
    }

    public static TextView body(Context ctx, String s) {
        return text(ctx, s, DesignTokens.TYPE_BODY, Theme.TEXT, false);
    }

    public static TextView muted(Context ctx, String s) {
        return text(ctx, s, DesignTokens.TYPE_BODY_SMALL, Theme.MUTED, false);
    }

    public static TextView caption(Context ctx, String s) {
        return text(ctx, s, DesignTokens.TYPE_CAPTION, Theme.FAINT, false);
    }

    public static TextView mono(Context ctx, String s, float sizeSp, int color) {
        TextView t = text(ctx, s, sizeSp, color, false);
        t.setTypeface(Theme.mono());
        return t;
    }

    public static TextView sectionLabel(Context ctx, String s) {
        TextView t = text(ctx, s.toUpperCase(), 12, Theme.MUTED, true);
        t.setLetterSpacing(0.06f);
        return t;
    }

    // ---------- botões ----------
}
