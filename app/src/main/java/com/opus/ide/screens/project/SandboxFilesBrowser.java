package com.opus.ide.screens.project;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.opus.engine.FileContent;
import com.opus.engine.Files;
import com.opus.engine.sandbox.SandboxStorage;
import com.opus.ide.core.MainActivity;
import com.opus.ide.screens.project.explorer.FileIconResolver;
import com.opus.ui.components.Dialogs;
import com.opus.ui.core.I18n;
import com.opus.ui.core.UiButtons;
import com.opus.ui.core.UiLayout;
import com.opus.ui.core.UiRows;
import com.opus.ui.core.UiStyle;
import com.opus.ui.core.UiText;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Navegador dos arquivos criados pelo app no ambiente
 * virtual: só as áreas do guest (files/, cache/, external/,
 * onde mora o opus-debug/). Pacote extraído, odex e cópias
 * nativas são internos da IDE e não aparecem. Tocar em texto
 * abre no editor real da IDE salvando de volta no sandbox;
 * fechar o navegador não apaga nada — apagar segue o botão
 * "Apagar sandbox" do ambiente.
 */
public final class SandboxFilesBrowser {

    /** Teto para abrir/editar texto do sandbox no editor. */
    private static final long MAX_TEXT_BYTES = 4L * 1024 * 1024;
    /** Teto para decodificar prévia de imagem. */
    private static final long MAX_IMAGE_BYTES = 12L * 1024 * 1024;
    private static final long POLL_MS = 1500;

    private final com.opus.engine.Models.ProjectInfo project;
    private final MainActivity activity;
    private final SandboxStorage storage;
    private final File[] areas;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private AlertDialog dialog;
    private LinearLayout listBox;
    private ScrollView scroll;
    private TextView pathView;
    private View backButton;
    /** Pasta atual; null = raiz virtual com as três áreas. */
    private File current;
    private String lastSignature = "";

    private final Runnable poll = new Runnable() {
        @Override public void run() {
            if (dialog == null || !dialog.isShowing()) return;
            String signature = signature();
            if (!signature.equals(lastSignature)) {
                lastSignature = signature;
                renderList(true);
            }
            handler.postDelayed(this, POLL_MS);
        }
    };

    public SandboxFilesBrowser(MainActivity activity,
            com.opus.engine.Models.ProjectInfo project,
            String sandboxKey) {
        this.project = project;
        this.activity = activity;
        this.storage = new SandboxStorage(activity, sandboxKey);
        this.areas = new File[]{storage.filesDir, storage.cacheDir,
                storage.externalDir};
    }

