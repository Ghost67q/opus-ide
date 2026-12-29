package com.opus.ui.components;

import android.content.Context;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.opus.ui.core.UiButtons;
import com.opus.ui.core.UiLayout;
import com.opus.ui.core.UiStyle;
import com.opus.ui.core.UiText;
import com.opus.ui.theme.Theme;

/**
 * Card de erro reutilizável: título curto, causa legível e
 * ação de recuperação. Começa escondido; show/hide ao vivo.
 */
public final class OpusErrorCard extends LinearLayout {

    private final TextView messageView;
    private final Button action;

    public OpusErrorCard(Context ctx, String title,
                         String actionLabel, View.OnClickListener click) {
        super(ctx);
        setOrientation(VERTICAL);
        UiLayout.padding(ctx, this, 16, 14, 16, 14);
        UiStyle.tagBackground(this, Theme.ROLE_SURFACE,
                Theme.RADIUS_CARD, Theme.ROLE_DANGER);
        LinearLayout head = UiLayout.row(ctx);
        head.addView(UiButtons.icon(ctx, "triangle-alert", 20,
                Theme.ROLE_DANGER));
        TextView titleView = UiText.text(ctx, title, 15,
                Theme.DANGER, true);
        titleView.setLayoutParams(UiLayout.withMargins(ctx,
                UiLayout.matchWrap(), 10, 0, 0, 0));
        head.addView(titleView);
        addView(head);
        messageView = UiText.muted(ctx, "");
        messageView.setLayoutParams(UiLayout.withMargins(ctx,
                UiLayout.matchWrap(), 30, 8, 0, 0));
        addView(messageView);
        action = UiButtons.primary(ctx, actionLabel, click);
        action.setLayoutParams(UiLayout.withMargins(ctx,
                UiLayout.matchWrap(), 0, 14, 0, 0));
        addView(action);
        setVisibility(View.GONE);
    }

    public void show(String message) {
        messageView.setText(message == null ? "" : message);
        setVisibility(View.VISIBLE);
    }

    public void hide() { setVisibility(View.GONE); }
}
