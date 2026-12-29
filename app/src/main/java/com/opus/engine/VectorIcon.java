package com.opus.engine;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Modelo de um vector drawable (ícone XML), parseado sem
 * Android para fixture JVM poder provar. Quem desenha é o
 * renderer da tela com o PathDataParser existente.
 * Cobre path (fill/stroke/alpha), group (scale/translate/
 * rotation/pivot) e clip-path simples; gradiente e attr de
 * tema viram cor de fallback declarada, nunca chute.
 */
public final class VectorIcon {

    public static final class PathItem {
        public String pathData = "";
        public Integer fillColor;
        public Integer strokeColor;
        public float strokeWidth;
        public float fillAlpha = 1f;
        public float strokeAlpha = 1f;
        public String strokeLineCap = "";
        public String strokeLineJoin = "";
        public boolean evenOdd;
        // Transformação acumulada dos groups pais.
        public float scaleX = 1f, scaleY = 1f;
        public float translateX, translateY;
        public float rotation, pivotX, pivotY;
        public String clipPathData = "";
    }

    public float viewportWidth = 108f;
    public float viewportHeight = 108f;
    public final List<PathItem> paths = new ArrayList<PathItem>();

    private VectorIcon() {}

    public static VectorIcon parse(File file, List<File> resRoots) {
        String xml = AppIcon.read(file);
        return xml == null ? null : parse(xml, resRoots);
    }

    public static VectorIcon parse(String xml, List<File> resRoots) {
        if (xml == null || !"vector".equals(AppIcon.rootTag(xml))) {
            return null;
        }
        VectorIcon icon = new VectorIcon();
        Matcher root = Pattern.compile("<vector\\b([^>]*)>",
                Pattern.DOTALL).matcher(xml);
        if (root.find()) {
            icon.viewportWidth = floatAttr(root.group(1),
                    "android:viewportWidth", 108f);
            icon.viewportHeight = floatAttr(root.group(1),
                    "android:viewportHeight", 108f);
        }
        parseChildren(xml, resRoots, icon, new Transform());
        return icon.paths.isEmpty() ? null : icon;
    }

    private static final class Transform {
        float scaleX = 1f, scaleY = 1f;
        float translateX, translateY;
        float rotation, pivotX, pivotY;
        String clip = "";

        Transform copy() {
            Transform t = new Transform();
            t.scaleX = scaleX; t.scaleY = scaleY;
            t.translateX = translateX; t.translateY = translateY;
            t.rotation = rotation; t.pivotX = pivotX; t.pivotY = pivotY;
            t.clip = clip;
            return t;
        }
    }

    private static final Pattern TAG = Pattern.compile(
            "<(group|path|clip-path)\\b([^>]*?)(/>|>)",
            Pattern.DOTALL);

    private static void parseChildren(String xml, List<File> roots,
                                      VectorIcon icon,
                                      Transform parent) {
        Matcher m = TAG.matcher(xml);
        while (m.find()) {
            String tag = m.group(1);
            String attrs = m.group(2);
            boolean selfClosing = "/>".equals(m.group(3));
            if ("path".equals(tag)) {
                PathItem item = new PathItem();
                item.pathData = value(attrs, "android:pathData");
                if (item.pathData.isEmpty()) continue;
                item.fillColor = color(attrs, "android:fillColor",
                        roots);
                item.strokeColor = color(attrs,
                        "android:strokeColor", roots);
                item.strokeWidth = floatAttr(attrs,
                        "android:strokeWidth", 0f);
                item.fillAlpha = floatAttr(attrs,
                        "android:fillAlpha", 1f);
                item.strokeAlpha = floatAttr(attrs,
                        "android:strokeAlpha", 1f);
                item.strokeLineCap = value(attrs,
                        "android:strokeLineCap");
                item.strokeLineJoin = value(attrs,
                        "android:strokeLineJoin");
                item.evenOdd = "evenOdd".equals(value(attrs,
                        "android:fillType"));
                item.scaleX = parent.scaleX;
                item.scaleY = parent.scaleY;
                item.translateX = parent.translateX;
                item.translateY = parent.translateY;
                item.rotation = parent.rotation;
                item.pivotX = parent.pivotX;
                item.pivotY = parent.pivotY;
                item.clipPathData = parent.clip;
                icon.paths.add(item);
            } else if ("clip-path".equals(tag)) {
                // Clip vale para os irmãos seguintes do grupo:
                // simplificação declarada, cobre o uso comum
                // de ícone (clip no início do grupo).
                parent.clip = value(attrs, "android:pathData");
            } else if ("group".equals(tag) && !selfClosing) {
                int end = matchingClose(xml, m.end(), "group");
                if (end < 0) continue;
                Transform child = parent.copy();
                child.scaleX = parent.scaleX
                        * floatAttr(attrs, "android:scaleX", 1f);
                child.scaleY = parent.scaleY
                        * floatAttr(attrs, "android:scaleY", 1f);
                child.translateX = parent.translateX
                        + floatAttr(attrs, "android:translateX", 0f);
                child.translateY = parent.translateY
                        + floatAttr(attrs, "android:translateY", 0f);
                float rotation = floatAttr(attrs,
                        "android:rotation", 0f);
                if (rotation != 0f) {
                    child.rotation = parent.rotation + rotation;
                    child.pivotX = floatAttr(attrs,
                            "android:pivotX", 0f);
                    child.pivotY = floatAttr(attrs,
                            "android:pivotY", 0f);
                }
                parseChildren(xml.substring(m.end(), end), roots,
                        icon, child);
                m.region(end, xml.length());
            }
        }
    }

    private static int matchingClose(String xml, int from, String tag) {
        Pattern p = Pattern.compile(
                "<" + tag + "\\b[^>]*?(/?)>|</" + tag + ">");
        Matcher m = p.matcher(xml);
        m.region(from, xml.length());
        int depth = 1;
        while (m.find()) {
            if (m.group().startsWith("</")) {
                depth--;
                if (depth == 0) return m.start();
            } else if (!"/".equals(m.group(1))) {
                depth++;
            }
        }
        return -1;
    }

    private static String value(String attrs, String name) {
        String v = AppIcon.attr(attrs, name);
        return v == null ? "" : v;
    }

    private static float floatAttr(String attrs, String name,
                                   float fallback) {
        String v = AppIcon.attr(attrs, name);
        if (v == null) return fallback;
        try {
            return Float.parseFloat(v.replace("dp", "").trim());
        } catch (Exception e) {
            return fallback;
        }
    }

    private static Integer color(String attrs, String name,
                                 List<File> roots) {
        String v = AppIcon.attr(attrs, name);
        if (v == null) return null;
        if (v.startsWith("#")) return AppIcon.parseColor(v);
        if (v.startsWith("@color/")) {
            return AppIcon.colorValue(v.substring(7), roots);
        }
        if (v.startsWith("@android:color/")) {
            return AppIcon.colorValue(v, roots);
        }
        // ?attr/tema e gradiente: sem cor resolvível aqui.
        return null;
    }
}
