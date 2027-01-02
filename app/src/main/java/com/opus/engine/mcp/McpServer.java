package com.opus.engine.mcp;

import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.BindException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.util.Collections;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Transporte HTTP do MCP (Streamable HTTP): escuta só em
 * 127.0.0.1, rotas exatas /mcp (POST JSON-RPC) e /tools
 * (catálogo). Token Bearer exigido em toda chamada — túnel
 * externo chega como localhost, então nada é liberado por origem.
 *
 * Transporte em bytes: Content-Length é contado em bytes UTF-8
 * (acento não trava a leitura), Transfer-Encoding: chunked é
 * suportado, corpo tem teto real de 4 MB e request-line/headers
 * têm limites próprios. JSON malformado ou batch JSON-RPC vira
 * erro -32700. Erros desta superfície vão em inglês; os avisos
 * que a interface mostra ao usuário seguem em português.
 */
public final class McpServer {

    static final int MAX_BODY_BYTES = 4 * 1024 * 1024;
    private static final int MAX_REQUEST_LINE_BYTES = 8192;
    private static final int MAX_HEADER_LINE_BYTES = 8192;
    private static final int MAX_HEADERS_BYTES = 32768;
    private static final int MAX_HEADERS = 100;
    private static final int SOCKET_TIMEOUT_MS = 60000;
    // Teto total da fase de leitura (linha + headers + corpo):
    // SoTimeout sozinho renova a cada byte, entao um cliente
    // pingando 1 byte por minuto segurava o worker pra sempre.
    private static final long READ_DEADLINE_MS = 180000;
    private final ThreadLocal<Long> readDeadline =
            new ThreadLocal<Long>();
    private static final Charset UTF8 = Charset.forName("UTF-8");

    private final McpManager manager;
    private final Set<Socket> activeSockets = Collections.newSetFromMap(
            new ConcurrentHashMap<Socket, Boolean>());
    private ServerSocket serverSocket;
    private ExecutorService pool;
    private Thread acceptThread;
    volatile long lastAcceptAt;
    private int generation;
    volatile boolean running;
    // Porta real do bind (pode diferir da configurada quando
    // outro servidor local ja tomou a configurada: ver
    // startLocked). 0 = nao esta escutando.
    volatile int boundPort;
    volatile long acceptErrorSince;
    public long startedAt;
    public String lastError = "";

    public McpServer(McpManager manager) {
        this.manager = manager;
    }

    synchronized String start() {
        return startLocked();
    }

    synchronized String stop() {
        return stopLocked();
    }

    /** Restart sob a mesma trava: nunca dois accept loops vivos. */
    public synchronized String restart() {
        stopLocked();
        return startLocked();
    }

    private String startLocked() {
        if (running && isHealthy()) {
            return "Servidor MCP já está rodando em " + manager.address();
        }
        if (running) {
            // Instancia defasada: flag dizia rodando mas o accept
            // morreu ou o socket fechou. Derruba e sobe limpo em
            // vez de responder "ja esta rodando" sem atender.
            manager.history.log("server",
                    "MCP server stale instance detected; restarting");
            stopLocked();
        }
        ServerSocket socket;
        String fallbackNote = "";
        try {
            socket = bindLocal(manager.port());
        } catch (BindException taken) {
            // Outro servidor local (app do preview, console,
            // outro processo) ja esta na porta configurada.
            // Nao derruba o outro nem fica sem MCP: escuta numa
            // porta livre e o tunel/UI usam a porta real
            // (boundPort). Fica nela ate restart, sem brigar
            // pela configurada a cada ciclo do watchdog.
            try {
                socket = bindLocal(0);
                fallbackNote = "Porta " + manager.port()
                        + " ocupada por outro servidor local; MCP em "
                        + socket.getLocalPort() + ".";
                manager.history.log("server",
                        "MCP configured port busy; listening on "
                                + socket.getLocalPort());
            } catch (Throwable t) {
                lastError = "Não consegui abrir a porta " + manager.port()
                        + ": " + t.getMessage();
                manager.notifyChanged();
                return lastError;
            }
        } catch (Throwable t) {
            lastError = "Não consegui abrir a porta " + manager.port()
                    + ": " + t.getMessage();
            manager.notifyChanged();
            return lastError;
        }
        serverSocket = socket;
        boundPort = socket.getLocalPort();
        acceptErrorSince = 0;
        pool = newPool();
        final int gen = ++generation;
        final ServerSocket listenSocket = socket;
        final ExecutorService listenPool = pool;
        running = true;
        startedAt = System.currentTimeMillis();
        lastError = fallbackNote;
        manager.state.put("enabled", true);
        Thread thread = new Thread(new Runnable() {
            @Override public void run() {
                acceptLoop(gen, listenSocket, listenPool);
            }
        }, "opus-mcp-server");
        thread.setDaemon(true);
        acceptThread = thread;
        lastAcceptAt = System.currentTimeMillis();
        thread.start();
        manager.history.log("server",
                "MCP server started at " + manager.address());
        manager.notifyChanged();
        return "Servidor MCP rodando em " + manager.address();
    }

