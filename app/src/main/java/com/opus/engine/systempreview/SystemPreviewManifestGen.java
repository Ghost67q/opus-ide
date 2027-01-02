package com.opus.engine.systempreview;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Traduz o AndroidManifest do projeto pro manifesto do
 * APK preview system, generico pra qualquer estrutura:
 * permissoes (sistema + customizadas do projeto, ex.
 * Shizuku/Termux), queries, uses-feature e componentes
 * reais (activity vira alias pro bootstrap, service/
 * receiver/provider viram stub que delega pro payload).
 * Autoridades e permissoes definidas ficam verbatim,
 * como num app normal instalado.
 * Classe pura (sem Android) pra fixture conferir.
 */
public final class SystemPreviewManifestGen {

    public static final class Component {
        public String kind = "";
        public String name = "";
        public String target = "";
        public final Map<String, String> attrs =
                new LinkedHashMap<String, String>();
        public String inner = "";
    }

    public final String projectPackage;
    public final String previewPackage;
    public final List<Component> activities =
            new ArrayList<Component>();
    public final List<Component> services =
            new ArrayList<Component>();
    public final List<Component> receivers =
            new ArrayList<Component>();
    public final List<Component> providers =
            new ArrayList<Component>();
    /** Arquivos @xml referenciados (copiar pro sintetico). */
    public final Set<String> xmlRefs =
            new LinkedHashSet<String>();
    /** alias do projeto -> classe real. */
    public final Map<String, String> aliasTargets =
            new LinkedHashMap<String, String>();
    /** classe -> tema declarado (@style/...). */
    public final Map<String, String> activityThemes =
            new LinkedHashMap<String, String>();
    public String applicationTheme = "";
    public String iconRef = "";
    public int skippedFactory;

    private final String text;
    private final List<String> topLevel =
            new ArrayList<String>();
    private final Set<String> projectPermissions =
            new LinkedHashSet<String>();
    private final Map<String, String> appAttrs =
            new LinkedHashMap<String, String>();
    private String appInner = "";

    private SystemPreviewManifestGen(String text,
                                     String pkg) {
        this.text = text == null ? "" : text
                .replaceAll("(?s)<!--.*?-->", "");
        this.projectPackage = pkg == null ? "" : pkg;
        this.previewPackage = projectPackage
                + ".opuspreview";
    }

    public static SystemPreviewManifestGen parse(
            String manifestText, String pkg) {
        SystemPreviewManifestGen gen =
                new SystemPreviewManifestGen(
                        manifestText, pkg);
        gen.parseAll();
        return gen;
    }

    private void parseAll() {
        for (String tag : new String[]{
                "uses-permission",
                "uses-permission-sdk-23",
                "permission", "permission-group",
                "permission-tree", "uses-feature",
                "supports-screens"}) {
            for (String block : blocks(tag)) {
                topLevel.add(cleanAttrs(block));
                if (tag.startsWith("uses-permission")) {
                    String name = attr(block,
                            "android:name");
                    if (!name.isEmpty()) {
                        projectPermissions.add(name);
                    }
                }
            }
        }
        for (String block : blocks("queries")) {
            topLevel.add(block);
        }
        List<String> apps = blocks("application");
        if (!apps.isEmpty()) {
            String app = apps.get(0);
            appAttrs.putAll(attrs(openingTag(app)));
            applicationTheme = value(appAttrs,
                    "android:theme");
            iconRef = value(appAttrs, "android:icon");
            appInner = innerOf(app, "application");
            // @xml da application (network security
            // etc.) e meta-data ja no parse: quem copia
            // pro sintetico le xmlRefs antes de gerar o
            // manifesto, entao nao pode depender dele.
            for (String v : appAttrs.values()) {
                if (v.startsWith("@xml/")) {
                    xmlRefs.add(v.substring(5));
                }
            }
            cleanInner(appInner, false);
        }
        parseComponents("activity", activities);
        parseComponents("activity-alias", activities);
        parseComponents("service", services);
        parseComponents("receiver", receivers);
        parseComponents("provider", providers);
    }

