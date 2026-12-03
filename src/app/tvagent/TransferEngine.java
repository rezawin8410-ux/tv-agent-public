package app.tvagent;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.os.Environment;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Multi-threaded Turbo HTTP Range Downloader + Streaming Multipart Uploader
 * with EXIF JPEG privacy stripping for ARMv7 2GB devices.
 */
public final class TransferEngine {

  public static volatile int defaultThreads = 4; // 1..8
  public static volatile boolean wifiOnly = false;
  public static volatile String customSubdir = "TVAgent";
  public static volatile boolean stripExif = true;
  public static volatile boolean preferTurbo = true;
  public static volatile int maxUploadMb = 32;

  private static final ExecutorService POOL = Executors.newCachedThreadPool();
  private static final List<DownloadTask> TASKS = Collections.synchronizedList(new ArrayList<DownloadTask>());
  private static final List<StagedFile> STAGED = Collections.synchronizedList(new ArrayList<StagedFile>());
  private static SharedPreferences prefs;

  public static final class DownloadTask {
    public String id;
    public String url;
    public String filename;
    public String destPath;
    public String referer = "";
    public String cookie = "";
    public String ua = "";
    public String mime = "";
    public int threads = 4;
    public long totalBytes = -1L;
    public final AtomicLong downloadedBytes = new AtomicLong(0L);
    public volatile long speedBps = 0L;
    public volatile String status = "queued"; // queued|running|paused|done|failed|canceled
    public volatile String error = "";
    public long startedAt = 0L;
    public final AtomicBoolean paused = new AtomicBoolean(false);
    public final AtomicBoolean canceled = new AtomicBoolean(false);
    public boolean rangeSupported = false;

    public JSONObject toJson() {
      JSONObject o = new JSONObject();
      try {
        o.put("id", id);
        o.put("url", url);
        o.put("filename", filename);
        o.put("destPath", destPath);
        o.put("threads", threads);
        o.put("totalBytes", totalBytes);
        long dl = downloadedBytes.get();
        o.put("downloadedBytes", dl);
        int pct = (totalBytes > 0) ? (int) Math.min(100L, (dl * 100L) / totalBytes) : ("done".equals(status) ? 100 : 0);
        o.put("progress", pct);
        o.put("speedBps", speedBps);
        o.put("speedKbps", speedBps / 1024L);
        o.put("status", status);
        o.put("error", error);
        o.put("rangeSupported", rangeSupported);
        o.put("startedAt", startedAt);
      } catch (Throwable ignored) {}
      return o;
    }
  }

  public static final class StagedFile {
    public String id;
    public String name;
    public String path;
    public String mime;
    public long size;
    public long createdAt;

    public JSONObject toJson() {
      JSONObject o = new JSONObject();
      try {
        o.put("id", id);
        o.put("name", name);
        o.put("path", path);
        o.put("mime", mime);
        o.put("size", size);
        o.put("createdAt", createdAt);
      } catch (Throwable ignored) {}
      return o;
    }
  }

  private TransferEngine() {}

  public static void load(Context ctx) {
    if (ctx == null) return;
    prefs = ctx.getSharedPreferences("tvagent_transfer", Context.MODE_PRIVATE);
    defaultThreads = Math.max(1, Math.min(8, prefs.getInt("tx_threads", 4)));
    wifiOnly = prefs.getBoolean("tx_wifi", false);
    customSubdir = prefs.getString("tx_subdir", "TVAgent");
    if (customSubdir == null || customSubdir.trim().isEmpty()) customSubdir = "TVAgent";
    stripExif = prefs.getBoolean("tx_exif", true);
    preferTurbo = prefs.getBoolean("tx_turbo", true);
    maxUploadMb = Math.max(2, Math.min(128, prefs.getInt("tx_up_mb", 32)));
    loadSavedTasks();
  }

  public static void saveConfig() {
    if (prefs == null) return;
    prefs.edit()
        .putInt("tx_threads", defaultThreads)
        .putBoolean("tx_wifi", wifiOnly)
        .putString("tx_subdir", customSubdir)
        .putBoolean("tx_exif", stripExif)
        .putBoolean("tx_turbo", preferTurbo)
        .putInt("tx_up_mb", maxUploadMb)
        .apply();
  }

