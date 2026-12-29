package com.opus.engine.github;

import com.opus.engine.GithubImport;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Enumeration;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * URL, download do zip do branch (progresso + cancelamento)
 * e extracao segura direto na pasta do projeto, removendo
 * a pasta raiz "repo-branch/" que o GitHub poe no zip.
 * Nenhum arquivo do repositorio e alterado na extracao.
 */
public final class GithubRepo {

    /** Teto do zip baixado (mantido do clone antigo). */
    public static final long MAX_ZIP_BYTES = 300L * 1024 * 1024;

    private GithubRepo() {}

    public static String[] parseUrl(String url) throws IOException {
        String clean = url == null ? "" : url.trim();
        int cut = clean.length();
        int query = clean.indexOf('?');
        if (query >= 0) cut = Math.min(cut, query);
        int fragment = clean.indexOf('#');
        if (fragment >= 0) cut = Math.min(cut, fragment);
        clean = clean.substring(0, cut);
        clean = clean.replaceFirst("^https?://(www\\.)?github\\.com/", "");
        clean = clean.replaceFirst("^(www\\.)?github\\.com/", "");
        clean = clean.replaceFirst("^git@github\\.com:", "");
        clean = clean.replaceFirst("/+$", "");
        String[] parts = clean.split("/");
        if (parts.length < 2) {
            throw new IOException("URL do GitHub inválida. Ex.: "
                    + "https://github.com/usuario/repositorio");
        }
        String owner = parts[0].trim();
        String repo = parts[1].trim().replaceFirst("\\.git$", "");
        if (!owner.matches("[\\w.-]+") || !repo.matches("[\\w.-]+")) {
            throw new IOException("URL do GitHub inválida. Ex.: "
                    + "https://github.com/usuario/repositorio");
        }
        return new String[]{owner, repo};
    }

    static void checkCancel(AtomicBoolean cancel) throws IOException {
        if (cancel != null && cancel.get()) {
            throw new IOException(GithubImport.CANCELLED_MESSAGE);
        }
    }

    static void emit(GithubImport.Progress progress, String phase,
                     long done, long total) {
        if (progress == null) return;
        try {
            progress.update(phase, done, total);
        } catch (Throwable ignored) {
            // Progresso da UI nunca derruba o clone.
        }
    }

    /**
     * Baixa o zip com progresso em bytes (total 0 quando o
     * servidor nao informa o tamanho). Retorna false em 404
     * (branch inexistente, para tentar o proximo).
     */
    public static boolean download(String address, File target,
            GithubImport.Progress progress, AtomicBoolean cancel)
            throws IOException {
        checkCancel(cancel);
        HttpURLConnection connection = (HttpURLConnection)
                new URL(address).openConnection();
        connection.setConnectTimeout(20000);
        connection.setReadTimeout(60000);
        connection.setRequestProperty("User-Agent", "OpusIDE");
        try {
            int code = connection.getResponseCode();
            if (code == 404) return false;
            if (code < 200 || code >= 300) {
                throw new IOException("GitHub respondeu HTTP " + code);
            }
            long total = 0;
            String length = connection.getHeaderField("Content-Length");
            if (length != null) {
                try {
                    total = Long.parseLong(length.trim());
                } catch (Exception ignored) {}
            }
            if (total > MAX_ZIP_BYTES) {
                throw new IOException("Repositório grande demais "
                        + "(>300 MB)");
            }
            emit(progress, "download", 0, total);
            InputStream in = connection.getInputStream();
            FileOutputStream out = new FileOutputStream(target);
            try {
                byte[] buffer = new byte[65536];
                int read;
                long done = 0;
                long lastEmit = 0;
                long lastTime = System.currentTimeMillis();
                while ((read = in.read(buffer)) > 0) {
                    checkCancel(cancel);
                    out.write(buffer, 0, read);
                    done += read;
                    if (done > MAX_ZIP_BYTES) {
                        throw new IOException(
                                "Repositório grande demais (>300 MB)");
                    }
                    long now = System.currentTimeMillis();
                    if (done - lastEmit >= 262144
                            || now - lastTime >= 150) {
                        emit(progress, "download", done, total);
                        lastEmit = done;
                        lastTime = now;
                    }
                }
                emit(progress, "download", done,
                        total > 0 ? total : done);
            } finally {
                in.close();
                out.close();
            }
            return target.length() > 0;
        } finally {
            connection.disconnect();
        }
    }

    /**
     * Extrai o zip na pasta destino como ele e: mesma
     * estrutura nativa do repo, sem converter nada. A pasta
     * raiz "repo-branch/" do zip do GitHub e removida do
     * caminho. Progresso em entradas extraidas/total.
     * Anti zip-slip: nada sai da pasta destino.
     */
    public static void unzip(File zip, File target,
            GithubImport.Progress progress, AtomicBoolean cancel)
            throws IOException {
        checkCancel(cancel);
        ZipFile zipFile = new ZipFile(zip);
        try {
            long total = zipFile.size();
            String prefix = topPrefix(zipFile);
            String base = target.getCanonicalPath();
            long done = 0;
            long lastTime = System.currentTimeMillis();
            emit(progress, "extract", 0, total);
            Enumeration<? extends ZipEntry> entries = zipFile.entries();
            byte[] buffer = new byte[65536];
            while (entries.hasMoreElements()) {
                checkCancel(cancel);
                ZipEntry entry = entries.nextElement();
                String name = entry.getName();
                if (!prefix.isEmpty() && name.startsWith(prefix)) {
                    name = name.substring(prefix.length());
                }
                done++;
                if (!name.isEmpty()) {
                    File file = new File(target, name);
                    String path = file.getCanonicalPath();
                    if (path.equals(base)
                            || path.startsWith(base + File.separator)) {
                        if (entry.isDirectory()) {
                            file.mkdirs();
                        } else {
                            File parent = file.getParentFile();
                            if (parent != null) parent.mkdirs();
                            InputStream in =
                                    zipFile.getInputStream(entry);
                            FileOutputStream out =
                                    new FileOutputStream(file);
                            try {
                                int read;
                                while ((read = in.read(buffer)) > 0) {
                                    checkCancel(cancel);
                                    out.write(buffer, 0, read);
                                }
                            } finally {
                                in.close();
                                out.close();
                            }
                            long time = entry.getTime();
                            if (time > 0) file.setLastModified(time);
                        }
                    }
                }
                long now = System.currentTimeMillis();
                if (done == total || now - lastTime >= 100) {
                    emit(progress, "extract", done, total);
                    lastTime = now;
                }
            }
            emit(progress, "extract", total, total);
        } finally {
            zipFile.close();
        }
    }

    /** Pasta raiz comum do zip ("repo-branch/"), ou "". */
    private static String topPrefix(ZipFile zipFile) {
        Enumeration<? extends ZipEntry> entries = zipFile.entries();
        if (!entries.hasMoreElements()) return "";
        String first = entries.nextElement().getName();
        int slash = first.indexOf('/');
        if (slash <= 0) return "";
        return first.substring(0, slash + 1);
    }
}
