package app.tvagent;

import android.content.Context;
import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Native AI Hub catalog & utilities integrated directly into TV Agent.
 * Replaces the separate 19MB Compose module with a lightweight Java engine supporting:
 * - 165+ AI services from bundled/cloud ais.json
 * - Manual "+ Add Custom AI / Website" creation, editing & removal
 * - Favorites, reordering, enable/disable, and multi-criteria filtering
 * - Tracking parameter stripping, custom CSS/JS injection, and JSON backup/restore
 */
public class AiHub {
    public static final String CLOUD_AIS_URL = "https://silentcoderhere.github.io/aihub-config-data/ais.json";

    public static class Service {
        public String id;
        public String name;
        public String url;
        public String category;
        public String pricing;
        public String privacy;
        public boolean loginRequired;
        public String bestFor = "";
        public boolean custom;
        public int accentColor;
    }

    public static final ArrayList<Service> catalog = new ArrayList<>();
    public static final ArrayList<Service> customServices = new ArrayList<>();
    public static final LinkedHashSet<String> favorites = new LinkedHashSet<>();
    public static final HashSet<String> disabled = new HashSet<>();
    public static final ArrayList<String> order = new ArrayList<>();

    private static final int[] PALETTE = new int[]{
        0xFF0A84FF, 0xFF30D158, 0xFFBF5AF2, 0xFFFF9F0A,
        0xFF64D2FF, 0xFFFF375F, 0xFF5E5CE6, 0xFF32ADE6
    };

    public static int colorFromName(String name) {
        if (name == null || name.isEmpty()) return PALETTE[0];
        int h = Math.abs(name.hashCode());
        return PALETTE[h % PALETTE.length];
    }

    public static synchronized void init(Context ctx) {
        loadPrefs();
        loadCatalog(ctx);
    }

    private static void loadPrefs() {
        favorites.clear();
        disabled.clear();
        order.clear();
        customServices.clear();
        if (App.prefs == null) return;
        try {
            JSONArray fav = new JSONArray(App.prefs.getString("ai_favorites", "[]"));
            for (int i = 0; i < fav.length(); i++) favorites.add(fav.getString(i));
        } catch (Exception ignored) { }
        try {
            JSONArray dis = new JSONArray(App.prefs.getString("ai_disabled", "[]"));
            for (int i = 0; i < dis.length(); i++) disabled.add(dis.getString(i));
        } catch (Exception ignored) { }
        try {
            JSONArray ord = new JSONArray(App.prefs.getString("ai_order", "[]"));
            for (int i = 0; i < ord.length(); i++) order.add(ord.getString(i));
        } catch (Exception ignored) { }
        try {
            JSONArray cus = new JSONArray(App.prefs.getString("ai_custom", "[]"));
            for (int i = 0; i < cus.length(); i++) {
                JSONObject o = cus.optJSONObject(i);
                if (o == null) continue;
                Service s = new Service();
                s.id = o.optString("id", "custom_" + i);
                s.name = o.optString("name", "Custom AI");
                s.url = o.optString("url", "");
                s.category = o.optString("category", "custom");
                s.pricing = o.optString("pricing", "custom");
                s.privacy = o.optString("privacy", "user");
                s.loginRequired = o.optBoolean("loginRequired", false);
                s.bestFor = o.optString("bestFor", "");
                s.custom = true;
                s.accentColor = o.optInt("color", colorFromName(s.name));
                if (!s.url.isEmpty()) customServices.add(s);
            }
        } catch (Exception ignored) { }
    }

    public static synchronized void savePrefs() {
        if (App.prefs == null) return;
        try {
            JSONArray fav = new JSONArray();
            for (String f : favorites) fav.put(f);
            JSONArray dis = new JSONArray();
            for (String d : disabled) dis.put(d);
            JSONArray ord = new JSONArray();
            for (String o : order) ord.put(o);
            JSONArray cus = new JSONArray();
            for (Service s : customServices) {
                JSONObject o = new JSONObject();
                o.put("id", s.id);
                o.put("name", s.name);
                o.put("url", s.url);
                o.put("category", s.category);
                o.put("pricing", s.pricing);
                o.put("privacy", s.privacy);
                o.put("loginRequired", s.loginRequired);
                o.put("bestFor", s.bestFor);
                o.put("color", s.accentColor);
                cus.put(o);
            }
            App.prefs.edit()
                    .putString("ai_favorites", fav.toString())
                    .putString("ai_disabled", dis.toString())
                    .putString("ai_order", ord.toString())
                    .putString("ai_custom", cus.toString())
                    .apply();
        } catch (Exception ignored) { }
    }

