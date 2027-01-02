package com.opus.engine.mcp.tools;

import android.content.Intent;
import android.net.Uri;
import android.provider.Settings;

import com.opus.engine.mcp.McpManager;
import com.opus.engine.web.WebEngine;
import com.opus.engine.web.context.EventBus;
import com.opus.engine.web.context.Paging;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.List;

/**
 * MCP browser tools (category "browser"): the WebView browser
 * extracted from the dev.api browser, running inside the IDE.
 * Headless instances live in a 1x1 overlay, visible ones are
 * fullscreen overlays with the IDE browser bar; both need the
 * draw-over-apps permission, requested through
 * browser_overlay / Settings, never silently.
 *
 * Network/log/event payloads are redacted by the engine
 * (credentials, cookies and tokens never leave in clear).
 * browser_js runs arbitrary script in the page by design and
 * its return value is the page data the agent asked for.
 */
public final class BrowserTools {

    private static WebEngine engine;
    private static EventBus events;

    private BrowserTools() {}

    private static synchronized WebEngine engine(McpManager manager) {
        if (engine == null) {
            events = new EventBus();
            engine = new WebEngine(manager.ctx, events);
        }
        return engine;
    }

    public static JSONObject execute(final McpManager manager,
            String name, JSONObject args) throws Exception {
        if (args == null) args = new JSONObject();
        WebEngine web = engine(manager);
        try {
            if ("browser_status".equals(name)) {
                return status(manager, web);
            }
            if ("browser_overlay".equals(name)) {
                return overlay(manager, args);
            }
            if ("browser_open".equals(name)) {
                String mode = args.optString("mode", "headless");
                return web.open(args.optString("url", ""), mode,
                        args.optString("sessionId", ""),
                        args.optLong("waitMs", 0),
                        args.optString("layout", "device"));
            }
            if ("browser_list".equals(name)) {
                return page(web.list(), args, "instances");
            }
            if ("browser_get".equals(name)) {
                return web.get(id(args));
            }
            if ("browser_navigate".equals(name)) {
                return web.navigate(id(args),
                        args.optString("url", ""),
                        args.optLong("waitMs", 0));
            }
            if ("browser_control".equals(name)) {
                return control(web, args);
            }
            if ("browser_js".equals(name)) {
                return web.executeJs(id(args),
                        args.optString("script", ""),
                        args.optString("expectedDomain", ""),
                        args.optBoolean("allowOriginMismatch", false),
                        args.optLong("timeoutMs", 0));
            }
            if ("browser_dom".equals(name)) {
                return web.domQuery(id(args),
                        args.optString("selector", ""),
                        args.optInt("limit", 20));
            }
            if ("browser_network".equals(name)) {
                String recordId = args.optString("recordId", "");
                if (!recordId.isEmpty()) {
                    return web.networkRecord(id(args), recordId);
                }
                return page(web.network(id(args)), args, "records");
            }
            if ("browser_logs".equals(name)) {
                return page(web.logs(id(args),
                        args.optString("kind", "")), args, "logs");
            }
            if ("browser_sse".equals(name)) {
                return sse(web, args);
            }
            if ("browser_audit".equals(name)) {
                return web.audit(id(args));
            }
            if ("browser_clear_storage".equals(name)) {
                return web.clearStorage(
                        args.optString("scope", ""),
                        args.optString("domain", ""));
            }
        } catch (WebEngine.WebError e) {
            JSONObject out = new JSONObject();
            out.put("error", e.getMessage());
            out.put("code", e.code);
            out.put("status", e.status);
            if ("overlay_permission_missing".equals(e.code)) {
                out.put("nextStep", "Call browser_overlay with "
                        + "action=request, or grant draw-over-apps "
                        + "in IDE Settings, then retry.");
            }
            return out;
        }
        throw new Exception("Tool not implemented: " + name);
    }

    private static String id(JSONObject args) {
        String id = args.optString("id", "");
        if (id.isEmpty()) id = args.optString("instanceId", "");
        return id;
    }

    private static JSONObject status(McpManager manager,
                                     WebEngine web) throws Exception {
        JSONObject out = web.counts();
        out.put("overlayGranted",
                Settings.canDrawOverlays(manager.ctx));
        out.put("maxInstances", 4);
        return out;
    }

    private static JSONObject overlay(McpManager manager,
                                      JSONObject args) throws Exception {
        String action = args.optString("action", "status");
        JSONObject out = new JSONObject();
        boolean granted = Settings.canDrawOverlays(manager.ctx);
        out.put("overlayGranted", granted);
        if ("request".equals(action) && !granted) {
            Intent intent = new Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:"
                            + manager.ctx.getPackageName()));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            manager.ctx.startActivity(intent);
            out.put("requested", true);
            out.put("nextStep", "User grants draw-over-apps on "
                    + "the system screen; then retry browser_open.");
        }
        return out;
    }

    private static JSONObject control(WebEngine web,
                                      JSONObject args) throws Exception {
        String action = args.optString("action", "");
        String id = id(args);
        if ("reload".equals(action)) {
            return web.reload(id, args.optLong("waitMs", 0));
        }
        if ("back".equals(action)) return web.back(id);
        if ("forward".equals(action)) return web.forward(id);
        if ("show".equals(action)) return web.show(id);
        if ("hide".equals(action)) return web.hide(id);
        if ("close".equals(action)) return web.close(id);
        if ("layout".equals(action)) {
            return web.setLayout(id,
                    args.optString("layout", "device"),
                    args.optBoolean("reload", false));
        }
        throw new Exception("Unknown browser_control action: "
                + action);
    }

    private static JSONObject sse(WebEngine web,
                                  JSONObject args) throws Exception {
        String action = args.optString("action", "list");
        String id = id(args);
        String connectionId = args.optString("connectionId", "");
        if ("messages".equals(action)) {
            return page(web.sseMessages(id, connectionId),
                    args, "messages");
        }
        if ("close".equals(action)) {
            return web.closeSse(id, connectionId);
        }
        return page(web.sseConnections(id), args, "connections");
    }

    private static JSONObject page(List<JSONObject> items,
                                   JSONObject args, String key)
            throws Exception {
        int limit = args.optInt("limit", 50);
        int offset = args.optInt("offset", 0);
        return Paging.page(items, limit, offset, key);
    }
}
