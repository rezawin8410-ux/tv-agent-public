package app.tvagent;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Iterator;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Async-offloaded JSON persistence for bookmarks, history, tabs, pro browser settings, Userscripts & AI Hub state. */
public class Store {
    private static final ExecutorService IO_EXEC = Executors.newSingleThreadExecutor();

    public static void saveBookmarks() {
        try {
            final JSONArray a = new JSONArray();
            synchronized (App.bookmarks) {
                for (String[] b : App.bookmarks) a.put(new JSONArray().put(b[0]).put(b[1]));
            }
            final String raw = a.toString();
            IO_EXEC.execute(() -> {
                try { App.prefs.edit().putString("bookmarks", raw).apply(); } catch (Exception ignored) { }
            });
        } catch (Exception ignored) { }
    }

    public static void saveHistory() {
        try {
            final JSONArray a = new JSONArray();
            synchronized (App.history) {
                for (String[] h : App.history) a.put(new JSONArray().put(h[0]).put(h[1]).put(h[2]));
            }
            final String raw = a.toString();
            IO_EXEC.execute(() -> {
                try { App.prefs.edit().putString("history", raw).apply(); } catch (Exception ignored) { }
            });
        } catch (Exception ignored) { }
    }

    public static void saveTabs() {
        try {
            final JSONArray a = new JSONArray();
            synchronized (App.tabs) {
                for (Tab t : App.tabs) {
                    a.put(new JSONObject().put("id", t.id).put("url", t.url).put("title", t.title)
                        .put("incognito", t.incognito).put("desktop", t.desktop).put("dark", t.dark)
                        .put("pinned", t.pinned).put("ai", t.aiServiceName == null ? "" : t.aiServiceName));
                }
            }
            final String raw = a.toString();
            final int at = App.activeTab;
            final int seq = App.tabSeq;
            IO_EXEC.execute(() -> {
                try {
                    App.prefs.edit().putString("tabs", raw).putInt("activeTab", at).putInt("tabSeq", seq).apply();
                } catch (Exception ignored) { }
            });
        } catch (Exception ignored) { }
    }

    public static void saveScripts() {
        try {
            final JSONArray a = new JSONArray();
            synchronized (App.userScripts) {
                for (App.UserScript s : App.userScripts) {
                    a.put(new JSONObject().put("id", s.id).put("name", s.name)
                            .put("match", s.match).put("code", s.code).put("enabled", s.enabled));
                }
            }
            final String raw = a.toString();
            IO_EXEC.execute(() -> {
                try { App.prefs.edit().putString("user_scripts", raw).apply(); } catch (Exception ignored) { }
            });
        } catch (Exception ignored) { }
    }

    public static void saveHighlights() {
        try {
            final JSONObject o = new JSONObject();
            synchronized (App.pageHighlights) {
                for (java.util.Map.Entry<String, java.util.ArrayList<String>> e : App.pageHighlights.entrySet()) {
                    o.put(e.getKey(), new JSONArray(e.getValue()));
                }
            }
            final String raw = o.toString();
            IO_EXEC.execute(() -> {
                try { App.prefs.edit().putString("pageHighlights", raw).apply(); } catch (Exception ignored) { }
            });
        } catch (Exception ignored) { }
    }

