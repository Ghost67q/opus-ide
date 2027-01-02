package com.opus.ide.screens.project;

import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.opus.engine.AndroidLogger;
import com.opus.engine.BuildEngine;
import com.opus.engine.Files;
import com.opus.engine.Models;
import com.opus.engine.Prefs;
import com.opus.engine.ProjectConfig;
import com.opus.engine.ProjectManager;
import com.opus.engine.Templates;
import com.opus.ui.core.I18n;
import com.opus.ui.components.AnchoredMenu;
import com.opus.ui.components.ConsoleView;
import com.opus.ui.components.Dialogs;
import com.opus.ui.components.OpusProgress;
import com.opus.ui.theme.Theme;
import com.opus.ui.core.Ui;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import com.opus.ide.core.MainActivity;
import com.opus.ide.components.Widgets;
import com.opus.ui.core.UiStyle;
import com.opus.ui.core.UiLayout;
import com.opus.ui.core.UiButtons;
import com.opus.ui.core.UiText;

/**
 * Tela de dentro do projeto:
 * arquivos (lista, pesquisa, editar, criar), build (mostrar o build,
 * versão do Java, configs rápidas) e Logger do debug injetado.
 */
public abstract class ProjectScreenBase {

    public static final int TAB_FILES = 0;
    public static final int TAB_BUILD = 1;
    public static final int TAB_LOGGER = 2;
    public static final int TAB_MCP = 3;
    public static final int TAB_EXEC = 4;
    public static final int TAB_LIBS = 5;
    public static final int TAB_VERSIONS = 6;
    public static final int TAB_CONSOLE = 7;

    public final MainActivity activity;
    public final View rootView;
    public Models.ProjectInfo project;
    public int tab = TAB_FILES;
    /** Ultima aba principal (Arquivos/Build/MCP): voltar
     *  de Logger/Console retorna pra ela. */
    public int lastPrimaryTab = TAB_FILES;
    public String fileQuery = "";

    public TextView headerTitle;
    public TextView headerSubtitle;
    public View tabChips;
    public LinearLayout filesBox;
    public LinearLayout buildBox;
    public LinearLayout loggerBox;
    public LinearLayout mcpBox;
    public LinearLayout execBox;
    public LinearLayout libsBox;
    public LinearLayout versionsBox;
    public LinearLayout consoleBox;
    public View filesScroll;
    public View buildScroll;
    public View loggerScroll;
    public View mcpScroll;
    public View execScroll;
    public View libsScroll;
    public View versionsScroll;
    public View consoleScroll;
    public boolean mcpBuilt;
    public long filesLoadedAt;
    java.util.Map<String, Integer> childCounts;
    public boolean filesBuilt;
    public boolean buildBuilt;
    public boolean loggerBuilt;
    public boolean execBuilt;
    public boolean consoleBuilt;
    /** Runner embutido atual: na troca de sessao a nova
     *  versao prepara num runner novo e este campo so
     *  aponta pra ele no launch (antiga viva ate la). */
    public com.opus.engine.sandbox.SandboxRunner sandboxRunner =
            new com.opus.engine.sandbox.SandboxRunner();
    public android.widget.FrameLayout previewBox;
    public View previewDecor;
    public boolean previewMinimized;
    public android.widget.FrameLayout previewFullscreen;
    public TextView previewStatus;
    public ConsoleView execConsole;

    public EditText fileSearch;
    public LinearLayout breadcrumbBox;
    public android.widget.ListView fileListView;
    public android.widget.BaseAdapter fileAdapter;
    public TextView fileEmptyView;
    public TextView fileSummaryView;
    public boolean suppressSearchWatcher;
    public String currentDirRel = "";
    public List<Models.FileEntry> cachedFiles;
    public int fileLoadGeneration;
    public boolean loadingFiles;

    public OpusProgress progress;
    public TextView stepView;
    public LinearLayout buildProgressBox;
    public ConsoleView buildConsole;
    public LinearLayout installBox;
    public Button buildButton;
    public static boolean building;
    public static String buildingProjectPath;
    public final StringBuilder buildLog = new StringBuilder();
    public File lastApk;

