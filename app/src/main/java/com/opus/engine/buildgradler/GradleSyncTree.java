package com.opus.engine.buildgradler;

import com.opus.engine.BuildEngine;
import com.opus.engine.EngineTexts;
import com.opus.engine.Files;

import java.io.File;
import java.util.HashSet;
import java.util.Set;


/**
 * Sincronizacao incremental da fonte pra copia interna
 * de build: copia so o que mudou, apaga da copia o que
 * sumiu da fonte e preserva saida do Gradle e o
 * injetado pela IDE (GradleSyncDebug). Symlink de
 * arquivo vira o conteudo do alvo na copia; symlink de
 * pasta idem, com guarda contra ciclo; link quebrado
 * vira aviso nomeado, nunca sumico silencioso. No fim,
 * uma passada de verificacao garante que todo arquivo
 * da fonte existe na copia: o que faltar e recopiado
 * com aviso, em vez de o build descobrir no meio
 * (make: "No rule to make target .../arquivo.c").
 */
final class GradleSyncTree {

    private GradleSyncTree() {}

    /**
     * Mesmo tamanho+mtime nao prova mesmo conteudo:
     * edicao rapida de mesmo tamanho ou mtime
     * preservado deixava a copia de trabalho compilando
     * o fonte velho. Arquivo de codigo/config (e
     * qualquer um ate 256 KB) compara conteudo; binario
     * grande segue tamanho+mtime.
     */
    private static boolean contentDiffers(File source,
            File target, long size) {
        if (size > 4L * 1024 * 1024) return false;
        if (size > 256L * 1024
                && !isSourceLike(source.getName())) {
            return false;
        }
        try {
            return !com.opus.engine.BuildCache
                    .hashFile(source).equals(
                            com.opus.engine.BuildCache
                                    .hashFile(target));
        } catch (Exception e) {
            return true;
        }
    }

    private static boolean isSourceLike(String name) {
        String lower = name.toLowerCase(
                java.util.Locale.US);
        String[] suffixes = {".java", ".kt", ".kts",
                ".xml", ".gradle", ".properties", ".toml",
                ".json", ".c", ".h", ".cpp", ".hpp", ".cc",
                ".cmake", ".txt", ".pro", ".rules", ".js",
                ".ts", ".html", ".css", ".lua", ".aidl",
                ".rs", ".go", ".py", ".sh", ".md"};
        for (String suffix : suffixes) {
            if (lower.endsWith(suffix)) return true;
        }
        return lower.equals("cmakelists.txt")
                || lower.equals("androidmanifest.xml");
    }

    static void syncProject(File from, File to)
            throws Exception {
        syncProject(from, to, null);
    }

    static void syncProject(File from, File to,
            BuildEngine.Listener log) throws Exception {
        syncDir(from, to, true, "",
                new HashSet<String>(), log);
    }

    /**
     * Versao do formato da copia de trabalho. Copia
     * criada por IDE anterior (sem marcador ou com
     * marcador velho) nao e confiavel so pelo criterio
     * incremental tamanho+mtime: a preparacao roda a
     * verificacao completa e regrava o marcador. A
     * verificacao roda em TODO build, independente de
     * o sync ter copiado algo, ter sido incremental ou
     * um dia vir a ser pulado: arquivo faltando na
     * copia e recopiado aqui, com aviso nomeado, e se
     * continuar faltando a preparacao falha nomeando o
     * arquivo — nunca o make descobre no meio do build.
     */
    static final String SYNC_VERSION = "2";

    static File syncMarkerFile(File work) {
        File parent = work.getParentFile();
        return parent == null
                ? new File(work, ".opus-sync-version")
                : new File(parent,
                        work.getName() + ".sync-version");
    }

    /** true se a copia veio de versao anterior da IDE. */
    static boolean syncMarkerOutdated(File work) {
        try {
            File marker = syncMarkerFile(work);
            return !marker.isFile()
                    || !SYNC_VERSION.equals(
                            Files.readText(marker).trim());
        } catch (Exception e) {
            return true;
        }
    }

