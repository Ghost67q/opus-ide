package com.opus.ide.core;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.opus.engine.CrashLogger;
import com.opus.engine.Prefs;
import com.opus.ui.core.I18n;
import com.opus.ui.theme.Theme;
import com.opus.ui.core.Ui;
import com.opus.ui.core.UiStyle;
import com.opus.ui.core.UiLayout;
import com.opus.ui.core.UiText;
import com.opus.ui.core.UiButtons;
import com.opus.ui.core.UiRows;

/**
 * Tela de crash da IDE: erro inesperado abre aqui, com o
 * relatório para copiar e botão para reabrir a IDE, em vez
 * de só fechar. Componente separado e mínimo de propósito:
 * não monta as telas da IDE (se o crash foi nelas, esta
 * tela continua de pé).
 */
public class CrashActivity extends Activity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        I18n.load(this, Prefs.language(this));
        Theme.setUiScale(Prefs.uiScalePercent(this) / 100f);
        Theme.apply(this, Prefs.themeMode(this), Prefs.accent(this),
                Prefs.accentTonePrimary(this),
                Prefs.accentToneSecondary(this));

        final String report = report();

        LinearLayout root = UiLayout.column(this);
        UiStyle.tagSolidBackground(root, Theme.ROLE_BG);
        UiLayout.padding(this, root, 20, 28, 20, 20);

        root.addView(UiText.title(this, I18n.t("s650")));
        root.addView(UiLayout.spacer(this, 6));
        root.addView(UiText.muted(this,
                I18n.t("s648") + I18n.t("s649")));
        root.addView(UiLayout.spacer(this, 16));

        LinearLayout codeBox = UiLayout.column(this);
        UiStyle.tagBackground(codeBox, Theme.ROLE_CODE_BG, 16,
                Theme.ROLE_CODE_BG);
        UiLayout.padding(this, codeBox, 12, 12, 12, 12);
        TextView error = UiText.mono(this, report, 11.5f, Theme.MUTED);
        error.setTextIsSelectable(true);
        codeBox.addView(error);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(codeBox);
        root.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(UiLayout.spacer(this, 16));

        LinearLayout actions = UiLayout.row(this);
        actions.addView(UiButtons.primary(this, I18n.t("s_crash_reopen"),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        Intent intent = new Intent(CrashActivity.this,
                                MainActivity.class);
                        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                                | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                        startActivity(intent);
                        finish();
                    }
                }), UiLayout.weight(1));
        View copy = UiButtons.ghost(this, I18n.t("s_crash_copy"),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        UiRows.copy(CrashActivity.this,
                                I18n.t("s_tx_cfg_23"), report);
                    }
                });
        LinearLayout.LayoutParams copyParams = UiLayout.weight(1);
        UiLayout.withMargins(this, copyParams, 10, 0, 0, 0);
        actions.addView(copy, copyParams);
        root.addView(actions, UiLayout.matchWrap());
        root.addView(UiLayout.spacer(this, 10));
        root.addView(UiButtons.danger(this, I18n.t("s_crash_close"),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        finishAffinity();
                    }
                }), UiLayout.matchWrap());

        setContentView(root);
    }

    private String report() {
        String report = CrashLogger.consumeReport(this);
        if (report == null) report = CrashLogger.lastReport(this);
        return report == null ? "" : report;
    }
}
