package com.opus.engine.plugin;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Instalacao de plugin: staging + rename (zip invalido nao
 * instala nada e nao estraga a versao anterior), download
 * http(s) com teto/timeout e extracao com tetos anti
 * zip-bomb. A troca do conteudo roda sob o lock do store,
 * como antes.
 */
final class PluginInstaller {

    private final PluginStore store;

    PluginInstaller(PluginStore store) {
        this.store = store;
    }

    /**
     * Instala de um zip. manifest.json na raiz do zip ou
     * dentro de uma unica pasta raiz. Invalido = Exception
     * com mensagem curta e nada instalado.
     */
    PluginInfo installZip(InputStream in,
            String sourceName) throws Exception {
        JSONObject origin = new JSONObject();
        origin.put("type", "zip");
        origin.put("name", safeSourceName(sourceName));
        return installZip(in, origin);
    }


    PluginInfo installZip(InputStream in,
            JSONObject origin) throws Exception {
        synchronized (store) {
            if (in == null) throw new Exception("Zip vazio");
            store.pluginsDir.mkdirs();
            File staging = new File(store.pluginsDir,
                    ".staging-" + System.nanoTime());
            try {
                PluginIntegrity.DigestInputStream digest =
                        new PluginIntegrity.DigestInputStream(in);
                extractZip(digest, staging);
                // Hash do pacote inteiro: drena o que o zip
                // nao consumiu (com o mesmo teto de tamanho).
                byte[] drain = new byte[16384];
                int drained;
                while ((drained = digest.read(drain)) != -1) {
                    if (digest.count > PluginStore.MAX_ZIP_BYTES) {
                        throw new Exception("Zip grande demais");
                    }
                }
                String packageHash = PluginIntegrity.hex(digest.digest.digest());
                File root = contentRoot(staging);
                PluginManifest manifest = PluginManifestParser.parseManifest(
                        new File(root, "manifest.json"));
                PluginManifestParser.validateManifest(manifest, root);
                store.checkCompatible(manifest);
                Map<String, String> fileHashes =
                        PluginIntegrity.hashTree(root);
                String contentHash = PluginIntegrity.contentHash(fileHashes);
                File target = new File(store.pluginsDir, manifest.id);
                File backup = new File(store.pluginsDir,
                        ".old-" + manifest.id + "-" + System.nanoTime());
                boolean hadOld = target.isDirectory();
                store.updating.add(manifest.id);
                try {
                    if (hadOld && !target.renameTo(backup)) {
                        throw new Exception(
                                "Não foi possível atualizar "
                                + manifest.id);
                    }
                    if (!root.renameTo(target)) {
                        if (hadOld) backup.renameTo(target);
                        throw new Exception(
                                "Não foi possível instalar "
                                + manifest.id);
                    }
                    PluginFiles.deleteRecursive(backup);
                    store.integrity.recordInstall(manifest, origin, packageHash,
                            contentHash, fileHashes, hadOld);
                } finally {
                    store.updating.remove(manifest.id);
                }
                return store.get(manifest.id);
            } finally {
                PluginFiles.deleteRecursive(staging);
            }
        }
    }

