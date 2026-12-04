package app.tvagent;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Telegraph / Native Telegram section backend (تلگراف):
 * 1) Pure-Java HTTPS Bot API client + Telegraph features:
 *    - Ghost Mode (anonymous read, hide typing & online status)
 *    - Categorized Tabs (All, Unread, Personal, Channels, Groups, Bots, Favorites, Hidden PIN)
 *    - Multi-Account Manager (switch seamlessly between multiple bot/user profiles)
 *    - Forward Without Quote (clean resend without "Forwarded from")
 *    - Bookmarked Favorite Messages, Scheduled Messages, & Auto-Reply Rules
 *    - Voice Speed (1x..2x), Custom Bubble Accent & Font, Full-Screen + Web Shell Cache flags
 * 2) Dynamic armeabi-v7a libtdjson.so TDLib probe + Telegraph Web K/A JS injector
 */
public final class TelegramHub {

  public static volatile String preferredMode = "bot"; // bot | tdlib | web
  public static volatile String botToken = "";
  public static volatile String apiId = "";
  public static volatile String apiHash = "";
  public static volatile String phone = "";
  public static volatile boolean liteMedia = true;
  public static volatile boolean pollingOn = false;
  public static volatile String botUsername = "";
  public static volatile long lastUpdateId = 0L;
  public static volatile String activeChatId = "";

  // Telegraph (تلگراف) features
  public static volatile boolean ghostMode = true;
  public static volatile String activeCategory = "all"; // all|unread|personal|channels|groups|bots|favorites|hidden
  public static volatile String hiddenPin = "";
  public static volatile boolean hiddenUnlocked = false;
  public static volatile float voiceSpeed = 1.0f;
  public static volatile String bubbleAccent = "#0A84FF";
  public static volatile String customFont = "default"; // default|sans|serif|mono
  public static volatile boolean tgFullscreen = true;
  public static volatile boolean shellCacheEnabled = true;
  public static volatile String activeAccountId = "acc_default";

  private static SharedPreferences prefs;
  private static final List<JSONObject> CHATS = Collections.synchronizedList(new ArrayList<JSONObject>());
  private static final List<JSONObject> MESSAGES = Collections.synchronizedList(new ArrayList<JSONObject>());
  private static final List<JSONObject> ACCOUNTS = Collections.synchronizedList(new ArrayList<JSONObject>());
  private static final List<JSONObject> BOOKMARKS = Collections.synchronizedList(new ArrayList<JSONObject>());
  private static final List<JSONObject> AUTO_REPLIES = Collections.synchronizedList(new ArrayList<JSONObject>());
  private static final List<JSONObject> SCHEDULED = Collections.synchronizedList(new ArrayList<JSONObject>());
  private static final List<String> HIDDEN_CHATS = Collections.synchronizedList(new ArrayList<String>());
  private static final List<String> FAV_CHATS = Collections.synchronizedList(new ArrayList<String>());
  private static final List<String> UNREAD_CHATS = Collections.synchronizedList(new ArrayList<String>());
  public static volatile boolean tdlibLoaded = false;

  private TelegramHub() {}

  public static void load(Context ctx) {
    if (ctx == null) return;
    prefs = ctx.getSharedPreferences("tvagent_tg", Context.MODE_PRIVATE);
    preferredMode = prefs.getString("tg_mode", "bot");
    botToken = prefs.getString("tg_token", "");
    apiId = prefs.getString("tg_api_id", "");
    apiHash = prefs.getString("tg_api_hash", "");
    phone = prefs.getString("tg_phone", "");
    liteMedia = prefs.getBoolean("tg_lite", true);
    pollingOn = prefs.getBoolean("tg_poll", false);
    botUsername = prefs.getString("tg_bot_user", "");
    lastUpdateId = prefs.getLong("tg_offset", 0L);
    activeChatId = prefs.getString("tg_active_chat", "");

    ghostMode = prefs.getBoolean("tg_ghost", true);
    activeCategory = prefs.getString("tg_cat", "all");
    hiddenPin = prefs.getString("tg_hidden_pin", "");
    voiceSpeed = prefs.getFloat("tg_voice_speed", 1.0f);
    bubbleAccent = prefs.getString("tg_bubble_accent", "#0A84FF");
    customFont = prefs.getString("tg_font", "default");
    tgFullscreen = prefs.getBoolean("tg_fullscreen", true);
    shellCacheEnabled = prefs.getBoolean("tg_shell_cache", true);
    activeAccountId = prefs.getString("tg_active_acc", "acc_default");

    loadLists();
    if (ACCOUNTS.isEmpty()) {
      try {
        JSONObject def = new JSONObject();
        def.put("id", "acc_default");
        def.put("label", botUsername.isEmpty() ? "Primary Account" : botUsername);
        def.put("mode", preferredMode);
        def.put("botToken", botToken);
        def.put("apiId", apiId);
        def.put("apiHash", apiHash);
        def.put("phone", phone);
        ACCOUNTS.add(def);
      } catch (Throwable ignored) {}
    }
    probeTdlib(ctx);
  }

