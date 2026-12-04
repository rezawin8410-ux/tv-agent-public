package app.tvagent;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * MCP (Model Context Protocol) endpoint, speaking JSON-RPC 2.0 over the same
 * loopback HTTP port as the REST bridge.
 *
 * Why this matters: an MCP-aware agent can drive TV Agent with typed tools
 * (goto / read / click / type) instead of hand-rolled curl calls. The REST API
 * stays as-is for everything else — MCP is an ADDITION, not a replacement.
 */
public class McpBridge {

    public static final String PROTOCOL_VERSION = "2025-06-18";

    private static JSONObject tool(String name, String desc, JSONObject props, String[] required) throws Exception {
        JSONObject t = new JSONObject();
        t.put("name", name);
        t.put("description", desc);
        JSONObject schema = new JSONObject();
        schema.put("type", "object");
        schema.put("properties", props == null ? new JSONObject() : props);
        schema.put("required", required == null ? new JSONArray() : new JSONArray(required));
        t.put("inputSchema", schema);
        return t;
    }

    private static JSONObject prop(String type, String desc) throws Exception {
        JSONObject p = new JSONObject();
        p.put("type", type);
        p.put("description", desc);
        return p;
    }

    public static JSONArray tools() throws Exception {
        JSONArray a = new JSONArray();
        a.put(tool("tv_goto", "Navigate the browser pane to a URL.",
                new JSONObject().put("url", prop("string", "absolute URL")).put("pane", prop("string", "top|bottom")), new String[]{ "url" }));
        a.put(tool("tv_read", "Read the current page as clean article text.",
                new JSONObject().put("limit", prop("integer", "max chars, default 20000")).put("pane", prop("string", "top|bottom")), null));
        a.put(tool("tv_state", "Current URL, title and ready state of both panes.",
                new JSONObject().put("pane", prop("string", "top|bottom")), null));
        a.put(tool("tv_click", "Click an element by CSS selector, or by visible text.",
                new JSONObject().put("selector", prop("string", "CSS selector")).put("text", prop("string", "visible text to find")).put("pane", prop("string", "top|bottom")), null));
        a.put(tool("tv_type", "Type text into the page (optionally focusing a selector first).",
                new JSONObject().put("text", prop("string", "text to type")).put("selector", prop("string", "CSS selector")).put("pane", prop("string", "top|bottom")), new String[]{ "text" }));
        a.put(tool("tv_scroll", "Scroll the page: to the bottom, the top, an element, or by pixels.",
                new JSONObject().put("to", prop("string", "bottom|top|element")).put("selector", prop("string", "CSS selector")).put("y", prop("integer", "absolute scrollY")).put("pane", prop("string", "top|bottom")), null));
        a.put(tool("tv_elements", "List visible interactive elements with selectors and geometry.",
                new JSONObject().put("limit", prop("integer", "max elements, default 150")).put("pane", prop("string", "top|bottom")), null));
        a.put(tool("tv_links", "List links on the page with text and href.",
                new JSONObject().put("limit", prop("integer", "max links, default 120")).put("pane", prop("string", "top|bottom")), null));
        a.put(tool("tv_console", "Recent console output (log/info/warn/error) — check this after every action.",
                new JSONObject().put("limit", prop("integer", "max entries, default 100")).put("filter", prop("string", "substring filter")), null));
        a.put(tool("tv_screenshot", "Screenshot of the current pane, base64 encoded.",
                new JSONObject().put("pane", prop("string", "top|bottom|all")).put("width", prop("integer", "target width, default 720")), null));
        a.put(tool("tv_find", "Find visible elements by their text — returns selectors and rectangles.",
                new JSONObject().put("text", prop("string", "text to look for")).put("pane", prop("string", "top|bottom")), new String[]{ "text" }));
        a.put(tool("tv_dialog", "Answer a pending JavaScript dialog (alert/confirm/prompt).",
                new JSONObject().put("action", prop("string", "accept|dismiss")).put("text", prop("string", "answer for a prompt")), null));
        a.put(tool("tv_readmode", "Toggle reading mode: a clean single-column article view.",
                new JSONObject().put("on", prop("boolean", "true turns it on, false restores the page")).put("fontSize", prop("integer", "12-32")), null));
        a.put(tool("tv_media", "Video/audio elements on the page with their subtitle tracks.",
                new JSONObject().put("pane", prop("string", "top|bottom")), null));
        a.put(tool("tv_uitree", "Accessibility tree of the current window — what a human SEES, even for canvas or native dialogs.",
                new JSONObject().put("limit", prop("integer", "max nodes, default 200")), null));
        a.put(tool("tv_fingerprint", "What the page can see about itself: UA, DPR, cookie count, viewport.",
                new JSONObject().put("pane", prop("string", "top|bottom")), null));
        a.put(tool("tv_downloads", "Files the DownloadManager currently holds.",
                new JSONObject(), null));
        a.put(tool("tv_translate", "Translate the current page (or a given URL) into a target language. Keyless.",
                new JSONObject().put("to", prop("string", "target language code, default fa"))
                        .put("url", prop("string", "page to translate, default the current page"))
                        .put("original", prop("boolean", "true = go back to the untranslated page"))
                        .put("pane", prop("string", "top|bottom")), null));
        a.put(tool("tv_favicon", "Favicon of the current page, fetched from the page's own origin (base64 PNG).",
                new JSONObject().put("pane", prop("string", "top|bottom")), null));
        a.put(tool("tv_snapshot", "Complete unified snapshot: tabs, config, Soul settings, AI Hub summary, and sniffed media in one call.",
                new JSONObject(), null));
        a.put(tool("tv_tabs", "Manage browser tabs: list, new, activate, close, pin, unpin, duplicate, reopen, closeUnpinned.",
                new JSONObject().put("action", prop("string", "new|activate|close|pin|unpin|duplicate|reopen|closeUnpinned"))
                        .put("id", prop("integer", "tab id"))
                        .put("url", prop("string", "url for new tab"))
                        .put("incognito", prop("boolean", "private tab")), null));
        a.put(tool("tv_nav", "Navigate history or reload the active pane/tab.",
                new JSONObject().put("action", prop("string", "back|forward|reload")).put("pane", prop("string", "top|bottom")), new String[]{ "action" }));
        a.put(tool("tv_config", "Read or update browser/app settings (mode, split, layout, desktop, turboMode, liteMode, headlessLite, privacyGuard, themeMode, maxKeepAlive, cleanUrls, thirdPartyCookies, darkPage, blockTrackers, blockImages, textZoom, language, whitelistAdd/Remove).",
                new JSONObject().put("mode", prop("string", "browser|split|aihub"))
                        .put("themeMode", prop("string", "auto|dark|light"))
                        .put("desktop", prop("boolean", "desktop mode"))
                        .put("turboMode", prop("boolean", "GPU & pre-raster speed engine"))
                        .put("liteMode", prop("boolean", "ARMv7 2GB RAM Saver: strip webfonts & animations"))
                        .put("headlessLite", prop("boolean", "skip images in background headless agent WebView"))
                        .put("privacyGuard", prop("boolean", "Anti-fingerprint GPC/DNT protection"))
                        .put("darkPage", prop("boolean", "force dark active page"))
                        .put("blockTrackers", prop("boolean", "block trackers"))
                        .put("blockImages", prop("boolean", "block images"))
                        .put("cleanUrls", prop("boolean", "strip tracking params"))
                        .put("maxKeepAlive", prop("integer", "2-12"))
                        .put("textZoom", prop("integer", "50-200"))
                        .put("split", prop("number", "0.15-0.85"))
                        .put("language", prop("string", "fa|en")), null));
        a.put(tool("tv_soul", "Read or customize Soul v5.0 settings (barPosition bottom|top|left|right|floating, topBarItems, toolbarButtons, menuLayout, menuItemSize, menuItemShape, menuItemDisplayType, menuAccentColor, barAccentColor, longPressAction, longPressDragEnabled, barLongPressAction) or moveAnyToBar.",
                new JSONObject().put("barPosition", prop("string", "bottom|top|left|right|floating"))
                        .put("menuItemSize", prop("string", "xs|sm|md|lg|xl"))
                        .put("menuItemShape", prop("string", "pill|rounded|squircle|square|sharp"))
                        .put("menuItemDisplayType", prop("string", "list|icon_label|icon_only|label_only|card"))
                        .put("menuAccentColor", prop("string", "hex color e.g. #0A84FF"))
                        .put("longPressAction", prop("string", "drag_reorder|open_settings|pin_top|pin_bottom|toggle_hide|quick_run"))
                        .put("moveAnyToBar", prop("string", "menu/action key to move"))
                        .put("targetBar", prop("string", "top|bottom|menu"))
                        .put("floatingEnabled", prop("boolean", "enable floating orb"))
                        .put("speedDialCols", prop("integer", "2-8"))
                        .put("webFont", prop("string", "default|sans|serif|mono"))
                        .put("addSelector", prop("string", "CSS selector to hide"))
                        .put("removeSelector", prop("string", "CSS selector to restore"))
                        .put("reset", prop("boolean", "reset Soul settings")), null));
        a.put(tool("tv_aihub", "Search/filter 165+ AI tools, add/edit/delete custom sites, toggle favorites, cloud sync, or open in tab/split.",
                new JSONObject().put("action", prop("string", "addCustom|updateCustom|deleteCustom|toggleFav|toggleEnabled|move|sync|open"))
                        .put("query", prop("string", "search query"))
                        .put("filter", prop("string", "all|favs|custom|free|nologin"))
                        .put("id", prop("string", "service id"))
                        .put("name", prop("string", "service name"))
                        .put("url", prop("string", "service url"))
                        .put("category", prop("string", "category"))
                        .put("target", prop("string", "tab|split")), null));
        a.put(tool("tv_sniffer", "List sniffed video/audio streams from the active page, rescan, clear, or download directly via DownloadManager.",
                new JSONObject().put("action", prop("string", "rescan|clear|download"))
                        .put("index", prop("integer", "media index from list"))
                        .put("url", prop("string", "direct media url"))
                        .put("title", prop("string", "download title")), null));
        a.put(tool("tv_inject", "Read or set global customCss, customJs, and per-host siteCss applied to pages.",
                new JSONObject().put("customCss", prop("string", "global CSS"))
                        .put("customJs", prop("string", "global JS"))
                        .put("host", prop("string", "target hostname"))
                        .put("siteCss", prop("string", "per-host CSS")), null));
        a.put(tool("tv_backup", "Export full app+Soul+AIHub JSON backup, or import JSON data to restore.",
                new JSONObject().put("action", prop("string", "export|import"))
                        .put("data", prop("object", "backup JSON object to restore")), null));
        a.put(tool("tv_bookmarks", "List, add, or delete bookmarks.",
                new JSONObject().put("url", prop("string", "bookmark URL"))
                        .put("title", prop("string", "bookmark title"))
                        .put("delete", prop("boolean", "remove bookmark")), null));
        a.put(tool("tv_history", "List browsing history or clear it.",
                new JSONObject().put("clear", prop("boolean", "clear all history")), null));
        a.put(tool("tv_pagefind", "Find text inside the current page or jump next/prev.",
                new JSONObject().put("text", prop("string", "search phrase"))
                        .put("next", prop("integer", "1 for next, -1 for prev"))
                        .put("clear", prop("boolean", "clear highlights")), null));
        a.put(tool("tv_pdf", "Render current page as base64 PDF (1-6 pages).",
                new JSONObject().put("pages", prop("integer", "1-6"))
                        .put("pane", prop("string", "top|bottom")), null));
        a.put(tool("tv_cookies", "Read cookies for a URL or clear cache/cookies/storage.",
                new JSONObject().put("url", prop("string", "target URL"))
                        .put("clear", prop("boolean", "clear cache/cookies/storage"))
                        .put("cookies", prop("boolean", "include cookies when clearing"))
                        .put("storage", prop("boolean", "include web storage when clearing")), null));
        a.put(tool("tv_scripts", "List, add, toggle, or delete host-matched Userscripts (Tampermonkey/Via style).",
                new JSONObject().put("action", prop("string", "list|add|toggle|delete"))
                        .put("id", prop("string", "script id for toggle/delete"))
                        .put("name", prop("string", "script title"))
                        .put("match", prop("string", "host glob pattern or *"))
                        .put("code", prop("string", "JavaScript source")), null));
        a.put(tool("tv_tts", "Control native Text-to-Speech read aloud and hands-free auto-scroll.",
                new JSONObject().put("action", prop("string", "speak|stop|readPage|autoScroll|status"))
                        .put("text", prop("string", "text to speak"))
                        .put("rate", prop("number", "0.5-2.0 speech rate"))
                        .put("speed", prop("integer", "1-8 auto-scroll px")), null));
        a.put(tool("tv_perf", "Inspect speed/memory telemetry (lastPageLoadMs, heap, turboMode, liteMode, lowRamDevice) or trigger one-tap shred.",
                new JSONObject().put("shred", prop("boolean", "true to wipe all history, cookies, cache, storage")), null));
        a.put(tool("tv_notes", "Manage persistent Notes & Scratchpad shared between user and agent.",
                new JSONObject().put("action", prop("string", "list|upsert|delete"))
                        .put("id", prop("string", "note id"))
                        .put("title", prop("string", "note title"))
                        .put("body", prop("string", "note body"))
                        .put("tags", prop("string", "comma tags")), null));
        a.put(tool("tv_files", "Read, write, list, or delete files inside the sandboxed agent workspace directory.",
                new JSONObject().put("action", prop("string", "list|read|write|delete"))
                        .put("name", prop("string", "relative file name"))
                        .put("content", prop("string", "UTF-8 file content")), null));
        a.put(tool("tv_readlater", "Manage offline Read-Later Pocket articles.",
                new JSONObject().put("action", prop("string", "list|saveCurrent|add|read|delete"))
                        .put("id", prop("string", "item id"))
                        .put("url", prop("string", "article URL"))
                        .put("title", prop("string", "article title"))
                        .put("text", prop("string", "article text")), null));
        a.put(tool("tv_rss", "Manage RSS/Atom feed subscriptions and fetch latest articles natively.",
                new JSONObject().put("action", prop("string", "list|add|delete|fetch"))
                        .put("id", prop("string", "feed id"))
                        .put("url", prop("string", "RSS or Atom URL"))
                        .put("title", prop("string", "feed title"))
                        .put("limit", prop("integer", "max articles per feed")), null));
        a.put(tool("tv_monitor", "Create, delete, or trigger background Web Page Monitor alerts.",
                new JSONObject().put("action", prop("string", "list|add|delete|check"))
                        .put("id", prop("string", "monitor id"))
                        .put("name", prop("string", "rule label"))
                        .put("url", prop("string", "target URL"))
                        .put("keyword", prop("string", "optional keyword filter"))
                        .put("intervalMin", prop("integer", "check interval in minutes")), null));
        a.put(tool("tv_clipboard", "Read or write the Android system clipboard.",
                new JSONObject().put("text", prop("string", "text to copy to clipboard")), null));
        a.put(tool("tv_notify", "Send a local Android notification (optionally with Approve/Deny buttons) or check decisions.",
                new JSONObject().put("id", prop("string", "notification id"))
                        .put("title", prop("string", "notification title"))
                        .put("message", prop("string", "notification message"))
                        .put("askDecision", prop("boolean", "include Approve and Deny buttons")), null));
        a.put(tool("tv_network", "Configure DNS-over-HTTPS provider, manage custom request headers, or resolve a host via DoH.",
                new JSONObject().put("dohProvider", prop("string", "off|cloudflare|google|quad9"))
                        .put("addHeader", prop("string", "header name"))
                        .put("value", prop("string", "header value"))
                        .put("removeHeader", prop("string", "header name to remove"))
                        .put("resolveHost", prop("string", "hostname to query via DoH")), null));
        a.put(tool("tv_webapp", "Pin a web URL as a standalone Android home-screen shortcut.",
                new JSONObject().put("title", prop("string", "shortcut label"))
                        .put("url", prop("string", "target URL")), new String[]{ "url" }));
        a.put(tool("tv_recipes", "Manage or run Site-to-API extraction recipes with caching (JSON/Markdown/CSV/NDJSON).",
                new JSONObject().put("action", prop("string", "list|upsert|delete|run"))
                        .put("name", prop("string", "recipe name"))
                        .put("url", prop("string", "target page URL"))
                        .put("selector", prop("string", "CSS selector to extract"))
                        .put("format", prop("string", "json|markdown|csv|ndjson")), null));
        a.put(tool("tv_xhr", "List captured XHR/fetch API requests with ready-to-run cURL commands.",
                new JSONObject().put("action", prop("string", "list|clear")), null));
        a.put(tool("tv_context", "Inspect page element/link/image/selection at coordinates, pick DOM elements, highlight text, or permanently hide elements.",
                new JSONObject().put("action", prop("string", "inspect|pick|lastPicked|highlight|hideSelector"))
                        .put("cx", prop("number", "CSS X coord"))
                        .put("cy", prop("number", "CSS Y coord"))
                        .put("text", prop("string", "snippet to highlight"))
                        .put("selector", prop("string", "CSS selector to hide")), null));
        a.put(tool("tv_snippets", "Manage Prompt Snippets Bank and expand templates using live {{selection}}/{{page}}/{{url}}/{{tables}}.",
                new JSONObject().put("action", prop("string", "list|upsert|delete|expand"))
                        .put("name", prop("string", "snippet title"))
                        .put("template", prop("string", "prompt template")), null));
        a.put(tool("tv_presets", "Manage and apply Split-Screen dual-pane presets.",
                new JSONObject().put("action", prop("string", "list|add|delete|apply"))
                        .put("name", prop("string", "preset name"))
                        .put("topUrl", prop("string", "top pane URL"))
                        .put("bottomUrl", prop("string", "bottom pane URL")), null));
        a.put(tool("tv_ai", "Unified AI chat prompt injector & reply reader across ChatGPT, Claude, Gemini, DeepSeek, or both split panes.",
                new JSONObject().put("action", prop("string", "ask|read|broadcast"))
                        .put("prompt", prop("string", "prompt text"))
                        .put("pane", prop("string", "top|bottom")), null));
        a.put(tool("tv_cli", "Export a zero-dependency Python3 CLI client pre-bound to port 28765.",
                new JSONObject(), null));
        a.put(tool("tv_stealth", "Read or configure Anti-Bot Stealth Engine (cleanMobileUa, hideWebdriver, hideTw, earlyInject, stripXrw, challengeSafe, humanJitter, humanSwipe).",
                new JSONObject().put("cleanMobileUa", prop("boolean", "strip WebView ; wv marker"))
                        .put("hideWebdriver", prop("boolean", "spoof navigator.webdriver & userAgentData"))
                        .put("hideTw", prop("boolean", "make window.TW non-enumerable"))
                        .put("earlyInject", prop("boolean", "inject stealth onPageStarted"))
                        .put("stripXrw", prop("boolean", "suppress X-Requested-With header"))
                        .put("challengeSafe", prop("boolean", "pause automation on CAPTCHA/Cloudflare"))
                        .put("humanJitter", prop("boolean", "add subtle touch jitter"))
                        .put("humanSwipe", prop("boolean", "use curved Bezier swipes")), null));
        a.put(tool("tv_transfer", "Manage Turbo Multi-Thread Range Downloads (start, pause, resume, cancel, remove, configure threads/Wi-Fi/EXIF/subdir).",
                new JSONObject().put("action", prop("string", "start|pause|resume|cancel|remove|list"))
                        .put("id", prop("string", "task id"))
                        .put("url", prop("string", "download URL"))
                        .put("filename", prop("string", "target filename"))
                        .put("threads", prop("integer", "1-8 parallel chunks")), null));
        a.put(tool("tv_upload", "Stage upload bytes or send multipart HTTP file uploads with automatic JPEG EXIF privacy stripping.",
                new JSONObject().put("action", prop("string", "list|clear"))
                        .put("targetUrl", prop("string", "HTTP upload endpoint"))
                        .put("file", prop("string", "workspace or download filename"))
                        .put("name", prop("string", "staged file name"))
                        .put("text", prop("string", "UTF-8 payload"))
                        .put("base64", prop("string", "base64 bytes"))
                        .put("stripExif", prop("boolean", "strip JPEG EXIF metadata")), null));
        a.put(tool("tv_popup", "Inspect or interact with the active OAuth / window.open popup WebView.",
                new JSONObject().put("op", prop("string", "status|eval|click|type|close"))
                        .put("selector", prop("string", "CSS selector"))
                        .put("text", prop("string", "text or click target"))
                        .put("js", prop("string", "JS snippet")), null));
        a.put(tool("tv_a11y_action", "Perform semantic AccessibilityNodeInfo click/longclick/type/focus on native OS dialogs, WebViews, or overlays.",
                new JSONObject().put("query", prop("string", "visible text, description, or viewId"))
                        .put("by", prop("string", "text|desc|viewId"))
                        .put("action", prop("string", "click|longclick|type|focus"))
                        .put("input", prop("string", "text for type action")), new String[]{ "query" }));
        a.put(tool("tv_macro", "Manage or run multi-step Macro automation workflows (goto, sleep, tap, type, eval).",
                new JSONObject().put("action", prop("string", "list|upsert|delete|run"))
                        .put("id", prop("string", "macro id"))
                        .put("name", prop("string", "macro name"))
                        .put("steps", prop("array", "array of macro step objects")), null));
        a.put(tool("tv_session", "Save, restore, list, or delete named browser cookie + localStorage session profiles.",
                new JSONObject().put("action", prop("string", "list|save|restore|delete"))
                        .put("name", prop("string", "profile name"))
                        .put("id", prop("string", "session id"))
                        .put("url", prop("string", "target origin URL")), null));
        a.put(tool("tv_tg", "Interact with Telegraph / Native Telegram Hub (Ghost mode, categories, multi-account, forwardNoQuote, bookmarks, auto-reply, fullscreen, Bot API & TDLib).",
                new JSONObject().put("op", prop("string", "status|verify|sync|send|forwardNoQuote|setGhost|setCategory|addAccount|switchAccount|bookmarkMsg|addChat|chats|messages|config"))
                        .put("chatId", prop("string", "chat id or @username"))
                        .put("text", prop("string", "message text"))
                        .put("category", prop("string", "all|unread|personal|channels|groups|bots|favorites|hidden"))
                        .put("ghostMode", prop("boolean", "anonymous ghost mode"))
                        .put("preferredMode", prop("string", "bot|tdlib|web")), null));
        a.put(tool("tv_insta", "Control Instander Pro / Instagram Lite mode (fullscreen, ghostMode, storyNoSeen, dmNoSeen, hideTyping, cleanFeed, noAutoplay, dataSaver, mediaQuality, videoQuality, photoQuality, videoPreload, thumbFirst, pauseOffscreen, copyHelper, hdDp, shellCache).",
                new JSONObject().put("open", prop("boolean", "switch UI to instagram mode"))
                        .put("tab", prop("string", "feed|explore|reels|dm|saved"))
                        .put("ghostMode", prop("boolean", "master ghost mode"))
                        .put("fullscreen", prop("boolean", "true edge-to-edge fullscreen"))
                        .put("cleanFeed", prop("boolean", "hide sponsored/suggested cards"))
                        .put("noAutoplay", prop("boolean", "pause auto-playing video/reels"))
                        .put("dataSaver", prop("boolean", "enable lighter data loading"))
                        .put("mediaQuality", prop("string", "auto|ultra_low|low|medium|high"))
                        .put("videoQuality", prop("string", "240p|480p|720p|1080p"))
                        .put("photoQuality", prop("string", "low|medium|original"))
                        .put("videoPreload", prop("string", "none|metadata|auto"))
                        .put("thumbFirst", prop("boolean", "load thumbnail before video playback"))
                        .put("pauseOffscreen", prop("boolean", "pause offscreen videos to save RAM"))
                        .put("shellCache", prop("boolean", "persist web shell cache on disk")), null));
        a.put(tool("tv_cache", "Inspect, delta-sync changed bundles only, or clear Persistent Web Shell Cache for Instagram & Telegram.",
                new JSONObject().put("op", prop("string", "status|deltaSync|clear|config"))
                        .put("channel", prop("string", "ig|tg|all"))
                        .put("igShellCache", prop("boolean", "toggle IG persistent cache"))
                        .put("tgShellCache", prop("boolean", "toggle TG persistent cache")), null));
        a.put(tool("tv_mcp_config", "Return ready-to-paste MCP server JSON config and CLI command.",
                new JSONObject(), null));
        synchronized (ProTools.recipes) {
            for (ProTools.SiteRecipe sr : ProTools.recipes) {
                a.put(tool("recipe_" + sr.name, "Run dynamic Site Recipe API '" + sr.name + "' on " + sr.url,
                        new JSONObject().put("q", prop("string", "optional query parameter")), null));
            }
        }
        return a;
    }

