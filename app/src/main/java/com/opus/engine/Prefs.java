package com.opus.engine;

import android.content.Context;
import android.content.SharedPreferences;

/** Preferências da IDE: tema, editor, instalação, logger e padrões de projeto. */
public final class Prefs {

    public static final String METHOD_AUTO = "auto";
    public static final String METHOD_SHIZUKU = "shizuku";
    public static final String METHOD_SESSION = "session";

    /** Destino do executar/build: celular ou ambiente local. */
    public static final String RUN_DEVICE = "device";
    public static final String RUN_LOCAL = "local";

    private Prefs() {}

    private static SharedPreferences sp(Context ctx) {
        return ctx.getSharedPreferences("opus_ide", Context.MODE_PRIVATE);
    }

    private static String getString(Context ctx, String key, String fallback) {
        return sp(ctx).getString(key, fallback);
    }

    private static void putString(Context ctx, String key, String value) {
        sp(ctx).edit().putString(key, value).apply();
    }

    private static boolean getBool(Context ctx, String key, boolean fallback) {
        return sp(ctx).getBoolean(key, fallback);
    }

    private static void putBool(Context ctx, String key, boolean value) {
        sp(ctx).edit().putBoolean(key, value).apply();
    }

    private static int getInt(Context ctx, String key, int fallback) {
        return sp(ctx).getInt(key, fallback);
    }

    private static void putInt(Context ctx, String key, int value) {
        sp(ctx).edit().putInt(key, value).apply();
    }

    private static long getLong(Context ctx, String key, long fallback) {
        return sp(ctx).getLong(key, fallback);
    }

    private static void putLong(Context ctx, String key, long value) {
        sp(ctx).edit().putLong(key, value).apply();
    }

    // Update pelo GitHub: versao recusada fica quieta por um tempo.
    public static String updateDismissedTag(Context ctx) {
        return getString(ctx, "update_dismissed_tag", "");
    }
    public static long updateDismissedAt(Context ctx) {
        return getLong(ctx, "update_dismissed_at", 0);
    }
    public static void setUpdateDismissed(Context ctx, String tag, long at) {
        putString(ctx, "update_dismissed_tag", tag);
        putLong(ctx, "update_dismissed_at", at);
    }

    // Tema
    public static String themeMode(Context ctx) { return getString(ctx, "theme_mode", "dark"); }
    public static void setThemeMode(Context ctx, String v) { putString(ctx, "theme_mode", v); }
    public static String accent(Context ctx) { return getString(ctx, "accent", "blue"); }
    public static void setAccent(Context ctx, String v) { putString(ctx, "accent", v); }
    /** Tonalidade da cor principal: -40 (escura) a +40 (clara), 0 = padrão. */
    public static int accentTonePrimary(Context ctx) {
        return clampTone(getInt(ctx, "accent_tone_primary", 0));
    }
    public static void setAccentTonePrimary(Context ctx, int v) {
        putInt(ctx, "accent_tone_primary", clampTone(v));
    }
    /** Tonalidade da cor secundária: -40 (escura) a +40 (clara), 0 = padrão. */
    public static int accentToneSecondary(Context ctx) {
        return clampTone(getInt(ctx, "accent_tone_secondary", 0));
    }
    public static void setAccentToneSecondary(Context ctx, int v) {
        putInt(ctx, "accent_tone_secondary", clampTone(v));
    }
    private static int clampTone(int v) {
        return Math.max(-40, Math.min(40, v));
    }
    /** Escala de UI em % (100 = automático/padrão do aparelho). */
    public static int uiScalePercent(Context ctx) { return getInt(ctx, "ui_scale", 100); }
    public static void setUiScalePercent(Context ctx, int v) { putInt(ctx, "ui_scale", v); }

    // Assinatura (senhas só nas prefs privadas da IDE)
    public static String signStorePassword(Context ctx, String projectKey) {
        return getString(ctx, "sign_store_" + projectKey, "");
    }
    public static void setSignStorePassword(Context ctx, String projectKey, String v) {
        putString(ctx, "sign_store_" + projectKey, v);
    }
    public static String signKeyPassword(Context ctx, String projectKey) {
        return getString(ctx, "sign_key_" + projectKey, "");
    }
    public static void setSignKeyPassword(Context ctx, String projectKey, String v) {
        putString(ctx, "sign_key_" + projectKey, v);
    }

