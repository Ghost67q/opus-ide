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
 * Inspecao e interacao da tela do guest no Preview, pra IA
 * (dado bruto em JSON, nada de UI). Classe propria, fora do
 * sandbox e fora do MCP: o sandbox so expoe a sessao minima
 * (decor/activity/pilha/back/loader) e o MCP so conversa
 * com esta classe pelo host.
 *
 * So atua com preview iniciado: sem sessao/decor, toda
 * operacao devolve erro nomeado em JSON, nunca excecao pra
 * cima. Excecao do guest durante snapshot/action vira campo
 * error do resultado; sessao e IDE seguem vivas.
 *
 * Deve rodar na thread principal do processo onde o guest
 * vive (IDE no embutido, :preview no isolado).
 */
public final class PreviewInspector {

    final InspectorAction actions = new InspectorAction(this);
    final InspectorTargets targets = new InspectorTargets(this);
    final InspectorSnapshot snapshotter = new InspectorSnapshot(this);

    /** Sessao minima do guest, exposta pelo runner. */
    public interface Session {
        boolean running();
        /** Decor da tela do topo, ou null sem tela. */
        View decor();
        Activity activity();
        List<String> stackNames();
        ClassLoader guestClassLoader();
        boolean back();
        String lastError();
        long lastErrorAtMs();
        /** isolated | embedded */
        String mode();
    }

    static final int DEFAULT_MAX_NODES = 350;
    static final int HARD_MAX_NODES = 1500;
    static final int DEFAULT_MAX_DEPTH = 40;
    static final int HARD_MAX_DEPTH = 64;
    static final int DEFAULT_MAX_TEXT = 240;
    static final int HARD_MAX_TEXT = 2000;
    /** Teto aproximado do payload: o resultado isolado volta
     *  por Binder (transacao ~1MB); estourar derrubaria a
     *  resposta, entao o snapshot corta antes, declarado. */
    static final int PAYLOAD_BUDGET_CHARS = 600000;

    final Session session;

    public PreviewInspector(Session session) {
        this.session = session;
    }

    // ---------- snapshot ----------

    public JSONObject inspect(JSONObject options) {
        JSONObject out = new JSONObject();
        try {
            String guard = guard();
            if (guard != null) return error(out, guard);
            JSONObject opts = options == null
                    ? new JSONObject() : options;
            int maxNodes = clamp(opts.optInt("maxNodes",
                    DEFAULT_MAX_NODES), 1, HARD_MAX_NODES);
            int maxDepth = clamp(opts.optInt("maxDepth",
                    DEFAULT_MAX_DEPTH), 0, HARD_MAX_DEPTH);
            int maxText = clamp(opts.optInt("maxText",
                    DEFAULT_MAX_TEXT), 0, HARD_MAX_TEXT);
            boolean includeInvisible = opts.optBoolean(
                    "includeInvisible", true);

            List<View> roots = guestRoots();
            if (roots.isEmpty()) {
                return error(out, "preview running but no guest"
                        + " window/decor available yet");
            }
            InspectorSnapshot.InspectorCounter counter = new InspectorSnapshot.InspectorCounter();
            JSONArray windows = new JSONArray();
            for (int w = 0; w < roots.size(); w++) {
                View root = roots.get(w);
                JSONObject window = new JSONObject();
                window.put("window", w);
                window.put("rootType", root.getClass().getName());
                int[] loc = new int[2];
                try {
                    root.getLocationInWindow(loc);
                } catch (Throwable ignored) {}
                window.put("x", loc[0]);
                window.put("y", loc[1]);
                window.put("width", root.getWidth());
                window.put("height", root.getHeight());
                window.put("focused", root.hasWindowFocus());
                window.put("root", node(root, "w" + w + ":",
                        0, maxDepth, maxNodes, maxText,
                        includeInvisible, counter));
                windows.put(window);
                if (counter.truncated) break;
            }
            out.put("ok", true);
            out.put("mode", session.mode());
            out.put("topActivity", topActivity());
            out.put("stack", new JSONArray(
                    session.stackNames()));
            out.put("windows", windows);
            out.put("nodeCount", counter.nodes);
            out.put("truncated", counter.truncated);
            if (counter.truncated) {
                out.put("truncatedReason", counter.reason);
            }
            putLastError(out);
            return out;
        } catch (Throwable e) {
            return error(out, "inspect failed: " + describe(e));
        }
    }

