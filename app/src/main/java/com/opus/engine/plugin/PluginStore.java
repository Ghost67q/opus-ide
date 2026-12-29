package com.opus.engine.plugin;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.InputStream;
import java.net.URL;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Plugins instalados e estado do usuario.
 *
 *   filesDir/plugins/<id>/       conteudo do zip
 *   filesDir/plugins/state.json  blocked/granted/meta,
 *                                origem, hashes, historico
 *   filesDir/plugin-data/<id>/   dados do plugin (storage),
 *                                fora da pasta instalada:
 *                                atualizar/reinstalar nao
 *                                apaga
 *
 * Instalacao e staging + rename: zip invalido nao instala
 * nada e nao estraga a versao anterior do mesmo id.
 * Reinstalar o mesmo id atualiza o conteudo e mantem
 * bloqueio, permissoes concedidas, meta, historico e
 * storage. engines.opus incompativel (quando a versao da
 * IDE foi informada) recusa antes de tocar a versao atual.
 */
public final class PluginStore {

    /** Tetos do zip (zip-bomb nao passa). */
    public static final int MAX_ENTRIES = 2000;
    public static final long MAX_ZIP_BYTES = 32L * 1024 * 1024;
    public static final long MAX_TOTAL_BYTES = 64L * 1024 * 1024;
    public static final long MAX_FILE_BYTES = 32L * 1024 * 1024;
    public static final int MAX_ICON_DATA_CHARS = 32768;
    public static final int MAX_DESCRIPTION_CHARS = 500;
    public static final int MAX_HISTORY = 20;
    public static final int MAX_CONTRIBUTES = 50;

    static final Charset UTF8 = Charset.forName("UTF-8");

    final File filesDir;
    final File pluginsDir;
    final File dataRoot;
    final File stateFile;
    final Map<String, PluginStorage> storages =
            new LinkedHashMap<String, PluginStorage>();
    final Set<String> updating =
            new HashSet<String>();
    String ideVersion;
    final PluginInstaller installer;
    final PluginIntegrity integrity;
    final PluginStateFile stateOps;

    public PluginStore(File filesDir) {
        this(filesDir, null);
    }

    /**
     * ideVersion (ex.: "18.178") liga a validacao de
     * engines.opus na instalacao e no start. Sem ela,
     * engines e so exposto no manifest (compatibilidade
     * com quem ainda nao passa a versao).
     */
    public PluginStore(File filesDir, String ideVersion) {
        this.filesDir = filesDir;
        this.pluginsDir = new File(filesDir, "plugins");
        this.dataRoot = new File(filesDir, "plugin-data");
        this.stateFile = new File(pluginsDir, "state.json");
        this.ideVersion = ideVersion;
        this.installer = new PluginInstaller(this);
        this.integrity = new PluginIntegrity(this);
        this.stateOps = new PluginStateFile(this);
    }

    public synchronized void setIdeVersion(String version) {
        this.ideVersion = version;
    }

    public synchronized String ideVersion() {
        return ideVersion;
    }

    public File pluginsDir() {
        return pluginsDir;
    }

    /** Pasta do plugin; null se o id nao e slug seguro. */
    public File pluginDir(String id) {
        if (!PluginManifestParser.isSafeId(id)) return null;
        return new File(pluginsDir, id);
    }

    /** Pasta de dados (storage); null se id inseguro. */
    public File dataDir(String id) {
        if (!PluginManifestParser.isSafeId(id)) return null;
        return new File(dataRoot, id);
    }

    /** Storage persistente do plugin (instancia unica). */
    public synchronized PluginStorage storage(String id)
            throws Exception {
        File dir = dataDir(id);
        if (dir == null) {
            throw new Exception("Plugin inválido: " + id);
        }
        PluginStorage storage = storages.get(id);
        if (storage == null) {
            storage = new PluginStorage(dir);
            storages.put(id, storage);
        }
        return storage;
    }

    public synchronized List<PluginInfo> list() {
        List<PluginInfo> out = new ArrayList<PluginInfo>();
        File[] dirs = pluginsDir.listFiles();
        if (dirs == null) return out;
        Map<String, JSONObject> state = stateOps.readState();
        for (int i = 0; i < dirs.length; i++) {
            File dir = dirs[i];
            if (!dir.isDirectory()) continue;
            if (!PluginManifestParser.isSafeId(dir.getName())) continue;
            PluginManifest manifest = PluginManifestParser.readManifest(dir);
            if (manifest == null) continue;
            if (!dir.getName().equals(manifest.id)) continue;
            out.add(stateOps.toInfo(dir, manifest, state.get(manifest.id)));
        }
        Collections.sort(out, new Comparator<PluginInfo>() {
            @Override public int compare(PluginInfo a, PluginInfo b) {
                String an = a.manifest.name == null ? "" : a.manifest.name;
                String bn = b.manifest.name == null ? "" : b.manifest.name;
                int c = an.compareToIgnoreCase(bn);
                return c != 0 ? c
                        : a.manifest.id.compareTo(b.manifest.id);
            }
        });
        return out;
    }

    public synchronized PluginInfo get(String id) {
        File dir = pluginDir(id);
        if (dir == null || !dir.isDirectory()) return null;
        PluginManifest manifest = PluginManifestParser.readManifest(dir);
        if (manifest == null || !id.equals(manifest.id)) return null;
        return stateOps.toInfo(dir, manifest, stateOps.readState().get(id));
    }

