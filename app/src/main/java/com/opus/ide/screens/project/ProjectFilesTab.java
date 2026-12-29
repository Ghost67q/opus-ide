package com.opus.ide.screens.project;

import android.graphics.Bitmap;
import android.view.View;
import android.widget.LinearLayout;

import com.opus.engine.FileContent;
import com.opus.engine.Files;
import com.opus.engine.ZipBrowse;
import com.opus.ide.core.MainActivity;
import com.opus.ide.screens.project.explorer.FileExplorer;
import com.opus.ui.core.I18n;
import com.opus.ui.core.UiLayout;
import com.opus.ui.core.UiStyle;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * Aba de arquivos do projeto: o Explorer hierárquico.
 *
 * A árvore, os menus, as operações e o carregamento
 * preguiçoso (nível sob demanda + índice de pesquisa no
 * fundo) vivem no pacote explorer; aqui fica só a ligação
 * com a IDE: abrir arquivo pelo conteúdo (texto no editor
 * existente, imagem/SVG/zip no visualizador interno, APK
 * instalando) e manter editor e Explorer sincronizados.
 */
public abstract class ProjectFilesTab extends ProjectScreenBase {

    private FileExplorer explorer;
    /** Visualizador em tela cheia aberto, se houver. */
    private ZipViewer zipViewer;
    private boolean imageViewerOpen;
    private int openGeneration;

    public ProjectFilesTab(MainActivity activity) { super(activity); }

    public void renderFiles() {
        explorer = new FileExplorer(activity, project,
                new FileExplorer.Listener() {
                    @Override public void openFile(File file) {
                        openInIde(file);
                    }

                    @Override public File activeFile() {
                        return activity.activeEditorFile();
                    }

                    @Override public boolean activeDirty() {
                        return activity.editorDirty();
                    }

                    @Override public void refreshTree(boolean force) {
                        refreshFiles(force);
                    }

                    @Override public void onFileMoved(File from, File to) {
                        activity.notifyFileMoved(from, to);
                    }

                    @Override public void onFileDeleted(File file) {
                        activity.notifyFileDeleted(file);
                    }
                });
        fileListView = explorer.listView();
        fileAdapter = explorer.adapter();
        filesBox.addView(explorer.root(),
                new android.widget.LinearLayout.LayoutParams(
                        android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
                        android.widget.LinearLayout.LayoutParams.MATCH_PARENT));
        explorer.start();
    }

    /**
     * Delega ao Explorer: sem força, índice fresco (<60s)
     * só repinta; senão relê raiz/pastas expandidas e refaz
     * o índice no fundo, com a tela viva o tempo todo.
     */
    public void refreshFiles() {
        refreshFiles(false);
    }

    public void refreshFiles(boolean force) {
        if (project == null || explorer == null) return;
        explorer.reload(force);
    }

    /**
     * Voltar: visualizador aberto consome primeiro (zip
     * sobe nível e na raiz sai; imagem fecha). Preview
     * visivel oferece o back ao guest primeiro (pilha
     * interna dele; na raiz para o preview sem fechar a
     * IDE). Sem preview, fecha a pesquisa do Explorer
     * antes de sair.
     */
    public boolean handleBack() {
        if (zipViewer != null) return zipViewer.handleBack();
        if (imageViewerOpen) {
            closeViewer();
            return true;
        }
        // Preview embutido vive na aba Build (TAB_EXEC e
        // convertido pra ela): back com decor anexado vai
        // pro guest, nao sai pra lista de projetos com a
        // sessao viva e invisivel.
        boolean previewVisible = sandboxRunner.isRunning()
                && (previewFullscreen != null
                        || (previewDecor != null
                                && previewDecor.getParent() != null
                                && !previewMinimized));
        if (previewVisible) {
            return sandboxRunner.handleBackPressed();
        }
        // Logger/Console/Plugins (menu de tres pontinhos):
        // voltar retorna pra aba principal anterior.
        if (backToPrimaryTab()) return true;
        return tab == TAB_FILES && explorer != null
                && explorer.handleBack();
    }

    /**
     * Abrir pelo Explorer, pelo conteúdo e não só pelo
     * nome: texto (qualquer extensão ou sem extensão) vai
     * para o editor existente, APK instala, imagem/SVG e
     * zip abrem dentro da IDE e binário avisa. A leitura
     * do começo roda fora da UI thread.
     */
    private void openInIde(final File file) {
        if (file == null || !file.isFile()) return;
        String name = file.getName().toLowerCase(Locale.US);
        if (name.endsWith(".apk")) {
            activity.installActions.openApk(file);
            return;
        }
        final int generation = ++openGeneration;
        activity.runAsync(new Runnable() {
            @Override public void run() {
                final FileContent.Kind kind = FileContent.kindOf(file);
                activity.postUi(new Runnable() {
                    @Override public void run() {
                        if (generation != openGeneration) return;
                        openByKind(file, kind);
                    }
                });
            }
        });
    }

