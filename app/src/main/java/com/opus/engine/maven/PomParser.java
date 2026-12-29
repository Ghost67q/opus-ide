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

/** Modulo Maven: PomParser. */
public final class PomParser {

    private PomParser() {}

    public static byte[] downloadPom(Dep dep, List<String> repositories,
                                      Context ctx) {
        String baseName = dep.group + "." + dep.artifact + "-" + dep.version;
        File cached = new File(new File(MavenSync.cacheDir(ctx), "pom"), baseName + ".pom");
        try {
            if (cached.isFile() && cached.length() > 0) {
                return Files.readBytes(cached);
            }
        } catch (Exception ignored) {}
        String path = dep.group.replace('.', '/') + "/" + dep.artifact + "/"
                + dep.version + "/" + dep.artifact + "-" + dep.version + ".pom";
        for (String repo : repositories) {
            try {
                byte[] bytes = MavenHttp.download(repo + path);
                try {
                    Files.writeBytes(cached, bytes);
                } catch (Exception ignored) {}
                return bytes;
            } catch (Exception ignored) {}
        }
        return null;
    }

    public static PomInfo parsePom(byte[] pomBytes, Dep owner,
                                    List<String> repositories, Context ctx,
                                    MavenSync.Log log, int depth) throws Exception {
        PomInfo info = new PomInfo();
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(false);
        try {
            factory.setFeature(
                    "http://apache.org/xml/features/disallow-doctype-decl", true);
        } catch (Exception ignored) {}
        Document doc = factory.newDocumentBuilder()
                .parse(new ByteArrayInputStream(pomBytes));
        Element project = doc.getDocumentElement();

        info.group = childText(project, "groupId");
        info.artifact = childText(project, "artifactId");
        info.version = childText(project, "version");

        Element parent = child(project, "parent");
        if (parent != null && depth < 6) {
            Dep parentDep = new Dep();
            parentDep.group = childText(parent, "groupId");
            parentDep.artifact = childText(parent, "artifactId");
            parentDep.version = childText(parent, "version");
            if (info.group.isEmpty()) info.group = parentDep.group;
            if (info.version.isEmpty()) info.version = parentDep.version;
            byte[] parentPom = downloadPom(parentDep, repositories, ctx);
            if (parentPom != null) {
                PomInfo parentInfo = parsePom(parentPom, parentDep,
                        repositories, ctx, log, depth + 1);
                info.properties.putAll(parentInfo.properties);
                info.managed.putAll(parentInfo.managed);
            }
        }
        if (info.group.isEmpty()) info.group = owner.group;
        if (info.artifact.isEmpty()) info.artifact = owner.artifact;
        if (info.version.isEmpty()) info.version = owner.version;

        Element properties = child(project, "properties");
        if (properties != null) {
            NodeList nodes = properties.getChildNodes();
            for (int i = 0; i < nodes.getLength(); i++) {
                Node node = nodes.item(i);
                if (node.getNodeType() == Node.ELEMENT_NODE) {
                    info.properties.put(node.getNodeName(),
                            node.getTextContent().trim());
                }
            }
        }
        info.properties.put("project.groupId", info.group);
        info.properties.put("project.artifactId", info.artifact);
        info.properties.put("project.version", info.version);
        info.properties.put("pom.groupId", info.group);
        info.properties.put("pom.artifactId", info.artifact);
        info.properties.put("pom.version", info.version);

        Element management = child(project, "dependencyManagement");
        if (management != null) {
            for (Dep managed : parseDependencies(
                    child(management, "dependencies"), info, true)) {
                if ("import".equals(managed.type) || "pom".equals(managed.type)) {
                    if (depth < 6 && !managed.version.isEmpty()) {
                        byte[] bom = downloadPom(managed, repositories, ctx);
                        if (bom != null) {
                            PomInfo bomInfo = parsePom(bom, managed,
                                    repositories, ctx, log, depth + 1);
                            for (Map.Entry<String, Dep> e
                                    : bomInfo.managed.entrySet()) {
                                if (!info.managed.containsKey(e.getKey())) {
                                    info.managed.put(e.getKey(), e.getValue());
                                }
                            }
                        }
                    }
                } else {
                    info.managed.put(managed.key(), managed);
                }
            }
        }

        info.dependencies.addAll(parseDependencies(
                child(project, "dependencies"), info, false));
        return info;
    }

