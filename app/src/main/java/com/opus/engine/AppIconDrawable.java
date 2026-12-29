package com.opus.engine;

import java.io.File;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * XML drawable do icone (adaptive, vetor, layer-list,
 * bitmap, shape) e cores de values, resolvidos para
 * camadas de AppIcon. Separado do resolvedor de manifesto/
 * res para nenhum arquivo virar classe centralizada.
 */
final class AppIconDrawable {

    private AppIconDrawable() {}

    // ---------- XML drawable ----------

    static AppIcon.Layer resolveXml(File xmlFile, List<File> roots,
                                    File buildRoot, int depth) {
        String xml = AppIcon.read(xmlFile);
        if (xml == null || depth > 3) return new AppIcon.Layer();
        String tag = AppIcon.rootTag(xml);
        if ("adaptive-icon".equals(tag)) {
            AppIcon.Layer layer = new AppIcon.Layer();
            layer.kind = AppIcon.Kind.ADAPTIVE;
            layer.file = xmlFile;
            AppIcon.Layer bg = adaptivePart(xml, "background", roots,
                    buildRoot, depth);
            AppIcon.Layer fg = adaptivePart(xml, "foreground", roots,
                    buildRoot, depth);
            AppIcon.Layer mono = adaptivePart(xml, "monochrome", roots,
                    buildRoot, depth);
            if (bg.found()) layer.children.add(bg);
            if (fg.found()) layer.children.add(fg);
            else if (mono.found()) layer.children.add(mono);
            return layer.children.isEmpty() ? new AppIcon.Layer() : layer;
        }
        if ("vector".equals(tag)) {
            AppIcon.Layer layer = new AppIcon.Layer();
            layer.kind = AppIcon.Kind.VECTOR;
            layer.file = xmlFile;
            return layer;
        }
        if ("layer-list".equals(tag)) {
            AppIcon.Layer layer = new AppIcon.Layer();
            layer.kind = AppIcon.Kind.LAYERS;
            layer.file = xmlFile;
            Matcher items = Pattern.compile(
                    "<item\\b[^>]*>", Pattern.DOTALL).matcher(xml);
            while (items.find()) {
                String ref = AppIcon.attr(items.group(), "android:drawable");
                if (ref == null) continue;
                AppIcon.Layer child = AppIcon.resolveRef(ref, roots, buildRoot,
                        depth + 1);
                if (child.found()) layer.children.add(child);
            }
            // Item com drawable inline (shape/vector aninhado)
            // sem referência: cor sólida do shape, se houver.
            if (layer.children.isEmpty()) {
                Integer color = solidColor(xml, roots);
                if (color != null) return colorLayer(color);
            }
            return layer.children.isEmpty() ? new AppIcon.Layer() : layer;
        }
        if ("bitmap".equals(tag) || "inset".equals(tag)
                || "selector".equals(tag) || "ripple".equals(tag)) {
            String ref = AppIcon.attr(xml, "android:src");
            if (ref == null) ref = AppIcon.attr(xml, "android:drawable");
            if (ref != null) {
                return AppIcon.resolveRef(ref, roots, buildRoot, depth + 1);
            }
            return new AppIcon.Layer();
        }
        if ("shape".equals(tag)) {
            Integer color = solidColor(xml, roots);
            return color == null ? new AppIcon.Layer() : colorLayer(color);
        }
        if ("color".equals(tag)) {
            String ref = AppIcon.attr(xml, "android:color");
            if (ref != null) {
                return AppIcon.resolveRef(ref, roots, buildRoot, depth + 1);
            }
        }
        return new AppIcon.Layer();
    }

    private static AppIcon.Layer colorLayer(int color) {
        AppIcon.Layer layer = new AppIcon.Layer();
        layer.kind = AppIcon.Kind.COLOR;
        layer.color = color;
        layer.hasColor = true;
        return layer;
    }

