package com.opus.ide.screens.project.explorer;

import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;

import com.opus.engine.Files;
import com.opus.engine.Installer;
import com.opus.engine.Prefs;
import com.opus.engine.ProjectManager;
import com.opus.engine.Templates;
import com.opus.ide.components.Widgets;
import com.opus.ui.components.Dialogs;
import com.opus.ui.core.I18n;
import com.opus.ui.core.UiButtons;
import com.opus.ui.core.UiLayout;
import com.opus.ui.core.UiRows;
import com.opus.ui.core.UiText;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Menus contextuais e operações do Explorer.
 *
 * Segurar um arquivo ou pasta abre o menu dele; criar,
 * renomear, duplicar, copiar/recortar/colar, compartilhar,
 * copiar caminho, revelar e excluir rodam fora da thread da
 * tela, com confirmação onde há risco (sobrescrever, excluir)
 * e a árvore atualiza sozinha no fim, revelando o resultado.
 */
public final class FileExplorerActions {

    private final FileExplorer explorer;

    public FileExplorerActions(FileExplorer explorer) {
        this.explorer = explorer;
    }

    private interface Op {
        void run() throws Exception;
    }

    // ---------- menus ----------

    public void showMenu(final FileNode node) {
        List<String> icons = new ArrayList<String>();
        List<String> labels = new ArrayList<String>();
        List<Runnable> actions = new ArrayList<Runnable>();
        if (node.directory) {
            if (!node.isRoot()) {
                add(icons, labels, actions, "folder-open",
                        I18n.t("s_explorer_expand_collapse"),
                        new Runnable() {
                            @Override public void run() {
                                explorer.reveal(node.relativePath, false);
                            }
                        });
            }
            add(icons, labels, actions, "file-plus", I18n.t("s302"),
                    new Runnable() {
                        @Override public void run() {
                            createDialog(node.relativePath, false);
                        }
                    });
            add(icons, labels, actions, "folder-plus", I18n.t("s303"),
                    new Runnable() {
                        @Override public void run() {
                            createDialog(node.relativePath, true);
                        }
                    });
            if (FileClipboard.has(explorer.projectRootPath())) {
                add(icons, labels, actions, "clipboard-paste",
                        I18n.t("s_explorer_paste"), new Runnable() {
                            @Override public void run() {
                                pasteInto(node);
                            }
                        });
            }
        } else {
            add(icons, labels, actions, "file-text",
                    I18n.t("s_explorer_open"), new Runnable() {
                        @Override public void run() {
                            explorer.listener().openFile(node.file);
                        }
                    });
        }
        if (!node.isRoot()) {
            add(icons, labels, actions, "copy",
                    I18n.t("s_explorer_copy"), new Runnable() {
                        @Override public void run() {
                            FileClipboard.set(node.file, false,
                                    explorer.projectRootPath());
                            explorer.activity.notice(
                                    I18n.t("s_explorer_copied")
                                            + node.name);
                            explorer.render();
                        }
                    });
            add(icons, labels, actions, "scissors",
                    I18n.t("s_explorer_cut"), new Runnable() {
                        @Override public void run() {
                            FileClipboard.set(node.file, true,
                                    explorer.projectRootPath());
                            explorer.activity.notice(
                                    I18n.t("s_explorer_cut_ready")
                                            + node.name);
                            explorer.render();
                        }
                    });
        }
        if (!node.directory) {
            add(icons, labels, actions, "copy-plus",
                    I18n.t("s_explorer_duplicate"), new Runnable() {
                        @Override public void run() {
                            duplicate(node);
                        }
                    });
            add(icons, labels, actions, "share-2",
                    I18n.t("s_explorer_share"), new Runnable() {
                        @Override public void run() {
                            share(node);
                        }
                    });
        }
        if (!node.isRoot()) {
            add(icons, labels, actions, "pencil",
                    I18n.t("s_explorer_rename"), new Runnable() {
                        @Override public void run() {
                            renameDialog(node);
                        }
                    });
        }
        add(icons, labels, actions, "link",
                I18n.t("s_explorer_copy_path"), new Runnable() {
                    @Override public void run() {
                        UiRows.copy(explorer.activity, node.name,
                                node.file.getAbsolutePath());
                    }
                });
        add(icons, labels, actions, "crosshair",
                I18n.t("s_explorer_reveal"), new Runnable() {
                    @Override public void run() {
                        explorer.reveal(node.relativePath, true);
                    }
                });
        if (node.directory) {
            add(icons, labels, actions, "refresh-cw",
                    I18n.t("s_explorer_refresh"), new Runnable() {
                        @Override public void run() {
                            explorer.reload(true);
                        }
                    });
        }
        if (!node.isRoot()) {
            add(icons, labels, actions, "trash-2", I18n.t("s317"),
                    new Runnable() {
                        @Override public void run() {
                            deleteConfirm(node);
                        }
                    });
        }
        Dialogs.menu(explorer.activity,
                node.isRoot() ? explorer.project.config.name : node.name,
                icons.toArray(new String[0]),
                labels.toArray(new String[0]),
                actions.toArray(new Runnable[0]));
    }

