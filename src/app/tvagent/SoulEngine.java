package app.tvagent;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;

/**
 * Soul Browser-grade customization state, persistence, and CSS/element-blocker generator.
 * Pure Java 8 / zero external dependencies.
 */
public class SoulEngine {
    public static volatile String barPosition = "bottom"; // bottom | top
    public static volatile boolean autoHideBars = false;

    public static final ArrayList<String> toolbarButtons = new ArrayList<>();
    public static final ArrayList<String> menuOrder = new ArrayList<>();
    public static final HashSet<String> hiddenMenuItems = new HashSet<>();

    public static volatile String gestureLeft = "forward";
    public static volatile String gestureRight = "back";
    public static volatile String doubleTapBar = "reload";

    public static volatile boolean floatingEnabled = false;
    public static volatile String floatingSide = "right"; // right | left
    public static volatile String floatingAction = "scrollTop";

    public static volatile int speedDialCols = 4; // 3 | 4 | 5
    public static volatile String speedDialBg = "zenith"; // zenith | mesh | aurora | custom
    public static volatile String speedDialWallpaper = "";
    public static volatile boolean showBookmarks = true;
    public static volatile boolean showRecent = true;
    public static volatile boolean showFeed = true;

    public static volatile String webFont = "default"; // default | sans | serif | mono
    public static volatile int darkContrast = 105;
    public static final ArrayList<String> blockedSelectors = new ArrayList<>();

    public static final String[] ALL_TOOLBAR_BUTTONS = new String[]{
        "back", "forward", "reload", "home", "aihub", "tabs", "bookmark", "darkPage", "reader", "media", "cleanCopy", "menu"
    };

    public static final String[] ALL_MENU_ITEMS = new String[]{
        "soulCustomizer", "mediaSniffer", "bookmarks", "history", "downloads",
        "readerMode", "darkPage", "desktopSite", "customCssJs", "siteShield", "elementBlocker", "cleanCopy"
    };

    public static final String[] ALL_GESTURES = new String[]{
        "none", "back", "forward", "reload", "newTab", "closeTab", "openAiHub", "openTabs", "scrollTop", "scrollBottom", "toggleReader"
    };

    public static final String[] ALL_FLOATING_ACTIONS = new String[]{
        "scrollTop", "scrollBottom", "back", "newTab", "openAiHub", "mediaSniffer", "soulCustomizer"
    };

    static {
        applyDefaults();
    }

    public static synchronized void applyDefaults() {
        barPosition = "bottom";
        autoHideBars = false;
        toolbarButtons.clear();
        Collections.addAll(toolbarButtons, "back", "reload", "aihub", "tabs", "media", "menu");
        menuOrder.clear();
        Collections.addAll(menuOrder, ALL_MENU_ITEMS);
        hiddenMenuItems.clear();
        gestureLeft = "forward";
        gestureRight = "back";
        doubleTapBar = "reload";
        floatingEnabled = false;
        floatingSide = "right";
        floatingAction = "scrollTop";
        speedDialCols = 4;
        speedDialBg = "zenith";
        speedDialWallpaper = "";
        showBookmarks = true;
        showRecent = true;
        showFeed = true;
        webFont = "default";
        darkContrast = 105;
        blockedSelectors.clear();
    }

    public static synchronized void resetDefaults() {
        applyDefaults();
        save();
    }

    public static synchronized void load() {
        applyDefaults();
        if (App.prefs == null) return;
        String raw = App.prefs.getString("soul_config", "");
        if (raw == null || raw.isEmpty()) return;
        try {
            fromJson(new JSONObject(raw));
        } catch (Exception ignored) { }
    }

    public static synchronized void save() {
        if (App.prefs == null) return;
        try {
            App.prefs.edit().putString("soul_config", toJson().toString()).apply();
        } catch (Exception ignored) { }
    }

    public static synchronized JSONObject toJson() {
        JSONObject o = new JSONObject();
        try {
            o.put("barPosition", barPosition);
            o.put("autoHideBars", autoHideBars);

            JSONArray tb = new JSONArray();
            for (String b : toolbarButtons) tb.put(b);
            o.put("toolbarButtons", tb);

            JSONArray mo = new JSONArray();
            for (String m : menuOrder) mo.put(m);
            o.put("menuOrder", mo);

            JSONArray hm = new JSONArray();
            for (String h : hiddenMenuItems) hm.put(h);
            o.put("hiddenMenuItems", hm);

            o.put("gestureLeft", gestureLeft);
            o.put("gestureRight", gestureRight);
            o.put("doubleTapBar", doubleTapBar);
            o.put("floatingEnabled", floatingEnabled);
            o.put("floatingSide", floatingSide);
            o.put("floatingAction", floatingAction);
            o.put("speedDialCols", speedDialCols);
            o.put("speedDialBg", speedDialBg);
            o.put("speedDialWallpaper", speedDialWallpaper);
            o.put("showBookmarks", showBookmarks);
            o.put("showRecent", showRecent);
            o.put("showFeed", showFeed);
            o.put("webFont", webFont);
            o.put("darkContrast", darkContrast);

            JSONArray bs = new JSONArray();
            for (String s : blockedSelectors) bs.put(s);
            o.put("blockedSelectors", bs);
        } catch (Exception ignored) { }
        return o;
    }