    static void writeSyncMarker(File work) {
        try {
            File marker = syncMarkerFile(work);
            if (marker.getParentFile() != null) {
                marker.getParentFile().mkdirs();
            }
            // writeIfChanged: regravar identico a cada
            // build era churn de mtime/IO sem mudanca.
            GradleWorkCopy.writeIfChanged(marker,
                    SYNC_VERSION + "\n");
        } catch (Exception ignored) {
        }
    }

    /**
     * Verificacao de completude da copia: todo arquivo
     * da fonte existe na copia com o mesmo tamanho.
     * Devolve quantos foram recopiados. Falha nomeada
     * se algo continuar faltando depois da recopia.
     */
    static int verifyProject(File from, File to,
            BuildEngine.Listener log) throws Exception {
        int[] recopied = new int[1];
        java.util.List<String> failures =
                new java.util.ArrayList<String>();
        verifyDir(from, to, true, "",
                new HashSet<String>(), log,
                recopied, failures);
        if (!failures.isEmpty()) {
            StringBuilder names = new StringBuilder();
            for (int i = 0; i < failures.size()
                    && i < 5; i++) {
                if (i > 0) names.append(", ");
                names.append(failures.get(i));
            }
            if (failures.size() > 5) {
                names.append(" (+")
                        .append(failures.size() - 5)
                        .append(")");
            }
            throw new IllegalStateException(EngineTexts.t(
                    "s_tx_eng_245",
                    "copia de trabalho incompleta: {0}",
                    names.toString()));
        }
        return recopied[0];
    }

    /**
     * Incremental de verdade: um stat por arquivo
     * (atributos basicos de uma vez, nao
     * length+lastModified separados), copia so o que
     * mudou e apaga da copia o que sumiu da fonte
     * (arquivo deletado continuava compilando). Saida
     * do Gradle da copia fica (incremental); pacote
     * fonte chamado build dentro de src/ entra normal.
     * gradle.properties/local.properties da raiz nao
     * sao copiados: sao IDE-managed, gerados da fonte
     * na preparacao/comando (GradleWorkCopy). Copiar
     * aqui e gerar por cima depois oscilava o arquivo
     * a cada build (tamanho/mtime sempre diferentes
     * do gerado), entrada de configuracao sempre
     * mudada. Na poda de stale eles ja eram
     * preservados; agora nem entram.
     * Symlink de pasta nao vira recursao infinita:
     * diretorio ja visitado pelo caminho canonico nao
     * entra de novo, com aviso nomeado.
     */
    private static void syncDir(File from, File to,
            boolean root, String rel,
            Set<String> ancestors,
            BuildEngine.Listener log) throws Exception {
        String canonical = null;
        try {
            canonical = from.getCanonicalPath();
            // Ciclo de symlink nao entra; o mesmo diretorio
            // por dois caminhos legitimos sincroniza nos
            // dois (sai do conjunto ao voltar).
            if (!ancestors.add(canonical)) {
                warn(log, "s_tx_eng_239",
                        "  aviso: link em ciclo ignorado: {0}",
                        rel.isEmpty() ? from.getName() : rel);
                return;
            }
        } catch (Exception ignored) {
        }
        try {
            syncDirInner(from, to, root, rel, ancestors,
                    log);
        } finally {
            if (canonical != null) ancestors.remove(canonical);
        }
    }

