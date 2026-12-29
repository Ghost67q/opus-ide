package com.opus.engine;

import org.json.JSONObject;

import java.io.File;
import java.io.IOException;

/**
 * Tema do aplicativo gerado: estrutura XML padrão do
 * template (values/colors.xml + values/themes.xml) com as
 * cores escolhidas pelo usuário — podendo seguir o tema
 * da própria IDE (modo + cor de destaque).
 *
 * Opções em theme.json na raiz do projeto. O manifest
 * aponta para @style/Theme.OpusApp.
 */
public final class ProjectTheme {

    public static final String MODE_IDE = "ide";     // segue a IDE
    public static final String MODE_DARK = "dark";
    public static final String MODE_LIGHT = "light";
    public static final String MODE_CUSTOM = "custom";

    public String mode = MODE_IDE;
    public String primary = "#6E56CF";
    public String background = "#0B0F14";
    public String surface = "#1C1C1E";
    public String text = "#F5F5F7";
    public boolean dark = true;

    public ProjectTheme copy() {
        ProjectTheme t = new ProjectTheme();
        t.mode = mode;
        t.primary = primary;
        t.background = background;
        t.surface = surface;
        t.text = text;
        t.dark = dark;
        return t;
    }

    /** Tema a partir do tema atual da IDE. */
    public static ProjectTheme fromIde(boolean ideDark, String accentHex) {
        ProjectTheme t = new ProjectTheme();
        t.mode = MODE_IDE;
        t.dark = ideDark;
        t.primary = accentHex;
        if (ideDark) {
            t.background = "#0B0F14";
            t.surface = "#1C1C1E";
            t.text = "#F5F5F7";
        } else {
            t.background = "#F5F5F7";
            t.surface = "#FFFFFF";
            t.text = "#1C1C1E";
        }
        return t;
    }

    public void applyMode(String newMode, boolean ideDark,
                          String ideAccentHex) {
        mode = newMode;
        if (MODE_IDE.equals(newMode)) {
            ProjectTheme ide = fromIde(ideDark, ideAccentHex);
            primary = ide.primary;
            background = ide.background;
            surface = ide.surface;
            text = ide.text;
            dark = ide.dark;
        } else if (MODE_DARK.equals(newMode)) {
            dark = true;
            background = "#0B0F14";
            surface = "#1C1C1E";
            text = "#F5F5F7";
        } else if (MODE_LIGHT.equals(newMode)) {
            dark = false;
            background = "#F5F5F7";
            surface = "#FFFFFF";
            text = "#1C1C1E";
        }
    }

    // ---------- arquivos ----------

    public static File configFile(File projectDir) {
        return new File(projectDir, "theme.json");
    }

    public static ProjectTheme load(File projectDir) {
        File file = configFile(projectDir);
        if (!file.isFile()) return null;
        try {
            JSONObject json = new JSONObject(Files.readText(file));
            ProjectTheme t = new ProjectTheme();
            t.mode = json.optString("mode", t.mode);
            t.primary = json.optString("primary", t.primary);
            t.background = json.optString("background", t.background);
            t.surface = json.optString("surface", t.surface);
            t.text = json.optString("text", t.text);
            t.dark = json.optBoolean("dark", t.dark);
            return t;
        } catch (Exception e) {
            return null;
        }
    }

    /** Gera colors.xml/themes.xml e aponta o manifest. */
    public void apply(File projectDir, boolean useDx) throws IOException {
        File values = new File(projectDir, "app/src/main/res/values");
        values.mkdirs();
        Files.writeText(new File(values, "colors.xml"), colorsXml());
        Files.writeText(new File(values, "themes.xml"), themesXml(useDx));
        JSONObject json = new JSONObject();
        try {
            json.put("mode", mode);
            json.put("primary", primary);
            json.put("background", background);
            json.put("surface", surface);
            json.put("text", text);
            json.put("dark", dark);
        } catch (Exception ignored) {
        }
        String textJson;
        try {
            textJson = json.toString(2);
        } catch (Exception e) {
            textJson = json.toString();
        }
        Files.writeText(configFile(projectDir), textJson + "\n");
        File manifest = new File(projectDir,
                "app/src/main/AndroidManifest.xml");
        if (manifest.isFile()) {
            String manifestText = Files.readText(manifest);
            String updated = manifestText.replaceAll(
                    "android:theme=\"[^\"]*\"",
                    "android:theme=\"@style/Theme.OpusApp\"");
            if (!updated.equals(manifestText)) {
                Files.writeText(manifest, updated);
            }
        }
    }

    public String colorsXml() {
        return "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"
                + "<!-- Cores do tema geradas pela Opus IDE -->\n"
                + "<resources>\n"
                + "    <color name=\"opus_primary\">" + primary + "</color>\n"
                + "    <color name=\"opus_background\">" + background
                + "</color>\n"
                + "    <color name=\"opus_surface\">" + surface + "</color>\n"
                + "    <color name=\"opus_text\">" + text + "</color>\n"
                + "</resources>\n";
    }

    public String themesXml(boolean useDx) {
        String parent = useDx
                ? (dark ? "Theme.AppCompat.NoActionBar"
                        : "Theme.AppCompat.Light.NoActionBar")
                : (dark ? "@android:style/Theme.Material.NoActionBar"
                        : "@android:style/Theme.Material.Light.NoActionBar");
        StringBuilder sb = new StringBuilder();
        sb.append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n");
        sb.append("<!-- Tema do aplicativo gerado pela Opus IDE -->\n");
        sb.append("<resources>\n");
        sb.append("    <style name=\"Theme.OpusApp\" parent=\"")
                .append(parent).append("\">\n");
        if (useDx) {
            sb.append("        <item name=\"colorPrimary\">"
                    + "@color/opus_primary</item>\n");
            sb.append("        <item name=\"colorAccent\">"
                    + "@color/opus_primary</item>\n");
        } else {
            sb.append("        <item name=\"android:colorPrimary\">"
                    + "@color/opus_primary</item>\n");
            sb.append("        <item name=\"android:colorAccent\">"
                    + "@color/opus_primary</item>\n");
        }
        sb.append("        <item name=\"android:windowBackground\">"
                + "@color/opus_background</item>\n");
        sb.append("        <item name=\"android:colorBackground\">"
                + "@color/opus_background</item>\n");
        sb.append("        <item name=\"android:textColorPrimary\">"
                + "@color/opus_text</item>\n");
        sb.append("        <item name=\"android:statusBarColor\">"
                + "@color/opus_background</item>\n");
        sb.append("        <item name=\"android:navigationBarColor\">"
                + "@color/opus_background</item>\n");
        sb.append("    </style>\n");
        sb.append("</resources>\n");
        return sb.toString();
    }
}
