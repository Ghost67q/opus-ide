package com.opus.ide.core;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import com.opus.engine.GithubImport;
import com.opus.engine.Models;
import com.opus.ui.core.I18n;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Estado dos clones do GitHub em andamento.
 *
 * Fonte única para a tela de projetos e para a notificação:
 * o CloneService executa a fila em segundo plano e grava o
 * progresso aqui; a tela só lê e atualiza os cards. Sair da
 * tela ou do app não encerra o clone — quem segura o
 * processo é o serviço foreground.
 *
 * Job concluído ou cancelado sai da lista (o projeto pronto
 * aparece na lista normal); job com erro fica até o usuário
 * tentar de novo ou remover.
 */
public final class CloneJobs {

    public static final int STATE_QUEUED = 0;
    public static final int STATE_RUNNING = 1;
    public static final int STATE_FAILED = 2;
    public static final int STATE_DONE = 3;
    public static final int STATE_CANCELLED = 4;

    /** Um clone na fila, rodando ou com erro esperando ação. */
    public static final class Job {
        public final long id;
        public final String url;
        public final String branch;
        public final AtomicBoolean cancel = new AtomicBoolean(false);

        public volatile int state = STATE_QUEUED;
        public volatile String name;
        /** owner/repo ou descrição, quando os metadados chegam. */
        public volatile String detail = "";
        /** metadata, download, extract, detect ou queued. */
        public volatile String phase = "queued";
        public volatile long done;
        public volatile long total;
        /** 0..100 da fase atual; -1 = total desconhecido. */
        public volatile int percent = -1;
        public volatile boolean cancelling;
        public volatile String error;
        public volatile Models.ProjectInfo project;
        public volatile Bitmap icon;

        Job(long id, String url, String branch) {
            this.id = id;
            this.url = url;
            this.branch = branch;
            this.name = nameFromUrl(url);
        }

        public boolean isActive() {
            return state == STATE_QUEUED || state == STATE_RUNNING;
        }
    }

    public interface Listener {
        /** Fila/progresso mudou (entregue na thread principal). */
        void onCloneJobsChanged();

        /** Job terminou: sucesso, erro ou cancelamento. */
        void onCloneJobFinished(Job job);
    }

    private static final List<Job> JOBS = new ArrayList<Job>();
    private static final List<Listener> LISTENERS =
            new CopyOnWriteArrayList<Listener>();
    private static final AtomicLong NEXT_ID = new AtomicLong(1);
    private static final Handler MAIN =
            new Handler(Looper.getMainLooper());
    private static final long NOTIFY_THROTTLE_MS = 200;

    private static volatile boolean appForeground = true;
    private static long lastNotifyAt;
    private static boolean notifyScheduled;

    private CloneJobs() {}

    // ---------- API da tela ----------

    /** Enfileira o clone e sobe o serviço foreground. */
    public static Job start(Context ctx, String url, String branch) {
        Job job = new Job(NEXT_ID.getAndIncrement(),
                url == null ? "" : url.trim(),
                branch == null ? "" : branch.trim());
        synchronized (JOBS) {
            JOBS.add(job);
        }
        notifyChanged(true);
        try {
            Intent intent = new Intent(ctx, CloneService.class);
            if (Build.VERSION.SDK_INT >= 26) {
                ctx.startForegroundService(intent);
            } else {
                ctx.startService(intent);
            }
        } catch (Throwable t) {
            finishFailure(job, MainActivity.messageOf(t));
        }
        return job;
    }

    /** Snapshot da fila na ordem em que os cards aparecem. */
    public static List<Job> jobs() {
        synchronized (JOBS) {
            return new ArrayList<Job>(JOBS);
        }
    }

    public static boolean hasActive() {
        synchronized (JOBS) {
            for (Job job : JOBS) {
                if (job.isActive()) return true;
            }
            return false;
        }
    }

    /** Job rodando agora, ou o primeiro da fila. */
    public static Job current() {
        synchronized (JOBS) {
            for (Job job : JOBS) {
                if (job.state == STATE_RUNNING) return job;
            }
            for (Job job : JOBS) {
                if (job.state == STATE_QUEUED) return job;
            }
            return null;
        }
    }

