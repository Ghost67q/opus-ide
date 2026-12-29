package com.opus.ide.plugins;

import com.opus.ide.screens.editor.sora.syntax.TokenType;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Validacao das linguagens de plugin: extensoes,
 * regras (regex compilada + escopo) e o mapa de escopo
 * pras categorias existentes do editor. Regra ruim
 * vira erro pro plugin, nunca trava o editor.
 */
final class PluginSyntaxRules {

    private PluginSyntaxRules() {}

    static String extensionOf(String fileName) {
        String name = fileName.toLowerCase(Locale.US);
        int dot = name.lastIndexOf('.');
        if (dot <= 0 || dot == name.length() - 1) return null;
        return name.substring(dot);
    }

    static List<String> parseExtensions(
            JSONArray extensions) throws Exception {
        if (extensions == null || extensions.length() == 0) {
            throw new Exception(
                    "extensions vazio: informe ao menos uma");
        }
        if (extensions.length() > PluginSyntaxRegistry.MAX_EXTENSIONS) {
            throw new Exception("extensions acima do teto de "
                    + PluginSyntaxRegistry.MAX_EXTENSIONS);
        }
        List<String> out = new ArrayList<String>();
        for (int i = 0; i < extensions.length(); i++) {
            String raw = extensions.optString(i, "")
                    .trim().toLowerCase(Locale.US);
            if (!raw.startsWith(".")) raw = "." + raw;
            if (!raw.matches("\\.[a-z0-9][a-z0-9._-]{0,15}")) {
                throw new Exception(
                        "extensao invalida: " + raw);
            }
            if (!out.contains(raw)) out.add(raw);
        }
        return out;
    }

    static List<PluginSyntaxRegistry.Rule> parseRules(JSONArray rules)
            throws Exception {
        if (rules == null || rules.length() == 0) {
            throw new Exception(
                    "rules vazio: informe ao menos uma regra");
        }
        if (rules.length() > PluginSyntaxRegistry.MAX_RULES) {
            throw new Exception("rules acima do teto de "
                    + PluginSyntaxRegistry.MAX_RULES);
        }
        List<PluginSyntaxRegistry.Rule> out =
                new ArrayList<PluginSyntaxRegistry.Rule>();
        for (int i = 0; i < rules.length(); i++) {
            JSONObject rule = rules.optJSONObject(i);
            if (rule == null) {
                throw new Exception("regra " + i
                        + " nao e um objeto {pattern, scope}");
            }
            String pattern = rule.optString("pattern", "");
            String scope = rule.optString("scope", "");
            if (pattern.isEmpty()) {
                throw new Exception(
                        "regra " + i + " sem pattern");
            }
            if (pattern.length()
                    > PluginSyntaxRegistry.MAX_PATTERN_LENGTH) {
                throw new Exception("regra " + i
                        + " com pattern acima de "
                        + PluginSyntaxRegistry.MAX_PATTERN_LENGTH
                        + " caracteres");
            }
            Pattern compiled;
            try {
                compiled = Pattern.compile(pattern);
            } catch (PatternSyntaxException e) {
                throw new Exception("regra " + i
                        + " com regex invalida: "
                        + e.getDescription());
            }
            out.add(new PluginSyntaxRegistry.Rule(
                    compiled, scopeType(scope, i)));
        }
        return out;
    }

    /**
     * Escopo do plugin -> categoria existente do editor
     * (SyntaxStyles/TokenType). Aliases comuns aceitos;
     * escopo desconhecido e erro, nao cor silenciosa.
     */
    static TokenType scopeType(String scope, int index)
            throws Exception {
        String s = scope == null ? ""
                : scope.trim().toLowerCase(Locale.US);
        if (s.equals("keyword")) return TokenType.KEYWORD;
        if (s.equals("string")) return TokenType.STRING;
        if (s.equals("number")) return TokenType.NUMBER;
        if (s.equals("comment")) return TokenType.COMMENT;
        if (s.equals("type") || s.equals("class")
                || s.equals("builtin")) return TokenType.TYPE;
        if (s.equals("function") || s.equals("method")) {
            return TokenType.FUNCTION;
        }
        if (s.equals("operator")) return TokenType.OPERATOR;
        if (s.equals("tag")) return TokenType.TAG;
        if (s.equals("attribute")) return TokenType.ATTRIBUTE;
        if (s.equals("property")) return TokenType.PROPERTY;
        if (s.equals("value") || s.equals("constant")
                || s.equals("literal")) return TokenType.VALUE;
        if (s.equals("annotation") || s.equals("decorator")) {
            return TokenType.ANNOTATION;
        }
        if (s.equals("normal") || s.equals("plain")
                || s.equals("variable")) return TokenType.NORMAL;
        throw new Exception("regra " + index
                + " com scope desconhecido: " + scope
                + " (use keyword, string, number, comment,"
                + " type, function, operator, tag, attribute,"
                + " property, value, annotation ou normal)");
    }
}
