package com.opus.engine.plugin;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Integridade do conteudo instalado: hash por arquivo
 * gravado na instalacao e conferido no start/UI.
 */
final class PluginIntegrity {

    private final PluginStore store;

    PluginIntegrity(PluginStore store) {
        this.store = store;
    }

    /**
     * Verifica o conteudo instalado contra o hash gravado
     * na instalacao. Arquivo gravado alterado/sumido ou
     * virado symlink pra fora = Exception nomeada (nao
     * iniciar). Arquivo extra (cache do plugin) nao conta.
     * Plugin legado sem hash: grava o atual e devolve
     * "recorded" (confianca no primeiro uso, pra nao
     * quebrar quem ja estava instalado). "ok" se confere.
     */
    String verifyIntegrity(String id)
            throws Exception {
        File dir = store.pluginDir(id);
        if (dir == null || !dir.isDirectory()) {
            throw new Exception("Plugin não instalado: " + id);
        }
        Map<String, JSONObject> state = store.stateOps.readState();
        JSONObject entry = state.get(id);
        JSONObject files = entry == null ? null
                : entry.optJSONObject("files");
        if (files == null || files.length() == 0) {
            Map<String, String> hashes = hashTree(dir);
            JSONObject newEntry = PluginStateFile.entryFor(state, id);
            try {
                newEntry.put("files", new JSONObject(hashes));
                newEntry.put("contentSha256",
                        contentHash(hashes));
            } catch (Exception ignored) {}
            store.stateOps.writeState(state);
            return "recorded";
        }
        String error = integrityError(dir, files);
        if (error != null) throw new Exception(error);
        return "ok";
    }

    /**
     * Erro de integridade sem gravar nada, ou null se
     * confere / nao ha hash gravado (legado). Pra UI.
     */
    String checkIntegrity(String id) {
        File dir = store.pluginDir(id);
        if (dir == null || !dir.isDirectory()) {
            return "Plugin não instalado: " + id;
        }
        JSONObject entry = store.stateOps.readState().get(id);
        JSONObject files = entry == null ? null
                : entry.optJSONObject("files");
        if (files == null || files.length() == 0) return null;
        return integrityError(dir, files);
    }

    private String integrityError(File dir, JSONObject files) {
        JSONArray names = files.names();
        if (names == null) return null;
        for (int i = 0; i < names.length(); i++) {
            String rel = names.optString(i, "");
            String expected = files.optString(rel, "");
            File file = PluginPaths.canonicalInside(dir, rel);
            if (file == null || !file.isFile()) {
                return "Integridade falhou: arquivo sumiu "
                        + "ou saiu da pasta do plugin: " + rel
                        + " (reinstale o plugin)";
            }
            String actual;
            try {
                actual = hashFile(file);
            } catch (Exception e) {
                return "Integridade falhou: não foi "
                        + "possível ler " + rel;
            }
            if (!expected.equals(actual)) {
                return "Integridade falhou: arquivo "
                        + "alterado após a instalação: " + rel
                        + " (reinstale o plugin)";
            }
        }
        return null;
    }

    void recordInstall(PluginManifest manifest,
            JSONObject origin, String packageHash,
            String contentHash, Map<String, String> fileHashes,
            boolean hadOld) {
        Map<String, JSONObject> state = store.stateOps.readState();
        JSONObject entry = PluginStateFile.entryFor(state, manifest.id);
        long now = System.currentTimeMillis();
        try {
            entry.put("origin", origin);
            entry.put("packageSha256", packageHash);
            entry.put("contentSha256", contentHash);
            entry.put("files", new JSONObject(fileHashes));
            if (!entry.has("installedAt") || !hadOld
                    && entry.optLong("installedAt", 0) == 0) {
                entry.put("installedAt", now);
            }
            entry.put("updatedAt", now);
            JSONArray history =
                    entry.optJSONArray("history");
            if (history == null) history = new JSONArray();
            JSONObject item = new JSONObject();
            item.put("version", manifest.version == null
                    ? "" : manifest.version);
            item.put("at", now);
            item.put("origin", origin);
            item.put("packageSha256", packageHash);
            history.put(item);
            while (history.length() > PluginStore.MAX_HISTORY) {
                history.remove(0);
            }
            entry.put("history", history);
        } catch (Exception ignored) {}
        store.stateOps.writeState(state);
    }

    /** Mapa caminho-relativo -> sha256 de todo arquivo. */
    static Map<String, String> hashTree(File root)
            throws Exception {
        Map<String, String> out =
                new LinkedHashMap<String, String>();
        collectHashes(root, root, out);
        return out;
    }

    private static void collectHashes(File root, File dir,
            Map<String, String> out) throws Exception {
        File[] children = dir.listFiles();
        if (children == null) return;
        List<File> sorted = new ArrayList<File>();
        for (int i = 0; i < children.length; i++) {
            sorted.add(children[i]);
        }
        Collections.sort(sorted, new Comparator<File>() {
            @Override public int compare(File a, File b) {
                return a.getName().compareTo(b.getName());
            }
        });
        for (int i = 0; i < sorted.size(); i++) {
            File child = sorted.get(i);
            if (child.isDirectory()) {
                collectHashes(root, child, out);
            } else if (child.isFile()) {
                String rel = root.toURI().relativize(
                        child.toURI()).getPath();
                out.put(rel, hashFile(child));
            }
        }
    }

    static String contentHash(
            Map<String, String> fileHashes) throws Exception {
        List<String> paths =
                new ArrayList<String>(fileHashes.keySet());
        Collections.sort(paths);
        MessageDigest digest =
                MessageDigest.getInstance("SHA-256");
        for (int i = 0; i < paths.size(); i++) {
            String line = paths.get(i) + "\n"
                    + fileHashes.get(paths.get(i)) + "\n";
            digest.update(line.getBytes(PluginStore.UTF8));
        }
        return hex(digest.digest());
    }

    private static String hashFile(File file) throws Exception {
        MessageDigest digest =
                MessageDigest.getInstance("SHA-256");
        InputStream in = new FileInputStream(file);
        try {
            byte[] buffer = new byte[16384];
            int n;
            while ((n = in.read(buffer)) != -1) {
                digest.update(buffer, 0, n);
            }
        } finally {
            in.close();
        }
        return hex(digest.digest());
    }

    static String hex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (int i = 0; i < bytes.length; i++) {
            sb.append(Character.forDigit(
                    (bytes[i] >> 4) & 0xf, 16));
            sb.append(Character.forDigit(bytes[i] & 0xf, 16));
        }
        return sb.toString();
    }

    static final class DigestInputStream
            extends InputStream {
        private final InputStream in;
        final MessageDigest digest;
        long count;

        DigestInputStream(InputStream in) throws Exception {
            this.in = in;
            this.digest = MessageDigest.getInstance("SHA-256");
        }

        @Override public int read() throws IOException {
            int b = in.read();
            if (b != -1) {
                digest.update((byte) b);
                count++;
            }
            return b;
        }

        @Override public int read(byte[] b, int off, int len)
                throws IOException {
            int n = in.read(b, off, len);
            if (n > 0) {
                digest.update(b, off, n);
                count += n;
            }
            return n;
        }
    }

}
