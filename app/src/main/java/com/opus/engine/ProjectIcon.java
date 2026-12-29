package com.opus.engine;

import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;

/**
 * Foto/ícone do projeto: criado por XML (vector drawable
 * gerado a partir das opções) ou importado como imagem.
 * Opcional: sem foto, vale o ícone padrão do template.
 *
 * As opções ficam em icon.json na raiz do projeto; o XML
 * gerado vai para res/drawable/ic_launcher.xml e a imagem
 * importada para res/drawable/ic_launcher.png. O manifest
 * aponta para @drawable/ic_launcher nos dois casos.
 */
public final class ProjectIcon {

    public static final String SHAPE_ROUNDED = "rounded";
    public static final String SHAPE_SQUARE = "square";
    public static final String SHAPE_CIRCLE = "circle";

    public static final String[] SYMBOLS = {
            "diamond", "circle", "square", "triangle",
            "star", "heart", "bolt", "moon", "none"
    };
    public static final String[] SYMBOL_LABELS = {
            "◆", "●", "■", "▲", "★", "♥", "⚡", "☾", "—"
    };

    public String shape = SHAPE_ROUNDED;
    public int cornerRadius = 24;      // 0..54 (viewport 108)
    public int borderWidth = 0;        // 0..12
    public int padding = 0;            // 0..24
    public int symbolSize = 56;        // 16..96
    public String symbol = "diamond";
    public String background = "#6E56CF";
    public String background2 = "#2DD4BF";
    public boolean gradient = true;
    public int gradientAngle = 45;     // 0..315 passo 45
    public String borderColor = "#FFFFFF";
    public String symbolColor = "#FFFFFF";
    public boolean image;              // true = foto importada
    public boolean customXml;          // XML editado na mao
    public transient String customXmlText;
    public String customSymbolPath = "";  // pathData do simbolo proprio
    public String customSymbolName = "";
    // Ajuste da imagem importada (sem esticar):
    public String imageFit = "crop";   // crop | fit | stretch
    public int imageScale = 100;       // zoom 50..300 (%)
    public int imageOffsetX = 0;       // -54..54
    public int imageOffsetY = 0;       // -54..54

    public ProjectIcon copy() {
        ProjectIcon c = new ProjectIcon();
        c.shape = shape;
        c.cornerRadius = cornerRadius;
        c.borderWidth = borderWidth;
        c.padding = padding;
        c.symbolSize = symbolSize;
        c.symbol = symbol;
        c.background = background;
        c.background2 = background2;
        c.gradient = gradient;
        c.gradientAngle = gradientAngle;
        c.borderColor = borderColor;
        c.symbolColor = symbolColor;
        c.image = image;
        c.customXml = customXml;
        c.customXmlText = customXmlText;
        c.customSymbolPath = customSymbolPath;
        c.customSymbolName = customSymbolName;
        c.imageFit = imageFit;
        c.imageScale = imageScale;
        c.imageOffsetX = imageOffsetX;
        c.imageOffsetY = imageOffsetY;
        return c;
    }

    // ---------- arquivos ----------

    public static File configFile(File projectDir) {
        return new File(projectDir, "icon.json");
    }

    public static File drawableDir(File projectDir) {
        return new File(projectDir, "app/src/main/res/drawable");
    }

    public static File xmlFile(File projectDir) {
        return new File(drawableDir(projectDir), "ic_launcher.xml");
    }

    public static File imageFile(File projectDir) {
        return new File(drawableDir(projectDir), "ic_launcher.png");
    }

