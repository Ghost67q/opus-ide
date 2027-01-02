package com.opus.engine.systempreview;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;

import com.opus.engine.Models;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.InputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Lado IDE do preview system: abre socket local,
 * lanca o APK preview com porta+token do projeto e
 * manda so as entradas do payload que mudaram. O
 * socket fica aberto como heartbeat; IDE fechada =
 * preview volta pra tela de abrir na IDE. O accept
 * fica em loop na mesma porta/token ate stopCurrent
 * pra reconexao do bootstrap apos restart de processo
 * (dex novo no hot reload).
 */
public final class SystemPreviewServer {

    public interface Listener {
        void onLog(String line);
        void onState(String state);
    }

    private static SystemPreviewServer current;

    private final Context ctx;
    private final Models.ProjectInfo project;
    private final File apk;
    private final Listener listener;
    private volatile ServerSocket server;
    private volatile Socket client;
    private volatile boolean running;
    private volatile boolean stopped;

    private SystemPreviewServer(Context ctx,
                                Models.ProjectInfo project,
                                File apk,
                                Listener listener) {
        this.ctx = ctx.getApplicationContext();
        this.project = project;
        this.apk = apk;
        this.listener = listener;
    }

    public static synchronized void launch(
            Context ctx, Models.ProjectInfo project,
            File apk, Listener listener) {
        stopCurrent();
        current = new SystemPreviewServer(
                ctx, project, apk, listener);
        current.start();
    }

    public static synchronized void stopCurrent() {
        if (current != null) {
            current.stop();
            current = null;
        }
    }

    public static boolean isRunning() {
        return current != null && current.running;
    }

    private void stop() {
        stopped = true;
        running = false;
        try {
            if (client != null) client.close();
        } catch (Exception ignored) {}
        try {
            if (server != null) server.close();
        } catch (Exception ignored) {}
    }

    /**
     * Porta efemera fora da porta do MCP (configurada e real):
     * o preview system nunca toma a porta reservada do MCP
     * nem faz o MCP cair em fallback por causa dele. Se o
     * sistema insistir na porta reservada, falha aqui sem
     * tocar no MCP.
     */
    private ServerSocket bindEphemeralAvoidingMcp()
            throws Exception {
        int configured = 0;
        int bound = 0;
        try {
            com.opus.engine.mcp.McpManager manager =
                    com.opus.engine.mcp.McpManager.get(ctx);
            configured = manager.port();
            bound = manager.boundPort();
        } catch (Throwable ignored) {}
        for (int attempt = 0; attempt < 16; attempt++) {
            ServerSocket candidate = new ServerSocket(0, 1,
                    java.net.InetAddress.getByName("127.0.0.1"));
            int port = candidate.getLocalPort();
            if (port != configured && port != bound) {
                return candidate;
            }
            candidate.close();
        }
        throw new java.io.IOException(
                "sem porta local livre fora da porta do MCP");
    }

    private void log(String line) {
        if (listener != null) listener.onLog(line);
    }

    private void state(String state) {
        if (listener != null) listener.onState(state);
    }

    private void start() {
        new Thread(new Runnable() {
            @Override public void run() {
                runServer();
            }
        }, "opus-system-preview-server").start();
    }

    private void runServer() {
        try {
            SystemPreviewInfo info =
                    SystemPreviewInfo.read(project);
            if (!info.installed(ctx)) {
                state("not-installed");
                log("Preview system nao instalado: "
                        + "instale em Configuracoes de "
                        + "build > Ambiente virtual");
                return;
            }
            if (SystemPreviewTemplate.needsInstall(
                    ctx, project, info)) {
                state("outdated");
                log("Manifesto mudou: atualize o APK "
                        + "preview em Configuracoes de "
                        + "build > Ambiente virtual");
                return;
            }
            List<SystemPreviewPayload.Entry> entries =
                    SystemPreviewPayload.entries(apk);
            server = bindEphemeralAvoidingMcp();
            server.setSoTimeout(60000);
            int port = server.getLocalPort();
            String token = SystemPreviewPrefs.token(
                    ctx, project.dir);
            Intent intent = new Intent();
            intent.setComponent(new ComponentName(
                    info.previewPackage,
                    "opus.systempreview."
                            + "BootstrapActivity"));
            intent.putExtra("opus_port", port);
            intent.putExtra("opus_token", token);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            ctx.startActivity(intent);
            state("connecting");
            log("Preview system: aguardando "
                    + info.previewPackage);
            // Loop de accept na mesma porta/token ate
            // stopCurrent: com dex novo o bootstrap
            // reinicia o processo e reconecta aqui;
            // sem o loop o servidor ja estaria preso no
            // heartbeat da conexao morta e o hot reload
            // cairia. Cada conexao autentica de novo e
            // recebe so o que mudou por hash.
            boolean served = false;
            while (!stopped) {
                Socket socket;
                try {
                    socket = server.accept();
                } catch (java.net.SocketTimeoutException
                        timeout) {
                    // Primeira conexao nao veio: erro
                    // como antes. Depois de uma sessao,
                    // espera a reconexao ate stopCurrent.
                    if (!served) throw timeout;
                    continue;
                }
                client = socket;
                try {
                    served = serveClient(socket, info,
                            entries, token) || served;
                } finally {
                    running = false;
                    try {
                        socket.close();
                    } catch (Exception ignored) {}
                    if (client == socket) client = null;
                }
                if (!stopped && served) {
                    state("connecting");
                    log("Preview system: aguardando "
                            + "reconexao");
                }
            }
        } catch (Exception e) {
            if (stopped) {
                // stopCurrent/novo launch: encerra sem
                // sobrescrever o estado do proximo.
            } else if (running) {
                log("Preview system encerrado");
            } else {
                state("error");
                log("Preview system: "
                        + (e.getMessage() == null
                                ? e.getClass()
                                        .getSimpleName()
                                : e.getMessage()));
            }
        } finally {
            running = false;
            stop();
        }
    }

