package com.opus.ui.components;

import android.content.Context;
import android.content.SharedPreferences;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import com.opus.ui.core.UiLayout;
import com.opus.ui.core.UiStyle;
import com.opus.ui.icon.IconButton;
import com.opus.ui.theme.Theme;

import java.util.ArrayList;
import java.util.List;

/**
 * Console dedicado do Linux, componente proprio da IDE.
 *
 * Nao usa o ConsoleView compartilhado (Build/Logger) nem
 * ScrollView/TextView selecionavel. Fachada e estado aqui;
 * responsabilidades em arquivos proprios:
 * LinuxTerminalSurface (desenho/rolagem), LinuxTerminalTouch
 * (gesto inteiro: rolagem, pinca, selecao),
 * LinuxTerminalInput (teclado na linha do prompt),
 * LinuxTerminalText (linhas/selecao/copiar-colar),
 * LinuxTerminalMenus (barra da selecao + tres pontinhos) e
 * LinuxTerminalFullscreen (mesmo componente no dialogo).
 *
 * Multi-touch inteiro fica no componente: nenhum evento e
 * repassado pra um pai rolar, entao pinca nao entrega
 * POINTER_UP com ponteiro invalido pra ScrollView nenhum
 * (crash da 18.171 no fullscreen).
 */
