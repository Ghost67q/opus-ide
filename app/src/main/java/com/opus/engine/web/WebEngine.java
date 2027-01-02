package com.opus.engine.web;

import android.content.Context;
import android.graphics.PixelFormat;
import android.net.http.SslError;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.webkit.ConsoleMessage;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.SslErrorHandler;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebStorage;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import com.opus.engine.web.context.Domains;
import com.opus.engine.web.context.EventBus;
import com.opus.engine.web.context.Redactor;
import com.opus.engine.web.window.WebWindow;
import com.opus.engine.web.window.WindowController;
import com.opus.engine.web.audit.SiteAuditor;
import com.opus.engine.web.window.WindowHost;

/**
 * Engine WebView (0.7.0; SSE + layout desktop/device em 0.8.0):
 * instancias headless (overlay 1x1 invisivel, nao tocavel) ou visible
 * (overlay tela cheia com barra neutra), inspecao de rede/JS/console/
 * DOM, conexoes SSE (EventSource instrumentado sem alterar o nativo)
 * e armazenamento.
 *
 * Limites honestos (WEB-ENGINE.md): shouldInterceptRequest so observa
 * pedido (sem status/corpo); status/tamanho/duracao vem da
 * instrumentacao JS fetch/XHR e de PerformanceResourceTiming quando a
 * pagina expoe; corpo so existe quando capturado de verdade via
 * fetch/XHR, com teto e redacao. SSL nunca e ignorado.
 */
public final class WebEngine {

    public static final int MAX_INSTANCES = 4;
    public static final int MAX_NETWORK_PER_INSTANCE = 1000;
    public static final int MAX_LOGS_PER_INSTANCE = 500;
    public static final int MAX_BODY_CHARS = 32768;
    public static final int MAX_SCRIPT_CHARS = 262144;
    public static final long MAX_WAIT_MS = 30000;

    /** Erro com codigo estavel para a camada HTTP. */
    public static final class WebError extends RuntimeException {
        public final String code;
        public final int status;

        public WebError(String code, int status, String message) {
            super(message);
            this.code = code;
            this.status = status;
        }
    }

    static final class Instance {
        final String id = UUID.randomUUID().toString();
        String sessionId = "";
        volatile String mode = "headless";
        volatile String layout = WebLayoutLogic.DEVICE;
        volatile String defaultUserAgent = "";
        volatile String userAgent = "";
        volatile String state = "created";
        volatile String url = "";
        volatile String title = "";
        volatile int progress = 0;
        volatile int generation = 0;
        volatile boolean canGoBack;
        volatile boolean canGoForward;
        volatile String lastError = "";
        final long createdAt = System.currentTimeMillis();
        volatile long updatedAt = createdAt;
        WebView webView;
        FrameLayout root;
        LinearLayout bar;
        TextView barTitle;
        ProgressBar progressBar;
        boolean pendingReload;
        boolean startedOnce;
        String lastStartedUrl = "";
        final List<JSONObject> network = new ArrayList<>();
        final List<JSONObject> logs = new ArrayList<>();
        final List<JSONObject> downloads = new ArrayList<>();
        final List<JSONObject> sseConnections = new ArrayList<>();
        final List<JSONObject> sseMessages = new ArrayList<>();
    }

    private final Context context;
    private final EventBus events;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Map<String, Instance> instances = new LinkedHashMap<>();
    private final WindowController windows;

    public WebEngine(Context context, EventBus events) {
        this.context = context.getApplicationContext();
        this.events = events;
        this.windows = new WindowController(this.context, new WindowHost() {
            @Override
            public void onMinimize(String id) {
                minimizeFromWindow(id);
            }

            @Override
            public void onRestore(String id) {
                restoreFromWindow(id);
            }

            @Override
            public void onReload(String id) {
                reloadFromWindow(id);
            }

            @Override
            public void onClose(String id) {
                try {
                    close(id);
                } catch (WebError ignored) {
                    // Ja fechada.
                }
            }
        });
    }

    // --- Ciclo de vida ---

    public JSONObject open(String url, String mode, String sessionId,
                           long waitMs) {
        return open(url, mode, sessionId, waitMs, WebLayoutLogic.DEVICE);
    }

    public JSONObject open(String url, String mode, String sessionId,
                           long waitMs, String layout) {
        if (!Domains.isWebUrl(url)) {
            throw new WebError("invalid_url", 400,
                    "url deve ser http/https valida: " + url);
        }
        String safeMode = mode == null || mode.isEmpty() ? "visible" : mode;
        if (!safeMode.equals("headless") && !safeMode.equals("visible")) {
            throw new WebError("invalid_mode", 400,
                    "mode deve ser headless ou visible");
        }
        String safeLayout = WebLayoutLogic.normalize(layout);
        if (safeLayout.isEmpty()) {
            throw new WebError("invalid_layout", 400,
                    "layout deve ser desktop ou device");
        }
        if (!Settings.canDrawOverlays(context)) {
            throw new WebError("overlay_permission_missing", 403,
                    "permissao de sobreposicao ausente; WebView precisa de overlay");
        }
        Instance instance = new Instance();
        instance.mode = safeMode;
        instance.layout = safeLayout;
        instance.url = url.trim();
        instance.sessionId = sessionId == null ? "" : sessionId.trim();
        synchronized (instances) {
            if (instances.size() >= MAX_INSTANCES) {
                throw new WebError("instance_limit", 409,
                        "limite de " + MAX_INSTANCES
                                + " instancias WebView; feche uma antes");
            }
            instances.put(instance.id, instance);
        }
        instance.state = "loading";
        CountDownLatch created = new CountDownLatch(1);
        main.post(() -> {
            try {
                createWebView(instance);
                instance.state = "loading";
                instance.webView.loadUrl(instance.url);
            } catch (RuntimeException e) {
                instance.state = "error";
                instance.lastError = String.valueOf(e.getMessage());
            } finally {
                created.countDown();
            }
        });
        await(created, 5000);
        emit("browser.opened", instance, data("url", Redactor.url(url),
                "mode", safeMode, "layout", safeLayout));
        waitForLoad(instance, waitMs);
        return snapshot(instance);
    }

    public JSONObject navigate(String id, String url, long waitMs) {
        Instance instance = require(id);
        if (!Domains.isWebUrl(url)) {
            throw new WebError("invalid_url", 400,
                    "url deve ser http/https valida: " + url);
        }
        instance.state = "loading";
        instance.url = url.trim();
        main.post(() -> {
            if (instance.webView != null) {
                instance.webView.loadUrl(url.trim());
            }
        });
        waitForLoad(instance, waitMs);
        return snapshot(instance);
    }

    public JSONObject reload(String id, long waitMs) {
        Instance instance = require(id);
        instance.pendingReload = true;
        instance.state = "loading";
        main.post(() -> {
            if (instance.webView != null) {
                instance.webView.reload();
            }
        });
        waitForLoad(instance, waitMs);
        return snapshot(instance);
    }

    public JSONObject back(String id) {
        Instance instance = require(id);
        main.post(() -> {
            if (instance.webView != null && instance.webView.canGoBack()) {
                instance.state = "loading";
                instance.webView.goBack();
            }
        });
        return snapshot(instance);
    }

    public JSONObject forward(String id) {
        Instance instance = require(id);
        main.post(() -> {
            if (instance.webView != null && instance.webView.canGoForward()) {
                instance.state = "loading";
                instance.webView.goForward();
            }
        });
        return snapshot(instance);
    }

    public JSONObject show(String id) {
        return setMode(require(id), "visible");
    }

    public JSONObject hide(String id) {
        return setMode(require(id), "headless");
    }

    /**
     * Troca o layout (desktop|device) de uma instancia existente.
     * UA/viewport novos valem para os proximos carregamentos; com
     * reload=true a pagina atual recarrega ja no layout novo.
     */
    public JSONObject setLayout(String id, String layout, boolean reload) {
        Instance instance = require(id);
        String safeLayout = WebLayoutLogic.normalize(layout);
        if (safeLayout.isEmpty()) {
            throw new WebError("invalid_layout", 400,
                    "layout deve ser desktop ou device");
        }
        instance.layout = safeLayout;
        CountDownLatch done = new CountDownLatch(1);
        main.post(() -> {
            try {
                applyLayout(instance);
                if (reload && instance.webView != null) {
                    instance.pendingReload = true;
                    instance.state = "loading";
                    instance.webView.reload();
                }
            } finally {
                done.countDown();
            }
        });
        await(done, 3000);
        emit("browser.layout_changed", instance,
                data("layout", safeLayout, "reload", reload));
        return snapshot(instance);
    }

    /** Conexoes SSE registradas da instancia (copias). */
    public List<JSONObject> sseConnections(String id) {
        Instance instance = require(id);
        synchronized (instance.sseConnections) {
            return copyList(instance.sseConnections);
        }
    }

