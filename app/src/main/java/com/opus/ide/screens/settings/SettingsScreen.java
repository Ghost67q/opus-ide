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
import com.opus.ui.core.UiRows;

/**
 * Tela de configurações:
 * tema, preferências, especiais, permissões, conexão com o Shizuku,
 * Logger do debug injetado e método de instalar o aplicativo
 * (Shizuku ou instalador nativo do Android via pedido do sistema).
 */
public final class SettingsScreen {

    public final SettingsAboutSection aboutSection = new SettingsAboutSection(this);
    LinearLayout glassPreviewNav;
    TextView glassPreviewNotice;
    LinearLayout glassPreviewBox;
    public final SettingsAppearanceSection appearanceSection = new SettingsAppearanceSection(this);
    public final SettingsStorageSection storageSection = new SettingsStorageSection(this);
    public final SettingsInstallSection installSection = new SettingsInstallSection(this);
    public final SettingsPreferencesSection preferencesSection = new SettingsPreferencesSection(this);
    public final SettingsSpecialSection specialSection = new SettingsSpecialSection(this);
    public final SettingsLanguageSection languageSection = new SettingsLanguageSection(this);
    public final SettingsSignaturesSection signaturesSection = new SettingsSignaturesSection(this);
    public final SettingsBackupSection backupSection = new SettingsBackupSection(this);

    final MainActivity activity;
    final View rootView;
    LinearLayout sectionsBox;
    String openCategory;
    String backCategory;
    McpSettingsScreen mcpScreen;

    // Referências vivas para atualizar status sem reconstruir a tela.
    LinearLayout shizukuStatusRow;
    TextView shizukuDetail;
    LinearLayout installPermissionRow;
    LinearLayout allFilesRow;
    LinearLayout shizukuPermissionRow;
    LinearLayout notificationsRow;
    LinearLayout overlayPermissionRow;
    TextView rootPathView;
    TextView rootStatusView;

    public SettingsScreen(MainActivity activity) {
        this.activity = activity;
        this.rootView = build();
    }

    /** Raiz única da tela: nasce uma vez e fica viva. */
    public View root() {
        return rootView;
    }

    /** Categoria aberta (null = lista), pra sessão salva. */
    public String openCategoryName() {
        return openCategory;
    }

    public void onShow() {
        // Remonta a categoria aberta lendo Prefs/config frescos:
        // outra tela pode ter mudado o mesmo valor.
        if (openCategory != null) {
            openCategory(openCategory);
        }
    }

    /** Volta para a lista de categorias; true se tratou. */
    public boolean handleBack() {
        if (openCategory == null) return false;
        if (backCategory != null) {
            String target = backCategory;
            backCategory = null;
            openCategory(target);
        } else {
            showCategories();
        }
        return true;
    }

    /** Sub-sessão do Shizuku, aberta pela opção em Permissões. */
    void openShizuku() {
        backCategory = "permissions";
        openCategory("shizuku");
    }

    View build() {
        LinearLayout root = UiLayout.column(activity);
        UiLayout.padding(activity, root, 18, 18, 18, 18);
        root.addView(Widgets.header(activity, I18n.t("s_nav_settings"),
                I18n.t("s493"),
                null, null));
        root.addView(UiLayout.spacer(activity, 16));
        sectionsBox = UiLayout.column(activity);
        root.addView(sectionsBox, UiLayout.matchWrap());
        buildSections();
        return UiLayout.scroll(activity, root);
    }

    /**
     * Configurações separadas por categoria: a tela inicial é uma
     * lista curta e cada categoria abre sua própria tela, montada
     * só quando aberta (antes eram 11 seções empilhadas e todas
     * verificadas de uma vez).
     */
    void buildSections() {
        showCategories();
    }

