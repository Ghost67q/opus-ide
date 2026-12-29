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
import com.opus.ide.core.KeepAliveService;
import com.opus.ide.core.MainActivity;
import com.opus.ide.components.Widgets;
import com.opus.ui.core.UiLayout;
import com.opus.ui.core.UiButtons;
import com.opus.ui.core.UiRows;
import com.opus.ui.core.UiText;

/** Configurações: preferências e logger. */
public final class SettingsPreferencesSection {

    public final SettingsScreen host;

    public SettingsPreferencesSection(SettingsScreen host) {
        this.host = host;
    }

    View preferencesSection() {
        LinearLayout card = Widgets.section(host.activity, I18n.t("s570"),
                I18n.t("s_ui_editor_and_ide_behavior"));

        Widgets.addSpaced(host.activity, card, UiText.sectionLabel(
                host.activity, I18n.t("s_editor_cat_appearance")), 4);

        card.addView(Widgets.stepper(host.activity, I18n.t("s_ui_editor_font_sp"),
                Prefs.editorFontSize(host.activity), 9, 32, 1,
                new Widgets.StepperListener() {
                    @Override public void onValue(int value) {
                        Prefs.setEditorFontSize(host.activity, value);
                    }
                }), UiLayout.matchWrap());
        Widgets.addSpaced(host.activity, card, Widgets.stepper(host.activity, I18n.t("s571"),
                Prefs.editorTabWidth(host.activity), 2, 8, 1,
                new Widgets.StepperListener() {
                    @Override public void onValue(int value) {
                        Prefs.setEditorTabWidth(host.activity, value);
                    }
                }), 8);
        Widgets.addSpaced(host.activity, card, UiRows.switchRow(host.activity,
                I18n.t("s572"), I18n.t("s573"),
                Prefs.editorLineNumbers(host.activity), new UiRows.ToggleListener() {
                    @Override public void onToggle(boolean checked) {
                        Prefs.setEditorLineNumbers(host.activity, checked);
                    }
                }), 8);
        Widgets.addSpaced(host.activity, card, UiRows.switchRow(host.activity,
                I18n.t("s574"), I18n.t("s_editor_highlight_desc"),
                Prefs.editorHighlight(host.activity), new UiRows.ToggleListener() {
                    @Override public void onToggle(boolean checked) {
                        Prefs.setEditorHighlight(host.activity, checked);
                    }
                }), 4);
        Widgets.addSpaced(host.activity, card, UiRows.switchRow(host.activity,
                I18n.t("s_editor_syntax_color"),
                I18n.t("s_editor_syntax_color_desc"),
                Prefs.editorSyntaxColor(host.activity),
                new UiRows.ToggleListener() {
                    @Override public void onToggle(boolean checked) {
                        Prefs.setEditorSyntaxColor(
                                host.activity, checked);
                    }
                }), 4);
        Widgets.addSpaced(host.activity, card, UiRows.switchRow(host.activity,
                I18n.t("s_editor_wrap"), I18n.t("s_editor_wrap_desc"),
                Prefs.editorWrap(host.activity), new UiRows.ToggleListener() {
                    @Override public void onToggle(boolean checked) {
                        Prefs.setEditorWrap(host.activity, checked);
                    }
                }), 4);
        Widgets.addSpaced(host.activity, card, UiRows.switchRow(host.activity,
                I18n.t("s_editor_current_line"),
                I18n.t("s_editor_current_line_desc"),
                Prefs.editorCurrentLine(host.activity),
                new UiRows.ToggleListener() {
                    @Override public void onToggle(boolean checked) {
                        Prefs.setEditorCurrentLine(host.activity, checked);
                    }
                }), 4);
        Widgets.addSpaced(host.activity, card, UiRows.switchRow(host.activity,
                I18n.t("s_editor_indent_guides"),
                I18n.t("s_editor_indent_guides_desc"),
                Prefs.editorIndentGuides(host.activity),
                new UiRows.ToggleListener() {
                    @Override public void onToggle(boolean checked) {
                        Prefs.setEditorIndentGuides(host.activity, checked);
                    }
                }), 4);
        Widgets.addSpaced(host.activity, card, UiRows.switchRow(host.activity,
                I18n.t("s_editor_minimap"), I18n.t("s_editor_minimap_desc"),
                Prefs.editorMinimap(host.activity),
                new UiRows.ToggleListener() {
                    @Override public void onToggle(boolean checked) {
                        Prefs.setEditorMinimap(host.activity, checked);
                    }
                }), 4);
        Widgets.addSpaced(host.activity, card, UiRows.switchRow(host.activity,
                I18n.t("s_editor_sticky"),
                I18n.t("s_editor_sticky_desc"),
                Prefs.editorStickyScroll(host.activity),
                new UiRows.ToggleListener() {
                    @Override public void onToggle(boolean checked) {
                        Prefs.setEditorStickyScroll(host.activity, checked);
                    }
                }), 4);

        Widgets.addSpaced(host.activity, card, UiText.sectionLabel(
                host.activity, I18n.t("s_editor_cat_editing")), 14);
        Widgets.addSpaced(host.activity, card, UiRows.switchRow(host.activity,
                I18n.t("s_editor_auto_indent"),
                I18n.t("s_editor_auto_indent_desc"),
                Prefs.editorAutoIndent(host.activity),
                new UiRows.ToggleListener() {
                    @Override public void onToggle(boolean checked) {
                        Prefs.setEditorAutoIndent(host.activity, checked);
                    }
                }), 4);
        Widgets.addSpaced(host.activity, card, UiRows.switchRow(host.activity,
                I18n.t("s_editor_bracket_pair"),
                I18n.t("s_editor_bracket_pair_desc"),
                Prefs.editorBracketPair(host.activity),
                new UiRows.ToggleListener() {
                    @Override public void onToggle(boolean checked) {
                        Prefs.setEditorBracketPair(host.activity, checked);
                    }
                }), 4);
        Widgets.addSpaced(host.activity, card, UiRows.switchRow(host.activity,
                I18n.t("s_editor_use_spaces"),
                I18n.t("s_editor_use_spaces_desc"),
                Prefs.editorUseSpaces(host.activity),
                new UiRows.ToggleListener() {
                    @Override public void onToggle(boolean checked) {
                        Prefs.setEditorUseSpaces(host.activity, checked);
                    }
                }), 4);

        Widgets.addSpaced(host.activity, card, UiText.sectionLabel(
                host.activity, I18n.t("s_editor_cat_features")), 14);
        Widgets.addSpaced(host.activity, card, UiRows.switchRow(host.activity,
                I18n.t("s_editor_autocomplete"),
                I18n.t("s_editor_autocomplete_desc"),
                Prefs.editorAutocomplete(host.activity),
                new UiRows.ToggleListener() {
                    @Override public void onToggle(boolean checked) {
                        Prefs.setEditorAutocomplete(host.activity, checked);
                    }
                }), 4);
        Widgets.addSpaced(host.activity, card, UiRows.switchRow(host.activity,
                I18n.t("s575"),
                I18n.t("s_ui_saves_when_leaving_the_editor_or_minimizing_the"),
                Prefs.editorAutosave(host.activity), new UiRows.ToggleListener() {
                    @Override public void onToggle(boolean checked) {
                        Prefs.setEditorAutosave(host.activity, checked);
                    }
                }), 4);
        Widgets.addSpaced(host.activity, card, UiRows.switchRow(host.activity,
                I18n.t("s576"), I18n.t("s577"),
                Prefs.confirmDelete(host.activity), new UiRows.ToggleListener() {
                    @Override public void onToggle(boolean checked) {
                        Prefs.setConfirmDelete(host.activity, checked);
                    }
                }), 4);
        Widgets.addSpaced(host.activity, card, UiRows.switchRow(host.activity,
                I18n.t("s578"), I18n.t("s579"),
                Prefs.showHiddenFiles(host.activity), new UiRows.ToggleListener() {
                    @Override public void onToggle(boolean checked) {
                        Prefs.setShowHiddenFiles(host.activity, checked);
                    }
                }), 4);

        Widgets.addSpaced(host.activity, card, UiRows.switchRow(host.activity,
                I18n.t("s_keepalive_toggle"),
                I18n.t("s_keepalive_desc"),
                Prefs.keepAlive(host.activity), new UiRows.ToggleListener() {
                    @Override public void onToggle(boolean checked) {
                        KeepAliveService.setEnabled(
                                host.activity, checked);
                        // Notificação negada não trava: o
                        // serviço sobe oculto. Avisar curto.
                        if (checked
                                && android.os.Build.VERSION.SDK_INT >= 33
                                && host.activity.checkSelfPermission(
                                        android.Manifest.permission
                                                .POST_NOTIFICATIONS)
                                        != android.content.pm
                                                .PackageManager
                                                .PERMISSION_GRANTED) {
                            host.activity.notice(
                                    I18n.t("s_keepalive_notif_off"));
                        }
                    }
                }), 4);
        Widgets.addSpaced(host.activity, card, Widgets.labeled(host.activity,
                I18n.t("s580"),
                Widgets.chipChoice(host.activity,
                        new String[]{"Java", "Kotlin", I18n.t("s_ui_both")},
                        new String[]{ProjectConfig.TYPE_JAVA,
                                ProjectConfig.TYPE_KOTLIN, ProjectConfig.TYPE_BOTH},
                        Prefs.defaultProjectType(host.activity),
                        new Widgets.ChoiceListener() {
                            @Override public void onChoice(String value) {
                                Prefs.setDefaultProjectType(host.activity, value);
                            }
                        })), 14);
        Widgets.addSpaced(host.activity, card, Widgets.labeled(host.activity,
                I18n.t("s581"),
                Widgets.chipChoice(host.activity,
                        new String[]{"8", "11", "17", "21"},
                        new String[]{"8", "11", "17", "21"},
                        Prefs.defaultJavaVersion(host.activity),
                        new Widgets.ChoiceListener() {
                            @Override public void onChoice(String value) {
                                Prefs.setDefaultJavaVersion(host.activity, value);
                            }
                        })), 14);
        return card;
    }

