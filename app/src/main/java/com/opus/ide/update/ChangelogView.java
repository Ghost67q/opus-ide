package com.opus.ide.update;

import android.content.Context;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.opus.engine.update.ChangelogMarkdown;
import com.opus.ui.core.I18n;
import com.opus.ui.core.UiLayout;
import com.opus.ui.core.UiStyle;
import com.opus.ui.core.UiText;
import com.opus.ui.theme.Theme;

import java.util.List;

/** Changelog da release renderizado com componentes da ui-lib. */
public final class ChangelogView {

    private ChangelogView() {}

    public static View build(Context ctx, String markdown) {
        LinearLayout column = UiLayout.column(ctx);
        List<ChangelogMarkdown.Block> blocks =
                ChangelogMarkdown.parse(markdown);
        if (blocks.isEmpty()) {
            column.addView(UiText.muted(ctx,
                    I18n.t("s_update_no_changelog")));
            return column;
        }
        boolean first = true;
        for (ChangelogMarkdown.Block block : blocks) {
            if (!first) {
                column.addView(UiLayout.spacer(ctx,
                        block.type == ChangelogMarkdown.HEADING ? 14 : 6));
            }
            first = false;
            column.addView(blockView(ctx, block), UiLayout.matchWrap());
        }
        return column;
    }

    private static View blockView(Context ctx,
                                  ChangelogMarkdown.Block block) {
        switch (block.type) {
            case ChangelogMarkdown.HEADING:
                return block.level <= 1
                        ? UiText.heading(ctx, block.text)
                        : UiText.sectionLabel(ctx, block.text);
            case ChangelogMarkdown.BULLET: {
                LinearLayout row = UiLayout.row(ctx);
                TextView dot = UiText.body(ctx, "•");
                row.addView(dot);
                TextView text = UiText.body(ctx, block.text);
                LinearLayout.LayoutParams params = UiLayout.weight(1);
                UiLayout.withMargins(ctx, params, 8, 0, 0, 0);
                row.addView(text, params);
                return row;
            }
            case ChangelogMarkdown.CODE: {
                LinearLayout box = UiLayout.column(ctx);
                UiStyle.tagBackground(box, Theme.ROLE_CODE_BG, 12,
                        Theme.ROLE_CODE_BG);
                UiLayout.padding(ctx, box, 10, 8, 10, 8);
                box.addView(UiText.mono(ctx, block.text, 11.5f,
                        Theme.MUTED));
                return box;
            }
            default:
                return UiText.body(ctx, block.text);
        }
    }
}