    /** Ícone salvo do projeto, ou null se nunca foi definido. */
    public static ProjectIcon load(File projectDir) {
        File file = configFile(projectDir);
        if (!file.isFile()) return null;
        try {
            JSONObject json = new JSONObject(Files.readText(file));
            ProjectIcon icon = new ProjectIcon();
            icon.shape = json.optString("shape", icon.shape);
            icon.cornerRadius = json.optInt("cornerRadius", icon.cornerRadius);
            icon.borderWidth = json.optInt("borderWidth", icon.borderWidth);
            icon.padding = json.optInt("padding", icon.padding);
            icon.symbolSize = json.optInt("symbolSize", icon.symbolSize);
            icon.symbol = json.optString("symbol", icon.symbol);
            icon.background = json.optString("background", icon.background);
            icon.background2 = json.optString("background2", icon.background2);
            icon.gradient = json.optBoolean("gradient", icon.gradient);
            icon.gradientAngle = json.optInt("gradientAngle", icon.gradientAngle);
            icon.borderColor = json.optString("borderColor", icon.borderColor);
            icon.symbolColor = json.optString("symbolColor", icon.symbolColor);
            icon.image = json.optBoolean("image", false);
            icon.customXml = json.optBoolean("customXml", false);
            icon.imageFit = json.optString("imageFit", icon.imageFit);
            icon.imageScale = json.optInt("imageScale", icon.imageScale);
            icon.imageOffsetX = json.optInt("imageOffsetX", 0);
            icon.imageOffsetY = json.optInt("imageOffsetY", 0);
            icon.customSymbolPath = json.optString("customSymbolPath", "");
            icon.customSymbolName = json.optString("customSymbolName", "");
            return icon;
        } catch (Exception e) {
            return null;
        }
    }

    private void saveConfig(File projectDir) throws IOException {
        JSONObject json = new JSONObject();
        try {
            json.put("shape", shape);
            json.put("cornerRadius", cornerRadius);
            json.put("borderWidth", borderWidth);
            json.put("padding", padding);
            json.put("symbolSize", symbolSize);
            json.put("symbol", symbol);
            json.put("background", background);
            json.put("background2", background2);
            json.put("gradient", gradient);
            json.put("gradientAngle", gradientAngle);
            json.put("borderColor", borderColor);
            json.put("symbolColor", symbolColor);
            json.put("image", image);
            json.put("customXml", customXml);
            json.put("imageFit", imageFit);
            json.put("imageScale", imageScale);
            json.put("imageOffsetX", imageOffsetX);
            json.put("imageOffsetY", imageOffsetY);
            json.put("customSymbolPath", customSymbolPath);
            json.put("customSymbolName", customSymbolName);
        } catch (Exception ignored) {
        }
        String text;
        try {
            text = json.toString(2);
        } catch (Exception e) {
            text = json.toString();
        }
        Files.writeText(configFile(projectDir), text + "\n");
    }

    /** Aplica o ícone XML: gera o drawable e aponta o manifest. */
    public void applyXml(File projectDir) throws IOException {
        image = false;
        customXml = false;
        drawableDir(projectDir).mkdirs();
        Files.writeText(xmlFile(projectDir), toXml());
        File png = imageFile(projectDir);
        if (png.isFile()) png.delete();
        saveConfig(projectDir);
        pointManifest(projectDir);
    }

    /** Aplica imagem importada (bytes PNG/JPEG/WebP). */
    public void applyImage(File projectDir, byte[] bytes)
            throws IOException {
        image = true;
        drawableDir(projectDir).mkdirs();
        Files.writeBytes(imageFile(projectDir), bytes);
        File xml = xmlFile(projectDir);
        if (xml.isFile()) xml.delete();
        saveConfig(projectDir);
        pointManifest(projectDir);
    }

    /** XML editado na mao pelo usuario. */
    public void applyCustomXml(File projectDir, String xml)
            throws IOException {
        image = false;
        customXml = true;
        drawableDir(projectDir).mkdirs();
        Files.writeText(xmlFile(projectDir), xml);
        File png = imageFile(projectDir);
        if (png.isFile()) png.delete();
        saveConfig(projectDir);
        pointManifest(projectDir);
    }