    /** Bind só em 127.0.0.1; porta 0 = livre escolhida pelo sistema. */
    private static ServerSocket bindLocal(int port) throws IOException {
        ServerSocket socket = new ServerSocket();
        try {
            socket.setReuseAddress(true);
            socket.bind(new InetSocketAddress(
                    InetAddress.getByName("127.0.0.1"), port), 50);
            return socket;
        } catch (IOException e) {
            try { socket.close(); } catch (Throwable ignored) {}
            throw e;
        }
    }

    /** Porta real escutando, ou 0 parado. */
    public int boundPort() {
        return running && serverSocket != null
                && !serverSocket.isClosed() ? boundPort : 0;
    }

    private String stopLocked() {
        boolean wasRunning = running;
        running = false;
        generation++; // invalida o accept loop anterior
        manager.state.put("enabled", false);
        try {
            if (serverSocket != null) serverSocket.close();
        } catch (Throwable ignored) {}
        serverSocket = null;
        boundPort = 0;
        acceptErrorSince = 0;
        acceptThread = null;
        for (Socket socket : activeSockets) {
            try { socket.close(); } catch (Throwable ignored) {}
        }
        activeSockets.clear();
        if (pool != null) {
            pool.shutdownNow();
            pool = null;
        }
        manager.clients.clear();
        if (wasRunning) {
            manager.history.log("server", "MCP server stopped");
        }
        manager.notifyChanged();
        return "Servidor MCP encerrado";
    }

    private ExecutorService newPool() {
        final AtomicInteger counter = new AtomicInteger();
        return new ThreadPoolExecutor(4, 16, 60, TimeUnit.SECONDS,
                new LinkedBlockingQueue<Runnable>(64),
                new ThreadFactory() {
                    @Override public Thread newThread(Runnable runnable) {
                        Thread thread = new Thread(runnable,
                                "opus-mcp-worker-"
                                        + counter.incrementAndGet());
                        thread.setDaemon(true);
                        return thread;
                    }
                },
                new ThreadPoolExecutor.AbortPolicy());
    }

    public long uptimeMs() {
        return running ? System.currentTimeMillis() - startedAt : 0;
    }

    /**
     * Saude real, nao a flag: socket aberto e accept loop vivo.
     * A UI e o watchdog leem daqui; flag sozinha ja mostrou
     * "rodando" com ninguem aceitando conexao.
     */
    public boolean isHealthy() {
        if (!running || serverSocket == null
                || serverSocket.isClosed()) {
            return false;
        }
        Thread thread = acceptThread;
        if (thread == null) return false;
        // Accept falhando sem parar (ex.: sem file descriptors
        // com preview/console abertos) e thread viva mas
        // ninguem atendendo: nao e saudavel, watchdog reinicia.
        long errorSince = acceptErrorSince;
        if (errorSince != 0
                && System.currentTimeMillis() - errorSince > 30000) {
            return false;
        }
        // Janela curta entre running=true e a thread nascer.
        return thread.isAlive()
                || System.currentTimeMillis() - startedAt < 2000;
    }