  public static JSONObject configJson() {
    JSONObject o = new JSONObject();
    try {
      o.put("defaultThreads", defaultThreads);
      o.put("wifiOnly", wifiOnly);
      o.put("customSubdir", customSubdir);
      o.put("stripExif", stripExif);
      o.put("preferTurbo", preferTurbo);
      o.put("maxUploadMb", maxUploadMb);
    } catch (Throwable ignored) {}
    return o;
  }

  public static void updateConfig(JSONObject o) {
    if (o == null) return;
    if (o.has("defaultThreads")) defaultThreads = Math.max(1, Math.min(8, o.optInt("defaultThreads", defaultThreads)));
    if (o.has("wifiOnly")) wifiOnly = o.optBoolean("wifiOnly", wifiOnly);
    if (o.has("customSubdir")) {
      String d = sanitizeName(o.optString("customSubdir", customSubdir));
      if (!d.isEmpty()) customSubdir = d;
    }
    if (o.has("stripExif")) stripExif = o.optBoolean("stripExif", stripExif);
    if (o.has("preferTurbo")) preferTurbo = o.optBoolean("preferTurbo", preferTurbo);
    if (o.has("maxUploadMb")) maxUploadMb = Math.max(2, Math.min(128, o.optInt("maxUploadMb", maxUploadMb)));
    saveConfig();
  }

  public static File resolveDownloadDir(Context ctx) {
    File base = null;
    try {
      File pub = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
      if (pub != null && (pub.exists() || pub.mkdirs())) {
        File sub = new File(pub, customSubdir);
        if (sub.exists() || sub.mkdirs()) base = sub;
      }
    } catch (Throwable ignored) {}
    if (base == null && ctx != null) {
      try {
        File ext = ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
        if (ext != null && (ext.exists() || ext.mkdirs())) base = ext;
      } catch (Throwable ignored) {}
      if (base == null) {
        base = new File(ctx.getFilesDir(), "downloads");
        base.mkdirs();
      }
    }
    return base;
  }

  public static boolean isWifiConnected(Context ctx) {
    try {
      ConnectivityManager cm = (ConnectivityManager) ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
      if (cm == null) return true;
      NetworkInfo ni = cm.getActiveNetworkInfo();
      return ni != null && ni.isConnected() && ni.getType() == ConnectivityManager.TYPE_WIFI;
    } catch (Throwable ignored) {
      return true;
    }
  }

  public static DownloadTask startDownload(Context ctx, String url, String filename, String referer, String cookie, String ua, String mime, int reqThreads) {
    if (prefs == null && ctx != null) load(ctx);
    DownloadTask t = new DownloadTask();
    t.id = "dl_" + Long.toString(System.currentTimeMillis(), 36) + "_" + UUID.randomUUID().toString().substring(0, 4);
    t.url = url;
    t.filename = uniqueFilename(resolveDownloadDir(ctx), pickFilename(url, filename));
    t.destPath = new File(resolveDownloadDir(ctx), t.filename).getAbsolutePath();
    t.referer = referer == null ? "" : referer;
    t.cookie = cookie == null ? "" : cookie;
    t.ua = (ua == null || ua.isEmpty()) ? "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36" : StealthEngine.cleanUserAgent(ua);
    t.mime = mime == null ? "application/octet-stream" : mime;
    int th = reqThreads > 0 ? reqThreads : defaultThreads;
    if (App.lowRamDevice && th > 4) th = 4;
    t.threads = Math.max(1, Math.min(8, th));
    t.startedAt = System.currentTimeMillis();
    t.status = "running";
    synchronized (TASKS) {
      TASKS.add(0, t);
      while (TASKS.size() > 60) TASKS.remove(TASKS.size() - 1);
    }
    saveTasks();
    launchTask(ctx, t);
    return t;
  }

  private static void launchTask(final Context ctx, final DownloadTask t) {
    POOL.execute(new Runnable() {
      @Override public void run() {
        runTask(ctx, t);
      }
    });
  }

