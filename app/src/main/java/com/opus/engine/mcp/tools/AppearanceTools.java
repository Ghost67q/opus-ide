package com.opus.engine.mcp.tools;

import com.opus.engine.Files;
import com.opus.engine.Models;
import com.opus.engine.ProjectIcon;
import com.opus.engine.ProjectTheme;
import com.opus.engine.mcp.McpManager;
import com.opus.engine.mcp.McpTools;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;

/**
 * MCP project appearance tools: icon/photo (XML, image,
 * custom symbol), IDE symbol library and app theme
 * (colors/themes). Icon/theme read and write under the
 * effective build root / app dir (monorepo aware).
 */
public final class AppearanceTools {

    private AppearanceTools() {}

    public static JSONObject execute(McpManager manager, String name,
                                     JSONObject args) throws Exception {
        if (name.startsWith("symbols_")) {
            return symbols(manager, name, args);
        }
        Models.ProjectInfo project = McpTools.resolveProject(manager, args);
        if ("icon_get".equals(name)) {
            ProjectIcon icon = ProjectIcon.load(project.buildRoot());
            JSONObject out = new JSONObject();
            out.put("project", project.dir.getAbsolutePath())
                    .put("buildRoot", project.buildRoot().getAbsolutePath())
                    .put("appDir", project.appDir().getAbsolutePath());
            out.put("hasIcon", icon != null);
            if (icon != null) out.put("icon", iconJson(icon));
            out.put("xml", (icon == null ? new ProjectIcon() : icon)
                    .currentXml(project.dir));
            out.put("symbols", new JSONArray(ProjectIcon.SYMBOLS));
            return out;
        }
        if ("icon_set".equals(name)) {
            ProjectIcon icon = ProjectIcon.load(project.buildRoot());
            if (icon == null) icon = new ProjectIcon();
            if (args.has("shape")) icon.shape = args.optString("shape", icon.shape);
            if (args.has("cornerRadius")) icon.cornerRadius = clamp(args.optInt("cornerRadius"), 0, 54);
            if (args.has("borderWidth")) icon.borderWidth = clamp(args.optInt("borderWidth"), 0, 12);
            if (args.has("padding")) icon.padding = clamp(args.optInt("padding"), 0, 24);
            if (args.has("symbolSize")) icon.symbolSize = clamp(args.optInt("symbolSize"), 16, 96);
            if (args.has("symbol")) icon.symbol = args.optString("symbol", icon.symbol);
            if (args.has("background")) icon.background = args.optString("background", icon.background);
            if (args.has("background2")) icon.background2 = args.optString("background2", icon.background2);
            if (args.has("gradient")) icon.gradient = args.optBoolean("gradient", icon.gradient);
            if (args.has("gradientAngle")) icon.gradientAngle = args.optInt("gradientAngle", icon.gradientAngle);
            if (args.has("borderColor")) icon.borderColor = args.optString("borderColor", icon.borderColor);
            if (args.has("symbolColor")) icon.symbolColor = args.optString("symbolColor", icon.symbolColor);
            if (args.has("customSymbolPath")) {
                icon.customSymbolPath = args.optString("customSymbolPath", "");
                icon.symbol = "custom";
            }
            if (args.has("customSymbolName")) {
                icon.customSymbolName = args.optString("customSymbolName", "");
            }
            if (args.has("imageFit")) icon.imageFit = args.optString("imageFit", icon.imageFit);
            if (args.has("imageScale")) icon.imageScale = clamp(args.optInt("imageScale"), 50, 300);
            if (args.has("imageOffsetX")) icon.imageOffsetX = clamp(args.optInt("imageOffsetX"), -54, 54);
            if (args.has("imageOffsetY")) icon.imageOffsetY = clamp(args.optInt("imageOffsetY"), -54, 54);
            String xml = args.optString("xml", "");
            if (!xml.trim().isEmpty()) {
                if (!xml.contains("<vector") && !xml.contains("<shape")
                        && !xml.contains("<layer-list")
                        && !xml.contains("<adaptive-icon")) {
                    throw new Exception("Invalid XML: must be vector, "
                            + "shape, layer-list or adaptive-icon");
                }
                icon.image = false;
                icon.customXml = true;
                icon.applyCustomXml(project.buildRoot(), xml);
            } else {
                icon.customXml = false;
                icon.image = false;
                icon.applyXml(project.buildRoot());
            }
            return new JSONObject()
                    .put("project", project.dir.getAbsolutePath())
                    .put("buildRoot", project.buildRoot().getAbsolutePath())
                    .put("appDir", project.appDir().getAbsolutePath())
                    .put("icon", iconJson(icon))
                    .put("xml", icon.currentXml(project.buildRoot()));
        }
        if ("icon_delete".equals(name)) {
            ProjectIcon.delete(project.buildRoot());
            return new JSONObject().put("deleted", true)
                    .put("project", project.dir.getAbsolutePath())
                    .put("buildRoot", project.buildRoot().getAbsolutePath())
                    .put("appDir", project.appDir().getAbsolutePath());
        }
        if ("theme_get".equals(name)) {
            ProjectTheme theme = ProjectTheme.load(project.buildRoot());
            JSONObject out = new JSONObject();
            out.put("project", project.dir.getAbsolutePath())
                    .put("buildRoot", project.buildRoot().getAbsolutePath())
                    .put("appDir", project.appDir().getAbsolutePath());
            out.put("hasTheme", theme != null);
            if (theme != null) out.put("theme", themeJson(theme));
            File values = new File(project.appDir(),
                    "src/main/res/values");
            File colors = new File(values, "colors.xml");
            File themes = new File(values, "themes.xml");
            out.put("colorsXml", colors.isFile()
                    ? Files.readText(colors) : JSONObject.NULL);
            out.put("themesXml", themes.isFile()
                    ? Files.readText(themes) : JSONObject.NULL);
            return out;
        }
        if ("theme_set".equals(name)) {
            ProjectTheme theme = ProjectTheme.load(project.buildRoot());
            if (theme == null) theme = new ProjectTheme();
            String mode = args.optString("mode", "");
            if (!mode.isEmpty()) {
                if (ProjectTheme.MODE_IDE.equals(mode)
                        && manager.host != null) {
                    JSONObject ide = manager.host.ideTheme();
                    theme.applyMode(mode,
                            ide.optBoolean("dark", true),
                            ide.optString("accent", "#6E56CF"));
                } else {
                    theme.applyMode(mode, theme.dark, theme.primary);
                }
            }
            if (args.has("primary")) theme.primary = args.optString("primary", theme.primary);
            if (args.has("background")) theme.background = args.optString("background", theme.background);
            if (args.has("surface")) theme.surface = args.optString("surface", theme.surface);
            if (args.has("text")) theme.text = args.optString("text", theme.text);
            if (args.has("dark")) theme.dark = args.optBoolean("dark", theme.dark);
            theme.apply(project.buildRoot(), project.config.useDx);
            return new JSONObject()
                    .put("project", project.dir.getAbsolutePath())
                    .put("buildRoot", project.buildRoot().getAbsolutePath())
                    .put("appDir", project.appDir().getAbsolutePath())
                    .put("theme", themeJson(theme))
                    .put("colorsXml", theme.colorsXml())
                    .put("themesXml", theme.themesXml(project.config.useDx));
        }
        throw new Exception("Tool not implemented: " + name);
    }

