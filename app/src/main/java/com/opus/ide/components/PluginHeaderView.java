package com.opus.ide.components;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;

import com.opus.engine.plugin.PluginInfo;
import com.opus.ide.core.MainActivity;
import com.opus.ui.core.UiLayout;
import com.opus.ui.core.UiText;
import com.opus.ui.theme.Theme;

import java.io.File;

/**
 * Cabeçalho visual do plugin nas listas: ícone (arquivo
 * do manifesto, data URI ou inicial do nome) e a linha
 * ícone + nome/descrição com o selo de estado.
 */
public final class PluginHeaderView {

    private PluginHeaderView() {}

    /**
     * Ícone do plugin: arquivo declarado no manifesto
     * (relativo à pasta do plugin, nunca fora dela) ou a
     * inicial do nome, no mesmo padrão dos projetos.
     */
    public static View iconView(MainActivity activity,
                                PluginInfo info, int sizeDp) {
        Bitmap dataBitmap = dataIconBitmap(info);
        if (dataBitmap != null) {
            ImageView image = new ImageView(activity);
            image.setImageBitmap(dataBitmap);
            image.setScaleType(
                    ImageView.ScaleType.CENTER_CROP);
            int size = Theme.dp(activity, sizeDp);
            image.setLayoutParams(UiLayout.lp(size, size));
            image.setContentDescription(PluginLabels.nameOf(info));
            return image;
        }
        File iconFile = iconFile(info);
        if (iconFile != null) {
            try {
                Bitmap bitmap = BitmapFactory.decodeFile(
                        iconFile.getAbsolutePath());
                if (bitmap != null) {
                    ImageView image = new ImageView(activity);
                    image.setImageBitmap(bitmap);
                    image.setScaleType(
                            ImageView.ScaleType.CENTER_CROP);
                    int size = Theme.dp(activity, sizeDp);
                    image.setLayoutParams(
                            UiLayout.lp(size, size));
                    image.setContentDescription(PluginLabels.nameOf(info));
                    return image;
                }
            } catch (Throwable ignored) {}
        }
        android.widget.TextView avatar = Widgets.avatar(
                activity, PluginLabels.nameOf(info), Theme.ROLE_ACCENT);
        int size = Theme.dp(activity, sizeDp);
        avatar.setLayoutParams(UiLayout.lp(size, size));
        avatar.setTextSize(sizeDp * 0.42f);
        return avatar;
    }

    /** Ícone ajustado pelo plugin pode vir como data URI. */
    private static Bitmap dataIconBitmap(PluginInfo info) {
        if (info == null || !PluginLabels.notEmpty(info.icon)
                || !info.icon.trim().startsWith("data:")) {
            return null;
        }
        try {
            String data = info.icon.trim();
            int comma = data.indexOf(',');
            if (comma < 0) return null;
            byte[] bytes = android.util.Base64.decode(
                    data.substring(comma + 1),
                    android.util.Base64.DEFAULT);
            return BitmapFactory.decodeByteArray(bytes, 0,
                    bytes.length);
        } catch (Throwable t) {
            return null;
        }
    }

    private static File iconFile(PluginInfo info) {
        if (info == null || info.dir == null) return null;
        String icon = PluginLabels.notEmpty(info.icon) ? info.icon
                : info.manifest != null ? info.manifest.icon
                : null;
        if (!PluginLabels.notEmpty(icon)) return null;
        try {
            File base = info.dir.getCanonicalFile();
            File file = new File(base, icon.trim())
                    .getCanonicalFile();
            // Ícone fora da pasta do plugin não é lido.
            if (!file.getPath().startsWith(
                    base.getPath() + File.separator)) {
                return null;
            }
            return file.isFile() ? file : null;
        } catch (Exception e) {
            return null;
        }
    }

    /** Linha ícone + nome/descrição, reusada nas listas. */
    public static LinearLayout headerRow(
            MainActivity activity, PluginInfo info,
            String stateLabel, int stateColor) {
        LinearLayout row = UiLayout.row(activity);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(iconView(activity, info, 44));
        LinearLayout texts = UiLayout.column(activity);
        String title = PluginLabels.nameOf(info);
        String version = PluginLabels.versionOf(info);
        if (!version.isEmpty()) title += "  ·  " + version;
        android.widget.TextView titleView = UiText.text(
                activity, title, 15, Theme.TEXT, true);
        titleView.setSingleLine(true);
        titleView.setEllipsize(
                android.text.TextUtils.TruncateAt.END);
        texts.addView(titleView);
        String description = PluginLabels.descriptionOf(info);
        if (!description.isEmpty()) {
            android.widget.TextView desc = UiText.caption(
                    activity, description);
            desc.setMaxLines(2);
            desc.setEllipsize(
                    android.text.TextUtils.TruncateAt.END);
            texts.addView(desc);
        }
        LinearLayout.LayoutParams textParams =
                UiLayout.weight(1);
        UiLayout.withMargins(activity, textParams, 12, 0, 8, 0);
        row.addView(texts, textParams);
        if (stateLabel != null && !stateLabel.isEmpty()) {
            row.addView(Widgets.badge(activity, stateLabel,
                    stateColor));
        }
        return row;
    }

}
