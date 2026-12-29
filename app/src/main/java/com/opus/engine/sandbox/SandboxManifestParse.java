package com.opus.engine.sandbox;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.ProviderInfo;
import android.content.pm.ServiceInfo;
import android.os.Bundle;
import java.io.File;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import javax.xml.parsers.DocumentBuilderFactory;

/**
 * Leitura do AndroidManifest do guest: fonte,
 * mesclado, filtros, queries, providers e meta-data.
 */
final class SandboxManifestParse {

    final SandboxManifest manifest;

    SandboxManifestParse(SandboxManifest manifest) {
        this.manifest = manifest;
    }

    public static SandboxManifest read(File manifestFile) throws Exception {
        return read(manifestFile, "");
    }

    /**
     * fallbackPackage: projeto Gradle moderno nao declara
     * package= no manifest fonte (namespace/applicationId
     * moram no build.gradle). Sem pacote, getIdentifier com
     * pacote vazio nao resolve icone/label/tema nenhum.
     */
    public static SandboxManifest read(File manifestFile,
                                       String fallbackPackage)
            throws Exception {
        SandboxManifest out = new SandboxManifest();
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        Document doc = factory.newDocumentBuilder().parse(manifestFile);
        Element root = doc.getDocumentElement();
        out.packageName = root.getAttribute("package");
        if (out.packageName == null || out.packageName.isEmpty()) {
            out.packageName = fallbackPackage == null
                    ? "" : fallbackPackage;
        }
        NodeList apps = doc.getElementsByTagName("application");
        if (apps.getLength() > 0) {
            Element app = (Element) apps.item(0);
            String appName = attr(app, "name");
            out.appComponentFactory =
                    attr(app, "appComponentFactory");
            out.applicationTheme = attr(app, "theme");
            out.theme = out.applicationTheme;
            out.label = attr(app, "label");
            out.icon = attr(app, "icon");
            out.roundIcon = attr(app, "roundIcon");
            out.logo = attr(app, "logo");
            out.banner = attr(app, "banner");
            if (appName != null && !appName.isEmpty()) {
                out.applicationClass = appName.startsWith(".")
                        ? out.packageName + appName
                        : appName.contains(".") ? appName
                        : out.packageName + "." + appName;
            }
        }
        // uses-permission-sdk-23 tambem e permissao declarada
        // (toggle/checkPermission); sem ela, permissao so
        // nesse formato respondia negada p/ sempre.
        for (String tag : new String[]{"uses-permission",
                "uses-permission-sdk-23",
                "uses-permission-sdk-m"}) {
            NodeList perms = doc.getElementsByTagName(tag);
            for (int i = 0; i < perms.getLength(); i++) {
                String name = attr((Element) perms.item(i),
                        "name");
                if (!name.isEmpty()
                        && !out.permissions.contains(name)) {
                    out.permissions.add(name);
                }
            }
        }
        readQueries(doc, out);
        NodeList sdk = doc.getElementsByTagName("uses-sdk");
        if (sdk.getLength() > 0) {
            Element usesSdk = (Element) sdk.item(0);
            out.minSdkVersion = parseInt(
                    attr(usesSdk, "minSdkVersion"));
            out.targetSdkVersion = parseInt(
                    attr(usesSdk, "targetSdkVersion"));
        }
        String firstTheme = "";
        String firstLabel = "";
        String firstIcon = "";
        boolean firstActivity = true;
        NodeList acts = doc.getElementsByTagName("activity");
        for (int i = 0; i < acts.getLength(); i++) {
            Element act = (Element) acts.item(i);
            String name = act.getAttributeNS(
                    "http://schemas.android.com/apk/res/android", "name");
            if (name == null || name.isEmpty()) name = act.getAttribute("android:name");
            if (name == null || name.isEmpty()) continue;
            String fqcn = name.startsWith(".") ? out.packageName + name
                    : name.contains(".") ? name : out.packageName + "." + name;
            out.activities.add(fqcn);
            String actTheme = attr(act, "theme");
            if (!actTheme.isEmpty()) {
                out.activityThemes.put(fqcn, actTheme);
            }
            if (firstActivity) {
                firstActivity = false;
                firstTheme = actTheme;
                firstLabel = attr(act, "label");
                firstIcon = attr(act, "icon");
            }
            for (String[] filter : readFilters(act)) {
                addAll(out.activityActions, fqcn, filter[0]);
                addAll(out.activityCategories, fqcn, filter[1]);
                addAll(out.activitySchemes, fqcn, filter[2]);
                // Launcher de verdade exige MAIN+LAUNCHER no
                // mesmo filtro; MAIN sozinho (ex.: activity
                // de compartilhamento) nao e a tela inicial.
                if (contains(filter[0],
                        "android.intent.action.MAIN")
                        && contains(filter[1],
                        "android.intent.category.LAUNCHER")) {
                    out.launcherActivity = fqcn;
                    out.activityTheme = actTheme;
                    out.activityLabel = attr(act, "label");
                    out.activityIcon = attr(act, "icon");
                    if (!actTheme.isEmpty()) {
                        out.theme = actTheme;
                    }
                }
            }
        }
        collectComponents(doc, "service", out);
        collectComponents(doc, "receiver", out);
        collectComponents(doc, "provider", out);
        readProviderInfos(doc, out);
        readComponentFilters(doc, "receiver", out,
                out.receiverActions, out.receiverCategories,
                null);
        readComponentFilters(doc, "service", out,
                out.serviceActions, out.serviceCategories,
                null);
        // activity-alias: destino navegavel e, quando o
        // alias e o launcher (padrao de app grande p/ trocar
        // icone), a tela inicial e a activity alvo — sem
        // isto o preview abria a primeira activity da lista
        // e ela fechava por nao ser a entrada.
        NodeList aliases = doc.getElementsByTagName("activity-alias");
        for (int i = 0; i < aliases.getLength(); i++) {
            Element alias = (Element) aliases.item(i);
            String aliasName = attr(alias, "name");
            String target = attr(alias, "targetActivity");
            if (target.isEmpty()) continue;
            String fqcn = out.qualify(target);
            if (!aliasName.isEmpty()) {
                out.activityAliases.put(
                        out.qualify(aliasName), fqcn);
            }
            if (!out.activities.contains(fqcn)) {
                out.activities.add(fqcn);
            }
            for (String[] filter : readFilters(alias)) {
                addAll(out.activityActions, fqcn, filter[0]);
                addAll(out.activityCategories, fqcn, filter[1]);
                addAll(out.activitySchemes, fqcn, filter[2]);
                if (contains(filter[0],
                        "android.intent.action.MAIN")
                        && contains(filter[1],
                        "android.intent.category.LAUNCHER")) {
                    out.launcherActivity = fqcn;
                    String aliasTheme = attr(alias, "theme");
                    if (!aliasTheme.isEmpty()) {
                        out.activityThemes.put(fqcn, aliasTheme);
                        out.activityTheme = aliasTheme;
                        out.theme = aliasTheme;
                    }
                    String aliasLabel = attr(alias, "label");
                    if (!aliasLabel.isEmpty()) {
                        out.activityLabel = aliasLabel;
                    }
                    String aliasIcon = attr(alias, "icon");
                    if (!aliasIcon.isEmpty()) {
                        out.activityIcon = aliasIcon;
                    }
                }
            }
        }
        if (out.launcherActivity.isEmpty() && !out.activities.isEmpty()) {
            out.launcherActivity = out.activities.get(0);
            out.activityTheme = firstTheme;
            out.activityLabel = firstLabel;
            out.activityIcon = firstIcon;
            if (!firstTheme.isEmpty()) out.theme = firstTheme;
        }
        return out;
    }

