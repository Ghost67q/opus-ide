package com.opus.ide.screens.versions;

import com.opus.ui.core.I18n;

import android.view.View;
import android.widget.LinearLayout;

import com.opus.engine.Models;
import com.opus.engine.version.VersionStore;
import com.opus.ide.core.MainActivity;
import com.opus.ui.components.Dialogs;
import com.opus.ui.core.UiButtons;
import com.opus.ui.core.UiLayout;
import com.opus.ui.components.VersionRows;
import com.opus.ui.core.UiText;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Aba Versões: commits locais, diff e restauração. */
public final class VersionsTab {

    private final MainActivity activity;
    private final LinearLayout box;
    private Models.ProjectInfo project;
    private VersionStore store;

    public VersionsTab(MainActivity activity, LinearLayout box) {
        this.activity = activity;
        this.box = box;
    }

    public void render(Models.ProjectInfo project) {
        this.project = project;
        this.store = new VersionStore(activity, project.dir);
        box.removeAllViews();

        box.addView(UiButtons.primary(activity,
                I18n.t("s_ui_record_version"), new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        Dialogs.input(activity, I18n.t("s_ui_record_version"),
                                I18n.t("s_ui_commit_message"), "",
                                new Dialogs.TextCallback() {
                                    @Override public void onText(
                                            String value) {
                                        commit(value);
                                    }
                                });
                    }
                }), UiLayout.matchWrap());
        box.addView(UiLayout.spacer(activity, 14));
        List<VersionStore.Commit> commits = store.list();
        if (commits.isEmpty()) {
            box.addView(UiText.muted(activity,
                    I18n.t("s_ui_no_versions_recorded_yet")));
            return;
        }
        Map<String, String> current = null;
        try {
            current = store.currentHashes();
        } catch (Exception ignored) {}
        for (int i = 0; i < commits.size(); i++) {
            final VersionStore.Commit c = commits.get(i);
            Map<String, String> prev = i + 1 < commits.size()
                    ? commits.get(i + 1).files : null;
            int changed = prev == null ? c.files.size()
                    : VersionStore.changed(prev, c.files).size();
            String when = new SimpleDateFormat(
                    "dd/MM/yyyy HH:mm", Locale.getDefault())
                    .format(new Date(c.time));
            box.addView(VersionRows.commitRow(activity,
                    c.message,
                    when + " · " + c.files.size() + I18n.t("s_ui_files")
                            + changed + I18n.t("s_ui_changed"),
                    I18n.t("s465"), new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            showCommit(c);
                        }
                    }));
        }
        if (current != null) {
            int pending = VersionStore.changed(
                    commits.get(0).files, current).size();
            box.addView(UiLayout.spacer(activity, 10));
            box.addView(UiText.caption(activity, pending == 0
                    ? I18n.t("s_ui_no_changes_since_the_last_version")
                    : pending + I18n.t("s_ui_file_s_changed_since")
                            + I18n.t("s_ui_the_last_version")));
        }
    }

    private void commit(final String message) {
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    store.commit(message);
                    activity.runOnUiThread(new Runnable() {
                        @Override public void run() {
                            activity.notice(I18n.t("s_ui_version_recorded"));
                            render(project);
                        }
                    });
                } catch (final Exception e) {
                    activity.runOnUiThread(new Runnable() {
                        @Override public void run() {
                            activity.notice(I18n.t("s_ui_error")
                                    + e.getMessage());
                        }
                    });
                }
            }
        }).start();
    }

    private void showCommit(final VersionStore.Commit c) {
        box.removeAllViews();
        android.widget.TextView back = UiText.text(activity,
                I18n.t("s_ui_back"), 16,
                com.opus.ui.theme.Theme.ACCENT, false);
        back.setClickable(true);
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                render(project);
            }
        });
        box.addView(back);
        box.addView(UiLayout.spacer(activity, 12));
        box.addView(UiText.heading(activity, c.message));
        box.addView(UiLayout.spacer(activity, 10));
        box.addView(UiButtons.primary(activity,
                I18n.t("s_ui_restore_whole_project"),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        try {
                            store.restoreAll(c);
                            activity.notice(
                                    I18n.t("s_ui_project_restored"));
                            render(project);
                        } catch (Exception e) {
                            activity.notice(I18n.t("s_ui_error")
                                    + e.getMessage());
                        }
                    }
                }), UiLayout.matchWrap());
        box.addView(UiLayout.spacer(activity, 14));
        box.addView(UiText.body(activity, I18n.t("s296")));
        List<String> paths =
                new java.util.ArrayList<String>(c.files.keySet());
        java.util.Collections.sort(paths);
        for (final String path : paths) {
            box.addView(VersionRows.fileRow(activity,
                    path, "", new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            showFile(c, path);
                        }
                    }));
        }
    }

    private void showFile(final VersionStore.Commit c,
                          final String path) {
        box.removeAllViews();
        android.widget.TextView back = UiText.text(activity,
                I18n.t("s_ui_back"), 16,
                com.opus.ui.theme.Theme.ACCENT, false);
        back.setClickable(true);
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                showCommit(c);
            }
        });
        box.addView(back);
        box.addView(UiLayout.spacer(activity, 12));
        box.addView(UiText.heading(activity, path));
        box.addView(UiLayout.spacer(activity, 10));
        box.addView(UiButtons.primary(activity,
                I18n.t("s_ui_restore_this_file"),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        try {
                            store.restoreFile(c, path);
                            activity.notice(
                                    I18n.t("s_ui_file_restored"));
                            showFile(c, path);
                        } catch (Exception e) {
                            activity.notice(I18n.t("s_ui_error")
                                    + e.getMessage());
                        }
                    }
                }), UiLayout.matchWrap());
        box.addView(UiLayout.spacer(activity, 14));
        box.addView(UiText.body(activity,
                I18n.t("s_ui_diff_version_current")));
        String diff = VersionStore.diff(
                store.blobText(c.files.get(path)),
                store.currentText(path));
        box.addView(VersionRows.diffView(activity, diff),
                UiLayout.matchWrap());
    }
}
