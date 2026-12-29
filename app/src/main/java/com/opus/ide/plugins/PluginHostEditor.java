package com.opus.ide.plugins;

import com.opus.engine.Files;
import com.opus.engine.Models;
import com.opus.ide.core.MainActivity;
import com.opus.ide.screens.editor.EditorScreen;
import com.opus.ide.screens.editor.sora.EditorHost;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.List;
import java.util.concurrent.Callable;

/**
 * editor.* do host: registerSyntax (registro
 * persistido de cores + recolori o editor aberto) e
 * getActive/getText/getSelection/setText/insertText/
 * replaceSelection/open sobre o editor real da IDE,
 * so arquivo aberto; config.json/.opus protegidos de
 * escrita tambem aqui. setText marca alterado, nao
 * salva (salvar e do usuario).
 */
final class PluginHostEditor {

    private static final int MAX_EDITOR_TEXT_BYTES =
            2 * 1024 * 1024;
    private static final int MAX_SELECTION_CHARS = 65536;

    private final PluginHostSupport support;
    private final PluginHostPaths paths;

    PluginHostEditor(PluginHostSupport support,
            PluginHostPaths paths) {
        this.support = support;
        this.paths = paths;
    }

    // ---------- editor.registerSyntax ----------

    JSONObject registerSyntax(String pluginId,
            JSONObject p) throws Exception {
        // Bootstrap manda {syntax: {...}}; aceita tambem
        // extensions/rules no topo. Sem rules, keywords
        // vira regra de palavra-chave (exemplo da doc).
        JSONObject syntax = p.optJSONObject("syntax");
        JSONObject source = syntax == null ? p : syntax;
        JSONArray rules = source.optJSONArray("rules");
        if (rules == null || rules.length() == 0) {
            rules = keywordRules(
                    source.optJSONArray("keywords"));
        }
        List<String> extensions = PluginSyntaxRegistry
                .register(support.manager.appContext(), pluginId,
                        source.optJSONArray("extensions"),
                        rules);
        // Editor aberto recolori na hora, sem fechar.
        MainActivity activity = support.manager.activity();
        if (activity != null) {
            activity.postUi(new Runnable() {
                @Override public void run() {
                    EditorHost.refreshLanguages();
                }
            });
        }
        JSONArray exts = new JSONArray();
        for (String ext : extensions) exts.put(ext);
        JSONObject out = new JSONObject();
        out.put("registered", true);
        out.put("extensions", exts);
        return out;
    }

    /** keywords: [...] -> uma regra scope keyword. */
    private JSONArray keywordRules(JSONArray keywords)
            throws Exception {
        if (keywords == null || keywords.length() == 0) {
            return null;
        }
        StringBuilder pattern = new StringBuilder("\\b(");
        int count = 0;
        for (int i = 0; i < keywords.length()
                && count < 128; i++) {
            String word = keywords.optString(i, "").trim();
            if (!word.matches("[A-Za-z_$][A-Za-z0-9_$]*")) {
                continue;
            }
            if (count > 0) pattern.append('|');
            pattern.append(word);
            count++;
        }
        if (count == 0) return null;
        pattern.append(")\\b");
        JSONObject rule = new JSONObject();
        rule.put("pattern", pattern.toString());
        rule.put("scope", "keyword");
        JSONArray rules = new JSONArray();
        rules.put(rule);
        return rules;
    }

    // ---------- editor.* / notifications.show ----------

    private EditorScreen requireEditor() throws Exception {
        support.requireProject();
        MainActivity activity = support.manager.activity();
        EditorScreen screen = activity == null ? null
                : activity.editorScreen();
        if (screen == null) {
            throw new Exception("editor indisponivel");
        }
        return screen;
    }

    /** Arquivo pedido (path) ou o ativo, ja resolvido. */
    private File editorTarget(JSONObject p,
            boolean required) throws Exception {
        String path = p.isNull("path") ? ""
                : p.optString("path", "").trim();
        if (!path.isEmpty()) return paths.resolvePath(path);
        if (!required) return null;
        EditorScreen screen = requireEditor();
        File active = screen.currentFile();
        if (active == null) {
            throw new Exception("nenhum arquivo aberto "
                    + "no editor");
        }
        return active.getCanonicalFile();
    }

    private JSONObject editorInfo(File file,
            EditorScreen screen) throws Exception {
        JSONObject out = new JSONObject();
        out.put("open", file != null);
        if (file == null) {
            out.put("path", JSONObject.NULL);
            return out;
        }
        out.put("path", paths.relativePath(file));
        out.put("absolutePath", file.getAbsolutePath());
        out.put("name", file.getName());
        boolean active = screen.currentFile() != null
                && screen.currentFile().getAbsolutePath()
                        .equals(file.getAbsolutePath());
        out.put("active", active);
        out.put("dirty", active && screen.isDirty());
        if (active) {
            int[] cursor = screen.cursorLineColumn();
            out.put("line", cursor[0]);
            out.put("column", cursor[1]);
        }
        return out;
    }