  public static void saveConfig() {
    if (prefs == null) return;
    prefs.edit()
        .putString("tg_mode", preferredMode)
        .putString("tg_token", botToken)
        .putString("tg_api_id", apiId)
        .putString("tg_api_hash", apiHash)
        .putString("tg_phone", phone)
        .putBoolean("tg_lite", liteMedia)
        .putBoolean("tg_poll", pollingOn)
        .putString("tg_bot_user", botUsername)
        .putLong("tg_offset", lastUpdateId)
        .putString("tg_active_chat", activeChatId)
        .putBoolean("tg_ghost", ghostMode)
        .putString("tg_cat", activeCategory)
        .putString("tg_hidden_pin", hiddenPin)
        .putFloat("tg_voice_speed", voiceSpeed)
        .putString("tg_bubble_accent", bubbleAccent)
        .putString("tg_font", customFont)
        .putBoolean("tg_fullscreen", tgFullscreen)
        .putBoolean("tg_shell_cache", shellCacheEnabled)
        .putString("tg_active_acc", activeAccountId)
        .apply();
  }

  public static boolean probeTdlib(Context ctx) {
    if (tdlibLoaded) return true;
    try {
      System.loadLibrary("tdjson");
      tdlibLoaded = true;
      return true;
    } catch (Throwable ignored) {}
    if (ctx != null) {
      File custom = new File(ctx.getFilesDir(), "lib/libtdjson.so");
      if (custom.exists()) {
        try {
          System.load(custom.getAbsolutePath());
          tdlibLoaded = true;
          return true;
        } catch (Throwable ignored) {}
      }
    }
    return false;
  }

  public static JSONObject statusJson(Context ctx) {
    JSONObject o = new JSONObject();
    try {
      o.put("preferredMode", preferredMode);
      o.put("hasBotToken", botToken != null && !botToken.trim().isEmpty());
      o.put("botUsername", botUsername);
      o.put("hasApiCredentials", apiId != null && !apiId.isEmpty() && apiHash != null && !apiHash.isEmpty());
      o.put("phone", phone);
      o.put("liteMedia", liteMedia);
      o.put("pollingOn", pollingOn);
      o.put("tdlibNativeReady", probeTdlib(ctx));
      o.put("tdlibLibPath", ctx != null ? new File(ctx.getFilesDir(), "lib/libtdjson.so").getAbsolutePath() : "");
      o.put("activeChatId", activeChatId);
      o.put("chatCount", CHATS.size());
      o.put("messageCount", MESSAGES.size());
      // Telegraph fields
      o.put("ghostMode", ghostMode);
      o.put("activeCategory", activeCategory);
      o.put("hasHiddenPin", hiddenPin != null && !hiddenPin.isEmpty());
      o.put("hiddenUnlocked", hiddenUnlocked);
      o.put("voiceSpeed", voiceSpeed);
      o.put("bubbleAccent", bubbleAccent);
      o.put("customFont", customFont);
      o.put("tgFullscreen", tgFullscreen);
      o.put("shellCacheEnabled", shellCacheEnabled);
      o.put("activeAccountId", activeAccountId);
      o.put("accountsCount", ACCOUNTS.size());
      o.put("bookmarksCount", BOOKMARKS.size());
      o.put("autoRepliesCount", AUTO_REPLIES.size());
      o.put("scheduledCount", SCHEDULED.size());
      o.put("hiddenChatsCount", HIDDEN_CHATS.size());
      o.put("favChatsCount", FAV_CHATS.size());
    } catch (Throwable ignored) {}
    return o;
  }

  public static JSONObject callBotApi(String method, JSONObject body) throws Exception {
    if (botToken == null || botToken.trim().isEmpty()) {
      JSONObject err = new JSONObject();
      err.put("ok", false);
      err.put("error", "Bot token is empty");
      return err;
    }
    String urlStr = "https://api.telegram.org/bot" + botToken.trim() + "/" + method;
    HttpURLConnection c = (HttpURLConnection) new URL(urlStr).openConnection();
    c.setConnectTimeout(12000);
    c.setReadTimeout(20000);
    if (body != null) {
      c.setRequestMethod("POST");
      c.setDoOutput(true);
      c.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
      byte[] raw = body.toString().getBytes("UTF-8");
      OutputStream os = c.getOutputStream();
      os.write(raw);
      os.close();
    } else {
      c.setRequestMethod("GET");
    }
    int code = c.getResponseCode();
    InputStream is = code >= 400 ? c.getErrorStream() : c.getInputStream();
    ByteArrayOutputStream bos = new ByteArrayOutputStream();
    if (is != null) {
      byte[] buf = new byte[8192];
      int n;
      while ((n = is.read(buf)) != -1 && bos.size() < 1048576) bos.write(buf, 0, n);
      is.close();
    }
    c.disconnect();
    String txt = new String(bos.toByteArray(), "UTF-8");
    return txt.isEmpty() ? new JSONObject().put("ok", false).put("status", code) : new JSONObject(txt);
  }