    // Boas-vindas / ajuda
    public static boolean welcomeSeen(Context ctx) { return getBool(ctx, "welcome_seen", false); }
    public static void setWelcomeSeen(Context ctx, boolean v) { putBool(ctx, "welcome_seen", v); }

    // Instalação
    public static String installMethod(Context ctx) { return getString(ctx, "install_method", METHOD_AUTO); }
    public static void setInstallMethod(Context ctx, String v) { putString(ctx, "install_method", v); }
    public static boolean installAfterBuild(Context ctx) { return getBool(ctx, "install_after_build", false); }
    public static void setInstallAfterBuild(Context ctx, boolean v) { putBool(ctx, "install_after_build", v); }
    public static boolean launchAfterInstall(Context ctx) { return getBool(ctx, "launch_after_install", false); }
    public static void setLaunchAfterInstall(Context ctx, boolean v) { putBool(ctx, "launch_after_install", v); }
    /**
     * Ao apertar build/executar: "device" compila, instala e
     * abre no celular; "local" roda no ambiente de execução
     * e abre o preview em tela cheia, sem instalar.
     */
    public static String runTarget(Context ctx) { return getString(ctx, "run_target", RUN_DEVICE); }
    public static void setRunTarget(Context ctx, String v) { putString(ctx, "run_target", v); }
    public static boolean debugLog(Context ctx) {
        return getBool(ctx, "debug_log", true);
    }
    public static void setDebugLog(Context ctx, boolean v) {
        putBool(ctx, "debug_log", v);
    }
    public static boolean debugLifecycle(Context ctx) {
        return getBool(ctx, "debug_lifecycle", true);
    }
    public static void setDebugLifecycle(Context ctx, boolean v) {
        putBool(ctx, "debug_lifecycle", v);
    }
    public static boolean debugPerf(Context ctx) {
        return getBool(ctx, "debug_perf", false);
    }
    public static void setDebugPerf(Context ctx, boolean v) {
        putBool(ctx, "debug_perf", v);
    }
    public static boolean debugDialog(Context ctx) {
        return getBool(ctx, "debug_dialog", true);
    }
    public static void setDebugDialog(Context ctx, boolean v) {
        putBool(ctx, "debug_dialog", v);
    }
    public static boolean debugCollect(Context ctx) {
        return getBool(ctx, "debug_collect", true);
    }
    public static void setDebugCollect(Context ctx, boolean v) {
        putBool(ctx, "debug_collect", v);
    }
    public static boolean debugPaused(Context ctx) {
        return getBool(ctx, "debug_paused", false);
    }
    public static void setDebugPaused(Context ctx, boolean v) {
        putBool(ctx, "debug_paused", v);
    }
    public static String debugLevel(Context ctx) {
        return getString(ctx, "debug_level", "D");
    }
    public static void setDebugLevel(Context ctx, String v) {
        putString(ctx, "debug_level", v);
    }
    public static long debugClearSeq(Context ctx) {
        return sp(ctx).getLong("debug_clear_seq", 0);
    }
    public static long bumpDebugClearSeq(Context ctx) {
        long next = debugClearSeq(ctx) + 1;
        sp(ctx).edit().putLong("debug_clear_seq", next).apply();
        return next;
    }
    public static boolean runLocal(Context ctx) { return RUN_LOCAL.equals(runTarget(ctx)); }
    /**
     * Preview em processo isolado (:preview), padrão LIGADO:
     * crash nativo/System.exit/OOM do guest derrubam só o
     * preview, nunca a IDE. Desligado = modo embutido antigo
     * (mesmo processo), fallback declarado com aviso no log.
     * Vale no próximo launch; não troca sessão rodando.
     */
    public static boolean isolatedPreview(Context ctx) {
        return getBool(ctx, "preview_isolated", true);
    }
    public static void setIsolatedPreview(Context ctx, boolean v) {
        putBool(ctx, "preview_isolated", v);
    }
    /** Notificação com progresso do build fora do app. */
    public static boolean buildNotifications(Context ctx) { return getBool(ctx, "build_notifications", true); }
    public static void setBuildNotifications(Context ctx, boolean v) { putBool(ctx, "build_notifications", v); }
    /**
     * Sessão viva em segundo plano (foreground service
     * discreto), padrão LIGADO: sair do app não fecha a
     * IDE nem perde build/preview/editor. Desligado, o
     * Android/HyperOS pode matar o processo em segundo
     * plano e a volta restaura a sessão salva.
     */
    public static boolean keepAlive(Context ctx) { return getBool(ctx, "keep_alive", true); }
    public static void setKeepAlive(Context ctx, boolean v) { putBool(ctx, "keep_alive", v); }
    /** Copia o APK final para <projeto>/build/ no storage. */
    public static boolean copyApkToProjectBuild(Context ctx) { return getBool(ctx, "copy_apk_project_build", false); }
    public static void setCopyApkToProjectBuild(Context ctx, boolean v) { putBool(ctx, "copy_apk_project_build", v); }

