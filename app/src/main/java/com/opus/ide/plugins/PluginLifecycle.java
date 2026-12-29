package com.opus.ide.plugins;

import com.opus.engine.Files;
import com.opus.engine.Models;
import com.opus.engine.plugin.PluginEvents;
import com.opus.engine.plugin.PluginInfo;
import com.opus.engine.plugin.PluginPaths;
import com.opus.engine.plugin.PluginPermissions;
import com.opus.engine.plugin.PluginRuntime;
import com.opus.ide.core.MainActivity;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.List;

/**
 * Ciclo de vida dos plugins no projeto atual: attach/
 * detach (project.close antes de parar), startEnabled
 * em thread de fundo subindo os nao bloqueados,
 * linguagens declaradas e HTML inicial no start, e
 * stopAll. Os metodos sincronizados sao os da fachada
 * (PluginManager), que segura o mesmo lock.
 */
final class PluginLifecycle {

    private final PluginManager manager;

    PluginLifecycle(PluginManager manager) {
        this.manager = manager;
    }

    /**
     * Projeto aberto na IDE: guarda activity/projeto
     * atuais. Trocar de projeto com plugin rodando para
     * os plugins (eles nasceram presos a pasta antiga);
     * quem chama decide subir de novo com startEnabled.
     */
    void attach(MainActivity activity,
            Models.ProjectInfo project) {
        boolean sameProject = manager.project != null
                && project != null
                && manager.project.dir.getAbsolutePath().equals(
                        project.dir.getAbsolutePath());
        if (!sameProject && manager.project != null) {
            // Fecha o anterior pros plugins dele antes de
            // parar (eles nasceram presos a pasta antiga).
            manager.sendEvent(PluginEvents.PROJECT_CLOSE,
                    PluginManager.projectData(manager.project));
            manager.previewProjectPath = null;
            stopAllLocked();
        }
        manager.activity = activity;
        manager.project = project;
    }

    /** Fecha o projeto: avisa, para plugins e limpa. */
    void detach() {
        if (manager.project != null) {
            manager.sendEvent(PluginEvents.PROJECT_CLOSE,
                    PluginManager.projectData(manager.project));
        }
        manager.previewProjectPath = null;
        stopAllLocked();
        manager.activity = null;
        manager.project = null;
    }

    /**
     * Sobe os plugins nao bloqueados pro projeto atual.
     * Sem Linux/motor pronto, ensureEngine roda em
     * thread de fundo; erro de um plugin vira log e nao
     * derruba a IDE nem os outros plugins. Projeto com
     * plugins desligados nao sobe nada.
     */
    void startEnabled() {
        if (manager.activity == null
                || manager.project == null) return;
        if (!manager.pluginsEnabledForProject()) return;
        if (manager.starting) return;
        manager.starting = true;
        final Models.ProjectInfo target = manager.project;
        Thread thread = new Thread(new Runnable() {
            @Override public void run() {
                try {
                    startEnabledBlocking(target);
                } finally {
                    synchronized (manager) {
                        manager.starting = false;
                    }
                }
            }
        }, "opus-plugins-start");
        thread.setDaemon(true);
        thread.start();
    }

    private void startEnabledBlocking(
            Models.ProjectInfo target) {
        List<PluginInfo> plugins;
        try {
            plugins = manager.store.list();
        } catch (Throwable t) {
            manager.logError(target, "listar plugins falhou: "
                    + PluginManager.messageOf(t));
            return;
        }
        if (plugins == null) return;
        int started = 0;
        for (PluginInfo info : plugins) {
            if (info == null || info.blocked) continue;
            String id = info.manifest == null
                    ? "?" : info.manifest.id;
            try {
                if (startOneBlocking(info, target)) {
                    started++;
                }
            } catch (Throwable t) {
                manager.logError(target, "plugin " + id
                        + " nao iniciou: " + PluginManager.messageOf(t));
                PluginRuntime.Listener listener =
                        manager.uiListener;
                if (listener != null) {
                    try {
                        listener.onLog(id, "nao iniciou: "
                                + PluginManager.messageOf(t));
                    } catch (Throwable ignored) {}
                }
            }
        }
        if (started > 0) {
            // Nome oficial; a engine entrega o alias
            // antigo (project.opened) pros plugins velhos.
            manager.sendEvent(PluginEvents.PROJECT_OPEN,
                    PluginManager.projectData(target));
        }
    }

    /**
     * Sobe um plugin pro projeto (motor garantido fora da
     * UI). Ja rodando = false, nada reinicia. Registra as
     * linguagens declaradas em contributes.languages com
     * regras, se editor.syntax estiver concedida.
     */
    boolean startOneBlocking(PluginInfo info,
            Models.ProjectInfo target) throws Exception {
        String id = info.manifest.id;
        if (manager.runtime.isRunning(id)) return false;
        if (!manager.runtime.engineReady()) {
            manager.runtime.ensureEngine();
        }
        registerContributedLanguages(info);
        manager.runtime.start(info, target.dir, manager.host,
                manager.internalListener());
        sendInitialUi(info);
        synchronized (manager) {
            manager.runningIds.add(id);
        }
        return true;
    }

    /**
     * HTML inicial declarado no manifest (campo ui) vai
     * pra aba como primeiro setHtml; o plugin troca
     * depois com opus.ui.setHtml. Sem ui, nada.
     */
    private void sendInitialUi(PluginInfo info) {
        try {
            if (info == null || info.manifest == null
                    || info.manifest.ui == null
                    || info.manifest.ui.isEmpty()) {
                return;
            }
            File uiFile = PluginPaths.canonicalInside(
                    info.dir, info.manifest.ui);
            if (uiFile != null && uiFile.isFile()) {
                manager.internalListener().onUiHtml(
                        info.manifest.id,
                        Files.readText(uiFile));
            }
        } catch (Throwable ignored) {}
    }

    /**
     * contributes.languages com rules vira sintaxe real no
     * registro do editor (mesmo caminho do
     * editor.registerSyntax), so com editor.syntax
     * concedida. Sem rules nao ha o que registrar: a
     * linguagem fica so declarada nos detalhes.
     */
    private void registerContributedLanguages(
            PluginInfo info) {
        try {
            if (info.manifest == null
                    || info.manifest.languages == null
                    || info.granted == null
                    || !info.granted.contains(
                            PluginPermissions.EDITOR_SYNTAX)) {
                return;
            }
            for (JSONObject language
                    : info.manifest.languages) {
                JSONArray extensions =
                        language.optJSONArray("extensions");
                JSONArray rules =
                        language.optJSONArray("rules");
                if (extensions == null || rules == null
                        || rules.length() == 0) {
                    continue;
                }
                PluginSyntaxRegistry.register(
                        manager.appContext,
                        info.manifest.id, extensions, rules);
            }
            MainActivity current = manager.activity();
            if (current != null) {
                current.postUi(new Runnable() {
                    @Override public void run() {
                        com.opus.ide.screens.editor.sora
                                .EditorHost
                                .refreshLanguages();
                    }
                });
            }
        } catch (Throwable t) {
            manager.logError(manager.project(),
                    "linguagem de plugin nao registrou: "
                            + PluginManager.messageOf(t));
        }
    }

    void stopAllLocked() {
        manager.runningIds.clear();
        try {
            manager.runtime.stopAll();
        } catch (Throwable ignored) {}
    }
}
