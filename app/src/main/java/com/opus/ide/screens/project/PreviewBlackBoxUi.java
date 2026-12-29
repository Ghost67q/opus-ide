package com.opus.ide.screens.project;

import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import com.opus.ui.core.I18n;
import com.opus.ui.components.Dialogs;
import com.opus.ui.theme.Theme;
import java.io.File;
import com.opus.ui.core.UiStyle;
import com.opus.ui.core.UiLayout;
import com.opus.ui.core.UiText;
import com.opus.ui.core.UiButtons;
import com.opus.ui.core.UiRows;

/**
 * Caixa-preta na tela: card quieto so da morte sem FIM,
 * recuperacao ao abrir o projeto e sheet/dialog com o
 * log completo (copiar/deletar). Estado e campos do card
 * vivem na aba (fachada); corpo movido sem mudar textos
 * nem quando aparece.
 */
final class PreviewBlackBoxUi {

    private final ProjectExecutionTab owner;

    PreviewBlackBoxUi(ProjectExecutionTab owner) {
        this.owner = owner;
    }

    /** Chave da caixa-preta do projeto atual (cacheada:
     *  sandboxKey calcula SHA) + pasta do projeto, de
     *  onde sai o arquivo legivel
     *  (<projeto>/.opus/preview-blackbox.log, fora de
     *  Download) e o nome pro fallback em OpusProjects. */
    String blackBoxKey() {
        if (owner.project == null) return "";
        String path = owner.project.dir.getAbsolutePath();
        if (path.equals(owner.blackBoxKeyPath)
                && owner.blackBoxKeyValue != null) {
            return owner.blackBoxKeyValue;
        }
        owner.blackBoxKeyPath = path;
        owner.blackBoxKeyValue = owner.previewKeys.sandboxKey();
        com.opus.engine.sandbox.SandboxBlackBox
                .registerProjectLabel(owner.blackBoxKeyValue,
                        owner.project.dir.getName());
        com.opus.engine.sandbox.SandboxBlackBox
                .registerProjectDir(owner.blackBoxKeyValue,
                        owner.project.dir);
        return owner.blackBoxKeyValue;
    }