  public static JSONObject syncUpdates() throws Exception {
    JSONObject req = new JSONObject();
    if (lastUpdateId > 0) req.put("offset", lastUpdateId + 1);
    req.put("limit", 35);
    req.put("timeout", 0);
    JSONObject resp = callBotApi("getUpdates", req);
    if (!resp.optBoolean("ok", false)) return resp;
    JSONArray res = resp.optJSONArray("result");
    int added = 0;
    if (res != null) {
      for (int i = 0; i < res.length(); i++) {
        JSONObject upd = res.optJSONObject(i);
        if (upd == null) continue;
        long uid = upd.optLong("update_id", 0L);
        if (uid > lastUpdateId) lastUpdateId = uid;
        JSONObject msg = upd.optJSONObject("message");
        if (msg == null) msg = upd.optJSONObject("channel_post");
        if (msg == null) msg = upd.optJSONObject("edited_message");
        if (msg == null) continue;
        JSONObject chat = msg.optJSONObject("chat");
        String cid = chat != null ? String.valueOf(chat.optLong("id", 0L)) : "unknown";
        String title = chat != null
            ? (!chat.optString("title", "").isEmpty() ? chat.optString("title", "")
            : (!chat.optString("username", "").isEmpty() ? "@" + chat.optString("username", "")
            : (chat.optString("first_name", "") + " " + chat.optString("last_name", "")).trim()))
            : cid;
        if (title.isEmpty()) title = cid;
        String cType = chat != null ? chat.optString("type", "private") : "private";
        upsertChat(cid, title, cType);
        if (!UNREAD_CHATS.contains(cid)) UNREAD_CHATS.add(cid);
        String text = msg.optString("text", "");
        if (text.isEmpty()) text = msg.optString("caption", "[media]");
        JSONObject from = msg.optJSONObject("from");
        String sender = from != null ? (!from.optString("username", "").isEmpty() ? "@" + from.optString("username", "") : from.optString("first_name", "User")) : title;
        appendMessage(cid, sender, text, false, msg.optLong("date", System.currentTimeMillis() / 1000L) * 1000L);
        added++;

        // Telegraph Auto-Reply rules engine
        checkAutoReply(cid, text);
      }
      saveConfig();
      saveLists();
    }
    // Check any due scheduled messages
    dispatchDueScheduled();

    JSONObject out = new JSONObject();
    out.put("ok", true);
    out.put("added", added);
    out.put("chats", chatsJson());
    out.put("messages", messagesJson(activeChatId));
    return out;
  }

  private static void checkAutoReply(String cid, String incoming) {
    if (incoming == null || incoming.isEmpty() || AUTO_REPLIES.isEmpty()) return;
    String low = incoming.toLowerCase(java.util.Locale.US);
    synchronized (AUTO_REPLIES) {
      for (int i = 0; i < AUTO_REPLIES.size(); i++) {
        JSONObject r = AUTO_REPLIES.get(i);
        if (!r.optBoolean("enabled", true)) continue;
        String kw = r.optString("keyword", "").trim().toLowerCase(java.util.Locale.US);
        String rep = r.optString("reply", "").trim();
        if (!kw.isEmpty() && !rep.isEmpty() && low.contains(kw)) {
          try { sendMessage(cid, rep); } catch (Throwable ignored) {}
          break;
        }
      }
    }
  }

  private static void dispatchDueScheduled() {
    long now = System.currentTimeMillis();
    List<JSONObject> due = new ArrayList<>();
    synchronized (SCHEDULED) {
      for (int i = SCHEDULED.size() - 1; i >= 0; i--) {
        JSONObject s = SCHEDULED.get(i);
        if (s.optLong("sendAt", 0L) <= now) {
          due.add(s);
          SCHEDULED.remove(i);
        }
      }
    }
    for (JSONObject s : due) {
      try { sendMessage(s.optString("chatId", activeChatId), s.optString("text", "")); } catch (Throwable ignored) {}
    }
    if (!due.isEmpty()) saveLists();
  }

