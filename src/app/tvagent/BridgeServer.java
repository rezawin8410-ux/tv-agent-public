package app.tvagent;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.util.Base64;
import android.view.View;
import android.webkit.CookieManager;
import android.webkit.WebView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Local-only HTTP bridge (127.0.0.1:8765). Dual-pane aware: every page endpoint
 * accepts pane:"top" (TradingView) or pane:"bottom" (exchange). Default: top.
 */
public class BridgeServer {
    private static ExecutorService pool;

    public static void start(Context ctx) {
        pool = Executors.newFixedThreadPool(4);
        new Thread(() -> {
            ServerSocket ss = null;
            try {
                ss = new ServerSocket(App.FIXED_PORT, 8, InetAddress.getByName("127.0.0.1"));
                App.port = App.FIXED_PORT;
            } catch (Exception ignored) { }
            if (ss == null) {
                int base = 20000 + (int) (Math.abs(new java.util.Random().nextInt() % 20000));
                for (int i = 0; i < 200; i++) {
                    int p = base + i;
                    if (p > 65535) p = 20000 + i;
                    try { ss = new ServerSocket(p, 8, InetAddress.getByName("127.0.0.1")); App.port = p; break; }
                    catch (Exception ignored) { }
                }
            }
            if (ss == null) { App.event("bridge: no port available"); return; }
            App.event("bridge listening on 127.0.0.1:" + App.port);
            Endpoint.publish();
            while (true) {
                try {
                    Socket s = ss.accept();
                    pool.execute(() -> handle(s));
                } catch (Exception e) { App.event("bridge accept: " + e); }
            }
        }, "bridge").start();
    }

    private static void handle(Socket s) {
        try {
            s.setSoTimeout(60000);
            InputStream in = s.getInputStream();
            OutputStream out = s.getOutputStream();
            String line = readLine(in);
            if (line == null || line.isEmpty()) { s.close(); return; }
            String[] parts = line.split(" ");
            if (parts.length < 2) { s.close(); return; }
            String method = parts[0], path = parts[1];
            Map<String, String> headers = new HashMap<>();
            String h;
            while ((h = readLine(in)) != null && !h.isEmpty()) {
                int c = h.indexOf(':');
                if (c > 0) headers.put(h.substring(0, c).trim().toLowerCase(), h.substring(c + 1).trim());
            }
            byte[] body = new byte[0];
            int len = 0;
            try { len = Integer.parseInt(headers.getOrDefault("content-length", "0")); } catch (Exception ignored) { }
            if (len > 0 && len < 10_000_000) {
                body = new byte[len];
                int off = 0, r;
                while (off < len && (r = in.read(body, off, len - off)) > 0) off += r;
            }
            Map<String, String> query = new HashMap<>();
            String route = path;
            int q = path.indexOf('?');
            if (q >= 0) {
                route = path.substring(0, q);
                for (String kv : path.substring(q + 1).split("&")) {
                    int eq = kv.indexOf('=');
                    if (eq > 0) query.put(URLDecoder.decode(kv.substring(0, eq), "UTF-8"), URLDecoder.decode(kv.substring(eq + 1), "UTF-8"));
                }
            }
            // ---- server-sent events: /stream pushes page events without polling ----
            if (path.startsWith("/stream")) {
                Map<String, String> q0 = new HashMap<>();
                int qi = path.indexOf('?');
                String route0 = path;
                if (qi >= 0) {
                    route0 = path.substring(0, qi);
                    for (String kv : path.substring(qi + 1).split("&")) {
                        int eq = kv.indexOf('=');
                        if (eq > 0) q0.put(URLDecoder.decode(kv.substring(0, eq), "UTF-8"), URLDecoder.decode(kv.substring(eq + 1), "UTF-8"));
                    }
                }
                String tok0 = headers.getOrDefault("x-tv-token", q0.getOrDefault("t", ""));
                if (!App.authorized(tok0)) {
                    byte[] e = ("{\"ok\":false,\"error\":\"unauthorized\"}").getBytes("UTF-8");
                    out.write(("HTTP/1.1 401 Unauthorized\r\nContent-Type: application/json\r\nContent-Length: " + e.length + "\r\nConnection: close\r\n\r\n").getBytes("UTF-8"));
                    out.write(e); out.flush(); s.close(); return;
                }
                streamEvents(out, s, q0);
                return;
            }
            // ---- loopback guards (DNS rebinding / cross-site local port attack) ----
            String guard = guard(headers);
            String origin = headers.getOrDefault("origin", "");
            if (guard != null) {
                CORS_ORIGIN.set("*");
                json(out, 403, err("blocked: " + guard + " — the bridge only answers loopback hosts and localhost origins"));
            } else if (method.equals("OPTIONS")) {
                CORS_ORIGIN.set(origin.isEmpty() ? "*" : origin);
                respond(out, 204, "text/plain", new byte[0]);
            } else if (!App.bridgeEnabled) {
                CORS_ORIGIN.set(origin.isEmpty() ? "*" : origin);
                json(out, 503, err("bridge disabled — enable it from the app menu or the notification button"));
            } else {
                CORS_ORIGIN.set(origin.isEmpty() ? "*" : origin);
                boolean open = route.equals("/ping") || route.equals("/pair");
                String tok = headers.getOrDefault("x-tv-token", query.getOrDefault("t", ""));
                // MCP speaks JSON-RPC: the body is a request object (or a batch array).
                if (route.equals("/mcp")) {
                    CORS_ORIGIN.set(origin.isEmpty() ? "*" : origin);
                    if (!App.authorized(tok)) {
                        json(out, 401, err("unauthorized — MCP needs the same X-TV-Token as the REST bridge"));
                    } else {
                        try {
                            JSONObject bodyObj = new JSONObject(body.length > 0 ? new String(body, "UTF-8") : "{}");
                            JSONArray batch = bodyObj.optJSONArray("__batch");
                            if (batch != null) {
                                JSONArray outArr = new JSONArray();
                                for (int i = 0; i < batch.length(); i++) {
                                    JSONObject one = batch.optJSONObject(i);
                                    if (one == null) continue;
                                    JSONObject resp = McpBridge.handle(one);
                                    if (resp != null) outArr.put(resp);
                                }
                                respond(out, 200, "application/json; charset=utf-8", outArr.toString().getBytes("UTF-8"));
                            } else {
                                JSONObject resp = McpBridge.handle(bodyObj);
                                if (resp == null) respond(out, 202, "application/json", new byte[0]);
                                else json(out, 200, resp);
                            }
                        } catch (Exception e) { json(out, 400, err("bad JSON-RPC: " + e)); }
                    }
                    out.flush();
                    s.close();
                    return;
                }
                // Privileged routes (arbitrary JS) need a SECOND token, so leaking the
                // main token alone is not enough to execute code in a page.
                boolean privileged = route.equals("/eval") || route.equals("/batch");
                String etok = headers.getOrDefault("x-tv-eval-token", query.getOrDefault("e", ""));
                if (!open && !App.authorized(tok)) {
                    json(out, 401, err("unauthorized — in the app open menu → «اجازهٔ اتصال ایجنت», then GET /pair within 60s and send the token as X-TV-Token"));
                } else if (privileged && !App.authorizedEval(etok)) {
                    json(out, 403, err("eval token required — /eval and /batch need the second token from GET /pair, sent as X-TV-Eval-Token"));
                } else if (route.equals("/pair") && rateLimited()) {
                    json(out, 429, err("too many /pair attempts — wait a minute"));
                } else {
                    try {
                        JSONObject res = exec(route, query, new JSONObject(body.length > 0 ? new String(body, "UTF-8") : "{}"));
                        if (route.equals("/screenshot") && !query.containsKey("json") && res.optBoolean("ok")) {
                            respond(out, 200, "image/jpeg", Base64.decode(res.getString("jpeg"), Base64.NO_WRAP));
                        } else if (route.equals("/favicon") && !query.containsKey("json") && res.optBoolean("ok")) {
                            respond(out, 200, "image/png", Base64.decode(res.getString("png"), Base64.NO_WRAP));
                        } else json(out, 200, res);
                    } catch (Exception e) { json(out, 500, err(String.valueOf(e))); }
                }
            }
            out.flush();
            s.close();
        } catch (Exception ignored) { try { s.close(); } catch (Exception ignored2) { } }
    }

    /**
     * Server-Sent Events stream of the page event log.
     * The agent can hold this open instead of polling /events every second:
     * one connection, events arrive as they happen.
     */
    private static void streamEvents(OutputStream out, Socket s, Map<String, String> q) {
        try {
            long maxMs = Math.max(1000, Math.min(600000, parseInt(q.get("timeout"), 120000)));
            int since = parseInt(q.get("since"), 0);
            String head = "HTTP/1.1 200 OK\r\n"
                + "Content-Type: text/event-stream; charset=utf-8\r\n"
                + "Cache-Control: no-store\r\n"
                + "Connection: close\r\n"
                + "X-Accel-Buffering: no\r\n\r\n";
            out.write(head.getBytes("UTF-8"));
            out.flush();
            long t0 = System.currentTimeMillis();
            int lastCount = 0;
            while (System.currentTimeMillis() - t0 < maxMs) {
                JSONArray arr = new JSONArray();
                synchronized (App.events) {
                    // ArrayDeque has no random access -> copy the tail first.
                    java.util.List<String> evs = new java.util.ArrayList<>(App.events);
                    int total = evs.size();
                    int from = Math.max(0, total - 60);
                    for (int i = from; i < total; i++) arr.put(evs.get(i));
                }
                if (arr.length() > since) {
                    for (int i = since; i < arr.length(); i++) {
                        String data = String.valueOf(arr.get(i));
                        out.write(("data: " + data.replace("\n", " ") + "\n\n").getBytes("UTF-8"));
                    }
                    out.flush();
                    since = arr.length();
                    lastCount = arr.length();
                } else if (lastCount != arr.length()) {
                    since = arr.length();
                }
                try { Thread.sleep(400); } catch (InterruptedException e) { break; }
                try { s.setSoTimeout(1000); if (s.getInputStream().available() > 0) break; }
                catch (Exception ignored) { }
            }
            out.write(("event: end\ndata: {\"ok\":true,\"sent\":" + lastCount + "}\n\n").getBytes("UTF-8"));
            out.flush();
        } catch (Exception ignored) { }
        finally { try { s.close(); } catch (Exception ignored) { } }
    }

    /** Simple sliding window: max 10 /pair attempts per minute. */
    private static final java.util.ArrayDeque<Long> pairAttempts = new java.util.ArrayDeque<>();
    private static boolean rateLimited() {
        long now = System.currentTimeMillis();
        synchronized (pairAttempts) {
            while (!pairAttempts.isEmpty() && now - pairAttempts.peekFirst() > 60_000) pairAttempts.removeFirst();
            pairAttempts.addLast(now);
            return pairAttempts.size() > 10;
        }
    }

    private static String readLine(InputStream in) throws Exception {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        int c;
        while ((c = in.read()) != -1) {
            if (c == '\n') break;
            if (c != '\r') b.write(c);
        }
        if (c == -1 && b.size() == 0) return null;
        return b.toString("UTF-8");
    }

    /** Per-connection CORS echo. Never '*' — a wildcard lets any page reach a loopback port. */
    private static final ThreadLocal<String> CORS_ORIGIN = new ThreadLocal<>();

    private static final java.util.regex.Pattern LOOPBACK_ORIGIN =
            java.util.regex.Pattern.compile("^http://(127\\.0\\.0\\.1|localhost|\\[::1\\])(:\\d+)?$");

    /**
     * Rejects anything that is not a genuine loopback call. A page on evil.com that
     * rebinds its DNS to 127.0.0.1 hits a non-localhost Host header, and any cross-site
     * fetch carries a foreign Origin — both are refused here, before auth is even looked at.
     */
    private static String guard(Map<String, String> headers) {
        String host = headers.getOrDefault("host", "");
        if (!host.isEmpty()) {
            String h = host;
            int c = host.lastIndexOf(':');
            if (c > 0 && host.indexOf(']') < 0) h = host.substring(0, c);
            if (!(h.equals("127.0.0.1") || h.equals("localhost") || h.equals("[::1]"))) return "bad host header";
        }
        String origin = headers.getOrDefault("origin", "");
        if (!origin.isEmpty() && !LOOPBACK_ORIGIN.matcher(origin).matches()) return "bad origin header";
        String ref = headers.getOrDefault("referer", "");
        if (!ref.isEmpty() && !(ref.startsWith("http://127.0.0.1") || ref.startsWith("http://localhost") || ref.startsWith("http://[::1]")))
            return "bad referer header";
        return null;
    }

    private static void respond(OutputStream out, int code, String type, byte[] data) throws Exception {
        String status = code == 200 ? "OK" : code == 204 ? "No Content" : code == 401 ? "Unauthorized"
                : code == 403 ? "Forbidden" : code == 404 ? "Not Found" : code == 503 ? "Unavailable" : "Error";
        String co = CORS_ORIGIN.get();
        if (co == null) co = "*";
        String head = "HTTP/1.1 " + code + " " + status + "\r\nContent-Type: " + type
                + "\r\nContent-Length: " + data.length
                + "\r\nAccess-Control-Allow-Origin: " + co
                + "\r\nAccess-Control-Allow-Headers: X-TV-Token, Content-Type"
                + "\r\nAccess-Control-Allow-Methods: GET,POST,OPTIONS"
                + "\r\nAccess-Control-Max-Age: 600"
                + "\r\nX-Content-Type-Options: nosniff"
                + "\r\nCache-Control: no-store"
                + "\r\nConnection: close\r\n\r\n";
        out.write(head.getBytes("UTF-8"));
        out.write(data);
        CORS_ORIGIN.remove();
    }

    private static void json(OutputStream out, int code, JSONObject o) throws Exception {
        respond(out, code, "application/json; charset=utf-8", o.toString().getBytes("UTF-8"));
    }

    private static JSONObject err(String e) {
        try { return new JSONObject().put("ok", false).put("error", e); }
        catch (Exception x) { return new JSONObject(); }
    }

    private static JSONObject ok() {
        try { return new JSONObject().put("ok", true); } catch (Exception x) { return new JSONObject(); }
    }

    private static int parseInt(String s, int dflt) {
        try { return s == null ? dflt : Integer.parseInt(s.trim()); } catch (Exception e) { return dflt; }
    }

    private static String lc(String s) { return s == null ? "" : s.toLowerCase(java.util.Locale.US); }

    /**
     * Runs a bridge route programmatically (used by the MCP layer). Auth is NOT
     * re-checked here: the caller already passed the token checks in handle().
     */
    public static JSONObject callRoute(String route, JSONObject body) {
        try {
            Map<String, String> q = new HashMap<>();
            return exec(route, q, body == null ? new JSONObject() : body);
        } catch (Exception e) {
            return err(String.valueOf(e));
        }
    }

