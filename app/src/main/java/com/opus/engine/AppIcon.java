package com.opus.engine;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Ícone real do aplicativo, resolvido da estrutura interna
 * do projeto — Gradle (módulo app em qualquer caminho,
 * flavors, adaptive icon) ou nativo Opus (res na raiz/app,
 * vetor XML). Só resolução de arquivos e referências, sem
 * Android: quem desenha é a tela, quem testa é fixture JVM.
 *
 * Ordem: manifesto do módulo app (dica da config, caminhos
 * conhecidos, varredura limitada) -> android:icon/roundIcon
 * -> @mipmap/@drawable nas densidades e anydpi -> adaptive
 * (background+foreground), vetor, layer-list, bitmap XML,
 * cor de values. Sem nada resolvível: NONE e a tela usa o
 * placeholder atual. Ícone real sempre, nunca aleatório.
 */
public final class AppIcon {

    public enum Kind { NONE, BITMAP, VECTOR, ADAPTIVE, LAYERS, COLOR }

    /** Uma camada do ícone: arquivo, cor ou composição. */
    public static final class Layer {
        public Kind kind = Kind.NONE;
        public File file;
        public int color;
        public boolean hasColor;
        public final List<Layer> children = new ArrayList<Layer>();

        public boolean found() {
            return kind != Kind.NONE;
        }
    }

    public static final class Result {
        public Layer root = new Layer();
        public File manifest;
        public String ref = "";
        /** Carimbo p/ cache: stat do manifesto e das camadas. */
        public String stamp = "";
        public final List<File> resRoots = new ArrayList<File>();

        public boolean found() {
            return root != null && root.found();
        }
    }

    private AppIcon() {}

    /**
     * Resolve o ícone a partir da raiz de build. appModule é
     * a dica do módulo application (config.gradleModule via
     * ProjectInfo.appDir), pode ser null.
     */
    public static Result resolve(File buildRoot, File appModule) {
        Result result = new Result();
        if (buildRoot == null || !buildRoot.isDirectory()) {
            result.stamp = "none";
            return result;
        }
        List<File> manifests = manifestCandidates(buildRoot, appModule);
        StringBuilder stamp = new StringBuilder();
        Result firstRef = null;
        for (File manifest : manifests) {
            appendStamp(stamp, manifest);
            String xml = read(manifest);
            if (xml == null) continue;
            String ref = iconRef(xml);
            if (ref == null) continue;
            List<File> roots = resRoots(buildRoot, appModule, manifest);
            Layer layer = resolveRef(ref, roots, buildRoot, 0);
            if (layer.found()) {
                result.root = layer;
                result.manifest = manifest;
                result.ref = ref;
                result.resRoots.addAll(roots);
                appendLayerStamp(stamp, layer);
                result.stamp = stamp.toString();
                return result;
            }
            if (firstRef == null) {
                firstRef = new Result();
                firstRef.manifest = manifest;
                firstRef.ref = ref;
                firstRef.resRoots.addAll(roots);
            }
        }
        // Sem referência resolvível no manifesto: nome
        // convencional no res do módulo app (template nativo
        // e clones que perderam o android:icon).
        List<File> roots = resRoots(buildRoot, appModule, null);
        for (String name : new String[]{"ic_launcher",
                "ic_launcher_round", "app_icon", "icon"}) {
            Layer layer = resolveResource("mipmap", name, roots,
                    buildRoot, 0);
            if (!layer.found()) {
                layer = resolveResource("drawable", name, roots,
                        buildRoot, 0);
            }
            if (layer.found()) {
                result.root = layer;
                result.ref = "@mipmap/" + name;
                result.resRoots.addAll(roots);
                appendLayerStamp(stamp, layer);
                result.stamp = stamp.toString();
                return result;
            }
        }
        if (firstRef != null) {
            result.manifest = firstRef.manifest;
            result.ref = firstRef.ref;
            result.resRoots.addAll(firstRef.resRoots);
        } else {
            result.resRoots.addAll(roots);
        }
        for (File root : result.resRoots) appendStamp(stamp, root);
        result.stamp = stamp.toString();
        return result;
    }

    // ---------- manifesto ----------