    public ConsoleView loggerConsole;
    public String loggerLevel = "";
    public String loggerQuery = "";
    public String lastDebugRaw;
    public EditText loggerSearch;
    public boolean debugPolling;
    public boolean debugInFlight;
    public TextView debugStatusView;
    public TextView debugMetricsView;
    public boolean mcpTabVisible;

    // MCP ao vivo: listener do motor só com a tela anexada
    // (detach remove, sem vazar Activity em troca de idioma)
    // + poll lento só com a aba MCP aberta, pra expiração de
    // cliente sem evento. Fora da tela, nada roda.
    private boolean mcpRenderScheduled;
    private boolean mcpPolling;
    private final Runnable mcpChangeListener = new Runnable() {
        @Override public void run() {
            activity.postUi(new Runnable() {
                @Override public void run() {
                    refreshMcpTabVisibility();
                    if (tab == TAB_MCP) scheduleMcpRender();
                }
            });
        }
    };
    // Sessao unica de build: aba Build espelha manual,
    // MCP e preview ao vivo, sem sair-e-entrar.
    private final com.opus.engine.build.BuildSession.Listener
            buildSessionListener =
            new com.opus.engine.build.BuildSession.Listener() {
                @Override public void onBuildSession(
                        com.opus.engine.build.BuildSession
                                .Session session,
                        String event) {
                    onBuildSessionEvent(session, event);
                }
            };

    private final Runnable mcpPoll = new Runnable() {
        @Override public void run() {
            if (!mcpPolling || tab != TAB_MCP
                    || !rootView.isAttachedToWindow()
                    || rootView.getVisibility() != View.VISIBLE) {
                mcpPolling = false;
                return;
            }
            refreshMcpTabVisibility();
            if (tab == TAB_MCP) renderMcpActivity();
            if (mcpPolling) rootView.postDelayed(this, 5000);
        }
    };

    public ProjectScreenBase(MainActivity activity) {
        this.activity = activity;
        this.rootView = buildRoot();
        rootView.addOnAttachStateChangeListener(
                new View.OnAttachStateChangeListener() {
                    @Override public void onViewAttachedToWindow(View v) {
                        com.opus.engine.mcp.McpManager.get(activity)
                                .addListener(mcpChangeListener);
                        com.opus.engine.build.BuildSession
                                .addListener(
                                        buildSessionListener);
                        refreshMcpTabVisibility();
                    }
                    @Override public void onViewDetachedFromWindow(View v) {
                        com.opus.engine.mcp.McpManager.get(activity)
                                .removeListener(mcpChangeListener);
                        com.opus.engine.build.BuildSession
                                .removeListener(
                                        buildSessionListener);
                        mcpPolling = false;
                        rootView.removeCallbacks(mcpPoll);
                    }
                });
    }

    private void scheduleMcpRender() {
        if (mcpRenderScheduled) return;
        mcpRenderScheduled = true;
        rootView.post(new Runnable() {
            @Override public void run() {
                mcpRenderScheduled = false;
                if (tab == TAB_MCP
                        && rootView.isAttachedToWindow()
                        && rootView.getVisibility() == View.VISIBLE) {
                    renderMcpActivity();
                }
            }
        });
    }

    private void startMcpPoll() {
        if (mcpPolling) return;
        mcpPolling = true;
        rootView.postDelayed(mcpPoll, 5000);
    }

    /** Raiz única da tela: nasce uma vez e fica viva. */
    public View root() {
        return rootView;
    }

    public boolean isBuilding() {
        return building;
    }

    public boolean sameProject(Models.ProjectInfo other) {
        return project != null && other != null
                && project.dir.getAbsolutePath().equals(other.dir.getAbsolutePath());
    }

