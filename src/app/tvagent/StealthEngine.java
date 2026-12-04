package app.tvagent;

import android.content.SharedPreferences;
import android.os.Build;
import android.webkit.WebSettings;
import android.webkit.WebView;
import org.json.JSONObject;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.Locale;
import java.util.Random;
import java.util.Set;

/**
 * Anti-bot stealth & humanization engine tailored for ARMv7 2GB Android WebView.
 * Removes '; wv)', aligns navigator.userAgentData, suppresses X-Requested-With
 * via safe Chromium reflection, pauses automation on challenge pages, and
 * humanizes pointer/scroll actions.
 */
public final class StealthEngine {

  public static volatile boolean cleanMobileUa = true;
  public static volatile boolean hideWebdriver = true;
  public static volatile boolean hideTw = true;
  public static volatile boolean earlyInject = true;
  public static volatile boolean stripXrw = true;
  public static volatile boolean challengeSafe = true;
  public static volatile boolean humanJitter = true;
  public static volatile boolean humanSwipe = true;
  public static volatile boolean charTyping = false;

  private static final Random RNG = new Random();

  private StealthEngine() {}

  public static void load(SharedPreferences sp) {
    if (sp == null) return;
    cleanMobileUa = sp.getBoolean("st_clean_ua", true);
    hideWebdriver = sp.getBoolean("st_hide_wd", true);
    hideTw = sp.getBoolean("st_hide_tw", true);
    earlyInject = sp.getBoolean("st_early", true);
    stripXrw = sp.getBoolean("st_strip_xrw", true);
    challengeSafe = sp.getBoolean("st_chal_safe", true);
    humanJitter = sp.getBoolean("st_jitter", true);
    humanSwipe = sp.getBoolean("st_swipe", true);
    charTyping = sp.getBoolean("st_char_type", false);
  }

  public static void save(SharedPreferences.Editor ed) {
    if (ed == null) return;
    ed.putBoolean("st_clean_ua", cleanMobileUa);
    ed.putBoolean("st_hide_wd", hideWebdriver);
    ed.putBoolean("st_hide_tw", hideTw);
    ed.putBoolean("st_early", earlyInject);
    ed.putBoolean("st_strip_xrw", stripXrw);
    ed.putBoolean("st_chal_safe", challengeSafe);
    ed.putBoolean("st_jitter", humanJitter);
    ed.putBoolean("st_swipe", humanSwipe);
    ed.putBoolean("st_char_type", charTyping);
  }

  public static JSONObject toJson() {
    JSONObject o = new JSONObject();
    try {
      o.put("cleanMobileUa", cleanMobileUa);
      o.put("hideWebdriver", hideWebdriver);
      o.put("hideTw", hideTw);
      o.put("earlyInject", earlyInject);
      o.put("stripXrw", stripXrw);
      o.put("challengeSafe", challengeSafe);
      o.put("humanJitter", humanJitter);
      o.put("humanSwipe", humanSwipe);
      o.put("charTyping", charTyping);
    } catch (Throwable ignored) {}
    return o;
  }

  public static void fromJson(JSONObject o) {
    if (o == null) return;
    if (o.has("cleanMobileUa")) cleanMobileUa = o.optBoolean("cleanMobileUa", cleanMobileUa);
    if (o.has("hideWebdriver")) hideWebdriver = o.optBoolean("hideWebdriver", hideWebdriver);
    if (o.has("hideTw")) hideTw = o.optBoolean("hideTw", hideTw);
    if (o.has("earlyInject")) earlyInject = o.optBoolean("earlyInject", earlyInject);
    if (o.has("stripXrw")) stripXrw = o.optBoolean("stripXrw", stripXrw);
    if (o.has("challengeSafe")) challengeSafe = o.optBoolean("challengeSafe", challengeSafe);
    if (o.has("humanJitter")) humanJitter = o.optBoolean("humanJitter", humanJitter);
    if (o.has("humanSwipe")) humanSwipe = o.optBoolean("humanSwipe", humanSwipe);
    if (o.has("charTyping")) charTyping = o.optBoolean("charTyping", charTyping);
    try { Store.saveSettings(); } catch (Throwable ignored) {}
  }

  public static String cleanUserAgent(String rawUa) {
    if (rawUa == null || rawUa.isEmpty()) return "";
    if (!cleanMobileUa) return rawUa;
    String ua = rawUa.replace("; wv)", ")");
    ua = ua.replace("; wv ", " ");
    ua = ua.replace("; wv", "");
    ua = ua.replace("Version/4.0 ", "");
    return ua;
  }

  public static String cleanMobileUa() {
    return cleanUserAgent(
        "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36");
  }

