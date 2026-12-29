package com.opus.engine;

import android.content.Context;
import android.os.Build;
import android.os.Environment;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Projetos locais da IDE.
 * A pasta root dos códigos-fonte é configurável (Configurações >
 * Pasta de projetos) e fica no storage, para o usuário editar por
 * fora também. Padrão: /storage/emulated/0/OpusProjects/aplications.
 * Sem "acesso a todos os arquivos", usa a pasta interna do app.
 *
 * Arquivos de execução (build, cache, logs, APK) NUNCA ficam dentro
 * do projeto no storage: vão para a pasta privada do app
 * (files/builds/<projeto>), para não quebrar a compilação.
 */
public final class ProjectManager {

    /** Fonte unica: uma instancia de ProjectInfo por projeto. */
    private static final java.util.Map<String, Models.ProjectInfo>
            CACHE = new java.util.HashMap<String, Models.ProjectInfo>();

    private ProjectManager() {}

    /** Pasta interna do app (fallback sem acesso ao storage). */
    public static File internalProjectsRoot(Context ctx) {
        File base = ctx.getExternalFilesDir(null);
        if (base == null) base = ctx.getFilesDir();
        File root = new File(base, "projects");
        if (!root.exists()) root.mkdirs();
        return root;
    }

    public static File externalOpusRoot() {
        return new File(Environment.getExternalStorageDirectory(),
                "OpusProjects/aplications");
    }

    /** Pasta root configurada pelo usuário (ou o padrão no storage). */
    public static File configuredRoot(Context ctx) {
        String path = Prefs.projectsRootPath(ctx);
        if (path != null && !path.trim().isEmpty()) return new File(path.trim());
        return externalOpusRoot();
    }

    /**
     * Pasta root efetiva para criar/listar projetos: a configurada
     * no storage quando há acesso a todos os arquivos, senão a
     * pasta interna do app.
     */
    public static File projectsRoot(Context ctx) {
        if (hasAllFilesAccess()) {
            File root = configuredRoot(ctx);
            if (!root.exists()) root.mkdirs();
            if (root.isDirectory()) return root;
        }
        return internalProjectsRoot(ctx);
    }

    public static boolean usingStorageRoot(Context ctx) {
        return hasAllFilesAccess() && configuredRoot(ctx).isDirectory();
    }

