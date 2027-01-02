package com.opus.engine.update;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * Consulta as releases do repo oficial. Inclui prerelease
 * (a IDE publica assim), ignora rascunho e release sem APK.
 * Falha de rede vira IOException e quem chama fica em silencio.
 */
public final class UpdateChecker {

    public static final String REPO_URL =
            "https://github.com/Ghost67q/opus-ide";
    private static final String API_URL =
            "https://api.github.com/repos/Ghost67q/opus-ide"
                    + "/releases?per_page=10";

    private UpdateChecker() {}

    /** Release mais nova que a instalada, ou null se nao houver. */
    public static UpdateRelease check(String installedVersion)
            throws IOException {
        JSONArray releases;
        try {
            releases = new JSONArray(fetch(API_URL));
        } catch (org.json.JSONException badJson) {
            throw new IOException("releases json", badJson);
        }
        UpdateRelease best = null;
        for (int i = 0; i < releases.length(); i++) {
            JSONObject item = releases.optJSONObject(i);
            if (item == null || item.optBoolean("draft")) continue;
            UpdateRelease release = parse(item);
            if (release == null || !release.isNewerThan(installedVersion)) {
                continue;
            }
            if (best == null || UpdateRelease.compareVersions(
                    release.version, best.version) > 0) {
                best = release;
            }
        }
        return best;
    }

    static UpdateRelease parse(JSONObject item) {
        String tag = item.optString("tag_name", "");
        if (!UpdateRelease.isVersion(tag)) return null;
        JSONArray assets = item.optJSONArray("assets");
        if (assets == null) return null;
        JSONObject apk = null;
        for (int i = 0; i < assets.length(); i++) {
            JSONObject asset = assets.optJSONObject(i);
            if (asset == null) continue;
            String name = asset.optString("name", "");
            if (!name.toLowerCase().endsWith(".apk")) continue;
            if (apk == null || name.toLowerCase().contains("arm64")) {
                apk = asset;
                if (name.toLowerCase().contains("arm64")) break;
            }
        }
        if (apk == null) return null;
        String url = apk.optString("browser_download_url", "");
        if (!url.startsWith("https://")) return null;
        return new UpdateRelease(tag, item.optString("name", ""),
                item.optString("body", ""), url,
                apk.optString("name", ""), apk.optLong("size", 0),
                item.optString("html_url", REPO_URL));
    }

    private static String fetch(String address) throws IOException {
        HttpURLConnection conn = (HttpURLConnection)
                new URL(address).openConnection();
        conn.setConnectTimeout(8000);
        conn.setReadTimeout(8000);
        conn.setRequestProperty("Accept", "application/vnd.github+json");
        conn.setRequestProperty("User-Agent", "OpusIDE-UpdateCheck");
        try {
            int code = conn.getResponseCode();
            if (code != 200) throw new IOException("HTTP " + code);
            StringBuilder out = new StringBuilder();
            try (InputStream in = conn.getInputStream();
                 BufferedReader reader = new BufferedReader(
                         new InputStreamReader(in, StandardCharsets.UTF_8))) {
                char[] buf = new char[8192];
                int n;
                while ((n = reader.read(buf)) != -1) out.append(buf, 0, n);
            }
            return out.toString();
        } finally {
            conn.disconnect();
        }
    }
}