    private void acceptLoop(int gen, ServerSocket listenSocket,
                            ExecutorService listenPool) {
        long backoffMs = 100;
        boolean errorLogged = false;
        while (running && gen == generation) {
            final Socket socket;
            try {
                socket = listenSocket.accept();
                lastAcceptAt = System.currentTimeMillis();
                acceptErrorSince = 0;
                backoffMs = 100;
                errorLogged = false;
            } catch (Throwable t) {
                if (!running || gen != generation
                        || listenSocket.isClosed()) {
                    return;
                }
                lastError = String.valueOf(t.getMessage());
                if (acceptErrorSince == 0) {
                    acceptErrorSince = System.currentTimeMillis();
                }
                if (!errorLogged) {
                    errorLogged = true;
                    manager.history.log("server",
                            "MCP server accept error: " + lastError);
                }
                try {
                    Thread.sleep(backoffMs);
                } catch (InterruptedException interrupted) {
                    // Interrupcao espuria nao mata o accept: so
                    // sai se foi stop/restart de verdade.
                    if (!running || gen != generation) return;
                }
                backoffMs = Math.min(backoffMs * 2, 5000);
                continue;
            }
            activeSockets.add(socket);
            try {
                listenPool.execute(new Runnable() {
                    @Override public void run() { handle(socket); }
                });
            } catch (RejectedExecutionException full) {
                // Pool e fila cheios: 503 honesto em vez de pendurar.
                try {
                    respond(socket, 503,
                            errorJson("MCP server busy; retry shortly."),
                            null);
                } catch (Throwable ignored) {}
                activeSockets.remove(socket);
                try { socket.close(); } catch (Throwable ignored) {}
            }
        }
        if (gen == generation && running) {
            // Saiu sem stop: nao finge que esta rodando.
            running = false;
            lastError = "accept loop encerrado";
            manager.history.log("server",
                    "MCP server accept loop ended unexpectedly");
            manager.notifyChanged();
        }
    }

