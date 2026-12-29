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
 * Alvos do PreviewInspector: guardas, raizes do
 * guest, refs estaveis e resolucao de view.
 */
final class InspectorTargets {

    final PreviewInspector inspector;

    InspectorTargets(PreviewInspector inspector) {
        this.inspector = inspector;
    }

    // ---------- guardas e resolucao ----------

    /** Null = pode atuar; senao motivo nomeado. */
    String guard() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            return "preview inspector must run on the"
                    + " guest main thread";
        }
        if (inspector.session == null) {
            return "preview inspector has no session";
        }
        try {
            if (!inspector.session.running()) {
                return "preview not running: start it with"
                        + " preview_run first";
            }
            if (inspector.session.decor() == null
                    && inspector.session.activity() == null) {
                return "preview running but guest screen not"
                        + " ready yet (no decor/activity)";
            }
        } catch (Throwable e) {
            return "preview session unavailable: "
                    + inspector.describe(e);
        }
        return null;
    }

    String topActivity() {
        try {
            List<String> stack = inspector.session.stackNames();
            return stack == null || stack.isEmpty() ? ""
                    : stack.get(stack.size() - 1);
        } catch (Throwable e) {
            return "";
        }
    }

    void putLastError(JSONObject out) {
        try {
            String last = inspector.session.lastError();
            if (last != null && !last.isEmpty()) {
                JSONObject error = new JSONObject();
                error.put("message", inspector.cap(last, 500));
                error.put("atMs", inspector.session.lastErrorAtMs());
                out.put("lastGuestError", error);
            }
        } catch (Throwable ignored) {}
    }

    /**
     * Raizes do guest: decor da tela do topo + janelas
     * extras dele (dialogo/popup). Janela da IDE (pill,
     * tela do projeto) nunca entra: filtro por contexto
     * do guest.
     */
    List<View> guestRoots() {
        List<View> roots = new ArrayList<View>();
        View decor = null;
        try {
            decor = inspector.session.decor();
        } catch (Throwable ignored) {}
        if (decor != null) roots.add(decor);
        for (View root : windowRoots()) {
            if (root == null || roots.contains(root)) continue;
            if (isGuestRoot(root)) roots.add(root);
        }
        if (roots.isEmpty()) {
            try {
                Activity activity = inspector.session.activity();
                if (activity != null
                        && activity.getWindow() != null) {
                    View fallback = activity.getWindow()
                            .getDecorView();
                    if (fallback != null) roots.add(fallback);
                }
            } catch (Throwable ignored) {}
        }
        return roots;
    }

    boolean isGuestRoot(View root) {
        try {
            Activity activity = inspector.session.activity();
            ClassLoader guest = inspector.session.guestClassLoader();
            Context context = root.getContext();
            int hops = 0;
            while (context != null && hops++ < 12) {
                if (activity != null && context == activity) {
                    return true;
                }
                String name = context.getClass().getName();
                if (name.startsWith(
                        "com.opus.engine.sandbox.")) {
                    return true;
                }
                if (guest != null && context.getClass()
                        .getClassLoader() == guest) {
                    return true;
                }
                if (context instanceof ContextWrapper) {
                    Context base = ((ContextWrapper) context)
                            .getBaseContext();
                    if (base == context) break;
                    context = base;
                } else {
                    break;
                }
            }
        } catch (Throwable ignored) {}
        return false;
    }

    /** Raizes de janela do processo (reflexao guardada). */
    List<View> windowRoots() {
        List<View> roots = new ArrayList<View>();
        try {
            Class<?> global = Class.forName(
                    "android.view.WindowManagerGlobal");
            Method getInstance = global.getMethod(
                    "getInstance");
            Object instance = getInstance.invoke(null);
            Field viewsField = global.getDeclaredField(
                    "mViews");
            viewsField.setAccessible(true);
            Object views = viewsField.get(instance);
            if (views instanceof List) {
                for (Object view : (List<?>) views) {
                    if (view instanceof View) {
                        roots.add((View) view);
                    }
                }
            }
        } catch (Throwable ignored) {
            // Sem reflexao: so o decor, declarado no
            // snapshot pelo numero de janelas.
        }
        return roots;
    }

    View rootAt(int x, int y) {
        View fallback = null;
        for (View root : guestRoots()) {
            int[] loc = new int[2];
            try {
                root.getLocationInWindow(loc);
            } catch (Throwable ignored) {}
            if (x >= loc[0] && x < loc[0] + root.getWidth()
                    && y >= loc[1]
                    && y < loc[1] + root.getHeight()) {
                fallback = root;
            }
        }
        if (fallback != null) return fallback;
        List<View> roots = guestRoots();
        return roots.isEmpty() ? null : roots.get(0);
    }

    View rootOf(View view) {
        View current = view;
        ViewParent parent = view.getParent();
        int hops = 0;
        while (parent instanceof View && hops++ < 200) {
            current = (View) parent;
            parent = current.getParent();
        }
        return current;
    }

    /** Ref atual da view (w<jan>:<indices>), ou "". */
    String refOf(View view) {
        try {
            List<View> roots = guestRoots();
            List<Integer> path = new ArrayList<Integer>();
            View current = view;
            int hops = 0;
            while (current != null && hops++ < 200) {
                int rootIndex = roots.indexOf(current);
                if (rootIndex >= 0) {
                    StringBuilder ref = new StringBuilder();
                    ref.append("w").append(rootIndex)
                            .append(":");
                    for (int i = path.size() - 1; i >= 0; i--) {
                        if (i < path.size() - 1) ref.append(".");
                        ref.append(path.get(i));
                    }
                    return ref.toString();
                }
                ViewParent parent = current.getParent();
                if (!(parent instanceof ViewGroup)) break;
                path.add(((ViewGroup) parent)
                        .indexOfChild(current));
                current = (View) parent;
            }
        } catch (Throwable ignored) {}
        return "";
    }

    View resolveTarget(JSONObject req,
                               JSONObject out) {
        String ref = req.optString("ref", "");
        if (!ref.isEmpty()) {
            View byRef = resolveRef(ref);
            if (byRef == null) {
                inspector.error(out, "ref not found in current"
                        + " hierarchy: " + ref
                        + " (snapshot again; layout may"
                        + " have changed)");
            }
            return byRef;
        }
        String text = inspector.lower(req.optString("text", ""));
        String type = inspector.lower(req.optString("type", ""));
        String id = req.optString("id", "");
        boolean hasSelector = !text.isEmpty()
                || !type.isEmpty() || !id.isEmpty();
        if (!hasSelector) {
            if ("scroll".equals(req.optString("action", ""))) {
                List<View> roots = guestRoots();
                return roots.isEmpty() ? null : roots.get(0);
            }
            inspector.error(out, "target required: ref (from"
                    + " preview_inspect/preview_find) or"
                    + " text/type/id selector");
            return null;
        }
        int index = inspector.clamp(req.optInt("index", 0), 0, 10000);
        int[] seen = new int[1];
        for (View root : guestRoots()) {
            View found = findView(root, text, type, id,
                    index, seen);
            if (found != null) return found;
        }
        return null;
    }

    View resolveRef(String ref) {
        try {
            int colon = ref.indexOf(':');
            if (colon < 1 || ref.charAt(0) != 'w') return null;
            int window = Integer.parseInt(
                    ref.substring(1, colon));
            List<View> roots = guestRoots();
            if (window < 0 || window >= roots.size()) {
                return null;
            }
            View current = roots.get(window);
            String path = ref.substring(colon + 1);
            if (path.isEmpty()) return current;
            for (String part : path.split("\\.")) {
                if (!(current instanceof ViewGroup)) {
                    return null;
                }
                int index = Integer.parseInt(part);
                ViewGroup group = (ViewGroup) current;
                if (index < 0
                        || index >= group.getChildCount()) {
                    return null;
                }
                current = group.getChildAt(index);
                if (current == null) return null;
            }
            return current;
        } catch (Throwable e) {
            return null;
        }
    }

    View findView(View view, String text, String type,
                          String id, int index, int[] seen) {
        if (view == null) return null;
        if (matches(view, text, type, id)) {
            if (seen[0]++ == index) return view;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = findView(group.getChildAt(i),
                        text, type, id, index, seen);
                if (found != null) return found;
            }
        }
        return null;
    }

    boolean matches(View view, String text,
                            String type, String id) {
        if (!type.isEmpty() && !inspector.lower(
                view.getClass().getName()).contains(type)) {
            return false;
        }
        if (!id.isEmpty()) {
            String idName = inspector.idName(view);
            if (!id.equals(idName) && !id.equals(
                    String.valueOf(view.getId()))) {
                return false;
            }
        }
        if (!text.isEmpty()) {
            String hay = "";
            if (view instanceof TextView) {
                CharSequence value =
                        ((TextView) view).getText();
                hay += value == null ? "" : value.toString();
                CharSequence hint =
                        ((TextView) view).getHint();
                hay += "\n" + (hint == null ? ""
                        : hint.toString());
            }
            CharSequence desc = view.getContentDescription();
            hay += "\n" + (desc == null ? ""
                    : desc.toString());
            if (!inspector.lower(hay).contains(text)) return false;
        }
        return true;
    }
}
