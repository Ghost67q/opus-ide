package com.opus.engine.mcp;

import android.content.Context;

import com.opus.engine.Files;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.UUID;

/**
 * Persistência do MCP: files/mcp/state.json (tokens só com hash).
 *
 * Sincronização: o monitor desta instância é a trava única do
 * estado. Quem lê ou altera {@link #data} sincroniza em {@code this}
 * (McpAuth/McpPermissions/McpClients fazem isso) e {@link #save()}
 * também — assim nenhum save grava uma mutação pela metade.
 *
 * Escrita atômica: grava em arquivo temporário único, fsync e
 * rename por cima; antes de substituir, a versão anterior íntegra
 * vira state.json.bak. Se o state.json estiver corrompido na
 * abertura, ele é preservado como state.json.corrupt-<ts> e o
 * backup .bak é tentado antes de começar do zero — nunca se perde
 * tudo em silêncio.
 */
public final class McpState {

    private final Context ctx;
    public final JSONObject data;

    public McpState(Context ctx) {
        this.ctx = ctx;
        data = load();
        synchronized (this) {
            ensureShapeLocked();
        }
    }

    private JSONObject load() {
        File file = stateFile();
        if (!file.isFile()) return new JSONObject();
        try {
            return new JSONObject(Files.readText(file));
        } catch (Throwable corrupt) {
            preserveCorrupt(file);
            File backup = backupFile();
            if (backup.isFile()) {
                try {
                    return new JSONObject(Files.readText(backup));
                } catch (Throwable ignored) {
                    preserveCorrupt(backup);
                }
            }
            return new JSONObject();
        }
    }

    /** Copia o arquivo ilegível para <nome>.corrupt-<ts>. */
    private void preserveCorrupt(File file) {
        try {
            File kept = new File(dir(),
                    file.getName() + ".corrupt-" + System.currentTimeMillis());
            InputStream in = new FileInputStream(file);
            try {
                OutputStream out = new FileOutputStream(kept);
                try {
                    byte[] buffer = new byte[8192];
                    int read;
                    while ((read = in.read(buffer)) >= 0) {
                        out.write(buffer, 0, read);
                    }
                    out.flush();
                } finally {
                    out.close();
                }
            } finally {
                in.close();
            }
        } catch (Throwable ignored) {}
    }

    /** Garante os campos com o tipo certo; chamador segura a trava. */
    private void ensureShapeLocked() {
        try {
            if (!(data.opt("port") instanceof Number)) {
                data.put("port", McpManager.DEFAULT_PORT);
            }
            if (!(data.opt("enabled") instanceof Boolean)) {
                data.put("enabled", false);
            }
            if (data.optJSONArray("tokens") == null) {
                data.put("tokens", new JSONArray());
            }
            if (data.optJSONObject("permissions") == null) {
                data.put("permissions", new JSONObject());
            }
            if (data.optJSONObject("toolExceptions") == null) {
                data.put("toolExceptions", new JSONObject());
            }
            if (data.optJSONArray("connections") == null) {
                data.put("connections", new JSONArray());
            }
        } catch (Throwable ignored) {}
    }

    public File dir() {
        File dir = new File(ctx.getFilesDir(), "mcp");
        dir.mkdirs();
        return dir;
    }

    private File stateFile() {
        return new File(dir(), "state.json");
    }

    private File backupFile() {
        return new File(dir(), "state.json.bak");
    }

    public File historyFile() {
        return new File(dir(), "history.jsonl");
    }

    /** Save atômico (tmp único + fsync + rename, .bak do anterior). */
    synchronized void save() {
        File target = stateFile();
        File tmp = new File(dir(),
                "state.json.tmp-" + UUID.randomUUID().toString());
        try {
            byte[] bytes = data.toString(2).getBytes(Files.UTF8);
            FileOutputStream out = new FileOutputStream(tmp);
            try {
                out.write(bytes);
                out.flush();
                try { out.getFD().sync(); } catch (Throwable ignored) {}
            } finally {
                out.close();
            }
            if (target.isFile()) {
                File bakTmp = new File(dir(), "state.json.bak.tmp-"
                        + UUID.randomUUID().toString());
                try {
                    Files.copy(target, bakTmp);
                    if (!bakTmp.renameTo(backupFile())) {
                        backupFile().delete();
                        bakTmp.renameTo(backupFile());
                    }
                } catch (Throwable ignored) {
                    bakTmp.delete();
                }
            }
            if (!tmp.renameTo(target)) {
                // Alguns filesystems recusam rename por cima.
                target.delete();
                if (!tmp.renameTo(target)) {
                    Files.writeBytes(target, bytes);
                    tmp.delete();
                }
            }
        } catch (Throwable ignored) {
            tmp.delete();
        }
    }

    public synchronized int port() {
        int port = data.optInt("port", McpManager.DEFAULT_PORT);
        return port < 1 || port > 65535 ? McpManager.DEFAULT_PORT : port;
    }

    public synchronized boolean enabled() {
        return data.optBoolean("enabled", false);
    }

    public synchronized void put(String key, Object value) {
        try { data.put(key, value); } catch (Throwable ignored) {}
        save();
    }
}
