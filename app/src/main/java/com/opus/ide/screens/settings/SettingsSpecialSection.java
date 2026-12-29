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

/** Configurações: especiais e diagnóstico. */
public final class SettingsSpecialSection {

    public final SettingsScreen host;

    public SettingsSpecialSection(SettingsScreen host) {
        this.host = host;
    }

    View specialSection() {
        LinearLayout card = Widgets.section(host.activity, I18n.t("s_ui_special"),
                I18n.t("s590"));

        card.addView(UiButtons.primary(host.activity, I18n.t("s591"),
                new View.OnClickListener() {
                    @Override public void onClick(View v) { verifyLibraries(); }
                }), UiLayout.matchWrap());
        card.addView(UiLayout.spacer(host.activity, 8));
        card.addView(UiText.muted(host.activity,
                I18n.t("s_ui_checks_the_tools_inside_the_app")));
        Widgets.addSpaced(host.activity, card,
                UiButtons.ghost(host.activity, I18n.t("s_ui_re_extract_built_in_tools"),
                        new View.OnClickListener() {
                            @Override public void onClick(View v) {
                                if (host.activity.isBuilding()) {
                                    host.activity.notice(I18n.t("s111"));
                                    return;
                                }
                                host.activity.runAsync(new Runnable() {
                                    @Override public void run() {
                                        try {
                                            Toolchain.reextract(host.activity, null);
                                            host.activity.notice(I18n.t("s592"));
                                        } catch (Exception e) {
                                            host.activity.notice(I18n.t("s_ui_failed_2") + MainActivity.messageOf(e));
                                        }
                                    }
                                });
                            }
                        }), 12);
        Widgets.addSpaced(host.activity, card,
                UiButtons.ghost(host.activity, I18n.t("s593"),
                        new View.OnClickListener() {
                            @Override public void onClick(View v) {
                                host.activity.runAsync(new Runnable() {
                                    @Override public void run() {
                                        Files.deleteRecursive(
                                                MavenSync.cacheDir(host.activity));
                                        host.activity.notice(I18n.t("s594"));
                                    }
                                });
                            }
                        }), 10);
        Widgets.addSpaced(host.activity, card,
                UiButtons.ghost(host.activity, I18n.t("s595"),
                        new View.OnClickListener() {
                            @Override public void onClick(View v) {
                                if (host.activity.isBuilding()) {
                                    host.activity.notice(I18n.t("s111"));
                                    return;
                                }
                                host.activity.runAsync(new Runnable() {
                                    @Override public void run() {
                                        for (Models.ProjectInfo project
                                                : ProjectManager.listProjects(host.activity)) {
                                            com.opus.engine.BuildEngine.clean(host.activity, project);
                                        }
                                        host.activity.notice(I18n.t("s_ui_builds_cleaned"));
                                    }
                                });
                            }
                        }), 10);
        Widgets.addSpaced(host.activity, card,
                UiButtons.ghost(host.activity, I18n.t("s596"),
                        new View.OnClickListener() {
                            @Override public void onClick(View v) { exportDiagnostic(); }
                        }), 10);
        Widgets.addSpaced(host.activity, card,
                UiButtons.danger(host.activity, I18n.t("s597"),
                        new View.OnClickListener() {
                            @Override public void onClick(View v) {
                                Dialogs.confirm(host.activity, I18n.t("s597"),
                                        I18n.t("s598")
                                                + I18n.t("s599"),
                                        I18n.t("s_ui_restore"), new Runnable() {
                                            @Override public void run() {
                                                Prefs.resetAll(host.activity);
                                                host.activity.navTheme.applyThemeInPlace();
                                                host.buildSections();
                                                host.activity.notice(I18n.t("s600"));
                                            }
                                        });
                            }
                        }), 10);

        card.addView(UiLayout.spacer(host.activity, 16));
        card.addView(UiLayout.divider(host.activity));
        card.addView(UiLayout.spacer(host.activity, 12));
        card.addView(UiText.caption(host.activity,
                I18n.t("s601")
                        + "ECJ " + Toolchain.ECJ_VERSION + " · D8 " + Toolchain.D8_VERSION
                        + " · Shizuku API " + Toolchain.SHIZUKU_API_VERSION
                        + " · kotlin-stdlib " + Toolchain.KOTLIN_STDLIB_VERSION + "\n"
                        + I18n.t("s451")
                        + ProjectManager.projectsRoot(host.activity).getAbsolutePath()));
        return card;
    }

