package app.tvagent;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Soul Engine v4.8 — Unrestricted customizable layout, dock placement, display styles,
 * unlimited toolbar/quick pins, gestures, Speed Dial density, typography, and CSS Element Blocker.
 */
public class SoulEngine {
    public static final List<String> ALL_TOOLBAR_BUTTONS = Arrays.asList(
            "back", "forward", "reload", "home", "aihub", "tabs", "menu",
            "bookmark", "darkPage", "reader", "media", "cleanCopy",
            "elementPicker", "recipes", "superHub", "translate", "split"
    );

    public static final List<String> ALL_MENU_ITEMS = Arrays.asList(
            "soulCustomizer", "stealthEngine", "telegramNative", "instagramLite", "macrosVault",
            "elementPicker", "recipes", "xhrCapture", "splitPresets",
            "aiAsk", "superHub", "mediaSniffer", "bookmarks", "history", "downloads",
            "readerMode", "darkPage", "desktopSite", "customCssJs", "siteShield",
            "elementBlocker", "cleanCopy", "userscripts", "tts", "perf"
    );

    public static final String[] ALL_GESTURES = new String[]{
            "none", "back", "forward", "reload", "newTab", "closeTab",
            "openAiHub", "openTabs", "toggleReader", "scrollTop", "scrollBottom",
            "elementPicker", "recipes", "superHub"
    };

    public static final String[] ALL_FLOATING_ACTIONS = new String[]{
            "openAiHub", "newTab", "openTabs", "toggleReader", "back",
            "mediaSniffer", "soulCustomizer", "elementPicker", "recipes", "superHub", "none"
    };

    public static final String[] ALL_BAR_POSITIONS = new String[]{
            "bottom", "top", "left", "right", "floating"
    };

    public static final String[] ALL_MENU_LAYOUTS = new String[]{
            "sheet", "grid", "compact", "sidebar", "radial"
    };

    // Navigation & Unrestricted Dock Positioning + Menu Styles
    public static volatile String barPosition = "bottom"; // bottom | top | left | right | floating
    public static volatile int barX = 50; // free X percent when floating (0..100)
    public static volatile int barY = 92; // free Y percent when floating (0..100)
    public static volatile String menuLayout = "sheet"; // sheet | grid | compact | sidebar | radial
    public static volatile int menuColumns = 2; // 1..5
    public static volatile boolean autoHideBars = false;
    public static final List<String> toolbarButtons = new ArrayList<>();
    public static final List<String> quickPins = new ArrayList<>();

    // Menu ordering and hidden items (unrestricted)
    public static final List<String> menuOrder = new ArrayList<>();
    public static final Set<String> hiddenMenuItems = new HashSet<>();

    // Swipe gestures + Floating Quick Orb (free coordinates anywhere on screen)
    public static volatile String gestureLeft = "forward";
    public static volatile String gestureRight = "back";
    public static volatile String doubleTapBar = "reload";
    public static volatile boolean floatingEnabled = true;
    public static volatile String floatingSide = "right"; // right | left | free
    public static volatile int floatingX = 92; // 0..100%
    public static volatile int floatingY = 82; // 0..100%
    public static volatile String floatingAction = "openAiHub";

    // Speed Dial customization (2..8 cols)
    public static volatile int speedDialCols = 4;
    public static volatile String speedDialBg = "#0B0D12";
    public static volatile String speedDialWallpaper = "";
    public static volatile boolean showBookmarks = true;
    public static volatile boolean showRecent = true;
    public static volatile boolean showFeed = true;

    // Typography & Dark Theme tuning
    public static volatile String webFont = "default"; // default | sans | serif | mono
    public static volatile int darkContrast = 100;     // 70..130

    // Persistent CSS selectors hidden across websites (Element Blocker)
    public static final List<String> blockedSelectors = new ArrayList<>();

    static {
        resetDefaults();
    }

    public static synchronized void resetDefaults() {
        barPosition = "bottom";
        barX = 50;
        barY = 92;
        menuLayout = "sheet";
        menuColumns = 2;
        autoHideBars = false;
        toolbarButtons.clear();
        toolbarButtons.addAll(Arrays.asList("back", "aihub", "tabs", "elementPicker", "menu"));
        quickPins.clear();
        quickPins.addAll(Arrays.asList("aiAsk", "recipes", "elementPicker", "splitPresets"));
        menuOrder.clear();
        menuOrder.addAll(ALL_MENU_ITEMS);
        hiddenMenuItems.clear();
        gestureLeft = "forward";
        gestureRight = "back";
        doubleTapBar = "reload";
        floatingEnabled = true;
        floatingSide = "right";
        floatingX = 92;
        floatingY = 82;
        floatingAction = "openAiHub";
        speedDialCols = 4;
        speedDialBg = "#0B0D12";
        speedDialWallpaper = "";
        showBookmarks = true;
        showRecent = true;
        showFeed = true;
        webFont = "default";
        darkContrast = 100;
        blockedSelectors.clear();
    }