    static int parseInt(String value) {
        try {
            return Integer.parseInt(value.trim());
        } catch (Throwable e) {
            return 0;
        }
    }

    static boolean contains(String csv, String value) {
        if (csv == null || csv.isEmpty()) return false;
        for (String one : csv.split("\\n")) {
            if (value.equals(one)) return true;
        }
        return false;
    }

    static void addAll(
            java.util.Map<String, List<String>> map,
            String key, String csv) {
        if (csv == null || csv.isEmpty()) return;
        List<String> sink = map.get(key);
        if (sink == null) {
            sink = new ArrayList<String>();
            map.put(key, sink);
        }
        for (String one : csv.split("\\n")) {
            if (!one.isEmpty() && !sink.contains(one)) {
                sink.add(one);
            }
        }
    }

    /** Filtros de um componente: {actions, categories,
     *  schemes} por intent-filter, valores separados por
     *  quebra de linha. */
    static List<String[]> readFilters(Element owner) {
        List<String[]> out = new ArrayList<String[]>();
        NodeList filters =
                owner.getElementsByTagName("intent-filter");
        for (int j = 0; j < filters.getLength(); j++) {
            Element filter = (Element) filters.item(j);
            out.add(new String[]{
                    joinNames(filter, "action", "name"),
                    joinNames(filter, "category", "name"),
                    joinNames(filter, "data", "scheme")});
        }
        return out;
    }

