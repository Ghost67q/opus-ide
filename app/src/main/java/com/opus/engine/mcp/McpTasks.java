package com.opus.engine.mcp;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Tarefas assíncronas do MCP (build, download de libs, debug):
 * id, cliente, projeto, estado, progresso, logs e resultado.
 *
 * Cancelamento: {@link #cancel(String)} marca a tarefa como
 * "cancelled", que é estado TERMINAL — o update final do trabalho
 * em andamento (completed/failed/running) não sobrescreve um
 * cancelamento, nem um completed/failed já registrado. Quem
 * executa pode consultar {@link #isCancelled(JSONObject)} entre
 * etapas para parar de verdade; a marcação em si é imediata.
 */
public final class McpTasks {

    private static final int MAX_TASKS = 100;
    private static final long KEEP_FINISHED_MS = 60 * 60 * 1000L;

    private final McpManager manager;
    final Map<String, JSONObject> tasks =
            new ConcurrentHashMap<String, JSONObject>();

    public McpTasks(McpManager manager) {
        this.manager = manager;
    }

    public JSONObject create(String client, String tool, String project) {
        prune();
        JSONObject task = new JSONObject();
        try {
            task.put("id", UUID.randomUUID().toString());
            task.put("client", client);
            task.put("tool", tool);
            task.put("project", project == null ? "" : project);
            task.put("status", "running");
            task.put("progress", 0);
            task.put("step", "Starting");
            task.put("startedAt", System.currentTimeMillis());
            task.put("log", "");
        } catch (Throwable ignored) {}
        tasks.put(task.optString("id"), task);
        manager.notifyChanged();
        return task;
    }

    public JSONObject get(String taskId) {
        return taskId == null ? null : tasks.get(taskId);
    }

    /** Cópias de todas as tarefas, mais recentes primeiro. */
    public List<JSONObject> list() {
        prune();
        List<JSONObject> out = new ArrayList<JSONObject>();
        for (JSONObject task : tasks.values()) {
            try {
                synchronized (task) {
                    out.add(new JSONObject(task.toString()));
                }
            } catch (Throwable ignored) {}
        }
        Collections.sort(out, new Comparator<JSONObject>() {
            @Override public int compare(JSONObject a, JSONObject b) {
                long x = a.optLong("startedAt");
                long y = b.optLong("startedAt");
                return x > y ? -1 : (x < y ? 1 : 0);
            }
        });
        return out;
    }

    static boolean isTerminal(String status) {
        return "completed".equals(status) || "failed".equals(status)
                || "cancelled".equals(status);
    }

    public boolean isCancelled(JSONObject task) {
        return task != null && "cancelled".equals(task.optString("status"));
    }

    public boolean isCancelled(String taskId) {
        return isCancelled(get(taskId));
    }

    /**
     * Cancela a tarefa se ainda estiver rodando. Devolve a tarefa
     * (já terminal continua como estava) ou null se não existe.
     */
    public JSONObject cancel(String taskId) {
        JSONObject task = get(taskId);
        return task == null ? null : cancel(task);
    }

    public JSONObject cancel(JSONObject task) {
        if (task == null) return null;
        synchronized (task) {
            if (!isTerminal(task.optString("status"))) {
                try {
                    long now = System.currentTimeMillis();
                    task.put("status", "cancelled");
                    task.put("step", "Cancelled by client");
                    task.put("cancelledAt", now);
                    task.put("finishedAt", now);
                } catch (Throwable ignored) {}
            }
        }
        manager.notifyChanged();
        return task;
    }

    public void update(JSONObject task, String status, double progress,
                String step, String result) {
        if (task == null) return;
        synchronized (task) {
            // Terminal é terminal: cancelled/completed/failed não
            // são sobrescritos pelo update que chega depois.
            if (isTerminal(task.optString("status"))) return;
            try {
                if (status != null) task.put("status", status);
                task.put("progress", progress);
                if (step != null) task.put("step", step);
                if (result != null) task.put("result", result);
                if (isTerminal(status)) {
                    task.put("finishedAt", System.currentTimeMillis());
                }
            } catch (Throwable ignored) {}
        }
        manager.notifyChanged();
    }

    /** Campo extra na tarefa (build/prova), mesmo JSON. */
    public void attach(JSONObject task, String key,
                       Object value) {
        if (task == null || key == null) return;
        synchronized (task) {
            try {
                task.put(key, value == null
                        ? JSONObject.NULL : value);
            } catch (Throwable ignored) {}
        }
        manager.notifyChanged();
    }

    public void appendLog(JSONObject task, String line) {
        if (task == null || line == null) return;
        synchronized (task) {
            try {
                String log = task.optString("log", "") + line + "\n";
                if (log.length() > 100000) {
                    log = log.substring(log.length() - 100000);
                }
                task.put("log", log);
            } catch (Throwable ignored) {}
        }
    }

    /** Remove terminais antigas e limita o total guardado. */
    private void prune() {
        long now = System.currentTimeMillis();
        for (Map.Entry<String, JSONObject> entry : tasks.entrySet()) {
            JSONObject task = entry.getValue();
            if (isTerminal(task.optString("status"))
                    && now - task.optLong("finishedAt", now)
                            > KEEP_FINISHED_MS) {
                tasks.remove(entry.getKey(), task);
            }
        }
        while (tasks.size() > MAX_TASKS) {
            String oldestId = null;
            long oldest = Long.MAX_VALUE;
            for (Map.Entry<String, JSONObject> entry : tasks.entrySet()) {
                JSONObject task = entry.getValue();
                if (!isTerminal(task.optString("status"))) continue;
                long started = task.optLong("startedAt", 0);
                if (started < oldest) {
                    oldest = started;
                    oldestId = entry.getKey();
                }
            }
            if (oldestId == null || tasks.remove(oldestId) == null) break;
        }
    }
}