    /**
     * Pasta de trabalho/execução do projeto, dentro do próprio app:
     * build, cache, logs e APK gerado ficam aqui, nunca no storage.
     */
    public static File projectWorkDir(Context ctx, File projectDir) {
        String key = sanitizeFolder(projectDir.getName()) + "-"
                + Integer.toHexString(projectDir.getAbsolutePath().hashCode());
        File dir = new File(new File(ctx.getFilesDir(), "builds"), key);
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    public static File projectOutputsDir(Context ctx, File projectDir) {
        File dir = new File(projectWorkDir(ctx, projectDir), "outputs");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    public static boolean hasAllFilesAccess() {
        if (Build.VERSION.SDK_INT < 30) return true;
        return Environment.isExternalStorageManager();
    }

    /** Projeto coletado, para a lista carregar aos poucos. */
    public interface ProjectListener {
        void onProject(Models.ProjectInfo project);
    }

    public static List<Models.ProjectInfo> listProjects(Context ctx) {
        return listProjects(ctx, null);
    }

    /**
     * Como listProjects(ctx), chamando o listener por
     * projeto conforme ele e coletado (antes da ordenacao
     * final), para a UI mostrar a lista incrementalmente.
     * Chamado na thread de quem lista.
     */
    public static List<Models.ProjectInfo> listProjects(
            Context ctx, ProjectListener listener) {
        List<Models.ProjectInfo> out = new ArrayList<Models.ProjectInfo>();
        // Canonical ja coletado, compartilhado entre as
        // roots: dedupe O(1) por filho, sem revarrer a
        // lista nem recalcular canonical de quem ja entrou.
        Set<String> seen = new HashSet<String>();
        // Root configurada no storage (códigos-fonte editáveis por fora)
        // + pasta interna do app, sem duplicar.
        if (hasAllFilesAccess()) {
            File root = configuredRoot(ctx);
            if (!root.exists()) root.mkdirs();
            if (root.isDirectory()) {
                collect(ctx, root, true, out, listener, seen);
            }
        }
        collect(ctx, internalProjectsRoot(ctx), false, out,
                listener, seen);
        Collections.sort(out, new Comparator<Models.ProjectInfo>() {
            @Override public int compare(Models.ProjectInfo a, Models.ProjectInfo b) {
                return a.config.name.compareToIgnoreCase(b.config.name);
            }
        });
        return out;
    }

    private static void collect(Context ctx, File root, boolean external,
            List<Models.ProjectInfo> out, ProjectListener listener,
            Set<String> seen) {
        File[] children = root.listFiles();
        if (children == null) return;
        for (File child : children) {
            try {
            if (!child.isDirectory() || child.getName().startsWith(".")) continue;
            // Canonical uma vez por filho: dedupe entre as
            // roots antes de qualquer deteccao cara
            // (findGradleRoot/detectConfig) e chave do cache.
            String key = child.getCanonicalPath();
            if (seen.contains(key)) continue;
            // Gradle na raiz ou monorepo de subprojetos
            // Gradle independentes (sem settings na raiz).
            boolean gradleStructure =
                    GithubImport.findGradleRoot(child) != null;
            boolean looksProject = new File(child, "config.json").isFile()
                    || new File(child, "app/src/main/AndroidManifest.xml").isFile()
                    || new File(child, "src/main/AndroidManifest.xml").isFile()
                    || gradleStructure;
            if (!looksProject) {
                // Mesma pasta na outra root: nao redetectar.
                seen.add(key);
                continue;
            }
            // Pasta Gradle (clonada/baixada) lista como projeto
            // Gradle na estrutura nativa dela, sem conversao:
            // detectConfig so cria o config.json se faltar (e
            // repara flag/raiz se o config diz o contrario da
            // estrutura, ex.: monorepo clonado como nativo).
            ProjectConfig config = gradleStructure
                    ? GithubImport.detectConfig(child, child.getName())
                    : ProjectConfig.load(child);
            if (config.name == null || config.name.isEmpty()) config.name = child.getName();
            if (config.packageName == null || config.packageName.isEmpty()) {
                config.packageName = packageFromManifest(
                        config.gradle
                                ? config.gradleRootDir(child)
                                : child);
            }
            if (config.id == null || config.id.isEmpty()) config.id = child.getName();
            Models.ProjectInfo info = CACHE.get(key);
            if (info == null
                    || info.external != external
                    || info.config.gradle != config.gradle
                    || info.config.pinned != config.pinned
                    || info.config.archived != config.archived
                    || !sameText(info.config.gradleRoot,
                            config.gradleRoot)
                    || !sameText(info.config.gradleModule,
                            config.gradleModule)
                    || !sameText(info.config.name, config.name)
                    || !sameText(info.config.packageName,
                            config.packageName)) {
                // Pasta reaproveitada (ex.: apagou e clonou
                // de novo): nao serve config velha do cache.
                info = new Models.ProjectInfo(child, config, external);
                CACHE.put(key, info);
            }
            seen.add(key);
            out.add(info);
            if (listener != null) {
                try {
                    listener.onProject(info);
                } catch (Throwable ignored) {}
            }
            } catch (Throwable ignored) {
                // Um projeto quebrado não pode derrubar a lista inteira.
            }
        }
    }

    private static boolean sameText(String a, String b) {
        return a == null ? b == null : a.equals(b);
    }

    public static String packageFromManifest(File projectDir) {
        File[] candidates = {
                new File(projectDir, "app/src/main/AndroidManifest.xml"),
                new File(projectDir, "src/main/AndroidManifest.xml"),
        };
        for (File manifest : candidates) {
            if (!manifest.isFile()) continue;
            try {
                String text = Files.readText(manifest);
                java.util.regex.Matcher m = java.util.regex.Pattern
                        .compile("package\\s*=\\s*\"([\\w.]+)\"").matcher(text);
                if (m.find()) return m.group(1);
            } catch (Exception ignored) {}
        }
        return "";
    }

    public static Models.ProjectInfo createProject(Context ctx, ProjectConfig config)
            throws IOException {
        validate(config);
        File root = projectsRoot(ctx);
        String folder = sanitizeFolder(config.name);
        File dir = new File(root, folder);
        int suffix = 2;
        while (dir.exists()) {
            dir = new File(root, folder + "_" + suffix);
            suffix++;
        }
        if (!dir.mkdirs()) throw new IOException("Não consegui criar a pasta do projeto");
        config.id = dir.getName();
        Templates.init(ctx);
        Templates.createProject(dir, config);
        return new Models.ProjectInfo(dir, config, usingStorageRoot(ctx));
    }

    public static void validate(ProjectConfig config) throws IOException {
        if (config.name == null || config.name.trim().isEmpty()) {
            throw new IOException("Dê um nome ao projeto");
        }
        if (config.packageName == null
                || !config.packageName.matches("[a-zA-Z][\\w]*(\\.[a-zA-Z][\\w]*)+")) {
            throw new IOException("Pacote inválido. Ex.: com.exemplo.meuapp");
        }
        if (config.versionCode < 1) config.versionCode = 1;
        if (config.versionName == null || config.versionName.trim().isEmpty()) {
            config.versionName = "1.0";
        }
        if (config.minSdk < 21) config.minSdk = 21;
        if (config.targetSdk < config.minSdk) config.targetSdk = config.minSdk;
    }

    public static String sanitizeFolder(String name) {
        String folder = name.trim().replaceAll("[^\\p{L}\\p{N}]+", "_")
                .replaceAll("^_+|_+$", "");
        return folder.isEmpty() ? "Projeto" : folder;
    }

    /** Pasta de restauracao: irma de applications/, so zips de fonte. */
    public static File trashDir(File projectDir) {
        File apps = projectDir.getParentFile();
        return apps == null ? new File("restauracao")
                : trashDirForRoot(apps);
    }

    /** Restauracao de uma root de projetos: pasta irma da root. */
    private static File trashDirForRoot(File root) {
        File parent = root.getParentFile();
        return new File(parent != null ? parent : root,
                "restauracao");
    }

    /** Progresso real da exclusao (zip de backup): 0..100. */
    public interface DeleteProgress {
        void onProgress(int percent);
    }

    private static boolean trashSkip(String name) {
        return "build".equals(name) || ".gradle".equals(name)
                || ".git".equals(name) || ".idea".equals(name)
                || "outputs".equals(name) || ".cxx".equals(name)
                || name.endsWith(".apk") || name.endsWith(".aab")
                || name.endsWith(".jar") || name.endsWith(".aar")
                || name.endsWith(".dex") || name.endsWith(".class");
    }

    /** Arquivo maior que isto nao entra no zip de fonte. */
    private static final long TRASH_MAX_FILE =
            20L * 1024 * 1024;

    /** Totais do zip: long[]{bytes, arquivos} que vao entrar. */
    private static void trashTotals(File dir, long[] totals,
            Set<String> visited) {
        try {
            if (!visited.add(dir.getCanonicalPath())) return;
        } catch (Throwable ignored) {
            return;
        }
        File[] kids = dir.listFiles();
        if (kids == null) return;
        for (File kid : kids) {
            if (trashSkip(kid.getName())) continue;
            if (kid.isDirectory()) {
                trashTotals(kid, totals, visited);
            } else if (kid.length() <= TRASH_MAX_FILE) {
                totals[0] += kid.length();
                totals[1]++;
            }
        }
    }

    private static void reportDeleteProgress(
            DeleteProgress progress, long[] totals, long[] done,
            int[] lastPercent) {
        if (progress == null) return;
        // Bytes quando ha bytes; arquivos quando so ha
        // arquivos vazios. Percentual so sobe, sem repetir.
        long total = totals[0] > 0 ? totals[0] : totals[1];
        long finished = totals[0] > 0 ? done[0] : done[1];
        int percent = total <= 0 ? 100 : (int) Math.min(100,
                finished * 100 / total);
        if (percent <= lastPercent[0]) return;
        lastPercent[0] = percent;
        try {
            progress.onProgress(percent);
        } catch (Throwable ignored) {}
    }

    private static void trashZip(File root, File dir,
            java.util.zip.ZipOutputStream zos, long[] totals,
            long[] done, Set<String> visited,
            DeleteProgress progress, int[] lastPercent)
            throws Exception {
        try {
            if (!visited.add(dir.getCanonicalPath())) return;
        } catch (Throwable ignored) {
            return;
        }
        File[] kids = dir.listFiles();
        if (kids == null) return;
        byte[] buf = new byte[65536];
        for (File kid : kids) {
            if (trashSkip(kid.getName())) continue;
            if (kid.isDirectory()) {
                trashZip(root, kid, zos, totals, done, visited,
                        progress, lastPercent);
            } else if (kid.length() <= TRASH_MAX_FILE) {
                String rel = root.toURI().relativize(
                        kid.toURI()).getPath();
                zos.putNextEntry(new java.util.zip.ZipEntry(rel));
                java.io.FileInputStream in =
                        new java.io.FileInputStream(kid);
                try {
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        zos.write(buf, 0, n);
                        done[0] += n;
                        reportDeleteProgress(progress, totals,
                                done, lastPercent);
                    }
                } finally {
                    in.close();
                }
                zos.closeEntry();
                done[1]++;
                reportDeleteProgress(progress, totals, done,
                        lastPercent);
            }
        }
    }

    private static void sortBackupsNewestFirst(
            java.util.List<File> zips) {
        java.util.Collections.sort(zips,
                new java.util.Comparator<File>() {
            @Override public int compare(File a, File b) {
                int byTime = Long.compare(b.lastModified(),
                        a.lastModified());
                return byTime != 0 ? byTime
                        : a.getName().compareToIgnoreCase(
                                b.getName());
            }
        });
    }

    public static java.util.List<File> trashList(File anyProjectDir) {
        java.util.List<File> out = new java.util.ArrayList<File>();
        File[] zips = trashDir(anyProjectDir).listFiles();
        if (zips != null) {
            for (File z : zips) {
                if (z.isFile() && z.getName().endsWith(".zip")) {
                    out.add(z);
                }
            }
        }
        sortBackupsNewestFirst(out);
        return out;
    }

    /**
     * Zips de restauracao das roots relevantes (configurada
     * no storage + interna do app), sem duplicar o mesmo
     * zip, mais novo primeiro.
     */
    public static List<File> backupList(Context ctx) {
        List<File> out = new ArrayList<File>();
        Set<String> seen = new HashSet<String>();
        addBackups(trashDirForRoot(configuredRoot(ctx)), out,
                seen);
        addBackups(trashDirForRoot(internalProjectsRoot(ctx)),
                out, seen);
        sortBackupsNewestFirst(out);
        return out;
    }

    private static void addBackups(File dir, List<File> out,
            Set<String> seen) {
        File[] zips = dir.listFiles();
        if (zips == null) return;
        for (File zip : zips) {
            if (!zip.isFile() || !zip.getName()
                    .toLowerCase(Locale.US).endsWith(".zip")) {
                continue;
            }
            String key;
            try {
                key = zip.getCanonicalPath();
            } catch (IOException e) {
                key = zip.getAbsolutePath();
            }
            if (seen.add(key)) out.add(zip);
        }
    }

    public static File trashRestore(File zip, File appsDir)
            throws Exception {
        String name = zip.getName();
        if (name.toLowerCase(Locale.US).endsWith(".zip")) {
            name = name.substring(0, name.length() - 4);
        }
        name = name.replaceFirst("-\\d+$", "");
        if (name.isEmpty()) name = "Projeto";
        File dest = new File(appsDir, name);
        int i = 2;
        while (dest.exists()) dest = new File(appsDir, name + "-" + i++);
        if (!dest.mkdirs() && !dest.isDirectory()) {
            throw new IOException(
                    "Nao consegui criar a pasta do projeto");
        }
        String destCanonical = dest.getCanonicalPath();
        java.util.zip.ZipInputStream zis = new java.util.zip
                .ZipInputStream(new java.io.FileInputStream(zip));
        try {
            java.util.zip.ZipEntry e;
            byte[] buf = new byte[65536];
            while ((e = zis.getNextEntry()) != null) {
                File out = new File(dest, e.getName());
                String outCanonical = out.getCanonicalPath();
                if (!outCanonical.equals(destCanonical)
                        && !outCanonical.startsWith(
                                destCanonical + File.separator)) {
                    continue;
                }
                if (e.isDirectory()) {
                    out.mkdirs();
                    continue;
                }
                File parent = out.getParentFile();
                if (parent != null) parent.mkdirs();
                java.io.FileOutputStream fos =
                        new java.io.FileOutputStream(out);
                try {
                    int n;
                    while ((n = zis.read(buf)) > 0) {
                        fos.write(buf, 0, n);
                    }
                } finally {
                    fos.close();
                }
            }
        } finally {
            zis.close();
        }
        return dest;
    }

    /**
     * Restaura o zip para a root efetiva de projetos
     * (projectsRoot), apaga o zip apos o sucesso e retorna
     * a pasta restaurada. Se falhar, o zip fica.
     */
    public static File backupRestore(Context ctx, File zip)
            throws Exception {
        File dest = trashRestore(zip, projectsRoot(ctx));
        try {
            CACHE.remove(dest.getCanonicalPath());
        } catch (Throwable ignored) {}
        zip.delete();
        return dest;
    }

    /** Apaga o zip de backup de vez. */
    public static boolean backupDelete(File zip) {
        return zip != null && zip.isFile()
                && zip.getName().toLowerCase(Locale.US)
                        .endsWith(".zip")
                && zip.delete();
    }

    public static void deleteProject(Context ctx, Models.ProjectInfo project) {
        deleteProject(ctx, project, null);
    }

    /**
     * Exclui o projeto movendo a fonte para um zip na pasta
     * de restauracao, com progresso real (bytes/arquivos,
     * 0..100), e depois apaga projeto + pasta de trabalho.
     * Retorna o zip de backup, ou null se o zip falhar
     * (o projeto e apagado mesmo assim).
     */
    public static File deleteProject(Context ctx,
            Models.ProjectInfo project, DeleteProgress progress) {
        try {
            CACHE.remove(project.dir.getCanonicalPath());
        } catch (Throwable ignored) {}
        File zip = null;
        File target = null;
        int[] lastPercent = new int[]{-1};
        if (progress != null) {
            lastPercent[0] = 0;
            try {
                progress.onProgress(0);
            } catch (Throwable ignored) {}
        }
        try {
            long[] totals = new long[2];
            long[] done = new long[2];
            trashTotals(project.dir, totals,
                    new HashSet<String>());
            File dir = trashDir(project.dir);
            dir.mkdirs();
            target = new File(dir, project.dir.getName()
                    + "-" + System.currentTimeMillis() + ".zip");
            java.util.zip.ZipOutputStream zos = new java.util.zip
                    .ZipOutputStream(
                            new java.io.FileOutputStream(target));
            try {
                trashZip(project.dir, project.dir, zos, totals,
                        done, new HashSet<String>(), progress,
                        lastPercent);
            } finally {
                zos.close();
            }
            zip = target;
        } catch (Throwable ignored) {
            // Zip parcial nao vira backup.
            if (target != null) {
                try {
                    target.delete();
                } catch (Throwable ignored2) {}
            }
            zip = null;
        }
        Files.deleteRecursive(project.dir);
        if (ctx != null) {
            Files.deleteRecursive(projectWorkDir(ctx, project.dir));
        }
        if (progress != null && lastPercent[0] < 100) {
            lastPercent[0] = 100;
            try {
                progress.onProgress(100);
            } catch (Throwable ignored) {}
        }
        return zip;
    }

    public static void saveConfig(Models.ProjectInfo project) {
        project.config.save(project.dir);
    }

    /** Arquivos do projeto (sem build/), para a lista e a pesquisa. */
    public static List<Models.FileEntry> listFiles(Models.ProjectInfo project,
                                                   boolean showHidden) {
        List<Models.FileEntry> out = new ArrayList<Models.FileEntry>();
        collectFiles(project.dir, project.dir, showHidden, out, 0,
                new HashSet<String>());
        Collections.sort(out, new Comparator<Models.FileEntry>() {
            @Override public int compare(Models.FileEntry a, Models.FileEntry b) {
                if (a.directory != b.directory) return a.directory ? -1 : 1;
                return a.relativePath.compareToIgnoreCase(b.relativePath);
            }
        });
        return out;
    }

    private static void collectFiles(File root, File dir, boolean showHidden,
                                     List<Models.FileEntry> out, int depth,
                                     Set<String> visited) {
        if (depth > 64) return;
        try {
            if (!visited.add(dir.getCanonicalPath())) return;
        } catch (Throwable ignored) {
            return;
        }
        File[] children = dir.listFiles();
        if (children == null) return;
        for (File child : children) {
            String name = child.getName();
            if (!showHidden && name.startsWith(".")) continue;
            String relative = relativePath(root, child);
            if (relative.equals("app/build") || relative.equals("build")
                    || relative.startsWith("app/build/") || relative.startsWith("build/")) {
                continue;
            }
            out.add(new Models.FileEntry(child, relative));
            if (child.isDirectory()) {
                collectFiles(root, child, showHidden, out, depth + 1, visited);
            }
        }
    }

    public static String relativePath(File root, File file) {
        try {
            String rootPath = root.getCanonicalPath();
            String filePath = file.getCanonicalPath();
            if (filePath.startsWith(rootPath + File.separator)) {
                return filePath.substring(rootPath.length() + 1)
                        .replace(File.separatorChar, '/');
            }
        } catch (IOException ignored) {}
        return file.getName();
    }

    /** Garante que o arquivo está dentro do projeto (sem ../ escapando). */
    public static File resolveInside(File projectDir, String relativePath) throws IOException {
        File target = new File(projectDir, relativePath);
        String root = projectDir.getCanonicalPath();
        String path = target.getCanonicalPath();
        if (!path.equals(root) && !path.startsWith(root + File.separator)) {
            throw new IOException("Caminho fora do projeto");
        }
        return target;
    }

    public static boolean isTextFile(File file) {
        String name = file.getName().toLowerCase(Locale.US);
        String[] exts = {".java", ".kt", ".kts", ".xml", ".json", ".md", ".txt",
                ".properties", ".gradle", ".gitignore", ".yml", ".yaml", ".html",
                ".css", ".js", ".ts", ".sh", ".pro", ".cfg", ".ini", ".csv",
                ".c", ".h", ".cpp", ".cc", ".cxx", ".c++", ".cp",
                ".hpp", ".hh", ".hxx", ".h++", ".ipp", ".inl", ".tpp",
                ".cu", ".cuh", ".cmake"};
        for (String ext : exts) if (name.endsWith(ext)) return true;
        return name.equals("libs.json") || name.equals("config.json");
    }

    public static String languageOf(File file) {
        String name = file.getName().toLowerCase(Locale.US);
        if (name.endsWith(".java")) return "Java";
        if (name.endsWith(".kt")) return "Kotlin";
        if (name.endsWith(".xml")) return "XML";
        if (name.endsWith(".json")) return "JSON";
        if (name.endsWith(".cpp") || name.endsWith(".cc")
                || name.endsWith(".cxx") || name.endsWith(".c++")
                || name.endsWith(".cp") || name.endsWith(".hpp")
                || name.endsWith(".hh") || name.endsWith(".hxx")
                || name.endsWith(".h++") || name.endsWith(".ipp")
                || name.endsWith(".inl") || name.endsWith(".tpp")
                || name.endsWith(".cu") || name.endsWith(".cuh")) {
            return "C++";
        }
        if (name.equals("cmakelists.txt")
                || name.endsWith(".cmake")) return "CMake";
        if (name.endsWith(".c") || name.endsWith(".h")) return "C";
        return "Texto";
    }
}