    public static synchronized JSONObject toJson() {
        JSONObject o = new JSONObject();
        try {
            o.put("barPosition", barPosition);
            o.put("barX", barX);
            o.put("barY", barY);
            o.put("menuLayout", menuLayout);
            o.put("menuColumns", menuColumns);
            o.put("autoHideBars", autoHideBars);
            o.put("toolbarButtons", new JSONArray(toolbarButtons));
            o.put("quickPins", new JSONArray(quickPins));
            o.put("menuOrder", new JSONArray(menuOrder));
            o.put("hiddenMenuItems", new JSONArray(hiddenMenuItems));
            o.put("gestureLeft", gestureLeft);
            o.put("gestureRight", gestureRight);
            o.put("doubleTapBar", doubleTapBar);
            o.put("floatingEnabled", floatingEnabled);
            o.put("floatingSide", floatingSide);
            o.put("floatingX", floatingX);
            o.put("floatingY", floatingY);
            o.put("floatingAction", floatingAction);
            o.put("speedDialCols", speedDialCols);
            o.put("speedDialBg", speedDialBg);
            o.put("speedDialWallpaper", speedDialWallpaper);
            o.put("showBookmarks", showBookmarks);
            o.put("showRecent", showRecent);
            o.put("showFeed", showFeed);
            o.put("webFont", webFont);
            o.put("darkContrast", darkContrast);
            o.put("blockedSelectors", new JSONArray(blockedSelectors));
        } catch (Exception ignored) { }
        return o;
    }

    public static synchronized void fromJson(JSONObject o) {
        if (o == null) return;
        String bp = o.optString("barPosition", barPosition);
        if (Arrays.asList(ALL_BAR_POSITIONS).contains(bp)) barPosition = bp;
        barX = Math.max(0, Math.min(100, o.optInt("barX", barX)));
        barY = Math.max(0, Math.min(100, o.optInt("barY", barY)));

        String ml = o.optString("menuLayout", menuLayout);
        if (Arrays.asList(ALL_MENU_LAYOUTS).contains(ml)) menuLayout = ml;
        menuColumns = Math.max(1, Math.min(5, o.optInt("menuColumns", menuColumns)));

        autoHideBars = o.optBoolean("autoHideBars", autoHideBars);

        // Unrestricted toolbar buttons: allow any subset or all buttons
        JSONArray tb = o.optJSONArray("toolbarButtons");
        if (tb != null && tb.length() > 0) {
            toolbarButtons.clear();
            for (int i = 0; i < tb.length(); i++) {
                String k = tb.optString(i, "");
                if (!k.isEmpty() && !toolbarButtons.contains(k)) toolbarButtons.add(k);
            }
            if (toolbarButtons.isEmpty()) toolbarButtons.addAll(Arrays.asList("back", "menu"));
        }

        JSONArray qp = o.optJSONArray("quickPins");
        if (qp != null) {
            quickPins.clear();
            for (int i = 0; i < qp.length(); i++) {
                String k = qp.optString(i, "").trim();
                if (!k.isEmpty() && !quickPins.contains(k)) quickPins.add(k);
            }
        }

        JSONArray mo = o.optJSONArray("menuOrder");
        if (mo != null && mo.length() > 0) {
            menuOrder.clear();
            for (int i = 0; i < mo.length(); i++) {
                String k = mo.optString(i, "");
                if (!k.isEmpty() && !menuOrder.contains(k)) menuOrder.add(k);
            }
            for (String m : ALL_MENU_ITEMS) {
                if (!menuOrder.contains(m)) menuOrder.add(m);
            }
        }

        JSONArray hm = o.optJSONArray("hiddenMenuItems");
        if (hm != null) {
            hiddenMenuItems.clear();
            for (int i = 0; i < hm.length(); i++) hiddenMenuItems.add(hm.optString(i, ""));
        }

        gestureLeft = o.optString("gestureLeft", gestureLeft);
        gestureRight = o.optString("gestureRight", gestureRight);
        doubleTapBar = o.optString("doubleTapBar", doubleTapBar);
        floatingEnabled = o.optBoolean("floatingEnabled", floatingEnabled);
        String fs = o.optString("floatingSide", floatingSide);
        floatingSide = ("left".equals(fs) || "right".equals(fs) || "free".equals(fs)) ? fs : "right";
        floatingX = Math.max(2, Math.min(96, o.optInt("floatingX", floatingX)));
        floatingY = Math.max(5, Math.min(95, o.optInt("floatingY", floatingY)));
        floatingAction = o.optString("floatingAction", floatingAction);

        speedDialCols = Math.max(2, Math.min(8, o.optInt("speedDialCols", speedDialCols)));
        speedDialBg = o.optString("speedDialBg", speedDialBg);
        speedDialWallpaper = o.optString("speedDialWallpaper", speedDialWallpaper);
        showBookmarks = o.optBoolean("showBookmarks", showBookmarks);
        showRecent = o.optBoolean("showRecent", showRecent);
        showFeed = o.optBoolean("showFeed", showFeed);

        String wf = o.optString("webFont", webFont);
        webFont = ("sans".equals(wf) || "serif".equals(wf) || "mono".equals(wf)) ? wf : "default";
        darkContrast = Math.max(70, Math.min(130, o.optInt("darkContrast", darkContrast)));

        JSONArray bs = o.optJSONArray("blockedSelectors");
        if (bs != null) {
            blockedSelectors.clear();
            for (int i = 0; i < bs.length(); i++) {
                String s = bs.optString(i, "").trim();
                if (!s.isEmpty() && !blockedSelectors.contains(s)) blockedSelectors.add(s);
            }
        }
    }

