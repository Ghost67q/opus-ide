package com.opus.engine.mcp.tools;

import com.opus.engine.AndroidLogger;
import com.opus.engine.BuildCache;
import com.opus.engine.DebugInjector;
import com.opus.engine.Files;
import com.opus.engine.MavenSync;
import com.opus.engine.Models;
import com.opus.engine.PreviewKeys;
import com.opus.engine.Prefs;
import com.opus.engine.build.dex.DexLibrary;
import com.opus.engine.mcp.McpHistory;
import com.opus.engine.mcp.McpManager;
import com.opus.engine.mcp.McpTools;
import com.opus.engine.sandbox.SandboxBlackBox;
import com.opus.engine.sandbox.SandboxManifest;
import com.opus.engine.sandbox.SandboxPermissions;
import com.opus.engine.sandbox.SandboxStorage;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Tools MCP sandbox_permissions get/set: permissoes,
 * internet, limites e toggles do Ambiente virtual.
 */
final class SandboxPermissionsTool {

    private SandboxPermissionsTool() {}

    // ---------- sandbox permissions ----------

    static JSONObject sandboxPermissions(
            McpManager manager, Models.ProjectInfo project,
            String key, String name, JSONObject args)
            throws Exception {
        SandboxPermissions permissions =
                new SandboxPermissions(manager.ctx, key);
        List<String> declared = new ArrayList<String>();
        try {
            SandboxManifest manifest = SandboxManifest.read(
                    new File(project.srcMain(),
                            "AndroidManifest.xml"));
            declared.addAll(manifest.permissions);
        } catch (Throwable ignored) {}
        Boolean internetLive = null;
        if ("sandbox_permissions_set".equals(name)) {
            boolean changed = false;
            if (args.has("permission")) {
                String permission =
                        args.optString("permission", "").trim();
                if (permission.isEmpty()) {
                    throw new Exception("Missing permission name");
                }
                permissions.setGranted(permission,
                        args.optBoolean("granted", true));
                changed = true;
            }
            Object batch = args.opt("permissions");
            if (batch instanceof JSONArray) {
                JSONArray array = (JSONArray) batch;
                for (int i = 0; i < array.length(); i++) {
                    JSONObject item = array.optJSONObject(i);
                    if (item == null) continue;
                    String permission =
                            item.optString("permission", "").trim();
                    if (permission.isEmpty()) continue;
                    permissions.setGranted(permission,
                            item.optBoolean("granted", true));
                    changed = true;
                }
            }
            if (args.has("network")) {
                internetLive = args.optBoolean("network", false);
                permissions.setNetworkAllowed(internetLive);
                changed = true;
            }
            if (args.has("internet")) {
                internetLive = args.optBoolean("internet", false);
                permissions.setNetworkAllowed(internetLive);
                changed = true;
            }
            if (args.has("cacheLimitMb")) {
                int mb = args.optInt("cacheLimitMb", 0);
                if (mb < 0 || mb > 4096) {
                    throw new Exception(
                            "cacheLimitMb out of range"
                            + " (0 = unlimited, max 4096)");
                }
                permissions.setCacheLimitMb(mb);
                if (mb > 0) {
                    new SandboxStorage(manager.ctx, key)
                            .pruneCache(mb * 1048576L);
                }
                changed = true;
            }
            if (args.has("ramLimitMb")) {
                int mb = args.optInt("ramLimitMb", 0);
                if (mb < 0 || mb > 4096) {
                    throw new Exception(
                            "ramLimitMb out of range"
                            + " (0 = unlimited, max 4096)");
                }
                permissions.setRamLimitMb(mb);
                changed = true;
            }
            if (args.has("cacheLimitDeltaMb")) {
                int current = permissions.cacheLimitMb();
                if (current > 0) {
                    int mb = Math.max(0, Math.min(4096,
                            current + args.optInt(
                                    "cacheLimitDeltaMb", 0)));
                    permissions.setCacheLimitMb(mb);
                    if (mb > 0) {
                        new SandboxStorage(manager.ctx, key)
                                .pruneCache(mb * 1048576L);
                    }
                }
                changed = true;
            }
            if (args.has("ramLimitDeltaMb")) {
                int current = permissions.ramLimitMb();
                if (current > 0) {
                    int mb = Math.max(0, Math.min(4096,
                            current + args.optInt(
                                    "ramLimitDeltaMb", 0)));
                    permissions.setRamLimitMb(mb);
                }
                changed = true;
            }
            // Toggles do Ambiente virtual (contrato
            // __env_<nome>; volume = volume_keys da UI).
            String[] toggles = {"sensors", "vibration",
                    "sound", "volume", "volumeKeys",
                    "orientation", "clipboard",
                    "notifications"};
            for (String toggle : toggles) {
                String toggleKey = args.has(toggle) ? toggle
                        : args.has(toggle + "Allowed")
                                ? toggle + "Allowed" : null;
                if (toggleKey == null) continue;
                boolean allowed = args.optBoolean(toggleKey, true);
                if ("sensors".equals(toggle)) {
                    permissions.setSensorsAllowed(allowed);
                } else if ("vibration".equals(toggle)) {
                    permissions.setVibrationAllowed(allowed);
                } else if ("sound".equals(toggle)) {
                    permissions.setSoundAllowed(allowed);
                } else if ("volume".equals(toggle)
                        || "volumeKeys".equals(toggle)) {
                    permissions.setVolumeAllowed(allowed);
                } else if ("orientation".equals(toggle)) {
                    permissions.setOrientationAllowed(allowed);
                } else if ("clipboard".equals(toggle)) {
                    permissions.setClipboardAllowed(allowed);
                } else {
                    permissions
                            .setNotificationsAllowed(allowed);
                }
                changed = true;
            }
            // Recursos: resources:{id:{enabled,
            // simulated,granted}} e/ou resource+axes.
            // Desativar limpa consentimento (regra do
            // SandboxPermissions); ordem enabled ->
            // simulated -> granted pra granted valer.
            Object resourcesArg = args.opt("resources");
            if (resourcesArg instanceof JSONObject) {
                JSONObject resources =
                        (JSONObject) resourcesArg;
                java.util.Iterator<String> ids =
                        resources.keys();
                while (ids.hasNext()) {
                    String id = ids.next();
                    JSONObject axes =
                            resources.optJSONObject(id);
                    if (axes == null) {
                        throw new Exception(
                                "resources." + id
                                        + " must be an"
                                        + " object");
                    }
                    applyResource(permissions, id, axes);
                    changed = true;
                }
            } else if (resourcesArg != null) {
                throw new Exception(
                        "resources must be an object");
            }
            if (args.has("resource")) {
                String id = args.optString("resource",
                        "").trim();
                applyResource(permissions, id, args);
                changed = true;
            }
            if (args.optBoolean("clearCache", false)) {
                new SandboxStorage(manager.ctx, key)
                        .clearCache();
                changed = true;
            }
            if (!changed) {
                throw new Exception("Nothing to set: pass"
                        + " permission+granted, permissions[],"
                        + " internet, cacheLimitMb, ramLimitMb,"
                        + " ramLimitDeltaMb, cacheLimitDeltaMb"
                        + " resources, resource+enabled/"
                        + "simulated/granted or"
                        + " clearCache");
            }
        }
        JSONArray declaredJson = new JSONArray();
        for (String permission : declared) {
            declaredJson.put(new JSONObject()
                    .put("permission", permission)
                    .put("granted",
                            permissions.isGranted(permission)));
        }
        List<String> granted =
                new ArrayList<String>(permissions.grantedSnapshot());
        Collections.sort(granted);
        JSONObject out = new JSONObject();
        out.put("project", project.dir.getAbsolutePath());
        out.put("sandboxKey", key);
        out.put("declared", declaredJson);
        out.put("granted", new JSONArray(granted));
        out.put("networkAllowed", permissions.networkAllowed());
        out.put("internet", permissions.networkAllowed());
        out.put("cacheLimitMb", permissions.cacheLimitMb());
        out.put("ramLimitMb", permissions.ramLimitMb());
        out.put("sensors", permissions.sensorsAllowed());
        out.put("sensorsAllowed",
                permissions.sensorsAllowed());
        out.put("vibration",
                permissions.vibrationAllowed());
        out.put("vibrationAllowed",
                permissions.vibrationAllowed());
        out.put("sound", permissions.soundAllowed());
        out.put("soundAllowed", permissions.soundAllowed());
        out.put("volume", permissions.volumeAllowed());
        out.put("volumeAllowed",
                permissions.volumeAllowed());
        out.put("orientation",
                permissions.orientationAllowed());
        out.put("orientationAllowed",
                permissions.orientationAllowed());
        out.put("volumeKeys", permissions.volumeAllowed());
        out.put("clipboard",
                permissions.clipboardAllowed());
        out.put("clipboardAllowed",
                permissions.clipboardAllowed());
        out.put("notifications",
                permissions.notificationsAllowed());
        out.put("notificationsAllowed",
                permissions.notificationsAllowed());
        JSONObject resourcesOut = new JSONObject();
        for (String id
                : SandboxPermissions.RESOURCE_IDS) {
            resourcesOut.put(id, new JSONObject()
                    .put("enabled", permissions
                            .resourceEnabled(id))
                    .put("simulated", permissions
                            .resourceSimulated(id))
                    .put("granted", permissions
                            .resourceGranted(id)));
        }
        out.put("resources", resourcesOut);
        SandboxStorage storage =
                new SandboxStorage(manager.ctx, key);
        out.put("cacheBytes", storage.cacheSize());
        out.put("sandboxBytes", storage.totalSize());
        if (internetLive != null && manager.host != null) {
            JSONObject live = manager.host
                    .previewSetInternetLive(internetLive);
            out.put("internetAppliedLive",
                    live.optBoolean("appliedLive", false));
            out.put("appliesOn", live.optBoolean(
                    "appliedLive", false)
                    ? "live" : "next preview launch");
        } else {
            out.put("appliesOn", "next preview launch");
        }
        return out;
    }

    /** Um recurso do set: id conhecido, eixos
     *  booleanos quando presentes. */
    private static void applyResource(
            SandboxPermissions permissions, String id,
            JSONObject axes) throws Exception {
        boolean known = false;
        for (String one
                : SandboxPermissions.RESOURCE_IDS) {
            if (one.equals(id)) known = true;
        }
        if (!known) {
            throw new Exception("Unknown resource: " + id
                    + " (location, camera, microphone,"
                    + " bluetooth, notifications)");
        }
        if (axes.has("enabled")) {
            permissions.setResourceEnabled(id,
                    axes.optBoolean("enabled", true));
        }
        if (axes.has("simulated")) {
            permissions.setResourceSimulated(id,
                    axes.optBoolean("simulated", true));
        }
        if (axes.has("granted")) {
            permissions.setResourceGranted(id,
                    axes.optBoolean("granted", false));
        }
    }
}
