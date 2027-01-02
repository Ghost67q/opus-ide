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
import com.opus.ui.core.UiRows;

/** Configurações: resumo, sobre e ajuda. */
public final class SettingsAboutSection {

    public final SettingsScreen host;

    public SettingsAboutSection(SettingsScreen host) {
        this.host = host;
    }

    /** Resumo rápido no topo: versão, Shizuku e pasta de projetos. */
    View summarySection() {
        LinearLayout card = UiRows.card(host.activity);
        LinearLayout row = UiLayout.row(host.activity);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        row.addView(Widgets.avatar(host.activity, "O", Theme.ROLE_ACCENT));
        LinearLayout texts = UiLayout.column(host.activity);
        LinearLayout.LayoutParams textsParams = UiLayout.weight(1);
        UiLayout.withMargins(host.activity, textsParams, 12, 0, 0, 0);
        texts.addView(UiText.heading(host.activity, "Opus IDE " + appVersion()));
        row.addView(texts, textsParams);
        card.addView(row, UiLayout.matchWrap());
        card.addView(UiLayout.spacer(host.activity, 12));
        card.addView(UiRows.statusRow(host.activity,
                ShizukuBridge.isBinderAlive() && ShizukuBridge.hasPermission()
                        ? Theme.SUCCESS : Theme.WARNING,
                ShizukuBridge.statusText(host.activity)));
        card.addView(UiLayout.spacer(host.activity, 6));
        card.addView(UiText.caption(host.activity, I18n.t("s451")
                + ProjectManager.configuredRoot(host.activity).getAbsolutePath()));
        return card;
    }

