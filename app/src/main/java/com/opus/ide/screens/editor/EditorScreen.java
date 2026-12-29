package com.opus.ide.screens.editor;

import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.opus.engine.FileContent;
import com.opus.engine.Files;
import com.opus.engine.Models;
import com.opus.engine.Prefs;
import com.opus.engine.ProjectManager;
import com.opus.ui.core.I18n;
import com.opus.ide.screens.editor.sora.EditorHost;
import com.opus.ui.components.Dialogs;
import com.opus.ui.theme.Theme;
import com.opus.ui.core.Ui;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import com.opus.ide.screens.project.explorer.FileExplorer;
import com.opus.ide.screens.project.explorer.FileIconResolver;
import com.opus.ide.core.MainActivity;
import com.opus.ide.components.Widgets;
import com.opus.ui.core.UiStyle;
import com.opus.ui.core.UiLayout;
import com.opus.ui.core.UiText;
import com.opus.ui.core.UiButtons;
import com.opus.ui.core.UiRows;

/** Editor de código do projeto, com as preferências do usuário. */
public final class EditorScreen {

    private final MainActivity activity;
    private final View rootView;
    private Models.ProjectInfo project;
    private File file;
    private EditorHost editor;
    private LinearLayout searchBox;
    private android.widget.EditText searchInput;
    private android.widget.EditText replaceInput;
    private TextView searchCountView;
    private TextView dirtyView;
    private TextView statusView;
    private View undoButton;
    private View redoButton;
    private TextView headerTitle;
    private TextView headerSubtitle;
    private Button backButton;
    private boolean dirty;
    private boolean loading;
    private int loadGeneration;

    /** Uma aba: arquivo + texto/alteração guardados. */
    private static final class Tab {
        File file;
        String text;
        boolean dirty;
        boolean loaded;
        Tab(File file) { this.file = file; }
    }

    private final List<Tab> tabs = new ArrayList<Tab>();
    private Tab activeTab;
    private LinearLayout tabBar;
    private android.widget.HorizontalScrollView tabScroll;
    private View tabFade;
    private View tabSolid;
    private LinearLayout selectionBar;
    private TextView selectionCount;
    private boolean selecting;
    private final Set<Tab> selectedTabs = new HashSet<Tab>();

    public EditorScreen(MainActivity activity) {
        this.activity = activity;
        this.rootView = build();
    }

    /** Raiz única da tela: nasce uma vez e fica viva. */
    public View root() {
        return rootView;
    }

    /** Arquivo aberto agora (o Explorer usa para o Auto Reveal). */
    public File currentFile() {
        return file;
    }

    public boolean isDirty() {
        return dirty;
    }

    // ---------- host de plugins (editor.*) ----------
    // Chamado na thread da UI pelo PluginHostImpl, com a
    // permissao ja conferida pela engine. So arquivo
    // aberto (aba ativa ou guardada): ler/escrever outro
    // caminho e files.* com a permissao propria.

    /** Projeto do editor aberto, ou null. */
    public Models.ProjectInfo currentProject() {
        return project;
    }

    /** Aba ativa carregada (texto real, nao o placeholder). */
    public boolean isLoaded() {
        return activeTab != null && activeTab.loaded
                && !loading;
    }

    /** Texto da aba do arquivo, ou null se nao aberto. */
    public String textOf(File target) {
        Tab tab = target == null ? null : findTab(target);
        if (tab == null || !tab.loaded) return null;
        if (tab == activeTab && editor != null) {
            return editor.getCode();
        }
        return tab.text == null ? "" : tab.text;
    }

    /** Troca o texto da aba aberta e marca alterado. */
    public boolean setTextOf(File target, String text) {
        Tab tab = target == null ? null : findTab(target);
        if (tab == null || !tab.loaded) return false;
        String value = text == null ? "" : text;
        tab.text = value;
        tab.dirty = true;
        if (tab == activeTab && editor != null) {
            loading = true;
            editor.setCode(value);
            loading = false;
            setDirty(true);
        }
        refreshTabs();
        com.opus.ide.plugins.PluginEvents.editorChanged(
                activity, project, tab.file, value.length());
        return true;
    }

    /** Insere no cursor da aba ativa. */
    public boolean insertText(String text) {
        if (!isLoaded() || editor == null) return false;
        editor.insertAtCursor(text == null ? "" : text);
        updateStatus();
        return true;
    }

    /** Substitui a selecao da aba ativa. */
    public boolean replaceSelection(String text) {
        if (!isLoaded() || editor == null) return false;
        editor.replaceSelection(text == null ? "" : text);
        updateStatus();
        return true;
    }

    /** Selecao 0-based da aba ativa, ou null. */
    public int[] selectionRange() {
        if (editor == null || activeTab == null) return null;
        try {
            return editor.selectionRange();
        } catch (Throwable t) {
            return null;
        }
    }

    public String selectedText() {
        if (editor == null || activeTab == null) return "";
        try {
            return editor.selectedText();
        } catch (Throwable t) {
            return "";
        }
    }

    /** Linha/coluna do cursor (1-based) pra sessão salva. */
    public int[] cursorLineColumn() {
        if (editor == null) return new int[]{1, 1};
        try {
            return editor.cursorLineColumn();
        } catch (Throwable ignored) {
            return new int[]{1, 1};
        }
    }

    // Posição pra restaurar quando o arquivo terminar de
    // carregar (loadFile é assíncrono e mostra o texto de
    // carregando do i18n, s_ui_loading, no caminho).
    private int pendingCursorLine;
    private int pendingCursorColumn;

