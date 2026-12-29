package com.opus.engine.buildgradler;

import com.opus.engine.Files;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;


/**
 * Coleta dos arquivos onde o projeto declara versao:
 * quais entram, ordem deterministica por prioridade e
 * leitura sem comentario (GradleSourceText). Wrapper/
 * criterio de JVM: GradleWrapper. Interpretar o
 * conteudo: GradleAgpDetect/GradleSdkDetect.
 */
final class GradleProjectFiles {

    private GradleProjectFiles() {}

    /** Um arquivo de declaracao ja lido e sem comentario. */
    static final class Source {
        final File file;
        final String rel;
        final String text;
        final int rank;

        Source(File file, String rel, String text) {
            this.file = file;
            this.rel = rel;
            this.text = text;
            this.rank = rankOf(rel);
        }
    }

    /**
     * Arquivos onde o projeto declara versoes: build e
     * settings, catalogo (inclusive o de nome proprio
     * apontado no settings), scripts irmaos *.gradle
     * (versions.gradle, dependencies.gradle...),
     * gradle.properties e fontes de buildSrc/build-logic
     * (Versions.kt, plugin de convencao) ate 7 niveis --
     * modulo aninhado e build-logic/convention/src/main/
     * kotlin moram mais fundo que os 3 niveis antigos.
     * Fora: saida (build/, out/, target/), ocultos,
     * node_modules e src/ comum (fixture de teste com
     * build.gradle falso nao declara versao do projeto;
     * src de buildSrc/build-logic entra). Ordem
     * deterministica: prioridade da declaracao, depois
     * caminho -- listFiles nao garante ordem e a
     * primeira declaracao encontrada nao pode depender
     * do filesystem.
     */
    static void collectBuildFiles(File dir,
            List<File> found, int depth) {
        if (dir == null || found == null) return;
        List<File> all = new ArrayList<File>();
        List<String> rels = new ArrayList<String>();
        collect(dir, "", depth, all, rels,
                new HashSet<String>());
        addSettingsCatalogs(dir, all, rels);
        List<Source> order = new ArrayList<Source>();
        for (int i = 0; i < all.size(); i++) {
            order.add(new Source(all.get(i), rels.get(i), ""));
        }
        sortByRank(order);
        for (Source source : order) found.add(source.file);
    }

    /** Fontes do projeto, lidas, sem comentario, ordenadas. */
    static List<Source> sources(File projectDir) {
        List<File> builds = new ArrayList<File>();
        collectBuildFiles(projectDir, builds, 0);
        return sources(builds, projectDir);
    }

    /** Fontes de uma lista ja coletada (rel pela raiz). */
    static List<Source> sources(List<File> builds,
            File root) {
        List<Source> out = new ArrayList<Source>();
        if (builds == null) return out;
        String rootPath = root == null ? null
                : root.getAbsolutePath();
        for (File build : builds) {
            String text = readQuiet(build);
            if (text == null) continue;
            String rel = build.getName();
            if (rootPath != null && build.getAbsolutePath()
                    .startsWith(rootPath + File.separator)) {
                rel = build.getAbsolutePath().substring(
                        rootPath.length() + 1)
                        .replace(File.separatorChar, '/');
            }
            out.add(new Source(build, rel,
                    GradleSourceText.stripComments(text, build.getName())));
        }
        sortByRank(out);
        return out;
    }

    private static void sortByRank(List<Source> sources) {
        java.util.Collections.sort(sources,
                new Comparator<Source>() {
                    @Override
                    public int compare(Source a, Source b) {
                        if (a.rank != b.rank) {
                            return a.rank < b.rank ? -1 : 1;
                        }
                        return a.rel.compareTo(b.rel);
                    }
                });
    }

