package com.opus.ide.screens.project.explorer;

import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.opus.engine.Files;
import com.opus.ide.core.MainActivity;
import com.opus.ui.core.I18n;
import com.opus.ui.core.Ui;
import com.opus.ui.core.UiLayout;
import com.opus.ui.core.UiStyle;
import com.opus.ui.core.UiText;
import com.opus.ui.icon.Icon;
import com.opus.ui.theme.Theme;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Linhas da árvore no ListView reciclado que a IDE já usa
 * (virtualização: só as linhas visíveis existem como View,
 * independente do tamanho do projeto ou da pesquisa).
 *
 * Indentação pela profundidade, chevron só em pasta, ícone do
 * Icon Manager tingido pelo tema, seleção e arquivo aberto
 * destacados com os papéis de cor do tema nativo. Linha
 * reciclada repinta inteira ao ser reutilizada, para a troca
 * de tema não deixar cor antiga ao rolar.
 */
public final class FileTreeAdapter extends BaseAdapter {

    private final MainActivity activity;
    private final List<FileNode> rows = new ArrayList<FileNode>();
    private Set<String> expanded;
    private boolean searchMode;
    private String selectedRel = "";
    private String activeRel;
    private boolean activeDirty;
    private String cutRel;

    public FileTreeAdapter(MainActivity activity) {
        this.activity = activity;
    }

    public void setRows(List<FileNode> newRows, Set<String> expandedDirs,
                        boolean searching, String selected,
                        String active, boolean dirty, String cut) {
        rows.clear();
        rows.addAll(newRows);
        expanded = expandedDirs;
        searchMode = searching;
        selectedRel = selected == null ? "" : selected;
        activeRel = active;
        activeDirty = dirty;
        cutRel = cut;
        notifyDataSetChanged();
    }

    public FileNode nodeAt(int position) {
        return position >= 0 && position < rows.size()
                ? rows.get(position) : null;
    }

    public int indexOf(String relativePath) {
        for (int i = 0; i < rows.size(); i++) {
            if (rows.get(i).relativePath.equals(relativePath)) return i;
        }
        return -1;
    }

