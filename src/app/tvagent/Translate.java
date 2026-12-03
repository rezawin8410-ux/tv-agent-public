package app.tvagent;

import android.net.Uri;

/**
 * Page translation without any API key.
 *
 * Two routes, both real and keyless:
 *   1. Google's translate.goog proxy — rewrites the page server-side and returns a
 *      usable HTML page inside the same WebView (`https://<host-with-dashes>.translate.goog/<path>?_x_tr_tl=fa`).
 *   2. The classic translate.google.com frame — slower and shows Google chrome, but
 *      it is the only option for hosts the proxy refuses.
 *
 * Nothing here calls a private API: the user's page simply goes through Google's
 * public translation proxy, exactly as visiting it in a browser would.
 */
public class Translate {

    /** Language codes offered in the UI. */
    public static final String[][] LANGS = {
            { "fa", "فارسی" },
            { "en", "English" },
            { "ar", "العربية" },
            { "tr", "Türkçe" },
            { "ru", "Русский" },
            { "de", "Deutsch" },
            { "fr", "Français" },
            { "es", "Español" },
            { "zh-CN", "中文" },
            { "hi", "हिन्दी" },
            { "ur", "اردو" },
            { "yi", "ייִדיש" },
    };

    public static String label(String code) {
        for (String[] l : LANGS) if (l[0].equals(code)) return l[1];
        return code;
    }

    /** True when this URL is already a translate.goog proxy page. */
    public static boolean isTranslated(String url) {
        return url != null && url.contains(".translate.goog/");
    }

    /**
     * Builds the proxied URL for a page. Returns null when the URL is not a plain
     * http(s) page (file:, data:, about: cannot be translated this way).
     */
    /**
     * Hosts that must NOT be proxied through translate.goog.
     *
     * Translating an authenticated Google app (AI Studio, Gmail, Gemini, …) breaks
     * it: the page is served from <host>.translate.goog, so the app's own cookies,
     * service workers and OAuth flow no longer match the origin. That is how a
     * working AI Studio session turns into "sign in again" and a blank app.
     */
    private static final String[] AUTH_HOSTS = {
            "google.com", "googleapis.com", "gstatic.com", "youtube.com",
            "accounts.google.com", "myaccount.google.com"
    };

    public static boolean isAuthDomain(String url) {
        try {
            String host = Uri.parse(url).getHost();
            if (host == null) return false;
            host = host.toLowerCase(java.util.Locale.US);
            for (String h : AUTH_HOSTS) if (host.equals(h) || host.endsWith("." + h)) return true;
            return false;
        } catch (Exception e) { return false; }
    }

    public static String proxied(String url, String targetLang) {
        if (url == null) return null;
        if (!url.startsWith("http://") && !url.startsWith("https://")) return null;
        // Never proxy an authenticated Google property — it kills the session.
        if (isAuthDomain(url)) return null;
        String tl = targetLang == null || targetLang.isEmpty() ? "fa" : targetLang;
        try {
            Uri u = Uri.parse(url);
            String host = u.getHost();
            if (host == null || host.isEmpty()) return null;
            if (host.endsWith(".translate.goog")) return null;
            String proxyHost = host.replace('.', '-') + ".translate.goog";
            String path = u.getEncodedPath();
            if (path == null || path.isEmpty()) path = "/";
            StringBuilder sb = new StringBuilder("https://").append(proxyHost).append(path);
            String q = u.getEncodedQuery();
            if (q != null && !q.isEmpty()) sb.append('?').append(q).append('&');
            else sb.append('?');
            sb.append("_x_tr_sl=auto&_x_tr_tl=").append(Uri.encode(tl)).append("&_x_tr_hl=").append(Uri.encode(tl));
            return sb.toString();
        } catch (Exception e) {
            return null;
        }
    }

    /** Frame fallback (works for any host, shows Google's own chrome). */
    public static String framed(String url, String targetLang) {
        String tl = targetLang == null || targetLang.isEmpty() ? "fa" : targetLang;
        return "https://translate.google.com/translate?sl=auto&tl=" + Uri.encode(tl) + "&u=" + Uri.encode(url);
    }

