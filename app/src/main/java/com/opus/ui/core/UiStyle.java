package com.opus.ui.core;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import com.opus.ui.components.BottomNav;
import com.opus.ui.theme.DesignTokens;
import com.opus.ui.components.OpusNotice;
import com.opus.ui.components.OpusSegmented;
import com.opus.ui.components.OpusToggle;
import com.opus.ui.theme.Theme;

/** Estilo por papéis de cor do tema: tag, aplicação e repintura. */
public final class UiStyle {

    private UiStyle() {}

    public static Ui.Style styleOf(View view) {
        Object tag = view.getTag();
        if (tag instanceof Ui.Style) return (Ui.Style) tag;
        Ui.Style style = new Ui.Style();
        view.setTag(style);
        return style;
    }

    /** Marca fundo arredondado com contorno por papel de tema. */
    public static void tagBackground(View view, int bgRole, float radiusDp, int strokeRole) {
        Ui.Style style = styleOf(view);
        style.bgRole = bgRole;
        style.radiusDp = radiusDp;
        style.strokeRole = strokeRole;
        style.ripple = false;
        style.solid = false;
        applyStyle(view);
    }

    /** Marca fundo sólido (sem arredondar) por papel de tema. */
    public static void tagSolidBackground(View view, int bgRole) {
        Ui.Style style = styleOf(view);
        style.bgRole = bgRole;
        style.solid = true;
        style.ripple = false;
        applyStyle(view);
    }

    public static void setTextRole(TextView view, int role) {
        styleOf(view).textRole = role;
        view.setTextColor(Theme.colorForRole(role));
    }

    public static void setChipSelected(Button chip, boolean selected) {
        Ui.Style style = styleOf(chip);
        style.chip = true;
        style.selected = selected;
        applyStyle(chip);
    }

    // Views já se repintando: evita recursão infinita quando uma
    // Theme.Aware (ex.: BottomNav) chama tag*/applyStyle nela mesma.
    // Era a causa do StackOverflowError ao trocar de tema.
    private static final java.util.Set<View> APPLYING =
            java.util.Collections.newSetFromMap(
                    new java.util.WeakHashMap<View, Boolean>());

