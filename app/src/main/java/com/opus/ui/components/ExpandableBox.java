package com.opus.ui.components;

import com.opus.ui.core.I18n;

import android.content.Context;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import com.opus.ui.core.SectionState;
import com.opus.ui.theme.Theme;
import com.opus.ui.core.Ui;
import com.opus.ui.core.UiStyle;
import com.opus.ui.core.UiLayout;
import com.opus.ui.core.UiText;
import com.opus.ui.core.UiButtons;

/**
 * Caixa expansível reutilizável da ui-lib: cabeçalho com botão
 * minimizar/maximizar e conteúdo com altura limitada e scroll
 * próprio, para listas longas (histórico, logs) não estourarem
 * a tela nem crescerem sem fim dentro da página.
 */
public final class ExpandableBox extends LinearLayout implements Theme.Aware {

    private final com.opus.ui.icon.IconButton toggle;
    private final ScrollView scroll;
    private final LinearLayout content;
    private boolean expanded = true;
    private SectionState state = SectionState.AUTO;
    private String stateKey = "";
    private Boolean userChoice;
    private Boolean hasContent;
    private int maxHeightDp = 280;

    public ExpandableBox(Context ctx, String title, String subtitle) {
        super(ctx);
        setOrientation(VERTICAL);
        LinearLayout header = UiLayout.row(ctx);
        header.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout texts = UiLayout.column(ctx);
        texts.addView(UiText.text(ctx, title, 16, Theme.TEXT, true));
        if (subtitle != null && !subtitle.isEmpty()) {
            texts.addView(UiText.caption(ctx, subtitle));
        }
        header.addView(texts, UiLayout.weight(1));
        // Minimizar/maximizar compacto no canto superior direito.
        toggle = UiButtons.compactIconButton(ctx, "minus",
                I18n.t("s_ui_minimize") + title, null);
        toggle.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                userChoice = !expanded;
                SectionState.saveChoice(getContext(), stateKey, userChoice);
                refreshState();
            }
        });
        header.addView(toggle);
        addView(header, UiLayout.matchWrap());
        content = UiLayout.column(ctx);
        scroll = new ScrollView(ctx);
        scroll.setVerticalScrollBarEnabled(true);
        scroll.setOverScrollMode(OVER_SCROLL_NEVER);
        scroll.setNestedScrollingEnabled(true);
        // Scroll interno ganha o gesto: a página não rola junto.
        scroll.setOnTouchListener(new OnTouchListener() {
            @Override public boolean onTouch(View v, MotionEvent event) {
                v.getParent().requestDisallowInterceptTouchEvent(true);
                return false;
            }
        });
        scroll.addView(content, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT,
                ScrollView.LayoutParams.WRAP_CONTENT));
        addView(scroll, UiLayout.matchWrap());
        applyMaxHeight();
    }

    public LinearLayout content() {
        return content;
    }

    public void setMaxHeightDp(int dp) {
        maxHeightDp = dp;
        applyMaxHeight();
    }

    private void applyMaxHeight() {
        scroll.getLayoutParams().height = expanded
                ? Theme.dp(getContext(), maxHeightDp)
                : LayoutParams.WRAP_CONTENT;
        scroll.requestLayout();
    }

    /**
     * Estado inicial padronizado da ui-lib: seção sem conteúdo
     * nasce fechada; com conteúdo, nasce aberta. O app só informa
     * se há conteúdo — quem decide abrir/fechar é o componente.
     * Se o usuário já mexeu no botão, a escolha dele prevalece.
     */
    public void setHasContent(boolean value) {
        hasContent = value;
        refreshState();
    }

    /** Declara o estado da seção (AUTO por padrão). */
    public void setSectionState(SectionState value, String key) {
        state = value == null ? SectionState.AUTO : value;
        stateKey = key == null ? "" : key;
        refreshState();
    }

    public SectionState sectionState() {
        return state;
    }

    private void refreshState() {
        boolean present = hasContent != null
                ? hasContent : content.getChildCount() > 0;
        setExpanded(state.resolveExpanded(present, userChoice,
                SectionState.savedChoice(getContext(), stateKey)));
    }

    /** Sem conteúdo informado: decide pelo que foi adicionado. */
    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (hasContent == null) refreshState();
    }

    public boolean isExpanded() {
        return expanded;
    }

    public void setExpanded(boolean value) {
        expanded = value;
        scroll.setVisibility(expanded ? VISIBLE : GONE);
        toggle.setIcon(expanded ? "minus" : "plus");
        toggle.setContentDescription(expanded ? I18n.t("s_ui_minimize_2") : I18n.t("s_ui_maximize"));
    }

    @Override
    public void applyTheme() {
        UiStyle.applyTheme(this);
    }
}
