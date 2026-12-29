package com.opus.ide.screens.project.explorer;

import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.AdapterView;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import com.opus.engine.Models;
import com.opus.engine.Prefs;
import com.opus.engine.ProjectManager;
import com.opus.ide.core.MainActivity;
import com.opus.ui.components.Dialogs;
import com.opus.ui.components.OpusProgress;
import com.opus.ui.core.I18n;
import com.opus.ui.core.UiButtons;
import com.opus.ui.core.UiLayout;
import com.opus.ui.core.UiRows;
import com.opus.ui.core.UiStyle;
import com.opus.ui.core.UiText;
import com.opus.ui.theme.Theme;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Explorer de arquivos do projeto: árvore hierárquica real.
 *
 * Pastas e arquivos na mesma árvore, cada pasta expande e
 * recolhe sozinha, o estado de expansão fica salvo por
 * projeto e sobrevive a atualização da lista. Carregamento
 * preguiçoso de verdade: abrir lê só a raiz e as pastas já
 * expandidas; expandir lê só aquele nível, no fundo, com a
 * linha de carregando no lugar. A pesquisa usa um índice
 * completo varrido no fundo (mesmo padrão da lista de
 * projetos: geração, runAsync/postUi, lote de 200ms e
 * OpusProgress), com resultado progressivo e sem teto —
 * nenhum arquivo fica escondido por limite. Barra superior
 * compacta (novo arquivo/pasta, pesquisa, atualizar, opções),
 * breadcrumb da pasta selecionada e barra da área de
 * transferência quando há algo para colar.
 *
 * Tudo visual sai do tema nativo da IDE (papéis de cor e
 * componentes existentes); trocar o tema repinta a árvore
 * sem reconstruir a tela.
 */
public final class FileExplorer {

    public interface Listener {
        void openFile(File file);
        File activeFile();
        boolean activeDirty();
        void refreshTree(boolean force);
        void onFileMoved(File from, File to);
        void onFileDeleted(File file);
    }

    public final MainActivity activity;
    public final Models.ProjectInfo project;
    private final Listener listener;
    public final FileExplorerActions actions;

    private final LinearLayout root;
    private final LinearLayout searchRow;
    private final EditText searchInput;
    private final LinearLayout breadcrumbBox;
    private final LinearLayout clipboardBar;
    private final TextView summaryView;
    private final TextView emptyView;
    private final ListView listView;
    private final FileTreeAdapter adapter;

    private FileNode tree;
    private final Set<String> expanded =
            Collections.synchronizedSet(new HashSet<String>());
    private boolean stateRestored;
    private boolean defaultsPending;
    private String selectedRel = "";
    private String selectedDirRel = "";
    private String query = "";
    private boolean searchOpen;
    private String lastRevealedActive;
    private String pendingReveal;
    private boolean pendingRevealScroll;
    private boolean pendingRevealTried;

    // Carga preguiçosa + índice de pesquisa. generation
    // invalida varredura velha (mesmo padrão da lista de
    // projetos); o índice completo fica em cache estático
    // por 60s, como o cache que a aba já tinha, para
    // reabrir o projeto/sheet não varrer tudo de novo.
    private int generation;
    private boolean firstLoaded;
    private boolean indexing;
    private boolean indexReady;
    private boolean showHidden;
    private long loadedAt;
    private int totalDirs;
    private int totalFiles;
    private boolean pendingExpandAll;
    private long lastProgressRenderAt;
    private final List<FileIndex.Entry> index =
            new ArrayList<FileIndex.Entry>();
    private OpusProgress progressView;