    /** Restaura a posição salva; chamar depois de open(). */
    public void restoreCursor(int line, int column) {
        pendingCursorLine = line;
        pendingCursorColumn = column;
        if (activeTab != null && activeTab.loaded) {
            applyPendingCursor();
        }
    }

    private void applyPendingCursor() {
        if (pendingCursorLine <= 0 || editor == null) return;
        int line = pendingCursorLine;
        int column = pendingCursorColumn;
        pendingCursorLine = 0;
        pendingCursorColumn = 0;
        editor.setCursorLineColumn(line, column);
    }

    /**
     * O Explorer renomeu/moveu o arquivo aberto (ou a pasta
     * dele): o editor passa a apontar para o caminho novo,
     * sem perder texto nem alterações.
     */
    public void onFileMoved(File from, File to) {
        if (from == null || to == null) return;
        String oldPath = from.getAbsolutePath();
        boolean changed = false;
        for (Tab tab : tabs) {
            String current = tab.file.getAbsolutePath();
            if (current.equals(oldPath)) {
                tab.file = to;
                changed = true;
            } else if (current.startsWith(
                    oldPath + File.separator)) {
                tab.file = new File(to,
                        current.substring(oldPath.length() + 1));
                changed = true;
            }
        }
        if (!changed) return;
        if (activeTab != null) {
            file = activeTab.file;
            if (editor != null) editor.setFile(file);
            updateHeader();
        }
        refreshTabs();
    }

    /** Arquivo de uma aba foi excluído pelo Explorer. */
    public void onFileDeleted(File deleted) {
        if (deleted == null) return;
        String gone = deleted.getAbsolutePath();
        boolean changed = false;
        for (Tab tab : tabs) {
            String current = tab.file.getAbsolutePath();
            if (current.equals(gone)
                    || current.startsWith(gone + File.separator)) {
                tab.dirty = true;
                changed = true;
                if (tab == activeTab) {
                    setDirty(true);
                    if (dirtyView != null) {
                        dirtyView.setText(
                                I18n.t("s_explorer_file_deleted"));
                    }
                }
            }
        }
        if (changed) refreshTabs();
    }

    private void updateHeader() {
        if (project == null || file == null) return;
        headerTitle.setText(file.getName());
        headerSubtitle.setText(
                ProjectManager.relativePath(project.dir, file)
                        + " · " + ProjectManager.languageOf(file));
        backButton.setText("‹  " + project.config.name);
    }

    /**
     * Abre um arquivo numa aba: se já estiver aberto,
     * alterna para a aba dele mantendo texto e alterações;
     * senão cria a aba no fim da barra. Trocar de projeto
     * zera as abas.
     */
    public void open(Models.ProjectInfo newProject, File newFile) {
        if (newProject == null || newFile == null) return;
        // Abertura nova não herda posição pendente de outra.
        pendingCursorLine = 0;
        pendingCursorColumn = 0;
        if (project == null || project.dir == null
                || !project.dir.getAbsolutePath().equals(
                        newProject.dir.getAbsolutePath())) {
            tabs.clear();
            activeTab = null;
            selecting = false;
            selectedTabs.clear();
        }
        project = newProject;
        Tab tab = findTab(newFile);
        if (tab == null) {
            tab = new Tab(newFile);
            tabs.add(tab);
        }
        activate(tab);
        com.opus.ide.plugins.PluginEvents.editorOpened(
                activity, project, file);
    }

    private Tab findTab(File target) {
        for (Tab tab : tabs) {
            if (tab.file.getAbsolutePath().equals(
                    target.getAbsolutePath())) return tab;
        }
        return null;
    }

    /** Guarda o texto da aba atual e mostra a escolhida. */
    private void activate(Tab tab) {
        if (tab == null) return;
        if (activeTab != null && activeTab != tab
                && activeTab.loaded && editor != null) {
            activeTab.text = editor.getCode();
            activeTab.dirty = dirty;
        }
        activeTab = tab;
        file = tab.file;
        if (editor != null) editor.setFile(file);
        updateHeader();
        applyEditorPrefs();
        if (tab.loaded) {
            loading = true;
            editor.setCode(tab.text == null ? "" : tab.text);
            loading = false;
            setDirty(tab.dirty);
            applyPendingCursor();
        } else {
            dirty = false;
            loadFile();
        }
        refreshTabs();
        updateStatus();
        scrollTabIntoView(tab);
    }

    private void applyEditorPrefs() {
        if (editor != null) editor.applyPrefs();
    }