  public static void applyWebViewStealth(WebView w, WebSettings s) {
    if (w == null || s == null) return;
    if (cleanMobileUa) {
      try {
        String cur = s.getUserAgentString();
        String cleaned = cleanUserAgent(cur);
        if (!cleaned.equals(cur)) s.setUserAgentString(cleaned);
      } catch (Throwable ignored) {}
    }
    if (!stripXrw) return;
    // Try Chromium / AndroidX safe reflection for disabling X-Requested-With without compile-time SDK > 28 dependency
    try {
      Method m = s.getClass().getMethod("setRequestedWithHeaderOriginAllowList", Set.class);
      m.invoke(s, Collections.emptySet());
    } catch (Throwable ignored) {}
    try {
      Class<?> wsc = Class.forName("androidx.webkit.WebSettingsCompat");
      Method m2 = wsc.getMethod("setRequestedWithHeaderOriginAllowList", WebSettings.class, Set.class);
      m2.invoke(null, s, Collections.emptySet());
    } catch (Throwable ignored) {}
    try {
      Method m3 = s.getClass().getMethod("setAppCacheEnabled", boolean.class);
      m3.invoke(s, false);
    } catch (Throwable ignored) {}
  }

  public static boolean isChallengeUrl(String url) {
    if (!challengeSafe || url == null || url.isEmpty()) return false;
    String u = url.toLowerCase(Locale.US);
    return u.contains("challenges.cloudflare.com")
        || u.contains("/cdn-cgi/challenge-platform")
        || u.contains("hcaptcha.com")
        || u.contains("recaptcha/api2/bframe")
        || u.contains("arkoselabs.com")
        || u.contains("turnstile");
  }

  public static String extractChromeMajor(String ua) {
    if (ua == null) return "124";
    int idx = ua.indexOf("Chrome/");
    if (idx < 0) return "124";
    int s = idx + 7;
    int e = s;
    while (e < ua.length() && Character.isDigit(ua.charAt(e))) e++;
    if (e > s) return ua.substring(s, e);
    return "124";
  }

  public static String buildEarlyStealthJs(String ua, boolean desktop) {
    StringBuilder js = new StringBuilder(1200);
    js.append("(function(){");
    js.append("window.__twHideTw=").append(hideTw ? "true" : "false").append(";");
    js.append("window.__twNetCapOn=").append(App.netCapOn ? "true" : "false").append(";");
    js.append("window.__twHumanType=").append(charTyping ? "true" : "false").append(";");
    if (hideWebdriver) {
      js.append("try{");
      js.append("var np=Object.getPrototypeOf(navigator);");
      js.append("try{Object.defineProperty(np,'webdriver',{get:function(){return undefined;},configurable:true});}catch(e1){}");
      js.append("try{Object.defineProperty(navigator,'webdriver',{get:function(){return undefined;},configurable:true});}catch(e2){}");
      js.append("if(!window.chrome){window.chrome={};}");
      js.append("if(!window.chrome.runtime){window.chrome.runtime={PlatformOs:{ANDROID:'android',LINUX:'linux'},id:undefined};}");
      js.append("if(!navigator.deviceMemory){try{Object.defineProperty(navigator,'deviceMemory',{get:function(){return 4;},configurable:true});}catch(e3){}}");
      js.append("if(!navigator.hardwareConcurrency||navigator.hardwareConcurrency<2){try{Object.defineProperty(navigator,'hardwareConcurrency',{get:function(){return 4;},configurable:true});}catch(e4){}}");
      String ver = extractChromeMajor(ua);
      String plat = desktop ? "Linux x86_64" : "Android";
      js.append("var _uaData={brands:[{brand:'Chromium',version:'").append(ver).append("'},{brand:'Google Chrome',version:'").append(ver).append("'},{brand:'Not-A.Brand',version:'99'}],mobile:").append(desktop ? "false" : "true").append(",platform:'").append(plat).append("',getHighEntropyValues:function(h){return Promise.resolve({brands:this.brands,mobile:this.mobile,platform:this.platform,platformVersion:'").append(Build.VERSION.RELEASE != null ? Build.VERSION.RELEASE.replace("'", "") : "10").append("',architecture:'arm',model:'").append(desktop ? "" : Build.MODEL.replace("'", "")).append("',uaFullVersion:'").append(ver).append(".0.0.0'});},toJSON:function(){return {brands:this.brands,mobile:this.mobile,platform:this.platform};}};");
      js.append("try{Object.defineProperty(navigator,'userAgentData',{get:function(){return _uaData;},configurable:true});}catch(e5){}");
      js.append("}catch(e){}");
    }
    js.append("})();");
    return js.toString();
  }

  public static float jitterCoord(float v, float maxPx) {
    if (!humanJitter || maxPx <= 0f) return v;
    float delta = (RNG.nextFloat() * 2f - 1f) * maxPx;
    float out = v + delta;
    return out < 1f ? 1f : out;
  }

  public static long randDurationMs(long baseMs, long spreadMs) {
    if (!humanJitter || spreadMs <= 0) return baseMs;
    long d = baseMs + (long) (RNG.nextFloat() * spreadMs) - (spreadMs / 2L);
    return Math.max(45L, d);
  }
}