    /**
     * Abre um projeto na tela já existente.
     * Mesmo projeto: só troca a aba e atualiza dados.
     * Projeto diferente: limpa o conteúdo das abas (o build em
     * andamento, se houver, continua protegido pelo caminho dele).
     */
    public void open(Models.ProjectInfo newProject, int initialTab) {
        if (newProject == null) return;
        if (!sameProject(newProject)) {
            project = newProject;
            fileQuery = "";
            currentDirRel = "";
            cachedFiles = null;
            filesBuilt = false;
            buildBuilt = false;
            loggerBuilt = false;
            mcpBuilt = false;
            filesBox.removeAllViews();
            buildBox.removeAllViews();
            loggerBox.removeAllViews();
            mcpBox.removeAllViews();
            execBox.removeAllViews();
            execBuilt = false;
            // Console fica: sessao humana e saida persistem
            // entre projetos (cabecalho mostra a pasta dela).
            // Limpa antes de parar: stop loga o motivo do
            // fim da sessao e a limpeza depois apagava a
            // linha recem-logada (fechamento sem rastro).
            if (!building) buildLog.setLength(0);
            sandboxRunner.stop();
            stopIsolatedPreview();
            debugPolling = false;
            lastDebugRaw = null;
            lastApk = null;
        } else {
            project = newProject;
        }
        updateHeader();
        selectTab(initialTab);
        // Recuperacao da caixa-preta na tela do projeto
        // atual, em qualquer aba (reabrir a IDE cai em
        // Arquivos, nao na Build): sessao anterior morta
        // sem FIM vira dialog com motivo + logs aqui,
        // nunca na lista generica de projetos.
        checkPreviewRecovery();
    }

    public void refreshHeader() {
        updateHeader();
        if (buildBuilt && tab == TAB_BUILD) {
            buildBox.removeAllViews();
            renderBuild();
        }
    }

    public void updateHeader() {
        if (project == null) return;
        ProjectConfig config = project.config;
        headerTitle.setText(config.name);
        headerSubtitle.setText(config.typeLabel() + I18n.t("s294") + config.versionName
                + " (" + config.versionCode + ") · " + config.packageName);
    }

