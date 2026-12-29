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
 * Snapshot de um no da hierarquia do guest:
 * campos, limites de texto/profundidade e id.
 */
final class InspectorSnapshot {

    final PreviewInspector inspector;

    InspectorSnapshot(PreviewInspector inspector) {
        this.inspector = inspector;
    }

// ---------- snapshot de um no ----------

static final class InspectorCounter {
    int nodes;
    int chars;
    boolean truncated;
    String reason = "";
}

    JSONObject node(View view, String ref, int depth,
            int maxDepth, int maxNodes, int maxText,
            boolean includeInvisible, InspectorCounter counter)
            throws Exception {
        JSONObject out = shallow(view, ref, maxText);
        counter.nodes++;
        counter.chars += 420;
        if (counter.nodes >= maxNodes) {
            counter.truncated = true;
            counter.reason = "maxNodes=" + maxNodes;
            return out;
        }
        if (counter.chars > PreviewInspector.PAYLOAD_BUDGET_CHARS) {
            counter.truncated = true;
            counter.reason = "payload budget";
            return out;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            out.put("childCount", group.getChildCount());
            if (depth >= maxDepth) {
                if (group.getChildCount() > 0) {
                    counter.truncated = true;
                    counter.reason = "maxDepth=" + maxDepth;
                }
                return out;
            }
            JSONArray children = new JSONArray();
            for (int i = 0; i < group.getChildCount(); i++) {
                View child = group.getChildAt(i);
                if (child == null) continue;
                if (!includeInvisible
                        && child.getVisibility() != View.VISIBLE) {
                    continue;
                }
                String childRef = ref.endsWith(":")
                        ? ref + i : ref + "." + i;
                children.put(node(child, childRef, depth + 1,
                        maxDepth, maxNodes, maxText,
                        includeInvisible, counter));
                if (counter.truncated) break;
            }
            out.put("children", children);
        }
        return out;
    }

    JSONObject shallow(View view, String ref) {
        return shallow(view, ref, inspector.DEFAULT_MAX_TEXT);
    }

    JSONObject shallow(View view, String ref,
                               int maxText) {
        JSONObject out = new JSONObject();
        try {
            out.put("ref", ref);
            out.put("type", view.getClass().getName());
            out.put("id", view.getId());
            String idName = idName(view);
            if (!idName.isEmpty()) out.put("idName", idName);
            int[] loc = new int[2];
            try {
                view.getLocationInWindow(loc);
            } catch (Throwable ignored) {}
            JSONObject bounds = new JSONObject();
            bounds.put("x", loc[0]);
            bounds.put("y", loc[1]);
            bounds.put("width", view.getWidth());
            bounds.put("height", view.getHeight());
            bounds.put("right", loc[0] + view.getWidth());
            bounds.put("bottom", loc[1] + view.getHeight());
            out.put("bounds", bounds);
            JSONObject relative = new JSONObject();
            relative.put("left", view.getLeft());
            relative.put("top", view.getTop());
            relative.put("right", view.getRight());
            relative.put("bottom", view.getBottom());
            out.put("relative", relative);
            JSONObject padding = new JSONObject();
            padding.put("left", view.getPaddingLeft());
            padding.put("top", view.getPaddingTop());
            padding.put("right", view.getPaddingRight());
            padding.put("bottom", view.getPaddingBottom());
            out.put("padding", padding);
            ViewGroup.LayoutParams params =
                    view.getLayoutParams();
            if (params != null) {
                JSONObject layout = new JSONObject();
                layout.put("width", params.width);
                layout.put("height", params.height);
                if (params instanceof
                        ViewGroup.MarginLayoutParams) {
                    ViewGroup.MarginLayoutParams margin =
                            (ViewGroup.MarginLayoutParams)
                                    params;
                    JSONObject margins = new JSONObject();
                    margins.put("left", margin.leftMargin);
                    margins.put("top", margin.topMargin);
                    margins.put("right", margin.rightMargin);
                    margins.put("bottom",
                            margin.bottomMargin);
                    layout.put("margin", margins);
                }
                if (params instanceof
                        LinearLayout.LayoutParams) {
                    LinearLayout.LayoutParams linear =
                            (LinearLayout.LayoutParams) params;
                    layout.put("weight", linear.weight);
                    layout.put("gravity", linear.gravity);
                }
                out.put("layout", layout);
            }
            out.put("visibility", view.getVisibility()
                    == View.VISIBLE ? "visible"
                    : view.getVisibility() == View.INVISIBLE
                            ? "invisible" : "gone");
            out.put("alpha", view.getAlpha());
            out.put("enabled", view.isEnabled());
            out.put("clickable", view.isClickable());
            out.put("longClickable", view.isLongClickable());
            out.put("focusable", view.isFocusable());
            out.put("focused", view.isFocused());
            out.put("selected", view.isSelected());
            out.put("scrollX", view.getScrollX());
            out.put("scrollY", view.getScrollY());
            out.put("canScrollVertically",
                    view.canScrollVertically(1)
                    || view.canScrollVertically(-1));
            out.put("canScrollHorizontally",
                    view.canScrollHorizontally(1)
                    || view.canScrollHorizontally(-1));
            CharSequence desc = view.getContentDescription();
            if (desc != null && desc.length() > 0) {
                out.put("contentDescription",
                        inspector.cap(desc.toString(), maxText));
            }
            if (view instanceof Checkable) {
                out.put("checked",
                        ((Checkable) view).isChecked());
            }
            if (view instanceof TextView) {
                TextView textView = (TextView) view;
                CharSequence text = textView.getText();
                out.put("text", inspector.cap(text == null ? ""
                        : text.toString(), maxText));
                CharSequence hint = textView.getHint();
                if (hint != null && hint.length() > 0) {
                    out.put("hint",
                            inspector.cap(hint.toString(), maxText));
                }
                out.put("textSizePx", textView.getTextSize());
                out.put("lines", textView.getLineCount());
                if (view instanceof EditText) {
                    out.put("inputType",
                            textView.getInputType());
                    out.put("selectionStart",
                            ((EditText) view)
                                    .getSelectionStart());
                    out.put("selectionEnd",
                            ((EditText) view)
                                    .getSelectionEnd());
                }
            }
            if (view instanceof ProgressBar) {
                ProgressBar bar = (ProgressBar) view;
                out.put("progress", bar.getProgress());
                out.put("progressMax", bar.getMax());
            }
            if (view instanceof ImageView) {
                ImageView image = (ImageView) view;
                if (image.getScaleType() != null) {
                    out.put("scaleType",
                            image.getScaleType().name());
                }
                out.put("hasDrawable",
                        image.getDrawable() != null);
            }
        } catch (Throwable e) {
            try {
                out.put("nodeError", inspector.describe(e));
            } catch (Throwable ignored) {}
        }
        return out;
    }

    String idName(View view) {
        int id = view.getId();
        if (id == View.NO_ID || id < 0) return "";
        try {
            return view.getResources()
                    .getResourceEntryName(id);
        } catch (Throwable e) {
            return "";
        }
    }
}
