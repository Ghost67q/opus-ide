package com.opus.ide.plugins;

import com.opus.engine.Files;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.URL;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

/**
 * net.fetch do host: HTTP(S) real com teto de
 * tamanho/timeout e bloqueio de endereco
 * local/privado (plugin nao alcanca o MCP da IDE).
 */
final class PluginHostNet {

    private static final int MAX_FETCH_BYTES = 2 * 1024 * 1024;

    JSONObject netFetch(JSONObject p)
            throws Exception {
        String urlText = p.optString("url", "").trim();
        if (urlText.isEmpty()) {
            throw new Exception("url ausente");
        }
        URL url = new URL(urlText);
        String protocol = url.getProtocol()
                .toLowerCase(Locale.US);
        if (!protocol.equals("http")
                && !protocol.equals("https")) {
            throw new Exception(
                    "so http/https: " + protocol);
        }
        requirePublicHost(url.getHost());
        String method = p.optString("method", "GET")
                .trim().toUpperCase(Locale.US);
        if (!method.equals("GET") && !method.equals("POST")
                && !method.equals("PUT")
                && !method.equals("DELETE")
                && !method.equals("HEAD")) {
            throw new Exception(
                    "method nao suportado: " + method);
        }
        int timeoutMs = p.optInt("timeoutMs", 10000);
        if (timeoutMs < 1000) timeoutMs = 1000;
        if (timeoutMs > 30000) timeoutMs = 30000;

        HttpURLConnection connection =
                (HttpURLConnection) url.openConnection();
        try {
            connection.setConnectTimeout(timeoutMs);
            connection.setReadTimeout(timeoutMs);
            connection.setRequestMethod(method);
            connection.setInstanceFollowRedirects(
                    method.equals("GET")
                            || method.equals("HEAD"));
            JSONObject headers = p.optJSONObject("headers");
            if (headers != null) {
                Iterator<String> keys = headers.keys();
                while (keys.hasNext()) {
                    String key = keys.next();
                    connection.setRequestProperty(key,
                            headers.optString(key, ""));
                }
            }
            String body = p.optString("body", null);
            if (body != null && !method.equals("GET")
                    && !method.equals("HEAD")) {
                byte[] bytes = body.getBytes(Files.UTF8);
                if (bytes.length > MAX_FETCH_BYTES) {
                    throw new Exception("body acima do teto"
                            + " de " + MAX_FETCH_BYTES
                            + " bytes");
                }
                connection.setDoOutput(true);
                java.io.OutputStream stream =
                        connection.getOutputStream();
                try {
                    stream.write(bytes);
                } finally {
                    stream.close();
                }
            }
            int status = connection.getResponseCode();
            InputStream in = status >= 400
                    ? connection.getErrorStream()
                    : connection.getInputStream();
            byte[] response = readCapped(in);
            boolean truncated =
                    response.length > MAX_FETCH_BYTES;
            int length = truncated
                    ? MAX_FETCH_BYTES : response.length;
            JSONObject out = new JSONObject();
            out.put("status", status);
            JSONObject responseHeaders = new JSONObject();
            for (String key : connection.getHeaderFields()
                    .keySet()) {
                if (key == null) continue;
                List<String> values = connection
                        .getHeaderFields().get(key);
                if (values != null && !values.isEmpty()) {
                    responseHeaders.put(key, values.get(0));
                }
            }
            out.put("headers", responseHeaders);
            out.put("body", new String(response, 0, length,
                    Files.UTF8));
            out.put("truncated", truncated);
            return out;
        } finally {
            connection.disconnect();
        }
    }

    /**
     * Internet de verdade, nao a rede local: loopback,
     * privado e link-local barrados (o MCP da IDE mora
     * em localhost — plugin nao alcanca ele por aqui).
     * Residual: DNS pode trocar entre resolver e conectar
     * (rebinding); o teto/timeout continua valendo.
     */
    private void requirePublicHost(String host)
            throws Exception {
        if (host == null || host.isEmpty()) {
            throw new Exception("url sem host");
        }
        InetAddress[] addresses =
                InetAddress.getAllByName(host);
        for (InetAddress address : addresses) {
            if (address.isLoopbackAddress()
                    || address.isSiteLocalAddress()
                    || address.isLinkLocalAddress()
                    || address.isAnyLocalAddress()) {
                throw new Exception("host local/privado"
                        + " nao permitido: " + host);
            }
        }
    }

    private byte[] readCapped(InputStream in)
            throws Exception {
        if (in == null) return new byte[0];
        try {
            ByteArrayOutputStream buffer =
                    new ByteArrayOutputStream();
            byte[] chunk = new byte[8192];
            int read;
            while ((read = in.read(chunk)) >= 0) {
                buffer.write(chunk, 0, read);
                if (buffer.size() > MAX_FETCH_BYTES) break;
            }
            return buffer.toByteArray();
        } finally {
            in.close();
        }
    }
}