    private static void syncDirInner(File from, File to,
            boolean root, String rel,
            Set<String> ancestors,
            BuildEngine.Listener log) throws Exception {
        to.mkdirs();
        File[] children = from.listFiles();
        if (children == null) return;
        Set<String> names = new HashSet<String>();
        for (File child : children) {
            String name = child.getName();
            if (isGradleOutput(from, child, root)) {
                continue;
            }
            names.add(name);
            // Raiz IDE-managed: gerado da fonte depois
            // (gradle.properties no comando,
            // local.properties na preparacao), nao
            // copiado. names ja registrou, entao a poda
            // de stale nao apaga o gerado.
            if (root && child.isFile()
                    && isIdeManagedRoot(name)) {
                continue;
            }
            File target = new File(to, name);
            String childRel = rel.isEmpty() ? name
                    : rel + "/" + name;
            // Link quebrado: alvo nao existe, nao ha o que
            // copiar. Aviso nomeado e a copia anterior (se
            // houver) fica, em vez de sumir em silencio e
            // o build quebrar longe da causa.
            if (Files.isSymlink(child) && !child.exists()) {
                warn(log, "s_tx_eng_238",
                        "  aviso: link quebrado ignorado: {0}",
                        childRel);
                continue;
            }
            java.nio.file.attribute.BasicFileAttributes src =
                    attrs(child);
            boolean isDir = src != null
                    ? src.isDirectory() : child.isDirectory();
            boolean isFile = src != null
                    ? src.isRegularFile() : child.isFile();
            if (isDir) {
                syncDir(child, target, false, childRel,
                        ancestors, log);
            } else if (isFile) {
                long srcSize = src != null
                        ? src.size() : child.length();
                long srcMtime = src != null
                        ? src.lastModifiedTime().toMillis()
                        : child.lastModified();
                java.nio.file.attribute.BasicFileAttributes dst =
                        attrs(target);
                if (dst == null || !dst.isRegularFile()
                        || dst.size() != srcSize
                        || dst.lastModifiedTime().toMillis()
                                != srcMtime
                        || contentDiffers(child, target,
                                srcSize)) {
                    // != e nao <: fonte restaurada de zip
                    // ou clone novo traz mtime antigo com
                    // conteudo novo; "mais novo que a
                    // copia" deixava a copia defasada
                    // compilando. A copia guarda o mtime
                    // da fonte apos copiar, entao igual
                    // continua sem recopiar.
                    // Manifest de debug ja mesclado com o
                    // bloco da IDE: se tirando o bloco ele
                    // volta a ser o do usuario, nao recopia
                    // (recopiar e remesclar a cada build
                    // mudava o mtime e forcava o merge de
                    // manifest a toa). Se o usuario editou
                    // o dele, a comparacao falha e a copia
                    // nova entra normalmente.
                    // Criterio de daemon JVM ja adaptado
                    // pela IDE (toolchainVersion=<JDK>):
                    // nao recopia a fonte por cima. Recopiar
                    // e readaptar a cada build fazia o
                    // arquivo oscilar (tamanho/mtime) e o
                    // daemon reconfigurar. Fonte que muda
                    // de verdade propaga pela escolha do
                    // JDK na preparacao + readaptacao uma
                    // vez; fonte apagada sai na poda.
                    if (!isAdaptedDaemonCriteria(childRel,
                                    target)
                            && !GradleSyncDebug
                                    .isMergedDebugManifest(
                                            child, target,
                                            childRel)) {
                        Files.copy(child, target);
                        target.setLastModified(srcMtime);
                    }
                }
            } else {
                // Nem arquivo nem pasta (stat falhou, tipo
                // especial): aviso nomeado, nunca pular em
                // silencio.
                warn(log, "s_tx_eng_238",
                        "  aviso: link quebrado ignorado: {0}",
                        childRel);
            }
        }
        File[] existing = to.listFiles();
        if (existing == null) return;
        for (File stale : existing) {
            String name = stale.getName();
            if (names.contains(name)
                    || isGradleOutput(from, stale, root)
                    || (root && (name.equals(
                                    "gradle.properties")
                            || name.equals(
                                    "local.properties")))) {
                continue;
            }
            String staleRel = rel.isEmpty() ? name
                    : rel + "/" + name;
            // Injetado pela IDE (src/debug da copia) nao e
            // stale: preserva so os caminhos da
            // ferramenta, podando o resto que o usuario
            // apagou de verdade.
            if (GradleSyncDebug.isInjectedFile(stale,
                    staleRel)) {
                continue;
            }
            if (stale.isDirectory()
                    && GradleSyncDebug.mayContainInjected(
                            staleRel)) {
                pruneStale(stale, staleRel);
                File[] left = stale.listFiles();
                if (left == null || left.length == 0) {
                    stale.delete();
                }
                continue;
            }
            Files.deleteRecursive(stale);
        }
    }

