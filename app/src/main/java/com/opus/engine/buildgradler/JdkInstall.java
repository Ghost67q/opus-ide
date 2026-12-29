package com.opus.engine.buildgradler;

import com.opus.engine.BuildEngine;
import com.opus.engine.EngineTexts;
import com.opus.engine.Files;

import android.content.Context;

import java.io.File;
import java.io.InputStream;
import java.util.ArrayDeque;

/**
 * JDK da versao pedida (matriz GradleDetect.chooseJdk)
 * e o cacerts JKS oficial: pacotes do Termux resolvidos
 * pelo indice (TermuxPackages), cacheados por versao.
 * Projeto com Gradle antigo roda no JDK 17, Gradle
 * 8.5+/9.x segue no 21 ja instalado. Reuso offline:
 * pronto no cache nao baixa nada.
 */
final class JdkInstall {

    private JdkInstall() {}

    /**
     * Pasta do JDK por versao: o 21 mora em "jdk" (cache
     * ja instalado nas versoes anteriores, reuso offline
     * intacto), os demais em "jdk-<versao>".
     */
    static File jdkDir(File tools, int version) {
        return new File(tools, version == 21
                ? "jdk" : "jdk-" + version);
    }

    static boolean jdkOk(File tools, int version) {
        File jdk = jdkDir(tools, version);
        return ToolchainFiles.ok(new File(jdk, "bin/java"), 1000)
                && ToolchainFiles.ok(
                        new File(jdk, "lib/server/libjvm.so"),
                        1000000);
    }

    static File ensureJdk(Context ctx, File tools, int version,
            BuildEngine.Listener log) throws Exception {
        String label = "JDK " + version;
        File jdk = jdkDir(tools, version);
        // Pronto = java + libjvm; extracao parcial reinstala.
        if (jdkOk(tools, version)) return jdk;
        if (jdk.isDirectory()) Files.deleteRecursive(jdk);
        // Pacote pelo nome no indice: openjdk-17/21, a
        // versao patch atual vem de la, nao de URL pinada.
        TermuxPackages.Deb deb = TermuxPackages.downloadDeb(
                tools, "openjdk-" + version, label, "Termux",
                log);
        File dataTar = GradleArchive.extractDebData(
                deb.file, tools);
        InputStream xz = GradleArchive.openXz(
                ctx, tools, dataTar, log);
        // Extracao anterior parcial nao mistura com a nova.
        Files.deleteRecursive(new File(tools, "data"));
        GradleArchive.untar(xz, tools);
        dataTar.delete();
        File extracted = new File(tools,
                "data/data/com.termux/files/usr/lib/jvm/"
                        + "java-" + version + "-openjdk");
        ToolchainFiles.require(new File(extracted, "bin/java"),
                1000, label);
        ToolchainFiles.require(
                new File(extracted, "lib/server/libjvm.so"),
                1000000, label + " libjvm");
        Files.deleteRecursive(jdk);
        if (!extracted.renameTo(jdk)) {
            throw new IllegalStateException(
                    "JDK nao moveu para a pasta de ferramentas");
        }
        Files.deleteRecursive(new File(tools, "data"));
        ToolchainFiles.markExecutable(new File(jdk, "bin"));
        ToolchainFiles.markExecutable(new File(jdk, "lib"));
        ToolchainFiles.require(new File(jdk, "bin/java"),
                1000, label);
        // Instalado e conferido: o .deb de ~100 MB sai do
        // cache; se algo acima falhar, ele fica pra retomar
        // sem baixar de novo.
        TermuxPackages.clearDebCache(tools,
                "openjdk-" + version);
        log.onLog(EngineTexts.t("s_tx_eng_62", "  {0} pronto em {1}", label, jdk.getName()));
        return jdk;
    }

    /**
     * Instalacoes de JDK ja presentes, pra registrar no
     * Gradle (org.gradle.java.installations.paths): daemon
     * num JDK, toolchain do projeto pode pedir o outro
     * sem baixar nada.
     */
    static String installedJdkPaths(File tools) {
        StringBuilder out = new StringBuilder();
        for (int version : GradleDetect.INSTALLABLE_JDKS) {
            if (!jdkOk(tools, version)) continue;
            if (out.length() > 0) out.append(',');
            out.append(jdkDir(tools, version)
                    .getAbsolutePath());
        }
        return out.toString();
    }

    /**
     * cacerts oficial JKS do ca-certificates-java (Termux),
     * provado HTTPS 200 no Termux. Sem cacerts o Gradle
     * nao resolve plugin nenhum (SSL), entao falha aqui,
     * na etapa de setup, com erro claro -- nunca "aviso" e
     * segue pro plugin falhar longe da causa. Causa do
     * ENOENT: no .deb do JDK, lib/security/cacerts e
     * symlink absoluto pra etc/tls/certs/java/cacerts do
     * Termux, que nao existe dentro da IDE; copiar por
     * cima seguia o link quebrado. Apagar a entrada antes
     * resolve.
     */
    static void ensureTrustStore(Context ctx, File tools,
            File jdk, BuildEngine.Listener log)
            throws Exception {
        File cacerts = new File(jdk, "lib/security/cacerts");
        File marker = new File(tools, ".cacerts-jks");
        if (ToolchainFiles.ok(cacerts, 100000)
                && cacerts.canRead()) {
            if (!marker.isFile()) Files.writeText(marker, "jks");
            return;
        }
        TermuxPackages.Deb deb = TermuxPackages.downloadDeb(
                tools, "ca-certificates-java",
                "certificados SSL", "ca-certificates-java",
                log);
        File dataTar = GradleArchive.extractDebData(
                deb.file, tools);
        File extract = new File(tools, "cacerts-extract");
        Files.deleteRecursive(extract);
        extract.mkdirs();
        GradleArchive.untar(
                GradleArchive.openXz(ctx, tools, dataTar, log),
                extract);
        dataTar.delete();
        File found = null;
        ArrayDeque<File> stack = new ArrayDeque<File>();
        stack.push(extract);
        while (!stack.isEmpty()) {
            File f = stack.pop();
            File[] kids = f.listFiles();
            if (kids == null) continue;
            for (File kid : kids) {
                if (kid.isDirectory()) stack.push(kid);
                else if (kid.getName().equals("cacerts")
                        && kid.length() > 100000) {
                    found = kid;
                }
            }
        }
        if (found == null) {
            throw new IllegalStateException(
                    EngineTexts.t("s_tx_eng_67", "certificados SSL: cacerts ausente no pacote"));
        }
        cacerts.getParentFile().mkdirs();
        // Remove o symlink quebrado do JDK (ou resto parcial);
        // delete() apaga o link, nao o alvo.
        cacerts.delete();
        Files.copy(found, cacerts);
        Files.deleteRecursive(extract);
        ToolchainFiles.require(cacerts, 100000,
                "certificados SSL (cacerts)");
        if (!cacerts.canRead()) {
            throw new IllegalStateException(
                    EngineTexts.t("s_tx_eng_68", "certificados SSL: cacerts sem leitura"));
        }
        Files.writeText(marker, "jks");
        TermuxPackages.clearDebCache(tools,
                "ca-certificates-java");
        log.onLog(EngineTexts.t("s_tx_eng_69", "  certificados SSL prontos ({0})",
                GradleArchive.humanSize(cacerts.length())));
    }
}