    @Override public int getCount() { return rows.size(); }
    @Override public Object getItem(int position) { return rows.get(position); }
    @Override public long getItemId(int position) { return position; }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        RowHolder holder;
        if (convertView == null
                || !(convertView.getTag() instanceof RowHolder)) {
            holder = createRow();
            convertView = holder.row;
            convertView.setTag(holder);
        } else {
            holder = (RowHolder) convertView.getTag();
        }
        bind(holder, rows.get(position));
        return convertView;
    }

    private void bind(RowHolder holder, FileNode node) {
        boolean isExpanded = node.isRoot()
                || (expanded != null && expanded.contains(node.relativePath));
        boolean selected = !node.placeholder
                && node.relativePath.equals(selectedRel);
        boolean active = !node.placeholder && activeRel != null
                && node.relativePath.equals(activeRel);

        int indent = searchMode ? 0 : Math.min(node.depth, 12) * 16;
        LinearLayout.LayoutParams indentParams =
                (LinearLayout.LayoutParams) holder.indent.getLayoutParams();
        indentParams.width = Theme.dp(activity, indent);
        holder.indent.setLayoutParams(indentParams);

        if (node.directory && !searchMode) {
            holder.chevron.setVisibility(View.VISIBLE);
            String chevron = isExpanded ? "chevron-down" : "chevron-right";
            if (!chevron.equals(holder.chevron.getName())) {
                holder.chevron.setName(chevron);
            }
            holder.chevron.setTintRole(Theme.ROLE_FAINT);
        } else {
            holder.chevron.setVisibility(View.INVISIBLE);
        }

        if (node.placeholder) {
            holder.icon.setVisibility(View.INVISIBLE);
            holder.name.setText(I18n.t(node.loadingPlaceholder
                    ? "s_explorer_loading_files"
                    : "s_explorer_empty_folder"));
            UiStyle.setTextRole(holder.name, Theme.ROLE_FAINT);
            holder.name.setTypeface(Theme.font(false));
        } else {
            holder.icon.setVisibility(View.VISIBLE);
            String iconName = FileIconResolver.iconFor(node, isExpanded);
            if (!iconName.equals(holder.icon.getName())) {
                holder.icon.setName(iconName);
            }
            holder.icon.setTintRole(node.directory
                    ? Theme.ROLE_ACCENT : Theme.ROLE_MUTED);
            holder.name.setText(node.name);
            UiStyle.setTextRole(holder.name,
                    active ? Theme.ROLE_ACCENT : Theme.ROLE_TEXT);
            holder.name.setTypeface(Theme.font(
                    node.directory || active));
        }

        if (searchMode && !node.placeholder) {
            holder.sub.setVisibility(View.VISIBLE);
            holder.sub.setText(node.relativePath);
            UiStyle.setTextRole(holder.sub, Theme.ROLE_FAINT);
        } else {
            holder.sub.setVisibility(View.GONE);
        }

        holder.dirty.setVisibility(active && activeDirty
                ? View.VISIBLE : View.GONE);
        if (active && activeDirty) {
            UiStyle.setTextRole(holder.dirty, Theme.ROLE_WARNING);
        }

        // Tamanho veio da leitura do nível, no fundo: a
        // linha não faz stat nem espera ícone ao desenhar
        // (ícone já é cache assíncrono do IconManager).
        if (!node.directory && !node.placeholder && node.size >= 0) {
            holder.size.setVisibility(View.VISIBLE);
            holder.size.setText(Files.humanSize(node.size));
            UiStyle.setTextRole(holder.size, Theme.ROLE_FAINT);
        } else {
            holder.size.setVisibility(View.GONE);
        }

        holder.row.setAlpha(cutRel != null
                && node.relativePath.equals(cutRel) ? 0.45f : 1f);
        holder.row.setContentDescription(node.placeholder
                ? I18n.t(node.loadingPlaceholder
                        ? "s_explorer_loading_files"
                        : "s_explorer_empty_folder")
                : node.relativePath);

        // Fundo da linha pelo tema: seleção usa o papel próprio,
        // o resto acompanha o fundo da tela.
        holder.style.bgRole = selected
                ? Theme.ROLE_SELECTED : Theme.ROLE_BG;
        holder.style.strokeRole = holder.style.bgRole;
        holder.style.radiusDp = 8;
        holder.style.ripple = !node.placeholder;
        holder.row.setTag(holder.style);
        UiStyle.applyTheme(holder.row);
        holder.row.setTag(holder);
    }

    private RowHolder createRow() {
        RowHolder holder = new RowHolder();
        holder.row = UiLayout.row(activity);
        holder.row.setGravity(Gravity.CENTER_VERTICAL);
        holder.row.setMinimumHeight(Theme.dp(activity, 40));
        UiLayout.padding(activity, holder.row, 6, 4, 8, 4);

        holder.indent = new View(activity);
        holder.row.addView(holder.indent, UiLayout.lp(0,
                LinearLayout.LayoutParams.MATCH_PARENT));

        holder.chevron = new Icon(activity, "chevron-right", 16,
                Theme.ROLE_FAINT);
        holder.row.addView(holder.chevron, UiLayout.lp(
                Theme.dp(activity, 18), Theme.dp(activity, 18)));

        holder.icon = new Icon(activity, "file", 19, Theme.ROLE_MUTED);
        LinearLayout.LayoutParams iconParams = UiLayout.lp(
                Theme.dp(activity, 20), Theme.dp(activity, 20));
        UiLayout.withMargins(activity, iconParams, 2, 0, 8, 0);
        holder.row.addView(holder.icon, iconParams);

        LinearLayout texts = UiLayout.column(activity);
        holder.name = UiText.text(activity, "", 14, Theme.TEXT, false);
        holder.name.setSingleLine(true);
        holder.name.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(holder.name);
        holder.sub = UiText.caption(activity, "");
        holder.sub.setSingleLine(true);
        holder.sub.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        holder.sub.setVisibility(View.GONE);
        texts.addView(holder.sub);
        holder.row.addView(texts, UiLayout.weight(1));

        holder.dirty = UiText.text(activity, "●", 10, Theme.WARNING, false);
        holder.dirty.setVisibility(View.GONE);
        holder.row.addView(holder.dirty);

        holder.size = UiText.caption(activity, "");
        holder.size.setVisibility(View.GONE);
        LinearLayout.LayoutParams sizeParams = UiLayout.lp(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        UiLayout.withMargins(activity, sizeParams, 8, 0, 0, 0);
        holder.row.addView(holder.size, sizeParams);

        holder.style = new Ui.Style();
        return holder;
    }

    static final class RowHolder {
        LinearLayout row;
        View indent;
        Icon chevron;
        Icon icon;
        TextView name;
        TextView sub;
        TextView dirty;
        TextView size;
        Ui.Style style;
    }
}
