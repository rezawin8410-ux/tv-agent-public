package app.tvagent;

import android.content.Context;
import android.net.Uri;
import android.webkit.CookieManager;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Persistent Disk Web Shell Cache + Conditional Delta Refresh Engine for ARMv7.
 *
 * Once Telegram Web (/k/ or /a/) or Instagram Web loads its heavy JS/CSS/WOFF2/SVG/WASM shell,
 * static bundles and shell HTML are saved under files/webcache/<channel>/. Subsequent opens serve
 * straight from disk (O(1) lookup) and perform lightweight background conditional requests
 * (If-None-Match / If-Modified-Since) so only modified assets update instead of re-downloading
 * megabytes every launch. Also enforces Instander & Telegraph Ghost beacon blocking.
 */
public final class WebShellCache {

    private static final long MAX_CHANNEL_BYTES = 40L * 1024L * 1024L;
    private static final long DELTA_RECHECK_MS = 10L * 60L * 1000L; // 10 minutes per asset
    private static final ExecutorService DELTA_EXEC = Executors.newSingleThreadExecutor();
    private static final ConcurrentHashMap<String, CacheEntry> IG_MEM = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, CacheEntry> TG_MEM = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, Long> RECENT_DELTA = new ConcurrentHashMap<>();

    public static volatile boolean loaded = false;
    public static volatile long bytesSaved = 0L;
    public static volatile int cacheHits = 0;
    public static volatile int deltaUpdates = 0;
    public static volatile int ghostBlocked = 0;

    public static final class CacheEntry {
        public String url;
        public String fileName;
        public String mime;
        public String etag;
        public String lastMod;
        public long size;
        public long updatedMs;
        public int hits;
    }

    private WebShellCache() {}

    private static ConcurrentHashMap<String, CacheEntry> mapFor(String ch) {
        return "tg".equals(ch) ? TG_MEM : IG_MEM;
    }

    private static File dirFor(Context ctx, String ch) {
        File d = new File(ctx.getFilesDir(), "webcache/" + ("tg".equals(ch) ? "tg" : "ig"));
        if (!d.exists()) d.mkdirs();
        return d;
    }

    public static synchronized void ensureLoaded(Context ctx) {
        if (loaded || ctx == null) return;
        loadChannelIndex(ctx, "ig");
        loadChannelIndex(ctx, "tg");
        loaded = true;
    }

