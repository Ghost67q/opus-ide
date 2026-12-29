package com.opus.ide.screens.settings;

import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.opus.engine.Models;
import com.opus.engine.Prefs;
import com.opus.engine.ProjectManager;
import com.opus.ui.core.I18n;
import com.opus.ui.components.Dialogs;
import com.opus.ui.theme.Theme;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

import com.opus.ide.components.Widgets;
import com.opus.ide.core.MainActivity;
import com.opus.ui.core.UiButtons;
import com.opus.ui.core.UiLayout;
import com.opus.ui.core.UiRows;
import com.opus.ui.core.UiText;

/**
 * Ajustes: Backup (projetos apagados em zip, restaurar ou
 * deletar de vez) e Arquivados (fora da lista principal,
 * desarquivar e mostrar no fim da lista). Estado vivo:
 * carrega em fundo ao abrir e recarrega sozinho depois de
 * cada ação, sem botão de atualizar.
 */
public final class SettingsBackupSection {

    public final SettingsScreen host;

    // Gerações separadas: resposta velha não sobrescreve a nova.
    int backupGeneration;
    int archivedGeneration;

    public SettingsBackupSection(SettingsScreen host) {
        this.host = host;
    }

    // ---------- Backup ----------

    View backupSection() {
        LinearLayout card = Widgets.section(host.activity,
                I18n.t("s_backup_title"),
                I18n.t("s_backup_subtitle"));
        LinearLayout box = UiLayout.column(host.activity);
        box.addView(UiText.muted(host.activity,
                I18n.t("s_ui_loading")));
        card.addView(box, UiLayout.matchWrap());
        loadBackups(box, true);
        return card;
    }

    void loadBackups(final LinearLayout box, boolean showLoading) {
        final int generation = ++backupGeneration;
        if (showLoading) {
            box.removeAllViews();
            box.addView(UiText.muted(host.activity,
                    I18n.t("s_ui_loading")));
        }
        host.activity.runAsync(new Runnable() {
            @Override public void run() {
                List<File> backups;
                try {
                    backups = ProjectManager.backupList(host.activity);
                } catch (Throwable t) {
                    backups = new ArrayList<File>();
                }
                final List<File> result = backups == null
                        ? new ArrayList<File>() : backups;
                Collections.sort(result, new Comparator<File>() {
                    @Override public int compare(File a, File b) {
                        return Long.compare(b.lastModified(),
                                a.lastModified());
                    }
                });
                host.activity.postUi(new Runnable() {
                    @Override public void run() {
                        if (generation != backupGeneration) return;
                        renderBackups(box, result);
                    }
                });
            }
        });
    }