    /**
     * Verificacao de completude: todo arquivo da fonte
     * tem que existir na copia com o mesmo tamanho.
     * Listagem/stat transiente do storage compartilhado,
     * poda indevida ou copia de versao anterior da IDE
     * nao pode virar arquivo faltando no meio do build:
     * o que faltar ou divergir e recopiado aqui, com
     * aviso nomeado, e o que continuar faltando entra
     * em failures pra preparacao falhar nomeando.
     * Pasta da fonte ilegivel tambem e falha nomeada,
     * nunca retorno silencioso.
     */
    private static void verifyDir(File from, File to,
            boolean root, String rel,
            Set<String> ancestors,
            BuildEngine.Listener log, int[] recopied,
            java.util.List<String> failures) {
        String canonical = null;
        try {
            canonical = from.getCanonicalPath();
            if (!ancestors.add(canonical)) return;
        } catch (Exception ignored) {
        }
        try {
            File[] children = from.listFiles();
            if (children == null) {
                // Uma segunda tentativa: listagem do
                // storage compartilhado pode falhar uma
                // vez e voltar. Persistindo, e falha
                // nomeada, nao pasta pulada em silencio.
                children = from.listFiles();
            }
            if (children == null) {
                String shown = rel.isEmpty()
                        ? from.getName() : rel;
                warn(log, "s_tx_eng_242",
                        "  aviso: nao leu pasta da fonte:"
                        + " {0}", shown);
                failures.add(shown);
                return;
            }
            for (File child : children) {
                if (isGradleOutput(from, child, root)) {
                    continue;
                }
                String childRel = rel.isEmpty()
                        ? child.getName()
                        : rel + "/" + child.getName();
                if (Files.isSymlink(child)
                        && !child.exists()) {
                    continue;
                }
                // Raiz IDE-managed nao e completude do
                // sync: gerado da fonte na
                // preparacao/comando logo depois da
                // verificacao. Exigir tamanho igual ao
                // da fonte aqui recopiaria por cima do
                // gerado a cada build, com aviso.
                if (root && child.isFile()
                        && isIdeManagedRoot(
                                child.getName())) {
                    continue;
                }
                File target = new File(to, child.getName());
                if (child.isDirectory()) {
                    verifyDir(child, target, false,
                            childRel, ancestors, log,
                            recopied, failures);
                } else if (child.isFile()) {
                    boolean missing = !target.isFile();
                    // Criterio adaptado tem tamanho
                    // diferente do da fonte de proposito:
                    // existe na copia e a adaptacao
                    // (logo apos a verificacao) garante o
                    // conteudo. Faltando de verdade,
                    // missing recopia e a adaptacao
                    // corrige; divergindo sem ser a forma
                    // adaptada, recopia com aviso.
                    boolean diverged = !missing
                            && target.length()
                                    != child.length()
                            && !isAdaptedDaemonCriteria(
                                    childRel, target);
                    if (!missing && !diverged) continue;
                    try {
                        Files.copy(child, target);
                        target.setLastModified(
                                child.lastModified());
                        if (!target.isFile()
                                || target.length()
                                        != child.length()) {
                            failures.add(childRel);
                            continue;
                        }
                        recopied[0]++;
                        warn(log, missing
                                        ? "s_tx_eng_240"
                                        : "s_tx_eng_243",
                                missing
                                    ? "  aviso: arquivo"
                                        + " faltava na copia,"
                                        + " recopiado: {0}"
                                    : "  aviso: arquivo"
                                        + " divergia na copia,"
                                        + " recopiado: {0}",
                                childRel);
                    } catch (Exception e) {
                        warn(log, "s_tx_eng_241",
                                "  aviso: nao copiou {0}: {1}",
                                childRel, e.getMessage());
                        failures.add(childRel);
                    }
                } else {
                    // Nem arquivo nem pasta: stat falhou ou
                    // tipo especial. Aviso nomeado e falha,
                    // nunca pular em silencio.
                    warn(log, "s_tx_eng_242",
                            "  aviso: nao leu pasta da"
                            + " fonte: {0}", childRel);
                    failures.add(childRel);
                }
            }
        } finally {
            if (canonical != null) ancestors.remove(canonical);
        }
    }

