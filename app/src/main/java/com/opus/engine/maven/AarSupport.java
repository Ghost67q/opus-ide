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

/** Modulo Maven: AarSupport. */
public final class AarSupport {

    private AarSupport() {}

    public static void verifyJar(File jar, String coordinate) throws IOException {
        ZipFile zip = new ZipFile(jar);
        try {
            if (zip.size() == 0) throw new IOException("jar vazio: " + coordinate);
        } finally {
            zip.close();
        }
    }

    public static void fillAar(MavenSync.Lib lib, File aarDir) {
        if (!aarDir.isDirectory()) return;
        File res = new File(aarDir, "res");
        if (res.isDirectory()) lib.aarRes = res;
        File jni = new File(aarDir, "jni");
        if (jni.isDirectory()) lib.aarJni = jni;
        File assets = new File(aarDir, "assets");
        if (assets.isDirectory()) lib.aarAssets = assets;
        File libs = new File(aarDir, "libs");
        if (libs.isDirectory()) {
            for (File nested : Files.listRecursive(libs, ".jar")) {
                if (!lib.extraJars.contains(nested)) lib.extraJars.add(nested);
            }
        }
        File manifest = new File(aarDir, "AndroidManifest.xml");
        if (manifest.isFile()) {
            lib.aarManifest = manifest;
            try {
                String text = Files.readText(manifest);
                java.util.regex.Matcher m = java.util.regex.Pattern
                        .compile("package\\s*=\\s*\"([\\w.]+)\"").matcher(text);
                if (m.find()) lib.aarPackage = m.group(1);
            } catch (Exception ignored) {}
        }
    }

    public static File extractAar(byte[] bytes, File aarDir) throws IOException {
        Files.deleteRecursive(aarDir);
        aarDir.mkdirs();
        ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(bytes));
        ZipEntry entry;
        String root = aarDir.getCanonicalPath();
        while ((entry = zip.getNextEntry()) != null) {
            File target = new File(aarDir, entry.getName());
            if (!target.getCanonicalPath().startsWith(root + File.separator)) {
                throw new IOException("AAR com caminho inseguro: " + entry.getName());
            }
            if (entry.isDirectory()) {
                target.mkdirs();
            } else {
                Files.writeBytes(target, Files.readAll(zip));
            }
            zip.closeEntry();
        }
        zip.close();
        File classes = new File(aarDir, "classes.jar");
        if (!classes.isFile()) throw new IOException("AAR sem classes.jar");
        return classes;
    }
}