    public View buildRoot() {
        LinearLayout root = UiLayout.column(activity);
        UiLayout.padding(activity, root, 18, 18, 18, 18);

        TextView back = UiText.text(activity, I18n.t("s295"), 16, Theme.ACCENT, false);
        back.setClickable(true);
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { activity.showProjects(); }
        });
        UiLayout.padding(activity, back, 0, 4, 12, 4);
        LinearLayout backRow = UiLayout.row(activity);
        backRow.addView(back, UiLayout.lp(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        root.addView(backRow);
        root.addView(UiLayout.spacer(activity, 10));
        headerTitle = UiText.title(activity, I18n.t("s5"));
        // Nome do projeto + tres pontinhos a direita:
        // Logger e Console moram no menu, nao
        // nas abas (tela do projeto limpa).
        LinearLayout titleRow = UiLayout.row(activity);
        titleRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
        titleRow.addView(headerTitle, UiLayout.weight(1));
        View options = UiButtons.compactIconButton(activity,
                "ellipsis-vertical",
                I18n.t("s_project_options"),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        showProjectOptions(v);
                    }
                });
        titleRow.addView(options, UiLayout.lp(
                Theme.dp(activity, 36), Theme.dp(activity, 36)));
        root.addView(titleRow, UiLayout.matchWrap());
        root.addView(UiLayout.spacer(activity, 4));
        headerSubtitle = UiText.muted(activity, "");
        root.addView(headerSubtitle);
        root.addView(UiLayout.spacer(activity, 14));

        // Aba MCP só aparece com servidor rodando e cliente
        // conectado (refreshMcpTabVisibility, ao vivo).
        tabChips = buildTabChips();
        root.addView(tabChips, UiLayout.matchWrap());
        root.addView(UiLayout.spacer(activity, 14));

        // Cabeçalho e abas fixos; cada aba rola sozinha. Antes a
        // tela inteira era um scroll só: busca, botões e breadcrumb
        // sumiam ao rolar a lista de arquivos.
        filesBox = UiLayout.column(activity);
        buildBox = UiLayout.column(activity);
        loggerBox = UiLayout.column(activity);
        mcpBox = UiLayout.column(activity);
        execBox = UiLayout.column(activity);
        libsBox = UiLayout.column(activity);
        versionsBox = UiLayout.column(activity);
        consoleBox = UiLayout.column(activity);
        // Arquivos NÃO vão dentro de ScrollView: a lista é um
        // ListView com reciclagem de linhas. Antes cada arquivo
        // virava uma View permanente dentro de um scroll, o que
        // travava a rolagem e mantinha o deslocamento ao navegar.
        filesScroll = filesBox;
        buildScroll = UiLayout.scroll(activity, buildBox);
        loggerScroll = UiLayout.scroll(activity, loggerBox);
        mcpScroll = UiLayout.scroll(activity, mcpBox);
        execScroll = UiLayout.scroll(activity, execBox);
        libsScroll = UiLayout.scroll(activity, libsBox);
        versionsScroll = UiLayout.scroll(activity, versionsBox);
        // Console sem scroll externo: terminal ocupa a
        // altura livre e a entrada fica fixa embaixo (a
        // tela de instalacao rola por dentro da aba).
        consoleScroll = consoleBox;
        LinearLayout.LayoutParams tabParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        root.addView(filesScroll, tabParams);
        root.addView(buildScroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(loggerScroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(mcpScroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(execScroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(versionsScroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(libsScroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(consoleScroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        UiStyle.tagSolidBackground(root, Theme.ROLE_BG);
        return root;
    }

    private View buildTabChips() {
        // Abas visiveis: Arquivos, Build e MCP (so com
        // servidor rodando e cliente conectado).
        java.util.List<String> labels =
                new ArrayList<String>();
        java.util.List<String> values =
                new ArrayList<String>();
        labels.add(I18n.t("s296"));
        values.add(String.valueOf(TAB_FILES));
        labels.add(I18n.t("s3"));
        values.add(String.valueOf(TAB_BUILD));
        // Configuracoes de build, Logger e Console:
        // menu de tres
        // pontinhos ao lado do nome do projeto.
        if (mcpTabVisible) {
            labels.add("MCP");
            values.add(String.valueOf(TAB_MCP));
        }
        return Widgets.chipChoice(activity,
                labels.toArray(new String[0]),
                values.toArray(new String[0]),
                String.valueOf(isSecondaryTab()
                        ? lastPrimaryTab : tab),
                new Widgets.ChoiceListener() {
                    @Override public void onChoice(String value) {
                        selectTab(Integer.parseInt(value));
                    }
                });
    }

    /** Menu do projeto: telas secundarias fora das abas. */
    private void showProjectOptions(View anchor) {
        AnchoredMenu.show(anchor,
                new AnchoredMenu.Item(
                        I18n.t("s1"), false,
                        new Runnable() {
                            @Override public void run() {
                                if (project != null) {
                                    activity.showBuildSettings(
                                            project);
                                }
                            }
                        }),
                new AnchoredMenu.Item("Logger", false,
                        new Runnable() {
                            @Override public void run() {
                                selectTab(TAB_LOGGER);
                            }
                        }),
                new AnchoredMenu.Item(
                        I18n.t("s_linux_tab"), false,
                        new Runnable() {
                            @Override public void run() {
                                selectTab(TAB_CONSOLE);
                            }
                        }));
    }

    public boolean isSecondaryTab() {
        return tab == TAB_LOGGER || tab == TAB_CONSOLE;
    }

    /** Voltar de tela secundaria pra aba principal anterior. */
    public boolean backToPrimaryTab() {
        if (!isSecondaryTab()) return false;
        selectTab(lastPrimaryTab);
        return true;
    }

    private void rebuildTabChips() {
        if (tabChips == null
                || tabChips.getParent() == null) {
            return;
        }
        android.view.ViewGroup parent =
                (android.view.ViewGroup) tabChips.getParent();
        int index = parent.indexOfChild(tabChips);
        android.view.ViewGroup.LayoutParams params =
                tabChips.getLayoutParams();
        parent.removeView(tabChips);
        tabChips = buildTabChips();
        parent.addView(tabChips, index, params);
        UiStyle.applyTheme(tabChips);
    }

    /** MCP só com servidor rodando e cliente conectado. */
    public void refreshMcpTabVisibility() {
        com.opus.engine.mcp.McpManager manager =
                com.opus.engine.mcp.McpManager.get(activity);
        boolean show = manager.isRunning()
                && !manager.clients().isEmpty();
        if (show == mcpTabVisible || tabChips == null
                || tabChips.getParent() == null) {
            return;
        }
        mcpTabVisible = show;
        rebuildTabChips();
        if (!show && tab == TAB_MCP) selectTab(TAB_FILES);
    }

    /** Alterna a aba só mudando visibilidade; conteúdo fica vivo. */
    public void selectTab(int newTab) {
        refreshMcpTabVisibility();
        if (newTab == TAB_MCP && !mcpTabVisible) newTab = TAB_FILES;
        if (newTab == TAB_EXEC) {
            Prefs.setRunTarget(activity, "local");
            newTab = TAB_BUILD;
        }
        if (newTab == TAB_EXEC) {
            Prefs.setRunTarget(activity, "local");
            newTab = TAB_BUILD;
        }
        tab = newTab;
        if (tab == TAB_FILES || tab == TAB_BUILD
                || tab == TAB_MCP) {
            lastPrimaryTab = tab;
        }
        activity.saveSessionState(false);
        Widgets.setChoice(tabChips, String.valueOf(tab));
        filesScroll.setVisibility(tab == TAB_FILES ? View.VISIBLE : View.GONE);
        buildScroll.setVisibility(tab == TAB_BUILD ? View.VISIBLE : View.GONE);
        loggerScroll.setVisibility(tab == TAB_LOGGER ? View.VISIBLE : View.GONE);
        mcpScroll.setVisibility(tab == TAB_MCP ? View.VISIBLE : View.GONE);
        execScroll.setVisibility(View.GONE);
        libsScroll.setVisibility(tab == TAB_LIBS ? View.VISIBLE : View.GONE);
        versionsScroll.setVisibility(tab == TAB_VERSIONS ? View.VISIBLE : View.GONE);
        consoleScroll.setVisibility(tab == TAB_CONSOLE ? View.VISIBLE : View.GONE);
        if (project == null) return;
        if (tab == TAB_FILES) {
            if (!filesBuilt) {
                renderFiles();
                filesBuilt = true;
            }
            refreshFiles();
        } else if (tab == TAB_BUILD) {
            // Sempre remonta: resumo reflete config/prefs atuais.
            buildBox.removeAllViews();
            renderBuild();
            buildBuilt = true;
        } else if (tab == TAB_VERSIONS) {
            new com.opus.ide.screens.versions.VersionsTab(
                    activity, versionsBox).render(project);
        } else if (tab == TAB_LIBS) {
            new com.opus.ide.screens.libraries.LibrariesTab(
                    activity, libsBox).render(project);
        } else if (tab == TAB_LOGGER) {
            if (!loggerBuilt) {
                renderLogger();
                loggerBuilt = true;
            }
            // Logger já montado: retoma a leitura ao vivo do canal.
            onLoggerShown();
        } else if (tab == TAB_CONSOLE) {
            if (!consoleBuilt) {
                renderConsole();
                consoleBuilt = true;
            }
            onConsoleShown();
        } else if (tab == TAB_MCP) {
            renderMcpActivity();
            mcpBuilt = true;
            startMcpPoll();
        }
        if (tab != TAB_MCP) {
            mcpPolling = false;
            rootView.removeCallbacks(mcpPoll);
        } else if (tab == TAB_EXEC) {
            if (!execBuilt) {
                renderExecution();
                execBuilt = true;
            }
        }
    }

    // ---------- arquivos ----------


    abstract void renderFiles();
    abstract void refreshFiles();
    abstract void refreshFiles(boolean force);
    abstract void renderBuild();
    abstract void renderLogger();
    abstract void onLoggerShown();
    abstract void renderMcpActivity();
    abstract void renderConsole();
    abstract void onConsoleShown();
    abstract void renderExecution();
    abstract void checkPreviewRecovery();
    abstract void stopIsolatedPreview();
    abstract void startBuild();
    abstract void renderInstallBox(File apk);
    abstract File existingApk();
    abstract void execLog(String line);
    abstract void onBuildSessionEvent(
            com.opus.engine.build.BuildSession.Session session,
            String event);
}