    static String joinNames(Element filter, String tag,
                                    String attribute) {
        StringBuilder joined = new StringBuilder();
        NodeList nodes = filter.getElementsByTagName(tag);
        for (int k = 0; k < nodes.getLength(); k++) {
            String value = attr((Element) nodes.item(k),
                    attribute);
            if (!value.isEmpty()) {
                if (joined.length() > 0) joined.append('\n');
                joined.append(value);
            }
        }
        return joined.toString();
    }

    static void readComponentFilters(
            Document doc, String tag, SandboxManifest out,
            java.util.Map<String, List<String>> actions,
            java.util.Map<String, List<String>> categories,
            java.util.Map<String, List<String>> schemes) {
        NodeList nodes = doc.getElementsByTagName(tag);
        for (int i = 0; i < nodes.getLength(); i++) {
            Element node = (Element) nodes.item(i);
            String name = attr(node, "name");
            if (name.isEmpty()) continue;
            String fqcn = out.qualify(name);
            // Entrada mesmo sem filtro: distingue "conhecido
            // sem action" de "componente de biblioteca".
            if (!actions.containsKey(fqcn)) {
                actions.put(fqcn, new ArrayList<String>());
            }
            for (String[] filter : readFilters(node)) {
                addAll(actions, fqcn, filter[0]);
                if (categories != null) {
                    addAll(categories, fqcn, filter[1]);
                }
                if (schemes != null) {
                    addAll(schemes, fqcn, filter[2]);
                }
            }
        }
    }

    static void readQueries(Document doc,
                                    SandboxManifest out) {
        NodeList queries = doc.getElementsByTagName("queries");
        for (int i = 0; i < queries.getLength(); i++) {
            Element node = (Element) queries.item(i);
            NodeList packages =
                    node.getElementsByTagName("package");
            for (int j = 0; j < packages.getLength(); j++) {
                String name = attr((Element) packages.item(j),
                        "name");
                if (!name.isEmpty()
                        && !out.queryPackages.contains(name)) {
                    out.queryPackages.add(name);
                }
            }
            NodeList providers =
                    node.getElementsByTagName("provider");
            for (int j = 0; j < providers.getLength(); j++) {
                String authorities = attr(
                        (Element) providers.item(j),
                        "authorities");
                for (String one : authorities.split(";")) {
                    String clean = one.trim();
                    if (!clean.isEmpty() && !out.queryAuthorities
                            .contains(clean)) {
                        out.queryAuthorities.add(clean);
                    }
                }
            }
            NodeList intents =
                    node.getElementsByTagName("intent");
            for (int j = 0; j < intents.getLength(); j++) {
                String actions = joinNames(
                        (Element) intents.item(j),
                        "action", "name");
                for (String one : actions.split("\\n")) {
                    if (!one.isEmpty()
                            && !out.queryActions.contains(one)) {
                        out.queryActions.add(one);
                    }
                }
            }
        }
    }

    /**
     * Mescla o manifest texto mesclado (Gradle) neste:
     * providers (incl. biblioteca), meta-data da
     * application e componentes que a fonte nao declara.
     * O preview enxuto carrega esse texto como entrada
     * extra do pacote; sem ele, provider de inicializacao
     * de biblioteca nunca subia e a primeira tela que
     * dependia dele crashava.
     */
    public void mergeMergedManifest(InputStream in)
            throws Exception {
        DocumentBuilderFactory factory =
                DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        Document doc = factory.newDocumentBuilder().parse(in);
        String pkg = doc.getDocumentElement()
                .getAttribute("package");
        if ((manifest.packageName == null || manifest.packageName.isEmpty())
                && pkg != null && !pkg.isEmpty()) {
            manifest.packageName = pkg;
        }
        readProviderInfos(doc, manifest);
        NodeList apps = doc.getElementsByTagName("application");
        if (apps.getLength() > 0) {
            Element app = (Element) apps.item(0);
            if (manifest.applicationMetaData == null) {
                manifest.applicationMetaData = readMetaData(app);
            }
            if (manifest.applicationClass == null
                    || manifest.applicationClass.isEmpty()) {
                String name = attr(app, "name");
                if (!name.isEmpty()) {
                    manifest.applicationClass = manifest.qualify(name);
                }
            }
            if (manifest.appComponentFactory == null
                    || manifest.appComponentFactory.isEmpty()) {
                manifest.appComponentFactory =
                        attr(app, "appComponentFactory");
            }
        }
        collectComponents(doc, "service", manifest);
        collectComponents(doc, "receiver", manifest);
        NodeList acts = doc.getElementsByTagName("activity");
        for (int i = 0; i < acts.getLength(); i++) {
            String name = attr((Element) acts.item(i), "name");
            if (!name.isEmpty()) {
                String fqcn = manifest.qualify(name);
                if (!manifest.activities.contains(fqcn)) {
                    manifest.activities.add(fqcn);
                }
            }
        }
    }

