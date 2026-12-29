package com.opus.ui.icon;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;

/**
 * Fachada do sistema de ícones: nome sem prefixo é Lucide
 * ("settings" = "lucide:settings"), qualquer coleção do
 * Iconify com prefixo ("mdi:home"). O bitmap padrão é
 * branco: quem tinge é a view Icon, pelo papel do tema.
 */
public final class Icons {

    public interface Callback {
        void onIcon(Bitmap bitmap);
    }

    private Icons() {}

    public static void load(Context context, String name,
                            final Callback callback) {
        load(context, name, Color.WHITE, callback);
    }

    public static void load(Context context, String name, int color,
                            final Callback callback) {
        if (name == null || callback == null) return;
        String full = name.contains(":") ? name : "lucide:" + name;
        IconManager.requestIcon(context, full, color,
                new IconManager.IconCallback() {
                    @Override public void onResult(Bitmap bitmap) {
                        if (bitmap != null) callback.onIcon(bitmap);
                    }
                });
    }

    /** Atalho para criar a view já no tema. */
    public static Icon view(Context context, String name, float sizeDp,
                            int tintRole) {
        return new Icon(context, name, sizeDp, tintRole);
    }
}
