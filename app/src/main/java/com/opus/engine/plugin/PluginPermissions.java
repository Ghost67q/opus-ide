package com.opus.engine.plugin;

/**
 * Permissoes de plugin. O plugin declara no manifest, o
 * usuario concede uma a uma; sem concessao a chamada
 * opus.* vira excecao JS com texto claro. Nenhuma e
 * concedida por padrao. Permissão desconhecida no
 * manifest recusa o zip inteiro; manifest antigo (sem as
 * permissoes novas) continua valido.
 */
public final class PluginPermissions {

    public static final String FILES_READ = "files.read";
    public static final String FILES_WRITE = "files.write";
    public static final String EDITOR_SYNTAX = "editor.syntax";
    public static final String BUILD_RUN = "build.run";
    public static final String PROJECT_CONFIG = "project.config";
    public static final String PREVIEW_RUN = "preview.run";
    public static final String LOGS_READ = "logs.read";
    public static final String INTERNET = "internet";
    public static final String UI = "ui";
    public static final String PLUGIN_META = "plugin.meta";
    /** opus.storage.* (dados proprios persistentes). */
    public static final String STORAGE = "storage";
    /** opus.terminal.execute (comando no guest Linux). */
    public static final String TERMINAL_EXECUTE =
            "terminal.execute";
    /** opus.editor.getActive/getText/getSelection. */
    public static final String EDITOR_READ = "editor.read";
    /** opus.editor.setText/insertText/replaceSelection/open. */
    public static final String EDITOR_WRITE = "editor.write";
    /** opus.commands.register/unregister/execute/list. */
    public static final String COMMANDS = "commands";
    /** opus.notifications.show. */
    public static final String NOTIFICATIONS = "notifications";
    /** opus.services.register/unregister/list/get/call. */
    public static final String SERVICES = "services";

    public static final String[] ALL = {
            FILES_READ, FILES_WRITE, EDITOR_SYNTAX, BUILD_RUN,
            PROJECT_CONFIG, PREVIEW_RUN, LOGS_READ, INTERNET,
            UI, PLUGIN_META, STORAGE, TERMINAL_EXECUTE,
            EDITOR_READ, EDITOR_WRITE, COMMANDS, NOTIFICATIONS,
            SERVICES
    };

    private PluginPermissions() {}

    public static boolean isKnown(String permission) {
        if (permission == null) return false;
        for (int i = 0; i < ALL.length; i++) {
            if (ALL[i].equals(permission)) return true;
        }
        return false;
    }

    /**
     * Permissao exigida por um metodo do protocolo
     * (plugin -> host). null = sem permissao (log).
     * Método desconhecido tambem devolve null: quem chama
     * deve recusar metodo fora da lista conhecida antes de
     * executar (o PluginProtocol faz isso).
     */
    public static String forMethod(String method) {
        if (method == null) return null;
        if ("files.read".equals(method)
                || "files.list".equals(method)
                || "files.exists".equals(method)) {
            return FILES_READ;
        }
        if ("files.write".equals(method)
                || "files.mkdir".equals(method)
                || "files.delete".equals(method)) {
            return FILES_WRITE;
        }
        if ("editor.registerSyntax".equals(method)) {
            return EDITOR_SYNTAX;
        }
        if ("editor.getActive".equals(method)
                || "editor.getText".equals(method)
                || "editor.getSelection".equals(method)) {
            return EDITOR_READ;
        }
        if ("editor.setText".equals(method)
                || "editor.insertText".equals(method)
                || "editor.replaceSelection".equals(method)
                || "editor.open".equals(method)) {
            return EDITOR_WRITE;
        }
        if ("build.run".equals(method)) return BUILD_RUN;
        if ("preview.run".equals(method)) return PREVIEW_RUN;
        if ("logs.get".equals(method)) return LOGS_READ;
        if ("project.config.get".equals(method)
                || "project.config.set".equals(method)) {
            return PROJECT_CONFIG;
        }
        if ("net.fetch".equals(method)) return INTERNET;
        if ("ui.setHtml".equals(method)
                || "ui.postMessage".equals(method)) {
            return UI;
        }
        if ("plugin.setDescription".equals(method)
                || "plugin.setIcon".equals(method)) {
            return PLUGIN_META;
        }
        if (method.startsWith("storage.")) return STORAGE;
        if ("terminal.execute".equals(method)) {
            return TERMINAL_EXECUTE;
        }
        if (method.startsWith("commands.")) return COMMANDS;
        if ("notifications.show".equals(method)) {
            return NOTIFICATIONS;
        }
        if (method.startsWith("services.")) return SERVICES;
        return null;
    }

    /** Metodo do protocolo conhecido (com ou sem permissao). */
    public static boolean isKnownMethod(String method) {
        if (method == null) return false;
        if ("log".equals(method)) return true;
        // Prefixo conhecido nao basta: storage.foo e
        // desconhecido, nao "com permissao storage".
        if (method.startsWith("storage.")) {
            String sub = method.substring(8);
            return "get".equals(sub) || "set".equals(sub)
                    || "remove".equals(sub)
                    || "clear".equals(sub)
                    || "keys".equals(sub);
        }
        if (method.startsWith("commands.")) {
            String sub = method.substring(9);
            return "register".equals(sub)
                    || "unregister".equals(sub)
                    || "execute".equals(sub)
                    || "list".equals(sub);
        }
        if (method.startsWith("services.")) {
            String sub = method.substring(9);
            return "register".equals(sub)
                    || "unregister".equals(sub)
                    || "list".equals(sub)
                    || "get".equals(sub)
                    || "call".equals(sub);
        }
        return forMethod(method) != null;
    }
}