    public void show() {
        storage.ensure();
        current = null;
        LinearLayout root = UiLayout.column(activity);

        root.addView(UiText.caption(activity,
                I18n.t("s_sandbox_files_temp")));
        root.addView(UiLayout.spacer(activity, 10));

        LinearLayout pathRow = UiLayout.row(activity);
        backButton = UiButtons.compactIconButton(activity,
                "arrow-left", I18n.t("s_sandbox_files_back"),
                new View.OnClickListener() {
                    @Override public void onClick(View v) { goUp(); }
                });
        pathRow.addView(backButton, UiLayout.lp(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        pathView = UiText.body(activity, "");
        pathView.setSingleLine(true);
        pathView.setEllipsize(android.text.TextUtils.TruncateAt.START);
        LinearLayout.LayoutParams pathParams = UiLayout.weight(1);
        UiLayout.withMargins(activity, pathParams, 8, 0, 0, 0);
        pathRow.addView(pathView, pathParams);
        root.addView(pathRow, UiLayout.matchWrap());
        root.addView(UiLayout.spacer(activity, 8));

        listBox = UiLayout.column(activity);
        scroll = UiLayout.scroll(activity, listBox);
        root.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        renderList(false);
        lastSignature = signature();
        dialog = Dialogs.customExpanded(activity,
                I18n.t("s428"), root);
        if (dialog != null) {
            dialog.setOnDismissListener(
                    new DialogInterface.OnDismissListener() {
                        @Override public void onDismiss(
                                DialogInterface d) {
                            handler.removeCallbacks(poll);
                        }
                    });
            dialog.setOnKeyListener(
                    new DialogInterface.OnKeyListener() {
                        @Override public boolean onKey(
                                DialogInterface d, int keyCode,
                                android.view.KeyEvent event) {
                            if (keyCode == android.view.KeyEvent
                                            .KEYCODE_BACK
                                    && event.getAction()
                                            == android.view.KeyEvent
                                                    .ACTION_UP
                                    && current != null) {
                                goUp();
                                return true;
                            }
                            return false;
                        }
                    });
            handler.postDelayed(poll, POLL_MS);
        }
    }

    // ---------- navegação ----------

    private void goUp() {
        if (current == null) return;
        File parent = current.getParentFile();
        // Subir da área (files/cache/external) volta à raiz.
        current = isArea(current) ? null
                : (parent != null && insideAreas(parent) ? parent : null);
        lastSignature = signature();
        renderList(false);
    }

    private boolean isArea(File file) {
        for (File area : areas) {
            if (samePath(area, file)) return true;
        }
        return false;
    }

    private boolean samePath(File a, File b) {
        try {
            return a.getCanonicalPath().equals(b.getCanonicalPath());
        } catch (Exception e) {
            return a.getAbsolutePath().equals(b.getAbsolutePath());
        }
    }

    /**
     * Confinamento: só dentro de files/cache/external do
     * sandbox deste projeto. Symlink apontando para fora
     * cai aqui pelo caminho canônico.
     */
    private boolean insideAreas(File file) {
        if (file == null) return false;
        try {
            String path = file.getCanonicalPath();
            for (File area : areas) {
                String root = area.getCanonicalPath();
                if (path.equals(root)
                        || path.startsWith(root + File.separator)) {
                    return true;
                }
            }
        } catch (Exception ignored) {}
        return false;
    }

    private String relativePath(File file) {
        try {
            String path = file.getCanonicalPath();
            String root = storage.root.getCanonicalPath();
            if (path.startsWith(root + File.separator)) {
                return path.substring(root.length() + 1)
                        .replace(File.separatorChar, '/');
            }
        } catch (Exception ignored) {}
        return file.getName();
    }

    private List<File> entries() {
        List<File> out = new ArrayList<File>();
        if (current == null) {
            out.addAll(Arrays.asList(areas));
            return out;
        }
        File[] children = current.listFiles();
        if (children != null) out.addAll(Arrays.asList(children));
        out.sort(new Comparator<File>() {
            @Override public int compare(File a, File b) {
                if (a.isDirectory() != b.isDirectory()) {
                    return a.isDirectory() ? -1 : 1;
                }
                return a.getName().compareToIgnoreCase(b.getName());
            }
        });
        return out;
    }

    /** Assinatura barata da pasta atual para o poll ao vivo. */
    private String signature() {
        StringBuilder sb = new StringBuilder();
        sb.append(current == null ? "" : current.getAbsolutePath());
        for (File entry : entries()) {
            sb.append('|').append(entry.getName())
                    .append(':').append(entry.isDirectory() ? -1
                            : entry.length())
                    .append(':').append(entry.lastModified());
            if (current == null) {
                // Na raiz, o tamanho da área muda com o app.
                sb.append(':').append(sizeOf(entry, new int[]{500}));
            }
        }
        return sb.toString();
    }

    private void renderList(boolean keepScroll) {
        final int scrollY = keepScroll && scroll != null
                ? scroll.getScrollY() : 0;
        pathView.setText(current == null
                ? I18n.t("s_sandbox_files_root")
                : relativePath(current));
        backButton.setVisibility(current == null
                ? View.INVISIBLE : View.VISIBLE);
        listBox.removeAllViews();
        List<File> entries = entries();
        boolean anyContent = false;
        for (File entry : entries) {
            if (current != null || hasContent(entry)) anyContent = true;
            listBox.addView(row(entry), UiLayout.matchWrap());
            listBox.addView(UiLayout.spacer(activity, 6));
        }
        if (current != null && entries.isEmpty()) {
            listBox.addView(UiText.muted(activity,
                    I18n.t("s_sandbox_files_empty_dir")));
        } else if (current == null && !anyContent) {
            listBox.addView(UiText.muted(activity,
                    I18n.t("s_sandbox_files_empty")));
        }
        UiStyle.applyTheme(listBox);
        if (keepScroll && scrollY > 0) {
            scroll.post(new Runnable() {
                @Override public void run() {
                    scroll.scrollTo(0, scrollY);
                }
            });
        }
    }

    private boolean hasContent(File dir) {
        File[] children = dir.listFiles();
        return children != null && children.length > 0;
    }

    private View row(final File entry) {
        boolean dir = entry.isDirectory();
        String icon = dir
                ? FileIconResolver.folderIcon(entry.getName(), false)
                : FileIconResolver.fileIcon(entry.getName());
        String desc;
        if (dir) {
            File[] children = entry.listFiles();
            int count = children == null ? 0 : children.length;
            desc = count + " " + I18n.t(count == 1
                    ? "s_sandbox_files_item" : "s_sandbox_files_items")
                    + " · " + Files.humanSize(
                            sizeOf(entry, new int[]{500}))
                    + " · " + dateText(entry.lastModified());
        } else {
            desc = Files.humanSize(entry.length())
                    + " · " + dateText(entry.lastModified());
        }
        return UiRows.valueRow(activity, icon, entry.getName(), desc,
                null, new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        open(entry);
                    }
                });
    }