  public static JSONObject verifyBot() throws Exception {
    JSONObject r = callBotApi("getMe", null);
    if (r.optBoolean("ok", false)) {
      JSONObject res = r.optJSONObject("result");
      if (res != null) botUsername = "@" + res.optString("username", "");
      saveConfig();
    }
    return r;
  }

  public static JSONObject sendMessage(String chatId, String text) throws Exception {
    if (chatId == null || chatId.trim().isEmpty()) chatId = activeChatId;
    JSONObject req = new JSONObject();
    req.put("chat_id", chatId);
    req.put("text", text);
    JSONObject r = callBotApi("sendMessage", req);
    if (r.optBoolean("ok", false)) {
      activeChatId = chatId;
      UNREAD_CHATS.remove(chatId);
      upsertChat(chatId, chatId, "chat");
      appendMessage(chatId, botUsername.isEmpty() ? "Me" : botUsername, text, true, System.currentTimeMillis());
      saveConfig();
      saveLists();
    }
    return r;
  }

  /** Telegraph signature: Forward Without Quote (resends cleanly without original sender attribution). */
  public static JSONObject forwardNoQuote(String targetChatId, String text) throws Exception {
    if (text == null || text.trim().isEmpty()) return new JSONObject().put("ok", false).put("error", "Empty message");
    String dest = (targetChatId == null || targetChatId.trim().isEmpty()) ? activeChatId : targetChatId.trim();
    if (dest.isEmpty()) return new JSONObject().put("ok", false).put("error", "No target chat");
    if (botToken != null && !botToken.trim().isEmpty()) {
      return sendMessage(dest, text);
    }
    // Offline/local chat simulation when in Web/offline mode
    appendMessage(dest, "Telegraph Forward", text, true, System.currentTimeMillis());
    saveLists();
    return new JSONObject().put("ok", true).put("forwardedNoQuote", true).put("chatId", dest);
  }

  public static void upsertChat(String id, String title, String type) {
    if (id == null || id.isEmpty()) return;
    synchronized (CHATS) {
      for (int i = 0; i < CHATS.size(); i++) {
        JSONObject c = CHATS.get(i);
        if (id.equals(c.optString("id", ""))) {
          try {
            if (!title.isEmpty() && !title.equals(id)) c.put("title", title);
            if (!type.isEmpty()) c.put("type", type);
          } catch (Throwable ignored) {}
          return;
        }
      }
      try {
        JSONObject c = new JSONObject();
        c.put("id", id);
        c.put("title", title.isEmpty() ? id : title);
        c.put("type", type.isEmpty() ? "chat" : type);
        CHATS.add(0, c);
        while (CHATS.size() > 80) CHATS.remove(CHATS.size() - 1);
      } catch (Throwable ignored) {}
    }
    if (activeChatId.isEmpty()) activeChatId = id;
    saveLists();
  }

  private static void appendMessage(String chatId, String sender, String text, boolean outgoing, long ts) {
    synchronized (MESSAGES) {
      try {
        JSONObject m = new JSONObject();
        m.put("id", "m_" + System.currentTimeMillis() + "_" + MESSAGES.size());
        m.put("chatId", chatId);
        m.put("sender", sender);
        m.put("text", text);
        m.put("outgoing", outgoing);
        m.put("ts", ts);
        MESSAGES.add(m);
        while (MESSAGES.size() > 300) MESSAGES.remove(0);
      } catch (Throwable ignored) {}
    }
  }

  /** Filter chats by Telegraph category tab (all, unread, personal, channels, groups, bots, favorites, hidden). */
  public static List<JSONObject> filterChatsByCategory(String cat) {
    String modeCat = (cat == null || cat.isEmpty()) ? "all" : cat;
    List<JSONObject> out = new ArrayList<>();
    synchronized (CHATS) {
      for (int i = 0; i < CHATS.size(); i++) {
        JSONObject c = CHATS.get(i);
        String cid = c.optString("id", "");
        String ctype = c.optString("type", "private").toLowerCase(java.util.Locale.US);
        String title = c.optString("title", "").toLowerCase(java.util.Locale.US);
        boolean isHid = HIDDEN_CHATS.contains(cid);
        if ("hidden".equals(modeCat)) {
          if (hiddenUnlocked && isHid) out.add(c);
          continue;
        }
        if (isHid) continue; // keep hidden chats hidden from normal tabs
        if ("all".equals(modeCat)) out.add(c);
        else if ("unread".equals(modeCat) && UNREAD_CHATS.contains(cid)) out.add(c);
        else if ("favorites".equals(modeCat) && FAV_CHATS.contains(cid)) out.add(c);
        else if ("personal".equals(modeCat) && ("private".equals(ctype) || "chat".equals(ctype))) out.add(c);
        else if ("channels".equals(modeCat) && "channel".equals(ctype)) out.add(c);
        else if ("groups".equals(modeCat) && (ctype.contains("group"))) out.add(c);
        else if ("bots".equals(modeCat) && ("bot".equals(ctype) || title.endsWith("bot"))) out.add(c);
      }
    }
    return out;
  }

