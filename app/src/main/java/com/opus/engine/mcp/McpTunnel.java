package com.opus.engine.mcp;

import com.jcraft.jsch.ChannelShell;
import com.jcraft.jsch.JSch;
import com.jcraft.jsch.KeyPair;
import com.jcraft.jsch.Session;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Acesso público pelo srv.us: túnel SSH reverso feito com JSch,
 * equivalente a `ssh -R 1:127.0.0.1:PORTA srv.us`. O srv.us devolve
 * uma URL https://<id>.srv.us que aponta para o MCP local.
 *
 * Não exige conta. A chave SSH fica no diretório do MCP e a URL
 * deriva dela, então continua a mesma enquanto a chave existir.
 * Enquanto estiver ligado, reconecta sozinho com espera crescente.
 */
public final class McpTunnel implements McpPublicTunnel {

    public static final String HOST = "srv.us";
    public static final String STOPPED = "stopped";
    public static final String CONNECTING = "connecting";
    public static final String CONNECTED = "connected";
    public static final String RECONNECTING = "reconnecting";

    private static final Pattern URL_PATTERN =
            Pattern.compile("https://[a-z0-9]+\\.srv\\.us", Pattern.CASE_INSENSITIVE);
    private static final int SSH_PORT = 22;
    private static final int CONNECT_TIMEOUT_MS = 20000;
    private static final int KEEPALIVE_MS = 30000;
    private static final long FIRST_BACKOFF_MS = 3000;
    private static final long MAX_BACKOFF_MS = 60000;

    private final McpManager manager;
    private final Object lock = new Object();
    private int generation;
    private int localPort;
    private Thread thread;
    private volatile Session session;
    private volatile String status = STOPPED;
    private volatile String url = "";
    private volatile String lastError = "";
    private volatile long statusSince = System.currentTimeMillis();

    McpTunnel(McpManager manager) {
        this.manager = manager;
    }

    public String status() { return status; }

    /** URL https://<id>.srv.us atribuída pelo srv.us, ou vazia. */
    public String url() { return url; }

    /** Último erro de conexão (vazio quando está tudo certo). */
    public String lastError() { return lastError; }

    /** Abre o túnel para a porta local dada. Não faz nada se já está ativo. */
    @Override
    public boolean healthy() {
        Thread current = thread;
        if (current == null || !current.isAlive()) return false;
        if (CONNECTING.equals(status)) {
            // Preso esperando a URL com o canal aberto: depois
            // de 60s e instancia defasada, nao "conectando".
            return System.currentTimeMillis() - statusSince < 60000;
        }
        if (!CONNECTED.equals(status)) return true; // laco tentando
        Session currentSession = session;
        return currentSession != null && currentSession.isConnected();
    }

    public void start(int port) {
        synchronized (lock) {
            if (localPort == port && healthy()) return;
            stopLocked();
            localPort = port;
            final int gen = generation;
            url = "";
            lastError = "";
            status = CONNECTING;
            statusSince = System.currentTimeMillis();
            thread = new Thread(new Runnable() {
                @Override public void run() { loop(gen); }
            }, "opus-mcp-tunnel");
            thread.setDaemon(true);
            thread.start();
        }
        manager.notifyChanged();
    }

    /** Derruba o túnel agora. Não mexe na preferência salva. */
    public void stopNow() {
        synchronized (lock) {
            stopLocked();
        }
        url = "";
        lastError = "";
        status = STOPPED;
        manager.notifyChanged();
    }

    /** Chamar com o lock preso. Invalida o laço atual e fecha a sessão. */
    private void stopLocked() {
        generation++;
        Session current = session;
        session = null;
        if (current != null) {
            try { current.disconnect(); } catch (Throwable ignored) {}
        }
        if (thread != null) {
            thread.interrupt();
            thread = null;
        }
    }

    private boolean isCurrent(int gen) {
        synchronized (lock) {
            return gen == generation;
        }
    }

    private void setState(String newStatus, String newUrl, String error) {
        if (!newStatus.equals(status)) {
            statusSince = System.currentTimeMillis();
        }
        status = newStatus;
        url = newUrl;
        lastError = error;
        manager.notifyChanged();
    }

    private void loop(int gen) {
        long backoff = FIRST_BACKOFF_MS;
        while (isCurrent(gen)) {
            boolean reached = false;
            String error;
            try {
                reached = connectOnce(gen);
                error = "conexão encerrada pelo srv.us";
            } catch (Throwable t) {
                error = describe(t);
            }
            closeSession();
            if (!isCurrent(gen)) return;
            if (reached) backoff = FIRST_BACKOFF_MS;
            setState(RECONNECTING, url, error);
            sleepQuietly(backoff);
            backoff = Math.min(backoff * 2, MAX_BACKOFF_MS);
        }
    }

    /**
     * Uma conexão completa: login, encaminhamento remoto e leitura
     * do canal até a URL aparecer e depois até o canal cair.
     * Devolve true se a URL chegou a ser anunciada.
     */
    private boolean connectOnce(int gen) throws Exception {
        JSch jsch = new JSch();
        ensureKey(jsch);
        Session s = jsch.getSession("opus", HOST, SSH_PORT);
        // Servidor público sem chave conhecida no aparelho: aceita a chave.
        s.setConfig("StrictHostKeyChecking", "no");
        s.setServerAliveInterval(KEEPALIVE_MS);
        s.setServerAliveCountMax(2);
        s.connect(CONNECT_TIMEOUT_MS);
        session = s;
        if (!isCurrent(gen)) return false;

        // Canal shell ANTES do encaminhamento: o srv.us só mantém o -R
        // quando o shell já está aberto (testado: sem isso dá 502).
        ChannelShell channel = (ChannelShell) s.openChannel("shell");
        channel.setPty(false);
        InputStream in = channel.getInputStream();
        channel.connect(CONNECT_TIMEOUT_MS);
        // Mesmo que `-R 1:localhost:PORTA` (bind explícito, como o ssh).
        s.setPortForwardingR("localhost", 1, "127.0.0.1", localPort);

        BufferedReader reader = new BufferedReader(
                new InputStreamReader(in, "UTF-8"));
        boolean announced = false;
        String line;
        while ((line = reader.readLine()) != null) {
            if (announced) continue;
            Matcher m = URL_PATTERN.matcher(line);
            if (m.find()) {
                announced = true;
                if (isCurrent(gen)) setState(CONNECTED, m.group(), "");
            }
        }
        return announced;
    }

    /** Chave RSA própria do MCP, criada na primeira vez e reutilizada. */
    private void ensureKey(JSch jsch) throws Exception {
        File dir = manager.state.dir();
        dir.mkdirs();
        File prv = new File(dir, "srvus_key");
        File pub = new File(dir, "srvus_key.pub");
        if (!prv.isFile() || !pub.isFile()) {
            KeyPair pair = KeyPair.genKeyPair(jsch, KeyPair.RSA, 2048);
            OutputStream out = new FileOutputStream(prv);
            try {
                pair.writePrivateKey(out);
            } finally {
                out.close();
            }
            out = new FileOutputStream(pub);
            try {
                pair.writePublicKey(out, "opus-ide");
            } finally {
                out.close();
            }
            pair.dispose();
        }
        jsch.addIdentity(prv.getAbsolutePath());
    }

    private void closeSession() {
        Session current = session;
        session = null;
        if (current != null) {
            try { current.disconnect(); } catch (Throwable ignored) {}
        }
    }

    private static String describe(Throwable t) {
        String message = t.getMessage();
        return message == null || message.trim().isEmpty()
                ? t.getClass().getSimpleName() : message;
    }

    private static void sleepQuietly(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }
}
