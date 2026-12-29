package com.opus.ide.screens.project;

import android.graphics.Bitmap;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.LinearLayout;
import android.widget.ListView;

import com.opus.engine.FileContent;
import com.opus.engine.Files;
import com.opus.engine.ZipBrowse;
import com.opus.ide.core.MainActivity;
import com.opus.ide.screens.project.explorer.FileIconResolver;
import com.opus.ui.core.I18n;
import com.opus.ui.core.UiLayout;
import com.opus.ui.core.UiRows;
import com.opus.ui.core.UiStyle;
import com.opus.ui.core.UiText;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Zip em tela cheia, somente leitura: a estrutura do app
 * some, fica o nome do zip e o caminho interno. Pastas
 * (inclusive implícitas) navegam, voltar sobe e na raiz
 * sai para a lista do projeto como estava. Dentro, texto
 * só lê (copiável), imagem/SVG abrem no visualizador e
 * zip aninhado abre até a profundidade limite. Nada aqui
 * edita, extrai ou apaga.
 */
public final class ZipViewer {

    /** Prévia de texto de entrada. */
    static final long MAX_ENTRY_TEXT_BYTES = 2L * 1024 * 1024;
    /** Zip aninhado lido em memória. */
    static final long MAX_NESTED_BYTES = 32L * 1024 * 1024;
    /** Profundidade de zip dentro de zip. */
    static final int MAX_DEPTH = 3;

    private static final class Level {
        final ZipBrowse browse;
        final String title;
        final int depth;
        final Level parent;
        String prefix = "";
        int firstVisible;
        int topOffset;

        Level(ZipBrowse browse, String title, int depth,
              Level parent) {
            this.browse = browse;
            this.title = title;
            this.depth = depth;
            this.parent = parent;
        }
    }

    private final MainActivity activity;
    private final Runnable onClose;
    private final LinearLayout root;
    private Level level;
    private boolean previewOpen;
    private boolean closed;
    private int generation;

    public ZipViewer(MainActivity activity, ZipBrowse browse,
                     String title, Runnable onClose) {
        this.activity = activity;
        this.onClose = onClose;
        this.root = FileViewer.root(activity);
        this.level = new Level(browse, title, 0, null);
        renderList();
    }

    public View root() { return root; }

    /** Voltar: prévia, pasta, zip pai, ou sai do zip. */
    public boolean handleBack() {
        if (closed) return false;
        generation++;
        if (previewOpen) {
            previewOpen = false;
            renderList();
            return true;
        }
        if (!level.prefix.isEmpty()) {
            level.prefix = parentOf(level.prefix);
            level.firstVisible = 0;
            level.topOffset = 0;
            renderList();
            return true;
        }
        if (level.parent != null) {
            level.browse.close();
            level = level.parent;
            renderList();
            return true;
        }
        close();
        return true;
    }

    /** Fecha tudo e devolve o explorador como estava. */
    public void close() {
        if (closed) return;
        closed = true;
        generation++;
        Level current = level;
        while (current != null) {
            current.browse.close();
            current = current.parent;
        }
        if (onClose != null) onClose.run();
    }

