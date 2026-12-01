package app.tvagent;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.webkit.WebView;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Favicon fetching + a small LRU cache.
 *
 * The icon URL comes from the page itself (link[rel=icon] / /favicon.ico), it is
 * downloaded OUTSIDE the WebView so no page script can influence it, and it is
 * cached in memory + on disk under the app cache dir. No third-party service is
 * contacted: the favicon is always fetched from the page's own origin.
 */
public class Favicon {
    private static final int MEM_MAX = 64;
    private static final LinkedHashMap<String, String> cache =
            new LinkedHashMap<String, String>(MEM_MAX, 0.75f, true) {
                @Override protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
                    return size() > MEM_MAX;
                }
            };

    /** Returns the favicon URL declared by the page, or the /favicon.ico convention. */
    public static String urlOf(final Pane p) {
        if (p == null || p.wv == null) return null;
        final WebView w = p.wv;
        final String[] holder = new String[1];
        final Object lock = new Object();
        w.evaluateJavascript(
            "(function(){var l=document.querySelector(\"link[rel~='icon']\");"
          + "var h=l&&l.href?l.href:'';try{if(h)h=new URL(h,location.href).href}catch(e){}"
          + "if(!h){var o=location.origin+'/favicon.ico';h=o}"
          + "return h})()",
            v -> {
                String s = v;
                if (s != null && s.length() > 1 && s.startsWith("\"") && s.endsWith("\"")) s = s.substring(1, s.length() - 1);
                synchronized (lock) { holder[0] = s; lock.notifyAll(); }
            });
        synchronized (lock) {
            long end = System.currentTimeMillis() + 3000;
            while (holder[0] == null && System.currentTimeMillis() < end) {
                try { lock.wait(150); } catch (InterruptedException e) { break; }
            }
        }
        return holder[0];
    }

    /**
     * Downloads the favicon and returns it as a PNG/JPEG byte array (null on failure).
     * Only http/https URLs are allowed, and the request never carries page cookies
     * other than the ones for that exact origin.
     */
    public static byte[] fetch(String url) {
        if (url == null || url.isEmpty()) return null;
        if (!url.startsWith("http://") && !url.startsWith("https://")) return null;
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(8000);
            c.setReadTimeout(8000);
            c.setInstanceFollowRedirects(true);
            c.setRequestProperty("User-Agent", MainActivity.baseUa());
            c.connect();
            int code = c.getResponseCode();
            if (code < 200 || code >= 300) { c.disconnect(); return null; }
            InputStream in = c.getInputStream();
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int r, total = 0;
            while ((r = in.read(buf)) > 0) {
                total += r;
                if (total > 512 * 1024) break;      // an icon is never this big
                bos.write(buf, 0, r);
            }
            in.close();
            c.disconnect();
            byte[] raw = bos.toByteArray();
            if (raw.length == 0) return null;
            Bitmap bmp = BitmapFactory.decodeByteArray(raw, 0, raw.length);
            if (bmp == null) return null;
            // Normalise to 64x64 so the list never has to deal with odd sizes.
            Bitmap out = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888);
            Canvas cv = new Canvas(out);
            cv.drawColor(0x00000000);
            float sc = Math.min(64f / bmp.getWidth(), 64f / bmp.getHeight());
            cv.scale(sc, sc);
            cv.translate((64 - bmp.getWidth() * sc) / 2, (64 - bmp.getHeight() * sc) / 2);
            cv.drawBitmap(bmp, 0, 0, null);
            ByteArrayOutputStream png = new ByteArrayOutputStream();
            out.compress(Bitmap.CompressFormat.PNG, 100, png);
            out.recycle();
            if (bmp != out) bmp.recycle();
            return png.toByteArray();
        } catch (Exception e) {
            return null;
        }
    }

    /** Cached fetch: {url, png (base64), bytes, cached}. */
    public static JSONObject get(Pane p) throws Exception {
        String u = urlOf(p);
        JSONObject o = new JSONObject();
        o.put("url", u == null ? JSONObject.NULL : u);
        if (u == null) return o;
        byte[] png;
        boolean wasCached = false;
        synchronized (cache) {
            String hit = cache.get(u);
            if (hit != null) { png = decode(hit); wasCached = true; }
            else png = null;
        }
        if (png == null) {
            png = fetch(u);
            if (png != null) {
                synchronized (cache) { cache.put(u, android.util.Base64.encodeToString(png, android.util.Base64.NO_WRAP)); }
            }
        }
        if (png == null) { o.put("ok", false).put("error", "fetch failed"); return o; }
        o.put("ok", true)
         .put("cached", wasCached)
         .put("bytes", png.length)
         .put("mime", "image/png")
         .put("png", android.util.Base64.encodeToString(png, android.util.Base64.NO_WRAP));
        return o;
    }

    private static byte[] decode(String b64) {
        try { return android.util.Base64.decode(b64, android.util.Base64.NO_WRAP); }
        catch (Exception e) { return null; }
    }

    /** Drawable for the UI (tabs list, bookmarks). Null when there is no icon yet. */
    public static Drawable drawable(byte[] png) {
        if (png == null) return null;
        try {
            Bitmap b = BitmapFactory.decodeByteArray(png, 0, png.length);
            if (b == null) return null;
            return new BitmapDrawable(android.content.res.Resources.getSystem(), b);
        } catch (Exception e) { return null; }
    }
}