    private static AppIcon.Layer adaptivePart(String xml, String part,
                                      List<File> roots,
                                      File buildRoot, int depth) {
        Matcher m = Pattern.compile(
                "<" + part + "\\b([^>]*?)(/>|>(.*?)</" + part + ">)",
                Pattern.DOTALL).matcher(xml);
        if (!m.find()) return new AppIcon.Layer();
        String ref = AppIcon.attr(m.group(1), "android:drawable");
        if (ref != null) {
            return AppIcon.resolveRef(ref, roots, buildRoot, depth + 1);
        }
        String inner = m.group(3);
        if (inner != null) {
            Integer color = solidColor(inner, roots);
            if (color != null) return colorLayer(color);
        }
        return new AppIcon.Layer();
    }

    private static Integer solidColor(String xml, List<File> roots) {
        Matcher m = Pattern.compile("<solid\\b[^>]*>").matcher(xml);
        if (!m.find()) return null;
        String ref = AppIcon.attr(m.group(), "android:color");
        if (ref == null) return null;
        if (ref.startsWith("#")) return parseColor(ref);
        if (ref.startsWith("@color/")) {
            return colorValue(ref.substring(7), roots);
        }
        return null;
    }



    // ---------- cores ----------

    /** @color/nome nos values dos res conhecidos. */
    static Integer colorValue(String name, List<File> roots) {
        if (name == null) return null;
        if (name.startsWith("@android:color/")
                || name.startsWith("android:")) {
            String simple = name.substring(name.lastIndexOf('/') + 1);
            if ("white".equals(simple)) return 0xFFFFFFFF;
            if ("black".equals(simple)) return 0xFF000000;
            if ("transparent".equals(simple)) return 0;
            return null;
        }
        for (File root : roots) {
            File[] dirs = root.listFiles();
            if (dirs == null) continue;
            Arrays.sort(dirs);
            for (File dir : dirs) {
                if (!dir.isDirectory()
                        || !dir.getName().startsWith("values")) {
                    continue;
                }
                File[] files = dir.listFiles();
                if (files == null) continue;
                Arrays.sort(files);
                for (File file : files) {
                    if (!file.getName().endsWith(".xml")) continue;
                    String xml = AppIcon.read(file);
                    if (xml == null) continue;
                    Matcher m = Pattern.compile(
                            "<color\\s+name=\"" + Pattern.quote(name)
                                    + "\"[^>]*>([^<]+)</color>")
                            .matcher(xml);
                    if (m.find()) {
                        String value = m.group(1).trim();
                        if (value.startsWith("#")) {
                            return parseColor(value);
                        }
                        if (value.startsWith("@color/")) {
                            return colorValue(value.substring(7),
                                    roots);
                        }
                        if (value.startsWith("@android:color/")) {
                            return colorValue(value, roots);
                        }
                    }
                }
            }
        }
        return null;
    }

    /** #RGB, #ARGB, #RRGGBB, #AARRGGBB -> ARGB. */
    static Integer parseColor(String hex) {
        if (hex == null) return null;
        String value = hex.trim();
        if (!value.startsWith("#")) return null;
        value = value.substring(1);
        try {
            if (value.length() == 3) {
                int r = Integer.parseInt(value.substring(0, 1), 16);
                int g = Integer.parseInt(value.substring(1, 2), 16);
                int b = Integer.parseInt(value.substring(2, 3), 16);
                return 0xFF000000 | (r * 17) << 16
                        | (g * 17) << 8 | (b * 17);
            }
            if (value.length() == 4) {
                int a = Integer.parseInt(value.substring(0, 1), 16);
                int r = Integer.parseInt(value.substring(1, 2), 16);
                int g = Integer.parseInt(value.substring(2, 3), 16);
                int b = Integer.parseInt(value.substring(3, 4), 16);
                return (a * 17) << 24 | (r * 17) << 16
                        | (g * 17) << 8 | (b * 17);
            }
            if (value.length() == 6) {
                return 0xFF000000
                        | (int) Long.parseLong(value, 16);
            }
            if (value.length() == 8) {
                return (int) Long.parseLong(value, 16);
            }
        } catch (Exception ignored) {
        }
        return null;
    }

}