    static void readProviderInfos(Document doc,
                                          SandboxManifest out) {
        NodeList nodes = doc.getElementsByTagName("provider");
        for (int i = 0; i < nodes.getLength(); i++) {
            Element node = (Element) nodes.item(i);
            String name = attr(node, "name");
            if (name.isEmpty()) continue;
            String fqcn = out.qualify(name);
            boolean known = false;
            for (ProviderInfo existing : out.providerInfos) {
                if (fqcn.equals(existing.name)) known = true;
            }
            if (known) continue;
            ProviderInfo info = new ProviderInfo();
            info.name = fqcn;
            info.packageName = out.packageName;
            info.authority = expandPlaceholders(
                    attr(node, "authorities"), out.packageName);
            info.initOrder = parseInt(attr(node, "initOrder"));
            String process = expandPlaceholders(
                    attr(node, "process"), out.packageName);
            info.processName = process.isEmpty()
                    ? out.packageName : process;
            info.enabled = !"false".equals(
                    attr(node, "enabled"));
            info.exported = "true".equals(
                    attr(node, "exported"));
            info.grantUriPermissions = "true".equals(
                    attr(node, "grantUriPermissions"));
            info.multiprocess = "true".equals(
                    attr(node, "multiprocess"));
            info.readPermission = emptyToNull(
                    attr(node, "readPermission"));
            info.writePermission = emptyToNull(
                    attr(node, "writePermission"));
            info.metaData = readMetaData(node);
            out.providerInfos.add(info);
            if (!out.providers.contains(fqcn)) {
                out.providers.add(fqcn);
            }
        }
    }

    static Bundle readMetaData(Element owner) {
        Bundle bundle = null;
        NodeList nodes = owner.getChildNodes();
        for (int i = 0; i < nodes.getLength(); i++) {
            if (!(nodes.item(i) instanceof Element)) continue;
            Element node = (Element) nodes.item(i);
            if (!"meta-data".equals(node.getTagName())) continue;
            String name = attr(node, "name");
            if (name.isEmpty()) continue;
            if (bundle == null) bundle = new Bundle();
            String resource = attr(node, "resource");
            String value = attr(node, "value");
            if (!resource.isEmpty()) {
                // Referencia @tipo/nome: resolvida p/ ID
                // nos recursos do guest ao subir o provider.
                bundle.putString(name, resource);
            } else if ("true".equals(value)
                    || "false".equals(value)) {
                bundle.putBoolean(name,
                        "true".equals(value));
            } else {
                try {
                    bundle.putInt(name,
                            Integer.parseInt(value));
                } catch (Throwable notInt) {
                    try {
                        bundle.putFloat(name,
                                Float.parseFloat(value));
                    } catch (Throwable notFloat) {
                        bundle.putString(name, value);
                    }
                }
            }
        }
        return bundle;
    }

    static String expandPlaceholders(String value,
                                             String packageName) {
        if (value == null) return "";
        return value.replace("${applicationId}",
                packageName == null ? "" : packageName);
    }

    static String emptyToNull(String value) {
        return value == null || value.isEmpty() ? null : value;
    }

    static void collectComponents(Document doc, String tag,
                                          SandboxManifest out) {
        List<String> sink = "service".equals(tag) ? out.services
                : "receiver".equals(tag) ? out.receivers
                : out.providers;
        NodeList nodes = doc.getElementsByTagName(tag);
        for (int i = 0; i < nodes.getLength(); i++) {
            String name = attr((Element) nodes.item(i), "name");
            if (!name.isEmpty()) {
                String fqcn = out.qualify(name);
                if (!sink.contains(fqcn)) sink.add(fqcn);
            }
        }
    }

    /** Atributo android:* (namespace ou prefixo literal); "" se ausente. */
    static String attr(Element element, String name) {
        String value = element.getAttributeNS(
                "http://schemas.android.com/apk/res/android", name);
        if (value == null || value.isEmpty()) {
            value = element.getAttribute("android:" + name);
        }
        return value == null ? "" : value;
    }
}
