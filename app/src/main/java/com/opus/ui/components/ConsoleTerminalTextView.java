package com.opus.ui.components;

import android.content.Context;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.widget.TextView;
import com.opus.ui.theme.Theme;

/** TextView do terminal: teclado do sistema e teclas
 *  fisicas vao pro listener, nao pra um campo. */
final class ConsoleTerminalTextView extends TextView {
    interface Host {
        ConsoleView.TerminalInputListener terminalInputListener();
        boolean terminalInputEnabled();
        boolean ansiMode();
        android.view.ScaleGestureDetector scaleDetector();
        boolean pinching();
        void setPinching(boolean value);
        void focusTerminal(TextView view);
    }

    private final Host host;

    ConsoleTerminalTextView(Context ctx, Host host) {
        super(ctx);
        this.host = host;
    }


    @Override public InputConnection onCreateInputConnection(
            EditorInfo outAttrs) {
        if (host.terminalInputListener() == null
                || !host.terminalInputEnabled()) {
            return super.onCreateInputConnection(outAttrs);
        }
        outAttrs.inputType = EditorInfo.TYPE_CLASS_TEXT
                | EditorInfo.TYPE_TEXT_FLAG_NO_SUGGESTIONS;
        outAttrs.imeOptions =
                EditorInfo.IME_FLAG_NO_EXTRACT_UI
                        | EditorInfo.IME_ACTION_NONE;
        return new BaseInputConnection(this, false) {
            @Override public boolean commitText(
                    CharSequence text, int newCursorPosition) {
                if (text != null && text.length() > 0) {
                    host.terminalInputListener()
                            .onTerminalCommit(text.toString());
                }
                return true;
            }

            @Override public boolean setComposingText(
                    CharSequence text, int newCursorPosition) {
                host.terminalInputListener().onTerminalComposing(
                        text == null ? "" : text.toString());
                return true;
            }

            @Override public boolean finishComposingText() {
                host.terminalInputListener().onTerminalComposing(null);
                return true;
            }

            @Override public boolean deleteSurroundingText(
                    int beforeLength, int afterLength) {
                if (beforeLength > 0) {
                    host.terminalInputListener()
                            .onTerminalDeleteBefore(beforeLength);
                }
                if (afterLength > 0) {
                    host.terminalInputListener()
                            .onTerminalDeleteAfter(afterLength);
                }
                return true;
            }

            @Override public boolean sendKeyEvent(
                    KeyEvent event) {
                if (event.getAction() == KeyEvent.ACTION_DOWN
                        && host.terminalInputListener()
                                .onTerminalKey(
                                        event.getKeyCode(),
                                        event)) {
                    return true;
                }
                return super.sendKeyEvent(event);
            }
        };
    }

    private float downX;
    private float downY;
    private long downAt;

    @Override public boolean onTouchEvent(
            MotionEvent event) {
        // Pinca de dois dedos = zoom da fonte; um dedo
        // segue rolando/selecionando como antes.
        if (host.ansiMode() && host.scaleDetector() != null) {
            if (event.getPointerCount() >= 2) {
                host.setPinching(true);
                android.view.ViewParent parent = getParent();
                while (parent != null) {
                    parent.requestDisallowInterceptTouchEvent(
                            true);
                    parent = parent.getParent();
                }
            }
            host.scaleDetector().onTouchEvent(event);
            if (host.pinching()) {
                int action = event.getActionMasked();
                if (action == MotionEvent.ACTION_UP
                        || action
                        == MotionEvent.ACTION_CANCEL) {
                    host.setPinching(false);
                    return true;
                }
                if (event.getPointerCount() >= 2
                        || host.scaleDetector().isInProgress()) {
                    return true;
                }
            }
        }
        // Toque curto sem arrastar abre o teclado;
        // arrastar rola/seleciona, toque longo e menu.
        if (event.getActionMasked()
                == MotionEvent.ACTION_DOWN) {
            downX = event.getX();
            downY = event.getY();
            downAt = event.getEventTime();
        } else if (event.getActionMasked()
                == MotionEvent.ACTION_UP
                && host.terminalInputListener() != null
                && host.terminalInputEnabled()
                && event.getEventTime() - downAt < 300
                && Math.abs(event.getX() - downX)
                        < Theme.dp(getContext(), 12)
                && Math.abs(event.getY() - downY)
                        < Theme.dp(getContext(), 12)) {
            host.focusTerminal(this);
        }
        return super.onTouchEvent(event);
    }

    @Override public boolean onKeyDown(int keyCode,
            KeyEvent event) {
        if (host.terminalInputListener() != null
                && host.terminalInputEnabled()
                && host.terminalInputListener().onTerminalKey(
                        keyCode, event)) {
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }
}