    void showCategories() {
        openCategory = null;
        backCategory = null;
        activity.saveSessionState(false);
        sectionsBox.removeAllViews();
        addSection(sectionsBox, aboutSection.summarySection());
        LinearLayout group = UiRows.card(activity);
        UiLayout.padding(activity, group, 6, 6, 6, 6);
        addCategory(group, "?", I18n.t("s_ui_help"),
                I18n.t("s494"), "help", true);
        addCategory(group, "◐", I18n.t("s495"),
                I18n.t("s667"), "theme", false);
        addCategory(group, "▦", I18n.t("s496"),
                I18n.t("s497"), "projects", false);
        addCategory(group, "↺", I18n.t("s_backup_title"),
                I18n.t("s_backup_subtitle"), "backup", false);
        addCategory(group, "▤", I18n.t("s_proj_archived"),
                I18n.t("s_arch_subtitle"), "archived", false);
        addCategory(group, "⬇", I18n.t("s498"),
                I18n.t("s499"), "install", false);
        addCategory(group, "✓", I18n.t("s500"),
                I18n.t("s501"),
                "permissions", false);
        addCategory(group, "≡", I18n.t("s502"),
                I18n.t("s503"),
                "preferences", false);
        addCategory(group, "🌐", I18n.t("s668"),
                I18n.t("s669"),
                "language", false);
        addCategory(group, "☰", I18n.t("s_tx_cfg_21"),
                I18n.t("s504"), "logger", false);
        addCategory(group, "⚙", I18n.t("s106"),
                I18n.t("s505"),
                "advanced", false);
        addCategory(group, "✎", I18n.t("s_ui_signatures"),
                I18n.t("s506"),
                "signatures", false);
        addCategory(group, "⬡", I18n.t("s507"),
                I18n.t("s508"), "mcp", false);
        addCategory(group, "i", I18n.t("s_ui_about"),
                I18n.t("s509"), "about", false);
        sectionsBox.addView(group, UiLayout.matchWrap());
        UiStyle.applyTheme(sectionsBox);
    }