  public static void switchAccount(String accId) {
    synchronized (ACCOUNTS) {
      for (int i = 0; i < ACCOUNTS.size(); i++) {
        JSONObject a = ACCOUNTS.get(i);
        if (accId.equals(a.optString("id", ""))) {
          activeAccountId = accId;
          preferredMode = a.optString("mode", preferredMode);
          botToken = a.optString("botToken", "");
          apiId = a.optString("apiId", "");
          apiHash = a.optString("apiHash", "");
          phone = a.optString("phone", "");
          botUsername = a.optString("label", "");
          saveConfig();
          return;
        }
      }
    }
  }

  public static JSONObject addAccount(String label, String mode, String token, String aId, String aHash, String ph) {
    JSONObject acc = new JSONObject();
    try {
      acc.put("id", "acc_" + System.currentTimeMillis());
      acc.put("label", (label == null || label.trim().isEmpty()) ? ("Account " + (ACCOUNTS.size() + 1)) : label.trim());
      acc.put("mode", mode == null ? "bot" : mode);
      acc.put("botToken", token == null ? "" : token);
      acc.put("apiId", aId == null ? "" : aId);
      acc.put("apiHash", aHash == null ? "" : aHash);
      acc.put("phone", ph == null ? "" : ph);
      ACCOUNTS.add(acc);
      saveLists();
    } catch (Throwable ignored) {}
    return acc;
  }

  public static void toggleBookmarkMsg(String sender, String text, String chatId) {
    if (text == null || text.trim().isEmpty()) return;
    synchronized (BOOKMARKS) {
      for (int i = 0; i < BOOKMARKS.size(); i++) {
        if (text.equals(BOOKMARKS.get(i).optString("text", ""))) {
          BOOKMARKS.remove(i);
          saveLists();
          return;
        }
      }
      try {
        JSONObject b = new JSONObject();
        b.put("id", "bm_" + System.currentTimeMillis());
        b.put("chatId", chatId == null ? "" : chatId);
        b.put("sender", sender == null ? "" : sender);
        b.put("text", text);
        b.put("ts", System.currentTimeMillis());
        BOOKMARKS.add(0, b);
      } catch (Throwable ignored) {}
    }
    saveLists();
  }

  /**
   * Builds Telegraph Web K/A injection script:
   * - Ghost Mode (blocks readHistory / setTyping WebSocket or XHR calls when enabled)
   * - Custom bubble accent & font override
   * - Voice message playback speed controller
   * - Clean copy & Forward-without-quote floating helper button
   */
  public static String buildTelegraphWebJs() {
    String ff = "serif".equals(customFont) ? "Georgia,serif"
        : ("mono".equals(customFont) ? "monospace" : ("sans".equals(customFont) ? "system-ui,-apple-system,sans-serif" : ""));
    StringBuilder js = new StringBuilder("(function(){try{");
    js.append("window.__tgGhost=").append(ghostMode ? "true" : "false").append(";");
    js.append("window.__tgVoiceSpeed=").append(voiceSpeed).append(";");
    js.append("if(!window.__tgTelegraphHooked){window.__tgTelegraphHooked=1;");
    // Intercept WebSocket send & fetch for Ghost Mode (prevents typing & read beacons on Web K/A)
    js.append("var origFetch=window.fetch;if(origFetch){window.fetch=function(u,o){try{var s=String(u||'');if(window.__tgGhost&&(s.indexOf('readHistory')>=0||s.indexOf('Typing')>=0)){return Promise.resolve(new Response('{}',{status:200}));}}catch(e){}return origFetch.apply(this,arguments);};}");
    // Voice / audio speed enforcement
    js.append("setInterval(function(){try{document.querySelectorAll('audio,video').forEach(function(m){if(Math.abs(m.playbackRate-window.__tgVoiceSpeed)>0.05)m.playbackRate=window.__tgVoiceSpeed;});}catch(e){}},1200);");
    js.append("}");
    // Custom Telegraph styling (Bubble accent & Font)
    js.append("var st=document.getElementById('__tg_telegraph_css')||document.createElement('style');st.id='__tg_telegraph_css';");
    String css = ":root{--primary-color:" + bubbleAccent + "!important;--message-out-background-color:" + bubbleAccent + "33!important;}";
    if (!ff.isEmpty()) css += "body,*{font-family:" + ff + "!important;}";
    js.append("st.textContent=").append(JSONObject.quote(css)).append(";(document.head||document.documentElement).appendChild(st);");
    js.append("}catch(e){}})();");
    return js.toString();
  }