    /**
     * Cancela limpo: na fila some na hora; rodando, sinaliza o
     * motor pelo AtomicBoolean e o serviço tira o card quando
     * ele parar (sem virar erro).
     */
    public static void cancel(long id) {
        Job finished = null;
        synchronized (JOBS) {
            for (Job job : JOBS) {
                if (job.id != id) continue;
                if (job.state == STATE_QUEUED) {
                    job.state = STATE_CANCELLED;
                    JOBS.remove(job);
                    finished = job;
                } else if (job.state == STATE_RUNNING) {
                    job.cancel.set(true);
                    job.cancelling = true;
                }
                break;
            }
        }
        notifyChanged(true);
        if (finished != null) notifyFinished(finished);
    }

    /** Remove o card de erro. */
    public static void remove(long id) {
        synchronized (JOBS) {
            for (int i = JOBS.size() - 1; i >= 0; i--) {
                Job job = JOBS.get(i);
                if (job.id == id && job.state == STATE_FAILED) {
                    JOBS.remove(i);
                }
            }
        }
        notifyChanged(true);
    }

    /** Tenta de novo um job com erro, com a mesma URL/branch. */
    public static Job retry(Context ctx, long id) {
        Job failed = null;
        synchronized (JOBS) {
            for (int i = JOBS.size() - 1; i >= 0; i--) {
                Job job = JOBS.get(i);
                if (job.id == id && job.state == STATE_FAILED) {
                    failed = job;
                    JOBS.remove(i);
                }
            }
        }
        if (failed == null) return null;
        return start(ctx, failed.url, failed.branch);
    }

    public static void addListener(Listener listener) {
        if (listener != null && !LISTENERS.contains(listener)) {
            LISTENERS.add(listener);
        }
    }

    public static void removeListener(Listener listener) {
        LISTENERS.remove(listener);
    }

    /** App na tela: sucesso avisa por notice, sem notificação. */
    public static void setAppForeground(boolean foreground) {
        appForeground = foreground;
    }

    public static boolean isAppForeground() {
        return appForeground;
    }

    /** Rótulo curto da fase, para card e notificação. */
    public static String phaseLabel(String phase) {
        if ("metadata".equals(phase)) return I18n.t("s_clone_phase_metadata");
        if ("download".equals(phase)) return I18n.t("s_clone_phase_download");
        if ("extract".equals(phase)) return I18n.t("s_clone_phase_extract");
        if ("detect".equals(phase)) return I18n.t("s_clone_phase_detect");
        if ("queued".equals(phase)) return I18n.t("s_clone_phase_queued");
        return phase == null ? "" : phase;
    }

    // ---------- API do serviço ----------

    /** Próximo da fila, já marcado como rodando. */
    static Job nextQueued() {
        synchronized (JOBS) {
            for (Job job : JOBS) {
                if (job.state == STATE_QUEUED) {
                    job.state = STATE_RUNNING;
                    job.phase = "metadata";
                    job.done = 0;
                    job.total = 0;
                    job.percent = -1;
                    return job;
                }
            }
            return null;
        }
    }

    static boolean hasQueued() {
        synchronized (JOBS) {
            for (Job job : JOBS) {
                if (job.state == STATE_QUEUED) return true;
            }
            return false;
        }
    }

    /** Nome, detalhe e ícone reais vindos dos metadados. */
    static void applyMetadata(Job job, GithubImport.Metadata meta) {
        if (meta == null) return;
        if (meta.name != null && !meta.name.trim().isEmpty()) {
            job.name = meta.name.trim();
        } else if (meta.repo != null && !meta.repo.trim().isEmpty()) {
            job.name = meta.repo.trim();
        }
        StringBuilder detail = new StringBuilder();
        if (meta.owner != null && !meta.owner.trim().isEmpty()) {
            detail.append(meta.owner.trim());
            if (meta.repo != null && !meta.repo.trim().isEmpty()) {
                detail.append('/').append(meta.repo.trim());
            }
        }
        if (detail.length() == 0 && meta.description != null) {
            detail.append(meta.description.trim());
        }
        if (detail.length() > 0) job.detail = detail.toString();
        if (meta.iconPng != null && meta.iconPng.length > 0) {
            try {
                Bitmap bitmap = BitmapFactory.decodeByteArray(
                        meta.iconPng, 0, meta.iconPng.length);
                if (bitmap != null) job.icon = bitmap;
            } catch (Throwable ignored) {
                // Ícone ilegível: card fica com a letra do tema.
            }
        }
        notifyChanged(true);
    }