  private static void runTask(Context ctx, final DownloadTask t) {
    try {
      if (wifiOnly && ctx != null && !isWifiConnected(ctx)) {
        t.status = "paused";
        t.error = "wifi_required";
        saveTasks();
        return;
      }
      t.status = "running";
      t.error = "";
      t.paused.set(false);
      t.canceled.set(false);

      ProbeResult probe = probeUrl(t);
      t.totalBytes = probe.totalBytes;
      t.rangeSupported = probe.rangeSupported;

      File out = new File(t.destPath);
      File parent = out.getParentFile();
      if (parent != null && !parent.exists()) parent.mkdirs();

      if (t.rangeSupported && t.totalBytes > 131072L && t.threads > 1) {
        downloadMultiThread(t, out);
      } else {
        downloadSingleThread(t, out);
      }

      if (t.canceled.get()) {
        t.status = "canceled";
        try { if (out.exists()) out.delete(); } catch (Throwable ignored) {}
      } else if (t.paused.get()) {
        t.status = "paused";
      } else if (!"failed".equals(t.status)) {
        t.status = "done";
        t.speedBps = 0L;
        if (t.totalBytes <= 0) t.totalBytes = out.length();
      }
    } catch (Throwable ex) {
      t.status = t.paused.get() ? "paused" : (t.canceled.get() ? "canceled" : "failed");
      t.error = String.valueOf(ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName());
    } finally {
      saveTasks();
    }
  }

  private static final class ProbeResult {
    long totalBytes = -1L;
    boolean rangeSupported = false;
  }

  private static ProbeResult probeUrl(DownloadTask t) {
    ProbeResult pr = new ProbeResult();
    HttpURLConnection c = null;
    try {
      c = openConn(t.url, t.referer, t.cookie, t.ua, "HEAD", null);
      int code = c.getResponseCode();
      if (code >= 200 && code < 400) {
        long len = c.getContentLength();
        String ar = c.getHeaderField("Accept-Ranges");
        pr.totalBytes = len;
        pr.rangeSupported = "bytes".equalsIgnoreCase(ar) && len > 0;
      }
    } catch (Throwable ignored) {
    } finally {
      if (c != null) try { c.disconnect(); } catch (Throwable ignored) {}
    }
    if (pr.totalBytes <= 0) {
      HttpURLConnection c2 = null;
      try {
        c2 = openConn(t.url, t.referer, t.cookie, t.ua, "GET", "bytes=0-0");
        int code = c2.getResponseCode();
        String cr = c2.getHeaderField("Content-Range");
        if (code == 206 && cr != null && cr.contains("/")) {
          String tot = cr.substring(cr.lastIndexOf('/') + 1).trim();
          if (!"*".equals(tot)) {
            pr.totalBytes = Long.parseLong(tot);
            pr.rangeSupported = true;
          }
        } else if (code == 200) {
          pr.totalBytes = c2.getContentLength();
          pr.rangeSupported = "bytes".equalsIgnoreCase(c2.getHeaderField("Accept-Ranges")) && pr.totalBytes > 0;
        }
      } catch (Throwable ignored) {
      } finally {
        if (c2 != null) try { c2.disconnect(); } catch (Throwable ignored) {}
      }
    }
    return pr;
  }

