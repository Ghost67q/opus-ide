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

/** Configurações: instalação, Shizuku e permissões. */
public final class SettingsInstallSection {

    public final SettingsScreen host;

    public SettingsInstallSection(SettingsScreen host) {
        this.host = host;
    }

    View installMethodSection() {
        LinearLayout card = Widgets.section(host.activity, I18n.t("s550"),
                I18n.t("s551"));
        card.addView(Widgets.chipChoice(host.activity,
                new String[]{I18n.t("s104"), "Shizuku", I18n.t("s654")},
                new String[]{Prefs.METHOD_AUTO, Prefs.METHOD_SHIZUKU,
                        Prefs.METHOD_SESSION},
                Prefs.installMethod(host.activity),
                new Widgets.ChoiceListener() {
                    @Override public void onChoice(String value) {
                        Prefs.setInstallMethod(host.activity, value);
                        host.activity.notice(I18n.t("s552"));
                    }
                }), UiLayout.matchWrap());
        card.addView(UiLayout.spacer(host.activity, 10));
        card.addView(UiText.muted(host.activity,
                I18n.t("s553")
                        + I18n.t("s671")
                        + I18n.t("s554")
                        + I18n.t("s555")));
        Widgets.addSpaced(host.activity, card, UiRows.switchRow(host.activity,
                I18n.t("s556"),
                I18n.t("s557"),
                Prefs.installAfterBuild(host.activity), new UiRows.ToggleListener() {
                    @Override public void onToggle(boolean checked) {
                        Prefs.setInstallAfterBuild(host.activity, checked);
                    }
                }), 10);
        Widgets.addSpaced(host.activity, card, UiText.heading(
                host.activity, I18n.t("s_run_target")), 14);
        Widgets.addSpaced(host.activity, card, UiText.muted(
                host.activity, I18n.t("s_run_target_desc")), 4);
        Widgets.addSpaced(host.activity, card, Widgets.chipChoice(
                host.activity,
                new String[]{I18n.t("s_run_device"),
                        I18n.t("s_run_local")},
                new String[]{Prefs.RUN_DEVICE, Prefs.RUN_LOCAL},
                Prefs.runTarget(host.activity),
                new Widgets.ChoiceListener() {
                    @Override public void onChoice(String value) {
                        Prefs.setRunTarget(host.activity, value);
                        host.activity.notice(I18n.t("s552"));
                    }
                }), 8);
        return card;
    }

    // ---------- Shizuku ----------

