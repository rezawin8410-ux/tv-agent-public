package app.tvagent;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** Global app state shared between the Activity, the HTTP bridge, Native AI Hub and the JS bridge. */
public class App extends Application {
    public static volatile Context ctx;
    public static volatile MainActivity activity;
    public static volatile Handler main;
    public static volatile int port = 8765;

    public static volatile Pane top, bottom;
    public static volatile String focus = "top";
    public static volatile float split = 0.55f;   // fraction of pane area given to top
    public static volatile boolean single = false;

    /** "split" = dual-pane workspace, "browser" = multi-tab browser, "aihub" = native AI Hub. */
    public static volatile String mode = "browser";
    public static final java.util.ArrayList<Tab> tabs = new java.util.ArrayList<>();
    public static final ArrayDeque<Tab> closedTabs = new ArrayDeque<>();
    public static volatile int activeTab = -1;
    public static int tabSeq = 1;
    public static final java.util.ArrayList<String[]> bookmarks = new java.util.ArrayList<>(); // {url,title}
    public static final ArrayDeque<String[]> history = new ArrayDeque<>();                     // {url,title,time}
    public static final java.util.ArrayList<String[]> detectedMedia = new java.util.ArrayList<>(); // {title,url,format,quality}
    public static volatile String engine = "google";
    public static volatile String homepage = "";
    public static volatile int textZoom = 100;
    public static volatile String themeMode = "dark"; // auto | dark | light
    public static volatile int maxKeepAlive = 5;
    public static volatile boolean thirdPartyCookies = true;
    public static volatile boolean cleanUrls = true;
    public static volatile String customCss = "";
    public static volatile String customJs = "";
    public static final HashMap<String, String> siteCustomCss = new HashMap<>();
    public static final HashSet<String> shieldWhitelist = new HashSet<>();
    public static volatile int blockedTotal = 0;

    /** Target language for page translation (ISO-639-1). */
    public static volatile String translateLang = "fa";
    /** Original URL before the page was replaced by its translation. */
    public static volatile String translateOrigin = "";

    public static volatile boolean blockTrackers = true;
    public static volatile boolean blockImages = false;
    public static volatile int desktopWidth = 1280;
    /** Master switch for the HTTP agent bridge (app menu / notification / config). */
    public static volatile boolean bridgeEnabled = true;
    /** External agent access scope: "readonly" | "standard" | "full" (UI-editable). */
    public static volatile String agentScope = "full";

    public static volatile String bridgeToken = "";
    public static volatile String evalToken = "";
    public static volatile long pairUntil = 0;

    /** Pending JS dialogs (alert/confirm/prompt) awaiting a human or an agent answer. */
    public static final java.util.ArrayList<Dialog> pendingDialogs = new java.util.ArrayList<>();
    /** Pending HTTP auth challenges: {host, realm, handler}. */
    public static final java.util.ArrayList<AuthChallenge> pendingAuth = new java.util.ArrayList<>();
    /** Credentials handed to onReceivedHttpAuthRequest (empty = no answer yet). */
    public static volatile String httpAuthUser = "", httpAuthPass = "";

    public static class Dialog {
        public String type;      // alert | confirm | prompt
        public String message;
        public String defaultValue = "";
        public Object handler;    // android.webkit.JsResult / JsPromptResult
        public long createdAt = System.currentTimeMillis();
    }

    public static class AuthChallenge {
        public String host, realm;
        public Object handler;    // android.webkit.HttpAuthHandler
        public long createdAt = System.currentTimeMillis();
    }

    /** WebView remote debugging (chrome://inspect). Off unless the user turns it on. */
    public static volatile boolean webDebug = false;
    public static volatile boolean bgBridge = false;

    public static SharedPreferences prefs;

    /** Console ring (level,msg) fed by agent.js hooks — served by GET /console. */
    public static final ArrayDeque<String[]> consoleLog = new ArrayDeque<>();
    /** ALL intercepted network requests (not only failures) — served by GET /netlog. */
    public static final ArrayDeque<String> reqs = new ArrayDeque<>();

    public static void con(String level, String msg) {
        synchronized (consoleLog) {
            consoleLog.addLast(new String[]{ String.valueOf(System.currentTimeMillis()), level, msg });
            while (consoleLog.size() > 300) consoleLog.removeFirst();
        }
    }