    public static synchronized void loadCatalog(Context ctx) {
        catalog.clear();
        String jsonStr = null;
        try {
            File cloudFile = new File(ctx.getFilesDir(), "ais_cloud.json");
            if (cloudFile.exists() && cloudFile.length() > 100) {
                jsonStr = readStream(new FileInputStream(cloudFile));
            }
        } catch (Exception ignored) { }
        if (jsonStr == null) {
            try {
                jsonStr = readStream(ctx.getAssets().open("ais.json"));
            } catch (Exception ignored) { }
        }
        if (jsonStr == null || jsonStr.isEmpty()) return;
        try {
            JSONObject root = new JSONObject(jsonStr);
            Iterator<String> cats = root.keys();
            while (cats.hasNext()) {
                String cat = cats.next();
                JSONArray arr = root.optJSONArray(cat);
                if (arr == null) continue;
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject item = arr.optJSONObject(i);
                    if (item == null) continue;
                    Service s = new Service();
                    s.name = item.optString("name", "");
                    s.url = item.optString("website", "");
                    if (s.name.isEmpty() || s.url.isEmpty()) continue;
                    s.id = "cat_" + s.name.toLowerCase(Locale.US).replaceAll("[^a-z0-9]+", "_");
                    s.category = cat;
                    s.pricing = item.optString("pricing", "freemium");
                    s.privacy = item.optString("privacy", "standard");
                    s.loginRequired = item.optBoolean("login_required", false);
                    JSONArray bf = item.optJSONArray("best_for");
                    if (bf != null && bf.length() > 0) {
                        StringBuilder sb = new StringBuilder();
                        for (int j = 0; j < bf.length(); j++) {
                            if (j > 0) sb.append(", ");
                            sb.append(bf.optString(j));
                        }
                        s.bestFor = sb.toString();
                    }
                    s.custom = false;
                    s.accentColor = colorFromName(s.name);
                    catalog.add(s);
                }
            }
        } catch (Exception ignored) { }
    }

    /** Returns combined list (custom sites + built-in catalog), ordered by user order + favorites. */
    public static synchronized List<Service> allServices() {
        ArrayList<Service> all = new ArrayList<>();
        all.addAll(customServices);
        all.addAll(catalog);
        if (!order.isEmpty()) {
            final HashMap<String, Integer> pos = new HashMap<>();
            for (int i = 0; i < order.size(); i++) pos.put(order.get(i), i);
            Collections.sort(all, (a, b) -> {
                Integer pa = pos.get(a.name);
                Integer pb = pos.get(b.name);
                if (pa != null && pb != null) return Integer.compare(pa, pb);
                if (pa != null) return -1;
                if (pb != null) return 1;
                return Boolean.compare(b.custom, a.custom);
            });
        }
        return all;
    }

    public static synchronized int cachedCount() {
        return customServices.size() + catalog.size();
    }

    public static boolean hostMatchesPattern(String host, String pattern) {
        if (pattern == null || pattern.trim().isEmpty() || "*".equals(pattern.trim())) return true;
        if (host == null || host.isEmpty()) return false;
        String h = host.toLowerCase(Locale.US);
        String p = pattern.trim().toLowerCase(Locale.US);
        if (p.startsWith("*.")) p = p.substring(2);
        return h.equals(p) || h.endsWith("." + p) || h.contains(p);
    }

    public static String buildMatchingUserScriptsJs(String host) {
        StringBuilder sb = new StringBuilder();
        synchronized (App.userScripts) {
            for (App.UserScript s : App.userScripts) {
                if (s != null && s.enabled && s.code != null && !s.code.trim().isEmpty()
                        && hostMatchesPattern(host, s.match)) {
                    sb.append("\ntry{").append(s.code).append("}catch(_e){}");
                }
            }
        }
        return sb.toString();
    }

    public static synchronized Service addCustom(String name, String rawUrl, String category, int color) {
        String u = rawUrl == null ? "" : rawUrl.trim();
        if (!u.startsWith("http://") && !u.startsWith("https://")) u = "https://" + u;
        Service s = new Service();
        s.id = "custom_" + System.currentTimeMillis();
        s.name = (name == null || name.trim().isEmpty()) ? u : name.trim();
        s.url = u;
        s.category = (category == null || category.trim().isEmpty()) ? "custom" : category.trim();
        s.pricing = "custom";
        s.privacy = "user";
        s.loginRequired = false;
        s.custom = true;
        s.accentColor = color != 0 ? color : colorFromName(s.name);
        customServices.add(0, s);
        favorites.add(s.name);
        if (!order.contains(s.name)) order.add(0, s.name);
        savePrefs();
        return s;
    }

    public static synchronized void deleteCustom(String id) {
        for (int i = 0; i < customServices.size(); i++) {
            if (customServices.get(i).id.equals(id)) {
                String n = customServices.get(i).name;
                customServices.remove(i);
                favorites.remove(n);
                order.remove(n);
                savePrefs();
                return;
            }
        }
    }

    public static synchronized boolean updateCustom(String id, String name, String rawUrl, String category) {
        for (Service s : customServices) {
            if (s.id.equals(id)) {
                String oldName = s.name;
                if (name != null && !name.trim().isEmpty()) s.name = name.trim();
                if (rawUrl != null && !rawUrl.trim().isEmpty()) {
                    String u = rawUrl.trim();
                    if (!u.startsWith("http://") && !u.startsWith("https://")) u = "https://" + u;
                    s.url = u;
                }
                if (category != null && !category.trim().isEmpty()) s.category = category.trim();
                if (!oldName.equals(s.name)) {
                    if (favorites.remove(oldName)) favorites.add(s.name);
                    int idx = order.indexOf(oldName);
                    if (idx >= 0) order.set(idx, s.name);
                }
                savePrefs();
                return true;
            }
        }
        return false;
    }

    public static synchronized boolean isFavorite(String name) { return favorites.contains(name); }

    public static synchronized void toggleFavorite(String name) {
        if (favorites.contains(name)) favorites.remove(name);
        else favorites.add(name);
        savePrefs();
    }

    public static synchronized boolean isEnabled(String name) { return !disabled.contains(name); }

    public static synchronized void toggleEnabled(String name) {
        if (disabled.contains(name)) disabled.remove(name);
        else disabled.add(name);
        savePrefs();
    }

    public static synchronized void moveOrder(String name, int delta) {
        List<Service> all = allServices();
        order.clear();
        for (Service s : all) order.add(s.name);
        int idx = order.indexOf(name);
        int next = idx + delta;
        if (idx >= 0 && next >= 0 && next < order.size()) {
            Collections.swap(order, idx, next);
            savePrefs();
        }
    }

    public static synchronized List<Service> filter(String query, String filterMode) {
        String q = query == null ? "" : query.trim().toLowerCase(Locale.US);
        ArrayList<Service> out = new ArrayList<>();
        for (Service s : allServices()) {
            if ("favs".equals(filterMode) && !isFavorite(s.name)) continue;
            if ("custom".equals(filterMode) && !s.custom) continue;
            if ("free".equals(filterMode) && !"free".equalsIgnoreCase(s.pricing)) continue;
            if ("nologin".equals(filterMode) && s.loginRequired) continue;
            if (!"all".equals(filterMode) && !"favs".equals(filterMode) && !"custom".equals(filterMode)
                    && !"free".equals(filterMode) && !"nologin".equals(filterMode)
                    && !s.category.equalsIgnoreCase(filterMode)) continue;
            if (!q.isEmpty()) {
                String hay = (s.name + " " + s.category + " " + s.bestFor + " " + s.url).toLowerCase(Locale.US);
                if (!hay.contains(q)) continue;
            }
            out.add(s);
        }
        return out;
    }

    public interface SyncCallback {
        void onDone(boolean updated, int totalServices, String error);
    }

    public static void syncFromCloud(final Context ctx, final SyncCallback cb) {
        new Thread(() -> {
            HttpURLConnection c = null;
            try {
                String prevEtag = App.prefs != null ? App.prefs.getString("ai_etag", "") : "";
                URL u = new URL(CLOUD_AIS_URL);
                c = (HttpURLConnection) u.openConnection();
                c.setConnectTimeout(10000);
                c.setReadTimeout(15000);
                if (!prevEtag.isEmpty()) c.setRequestProperty("If-None-Match", prevEtag);
                int code = c.getResponseCode();
                if (code == 304) {
                    App.main.post(() -> cb.onDone(false, catalog.size(), null));
                    return;
                }
                if (code != 200) {
                    final String err = "HTTP " + code;
                    App.main.post(() -> cb.onDone(false, catalog.size(), err));
                    return;
                }
                String body = readStream(c.getInputStream());
                new JSONObject(body); // validate JSON before saving
                File out = new File(ctx.getFilesDir(), "ais_cloud.json");
                FileOutputStream fos = new FileOutputStream(out);
                fos.write(body.getBytes("UTF-8"));
                fos.close();
                String etag = c.getHeaderField("ETag");
                if (App.prefs != null && etag != null) {
                    App.prefs.edit().putString("ai_etag", etag).apply();
                }
                loadCatalog(ctx);
                App.main.post(() -> cb.onDone(true, catalog.size(), null));
            } catch (final Exception e) {
                App.main.post(() -> cb.onDone(false, catalog.size(), e.getMessage()));
            } finally {
                if (c != null) c.disconnect();
            }
        }, "aihub-sync").start();
    }

    private static final Set<String> TRACKING_PARAMS = new HashSet<>();
    static {
        Collections.addAll(TRACKING_PARAMS,
                "utm_source", "utm_medium", "utm_campaign", "utm_term", "utm_content",
                "fbclid", "gclid", "dclid", "msclkid", "mc_cid", "mc_eid",
                "igshid", "ref_src", "ref_url", "_hsenc", "_hsmi", "yclid");
    }

    /** Strips common ad/tracking query parameters from URLs while keeping functional params intact. */
    public static String cleanUrl(String url) {
        if (url == null || (!url.startsWith("http://") && !url.startsWith("https://"))) return url;
        try {
            Uri u = Uri.parse(url);
            Set<String> names = u.getQueryParameterNames();
            if (names == null || names.isEmpty()) return url;
            boolean changed = false;
            Uri.Builder b = u.buildUpon().clearQuery();
            for (String k : names) {
                if (TRACKING_PARAMS.contains(k.toLowerCase(Locale.US))
                        || k.toLowerCase(Locale.US).startsWith("utm_")) {
                    changed = true;
                } else {
                    for (String val : u.getQueryParameters(k)) {
                        b.appendQueryParameter(k, val);
                    }
                }
            }
            return changed ? b.build().toString() : url;
        } catch (Exception e) {
            return url;
        }
    }

    private static final java.util.concurrent.ConcurrentHashMap<String, String> ASSET_CACHE =
            new java.util.concurrent.ConcurrentHashMap<>();

    public static String readAssetText(Context ctx, String name) {
        String cached = ASSET_CACHE.get(name);
        if (cached != null) return cached;
        try {
            String txt = readStream(ctx.getAssets().open(name));
            ASSET_CACHE.put(name, txt);
            return txt;
        } catch (Exception e) { return ""; }
    }

    private static String readStream(InputStream in) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int r;
        while ((r = in.read(buf)) > 0) bos.write(buf, 0, r);
        in.close();
        return new String(bos.toByteArray(), "UTF-8");
    }

    /** Exports settings, bookmarks, custom AIs, favorites, and custom CSS/JS as JSON. */
    public static synchronized String exportBackupJson() {
        try {
            JSONObject root = new JSONObject();
            root.put("version", 2);
            root.put("lang", L10n.lang);
            root.put("themeMode", App.themeMode);
            root.put("engine", App.engine);
            root.put("homepage", App.homepage);
            root.put("textZoom", App.textZoom);
            root.put("maxKeepAlive", App.maxKeepAlive);
            root.put("blockTrackers", App.blockTrackers);
            root.put("blockImages", App.blockImages);
            root.put("thirdPartyCookies", App.thirdPartyCookies);
            root.put("cleanUrls", App.cleanUrls);
            root.put("turboMode", App.turboMode);
            root.put("privacyGuard", App.privacyGuard);
            root.put("customCss", App.customCss);
            root.put("customJs", App.customJs);

            JSONArray fav = new JSONArray();
            for (String f : favorites) fav.put(f);
            root.put("favorites", fav);

            JSONArray cus = new JSONArray();
            for (Service s : customServices) {
                cus.put(new JSONObject().put("id", s.id).put("name", s.name)
                        .put("url", s.url).put("category", s.category).put("color", s.accentColor));
            }
            root.put("customServices", cus);

            JSONArray us = new JSONArray();
            synchronized (App.userScripts) {
                for (App.UserScript s : App.userScripts) {
                    us.put(new JSONObject().put("id", s.id).put("name", s.name)
                            .put("match", s.match).put("code", s.code).put("enabled", s.enabled));
                }
            }
            root.put("userScripts", us);

            JSONArray bm = new JSONArray();
            synchronized (App.bookmarks) {
                for (String[] b : App.bookmarks) bm.put(new JSONArray().put(b[0]).put(b[1]));
            }
            root.put("bookmarks", bm);
            root.put("soul", SoulEngine.toJson());
            return root.toString(2);
        } catch (Exception e) {
            return "{}";
        }
    }

    public static synchronized boolean importBackupJson(String json) {
        try {
            JSONObject root = new JSONObject(json);
            if (root.has("lang")) L10n.lang = root.optString("lang", L10n.lang);
            if (root.has("themeMode")) App.themeMode = root.optString("themeMode", App.themeMode);
            if (root.has("engine")) App.engine = root.optString("engine", App.engine);
            if (root.has("homepage")) App.homepage = root.optString("homepage", App.homepage);
            if (root.has("textZoom")) App.textZoom = root.optInt("textZoom", App.textZoom);
            if (root.has("maxKeepAlive")) App.maxKeepAlive = root.optInt("maxKeepAlive", App.maxKeepAlive);
            if (root.has("blockTrackers")) App.blockTrackers = root.optBoolean("blockTrackers", App.blockTrackers);
            if (root.has("blockImages")) App.blockImages = root.optBoolean("blockImages", App.blockImages);
            if (root.has("thirdPartyCookies")) App.thirdPartyCookies = root.optBoolean("thirdPartyCookies", App.thirdPartyCookies);
            if (root.has("cleanUrls")) App.cleanUrls = root.optBoolean("cleanUrls", App.cleanUrls);
            if (root.has("turboMode")) App.turboMode = root.optBoolean("turboMode", App.turboMode);
            if (root.has("privacyGuard")) App.privacyGuard = root.optBoolean("privacyGuard", App.privacyGuard);
            if (root.has("customCss")) App.customCss = root.optString("customCss", "");
            if (root.has("customJs")) App.customJs = root.optString("customJs", "");
            if (root.has("userScripts")) {
                JSONArray us = root.optJSONArray("userScripts");
                if (us != null) {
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
                    Store.saveScripts();
                }
            }

            if (root.has("favorites")) {
                favorites.clear();
                JSONArray fav = root.getJSONArray("favorites");
                for (int i = 0; i < fav.length(); i++) favorites.add(fav.getString(i));
            }
            if (root.has("customServices")) {
                customServices.clear();
                JSONArray cus = root.getJSONArray("customServices");
                for (int i = 0; i < cus.length(); i++) {
                    JSONObject o = cus.getJSONObject(i);
                    Service s = new Service();
                    s.id = o.optString("id", "custom_" + i);
                    s.name = o.optString("name", "Custom");
                    s.url = o.optString("url", "");
                    s.category = o.optString("category", "custom");
                    s.pricing = "custom";
                    s.privacy = "user";
                    s.custom = true;
                    s.accentColor = o.optInt("color", colorFromName(s.name));
                    if (!s.url.isEmpty()) customServices.add(s);
                }
            }
            if (root.has("bookmarks")) {
                synchronized (App.bookmarks) {
                    App.bookmarks.clear();
                    JSONArray bm = root.getJSONArray("bookmarks");
                    for (int i = 0; i < bm.length(); i++) {
                        JSONArray b = bm.getJSONArray(i);
                        App.bookmarks.add(new String[]{ b.getString(0), b.getString(1) });
                    }
                }
                Store.saveBookmarks();
            }
            if (root.has("soul")) {
                JSONObject soulObj = root.optJSONObject("soul");
                if (soulObj != null) SoulEngine.fromJson(soulObj);
            }
            savePrefs();
            Store.saveSettings();
            return true;
        } catch (Exception e) {
            return false;
        }
    }
}
