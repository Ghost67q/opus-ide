package com.opus.ide.screens.projects;

import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.opus.engine.AppIcon;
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
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import com.opus.ide.screens.editor.IconEditor;
import com.opus.ide.screens.editor.IconPreviewView;
import com.opus.ide.core.CloneJobs;
import com.opus.ide.core.MainActivity;
import com.opus.ide.screens.settings.ThemeEditor;
import com.opus.ide.components.Widgets;
import com.opus.ui.core.UiLayout;
import com.opus.ui.core.UiText;
import com.opus.ui.core.UiButtons;
import com.opus.ui.core.UiRows;

/** Lista de projetos: nome, versão e tipo (Java, Kotlin ou ambos). */
public final class ProjectsScreen {

    public final ProjectCardFactory cardFactory = new ProjectCardFactory(this);
    ProjectTheme pendingTheme;
    ProjectIcon pendingIcon;
    byte[] pendingIconImage;
    public final ProjectDialogs dialogs = new ProjectDialogs(this);

    final MainActivity activity;
    final View rootView;
    LinearLayout cloneBox;
    CloneCards cloneCards;
    LinearLayout listBox;
    LinearLayout loadingCard;
    OpusProgress loadingProgress;
    TextView statusView;
    TextView rootView2;
    String query = "";
    int searchToken;
    List<Models.ProjectInfo> cachedProjects;
    int loadGeneration;
    // loading: primeira carga (sem lista ainda, incremental).
    // refreshing: recarga silenciosa com a lista já na tela.
    boolean loading;
    boolean refreshing;
    boolean pendingForceRefresh;
    // Assinatura do que está desenhado: voltar pra tela com a
    // mesma assinatura não reconstrói card nenhum.
    String renderedSignature;
    // Carga incremental: projetos que já chegaram do disco,
    // os que estão na tela (filtrados, em ordem) e o lote
    // esperando o próximo flush de ~200ms.
    final List<Models.ProjectInfo> partialProjects =
            new ArrayList<Models.ProjectInfo>();
    final Set<String> partialPaths = new HashSet<String>();
    final List<Models.ProjectInfo> shownFiltered =
            new ArrayList<Models.ProjectInfo>();
    final List<Models.ProjectInfo> shownArchived =
            new ArrayList<Models.ProjectInfo>();
    boolean archivedHeaderShown;
    final List<Models.ProjectInfo> pendingBatch =
            new ArrayList<Models.ProjectInfo>();
    boolean batchScheduled;
    long lastBatchAt;

    /** Ordem da lista: fixados primeiro, depois nome. */
    static final Comparator<Models.ProjectInfo> ORDER =
            new Comparator<Models.ProjectInfo>() {
                @Override public int compare(Models.ProjectInfo a,
                                             Models.ProjectInfo b) {
                    if (a.config.pinned != b.config.pinned) {
                        return a.config.pinned ? -1 : 1;
                    }
                    int byName = a.config.name.compareToIgnoreCase(
                            b.config.name);
                    if (byName != 0) return byName;
                    return a.dir.getAbsolutePath().compareTo(
                            b.dir.getAbsolutePath());
                }
            };

    private final CloneJobs.Listener cloneListener =
            new CloneJobs.Listener() {
                @Override public void onCloneJobsChanged() {
                    if (cloneCards != null) cloneCards.scheduleUpdate();
                }

                @Override public void onCloneJobFinished(
                        CloneJobs.Job job) {
                    if (cloneCards != null) cloneCards.updateNow();
                    if (job.state == CloneJobs.STATE_DONE) {
                        // Projeto pronto entra na lista normal;
                        // abrir é toque do usuário, nunca automático.
                        activity.notice(I18n.t("s_clone_done") + job.name);
                        refreshList(true);
                    } else if (job.state == CloneJobs.STATE_FAILED) {
                        // Erro fica no card com Tentar de novo /
                        // Remover; o notice cobre quem está em
                        // outra tela do app.
                        activity.notice(I18n.t("s_clone_failed")
                                + " · " + job.name);
                    }
                }
            };

    public ProjectsScreen(MainActivity activity) {
        this.activity = activity;
        this.rootView = build();
        CloneJobs.addListener(cloneListener);
        cloneCards.updateNow();
    }

    /** Solta o listener estático quando a Activity morre. */
    public void dispose() {
        CloneJobs.removeListener(cloneListener);
    }

    /** Raiz única da tela: nasce uma vez e fica viva. */
    public View root() {
        return rootView;
    }