    private void parseComponents(String tag,
                                 List<Component> out) {
        for (String block : blocks(tag)) {
            Component c = new Component();
            c.kind = tag;
            c.attrs.putAll(attrs(openingTag(block)));
            c.name = qualify(value(c.attrs,
                    "android:name"));
            c.target = qualify(value(c.attrs,
                    "android:targetActivity"));
            c.inner = cleanInner(
                    innerOf(block, tag),
                    "activity".equals(tag)
                            || "activity-alias"
                                    .equals(tag));
            if (c.name.isEmpty()) continue;
            if ("activity-alias".equals(tag)
                    && !c.target.isEmpty()) {
                aliasTargets.put(c.name, c.target);
            }
            String theme = value(c.attrs,
                    "android:theme");
            if (!theme.isEmpty()) {
                activityThemes.put(c.name, theme);
            }
            out.add(c);
        }
    }

    /** Manifesto completo do APK preview. */
    public String manifest(List<String> systemPermissions,
                           String syntheticIconRef,
                           String syntheticRoundIconRef) {
        StringBuilder sb = new StringBuilder();
        sb.append("<?xml version=\"1.0\" "
                + "encoding=\"utf-8\"?>\n");
        sb.append("<manifest xmlns:android=\"http://"
                + "schemas.android.com/apk/res/android\" "
                + "package=\"").append(previewPackage)
                .append("\">\n");
        for (String block : topLevel) {
            sb.append("    ").append(block.trim())
                    .append("\n");
        }
        // Todas as permissoes do sistema que o projeto
        // nao declarou (a dele, com maxSdk etc., fica).
        for (String permission : systemPermissions) {
            if (projectPermissions.contains(permission)) {
                continue;
            }
            sb.append("    <uses-permission "
                    + "android:name=\"")
                    .append(permission)
                    .append("\" />\n");
        }
        sb.append("    <application");
        appendAttr(sb, "android:label",
                "@string/app_name");
        if (syntheticIconRef != null
                && !syntheticIconRef.isEmpty()) {
            appendAttr(sb, "android:icon",
                    syntheticIconRef);
        }
        if (syntheticRoundIconRef != null
                && !syntheticRoundIconRef.isEmpty()) {
            appendAttr(sb, "android:roundIcon",
                    syntheticRoundIconRef);
        }
        // Sem top bar do bootstrap; o tema do guest
        // entra no attach a partir dos recursos dele.
        appendAttr(sb, "android:theme",
                "@android:style/"
                        + "Theme.Material.NoActionBar");
        appendAttr(sb, "android:hasCode", "true");
        appendAttr(sb, "android:debuggable", "true");
        for (String key : new String[]{
                "android:allowBackup",
                "android:usesCleartextTraffic",
                "android:requestLegacyExternalStorage",
                "android:largeHeap",
                "android:hardwareAccelerated",
                "android:supportsRtl",
                "android:extractNativeLibs",
                "android:resizeableActivity",
                "android:vmSafeMode",
                "android:allowTaskReparenting",
                "android:taskAffinity",
                "android:networkSecurityConfig"}) {
            String v = value(appAttrs, key);
            if (v.isEmpty()) continue;
            if (v.startsWith("@xml/")) {
                xmlRefs.add(v.substring(5));
                appendAttr(sb, key, v);
            } else if (!v.startsWith("@")) {
                appendAttr(sb, key, v);
            }
        }
        if (!value(appAttrs,
                "android:appComponentFactory").isEmpty()) {
            // Classe do payload nao existe no dex do
            // preview; declarado como limite, nao fake.
            skippedFactory++;
        }
        if (!appAttrs.containsKey(
                "android:allowBackup")) {
            appendAttr(sb, "android:allowBackup",
                    "false");
        }
        if (!appAttrs.containsKey(
                "android:usesCleartextTraffic")) {
            appendAttr(sb,
                    "android:usesCleartextTraffic",
                    "true");
        }
        sb.append(">\n");
        for (String block : blocksIn(appInner,
                "uses-library")) {
            sb.append("        ").append(block.trim())
                    .append("\n");
        }
        // Meta-data direto da application, sem vazar
        // intent-filter/meta dos componentes filhos.
        String appMeta = appInner;
        for (String tag : new String[]{
                "activity", "activity-alias",
                "service", "receiver", "provider",
                "uses-library"}) {
            for (String block : blocksIn(appMeta,
                    tag)) {
                appMeta = appMeta.replace(block, "");
            }
        }
        sb.append(cleanInner(appMeta, false));
        // Bootstrap: unica entrada MAIN/LAUNCHER.
        sb.append("        <activity "
                + "android:name=\"opus.systempreview."
                + "BootstrapActivity\" "
                + "android:exported=\"true\" "
                + "android:theme=\"@android:style/"
                + "Theme.Material.NoActionBar\" "
                + "android:windowSoftInputMode="
                + "\"adjustResize\" "
                + "android:configChanges=\"orientation|"
                + "keyboardHidden|screenSize|"
                + "screenLayout|smallestScreenSize|"
                + "density|uiMode\">\n"
                + "            <intent-filter>\n"
                + "                <action android:name="
                + "\"android.intent.action.MAIN\" />\n"
                + "                <category android:name="
                + "\"android.intent.category.LAUNCHER\""
                + " />\n"
                + "            </intent-filter>\n"
                + "        </activity>\n");
        for (Component c : activities) {
            appendAlias(sb, c);
        }
        int i = 0;
        for (Component c : services) {
            appendStub(sb, c, "service",
                    "opus.systempreview.stub.S" + i++,
                    new String[]{"android:enabled",
                            "android:foregroundServiceType",
                            "android:permission",
                            "android:stopWithTask"});
        }
        i = 0;
        for (Component c : receivers) {
            appendStub(sb, c, "receiver",
                    "opus.systempreview.stub.R" + i++,
                    new String[]{"android:enabled",
                            "android:permission"});
        }
        i = 0;
        for (Component c : providers) {
            appendStub(sb, c, "provider",
                    "opus.systempreview.stub.P" + i++,
                    new String[]{"android:enabled",
                            "android:authorities",
                            "android:grantUriPermissions",
                            "android:readPermission",
                            "android:writePermission",
                            "android:permission",
                            "android:initOrder",
                            "android:syncable"});
        }
        sb.append("    </application>\n</manifest>\n");
        return sb.toString();
    }