    /** Repinta uma view conforme o estilo/papéis dela. */
    public static void applyStyle(View view) {
        if (view == null) return;
        if (view instanceof Theme.Aware && APPLYING.add(view)) {
            try {
                ((Theme.Aware) view).applyTheme();
            } finally {
                APPLYING.remove(view);
            }
            // Depois do applyTheme próprio, aplica também o estilo
            // guardado na tag (fundo/texto), sem recursão.
        }
        Object tag = view.getTag();
        if (!(tag instanceof Ui.Style)) {
            // TextView criado fora da Ui: se a cor atual e uma
            // cor do tema, guarda o papel e repinta junto.
            if (view instanceof TextView) {
                TextView tv = (TextView) view;
                int role = Theme.roleOfColor(
                        tv.getCurrentTextColor());
                if (role != Theme.ROLE_NONE) {
                    styleOf(tv).textRole = role;
                    tv.setTextColor(Theme.colorForRole(role));
                }
            }
            return;
        }
        Ui.Style style = (Ui.Style) tag;
        Context ctx = view.getContext();
        if (style.chip) {
            // Segmentado estilo iOS: selecionado "levantado", resto limpo.
            style.textRole = style.selected ? Theme.ROLE_TEXT : Theme.ROLE_MUTED;
            style.bgRole = style.selected ? Theme.ROLE_SELECTED : Theme.ROLE_SURFACE_2;
            style.strokeRole = style.bgRole;
            style.radiusDp = DesignTokens.RADIUS_SM;
            style.ripple = true;
            view.setSelected(style.selected);
        }
        if (view instanceof TextView && style.textRole != Theme.ROLE_NONE) {
            TextView textView = (TextView) view;
            if (style.buttonVariant != 0) {
                int text = Theme.colorForRole(style.textRole);
                textView.setTextColor(new ColorStateList(
                        new int[][]{{-android.R.attr.state_enabled}, {}},
                        new int[]{DesignTokens.disabled(text), text}));
            } else {
                textView.setTextColor(Theme.colorForRole(style.textRole));
            }
        }
        if (view instanceof EditText && style.hintRole != Theme.ROLE_NONE) {
            ((EditText) view).setHintTextColor(Theme.colorForRole(style.hintRole));
        }
        if (style.buttonVariant != 0 && style.bgRole != Theme.ROLE_NONE) {
            view.setBackground(buttonBackground(ctx, style));
        } else if (style.statusDot && style.bgRole != Theme.ROLE_NONE) {
            GradientDrawable d = new GradientDrawable();
            d.setShape(GradientDrawable.OVAL);
            d.setColor(Theme.colorForRole(style.bgRole));
            view.setBackground(d);
        } else if (style.bgRole != Theme.ROLE_NONE) {
            int bg = Theme.colorForRole(style.bgRole);
            if (style.solid) {
                view.setBackgroundColor(bg);
            } else if (style.ripple) {
                view.setBackground(ripple(ctx, bg, style.radiusDp,
                        style.strokeRole == Theme.ROLE_NONE
                                ? 0 : Theme.colorForRole(style.strokeRole)));
            } else {
                view.setBackground(bgStroke(ctx, bg, style.radiusDp,
                        style.strokeRole == Theme.ROLE_NONE
                                ? bg : Theme.colorForRole(style.strokeRole)));
            }
        }
        if (style.switchTint && view instanceof android.widget.Switch
                && android.os.Build.VERSION.SDK_INT >= 23) {
            android.widget.Switch sw = (android.widget.Switch) view;
            sw.setThumbTintList(ColorStateList.valueOf(0xFFFFFFFF));
            sw.setTrackTintList(ColorStateList.valueOf(Theme.SUCCESS));
        }
    }

    /**
     * Atualiza o tema de uma árvore de views já existente:
     * só repinta cores/fundos, não recria nada.
     *
     * Subárvore de outro contexto não é da IDE e não
     * repinta: o decor do guest vive dentro da árvore da
     * aba/tela cheia, e descer nele repintava TextView
     * do app cuja cor coincidia com papel do tema da IDE
     * (e ainda sobrescrevia a tag da view do guest com
     * Ui.Style). Tema do guest é só dele + framework;
     * o da IDE não vaza pra dentro do preview.
     */
    public static void applyTheme(View root) {
        if (root == null) return;
        applyTheme(root, contextChain(root.getContext()));
    }

    private static void applyTheme(View view,
                                   java.util.Set<Context> host) {
        try {
            applyStyle(view);
        } catch (Throwable ignored) {
            // Repintar é cosmético: nunca pode derrubar a IDE.
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            // Snapshot dos filhos: repintar pode remontar a
            // árvore (Theme.Aware que reconstrói os filhos,
            // seção remontada no meio do dispatch do toque) e
            // getChildAt(i) sobre a lista viva devolvia null
            // com getChildCount() ainda > i (NPE ao soltar o
            // slider de tonalidade). Filho que saiu no meio
            // da travessia é pulado, nunca derruba a IDE.
            int count = group.getChildCount();
            View[] children = new View[count];
            for (int i = 0; i < count; i++) {
                children[i] = group.getChildAt(i);
            }
            for (View child : children) {
                if (child == null || child.getParent() != group) {
                    continue;
                }
                if (sameHost(child.getContext(), host)) {
                    applyTheme(child, host);
                }
                // Contexto estranho (guest): nem repinta
                // nem desce na subárvore dele.
            }
        }
    }