    /** Arquivos da raiz gerados pela IDE a partir da fonte. */
    private static boolean isIdeManagedRoot(String name) {
        return name.equals("gradle.properties")
                || name.equals("local.properties");
    }

    /**
     * Copia ja traz o criterio de daemon JVM na forma
     * adaptada pela IDE (so toolchainVersion=<JDK>,
     * sem vendor/URLs; GradleWorkCopy
     * .adaptDaemonJvmCriteria). Nessa forma o sync e
     * a verificacao nao comparam com a fonte: o
     * conteudo e deterministico pelo JDK escolhido,
     * e mudanca real da fonte chega pela escolha do
     * JDK + readaptacao, nao por recopia oscilante.
     */
    private static boolean isAdaptedDaemonCriteria(
            String rel, File target) {
        if (!"gradle/gradle-daemon-jvm.properties"
                .equals(rel) || !target.isFile()) {
            return false;
        }
        try {
            return Files.readText(target).trim()
                    .matches("toolchainVersion=[0-9]+");
        } catch (Exception e) {
            return false;
        }
    }

    private static void warn(BuildEngine.Listener log,
            String key, String fallback, Object... args) {
        if (log != null) {
            log.onLog(EngineTexts.t(key, fallback, args));
        }
    }

    /**
     * Saida de verdade, nao nome generico: build/ so e
     * saida irma de build.gradle/settings.gradle (raiz
     * do projeto ou modulo). Pacote fonte chamado build
     * dentro de src/ (mod.hey.studios.build) e fonte e
     * entra na copia. .gradle idem; .git so na raiz.
     */
    private static boolean isGradleOutput(File parent,
            File child, boolean root) {
        String name = child.getName();
        if (!name.equals("build") && !name.equals(".gradle")
                && !name.equals(".git")) {
            return false;
        }
        if (!child.isDirectory()) return false;
        if (name.equals(".git")) return root;
        return root || hasGradleFile(parent);
    }

    private static boolean hasGradleFile(File dir) {
        return new File(dir, "build.gradle").isFile()
                || new File(dir, "build.gradle.kts").isFile()
                || new File(dir, "settings.gradle").isFile()
                || new File(dir,
                        "settings.gradle.kts").isFile();
    }

    /** Apaga o stale preservando so o injetado pela IDE. */
    private static void pruneStale(File dir, String rel) {
        File[] children = dir.listFiles();
        if (children == null) return;
        for (File child : children) {
            String childRel = rel + "/" + child.getName();
            if (GradleSyncDebug.isInjectedFile(child,
                    childRel)) {
                continue;
            }
            if (child.isDirectory()
                    && GradleSyncDebug.mayContainInjected(
                            childRel)) {
                pruneStale(child, childRel);
                File[] left = child.listFiles();
                if (left == null || left.length == 0) {
                    child.delete();
                }
            } else {
                Files.deleteRecursive(child);
            }
        }
    }

    private static java.nio.file.attribute.BasicFileAttributes
            attrs(File file) {
        try {
            return java.nio.file.Files.readAttributes(
                    file.toPath(),
                    java.nio.file.attribute
                            .BasicFileAttributes.class);
        } catch (Exception e) {
            return null;
        }
    }
}
