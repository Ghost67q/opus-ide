package com.opus.engine.plugin;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * state.json do usuario (blocked/granted/meta, origem,
 * hashes, historico) e a visao PluginInfo dele.
 */
final class PluginStateFile {

    private final PluginStore store;

    PluginStateFile(PluginStore store) {
        this.store = store;
    }

    PluginInfo toInfo(File dir, PluginManifest manifest,
            JSONObject stateEntry) {
        PluginInfo info = new PluginInfo();
        info.manifest = manifest;
        info.dir = dir;
        info.dataDir = store.dataDir(manifest.id);
        info.description = manifest.description;
        info.icon = manifest.icon;
        if (stateEntry != null) {
            info.blocked = stateEntry.optBoolean("blocked", false);
            Set<String> granted = grantedSet(stateEntry);
            for (int i = 0; i < manifest.permissions.size(); i++) {
                String p = manifest.permissions.get(i);
                if (granted.contains(p)) info.granted.add(p);
            }
            String description =
                    stateEntry.optString("description", null);
            if (description != null) info.description = description;
            String icon = stateEntry.optString("icon", null);
            if (icon != null && PluginManifestParser.isValidIcon(icon, dir)) {
                info.icon = icon;
            }
            info.origin = stateEntry.optJSONObject("origin");
            info.packageSha256 =
                    stateEntry.optString("packageSha256", null);
            info.contentSha256 =
                    stateEntry.optString("contentSha256", null);
            JSONObject files =
                    stateEntry.optJSONObject("files");
            info.integrityRecorded = files != null
                    && files.length() > 0;
            JSONArray history =
                    stateEntry.optJSONArray("history");
            if (history != null) {
                for (int i = 0; i < history.length(); i++) {
                    JSONObject item = history.optJSONObject(i);
                    if (item != null) info.history.add(item);
                }
            }
            info.installedAt =
                    stateEntry.optLong("installedAt", 0);
            info.updatedAt = stateEntry.optLong("updatedAt", 0);
        }
        info.enabled = !info.blocked;
        if (info.blocked) {
            info.state = PluginInfo.STATE_BLOCKED;
        } else if (store.updating.contains(manifest.id)) {
            info.state = PluginInfo.STATE_UPDATING;
        } else {
            info.state = PluginInfo.STATE_INSTALLED;
        }
        if (manifest.enginesOpus != null && store.ideVersion != null) {
            info.compatible = Boolean.valueOf(PluginVersions.satisfiesEngines(
                    manifest.enginesOpus, store.ideVersion));
        }
        return info;
    }

    static Set<String> grantedSet(JSONObject entry) {
        Set<String> set = new LinkedHashSet<String>();
        JSONArray array = entry.optJSONArray("granted");
        if (array != null) {
            for (int i = 0; i < array.length(); i++) {
                String p = array.optString(i, "");
                if (PluginPermissions.isKnown(p)) set.add(p);
            }
        }
        return set;
    }

    static JSONObject entryFor(
            Map<String, JSONObject> state, String id) {
        JSONObject entry = state.get(id);
        if (entry == null) {
            entry = new JSONObject();
            state.put(id, entry);
        }
        return entry;
    }

    Map<String, JSONObject> readState() {
        Map<String, JSONObject> state =
                new LinkedHashMap<String, JSONObject>();
        try {
            if (!store.stateFile.isFile()) return state;
            JSONObject root = new JSONObject(PluginFiles.readText(store.stateFile));
            JSONObject plugins = root.optJSONObject("plugins");
            if (plugins == null) return state;
            JSONArray names = plugins.names();
            if (names == null) return state;
            for (int i = 0; i < names.length(); i++) {
                String id = names.optString(i, "");
                JSONObject entry = plugins.optJSONObject(id);
                if (entry != null && PluginManifestParser.isSafeId(id)) {
                    state.put(id, entry);
                }
            }
        } catch (Exception ignored) {
            state.clear();
        }
        return state;
    }

    void writeState(Map<String, JSONObject> state) {
        try {
            store.pluginsDir.mkdirs();
            JSONObject plugins = new JSONObject();
            for (Map.Entry<String, JSONObject> e
                    : state.entrySet()) {
                plugins.put(e.getKey(), e.getValue());
            }
            JSONObject root = new JSONObject();
            root.put("plugins", plugins);
            File tmp = new File(store.pluginsDir, "state.json.tmp");
            PluginFiles.writeText(tmp, root.toString());
            if (!tmp.renameTo(store.stateFile)) {
                PluginFiles.writeText(store.stateFile, root.toString());
                tmp.delete();
            }
        } catch (Exception ignored) {}
    }

}