    private static JSONObject exec(String r, Map<String, String> q, JSONObject b) throws Exception {
        if (("readonly".equals(App.agentScope) || "standard".equals(App.agentScope))
                && ("/eval".equals(r) || "/batch".equals(r))) {
            return err("scope_restricted — current agentScope is '" + App.agentScope + "' (switch to Full in app menu)");
        }
        if ("readonly".equals(App.agentScope)) {
            boolean mutatingRoute = "/goto".equals(r) || "/back".equals(r) || "/forward".equals(r) || "/reload".equals(r)
                    || "/tap".equals(r) || "/longpress".equals(r) || "/swipe".equals(r) || "/pinch".equals(r)
                    || "/type".equals(r) || "/key".equals(r) || "/setcookie".equals(r) || "/clear".equals(r)
                    || "/dialog".equals(r) || "/httpauth".equals(r) || "/inject".equals(r) || "/backup".equals(r)
                    || "/readmode".equals(r) || "/translate".equals(r) || "/translate/page".equals(r) || "/webapp".equals(r)
                    || "/a11y".equals(r) || "/a11y/action".equals(r);
            boolean mutatingBody = ("/tabs".equals(r) && b.has("action"))
                    || ("/history".equals(r) && b.optBoolean("clear"))
                    || ("/bookmarks".equals(r) && b.has("url"))
                    || ("/config".equals(r) && b.length() > 0)
                    || ("/soul".equals(r) && b.length() > 0)
                    || ("/stealth".equals(r) && b.length() > 0)
                    || ("/transfer".equals(r) && (b.has("action") || b.has("url") || b.has("config")))
                    || ("/upload".equals(r) && (b.has("name") || b.has("targetUrl") || "clear".equals(b.optString("action"))))
                    || ("/popup".equals(r) && b.has("op"))
                    || ("/macro".equals(r) && ("upsert".equals(b.optString("action")) || "add".equals(b.optString("action")) || "delete".equals(b.optString("action")) || "run".equals(b.optString("action"))))
                    || ("/session".equals(r) && ("save".equals(b.optString("action")) || "restore".equals(b.optString("action")) || "delete".equals(b.optString("action"))))
                    || ("/tg".equals(r) && ("setConfig".equals(b.optString("op")) || "config".equals(b.optString("op")) || "send".equals(b.optString("op")) || "addChat".equals(b.optString("op"))))
                    || ("/insta".equals(r) && (b.has("tab") || b.has("cleanFeed") || b.has("noAutoplay") || b.has("dataSaver") || b.has("mediaQuality") || b.has("videoQuality") || b.has("photoQuality") || b.has("videoPreload")))
                    || ("/aihub".equals(r) && b.has("action"))
                    || ("/sniffer".equals(r) && b.has("action") && !"rescan".equals(b.optString("action")))
                    || ("/scripts".equals(r) && b.has("action") && !"list".equals(b.optString("action")))
                    || ("/tts".equals(r) && (b.has("action") || b.has("text")))
                    || ("/perf".equals(r) && b.optBoolean("shred", false))
                    || ("/notes".equals(r) && ("upsert".equals(b.optString("action")) || "add".equals(b.optString("action")) || "delete".equals(b.optString("action")) || b.has("body")))
                    || ("/files".equals(r) && ("write".equals(b.optString("action")) || "delete".equals(b.optString("action"))))
                    || ("/readlater".equals(r) && b.has("action") && !"list".equals(b.optString("action")))
                    || ("/rss".equals(r) && ("add".equals(b.optString("action")) || "delete".equals(b.optString("action"))))
                    || ("/monitor".equals(r) && ("add".equals(b.optString("action")) || "delete".equals(b.optString("action"))))
                    || ("/clipboard".equals(r) && b.has("text"))
                    || ("/notify".equals(r) && b.has("message"))
                    || ("/network".equals(r) && (b.has("dohProvider") || b.has("addHeader") || b.has("removeHeader")))
                    || ("/downloads".equals(r) && b.has("action"));
            if (mutatingRoute || mutatingBody) {
                return err("readonly_scope — switch agentScope to Standard or Full in app menu");
            }
        }
        switch (r) {
            case "/": case "/help": return help();
            case "/ping": return ok().put("port", App.port).put("fixed_port", App.FIXED_PORT).put("mode", App.mode)
                    .put("a11y", AgentA11y.ready()).put("need_token", true)
                    .put("paired", App.bridgePaired).put("lowRam", App.lowRamDevice)
                    .put("scope", App.agentScope).put("version", App.VERSION)
                    .put("pairing_window_open", App.pairingOpen() || App.bridgePaired)
                    .put("hint", "GET /pair once while unlocked to save permanent tokens; afterwards fixed port " + App.port + " works automatically even when UI is closed.");
            case "/pair": {
                if (!App.bridgePaired && !App.pairingOpen()) {
                    return err("pairing_closed — open menu -> «اجازهٔ اتصال ایجنت» once to pair permanently");
                }
                App.markPairedPermanent();
                App.pairUntil = 0;
                JSONObject mcpServer = new JSONObject()
                        .put("type", "http")
                        .put("url", "http://127.0.0.1:" + App.port + "/mcp")
                        .put("headers", new JSONObject()
                                .put("X-TV-Token", App.bridgeToken)
                                .put("X-TV-Eval-Token", App.evalToken));
                JSONObject mcpCfg = new JSONObject()
                        .put("mcpServers", new JSONObject().put("tv-agent", mcpServer));
                return ok().put("token", App.bridgeToken).put("port", App.port)
                        .put("paired", true).put("scope", App.agentScope)
                        .put("header", "X-TV-Token: " + App.bridgeToken)
                        .put("eval_token", App.evalToken).put("eval_header", "X-TV-Eval-Token: " + App.evalToken)
                        .put("mcp_config", mcpCfg)
                        .put("note", "Persistent pairing active: tokens & fixed port " + App.port + " remain valid across restarts");
            }
            case "/console": {
                if (b.optBoolean("clear") || q.containsKey("clear")) synchronized (App.consoleLog) { App.consoleLog.clear(); }
                int lim = Math.max(1, Math.min(500, b.optInt("limit", parseInt(q.get("limit"), 100))));
                String filt = lc(b.optString("filter", q.getOrDefault("filter", "")));
                JSONArray a = new JSONArray();
                synchronized (App.consoleLog) {
                    for (String[] e : App.consoleLog) {
                        if (!filt.isEmpty() && !lc(e[1] + " " + e[2]).contains(filt)) continue;
                        try {
                            a.put(new JSONObject().put("t", e[0]).put("level", e[1]).put("msg", e[2]));
                            if (a.length() >= lim) break;
                        } catch (Exception ignored) { }
                    }
                }
                return ok().put("entries", a).put("count", a.length());
            }
            case "/events": {
                JSONArray a = new JSONArray();
                synchronized (App.events) { for (String e : App.events) a.put(e); }
                return ok().put("events", a);
            }
            case "/netlog": {
                if (b.optBoolean("clear") || q.containsKey("clear")) {
                    synchronized (App.netlog) { App.netlog.clear(); }
                    App.reqs.clear();
                }
                String filt = lc(b.optString("filter", q.getOrDefault("filter", "")));
                boolean onlyFail = b.optBoolean("only_failures", false);
                JSONArray a = new JSONArray();
                synchronized (App.netlog) { for (String e : App.netlog) if (filt.isEmpty() || lc(e).contains(filt)) a.put(e); }
                JSONArray rq = new JSONArray();
                if (!onlyFail) {
                    for (String e : App.reqs) if (filt.isEmpty() || lc(e).contains(filt)) rq.put(e);
                }
                return ok().put("netlog", a).put("failures", a.length()).put("reqs", rq).put("requests", rq.length())
                        .put("hint", "reqs = every intercepted request; netlog = failures only (status 0 = DNS/TLS/CORS/filtered)");
            }
            case "/diag": {
                String url = b.optString("url", q.getOrDefault("url", "https://api.trendox.io/api/v1/user/splash"));
                JSONObject o = ok().put("url", url);
                try {
                    java.net.URL u = new java.net.URL(url);
                    long t1 = System.currentTimeMillis();
                    java.net.InetAddress[] addrs = java.net.InetAddress.getAllByName(u.getHost());
                    JSONArray ips = new JSONArray();
                    for (java.net.InetAddress ad : addrs) ips.put(ad.getHostAddress());
                    o.put("dnsMs", System.currentTimeMillis() - t1).put("ips", ips);
                    long t2 = System.currentTimeMillis();
                    java.net.HttpURLConnection c = (java.net.HttpURLConnection) u.openConnection();
                    c.setConnectTimeout(10000);
                    c.setReadTimeout(15000);
                    c.setInstanceFollowRedirects(false);
                    c.setRequestMethod(b.optString("method", "GET"));
                    c.setRequestProperty("User-Agent", "TVAgent-diag");
                    c.setRequestProperty("Origin", "https://web.trendo.com");
                    int code = c.getResponseCode();
                    o.put("httpCode", code).put("connectTlsHttpMs", System.currentTimeMillis() - t2)
                        .put("server", c.getHeaderField("Server"))
                        .put("acao", c.getHeaderField("Access-Control-Allow-Origin"));
                    c.disconnect();
                } catch (Exception e) {
                    o.put("ok", false).put("error", String.valueOf(e));
                    if (e.getCause() != null) o.put("cause", String.valueOf(e.getCause()));
                    o.put("hint", "UnknownHostException=DNS, SSLException=certificate, ConnectException/SocketTimeout=blocked or filtered route (VPN per-app?)");
                }
                return o;
            }
            case "/tabs": {
                MainActivity a = App.activity;
                if (b.has("action") && a != null) {
                    String act = b.optString("action", "");
                    final CountDownLatch l = new CountDownLatch(1);
                    final int id = b.optInt("id", App.activeTab);
                    final String url = b.optString("url", "");
                    final boolean inc = b.optBoolean("incognito", false);
                    App.main.post(() -> {
                        if (act.equals("new")) a.newTab(url, inc);
                        else if (act.equals("activate") && id >= 0) a.activateTab(id);
                        else if (act.equals("select") && id >= 0) a.activateTab(id);
                        else if (act.equals("close") && id >= 0) a.closeTab(id);
                        else if (act.equals("pin") && id >= 0) a.togglePinTabById(id, true);
                        else if (act.equals("unpin") && id >= 0) a.togglePinTabById(id, false);
                        else if (act.equals("duplicate") && id >= 0) a.duplicateTabById(id);
                        else if (act.equals("reopen")) a.reopenLastClosedTab();
                        else if (act.equals("closeUnpinned")) a.closeAllUnpinnedTabs();
                        l.countDown();
                    });
                    l.await(8, TimeUnit.SECONDS);
                }
                JSONArray arr = new JSONArray();
                synchronized (App.tabs) {
                    for (Tab t : App.tabs)
                        arr.put(new JSONObject().put("id", t.id).put("url", t.url).put("title", t.title)
                            .put("active", t.id == App.activeTab).put("incognito", t.incognito)
                            .put("desktop", t.desktop).put("pinned", t.pinned).put("darkPage", t.dark)
                            .put("aiService", t.aiServiceName == null ? "" : t.aiServiceName)
                            .put("live", t.wv != null));
                }
                return ok().put("mode", App.mode).put("activeTabId", App.activeTab)
                        .put("closedCount", App.closedTabs.size()).put("tabs", arr);
            }
            case "/history": {
                if (b.optBoolean("clear")) { synchronized (App.history) { App.history.clear(); } Store.saveHistory(); }
                JSONArray arr = new JSONArray();
                synchronized (App.history) {
                    java.util.Iterator<String[]> it = App.history.descendingIterator();
                    int n = 0;
                    while (it.hasNext() && n++ < 100) {
                        String[] h = it.next();
                        arr.put(new JSONObject().put("url", h[0]).put("title", h[1]).put("time", h[2]));
                    }
                }
                return ok().put("history", arr);
            }
            case "/bookmarks": {
                if (b.has("url")) {
                    String url = b.getString("url");
                    synchronized (App.bookmarks) {
                        boolean found = false;
                        for (java.util.Iterator<String[]> it = App.bookmarks.iterator(); it.hasNext(); ) {
                            if (it.next()[0].equals(url)) { if (b.optBoolean("delete")) it.remove(); found = true; break; }
                        }
                        if (!found && !b.optBoolean("delete")) App.bookmarks.add(new String[]{ url, b.optString("title", url) });
                    }
                    Store.saveBookmarks();
                }
                JSONArray arr = new JSONArray();
                synchronized (App.bookmarks) { for (String[] bm : App.bookmarks) arr.put(new JSONObject().put("url", bm[0]).put("title", bm[1])); }
                return ok().put("bookmarks", arr);
            }
            case "/pagefind": {
                WebView w = currentWeb();
                if (w == null) return err("no webview");
                final CountDownLatch l = new CountDownLatch(1);
                String text = b.optString("text", "");
                boolean clear = b.optBoolean("clear", false);
                int dir = b.optInt("next", 0); // 1 next, -1 prev, 0 start search
                App.main.post(() -> {
                    if (clear) { w.clearMatches(); w.setFindListener(null); }
                    else if (dir != 0) w.findNext(dir > 0);
                    else w.findAllAsync(text);
                    l.countDown();
                });
                l.await(5, TimeUnit.SECONDS);
                return ok();
            }
            case "/probe": {
                long wait = Math.min(15000, b.optLong("wait", 4000));
                long t0 = System.currentTimeMillis();
                Thread.sleep(wait);
                return ok().put("hint", "finger-tap the screen while /probe waits; duringWait:true proves the touch probe chain works")
                    .put("lastTouch", new JSONObject()
                        .put("x", App.lastTouchX).put("y", App.lastTouchY)
                        .put("ageMs", App.lastTouchTime == 0 ? -1 : System.currentTimeMillis() - App.lastTouchTime)
                        .put("duringWait", App.lastTouchTime >= t0));
            }
            case "/batch": {
                JSONArray steps = b.getJSONArray("steps");
                JSONArray results = new JSONArray();
                int n = Math.min(50, steps.length());
                for (int i = 0; i < n; i++) {
                    JSONObject st = steps.getJSONObject(i);
                    String op = st.getString("op");
                    if (op.equals("sleep")) {
                        long ms = Math.min(15000, st.optLong("ms", 300));
                        Thread.sleep(ms);
                        results.put(ok().put("slept", ms));
                    } else if (op.equals("batch")) {
                        results.put(err("nested batch not allowed"));
                    } else {
                        if (op.equals("eval")) {
                            String bad = unsafeJs(st.optString("js", ""));
                            if (bad != null) { results.put(err("eval rejected in batch: " + bad)); continue; }
                        }
                        try { results.put(exec("/" + op, new HashMap<>(), st)); }
                        catch (Exception e) { results.put(err(String.valueOf(e))); }
                    }
                }
                return ok().put("results", results);
            }
            case "/config": {
                MainActivity a = App.activity;
                if (b.has("blockTrackers")) { App.blockTrackers = b.getBoolean("blockTrackers"); App.prefs.edit().putBoolean("trackers", App.blockTrackers).apply(); }
                if (b.has("blockImages")) { App.blockImages = b.getBoolean("blockImages"); App.prefs.edit().putBoolean("images", App.blockImages).apply(); }
                if (b.has("desktopWidth")) { App.desktopWidth = Math.max(800, Math.min(2560, b.getInt("desktopWidth"))); App.prefs.edit().putInt("dwidth", App.desktopWidth).apply(); }
                Pane cp = App.pane(b.optString("pane", "top"));
                if (b.has("desktop")) {
                    boolean dv = b.getBoolean("desktop");
                    if (b.has("pane") && "split".equals(App.mode)) {
                        cp.desktop = dv;
                        App.main.post(() -> { if (App.activity != null) App.activity.applyDesktop(cp); });
                    } else if ("split".equals(App.mode)) {
                        App.top.desktop = dv; App.bottom.desktop = dv;
                        App.main.post(() -> { if (App.activity != null) { App.activity.applyDesktop(App.top); App.activity.applyDesktop(App.bottom); } });
                    } else {
                        Tab at = App.activeTab();
                        if (at != null) { at.desktop = dv; App.main.post(() -> { if (App.activity != null) App.activity.applyTabDesktop(at); }); }
                    }
                } else if (b.has("desktopWidth") && cp.desktop) {
                    App.main.post(() -> { if (cp.wv != null) cp.wv.evaluateJavascript("TW.setViewport(" + App.desktopWidth + ")", null); });
                }
                if (b.has("split") && a != null) { final float ratio = (float) b.getDouble("split"); App.main.post(() -> a.setSplitRatio(ratio)); }
                if (b.has("layout") && a != null) { final boolean single = "single".equals(b.getString("layout")); App.main.post(() -> a.setSingle(single)); }
                if (b.optBoolean("swap") && a != null) App.main.post(a::swapPanes);
                if (b.has("sleepBottom") && a != null) { final boolean sl = b.getBoolean("sleepBottom"); App.main.post(() -> a.sleepBottom(sl)); }
                if (b.has("focus")) { App.focus = "bottom".equals(b.getString("focus")) ? "bottom" : "top"; App.main.post(() -> { if (App.activity != null) App.activity.updateBar(); }); }
                if (b.has("mode") && a != null) { final String m = b.getString("mode"); App.main.post(() -> a.setMode(m)); }
                if (b.has("language")) { L10n.lang = "en".equals(b.getString("language")) ? "en" : "fa"; Store.saveSettings(); App.main.post(() -> { if (App.activity != null) App.activity.updateBar(); }); }
                if (b.has("engine")) { App.engine = b.getString("engine"); Store.saveSettings(); }
                if (b.has("homepage")) { App.homepage = b.getString("homepage"); Store.saveSettings(); }
                if (b.has("textZoom")) { App.textZoom = Math.max(50, Math.min(200, b.getInt("textZoom"))); Store.saveSettings(); App.main.post(() -> { if (App.activity != null) App.activity.applyTextZoom(); }); }
                if (b.has("ua")) {
                    final String u = b.getString("ua");
                    App.main.post(() -> {
                        Pane cp2 = App.pane(b.optString("pane", "top"));
                        if (cp2.wv != null) cp2.wv.getSettings().setUserAgentString(u);
                    });
                }
                if (b.has("netlog")) {
                    App.netlogOn = b.getBoolean("netlog");
                    if (App.netlogOn) synchronized (App.reqs) { App.reqs.clear(); }
                }
                if (b.has("bridge")) {
                    App.bridgeEnabled = b.getBoolean("bridge");
                    App.prefs.edit().putBoolean("bridgeOn", App.bridgeEnabled).apply();
                    BridgeService.refresh(App.ctx);
                    App.main.post(() -> { if (App.activity != null) App.activity.updateBar(); });
                }
                // Remote debugging is OFF by default; turning it on only affects WebViews created afterwards.
                if (b.has("webDebug")) {
                    App.webDebug = b.getBoolean("webDebug");
                    App.prefs.edit().putBoolean("webDebug", App.webDebug).apply();
                    App.event("webDebug=" + App.webDebug + " (applies to new WebViews)");
                }
                // Sticky-notification toggle. Deliberately NOT openable from HTTP:
                // a page must not be able to make the app spawn a foreground service.
                if (b.has("bgBridge")) {
                    return err("bgBridge is UI-only — toggle it from the app menu (the bell row)");
                }
                if (b.has("themeMode")) {
                    String tm = b.optString("themeMode", "dark");
                    if ("auto".equals(tm) || "dark".equals(tm) || "light".equals(tm)) {
                        App.themeMode = tm;
                        Store.saveSettings();
                        if (a != null) App.main.post(a::applyThemeLive);
                    }
                }
                if (b.has("maxKeepAlive")) {
                    App.maxKeepAlive = Math.max(2, Math.min(12, b.optInt("maxKeepAlive", 5)));
                    Store.saveSettings();
                }
                if (b.has("cleanUrls")) { App.cleanUrls = b.optBoolean("cleanUrls", true); Store.saveSettings(); }
                if (b.has("thirdPartyCookies")) { App.thirdPartyCookies = b.optBoolean("thirdPartyCookies", true); Store.saveSettings(); }
                if (b.has("turboMode")) {
                    App.turboMode = b.optBoolean("turboMode", true);
                    Store.saveSettings();
                    if (a != null) App.main.post(a::applyTurboLive);
                }
                if (b.has("liteMode")) {
                    App.liteMode = b.optBoolean("liteMode", false);
                    Store.saveSettings();
                    if (a != null) App.main.post(a::applyTurboLive);
                }
                if (b.has("headlessLite")) {
                    App.headlessLite = b.optBoolean("headlessLite", true);
                    Store.saveSettings();
                }
                if (b.has("privacyGuard")) {
                    App.privacyGuard = b.optBoolean("privacyGuard", true);
                    Store.saveSettings();
                    if (a != null) App.main.post(a::injectActivePageNow);
                }
                if (b.has("darkPage")) {
                    final boolean dpv = b.optBoolean("darkPage", false);
                    Tab at = App.activeTab();
                    if (at != null) {
                        at.dark = dpv;
                        Store.saveTabs();
                        App.main.post(() -> {
                            if (at.wv != null) at.wv.evaluateJavascript("TW.setDark(" + dpv + ")", null);
                        });
                    }
                }
                if (b.has("whitelistAdd")) {
                    String h = b.optString("whitelistAdd", "").trim().toLowerCase();
                    if (!h.isEmpty()) { synchronized (App.shieldWhitelist) { App.shieldWhitelist.add(h); } Store.saveSettings(); }
                }
                if (b.has("whitelistRemove")) {
                    String h = b.optString("whitelistRemove", "").trim().toLowerCase();
                    if (!h.isEmpty()) { synchronized (App.shieldWhitelist) { App.shieldWhitelist.remove(h); } Store.saveSettings(); }
                }
                if (b.has("autoFreezeSec")) {
                    App.autoFreezeSec = Math.max(0, Math.min(3600, b.optInt("autoFreezeSec", 180)));
                    Store.saveSettings();
                }
                if (b.has("topUrl")) { String u = b.getString("topUrl"); App.main.post(() -> { Pane tp = App.pane("top"); if (tp.wv != null) tp.wv.loadUrl(u); }); }
                if (b.has("bottomUrl")) { String u = b.getString("bottomUrl"); App.prefs.edit().putString("bottomUrl", u).apply(); App.main.post(() -> { if (App.bottom != null) { App.bottom.sleeping = false; if (App.bottom.wv != null) App.bottom.wv.loadUrl(u); } }); }
                String tk = App.bridgeToken == null ? "" : App.bridgeToken;
                JSONArray wlArr = new JSONArray();
                synchronized (App.shieldWhitelist) { for (String wh : App.shieldWhitelist) wlArr.put(wh); }
                return ok().put("blockTrackers", App.blockTrackers).put("blockImages", App.blockImages)
                    .put("desktopWidth", App.desktopWidth).put("desktopTop", App.top != null && App.top.desktop).put("desktopBottom", App.bottom != null && App.bottom.desktop)
                    .put("split", App.split).put("layout", App.single ? "single" : "split").put("focus", App.focus)
                    .put("mode", App.mode).put("language", L10n.lang).put("engine", App.engine).put("homepage", App.homepage)
                    .put("textZoom", App.textZoom).put("themeMode", App.themeMode).put("maxKeepAlive", App.maxKeepAlive)
                    .put("cleanUrls", App.cleanUrls).put("thirdPartyCookies", App.thirdPartyCookies)
                    .put("turboMode", App.turboMode).put("liteMode", App.liteMode).put("headlessLite", App.headlessLite)
                    .put("lowRamDevice", App.lowRamDevice).put("privacyGuard", App.privacyGuard).put("autoFreezeSec", App.autoFreezeSec)
                    .put("shieldWhitelist", wlArr).put("agentScope", App.agentScope).put("paired", App.bridgePaired)
                    .put("bridge", App.bridgeEnabled).put("webDebug", App.webDebug)
                    .put("pairing_window_open", App.pairingOpen() || App.bridgePaired)
                    .put("pairing_remaining_ms", Math.max(0, App.pairUntil - System.currentTimeMillis()))
                    .put("token_tail", tk.length() > 4 ? tk.substring(tk.length() - 4) : "")
                    .put("bottomSleeping", App.bottom != null && App.bottom.sleeping).put("bottomUrl", App.prefs.getString("bottomUrl", ""));
            }
            case "/soul": {
                boolean changed = false;
                if (b.optBoolean("reset", false)) {
                    SoulEngine.resetDefaults();
                    changed = true;
                } else {
                    if (b.has("toggleToolbar")) { SoulEngine.toggleToolbarButton(b.optString("toggleToolbar", "")); changed = true; }
                    if (b.has("toggleTopBar")) { SoulEngine.toggleTopBarItem(b.optString("toggleTopBar", "")); changed = true; }
                    if (b.has("moveToolbar")) {
                        SoulEngine.moveToolbarButton(b.optString("moveToolbar", ""), b.optInt("delta", -1));
                        changed = true;
                    }
                    if (b.has("moveTopBar")) {
                        SoulEngine.moveTopBarItem(b.optString("moveTopBar", ""), b.optInt("delta", -1));
                        changed = true;
                    }
                    if (b.has("moveAnyToBar")) {
                        SoulEngine.moveAnyItemToBar(b.optString("moveAnyToBar", ""), b.optString("targetBar", "top"));
                        changed = true;
                    }
                    if (b.has("toggleQuickPin")) { SoulEngine.toggleQuickPin(b.optString("toggleQuickPin", "")); changed = true; }
                    if (b.has("toggleMenu")) { SoulEngine.toggleHiddenMenuItem(b.optString("toggleMenu", "")); changed = true; }
                    if (b.has("moveMenu")) {
                        SoulEngine.moveMenuItem(b.optString("moveMenu", ""), b.optInt("delta", -1));
                        changed = true;
                    }
                    if (b.has("addSelector")) { SoulEngine.addBlockedSelector(b.optString("addSelector", "")); changed = true; }
                    if (b.has("removeSelector")) { SoulEngine.removeBlockedSelector(b.optString("removeSelector", "")); changed = true; }

                    JSONObject merged = SoulEngine.toJson();
                    String[] patchKeys = new String[]{
                        "barPosition", "barX", "barY", "menuLayout", "menuColumns", "quickPins",
                        "autoHideBars", "toolbarButtons", "topBarItems", "menuOrder", "hiddenMenuItems",
                        "menuItemSize", "menuItemShape", "menuItemDisplayType", "menuAccentColor", "barAccentColor",
                        "longPressAction", "longPressDragEnabled", "barLongPressAction",
                        "gestureLeft", "gestureRight", "doubleTapBar", "floatingEnabled", "floatingSide",
                        "floatingX", "floatingY", "floatingAction", "speedDialCols", "speedDialBg",
                        "speedDialWallpaper", "showBookmarks", "showRecent", "showFeed", "webFont",
                        "darkContrast", "blockedSelectors"
                    };
                    boolean hasPatch = false;
                    for (String k : patchKeys) {
                        if (b.has(k)) { merged.put(k, b.get(k)); hasPatch = true; }
                    }
                    if (hasPatch) {
                        SoulEngine.fromJson(merged);
                        SoulEngine.save();
                        changed = true;
                    }
                }
                MainActivity a = App.activity;
                if (changed && a != null) {
                    final CountDownLatch l = new CountDownLatch(1);
                    App.main.post(() -> { a.applySoulLive(); l.countDown(); });
                    l.await(5, TimeUnit.SECONDS);
                }
                return ok().put("soul", SoulEngine.toJson());
            }
            case "/aihub": {
                MainActivity a = App.activity;
                String act = b.optString("action", "");
                if ("addCustom".equals(act)) {
                    String name = b.optString("name", "");
                    String url = b.optString("url", "");
                    if (url.trim().isEmpty()) return err("url required");
                    AiHub.Service created = AiHub.addCustom(name, url, b.optString("category", "custom"), b.optInt("color", 0));
                    if (a != null) App.main.post(a::applySoulLive);
                    return ok().put("id", created.id).put("name", created.name).put("url", created.url);
                }
                if ("updateCustom".equals(act)) {
                    boolean upd = AiHub.updateCustom(b.optString("id", ""), b.optString("name", ""), b.optString("url", ""), b.optString("category", ""));
                    if (!upd) return err("custom service not found");
                    if (a != null) App.main.post(a::applySoulLive);
                } else if ("deleteCustom".equals(act)) {
                    AiHub.deleteCustom(b.optString("id", ""));
                    if (a != null) App.main.post(a::applySoulLive);
                } else if ("toggleFav".equals(act)) {
                    AiHub.toggleFavorite(b.optString("name", ""));
                    if (a != null) App.main.post(a::applySoulLive);
                } else if ("toggleEnabled".equals(act)) {
                    AiHub.toggleEnabled(b.optString("name", ""));
                    if (a != null) App.main.post(a::applySoulLive);
                } else if ("move".equals(act)) {
                    AiHub.moveOrder(b.optString("name", ""), b.optInt("delta", -1));
                    if (a != null) App.main.post(a::applySoulLive);
                } else if ("sync".equals(act)) {
                    final CountDownLatch l = new CountDownLatch(1);
                    final JSONObject syncRes = new JSONObject();
                    AiHub.syncFromCloud(App.ctx, (updated, total, error) -> {
                        try {
                            syncRes.put("updated", updated).put("total", total);
                            if (error != null) syncRes.put("syncError", error);
                        } catch (Exception ignored) { }
                        l.countDown();
                    });
                    l.await(15, TimeUnit.SECONDS);
                    if (a != null) App.main.post(a::applySoulLive);
                    return ok().put("sync", syncRes);
                } else if ("open".equals(act)) {
                    String openUrl = b.optString("url", "");
                    String qName = b.optString("name", "");
                    String qId = b.optString("id", "");
                    if (openUrl.isEmpty()) {
                        for (AiHub.Service s : AiHub.allServices()) {
                            if ((!qId.isEmpty() && s.id.equals(qId)) || (!qName.isEmpty() && s.name.equalsIgnoreCase(qName))) {
                                openUrl = s.url;
                                break;
                            }
                        }
                    }
                    if (openUrl.isEmpty()) return err("service or url not found");
                    final String finalOpenUrl = openUrl;
                    final String target = b.optString("target", "tab");
                    if (a != null) {
                        final CountDownLatch l = new CountDownLatch(1);
                        App.main.post(() -> { a.openAiFromBridge(finalOpenUrl, target); l.countDown(); });
                        l.await(6, TimeUnit.SECONDS);
                    }
                    return ok().put("opened", finalOpenUrl).put("target", target);
                }
                String queryStr = b.optString("query", q.getOrDefault("query", ""));
                String filterMode = b.optString("filter", q.getOrDefault("filter", "all"));
                int lim = Math.max(1, Math.min(300, b.optInt("limit", parseInt(q.get("limit"), 60))));
                java.util.List<AiHub.Service> filtered = AiHub.filter(queryStr, filterMode);
                JSONArray list = new JSONArray();
                for (int i = 0; i < filtered.size() && i < lim; i++) {
                    AiHub.Service s = filtered.get(i);
                    list.put(new JSONObject().put("id", s.id).put("name", s.name).put("url", s.url)
                            .put("category", s.category).put("pricing", s.pricing).put("privacy", s.privacy)
                            .put("loginRequired", s.loginRequired).put("custom", s.custom)
                            .put("favorite", AiHub.isFavorite(s.name)).put("enabled", AiHub.isEnabled(s.name)));
                }
                return ok().put("total", filtered.size()).put("customCount", AiHub.customServices.size())
                        .put("favoritesCount", AiHub.favorites.size()).put("services", list);
            }
            case "/inject": {
                boolean changed = false;
                if (b.has("customCss")) { App.customCss = b.optString("customCss", ""); changed = true; }
                if (b.has("customJs")) { App.customJs = b.optString("customJs", ""); changed = true; }
                if (b.has("host") && b.has("siteCss")) {
                    String host = b.optString("host", "").trim();
                    String sc = b.optString("siteCss", "");
                    if (!host.isEmpty()) {
                        synchronized (App.siteCustomCss) {
                            if (sc.trim().isEmpty()) App.siteCustomCss.remove(host);
                            else App.siteCustomCss.put(host, sc);
                        }
                        changed = true;
                    }
                }
                if (changed) {
                    Store.saveSettings();
                    MainActivity a = App.activity;
                    if (a != null) App.main.post(a::injectActivePageNow);
                }
                JSONObject siteCssObj = new JSONObject();
                synchronized (App.siteCustomCss) {
                    for (Map.Entry<String, String> e : App.siteCustomCss.entrySet()) siteCssObj.put(e.getKey(), e.getValue());
                }
                return ok().put("customCss", App.customCss).put("customJs", App.customJs).put("siteCustomCss", siteCssObj);
            }
            case "/backup": {
                if ("import".equals(b.optString("action", "")) || b.has("data")) {
                    Object d = b.opt("data");
                    String raw = d instanceof JSONObject ? d.toString() : String.valueOf(d == null ? "" : d);
                    boolean imported = AiHub.importBackupJson(raw);
                    if (!imported) return err("invalid backup payload");
                    MainActivity a = App.activity;
                    if (a != null) App.main.post(a::applyThemeLive);
                    return ok().put("restored", true);
                }
                return ok().put("backup", new JSONObject(AiHub.exportBackupJson()));
            }
            case "/sniffer": {
                MainActivity a = App.activity;
                String act = b.optString("action", "");
                if ("clear".equals(act)) {
                    synchronized (App.detectedMedia) { App.detectedMedia.clear(); }
                } else if ("rescan".equals(act) && a != null) {
                    final CountDownLatch l = new CountDownLatch(1);
                    App.main.post(() -> { a.rescanMediaSnifferNow(); l.countDown(); });
                    l.await(3, TimeUnit.SECONDS);
                    Thread.sleep(300);
                } else if ("download".equals(act)) {
                    String dlUrl = b.optString("url", "");
                    String dlTitle = b.optString("title", "TV Agent Media");
                    String dlFmt = b.optString("format", "mp4");
                    if (dlUrl.isEmpty() && b.has("index")) {
                        int idx = b.optInt("index", -1);
                        synchronized (App.detectedMedia) {
                            if (idx >= 0 && idx < App.detectedMedia.size()) {
                                String[] row = App.detectedMedia.get(idx);
                                dlTitle = row[0];
                                dlUrl = row[1];
                                dlFmt = row[2];
                            }
                        }
                    }
                    if (dlUrl.isEmpty()) return err("url or valid index required");
                    if (a != null) {
                        if (!a.enqueueMediaDownload(dlUrl, dlTitle, dlFmt)) return err("download enqueue failed");
                    } else if (App.ctx != null) {
                        try {
                            String ext = (dlFmt == null || dlFmt.trim().isEmpty()) ? "mp4" : dlFmt.trim().toLowerCase();
                            if ("hls".equals(ext)) ext = "m3u8";
                            android.app.DownloadManager dm = (android.app.DownloadManager) App.ctx.getSystemService(Context.DOWNLOAD_SERVICE);
                            android.app.DownloadManager.Request req = new android.app.DownloadManager.Request(android.net.Uri.parse(dlUrl));
                            req.setTitle(dlTitle);
                            req.setDestinationInExternalPublicDir(android.os.Environment.DIRECTORY_DOWNLOADS, "tvagent_" + System.currentTimeMillis() + "." + ext);
                            dm.enqueue(req);
                        } catch (Exception e) { return err("download enqueue failed: " + e); }
                    } else {
                        return err("download enqueue failed");
                    }
                    return ok().put("queued", dlUrl).put("title", dlTitle).put("format", dlFmt);
                }
                JSONArray mArr = new JSONArray();
                synchronized (App.detectedMedia) {
                    for (int i = 0; i < App.detectedMedia.size(); i++) {
                        String[] row = App.detectedMedia.get(i);
                        mArr.put(new JSONObject().put("index", i).put("title", row[0])
                                .put("url", row[1]).put("format", row[2]).put("quality", row[3]));
                    }
                }
                return ok().put("count", mArr.length()).put("media", mArr);
            }
            case "/scripts": {
                MainActivity a = App.activity;
                String act = b.optString("action", "list");
                boolean dirty = false;
                if ("add".equals(act)) {
                    String name = b.optString("name", "Script");
                    String match = b.optString("match", "*");
                    String code = b.optString("code", "");
                    if (code.trim().isEmpty()) return err("code required");
                    synchronized (App.userScripts) {
                        App.userScripts.add(0, new App.UserScript("us_" + System.currentTimeMillis(), name, match.isEmpty() ? "*" : match, code, true));
                    }
                    dirty = true;
                } else if ("toggle".equals(act)) {
                    String sid = b.optString("id", "");
                    synchronized (App.userScripts) {
                        for (App.UserScript s : App.userScripts) {
                            if (s.id.equals(sid)) { s.enabled = !s.enabled; dirty = true; break; }
                        }
                    }
                } else if ("delete".equals(act)) {
                    String sid = b.optString("id", "");
                    synchronized (App.userScripts) {
                        for (int i = App.userScripts.size() - 1; i >= 0; i--) {
                            if (App.userScripts.get(i).id.equals(sid)) { App.userScripts.remove(i); dirty = true; }
                        }
                    }
                }
                if (dirty) {
                    Store.saveScripts();
                    if (a != null) App.main.post(a::injectActivePageNow);
                }
                JSONArray sArr = new JSONArray();
                synchronized (App.userScripts) {
                    for (App.UserScript s : App.userScripts) {
                        sArr.put(new JSONObject().put("id", s.id).put("name", s.name)
                                .put("match", s.match).put("enabled", s.enabled).put("codeLength", s.code.length()));
                    }
                }
                return ok().put("count", sArr.length()).put("scripts", sArr);
            }
            case "/tts": {
                MainActivity a = App.activity;
                if (a == null) return err("activity not ready");
                String act = b.optString("action", b.has("text") ? "speak" : "status");
                final CountDownLatch l = new CountDownLatch(1);
                if ("speak".equals(act)) {
                    final String txt = b.optString("text", "");
                    final float rate = (float) b.optDouble("rate", 1.0);
                    if (txt.trim().isEmpty()) return err("text required");
                    App.main.post(() -> { a.ttsSpeakText(txt, rate); l.countDown(); });
                    l.await(4, TimeUnit.SECONDS);
                } else if ("stop".equals(act)) {
                    App.main.post(() -> { a.ttsStopNow(); l.countDown(); });
                    l.await(4, TimeUnit.SECONDS);
                } else if ("readPage".equals(act)) {
                    App.main.post(() -> { a.toggleTtsReadAloud(); l.countDown(); });
                    l.await(4, TimeUnit.SECONDS);
                } else if ("autoScroll".equals(act)) {
                    final int spd = b.optInt("speed", 2);
                    App.main.post(() -> { a.toggleAutoScroll(spd); l.countDown(); });
                    l.await(4, TimeUnit.SECONDS);
                }
                return ok().put("speaking", a.ttsActive).put("autoScroll", a.autoScrollActive);
            }
            case "/perf": {
                MainActivity a = App.activity;
                if (b.optBoolean("shred", false) && a != null) {
                    final CountDownLatch l = new CountDownLatch(1);
                    App.main.post(() -> { a.shredAllBrowsingData(); l.countDown(); });
                    l.await(5, TimeUnit.SECONDS);
                }
                Runtime rt = Runtime.getRuntime();
                long heapUsedMb = (rt.totalMemory() - rt.freeMemory()) / (1024L * 1024L);
                long heapTotalMb = rt.totalMemory() / (1024L * 1024L);
                return ok().put("turboMode", App.turboMode).put("liteMode", App.liteMode)
                        .put("lowRamDevice", App.lowRamDevice).put("headlessLite", App.headlessLite)
                        .put("privacyGuard", App.privacyGuard)
                        .put("lastPageLoadMs", App.lastPageLoadMs).put("blockedTotal", App.blockedTotal)
                        .put("heapUsedMb", heapUsedMb).put("heapTotalMb", heapTotalMb)
                        .put("userScriptsCount", App.userScripts.size())
                        .put("tabsCount", App.tabs.size()).put("maxKeepAlive", App.maxKeepAlive)
                        .put("cachedAssets", true).put("asyncStoreIo", true);
            }
            case "/notes": {
                String act = b.optString("action", "list");
                if ("upsert".equals(act) || "add".equals(act) || b.has("body")) {
                    ProTools.NoteEntry n = ProTools.upsertNote(b.optString("id", ""), b.optString("title", "Note"), b.optString("body", ""), b.optString("tags", ""));
                    return ok().put("id", n.id).put("notes", ProTools.listNotesJson());
                } else if ("delete".equals(act)) {
                    ProTools.deleteNote(b.optString("id", ""));
                }
                JSONArray nl = ProTools.listNotesJson();
                return ok().put("count", nl.length()).put("notes", nl);
            }
            case "/files": {
                String act = b.optString("action", "list");
                String nm = b.optString("name", q.getOrDefault("name", ""));
                if ("read".equals(act)) {
                    String content = ProTools.readWorkspaceFile(App.ctx, nm);
                    if (content == null) return err("file not found");
                    return ok().put("name", nm).put("content", content);
                } else if ("write".equals(act)) {
                    if (!ProTools.writeWorkspaceFile(App.ctx, nm, b.optString("content", ""))) return err("invalid workspace path");
                    return ok().put("written", nm);
                } else if ("delete".equals(act)) {
                    return ok().put("deleted", ProTools.deleteWorkspaceFile(App.ctx, nm));
                }
                JSONArray fl = ProTools.listWorkspaceFiles(App.ctx);
                return ok().put("dir", ProTools.workspaceDir(App.ctx).getAbsolutePath()).put("count", fl.length()).put("files", fl);
            }
            case "/readlater": {
                String act = b.optString("action", "list");
                if ("add".equals(act)) {
                    ProTools.ReadItem it = ProTools.addReadLater(b.optString("url", ""), b.optString("title", ""), b.optString("text", ""));
                    return ok().put("id", it.id).put("items", ProTools.listReadLaterJson(false));
                } else if ("saveCurrent".equals(act)) {
                    Pane curP = App.pane("top");
                    if (curP.wv == null) App.ensureAgentWebView(curP);
                    JSONObject rd = evalBody(curP, "return {url:location.href,title:document.title,text:(window.TW&&TW.readable?TW.readable(20000).text:(document.body?document.body.innerText.slice(0,20000):''))}", 10000);
                    JSONObject v = rd.optJSONObject("v");
                    if (v == null) return err("could not read current page");
                    ProTools.ReadItem it = ProTools.addReadLater(v.optString("url", ""), v.optString("title", ""), v.optString("text", ""));
                    return ok().put("id", it.id).put("title", it.title);
                } else if ("read".equals(act)) {
                    String tid = b.optString("id", "");
                    synchronized (ProTools.readLater) {
                        for (ProTools.ReadItem rItem : ProTools.readLater) {
                            if (rItem.id.equals(tid)) {
                                return ok().put("id", rItem.id).put("url", rItem.url).put("title", rItem.title).put("text", rItem.text);
                            }
                        }
                    }
                    return err("item not found");
                } else if ("delete".equals(act)) {
                    ProTools.deleteReadLater(b.optString("id", ""));
                }
                JSONArray rla = ProTools.listReadLaterJson(b.optBoolean("includeText", false));
                return ok().put("count", rla.length()).put("items", rla);
            }
            case "/rss": {
                String act = b.optString("action", "list");
                if ("add".equals(act)) {
                    ProTools.FeedSub sub = ProTools.addFeedSub(b.optString("url", ""), b.optString("title", ""));
                    if (sub == null) return err("url required");
                } else if ("delete".equals(act)) {
                    ProTools.deleteFeedSub(b.optString("id", ""));
                } else if ("fetch".equals(act)) {
                    ProTools.refreshFeedsSync(Math.max(1, Math.min(25, b.optInt("limit", 12))));
                }
                JSONArray fArr = new JSONArray();
                synchronized (ProTools.feeds) {
                    for (ProTools.FeedSub f : ProTools.feeds) {
                        fArr.put(new JSONObject().put("id", f.id).put("url", f.url).put("title", f.title).put("lastFetched", f.lastFetched));
                    }
                }
                JSONArray artArr = new JSONArray();
                synchronized (ProTools.articlesCache) {
                    for (ProTools.FeedArticle art : ProTools.articlesCache) {
                        artArr.put(new JSONObject().put("feed", art.feedTitle).put("title", art.title)
                                .put("link", art.link).put("summary", art.summary).put("pubDate", art.pubDate));
                    }
                }
                return ok().put("feeds", fArr).put("articles", artArr).put("articlesCount", artArr.length());
            }
            case "/monitor": {
                String act = b.optString("action", "list");
                if ("add".equals(act)) {
                    String u = b.optString("url", "");
                    if (u.trim().isEmpty()) return err("url required");
                    ProTools.MonitorRule rRule = ProTools.addMonitor(b.optString("name", ""), u, b.optString("keyword", ""), b.optInt("intervalMin", 15));
                    return ok().put("id", rRule.id).put("name", rRule.name);
                } else if ("delete".equals(act)) {
                    ProTools.deleteMonitor(b.optString("id", ""));
                } else if ("check".equals(act)) {
                    int changed = ProTools.runMonitorChecks(App.ctx, true);
                    return ok().put("changed", changed);
                }
                JSONArray mRules = new JSONArray();
                synchronized (ProTools.monitors) {
                    for (ProTools.MonitorRule m : ProTools.monitors) {
                        mRules.put(new JSONObject().put("id", m.id).put("name", m.name).put("url", m.url)
                                .put("keyword", m.keyword).put("intervalMin", m.intervalMin)
                                .put("changed", m.changed).put("lastCheck", m.lastCheck).put("lastSnippet", m.lastSnippet));
                    }
                }
                return ok().put("count", mRules.length()).put("monitors", mRules);
            }
            case "/clipboard": {
                if (b.has("text")) {
                    ProTools.setClipboardText(App.ctx, b.optString("text", ""));
                    return ok().put("written", true);
                }
                return ok().put("text", ProTools.getClipboardText(App.ctx));
            }
            case "/notify": {
                if (b.has("message")) {
                    String nid = b.optString("id", "n_" + System.currentTimeMillis());
                    ProTools.postNotification(App.ctx, nid, b.optString("title", "TV Agent"),
                            b.optString("message", ""), b.optBoolean("askDecision", false));
                    return ok().put("id", nid).put("posted", true);
                }
                JSONObject dec = new JSONObject();
                for (Map.Entry<String, String> e : ProTools.notifyDecisions.entrySet()) {
                    dec.put(e.getKey(), e.getValue());
                }
                return ok().put("decisions", dec);
            }
            case "/network": {
                if (b.has("dohProvider")) {
                    String dp = b.optString("dohProvider", "off");
                    if ("off".equals(dp) || "cloudflare".equals(dp) || "google".equals(dp) || "quad9".equals(dp)) {
                        ProTools.dohProvider = dp;
                        ProTools.saveNetworkPrefs();
                    }
                }
                if (b.has("addHeader")) {
                    String hk = b.optString("addHeader", "").trim();
                    String hv = b.optString("value", "");
                    if (!hk.isEmpty()) { ProTools.customHeaders.put(hk, hv); ProTools.saveNetworkPrefs(); }
                }
                if (b.has("removeHeader")) {
                    String hk = b.optString("removeHeader", "").trim();
                    if (!hk.isEmpty()) { ProTools.customHeaders.remove(hk); ProTools.saveNetworkPrefs(); }
                }
                if (b.has("resolveHost")) {
                    JSONArray ips = ProTools.resolveDoh(b.optString("resolveHost", ""));
                    return ok().put("host", b.optString("resolveHost", "")).put("dohProvider", ProTools.dohProvider).put("ips", ips);
                }
                JSONObject hdrs = new JSONObject();
                for (Map.Entry<String, String> e : ProTools.customHeaders.entrySet()) hdrs.put(e.getKey(), e.getValue());
                return ok().put("dohProvider", ProTools.dohProvider).put("customHeaders", hdrs);
            }
            case "/webapp": {
                String wUrl = b.optString("url", "");
                String wTitle = b.optString("title", wUrl);
                if (wUrl.trim().isEmpty()) return err("url required");
                boolean pinned = ProTools.pinWebAppShortcut(App.ctx, wTitle, wUrl);
                return ok().put("pinned", pinned).put("url", wUrl).put("title", wTitle);
            }
            case "/recipes": {
                String act = b.optString("action", "list");
                if ("upsert".equals(act) || "add".equals(act)) {
                    ProTools.SiteRecipe sr = ProTools.upsertRecipe(
                            b.optString("id", ""), b.optString("name", "recipe"),
                            b.optString("url", ""), b.optString("method", "GET"),
                            b.optString("selector", "h1,h2,p"), b.optString("regex", ""),
                            b.optString("format", "json"), b.optInt("ttlSec", 60));
                    return ok().put("id", sr.id).put("name", sr.name).put("recipes", ProTools.listRecipesJson());
                }
                if ("delete".equals(act)) {
                    boolean del = ProTools.deleteRecipe(b.optString("name", b.optString("id", "")));
                    return ok().put("deleted", del).put("recipes", ProTools.listRecipesJson());
                }
                if ("run".equals(act)) {
                    String target = b.optString("name", q.getOrDefault("name", b.optString("id", "")));
                    ProTools.SiteRecipe sr = ProTools.findRecipe(target);
                    if (sr == null) return err("recipe not found: " + target);
                    ProTools.CachedRecipe cached = b.optBoolean("nocache", false) ? null : ProTools.recipeCache.get(sr.name);
                    if (cached != null && cached.expiresAt > System.currentTimeMillis()) {
                        return ok().put("name", sr.name).put("cached", true).put("format", sr.format).put("result", new JSONObject(cached.payload));
                    }
                    Pane p = App.pane(b.optString("pane", "top"));
                    if (p.wv == null) App.ensureAgentWebView(p);
                    if (sr.url != null && !sr.url.isEmpty() && b.optBoolean("navigate", true)) {
                        final String rUrl = sr.url.replace("{{q}}", android.net.Uri.encode(b.optString("q", q.getOrDefault("q", ""))));
                        final CountDownLatch nl = new CountDownLatch(1);
                        App.main.post(() -> { if (p.wv != null) p.wv.loadUrl(rUrl); nl.countDown(); });
                        nl.await(4, TimeUnit.SECONDS);
                        Thread.sleep(Math.min(4000, b.optInt("waitMs", 1500)));
                    }
                    JSONObject ext = evalBody(p, "return window.TW&&TW.extractByRecipe?TW.extractByRecipe(" + JSONObject.quote(sr.selector) + "," + JSONObject.quote(sr.regex) + "," + Math.max(1, Math.min(200, b.optInt("limit", 40))) + "):null", 10000);
                    JSONObject v = ext.optJSONObject("v");
                    if (v == null) return err("extract failed");
                    if (sr.ttlSec > 0) ProTools.recipeCache.put(sr.name, new ProTools.CachedRecipe(v.toString(), System.currentTimeMillis() + sr.ttlSec * 1000L));
                    return ok().put("name", sr.name).put("cached", false).put("format", sr.format).put("result", v);
                }
                return ok().put("count", ProTools.recipes.size()).put("recipes", ProTools.listRecipesJson());
            }
            case "/xhr": {
                if (b.has("enable")) {
                    App.netCapOn = b.optBoolean("enable", false);
                    Store.saveSettings();
                    Pane p = App.pane(b.optString("pane", "top"));
                    if (p != null && p.wv != null) {
                        final WebView pw = p.wv;
                        final boolean on = App.netCapOn;
                        App.main.post(() -> pw.evaluateJavascript("window.__twNetCapOn=" + (on ? "true" : "false") + ";", null));
                    }
                }
                if ("clear".equals(b.optString("action", "")) || "1".equals(q.get("clear"))) {
                    synchronized (App.xhrCaptures) { App.xhrCaptures.clear(); }
                    return ok().put("cleared", true).put("enabled", App.netCapOn);
                }
                JSONArray xa = ProTools.listXhrCapturesJson();
                return ok().put("enabled", App.netCapOn).put("count", xa.length()).put("captures", xa);
            }
            case "/context": {
                Pane p = App.pane(b.optString("pane", q.getOrDefault("pane", "top")));
                if (p.wv == null) App.ensureAgentWebView(p);
                String act = b.optString("action", "inspect");
                if ("pick".equals(act)) {
                    JSONObject pk = evalBody(p, "return window.TW&&TW.pickMode?TW.pickMode(" + b.optBoolean("on", true) + "):null", 6000);
                    return ok().put("pick", pk.opt("v"));
                }
                if ("lastPicked".equals(act)) {
                    return ok().put("element", new JSONObject(App.lastContextJson == null || App.lastContextJson.isEmpty() ? "{}" : App.lastContextJson));
                }
                if ("highlight".equals(act)) {
                    String txt = b.optString("text", App.selectionText);
                    if (txt.isEmpty()) return err("text required");
                    JSONObject hr = evalBody(p, "return window.TW&&TW.highlightText?TW.highlightText(" + JSONObject.quote(txt) + "," + JSONObject.quote(b.optString("color", "")) + "):null", 6000);
                    MainActivity a = App.activity;
                    if (a != null) App.main.post(() -> a.highlightSelectionOnCurrentPage(txt));
                    return ok().put("highlighted", hr.opt("v"));
                }
                if ("hideSelector".equals(act)) {
                    String sel = b.optString("selector", "");
                    if (sel.isEmpty()) return err("selector required");
                    SoulEngine.addBlockedSelector(sel);
                    MainActivity a = App.activity;
                    if (a != null) App.main.post(a::injectActivePageNow);
                    return ok().put("blocked", sel).put("totalBlocked", SoulEngine.blockedSelectors.size());
                }
                String cxJs = b.has("cx") ? String.valueOf(b.optDouble("cx")) : "undefined";
                String cyJs = b.has("cy") ? String.valueOf(b.optDouble("cy")) : "undefined";
                JSONObject res = evalBody(p, "return window.TW&&TW.contextAt?TW.contextAt(" + cxJs + "," + cyJs + "):null", 8000);
                return ok().put("context", res.opt("v"));
            }
            case "/snippets": {
                String act = b.optString("action", "list");
                if ("upsert".equals(act) || "add".equals(act)) {
                    ProTools.PromptSnippet sn = ProTools.upsertSnippet(b.optString("id", ""), b.optString("name", "Prompt"), b.optString("category", "general"), b.optString("template", ""));
                    return ok().put("id", sn.id).put("snippets", ProTools.listSnippetsJson());
                }
                if ("delete".equals(act)) {
                    return ok().put("deleted", ProTools.deleteSnippet(b.optString("id", "")));
                }
                if ("expand".equals(act)) {
                    String tpl = b.optString("template", "");
                    Pane p = App.pane(b.optString("pane", "top"));
                    if (p.wv == null) App.ensureAgentWebView(p);
                    JSONObject ctx = evalBody(p, "return {url:location.href,page:(window.TW&&TW.readable?TW.readable(6000).text:document.body.innerText.slice(0,6000)),tables:(window.TW&&TW.tables?JSON.stringify(TW.tables(-1,20)): '')}", 9000);
                    JSONObject cv = ctx.optJSONObject("v");
                    String expanded = ProTools.expandPromptTemplate(tpl, b.optString("selection", App.selectionText),
                            cv != null ? cv.optString("page", "") : "", cv != null ? cv.optString("url", "") : "",
                            cv != null ? cv.optString("tables", "") : "");
                    return ok().put("prompt", expanded);
                }
                JSONArray sa = ProTools.listSnippetsJson();
                return ok().put("count", sa.length()).put("snippets", sa);
            }
            case "/presets": {
                String act = b.optString("action", "list");
                if ("add".equals(act)) {
                    ProTools.SplitPreset sp = ProTools.addSplitPreset(b.optString("name", "Pair"), b.optString("topUrl", ""), b.optString("bottomUrl", ""), (float) b.optDouble("ratio", 0.5));
                    return ok().put("id", sp.id).put("presets", ProTools.listSplitPresetsJson());
                }
                if ("delete".equals(act)) {
                    return ok().put("deleted", ProTools.deleteSplitPreset(b.optString("id", "")));
                }
                if ("apply".equals(act)) {
                    String pid = b.optString("id", b.optString("name", ""));
                    ProTools.SplitPreset found = null;
                    synchronized (ProTools.splitPresets) {
                        for (ProTools.SplitPreset sp : ProTools.splitPresets) {
                            if (sp.id.equals(pid) || sp.name.equalsIgnoreCase(pid)) { found = sp; break; }
                        }
                    }
                    if (found == null) return err("preset not found");
                    final ProTools.SplitPreset target = found;
                    MainActivity a = App.activity;
                    if (a != null) {
                        App.main.post(() -> {
                            a.setMode("split");
                            a.setSplitRatio(target.ratio);
                            if (App.top != null && App.top.wv != null && !target.topUrl.isEmpty()) App.top.wv.loadUrl(target.topUrl);
                            if (App.bottom != null && App.bottom.wv != null && !target.bottomUrl.isEmpty()) { App.bottom.sleeping = false; App.bottom.wv.loadUrl(target.bottomUrl); }
                        });
                    }
                    return ok().put("applied", target.name);
                }
                JSONArray pa = ProTools.listSplitPresetsJson();
                return ok().put("count", pa.length()).put("presets", pa);
            }
            case "/ai": {
                String act = b.optString("action", b.has("prompt") ? "ask" : "read");
                // Was hard-coded to "bottom", which in split mode is the exchange
                // pane (about:blank) → "ai prompt box not found" for every caller
                // that did not pass a pane. Default: whichever pane has focus.
                String pn = b.optString("pane", q.getOrDefault("pane", ""));
                if (pn.isEmpty()) pn = "browser".equals(App.mode) ? "top" : App.focus;
                Pane p = App.pane(pn);
                if ("broadcast".equals(act)) {
                    String pr = b.optString("prompt", "");
                    if (pr.isEmpty()) return err("prompt required");
                    MainActivity a = App.activity;
                    if (a != null) App.main.post(() -> a.broadcastPromptBothPanes(pr));
                    return ok().put("broadcast", true);
                }
                if ("read".equals(act)) {
                    if (p.wv == null) App.ensureAgentWebView(p);
                    JSONObject rd = evalBody(p, "return window.TW&&TW.unifiedAiRead?TW.unifiedAiRead():null", 8000);
                    return ok().put("reply", rd.opt("v"));
                }
                String pr = b.optString("prompt", "");
                if (pr.isEmpty()) return err("prompt required");
                if (p.wv == null) App.ensureAgentWebView(p);
                JSONObject askRes = evalBody(p, "return window.TW&&TW.unifiedAiAsk?TW.unifiedAiAsk(" + JSONObject.quote(pr) + "," + b.optBoolean("submit", true) + "):null", 9000);
                Object askVal = askRes.opt("v");
                JSONObject out = ok().put("ask", askVal == null ? JSONObject.NULL : askVal).put("pane", p.name);
                if (askVal instanceof JSONObject && !((JSONObject) askVal).optBoolean("ok", true)) return out;
                // /ai used to be fire-and-forget: the caller got {"ok":true} and no
                // text, so a CLI had to guess. Poll for the reply unless the caller
                // explicitly asked not to wait.
                long waitMs = Math.max(0, Math.min(120000, b.optLong("wait", 30000)));
                if (waitMs > 0) {
                    String reply = awaitAiReply(p, pr, waitMs);
                    if (reply != null && !reply.isEmpty()) out.put("reply", reply).put("via", "page-text");
                }
                return out;
            }
            case "/cli": {
                String cli = ProTools.generateCliScript(App.port, App.bridgeToken, App.evalToken);
                return ok().put("port", App.port).put("filename", "tvagent").put("script", cli);
            }
            case "/snapshot": {
                JSONArray tabsArr = new JSONArray();
                synchronized (App.tabs) {
                    for (Tab t : App.tabs) {
                        tabsArr.put(new JSONObject().put("id", t.id).put("url", t.url).put("title", t.title)
                                .put("active", t.id == App.activeTab).put("pinned", t.pinned)
                                .put("incognito", t.incognito).put("desktop", t.desktop).put("darkPage", t.dark));
                    }
                }
                JSONArray mArr = new JSONArray();
                synchronized (App.detectedMedia) {
                    for (int i = 0; i < App.detectedMedia.size(); i++) {
                        String[] row = App.detectedMedia.get(i);
                        mArr.put(new JSONObject().put("index", i).put("title", row[0]).put("url", row[1]).put("format", row[2]).put("quality", row[3]));
                    }
                }
                JSONObject cfg = new JSONObject()
                        .put("themeMode", App.themeMode).put("language", L10n.lang).put("engine", App.engine)
                        .put("textZoom", App.textZoom).put("maxKeepAlive", App.maxKeepAlive)
                        .put("blockTrackers", App.blockTrackers).put("blockImages", App.blockImages)
                        .put("cleanUrls", App.cleanUrls).put("thirdPartyCookies", App.thirdPartyCookies)
                        .put("turboMode", App.turboMode).put("liteMode", App.liteMode)
                        .put("headlessLite", App.headlessLite).put("lowRamDevice", App.lowRamDevice)
                        .put("privacyGuard", App.privacyGuard).put("paired", App.bridgePaired)
                        .put("dohProvider", ProTools.dohProvider).put("lastPageLoadMs", App.lastPageLoadMs)
                        .put("blockedTotal", App.blockedTotal).put("agentScope", App.agentScope).put("autoFreezeSec", App.autoFreezeSec);
                JSONObject aiSummary = new JSONObject()
                        .put("totalCatalog", AiHub.catalog.size())
                        .put("customCount", AiHub.customServices.size())
                        .put("favoritesCount", AiHub.favorites.size());
                JSONObject instStat = new JSONObject()
                        .put("tab", App.instaActiveTab).put("ghostMode", App.instaGhostMode)
                        .put("storyNoSeen", App.instaStoryNoSeen).put("dmNoSeen", App.instaDmNoSeen)
                        .put("hideTyping", App.instaHideTyping).put("fullscreen", App.instaFullscreen)
                        .put("cleanFeed", App.instaCleanFeed).put("noAutoplay", App.instaNoAutoplay)
                        .put("dataSaver", App.instaDataSaver).put("copyHelper", App.instaCopyHelper)
                        .put("hdDp", App.instaHdDp).put("shellCache", App.instaShellCache);
                return ok().put("mode", App.mode).put("split", App.split).put("single", App.single)
                        .put("focus", App.focus).put("a11y", AgentA11y.ready())
                        .put("headlessMode", App.activity == null)
                        .put("activeTabId", App.activeTab).put("closedCount", App.closedTabs.size())
                        .put("userScriptsCount", App.userScripts.size())
                        .put("notesCount", ProTools.notes.size()).put("readLaterCount", ProTools.readLater.size())
                        .put("feedsCount", ProTools.feeds.size()).put("monitorsCount", ProTools.monitors.size())
                        .put("recipesCount", ProTools.recipes.size()).put("xhrCount", App.xhrCaptures.size())
                        .put("snippetsCount", ProTools.snippets.size()).put("presetsCount", ProTools.splitPresets.size())
                        .put("tabs", tabsArr).put("config", cfg).put("soul", SoulEngine.toJson())
                        .put("aihub", aiSummary).put("mediaCount", mArr.length()).put("detectedMedia", mArr)
                        .put("stealth", StealthEngine.toJson())
                        .put("transfer", TransferEngine.configJson())
                        .put("telegraph", TelegramHub.statusJson(App.ctx))
                        .put("instander", instStat)
                        .put("webShellCache", WebShellCache.statsJson(App.ctx))
                        .put("macrosCount", ProTools.macros.size())
                        .put("sessionsCount", ProTools.sessions.size());
            }
            case "/stealth": {
                if (b.length() > 0) {
                    StealthEngine.fromJson(b);
                    MainActivity a = App.activity;
                    if (a != null) {
                        App.main.post(() -> {
                            a.injectActivePageNow();
                            a.updateBar();
                        });
                    }
                }
                return ok().put("stealth", StealthEngine.toJson());
            }
            case "/transfer": {
                if (b.has("config") && b.optJSONObject("config") != null) {
                    TransferEngine.updateConfig(b.optJSONObject("config"));
                }
                String act = b.optString("action", q.getOrDefault("action", ""));
                String tid = b.optString("id", q.getOrDefault("id", ""));
                if ("pause".equals(act) && !tid.isEmpty()) {
                    return ok().put("paused", TransferEngine.pause(tid)).put("tasks", TransferEngine.listJson());
                } else if ("resume".equals(act) && !tid.isEmpty()) {
                    return ok().put("resumed", TransferEngine.resume(App.ctx, tid)).put("tasks", TransferEngine.listJson());
                } else if ("cancel".equals(act) && !tid.isEmpty()) {
                    return ok().put("canceled", TransferEngine.cancel(tid)).put("tasks", TransferEngine.listJson());
                } else if ("remove".equals(act) && !tid.isEmpty()) {
                    return ok().put("removed", TransferEngine.remove(tid)).put("tasks", TransferEngine.listJson());
                } else if (b.has("url") || "start".equals(act)) {
                    String dlUrl = b.optString("url", q.getOrDefault("url", "")).trim();
                    if (dlUrl.isEmpty()) return err("url required");
                    TransferEngine.DownloadTask dt = TransferEngine.startDownload(
                            App.ctx, dlUrl, b.optString("filename", ""),
                            b.optString("referer", ""), b.optString("cookie", ""),
                            b.optString("ua", ""), b.optString("mime", ""),
                            b.optInt("threads", 0));
                    return ok().put("task", dt.toJson()).put("config", TransferEngine.configJson());
                }
                JSONArray txArr = TransferEngine.listJson();
                return ok().put("config", TransferEngine.configJson()).put("count", txArr.length()).put("tasks", txArr);
            }
            case "/upload": {
                String act = b.optString("action", q.getOrDefault("action", ""));
                if ("clear".equals(act)) {
                    TransferEngine.clearStaged();
                    return ok().put("cleared", true).put("staged", TransferEngine.listStagedJson());
                }
                String targetUrl = b.optString("targetUrl", "");
                if (!targetUrl.isEmpty()) {
                    String fname = b.optString("file", b.optString("name", ""));
                    java.io.File targetFile = null;
                    if (!fname.isEmpty()) {
                        java.io.File cand = new java.io.File(ProTools.workspaceDir(App.ctx), TransferEngine.sanitizeName(fname));
                        if (cand.exists() && cand.isFile()) targetFile = cand;
                        if (targetFile == null) {
                            java.io.File dlCand = new java.io.File(TransferEngine.resolveDownloadDir(App.ctx), fname);
                            if (dlCand.exists() && dlCand.isFile()) targetFile = dlCand;
                        }
                    }
                    if (targetFile == null && (b.has("base64") || b.has("text"))) {
                        byte[] raw = b.has("base64")
                                ? Base64.decode(b.optString("base64", ""), Base64.DEFAULT)
                                : b.optString("text", "").getBytes("UTF-8");
                        TransferEngine.StagedFile sf = TransferEngine.stageUploadBytes(
                                App.ctx, fname.isEmpty() ? "upload.bin" : fname, raw,
                                b.optString("mime", "application/octet-stream"),
                                b.optBoolean("stripExif", TransferEngine.stripExif));
                        targetFile = new java.io.File(sf.path);
                    }
                    if (targetFile == null || !targetFile.exists()) return err("file not found — pass workspace file name or base64/text");
                    JSONObject upRes = TransferEngine.uploadMultipart(
                            targetUrl, b.optString("fieldName", "file"), targetFile,
                            b.optString("mime", "application/octet-stream"),
                            b.optString("ua", ""), b.optString("cookie", ""),
                            b.optBoolean("stripExif", TransferEngine.stripExif));
                    return upRes;
                }
                if (b.has("base64") || b.has("text")) {
                    String fname = b.optString("name", "staged_" + System.currentTimeMillis() + ".bin");
                    byte[] raw = b.has("base64")
                            ? Base64.decode(b.optString("base64", ""), Base64.DEFAULT)
                            : b.optString("text", "").getBytes("UTF-8");
                    TransferEngine.StagedFile sf = TransferEngine.stageUploadBytes(
                            App.ctx, fname, raw, b.optString("mime", "application/octet-stream"),
                            b.optBoolean("stripExif", TransferEngine.stripExif));
                    return ok().put("stagedFile", sf.toJson()).put("staged", TransferEngine.listStagedJson());
                }
                JSONArray stArr = TransferEngine.listStagedJson();
                return ok().put("count", stArr.length()).put("staged", stArr).put("stripExif", TransferEngine.stripExif);
            }
            case "/popup": {
                Pane pp = App.popupPane;
                String op = b.optString("op", q.getOrDefault("op", "status"));
                if ("close".equals(op)) {
                    if (pp != null && pp.wv != null) {
                        final WebView pw = pp.wv;
                        pp.wv = null;
                        pp.lastUrl = "";
                        App.main.post(() -> { try { pw.destroy(); } catch (Exception ignored) { } });
                    }
                    return ok().put("closed", true);
                }
                if (pp == null || pp.wv == null) {
                    return ok().put("open", false).put("url", "").put("hint", "No OAuth/window.open popup WebView is active right now");
                }
                if ("eval".equals(op)) {
                    String js = b.optString("js", "return location.href");
                    String bad = unsafeJs(js);
                    if (bad != null) return err("eval rejected: " + bad);
                    return evalBody(pp, js, b.optLong("timeout", 10000), true);
                }
                if ("click".equals(op) || "tap".equals(op)) {
                    if (b.has("selector")) return evalBody(pp, "return TW.click(" + JSONObject.quote(b.optString("selector", "")) + ")", 8000);
                    return evalBody(pp, "var h=TW.find(" + JSONObject.quote(b.optString("text", "")) + ",1);return h&&h[0]?TW.click(h[0].sel):false", 8000);
                }
                if ("type".equals(op)) {
                    String sel = b.optString("selector", "");
                    String txt = b.optString("text", "");
                    return evalBody(pp, "return TW.type(" + JSONObject.quote(sel) + "," + JSONObject.quote(txt) + ")", 8000);
                }
                JSONObject st = evalBody(pp, "return {url:location.href,title:document.title,ready:document.readyState,elements:(window.TW&&TW.elements?TW.elements(40):[])}", 8000);
                return ok().put("open", true).put("url", pp.lastUrl).put("page", st.opt("v"));
            }
            case "/a11y": case "/a11y/action": {
                if (!AgentA11y.ready()) return err("Accessibility service inactive — enable TV Agent Touch Bridge in Settings");
                String queryStr = b.optString("query", b.optString("text", ""));
                if (queryStr.isEmpty()) return err("query or text required");
                String by = b.optString("by", "text");
                String act = b.optString("action", "click");
                String arg = b.optString("input", b.optString("value", ""));
                boolean done = AgentA11y.instance.nodeAction(queryStr, by, act, arg);
                return ok().put("performed", done).put("query", queryStr).put("by", by).put("action", act);
            }
            case "/macro": {
                String act = b.optString("action", q.getOrDefault("action", "list"));
                if ("upsert".equals(act) || "add".equals(act)) {
                    String nm = b.optString("name", "Macro");
                    Object stRaw = b.opt("steps");
                    String stJson = stRaw instanceof JSONArray ? stRaw.toString() : b.optString("stepsJson", "[]");
                    ProTools.Macro mc = ProTools.upsertMacro(b.optString("id", ""), nm, stJson);
                    return ok().put("id", mc.id).put("name", mc.name).put("macros", ProTools.listMacrosJson());
                }
                if ("delete".equals(act)) {
                    return ok().put("deleted", ProTools.deleteMacro(b.optString("id", "")));
                }
                if ("run".equals(act)) {
                    String tid = b.optString("id", b.optString("name", q.getOrDefault("name", "")));
                    ProTools.Macro mc = ProTools.findMacro(tid);
                    if (mc == null) return err("macro not found");
                    JSONArray steps = new JSONArray(mc.stepsJson);
                    JSONArray resArr = new JSONArray();
                    Pane p = App.pane(b.optString("pane", "top"));
                    if (p.wv == null) App.ensureAgentWebView(p);
                    int lim = Math.min(40, steps.length());
                    for (int i = 0; i < lim; i++) {
                        JSONObject st = steps.optJSONObject(i);
                        if (st == null) continue;
                        String op = st.optString("op", "eval");
                        if ("sleep".equals(op)) {
                            long ms = Math.min(10000L, st.optLong("ms", 400L));
                            Thread.sleep(ms);
                            resArr.put(ok().put("op", "sleep").put("ms", ms));
                        } else if ("goto".equals(op)) {
                            final String u = st.optString("url", "");
                            if (!u.isEmpty() && p.wv != null) {
                                final WebView pw = p.wv;
                                App.main.post(() -> pw.loadUrl(u));
                            }
                            resArr.put(ok().put("op", "goto").put("url", u));
                        } else if ("tap".equals(op) || "type".equals(op) || "find".equals(op)) {
                            resArr.put(execPane("/" + op, new HashMap<>(), st));
                        } else if ("eval".equals(op)) {
                            String js = st.optString("js", "return true");
                            if (unsafeJs(js) != null) resArr.put(err("unsafe js"));
                            else resArr.put(evalBody(p, js, 8000, true));
                        }
                    }
                    mc.lastRun = System.currentTimeMillis();
                    ProTools.saveMacros();
                    return ok().put("name", mc.name).put("results", resArr);
                }
                JSONArray ma = ProTools.listMacrosJson();
                return ok().put("count", ma.length()).put("macros", ma);
            }
            case "/session": {
                String act = b.optString("action", q.getOrDefault("action", "list"));
                Pane p = App.pane(b.optString("pane", "top"));
                if ("save".equals(act)) {
                    if (p.wv == null) App.ensureAgentWebView(p);
                    String url = b.optString("url", p.lastUrl == null ? "" : p.lastUrl);
                    String nm = b.optString("name", "Session " + System.currentTimeMillis());
                    String ck = CookieManager.getInstance().getCookie(url);
                    String lsJson = "{}";
                    JSONObject lsRes = evalBody(p, "try{var d={};for(var i=0;i<localStorage.length;i++){var k=localStorage.key(i);d[k]=localStorage.getItem(k);}return JSON.stringify(d);}catch(e){return '{}';}", 5000);
                    if (lsRes.opt("v") != null) lsJson = String.valueOf(lsRes.opt("v"));
                    ProTools.SessionEntry se = ProTools.saveSession(nm, url, ck == null ? "" : ck, lsJson);
                    return ok().put("id", se.id).put("name", se.name).put("sessions", ProTools.listSessionsJson());
                }
                if ("restore".equals(act)) {
                    ProTools.SessionEntry se = ProTools.findSession(b.optString("id", b.optString("name", "")));
                    if (se == null) return err("session not found");
                    if (p.wv == null) App.ensureAgentWebView(p);
                    final WebView pw = p.wv;
                    final CountDownLatch l = new CountDownLatch(1);
                    App.main.post(() -> {
                        try {
                            if (se.cookies != null && !se.cookies.isEmpty() && se.url != null && !se.url.isEmpty()) {
                                CookieManager cm = CookieManager.getInstance();
                                for (String part : se.cookies.split(";")) {
                                    String tr = part.trim();
                                    if (!tr.isEmpty()) cm.setCookie(se.url, tr);
                                }
                                cm.flush();
                            }
                            if (pw != null && se.url != null && !se.url.isEmpty()) pw.loadUrl(se.url);
                        } catch (Exception ignored) { }
                        l.countDown();
                    });
                    l.await(5, TimeUnit.SECONDS);
                    return ok().put("restored", se.name).put("url", se.url);
                }
                if ("delete".equals(act)) {
                    return ok().put("deleted", ProTools.deleteSession(b.optString("id", b.optString("name", ""))));
                }
                JSONArray sa = ProTools.listSessionsJson();
                return ok().put("count", sa.length()).put("sessions", sa);
            }
            case "/tg": {
                JSONObject req = new JSONObject(b.toString());
                if (!req.has("op") && q.containsKey("op")) req.put("op", q.get("op"));
                if (!req.has("chatId") && q.containsKey("chatId")) req.put("chatId", q.get("chatId"));
                if (!req.has("text") && q.containsKey("text")) req.put("text", q.get("text"));
                JSONObject res = TelegramHub.actionJson(App.ctx, req);
                MainActivity a = App.activity;
                if (a != null && "telegram".equals(App.mode)) App.main.post(a::renderTelegramScreen);
                return res;
            }
            case "/insta": {
                MainActivity a = App.activity;
                boolean changed = false;
                if (b.has("tab")) {
                    String t = b.optString("tab", "feed");
                    if ("feed".equals(t) || "explore".equals(t) || "reels".equals(t) || "dm".equals(t) || "saved".equals(t)) {
                        App.instaActiveTab = t;
                        changed = true;
                    }
                }
                if (b.has("cleanFeed")) { App.instaCleanFeed = b.optBoolean("cleanFeed", true); changed = true; }
                if (b.has("noAutoplay")) { App.instaNoAutoplay = b.optBoolean("noAutoplay", true); changed = true; }
                if (b.has("dataSaver")) { App.instaDataSaver = b.optBoolean("dataSaver", true); changed = true; }
                if (b.has("ghostMode")) { App.instaGhostMode = b.optBoolean("ghostMode", true); changed = true; }
                if (b.has("storyNoSeen")) { App.instaStoryNoSeen = b.optBoolean("storyNoSeen", true); changed = true; }
                if (b.has("dmNoSeen")) { App.instaDmNoSeen = b.optBoolean("dmNoSeen", true); changed = true; }
                if (b.has("hideTyping")) { App.instaHideTyping = b.optBoolean("hideTyping", true); changed = true; }
                if (b.has("fullscreen")) { App.instaFullscreen = b.optBoolean("fullscreen", true); changed = true; }
                if (b.has("copyHelper")) { App.instaCopyHelper = b.optBoolean("copyHelper", true); changed = true; }
                if (b.has("hdDp")) { App.instaHdDp = b.optBoolean("hdDp", true); changed = true; }
                if (b.has("devOptions")) { App.instaDevOptions = b.optBoolean("devOptions", false); changed = true; }
                if (b.has("mediaQuality")) { App.applyInstaQualityPreset(b.optString("mediaQuality", "auto")); changed = true; }
                if (b.has("videoQuality")) { App.instaVideoQuality = b.optString("videoQuality", "480p"); changed = true; }
                if (b.has("photoQuality")) { App.instaPhotoQuality = b.optString("photoQuality", "medium"); changed = true; }
                if (b.has("videoPreload")) { App.instaVideoPreload = b.optString("videoPreload", "metadata"); changed = true; }
                if (b.has("thumbFirst")) { App.instaThumbFirst = b.optBoolean("thumbFirst", true); changed = true; }
                if (b.has("pauseOffscreen")) { App.instaPauseOffscreen = b.optBoolean("pauseOffscreen", true); changed = true; }
                if (b.has("shellCache")) { App.instaShellCache = b.optBoolean("shellCache", true); changed = true; }
                if (changed) Store.saveSettings();
                if (b.optBoolean("open", false) && a != null) {
                    App.main.post(() -> a.setMode("instagram"));
                } else if (changed && a != null && "instagram".equals(App.mode)) {
                    App.main.post(() -> {
                        a.renderInstagramScreen();
                        a.injectInstaLiteJs();
                    });
                }
                return ok().put("mode", App.mode).put("tab", App.instaActiveTab)
                        .put("cleanFeed", App.instaCleanFeed).put("noAutoplay", App.instaNoAutoplay)
                        .put("dataSaver", App.instaDataSaver).put("ghostMode", App.instaGhostMode)
                        .put("storyNoSeen", App.instaStoryNoSeen).put("dmNoSeen", App.instaDmNoSeen)
                        .put("hideTyping", App.instaHideTyping).put("fullscreen", App.instaFullscreen)
                        .put("copyHelper", App.instaCopyHelper).put("hdDp", App.instaHdDp)
                        .put("devOptions", App.instaDevOptions).put("shellCache", App.instaShellCache)
                        .put("mediaQuality", App.instaMediaQuality).put("videoQuality", App.instaVideoQuality)
                        .put("photoQuality", App.instaPhotoQuality).put("videoPreload", App.instaVideoPreload)
                        .put("thumbFirst", App.instaThumbFirst).put("pauseOffscreen", App.instaPauseOffscreen)
                        .put("url", App.instaPane != null ? App.instaPane.lastUrl : "");
            }
            case "/cache": {
                JSONObject req = new JSONObject(b.toString());
                if (!req.has("op") && q.containsKey("op")) req.put("op", q.get("op"));
                if (!req.has("channel") && q.containsKey("channel")) req.put("channel", q.get("channel"));
                return WebShellCache.actionJson(App.ctx, req);
            }
            case "/mcp_config": case "/mcp/config": {
                JSONObject mcpServer = new JSONObject()
                        .put("type", "http")
                        .put("url", "http://127.0.0.1:" + App.port + "/mcp")
                        .put("headers", new JSONObject()
                                .put("X-TV-Token", App.bridgeToken)
                                .put("X-TV-Eval-Token", App.evalToken));
                JSONObject mcpCfg = new JSONObject().put("mcpServers", new JSONObject().put("tv-agent", mcpServer));
                return ok().put("port", App.port).put("mcp_config", mcpCfg)
                        .put("cli_cmd", "python3 tvagent-cli.py state");
            }
        }
        return execPane(r, q, b);
    }

