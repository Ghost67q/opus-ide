package com.opus.engine.preview;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.os.Looper;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.inputmethod.EditorInfo;
import android.widget.Checkable;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import org.json.JSONArray;
import org.json.JSONObject;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/**
 * Interacao do PreviewInspector: acao pedida pela
 * IA (toque, swipe, texto, foco) com guardas da sessao.
 */
final class InspectorAction {

    final PreviewInspector inspector;

    InspectorAction(PreviewInspector inspector) {
        this.inspector = inspector;
    }

    // ---------- interacao ----------

    public JSONObject action(JSONObject request) {
        JSONObject out = new JSONObject();
        ClassLoader previous = Thread.currentThread()
                .getContextClassLoader();
        try {
            String guard = inspector.guard();
            if (guard != null) return inspector.error(out, guard);
            JSONObject req = request == null
                    ? new JSONObject() : request;
            String action = req.optString("action", "");
            if (action.isEmpty()) {
                return inspector.error(out, "action is required"
                        + " (click, longClick, tap, setText,"
                        + " focus, scroll, back, key,"
                        + " editorAction)");
            }
            ClassLoader guest = inspector.session.guestClassLoader();
            if (guest != null) {
                Thread.currentThread()
                        .setContextClassLoader(guest);
            }
            out.put("action", action);
            out.put("mode", inspector.session.mode());
            out.put("topActivityBefore", inspector.topActivity());
            out.put("stackSizeBefore",
                    inspector.session.stackNames().size());

            if ("back".equals(action)) {
                boolean handled = inspector.session.back();
                out.put("ok", true);
                out.put("performed", handled);
                return finishAction(out, null);
            }
            if ("tap".equals(action)) {
                if (!req.has("x") || !req.has("y")) {
                    return inspector.error(out,
                            "tap requires x and y"
                            + " (window coordinates)");
                }
                int x = req.optInt("x");
                int y = req.optInt("y");
                View root = inspector.rootAt(x, y);
                if (root == null) {
                    return inspector.error(out, "no guest window at"
                            + " (" + x + "," + y + ")");
                }
                boolean handled = dispatchTap(root, x, y);
                out.put("ok", true);
                out.put("performed", handled);
                out.put("x", x);
                out.put("y", y);
                return finishAction(out, null);
            }
            if ("key".equals(action)) {
                int keyCode = req.optInt("keyCode", -1);
                if (keyCode < 0) {
                    return inspector.error(out, "key requires keyCode");
                }
                Activity activity = inspector.session.activity();
                boolean handled = false;
                if (activity != null) {
                    boolean down = activity.dispatchKeyEvent(
                            new KeyEvent(KeyEvent.ACTION_DOWN,
                                    keyCode));
                    boolean up = activity.dispatchKeyEvent(
                            new KeyEvent(KeyEvent.ACTION_UP,
                                    keyCode));
                    handled = down || up;
                }
                out.put("ok", true);
                out.put("performed", handled);
                out.put("keyCode", keyCode);
                return finishAction(out, null);
            }

            View target = inspector.resolveTarget(req, out);
            if (target == null) {
                if (!out.has("error")) {
                    inspector.error(out, "target not found (ref/text/"
                            + "type/id did not match any view"
                            + " in the current hierarchy)");
                }
                return out;
            }
            out.put("target", inspector.shallow(target, inspector.refOf(target)));

            if ("click".equals(action)) {
                boolean performed = false;
                String method = "performClick";
                try {
                    performed = target.performClick();
                } catch (Throwable e) {
                    return guestError(out, action, e);
                }
                if (!performed) {
                    method = "touch";
                    int[] center = centerInWindow(target);
                    View root = inspector.rootOf(target);
                    performed = root != null && dispatchTap(
                            root, center[0], center[1]);
                }
                out.put("ok", true);
                out.put("performed", performed);
                out.put("method", method);
                return finishAction(out, target);
            }
            if ("longClick".equals(action)) {
                boolean performed;
                try {
                    performed = target.performLongClick();
                } catch (Throwable e) {
                    return guestError(out, action, e);
                }
                out.put("ok", true);
                out.put("performed", performed);
                return finishAction(out, target);
            }
            if ("setText".equals(action)) {
                if (!(target instanceof TextView)) {
                    return inspector.error(out, "setText target is not"
                            + " a TextView/EditText: "
                            + target.getClass().getName());
                }
                if (!req.has("text")) {
                    return inspector.error(out, "setText requires text");
                }
                TextView textView = (TextView) target;
                String value = req.optString("text", "");
                if (req.optBoolean("append", false)) {
                    CharSequence current = textView.getText();
                    value = (current == null ? ""
                            : current.toString()) + value;
                }
                try {
                    textView.setText(value);
                    if (textView instanceof EditText) {
                        ((EditText) textView).setSelection(
                                value.length());
                    }
                } catch (Throwable e) {
                    return guestError(out, action, e);
                }
                // Sem roubar foco: so foca se pedido.
                if (req.optBoolean("focus", false)) {
                    try {
                        target.requestFocus();
                    } catch (Throwable ignored) {}
                }
                out.put("ok", true);
                out.put("performed", true);
                out.put("text", inspector.cap(value, inspector.DEFAULT_MAX_TEXT));
                return finishAction(out, target);
            }
            if ("focus".equals(action)) {
                boolean performed = false;
                try {
                    performed = target.requestFocus();
                } catch (Throwable e) {
                    return guestError(out, action, e);
                }
                out.put("ok", true);
                out.put("performed", performed);
                return finishAction(out, target);
            }
            if ("scroll".equals(action)) {
                int dx = req.optInt("dx", 0);
                int dy = req.optInt("dy", 0);
                if (dx == 0 && dy == 0) {
                    return inspector.error(out, "scroll requires dx"
                            + " and/or dy (pixels)");
                }
                int beforeX = target.getScrollX();
                int beforeY = target.getScrollY();
                String method = "scrollBy";
                try {
                    target.scrollBy(dx, dy);
                } catch (Throwable e) {
                    return guestError(out, action, e);
                }
                if (target.getScrollX() == beforeX
                        && target.getScrollY() == beforeY) {
                    // Lista/recycler nao rola por scrollBy:
                    // gesto de arrasto no centro do alvo.
                    method = "swipe";
                    dispatchSwipe(target, dx, dy);
                }
                out.put("ok", true);
                out.put("performed",
                        target.getScrollX() != beforeX
                        || target.getScrollY() != beforeY
                        || "swipe".equals(method));
                out.put("method", method);
                out.put("scrollX", target.getScrollX());
                out.put("scrollY", target.getScrollY());
                return finishAction(out, target);
            }
            if ("editorAction".equals(action)) {
                if (!(target instanceof TextView)) {
                    return inspector.error(out, "editorAction target"
                            + " is not a TextView/EditText: "
                            + target.getClass().getName());
                }
                int ime = req.optInt("imeAction",
                        EditorInfo.IME_ACTION_DONE);
                boolean performed;
                try {
                    // onEditorAction e void no TextView:
                    // dispara o listener do guest; performed
                    // = entregue sem excecao.
                    ((TextView) target).onEditorAction(ime);
                    performed = true;
                } catch (Throwable e) {
                    return guestError(out, action, e);
                }
                out.put("ok", true);
                out.put("performed", performed);
                out.put("imeAction", ime);
                return finishAction(out, target);
            }
            return inspector.error(out, "unknown action: " + action);
        } catch (Throwable e) {
            return inspector.error(out, "action failed: " + inspector.describe(e));
        } finally {
            Thread.currentThread()
                    .setContextClassLoader(previous);
        }
    }