  private static void downloadSingleThread(DownloadTask t, File out) throws Exception {
    long existing = out.exists() ? out.length() : 0L;
    if (!t.rangeSupported) existing = 0L;
    if (t.totalBytes > 0 && existing >= t.totalBytes) {
      t.downloadedBytes.set(t.totalBytes);
      return;
    }
    HttpURLConnection c = openConn(t.url, t.referer, t.cookie, t.ua, "GET", existing > 0 ? ("bytes=" + existing + "-") : null);
    InputStream in = null;
    RandomAccessFile raf = null;
    try {
      int code = c.getResponseCode();
      if (code >= 400) throw new IllegalStateException("HTTP " + code);
      if (code != 206) existing = 0L;
      t.downloadedBytes.set(existing);
      if (t.totalBytes <= 0 && c.getContentLength() > 0) {
        t.totalBytes = existing + c.getContentLength();
      }
      in = new BufferedInputStream(c.getInputStream(), 65536);
      raf = new RandomAccessFile(out, "rw");
      if (existing == 0L) raf.setLength(0L);
      raf.seek(existing);
      byte[] buf = new byte[65536];
      long winStart = System.currentTimeMillis();
      long winBytes = 0L;
      int n;
      while ((n = in.read(buf)) != -1) {
        if (t.canceled.get() || t.paused.get()) break;
        raf.write(buf, 0, n);
        t.downloadedBytes.addAndGet(n);
        winBytes += n;
        long dt = System.currentTimeMillis() - winStart;
        if (dt >= 400L) {
          t.speedBps = (winBytes * 1000L) / Math.max(1L, dt);
          winStart = System.currentTimeMillis();
          winBytes = 0L;
        }
      }
    } finally {
      if (in != null) try { in.close(); } catch (Throwable ignored) {}
      if (raf != null) try { raf.close(); } catch (Throwable ignored) {}
      c.disconnect();
    }
  }

  private static void downloadMultiThread(final DownloadTask t, final File out) throws Exception {
    RandomAccessFile init = new RandomAccessFile(out, "rw");
    init.setLength(t.totalBytes);
    init.close();

    final int nThreads = t.threads;
    final long chunk = t.totalBytes / nThreads;
    final AtomicBoolean anyError = new AtomicBoolean(false);
    final List<Thread> workers = new ArrayList<Thread>();
    final long[] startTime = new long[]{ System.currentTimeMillis() };
    final AtomicLong lastSampleBytes = new AtomicLong(0L);
    t.downloadedBytes.set(0L);

    for (int i = 0; i < nThreads; i++) {
      final long s = i * chunk;
      final long e = (i == nThreads - 1) ? (t.totalBytes - 1L) : ((i + 1) * chunk - 1L);
      Thread w = new Thread(new Runnable() {
        @Override public void run() {
          HttpURLConnection c = null;
          InputStream in = null;
          RandomAccessFile raf = null;
          try {
            c = openConn(t.url, t.referer, t.cookie, t.ua, "GET", "bytes=" + s + "-" + e);
            int code = c.getResponseCode();
            if (code != 206 && code != 200) throw new IllegalStateException("HTTP " + code);
            in = new BufferedInputStream(c.getInputStream(), 65536);
            raf = new RandomAccessFile(out, "rw");
            raf.seek(s);
            byte[] buf = new byte[65536];
            long pos = s;
            int n;
            while ((n = in.read(buf)) != -1) {
              if (t.canceled.get() || t.paused.get() || anyError.get()) break;
              long remain = (e - pos) + 1L;
              int writeLen = (int) Math.min((long) n, remain);
              if (writeLen <= 0) break;
              raf.write(buf, 0, writeLen);
              pos += writeLen;
              long totNow = t.downloadedBytes.addAndGet(writeLen);
              long now = System.currentTimeMillis();
              long dt = now - startTime[0];
              if (dt >= 450L) {
                long prev = lastSampleBytes.getAndSet(totNow);
                t.speedBps = (Math.max(0L, totNow - prev) * 1000L) / Math.max(1L, dt);
                startTime[0] = now;
              }
              if (pos > e) break;
            }
          } catch (Throwable ex) {
            if (!t.paused.get() && !t.canceled.get()) {
              t.error = String.valueOf(ex.getMessage());
              anyError.set(true);
            }
          } finally {
            if (in != null) try { in.close(); } catch (Throwable ignored) {}
            if (raf != null) try { raf.close(); } catch (Throwable ignored) {}
            if (c != null) try { c.disconnect(); } catch (Throwable ignored) {}
          }
        }
      }, "tx-part-" + i);
      workers.add(w);
      w.start();
    }
    for (int i = 0; i < workers.size(); i++) {
      try { workers.get(i).join(); } catch (InterruptedException ignored) {}
    }
    if (anyError.get() && !t.paused.get() && !t.canceled.get()) {
      t.status = "failed";
      throw new IllegalStateException(t.error.isEmpty() ? "chunk_failed" : t.error);
    }
  }

