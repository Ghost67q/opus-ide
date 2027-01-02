package com.opus.ide.update;

import android.app.AlertDialog;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.opus.engine.Installer;
import com.opus.engine.update.UpdateDownloader;
import com.opus.engine.update.UpdateRelease;
import com.opus.ide.core.MainActivity;
import com.opus.ui.components.Dialogs;
import com.opus.ui.components.OpusProgress;
import com.opus.ui.core.I18n;
import com.opus.ui.core.UiButtons;
import com.opus.ui.core.UiLayout;
import com.opus.ui.core.UiText;

import java.io.File;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Dialog de update: pergunta, baixa com progresso mostrando
 * o changelog, e oferece atualizar agora. Cancelar, recusar
 * ou falhar apaga o APK baixado; instalar tambem.
 */
public final class UpdateDialog {

    private static final int AVAILABLE = 0;
    private static final int DOWNLOADING = 1;
    private static final int READY = 2;
    private static final int ERROR = 3;

    private final MainActivity activity;
    private final UpdateRelease release;
    private final String installedVersion;
    private final AtomicBoolean cancelled = new AtomicBoolean(false);
    private AlertDialog dialog;
    private LinearLayout actions;
    private TextView status;
    private OpusProgress progress;
    private File downloaded;
    private int state = AVAILABLE;
    private boolean decided;

    public UpdateDialog(MainActivity activity, UpdateRelease release,
                        String installedVersion) {
        this.activity = activity;
        this.release = release;
        this.installedVersion = installedVersion;
    }

    public void show() {
        LinearLayout content = UiLayout.column(activity);
        content.addView(UiText.muted(activity,
                I18n.t("s_update_available_desc")
                        .replace("%s", release.version)
                        .replace("%i", installedVersion)));
        content.addView(UiLayout.spacer(activity, 12));
        status = UiText.caption(activity, "");
        status.setVisibility(View.GONE);
        content.addView(status, UiLayout.matchWrap());
        progress = new OpusProgress(activity);
        progress.setVisibility(View.GONE);
        content.addView(progress, UiLayout.matchWrap());
        content.addView(UiLayout.spacer(activity, 12));
        content.addView(UiText.sectionLabel(activity,
                I18n.t("s_update_changelog")));
        content.addView(UiLayout.spacer(activity, 6));
        content.addView(ChangelogView.build(activity, release.body),
                UiLayout.matchWrap());
        content.addView(UiLayout.spacer(activity, 16));
        actions = UiLayout.column(activity);
        content.addView(actions, UiLayout.matchWrap());
        renderActions();
        dialog = Dialogs.customFitActions(activity,
                I18n.t("s_update_title"), content);
        dialog.setOnDismissListener(d -> onDismissed());
    }

    private void renderActions() {
        actions.removeAllViews();
        if (state == AVAILABLE) {
            actions.addView(UiButtons.primary(activity,
                    I18n.t("s_update_download"),
                    v -> startDownload()), UiLayout.matchWrap());
            actions.addView(UiLayout.spacer(activity, 8));
            actions.addView(UiButtons.ghost(activity,
                    I18n.t("s_update_not_now"),
                    v -> dismiss()), UiLayout.matchWrap());
        } else if (state == DOWNLOADING) {
            actions.addView(UiButtons.ghost(activity,
                    I18n.t("s_update_cancel"),
                    v -> cancelDownload()), UiLayout.matchWrap());
        } else if (state == READY) {
            actions.addView(UiButtons.primary(activity,
                    I18n.t("s_update_now"),
                    v -> install()), UiLayout.matchWrap());
            actions.addView(UiLayout.spacer(activity, 8));
            actions.addView(UiButtons.ghost(activity,
                    I18n.t("s_update_later"),
                    v -> dismiss()), UiLayout.matchWrap());
        } else {
            actions.addView(UiButtons.primary(activity,
                    I18n.t("s_update_close"),
                    v -> dismiss()), UiLayout.matchWrap());
        }
    }

