package app.tvagent;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Build;
import android.util.Xml;

import org.json.JSONArray;
import org.json.JSONObject;
import org.xmlpull.v1.XmlPullParser;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.StringReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Lightweight ARMv7-optimized replacement engines for heavy standalone Android apps:
 * Notes/Scratchpad, Sandboxed Workspace File Hub, Read-Later Pocket, Native RSS/Atom Reader,
 * Web Page Monitor (Tasker-Lite), Clipboard & Human-in-the-Loop Notifications, DoH/Custom Headers,
 * and Home-Screen WebApp Shortcut Launcher. Zero third-party libraries.
 */
public class ProTools {

    public static class NoteEntry {
        public String id, title, body, tags;
        public long updatedAt;
        public NoteEntry(String id, String title, String body, String tags, long updatedAt) {
            this.id = id;
            this.title = title;
            this.body = body;
            this.tags = tags;
            this.updatedAt = updatedAt;
        }
    }

    public static class ReadItem {
        public String id, url, title, text;
        public long savedAt;
        public ReadItem(String id, String url, String title, String text, long savedAt) {
            this.id = id;
            this.url = url;
            this.title = title;
            this.text = text;
            this.savedAt = savedAt;
        }
    }

    public static class FeedSub {
        public String id, url, title;
        public long lastFetched;
        public FeedSub(String id, String url, String title, long lastFetched) {
            this.id = id;
            this.url = url;
            this.title = title;
            this.lastFetched = lastFetched;
        }
    }

    public static class FeedArticle {
        public String feedTitle, title, link, summary, pubDate;
        public FeedArticle(String feedTitle, String title, String link, String summary, String pubDate) {
            this.feedTitle = feedTitle;
            this.title = title;
            this.link = link;
            this.summary = summary;
            this.pubDate = pubDate;
        }
    }

    public static class MonitorRule {
        public String id, name, url, keyword, lastHash, lastSnippet;
        public int intervalMin;
        public boolean enabled, changed;
        public long lastCheck;
        public MonitorRule(String id, String name, String url, String keyword, int intervalMin,
                           boolean enabled, String lastHash, String lastSnippet, long lastCheck, boolean changed) {
            this.id = id;
            this.name = name;
            this.url = url;
            this.keyword = keyword;
            this.intervalMin = intervalMin;
            this.enabled = enabled;
            this.lastHash = lastHash;
            this.lastSnippet = lastSnippet;
            this.lastCheck = lastCheck;
            this.changed = changed;
        }
    }

    public static class SiteRecipe {
        public String id, name, url, method, selector, regex, format;
        public int ttlSec;
        public long createdAt;
        public SiteRecipe(String id, String name, String url, String method, String selector, String regex, String format, int ttlSec, long createdAt) {
            this.id = id; this.name = name; this.url = url;
            this.method = (method == null || method.isEmpty()) ? "GET" : method;
            this.selector = selector; this.regex = regex == null ? "" : regex;
            this.format = (format == null || format.isEmpty()) ? "json" : format;
            this.ttlSec = Math.max(0, ttlSec); this.createdAt = createdAt;
        }
    }

    public static class CachedRecipe {
        public String payload;
        public long expiresAt;
        public CachedRecipe(String payload, long expiresAt) { this.payload = payload; this.expiresAt = expiresAt; }
    }

    public static class PromptSnippet {
        public String id, name, category, template;
        public PromptSnippet(String id, String name, String category, String template) {
            this.id = id; this.name = name; this.category = category; this.template = template;
        }
    }

    public static class SplitPreset {
        public String id, name, topUrl, bottomUrl;
        public float ratio;
        public SplitPreset(String id, String name, String topUrl, String bottomUrl, float ratio) {
            this.id = id; this.name = name; this.topUrl = topUrl; this.bottomUrl = bottomUrl;
            this.ratio = Math.max(0.15f, Math.min(0.85f, ratio));
        }
    }

    public static class Macro {
        public String id, name, stepsJson;
        public long createdAt, lastRun;
        public Macro(String id, String name, String stepsJson, long createdAt, long lastRun) {
            this.id = id; this.name = name; this.stepsJson = stepsJson == null ? "[]" : stepsJson;
            this.createdAt = createdAt; this.lastRun = lastRun;
        }
    }

    public static class SessionEntry {
        public String id, name, url, cookies, localStorageJson;
        public long savedAt;
        public SessionEntry(String id, String name, String url, String cookies, String localStorageJson, long savedAt) {
            this.id = id; this.name = name; this.url = url; this.cookies = cookies == null ? "" : cookies;
            this.localStorageJson = localStorageJson == null ? "{}" : localStorageJson; this.savedAt = savedAt;
        }
    }

    private static final ExecutorService IO_POOL = Executors.newSingleThreadExecutor();
    private static ScheduledExecutorService monitorSched;

    public static final ArrayList<NoteEntry> notes = new ArrayList<>();
    public static final ArrayList<ReadItem> readLater = new ArrayList<>();
    public static final ArrayList<FeedSub> feeds = new ArrayList<>();
    public static final ArrayList<FeedArticle> articlesCache = new ArrayList<>();
    public static final ArrayList<MonitorRule> monitors = new ArrayList<>();
    public static final ArrayList<SiteRecipe> recipes = new ArrayList<>();
    public static final ConcurrentHashMap<String, CachedRecipe> recipeCache = new ConcurrentHashMap<>();
    public static final ArrayList<PromptSnippet> snippets = new ArrayList<>();
    public static final ArrayList<SplitPreset> splitPresets = new ArrayList<>();
    public static final ArrayList<Macro> macros = new ArrayList<>();
    public static final ArrayList<SessionEntry> sessions = new ArrayList<>();
    public static final ConcurrentHashMap<String, String> customHeaders = new ConcurrentHashMap<>();
    public static final ConcurrentHashMap<String, String> notifyDecisions = new ConcurrentHashMap<>();
    public static volatile String dohProvider = "off"; // off | cloudflare | google | quad9

    public static void init(Context ctx) {
        loadFromPrefs();
        ensureDefaults();
        startMonitorLoop(ctx.getApplicationContext());
    }