    /**
     * Uma sessao: handshake token+pacote, payload
     * incremental por hash e heartbeat. Devolve true
     * se chegou a READY (sessao encerrada volta pro
     * accept aguardando reconexao); conexao negada
     * devolve false e o accept continua. Falha antes
     * do READY propaga e encerra com erro, como antes.
     */
    private boolean serveClient(
            Socket socket, SystemPreviewInfo info,
            List<SystemPreviewPayload.Entry> entries,
            String token) throws Exception {
        socket.setSoTimeout(30000);
        DataInputStream in = new DataInputStream(
                new BufferedInputStream(
                        socket.getInputStream()));
        DataOutputStream out = new DataOutputStream(
                new BufferedOutputStream(
                        socket.getOutputStream()));
        String hello = in.readUTF();
        String givenToken = in.readUTF();
        String givenPackage = in.readUTF();
        if (!"HELLO".equals(hello)
                || !token.equals(givenToken)
                || !info.previewPackage
                        .equals(givenPackage)) {
            out.writeUTF("negado");
            out.flush();
            log("Preview system: conexao negada");
            return false;
        }
        out.writeUTF("OK");
        out.writeUTF(info.meta());
        out.writeInt(entries.size());
        Map<String, SystemPreviewPayload.Entry> byName =
                new HashMap<String,
                        SystemPreviewPayload.Entry>();
        for (SystemPreviewPayload.Entry entry :
                entries) {
            byName.put(entry.name, entry);
            out.writeUTF(entry.name);
            out.writeUTF(entry.hash);
            out.writeLong(entry.size);
        }
        out.flush();
        int missing = in.readInt();
        long sentBytes = 0;
        ZipFile zip = new ZipFile(apk);
        try {
            for (int i = 0; i < missing; i++) {
                String name = in.readUTF();
                SystemPreviewPayload.Entry entry =
                        byName.get(name);
                ZipEntry zipEntry = zip.getEntry(name);
                out.writeUTF(name);
                out.writeLong(entry == null
                        ? 0 : entry.size);
                if (entry != null && zipEntry != null) {
                    InputStream entryIn =
                            zip.getInputStream(zipEntry);
                    byte[] buf = new byte[65536];
                    int n;
                    while ((n = entryIn.read(buf)) != -1) {
                        out.write(buf, 0, n);
                        sentBytes += n;
                    }
                    entryIn.close();
                }
            }
        } finally {
            zip.close();
        }
        out.flush();
        String ready = in.readUTF();
        running = "READY".equals(ready);
        state(running ? "running" : "error");
        log("Preview system rodando: " + missing
                + " de " + entries.size()
                + " arquivos enviados ("
                + (sentBytes / 1024) + " KB), resto "
                + "reaproveitado");
        if (!running) {
            throw new java.io.IOException(
                    "sem READY do preview");
        }
        // Heartbeat enquanto a IDE vive.
        socket.setSoTimeout(15000);
        try {
            while (running && !stopped) {
                Thread.sleep(5000);
                out.writeUTF("PING");
                out.flush();
                String pong = in.readUTF();
                if (!"PONG".equals(pong)) break;
            }
        } catch (Exception heartbeatEnded) {
            // Processo reiniciou (dex novo), preview
            // fechou ou stopCurrent fechou o socket:
            // quem decide e o loop de accept.
        }
        return true;
    }
}