    private void setState(int next, String statusText) {
        state = next;
        if (statusText == null || statusText.isEmpty()) {
            status.setVisibility(View.GONE);
        } else {
            status.setText(statusText);
            status.setVisibility(View.VISIBLE);
        }
        progress.setVisibility(next == DOWNLOADING
                ? View.VISIBLE : View.GONE);
        renderActions();
    }

    private void startDownload() {
        cancelled.set(false);
        progress.setPercent(0);
        setState(DOWNLOADING, I18n.t("s_update_downloading"));
        new Thread(() -> {
            try {
                File apk = UpdateDownloader.download(activity, release,
                        (done, total) -> activity.runOnUiThread(() -> {
                            if (state != DOWNLOADING) return;
                            if (total > 0) {
                                progress.setPercent(
                                        done * 100f / total);
                            }
                            status.setText(I18n.t("s_update_downloading")
                                    + " " + sizeText(done)
                                    + (total > 0
                                            ? " / " + sizeText(total)
                                            : ""));
                        }), cancelled);
                if (!UpdateDownloader.verify(activity, apk,
                        installedVersion)) {
                    throw new IllegalStateException("verify");
                }
                downloaded = apk;
                activity.runOnUiThread(() -> {
                    if (dialog != null && dialog.isShowing()) {
                        setState(READY, I18n.t("s_update_ready"));
                    } else {
                        cleanup();
                    }
                });
            } catch (Exception e) {
                activity.runOnUiThread(() -> {
                    if (cancelled.get()) return;
                    if (dialog != null && dialog.isShowing()) {
                        setState(ERROR, I18n.t("s_update_failed"));
                    }
                });
            }
        }, "opus-update-download").start();
    }

    private void cancelDownload() {
        cancelled.set(true);
        dismiss();
    }

    private void install() {
        if (downloaded == null || !downloaded.isFile()) {
            setState(ERROR, I18n.t("s_update_failed"));
            return;
        }
        if (!Installer.canRequestInstalls(activity)) {
            activity.notice(I18n.t("s_update_install_permission"));
            Installer.openInstallPermissionSettings(activity);
            return;
        }
        final File apk = downloaded;
        setState(DOWNLOADING, I18n.t("s_update_installing"));
        new Thread(() -> {
            // 1 = sessao copiou o APK (arquivo pode sair);
            // 2 = instalador externo ainda le o arquivo
            // (limpeza fica pra proxima abertura).
            int handedOff = 0;
            try {
                Installer.installWithSession(activity, apk);
                handedOff = 1;
            } catch (Exception sessionFailed) {
                try {
                    Installer.openApk(activity, apk);
                    handedOff = 2;
                } catch (Exception openFailed) {
                    handedOff = 0;
                }
            }
            final int result = handedOff;
            activity.runOnUiThread(() -> {
                if (result > 0) {
                    decided = true;
                    if (result == 1) cleanup();
                    if (dialog != null) dialog.dismiss();
                } else if (dialog != null && dialog.isShowing()) {
                    setState(ERROR, I18n.t("s_update_failed"));
                }
            });
        }, "opus-update-install").start();
    }

    private void dismiss() {
        if (dialog != null) dialog.dismiss();
    }

    private void onDismissed() {
        if (state == DOWNLOADING && downloaded == null) {
            cancelled.set(true);
        }
        if (!decided) {
            // Recusou/cancelou/adiou: nao reoferece a mesma
            // versao a cada abertura e nao deixa APK no aparelho.
            UpdateFlow.rememberDismissed(activity, release.tag);
            cleanup();
        }
    }

    private void cleanup() {
        if (downloaded != null) downloaded.delete();
        downloaded = null;
        UpdateDownloader.cleanStale(activity);
    }

    private static String sizeText(long bytes) {
        if (bytes < 1024 * 1024) {
            return String.format(Locale.US, "%.0f KB", bytes / 1024f);
        }
        return String.format(Locale.US, "%.1f MB",
                bytes / (1024f * 1024f));
    }
}
