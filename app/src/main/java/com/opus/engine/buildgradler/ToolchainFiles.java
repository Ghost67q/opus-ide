package com.opus.engine.buildgradler;

import com.opus.engine.BuildEngine;
import com.opus.engine.EngineTexts;
import com.opus.engine.Files;
import com.opus.engine.NativeBin;

import java.io.File;

/**
 * Pecas pequenas compartilhadas pela preparacao do
 * Gradle: presenca validada, .so materializada pelo nome
 * do DT_NEEDED, symlink relativo preservado e download
 * oficial com uma repeticao nomeada.
 */
final class ToolchainFiles {

    private ToolchainFiles() {}

    /** Peca pronta de verdade: existe e tem tamanho minimo. */
    static boolean ok(File file, long minBytes) {
        return file.isFile() && file.length() >= minBytes;
    }

    static void require(File file, long minBytes, String label) {
        if (!ok(file, minBytes)) {
            throw new IllegalStateException(label
                    + " nao instalou ("
                    + (file.isFile()
                            ? GradleArchive.humanSize(file.length())
                            : "ausente") + ")");
        }
    }

    static File firstDirectory(File dir) {
        File[] children = dir.listFiles();
        if (children == null) return null;
        for (File child : children) {
            if (child.isDirectory()) return child;
        }
        return null;
    }

    static void markExecutable(File dir) {
        File[] children = dir.listFiles();
        if (children == null) return;
        for (File child : children) {
            if (child.isDirectory()) markExecutable(child);
            else child.setExecutable(true);
        }
    }

    /** "pool/main/z/zlib/zlib_1.4_aarch64.deb" -> "zlib". */
    static String packageName(String path) {
        String file = path.substring(path.lastIndexOf('/') + 1);
        int cut = file.indexOf('_');
        return cut > 0 ? file.substring(0, cut) : file;
    }

    /** libfoo.so, libfoo.so.1, libbz2.so.1.0.8 -- nao .so.txt. */
    static boolean isSharedLibrary(String name) {
        int at = name.indexOf(".so");
        if (at <= 0) return false;
        String rest = name.substring(at + 3);
        return rest.isEmpty()
                || rest.matches("(\\.[0-9]+)+");
    }

    /**
     * Alvo de symlink que nao resolveu no staging (absoluto
     * pra dentro do Termux, por exemplo): procura o nome do
     * alvo na mesma pasta. Fora do pacote, devolve null.
     */
    static File linkTargetInSameDir(File link) {
        try {
            java.nio.file.Path target =
                    java.nio.file.Files.readSymbolicLink(
                            link.toPath());
            File name = target.getFileName() == null ? null
                    : new File(link.getParentFile(),
                            target.getFileName().toString());
            return name != null && ok(name, 1) ? name : null;
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Copia as .so de usr/lib do pacote pra pasta lib das
     * ferramentas: arquivo real versionado (libbz2.so.1.0.8)
     * e symlink relativo (libbz2.so.1.0 -> real, o nome do
     * DT_NEEDED) viram copia de verdade no destino, porque
     * isFile/copy seguem o link relativo dentro do staging.
     * Symlink absoluto pra dentro do Termux resolve pelo
     * nome do alvo na mesma pasta; link sem alvo no pacote
     * nao conta nem copia. Nome-sombra de lib do sistema
     * fica fora (no LD_LIBRARY_PATH ele venceria a do
     * sistema e quebraria dlopen de quem pede a do
     * sistema). No modo estrito, todo nome .so do pacote
     * tem que existir no destino, senao o linker nao acha
     * pelo DT_NEEDED/SONAME mesmo com o arquivo real la.
     * Devolve quantas .so foram copiadas.
     */
    static int installSharedLibs(File usrLib, File lib,
            boolean strict, String packageName)
            throws Exception {
        File[] libs = usrLib.listFiles();
        if (libs == null) return 0;
        lib.mkdirs();
        int copied = 0;
        for (File file : libs) {
            if (!isSharedLibrary(file.getName())) continue;
            File source = file;
            if (!ok(source, 1)) {
                source = linkTargetInSameDir(file);
            }
            if (source == null || !ok(source, 1)) continue;
            if (NativeBin.isSystemShadowLib(
                    file.getName(), source)) {
                continue;
            }
            File dest = new File(lib, file.getName());
            dest.delete();
            Files.copy(source, dest);
            if (ok(dest, 1)) copied++;
        }
        if (strict) {
            for (File file : libs) {
                File src = ok(file, 1) ? file
                        : linkTargetInSameDir(file);
                if (src != null && NativeBin
                        .isSystemShadowLib(
                                file.getName(), src)) {
                    continue;
                }
                if (isSharedLibrary(file.getName())
                        && !ok(new File(lib, file.getName()),
                                1)) {
                    throw new IllegalStateException(
                            EngineTexts.t("s_tx_eng_65",
                                    "biblioteca nativa {0} nao instalou {1}",
                                    packageName, file.getName()));
                }
            }
        }
        return copied;
    }

    /**
     * Copia arvore preservando symlink relativo; link
     * absoluto pra dentro do Termux nao entra (apontaria
     * pra fora da IDE).
     */
    static void copyTreePreservingLinks(File from, File to)
            throws Exception {
        if (!from.isDirectory()) return;
        to.mkdirs();
        File[] children = from.listFiles();
        if (children == null) return;
        for (File child : children) {
            File dest = new File(to, child.getName());
            java.nio.file.Path link = null;
            try {
                link = java.nio.file.Files.readSymbolicLink(
                        child.toPath());
            } catch (Exception notLink) {
            }
            if (link != null) {
                if (link.isAbsolute()) continue;
                dest.delete();
                android.system.Os.symlink(link.toString(),
                        dest.getAbsolutePath());
            } else if (child.isDirectory()) {
                copyTreePreservingLinks(child, dest);
            } else {
                dest.delete();
                Files.copy(child, dest);
            }
        }
    }

    /**
     * Download de artefato oficial imutavel (Gradle, SDK,
     * Maven): uma repeticao nomeada pra falha transitoria
     * nao derrubar a preparacao inteira; esgotou, o erro
     * original sobe com o nome da peca.
     */
    static void downloadWithRetry(String url, File target,
            String label, BuildEngine.Listener log)
            throws Exception {
        try {
            GradleArchive.download(url, target, label, log);
        } catch (Exception first) {
            log.onLog("  " + label + ": " + shortReason(first)
                    + "; tentando de novo");
            GradleArchive.download(url, target, label, log);
        }
    }

    /** Motivo curto do erro: "HTTP 404" ou a mensagem. */
    static String shortReason(Exception e) {
        String message = e.getMessage();
        if (message == null || message.isEmpty()) {
            return e.getClass().getSimpleName();
        }
        java.util.regex.Matcher http = java.util.regex.Pattern
                .compile("HTTP [0-9]{3}").matcher(message);
        if (http.find()) return http.group();
        return message.length() > 90
                ? message.substring(0, 90) : message;
    }
}