    private static void ensureDefaults() {
        synchronized (feeds) {
            if (feeds.isEmpty()) {
                feeds.add(new FeedSub("rss_hn", "https://hnrss.org/frontpage", "Hacker News", 0));
                feeds.add(new FeedSub("rss_coindesk", "https://www.coindesk.com/arc/outboundfeeds/rss/", "CoinDesk Crypto", 0));
            }
        }
        synchronized (snippets) {
            if (snippets.isEmpty()) {
                snippets.add(new PromptSnippet("sn_sum", "Summarize Page", "research",
                        "Summarize this page cleanly in 5 bullet points with key takeaways:\nURL: {{url}}\n\n{{page}}"));
                snippets.add(new PromptSnippet("sn_sel", "Analyze Selection", "writing",
                        "Explain, fact-check, and expand on this highlighted excerpt from {{url}}:\n\"{{selection}}\""));
                snippets.add(new PromptSnippet("sn_tbl", "Extract Table Insights", "trading",
                        "Analyze the structured table data from {{url}} and summarize risks & opportunities:\n{{tables}}"));
            }
        }
        synchronized (splitPresets) {
            if (splitPresets.isEmpty()) {
                splitPresets.add(new SplitPreset("sp_trade", "Chart + AI Analyst", "https://www.tradingview.com/chart/", "https://chatgpt.com", 0.55f));
                splitPresets.add(new SplitPreset("sp_read", "Article + Gemini", "https://en.wikipedia.org/wiki/Special:Random", "https://gemini.google.com", 0.5f));
                splitPresets.add(new SplitPreset("sp_code", "Docs + Claude", "https://developer.mozilla.org", "https://claude.ai", 0.5f));
                splitPresets.add(new SplitPreset("sp_dual_ai", "Dual AI Arena (GPT vs Claude)", "https://chatgpt.com", "https://claude.ai", 0.5f));
            }
        }
        synchronized (recipes) {
            if (recipes.isEmpty()) {
                recipes.add(new SiteRecipe("rc_hn", "hn_headlines", "https://news.ycombinator.com", "GET",
                        ".titleline > a", "", "json", 120, System.currentTimeMillis()));
            }
        }
    }

    private static void loadFromPrefs() {
        if (App.prefs == null) return;
        try {
            dohProvider = App.prefs.getString("dohProvider", "off");
            JSONObject ch = new JSONObject(App.prefs.getString("customHeaders", "{}"));
            customHeaders.clear();
            Iterator<String> ki = ch.keys();
            while (ki.hasNext()) {
                String k = ki.next();
                customHeaders.put(k, ch.optString(k, ""));
            }

            JSONArray na = new JSONArray(App.prefs.getString("pro_notes", "[]"));
            synchronized (notes) {
                notes.clear();
                for (int i = 0; i < na.length(); i++) {
                    JSONObject o = na.optJSONObject(i);
                    if (o == null) continue;
                    notes.add(new NoteEntry(
                            o.optString("id", "n_" + i),
                            o.optString("title", "Note"),
                            o.optString("body", ""),
                            o.optString("tags", ""),
                            o.optLong("updatedAt", 0)));
                }
            }

            JSONArray ra = new JSONArray(App.prefs.getString("pro_readlater", "[]"));
            synchronized (readLater) {
                readLater.clear();
                for (int i = 0; i < ra.length(); i++) {
                    JSONObject o = ra.optJSONObject(i);
                    if (o == null) continue;
                    readLater.add(new ReadItem(
                            o.optString("id", "rl_" + i),
                            o.optString("url", ""),
                            o.optString("title", ""),
                            o.optString("text", ""),
                            o.optLong("savedAt", 0)));
                }
            }

            JSONArray fa = new JSONArray(App.prefs.getString("pro_feeds", "[]"));
            synchronized (feeds) {
                feeds.clear();
                for (int i = 0; i < fa.length(); i++) {
                    JSONObject o = fa.optJSONObject(i);
                    if (o == null) continue;
                    feeds.add(new FeedSub(
                            o.optString("id", "f_" + i),
                            o.optString("url", ""),
                            o.optString("title", "Feed"),
                            o.optLong("lastFetched", 0)));
                }
            }

            JSONArray ma = new JSONArray(App.prefs.getString("pro_monitors", "[]"));
            synchronized (monitors) {
                monitors.clear();
                for (int i = 0; i < ma.length(); i++) {
                    JSONObject o = ma.optJSONObject(i);
                    if (o == null) continue;
                    monitors.add(new MonitorRule(
                            o.optString("id", "m_" + i),
                            o.optString("name", "Watch"),
                            o.optString("url", ""),
                            o.optString("keyword", ""),
                            Math.max(1, o.optInt("intervalMin", 15)),
                            o.optBoolean("enabled", true),
                            o.optString("lastHash", ""),
                            o.optString("lastSnippet", ""),
                            o.optLong("lastCheck", 0),
                            o.optBoolean("changed", false)));
                }
            }

            JSONArray rca = new JSONArray(App.prefs.getString("pro_recipes", "[]"));
            synchronized (recipes) {
                recipes.clear();
                for (int i = 0; i < rca.length(); i++) {
                    JSONObject o = rca.optJSONObject(i);
                    if (o == null) continue;
                    recipes.add(new SiteRecipe(
                            o.optString("id", "rc_" + i),
                            o.optString("name", "recipe_" + i),
                            o.optString("url", ""),
                            o.optString("method", "GET"),
                            o.optString("selector", "h1,h2,p"),
                            o.optString("regex", ""),
                            o.optString("format", "json"),
                            o.optInt("ttlSec", 60),
                            o.optLong("createdAt", 0)));
                }
            }

            JSONArray sna = new JSONArray(App.prefs.getString("pro_snippets", "[]"));
            synchronized (snippets) {
                snippets.clear();
                for (int i = 0; i < sna.length(); i++) {
                    JSONObject o = sna.optJSONObject(i);
                    if (o == null) continue;
                    snippets.add(new PromptSnippet(
                            o.optString("id", "sn_" + i),
                            o.optString("name", "Prompt"),
                            o.optString("category", "general"),
                            o.optString("template", "")));
                }
            }

            JSONArray spa = new JSONArray(App.prefs.getString("pro_split_presets", "[]"));
            synchronized (splitPresets) {
                splitPresets.clear();
                for (int i = 0; i < spa.length(); i++) {
                    JSONObject o = spa.optJSONObject(i);
                    if (o == null) continue;
                    splitPresets.add(new SplitPreset(
                            o.optString("id", "sp_" + i),
                            o.optString("name", "Preset"),
                            o.optString("topUrl", ""),
                            o.optString("bottomUrl", ""),
                            (float) o.optDouble("ratio", 0.5)));
                }
            }

            JSONArray mca = new JSONArray(App.prefs.getString("pro_macros", "[]"));
            synchronized (macros) {
                macros.clear();
                for (int i = 0; i < mca.length(); i++) {
                    JSONObject o = mca.optJSONObject(i);
                    if (o == null) continue;
                    macros.add(new Macro(
                            o.optString("id", "mc_" + i),
                            o.optString("name", "Macro"),
                            o.optString("stepsJson", "[]"),
                            o.optLong("createdAt", 0),
                            o.optLong("lastRun", 0)));
                }
            }

            JSONArray ssa = new JSONArray(App.prefs.getString("pro_sessions", "[]"));
            synchronized (sessions) {
                sessions.clear();
                for (int i = 0; i < ssa.length(); i++) {
                    JSONObject o = ssa.optJSONObject(i);
                    if (o == null) continue;
                    sessions.add(new SessionEntry(
                            o.optString("id", "ss_" + i),
                            o.optString("name", "Session"),
                            o.optString("url", ""),
                            o.optString("cookies", ""),
                            o.optString("localStorageJson", "{}"),
                            o.optLong("savedAt", 0)));
                }
            }
        } catch (Exception ignored) { }
    }

