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

    public final class MavenResolver {

        /**
         * Contadores pra resumir dependencias em 1-2 linhas
         * no fim, em vez de uma linha por biblioteca
         * (baixou/cache/transitiva/conflito).
         */
        public static final class Stats {
            public int downloaded;
            public long downloadedBytes;
            public int cached;
            public int bomManaged;
            public final List<String> downloadedNames =
                    new ArrayList<String>();
            public final List<String> conflicts =
                    new ArrayList<String>();
            public final Set<String> transitiveKeys =
                    new HashSet<String>();
        }

        private final Context ctx;
        private final List<String> repositories;
        private final boolean transitive;
        private final MavenSync.Log log;
        private final MavenSync.Result result;
        private final Stats stats;
        private final List<Dep> queue = new ArrayList<Dep>();
        private final Map<String, String> resolved = new HashMap<String, String>();
        private final Map<String, Dep> managed = new HashMap<String, Dep>();

        public MavenResolver(Context ctx, List<String> repositories, boolean transitive,
                 MavenSync.Log log, MavenSync.Result result,
                 Stats stats) {
            this.ctx = ctx;
            this.repositories = repositories;
            this.transitive = transitive;
            this.log = log;
            this.result = result;
            this.stats = stats;
        }

        /** BOMs (platform): versoes gerenciadas do POM. */
        public void loadPlatforms(JSONArray platforms) {
            if (platforms == null) return;
            for (int i = 0; i < platforms.length(); i++) {
                String coordinate = platforms.optString(i, "").trim();
                if (coordinate.isEmpty()) continue;
                try {
                    Dep bom = parseCoordinate(coordinate, false, 0);
                    byte[] pom = PomParser.downloadPom(
                            bom, repositories, ctx);
                    if (pom == null) {
                        if (log != null) log.line(
                                "AVISO: BOM nao baixado: " + coordinate);
                        continue;
                    }
                    PomInfo info = PomParser.parsePom(
                            pom, bom, repositories, ctx, log, 0);
                    for (Map.Entry<String, Dep> e
                            : info.managed.entrySet()) {
                        if (!managed.containsKey(e.getKey())) {
                            managed.put(e.getKey(), e.getValue());
                        }
                    }
                    if (log != null) log.line("BOM " + coordinate
                            + ": " + info.managed.size()
                            + " versao(oes) gerenciada(s)");
                } catch (Exception e) {
                    if (log != null) log.line("AVISO: BOM "
                            + coordinate + " (" + e.getMessage() + ")");
                }
            }
        }

        public void enqueueScope(JSONArray deps, boolean bundle) throws IOException {
            if (deps == null) return;
            for (int i = 0; i < deps.length(); i++) {
                String coordinate = deps.optString(i, "").trim();
                if (coordinate.isEmpty()) continue;
                Dep dep = parseCoordinate(coordinate, bundle, 0);
                if (dep.version.isEmpty()) {
                    Dep m = managed.get(dep.key());
                    if (m == null || m.version.isEmpty()) {
                        throw new IOException("Sem versao e sem BOM"
                                + " gerenciando: " + coordinate);
                    }
                    dep.version = m.version;
                    if (dep.type.isEmpty()) dep.type = m.type;
                    if (stats != null) stats.bomManaged++;
                }
                queue.add(dep);
            }
        }

        public void run() throws Exception {
            int index = 0;
            while (index < queue.size()) {
                if (result.libs.size() >= 600) {
                    if (log != null) log.line("limite de 600 bibliotecas atingido");
                    break;
                }
                Dep dep = queue.get(index++);
                String previous = resolved.get(dep.key());
                if (previous != null
                        && compareVersions(dep.version, previous) <= 0) {
                    // Pedido menor/equal ignorado: resultado
                    // final nao muda, nao vira linha de log.
                    continue;
                }
                if (previous != null && stats != null) {
                    // Maior versão vence (Gradle): sem isso uma
                    // transitiva antiga escondia recurso novo
                    // (drawerlayout 1.0.0 sem drawerLayoutStyle).
                    // Muda o resultado: entra no resumo final.
                    stats.conflicts.add(dep.artifact + " "
                            + previous + "→" + dep.version);
                }
                resolved.put(dep.key(), dep.version);
                if (dep.depth > 0 && stats != null) {
                    stats.transitiveKeys.add(dep.key());
                }
                MavenSync.Lib lib = syncDep(ctx, dep, repositories, log, stats);
                boolean replaced = false;
                if (previous != null) {
                    for (int i = 0; i < result.libs.size(); i++) {
                        String coordinate = result.libs.get(i).coordinate;
                        if (coordinate != null && coordinate.startsWith(
                                dep.key() + ":")) {
                            result.libs.set(i, lib);
                            replaced = true;
                            break;
                        }
                    }
                }
                if (!replaced) result.libs.add(lib);
                if (transitive && dep.depth < 8) {
                    for (Dep child : readTransitives(dep)) {
                        if (dep.exclusions.contains(child.key())) continue;
                        child.exclusions.addAll(dep.exclusions);
                        queue.add(child);
                    }
                }
            }
        }

        /** Comparação de versão: segmentos numéricos, depois
         *  qualificador (alpha/beta/rc < release). */
        static int compareVersions(String a, String b) {
            if (a.equals(b)) return 0;
            if (a.contains("empty-to-avoid-conflict")) return -1;
            if (b.contains("empty-to-avoid-conflict")) return 1;
            String[] pa = a.split("[.-]");
            String[] pb = b.split("[.-]");
            int length = Math.max(pa.length, pb.length);
            for (int i = 0; i < length; i++) {
                String sa = i < pa.length ? pa[i] : "0";
                String sb = i < pb.length ? pb[i] : "0";
                boolean na = sa.matches("\\d+");
                boolean nb = sb.matches("\\d+");
                if (na && nb) {
                    int cmp = Long.compare(Long.parseLong(sa),
                            Long.parseLong(sb));
                    if (cmp != 0) return cmp;
                } else if (na != nb) {
                    // 1.0 (release) > 1.0-rc1
                    return na ? 1 : -1;
                } else {
                    int cmp = qualifierRank(sa) - qualifierRank(sb);
                    if (cmp != 0) return cmp;
                    cmp = sa.compareToIgnoreCase(sb);
                    if (cmp != 0) return cmp;
                }
            }
            return 0;
        }

        private static int qualifierRank(String token) {
            String t = token.toLowerCase();
            if (t.startsWith("alpha") || t.equals("a")) return 1;
            if (t.startsWith("beta") || t.equals("b")) return 2;
            if (t.startsWith("rc") || t.startsWith("cr")) return 3;
            if (t.startsWith("snapshot")) return 4;
            return 5;
        }

        private List<Dep> readTransitives(Dep dep) {
            List<Dep> out = new ArrayList<Dep>();
            try {
                byte[] pom = PomParser.downloadPom(dep, repositories, ctx);
                if (pom == null) return out;
                PomInfo info = PomParser.parsePom(pom, dep, repositories, ctx, log, 0);
                for (Dep child : info.dependencies) {
                    child.bundle = dep.bundle;
                    child.depth = dep.depth + 1;
                    out.add(child);
                }
                // Transitivas entram no resumo final
                // (contagem), sem linha por biblioteca.
            } catch (Exception e) {
                if (log != null) {
                    log.line("  AVISO: POM de " + dep.coordinate()
                            + " não lido (" + e.getMessage() + ")");
                }
            }
            return out;
        }
    
    public static Dep parseCoordinate(String coordinate, boolean bundle, int depth)
            throws IOException {
        String[] parts = coordinate.split(":");
        if (parts.length < 2 || parts[0].trim().isEmpty()
                || parts[1].trim().isEmpty()) {
            throw new IOException("Coordenada inválida: " + coordinate
                    + " (use grupo:artefato:versão)");
        }
        Dep dep = new Dep();
        dep.group = parts[0].trim();
        dep.artifact = parts[1].trim();
        dep.version = parts.length > 2 ? parts[2].trim() : "";
        dep.classifier = parts.length > 3 ? parts[3].trim() : "";
        dep.bundle = bundle;
        dep.depth = depth;
        return dep;
    }

    public static MavenSync.Lib syncDep(Context ctx, Dep dep, List<String> repositories,
                               MavenSync.Log log) throws Exception {
        return syncDep(ctx, dep, repositories, log, null);
    }

    public static MavenSync.Lib syncDep(Context ctx, Dep dep, List<String> repositories,
                               MavenSync.Log log, Stats stats) throws Exception {
        String baseName = dep.group + "." + dep.artifact + "-" + dep.version
                + (dep.classifier.isEmpty() ? "" : "-" + dep.classifier);
        File cache = MavenSync.cacheDir(ctx);
        File jarTarget = new File(new File(cache, "jars"), baseName + ".jar");
        File aarDir = new File(new File(cache, "aar"), baseName);

        MavenSync.Lib lib = new MavenSync.Lib();
        lib.coordinate = dep.coordinate();
        lib.bundle = dep.bundle;

        if (jarTarget.isFile() && jarTarget.length() > 0) {
            lib.jar = jarTarget;
            AarSupport.fillAar(lib, aarDir);
            if (stats != null) {
                stats.cached++;
            } else if (log != null) {
                log.line("cache  " + dep.coordinate());
            }
            return lib;
        }

        String path = dep.group.replace('.', '/') + "/" + dep.artifact + "/"
                + dep.version + "/" + dep.artifact + "-" + dep.version
                + (dep.classifier.isEmpty() ? "" : "-" + dep.classifier);
        String[] extensions;
        if ("aar".equals(dep.type)) extensions = new String[]{"aar"};
        else if ("jar".equals(dep.type) || "bundle".equals(dep.type)) {
            extensions = new String[]{"jar"};
        } else {
            extensions = new String[]{"aar", "jar"};
        }
        Exception lastError = null;
        for (String repo : repositories) {
            for (String ext : extensions) {
                try {
                    byte[] bytes = MavenHttp.download(repo + path + "." + ext);
                    MavenHttp.verifySha1(repo + path + "." + ext + ".sha1", bytes,
                            dep.coordinate());
                    if ("aar".equals(ext)) {
                        File classes = AarSupport.extractAar(bytes, aarDir);
                        Files.copy(classes, jarTarget);
                        AarSupport.fillAar(lib, aarDir);
                    } else {
                        Files.writeBytes(jarTarget, bytes);
                    }
                    AarSupport.verifyJar(jarTarget, dep.coordinate());
                    lib.jar = jarTarget;
                    if (stats != null) {
                        stats.downloaded++;
                        stats.downloadedBytes += bytes.length;
                        stats.downloadedNames.add(dep.artifact);
                    } else if (log != null) {
                        log.line("baixou " + dep.coordinate() + " (" + ext + ", "
                                + Files.humanSize(bytes.length) + ")");
                    }
                    return lib;
                } catch (Exception e) {
                    lastError = e;
                }
            }
        }
        throw new IOException("Não consegui baixar " + dep.coordinate()
                + " de nenhum repositório"
                + (lastError == null ? "" : ": " + lastError.getMessage()));
    }
}
