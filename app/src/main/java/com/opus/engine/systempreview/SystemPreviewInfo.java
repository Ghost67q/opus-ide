package com.opus.engine.systempreview;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;

import com.opus.engine.Models;
import com.opus.engine.sandbox.SandboxManifest;

import java.io.File;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Identidade do preview system de um projeto: pacote
 * proprio, componentes/permissoes traduzidos do
 * manifesto, icone real do projeto e hash do que exige
 * APK preview novo (manifesto + icone + nome). Codigo
 * nao entra no hash: vai no payload incremental.
 */
public final class SystemPreviewInfo {

    public final String projectPackage;
    public final String previewPackage;
    public final String launcherClass;
    public final String applicationClass;
    public final String libName;
    public final String manifestHash;
    public final String label;
    public final SystemPreviewManifestGen gen;
    /** res relativo -> arquivo fonte do icone. */
    public final Map<String, File> iconFiles =
            new LinkedHashMap<String, File>();
    /** res relativo -> conteudo gerado (values). */
    public final Map<String, String> syntheticResText =
            new LinkedHashMap<String, String>();
    public final String syntheticIconRef;
    public final String syntheticRoundIconRef;
    public final String iconHash;

    private SystemPreviewInfo(String projectPackage,
                              String launcherClass,
                              String applicationClass,
                              String libName,
                              String manifestHash,
                              String label,
                              SystemPreviewManifestGen gen,
                              String syntheticIconRef,
                              String syntheticRoundIconRef,
                              String iconHash) {
        this.projectPackage = projectPackage;
        this.previewPackage = projectPackage
                + ".opuspreview";
        this.launcherClass = launcherClass;
        this.applicationClass = applicationClass;
        this.libName = libName;
        this.manifestHash = manifestHash;
        this.label = label;
        this.gen = gen;
        this.syntheticIconRef = syntheticIconRef;
        this.syntheticRoundIconRef =
                syntheticRoundIconRef;
        this.iconHash = iconHash;
    }

    public static SystemPreviewInfo read(
            Models.ProjectInfo project) throws Exception {
        File manifestFile = new File(project.srcMain(),
                "AndroidManifest.xml");
        String text = manifestFile.isFile()
                ? new String(Files.readAllBytes(
                        manifestFile.toPath()),
                        StandardCharsets.UTF_8)
                : "";
        SandboxManifest manifest =
                SandboxManifest.read(manifestFile);
        String pkg = project.config.packageName;
        if (pkg == null || pkg.isEmpty()) {
            pkg = manifest.packageName;
        }
        String launcher = manifest.launcherActivity;
        if (launcher == null || launcher.isEmpty()) {
            launcher = manifest.activities.isEmpty()
                    ? "" : manifest.activities.get(0);
        }
        String lib = "";
        Matcher matcher = Pattern.compile(
                "android\\.app\\.lib_name\"\\s*"
                        + "android:value=\"([^\"]+)\"")
                .matcher(text);
        if (matcher.find()) lib = matcher.group(1);
        SystemPreviewManifestGen gen =
                SystemPreviewManifestGen.parse(text, pkg);

        // Icone real do projeto: entra na geracao do
        // APK preview (launcher nao troca icone em
        // runtime); hash no manifestHash = mudou,
        // marca atualizar uma vez. No payload, a foto
        // de recentes aplica uma vez por hash.
        Map<String, File> iconFiles =
                new LinkedHashMap<String, File>();
        Map<String, Map<String, String>> entries =
                new LinkedHashMap<String,
                        Map<String, String>>();
        Set<String> visited = new HashSet<String>();
        String iconRef = resolveIcon(project,
                manifest.icon, "ic_launcher",
                iconFiles, entries, visited);
        String roundRef = resolveIcon(project,
                manifest.roundIcon, "ic_launcher_round",
                iconFiles, entries, visited);
        // @xml do manifesto (file provider, network
        // security, shortcuts): copia com o fechamento
        // de recursos que ele referencia.
        for (String xml : gen.xmlRefs) {
            collectRef(project, "xml", xml,
                    iconFiles, entries, visited);
        }
        Map<String, String> syntheticText =
                buildValuesText(entries);
        StringBuilder iconDigest = new StringBuilder();
        List<String> keys =
                new ArrayList<String>(iconFiles.keySet());
        Collections.sort(keys);
        for (String key : keys) {
            iconDigest.append(key).append('=')
                    .append(sha256(Files.readAllBytes(
                            iconFiles.get(key).toPath())))
                    .append('\n');
        }
        for (Map.Entry<String, String> e :
                syntheticText.entrySet()) {
            iconDigest.append(e.getKey()).append('=')
                    .append(sha256(e.getValue()
                            .getBytes(
                                    StandardCharsets
                                            .UTF_8)))
                    .append('\n');
        }
        String iconHash = sha256(iconDigest.toString()
                .getBytes(StandardCharsets.UTF_8));

        String hash = sha256((pkg + "\n"
                + project.config.name + "\n"
                + iconHash + "\n"
                + text.replaceAll("\\s+", " "))
                .getBytes(StandardCharsets.UTF_8));
        SystemPreviewInfo info = new SystemPreviewInfo(
                pkg, launcher,
                manifest.applicationClass, lib, hash,
                project.config.name, gen, iconRef,
                roundRef, iconHash);
        info.iconFiles.putAll(iconFiles);
        info.syntheticResText.putAll(syntheticText);
        return info;
    }