    public static void saveNotes() {
        try {
            final JSONArray a = new JSONArray();
            synchronized (notes) {
                for (NoteEntry n : notes) {
                    a.put(new JSONObject().put("id", n.id).put("title", n.title)
                            .put("body", n.body).put("tags", n.tags).put("updatedAt", n.updatedAt));
                }
            }
            final String raw = a.toString();
            IO_POOL.execute(() -> {
                if (App.prefs != null) App.prefs.edit().putString("pro_notes", raw).apply();
            });
        } catch (Exception ignored) { }
    }

    public static void saveReadLater() {
        try {
            final JSONArray a = new JSONArray();
            synchronized (readLater) {
                for (ReadItem r : readLater) {
                    a.put(new JSONObject().put("id", r.id).put("url", r.url)
                            .put("title", r.title).put("text", r.text).put("savedAt", r.savedAt));
                }
            }
            final String raw = a.toString();
            IO_POOL.execute(() -> {
                if (App.prefs != null) App.prefs.edit().putString("pro_readlater", raw).apply();
            });
        } catch (Exception ignored) { }
    }

    public static void saveFeeds() {
        try {
            final JSONArray a = new JSONArray();
            synchronized (feeds) {
                for (FeedSub f : feeds) {
                    a.put(new JSONObject().put("id", f.id).put("url", f.url)
                            .put("title", f.title).put("lastFetched", f.lastFetched));
                }
            }
            final String raw = a.toString();
            IO_POOL.execute(() -> {
                if (App.prefs != null) App.prefs.edit().putString("pro_feeds", raw).apply();
            });
        } catch (Exception ignored) { }
    }

    public static void saveMonitors() {
        try {
            final JSONArray a = new JSONArray();
            synchronized (monitors) {
                for (MonitorRule m : monitors) {
                    a.put(new JSONObject().put("id", m.id).put("name", m.name).put("url", m.url)
                            .put("keyword", m.keyword).put("intervalMin", m.intervalMin)
                            .put("enabled", m.enabled).put("lastHash", m.lastHash)
                            .put("lastSnippet", m.lastSnippet).put("lastCheck", m.lastCheck)
                            .put("changed", m.changed));
                }
            }
            final String raw = a.toString();
            IO_POOL.execute(() -> {
                if (App.prefs != null) App.prefs.edit().putString("pro_monitors", raw).apply();
            });
        } catch (Exception ignored) { }
    }

    public static void saveNetworkPrefs() {
        try {
            JSONObject ch = new JSONObject();
            for (Map.Entry<String, String> e : customHeaders.entrySet()) {
                ch.put(e.getKey(), e.getValue());
            }
            final String rawHeaders = ch.toString();
            final String dp = dohProvider;
            IO_POOL.execute(() -> {
                if (App.prefs != null) {
                    App.prefs.edit().putString("dohProvider", dp)
                            .putString("customHeaders", rawHeaders).apply();
                }
            });
        } catch (Exception ignored) { }
    }

    public static NoteEntry upsertNote(String id, String title, String body, String tags) {
        long now = System.currentTimeMillis();
        synchronized (notes) {
            if (id != null && !id.isEmpty()) {
                for (NoteEntry n : notes) {
                    if (n.id.equals(id)) {
                        n.title = title;
                        n.body = body;
                        n.tags = tags;
                        n.updatedAt = now;
                        saveNotes();
                        return n;
                    }
                }
            }
            NoteEntry created = new NoteEntry(
                    (id != null && !id.isEmpty()) ? id : ("note_" + now),
                    (title == null || title.isEmpty()) ? "Note" : title,
                    body == null ? "" : body,
                    tags == null ? "" : tags,
                    now);
            notes.add(0, created);
            saveNotes();
            return created;
        }
    }

    public static boolean deleteNote(String id) {
        boolean removed = false;
        synchronized (notes) {
            for (int i = notes.size() - 1; i >= 0; i--) {
                if (notes.get(i).id.equals(id)) { notes.remove(i); removed = true; }
            }
        }
        if (removed) saveNotes();
        return removed;
    }

    public static JSONArray listNotesJson() throws Exception {
        JSONArray a = new JSONArray();
        synchronized (notes) {
            for (NoteEntry n : notes) {
                a.put(new JSONObject().put("id", n.id).put("title", n.title)
                        .put("body", n.body).put("tags", n.tags).put("updatedAt", n.updatedAt));
            }
        }
        return a;
    }

    // ---- Sandboxed Workspace File Hub (App.ctx.getFilesDir()/workspace) ----

