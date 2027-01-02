package com.opus.engine;

import android.content.Context;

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

/**
 * Dependências Maven resolvidas em Java dentro da IDE.
 * libs.json: repositories, implementation, compileOnly, local.
 * Repositórios extras também no config.json do projeto; Maven
 * Central e Google Maven sempre entram. Com transitiveDeps ligado
 * (padrão), lê o POM e resolve transitivas (compile/runtime), com
 * propriedades, parent POM, dependencyManagement/BOM e exclusões.
 * Cache fica dentro do app (files/libs-cache), nunca no projeto.
 */
public final class MavenSync {

    public interface Log {
        void line(String message);
    }

    public static final class Lib {
        public String coordinate = "";
        public File jar;
        public boolean bundle = true;
        public File aarRes;
        public File aarManifest;
        public File aarAssets;
        public File aarJni;
        public String aarPackage = "";
        public final List<File> extraJars = new ArrayList<File>();
    }

    public static final class Result {
        public final List<Lib> libs = new ArrayList<Lib>();
        public final List<String> kotlinPlugins = new ArrayList<String>();
        public final List<File> kotlinPluginJars = new ArrayList<File>();
        public final List<String> repositories = new ArrayList<String>();

        public List<File> compileJars() {
            List<File> jars = new ArrayList<File>();
            for (Lib lib : libs) {
                if (lib.jar != null) jars.add(lib.jar);
                jars.addAll(lib.extraJars);
            }
            return jars;
        }

        /** compileOnly: onde moram os annotation processors. */
        public List<File> processorJars() {
            List<File> jars = new ArrayList<File>();
            for (Lib lib : libs) {
                if (lib.bundle) continue;
                if (lib.jar != null) jars.add(lib.jar);
                jars.addAll(lib.extraJars);
            }
            return jars;
        }

        public List<File> bundleJars() {
            List<File> jars = new ArrayList<File>();
            for (Lib lib : libs) {
                if (!lib.bundle) continue;
                if (lib.jar != null) jars.add(lib.jar);
                jars.addAll(lib.extraJars);
            }
            return jars;
        }

        public List<File> jniDirs() {
            List<File> dirs = new ArrayList<File>();
            for (Lib lib : libs) {
                if (lib.bundle && lib.aarJni != null && lib.aarJni.isDirectory()) {
                    dirs.add(lib.aarJni);
                }
            }
            return dirs;
        }

        public boolean hasKotlinStdlib() {
            for (Lib lib : libs) {
                if (lib.coordinate.startsWith("org.jetbrains.kotlin:kotlin-stdlib")) {
                    return true;
                }
            }
            return false;
        }
    }


    private MavenSync() {}