    /**
     * Acha o arquivo do icone declarado (@mipmap/x,
     * @drawable/x) no res do projeto e registra a
     * copia pro res sintetico, seguindo o fechamento
     * de recursos referenciados (adaptive icon ->
     * foreground/background -> @color de values etc.),
     * sem o que o aapt2 link falha com resource not
     * found no sintetico.
     */
    private static String resolveIcon(
            Models.ProjectInfo project, String ref,
            String syntheticName,
            Map<String, File> out,
            Map<String, Map<String, String>> entries,
            Set<String> visited) {
        if (ref == null || !ref.startsWith("@")) {
            return "";
        }
        int slash = ref.indexOf('/');
        if (slash < 0) return "";
        String type = ref.substring(1, slash);
        String name = ref.substring(slash + 1);
        String[] dirHolder = new String[1];
        File best = findBestResFile(project, type,
                name, dirHolder);
        if (best == null) return "";
        String bestDir = dirHolder[0];
        String ext = best.getName().substring(
                best.getName().lastIndexOf('.'));
        String syntheticDir = bestDir.startsWith(
                "mipmap") || bestDir.startsWith(
                "drawable")
                ? bestDir : type;
        out.put(syntheticDir + "/" + syntheticName
                + ext, best);
        visited.add(type + "/" + name);
        if (ext.equals(".xml")) {
            followRefs(project, readText(best),
                    out, entries, visited);
        }
        return "@" + syntheticDir.split("-")[0]
                + "/" + syntheticName;
    }

    /** Maior densidade / anydpi vence. */
    private static File findBestResFile(
            Models.ProjectInfo project, String type,
            String name, String[] dirHolder) {
        File res = new File(project.srcMain(), "res");
        File best = null;
        String bestDir = "";
        File[] dirs = res.listFiles();
        if (dirs != null) {
            for (File dir : dirs) {
                if (!dir.isDirectory()
                        || !dir.getName().startsWith(
                                type)) {
                    continue;
                }
                File[] files = dir.listFiles();
                if (files == null) continue;
                for (File file : files) {
                    String fileName = file.getName();
                    int dot = fileName.lastIndexOf('.');
                    if (dot < 0 || !fileName.substring(
                            0, dot).equals(name)) {
                        continue;
                    }
                    if (best == null
                            || dir.getName().length()
                                    >= bestDir.length()) {
                        best = file;
                        bestDir = dir.getName();
                    }
                }
            }
        }
        dirHolder[0] = bestDir;
        return best;
    }