    public static File workspaceDir(Context ctx) {
        File dir = new File(ctx.getFilesDir(), "workspace");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    private static File safeWorkspaceFile(Context ctx, String relName) {
        if (relName == null) return null;
        String clean = relName.trim().replace("\\", "/");
        if (clean.isEmpty() || clean.contains("..") || clean.startsWith("/")) return null;
        clean = clean.replaceAll("[^a-zA-Z0-9._/-]", "_");
        File dir = workspaceDir(ctx);
        File target = new File(dir, clean);
        try {
            if (!target.getCanonicalPath().startsWith(dir.getCanonicalPath())) return null;
        } catch (Exception e) { return null; }
        File parent = target.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        return target;
    }

    public static JSONArray listWorkspaceFiles(Context ctx) throws Exception {
        JSONArray a = new JSONArray();
        File dir = workspaceDir(ctx);
        File[] list = dir.listFiles();
        if (list != null) {
            for (File f : list) {
                if (!f.isFile()) continue;
                a.put(new JSONObject().put("name", f.getName())
                        .put("bytes", f.length())
                        .put("modified", f.lastModified()));
            }
        }
        return a;
    }

    public static String readWorkspaceFile(Context ctx, String name) {
        File f = safeWorkspaceFile(ctx, name);
        if (f == null || !f.exists() || !f.isFile()) return null;
        try {
            FileInputStream fis = new FileInputStream(f);
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int r;
            int total = 0;
            while ((r = fis.read(buf)) != -1 && total < 512_000) {
                bos.write(buf, 0, r);
                total += r;
            }
            fis.close();
            return new String(bos.toByteArray(), "UTF-8");
        } catch (Exception e) {
            return null;
        }
    }

    public static boolean writeWorkspaceFile(Context ctx, String name, String content) {
        File f = safeWorkspaceFile(ctx, name);
        if (f == null) return false;
        try {
            FileOutputStream fos = new FileOutputStream(f);
            fos.write((content == null ? "" : content).getBytes("UTF-8"));
            fos.close();
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    public static boolean deleteWorkspaceFile(Context ctx, String name) {
        File f = safeWorkspaceFile(ctx, name);
        return f != null && f.exists() && f.delete();
    }

    // ---- Read Later / Offline Pocket Queue ----

    public static ReadItem addReadLater(String url, String title, String text) {
        long now = System.currentTimeMillis();
        String safeText = text == null ? "" : (text.length() > 30000 ? text.substring(0, 30000) : text);
        ReadItem item = new ReadItem("rl_" + now, url == null ? "" : url,
                (title == null || title.isEmpty()) ? url : title, safeText, now);
        synchronized (readLater) {
            for (int i = readLater.size() - 1; i >= 0; i--) {
                if (readLater.get(i).url.equals(item.url) && !item.url.isEmpty()) readLater.remove(i);
            }
            readLater.add(0, item);
            while (readLater.size() > 80) readLater.remove(readLater.size() - 1);
        }
        saveReadLater();
        return item;
    }

    public static boolean deleteReadLater(String id) {
        boolean removed = false;
        synchronized (readLater) {
            for (int i = readLater.size() - 1; i >= 0; i--) {
                if (readLater.get(i).id.equals(id)) { readLater.remove(i); removed = true; }
            }
        }
        if (removed) saveReadLater();
        return removed;
    }

    public static JSONArray listReadLaterJson(boolean includeText) throws Exception {
        JSONArray a = new JSONArray();
        synchronized (readLater) {
            for (ReadItem r : readLater) {
                JSONObject o = new JSONObject().put("id", r.id).put("url", r.url)
                        .put("title", r.title).put("chars", r.text.length()).put("savedAt", r.savedAt);
                if (includeText) o.put("text", r.text);
                a.put(o);
            }
        }
        return a;
    }

    // ---- Native RSS / Atom XmlPullParser Reader ----

    public static FeedSub addFeedSub(String url, String title) {
        String u = url == null ? "" : url.trim();
        if (u.isEmpty()) return null;
        FeedSub sub = new FeedSub("rss_" + System.currentTimeMillis(), u,
                (title == null || title.trim().isEmpty()) ? u : title.trim(), 0);
        synchronized (feeds) {
            feeds.add(0, sub);
        }
        saveFeeds();
        return sub;
    }

    public static boolean deleteFeedSub(String id) {
        boolean removed = false;
        synchronized (feeds) {
            for (int i = feeds.size() - 1; i >= 0; i--) {
                if (feeds.get(i).id.equals(id)) { feeds.remove(i); removed = true; }
            }
        }
        if (removed) saveFeeds();
        return removed;
    }

    public static ArrayList<FeedArticle> refreshFeedsSync(int maxPerFeed) {
        ArrayList<FeedSub> snapshot;
        synchronized (feeds) { snapshot = new ArrayList<>(feeds); }
        ArrayList<FeedArticle> collected = new ArrayList<>();
        for (FeedSub sub : snapshot) {
            try {
                String xml = httpGetUtf8(sub.url, 6000);
                if (xml != null && !xml.isEmpty()) {
                    parseRssAtom(sub.title, xml, collected, maxPerFeed);
                    sub.lastFetched = System.currentTimeMillis();
                }
            } catch (Exception ignored) { }
        }
        synchronized (articlesCache) {
            articlesCache.clear();
            articlesCache.addAll(collected);
        }
        saveFeeds();
        return collected;
    }

    private static void parseRssAtom(String feedTitle, String xml, ArrayList<FeedArticle> out, int maxItems) {
        try {
            XmlPullParser p = Xml.newPullParser();
            p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false);
            p.setInput(new StringReader(xml));
            int ev = p.getEventType();
            boolean inItem = false;
            String tag = "";
            String title = "", link = "", summary = "", pub = "";
            int count = 0;
            while (ev != XmlPullParser.END_DOCUMENT && count < maxItems) {
                String name = p.getName();
                if (ev == XmlPullParser.START_TAG && name != null) {
                    tag = name.toLowerCase();
                    if ("item".equals(tag) || "entry".equals(tag)) {
                        inItem = true;
                        title = ""; link = ""; summary = ""; pub = "";
                    } else if (inItem && "link".equals(tag)) {
                        String href = p.getAttributeValue(null, "href");
                        if (href != null && !href.isEmpty()) link = href;
                    }
                } else if (ev == XmlPullParser.TEXT && inItem) {
                    String txt = p.getText();
                    if (txt != null) {
                        txt = txt.trim();
                        if ("title".equals(tag) && title.isEmpty()) title = txt;
                        else if ("link".equals(tag) && link.isEmpty()) link = txt;
                        else if (("description".equals(tag) || "summary".equals(tag) || "content".equals(tag)) && summary.isEmpty())
                            summary = txt.replaceAll("<[^>]+>", " ").replaceAll("\\s+", " ").trim();
                        else if (("pubdate".equals(tag) || "updated".equals(tag) || "published".equals(tag)) && pub.isEmpty())
                            pub = txt;
                    }
                } else if (ev == XmlPullParser.END_TAG && name != null) {
                    String end = name.toLowerCase();
                    if ("item".equals(end) || "entry".equals(end)) {
                        if (!title.isEmpty()) {
                            if (summary.length() > 260) summary = summary.substring(0, 260) + "...";
                            out.add(new FeedArticle(feedTitle, title, link, summary, pub));
                            count++;
                        }
                        inItem = false;
                    }
                    tag = "";
                }
                ev = p.next();
            }
        } catch (Exception ignored) { }
    }

    // ---- Web Page Monitor (Tasker-Lite) ----

    public static MonitorRule addMonitor(String name, String url, String keyword, int intervalMin) {
        long now = System.currentTimeMillis();
        MonitorRule r = new MonitorRule("mon_" + now,
                (name == null || name.isEmpty()) ? url : name,
                url,
                keyword == null ? "" : keyword,
                Math.max(1, Math.min(1440, intervalMin)),
                true, "", "", 0, false);
        synchronized (monitors) { monitors.add(0, r); }
        saveMonitors();
        return r;
    }

    public static boolean deleteMonitor(String id) {
        boolean removed = false;
        synchronized (monitors) {
            for (int i = monitors.size() - 1; i >= 0; i--) {
                if (monitors.get(i).id.equals(id)) { monitors.remove(i); removed = true; }
            }
        }
        if (removed) saveMonitors();
        return removed;
    }

    public static int runMonitorChecks(Context ctx, boolean forceAll) {
        ArrayList<MonitorRule> copy;
        synchronized (monitors) { copy = new ArrayList<>(monitors); }
        long now = System.currentTimeMillis();
        int changedCount = 0;
        for (MonitorRule m : copy) {
            if (!m.enabled || m.url.isEmpty()) continue;
            if (!forceAll && m.lastCheck > 0 && (now - m.lastCheck) < m.intervalMin * 60_000L) continue;
            try {
                String body = httpGetUtf8(m.url, 8000);
                m.lastCheck = now;
                if (body == null) continue;
                String stripped = body.replaceAll("<script[\\s\\S]*?</script>", " ")
                        .replaceAll("<style[\\s\\S]*?</style>", " ")
                        .replaceAll("<[^>]+>", " ").replaceAll("\\s+", " ").trim();
                String basis = stripped;
                if (!m.keyword.isEmpty()) {
                    int idx = stripped.toLowerCase().indexOf(m.keyword.toLowerCase());
                    basis = idx >= 0
                            ? stripped.substring(Math.max(0, idx - 30), Math.min(stripped.length(), idx + 150))
                            : "NO_MATCH";
                } else if (basis.length() > 600) {
                    basis = basis.substring(0, 600);
                }
                String h = sha256Short(basis);
                boolean first = m.lastHash.isEmpty();
                if (!first && !h.equals(m.lastHash)) {
                    m.changed = true;
                    changedCount++;
                    App.event("monitor_changed " + m.name + " " + m.url);
                    if (ctx != null) {
                        postNotification(ctx, "mon_" + m.id, "Monitor Alert: " + m.name,
                                basis.length() > 140 ? basis.substring(0, 140) : basis, false);
                    }
                }
                m.lastHash = h;
                m.lastSnippet = basis.length() > 180 ? basis.substring(0, 180) : basis;
            } catch (Exception ignored) { }
        }
        saveMonitors();
        return changedCount;
    }

    private static void startMonitorLoop(final Context ctx) {
        if (monitorSched != null) return;
        monitorSched = Executors.newSingleThreadScheduledExecutor();
        monitorSched.scheduleWithFixedDelay(() -> {
            try { runMonitorChecks(ctx, false); } catch (Exception ignored) { }
        }, 60, 60, TimeUnit.SECONDS);
    }

    // ---- Clipboard & Human-in-the-Loop Interactive Notifications ----

    public static String getClipboardText(final Context ctx) {
        if (ctx == null) return "";
        final AtomicReference<String> ref = new AtomicReference<>("");
        final CountDownLatch l = new CountDownLatch(1);
        App.main.post(() -> {
            try {
                ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null && cm.hasPrimaryClip() && cm.getPrimaryClip() != null && cm.getPrimaryClip().getItemCount() > 0) {
                    CharSequence cs = cm.getPrimaryClip().getItemAt(0).coerceToText(ctx);
                    if (cs != null) ref.set(cs.toString());
                }
            } catch (Exception ignored) { }
            l.countDown();
        });
        try { l.await(3, TimeUnit.SECONDS); } catch (Exception ignored) { }
        return ref.get();
    }

    public static boolean setClipboardText(final Context ctx, final String text) {
        if (ctx == null) return false;
        final CountDownLatch l = new CountDownLatch(1);
        App.main.post(() -> {
            try {
                ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("tv-agent", text == null ? "" : text));
            } catch (Exception ignored) { }
            l.countDown();
        });
        try { l.await(3, TimeUnit.SECONDS); } catch (Exception ignored) { }
        return true;
    }