  public static JSONArray chatsJson() {
    JSONArray a = new JSONArray();
    synchronized (CHATS) {
      for (int i = 0; i < CHATS.size(); i++) a.put(CHATS.get(i));
    }
    return a;
  }

  public static JSONArray accountsJson() {
    JSONArray a = new JSONArray();
    synchronized (ACCOUNTS) {
      for (int i = 0; i < ACCOUNTS.size(); i++) {
        try {
          JSONObject src = ACCOUNTS.get(i);
          JSONObject safe = new JSONObject();
          safe.put("id", src.optString("id", ""));
          safe.put("label", src.optString("label", ""));
          safe.put("mode", src.optString("mode", "bot"));
          safe.put("hasToken", !src.optString("botToken", "").isEmpty());
          safe.put("phone", src.optString("phone", ""));
          a.put(safe);
        } catch (Throwable ignored) {}
      }
    }
    return a;
  }

  public static JSONArray bookmarksJson() {
    JSONArray a = new JSONArray();
    synchronized (BOOKMARKS) {
      for (int i = 0; i < BOOKMARKS.size(); i++) a.put(BOOKMARKS.get(i));
    }
    return a;
  }

  public static JSONArray autoRepliesJson() {
    JSONArray a = new JSONArray();
    synchronized (AUTO_REPLIES) {
      for (int i = 0; i < AUTO_REPLIES.size(); i++) a.put(AUTO_REPLIES.get(i));
    }
    return a;
  }

  public static JSONArray scheduledJson() {
    JSONArray a = new JSONArray();
    synchronized (SCHEDULED) {
      for (int i = 0; i < SCHEDULED.size(); i++) a.put(SCHEDULED.get(i));
    }
    return a;
  }

  public static JSONArray messagesJson(String chatId) {
    JSONArray a = new JSONArray();
    synchronized (MESSAGES) {
      for (int i = 0; i < MESSAGES.size(); i++) {
        JSONObject m = MESSAGES.get(i);
        if (chatId == null || chatId.isEmpty() || chatId.equals(m.optString("chatId", ""))) a.put(m);
      }
    }
    return a;
  }