    /** Mensagens SSE registradas, opcionalmente de uma conexao. */
    public List<JSONObject> sseMessages(String id, String connectionId) {
        Instance instance = require(id);
        List<JSONObject> out = new ArrayList<>();
        synchronized (instance.sseMessages) {
            for (JSONObject message : instance.sseMessages) {
                if (connectionId == null || connectionId.isEmpty()
                        || connectionId.equals(
                                message.optString("connectionId"))) {
                    out.add(copy(message));
                }
            }
        }
        return out;
    }

    /** Fecha uma conexao SSE viva na pagina (registry da instrumentacao). */
    public JSONObject closeSse(String id, String connectionId) {
        Instance instance = require(id);
        if (connectionId == null || connectionId.trim().isEmpty()) {
            throw new WebError("invalid_connection", 400,
                    "connectionId obrigatorio");
        }
        String safeId = connectionId.trim();
        boolean known = false;
        synchronized (instance.sseConnections) {
            for (JSONObject connection : instance.sseConnections) {
                if (safeId.equals(connection.optString("connectionId"))) {
                    known = true;
                    break;
                }
            }
        }
        if (!known) {
            throw new WebError("sse_connection_not_found", 404,
                    "conexao SSE nao encontrada: " + safeId);
        }
        main.post(() -> {
            if (instance.webView != null) {
                instance.webView.evaluateJavascript(
                        "window.__devApiSseClose&&window.__devApiSseClose("
                                + JSONObject.quote(safeId) + ");", null);
            }
        });
        JSONObject out = new JSONObject();
        try {
            out.put("instanceId", instance.id);
            out.put("connectionId", safeId);
            out.put("closeRequested", true);
        } catch (JSONException ignored) {
            // Nao falha.
        }
        return out;
    }

    private Instance find(String id) {
        synchronized (instances) {
            return instances.get(id);
        }
    }