    /** XML atual do projeto (arquivo) ou o gerado das opcoes. */
    public String currentXml(File projectDir) {
        if (projectDir != null) {
            File xml = xmlFile(projectDir);
            if (xml.isFile()) {
                try {
                    return Files.readText(xml);
                } catch (Exception ignored) {
                }
            }
        }
        return toXml();
    }

    public static File originalImageFile(File projectDir) {
        return new File(projectDir, "icon-original.png");
    }

    public void applyImage(File projectDir, InputStream in)
            throws IOException {
        applyImage(projectDir, Files.readAll(in));
    }

    /** Apaga a foto e volta ao ícone padrão do template. */
    public static void delete(File projectDir) throws IOException {
        File png = imageFile(projectDir);
        if (png.isFile()) png.delete();
        File config = configFile(projectDir);
        if (config.isFile()) config.delete();
        drawableDir(projectDir).mkdirs();
        Files.writeText(xmlFile(projectDir), Templates.defaultIconXml());
        pointManifest(projectDir);
    }

    private static void pointManifest(File projectDir) throws IOException {
        File manifest = new File(projectDir,
                "app/src/main/AndroidManifest.xml");
        if (!manifest.isFile()) return;
        String text = Files.readText(manifest);
        String updated = text
                .replaceAll("android:icon=\"[^\"]*\"",
                        "android:icon=\"@drawable/ic_launcher\"")
                .replaceAll("android:roundIcon=\"[^\"]*\"",
                        "android:roundIcon=\"@drawable/ic_launcher\"");
        if (!updated.equals(text)) Files.writeText(manifest, updated);
    }

    // ---------- XML ----------

    /** Vector drawable 108x108 com as opções atuais. */
    public String toXml() {
        StringBuilder sb = new StringBuilder();
        sb.append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n");
        sb.append("<!-- Foto do projeto gerada pela Opus IDE -->\n");
        sb.append("<vector xmlns:android="
                + "\"http://schemas.android.com/apk/res/android\"\n");
        sb.append("    android:width=\"108dp\"\n");
        sb.append("    android:height=\"108dp\"\n");
        sb.append("    android:viewportWidth=\"108\"\n");
        sb.append("    android:viewportHeight=\"108\">\n");

        float p = padding;
        float size = 108 - padding * 2;
        String bgPath = backgroundPath(p, size);
        sb.append("    <path android:pathData=\"").append(bgPath).append("\"\n");
        if (gradient) {
            double rad = Math.toRadians(gradientAngle);
            float cx = 54, cy = 54, r = 76;
            float x1 = cx - (float) (Math.cos(rad) * r);
            float y1 = cy - (float) (Math.sin(rad) * r);
            float x2 = cx + (float) (Math.cos(rad) * r);
            float y2 = cy + (float) (Math.sin(rad) * r);
            sb.append("        android:fillColor=\"")
                    .append(background).append("\">\n");
            sb.append("        <aapt:attr xmlns:aapt="
                    + "\"http://schemas.android.com/aapt\" "
                    + "name=\"android:fillColor\">\n");
            sb.append("            <gradient android:type=\"linear\"\n");
            sb.append("                android:startX=\"").append(num(x1))
                    .append("\" android:startY=\"").append(num(y1))
                    .append("\"\n");
            sb.append("                android:endX=\"").append(num(x2))
                    .append("\" android:endY=\"").append(num(y2))
                    .append("\"\n");
            sb.append("                android:startColor=\"")
                    .append(background).append("\"\n");
            sb.append("                android:endColor=\"")
                    .append(background2).append("\" />\n");
            sb.append("        </aapt:attr>\n");
            sb.append("    </path>\n");
        } else {
            sb.append("        android:fillColor=\"")
                    .append(background).append("\" />\n");
        }

        if (borderWidth > 0) {
            float inset = padding + borderWidth / 2f;
            sb.append("    <path android:pathData=\"")
                    .append(backgroundPath(inset, 108 - inset * 2))
                    .append("\"\n");
            sb.append("        android:strokeWidth=\"")
                    .append(borderWidth).append("\"\n");
            sb.append("        android:strokeColor=\"")
                    .append(borderColor).append("\" />\n");
        }

        if ("custom".equals(symbol) && customSymbolPath != null
                && !customSymbolPath.trim().isEmpty()) {
            sb.append("    <group android:pivotX=\"54\" "
                    + "android:pivotY=\"54\"\n");
            float scale = symbolSize / 108f;
            sb.append("        android:scaleX=\"").append(num(scale))
                    .append("\" android:scaleY=\"")
                    .append(num(scale)).append("\">\n");
            sb.append("        <path android:fillColor=\"")
                    .append(symbolColor).append("\"\n");
            sb.append("            android:pathData=\"")
                    .append(customSymbolPath.trim()).append("\" />\n");
            sb.append("    </group>\n");
            sb.append("</vector>\n");
            return sb.toString();
        }
        String symbolPath = "custom".equals(symbol)
                && customSymbolPath != null
                && !customSymbolPath.trim().isEmpty()
                ? null : symbolPath(symbol, symbolSize);
        if (symbolPath != null) {
            sb.append("    <path android:fillColor=\"")
                    .append(symbolColor).append("\"\n");
            sb.append("        android:pathData=\"")
                    .append(symbolPath).append("\" />\n");
        }
        sb.append("</vector>\n");
        return sb.toString();
    }