    // NavBar / glass: só iOS flutuante ("floating") e botão
    // flat ("flat"). O tradicional saiu; quem estava nele
    // (ou em valor desconhecido) migra pro iOS e a
    // preferência é regravada já na leitura.
    public static String navStyle(Context ctx) {
        String v = getString(ctx, "nav_style", "floating");
        if (!"floating".equals(v) && !"flat".equals(v)) {
            putString(ctx, "nav_style", "floating");
            return "floating";
        }
        return v;
    }
    public static void setNavStyle(Context ctx, String v) {
        putString(ctx, "nav_style",
                "flat".equals(v) ? "flat" : "floating");
    }
    public static int glassOpacity(Context ctx) { return getInt(ctx, "glass_opacity", 85); }
    public static void setGlassOpacity(Context ctx, int v) { putInt(ctx, "glass_opacity", v); }
    public static int glassBlur(Context ctx) { return getInt(ctx, "glass_blur", 12); }
    public static void setGlassBlur(Context ctx, int v) { putInt(ctx, "glass_blur", v); }

    // Idioma
    public static String language(Context ctx) { return getString(ctx, "language", "pt-BR"); }
    public static void setLanguage(Context ctx, String v) { putString(ctx, "language", v); }

    // Editor
    public static int editorFontSize(Context ctx) { return getInt(ctx, "editor_font", 13); }
    public static void setEditorFontSize(Context ctx, int v) { putInt(ctx, "editor_font", v); }
    public static int editorTabWidth(Context ctx) { return getInt(ctx, "editor_tab", 4); }
    public static void setEditorTabWidth(Context ctx, int v) { putInt(ctx, "editor_tab", v); }
    public static boolean editorLineNumbers(Context ctx) { return getBool(ctx, "editor_lines", true); }
    public static boolean editorWrap(Context ctx) { return getBool(ctx, "editor_wrap", false); }
    public static void setEditorWrap(Context ctx, boolean v) { putBool(ctx, "editor_wrap", v); }
    public static void setEditorLineNumbers(Context ctx, boolean v) { putBool(ctx, "editor_lines", v); }
    public static boolean editorHighlight(Context ctx) { return getBool(ctx, "editor_highlight", true); }
    public static void setEditorHighlight(Context ctx, boolean v) { putBool(ctx, "editor_highlight", v); }
    public static boolean editorSyntaxColor(Context ctx) { return getBool(ctx, "editor_syntax_color", true); }
    public static void setEditorSyntaxColor(Context ctx, boolean v) { putBool(ctx, "editor_syntax_color", v); }
    public static boolean editorAutosave(Context ctx) { return getBool(ctx, "editor_autosave", false); }
    public static void setEditorAutosave(Context ctx, boolean v) { putBool(ctx, "editor_autosave", v); }
    public static boolean editorAutocomplete(Context ctx) { return getBool(ctx, "editor_autocomplete", true); }
    public static void setEditorAutocomplete(Context ctx, boolean v) { putBool(ctx, "editor_autocomplete", v); }
    public static boolean editorAutoIndent(Context ctx) { return getBool(ctx, "editor_auto_indent", true); }
    public static void setEditorAutoIndent(Context ctx, boolean v) { putBool(ctx, "editor_auto_indent", v); }
    public static boolean editorBracketPair(Context ctx) { return getBool(ctx, "editor_bracket_pair", true); }
    public static void setEditorBracketPair(Context ctx, boolean v) { putBool(ctx, "editor_bracket_pair", v); }
    public static boolean editorCurrentLine(Context ctx) { return getBool(ctx, "editor_current_line", true); }
    public static void setEditorCurrentLine(Context ctx, boolean v) { putBool(ctx, "editor_current_line", v); }
    public static boolean editorIndentGuides(Context ctx) { return getBool(ctx, "editor_indent_guides", true); }
    public static void setEditorIndentGuides(Context ctx, boolean v) { putBool(ctx, "editor_indent_guides", v); }
    public static boolean editorMinimap(Context ctx) { return getBool(ctx, "editor_minimap", false); }
    public static void setEditorMinimap(Context ctx, boolean v) { putBool(ctx, "editor_minimap", v); }
    public static boolean editorStickyScroll(Context ctx) { return getBool(ctx, "editor_sticky_scroll", false); }
    public static void setEditorStickyScroll(Context ctx, boolean v) { putBool(ctx, "editor_sticky_scroll", v); }
    public static boolean editorUseSpaces(Context ctx) { return getBool(ctx, "editor_use_spaces", true); }
    public static void setEditorUseSpaces(Context ctx, boolean v) { putBool(ctx, "editor_use_spaces", v); }