    View shizukuSection() {
        LinearLayout card = Widgets.section(host.activity, I18n.t("s558"),
                I18n.t("s567"));
        boolean ready = ShizukuBridge.isBinderAlive() && ShizukuBridge.hasPermission();
        host.shizukuStatusRow = UiRows.statusRow(host.activity,
                ready ? Theme.SUCCESS : Theme.WARNING,
                ShizukuBridge.statusText(host.activity));
        card.addView(host.shizukuStatusRow);
        card.addView(UiLayout.spacer(host.activity, 8));
        host.shizukuDetail = UiText.muted(host.activity, "");
        card.addView(host.shizukuDetail);

        LinearLayout buttons = UiLayout.row(host.activity);
        android.widget.Button request = UiButtons.primary(host.activity, I18n.t("s559"),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        ShizukuBridge.requestPermission(host.activity,
                                new ShizukuBridge.PermissionCallback() {
                                    @Override
                                    public void onResult(final boolean granted) {
                                        host.activity.postUi(new Runnable() {
                                            @Override public void run() {
                                                host.activity.notice(granted
                                                        ? I18n.t("s_ui_shizuku_authorized")
                                                        : I18n.t("s560")
                                                        + I18n.t("s561"));
                                                host.refreshDynamic();
                                            }
                                        });
                                    }
                                });
                    }
                });
        buttons.addView(request, UiLayout.weight(1));
        android.widget.Button open = UiButtons.ghost(host.activity, I18n.t("s562"),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        if (ShizukuBridge.isInstalled(host.activity)) {
                            ShizukuBridge.openShizukuApp(host.activity);
                        } else {
                            host.activity.notice(I18n.t("s563"));
                        }
                    }
                });
        LinearLayout.LayoutParams openParams = UiLayout.weight(1);
        UiLayout.withMargins(host.activity, openParams, 10, 0, 0, 0);
        buttons.addView(open, openParams);
        Widgets.addSpaced(host.activity, card, buttons, 14);
        host.refreshDynamic();
        return card;
    }

    // ---------- permissões ----------

    View permissionsSection() {
        LinearLayout card = Widgets.section(host.activity, I18n.t("s500"),
                I18n.t("s564"));

        host.installPermissionRow = UiRows.valueRow(host.activity, I18n.t("s230"),
                I18n.t("s565"),
                Installer.canRequestInstalls(host.activity) ? I18n.t("s_ui_allowed") : I18n.t("s_ui_denied"),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        Installer.openInstallPermissionSettings(host.activity);
                    }
                });
        card.addView(host.installPermissionRow, UiLayout.matchWrap());
        card.addView(UiLayout.divider(host.activity));
        host.allFilesRow = UiRows.valueRow(host.activity, I18n.t("s225"),
                I18n.t("s566"),
                ProjectManager.hasAllFilesAccess() ? I18n.t("s_ui_allowed") : I18n.t("s_ui_denied"),
                new View.OnClickListener() {
                    @Override public void onClick(View v) { openAllFilesSettings(); }
                });
        card.addView(host.allFilesRow, UiLayout.matchWrap());
        card.addView(UiLayout.divider(host.activity));
        host.shizukuPermissionRow = UiRows.valueRow(host.activity, "Shizuku",
                I18n.t("s567"),
                ShizukuBridge.hasPermission() ? I18n.t("s_ui_authorized") : I18n.t("s518"),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        host.openShizuku();
                    }
                });
        card.addView(host.shizukuPermissionRow, UiLayout.matchWrap());
        if (Build.VERSION.SDK_INT >= 33) {
            card.addView(UiLayout.divider(host.activity));
            final boolean granted = host.activity.checkSelfPermission(
                    android.Manifest.permission.POST_NOTIFICATIONS)
                    == android.content.pm.PackageManager.PERMISSION_GRANTED;
            host.notificationsRow = UiRows.valueRow(host.activity, I18n.t("s568"),
                    I18n.t("s569"),
                    granted ? I18n.t("s_ui_allowed") : I18n.t("s_ui_denied"),
                    new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            host.activity.requestPermissions(new String[]{
                                    android.Manifest.permission.POST_NOTIFICATIONS}, 42);
                        }
                    });
            card.addView(host.notificationsRow, UiLayout.matchWrap());
        }
        card.addView(UiLayout.divider(host.activity));
        host.overlayPermissionRow = UiRows.valueRow(host.activity,
                I18n.t("s_overlay_title"),
                I18n.t("s_overlay_desc"),
                Settings.canDrawOverlays(host.activity)
                        ? I18n.t("s_ui_allowed") : I18n.t("s_ui_denied"),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        openOverlaySettings();
                    }
                });
        card.addView(host.overlayPermissionRow, UiLayout.matchWrap());
        return card;
    }

    void openOverlaySettings() {
        try {
            host.activity.startActivity(new Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + host.activity.getPackageName())));
        } catch (Exception e) {
            host.activity.notice(I18n.t("s127") + MainActivity.messageOf(e));
        }
    }

    void openAllFilesSettings() {
        try {
            Intent intent;
            if (Build.VERSION.SDK_INT >= 30) {
                intent = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        Uri.parse("package:" + host.activity.getPackageName()));
            } else {
                intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + host.activity.getPackageName()));
            }
            host.activity.startActivity(intent);
        } catch (Exception e) {
            host.activity.notice(I18n.t("s127") + MainActivity.messageOf(e));
        }
    }

    // ---------- preferências ----------
}