    static void updateProgress(Job job, String phase,
                               long done, long total) {
        if (phase != null && !phase.isEmpty()) job.phase = phase;
        job.done = Math.max(0, done);
        job.total = Math.max(0, total);
        // metadata/detect são passo único (0..1): barra
        // indeterminada, sem 0%/100% sem significado.
        boolean stepped = "download".equals(job.phase)
                || "extract".equals(job.phase);
        job.percent = stepped && job.total > 0
                ? (int) Math.max(0, Math.min(100,
                        job.done * 100 / job.total))
                : -1;
        notifyChanged(false);
    }

    static void finishSuccess(Job job, Models.ProjectInfo project) {
        job.project = project;
        job.state = STATE_DONE;
        if (project != null && project.config != null
                && project.config.name != null
                && !project.config.name.trim().isEmpty()) {
            job.name = project.config.name.trim();
        }
        synchronized (JOBS) {
            JOBS.remove(job);
        }
        notifyChanged(true);
        notifyFinished(job);
    }

    static void finishFailure(Job job, String error) {
        job.state = STATE_FAILED;
        job.cancelling = false;
        job.error = error == null || error.trim().isEmpty()
                ? I18n.t("s_clone_failed") : error.trim();
        notifyChanged(true);
        notifyFinished(job);
    }

    static void finishCancelled(Job job) {
        job.state = STATE_CANCELLED;
        job.cancelling = false;
        synchronized (JOBS) {
            JOBS.remove(job);
        }
        notifyChanged(true);
        notifyFinished(job);
    }

    // ---------- internos ----------

    /** Nome provisório do card: último trecho da URL. */
    private static String nameFromUrl(String url) {
        if (url == null) return "GitHub";
        String path = url.trim();
        while (path.endsWith("/")) {
            path = path.substring(0, path.length() - 1);
        }
        int slash = path.lastIndexOf('/');
        if (slash >= 0) path = path.substring(slash + 1);
        int colon = path.lastIndexOf(':');
        if (colon >= 0) path = path.substring(colon + 1);
        if (path.toLowerCase(java.util.Locale.US).endsWith(".git")) {
            path = path.substring(0, path.length() - 4);
        }
        return path.isEmpty() ? "GitHub" : path;
    }

    /**
     * Avisa a tela na thread principal, no máximo a cada
     * 200ms durante o progresso; mudança de estado vai na hora.
     */
    private static void notifyChanged(boolean force) {
        synchronized (CloneJobs.class) {
            long now = System.currentTimeMillis();
            if (!force && now - lastNotifyAt < NOTIFY_THROTTLE_MS) {
                if (!notifyScheduled) {
                    notifyScheduled = true;
                    MAIN.postDelayed(new Runnable() {
                        @Override public void run() {
                            synchronized (CloneJobs.class) {
                                notifyScheduled = false;
                            }
                            notifyChanged(true);
                        }
                    }, NOTIFY_THROTTLE_MS - (now - lastNotifyAt));
                }
                return;
            }
            lastNotifyAt = now;
        }
        MAIN.post(new Runnable() {
            @Override public void run() {
                for (Listener listener : LISTENERS) {
                    listener.onCloneJobsChanged();
                }
            }
        });
    }

    private static void notifyFinished(final Job job) {
        MAIN.post(new Runnable() {
            @Override public void run() {
                for (Listener listener : LISTENERS) {
                    listener.onCloneJobFinished(job);
                }
            }
        });
    }
}