  private static HttpURLConnection openConn(String urlStr, String referer, String cookie, String ua, String method, String rangeHdr) throws Exception {
    URL u = new URL(urlStr);
    HttpURLConnection c = (HttpURLConnection) u.openConnection();
    c.setRequestMethod(method);
    c.setConnectTimeout(15000);
    c.setReadTimeout(25000);
    c.setInstanceFollowRedirects(true);
    if (ua != null && !ua.isEmpty()) c.setRequestProperty("User-Agent", ua);
    if (referer != null && !referer.isEmpty()) c.setRequestProperty("Referer", referer);
    if (cookie != null && !cookie.isEmpty()) c.setRequestProperty("Cookie", cookie);
    if (rangeHdr != null && !rangeHdr.isEmpty()) c.setRequestProperty("Range", rangeHdr);
    c.connect();
    return c;
  }

  public static boolean pause(String id) {
    DownloadTask t = findTask(id);
    if (t == null) return false;
    t.paused.set(true);
    t.status = "paused";
    t.speedBps = 0L;
    saveTasks();
    return true;
  }

  public static boolean resume(Context ctx, String id) {
    DownloadTask t = findTask(id);
    if (t == null) return false;
    if ("done".equals(t.status)) return true;
    t.paused.set(false);
    t.canceled.set(false);
    launchTask(ctx, t);
    return true;
  }

  public static boolean cancel(String id) {
    DownloadTask t = findTask(id);
    if (t == null) return false;
    t.canceled.set(true);
    t.status = "canceled";
    t.speedBps = 0L;
    saveTasks();
    return true;
  }

  public static boolean remove(String id) {
    synchronized (TASKS) {
      Iterator<DownloadTask> it = TASKS.iterator();
      while (it.hasNext()) {
        DownloadTask t = it.next();
        if (id.equals(t.id)) {
          t.canceled.set(true);
          it.remove();
          saveTasks();
          return true;
        }
      }
    }
    return false;
  }

  public static DownloadTask findTask(String id) {
    if (id == null) return null;
    synchronized (TASKS) {
      for (int i = 0; i < TASKS.size(); i++) {
        DownloadTask t = TASKS.get(i);
        if (id.equals(t.id)) return t;
      }
    }
    return null;
  }

  public static JSONArray listJson() {
    JSONArray arr = new JSONArray();
    synchronized (TASKS) {
      for (int i = 0; i < TASKS.size(); i++) {
        arr.put(TASKS.get(i).toJson());
      }
    }
    return arr;
  }

  public static List<DownloadTask> snapshotTasks() {
    synchronized (TASKS) {
      return new ArrayList<DownloadTask>(TASKS);
    }
  }

  public static StagedFile stageUploadBytes(Context ctx, String name, byte[] raw, String mime, boolean doStripExif) throws Exception {
    if (ctx == null) throw new IllegalArgumentException("no context");
    byte[] data = (doStripExif && isJpeg(name, mime)) ? stripJpegExif(raw) : raw;
    File dir = new File(ctx.getFilesDir(), "staged_uploads");
    if (!dir.exists()) dir.mkdirs();
    String clean = sanitizeName(name);
    if (clean.isEmpty()) clean = "upload_" + System.currentTimeMillis() + ".bin";
    File dst = new File(dir, System.currentTimeMillis() + "_" + clean);
    FileOutputStream fos = new FileOutputStream(dst);
    try { fos.write(data); } finally { fos.close(); }

    StagedFile sf = new StagedFile();
    sf.id = "up_" + Long.toString(System.currentTimeMillis(), 36);
    sf.name = clean;
    sf.path = dst.getAbsolutePath();
    sf.mime = mime == null ? "application/octet-stream" : mime;
    sf.size = dst.length();
    sf.createdAt = System.currentTimeMillis();
    synchronized (STAGED) {
      STAGED.add(0, sf);
      while (STAGED.size() > 20) {
        StagedFile old = STAGED.remove(STAGED.size() - 1);
        try { new File(old.path).delete(); } catch (Throwable ignored) {}
      }
    }
    return sf;
  }

  public static JSONArray listStagedJson() {
    JSONArray arr = new JSONArray();
    synchronized (STAGED) {
      for (int i = 0; i < STAGED.size(); i++) arr.put(STAGED.get(i).toJson());
    }
    return arr;
  }

