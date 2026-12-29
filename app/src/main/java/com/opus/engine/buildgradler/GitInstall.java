package com.opus.engine.buildgradler;

import com.opus.engine.BuildEngine;
import com.opus.engine.EngineTexts;
import com.opus.engine.Files;
import com.opus.engine.NativeBin;

import android.content.Context;

import java.io.File;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Git de verdade nas ferramentas. Projeto avancado chama
 * git no build.gradle (providers.exec git rev-parse HEAD
 * pra GIT_HASH): ignoreExitValue cobre saida de erro,
 * nao binario ausente -- sem git no PATH a avaliacao do
 * projeto morre. Pacote oficial do Termux + fecho de
 * .so (readelf NEEDED conferido nos .deb reais: git ->
 * pcre2/z/iconv/crypto.so.4; git-remote-http ->
 * curl/expat; libcurl -> nghttp2/nghttp3/ngtcp2
 * (+crypto_ossl)/ssh2/ssl/crypto/zstd/z; z e iconv ja
 * vem nas libs do JDK). less+ncurses: pager que o git
 * declara como dep, opcional aqui -- se falhar, o git
 * segue sem pager em vez de derrubar a preparacao.
 * Layout tools/git/{bin,libexec,share} com as .so em
 * tools/lib (mesmo LD_LIBRARY_PATH do resto); provado
 * fora do prefixo do Termux com GIT_EXEC_PATH e
 * GIT_TEMPLATE_DIR apontando pra dentro da IDE.
 * Versoes resolvidas pelo indice Termux: o pool e
 * rolante e versao pinada sai do repositorio (404).
 */
final class GitInstall {

    private GitInstall() {}

    // Nomes de pacote no indice; a versao atual vem de la.
    private static final String[] PACKAGES = {
        "git",
        "pcre2",
        "openssl",
        "libcurl",
        "libexpat",
        "libnghttp2",
        "libnghttp3",
        "libngtcp2",
        "libssh2",
        "zstd",
        "ca-certificates",
        "less",
        "ncurses",
    };

    // Pager e a lib dele: sem eles o git funciona, so o
    // pager nao. Falha aqui nao derruba a preparacao.
    private static boolean optional(String name) {
        return "less".equals(name) || "ncurses".equals(name);
    }

    /**
     * Git pronto de verdade: marcador + binario + helpers
     * + templates + fecho de .so presente. O marcador
     * guarda a versao instalada (qualquer uma valida:
     * presenca conferida nao baixa de novo so porque o
     * indice andou).
     */
    static boolean gitOk(File tools) {
        File git = new File(tools, "git");
        File marker = new File(tools, ".git-ok");
        try {
            if (!marker.isFile()
                    || Files.readText(marker).trim().isEmpty()) {
                return false;
            }
        } catch (Exception e) {
            return false;
        }
        return ToolchainFiles.ok(new File(git, "bin/git"),
                        1000000)
                && ToolchainFiles.ok(new File(git,
                        "libexec/git-core/git-rev-parse"), 1000)
                && ToolchainFiles.ok(new File(git,
                        "libexec/git-core/git-remote-http"),
                        10000)
                && new File(git, "share/git-core/templates")
                        .isDirectory()
                && missingLibs(tools).isEmpty();
    }

    /** .so do fecho que faltam, nomeadas pro erro. */
    private static List<String> missingLibs(File tools) {
        File lib = new File(tools, "lib");
        String[][] needed = {
            {"libpcre2-8.so", "10000"},
            {"libcrypto.so.4", "100000"},
            {"libssl.so.4", "10000"},
            {"libcurl.so", "100000"},
            {"libexpat.so.1", "10000"},
            {"libnghttp2.so", "10000"},
            {"libnghttp3.so", "10000"},
            {"libngtcp2.so", "10000"},
            {"libngtcp2_crypto_ossl.so", "1000"},
            {"libssh2.so", "10000"},
            {"libzstd.so.1", "10000"},
        };
        List<String> missing = new ArrayList<String>();
        for (String[] entry : needed) {
            if (!ToolchainFiles.ok(new File(lib, entry[0]),
                    Long.parseLong(entry[1]))) {
                missing.add(entry[0]);
            }
        }
        return missing;
    }