    public static void saveSettings() {
        try {
            final JSONArray wl = new JSONArray();
            synchronized (App.shieldWhitelist) {
                for (String h : App.shieldWhitelist) wl.put(h);
            }
            final JSONObject siteCss = new JSONObject();
            synchronized (App.siteCustomCss) {
                for (java.util.Map.Entry<String, String> e : App.siteCustomCss.entrySet()) {
                    siteCss.put(e.getKey(), e.getValue());
                }
            }
            final String wlRaw = wl.toString();
            final String scRaw = siteCss.toString();
            final String lang = L10n.lang, mode = App.mode, eng = App.engine, home = App.homepage;
            final String tlang = App.translateLang, th = App.themeMode, scope = App.agentScope;
            final String cCss = App.customCss, cJs = App.customJs;
            final int tz = App.textZoom, ka = App.maxKeepAlive, btCnt = App.blockedTotal;
            final boolean bTr = App.blockTrackers, bIm = App.blockImages, tp = App.thirdPartyCookies;
            final boolean cu = App.cleanUrls, tb = App.turboMode, pg = App.privacyGuard;
            final boolean lm = App.liteMode, hl = App.headlessLite;
            final boolean nc = App.netCapOn, icf = App.instaCleanFeed, ina = App.instaNoAutoplay, ids = App.instaDataSaver;
            final boolean igm = App.instaGhostMode, iss = App.instaStoryNoSeen, idm = App.instaDmNoSeen, iht = App.instaHideTyping;
            final boolean ifs = App.instaFullscreen, ich = App.instaCopyHelper, ihd = App.instaHdDp, idv = App.instaDevOptions, isc = App.instaShellCache;
            final String imq = App.instaMediaQuality, ivq = App.instaVideoQuality, ipq = App.instaPhotoQuality, ivp = App.instaVideoPreload;
            final boolean itf = App.instaThumbFirst, ipo = App.instaPauseOffscreen;
            final int afs = App.autoFreezeSec;
            IO_EXEC.execute(() -> {
                try {
                    android.content.SharedPreferences.Editor ed = App.prefs.edit()
                        .putString("lang", lang)
                        .putString("mode", mode)
                        .putString("engine", eng)
                        .putString("homepage", home)
                        .putInt("textZoom", tz)
                        .putString("translateLang", tlang)
                        .putBoolean("trackers", bTr)
                        .putBoolean("images", bIm)
                        .putString("themeMode", th)
                        .putInt("maxKeepAlive", ka)
                        .putBoolean("thirdPartyCookies", tp)
                        .putBoolean("cleanUrls", cu)
                        .putBoolean("turboMode", tb)
                        .putBoolean("privacyGuard", pg)
                        .putBoolean("liteMode", lm)
                        .putBoolean("headlessLite", hl)
                        .putBoolean("netCapOn", nc)
                        .putBoolean("instaCleanFeed", icf)
                        .putBoolean("instaNoAutoplay", ina)
                        .putBoolean("instaDataSaver", ids)
                        .putBoolean("instaGhostMode", igm)
                        .putBoolean("instaStoryNoSeen", iss)
                        .putBoolean("instaDmNoSeen", idm)
                        .putBoolean("instaHideTyping", iht)
                        .putBoolean("instaFullscreen", ifs)
                        .putBoolean("instaCopyHelper", ich)
                        .putBoolean("instaHdDp", ihd)
                        .putBoolean("instaDevOptions", idv)
                        .putBoolean("instaShellCache", isc)
                        .putString("instaMediaQuality", imq)
                        .putString("instaVideoQuality", ivq)
                        .putString("instaPhotoQuality", ipq)
                        .putString("instaVideoPreload", ivp)
                        .putBoolean("instaThumbFirst", itf)
                        .putBoolean("instaPauseOffscreen", ipo)
                        .putInt("autoFreezeSec", afs)
                        .putString("customCss", cCss)
                        .putString("customJs", cJs)
                        .putString("shieldWhitelist", wlRaw)
                        .putString("siteCustomCss", scRaw)
                        .putInt("blockedTotal", btCnt)
                        .putString("agentScope", scope);
                    StealthEngine.save(ed);
                    ed.apply();
                } catch (Exception ignored) { }
            });
            SoulEngine.save();
        } catch (Exception ignored) { }
    }

