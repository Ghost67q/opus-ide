package com.opus.ide.screens.project;

import android.view.KeyEvent;
import android.view.View;
import android.widget.Button;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;

import com.opus.ui.core.I18n;
import com.opus.ui.core.UiButtons;
import com.opus.ui.core.UiLayout;
import com.opus.ui.core.UiStyle;
import com.opus.ui.theme.Theme;

/**
 * Barra rapida de teclas e teclas especiais digitadas
 * direto no terminal (Ctrl/Alt, setas, historico).
 */
final class LinuxConsoleKeys {

    private final ProjectConsoleTab owner;

    LinuxConsoleKeys(ProjectConsoleTab owner) {
        this.owner = owner;
    }

    View quickKeysBar() {
        LinearLayout row = UiLayout.row(owner.activity);
        row.addView(quickKey("ESC", new Runnable() {
            @Override public void run() {
                owner.input.escapeKey();
            }
        }));
        row.addView(quickKey("TAB", new Runnable() {
            @Override public void run() {
                owner.input.tabKey();
            }
        }));
        owner.ctrlButton = quickKey("CTRL", new Runnable() {
            @Override public void run() {
                owner.ctrlArmed = !owner.ctrlArmed;
                if (owner.ctrlArmed) owner.altArmed = false;
                refreshModifierButtons();
                if (owner.ctrlArmed) {
                    owner.activity.notice(I18n.t("s_linux_ctrl_armed"));
                }
            }
        });
        row.addView(owner.ctrlButton);
        owner.altButton = quickKey("ALT", new Runnable() {
            @Override public void run() {
                owner.altArmed = !owner.altArmed;
                if (owner.altArmed) owner.ctrlArmed = false;
                refreshModifierButtons();
                if (owner.altArmed) {
                    owner.activity.notice(I18n.t("s_linux_alt_armed"));
                }
            }
        });
        row.addView(owner.altButton);
        row.addView(quickKey("\u2191", new Runnable() {
            @Override public void run() { owner.input.historyMove(-1); }
        }));
        row.addView(quickKey("\u2193", new Runnable() {
            @Override public void run() { owner.input.historyMove(1); }
        }));
        row.addView(quickKey("\u2190", new Runnable() {
            @Override public void run() { owner.input.moveLineCursor(-1); }
        }));
        row.addView(quickKey("\u2192", new Runnable() {
            @Override public void run() { owner.input.moveLineCursor(1); }
        }));
        String[] symbols = {"/", "-", "_", "|", "~", "&"};
        for (int i = 0; i < symbols.length; i++) {
            final String symbol = symbols[i];
            row.addView(quickKey(symbol, new Runnable() {
                @Override public void run() {
                    owner.input.typeIntoLine(symbol);
                }
            }));
        }
        HorizontalScrollView scroll =
                new HorizontalScrollView(owner.activity);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.addView(row);
        return scroll;
    }

    Button quickKey(String label, final Runnable action) {
        Button button = UiButtons.chip(owner.activity, label, false,
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        action.run();
                    }
                });
        LinearLayout.LayoutParams params =
                UiLayout.lp(LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
        UiLayout.withMargins(owner.activity, params, 0, 0, 6, 0);
        button.setLayoutParams(params);
        return button;
    }

    void refreshModifierButtons() {
        if (owner.ctrlButton != null) {
            com.opus.ui.core.UiStyle.setChipSelected(
                    owner.ctrlButton, owner.ctrlArmed);
        }
        if (owner.altButton != null) {
            com.opus.ui.core.UiStyle.setChipSelected(
                    owner.altButton, owner.altArmed);
        }
    }

    /** Teclas especiais digitadas direto no terminal. */
    boolean handleTerminalKey(int keyCode,
            KeyEvent event) {
        if (event != null && event.isCtrlPressed()) {
            int unicode = event.getUnicodeChar(
                    event.getMetaState()
                            & ~KeyEvent.META_CTRL_MASK);
            if (unicode > 0) {
                char typed = (char) unicode;
                char upper = Character.toUpperCase(typed);
                if (upper == 'C') {
                    owner.actions.interruptSession();
                } else if (upper == 'U') {
                    ProjectConsoleTab.lineEditor.deleteLine();
                    owner.input.refreshEditLine();
                } else if (upper == 'A') {
                    ProjectConsoleTab.lineEditor.cursorHome();
                    owner.input.refreshEditLine();
                } else if (upper == 'E') {
                    ProjectConsoleTab.lineEditor.cursorEnd();
                    owner.input.refreshEditLine();
                } else if (upper == 'K') {
                    ProjectConsoleTab.lineEditor.deleteToEnd();
                    owner.input.refreshEditLine();
                } else if (upper == 'W') {
                    ProjectConsoleTab.lineEditor.deleteWordBefore();
                    owner.input.refreshEditLine();
                } else if (upper == 'L') {
                    if (owner.linuxTerminal != null) {
                        owner.linuxTerminal.clearTerminal();
                    }
                    owner.input.refreshEditLine();
                } else {
                    owner.ctrlArmed = true;
                    owner.input.sendModified(typed);
                }
                return true;
            }
        }
        switch (keyCode) {
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
                owner.input.sendInputLine();
                return true;
            case KeyEvent.KEYCODE_DEL:
                ProjectConsoleTab.lineEditor.deleteBefore(1);
                owner.input.refreshEditLine();
                return true;
            case KeyEvent.KEYCODE_FORWARD_DEL:
                ProjectConsoleTab.lineEditor.deleteAfter(1);
                owner.input.refreshEditLine();
                return true;
            case KeyEvent.KEYCODE_DPAD_UP:
                owner.input.historyMove(-1);
                return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                owner.input.historyMove(1);
                return true;
            case KeyEvent.KEYCODE_DPAD_LEFT:
                owner.input.moveLineCursor(-1);
                return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                owner.input.moveLineCursor(1);
                return true;
            case KeyEvent.KEYCODE_MOVE_HOME:
                ProjectConsoleTab.lineEditor.cursorHome();
                owner.input.refreshEditLine();
                return true;
            case KeyEvent.KEYCODE_MOVE_END:
                ProjectConsoleTab.lineEditor.cursorEnd();
                owner.input.refreshEditLine();
                return true;
            case KeyEvent.KEYCODE_TAB:
                owner.input.tabKey();
                return true;
            case KeyEvent.KEYCODE_ESCAPE:
                owner.input.escapeKey();
                return true;
            default:
                return false;
        }
    }


}