    public static void req(String s) {
        synchronized (reqs) {
            reqs.addLast(System.currentTimeMillis() + " " + s);
            while (reqs.size() > 300) reqs.removeFirst();
        }
    }

    public static String newToken() {
        byte[] b = new byte[16];
        try { java.security.SecureRandom.getInstanceStrong().nextBytes(b); }
        catch (Exception e) { new java.security.SecureRandom().nextBytes(b); }
        StringBuilder s = new StringBuilder();
        for (byte x : b) s.append(String.format("%02x", x));
        return s.toString();
    }

    public static boolean pairingOpen() { return System.currentTimeMillis() < pairUntil; }

    public static boolean authorized(String token) {
        return bridgeToken != null && !bridgeToken.isEmpty() && bridgeToken.equals(token);
    }

    public static boolean authorizedEval(String token) {
        return evalToken != null && !evalToken.isEmpty() && evalToken.equals(token);
    }

    public static void openPairing() {
        pairUntil = System.currentTimeMillis() + 60_000;
        if (bridgeToken == null || bridgeToken.isEmpty()) {
            bridgeToken = newToken();
            prefs.edit().putString("bridgeToken", bridgeToken).apply();
        }
        if (evalToken == null || evalToken.isEmpty()) {
            evalToken = newToken();
            prefs.edit().putString("evalToken", evalToken).apply();
        }
        event("pairing window open 60s");
        try { Endpoint.publish(); } catch (Exception ignored) { }
    }

    public static volatile float lastTouchX = -1, lastTouchY = -1;
    public static volatile long lastTouchTime = 0;
    public static volatile String selectionText = "";

    public static final ConcurrentHashMap<String, LinkedBlockingQueue<String>> pending = new ConcurrentHashMap<>();
    private static final AtomicInteger seq = new AtomicInteger();
    public static final ArrayDeque<String> events = new ArrayDeque<>();
    public static final ArrayDeque<String> netlog = new ArrayDeque<>();

    public static void net(String s) {
        synchronized (netlog) {
            netlog.addLast(System.currentTimeMillis() + " " + s);
            while (netlog.size() > 200) netlog.removeFirst();
        }
    }

    @Override public void onCreate() {
        super.onCreate();
        ctx = this;
        main = new Handler(Looper.getMainLooper());
        prefs = getSharedPreferences("tv", MODE_PRIVATE);
        blockTrackers = prefs.getBoolean("trackers", true);
        blockImages = prefs.getBoolean("images", false);
        bridgeEnabled = prefs.getBoolean("bridgeOn", true);
        desktopWidth = prefs.getInt("dwidth", 1280);
        split = prefs.getFloat("split", 0.55f);
        single = prefs.getBoolean("single", false);
        webDebug = prefs.getBoolean("webDebug", false);
        bridgeToken = prefs.getString("bridgeToken", "");
        if (bridgeToken.isEmpty()) {
            bridgeToken = newToken();
            prefs.edit().putString("bridgeToken", bridgeToken).apply();
        }
        evalToken = prefs.getString("evalToken", "");
        if (evalToken.isEmpty()) {
            evalToken = newToken();
            prefs.edit().putString("evalToken", evalToken).apply();
        }
        Store.load();
        Theme.applyTheme(this);
        AiHub.init(this);
        BridgeServer.start(this);
    }

    public static Pane pane(String name) {
        if ("browser".equals(mode) || "aihub".equals(mode)) return browserPane;
        if ("bottom".equals(name) && bottom != null) return bottom;
        return top;
    }
    public static Pane focused() { return pane(focus); }

    public static final Pane browserPane = new Pane("top", "", false);

    public static Tab tab(int id) {
        synchronized (tabs) { for (Tab t : tabs) if (t.id == id) return t; }
        return null;
    }
    public static Tab activeTab() { return tab(activeTab); }

    public static String newId() { return "cb" + seq.incrementAndGet(); }

    public static String await(String id, long timeoutMs) throws InterruptedException {
        LinkedBlockingQueue<String> q = pending.get(id);
        if (q == null) return null;
        try { return q.poll(timeoutMs, TimeUnit.MILLISECONDS); }
        finally { pending.remove(id); }
    }

    public static void deliver(String id, String json) {
        LinkedBlockingQueue<String> q = pending.get(id);
        if (q != null) q.offer(json);
    }

    public static void event(String s) {
        synchronized (events) {
            events.addLast(System.currentTimeMillis() + " " + s);
            while (events.size() > 100) events.removeFirst();
        }
    }
}