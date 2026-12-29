package com.opus.ide.screens.projects;

import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.opus.engine.Models;
import com.opus.engine.Prefs;
import com.opus.engine.ProjectConfig;
import com.opus.engine.ProjectIcon;
import com.opus.engine.ProjectTheme;
import com.opus.engine.ProjectManager;
import com.opus.ui.core.I18n;
import com.opus.ui.components.Dialogs;
import com.opus.ui.components.OpusProgress;
import com.opus.ui.theme.Theme;
import com.opus.ui.core.Ui;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import com.opus.ide.screens.editor.IconEditor;
import com.opus.ide.screens.editor.IconPreviewView;
import com.opus.ide.core.MainActivity;
import com.opus.ide.screens.settings.ThemeEditor;
import com.opus.ide.components.Widgets;
import com.opus.ui.core.UiLayout;
import com.opus.ui.core.UiText;
import com.opus.ui.core.UiButtons;
import com.opus.ui.core.UiRows;

/** Card de projeto da lista inicial. */
public final class ProjectCardFactory {

    public final ProjectsScreen host;

    public ProjectCardFactory(ProjectsScreen host) {
        this.host = host;
    }

    /**
     * Card compacto do projeto: ícone + nome/pacote, uma linha
     * de meta (badges + versão/Java/arquivos/tamanho) e ações
     * baixas. Mesmas funcionalidades, menos altura por item
     * para caber mais projetos na tela.
     */
    View projectCard(final Models.ProjectInfo project) {
        ProjectConfig config = project.config;
        LinearLayout card = UiRows.card(host.activity);
        UiLayout.padding(host.activity, card, 14, 12, 14, 12);

        LinearLayout titleRow = UiLayout.row(host.activity);
        IconPreviewView iconView = new IconPreviewView(host.activity);
        int iconSize = Theme.dp(host.activity, 44);
        iconView.setLayoutParams(UiLayout.lp(iconSize, iconSize));
        iconView.loadProject(project.buildRoot(),
                project.appDir(), config.name);
        iconView.setContentDescription(I18n.t("s23"));
        iconView.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                IconEditor.show(host.activity,
                        project.buildRoot(),
                        ProjectIcon.load(project.buildRoot()),
                        new IconEditor.Callback() {
                            @Override public void onDone(ProjectIcon icon,
                                                         byte[] bytes) {
                                host.refreshList(true);
                            }
                        });
            }
        });
        titleRow.addView(iconView);
        LinearLayout titleTexts = UiLayout.column(host.activity);
        TextView nameView = UiText.text(host.activity, config.name, 16,
                Theme.TEXT, true);
        nameView.setSingleLine(true);
        nameView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        titleTexts.addView(nameView);
        TextView packageView = UiText.caption(host.activity, config.packageName);
        packageView.setSingleLine(true);
        packageView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        titleTexts.addView(packageView);
        LinearLayout.LayoutParams titleParams = UiLayout.weight(1);
        UiLayout.withMargins(host.activity, titleParams, 12, 0, 0, 0);
        titleRow.addView(titleTexts, titleParams);
        titleRow.addView(UiButtons.compactIconButton(host.activity, "pencil",
                I18n.t("s_edit_project"), new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        host.dialogs.showEditDialog(project);
                    }
                }));
        card.addView(titleRow);
        card.addView(UiLayout.spacer(host.activity, 10));

        LinearLayout badges = UiLayout.row(host.activity);
        badges.addView(Widgets.badge(host.activity, config.typeLabel(), Theme.ACCENT_2));
        if (config.pinned) {
            TextView pinned = Widgets.badge(host.activity,
                    I18n.t("s_proj_pinned"), Theme.ACCENT);
            LinearLayout.LayoutParams pinnedParams = UiLayout.lp(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            UiLayout.withMargins(host.activity, pinnedParams, 8, 0, 0, 0);
            badges.addView(pinned, pinnedParams);
        }
        if (config.archived) {
            TextView archived = Widgets.badge(host.activity,
                    I18n.t("s_proj_archived_badge"), Theme.WARNING);
            LinearLayout.LayoutParams archivedParams = UiLayout.lp(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            UiLayout.withMargins(host.activity, archivedParams, 8, 0, 0, 0);
            badges.addView(archived, archivedParams);
        }
        TextView dx = Widgets.badge(host.activity,
                config.useDx ? I18n.t("s461") : I18n.t("s462"), Theme.MUTED);
        LinearLayout.LayoutParams dxParams = UiLayout.lp(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        UiLayout.withMargins(host.activity, dxParams, 8, 0, 0, 0);
        badges.addView(dx, dxParams);
        if (config.isTv()) {
            TextView tv = Widgets.badge(host.activity,
                    config.tvOnly ? "TV" : I18n.t("s463"), Theme.ACCENT);
            LinearLayout.LayoutParams tvParams = UiLayout.lp(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            UiLayout.withMargins(host.activity, tvParams, 8, 0, 0, 0);
            badges.addView(tv, tvParams);
        }
        if (project.external) {
            TextView ext = Widgets.badge(host.activity, "OpusProjects", Theme.WARNING);
            LinearLayout.LayoutParams p = UiLayout.lp(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            UiLayout.withMargins(host.activity, p, 8, 0, 0, 0);
            badges.addView(ext, p);
        }
        TextView meta = UiText.caption(host.activity,
                "v" + config.versionName + " (" + config.versionCode + ")"
                        + " · Java " + config.javaVersion
                        + " · " + project.files + I18n.t("s74")
                        + Models.humanSize(project.sizeBytes));
        meta.setSingleLine(true);
        meta.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams metaParams = UiLayout.weight(1);
        UiLayout.withMargins(host.activity, metaParams, 8, 0, 0, 0);
        badges.addView(meta, metaParams);
        card.addView(badges);
        card.addView(UiLayout.spacer(host.activity, 12));

        LinearLayout buttons = UiLayout.row(host.activity);
        Button open = UiButtons.primary(host.activity, I18n.t("s465"), new View.OnClickListener() {
            @Override public void onClick(View v) { host.activity.showProject(project); }
        });
        compactActionButton(open);
        buttons.addView(open, UiLayout.weight(1));
        Button build = UiButtons.ghost(host.activity, I18n.t("s466"), new View.OnClickListener() {
            @Override public void onClick(View v) {
                host.activity.showProjectBuild(project, true);
            }
        });
        compactActionButton(build);
        LinearLayout.LayoutParams buildParams = UiLayout.weight(1);
        UiLayout.withMargins(host.activity, buildParams, 8, 0, 0, 0);
        buttons.addView(build, buildParams);
        View options = UiButtons.iconButton(host.activity,
                "ellipsis-vertical",
                I18n.t("s_proj_options"), Theme.ROLE_SURFACE_2,
                Theme.ROLE_TEXT, 48, 20, new View.OnClickListener() {
            @Override public void onClick(View v) {
                showProjectMenu(project);
            }
        });
        options.setContentDescription(I18n.t("s_proj_options"));
        LinearLayout.LayoutParams optionsParams = UiLayout.lp(
                Theme.dp(host.activity, 48), Theme.dp(host.activity, 44));
        UiLayout.withMargins(host.activity, optionsParams, 8, 0, 0, 0);
        buttons.addView(options, optionsParams);
        card.addView(buttons, UiLayout.matchWrap());

        card.setClickable(true);
        card.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { host.activity.showProject(project); }
        });
        return card;
    }

    /** Ação baixa do card compacto (44dp, respiro menor). */
    void compactActionButton(Button button) {
        button.setMinimumHeight(Theme.dp(host.activity, 44));
        UiLayout.padding(host.activity, button, 12, 6, 12, 6);
    }

    /** Menu ⋮ do card: fixar, arquivar e deletar. */
    void showProjectMenu(final Models.ProjectInfo project) {
        final ProjectConfig config = project.config;
        Dialogs.menu(host.activity, config.name,
                new String[]{
                        config.pinned ? "pin-off" : "pin",
                        config.archived ? "archive-restore" : "archive",
                        "trash-2"},
                new String[]{
                        I18n.t(config.pinned
                                ? "s_proj_unpin" : "s_proj_pin"),
                        I18n.t(config.archived
                                ? "s_proj_unarchive" : "s_proj_archive"),
                        I18n.t("s317")},
                new Runnable[]{
                        new Runnable() {
                            @Override public void run() {
                                config.pinned = !config.pinned;
                                saveAndRefresh(project);
                            }
                        },
                        new Runnable() {
                            @Override public void run() {
                                config.archived = !config.archived;
                                if (saveAndRefresh(project)) {
                                    host.activity.notice(I18n.t(
                                            config.archived
                                                    ? "s_proj_archived_notice"
                                                    : "s_arch_unarchived"));
                                }
                            }
                        },
                        new Runnable() {
                            @Override public void run() {
                                confirmDelete(project);
                            }
                        }});
    }

    /** Salva o config e redesenha a lista do cache, na hora. */
    boolean saveAndRefresh(Models.ProjectInfo project) {
        try {
            ProjectManager.saveConfig(project);
        } catch (Throwable t) {
            host.activity.notice(MainActivity.messageOf(t));
            host.refreshList(true);
            return false;
        }
        host.applyLocalChange();
        return true;
    }

    void confirmDelete(final Models.ProjectInfo project) {
        Runnable delete = new Runnable() {
            @Override public void run() { deleteWithProgress(project); }
        };
        if (Prefs.confirmDelete(host.activity)) {
            Dialogs.confirm(host.activity, I18n.t("s468"),
                    I18n.t("s469") + project.config.name + I18n.t("s470"),
                    I18n.t("s317"), delete);
        } else {
            delete.run();
        }
    }

    /**
     * Deleta movendo pra backup (zip) com progresso real:
     * diálogo visível com % enquanto o motor zipa e apaga;
     * no fim o card sai da lista sem limpar a tela.
     */
    void deleteWithProgress(final Models.ProjectInfo project) {
        LinearLayout content = UiLayout.column(host.activity);
        content.addView(UiText.muted(host.activity,
                I18n.t("s_proj_moving_backup")));
        content.addView(UiLayout.spacer(host.activity, 12));
        final OpusProgress progress = new OpusProgress(host.activity);
        progress.setPercent(0);
        content.addView(progress, UiLayout.matchWrap());
        content.addView(UiLayout.spacer(host.activity, 8));
        final TextView percentView = UiText.caption(host.activity, "0%");
        content.addView(percentView);
        final android.app.AlertDialog dialog = Dialogs.custom(
                host.activity, I18n.t("s468"), content, null, null);
        if (dialog != null) dialog.setCancelable(false);
        final int[] lastPercent = new int[]{-1};
        host.activity.runAsync(new Runnable() {
            @Override public void run() {
                try {
                    final File backup = ProjectManager.deleteProject(
                            host.activity, project,
                            new ProjectManager.DeleteProgress() {
                                @Override public void onProgress(
                                        int percent) {
                                    final int clamped = Math.max(0,
                                            Math.min(100, percent));
                                    if (clamped == lastPercent[0]) {
                                        return;
                                    }
                                    lastPercent[0] = clamped;
                                    host.activity.postUi(new Runnable() {
                                        @Override public void run() {
                                            progress.setPercent(
                                                    clamped / 100f);
                                            percentView.setText(
                                                    clamped + "%");
                                        }
                                    });
                                }
                            });
                    host.activity.postUi(new Runnable() {
                        @Override public void run() {
                            if (dialog != null) dialog.dismiss();
                            host.removeLocal(project);
                            host.activity.notice(I18n.t(backup != null
                                    ? "s_proj_moved_backup" : "s467"));
                            host.refreshList(true);
                        }
                    });
                } catch (final Throwable t) {
                    host.activity.postUi(new Runnable() {
                        @Override public void run() {
                            if (dialog != null) dialog.dismiss();
                            host.activity.notice(
                                    I18n.t("s_ui_couldn_t_delete")
                                            + MainActivity.messageOf(t));
                            host.refreshList(true);
                        }
                    });
                }
            }
        });
    }

}