    void addCategory(LinearLayout group, String icon, String title,
                             String subtitle, final String category,
                             boolean first) {
        if (!first) {
            View divider = UiLayout.divider(activity);
            LinearLayout.LayoutParams params = UiLayout.lp(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    Math.max(1, Theme.dp(activity, 1)));
            UiLayout.withMargins(activity, params, 62, 0, 0, 0);
            group.addView(divider, params);
        }
        LinearLayout row = UiLayout.row(activity);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        UiLayout.padding(activity, row, 10, 12, 6, 12);
        Ui.Style style = UiStyle.styleOf(row);
        style.bgRole = Theme.ROLE_SURFACE;
        style.radiusDp = 14;
        style.ripple = true;
        UiStyle.applyStyle(row);
        TextView avatar = Widgets.avatar(activity, icon, Theme.ROLE_ACCENT);
        avatar.setTextSize(16);
        avatar.setLayoutParams(UiLayout.lp(Theme.dp(activity, 40), Theme.dp(activity, 40)));
        row.addView(avatar);
        LinearLayout texts = UiLayout.column(activity);
        texts.addView(UiText.text(activity, title, 15, Theme.TEXT, false));
        texts.addView(UiText.caption(activity, subtitle));
        LinearLayout.LayoutParams textParams = UiLayout.weight(1);
        UiLayout.withMargins(activity, textParams, 12, 0, 0, 0);
        row.addView(texts, textParams);
        TextView chevron = UiText.text(activity, "›", 20, Theme.FAINT, false);
        UiLayout.padding(activity, chevron, 8, 0, 6, 0);
        row.addView(chevron);
        row.setClickable(true);
        row.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openCategory(category); }
        });
        group.addView(row, UiLayout.matchWrap());
    }

    public void openCategory(String category) {
        openCategory = category;
        sectionsBox.removeAllViews();
        TextView back = UiText.text(activity, I18n.t("s510"), 16,
                Theme.ACCENT, false);
        back.setClickable(true);
        UiLayout.padding(activity, back, 0, 4, 12, 10);
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { handleBack(); }
        });
        sectionsBox.addView(back);
        if ("help".equals(category)) {
            addSection(sectionsBox, aboutSection.helpSection());
        } else if ("theme".equals(category)) {
            addSection(sectionsBox, appearanceSection.themeSection());
        } else if ("projects".equals(category)) {
            addSection(sectionsBox, storageSection.projectsRootSection());
        } else if ("backup".equals(category)) {
            addSection(sectionsBox, backupSection.backupSection());
        } else if ("archived".equals(category)) {
            addSection(sectionsBox, backupSection.archivedSection());
        } else if ("install".equals(category)) {
            addSection(sectionsBox, installSection.installMethodSection());
        } else if ("shizuku".equals(category)) {
            addSection(sectionsBox, installSection.shizukuSection());
        } else if ("permissions".equals(category)) {
            addSection(sectionsBox, installSection.permissionsSection());
        } else if ("preferences".equals(category)) {
            addSection(sectionsBox, preferencesSection.preferencesSection());
        } else if ("language".equals(category)) {
            addSection(sectionsBox, languageSection.languageSection());
        } else if ("logger".equals(category)) {
            addSection(sectionsBox, preferencesSection.loggerSection());
        } else if ("advanced".equals(category)) {
            addSection(sectionsBox, specialSection.specialSection());
        } else if ("signatures".equals(category)) {
            addSection(sectionsBox, signaturesSection.signaturesSection());
        } else if ("mcp".equals(category)) {
            if (mcpScreen == null) mcpScreen = new McpSettingsScreen(activity);
            addSection(sectionsBox, mcpScreen.root());
        } else if ("about".equals(category)) {
            addSection(sectionsBox, aboutSection.aboutSection());
            addSection(sectionsBox, aboutSection.creditsSection());
        }
        activity.saveSessionState(false);
        UiStyle.applyTheme(sectionsBox);
        refreshDynamic();
    }

    /** Atualiza Shizuku/permissões nas views que já existem. */
    public void refreshDynamic() {
        try {
            boolean ready = ShizukuBridge.isBinderAlive()
                    && ShizukuBridge.hasPermission();
            updateStatusRow(shizukuStatusRow,
                    ready ? Theme.ROLE_SUCCESS : Theme.ROLE_WARNING,
                    ShizukuBridge.statusText(activity));
            if (shizukuDetail != null) {
                int version = ShizukuBridge.apiVersion();
                shizukuDetail.setText(
                        I18n.t("s_ui_installed") + (ShizukuBridge.isInstalled(activity) ? I18n.t("s_ui_yes") : I18n.t("s511"))
                                + I18n.t("s_ui_running") + (ShizukuBridge.isBinderAlive() ? I18n.t("s_ui_yes") : I18n.t("s511"))
                                + I18n.t("s512") + (ShizukuBridge.hasPermission() ? I18n.t("s_ui_yes") : I18n.t("s511"))
                                + (version > 0 ? " · API v" + version : ""));
            }
            updateValueRow(installPermissionRow,
                    Installer.canRequestInstalls(activity) ? I18n.t("s_ui_allowed") : I18n.t("s_ui_denied"));
            updateValueRow(allFilesRow,
                    ProjectManager.hasAllFilesAccess() ? I18n.t("s_ui_allowed") : I18n.t("s_ui_denied"));
            if (rootPathView != null) {
                rootPathView.setText(ProjectManager.configuredRoot(activity)
                        .getAbsolutePath());
            }
            if (rootStatusView != null) {
                rootStatusView.setText(ProjectManager.usingStorageRoot(activity)
                        ? I18n.t("s513")
                        + I18n.t("s514")
                        : I18n.t("s515")
                        + I18n.t("s516")
                        + I18n.t("s517"));
            }
            updateValueRow(shizukuPermissionRow,
                    ShizukuBridge.hasPermission() ? I18n.t("s_ui_authorized") : I18n.t("s518"));
            updateValueRow(overlayPermissionRow,
                    Settings.canDrawOverlays(activity) ? I18n.t("s_ui_allowed") : I18n.t("s_ui_denied"));
            if (notificationsRow != null && Build.VERSION.SDK_INT >= 33) {
                boolean granted = activity.checkSelfPermission(
                        android.Manifest.permission.POST_NOTIFICATIONS)
                        == android.content.pm.PackageManager.PERMISSION_GRANTED;
                updateValueRow(notificationsRow, granted ? I18n.t("s_ui_allowed") : I18n.t("s_ui_denied"));
            }
        } catch (Throwable ignored) {}
    }

    void updateStatusRow(LinearLayout row, int dotRole, String text) {
        if (row == null || row.getChildCount() < 2) return;
        View dot = row.getChildAt(0);
        Ui.Style style = UiStyle.styleOf(dot);
        style.statusDot = true;
        style.bgRole = dotRole;
        UiStyle.applyStyle(dot);
        View label = row.getChildAt(1);
        if (label instanceof TextView) ((TextView) label).setText(text);
    }

    void updateValueRow(LinearLayout row, String value) {
        if (row == null) return;
        for (int i = 0; i < row.getChildCount(); i++) {
            View child = row.getChildAt(i);
            if (child instanceof TextView
                    && !"›".equals(((TextView) child).getText().toString())) {
                ((TextView) child).setText(value);
                return;
            }
        }
    }

    void addSection(LinearLayout root, View section) {
        root.addView(section, UiLayout.matchWrap());
        root.addView(UiLayout.spacer(activity, 14));
    }
}