    /** Translates a snippet of text (selection translate). */
    public static String forText(String text, String targetLang) {
        String tl = targetLang == null || targetLang.isEmpty() ? "fa" : targetLang;
        return "https://translate.google.com/?sl=auto&tl=" + Uri.encode(tl)
                + "&text=" + Uri.encode(text == null ? "" : text) + "&op=translate";
    }

    /** Result of one snippet translation: the text plus which engine produced it. */
    public static class Result {
        public final String text;
        public final String engine;   // "gtx" | "mymemory" | "none"
        public final String error;    // null on success
        Result(String text, String engine, String error) {
            this.text = text; this.engine = engine; this.error = error;
        }
        public static Result fail(String e) { return new Result(null, "none", e); }
    }

    /**
     * Translates a snippet with a keyless engine chain.
     *
     * Engine 1: Google's translate_a/single (client=gtx) — fast, no key, generous
     *           limits; blocked from datacentre IPs, works from mobile networks.
     * Engine 2: MyMemory — free, no key, ~1000 words/day anonymous; the fallback
     *           that keeps the feature working when Google refuses.
     *
     * The HTTP call happens in the app process (not in the page) so the page's
     * origin/CORS rules never apply.
     */
    public static Result apiText(String text, String targetLang) {
        if (text == null || text.trim().isEmpty()) return Result.fail("empty text");
        String tl = targetLang == null || targetLang.isEmpty() ? "fa" : targetLang;
        String q = text.length() > 1900 ? text.substring(0, 1900) : text;

        String g = gtx(q, tl);
        if (g != null) return new Result(g, "gtx", null);
        String m = myMemory(q, tl);
        if (m != null) return new Result(m, "mymemory", null);
        return Result.fail("all translation engines refused (gtx blocked, mymemory quota)");
    }

    private static String gtx(String q, String tl) {
        try {
            String url = "https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl="
                    + Uri.encode(tl) + "&dt=t&q=" + Uri.encode(q);
            String body = httpGet(url, "gtx");
            if (body == null || !body.trim().startsWith("[")) return null;
            org.json.JSONArray root = new org.json.JSONArray(body);
            org.json.JSONArray segs = root.optJSONArray(0);
            if (segs == null) return null;
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < segs.length(); i++) {
                org.json.JSONArray seg = segs.optJSONArray(i);
                if (seg == null) continue;
                String t = seg.optString(0, "");
                if (!t.isEmpty()) sb.append(t);
            }
            String out = sb.toString().trim();
            return out.isEmpty() ? null : out;
        } catch (Exception e) {
            return null;
        }
    }

    private static String myMemory(String q, String tl) {
        try {
            String src = "en";     // MyMemory needs an explicit source for good quality
            String url = "https://api.mymemory.translated.net/get?q=" + Uri.encode(q)
                    + "&langpair=" + Uri.encode(src + "|" + tl);
            String body = httpGet(url, "mymemory");
            if (body == null || !body.trim().startsWith("{")) return null;
            org.json.JSONObject o = new org.json.JSONObject(body);
            if (o.optInt("responseStatus", 0) != 200) return null;
            org.json.JSONObject d = o.optJSONObject("responseData");
            if (d == null) return null;
            String t = d.optString("translatedText", "");
            if (t.isEmpty() || t.equalsIgnoreCase(q)) return null;
            return t;
        } catch (Exception e) {
            return null;
        }
    }

    /** Small GET helper with a browser-ish UA. Returns null on any non-200. */
    private static String httpGet(String urlStr, String tag) {
        java.io.InputStream in = null;
        try {
            java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(urlStr).openConnection();
            c.setConnectTimeout(8000);
            c.setReadTimeout(12000);
            c.setInstanceFollowRedirects(false);     // a 302 to /sorry means "blocked"
            c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 12) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36");
            c.setRequestProperty("Accept", "application/json,text/plain,*/*");
            int code = c.getResponseCode();
            if (code != 200) { c.disconnect(); return null; }
            in = c.getInputStream();
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int r, total = 0;
            while ((r = in.read(buf)) > 0 && total < 512 * 1024) {
                bos.write(buf, 0, r);
                total += r;
            }
            return bos.toString("UTF-8");
        } catch (Exception e) {
            return null;
        } finally {
            try { if (in != null) in.close(); } catch (Exception ignored) { }
        }
    }
}