    /** Busca sobre snapshot fresco: devolve so os matches. */
    public JSONObject find(JSONObject query) {
        JSONObject out = new JSONObject();
        try {
            String guard = guard();
            if (guard != null) return error(out, guard);
            JSONObject q = query == null
                    ? new JSONObject() : query;
            JSONObject snapshotOptions = new JSONObject();
            snapshotOptions.put("maxNodes", clamp(
                    q.optInt("maxNodes", HARD_MAX_NODES),
                    1, HARD_MAX_NODES));
            snapshotOptions.put("maxDepth", clamp(
                    q.optInt("maxDepth", HARD_MAX_DEPTH),
                    0, HARD_MAX_DEPTH));
            snapshotOptions.put("maxText", clamp(
                    q.optInt("maxText", HARD_MAX_TEXT),
                    0, HARD_MAX_TEXT));
            snapshotOptions.put("includeInvisible", true);
            JSONObject snapshot = inspect(snapshotOptions);
            if (!snapshot.optBoolean("ok")) return snapshot;
            JSONObject result = search(snapshot, q);
            result.put("mode", session.mode());
            result.put("topActivity", topActivity());
            result.put("snapshotTruncated",
                    snapshot.optBoolean("truncated"));
            putLastError(result);
            return result;
        } catch (Throwable e) {
            return error(out, "find failed: " + describe(e));
        }
    }

    public static JSONObject search(JSONObject snapshot,
    JSONObject query) { return InspectorSearch.search(snapshot, query); }

    static void searchNode(JSONObject node,
    List<String> ancestors, String text, String type,
    String id, boolean visibleOnly,
    boolean clickableOnly, boolean enabledOnly,
    int limit, JSONArray matches, int[] total)
    throws Exception { InspectorSearch.searchNode(node, ancestors, text, type, id, visibleOnly, clickableOnly, enabledOnly, limit, matches, total); }

    public JSONObject action(JSONObject request) { return actions.action(request); }

    JSONObject finishAction(JSONObject out,
    View target) { return actions.finishAction(out, target); }

    JSONObject guestError(JSONObject out,
    String action, Throwable e) { return actions.guestError(out, action, e); }

    /** Null = pode atuar; senao motivo nomeado. */
    String guard() { return targets.guard(); }

    String topActivity() { return targets.topActivity(); }

    void putLastError(JSONObject out) { targets.putLastError(out); }

    List<View> guestRoots() { return targets.guestRoots(); }

    boolean isGuestRoot(View root) { return targets.isGuestRoot(root); }

    List<View> windowRoots() { return targets.windowRoots(); }

    View rootAt(int x, int y) { return targets.rootAt(x, y); }

    View rootOf(View view) { return targets.rootOf(view); }

    String refOf(View view) { return targets.refOf(view); }

    View resolveTarget(JSONObject req,
    JSONObject out) { return targets.resolveTarget(req, out); }

    View resolveRef(String ref) { return targets.resolveRef(ref); }

    View findView(View view, String text, String type,
    String id, int index, int[] seen) { return targets.findView(view, text, type, id, index, seen); }

    boolean matches(View view, String text,
    String type, String id) { return targets.matches(view, text, type, id); }

    JSONObject node(View view, String ref, int depth,
    int maxDepth, int maxNodes, int maxText,
    boolean includeInvisible, InspectorSnapshot.InspectorCounter counter)
    throws Exception { return snapshotter.node(view, ref, depth, maxDepth, maxNodes, maxText, includeInvisible, counter); }

    JSONObject shallow(View view, String ref) { return snapshotter.shallow(view, ref); }

    JSONObject shallow(View view, String ref,
    int maxText) { return snapshotter.shallow(view, ref, maxText); }

    String idName(View view) { return snapshotter.idName(view); }

    int[] centerInWindow(View view) { return actions.centerInWindow(view); }

    boolean dispatchTap(View root, int windowX,
    int windowY) { return actions.dispatchTap(root, windowX, windowY); }

    void dispatchSwipe(View target, int dx, int dy) { actions.dispatchSwipe(target, dx, dy); }

    // ---------- util ----------

    static JSONObject error(JSONObject out,
                                    String message) {
        try {
            out.put("ok", false);
            out.put("error", message);
        } catch (Throwable ignored) {}
        return out;
    }

    static String describe(Throwable e) {
        if (e == null) return "unknown";
        Throwable cause = e;
        int hops = 0;
        while (cause.getCause() != null
                && cause.getCause() != cause && hops++ < 8) {
            cause = cause.getCause();
        }
        String message = cause.getMessage();
        String type = cause.getClass().getName();
        return cap(message == null || message.isEmpty()
                ? type : type + ": " + message, 500);
    }

    static String cap(String value, int max) {
        if (value == null) return "";
        if (max <= 0) return "";
        return value.length() <= max ? value
                : value.substring(0, max) + "…";
    }

    static String lower(String value) {
        return value == null ? ""
                : value.toLowerCase(java.util.Locale.US);
    }

    static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}
