package app.tvagent;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Iterator;

/** JSON persistence for bookmarks, history, tabs, pro browser settings and AI Hub state. */
public class Store {
    public static void saveBookmarks() {
        try {
            JSONArray a = new JSONArray();
            synchronized (App.bookmarks) {
                for (String[] b : App.bookmarks) a.put(new JSONArray().put(b[0]).put(b[1]));
            }
            App.prefs.edit().putString("bookmarks", a.toString()).apply();
        } catch (Exception ignored) { }
    }

    public static void saveHistory() {
        try {
            JSONArray a = new JSONArray();
            synchronized (App.history) {
                for (String[] h : App.history) a.put(new JSONArray().put(h[0]).put(h[1]).put(h[2]));
            }
            App.prefs.edit().putString("history", a.toString()).apply();
        } catch (Exception ignored) { }
    }

    public static void saveTabs() {
        try {
            JSONArray a = new JSONArray();
            synchronized (App.tabs) {
                for (Tab t : App.tabs) {
                    a.put(new JSONObject().put("id", t.id).put("url", t.url).put("title", t.title)
                        .put("incognito", t.incognito).put("desktop", t.desktop).put("dark", t.dark)
                        .put("pinned", t.pinned).put("ai", t.aiServiceName == null ? "" : t.aiServiceName));
                }
            }
            App.prefs.edit().putString("tabs", a.toString())
                    .putInt("activeTab", App.activeTab)
                    .putInt("tabSeq", App.tabSeq).apply();
        } catch (Exception ignored) { }
    }

    public static void saveSettings() {
        try {
            JSONArray wl = new JSONArray();
            synchronized (App.shieldWhitelist) {
                for (String h : App.shieldWhitelist) wl.put(h);
            }
            JSONObject siteCss = new JSONObject();
            synchronized (App.siteCustomCss) {
                for (java.util.Map.Entry<String, String> e : App.siteCustomCss.entrySet()) {
                    siteCss.put(e.getKey(), e.getValue());
                }
            }
            App.prefs.edit()
                .putString("lang", L10n.lang)
                .putString("mode", App.mode)
                .putString("engine", App.engine)
                .putString("homepage", App.homepage)
                .putInt("textZoom", App.textZoom)
                .putString("translateLang", App.translateLang)
                .putBoolean("trackers", App.blockTrackers)
                .putBoolean("images", App.blockImages)
                .putString("themeMode", App.themeMode)
                .putInt("maxKeepAlive", App.maxKeepAlive)
                .putBoolean("thirdPartyCookies", App.thirdPartyCookies)
                .putBoolean("cleanUrls", App.cleanUrls)
                .putString("customCss", App.customCss)
                .putString("customJs", App.customJs)
                .putString("shieldWhitelist", wl.toString())
                .putString("siteCustomCss", siteCss.toString())
                .putInt("blockedTotal", App.blockedTotal)
                .putString("agentScope", App.agentScope)
                .apply();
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
            App.maxKeepAlive = App.prefs.getInt("maxKeepAlive", 5);
            App.thirdPartyCookies = App.prefs.getBoolean("thirdPartyCookies", true);
            App.cleanUrls = App.prefs.getBoolean("cleanUrls", true);
            App.customCss = App.prefs.getString("customCss", "");
            App.customJs = App.prefs.getString("customJs", "");
            App.blockedTotal = App.prefs.getInt("blockedTotal", 0);
            String scMode = App.prefs.getString("agentScope", "full");
            App.agentScope = ("readonly".equals(scMode) || "standard".equals(scMode)) ? scMode : "full";
            SoulEngine.load();

            JSONArray wl = new JSONArray(App.prefs.getString("shieldWhitelist", "[]"));
            for (int i = 0; i < wl.length(); i++) App.shieldWhitelist.add(wl.getString(i));

            JSONObject sc = new JSONObject(App.prefs.getString("siteCustomCss", "{}"));
            Iterator<String> keys = sc.keys();
            while (keys.hasNext()) {
                String k = keys.next();
                App.siteCustomCss.put(k, sc.optString(k, ""));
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