    /** Cadeia de contextos da raiz (Activity da IDE e os
     *  wrappers dela), por identidade. */
    private static java.util.Set<Context> contextChain(
            Context context) {
        java.util.Set<Context> chain =
                java.util.Collections.newSetFromMap(
                        new java.util.IdentityHashMap<
                                Context, Boolean>());
        Context current = context;
        while (current != null && chain.add(current)) {
            if (!(current instanceof
                    android.content.ContextWrapper)) {
                break;
            }
            current = ((android.content.ContextWrapper)
                    current).getBaseContext();
        }
        return chain;
    }

    /** View da IDE: a cadeia de contexto dela cruza a da
     *  raiz (mesma Activity, ou ContextThemeWrapper dela).
     *  View do guest: Activity/contexto proprios, cadeia
     *  disjunta. */
    private static boolean sameHost(
            Context context, java.util.Set<Context> host) {
        Context current = context;
        java.util.Set<Context> seen =
                java.util.Collections.newSetFromMap(
                        new java.util.IdentityHashMap<
                                Context, Boolean>());
        while (current != null && seen.add(current)) {
            if (host.contains(current)) return true;
            if (!(current instanceof
                    android.content.ContextWrapper)) {
                return false;
            }
            current = ((android.content.ContextWrapper)
                    current).getBaseContext();
        }
        return false;
    }

    // ---------- fundos ----------

    public static GradientDrawable bg(Context ctx, int color, float radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(Theme.dp(ctx, radiusDp));
        return d;
    }

    public static GradientDrawable bgStroke(Context ctx, int color, float radiusDp, int strokeColor) {
        GradientDrawable d = bg(ctx, color, radiusDp);
        d.setStroke(Math.max(1, Theme.dp(ctx, 1)), strokeColor);
        return d;
    }

    public static Drawable ripple(Context ctx, int color, float radiusDp, int strokeColor) {
        GradientDrawable content = strokeColor == 0
                ? bg(ctx, color, radiusDp)
                : bgStroke(ctx, color, radiusDp, strokeColor);
        GradientDrawable mask = bg(ctx, 0xFFFFFFFF, radiusDp);
        int rippleColor = Theme.isLight() ? 0x1F000000 : 0x33FFFFFF;
        return new RippleDrawable(ColorStateList.valueOf(rippleColor), content, mask);
    }

    /**
     * Fundo de botão com estados: normal, pressionado (tom deslocado),
     * focado (contorno de destaque) e desativado (apagado), com ripple
     * recortado no raio do botão.
     */
    public static Drawable buttonBackground(Context ctx, Ui.Style style) {
        int base = Theme.colorForRole(style.bgRole);
        int stroke = style.strokeRole == Theme.ROLE_NONE
                ? base : Theme.colorForRole(style.strokeRole);
        GradientDrawable normal = bgStroke(ctx, base, style.radiusDp, stroke);
        GradientDrawable pressed = bgStroke(ctx, DesignTokens.pressed(base),
                style.radiusDp, DesignTokens.pressed(stroke));
        GradientDrawable focused = bgStroke(ctx, base, style.radiusDp,
                Theme.ACCENT);
        focused.setStroke(Math.max(1, Theme.dp(ctx, 2)), Theme.ACCENT);
        GradientDrawable disabled = bgStroke(ctx,
                DesignTokens.disabled(base), style.radiusDp,
                DesignTokens.disabled(stroke));
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{-android.R.attr.state_enabled}, disabled);
        states.addState(new int[]{android.R.attr.state_pressed}, pressed);
        states.addState(new int[]{android.R.attr.state_focused}, focused);
        states.addState(new int[]{}, normal);
        GradientDrawable mask = bg(ctx, 0xFFFFFFFF, style.radiusDp);
        int rippleColor = Theme.isLight() ? 0x1F000000 : 0x33FFFFFF;
        return new RippleDrawable(ColorStateList.valueOf(rippleColor),
                states, mask);
    }

    // ---------- layouts ----------
}