    private String backgroundPath(float inset, float size) {
        if (SHAPE_CIRCLE.equals(shape)) {
            float c = 54;
            float r = size / 2f;
            return "M" + num(c - r) + "," + num(c)
                    + " a" + num(r) + "," + num(r) + " 0 1,0 "
                    + num(size) + ",0"
                    + " a" + num(r) + "," + num(r) + " 0 1,0 "
                    + num(-size) + ",0 Z";
        }
        float radius = SHAPE_SQUARE.equals(shape)
                ? 0 : Math.min(cornerRadius, size / 2f);
        float x = inset, y = inset;
        float w = size, h = size;
        if (radius <= 0) {
            return "M" + num(x) + "," + num(y) + "h" + num(w)
                    + "v" + num(h) + "h" + num(-w) + "Z";
        }
        return "M" + num(x + radius) + "," + num(y)
                + "h" + num(w - radius * 2)
                + "a" + num(radius) + "," + num(radius)
                + " 0 0 1 " + num(radius) + "," + num(radius)
                + "v" + num(h - radius * 2)
                + "a" + num(radius) + "," + num(radius)
                + " 0 0 1 " + num(-radius) + "," + num(radius)
                + "h" + num(-(w - radius * 2))
                + "a" + num(radius) + "," + num(radius)
                + " 0 0 1 " + num(-radius) + "," + num(-radius)
                + "v" + num(-(h - radius * 2))
                + "a" + num(radius) + "," + num(radius)
                + " 0 0 1 " + num(radius) + "," + num(-radius)
                + "Z";
    }

