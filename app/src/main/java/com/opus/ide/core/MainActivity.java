package com.opus.ide.core;

import android.app.Activity;
import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.Window;
import android.view.inputmethod.InputMethodManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import com.opus.engine.CrashLogger;
import com.opus.engine.InstallReceiver;
import com.opus.engine.Installer;
import com.opus.engine.Files;
import com.opus.engine.Models;
import com.opus.engine.Prefs;
import com.opus.engine.ProjectManager;
import com.opus.engine.ShizukuBridge;
import com.opus.engine.Toolchain;
import com.opus.engine.mcp.McpHost;
import com.opus.engine.mcp.McpManager;
import com.opus.ui.core.I18n;
import com.opus.ui.components.BottomNav;
import com.opus.ui.components.Dialogs;
import com.opus.ui.theme.Theme;
import com.opus.ui.core.Ui;

import java.io.File;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import com.opus.ide.screens.build.BuildSettingsScreen;
import com.opus.ide.screens.editor.EditorScreen;
import com.opus.ide.navigation.FlatNavButton;
import com.opus.ide.components.Help;
import com.opus.ide.screens.project.ProjectScreen;
import com.opus.ide.screens.projects.ProjectsScreen;
import com.opus.ide.screens.settings.SettingsScreen;
import com.opus.ide.screens.setup.ToolchainSetupScreen;
import com.opus.ui.core.UiStyle;
import com.opus.ui.core.UiLayout;
import com.opus.ui.core.UiRows;

/**
 * Opus IDE — IDE Android feita do zero em Java puro
 * (sem Kotlin no código da IDE, sem AndroidX), com as ferramentas
 * do Opus integradas dentro do próprio app:
 * ECJ, D8, apksigner, aapt2 nativo, android.jar, kotlin-stdlib
 * e a API do Rikka para o Shizuku. Sem motor em JavaScript.
 *
 * Estrutura separada para facilitar alterações:
 *   ui-lib     -> tema e componentes (com.opus.ui)
 *   engine-lib -> projetos, build, Maven, instalador, Shizuku
 *                 (com.opus.engine)
 *   app        -> telas da IDE (este pacote)
 *
 * Navegação: as quatro telas nascem uma vez e ficam vivas na
 * mesma Activity. Alternar entre elas só muda a visibilidade e
 * atualiza os dados — nada é reconstruído, então busca, rolagem,
 * editor, log de build e configurações não se perdem.
 * Trocar o tema repinta as views existentes (Ui.applyTheme),
 * sem recriar a Activity.
 */
public class MainActivity extends Activity {

    public final PermissionFlow permissionFlow = new PermissionFlow(this);
    final java.util.Map<View, Integer> screenThemeVersions =
            new java.util.HashMap<View, Integer>();
    int themeVersion;
    public final NavThemeController navTheme = new NavThemeController(this);
    public final InstallActions installActions = new InstallActions(this);
    public final LanguageActions languageActions = new LanguageActions(this);

    public static final int TAB_PROJECTS = 0;
    public static final int TAB_SETTINGS = 1;

    public final Handler handler = new Handler(Looper.getMainLooper());
    public final ExecutorService executor = Executors.newCachedThreadPool();

    public Models.ProjectInfo currentProject;
    /** Aba do projeto para onde o editor volta ao fechar. */
    private int editorReturnTab = ProjectScreen.TAB_FILES;
    public Models.BuildResult lastBuild;
    public BuildNotifications buildNotifications;
    public String toolchainStatus = I18n.t("s_ui_preparing_tools");

    FrameLayout root;
    FrameLayout content;
    /** Visualizador em tela cheia sobre o conteúdo, se houver. */
    private View contentOverlay;
    private Runnable contentOverlayRemoved;
    BottomNav nav;
    FlatNavButton flatNav;
    File lastInstallApk;
    ProjectsScreen projectsScreen;
    ProjectScreen projectScreen;
    EditorScreen editorScreen;
    SettingsScreen settingsScreen;
    BuildSettingsScreen buildSettingsScreen;
    ToolchainSetupScreen setupScreen;
    boolean setupOnDemand;
    Models.ProjectInfo setupReturnProject;
    String currentScreen = "";
    // A tela atual mostra navegação? Quem decide qual NavBar
    // aparece (barra ou bolinha) é o NavThemeController.
    boolean navForScreen = true;
    boolean resumed;
    boolean awaitingPermissionSettings;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        CrashLogger.install(this);
        ShizukuBridge.init();
        com.opus.ui.core.I18n.load(this, Prefs.language(this));
        com.opus.engine.EngineTexts.setProvider(
                new com.opus.engine.EngineTexts.Provider() {
                    public String t(String key) {
                        return com.opus.ui.core.I18n.t(key);
                    }
                });
        buildNotifications = new BuildNotifications(this);
        // Sessão viva em segundo plano (padrão ligado,
        // toggle em Preferências). Já no onCreate pra
        // cobrir também a tela de setup da toolchain.
        KeepAliveService.sync(this);
        Theme.setUiScale(Prefs.uiScalePercent(this) / 100f);
        Theme.apply(this, Prefs.themeMode(this), Prefs.accent(this),
                Prefs.accentTonePrimary(this),
                Prefs.accentToneSecondary(this));
        navTheme.applyWindowTheme();