    /** Maps an MCP tool call onto a bridge route + payload. Returns {route, json}. */
    static String[] mapTool(String name, JSONObject args) {
        String pane = args.optString("pane", "top");
        if (name.equals("tv_goto")) return new String[]{ "/goto", "{\"url\":" + quote(args.optString("url")) + ",\"pane\":" + quote(pane) + "}" };
        if (name.equals("tv_read")) return new String[]{ "/readable", "{\"limit\":" + args.optInt("limit", 20000) + ",\"pane\":" + quote(pane) + "}" };
        if (name.equals("tv_state")) return new String[]{ "/state", "{}" };
        if (name.equals("tv_click")) {
            if (args.has("selector")) return new String[]{ "/tap", "{\"selector\":" + quote(args.optString("selector")) + ",\"pane\":" + quote(pane) + "}" };
            if (args.has("text")) return new String[]{ "/tap", "{\"text\":" + quote(args.optString("text")) + ",\"pane\":" + quote(pane) + "}" };
            return new String[]{ "/tap", "{\"pane\":" + quote(pane) + "}" };
        }
        if (name.equals("tv_type")) {
            String sel = args.has("selector") ? ",\"selector\":" + quote(args.optString("selector")) : "";
            return new String[]{ "/type", "{\"text\":" + quote(args.optString("text")) + sel + ",\"pane\":" + quote(pane) + "}" };
        }
        if (name.equals("tv_scroll")) {
            if (args.has("selector")) return new String[]{ "/scrollTo", "{\"selector\":" + quote(args.optString("selector")) + ",\"pane\":" + quote(pane) + "}" };
            if (args.has("y")) return new String[]{ "/scrollTo", "{\"y\":" + args.optInt("y", 0) + ",\"pane\":" + quote(pane) + "}" };
            String to = args.optString("to", "bottom");
            if (to.equals("top")) return new String[]{ "/scrollTo", "{\"top\":true,\"pane\":" + quote(pane) + "}" };
            return new String[]{ "/scrollTo", "{\"bottom\":true,\"pane\":" + quote(pane) + "}" };
        }
        if (name.equals("tv_elements")) return new String[]{ "/elements", "{\"limit\":" + args.optInt("limit", 150) + ",\"pane\":" + quote(pane) + "}" };
        if (name.equals("tv_links")) return new String[]{ "/links", "{\"limit\":" + args.optInt("limit", 120) + ",\"pane\":" + quote(pane) + "}" };
        if (name.equals("tv_console")) return new String[]{ "/console", "{\"limit\":" + args.optInt("limit", 100) + ",\"filter\":" + quote(args.optString("filter", "")) + "}" };
        if (name.equals("tv_find")) return new String[]{ "/find", "{\"text\":" + quote(args.optString("text")) + ",\"pane\":" + quote(pane) + "}" };
        if (name.equals("tv_dialog")) return new String[]{ "/dialog", "{\"action\":" + quote(args.optString("action", "accept")) + ",\"text\":" + quote(args.optString("text", "")) + "}" };
        if (name.equals("tv_screenshot")) return new String[]{ "/screenshot", "{\"pane\":" + quote(args.optString("pane", "top")) + ",\"w\":" + args.optInt("width", 720) + ",\"json\":true}" };
        if (name.equals("tv_readmode")) {
            String on = args.has("on") ? String.valueOf(args.optBoolean("on", true)) : "true";
            int fs = Math.max(12, Math.min(32, args.optInt("fontSize", 19)));
            return new String[]{ "/readmode", "{\"on\":" + on + ",\"fontSize\":" + fs + ",\"pane\":" + quote(pane) + "}" };
        }
        if (name.equals("tv_media")) return new String[]{ "/media", "{\"pane\":" + quote(pane) + "}" };
        if (name.equals("tv_uitree")) return new String[]{ "/uitree", "{\"limit\":" + Math.max(1, Math.min(600, args.optInt("limit", 200))) + "}" };
        if (name.equals("tv_fingerprint")) return new String[]{ "/fingerprint", "{\"pane\":" + quote(pane) + "}" };
        if (name.equals("tv_downloads")) return new String[]{ "/downloads", "{}" };
        if (name.equals("tv_translate")) {
            String to = args.optString("to", App.translateLang);
            String extra = args.has("url") ? ",\"url\":" + quote(args.optString("url")) : "";
            String orig = args.optBoolean("original", false) ? ",\"original\":true" : "";
            return new String[]{ "/translate", "{\"to\":" + quote(to) + ",\"pane\":" + quote(pane) + extra + orig + "}" };
        }
        if (name.equals("tv_favicon")) return new String[]{ "/favicon", "{\"pane\":" + quote(pane) + "}" };
        if (name.equals("tv_snapshot")) return new String[]{ "/snapshot", "{}" };
        if (name.equals("tv_tabs")) return new String[]{ "/tabs", args.toString() };
        if (name.equals("tv_nav")) {
            String act = args.optString("action", "reload");
            String body = "{\"pane\":" + quote(pane) + "}";
            if ("back".equals(act)) return new String[]{ "/back", body };
            if ("forward".equals(act)) return new String[]{ "/forward", body };
            return new String[]{ "/reload", body };
        }
        if (name.equals("tv_config")) return new String[]{ "/config", args.toString() };
        if (name.equals("tv_soul")) return new String[]{ "/soul", args.toString() };
        if (name.equals("tv_aihub")) return new String[]{ "/aihub", args.toString() };
        if (name.equals("tv_sniffer")) return new String[]{ "/sniffer", args.toString() };
        if (name.equals("tv_inject")) return new String[]{ "/inject", args.toString() };
        if (name.equals("tv_backup")) return new String[]{ "/backup", args.toString() };
        if (name.equals("tv_bookmarks")) return new String[]{ "/bookmarks", args.toString() };
        if (name.equals("tv_history")) return new String[]{ "/history", args.toString() };
        if (name.equals("tv_pagefind")) return new String[]{ "/pagefind", args.toString() };
        if (name.equals("tv_pdf")) return new String[]{ "/pdf", args.toString() };
        if (name.equals("tv_cookies")) {
            if (args.optBoolean("clear", false)) return new String[]{ "/clear", args.toString() };
            return new String[]{ "/cookies", args.toString() };
        }
        if (name.equals("tv_scripts")) return new String[]{ "/scripts", args.toString() };
        if (name.equals("tv_tts")) return new String[]{ "/tts", args.toString() };
        if (name.equals("tv_perf")) return new String[]{ "/perf", args.toString() };
        if (name.equals("tv_notes")) return new String[]{ "/notes", args.toString() };
        if (name.equals("tv_files")) return new String[]{ "/files", args.toString() };
        if (name.equals("tv_readlater")) return new String[]{ "/readlater", args.toString() };
        if (name.equals("tv_rss")) return new String[]{ "/rss", args.toString() };
        if (name.equals("tv_monitor")) return new String[]{ "/monitor", args.toString() };
        if (name.equals("tv_clipboard")) return new String[]{ "/clipboard", args.toString() };
        if (name.equals("tv_notify")) return new String[]{ "/notify", args.toString() };
        if (name.equals("tv_network")) return new String[]{ "/network", args.toString() };
        if (name.equals("tv_webapp")) return new String[]{ "/webapp", args.toString() };
        if (name.equals("tv_recipes")) return new String[]{ "/recipes", args.toString() };
        if (name.equals("tv_xhr")) return new String[]{ "/xhr", args.toString() };
        if (name.equals("tv_context")) return new String[]{ "/context", args.toString() };
        if (name.equals("tv_snippets")) return new String[]{ "/snippets", args.toString() };
        if (name.equals("tv_presets")) return new String[]{ "/presets", args.toString() };
        if (name.equals("tv_ai")) return new String[]{ "/ai", args.toString() };
        if (name.equals("tv_cli")) return new String[]{ "/cli", args.toString() };
        if (name.equals("tv_stealth")) return new String[]{ "/stealth", args.toString() };
        if (name.equals("tv_transfer")) return new String[]{ "/transfer", args.toString() };
        if (name.equals("tv_upload")) return new String[]{ "/upload", args.toString() };
        if (name.equals("tv_popup")) return new String[]{ "/popup", args.toString() };
        if (name.equals("tv_a11y_action")) return new String[]{ "/a11y", args.toString() };
        if (name.equals("tv_macro")) return new String[]{ "/macro", args.toString() };
        if (name.equals("tv_session")) return new String[]{ "/session", args.toString() };
        if (name.equals("tv_tg")) return new String[]{ "/tg", args.toString() };
        if (name.equals("tv_insta")) return new String[]{ "/insta", args.toString() };
        if (name.equals("tv_cache")) return new String[]{ "/cache", args.toString() };
        if (name.equals("tv_mcp_config")) return new String[]{ "/mcp_config", args.toString() };
        if (name.startsWith("recipe_")) {
            try {
                JSONObject p = new JSONObject(args.toString());
                p.put("action", "run");
                p.put("name", name.substring(7));
                return new String[]{ "/recipes", p.toString() };
            } catch (Exception ignored) { }
        }
        return null;
    }