    private static String readText(File file) {
        try {
            return new String(Files.readAllBytes(
                    file.toPath()),
                    StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }

    /** Segue toda referencia @tipo/nome do texto. */
    private static void followRefs(
            Models.ProjectInfo project, String text,
            Map<String, File> out,
            Map<String, Map<String, String>> entries,
            Set<String> visited) {
        Matcher matcher = Pattern.compile(
                "@([a-z][a-z0-9_]*)/([\\w.]+)")
                .matcher(text);
        while (matcher.find()) {
            collectRef(project, matcher.group(1),
                    matcher.group(2),
                    out, entries, visited);
        }
        // parent="Tema" sem @ e estilo do projeto.
        Matcher parent = Pattern.compile(
                "parent=\"([^\"]+)\"").matcher(text);
        while (parent.find()) {
            String value = parent.group(1);
            if (!value.startsWith("@")
                    && !value.startsWith("android:")) {
                collectRef(project, "style", value,
                        out, entries, visited);
            }
        }
    }

    /**
     * Registra um recurso referenciado no sintetico:
     * arquivo (drawable/mipmap/xml/raw/layout/...)
     * copiado com o fechamento dele, ou entrada de
     * values (@color/@string/@dimen/... de
     * values[-qual]/) extraida pra values gerado,
     * com todas as variantes de qualificador.
     */
    private static void collectRef(
            Models.ProjectInfo project, String type,
            String name, Map<String, File> out,
            Map<String, Map<String, String>> entries,
            Set<String> visited) {
        if ("android".equals(type)) return;
        if ("string".equals(type)
                && "app_name".equals(name)) {
            // Label do preview ja define app_name.
            return;
        }
        if (!visited.add(type + "/" + name)) return;
        String[] dirHolder = new String[1];
        File file = findBestResFile(project, type,
                name, dirHolder);
        if (file != null) {
            String ext = file.getName().substring(
                    file.getName().lastIndexOf('.'));
            out.put(dirHolder[0] + "/" + name + ext,
                    file);
            if (ext.equals(".xml")) {
                followRefs(project, readText(file),
                        out, entries, visited);
            }
            return;
        }
        collectValuesEntry(project, type, name,
                out, entries, visited);
    }

    private static void collectValuesEntry(
            Models.ProjectInfo project, String type,
            String name, Map<String, File> out,
            Map<String, Map<String, String>> entries,
            Set<String> visited) {
        File res = new File(project.srcMain(), "res");
        File[] dirs = res.listFiles();
        if (dirs == null) return;
        for (File dir : dirs) {
            if (!dir.isDirectory()
                    || !dir.getName().startsWith(
                            "values")) {
                continue;
            }
            File[] files = dir.listFiles();
            if (files == null) continue;
            for (File file : files) {
                if (!file.getName().endsWith(".xml")) {
                    continue;
                }
                String entry = extractEntry(
                        readText(file), type, name);
                if (entry == null) continue;
                String path = dir.getName()
                        + "/opus_preview_values.xml";
                Map<String, String> byKey = entries
                        .get(path);
                if (byKey == null) {
                    byKey = new LinkedHashMap<String,
                            String>();
                    entries.put(path, byKey);
                }
                if (!byKey.containsKey(
                        type + "/" + name)) {
                    byKey.put(type + "/" + name, entry);
                    followRefs(project, entry,
                            out, entries, visited);
                }
            }
        }
    }

    /** Elemento <tipo name="nome">...</tipo> ou
     *  <item name="nome" type="tipo"> de values. */
    private static String extractEntry(String text,
                                       String type,
                                       String name) {
        String clean = text.replaceAll(
                "(?s)<!--.*?-->", "");
        Matcher matcher = Pattern.compile(
                "<([a-z][a-z0-9_-]*)\\b[^>]*\\bname=\""
                        + Pattern.quote(name)
                        + "\"[^>]*(/?)>")
                .matcher(clean);
        while (matcher.find()) {
            String tag = matcher.group(1);
            String opening = matcher.group();
            boolean matches = tag.equals(type)
                    || ("item".equals(tag)
                            && opening.contains(
                                    "type=\"" + type
                                            + "\""));
            if (!matches) continue;
            if ("/".equals(matcher.group(2))) {
                return opening;
            }
            String close = "</" + tag + ">";
            int end = clean.indexOf(close,
                    matcher.end());
            if (end < 0) return opening;
            return clean.substring(matcher.start(),
                    end + close.length());
        }
        return null;
    }

    private static Map<String, String> buildValuesText(
            Map<String, Map<String, String>> entries) {
        Map<String, String> out =
                new LinkedHashMap<String, String>();
        for (Map.Entry<String,
                Map<String, String>> file :
                entries.entrySet()) {
            StringBuilder sb = new StringBuilder();
            sb.append("<?xml version=\"1.0\" "
                    + "encoding=\"utf-8\"?>\n"
                    + "<resources>\n");
            for (String entry :
                    file.getValue().values()) {
                sb.append("    ").append(entry.trim())
                        .append("\n");
            }
            sb.append("</resources>\n");
            out.put(file.getKey(), sb.toString());
        }
        return out;
    }

    public boolean installed(Context ctx) {
        return installedVersion(ctx) >= 0;
    }

    public int installedVersion(Context ctx) {
        try {
            return ctx.getPackageManager()
                    .getPackageInfo(previewPackage, 0)
                    .versionCode;
        } catch (PackageManager.NameNotFoundException e) {
            return -1;
        }
    }

    /** Todas as permissoes declaraveis do Android. */
    public static List<String> allPermissions() {
        List<String> out = new ArrayList<String>();
        for (Field field :
                Manifest.permission.class.getFields()) {
            try {
                Object value = field.get(null);
                if (value instanceof String) {
                    out.add((String) value);
                }
            } catch (Exception ignored) {}
        }
        Collections.sort(out);
        return out;
    }

    public String meta() {
        StringBuilder sb = new StringBuilder();
        sb.append("package=").append(projectPackage)
                .append('\n');
        sb.append("preview=").append(previewPackage)
                .append('\n');
        sb.append("launcher=").append(launcherClass)
                .append('\n');
        sb.append("application=")
                .append(applicationClass).append('\n');
        sb.append("lib=").append(libName).append('\n');
        sb.append("theme=").append(gen.applicationTheme)
                .append('\n');
        sb.append("icon=").append(gen.iconRef)
                .append('\n');
        sb.append("iconHash=").append(iconHash)
                .append('\n');
        for (Map.Entry<String, String> e :
                gen.aliasTargets.entrySet()) {
            sb.append("alias.").append(e.getKey())
                    .append('=').append(e.getValue())
                    .append('\n');
        }
        appendStubs(sb, gen.services, "S");
        appendStubs(sb, gen.receivers, "R");
        appendStubs(sb, gen.providers, "P");
        for (Map.Entry<String, String> e :
                gen.activityThemes.entrySet()) {
            sb.append("activityTheme.")
                    .append(e.getKey()).append('=')
                    .append(e.getValue()).append('\n');
        }
        return sb.toString();
    }

    private static void appendStubs(
            StringBuilder sb,
            java.util.List<SystemPreviewManifestGen
                    .Component> components,
            String prefix) {
        for (int i = 0; i < components.size(); i++) {
            sb.append("stub.")
                    .append(components.get(i).name)
                    .append('=')
                    .append("opus.systempreview.stub.")
                    .append(prefix).append(i)
                    .append('\n');
        }
    }

    static String sha256(byte[] bytes) throws Exception {
        MessageDigest digest =
                MessageDigest.getInstance("SHA-256");
        StringBuilder sb = new StringBuilder();
        for (byte b : digest.digest(bytes)) {
            sb.append(String.format("%02x", b & 0xff));
        }
        return sb.toString();
    }
}