    private static List<File> manifestCandidates(File root,
                                                 File appModule) {
        List<File> out = new ArrayList<File>();
        Set<String> seen = new HashSet<String>();
        if (appModule != null) {
            addManifest(out, seen,
                    new File(appModule, "src/main/AndroidManifest.xml"));
            addFlavorManifests(out, seen, appModule);
            addManifest(out, seen,
                    new File(appModule, "AndroidManifest.xml"));
        }
        String[] known = {
                "app/src/main/AndroidManifest.xml",
                "src/main/AndroidManifest.xml",
                "AndroidManifest.xml",
                "app/AndroidManifest.xml"};
        for (String path : known) {
            addManifest(out, seen, new File(root, path));
        }
        // Módulo app aninhado (core/app) ou com outro nome:
        // varredura limitada, manifesto com ícone primeiro,
        // fora de teste/build. Só roda se os conhecidos não
        // resolveram? Não: a lista é curta e o chamador para
        // no primeiro que resolve; varrer é só listar nomes.
        List<File> scanned = new ArrayList<File>();
        scanManifests(root, 0, scanned);
        Collections.sort(scanned, new Comparator<File>() {
            @Override public int compare(File a, File b) {
                int da = depth(a), db = depth(b);
                if (da != db) return da - db;
                return a.getPath().compareTo(b.getPath());
            }
        });
        for (File f : scanned) addManifest(out, seen, f);
        return out;
    }

    private static int depth(File f) {
        int d = 0;
        for (File p = f.getParentFile(); p != null;
             p = p.getParentFile()) d++;
        return d;
    }

    private static void addManifest(List<File> out, Set<String> seen,
                                    File file) {
        if (file != null && file.isFile()
                && seen.add(file.getAbsolutePath())) {
            out.add(file);
        }
    }

    private static void addFlavorManifests(List<File> out,
                                           Set<String> seen,
                                           File module) {
        File src = new File(module, "src");
        File[] sets = src.listFiles();
        if (sets == null) return;
        Arrays.sort(sets);
        for (File set : sets) {
            String name = set.getName();
            if (!set.isDirectory() || "main".equals(name)
                    || "test".equals(name)
                    || "androidTest".equals(name)) continue;
            addManifest(out, seen,
                    new File(set, "AndroidManifest.xml"));
        }
    }

    private static void scanManifests(File dir, int depth,
                                      List<File> out) {
        if (depth > 4 || out.size() >= 40) return;
        File[] children = dir.listFiles();
        if (children == null) return;
        Arrays.sort(children);
        for (File child : children) {
            if (child.isFile()
                    && "AndroidManifest.xml".equals(child.getName())) {
                String path = child.getPath();
                if (!path.contains("/src/test/")
                        && !path.contains("/src/androidTest/")) {
                    out.add(child);
                }
            } else if (child.isDirectory()) {
                String name = child.getName();
                if (name.startsWith(".") || "build".equals(name)
                        || "node_modules".equals(name)
                        || "src".equals(name) && depth >= 3) {
                    // src fundo demais é fonte, não módulo novo;
                    // src raso continua (src/main do módulo).
                    if (!"src".equals(name)) continue;
                    if (depth >= 3) continue;
                }
                scanManifests(child, depth + 1, out);
            }
            if (out.size() >= 40) return;
        }
    }

    /** android:icon, senão android:roundIcon, aspas simples ou duplas. */
    static String iconRef(String manifestXml) {
        String ref = attr(manifestXml, "android:icon");
        if (ref == null) ref = attr(manifestXml, "android:roundIcon");
        if (ref == null) ref = attr(manifestXml, "icon");
        return ref;
    }

    static String attr(String xml, String name) {
        Matcher m = Pattern.compile(
                Pattern.quote(name) + "\\s*=\\s*\"([^\"]+)\"")
                .matcher(xml);
        if (m.find()) return m.group(1).trim();
        m = Pattern.compile(
                Pattern.quote(name) + "\\s*=\\s*'([^']+)'")
                .matcher(xml);
        return m.find() ? m.group(1).trim() : null;
    }

    // ---------- raízes res ----------

