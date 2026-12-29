package com.opus.ui.components;

import android.app.Activity;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.Selection;
import android.text.Spannable;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.UnderlineSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;
import com.opus.ui.core.I18n;
import com.opus.ui.core.SectionState;
import com.opus.ui.theme.Theme;
import com.opus.ui.core.Ui;
import com.opus.ui.core.UiStyle;
import com.opus.ui.core.UiLayout;
import com.opus.ui.core.UiText;
import com.opus.ui.core.UiButtons;

/**
 * Console de logs da IDE: minimizar, maximizar, copiar e limpar.
 *
 * Minimizado mostra só o cabeçalho (com a última linha de status);
 * normal mostra a área de log; maximizado abre em tela cheia e
 * continua recebendo as linhas ao vivo enquanto o build roda.
 * Linhas de erro/ok/etapa ganham cor para leitura rápida.
 */
public class ConsoleView extends LinearLayout implements Theme.Aware,
        ConsoleTerminalTextView.Host {

    private final TextView titleView;
    private final TextView statusView;
    private final TextView logView;
    private final ScrollView scroll;
    private final android.widget.HorizontalScrollView hScroll;
    private final com.opus.ui.icon.IconButton minimizeButton;
    private final LinearLayout headerActions;
    private final TextView emptyView;
    private String emptyText = I18n.t("s_no_logs");
    private String logText = "";
    private boolean minimized;
    private SectionState state = SectionState.AUTO;
    private String stateKey = "";
    private Boolean userChoice;
    // Follow do scroll (pedido dele): tocar no console
    // pausa na hora -- print novo nao move a posicao.
    // Ao soltar, espera 2s sem nova interacao (fling por
    // inercia conta: o prazo so corre depois que o scroll
    // assenta); sem interacao, volta pro fim do log atual
    // e segue os prints novos. Tocar de novo dentro dos
    // 2s cancela a retomada e o ciclo recomeca. Normal e
    // maximizado tem estados independentes.
    private static final long RESUME_DELAY_MS = 2000;
    private final android.os.Handler uiHandler =
            new android.os.Handler(
                    android.os.Looper.getMainLooper());
    private boolean follow = true;
    private boolean userTouching;
    // Print novo chegou enquanto pausado: so entao a
    // retomada (2s) rola pro fim. Sem print novo, retomar
    // so religa o follow -- nada forca descer.
    private boolean grewWhilePaused;
    private boolean maxGrewWhilePaused;
    private Runnable onClearListener;
    // Modo ANSI (opt-in, aba Console Linux): o texto vira
    // buffer de terminal com cores SGR reais via AnsiText.
    // Desligado, Build/Logger seguem exatamente como antes
    // (colorize por linha, sem parser).
    private boolean ansiMode;
    private final AnsiText ansi = new AnsiText();
    private final StringBuilder pendingAnsi =
            new StringBuilder();
    private boolean ansiFlushScheduled;
    private LongPressListener longPressListener;
    // Linha de edicao inline (terminal): desenhada depois
    // da saida, junto do prompt. Separada do buffer ANSI:
    // print novo nao apaga nem mistura o que se digita.
    private TerminalInputListener terminalInputListener;
    // Zoom do terminal (pinca): fonte ao vivo entre
    // MIN/MAX sp, persistida, mesma na aba e fullscreen.
    private static final float MIN_FONT_SP = 8f;
    private static final float MAX_FONT_SP = 24f;
    private static final String FONT_PREFS =
            "opus_ui_console";
    private static final String FONT_KEY =
            "linux_terminal_font_sp";
    private float terminalFontSp = 12f;
    private boolean pinching;
    private ScaleGestureDetector scaleDetector;
    private TerminalSizeListener terminalSizeListener;
    private int lastColumns;

    /** Colunas reais do terminal (largura/fonte): o
     *  prompt encurta conforme o espaco. */
    private String editLineText = "";
    private int editLineCursor;
    private boolean editLineVisible;
    private boolean terminalInputEnabled;

    /** Entrada digitada direto no terminal (sem campo
     *  inferior): texto, apagar e teclas especiais. */
    public interface TerminalInputListener {
        void onTerminalCommit(String text);
        void onTerminalComposing(String text);
        void onTerminalDeleteBefore(int count);
        void onTerminalDeleteAfter(int count);
        boolean onTerminalKey(int keyCode, KeyEvent event);
    }

    public interface TerminalSizeListener {
        void onTerminalColumns(int columns);
    }

    /** Menu de toque longo (terminal: copiar/colar/...). */
    public interface LongPressListener {
        void onLongPress();
    }
    private int touchPointers;
    private boolean resumePending;
    private boolean programmaticScroll;
    private boolean applyingRestore;
    private int scrollToken;
    private int savedScrollY;
    private int savedScrollX;
    /** Rodape do fullscreen (terminal: barra de teclas +
     *  campo de escrita). O dono empresta a View real da
     *  tela e recebe de volta ao fechar, sem duplicar
     *  estado nem listener. */
    public interface MaximizedFooter {
        View createFooter();
        void footerRemoved(View footer);
    }

    private MaximizedFooter maximizedFooter;
    private View maximizedFooterView;
    private Dialog maximizedDialog;
    private TextView maximizedLogView;
    private ScrollView maximizedScroll;
    private android.widget.HorizontalScrollView maximizedHScroll;
    private boolean maxFollow = true;
    private boolean maxUserTouching;
    private int maxTouchPointers;
    private boolean maxResumePending;
    private boolean maxProgrammaticScroll;
    private boolean maxApplyingRestore;
    private int maxScrollToken;
    private int maxSavedScrollY;
    private int maxSavedScrollX;
    private final Runnable resumeRunnable = new Runnable() {
        @Override public void run() { resumeFollow(false); }
    };
    private final Runnable maxResumeRunnable = new Runnable() {
        @Override public void run() { resumeFollow(true); }
    };

    public ConsoleView(final Context ctx, String title) {
        super(ctx);
        scaleDetector = new ScaleGestureDetector(ctx,
                new ScaleGestureDetector
                        .SimpleOnScaleGestureListener() {
                    @Override public boolean onScaleBegin(
                            ScaleGestureDetector detector) {
                        pinching = true;
                        return true;
                    }
                    @Override public boolean onScale(
                            ScaleGestureDetector detector) {
                        applyTerminalFont(terminalFontSp
                                * detector.getScaleFactor(),
                                false);
                        return true;
                    }
                    @Override public void onScaleEnd(
                            ScaleGestureDetector detector) {
                        applyTerminalFont(terminalFontSp, true);
                    }
                });
        setOrientation(VERTICAL);
        UiStyle.tagBackground(this, Theme.ROLE_CODE_BG, 16, Theme.ROLE_CODE_BG);
        UiLayout.padding(ctx, this, 12, 10, 12, 12);

        LinearLayout header = UiLayout.row(ctx);
        header.setGravity(Gravity.CENTER_VERTICAL);
        titleView = UiText.caption(ctx, title);
        titleView.setTypeface(Typeface.DEFAULT_BOLD);
        header.addView(titleView, UiLayout.weight(1));
        minimizeButton = UiButtons.compactIconButton(ctx, "minus",
                I18n.t("s_tx_ui_1"), new OnClickListener() {
                    @Override public void onClick(View v) {
                        userChoice = minimized;
                        SectionState.saveChoice(getContext(), stateKey,
                                userChoice);
                        refreshState();
                    }
                });
        headerActions = UiButtons.compactActionRow(ctx,
                UiButtons.compactIconButton(ctx, "copy", I18n.t("s_tx_ui_4"),
                        new OnClickListener() {
                            @Override public void onClick(View v) { copyLog(); }
                        }),
                UiButtons.compactIconButton(ctx, "eraser",
                        I18n.t("s_ui_clear"),
                        new OnClickListener() {
                            @Override public void onClick(View v) { clearLog(); }
                        }),
                minimizeButton,
                UiButtons.compactIconButton(ctx, "maximize", I18n.t("s_tx_ui_2"),
                        new OnClickListener() {
                            @Override public void onClick(View v) { maximize(); }
                        }));
        header.addView(headerActions);
        addView(header, UiLayout.matchWrap());

        statusView = UiText.caption(ctx, "");
        statusView.setSingleLine(true);
        statusView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        statusView.setVisibility(GONE);
        addView(statusView, UiLayout.matchWrap());

        // Estado vazio compacto: sem ícones no cabeçalho e só
        // o placeholder dentro da área de logs. Ao chegar a
        // primeira linha, ícones e log aparecem.
        emptyView = UiText.caption(ctx, emptyText);
        LinearLayout.LayoutParams emptyParams = UiLayout.matchWrap();
        emptyParams.topMargin = Theme.dp(ctx, 8);
        addView(emptyView, emptyParams);

        logView = new ConsoleTerminalTextView(ctx, this);
        logView.setTextSize(12);
        logView.setTextColor(Theme.SYN_TEXT);
        logView.setTypeface(Theme.mono());
        logView.setLineSpacing(Theme.dp(ctx, 3), 1.0f);
        logView.setTextIsSelectable(true);
        // Sem quebra de linha: arrasta pros lados e pra cima.
        logView.setHorizontallyScrolling(true);
        logView.setBreakStrategy(
                android.text.Layout.BREAK_STRATEGY_SIMPLE);
        logView.setLayoutParams(
                new android.widget.HorizontalScrollView
                        .LayoutParams(
                                LayoutParams.WRAP_CONTENT,
                                LayoutParams.WRAP_CONTENT));
        hScroll = new ConsoleHScrollView(ctx);
        hScroll.setHorizontalScrollBarEnabled(false);
        hScroll.setOverScrollMode(OVER_SCROLL_NEVER);
        // Area inteira arrastavel: conteudo ocupa no minimo
        // a viewport inteira (fillViewport nos dois eixos),
        // entao arrastar abaixo/ao lado do texto -- console
        // com uma linha so -- rola igual a arrastar no texto.
        hScroll.setFillViewport(true);
        hScroll.addView(logView);
        scroll = new ConsoleScrollView(ctx);
        scroll.setFillViewport(true);
        scroll.addView(hScroll, new android.widget.FrameLayout
                .LayoutParams(LayoutParams.MATCH_PARENT,
                        LayoutParams.WRAP_CONTENT));
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(OVER_SCROLL_NEVER);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, Theme.dp(ctx, 260));
        params.topMargin = Theme.dp(ctx, 8);
        addView(scroll, params);
        attachScrollGuard(scroll, hScroll, false);
        attachLongPress(logView);
        attachTapToType(logView);
        // Estado declarativo (AUTO): vazio fechado, abre com log.
        refreshState();
    }

    public void setLogText(String text) {
        String next = text == null ? "" : text;
        if (ansiMode) {
            ansi.clear();
            ansi.feed(next);
            next = ansi.plainText();
        }
        applyLogText(next);
    }

    private void applyLogText(String next) {
        // Poll do Logger repete o mesmo texto: remontar sem
        // mudanca so resetava a posicao de leitura.
        if (next.equals(logText)) return;
        // Follow e estado da maquina (tocou = pausado,
        // retomou = seguindo), medido ANTES do texto novo.
        boolean shouldFollow = follow && !userTouching
                && scroll.getVisibility() == VISIBLE;
        int keepY = scroll.getScrollY();
        int keepX = hScroll.getScrollX();
        boolean maxShouldFollow = maximizedScroll != null
                && maxFollow && !maxUserTouching;
        // Cresceu de verdade (print novo, nao progresso na
        // mesma linha) enquanto pausado: a retomada pode
        // rolar pro fim. Sem crescimento, nao move nada.
        if (next.length() > logText.length()) {
            if (!follow || userTouching) grewWhilePaused = true;
            if (maximizedScroll != null
                    && (!maxFollow || maxUserTouching)) {
                maxGrewWhilePaused = true;
            }
        }
        int maxKeepY = maximizedScroll == null
                ? 0 : maximizedScroll.getScrollY();
        int maxKeepX = maximizedHScroll == null
                ? 0 : maximizedHScroll.getScrollX();
        logText = next;
        if (logText.isEmpty()) {
            cancelResume(false);
            cancelResume(true);
            follow = true;
            maxFollow = true;
        }
        boolean wasHidden = scroll.getVisibility() != VISIBLE;
        refreshState();
        // Primeiro log abre o console: comeca no fim.
        if (wasHidden && follow && !userTouching
                && scroll.getVisibility() == VISIBLE) {
            shouldFollow = true;
        }
        logView.setText(renderLog());
        statusView.setText(ConsoleLogColor.lastLine(logText));
        if (maximizedLogView != null) {
            maximizedLogView.setText(renderLog());
        }
        scheduleScroll(false, shouldFollow, keepX, keepY);
        if (maximizedScroll != null) {
            scheduleScroll(true, maxShouldFollow, maxKeepX, maxKeepY);
        }
    }

    private final StringBuilder pendingAppend = new StringBuilder();
    private boolean appendScheduled;

    /**
     * Acrescenta ao log em lote: linhas que chegam juntas
     * viram uma atualizacao so (antes recoleria o log
     * inteiro a cada linha e travava a UI no build).
     */
    public void append(String line) {
        if (line == null) return;
        // Linha com \r substitui a ultima (progresso de
        // download na mesma linha, sem poluir o console).
        if (line.startsWith("\r")) {
            String replacement = line.substring(1);
            int cut = pendingAppend.lastIndexOf("\n");
            if (cut >= 0) {
                pendingAppend.setLength(cut + 1);
                pendingAppend.append(replacement);
            } else if (pendingAppend.length() > 0) {
                pendingAppend.setLength(0);
                pendingAppend.append(replacement);
            } else {
                int lastBreak = logText.lastIndexOf('\n');
                logText = lastBreak >= 0
                        ? logText.substring(0, lastBreak + 1)
                                + replacement
                        : replacement;
                setLogText(logText);
            }
            return;
        }
        if (pendingAppend.length() > 0) pendingAppend.append('\n');
        pendingAppend.append(line);
        if (appendScheduled) return;
        appendScheduled = true;
        postDelayed(new Runnable() {
            @Override public void run() {
                appendScheduled = false;
                if (pendingAppend.length() == 0) return;
                String next = logText.isEmpty()
                        ? pendingAppend.toString()
                        : logText + "\n" + pendingAppend.toString();
                pendingAppend.setLength(0);
                if (next.length() > 120000) {
                    next = next.substring(next.length() - 120000);
                }
                setLogText(next);
            }
        }, 120);
    }

    public String logText() {
        return logText;
    }

    /**
     * Liga o modo terminal ANSI: appendAnsi alimenta o
     * parser (cores, \r, apagar linha/tela) e a area de log
     * fica sempre visivel, mesmo vazia. Build/Logger nao
     * chamam isto e nao mudam.
     */
    public void setAnsiMode(boolean value) {
        ansiMode = value;
        if (value) {
            setMinimized(false);
            // Terminal e o centro: sem titulo repetido nem
            // minimizar; ficam copiar/limpar/maximizar.
            titleView.setVisibility(GONE);
            minimizeButton.setVisibility(GONE);
            SharedPreferences prefs = getContext()
                    .getSharedPreferences(FONT_PREFS,
                            Context.MODE_PRIVATE);
            applyTerminalFont(prefs.getFloat(FONT_KEY, 12f),
                    false);
        }
        refreshState();
        logView.setText(renderLog());
    }

    public boolean isAnsiMode() {
        return ansiMode;
    }

    public void setTerminalSizeListener(
            TerminalSizeListener listener) {
        terminalSizeListener = listener;
        lastColumns = 0;
        notifyColumns(false);
    }

    /** Fonte do terminal com limites; persiste no fim
     *  da pinca e reaplica aba + fullscreen juntos. */
    private void applyTerminalFont(float sp, boolean persist) {
        float next = Math.max(MIN_FONT_SP,
                Math.min(MAX_FONT_SP, sp));
        terminalFontSp = next;
        if (logView != null) logView.setTextSize(next);
        if (maximizedLogView != null) {
            maximizedLogView.setTextSize(next);
        }
        if (persist) {
            getContext().getSharedPreferences(FONT_PREFS,
                    Context.MODE_PRIVATE).edit()
                    .putFloat(FONT_KEY, next).apply();
        }
        notifyColumns(maximizedLogView != null);
    }

    /** Colunas que cabem na largura atual com a fonte
     *  atual; avisa o dono so quando muda. */
    private void notifyColumns(final boolean maximized) {
        if (!ansiMode || terminalSizeListener == null) return;
        post(new Runnable() {
            @Override public void run() {
                View area = maximized && maximizedScroll != null
                        ? maximizedScroll : scroll;
                TextView text = maximized
                        && maximizedLogView != null
                        ? maximizedLogView : logView;
                if (area == null || text == null) return;
                int width = area.getWidth()
                        - area.getPaddingLeft()
                        - area.getPaddingRight();
                float charWidth = text.getPaint()
                        .measureText("M");
                if (width <= 0 || charWidth <= 0) return;
                int columns = Math.max(20,
                        (int) (width / charWidth));
                if (columns == lastColumns) return;
                lastColumns = columns;
                terminalSizeListener
                        .onTerminalColumns(columns);
            }
        });
    }

    @Override protected void onLayout(boolean changed,
            int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        if (changed && maximizedLogView == null) {
            notifyColumns(false);
        }
    }

    /** Rodape fixo embaixo do log no fullscreen. */
    public void setMaximizedFooter(MaximizedFooter footer) {
        maximizedFooter = footer;
    }

    /**
     * Saida continua do terminal (stdout+stderr ja
     * decodificados): acumula e renderiza em lote, sem
     * remontar spans a cada chunk pequeno.
     */
    public void appendAnsi(String chunk) {
        if (chunk == null || chunk.isEmpty()) return;
        if (!ansiMode) {
            append(chunk);
            return;
        }
        pendingAnsi.append(chunk);
        if (ansiFlushScheduled) return;
        ansiFlushScheduled = true;
        postDelayed(new Runnable() {
            @Override public void run() {
                ansiFlushScheduled = false;
                flushAnsi();
            }
        }, 80);
    }

    /** Aplica ja o que chegou (fim de sessao, troca de aba). */
    public void flushAnsi() {
        if (!ansiMode || pendingAnsi.length() == 0) return;
        ansi.feed(pendingAnsi.toString());
        pendingAnsi.setLength(0);
        applyLogText(ansi.plainText());
    }

    /** Area de log ocupa a altura livre (terminal) ou os
     *  260dp padrao dos consoles de log. */
    public void setFillAvailable(boolean fill) {
        LinearLayout.LayoutParams params = fill
                ? new LinearLayout.LayoutParams(
                        LayoutParams.MATCH_PARENT, 0, 1f)
                : new LinearLayout.LayoutParams(
                        LayoutParams.MATCH_PARENT,
                        Theme.dp(getContext(), 260));
        params.topMargin = Theme.dp(getContext(), 8);
        scroll.setLayoutParams(params);
    }

    /** Toque longo proprio (menu do terminal). Sem
     *  listener, vale a selecao padrao do Android. */
    public void setLongPressListener(
            LongPressListener listener) {
        longPressListener = listener;
    }

    private void attachLongPress(TextView view) {
        view.setOnLongClickListener(new OnLongClickListener() {
            @Override public boolean onLongClick(View v) {
                if (pinching) return true;
                if (longPressListener == null) return false;
                longPressListener.onLongPress();
                return true;
            }
        });
    }

    /** Seleciona todo o texto visivel (menu do terminal). */
    public void selectAllLog() {
        CharSequence text = logView.getText();
        if (text instanceof Spannable && text.length() > 0) {
            logView.requestFocus();
            Selection.setSelection((Spannable) text, 0,
                    text.length());
        }
    }

    /** Atualiza a linha em edicao e rola pro fim (digitar
     *  e acao no fim do terminal). */
    private CharSequence renderLog() {
        return ConsoleLogColor.renderLog(ansiMode, logText, ansi,
                editLineText, editLineCursor, editLineVisible);
    }

    public void setEditLine(String text, int cursor,
            boolean visible) {
        editLineText = text == null ? "" : text;
        editLineCursor = cursor;
        editLineVisible = visible;
        if (!ansiMode) return;
        logView.setText(renderLog());
        if (maximizedLogView != null) {
            maximizedLogView.setText(renderLog());
        }
        follow = true;
        maxFollow = true;
        scheduleScroll(false, true, hScroll.getScrollX(), 0);
        if (maximizedScroll != null) {
            scheduleScroll(true, true,
                    maximizedHScroll.getScrollX(), 0);
        }
    }

    public void setTerminalInputListener(
            TerminalInputListener listener) {
        terminalInputListener = listener;
    }

    /** Sessao parada: tocar nao abre teclado pra digitar
     *  numa linha invisivel. */
    public void setTerminalInputEnabled(boolean enabled) {
        terminalInputEnabled = enabled;
    }

    /** Tocar no terminal abre o teclado e digita nele. */
    private void attachTapToType(final TextView view) {
        view.setFocusable(true);
        view.setFocusableInTouchMode(true);
        view.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                if (pinching) return;
                if (terminalInputListener != null
                        && terminalInputEnabled) {
                    focusTerminalView(view);
                }
            }
        });
    }

    public void focusTerminal() {
        focusTerminalView(maximizedLogView != null
                ? maximizedLogView : logView);
    }

    private void focusTerminalView(final TextView view) {
        view.requestFocus();
        view.post(new Runnable() {
            @Override public void run() {
                try {
                    InputMethodManager imm =
                            (InputMethodManager) getContext()
                                    .getSystemService(Context
                                            .INPUT_METHOD_SERVICE);
                    if (imm != null) {
                        imm.showSoftInput(view,
                                InputMethodManager
                                        .SHOW_IMPLICIT);
                    }
                } catch (Throwable ignored) {}
            }
        });
    }

    /** Declara o estado do console (AUTO por padrão). */
    public void setSectionState(SectionState value, String key) {
        state = value == null ? SectionState.AUTO : value;
        stateKey = key == null ? "" : key;
        refreshState();
    }

    /** Placeholder da área de logs quando ainda não há log. */
    public void setEmptyText(String text) {
        emptyText = text == null || text.isEmpty() ? I18n.t("s_no_logs") : text;
        if (emptyView != null) emptyView.setText(emptyText);
        refreshState();
    }

    private void refreshState() {
        boolean hasLog = ansiMode
                || !logText.trim().isEmpty();
        // Sem log: ícones somem e só o placeholder aparece,
        // compacto. Com log: ícones voltam e o estado
        // declarado (AUTO/COLLAPSED/USER) decide aberto/fechado.
        if (headerActions != null) {
            headerActions.setVisibility(hasLog ? VISIBLE : GONE);
        }
        if (emptyView != null) {
            emptyView.setVisibility(hasLog ? GONE : VISIBLE);
        }
        if (!hasLog) {
            minimized = true;
            if (scroll != null) scroll.setVisibility(GONE);
            if (statusView != null) statusView.setVisibility(GONE);
            return;
        }
        boolean expanded = state.resolveExpanded(
                true, userChoice,
                SectionState.savedChoice(getContext(), stateKey));
        setMinimized(!expanded);
    }

    public void setMinimized(boolean value) {
        boolean wasMinimized = minimized;
        if (value && !wasMinimized) {
            savedScrollY = scroll.getScrollY();
            savedScrollX = hScroll.getScrollX();
        }
        minimized = value;
        scroll.setVisibility(value ? GONE : VISIBLE);
        statusView.setVisibility(value ? VISIBLE : GONE);
        minimizeButton.setIcon(value ? "plus" : "minus");
        minimizeButton.setContentDescription(
                value ? I18n.t("s_tx_ui_3") : I18n.t("s_tx_ui_1"));
        // refreshState chama isto a cada mensagem: so rola
        // na transicao fechado -> aberto (acao do usuario),
        // nunca por print novo. Sem follow, restaura onde
        // ele estava lendo.
        if (!value && wasMinimized) {
            scheduleScroll(false, follow, savedScrollX,
                    savedScrollY);
        }
    }

    public boolean isMinimized() {
        return minimized;
    }

    /** Abre o console em tela cheia, recebendo logs ao vivo. */
    public void maximize() {
        Context ctx = getContext();
        if (!(ctx instanceof Activity)) return;
        Activity activity = (Activity) ctx;
        if (activity.isFinishing()) return;
        if (maximizedDialog != null && maximizedDialog.isShowing()) return;

        LinearLayout root = new LinearLayout(ctx) {
            @Override public boolean dispatchTouchEvent(
                    MotionEvent event) {
                observeTouch(true, event);
                return super.dispatchTouchEvent(event);
            }
        };
        root.setOrientation(VERTICAL);
        UiStyle.tagBackground(root, Theme.ROLE_CODE_BG, 0, Theme.ROLE_CODE_BG);
        UiLayout.padding(ctx, root, 16, 14, 16, 14);
        LinearLayout header = UiLayout.row(ctx);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = UiText.caption(ctx, titleView.getText().toString());
        title.setTypeface(Typeface.DEFAULT_BOLD);
        header.addView(title, UiLayout.weight(1));
        header.addView(UiButtons.compactActionRow(ctx,
                UiButtons.compactIconButton(ctx, "copy", I18n.t("s_tx_ui_4"),
                        new OnClickListener() {
                            @Override public void onClick(View v) { copyLog(); }
                        }),
                UiButtons.compactIconButton(ctx, "eraser",
                        I18n.t("s_ui_clear"),
                        new OnClickListener() {
                            @Override public void onClick(View v) { clearLog(); }
                        }),
                UiButtons.compactIconButton(ctx, "x", I18n.t("s646"),
                        new OnClickListener() {
                            @Override public void onClick(View v) {
                                if (maximizedDialog != null) {
                                    maximizedDialog.dismiss();
                                }
                            }
                        })));
        root.addView(header, UiLayout.matchWrap());

        maximizedLogView = new ConsoleTerminalTextView(ctx, this);
        maximizedLogView.setTextSize(terminalFontSp);
        maximizedLogView.setTextColor(Theme.SYN_TEXT);
        maximizedLogView.setTypeface(Theme.mono());
        maximizedLogView.setLineSpacing(Theme.dp(ctx, 3), 1.0f);
        maximizedLogView.setHorizontallyScrolling(true);
        maximizedLogView.setTextIsSelectable(true);
        maximizedLogView.setText(renderLog());
        attachLongPress(maximizedLogView);
        attachTapToType(maximizedLogView);
        maximizedHScroll = new ConsoleHScrollView(ctx);
        maximizedHScroll.setHorizontalScrollBarEnabled(false);
        maximizedHScroll.setOverScrollMode(OVER_SCROLL_NEVER);
        maximizedHScroll.setFillViewport(true);
        maximizedHScroll.addView(maximizedLogView);
        maximizedScroll = new ConsoleScrollView(ctx);
        maximizedScroll.setFillViewport(true);
        maximizedScroll.addView(maximizedHScroll,
                new android.widget.FrameLayout.LayoutParams(
                        LayoutParams.MATCH_PARENT,
                        LayoutParams.WRAP_CONTENT));
        maximizedScroll.setVerticalScrollBarEnabled(false);
        maximizedScroll.setOverScrollMode(OVER_SCROLL_NEVER);
        attachScrollGuard(maximizedScroll, maximizedHScroll,
                true);
        maximizedScroll.addOnLayoutChangeListener(
                new OnLayoutChangeListener() {
                    @Override public void onLayoutChange(
                            View v, int l, int t, int r, int b,
                            int ol, int ot, int orr, int ob) {
                        if (r - l != orr - ol) {
                            notifyColumns(true);
                        }
                    }
                });
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, 0, 1f);
        params.topMargin = Theme.dp(ctx, 10);
        root.addView(maximizedScroll, params);
        if (maximizedFooter != null) {
            maximizedFooterView =
                    maximizedFooter.createFooter();
            if (maximizedFooterView != null) {
                android.view.ViewParent parent =
                        maximizedFooterView.getParent();
                if (parent instanceof android.view.ViewGroup) {
                    ((android.view.ViewGroup) parent)
                            .removeView(maximizedFooterView);
                }
                LinearLayout.LayoutParams footerParams =
                        new LinearLayout.LayoutParams(
                                LayoutParams.MATCH_PARENT,
                                LayoutParams.WRAP_CONTENT);
                footerParams.topMargin = Theme.dp(ctx, 8);
                root.addView(maximizedFooterView, footerParams);
            }
        }

        maximizedDialog = new Dialog(ctx);
        maximizedDialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        maximizedDialog.setContentView(root);
        maximizedDialog.setOnDismissListener(
                new android.content.DialogInterface.OnDismissListener() {
                    @Override
                    public void onDismiss(android.content.DialogInterface d) {
                        if (maximizedFooterView != null) {
                            android.view.ViewParent parent =
                                    maximizedFooterView.getParent();
                            if (parent instanceof android.view.ViewGroup) {
                                ((android.view.ViewGroup) parent)
                                        .removeView(maximizedFooterView);
                            }
                            if (maximizedFooter != null) {
                                maximizedFooter.footerRemoved(
                                        maximizedFooterView);
                            }
                            maximizedFooterView = null;
                        }
                        maximizedDialog = null;
                        maximizedLogView = null;
                        maximizedScroll = null;
                        maximizedHScroll = null;
                        maxUserTouching = false;
                        maxTouchPointers = 0;
                        maxApplyingRestore = false;
                        cancelResume(true);
                        maxScrollToken++;
                        notifyColumns(false);
                    }
                });
        Window window = maximizedDialog.getWindow();
        if (window != null) {
            window.setLayout(WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT);
            window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(
                    Theme.CODE_BG));
            // Teclado encolhe o log, nunca cobre o rodape
            // (barra de teclas + campo ficam acima dele).
            window.setSoftInputMode(
                    WindowManager.LayoutParams
                            .SOFT_INPUT_ADJUST_RESIZE);
        }
        try {
            maximizedDialog.show();
            // Abrir maximizado e acao do usuario: comeca no
            // fim e segue a partir dai pelas mesmas regras.
            cancelResume(true);
            maxUserTouching = false;
            maxTouchPointers = 0;
            maxFollow = true;
            scheduleScroll(true, true, 0, 0);
            if (terminalInputListener != null
                    && terminalInputEnabled
                    && maximizedLogView != null) {
                focusTerminalView(maximizedLogView);
            }
        } catch (Throwable ignored) {}
    }

    /** Dono do texto limpa a fonte junto (poll nao traz de volta). */
    public void setOnClearListener(Runnable listener) {
        onClearListener = listener;
    }

    /** Limpa o console e avisa o dono pra limpar a fonte. */
    public void clearLog() {
        pendingAppend.setLength(0);
        pendingAnsi.setLength(0);
        ansi.clear();
        cancelResume(false);
        cancelResume(true);
        follow = true;
        maxFollow = true;
        grewWhilePaused = false;
        maxGrewWhilePaused = false;
        savedScrollX = 0;
        savedScrollY = 0;
        maxSavedScrollX = 0;
        maxSavedScrollY = 0;
        setLogText("");
        if (maximizedLogView != null) {
            maximizedLogView.setText(renderLog());
        }
        if (onClearListener != null) onClearListener.run();
    }

    /** Copia o texto puro inteiro (sem escapes). */
    public void copyLog() {
        try {
            ClipboardManager clipboard = (ClipboardManager) getContext()
                    .getSystemService(Context.CLIPBOARD_SERVICE);
            if (clipboard != null) {
                clipboard.setPrimaryClip(
                        ClipData.newPlainText("Opus IDE log", logText));
                OpusNotice.show(getContext(), I18n.t("s_ui_copied"));
            }
        } catch (Throwable ignored) {}
    }

    /**
     * Maquina de estados do follow, por superficie:
     * SEGUINDO --toque--> PAUSADO (print nao move nada)
     * PAUSADO --soltou--> ESPERANDO 2s (fling reagenda:
     * so conta depois que o scroll assenta)
     * ESPERANDO --toque--> PAUSADO (retomada cancelada)
     * ESPERANDO --2s quieto--> SEGUINDO (rola pro fim do
     * log atual, mesmo se ele tinha subido pra ler).
     *
     * O toque e observado no dispatchTouchEvent do
     * container (ConsoleView / root maximizado), nunca
     * em listener de filho: arrastar de lado faz o
     * HorizontalScrollView interceptar e o texto recebe
     * ACTION_CANCEL com o dedo ainda na tela -- listener
     * no filho tratava isso como "soltou", agendava a
     * retomada durante o arrasto lateral e o MOVE nao
     * cancelava o timer (bug da 18.92). No container o
     * gesto inteiro passa: DOWN pausa, UP/CANCEL de
     * verdade (fim do stream) agenda os 2s, e com dedo
     * na tela nenhum timer corre. Observar nao consome:
     * selecao de texto e arrasto seguem normais, clique
     * sem arrastar pausa igual, sem excecao.
     */
    @Override public boolean dispatchTouchEvent(
            MotionEvent event) {
        observeTouch(false, event);
        return super.dispatchTouchEvent(event);
    }

    private void observeTouch(boolean maximized,
            MotionEvent event) {
        int action = event.getActionMasked();
        int pointers = maximized ? maxTouchPointers
                : touchPointers;
        if (action == MotionEvent.ACTION_DOWN) {
            if (!insideLogArea(maximized, event)) return;
            if (maximized) {
                maxTouchPointers = 1;
            } else {
                touchPointers = 1;
            }
            onInteractionStart(maximized);
        } else if (action
                == MotionEvent.ACTION_POINTER_DOWN) {
            if (pointers == 0
                    && !insideLogArea(maximized, event)) {
                return;
            }
            if (maximized) {
                maxTouchPointers = pointers + 1;
            } else {
                touchPointers = pointers + 1;
            }
            onInteractionStart(maximized);
        } else if (action == MotionEvent.ACTION_MOVE) {
            if (pointers == 0) return;
            // Arrastando (vertical ou lateral): pausado e
            // timer nenhum correndo com o dedo na tela.
            cancelResume(maximized);
            if (maximized) {
                maxUserTouching = true;
                maxFollow = false;
            } else {
                userTouching = true;
                follow = false;
            }
        } else if (action
                == MotionEvent.ACTION_POINTER_UP) {
            if (pointers == 0) return;
            pointers--;
            if (maximized) {
                maxTouchPointers = pointers;
            } else {
                touchPointers = pointers;
            }
            if (pointers == 0) onInteractionEnd(maximized);
        } else if (action == MotionEvent.ACTION_UP
                || action == MotionEvent.ACTION_CANCEL) {
            if (pointers == 0) return;
            if (maximized) {
                maxTouchPointers = 0;
            } else {
                touchPointers = 0;
            }
            onInteractionEnd(maximized);
        }
    }

    /** Toque comecou dentro da area de log (nao header). */
    private boolean insideLogArea(boolean maximized,
            MotionEvent event) {
        ScrollView area = maximized ? maximizedScroll : scroll;
        if (area == null || area.getVisibility() != VISIBLE) {
            return false;
        }
        int[] loc = new int[2];
        area.getLocationOnScreen(loc);
        float x = event.getRawX();
        float y = event.getRawY();
        return x >= loc[0] && x < loc[0] + area.getWidth()
                && y >= loc[1]
                && y < loc[1] + area.getHeight();
    }

    private void attachScrollGuard(final ScrollView view,
            final android.widget.HorizontalScrollView hView,
            final boolean maximized) {
        view.setOnScrollChangeListener(
                new OnScrollChangeListener() {
                    @Override public void onScrollChange(View v,
                            int x, int y, int oldX, int oldY) {
                        onScrollMoved(maximized, y, -1);
                    }
                });
        if (hView != null) {
            hView.setOnScrollChangeListener(
                    new OnScrollChangeListener() {
                        @Override public void onScrollChange(View v,
                                int x, int y, int oldX, int oldY) {
                            onScrollMoved(maximized, -1, x);
                        }
                    });
        }
    }

    private void onInteractionStart(boolean maximized) {
        // Toque cancela a retomada agendada: pausa
        // imediata. Scroll pendente de print recheca o
        // follow ao aplicar, entao nao puxa a posicao.
        cancelResume(maximized);
        if (maximized) {
            maxUserTouching = true;
            maxFollow = false;
            maxGrewWhilePaused = false;
        } else {
            userTouching = true;
            follow = false;
            grewWhilePaused = false;
        }
    }

    private void onInteractionEnd(boolean maximized) {
        if (maximized) {
            maxUserTouching = false;
            if (maximizedScroll != null) {
                maxSavedScrollY = maximizedScroll.getScrollY();
            }
            if (maximizedHScroll != null) {
                maxSavedScrollX = maximizedHScroll.getScrollX();
            }
        } else {
            userTouching = false;
            savedScrollY = scroll.getScrollY();
            savedScrollX = hScroll.getScrollX();
        }
        scheduleResume(maximized);
    }

    /**
     * Scroll mudou: guarda a posicao e, se foi o usuario
     * (arrasto/fling por inercia apos soltar), empurra a
     * retomada pra 2s depois do assentamento. Scroll
     * programatico (follow/retomada/restauracao) e
     * ignorado: nao cancela nem reagenda a si mesmo.
     */
    private void onScrollMoved(boolean maximized, int y, int x) {
        // Mudanca X ou Y vale igual: lateral e vertical
        // reagendam os 2s do mesmo jeito. Scroll
        // programatico e o reset de layout pos-setText
        // (restauracao pendente) nao sao interacao: nao
        // atualizam a posicao guardada nem o timer.
        if (maximized) {
            if (maxProgrammaticScroll) return;
            // Restauracao pendente pos-print so ignora o
            // reset de layout (sem dedo/fling). Com interacao
            // real, o movimento e do usuario: guardar e
            // reagendar -- ignorar aqui deixava a posicao
            // guardada velha e o print seguinte restaurava
            // pra cima/travava, principalmente no lateral,
            // onde print continuo mantinha a guarda ligada.
            if (maxApplyingRestore && !maxUserTouching
                    && !maxResumePending) return;
            if (y >= 0) maxSavedScrollY = y;
            if (x >= 0) maxSavedScrollX = x;
            if (maxUserTouching) {
                maxFollow = false;
                cancelResume(true);
            } else if (maxResumePending) {
                scheduleResume(true);
            }
        } else {
            if (programmaticScroll) return;
            if (applyingRestore && !userTouching
                    && !resumePending) return;
            if (y >= 0) savedScrollY = y;
            if (x >= 0) savedScrollX = x;
            if (userTouching) {
                follow = false;
                cancelResume(false);
            } else if (resumePending) {
                scheduleResume(false);
            }
        }
    }

    private void scheduleResume(boolean maximized) {
        if (maximized) {
            maxResumePending = true;
            uiHandler.removeCallbacks(maxResumeRunnable);
            uiHandler.postDelayed(maxResumeRunnable,
                    RESUME_DELAY_MS);
        } else {
            resumePending = true;
            uiHandler.removeCallbacks(resumeRunnable);
            uiHandler.postDelayed(resumeRunnable,
                    RESUME_DELAY_MS);
        }
    }

    private void cancelResume(boolean maximized) {
        if (maximized) {
            maxResumePending = false;
            uiHandler.removeCallbacks(maxResumeRunnable);
        } else {
            resumePending = false;
            uiHandler.removeCallbacks(resumeRunnable);
        }
    }

    /** 2s sem interacao: volta pro fim e segue o log. */
    private void resumeFollow(boolean maximized) {
        if (maximized) {
            maxResumePending = false;
            if (maximizedScroll == null) return;
            // Dedo ainda na tela: nao forca, espera de
            // novo (o UP agenda tambem; isto e a rede).
            if (maxUserTouching || maxTouchPointers > 0) {
                scheduleResume(true);
                return;
            }
            maxFollow = true;
            // Sem print novo enquanto pausado: so religa o
            // follow, sem forcar descer. Print novo depois
            // disso leva pro fim pelo caminho normal.
            if (maxGrewWhilePaused) {
                maxGrewWhilePaused = false;
                scheduleScroll(true, true, maxSavedScrollX,
                        maxSavedScrollY);
            }
        } else {
            resumePending = false;
            if (userTouching || touchPointers > 0) {
                scheduleResume(false);
                return;
            }
            follow = true;
            if (grewWhilePaused) {
                grewWhilePaused = false;
                scheduleScroll(false, true, savedScrollX,
                        savedScrollY);
            }
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        // Sair da tela cancela os timers: nada de rolar
        // view morta nem retomada fantasma ao reanexar.
        cancelResume(false);
        cancelResume(true);
        userTouching = false;
        maxUserTouching = false;
        touchPointers = 0;
        maxTouchPointers = 0;
        applyingRestore = false;
        maxApplyingRestore = false;
        super.onDetachedFromWindow();
    }

    /**
     * Aplica a posicao depois da remontagem do texto:
     * follow (estava no fim antes) vai pro fim novo; sem
     * follow restaura exatamente onde ele lia (setText e
     * layout nao podem resetar). Recheca toque/follow na
     * execucao e roda no post e no layout (altura nova),
     * com token pra toque/print novo cancelar o pendente.
     * Linha de progresso (\\r) passa por aqui igual: sem
     * follow, nao move nada.
     */
    private void scheduleScroll(final boolean maximized,
            final boolean shouldFollow, final int keepX,
            final int keepY) {
        final ScrollView view = maximized ? maximizedScroll : scroll;
        final android.widget.HorizontalScrollView hView =
                maximized ? maximizedHScroll : hScroll;
        if (view == null) return;
        final int token = maximized ? ++maxScrollToken : ++scrollToken;
        // Posicao guardada no agendamento: se o usuario
        // mover depois do print, saved muda e a
        // restauracao usa a posicao nova dele, nao a
        // capturada antes do texto.
        final int savedAtX = maximized ? maxSavedScrollX
                : savedScrollX;
        final int savedAtY = maximized ? maxSavedScrollY
                : savedScrollY;
        if (!shouldFollow) {
            // Ate aplicar, mudanca de scroll e reset de
            // layout pos-setText, nao interacao.
            if (maximized) {
                maxApplyingRestore = true;
            } else {
                applyingRestore = true;
            }
        } else if (maximized) {
            maxApplyingRestore = false;
        } else {
            applyingRestore = false;
        }
        final Runnable apply = new Runnable() {
            @Override public void run() {
                if (maximized) {
                    if (token != maxScrollToken) return;
                    if (shouldFollow && !maxFollow) return;
                } else {
                    if (token != scrollToken) return;
                    if (shouldFollow && !follow) return;
                }
                // Libera a guarda so depois do layout
                // pos-setText assentar: limpar ja aqui
                // deixaria o reset de layout atualizar a
                // posicao guardada entre post e layout.
                if (!shouldFollow) {
                    uiHandler.postDelayed(new Runnable() {
                        @Override public void run() {
                            if (maximized) {
                                if (token == maxScrollToken) {
                                    maxApplyingRestore = false;
                                }
                            } else if (token == scrollToken) {
                                applyingRestore = false;
                            }
                        }
                    }, 80);
                }
                // Pausado/esperando (dedo na tela ou fling
                // assentando) print novo nao move X nem Y:
                // restaura onde ele estava lendo, corrigindo
                // o reset que o setText/layout fez. Sem o
                // retorno antecipado antigo, que deixava o
                // X resetado durante a espera.
                // Marcado como programatico: o onScrollChange
                // daqui nao e interacao do usuario.
                if (maximized) {
                    maxProgrammaticScroll = true;
                } else {
                    programmaticScroll = true;
                }
                try {
                    if (shouldFollow) {
                        view.scrollTo(view.getScrollX(),
                                maxScrollY(view));
                    } else {
                        int nowSavedX = maximized
                                ? maxSavedScrollX : savedScrollX;
                        int nowSavedY = maximized
                                ? maxSavedScrollY : savedScrollY;
                        int restoreX = nowSavedX != savedAtX
                                ? nowSavedX : keepX;
                        int restoreY = nowSavedY != savedAtY
                                ? nowSavedY : keepY;
                        view.scrollTo(view.getScrollX(),
                                restoreY);
                        if (hView != null) hView.scrollTo(
                                restoreX, hView.getScrollY());
                    }
                } finally {
                    if (maximized) {
                        maxProgrammaticScroll = false;
                    } else {
                        programmaticScroll = false;
                    }
                }
            }
        };
        view.post(apply);
        view.getViewTreeObserver().addOnGlobalLayoutListener(
                new android.view.ViewTreeObserver
                        .OnGlobalLayoutListener() {
                    @Override public void onGlobalLayout() {
                        view.getViewTreeObserver()
                                .removeOnGlobalLayoutListener(this);
                        apply.run();
                    }
                });
    }

    private static int maxScrollY(ScrollView view) {
        if (view == null) return 0;
        View child = view.getChildAt(0);
        if (child == null) return 0;
        int max = child.getHeight() + view.getPaddingTop()
                + view.getPaddingBottom() - view.getHeight();
        return Math.max(0, max);
    }



    @Override
    public void applyTheme() {
        // tagBackground no construtor chama applyTheme antes de
        // logView existir (Theme.Aware via Ui.applyStyle): sem a
        // guarda, abrir a aba Build fechava a IDE com NPE.
        if (logView == null) return;
        Ui.Style style = UiStyle.styleOf(this);
        style.bgRole = Theme.ROLE_CODE_BG;
        style.radiusDp = 16;
        style.strokeRole = Theme.ROLE_CODE_BG;
        setBackground(UiStyle.bgStroke(getContext(), Theme.CODE_BG, 16, Theme.CODE_BG));
        // Troca de tema recolore sem resetar a leitura.
        int keepY = scroll.getScrollY();
        int keepX = hScroll.getScrollX();
        logView.setText(renderLog());
        // Recolorir nao e print novo: restaura onde estava,
        // nunca forca o fim.
        scheduleScroll(false, false, keepX, keepY);
        if (maximizedLogView != null && maximizedScroll != null) {
            int maxKeepY = maximizedScroll.getScrollY();
            int maxKeepX = maximizedHScroll == null
                    ? 0 : maximizedHScroll.getScrollX();
            maximizedLogView.setText(renderLog());
            scheduleScroll(true, false, maxKeepX, maxKeepY);
        }
    }

    // ConsoleTerminalTextView.Host: estado vivo do console.
    @Override public TerminalInputListener terminalInputListener() {
        return terminalInputListener;
    }
    @Override public boolean terminalInputEnabled() {
        return terminalInputEnabled;
    }
    @Override public boolean ansiMode() { return ansiMode; }
    @Override public ScaleGestureDetector scaleDetector() {
        return scaleDetector;
    }
    @Override public boolean pinching() { return pinching; }
    @Override public void setPinching(boolean value) {
        pinching = value;
    }
    @Override public void focusTerminal(TextView view) {
        // (corpo original abaixo, via focusTerminalView)
        focusTerminalView(view);
    }
}