    private static void loadChannelIndex(Context ctx, String ch) {
        try {
            File dir = dirFor(ctx, ch);
            File idx = new File(dir, "index.json");
            if (!idx.exists()) return;
            FileInputStream fis = new FileInputStream(idx);
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = fis.read(buf)) != -1) bos.write(buf, 0, n);
            fis.close();
            JSONObject root = new JSONObject(new String(bos.toByteArray(), "UTF-8"));
            bytesSaved = Math.max(bytesSaved, root.optLong("bytesSaved", 0L));
            cacheHits = Math.max(cacheHits, root.optInt("cacheHits", 0));
            deltaUpdates = Math.max(deltaUpdates, root.optInt("deltaUpdates", 0));
            JSONArray items = root.optJSONArray("items");
            ConcurrentHashMap<String, CacheEntry> map = mapFor(ch);
            map.clear();
            if (items != null) {
                for (int i = 0; i < items.length(); i++) {
                    JSONObject o = items.optJSONObject(i);
                    if (o == null) continue;
                    String fn = o.optString("fileName", "");
                    File f = new File(dir, fn);
                    if (fn.isEmpty() || !f.exists()) continue;
                    CacheEntry e = new CacheEntry();
                    e.url = o.optString("url", "");
                    e.fileName = fn;
                    e.mime = o.optString("mime", "application/octet-stream");
                    e.etag = o.optString("etag", "");
                    e.lastMod = o.optString("lastMod", "");
                    e.size = f.length();
                    e.updatedMs = o.optLong("updatedMs", f.lastModified());
                    e.hits = o.optInt("hits", 0);
                    if (!e.url.isEmpty()) map.put(e.url, e);
                }
            }
        } catch (Throwable ignored) {}
    }

    private static void saveChannelIndex(Context ctx, String ch) {
        if (ctx == null) return;
        try {
            File dir = dirFor(ctx, ch);
            JSONArray arr = new JSONArray();
            ConcurrentHashMap<String, CacheEntry> map = mapFor(ch);
            for (CacheEntry e : map.values()) {
                JSONObject o = new JSONObject();
                o.put("url", e.url);
                o.put("fileName", e.fileName);
                o.put("mime", e.mime);
                o.put("etag", e.etag);
                o.put("lastMod", e.lastMod);
                o.put("size", e.size);
                o.put("updatedMs", e.updatedMs);
                o.put("hits", e.hits);
                arr.put(o);
            }
            JSONObject root = new JSONObject();
            root.put("bytesSaved", bytesSaved);
            root.put("cacheHits", cacheHits);
            root.put("deltaUpdates", deltaUpdates);
            root.put("items", arr);
            File tmp = new File(dir, "index.json.tmp");
            FileOutputStream fos = new FileOutputStream(tmp);
            fos.write(root.toString().getBytes("UTF-8"));
            fos.close();
            tmp.renameTo(new File(dir, "index.json"));
        } catch (Throwable ignored) {}
    }

    private static String shaKey(String url) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] dig = md.digest(url.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 16; i++) sb.append(String.format(Locale.US, "%02x", dig[i]));
            return sb.toString();
        } catch (Exception e) {
            return String.valueOf(Math.abs(url.hashCode()));
        }
    }

    private static boolean shouldBlockGhost(String ch, String url) {
        String low = url.toLowerCase(Locale.US);
        if ("ig".equals(ch)) {
            if (App.instaGhostMode) {
                if (App.instaStoryNoSeen && (low.contains("stories/seen") || low.contains("reel/seen") || low.contains("mark_seen"))) return true;
                if (App.instaDmNoSeen && (low.contains("mark_thread_seen") || (low.contains("direct_v2") && low.contains("/seen")))) return true;
                if (App.instaHideTyping && (low.contains("send_action") || low.contains("typing_indicator") || (low.contains("live/") && low.contains("heartbeat")))) return true;
            }
            if (App.instaCleanFeed && low.contains("logging_client_events")) return true;
        } else if ("tg".equals(ch) && TelegramHub.ghostMode) {
            if (low.contains("readhistory") || low.contains("settyping") || low.contains("sendtyping")) return true;
        }
        return false;
    }

    private static boolean isShellCacheEnabled(String ch) {
        return "tg".equals(ch) ? TelegramHub.shellCacheEnabled : App.instaShellCache;
    }

    private static boolean isCacheableAsset(String url, String method, String ch) {
        if (!"GET".equalsIgnoreCase(method)) return false;
        String low = url.toLowerCase(Locale.US);
        if (!low.startsWith("https://") && !low.startsWith("http://")) return false;
        if (low.contains("/api/") || low.contains("/graphql") || low.contains("/ajax/")
                || low.contains("logging_client_events") || low.contains("api.telegram.org")
                || low.contains("/zws") || low.contains("accounts/login") || low.contains("oauth")) {
            return false;
        }
        Uri u;
        try { u = Uri.parse(url); } catch (Exception e) { return false; }
        String host = u.getHost();
        if (host == null) return false;
        String hLow = host.toLowerCase(Locale.US);
        String path = u.getPath() == null ? "/" : u.getPath().toLowerCase(Locale.US);
        if (path.endsWith(".js") || path.endsWith(".mjs") || path.endsWith(".css")
                || path.endsWith(".woff2") || path.endsWith(".woff") || path.endsWith(".ttf")
                || path.endsWith(".svg") || path.endsWith(".wasm") || path.endsWith(".png")
                || path.endsWith(".webp") || path.endsWith(".ico") || path.endsWith(".json")) {
            // Avoid caching user profile JSON feeds
            if (path.endsWith(".json") && !hLow.contains("static") && !hLow.contains("telegram")) return false;
            return true;
        }
        if ("tg".equals(ch) && hLow.contains("web.telegram.org")
                && (path.equals("/") || path.equals("/k/") || path.equals("/a/") || path.endsWith(".html"))) {
            return true;
        }
        if ("ig".equals(ch) && hLow.contains("instagram.com")
                && (path.equals("/") || path.endsWith(".html"))) {
            return true;
        }
        return false;
    }

    private static String inferMime(String url, String headerCt) {
        if (headerCt != null && !headerCt.trim().isEmpty()) {
            int semi = headerCt.indexOf(';');
            String clean = (semi > 0 ? headerCt.substring(0, semi) : headerCt).trim();
            if (!clean.isEmpty()) return clean;
        }
        String low = url.toLowerCase(Locale.US);
        int q = low.indexOf('?');
        if (q > 0) low = low.substring(0, q);
        if (low.endsWith(".js") || low.endsWith(".mjs")) return "application/javascript";
        if (low.endsWith(".css")) return "text/css";
        if (low.endsWith(".woff2")) return "font/woff2";
        if (low.endsWith(".woff")) return "font/woff";
        if (low.endsWith(".ttf")) return "font/ttf";
        if (low.endsWith(".svg")) return "image/svg+xml";
        if (low.endsWith(".wasm")) return "application/wasm";
        if (low.endsWith(".png")) return "image/png";
        if (low.endsWith(".webp")) return "image/webp";
        if (low.endsWith(".ico")) return "image/x-icon";
        if (low.endsWith(".json")) return "application/json";
        return "text/html";
    }

    private static WebResourceResponse buildDiskResponse(File f, String mime, String origin) {
        try {
            Map<String, String> headers = new HashMap<>();
            headers.put("Cache-Control", "public, max-age=31536000");
            headers.put("X-TV-Shell-Cache", "HIT");
            headers.put("Access-Control-Allow-Origin", (origin != null && !origin.isEmpty()) ? origin : "*");
            headers.put("Access-Control-Allow-Credentials", "true");
            WebResourceResponse resp = new WebResourceResponse(mime, "UTF-8", new FileInputStream(f));
            resp.setStatusCodeAndReasonPhrase(200, "OK");
            resp.setResponseHeaders(headers);
            return resp;
        } catch (Exception e) {
            return null;
        }
    }

    public static WebResourceResponse interceptCached(Context ctx, WebResourceRequest req, String channel) {
        if (ctx == null || req == null || req.getUrl() == null) return null;
        ensureLoaded(ctx);
        String url = req.getUrl().toString();
        if (shouldBlockGhost(channel, url)) {
            ghostBlocked++;
            return new WebResourceResponse("application/json", "UTF-8", new ByteArrayInputStream("{}".getBytes()));
        }
        if (!isShellCacheEnabled(channel)) return null;
        String method = req.getMethod();
        if (!isCacheableAsset(url, method, channel)) return null;

        Map<String, String> reqHdrs = req.getRequestHeaders();
        String origin = reqHdrs != null ? reqHdrs.get("Origin") : "*";
        ConcurrentHashMap<String, CacheEntry> map = mapFor(channel);
        CacheEntry hit = map.get(url);
        File dir = dirFor(ctx, channel);
        if (hit != null) {
            File f = new File(dir, hit.fileName);
            if (f.exists() && f.length() > 0) {
                hit.hits++;
                cacheHits++;
                bytesSaved += f.length();
                scheduleDeltaCheck(ctx, channel, hit, reqHdrs);
                return buildDiskResponse(f, hit.mime, origin);
            } else {
                map.remove(url);
            }
        }
        // First time: download & persist cleanly to disk so next open requires zero bundle redownload
        return fetchAndPersist(ctx, channel, url, reqHdrs, origin);
    }

    private static WebResourceResponse fetchAndPersist(Context ctx, String ch, String urlStr,
                                                       Map<String, String> reqHdrs, String origin) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(urlStr).openConnection();
            c.setConnectTimeout(9000);
            c.setReadTimeout(12000);
            c.setInstanceFollowRedirects(true);
            String ua = reqHdrs != null && reqHdrs.get("User-Agent") != null
                    ? reqHdrs.get("User-Agent") : StealthEngine.cleanMobileUa();
            if (ua != null && !ua.isEmpty()) c.setRequestProperty("User-Agent", ua);
            try {
                String ck = CookieManager.getInstance().getCookie(urlStr);
                if (ck != null && !ck.isEmpty()) c.setRequestProperty("Cookie", ck);
            } catch (Throwable ignored) {}
            if (reqHdrs != null && reqHdrs.get("Accept") != null) c.setRequestProperty("Accept", reqHdrs.get("Accept"));

            int code = c.getResponseCode();
            if (code != 200) return null;
            InputStream is = c.getInputStream();
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = is.read(buf)) != -1) {
                bos.write(buf, 0, n);
                if (bos.size() > 8 * 1024 * 1024) return null; // skip giant blobs >8MB on 2GB RAM
            }
            is.close();
            byte[] bytes = bos.toByteArray();
            if (bytes.length == 0) return null;

            String mime = inferMime(urlStr, c.getContentType());
            String etag = c.getHeaderField("ETag");
            String lastMod = c.getHeaderField("Last-Modified");
            File dir = dirFor(ctx, ch);
            String fn = shaKey(urlStr) + ".bin";
            File out = new File(dir, fn);
            File tmp = new File(dir, fn + ".tmp");
            FileOutputStream fos = new FileOutputStream(tmp);
            fos.write(bytes);
            fos.close();
            tmp.renameTo(out);

            CacheEntry ce = new CacheEntry();
            ce.url = urlStr;
            ce.fileName = fn;
            ce.mime = mime;
            ce.etag = etag == null ? "" : etag;
            ce.lastMod = lastMod == null ? "" : lastMod;
            ce.size = bytes.length;
            ce.updatedMs = System.currentTimeMillis();
            ce.hits = 0;
            mapFor(ch).put(urlStr, ce);
            trimChannelIfNeeded(ctx, ch);
            saveChannelIndex(ctx, ch);

            Map<String, String> headers = new HashMap<>();
            headers.put("Cache-Control", "public, max-age=31536000");
            headers.put("X-TV-Shell-Cache", "MISS-STORED");
            headers.put("Access-Control-Allow-Origin", (origin != null && !origin.isEmpty()) ? origin : "*");
            headers.put("Access-Control-Allow-Credentials", "true");
            WebResourceResponse resp = new WebResourceResponse(mime, "UTF-8", new ByteArrayInputStream(bytes));
            resp.setStatusCodeAndReasonPhrase(200, "OK");
            resp.setResponseHeaders(headers);
            return resp;
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (c != null) try { c.disconnect(); } catch (Throwable ignored) {}
        }
    }

    private static void scheduleDeltaCheck(final Context ctx, final String ch,
                                           final CacheEntry entry, final Map<String, String> reqHdrs) {
        long now = System.currentTimeMillis();
        Long last = RECENT_DELTA.get(entry.url);
        if (last != null && (now - last) < DELTA_RECHECK_MS) return;
        RECENT_DELTA.put(entry.url, now);
        DELTA_EXEC.execute(() -> {
            try { revalidateSingle(ctx, ch, entry, reqHdrs); } catch (Throwable ignored) {}
        });
    }

    private static int revalidateSingle(Context ctx, String ch, CacheEntry entry, Map<String, String> reqHdrs) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(entry.url).openConnection();
            c.setConnectTimeout(8000);
            c.setReadTimeout(10000);
            String ua = reqHdrs != null && reqHdrs.get("User-Agent") != null
                    ? reqHdrs.get("User-Agent") : StealthEngine.cleanMobileUa();
            if (ua != null && !ua.isEmpty()) c.setRequestProperty("User-Agent", ua);
            if (entry.etag != null && !entry.etag.isEmpty()) c.setRequestProperty("If-None-Match", entry.etag);
            if (entry.lastMod != null && !entry.lastMod.isEmpty()) c.setRequestProperty("If-Modified-Since", entry.lastMod);
            try {
                String ck = CookieManager.getInstance().getCookie(entry.url);
                if (ck != null && !ck.isEmpty()) c.setRequestProperty("Cookie", ck);
            } catch (Throwable ignored) {}
            int code = c.getResponseCode();
            if (code == 304) {
                entry.updatedMs = System.currentTimeMillis();
                return 0; // Unchanged
            }
            if (code == 200) {
                InputStream is = c.getInputStream();
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = is.read(buf)) != -1) {
                    bos.write(buf, 0, n);
                    if (bos.size() > 8 * 1024 * 1024) { is.close(); return 0; }
                }
                is.close();
                byte[] bytes = bos.toByteArray();
                if (bytes.length > 0) {
                    File dir = dirFor(ctx, ch);
                    File tmp = new File(dir, entry.fileName + ".tmp");
                    FileOutputStream fos = new FileOutputStream(tmp);
                    fos.write(bytes);
                    fos.close();
                    tmp.renameTo(new File(dir, entry.fileName));
                    entry.size = bytes.length;
                    String et = c.getHeaderField("ETag");
                    String lm = c.getHeaderField("Last-Modified");
                    if (et != null) entry.etag = et;
                    if (lm != null) entry.lastMod = lm;
                    entry.updatedMs = System.currentTimeMillis();
                    deltaUpdates++;
                    saveChannelIndex(ctx, ch);
                    return 1; // Updated via delta
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (c != null) try { c.disconnect(); } catch (Throwable ignored) {}
        }
        return 0;
    }

    private static void trimChannelIfNeeded(Context ctx, String ch) {
        ConcurrentHashMap<String, CacheEntry> map = mapFor(ch);
        long total = 0L;
        for (CacheEntry e : map.values()) total += e.size;
        if (total <= MAX_CHANNEL_BYTES) return;
        List<CacheEntry> list = new ArrayList<>(map.values());
        Collections.sort(list, new Comparator<CacheEntry>() {
            @Override public int compare(CacheEntry a, CacheEntry b) {
                return Long.compare(a.updatedMs, b.updatedMs);
            }
        });
        File dir = dirFor(ctx, ch);
        for (CacheEntry e : list) {
            if (total <= MAX_CHANNEL_BYTES * 80 / 100) break;
            map.remove(e.url);
            total -= e.size;
            try { new File(dir, e.fileName).delete(); } catch (Throwable ignored) {}
        }
    }

    public static JSONObject deltaSyncChannel(Context ctx, String channel) {
        ensureLoaded(ctx);
        int checked = 0, updated = 0;
        String[] targets = "all".equals(channel) ? new String[]{ "ig", "tg" } : new String[]{ "tg".equals(channel) ? "tg" : "ig" };
        for (String ch : targets) {
            List<CacheEntry> snapshot = new ArrayList<>(mapFor(ch).values());
            for (CacheEntry e : snapshot) {
                checked++;
                updated += revalidateSingle(ctx, ch, e, null);
                if (checked >= 45) break; // ARMv7 friendly cap per sweep
            }
        }
        JSONObject res = statsJson(ctx);
        try {
            res.put("ok", true);
            res.put("checked", checked);
            res.put("updated", updated);
        } catch (Throwable ignored) {}
        return res;
    }

    public static JSONObject clearChannel(Context ctx, String channel) {
        ensureLoaded(ctx);
        if (ctx != null) {
            String[] targets = "all".equals(channel) ? new String[]{ "ig", "tg" } : new String[]{ "tg".equals(channel) ? "tg" : "ig" };
            for (String ch : targets) {
                mapFor(ch).clear();
                File dir = dirFor(ctx, ch);
                File[] files = dir.listFiles();
                if (files != null) for (File f : files) try { f.delete(); } catch (Throwable ignored) {}
                saveChannelIndex(ctx, ch);
            }
        }
        JSONObject res = statsJson(ctx);
        try { res.put("ok", true); res.put("cleared", channel); } catch (Throwable ignored) {}
        return res;
    }

    public static JSONObject statsJson(Context ctx) {
        if (ctx != null) ensureLoaded(ctx);
        long igBytes = 0L, tgBytes = 0L;
        for (CacheEntry e : IG_MEM.values()) igBytes += e.size;
        for (CacheEntry e : TG_MEM.values()) tgBytes += e.size;
        JSONObject o = new JSONObject();
        try {
            o.put("ok", true);
            o.put("igFiles", IG_MEM.size());
            o.put("igKb", igBytes / 1024L);
            o.put("tgFiles", TG_MEM.size());
            o.put("tgKb", tgBytes / 1024L);
            o.put("kbSaved", bytesSaved / 1024L);
            o.put("cacheHits", cacheHits);
            o.put("deltaUpdates", deltaUpdates);
            o.put("ghostBlocked", ghostBlocked);
            o.put("igShellCache", App.instaShellCache);
            o.put("tgShellCache", TelegramHub.shellCacheEnabled);
        } catch (Throwable ignored) {}
        return o;
    }

    public static JSONObject actionJson(Context ctx, JSONObject b) {
        if (b == null) return statsJson(ctx);
        String op = b.optString("op", "status");
        String ch = b.optString("channel", "all");
        if ("deltaSync".equals(op) || "sync".equals(op)) return deltaSyncChannel(ctx, ch);
        if ("clear".equals(op)) return clearChannel(ctx, ch);
        if ("config".equals(op)) {
            if (b.has("igShellCache")) {
                App.instaShellCache = b.optBoolean("igShellCache", App.instaShellCache);
                Store.saveSettings();
            }
            if (b.has("tgShellCache")) {
                TelegramHub.shellCacheEnabled = b.optBoolean("tgShellCache", TelegramHub.shellCacheEnabled);
                TelegramHub.saveConfig();
            }
        }
        return statsJson(ctx);
    }
}
