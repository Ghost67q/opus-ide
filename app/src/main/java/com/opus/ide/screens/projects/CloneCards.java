package com.opus.ide.screens.projects;

import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.opus.ide.core.CloneJobs;
import com.opus.ide.screens.editor.IconPreviewView;
import com.opus.ui.components.OpusProgress;
import com.opus.ui.core.I18n;
import com.opus.ui.core.UiButtons;
import com.opus.ui.core.UiLayout;
import com.opus.ui.core.UiRows;
import com.opus.ui.core.UiText;
import com.opus.ui.theme.Theme;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Cards de clone no topo da lista de projetos.
 *
 * Um card por job do CloneJobs, atualizado no lugar: o tick
 * de progresso mexe só nas views do card, sem reconstruir a
 * lista de projetos. Atualizações coalescem em ~200ms.
 */
public final class CloneCards {

    private static final long THROTTLE_MS = 200;

    private final ProjectsScreen host;
    private final LinearLayout box;
    private final Map<Long, CardViews> cards =
            new HashMap<Long, CardViews>();
    private final Handler main = new Handler(Looper.getMainLooper());
    private boolean scheduled;
    private long lastUpdateAt;

    private final Runnable updateRunnable = new Runnable() {
        @Override public void run() {
            scheduled = false;
            updateNow();
        }
    };

    CloneCards(ProjectsScreen host, LinearLayout box) {
        this.host = host;
        this.box = box;
    }

    /** Agenda uma atualização coalescida (tick de progresso). */
    void scheduleUpdate() {
        if (scheduled) return;
        long wait = THROTTLE_MS
                - (System.currentTimeMillis() - lastUpdateAt);
        scheduled = true;
        main.postDelayed(updateRunnable, Math.max(0, wait));
    }