    private void handle(Socket socket) {
        readDeadline.set(System.currentTimeMillis()
                + READ_DEADLINE_MS);
        try {
            socket.setSoTimeout(SOCKET_TIMEOUT_MS);
            socket.setKeepAlive(true);
            InputStream in = new BufferedInputStream(
                    socket.getInputStream(), 16384);

            String requestLine = readLine(in, MAX_REQUEST_LINE_BYTES);
            if (requestLine == null) return;
            String[] parts = requestLine.split(" ");
            if (parts.length != 3 || !parts[2].startsWith("HTTP/")) {
                respond(socket, 400, errorJson("Malformed request line."),
                        null);
                return;
            }
            String method = parts[0].toUpperCase(Locale.US);
            String target = parts[1];
            String path = target;
            int query = path.indexOf('?');
            if (query >= 0) path = path.substring(0, query);

            Map<String, String> headers = readHeaders(in);
            if (headers == null) {
                respond(socket, 400,
                        errorJson("Malformed or oversized headers."), null);
                return;
            }

            // Prévia para crawlers (WhatsApp, Telegram...) e GET de navegador: sem token.
            if ("GET".equals(method) && "/icon.png".equals(path)) {
                serveIcon(socket);
                return;
            }
            if ("GET".equals(method) && isPreview(path, headers)) {
                servePreview(socket, headers);
                return;
            }

            // Token no caminho (/mcp/<token>): conector sem cabeçalho.
            if (path.startsWith("/mcp/") && !headers.containsKey("authorization")) {
                headers.put("authorization", "Bearer " + path.substring(5));
                path = "/mcp";
            }
            boolean isTools = "/tools".equals(path);
            boolean isMcp = "/mcp".equals(path);
            if (!isTools && !isMcp) {
                respond(socket, 404, errorJson("Route not found: " + path),
                        null);
                return;
            }
            if (isTools && !"GET".equals(method)) {
                respond(socket, 405,
                        errorJson("Use GET on /tools."), extra("Allow", "GET"));
                return;
            }
            if (isMcp && !"POST".equals(method)) {
                respond(socket, 405, errorJson(
                        "Use POST JSON-RPC on /mcp (Streamable HTTP)."),
                        extra("Allow", "POST"));
                return;
            }

            JSONObject token = manager.auth.authenticate(
                    headers.get("authorization"));
            if (token == null) {
                respond(socket, 401, errorJson(
                        "Missing, invalid or disabled MCP token. "
                                + "Create one in Settings > MCP and send "
                                + "it as Authorization: Bearer <token>."),
                        extra("WWW-Authenticate", "Bearer"));
                return;
            }

            if (isTools) {
                respond(socket, 200,
                        McpToolRegistry.catalog(manager, token).toString(),
                        null);
                return;
            }

            if ("100-continue".equalsIgnoreCase(
                    trimOrEmpty(headers.get("expect")))) {
                OutputStream out = socket.getOutputStream();
                out.write("HTTP/1.1 100 Continue\r\n\r\n"
                        .getBytes(UTF8));
                out.flush();
            }

            BodyResult body = readBody(in, headers);
            if (body.errorStatus != 0) {
                respond(socket, body.errorStatus,
                        errorJson(body.errorMessage), null);
                return;
            }

            String text;
            try {
                text = decodeUtf8Strict(body.bytes);
            } catch (CharacterCodingException badUtf8) {
                respond(socket, 400, parseErrorJson(
                        "Parse error: body is not valid UTF-8"), null);
                return;
            }
            String trimmed = text.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("[")) {
                respond(socket, 400, parseErrorJson(trimmed.startsWith("[")
                        ? "Parse error: JSON-RPC batch requests are not "
                                + "supported; send one request per POST"
                        : "Parse error: empty body"), null);
                return;
            }
            JSONObject request;
            try {
                request = new JSONObject(text);
            } catch (Throwable parseFailure) {
                respond(socket, 400, parseErrorJson(
                        "Parse error: invalid JSON"), null);
                return;
            }

            String sessionId = trimOrEmpty(headers.get("mcp-session-id"));
            JSONObject response = manager.protocol.handle(
                    request, token, sessionId);
            if (response == null) {
                // Notificação: 202 sem corpo.
                respond(socket, 202, "", null);
                return;
            }
            Map<String, String> extra = null;
            JSONObject result = response.optJSONObject("result");
            String newSession = result == null
                    ? "" : result.optString("sessionId", "");
            if (!newSession.isEmpty()) {
                extra = extra("Mcp-Session-Id", newSession);
            } else if (!sessionId.isEmpty()) {
                extra = extra("Mcp-Session-Id", sessionId);
            }
            respond(socket, 200, response.toString(), extra);
        } catch (LineTooLongException tooLong) {
            try {
                respond(socket, 400,
                        errorJson("Request line or header too large."), null);
            } catch (Throwable ignored) {}
        } catch (IOException disconnected) {
            // Cliente sumiu no meio: nada a responder nem registrar.
        } catch (Throwable t) {
            lastError = McpHistory.truncate(
                    McpHistory.redactText(String.valueOf(t.getMessage())),
                    300);
            try {
                respond(socket, 500, McpProtocol.rpcError(null, -32603,
                        "Internal MCP error").toString(), null);
            } catch (Throwable ignored) {}
        } finally {
            readDeadline.remove();
            activeSockets.remove(socket);
            try { socket.close(); } catch (Throwable ignored) {}
        }
    }

    private void checkReadDeadline() throws IOException {
        Long deadline = readDeadline.get();
        if (deadline != null
                && System.currentTimeMillis() > deadline) {
            throw new java.net.SocketTimeoutException(
                    "request read deadline exceeded");
        }
    }

    // ---------- leitura HTTP em bytes ----------

    private static final class LineTooLongException extends IOException {
    }

    private static final class BodyResult {
        byte[] bytes = new byte[0];
        int errorStatus;
        String errorMessage = "";
    }

    private BodyResult readBody(InputStream in,
                                Map<String, String> headers)
            throws IOException {
        BodyResult result = new BodyResult();
        String transferEncoding = trimOrEmpty(
                headers.get("transfer-encoding")).toLowerCase(Locale.US);
        String contentLength = headers.get("content-length");
        if (!transferEncoding.isEmpty()) {
            if (contentLength != null) {
                result.errorStatus = 400;
                result.errorMessage = "Send either Content-Length or "
                        + "Transfer-Encoding, not both.";
                return result;
            }
            if (!"chunked".equals(transferEncoding)) {
                result.errorStatus = 501;
                result.errorMessage = "Unsupported Transfer-Encoding: "
                        + transferEncoding;
                return result;
            }
            return readChunked(in, result);
        }
        if (contentLength == null) {
            result.errorStatus = 411;
            result.errorMessage = "Content-Length or chunked "
                    + "Transfer-Encoding is required.";
            return result;
        }
        long length;
        try {
            length = Long.parseLong(contentLength.trim());
        } catch (NumberFormatException bad) {
            result.errorStatus = 400;
            result.errorMessage = "Invalid Content-Length.";
            return result;
        }
        if (length < 0) {
            result.errorStatus = 400;
            result.errorMessage = "Invalid Content-Length.";
            return result;
        }
        if (length > MAX_BODY_BYTES) {
            result.errorStatus = 413;
            result.errorMessage = "Request body too large: limit is "
                    + MAX_BODY_BYTES + " bytes.";
            return result;
        }
        result.bytes = readExactly(in, (int) length);
        if (result.bytes == null) {
            result.errorStatus = 400;
            result.errorMessage = "Request body ended early.";
        }
        return result;
    }

    private BodyResult readChunked(InputStream in, BodyResult result)
            throws IOException {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        while (true) {
            String sizeLine = readLine(in, 128);
            if (sizeLine == null) {
                result.errorStatus = 400;
                result.errorMessage = "Chunked body ended early.";
                return result;
            }
            String sizeText = sizeLine.trim();
            int extension = sizeText.indexOf(';');
            if (extension >= 0) {
                sizeText = sizeText.substring(0, extension).trim();
            }
            long size;
            try {
                size = Long.parseLong(sizeText, 16);
            } catch (NumberFormatException bad) {
                result.errorStatus = 400;
                result.errorMessage = "Invalid chunk size.";
                return result;
            }
            if (size < 0 || body.size() + size > MAX_BODY_BYTES) {
                result.errorStatus = 413;
                result.errorMessage = "Request body too large: limit is "
                        + MAX_BODY_BYTES + " bytes.";
                return result;
            }
            if (size == 0) {
                // Trailers até a linha vazia, com limite.
                int trailerBytes = 0;
                String trailer;
                while ((trailer = readLine(in, MAX_HEADER_LINE_BYTES))
                        != null && !trailer.isEmpty()) {
                    trailerBytes += trailer.length() + 2;
                    if (trailerBytes > MAX_HEADERS_BYTES) {
                        result.errorStatus = 400;
                        result.errorMessage = "Oversized chunk trailers.";
                        return result;
                    }
                }
                break;
            }
            byte[] chunk = readExactly(in, (int) size);
            if (chunk == null) {
                result.errorStatus = 400;
                result.errorMessage = "Chunked body ended early.";
                return result;
            }
            body.write(chunk, 0, chunk.length);
            String crlf = readLine(in, 128);
            if (crlf == null || !crlf.isEmpty()) {
                result.errorStatus = 400;
                result.errorMessage = "Malformed chunk terminator.";
                return result;
            }
        }
        result.bytes = body.toByteArray();
        return result;
    }

    /** Lê exatamente n bytes; null se o fluxo acabar antes. */
    private byte[] readExactly(InputStream in, int length)
            throws IOException {
        byte[] bytes = new byte[length];
        int offset = 0;
        while (offset < length) {
            checkReadDeadline();
            int read = in.read(bytes, offset, length - offset);
            if (read < 0) return null;
            offset += read;
        }
        return bytes;
    }

    /**
     * Uma linha terminada em CRLF ou LF, com teto de bytes.
     * Devolve null em EOF antes de qualquer byte ou se passar
     * do teto (quem chama trata como requisição malformada).
     */
    private String readLine(InputStream in, int maxBytes)
            throws IOException {
        ByteArrayOutputStream line = new ByteArrayOutputStream();
        boolean any = false;
        int current;
        int sinceCheck = 0;
        while ((current = in.read()) >= 0) {
            if (++sinceCheck >= 1024) {
                sinceCheck = 0;
                checkReadDeadline();
            }
            any = true;
            if (current == '\n') break;
            if (line.size() >= maxBytes) throw new LineTooLongException();
            line.write(current);
        }
        if (!any) return null;
        byte[] bytes = line.toByteArray();
        int length = bytes.length;
        if (length > 0 && bytes[length - 1] == '\r') length--;
        return new String(bytes, 0, length, UTF8);
    }

    /** Headers com limites; null = malformado/grande demais. */
    private Map<String, String> readHeaders(InputStream in)
            throws IOException {
        Map<String, String> headers = new HashMap<String, String>();
        int totalBytes = 0;
        for (int count = 0; count <= MAX_HEADERS; count++) {
            String line;
            try {
                line = readLine(in, MAX_HEADER_LINE_BYTES);
            } catch (LineTooLongException tooLong) {
                return null;
            }
            if (line == null) return null;
            if (line.isEmpty()) return headers;
            totalBytes += line.length() + 2;
            if (totalBytes > MAX_HEADERS_BYTES) return null;
            int colon = line.indexOf(':');
            if (colon <= 0) return null;
            String name = line.substring(0, colon).trim()
                    .toLowerCase(Locale.US);
            String value = line.substring(colon + 1).trim();
            String previous = headers.get(name);
            if (previous != null && "content-length".equals(name)
                    && !previous.equals(value)) {
                return null; // CL duplicado divergente
            }
            if (previous == null) headers.put(name, value);
        }
        return null; // headers demais
    }

    private String decodeUtf8Strict(byte[] bytes)
            throws CharacterCodingException {
        CharsetDecoder decoder = UTF8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
        return decoder.decode(ByteBuffer.wrap(bytes)).toString();
    }

    // ---------- resposta ----------

    /** GET de crawler ou de navegador em / ou /mcp: devolve a página de prévia. */
    private boolean isPreview(String path, Map<String, String> headers) {
        if (!"/".equals(path) && !path.startsWith("/mcp")) return false;
        String accept = headers.get("accept");
        if (accept != null && accept.contains("text/html")) return true;
        String agent = headers.get("user-agent");
        if (agent == null) return false;
        String lower = agent.toLowerCase(Locale.US);
        return lower.contains("whatsapp") || lower.contains("facebookexternalhit")
                || lower.contains("telegrambot") || lower.contains("slackbot")
                || lower.contains("discordbot") || lower.contains("twitterbot")
                || lower.contains("linkedinbot");
    }

    /** Página HTML com metadados Open Graph. Não contém token nem dados de projeto. */
    private void servePreview(Socket socket, Map<String, String> headers) throws Exception {
        String version = manager.ideVersion();
        String host = headers.get("x-forwarded-host");
        if (host == null) host = headers.get("host");
        StringBuilder html = new StringBuilder();
        html.append("<!doctype html><html><head><meta charset=\"utf-8\">")
                .append("<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">")
                .append("<title>Opus IDE</title>")
                .append("<meta property=\"og:type\" content=\"website\">")
                .append("<meta property=\"og:site_name\" content=\"Opus IDE\">")
                .append("<meta property=\"og:title\" content=\"Opus IDE\">")
                .append("<meta property=\"og:description\" content=\"Servidor MCP \u00b7 vers\u00e3o ")
                .append(escapeHtml(version)).append("\">");
        if (host != null && !host.isEmpty() && manager.ideIconPng() != null) {
            html.append("<meta property=\"og:image\" content=\"https://")
                    .append(escapeHtml(host)).append("/icon.png\">")
                    .append("<meta property=\"og:image:type\" content=\"image/png\">")
                    .append("<meta property=\"og:image:width\" content=\"192\">")
                    .append("<meta property=\"og:image:height\" content=\"192\">")
                    .append("<meta name=\"twitter:card\" content=\"summary\">");
        }
        html.append("</head><body style=\"font-family:sans-serif;background:#111;color:#eee;padding:24px\">")
                .append("<h1>Opus IDE</h1><p>Servidor MCP \u00b7 vers\u00e3o ")
                .append(escapeHtml(version)).append("</p>")
                .append("<p>Use esta URL como conector MCP (requisi\u00e7\u00e3o POST com token).</p>")
                .append("</body></html>");
        respondRaw(socket, 200, "text/html; charset=utf-8",
                html.toString().getBytes(UTF8), null);
    }

    private void serveIcon(Socket socket) throws Exception {
        byte[] png = manager.ideIconPng();
        if (png == null) {
            respond(socket, 404, errorJson("Icon unavailable."), null);
            return;
        }
        respondRaw(socket, 200, "image/png", png, null);
    }

    private static String escapeHtml(String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;")
                .replace(">", "&gt;").replace("\"", "&quot;");
    }

    private void respondRaw(Socket socket, int status, String contentType,
                            byte[] bytes, Map<String, String> extraHeaders)
            throws Exception {
        StringBuilder headers = new StringBuilder();
        headers.append("HTTP/1.1 ").append(status).append(' ')
                .append(reasonPhrase(status)).append("\r\n");
        headers.append("Content-Type: ").append(contentType).append("\r\n");
        headers.append("Content-Length: ").append(bytes.length).append("\r\n");
        headers.append("Cache-Control: public, max-age=300\r\n");
        headers.append("Connection: close\r\n\r\n");
        OutputStream out = socket.getOutputStream();
        out.write(headers.toString().getBytes(UTF8));
        out.write(bytes);
        out.flush();
    }

    private void respond(Socket socket, int status, String json,
                         Map<String, String> extraHeaders)
            throws Exception {
        byte[] bytes = json.getBytes(UTF8);
        StringBuilder headers = new StringBuilder();
        headers.append("HTTP/1.1 ").append(status).append(' ')
                .append(reasonPhrase(status)).append("\r\n");
        headers.append("Content-Type: application/json; charset=utf-8\r\n");
        headers.append("Content-Length: ").append(bytes.length)
                .append("\r\n");
        if (extraHeaders != null) {
            for (Map.Entry<String, String> entry
                    : extraHeaders.entrySet()) {
                headers.append(entry.getKey()).append(": ")
                        .append(entry.getValue()).append("\r\n");
            }
        }
        headers.append("Connection: close\r\n\r\n");
        OutputStream out = socket.getOutputStream();
        out.write(headers.toString().getBytes(UTF8));
        out.write(bytes);
        out.flush();
    }

    private static String reasonPhrase(int status) {
        switch (status) {
            case 200: return "OK";
            case 202: return "Accepted";
            case 400: return "Bad Request";
            case 401: return "Unauthorized";
            case 404: return "Not Found";
            case 405: return "Method Not Allowed";
            case 411: return "Length Required";
            case 413: return "Payload Too Large";
            case 500: return "Internal Server Error";
            case 501: return "Not Implemented";
            case 503: return "Service Unavailable";
            default: return "Status";
        }
    }

    private static Map<String, String> extra(String name, String value) {
        Map<String, String> map = new HashMap<String, String>();
        map.put(name, value);
        return map;
    }

    private static String trimOrEmpty(String value) {
        return value == null ? "" : value.trim();
    }

    private String errorJson(String message) {
        try {
            return new JSONObject().put("error", message).toString();
        } catch (Throwable t) {
            return "{\"error\":\"error\"}";
        }
    }

    private String parseErrorJson(String message) {
        return McpProtocol.rpcError(null, -32700, message).toString();
    }
}
