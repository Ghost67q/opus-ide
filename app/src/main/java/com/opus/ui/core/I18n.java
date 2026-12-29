package com.opus.ui.core;

import android.content.Context;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * Idiomas da IDE. Bundle JSON:
 * {"code":"pt-BR","name":"Português (Brasil)","flag":"🇧🇷",
 *  "strings":{"s1":"...", ...}}
 * Nativos: en e pt-BR (assets/i18n). Importados ficam em
 * files/i18n/<code>.json e entram na lista automaticamente.
 * Chave ausente cai para o português nativo.
 */
public final class I18n {

    public static final class Language {
        public String code = "";
        public String name = "";
        public String flag = "🌐";
        public boolean builtin;
    }

    private static final Map<String, String> current =
            new HashMap<String, String>();
    private static final Map<String, String> fallback =
            new HashMap<String, String>();
    private static String currentCode = "pt-BR";

    private I18n() {}

    public static String t(String key) {
        String value = current.get(key);
        if (value != null) return value;
        value = fallback.get(key);
        return value == null ? key : value;
    }

    public static String code() {
        return currentCode;
    }

    public static List<Language> available(Context ctx) {
        List<Language> out = new ArrayList<Language>();
        out.add(language("en", "English", "🇺🇸", true));
        out.add(language("pt-BR", "Português (Brasil)", "🇧🇷", true));
        File dir = importedDir(ctx);
        File[] files = dir.listFiles();
        if (files != null) {
            java.util.Arrays.sort(files);
            for (File file : files) {
                if (!file.getName().endsWith(".json")) continue;
                try {
                    JSONObject json = new JSONObject(readText(
                            new FileInputStream(file)));
                    String code = json.optString("code", "");
                    if (code.isEmpty() || "en".equals(code)
                            || "pt-BR".equals(code)) continue;
                    out.add(language(code,
                            json.optString("name", code),
                            json.optString("flag", flagFor(code)),
                            false));
                } catch (Exception ignored) {
                }
            }
        }
        return out;
    }

    /** Bandeira pelo codigo (pt-BR -> 🇧🇷, es -> 🇪🇸). */
    public static String flagFor(String code) {
        if (code == null) return "🌐";
        String[] parts = code.split("[-_]");
        String country = parts.length > 1 ? parts[1] : parts[0];
        if ("en".equals(parts[0]) && parts.length == 1) country = "US";
        if (country.length() != 2) return "🌐";
        country = country.toUpperCase(java.util.Locale.US);
        int first = 0x1F1E6 + (country.charAt(0) - 'A');
        int second = 0x1F1E6 + (country.charAt(1) - 'A');
        return new String(Character.toChars(first))
                + new String(Character.toChars(second));
    }

    public static File importedDir(Context ctx) {
        File dir = new File(ctx.getFilesDir(), "i18n");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    /** Carrega idioma (nativo ou importado). */
    public static void load(Context ctx, String code) {
        currentCode = code == null || code.isEmpty() ? "pt-BR" : code;
        loadInto(ctx, "pt-BR", fallback);
        current.clear();
        if ("pt-BR".equals(currentCode)) {
            current.putAll(fallback);
        } else {
            loadInto(ctx, currentCode, current);
        }
    }

    private static void loadInto(Context ctx, String code,
                                 Map<String, String> target) {
        target.clear();
        try {
            String text;
            File imported = new File(importedDir(ctx), code + ".json");
            if (imported.isFile()) {
                text = readText(new FileInputStream(imported));
            } else {
                text = readText(ctx.getAssets().open(
                        "i18n/" + code + ".json"));
            }
            JSONObject strings = new JSONObject(text)
                    .optJSONObject("strings");
            if (strings == null) return;
            Iterator<String> keys = strings.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                target.put(key, strings.optString(key, ""));
            }
        } catch (Exception ignored) {
        }
    }

    /** Valida e salva um bundle importado; devolve o idioma. */
    public static Language importBundle(Context ctx, String text)
            throws Exception {
        JSONObject json = new JSONObject(text);
        String code = json.optString("code", "").trim();
        if (code.isEmpty()) {
            throw new IllegalArgumentException(
                    t("s_tx_ui_5"));
        }
        if (json.optJSONObject("strings") == null) {
            throw new IllegalArgumentException(
                    t("s_tx_ui_6"));
        }
        if (!json.has("name")) json.put("name", code);
        if (!json.has("flag")) json.put("flag", flagFor(code));
        File target = new File(importedDir(ctx), code + ".json");
        java.io.FileOutputStream out = new java.io.FileOutputStream(target);
        try {
            out.write(json.toString().getBytes("UTF-8"));
        } finally {
            out.close();
        }
        return language(code, json.optString("name", code),
                json.optString("flag", "🌐"), false);
    }

    private static Language language(String code, String name,
                                     String flag, boolean builtin) {
        Language language = new Language();
        language.code = code;
        language.name = name;
        language.flag = flag;
        language.builtin = builtin;
        return language;
    }

    private static String readText(InputStream in) throws Exception {
        try {
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            byte[] chunk = new byte[8192];
            int read;
            while ((read = in.read(chunk)) > 0) {
                buffer.write(chunk, 0, read);
            }
            return new String(buffer.toByteArray(), "UTF-8");
        } finally {
            in.close();
        }
    }
}