    public static File cacheDir(Context ctx) {
        File dir = new File(ctx.getFilesDir(), "libs-cache");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    public static Result sync(Context ctx, File appDir, ProjectConfig config,
                              Log log) throws Exception {
        Result result = new Result();
        File libsFile = new File(appDir, "libs.json");
        JSONObject json = libsFile.isFile()
                ? new JSONObject(Files.readText(libsFile)) : new JSONObject();

        List<String> repositories = result.repositories;
        if (config != null) {
            for (String repo : config.repositories) com.opus.engine.maven.MavenLocal.addRepo(repositories, repo);
        }
        JSONArray repos = json.optJSONArray("repositories");
        if (repos != null) {
            for (int i = 0; i < repos.length(); i++) {
                com.opus.engine.maven.MavenLocal.addRepo(repositories, repos.optString(i, ""));
            }
        }
        com.opus.engine.maven.MavenLocal.addRepo(repositories, "https://repo1.maven.org/maven2/");
        com.opus.engine.maven.MavenLocal.addRepo(repositories, "https://dl.google.com/dl/android/maven2/");
        // Repositorio padrao nao vira linha; extra do
        // projeto muda de onde baixa, entao aparece.
        if (log != null && repositories.size() > 2) {
            log.line("repositórios extras: "
                    + (repositories.size() - 2)
                    + " (+ Maven Central + Google)");
        }
        com.opus.engine.maven.MavenResolver.Stats pluginStats =
                new com.opus.engine.maven.MavenResolver.Stats();
        com.opus.engine.maven.MavenResolver.Stats stats =
                new com.opus.engine.maven.MavenResolver.Stats();

        JSONArray plugins = json.optJSONArray("kotlinPlugins");
        if (plugins != null) {
            for (int i = 0; i < plugins.length(); i++) {
                String coordinate = plugins.optString(i, "").trim();
                if (!coordinate.isEmpty()) {
                    result.kotlinPlugins.add(coordinate);
                }
            }
        }
        // Plugins do kotlinc sao resolvidos dinamicamente dos
        // repositorios (como o Gradle), nunca embutidos por
        // plugin: a versao vem do projeto (libs.json).
        for (String coordinate : result.kotlinPlugins) {
            com.opus.engine.maven.Dep dep =
                    com.opus.engine.maven.MavenResolver
                            .parseCoordinate(coordinate, false, 0);
            Lib lib = com.opus.engine.maven.MavenResolver.syncDep(
                    ctx, dep, repositories, log, pluginStats);
            result.kotlinPluginJars.add(lib.jar);
        }

        boolean transitive = config == null || config.transitiveDeps;

        // Cache de resolucao: libs.json + repos + libs locais
        // iguais = reaproveita a lista resolvida sem reparsear
        // POMs nem revalidar biblioteca por biblioteca.
        StringBuilder keySource = new StringBuilder();
        keySource.append(libsFile.isFile()
                ? Files.readText(libsFile) : "").append('|');
        keySource.append(repositories).append('|').append(transitive);
        File localDirEarly = new File(appDir, "libs");
        File[] earlyLocal = localDirEarly.listFiles();
        if (earlyLocal != null) {
            java.util.Arrays.sort(earlyLocal);
            for (File file : earlyLocal) {
                keySource.append('|').append(file.getName())
                        .append(':').append(file.length())
                        .append(':').append(file.lastModified());
            }
        }
        String resolvedKey = BuildCache.sha256(keySource.toString());
        File resolvedFile = new File(cacheDir(ctx),
                "resolved-" + resolvedKey + ".json");
        if (resolvedFile.isFile()) {
            try {
                org.json.JSONArray saved = new org.json.JSONArray(
                        Files.readText(resolvedFile));
                boolean valid = true;
                List<Lib> restored = new ArrayList<Lib>();
                for (int i = 0; i < saved.length(); i++) {
                    JSONObject item = saved.getJSONObject(i);
                    Lib lib = new Lib();
                    lib.coordinate = item.optString("coordinate", "");
                    lib.bundle = item.optBoolean("bundle", true);
                    String jarPath = item.optString("jar", "");
                    lib.jar = jarPath.isEmpty() ? null : new File(jarPath);
                    if (lib.jar == null || !lib.jar.isFile()) {
                        valid = false;
                        break;
                    }
                    String res = item.optString("aarRes", "");
                    lib.aarRes = res.isEmpty() ? null : new File(res);
                    String manifestPath = item.optString("aarManifest", "");
                    lib.aarManifest = manifestPath.isEmpty()
                            ? null : new File(manifestPath);
                    String jni = item.optString("aarJni", "");
                    lib.aarJni = jni.isEmpty() ? null : new File(jni);
                    lib.aarPackage = item.optString("aarPackage", "");
                    String assets = item.optString("aarAssets", "");
                    lib.aarAssets = assets.isEmpty()
                            ? null : new File(assets);
                    // Cache antigo sem assets/manifesto de AAR
                    // nao pode esconder o que a lib declara.
                    if (lib.jar != null && lib.jar.getName()
                            .equals("classes.jar")
                            && lib.aarManifest == null) {
                        valid = false;
                        break;
                    }
                    org.json.JSONArray extras =
                            item.optJSONArray("extraJars");
                    if (extras != null) {
                        for (int j = 0; j < extras.length(); j++) {
                            File extra = new File(extras.optString(j, ""));
                            if (!extra.isFile()) { valid = false; break; }
                            lib.extraJars.add(extra);
                        }
                    }
                    if (!valid) break;
                    restored.add(lib);
                }
                if (valid) {
                    result.libs.addAll(restored);
                    if (log != null) {
                        log.line("cache: " + restored.size()
                                + " biblioteca(s) reaproveitadas"
                                + (pluginStats.downloaded > 0
                                        ? " · baixou plugin Kotlin ("
                                                + Files.humanSize(
                                                        pluginStats
                                                                .downloadedBytes)
                                                + ")"
                                        : ""));
                    }
                    return result;
                }
            } catch (Exception ignored) {
            }
        }

        com.opus.engine.maven.MavenResolver resolver = new com.opus.engine.maven.MavenResolver(ctx, repositories, transitive, log, result, stats);
        resolver.loadPlatforms(json.optJSONArray("platforms"));
        // coreLibraryDesugaring: companion de configuracao do
        // D8 na mesma versao do desugar_jdk_libs declarado.
        JSONArray implementation = json.optJSONArray("implementation");
        if (implementation != null) {
            JSONArray companions = new JSONArray();
            for (int i = 0; i < implementation.length(); i++) {
                String coordinate = implementation.optString(i, "");
                String[] parts = coordinate.split(":");
                if (parts.length == 3
                        && parts[1].startsWith("desugar_jdk_libs")
                        && !parts[1].contains("configuration")) {
                    companions.put(parts[0]
                            + ":desugar_jdk_libs_configuration:"
                            + parts[2]);
                }
            }
            if (companions.length() > 0) {
                resolver.enqueueScope(companions, true);
            }
        }
        resolver.enqueueScope(implementation, true);
        resolver.enqueueScope(json.optJSONArray("compileOnly"), false);
        resolver.run();

        int localCount = 0;
        JSONArray local = json.optJSONArray("local");
        if (local != null) {
            for (int i = 0; i < local.length(); i++) {
                String entry = local.optString(i, "");
                if (entry.isEmpty()) continue;
                File source = new File(appDir, entry);
                if (!source.isFile()) {
                    throw new IOException("Biblioteca local não encontrada: " + entry);
                }
                result.libs.add(com.opus.engine.maven.MavenLocal.localLib(ctx, source,
                        "local:" + source.getName()));
                localCount++;
            }
        }
        // Libs locais da pasta app/libs: entram automaticamente,
        // sem precisar declarar no libs.json.
        File localLibsDir = new File(appDir, "libs");
        File[] folderLibs = localLibsDir.listFiles();
        if (folderLibs != null) {
            java.util.Arrays.sort(folderLibs);
            for (File file : folderLibs) {
                String name = file.getName().toLowerCase();
                if (!file.isFile()
                        || !(name.endsWith(".jar") || name.endsWith(".aar"))) {
                    continue;
                }
                boolean duplicate = false;
                for (Lib existing : result.libs) {
                    if (existing.coordinate.endsWith(":" + file.getName())
                            || existing.coordinate.endsWith("/" + file.getName())) {
                        duplicate = true;
                    }
                    try {
                        if (existing.jar != null && existing.jar.getCanonicalPath()
                                .equals(file.getCanonicalPath())) duplicate = true;
                    } catch (Exception ignored) {}
                }
                if (duplicate) continue;
                result.libs.add(com.opus.engine.maven.MavenLocal.localLib(ctx, file,
                        "local:libs/" + file.getName()));
                localCount++;
            }
        }
        if (log != null) {
            if (result.libs.isEmpty()
                    && pluginStats.downloaded == 0) {
                log.line("nenhuma dependência externa.");
            } else {
                // Uma linha de resumo (+ conflito que muda
                // versao final), nao uma por biblioteca.
                int downloaded = stats.downloaded
                        + pluginStats.downloaded;
                long downloadedBytes = stats.downloadedBytes
                        + pluginStats.downloadedBytes;
                StringBuilder summary = new StringBuilder();
                summary.append(result.libs.size())
                        .append(" biblioteca(s)");
                if (downloaded > 0) {
                    summary.append(" · baixou ")
                            .append(downloaded).append(" (")
                            .append(Files.humanSize(
                                    downloadedBytes)).append(")");
                    java.util.List<String> names =
                            new ArrayList<String>(
                                    stats.downloadedNames);
                    names.addAll(pluginStats.downloadedNames);
                    if (names.size() <= 3) {
                        summary.append(": ");
                        for (int i = 0; i < names.size(); i++) {
                            if (i > 0) summary.append(", ");
                            summary.append(names.get(i));
                        }
                    }
                }
                if (stats.cached > 0) {
                    summary.append(" · ").append(stats.cached)
                            .append(" do cache");
                }
                if (!stats.transitiveKeys.isEmpty()) {
                    summary.append(" · ")
                            .append(stats.transitiveKeys.size())
                            .append(" transitiva(s)");
                }
                if (localCount > 0) {
                    summary.append(" · ").append(localCount)
                            .append(" local(is)");
                }
                if (stats.bomManaged > 0) {
                    summary.append(" · BOM definiu ")
                            .append(stats.bomManaged)
                            .append(" versão(ões)");
                }
                log.line(summary.toString());
                if (!stats.conflicts.isEmpty()) {
                    StringBuilder conflict = new StringBuilder(
                            "conflito resolvido (maior versão): ");
                    int shownConflicts = Math.min(
                            stats.conflicts.size(), 5);
                    for (int i = 0; i < shownConflicts; i++) {
                        if (i > 0) conflict.append(" · ");
                        conflict.append(stats.conflicts.get(i));
                    }
                    if (stats.conflicts.size() > shownConflicts) {
                        conflict.append(" · +").append(
                                stats.conflicts.size()
                                        - shownConflicts);
                    }
                    log.line(conflict.toString());
                }
            }
        }
        try {
            org.json.JSONArray saved = new org.json.JSONArray();
            for (Lib lib : result.libs) {
                JSONObject item = new JSONObject();
                item.put("coordinate", lib.coordinate);
                item.put("bundle", lib.bundle);
                item.put("jar", lib.jar == null
                        ? "" : lib.jar.getAbsolutePath());
                item.put("aarRes", lib.aarRes == null
                        ? "" : lib.aarRes.getAbsolutePath());
                item.put("aarManifest", lib.aarManifest == null
                        ? "" : lib.aarManifest.getAbsolutePath());
                item.put("aarJni", lib.aarJni == null
                        ? "" : lib.aarJni.getAbsolutePath());
                item.put("aarPackage", lib.aarPackage);
                item.put("aarAssets", lib.aarAssets == null
                        ? "" : lib.aarAssets.getAbsolutePath());
                org.json.JSONArray extras = new org.json.JSONArray();
                for (File extra : lib.extraJars) {
                    extras.put(extra.getAbsolutePath());
                }
                item.put("extraJars", extras);
                saved.put(item);
            }
            Files.writeText(resolvedFile, saved.toString());
        } catch (Exception ignored) {
        }
        return result;
    }










    // ---------- POM ----------








}
