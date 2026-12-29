package com.opus.ide.components;

import android.content.Context;
import android.view.View;
import android.widget.LinearLayout;

import com.opus.ui.core.I18n;
import com.opus.ui.components.Dialogs;
import com.opus.ui.core.Ui;
import com.opus.ui.core.UiLayout;
import com.opus.ui.core.UiText;

/**
 * Guia rápido em linguagem simples, para quem está começando:
 * boas-vindas na primeira abertura e ajuda nas telas principais.
 */
public final class Help {

    private Help() {
    }

    public static void showWelcome(Context ctx) {
        LinearLayout content = UiLayout.column(ctx);
        content.addView(UiText.muted(ctx,
                I18n.t("s133")
                        + I18n.t("s134")));
        step(content, ctx, "1", I18n.t("s135"),
                I18n.t("s136")
                        + I18n.t("s137"));
        step(content, ctx, "2", I18n.t("s138"),
                I18n.t("s139")
                        + I18n.t("s140"));
        step(content, ctx, "3", I18n.t("s141"),
                I18n.t("s142")
                        + I18n.t("s143"));
        content.addView(UiLayout.spacer(ctx, 12));
        content.addView(UiText.caption(ctx,
                I18n.t("s144")
                        + I18n.t("s145")));
        Dialogs.info(ctx, I18n.t("s146"), content, I18n.t("s147"));
    }

    public static void showGuide(Context ctx) {
        LinearLayout content = UiLayout.column(ctx);
        step(content, ctx, "1", I18n.t("s148"),
                I18n.t("s149")
                        + I18n.t("s150")
                        + I18n.t("s151")
                        + I18n.t("s152"));
        step(content, ctx, "2", I18n.t("s153"),
                I18n.t("s154")
                        + I18n.t("s155")
                        + I18n.t("s156"));
        step(content, ctx, "3", I18n.t("s118"),
                I18n.t("s142")
                        + I18n.t("s157"));
        step(content, ctx, "4", I18n.t("s_ui_if_something_fails"),
                I18n.t("s158")
                        + I18n.t("s159")
                        + I18n.t("s160"));
        step(content, ctx, "5", I18n.t("s161"),
                I18n.t("s162")
                        + I18n.t("s163")
                        + I18n.t("s164")
                        + I18n.t("s165"));
        step(content, ctx, "6", I18n.t("s166"),
                I18n.t("s167")
                        + I18n.t("s168")
                        + I18n.t("s169"));
        Dialogs.info(ctx, I18n.t("s170"), content, I18n.t("s_clone_ok"));
    }

    private static void step(LinearLayout content, Context ctx,
                             String number, String title, String body) {
        content.addView(UiLayout.spacer(ctx, 14));
        LinearLayout row = UiLayout.row(ctx);
        row.addView(Widgets.avatar(ctx, number,
                com.opus.ui.theme.Theme.ROLE_ACCENT));
        LinearLayout texts = UiLayout.column(ctx);
        LinearLayout.LayoutParams params = UiLayout.weight(1);
        UiLayout.withMargins(ctx, params, 12, 0, 0, 0);
        texts.addView(UiText.heading(ctx, title));
        texts.addView(UiLayout.spacer(ctx, 2));
        texts.addView(UiText.muted(ctx, body));
        row.addView(texts, params);
        content.addView(row, UiLayout.matchWrap());
    }
}