    String appVersion() {
        try {
            return host.activity.getPackageManager()
                    .getPackageInfo(host.activity.getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "";
        }
    }

    /** Sobre a IDE + último erro registrado (ver e copiar). */
    View aboutSection() {
        LinearLayout card = Widgets.section(host.activity, I18n.t("s_ui_about"),
                I18n.t("s519"));
        card.addView(UiRows.valueRow(host.activity, I18n.t("s520"),
                "com.opus.ide", appVersion(), null), UiLayout.matchWrap());
        card.addView(UiLayout.divider(host.activity));
        card.addView(UiRows.valueRow(host.activity, I18n.t("s_ui_built_in_tools"),
                "ECJ " + Toolchain.ECJ_VERSION + " · D8 " + Toolchain.D8_VERSION
                        + " · Shizuku API " + Toolchain.SHIZUKU_API_VERSION,
                "", null), UiLayout.matchWrap());
        card.addView(UiLayout.divider(host.activity));
        card.addView(UiRows.valueRow(host.activity, I18n.t("s521"),
                I18n.t("s522"), "",
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        String report = CrashLogger.lastReport(host.activity);
                        if (report == null) {
                            host.activity.notice(I18n.t("s_ui_no_errors_recorded"));
                        } else {
                            Dialogs.crash(host.activity, report);
                        }
                    }
                }), UiLayout.matchWrap());
        card.addView(UiLayout.divider(host.activity));
        final String repoUrl = "https://github.com/Ghost67q/opus-ide";
        View repoRow = UiRows.valueRow(host.activity,
                "simple-icons:github", "Ghost67q/opus-ide",
                I18n.t("s_update_repo_desc"), "",
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        try {
                            host.activity.startActivity(new Intent(
                                    Intent.ACTION_VIEW,
                                    Uri.parse(repoUrl)));
                        } catch (Throwable noBrowser) {
                            UiRows.copy(host.activity, "GitHub", repoUrl);
                        }
                    }
                });
        repoRow.setOnLongClickListener(
                new View.OnLongClickListener() {
                    @Override public boolean onLongClick(View v) {
                        UiRows.copy(host.activity, "GitHub", repoUrl);
                        return true;
                    }
                });
        card.addView(repoRow, UiLayout.matchWrap());
        card.addView(UiLayout.divider(host.activity));
        final String githubUrl = "https://github.com/Ghost67q";
        View githubRow = UiRows.valueRow(host.activity,
                "simple-icons:github", "Ghost67q",
                I18n.t("s_github_desc"), "",
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        try {
                            host.activity.startActivity(new Intent(
                                    Intent.ACTION_VIEW,
                                    Uri.parse(githubUrl)));
                        } catch (Throwable noBrowser) {
                            UiRows.copy(host.activity, "GitHub", githubUrl);
                        }
                    }
                });
        githubRow.setOnLongClickListener(
                new View.OnLongClickListener() {
                    @Override public boolean onLongClick(View v) {
                        UiRows.copy(host.activity, "GitHub", githubUrl);
                        return true;
                    }
                });
        card.addView(githubRow, UiLayout.matchWrap());
        card.addView(UiLayout.divider(host.activity));
        card.addView(UiRows.valueRow(host.activity, "triangle-alert",
                I18n.t("s_crash_test"), I18n.t("s_crash_test_desc"),
                "", new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        throw new RuntimeException(
                                I18n.t("s_ui_opus_ide_test_crash"));
                    }
                }), UiLayout.matchWrap());
        return card;
    }

    /**
     * Créditos padronizados: projetos de terceiros que a
     * IDE embute ou usa, agrupados por categoria, com
     * versão, uso, licença e link oficial (GitHub quando
     * o projeto vive lá). Toque abre, segure copia.
     * Documentação completa em docs/CREDITOS.md.
     */
    View creditsSection() {
        LinearLayout card = Widgets.section(host.activity,
                I18n.t("s_credits"), I18n.t("s_credits_desc"));
        creditCategory(card, I18n.t("s_credits_creator"));
        credit(card, "Ghost67q",
                I18n.t("s_credits_creator_desc"),
                "https://github.com/Ghost67q");
        creditCategory(card, I18n.t("s_credits_build"));
        credit(card, "AAPT2 2.19",
                I18n.t("s_ui_android_resources_apache_2_0"),
                "https://github.com/android/"
                        + "platform_frameworks_base/tree/master/"
                        + "tools/aapt2");
        credit(card, "ECJ " + Toolchain.ECJ_VERSION,
                I18n.t("s_ui_java_compiler_epl_2_0"),
                "https://github.com/eclipse-jdt/"
                        + "eclipse.jdt.core");
        credit(card, "D8/R8 " + Toolchain.D8_VERSION,
                I18n.t("s_ui_dex_and_optimization_apache_2_0"),
                "https://r8.googlesource.com/r8");
        credit(card, "apksigner",
                I18n.t("s_ui_apk_signing_apache_2_0"),
                "https://android.googlesource.com/"
                        + "platform/tools/apksig");
        credit(card, "Kotlin " + Toolchain.KOTLIN_STDLIB_VERSION,
                I18n.t("s_ui_compiler_and_stdlib_apache_2_0"),
                "https://github.com/JetBrains/kotlin");
        credit(card, "Clang/LLVM " + Toolchain.CLANG_VERSION,
                I18n.t("s_ui_c_c_apache_2_0_llvm_exception"),
                "https://github.com/llvm/llvm-project");
        creditCategory(card, I18n.t("s_credits_libs"));
        credit(card, "Sora Editor 0.24.6",
                I18n.t("s_ui_code_editor_lgpl_2_1"),
                "https://github.com/Rosemoe/sora-editor");
        credit(card, "AndroidX",
                I18n.t("s_ui_collection_and_annotation_apache_2_0"),
                "https://github.com/androidx/androidx");
        credit(card, "Shizuku API "
                        + Toolchain.SHIZUKU_API_VERSION,
                I18n.t("s_ui_system_permissions_apache_2_0"),
                "https://github.com/RikkaApps/Shizuku-API");
        credit(card, "AndroidSVG 1.4",
                I18n.t("s_ui_svg_rendering_apache_2_0"),
                "https://github.com/BigBadaboom/androidsvg");
        credit(card, "PRoot 5.5.0",
                I18n.t("s_credits_proot_desc"),
                "https://github.com/proot-me/proot");
        credit(card, "talloc 2.4.2",
                I18n.t("s_credits_talloc_desc"),
                "https://talloc.samba.org/");
        credit(card, "Debian 13",
                I18n.t("s_credits_debian_desc"),
                "https://www.debian.org/");
        creditCategory(card, I18n.t("s_credits_icons"));
        credit(card, "icon.js",
                I18n.t("s_credits_icon_js_desc"),
                "https://github.com/made-in-common/icones");
        return card;
    }

    private void creditCategory(LinearLayout card, String label) {
        card.addView(UiLayout.spacer(host.activity, 14));
        card.addView(UiText.sectionLabel(host.activity, label),
                UiLayout.matchWrap());
        card.addView(UiLayout.spacer(host.activity, 4));
    }

    private void credit(LinearLayout card, final String name,
                        String description, final String url) {
        View row = UiRows.valueRow(host.activity,
                "simple-icons:github", name, description, "",
                url == null ? null : new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        try {
                            host.activity.startActivity(new Intent(
                                    Intent.ACTION_VIEW,
                                    Uri.parse(url)));
                        } catch (Throwable noBrowser) {
                            UiRows.copy(host.activity, name, url);
                        }
                    }
                });
        if (url != null) {
            row.setOnLongClickListener(
                    new View.OnLongClickListener() {
                        @Override public boolean onLongClick(View v) {
                            UiRows.copy(host.activity, name, url);
                            return true;
                        }
                    });
        }
        card.addView(row, UiLayout.matchWrap());
        card.addView(UiLayout.divider(host.activity));
    }

    /** Ajuda em linguagem simples, para quem está começando. */
    View helpSection() {
        LinearLayout card = Widgets.section(host.activity, I18n.t("s_ui_help"),
                I18n.t("s523"));
        card.addView(UiButtons.primary(host.activity, I18n.t("s524"),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        Help.showGuide(host.activity);
                    }
                }), UiLayout.matchWrap());
        Widgets.addSpaced(host.activity, card,
                UiButtons.ghost(host.activity, I18n.t("s525"),
                        new View.OnClickListener() {
                            @Override public void onClick(View v) {
                                Help.showWelcome(host.activity);
                            }
                        }), 10);
        return card;
    }

    // ---------- tema ----------
}