    /**
     * Estado vivo do card: so sessao morta sem FIM
     * (processDied) mostra card no topo da aba Build, com
     * motivo/etapa e ultimas linhas. Rodando, buildando
     * ou lancando = sem card (build novo nao ressuscita
     * o fim anterior). Fim normal (finish/back), parada
     * pedida pelo usuario e erro tratado (crash/falha,
     * que ja tem dialog proprio) = nada na tela; o fim
     * fica guardado pro botao Caixa-preta abrir o
     * arquivo quando o usuario quiser.
     */
    void refreshPreviewEndCard() {
        if (owner.execBox == null || owner.project == null) return;
        boolean running = owner.sandboxRunner.isRunning()
                || owner.previewDecor != null
                || owner.sandboxLauncher.isolatedActive()
                || owner.sandboxLauncher.isLaunching()
                || owner.building;
        if (!running) {
            // Sessao isolada encerrou em outro processo:
            // o fim vem do arquivo da caixa-preta.
            com.opus.engine.sandbox.SandboxBlackBox
                    .refreshLastEnd(owner.activity, blackBoxKey());
        }
        com.opus.engine.sandbox.SandboxBlackBox.LastEnd end =
                running ? null
                : com.opus.engine.sandbox.SandboxBlackBox
                        .lastEnd(blackBoxKey());
        if (end == null
                || (end.projectKey.equals(
                        owner.previewEndDismissedKey)
                    && end.endedAtMs
                            == owner.previewEndDismissedAt)) {
            owner.previewEndCurrent = null;
            detachPreviewEndCard();
            return;
        }
        owner.previewEndCurrent = end;
        if (!end.processDied) {
            // Fim explicado: sem card, sem scroll, sem log
            // na tela. So o botao Caixa-preta, sob demanda.
            detachPreviewEndCard();
            return;
        }
        if (owner.previewEndCard == null) buildPreviewEndCard();
        owner.previewEndTitle.setText(end.processDied
                ? I18n.t("s_tx_app_29")
                : I18n.t("s_tx_app_30") + end.reason);
        StringBuilder lines = new StringBuilder();
        for (String line : end.lines) {
            if (lines.length() > 0) lines.append('\n');
            lines.append(line);
        }
        owner.previewEndLines.setText(lines.toString());
        owner.previewEndLines.setVisibility(lines.length() == 0
                ? View.GONE : View.VISIBLE);
        owner.previewEndPath.setText(I18n.t("s_tx_app_31")
                + (end.mirrorFile != null
                        ? end.mirrorFile.getAbsolutePath()
                        : end.file == null ? "?"
                        : end.file.getAbsolutePath()));
        if (owner.previewEndEmbeddedButton != null) {
            owner.previewEndEmbeddedButton.setVisibility(
                    owner.sandboxLauncher.isolatedFailureAvailable()
                            ? View.VISIBLE : View.GONE);
            // Crash nativo/sinal conhecido: o rotulo ja diz
            // o risco especifico antes do toque (a
            // confirmacao consciente e do retryEmbedded).
            owner.previewEndEmbeddedButton.setText(
                    owner.sandboxLauncher.isolatedFailureNative()
                            ? I18n.t("s_tx_app_32")
                            : I18n.t("s_tx_app_33"));
        }
        if (owner.previewEndCard.getParent() != owner.execBox) {
            detachPreviewEndCard();
            owner.execBox.addView(owner.previewEndCard, 0,
                    UiLayout.matchWrap());
        }
        UiStyle.applyTheme(owner.previewEndCard);
        // Apareceu um fim novo: rola a aba Build ate o card
        // (1x por encerramento, sem brigar com o scroll do
        // usuario nos renders seguintes).
        if (end.endedAtMs != owner.previewEndScrolledAt) {
            owner.previewEndScrolledAt = end.endedAtMs;
            final LinearLayout cardView = owner.previewEndCard;
            cardView.post(new Runnable() {
                @Override public void run() {
                    if (owner.buildScroll instanceof ScrollView
                            && owner.execBox.getParent() != null
                            && cardView.getParent() == owner.execBox) {
                        int y = owner.execBox.getTop()
                                + cardView.getTop()
                                - Theme.dp(owner.activity, 12);
                        ((ScrollView) owner.buildScroll)
                                .smoothScrollTo(0,
                                        Math.max(0, y));
                    }
                }
            });
        }
    }

    void detachPreviewEndCard() {
        owner.detachPreviewView(owner.previewEndCard);
    }

    /** Esconde o card ao pedir um novo preview (sem
     *  dispensar: se o build falhar antes de rodar, o
     *  proximo render mostra o fim anterior de novo). */
    void hidePreviewEndCard() {
        // Registra pasta/nome do projeto mesmo quando o
        // preview parte sem render da aba (MCP/tela cheia):
        // a caixa-preta nasce em <projeto>/.opus/.
        blackBoxKey();
        detachPreviewEndCard();
    }