    private void appendAlias(StringBuilder sb,
                             Component c) {
        sb.append("        <activity-alias");
        appendAttr(sb, "android:name", c.name);
        appendAttr(sb, "android:targetActivity",
                "opus.systempreview.BootstrapActivity");
        appendExported(sb, c);
        for (String key : new String[]{
                "android:enabled",
                "android:excludeFromRecents",
                "android:launchMode",
                "android:screenOrientation",
                "android:configChanges",
                "android:windowSoftInputMode",
                "android:resizeableActivity",
                "android:autoRemoveFromRecents",
                "android:clearTaskOnLaunch",
                "android:finishOnTaskLaunch",
                "android:noHistory",
                "android:stateNotNeeded",
                "android:taskAffinity",
                "android:maxRecents",
                "android:persistableMode",
                "android:permission"}) {
            String v = value(c.attrs, key);
            if (!v.isEmpty() && !v.startsWith("@")) {
                appendAttr(sb, key, v);
            }
        }
        String parent = value(c.attrs,
                "android:parentActivityName");
        if (!parent.isEmpty()) {
            appendAttr(sb,
                    "android:parentActivityName",
                    qualify(parent));
        }
        String label = value(c.attrs, "android:label");
        if (!label.isEmpty()
                && !label.startsWith("@")) {
            appendAttr(sb, "android:label", label);
        }
        if (c.inner.trim().isEmpty()) {
            sb.append(" />\n");
        } else {
            sb.append(">\n").append(c.inner)
                    .append("        </activity-alias>\n");
        }
    }

    private void appendStub(StringBuilder sb,
                            Component c, String tag,
                            String stubName,
                            String[] keys) {
        sb.append("        <").append(tag);
        appendAttr(sb, "android:name", stubName);
        appendExported(sb, c);
        for (String key : keys) {
            String v = value(c.attrs, key);
            if (!v.isEmpty() && !v.startsWith("@")) {
                appendAttr(sb, key, v);
            }
        }
        if (c.inner.trim().isEmpty()) {
            sb.append(" />\n");
        } else {
            sb.append(">\n").append(c.inner)
                    .append("        </").append(tag)
                    .append(">\n");
        }
    }

    private void appendExported(StringBuilder sb,
                                Component c) {
        String exported = value(c.attrs,
                "android:exported");
        if (exported.isEmpty()) {
            exported = c.inner.contains("<intent-filter")
                    ? "true" : "false";
        }
        appendAttr(sb, "android:exported", exported);
    }

    /** Fontes stub geradas: caminho -> conteudo. */
    public Map<String, String> stubSources() {
        Map<String, String> out =
                new LinkedHashMap<String, String>();
        int i = 0;
        for (Component c : services) {
            out.put("stub/S" + i++ + ".java",
                    stub("S" + (i - 1),
                            "PayloadService", c.name));
        }
        i = 0;
        for (Component c : receivers) {
            out.put("stub/R" + i++ + ".java",
                    stub("R" + (i - 1),
                            "PayloadReceiver", c.name));
        }
        i = 0;
        for (Component c : providers) {
            out.put("stub/P" + i++ + ".java",
                    stub("P" + (i - 1),
                            "PayloadProvider", c.name));
        }
        return out;
    }

