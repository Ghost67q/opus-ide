package com.opus.engine.mcp;

import org.json.JSONArray;
import org.json.JSONObject;

import java.nio.charset.Charset;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Autenticação MCP: um token Bearer por cliente. Só o hash
 * SHA-256 é guardado; a interface mostra a versão mascarada e o
 * token completo aparece uma única vez, na criação/renovação.
 *
 * O Bearer é exigido sempre (inclusive via túnel, que chega como
 * localhost): sem o esquema "Bearer " não autentica. A comparação
 * do hash é constant-time e percorre todos os tokens.
 * {@code lastUsedAt} atualiza em memória a cada chamada, mas só
 * grava em disco no máximo uma vez por minuto por token.
 */
public final class McpAuth {

    private static final long LAST_USED_SAVE_MS = 60 * 1000L;
    private static final Charset UTF8 = Charset.forName("UTF-8");

    private final McpState state;
    private final Map<String, Long> lastUsedSavedAt =
            new HashMap<String, Long>();

    public McpAuth(McpState state) {
        this.state = state;
    }

    JSONObject createToken(String name, JSONObject categoryLevels) {
        synchronized (state) {
            String raw = randomToken();
            JSONObject token = new JSONObject();
            try {
                token.put("id", UUID.randomUUID().toString());
                token.put("name", name == null || name.trim().isEmpty()
                        ? "Cliente MCP" : name.trim());
                token.put("hash", sha256(raw));
                token.put("masked", mask(raw));
                token.put("createdAt", System.currentTimeMillis());
                token.put("lastUsedAt", 0);
                token.put("enabled", true);
                token.put("permissions", sanitizeLevels(categoryLevels));
                tokensArrayLocked().put(token);
                state.save();
                JSONObject out = new JSONObject(token.toString());
                out.remove("hash");
                out.put("token", raw);
                return out;
            } catch (Throwable t) {
                return new JSONObject();
            }
        }
    }