    /** Executa na thread principal sem bloquear se ja estiver nela. */
    private void runOnMain(Runnable task) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            task.run();
        } else {
            main.post(task);
        }
    }

    // Acoes disparadas pelos botoes da janela (ja estao na thread principal,
    // por isso nao usam setMode, que espera com await e travaria a UI).
    private void minimizeFromWindow(String id) {
        Instance instance = find(id);
        if (instance == null) {
            return;
        }
        instance.mode = "headless";
        windows.minimize(id);
        emit("browser.hidden", instance, new JSONObject());
    }

    private void restoreFromWindow(String id) {
        Instance instance = find(id);
        if (instance == null) {
            return;
        }
        instance.mode = "visible";
        windows.restore(id);
        emit("browser.shown", instance, new JSONObject());
    }

    private void reloadFromWindow(String id) {
        Instance instance = find(id);
        if (instance == null || instance.webView == null) {
            return;
        }
        instance.pendingReload = true;
        instance.state = "loading";
        instance.webView.reload();
    }

    private JSONObject setMode(Instance instance, String mode) {
        instance.mode = mode;
        CountDownLatch done = new CountDownLatch(1);
        main.post(() -> {
            try {
                applyMode(instance);
            } finally {
                done.countDown();
            }
        });
        await(done, 3000);
        emit(mode.equals("visible") ? "browser.shown" : "browser.hidden",
                instance, new JSONObject());
        return snapshot(instance);
    }

    public JSONObject close(String id) {
        Instance instance;
        synchronized (instances) {
            instance = instances.remove(id);
        }
        if (instance == null) {
            throw new WebError("instance_not_found", 404,
                    "instancia nao encontrada: " + id);
        }
        JSONObject before = snapshot(instance);
        main.post(() -> destroy(instance));
        try {
            before.put("state", "closed");
        } catch (JSONException ignored) {
            // Nao falha.
        }
        emit("browser.closed", instance, new JSONObject());
        return before;
    }

    public void closeAll() {
        List<Instance> all;
        synchronized (instances) {
            all = new ArrayList<>(instances.values());
            instances.clear();
        }
        main.post(() -> {
            for (Instance instance : all) {
                destroy(instance);
            }
        });
    }

    public JSONObject get(String id) {
        return snapshot(require(id));
    }

    public List<JSONObject> list() {
        List<JSONObject> out = new ArrayList<>();
        synchronized (instances) {
            for (Instance instance : instances.values()) {
                out.add(snapshot(instance));
            }
        }
        return out;
    }

    public boolean exists(String id) {
        synchronized (instances) {
            return instances.containsKey(id);
        }
    }

    public JSONObject counts() {
        JSONObject json = new JSONObject();
        int visible = 0;
        synchronized (instances) {
            for (Instance instance : instances.values()) {
                if ("visible".equals(instance.mode)) {
                    visible++;
                }
            }
            try {
                json.put("instances", instances.size());
                json.put("visible", visible);
                json.put("headless", instances.size() - visible);
                json.put("maxInstances", MAX_INSTANCES);
                int sseOpen = 0;
                for (Instance instance : instances.values()) {
                    synchronized (instance.sseConnections) {
                        for (JSONObject connection
                                : instance.sseConnections) {
                            if ("open".equals(
                                    connection.optString("state"))) {
                                sseOpen++;
                            }
                        }
                    }
                }
                json.put("sseOpenConnections", sseOpen);
            } catch (JSONException ignored) {
                // Nao falha.
            }
        }
        return json;
    }

    Instance require(String id) {
        synchronized (instances) {
            Instance instance = instances.get(id);
            if (instance == null) {
                throw new WebError("instance_not_found", 404,
                        "instancia nao encontrada: " + id);
            }
            return instance;
        }
    }

    // --- JavaScript / DOM ---

    public JSONObject executeJs(String id, String script, String expectedDomain,
                                boolean allowOriginMismatch, long timeoutMs) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            throw new WebError("main_thread_blocked", 500,
                    "browser_js nao roda na thread principal; "
                            + "chame pela ferramenta MCP");
        }
        Instance instance = require(id);
        if (script == null || script.trim().isEmpty()) {
            throw new WebError("invalid_script", 400, "script obrigatorio");
        }
        if (script.length() > MAX_SCRIPT_CHARS) {
            throw new WebError("script_too_large", 413,
                    "script maior que " + MAX_SCRIPT_CHARS + " chars");
        }
        String currentDomain = Domains.hostOf(instance.url);
        if (expectedDomain != null && !expectedDomain.isEmpty()
                && !Domains.matches(expectedDomain, currentDomain)
                && !allowOriginMismatch) {
            throw new WebError("origin_mismatch", 403,
                    "dominio atual " + currentDomain + " nao casa com "
                            + expectedDomain);
        }
        long safeTimeout = timeoutMs <= 0 ? 10000
                : Math.min(timeoutMs, MAX_WAIT_MS);
        String scriptId = UUID.randomUUID().toString();
        addLog(instance, "script", "info",
                "script " + scriptId + " (" + script.length() + " chars): "
                        + Redactor.cap(Redactor.text(script.trim()), 500),
                "javascript");
        String wrapped = wrapScript(script);
        CountDownLatch done = new CountDownLatch(1);
        String[] rawResult = {null};
        main.post(() -> {
            if (instance.webView == null) {
                done.countDown();
                return;
            }
            instance.webView.evaluateJavascript(wrapped, value -> {
                rawResult[0] = value;
                done.countDown();
            });
        });
        boolean finished = await(done, safeTimeout);
        JSONObject out = new JSONObject();
        try {
            out.put("instanceId", instance.id);
            out.put("sessionId", instance.sessionId);
            out.put("generation", instance.generation);
            out.put("domain", currentDomain);
            out.put("scriptId", scriptId);
            if (!finished) {
                out.put("ok", false);
                out.put("error", "javascript_timeout");
                addLog(instance, "error", "error",
                        "timeout executando script " + scriptId, "javascript");
                emit("javascript.error", instance,
                        data("error", "javascript_timeout"));
                return out;
            }
            JSONObject parsed = parseJsResult(rawResult[0]);
            out.put("ok", parsed.optBoolean("ok", false));
            if (parsed.has("value")) {
                Object value = parsed.opt("value");
                String valueText = String.valueOf(value);
                if (valueText.length() > 65536) {
                    out.put("value", Redactor.cap(valueText, 65536));
                    out.put("valueTruncated", true);
                } else {
                    out.put("value", value == JSONObject.NULL ? null : value);
                }
            }
            if (!parsed.optBoolean("ok", false)) {
                String error = Redactor.cap(Redactor.text(
                        parsed.optString("error", "erro de JavaScript")), 4000);
                out.put("error", error);
                addLog(instance, "error", "error", error, "javascript");
                emit("javascript.error", instance, data("error", error));
            } else {
                emit("javascript.executed", instance,
                        data("scriptId", scriptId));
            }
        } catch (JSONException ignored) {
            // Nao falha.
        }
        return out;
    }

    /** Script como expressao ou corpo com return (heuristica documentada). */
    static String wrapScript(String script) {
        String trimmed = script.trim();
        boolean body = trimmed.contains(";") || trimmed.contains("\n")
                || trimmed.startsWith("return ") || trimmed.startsWith("var ")
                || trimmed.startsWith("let ") || trimmed.startsWith("const ")
                || trimmed.startsWith("function") || trimmed.startsWith("if")
                || trimmed.startsWith("for") || trimmed.startsWith("while");
        String inner = body ? trimmed : "return (" + trimmed + ");";
        return "(function(){try{var __r=(function(){" + inner
                + "})();var __s=JSON.stringify({ok:true,"
                + "value:(__r===undefined?null:__r)});"
                + "if(__s.length>1048576)return JSON.stringify({ok:false,"
                + "error:'result_too_large: retorno maior que 1 MB, "
                + "reduza o script'});return __s;}"
                + "catch(e){return JSON.stringify({ok:false,"
                + "error:String((e&&e.stack)||e)});}})();";
    }

    private JSONObject parseJsResult(String raw) {
        if (raw == null || raw.equals("null")) {
            JSONObject out = new JSONObject();
            try {
                out.put("ok", false);
                out.put("error", "sem resultado (pagina nao pronta?)");
            } catch (JSONException ignored) {
                // Nao falha.
            }
            return out;
        }
        try {
            // evaluateJavascript devolve JSON: a string vem entre aspas.
            Object decoded = new org.json.JSONTokener(raw).nextValue();
            if (decoded instanceof String) {
                return new JSONObject((String) decoded);
            }
            JSONObject out = new JSONObject();
            out.put("ok", true);
            out.put("value", decoded);
            return out;
        } catch (Exception e) {
            JSONObject out = new JSONObject();
            try {
                out.put("ok", false);
                out.put("error", "resultado ilegivel: "
                        + Redactor.cap(raw, 500));
            } catch (JSONException ignored) {
                // Nao falha.
            }
            return out;
        }
    }

    public JSONObject domQuery(String id, String selector, int limit) {
        Instance instance = require(id);
        if (selector == null || selector.trim().isEmpty()) {
            throw new WebError("invalid_selector", 400, "selector obrigatorio");
        }
        int safeLimit = Math.max(1, Math.min(limit <= 0 ? 20 : limit, 100));
        String script = "var els=document.querySelectorAll("
                + JSONObject.quote(selector) + ");"
                + "var out=[];"
                + "for(var i=0;i<els.length&&i<" + safeLimit + ";i++){"
                + "var el=els[i];var attrs={};"
                + "for(var j=0;j<el.attributes.length&&j<20;j++){"
                + "attrs[el.attributes[j].name]="
                + "String(el.attributes[j].value).slice(0,500);}"
                + "out.push({tag:el.tagName.toLowerCase(),"
                + "id:el.id||'',className:String(el.className||'').slice(0,200),"
                + "text:String(el.innerText||el.textContent||'')"
                + ".replace(/\\s+/g,' ').trim().slice(0,1000),"
                + "attributes:attrs});}"
                + "return {selector:" + JSONObject.quote(selector)
                + ",total:els.length,elements:out};";
        JSONObject result = executeJs(id, script, null, true, 10000);
        JSONObject out = new JSONObject();
        try {
            out.put("instanceId", instance.id);
            out.put("generation", instance.generation);
            out.put("domain", Domains.hostOf(instance.url));
            out.put("ok", result.optBoolean("ok"));
            if (result.optBoolean("ok")) {
                JSONObject value = result.optJSONObject("value");
                if (value != null) {
                    out.put("selector", value.optString("selector"));
                    out.put("total", value.optInt("total"));
                    out.put("elements", value.optJSONArray("elements"));
                }
            } else {
                out.put("error", result.optString("error"));
            }
        } catch (JSONException ignored) {
            // Nao falha.
        }
        addLog(instance, "dom", "info",
                "query " + selector + " -> " + out.optInt("total", -1),
                "dom");
        return out;
    }

    // --- Rede / logs ---

    /** Relatorio passivo de privacidade/seguranca da pagina atual. */
    public JSONObject audit(String id) throws JSONException {
        Instance instance = require(id);
        return SiteAuditor.report(instance.url, network(id));
    }

    public List<JSONObject> network(String id) {
        Instance instance = require(id);
        synchronized (instance.network) {
            return copyList(instance.network);
        }
    }

    public JSONObject networkRecord(String id, String recordId) {
        for (JSONObject record : network(id)) {
            if (recordId.equals(record.optString("id"))) {
                return record;
            }
        }
        return null;
    }

    public List<JSONObject> logs(String id, String kind) {
        Instance instance = require(id);
        List<JSONObject> out = new ArrayList<>();
        synchronized (instance.logs) {
            for (JSONObject log : instance.logs) {
                if (kind == null || kind.isEmpty()
                        || kind.equals(log.optString("kind"))) {
                    out.add(copy(log));
                }
            }
        }
        return out;
    }

    public List<JSONObject> allNetwork() {
        List<JSONObject> out = new ArrayList<>();
        synchronized (instances) {
            for (Instance instance : instances.values()) {
                synchronized (instance.network) {
                    out.addAll(copyList(instance.network));
                }
            }
        }
        return out;
    }

    public List<JSONObject> allSseMessages() {
        List<JSONObject> out = new ArrayList<>();
        synchronized (instances) {
            for (Instance instance : instances.values()) {
                synchronized (instance.sseMessages) {
                    out.addAll(copyList(instance.sseMessages));
                }
            }
        }
        return out;
    }

    public List<JSONObject> allLogs() {
        List<JSONObject> out = new ArrayList<>();
        synchronized (instances) {
            for (Instance instance : instances.values()) {
                synchronized (instance.logs) {
                    out.addAll(copyList(instance.logs));
                }
            }
        }
        return out;
    }

    private JSONObject newNetworkRecord(Instance instance, String url,
                                        String method, String source,
                                        boolean mainFrame,
                                        Map<String, String> headers) {
        url = Redactor.cap(url, 8192);
        JSONObject record = new JSONObject();
        try {
            record.put("id", UUID.randomUUID().toString());
            record.put("instanceId", instance.id);
            record.put("sessionId", instance.sessionId);
            record.put("generation", instance.generation);
            record.put("url", Redactor.url(url));
            record.put("domain", Domains.hostOf(url));
            record.put("method", method == null ? "GET" : method);
            String accept = headers == null ? "" : headerValue(headers, "accept");
            record.put("category", NetworkLogic.category(
                    url, accept, mainFrame, ""));
            record.put("status", JSONObject.NULL);
            record.put("timestampMs", System.currentTimeMillis());
            record.put("durationMs", JSONObject.NULL);
            record.put("sizeBytes", JSONObject.NULL);
            record.put("source", source);
            record.put("observedRequest", true);
            record.put("observedResponse", false);
            record.put("capturedBody", JSONObject.NULL);
            record.put("requestBody", JSONObject.NULL);
            JSONObject headerJson = new JSONObject();
            for (Map.Entry<String, String> entry
                    : Redactor.headers(headers).entrySet()) {
                headerJson.put(entry.getKey(), entry.getValue());
            }
            record.put("requestHeaders", headerJson);
        } catch (JSONException ignored) {
            // Nao falha.
        }
        synchronized (instance.network) {
            instance.network.add(record);
            while (instance.network.size() > MAX_NETWORK_PER_INSTANCE) {
                instance.network.remove(0);
            }
        }
        return record;
    }

    /** Enriquece registro existente da mesma URL ou cria um novo. */
    private JSONObject enrichNetwork(Instance instance, JSONObject info,
                                     String source) {
        String url = Redactor.cap(info.optString("url", ""), 8192);
        JSONObject target = null;
        synchronized (instance.network) {
            for (int i = instance.network.size() - 1; i >= 0; i--) {
                JSONObject candidate = instance.network.get(i);
                if (Redactor.url(url).equals(candidate.optString("url"))
                        && candidate.isNull("status")
                        && candidate.optInt("generation") == instance.generation) {
                    target = candidate;
                    break;
                }
            }
        }
        if (target == null) {
            target = newNetworkRecord(instance, url,
                    info.optString("method", "GET"), source, false, null);
        }
        // Sanitizar corpo (regex de redacao em ate 32k) fora do
        // lock: dentro dele segurava snapshot/list da main e do MCP.
        JSONObject body = info.optJSONObject("capturedBody");
        JSONObject sanitizedBody = body == null ? null
                : sanitizeBody(body);
        JSONObject requestBody = info.optJSONObject("requestBody");
        JSONObject sanitizedRequest = requestBody == null ? null
                : sanitizeBody(requestBody);
        synchronized (instance.network) {
            try {
                if (info.has("status") && !info.isNull("status")) {
                    target.put("status", info.optInt("status"));
                    target.put("observedResponse", true);
                }
                if (info.has("durationMs") && !info.isNull("durationMs")) {
                    target.put("durationMs", info.optLong("durationMs"));
                }
                if (info.has("sizeBytes") && !info.isNull("sizeBytes")) {
                    target.put("sizeBytes", info.optLong("sizeBytes"));
                }
                if (!info.optString("category", "").isEmpty()) {
                    target.put("category", info.optString("category"));
                }
                if (!info.optString("transport", "").isEmpty()) {
                    target.put("transport", info.optString("transport"));
                }
                if (info.has("stream")) {
                    target.put("stream", info.optBoolean("stream"));
                }
                if (!info.optString("contentType", "").isEmpty()) {
                    target.put("contentType", Redactor.cap(
                            info.optString("contentType"), 200));
                }
                if (!info.optString("error", "").isEmpty()) {
                    target.put("error", Redactor.cap(
                            Redactor.text(info.optString("error")), 1000));
                }
                if (sanitizedBody != null) {
                    target.put("capturedBody", sanitizedBody);
                    target.put("observedResponse", true);
                }
                if (sanitizedRequest != null) {
                    target.put("requestBody", sanitizedRequest);
                }
                target.put("source", target.optString("source") + "+" + source);
            } catch (JSONException ignored) {
                // Nao falha.
            }
        }
        return target;
    }

    private JSONObject sanitizeBody(JSONObject body) {
        JSONObject out = new JSONObject();
        String text = body.optString("text", "");
        try {
            out.put("text", Redactor.cap(Redactor.text(text), MAX_BODY_CHARS));
            out.put("bytes", body.optLong("bytes", text.length()));
            out.put("truncated", body.optBoolean("truncated")
                    || text.length() > MAX_BODY_CHARS);
            out.put("contentType", Redactor.cap(
                    body.optString("contentType", ""), 200));
        } catch (JSONException ignored) {
            // Nao falha.
        }
        return out;
    }

    private void addLog(Instance instance, String kind, String level,
                        String message, String source) {
        JSONObject log = new JSONObject();
        try {
            log.put("id", UUID.randomUUID().toString());
            log.put("kind", kind);
            log.put("level", level);
            log.put("message", Redactor.cap(
                    Redactor.text(Redactor.cap(message, 8000)), 4000));
            log.put("instanceId", instance.id);
            log.put("sessionId", instance.sessionId);
            log.put("generation", instance.generation);
            log.put("domain", Domains.hostOf(instance.url));
            log.put("source", source);
            log.put("timestampMs", System.currentTimeMillis());
        } catch (JSONException ignored) {
            // Nao falha.
        }
        synchronized (instance.logs) {
            instance.logs.add(log);
            while (instance.logs.size() > MAX_LOGS_PER_INSTANCE) {
                instance.logs.remove(0);
            }
        }
    }

    // --- Storage ---

    /**
     * Limpa escopo de armazenamento WebView. Confirmacao do usuario e
     * responsabilidade de quem chama (HTTP/plugin). Dominio nem sempre
     * e isolavel: o resultado diz scopeApplied/warning com honestidade.
     */
    public JSONObject clearStorage(String scope, String domain) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            throw new WebError("main_thread_blocked", 500,
                    "limpeza de armazenamento nao roda na thread "
                            + "principal; chame pela ferramenta MCP");
        }
        AtomicReference<JSONObject> result = new AtomicReference<>();
        AtomicReference<RuntimeException> failure = new AtomicReference<>();
        CountDownLatch done = new CountDownLatch(1);
        StorageWork work = new StorageWork();
        // WebView, CookieManager e WebStorage so aceitam a thread principal;
        // fora dela lancavam RuntimeException, que virava 500 internal_error.
        // So essa parte roda na main: apagar diretorio recursivo
        // (cache/app_webview/downloads) na main congelava a UI, entao
        // os diretorios sao coletados aqui e apagados depois, nesta
        // thread chamadora, com deadline.
        main.post(() -> {
            try {
                result.set(clearStorageOnMain(scope, domain, work));
            } catch (RuntimeException e) {
                failure.set(e);
            } finally {
                done.countDown();
            }
        });
        if (!await(done, 20000)) {
            throw new WebError("storage_timeout", 504,
                    "limpeza de armazenamento excedeu o tempo");
        }
        RuntimeException error = failure.get();
        if (error instanceof WebError) {
            throw (WebError) error;
        }
        if (error != null) {
            throw new WebError("storage_failed", 500,
                    "falha ao limpar armazenamento: "
                            + error.getClass().getSimpleName() + " "
                            + error.getMessage());
        }
        JSONObject out = result.get();
        JSONArray notes = out == null ? null
                : out.optJSONArray("notes");
        if (notes != null) {
            runStorageWork(work, notes);
        }
        return out;
    }

    /** Diretorios a apagar fora da main, com o escopo de cada um. */
    private static final class StorageWork {
        final List<File> dirs = new ArrayList<>();
        final List<String> scopes = new ArrayList<>();
        boolean downloads;
    }

    private void runStorageWork(StorageWork work, JSONArray notes) {
        long deadline = System.currentTimeMillis() + 20000;
        boolean cacheDone = false;
        int indexedRemoved = 0;
        int cacheStorageRemoved = 0;
        boolean partial = false;
        for (int i = 0; i < work.dirs.size(); i++) {
            String scope = work.scopes.get(i);
            boolean existed = work.dirs.get(i).exists();
            boolean removed = deleteRecursively(
                    work.dirs.get(i), deadline);
            if (existed && !removed) {
                partial = true;
            }
            if ("cache".equals(scope)) {
                cacheDone = true;
            } else if ("indexeddb".equals(scope)) {
                if (removed) indexedRemoved++;
            } else if ("cache_storage".equals(scope)) {
                if (removed) cacheStorageRemoved++;
            }
        }
        if (cacheDone) {
            notes.put("cache HTTP do WebView e cache do app "
                    + "limpos (global)");
        }
        if (work.scopes.contains("indexeddb")) {
            notes.put("indexeddb: diretorios internos removidos="
                    + indexedRemoved + " (global; WebView nao isola "
                    + "por dominio; pode exigir reabrir instancias)");
        }
        if (work.scopes.contains("cache_storage")) {
            notes.put("cache_storage: diretorios internos removidos="
                    + cacheStorageRemoved + " (global; WebView nao "
                    + "isola por dominio; pode exigir reabrir "
                    + "instancias)");
        }
        if (work.downloads) {
            int records = 0;
            synchronized (instances) {
                for (Instance instance : instances.values()) {
                    synchronized (instance.downloads) {
                        records += instance.downloads.size();
                        instance.downloads.clear();
                    }
                }
            }
            File downloadsDir = new File(
                    context.getFilesDir(), "downloads");
            if (downloadsDir.exists() && !deleteRecursively(
                    downloadsDir, deadline)) {
                partial = true;
            }
            notes.put("registros de download limpos=" + records
                    + "; downloads externos nao sao gerenciados "
                    + "pelo navegador");
        }
        if (partial) {
            notes.put("limpeza parcial: deadline de 20s atingido "
                    + "ou arquivo em uso; repita para concluir");
        }
    }

    private JSONObject clearStorageOnMain(String scope, String domain,
                                          StorageWork work) {
        String safeScope = scope == null ? "" : scope.trim();
        String safeDomain = Domains.normalizeDomainInput(
                domain == null ? "" : domain);
        JSONObject out = new JSONObject();
        JSONArray notes = new JSONArray();
        try {
            out.put("scope", safeScope);
            out.put("domain", safeDomain);
        } catch (JSONException ignored) {
            // Nao falha.
        }
        switch (safeScope) {
            case "cookies":
                clearCookies(safeDomain, notes);
                break;
            case "web_storage":
                clearWebStorage(safeDomain, notes);
                break;
            case "cache":
                clearCache(work);
                break;
            case "indexeddb":
            case "cache_storage":
                clearWebViewDataDirs(safeScope, work);
                break;
            case "downloads":
                work.downloads = true;
                break;
            case "domain":
                if (safeDomain.isEmpty()) {
                    throw new WebError("invalid_domain", 400,
                            "scope domain exige domain");
                }
                clearCookies(safeDomain, notes);
                clearWebStorage(safeDomain, notes);
                notes.put("cache/indexeddb/cache_storage nao sao isolaveis "
                        + "por dominio no WebView e nao foram tocados");
                break;
            case "all":
                clearCookies("", notes);
                clearWebStorage("", notes);
                clearCache(work);
                clearWebViewDataDirs("indexeddb", work);
                clearWebViewDataDirs("cache_storage", work);
                work.downloads = true;
                break;
            default:
                throw new WebError("invalid_scope", 400,
                        "scope invalido: " + scope);
        }
        try {
            out.put("cleared", true);
            out.put("scopeApplied", safeDomain.isEmpty()
                    || safeScope.equals("all") ? "global" : "domain");
            out.put("notes", notes);
            out.put("contextTouched", false);
        } catch (JSONException ignored) {
            // Nao falha.
        }
        events.emit("browser.storage_cleared", "storage", "", "", 0,
                safeDomain, data("scope", safeScope));
        return out;
    }

    private void clearCookies(String domain, JSONArray notes) {
        CookieManager manager = CookieManager.getInstance();
        if (domain.isEmpty()) {
            CountDownLatch done = new CountDownLatch(1);
            manager.removeAllCookies(value -> done.countDown());
            // Na thread principal o callback so roda depois; nao espera.
            if (Looper.myLooper() != Looper.getMainLooper()) {
                await(done, 3000);
            }
            manager.flush();
            notes.put("todos os cookies removidos (global)");
            return;
        }
        // Sem API por dominio: expira os nomes visiveis para o dominio.
        String cookieHeader = manager.getCookie("https://" + domain + "/");
        int expired = 0;
        if (cookieHeader != null) {
            for (String pair : cookieHeader.split(";")) {
                String name = pair.split("=", 2)[0].trim();
                if (name.isEmpty()) {
                    continue;
                }
                String expire = name + "=; Max-Age=0; Path=/";
                manager.setCookie("https://" + domain + "/", expire);
                manager.setCookie("https://" + domain + "/",
                        expire + "; Domain=." + domain);
                expired++;
            }
        }
        manager.flush();
        notes.put("cookies de " + domain + " expirados pelo nome ("
                + expired + "); cookies HttpOnly de subdominios podem restar");
    }

    private void clearWebStorage(String domain, JSONArray notes) {
        if (domain.isEmpty()) {
            WebStorage.getInstance().deleteAllData();
            notes.put("web storage (local/session/SQL) apagado (global)");
            return;
        }
        WebStorage.getInstance().deleteOrigin("https://" + domain);
        WebStorage.getInstance().deleteOrigin("http://" + domain);
        notes.put("web storage da origem " + domain + " apagado");
    }

    /** Na main: so o clearCache das WebViews; o diretorio vai pro work. */
    private void clearCache(StorageWork work) {
        synchronized (instances) {
            for (Instance instance : instances.values()) {
                if (instance.webView != null) {
                    instance.webView.clearCache(true);
                }
            }
        }
        work.dirs.add(context.getCacheDir());
        work.scopes.add("cache");
    }

    /** Coleta os diretorios; apagar e fora da main, no runStorageWork. */
    private void clearWebViewDataDirs(String scope, StorageWork work) {
        File base = new File(context.getApplicationInfo().dataDir,
                "app_webview");
        String[] names = scope.equals("indexeddb")
                ? new String[]{"Default/IndexedDB", "IndexedDB"}
                : new String[]{"Default/Service Worker/CacheStorage",
                        "Service Worker/CacheStorage"};
        boolean found = false;
        for (String name : names) {
            File dir = new File(base, name);
            if (dir.isDirectory()) {
                work.dirs.add(dir);
                work.scopes.add(scope);
                found = true;
            }
        }
        if (!found) {
            // Mantem a nota removidos=0 do comportamento anterior.
            work.dirs.add(new File(base, names[0]));
            work.scopes.add(scope);
        }
    }

    private boolean deleteRecursively(File file, long deadlineMs) {
        if (file == null || !file.exists()) {
            return false;
        }
        if (System.currentTimeMillis() > deadlineMs) {
            return false;
        }
        boolean ok = true;
        File[] children = file.listFiles();
        if (children != null) {
            for (File child : children) {
                if (!deleteRecursively(child, deadlineMs)) {
                    ok = false;
                }
            }
        }
        return file.delete() && ok;
    }

    // --- WebView / overlay ---

    private void createWebView(Instance instance) {
        WindowManager windowManager = (WindowManager)
                context.getSystemService(Context.WINDOW_SERVICE);
        WebView webView = new WebView(context);
        instance.webView = webView;
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setSafeBrowsingEnabled(true);
        instance.defaultUserAgent = settings.getUserAgentString();
        applyLayout(instance);
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true);
        webView.addJavascriptInterface(new Bridge(instance), "__opusBrowserBridge");
        webView.setWebViewClient(new Client(instance));
        webView.setWebChromeClient(new Chrome(instance));
        webView.setDownloadListener((url, userAgent, contentDisposition,
                                     mimeType, contentLength) -> {
            JSONObject download = new JSONObject();
            try {
                download.put("url", Redactor.url(url));
                download.put("mimeType", mimeType == null ? "" : mimeType);
                download.put("contentLength", contentLength);
                download.put("timestampMs", System.currentTimeMillis());
            } catch (JSONException ignored) {
                // Nao falha.
            }
            synchronized (instance.downloads) {
                instance.downloads.add(download);
            }
            addLog(instance, "dom", "info",
                    "download observado (nao baixado): " + Redactor.url(url),
                    "download");
            emit("browser.download", instance, download);
        });

        WebWindow window = windows.register(instance.id, webView,
                instance.url, "visible".equals(instance.mode));
        instance.bar = window.bar();
        instance.barTitle = window.title();
        instance.progressBar = window.progress();
    }

    /**
     * Aplica o layout na WebView (thread principal). Desktop: UA de
     * computador derivado do padrao, viewport largo + overview (a
     * pagina de ~1280 CSS px cabe na tela). Device: UA padrao do
     * aparelho e viewport/overview desligados, como antes da 0.8.0.
     */
    private void applyLayout(Instance instance) {
        if (instance.webView == null) {
            return;
        }
        WebSettings settings = instance.webView.getSettings();
        String ua = WebLayoutLogic.userAgent(instance.layout,
                instance.defaultUserAgent);
        settings.setUserAgentString(ua.isEmpty() ? null : ua);
        instance.userAgent = ua;
        settings.setUseWideViewPort(
                WebLayoutLogic.useWideViewPort(instance.layout));
        settings.setLoadWithOverviewMode(
                WebLayoutLogic.loadWithOverviewMode(instance.layout));
        instance.webView.setInitialScale(0);
        instance.updatedAt = System.currentTimeMillis();
    }

    private void applyMode(Instance instance) {
        if ("visible".equals(instance.mode)) {
            windows.restore(instance.id);
        } else {
            windows.minimize(instance.id);
        }
    }

    private void destroy(Instance instance) {
        windows.release(instance.id);
        if (instance.webView != null) {
            instance.webView.stopLoading();
            instance.webView.removeJavascriptInterface("__opusBrowserBridge");
            instance.webView.destroy();
            instance.webView = null;
        }
        instance.state = "closed";
    }

    private final class Client extends WebViewClient {
        private final Instance instance;

        Client(Instance instance) {
            this.instance = instance;
        }

        @Override
        public WebResourceResponse shouldInterceptRequest(
                WebView view, WebResourceRequest request) {
            // So observa: nunca bloqueia nem modifica a resposta.
            String url = String.valueOf(request.getUrl());
            JSONObject record = newNetworkRecord(instance, url,
                    request.getMethod(), "intercept",
                    request.isForMainFrame(), request.getRequestHeaders());
            emit("network.request", instance, networkEventData(record));
            return null;
        }

        @Override
        public void onPageStarted(WebView view, String url,
                                  android.graphics.Bitmap favicon) {
            instance.url = url;
            instance.state = "loading";
            instance.progress = 0;
            instance.updatedAt = System.currentTimeMillis();
            boolean reload = instance.pendingReload;
            instance.pendingReload = false;
            if (!instance.startedOnce) {
                instance.generation = 1;
                instance.startedOnce = true;
            } else {
                instance.generation++;
            }
            instance.lastStartedUrl = url;
            windows.onNavigate(instance.id, url);
            emit(reload ? "browser.reload" : "browser.navigation",
                    instance, data("url", Redactor.url(url)));
            view.evaluateJavascript(INSTRUMENTATION, null);
        }

        @Override
        public void onPageFinished(WebView view, String url) {
            instance.url = url;
            if (!"error".equals(instance.state)) {
                instance.state = "ready";
            }
            instance.progress = 100;
            instance.canGoBack = view.canGoBack();
            instance.canGoForward = view.canGoForward();
            instance.updatedAt = System.currentTimeMillis();
            view.evaluateJavascript(INSTRUMENTATION, null);
            emit("browser.loaded", instance, data("url", Redactor.url(url)));
        }

        @Override
        public void doUpdateVisitedHistory(WebView view, String url,
                                           boolean isReload) {
            instance.url = url;
            instance.canGoBack = view.canGoBack();
            instance.canGoForward = view.canGoForward();
            // SPA (pushState) nao cria geracao: mesmo documento.
            addLog(instance, "dom", "info",
                    "history " + Redactor.url(url), "history");
        }

        @Override
        public void onReceivedError(WebView view, WebResourceRequest request,
                                    WebResourceError error) {
            String message = String.valueOf(error.getDescription());
            addLog(instance, "error", "error",
                    message + " em " + Redactor.url(
                            String.valueOf(request.getUrl())), "network");
            if (request.isForMainFrame()) {
                instance.state = "error";
                instance.lastError = message;
            }
            emit("browser.error", instance, data("error", message,
                    "url", Redactor.url(String.valueOf(request.getUrl()))));
        }

        @Override
        public void onReceivedHttpError(WebView view,
                                        WebResourceRequest request,
                                        WebResourceResponse response) {
            JSONObject info = new JSONObject();
            try {
                info.put("url", String.valueOf(request.getUrl()));
                info.put("method", request.getMethod());
                info.put("status", response.getStatusCode());
            } catch (JSONException ignored) {
                // Nao falha.
            }
            JSONObject record = enrichNetwork(instance, info, "http-error");
            emit("network.response", instance, networkEventData(record));
        }

        @Override
        public void onReceivedSslError(WebView view, SslErrorHandler handler,
                                       SslError error) {
            // Nunca ignora SSL: cancela e reporta.
            handler.cancel();
            String message = "ssl_error " + error.getPrimaryError()
                    + " em " + Redactor.url(error.getUrl());
            instance.state = "error";
            instance.lastError = message;
            addLog(instance, "error", "error", message, "ssl");
            emit("browser.ssl_error", instance, data("error", message));
        }
    }

    private final class Chrome extends WebChromeClient {
        private final Instance instance;

        Chrome(Instance instance) {
            this.instance = instance;
        }

        @Override
        public void onReceivedIcon(WebView view, android.graphics.Bitmap icon) {
            windows.onFavicon(instance.id, view.getUrl(), icon);
        }

        @Override
        public void onProgressChanged(WebView view, int newProgress) {
            instance.progress = newProgress;
            if (instance.progressBar != null) {
                instance.progressBar.setProgress(newProgress);
                instance.progressBar.setVisibility(
                        "visible".equals(instance.mode) && newProgress < 100
                                ? View.VISIBLE : View.GONE);
            }
        }

        @Override
        public void onReceivedTitle(WebView view, String title) {
            instance.title = title == null ? "" : title;
            if (instance.barTitle != null) {
                instance.barTitle.setText(instance.title.isEmpty()
                        ? instance.url
                        : instance.title + " - "
                                + Domains.hostOf(instance.url));
            }
        }

        @Override
        public boolean onConsoleMessage(ConsoleMessage message) {
            String level = message.messageLevel().name().toLowerCase(
                    java.util.Locale.US);
            addLog(instance, "console", level,
                    message.message() + " (" + message.sourceId() + ":"
                            + message.lineNumber() + ")", "console");
            if (message.messageLevel() == ConsoleMessage.MessageLevel.ERROR) {
                emit("javascript.error", instance,
                        data("error", Redactor.cap(
                                Redactor.text(message.message()), 1000)));
            }
            return true;
        }
    }

    /** Ponte da instrumentacao JS (fetch/XHR/perf/erros/DOM). */
    private final class Bridge {
        private final Instance instance;

        Bridge(Instance instance) {
            this.instance = instance;
        }

        @JavascriptInterface
        public void network(String json) {
            if (json == null || json.length() > 131072) return;
            try {
                JSONObject info = new JSONObject(json);
                JSONObject record = enrichNetwork(instance, info,
                        "instrumentation");
                emit("network.response", instance, networkEventData(record));
            } catch (Exception ignored) {
                // Pagina nao derruba a ponte.
            }
        }

        @JavascriptInterface
        public void perf(String json) {
            if (json == null || json.length() > 262144) return;
            try {
                JSONArray entries = new JSONArray(json);
                int cap = Math.min(entries.length(), 200);
                for (int i = 0; i < cap; i++) {
                    JSONObject entry = entries.optJSONObject(i);
                    if (entry != null) {
                        enrichNetwork(instance, entry, "performance");
                    }
                }
            } catch (Exception ignored) {
                // Idem.
            }
        }

        @JavascriptInterface
        public void sse(String json) {
            if (json == null || json.length() > 131072) return;
            try {
                handleSse(instance, new JSONObject(json));
            } catch (Exception ignored) {
                // Pagina nao derruba a ponte.
            }
        }

        @JavascriptInterface
        public void log(String kind, String level, String message) {
            String safeKind = kind == null ? "javascript" : kind;
            if (!safeKind.equals("javascript") && !safeKind.equals("error")
                    && !safeKind.equals("dom")) {
                safeKind = "javascript";
            }
            addLog(instance, safeKind, level == null ? "info" : level,
                    message == null ? "" : message, "instrumentation");
            if (safeKind.equals("error")) {
                emit("javascript.error", instance, data("error",
                        Redactor.cap(Redactor.text(
                                message == null ? "" : message), 1000)));
            }
        }
    }

    /**
     * Reporte da instrumentacao EventSource: mantem a conexao no
     * registro SSE, a mensagem (com teto/redacao) na lista propria,
     * o registro de rede categoria sse atualizado e emite sse.*.
     * O EventSource nativo da pagina nao e alterado.
     */
    private void handleSse(Instance instance, JSONObject info) {
        String kind = info.optString("kind", "");
        String connectionId = info.optString("connectionId", "");
        if (connectionId.isEmpty()) {
            return;
        }
        String url = info.optString("url", "");
        int readyState = info.optInt("readyState", 0);
        String state = SseLogic.connectionState(kind, readyState);
        long now = System.currentTimeMillis();
        JSONObject connection = null;
        synchronized (instance.sseConnections) {
            for (JSONObject candidate : instance.sseConnections) {
                if (connectionId.equals(
                        candidate.optString("connectionId"))) {
                    connection = candidate;
                    break;
                }
            }
            if (connection == null) {
                connection = new JSONObject();
                try {
                    connection.put("connectionId", connectionId);
                    connection.put("instanceId", instance.id);
                    connection.put("sessionId", instance.sessionId);
                    connection.put("generation", instance.generation);
                    connection.put("url", Redactor.url(url));
                    connection.put("domain", Domains.hostOf(url));
                    connection.put("transport", "sse");
                    connection.put("withCredentials",
                            info.optBoolean("withCredentials"));
                    connection.put("createdAtMs", now);
                    connection.put("openedAtMs", JSONObject.NULL);
                    connection.put("closedAtMs", JSONObject.NULL);
                    connection.put("messageCount", 0);
                    connection.put("errorCount", 0);
                    connection.put("lastEventId", "");
                    connection.put("lastEventType", "");
                    connection.put("source", "eventsource");
                } catch (JSONException ignored) {
                    // Nao falha.
                }
                instance.sseConnections.add(connection);
                while (instance.sseConnections.size()
                        > SseLogic.MAX_CONNECTIONS_PER_INSTANCE) {
                    instance.sseConnections.remove(0);
                }
            }
            try {
                connection.put("state", state);
                connection.put("readyState", readyState);
                connection.put("updatedAtMs", now);
                if (!url.isEmpty()) {
                    connection.put("url", Redactor.url(url));
                    connection.put("domain", Domains.hostOf(url));
                }
                if (!info.optString("origin", "").isEmpty()) {
                    connection.put("origin",
                            Redactor.url(info.optString("origin")));
                }
                if ("open".equals(kind)
                        && connection.isNull("openedAtMs")) {
                    connection.put("openedAtMs", now);
                }
                if ("close".equals(kind) || "closed".equals(state)) {
                    connection.put("closedAtMs", now);
                }
                if ("error".equals(kind)) {
                    connection.put("errorCount",
                            connection.optInt("errorCount") + 1);
                }
            } catch (JSONException ignored) {
                // Nao falha.
            }
        }

        JSONObject message = null;
        if ("message".equals(kind)) {
            String eventType = SseLogic.eventType(
                    info.optString("eventType", "message"));
            String lastEventId = Redactor.cap(
                    info.optString("lastEventId", ""), 512);
            JSONObject rawData = info.optJSONObject("data");
            String text = rawData == null ? "" : rawData.optString("text", "");
            long bytes = rawData == null ? text.length()
                    : rawData.optLong("bytes", text.length());
            boolean truncated = rawData != null
                    && (rawData.optBoolean("truncated")
                            || text.length() > SseLogic.MAX_DATA_CHARS);
            JSONObject dataJson = new JSONObject();
            message = new JSONObject();
            try {
                dataJson.put("text", Redactor.cap(Redactor.text(text),
                        SseLogic.MAX_DATA_CHARS));
                dataJson.put("bytes", bytes);
                dataJson.put("truncated", truncated);
                dataJson.put("contentType", "text/event-stream");
                message.put("id", UUID.randomUUID().toString());
                message.put("connectionId", connectionId);
                message.put("instanceId", instance.id);
                message.put("sessionId", instance.sessionId);
                message.put("generation", instance.generation);
                message.put("url", Redactor.url(url));
                message.put("domain", Domains.hostOf(url));
                message.put("origin",
                        Redactor.url(info.optString("origin", "")));
                message.put("eventType", eventType);
                message.put("data", dataJson);
                message.put("lastEventId", lastEventId);
                message.put("timestampMs", now);
            } catch (JSONException ignored) {
                // Nao falha.
            }
            synchronized (instance.sseMessages) {
                instance.sseMessages.add(message);
                while (instance.sseMessages.size()
                        > SseLogic.MAX_MESSAGES_PER_INSTANCE) {
                    instance.sseMessages.remove(0);
                }
            }
            synchronized (instance.sseConnections) {
                try {
                    connection.put("messageCount",
                            connection.optInt("messageCount") + 1);
                    connection.put("lastEventId", lastEventId);
                    connection.put("lastEventType", eventType);
                } catch (JSONException ignored) {
                    // Nao falha.
                }
            }
        }

        updateSseNetworkRecord(instance, connection, kind, state);
        JSONObject eventData = data("connectionId", connectionId,
                "url", Redactor.url(url), "state", state,
                "readyState", readyState);
        try {
            if (message != null) {
                eventData.put("messageId", message.optString("id"));
                eventData.put("eventType",
                        message.optString("eventType"));
                eventData.put("lastEventId",
                        message.optString("lastEventId"));
                JSONObject dataJson = message.optJSONObject("data");
                if (dataJson != null) {
                    eventData.put("dataText", Redactor.cap(
                            dataJson.optString("text"),
                            SseLogic.MAX_EVENT_DATA_CHARS));
                    eventData.put("dataTruncated",
                            dataJson.optBoolean("truncated")
                                    || dataJson.optString("text").length()
                                            > SseLogic.MAX_EVENT_DATA_CHARS);
                }
            }
        } catch (JSONException ignored) {
            // Nao falha.
        }
        String type = "message".equals(kind) ? "sse.message"
                : "open".equals(kind) ? "sse.open"
                : "error".equals(kind) ? "sse.error"
                : "close".equals(kind) ? "sse.close"
                : "sse.connecting";
        emit(type, instance, eventData);
    }

    /**
     * Espelha a conexao SSE no registro de rede (categoria sse):
     * reaproveita o registro do shouldInterceptRequest (Accept
     * text/event-stream) ou cria um. Status HTTP nao e exposto pelo
     * EventSource, entao nao e inventado; observedResponse vira true
     * no open/mensagem.
     */
    private void updateSseNetworkRecord(Instance instance,
                                        JSONObject connection,
                                        String kind, String state) {
        String connectionId = connection.optString("connectionId");
        String url = connection.optString("url");
        JSONObject target = null;
        synchronized (instance.network) {
            for (int i = instance.network.size() - 1; i >= 0; i--) {
                JSONObject candidate = instance.network.get(i);
                if (connectionId.equals(
                        candidate.optString("connectionId"))) {
                    target = candidate;
                    break;
                }
            }
            if (target == null) {
                for (int i = instance.network.size() - 1; i >= 0; i--) {
                    JSONObject candidate = instance.network.get(i);
                    if ("sse".equals(candidate.optString("category"))
                            && url.equals(candidate.optString("url"))
                            && candidate.optString("connectionId").isEmpty()
                            && candidate.optInt("generation")
                                    == instance.generation) {
                        target = candidate;
                        break;
                    }
                }
            }
        }
        if (target == null) {
            Map<String, String> headers = new LinkedHashMap<>();
            headers.put("Accept", "text/event-stream");
            target = newNetworkRecord(instance, url, "GET", "eventsource",
                    false, headers);
        }
        synchronized (instance.network) {
            try {
                target.put("category", "sse");
                target.put("transport", "sse");
                target.put("stream", true);
                target.put("contentType", "text/event-stream");
                target.put("connectionId", connectionId);
                target.put("sseState", state);
                target.put("messageCount",
                        connection.optInt("messageCount"));
                target.put("lastEventId",
                        connection.optString("lastEventId"));
                if ("open".equals(kind) || "message".equals(kind)) {
                    target.put("observedResponse", true);
                }
            } catch (JSONException ignored) {
                // Nao falha.
            }
        }
    }

    private JSONObject networkEventData(JSONObject record) {
        JSONObject data = new JSONObject();
        try {
            data.put("recordId", record.optString("id"));
            data.put("url", record.optString("url"));
            data.put("method", record.optString("method"));
            data.put("category", record.optString("category"));
            if (!record.isNull("status")) {
                data.put("status", record.optInt("status"));
            }
        } catch (JSONException ignored) {
            // Nao falha.
        }
        return data;
    }

    private void emit(String type, Instance instance, JSONObject data) {
        events.emit(type, "web:" + instance.id, instance.sessionId,
                instance.id, instance.generation,
                Domains.hostOf(instance.url), data);
    }

    private JSONObject snapshot(Instance instance) {
        JSONObject json = new JSONObject();
        long estimatedBytes = 0;
        int networkCount;
        synchronized (instance.network) {
            networkCount = instance.network.size();
            for (JSONObject record : instance.network) {
                if (!record.isNull("sizeBytes")) {
                    estimatedBytes += record.optLong("sizeBytes");
                }
                JSONObject body = record.optJSONObject("capturedBody");
                if (body != null) {
                    estimatedBytes += body.optLong("bytes");
                }
            }
        }
        int logCount;
        synchronized (instance.logs) {
            logCount = instance.logs.size();
        }
        try {
            json.put("id", instance.id);
            json.put("instanceId", instance.id);
            json.put("sessionId", instance.sessionId);
            json.put("url", Redactor.url(instance.url));
            json.put("domain", Domains.hostOf(instance.url));
            json.put("title", instance.title);
            json.put("mode", instance.mode);
            json.put("layout", instance.layout);
            json.put("userAgent", instance.userAgent);
            json.put("viewportWidth",
                    WebLayoutLogic.viewportWidth(instance.layout));
            json.put("state", instance.state);
            json.put("generation", instance.generation);
            json.put("progress", instance.progress);
            json.put("estimatedBytes", estimatedBytes);
            json.put("bytesSource",
                    "soma de sizeBytes (performance/fetch) + corpos capturados");
            json.put("canGoBack", instance.canGoBack);
            json.put("canGoForward", instance.canGoForward);
            json.put("history", new JSONObject()
                    .put("canGoBack", instance.canGoBack)
                    .put("canGoForward", instance.canGoForward));
            json.put("networkCount", networkCount);
            int sseOpen = 0;
            int sseTotal;
            synchronized (instance.sseConnections) {
                sseTotal = instance.sseConnections.size();
                for (JSONObject connection : instance.sseConnections) {
                    if ("open".equals(connection.optString("state"))) {
                        sseOpen++;
                    }
                }
            }
            int sseMessageCount;
            synchronized (instance.sseMessages) {
                sseMessageCount = instance.sseMessages.size();
            }
            json.put("sseConnectionCount", sseTotal);
            json.put("sseOpenCount", sseOpen);
            json.put("sseMessageCount", sseMessageCount);
            json.put("logCount", logCount);
            json.put("lastError", instance.lastError);
            json.put("createdAt", instance.createdAt);
            json.put("updatedAt", instance.updatedAt);
        } catch (JSONException ignored) {
            // Nao falha.
        }
        return json;
    }

    private void waitForLoad(Instance instance, long waitMs) {
        if (waitMs <= 0
                || Looper.myLooper() == Looper.getMainLooper()) {
            // Na thread principal esperar o load congelaria a UI
            // (o callback de pagina pronta roda nela). Quem chama
            // da main recebe o snapshot "loading" e o estado vivo
            // atualiza sozinho.
            return;
        }
        long deadline = System.currentTimeMillis()
                + Math.min(waitMs, MAX_WAIT_MS);
        while (System.currentTimeMillis() < deadline) {
            if ("ready".equals(instance.state)
                    || "error".equals(instance.state)) {
                return;
            }
            try {
                Thread.sleep(100);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    private static boolean await(CountDownLatch latch, long timeoutMs) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            // Nunca bloquear a UI esperando um latch cujo callback
            // foi postado na propria main: seria deadlock ate o
            // timeout. A tarefa postada roda em seguida e o estado
            // vivo reflete o resultado.
            return false;
        }
        try {
            return latch.await(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private static String headerValue(Map<String, String> headers,
                                      String name) {
        for (Map.Entry<String, String> entry : headers.entrySet()) {
            if (entry.getKey() != null
                    && entry.getKey().equalsIgnoreCase(name)) {
                return entry.getValue() == null ? "" : entry.getValue();
            }
        }
        return "";
    }

    private static JSONObject data(Object... pairs) {
        JSONObject json = new JSONObject();
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            try {
                json.put(String.valueOf(pairs[i]), pairs[i + 1]);
            } catch (JSONException ignored) {
                // Nao falha.
            }
        }
        return json;
    }

    private static JSONObject copy(JSONObject json) {
        try {
            return new JSONObject(json.toString());
        } catch (JSONException e) {
            return new JSONObject();
        }
    }

    private static List<JSONObject> copyList(List<JSONObject> list) {
        List<JSONObject> out = new ArrayList<>();
        for (JSONObject item : list) {
            out.add(copy(item));
        }
        return out;
    }

    /**
     * Instrumentacao injetada por documento: fetch/XHR com corpo
     * capturado (teto; stream text/event-stream nunca e consumido,
     * so classificado sse), EventSource observado sem alterar o
     * comportamento nativo, erros JS, MutationObserver com teto e
     * PerformanceResourceTiming. Nao altera respostas da pagina.
     */
    private static final String INSTRUMENTATION =
            "(function(){if(window.__devApiInstalled)return;"
            + "window.__devApiInstalled=true;"
            + "var B=window.__opusBrowserBridge;if(!B)return;"
            + "function cap(s){s=String(s==null?'':s);"
            + "return{text:s.slice(0," + MAX_BODY_CHARS + "),"
            + "bytes:s.length,truncated:s.length>" + MAX_BODY_CHARS + "};}"
            + "function send(o){try{B.network(JSON.stringify(o));}catch(e){}}"
            + "window.addEventListener('error',function(e){"
            + "try{B.log('error','error',String(e.message||e.error||e)"
            + "+' @ '+(e.filename||'')+':'+(e.lineno||0));}catch(x){}});"
            + "window.addEventListener('unhandledrejection',function(e){"
            + "try{B.log('error','error','unhandledrejection: '"
            + "+String((e.reason&&e.reason.stack)||e.reason));}catch(x){}});"
            + "var of=window.fetch;"
            + "if(of){window.fetch=function(input,init){"
            + "var url=typeof input==='string'?input:(input&&input.url)||'';"
            + "var method=(init&&init.method)||(input&&input.method)||'GET';"
            + "var t0=performance.now();"
            + "var reqBody=null;"
            + "try{if(init&&typeof init.body==='string')"
            + "reqBody=cap(init.body);}catch(e){}"
            + "return of.apply(this,arguments).then(function(res){"
            + "var info={url:res.url||url,method:method,category:'fetch',"
            + "status:res.status,durationMs:Math.round(performance.now()-t0)};"
            + "if(reqBody)info.requestBody=reqBody;"
            + "try{var ct=res.headers.get('content-type')||'';"
            + "info.contentType=ct;"
            + "if(ct.indexOf('text/event-stream')>=0){"
            + "info.category='sse';info.transport='sse';info.stream=true;"
            + "send(info);}"
            + "else if(/text|json|xml|javascript/.test(ct)){"
            + "res.clone().text().then(function(txt){"
            + "var b=cap(txt);b.contentType=ct;info.capturedBody=b;"
            + "info.sizeBytes=txt.length;send(info);})"
            + ".catch(function(){send(info);});}"
            + "else{send(info);}}catch(e){send(info);}"
            + "return res;},function(err){"
            + "send({url:url,method:method,category:'fetch',"
            + "durationMs:Math.round(performance.now()-t0),"
            + "error:String(err)});throw err;});};}"
            + "var OX=window.XMLHttpRequest;"
            + "if(OX){var open=OX.prototype.open,sendX=OX.prototype.send;"
            + "OX.prototype.open=function(m,u){this.__devApi={method:m,url:u};"
            + "return open.apply(this,arguments);};"
            + "OX.prototype.send=function(body){var self=this;"
            + "var meta=self.__devApi||{method:'GET',url:''};"
            + "var t0=performance.now();"
            + "self.addEventListener('loadend',function(){"
            + "var info={url:self.responseURL||meta.url,method:meta.method,"
            + "category:'xhr',status:self.status,"
            + "durationMs:Math.round(performance.now()-t0)};"
            + "try{if(typeof body==='string')info.requestBody=cap(body);"
            + "var ct=self.getResponseHeader('content-type')||'';"
            + "info.contentType=ct;"
            + "if(ct.indexOf('text/event-stream')>=0){"
            + "info.category='sse';info.transport='sse';info.stream=true;}"
            + "else if((!self.responseType||self.responseType==='text')"
            + "&&/text|json|xml|javascript/.test(ct)){"
            + "var b=cap(self.responseText||'');b.contentType=ct;"
            + "info.capturedBody=b;info.sizeBytes=(self.responseText||'').length;}"
            + "}catch(e){}"
            + "send(info);});"
            + "return sendX.apply(this,arguments);};}"
            + "var OES=window.EventSource;"
            + "if(OES&&!OES.__devApiWrapped){"
            + "var sseSeq=0;var sseRegistry={};"
            + "window.__devApiSseClose=function(id){"
            + "var es=sseRegistry[id];if(es){try{es.close();}catch(e){}"
            + "return true;}return false;};"
            + "function capSse(v){var t=String(v==null?'':v);"
            + "return{text:t.slice(0," + SseLogic.MAX_DATA_CHARS + "),"
            + "bytes:t.length,truncated:t.length>"
            + SseLogic.MAX_DATA_CHARS + "};}"
            + "function DevApiEventSource(url,init){"
            + "var es=new OES(url,init);"
            + "var id='sse-'+(++sseSeq)+'-'+Date.now();"
            + "sseRegistry[id]=es;es.__devApiTypes={};"
            + "function report(kind,ev){try{B.sse(JSON.stringify({"
            + "connectionId:id,kind:kind,url:es.url||String(url),"
            + "withCredentials:!!es.withCredentials,"
            + "readyState:es.readyState,"
            + "eventType:ev?ev.type:'',"
            + "data:ev&&typeof ev.data==='string'?capSse(ev.data):null,"
            + "lastEventId:ev&&ev.lastEventId?String(ev.lastEventId):'',"
            + "origin:ev&&ev.origin?String(ev.origin):''}));}catch(e){}}"
            + "report('connecting',null);"
            + "es.addEventListener('open',function(ev){report('open',ev);});"
            + "es.addEventListener('message',"
            + "function(ev){report('message',ev);});"
            + "es.addEventListener('error',function(ev){report('error',ev);});"
            + "var origAdd=es.addEventListener.bind(es);"
            + "es.addEventListener=function(type,listener,options){"
            + "if(type&&type!=='open'&&type!=='message'&&type!=='error'"
            + "&&!es.__devApiTypes[type]){es.__devApiTypes[type]=true;"
            + "origAdd(type,function(ev){report('message',ev);});}"
            + "return origAdd(type,listener,options);};"
            + "var origClose=es.close.bind(es);"
            + "es.close=function(){var r=origClose();"
            + "delete sseRegistry[id];report('close',null);return r;};"
            + "return es;}"
            + "DevApiEventSource.prototype=OES.prototype;"
            + "DevApiEventSource.CONNECTING=0;"
            + "DevApiEventSource.OPEN=1;"
            + "DevApiEventSource.CLOSED=2;"
            + "DevApiEventSource.__devApiWrapped=true;"
            + "try{window.EventSource=DevApiEventSource;}catch(e){}}"
            + "try{var seen=0;"
            + "var mo=new MutationObserver(function(muts){"
            + "if(seen>=200){mo.disconnect();return;}"
            + "seen+=muts.length;"
            + "try{B.log('dom','info','mutations '+muts.length"
            + "+' total '+seen);}catch(e){}});"
            + "if(document.documentElement)"
            + "mo.observe(document.documentElement,"
            + "{childList:true,subtree:true,attributes:true});"
            + "}catch(e){}"
            + "try{var po=new PerformanceObserver(function(list){"
            + "var out=[];list.getEntries().forEach(function(en){"
            + "out.push({url:en.name,method:'GET',"
            + "category:en.initiatorType||'other',"
            + "durationMs:Math.round(en.duration),"
            + "sizeBytes:en.transferSize||en.encodedBodySize||null,"
            + "status:en.responseStatus||null});});"
            + "if(out.length)try{B.perf(JSON.stringify(out));}catch(e){}});"
            + "po.observe({type:'resource',buffered:true});}catch(e){}"
            + "})();";
}