        McpHostSetup.install(this);
        if (McpManager.get(this).enabled()) {
            McpManager.get(this).start();
        }
        projectsScreen = new ProjectsScreen(this);
        projectScreen = new ProjectScreen(this);
        editorScreen = new EditorScreen(this);
        settingsScreen = new SettingsScreen(this);
        buildSettingsScreen = new BuildSettingsScreen(this);

        // Raiz em camadas: conteúdo em tela cheia e a
        // navegação flutuando por cima, sem box/faixa de
        // fundo atrás dela (o glass do iOS vê o conteúdo).
        root = new FrameLayout(this);
        UiStyle.tagSolidBackground(root, Theme.ROLE_BG);

        content = new FrameLayout(this);
        root.addView(content, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));

        // Telas criadas uma única vez; alternar é só visibilidade.
        addScreen(projectsScreen.root());
        addScreen(projectScreen.root());
        addScreen(editorScreen.root());
        addScreen(settingsScreen.root());
        addScreen(buildSettingsScreen.root());

        nav = new BottomNav(this,
                new String[]{I18n.t("s_nav_projects"), I18n.t("s_nav_settings")},
                new String[]{"layout-grid", "settings"},
                TAB_PROJECTS,
                new BottomNav.Listener() {
                    @Override public void onSelect(int index) {
                        if (index == TAB_PROJECTS) showProjects();
                        else showSettings();
                    }
                });
        FrameLayout.LayoutParams navParams =
                new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.WRAP_CONTENT);
        navParams.gravity = android.view.Gravity.BOTTOM;
        root.addView(nav, navParams);
        flatNav = navTheme.createFlatNav();
        root.addView(flatNav, navTheme.flatNavParams());
        setContentView(root);
        // Aplica o estilo de NavBar salvo já na abertura
        // (iOS flutuante ou botão flat; tradicional migrou).
        navTheme.applyNavStyle();

        InstallReceiver.setListener(new InstallReceiver.Listener() {
            @Override public void onPendingUserAction() {
                notice(I18n.t("s215"));
            }
            @Override public void onSuccess(String message) {
                notice(I18n.t("s216"));
                installActions.launchInstalledAppIfEnabled();
            }
            @Override public void onFailure(String message) {
                notice(message);
            }
        });

        if (!Toolchain.isCurrent(this)) {
            setupOnDemand = false;
            ensureSetupScreen();
            setScreen("setup", setupScreen.root(), false);
            setupScreen.start();
            return;
        }
        enterIde();
    }

    void enterIde() {
        prepareToolchain();
        String restore = getSharedPreferences("opus_ide", MODE_PRIVATE)
                .getString("ui_restore", "");
        if (!restore.isEmpty()) {
            getSharedPreferences("opus_ide", MODE_PRIVATE).edit()
                    .remove("ui_restore").apply();
        }
        String tab = getIntent() == null ? null : getIntent().getStringExtra("tab");
        if (restore.startsWith("settings")) {
            showSettings();
            int colon = restore.indexOf(':');
            if (colon >= 0) {
                settingsScreen.openCategory(restore.substring(colon + 1));
            }
        } else if ("settings".equals(tab)) showSettings();
        else if (!restoreSession() && !restoreLastProject()) {
            showProjects();
        }
        handleBuildNotificationIntent(getIntent());
        showCrashReportIfAny();
        handler.postDelayed(new Runnable() {
            @Override public void run() { permissionFlow.continueInitialPermissions(); }
        }, 1200);
        if (!com.opus.engine.Prefs.welcomeSeen(this)) {
            com.opus.engine.Prefs.setWelcomeSeen(this, true);
            handler.postDelayed(new Runnable() {
                @Override public void run() {
                    if (isAlive()) Help.showWelcome(MainActivity.this);
                }
            }, 600);
        }
    }

    public void refreshProjects() {
        if (projectsScreen != null) projectsScreen.refreshList();
    }



    public void onRequestPermissionsResult(int requestCode,
                                           String[] permissions,
                                           int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == 100) {
            handler.postDelayed(new Runnable() {
                @Override public void run() { permissionFlow.continueInitialPermissions(); }
            }, 400);
        }
        if ("settings".equals(currentScreen)) settingsScreen.refreshDynamic();
    }

    void addScreen(View view) {
        view.setVisibility(View.GONE);
        content.addView(view, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
    }








    public boolean isAlive() {
        return !isFinishing() && !isDestroyed();
    }

    /** Roda em segundo plano capturando qualquer erro (inclusive Error). */
    public void runAsync(final Runnable task) {
        try {
            executor.execute(new Runnable() {
                @Override public void run() {
                    try {
                        task.run();
                    } catch (Throwable t) {
                        CrashLogger.record(MainActivity.this, "tarefa", t);
                        notice(I18n.t("s_ui_error") + messageOf(t));
                    }
                }
            });
        } catch (Throwable t) {
            notice(I18n.t("s_ui_error") + messageOf(t));
        }
    }

    public static String messageOf(Throwable t) {
        if (t == null) return I18n.t("s_tx_cfg_20");
        String message = t.getMessage();
        if (message == null || message.trim().isEmpty()) {
            message = t.getClass().getSimpleName();
        }
        return message;
    }

    /** Posta na tela só se a Activity ainda estiver viva. */
    public void postUi(final Runnable task) {
        handler.post(new Runnable() {
            @Override public void run() {
                if (!isAlive()) return;
                try {
                    task.run();
                } catch (Throwable t) {
                    CrashLogger.record(MainActivity.this, I18n.t("s238"), t);
                    notice(I18n.t("s_ui_error") + messageOf(t));
                }
            }
        });
    }

    void prepareToolchain() {
        // Já extraído nesta versão: nada a verificar em background.
        if (Toolchain.isCurrent(this)) {
            toolchainStatus = I18n.t("s239");
            projectsScreen.refreshStatus();
            return;
        }
        runAsync(new Runnable() {
            @Override public void run() {
                try {
                    Toolchain.ensureExtracted(MainActivity.this,
                            new Toolchain.Progress() {
                                @Override
                                public void onProgress(final String message, float f) {
                                    postUi(new Runnable() {
                                        @Override public void run() {
                                            toolchainStatus = message;
                                            projectsScreen.refreshStatus();
                                        }
                                    });
                                }
                            });
                    postUi(new Runnable() {
                        @Override public void run() {
                            toolchainStatus = I18n.t("s239");
                            projectsScreen.refreshStatus();
                        }
                    });
                } catch (final Throwable t) {
                    postUi(new Runnable() {
                        @Override public void run() {
                            toolchainStatus = I18n.t("s_ui_tools_failed")
                                    + messageOf(t);
                            projectsScreen.refreshStatus();
                        }
                    });
                }
            }
        });
    }

    /**
     * Visualizador em tela cheia sobre a tela atual: a
     * estrutura do app some e a tela de baixo fica viva
     * (explorador com caminho/expansão/rolagem intactos).
     * Trocar de tela tira o overlay e avisa quem abriu.
     */
    public void showContentOverlay(View view, Runnable onRemoved) {
        hideContentOverlay();
        contentOverlay = view;
        contentOverlayRemoved = onRemoved;
        content.addView(view, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
        UiStyle.applyTheme(view);
    }

    /** Fecha o visualizador sem avisar (quem fecha já sabe). */
    public void hideContentOverlay() {
        if (contentOverlay != null
                && contentOverlay.getParent() == content) {
            content.removeView(contentOverlay);
        }
        contentOverlay = null;
        contentOverlayRemoved = null;
    }

    void setScreen(String name, View view, boolean showNav) {
        navForScreen = showNav;
        if (name.equals(currentScreen)) {
            saveSessionState(false);
            if (navTheme != null) navTheme.applyNavStyle();
            Integer applied = screenThemeVersions.get(view);
            if (applied == null
                    || applied.intValue() != themeVersion) {
                UiStyle.applyTheme(view);
                screenThemeVersions.put(view, themeVersion);
            }
            return;
        }
        currentScreen = name;
        if (contentOverlay != null) {
            Runnable removed = contentOverlayRemoved;
            hideContentOverlay();
            if (removed != null) removed.run();
        }
        hideKeyboard();
        projectsScreen.root().setVisibility(
                view == projectsScreen.root() ? View.VISIBLE : View.GONE);
        projectScreen.root().setVisibility(
                view == projectScreen.root() ? View.VISIBLE : View.GONE);
        editorScreen.root().setVisibility(
                view == editorScreen.root() ? View.VISIBLE : View.GONE);
        settingsScreen.root().setVisibility(
                view == settingsScreen.root() ? View.VISIBLE : View.GONE);
        buildSettingsScreen.root().setVisibility(
                view == buildSettingsScreen.root() ? View.VISIBLE : View.GONE);
        if (setupScreen != null) setupScreen.root().setVisibility(
                view == setupScreen.root() ? View.VISIBLE : View.GONE);
        // Nunca mostrar a barra por conta própria: no estilo
        // flat quem aparece é a bolinha, e os dois juntos era o
        // conflito ao navegar entre projetos/configurações.
        if (navTheme != null) navTheme.applyNavStyle();
        Integer applied = screenThemeVersions.get(view);
        if (applied == null || applied.intValue() != themeVersion) {
            UiStyle.applyTheme(view);
            screenThemeVersions.put(view, themeVersion);
        }
        saveSessionState(false);
    }

    void hideKeyboard() {
        try {
            View focus = getCurrentFocus();
            if (focus != null) focus.clearFocus();
            InputMethodManager imm = (InputMethodManager)
                    getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null && root != null) {
                imm.hideSoftInputFromWindow(root.getWindowToken(), 0);
            }
        } catch (Throwable ignored) {}
    }

    /** Projeto pelo caminho salvo, ou null se sumiu. */
    private Models.ProjectInfo findProject(String path) {
        try {
            if (path == null || path.isEmpty()) return null;
            if (!new java.io.File(path).isDirectory()) return null;
            for (Models.ProjectInfo info
                    : ProjectManager.listProjects(this)) {
                if (info.dir.getAbsolutePath().equals(path)) {
                    return info;
                }
            }
        } catch (Throwable ignored) {}
        return null;
    }

    /** Reabre o projeto onde estava ao fechar a IDE. */
    private boolean restoreLastProject() {
        Models.ProjectInfo info = findProject(Prefs.lastProject(this));
        if (info == null) {
            Prefs.setLastProject(this, "");
            return false;
        }
        showProject(info);
        return true;
    }

    /**
     * Sessão da UI salva nas mesmas prefs do ui_restore e
     * do último projeto (nada de armazenamento novo):
     * tela, projeto, aba, arquivo e posição do editor,
     * categoria das configurações. Salva ao navegar e,
     * com commit síncrono, no onPause. Se o processo
     * morrer apesar do serviço de sessão, a próxima
     * abertura volta pra onde estava. Texto não salvo do
     * editor não entra: quem cobre é o autosave opcional
     * que já existe.
     */
    public void saveSessionState(boolean commit) {
        try {
            String screen = currentScreen;
            if (screen == null || screen.isEmpty()
                    || "setup".equals(screen)) {
                return;
            }
            boolean inProject = "project".equals(screen)
                    || "editor".equals(screen)
                    || "buildSettings".equals(screen);
            String projectPath = "";
            if (inProject && currentProject != null
                    && currentProject.dir != null) {
                projectPath = currentProject.dir.getAbsolutePath();
            }
            int tab = projectScreen == null
                    ? ProjectScreen.TAB_FILES : projectScreen.tab;
            String filePath = "";
            int line = 1;
            int column = 1;
            if ("editor".equals(screen) && editorScreen != null) {
                File file = editorScreen.currentFile();
                if (file != null) filePath = file.getAbsolutePath();
                int[] cursor = editorScreen.cursorLineColumn();
                line = cursor[0];
                column = cursor[1];
            }
            String category = "";
            if ("settings".equals(screen) && settingsScreen != null
                    && settingsScreen.openCategoryName() != null) {
                category = settingsScreen.openCategoryName();
            }
            android.content.SharedPreferences.Editor editor =
                    getSharedPreferences("opus_ide", MODE_PRIVATE)
                            .edit()
                            .putString("session_screen", screen)
                            .putString("session_project", projectPath)
                            .putInt("session_tab", tab)
                            .putInt("session_return_tab", editorReturnTab)
                            .putString("session_file", filePath)
                            .putInt("session_line", line)
                            .putInt("session_column", column)
                            .putString("session_category", category);
            if (commit) editor.commit();
            else editor.apply();
        } catch (Throwable ignored) {}
    }

    private int validProjectTab(int tab) {
        if (tab < ProjectScreen.TAB_FILES
                || tab > ProjectScreen.TAB_PLUGINS) {
            return ProjectScreen.TAB_FILES;
        }
        // selectTab já trata MCP oculto e EXEC; aqui é só
        // não confiar em valor salvo fora do intervalo.
        return tab;
    }

    /**
     * Volta pra onde estava: tela, aba, arquivo e cursor.
     * Qualquer peça que sumiu (projeto/arquivo apagado)
     * cai no comportamento antigo (último projeto/lista),
     * nunca numa tela quebrada.
     */
    private boolean restoreSession() {
        try {
            android.content.SharedPreferences prefs =
                    getSharedPreferences("opus_ide", MODE_PRIVATE);
            String screen = prefs.getString("session_screen", "");
            if (screen == null || screen.isEmpty()) return false;
            if ("projects".equals(screen)) {
                showProjects();
                return true;
            }
            if ("settings".equals(screen)) {
                showSettings();
                String category =
                        prefs.getString("session_category", "");
                // Só categoria conhecida: salva de versão
                // antiga não abre tela vazia.
                if (category != null && ("|help|theme|projects"
                        + "|install|permissions|preferences"
                        + "|language|logger|advanced|signatures"
                        + "|mcp|about|")
                        .contains("|" + category + "|")) {
                    settingsScreen.openCategory(category);
                }
                return true;
            }
            boolean inProject = "project".equals(screen)
                    || "editor".equals(screen)
                    || "buildSettings".equals(screen);
            if (!inProject) return false;
            Models.ProjectInfo info = findProject(
                    prefs.getString("session_project", ""));
            if (info == null) {
                info = findProject(Prefs.lastProject(this));
            }
            if (info == null) return false;
            int returnTab = validProjectTab(
                    prefs.getInt("session_return_tab",
                            ProjectScreen.TAB_FILES));
            if ("buildSettings".equals(screen)) {
                showBuildSettings(info);
                return true;
            }
            if ("editor".equals(screen)) {
                String filePath = prefs.getString("session_file", "");
                File file = filePath == null || filePath.isEmpty()
                        ? null : new File(filePath);
                if (file != null && file.isFile()) {
                    showEditor(info, file, returnTab);
                    editorScreen.restoreCursor(
                            prefs.getInt("session_line", 1),
                            prefs.getInt("session_column", 1));
                    return true;
                }
                showProjectTab(info, returnTab);
                return true;
            }
            showProjectTab(info, validProjectTab(
                    prefs.getInt("session_tab",
                            ProjectScreen.TAB_FILES)));
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** Abre o projeto numa aba (caminho único do restore). */
    private void showProjectTab(Models.ProjectInfo project, int tab) {
        if (project == null) return;
        currentProject = project;
        Prefs.setLastProject(this, project.dir.getAbsolutePath());
        projectScreen.open(project, tab);
        setScreen("project", projectScreen.root(), false);
    }

    public void showProjects() {
        // Voltou explicitamente pra lista: nao restaura na
        // proxima abertura.
        if ("project".equals(currentScreen)
                || "editor".equals(currentScreen)
                || "buildSettings".equals(currentScreen)) {
            Prefs.setLastProject(this, "");
            currentProject = null;
        }
        nav.setSelected(TAB_PROJECTS);
        boolean already = "projects".equals(currentScreen);
        setScreen("projects", projectsScreen.root(), true);
        if (!already) projectsScreen.onShow();
    }

    public void showSettings() {
        nav.setSelected(TAB_SETTINGS);
        boolean already = "settings".equals(currentScreen);
        setScreen("settings", settingsScreen.root(), true);
        if (!already) settingsScreen.onShow();
    }

    /** Tela de preparacao unica (1a abertura e reabertura). */
    void ensureSetupScreen() {
        if (setupScreen != null) return;
        setupScreen = new ToolchainSetupScreen(this,
                new ToolchainSetupScreen.Listener() {
                    @Override public void onReady() {
                        setupScreen.root()
                                .setVisibility(View.GONE);
                        if (setupOnDemand) {
                            setupOnDemand = false;
                            Models.ProjectInfo back =
                                    setupReturnProject;
                            setupReturnProject = null;
                            if (back != null) {
                                showProjectTab(back,
                                        ProjectScreen.TAB_CONSOLE);
                            } else {
                                showProjects();
                            }
                            if (com.opus.engine.linux
                                    .LinuxConsole.get(
                                            MainActivity.this)
                                    .status().installed) {
                                notice(I18n.t(
                                        "s_linux_installed"));
                            }
                        } else {
                            toolchainStatus = I18n.t("s239");
                            enterIde();
                        }
                    }
                });
        addScreen(setupScreen.root());
    }

    /**
     * Reabre a preparacao da IDE pra instalar o Linux
     * (caminho da aba Console sem ambiente: instalar mora
     * na preparacao, nao na aba). Voltar/"Agora nao"
     * retorna pra aba Console do projeto atual.
     */
    public void showLinuxSetup() {
        setupOnDemand = true;
        setupReturnProject = currentProject;
        ensureSetupScreen();
        setScreen("setup", setupScreen.root(), false);
        setupScreen.startOnDemand();
    }

    public void showProject(Models.ProjectInfo project) {
        showProjectTab(project, ProjectScreen.TAB_FILES);
    }

    public void showProjectBuild(Models.ProjectInfo project, boolean startBuild) {
        if (project == null) return;
        showProjectTab(project, ProjectScreen.TAB_BUILD);
        if (startBuild) projectScreen.startBuild();
    }

    public void showBuildSettings(Models.ProjectInfo project) {
        if (project == null) return;
        currentProject = project;
        buildSettingsScreen.open(project);
        setScreen("buildSettings", buildSettingsScreen.root(), false);
    }

    /** Menu do projeto sem plugins ativos: secao que ativa. */
    public void showBuildSettingsPlugins(
            Models.ProjectInfo project) {
        if (project == null) return;
        currentProject = project;
        buildSettingsScreen.openPlugins(project);
        setScreen("buildSettings", buildSettingsScreen.root(),
                false);
    }

    public void backToProjectBuild() {
        if (currentProject != null) {
            projectScreen.open(currentProject, ProjectScreen.TAB_BUILD);
            setScreen("project", projectScreen.root(), false);
        } else {
            showProjects();
        }
    }

    public void refreshProjectHeader() {
        if (projectScreen != null) projectScreen.refreshHeader();
    }

    /** Tela do projeto atual (host de plugins usa build/preview/logs reais). */
    public ProjectScreen projectScreen() {
        return projectScreen;
    }

    /** Tela do editor (host de plugins: editor.* real). */
    public EditorScreen editorScreen() {
        return editorScreen;
    }

    public void showEditor(Models.ProjectInfo project, File file) {
        showEditor(project, file, ProjectScreen.TAB_FILES);
    }

    /** Editor com aba de retorno (ex.: arquivo do sandbox volta à Build). */
    public void showEditor(Models.ProjectInfo project, File file,
                           int returnTab) {
        if (project == null || file == null) return;
        currentProject = project;
        editorReturnTab = returnTab;
        editorScreen.open(project, file);
        setScreen("editor", editorScreen.root(), false);
    }

    /** Arquivo aberto no editor, para o Auto Reveal do Explorer. */
    public File activeEditorFile() {
        return editorScreen == null ? null : editorScreen.currentFile();
    }

    public boolean editorDirty() {
        return editorScreen != null && editorScreen.isDirty();
    }

    /** Explorer renomeu/moveu: o editor acompanha o caminho. */
    public void notifyFileMoved(File from, File to) {
        if (editorScreen != null) editorScreen.onFileMoved(from, to);
    }

    /** Explorer excluiu: o editor marca o arquivo como excluído. */
    public void notifyFileDeleted(File file) {
        if (editorScreen != null) editorScreen.onFileDeleted(file);
    }

    public void backToProject() {
        if (currentProject != null) {
            projectScreen.open(currentProject, editorReturnTab);
            setScreen("project", projectScreen.root(), false);
        } else {
            showProjects();
        }
    }

    public String currentScreenName() {
        return currentScreen;
    }

    /** Build sem sair da tela atual (ex.: editor). */
    public void buildProjectInBackground(Models.ProjectInfo project) {
        if (project == null) return;
        if (isBuilding()) {
            notice(I18n.t("s_build_running"));
            return;
        }
        currentProject = project;
        if (com.opus.engine.Prefs.runLocal(this)) {
            // Executar local: abre o preview em tela cheia
            // direto, sem instalar; fechar volta ao editor.
            java.io.File returnFile = activeEditorFile();
            projectScreen.open(project, ProjectScreen.TAB_EXEC);
            setScreen("project", projectScreen.root(), false);
            projectScreen.previewReturnFile = returnFile;
            projectScreen.runLocalFullscreen();
            return;
        }
        projectScreen.open(project, ProjectScreen.TAB_BUILD);
        notice(I18n.t("s_build_started"));
        projectScreen.startBuild();
    }

    public boolean isBuilding() {
        return projectScreen != null && projectScreen.isBuilding();
    }

    /** Teclas de volume com preview embutido em tela
     *  cheia: toggle desligado consome aqui (nao chega
     *  ao guest nem muda o volume). */
    @Override
    public boolean dispatchKeyEvent(
            android.view.KeyEvent event) {
        if (projectScreen != null
                && projectScreen
                        .consumePreviewVolumeKey(event)) {
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    @Override
    public void onBackPressed() {
        if ("setup".equals(currentScreen)
                && setupScreen != null) {
            setupScreen.handleBack();
        } else if ("editor".equals(currentScreen)) {
            editorScreen.confirmLeave(new Runnable() {
                @Override public void run() { backToProject(); }
            });
        } else if ("project".equals(currentScreen)) {
            if (!projectScreen.handleBack()) showProjects();
        } else if ("buildSettings".equals(currentScreen)) {
            if (!buildSettingsScreen.handleBack()) {
                backToProjectBuild();
            }
        } else if ("settings".equals(currentScreen)) {
            if (!settingsScreen.handleBack()) showProjects();
        } else {
            super.onBackPressed();
        }
    }

    /** IDE sempre em pe fora do preview: paisagem so
     *  com a tela cheia do preview embutido aberta (o
     *  isolado gira na task dele e nao toca esta
     *  activity). Qualquer vazamento volta pra retrato. */
    void enforcePortraitOutsidePreview() {
        if (projectScreen != null
                && projectScreen.previewFullscreen != null) {
            return;
        }
        if (getRequestedOrientation()
                != android.content.pm.ActivityInfo
                        .SCREEN_ORIENTATION_PORTRAIT) {
            setRequestedOrientation(android.content.pm
                    .ActivityInfo
                    .SCREEN_ORIENTATION_PORTRAIT);
        }
    }

    @Override
    public void onConfigurationChanged(
            android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        enforcePortraitOutsidePreview();
        if (projectScreen != null) {
            projectScreen.sandboxRunner
                    .onHostConfigurationChanged(newConfig);
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (projectScreen != null) {
            projectScreen.sandboxRunner
                    .onHostWindowFocusChanged(hasFocus);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Voltou do preview isolado deitado, de outro
        // app ou de qualquer caminho: IDE em pe.
        enforcePortraitOutsidePreview();
        // Preview embutido em tela cheia com som
        // desligado: mudo volta ao retomar (onPause
        // soltou pra nao mutar o aparelho em segundo
        // plano).
        if (projectScreen != null
                && projectScreen.previewFullscreen != null
                && !com.opus.ide.screens.project
                        .PreviewEnvironmentPrefs.sound(
                                this,
                                projectScreen
                                        .blackBoxKey())) {
            com.opus.ide.screens.project.PreviewSoundMute
                    .apply(this);
        }
        resumed = true;
        // Voltou pra IDE: se o MCP/tunel morreu em segundo
        // plano, revive aqui sem reiniciar o app.
        McpManager.get(this).healthKick();
        // Voltou: garante a sessão viva (se o usuário não
        // fechou pela notificação) e reposta a notificação
        // com idioma/permissão atuais.
        KeepAliveService.sync(this);
        // Voltou: notificação de build some, barra na tela.
        if (buildNotifications != null) {
            buildNotifications.setForeground(true);
        }
        CloneJobs.setAppForeground(true);
        if (projectScreen != null
                && "project".equals(currentScreen)) {
            projectScreen.reactivatePluginWebView();
        }
        // Permissões/Shizuku podem ter mudado fora da IDE:
        // atualiza só os dados da tela visível, sem reconstruir.
        if ("settings".equals(currentScreen)) settingsScreen.refreshDynamic();
        else if ("projects".equals(currentScreen)) projectsScreen.refreshList();
        if (awaitingPermissionSettings) {
            awaitingPermissionSettings = false;
            handler.postDelayed(new Runnable() {
                @Override public void run() { permissionFlow.continueInitialPermissions(); }
            }, 600);
        }
    }

    @Override
    protected void onPause() {
        com.opus.ide.screens.project.PreviewSoundMute
                .release(this);
        resumed = false;
        // Indo pra segundo plano: sessão salva com commit
        // síncrono. Se o processo morrer mesmo com o
        // serviço, a volta restaura daqui.
        saveSessionState(true);
        if ("editor".equals(currentScreen)) editorScreen.autosaveIfEnabled();
        // Saiu: se tem build rodando, notificação com progresso.
        if (buildNotifications != null) {
            buildNotifications.setForeground(false);
        }
        CloneJobs.setAppForeground(false);
        // WebView de plugin nao roda em segundo plano.
        if (projectScreen != null) {
            projectScreen.deactivatePluginWebView();
        }
        super.onPause();
    }

    @Override
    protected void onNewIntent(android.content.Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleBuildNotificationIntent(intent);
    }

    /** Toque na notificação de build. */
    void handleBuildNotificationIntent(
            android.content.Intent intent) {
        if (intent == null) return;
        String action = intent.getStringExtra(
                BuildNotifications.EXTRA_ACTION);
        if (action == null) return;
        intent.removeExtra(BuildNotifications.EXTRA_ACTION);
        if (BuildNotifications.ACTION_INSTALL.equals(action)) {
            String apkPath = intent.getStringExtra(
                    BuildNotifications.EXTRA_APK);
            intent.removeExtra(BuildNotifications.EXTRA_APK);
            if (currentProject != null) {
                showProjectBuild(currentProject, false);
            }
            if (apkPath != null) {
                // Instala do jeito configurado; abrir depois
                // segue "instalar e iniciar".
                installActions.installApk(new File(apkPath));
            }
        } else if (currentProject != null) {
            showProjectBuild(currentProject, false);
        }
    }

    @Override
    protected void onDestroy() {
        if (isFinishing()) {
            // Fechar de verdade encerra a sessão viva.
            // Recriar (tema/escala) não passa por aqui.
            KeepAliveService.stop(this);
            // MCP para junto com a IDE (nada de servidor órfão
            // no processo), mas o enabled persistido fica:
            // quem ligou quer auto-start na próxima abertura.
            // Desligar de vez é o botão em Ajustes > MCP.
            McpManager.get(this).stopForIdeClose();
            McpManager.get(this).setHost(null);
        }
        if (isFinishing() && projectScreen != null) {
            // Fechar a IDE encerra o guest isolado: nada de
            // preview orfao rodando sem a IDE. (Morte do
            // processo da IDE tambem encerra, pelo
            // DeathRecipient do cliente no :preview.)
            projectScreen.stopIsolatedPreview();
            projectScreen.deactivatePluginWebView();
            try {
                com.opus.ide.plugins.PluginManager manager =
                        com.opus.ide.plugins.PluginManager
                                .get(this);
                manager.stopAll();
                manager.detach();
            } catch (Throwable ignored) {}
        }
        if (projectsScreen != null) projectsScreen.dispose();
        InstallReceiver.setListener(null);
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    void showCrashReportIfAny() {
        final String report = CrashLogger.consumeReport(this);
        if (report == null || report.isEmpty()) return;
        handler.postDelayed(new Runnable() {
            @Override public void run() {
                if (!isAlive()) return;
                Dialogs.crash(MainActivity.this, report);
            }
        }, 600);
    }











    public interface ImageCallback {
        void onImage(android.net.Uri uri);
    }

    ImageCallback imageCallback;

    /** Abre o seletor de imagem do sistema (foto do projeto). */
    public void pickImage(ImageCallback callback) {
        imageCallback = callback;
        try {
            android.content.Intent intent = new android.content.Intent(
                    android.content.Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(android.content.Intent.CATEGORY_OPENABLE);
            intent.setType("image/*");
            startActivityForResult(intent, 4711);
        } catch (Throwable t) {
            imageCallback = null;
            notice(I18n.t("s250"));
        }
    }

    public interface PluginZipCallback {
        void onZip(android.net.Uri uri);
    }

    PluginZipCallback pluginZipCallback;

    /** Seletor de zip do sistema (instalar plugin). */
    public void pickPluginZip(PluginZipCallback callback) {
        pluginZipCallback = callback;
        try {
            android.content.Intent intent =
                    new android.content.Intent(
                            android.content.Intent
                                    .ACTION_OPEN_DOCUMENT);
            intent.addCategory(android.content.Intent
                    .CATEGORY_OPENABLE);
            intent.setType("application/zip");
            intent.putExtra(android.content.Intent
                    .EXTRA_MIME_TYPES, new String[]{
                    "application/zip",
                    "application/x-zip-compressed",
                    "application/octet-stream"});
            startActivityForResult(intent, 4713);
        } catch (Throwable t) {
            pluginZipCallback = null;
            notice(I18n.t("s_plugin_install_error"));
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode,
                                    android.content.Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == 4712 && resultCode == RESULT_OK
                && data != null && data.getData() != null) {
            languageActions.importLanguage(data.getData());
        }
        if (requestCode == 4713 && pluginZipCallback != null) {
            PluginZipCallback callback = pluginZipCallback;
            pluginZipCallback = null;
            if (resultCode == RESULT_OK && data != null
                    && data.getData() != null) {
                callback.onZip(data.getData());
            }
        }
        if (requestCode == 4711 && imageCallback != null) {
            ImageCallback callback = imageCallback;
            imageCallback = null;
            if (resultCode == RESULT_OK && data != null
                    && data.getData() != null) {
                callback.onImage(data.getData());
            }
        }
    }




    public void notice(final String message) {
        handler.post(new Runnable() {
            @Override public void run() {
                UiRows.notice(MainActivity.this, message);
            }
        });
    }
}