package com.opus.ide.screens.project;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.GradientDrawable;
import android.os.Debug;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.opus.ui.core.I18n;
import com.opus.ui.core.Ui;
import com.opus.ui.components.OpusToggle;
import com.opus.ui.core.UiLayout;
import com.opus.ui.core.UiRows;
import com.opus.ui.core.UiStyle;
import com.opus.ui.core.UiText;
import com.opus.ui.theme.Theme;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Card do diagnostico do preview: grade de metricas,
 * historico (sparkline), memoria e gargalos. Coleta e
 * historico vivem no PreviewDiagnostics; aqui so a
 * apresentacao, mesmos textos e medidas.
 */
final class PreviewDiagnosticsCard {

    private final PreviewDiagnostics owner;
    // Views do card (quando aberto)
    private TextView statusLine;
    private TextView fpsLine;
    private TextView frameLine;
    private TextView memLine;
    private TextView nativeLine;
    private TextView threadsLine;
    private TextView viewsLine;
    private TextView startupLine;
    private TextView uptimeLine;
    private LinearLayout hintsBox;
    private final List<TextView> hintViews =
            new ArrayList<TextView>();
    private TextView extraLine;
    private TextView jankLine;
    private TextView pssLine;
    private OpusToggle internetToggle;
    private TextView internetNote;
    private LinearLayout logBox;
    private final List<TextView> logViews =
            new ArrayList<TextView>();
    private TextView logEmpty;
    private String lastLogKey = "";
    private long lastPssAt;
    private View memFill;
    private View memRest;
    private Sparkline sparkline;

