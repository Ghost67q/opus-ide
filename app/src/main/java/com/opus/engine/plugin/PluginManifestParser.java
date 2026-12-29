package com.opus.engine.plugin;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Leitura e validacao do manifest.json (id, permissoes,
 * contributes, engines, main/ui/icone) e slug seguro.
 */
final class PluginManifestParser {

    private PluginManifestParser() {}

    static boolean isSafeId(String id) {
        if (id == null || id.length() == 0 || id.length() > 64) {
            return false;
        }
        if (id.contains("..") || id.endsWith(".")) return false;
        for (int i = 0; i < id.length(); i++) {
            char c = id.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z')
                    || (c >= '0' && c <= '9')
                    || (i > 0 && (c == '.' || c == '_' || c == '-'));
            if (!ok) return false;
        }
        return true;
    }

    /** Caminho relativo seguro dentro do plugin, ou null. */
    static String safeRelative(String path) {
        return PluginPaths.safeRelative(path);
    }

    static boolean isValidIcon(String icon, File dir) {
        if (icon == null || icon.length() == 0) return false;
        if (icon.startsWith("data:")) {
            return icon.length() <= PluginStore.MAX_ICON_DATA_CHARS
                    && icon.startsWith("data:image/")
                    && icon.contains(";base64,");
        }
        if (icon.length() > 256) return false;
        String rel = safeRelative(icon);
        if (rel == null) return false;
        if (dir == null) return true;
        File file = PluginPaths.canonicalInside(dir, rel);
        return file != null && file.isFile();
    }

    static PluginManifest readManifest(File dir) {
        try {
            PluginManifest manifest = parseManifest(
                    new File(dir, "manifest.json"));
            validateManifest(manifest, dir);
            return manifest;
        } catch (Exception e) {
            return null;
        }
    }

    static PluginManifest parseManifest(File file)
            throws Exception {
        if (!file.isFile()) {
            throw new Exception("manifest.json não encontrado");
        }
        if (file.length() > 256 * 1024) {
            throw new Exception("manifest.json grande demais");
        }
        JSONObject json;
        try {
            json = new JSONObject(PluginFiles.readText(file));
        } catch (Exception e) {
            throw new Exception("manifest.json inválido");
        }
        PluginManifest m = new PluginManifest();
        m.id = optTrim(json, "id");
        m.name = optTrim(json, "name");
        m.version = optTrim(json, "version");
        m.description = optTrim(json, "description");
        m.icon = optTrim(json, "icon");
        m.main = optTrim(json, "main");
        m.ui = optTrim(json, "ui");
        m.license = optTrim(json, "license");
        Object author = json.opt("author");
        if (author instanceof JSONObject) {
            m.author = optTrim((JSONObject) author, "name");
        } else if (author instanceof String) {
            String value = ((String) author).trim();
            m.author = value.length() == 0 ? null : value;
        } else if (author != null
                && author != JSONObject.NULL) {
            throw new Exception("author inválido no manifest");
        }
        JSONObject engines = json.optJSONObject("engines");
        if (engines != null) {
            m.enginesOpus = optTrim(engines, "opus");
        } else if (json.has("engines")
                && !json.isNull("engines")) {
            throw new Exception("engines inválido no manifest");
        }
        JSONArray perms = json.optJSONArray("permissions");
        if (perms != null) {
            for (int i = 0; i < perms.length(); i++) {
                String p = perms.optString(i, "").trim();
                if (!PluginPermissions.isKnown(p)) {
                    throw new Exception("Permissão desconhecida: "
                            + p);
                }
                if (!m.permissions.contains(p)) {
                    m.permissions.add(p);
                }
            }
        } else if (json.has("permissions")
                && !json.isNull("permissions")) {
            throw new Exception(
                    "permissions inválido no manifest");
        }
        parseContributes(m, json);
        return m;
    }

