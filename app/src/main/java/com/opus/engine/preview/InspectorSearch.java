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
 * Busca pura sobre snapshot do PreviewInspector
 * (fixture): matches por texto/tipo/ref, sem sessao.
 */
final class InspectorSearch {

    private InspectorSearch() {}

    /**
     * Busca pura sobre um snapshot ja montado (fixture):
     * text contem (text/hint/contentDescription, sem caixa),
     * type contem, id igual (entry name ou numero),
     * visibleOnly/clickableOnly/enabledOnly, limit.
     */
    public static JSONObject search(JSONObject snapshot,
                                    JSONObject query) {
        JSONObject out = new JSONObject();
        try {
            JSONObject q = query == null
                    ? new JSONObject() : query;
            String text = PreviewInspector.lower(q.optString("text", ""));
            String type = PreviewInspector.lower(q.optString("type", ""));
            String id = q.optString("id", "");
            boolean visibleOnly = q.optBoolean(
                    "visibleOnly", false);
            boolean clickableOnly = q.optBoolean(
                    "clickableOnly", false);
            boolean enabledOnly = q.optBoolean(
                    "enabledOnly", false);
            int limit = PreviewInspector.clamp(q.optInt("limit", 50), 1, 200);
            JSONArray matches = new JSONArray();
            int[] total = new int[1];
            JSONArray windows = snapshot == null ? null
                    : snapshot.optJSONArray("windows");
            if (windows != null) {
                for (int i = 0; i < windows.length(); i++) {
                    JSONObject window = windows.optJSONObject(i);
                    if (window == null) continue;
                    searchNode(window.optJSONObject("root"),
                            new ArrayList<String>(), text, type,
                            id, visibleOnly, clickableOnly,
                            enabledOnly, limit, matches, total);
                }
            }
            out.put("ok", true);
            out.put("matchCount", total[0]);
            out.put("matches", matches);
            out.put("truncated", total[0] > matches.length());
            return out;
        } catch (Throwable e) {
            return PreviewInspector.error(out, "search failed: " + PreviewInspector.describe(e));
        }
    }

    static void searchNode(JSONObject node,
            List<String> ancestors, String text, String type,
            String id, boolean visibleOnly,
            boolean clickableOnly, boolean enabledOnly,
            int limit, JSONArray matches, int[] total)
            throws Exception {
        if (node == null) return;
        boolean match = true;
        if (!text.isEmpty()) {
            String hay = PreviewInspector.lower(node.optString("text", "")
                    + "\n" + node.optString("hint", "")
                    + "\n" + node.optString(
                            "contentDescription", ""));
            match = hay.contains(text);
        }
        if (match && !type.isEmpty()) {
            match = PreviewInspector.lower(node.optString("type", ""))
                    .contains(type);
        }
        if (match && !id.isEmpty()) {
            match = id.equals(node.optString("idName", ""))
                    || id.equals(String.valueOf(
                            node.optInt("id", -1)));
        }
        if (match && visibleOnly) {
            match = "visible".equals(
                    node.optString("visibility", ""));
        }
        if (match && clickableOnly) {
            match = node.optBoolean("clickable", false);
        }
        if (match && enabledOnly) {
            match = node.optBoolean("enabled", false);
        }
        if (match) {
            total[0]++;
            if (matches.length() < limit) {
                JSONObject shallow = new JSONObject(
                        node.toString());
                shallow.remove("children");
                shallow.put("ancestors",
                        new JSONArray(ancestors));
                matches.put(shallow);
            }
        }
        JSONArray children = node.optJSONArray("children");
        if (children == null) return;
        ancestors.add(node.optString("ref", ""));
        for (int i = 0; i < children.length(); i++) {
            searchNode(children.optJSONObject(i), ancestors,
                    text, type, id, visibleOnly, clickableOnly,
                    enabledOnly, limit, matches, total);
        }
        ancestors.remove(ancestors.size() - 1);
    }
}