    private void openByKind(File file, FileContent.Kind kind) {
        switch (kind) {
            case TEXT:
                if (file.length() > FileContent.MAX_TEXT_BYTES) {
                    activity.notice(I18n.t("s_viewer_too_large")
                            + Files.humanSize(
                                    FileContent.MAX_TEXT_BYTES));
                    return;
                }
                activity.showEditor(project, file);
                return;
            case IMAGE:
                openImage(file);
                return;
            case SVG:
                openSvg(file);
                return;
            case ZIP:
                openZip(file);
                return;
            default:
                activity.notice(I18n.t("s_viewer_binary")
                        + file.getName());
        }
    }

    private void openImage(final File file) {
        if (file.length() > FileContent.MAX_IMAGE_BYTES) {
            activity.notice(I18n.t("s_viewer_too_large")
                    + Files.humanSize(FileContent.MAX_IMAGE_BYTES));
            return;
        }
        final int generation = ++openGeneration;
        activity.runAsync(new Runnable() {
            @Override public void run() {
                final Bitmap bitmap = FileViewer.decodeSampled(file);
                activity.postUi(new Runnable() {
                    @Override public void run() {
                        if (generation != openGeneration) return;
                        if (bitmap == null) {
                            activity.notice(I18n.t(
                                    "s_viewer_image_invalid"));
                            return;
                        }
                        showImageViewer(file, FileViewer.imageBody(
                                activity, bitmap));
                    }
                });
            }
        });
    }

    private void openSvg(final File file) {
        if (file.length() > FileContent.MAX_SVG_BYTES) {
            activity.notice(I18n.t("s_viewer_too_large")
                    + Files.humanSize(FileContent.MAX_SVG_BYTES));
            return;
        }
        final int generation = ++openGeneration;
        activity.runAsync(new Runnable() {
            @Override public void run() {
                String svg = null;
                try {
                    svg = new String(Files.readBytes(file),
                            StandardCharsets.UTF_8);
                } catch (Exception ignored) {}
                final String text = svg;
                activity.postUi(new Runnable() {
                    @Override public void run() {
                        if (generation != openGeneration) return;
                        if (text == null
                                || !FileViewer.isCompleteSvg(text)) {
                            activity.notice(I18n.t(
                                    "s_viewer_image_invalid"));
                            return;
                        }
                        showImageViewer(file, FileViewer.svgBody(
                                activity, text));
                    }
                });
            }
        });
    }

    /** Imagem/SVG em tela cheia; voltar fecha pro Explorer. */
    private void showImageViewer(File file, View body) {
        LinearLayout root = FileViewer.root(activity);
        root.addView(FileViewer.header(activity, file.getName(),
                Files.humanSize(file.length()),
                new Runnable() {
                    @Override public void run() { closeViewer(); }
                }, null), UiLayout.matchWrap());
        root.addView(body, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        UiStyle.applyTheme(root);
        imageViewerOpen = true;
        activity.showContentOverlay(root, new Runnable() {
            @Override public void run() {
                imageViewerOpen = false;
                openGeneration++;
            }
        });
    }

    private void openZip(final File file) {
        final int generation = ++openGeneration;
        activity.runAsync(new Runnable() {
            @Override public void run() {
                ZipBrowse browse = null;
                try {
                    browse = ZipBrowse.open(file);
                } catch (Exception ignored) {}
                final ZipBrowse opened = browse;
                activity.postUi(new Runnable() {
                    @Override public void run() {
                        if (generation != openGeneration) {
                            if (opened != null) opened.close();
                            return;
                        }
                        if (opened == null) {
                            activity.notice(I18n.t(
                                    "s_viewer_zip_invalid"));
                            return;
                        }
                        zipViewer = new ZipViewer(activity, opened,
                                file.getName(), new Runnable() {
                                    @Override public void run() {
                                        zipViewer = null;
                                        activity.hideContentOverlay();
                                    }
                                });
                        activity.showContentOverlay(zipViewer.root(),
                                new Runnable() {
                                    @Override public void run() {
                                        // Troca de tela tirou o
                                        // overlay: fecha o zip sem
                                        // mexer no Explorer.
                                        ZipViewer viewer = zipViewer;
                                        zipViewer = null;
                                        openGeneration++;
                                        if (viewer != null) {
                                            viewer.close();
                                        }
                                    }
                                });
                    }
                });
            }
        });
    }

    private void closeViewer() {
        openGeneration++;
        imageViewerOpen = false;
        activity.hideContentOverlay();
    }
}
