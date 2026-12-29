package com.opus.ide.plugins;

import com.opus.engine.plugin.PluginHost;

import org.json.JSONObject;

import java.util.concurrent.TimeUnit;

/**
 * APIs do host que o plugin chama (o runtime ja impoe
 * a permissao por metodo antes de chegar aqui):
 *
 * files.read/write/list/exists/mkdir/delete — confinados
 *   a pasta do projeto atual; traversal/symlink pra fora
 *   e erro; raiz do projeto, config.json e .opus/ sao
 *   protegidos de escrita/apagar (config vai por
 *   project.config.set, toggle nao se auto-liga).
 * editor.registerSyntax — registro persistido de cores
 *   (PluginSyntaxRegistry) + recolori editor aberto.
 * editor.getActive/getText/getSelection (editor.read) e
 *   setText/insertText/replaceSelection/open
 *   (editor.write) — editor real da IDE, so arquivo
 *   aberto (outro caminho e files.*); config.json/.opus
 *   protegidos de escrita tambem aqui. setText marca
 *   alterado, nao salva (salvar e do usuario).
 * notifications.show — aviso interno da IDE (notice)
 *   com o nome do plugin + linha no log do projeto.
 * build.run — startBuild real da tela do projeto.
 * preview.run — mcpRunPreview real (mesmo fluxo do
 *   Executar/MCP, sem duplicar sandbox).
 * logs.get — build (buildLog da tela/arquivo salvo) e
 *   app (canal opus-debug do Logger), fontes reais.
 * project.config.get/set — ProjectConfig real, chaves
 *   seguras com validacao, save() + header atualizado.
 * net.fetch — HTTP(S) real com teto de tamanho/timeout
 *   e bloqueio de endereco local/privado.
 *
 * Metodo desconhecido = erro claro pro plugin.
 */
final class PluginHostImpl implements PluginHost {

    private final PluginHostFiles files;
    private final PluginHostEditor editor;
    private final PluginHostActions actions;
    private final PluginHostLogs logs;
    private final PluginHostConfig config;
    private final PluginHostNet net;

    PluginHostImpl(PluginManager manager) {
        PluginHostSupport support =
                new PluginHostSupport(manager);
        PluginHostPaths paths = new PluginHostPaths(support);
        files = new PluginHostFiles(paths);
        editor = new PluginHostEditor(support, paths);
        actions = new PluginHostActions(support);
        logs = new PluginHostLogs(support);
        config = new PluginHostConfig(support);
        net = new PluginHostNet();
    }

    @Override
    public JSONObject call(String pluginId, String method,
            JSONObject params) throws Exception {
        if (method == null) {
            throw new Exception("metodo ausente");
        }
        JSONObject p = params == null
                ? new JSONObject() : params;
        if (method.equals("files.read")) return files.filesRead(p);
        if (method.equals("files.write")) return files.filesWrite(p);
        if (method.equals("files.list")) return files.filesList(p);
        if (method.equals("files.exists")) {
            return files.filesExists(p);
        }
        if (method.equals("files.mkdir")) return files.filesMkdir(p);
        if (method.equals("files.delete")) {
            return files.filesDelete(p);
        }
        if (method.equals("editor.registerSyntax")) {
            return editor.registerSyntax(pluginId, p);
        }
        if (method.equals("editor.getActive")) {
            return editor.editorGetActive();
        }
        if (method.equals("editor.getText")) {
            return editor.editorGetText(p);
        }
        if (method.equals("editor.getSelection")) {
            return editor.editorGetSelection();
        }
        if (method.equals("editor.setText")) {
            return editor.editorSetText(p);
        }
        if (method.equals("editor.insertText")) {
            return editor.editorInsertText(p, false);
        }
        if (method.equals("editor.replaceSelection")) {
            return editor.editorInsertText(p, true);
        }
        if (method.equals("editor.open")) {
            return editor.editorOpen(p);
        }
        if (method.equals("notifications.show")) {
            return actions.notificationsShow(pluginId, p);
        }
        if (method.equals("build.run")) return actions.buildRun();
        if (method.equals("preview.run")) return actions.previewRun(p);
        if (method.equals("logs.get")) return logs.logsGet(p);
        if (method.equals("project.config.get")) {
            return config.configGet(p);
        }
        if (method.equals("project.config.set")) {
            return config.configSet(p);
        }
        if (method.equals("net.fetch")) return net.netFetch(p);
        throw new Exception("metodo desconhecido: " + method);
    }
}