    private static WebView currentWeb() {
        if ("browser".equals(App.mode)) { Tab t = App.activeTab(); return t != null ? t.wv : App.browserPane.wv; }
        return App.focused() != null ? App.focused().wv : null;
    }

    private static JSONObject execPane(String r, Map<String, String> q, JSONObject b) throws Exception {
        Pane p = App.pane(b.optString("pane", q.getOrDefault("pane", "top")));
        WebView rawWeb = p.wv;
        if (rawWeb == null) rawWeb = App.ensureAgentWebView(p);
        if (r.equals("/state")) {
            JSONObject topObj = evalBody(App.pane("top"), "return {url:location.href,title:document.title,ready:document.readyState}", 8000).optJSONObject("v");
            String topUrl = topObj != null ? topObj.optString("url", "") : (App.pane("top") != null ? App.pane("top").lastUrl : "");
            boolean chal = StealthEngine.isChallengeUrl(topUrl);
            JSONObject o = ok().put("a11y", AgentA11y.ready()).put("port", App.port).put("mode", App.mode)
                .put("headless", App.activity == null).put("paired", App.bridgePaired)
                .put("split", App.split).put("layout", App.single ? "single" : "split").put("focus", App.focus)
                .put("challengeDetected", chal).put("popupOpen", App.popupPane != null && App.popupPane.wv != null)
                .put("bottomSleeping", App.bottom != null && App.bottom.sleeping);
            o.put("top", topObj);
            if ("split".equals(App.mode) && !App.single && App.bottom != null && !App.bottom.sleeping)
                o.put("bottom", evalBody(App.bottom, "return {url:location.href,title:document.title,ready:document.readyState}", 8000).opt("v"));
            return o;
        }
        if (rawWeb == null) return err("webview not ready");
        final WebView w = rawWeb;
        switch (r) {
            case "/goto": {
                String url = b.getString("url");
                p.sleeping = false;
                p.lastUrl = url;
                App.main.post(() -> w.loadUrl(url));
                return ok().put("url", url).put("pane", p.name);
            }
            case "/eval": {
                String js = b.optString("js", "");
                String bad = unsafeJs(js);
                if (bad != null) return err("eval rejected: " + bad + " — the eval sandbox forbids reaching the native bridge or Java reflection from submitted JavaScript");
                return evalBody(p, js, b.optLong("timeout", 30000), true);
            }
            case "/wait": {
                long t = b.optLong("timeout", 15000);
                return evalBody(p, "return TW.wait(" + JSONObject.quote(b.getString("selector")) + "," + t + ")", t + 3000);
            }
            case "/waitgone": {
                long t = b.optLong("timeout", 15000);
                return evalBody(p, "return TW.waitGone(" + JSONObject.quote(b.getString("selector")) + "," + t + ")", t + 3000);
            }
            case "/find": {
                int limit = b.optInt("limit", 40);
                return evalBody(p, "return TW.find(" + JSONObject.quote(b.getString("text")) + "," + limit + ")", 10000);
            }
            case "/metrics": {
                JSONObject m = pageMetrics(p);
                int[] loc = viewLoc(p);
                final int[] size = new int[2];
                final CountDownLatch l = new CountDownLatch(1);
                App.main.post(() -> { size[0] = w.getWidth(); size[1] = w.getHeight(); l.countDown(); });
                l.await(5, TimeUnit.SECONDS);
                return ok().put("pane", p.name).put("page", m)
                    .put("view", new JSONObject().put("x", loc[0]).put("y", loc[1]).put("w", size[0]).put("h", size[1]))
                    .put("hint", "screenPx = (css - o*) * scale * dpr + view.x/y");
            }
            case "/tap": case "/longpress": {
                long dur = b.optLong("duration", 600);
                // Click by visible text: find the element first, then tap its centre.
                if (b.has("text") && !b.has("selector")) {
                    JSONObject fr = evalBody(p, "return TW.find(" + JSONObject.quote(b.getString("text")) + ",1)", 10000);
                    JSONArray hits = fr.optJSONArray("v");
                    if (hits == null || hits.length() == 0) return err("no visible element with text: " + b.optString("text"));
                    JSONObject hit = hits.optJSONObject(0);
                    if (hit == null) return err("no visible element with text: " + b.optString("text"));
                    JSONObject sel = new JSONObject();
                    sel.put("selector", hit.optString("sel"));
                    sel.put("pane", b.optString("pane", "top"));
                    sel.put("fallback", b.optBoolean("fallback", false));
                    sel.put("pause", b.optLong("pause", 80));
                    sel.put("mode", b.optString("mode", ""));
                    return execPane(r, q, sel);
                }
                float[] pt = resolvePoint(p, b);
                if (pt != null) {
                    JSONObject bo = boundsErr(pt[0], pt[1]);
                    if (bo != null) return bo;
                }
                if (pt != null && AgentA11y.ready() && !"synthetic".equals(b.optString("mode"))) {
                    long t0 = System.currentTimeMillis();
                    boolean done = r.equals("/tap") ? a11yTap(pt[0], pt[1]) : a11yLong(pt[0], pt[1], dur);
                    boolean landed = done && waitLanded(t0, pt[0], pt[1], 800);
                    JSONObject o = ok().put("mode", "real").put("pane", p.name).put("x", pt[0]).put("y", pt[1]).put("landed", landed);
                    if (!landed && b.optBoolean("fallback", false)) o.put("fallback", syntheticTap(p, b));
                    Thread.sleep(b.optLong("pause", 80));
                    return o;
                }
                return syntheticTap(p, b).put("mode", "synthetic").put("pane", p.name);
            }
            case "/swipe": {
                String space = b.optString("space", "screen");
                float[] p1 = resolvePoint(p, new JSONObject().put("x", b.getDouble("x1")).put("y", b.getDouble("y1")).put("space", space));
                float[] p2 = resolvePoint(p, new JSONObject().put("x", b.getDouble("x2")).put("y", b.getDouble("y2")).put("space", space));
                JSONObject bo = boundsErr(p1[0], p1[1]);
                if (bo == null) bo = boundsErr(p2[0], p2[1]);
                if (bo != null) return bo;
                long dur = b.optLong("duration", 300);
                if (AgentA11y.ready()) {
                    long t0 = System.currentTimeMillis();
                    boolean done = a11ySwipe(p1[0], p1[1], p2[0], p2[1], dur);
                    return ok().put("mode", "real").put("done", done).put("landed", done && waitLanded(t0, p1[0], p1[1], 800));
                }
                return evalBody(p, "window.scrollBy(" + (p1[0] - p2[0]) + "," + (p1[1] - p2[1]) + ");return true", 5000).put("mode", "synthetic");
            }
            case "/pinch": {
                if (!AgentA11y.ready()) return err("pinch needs accessibility bridge ON");
                float x = (float) b.getDouble("x"), y = (float) b.getDouble("y");
                JSONObject bo = boundsErr(x, y);
                if (bo != null) return bo;
                double factor = Math.max(0.2, Math.min(4.0, b.optDouble("factor", 1.5)));
                boolean done = AgentA11y.instance.pinch(x, y, (float) factor, b.optLong("duration", 350));
                return ok().put("mode", "real").put("done", done);
            }
            case "/type": {
                String text = b.getString("text");
                if (b.has("selector")) {
                    float[] pt = resolvePoint(p, b);
                    if (pt != null) a11yTap(pt[0], pt[1]);
                    else evalBody(p, "return TW.click(" + JSONObject.quote(b.getString("selector")) + ")", 5000);
                    Thread.sleep(250);
                }
                if (AgentA11y.ready() && a11yType(text)) return ok().put("mode", "real");
                String sel = b.has("selector") ? JSONObject.quote(b.getString("selector")) : "null";
                return evalBody(p, "return TW.type(" + sel + "," + JSONObject.quote(text) + ")", 8000).put("mode", "synthetic");
            }
            case "/key": {
                String name = b.getString("name");
                if (AgentA11y.ready() && AgentA11y.instance.global(name)) return ok().put("mode", "real");
                return evalBody(p, "return TW.press(" + JSONObject.quote(name) + ")", 5000);
            }
            case "/scroll": {
                String js = b.has("selector")
                        ? "return TW.intoView(" + JSONObject.quote(b.getString("selector")) + ")"
                        : "window.scrollBy(" + b.optInt("dx", 0) + "," + b.optInt("dy", 400) + ");return true";
                return evalBody(p, js, 5000);
            }
            case "/zoom": {
                final float factor = (float) b.optDouble("factor", 1.25);
                final CountDownLatch l = new CountDownLatch(1);
                App.main.post(() -> { w.zoomBy(factor); l.countDown(); });
                l.await(5, TimeUnit.SECONDS);
                return ok().put("factor", factor);
            }
            case "/screenshot": {
                String which = b.optString("pane", q.getOrDefault("pane", "top"));
                View v = "all".equals(which) ? (App.activity != null ? App.activity.getRootView() : w) : p.wv;
                int width = Integer.parseInt(q.getOrDefault("w", String.valueOf(b.optInt("w", 720))));
                int quality = Integer.parseInt(q.getOrDefault("q", String.valueOf(b.optInt("q", 70))));
                byte[] img = screenshot(v, width, quality);
                if (img == null) return err("capture failed");
                return ok().put("mime", "image/jpeg").put("jpeg", Base64.encodeToString(img, Base64.NO_WRAP));
            }
            case "/dom": {
                String sel = JSONObject.quote(q.getOrDefault("selector", b.optString("selector", "body")));
                int limit = Integer.parseInt(q.getOrDefault("limit", String.valueOf(b.optInt("limit", 20000))));
                return evalBody(p, "var e=document.querySelector(" + sel + ");return e?e.outerHTML.slice(0," + limit + "):null", 8000);
            }
            case "/text": {
                String sel = q.containsKey("selector") ? JSONObject.quote(q.get("selector")) : (b.has("selector") ? JSONObject.quote(b.optString("selector")) : "null");
                int limit = Integer.parseInt(q.getOrDefault("limit", String.valueOf(b.optInt("limit", 8000))));
                return evalBody(p, "return TW.text(" + sel + "," + limit + ")", 8000);
            }
            case "/elements": {
                int limit = Integer.parseInt(q.getOrDefault("limit", String.valueOf(b.optInt("limit", 150))));
                return evalBody(p, "return TW.elements(" + limit + ")", 10000);
            }
            case "/cookies": {
                String url = b.optString("url", q.getOrDefault("url", p.lastUrl));
                final AtomicReference<String> ck = new AtomicReference<>();
                final CountDownLatch l = new CountDownLatch(1);
                App.main.post(() -> { ck.set(CookieManager.getInstance().getCookie(url)); l.countDown(); });
                l.await(5, TimeUnit.SECONDS);
                return ok().put("url", url).put("cookies", ck.get());
            }
            case "/clear": {
                boolean cookies = b.optBoolean("cookies", false);
                boolean storage = b.optBoolean("storage", false);
                boolean history = b.optBoolean("history", false);
                final StringBuilder what = new StringBuilder();
                if (b.optBoolean("cache", true)) what.append("cache");
                if (cookies) what.append(what.length() > 0 ? "+cookies" : "cookies");
                if (storage) what.append(what.length() > 0 ? "+storage" : "storage");
                if (history) what.append(what.length() > 0 ? "+history" : "history");
                if (what.length() == 0) what.append("cache");
                final CountDownLatch l = new CountDownLatch(1);
                App.main.post(() -> {
                    try {
                        w.clearCache(true);
                        w.clearFormData();
                        if (cookies) { CookieManager.getInstance().removeAllCookies(null); CookieManager.getInstance().flush(); }
                        if (storage) {
                            // WebStorage / WebViewDatabase need API 19+ (our min is 21).
                            try { android.webkit.WebStorage.getInstance().deleteAllData(); } catch (Exception ignored) { }
                            try {
                                android.webkit.WebViewDatabase db = android.webkit.WebViewDatabase.getInstance(App.ctx);
                                if (db != null) db.clearFormData();
                            } catch (Exception ignored) { }
                        }
                    } catch (Exception ignored) { }
                    l.countDown();
                });
                l.await(10, TimeUnit.SECONDS);
                if (history) {
                    synchronized (App.history) { App.history.clear(); }
                    Store.saveHistory();
                }
                return ok().put("cleared", what.toString());
            }
            case "/uitree": {
                // The accessibility tree of the current window: what a human SEES,
                // including content the page does not expose to JavaScript.
                if (!AgentA11y.ready()) return err("uitree needs the accessibility service ON (menu → «اجازهٔ اتصال ایجنت» / Accessibility settings)");
                String[] lines = AgentA11y.tree();
                JSONArray arr = new JSONArray();
                int lim = Math.max(1, Math.min(600, b.optInt("limit", 200)));
                for (int i = 0; i < lines.length && i < lim; i++) arr.put(lines[i]);
                return ok().put("nodes", arr).put("count", arr.length())
                        .put("ageMs", AgentA11y.treeAge())
                        .put("hint", "lines are 'class | text | desc | flags | x,y w x h'");
            }
            case "/readable": {
                int lim = Math.max(500, Math.min(120000, b.optInt("limit", 20000)));
                return evalBody(p, "return TW.readable(" + lim + ")", 15000);
            }
            case "/backbone": {
                int depth = Math.max(1, Math.min(12, b.optInt("depth", 6)));
                int nodes = Math.max(10, Math.min(900, b.optInt("nodes", 250)));
                return evalBody(p, "return TW.backbone(" + depth + "," + nodes + ")", 12000);
            }
            case "/links": {
                int lim = Math.max(1, Math.min(500, b.optInt("limit", 120)));
                return evalBody(p, "return TW.links(" + lim + ")", 10000);
            }
            case "/tables": {
                int idx = b.optInt("index", -1);
                int lim = Math.max(1, Math.min(400, b.optInt("limit", 60)));
                return evalBody(p, "return TW.tables(" + idx + "," + lim + ")", 12000);
            }
            case "/collect": {
                int scrolls = Math.max(1, Math.min(20, b.optInt("scrolls", 8)));
                int amount = Math.max(100, Math.min(3000, b.optInt("amount", 700)));
                String sel = JSONObject.quote(b.optString("selector", ""));
                java.util.LinkedHashSet<String> seen = new java.util.LinkedHashSet<>();
                JSONArray items = new JSONArray();
                int steps = 0, docH = 0;
                for (int i = 0; i < scrolls; i++) {
                    JSONObject rr = evalBody(p, "return TW.collect(" + sel + "," + amount + ")", 12000);
                    if (!rr.optBoolean("ok")) return rr;
                    if (rr.opt("v") instanceof JSONArray) {
                        JSONArray arr = rr.getJSONArray("v");
                        for (int k = 0; k < arr.length(); k++) {
                            JSONObject it = arr.optJSONObject(k);
                            if (it == null) continue;
                            if (seen.add(it.optString("sel") + "|" + it.optString("text"))) items.put(it);
                        }
                    }
                    steps++;
                    JSONObject sc = evalBody(p,
                            "window.scrollBy(0," + amount + ");"
                          + "return {y:Math.round(window.scrollY),h:Math.round(document.documentElement.scrollHeight),"
                          + "atBottom:(window.scrollY+innerHeight)>=(document.documentElement.scrollHeight-6)}", 6000);
                    if (sc.opt("v") instanceof JSONObject) {
                        JSONObject s = sc.getJSONObject("v");
                        docH = s.optInt("h", docH);
                        if (s.optBoolean("atBottom")) break;
                    }
                    Thread.sleep(350);
                }
                return ok().put("items", items).put("count", items.length()).put("steps", steps).put("docHeight", docH);
            }
            case "/setcookie": {
                String url = b.optString("url", p.lastUrl);
                if (url == null || url.isEmpty()) return err("pass url explicitly — no page loaded for this pane");
                String name = b.getString("name");
                StringBuilder attrs = new StringBuilder();
                attrs.append("; Path=").append(b.optString("path", "/"));
                String dom = b.optString("domain", "");
                if (!dom.isEmpty()) attrs.append("; Domain=").append(dom);
                if (b.optBoolean("secure", false)) attrs.append("; Secure");
                if (b.optBoolean("httpOnly", true)) attrs.append("; HttpOnly");
                long exp = b.optLong("expires", 0);
                if (exp > 0) {
                    java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("EEE, dd-MMM-yyyy HH:mm:ss 'GMT'", java.util.Locale.US);
                    f.setTimeZone(java.util.TimeZone.getTimeZone("GMT"));
                    attrs.append("; Expires=").append(f.format(new java.util.Date(exp * 1000L)));
                }
                final String cookie = name + "=" + b.optString("value", "") + attrs;
                final String attrText = attrs.toString();
                final AtomicReference<String> bad = new AtomicReference<>();
                final CountDownLatch l = new CountDownLatch(1);
                App.main.post(() -> {
                    try { CookieManager.getInstance().setCookie(url, cookie); }
                    catch (Exception ex) { bad.set(String.valueOf(ex)); }
                    finally { l.countDown(); }
                });
                l.await(5, TimeUnit.SECONDS);
                try { CookieManager.getInstance().flush(); } catch (Exception ignored) { }
                if (bad.get() != null) return err("setCookie failed: " + bad.get());
                return ok().put("url", url).put("name", name).put("attrs", attrText)
                        .put("hint", "value is never echoed back — verify with GET /cookies");
            }
            case "/pdf": {
                if (android.os.Build.VERSION.SDK_INT < 21) return err("pdf needs Android 5+ (android.graphics.pdf.PdfDocument)");
                final int pages = Math.max(1, Math.min(6, b.optInt("pages", 1)));
                final int pw = Math.max(200, Math.min(1200, b.optInt("pageWidth", 595))); // A4 portrait = 595pt
                final AtomicReference<byte[]> data = new AtomicReference<>();
                final AtomicReference<String> bad = new AtomicReference<>();
                final CountDownLatch latch = new CountDownLatch(1);
                App.main.post(() -> {
                    int scrolled = 0;
                    try {
                        int vw = w.getWidth(), vh = w.getHeight();
                        if (vw <= 0 || vh <= 0) { bad.set("view is not laid out yet"); return; }
                        final float sc = pw / (float) vw;
                        final int pageH = Math.round(pw * vh / (float) vw);
                        android.graphics.pdf.PdfDocument doc = new android.graphics.pdf.PdfDocument();
                        for (int i = 1; i <= pages; i++) {
                            android.graphics.pdf.PdfDocument.PageInfo info =
                                    new android.graphics.pdf.PdfDocument.PageInfo.Builder(pw, pageH, i).create();
                            android.graphics.pdf.PdfDocument.Page pg = doc.startPage(info);
                            Canvas c = pg.getCanvas();
                            c.scale(sc, sc);
                            w.draw(c);
                            doc.finishPage(pg);
                            if (i < pages) {
                                w.scrollBy(0, vh);
                                scrolled += vh;
                                Thread.sleep(250);
                            }
                        }
                        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
                        doc.writeTo(bos);
                        doc.close();
                        data.set(bos.toByteArray());
                    } catch (Throwable t) { bad.set(String.valueOf(t)); }
                    finally {
                        final int sb = scrolled;
                        if (sb > 0) App.main.post(() -> { try { w.scrollBy(0, -sb); } catch (Exception ignored) { } });
                        latch.countDown();
                    }
                });
                if (!latch.await(45, TimeUnit.SECONDS)) return err("pdf timed out after 45s");
                if (bad.get() != null) return err("pdf failed: " + bad.get());
                byte[] bytes = data.get();
                if (bytes == null || bytes.length == 0) return err("pdf produced no bytes");
                if (bytes.length > 4_000_000) return err("pdf too large (" + bytes.length + " bytes) — ask for fewer pages");
                return ok().put("mime", "application/pdf").put("size", bytes.length).put("pages", pages).put("pageWidthPt", pw)
                        .put("b64", Base64.encodeToString(bytes, Base64.NO_WRAP));
            }
            case "/viewport": {
                int width = b.optInt("width", 0);
                if (width < 0 || width > 2560) return err("width must be 0..2560 (0 restores mobile layout)");
                App.desktopWidth = width;
                App.prefs.edit().putInt("dwidth", width).apply();
                return evalBody(p, "return TW.setViewport(" + width + ")", 10000)
                        .put("width", width).put("pane", p.name);
            }
            case "/selftest": return selftest(p);
            case "/ua": {
                // Custom / spoofed user agent. Some banks and apps reject the default
                // Android WebView UA, so the agent needs to pick one deliberately.
                String mode = b.optString("mode", q.getOrDefault("mode", "")).toLowerCase(java.util.Locale.US);
                String custom = b.optString("value", q.getOrDefault("value", ""));
                String ua;
                if (!custom.isEmpty()) ua = custom;
                else if (mode.equals("desktop")) ua = MainActivity.buildUa(MainActivity.baseUa(), true);
                else if (mode.equals("ios")) ua = "Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Mobile/15E148 Safari/604.1";
                else if (mode.equals("mobile")) ua = MainActivity.buildUa(MainActivity.baseUa(), false);
                else if (mode.equals("bot")) ua = "Mozilla/5.0 (compatible; TVAgent/1.0; +http://localhost) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";
                else return err("pass mode: desktop|mobile|ios|bot or value:'<full UA string>'");
                final String u = ua;
                final CountDownLatch l = new CountDownLatch(1);
                App.main.post(() -> { w.getSettings().setUserAgentString(u); l.countDown(); });
                l.await(5, TimeUnit.SECONDS);
                return ok().put("ua", u).put("pane", p.name).put("reload", b.optBoolean("reload", false));
            }
            case "/scrollTo": {
                // Absolute scroll — /scroll is relative only.
                String js;
                if (b.has("selector")) js = "return TW.intoView(" + JSONObject.quote(b.getString("selector")) + ")";
                else if (b.optBoolean("bottom", false)) js = "window.scrollTo(0,document.body.scrollHeight);return {y:Math.round(window.scrollY)}";
                else if (b.optBoolean("top", false)) js = "window.scrollTo(0,0);return {y:Math.round(window.scrollY)}";
                else if (b.has("y")) js = "window.scrollTo(0," + b.optInt("y", 0) + ");return {y:Math.round(window.scrollY)}";
                else return err("pass one of: selector, top:true, bottom:true, y:<px>");
                return evalBody(p, js, 8000);
            }
            case "/dialog": {
                // Answer a pending JS dialog, or list what is waiting.
                JSONArray pend = new JSONArray();
                synchronized (App.pendingDialogs) {
                    for (App.Dialog d : App.pendingDialogs)
                        pend.put(new JSONObject().put("type", d.type).put("message", d.message)
                                .put("defaultValue", d.defaultValue).put("ageMs", System.currentTimeMillis() - d.createdAt));
                }
                if (!b.has("action")) return ok().put("pending", pend).put("count", pend.length())
                        .put("hint", "POST {action:'accept'|'dismiss', text?:'...'} to answer the oldest pending dialog");
                App.Dialog target = null;
                synchronized (App.pendingDialogs) {
                    if (!App.pendingDialogs.isEmpty()) target = App.pendingDialogs.remove(0);
                }
                if (target == null) return err("no pending dialog — the page is not asking anything");
                String act = b.optString("action", "");
                String txt = b.optString("text", target.defaultValue);
                boolean okAct = act.equals("accept") || act.equals("ok") || act.equals("true");
                try {
                    if (target.handler instanceof android.webkit.JsResult) {
                        // JsResult.confirm() takes no argument; a rejected confirm is cancel().
                        if (okAct) ((android.webkit.JsResult) target.handler).confirm();
                        else ((android.webkit.JsResult) target.handler).cancel();
                    } else if (target.handler instanceof android.webkit.JsPromptResult) {
                        if (okAct) ((android.webkit.JsPromptResult) target.handler).confirm(txt);
                        else ((android.webkit.JsPromptResult) target.handler).cancel();
                    }
                } catch (Exception e) { return err("dialog answer failed: " + e); }
                return ok().put("answered", target.type).put("accepted", okAct).put("text", txt);
            }
            case "/httpauth": {
                JSONArray pend = new JSONArray();
                synchronized (App.pendingAuth) {
                    for (App.AuthChallenge c : App.pendingAuth)
                        pend.put(new JSONObject().put("host", c.host).put("realm", c.realm)
                                .put("ageMs", System.currentTimeMillis() - c.createdAt));
                }
                if (!b.has("user")) return ok().put("pending", pend).put("count", pend.length())
                        .put("hint", "POST {user,pass} to answer the oldest challenge");
                App.AuthChallenge target = null;
                synchronized (App.pendingAuth) {
                    if (!App.pendingAuth.isEmpty()) target = App.pendingAuth.remove(0);
                }
                if (target == null) return err("no pending auth challenge");
                String user = b.optString("user", ""), pass = b.optString("pass", "");
                final String u = user, p2 = pass;
                try {
                    ((android.webkit.HttpAuthHandler) target.handler).proceed(u, p2);
                } catch (Exception e) { return err("auth failed: " + e); }
                App.httpAuthUser = u; App.httpAuthPass = p2;
                return ok().put("host", target.host).put("realm", target.realm).put("user", u);
            }
            case "/favicon": {
                // Favicon of the current page, fetched from the page's own origin.
                // Returned as base64 JSON; the HTTP layer turns it into PNG bytes
                // (same pattern as /screenshot).
                Pane fp = App.pane(b.optString("pane", q.getOrDefault("pane", "top")));
                JSONObject fo = Favicon.get(fp);
                if (!fo.optBoolean("ok")) return err("no favicon for this page");
                return ok().put("mime", "image/png").put("png", fo.optString("png", ""));
            }
            case "/downloads": {
                android.app.DownloadManager dm = (android.app.DownloadManager) App.ctx.getSystemService(Context.DOWNLOAD_SERVICE);
                String act = b.optString("action", "");
                if ("remove".equals(act) && b.has("id")) {
                    int cnt = dm.remove(b.getLong("id"));
                    return ok().put("removed", cnt);
                } else if ("enqueue".equals(act) && b.has("url")) {
                    String dlUrl = b.optString("url", "");
                    String dlTitle = b.optString("title", "TV Agent Download");
                    String ext = b.optString("format", "bin").toLowerCase();
                    if (TransferEngine.preferTurbo && !b.optBoolean("legacy", false)) {
                        String fn = dlTitle.replaceAll("[^a-zA-Z0-9._-]", "_") + "." + ext;
                        TransferEngine.DownloadTask t = TransferEngine.startDownload(App.ctx, dlUrl, fn, "", "", "", "", TransferEngine.defaultThreads);
                        return ok().put("turbo", true).put("task", t.toJson()).put("queued", dlUrl);
                    }
                    android.app.DownloadManager.Request req = new android.app.DownloadManager.Request(android.net.Uri.parse(dlUrl));
                    req.setTitle(dlTitle);
                    req.setNotificationVisibility(android.app.DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
                    req.setDestinationInExternalPublicDir(android.os.Environment.DIRECTORY_DOWNLOADS, "tvagent_" + System.currentTimeMillis() + "." + ext);
                    long nid = dm.enqueue(req);
                    return ok().put("id", nid).put("queued", dlUrl);
                }
                JSONArray arr = new JSONArray();
                try {
                    android.database.Cursor c = dm.query(new android.app.DownloadManager.Query());
                    while (c.moveToNext()) {
                        long id = c.getLong(c.getColumnIndexOrThrow(android.app.DownloadManager.COLUMN_ID));
                        String title = c.getString(c.getColumnIndexOrThrow(android.app.DownloadManager.COLUMN_TITLE));
                        String url = c.getString(c.getColumnIndexOrThrow(android.app.DownloadManager.COLUMN_URI));
                        int st = c.getInt(c.getColumnIndexOrThrow(android.app.DownloadManager.COLUMN_STATUS));
                        long sz = c.getLong(c.getColumnIndexOrThrow(android.app.DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR));
                        long tot = c.getLong(c.getColumnIndexOrThrow(android.app.DownloadManager.COLUMN_TOTAL_SIZE_BYTES));
                        String stx = st == android.app.DownloadManager.STATUS_SUCCESSFUL ? "done"
                                : st == android.app.DownloadManager.STATUS_FAILED ? "failed"
                                : st == android.app.DownloadManager.STATUS_RUNNING ? "running" : "pending";
                        arr.put(new JSONObject().put("id", id).put("title", title).put("url", url)
                                .put("status", stx).put("downloaded", sz).put("total", tot));
                    }
                    c.close();
                } catch (Exception e) { return err("download list failed: " + e); }
                return ok().put("downloads", arr).put("turboTasks", TransferEngine.listJson()).put("count", arr.length());
            }
            case "/readmode": {
                boolean on = b.optBoolean("on", true);
                int fs = Math.max(12, Math.min(32, b.optInt("fontSize", 19)));
                return evalBody(p, "return TW.readMode(" + on + "," + fs + ")", 20000);
            }
            case "/media": {
                return evalBody(p, "return TW.media()", 12000);
            }
            case "/translate": {
                // Keyless page translation. Returns the proxied URL and (by default)
                // navigates there, so one call is enough for an agent.
                Pane tp = App.pane(b.optString("pane", q.getOrDefault("pane", "top")));
                String to = b.optString("to", q.getOrDefault("to", App.translateLang));
                if (b.has("original") && b.optBoolean("original", false)) {
                    if (App.translateOrigin == null || App.translateOrigin.isEmpty())
                        return err("no translation to undo");
                    final String back = App.translateOrigin;
                    App.main.post(() -> { if (tp.wv != null) tp.wv.loadUrl(back); });
                    return ok().put("url", back).put("restored", true);
                }
                String src = b.optString("url", q.getOrDefault("url", tp.lastUrl == null ? "" : tp.lastUrl));
                if (src.isEmpty()) return err("no url — pass {url} or open a page first");
                String proxied = Translate.proxied(src, to);
                if (proxied == null) {
                    String framed = Translate.framed(src, to);
                    if (b.optBoolean("navigate", true)) {
                        App.main.post(() -> { if (tp.wv != null) tp.wv.loadUrl(framed); });
                    }
                    return ok().put("url", framed).put("mode", "frame").put("to", to).put("pane", tp.name);
                }
                App.translateOrigin = src;
                if (b.optBoolean("navigate", true)) {
                    App.main.post(() -> { if (tp.wv != null) tp.wv.loadUrl(proxied); });
                }
                return ok().put("url", proxied).put("mode", "proxy").put("to", to)
                        .put("source", src).put("pane", tp.name)
                        .put("languages", languages());
            }
            case "/translate/text": {
                String text = b.optString("text", q.getOrDefault("text", ""));
                if (text.isEmpty()) return err("pass {text}");
                String to = b.optString("to", q.getOrDefault("to", App.translateLang));
                if (b.optBoolean("only_url", false)) {
                    return ok().put("url", Translate.forText(text, to)).put("to", to).put("chars", text.length());
                }
                Translate.Result tr = Translate.apiText(text, to);
                if (tr.text == null) return err("translation failed: " + tr.error);
                return ok().put("text", tr.text).put("engine", tr.engine).put("to", to)
                        .put("chars", text.length());
            }
            case "/translate/page": {
                // Full-page translation without Google's proxy: the app translates
                // each visible block (no page CORS limits) and the page only writes
                // the results back. Bounded so it cannot hammer the free engines.
                String to = b.optString("to", q.getOrDefault("to", App.translateLang));
                int maxBlocks = Math.max(1, Math.min(80, b.optInt("blocks", 25)));
                JSONObject col = evalBody(p, "return TW.textBlocks(" + maxBlocks + ")", 15000);
                if (!col.optBoolean("ok")) return col;
                JSONArray blocks = col.optJSONArray("v");
                if (blocks == null || blocks.length() == 0) return err("no text blocks found on this page");
                JSONArray pairs = new JSONArray();
                int okCount = 0, failed = 0;
                java.util.LinkedHashMap<String, String> cache = new java.util.LinkedHashMap<>();
                for (int i = 0; i < blocks.length(); i++) {
                    JSONObject blk = blocks.optJSONObject(i);
                    if (blk == null) continue;
                    String txt = blk.optString("text", "");
                    String done = cache.get(txt);
                    if (done == null) {
                        Translate.Result tr = Translate.apiText(txt, to);
                        if (tr.text == null) { failed++; continue; }
                        done = tr.text;
                        cache.put(txt, done);
                        if (cache.size() > 400) break;
                    }
                    pairs.put(new JSONArray().put(blk.optInt("i", 0)).put(done));
                    okCount++;
                    if (okCount >= maxBlocks) break;
                    try { Thread.sleep(120); } catch (InterruptedException ignored) { }
                }
                JSONObject applied = evalBody(p, "return TW.applyBlocks(" + pairs + ")", 15000);
                evalBody(p, "return TW.markTranslated(true)", 5000);
                return ok().put("to", to).put("blocks", blocks.length())
                        .put("translated", okCount).put("failed", failed)
                        .put("applied", applied.opt("v")).put("engine", "gtx|mymemory")
                        .put("hint", "run /translate {original:true} or reload to get the original text back");
            }
            case "/fingerprint": {
                // What the page can see about itself — needed to debug "site thinks I am X".
                JSONObject m = pageMetrics(p);
                final AtomicReference<String> ck = new AtomicReference<>();
                // WebSettings is only usable on the thread that created the WebView.
                // Reading the UA from the bridge pool thread threw RuntimeException
                // ("A WebView method was called on thread 'pool-…'") and broke /fingerprint.
                final AtomicReference<String> ua = new AtomicReference<>("");
                final CountDownLatch l = new CountDownLatch(1);
                App.main.post(() -> {
                    try {
                        ck.set(CookieManager.getInstance().getCookie(p.lastUrl == null ? "" : p.lastUrl));
                        ua.set(w.getSettings().getUserAgentString());
                    } catch (Exception ignored) { }
                    l.countDown();
                });
                l.await(5, TimeUnit.SECONDS);
                return ok().put("pane", p.name)
                        .put("ua", ua.get())
                        .put("jsEnabled", true)
                        .put("dpr", m.optDouble("dpr", 1))
                        .put("innerWidth", m.optInt("iw", 0)).put("innerHeight", m.optInt("ih", 0))
                        .put("cookieCount", ck.get() == null || ck.get().isEmpty() ? 0 : ck.get().split(";").length)
                        .put("cookiesPresent", ck.get() != null && !ck.get().isEmpty())
                        .put("lang", L10n.lang).put("mode", App.mode).put("textZoom", App.textZoom)
                        .put("url", p.lastUrl);
            }
            case "/back": App.main.post(() -> { if (w.canGoBack()) w.goBack(); }); return ok();
            case "/forward": App.main.post(() -> { if (w.canGoForward()) w.goForward(); }); return ok();
            case "/reload": App.main.post(w::reload); return ok();
            default: return err("unknown route " + r + " — GET / for help");
        }
    }

    /**
     * Static screen for submitted JavaScript.
     *
     * /eval is the privileged route, but even a token-holder should not be able to
     * use it to reach the native bridge (TWNative) or Java reflection — that turns a
     * page-level script into code running against the app itself. Returns the name
     * of the offending construct, or null when the snippet looks safe.
     */
    private static String unsafeJs(String js) {
        if (js == null) return "empty";
        String low = js.toLowerCase(java.util.Locale.US);
        String[] banned = {
            "twnative",            // the injected Java bridge object
            "getclass",           // reflection entry point
            "class.forname",
            "java.lang",
            "java.",
            "packages.",          // Rhino/legacy Java package access
            "importclass",
            "__proto__",          // prototype pollution of the bridge
            "constructor.constructor", // Function() escape
        };
        for (String b : banned) {
            if (low.contains(b)) return "'" + b + "'";
        }
        return null;
    }

    /** Language codes the translator knows, for tool discovery. */
    private static JSONArray languages() throws Exception {
        JSONArray a = new JSONArray();
        for (String[] l : Translate.LANGS) a.put(new JSONObject().put("code", l[0]).put("label", l[1]));
        return a;
    }


    /** Lines of AI-site chrome that are never part of a reply. */
    private static final String[] AI_CHROME = {
            "2nd Opinion", "Duck.ai works best", "Get App", "Learn More",
            "Jump to latest response", "All chats are private", "AI can make mistakes.",
            "DuckDuckGo anonymizes", "Voice Chat", "New Chat", "Chat Suggestions",
            "Create & Edit Images", "How Duck.ai Works"
    };

    /**
     * Pulls the model's answer out of the page text.
     * TW.unifiedAiRead() knows a few site layouts and returns null on others even
     * though the answer is on screen, so the text itself is the reliable source.
     */
    private static String extractAiAnswer(String text, String prompt) {
        if (text == null || text.isEmpty()) return "";
        String t = text;
        int m = t.lastIndexOf("Duck.ai said");
        if (m >= 0) t = t.substring(m + "Duck.ai said".length());
        StringBuilder sb = new StringBuilder();
        for (String raw : t.split("\n")) {
            String ln = raw.trim();
            if (ln.isEmpty()) continue;
            boolean skip = false;
            for (String c : AI_CHROME) if (ln.contains(c)) { skip = true; break; }
            if (skip) continue;
            if (prompt != null && ln.equals(prompt.trim())) continue;
            // a short "GPT-6 Luna" style model label sits right under the marker
            if (sb.length() == 0 && ln.length() < 24 && ln.startsWith("GPT")) continue;
            sb.append(ln).append('\n');
        }
        return sb.toString().trim();
    }

    /** Polls for an AI reply until it appears or the budget runs out (ARMv7 tail-slice). */
    private static String awaitAiReply(Pane p, String prompt, long waitMs) {
        long end = System.currentTimeMillis() + waitMs;
        String last = "";
        while (System.currentTimeMillis() < end) {
            if (StealthEngine.isChallengeUrl(p.lastUrl)) break;
            try { Thread.sleep(1600); } catch (InterruptedException e) { break; }
            JSONObject rd = evalBody(p, "return window.TW&&TW.unifiedAiRead?TW.unifiedAiRead():null", 5500);
            Object v = rd.opt("v");
            if (v instanceof JSONObject) {
                String txt = ((JSONObject) v).optString("latest", ((JSONObject) v).optString("text", ""));
                if (!txt.isEmpty()) return txt;
            } else if (v instanceof String && !((String) v).isEmpty()) {
                return (String) v;
            }
            JSONObject body = evalBody(p, "return (document.body&&document.body.innerText.slice(-8000))||''", 5500);
            String txt = extractAiAnswer(String.valueOf(body.opt("v")), prompt);
            if (!txt.isEmpty() && !txt.equals(last)) {
                last = txt;
                try { Thread.sleep(1100); } catch (InterruptedException e) { break; }
                JSONObject body2 = evalBody(p, "return (document.body&&document.body.innerText.slice(-8000))||''", 5500);
                String t2 = extractAiAnswer(String.valueOf(body2.opt("v")), prompt);
                return t2.isEmpty() ? txt : t2;
            }
        }
        return last;
    }

    /** Runs JS (function body, use `return`) in the pane; supports Promises. */
    private static JSONObject evalBody(Pane p, String body, long timeoutMs) {
        return evalBody(p, body, timeoutMs, false);
    }

    /**
     * @param sandbox when true, the page's TWNative bridge object is hidden while the
     *                snippet runs, so submitted JS cannot forge bridge callbacks or
     *                events. The bridge is restored afterwards.
     */
    private static JSONObject evalBody(Pane p, String body, long timeoutMs, boolean sandbox) {
        try {
            WebView w = p.wv;
            if (w == null) return err("webview not ready");
            String id = App.newId();
            App.pending.put(id, new LinkedBlockingQueue<>(1));
            String js = "(function(){var __id='" + id + "';"
                + "function __s(o){try{TWNative.__cb(__id,JSON.stringify(o))}catch(e){TWNative.__cb(__id,'{\"ok\":false,\"error\":\"serialize: '+String(e)+'\"}')}};"
                + "try{"
                + (sandbox
                    ? "var __tw=TWNative;window.TWNative=undefined;"
                      + "try{var r=(function(){" + body + "\n})();}finally{window.TWNative=__tw;}"
                    : "var r=(function(){" + body + "\n})();")
                + "if(r&&typeof r.then==='function'){r.then(function(v){__s({ok:true,v:v===undefined?null:v})},function(e){__s({ok:false,error:String(e)})})}"
                + "else{__s({ok:true,v:r===undefined?null:r})}}catch(e){__s({ok:false,error:String(e)})}})();";
            App.main.post(() -> w.evaluateJavascript(js, null));
            String res = App.await(id, timeoutMs);
            if (res == null) return err("timeout after " + timeoutMs + "ms");
            return new JSONObject(res);
        } catch (Exception e) { return err(String.valueOf(e)); }
    }

    private static JSONObject pageMetrics(Pane p) throws Exception {
        JSONObject r = evalBody(p, "var v=window.visualViewport;return {dpr:window.devicePixelRatio||1,iw:innerWidth,ih:innerHeight,ox:v?v.offsetLeft:0,oy:v?v.offsetTop:0,scale:v?v.scale:1}", 6000);
        if (!r.optBoolean("ok") || r.isNull("v")) throw new IllegalStateException("page metrics failed: " + r);
        return r.getJSONObject("v");
    }

    private static int[] viewLoc(Pane p) {
        final int[] loc = new int[2];
        final CountDownLatch l = new CountDownLatch(1);
        App.main.post(() -> {
            if (p.wv != null) p.wv.getLocationOnScreen(loc);
            l.countDown();
        });
        try { l.await(5, TimeUnit.SECONDS); } catch (InterruptedException ignored) { }
        return loc;
    }

    /**
     * Targets: {selector} | {cx,cy} CSS px | {x,y,space:"css"} | {x,y} screen px (default)
     * | {wx,wy} pane-relative physical px. Returns absolute screen px.
     */
    private static float[] resolvePoint(Pane p, JSONObject b) throws Exception {
        int[] loc = viewLoc(p);
        if (b.has("selector")) {
            JSONObject r = evalBody(p, "return TW.center(" + JSONObject.quote(b.getString("selector")) + ")", 8000);
            if (!r.optBoolean("ok") || r.isNull("v")) return null;
            JSONObject v = r.getJSONObject("v");
            double dpr = v.optDouble("dpr", 2), scale = v.optDouble("scale", 1);
            double ox = v.optDouble("ox", 0), oy = v.optDouble("oy", 0);
            float px = (float) ((v.getDouble("x") - ox) * scale * dpr) + loc[0];
            float py = (float) ((v.getDouble("y") - oy) * scale * dpr) + loc[1];
            return new float[]{ px, py };
        }
        boolean css = b.has("cx") || "css".equals(b.optString("space"));
        if (b.has("x") || b.has("cx")) {
            double x = b.has("cx") ? b.getDouble("cx") : b.getDouble("x");
            double y = b.has("cy") ? b.getDouble("cy") : b.getDouble("y");
            if (css) {
                JSONObject m = pageMetrics(p);
                double k = m.getDouble("dpr") * m.getDouble("scale");
                return new float[]{ (float) ((x - m.getDouble("ox")) * k) + loc[0], (float) ((y - m.getDouble("oy")) * k) + loc[1] };
            }
            return new float[]{ (float) x, (float) y };
        }
        if (b.has("wx")) return new float[]{ (float) b.getDouble("wx") + loc[0], (float) b.getDouble("wy") + loc[1] };
        return null;
    }

    private static JSONObject syntheticTap(Pane p, JSONObject b) throws Exception {
        if (b.has("selector")) return evalBody(p, "return TW.click(" + JSONObject.quote(b.getString("selector")) + ")", 8000);
        double cx, cy;
        if (b.has("cx")) { cx = b.getDouble("cx"); cy = b.getDouble("cy"); }
        else if ("css".equals(b.optString("space"))) { cx = b.getDouble("x"); cy = b.getDouble("y"); }
        else {
            JSONObject m = pageMetrics(p);
            double k = m.getDouble("dpr") * m.getDouble("scale");
            cx = b.getDouble("wx") / k + m.getDouble("ox");
            cy = b.getDouble("wy") / k + m.getDouble("oy");
        }
        return evalBody(p, "return TW.tapCss(" + cx + "," + cy + ")", 8000);
    }

    /** True only if an ACTION_DOWN actually reached the app window near (x,y) after t0. */
    private static boolean waitLanded(long t0, float x, float y, long timeoutMs) {
        long end = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < end) {
            if (App.lastTouchTime >= t0) {
                float dx = App.lastTouchX - x, dy = App.lastTouchY - y;
                return dx * dx + dy * dy <= 40f * 40f;
            }
            try { Thread.sleep(25); } catch (InterruptedException e) { return false; }
        }
        return false;
    }