    /** Ao voltar para a tela, atualiza só os dados da lista. */
    public void onShow() {
        refreshStatus();
        if (cloneCards != null) cloneCards.updateNow();
        refreshList();
    }

    View build() {
        LinearLayout root = UiLayout.column(activity);
        UiLayout.padding(activity, root, 16, 16, 16, 16);
        root.addView(Widgets.header(activity, "Opus IDE",
                I18n.t("s446"),
                null, null));
        root.addView(UiLayout.spacer(activity, 10));

        LinearLayout statusCard = UiRows.card(activity);
        UiLayout.padding(activity, statusCard, 14, 12, 14, 12);
        statusView = UiText.muted(activity, activity.toolchainStatus);
        statusCard.addView(UiRows.statusRow(activity, Theme.ACCENT_2,
                I18n.t("s447")));
        statusCard.addView(UiLayout.spacer(activity, 6));
        statusCard.addView(statusView);
        statusCard.addView(UiLayout.spacer(activity, 8));
        rootView2 = UiText.caption(activity, "");
        statusCard.addView(rootView2);
        root.addView(statusCard, UiLayout.matchWrap());
        root.addView(UiLayout.spacer(activity, 10));

        EditText search = UiRows.input(activity, I18n.t("s448"), true);
        search.setText(query);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) {
                query = s.toString();
                // Debounce + filtro em memoria: nao reconstrói
                // os cards a cada tecla.
                final int current = ++searchToken;
                search.postDelayed(new Runnable() {
                    @Override public void run() {
                        if (current != searchToken) return;
                        renderProjects(currentSource());
                    }
                }, 180);
            }
        });
        root.addView(search, UiLayout.matchWrap());
        root.addView(UiLayout.spacer(activity, 10));

        // Criar grande + ⋮ do lado, na mesma linha: clonar,
        // atualizar, ajuda e configurações vivem no menu de
        // opções (ProjectsOptionsMenu), sem botões empilhados
        // ocupando a tela inicial.
        LinearLayout actions = UiLayout.row(activity);
        Button create = UiButtons.primary(activity, I18n.t("s449"),
                new View.OnClickListener() {
                    @Override public void onClick(View v) { dialogs.showCreateDialog(); }
                });
        actions.addView(create, UiLayout.weight(1));
        View options = UiButtons.iconButton(activity, "ellipsis-vertical",
                I18n.t("s_home_options"), Theme.ROLE_SURFACE_2,
                Theme.ROLE_TEXT, 52, 22,
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        ProjectsOptionsMenu.show(activity,
                                new ProjectsOptionsMenu.Listener() {
                                    @Override public void onClone() {
                                        dialogs.showCloneDialog();
                                    }
                                    @Override public void onRefresh() {
                                        refreshList(true);
                                    }
                                });
                    }
                });
        options.setContentDescription(I18n.t("s_home_options"));
        LinearLayout.LayoutParams optionsParams = UiLayout.lp(
                Theme.dp(activity, 52), Theme.dp(activity, 52));
        UiLayout.withMargins(activity, optionsParams, 10, 0, 0, 0);
        actions.addView(options, optionsParams);
        root.addView(actions, UiLayout.matchWrap());
        root.addView(UiLayout.spacer(activity, 12));
        root.addView(UiText.sectionLabel(activity, I18n.t("s_nav_projects")));
        root.addView(UiLayout.spacer(activity, 8));

        // Cards de clone no topo da lista, fora do listBox:
        // o tick de progresso não reconstrói os projetos.
        cloneBox = UiLayout.column(activity);
        cloneBox.setVisibility(View.GONE);
        root.addView(cloneBox, UiLayout.matchWrap());
        cloneCards = new CloneCards(this, cloneBox);

        listBox = UiLayout.column(activity);
        root.addView(listBox, UiLayout.matchWrap());
        return UiLayout.scroll(activity, root);
    }

    public void refreshStatus() {
        if (statusView != null) statusView.setText(activity.toolchainStatus);
        if (rootView2 != null) {
            rootView2.setText(ProjectManager.usingStorageRoot(activity)
                    ? I18n.t("s451") + ProjectManager.configuredRoot(activity)
                            .getAbsolutePath()
                    : I18n.t("s452")
                            + I18n.t("s453"));
        }
    }

    public void refreshList() {
        refreshList(false);
    }

    /**
     * Com lista em cache, voltar nunca limpa a tela: o cache
     * entra instantâneo (e só redesenha se a assinatura do
     * que está na tela mudou) e a recarga do disco roda
     * silenciosa em fundo, redesenhando só se algo mudou de
     * verdade. Sem cache (primeira carga), mantém o caminho
     * incremental com card de carregamento e lotes.
     */
    public void refreshList(boolean force) {
        if (listBox == null) return;
        if (loading || refreshing) {
            // Clone que terminou no meio da carga (ou delete):
            // recarrega de novo quando esta terminar.
            if (force) pendingForceRefresh = true;
            return;
        }
        if (cachedProjects == null) {
            firstLoad();
            return;
        }
        if (!signature(cachedProjects).equals(renderedSignature)) {
            renderProjects(cachedProjects);
        }
        silentRefresh();
    }

    /** Primeira carga: incremental, projetos em lotes. */
    void firstLoad() {
        loading = true;
        renderedSignature = null;
        final int generation = ++loadGeneration;
        partialProjects.clear();
        partialPaths.clear();
        synchronized (pendingBatch) {
            pendingBatch.clear();
        }
        renderProjects(partialProjects);
        activity.runAsync(new Runnable() {
            @Override public void run() {
                try {
                    final List<Models.ProjectInfo> projects =
                            ProjectManager.listProjects(activity,
                                    new ProjectManager.ProjectListener() {
                                        @Override public void onProject(
                                                Models.ProjectInfo project) {
                                            queueBatch(generation, project);
                                        }
                                    });
                    activity.postUi(new Runnable() {
                        @Override public void run() {
                            if (generation != loadGeneration) return;
                            loading = false;
                            synchronized (pendingBatch) {
                                pendingBatch.clear();
                            }
                            cachedProjects = new ArrayList<Models.ProjectInfo>(
                                    projects);
                            renderProjects(cachedProjects);
                            drainPendingForce();
                        }
                    });
                } catch (final Throwable t) {
                    activity.postUi(new Runnable() {
                        @Override public void run() {
                            if (generation != loadGeneration) return;
                            loading = false;
                            activity.notice(MainActivity.messageOf(t));
                            renderProjects(partialProjects);
                            drainPendingForce();
                        }
                    });
                }
            }
        });
    }

    /** Recarga em fundo sem tocar na tela, salvo mudança real. */
    void silentRefresh() {
        refreshing = true;
        final int generation = ++loadGeneration;
        activity.runAsync(new Runnable() {
            @Override public void run() {
                try {
                    final List<Models.ProjectInfo> projects =
                            ProjectManager.listProjects(activity);
                    activity.postUi(new Runnable() {
                        @Override public void run() {
                            if (generation != loadGeneration) return;
                            refreshing = false;
                            // Assinatura igual: mantém os cards (e
                            // os objetos) que já estão na tela.
                            if (!signature(projects)
                                    .equals(renderedSignature)) {
                                cachedProjects =
                                        new ArrayList<Models.ProjectInfo>(
                                                projects);
                                renderProjects(cachedProjects);
                            }
                            drainPendingForce();
                        }
                    });
                } catch (final Throwable t) {
                    activity.postUi(new Runnable() {
                        @Override public void run() {
                            if (generation != loadGeneration) return;
                            refreshing = false;
                            activity.notice(MainActivity.messageOf(t));
                            drainPendingForce();
                        }
                    });
                }
            }
        });
    }

    void drainPendingForce() {
        if (pendingForceRefresh) {
            pendingForceRefresh = false;
            refreshList(true);
        }
    }

    /**
     * Mudança feita na própria tela (fixar, arquivar, deletar):
     * redesenha do cache na hora, sem limpar nem recarregar.
     */
    void applyLocalChange() {
        if (cachedProjects != null) renderProjects(cachedProjects);
    }

    /** Tira o projeto do cache e da tela (delete confirmado). */
    void removeLocal(Models.ProjectInfo project) {
        if (cachedProjects != null) {
            String path = project.dir.getAbsolutePath();
            for (int i = cachedProjects.size() - 1; i >= 0; i--) {
                if (path.equals(cachedProjects.get(i).dir
                        .getAbsolutePath())) {
                    cachedProjects.remove(i);
                }
            }
            renderProjects(cachedProjects);
        }
    }

    /**
     * Assinatura do desenho: busca, preferência de arquivados
     * e, por projeto, caminho, nome, pacote, fixado,
     * arquivado e mtime do config (e do ícone, pra edição de
     * ícone redesenhar o card). Igual = nada visual mudou.
     */
    String signature(List<Models.ProjectInfo> projects) {
        StringBuilder out = new StringBuilder();
        out.append(query.trim().toLowerCase(Locale.US)).append('\n');
        out.append(Prefs.showArchivedInList(activity)).append('\n');
        out.append(ProjectManager.hasAllFilesAccess()).append('\n');
        List<Models.ProjectInfo> sorted =
                new ArrayList<Models.ProjectInfo>(projects);
        Collections.sort(sorted, new Comparator<Models.ProjectInfo>() {
            @Override public int compare(Models.ProjectInfo a,
                                         Models.ProjectInfo b) {
                return a.dir.getAbsolutePath().compareTo(
                        b.dir.getAbsolutePath());
            }
        });
        for (Models.ProjectInfo project : sorted) {
            out.append(project.dir.getAbsolutePath()).append('|')
                    .append(project.config.name).append('|')
                    .append(project.config.packageName).append('|')
                    .append(project.config.pinned).append('|')
                    .append(project.config.archived).append('|')
                    .append(new File(project.dir, "config.json")
                            .lastModified()).append('|')
                    .append(ProjectIcon.configFile(project.buildRoot())
                            .lastModified()).append('|')
                    .append(ProjectIcon.imageFile(project.buildRoot())
                            .lastModified()).append('|')
                    .append(AppIcon.resolve(project.buildRoot(),
                            project.appDir()).stamp)
                    .append('\n');
        }
        return out.toString();
    }

    /** Fonte da renderização: parcial durante a carga. */
    List<Models.ProjectInfo> currentSource() {
        if (loading) return partialProjects;
        return cachedProjects != null
                ? cachedProjects
                : new ArrayList<Models.ProjectInfo>();
    }

    /** Projeto chegou do disco (thread de fundo): entra no lote. */
    void queueBatch(final int generation,
                    Models.ProjectInfo project) {
        if (project == null) return;
        synchronized (pendingBatch) {
            if (generation != loadGeneration || !loading) return;
            pendingBatch.add(project);
            if (batchScheduled) return;
            batchScheduled = true;
        }
        long wait = 200 - (System.currentTimeMillis() - lastBatchAt);
        listBox.postDelayed(new Runnable() {
            @Override public void run() {
                flushBatch(generation);
            }
        }, Math.max(0, wait));
    }

    /**
     * Insere o lote na lista já ordenado, criando só os cards
     * novos — os que já estão na tela não são reconstruídos.
     * Layout do listBox: [card de carregamento, respiro] na
     * primeira carga, (card, respiro) por projeto principal,
     * [divisor+rótulo Arquivados, respiro] se houver
     * arquivado visível e (card, respiro) por arquivado.
     */
    void flushBatch(int generation) {
        List<Models.ProjectInfo> batch;
        synchronized (pendingBatch) {
            batchScheduled = false;
            if (generation != loadGeneration || !loading) {
                pendingBatch.clear();
                return;
            }
            batch = new ArrayList<Models.ProjectInfo>(pendingBatch);
            pendingBatch.clear();
        }
        lastBatchAt = System.currentTimeMillis();
        for (Models.ProjectInfo project : batch) {
            String path = project.dir.getAbsolutePath();
            if (!partialPaths.add(path)) continue;
            partialProjects.add(project);
            if (!matchesFilter(project)) continue;
            if (project.config.archived) {
                if (!Prefs.showArchivedInList(activity)) continue;
                insertArchivedCard(project);
            } else {
                int pos = Collections.binarySearch(
                        shownFiltered, project, ORDER);
                if (pos < 0) pos = -pos - 1;
                shownFiltered.add(pos, project);
                int index = 2 + pos * 2;
                listBox.addView(cardFactory.projectCard(project),
                        index, UiLayout.matchWrap());
                listBox.addView(UiLayout.spacer(activity, 8), index + 1);
            }
        }
    }

    /** Insere card arquivado na seção do fim, criando o divisor. */
    void insertArchivedCard(Models.ProjectInfo project) {
        int base = (loading ? 2 : 0) + shownFiltered.size() * 2;
        if (!archivedHeaderShown) {
            listBox.addView(archivedHeader(), base,
                    UiLayout.matchWrap());
            listBox.addView(UiLayout.spacer(activity, 8), base + 1);
            archivedHeaderShown = true;
        }
        int pos = Collections.binarySearch(
                shownArchived, project, ORDER);
        if (pos < 0) pos = -pos - 1;
        shownArchived.add(pos, project);
        int index = base + 2 + pos * 2;
        listBox.addView(cardFactory.projectCard(project),
                index, UiLayout.matchWrap());
        listBox.addView(UiLayout.spacer(activity, 8), index + 1);
    }

    /** Divisor + rótulo da seção de arquivados (uma view só). */
    LinearLayout archivedHeader() {
        LinearLayout header = UiLayout.column(activity);
        header.addView(UiLayout.divider(activity),
                UiLayout.matchWrap());
        header.addView(UiLayout.spacer(activity, 10));
        header.addView(UiText.sectionLabel(activity,
                I18n.t("s_proj_archived")));
        return header;
    }

    boolean matchesFilter(Models.ProjectInfo project) {
        // Lista única: projeto biblioteca antigo (kind jar/aar)
        // continua aparecendo e abrindo; só a criação nova de
        // biblioteca saiu.
        String q = query.trim().toLowerCase(Locale.US);
        return q.isEmpty()
                || project.config.name.toLowerCase(Locale.US).contains(q)
                || project.config.packageName.toLowerCase(Locale.US)
                        .contains(q)
                || project.config.typeLabel().toLowerCase(Locale.US)
                        .contains(q);
    }

    /** Card de carregamento reutilizado no topo da lista. */
    LinearLayout loadingCardView() {
        if (loadingCard == null) {
            loadingCard = UiRows.card(activity);
            UiLayout.padding(activity, loadingCard, 14, 12, 14, 12);
            loadingCard.addView(UiText.muted(activity,
                    I18n.t("s_projects_loading")));
            loadingCard.addView(UiLayout.spacer(activity, 8));
            loadingProgress = new OpusProgress(activity);
            loadingCard.addView(loadingProgress, UiLayout.matchWrap());
        }
        // Sair da tela zera o indeterminado: religa ao mostrar.
        loadingProgress.setPercent(-1);
        return loadingCard;
    }

    void renderProjects(List<Models.ProjectInfo> projects) {
        if (listBox == null) return;
        // Nada visual mudou: os cards que estão na tela ficam.
        if (!loading && listBox.getChildCount() > 0
                && signature(projects).equals(renderedSignature)) {
            return;
        }
        listBox.removeAllViews();
        shownFiltered.clear();
        shownArchived.clear();
        archivedHeaderShown = false;
        if (loading) {
            listBox.addView(loadingCardView(), UiLayout.matchWrap());
            listBox.addView(UiLayout.spacer(activity, 8));
        }
        boolean showArchived = Prefs.showArchivedInList(activity);
        for (Models.ProjectInfo project : projects) {
            if (!matchesFilter(project)) continue;
            if (project.config.archived) {
                if (showArchived) shownArchived.add(project);
            } else {
                shownFiltered.add(project);
            }
        }
        Collections.sort(shownFiltered, ORDER);
        Collections.sort(shownArchived, ORDER);
        if (shownFiltered.isEmpty() && shownArchived.isEmpty()) {
            if (loading) {
                renderedSignature = null;
                return;
            }
            boolean allArchived = !projects.isEmpty()
                    && query.trim().isEmpty();
            LinearLayout empty = UiRows.card(activity);
            empty.addView(UiText.heading(activity,
                    projects.isEmpty() || allArchived
                            ? I18n.t("s454")
                            : I18n.t("s_ui_nothing_found")));
            empty.addView(UiLayout.spacer(activity, 6));
            empty.addView(UiText.muted(activity, projects.isEmpty()
                    ? I18n.t("s455")
                    + I18n.t("s456")
                    + I18n.t("s457")
                    : allArchived
                            ? I18n.t("s_proj_all_archived")
                            : I18n.t("s458")));
            listBox.addView(empty, UiLayout.matchWrap());
            listBox.addView(UiLayout.spacer(activity, 8));
        } else {
            for (Models.ProjectInfo project : shownFiltered) {
                listBox.addView(cardFactory.projectCard(project),
                        UiLayout.matchWrap());
                listBox.addView(UiLayout.spacer(activity, 8));
            }
            if (!shownArchived.isEmpty()) {
                listBox.addView(archivedHeader(),
                        UiLayout.matchWrap());
                listBox.addView(UiLayout.spacer(activity, 8));
                archivedHeaderShown = true;
                for (Models.ProjectInfo project : shownArchived) {
                    listBox.addView(cardFactory.projectCard(project),
                            UiLayout.matchWrap());
                    listBox.addView(UiLayout.spacer(activity, 8));
                }
            }
        }
        if (!loading && !ProjectManager.hasAllFilesAccess()) {
            LinearLayout hint = UiRows.card(activity);
            hint.addView(UiText.muted(activity,
                    I18n.t("s459")
                            + I18n.t("s460")));
            listBox.addView(hint, UiLayout.matchWrap());
        }
        renderedSignature = loading ? null : signature(projects);
    }
}