    PreviewDiagnosticsCard(PreviewDiagnostics owner) {
        this.owner = owner;
    }

/** Card de diagnóstico, montado a cada abertura.
     *  Hierarquia: estado + FPS em destaque, métricas em
     *  grade de 2 colunas (rótulo em cima, valor tabular
     *  de uma linha embaixo — número nunca quebra no
     *  meio nem espreme o rótulo) e gargalos em blocos
     *  separados com quebra limpa. Largura fixa do
     *  hospedeiro (300dp) vale retrato e paisagem; altura
     *  tem teto rolável no hospedeiro. */
    View buildCard(Context ctx) {
        LinearLayout card = UiLayout.column(ctx);
        UiLayout.padding(ctx, card, 16, 14, 16, 14);
        // Sem fundo proprio: a moldura arredondada fixa
        // e do holder rolavel (PreviewFloatingScrollView);
        // aqui so o conteudo que se mexe dentro dela.

        LinearLayout titleRow = UiLayout.row(ctx);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = UiText.text(ctx, I18n.t("s_tx_app_3"), 16,
                Theme.TEXT, true);
        singleLine(title);
        titleRow.addView(title, UiLayout.weight(1));
        statusLine = UiText.text(ctx, "", 12, Theme.SUCCESS, true);
        singleLine(statusLine);
        UiLayout.padding(ctx, statusLine, 9, 4, 9, 4);
        Ui.Style pill = UiStyle.styleOf(statusLine);
        pill.bgRole = Theme.ROLE_SURFACE_2;
        pill.radiusDp = 999;
        UiStyle.applyStyle(statusLine);
        titleRow.addView(statusLine);
        card.addView(titleRow, UiLayout.matchWrap());

        card.addView(UiLayout.spacer(ctx, 6));
        card.addView(wrapClean(UiText.caption(ctx,
                owner.source.contextLine())), UiLayout.matchWrap());
        card.addView(UiLayout.spacer(ctx, 3));
        card.addView(wrapClean(UiText.caption(ctx,
                owner.source.noteLine())), UiLayout.matchWrap());
        extraLine = wrapClean(UiText.caption(ctx, ""));
        extraLine.setVisibility(View.GONE);
        LinearLayout.LayoutParams extraParams = UiLayout.matchWrap();
        UiLayout.withMargins(ctx, extraParams, 0, 3, 0, 0);
        card.addView(extraLine, extraParams);
        card.addView(UiLayout.spacer(ctx, 12));

        // FPS em destaque + histórico.
        TextView fpsLabel = UiText.caption(ctx, I18n.t("s_tx_app_28"));
        singleLine(fpsLabel);
        card.addView(fpsLabel, UiLayout.matchWrap());
        fpsLine = UiText.text(ctx, "—", 30, Theme.TEXT, true);
        tabular(fpsLine);
        card.addView(fpsLine, UiLayout.matchWrap());
        card.addView(UiLayout.spacer(ctx, 6));
        LinearLayout sparkBox = UiLayout.column(ctx);
        UiLayout.padding(ctx, sparkBox, 10, 8, 10, 8);
        Ui.Style sparkStyle = UiStyle.styleOf(sparkBox);
        sparkStyle.bgRole = Theme.ROLE_SURFACE_2;
        sparkStyle.radiusDp = 14;
        UiStyle.applyStyle(sparkBox);
        sparkline = new Sparkline(ctx);
        sparkBox.addView(sparkline, UiLayout.lp(
                LinearLayout.LayoutParams.MATCH_PARENT,
                Theme.dp(ctx, 48)));
        card.addView(sparkBox, UiLayout.matchWrap());
        card.addView(UiLayout.spacer(ctx, 4));
        TextView sparkCaption = UiText.caption(ctx, I18n.t("s_tx_app_4"));
        singleLine(sparkCaption);
        card.addView(sparkCaption, UiLayout.matchWrap());
        card.addView(UiLayout.spacer(ctx, 12));

        // Grade de métricas: valor longo ocupa a linha toda.
        frameLine = gridRow(ctx, card, I18n.t("s_tx_app_5"));
        card.addView(UiLayout.spacer(ctx, 8));
        memLine = gridRow(ctx, card, I18n.t("s_debug_mem"));
        // Barra de uso do heap, colada na célula de memória.
        LinearLayout bar = UiLayout.row(ctx);
        memFill = new View(ctx);
        memFill.setBackground(barDrawable(Theme.ACCENT));
        memRest = new View(ctx);
        memRest.setBackground(barDrawable(Theme.SURFACE_3));
        bar.addView(memFill, new LinearLayout.LayoutParams(
                0, Theme.dp(ctx, 8), 1f));
        bar.addView(memRest, new LinearLayout.LayoutParams(
                0, Theme.dp(ctx, 8), 99f));
        LinearLayout.LayoutParams barParams = UiLayout.matchWrap();
        UiLayout.withMargins(ctx, barParams, 2, 6, 2, 0);
        card.addView(bar, barParams);
        card.addView(UiLayout.spacer(ctx, 8));
        TextView[] pair = gridPair(ctx, card, I18n.t("s_tx_app_6"),
                I18n.t("s_debug_threads"));
        nativeLine = pair[0];
        threadsLine = pair[1];
        card.addView(UiLayout.spacer(ctx, 8));
        pair = gridPair(ctx, card, I18n.t("s_tx_app_7"),
                I18n.t("s_diag_opened"));
        viewsLine = pair[0];
        startupLine = pair[1];
        card.addView(UiLayout.spacer(ctx, 8));
        uptimeLine = gridRow(ctx, card, I18n.t("s_diag_running"));
        card.addView(UiLayout.spacer(ctx, 8));
        pair = gridPair(ctx, card, I18n.t("s_diag_jank"),
                I18n.t("s_diag_pss"));
        jankLine = pair[0];
        pssLine = pair[1];

        // Internet ao vivo: mesmo toggle do Ambiente
        // virtual, valendo na sessao rodando.
        card.addView(UiLayout.spacer(ctx, 14));
        LinearLayout internetRow = UiLayout.row(ctx);
        internetRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout internetTexts = UiLayout.column(ctx);
        TextView internetTitle = UiText.text(ctx,
                I18n.t("s_build_virtual_internet"), 15,
                Theme.TEXT, true);
        singleLine(internetTitle);
        internetTexts.addView(internetTitle,
                UiLayout.matchWrap());
        TextView internetSub = UiText.caption(ctx,
                I18n.t("s_diag_internet_sub"));
        singleLine(internetSub);
        internetTexts.addView(internetSub,
                UiLayout.matchWrap());
        internetRow.addView(internetTexts, UiLayout.weight(1));
        internetToggle = UiRows.toggle(ctx,
                owner.source.internetAllowed(),
                new UiRows.ToggleListener() {
                    @Override public void onToggle(
                            boolean value) {
                        owner.source.setInternetAllowed(value);
                        refreshCard();
                    }
                });
        internetToggle.setContentDescription(
                I18n.t("s_build_virtual_internet"));
        internetRow.addView(internetToggle);
        card.addView(internetRow, UiLayout.matchWrap());
        internetNote = UiText.caption(ctx, "");
        singleLine(internetNote);
        card.addView(internetNote, UiLayout.matchWrap());

        // Mini log: ultimos prints do app (opus-debug).
        card.addView(UiLayout.spacer(ctx, 14));
        TextView logTitle = UiText.text(ctx,
                I18n.t("s_diag_log"), 13, Theme.TEXT, true);
        singleLine(logTitle);
        card.addView(logTitle, UiLayout.matchWrap());
        card.addView(UiLayout.spacer(ctx, 6));
        LinearLayout logFrame = UiLayout.column(ctx);
        UiLayout.padding(ctx, logFrame, 11, 9, 11, 9);
        Ui.Style logStyle = UiStyle.styleOf(logFrame);
        logStyle.bgRole = Theme.ROLE_SURFACE_2;
        logStyle.radiusDp = 12;
        UiStyle.applyStyle(logFrame);
        logBox = UiLayout.column(ctx);
        logViews.clear();
        lastLogKey = "";
        logFrame.addView(logBox, UiLayout.matchWrap());
        logEmpty = UiText.caption(ctx,
                I18n.t("s_diag_log_empty"));
        singleLine(logEmpty);
        logFrame.addView(logEmpty, UiLayout.matchWrap());
        card.addView(logFrame, UiLayout.matchWrap());

        card.addView(UiLayout.spacer(ctx, 14));
        TextView hintsTitle = UiText.text(ctx, I18n.t("s_tx_app_9"), 13,
                Theme.TEXT, true);
        singleLine(hintsTitle);
        card.addView(hintsTitle, UiLayout.matchWrap());
        card.addView(UiLayout.spacer(ctx, 6));
        hintsBox = UiLayout.column(ctx);
        hintViews.clear();
        card.addView(hintsBox, UiLayout.matchWrap());
        refreshCard();
        return card;
    }