    // ---------- custom symbol library ----------

    private static File symbolsFile(McpManager manager) {
        return new File(manager.ctx.getFilesDir(), "custom-symbols.json");
    }

    private static JSONArray loadSymbols(McpManager manager) {
        try {
            File file = symbolsFile(manager);
            if (file.isFile()) return new JSONArray(Files.readText(file));
        } catch (Exception ignored) {
        }
        return new JSONArray();
    }

    private static JSONObject symbols(McpManager manager, String name,
                                      JSONObject args) throws Exception {
        JSONArray all = loadSymbols(manager);
        if ("symbols_list".equals(name)) {
            return new JSONObject().put("symbols", all);
        }
        if ("symbols_create".equals(name)) {
            String path = extractPathData(args.optString("xml", ""));
            if (path == null || path.trim().isEmpty()) {
                path = args.optString("path", "");
            }
            if (path.trim().isEmpty()) {
                throw new Exception("Provide xml with pathData or path");
            }
            JSONObject symbol = new JSONObject();
            symbol.put("name", args.optString("name", "My symbol"));
            symbol.put("path", path.trim());
            all.put(symbol);
            Files.writeText(symbolsFile(manager), all.toString(2));
            return new JSONObject().put("created", symbol)
                    .put("symbols", all);
        }
        if ("symbols_delete".equals(name)) {
            String wanted = args.optString("name", "");
            JSONArray kept = new JSONArray();
            boolean removed = false;
            for (int i = 0; i < all.length(); i++) {
                JSONObject item = all.getJSONObject(i);
                if (wanted.equals(item.optString("name", ""))) {
                    removed = true;
                } else {
                    kept.put(item);
                }
            }
            Files.writeText(symbolsFile(manager), kept.toString(2));
            return new JSONObject().put("deleted", removed)
                    .put("symbols", kept);
        }
        throw new Exception("Tool not implemented: " + name);
    }

    private static String extractPathData(String xml) {
        if (xml == null) return null;
        java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("pathData\\s*=\\s*\"([^\"]+)\"").matcher(xml);
        if (matcher.find()) return matcher.group(1);
        String trimmed = xml.trim();
        return trimmed.matches("(?s)[Mm].*") ? trimmed : null;
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static JSONObject iconJson(ProjectIcon icon) throws Exception {
        JSONObject out = new JSONObject();
        out.put("shape", icon.shape);
        out.put("cornerRadius", icon.cornerRadius);
        out.put("borderWidth", icon.borderWidth);
        out.put("padding", icon.padding);
        out.put("symbolSize", icon.symbolSize);
        out.put("symbol", icon.symbol);
        out.put("background", icon.background);
        out.put("background2", icon.background2);
        out.put("gradient", icon.gradient);
        out.put("gradientAngle", icon.gradientAngle);
        out.put("borderColor", icon.borderColor);
        out.put("symbolColor", icon.symbolColor);
        out.put("image", icon.image);
        out.put("customXml", icon.customXml);
        out.put("customSymbolPath", icon.customSymbolPath);
        out.put("customSymbolName", icon.customSymbolName);
        out.put("imageFit", icon.imageFit);
        out.put("imageScale", icon.imageScale);
        out.put("imageOffsetX", icon.imageOffsetX);
        out.put("imageOffsetY", icon.imageOffsetY);
        return out;
    }

    private static JSONObject themeJson(ProjectTheme theme) throws Exception {
        JSONObject out = new JSONObject();
        out.put("mode", theme.mode);
        out.put("primary", theme.primary);
        out.put("background", theme.background);
        out.put("surface", theme.surface);
        out.put("text", theme.text);
        out.put("dark", theme.dark);
        return out;
    }
}
