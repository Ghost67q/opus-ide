package com.opus.ide.screens.settings;

import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.opus.engine.AndroidLogger;
import com.opus.engine.CrashLogger;
import com.opus.engine.Files;
import com.opus.engine.Installer;
import com.opus.engine.MavenSync;
import com.opus.engine.Models;
import com.opus.engine.Prefs;
import com.opus.engine.ProjectConfig;
import com.opus.engine.ProjectManager;
import com.opus.engine.ShizukuBridge;
import com.opus.engine.SignatureManager;
import com.opus.engine.Toolchain;
import com.opus.ui.core.I18n;
import com.opus.ui.components.Dialogs;
import com.opus.ui.theme.Theme;
import com.opus.ui.core.Ui;
import java.io.File;
import java.util.List;
import com.opus.ide.components.Help;
import com.opus.ide.core.MainActivity;
import com.opus.ide.components.Widgets;
import com.opus.ui.core.UiLayout;
import com.opus.ui.core.UiText;
import com.opus.ui.core.UiButtons;

/** Configurações: idioma. */
public final class SettingsLanguageSection {

    public final SettingsScreen host;

    public SettingsLanguageSection(SettingsScreen host) {
        this.host = host;
    }

    View languageSection() {
        LinearLayout card = Widgets.section(host.activity, I18n.t("s668"),
                I18n.t("s673"));
        String current = com.opus.ui.core.I18n.code();
        for (final com.opus.ui.core.I18n.Language language
                : com.opus.ui.core.I18n.available(host.activity)) {
            LinearLayout row = UiLayout.row(host.activity);
            row.setGravity(android.view.Gravity.CENTER_VERTICAL);
            UiLayout.padding(host.activity, row, 4, 10, 4, 10);
            row.addView(UiText.text(host.activity, language.flag, 22,
                    Theme.TEXT, false));
            LinearLayout texts = UiLayout.column(host.activity);
            texts.addView(UiText.text(host.activity, language.name, 15,
                    Theme.TEXT, false));
            texts.addView(UiText.caption(host.activity, language.code
                    + (language.builtin ? I18n.t("s674") : I18n.t("s675"))));
            LinearLayout.LayoutParams textParams = UiLayout.weight(1);
            UiLayout.withMargins(host.activity, textParams, 12, 0, 0, 0);
            row.addView(texts, textParams);
            if (language.code.equals(current)) {
                row.addView(UiText.text(host.activity, "✓", 18,
                        Theme.ACCENT, true));
            }
            row.setClickable(true);
            row.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    host.activity.languageActions.setLanguage(language.code);
                }
            });
            card.addView(row, UiLayout.matchWrap());
            card.addView(UiLayout.divider(host.activity));
        }
        Widgets.addSpaced(host.activity, card,
                UiButtons.primary(host.activity, I18n.t("s676"),
                        new View.OnClickListener() {
                            @Override public void onClick(View v) {
                                host.activity.languageActions.pickLanguageFile();
                            }
                        }), 14);
        card.addView(UiLayout.spacer(host.activity, 8));
        card.addView(UiText.caption(host.activity,
                I18n.t("s_ui_format_code_es_name_espanol")
                        + "\"flag\":\"🇪🇸\", \"strings\":{\"s1\":\"...\"}}. "
                        + I18n.t("s677")
                        + I18n.t("s678")));
        return card;
    }

    // ---------- assinaturas salvas ----------
}