    void renderBackups(LinearLayout box, List<File> backups) {
        box.removeAllViews();
        if (backups.isEmpty()) {
            box.addView(UiText.muted(host.activity,
                    I18n.t("s_backup_empty")));
            return;
        }
        boolean first = true;
        for (final File zip : backups) {
            if (!first) {
                box.addView(UiLayout.spacer(host.activity, 10));
                box.addView(UiLayout.divider(host.activity),
                        UiLayout.matchWrap());
                box.addView(UiLayout.spacer(host.activity, 10));
            }
            first = false;
            TextView name = UiText.text(host.activity, zip.getName(),
                    15, Theme.TEXT, false);
            name.setSingleLine(true);
            name.setEllipsize(android.text.TextUtils.TruncateAt.END);
            box.addView(name);
            box.addView(UiText.caption(host.activity,
                    Models.humanSize(zip.length()) + " · "
                            + dateTimeText(zip.lastModified())));
            box.addView(UiLayout.spacer(host.activity, 8));
            LinearLayout actions = UiLayout.row(host.activity);
            Button restore = UiButtons.ghost(host.activity,
                    I18n.t("s_ui_restore"),
                    new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            restoreBackup(box, zip);
                        }
                    });
            actions.addView(restore, UiLayout.weight(1));
            Button delete = UiButtons.danger(host.activity,
                    I18n.t("s_backup_delete"),
                    new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            confirmDeleteBackup(box, zip);
                        }
                    });
            LinearLayout.LayoutParams deleteParams = UiLayout.weight(1);
            UiLayout.withMargins(host.activity, deleteParams,
                    10, 0, 0, 0);
            actions.addView(delete, deleteParams);
            box.addView(actions, UiLayout.matchWrap());
        }
    }

    void restoreBackup(final LinearLayout box, final File zip) {
        host.activity.runAsync(new Runnable() {
            @Override public void run() {
                try {
                    ProjectManager.backupRestore(host.activity, zip);
                    host.activity.postUi(new Runnable() {
                        @Override public void run() {
                            host.activity.notice(I18n.t(
                                    "s_ui_project_restored"));
                            host.activity.refreshProjects();
                            loadBackups(box, false);
                        }
                    });
                } catch (final Throwable t) {
                    host.activity.postUi(new Runnable() {
                        @Override public void run() {
                            host.activity.notice(I18n.t(
                                    "s_backup_restore_failed")
                                    + MainActivity.messageOf(t));
                            loadBackups(box, false);
                        }
                    });
                }
            }
        });
    }

    void confirmDeleteBackup(final LinearLayout box, final File zip) {
        Dialogs.confirm(host.activity,
                I18n.t("s_backup_delete_title"),
                I18n.t("s_backup_delete_msg_pre") + zip.getName()
                        + I18n.t("s_backup_delete_msg_post"),
                I18n.t("s_backup_delete"), new Runnable() {
                    @Override public void run() {
                        host.activity.runAsync(new Runnable() {
                            @Override public void run() {
                                final boolean deleted =
                                        ProjectManager.backupDelete(zip);
                                host.activity.postUi(new Runnable() {
                                    @Override public void run() {
                                        host.activity.notice(I18n.t(
                                                deleted
                                                        ? "s_backup_deleted"
                                                        : "s_backup_delete_failed"));
                                        loadBackups(box, false);
                                    }
                                });
                            }
                        });
                    }
                });
    }

    static String dateTimeText(long time) {
        if (time <= 0) return "—";
        return new java.text.SimpleDateFormat("dd/MM/yyyy HH:mm",
                java.util.Locale.US).format(new java.util.Date(time));
    }

    // ---------- Arquivados ----------

    View archivedSection() {
        LinearLayout card = Widgets.section(host.activity,
                I18n.t("s_proj_archived"),
                I18n.t("s_arch_subtitle"));
        card.addView(UiRows.switchRow(host.activity,
                I18n.t("s_arch_show_toggle"),
                I18n.t("s_arch_show_toggle_desc"),
                Prefs.showArchivedInList(host.activity),
                new UiRows.ToggleListener() {
                    @Override public void onToggle(boolean checked) {
                        Prefs.setShowArchivedInList(
                                host.activity, checked);
                        host.activity.refreshProjects();
                    }
                }), UiLayout.matchWrap());
        card.addView(UiLayout.spacer(host.activity, 10));
        card.addView(UiLayout.divider(host.activity),
                UiLayout.matchWrap());
        card.addView(UiLayout.spacer(host.activity, 10));
        LinearLayout box = UiLayout.column(host.activity);
        box.addView(UiText.muted(host.activity,
                I18n.t("s_ui_loading")));
        card.addView(box, UiLayout.matchWrap());
        loadArchived(box, true);
        return card;
    }

    void loadArchived(final LinearLayout box, boolean showLoading) {
        final int generation = ++archivedGeneration;
        if (showLoading) {
            box.removeAllViews();
            box.addView(UiText.muted(host.activity,
                    I18n.t("s_ui_loading")));
        }
        host.activity.runAsync(new Runnable() {
            @Override public void run() {
                List<Models.ProjectInfo> archived =
                        new ArrayList<Models.ProjectInfo>();
                try {
                    for (Models.ProjectInfo project
                            : ProjectManager.listProjects(host.activity)) {
                        if (project.config.archived) {
                            archived.add(project);
                        }
                    }
                } catch (Throwable ignored) {}
                Collections.sort(archived,
                        new Comparator<Models.ProjectInfo>() {
                            @Override public int compare(
                                    Models.ProjectInfo a,
                                    Models.ProjectInfo b) {
                                return a.config.name
                                        .compareToIgnoreCase(
                                                b.config.name);
                            }
                        });
                final List<Models.ProjectInfo> result = archived;
                host.activity.postUi(new Runnable() {
                    @Override public void run() {
                        if (generation != archivedGeneration) return;
                        renderArchived(box, result);
                    }
                });
            }
        });
    }

    void renderArchived(final LinearLayout box,
                        List<Models.ProjectInfo> archived) {
        box.removeAllViews();
        if (archived.isEmpty()) {
            box.addView(UiText.muted(host.activity,
                    I18n.t("s_arch_empty")));
            return;
        }
        boolean first = true;
        for (final Models.ProjectInfo project : archived) {
            if (!first) {
                box.addView(UiLayout.spacer(host.activity, 10));
                box.addView(UiLayout.divider(host.activity),
                        UiLayout.matchWrap());
                box.addView(UiLayout.spacer(host.activity, 10));
            }
            first = false;
            LinearLayout row = UiLayout.row(host.activity);
            row.setGravity(android.view.Gravity.CENTER_VERTICAL);
            LinearLayout texts = UiLayout.column(host.activity);
            TextView name = UiText.text(host.activity,
                    project.config.name, 15, Theme.TEXT, false);
            name.setSingleLine(true);
            name.setEllipsize(android.text.TextUtils.TruncateAt.END);
            texts.addView(name);
            TextView packageName = UiText.caption(host.activity,
                    project.config.packageName);
            packageName.setSingleLine(true);
            packageName.setEllipsize(
                    android.text.TextUtils.TruncateAt.END);
            texts.addView(packageName);
            row.addView(texts, UiLayout.weight(1));
            Button unarchive = UiButtons.ghost(host.activity,
                    I18n.t("s_proj_unarchive"),
                    new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            unarchive(box, project);
                        }
                    });
            LinearLayout.LayoutParams buttonParams = UiLayout.lp(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            UiLayout.withMargins(host.activity, buttonParams,
                    10, 0, 0, 0);
            row.addView(unarchive, buttonParams);
            box.addView(row, UiLayout.matchWrap());
        }
    }

    void unarchive(final LinearLayout box,
                   final Models.ProjectInfo project) {
        project.config.archived = false;
        try {
            ProjectManager.saveConfig(project);
        } catch (Throwable t) {
            project.config.archived = true;
            host.activity.notice(MainActivity.messageOf(t));
            return;
        }
        host.activity.notice(I18n.t("s_arch_unarchived"));
        host.activity.refreshProjects();
        loadArchived(box, false);
    }
}