  public static void clearStaged() {
    synchronized (STAGED) {
      for (int i = 0; i < STAGED.size(); i++) {
        try { new File(STAGED.get(i).path).delete(); } catch (Throwable ignored) {}
      }
      STAGED.clear();
    }
  }

  public static JSONObject uploadMultipart(String targetUrl, String fieldName, File file, String mime, String ua, String cookie, boolean doStrip) throws Exception {
    if (file == null || !file.exists()) throw new IllegalArgumentException("file missing");
    String fname = file.getName();
    byte[] bytes;
    if (doStrip && isJpeg(fname, mime) && file.length() <= maxUploadMb * 1024L * 1024L) {
      bytes = stripJpegExif(readAll(file));
    } else {
      bytes = null;
    }

    String boundary = "----TVAgent" + Long.toHexString(System.currentTimeMillis());
    URL u = new URL(targetUrl);
    HttpURLConnection c = (HttpURLConnection) u.openConnection();
    c.setRequestMethod("POST");
    c.setDoOutput(true);
    c.setConnectTimeout(15000);
    c.setReadTimeout(60000);
    c.setChunkedStreamingMode(65536);
    c.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);
    if (ua != null && !ua.isEmpty()) c.setRequestProperty("User-Agent", StealthEngine.cleanUserAgent(ua));
    if (cookie != null && !cookie.isEmpty()) c.setRequestProperty("Cookie", cookie);

    OutputStream os = c.getOutputStream();
    try {
      String head = "--" + boundary + "\r\n"
          + "Content-Disposition: form-data; name=\"" + (fieldName == null || fieldName.isEmpty() ? "file" : fieldName) + "\"; filename=\"" + fname + "\"\r\n"
          + "Content-Type: " + (mime == null || mime.isEmpty() ? "application/octet-stream" : mime) + "\r\n\r\n";
      os.write(head.getBytes("UTF-8"));
      if (bytes != null) {
        os.write(bytes);
      } else {
        FileInputStream fis = new FileInputStream(file);
        try {
          byte[] buf = new byte[65536];
          int n;
          while ((n = fis.read(buf)) != -1) os.write(buf, 0, n);
        } finally {
          fis.close();
        }
      }
      os.write(("\r\n--" + boundary + "--\r\n").getBytes("UTF-8"));
      os.flush();
    } finally {
      os.close();
    }

    int code = c.getResponseCode();
    InputStream respStream = code >= 400 ? c.getErrorStream() : c.getInputStream();
    String respBody = "";
    if (respStream != null) {
      ByteArrayOutputStream bos = new ByteArrayOutputStream();
      byte[] buf = new byte[8192];
      int n;
      while ((n = respStream.read(buf)) != -1 && bos.size() < 262144) bos.write(buf, 0, n);
      respStream.close();
      respBody = new String(bos.toByteArray(), "UTF-8");
    }
    c.disconnect();