    JSONObject editorGetActive() throws Exception {
        final EditorScreen screen = requireEditor();
        return support.runOnUi(new Callable<JSONObject>() {
            @Override public JSONObject call()
                    throws Exception {
                File active = screen.currentFile();
                JSONObject out = editorInfo(active, screen);
                out.put("loaded", screen.isLoaded());
                return out;
            }
        });
    }

    JSONObject editorGetText(final JSONObject p)
            throws Exception {
        final EditorScreen screen = requireEditor();
        final File target = editorTarget(p, true);
        return support.runOnUi(new Callable<JSONObject>() {
            @Override public JSONObject call()
                    throws Exception {
                String text = screen.textOf(target);
                if (text == null) {
                    throw new Exception("arquivo nao aberto "
                            + "no editor: "
                            + paths.relativePath(target)
                            + " (use editor.open antes)");
                }
                JSONObject out = editorInfo(target, screen);
                out.put("text", text);
                out.put("length", text.length());
                return out;
            }
        });
    }

    JSONObject editorGetSelection()
            throws Exception {
        final EditorScreen screen = requireEditor();
        return support.runOnUi(new Callable<JSONObject>() {
            @Override public JSONObject call()
                    throws Exception {
                File active = screen.currentFile();
                if (active == null) {
                    throw new Exception("nenhum arquivo "
                            + "aberto no editor");
                }
                int[] range = screen.selectionRange();
                if (range == null) {
                    throw new Exception(
                            "selecao indisponivel");
                }
                String text = screen.selectedText();
                boolean truncated = text.length()
                        > MAX_SELECTION_CHARS;
                JSONObject out = editorInfo(active, screen);
                out.put("text", truncated
                        ? text.substring(0,
                                MAX_SELECTION_CHARS)
                        : text);
                out.put("truncated", truncated);
                out.put("empty", range[0] == range[2]
                        && range[1] == range[3]);
                out.put("startLine", range[0] + 1);
                out.put("startColumn", range[1] + 1);
                out.put("endLine", range[2] + 1);
                out.put("endColumn", range[3] + 1);
                return out;
            }
        });
    }

    private String requireText(JSONObject p)
            throws Exception {
        if (!p.has("text") || p.isNull("text")) {
            throw new Exception("text ausente");
        }
        String text = p.optString("text", "");
        if (text.getBytes(Files.UTF8).length
                > MAX_EDITOR_TEXT_BYTES) {
            throw new Exception("text acima do teto de "
                    + MAX_EDITOR_TEXT_BYTES + " bytes");
        }
        return text;
    }

    JSONObject editorSetText(final JSONObject p)
            throws Exception {
        final EditorScreen screen = requireEditor();
        final File target = editorTarget(p, true);
        // config.json/.opus nao se escreve nem pelo editor.
        paths.requireWritable(target, paths.relativePath(target));
        final String text = requireText(p);
        return support.runOnUi(new Callable<JSONObject>() {
            @Override public JSONObject call()
                    throws Exception {
                if (!screen.setTextOf(target, text)) {
                    throw new Exception("arquivo nao aberto "
                            + "no editor: "
                            + paths.relativePath(target)
                            + " (use editor.open antes)");
                }
                JSONObject out = editorInfo(target, screen);
                out.put("dirty", true);
                out.put("length", text.length());
                return out;
            }
        });
    }

    JSONObject editorInsertText(final JSONObject p,
            final boolean replace) throws Exception {
        final EditorScreen screen = requireEditor();
        final String text = requireText(p);
        return support.runOnUi(new Callable<JSONObject>() {
            @Override public JSONObject call()
                    throws Exception {
                File active = screen.currentFile();
                if (active == null || !screen.isLoaded()) {
                    throw new Exception("nenhum arquivo "
                            + "aberto no editor");
                }
                paths.requireWritable(active.getCanonicalFile(),
                        paths.relativePath(active));
                boolean done = replace
                        ? screen.replaceSelection(text)
                        : screen.insertText(text);
                if (!done) {
                    throw new Exception(
                            "editor nao aceitou o texto");
                }
                JSONObject out = editorInfo(active, screen);
                out.put("dirty", true);
                return out;
            }
        });
    }

    JSONObject editorOpen(final JSONObject p)
            throws Exception {
        final Models.ProjectInfo project = support.requireProject();
        String path = p.optString("path", "").trim();
        if (path.isEmpty()) {
            throw new Exception("path ausente");
        }
        final File target = paths.resolvePath(path);
        String rel = paths.relativePath(target);
        if (rel.equals(".opus")
                || rel.startsWith(".opus/")) {
            throw new Exception(
                    ".opus/ e interno da IDE e protegido");
        }
        if (!target.isFile()) {
            throw new Exception("arquivo nao existe: "
                    + path);
        }
        final MainActivity activity = support.manager.activity();
        if (activity == null) {
            throw new Exception("IDE nao anexada");
        }
        return support.runOnUi(new Callable<JSONObject>() {
            @Override public JSONObject call()
                    throws Exception {
                activity.showEditor(project, target);
                JSONObject out = new JSONObject();
                out.put("path", paths.relativePath(target));
                out.put("opened", true);
                return out;
            }
        });
    }
}
