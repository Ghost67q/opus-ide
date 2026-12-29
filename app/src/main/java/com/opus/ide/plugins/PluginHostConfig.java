package com.opus.ide.plugins;

import com.opus.engine.Models;
import com.opus.engine.ProjectConfig;
import com.opus.ide.core.MainActivity;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Iterator;
import java.util.Locale;
import java.util.concurrent.Callable;

/**
 * project.config.get/set do host sobre o ProjectConfig
 * real: so chaves seguras, com validacao, save() e
 * header atualizado. Identidade/estrutura e assinatura
 * ficam fora, nem leitura.
 */
final class PluginHostConfig {

    private final PluginHostSupport support;

    PluginHostConfig(PluginHostSupport support) {
        this.support = support;
    }

    // ---------- project.config.get/set ----------

    /**
     * Chaves que o plugin le/escreve. Fora da lista:
     * package/id/kind/gradle (identidade/estrutura) e
     * assinatura/keystore (segredo) — nem leitura.
     */
    JSONObject configGet(JSONObject p) throws Exception {
        ProjectConfig config = support.requireProject().config;
        if (config == null) {
            throw new Exception("projeto sem config");
        }
        JSONObject out = new JSONObject();
        out.put("name", config.name);
        out.put("versionName", config.versionName);
        out.put("versionCode", config.versionCode);
        out.put("javaVersion", ProjectConfig
                .normalizeJavaVersion(config.javaVersion));
        out.put("minSdk", config.minSdk);
        out.put("targetSdk", config.targetSdk);
        out.put("type", config.type);
        out.put("buildMode", config.buildMode);
        out.put("minify", config.minify);
        out.put("obfuscate", config.obfuscate);
        out.put("useDx", config.useDx);
        out.put("transitiveDeps", config.transitiveDeps);
        out.put("deviceType", config.deviceType);
        out.put("tvOnly", config.tvOnly);
        // Bootstrap le .value: chave pedida ou null.
        String key = p == null ? "" : p.optString("key", "");
        out.put("value", key.isEmpty() || !out.has(key)
                ? JSONObject.NULL : out.get(key));
        return out;
    }

    JSONObject configSet(JSONObject p)
            throws Exception {
        final Models.ProjectInfo project = support.requireProject();
        final ProjectConfig config = project.config;
        if (config == null) {
            throw new Exception("projeto sem config");
        }
        JSONObject values = p.optJSONObject("values");
        if (values == null) {
            String key = p.optString("key", "");
            if (key.isEmpty() || !p.has("value")) {
                throw new Exception("informe {key, value}"
                        + " ou {values: {...}}");
            }
            values = new JSONObject();
            values.put(key, p.get("value"));
        }
        final JSONObject toApply = values;
        final JSONArray applied = new JSONArray();
        // Aplica na thread da UI: config e a mesma que as
        // telas leem; header reflete na hora.
        support.runOnUi(new Callable<Void>() {
            @Override public Void call() throws Exception {
                Iterator<String> keys = toApply.keys();
                while (keys.hasNext()) {
                    String key = keys.next();
                    applyConfigValue(config, key,
                            toApply.get(key));
                    applied.put(key);
                }
                config.save(project.dir);
                MainActivity activity = support.manager.activity();
                if (activity != null) {
                    activity.refreshProjectHeader();
                }
                return null;
            }
        });
        JSONObject out = new JSONObject();
        out.put("applied", applied);
        out.put("config", configGet(null));
        return out;
    }

    private void applyConfigValue(ProjectConfig config,
            String key, Object value) throws Exception {
        if (key.equals("name")) {
            String name = String.valueOf(value).trim();
            if (name.isEmpty() || name.length() > 80) {
                throw new Exception("name invalido");
            }
            config.name = name;
        } else if (key.equals("versionName")) {
            String version = String.valueOf(value).trim();
            if (version.isEmpty() || version.length() > 40) {
                throw new Exception("versionName invalido");
            }
            config.versionName = version;
        } else if (key.equals("versionCode")) {
            int code = toInt(key, value);
            if (code < 1 || code > 2100000000) {
                throw new Exception("versionCode fora da"
                        + " faixa 1..2100000000");
            }
            config.versionCode = code;
        } else if (key.equals("javaVersion")) {
            String version = ProjectConfig
                    .normalizeJavaVersion(
                            String.valueOf(value));
            if (!version.equals("8") && !version.equals("11")
                    && !version.equals("17")
                    && !version.equals("21")) {
                throw new Exception("javaVersion deve ser"
                        + " 8, 11, 17 ou 21");
            }
            config.javaVersion = version;
        } else if (key.equals("minSdk")) {
            int sdk = toInt(key, value);
            if (sdk < 21 || sdk > 35
                    || sdk > config.targetSdk) {
                throw new Exception("minSdk invalido"
                        + " (21..35 e <= targetSdk)");
            }
            config.minSdk = sdk;
        } else if (key.equals("targetSdk")) {
            int sdk = toInt(key, value);
            if (sdk < config.minSdk || sdk > 35) {
                throw new Exception("targetSdk invalido"
                        + " (>= minSdk e <= 35)");
            }
            config.targetSdk = sdk;
        } else if (key.equals("buildMode")) {
            String mode = String.valueOf(value).trim()
                    .toLowerCase(Locale.US);
            if (!mode.equals(ProjectConfig.MODE_DEBUG)
                    && !mode.equals(ProjectConfig.MODE_RELEASE)) {
                throw new Exception("buildMode deve ser"
                        + " debug ou release");
            }
            config.buildMode = mode;
        } else if (key.equals("minify")) {
            config.minify = toBoolean(key, value);
        } else if (key.equals("obfuscate")) {
            config.obfuscate = toBoolean(key, value);
        } else if (key.equals("useDx")) {
            config.useDx = toBoolean(key, value);
        } else if (key.equals("transitiveDeps")) {
            config.transitiveDeps = toBoolean(key, value);
        } else if (key.equals("tvOnly")) {
            config.tvOnly = toBoolean(key, value);
        } else {
            throw new Exception("chave de config nao"
                    + " permitida: " + key);
        }
    }

    private int toInt(String key, Object value)
            throws Exception {
        if (value instanceof Number) {
            return ((Number) value).intValue();
        }
        try {
            return Integer.parseInt(
                    String.valueOf(value).trim());
        } catch (NumberFormatException e) {
            throw new Exception(key + " deve ser numero");
        }
    }

    private boolean toBoolean(String key, Object value)
            throws Exception {
        if (value instanceof Boolean) {
            return (Boolean) value;
        }
        String text = String.valueOf(value).trim()
                .toLowerCase(Locale.US);
        if (text.equals("true")) return true;
        if (text.equals("false")) return false;
        throw new Exception(key + " deve ser true/false");
    }
}