    /** Uma célula da grade; devolve o valor. */
    TextView gridRow(Context ctx, LinearLayout card,
                             String label) {
        Cell cell = metricCell(ctx, label);
        card.addView(cell.box, UiLayout.matchWrap());
        return cell.value;
    }

    /** Duas células lado a lado com respiro fixo. */
    TextView[] gridPair(Context ctx, LinearLayout card,
                                String leftLabel, String rightLabel) {
        LinearLayout row = UiLayout.row(ctx);
        Cell left = metricCell(ctx, leftLabel);
        Cell right = metricCell(ctx, rightLabel);
        row.addView(left.box, UiLayout.weight(1));
        View gap = new View(ctx);
        row.addView(gap, UiLayout.lp(Theme.dp(ctx, 8), 1));
        row.addView(right.box, UiLayout.weight(1));
        card.addView(row, UiLayout.matchWrap());
        return new TextView[]{left.value, right.value};
    }

    static final class Cell {
        final LinearLayout box;
        final TextView value;
        Cell(LinearLayout box, TextView value) {
            this.box = box;
            this.value = value;
        }
    }

    Cell metricCell(Context ctx, String label) {
        LinearLayout box = UiLayout.column(ctx);
        UiLayout.padding(ctx, box, 11, 9, 11, 9);
        Ui.Style style = UiStyle.styleOf(box);
        style.bgRole = Theme.ROLE_SURFACE_2;
        style.radiusDp = 14;
        UiStyle.applyStyle(box);
        TextView labelView = UiText.caption(ctx, label);
        singleLine(labelView);
        box.addView(labelView, UiLayout.matchWrap());
        box.addView(UiLayout.spacer(ctx, 2));
        TextView value = UiText.text(ctx, "—", 15, Theme.TEXT, true);
        tabular(value);
        box.addView(value, UiLayout.matchWrap());
        return new Cell(box, value);
    }