    private static void parseContributes(PluginManifest m,
            JSONObject json) throws Exception {
        if (!json.has("contributes")
                || json.isNull("contributes")) {
            return;
        }
        JSONObject contributes =
                json.optJSONObject("contributes");
        if (contributes == null) {
            throw new Exception(
                    "contributes inválido no manifest");
        }
        m.contributes = contributes;
        m.commands = contributeArray(contributes, "commands");
        m.menus = contributeArray(contributes, "menus");
        m.panels = contributeArray(contributes, "panels");
        m.languages = contributeArray(contributes, "languages");
        Set<String> commandIds = new HashSet<String>();
        for (int i = 0; i < m.commands.size(); i++) {
            JSONObject command = m.commands.get(i);
            String id = optTrim(command, "id");
            String title = optTrim(command, "title");
            if (id == null || !isSafeId(id)
                    || title == null || title.length() > 80) {
                throw new Exception("contributes.commands "
                        + "inválido (id/título): " + id);
            }
            if (!commandIds.add(id)) {
                throw new Exception("contributes.commands "
                        + "duplicado: " + id);
            }
            String category = optTrim(command, "category");
            if (category != null && category.length() > 40) {
                throw new Exception("contributes.commands "
                        + "categoria longa demais: " + id);
            }
        }
        for (int i = 0; i < m.panels.size(); i++) {
            JSONObject panel = m.panels.get(i);
            String id = optTrim(panel, "id");
            String title = optTrim(panel, "title");
            if (id == null || !isSafeId(id)
                    || title == null || title.length() > 80) {
                throw new Exception("contributes.panels "
                        + "inválido (id/título): " + id);
            }
        }
        for (int i = 0; i < m.languages.size(); i++) {
            JSONObject language = m.languages.get(i);
            String id = optTrim(language, "id");
            if (id == null || !isSafeId(id)) {
                throw new Exception("contributes.languages "
                        + "inválido (id): " + id);
            }
            JSONArray extensions =
                    language.optJSONArray("extensions");
            if (extensions != null) {
                if (extensions.length() > 50) {
                    throw new Exception(
                            "contributes.languages extensões "
                            + "demais: " + id);
                }
                for (int e = 0; e < extensions.length(); e++) {
                    String ext =
                            extensions.optString(e, "").trim();
                    if (!ext.startsWith(".")
                            || ext.length() > 16
                            || ext.contains("/")) {
                        throw new Exception(
                                "contributes.languages "
                                + "extensão inválida: " + ext);
                    }
                }
            }
        }
        for (int i = 0; i < m.menus.size(); i++) {
            JSONObject menu = m.menus.get(i);
            if (optTrim(menu, "id") == null
                    && optTrim(menu, "command") == null
                    && optTrim(menu, "title") == null) {
                throw new Exception("contributes.menus "
                        + "inválido (sem id/command/title)");
            }
        }
    }

    private static List<JSONObject> contributeArray(
            JSONObject contributes, String key)
            throws Exception {
        List<JSONObject> out = new ArrayList<JSONObject>();
        if (!contributes.has(key)
                || contributes.isNull(key)) {
            return out;
        }
        JSONArray array = contributes.optJSONArray(key);
        if (array == null) {
            throw new Exception("contributes." + key
                    + " inválido no manifest");
        }
        if (array.length() > PluginStore.MAX_CONTRIBUTES) {
            throw new Exception("contributes." + key
                    + " com itens demais");
        }
        for (int i = 0; i < array.length(); i++) {
            JSONObject item = array.optJSONObject(i);
            if (item == null) {
                throw new Exception("contributes." + key
                        + " inválido (item não é objeto)");
            }
            out.add(item);
        }
        return out;
    }

    static void validateManifest(PluginManifest m, File root)
            throws Exception {
        if (!isSafeId(m.id)) {
            throw new Exception("id de plugin inválido");
        }
        if (m.name == null || m.name.length() == 0
                || m.name.length() > 80) {
            throw new Exception("Plugin sem nome válido");
        }
        if (m.version != null && m.version.length() > 32) {
            throw new Exception("Versão longa demais");
        }
        if (m.description != null
                && m.description.length()
                        > PluginStore.MAX_DESCRIPTION_CHARS) {
            throw new Exception("Descrição longa demais");
        }
        if (m.author != null && m.author.length() > 80) {
            throw new Exception("Autor longo demais");
        }
        if (m.license != null && m.license.length() > 64) {
            throw new Exception("Licença longa demais");
        }
        if (!PluginVersions.isValidEngines(m.enginesOpus)) {
            throw new Exception("engines.opus inválido: "
                    + m.enginesOpus);
        }
        String main = safeRelative(m.main);
        if (main == null) {
            throw new Exception("Plugin sem arquivo main válido");
        }
        if (!main.endsWith(".js") && !main.endsWith(".mjs")) {
            throw new Exception("main precisa ser .js");
        }
        File mainFile = PluginPaths.canonicalInside(root, main);
        if (mainFile == null || !mainFile.isFile()) {
            throw new Exception("Arquivo main não existe: " + main);
        }
        m.main = main;
        if (m.ui != null && m.ui.length() > 0) {
            String ui = safeRelative(m.ui);
            File uiFile = ui == null ? null
                    : PluginPaths.canonicalInside(root, ui);
            if (uiFile == null || !uiFile.isFile()) {
                throw new Exception("Arquivo ui não existe: "
                        + m.ui);
            }
            m.ui = ui;
        } else {
            m.ui = null;
        }
        if (m.icon != null && m.icon.length() > 0) {
            if (!isValidIcon(m.icon, root)) {
                throw new Exception("Ícone inválido");
            }
            if (!m.icon.startsWith("data:")) {
                m.icon = safeRelative(m.icon);
            }
        } else {
            m.icon = null;
        }
    }

    private static String optTrim(JSONObject json, String key) {
        String value = json.optString(key, null);
        if (value == null) return null;
        value = value.trim();
        return value.length() == 0 ? null : value;
    }

}