    /**
     * Prioridade da declaracao: settings (pluginManagement)
     * manda, depois build da raiz, catalogo, script irmao
     * da raiz, gradle.properties, buildSrc/build-logic e
     * por fim modulo. Vale pra primeira declaracao
     * encontrada (AGP/build-tools); compileSdk usa o
     * maior declarado e nao depende da ordem.
     */
    private static int rankOf(String rel) {
        String name = rel.substring(rel.lastIndexOf('/') + 1);
        boolean root = rel.indexOf('/') < 0;
        if (name.startsWith("settings.gradle")) return 0;
        if (root && name.startsWith("build.gradle")) return 1;
        if (name.endsWith(".toml")) return 2;
        if (root && (name.endsWith(".gradle")
                || name.endsWith(".gradle.kts"))) return 3;
        if (name.equals("gradle.properties")) return 4;
        if (hasSegment(rel, "buildSrc")
                || hasSegment(rel, "build-logic")) return 5;
        if (name.startsWith("build.gradle")) return 6;
        return 7;
    }

    private static boolean hasSegment(String rel,
            String segment) {
        for (String part : rel.split("/")) {
            if (part.equals(segment)) return true;
        }
        return false;
    }

    private static void collect(File dir, String rel,
            int depth, List<File> found, List<String> rels,
            Set<String> visitedDirs) {
        if (depth > 7 || dir == null) return;
        try {
            // Symlink de pasta nao vira recursao infinita.
            if (!visitedDirs.add(dir.getCanonicalPath())) {
                return;
            }
        } catch (Exception ignored) {
        }
        File[] children = dir.listFiles();
        if (children == null) return;
        Arrays.sort(children, new Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                return a.getName().compareTo(b.getName());
            }
        });
        for (File child : children) {
            String name = child.getName();
            String childRel = rel.isEmpty() ? name
                    : rel + "/" + name;
            if (child.isDirectory()) {
                if (isPrunedDir(name, childRel)) continue;
                collect(child, childRel, depth + 1, found,
                        rels, visitedDirs);
            } else if (isDeclarationFile(name, childRel)) {
                found.add(child);
                rels.add(childRel);
            }
        }
    }

    private static boolean isPrunedDir(String name,
            String rel) {
        if (name.startsWith(".")) return true;
        if (name.equals("build") || name.equals("out")
                || name.equals("target")
                || name.equals("node_modules")
                || name.equals("intermediates")) {
            return true;
        }
        // src/ comum e codigo do app (e fixture); o de
        // buildSrc/build-logic declara versao de verdade.
        return name.equals("src")
                && !hasSegment(rel, "buildSrc")
                && !hasSegment(rel, "build-logic");
    }

    private static boolean isDeclarationFile(String name,
            String rel) {
        if (name.endsWith(".gradle")
                || name.endsWith(".gradle.kts")
                || name.endsWith(".versions.toml")
                || name.equals("gradle.properties")) {
            return true;
        }
        // Catalogo de nome proprio mora em gradle/*.toml.
        if (name.endsWith(".toml")
                && hasSegment(rel, "gradle")) {
            return true;
        }
        // Versions.kt/Dependencies.java do buildSrc e do
        // build-logic: constante de versao de verdade.
        return (name.endsWith(".kt") || name.endsWith(".java"))
                && (hasSegment(rel, "buildSrc")
                        || hasSegment(rel, "build-logic"));
    }

    /**
     * Catalogo apontado no settings com nome/caminho
     * proprio (versionCatalogs { from(files("...toml")) }):
     * o arquivo declarado entra mesmo fora de gradle/.
     */
    private static void addSettingsCatalogs(File root,
            List<File> found, List<String> rels) {
        Pattern from = Pattern.compile(
                "from\\s*\\(\\s*files\\s*\\(\\s*[\"']"
                + "([^\"]+\\.toml)[\"']");
        int count = found.size();
        for (int i = 0; i < count; i++) {
            if (!found.get(i).getName()
                    .startsWith("settings.gradle")) {
                continue;
            }
            String text = readQuiet(found.get(i));
            if (text == null) continue;
            Matcher matcher = from.matcher(text);
            while (matcher.find()) {
                File catalog = new File(
                        found.get(i).getParentFile(),
                        matcher.group(1));
                if (!catalog.isFile()) continue;
                boolean already = false;
                for (File existing : found) {
                    if (existing.getAbsolutePath().equals(
                            catalog.getAbsolutePath())) {
                        already = true;
                        break;
                    }
                }
                if (!already) {
                    found.add(catalog);
                    rels.add(matcher.group(1));
                }
            }
        }
    }

    static String readQuiet(File file) {
        try {
            return Files.readText(file);
        } catch (Exception e) {
            return null;
        }
    }


}