    JSONObject out = new JSONObject();
    out.put("ok", code >= 200 && code < 300);
    out.put("status", code);
    out.put("filename", fname);
    out.put("strippedExif", bytes != null);
    out.put("response", respBody);
    return out;
  }

  public static byte[] stripJpegExif(byte[] in) {
    if (in == null || in.length < 4) return in;
    if ((in[0] & 0xFF) != 0xFF || (in[1] & 0xFF) != 0xD8) return in; // not JPEG
    ByteArrayOutputStream out = new ByteArrayOutputStream(in.length);
    out.write(0xFF);
    out.write(0xD8);
    int pos = 2;
    while (pos + 1 < in.length) {
      if ((in[pos] & 0xFF) != 0xFF) break;
      while (pos < in.length && (in[pos] & 0xFF) == 0xFF) pos++;
      if (pos >= in.length) break;
      int marker = in[pos] & 0xFF;
      pos++;
      if (marker == 0xD9 || marker == 0xDA) { // EOI or SOS (copy remainder verbatim)
        out.write(0xFF);
        out.write(marker);
        out.write(in, pos, in.length - pos);
        return out.toByteArray();
      }
      if (marker == 0x01 || (marker >= 0xD0 && marker <= 0xD7)) {
        out.write(0xFF);
        out.write(marker);
        continue;
      }
      if (pos + 1 >= in.length) break;
      int segLen = ((in[pos] & 0xFF) << 8) | (in[pos + 1] & 0xFF);
      if (segLen < 2 || pos + segLen > in.length) break;
      // Strip APP1 (0xE1 EXIF/XMP), APP2 (0xE2 ICC/Flashpix optional), APP13 (0xED IPTC), COM (0xFE)
      boolean drop = (marker == 0xE1 || marker == 0xED || marker == 0xFE);
      if (!drop) {
        out.write(0xFF);
        out.write(marker);
        out.write(in, pos, segLen);
      }
      pos += segLen;
    }
    return in;
  }

  private static boolean isJpeg(String name, String mime) {
    String n = name == null ? "" : name.toLowerCase(Locale.US);
    String m = mime == null ? "" : mime.toLowerCase(Locale.US);
    return m.contains("jpeg") || m.contains("jpg") || n.endsWith(".jpg") || n.endsWith(".jpeg");
  }

  private static byte[] readAll(File f) throws Exception {
    FileInputStream fis = new FileInputStream(f);
    ByteArrayOutputStream bos = new ByteArrayOutputStream((int) f.length());
    try {
      byte[] buf = new byte[16384];
      int n;
      while ((n = fis.read(buf)) != -1) bos.write(buf, 0, n);
    } finally {
      fis.close();
    }
    return bos.toByteArray();
  }

  private static String pickFilename(String url, String hint) {
    if (hint != null && !hint.trim().isEmpty()) return sanitizeName(hint.trim());
    try {
      String path = new URL(url).getPath();
      if (path != null && path.contains("/")) {
        String seg = path.substring(path.lastIndexOf('/') + 1);
        if (!seg.isEmpty()) return sanitizeName(seg);
      }
    } catch (Throwable ignored) {}
    return "download_" + System.currentTimeMillis() + ".bin";
  }

  private static String uniqueFilename(File dir, String base) {
    if (dir == null) return base;
    File f = new File(dir, base);
    if (!f.exists()) return base;
    int dot = base.lastIndexOf('.');
    String stem = dot > 0 ? base.substring(0, dot) : base;
    String ext = dot > 0 ? base.substring(dot) : "";
    for (int i = 1; i < 500; i++) {
      String cand = stem + "_" + i + ext;
      if (!new File(dir, cand).exists()) return cand;
    }
    return stem + "_" + System.currentTimeMillis() + ext;
  }

  public static String sanitizeName(String s) {
    if (s == null) return "";
    return s.replaceAll("[^a-zA-Z0-9._-]", "_").replaceAll("_+", "_");
  }

  private static void loadSavedTasks() {
    if (prefs == null) return;
    try {
      JSONArray arr = new JSONArray(prefs.getString("tx_tasks", "[]"));
      synchronized (TASKS) {
        TASKS.clear();
        for (int i = 0; i < arr.length(); i++) {
          JSONObject o = arr.optJSONObject(i);
          if (o == null) continue;
          DownloadTask t = new DownloadTask();
          t.id = o.optString("id", "");
          t.url = o.optString("url", "");
          t.filename = o.optString("filename", "file");
          t.destPath = o.optString("destPath", "");
          t.threads = o.optInt("threads", defaultThreads);
          t.totalBytes = o.optLong("totalBytes", -1L);
          t.downloadedBytes.set(o.optLong("downloadedBytes", 0L));
          String st = o.optString("status", "paused");
          t.status = "running".equals(st) ? "paused" : st;
          t.error = o.optString("error", "");
          t.rangeSupported = o.optBoolean("rangeSupported", false);
          t.startedAt = o.optLong("startedAt", 0L);
          TASKS.add(t);
        }
      }
    } catch (Throwable ignored) {}
  }

  private static void saveTasks() {
    if (prefs == null) return;
    try {
      prefs.edit().putString("tx_tasks", listJson().toString()).apply();
    } catch (Throwable ignored) {}
  }
}
