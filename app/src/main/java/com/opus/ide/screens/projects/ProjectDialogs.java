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
import com.opus.ui.theme.Theme;
import com.opus.ui.core.Ui;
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

/** Diálogos de criar, editar e clonar projeto. */
public final class ProjectDialogs {

    public final ProjectsScreen host;

    public ProjectDialogs(ProjectsScreen host) {
        this.host = host;
    }

    public void showCreateDialog() {
        host.pendingIcon = null;
        host.pendingIconImage = null;
        host.pendingTheme = null;
        final ProjectConfig config = new ProjectConfig();
        // Criação nova é sempre aplicativo; kind jar/aar só
        // existe em projeto biblioteca antigo já criado.
        config.kind = "app";
        config.type = Prefs.defaultProjectType(host.activity);
        config.javaVersion = Prefs.defaultJavaVersion(host.activity);
        config.useDx = false;

        LinearLayout form = UiLayout.column(host.activity);
        final EditText name = Widgets.input(host.activity, I18n.t("s9"), "");
        final EditText packageName = Widgets.input(host.activity,
                "com.exemplo.meuapp", "com.exemplo.meuapp");
        final EditText versionName = Widgets.input(host.activity, "1.0", "1.0");
        final EditText versionCode = Widgets.input(host.activity, "1", "1");
        versionCode.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);

        form.addView(UiText.muted(host.activity,
                I18n.t("s471")
                        + I18n.t("s472")));
        form.addView(UiLayout.spacer(host.activity, 14));
        form.addView(Widgets.labeled(host.activity, I18n.t("s473"), name),
                UiLayout.matchWrap());
        Widgets.addSpaced(host.activity, form,
                Widgets.labeled(host.activity,
                        I18n.t("s_ui_package_identifier_you_can_keep_the_suggested_on"),
                        packageName), 12);
        LinearLayout versionRow = UiLayout.row(host.activity);
        versionRow.addView(Widgets.labeled(host.activity, I18n.t("s58"), versionName), UiLayout.weight(1));
        LinearLayout codeBox = Widgets.labeled(host.activity, I18n.t("s59"), versionCode);
        LinearLayout.LayoutParams codeParams = UiLayout.weight(1);
        UiLayout.withMargins(host.activity, codeParams, 10, 0, 0, 0);
        versionRow.addView(codeBox, codeParams);
        Widgets.addSpaced(host.activity, form, versionRow, 12);

        Widgets.addSpaced(host.activity, form, Widgets.labeled(host.activity, I18n.t("s474"),
                Widgets.chipChoice(host.activity,
                        new String[]{"Java", "Kotlin", I18n.t("s_ui_both")},
                        new String[]{ProjectConfig.TYPE_JAVA,
                                ProjectConfig.TYPE_KOTLIN, ProjectConfig.TYPE_BOTH},
                        config.type,
                        new Widgets.ChoiceListener() {
                            @Override public void onChoice(String value) {
                                config.type = value;
                            }
                        })), 14);

        Widgets.addSpaced(host.activity, form, Widgets.labeled(host.activity,
                I18n.t("s_ui_native_clang"),
                Widgets.chipChoice(host.activity,
                        new String[]{I18n.t("s_ui_none"), "C", "C++"},
                        new String[]{"", "c", "cpp"},
                        config.nativeLanguage,
                        new Widgets.ChoiceListener() {
                            @Override public void onChoice(String value) {
                                config.nativeLanguage = value;
                                config.nativeEnabled = !value.isEmpty();
                            }
                        })), 14);

        Widgets.addSpaced(host.activity, form, Widgets.labeled(host.activity, I18n.t("s475"),
                Widgets.chipChoice(host.activity,
                        new String[]{"8", "11", "17", "21"},
                        new String[]{"8", "11", "17", "21"},
                        config.javaVersion,
                        new Widgets.ChoiceListener() {
                            @Override public void onChoice(String value) {
                                config.javaVersion = value;
                            }
                        })), 14);

        Widgets.addSpaced(host.activity, form, Widgets.labeled(host.activity,
                I18n.t("s13"),
                Widgets.chipChoice(host.activity,
                        new String[]{I18n.t("s14"), I18n.t("s15")},
                        new String[]{ProjectConfig.DEVICE_PHONE,
                                ProjectConfig.DEVICE_TV},
                        config.deviceType,
                        new Widgets.ChoiceListener() {
                            @Override public void onChoice(String value) {
                                config.deviceType = value;
                                if (config.isTv()) {
                                    config.useDx = true;
                                    if (config.minSdk < 21) {
                                        config.minSdk = 21;
                                    }
                                }
                            }
                        })), 14);
        Widgets.addSpaced(host.activity, form, UiText.caption(host.activity,
                I18n.t("s476") + I18n.t("s477")), 6);
        Widgets.addSpaced(host.activity, form, UiRows.switchRow(host.activity,
                I18n.t("s18"),
                I18n.t("s478")
                        + I18n.t("s479"),
                false, new UiRows.ToggleListener() {
                    @Override public void onToggle(boolean checked) {
                        config.tvOnly = checked;
                        if (checked) {
                            config.deviceType = ProjectConfig.DEVICE_TV;
                            config.useDx = true;
                        }
                    }
                }), 10);

