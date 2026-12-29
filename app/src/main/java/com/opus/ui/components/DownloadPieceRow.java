package com.opus.ui.components;

import com.opus.ui.core.I18n;

import android.content.Context;
import android.text.TextUtils;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.opus.ui.core.UiButtons;
import com.opus.ui.core.UiLayout;
import com.opus.ui.core.UiStyle;
import com.opus.ui.core.UiText;
import com.opus.ui.icon.Icon;
import com.opus.ui.theme.Theme;

/**
 * Linha reutilizável de peça em download/instalação: ícone de
 * estado, nome, fonte/tamanho e barra por peça. Estados:
 * pendente, baixando (com %), concluída e erro.
 */
public final class DownloadPieceRow extends LinearLayout {

    public static final int PENDING = 0;
    public static final int DOWNLOADING = 1;
    public static final int DONE = 2;
    public static final int ERROR = 3;

    private final Icon icon;
    private final TextView nameView;
    private final TextView detailView;
    private final TextView percentView;
    private final OpusProgress progress;
    private int state = PENDING;

    public DownloadPieceRow(Context ctx, String name, String detail) {
        super(ctx);
        setOrientation(VERTICAL);
        UiLayout.padding(ctx, this, 14, 12, 14, 12);
        UiStyle.tagBackground(this, Theme.ROLE_SURFACE,
                Theme.RADIUS_CARD, Theme.ROLE_STROKE);

        LinearLayout top = UiLayout.row(ctx);
        icon = UiButtons.icon(ctx, "download", 20, Theme.ROLE_FAINT);
        icon.setLayoutParams(UiLayout.withMargins(ctx,
                UiLayout.lp(Theme.dp(ctx, 20), Theme.dp(ctx, 20)),
                0, 0, 12, 0));
        top.addView(icon);
        LinearLayout texts = UiLayout.column(ctx);
        nameView = UiText.body(ctx, name);
        nameView.setSingleLine(true);
        nameView.setEllipsize(TextUtils.TruncateAt.END);
        detailView = UiText.caption(ctx, detail == null ? "" : detail);
        detailView.setSingleLine(true);
        detailView.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(nameView);
        if (detail != null && !detail.isEmpty()) texts.addView(detailView);
        top.addView(texts, UiLayout.weight(1));
        percentView = UiText.text(ctx, "", 13, Theme.ACCENT, true);
        percentView.setSingleLine(true);
        top.addView(percentView);
        addView(top);

        progress = new OpusProgress(ctx);
        progress.setPercent(0f);
        progress.setVisibility(View.GONE);
        progress.setLayoutParams(UiLayout.withMargins(ctx,
                UiLayout.matchWrap(), 32, 10, 0, 0));
        addView(progress);
    }

    public void setState(int newState, float fraction) {
        state = newState;
        switch (newState) {
            case DONE:
                icon.setName("circle-check"); icon.setTintRole(Theme.ROLE_SUCCESS);
                percentView.setText(I18n.t("s_ui_ready"));
                UiStyle.setTextRole(percentView, Theme.ROLE_SUCCESS);
                progress.setVisibility(View.GONE);
                break;
            case ERROR:
                icon.setName("triangle-alert"); icon.setTintRole(Theme.ROLE_DANGER);
                percentView.setText(I18n.t("s_ui_error_2"));
                UiStyle.setTextRole(percentView, Theme.ROLE_DANGER);
                progress.setVisibility(View.GONE);
                break;
            case DOWNLOADING:
                icon.setName("download"); icon.setTintRole(Theme.ROLE_ACCENT);
                UiStyle.setTextRole(percentView, Theme.ROLE_ACCENT);
                if (fraction >= 0f) {
                    int pct = Math.round(Math.max(0f,
                            Math.min(1f, fraction)) * 100f);
                    percentView.setText(pct + "%");
                    progress.setPercent(fraction);
                } else {
                    percentView.setText("…");
                    progress.setPercent(-1f);
                }
                progress.setVisibility(View.VISIBLE);
                break;
            default:
                icon.setName("download"); icon.setTintRole(Theme.ROLE_FAINT);
                percentView.setText("");
                progress.setVisibility(View.GONE);
                break;
        }
    }

    public int state() { return state; }
}