    /** Sincroniza os cards com a fila agora (thread principal). */
    void updateNow() {
        lastUpdateAt = System.currentTimeMillis();
        List<CloneJobs.Job> jobs = CloneJobs.jobs();
        Set<Long> alive = new HashSet<Long>();
        for (CloneJobs.Job job : jobs) alive.add(job.id);

        // Card de job que saiu da fila (pronto ou cancelado) some.
        for (Long id : new HashSet<Long>(cards.keySet())) {
            if (alive.contains(id)) continue;
            CardViews views = cards.remove(id);
            box.removeView(views.card);
            box.removeView(views.spacer);
        }

        for (int i = 0; i < jobs.size(); i++) {
            CloneJobs.Job job = jobs.get(i);
            CardViews views = cards.get(job.id);
            if (views == null) {
                views = buildCard(job);
                cards.put(job.id, views);
                // Card + respiro, na posição da fila.
                box.addView(views.spacer, i * 2);
                box.addView(views.card, i * 2);
            }
            bind(views, job);
        }
        box.setVisibility(jobs.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private CardViews buildCard(final CloneJobs.Job job) {
        final CardViews views = new CardViews();
        LinearLayout card = UiRows.card(host.activity);
        UiLayout.padding(host.activity, card, 14, 12, 14, 12);
        views.card = card;
        views.spacer = UiLayout.spacer(host.activity, 8);

        LinearLayout titleRow = UiLayout.row(host.activity);
        views.icon = new IconPreviewView(host.activity);
        int iconSize = Theme.dp(host.activity, 44);
        views.icon.setLayoutParams(UiLayout.lp(iconSize, iconSize));
        views.icon.setContentDescription(I18n.t("s23"));
        titleRow.addView(views.icon);

        LinearLayout texts = UiLayout.column(host.activity);
        views.name = UiText.text(host.activity, job.name, 16,
                Theme.TEXT, true);
        views.name.setSingleLine(true);
        views.name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        texts.addView(views.name);
        views.phase = UiText.caption(host.activity, "");
        views.phase.setSingleLine(true);
        views.phase.setEllipsize(android.text.TextUtils.TruncateAt.END);
        texts.addView(views.phase);
        LinearLayout.LayoutParams textParams = UiLayout.weight(1);
        UiLayout.withMargins(host.activity, textParams, 12, 0, 0, 0);
        titleRow.addView(texts, textParams);
        card.addView(titleRow);
        card.addView(UiLayout.spacer(host.activity, 10));

        views.progress = new OpusProgress(host.activity);
        views.progress.setPercent(-1);
        card.addView(views.progress, UiLayout.matchWrap());

        views.error = UiText.muted(host.activity, "");
        views.error.setTextColor(Theme.DANGER);
        views.error.setVisibility(View.GONE);
        card.addView(views.error, UiLayout.matchWrap());
        card.addView(UiLayout.spacer(host.activity, 10));

        LinearLayout buttons = UiLayout.row(host.activity);
        views.cancel = UiButtons.ghost(host.activity,
                I18n.t("s_clone_cancel"), new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        CloneJobs.cancel(job.id);
                        updateNow();
                    }
                });
        host.cardFactory.compactActionButton(views.cancel);
        buttons.addView(views.cancel, UiLayout.weight(1));

        views.retry = UiButtons.primary(host.activity,
                I18n.t("s_clone_retry"), new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        CloneJobs.retry(host.activity, job.id);
                        updateNow();
                    }
                });
        host.cardFactory.compactActionButton(views.retry);
        views.retry.setVisibility(View.GONE);
        buttons.addView(views.retry, UiLayout.weight(1));

        views.remove = UiButtons.ghost(host.activity,
                I18n.t("s_clone_remove"), new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        CloneJobs.remove(job.id);
                        updateNow();
                    }
                });
        host.cardFactory.compactActionButton(views.remove);
        views.remove.setVisibility(View.GONE);
        LinearLayout.LayoutParams removeParams = UiLayout.weight(1);
        UiLayout.withMargins(host.activity, removeParams, 8, 0, 0, 0);
        buttons.addView(views.remove, removeParams);
        card.addView(buttons, UiLayout.matchWrap());
        return views;
    }

    /** Atualiza só as views do card com o estado do job. */
    private void bind(CardViews views, CloneJobs.Job job) {
        if (!job.name.equals(views.shownName)) {
            views.shownName = job.name;
            views.name.setText(job.name);
            views.icon.setFallbackLetter(job.name);
        }
        if (job.icon != views.shownIcon) {
            views.shownIcon = job.icon;
            // Ícone real dos metadados; sem ele, letra do tema.
            views.icon.setIcon(null, job.icon);
        }

        boolean failed = job.state == CloneJobs.STATE_FAILED;
        String phaseLine;
        if (failed) {
            phaseLine = I18n.t("s_clone_failed");
        } else if (job.cancelling) {
            phaseLine = I18n.t("s_clone_cancelling");
        } else {
            phaseLine = CloneJobs.phaseLabel(job.phase);
            if (job.percent >= 0) {
                phaseLine += " · " + job.percent + "%";
            }
            if (!job.detail.isEmpty()) {
                phaseLine += " · " + job.detail;
            }
        }
        if (!phaseLine.equals(views.shownPhase)) {
            views.shownPhase = phaseLine;
            views.phase.setText(phaseLine);
        }

        views.progress.setVisibility(failed ? View.GONE : View.VISIBLE);
        if (!failed) {
            views.progress.setPercent(job.percent < 0
                    ? -1f : job.percent / 100f);
        }
        views.error.setVisibility(failed ? View.VISIBLE : View.GONE);
        if (failed && job.error != null
                && !job.error.equals(views.shownError)) {
            views.shownError = job.error;
            views.error.setText(job.error);
        }
        views.cancel.setVisibility(failed ? View.GONE : View.VISIBLE);
        views.cancel.setEnabled(!job.cancelling);
        views.retry.setVisibility(failed ? View.VISIBLE : View.GONE);
        views.remove.setVisibility(failed ? View.VISIBLE : View.GONE);
    }

    private static final class CardViews {
        LinearLayout card;
        View spacer;
        IconPreviewView icon;
        TextView name;
        TextView phase;
        TextView error;
        OpusProgress progress;
        Button cancel;
        Button retry;
        Button remove;
        String shownName;
        String shownPhase;
        String shownError;
        Bitmap shownIcon;
    }
}