        Widgets.addSpaced(host.activity, form, UiRows.switchRow(host.activity,
                I18n.t("s_ui_gradle_android_studio"),
                I18n.t("s_ui_official_android_studio_structure_built")
                        + I18n.t("s_ui_with_gradle_off_the_ide_native_engine"),
                false, new UiRows.ToggleListener() {
                    @Override public void onToggle(boolean checked) {
                        config.gradle = checked;
                    }
                }), 10);

        Widgets.addSpaced(host.activity, form, UiRows.switchRow(host.activity,
                I18n.t("s_ui_use_androidx_dx"),
                I18n.t("s480")
                        + I18n.t("s481"),
                false, new UiRows.ToggleListener() {
                    @Override public void onToggle(boolean checked) {
                        config.useDx = checked;
                    }
                }), 10);

        Widgets.addSpaced(host.activity, form,
                UiText.sectionLabel(host.activity, I18n.t("s482")), 16);
        LinearLayout iconRow = UiLayout.row(host.activity);
        final IconPreviewView iconPreview = new IconPreviewView(host.activity);
        int previewSize = Theme.dp(host.activity, 56);
        iconPreview.setLayoutParams(UiLayout.lp(previewSize, previewSize));
        iconPreview.setFallbackLetter(I18n.t("s483"));
        iconRow.addView(iconPreview);
        LinearLayout iconTexts = UiLayout.column(host.activity);
        iconTexts.addView(UiText.body(host.activity, I18n.t("s484")));
        iconTexts.addView(UiText.caption(host.activity,
                I18n.t("s485")
                        + I18n.t("s486")));
        LinearLayout.LayoutParams iconTextParams = UiLayout.weight(1);
        UiLayout.withMargins(host.activity, iconTextParams, 14, 0, 0, 0);
        iconRow.addView(iconTexts, iconTextParams);
        Button iconButton = UiButtons.ghost(host.activity, I18n.t("s_ui_photo"),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        IconEditor.show(host.activity, null, host.pendingIcon,
                                new IconEditor.Callback() {
                                    @Override public void onDone(
                                            ProjectIcon icon, byte[] bytes) {
                                        host.pendingIcon = icon;
                                        host.pendingIconImage = bytes;
                                        android.graphics.Bitmap bitmap = null;
                                        if (icon != null && icon.image
                                                && bytes != null) {
                                            bitmap = android.graphics
                                                    .BitmapFactory
                                                    .decodeByteArray(bytes, 0,
                                                            bytes.length);
                                        }
                                        iconPreview.setIcon(icon, bitmap);
                                    }
                                });
                    }
                });
        iconRow.addView(iconButton);
        Widgets.addSpaced(host.activity, form, iconRow, 10);

        Widgets.addSpaced(host.activity, form,
                UiText.sectionLabel(host.activity, I18n.t("s24")), 16);
        LinearLayout themeRow = UiLayout.row(host.activity);
        LinearLayout themeTexts = UiLayout.column(host.activity);
        themeTexts.addView(UiText.body(host.activity, I18n.t("s487")));
        themeTexts.addView(UiText.caption(host.activity,
                I18n.t("s488") + I18n.t("s_ui_pick_colors")));
        themeRow.addView(themeTexts, UiLayout.weight(1));
        Button themeButton = UiButtons.ghost(host.activity, I18n.t("s489"),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        ThemeEditor.show(host.activity, null, config.useDx,
                                host.pendingTheme,
                                new ThemeEditor.Callback() {
                                    @Override public void onDone(
                                            ProjectTheme theme) {
                                        host.pendingTheme = theme;
                                    }
                                });
                    }
                });
        themeRow.addView(themeButton);
        Widgets.addSpaced(host.activity, form, themeRow, 10);

        Dialogs.custom(host.activity, I18n.t("s490"), form, I18n.t("s491"),
                new Runnable() {
                    @Override public void run() {
                        config.name = name.getText().toString().trim();
                        config.packageName = packageName.getText().toString().trim();
                        config.versionName = versionName.getText().toString().trim();
                        try {
                            config.versionCode = Integer.parseInt(
                                    versionCode.getText().toString().trim());
                        } catch (Exception e) {
                            config.versionCode = 1;
                        }
                        createProject(config);
                    }
                });
    }

    /** Editar projeto existente pela tela inicial. */
    void showEditDialog(final Models.ProjectInfo project) {
        final ProjectConfig config = project.config;
        LinearLayout form = UiLayout.column(host.activity);
        final EditText name = Widgets.input(host.activity, config.name,
                config.name);
        form.addView(Widgets.labeled(host.activity, I18n.t("s9"), name));
        final EditText packageName = Widgets.input(host.activity,
                config.packageName, config.packageName);
        Widgets.addSpaced(host.activity, form, Widgets.labeled(host.activity,
                I18n.t("s_edit_package"), packageName), 10);
        final EditText versionName = Widgets.input(host.activity,
                config.versionName, config.versionName);
        Widgets.addSpaced(host.activity, form, Widgets.labeled(host.activity,
                I18n.t("s_edit_version_name"), versionName), 10);
        final EditText versionCode = Widgets.input(host.activity,
                String.valueOf(config.versionCode),
                String.valueOf(config.versionCode));
        Widgets.addSpaced(host.activity, form, Widgets.labeled(host.activity,
                I18n.t("s_edit_version_code"), versionCode), 10);
        form.addView(UiLayout.spacer(host.activity, 10));
        form.addView(UiText.caption(host.activity, I18n.t("s_edit_type")));
        form.addView(Widgets.chipChoice(host.activity,
                new String[]{"Java", "Kotlin", "Java + Kotlin"},
                new String[]{ProjectConfig.TYPE_JAVA,
                        ProjectConfig.TYPE_KOTLIN,
                        ProjectConfig.TYPE_BOTH},
                config.type, new Widgets.ChoiceListener() {
                    @Override public void onChoice(String value) {
                        config.type = value;
                    }
                }), UiLayout.matchWrap());
        Dialogs.custom(host.activity, I18n.t("s_edit_project"), form,
                I18n.t("s_edit_save"), new Runnable() {
                    @Override public void run() {
                        config.name = name.getText().toString().trim();
                        config.packageName = packageName.getText()
                                .toString().trim();
                        config.versionName = versionName.getText()
                                .toString().trim();
                        try {
                            config.versionCode = Integer.parseInt(
                                    versionCode.getText().toString()
                                            .trim());
                        } catch (Exception e) {
                            config.versionCode = 1;
                        }
                        host.activity.runAsync(new Runnable() {
                            @Override public void run() {
                                try {
                                    ProjectManager.validate(config);
                                    ProjectManager.saveConfig(project);
                                    host.activity.postUi(new Runnable() {
                                        @Override public void run() {
                                            host.activity.notice(I18n.t(
                                                    "s_edit_saved"));
                                            host.refreshList(true);
                                        }
                                    });
                                } catch (final Throwable t) {
                                    host.activity.notice(String.valueOf(
                                            t.getMessage()));
                                }
                            }
                        });
                    }
                });
    }

    void showCloneDialog() {
        LinearLayout form = UiLayout.column(host.activity);
        form.addView(UiText.muted(host.activity, I18n.t("s_clone_desc")));
        form.addView(UiLayout.spacer(host.activity, 10));
        final EditText url = Widgets.input(host.activity,
                "https://github.com/usuario/repositorio", "");
        form.addView(Widgets.labeled(host.activity,
                I18n.t("s_clone_url"), url));
        final EditText branch = Widgets.input(host.activity, "main", "");
        Widgets.addSpaced(host.activity, form,
                Widgets.labeled(host.activity, I18n.t("s_clone_branch"),
                        branch), 10);
        Dialogs.custom(host.activity, I18n.t("s_clone_github"), form,
                I18n.t("s_clone_action"), new Runnable() {
                    @Override public void run() {
                        cloneGithub(url.getText().toString().trim(),
                                branch.getText().toString().trim());
                    }
                });
    }

    /**
     * Clone em segundo plano de verdade: o diálogo fecha, o
     * card de progresso aparece no topo da lista e o serviço
     * foreground segura o clone mesmo fora do app. A estrutura
     * original fica como veio; Gradle compila via Gradle.
     */
    void cloneGithub(final String url, final String branch) {
        if (url == null || url.trim().isEmpty()) {
            host.activity.notice(I18n.t("s_clone_url"));
            return;
        }
        com.opus.ide.core.CloneJobs.start(host.activity, url, branch);
        host.activity.notice(I18n.t("s_clone_starting"));
        if (host.cloneCards != null) host.cloneCards.updateNow();
    }

    void createProject(final ProjectConfig config) {
        host.activity.runAsync(new Runnable() {
            @Override public void run() {
                try {
                    final Models.ProjectInfo project =
                            ProjectManager.createProject(host.activity, config);
                    ProjectTheme themeToApply = host.pendingTheme != null
                            ? host.pendingTheme
                            : ProjectTheme.fromIde(
                                    !com.opus.ui.theme.Theme.isLight(),
                                    ThemeEditor.ideAccentHex());
                    themeToApply.apply(project.dir, config.useDx);
                    if (host.pendingIcon != null) {
                        if (host.pendingIcon.customXml
                                && host.pendingIcon.customXmlText != null) {
                            host.pendingIcon.applyCustomXml(project.dir,
                                    host.pendingIcon.customXmlText);
                        } else if (host.pendingIcon.image
                                && host.pendingIconImage != null) {
                            host.pendingIcon.applyImage(project.dir,
                                    host.pendingIconImage);
                        } else {
                            host.pendingIcon.applyXml(project.dir);
                        }
                    }
                    host.activity.postUi(new Runnable() {
                        @Override public void run() {
                            host.activity.notice(I18n.t("s492"));
                            host.activity.showProject(project);
                        }
                    });
                } catch (final Exception e) {
                    host.activity.postUi(new Runnable() {
                        @Override public void run() {
                            host.activity.notice(MainActivity.messageOf(e));
                        }
                    });
                }
            }
        });
    }
}
