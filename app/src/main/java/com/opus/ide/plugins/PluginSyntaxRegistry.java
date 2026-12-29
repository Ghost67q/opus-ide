package com.opus.ide.plugins;

import android.content.Context;

import com.opus.ide.screens.editor.sora.syntax.LineTokenizer;
import com.opus.ide.screens.editor.sora.syntax.TokenType;

import org.json.JSONArray;

import java.io.File;
import java.util.List;
import java.util.regex.Pattern;

import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Registro persistido das linguagens de cores que os
 * plugins declaram via editor.registerSyntax.
 *
 * Mora em filesDir/plugin-syntax.json:
 * {"order":[pluginId...],
 *  "plugins":{pluginId:{"extensions":[".foo"],
 *  "rules":[{"pattern":"...","scope":"keyword"}]}}}
 *
 * Persistido de proposito: plugin so de cores registra
 * uma vez (na primeira execucao) e o editor continua
 * colorindo mesmo com o plugin parado/bloqueado depois.
 * Quem registra por ultimo ganha a extensao disputada.
 *
 * Tetos duros na entrada (extensoes, regras, tamanho do
 * padrao) e validacao de regex/escopo aqui: regra ruim
 * vira erro pro plugin, nunca trava o editor.
 */
public final class PluginSyntaxRegistry {

    static final int MAX_EXTENSIONS = 32;
    static final int MAX_RULES = 64;
    static final int MAX_PATTERN_LENGTH = 512;

    /** Regra ja compilada, pronta pro tokenizador. */
    public static final class Rule {
        public final Pattern pattern;
        public final TokenType type;

        Rule(Pattern pattern, TokenType type) {
            this.pattern = pattern;
            this.type = type;
        }
    }

    private PluginSyntaxRegistry() {}

    static File registryFile(Context ctx) {
        return new File(ctx.getFilesDir(), "plugin-syntax.json");
    }

    /** Selo da versao atual do registro (PluginSyntaxStore). */
    public static synchronized long version(Context ctx) {
        return PluginSyntaxStore.version(ctx);
    }

    /** Valida e persiste (PluginSyntaxStore.register). */
    public static synchronized List<String> register(
            Context ctx, String pluginId,
            JSONArray extensions, JSONArray rules)
            throws Exception {
        return PluginSyntaxStore.register(
                ctx, pluginId, extensions, rules);
    }

    /** Tokenizador pra extensao, ou null (PluginSyntaxStore). */
    public static synchronized LineTokenizer tokenizerFor(
            Context ctx, String fileName) {
        return PluginSyntaxStore.tokenizerFor(ctx, fileName);
    }

    static String extensionOf(String fileName) {
        return PluginSyntaxRules.extensionOf(fileName);
    }

    static TokenType scopeType(String scope, int index)
            throws Exception {
        return PluginSyntaxRules.scopeType(scope, index);
    }
}