    void verifyLibraries() {
        host.activity.notice(I18n.t("s602"));
        host.activity.runAsync(new Runnable() {
            @Override public void run() {
                try {
                    Toolchain.ensureExtracted(host.activity, null);
                } catch (Exception ignored) {}
                final List<Toolchain.LibraryCheck> checks =
                        Toolchain.verifyLibraries(host.activity);
                host.activity.postUi(new Runnable() {
                    @Override public void run() {
                        LinearLayout list = UiLayout.column(host.activity);
                        int ok = 0;
                        for (Toolchain.LibraryCheck check : checks) {
                            if (check.ok) ok++;
                            list.addView(UiRows.statusRow(host.activity,
                                    check.ok ? Theme.SUCCESS : Theme.DANGER,
                                    (check.ok ? "✓ " : "✗ ") + check.name));
                            TextView detail = UiText.caption(host.activity, check.detail);
                            detail.setLayoutParams(UiLayout.withMargins(host.activity,
                                    UiLayout.matchWrap(), 17, 2, 0, 10));
                            list.addView(detail);
                        }
                        Dialogs.custom(host.activity,
                                I18n.t("s603") + ok + "/" + checks.size() + ")",
                                list, I18n.t("s293"), null);
                    }
                });
            }
        });
    }

    void exportDiagnostic() {
        host.activity.runAsync(new Runnable() {
            @Override public void run() {
                StringBuilder sb = new StringBuilder();
                sb.append(I18n.t("s604"));
                sb.append("Android ").append(Build.VERSION.RELEASE)
                        .append(" (API ").append(Build.VERSION.SDK_INT).append(")\n");
                sb.append(I18n.t("s_ui_device")).append(Build.MANUFACTURER)
                        .append(" ").append(Build.MODEL).append("\n");
                sb.append("Shizuku: ").append(ShizukuBridge.statusText(host.activity))
                        .append("\n\nBibliotecas:\n");
                for (Toolchain.LibraryCheck check
                        : Toolchain.verifyLibraries(host.activity)) {
                    sb.append(check.ok ? "✓ " : "✗ ").append(check.name)
                            .append(" — ").append(check.detail).append("\n");
                }
                sb.append(I18n.t("s_ui_projects"));
                for (Models.ProjectInfo project
                        : ProjectManager.listProjects(host.activity)) {
                    sb.append("- ").append(project.config.name)
                            .append(" v").append(project.config.versionName)
                            .append(" ").append(project.config.typeLabel())
                            .append(" ").append(project.config.packageName)
                            .append("\n");
                }
                final String text = sb.toString();
                host.activity.postUi(new Runnable() {
                    @Override public void run() {
                        Intent intent = new Intent(Intent.ACTION_SEND);
                        intent.setType("text/plain");
                        intent.putExtra(Intent.EXTRA_SUBJECT, I18n.t("s605"));
                        intent.putExtra(Intent.EXTRA_TEXT, text);
                        try {
                            host.activity.startActivity(Intent.createChooser(
                                    intent, I18n.t("s596")));
                        } catch (Throwable t) {
                            host.activity.notice(I18n.t("s606")
                                    + MainActivity.messageOf(t));
                        }
                    }
                });
            }
        });
    }

    void showTextDialog(String title, String text) {
        TextView view = UiText.mono(host.activity, text, 11.5f, Theme.MUTED);
        view.setTextIsSelectable(true);
        Dialogs.custom(host.activity, title, view, I18n.t("s293"), null);
    }

    // ---------- idioma ----------
}