    /** Path do símbolo centrado em 54,54 com o tamanho dado. */
    public static String symbolPath(String symbol, float size) {
        float c = 54;
        float h = size / 2f;
        if ("diamond".equals(symbol)) {
            return "M" + num(c) + "," + num(c - h)
                    + " L" + num(c + h) + "," + num(c)
                    + " L" + num(c) + "," + num(c + h)
                    + " L" + num(c - h) + "," + num(c) + " Z";
        }
        if ("circle".equals(symbol)) {
            return "M" + num(c - h) + "," + num(c)
                    + " a" + num(h) + "," + num(h) + " 0 1,0 "
                    + num(size) + ",0"
                    + " a" + num(h) + "," + num(h) + " 0 1,0 "
                    + num(-size) + ",0 Z";
        }
        if ("square".equals(symbol)) {
            float r = size * 0.16f;
            float x = c - h, y = c - h;
            return "M" + num(x + r) + "," + num(y)
                    + "h" + num(size - r * 2)
                    + "a" + num(r) + "," + num(r) + " 0 0 1 "
                    + num(r) + "," + num(r)
                    + "v" + num(size - r * 2)
                    + "a" + num(r) + "," + num(r) + " 0 0 1 "
                    + num(-r) + "," + num(r)
                    + "h" + num(-(size - r * 2))
                    + "a" + num(r) + "," + num(r) + " 0 0 1 "
                    + num(-r) + "," + num(-r)
                    + "v" + num(-(size - r * 2))
                    + "a" + num(r) + "," + num(r) + " 0 0 1 "
                    + num(r) + "," + num(-r) + "Z";
        }
        if ("triangle".equals(symbol)) {
            return "M" + num(c) + "," + num(c - h)
                    + " L" + num(c + h) + "," + num(c + h * 0.82f)
                    + " L" + num(c - h) + "," + num(c + h * 0.82f)
                    + " Z";
        }
        if ("star".equals(symbol)) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 10; i++) {
                double angle = Math.toRadians(-90 + i * 36);
                float r = i % 2 == 0 ? h : h * 0.45f;
                float x = c + (float) (Math.cos(angle) * r);
                float y = c + (float) (Math.sin(angle) * r);
                sb.append(i == 0 ? "M" : " L")
                        .append(num(x)).append(",").append(num(y));
            }
            return sb.append(" Z").toString();
        }
        if ("heart".equals(symbol)) {
            float s = size / 100f;
            return "M" + num(c) + "," + num(c + 34 * s)
                    + " C" + num(c - 52 * s) + "," + num(c + 4 * s)
                    + " " + num(c - 40 * s) + "," + num(c - 34 * s)
                    + " " + num(c - 18 * s) + "," + num(c - 34 * s)
                    + " C" + num(c - 6 * s) + "," + num(c - 34 * s)
                    + " " + num(c) + "," + num(c - 24 * s)
                    + " " + num(c) + "," + num(c - 16 * s)
                    + " C" + num(c) + "," + num(c - 24 * s)
                    + " " + num(c + 6 * s) + "," + num(c - 34 * s)
                    + " " + num(c + 18 * s) + "," + num(c - 34 * s)
                    + " C" + num(c + 40 * s) + "," + num(c - 34 * s)
                    + " " + num(c + 52 * s) + "," + num(c + 4 * s)
                    + " " + num(c) + "," + num(c + 34 * s) + " Z";
        }
        if ("bolt".equals(symbol)) {
            float s = size / 100f;
            return "M" + num(c + 14 * s) + "," + num(c - 46 * s)
                    + " L" + num(c - 26 * s) + "," + num(c + 10 * s)
                    + " L" + num(c - 2 * s) + "," + num(c + 10 * s)
                    + " L" + num(c - 14 * s) + "," + num(c + 46 * s)
                    + " L" + num(c + 26 * s) + "," + num(c - 10 * s)
                    + " L" + num(c + 2 * s) + "," + num(c - 10 * s)
                    + " Z";
        }
        if ("moon".equals(symbol)) {
            float r = h;
            return "M" + num(c + r * 0.72f) + "," + num(c - r * 0.72f)
                    + " A" + num(r) + "," + num(r) + " 0 1,0 "
                    + num(c + r * 0.72f) + "," + num(c + r * 0.72f)
                    + " A" + num(r * 0.82f) + "," + num(r * 0.82f)
                    + " 0 1,1 " + num(c + r * 0.72f) + ","
                    + num(c - r * 0.72f) + " Z";
        }
        return null;
    }

    public static String num(float value) {
        if (value == Math.round(value)) {
            return String.valueOf(Math.round(value));
        }
        return String.format(Locale.US, "%.1f", value);
    }

    public static int parseColor(String hex, int fallback) {
        try {
            return (int) Long.parseLong(
                    hex.replace("#", ""), 16) | 0xFF000000;
        } catch (Exception e) {
            return fallback;
        }
    }
}
