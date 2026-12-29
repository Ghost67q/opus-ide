package com.opus.ide.screens.editor.sora;

import android.content.Context;
import android.util.TypedValue;
import android.view.MotionEvent;
import android.widget.FrameLayout;

import com.opus.engine.Prefs;
import com.opus.ide.plugins.PluginSyntaxRegistry;
import com.opus.ui.theme.Theme;

import java.io.File;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

import io.github.rosemoe.sora.event.ContentChangeEvent;
import io.github.rosemoe.sora.event.EventReceiver;
import io.github.rosemoe.sora.event.Unsubscribe;
import io.github.rosemoe.sora.event.SelectionChangeEvent;
import io.github.rosemoe.sora.text.Content;
import io.github.rosemoe.sora.text.Cursor;
import io.github.rosemoe.sora.widget.CodeEditor;
import io.github.rosemoe.sora.widget.EditorSearcher;
import io.github.rosemoe.sora.widget.component.EditorAutoCompletion;

/**
 * Camada de integração entre a IDE e o Sora Editor.
 *
 * O resto da IDE fala com esta classe (texto, cursor, busca,
 * preferências, tema) e não com os detalhes da biblioteca.
 * O editor em si é o Sora: renderização própria, highlight
 * incremental, autocompletar, desfazer/refazer, busca e
 * substituição, pares de delimitadores, guias de indentação
 * e rolagem horizontal/vertical.
 *
 * Tema: Theme.Aware — a troca de tema da IDE repinta o
 * editor na hora, sem fechar o arquivo.
 */
public final class EditorHost extends FrameLayout implements Theme.Aware {

    /** Editores vivos, pra recolorir quando plugin registra sintaxe. */
    private static final Set<EditorHost> INSTANCES =
            Collections.newSetFromMap(
                    new WeakHashMap<EditorHost, Boolean>());

    private final CodeEditor editor;
    private File file;
    private String languageKey = "";
    private Runnable contentChangedListener;
    private Runnable selectionChangedListener;

