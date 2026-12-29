package com.opus.engine.plugin;

import org.json.JSONObject;

/**
 * Lado da IDE do protocolo: o PluginProtocol ja conferiu
 * a permissao e resolveu internamente log, ui.*,
 * plugin.*, storage.*, commands.*, services.* e
 * terminal.execute; o resto chega aqui:
 *
 *   files.read/write/list/exists/mkdir/delete
 *   editor.registerSyntax, editor.getActive/getText/
 *     getSelection/setText/insertText/replaceSelection/open
 *   build.run, preview.run, logs.get,
 *   project.config.get/set, net.fetch,
 *   notifications.show
 *
 * Roda em thread do pool do protocolo (nunca na thread de
 * leitura nem na UI), com timeout por metodo: chamada
 * lenta demais vira erro JS pro plugin e o resultado
 * tardio e descartado. params e o objeto que o bootstrap
 * montou (ver docs/PLUGINS.md); retorno vira o resultado
 * da chamada opus correspondente (null vira {}). Excecao
 * vira erro JS com a mensagem.
 */
public interface PluginHost {

    JSONObject call(String pluginId, String method,
            JSONObject params) throws Exception;
}