    private static int[] screenSize() {
        try {
            android.view.Display d = ((android.view.WindowManager) App.activity.getSystemService(Context.WINDOW_SERVICE)).getDefaultDisplay();
            android.graphics.Point pt = new android.graphics.Point();
            d.getRealSize(pt);
            return new int[]{ pt.x, pt.y };
        } catch (Exception e) {
            android.util.DisplayMetrics dm = android.content.res.Resources.getSystem().getDisplayMetrics();
            return new int[]{ dm.widthPixels, dm.heightPixels };
        }
    }

    private static JSONObject boundsErr(float x, float y) throws Exception {
        int[] s = screenSize();
        if (x < 0 || y < 0 || x > s[0] || y > s[1])
            return err("point outside screen").put("x", x).put("y", y)
                .put("screen", new JSONObject().put("w", s[0]).put("h", s[1]))
                .put("hint", "no conversion is applied to {x,y}; use {selector} or {cx,cy} and let the app do the math");
        return null;
    }

    private static boolean a11yTap(float x, float y) { return AgentA11y.ready() && AgentA11y.instance.tap(x, y); }
    private static boolean a11yLong(float x, float y, long d) { return AgentA11y.ready() && AgentA11y.instance.longPress(x, y, d); }
    private static boolean a11ySwipe(float x1, float y1, float x2, float y2, long d) { return AgentA11y.ready() && AgentA11y.instance.swipe(x1, y1, x2, y2, d); }
    private static boolean a11yType(String t) { return AgentA11y.ready() && AgentA11y.instance.typeText(t); }