    public static synchronized void save() {
        if (App.prefs == null) return;
        App.prefs.edit().putString("soul_config", toJson().toString()).apply();
    }

    public static synchronized void load() {
        if (App.prefs == null) return;
        try {
            String raw = App.prefs.getString("soul_config", "");
            if (!raw.isEmpty()) fromJson(new JSONObject(raw));
        } catch (Exception ignored) { }
    }

    /** Unrestricted toolbar button toggle (minimum 1 button to keep navigation accessible). */
    public static synchronized void toggleToolbarButton(String btnId) {
        if (!ALL_TOOLBAR_BUTTONS.contains(btnId)) return;
        if (toolbarButtons.contains(btnId)) {
            if (toolbarButtons.size() > 1) toolbarButtons.remove(btnId);
        } else {
            toolbarButtons.add(btnId);
        }
        save();
    }

    public static synchronized void moveToolbarButton(String btnId, int delta) {
        int idx = toolbarButtons.indexOf(btnId);
        int target = idx + delta;
        if (idx >= 0 && target >= 0 && target < toolbarButtons.size()) {
            Collections.swap(toolbarButtons, idx, target);
            save();
        }
    }

    public static synchronized void toggleQuickPin(String actionId) {
        if (actionId == null || actionId.trim().isEmpty()) return;
        String clean = actionId.trim();
        if (quickPins.contains(clean)) quickPins.remove(clean);
        else quickPins.add(clean);
        save();
    }

    public static synchronized void toggleHiddenMenuItem(String key) {
        if (hiddenMenuItems.contains(key)) hiddenMenuItems.remove(key);
        else hiddenMenuItems.add(key);
        save();
    }

    public static synchronized void moveMenuItem(String key, int delta) {
        int idx = menuOrder.indexOf(key);
        int target = idx + delta;
        if (idx >= 0 && target >= 0 && target < menuOrder.size()) {
            Collections.swap(menuOrder, idx, target);
            save();
        }
    }

    public static synchronized void addBlockedSelector(String sel) {
        if (sel == null) return;
        String clean = sel.trim();
        if (!clean.isEmpty() && !blockedSelectors.contains(clean)) {
            blockedSelectors.add(clean);
            save();
        }
    }

    public static synchronized void removeBlockedSelector(String sel) {
        blockedSelectors.remove(sel);
        save();
    }

    /** Generates clean JS injection snippet for Element Blocker, Web Font override & Dark Contrast. */
    public static synchronized String buildStylingJs(boolean darkPage) {
        StringBuilder sb = new StringBuilder("(function(){try{");
        if (!blockedSelectors.isEmpty()) {
            StringBuilder selCss = new StringBuilder();
            for (int i = 0; i < blockedSelectors.size(); i++) {
                if (i > 0) selCss.append(",");
                selCss.append(blockedSelectors.get(i).replace("'", ""));
            }
            sb.append("var bs=document.getElementById('__soul_blk')||document.createElement('style');bs.id='__soul_blk';bs.textContent=")
              .append(JSONObject.quote(selCss + "{display:none!important;visibility:hidden!important}"))
              .append(";(document.head||document.documentElement).appendChild(bs);");
        }
        if (!"default".equals(webFont)) {
            String ff = "serif".equals(webFont) ? "Georgia,serif"
                    : ("mono".equals(webFont) ? "monospace" : "system-ui,-apple-system,sans-serif");
            sb.append("var wf=document.getElementById('__soul_font')||document.createElement('style');wf.id='__soul_font';wf.textContent='body,p,div,span,a,li,td,th{font-family:")
              .append(ff).append("!important}';(document.head||document.documentElement).appendChild(wf);");
        }
        if (darkPage && darkContrast != 100) {
            sb.append("document.documentElement.style.filter='invert(1) hue-rotate(180deg) contrast(")
              .append(darkContrast).append("%)';");
        }
        sb.append("}catch(e){}})();");
        return sb.toString();
    }
}
