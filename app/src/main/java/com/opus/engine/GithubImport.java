package com.opus.engine;

import android.content.Context;

import com.opus.engine.github.GithubRepo;
import com.opus.engine.github.GradleModules;
import com.opus.engine.github.GradleProject;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Clone nativo de repositorio GitHub (zip do branch, sem
 * git): a estrutura do repo entra na pasta de projetos
 * EXATAMENTE como esta no GitHub — sem converter, sem
 * mesclar sourceSets, sem gerar libs.json e sem reescrever
 * arquivo do projeto. O unico arquivo que a IDE pode criar
 * e o config.json dela (detectConfig), e so quando falta.
 */
public final class GithubImport {

    /** Mensagem do IOException de cancelamento do clone. */
    public static final String CANCELLED_MESSAGE = "Clone cancelado";

    /** Dados do repositorio para a previa do clone. */
    public static final class Metadata {
        public String owner;
        public String repo;
        public String name;
        public String branch;
        public String description;
        /** Icone real do app (PNG ou WebP), ou null. */
        public byte[] iconPng;
    }

    /**
     * Progresso do clone. Fases: "metadata" (done/total
     * 0..1), "download" (bytes/total, total 0 se o servidor
     * nao informar), "extract" (entradas/total) e "detect"
     * (0..1).
     */
    public interface Progress {
        void update(String phase, long done, long total);
    }

    /** Log em texto (compatibilidade com a tela antiga). */
    public interface Log {
        void line(String message);
    }

    private GithubImport() {}

    // ---------- metadata ----------

    /**
     * Nome, branch padrao, descricao e icone real do app.
     * Falha da API do GitHub nunca impede o clone: devolve
     * a metadata minima (owner/repo, branch pedido ou "").
     * So URL invalida lanca excecao.
     */
    public static Metadata fetchMetadata(String url, String branch)
            throws Exception {
        String[] ownerRepo = GithubRepo.parseUrl(url);
        Metadata meta = new Metadata();
        meta.owner = ownerRepo[0];
        meta.repo = ownerRepo[1];
        meta.name = meta.repo;
        meta.branch = branch == null ? "" : branch.trim();
        meta.description = "";
        meta.iconPng = null;
        try {
            JSONObject json = fetchRepoJson(meta.owner, meta.repo);
            String name = json.optString("name", "").trim();
            if (!name.isEmpty()) meta.name = name;
            if (meta.branch.isEmpty()) {
                meta.branch = json.optString(
                        "default_branch", "").trim();
            }
            if (!json.isNull("description")) {
                meta.description = json.optString(
                        "description", "").trim();
            }
        } catch (Throwable ignored) {
            // API fora/rate-limit: segue com o minimo.
        }
        List<String> branches = new ArrayList<String>();
        if (!meta.branch.isEmpty()) {
            branches.add(meta.branch);
        } else {
            branches.add("main");
            branches.add("master");
        }
        for (String candidate : branches) {
            meta.iconPng = fetchIcon(meta.owner, meta.repo, candidate);
            if (meta.iconPng != null) break;
        }
        return meta;
    }

