package app.tvagent;

import android.app.ActivityManager;
import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** Global app state shared between the Activity, the HTTP bridge, Native AI Hub and the JS bridge. */
public class App extends Application {
    /** Advertised by /ping and /help. Keep in sync with android:versionName. */
    public static final String VERSION = "5.1";
    public static volatile Context ctx;
    public static volatile MainActivity activity;
    public static volatile Handler main;
    public static final int FIXED_PORT = 28765;
    public static volatile int port = FIXED_PORT;

    public static volatile Pane top, bottom;
    public static volatile String focus = "top";
    public static volatile float split = 0.55f;   // fraction of pane area given to top
    public static volatile boolean single = false;

    /** "split" = dual-pane workspace, "browser" = multi-tab browser, "aihub" = native AI Hub, "telegram" = Telegraph TG, "instagram" = Instander IG. */
    public static volatile String mode = "browser";
    public static volatile boolean netCapOn = false;
    public static volatile boolean instaCleanFeed = true;
    public static volatile boolean instaNoAutoplay = true;
    public static volatile boolean instaDataSaver = true;
    public static volatile boolean instaGhostMode = true;
    public static volatile boolean instaStoryNoSeen = true;
    public static volatile boolean instaDmNoSeen = true;
    public static volatile boolean instaHideTyping = true;
    public static volatile boolean instaFullscreen = true;
    public static volatile boolean instaCopyHelper = true;
    public static volatile boolean instaHdDp = true;
    public static volatile boolean instaDevOptions = false;
    public static volatile boolean instaShellCache = true;
    public static volatile String instaMediaQuality = "auto";      // auto | ultra_low | low | medium | high
    public static volatile String instaVideoQuality = "480p";      // 240p | 480p | 720p | 1080p
    public static volatile String instaPhotoQuality = "medium";    // low | medium | original
    public static volatile String instaVideoPreload = "metadata";  // none | metadata | auto
    public static volatile boolean instaThumbFirst = true;
    public static volatile boolean instaPauseOffscreen = true;
    public static volatile String instaActiveTab = "feed";

    public static void applyInstaQualityPreset(String preset) {
        if (preset == null) return;
        instaMediaQuality = preset;
        if ("ultra_low".equals(preset)) {
            instaVideoQuality = "240p";
            instaPhotoQuality = "low";
            instaVideoPreload = "none";
            instaThumbFirst = true;
            instaNoAutoplay = true;
            instaDataSaver = true;
        } else if ("low".equals(preset)) {
            instaVideoQuality = "480p";
            instaPhotoQuality = "low";
            instaVideoPreload = "metadata";
            instaThumbFirst = true;
            instaNoAutoplay = true;
            instaDataSaver = true;
        } else if ("medium".equals(preset)) {
            instaVideoQuality = "720p";
            instaPhotoQuality = "medium";
            instaVideoPreload = "metadata";
            instaThumbFirst = false;
            instaDataSaver = false;
        } else if ("high".equals(preset)) {
            instaVideoQuality = "1080p";
            instaPhotoQuality = "original";
            instaVideoPreload = "auto";
            instaThumbFirst = false;
            instaNoAutoplay = false;
            instaDataSaver = false;
        } else {
            instaMediaQuality = "auto";
            if (lowRamDevice || liteMode) {
                instaVideoQuality = "480p";
                instaPhotoQuality = "low";
                instaVideoPreload = "none";
                instaThumbFirst = true;
                instaNoAutoplay = true;
                instaDataSaver = true;
            } else {
                instaVideoQuality = "720p";
                instaPhotoQuality = "medium";
                instaVideoPreload = "metadata";
                instaThumbFirst = false;
                instaNoAutoplay = true;
                instaDataSaver = true;
            }
        }
    }

    public static int instaTargetImageMaxWidth() {
        if ("low".equals(instaPhotoQuality)) return 360;
        if ("medium".equals(instaPhotoQuality)) return 720;
        return 2160;
    }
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
    public static volatile boolean turboMode = true;
    public static volatile boolean privacyGuard = true;
    public static volatile boolean liteMode = false;
    public static volatile boolean headlessLite = true;
    public static volatile boolean lowRamDevice = false;
    public static volatile String customCss = "";
    public static volatile String customJs = "";
    public static final HashMap<String, String> siteCustomCss = new HashMap<>();
    public static final HashSet<String> shieldWhitelist = new HashSet<>();
    public static volatile int blockedTotal = 0;
    public static volatile long lastPageLoadMs = 0;