    void buildPreviewEndCard() {
        LinearLayout wrap = UiLayout.column(owner.activity);
        LinearLayout card = UiRows.card(owner.activity);
        owner.previewEndTitle = UiText.heading(owner.activity,
                I18n.t("s_tx_app_34"));
        card.addView(owner.previewEndTitle);
        card.addView(UiLayout.spacer(owner.activity, 6));
        owner.previewEndLines = UiText.mono(owner.activity, "", 11,
                Theme.MUTED);
        card.addView(owner.previewEndLines);
        card.addView(UiLayout.spacer(owner.activity, 6));
        owner.previewEndPath = UiText.caption(owner.activity, "");
        card.addView(owner.previewEndPath);
        card.addView(UiLayout.spacer(owner.activity, 10));
        LinearLayout actions = UiLayout.row(owner.activity);
        Button view = UiButtons.primary(owner.activity,
                I18n.t("s_tx_app_35"),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        showBlackBoxDialog();
                    }
                });
        actions.addView(view, UiLayout.weight(1));
        Button close = UiButtons.ghost(owner.activity, I18n.t("s293"),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        if (owner.previewEndCurrent != null) {
                            owner.previewEndDismissedKey =
                                    owner.previewEndCurrent.projectKey;
                            owner.previewEndDismissedAt =
                                    owner.previewEndCurrent.endedAtMs;
                            com.opus.engine.sandbox
                                    .SandboxBlackBox
                                    .dismissLastEnd(blackBoxKey());
                        }
                        owner.previewEndCurrent = null;
                        detachPreviewEndCard();
                    }
                });
        LinearLayout.LayoutParams closeParams =
                UiLayout.weight(1);
        UiLayout.withMargins(owner.activity, closeParams, 10, 0, 0, 0);
        actions.addView(close, closeParams);
        card.addView(actions, UiLayout.matchWrap());
        // Falha/morte do isolado: tentar embutido e escolha
        // do usuario (nunca automatico), so quando houve
        // falha do isolado nesta sessao da IDE.
        owner.previewEndEmbeddedButton = UiButtons.ghost(owner.activity,
                I18n.t("s_tx_app_33"),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        // Nao esconde antes: crash nativo
                        // conhecido pede confirmacao no
                        // retryEmbedded e cancelar mantem o
                        // card; confirmado esconde la.
                        owner.sandboxLauncher.retryEmbedded();
                    }
                });
        card.addView(UiLayout.spacer(owner.activity, 8));
        card.addView(owner.previewEndEmbeddedButton,
                UiLayout.matchWrap());
        wrap.addView(card, UiLayout.matchWrap());
        wrap.addView(UiLayout.spacer(owner.activity, 14));
        owner.previewEndCard = wrap;
    }

    /**
     * Abertura do projeto (inclusive reabrir a IDE no
     * projeto restaurado, aba Arquivos): sessao anterior
     * que morreu sem FIM vira dialog nesta tela, com o
     * motivo (etapa em que caiu) e botao pros logs da
     * caixa-preta. So le/rotaciona o log — nunca
     * relanca a sessao morta. Se o usuario ja saiu pra
     * lista, nao mostra la: o card fica na aba Build e
     * a proxima abertura do projeto tenta de novo.
     */
    void checkPreviewRecovery() {
        if (owner.project == null) return;
        final String path = owner.project.dir.getAbsolutePath();
        owner.rootView.postDelayed(new Runnable() {
            @Override public void run() {
                if (owner.project == null
                        || !path.equals(owner.project.dir
                                .getAbsolutePath())) {
                    return;
                }
                if (!"project".equals(
                        owner.activity.currentScreenName())) {
                    return;
                }
                if (owner.sandboxRunner.isRunning()
                        || owner.previewDecor != null
                        || owner.sandboxLauncher.isolatedActive()) {
                    return;
                }
                com.opus.engine.sandbox.SandboxBlackBox.LastEnd
                        death = com.opus.engine.sandbox
                        .SandboxBlackBox.checkPreviousDeath(
                                owner.activity, blackBoxKey(),
                                new com.opus.engine.sandbox
                                        .SandboxRunner.Log() {
                                    @Override public void onLog(
                                            String line) {
                                        owner.execLog(line);
                                    }
                                });
                if (death == null) return;
                refreshPreviewEndCard();
                if (death.projectKey.equals(
                        owner.previewRecoveryShownKey)
                        && death.endedAtMs
                                == owner.previewRecoveryShownAt) {
                    return;
                }
                owner.previewRecoveryShownKey = death.projectKey;
                owner.previewRecoveryShownAt = death.endedAtMs;
                showPreviewEndDialog(death,
                        I18n.t("s_tx_app_36"));
            }
        }, 600);
    }

    /** Dialog do fim do preview (morte sem FIM ou crash
     *  tratado): motivo, ultimas linhas e botao que abre
     *  os logs completos da caixa-preta, sem sair da
     *  tela do projeto atual. */
    void showPreviewEndDialog(
            final com.opus.engine.sandbox.SandboxBlackBox
                    .LastEnd end, String title) {
        if (end == null) return;
        owner.previewEndCurrent = end;
        LinearLayout root = UiLayout.column(owner.activity);
        root.addView(UiText.muted(owner.activity, end.reason
                + I18n.t("s_tx_app_37")));
        if (!end.lines.isEmpty()) {
            root.addView(UiLayout.spacer(owner.activity, 10));
            StringBuilder lines = new StringBuilder();
            for (String line : end.lines) {
                if (lines.length() > 0) lines.append('\n');
                lines.append(line);
            }
            root.addView(UiText.mono(owner.activity,
                    lines.toString(), 11, Theme.MUTED));
        }
        root.addView(UiLayout.spacer(owner.activity, 10));
        root.addView(UiText.caption(owner.activity, I18n.t("s_tx_app_31")
                + (end.mirrorFile != null
                        ? end.mirrorFile.getAbsolutePath()
                        : end.file == null ? "?"
                        : end.file.getAbsolutePath())));
        Dialogs.custom(owner.activity, title, root,
                I18n.t("s_tx_app_35"), new Runnable() {
                    @Override public void run() {
                        showBlackBoxDialog(end);
                    }
                });
    }

    /** Log completo da caixa-preta dentro da IDE: texto
     *  real do arquivo (o do projeto quando existe),
     *  rolavel e selecionavel. Botao da aba Build chama
     *  aqui sob demanda: abre mesmo sem card/fim em
     *  memoria (fim normal, card dispensado, IDE recem
     *  aberta) lendo o arquivo mais recente do projeto;
     *  sem arquivo nenhum, o dialog diz o caminho em vez
     *  de o toque nao fazer nada. */
    void showBlackBoxDialog() {
        com.opus.engine.sandbox.SandboxBlackBox.LastEnd end =
                owner.previewEndCurrent;
        if (end == null && owner.project != null) {
            end = com.opus.engine.sandbox.SandboxBlackBox
                    .lastEnd(blackBoxKey());
        }
        if (end != null) {
            showBlackBoxDialog(end);
            return;
        }
        showBlackBoxFileDialog(latestBlackBoxFile());
    }

    /** Arquivo da caixa-preta mais recente do projeto
     *  (legivel .opus/, principal, ou .prev.log da sessao
     *  morta rotacionada); caminho planejado do legivel
     *  quando ainda nao existe arquivo nenhum. */
    File latestBlackBoxFile() {
        String key = blackBoxKey();
        File mirror = com.opus.engine.sandbox
                .SandboxBlackBox.mirrorFileFor(key);
        File principal = com.opus.engine.sandbox
                .SandboxBlackBox.fileFor(owner.activity, key);
        File[] candidates = {mirror, principal,
                prevBlackBoxFile(mirror),
                prevBlackBoxFile(principal)};
        File latest = null;
        for (File candidate : candidates) {
            if (candidate != null && candidate.isFile()
                    && (latest == null
                            || candidate.lastModified()
                                    > latest.lastModified())) {
                latest = candidate;
            }
        }
        return latest != null ? latest
                : mirror != null ? mirror : principal;
    }

    static File prevBlackBoxFile(File file) {
        if (file == null) return null;
        String name = file.getName();
        if (name.endsWith(".log")) {
            name = name.substring(0, name.length() - 4)
                    + ".prev.log";
        } else {
            name = name + ".prev.log";
        }
        return new File(file.getParent(), name);
    }

    void showBlackBoxDialog(
            com.opus.engine.sandbox.SandboxBlackBox.LastEnd
                    end) {
        if (end == null) {
            showBlackBoxFileDialog(latestBlackBoxFile());
            return;
        }
        File file = end.mirrorFile != null
                && end.mirrorFile.isFile()
                ? end.mirrorFile : end.file;
        showBlackBoxFileDialog(file);
    }

    void showBlackBoxFileDialog(final File file) {
        LinearLayout root = UiLayout.column(owner.activity);
        root.addView(UiText.caption(owner.activity,
                file == null ? "?" : file.getAbsolutePath()));
        root.addView(UiLayout.spacer(owner.activity, 8));
        final String[] displayed = {
                com.opus.engine.sandbox.SandboxBlackBox
                        .readLogText(file)};
        final TextView text = UiText.mono(owner.activity,
                displayed[0], 11, Theme.TEXT);
        text.setTextIsSelectable(true);
        final ScrollView scroll = new ScrollView(owner.activity);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(text);
        // Altura do log exibido (com teto rolavel): sheet
        // curto nao ocupa tela a toa.
        root.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                blackBoxLogHeight(text)));
        root.addView(UiLayout.spacer(owner.activity, 12));

        final AlertDialog[] holder = new AlertDialog[1];
        final boolean hasLog = file != null && file.isFile();

        // Copiar grandao: log inteiro exibido.
        final Button copy = UiButtons.primary(owner.activity,
                I18n.t("s_blackbox_copy_logs"),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        ClipboardManager clipboard =
                                (ClipboardManager) owner.activity
                                        .getSystemService(
                                                Context
                                                        .CLIPBOARD_SERVICE);
                        if (clipboard == null) return;
                        clipboard.setPrimaryClip(
                                ClipData.newPlainText(
                                        I18n.t("s_tx_app_38"),
                                        displayed[0]));
                        Toast.makeText(owner.activity,
                                I18n.t("s_ui_copied"),
                                Toast.LENGTH_SHORT).show();
                    }
                });
        copy.setMinHeight(Theme.dp(owner.activity, 56));
        copy.setEnabled(hasLog);
        copy.setAlpha(hasLog ? 1f : 0.35f);
        root.addView(copy, UiLayout.matchWrap());
        root.addView(UiLayout.spacer(owner.activity, 10));

        // Abaixo: deletar de um lado, fechar do outro.
        LinearLayout actions = UiLayout.row(owner.activity);
        final Button delete = UiButtons.danger(owner.activity,
                I18n.t("s_blackbox_delete_logs"),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        com.opus.engine.sandbox
                                .SandboxBlackBox.deleteLogs(
                                        owner.activity,
                                        blackBoxKey());
                        owner.previewEndCurrent = null;
                        refreshPreviewEndCard();
                        // So os proximos: sessao viva segue
                        // gravando do INICIO dela pra frente.
                        displayed[0] = file != null
                                && file.isFile()
                                ? com.opus.engine.sandbox
                                        .SandboxBlackBox
                                                .readLogText(file)
                                : "";
                        text.setText(displayed[0]);
                        animateBlackBoxHeight(scroll,
                                blackBoxLogHeight(text));
                        boolean left = displayed[0]
                                .trim().length() > 0;
                        copy.setEnabled(left);
                        copy.setAlpha(left ? 1f : 0.35f);
                        Toast.makeText(owner.activity,
                                I18n.t("s_blackbox_deleted"),
                                Toast.LENGTH_SHORT).show();
                    }
                });
        delete.setEnabled(hasLog);
        delete.setAlpha(hasLog ? 1f : 0.35f);
        actions.addView(delete, UiLayout.weight(1));
        Button close = UiButtons.ghost(owner.activity,
                I18n.t("s293"),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        if (holder[0] != null) {
                            holder[0].dismiss();
                        }
                    }
                });
        LinearLayout.LayoutParams closeParams =
                UiLayout.weight(1);
        UiLayout.withMargins(owner.activity, closeParams,
                10, 0, 0, 0);
        actions.addView(close, closeParams);
        root.addView(actions, UiLayout.matchWrap());

        holder[0] = Dialogs.customFitActions(owner.activity,
                I18n.t("s_tx_app_38"), root);
    }

    /** Altura da area do log: texto medido, teto de 80% da
     *  tela menos o resto do sheet (titulo, caminho, botoes). */
    int blackBoxLogHeight(TextView text) {
        android.util.DisplayMetrics dm = owner.activity.getResources()
                .getDisplayMetrics();
        int width = (int) (dm.widthPixels * 0.96f)
                - Theme.dp(owner.activity, 40);
        text.measure(View.MeasureSpec.makeMeasureSpec(
                        Math.max(width, 1),
                        View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0,
                        View.MeasureSpec.UNSPECIFIED));
        int max = (int) (dm.heightPixels * 0.80f)
                - Theme.dp(owner.activity, 280);
        max = Math.max(max, Theme.dp(owner.activity, 120));
        return Math.min(text.getMeasuredHeight(), max);
    }

    /** Encolhe/cresce a area do log sem pular. */
    void animateBlackBoxHeight(final ScrollView scroll,
            int target) {
        final LinearLayout.LayoutParams params =
                (LinearLayout.LayoutParams)
                        scroll.getLayoutParams();
        int from = params.height;
        if (from == target) return;
        android.animation.ValueAnimator animator =
                android.animation.ValueAnimator.ofInt(from, target);
        animator.setDuration(220);
        animator.setInterpolator(
                new android.view.animation
                        .DecelerateInterpolator());
        animator.addUpdateListener(
                new android.animation.ValueAnimator
                        .AnimatorUpdateListener() {
                    @Override public void onAnimationUpdate(
                            android.animation.ValueAnimator a) {
                        params.height = (Integer)
                                a.getAnimatedValue();
                        owner.requestPreviewLayout(scroll);
                    }
                });
        animator.start();
    }
}