    private static JSONObject fetchRepoJson(String owner, String repo)
            throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(
                "https://api.github.com/repos/" + owner + "/" + repo)
                .openConnection();
        connection.setConnectTimeout(15000);
        connection.setReadTimeout(15000);
        connection.setRequestProperty("User-Agent", "OpusIDE");
        connection.setRequestProperty("Accept",
                "application/vnd.github+json");
        try {
            int code = connection.getResponseCode();
            if (code < 200 || code >= 300) {
                throw new IOException("GitHub API HTTP " + code);
            }
            byte[] body = readCapped(connection.getInputStream(),
                    1024 * 1024);
            return new JSONObject(new String(body, Files.UTF8));
        } finally {
            connection.disconnect();
        }
    }

    /** Caminhos comuns do icone real do app no repo. */
    private static final String[] ICON_PATHS = {
            "app/src/main/res/mipmap-xxxhdpi/ic_launcher.png",
            "app/src/main/res/mipmap-xxxhdpi/ic_launcher.webp",
            "app/src/main/res/mipmap-xxhdpi/ic_launcher.png",
            "app/src/main/res/mipmap-xxhdpi/ic_launcher.webp",
            "app/src/main/res/mipmap-xhdpi/ic_launcher.png",
            "app/src/main/res/drawable-xxxhdpi/ic_launcher.png",
            "app/src/main/res/mipmap-xxxhdpi/ic_launcher_round.png",
            "app/src/main/res/drawable-xxhdpi/ic_launcher.png",
            "app/src/main/res/mipmap-hdpi/ic_launcher.png",
            "app/src/main/res/drawable/ic_launcher.png",
            "app/src/main/res/mipmap-mdpi/ic_launcher.png",
            "android/app/src/main/res/mipmap-xxxhdpi/ic_launcher.png",
            "android/app/src/main/res/mipmap-xxhdpi/ic_launcher.png",
            "src/main/res/mipmap-xxxhdpi/ic_launcher.png",
            "src/main/res/mipmap-xxxhdpi/ic_launcher.webp",
            "src/main/res/mipmap-xxhdpi/ic_launcher.png",
            "src/main/res/mipmap-xhdpi/ic_launcher.png",
            "src/main/res/drawable-xxxhdpi/ic_launcher.png",
            "src/main/res/mipmap-xxxhdpi/ic_launcher_round.png",
            "src/main/res/drawable/ic_launcher.png",
    };

    /**
     * Icone real do app via raw.githubusercontent, nos
     * caminhos comuns. Sem icone nos caminhos: null —
     * nunca um icone aleatorio/inventado.
     */
    private static byte[] fetchIcon(String owner, String repo,
                                    String branch) {
        String base = "https://raw.githubusercontent.com/" + owner
                + "/" + repo + "/" + branch.replace(" ", "%20") + "/";
        for (String path : ICON_PATHS) {
            HttpURLConnection connection = null;
            try {
                connection = (HttpURLConnection)
                        new URL(base + path).openConnection();
                connection.setConnectTimeout(8000);
                connection.setReadTimeout(8000);
                connection.setRequestProperty("User-Agent", "OpusIDE");
                if (connection.getResponseCode() != 200) continue;
                byte[] body = readCapped(
                        connection.getInputStream(), 2 * 1024 * 1024);
                if (isPng(body) || isWebp(body)) return body;
            } catch (Throwable ignored) {
                // Tenta o proximo caminho.
            } finally {
                if (connection != null) connection.disconnect();
            }
        }
        return null;
    }

    private static byte[] readCapped(InputStream in, int cap)
            throws IOException {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[16384];
            int read;
            while ((read = in.read(buffer)) > 0) {
                out.write(buffer, 0, read);
                if (out.size() > cap) {
                    throw new IOException("Resposta grande demais");
                }
            }
            return out.toByteArray();
        } finally {
            in.close();
        }
    }

    private static boolean isPng(byte[] b) {
        return b != null && b.length > 8
                && (b[0] & 0xFF) == 0x89 && b[1] == 'P'
                && b[2] == 'N' && b[3] == 'G';
    }

    private static boolean isWebp(byte[] b) {
        return b != null && b.length > 12
                && b[0] == 'R' && b[1] == 'I' && b[2] == 'F'
                && b[3] == 'F' && b[8] == 'W' && b[9] == 'E'
                && b[10] == 'B' && b[11] == 'P';
    }

    // ---------- clone nativo ----------

    /**
     * Baixa o zip do branch e extrai a estrutura nativa do
     * repo, como esta, numa pasta nova (nome unico) da
     * pasta de projetos. Branch vazio: branch padrao do
     * repo (API), com fallback main/master. Cancelar apaga
     * o temporario e a pasta parcial e lanca
     * IOException("Clone cancelado").
     */
    public static Models.ProjectInfo cloneNative(Context ctx,
            String url, String branch, Progress progress,
            AtomicBoolean cancel) throws Exception {
        String[] ownerRepo = GithubRepo.parseUrl(url);
        String owner = ownerRepo[0];
        String repo = ownerRepo[1];
        checkCancel(cancel);
        emit(progress, "metadata", 0, 1);
        List<String> branches = new ArrayList<String>();
        String wanted = branch == null ? "" : branch.trim();
        if (!wanted.isEmpty()) {
            branches.add(wanted);
        } else {
            try {
                String fallback = fetchRepoJson(owner, repo)
                        .optString("default_branch", "").trim();
                if (!fallback.isEmpty()) branches.add(fallback);
            } catch (Throwable ignored) {
                // Sem API: main/master resolvem.
            }
            if (!branches.contains("main")) branches.add("main");
            if (!branches.contains("master")) branches.add("master");
        }
        emit(progress, "metadata", 1, 1);
        checkCancel(cancel);

        File work = new File(ctx.getCacheDir(),
                "github-clone-" + System.currentTimeMillis());
        work.mkdirs();
        File zip = new File(work, "repo.zip");
        File dest = null;
        boolean done = false;
        try {
            String usedBranch = null;
            for (String candidate : branches) {
                checkCancel(cancel);
                String archive = "https://github.com/" + owner + "/"
                        + repo + "/archive/refs/heads/"
                        + candidate.replace(" ", "%20") + ".zip";
                zip.delete();
                if (GithubRepo.download(archive, zip,
                        progress, cancel)) {
                    usedBranch = candidate;
                    break;
                }
            }
            if (usedBranch == null) {
                throw new IOException(EngineTexts.t("s_tx_eng_125", "Download falhou: {0} (branch {1}). Confira URL/branch e se e publico.",
                        owner + "/" + repo, branches));
            }
            checkCancel(cancel);
            dest = uniqueDest(ProjectManager.projectsRoot(ctx), repo);
            dest.mkdirs();
            GithubRepo.unzip(zip, dest, progress, cancel);
            checkCancel(cancel);
            // Zip do branch traz submodulo vazio: busca o
            // conteudo declarado no .gitmodules, senao o
            // projeto nasce incompleto e o build morre
            // longe da causa. Falha aqui nao derruba o
            // clone: a preparacao do build tenta de novo
            // com o git da IDE.
            fetchSubmodules(dest, owner, repo, work,
                    progress, cancel, 0);
            checkCancel(cancel);
            File gradlew = new File(dest, "gradlew");
            if (gradlew.isFile()) gradlew.setExecutable(true);
            emit(progress, "detect", 0, 1);
            ProjectConfig config = detectConfig(dest, repo);
            emit(progress, "detect", 1, 1);
            Models.ProjectInfo project = new Models.ProjectInfo(
                    dest, config,
                    ProjectManager.usingStorageRoot(ctx));
            done = true;
            return project;
        } finally {
            Files.deleteRecursive(work);
            if (!done && dest != null) {
                // Cancelamento/erro: nada parcial fica listado.
                Files.deleteRecursive(dest);
            }
        }
    }

    /**
     * Submodulos vazios do zip: baixa o archive do repo
     * do submodulo (branch declarado ou HEAD) e extrai
     * no caminho declarado. So GitHub aqui; outro host
     * fica pra recuperacao com git na preparacao do
     * build. Erro num submodulo nao derruba o clone.
     */
    private static void fetchSubmodules(File root,
            String owner, String repo, File work,
            Progress progress, AtomicBoolean cancel,
            int depth) throws IOException {
        if (depth > 3) return;
        for (GitSubmodules.Entry entry
                : GitSubmodules.parse(root)) {
            try {
                checkCancel(cancel);
                File target = GitSubmodules
                        .targetInside(root, entry.path);
                if (target == null
                        || !GitSubmodules.isEmpty(target)) {
                    continue;
                }
                String[] sub = submoduleRepo(
                        entry.url, owner, repo);
                if (sub == null) continue;
                String ref = entry.branch.isEmpty()
                        || entry.branch.equals(".")
                        ? "HEAD"
                        : "refs/heads/" + entry.branch
                                .replace(" ", "%20");
                String archive = "https://github.com/"
                        + sub[0] + "/" + sub[1]
                        + "/archive/" + ref + ".zip";
                File zip = new File(work,
                        "submodule-" + depth + "-"
                                + Math.abs(entry.path
                                        .hashCode())
                                + ".zip");
                zip.delete();
                emit(progress, "submodule", 0, 1);
                if (!GithubRepo.download(archive, zip,
                        progress, cancel)) {
                    continue;
                }
                target.mkdirs();
                GithubRepo.unzip(zip, target,
                        progress, cancel);
                zip.delete();
                emit(progress, "submodule", 1, 1);
                fetchSubmodules(target, sub[0], sub[1],
                        work, progress, cancel,
                        depth + 1);
            } catch (IOException e) {
                if (CANCELLED_MESSAGE.equals(
                        e.getMessage())) {
                    throw e;
                }
                // Submodulo que falhou nao derruba o
                // clone; build tenta com git depois.
            } catch (Exception ignored) {
                // Idem: clone segue sem o submodulo.
            }
        }
    }

    /** Owner/repo do submodulo, relativo resolvido. */
    private static String[] submoduleRepo(String url,
            String owner, String repo) {
        String value = url == null ? "" : url.trim();
        try {
            if (value.startsWith("../")
                    || value.startsWith("./")) {
                java.util.List<String> parts =
                        new ArrayList<String>();
                parts.add(owner);
                parts.add(repo);
                for (String part : value.split("/")) {
                    if (part.equals("..")) {
                        if (!parts.isEmpty()) {
                            parts.remove(
                                    parts.size() - 1);
                        }
                    } else if (!part.equals(".")
                            && !part.isEmpty()) {
                        parts.add(part.replaceFirst(
                                "\\.git$", ""));
                    }
                }
                if (parts.size() != 2) return null;
                return new String[]{parts.get(0),
                        parts.get(1)};
            }
            if (!value.contains("github.com")) {
                return null;
            }
            return GithubRepo.parseUrl(value);
        } catch (Exception e) {
            return null;
        }
    }

    private static File uniqueDest(File root, String repo) {
        String folder = ProjectManager.sanitizeFolder(repo);
        File dest = new File(root, folder);
        int suffix = 2;
        while (dest.exists()) {
            dest = new File(root, folder + "_" + suffix);
            suffix++;
        }
        return dest;
    }

    /**
     * Nome antigo, comportamento novo: delega pro clone
     * nativo (nada de conversao). Mantido para a tela de
     * clone atual compilar ate a UI nova entrar.
     */
    public static Models.ProjectInfo cloneAndConvert(Context ctx,
            String url, String branch, final Log log)
            throws Exception {
        Progress progress = log == null ? null : new Progress() {
            private String last = "";
            @Override public void update(String phase, long done,
                                         long total) {
                String line;
                if ("metadata".equals(phase)) {
                    line = "Buscando informações do repositório…";
                } else if ("download".equals(phase)) {
                    line = total > 0
                            ? "Baixando… " + (done * 100 / total) + "%"
                            : "Baixando…";
                } else if ("extract".equals(phase)) {
                    line = total > 0
                            ? "Extraindo… " + (done * 100 / total) + "%"
                            : "Extraindo…";
                } else {
                    line = "Detectando o projeto…";
                }
                if (!line.equals(last)) {
                    last = line;
                    log.line(line);
                }
            }
        };
        Models.ProjectInfo project =
                cloneNative(ctx, url, branch, progress, null);
        if (log != null) {
            log.line("Projeto pronto: " + project.config.name
                    + " (" + project.config.packageName + ")");
        }
        return project;
    }

    private static void checkCancel(AtomicBoolean cancel)
            throws IOException {
        if (cancel != null && cancel.get()) {
            throw new IOException(CANCELLED_MESSAGE);
        }
    }

    private static void emit(Progress progress, String phase,
                             long done, long total) {
        if (progress == null) return;
        try {
            progress.update(phase, done, total);
        } catch (Throwable ignored) {}
    }

    // ---------- deteccao de config ----------

    /**
     * Estrutura Gradle de verdade: settings.gradle(.kts)
     * com build.gradle(.kts) na raiz ou wrapper, ou
     * build.gradle na raiz com plugin Android.
     */
    public static boolean looksGradleStructure(File dir) {
        if (dir == null || !dir.isDirectory()) return false;
        boolean settings = new File(dir, "settings.gradle").isFile()
                || new File(dir, "settings.gradle.kts").isFile();
        boolean rootBuild = new File(dir, "build.gradle").isFile()
                || new File(dir, "build.gradle.kts").isFile();
        boolean wrapper = new File(dir,
                "gradle/wrapper/gradle-wrapper.properties").isFile();
        if (settings && (rootBuild || wrapper)) return true;
        if (rootBuild) {
            return hasAndroidPlugin(GradleModules.readGradle(dir));
        }
        return false;
    }

    private static boolean hasAndroidPlugin(String gradle) {
        return gradle != null
                && (gradle.contains("com.android.application")
                || gradle.contains("com.android.library")
                || gradle.contains("com.android.tools.build:gradle"));
    }

    /**
     * Raiz Gradle escolhida de um projeto: a propria pasta
     * (projeto Gradle comum) ou, num monorepo de projetos
     * independentes sem settings na raiz, o primeiro
     * subprojeto em ordem alfabetica com settings proprio e
     * modulo application. Nada e convertido nem movido: so
     * se registra onde o build mora.
     */
    public static final class GradleRoot {
        public final File root;
        public final File appModule;
        /** Relativo a pasta do projeto; "" = a propria. */
        public final String rootRel;
        /** Relativo a raiz Gradle; "" = a propria raiz. */
        public final String moduleRel;

        GradleRoot(File base, File root, File appModule) {
            this.root = root;
            this.appModule = appModule;
            this.rootRel = relativePath(base, root);
            this.moduleRel = appModule == null ? ""
                    : relativePath(root, appModule);
        }

        public boolean isMonorepo() {
            return !rootRel.isEmpty();
        }
    }

    /**
     * Raiz Gradle da pasta, ou null se nao e Gradle. Raiz
     * com settings/build Android vence sempre. Sem isso,
     * so procura subprojetos quando a raiz nao e um projeto
     * com manifest proprio (app/src/main ou src/main) —
     * projeto nativo/biblioteca nao paga a varredura nem
     * muda de tipo. Busca rasa (2 niveis), deterministica:
     * nivel menor primeiro, ordem alfabetica dentro dele.
     */
    public static GradleRoot findGradleRoot(File dir) {
        if (dir == null || !dir.isDirectory()) return null;
        if (looksGradleStructure(dir)) {
            return new GradleRoot(dir, dir,
                    GradleModules.findAppModule(dir));
        }
        if (new File(dir, "app/src/main/AndroidManifest.xml")
                    .isFile()
                || new File(dir, "src/main/AndroidManifest.xml")
                    .isFile()) {
            return null;
        }
        List<File> level = sortedSubdirs(dir);
        for (int depth = 1; depth <= 2; depth++) {
            for (File candidate : level) {
                if (!looksGradleStructure(candidate)) continue;
                File module = applicationModule(candidate);
                if (module != null) {
                    return new GradleRoot(dir, candidate, module);
                }
            }
            List<File> next = new ArrayList<File>();
            for (File parent : level) {
                next.addAll(sortedSubdirs(parent));
            }
            level = next;
        }
        return null;
    }

    /** Modulo application do subprojeto, ou null. */
    private static File applicationModule(File root) {
        File module = GradleModules.findAppModule(root);
        if (module == null) return null;
        if (hasPlugin(GradleModules.readGradle(module),
                "com.android.application")) {
            return module;
        }
        String manifest = GradleModules.readIf(new File(module,
                "src/main/AndroidManifest.xml"));
        return manifest.contains("android.intent.action.MAIN")
                || manifest.contains("LAUNCHER") ? module : null;
    }

    private static List<File> sortedSubdirs(File dir) {
        List<File> out = new ArrayList<File>();
        File[] children = dir == null ? null : dir.listFiles();
        if (children == null) return out;
        for (File child : children) {
            String name = child.getName();
            if (!child.isDirectory() || name.startsWith(".")
                    || "build".equals(name)
                    || "node_modules".equals(name)) {
                continue;
            }
            out.add(child);
        }
        java.util.Collections.sort(out,
                new java.util.Comparator<File>() {
                    @Override public int compare(File a, File b) {
                        int byName = a.getName()
                                .compareToIgnoreCase(b.getName());
                        return byName != 0 ? byName
                                : a.getName().compareTo(b.getName());
                    }
                });
        return out;
    }

    /** Caminho de file relativo a base ("" se forem o mesmo). */
    static String relativePath(File base, File file) {
        if (base == null || file == null) return "";
        try {
            String basePath = base.getCanonicalPath();
            String filePath = file.getCanonicalPath();
            if (filePath.equals(basePath)) return "";
            if (filePath.startsWith(basePath + File.separator)) {
                return filePath.substring(basePath.length() + 1)
                        .replace(File.separatorChar, '/');
            }
        } catch (Throwable ignored) {}
        return file.getName();
    }

    /**
     * Detecta a config pela estrutura real da pasta e grava
     * um config.json minimo coerente SOMENTE se faltar. Se
     * ja existe config.json, ele e preservado — a unica
     * correcao e a deteccao Gradle (flag + raiz/modulo do
     * subprojeto num monorepo) quando a estrutura e Gradle
     * e o config diz o contrario: config quebrado de clone
     * antigo se repara ao listar/abrir, sem reclonar e sem
     * apagar configuracao do usuario. Nenhum outro arquivo
     * da pasta e tocado.
     */
    public static ProjectConfig detectConfig(File dir,
                                             String fallbackName) {
        String fallback = fallbackName == null
                ? "" : fallbackName.trim();
        if (fallback.isEmpty() && dir != null) {
            fallback = dir.getName();
        }
        if (fallback.isEmpty()) fallback = "Projeto";
        try {
            return detectConfigInner(dir, fallback);
        } catch (Throwable ignored) {
            ProjectConfig config = new ProjectConfig();
            config.name = fallback;
            config.packageName = "com.github." + packageSegment(fallback);
            GradleRoot found = findGradleRoot(dir);
            config.gradle = found != null;
            if (found != null) {
                config.gradleRoot = found.rootRel;
                config.gradleModule = found.moduleRel;
            }
            config.id = dir == null ? "" : dir.getName();
            return config;
        }
    }

    private static ProjectConfig detectConfigInner(File dir,
                                                   String fallback) {
        GradleRoot found = findGradleRoot(dir);
        boolean gradle = found != null;
        // Tudo que le estrutura (modulos, nome, package, SDK)
        // le da raiz Gradle escolhida: no monorepo e o
        // subprojeto, nao a raiz do repo.
        File root = gradle ? found.root : dir;
        File configFile = new File(dir, "config.json");
        if (configFile.isFile()) {
            ProjectConfig existing = ProjectConfig.load(dir);
            if (existing.name == null || existing.name.isEmpty()) {
                existing.name = fallback;
            }
            if (gradle && (!existing.gradle
                    || !found.rootRel.equals(existing.gradleRoot)
                    || !found.moduleRel.equals(
                            existing.gradleModule))) {
                existing.gradle = true;
                existing.gradleRoot = found.rootRel;
                existing.gradleModule = found.moduleRel;
                // Nome/package so preenche se faltam (ou se
                // era o placeholder de deteccao antiga): o
                // que o usuario configurou nao e sobrescrito.
                String detectedName = detectedName(root, found);
                if (!detectedName.isEmpty()
                        && (existing.name == null
                                || existing.name.isEmpty()
                                || existing.name.equals(fallback))) {
                    existing.name = detectedName;
                }
                String detectedPackage = detectedPackage(root, found);
                if (!detectedPackage.isEmpty()
                        && (existing.packageName == null
                                || existing.packageName.isEmpty()
                                || existing.packageName.startsWith(
                                        "com.github."))) {
                    existing.packageName = detectedPackage;
                }
                // Corrige so a deteccao, preservando o resto
                // do arquivo (inclusive chaves desconhecidas).
                try {
                    JSONObject json = new JSONObject(
                            Files.readText(configFile));
                    json.put("gradle", true);
                    json.put("gradleRoot", found.rootRel);
                    json.put("gradleModule", found.moduleRel);
                    json.put("name", existing.name);
                    json.put("package", existing.packageName);
                    Files.writeText(configFile, json.toString(2));
                } catch (Throwable ignored) {}
            }
            return existing;
        }

        List<File> modules = GradleModules.findModules(root);
        String rootGradle = GradleModules.readGradle(root);
        String catalog = GradleModules.readIf(new File(root,
                "gradle/libs.versions.toml"));
        boolean hasApplication = hasPlugin(rootGradle,
                "com.android.application");
        boolean hasLibrary = hasPlugin(rootGradle,
                "com.android.library")
                || hasPlugin(rootGradle, "java-library")
                || hasPlugin(rootGradle, "org.jetbrains.kotlin.jvm");
        for (File module : modules) {
            String text = GradleModules.readGradle(module);
            if (hasPlugin(text, "com.android.application")) {
                hasApplication = true;
            }
            if (hasPlugin(text, "com.android.library")
                    || hasPlugin(text, "java-library")
                    || hasPlugin(text, "org.jetbrains.kotlin.jvm")) {
                hasLibrary = true;
            }
        }

        File primary = gradle && found.appModule != null
                ? found.appModule
                : GradleModules.findAppModule(root);
        if (primary == null) primary = root;
        String primaryGradle = primary.equals(root)
                ? rootGradle : GradleModules.readGradle(primary);
        Map<String, String> vars = GradleProject.variables(
                root, rootGradle, primaryGradle);
        String primaryText = GradleProject.interpolate(
                primaryGradle, vars);
        String rootText = GradleProject.interpolate(rootGradle, vars);
        String allText = primaryText + "\n" + rootText;

        ProjectConfig config = new ProjectConfig();
        config.gradle = gradle;
        if (gradle) {
            config.gradleRoot = found.rootRel;
            config.gradleModule = found.moduleRel;
        }
        config.kind = hasApplication ? "app"
                : hasLibrary ? "aar" : "app";
        config.id = dir.getName();

        // Nome: app_name > rootProject.name > subprojeto >
        // fallback (nome do repo).
        String name = GradleProject.appName(
                new File(primary, "src/main"));
        if (name.isEmpty()) {
            name = GradleProject.appName(
                    new File(root, "app/src/main"));
        }
        if (name.isEmpty()) {
            name = GradleProject.appName(new File(root, "src/main"));
        }
        if (name.isEmpty()) name = GradleProject.rootProjectName(root);
        if (name.isEmpty() && gradle && found.isMonorepo()) {
            name = root.getName();
        }
        config.name = name.isEmpty() ? fallback : name;

        // Package: applicationId > namespace > manifest >
        // com.github.<repo>.
        config.packageName = firstPackage(primaryText, modules, root,
                primary, fallback);

        config.versionCode = GradleModules.intMatch(primaryText,
                "versionCode\\s*=?\\s*(\\d+)", 1);
        if (config.versionCode < 1) config.versionCode = 1;
        String versionName = GradleModules.firstMatch(primaryText,
                "versionName\\s*=?\\s*[\"']([^\"']+)[\"']");
        if (!versionName.isEmpty() && !versionName.contains("$")) {
            config.versionName = versionName;
        }
        config.minSdk = sdkValue(primaryText, vars, "minSdk", 21);
        int compileSdk = sdkValue(primaryText, vars, "compileSdk", 0);
        config.targetSdk = sdkValue(primaryText, vars, "targetSdk",
                compileSdk > 0 ? compileSdk : 34);
        if (config.minSdk < 1) config.minSdk = 21;
        if (config.targetSdk < config.minSdk) {
            config.targetSdk = config.minSdk;
        }
        config.javaVersion = javaVersion(allText, gradle);
        config.type = detectType(root, primary, allText, catalog);
        String properties = GradleModules.readIf(
                new File(root, "gradle.properties"));
        config.useDx = allText.contains("androidx")
                || catalog.contains("androidx")
                || properties.contains("android.useAndroidX=true");

        config.save(dir);
        return config;
    }

    /** Nome lido do subprojeto (app_name/rootProject/pasta). */
    private static String detectedName(File root, GradleRoot found) {
        File primary = found.appModule != null
                ? found.appModule : root;
        String name = GradleProject.appName(
                new File(primary, "src/main"));
        if (name.isEmpty()) {
            name = GradleProject.appName(
                    new File(root, "app/src/main"));
        }
        if (name.isEmpty()) name = GradleProject.rootProjectName(root);
        if (name.isEmpty() && found.isMonorepo()) {
            name = root.getName();
        }
        return name;
    }

    /** Package lido do subprojeto, ou "" se nao achou. */
    private static String detectedPackage(File root,
                                          GradleRoot found) {
        File primary = found.appModule != null
                ? found.appModule : root;
        String rootGradle = GradleModules.readGradle(root);
        String primaryGradle = primary.equals(root)
                ? rootGradle : GradleModules.readGradle(primary);
        Map<String, String> vars = GradleProject.variables(
                root, rootGradle, primaryGradle);
        String primaryText = GradleProject.interpolate(
                primaryGradle, vars);
        String pkg = firstPackage(primaryText,
                GradleModules.findModules(root), root, primary, "");
        return pkg.startsWith("com.github.") ? "" : pkg;
    }

    private static boolean hasPlugin(String gradle, String plugin) {
        return gradle != null && gradle.contains(plugin);
    }

    private static String firstPackage(String primaryText,
            List<File> modules, File dir, File primary,
            String fallback) {
        String pkg = validPackage(GradleModules.firstMatch(
                primaryText,
                "applicationId\\s*=?\\s*[\"']([\\w.]+)[\"']"));
        if (!pkg.isEmpty()) return pkg;
        pkg = validPackage(GradleModules.firstMatch(primaryText,
                "namespace\\s*=?\\s*[\"']([\\w.]+)[\"']"));
        if (!pkg.isEmpty()) return pkg;
        for (File module : modules) {
            String text = GradleModules.readGradle(module);
            pkg = validPackage(GradleModules.firstMatch(text,
                    "(?:applicationId|namespace)\\s*=?\\s*"
                            + "[\"']([\\w.]+)[\"']"));
            if (!pkg.isEmpty()) return pkg;
        }
        File[] manifests = {
                new File(primary, "src/main/AndroidManifest.xml"),
                new File(dir, "app/src/main/AndroidManifest.xml"),
                new File(dir, "src/main/AndroidManifest.xml"),
        };
        for (File manifest : manifests) {
            pkg = validPackage(GradleModules.firstMatch(
                    GradleModules.readIf(manifest),
                    "package\\s*=\\s*\"([\\w.]+)\""));
            if (!pkg.isEmpty()) return pkg;
        }
        return "com.github." + packageSegment(fallback);
    }

    private static String validPackage(String pkg) {
        if (pkg == null) return "";
        String clean = pkg.trim();
        return clean.matches("[a-zA-Z][\\w]*(\\.[a-zA-Z][\\w]*)+")
                ? clean : "";
    }

    /** Segmento de package a partir do nome do repo. */
    private static String packageSegment(String name) {
        String segment = name == null ? "" : name
                .replaceAll("[^A-Za-z0-9]", "")
                .toLowerCase(Locale.US);
        if (segment.isEmpty()) return "project";
        if (Character.isDigit(segment.charAt(0))) {
            return "app" + segment;
        }
        return segment;
    }

    private static int sdkValue(String gradle,
            Map<String, String> vars, String key, int fallback) {
        int value = GradleModules.intMatch(gradle,
                key + "(?:Version)?\\s*=?\\s*(\\d+)", 0);
        if (value > 0) return value;
        String var = vars == null ? null : vars.get(key);
        if (var != null) {
            try {
                value = Integer.parseInt(var.trim());
                if (value > 0) return value;
            } catch (Exception ignored) {}
        }
        return fallback;
    }

    private static String javaVersion(String gradle, boolean isGradle) {
        String[] patterns = {
                "jvmToolchain\\s*\\(\\s*(\\d+)",
                "(?:sourceCompatibility|targetCompatibility"
                        + "|jvmTarget)\\s*=?\\s*"
                        + "(?:JavaVersion\\.)?[\"']?(?:VERSION_)?"
                        + "(?:1_)?(\\d+)",
                "VERSION_(?:1_)?(\\d+)",
        };
        for (String pattern : patterns) {
            String value = GradleModules.firstMatch(gradle, pattern);
            if (!value.isEmpty()) {
                String normalized =
                        ProjectConfig.normalizeJavaVersion(value);
                return "1".equals(normalized) ? "8" : normalized;
            }
        }
        // AGP atual exige JDK 17; projeto Opus classico, 8.
        return isGradle ? "17" : "8";
    }

    private static String detectType(File dir, File primary,
                                     String gradle, String catalog) {
        boolean kotlinPlugin = gradle.contains("org.jetbrains.kotlin")
                || gradle.contains("kotlin-android")
                || gradle.contains("kotlin(\"android\")")
                || gradle.contains("kotlin(\"jvm\")")
                || catalog.contains("org.jetbrains.kotlin");
        File[] sourceRoots = {
                new File(primary, "src/main/java"),
                new File(primary, "src/main/kotlin"),
                new File(dir, "app/src/main/java"),
                new File(dir, "src/main/java"),
        };
        boolean hasKotlin = false;
        boolean hasJava = false;
        for (File root : sourceRoots) {
            if (!root.isDirectory()) continue;
            if (!hasKotlin) {
                hasKotlin = !Files.listRecursive(root, ".kt")
                        .isEmpty();
            }
            if (!hasJava) {
                hasJava = !Files.listRecursive(root, ".java")
                        .isEmpty();
            }
            if (hasKotlin && hasJava) break;
        }
        if (hasKotlin && hasJava) return ProjectConfig.TYPE_BOTH;
        if (hasKotlin) return ProjectConfig.TYPE_KOTLIN;
        if (hasJava) return ProjectConfig.TYPE_JAVA;
        return kotlinPlugin
                ? ProjectConfig.TYPE_KOTLIN : ProjectConfig.TYPE_JAVA;
    }
}