    private static byte[] screenshot(View v, int width, int quality) {
        if (v == null) return null;
        final AtomicReference<byte[]> ref = new AtomicReference<>();
        final CountDownLatch l = new CountDownLatch(1);
        App.main.post(() -> {
            try {
                int vw = v.getWidth(), vh = v.getHeight();
                if (vw <= 0 || vh <= 0) { l.countDown(); return; }
                float sc = Math.min(1f, width / (float) vw);
                Bitmap bmp = Bitmap.createBitmap(Math.round(vw * sc), Math.round(vh * sc), Bitmap.Config.ARGB_8888);
                Canvas c = new Canvas(bmp);
                c.scale(sc, sc);
                v.draw(c);
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                bmp.compress(Bitmap.CompressFormat.JPEG, quality, bos);
                bmp.recycle();
                ref.set(bos.toByteArray());
            } catch (Throwable ignored) { }
            l.countDown();
        });
        try { l.await(10, TimeUnit.SECONDS); } catch (InterruptedException ignored) { }
        return ref.get();
    }

    /** End-to-end touch test inside the app: force 1m, REAL-tap 15m by selector, compare aria state. */
    private static JSONObject selftest(Pane p) throws Exception {
        JSONObject trace = new JSONObject();
        int[] loc = viewLoc(p), scr = screenSize();
        trace.put("pane", p.name).put("a11y", AgentA11y.ready());
        trace.put("screen", new JSONObject().put("w", scr[0]).put("h", scr[1]));
        trace.put("view", new JSONObject().put("x", loc[0]).put("y", loc[1]));
        trace.put("metrics", pageMetrics(p));

        String findJs =
            "var bs=TW.all('button,[role=radio],[role=tab],[role=menuitemradio]');"
            + "function find(t){for(var i=0;i<bs.length;i++){var b=bs[i];if(b.getBoundingClientRect().width>0&&(b.innerText||'').trim()===t)return b}return null}"
            + "var b1=find('1m'),b15=find('15m');"
            + "if(!b1||!b15)return {found:false,candidates:bs.length};"
            + "TW.click(b1);"
            + "return {found:true,s1:TW.selOf(b1),s15:TW.selOf(b15)}";
        JSONObject r0 = evalBody(p, findJs, 10000);
        trace.put("find", r0);
        JSONObject v = r0.optJSONObject("v");
        if (v == null || !v.optBoolean("found"))
            return ok().put("trace", trace).put("verdict", "interval buttons not found — open the chart page first");
        String s1 = v.getString("s1"), s15 = v.getString("s15");
        String readJs = "function st(s){var b=document.querySelector(s);return b?{ariaChecked:b.getAttribute('aria-checked'),ariaPressed:b.getAttribute('aria-pressed'),cls:(b.className||'').toString().slice(0,120)}:null}"
            + "return {b1:st(" + JSONObject.quote(s1) + "),b15:st(" + JSONObject.quote(s15) + ")}";
        Thread.sleep(600);
        trace.put("before", evalBody(p, readJs, 8000).opt("v"));

        if (AgentA11y.ready()) {
            float[] pt = resolvePoint(p, new JSONObject().put("selector", s15));
            if (pt == null) trace.put("tap", "resolve failed");
            else {
                JSONObject bo = boundsErr(pt[0], pt[1]);
                if (bo != null) trace.put("tap", bo);
                else {
                    long t0 = System.currentTimeMillis();
                    boolean done = a11yTap(pt[0], pt[1]);
                    boolean landed = done && waitLanded(t0, pt[0], pt[1], 800);
                    trace.put("tap", new JSONObject().put("x", pt[0]).put("y", pt[1]).put("dispatched", done).put("landed", landed));
                }
            }
        } else trace.put("tap", "a11y OFF — enable TV Agent Touch Bridge in Accessibility settings");

        Thread.sleep(700);
        JSONObject after = evalBody(p, readJs, 8000).optJSONObject("v");
        trace.put("after", after);
        boolean works = false;
        if (after != null) {
            JSONObject a15 = after.optJSONObject("b15");
            if (a15 != null) {
                String cls = a15.optString("cls").toLowerCase();
                works = "true".equals(a15.optString("ariaChecked")) || cls.contains("active") || cls.contains("selected");
            }
        }
        return ok().put("trace", trace).put("verdict", works
            ? "REAL TAP WORKS end-to-end — the bridge is fine; any failure elsewhere is client-side coordinate math"
            : "real tap did NOT change state — check trace.tap.landed: false=gesture never reached the window, true=WebView received touch but page ignored it");
    }