    private static List<File> resRoots(File root, File appModule,
                                       File manifest) {
        List<File> out = new ArrayList<File>();
        Set<String> seen = new HashSet<String>();
        if (manifest != null) {
            File parent = manifest.getParentFile();
            // .../src/main/AndroidManifest.xml -> módulo
            if (parent != null && "main".equals(parent.getName())
                    && parent.getParentFile() != null
                    && "src".equals(parent.getParentFile().getName())) {
                File module = parent.getParentFile().getParentFile();
                addModuleRes(out, seen, module);
            } else if (parent != null) {
                addRes(out, seen, new File(parent, "res"));
                addModuleRes(out, seen, parent);
            }
        }
        if (appModule != null) addModuleRes(out, seen, appModule);
        String[] known = {"app/src/main/res", "src/main/res",
                "res", "app/res"};
        for (String path : known) {
            addRes(out, seen, new File(root, path));
        }
        return out;
    }

    private static void addModuleRes(List<File> out, Set<String> seen,
                                     File module) {
        if (module == null) return;
        addRes(out, seen, new File(module, "src/main/res"));
        File src = new File(module, "src");
        File[] sets = src.listFiles();
        if (sets != null) {
            Arrays.sort(sets);
            for (File set : sets) {
                String name = set.getName();
                if (!set.isDirectory() || "main".equals(name)
                        || "test".equals(name)
                        || "androidTest".equals(name)) continue;
                addRes(out, seen, new File(set, "res"));
            }
        }
        addRes(out, seen, new File(module, "res"));
    }

    private static void addRes(List<File> out, Set<String> seen,
                               File dir) {
        if (dir != null && dir.isDirectory()
                && seen.add(dir.getAbsolutePath())) {
            out.add(dir);
        }
    }

    // ---------- referência -> camada ----------

    static Layer resolveRef(String ref, List<File> roots,
                                    File buildRoot, int depth) {
        Layer none = new Layer();
        if (ref == null || depth > 3) return none;
        ref = ref.trim();
        if (ref.startsWith("@android:")) return none;
        if (ref.startsWith("#")) {
            Integer color = AppIconDrawable.parseColor(ref);
            if (color == null) return none;
            Layer layer = new Layer();
            layer.kind = Kind.COLOR;
            layer.color = color;
            layer.hasColor = true;
            return layer;
        }
        Matcher m = Pattern.compile(
                "@(mipmap|drawable|color)/([A-Za-z0-9_.]+)")
                .matcher(ref);
        if (!m.matches()) return none;
        String type = m.group(1);
        String name = m.group(2);
        if ("color".equals(type)) {
            Integer color = AppIconDrawable.colorValue(name, roots);
            if (color == null) return none;
            Layer layer = new Layer();
            layer.kind = Kind.COLOR;
            layer.color = color;
            layer.hasColor = true;
            return layer;
        }
        return resolveResource(type, name, roots, buildRoot, depth);
    }

    private static final String[] BITMAP_DIRS = {
            "xxxhdpi", "xxhdpi"};
    private static final String[] XML_DIRS = {
            "anydpi-v26", "anydpi", "v26", "v24", ""};
    private static final String[] REST_DIRS = {
            "xhdpi", "hdpi", "mdpi", "nodpi", "ldpi", ""};
    private static final String[] BITMAP_EXT = {
            ".png", ".webp", ".jpg", ".jpeg"};

    static Layer resolveResource(String type, String name,
                                         List<File> roots,
                                         File buildRoot, int depth) {
        String other = "mipmap".equals(type) ? "drawable" : "mipmap";
        // Bitmap de alta densidade primeiro (comportamento
        // atual), depois XML (adaptive/vetor), depois o resto.
        File bitmap = findFile(roots, new String[]{type, other},
                BITMAP_DIRS, name, BITMAP_EXT);
        if (bitmap != null) return bitmapLayer(bitmap);
        File xml = findFile(roots, new String[]{type, other},
                XML_DIRS, name, new String[]{".xml"});
        if (xml != null) {
            Layer layer = AppIconDrawable.resolveXml(xml, roots, buildRoot, depth);
            if (layer.found()) return layer;
        }
        bitmap = findFile(roots, new String[]{type, other},
                REST_DIRS, name, BITMAP_EXT);
        if (bitmap != null) return bitmapLayer(bitmap);
        // Ícone pode morar no res de outro módulo (biblioteca
        // referenciada pelo manifesto do app): varredura
        // limitada atrás do arquivo pelo nome.
        File scanned = scanResource(buildRoot, name, 0);
        if (scanned != null) {
            if (scanned.getName().endsWith(".xml")) {
                return AppIconDrawable.resolveXml(scanned, roots, buildRoot, depth);
            }
            return bitmapLayer(scanned);
        }
        return new Layer();
    }