    private String stub(String name, String base,
                        String target) {
        return "package opus.systempreview.stub;\n"
                + "import opus.systempreview." + base
                + ";\n"
                + "public final class " + name
                + " extends " + base + " {\n"
                + "    @Override protected String "
                + "targetClass() { return \""
                + target + "\"; }\n"
                + "}\n";
    }

    // --- parsing minimo de XML do manifesto ---

    private List<String> blocks(String tag) {
        return blocksIn(text, tag);
    }

    static List<String> blocksIn(String src,
                                 String tag) {
        List<String> out = new ArrayList<String>();
        Pattern pattern = Pattern.compile(
                "<" + tag + "(?=[\\s/>])[^>]*?(/?)>");
        Matcher matcher = pattern.matcher(src);
        while (matcher.find()) {
            if ("/".equals(matcher.group(1))) {
                out.add(matcher.group());
                continue;
            }
            String close = "</" + tag + ">";
            int end = src.indexOf(close,
                    matcher.end());
            if (end < 0) {
                out.add(matcher.group());
            } else {
                out.add(src.substring(matcher.start(),
                        end + close.length()));
            }
        }
        return out;
    }

    private static String openingTag(String block) {
        int end = block.indexOf('>');
        return end < 0 ? block
                : block.substring(0, end + 1);
    }

    private static String innerOf(String block,
                                  String tag) {
        int start = block.indexOf('>');
        int end = block.lastIndexOf("</" + tag + ">");
        if (start < 0 || end <= start) return "";
        return block.substring(start + 1, end);
    }

    static Map<String, String> attrs(String tag) {
        Map<String, String> out =
                new LinkedHashMap<String, String>();
        Matcher matcher = Pattern.compile(
                "([\\w:.-]+)\\s*=\\s*\"([^\"]*)\"")
                .matcher(tag);
        while (matcher.find()) {
            out.put(matcher.group(1),
                    matcher.group(2));
        }
        return out;
    }

    private static String attr(String block,
                               String name) {
        return value(attrs(openingTag(block)), name);
    }

    private static String value(
            Map<String, String> attrs, String key) {
        String v = attrs.get(key);
        return v == null ? "" : v;
    }

    private String qualify(String name) {
        if (name == null || name.isEmpty()) return "";
        if (name.startsWith(".")) {
            return projectPackage + name;
        }
        if (!name.contains(".")) {
            return projectPackage + "." + name;
        }
        return name;
    }

    /**
     * Inner de componente: intent-filters verbatim
     * (sem MAIN/LAUNCHER de activity, pra nao duplicar
     * icone), meta-data/property sem valor de recurso
     * (recurso do projeto nao existe no preview),
     * exceto @xml referenciado, que e copiado.
     */
    private String cleanInner(String inner,
                              boolean activity) {
        StringBuilder sb = new StringBuilder();
        for (String filter : blocksIn(inner,
                "intent-filter")) {
            if (activity
                    && filter.contains(
                            "android.intent.action.MAIN")
                    && filter.contains(
                            "android.intent.category."
                                    + "LAUNCHER")) {
                continue;
            }
            sb.append("            ")
                    .append(cleanAttrs(filter.trim()))
                    .append("\n");
        }
        for (String tag : new String[]{
                "meta-data", "property"}) {
            for (String block : blocksIn(inner, tag)) {
                Map<String, String> a =
                        attrs(openingTag(block));
                String resource = value(a,
                        "android:resource");
                String val = value(a, "android:value");
                if (resource.startsWith("@xml/")) {
                    xmlRefs.add(resource.substring(5));
                } else if (resource.startsWith("@")
                        || val.startsWith("@")) {
                    continue;
                }
                sb.append("            ")
                        .append(block.trim())
                        .append("\n");
            }
        }
        return sb.toString();
    }

    /** Remove atributos com valor de recurso (@...). */
    private static String cleanAttrs(String block) {
        return block.replaceAll(
                "\\s+[\\w:.-]+\\s*=\\s*\"@[^\"]*\"",
                "");
    }

    private static void appendAttr(StringBuilder sb,
                                   String name,
                                   String value) {
        sb.append(" ").append(name).append("=\"")
                .append(value.replace("&", "&amp;")
                        .replace("\"", "&quot;"))
                .append("\"");
    }
}
