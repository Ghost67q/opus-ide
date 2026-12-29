package com.opus.ide.plugins;

import com.opus.engine.Models;
import com.opus.ide.core.MainActivity;

import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Base compartilhada das areas da API do host: o
 * manager, o projeto atual exigido e a execucao na
 * thread da UI. As areas (arquivos, editor, acoes,
 * logs, config, rede) delegam pra ca em vez de
 * duplicar essas guardas.
 */
final class PluginHostSupport {

    final PluginManager manager;

    PluginHostSupport(PluginManager manager) {
        this.manager = manager;
    }

    Models.ProjectInfo requireProject()
            throws Exception {
        Models.ProjectInfo project = manager.project();
        if (project == null || project.dir == null) {
            throw new Exception("nenhum projeto aberto");
        }
        return project;
    }

    // ---------- thread da UI ----------

    /**
     * Build/preview/config mexem em tela: roda na UI e
     * espera o resultado real (teto de 10s). Ja estando
     * na thread principal, roda direto.
     */
    <T> T runOnUi(final Callable<T> task)
            throws Exception {
        MainActivity activity = manager.activity();
        if (activity == null) {
            throw new Exception("IDE nao anexada");
        }
        if (android.os.Looper.myLooper()
                == android.os.Looper.getMainLooper()) {
            return task.call();
        }
        final Object[] result = new Object[1];
        final Exception[] failure = new Exception[1];
        final CountDownLatch latch = new CountDownLatch(1);
        activity.postUi(new Runnable() {
            @Override public void run() {
                try {
                    result[0] = task.call();
                } catch (Exception e) {
                    failure[0] = e;
                } catch (Throwable t) {
                    failure[0] = new Exception(
                            PluginManager.messageOf(t));
                } finally {
                    latch.countDown();
                }
            }
        });
        if (!latch.await(10, TimeUnit.SECONDS)) {
            throw new Exception(
                    "tempo esgotado esperando a tela da IDE");
        }
        if (failure[0] != null) throw failure[0];
        @SuppressWarnings("unchecked")
        T value = (T) result[0];
        return value;
    }
}
