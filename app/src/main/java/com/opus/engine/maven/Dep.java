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

    public final class Dep {
        String group = "";
        String artifact = "";
        String version = "";
        String classifier = "";
        String type = "";
        boolean bundle = true;
        int depth = 0;
        final Set<String> exclusions = new HashSet<String>();

        String coordinate() {
            return group + ":" + artifact + ":" + version
                    + (classifier.isEmpty() ? "" : ":" + classifier);
        }

        String key() {
            return group + ":" + artifact;
        }
    }