    private View build() {
        LinearLayout root = UiLayout.column(activity);
        UiStyle.tagSolidBackground(root, Theme.ROLE_BG);
        UiLayout.padding(activity, root, 14, 12, 14, 10);

        // Barra superior compacta: voltar, arquivo, salvar e menu.
        // Antes eram título grande + subtítulo + linha de ações,
        // comendo a tela do código.
        LinearLayout topBar = UiLayout.row(activity);
        topBar.setGravity(android.view.Gravity.CENTER_VERTICAL);
        backButton = UiButtons.ghost(activity, I18n.t("s114"), new View.OnClickListener() {
            @Override public void onClick(View v) {
                confirmLeave(new Runnable() {
                    @Override public void run() { activity.backToProject(); }
                });
            }
        });
        topBar.addView(backButton, UiLayout.lp(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        LinearLayout titles = UiLayout.column(activity);
        headerTitle = UiText.text(activity, "Editor", 16, Theme.TEXT, true);
        headerTitle.setSingleLine(true);
        headerTitle.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        titles.addView(headerTitle);
        headerSubtitle = UiText.caption(activity, "");
        headerSubtitle.setSingleLine(true);
        headerSubtitle.setEllipsize(android.text.TextUtils.TruncateAt.START);
        titles.addView(headerSubtitle);
        LinearLayout.LayoutParams titlesParams = UiLayout.weight(1);
        UiLayout.withMargins(activity, titlesParams, 10, 0, 8, 0);
        topBar.addView(titles, titlesParams);
        dirtyView = UiText.caption(activity, I18n.t("s_ui_saved"));
        topBar.addView(dirtyView);
        Button save = UiButtons.primary(activity, I18n.t("s115"), new View.OnClickListener() {
            @Override public void onClick(View v) { save(null); }
        });
        LinearLayout.LayoutParams saveParams = UiLayout.lp(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        UiLayout.withMargins(activity, saveParams, 10, 0, 0, 0);
        topBar.addView(save, saveParams);
        View build = UiButtons.compactIconButton(activity, "play",
                I18n.t("s_build_here"), new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        buildFromEditor();
                    }
                });
        LinearLayout.LayoutParams buildParams = UiLayout.lp(
                Theme.dp(activity, 32), Theme.dp(activity, 32));
        UiLayout.withMargins(activity, buildParams, 8, 0, 0, 0);
        topBar.addView(build, buildParams);
        View menu = UiButtons.compactIconButton(activity, "ellipsis-vertical",
                I18n.t("s116"), new View.OnClickListener() {
                    @Override public void onClick(View v) { showEditorMenu(); }
                });
        LinearLayout.LayoutParams menuParams = UiLayout.lp(
                Theme.dp(activity, 32), Theme.dp(activity, 32));
        UiLayout.withMargins(activity, menuParams, 8, 0, 0, 0);
        topBar.addView(menu, menuParams);
        root.addView(topBar, UiLayout.matchWrap());
        root.addView(UiLayout.spacer(activity, 8));
        root.addView(buildSelectionBar(), UiLayout.matchWrap());
        root.addView(buildTabBar(), UiLayout.matchWrap());
        root.addView(UiLayout.spacer(activity, 8));

        // Editor Sora atrás da camada de integração: a tela
        // não conhece os detalhes da biblioteca.
        editor = new EditorHost(activity);
        applyEditorPrefs();
        editor.setOnContentChanged(new Runnable() {
            @Override public void run() {
                if (loading) return;
                setDirty(true);
                // Payload enxuto (caminho/tamanho): o
                // texto o plugin pede com editor.getText.
                // Debounce e da engine.
                com.opus.ide.plugins.PluginEvents
                        .editorChanged(activity, project,
                                file, editor.codeLength());
            }
        });
        editor.setOnSelectionChanged(new Runnable() {
            @Override public void run() {
                updateStatus();
                if (loading) return;
                int[] range = selectionRange();
                if (range == null) return;
                com.opus.ide.plugins.PluginEvents
                        .editorSelection(activity, project,
                                file, range);
            }
        });
        root.addView(editor, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        statusView = UiText.caption(activity, "");
        UiLayout.padding(activity, statusView, 4, 6, 4, 0);
        root.addView(statusView, UiLayout.matchWrap());
        root.addView(UiLayout.spacer(activity, 6));
        searchBox = buildSearchBox();
        searchBox.setVisibility(View.GONE);
        root.addView(searchBox, UiLayout.matchWrap());
        root.addView(symbolBar(), UiLayout.matchWrap());
        return root;
    }

    /**
     * Barra de símbolos de código: no teclado do celular, { } ( ) ;
     * ficam escondidos; aqui é um toque, inserindo no cursor.
     */
    private View symbolBar() {
        android.widget.HorizontalScrollView scroll =
                new android.widget.HorizontalScrollView(activity);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout row = UiLayout.row(activity);
        undoButton = UiButtons.compactIconButton(activity, "undo-2",
                I18n.t("s_editor_undo"), new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        if (editor != null) editor.undo();
                        updateStatus();
                    }
                });
        redoButton = UiButtons.compactIconButton(activity, "redo-2",
                I18n.t("s_editor_redo"), new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        if (editor != null) editor.redo();
                        updateStatus();
                    }
                });
        for (View button : new View[]{undoButton, redoButton}) {
            LinearLayout.LayoutParams params = UiLayout.lp(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            UiLayout.withMargins(activity, params, 0, 0, 6, 0);
            row.addView(button, params);
        }
        String[] symbols = {"{", "}", "(", ")", ";", "=", "\"", ".", ",",
                "<", ">", "+", "-", "*", "/", "_", ":", "[", "]", "!", "&", "|"};
        for (final String symbol : symbols) {
            TextView key = UiText.mono(activity, symbol, 16, Theme.TEXT);
            key.setGravity(android.view.Gravity.CENTER);
            key.setClickable(true);
            UiLayout.padding(activity, key, 14, 9, 14, 9);
            UiStyle.tagBackground(key, Theme.ROLE_SURFACE_2, 10, Theme.ROLE_SURFACE_2);
            key.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { insertAtCursor(symbol); }
            });
            LinearLayout.LayoutParams params = UiLayout.lp(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            UiLayout.withMargins(activity, params, 0, 0, 6, 0);
            row.addView(key, params);
        }
        TextView tab = UiText.text(activity, "Tab", 13, Theme.TEXT, true);
        tab.setGravity(android.view.Gravity.CENTER);
        tab.setClickable(true);
        UiLayout.padding(activity, tab, 14, 9, 14, 9);
        UiStyle.tagBackground(tab, Theme.ROLE_SURFACE_2, 10, Theme.ROLE_SURFACE_2);
        tab.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (Prefs.editorUseSpaces(activity)) {
                    int width = Prefs.editorTabWidth(activity);
                    StringBuilder spaces = new StringBuilder();
                    for (int i = 0; i < width; i++) spaces.append(' ');
                    insertAtCursor(spaces.toString());
                } else {
                    insertAtCursor("\t");
                }
            }
        });
        row.addView(tab);
        scroll.addView(row);
        return scroll;
    }

    private void insertAtCursor(String text) {
        if (editor == null) return;
        editor.insertAtCursor(text);
        updateStatus();
    }

    /** Busca e substituição do editor, em barra compacta. */
    private LinearLayout buildSearchBox() {
        LinearLayout box = UiLayout.column(activity);
        LinearLayout row = UiLayout.row(activity);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        searchInput = UiRows.input(activity,
                I18n.t("s_editor_search_hint"), true);
        searchInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(
                    CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(
                    CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) {
                editor.search(s.toString());
                updateSearchCount();
            }
        });
        row.addView(searchInput, UiLayout.weight(1));
        searchCountView = UiText.caption(activity, "");
        row.addView(searchCountView);
        row.addView(UiButtons.compactIconButton(activity, "chevron-up",
                I18n.t("s_editor_search_prev"),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        editor.searchPrevious();
                        updateSearchCount();
                    }
                }));
        row.addView(UiButtons.compactIconButton(activity, "chevron-down",
                I18n.t("s_editor_search_next"),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        editor.searchNext();
                        updateSearchCount();
                    }
                }));
        row.addView(UiButtons.compactIconButton(activity, "x",
                I18n.t("s_editor_search_close"),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        closeSearch();
                    }
                }));
        box.addView(row, UiLayout.matchWrap());
        LinearLayout replaceRow = UiLayout.row(activity);
        replaceRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
        replaceInput = UiRows.input(activity,
                I18n.t("s_editor_replace_hint"), true);
        replaceRow.addView(replaceInput, UiLayout.weight(1));
        replaceRow.addView(UiButtons.ghost(activity,
                I18n.t("s_editor_replace"),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        editor.replaceCurrent(
                                replaceInput.getText().toString());
                        updateSearchCount();
                    }
                }));
        replaceRow.addView(UiButtons.ghost(activity,
                I18n.t("s_editor_replace_all"),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        editor.replaceAll(
                                replaceInput.getText().toString());
                        updateSearchCount();
                    }
                }));
        box.addView(replaceRow, UiLayout.matchWrap());
        return box;
    }

    private void updateSearchCount() {
        if (searchCountView == null) return;
        int count = editor.searchCount();
        searchCountView.setText(count == 0 ? "0"
                : (editor.searchIndex() + 1) + "/" + count);
    }

    private void openSearch() {
        searchBox.setVisibility(View.VISIBLE);
        searchInput.requestFocus();
        editor.search(searchInput.getText().toString());
        updateSearchCount();
    }

    private void closeSearch() {
        searchBox.setVisibility(View.GONE);
        editor.stopSearch();
        editor.requestFocus();
    }

    private void updateStatus() {
        if (undoButton != null && editor != null) {
            undoButton.setAlpha(editor.canUndo() ? 1f : 0.35f);
            redoButton.setAlpha(editor.canRedo() ? 1f : 0.35f);
        }
        if (statusView == null || editor == null) return;
        int[] lineColumn = editor.cursorLineColumn();
        statusView.setText(I18n.t("s_ui_line") + lineColumn[0]
                + I18n.t("s_ui_column") + lineColumn[1]
                + " · " + editor.lineCount() + I18n.t("s_ui_line_s")
                + I18n.t("s_ui_font") + Prefs.editorFontSize(activity)
                + (dirty ? I18n.t("s117") : ""));
    }

    private void showEditorMenu() {
        java.util.List<String> labels =
                new java.util.ArrayList<String>(
                        java.util.Arrays.asList(new String[]{
                        I18n.t("s115"),
                        I18n.t("s118"),
                        I18n.t("s_editor_search"),
                        I18n.t("s_editor_undo"),
                        I18n.t("s_editor_redo"),
                        I18n.t("s_editor_comment"),
                        I18n.t("s_editor_format"),
                        I18n.t("s_ui_larger_font"),
                        I18n.t("s_ui_smaller_font"),
                        Prefs.editorLineNumbers(activity)
                                ? I18n.t("s119")
                                : I18n.t("s120"),
                        Prefs.editorWrap(activity)
                                ? I18n.t("s_wrap_off")
                                : I18n.t("s_wrap_on"),
                        I18n.t("s121")}));
        java.util.List<Runnable> actions =
                new java.util.ArrayList<Runnable>(
                        java.util.Arrays.asList(new Runnable[]{
                        new Runnable() {
                            @Override public void run() { save(null); }
                        },
                        new Runnable() {
                            @Override public void run() { buildFromEditor(); }
                        },
                        new Runnable() {
                            @Override public void run() { openSearch(); }
                        },
                        new Runnable() {
                            @Override public void run() { editor.undo(); }
                        },
                        new Runnable() {
                            @Override public void run() { editor.redo(); }
                        },
                        new Runnable() {
                            @Override public void run() {
                                if (!editor.toggleLineComment()) {
                                    activity.notice(I18n.t(
                                            "s_editor_comment_unsupported"));
                                }
                            }
                        },
                        new Runnable() {
                            @Override public void run() {
                                editor.formatCode();
                            }
                        },
                        new Runnable() {
                            @Override public void run() { changeFont(1); }
                        },
                        new Runnable() {
                            @Override public void run() { changeFont(-1); }
                        },
                        new Runnable() {
                            @Override public void run() {
                                Prefs.setEditorLineNumbers(activity,
                                        !Prefs.editorLineNumbers(activity));
                                applyEditorPrefs();
                            }
                        },
                        new Runnable() {
                            @Override public void run() {
                                Prefs.setEditorWrap(activity,
                                        !Prefs.editorWrap(activity));
                                applyEditorPrefs();
                            }
                        },
                        new Runnable() {
                            @Override public void run() {
                                UiRows.copy(activity, I18n.t("s122"), editor.getCode());
                            }
                        }}));
        // contributes.menus com comando real entra no fim
        // do menu do editor (superficie real); invocar
        // inicia o plugin parado antes, fora da UI.
        try {
            com.opus.ide.plugins.PluginManager manager =
                    com.opus.ide.plugins.PluginManager
                            .get(activity);
            for (final com.opus.ide.plugins.PluginManager
                    .CommandEntry command
                    : manager.listMenuCommands()) {
                labels.add(command.title + " · "
                        + command.pluginName);
                actions.add(new Runnable() {
                    @Override public void run() {
                        manager.invokeCommandAsync(command,
                                new com.opus.ide.plugins
                                        .PluginManager
                                        .CommandCallback() {
                            @Override public void onResult(
                                    com.opus.ide.plugins
                                            .PluginManager
                                            .CommandEntry done,
                                    Object value) {
                                String result = value == null
                                        ? "" : String
                                                .valueOf(value)
                                                .trim();
                                activity.notice(result.isEmpty()
                                        ? I18n.t("s_plugin_command_done")
                                                .replace("{0}",
                                                        done.title)
                                        : done.title + ": "
                                                + (result.length() > 200
                                                        ? result.substring(0, 200) + "…"
                                                        : result));
                            }

                            @Override public void onError(
                                    com.opus.ide.plugins
                                            .PluginManager
                                            .CommandEntry done,
                                    String error) {
                                activity.notice(I18n.t(
                                        "s_plugin_command_error")
                                        .replace("{0}",
                                                done.title)
                                        + " " + error);
                            }
                        });
                    }
                });
            }
        } catch (Throwable ignored) {}
        Dialogs.menu(activity,
                file == null ? "Editor" : file.getName(),
                labels.toArray(new String[0]),
                actions.toArray(new Runnable[0]));
    }

    private void changeFont(int delta) {
        int size = Prefs.editorFontSize(activity) + delta;
        size = Math.max(10, Math.min(22, size));
        Prefs.setEditorFontSize(activity, size);
        applyEditorPrefs();
        activity.notice(I18n.t("s_ui_font_2") + size);
    }

    private void buildFromEditor() {
        if (dirty) {
            Dialogs.confirm(activity, I18n.t("s123"),
                    I18n.t("s124"),
                    I18n.t("s125"), new Runnable() {
                        @Override public void run() {
                            save(new Runnable() {
                                @Override public void run() {
                                    activity.buildProjectInBackground(project);
                                }
                            });
                        }
                    });
        } else {
            activity.buildProjectInBackground(project);
        }
    }

    private void loadFile() {
        if (file == null || editor == null) return;
        final Tab tab = activeTab;
        final File target = file;
        final int generation = ++loadGeneration;
        loading = true;
        editor.setCode(I18n.t("s_ui_loading"));
        setDirty(false);
        activity.runAsync(new Runnable() {
            @Override public void run() {
                try {
                    if (target.length() > 16 * 1024 * 1024) {
                        throw new Exception(I18n.t("s126")
                                + Models.humanSize(target.length()) + ")");
                    }
                    final String text = Files.readText(target);
                    activity.postUi(new Runnable() {
                        @Override public void run() {
                            if (tab != null) {
                                tab.text = text;
                                tab.loaded = true;
                                tab.dirty = false;
                            }
                            if (generation != loadGeneration
                                    || activeTab != tab) return;
                            loading = true;
                            editor.setCode(text);
                            loading = false;
                            setDirty(false);
                            applyPendingCursor();
                            refreshTabs();
                        }
                    });
                } catch (final Throwable t) {
                    activity.postUi(new Runnable() {
                        @Override public void run() {
                            if (generation != loadGeneration) return;
                            loading = false;
                            editor.setCode("");
                            activity.notice(I18n.t("s127")
                                    + MainActivity.messageOf(t));
                        }
                    });
                }
            }
        });
    }

    private void setDirty(boolean value) {
        boolean changed = dirty != value;
        dirty = value;
        if (activeTab != null) activeTab.dirty = value;
        if (changed) refreshTabs();
        if (dirtyView != null) {
            dirtyView.setText(value ? I18n.t("s128") : I18n.t("s_ui_saved"));
        updateStatus();
            UiStyle.setTextRole(dirtyView,
                    value ? Theme.ROLE_WARNING : Theme.ROLE_MUTED);
        }
    }

    public void save(final Runnable after) {
        if (activeTab == null) {
            if (after != null) after.run();
            return;
        }
        saveTab(activeTab, true, after);
    }

    /** Salva uma aba (ativa ou guardada) e avisa ao fim. */
    private void saveTab(final Tab tab, final boolean notice,
                         final Runnable after) {
        if (tab == null || !tab.loaded) {
            if (after != null) after.run();
            return;
        }
        if (tab == activeTab && editor != null) {
            tab.text = editor.getCode();
        }
        final File target = tab.file;
        final String text = tab.text == null ? "" : tab.text;
        activity.runAsync(new Runnable() {
            @Override public void run() {
                try {
                    Files.writeText(target, text);
                    activity.postUi(new Runnable() {
                        @Override public void run() {
                            tab.dirty = false;
                            if (tab == activeTab) setDirty(false);
                            refreshTabs();
                            com.opus.ide.plugins
                                    .PluginEvents.editorSaved(
                                            activity, project,
                                            target);
                            if (notice) {
                                activity.notice(
                                        I18n.t("s_ui_saved_2") + target.getName());
                            }
                            if (after != null) after.run();
                        }
                    });
                } catch (final Throwable t) {
                    activity.postUi(new Runnable() {
                        @Override public void run() {
                            activity.notice(I18n.t("s129")
                                    + MainActivity.messageOf(t));
                        }
                    });
                }
            }
        });
    }

    /** Salva todas as abas alteradas, uma após a outra. */
    private void saveTabs(final List<Tab> list, final int index,
                          final Runnable after) {
        if (index >= list.size()) {
            if (after != null) after.run();
            return;
        }
        Tab tab = list.get(index);
        if (!tab.dirty) {
            saveTabs(list, index + 1, after);
            return;
        }
        saveTab(tab, false, new Runnable() {
            @Override public void run() {
                saveTabs(list, index + 1, after);
            }
        });
    }

    private boolean anyDirty() {
        for (Tab tab : tabs) if (tab.dirty) return true;
        return dirty;
    }

    public void autosaveIfEnabled() {
        if (Prefs.editorAutosave(activity)) {
            saveTabs(new ArrayList<Tab>(tabs), 0, null);
        }
    }

    public void confirmLeave(final Runnable leave) {
        if (!anyDirty()) {
            leave.run();
            return;
        }
        if (Prefs.editorAutosave(activity)) {
            saveTabs(new ArrayList<Tab>(tabs), 0, leave);
            return;
        }
        LinearLayout options = UiLayout.column(activity);
        Button saveAndLeave = UiButtons.primary(activity, I18n.t("s130"), null);
        Button discard = UiButtons.danger(activity, I18n.t("s131"), null);
        options.addView(saveAndLeave, UiLayout.matchWrap());
        Widgets.addSpaced(activity, options, discard, 10);
        final android.app.AlertDialog dialog = Dialogs.custom(activity,
                I18n.t("s132"),
                options, null, null);
        saveAndLeave.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (dialog != null) dialog.dismiss();
                saveTabs(new ArrayList<Tab>(tabs), 0, leave);
            }
        });
        discard.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (dialog != null) dialog.dismiss();
                for (Tab tab : tabs) tab.dirty = false;
                setDirty(false);
                refreshTabs();
                leave.run();
            }
        });
    }

    // ---------- barra de abas ----------

    /**
     * Linha rolável de abas com o botão + fixo no canto:
     * as abas rolam por baixo dele, esmaecendo num
     * degradê, sem precisar rolar para alcançá-lo.
     */
    private View buildTabBar() {
        android.widget.FrameLayout frame =
                new android.widget.FrameLayout(activity);
        tabScroll = new android.widget.HorizontalScrollView(activity);
        tabScroll.setHorizontalScrollBarEnabled(false);
        tabScroll.setClipToPadding(false);
        tabBar = UiLayout.row(activity);
        tabBar.setGravity(android.view.Gravity.CENTER_VERTICAL);
        // Respiro no fim para a última aba sair de baixo
        // do botão + ao rolar até o fim.
        tabBar.setPadding(0, 0, Theme.dp(activity, 56), 0);
        tabScroll.addView(tabBar, new android.widget
                .HorizontalScrollView.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT));
        frame.addView(tabScroll, new android.widget
                .FrameLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT));

        LinearLayout plusBox = UiLayout.row(activity);
        plusBox.setGravity(android.view.Gravity.CENTER_VERTICAL);
        // Altura adaptativa: ocupa toda a altura da área
        // das abas, sem forçar tamanho nem crescer a barra.
        tabFade = new View(activity);
        plusBox.addView(tabFade, UiLayout.lp(
                Theme.dp(activity, 28),
                LinearLayout.LayoutParams.MATCH_PARENT));
        // Fundo sólido atrás do botão: a aba some por
        // completo ao passar sob ele, sem vazar do lado.
        tabSolid = new View(activity);
        plusBox.addView(tabSolid, UiLayout.lp(
                Theme.dp(activity, 40),
                LinearLayout.LayoutParams.MATCH_PARENT));
        View plus = UiButtons.compactIconButton(activity, "plus",
                I18n.t("s_editor_open_file"),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        showOpenFileSheet();
                    }
                });
        Ui.Style plusStyle = UiStyle.styleOf(plus);
        plusStyle.bgRole = Theme.ROLE_SURFACE_2;
        plusStyle.strokeRole = Theme.ROLE_SURFACE_2;
        plusStyle.radiusDp = 12;
        UiStyle.applyStyle(plus);
        plus.setElevation(Theme.dp(activity, 4));
        LinearLayout.LayoutParams plusButtonParams = UiLayout.lp(
                Theme.dp(activity, 36), Theme.dp(activity, 36));
        plusButtonParams.leftMargin = -Theme.dp(activity, 38);
        plusBox.addView(plus, plusButtonParams);
        android.widget.FrameLayout.LayoutParams plusParams =
                new android.widget.FrameLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.MATCH_PARENT);
        plusParams.gravity = android.view.Gravity.END
                | android.view.Gravity.CENTER_VERTICAL;
        frame.addView(plusBox, plusParams);
        updateTabFade();
        return frame;
    }

    /** Degradê que esmaece as abas ao passar sob o +. */
    private void updateTabFade() {
        if (tabFade == null) return;
        int bg = Theme.BG;
        int transparent = android.graphics.Color.argb(0,
                android.graphics.Color.red(bg),
                android.graphics.Color.green(bg),
                android.graphics.Color.blue(bg));
        tabFade.setBackground(
                new android.graphics.drawable.GradientDrawable(
                        android.graphics.drawable.GradientDrawable
                                .Orientation.LEFT_RIGHT,
                        new int[]{transparent, bg}));
        if (tabSolid != null) tabSolid.setBackgroundColor(bg);
    }

    /** Barra do modo seleção (segurar numa aba). */
    private View buildSelectionBar() {
        // Contador em cima, largura toda; botões embaixo.
        // Na mesma faixa o texto ficava comprimido.
        selectionBar = UiLayout.column(activity);
        selectionCount = UiText.text(activity, "", 14,
                Theme.TEXT, true);
        selectionBar.addView(selectionCount,
                UiLayout.matchWrap());
        selectionBar.addView(UiLayout.spacer(activity, 8));
        LinearLayout buttons = UiLayout.row(activity);
        Button close = UiButtons.danger(activity,
                I18n.t("s_editor_close_selected"),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        closeTabs(new ArrayList<Tab>(selectedTabs));
                    }
                });
        buttons.addView(close, UiLayout.weight(1));
        Button cancel = UiButtons.ghost(activity,
                I18n.t("s_editor_cancel"),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        exitSelection();
                    }
                });
        LinearLayout.LayoutParams cancelParams = UiLayout.weight(1);
        UiLayout.withMargins(activity, cancelParams, 8, 0, 0, 0);
        buttons.addView(cancel, cancelParams);
        selectionBar.addView(buttons, UiLayout.matchWrap());
        selectionBar.addView(UiLayout.spacer(activity, 8));
        selectionBar.setVisibility(View.GONE);
        return selectionBar;
    }

    private void exitSelection() {
        selecting = false;
        selectedTabs.clear();
        if (selectionBar != null) {
            selectionBar.setVisibility(View.GONE);
        }
        refreshTabs();
    }

    /** Reconstrói as abas a partir do estado atual. */
    private void refreshTabs() {
        if (tabBar == null) return;
        tabBar.removeAllViews();
        for (final Tab tab : tabs) {
            tabBar.addView(tabView(tab));
        }
        updateTabFade();
        if (selecting && selectionCount != null) {
            selectionCount.setText(I18n.t(
                    "s_editor_selected_count")
                    .replace("%d",
                            String.valueOf(selectedTabs.size())));
        }
    }

    private View tabView(final Tab tab) {
        boolean active = tab == activeTab;
        boolean selected = selectedTabs.contains(tab);
        LinearLayout chip = UiLayout.row(activity);
        chip.setGravity(android.view.Gravity.CENTER_VERTICAL);
        UiLayout.padding(activity, chip, 10, 7, 6, 7);
        Ui.Style style = UiStyle.styleOf(chip);
        style.bgRole = selected ? Theme.ROLE_ACCENT
                : active ? Theme.ROLE_SELECTED
                : Theme.ROLE_SURFACE_2;
        style.strokeRole = style.bgRole;
        style.radiusDp = 12;
        style.ripple = true;
        UiStyle.applyStyle(chip);

        com.opus.ui.icon.Icon icon = UiButtons.icon(activity,
                FileIconResolver.fileIcon(tab.file.getName()), 16,
                selected ? Theme.ROLE_ON_ACCENT
                        : Theme.ROLE_ACCENT);
        chip.addView(icon, UiLayout.lp(
                Theme.dp(activity, 16), Theme.dp(activity, 16)));

        TextView name = UiText.text(activity, tab.file.getName(),
                13, selected ? Theme.ON_ACCENT : Theme.TEXT,
                active);
        name.setSingleLine(true);
        LinearLayout.LayoutParams nameParams = UiLayout.lp(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        UiLayout.withMargins(activity, nameParams, 7, 0, 2, 0);
        chip.addView(name, nameParams);

        if (tab.dirty) {
            TextView dot = UiText.text(activity, "●", 9,
                    Theme.WARNING, false);
            chip.addView(dot);
        }

        if (selecting) {
            com.opus.ui.icon.Icon check = UiButtons.icon(activity,
                    selected ? "circle-check" : "circle", 16,
                    selected ? Theme.ROLE_ON_ACCENT
                            : Theme.ROLE_MUTED);
            LinearLayout.LayoutParams checkParams = UiLayout.lp(
                    Theme.dp(activity, 16), Theme.dp(activity, 16));
            UiLayout.withMargins(activity, checkParams, 4, 0, 4, 0);
            chip.addView(check, checkParams);
        } else {
            View close = UiButtons.compactIconButton(activity, "x",
                    I18n.t("s_editor_close_tab"),
                    new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            List<Tab> one = new ArrayList<Tab>();
                            one.add(tab);
                            closeTabs(one);
                        }
                    });
            LinearLayout.LayoutParams closeParams = UiLayout.lp(
                    Theme.dp(activity, 24), Theme.dp(activity, 24));
            UiLayout.withMargins(activity, closeParams, 2, 0, 0, 0);
            chip.addView(close, closeParams);
        }

        chip.setClickable(true);
        chip.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (selecting) {
                    if (selectedTabs.contains(tab)) {
                        selectedTabs.remove(tab);
                    } else {
                        selectedTabs.add(tab);
                    }
                    if (selectedTabs.isEmpty()) {
                        exitSelection();
                    } else {
                        refreshTabs();
                    }
                } else {
                    activate(tab);
                }
            }
        });
        chip.setOnLongClickListener(
                new View.OnLongClickListener() {
                    @Override public boolean onLongClick(View v) {
                        selecting = true;
                        selectedTabs.add(tab);
                        if (selectionBar != null) {
                            selectionBar.setVisibility(View.VISIBLE);
                        }
                        refreshTabs();
                        return true;
                    }
                });
        LinearLayout.LayoutParams params = UiLayout.lp(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        UiLayout.withMargins(activity, params, 0, 0, 6, 0);
        chip.setLayoutParams(params);
        return chip;
    }

    private void scrollTabIntoView(final Tab tab) {
        if (tabScroll == null || tabBar == null) return;
        final int index = tabs.indexOf(tab);
        if (index < 0) return;
        tabScroll.post(new Runnable() {
            @Override public void run() {
                if (index < tabBar.getChildCount()) {
                    View child = tabBar.getChildAt(index);
                    tabScroll.smoothScrollTo(
                            Math.max(0, child.getLeft()
                                    - Theme.dp(activity, 24)), 0);
                }
            }
        });
    }

    /**
     * Fecha abas: com alteração, pergunta salvar e fechar
     * ou descartar. Fechar a última volta ao projeto.
     */
    private void closeTabs(final List<Tab> toClose) {
        if (toClose == null || toClose.isEmpty()) return;
        boolean hasDirty = false;
        for (Tab tab : toClose) if (tab.dirty) hasDirty = true;
        if (!hasDirty) {
            removeTabs(toClose);
            return;
        }
        LinearLayout options = UiLayout.column(activity);
        Button saveAndClose = UiButtons.primary(activity,
                I18n.t("s_editor_save_close"), null);
        Button discard = UiButtons.danger(activity,
                I18n.t("s_editor_discard_close"), null);
        // Sem botão Cancelar aqui: o sheet já traz o dele
        // embaixo (ficavam dois).
        options.addView(saveAndClose, UiLayout.matchWrap());
        Widgets.addSpaced(activity, options, discard, 10);
        final android.app.AlertDialog dialog = Dialogs.custom(
                activity, I18n.t("s132"), options, null, null);
        saveAndClose.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (dialog != null) dialog.dismiss();
                saveTabs(toClose, 0, new Runnable() {
                    @Override public void run() {
                        removeTabs(toClose);
                    }
                });
            }
        });
        discard.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (dialog != null) dialog.dismiss();
                removeTabs(toClose);
            }
        });
    }

    private void removeTabs(List<Tab> toClose) {
        int activeIndex = tabs.indexOf(activeTab);
        boolean activeRemoved = toClose.contains(activeTab);
        tabs.removeAll(toClose);
        selectedTabs.removeAll(toClose);
        if (selecting && selectedTabs.isEmpty()) {
            selecting = false;
            if (selectionBar != null) {
                selectionBar.setVisibility(View.GONE);
            }
        }
        if (tabs.isEmpty()) {
            activeTab = null;
            file = null;
            refreshTabs();
            activity.backToProject();
            return;
        }
        if (activeRemoved) {
            int next = Math.min(
                    Math.max(0, activeIndex), tabs.size() - 1);
            activeTab = null;
            activate(tabs.get(next));
        } else {
            refreshTabs();
        }
    }

    /**
     * Botão +: sheet com o mesmo File Explorer do projeto
     * em miniatura para navegar e abrir outro arquivo;
     * a escolha entra/alterna na barra de abas.
     */
    private void showOpenFileSheet() {
        if (project == null) return;
        final android.app.AlertDialog[] holder =
                new android.app.AlertDialog[1];
        FileExplorer explorer = new FileExplorer(activity, project,
                new FileExplorer.Listener() {
                    @Override public void openFile(final File chosen) {
                        // Texto pelo conteúdo, igual ao
                        // explorador: .lua/sem extensão abre,
                        // binário com nome de texto não.
                        activity.runAsync(new Runnable() {
                            @Override public void run() {
                                final FileContent.Kind kind =
                                        FileContent.kindOf(chosen);
                                activity.postUi(new Runnable() {
                                    @Override public void run() {
                                        if (kind
                                                != FileContent.Kind.TEXT) {
                                            activity.notice(I18n.t("s304")
                                                    + chosen.getName());
                                            return;
                                        }
                                        if (chosen.length()
                                                > FileContent
                                                        .MAX_TEXT_BYTES) {
                                            activity.notice(I18n.t(
                                                    "s_viewer_too_large")
                                                    + Files.humanSize(
                                                            FileContent
                                                                    .MAX_TEXT_BYTES));
                                            return;
                                        }
                                        if (holder[0] != null) {
                                            holder[0].dismiss();
                                        }
                                        open(project, chosen);
                                    }
                                });
                            }
                        });
                    }

                    @Override public File activeFile() {
                        return file;
                    }

                    @Override public boolean activeDirty() {
                        return dirty;
                    }

                    @Override public void refreshTree(boolean force) {
                    }

                    @Override public void onFileMoved(
                            File from, File to) {
                        EditorScreen.this.onFileMoved(from, to);
                    }

                    @Override public void onFileDeleted(File gone) {
                        EditorScreen.this.onFileDeleted(gone);
                    }
                });
        View root = explorer.root();
        int sheetHeight = (int) (activity.getResources()
                .getDisplayMetrics().heightPixels * 0.80f);
        root.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                sheetHeight));
        holder[0] = Dialogs.customExpanded(activity,
                I18n.t("s_editor_open_file"), root);
        // Lazy: raiz + primeiro nível já, índice no fundo
        // (o Explorer cuida; sem scan completo aqui).
        explorer.expandTopLevel();
    }
}