    /** Só níveis válidos entram; inválido vira confirm (fail-closed). */
    private JSONObject sanitizeLevels(JSONObject categoryLevels) {
        JSONObject out = new JSONObject();
        if (categoryLevels == null) return out;
        java.util.Iterator<String> keys = categoryLevels.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            Object value = categoryLevels.opt(key);
            if (value instanceof String
                    && !((String) value).trim().isEmpty()) {
                try {
                    out.put(key, McpPermissions.normalize(
                            (String) value, McpManager.CONFIRM));
                } catch (Throwable ignored) {}
            }
        }
        return out;
    }

    String renewToken(String tokenId) {
        synchronized (state) {
            JSONObject token = tokenByIdLocked(tokenId);
            if (token == null) return null;
            String raw = randomToken();
            try {
                token.put("hash", sha256(raw));
                token.put("masked", mask(raw));
                token.put("enabled", true);
                state.save();
                return raw;
            } catch (Throwable t) {
                return null;
            }
        }
    }

    void revokeToken(String tokenId) {
        synchronized (state) {
            JSONArray tokens = tokensArrayLocked();
            for (int i = 0; i < tokens.length(); i++) {
                JSONObject token = tokens.optJSONObject(i);
                if (token != null
                        && tokenId != null
                        && tokenId.equals(token.optString("id"))) {
                    tokens.remove(i);
                    break;
                }
            }
            lastUsedSavedAt.remove(tokenId);
            state.save();
        }
    }

    void setTokenEnabled(String tokenId, boolean enabled) {
        synchronized (state) {
            JSONObject token = tokenByIdLocked(tokenId);
            if (token == null) return;
            try { token.put("enabled", enabled); } catch (Throwable ignored) {}
            state.save();
        }
    }

    public List<JSONObject> tokens() {
        synchronized (state) {
            List<JSONObject> out = new ArrayList<JSONObject>();
            JSONArray tokens = tokensArrayLocked();
            for (int i = 0; i < tokens.length(); i++) {
                try {
                    JSONObject item = tokens.optJSONObject(i);
                    if (item == null) continue;
                    JSONObject copy = new JSONObject(item.toString());
                    copy.remove("hash");
                    out.add(copy);
                } catch (Throwable ignored) {}
            }
            return out;
        }
    }

    /** Token vivo do estado (uso interno); null se não existe. */
    public JSONObject tokenById(String tokenId) {
        synchronized (state) {
            return tokenByIdLocked(tokenId);
        }
    }

    private JSONObject tokenByIdLocked(String tokenId) {
        if (tokenId == null) return null;
        JSONArray tokens = tokensArrayLocked();
        for (int i = 0; i < tokens.length(); i++) {
            JSONObject token = tokens.optJSONObject(i);
            if (token != null && tokenId.equals(token.optString("id"))) {
                return token;
            }
        }
        return null;
    }

    /** Snapshot sem hash, só se o token existe e está ativo. */
    public JSONObject activeTokenById(String tokenId) {
        synchronized (state) {
            JSONObject token = tokenByIdLocked(tokenId);
            if (token == null || !token.optBoolean("enabled", true)) {
                return null;
            }
            return snapshot(token);
        }
    }

    public boolean isActive(String tokenId) {
        return activeTokenById(tokenId) != null;
    }

    /**
     * Autentica o header Authorization. Exige "Bearer <token>".
     * Devolve snapshot do token (sem hash) ou null.
     */
    JSONObject authenticate(String authorization) {
        if (authorization == null) return null;
        String value = authorization.trim();
        if (value.length() < 8
                || !value.substring(0, 7).toLowerCase(Locale.US)
                        .equals("bearer ")) {
            return null;
        }
        String raw = value.substring(7).trim();
        if (raw.isEmpty()) return null;
        byte[] hash = sha256(raw).getBytes(UTF8);
        synchronized (state) {
            JSONArray tokens = tokensArrayLocked();
            JSONObject matched = null;
            for (int i = 0; i < tokens.length(); i++) {
                JSONObject token = tokens.optJSONObject(i);
                if (token == null) continue;
                byte[] stored = token.optString("hash", "").getBytes(UTF8);
                // Compara todos, sem sair no primeiro match.
                if (MessageDigest.isEqual(hash, stored)
                        && token.optBoolean("enabled", true)) {
                    matched = token;
                }
            }
            if (matched == null) return null;
            long now = System.currentTimeMillis();
            try { matched.put("lastUsedAt", now); } catch (Throwable ignored) {}
            String id = matched.optString("id");
            Long savedAt = lastUsedSavedAt.get(id);
            if (savedAt == null || now - savedAt.longValue()
                    >= LAST_USED_SAVE_MS) {
                lastUsedSavedAt.put(id, Long.valueOf(now));
                state.save();
            }
            return snapshot(matched);
        }
    }

    private JSONObject snapshot(JSONObject token) {
        try {
            JSONObject copy = new JSONObject(token.toString());
            copy.remove("hash");
            return copy;
        } catch (Throwable t) {
            return null;
        }
    }

    /** Array de tokens preso ao estado; chamador segura a trava. */
    private JSONArray tokensArrayLocked() {
        JSONArray tokens = state.data.optJSONArray("tokens");
        if (tokens == null) {
            tokens = new JSONArray();
            try { state.data.put("tokens", tokens); }
            catch (Throwable ignored) {}
        }
        return tokens;
    }

    private String randomToken() {
        byte[] bytes = new byte[24];
        new SecureRandom().nextBytes(bytes);
        StringBuilder sb = new StringBuilder("opus_");
        for (byte b : bytes) sb.append(String.format("%02x", b & 0xff));
        return sb.toString();
    }

    public static String mask(String raw) {
        if (raw == null || raw.length() < 10) return "••••";
        return raw.substring(0, 9) + "••••" + raw.substring(raw.length() - 4);
    }

    private String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(value.getBytes(UTF8));
            StringBuilder sb = new StringBuilder();
            for (byte b : hash) sb.append(String.format("%02x", b & 0xff));
            return sb.toString();
        } catch (Throwable t) {
            return "";
        }
    }
}