    private void renderList() {
        final Level current = level;
        final List<ZipBrowse.Entry> entries =
                current.browse.children(current.prefix);
        root.removeAllViews();
        String subtitle = (current.prefix.isEmpty()
                ? "" : current.prefix + " · ")
                + I18n.t("s_viewer_readonly");
        root.addView(FileViewer.header(activity, current.title,
                subtitle, new Runnable() {
                    @Override public void run() { handleBack(); }
                }, new Runnable() {
                    @Override public void run() { close(); }
                }), UiLayout.matchWrap());
        if (current.browse.truncated()) {
            root.addView(UiText.caption(activity,
                    I18n.t("s_viewer_zip_truncated")));
            root.addView(UiLayout.spacer(activity, 8));
        }
        if (entries.isEmpty()) {
            root.addView(UiText.muted(activity, I18n.t(
                    current.prefix.isEmpty()
                            ? "s_viewer_zip_empty"
                            : "s_explorer_empty_folder")));
            UiStyle.applyTheme(root);
            return;
        }
        final ListView list = new ListView(activity);
        list.setDivider(null);
        list.setDividerHeight(0);
        list.setCacheColorHint(0);
        list.setVerticalScrollBarEnabled(false);
        list.setOverScrollMode(View.OVER_SCROLL_NEVER);
        list.setAdapter(new BaseAdapter() {
            @Override public int getCount() { return entries.size(); }
            @Override public Object getItem(int i) {
                return entries.get(i);
            }
            @Override public long getItemId(int i) { return i; }
            @Override public View getView(int i, View convert,
                                          ViewGroup parent) {
                final ZipBrowse.Entry entry = entries.get(i);
                String icon = entry.directory
                        ? FileIconResolver.folderIcon(entry.name, false)
                        : FileIconResolver.fileIcon(entry.name);
                String desc = entry.directory ? ""
                        : entry.size >= 0
                                ? Files.humanSize(entry.size) : "";
                LinearLayout row = UiRows.valueRow(activity, icon,
                        entry.name, desc, null,
                        new View.OnClickListener() {
                            @Override public void onClick(View v) {
                                openEntry(current, list, entry);
                            }
                        });
                LinearLayout wrapper = UiLayout.column(activity);
                wrapper.addView(row, UiLayout.matchWrap());
                wrapper.addView(UiLayout.spacer(activity, 6));
                return wrapper;
            }
        });
        root.addView(list, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        if (current.firstVisible > 0) {
            list.post(new Runnable() {
                @Override public void run() {
                    list.setSelectionFromTop(current.firstVisible,
                            current.topOffset);
                }
            });
        }
        UiStyle.applyTheme(root);
    }

    private void openEntry(final Level current, ListView list,
                           final ZipBrowse.Entry entry) {
        if (closed || current != level) return;
        saveScroll(current, list);
        if (entry.directory) {
            current.prefix = entry.path;
            current.firstVisible = 0;
            current.topOffset = 0;
            generation++;
            renderList();
            return;
        }
        final int gen = ++generation;
        activity.runAsync(new Runnable() {
            @Override public void run() {
                openEntryAsync(current, entry, gen);
            }
        });
    }

    private void saveScroll(Level current, ListView list) {
        if (list == null) return;
        current.firstVisible = list.getFirstVisiblePosition();
        View first = list.getChildAt(0);
        current.topOffset = first == null ? 0 : first.getTop();
    }

    /** Lê/classifica fora da UI; só a prévia posta de volta. */
    private void openEntryAsync(final Level current,
                                final ZipBrowse.Entry entry,
                                final int gen) {
        try {
            ZipBrowse.Capped head = current.browse.readCapped(
                    entry.path, FileContent.HEAD_BYTES);
            FileContent.Kind kind = FileContent.kindOfBytes(
                    entry.name, head.bytes, head.bytes.length,
                    entry.size);
            switch (kind) {
                case TEXT: {
                    if (entry.size > MAX_ENTRY_TEXT_BYTES) {
                        notice(gen, tooLarge(MAX_ENTRY_TEXT_BYTES));
                        return;
                    }
                    ZipBrowse.Capped data = current.browse.readCapped(
                            entry.path, MAX_ENTRY_TEXT_BYTES);
                    if (data.truncated) {
                        notice(gen, tooLarge(MAX_ENTRY_TEXT_BYTES));
                        return;
                    }
                    final String text = decodeUtf8(data.bytes);
                    if (text == null) {
                        notice(gen, I18n.t("s_viewer_binary"));
                        return;
                    }
                    postPreview(gen, entry, new Runnable() {
                        @Override public void run() {
                            showPreview(entry,
                                    FileViewer.textBody(activity, text));
                        }
                    });
                    return;
                }
                case SVG: {
                    if (entry.size > FileContent.MAX_SVG_BYTES) {
                        notice(gen, tooLarge(
                                FileContent.MAX_SVG_BYTES));
                        return;
                    }
                    ZipBrowse.Capped data = current.browse.readCapped(
                            entry.path, FileContent.MAX_SVG_BYTES);
                    if (data.truncated) {
                        notice(gen, tooLarge(
                                FileContent.MAX_SVG_BYTES));
                        return;
                    }
                    final String svg = decodeUtf8(data.bytes);
                    if (svg == null || !FileViewer.isCompleteSvg(svg)) {
                        notice(gen, I18n.t("s_viewer_image_invalid"));
                        return;
                    }
                    postPreview(gen, entry, new Runnable() {
                        @Override public void run() {
                            showPreview(entry,
                                    FileViewer.svgBody(activity, svg));
                        }
                    });
                    return;
                }
                case IMAGE: {
                    if (entry.size > FileContent.MAX_IMAGE_BYTES) {
                        notice(gen, tooLarge(
                                FileContent.MAX_IMAGE_BYTES));
                        return;
                    }
                    ZipBrowse.Capped data = current.browse.readCapped(
                            entry.path, FileContent.MAX_IMAGE_BYTES);
                    if (data.truncated) {
                        notice(gen, tooLarge(
                                FileContent.MAX_IMAGE_BYTES));
                        return;
                    }
                    final Bitmap bitmap =
                            FileViewer.decodeSampled(data.bytes);
                    if (bitmap == null) {
                        notice(gen, I18n.t("s_viewer_image_invalid"));
                        return;
                    }
                    postPreview(gen, entry, new Runnable() {
                        @Override public void run() {
                            showPreview(entry, FileViewer.imageBody(
                                    activity, bitmap));
                        }
                    });
                    return;
                }
                case ZIP: {
                    if (current.depth >= MAX_DEPTH) {
                        notice(gen, I18n.t("s_viewer_zip_nested_deep"));
                        return;
                    }
                    if (entry.size > MAX_NESTED_BYTES) {
                        notice(gen, tooLarge(MAX_NESTED_BYTES));
                        return;
                    }
                    ZipBrowse.Capped data = current.browse.readCapped(
                            entry.path, MAX_NESTED_BYTES);
                    if (data.truncated) {
                        notice(gen, tooLarge(MAX_NESTED_BYTES));
                        return;
                    }
                    final ZipBrowse nested;
                    try {
                        nested = ZipBrowse.openBytes(data.bytes);
                    } catch (Exception e) {
                        notice(gen, I18n.t("s_viewer_zip_invalid"));
                        return;
                    }
                    activity.postUi(new Runnable() {
                        @Override public void run() {
                            if (closed || gen != generation
                                    || current != level) {
                                nested.close();
                                return;
                            }
                            level = new Level(nested, entry.name,
                                    current.depth + 1, current);
                            previewOpen = false;
                            renderList();
                        }
                    });
                    return;
                }
                default:
                    notice(gen, I18n.t("s_viewer_binary"));
            }
        } catch (Exception e) {
            notice(gen, I18n.t("s_viewer_zip_invalid"));
        }
    }

    private void postPreview(final int gen,
                             final ZipBrowse.Entry entry,
                             final Runnable show) {
        activity.postUi(new Runnable() {
            @Override public void run() {
                if (closed || gen != generation) return;
                show.run();
            }
        });
    }

    private void showPreview(ZipBrowse.Entry entry, View body) {
        previewOpen = true;
        root.removeAllViews();
        root.addView(FileViewer.header(activity, entry.name,
                entry.path + " · " + I18n.t("s_viewer_readonly"),
                new Runnable() {
                    @Override public void run() { handleBack(); }
                }, new Runnable() {
                    @Override public void run() { close(); }
                }), UiLayout.matchWrap());
        root.addView(body, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        UiStyle.applyTheme(root);
    }

    private void notice(final int gen, final String message) {
        activity.postUi(new Runnable() {
            @Override public void run() {
                if (!closed && gen == generation) {
                    activity.notice(message);
                }
            }
        });
    }

    private String tooLarge(long limit) {
        return I18n.t("s_viewer_entry_too_large")
                + Files.humanSize(limit);
    }

    private static String decodeUtf8(byte[] bytes) {
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException e) {
            return null;
        }
    }

    private static String parentOf(String path) {
        int slash = path.lastIndexOf('/');
        return slash < 0 ? "" : path.substring(0, slash);
    }
}