    // Preferências gerais
    public static boolean confirmDelete(Context ctx) { return getBool(ctx, "confirm_delete", true); }
    public static void setConfirmDelete(Context ctx, boolean v) { putBool(ctx, "confirm_delete", v); }
    public static String defaultProjectType(Context ctx) { return getString(ctx, "default_type", "java"); }
    public static void setDefaultProjectType(Context ctx, String v) { putString(ctx, "default_type", v); }
    public static String defaultJavaVersion(Context ctx) { return getString(ctx, "default_java", "8"); }
    public static void setDefaultJavaVersion(Context ctx, String v) { putString(ctx, "default_java", v); }
    public static boolean showHiddenFiles(Context ctx) { return getBool(ctx, "show_hidden", false); }
    public static void setShowHiddenFiles(Context ctx, boolean v) { putBool(ctx, "show_hidden", v); }
    /** Mostrar projetos arquivados na lista (padrão: não). */
    public static boolean showArchivedInList(Context ctx) { return getBool(ctx, "show_archived_in_list", false); }
    public static void setShowArchivedInList(Context ctx, boolean v) { putBool(ctx, "show_archived_in_list", v); }

    // Explorer: pastas expandidas e pasta selecionada, por projeto.
    // null = nunca salvo (primeira abertura usa o padrão).
    public static String explorerExpanded(Context ctx, String projectKey) {
        return sp(ctx).getString("explorer_expanded_" + projectKey.hashCode(), null);
    }
    public static void setExplorerExpanded(Context ctx, String projectKey, String v) {
        putString(ctx, "explorer_expanded_" + projectKey.hashCode(), v);
    }
    public static String explorerSelectedDir(Context ctx, String projectKey) {
        return getString(ctx, "explorer_dir_" + projectKey.hashCode(), "");
    }
    public static void setExplorerSelectedDir(Context ctx, String projectKey, String v) {
        putString(ctx, "explorer_dir_" + projectKey.hashCode(), v);
    }

    // AndroidLogger
    public static boolean loggerEnabled(Context ctx) { return getBool(ctx, "logger_enabled", true); }
    public static void setLoggerEnabled(Context ctx, boolean v) { putBool(ctx, "logger_enabled", v); }
    public static String loggerLevel(Context ctx) { return getString(ctx, "logger_level", "I"); }
    public static void setLoggerLevel(Context ctx, String v) { putString(ctx, "logger_level", v); }
    public static int loggerMaxLines(Context ctx) { return getInt(ctx, "logger_lines", 500); }
    public static void setLoggerMaxLines(Context ctx, int v) { putInt(ctx, "logger_lines", v); }
    public static boolean loggerSaveBuild(Context ctx) { return getBool(ctx, "logger_save_build", true); }
    public static void setLoggerSaveBuild(Context ctx, boolean v) { putBool(ctx, "logger_save_build", v); }

    // Pasta root dos projetos (storage) e permissões iniciais
    public static String projectsRootPath(Context ctx) {
        return getString(ctx, "projects_root", "");
    }
    public static void setProjectsRootPath(Context ctx, String v) {
        putString(ctx, "projects_root", v);
    }
    public static int initialPermissionStep(Context ctx) {
        return getInt(ctx, "initial_permission_step", 0);
    }
    public static void setInitialPermissionStep(Context ctx, int v) {
        // commit síncrono: se o processo morrer nas configurações do
        // Android, a cadeia não recomeça do zero na próxima abertura.
        sp(ctx).edit().putInt("initial_permission_step", v).commit();
    }

    // Estado
    public static String lastProject(Context ctx) { return getString(ctx, "last_project", ""); }
    public static void setLastProject(Context ctx, String v) { putString(ctx, "last_project", v); }

    public static void resetAll(Context ctx) {
        sp(ctx).edit().clear().apply();
    }
}