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
 * Native Telegram section backend:
 * 1) Pure-Java HTTPS Bot API client (getMe, getUpdates, sendMessage, getChat)
 * 2) Dynamic armeabi-v7a libtdjson.so TDLib availability probe for full MTProto user accounts
 * 3) Persistent local chat/channel/message timeline + agent /tg route integration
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

  private static SharedPreferences prefs;
  private static final List<JSONObject> CHATS = Collections.synchronizedList(new ArrayList<JSONObject>());
  private static final List<JSONObject> MESSAGES = Collections.synchronizedList(new ArrayList<JSONObject>());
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
    loadLists();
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
        upsertChat(cid, title, chat != null ? chat.optString("type", "private") : "private");
        String text = msg.optString("text", "");
        if (text.isEmpty()) text = msg.optString("caption", "[media]");
        JSONObject from = msg.optJSONObject("from");
        String sender = from != null ? (!from.optString("username", "").isEmpty() ? "@" + from.optString("username", "") : from.optString("first_name", "User")) : title;
        appendMessage(cid, sender, text, false, msg.optLong("date", System.currentTimeMillis() / 1000L) * 1000L);
        added++;
      }
      saveConfig();
      saveLists();
    }
    JSONObject out = new JSONObject();
    out.put("ok", true);
    out.put("added", added);
    out.put("chats", chatsJson());
    out.put("messages", messagesJson(activeChatId));
    return out;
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
      upsertChat(chatId, chatId, "chat");
      appendMessage(chatId, botUsername.isEmpty() ? "Me" : botUsername, text, true, System.currentTimeMillis());
      saveConfig();
      saveLists();
    }
    return r;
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
        while (CHATS.size() > 60) CHATS.remove(CHATS.size() - 1);
      } catch (Throwable ignored) {}
    }
    if (activeChatId.isEmpty()) activeChatId = id;
    saveLists();
  }

  private static void appendMessage(String chatId, String sender, String text, boolean outgoing, long ts) {
    synchronized (MESSAGES) {
      try {
        JSONObject m = new JSONObject();
        m.put("chatId", chatId);
        m.put("sender", sender);
        m.put("text", text);
        m.put("outgoing", outgoing);
        m.put("ts", ts);
        MESSAGES.add(m);
        while (MESSAGES.size() > 250) MESSAGES.remove(0);
      } catch (Throwable ignored) {}
    }
  }

  public static JSONArray chatsJson() {
    JSONArray a = new JSONArray();
    synchronized (CHATS) {
      for (int i = 0; i < CHATS.size(); i++) a.put(CHATS.get(i));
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
      if (b.has("activeChatId")) activeChatId = b.optString("activeChatId", activeChatId);
      saveConfig();
      JSONObject out = statusJson(ctx);
      out.put("ok", true);
      return out;
    }
    if ("verify".equals(op)) return verifyBot();
    if ("sync".equals(op)) return syncUpdates();
    if ("send".equals(op)) return sendMessage(b.optString("chatId", activeChatId), b.optString("text", ""));
    if ("addChat".equals(op)) {
      String cid = b.optString("chatId", "").trim();
      String title = b.optString("title", cid).trim();
      upsertChat(cid, title, b.optString("type", "chat"));
      activeChatId = cid;
      saveConfig();
      return new JSONObject().put("ok", true).put("chats", chatsJson());
    }
    if ("chats".equals(op)) return new JSONObject().put("ok", true).put("chats", chatsJson());
    if ("messages".equals(op)) return new JSONObject().put("ok", true).put("messages", messagesJson(b.optString("chatId", activeChatId)));
    JSONObject out = statusJson(ctx);
    out.put("ok", true);
    out.put("chats", chatsJson());
    out.put("messages", messagesJson(activeChatId));
    return out;
  }

  private static void loadLists() {
    if (prefs == null) return;
    try {
      JSONArray ca = new JSONArray(prefs.getString("tg_chats", "[]"));
      synchronized (CHATS) {
        CHATS.clear();
        for (int i = 0; i < ca.length(); i++) {
          JSONObject o = ca.optJSONObject(i);
          if (o != null) CHATS.add(o);
        }
      }
      JSONArray ma = new JSONArray(prefs.getString("tg_msgs", "[]"));
      synchronized (MESSAGES) {
        MESSAGES.clear();
        for (int i = 0; i < ma.length(); i++) {
          JSONObject o = ma.optJSONObject(i);
          if (o != null) MESSAGES.add(o);
        }
      }
    } catch (Throwable ignored) {}
  }

  private static void saveLists() {
    if (prefs == null) return;
    try {
      prefs.edit()
          .putString("tg_chats", chatsJson().toString())
          .putString("tg_msgs", messagesJson("").toString())
          .apply();
    } catch (Throwable ignored) {}
  }
}