    private static String quote(String s) {
        try { return JSONObject.quote(s == null ? "" : s); }
        catch (Exception e) { return "\"\""; }
    }

    /**
     * Handles one JSON-RPC request object. Returns the response object, or null
     * for a notification (no id means no response).
     */
    public static JSONObject handle(JSONObject msg) {
        String id = null;
        try {
            if (msg.has("id") && !msg.isNull("id")) id = msg.get("id").toString();
            String method = msg.optString("method", "");
            JSONObject params = msg.optJSONObject("params");
            if (params == null) params = new JSONObject();

            if (method.startsWith("notifications/")) return null;

            if (method.equals("initialize")) {
                JSONObject caps = new JSONObject();
                caps.put("tools", new JSONObject().put("listChanged", false));
                JSONObject info = new JSONObject();
                info.put("name", "tv-agent");
                info.put("version", "5.1");
                JSONObject r = new JSONObject();
                r.put("protocolVersion", PROTOCOL_VERSION);
                r.put("capabilities", caps);
                r.put("serverInfo", info);
                r.put("instructions", "Drive the entire TV Agent ARMv7 Super-App browser 24/7 (even headless in background). Start with tv_snapshot; manage notes/files/RSS/readlater/monitor/clipboard/notify/network/webapp alongside tabs, Soul UI customization, AI Hub, and automated browsing.");
                return ok(id, r);
            }
            if (method.equals("ping")) return ok(id, new JSONObject());
            if (method.equals("tools/list")) {
                JSONObject r = new JSONObject();
                r.put("tools", tools());
                return ok(id, r);
            }
            if (method.equals("tools/call")) {
                String name = params.optString("name", "");
                JSONObject args = params.optJSONObject("arguments");
                if (args == null) args = new JSONObject();
                String[] mapped = mapTool(name, args);
                if (mapped == null) return err(id, -32602, "unknown tool: " + name);
                JSONObject payload = new JSONObject(mapped[1]);
                JSONObject res = BridgeServer.callRoute(mapped[0], payload);
                JSONObject content = new JSONObject();
                content.put("type", "text");
                content.put("text", res.toString());
                JSONObject out = new JSONObject();
                out.put("content", new JSONArray().put(content));
                out.put("isError", !res.optBoolean("ok", true));
                return ok(id, out);
            }
            return err(id, -32601, "method not found: " + method);
        } catch (Exception e) {
            try { return err(null, -32603, String.valueOf(e)); }
            catch (Exception ignored) { return new JSONObject(); }
        }
    }

    private static JSONObject ok(String id, JSONObject result) throws Exception {
        JSONObject r = new JSONObject();
        r.put("jsonrpc", "2.0");
        r.put("id", id == null ? JSONObject.NULL : id);
        r.put("result", result);
        return r;
    }

    private static JSONObject err(String id, int code, String msg) throws Exception {
        JSONObject e = new JSONObject();
        e.put("code", code);
        e.put("message", msg);
        JSONObject r = new JSONObject();
        r.put("jsonrpc", "2.0");
        r.put("id", id == null ? JSONObject.NULL : id);
        r.put("error", e);
        return r;
    }
}
