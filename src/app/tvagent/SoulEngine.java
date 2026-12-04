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
 * Soul Engine v5.0 — Unrestricted customizable layout, Top/Bottom bar placement,
 * item size/shape/display-type/color styling, long-press drag/actions,
 * unlimited toolbar/quick pins, gestures, Speed Dial density, typography, and CSS Element Blocker.
 */
public class SoulEngine {
    public static final List<String> ALL_TOOLBAR_BUTTONS = Arrays.asList(
            "back", "forward", "reload", "home", "aihub", "tabs", "menu",
            "bookmark", "darkPage", "reader", "media", "cleanCopy",
            "elementPicker", "recipes", "superHub", "translate", "split",
            "soulCustomizer", "stealthEngine", "telegramNative", "instagramLite",
            "macrosVault", "xhrCapture", "splitPresets", "downloads", "bookmarks",
            "history", "customCssJs", "siteShield", "elementBlocker", "userscripts", "tts", "perf"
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

    public static final String[] ALL_ITEM_SIZES = new String[]{
            "xs", "sm", "md", "lg", "xl"
    };

    public static final String[] ALL_ITEM_SHAPES = new String[]{
            "pill", "rounded", "squircle", "square", "sharp"
    };

    public static final String[] ALL_DISPLAY_TYPES = new String[]{
            "list", "icon_label", "icon_only", "label_only", "card"
    };

    public static final String[] ALL_LONG_PRESS_ACTIONS = new String[]{
            "drag_reorder", "open_settings", "pin_top", "pin_bottom", "toggle_hide", "quick_run"
    };

    public static final String[] ALL_BAR_LONG_PRESS_ACTIONS = new String[]{
            "open_settings", "drag_reorder", "remove"
    };

    // Navigation & Unrestricted Dock Positioning + Menu Styles
    public static volatile String barPosition = "bottom"; // bottom | top | left | right | floating
    public static volatile int barX = 50; // free X percent when floating (0..100)
    public static volatile int barY = 92; // free Y percent when floating (0..100)
    public static volatile String menuLayout = "sheet"; // sheet | grid | compact | sidebar | radial
    public static volatile int menuColumns = 2; // 1..5
    public static volatile boolean autoHideBars = false;
    public static final List<String> toolbarButtons = new ArrayList<>();
    public static final List<String> topBarItems = new ArrayList<>();
    public static final List<String> quickPins = new ArrayList<>();

    // Visual styling (Size, Shape, Display Type, Color) + Long-Press Behavior
    public static volatile String menuItemSize = "md"; // xs | sm | md | lg | xl
    public static volatile String menuItemShape = "rounded"; // pill | rounded | squircle | square | sharp
    public static volatile String menuItemDisplayType = "list"; // list | icon_label | icon_only | label_only | card
    public static volatile String menuAccentColor = "#0A84FF";
    public static volatile String barAccentColor = "";
    public static volatile String longPressAction = "drag_reorder"; // drag_reorder | open_settings | pin_top | pin_bottom | toggle_hide | quick_run
    public static volatile boolean longPressDragEnabled = true;
    public static volatile String barLongPressAction = "drag_reorder"; // open_settings | drag_reorder | remove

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
        topBarItems.clear();
        topBarItems.addAll(Arrays.asList("stealthEngine", "downloads"));
        quickPins.clear();
        quickPins.addAll(Arrays.asList("aiAsk", "recipes", "elementPicker", "splitPresets"));
        menuItemSize = "md";
        menuItemShape = "rounded";
        menuItemDisplayType = "list";
        menuAccentColor = "#0A84FF";
        barAccentColor = "";
        longPressAction = "drag_reorder";
        longPressDragEnabled = true;
        barLongPressAction = "drag_reorder";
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
            o.put("topBarItems", new JSONArray(topBarItems));
            o.put("quickPins", new JSONArray(quickPins));
            o.put("menuItemSize", menuItemSize);
            o.put("menuItemShape", menuItemShape);
            o.put("menuItemDisplayType", menuItemDisplayType);
            o.put("menuAccentColor", menuAccentColor);
            o.put("barAccentColor", barAccentColor);
            o.put("longPressAction", longPressAction);
            o.put("longPressDragEnabled", longPressDragEnabled);
            o.put("barLongPressAction", barLongPressAction);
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

        String ms = o.optString("menuItemSize", menuItemSize);
        if (Arrays.asList(ALL_ITEM_SIZES).contains(ms)) menuItemSize = ms;
        String msh = o.optString("menuItemShape", menuItemShape);
        if (Arrays.asList(ALL_ITEM_SHAPES).contains(msh)) menuItemShape = msh;
        String mdt = o.optString("menuItemDisplayType", menuItemDisplayType);
        if (Arrays.asList(ALL_DISPLAY_TYPES).contains(mdt)) menuItemDisplayType = mdt;
        menuAccentColor = o.optString("menuAccentColor", menuAccentColor);
        barAccentColor = o.optString("barAccentColor", barAccentColor);

        String lpa = o.optString("longPressAction", longPressAction);
        if (Arrays.asList(ALL_LONG_PRESS_ACTIONS).contains(lpa)) longPressAction = lpa;
        longPressDragEnabled = o.optBoolean("longPressDragEnabled", longPressDragEnabled);
        String blpa = o.optString("barLongPressAction", barLongPressAction);
        if (Arrays.asList(ALL_BAR_LONG_PRESS_ACTIONS).contains(blpa)) barLongPressAction = blpa;

        // Unrestricted toolbar buttons: allow any valid item or subset
        JSONArray tb = o.optJSONArray("toolbarButtons");
        if (tb != null && tb.length() > 0) {
            toolbarButtons.clear();
            for (int i = 0; i < tb.length(); i++) {
                String k = tb.optString(i, "").trim();
                if (!k.isEmpty() && !toolbarButtons.contains(k)) toolbarButtons.add(k);
            }
            if (toolbarButtons.isEmpty()) toolbarButtons.addAll(Arrays.asList("back", "menu"));
        }

        // Unrestricted Top Bar items
        JSONArray topArr = o.optJSONArray("topBarItems");
        if (topArr != null) {
            topBarItems.clear();
            for (int i = 0; i < topArr.length(); i++) {
                String k = topArr.optString(i, "").trim();
                if (!k.isEmpty() && !topBarItems.contains(k)) topBarItems.add(k);
            }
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

    /** Unrestricted toolbar button toggle (any menu item, section, or control allowed). */
    public static synchronized void toggleToolbarButton(String btnId) {
        if (btnId == null || btnId.trim().isEmpty()) return;
        String clean = btnId.trim();
        if (toolbarButtons.contains(clean)) {
            if (toolbarButtons.size() > 1) toolbarButtons.remove(clean);
        } else {
            toolbarButtons.add(clean);
        }
        save();
    }

    public static synchronized void toggleTopBarItem(String itemId) {
        if (itemId == null || itemId.trim().isEmpty()) return;
        String clean = itemId.trim();
        if (topBarItems.contains(clean)) topBarItems.remove(clean);
        else topBarItems.add(clean);
        save();
    }

    public static synchronized void moveTopBarItem(String itemId, int delta) {
        int idx = topBarItems.indexOf(itemId);
        int target = idx + delta;
        if (idx >= 0 && target >= 0 && target < topBarItems.size()) {
            Collections.swap(topBarItems, idx, target);
            save();
        }
    }

    public static synchronized void moveTopBarItemToIndex(String itemId, int targetIdx) {
        int idx = topBarItems.indexOf(itemId);
        if (idx < 0 || targetIdx < 0 || targetIdx >= topBarItems.size() || idx == targetIdx) return;
        String val = topBarItems.remove(idx);
        topBarItems.add(targetIdx, val);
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

    public static synchronized void moveToolbarButtonToIndex(String btnId, int targetIdx) {
        int idx = toolbarButtons.indexOf(btnId);
        if (idx < 0 || targetIdx < 0 || targetIdx >= toolbarButtons.size() || idx == targetIdx) return;
        String val = toolbarButtons.remove(idx);
        toolbarButtons.add(targetIdx, val);
        save();
    }

    public static synchronized void moveAnyItemToBar(String itemId, String targetBar) {
        if (itemId == null || itemId.trim().isEmpty()) return;
        String clean = itemId.trim();
        if ("top".equals(targetBar)) {
            if (!topBarItems.contains(clean)) topBarItems.add(clean);
        } else if ("bottom".equals(targetBar)) {
            if (!toolbarButtons.contains(clean)) toolbarButtons.add(clean);
        } else if ("menu".equals(targetBar)) {
            hiddenMenuItems.remove(clean);
            if (!menuOrder.contains(clean)) menuOrder.add(0, clean);
        }
        save();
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

    public static synchronized void moveMenuItemToIndex(String key, int targetIdx) {
        int idx = menuOrder.indexOf(key);
        if (idx < 0 || targetIdx < 0 || targetIdx >= menuOrder.size() || idx == targetIdx) return;
        String val = menuOrder.remove(idx);
        menuOrder.add(targetIdx, val);
        save();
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
        } else if (!darkPage) {
            sb.append("if(document.documentElement.style.filter&&document.documentElement.style.filter.indexOf('invert')>=0)document.documentElement.style.filter='';");
        }
        sb.append("}catch(e){}})();");
        return sb.toString();
    }
}