    JSONObject finishAction(JSONObject out,
                                    View target) {
        try {
            out.put("topActivityAfter", inspector.topActivity());
            out.put("stackSizeAfter",
                    inspector.session.stackNames().size());
            if (target != null && target.isAttachedToWindow()) {
                out.put("targetAfter",
                        inspector.shallow(target, inspector.refOf(target)));
            }
            inspector.putLastError(out);
        } catch (Throwable ignored) {}
        return out;
    }

    JSONObject guestError(JSONObject out,
                                  String action, Throwable e) {
        try {
            out.put("ok", false);
            out.put("performed", false);
            out.put("error", "guest threw during " + action
                    + ": " + inspector.describe(e));
            out.put("topActivityAfter", inspector.topActivity());
            inspector.putLastError(out);
        } catch (Throwable ignored) {}
        return out;
    }

    // ---------- toque sintetico ----------

    int[] centerInWindow(View view) {
        int[] loc = new int[2];
        try {
            view.getLocationInWindow(loc);
        } catch (Throwable ignored) {}
        return new int[]{loc[0] + view.getWidth() / 2,
                loc[1] + view.getHeight() / 2};
    }

    boolean dispatchTap(View root, int windowX,
                                int windowY) {
        int[] loc = new int[2];
        try {
            root.getLocationInWindow(loc);
        } catch (Throwable ignored) {}
        float x = windowX - loc[0];
        float y = windowY - loc[1];
        long now = SystemClock.uptimeMillis();
        MotionEvent down = MotionEvent.obtain(now, now,
                MotionEvent.ACTION_DOWN, x, y, 0);
        MotionEvent up = MotionEvent.obtain(now, now + 60,
                MotionEvent.ACTION_UP, x, y, 0);
        try {
            boolean handled = root.dispatchTouchEvent(down);
            handled = root.dispatchTouchEvent(up) || handled;
            return handled;
        } catch (Throwable e) {
            return false;
        } finally {
            down.recycle();
            up.recycle();
        }
    }

    void dispatchSwipe(View target, int dx, int dy) {
        View root = inspector.rootOf(target);
        if (root == null) return;
        int[] center = centerInWindow(target);
        int[] loc = new int[2];
        try {
            root.getLocationInWindow(loc);
        } catch (Throwable ignored) {}
        float startX = center[0] - loc[0];
        float startY = center[1] - loc[1];
        float endX = startX - dx;
        float endY = startY - dy;
        long now = SystemClock.uptimeMillis();
        MotionEvent down = MotionEvent.obtain(now, now,
                MotionEvent.ACTION_DOWN, startX, startY, 0);
        try {
            root.dispatchTouchEvent(down);
            int steps = 6;
            for (int i = 1; i <= steps; i++) {
                float x = startX + (endX - startX) * i / steps;
                float y = startY + (endY - startY) * i / steps;
                MotionEvent move = MotionEvent.obtain(now,
                        now + i * 16, MotionEvent.ACTION_MOVE,
                        x, y, 0);
                try {
                    root.dispatchTouchEvent(move);
                } finally {
                    move.recycle();
                }
            }
            MotionEvent up = MotionEvent.obtain(now,
                    now + (steps + 1) * 16,
                    MotionEvent.ACTION_UP, endX, endY, 0);
            try {
                root.dispatchTouchEvent(up);
            } finally {
                up.recycle();
            }
        } catch (Throwable ignored) {
        } finally {
            down.recycle();
        }
    }
}