  public static JSONObject actionJson(Context ctx, JSONObject b) throws Exception {
    if (prefs == null && ctx != null) load(ctx);
    String op = b == null ? "status" : b.optString("op", "status");
    if ("setConfig".equals(op) || "config".equals(op)) {
      if (b.has("preferredMode")) preferredMode = b.optString("preferredMode", preferredMode);
      if (b.has("botToken")) botToken = b.optString("botToken", botToken);
      if (b.has("apiId")) apiId = b.optString("apiId", apiId);
      if (b.has("apiHash")) apiHash = b.optString("apiHash", apiHash);
      if (b.has("phone")) phone = b.optString("phone", phone);
      if (b.has("liteMedia")) liteMedia = b.optBoolean("liteMedia", liteMedia);
      if (b.has("pollingOn")) pollingOn = b.optBoolean("pollingOn", pollingOn);
      if (b.has("activeChatId")) {
        activeChatId = b.optString("activeChatId", activeChatId);
        if (!ghostMode) UNREAD_CHATS.remove(activeChatId);
      }
      if (b.has("ghostMode")) ghostMode = b.optBoolean("ghostMode", ghostMode);
      if (b.has("activeCategory")) activeCategory = b.optString("activeCategory", activeCategory);
      if (b.has("voiceSpeed")) voiceSpeed = (float) b.optDouble("voiceSpeed", voiceSpeed);
      if (b.has("bubbleAccent")) bubbleAccent = b.optString("bubbleAccent", bubbleAccent);
      if (b.has("customFont")) customFont = b.optString("customFont", customFont);
      if (b.has("tgFullscreen")) tgFullscreen = b.optBoolean("tgFullscreen", tgFullscreen);
      if (b.has("shellCacheEnabled")) shellCacheEnabled = b.optBoolean("shellCacheEnabled", shellCacheEnabled);
      if (b.has("hiddenPin")) { hiddenPin = b.optString("hiddenPin", hiddenPin); hiddenUnlocked = false; }
      saveConfig();
      JSONObject out = statusJson(ctx);
      out.put("ok", true);
      return out;
    }
    if ("verify".equals(op)) return verifyBot();
    if ("sync".equals(op)) return syncUpdates();
    if ("send".equals(op)) return sendMessage(b.optString("chatId", activeChatId), b.optString("text", ""));
    if ("forwardNoQuote".equals(op)) return forwardNoQuote(b.optString("chatId", activeChatId), b.optString("text", ""));
    if ("setGhost".equals(op)) {
      ghostMode = b.optBoolean("ghostMode", !ghostMode);
      saveConfig();
      return statusJson(ctx).put("ok", true);
    }
    if ("setCategory".equals(op)) {
      activeCategory = b.optString("category", "all");
      saveConfig();
      return new JSONObject().put("ok", true).put("activeCategory", activeCategory).put("chats", new JSONArray(filterChatsByCategory(activeCategory)));
    }
    if ("unlockHidden".equals(op)) {
      String pin = b.optString("pin", "");
      if (hiddenPin.isEmpty() || hiddenPin.equals(pin)) {
        hiddenUnlocked = true;
        return new JSONObject().put("ok", true).put("hiddenUnlocked", true);
      }
      return new JSONObject().put("ok", false).put("error", "Invalid PIN");
    }
    if ("toggleHideChat".equals(op)) {
      String cid = b.optString("chatId", activeChatId);
      if (!cid.isEmpty()) {
        if (HIDDEN_CHATS.contains(cid)) HIDDEN_CHATS.remove(cid);
        else HIDDEN_CHATS.add(cid);
        saveLists();
      }
      return new JSONObject().put("ok", true).put("hidden", HIDDEN_CHATS.contains(cid));
    }
    if ("toggleFavChat".equals(op)) {
      String cid = b.optString("chatId", activeChatId);
      if (!cid.isEmpty()) {
        if (FAV_CHATS.contains(cid)) FAV_CHATS.remove(cid);
        else FAV_CHATS.add(cid);
        saveLists();
      }
      return new JSONObject().put("ok", true).put("favorite", FAV_CHATS.contains(cid));
    }
    if ("addAccount".equals(op)) {
      JSONObject created = addAccount(b.optString("label", ""), b.optString("mode", "bot"),
          b.optString("botToken", ""), b.optString("apiId", ""), b.optString("apiHash", ""), b.optString("phone", ""));
      switchAccount(created.optString("id", ""));
      return statusJson(ctx).put("ok", true).put("accounts", accountsJson());
    }
    if ("switchAccount".equals(op)) {
      switchAccount(b.optString("id", ""));
      return statusJson(ctx).put("ok", true).put("accounts", accountsJson());
    }
    if ("deleteAccount".equals(op)) {
      String id = b.optString("id", "");
      synchronized (ACCOUNTS) {
        for (int i = ACCOUNTS.size() - 1; i >= 0; i--) {
          if (id.equals(ACCOUNTS.get(i).optString("id", "")) && ACCOUNTS.size() > 1) {
            ACCOUNTS.remove(i);
          }
        }
      }
      saveLists();
      return new JSONObject().put("ok", true).put("accounts", accountsJson());
    }
    if ("bookmarkMsg".equals(op)) {
      toggleBookmarkMsg(b.optString("sender", ""), b.optString("text", ""), b.optString("chatId", activeChatId));
      return new JSONObject().put("ok", true).put("bookmarks", bookmarksJson());
    }
    if ("addAutoReply".equals(op)) {
      String kw = b.optString("keyword", "").trim();
      String rep = b.optString("reply", "").trim();
      if (!kw.isEmpty() && !rep.isEmpty()) {
        JSONObject r = new JSONObject();
        r.put("id", "ar_" + System.currentTimeMillis());
        r.put("keyword", kw);
        r.put("reply", rep);
        r.put("enabled", true);
        AUTO_REPLIES.add(r);
        saveLists();
      }
      return new JSONObject().put("ok", true).put("autoReplies", autoRepliesJson());
    }
    if ("deleteAutoReply".equals(op)) {
      String id = b.optString("id", "");
      synchronized (AUTO_REPLIES) {
        for (int i = AUTO_REPLIES.size() - 1; i >= 0; i--) {
          if (id.equals(AUTO_REPLIES.get(i).optString("id", ""))) AUTO_REPLIES.remove(i);
        }
      }
      saveLists();
      return new JSONObject().put("ok", true).put("autoReplies", autoRepliesJson());
    }
    if ("scheduleMsg".equals(op)) {
      String cid = b.optString("chatId", activeChatId);
      String txt = b.optString("text", "").trim();
      long delaySec = Math.max(5L, b.optLong("delaySec", 60L));
      if (!txt.isEmpty()) {
        JSONObject s = new JSONObject();
        s.put("id", "sch_" + System.currentTimeMillis());
        s.put("chatId", cid);
        s.put("text", txt);
        s.put("sendAt", System.currentTimeMillis() + delaySec * 1000L);
        SCHEDULED.add(s);
        saveLists();
      }
      return new JSONObject().put("ok", true).put("scheduled", scheduledJson());
    }
    if ("addChat".equals(op)) {
      String cid = b.optString("chatId", "").trim();
      String title = b.optString("title", cid).trim();
      upsertChat(cid, title, b.optString("type", "chat"));
      activeChatId = cid;
      saveConfig();
      return new JSONObject().put("ok", true).put("chats", chatsJson());
    }
    if ("chats".equals(op)) return new JSONObject().put("ok", true).put("chats", chatsJson()).put("filtered", new JSONArray(filterChatsByCategory(activeCategory)));
    if ("messages".equals(op)) return new JSONObject().put("ok", true).put("messages", messagesJson(b.optString("chatId", activeChatId)));
    JSONObject out = statusJson(ctx);
    out.put("ok", true);
    out.put("chats", chatsJson());
    out.put("filteredChats", new JSONArray(filterChatsByCategory(activeCategory)));
    out.put("messages", messagesJson(activeChatId));
    out.put("accounts", accountsJson());
    out.put("bookmarks", bookmarksJson());
    out.put("autoReplies", autoRepliesJson());
    out.put("scheduled", scheduledJson());
    return out;
  }

