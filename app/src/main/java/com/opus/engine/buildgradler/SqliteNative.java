package com.opus.engine.buildgradler;

import com.opus.engine.BuildEngine;
import com.opus.engine.EngineTexts;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * .so Android (bionic) do sqlite-jdbc oficial, pra
 * annotation processor que carrega nativo glibc no
 * daemon (Room antigo traz sqlite-jdbc 3.36.0, cuja
 * .so Linux/aarch64 pede libc.so.6 e o dlopen morre
 * no Android). O jar default do xerial >= 3.40 traz
 * org/sqlite/native/Linux-Android/aarch64; extrai so
 * ela e o loader oficial e apontado pra ca via
 * org.sqlite.lib.path (a deteccao de Android do
 * loader falha no daemon: uname toybox nao responde
 * Android, entao forcar a versao sozinho nao basta).
 * Cache em tools/, baixado so quando a correcao liga.
 * Maven Central e imutavel: versao pinada nao sai do
 * repositorio como no pool rolante do Termux.
 */
final class SqliteNative {

    private SqliteNative() {}

    static File ensureSqliteAndroidNative(File tools,
            BuildEngine.Listener log) throws Exception {
        File dir = new File(tools, "sqlite-jdbc/native");
        File so = new File(dir, "libsqlitejdbc.so");
        if (ToolchainFiles.ok(so, 500000)) return dir;
        dir.mkdirs();
        File jar = new File(tools, "sqlite-jdbc-3.41.2.2.jar");
        ToolchainFiles.downloadWithRetry(
                "https://repo1.maven.org/maven2/org/xerial/"
                        + "sqlite-jdbc/3.41.2.2/"
                        + "sqlite-jdbc-3.41.2.2.jar",
                jar, "sqlite-jdbc 3.41.2.2 (Maven Central)",
                log);
        String entry = "org/sqlite/native/Linux-Android/"
                + "aarch64/libsqlitejdbc.so";
        File part = new File(dir, "libsqlitejdbc.so.part");
        boolean found = false;
        ZipInputStream zip = new ZipInputStream(
                new BufferedInputStream(
                        new FileInputStream(jar)));
        try {
            ZipEntry e;
            byte[] buffer = new byte[65536];
            while ((e = zip.getNextEntry()) != null) {
                if (!entry.equals(e.getName())) continue;
                FileOutputStream out =
                        new FileOutputStream(part);
                int read;
                while ((read = zip.read(buffer)) > 0) {
                    out.write(buffer, 0, read);
                }
                out.close();
                found = true;
                break;
            }
        } finally {
            zip.close();
            jar.delete();
        }
        if (!found || !ToolchainFiles.ok(part, 500000)) {
            part.delete();
            throw new IllegalStateException(
                    "sqlite-jdbc 3.41.2.2 sem " + entry);
        }
        so.delete();
        if (!part.renameTo(so)) {
            throw new IllegalStateException(
                    "nao consegui instalar " + so);
        }
        log.onLog(EngineTexts.t("s_tx_eng_63", "  sqlite-jdbc Android pronto (3.41.2.2)"));
        return dir;
    }
}
