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
                info.put("version", "3.3");
                JSONObject r = new JSONObject();
                r.put("protocolVersion", PROTOCOL_VERSION);
                r.put("capabilities", caps);
                r.put("serverInfo", info);
                r.put("instructions", "Drive the TV Agent browser on this phone. Start with tv_state, then tv_read / tv_elements to locate things, then tv_click / tv_type. Check tv_console after every action.");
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