    /**
     * Instala de um zip. manifest.json na raiz do zip ou
     * dentro de uma unica pasta raiz. Invalido = Exception
     * com mensagem curta e nada instalado.

    // ---------- instalacao (PluginInstaller) ----------

    /**
     * Instala de um zip. manifest.json na raiz do zip ou
     * dentro de uma unica pasta raiz. Invalido = Exception
     * com mensagem curta e nada instalado.
     */
    public synchronized PluginInfo installZip(InputStream in,
            String sourceName) throws Exception {
        return installer.installZip(in, sourceName);
    }

    /** Baixa um zip http(s) com teto/timeout e instala. */
    public PluginInfo installUrl(String url) throws Exception {
        return installer.installUrl(url);
    }

    /**
     * URL de origem sem credencial: userinfo, query e
     * fragmento fora (query pode carregar token).
     */
    public static String sanitizeUrl(URL url) {
        return PluginInstaller.sanitizeUrl(url);
    }


    /**
     * Remove o plugin instalado e o estado dele. Os dados
     * (storage) FICAM: reinstalar o mesmo id recupera.
     * Apagar dado e deleteData(id), decisao separada.
     */
    public synchronized boolean delete(String id) {
        File dir = pluginDir(id);
        if (dir == null || !dir.isDirectory()) return false;
        PluginFiles.deleteRecursive(dir);
        Map<String, JSONObject> state = stateOps.readState();
        if (state.remove(id) != null) stateOps.writeState(state);
        return !dir.exists();
    }

    /** Apaga os dados persistentes (storage) do plugin. */
    public synchronized boolean deleteData(String id) {
        File dir = dataDir(id);
        if (dir == null) return false;
        storages.remove(id);
        PluginFiles.deleteRecursive(dir);
        return !dir.exists();
    }

    public synchronized void setBlocked(String id, boolean blocked) {
        if (!PluginManifestParser.isSafeId(id)) return;
        Map<String, JSONObject> state = stateOps.readState();
        JSONObject entry = PluginStateFile.entryFor(state, id);
        try {
            entry.put("blocked", blocked);
        } catch (Exception ignored) {}
        stateOps.writeState(state);
    }

    public synchronized void setGranted(String id,
            String permission, boolean granted) {
        if (!PluginManifestParser.isSafeId(id)
                || !PluginPermissions.isKnown(permission)) {
            return;
        }
        Map<String, JSONObject> state = stateOps.readState();
        JSONObject entry = PluginStateFile.entryFor(state, id);
        Set<String> set = PluginStateFile.grantedSet(entry);
        if (granted) set.add(permission);
        else set.remove(permission);
        try {
            entry.put("granted", new JSONArray(
                    new ArrayList<String>(set)));
        } catch (Exception ignored) {}
        stateOps.writeState(state);
    }

    /** Efetivo: concedida pelo usuario E declarada. */
    public synchronized boolean isGranted(String id,
            String permission) {
        PluginInfo info = get(id);
        return info != null && info.granted.contains(permission);
    }

    /**
     * Descricao/icone ajustados pelo plugin (plugin.meta).
     * null mantem; nome nunca muda. Valor invalido e
     * ignorado (mantem o anterior).
     */
    public synchronized void updateMeta(String id,
            String description, String icon) {
        if (!PluginManifestParser.isSafeId(id)) return;
        Map<String, JSONObject> state = stateOps.readState();
        JSONObject entry = PluginStateFile.entryFor(state, id);
        boolean changed = false;
        try {
            if (description != null
                    && description.length()
                            <= PluginStore.MAX_DESCRIPTION_CHARS) {
                entry.put("description", description);
                changed = true;
            }
            if (icon != null && PluginManifestParser.isValidIcon(icon, pluginDir(id))) {
                entry.put("icon", icon);
                changed = true;
            }
        } catch (Exception ignored) {}
        if (changed) stateOps.writeState(state);
    }


    // ---------- compatibilidade engines.opus ----------

    /**
     * Recusa manifest incompativel com a versao da IDE
     * conhecida. Sem versao conhecida ou sem engines,
     * nao recusa.
     */
    public synchronized void checkCompatible(
            PluginManifest manifest) throws Exception {
        if (manifest == null || manifest.enginesOpus == null
                || ideVersion == null) {
            return;
        }
        if (!PluginVersions.satisfiesEngines(manifest.enginesOpus,
                ideVersion)) {
            throw new Exception("Plugin " + manifest.name
                    + " exige Opus " + manifest.enginesOpus
                    + " (esta IDE é " + ideVersion + ")");
        }
    }

    /** Faixa engines.opus (ver PluginVersions). */
    public static boolean satisfiesEngines(String range,
            String version) {
        return PluginVersions.satisfiesEngines(range, version);
    }

    /** -1/0/1 comparando versoes numericas pontuadas. */
    public static int compareVersions(String a, String b) {
        return PluginVersions.compareVersions(a, b);
    }

    // ---------- integridade (PluginIntegrity) ----------

    public synchronized String verifyIntegrity(String id)
            throws Exception {
        return integrity.verifyIntegrity(id);
    }

    public synchronized String checkIntegrity(String id) {
        return integrity.checkIntegrity(id);
    }

    // ---------- slug/icone (PluginManifestParser) ----------

    static boolean isSafeId(String id) {
        return PluginManifestParser.isSafeId(id);
    }

    /** Caminho relativo seguro dentro do plugin, ou null. */
    static String safeRelative(String path) {
        return PluginManifestParser.safeRelative(path);
    }

    static boolean isValidIcon(String icon, File dir) {
        return PluginManifestParser.isValidIcon(icon, dir);
    }

    static void deleteRecursive(File file) {
        PluginFiles.deleteRecursive(file);
    }
}