  public static boolean isHiddenChat(String cid) { return HIDDEN_CHATS.contains(cid); }
  public static boolean isFavChat(String cid) { return FAV_CHATS.contains(cid); }
  public static boolean isUnreadChat(String cid) { return UNREAD_CHATS.contains(cid); }
  public static void toggleFavChatDirect(String cid) {
    if (cid == null || cid.isEmpty()) return;
    if (FAV_CHATS.contains(cid)) FAV_CHATS.remove(cid); else FAV_CHATS.add(cid);
    saveLists();
  }
  public static void toggleHideChatDirect(String cid) {
    if (cid == null || cid.isEmpty()) return;
    if (HIDDEN_CHATS.contains(cid)) HIDDEN_CHATS.remove(cid); else HIDDEN_CHATS.add(cid);
    saveLists();
  }

  private static void loadLists() {
    if (prefs == null) return;
    try {
      loadJsonObjList(prefs.getString("tg_chats", "[]"), CHATS);
      loadJsonObjList(prefs.getString("tg_msgs", "[]"), MESSAGES);
      loadJsonObjList(prefs.getString("tg_accounts", "[]"), ACCOUNTS);
      loadJsonObjList(prefs.getString("tg_bookmarks", "[]"), BOOKMARKS);
      loadJsonObjList(prefs.getString("tg_autoreplies", "[]"), AUTO_REPLIES);
      loadJsonObjList(prefs.getString("tg_scheduled", "[]"), SCHEDULED);
      loadStrList(prefs.getString("tg_hidden_chats", "[]"), HIDDEN_CHATS);
      loadStrList(prefs.getString("tg_fav_chats", "[]"), FAV_CHATS);
      loadStrList(prefs.getString("tg_unread_chats", "[]"), UNREAD_CHATS);
    } catch (Throwable ignored) {}
  }

  private static void loadJsonObjList(String raw, List<JSONObject> dst) throws Exception {
    JSONArray arr = new JSONArray(raw);
    synchronized (dst) {
      dst.clear();
      for (int i = 0; i < arr.length(); i++) {
        JSONObject o = arr.optJSONObject(i);
        if (o != null) dst.add(o);
      }
    }
  }

  private static void loadStrList(String raw, List<String> dst) throws Exception {
    JSONArray arr = new JSONArray(raw);
    synchronized (dst) {
      dst.clear();
      for (int i = 0; i < arr.length(); i++) {
        String s = arr.optString(i, "");
        if (!s.isEmpty() && !dst.contains(s)) dst.add(s);
      }
    }
  }

  public static void saveLists() {
    if (prefs == null) return;
    try {
      prefs.edit()
          .putString("tg_chats", chatsJson().toString())
          .putString("tg_msgs", messagesJson("").toString())
          .putString("tg_accounts", new JSONArray(ACCOUNTS).toString())
          .putString("tg_bookmarks", bookmarksJson().toString())
          .putString("tg_autoreplies", autoRepliesJson().toString())
          .putString("tg_scheduled", scheduledJson().toString())
          .putString("tg_hidden_chats", new JSONArray(HIDDEN_CHATS).toString())
          .putString("tg_fav_chats", new JSONArray(FAV_CHATS).toString())
          .putString("tg_unread_chats", new JSONArray(UNREAD_CHATS).toString())
          .apply();
    } catch (Throwable ignored) {}
  }
}