    public static class UserScript {
        public String id;
        public String name;
        public String match;
        public String code;
        public boolean enabled;
        public UserScript(String id, String name, String match, String code, boolean enabled) {
            this.id = id;
            this.name = name;
            this.match = match;
            this.code = code;
            this.enabled = enabled;
        }
    }
    public static final java.util.ArrayList<UserScript> userScripts = new java.util.ArrayList<>();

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
    /** Always-on background agent service: true by default so agent works even when UI is closed. */
    public static volatile boolean bgBridge = true;
    /** Once paired once, Endpoint & /pair stay trusted across launches until user rotates tokens. */
    public static volatile boolean bridgePaired = false;

    public static SharedPreferences prefs;

    /** Console ring (level,msg) fed by agent.js hooks — served by GET /console. */
    public static final ArrayDeque<String[]> consoleLog = new ArrayDeque<>();
    /** Lock-free intercepted network requests — served by GET /netlog. */
    public static final ConcurrentLinkedDeque<String> reqs = new ConcurrentLinkedDeque<>();

    public static volatile int autoFreezeSec = 180; // Auto-sleep inactive split pane after N seconds (0=off)
    public static volatile String lastContextJson = "{}";
    /** Per-URL persistent highlighted text snippets. */
    public static final HashMap<String, java.util.ArrayList<String>> pageHighlights = new HashMap<>();
    /** Captured live XHR/fetch requests -> cURL & API conversion buffer. */
    public static final ArrayDeque<String> xhrCaptures = new ArrayDeque<>();

    public static void capXhr(String json) {
        if (json == null || json.isEmpty()) return;
        synchronized (xhrCaptures) {
            xhrCaptures.addLast(System.currentTimeMillis() + "|" + json);
            while (xhrCaptures.size() > 60) xhrCaptures.removeFirst();
        }
    }

    public static void con(String level, String msg) {
        synchronized (consoleLog) {
            consoleLog.addLast(new String[]{ String.valueOf(System.currentTimeMillis()), level, msg });
            while (consoleLog.size() > 300) consoleLog.removeFirst();
        }
    }

    /** Per-request logging. Off by default: a page like TradingView issues hundreds
     *  of requests and the string churn + lock was measurable on a 1.8 GB device.
     *  Turn it on with POST /config {"netlog":true} when you actually need it. */
    public static volatile boolean netlogOn = false;