    public EditorHost(Context context) {
        super(context);
        INSTANCES.add(this);
        editor = new CodeEditor(context);
        addView(editor, new LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        editor.setTypefaceText(Theme.mono());
        editor.setTypefaceLineNumber(Theme.mono());
        editor.setColorScheme(EditorThemeAdapter.build());
        editor.subscribeEvent(ContentChangeEvent.class,
                new EventReceiver<ContentChangeEvent>() {
                    @Override public void onReceive(
                            ContentChangeEvent event,
                            Unsubscribe unsubscribe) {
                        if (event.getAction()
                                == ContentChangeEvent.ACTION_SET_NEW_TEXT) {
                            return;
                        }
                        if (contentChangedListener != null) {
                            contentChangedListener.run();
                        }
                    }
                });
        editor.subscribeEvent(SelectionChangeEvent.class,
                new EventReceiver<SelectionChangeEvent>() {
                    @Override public void onReceive(
                            SelectionChangeEvent event,
                            Unsubscribe unsubscribe) {
                        if (selectionChangedListener != null) {
                            selectionChangedListener.run();
                        }
                    }
                });
        applyPrefs();
    }

    // ---------- arquivo e texto ----------

    public void setFile(File newFile) {
        file = newFile;
        // Versao do registro de sintaxe de plugin entra na
        // chave: registro novo recolori sem fechar o arquivo.
        String key = (newFile == null ? "" : newFile.getName())
                + "|" + Prefs.editorHighlight(getContext())
                + "|" + Prefs.editorSyntaxColor(getContext())
                + "|" + PluginSyntaxRegistry.version(getContext());
        if (key.equals(languageKey)) return;
        languageKey = key;
        editor.setEditorLanguage(EditorLanguageAdapter.forFile(
                getContext(), newFile,
                Prefs.editorHighlight(getContext()),
                Prefs.editorSyntaxColor(getContext())));
    }

    /** Plugin registrou sintaxe: editores abertos recolorem ja. */
    public static void refreshLanguages() {
        for (EditorHost host : INSTANCES) {
            host.languageKey = "";
            host.setFile(host.file);
        }
    }

    public void setCode(String code) {
        editor.setText(code == null ? "" : code);
    }

    public String getCode() {
        return editor.getText().toString();
    }

    /** Tamanho do texto sem copiar o conteudo inteiro. */
    public int codeLength() {
        try {
            return editor.getText().length();
        } catch (Throwable t) {
            return getCode().length();
        }
    }

    public int lineCount() {
        return editor.getLineCount();
    }

    /** Linha e coluna do cursor (começando em 1). */
    public int[] cursorLineColumn() {
        Cursor cursor = editor.getCursor();
        return new int[]{cursor.getLeftLine() + 1,
                cursor.getLeftColumn() + 1};
    }

    /**
     * Volta o cursor pra linha/coluna salvas (1-based,
     * como cursorLineColumn), preso aos limites do texto
     * atual: arquivo pode ter encolhido fora da IDE.
     */
    public void setCursorLineColumn(int line, int column) {
        int lines = Math.max(1, editor.getLineCount());
        final int targetLine = Math.max(0,
                Math.min(line - 1, lines - 1));
        int columns = 0;
        try {
            columns = editor.getText().getColumnCount(targetLine);
        } catch (Throwable ignored) {}
        final int targetColumn = Math.max(0,
                Math.min(column - 1, columns));
        editor.setSelection(targetLine, targetColumn);
        // Rolagem depois do layout: sem isto a posição
        // certa nasce fora da tela.
        editor.post(new Runnable() {
            @Override public void run() {
                try {
                    editor.ensurePositionVisible(
                            targetLine, targetColumn);
                } catch (Throwable ignored) {}
            }
        });
    }

    public void setOnContentChanged(Runnable listener) {
        contentChangedListener = listener;
    }

    public void setOnSelectionChanged(Runnable listener) {
        selectionChangedListener = listener;
    }

    // ---------- edição ----------

    public void insertAtCursor(String text) {
        editor.commitText(text);
        editor.requestFocus();
    }

    /** Selecao 0-based {linhaIni, colIni, linhaFim, colFim}. */
    public int[] selectionRange() {
        Cursor cursor = editor.getCursor();
        return new int[]{cursor.getLeftLine(),
                cursor.getLeftColumn(), cursor.getRightLine(),
                cursor.getRightColumn()};
    }

    public boolean hasSelection() {
        int[] range = selectionRange();
        return range[0] != range[2] || range[1] != range[3];
    }

    /** Texto selecionado ("" sem selecao). */
    public String selectedText() {
        int[] range = selectionRange();
        String code = getCode();
        int start = offsetOf(code, range[0], range[1]);
        int end = offsetOf(code, range[2], range[3]);
        if (start < 0 || end < start || end > code.length()) {
            return "";
        }
        return code.substring(start, end);
    }

    private static int offsetOf(String code, int line,
            int column) {
        int offset = 0;
        int current = 0;
        while (current < line) {
            int newline = code.indexOf('\n', offset);
            if (newline < 0) return code.length();
            offset = newline + 1;
            current++;
        }
        return Math.min(code.length(), offset + column);
    }

    /** Substitui a selecao (ou insere no cursor). */
    public void replaceSelection(String text) {
        String value = text == null ? "" : text;
        int[] range = selectionRange();
        Content content = editor.getText();
        content.beginBatchEdit();
        try {
            if (range[0] != range[2] || range[1] != range[3]) {
                content.delete(range[0], range[1],
                        range[2], range[3]);
            }
            if (!value.isEmpty()) {
                content.insert(range[0], range[1], value);
            }
        } finally {
            content.endBatchEdit();
        }
        // Cursor no fim do texto inserido.
        int lines = 0;
        int lastNewline = -1;
        for (int i = 0; i < value.length(); i++) {
            if (value.charAt(i) == '\n') {
                lines++;
                lastNewline = i;
            }
        }
        int endLine = range[0] + lines;
        int endColumn = lines == 0
                ? range[1] + value.length()
                : value.length() - lastNewline - 1;
        try {
            editor.setSelection(endLine, endColumn);
        } catch (Throwable ignored) {}
        editor.requestFocus();
    }

    public void undo() {
        editor.undo();
    }

    public void redo() {
        editor.redo();
    }

    public boolean canUndo() {
        return editor.getText().canUndo();
    }

    public boolean canRedo() {
        return editor.getText().canRedo();
    }

    public void formatCode() {
        editor.formatCodeAsync();
    }

    /**
     * Comenta/descomenta as linhas da seleção com o prefixo
     * do formato. Sem prefixo conhecido, não faz nada.
     */
    public boolean toggleLineComment() {
        String prefix = EditorLanguageAdapter.lineCommentPrefix(file);
        if (prefix == null) return false;
        Content content = editor.getText();
        Cursor cursor = editor.getCursor();
        int first = cursor.getLeftLine();
        int last = cursor.getRightLine();
        boolean allCommented = true;
        for (int line = first; line <= last; line++) {
            String text = content.getLineString(line).trim();
            if (!text.isEmpty() && !text.startsWith(prefix)) {
                allCommented = false;
                break;
            }
        }
        content.beginBatchEdit();
        try {
            for (int line = first; line <= last; line++) {
                String text = content.getLineString(line);
                if (text.trim().isEmpty()) continue;
                int indent = 0;
                while (indent < text.length()
                        && (text.charAt(indent) == ' '
                                || text.charAt(indent) == '\t')) {
                    indent++;
                }
                if (allCommented) {
                    int end = indent + prefix.length();
                    if (end < text.length() && text.charAt(end) == ' ') {
                        end++;
                    }
                    content.delete(line, indent, line, end);
                } else {
                    content.insert(line, indent, prefix + " ");
                }
            }
        } finally {
            content.endBatchEdit();
        }
        editor.requestFocus();
        return true;
    }

    // ---------- busca e substituição ----------

    public void search(String query) {
        if (query == null || query.isEmpty()) {
            editor.getSearcher().stopSearch();
            return;
        }
        editor.getSearcher().search(query,
                new EditorSearcher.SearchOptions(
                        EditorSearcher.SearchOptions.TYPE_NORMAL, true));
    }

    // Sem termo digitado o buscador do Sora lança
    // IllegalStateException ("pattern not set"): toda
    // consulta passa antes pelo hasQuery().
    public int searchCount() {
        return editor.getSearcher().hasQuery()
                ? editor.getSearcher().getMatchedPositionCount() : 0;
    }

    public int searchIndex() {
        return editor.getSearcher().hasQuery()
                ? editor.getSearcher().getCurrentMatchedPositionIndex() : -1;
    }

    public boolean searchNext() {
        return editor.getSearcher().hasQuery()
                && editor.getSearcher().gotoNext();
    }

    public boolean searchPrevious() {
        return editor.getSearcher().hasQuery()
                && editor.getSearcher().gotoPrevious();
    }

    public void replaceCurrent(String replacement) {
        if (editor.getSearcher().hasQuery()) {
            editor.getSearcher().replaceCurrentMatch(replacement);
        }
    }

    public void replaceAll(String replacement) {
        if (editor.getSearcher().hasQuery()) {
            editor.getSearcher().replaceAll(replacement);
        }
    }

    public void stopSearch() {
        editor.getSearcher().stopSearch();
    }

    // ---------- preferências e tema ----------

    /** Aplica as preferências salvas da IDE no editor aberto. */
    public void applyPrefs() {
        Context ctx = getContext();
        editor.setTextSize(Theme.sp(Prefs.editorFontSize(ctx)));
        editor.setScalable(true);
        editor.setScaleTextSizes(
                TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP,
                        Theme.sp(9), ctx.getResources().getDisplayMetrics()),
                TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP,
                        Theme.sp(32), ctx.getResources().getDisplayMetrics()));
        editor.setTabWidth(Prefs.editorTabWidth(ctx));
        editor.setLineNumberEnabled(Prefs.editorLineNumbers(ctx));
        editor.setWordwrap(Prefs.editorWrap(ctx));
        editor.setHighlightCurrentLine(Prefs.editorCurrentLine(ctx));
        editor.setHighlightCurrentBlock(Prefs.editorIndentGuides(ctx));
        editor.setBlockLineEnabled(Prefs.editorIndentGuides(ctx));
        editor.setHighlightBracketPair(Prefs.editorBracketPair(ctx));
        editor.getProps().autoIndent = Prefs.editorAutoIndent(ctx);
        editor.getProps().symbolPairAutoCompletion =
                Prefs.editorBracketPair(ctx);
        editor.getProps().showMinimap = Prefs.editorMinimap(ctx);
        editor.getProps().stickyScroll = Prefs.editorStickyScroll(ctx);
        EditorAutoCompletion completion = editor.getComponent(
                EditorAutoCompletion.class);
        if (completion != null) {
            completion.setEnabled(Prefs.editorAutocomplete(ctx));
        }
        if (file != null) setFile(file);
    }

    @Override
    public void applyTheme() {
        editor.setColorScheme(EditorThemeAdapter.build());
        editor.invalidate();
    }
}
