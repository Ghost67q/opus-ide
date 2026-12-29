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
import com.opus.ui.core.UiStyle;
import com.opus.ui.core.UiLayout;
import com.opus.ui.core.UiText;
import com.opus.ui.core.UiButtons;

/** Configurações: pasta de projetos. */
public final class SettingsStorageSection {

    public final SettingsScreen host;

    public SettingsStorageSection(SettingsScreen host) {
        this.host = host;
    }

    View projectsRootSection() {
        LinearLayout card = Widgets.section(host.activity, I18n.t("s535"),
                I18n.t("s536"));
        card.addView(UiText.caption(host.activity, I18n.t("s537")));
        card.addView(UiLayout.spacer(host.activity, 4));
        host.rootPathView = UiText.mono(host.activity,
                ProjectManager.configuredRoot(host.activity).getAbsolutePath(),
                13, Theme.TEXT);
        card.addView(host.rootPathView);
        card.addView(UiLayout.spacer(host.activity, 8));
        host.rootStatusView = UiText.muted(host.activity, "");
        card.addView(host.rootStatusView);
        card.addView(UiLayout.spacer(host.activity, 8));
        card.addView(UiText.caption(host.activity,
                I18n.t("s538")
                        + I18n.t("s539")));
        LinearLayout buttons = UiLayout.row(host.activity);
        android.widget.Button choose = UiButtons.primary(host.activity, I18n.t("s540"),
                new View.OnClickListener() {
                    @Override public void onClick(View v) { showFolderPicker(); }
                });
        buttons.addView(choose, UiLayout.weight(1));
        android.widget.Button reset = UiButtons.ghost(host.activity, I18n.t("s277"),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        Prefs.setProjectsRootPath(host.activity, "");
                        host.refreshDynamic();
                        host.activity.refreshProjects();
                        host.activity.notice(I18n.t("s541"));
                    }
                });
        LinearLayout.LayoutParams resetParams = UiLayout.weight(1);
        UiLayout.withMargins(host.activity, resetParams, 10, 0, 0, 0);
        buttons.addView(reset, resetParams);
        Widgets.addSpaced(host.activity, card, buttons, 14);
        host.refreshDynamic();
        return card;
    }

    void showFolderPicker() {
        if (!ProjectManager.hasAllFilesAccess()) {
            Dialogs.confirm(host.activity, I18n.t("s225"),
                    I18n.t("s542")
                            + I18n.t("s543"),
                    I18n.t("s229"), new Runnable() {
                        @Override public void run() { host.installSection.openAllFilesSettings(); }
                    });
            return;
        }
        final File start = ProjectManager.configuredRoot(host.activity);
        final File[] current = new File[]{
                start.isDirectory() ? start
                        : android.os.Environment.getExternalStorageDirectory()};
        final LinearLayout box = UiLayout.column(host.activity);
        final android.app.AlertDialog[] dialogHolder =
                new android.app.AlertDialog[1];
        final Runnable[] render = new Runnable[1];
        render[0] = new Runnable() {
            @Override public void run() {
                box.removeAllViews();
                TextView path = UiText.mono(host.activity,
                        current[0].getAbsolutePath(), 12.5f, Theme.MUTED);
                box.addView(path);
                box.addView(UiLayout.spacer(host.activity, 10));
                File parent = current[0].getParentFile();
                if (parent != null && current[0].getAbsolutePath()
                        .startsWith(android.os.Environment
                                .getExternalStorageDirectory()
                                .getAbsolutePath())
                        && !current[0].equals(android.os.Environment
                                .getExternalStorageDirectory())) {
                    box.addView(folderRow(I18n.t("s544"), new Runnable() {
                        @Override public void run() {
                            current[0] = current[0].getParentFile();
                            render[0].run();
                        }
                    }), UiLayout.matchWrap());
                }
                File[] children = current[0].listFiles();
                java.util.List<File> dirs = new java.util.ArrayList<File>();
                if (children != null) {
                    for (File child : children) {
                        if (child.isDirectory()
                                && !child.getName().startsWith(".")) {
                            dirs.add(child);
                        }
                    }
                }
                java.util.Collections.sort(dirs,
                        new java.util.Comparator<File>() {
                            @Override public int compare(File a, File b) {
                                return a.getName().compareToIgnoreCase(b.getName());
                            }
                        });
                if (dirs.isEmpty()) {
                    box.addView(UiText.muted(host.activity, I18n.t("s_ui_no_subfolders_here")));
                }
                for (final File dir : dirs) {
                    box.addView(folderRow(dir.getName(), new Runnable() {
                        @Override public void run() {
                            current[0] = dir;
                            render[0].run();
                        }
                    }), UiLayout.matchWrap());
                }
                box.addView(UiLayout.spacer(host.activity, 12));
                LinearLayout actions = UiLayout.row(host.activity);
                android.widget.Button create = UiButtons.ghost(host.activity, I18n.t("s303"),
                        new View.OnClickListener() {
                            @Override public void onClick(View v) {
                                Dialogs.input(host.activity, I18n.t("s303"),
                                        I18n.t("s545"), "",
                                        new Dialogs.TextCallback() {
                                            @Override
                                            public void onText(String value) {
                                                if (value.isEmpty()
                                                        || value.contains("/")) {
                                                    host.activity.notice(I18n.t("s321"));
                                                    return;
                                                }
                                                File created = new File(
                                                        current[0], value);
                                                if (created.mkdirs()
                                                        || created.isDirectory()) {
                                                    current[0] = created;
                                                    render[0].run();
                                                } else {
                                                    host.activity.notice(
                                                            I18n.t("s546"));
                                                }
                                            }
                                        });
                            }
                        });
                actions.addView(create, UiLayout.weight(1));
                android.widget.Button use = UiButtons.primary(host.activity, I18n.t("s547"),
                        new View.OnClickListener() {
                            @Override public void onClick(View v) {
                                Prefs.setProjectsRootPath(host.activity,
                                        current[0].getAbsolutePath());
                                if (dialogHolder[0] != null) {
                                    dialogHolder[0].dismiss();
                                }
                                host.refreshDynamic();
                                host.activity.refreshProjects();
                                host.activity.notice(I18n.t("s548")
                                        + current[0].getAbsolutePath());
                            }
                        });
                LinearLayout.LayoutParams useParams = UiLayout.weight(1);
                UiLayout.withMargins(host.activity, useParams, 10, 0, 0, 0);
                actions.addView(use, useParams);
                box.addView(actions, UiLayout.matchWrap());
                UiStyle.applyTheme(box);
            }
        };
        render[0].run();
        dialogHolder[0] = Dialogs.custom(host.activity, I18n.t("s549"),
                box, null, null);
    }

    View folderRow(String label, final Runnable onTap) {
        LinearLayout row = UiLayout.row(host.activity);
        UiLayout.padding(host.activity, row, 4, 12, 4, 12);
        TextView icon = Widgets.avatar(host.activity, "▸", Theme.ROLE_SURFACE_3);
        icon.setTextSize(14);
        icon.setLayoutParams(UiLayout.lp(Theme.dp(host.activity, 36), Theme.dp(host.activity, 36)));
        row.addView(icon);
        TextView name = UiText.text(host.activity, label, 15, Theme.TEXT, false);
        name.setSingleLine(true);
        LinearLayout.LayoutParams nameParams = UiLayout.weight(1);
        UiLayout.withMargins(host.activity, nameParams, 12, 0, 0, 0);
        row.addView(name, nameParams);
        row.addView(UiText.text(host.activity, "›", 20, Theme.FAINT, false));
        row.setClickable(true);
        row.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { onTap.run(); }
        });
        return row;
    }

    // ---------- método de instalação ----------
}