    public FileExplorer(MainActivity activity, Models.ProjectInfo project,
                        Listener listener) {
        this.activity = activity;
        this.project = project;
        this.listener = listener;
        this.actions = new FileExplorerActions(this);
        this.adapter = new FileTreeAdapter(activity);

        root = UiLayout.column(activity);
        root.addView(buildToolbar(), UiLayout.matchWrap());
        root.addView(UiLayout.spacer(activity, 8));

        searchRow = UiLayout.row(activity);
        searchRow.setGravity(Gravity.CENTER_VERTICAL);
        searchInput = UiRows.input(activity, I18n.t("s298"), true);
        searchInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(
                    CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(
                    CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) {
                query = s.toString().trim();
                render();
            }
        });
        searchRow.addView(searchInput, UiLayout.weight(1));
        searchRow.addView(UiButtons.compactIconButton(activity, "x",
                I18n.t("s_explorer_close_search"),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        closeSearch();
                    }
                }));
        searchRow.setVisibility(View.GONE);
        root.addView(searchRow, UiLayout.matchWrap());

        breadcrumbBox = UiLayout.column(activity);
        root.addView(breadcrumbBox, UiLayout.matchWrap());

        clipboardBar = UiLayout.row(activity);
        clipboardBar.setGravity(Gravity.CENTER_VERTICAL);
        clipboardBar.setVisibility(View.GONE);
        root.addView(clipboardBar, UiLayout.matchWrap());

        summaryView = UiText.caption(activity, "");
        root.addView(summaryView);
        progressView = new OpusProgress(activity);
        progressView.setPercent(-1);
        progressView.setVisibility(View.GONE);
        root.addView(progressView, UiLayout.matchWrap());
        root.addView(UiLayout.spacer(activity, 6));

        emptyView = UiText.muted(activity, "");
        emptyView.setGravity(Gravity.CENTER);
        UiLayout.padding(activity, emptyView, 16, 28, 16, 28);
        emptyView.setVisibility(View.GONE);
        root.addView(emptyView, UiLayout.matchWrap());

        listView = new ListView(activity);
        listView.setAdapter(adapter);
        listView.setDivider(null);
        listView.setDividerHeight(0);
        listView.setCacheColorHint(0);
        listView.setVerticalScrollBarEnabled(false);
        listView.setOverScrollMode(View.OVER_SCROLL_NEVER);
        listView.setClipToPadding(false);
        listView.setOnItemClickListener(
                new AdapterView.OnItemClickListener() {
                    @Override public void onItemClick(AdapterView<?> parent,
                            View view, int position, long id) {
                        onNodeTap(adapter.nodeAt(position));
                    }
                });
        listView.setOnItemLongClickListener(
                new AdapterView.OnItemLongClickListener() {
                    @Override public boolean onItemLongClick(
                            AdapterView<?> parent, View view,
                            int position, long id) {
                        FileNode node = adapter.nodeAt(position);
                        if (node == null || node.placeholder) return false;
                        select(node);
                        actions.showMenu(node);
                        return true;
                    }
                });
        root.addView(listView, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
    }

    public View root() { return root; }
    public ListView listView() { return listView; }
    public FileTreeAdapter adapter() { return adapter; }
    public Listener listener() { return listener; }
    public String selectedDirRel() { return selectedDirRel; }
    public String projectRootPath() {
        return project.dir.getAbsolutePath();
    }

    private View buildToolbar() {
        LinearLayout toolbar = UiLayout.row(activity);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout titles = UiLayout.column(activity);
        titles.addView(UiText.text(activity, I18n.t("s_tx_app_87"), 16,
                Theme.TEXT, true));
        TextView projectName = UiText.caption(activity,
                project.config.name);
        projectName.setSingleLine(true);
        titles.addView(projectName);
        toolbar.addView(titles, UiLayout.weight(1));
        toolbar.addView(UiButtons.compactIconButton(activity, "file-plus",
                I18n.t("s302"), new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        actions.createDialog(selectedDirRel, false);
                    }
                }));
        toolbar.addView(UiButtons.compactIconButton(activity, "folder-plus",
                I18n.t("s303"), new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        actions.createDialog(selectedDirRel, true);
                    }
                }));
        toolbar.addView(UiButtons.compactIconButton(activity, "search",
                I18n.t("s_explorer_search"), new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        if (searchOpen) closeSearch();
                        else openSearch();
                    }
                }));
        toolbar.addView(UiButtons.compactIconButton(activity, "refresh-cw",
                I18n.t("s_explorer_refresh"), new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        reload(true);
                    }
                }));
        toolbar.addView(UiButtons.compactIconButton(activity,
                "ellipsis-vertical", I18n.t("s_explorer_options"),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        showOptions();
                    }
                }));
        return toolbar;
    }

    private void showOptions() {
        final boolean hidden = Prefs.showHiddenFiles(activity);
        Dialogs.menu(activity, I18n.t("s_tx_app_87"),
                new String[]{"list-collapse", "unfold-vertical",
                        "locate-fixed", "eye", "refresh-cw"},
                new String[]{I18n.t("s_explorer_collapse_all"),
                        I18n.t("s_explorer_expand_all"),
                        I18n.t("s_explorer_reveal_active"),
                        I18n.t(hidden ? "s_explorer_hide_hidden"
                                : "s_explorer_show_hidden"),
                        I18n.t("s_explorer_refresh")},
                new Runnable[]{
                        new Runnable() {
                            @Override public void run() {
                                expanded.clear();
                                persistState();
                                render();
                            }
                        },
                        new Runnable() {
                            @Override public void run() {
                                expandAll();
                            }
                        },
                        new Runnable() {
                            @Override public void run() {
                                revealActive(true);
                            }
                        },
                        new Runnable() {
                            @Override public void run() {
                                Prefs.setShowHiddenFiles(activity, !hidden);
                                reload(true);
                            }
                        },
                        new Runnable() {
                            @Override public void run() {
                                reload(true);
                            }
                        }});
    }

    /**
     * Expandir tudo precisa da árvore inteira: com o índice
     * pronto monta de uma vez; sem ele, espera a varredura
     * (progresso na tela) e expande quando ela terminar.
     */
    public void expandAll() {
        if (indexReady) {
            applyExpandAll();
        } else {
            pendingExpandAll = true;
            if (tree == null) reload(false);
            render();
        }
    }

    private void applyExpandAll() {
        pendingExpandAll = false;
        List<Models.FileEntry> entries =
                new ArrayList<Models.FileEntry>(index.size());
        for (FileIndex.Entry item : index) entries.add(item.entry);
        tree = FileNode.build(project.dir, project.config.name,
                entries);
        expanded.clear();
        for (FileIndex.Entry item : index) {
            if (item.entry.directory) {
                expanded.add(item.entry.relativePath);
            }
        }
        persistState();
        render();
    }

    // ---------- dados e estado ----------

    /** Primeira abertura: raiz na tela já, resto no fundo. */
    public void start() {
        reload(false);
    }

    /**
     * Recarrega sem travar a tela. Sem força e com índice
     * fresco (<60s, o cache que a aba já tinha) só repinta.
     * Com força, relê raiz + pastas expandidas e refaz o
     * índice no fundo; a árvore atual fica visível até a
     * nova primeira tela ficar pronta quando já havia uma.
     */
    public void reload(boolean force) {
        boolean hidden = Prefs.showHiddenFiles(activity);
        if (!force && tree != null && firstLoaded && indexReady
                && hidden == showHidden
                && System.currentTimeMillis() - loadedAt < 60000) {
            render();
            revealActive(false);
            return;
        }
        if (!force && indexing && tree != null) {
            render();
            return;
        }
        showHidden = hidden;
        final int gen = ++generation;
        if (!stateRestored) {
            restoreState();
            stateRestored = true;
        }
        if (force) FileIndex.clear(projectRootPath() + "|");
        boolean keepTree = tree != null && firstLoaded;
        if (!keepTree) {
            tree = FileNode.root(project.dir, project.config.name);
            firstLoaded = false;
        }
        indexReady = false;
        indexing = true;
        synchronized (index) {
            index.clear();
        }
        render();

        final boolean useDefaults = defaultsPending;
        defaultsPending = false;
        final Set<String> chain = new HashSet<String>(expanded);
        if (pendingReveal != null) {
            chain.addAll(FileNode.ancestorsOf(pendingReveal));
        }
        activity.runAsync(new Runnable() {
            @Override public void run() {
                // Primeira tela útil: raiz + pastas expandidas
                // (ou o padrão de primeira abertura), nível a
                // nível. Nada além disso é lido agora.
                FileNode fresh = FileNode.root(project.dir,
                        project.config.name);
                fresh.loadChildren(showHidden);
                if (useDefaults) {
                    expandDefaults(fresh);
                    chain.addAll(expandedSnapshot());
                }
                loadChain(fresh, chain, showHidden);
                if (gen != generation) return;
                activity.postUi(new Runnable() {
                    @Override public void run() {
                        if (gen != generation) return;
                        tree = fresh;
                        firstLoaded = true;
                        validateSelectedDir();
                        render();
                        if (defaultsPending) expandTopLevel();
                        else if (!revealPending()) {
                            revealActive(false);
                        }
                    }
                });
                buildIndex(gen);
            }
        });
    }

    private Set<String> expandedSnapshot() {
        synchronized (expanded) {
            return new HashSet<String>(expanded);
        }
    }

    /**
     * Carrega os níveis das pastas pedidas, pai antes.
     * Mapa caminho->nó montado conforme os níveis chegam:
     * estado salvo com milhares de pastas expandidas não
     * vira busca linear por pasta.
     */
    static void loadChain(FileNode rootNode, Set<String> dirs,
                          boolean showHidden) {
        List<String> ordered = new ArrayList<String>(dirs);
        Collections.sort(ordered, new Comparator<String>() {
            @Override public int compare(String a, String b) {
                return depthOf(a) - depthOf(b);
            }
        });
        java.util.Map<String, FileNode> byPath =
                new java.util.HashMap<String, FileNode>();
        rootNode.loadChildren(showHidden);
        byPath.put("", rootNode);
        for (FileNode child : rootNode.children) {
            byPath.put(child.relativePath, child);
        }
        for (String dir : ordered) {
            if (dir.isEmpty()) continue;
            FileNode node = byPath.get(dir);
            if (node == null || !node.directory) continue;
            node.loadChildren(showHidden);
            for (FileNode child : node.children) {
                byPath.put(child.relativePath, child);
            }
        }
    }

    private static int depthOf(String path) {
        int depth = 0;
        for (int i = 0; i < path.length(); i++) {
            if (path.charAt(i) == '/') depth++;
        }
        return depth;
    }

    /**
     * Índice completo da pesquisa, no fundo e progressivo:
     * resultado parcial já aparece (lote a cada 200ms, como
     * a lista de projetos) e o total fecha no fim. Sem teto:
     * todo arquivo do filtro entra, build/ e ocultos seguem
     * a regra de sempre. Sem canonicalPath por arquivo —
     * só por pasta, contra laço de symlink.
     */
    private void buildIndex(final int gen) {
        String key = projectRootPath() + "|" + showHidden;
        List<FileIndex.Entry> fromCache = FileIndex.cached(key);
        if (fromCache != null) {
            synchronized (index) {
                index.clear();
                index.addAll(fromCache);
            }
            finishIndex(gen, key, false);
            return;
        }
        List<FileIndex.Entry> found =
                new ArrayList<FileIndex.Entry>();
        FileIndex.scan(project.dir, "", found, showHidden,
                new FileIndex.Gate() {
                    @Override public boolean alive() {
                        return gen == generation;
                    }
                    @Override public void progress(
                            List<FileIndex.Entry> partial) {
                        publishPartial(gen, partial);
                    }
                });
        if (gen != generation) return;
        FileIndex.sort(found);
        synchronized (index) {
            index.clear();
            index.addAll(found);
        }
        finishIndex(gen, key, true);
    }

    private void finishIndex(final int gen, String key,
                             boolean storeCache) {
        int dirs = 0;
        int files = 0;
        synchronized (index) {
            for (FileIndex.Entry item : index) {
                if (item.entry.directory) dirs++; else files++;
            }
            if (storeCache) FileIndex.store(key, index);
        }
        totalDirs = dirs;
        totalFiles = files;
        activity.postUi(new Runnable() {
            @Override public void run() {
                if (gen != generation) return;
                indexing = false;
                indexReady = true;
                loadedAt = System.currentTimeMillis();
                validateSelectedDir();
                render();
                if (pendingExpandAll) applyExpandAll();
                revealPending();
            }
        });
    }

    /** Resultado parcial ao vivo, no máximo a cada 200ms. */
    private void publishPartial(final int gen,
                                List<FileIndex.Entry> partial) {
        long now = System.currentTimeMillis();
        if (now - lastProgressRenderAt < 200) return;
        lastProgressRenderAt = now;
        synchronized (index) {
            index.clear();
            index.addAll(partial);
        }
        activity.postUi(new Runnable() {
            @Override public void run() {
                if (gen == generation) render();
            }
        });
    }

    /**
     * Compatibilidade: lista pronta vira árvore + índice
     * completos de uma vez, sem varredura.
     */
    public void setEntries(List<Models.FileEntry> newEntries) {
        generation++;
        if (!stateRestored) {
            restoreState();
            stateRestored = true;
        }
        tree = FileNode.build(project.dir, project.config.name,
                newEntries);
        synchronized (index) {
            index.clear();
            if (newEntries != null) {
                for (Models.FileEntry entry : newEntries) {
                    index.add(new FileIndex.Entry(entry));
                }
            }
        }
        int dirs = 0;
        int files = 0;
        synchronized (index) {
            for (FileIndex.Entry item : index) {
                if (item.entry.directory) dirs++; else files++;
            }
        }
        totalDirs = dirs;
        totalFiles = files;
        firstLoaded = true;
        indexing = false;
        indexReady = true;
        loadedAt = System.currentTimeMillis();
        if (defaultsPending) {
            defaultsPending = false;
            expandDefaults(tree);
        }
        validateSelectedDir();
        render();
        if (!revealPending()) revealActive(false);
    }

    private void restoreState() {
        String saved = Prefs.explorerExpanded(activity,
                projectRootPath());
        if (saved == null) {
            // Primeira vez: abre o primeiro nível e a cadeia
            // principal do Android, sem escancarar o projeto.
            defaultsPending = true;
        } else if (!saved.isEmpty()) {
            for (String path : saved.split("\n")) {
                if (!path.isEmpty()) expanded.add(path);
            }
        }
        String dir = Prefs.explorerSelectedDir(activity,
                projectRootPath());
        if (dir != null && !dir.isEmpty()) {
            selectedDirRel = dir;
            selectedRel = dir;
        }
    }

    private void validateSelectedDir() {
        // Só o índice completo prova que a pasta salva sumiu;
        // antes disso ela pode só não ter sido lida ainda.
        if (selectedDirRel.isEmpty() || !indexReady) return;
        synchronized (index) {
            for (FileIndex.Entry item : index) {
                if (item.entry.relativePath.equals(selectedDirRel)) {
                    return;
                }
            }
        }
        selectedDirRel = "";
        selectedRel = "";
    }

    /**
     * Abre o primeiro nível e a cadeia principal para a
     * navegação rápida mostrar o projeto de cara. Lê só
     * esses níveis, no fundo.
     */
    public void expandTopLevel() {
        defaultsPending = true;
        if (tree == null || !firstLoaded) {
            reload(false);
            return;
        }
        final int gen = generation;
        final FileNode current = tree;
        activity.runAsync(new Runnable() {
            @Override public void run() {
                expandDefaults(current);
                loadChain(current, expandedSnapshot(), showHidden);
                activity.postUi(new Runnable() {
                    @Override public void run() {
                        if (gen != generation) return;
                        defaultsPending = false;
                        render();
                        revealActive(false);
                    }
                });
            }
        });
    }

    /** Padrão de primeira abertura; roda fora da tela. */
    private void expandDefaults(FileNode node) {
        if (node == null) return;
        node.loadChildren(showHidden);
        for (FileNode child : node.children) {
            if (!child.directory) continue;
            if (child.depth <= 1
                    || child.relativePath.equals("app/src")
                    || child.relativePath.equals("app/src/main")) {
                expanded.add(child.relativePath);
                expandDefaults(child);
            }
        }
    }

    /**
     * Expande pasta ainda não lida: linha de carregando na
     * hora, nível lido no fundo, tela atualiza sozinha.
     */
    private void ensureLoaded(final FileNode node) {
        if (node == null || !node.directory
                || node.childrenLoaded || node.loading) return;
        node.loading = true;
        final int gen = generation;
        activity.runAsync(new Runnable() {
            @Override public void run() {
                node.loadChildren(showHidden);
                activity.postUi(new Runnable() {
                    @Override public void run() {
                        if (gen == generation) render();
                    }
                });
            }
        });
    }

    private void persistState() {
        StringBuilder joined = new StringBuilder();
        synchronized (expanded) {
            for (String path : expanded) {
                if (joined.length() > 0) joined.append('\n');
                joined.append(path);
            }
        }
        Prefs.setExplorerExpanded(activity, projectRootPath(),
                joined.toString());
        Prefs.setExplorerSelectedDir(activity, projectRootPath(),
                selectedDirRel);
    }

    /** Depois de uma operação, recarrega e revela o resultado. */
    public void afterOperation(String revealRel) {
        pendingReveal = revealRel;
        pendingRevealScroll = true;
        pendingRevealTried = false;
        reload(true);
    }

    /** Renomear/mover: o estado acompanha o caminho novo. */
    public void remapPaths(String oldRel, String newRel) {
        Set<String> remapped = new HashSet<String>();
        synchronized (expanded) {
            for (String path : expanded) {
                remapped.add(remap(path, oldRel, newRel));
            }
            expanded.clear();
            expanded.addAll(remapped);
        }
        selectedRel = remap(selectedRel, oldRel, newRel);
        selectedDirRel = remap(selectedDirRel, oldRel, newRel);
        persistState();
    }

    private String remap(String path, String oldRel, String newRel) {
        if (path.equals(oldRel)) return newRel;
        if (path.startsWith(oldRel + "/")) {
            return newRel + path.substring(oldRel.length());
        }
        return path;
    }

    // ---------- interação ----------

    public void select(FileNode node) {
        selectedRel = node.relativePath;
        selectedDirRel = node.directory
                ? node.relativePath
                : FileNode.parentPath(node.relativePath);
        persistState();
        render();
    }

    private void onNodeTap(FileNode node) {
        if (node == null || node.placeholder) return;
        if (searchMode()) {
            if (node.directory) {
                closeSearch();
                reveal(node.relativePath, true);
            } else {
                select(node);
                listener.openFile(node.file);
            }
            return;
        }
        if (node.directory) {
            select(node);
            if (!node.isRoot()) {
                if (expanded.contains(node.relativePath)) {
                    expanded.remove(node.relativePath);
                } else {
                    expanded.add(node.relativePath);
                    ensureLoaded(node);
                }
                persistState();
                render();
            }
        } else {
            select(node);
            listener.openFile(node.file);
        }
    }

    public boolean searchMode() {
        return searchOpen && !query.isEmpty();
    }

    private void openSearch() {
        searchOpen = true;
        searchRow.setVisibility(View.VISIBLE);
        searchInput.requestFocus();
    }

    private void closeSearch() {
        searchOpen = false;
        query = "";
        searchInput.setText("");
        searchRow.setVisibility(View.GONE);
        render();
    }

    /** Voltar fecha a pesquisa antes de sair da tela. */
    public boolean handleBack() {
        if (searchOpen) {
            closeSearch();
            return true;
        }
        return false;
    }

    /**
     * Expande os ancestrais, seleciona e rola até o item.
     * Ancestral ainda não lido carrega no fundo e o reveal
     * termina sozinho quando o nível chega.
     */
    public void reveal(String relativePath, boolean scroll) {
        revealInternal(relativePath, scroll, true);
    }

    private boolean revealInternal(String relativePath,
                                   boolean scroll,
                                   boolean allowQueue) {
        if (relativePath == null) return false;
        for (String ancestor : FileNode.ancestorsOf(relativePath)) {
            expanded.add(ancestor);
        }
        FileNode node = tree == null ? null : tree.find(relativePath);
        if (node == null) {
            if (!allowQueue) return false;
            pendingReveal = relativePath;
            pendingRevealScroll = scroll;
            pendingRevealTried = false;
            persistState();
            render();
            loadAncestorsAsync(relativePath);
            return false;
        }
        selectedRel = node.relativePath;
        selectedDirRel = node.directory
                ? node.relativePath
                : FileNode.parentPath(node.relativePath);
        persistState();
        render();
        if (scroll) {
            final int position = adapter.indexOf(relativePath);
            if (position >= 0) {
                listView.post(new Runnable() {
                    @Override public void run() {
                        listView.setSelection(position);
                    }
                });
            }
        }
        return true;
    }

    private void loadAncestorsAsync(final String relativePath) {
        if (tree == null) {
            if (!indexing) reload(false);
            return;
        }
        final int gen = generation;
        final FileNode current = tree;
        activity.runAsync(new Runnable() {
            @Override public void run() {
                Set<String> chain = new HashSet<String>(
                        FileNode.ancestorsOf(relativePath));
                loadChain(current, chain, showHidden);
                activity.postUi(new Runnable() {
                    @Override public void run() {
                        if (gen == generation) revealPending();
                    }
                });
            }
        });
    }

    /** Termina um reveal esperando nível/índice. */
    private boolean revealPending() {
        if (pendingReveal == null) return false;
        if (!firstLoaded) return false; // espera a 1ª tela
        String target = pendingReveal;
        if (tree == null || tree.find(target) == null) {
            if (!pendingRevealTried) {
                // Ancestrais podem não ter entrado na cadeia
                // da carga: lê só eles e tenta uma vez mais.
                pendingRevealTried = true;
                loadAncestorsAsync(target);
                return false;
            }
            pendingReveal = null; // sumiu de verdade
            return false;
        }
        boolean scroll = pendingRevealScroll;
        pendingReveal = null;
        return revealInternal(target, scroll, false);
    }

    /** Auto Reveal: localiza o arquivo aberto no editor. */
    public void revealActive(boolean force) {
        File active = listener.activeFile();
        if (active == null || tree == null) return;
        String rel = ProjectManager.relativePath(project.dir, active);
        if (rel == null || rel.isEmpty()) return;
        if (!force && rel.equals(lastRevealedActive)
                && tree.find(rel) != null) {
            render();
            return;
        }
        lastRevealedActive = rel;
        reveal(rel, true);
    }

    public String activeRelativePath() {
        File active = listener.activeFile();
        if (active == null) return null;
        return ProjectManager.relativePath(project.dir, active);
    }

    // ---------- desenho ----------

    public void render() {
        if (tree == null) return;
        boolean busy = !firstLoaded || indexing
                || pendingExpandAll;
        progressView.setVisibility(busy ? View.VISIBLE : View.GONE);
        if (busy) progressView.setPercent(-1);

        List<FileNode> rows = new ArrayList<FileNode>();
        if (searchMode()) {
            String needle = query.toLowerCase(Locale.US);
            List<FileIndex.Entry> matches = new ArrayList<FileIndex.Entry>();
            synchronized (index) {
                for (FileIndex.Entry item : index) {
                    if (item.lowerPath.contains(needle)) {
                        matches.add(item);
                    }
                }
            }
            if (!indexReady) {
                // Parcial ainda sem ordem final: ordena só os
                // resultados, sem teto de exibição.
                FileIndex.sort(matches);
            }
            for (FileIndex.Entry item : matches) rows.add(item.node());
            summaryView.setText(rows.size()
                    + I18n.t("s305") + query + "\""
                    + (indexReady ? ""
                            : " · " + I18n.t("s_explorer_searching")));
            emptyView.setText(indexReady
                    ? I18n.t("s309") + query + "\""
                    : I18n.t("s_explorer_searching"));
        } else {
            synchronized (expanded) {
                tree.flatten(expanded, rows);
            }
            if (indexReady) {
                summaryView.setText(totalDirs + I18n.t("s306")
                        + (totalDirs == 1 ? "" : "s")
                        + " · " + totalFiles + I18n.t("s308"));
            } else {
                int found;
                synchronized (index) {
                    found = index.size();
                }
                summaryView.setText(
                        I18n.t("s_explorer_loading_files")
                        + (found > 0 ? " " + found : ""));
            }
            emptyView.setText(I18n.t("s310"));
        }
        emptyView.setVisibility(firstLoaded && (rows.isEmpty()
                || (rows.size() == 1 && rows.get(0).isRoot()))
                ? View.VISIBLE : View.GONE);

        String cutRel = null;
        if (FileClipboard.has(projectRootPath()) && FileClipboard.isCut()) {
            cutRel = ProjectManager.relativePath(project.dir,
                    FileClipboard.source());
        }
        adapter.setRows(rows, expanded, searchMode(), selectedRel,
                activeRelativePath(), listener.activeDirty(), cutRel);
        renderBreadcrumb();
        renderClipboardBar();
    }

    private void renderBreadcrumb() {
        breadcrumbBox.removeAllViews();
        android.widget.HorizontalScrollView scroll =
                new android.widget.HorizontalScrollView(activity);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout row = UiLayout.row(activity);
        row.setGravity(Gravity.CENTER_VERTICAL);
        addCrumb(row, project.config.name, "",
                selectedDirRel.isEmpty());
        if (!selectedDirRel.isEmpty()) {
            String[] parts = selectedDirRel.split("/");
            StringBuilder path = new StringBuilder();
            for (int i = 0; i < parts.length; i++) {
                if (i > 0) path.append('/');
                path.append(parts[i]);
                row.addView(UiText.text(activity, "  ›  ", 14,
                        Theme.FAINT, false));
                addCrumb(row, parts[i], path.toString(),
                        i == parts.length - 1);
            }
        }
        scroll.addView(row);
        breadcrumbBox.addView(scroll, UiLayout.matchWrap());
        breadcrumbBox.addView(UiLayout.spacer(activity, 8));
    }

    private void addCrumb(LinearLayout row, String label,
                          final String targetDir, boolean current) {
        TextView crumb = UiText.text(activity, label, 13,
                current ? Theme.TEXT : Theme.ACCENT, current);
        crumb.setSingleLine(true);
        UiLayout.padding(activity, crumb, 9, 6, 9, 6);
        UiStyle.tagBackground(crumb,
                current ? Theme.ROLE_SELECTED : Theme.ROLE_SURFACE_2,
                999, current ? Theme.ROLE_SELECTED : Theme.ROLE_SURFACE_2);
        crumb.setClickable(!current);
        if (!current) {
            crumb.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    reveal(targetDir, true);
                }
            });
        }
        row.addView(crumb);
    }

    private void renderClipboardBar() {
        clipboardBar.removeAllViews();
        if (!FileClipboard.has(projectRootPath())) {
            clipboardBar.setVisibility(View.GONE);
            return;
        }
        clipboardBar.setVisibility(View.VISIBLE);
        UiStyle.tagBackground(clipboardBar, Theme.ROLE_SURFACE_2, 10,
                Theme.ROLE_SURFACE_2);
        UiLayout.padding(activity, clipboardBar, 10, 6, 6, 6);
        TextView label = UiText.text(activity,
                I18n.t(FileClipboard.isCut()
                        ? "s_explorer_cutting" : "s_explorer_copying")
                        + FileClipboard.source().getName(), 13,
                Theme.TEXT, false);
        label.setSingleLine(true);
        clipboardBar.addView(label, UiLayout.weight(1));
        Button paste = UiButtons.primary(activity,
                I18n.t("s_explorer_paste_here"),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        FileNode dir = tree == null ? null
                                : tree.find(selectedDirRel);
                        if (dir != null) actions.pasteInto(dir);
                    }
                });
        clipboardBar.addView(paste);
        clipboardBar.addView(UiButtons.compactIconButton(activity, "x",
                I18n.t("s_explorer_cancel_clipboard"),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        FileClipboard.clear();
                        render();
                    }
                }));
    }
}