public class LinuxTerminalView extends FrameLayout
        implements Theme.Aware {

    public interface InputListener {
        void onCommit(String text);
        void onComposing(String text);
        void onDeleteBefore(int count);
        void onDeleteAfter(int count);
        boolean onKey(int keyCode, KeyEvent event);
    }

    public interface SizeListener {
        void onColumns(int columns);
    }

    /** Limpar avisa o texto mantido (prompt), pro replay. */
    public interface ClearListener {
        void onClear(String preservedPrompt);
    }

    /** Acoes do dono no menu de opcoes do componente. */
    public interface ExtraActions {
        void onDetails();
        void onUninstall(boolean keepHome);
    }

    /** Rodape do fullscreen (barra de teclas do dono). */
    public interface FullscreenFooter {
        View createFooter();
        void footerRemoved(View footer);
    }

    private static final float MIN_FONT_SP = 8f;
    private static final float MAX_FONT_SP = 24f;
    private static final String FONT_PREFS = "opus_ui_console";
    private static final String FONT_KEY =
            "linux_terminal_font_sp";
    private static final long RESUME_DELAY_MS = 2000;

    final LinuxTerminalMenus menus =
            new LinuxTerminalMenus(this);
    final LinuxTerminalText text =
            new LinuxTerminalText(this);
    final LinuxTerminalFullscreen fullscreenSection =
            new LinuxTerminalFullscreen(this);

    final AnsiText ansi = new AnsiText();
    final StringBuilder pending = new StringBuilder();
    boolean flushScheduled;
    String plainText = "";
    List<List<AnsiText.Run>> lines =
            new ArrayList<List<AnsiText.Run>>();
    int maxCols;

    String editText = "";
    int editCursor;
    boolean editVisible;
    boolean inputEnabled;
    InputListener inputListener;
    SizeListener sizeListener;
    ClearListener onClearListener;
    ExtraActions extraActions;
    Runnable onPasteListener;
    FullscreenFooter fullscreenFooter;

    float fontSp = 12f;
    int lastColumns;

    // Selecao propria: offsets no texto puro + linha de
    // edicao. -1 = sem selecao.
    int selStart = -1;
    int selEnd = -1;

    LinuxTerminalSurface surface;
    LinearLayout header;
    IconButton maximizeButton;

    // Follow: tocou pausa, soltou espera 2s; print novo
    // enquanto pausado e o que faz a retomada rolar.
    boolean follow = true;
    boolean touching;
    boolean grewWhilePaused;
    private final Runnable resumeRunnable = new Runnable() {
        @Override public void run() { resumeFollow(); }
    };

    public LinuxTerminalView(Context ctx) {
        super(ctx);
        SharedPreferences prefs = ctx.getSharedPreferences(
                FONT_PREFS, Context.MODE_PRIVATE);
        fontSp = clampFont(prefs.getFloat(FONT_KEY, 12f));

        LinearLayout column = UiLayout.column(ctx);
        // Direita do componente: fullscreen + tres
        // pontinhos com as opcoes adicionais ali mesmo
        // (copiar/colar/selecionar/limpar/detalhes/
        // desinstalar), sem sheet e sem poluir a tela.
        header = menus.buildHeader(ctx);
        column.addView(header, UiLayout.matchWrap());

        surface = new LinuxTerminalSurface(this, ctx);
        LinearLayout.LayoutParams surfaceParams =
                new LinearLayout.LayoutParams(
                        LayoutParams.MATCH_PARENT, 0, 1f);
        surfaceParams.topMargin = Theme.dp(ctx, 4);
        column.addView(surface, surfaceParams);
        addView(column, new FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT,
                LayoutParams.MATCH_PARENT));

        menus.selectionBar = menus.buildSelectionBar(ctx);
        menus.selectionBar.setVisibility(GONE);
        addView(menus.selectionBar, new FrameLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT,
                LayoutParams.WRAP_CONTENT));

        UiStyle.tagBackground(this, Theme.ROLE_CODE_BG, 16,
                Theme.ROLE_CODE_BG);
        UiLayout.padding(ctx, this, 12, 8, 12, 10);
        text.rebuildLines();
    }

    // ---------- API do dono ----------

    public void setInputListener(InputListener listener) {
        inputListener = listener;
    }

    public void setInputEnabled(boolean enabled) {
        inputEnabled = enabled;
    }

    public void setSizeListener(SizeListener listener) {
        sizeListener = listener;
        lastColumns = 0;
        notifyColumns();
    }

    public void setOnClearListener(ClearListener listener) {
        onClearListener = listener;
    }

    public void setExtraActions(ExtraActions actions) {
        extraActions = actions;
    }

    public void setOnPasteListener(Runnable listener) {
        onPasteListener = listener;
    }

    public void setFullscreenFooter(
            FullscreenFooter footer) {
        fullscreenFooter = footer;
    }

    /** Reaplica a saida guardada (replay ANSI inteiro). */
    public void setOutputText(String text) {
        pending.setLength(0);
        ansi.clear();
        if (text != null && !text.isEmpty()) ansi.feed(text);
        this.text.rebuildLines();
        if (follow && !touching) surface.scrollToBottom();
        surface.invalidate();
    }

    public void appendOutput(String chunk) {
        if (chunk == null || chunk.isEmpty()) return;
        pending.append(chunk);
        if (flushScheduled) return;
        flushScheduled = true;
        postDelayed(new Runnable() {
            @Override public void run() {
                flushScheduled = false;
                flushOutput();
            }
        }, 80);
    }

    public void flushOutput() {
        if (pending.length() == 0) return;
        ansi.feed(pending.toString());
        pending.setLength(0);
        text.rebuildLines();
        if (follow && !touching) {
            surface.scrollToBottom();
        } else if (touching || !follow) {
            grewWhilePaused = true;
        }
        surface.invalidate();
        text.positionSelectionBar();
    }

    /**
     * Limpar apaga so o conteudo: o prompt atual (path)
     * e a linha em edicao continuam visiveis e
     * digitaveis na hora, sem esperar print novo.
     */
    public void clearTerminal() {
        // Print ainda na fila entra antes, pra linha
        // atual ser a de verdade (prompt recem-chegado).
        flushOutput();
        String preserved = (inputEnabled || editVisible)
                ? ansi.clearKeepingLastLine() : "";
        if (!inputEnabled && !editVisible) ansi.clear();
        finishClear(preserved);
    }

    /** Limpeza total (desinstalar): nem prompt fica. */
    public void clearAllTerminal() {
        pending.setLength(0);
        ansi.clear();
        finishClear("");
    }

    private void finishClear(String preservedPrompt) {
        pending.setLength(0);
        text.hideSelection();
        follow = true;
        grewWhilePaused = false;
        cancelResume();
        text.rebuildLines();
        surface.resetScroll();
        surface.invalidate();
        if (onClearListener != null) {
            onClearListener.onClear(preservedPrompt);
        }
    }

    public boolean isFullscreen() {
        return fullscreenSection.fullscreen;
    }

    public void maximize() {
        fullscreenSection.maximize();
    }

    public void closeFullscreen() {
        fullscreenSection.closeFullscreen();
    }

    /** Esconde o teclado (sessao parou/terminal some). */
    public void hideKeyboard() {
        menus.dismissOptionsMenu();
        try {
            InputMethodManager imm = (InputMethodManager)
                    getContext().getSystemService(
                            Context.INPUT_METHOD_SERVICE);
            if (imm != null && getWindowToken() != null) {
                imm.hideSoftInputFromWindow(
                        getWindowToken(), 0);
            }
        } catch (Throwable ignored) {}
        surface.clearFocus();
    }

    public void setEditLine(String text, int cursor,
            boolean visible) {
        editText = text == null ? "" : text;
        editCursor = cursor;
        editVisible = visible;
        follow = true;
        grewWhilePaused = false;
        surface.scrollToBottom();
        surface.invalidate();
    }

    public void focusTerminal() {
        surface.requestFocus();
        surface.post(new Runnable() {
            @Override public void run() {
                try {
                    InputMethodManager imm =
                            (InputMethodManager) getContext()
                                    .getSystemService(Context
                                            .INPUT_METHOD_SERVICE);
                    if (imm != null) {
                        imm.showSoftInput(surface,
                                InputMethodManager
                                        .SHOW_IMPLICIT);
                    }
                } catch (Throwable ignored) {}
            }
        });
    }

    public void copyAll() {
        text.copyAll();
    }

    public void selectAll() {
        text.selectAll();
    }

    // ---------- fonte / colunas / follow ----------

    static float clampFont(float sp) {
        return Math.max(MIN_FONT_SP,
                Math.min(MAX_FONT_SP, sp));
    }

    void applyFont(float sp, boolean persist) {
        fontSp = clampFont(sp);
        if (persist) {
            getContext().getSharedPreferences(FONT_PREFS,
                    Context.MODE_PRIVATE).edit()
                    .putFloat(FONT_KEY, fontSp).apply();
        }
        surface.onFontChanged();
        notifyColumns();
        text.positionSelectionBar();
    }

    void notifyColumns() {
        if (sizeListener == null || surface.getWidth() == 0) {
            return;
        }
        int columns = Math.max(20, (int) (surface.getWidth()
                / surface.charWidth()));
        if (columns == lastColumns) return;
        lastColumns = columns;
        sizeListener.onColumns(columns);
    }

    void onTouchStart() {
        touching = true;
        follow = false;
        grewWhilePaused = false;
        cancelResume();
    }

    void onTouchEnd() {
        touching = false;
        cancelResume();
        postDelayed(resumeRunnable, RESUME_DELAY_MS);
    }

    private void cancelResume() {
        removeCallbacks(resumeRunnable);
    }

    private void resumeFollow() {
        if (touching) return;
        if (surface.isFlinging()) {
            postDelayed(resumeRunnable, 300);
            return;
        }
        follow = true;
        if (grewWhilePaused) {
            grewWhilePaused = false;
            surface.scrollToBottom();
        }
    }

    @Override protected void onDetachedFromWindow() {
        menus.dismissOptionsMenu();
        cancelResume();
        touching = false;
        super.onDetachedFromWindow();
    }

    @Override public void applyTheme() {
        if (surface == null) return;
        setBackground(UiStyle.bgStroke(getContext(),
                Theme.CODE_BG, fullscreenSection.fullscreen ? 0 : 16,
                Theme.CODE_BG));
        menus.applyTheme();
        surface.invalidate();
    }

}
