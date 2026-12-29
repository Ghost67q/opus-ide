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

/** Configurações: assinaturas. */
public final class SettingsSignaturesSection {

    public final SettingsScreen host;

    public SettingsSignaturesSection(SettingsScreen host) {
        this.host = host;
    }

    View signaturesSection() {
        LinearLayout card = Widgets.section(host.activity, I18n.t("s_ui_saved_signatures"),
                I18n.t("s607"));
        final java.util.List<SignatureManager.Saved> saved =
                SignatureManager.list(host.activity);
        if (saved.isEmpty()) {
            card.addView(UiText.muted(host.activity,
                    I18n.t("s608")
                            + I18n.t("s609")
                            + I18n.t("s610")));
        }
        for (final SignatureManager.Saved item : saved) {
            LinearLayout row = UiLayout.row(host.activity);
            row.setGravity(android.view.Gravity.CENTER_VERTICAL);
            UiLayout.padding(host.activity, row, 4, 10, 0, 10);
            LinearLayout texts = UiLayout.column(host.activity);
            TextView nameView = UiText.text(host.activity, item.name, 15,
                    Theme.TEXT, false);
            nameView.setSingleLine(true);
            nameView.setEllipsize(
                    android.text.TextUtils.TruncateAt.END);
            texts.addView(nameView);
            TextView caption = UiText.caption(host.activity,
                    "Alias " + item.alias + I18n.t("s_ui_created_at_2")
                            + Widgets.dateText(item.createdAt)
                            + I18n.t("s611") + Widgets.dateText(item.validUntil));
            caption.setMaxLines(2);
            caption.setEllipsize(
                    android.text.TextUtils.TruncateAt.END);
            texts.addView(caption);
            row.addView(texts, UiLayout.weight(1));
            View options = UiButtons.compactIconButton(host.activity, "ellipsis-vertical",
                    I18n.t("s612"), new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            signatureOptions(item);
                        }
                    });
            row.addView(options, UiLayout.lp(
                    Theme.dp(host.activity, 32), Theme.dp(host.activity, 32)));
            row.setClickable(true);
            row.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    signatureDetails(item);
                }
            });
            card.addView(row, UiLayout.matchWrap());
            card.addView(UiLayout.divider(host.activity));
        }
        Widgets.addSpaced(host.activity, card,
                UiButtons.primary(host.activity, I18n.t("s613"),
                        new View.OnClickListener() {
                            @Override public void onClick(View v) {
                                createSignatureDialog();
                            }
                        }), 14);
        card.addView(UiLayout.spacer(host.activity, 8));
        card.addView(UiText.caption(host.activity,
                I18n.t("s614")
                        + I18n.t("s615")
                        + I18n.t("s616")
                        + I18n.t("s617")));
        return card;
    }

    void signatureOptions(final SignatureManager.Saved item) {
        Dialogs.menu(host.activity, item.name,
                new String[]{I18n.t("s_ui_view_details"), I18n.t("s618"),
                        I18n.t("s619")},
                new Runnable[]{
                        new Runnable() {
                            @Override public void run() {
                                signatureDetails(item);
                            }
                        },
                        new Runnable() {
                            @Override public void run() {
                                renameSignatureDialog(item);
                            }
                        },
                        new Runnable() {
                            @Override public void run() {
                                Dialogs.confirm(host.activity,
                                I18n.t("s620"),
                                "\"" + item.name + I18n.t("s621")
                                        + I18n.t("s622")
                                        + I18n.t("s623"),
                                I18n.t("s317"), new Runnable() {
                                    @Override public void run() {
                                        SignatureManager.delete(host.activity, item);
                                        host.activity.notice(I18n.t("s624"));
                                        host.openCategory("signatures");
                                    }
                                });
                            }
                        }});
    }

    void signatureDetails(SignatureManager.Saved item) {
        Dialogs.info(host.activity, item.name,
                UiText.muted(host.activity,
                        I18n.t("s_ui_alias") + item.alias
                                + I18n.t("s_ui_owner") + item.subject
                                + I18n.t("s_ui_created_at_3") + Widgets.dateText(item.createdAt)
                                + I18n.t("s625") + Widgets.dateText(item.validUntil)
                                + I18n.t("s_ui_file") + SignatureManager
                                        .fileOf(host.activity, item)
                                        .getAbsolutePath()
                                + I18n.t("s_ui_certificate_sha_256")
                                + item.fingerprint),
                I18n.t("s293"));
    }

    void renameSignatureDialog(final SignatureManager.Saved item) {
        LinearLayout form = UiLayout.column(host.activity);
        final android.widget.EditText name = Widgets.input(host.activity,
                I18n.t("s626"), item.name);
        form.addView(Widgets.labeled(host.activity, I18n.t("s7"), name),
                UiLayout.matchWrap());
        Dialogs.custom(host.activity, I18n.t("s627"), form, I18n.t("s115"),
                new Runnable() {
                    @Override public void run() {
                        String value = name.getText().toString().trim();
                        if (value.isEmpty()) {
                            host.activity.notice(I18n.t("s628"));
                            return;
                        }
                        SignatureManager.rename(host.activity, item, value);
                        host.activity.notice(I18n.t("s629"));
                        host.openCategory("signatures");
                    }
                });
    }

    void createSignatureDialog() {
        LinearLayout form = UiLayout.column(host.activity);
        final android.widget.EditText name = Widgets.input(host.activity,
                I18n.t("s630"), "");
        form.addView(Widgets.labeled(host.activity, I18n.t("s626"), name),
                UiLayout.matchWrap());
        final android.widget.EditText alias = Widgets.input(host.activity,
                I18n.t("s_ui_e_g_myapp"), "opus");
        Widgets.addSpaced(host.activity, form,
                Widgets.labeled(host.activity, I18n.t("s_ui_key_alias"), alias), 12);
        final android.widget.EditText owner = Widgets.input(host.activity,
                I18n.t("s_ui_e_g_opus_ide"), "");
        Widgets.addSpaced(host.activity, form,
                Widgets.labeled(host.activity, I18n.t("s631"),
                        owner), 12);
        final android.widget.EditText password = Widgets.input(host.activity,
                I18n.t("s632"), "");
        password.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        Widgets.addSpaced(host.activity, form,
                Widgets.labeled(host.activity, I18n.t("s_ui_keystore_password"), password), 12);
        final android.widget.EditText years = Widgets.input(host.activity,
                I18n.t("s_ui_e_g_25"), "25");
        years.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        Widgets.addSpaced(host.activity, form,
                Widgets.labeled(host.activity, I18n.t("s_ui_validity_years"), years), 12);
        Dialogs.custom(host.activity, I18n.t("s633"), form, I18n.t("s328"),
                new Runnable() {
                    @Override public void run() {
                        host.activity.notice(I18n.t("s634"));
                        new Thread(new Runnable() {
                            @Override public void run() {
                                try {
                                    int validYears = 25;
                                    try {
                                        validYears = Integer.parseInt(
                                                years.getText().toString()
                                                        .trim());
                                    } catch (Throwable ignored) {}
                                    SignatureManager.create(host.activity,
                                            name.getText().toString(),
                                            alias.getText().toString(),
                                            password.getText().toString(),
                                            owner.getText().toString(),
                                            validYears);
                                    host.activity.runOnUiThread(new Runnable() {
                                        @Override public void run() {
                                            host.activity.notice(
                                                    I18n.t("s635"));
                                            host.openCategory("signatures");
                                        }
                                    });
                                } catch (final Throwable e) {
                                    host.activity.runOnUiThread(new Runnable() {
                                        @Override public void run() {
                                            host.activity.notice(
                                                    MainActivity.messageOf(e));
                                        }
                                    });
                                }
                            }
                        }).start();
                    }
                });
    }
}
