package com.opus.engine.web.context;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.List;

/** Paginacao com teto (0.7.0): limit/offset sempre limitados. */
public final class Paging {

    public static final int DEFAULT_LIMIT = 50;
    public static final int MAX_LIMIT = 200;
    public static final int MAX_OFFSET = 100000;

    private Paging() {
    }

    public static int limit(String raw) {
        return limit(parseInt(raw, DEFAULT_LIMIT));
    }

    public static int limit(int raw) {
        if (raw <= 0) {
            return DEFAULT_LIMIT;
        }
        return Math.min(raw, MAX_LIMIT);
    }

    public static int offset(String raw) {
        return offset(parseInt(raw, 0));
    }

    public static int offset(int raw) {
        if (raw < 0) {
            return 0;
        }
        return Math.min(raw, MAX_OFFSET);
    }

    public static int parseInt(String raw, int fallback) {
        if (raw == null || raw.trim().isEmpty()) {
            return fallback;
        }
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("numero invalido: " + raw);
        }
    }

    public static long parseLong(String raw, long fallback) {
        if (raw == null || raw.trim().isEmpty()) {
            return fallback;
        }
        try {
            return Long.parseLong(raw.trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("numero invalido: " + raw);
        }
    }

    /** Pagina de uma lista ja filtrada, no formato {total,offset,limit,items}. */
    public static JSONObject page(List<JSONObject> all, int limit, int offset,
                                  String itemsKey) {
        int safeLimit = limit(limit);
        int safeOffset = offset(offset);
        JSONObject json = new JSONObject();
        JSONArray items = new JSONArray();
        int from = Math.min(safeOffset, all.size());
        int to = Math.min(from + safeLimit, all.size());
        for (int i = from; i < to; i++) {
            items.put(all.get(i));
        }
        try {
            json.put("total", all.size());
            json.put("offset", safeOffset);
            json.put("limit", safeLimit);
            json.put(itemsKey, items);
            json.put("hasMore", to < all.size());
            if (to < all.size()) {
                json.put("nextOffset", to);
            }
        } catch (JSONException ignored) {
            // JSONObject em memoria nao falha aqui.
        }
        return json;
    }
}