    public static void load() {
        try {
            L10n.lang = App.prefs.getString("lang", "fa");
            App.mode = App.prefs.getString("mode", "browser");
            App.engine = App.prefs.getString("engine", "google");
            App.homepage = App.prefs.getString("homepage", "");
            App.textZoom = App.prefs.getInt("textZoom", 100);
            App.translateLang = App.prefs.getString("translateLang", "fa");
            App.themeMode = App.prefs.getString("themeMode", "dark");
            App.maxKeepAlive = App.prefs.getInt("maxKeepAlive", App.lowRamDevice ? 2 : 5);
            App.thirdPartyCookies = App.prefs.getBoolean("thirdPartyCookies", true);
            App.cleanUrls = App.prefs.getBoolean("cleanUrls", true);
            App.turboMode = App.prefs.getBoolean("turboMode", true);
            App.privacyGuard = App.prefs.getBoolean("privacyGuard", true);
            App.liteMode = App.prefs.getBoolean("liteMode", App.lowRamDevice);
            App.headlessLite = App.prefs.getBoolean("headlessLite", true);
            App.netCapOn = App.prefs.getBoolean("netCapOn", false);
            App.instaCleanFeed = App.prefs.getBoolean("instaCleanFeed", true);
            App.instaNoAutoplay = App.prefs.getBoolean("instaNoAutoplay", true);
            App.instaDataSaver = App.prefs.getBoolean("instaDataSaver", true);
            App.instaGhostMode = App.prefs.getBoolean("instaGhostMode", true);
            App.instaStoryNoSeen = App.prefs.getBoolean("instaStoryNoSeen", true);
            App.instaDmNoSeen = App.prefs.getBoolean("instaDmNoSeen", true);
            App.instaHideTyping = App.prefs.getBoolean("instaHideTyping", true);
            App.instaFullscreen = App.prefs.getBoolean("instaFullscreen", true);
            App.instaCopyHelper = App.prefs.getBoolean("instaCopyHelper", true);
            App.instaHdDp = App.prefs.getBoolean("instaHdDp", true);
            App.instaDevOptions = App.prefs.getBoolean("instaDevOptions", false);
            App.instaShellCache = App.prefs.getBoolean("instaShellCache", true);
            App.instaMediaQuality = App.prefs.getString("instaMediaQuality", "auto");
            App.instaVideoQuality = App.prefs.getString("instaVideoQuality", App.lowRamDevice ? "480p" : "720p");
            App.instaPhotoQuality = App.prefs.getString("instaPhotoQuality", App.lowRamDevice ? "low" : "medium");
            App.instaVideoPreload = App.prefs.getString("instaVideoPreload", "metadata");
            App.instaThumbFirst = App.prefs.getBoolean("instaThumbFirst", true);
            App.instaPauseOffscreen = App.prefs.getBoolean("instaPauseOffscreen", true);
            App.autoFreezeSec = App.prefs.getInt("autoFreezeSec", App.lowRamDevice ? 120 : 180);
            App.customCss = App.prefs.getString("customCss", "");
            App.customJs = App.prefs.getString("customJs", "");
            App.blockedTotal = App.prefs.getInt("blockedTotal", 0);
            String scMode = App.prefs.getString("agentScope", "full");
            App.agentScope = ("readonly".equals(scMode) || "standard".equals(scMode)) ? scMode : "full";
            SoulEngine.load();
            StealthEngine.load(App.prefs);

            JSONArray wl = new JSONArray(App.prefs.getString("shieldWhitelist", "[]"));
            for (int i = 0; i < wl.length(); i++) App.shieldWhitelist.add(wl.getString(i));

            JSONObject sc = new JSONObject(App.prefs.getString("siteCustomCss", "{}"));
            Iterator<String> keys = sc.keys();
            while (keys.hasNext()) {
                String k = keys.next();
                App.siteCustomCss.put(k, sc.optString(k, ""));
            }
            JSONObject hlObj = new JSONObject(App.prefs.getString("pageHighlights", "{}"));
            Iterator<String> hkeys = hlObj.keys();
            synchronized (App.pageHighlights) {
                App.pageHighlights.clear();
                while (hkeys.hasNext()) {
                    String u = hkeys.next();
                    JSONArray arr = hlObj.optJSONArray(u);
                    if (arr == null) continue;
                    java.util.ArrayList<String> list = new java.util.ArrayList<>();
                    for (int hi = 0; hi < arr.length(); hi++) {
                        String txt = arr.optString(hi, "");
                        if (!txt.isEmpty()) list.add(txt);
                    }
                    if (!list.isEmpty()) App.pageHighlights.put(u, list);
                }
            }

            JSONArray us = new JSONArray(App.prefs.getString("user_scripts", "[]"));
            synchronized (App.userScripts) {
                App.userScripts.clear();
                for (int i = 0; i < us.length(); i++) {
                    JSONObject o = us.optJSONObject(i);
                    if (o == null) continue;
                    App.userScripts.add(new App.UserScript(
                            o.optString("id", "us_" + i),
                            o.optString("name", "Script"),
                            o.optString("match", "*"),
                            o.optString("code", ""),
                            o.optBoolean("enabled", true)));
                }
            }

            JSONArray bm = new JSONArray(App.prefs.getString("bookmarks", "[]"));
            for (int i = 0; i < bm.length(); i++) {
                JSONArray b = bm.getJSONArray(i);
                App.bookmarks.add(new String[]{ b.getString(0), b.getString(1) });
            }
            JSONArray hs = new JSONArray(App.prefs.getString("history", "[]"));
            for (int i = 0; i < hs.length(); i++) {
                JSONArray h = hs.getJSONArray(i);
                App.history.addLast(new String[]{ h.getString(0), h.getString(1), h.getString(2) });
            }
            JSONArray ts = new JSONArray(App.prefs.getString("tabs", "[]"));
            for (int i = 0; i < ts.length(); i++) {
                JSONObject o = ts.getJSONObject(i);
                Tab t = new Tab(o.getInt("id"));
                t.url = o.optString("url");
                t.title = o.optString("title");
                t.incognito = o.optBoolean("incognito");
                t.desktop = o.optBoolean("desktop");
                t.dark = o.optBoolean("dark");
                t.pinned = o.optBoolean("pinned", false);
                t.aiServiceName = o.optString("ai", "");
                App.tabs.add(t);
            }
            App.activeTab = App.prefs.getInt("activeTab", -1);
            App.tabSeq = App.prefs.getInt("tabSeq", 1);
        } catch (Exception ignored) { }
    }
}