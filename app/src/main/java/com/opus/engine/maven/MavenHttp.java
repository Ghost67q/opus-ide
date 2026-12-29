package com.opus.engine.maven;

import android.content.Context;

import com.opus.engine.BuildCache;
import com.opus.engine.Files;
import com.opus.engine.MavenSync;
import com.opus.engine.ProjectConfig;

import org.json.JSONArray;
import org.json.JSONObject;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;

import javax.xml.parsers.DocumentBuilderFactory;

/** Modulo Maven: MavenHttp. */
public final class MavenHttp {

    private MavenHttp() {}

    public static void verifySha1(String sha1Url, byte[] bytes, String coordinate)
            throws IOException {
        try {
            String expected = new String(download(sha1Url), Files.UTF8).trim()
                    .split("\\s+")[0].toLowerCase();
            String actual = Files.sha1Hex(bytes);
            if (!expected.isEmpty() && !expected.equals(actual)) {
                throw new IOException("sha1 não confere para " + coordinate);
            }
        } catch (IOException e) {
            if (e.getMessage() != null && e.getMessage().contains("sha1")) throw e;
        } catch (Exception ignored) {}
    }

    public static byte[] download(String url) throws IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(20000);
        conn.setReadTimeout(60000);
        conn.setInstanceFollowRedirects(true);
        conn.setRequestProperty("User-Agent", "OpusIDE/2.3");
        int code = conn.getResponseCode();
        if (code != 200) throw new IOException("HTTP " + code + " em " + url);
        InputStream in = conn.getInputStream();
        try {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) != -1) {
                out.write(buf, 0, n);
                if (out.size() > 120 * 1024 * 1024) {
                    throw new IOException("Arquivo grande demais: " + url);
                }
            }
            return out.toByteArray();
        } finally {
            in.close();
            conn.disconnect();
        }
    }
}
