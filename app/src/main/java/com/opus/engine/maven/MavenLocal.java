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

/** Modulo Maven: MavenLocal. */
public final class MavenLocal {

    private MavenLocal() {}

    /** MavenSync.Lib local JAR ou AAR (AAR é extraído igual ao baixado). */
    public static MavenSync.Lib localLib(Context ctx, File source, String coordinate)
            throws Exception {
        MavenSync.Lib lib = new MavenSync.Lib();
        lib.coordinate = coordinate;
        lib.bundle = true;
        if (source.getName().toLowerCase().endsWith(".aar")) {
            String key = source.getName().replaceAll("[^A-Za-z0-9._-]", "_")
                    + "-" + Integer.toHexString(
                            source.getCanonicalPath().hashCode());
            File aarDir = new File(new File(MavenSync.cacheDir(ctx), "local"), key);
            File classes = AarSupport.extractAar(Files.readBytes(source), aarDir);
            lib.jar = classes;
            AarSupport.fillAar(lib, aarDir);
        } else {
            AarSupport.verifyJar(source, coordinate);
            lib.jar = source;
        }
        return lib;
    }

    public static void addRepo(List<String> repositories, String repo) {
        if (repo == null) return;
        String clean = repo.trim();
        if (clean.isEmpty()) return;
        if (!clean.endsWith("/")) clean += "/";
        if (!repositories.contains(clean)) repositories.add(clean);
    }
}