    private static JSONObject help() throws Exception {
        JSONObject api = new JSONObject();
        api.put("PANES", "top=TradingView, bottom=exchange. EVERY page endpoint accepts pane:'top'|'bottom' (default top). Divider is human-draggable; agent sets it via /config split. In browser mode pane:'top' means the active tab.");
        api.put("AUTH", "every route except /ping and /pair needs the token: header 'X-TV-Token: <t>' or '?t=<t>'. Wrong/missing = 401. Host must be 127.0.0.1/localhost and Origin (if sent) must be loopback — a rebinding or cross-site request gets 403 before auth is even checked.");
        api.put("EVAL AUTH", "/eval and /batch are PRIVILEGED: they need BOTH tokens — 'X-TV-Token' AND 'X-TV-Eval-Token' (or ?e=). The second token comes from the same /pair call. Leaking the main token alone can NOT run JavaScript in a page.");
        api.put("GET /pair", "hands out the token, ONLY inside a 60s window the USER opens from app menu → «اجازهٔ اتصال ایجنت» (or the notification button). The window is one-shot: this call consumes it. Repeat = pairing_closed. Returns {token, eval_token, port}. Max 10 attempts/minute (429 after that).");
        api.put("GET /ping", "liveness, no token: port + mode + a11y + whether a pairing window is open. URLs are NOT exposed pre-auth.");
        api.put("GET /state", "both panes url/title/readyState + split/layout/focus/a11y");
        api.put("GET /metrics?pane=", "exact coordinate mapping: page{dpr,iw,ih,ox,oy,scale} + view{x,y,w,h}");
        api.put("POST /goto", "{url,pane?} navigate (bottomUrl persists)");
        api.put("POST /eval", "{js,pane?,timeout?} js is a function BODY (use return). Promises awaited. Returns {ok,v}. SANDBOXED: 'TWNative', 'getClass', 'Class.forName', 'java.', 'Packages.', '__proto__' and 'constructor.constructor' are rejected, and the page's native bridge object is hidden while the snippet runs.");
        api.put("POST /readable", "{limit?,pane?} clean article text {title,url,byline,text,chars,blocks,truncated,node} — text-density scoring, chrome/cookie/ads stripped");
        api.put("POST /backbone", "{depth?<=12,nodes?<=900,pane?} indented landmark/container tree with geometry + own text");
        api.put("POST /links", "{limit?<=500,pane?} {count,links:[{text,href,visible,sel}]}");
        api.put("POST /tables", "{index?(=-1 all),limit?<=400,pane?} {found,tables:[{i,caption,rows:[[cell]],rowCount,cellCount,sel}]}");
        api.put("POST /collect", "{scrolls?<=20,amount?<=3000,selector?,pane?} scroll-and-gather unique content blocks (dedup by selector+text); auto-detects the dominant repeated container when selector is omitted; stops early at page bottom");
        api.put("POST /find", "{text,limit?,pane?} find visible elements by text — returns selectors + rects");
        api.put("POST /tap", "{selector}|{cx,cy}|{x,y,space:'css'}|{x,y} screen|{wx,wy} pane px + {pane?,fallback?,pause?,mode:'synthetic'?}. landed:true = real ACTION_DOWN reached the window");
        api.put("POST /longpress", "same targets as /tap + {duration?}");
        api.put("POST /swipe", "{x1,y1,x2,y2,duration?,space?,pane?}");
        api.put("POST /pinch", "{x,y,factor,duration?} screen px; factor>1 zoom in (a11y required)");
        api.put("POST /zoom", "{factor,pane?} WebView page zoom (e.g. 1.25 / 0.8)");
        api.put("POST /viewport", "{width:0..2560,pane?} rewrite the layout viewport (0 = mobile); persists as desktopWidth");
        api.put("POST /type", "{text,selector?,pane?} real input when a11y ON");
        api.put("POST /key", "{name,pane?} BACK|HOME|RECENTS|NOTIFICATIONS or DOM key (Enter, Escape, ...)");
        api.put("POST /scroll", "{dx?,dy?}|{selector} + {pane?}");
        api.put("GET /screenshot?pane=top|bottom|all&w=720&q=70", "JPEG (add &json=1 for base64 JSON)");
        api.put("GET /pdf?pane=&pages=&pageWidth=", "real PDF via android.graphics.pdf.PdfDocument. pages 1..6 (scrolls between pages, then restores scroll). pageWidth 595=A4 portrait, 842=landscape. Returns {mime,size,pages,b64}");
        api.put("GET /elements?limit=150&pane=", "visible interactive elements {sel,text,tag,role,x,y,w,h} CSS px");
        api.put("GET /text | /dom", "{selector?,limit?,pane?} visible text / outerHTML slice");
        api.put("GET|POST /console", "{clear?,limit?<=500,filter?} ring of console.log/info/warn/error + window.onerror + unhandled rejections, per level. This is the runtime-error channel: check it after every page action.");
        api.put("GET /cookies?url=", "cookie string for url (session inspection)");
        api.put("POST /setcookie", "{name,value,url?,domain?,path?,secure?,httpOnly?=true,expires?} sets via CookieManager+flush. The value is NEVER echoed back (attrs only).");
        api.put("POST /clear", "{cache?:true,cookies?:false,pane?}");
        api.put("POST /batch", "{steps:[{op:'goto',url:...},{op:'sleep',ms:500},{op:'tap',selector:...,pane:'bottom'},...]} — sequential, human-paced, one round-trip. Max 50 steps");
        api.put("GET|POST /tabs", "browser mode: list tabs; POST {action:'new'|'activate'|'close'|'pin'|'unpin'|'duplicate'|'reopen'|'closeUnpinned', url?, id?, incognito?}. In browser mode pane:'top' = active tab");
        api.put("GET|POST /history", "list (newest first); POST {clear:true}");
        api.put("GET|POST /bookmarks", "list; POST {url,title?,delete?}");
        api.put("POST /pagefind", "{text} highlight matches in page; {next:1|-1} navigate; {clear:true}");
        api.put("GET /events", "navigations / real touch downs / agent injections ('touch x,y', 'nav …')");
        api.put("GET /netlog?clear=1&filter=&only_failures=", "{netlog:[failures], reqs:[every intercepted request]} — status 0 = DNS/TLS/CORS/filtered");
        api.put("GET|POST /diag?url=&method=", "native probe FROM THE APP PROCESS: DNS ms, IPs, TCP+TLS+HTTP ms, status, CORS header — isolates VPN/filtering vs WebView issues");
        api.put("POST /back | /forward | /reload", "{pane?} history controls");
        api.put("GET|POST /selftest", "{pane?} end-to-end REAL touch test on TradingView intervals — run this first");
        api.put("POST /probe", "{wait:ms} last real touch report (finger-tap during wait)");
        api.put("POST /ua", "{mode:'desktop'|'mobile'|'ios'|'bot'}|{value:'<full UA>'},pane?} spoof the user agent (banks reject the stock WebView UA). Pass reload:true to reload after.");
        api.put("POST /scrollTo", "{selector}|{top:true}|{bottom:true}|{y:<px>},pane?} ABSOLUTE scroll — /scroll is relative only");
        api.put("GET|POST /dialog", "GET lists pending JS dialogs {type:alert|confirm|prompt,message}; POST {action:'accept'|'dismiss', text?} answers the oldest one. Without this a page alert hangs forever.");
        api.put("GET|POST /httpauth", "GET lists pending HTTP auth challenges {host,realm}; POST {user,pass} answers the oldest one (no user = cancel)");
        api.put("POST /translate", "{url?,to?='fa',pane?,navigate?=true} keyless page translation via Google's translate.goog proxy (falls back to the translate.google.com frame). {original:true} goes back to the untranslated page.");
        api.put("POST /translate/text", "{text,to?} translate a snippet IN THE APP (no CORS) — returns {text,engine}. Engines: gtx then MyMemory, both keyless. {only_url:true} returns the translate.google.com URL instead.");
        api.put("POST /translate/page", "{to?,blocks?<=80,pane?} full-page translation WITHOUT the Google proxy: each visible block is translated in the app and written back into the DOM. Returns {blocks,translated,failed,applied}. Reload to restore the original.");
        api.put("GET /fingerprint", "{ua,jsEnabled,dpr,innerWidth,innerHeight,cookieCount,lang,mode,textZoom,url} — what the page can see about itself");
        api.put("POST /clear", "{cache?:true,cookies?:false,storage?:false,history?:false,pane?} storage=true really wipes WebStorage + WebViewDatabase, not just cache");
        api.put("GET /favicon?pane=", "PNG favicon of the current page, fetched from the page's own origin (add json=1 for base64)");
        api.put("GET|POST /downloads", "list DownloadManager jobs or POST {action:'enqueue'|'remove', url?, id?, title?, format?}");
        api.put("POST /readmode", "{on?:true,fontSize?:12-32} reading mode — replaces the page with a clean single-column article view; {on:false} restores it");
        api.put("POST /media", "video/audio elements on the page with their subtitle tracks {count,media:[{src,duration,tracks:[{kind,lang,cues,text}]}]}");
        api.put("GET /uitree?limit=", "accessibility tree of the current window (needs the a11y service): what a human SEES, even for canvas/native dialogs");
        api.put("POST /mcp", "MCP JSON-RPC 2.0 endpoint (same token). methods: initialize, tools/list, tools/call (54+ tools including tv_tg, tv_insta, tv_cache, tv_soul, tv_transfer, tv_stealth)");
        api.put("GET|POST /cache", "{op?:'status|deltaSync|clear|config', channel?:'ig|tg|all'} Persistent Web Shell Cache & Delta Refresh");
        api.put("GET /stream?t=", "SSE stream of page events — hold it open instead of polling /events");
        api.put("GET|POST /soul", "read/patch Soul customization (barPosition, autoHideBars, toolbarButtons, menuOrder, hiddenMenuItems, gestures, floatingEnabled/Side/Action, speedDialCols/Bg/Wallpaper, webFont, darkContrast, blockedSelectors) + actions {toggleToolbar,moveToolbar,toggleMenu,moveMenu,addSelector,removeSelector,reset}");
        api.put("GET|POST /aihub", "filter/manage AI catalog & custom sites: {query,filter,limit} or action:'addCustom'|'updateCustom'|'deleteCustom'|'toggleFav'|'toggleEnabled'|'move'|'sync'|'open' (target:'tab'|'split')");
        api.put("GET|POST /inject", "read/set global customCss, customJs, and per-host {host,siteCss} applied to WebViews");
        api.put("GET|POST /scripts", "manage Tampermonkey/Via style host-matched userscripts: {action:'list'|'add'|'toggle'|'delete', id?, name?, match?, code?}");
        api.put("GET|POST /tts", "Read Aloud & Hands-Free Auto-Scroll: {action:'speak'|'stop'|'readPage'|'autoScroll'|'status', text?, rate?, speed?}");
        api.put("GET|POST /perf", "performance telemetry (lastPageLoadMs, heapUsedMb, turboMode, liteMode, lowRamDevice, privacyGuard) and {shred:true}");
        api.put("GET|POST /notes", "shared scratchpad notes: {action:'list'|'upsert'|'delete', id?, title?, body?, tags?}");
        api.put("GET|POST /files", "sandboxed workspace file hub: {action:'list'|'read'|'write'|'delete', name?, content?}");
        api.put("GET|POST /readlater", "offline Read-Later pocket queue: {action:'list'|'saveCurrent'|'add'|'read'|'delete', id?, url?, title?, text?}");
        api.put("GET|POST /rss", "native RSS/Atom feed reader: {action:'list'|'add'|'delete'|'fetch', id?, url?, title?, limit?}");
        api.put("GET|POST /monitor", "page change watcher: {action:'list'|'add'|'delete'|'check', id?, name?, url?, keyword?, intervalMin?}");
        api.put("GET|POST /clipboard", "read clipboard or POST {text} to copy to Android clipboard");
        api.put("GET|POST /notify", "post notification {title?,message,askDecision?:bool} with Approve/Deny buttons, or GET approval decisions");
        api.put("GET|POST /network", "set DNS-over-HTTPS {dohProvider:'off'|'cloudflare'|'google'|'quad9'}, custom headers {addHeader,value|removeHeader}, or {resolveHost}");
        api.put("POST /webapp", "{title,url} pin a URL as a home-screen Android WebApp shortcut");
        api.put("GET|POST /recipes", "Site-to-API recipes: {action:'list'|'upsert'|'delete'|'run', name?, url?, selector?, format?:'json'|'markdown'|'csv'|'ndjson', ttlSec?}");
        api.put("GET|POST /xhr", "captured XHR/fetch requests + ready cURL commands (?clear=1 to reset)");
        api.put("GET|POST /context", "DOM element contextual inspector: {action:'inspect'|'pick'|'lastPicked'|'highlight'|'hideSelector', cx?, cy?, text?, selector?}");
        api.put("GET|POST /snippets", "Prompt Snippets Bank: {action:'list'|'upsert'|'delete'|'expand', name?, template?}");
        api.put("GET|POST /presets", "Split-screen pair presets: {action:'list'|'add'|'delete'|'apply', id?, name?, topUrl?, bottomUrl?}");
        api.put("GET|POST /ai", "Unified AI chat adapter: {action:'ask'|'read'|'broadcast', prompt?, pane?, submit?}");
        api.put("GET /cli", "returns ready-to-run zero-dependency Python3 tvagent CLI bound to port 28765");
        api.put("GET|POST /stealth", "read or update Anti-Bot Stealth Engine settings (cleanMobileUa, hideWebdriver, hideTw, earlyInject, stripXrw, challengeSafe, humanJitter, humanSwipe)");
        api.put("GET|POST /transfer", "Turbo Multi-Thread Range Downloader: POST {url,filename?,threads?} or {action:'pause'|'resume'|'cancel'|'remove', id} or {config}");
        api.put("GET|POST /upload", "list/stage upload files or multipart upload POST {targetUrl, file|base64|text, fieldName?, stripExif?}");
        api.put("GET|POST /popup", "inspect or control OAuth/window.open popup WebView {op:'status'|'eval'|'click'|'type'|'close'}");
        api.put("POST /a11y", "semantic AccessibilityNodeInfo action {query, by?:'text'|'desc'|'viewId', action?:'click'|'longclick'|'type'|'focus', input?}");
        api.put("GET|POST /macro", "manage & run multi-step browser/agent Macros {action:'list'|'upsert'|'delete'|'run', id?, name?, steps?}");
        api.put("GET|POST /session", "encrypted Session Vault {action:'list'|'save'|'restore'|'delete', id?, name?, url?}");
        api.put("GET|POST /tg", "Native Telegram Hub (Bot API + TDLib probe) {op:'status'|'verify'|'sync'|'send'|'addChat'|'config', chatId?, text?, botToken?}");
        api.put("GET|POST /insta", "Instagram Lite app-shell control {open?:bool, tab?:'feed'|'explore'|'reels'|'dm'|'saved', cleanFeed?, noAutoplay?, dataSaver?}");
        api.put("GET /mcp_config", "returns copy-ready MCP JSON server config & CLI command");
        api.put("GET|POST /backup", "GET exports full settings+Soul+AIHub+bookmarks JSON; POST {action:'import',data} restores");
        api.put("GET|POST /sniffer", "list detected page streams; POST {action:'rescan'|'clear'|'download', url?, index?, title?, format?}");
        api.put("GET /snapshot", "single-call snapshot of tabs, config, Soul, AI Hub, Stealth, Transfer, Macros, Sessions, Notes & RSS counts");
        api.put("GET|POST /config", "{split?:0.15-0.85, layout?:'single'|'split', swap?:true, sleepBottom?:bool, autoFreezeSec?:0-3600, focus?:'top'|'bottom', topUrl?, bottomUrl?, desktop?:bool, desktopWidth?:800-2560, blockTrackers?, blockImages?, turboMode?:bool, liteMode?:bool, headlessLite?:bool, privacyGuard?:bool, webDebug?, mode?, language?, engine?, homepage?, textZoom?, themeMode?:'auto'|'dark'|'light', maxKeepAlive?:2-12, cleanUrls?:bool, thirdPartyCookies?:bool, darkPage?:bool, whitelistAdd?, whitelistRemove?, bridge?}");
        JSONObject o = ok();
        o.put("name", "TV Agent Bridge");
        o.put("version", App.VERSION);
        o.put("a11y", AgentA11y.ready());
        o.put("auth", new JSONObject()
            .put("scheme", "X-TV-Token header or ?t= query")
            .put("token_required", true)
            .put("pairing", "app menu → «اجازهٔ اتصال ایجنت» (or notification) opens a one-shot 60s window; then GET /pair")
            .put("exempt", new JSONArray().put("/ping").put("/pair")));
        o.put("hint", "In-page library window.TW: click/type/text/elements/find/wait/waitGone/center/press/intoView/tapCss/selOf/setViewport/setDark + readable/backbone/links/tables/collect. Use /eval for anything else. Bridge master switch: app menu / notification button / POST /config {bridge:false}. When disabled every request returns 503.");
        o.put("example", new JSONObject()
            .put("op", "batch")
            .put("steps", new JSONArray()
                .put(new JSONObject().put("op", "goto").put("pane", "bottom").put("url", "https://exchange.example"))
                .put(new JSONObject().put("op", "sleep").put("ms", 2500))
                .put(new JSONObject().put("op", "find").put("pane", "bottom").put("text", "ورود"))
                .put(new JSONObject().put("op", "tap").put("pane", "top").put("selector", "[data-name=save-load-menu]"))));
        o.put("api", api);
        return o;
    }
}