    public static synchronized void fromJson(JSONObject o) {
        if (o == null) return;
        barPosition = "top".equals(o.optString("barPosition", "bottom")) ? "top" : "bottom";
        autoHideBars = o.optBoolean("autoHideBars", false);

        JSONArray tb = o.optJSONArray("toolbarButtons");
        if (tb != null && tb.length() > 0) {
            toolbarButtons.clear();
            for (int i = 0; i < tb.length() && toolbarButtons.size() < 7; i++) {
                String v = tb.optString(i, "");
                if (!v.isEmpty() && !toolbarButtons.contains(v)) toolbarButtons.add(v);
            }
            if (!toolbarButtons.contains("menu")) {
                if (toolbarButtons.size() >= 7) toolbarButtons.set(toolbarButtons.size() - 1, "menu");
                else toolbarButtons.add("menu");
            }
        }

        JSONArray mo = o.optJSONArray("menuOrder");
        if (mo != null && mo.length() > 0) {
            ArrayList<String> next = new ArrayList<>();
            for (int i = 0; i < mo.length(); i++) {
                String v = mo.optString(i, "");
                if (!v.isEmpty() && !next.contains(v)) next.add(v);
            }
            for (String defItem : ALL_MENU_ITEMS) {
                if (!next.contains(defItem)) next.add(defItem);
            }
            menuOrder.clear();
            menuOrder.addAll(next);
        }

        JSONArray hm = o.optJSONArray("hiddenMenuItems");
        if (hm != null) {
            hiddenMenuItems.clear();
            for (int i = 0; i < hm.length(); i++) {
                String v = hm.optString(i, "");
                if (!v.isEmpty()) hiddenMenuItems.add(v);
            }
        }

        gestureLeft = o.optString("gestureLeft", gestureLeft);
        gestureRight = o.optString("gestureRight", gestureRight);
        doubleTapBar = o.optString("doubleTapBar", doubleTapBar);
        floatingEnabled = o.optBoolean("floatingEnabled", floatingEnabled);
        floatingSide = "left".equals(o.optString("floatingSide", "right")) ? "left" : "right";
        floatingAction = o.optString("floatingAction", floatingAction);

        int cols = o.optInt("speedDialCols", 4);
        speedDialCols = (cols == 3 || cols == 5) ? cols : 4;
        speedDialBg = o.optString("speedDialBg", "zenith");
        speedDialWallpaper = o.optString("speedDialWallpaper", "");
        showBookmarks = o.optBoolean("showBookmarks", true);
        showRecent = o.optBoolean("showRecent", true);
        showFeed = o.optBoolean("showFeed", true);
        webFont = o.optString("webFont", "default");
        darkContrast = Math.max(75, Math.min(125, o.optInt("darkContrast", 105)));

        JSONArray bs = o.optJSONArray("blockedSelectors");
        if (bs != null) {
            blockedSelectors.clear();
            for (int i = 0; i < bs.length(); i++) {
                String s = bs.optString(i, "").trim();
                if (!s.isEmpty() && !blockedSelectors.contains(s)) blockedSelectors.add(s);
            }
        }
    }

    public static synchronized void toggleToolbarButton(String btn) {
        if ("menu".equals(btn)) return;
        if (toolbarButtons.contains(btn)) {
            if (toolbarButtons.size() > 2) toolbarButtons.remove(btn);
        } else {
            if (toolbarButtons.size() < 7) toolbarButtons.add(btn);
        }
        save();
    }

    public static synchronized void moveToolbarButton(String btn, int delta) {
        int i = toolbarButtons.indexOf(btn);
        int j = i + delta;
        if (i >= 0 && j >= 0 && j < toolbarButtons.size()) {
            Collections.swap(toolbarButtons, i, j);
            save();
        }
    }

    public static synchronized void toggleHiddenMenuItem(String id) {
        if ("soulCustomizer".equals(id)) return;
        if (hiddenMenuItems.contains(id)) hiddenMenuItems.remove(id);
        else hiddenMenuItems.add(id);
        save();
    }

    public static synchronized void moveMenuItem(String id, int delta) {
        int i = menuOrder.indexOf(id);
        int j = i + delta;
        if (i >= 0 && j >= 0 && j < menuOrder.size()) {
            Collections.swap(menuOrder, i, j);
            save();
        }
    }

    public static synchronized void addBlockedSelector(String sel) {
        if (sel == null) return;
        String clean = sel.trim();
        if (clean.isEmpty() || blockedSelectors.contains(clean)) return;
        blockedSelectors.add(clean);
        save();
    }

    public static synchronized void removeBlockedSelector(String sel) {
        blockedSelectors.remove(sel);
        save();
    }

    public static synchronized String buildStylingJs(boolean darkPageActive) {
        StringBuilder css = new StringBuilder();
        if ("sans".equals(webFont)) {
            css.append("*{font-family:sans-serif !important;}");
        } else if ("serif".equals(webFont)) {
            css.append("*{font-family:Georgia,serif !important;}");
        } else if ("mono".equals(webFont)) {
            css.append("*{font-family:monospace !important;}");
        }
        if (darkPageActive && darkContrast != 100) {
            css.append("html{filter:contrast(").append(darkContrast).append("%) !important;}");
        }
        for (String sel : blockedSelectors) {
            String s = sel.trim();
            if (!s.isEmpty()) {
                css.append(s).append("{display:none !important;visibility:hidden !important;}");
            }
        }
        String raw = css.toString();
        if (raw.isEmpty()) return "";
        return "(function(){var s=document.getElementById('__tv_soul_style')||document.createElement('style');"
                + "s.id='__tv_soul_style';s.textContent=" + JSONObject.quote(raw) + ";"
                + "(document.head||document.documentElement).appendChild(s);})();";
    }
}
