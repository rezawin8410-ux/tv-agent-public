package app.tvagent;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import java.util.ArrayDeque;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** Global app state shared between the Activity, the HTTP bridge and the JS bridge. */
public class App extends Application {
    public static volatile Context ctx;
    public static volatile MainActivity activity;
    public static volatile Handler main;
    public static volatile int port = 8765;

    public static volatile Pane top, bottom;
    public static volatile String focus = "top";
    public static volatile float split = 0.55f;   // fraction of pane area given to top
    public static volatile boolean single = false;

    /** "split" = TradingView/exchange workspace, "browser" = full multi-tab browser. */
    public static volatile String mode = "split";
    public static final java.util.ArrayList<Tab> tabs = new java.util.ArrayList<>();
    public static volatile int activeTab = -1;
    public static int tabSeq = 1;
    public static final java.util.ArrayList<String[]> bookmarks = new java.util.ArrayList<>(); // {url,title}
    public static final ArrayDeque<String[]> history = new ArrayDeque<>();                     // {url,title,time}
    public static volatile String engine = "google";
    public static volatile String homepage = "";
    public static volatile int textZoom = 100;
    /** Target language for page translation (ISO-639-1). */
    public static volatile String translateLang = "fa";
    /** Original URL before the page was replaced by its translation. */
    public static volatile String translateOrigin = "";

    public static volatile boolean blockTrackers = true;
    public static volatile boolean blockImages = false;
    public static volatile int desktopWidth = 1280;
    /** Master switch for the HTTP agent bridge (app menu / notification / config). */
    public static volatile boolean bridgeEnabled = true;

    /**
     * Bridge authentication. Every route except /ping and /pair requires the token,
     * sent as header X-TV-Token or ?t= query. The token is handed out ONLY by /pair,
     * and /pair works only inside a 60s window the USER opens from the app UI
     * (menu / notification button). There is deliberately no HTTP way to open it.
     */
    public static volatile String bridgeToken = "";
    /**
     * Separate token for the privileged /eval and /batch routes. Holding the main
     * token must NOT be enough to run arbitrary JavaScript in a page, so /eval
     * demands BOTH the main token and this one.
     */
    public static volatile String evalToken = "";
    public static volatile long pairUntil = 0;

    /** Pending JS dialogs (alert/confirm/prompt) awaiting a human or an agent answer. */
    public static final java.util.ArrayList<Dialog> pendingDialogs = new java.util.ArrayList<>();
    /** Pending HTTP auth challenges: {host, realm, handler}. */
    public static final java.util.ArrayList<AuthChallenge> pendingAuth = new java.util.ArrayList<>();
    /** Credentials handed to onReceivedHttpAuthRequest (empty = no answer yet). */
    public static volatile String httpAuthUser = "", httpAuthPass = "";

    /**
     * A JS dialog waiting for an answer. We keep the WebChromeClient callback here so
     * the agent (or the user) can finish it later instead of the page hanging forever.
     */
    public static class Dialog {
        public String type;      // alert | confirm | prompt
        public String message;
        public String defaultValue = "";
        public Object handler;    // android.webkit.JsResult / JsPromptResult
        public long createdAt = System.currentTimeMillis();
    }

    /** A pending HTTP Basic/Digest challenge. */
    public static class AuthChallenge {
        public String host, realm;
        public Object handler;    // android.webkit.HttpAuthHandler
        public long createdAt = System.currentTimeMillis();
    }

    /** WebView remote debugging (chrome://inspect). Off unless the user turns it on. */
    public static volatile boolean webDebug = false;
    /**
     * Keep the HTTP bridge alive when the app is in the background. Needs a foreground
     * service, and Android 8+ forces a permanent notification on such services. Default OFF
     * so the status bar stays clean: the bridge simply lives as long as the app is open.
     */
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

    /** Privileged routes need the second token on top of the main one. */
    public static boolean authorizedEval(String token) {
        return evalToken != null && !evalToken.isEmpty() && evalToken.equals(token);
    }

    /** Opens the one-shot pairing window. Called from the UI only, never from HTTP. */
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
        // Publish the endpoint (port + tokens) so the on-device agent can find
        // the random port without the user copying it by hand.
        try { Endpoint.publish(); } catch (Exception ignored) { }
    }

    /** Ground-truth touch probe: last ACTION_DOWN that reached the app window (screen px). */
    public static volatile float lastTouchX = -1, lastTouchY = -1;
    public static volatile long lastTouchTime = 0;

    /** Text currently selected in the page (drives the selection action strip). */
    public static volatile String selectionText = "";

    /** Async JS results: id -> queue that receives one JSON string from TWNative.__cb. */
    public static final ConcurrentHashMap<String, LinkedBlockingQueue<String>> pending = new ConcurrentHashMap<>();
    private static final AtomicInteger seq = new AtomicInteger();

    /** Recent page events (console errors, navigations, touches) for GET /events. */
    public static final ArrayDeque<String> events = new ArrayDeque<>();

    /** Network failure log (XHR/fetch/WebView errors) for GET /netlog. */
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
        BridgeServer.start(this);
    }

    public static Pane pane(String name) {
        if ("browser".equals(mode)) return browserPane;
        if ("bottom".equals(name) && bottom != null) return bottom;
        return top;
    }
    public static Pane focused() { return pane(focus); }

    /** In browser mode this mirrors the active tab so all pane endpoints keep working. */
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