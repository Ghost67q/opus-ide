package com.opus.engine.maven;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Catalogo de bibliotecas: Maven Central (API oficial
 * solrsearch) + Google Maven (master/group-index.xml).
 * So logica/dados; a UI mora em screens/libraries.
 */
public final class LibraryCatalog {

    public static final class Lib {
        public String group;
        public String artifact;
        public String latest;
        public String repo; // central | google
        public String packaging;
    }

    public static final class Detail {
        public String name = "";
        public String description = "";
        public String url = "";
        public String license = "";
        public String packaging = "";
        public java.util.List<String> dependencies =
                new ArrayList<String>();
    }

    private LibraryCatalog() {}

    private static String get(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection)
                new URL(url).openConnection();
        c.setConnectTimeout(10000);
        c.setReadTimeout(15000);
        c.setRequestProperty("User-Agent", "OpusIDE");
        BufferedReader r = new BufferedReader(new InputStreamReader(
                c.getInputStream(), "UTF-8"));
        StringBuilder sb = new StringBuilder();
        String line;
        while ((line = r.readLine()) != null) sb.append(line);
        r.close();
        return sb.toString();
    }

    /** Busca nas duas fontes oficiais, mesclada. */
    public static List<Lib> search(String query) throws Exception {
        List<Lib> out = new ArrayList<Lib>();
        String q = URLEncoder.encode(query, "UTF-8");
        try {
            JSONObject root = new JSONObject(get(
                    "https://search.maven.org/solrsearch/select?q="
                            + q + "&rows=30&wt=json"));
            JSONArray docs = root.getJSONObject("response")
                    .getJSONArray("docs");
            for (int i = 0; i < docs.length(); i++) {
                JSONObject d = docs.getJSONObject(i);
                Lib lib = new Lib();
                lib.group = d.optString("g");
                lib.artifact = d.optString("a");
                lib.latest = d.optString("latestVersion");
                lib.packaging = d.optString("p");
                lib.repo = "central";
                out.add(lib);
            }
        } catch (Exception ignored) {}
        // Google: grupos conhecidos pelo prefixo da busca.
        String[] groups = {"androidx.appcompat", "androidx.core",
                "androidx.compose.ui", "androidx.compose.material3",
                "androidx.activity", "androidx.lifecycle",
                "androidx.room", "androidx.navigation",
                "com.google.android.material",
                "com.google.firebase"};
        String lower = query.toLowerCase();
        for (String group : groups) {
            if (!group.contains(lower)
                    && !lower.contains("androidx")
                    && !lower.contains("material")
                    && !lower.contains("firebase")
                    && !lower.contains("compose")
                    && !lower.contains("room")) {
                continue;
            }
            try {
                String xml = get("https://dl.google.com/dl/android"
                        + "/maven2/" + group.replace('.', '/')
                        + "/group-index.xml");
                Matcher m = Pattern.compile(
                        "<([\\w.-]+) versions=\"([^\"]+)\"")
                        .matcher(xml);
                while (m.find()) {
                    String artifact = m.group(1);
                    if (!artifact.toLowerCase().contains(lower)
                            && !group.contains(lower)) {
                        continue;
                    }
                    String[] versions = m.group(2).split(",");
                    Lib lib = new Lib();
                    lib.group = group;
                    lib.artifact = artifact;
                    lib.latest = versions[versions.length - 1];
                    lib.repo = "google";
                    out.add(0, lib);
                }
            } catch (Exception ignored) {}
        }
        return out;
    }

    /** Catalogo inicial, sem precisar pesquisar. */
    public static List<Lib> popular() {
        String[][] data = {
            {"androidx.appcompat", "appcompat", "google"},
            {"com.google.android.material", "material", "google"},
            {"androidx.core", "core-ktx", "google"},
            {"androidx.activity", "activity-ktx", "google"},
            {"androidx.compose.ui", "ui", "google"},
            {"androidx.compose.material3", "material3", "google"},
            {"androidx.lifecycle", "lifecycle-viewmodel-ktx", "google"},
            {"androidx.room", "room-runtime", "google"},
            {"androidx.navigation", "navigation-fragment-ktx", "google"},
            {"com.google.firebase", "firebase-bom", "google"},
            {"org.jetbrains.kotlin", "kotlin-stdlib", "central"},
            {"com.squareup.okhttp3", "okhttp", "central"},
            {"com.squareup.retrofit2", "retrofit", "central"},
            {"com.google.code.gson", "gson", "central"},
            {"io.coil-kt", "coil", "central"},
        };
        List<Lib> out = new ArrayList<Lib>();
        for (String[] d : data) {
            Lib lib = new Lib();
            lib.group = d[0];
            lib.artifact = d[1];
            lib.repo = d[2];
            lib.latest = "";
            out.add(lib);
        }
        return out;
    }

    private static String tag(String xml, String name) {
        Matcher m = Pattern.compile("<" + name + ">([^<]+)</"
                + name + ">").matcher(xml);
        return m.find() ? m.group(1).trim() : "";
    }

    /** Informacoes gerais do POM oficial da versao. */
    public static Detail details(Lib lib, String version)
            throws Exception {
        String base = "google".equals(lib.repo)
                ? "https://dl.google.com/dl/android/maven2/"
                : "https://repo1.maven.org/maven2/";
        String xml = get(base + lib.group.replace('.', '/')
                + "/" + lib.artifact + "/" + version + "/"
                + lib.artifact + "-" + version + ".pom");
        Detail d = new Detail();
        d.name = tag(xml, "name");
        d.description = tag(xml, "description");
        d.url = tag(xml, "url");
        d.packaging = tag(xml, "packaging");
        Matcher lic = Pattern.compile(
                "<licenses>.*?<name>([^<]+)</name>",
                Pattern.DOTALL).matcher(xml);
        if (lic.find()) d.license = lic.group(1).trim();
        Matcher dep = Pattern.compile(
                "<dependency>\\s*<groupId>([^<]+)</groupId>"
                        + "\\s*<artifactId>([^<]+)</artifactId>"
                        + "(?:\\s*<version>([^<]+)</version>)?")
                .matcher(xml);
        while (dep.find()) {
            d.dependencies.add(dep.group(1) + ":" + dep.group(2)
                    + (dep.group(3) == null ? ""
                            : ":" + dep.group(3)));
        }
        return d;
    }

    /** Versoes de uma biblioteca (maven-metadata oficial). */
    public static List<String> versions(Lib lib) throws Exception {
        String base = "google".equals(lib.repo)
                ? "https://dl.google.com/dl/android/maven2/"
                : "https://repo1.maven.org/maven2/";
        String xml = get(base + lib.group.replace('.', '/')
                + "/" + lib.artifact + "/maven-metadata.xml");
        List<String> out = new ArrayList<String>();
        Matcher m = Pattern.compile("<version>([^<]+)</version>")
                .matcher(xml);
        while (m.find()) out.add(0, m.group(1));
        return out;
    }
}
