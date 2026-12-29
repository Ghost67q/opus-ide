package com.opus.ide.plugins;

import android.content.Context;

import com.opus.engine.Files;
import com.opus.ide.screens.editor.sora.syntax.LineTokenizer;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * Persistencia e cache do registro de sintaxe
 * (filesDir/plugin-syntax.json): register grava e
 * invalida o cache, tokenizerFor recarrega se o arquivo
 * mudou. Quem registra por ultimo ganha a extensao
 * disputada. Chamado sob o lock de
 * PluginSyntaxRegistry (metodos sincronizados la).
 */
final class PluginSyntaxStore {

    private PluginSyntaxStore() {}

    private static File cachedFile;
    private static long cachedStamp = -1;
    private static Map<String,
            List<PluginSyntaxRegistry.Rule>> byExtension =
            new HashMap<String,
                    List<PluginSyntaxRegistry.Rule>>();

    /**
     * Selo da versao atual do registro (mtime+tamanho).
     * O EditorHost poe no languageKey: registro novo
     * recolori o arquivo aberto sem fechar/abrir.
     */
    static long version(Context ctx) {
        if (ctx == null) return 0;
        File file = PluginSyntaxRegistry.registryFile(ctx);
        if (!file.isFile()) return 0;
        return file.lastModified() * 31 + file.length();
    }

    /**
     * Valida e persiste as regras do plugin, substituindo

    /**
     * Valida e persiste as regras do plugin, substituindo
     * o registro anterior dele. Devolve as extensoes
     * normalizadas. Erro de validacao = Exception com a
     * causa (o plugin recebe o erro, nada e gravado).
     */
    static List<String> register(
            Context ctx, String pluginId,
            JSONArray extensions, JSONArray rules)
            throws Exception {
        if (pluginId == null || pluginId.trim().isEmpty()) {
            throw new Exception("plugin id ausente");
        }
        List<String> exts =
                PluginSyntaxRules.parseExtensions(extensions);
        List<PluginSyntaxRegistry.Rule> compiled =
                PluginSyntaxRules.parseRules(rules);

        File file = PluginSyntaxRegistry.registryFile(ctx);
        JSONObject root = readRoot(file);
        JSONObject plugins = root.optJSONObject("plugins");
        if (plugins == null) {
            plugins = new JSONObject();
            root.put("plugins", plugins);
        }
        JSONArray order = root.optJSONArray("order");
        if (order == null) order = new JSONArray();
        JSONArray newOrder = new JSONArray();
        for (int i = 0; i < order.length(); i++) {
            String id = order.optString(i, "");
            if (!id.equals(pluginId) && !id.isEmpty()) {
                newOrder.put(id);
            }
        }
        newOrder.put(pluginId);
        root.put("order", newOrder);

        JSONObject entry = new JSONObject();
        JSONArray extArray = new JSONArray();
        for (String ext : exts) extArray.put(ext);
        entry.put("extensions", extArray);
        JSONArray ruleArray = new JSONArray();
        for (int i = 0; i < rules.length(); i++) {
            JSONObject rule = rules.optJSONObject(i);
            JSONObject saved = new JSONObject();
            saved.put("pattern", rule.optString("pattern", ""));
            saved.put("scope", rule.optString("scope", ""));
            ruleArray.put(saved);
        }
        entry.put("rules", ruleArray);
        plugins.put(pluginId, entry);

        File parent = file.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        Files.writeText(file, root.toString());
        cachedStamp = -1;
        // compiled so valida; o cache recarrega do disco.
        if (compiled.isEmpty()) {
            throw new Exception("nenhuma regra valida");
        }
        return exts;
    }

    /**
     * Tokenizador pra extensao do arquivo, ou null se
     * nenhum plugin registrou essa extensao.
     */
    static LineTokenizer tokenizerFor(
            Context ctx, String fileName) {
        if (ctx == null || fileName == null) return null;
        String ext = PluginSyntaxRules.extensionOf(fileName);
        if (ext == null) return null;
        reloadIfChanged(PluginSyntaxRegistry.registryFile(ctx));
        List<PluginSyntaxRegistry.Rule> rules =
                byExtension.get(ext);
        if (rules == null || rules.isEmpty()) return null;
        return new PluginSyntaxTokenizer(rules);
    }

    private static JSONObject readRoot(File file) {
        try {
            if (file.isFile()) {
                return new JSONObject(Files.readText(file));
            }
        } catch (Exception ignored) {
            // Registro corrompido nao derruba o editor:
            // comeca vazio e o proximo register regrava.
        }
        return new JSONObject();
    }

    private static void reloadIfChanged(File file) {
        long stamp = file.isFile()
                ? file.lastModified() * 31 + file.length() : 0;
        if (file.equals(cachedFile) && stamp == cachedStamp) {
            return;
        }
        cachedFile = file;
        cachedStamp = stamp;
        Map<String, List<PluginSyntaxRegistry.Rule>> loaded =
                new HashMap<String,
                        List<PluginSyntaxRegistry.Rule>>();
        JSONObject root = readRoot(file);
        JSONObject plugins = root.optJSONObject("plugins");
        if (plugins != null) {
            // Ordem de registro manda: ultimo ganha a
            // extensao. Sem order (arquivo antigo), cai
            // pras chaves do objeto.
            List<String> ids = new ArrayList<String>();
            JSONArray order = root.optJSONArray("order");
            if (order != null) {
                for (int i = 0; i < order.length(); i++) {
                    String id = order.optString(i, "");
                    if (!id.isEmpty()) ids.add(id);
                }
            }
            Iterator<String> keys = plugins.keys();
            while (keys.hasNext()) {
                String id = keys.next();
                if (!ids.contains(id)) ids.add(id);
            }
            for (String id : ids) {
                JSONObject entry = plugins.optJSONObject(id);
                if (entry == null) continue;
                try {
                    List<String> exts =
                            PluginSyntaxRules.parseExtensions(
                            entry.optJSONArray("extensions"));
                    List<PluginSyntaxRegistry.Rule> rules =
                            PluginSyntaxRules.parseRules(
                            entry.optJSONArray("rules"));
                    for (String ext : exts) {
                        loaded.put(ext, rules);
                    }
                } catch (Exception ignored) {
                    // Entrada invalida no disco e ignorada;
                    // as outras linguagens seguem valendo.
                }
            }
        }
        byExtension = loaded;
    }
}