    private static Layer bitmapLayer(File file) {
        Layer layer = new Layer();
        layer.kind = Kind.BITMAP;
        layer.file = file;
        return layer;
    }

    private static File findFile(List<File> roots, String[] types,
                                 String[] densities, String name,
                                 String[] exts) {
        for (File root : roots) {
            for (String density : densities) {
                for (String type : types) {
                    String dir = density.isEmpty()
                            ? type : type + "-" + density;
                    for (String ext : exts) {
                        File f = new File(root,
                                dir + "/" + name + ext);
                        if (f.isFile()) return f;
                    }
                }
            }
        }
        return null;
    }

    private static File scanResource(File dir, String name, int depth) {
        if (dir == null || depth > 7) return null;
        File[] children = dir.listFiles();
        if (children == null) return null;
        Arrays.sort(children);
        File best = null;
        int bestScore = -1;
        for (File child : children) {
            if (child.isDirectory()) {
                String n = child.getName();
                if (n.startsWith(".") || "build".equals(n)
                        || "node_modules".equals(n)) continue;
                File found = scanResource(child, name, depth + 1);
                if (found != null) {
                    int score = densityScore(found);
                    if (score > bestScore) {
                        bestScore = score;
                        best = found;
                    }
                }
            } else if (isResourceFile(child, name)) {
                int score = densityScore(child);
                if (score > bestScore) {
                    bestScore = score;
                    best = child;
                }
            }
        }
        return best;
    }

    private static boolean isResourceFile(File file, String name) {
        String fileName = file.getName();
        int dot = fileName.lastIndexOf('.');
        if (dot < 0 || !name.equals(fileName.substring(0, dot))) {
            return false;
        }
        File parent = file.getParentFile();
        if (parent == null) return false;
        String dir = parent.getName();
        return dir.startsWith("mipmap") || dir.startsWith("drawable");
    }

    private static int densityScore(File file) {
        String path = file.getPath();
        if (path.endsWith(".xml")) return 50;
        if (path.contains("xxxhdpi")) return 60;
        if (path.contains("xxhdpi")) return 55;
        if (path.contains("xhdpi")) return 40;
        if (path.contains("hdpi")) return 30;
        if (path.contains("mdpi")) return 20;
        return 10;
    }

    /** @color/nome nos values dos res conhecidos. */
    public static Integer colorValue(String name, List<File> roots) {
        return AppIconDrawable.colorValue(name, roots);
    }

    /** #RGB, #ARGB, #RRGGBB, #AARRGGBB -> ARGB. */
    public static Integer parseColor(String hex) {
        return AppIconDrawable.parseColor(hex);
    }

    static String rootTag(String xml) {
        Matcher m = Pattern.compile(
                "<([A-Za-z][A-Za-z0-9_-]*)[\\s>]").matcher(xml);
        while (m.find()) {
            String tag = m.group(1);
            if (!"xml".equals(tag)) return tag;
        }
        return "";
    }

    // ---------- util ----------

    static String read(File file) {
        try {
            byte[] bytes = java.nio.file.Files.readAllBytes(
                    file.toPath());
            if (bytes.length > 512 * 1024) return null;
            return new String(bytes, "UTF-8");
        } catch (Exception e) {
            return null;
        }
    }

    private static void appendLayerStamp(StringBuilder stamp,
                                         Layer layer) {
        if (layer == null) return;
        if (layer.file != null) appendStamp(stamp, layer.file);
        if (layer.hasColor) {
            stamp.append("color=").append(layer.color).append(';');
        }
        for (Layer child : layer.children) {
            appendLayerStamp(stamp, child);
        }
    }

    private static void appendStamp(StringBuilder stamp, File file) {
        stamp.append(file.getPath()).append('=')
                .append(file.lastModified()).append(':')
                .append(file.length()).append(';');
    }
}