    private long sizeOf(File file, int[] budget) {
        if (budget[0]-- <= 0) return 0;
        if (file.isFile()) return file.length();
        long total = 0;
        File[] children = file.listFiles();
        if (children != null) {
            for (File child : children) total += sizeOf(child, budget);
        }
        return total;
    }

    private String dateText(long time) {
        if (time <= 0) return "—";
        return new SimpleDateFormat("dd/MM HH:mm", Locale.US)
                .format(new Date(time));
    }

    // ---------- abrir arquivo ----------

    private void open(final File entry) {
        if (!insideAreas(entry)) {
            activity.notice(I18n.t("s_sandbox_files_outside"));
            return;
        }
        if (entry.isDirectory()) {
            current = entry;
            lastSignature = signature();
            renderList(false);
            return;
        }
        if (!entry.isFile()) return;
        // Checar o conteúdo fora da UI: arquivo pode ser
        // grande e a lista não pode travar no toque.
        // Mesma detecção do explorador (FileContent):
        // imagem pelo magic, texto UTF-8 sem binário.
        activity.runAsync(new Runnable() {
            @Override public void run() {
                final FileContent.Kind kind = FileContent.kindOf(entry);
                final boolean text = kind == FileContent.Kind.TEXT
                        || kind == FileContent.Kind.SVG;
                activity.postUi(new Runnable() {
                    @Override public void run() {
                        if (dialog == null || !dialog.isShowing()) return;
                        if (!entry.isFile()) {
                            lastSignature = signature();
                            renderList(true);
                            return;
                        }
                        if (kind == FileContent.Kind.IMAGE) {
                            showImage(entry);
                            return;
                        }
                        if (text && entry.length() <= MAX_TEXT_BYTES) {
                            dialog.dismiss();
                            // Editor real da IDE: salvar grava de
                            // volta neste arquivo do sandbox e o
                            // app em execução enxerga. Voltar cai
                            // na aba Build, onde o ambiente fica.
                            activity.showEditor(project, entry,
                                    ProjectScreen.TAB_BUILD);
                        } else if (text) {
                            showInfo(entry, I18n.t(
                                    "s_sandbox_files_too_large")
                                    + Files.humanSize(MAX_TEXT_BYTES));
                        } else {
                            showInfo(entry, I18n.t(
                                    "s_sandbox_files_binary"));
                        }
                    }
                });
            }
        });
    }

    private void showInfo(File entry, String reason) {
        LinearLayout content = UiLayout.column(activity);
        content.addView(UiText.muted(activity, reason));
        content.addView(UiLayout.spacer(activity, 10));
        content.addView(UiText.caption(activity,
                relativePath(entry)));
        content.addView(UiText.caption(activity,
                Files.humanSize(entry.length()) + " · "
                        + dateText(entry.lastModified())));
        Dialogs.info(activity, entry.getName(), content,
                I18n.t("s293"));
    }

    private void showImage(final File entry) {
        if (entry.length() > MAX_IMAGE_BYTES) {
            showInfo(entry, I18n.t("s_sandbox_files_too_large")
                    + Files.humanSize(MAX_IMAGE_BYTES));
            return;
        }
        activity.runAsync(new Runnable() {
            @Override public void run() {
                Bitmap bitmap = null;
                try {
                    BitmapFactory.Options bounds =
                            new BitmapFactory.Options();
                    bounds.inJustDecodeBounds = true;
                    BitmapFactory.decodeFile(entry.getAbsolutePath(),
                            bounds);
                    int sample = 1;
                    while (bounds.outWidth / sample > 1024
                            || bounds.outHeight / sample > 1024) {
                        sample *= 2;
                    }
                    BitmapFactory.Options options =
                            new BitmapFactory.Options();
                    options.inSampleSize = sample;
                    bitmap = BitmapFactory.decodeFile(
                            entry.getAbsolutePath(), options);
                } catch (Throwable ignored) {}
                final Bitmap decoded = bitmap;
                activity.postUi(new Runnable() {
                    @Override public void run() {
                        if (decoded == null) {
                            showInfo(entry, I18n.t(
                                    "s_sandbox_files_binary"));
                            return;
                        }
                        LinearLayout content = UiLayout.column(activity);
                        ImageView image = new ImageView(activity);
                        image.setImageBitmap(decoded);
                        image.setAdjustViewBounds(true);
                        image.setScaleType(
                                ImageView.ScaleType.FIT_CENTER);
                        content.addView(image, UiLayout.matchWrap());
                        content.addView(UiLayout.spacer(activity, 10));
                        content.addView(UiText.caption(activity,
                                relativePath(entry) + " · "
                                        + Files.humanSize(entry.length())
                                        + " · " + dateText(
                                                entry.lastModified())));
                        Dialogs.info(activity, entry.getName(), content,
                                I18n.t("s293"));
                    }
                });
            }
        });
    }
}
