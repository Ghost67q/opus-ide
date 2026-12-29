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

/**
 * Base da fábrica de componentes: estilo por papéis de cor.
 * Layout, texto, botões e linhas vivem em UiLayout, UiText,
 * UiButtons e UiRows; aplicação do estilo em UiStyle.
 * Tudo é View nativa do Android montada em Java: sem XML de layout,
 * sem Kotlin, sem AndroidX.
 */
public final class Ui {

    private Ui() {}

    /**
     * Estilo guardado na tag da view: papéis de cor do tema.
     * Trocar o tema repinta as views existentes (applyTheme),
     * sem reconstruir tela nenhuma.
     */
    public static final class Style {
        public int textRole = Theme.ROLE_NONE;
        public int hintRole = Theme.ROLE_NONE;
        public int bgRole = Theme.ROLE_NONE;
        public int strokeRole = Theme.ROLE_NONE;
        public float radiusDp;
        public boolean ripple;
        public boolean solid;
        public boolean chip;
        public boolean selected;
        public boolean switchTint;
        public boolean statusDot;
        /** 0 = não é botão; 1 primário, 2 fantasma, 3 perigo, 4 chip. */
        public int buttonVariant;
    }

    public static final int BUTTON_PRIMARY = 1;
    public static final int BUTTON_GHOST = 2;
    public static final int BUTTON_DANGER = 3;
    public static final int BUTTON_CHIP = 4;
}