    // ---------- Logger ----------

    View loggerSection() {
        LinearLayout card = Widgets.section(host.activity, I18n.t("s_tx_cfg_21"),
                I18n.t("s582"));
        card.addView(UiRows.switchRow(host.activity, I18n.t("s_ui_logger_enabled"),
                I18n.t("s583"),
                Prefs.loggerEnabled(host.activity), new UiRows.ToggleListener() {
                    @Override public void onToggle(boolean checked) {
                        Prefs.setLoggerEnabled(host.activity, checked);
                    }
                }), UiLayout.matchWrap());
        Widgets.addSpaced(host.activity, card, UiRows.switchRow(host.activity,
                I18n.t("s584"),
                I18n.t("s585"),
                Prefs.loggerSaveBuild(host.activity), new UiRows.ToggleListener() {
                    @Override public void onToggle(boolean checked) {
                        Prefs.setLoggerSaveBuild(host.activity, checked);
                    }
                }), 4);
        Widgets.addSpaced(host.activity, card, Widgets.labeled(host.activity, I18n.t("s586"),
                Widgets.chipChoice(host.activity,
                        new String[]{"Debug", "Info", I18n.t("s_ui_warning"), I18n.t("s_ui_error_2")},
                        new String[]{"D", "I", "W", "E"},
                        Prefs.loggerLevel(host.activity),
                        new Widgets.ChoiceListener() {
                            @Override public void onChoice(String value) {
                                Prefs.setLoggerLevel(host.activity, value);
                            }
                        })), 12);
        Widgets.addSpaced(host.activity, card, Widgets.stepper(host.activity,
                I18n.t("s587"), Prefs.loggerMaxLines(host.activity), 100, 5000, 100,
                new Widgets.StepperListener() {
                    @Override public void onValue(int value) {
                        Prefs.setLoggerMaxLines(host.activity, value);
                    }
                }), 12);
        Widgets.addSpaced(host.activity, card,
                UiButtons.danger(host.activity, I18n.t("s589"),
                        new View.OnClickListener() {
                            @Override public void onClick(View v) {
                                host.activity.runAsync(new Runnable() {
                                    @Override public void run() {
                                        for (Models.ProjectInfo project
                                                : ProjectManager.listProjects(host.activity)) {
                                            AndroidLogger.clearProjectLog(host.activity, project.dir);
                                        }
                                        host.activity.notice(I18n.t("s_ui_logs_cleared"));
                                    }
                                });
                            }
                        }), 10);
        return card;
    }

    // ---------- especiais ----------
}