    public static void postNotification(Context ctx, String notifId, String title, String msg, boolean withDecisionActions) {
        try {
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            if (Build.VERSION.SDK_INT >= 26) {
                nm.createNotificationChannel(new NotificationChannel("agent_alerts", "Agent Alerts", NotificationManager.IMPORTANCE_DEFAULT));
            }
            Notification.Builder b = Build.VERSION.SDK_INT >= 26
                    ? new Notification.Builder(ctx, "agent_alerts")
                    : new Notification.Builder(ctx);
            Intent open = new Intent(ctx, MainActivity.class);
            PendingIntent pi = PendingIntent.getActivity(ctx, 11, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            b.setContentTitle(title == null ? "TV Agent" : title)
                    .setContentText(msg == null ? "" : msg)
                    .setSmallIcon(R.drawable.ic_launcher)
                    .setAutoCancel(true)
                    .setContentIntent(pi);
            if (withDecisionActions) {
                notifyDecisions.put(notifId, "pending");
                Intent yesI = new Intent(ctx, BridgeToggleReceiver.class)
                        .setAction("app.tvagent.NOTIFY_APPROVE").putExtra("nid", notifId);
                Intent noI = new Intent(ctx, BridgeToggleReceiver.class)
                        .setAction("app.tvagent.NOTIFY_DENY").putExtra("nid", notifId);
                int reqBase = Math.abs(notifId.hashCode() % 10000) + 100;
                PendingIntent yesPi = PendingIntent.getBroadcast(ctx, reqBase, yesI, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                PendingIntent noPi = PendingIntent.getBroadcast(ctx, reqBase + 1, noI, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                b.addAction(0, L10n.tr("approve"), yesPi);
                b.addAction(0, L10n.tr("deny"), noPi);
            }
            nm.notify(Math.abs(notifId.hashCode() % 50000) + 20, b.build());
        } catch (Exception ignored) { }
    }

    // ---- Home-Screen WebApp Shortcut Builder ----

    public static boolean pinWebAppShortcut(Context ctx, String title, String url) {
        if (ctx == null || url == null || url.trim().isEmpty()) return false;
        String safeTitle = (title == null || title.trim().isEmpty()) ? url : title.trim();
        Intent launch = new Intent(ctx, MainActivity.class);
        launch.setAction(Intent.ACTION_VIEW);
        launch.setData(Uri.parse(url.trim()));
        launch.putExtra("webapp", true);
        if (Build.VERSION.SDK_INT >= 26) {
            try {
                ShortcutManager sm = ctx.getSystemService(ShortcutManager.class);
                if (sm != null && sm.isRequestPinShortcutSupported()) {
                    ShortcutInfo info = new ShortcutInfo.Builder(ctx, "wa_" + Math.abs(url.hashCode()))
                            .setShortLabel(safeTitle)
                            .setLongLabel(safeTitle)
                            .setIcon(Icon.createWithResource(ctx, R.drawable.ic_launcher))
                            .setIntent(launch)
                            .build();
                    sm.requestPinShortcut(info, null);
                    return true;
                }
            } catch (Exception ignored) { }
        }
        try {
            Intent install = new Intent("com.android.launcher.action.INSTALL_SHORTCUT");
            install.putExtra(Intent.EXTRA_SHORTCUT_INTENT, launch);
            install.putExtra(Intent.EXTRA_SHORTCUT_NAME, safeTitle);
            install.putExtra(Intent.EXTRA_SHORTCUT_ICON_RESOURCE,
                    Intent.ShortcutIconResource.fromContext(ctx, R.drawable.ic_launcher));
            ctx.sendBroadcast(install);
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    // ---- DoH & Lightweight HTTP Helper ----

    public static JSONArray resolveDoh(String host) {
        JSONArray ips = new JSONArray();
        try {
            String endpoint;
            if ("google".equals(dohProvider)) {
                endpoint = "https://dns.google/resolve?name=" + java.net.URLEncoder.encode(host, "UTF-8") + "&type=A";
            } else if ("quad9".equals(dohProvider)) {
                endpoint = "https://dns.quad9.net:5053/dns-query?name=" + java.net.URLEncoder.encode(host, "UTF-8") + "&type=A";
            } else {
                endpoint = "https://cloudflare-dns.com/dns-query?name=" + java.net.URLEncoder.encode(host, "UTF-8") + "&type=A";
            }
            HttpURLConnection c = (HttpURLConnection) new URL(endpoint).openConnection();
            c.setRequestProperty("Accept", "application/dns-json");
            c.setConnectTimeout(4000);
            c.setReadTimeout(5000);
            if (c.getResponseCode() == 200) {
                InputStream is = c.getInputStream();
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[2048];
                int r;
                while ((r = is.read(buf)) != -1) bos.write(buf, 0, r);
                is.close();
                JSONObject j = new JSONObject(new String(bos.toByteArray(), "UTF-8"));
                JSONArray ans = j.optJSONArray("Answer");
                if (ans != null) {
                    for (int i = 0; i < ans.length(); i++) {
                        JSONObject row = ans.optJSONObject(i);
                        if (row != null && row.has("data")) ips.put(row.optString("data", ""));
                    }
                }
            }
            c.disconnect();
        } catch (Exception ignored) { }
        return ips;
    }

    public static String httpGetUtf8(String urlStr, int timeoutMs) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(urlStr).openConnection();
            c.setConnectTimeout(timeoutMs);
            c.setReadTimeout(timeoutMs);
            c.setInstanceFollowRedirects(true);
            c.setRequestProperty("User-Agent", "TVAgent-Lite/4.7");
            for (Map.Entry<String, String> e : customHeaders.entrySet()) {
                c.setRequestProperty(e.getKey(), e.getValue());
            }
            if (c.getResponseCode() >= 400) return null;
            InputStream is = c.getInputStream();
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int r, total = 0;
            while ((r = is.read(buf)) != -1 && total < 400_000) {
                bos.write(buf, 0, r);
                total += r;
            }
            is.close();
            return new String(bos.toByteArray(), "UTF-8");
        } catch (Exception e) {
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static String sha256Short(String s) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] d = md.digest(s.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 8 && i < d.length; i++) sb.append(String.format("%02x", d[i]));
            return sb.toString();
        } catch (Exception e) {
            return String.valueOf(s.hashCode());
        }
    }

    // ---- Site Recipes (Site-to-API), Prompt Snippets, Split Presets, XHR->cURL & CLI Generator ----

    public static void saveRecipes() {
        try {
            final JSONArray a = new JSONArray();
            synchronized (recipes) {
                for (SiteRecipe r : recipes) {
                    a.put(new JSONObject().put("id", r.id).put("name", r.name).put("url", r.url)
                            .put("method", r.method).put("selector", r.selector).put("regex", r.regex)
                            .put("format", r.format).put("ttlSec", r.ttlSec).put("createdAt", r.createdAt));
                }
            }
            final String raw = a.toString();
            IO_POOL.execute(() -> { if (App.prefs != null) App.prefs.edit().putString("pro_recipes", raw).apply(); });
        } catch (Exception ignored) { }
    }

    public static String sanitizeRecipeName(String raw) {
        if (raw == null) return "recipe";
        String clean = raw.trim().toLowerCase(java.util.Locale.US).replaceAll("[^a-z0-9_]+", "_");
        clean = clean.replaceAll("^_+|_+$", "");
        return clean.isEmpty() ? "recipe" : clean;
    }

    public static SiteRecipe upsertRecipe(String id, String name, String url, String method, String selector, String regex, String format, int ttlSec) {
        String cleanName = sanitizeRecipeName(name);
        synchronized (recipes) {
            if (id != null && !id.isEmpty()) {
                for (SiteRecipe r : recipes) {
                    if (r.id.equals(id)) {
                        r.name = cleanName; r.url = url; r.method = method; r.selector = selector;
                        r.regex = regex == null ? "" : regex; r.format = format; r.ttlSec = Math.max(0, ttlSec);
                        recipeCache.remove(r.name);
                        saveRecipes();
                        return r;
                    }
                }
            }
            SiteRecipe nr = new SiteRecipe("rc_" + System.currentTimeMillis(), cleanName, url, method, selector, regex, format, ttlSec, System.currentTimeMillis());
            recipes.add(0, nr);
            saveRecipes();
            return nr;
        }
    }

    public static boolean deleteRecipe(String idOrName) {
        boolean rm = false;
        synchronized (recipes) {
            for (int i = recipes.size() - 1; i >= 0; i--) {
                SiteRecipe r = recipes.get(i);
                if (r.id.equals(idOrName) || r.name.equalsIgnoreCase(idOrName)) {
                    recipeCache.remove(r.name);
                    recipes.remove(i);
                    rm = true;
                }
            }
        }
        if (rm) saveRecipes();
        return rm;
    }

    public static SiteRecipe findRecipe(String idOrName) {
        if (idOrName == null) return null;
        synchronized (recipes) {
            for (SiteRecipe r : recipes) {
                if (r.id.equals(idOrName) || r.name.equalsIgnoreCase(idOrName)) return r;
            }
        }
        return null;
    }

    public static JSONArray listRecipesJson() {
        JSONArray a = new JSONArray();
        synchronized (recipes) {
            for (SiteRecipe r : recipes) {
                try {
                    CachedRecipe cr = recipeCache.get(r.name);
                    boolean cached = cr != null && cr.expiresAt > System.currentTimeMillis();
                    a.put(new JSONObject().put("id", r.id).put("name", r.name).put("url", r.url)
                            .put("method", r.method).put("selector", r.selector).put("regex", r.regex)
                            .put("format", r.format).put("ttlSec", r.ttlSec).put("cached", cached));
                } catch (Exception ignored) { }
            }
        }
        return a;
    }

    public static void saveSnippets() {
        try {
            final JSONArray a = new JSONArray();
            synchronized (snippets) {
                for (PromptSnippet s : snippets) {
                    a.put(new JSONObject().put("id", s.id).put("name", s.name).put("category", s.category).put("template", s.template));
                }
            }
            final String raw = a.toString();
            IO_POOL.execute(() -> { if (App.prefs != null) App.prefs.edit().putString("pro_snippets", raw).apply(); });
        } catch (Exception ignored) { }
    }

    public static PromptSnippet upsertSnippet(String id, String name, String category, String template) {
        synchronized (snippets) {
            if (id != null && !id.isEmpty()) {
                for (PromptSnippet s : snippets) {
                    if (s.id.equals(id)) { s.name = name; s.category = category; s.template = template; saveSnippets(); return s; }
                }
            }
            PromptSnippet ns = new PromptSnippet("sn_" + System.currentTimeMillis(), name, category, template);
            snippets.add(0, ns);
            saveSnippets();
            return ns;
        }
    }

    public static boolean deleteSnippet(String id) {
        boolean rm = false;
        synchronized (snippets) {
            for (int i = snippets.size() - 1; i >= 0; i--) {
                if (snippets.get(i).id.equals(id)) { snippets.remove(i); rm = true; }
            }
        }
        if (rm) saveSnippets();
        return rm;
    }

    public static String expandPromptTemplate(String tpl, String selection, String page, String url, String tables) {
        if (tpl == null) return "";
        String out = tpl;
        out = out.replace("{{selection}}", selection == null ? "" : selection);
        out = out.replace("{{page}}", page == null ? "" : page);
        out = out.replace("{{url}}", url == null ? "" : url);
        out = out.replace("{{tables}}", tables == null ? "" : tables);
        return out;
    }

    public static JSONArray listSnippetsJson() {
        JSONArray a = new JSONArray();
        synchronized (snippets) {
            for (PromptSnippet s : snippets) {
                try {
                    a.put(new JSONObject().put("id", s.id).put("name", s.name).put("category", s.category).put("template", s.template));
                } catch (Exception ignored) { }
            }
        }
        return a;
    }

    public static void saveSplitPresets() {
        try {
            final JSONArray a = new JSONArray();
            synchronized (splitPresets) {
                for (SplitPreset p : splitPresets) {
                    a.put(new JSONObject().put("id", p.id).put("name", p.name)
                            .put("topUrl", p.topUrl).put("bottomUrl", p.bottomUrl).put("ratio", p.ratio));
                }
            }
            final String raw = a.toString();
            IO_POOL.execute(() -> { if (App.prefs != null) App.prefs.edit().putString("pro_split_presets", raw).apply(); });
        } catch (Exception ignored) { }
    }

    public static SplitPreset addSplitPreset(String name, String topUrl, String bottomUrl, float ratio) {
        SplitPreset p = new SplitPreset("sp_" + System.currentTimeMillis(), name, topUrl, bottomUrl, ratio);
        synchronized (splitPresets) { splitPresets.add(0, p); }
        saveSplitPresets();
        return p;
    }

    public static boolean deleteSplitPreset(String id) {
        boolean rm = false;
        synchronized (splitPresets) {
            for (int i = splitPresets.size() - 1; i >= 0; i--) {
                if (splitPresets.get(i).id.equals(id)) { splitPresets.remove(i); rm = true; }
            }
        }
        if (rm) saveSplitPresets();
        return rm;
    }

    public static JSONArray listSplitPresetsJson() {
        JSONArray a = new JSONArray();
        synchronized (splitPresets) {
            for (SplitPreset p : splitPresets) {
                try {
                    a.put(new JSONObject().put("id", p.id).put("name", p.name)
                            .put("topUrl", p.topUrl).put("bottomUrl", p.bottomUrl).put("ratio", p.ratio));
                } catch (Exception ignored) { }
            }
        }
        return a;
    }

    public static String buildCurlFromXhrJson(JSONObject cap) {
        if (cap == null) return "";
        String method = cap.optString("method", "GET");
        String url = cap.optString("url", "");
        StringBuilder sb = new StringBuilder("curl -s -X ").append(method).append(" '").append(url.replace("'", "'\\''")).append("'");
        JSONObject hdrs = cap.optJSONObject("headers");
        if (hdrs != null) {
            Iterator<String> it = hdrs.keys();
            while (it.hasNext()) {
                String k = it.next();
                String v = hdrs.optString(k, "");
                if (!k.isEmpty()) sb.append(" -H '").append(k).append(": ").append(v.replace("'", "'\\''")).append("'");
            }
        }
        String body = cap.optString("body", "");
        if (!body.isEmpty() && !"GET".equalsIgnoreCase(method)) {
            sb.append(" --data '").append(body.replace("'", "'\\''")).append("'");
        }
        return sb.toString();
    }

    public static JSONArray listXhrCapturesJson() {
        JSONArray a = new JSONArray();
        synchronized (App.xhrCaptures) {
            for (String row : App.xhrCaptures) {
                int barIdx = row.indexOf('|');
                if (barIdx < 0) continue;
                try {
                    long ts = Long.parseLong(row.substring(0, barIdx));
                    JSONObject cap = new JSONObject(row.substring(barIdx + 1));
                    cap.put("ts", ts);
                    cap.put("curl", buildCurlFromXhrJson(cap));
                    a.put(cap);
                } catch (Exception ignored) { }
            }
        }
        return a;
    }

    /**
     * Returns the CLI script shipped as assets/tvagent-cli.py with the endpoint
     * baked in.
     *
     * The old version was assembled from string fragments inside this method and
     * shipped three bugs that only showed up when it was actually run:
     *   - `ai` called /ai without a pane, and /ai defaulted to the "bottom" pane
     *     (the exchange pane) → "ai prompt box not found";
     *   - /ai is fire-and-forget, so the script printed {"ok":true} and no answer;
     *   - no exit code on failure.
     * Keeping the script as a real file makes it reviewable and testable.
     */
    public static String generateCliScript(int port, String token, String evalToken) {
        String tpl;
        try {
            tpl = AiHub.readAssetText(App.ctx, "tvagent-cli.py");
        } catch (Throwable t) {
            tpl = null;
        }
        if (tpl == null || tpl.trim().isEmpty()) {
            return "# tvagent-cli asset missing in this build\n"
                 + "import json, urllib.request\n"
                 + "BASE = 'http://127.0.0.1:" + port + "'\n"
                 + "H = {'X-TV-Token': '" + token + "', 'X-TV-Eval-Token': '" + evalToken + "'}\n";
        }
        return tpl.replace("__PORT__", String.valueOf(port))
                  .replace("__TOKEN__", token == null ? "" : token)
                  .replace("__EVAL__", evalToken == null ? "" : evalToken);
    }

    public static void saveMacros() {
        try {
            final JSONArray a = new JSONArray();
            synchronized (macros) {
                for (Macro m : macros) {
                    a.put(new JSONObject().put("id", m.id).put("name", m.name)
                            .put("stepsJson", m.stepsJson).put("createdAt", m.createdAt).put("lastRun", m.lastRun));
                }
            }
            final String raw = a.toString();
            IO_POOL.execute(() -> { if (App.prefs != null) App.prefs.edit().putString("pro_macros", raw).apply(); });
        } catch (Exception ignored) { }
    }

    public static Macro upsertMacro(String id, String name, String stepsJson) {
        synchronized (macros) {
            if (id != null && !id.isEmpty()) {
                for (Macro m : macros) {
                    if (m.id.equals(id)) {
                        m.name = name;
                        m.stepsJson = stepsJson == null ? "[]" : stepsJson;
                        saveMacros();
                        return m;
                    }
                }
            }
            Macro nm = new Macro("mc_" + System.currentTimeMillis(), name, stepsJson, System.currentTimeMillis(), 0);
            macros.add(0, nm);
            saveMacros();
            return nm;
        }
    }

    public static Macro findMacro(String idOrName) {
        if (idOrName == null) return null;
        synchronized (macros) {
            for (Macro m : macros) {
                if (m.id.equals(idOrName) || m.name.equalsIgnoreCase(idOrName)) return m;
            }
        }
        return null;
    }

    public static boolean deleteMacro(String id) {
        boolean rm = false;
        synchronized (macros) {
            for (int i = macros.size() - 1; i >= 0; i--) {
                if (macros.get(i).id.equals(id)) { macros.remove(i); rm = true; }
            }
        }
        if (rm) saveMacros();
        return rm;
    }

    public static JSONArray listMacrosJson() {
        JSONArray a = new JSONArray();
        synchronized (macros) {
            for (Macro m : macros) {
                try {
                    JSONArray steps = new JSONArray(m.stepsJson);
                    a.put(new JSONObject().put("id", m.id).put("name", m.name)
                            .put("steps", steps).put("createdAt", m.createdAt).put("lastRun", m.lastRun));
                } catch (Exception ignored) { }
            }
        }
        return a;
    }

    public static void saveSessions() {
        try {
            final JSONArray a = new JSONArray();
            synchronized (sessions) {
                for (SessionEntry s : sessions) {
                    a.put(new JSONObject().put("id", s.id).put("name", s.name).put("url", s.url)
                            .put("cookies", s.cookies).put("localStorageJson", s.localStorageJson).put("savedAt", s.savedAt));
                }
            }
            final String raw = a.toString();
            IO_POOL.execute(() -> { if (App.prefs != null) App.prefs.edit().putString("pro_sessions", raw).apply(); });
        } catch (Exception ignored) { }
    }

    public static SessionEntry saveSession(String name, String url, String cookies, String lsJson) {
        synchronized (sessions) {
            for (SessionEntry s : sessions) {
                if (s.name.equalsIgnoreCase(name)) {
                    s.url = url; s.cookies = cookies; s.localStorageJson = lsJson; s.savedAt = System.currentTimeMillis();
                    saveSessions();
                    return s;
                }
            }
            SessionEntry ns = new SessionEntry("ss_" + System.currentTimeMillis(), name, url, cookies, lsJson, System.currentTimeMillis());
            sessions.add(0, ns);
            saveSessions();
            return ns;
        }
    }

    public static SessionEntry findSession(String idOrName) {
        if (idOrName == null) return null;
        synchronized (sessions) {
            for (SessionEntry s : sessions) {
                if (s.id.equals(idOrName) || s.name.equalsIgnoreCase(idOrName)) return s;
            }
        }
        return null;
    }

    public static boolean deleteSession(String idOrName) {
        boolean rm = false;
        synchronized (sessions) {
            for (int i = sessions.size() - 1; i >= 0; i--) {
                SessionEntry s = sessions.get(i);
                if (s.id.equals(idOrName) || s.name.equalsIgnoreCase(idOrName)) { sessions.remove(i); rm = true; }
            }
        }
        if (rm) saveSessions();
        return rm;
    }

    public static JSONArray listSessionsJson() {
        JSONArray a = new JSONArray();
        synchronized (sessions) {
            for (SessionEntry s : sessions) {
                try {
                    a.put(new JSONObject().put("id", s.id).put("name", s.name).put("url", s.url)
                            .put("cookieBytes", s.cookies.length()).put("savedAt", s.savedAt));
                } catch (Exception ignored) { }
            }
        }
        return a;
    }
}
