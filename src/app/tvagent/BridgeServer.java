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
            // Random port in a wide range: a fixed port is trivially probed by anything
            // that can reach loopback. The port is shown in the app UI and reported by /ping.
            int base = 20000 + (int) (Math.abs(new java.util.Random().nextInt() % 20000));
            for (int i = 0; i < 200; i++) {
                int p = base + i;
                if (p > 65535) p = 20000 + i;
                try { ss = new ServerSocket(p, 8, InetAddress.getByName("127.0.0.1")); App.port = p; break; }
                catch (Exception ignored) { }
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
                    || "/readmode".equals(r) || "/translate".equals(r) || "/translate/page".equals(r);
            boolean mutatingBody = ("/tabs".equals(r) && b.has("action"))
                    || ("/history".equals(r) && b.optBoolean("clear"))
                    || ("/bookmarks".equals(r) && b.has("url"))
                    || ("/config".equals(r) && b.length() > 0)
                    || ("/soul".equals(r) && b.length() > 0)
                    || ("/aihub".equals(r) && b.has("action"))
                    || ("/sniffer".equals(r) && b.has("action") && !"rescan".equals(b.optString("action")));
            if (mutatingRoute || mutatingBody) {
                return err("readonly_scope — switch agentScope to Standard or Full in app menu");
            }
        }
        switch (r) {
            case "/": case "/help": return help();
            case "/ping": return ok().put("port", App.port).put("mode", App.mode)
                    .put("a11y", AgentA11y.ready()).put("need_token", true)
                    .put("scope", App.agentScope).put("version", "4.5")
                    .put("pairing_window_open", App.pairingOpen())
                    .put("hint", "menu -> «اجازهٔ اتصال ایجنت», then GET /pair within 60s, then send X-TV-Token");
            case "/pair": {
                if (!App.pairingOpen()) {
                    return err("pairing_closed — in the app open menu -> «اجازهٔ اتصال ایجنت» (or the notification button), then retry /pair within 60 seconds");
                }
                App.pairUntil = 0; // one-shot: this call consumes the window
                // The endpoint file is written BEFORE the window closes so the
                // agent can read the tokens it just received.
                App.pairUntil = System.currentTimeMillis() + 5_000;
                Endpoint.publish();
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
                        .put("scope", App.agentScope)
                        .put("header", "X-TV-Token: " + App.bridgeToken)
                        .put("eval_token", App.evalToken).put("eval_header", "X-TV-Eval-Token: " + App.evalToken)
                        .put("mcp_config", mcpCfg)
                        .put("note", "/eval and /batch need BOTH tokens and scope=full");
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
                    synchronized (App.reqs) { App.reqs.clear(); }
                }
                String filt = lc(b.optString("filter", q.getOrDefault("filter", "")));
                boolean onlyFail = b.optBoolean("only_failures", false);
                JSONArray a = new JSONArray();
                synchronized (App.netlog) { for (String e : App.netlog) if (filt.isEmpty() || lc(e).contains(filt)) a.put(e); }
                JSONArray rq = new JSONArray();
                if (!onlyFail) {
                    synchronized (App.reqs) { for (String e : App.reqs) if (filt.isEmpty() || lc(e).contains(filt)) rq.put(e); }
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
                if (b.has("topUrl")) { String u = b.getString("topUrl"); App.main.post(() -> { Pane tp = App.pane("top"); if (tp.wv != null) tp.wv.loadUrl(u); }); }
                if (b.has("bottomUrl")) { String u = b.getString("bottomUrl"); App.prefs.edit().putString("bottomUrl", u).apply(); App.main.post(() -> { if (App.bottom != null) { App.bottom.sleeping = false; if (App.bottom.wv != null) App.bottom.wv.loadUrl(u); } }); }
                String tk = App.bridgeToken == null ? "" : App.bridgeToken;
                JSONArray wlArr = new JSONArray();
                synchronized (App.shieldWhitelist) { for (String wh : App.shieldWhitelist) wlArr.put(wh); }
                return ok().put("blockTrackers", App.blockTrackers).put("blockImages", App.blockImages)
                    .put("desktopWidth", App.desktopWidth).put("desktopTop", App.top.desktop).put("desktopBottom", App.bottom != null && App.bottom.desktop)
                    .put("split", App.split).put("layout", App.single ? "single" : "split").put("focus", App.focus)
                    .put("mode", App.mode).put("language", L10n.lang).put("engine", App.engine).put("homepage", App.homepage)
                    .put("textZoom", App.textZoom).put("themeMode", App.themeMode).put("maxKeepAlive", App.maxKeepAlive)
                    .put("cleanUrls", App.cleanUrls).put("thirdPartyCookies", App.thirdPartyCookies)
                    .put("shieldWhitelist", wlArr).put("agentScope", App.agentScope)
                    .put("bridge", App.bridgeEnabled).put("webDebug", App.webDebug)
                    .put("pairing_window_open", App.pairingOpen())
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
                    if (b.has("moveToolbar")) {
                        SoulEngine.moveToolbarButton(b.optString("moveToolbar", ""), b.optInt("delta", -1));
                        changed = true;
                    }
                    if (b.has("toggleMenu")) { SoulEngine.toggleHiddenMenuItem(b.optString("toggleMenu", "")); changed = true; }
                    if (b.has("moveMenu")) {
                        SoulEngine.moveMenuItem(b.optString("moveMenu", ""), b.optInt("delta", -1));
                        changed = true;
                    }
                    if (b.has("addSelector")) { SoulEngine.addBlockedSelector(b.optString("addSelector", "")); changed = true; }
                    if (b.has("removeSelector")) { SoulEngine.removeBlockedSelector(b.optString("removeSelector", "")); changed = true; }

                    JSONObject merged = SoulEngine.toJson();
                    String[] patchKeys = new String[]{
                        "barPosition", "autoHideBars", "toolbarButtons", "menuOrder", "hiddenMenuItems",
                        "gestureLeft", "gestureRight", "doubleTapBar", "floatingEnabled", "floatingSide",
                        "floatingAction", "speedDialCols", "speedDialBg", "speedDialWallpaper",
                        "showBookmarks", "showRecent", "showFeed", "webFont", "darkContrast", "blockedSelectors"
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
                    if (a == null || !a.enqueueMediaDownload(dlUrl, dlTitle, dlFmt)) return err("download enqueue failed");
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
                        .put("blockedTotal", App.blockedTotal).put("agentScope", App.agentScope);
                JSONObject aiSummary = new JSONObject()
                        .put("totalCatalog", AiHub.catalog.size())
                        .put("customCount", AiHub.customServices.size())
                        .put("favoritesCount", AiHub.favorites.size());
                return ok().put("mode", App.mode).put("split", App.split).put("single", App.single)
                        .put("focus", App.focus).put("a11y", AgentA11y.ready())
                        .put("activeTabId", App.activeTab).put("closedCount", App.closedTabs.size())
                        .put("tabs", tabsArr).put("config", cfg).put("soul", SoulEngine.toJson())
                        .put("aihub", aiSummary).put("mediaCount", mArr.length()).put("detectedMedia", mArr);
            }
        }
        return execPane(r, q, b);
    }

    private static WebView currentWeb() {
        if ("browser".equals(App.mode)) { Tab t = App.activeTab(); return t != null ? t.wv : null; }
        return App.focused() != null ? App.focused().wv : null;
    }

    private static JSONObject execPane(String r, Map<String, String> q, JSONObject b) throws Exception {
        Pane p = App.pane(b.optString("pane", q.getOrDefault("pane", "top")));
        WebView w = p.wv;
        if (r.equals("/state")) {
            JSONObject o = ok().put("a11y", AgentA11y.ready()).put("port", App.port).put("mode", App.mode)
                .put("split", App.split).put("layout", App.single ? "single" : "split").put("focus", App.focus)
                .put("bottomSleeping", App.bottom != null && App.bottom.sleeping);
            o.put("top", evalBody(App.pane("top"), "return {url:location.href,title:document.title,ready:document.readyState}", 8000).opt("v"));
            if ("split".equals(App.mode) && !App.single && App.bottom != null && !App.bottom.sleeping)
                o.put("bottom", evalBody(App.bottom, "return {url:location.href,title:document.title,ready:document.readyState}", 8000).opt("v"));
            return o;
        }
        if (w == null) return err("webview not ready");
        switch (r) {
            case "/goto": {
                String url = b.getString("url");
                p.sleeping = false;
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
                // What the DownloadManager actually holds right now.
                JSONArray arr = new JSONArray();
                try {
                    android.app.DownloadManager dm = (android.app.DownloadManager) App.ctx.getSystemService(Context.DOWNLOAD_SERVICE);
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
                return ok().put("downloads", arr).put("count", arr.length());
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
                final CountDownLatch l = new CountDownLatch(1);
                App.main.post(() -> { ck.set(CookieManager.getInstance().getCookie(p.lastUrl == null ? "" : p.lastUrl)); l.countDown(); });
                l.await(5, TimeUnit.SECONDS);
                return ok().put("pane", p.name)
                        .put("ua", w.getSettings().getUserAgentString())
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
        api.put("GET /downloads", "what the DownloadManager holds right now: [{id,title,url,status,downloaded,total}]");
        api.put("POST /readmode", "{on?:true,fontSize?:12-32} reading mode — replaces the page with a clean single-column article view; {on:false} restores it");
        api.put("POST /media", "video/audio elements on the page with their subtitle tracks {count,media:[{src,duration,tracks:[{kind,lang,cues,text}]}]}");
        api.put("GET /uitree?limit=", "accessibility tree of the current window (needs the a11y service): what a human SEES, even for canvas/native dialogs");
        api.put("POST /mcp", "MCP JSON-RPC 2.0 endpoint (same token). methods: initialize, tools/list, tools/call (33 tools: tv_snapshot, tv_tabs, tv_config, tv_soul, tv_aihub, tv_sniffer, tv_inject, tv_backup, ...)");
        api.put("GET /stream?t=", "SSE stream of page events — hold it open instead of polling /events");
        api.put("GET|POST /soul", "read/patch Soul customization (barPosition, autoHideBars, toolbarButtons, menuOrder, hiddenMenuItems, gestures, floatingEnabled/Side/Action, speedDialCols/Bg/Wallpaper, webFont, darkContrast, blockedSelectors) + actions {toggleToolbar,moveToolbar,toggleMenu,moveMenu,addSelector,removeSelector,reset}");
        api.put("GET|POST /aihub", "filter/manage AI catalog & custom sites: {query,filter,limit} or action:'addCustom'|'updateCustom'|'deleteCustom'|'toggleFav'|'toggleEnabled'|'move'|'sync'|'open' (target:'tab'|'split')");
        api.put("GET|POST /inject", "read/set global customCss, customJs, and per-host {host,siteCss} applied to WebViews");
        api.put("GET|POST /backup", "GET exports full settings+Soul+AIHub+bookmarks JSON; POST {action:'import',data} restores");
        api.put("GET|POST /sniffer", "list detected page streams; POST {action:'rescan'|'clear'|'download', url?, index?, title?, format?}");
        api.put("GET /snapshot", "single-call snapshot of tabs, config, Soul, AI Hub counts, and detected media");
        api.put("GET|POST /config", "{split?:0.15-0.85, layout?:'single'|'split', swap?:true, sleepBottom?:bool, focus?:'top'|'bottom', topUrl?, bottomUrl?, desktop?:bool, desktopWidth?:800-2560, blockTrackers?, blockImages?, webDebug?, mode?, language?, engine?, homepage?, textZoom?, themeMode?:'auto'|'dark'|'light', maxKeepAlive?:2-12, cleanUrls?:bool, thirdPartyCookies?:bool, darkPage?:bool, whitelistAdd?, whitelistRemove?, bridge?}");
        JSONObject o = ok();
        o.put("name", "TV Agent Bridge");
        o.put("version", 5);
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