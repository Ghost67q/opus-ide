package com.opus.ui.components;

import android.view.KeyEvent;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;

/**
 * Teclado do terminal Linux: a superficie e o editor de
 * texto (sem campo inferior), commit/composing/apagar
 * vao pro listener do dono, que edita a linha.
 */
final class LinuxTerminalInput {

    private LinuxTerminalInput() {}

    static boolean isTextEditor(LinuxTerminalView owner) {
        return owner.inputEnabled
                && owner.inputListener != null;
    }

    static InputConnection create(
            final LinuxTerminalView owner,
            LinuxTerminalSurface surface,
            EditorInfo outAttrs) {
        if (owner.inputListener == null
                || !owner.inputEnabled) {
            return null;
        }
        outAttrs.inputType = EditorInfo.TYPE_CLASS_TEXT
                | EditorInfo.TYPE_TEXT_FLAG_NO_SUGGESTIONS;
        outAttrs.imeOptions =
                EditorInfo.IME_FLAG_NO_EXTRACT_UI
                        | EditorInfo.IME_ACTION_NONE;
        return new BaseInputConnection(surface, false) {
            @Override public boolean commitText(
                    CharSequence text,
                    int newCursorPosition) {
                if (text != null && text.length() > 0) {
                    owner.inputListener.onCommit(
                            text.toString());
                }
                return true;
            }

            @Override public boolean setComposingText(
                    CharSequence text,
                    int newCursorPosition) {
                owner.inputListener.onComposing(text == null
                        ? "" : text.toString());
                return true;
            }

            @Override public boolean finishComposingText() {
                owner.inputListener.onComposing(null);
                return true;
            }

            @Override public boolean deleteSurroundingText(
                    int beforeLength, int afterLength) {
                if (beforeLength > 0) {
                    owner.inputListener.onDeleteBefore(
                            beforeLength);
                }
                if (afterLength > 0) {
                    owner.inputListener.onDeleteAfter(
                            afterLength);
                }
                return true;
            }

            @Override public boolean sendKeyEvent(
                    KeyEvent event) {
                if (event.getAction()
                        == KeyEvent.ACTION_DOWN
                        && owner.inputListener.onKey(
                                event.getKeyCode(), event)) {
                    return true;
                }
                return super.sendKeyEvent(event);
            }
        };
    }

    static boolean onKeyDown(LinuxTerminalView owner,
            int keyCode, KeyEvent event) {
        return owner.inputListener != null
                && owner.inputEnabled
                && owner.inputListener.onKey(keyCode, event);
    }
}