    public static List<Dep> parseDependencies(Element dependencies, PomInfo info,
                                               boolean managedSection) {
        List<Dep> out = new ArrayList<Dep>();
        if (dependencies == null) return out;
        NodeList nodes = dependencies.getElementsByTagName("dependency");
        for (int i = 0; i < nodes.getLength(); i++) {
            Element element = (Element) nodes.item(i);
            if (element.getParentNode() != dependencies) continue;
            Dep dep = new Dep();
            dep.group = resolve(childText(element, "groupId"), info);
            dep.artifact = resolve(childText(element, "artifactId"), info);
            dep.version = resolve(childText(element, "version"), info);
            dep.classifier = resolve(childText(element, "classifier"), info);
            dep.type = resolve(childText(element, "type"), info);
            String scope = resolve(childText(element, "scope"), info);
            boolean optional = "true".equalsIgnoreCase(
                    childText(element, "optional"));

            Dep managed = info.managed.get(dep.key());
            if (managed != null) {
                if (dep.version.isEmpty()) dep.version = managed.version;
                if (dep.type.isEmpty()) dep.type = managed.type;
                if (dep.classifier.isEmpty()) dep.classifier = managed.classifier;
            }
            if (dep.group.isEmpty() || dep.artifact.isEmpty()) continue;
            if (!managedSection) {
                if (optional) continue;
                if ("test".equals(scope) || "provided".equals(scope)
                        || "system".equals(scope) || "import".equals(scope)) {
                    continue;
                }
                if ("pom".equals(dep.type)) continue;
                // Range exata do POM: [2.4.3] = 2.4.3
                // (room-common; sem isso as anotações do Room
                // não baixavam e o ECJ não resolvia @Entity).
                if (dep.version.matches("\\[[^,\\]]+\\]")) {
                    dep.version = dep.version.substring(1,
                            dep.version.length() - 1).trim();
                }
                if (dep.version.isEmpty() || dep.version.contains("$")
                        || dep.version.startsWith("[")
                        || dep.version.startsWith("(")) {
                    continue;
                }
            } else if ("import".equals(scope)) {
                dep.type = "import";
            }
            Element exclusions = child(element, "exclusions");
            if (exclusions != null) {
                NodeList exNodes = exclusions.getElementsByTagName("exclusion");
                for (int j = 0; j < exNodes.getLength(); j++) {
                    Element ex = (Element) exNodes.item(j);
                    String g = resolve(childText(ex, "groupId"), info);
                    String a = resolve(childText(ex, "artifactId"), info);
                    if (!g.isEmpty() && !a.isEmpty()) {
                        dep.exclusions.add(g + ":" + a);
                    }
                }
            }
            out.add(dep);
        }
        return out;
    }

    public static String resolve(String value, PomInfo info) {
        if (value == null) return "";
        String out = value.trim();
        for (int round = 0; round < 8 && out.contains("${"); round++) {
            int start = out.indexOf("${");
            int end = out.indexOf('}', start);
            if (end < 0) break;
            String key = out.substring(start + 2, end);
            String replacement = info.properties.get(key);
            if (replacement == null) break;
            out = out.substring(0, start) + replacement + out.substring(end + 1);
        }
        return out.trim();
    }

    public static Element child(Element parent, String name) {
        if (parent == null) return null;
        NodeList nodes = parent.getChildNodes();
        for (int i = 0; i < nodes.getLength(); i++) {
            Node node = nodes.item(i);
            if (node.getNodeType() == Node.ELEMENT_NODE
                    && name.equals(node.getNodeName())) {
                return (Element) node;
            }
        }
        return null;
    }

    public static String childText(Element parent, String name) {
        Element element = child(parent, name);
        return element == null ? "" : element.getTextContent().trim();
    }

}