    /** Valor: uma linha, dígito tabular, corta com
     *  reticências em vez de quebrar no meio. */
    static void tabular(TextView view) {
        singleLine(view);
        view.setFontFeatureSettings("tnum");
    }

    static void singleLine(TextView view) {
        view.setSingleLine(true);
        view.setEllipsize(TextUtils.TruncateAt.END);
    }

    /** Texto longo: quebra limpa entre palavras, com
     *  respiro de linha, sem estourar a largura. */
    static TextView wrapClean(TextView view) {
        view.setSingleLine(false);
        view.setEllipsize(null);
        view.setLineSpacing(0, 1.3f);
        return view;
    }

    GradientDrawable barDrawable(int color) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(999f);
        return drawable;
    }


    int countViews(View view) {
        if (view == null) return 0;
        int count = 1;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                count += countViews(group.getChildAt(i));
            }
        }
        return count;
    }

    String formatDuration(long ms) {
        long seconds = ms / 1000;
        return String.format(Locale.US, "%d:%02d",
                seconds / 60, seconds % 60);
    }

    void refreshCard() {
        if (fpsLine == null) return;
        float fps = owner.currentFps();
        float avg = 0f;
        float max = 0f;
        for (Float ms : owner.frameMs) {
            avg += ms;
            if (ms > max) max = ms;
        }
        if (!owner.frameMs.isEmpty()) avg /= owner.frameMs.size();
        float jankPct = owner.totalFrames == 0 ? 0f
                : owner.jankFrames * 100f / owner.totalFrames;

        Runtime runtime = Runtime.getRuntime();
        long used = runtime.totalMemory() - runtime.freeMemory();
        long maxHeap = runtime.maxMemory();
        float heapPct = maxHeap == 0 ? 0f : used * 100f / maxHeap;
        long nativeBytes = Debug.getNativeHeapAllocatedSize();
        int threads = Thread.activeCount();
        int views = countViews(owner.source.decor());
        long startedAt = owner.source.startedAtMs();
        long uptime = startedAt == 0 ? 0
                : System.currentTimeMillis() - startedAt;
        long startup = owner.source.startupMs();
        if (extraLine != null) {
            String extra = owner.source.extraLine();
            extraLine.setText(extra == null ? "" : extra);
            extraLine.setVisibility(extra == null
                    || extra.isEmpty()
                    ? View.GONE : View.VISIBLE);
        }

        fpsLine.setText(String.format(Locale.US, "%.0f", fps));
        frameLine.setText(String.format(Locale.US,
                I18n.t("s_tx_app_10"), avg, max));
        memLine.setText(String.format(Locale.US,
                "%.0f / %.0f MB · %.0f%%",
                used / 1048576f, maxHeap / 1048576f, heapPct));
        if (memFill != null && memRest != null) {
            float fill = Math.max(1f, Math.min(99f, heapPct));
            memFill.setLayoutParams(new LinearLayout.LayoutParams(
                    0, memFill.getLayoutParams().height, fill));
            memRest.setLayoutParams(new LinearLayout.LayoutParams(
                    0, memRest.getLayoutParams().height, 100f - fill));
            memFill.setBackground(barDrawable(heapPct > 80f
                    ? Theme.DANGER : heapPct > 60f
                            ? Theme.WARNING : Theme.ACCENT));
        }
        nativeLine.setText(String.format(Locale.US, "%.0f MB",
                nativeBytes / 1048576f));
        threadsLine.setText(String.valueOf(threads));
        viewsLine.setText(String.valueOf(views));
        startupLine.setText(startedAt == 0 ? I18n.t("s_tx_app_11")
                : startup >= 1000
                        ? String.format(Locale.US, "%.1f s",
                                startup / 1000f)
                        : startup + " ms");
        uptimeLine.setText(startedAt == 0 ? "—"
                : formatDuration(uptime));
        if (jankLine != null) {
            jankLine.setText(String.format(Locale.US,
                    "%.0f%% · %d", jankPct,
                    owner.jankFrames));
        }
        // PSS le /proc: 1x a cada 2 s basta.
        long nowMs = System.currentTimeMillis();
        if (pssLine != null && nowMs - lastPssAt >= 2000) {
            lastPssAt = nowMs;
            try {
                pssLine.setText(String.format(Locale.US,
                        "%.0f MB",
                        Debug.getPss() / 1024f));
            } catch (Throwable ignored) {}
        }
        if (internetToggle != null) {
            boolean allowed = owner.source
                    .internetAllowed();
            if (internetToggle.isChecked() != allowed) {
                internetToggle.setCheckedSilently(allowed);
            }
            if (internetNote != null) {
                internetNote.setText(owner.source
                        .networkGuardActive()
                        ? I18n.t("s_diag_guard_active")
                        : I18n.t("s_diag_guard_unavailable"));
            }
        }
        renderMiniLog();

        List<String> hints = new ArrayList<String>();
        int worst = 0; // 0 ok, 1 atenção, 2 problema
        if (fps > 0 && fps < 25f) {
            hints.add(I18n.t("s_tx_app_14"));
            worst = 2;
        } else if (fps > 0 && fps < 45f) {
            hints.add(I18n.t("s_tx_app_15"));
            worst = Math.max(worst, 1);
        }
        if (jankPct > 10f) {
            hints.add(String.format(Locale.US,
                    I18n.t("s_tx_app_16"),
                    jankPct));
            worst = Math.max(worst, 1);
        }
        if (max > 100f) {
            hints.add(String.format(Locale.US,
                    I18n.t("s_tx_app_17"), max));
            worst = Math.max(worst, 1);
        }
        if (heapPct > 80f) {
            hints.add(I18n.t("s_tx_app_18"));
            worst = 2;
        } else if (heapPct > 60f) {
            hints.add(I18n.t("s_tx_app_19"));
            worst = Math.max(worst, 1);
        }
        if (views > 800) {
            hints.add(I18n.t("s_tx_app_20") + views
                    + I18n.t("s_tx_app_21"));
            worst = Math.max(worst, 1);
        }
        if (threads > 60) {
            hints.add(I18n.t("s_tx_app_22") + threads + ").");
            worst = Math.max(worst, 1);
        }
        if (startup > 3000) {
            hints.add(I18n.t("s_tx_app_23"));
            worst = Math.max(worst, 1);
        }
        if (hints.isEmpty()) {
            hints.add(I18n.t("s_tx_app_24"));
        }
        renderHints(hints);
        statusLine.setText(worst == 2 ? I18n.t("s_tx_app_25")
                : worst == 1 ? I18n.t("s_tx_app_26") : I18n.t("s_tx_app_27"));
        statusLine.setTextColor(worst == 2 ? Theme.DANGER
                : worst == 1 ? Theme.WARNING : Theme.SUCCESS);
        if (sparkline != null) sparkline.invalidate();
    }

    /** Mini log ao vivo: ultimas 8 linhas de print do
     *  app, reaproveitando views; so redesenha quando a
     *  cauda muda (refresh de 500 ms nao pisca). */
    void renderMiniLog() {
        if (logBox == null) return;
        List<String> lines;
        try {
            lines = owner.source.recentLogLines();
        } catch (Throwable e) {
            lines = java.util.Collections.emptyList();
        }
        if (lines == null) {
            lines = java.util.Collections.emptyList();
        }
        int from = Math.max(0, lines.size() - 8);
        List<String> tail = lines.subList(from,
                lines.size());
        String key = tail.size() + "|"
                + (tail.isEmpty() ? ""
                        : tail.get(tail.size() - 1));
        if (key.equals(lastLogKey)) return;
        lastLogKey = key;
        Context ctx = logBox.getContext();
        while (logViews.size() < tail.size()) {
            TextView line = UiText.mono(ctx, "", 11,
                    Theme.MUTED);
            singleLine(line);
            logBox.addView(line, UiLayout.matchWrap());
            logViews.add(line);
        }
        for (int i = 0; i < logViews.size(); i++) {
            TextView line = logViews.get(i);
            boolean used = i < tail.size();
            line.setVisibility(used
                    ? View.VISIBLE : View.GONE);
            if (used) line.setText(tail.get(i));
        }
        if (logEmpty != null) {
            logEmpty.setVisibility(tail.isEmpty()
                    ? View.VISIBLE : View.GONE);
        }
    }

    /** Um bloco por gargalo, reaproveitando as views:
     *  quebra limpa dentro do bloco, respiro entre eles,
     *  nada de bloco único com \\n apertado. */
    void renderHints(List<String> hints) {
        if (hintsBox == null) return;
        Context ctx = hintsBox.getContext();
        while (hintViews.size() < hints.size()) {
            if (!hintViews.isEmpty()) {
                hintsBox.addView(UiLayout.spacer(ctx, 6));
            }
            TextView hint = wrapClean(UiText.muted(ctx, ""));
            UiLayout.padding(ctx, hint, 11, 9, 11, 9);
            Ui.Style style = UiStyle.styleOf(hint);
            style.bgRole = Theme.ROLE_SURFACE_2;
            style.radiusDp = 12;
            UiStyle.applyStyle(hint);
            hintsBox.addView(hint, UiLayout.matchWrap());
            hintViews.add(hint);
        }
        for (int i = 0; i < hintViews.size(); i++) {
            TextView hint = hintViews.get(i);
            boolean used = i < hints.size();
            hint.setVisibility(used ? View.VISIBLE : View.GONE);
            if (used) hint.setText(hints.get(i));
        }
        // Espaçadores entre blocos somem junto com o
        // bloco seguinte quando a lista encolhe.
        for (int i = 0; i < hintsBox.getChildCount(); i++) {
            View child = hintsBox.getChildAt(i);
            if (child instanceof TextView) continue;
            boolean nextUsed = i + 1 < hintsBox.getChildCount()
                    && hintsBox.getChildAt(i + 1).getVisibility()
                            == View.VISIBLE;
            child.setVisibility(nextUsed
                    ? View.VISIBLE : View.GONE);
        }
    }

    /** Gráfico simples do histórico de FPS (linha de 60). */
    final class Sparkline extends View {
        private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint guide = new Paint(Paint.ANTI_ALIAS_FLAG);

        Sparkline(Context ctx) {
            super(ctx);
            line.setColor(Theme.ACCENT);
            line.setStrokeWidth(Theme.dp(ctx, 2));
            line.setStyle(Paint.Style.STROKE);
            guide.setColor(Theme.SURFACE_3);
            guide.setStrokeWidth(1f);
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float width = getWidth();
            float height = getHeight();
            if (width <= 0 || height <= 0) return;
            float top = height * (1f - 60f / 75f);
            canvas.drawLine(0, top, width, top, guide);
            if (owner.fpsHistory.size() < 2) return;
            float stepX = width / 119f;
            float prevX = width - stepX * (owner.fpsHistory.size() - 1);
            float prevY = y(owner.fpsHistory.get(0), height);
            for (int i = 1; i < owner.fpsHistory.size(); i++) {
                float x = width - stepX * (owner.fpsHistory.size() - 1 - i);
                float y = y(owner.fpsHistory.get(i), height);
                canvas.drawLine(prevX, prevY, x, y, line);
                prevX = x;
                prevY = y;
            }
        }

        private float y(float fps, float height) {
            float clamped = Math.max(0f, Math.min(75f, fps));
            return height * (1f - clamped / 75f);
        }
    }
}