    /** Baixa um zip http(s) com teto/timeout e instala. */
    PluginInfo installUrl(String url) throws Exception {
        if (url == null) throw new Exception("URL vazia");
        URL parsed;
        try {
            parsed = new URL(url.trim());
        } catch (Exception e) {
            throw new Exception("URL inválida");
        }
        String protocol = parsed.getProtocol();
        if (!"http".equals(protocol) && !"https".equals(protocol)) {
            throw new Exception("Só URL http(s)");
        }
        HttpURLConnection conn =
                (HttpURLConnection) parsed.openConnection();
        conn.setConnectTimeout(10000);
        conn.setReadTimeout(30000);
        conn.setInstanceFollowRedirects(true);
        conn.setRequestProperty("User-Agent", "OpusIDE-Plugins");
        try {
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                throw new Exception("Download falhou (HTTP "
                        + code + ")");
            }
            InputStream in = conn.getInputStream();
            try {
                JSONObject origin = new JSONObject();
                origin.put("type", "url");
                origin.put("url", sanitizeUrl(parsed));
                return installZip(in, origin);
            } finally {
                in.close();
            }
        } finally {
            conn.disconnect();
        }
    }

    /**
     * URL de origem sem credencial: userinfo, query e
     * fragmento fora (query pode carregar token).
     */
    static String sanitizeUrl(URL url) {
        StringBuilder sb = new StringBuilder();
        sb.append(url.getProtocol()).append("://");
        sb.append(url.getHost());
        if (url.getPort() > 0) {
            sb.append(':').append(url.getPort());
        }
        sb.append(url.getPath());
        return sb.toString();
    }

    private static String safeSourceName(String name) {
        if (name == null) return "plugin.zip";
        String base = name.replace('\\', '/');
        int slash = base.lastIndexOf('/');
        if (slash >= 0) base = base.substring(slash + 1);
        base = base.trim();
        if (base.length() == 0) return "plugin.zip";
        return base.length() > 120
                ? base.substring(0, 120) : base;
    }

    private File contentRoot(File staging) throws Exception {
        if (new File(staging, "manifest.json").isFile()) {
            return staging;
        }
        File[] entries = staging.listFiles();
        File single = null;
        int count = 0;
        if (entries != null) {
            for (int i = 0; i < entries.length; i++) {
                String name = entries[i].getName();
                if (name.startsWith("__MACOSX")
                        || ".DS_Store".equals(name)) {
                    continue;
                }
                count++;
                single = entries[i];
            }
        }
        if (count == 1 && single != null && single.isDirectory()
                && new File(single, "manifest.json").isFile()) {
            return single;
        }
        throw new Exception("manifest.json não encontrado");
    }

    private void extractZip(InputStream in, File staging)
            throws Exception {
        staging.mkdirs();
        CountingInputStream counting =
                new CountingInputStream(in, PluginStore.MAX_ZIP_BYTES);
        ZipInputStream zip = new ZipInputStream(counting);
        long total = 0;
        int entries = 0;
        byte[] buffer = new byte[16384];
        try {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                entries++;
                if (entries > PluginStore.MAX_ENTRIES) {
                    throw new Exception("Zip com arquivos demais");
                }
                String name = entry.getName();
                if (name == null) continue;
                String rel = PluginManifestParser.safeRelative(name);
                if (rel == null) {
                    if (name.contains("..")
                            || name.startsWith("/")
                            || name.contains("\\..")
                            || name.contains(":")) {
                        throw new Exception(
                                "Zip com caminho inseguro: "
                                        + name);
                    }
                    continue;
                }
                File out = new File(staging, rel);
                if (entry.isDirectory() || name.endsWith("/")) {
                    out.mkdirs();
                    continue;
                }
                File parent = out.getParentFile();
                if (parent != null) parent.mkdirs();
                long fileBytes = 0;
                OutputStream os = new FileOutputStream(out);
                try {
                    int n;
                    while ((n = zip.read(buffer)) != -1) {
                        fileBytes += n;
                        total += n;
                        if (fileBytes > PluginStore.MAX_FILE_BYTES) {
                            throw new Exception(
                                    "Arquivo grande demais: "
                                            + rel);
                        }
                        if (total > PluginStore.MAX_TOTAL_BYTES) {
                            throw new Exception(
                                    "Plugin grande demais");
                        }
                        os.write(buffer, 0, n);
                    }
                } finally {
                    os.close();
                }
            }
        } catch (IOException e) {
            if (counting.exceeded) {
                throw new Exception("Zip grande demais");
            }
            throw new Exception("Zip inválido: "
                    + PluginFiles.shortMessage(e));
        }
        // Sem zip.close(): fecharia o stream de baixo e o
        // chamador ainda drena/hash o resto do pacote.
        if (entries == 0) throw new Exception("Zip vazio");
    }

    private static final class CountingInputStream
            extends InputStream {
        private final InputStream in;
        private final long max;
        private long count;
        boolean exceeded;

        CountingInputStream(InputStream in, long max) {
            this.in = in;
            this.max = max;
        }

        @Override public int read() throws IOException {
            int b = in.read();
            if (b != -1) add(1);
            return b;
        }

        @Override public int read(byte[] b, int off, int len)
                throws IOException {
            int n = in.read(b, off, len);
            if (n > 0) add(n);
            return n;
        }

        private void add(long n) throws IOException {
            count += n;
            if (count > max) {
                exceeded = true;
                throw new IOException("limite excedido");
            }
        }
    }

}
