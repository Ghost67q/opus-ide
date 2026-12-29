package com.opus.engine.mcp.tools;

import com.opus.engine.linux.LinuxConsole;
import com.opus.engine.linux.LinuxSession;
import com.opus.engine.mcp.McpManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** linux_sessions / linux_stop. */
final class LinuxSessionsTool {

    private LinuxSessionsTool() {}

    // ---------- sessions / stop ----------

    static JSONObject sessions(McpManager manager,
            LinuxConsole console) throws Exception {
        JSONArray list = new JSONArray();
        for (LinuxSession session : console.sessions()) {
            list.put(new JSONObject()
                    .put("id", session.id())
                    .put("state", session.state().name())
                    .put("running", session.isRunning())
                    .put("exitCode", session.exitCode())
                    .put("columns", session.columns())
                    .put("rows", session.rows())
                    .put("owner", "human".equals(session.id())
                            ? "user" : "agent"));
        }
        JSONArray tasks = new JSONArray();
        for (JSONObject task : manager.tasks.list()) {
            String tool = task.optString("tool", "");
            String taskStatus = task.optString("status");
            if (tool.startsWith("linux_")
                    && !"completed".equals(taskStatus)
                    && !"failed".equals(taskStatus)
                    && !"cancelled".equals(taskStatus)) {
                tasks.put(new JSONObject()
                        .put("taskId", task.optString("id"))
                        .put("tool", tool)
                        .put("status", task.optString("status"))
                        .put("step", task.optString("step")));
            }
        }
        LinuxConsole.Status status = console.status();
        return new JSONObject()
                .put("sessions", list)
                .put("runningSessions", status.runningSessions)
                .put("runningTasks", tasks)
                .put("installed", status.installed)
                .put("ready", status.ready)
                .put("ptySupported", status.ptySupported);
    }

    static JSONObject stop(McpManager manager,
            LinuxConsole console, JSONObject args)
            throws Exception {
        List<String> stopped = new ArrayList<String>();
        String taskId = args.optString("taskId", "").trim();
        String sessionId = args.optString("session", "").trim();
        boolean all = args.optBoolean("all", false);
        if (!taskId.isEmpty()) {
            JSONObject task = manager.tasks.get(taskId);
            if (task == null) {
                throw new Exception("Task not found: " + taskId);
            }
            LinuxTools.cancelTask(manager, taskId);
            manager.tasks.cancel(taskId);
            stopped.add("task:" + taskId);
        }
        if (all) {
            for (LinuxSession session : console.sessions()) {
                if (session.isRunning()) {
                    stopped.add("session:" + session.id());
                }
            }
            console.stopAllSessions();
            LinuxExecTool.COLLECTORS.clear();
            console.cancelInstall();
        } else if (!sessionId.isEmpty()) {
            LinuxSession session = console.session(sessionId);
            if (session == null) {
                throw new Exception(
                        "Linux session not found: " + sessionId);
            }
            console.stopSession(sessionId);
            LinuxExecTool.COLLECTORS.remove(sessionId);
            stopped.add("session:" + sessionId);
        } else if (taskId.isEmpty()) {
            LinuxSession agent = console.session("agent");
            if (agent != null && agent.isRunning()) {
                console.stopSession("agent");
                LinuxExecTool.COLLECTORS.remove("agent");
                stopped.add("session:agent");
            } else {
                throw new Exception("Nothing to stop: pass "
                        + "session, taskId or all=true "
                        + "(no agent session is running)");
            }
        }
        JSONArray out = new JSONArray();
        for (String item : stopped) out.put(item);
        return new JSONObject()
                .put("stopped", out)
                .put("runningSessions",
                        console.status().runningSessions);
    }
}