    private void add(List<String> icons, List<String> labels,
                     List<Runnable> actions, String icon, String label,
                     Runnable action) {
        icons.add(icon);
        labels.add(label);
        actions.add(action);
    }

    // ---------- criar ----------

    public void createDialog(final String dirRel, final boolean folder) {
        final EditText path = Widgets.input(explorer.activity,
                folder ? I18n.t("s323") : "NovoArquivo.java", "");
        LinearLayout form = UiLayout.column(explorer.activity);
        form.addView(Widgets.labeled(explorer.activity,
                folder ? I18n.t("s303") : I18n.t("s302"), path),
                UiLayout.matchWrap());
        form.addView(UiLayout.spacer(explorer.activity, 8));
        form.addView(UiText.caption(explorer.activity,
                I18n.t("s326")
                        + (dirRel.isEmpty() ? I18n.t("s301") : dirRel)
                        + I18n.t("s327")));
        form.addView(UiLayout.spacer(explorer.activity, 14));
        Button create = UiButtons.primary(explorer.activity,
                I18n.t("s328"), null);
        form.addView(create, UiLayout.matchWrap());
        final AlertDialog dialog = Dialogs.custom(explorer.activity,
                folder ? I18n.t("s303") : I18n.t("s302"),
                form, null, null);
        create.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                dialog.dismiss();
                createEntry(dirRel, path.getText().toString().trim(),
                        folder, false);
            }
        });
        if (!folder) {
            Widgets.addSpaced(explorer.activity, form,
                    UiButtons.ghost(explorer.activity,
                            I18n.t("s_explorer_create_open"),
                            new View.OnClickListener() {
                                @Override public void onClick(View v) {
                                    dialog.dismiss();
                                    createEntry(dirRel,
                                            path.getText().toString().trim(),
                                            false, true);
                                }
                            }), 10);
        }
    }

    private void createEntry(final String dirRel, final String name,
                             final boolean folder, final boolean openAfter) {
        if (!FileOperations.isValidRelativePath(name)) {
            explorer.activity.notice(I18n.t("s321"));
            return;
        }
        final String rel = dirRel.isEmpty() ? name : dirRel + "/" + name;
        runOp(new Op() {
            @Override public void run() throws Exception {
                File target = ProjectManager.resolveInside(
                        explorer.project.dir, rel);
                if (target.exists()) {
                    throw new Exception(I18n.t("s329") + rel);
                }
                if (folder) {
                    if (!target.mkdirs()) {
                        throw new Exception(I18n.t("s330"));
                    }
                } else {
                    // Platform/egl_context.h: cria as pastas
                    // do caminho e o arquivo no fim.
                    if (target.getParentFile() != null) {
                        target.getParentFile().mkdirs();
                    }
                    Templates.init(explorer.activity);
                    Files.writeText(target, Templates.newFileTemplate(
                            target, explorer.project.config));
                }
            }
        }, folder ? I18n.t("s331") : I18n.t("s332"), rel,
                openAfter ? new Runnable() {
                    @Override public void run() {
                        explorer.listener().openFile(
                                new File(explorer.project.dir, rel));
                    }
                } : null);
    }

    // ---------- renomear / excluir / duplicar ----------

    private void renameDialog(final FileNode node) {
        Dialogs.input(explorer.activity, I18n.t("s_explorer_rename"),
                I18n.t("s318"), node.name,
                new Dialogs.TextCallback() {
                    @Override public void onText(String value) {
                        rename(node, value);
                    }
                });
    }

    private void rename(final FileNode node, final String newName) {
        if (!FileOperations.isValidName(newName)) {
            explorer.activity.notice(I18n.t("s321"));
            return;
        }
        if (newName.trim().equals(node.name)) return;
        final File target = new File(node.file.getParentFile(),
                newName.trim());
        final String newRel = FileNode.parentPath(node.relativePath)
                .isEmpty() ? newName.trim()
                : FileNode.parentPath(node.relativePath)
                        + "/" + newName.trim();
        runOp(new Op() {
            @Override public void run() throws Exception {
                if (target.exists()) {
                    throw new Exception(I18n.t("s329") + newName.trim());
                }
                FileOperations.move(node.file, target);
            }
        }, I18n.t("s_explorer_renamed"), newRel, new Runnable() {
            @Override public void run() {
                explorer.remapPaths(node.relativePath, newRel);
                explorer.listener().onFileMoved(node.file, target);
            }
        });
    }

    private void deleteConfirm(final FileNode node) {
        Runnable delete = new Runnable() {
            @Override public void run() {
                runOp(new Op() {
                    @Override public void run() throws Exception {
                        FileOperations.delete(node.file);
                    }
                }, I18n.t("s319"),
                        FileNode.parentPath(node.relativePath),
                        new Runnable() {
                            @Override public void run() {
                                explorer.listener()
                                        .onFileDeleted(node.file);
                            }
                        });
            }
        };
        if (Prefs.confirmDelete(explorer.activity)) {
            Dialogs.confirm(explorer.activity, I18n.t("s317"),
                    I18n.t("s320") + node.name + "?",
                    I18n.t("s317"), delete);
        } else {
            delete.run();
        }
    }

    private void duplicate(final FileNode node) {
        final File target = FileOperations.uniqueTarget(
                node.file.getParentFile(), node.name,
                I18n.t("s_explorer_copy_word"));
        final String newRel = ProjectManager.relativePath(
                explorer.project.dir, target);
        runOp(new Op() {
            @Override public void run() throws Exception {
                FileOperations.copyRecursive(node.file, target);
            }
        }, I18n.t("s_explorer_duplicated"), newRel, null);
    }

    // ---------- colar ----------

    public void pasteInto(final FileNode dir) {
        if (!FileClipboard.has(explorer.projectRootPath())) return;
        final File source = FileClipboard.source();
        final boolean cut = FileClipboard.isCut();
        if (FileOperations.isInsideOrSame(source, dir.file)
                && source.isDirectory()) {
            explorer.activity.notice(
                    I18n.t("s_explorer_invalid_move"));
            return;
        }
        File target = new File(dir.file, source.getName());
        if (cut && target.getAbsolutePath()
                .equals(source.getAbsolutePath())) {
            explorer.activity.notice(I18n.t("s_explorer_already_here"));
            FileClipboard.clear();
            explorer.render();
            return;
        }
        if (target.exists()) {
            Dialogs.menu(explorer.activity,
                    I18n.t("s329") + source.getName(),
                    new String[]{"replace", "copy-plus", "x"},
                    new String[]{I18n.t("s_explorer_overwrite"),
                            I18n.t("s_explorer_keep_both"),
                            I18n.t("s_explorer_cancel")},
                    new Runnable[]{
                            new Runnable() {
                                @Override public void run() {
                                    doPaste(dir, source, cut,
                                            new File(dir.file,
                                                    source.getName()),
                                            true);
                                }
                            },
                            new Runnable() {
                                @Override public void run() {
                                    doPaste(dir, source, cut,
                                            FileOperations.uniqueTarget(
                                                    dir.file,
                                                    source.getName(),
                                                    I18n.t("s_explorer_copy_word")),
                                            false);
                                }
                            },
                            new Runnable() {
                                @Override public void run() {}
                            }});
            return;
        }
        doPaste(dir, source, cut, target, false);
    }

    private void doPaste(final FileNode dir, final File source,
                         final boolean cut, final File target,
                         final boolean overwrite) {
        final String sourceRel = ProjectManager.relativePath(
                explorer.project.dir, source);
        final String targetRel = ProjectManager.relativePath(
                explorer.project.dir, target);
        runOp(new Op() {
            @Override public void run() throws Exception {
                if (overwrite && target.exists()) {
                    FileOperations.delete(target);
                }
                if (cut) {
                    FileOperations.move(source, target);
                } else {
                    FileOperations.copyRecursive(source, target);
                }
            }
        }, I18n.t(cut ? "s_explorer_moved" : "s_explorer_pasted"),
                targetRel, new Runnable() {
                    @Override public void run() {
                        if (cut) {
                            FileClipboard.clear();
                            explorer.remapPaths(sourceRel, targetRel);
                            explorer.listener()
                                    .onFileMoved(source, target);
                        }
                    }
                });
    }

    // ---------- compartilhar ----------

    private void share(FileNode node) {
        try {
            Uri uri = Installer.apkUri(explorer.activity, node.file);
            Intent intent = new Intent(Intent.ACTION_SEND);
            intent.setType(mimeOf(node.name));
            intent.putExtra(Intent.EXTRA_STREAM, uri);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            Intent chooser = Intent.createChooser(intent,
                    I18n.t("s_explorer_share"));
            explorer.activity.startActivity(chooser);
        } catch (Throwable e) {
            explorer.activity.notice(I18n.t("s_explorer_share_failed"));
        }
    }

    public static String mimeOf(String name) {
        String lower = name.toLowerCase(java.util.Locale.US);
        if (lower.endsWith(".apk")) {
            return "application/vnd.android.package-archive";
        }
        if (lower.endsWith(".png")) return "image/png";
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) {
            return "image/jpeg";
        }
        if (lower.endsWith(".gif")) return "image/gif";
        if (lower.endsWith(".webp")) return "image/webp";
        if (lower.endsWith(".svg")) return "image/svg+xml";
        if (lower.endsWith(".pdf")) return "application/pdf";
        if (lower.endsWith(".json")) return "application/json";
        if (lower.endsWith(".zip")) return "application/zip";
        if (lower.endsWith(".jar")) return "application/java-archive";
        return "text/plain";
    }

    // ---------- execução ----------

    /**
     * Roda a operação fora da tela; no fim avisa, atualiza a
     * árvore e revela o resultado. Erro vira aviso direto.
     */
    private void runOp(final Op op, final String doneMessage,
                       final String revealRel, final Runnable after) {
        explorer.activity.runAsync(new Runnable() {
            @Override public void run() {
                try {
                    op.run();
                    explorer.activity.postUi(new Runnable() {
                        @Override public void run() {
                            if (after != null) after.run();
                            explorer.activity.notice(doneMessage);
                            explorer.afterOperation(revealRel);
                        }
                    });
                } catch (final Exception e) {
                    explorer.activity.postUi(new Runnable() {
                        @Override public void run() {
                            explorer.activity.notice(e.getMessage() == null
                                    ? I18n.t("s_explorer_op_failed")
                                    : e.getMessage());
                            explorer.reload(true);
                        }
                    });
                }
            }
        });
    }
}