    static File ensureGit(Context ctx, File tools,
            BuildEngine.Listener log) throws Exception {
        File git = new File(tools, "git");
        if (gitOk(tools)) {
            NativeBin.pruneSystemShadowLibs(
                    new File(tools, "lib"));
            // Instalacao anterior a paridade de ambiente:
            // git sem bundle CA nao faz HTTPS (o caminho
            // compilado aponta pro prefixo do Termux,
            // ilegivel de outro uid). So o pacote que
            // falta entra, sem reinstalar o conjunto.
            ensureCaBundle(ctx, tools, git, log);
            return git;
        }
        File marker = new File(tools, ".git-ok");
        marker.delete();
        File lib = new File(tools, "lib");
        lib.mkdirs();
        log.onLog(EngineTexts.t("s_tx_eng_70", "  git e bibliotecas ({0} pacotes)", PACKAGES.length));
        List<String> failed = new ArrayList<String>();
        String gitVersion = null;
        for (String name : PACKAGES) {
            try {
                String version = installPackage(
                        ctx, tools, git, lib, name, log);
                if ("git".equals(name)) gitVersion = version;
            } catch (Exception e) {
                if (optional(name)) {
                    log.onLog("  " + name + " (pager do git,"
                            + " opcional) falhou: "
                            + ToolchainFiles.shortReason(e)
                            + "; git segue sem pager");
                } else {
                    // Isolado: o resto instala, o erro final
                    // nomeia so o que faltou e o cache segura
                    // o que ja baixou pra retomada.
                    failed.add(name);
                    log.onLog("  " + name
                            + " (biblioteca do git) falhou: "
                            + ToolchainFiles.shortReason(e)
                            + "; seguindo com os demais");
                }
            }
        }
        if (!failed.isEmpty()) {
            throw new IllegalStateException(
                    "git nao instalou: "
                    + NativeLibsInstall.join(failed)
                    + "; rode a preparacao de novo, o que ja"
                    + " baixou fica em cache");
        }
        ToolchainFiles.markExecutable(new File(git, "bin"));
        ToolchainFiles.markExecutable(new File(git, "libexec"));
        ToolchainFiles.require(new File(git, "bin/git"),
                1000000, "git " + gitVersion);
        if (!new File(git, "share/git-core/templates")
                .isDirectory()) {
            throw new IllegalStateException(
                    EngineTexts.t("s_tx_eng_71", "git sem templates"));
        }
        Files.writeText(marker,
                gitVersion == null ? "ok" : gitVersion);
        if (!gitOk(tools)) {
            marker.delete();
            throw new IllegalStateException(
                    EngineTexts.t("s_tx_eng_72", "git incompleto (.so faltando)")
                    + ": " + NativeLibsInstall.join(
                            missingLibs(tools)));
        }
        TermuxPackages.clearDebCache(tools, PACKAGES);
        return git;
    }

    /** Bundle CA do git dentro da IDE. */
    static File certFile(File tools) {
        return new File(tools, "git/etc/tls/cert.pem");
    }

    private static boolean caBundleOk(File tools) {
        return ToolchainFiles.ok(certFile(tools), 50000);
    }

    /**
     * Bundle CA presente ou instala so ele: e a peca de
     * ambiente que o sistema daria ao git/curl no
     * Android Studio (cert store do SO). Sem ele, clone
     * HTTPS de submodulo e git de rede no build falham
     * no TLS sem a causa aparecer perto do erro.
     */
    private static void ensureCaBundle(Context ctx,
            File tools, File git,
            BuildEngine.Listener log) throws Exception {
        if (caBundleOk(tools)) return;
        log.onLog(EngineTexts.t("s_tx_eng_222",
                "  certificados CA do git (HTTPS)"));
        installPackage(ctx, tools, git,
                new File(tools, "lib"),
                "ca-certificates", log);
        if (!caBundleOk(tools)) {
            throw new IllegalStateException(
                    EngineTexts.t("s_tx_eng_221",
                            "certificados CA do git ausentes"
                                    + " apos instalar"));
        }
    }

    /** Baixa e instala um pacote; devolve a versao. */
    private static String installPackage(Context ctx,
            File tools, File git, File lib, String name,
            BuildEngine.Listener log) throws Exception {
        TermuxPackages.Deb deb = TermuxPackages.downloadDeb(
                tools, name, name,
                "git".equals(name)
                        ? "Termux" : "biblioteca do git",
                log);
        File dataTar = GradleArchive.extractDebData(
                deb.file, tools);
        InputStream xz = GradleArchive.openXz(
                ctx, tools, dataTar, log);
        File staging = new File(tools, "git-staging");
        Files.deleteRecursive(staging);
        staging.mkdirs();
        try {
            GradleArchive.untar(xz, staging);
            dataTar.delete();
            File usr = new File(staging,
                    "data/data/com.termux/files/usr");
            // Binarios que o build pode chamar: git, os
            // git-* da raiz do pacote, scalar e o pager.
            File usrBin = new File(usr, "bin");
            File[] bins = usrBin.listFiles();
            if (bins != null) {
                for (File bin : bins) {
                    String binName = bin.getName();
                    if (binName.equals("git")
                            || binName.startsWith("git-")
                            || binName.equals("scalar")
                            || binName.equals("less")) {
                        File dest = new File(git,
                                "bin/" + binName);
                        dest.getParentFile().mkdirs();
                        dest.delete();
                        Files.copy(bin, dest);
                        dest.setExecutable(true);
                    }
                }
            }
            // Helpers e templates: arvore inteira com os
            // symlinks relativos preservados (git-rev-parse
            // -> ../../bin/git resolve no layout novo;
            // copiar seguindo o link multiplicaria o
            // binario de 3,6 MB por ~150 nomes).
            ToolchainFiles.copyTreePreservingLinks(
                    new File(usr, "libexec/git-core"),
                    new File(git, "libexec/git-core"));
            ToolchainFiles.copyTreePreservingLinks(
                    new File(usr, "share/git-core"),
                    new File(git, "share/git-core"));
            // etc/tls: bundle CA (ca-certificates) e
            // openssl.cnf (openssl). Sem o bundle dentro
            // da IDE, git/curl HTTPS morrem no TLS: o
            // caminho compilado e o prefixo do Termux,
            // que outro uid nao le. Ambiente aponta
            // GIT_SSL_CAINFO/SSL_CERT_FILE pra ca.
            File tls = new File(usr, "etc/tls");
            if (tls.isDirectory()) {
                ToolchainFiles.copyTreePreservingLinks(
                        tls, new File(git, "etc/tls"));
            }
            // .so pro tools/lib, mesmo materializar das
            // libs nativas: nome versionado do DT_NEEDED
            // vira copia de verdade.
            ToolchainFiles.installSharedLibs(
                    new File(usr, "lib"), lib, false, name);
        } finally {
            Files.deleteRecursive(staging);
        }
        return deb.version;
    }
}