    public static void req(String s) {
        if (!netlogOn) return;
        reqs.addLast(System.currentTimeMillis() + " " + s);
        if (reqs.size() > 320) {
            while (reqs.size() > 300) reqs.pollFirst();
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

    public static void markPairedPermanent() {
        bridgePaired = true;
        if (prefs != null) prefs.edit().putBoolean("bridgePaired", true).apply();
        try { Endpoint.publish(); } catch (Exception ignored) { }
        if (ctx != null) BridgeService.refresh(ctx);
        event("bridge paired permanently");
    }

    public static void rotateBridgeTokens() {
        bridgeToken = newToken();
        evalToken = newToken();
        bridgePaired = false;
        pairUntil = 0;
        if (prefs != null) {
            prefs.edit().putString("bridgeToken", bridgeToken)
                    .putString("evalToken", evalToken)
                    .putBoolean("bridgePaired", false).apply();
        }
        try { Endpoint.publish(); } catch (Exception ignored) { }
        if (ctx != null) BridgeService.refresh(ctx);
        event("bridge tokens rotated");
    }

    public static String buildLiteJs() {
        if (!liteMode) return "";
        return "(function(){try{"
            + "var st=document.getElementById('__tv_lite_css')||document.createElement('style');"
            + "st.id='__tv_lite_css';"
            + "st.textContent='*{animation:none!important;transition:none!important;scroll-behavior:auto!important}'+"
            + "'@font-face{font-family:\"__disabled\";src:local(\"Arial\")}';"
            + "(document.head||document.documentElement).appendChild(st);"
            + "document.querySelectorAll('video[autoplay],audio[autoplay]').forEach(function(m){m.pause();m.removeAttribute('autoplay');});"
            + "}catch(e){}})();";
    }

    private static final Object headlessJsBridge = new Object() {
        @JavascriptInterface public void __cb(String id, String json) { deliver(id, json); }
        @JavascriptInterface public void event(String json) {
            if (json == null) return;
            if (json.startsWith("NETFAIL")) { net(json); return; }
            if (json.startsWith("NETCAP ")) { capXhr(json.substring(7)); return; }
            if (json.startsWith("PICKED ")) { lastContextJson = json.substring(7); App.event("element picked"); return; }
            if (json.startsWith("CONSOLE ")) {
                int sp = json.indexOf(' ', 8);
                con(sp < 0 ? "log" : json.substring(8, sp), sp < 0 ? "" : json.substring(sp + 1));
                return;
            }
            App.event(json);
        }
    };

    /**
     * Ensures a usable WebView exists on the target pane EVEN when MainActivity is closed,
     * so external agents retain 24/7 headless WebView automation capabilities.
     */
    public static synchronized WebView ensureAgentWebView(final Pane target) {
        if (target == null || ctx == null) return null;
        if (target.wv != null) return target.wv;
        if (top != null && target == browserPane && top.wv != null) {
            target.wv = top.wv;
            return target.wv;
        }
        final CountDownLatch l = new CountDownLatch(1);
        main.post(() -> {
            try {
                if (target.wv == null) {
                    WebView w = new WebView(ctx);
                    WebSettings s = w.getSettings();
                    s.setJavaScriptEnabled(true);
                    s.setDomStorageEnabled(true);
                    s.setDatabaseEnabled(true);
                    s.setLoadWithOverviewMode(true);
                    s.setUseWideViewPort(true);
                    s.setCacheMode(WebSettings.LOAD_DEFAULT);
                    s.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
                    s.setTextZoom(textZoom);
                    if (headlessLite || blockImages) s.setLoadsImagesAutomatically(false);
                    CookieManager.getInstance().setAcceptCookie(true);
                    CookieManager.getInstance().setAcceptThirdPartyCookies(w, thirdPartyCookies);
                    w.addJavascriptInterface(headlessJsBridge, "TWNative");
                    w.setWebViewClient(new WebViewClient() {
                        @Override public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest req) {
                            String host = req.getUrl().getHost();
                            if (host != null && blockTrackers && !shieldWhitelist.contains(host)) {
                                String low = host.toLowerCase(java.util.Locale.US);
                                if (low.contains("doubleclick") || low.contains("googlesyndication")
                                        || low.contains("google-analytics") || low.contains("googletagmanager")
                                        || low.contains("criteo") || low.contains("taboola") || low.contains("outbrain")) {
                                    blockedTotal++;
                                    return new WebResourceResponse("text/plain", "utf-8", new ByteArrayInputStream(new byte[0]));
                                }
                            }
                            return null;
                        }
                        @Override public void onPageFinished(WebView view, String url) {
                            target.lastUrl = url;
                            lastPageLoadMs = Math.max(1L, System.currentTimeMillis());
                            try {
                                String agentJs = AiHub.readAssetText(ctx, "agent.js");
                                StringBuilder js = new StringBuilder(agentJs);
                                if (privacyGuard) {
                                    js.append("\n(function(){try{if(!navigator.globalPrivacyControl)Object.defineProperty(navigator,'globalPrivacyControl',{get:function(){return true}});if(navigator.doNotTrack!=='1')Object.defineProperty(navigator,'doNotTrack',{get:function(){return '1'}});}catch(e){}})();");
                                }
                                String liteJs = buildLiteJs();
                                if (!liteJs.isEmpty()) js.append('\n').append(liteJs);
                                String host = "";
                                try { host = Uri.parse(url).getHost(); } catch (Exception ignored) { }
                                String us = AiHub.buildMatchingUserScriptsJs(host);
                                if (!us.isEmpty()) js.append('\n').append(us);
                                view.evaluateJavascript(js.toString(), null);
                            } catch (Exception ignored) { }
                            event("headless nav " + url);
                        }
                    });
                    target.wv = w;
                    if (target.lastUrl != null && !target.lastUrl.isEmpty() && target.lastUrl.startsWith("http")) {
                        w.loadUrl(target.lastUrl);
                    }
                    event("headless webview initialized for " + target.name);
                }
            } catch (Exception e) {
                event("headless webview err: " + e);
            }
            l.countDown();
        });
        try { l.await(6, TimeUnit.SECONDS); } catch (InterruptedException ignored) { }
        return target.wv;
    }

    public static void openPairing() {
        pairUntil = System.currentTimeMillis() + 120_000;
        if (bridgeToken == null || bridgeToken.isEmpty()) {
            bridgeToken = newToken();
            prefs.edit().putString("bridgeToken", bridgeToken).apply();
        }
        if (evalToken == null || evalToken.isEmpty()) {
            evalToken = newToken();
            prefs.edit().putString("evalToken", evalToken).apply();
        }
        event("pairing window open 120s");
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
        // Installed before anything else: a failure inside this method would
        // otherwise leave no trace we can reach from the device.
        try { CrashLog.install(this); } catch (Throwable ignored) { }
        ctx = this;
        main = new Handler(Looper.getMainLooper());
        prefs = getSharedPreferences("tv", MODE_PRIVATE);
        try {
            ActivityManager am = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
            if (am != null) {
                ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
                am.getMemoryInfo(mi);
                lowRamDevice = am.isLowRamDevice() || (mi.totalMem > 0 && mi.totalMem <= 2_600_000_000L);
            }
        } catch (Exception ignored) { }
        blockTrackers = prefs.getBoolean("trackers", true);
        blockImages = prefs.getBoolean("images", false);
        bridgeEnabled = prefs.getBoolean("bridgeOn", true);
        bgBridge = prefs.getBoolean("bgBridge", true);
        bridgePaired = prefs.getBoolean("bridgePaired", false);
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
        // Each live WebView costs ~40-80 MB; five of them on a 1.8 GB phone pushed
        // the device into swap and made everything unresponsive.
        if (lowRamDevice) {
            maxKeepAlive = Math.min(maxKeepAlive, 2);
            // LAYER_TYPE_HARDWARE on this GPU costs more than it saves: a
            // full-screen WebView in a hardware layer drops frames and eats VRAM.
            turboMode = false;
        }
        Store.load();
        StealthEngine.load(prefs);
        TransferEngine.load(this);
        TelegramHub.load(this);
        WebShellCache.ensureLoaded(this);
        ProTools.init(this);
        Theme.applyTheme(this);
        new Thread(() -> AiHub.init(App.this), "aihub-init").start();
        BridgeServer.start(this);
        if (bgBridge && bridgeEnabled) {
            try {
                Intent svc = new Intent(this, BridgeService.class);
                if (Build.VERSION.SDK_INT >= 26) startForegroundService(svc);
                else startService(svc);
            } catch (Exception ignored) { }
        }
    }

    @Override public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level < TRIM_MEMORY_RUNNING_LOW) return;
        try {
            synchronized (tabs) {
                for (Tab t : tabs) {
                    if (t.id == activeTab || t.wv == null) continue;
                    if (lowRamDevice || level >= TRIM_MEMORY_COMPLETE || !t.pinned) {
                        final WebView dead = t.wv;
                        t.wv = null;
                        main.post(() -> { try { dead.destroy(); } catch (Exception ignored) { } });
                    }
                }
            }
            if (browserPane.wv != null && activity == null && level >= TRIM_MEMORY_COMPLETE) {
                main.post(() -> { try { if (browserPane.wv != null) browserPane.wv.clearCache(false); } catch (Exception ignored) { } });
            }
        } catch (Exception ignored) { }
    }

    public static Pane pane(String name) {
        if ("popup".equals(name)) return popupPane;
        if ("tgweb".equals(name)) return tgWebPane;
        if ("instagram".equals(name) || "insta".equals(name)) return instaPane;
        if ("browser".equals(mode) || "aihub".equals(mode)) return browserPane;
        if ("telegram".equals(mode)) return "web".equals(TelegramHub.preferredMode) && tgWebPane.wv != null ? tgWebPane : browserPane;
        if ("instagram".equals(mode)) return instaPane;
        if ("bottom".equals(name) && bottom != null) return bottom;
        return top;
    }
    public static Pane focused() { return pane(focus); }

    public static final Pane browserPane = new Pane("top", "", false);
    public static final Pane popupPane = new Pane("popup", "", false);
    public static final Pane tgWebPane = new Pane("tgweb", "https://web.telegram.org/k/", false);
    public static final Pane instaPane = new Pane("instagram", "https://www.instagram.com/", false);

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