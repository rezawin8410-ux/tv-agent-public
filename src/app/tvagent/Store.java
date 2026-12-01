package app.tvagent;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Iterator;

/** JSON persistence for bookmarks, history, tabs and settings. */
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
                        .put("incognito", t.incognito).put("desktop", t.desktop).put("dark", t.dark));
                }
            }
            App.prefs.edit().putString("tabs", a.toString()).putInt("activeTab", App.activeTab).putInt("tabSeq", App.tabSeq).apply();
        } catch (Exception ignored) { }
    }

    public static void saveSettings() {
        App.prefs.edit()
            .putString("lang", L10n.lang)
            .putString("mode", App.mode)
            .putString("engine", App.engine)
            .putString("homepage", App.homepage)
            .putInt("textZoom", App.textZoom)
            .putString("translateLang", App.translateLang)
            .putBoolean("trackers", App.blockTrackers)
            .putBoolean("images", App.blockImages)
            .apply();
    }

    public static void load() {
        try {
            L10n.lang = App.prefs.getString("lang", "fa");
            App.mode = App.prefs.getString("mode", "split");
            App.engine = App.prefs.getString("engine", "google");
            App.homepage = App.prefs.getString("homepage", "");
            App.textZoom = App.prefs.getInt("textZoom", 100);
            App.translateLang = App.prefs.getString("translateLang", "fa");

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
                App.tabs.add(t);
            }
            App.activeTab = App.prefs.getInt("activeTab", -1);
            App.tabSeq = App.prefs.getInt("tabSeq", 1);
        } catch (Exception ignored) { }
    }
}