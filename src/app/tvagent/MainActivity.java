package app.tvagent;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.webkit.CookieManager;
import android.webkit.GeolocationPermissions;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;

public class MainActivity extends Activity {
    LinearLayout root;
    private LinearLayout bar;
    private EditText addr;
    private ImageView tabsBtn, lockIcon;
    private LinearLayout chipsBox;
    private ProgressBar progress;
    private FrameLayout content, tabBox, fullscreenBox;
    private LinearLayout splitRoot;
    private FrameLayout topBox, bottomBox;
    private TextView divider;
    private ValueCallback<Uri[]> filePathCallback;
    private static final int FILE_REQ = 1001;
    private float dragStartY; private int dragStartH; private long lastDivTap;
    private String baseUa;
    /** Cached default UA — the bridge needs it to build a desktop/mobile UA without an Activity. */
    private static volatile String defaultUa = "";
    private View customView;
    private WebChromeClient.CustomViewCallback customCb;
    /** The selection action strip (copy / search / share) shown when text is selected. */
    private LinearLayout selBar;

    @Override protected void onNewIntent(android.content.Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleLaunchIntent(intent);
    }

    /**
     * The app is now a browser candidate: every http/https link handed to it by
     * the system (or by another app) must open in a tab, not replace whatever the
     * user was doing in split mode.
     */
    private void handleLaunchIntent(android.content.Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        String url = null;
        if (android.content.Intent.ACTION_VIEW.equals(action)) {
            Uri data = intent.getData();
            if (data != null) {
                String s = data.toString();
                if (s.startsWith("http://") || s.startsWith("https://")) url = s;
            }
        } else if (android.content.Intent.ACTION_WEB_SEARCH.equals(action)) {
            String q = intent.getStringExtra(android.app.SearchManager.QUERY);
            if (q != null && !q.isEmpty()) url = searchUrl(q);
        }
        if (url == null) return;
        App.event("launch intent -> " + url);
        if (!"browser".equals(App.mode)) setMode("browser");
        newTab(url, false);
    }



    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        App.activity = this;
        baseUa = WebSettings.getDefaultUserAgent(this);
        defaultUa = baseUa;
        App.top = new Pane("top", App.prefs.getString("topUrl", "https://www.tradingview.com/chart/"), App.prefs.getBoolean("desktopTop", false));
        App.bottom = new Pane("bottom", App.prefs.getString("bottomUrl", ""), App.prefs.getBoolean("desktopBottom", false));

        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Theme.BG);

        bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(Theme.SURFACE);
        bar.setPadding(Theme.dp(this, 2), 0, Theme.dp(this, 8), 0);
        bar.addView(Theme.iconBtn(this, R.drawable.ic_back, L10n.tr("back"), v -> goBack()));
        bar.addView(Theme.iconBtn(this, R.drawable.ic_forward, L10n.tr("next"), v -> goForward()));
        bar.addView(Theme.iconBtn(this, R.drawable.ic_reload, L10n.tr("reload"), v -> reloadCurrent()));
        tabsBtn = Theme.iconBtn(this, R.drawable.ic_tabs, L10n.tr("tabs"), v -> tabSwitcher());
        bar.addView(tabsBtn);
        bar.addView(Theme.iconBtn(this, R.drawable.ic_menu, L10n.tr("menu"), v -> showMenu()));

        // Address bar becomes a rounded pill with a leading security glyph.
        LinearLayout pill = new LinearLayout(this);
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setBackground(Theme.card(Theme.SURFACE2, Theme.BORDER, 12, this));
        Theme.pad(pill, Theme.dp(this, 9), 0, Theme.dp(this, 4), 0);

        lockIcon = new ImageView(this);
        lockIcon.setImageResource(R.drawable.ic_lock);
        lockIcon.setColorFilter(Theme.SUCCESS);
        lockIcon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        LinearLayout.LayoutParams lip = new LinearLayout.LayoutParams(Theme.dp(this, 15), Theme.dp(this, 15));
        lip.rightMargin = Theme.dp(this, 7);
        lockIcon.setLayoutParams(lip);
        pill.addView(lockIcon);

        addr = new EditText(this);
        addr.setTextColor(Theme.TEXT);
        addr.setHintTextColor(Theme.MUTED);
        addr.setTextSize(12.5f);
        addr.setSingleLine(true);
        addr.setBackgroundColor(Color.TRANSPARENT);
        addr.setPadding(0, 0, Theme.dp(this, 6), 0);
        addr.setHint(L10n.tr("search_or_url"));
        addr.setImeOptions(EditorInfo.IME_ACTION_GO);
        addr.setSelectAllOnFocus(true);
        addr.setOnEditorActionListener((v, actionId, ev) -> {
            if (actionId == EditorInfo.IME_ACTION_GO || (ev != null && ev.getKeyCode() == KeyEvent.KEYCODE_ENTER && ev.getAction() == KeyEvent.ACTION_DOWN)) {
                loadInActive(addr.getText().toString());
                addr.clearFocus();
                return true;
            }
            return false;
        });
        pill.addView(addr, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        // Status stops being a cryptic ":8765 A+ B- [3]" string and becomes labelled chips.
        chipsBox = new LinearLayout(this);
        chipsBox.setOrientation(LinearLayout.HORIZONTAL);
        chipsBox.setGravity(Gravity.CENTER_VERTICAL);
        pill.addView(chipsBox);

        bar.addView(pill, new LinearLayout.LayoutParams(0, Theme.dp(this, 32), 1f));
        root.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Theme.dp(this, 48)));

        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        progress.setVisibility(View.GONE);
        if (android.os.Build.VERSION.SDK_INT >= 21)
            progress.setProgressTintList(android.content.res.ColorStateList.valueOf(Theme.ACCENT));
        root.addView(progress, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Theme.dp(this, 2)));

        content = new FrameLayout(this);
        splitRoot = new LinearLayout(this);
        splitRoot.setOrientation(LinearLayout.VERTICAL);
        topBox = new FrameLayout(this);
        bottomBox = new FrameLayout(this);
        divider = new TextView(this);
        divider.setText("");
        divider.setGravity(Gravity.CENTER);
        divider.setBackground(Theme.fill(Theme.SURFACE, 0, this));
        // A visible pill handle so the drag target is discoverable, not an invisible 16dp strip.
        // setForeground needs API 23; on 21/22 the handle is drawn as a centered child instead.
        if (android.os.Build.VERSION.SDK_INT >= 23) {
            divider.setForeground(Theme.inset(Theme.fill(Theme.BORDER, 3, this),
                    Theme.dp(this, 150), Theme.dp(this, 7), Theme.dp(this, 150), Theme.dp(this, 7)));
        } else {
            divider.setTextColor(Theme.MUTED);
            divider.setTextSize(9);
            divider.setText("⋯⋯⋯");
        }
        setupDivider();
        splitRoot.addView(topBox, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(300)));
        splitRoot.addView(divider, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(16)));
        splitRoot.addView(bottomBox, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        tabBox = new FrameLayout(this);
        content.addView(splitRoot, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        content.addView(tabBox, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        root.addView(content, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        fullscreenBox = new FrameLayout(this);
        fullscreenBox.setBackgroundColor(Color.BLACK);
        fullscreenBox.setVisibility(View.GONE);
        root.addView(fullscreenBox, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(root);

        if ("split".equals(App.mode)) {
            attach(App.top, createWebView(App.top));
            attach(App.bottom, createWebView(App.bottom));
            loadInitial(App.top);
            loadInitial(App.bottom);
        }

        if ("browser".equals(App.mode)) {
            if (App.tabs.isEmpty()) newTab("", false);
            else activateTab(App.tab(App.activeTab) != null ? App.activeTab : App.tabs.get(0).id);
        }
        setMode(App.mode);
        root.post(() -> { if (!App.single) setSplitRatio(App.split); else setSingle(true); });

        // A link handed over by the system (default browser role) opens as a tab.
        root.post(() -> handleLaunchIntent(getIntent()));

        // Foreground service is opt-in: it is the only way to keep the bridge alive while
        // the app is backgrounded, and Android 8+ forces a sticky notification for it.
        // Off by default, and the notification is cancelled so the status bar stays clean.
        if (App.bgBridge) {
            Intent svc = new Intent(this, BridgeService.class);
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(svc); else startService(svc);
        } else {
            BridgeService.refresh(this);
        }
        updateBar();
    }

    public void setMode(String m) {
        App.mode = "browser".equals(m) ? "browser" : "split";
        Store.saveSettings();
        boolean browser = "browser".equals(App.mode);
        if (browser) {
            // Free the split WebViews' RAM while browsing.
            for (Pane p : new Pane[]{ App.top, App.bottom }) {
                if (p.wv != null) {
                    if (p.wv.getUrl() != null) p.lastUrl = p.wv.getUrl();
                    p.wv.destroy();
                    p.wv = null;
                }
            }
            topBox.removeAllViews();
            bottomBox.removeAllViews();
            Tab t = App.activeTab();
            if (t == null) newTab("", false);
            else activateTab(t.id);
        } else {
            if (App.top.wv == null) { attach(App.top, createWebView(App.top)); loadInitial(App.top); }
            if (App.bottom.wv == null) { attach(App.bottom, createWebView(App.bottom)); loadInitial(App.bottom); }
        }
        splitRoot.setVisibility(browser ? View.GONE : View.VISIBLE);
        tabBox.setVisibility(browser ? View.VISIBLE : View.GONE);
        tabsBtn.setVisibility(browser ? View.VISIBLE : View.GONE);
        updateBar();
    }

    private WebView currentWeb() {
        if ("browser".equals(App.mode)) { Tab t = App.activeTab(); return t != null ? t.wv : null; }
        return App.focused().wv;
    }

    private void goBack() { WebView w = currentWeb(); if (w != null && w.canGoBack()) w.goBack(); }
    private void goForward() { WebView w = currentWeb(); if (w != null && w.canGoForward()) w.goForward(); }
    private void reloadCurrent() { WebView w = currentWeb(); if (w != null) w.reload(); }

    private TextView navBtn(String label, View.OnClickListener l) {
        TextView t = Theme.text(this, label, Theme.TEXT, 13f);
        t.setGravity(Gravity.CENTER);
        t.setClickable(true);
        t.setFocusable(true);
        t.setBackground(Theme.pressable(Theme.fill(Theme.SURFACE2, 10, this)));
        Theme.pad(t, dp(12), dp(8), dp(12), dp(8));
        t.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        if (l != null) t.setOnClickListener(l);
        return t;
    }

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }

    /** Rebuilds the status chips: port, touch bridge, agent bridge, tab/pane count. */
    private void setChip(String label, int fg, int bg) {
        chipsBox.addView(Theme.chip(this, label, fg, bg));
    }

    void updateBar() {
        boolean a = AgentA11y.ready();
        chipsBox.removeAllViews();
        setChip(String.valueOf(App.port), Theme.MUTED, Theme.SURFACE);
        setChip(L10n.tr(a ? "chip_touch_on" : "chip_touch_off"), a ? Theme.SUCCESS : Theme.WARN, Theme.SURFACE);
        setChip(L10n.tr(App.bridgeEnabled ? "chip_agent_on" : "chip_agent_off"),
                App.bridgeEnabled ? Theme.SUCCESS : Theme.DANGER, Theme.SURFACE);
        if ("browser".equals(App.mode)) {
            Tab t = App.activeTab();
            addr.setText(t == null ? "" : t.url);
            setChip(String.valueOf(App.tabs.size()), Theme.MUTED, Theme.SURFACE);
            lockIcon.setColorFilter(t != null && t.url != null && t.url.startsWith("https://") ? Theme.SUCCESS : Theme.MUTED);
        } else {
            Pane f = App.focused();
            addr.setText(f.lastUrl == null ? "" : f.lastUrl);
            setChip(L10n.tr(f == App.top ? "chip_top" : "chip_bottom"),
                    f == App.top ? Theme.ACCENT : Theme.MUTED, Theme.SURFACE);
            lockIcon.setColorFilter(f.lastUrl != null && f.lastUrl.startsWith("https://") ? Theme.SUCCESS : Theme.MUTED);
        }
    }

    public void toggleBridge() {
        App.bridgeEnabled = !App.bridgeEnabled;
        App.prefs.edit().putBoolean("bridgeOn", App.bridgeEnabled).apply();
        // With bgBridge off this only cancels a stale notification; with it on, (re)start the FGS.
        if (App.bridgeEnabled && App.bgBridge) {
            Intent svc = new Intent(this, BridgeService.class);
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(svc); else startService(svc);
        }
        BridgeService.refresh(this);
        updateBar();
        App.event("bridge " + (App.bridgeEnabled ? "enabled" : "disabled"));
        Toast.makeText(this, App.bridgeEnabled ? L10n.tr("bridge_on") : L10n.tr("bridge_off"), Toast.LENGTH_SHORT).show();
    }

    /**
     * Sticky-notification toggle. The notification is the PRICE of keeping the bridge alive
     * while the app is backgrounded (Android 8+ forces one on every foreground service), so it
     * is opt-in and off by default. Not reachable over HTTP on purpose.
     */
    private void toggleBgBridge() {
        App.bgBridge = !App.bgBridge;
        App.prefs.edit().putBoolean("bgBridge", App.bgBridge).apply();
        if (App.bgBridge) {
            Intent svc = new Intent(this, BridgeService.class);
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(svc); else startService(svc);
        } else {
            try { stopService(new Intent(this, BridgeService.class)); } catch (Exception ignored) { }
            BridgeService.refresh(this);
        }
        Toast.makeText(this, L10n.tr(App.bgBridge ? "bg_on" : "bg_off"), Toast.LENGTH_LONG).show();
        App.event("bgBridge=" + App.bgBridge);
    }

    public View getRootView() { return root; }

    private void setupDivider() {
        divider.setOnTouchListener((v, e) -> {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    dragStartY = e.getRawY(); dragStartH = topBox.getHeight(); return true;
                case MotionEvent.ACTION_MOVE:
                    applyTopHeight((int) (dragStartH + (e.getRawY() - dragStartY))); return true;
                case MotionEvent.ACTION_UP:
                    int total = topBox.getHeight() + bottomBox.getHeight();
                    if (total > 0) { App.split = topBox.getHeight() / (float) total; App.prefs.edit().putFloat("split", App.split).apply(); }
                    long now = System.currentTimeMillis();
                    if (now - lastDivTap < 300 && Math.abs(e.getRawY() - dragStartY) < dp(8)) setSplitRatio(0.5f);
                    lastDivTap = now;
                    return true;
            }
            return false;
        });
    }

    private void applyTopHeight(int h) {
        int avail = root.getHeight() - bar.getHeight() - progress.getHeight() - divider.getHeight();
        int min = dp(100);
        h = Math.max(min, Math.min(Math.max(min, avail - min), h));
        ViewGroup.LayoutParams lp = topBox.getLayoutParams();
        lp.height = h;
        topBox.setLayoutParams(lp);
    }

    public void setSplitRatio(float ratio) {
        App.split = Math.max(0.15f, Math.min(0.85f, ratio));
        App.prefs.edit().putFloat("split", App.split).apply();
        if (!App.single) root.post(() -> {
            int avail = root.getHeight() - bar.getHeight() - progress.getHeight() - divider.getHeight();
            applyTopHeight((int) (avail * App.split));
        });
    }

    public void setSingle(boolean s) {
        App.single = s;
        App.prefs.edit().putBoolean("single", s).apply();
        divider.setVisibility(s ? View.GONE : View.VISIBLE);
        bottomBox.setVisibility(s ? View.GONE : View.VISIBLE);
        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) topBox.getLayoutParams();
        if (s) { lp.height = 0; lp.weight = 1f; } else { lp.weight = 0f; lp.height = dp(300); }
        topBox.setLayoutParams(lp);
        if (s) App.focus = "top";
        if (!s) setSplitRatio(App.split);
        updateBar();
    }

    @Override public boolean dispatchTouchEvent(MotionEvent ev) {
        if (ev.getActionMasked() == MotionEvent.ACTION_DOWN) {
            App.lastTouchX = ev.getRawX();
            App.lastTouchY = ev.getRawY();
            App.lastTouchTime = System.currentTimeMillis();
            App.event("touch " + Math.round(ev.getRawX()) + "," + Math.round(ev.getRawY()));
            if ("split".equals(App.mode) && !App.single && divider.getVisibility() == View.VISIBLE) {
                int[] dl = new int[2];
                divider.getLocationOnScreen(dl);
                String f = ev.getRawY() >= dl[1] ? "bottom" : "top";
                if (!f.equals(App.focus)) { App.focus = f; updateBar(); }
            }
        }
        return super.dispatchTouchEvent(ev);
    }

    private void loadInitial(Pane p) {
        if (p.lastUrl == null || p.lastUrl.isEmpty()) {
            p.wv.loadDataWithBaseURL("https://local.setup/",
                "<html dir='" + L10n.dir() + "'><body style='background:#131722;color:#d1d4dc;font-family:sans-serif;padding:24px;text-align:center'>"
                + "<h3>" + L10n.tr("bottom_url") + "</h3>"
                + "<input id='u' style='width:90%;padding:10px;font-size:16px' placeholder='https://...'>"
                + "<br><br><button style='padding:10px 32px;font-size:16px' onclick=\"var v=document.getElementById('u').value;if(v.indexOf('http')!==0)v='https://'+v;location.href=v\">" + L10n.tr("go") + "</button>"
                + "</body></html>", "text/html", "utf-8", null);
        } else p.wv.loadUrl(p.lastUrl);
    }

    private void attach(Pane p, WebView w) {
        FrameLayout box = p == App.top ? topBox : bottomBox;
        box.removeAllViews();
        if (p.wv != null && p.wv != w) p.wv.destroy();
        p.wv = w;
        box.addView(w, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    interface WebOwner {
        boolean desktop();
        boolean dark();
        void finished(WebView w, String url);
        void recover();
        String label();
    }

    private final Object jsBridge = new Object() {
        @JavascriptInterface public void __cb(String id, String json) { App.deliver(id, json); }
        @JavascriptInterface public void event(String json) {
            if (json.startsWith("NETFAIL")) { App.net(json); return; }
            if (json.startsWith("CONSOLE ")) {
                int sp = json.indexOf(' ', 8);
                String level = sp < 0 ? "log" : json.substring(8, sp);
                String msg = sp < 0 ? "" : json.substring(sp + 1);
                App.con(level, msg);
                return;
            }
            if (json.startsWith("SELECTION ")) {
                String sel = json.substring(10);
                App.main.post(() -> showSelectionBar(sel));
                return;
            }
            if (json.equals("SELECTION_CLEAR")) {
                App.main.post(MainActivity.this::hideSelectionBar);
                return;
            }
            App.event(json);
        }
    };

    /** Default WebView UA, cached statically so the bridge can use it off-Activity. */
    static String baseUa() {
        if (!defaultUa.isEmpty()) return defaultUa;
        if (App.ctx != null) {
            try { defaultUa = WebSettings.getDefaultUserAgent(App.ctx); } catch (Exception ignored) { }
        }
        return defaultUa;
    }

    static String buildUa(String base, boolean desktop) {
        if (base == null || base.isEmpty()) base = baseUa();
        String ua = base.replace("; wv", "");
        if (!desktop) return ua;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("Chrome/([\\d.]+)").matcher(ua);
        String ver = m.find() ? m.group(1) : "120.0.0.0";
        return "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/" + ver + " Safari/537.36";
    }

    public void applyDesktop(Pane p) {
        WebView w = p.wv;
        if (w == null) return;
        String cur = w.getSettings().getUserAgentString();
        String base = cur.contains("Android") ? cur : baseUa;
        w.getSettings().setUserAgentString(buildUa(base, p.desktop));
        App.prefs.edit().putBoolean("desktopTop", App.top.desktop).putBoolean("desktopBottom", App.bottom.desktop).apply();
        w.reload();
    }

    private WebView createWebView(Pane p) {
        return baseWebView(p.desktop, new WebOwner() {
            @Override public boolean desktop() { return p.desktop; }
            @Override public boolean dark() { return false; }
            @Override public String label() { return p.name; }
            @Override public void finished(WebView w, String url) {
                p.lastUrl = url;
                if (!url.startsWith("https://local.setup") && !url.equals("about:blank"))
                    App.prefs.edit().putString(p == App.top ? "topUrl" : "bottomUrl", url).apply();
                if (App.focused() == p && "split".equals(App.mode)) updateBar();
                App.event("nav " + p.name + " " + url);
            }
            @Override public void recover() {
                attach(p, createWebView(p));
                p.wv.loadUrl(p.lastUrl);
                App.event("renderer recovered " + p.name);
            }
        });
    }

    private WebView createTabWebView(Tab t) {
        return baseWebView(t.desktop, new WebOwner() {
            @Override public boolean desktop() { return t.desktop; }
            @Override public boolean dark() { return t.dark; }
            @Override public String label() { return "tab" + t.id; }
            @Override public void finished(WebView w, String url) { tabFinished(t, w, url); }
            @Override public void recover() {
                t.wv = createTabWebView(t);
                if (App.activeTab == t.id) {
                    tabBox.removeAllViews();
                    tabBox.addView(t.wv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                }
                if (t.url != null && !t.url.isEmpty()) t.wv.loadUrl(t.url);
                App.event("renderer recovered tab" + t.id);
            }
        });
    }

    /**
     * Selection action bar: copy / search / share the selected text.
     *
     * WebView.setCustomSelectionActionModeCallback does not exist in the
     * compileSdk we build against, and the platform selection menu cannot be
     * restyled anyway. So the bar is driven from the page side: agent.js watches
     * `selectionchange` and reports the selection, and we draw our own strip at
     * the bottom of the screen. That also matches the app's own design.
     */
    private void showSelectionBar(String text) {
        if (text == null || text.trim().isEmpty()) { hideSelectionBar(); return; }
        if (selBar != null && selBar.getVisibility() == View.VISIBLE) {
            App.selectionText = text;
            return;
        }
        App.selectionText = text;
        LinearLayout strip = new LinearLayout(this);
        strip.setOrientation(LinearLayout.HORIZONTAL);
        strip.setGravity(Gravity.CENTER_VERTICAL);
        strip.setPadding(dp(10), dp(6), dp(10), dp(6));
        strip.setBackground(Theme.card(Theme.SURFACE2, Theme.BORDER, 12, this));
        strip.addView(Theme.iconBtn(this, R.drawable.ic_copy, L10n.tr("sel_copy"), v -> {
            ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            cm.setPrimaryClip(ClipData.newPlainText("tv-selection", App.selectionText));
            Toast.makeText(this, L10n.tr("copied"), Toast.LENGTH_SHORT).show();
            hideSelectionBar();
        }));
        strip.addView(Theme.iconBtn(this, R.drawable.ic_search, L10n.tr("sel_search"), v -> {
            String q = Uri.encode(App.selectionText);
            String url = "google".equals(App.engine)
                    ? "https://www.google.com/search?q=" + q
                    : "https://www.bing.com/search?q=" + q;
            WebView w = activeWebView();
            if (w != null) w.loadUrl(url);
            hideSelectionBar();
        }));
        strip.addView(Theme.iconBtn(this, R.drawable.ic_share, L10n.tr("sel_share"), v -> {
            Intent si = new Intent(Intent.ACTION_SEND);
            si.setType("text/plain");
            si.putExtra(Intent.EXTRA_TEXT, App.selectionText);
            try { startActivity(Intent.createChooser(si, L10n.tr("share"))); }
            catch (Exception ignored) { }
            hideSelectionBar();
        }));
        strip.addView(Theme.iconBtn(this, R.drawable.ic_globe, L10n.tr("translate_sel"), v -> {
            WebView w = activeWebView();
            if (w != null) w.loadUrl(Translate.forText(App.selectionText, App.translateLang));
            hideSelectionBar();
        }));
        strip.addView(Theme.iconBtn(this, R.drawable.ic_close, L10n.tr("close"), v -> hideSelectionBar()));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(6), 0, dp(6), dp(6));
        root.addView(strip, lp);
        selBar = strip;
    }

    private void hideSelectionBar() {
        if (selBar != null) { root.removeView(selBar); selBar = null; }
        App.selectionText = "";
    }

    private WebView baseWebView(boolean desktop, WebOwner o) {
        WebView w = new WebView(this);
        WebSettings s = w.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setSupportZoom(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setJavaScriptCanOpenWindowsAutomatically(true);
        s.setSupportMultipleWindows(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setGeolocationEnabled(true);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        s.setTextZoom(App.textZoom);
        s.setUserAgentString(buildUa(baseUa, desktop));
        w.setBackgroundColor(Color.parseColor("#131722"));
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(w, true);
        // Remote debugging (chrome://inspect) hands every logged-in session to anyone with
        // a USB/adb or local DevTools client. Off unless the user explicitly turns it on.
        if (App.webDebug) WebView.setWebContentsDebuggingEnabled(true);
        w.addJavascriptInterface(jsBridge, "TWNative");

        w.setDownloadListener((url, ua, cd, mime, len) -> {
            try {
                android.app.DownloadManager.Request r = new android.app.DownloadManager.Request(Uri.parse(url));
                String ck = CookieManager.getInstance().getCookie(url);
                if (ck != null) r.addRequestHeader("Cookie", ck);
                r.addRequestHeader("User-Agent", ua);
                r.setMimeType(mime);
                String fn = android.webkit.URLUtil.guessFileName(url, cd, mime);
                r.setTitle(fn);
                r.setNotificationVisibility(android.app.DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
                ((android.app.DownloadManager) getSystemService(DOWNLOAD_SERVICE)).enqueue(r);
                App.event("download " + fn);
                Toast.makeText(this, L10n.tr("dl_running") + ": " + fn, Toast.LENGTH_SHORT).show();
            } catch (Exception e) { App.event("download failed: " + e); }
        });

        w.setWebViewClient(makeClient(o));
        w.setWebChromeClient(new WebChromeClient() {
            @Override public void onProgressChanged(WebView view, int p) {
                progress.setProgress(p);
                progress.setVisibility(p >= 100 ? View.GONE : View.VISIBLE);
            }
            @Override public boolean onShowFileChooser(WebView webView, ValueCallback<Uri[]> cb, FileChooserParams params) {
                if (filePathCallback != null) filePathCallback.onReceiveValue(null);
                filePathCallback = cb;
                Intent i = new Intent(Intent.ACTION_GET_CONTENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("*/*");
                try { startActivityForResult(Intent.createChooser(i, "Choose file"), FILE_REQ); }
                catch (Exception e) { filePathCallback = null; return false; }
                return true;
            }
            @Override public boolean onCreateWindow(WebView view, boolean isDialog, boolean isUserGesture, android.os.Message resultMsg) {
                // In browser mode a popup becomes a NEW TAB (real browser behavior).
                if ("browser".equals(App.mode)) {
                    Tab nt = new Tab(App.tabSeq++);
                    synchronized (App.tabs) { App.tabs.add(nt); }
                    nt.wv = createTabWebView(nt);
                    WebView.WebViewTransport t = (WebView.WebViewTransport) resultMsg.obj;
                    t.setWebView(nt.wv);
                    resultMsg.sendToTarget();
                    activateTab(nt.id);
                    App.event("popup -> tab" + nt.id);
                    return true;
                }
                AlertDialog d = new AlertDialog.Builder(MainActivity.this).create();
                WebView pw = popupWebView(d);
                d.setView(pw);
                d.show();
                if (d.getWindow() != null) d.getWindow().setLayout(
                    (int) (getResources().getDisplayMetrics().widthPixels * 0.94),
                    (int) (getResources().getDisplayMetrics().heightPixels * 0.82));
                WebView.WebViewTransport t = (WebView.WebViewTransport) resultMsg.obj;
                t.setWebView(pw);
                resultMsg.sendToTarget();
                App.event("popup opened");
                return true;
            }
            @Override public void onShowCustomView(View view, CustomViewCallback callback) {
                customView = view; customCb = callback;
                fullscreenBox.addView(view, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                fullscreenBox.setVisibility(View.VISIBLE);
                fullscreenBox.bringToFront();
                bar.setVisibility(View.GONE); progress.setVisibility(View.GONE);
                getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
            }
            @Override public void onHideCustomView() { hideFullscreen(); }
            @Override public boolean onJsAlert(WebView view, String url, String message, android.webkit.JsResult result) {
                // Keep the dialog alive: the agent can answer it via /dialog, the user via the sheet.
                App.Dialog d = new App.Dialog();
                d.type = "alert"; d.message = message; d.handler = result;
                synchronized (App.pendingDialogs) { App.pendingDialogs.add(d); }
                App.event("js alert: " + message);
                showDialogSheet();
                return true;
            }
            @Override public boolean onJsConfirm(WebView view, String url, String message, android.webkit.JsResult result) {
                App.Dialog d = new App.Dialog();
                d.type = "confirm"; d.message = message; d.handler = result;
                synchronized (App.pendingDialogs) { App.pendingDialogs.add(d); }
                App.event("js confirm: " + message);
                showDialogSheet();
                return true;
            }
            @Override public boolean onJsPrompt(WebView view, String url, String message, String defaultValue, android.webkit.JsPromptResult result) {
                App.Dialog d = new App.Dialog();
                d.type = "prompt"; d.message = message; d.defaultValue = defaultValue == null ? "" : defaultValue; d.handler = result;
                synchronized (App.pendingDialogs) { App.pendingDialogs.add(d); }
                App.event("js prompt: " + message);
                showDialogSheet();
                return true;
            }
            @Override public void onPermissionRequest(PermissionRequest request) {
                new AlertDialog.Builder(MainActivity.this)
                    .setTitle(L10n.tr("perm_camera_mic")).setMessage(request.getOrigin().toString())
                    .setPositiveButton(L10n.tr("allow"), (d, x) -> request.grant(request.getResources()))
                    .setNegativeButton(L10n.tr("deny"), (d, x) -> request.deny())
                    .setCancelable(false).show();
            }
            @Override public void onGeolocationPermissionsShowPrompt(String origin, GeolocationPermissions.Callback callback) {
                new AlertDialog.Builder(MainActivity.this)
                    .setTitle(L10n.tr("perm_location")).setMessage(origin)
                    .setPositiveButton(L10n.tr("allow"), (d, x) -> callback.invoke(origin, true, false))
                    .setNegativeButton(L10n.tr("deny"), (d, x) -> callback.invoke(origin, false, false))
                    .setCancelable(false).show();
            }
        });
        return w;
    }

    void hideFullscreen() {
        if (customView == null) return;
        fullscreenBox.removeAllViews();
        fullscreenBox.setVisibility(View.GONE);
        bar.setVisibility(View.VISIBLE);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_VISIBLE);
        if (customCb != null) customCb.onCustomViewHidden();
        customView = null; customCb = null;
    }

    private WebViewClient makeClient(WebOwner o) {
        return new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view, String url) {
                if (url.startsWith("http://") || url.startsWith("https://")) return false;
                if (url.startsWith("intent://")) {
                    int i = url.indexOf("browser_fallback_url=");
                    if (i >= 0) { view.loadUrl(Uri.decode(url.substring(i + 21).split(";")[0])); return true; }
                }
                try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); } catch (Exception ignored) { }
                return true;
            }
            @Override public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest req) {
                String host = req.getUrl().getHost();
                // Full request trace for GET /netlog (ring buffer, 300 entries) — not only failures.
                App.req(req.getMethod() + " " + (host == null ? "?" : host) + " " + req.getUrl().getPath()
                        + (req.isForMainFrame() ? " [main]" : ""));
                if (o.desktop() && req.isForMainFrame() && "GET".equalsIgnoreCase(req.getMethod())) {
                    String scheme = req.getUrl().getScheme();
                    if ("https".equals(scheme) || "http".equals(scheme)) {
                        WebResourceResponse r = fetchDesktop(req);
                        if (r != null) return r;
                    }
                }
                if (host == null) return null;
                if (App.blockImages) {
                    String path = req.getUrl().getPath().toLowerCase();
                    if (path.endsWith(".png") || path.endsWith(".jpg") || path.endsWith(".jpeg") || path.endsWith(".gif") || path.endsWith(".webp"))
                        return empty();
                }
                if (App.blockTrackers && TRACKERS.matcher(host).find()) return empty();
                return null;
            }
            @Override public void onReceivedError(WebView view, WebResourceRequest req, android.webkit.WebResourceError err) {
                App.net("WEBVIEW " + req.getMethod() + " " + req.getUrl() + " err=" + err.getErrorCode() + " " + err.getDescription() + (req.isForMainFrame() ? " [main]" : ""));
            }
            @Override public void onReceivedHttpError(WebView view, WebResourceRequest req, WebResourceResponse resp) {
                App.net("HTTP " + resp.getStatusCode() + " " + req.getMethod() + " " + req.getUrl() + (req.isForMainFrame() ? " [main]" : ""));
            }
            @Override public void onReceivedSslError(WebView view, android.webkit.SslErrorHandler handler, android.net.http.SslError error) {
                App.net("SSL " + error.getUrl() + " " + error.getPrimaryError());
                new AlertDialog.Builder(MainActivity.this)
                    .setTitle(L10n.tr("ssl_problem")).setMessage(L10n.tr("ssl_msg") + "\n" + error)
                    .setPositiveButton(L10n.tr("continue"), (d, x) -> handler.proceed())
                    .setNegativeButton(L10n.tr("cancel"), (d, x) -> handler.cancel())
                    .setCancelable(false).show();
            }
            @Override public void onPageFinished(WebView view, String url) {
                injectAgent(view);
                view.evaluateJavascript(o.desktop()
                    ? "TW.setViewport(" + App.desktopWidth + ")"
                    : "if(window.__twVpObs)TW.setViewport(0)", null);
                if (o.dark()) view.evaluateJavascript("TW.setDark(true)", null);
                o.finished(view, url);
            }
            @Override public boolean onRenderProcessGone(WebView view, android.webkit.RenderProcessGoneDetail detail) {
                o.recover();
                return true;
            }
            @Override public void onReceivedHttpAuthRequest(WebView view, android.webkit.HttpAuthHandler handler, String host, String realm) {
                // A page asking for credentials used to be dropped silently (no handler at
                // all), so the load just hung. Now the challenge is queued and can be
                // answered by the user in the sheet or by the agent via /httpauth.
                if (!App.httpAuthUser.isEmpty()) {
                    handler.proceed(App.httpAuthUser, App.httpAuthPass);
                    return;
                }
                App.AuthChallenge c = new App.AuthChallenge();
                c.host = host; c.realm = realm; c.handler = handler;
                synchronized (App.pendingAuth) { App.pendingAuth.add(c); }
                App.event("http auth: " + host + " realm=" + realm);
                showDialogSheet();
            }
        };
    }

    private WebView popupWebView(AlertDialog d) {
        WebView w = new WebView(this);
        WebSettings s = w.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setSupportZoom(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        s.setUserAgentString(buildUa(baseUa, false));
        CookieManager.getInstance().setAcceptThirdPartyCookies(w, true);
        w.addJavascriptInterface(jsBridge, "TWNative");
        w.setWebViewClient(new WebViewClient() {
            @Override public void onReceivedError(WebView view, WebResourceRequest req, android.webkit.WebResourceError err) {
                App.net("POPUP " + req.getUrl() + " err=" + err.getErrorCode() + " " + err.getDescription());
            }
            @Override public void onReceivedSslError(WebView view, android.webkit.SslErrorHandler handler, android.net.http.SslError error) {
                App.net("POPUP SSL " + error.getUrl() + " " + error.getPrimaryError());
                handler.cancel();
            }
        });
        w.setWebChromeClient(new WebChromeClient() {
            @Override public void onCloseWindow(WebView window) { d.dismiss(); App.event("popup closed"); }
        });
        d.setOnDismissListener(x -> w.destroy());
        return w;
    }

    private static final java.util.regex.Pattern TRACKERS = java.util.regex.Pattern.compile(
        "(doubleclick|googlesyndication|google-analytics|googletagmanager|facebook|hotjar|scorecardresearch|adsystem|adservice|criteo|taboola|outbrain|amazon-adsystem|moatads|quantserve)");

    private static WebResourceResponse empty() {
        return new WebResourceResponse("text/plain", "utf-8", new ByteArrayInputStream(new byte[0]));
    }

    private WebResourceResponse fetchDesktop(WebResourceRequest req) {
        try {
            String url = req.getUrl().toString();
            String host = req.getUrl().getHost();
            String desktopUa = buildUa(baseUa, true);
            java.net.HttpURLConnection c = null;
            String finalUrl = url;
            for (int i = 0; i < 5; i++) {
                java.net.URL u = new java.net.URL(finalUrl);
                if (!u.getHost().equals(host)) return null;
                c = (java.net.HttpURLConnection) u.openConnection();
                c.setInstanceFollowRedirects(false);
                c.setConnectTimeout(10000);
                c.setReadTimeout(20000);
                c.setRequestProperty("User-Agent", desktopUa);
                c.setRequestProperty("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8");
                c.setRequestProperty("Accept-Language", L10n.fa() ? "fa-IR,fa;q=0.9,en-US;q=0.8,en;q=0.7" : "en-US,en;q=0.9");
                String ck = CookieManager.getInstance().getCookie(finalUrl);
                if (ck != null) c.setRequestProperty("Cookie", ck);
                int code = c.getResponseCode();
                if (code >= 300 && code < 400) {
                    String loc = c.getHeaderField("Location");
                    c.disconnect();
                    if (loc == null) return null;
                    finalUrl = new java.net.URL(new java.net.URL(finalUrl), loc).toString();
                    continue;
                }
                break;
            }
            if (c == null) return null;
            String ct = c.getContentType();
            if (ct == null || !ct.toLowerCase().contains("text/html")) { c.disconnect(); return null; }
            java.util.List<String> sc = c.getHeaderFields().get("Set-Cookie");
            if (sc != null) for (String v : sc) CookieManager.getInstance().setCookie(finalUrl, v);
            InputStream in = c.getInputStream();
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[65536];
            int r; long total = 0;
            while ((r = in.read(buf)) > 0) {
                total += r;
                if (total > 8_000_000) { in.close(); c.disconnect(); return null; }
                bos.write(buf, 0, r);
            }
            in.close();
            String charset = "utf-8";
            int ci = ct.toLowerCase().indexOf("charset=");
            if (ci >= 0) charset = ct.substring(ci + 8).trim();
            String html = new String(bos.toByteArray(), charset);
            String spoof = buildSpoof(desktopUa);
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("<head[^>]*>", java.util.regex.Pattern.CASE_INSENSITIVE).matcher(html);
            html = m.find() ? html.substring(0, m.end()) + spoof + html.substring(m.end()) : spoof + html;
            c.disconnect();
            App.event("desktop-fetch " + finalUrl);
            return new WebResourceResponse("text/html", charset, new ByteArrayInputStream(html.getBytes(charset)));
        } catch (Exception e) {
            App.net("DESKTOPFETCH " + req.getUrl() + " " + e);
            return null;
        }
    }

    private static String buildSpoof(String ua) {
        String u = JSONObject.quote(ua);
        return "<script>(function(){var UA=" + u + ";"
            + "var ver=(UA.match(/Chrome\\/([\\d.]+)/)||[])[1]||'120.0.0.0';var major=ver.split('.')[0];"
            + "function dp(o,k,v){try{Object.defineProperty(o,k,{get:function(){return v},configurable:true})}catch(e){}}"
            + "dp(navigator,'userAgent',UA);dp(navigator,'appVersion',UA.replace('Mozilla/',''));"
            + "dp(navigator,'platform','Win32');dp(navigator,'maxTouchPoints',0);dp(navigator,'vendor','Google Inc.');"
            + "var brands=[{brand:'Not_A Brand',version:'8'},{brand:'Chromium',version:major},{brand:'Google Chrome',version:major}];"
            + "var uad={brands:brands,mobile:false,platform:'Windows',"
            + "getHighEntropyValues:function(){return Promise.resolve({brands:brands,mobile:false,platform:'Windows',platformVersion:'15.0.0',architecture:'x86',bitness:'64',model:'',uaFullVersion:ver,fullVersionList:brands})},"
            + "toJSON:function(){return{brands:brands,mobile:false,platform:'Windows'}}};"
            + "dp(navigator,'userAgentData',uad);"
            + "dp(screen,'width',1920);dp(screen,'height',1080);dp(screen,'availWidth',1920);dp(screen,'availHeight',1040);"
            + "var mm=window.matchMedia.bind(window);"
            + "function mk(q,val){return{matches:val,media:q,onchange:null,addEventListener:function(){},removeEventListener:function(){},addListener:function(){},removeListener:function(){},dispatchEvent:function(){return false}}}"
            + "window.matchMedia=function(q){var s=String(q).toLowerCase().replace(/\\s+/g,'');"
            + "if(s.indexOf('pointer:coarse')>=0||s.indexOf('any-pointer:coarse')>=0||s.indexOf('hover:none')>=0)return mk(q,false);"
            + "if(s.indexOf('pointer:fine')>=0||s.indexOf('any-pointer:fine')>=0||s.indexOf('hover:hover')>=0)return mk(q,true);"
            + "return mm(q)};"
            + "})();</script>";
    }

    private void injectAgent(WebView view) {
        try {
            InputStream in = getAssets().open("agent.js");
            byte[] buf = new byte[in.available()];
            int off = 0, r;
            while (off < buf.length && (r = in.read(buf, off, buf.length - off)) > 0) off += r;
            in.close();
            view.evaluateJavascript(new String(buf, "UTF-8"), null);
        } catch (Exception e) { App.event("inject failed: " + e); }
    }

    public Tab newTab(String url, boolean incognito) {
        if (App.tabs.size() >= 12) { Toast.makeText(this, L10n.tr("tab_limit"), Toast.LENGTH_SHORT).show(); return App.activeTab(); }
        Tab t = new Tab(App.tabSeq++);
        t.incognito = incognito;
        t.url = url == null ? "" : url;
        synchronized (App.tabs) { App.tabs.add(t); }
        activateTab(t.id);
        Store.saveTabs();
        return t;
    }

    public void activateTab(int id) {
        Tab t = App.tab(id);
        if (t == null) return;
        // RAM guard: keep at most 2 live WebViews (active + most recently used other).
        ArrayList<Tab> live = new ArrayList<>();
        synchronized (App.tabs) { for (Tab x : App.tabs) if (x.wv != null && x.id != id) live.add(x); }
        Collections.sort(live, (a, b) -> Long.compare(b.lastUsed, a.lastUsed));
        for (int i = 1; i < live.size(); i++) {
            Tab x = live.get(i);
            x.url = x.wv.getUrl() != null ? x.wv.getUrl() : x.url;
            x.state = new Bundle();
            x.wv.saveState(x.state);
            x.wv.destroy();
            x.wv = null;
        }
        App.activeTab = id;
        t.lastUsed = System.currentTimeMillis();
        if (t.wv == null) {
            t.wv = createTabWebView(t);
            if (t.state != null) { t.wv.restoreState(t.state); t.state = null; }
            else if (t.url == null || t.url.isEmpty()) {
                if (App.homepage != null && !App.homepage.isEmpty()) t.wv.loadUrl(App.homepage);
                else t.wv.loadDataWithBaseURL("https://speeddial.local/", speedDialHtml(), "text/html", "utf-8", null);
            } else t.wv.loadUrl(t.url);
        }
        tabBox.removeAllViews();
        tabBox.addView(t.wv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        mirrorTop(t);
        addr.setText(t.url == null ? "" : t.url);
        updateBar();
        Store.saveTabs();
    }

    public void closeTab(int id) {
        Tab t = App.tab(id);
        if (t == null) return;
        boolean wasActive = App.activeTab == id;
        if (t.wv != null) { t.wv.destroy(); t.wv = null; }
        synchronized (App.tabs) { App.tabs.remove(t); }
        if (wasActive) {
            if (App.tabs.isEmpty()) { App.activeTab = -1; newTab("", false); }
            else activateTab(App.tabs.get(App.tabs.size() - 1).id);
        }
        Store.saveTabs();
        updateBar();
    }

    /**
     * The system is short on memory. A WebView is one of the heaviest objects on
     * Android, so we release the WebViews of background tabs (the tab itself and
     * its URL survive — reopening it reloads the page) instead of letting the OS
     * kill the whole process.
     */
    @Override public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level < TRIM_MEMORY_RUNNING_LOW) return;
        App.event("onTrimMemory level=" + level);
        try {
            if (level >= TRIM_MEMORY_COMPLETE) {
                // Everything but the active tab can go.
                synchronized (App.tabs) {
                    for (Tab t : App.tabs) {
                        if (t.id == App.activeTab) continue;
                        if (t.wv != null) { t.wv.destroy(); t.wv = null; t.lastUsed = 0; }
                    }
                }
                if (App.activity != null && App.activeTab >= 0) activateTab(App.activeTab);
            } else {
                // Mild pressure: drop the cache of the least recently used tabs.
                long now = System.currentTimeMillis();
                synchronized (App.tabs) {
                    for (Tab t : App.tabs) {
                        if (t.id == App.activeTab || t.wv == null) continue;
                        if (now - t.lastUsed < 5 * 60_000L) continue;
                        t.wv.clearCache(true);
                    }
                }
            }
        } catch (Exception ignored) { }
    }

    @Override public void onLowMemory() {
        super.onLowMemory();
        App.event("onLowMemory");
        try {
            if (App.top != null && App.top.wv != null) App.top.wv.clearCache(true);
            if (App.bottom != null && App.bottom.wv != null) App.bottom.wv.clearCache(true);
        } catch (Exception ignored) { }
    }

    private void mirrorTop(Tab t) {
        App.browserPane.wv = t.wv;
        App.browserPane.lastUrl = t.url;
        App.browserPane.desktop = t.desktop;
    }

    public void applyTabDesktop(Tab t) {
        if (t.wv == null) return;
        String cur = t.wv.getSettings().getUserAgentString();
        String base = cur.contains("Android") ? cur : baseUa;
        t.wv.getSettings().setUserAgentString(buildUa(base, t.desktop));
        Store.saveTabs();
        t.wv.reload();
    }

    private void tabFinished(Tab t, WebView w, String url) {
        t.url = url;
        String title = w.getTitle();
        t.title = title == null || title.isEmpty() ? url : title;
        t.lastUsed = System.currentTimeMillis();
        if (url.startsWith("http") && !t.incognito) recordHistory(url, t.title);
        if (App.activeTab == t.id) { mirrorTop(t); addr.setText(url); updateBar(); }
        Store.saveTabs();
        App.event("nav tab" + t.id + " " + url);
    }

    private void recordHistory(String url, String title) {
        synchronized (App.history) {
            if (!App.history.isEmpty()) {
                String[] last = App.history.peekLast();
                if (last[0].equals(url)) { last[1] = title; return; }
            }
            App.history.addLast(new String[]{ url, title, String.valueOf(System.currentTimeMillis()) });
            while (App.history.size() > 500) App.history.removeFirst();
        }
    }

    public void loadInActive(String input) {
        String s = input == null ? "" : input.trim();
        if (s.isEmpty()) return;
        String url = looksLikeUrl(s) ? (s.startsWith("http") ? s : "https://" + s) : searchUrl(s);
        if ("browser".equals(App.mode)) {
            Tab t = App.activeTab();
            if (t == null) newTab(url, false);
            else { if (t.wv == null) activateTab(t.id); t.wv.loadUrl(url); }
        } else {
            Pane p = App.focused();
            if (p.wv != null) p.wv.loadUrl(url);
        }
    }

    private static boolean looksLikeUrl(String s) {
        if (s.startsWith("http://") || s.startsWith("https://") || s.startsWith("about:")) return true;
        return !s.contains(" ") && s.contains(".") && !s.startsWith(".");
    }

    static String searchUrl(String q) {
        try {
            String e = URLEncoder.encode(q, "UTF-8");
            switch (App.engine) {
                case "bing": return "https://www.bing.com/search?q=" + e;
                case "duckduckgo": return "https://duckduckgo.com/?q=" + e;
                default: return "https://www.google.com/search?q=" + e;
            }
        } catch (Exception ex) { return "https://www.google.com/search?q=" + q; }
    }

    private static String esc(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;");
    }

    private String speedDialHtml() {
        StringBuilder bm = new StringBuilder();
        synchronized (App.bookmarks) {
            int n = 0;
            for (String[] b : App.bookmarks) {
                if (n++ >= 8) break;
                bm.append("<a class='tile' href='").append(esc(b[0])).append("'><div class='ic'>").append(esc(b[1].isEmpty() ? "?" : b[1].substring(0, 1).toUpperCase())).append("</div><div class='tt'>").append(esc(b[1])).append("</div></a>");
            }
        }
        StringBuilder rc = new StringBuilder();
        synchronized (App.history) {
            int n = 0;
            java.util.Iterator<String[]> it = App.history.descendingIterator();
            while (it.hasNext() && n++ < 6) {
                String[] h = it.next();
                rc.append("<a class='row' href='").append(esc(h[0])).append("'>").append(esc(h[1])).append("<span>").append(esc(h[0])).append("</span></a>");
            }
        }
        String engineAction = "https://www.google.com/search?q=";
        if ("bing".equals(App.engine)) engineAction = "https://www.bing.com/search?q=";
        else if ("duckduckgo".equals(App.engine)) engineAction = "https://duckduckgo.com/?q=";
        return "<!DOCTYPE html><html dir='" + L10n.dir() + "'><head><meta name='viewport' content='width=device-width,initial-scale=1'>"
            + "<style>body{background:#131722;color:#d1d4dc;font-family:sans-serif;margin:0;padding:28px 18px}"
            + "h1{font-size:22px;text-align:center;color:#2962ff}form{display:flex;max-width:560px;margin:18px auto}"
            + "input{flex:1;padding:12px;font-size:16px;border:1px solid #2a2e39;border-radius:8px;background:#1e222d;color:#d1d4dc}"
            + "h3{margin:26px 4px 10px;font-size:14px;color:#787b86}.grid{display:flex;flex-wrap:wrap;gap:10px}"
            + ".tile{width:86px;text-decoration:none;color:#d1d4dc;text-align:center}.ic{width:52px;height:52px;margin:0 auto;border-radius:14px;background:#1e222d;color:#2962ff;font-size:24px;line-height:52px}.tt{font-size:11px;margin-top:6px;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}"
            + ".row{display:block;padding:9px 6px;border-bottom:1px solid #1e222d;color:#d1d4dc;text-decoration:none;font-size:14px}.row span{display:block;font-size:11px;color:#787b86;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}"
            + "</style></head><body><h1>" + L10n.tr("app_name") + "</h1>"
            + "<form onsubmit=\"location.href='" + engineAction + "'+encodeURIComponent(document.getElementById('q').value);return false\">"
            + "<input id='q' placeholder='" + L10n.tr("search_or_url") + "'></form>"
            + (bm.length() > 0 ? "<h3>" + L10n.tr("speed_bookmarks") + "</h3><div class='grid'>" + bm + "</div>" : "")
            + (rc.length() > 0 ? "<h3>" + L10n.tr("speed_recent") + "</h3>" + rc : "")
            + "</body></html>";
    }

    /** One actionable row in a sheet. Runnable-based: no fragile switch(index) mapping. */
    private static final class Item {
        final int icon; final String title; final String sub; final Runnable act;
        Item(int icon, String title, String sub, Runnable act) {
            this.icon = icon; this.title = title; this.sub = sub; this.act = act;
        }
    }

    private void addTiles(LinearLayout body, java.util.ArrayList<Item> items) {
        for (final Item it : items) {
            LinearLayout t = Theme.tile(this, it.icon, it.title, it.sub, Theme.ACCENT, v -> {
                dismissSheet();
                if (it.act != null) it.act.run();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMargins(dp(4), 0, dp(4), dp(6));
            body.addView(t, lp);
        }
    }

    private AlertDialog sheetDlg;

    private void dismissSheet() {
        try { if (sheetDlg != null && sheetDlg.isShowing()) sheetDlg.dismiss(); } catch (Exception ignored) { }
        sheetDlg = null;
    }

    /** Shared sheet shell: rounded card, header with icon + close, scrollable tile body. */
    private void showSheet(String title, int titleIcon, java.util.ArrayList<Item> items,
                           java.util.ArrayList<Item> footer) {
        dismissSheet();
        LinearLayout body = Theme.sheet(this);
        body.addView(Theme.header(this, title, titleIcon, v -> dismissSheet()));
        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        addTiles(list, items);
        sv.addView(list);
        body.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        if (footer != null && !footer.isEmpty()) {
            body.addView(Theme.rule(this));
            addTiles(body, footer);
        }
        sheetDlg = new AlertDialog.Builder(this).setView(body).create();
        sheetDlg.show();
        if (sheetDlg.getWindow() != null) {
            sheetDlg.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
            sheetDlg.getWindow().setLayout(
                    (int) (getResources().getDisplayMetrics().widthPixels * 0.93),
                    ViewGroup.LayoutParams.WRAP_CONTENT);
        }
    }

    private void showMenu() {
        java.util.ArrayList<Item> items = new java.util.ArrayList<>();
        if ("browser".equals(App.mode)) {
            final Tab t = App.activeTab();
            items.add(new Item(R.drawable.ic_plus, L10n.tr("new_tab"), null, () -> newTab("", false)));
            items.add(new Item(R.drawable.ic_eyeoff, L10n.tr("new_incognito"), L10n.tr("incognito_note"), () -> newTab("", true)));
            items.add(new Item(R.drawable.ic_tabs, L10n.tr("tabs"), String.valueOf(App.tabs.size()), this::tabSwitcher));
            items.add(new Item(R.drawable.ic_star, L10n.tr("bookmarks"), null, this::bookmarksDialog));
            items.add(new Item(R.drawable.ic_history, L10n.tr("history"), null, this::historyDialog));
            items.add(new Item(R.drawable.ic_download, L10n.tr("downloads"), null, this::downloadsDialog));
            items.add(new Item(R.drawable.ic_search, L10n.tr("find_page"), null, this::findDialog));
            items.add(new Item(R.drawable.ic_bookmark, t != null && isBookmarked(t.url) ? L10n.tr("unbookmark_page") : L10n.tr("bookmark_page"), null, this::bookmarkCurrent));
            items.add(new Item(R.drawable.ic_share, L10n.tr("share"), null, this::sharePage));
            items.add(new Item(R.drawable.ic_copy, L10n.tr("copy_url"), null, this::copyUrl));
            items.add(new Item(R.drawable.ic_desktop, L10n.tr("desktop_site"), t != null && t.desktop ? L10n.tr("state_on") : L10n.tr("state_off"),
                    () -> { if (t != null) { t.desktop = !t.desktop; t.wv.getSettings().setUserAgentString(buildUa(baseUa, t.desktop)); Store.saveTabs(); t.wv.reload(); } }));
            items.add(new Item(R.drawable.ic_moon, L10n.tr("dark_page"), t != null && t.dark ? L10n.tr("state_on") : L10n.tr("state_off"),
                    () -> { if (t != null) { t.dark = !t.dark; Store.saveTabs(); if (t.wv != null) t.wv.evaluateJavascript("TW.setDark(" + t.dark + ")", null); } }));
            items.add(new Item(R.drawable.ic_textsize, L10n.tr("text_size"), App.textZoom + "%", this::textSizeDialog));
            items.add(new Item(R.drawable.ic_book, L10n.tr("read_mode"), L10n.tr("read_mode_sub"), this::toggleReadMode));
            items.add(new Item(R.drawable.ic_globe, L10n.tr("default_browser"), L10n.tr("default_browser_sub"), this::openDefaultBrowserSettings));
            items.add(new Item(R.drawable.ic_chart, L10n.tr("ai_hub"), L10n.tr("ai_hub_sub"), this::openAiHub));
            items.add(new Item(R.drawable.ic_globe, L10n.tr("translate_page"),
                    Translate.label(App.translateLang), this::translateDialog));
            items.add(new Item(R.drawable.ic_sliders, L10n.tr("settings"), null, this::settingsDialog));
            items.add(new Item(R.drawable.ic_layout, L10n.tr("to_split"), null, () -> setMode("split")));
            items.add(new Item(R.drawable.ic_globe, L10n.tr("a11y"), AgentA11y.ready() ? L10n.tr("state_on") : L10n.tr("state_off"), this::openA11y));
            items.add(new Item(R.drawable.ic_bolt, L10n.tr("agent_connect"), ":" + App.port, this::agentConnectDialog));
            items.add(new Item(R.drawable.ic_info, L10n.tr("bridge_info"), null, this::bridgeInfo));
            items.add(new Item(R.drawable.ic_power, L10n.tr(App.bridgeEnabled ? "bridge_off" : "bridge_on"),
                    L10n.tr("bridge_switch_sub"), this::toggleBridge));
            items.add(new Item(R.drawable.ic_notification, L10n.tr(App.bgBridge ? "bg_off" : "bg_on"),
                    L10n.tr("bg_sub"), this::toggleBgBridge));
        } else {
            items.add(new Item(R.drawable.ic_chart, L10n.tr("chart"), null, () -> App.top.wv.loadUrl("https://www.tradingview.com/chart/")));
            items.add(new Item(R.drawable.ic_search, L10n.tr("screener"), null, () -> App.top.wv.loadUrl("https://www.tradingview.com/screener/")));
            items.add(new Item(R.drawable.ic_swap, L10n.tr("swap"), null, this::swapPanes));
            items.add(new Item(R.drawable.ic_layout, L10n.tr(App.single ? "layout_split" : "layout_single"), null, () -> setSingle(!App.single)));
            items.add(new Item(R.drawable.ic_pin, L10n.tr("split_5050"), null, () -> setSplitRatio(0.5f)));
            items.add(new Item(R.drawable.ic_link, L10n.tr("bottom_url"), null, () -> promptUrl(App.bottom)));
            items.add(new Item(R.drawable.ic_eyeoff, L10n.tr(App.bottom.sleeping ? "wake_bottom" : "sleep_bottom"),
                    L10n.tr("ram_note"), () -> sleepBottom(!App.bottom.sleeping)));
            items.add(new Item(R.drawable.ic_shield, L10n.tr(App.blockTrackers ? "trackers_blocked" : "trackers_allowed"), null,
                    () -> { App.blockTrackers = !App.blockTrackers; Store.saveSettings(); reloadPanes(); }));
            items.add(new Item(R.drawable.ic_download, L10n.tr(App.blockImages ? "images_blocked" : "images_allowed"), null,
                    () -> { App.blockImages = !App.blockImages; Store.saveSettings(); reloadPanes(); }));
            items.add(new Item(R.drawable.ic_desktop, L10n.tr("desktop_site"),
                    (App.top.desktop && (App.bottom == null || App.bottom.desktop)) ? L10n.tr("state_on") : L10n.tr("state_off"),
                    () -> { boolean dv = !App.top.desktop; App.top.desktop = dv; App.bottom.desktop = dv; applyDesktop(App.top); applyDesktop(App.bottom); }));
            items.add(new Item(R.drawable.ic_star, L10n.tr("bookmarks"), null, this::bookmarksDialog));
            items.add(new Item(R.drawable.ic_history, L10n.tr("history"), null, this::historyDialog));
            items.add(new Item(R.drawable.ic_download, L10n.tr("downloads"), null, this::downloadsDialog));
            items.add(new Item(R.drawable.ic_sliders, L10n.tr("settings"), null, this::settingsDialog));
            items.add(new Item(R.drawable.ic_globe, L10n.tr("to_browser"), null, () -> setMode("browser")));
            items.add(new Item(R.drawable.ic_globe, L10n.tr("a11y"), AgentA11y.ready() ? L10n.tr("state_on") : L10n.tr("state_off"), this::openA11y));
            items.add(new Item(R.drawable.ic_bolt, L10n.tr("agent_connect"), ":" + App.port, this::agentConnectDialog));
            items.add(new Item(R.drawable.ic_info, L10n.tr("bridge_info"), null, this::bridgeInfo));
            items.add(new Item(R.drawable.ic_power, L10n.tr(App.bridgeEnabled ? "bridge_off" : "bridge_on"),
                    L10n.tr("bridge_switch_sub"), this::toggleBridge));
            items.add(new Item(R.drawable.ic_notification, L10n.tr(App.bgBridge ? "bg_off" : "bg_on"),
                    L10n.tr("bg_sub"), this::toggleBgBridge));
        }
        showSheet(L10n.tr("menu"), R.drawable.ic_menu, items, null);
    }

    private void reloadPanes() {
        if (App.top != null && App.top.wv != null) App.top.wv.reload();
        if (App.bottom != null && App.bottom.wv != null) App.bottom.wv.reload();
    }

    private boolean isBookmarked(String url) {
        if (url == null) return false;
        synchronized (App.bookmarks) { for (String[] b : App.bookmarks) if (b[0].equals(url)) return true; }
        return false;
    }

    /**
     * The only way to open the pairing window: the user taps here, then the agent has
     * 60 seconds to call GET /pair. There is deliberately no HTTP route that opens it,
     * so a malicious page on the phone cannot mint itself access to the bridge.
     */
    private void agentConnectDialog() {
        App.openPairing();
        BridgeService.refresh(this);
        updateBar();
        LinearLayout body = Theme.sheet(this);
        body.addView(Theme.header(this, L10n.tr("agent_connect"), R.drawable.ic_bolt, v -> dismissSheet()));
        TextView expl = Theme.text(this, L10n.tr("pair_explain"), Theme.MUTED, 12f);
        Theme.pad(expl, dp(12), 0, dp(12), dp(8));
        body.addView(expl);
        TextView tok = Theme.text(this, "token: " + App.bridgeToken, Theme.ACCENT, 11f);
        tok.setTypeface(android.graphics.Typeface.MONOSPACE);
        tok.setTextIsSelectable(true);
        Theme.pad(tok, dp(12), dp(6), dp(12), dp(10));
        tok.setBackground(Theme.card(Theme.SURFACE2, Theme.BORDER, 10, this));
        body.addView(tok);
        TextView cmd = Theme.text(this, "curl -s http://127.0.0.1:" + App.port + "/pair", Theme.TEXT, 10.5f);
        cmd.setTypeface(android.graphics.Typeface.MONOSPACE);
        cmd.setTextIsSelectable(true);
        Theme.pad(cmd, dp(12), dp(8), dp(12), dp(8));
        body.addView(cmd);
        body.addView(Theme.rule(this));
        TextView cp = Theme.actionBtn(this, L10n.tr("copy_token"), Theme.ACCENT, Color.WHITE, v -> {
            ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            cm.setPrimaryClip(ClipData.newPlainText("tv-token", App.bridgeToken));
            Toast.makeText(this, L10n.tr("copied"), Toast.LENGTH_SHORT).show();
            dismissSheet();
        });
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        flp.setMargins(dp(6), dp(8), dp(6), dp(2));
        body.addView(cp, flp);
        sheetDlg = new AlertDialog.Builder(this).setView(body).create();
        sheetDlg.show();
        if (sheetDlg.getWindow() != null) {
            sheetDlg.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
            sheetDlg.getWindow().setLayout((int) (getResources().getDisplayMetrics().widthPixels * 0.93),
                    ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        App.event("pairing window opened by user");
    }

    /**
     * Fetches the favicon of a tab in the background and swaps the letter badge
     * for it when it arrives. Runs off the main thread — the network call must
     * never block the UI.
     */
    private void loadFaviconInto(final LinearLayout row, final Tab t) {
        if (row == null || t == null || t.url == null || !t.url.startsWith("http")) return;
        final View badge = row.findViewWithTag("badge");
        if (badge == null) return;
        new Thread(() -> {
            try {
                Pane p = new Pane("top", t.url, t.desktop);
                final String iconUrl = Favicon.urlOf(p);
                if (iconUrl == null) return;
                final byte[] png = Favicon.fetch(iconUrl);
                if (png == null || png.length == 0) return;
                final android.graphics.drawable.Drawable d = Favicon.drawable(png);
                if (d == null) return;
                App.main.post(() -> {
                    try {
                        if (!(badge instanceof android.widget.ImageView)) return;
                        android.widget.ImageView iv = (android.widget.ImageView) badge;
                        iv.setImageDrawable(d);
                        iv.setScaleType(android.widget.ImageView.ScaleType.CENTER_INSIDE);
                        iv.setPadding(dp(4), dp(4), dp(4), dp(4));
                        iv.setBackground(Theme.fill(Theme.SURFACE2, 8, MainActivity.this));
                    } catch (Exception ignored) { }
                });
            } catch (Exception ignored) { }
        }, "favicon").start();
    }

    /**
     * Translates the page block by block, in place. No Google proxy involved:
     * the app calls the free engines itself and writes the results into the DOM,
     * so this works even where translate.goog is blocked.
     */
    private void translateInline() {
        WebView w = activeWebView();
        if (w == null) { Toast.makeText(this, L10n.tr("no_page"), Toast.LENGTH_SHORT).show(); return; }
        final String to = App.translateLang;
        Toast.makeText(this, L10n.tr("translate_loading") + " (" + Translate.label(to) + ")", Toast.LENGTH_SHORT).show();
        w.evaluateJavascript("(function(){return (window.TW&&TW.textBlocks)?TW.textBlocks(25):[]})()", blocks -> {
            if (blocks == null || blocks.equals("[]") || blocks.equals("null")) {
                Toast.makeText(this, L10n.tr("translate_unsupported"), Toast.LENGTH_SHORT).show();
                return;
            }
            try {
                org.json.JSONArray arr = new org.json.JSONArray(blocks);
                final org.json.JSONArray pairs = new org.json.JSONArray();
                final int[] stats = new int[]{ 0, 0 };
                new Thread(() -> {
                    java.util.LinkedHashMap<String, String> cache = new java.util.LinkedHashMap<>();
                    int done = 0, failed = 0;
                    for (int i = 0; i < arr.length() && done < 25; i++) {
                        org.json.JSONObject blk = arr.optJSONObject(i);
                        if (blk == null) continue;
                        String txt = blk.optString("text", "");
                        String tr = cache.get(txt);
                        if (tr == null) {
                            Translate.Result r = Translate.apiText(txt, to);
                            if (r.text == null) { failed++; continue; }
                            tr = r.text;
                            cache.put(txt, tr);
                        }
                        pairs.put(new org.json.JSONArray().put(blk.optInt("i", 0)).put(tr));
                        done++;
                        try { Thread.sleep(120); } catch (InterruptedException ignored) { }
                    }
                    stats[0] = done; stats[1] = failed;
                    final String js = "return TW.applyBlocks(" + pairs + ")";
                    MainActivity.this.runOnUiThread(() -> {
                        WebView ww = activeWebView();
                        if (ww != null) ww.evaluateJavascript(js, null);
                        Toast.makeText(MainActivity.this,
                                L10n.tr("translate_done") + ": " + stats[0], Toast.LENGTH_SHORT).show();
                    });
                }, "translate").start();
            } catch (Exception e) {
                Toast.makeText(this, L10n.tr("translate_unsupported"), Toast.LENGTH_SHORT).show();
            }
        });
    }

    /** Language picker for page translation. */
    private void translateDialog() {
        LinearLayout l = dialogList();
        for (final String[] lang : Translate.LANGS) {
            boolean sel = lang[0].equals(App.translateLang);
            addRow(l, rowX(lang[1], lang[0], sel ? "\u2714" : "\u2022",
                    sel ? Theme.ACCENT : Theme.MUTED, v -> {
                        App.translateLang = lang[0];
                        Store.saveSettings();
                        dismissSheet();
                        translateCurrent();
                    }, null));
        }
        LinearLayout body = Theme.sheet(this);
        body.addView(Theme.header(this, L10n.tr("translate_page"), R.drawable.ic_globe, v -> dismissSheet()));
        body.addView(scroll(l));
        body.addView(Theme.rule(this));
        addRow(l, rowX(L10n.tr("translate_original"), L10n.tr("translate_original_sub"), "\u21ba", Theme.MUTED,
                v -> { dismissSheet(); showOriginal(); }, null));
        addRow(l, rowX(L10n.tr("translate_inline"), L10n.tr("translate_inline_sub"), "\u2248", Theme.SUCCESS,
                v -> { dismissSheet(); translateInline(); }, null));
        body.addView(footer(L10n.tr("translate_as_text"), () -> { dismissSheet(); translateSelection(); },
                null, null));
        cardDialog(body);
    }

    /** Replaces the current page with its translated version. */
    private void translateCurrent() {
        WebView w = activeWebView();
        if (w == null) { Toast.makeText(this, L10n.tr("no_page"), Toast.LENGTH_SHORT).show(); return; }
        String url = w.getUrl();
        if (url == null) url = addr.getText().toString();
        if (Translate.isTranslated(url)) {
            Toast.makeText(this, L10n.tr("translate_already"), Toast.LENGTH_SHORT).show();
            return;
        }
        String proxied = Translate.proxied(url, App.translateLang);
        if (proxied == null) {
            // file:/data:/about: cannot go through the proxy
            Toast.makeText(this, L10n.tr("translate_unsupported"), Toast.LENGTH_LONG).show();
            return;
        }
        App.translateOrigin = url;
        App.event("translate -> " + App.translateLang + " " + proxied);
        w.loadUrl(proxied);
        Toast.makeText(this, L10n.tr("translate_loading") + " (" + Translate.label(App.translateLang) + ")",
                Toast.LENGTH_SHORT).show();
    }

    /** Goes back to the untranslated page. */
    private void showOriginal() {
        WebView w = activeWebView();
        if (w == null) return;
        String url = w.getUrl();
        if (url != null && Translate.isTranslated(url) && App.translateOrigin != null && !App.translateOrigin.isEmpty()) {
            w.loadUrl(App.translateOrigin);
            return;
        }
        Toast.makeText(this, L10n.tr("translate_not_translated"), Toast.LENGTH_SHORT).show();
    }

    /** Translates the currently selected text (or the clipboard when nothing is selected). */
    private void translateSelection() {
        String sel = App.selectionText;
        if (sel == null || sel.trim().isEmpty()) {
            ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            if (cm != null && cm.getPrimaryClip() != null && cm.getPrimaryClip().getItemCount() > 0) {
                CharSequence cs = cm.getPrimaryClip().getItemAt(0).coerceToText(this);
                if (cs != null) sel = cs.toString();
            }
        }
        if (sel == null || sel.trim().isEmpty()) {
            Toast.makeText(this, L10n.tr("nothing_selected"), Toast.LENGTH_SHORT).show();
            return;
        }
        WebView w = activeWebView();
        if (w == null) return;
        w.loadUrl(Translate.forText(sel, App.translateLang));
    }

    /**
     * Opens AI Hub (the merged Compose UI). Resolved by class name on purpose:
     * the standalone TV Agent build does not contain that class, and a compile-time
     * reference would break both builds.
     */
    private void openAiHub() {
        try {
            Intent i = new Intent();
            i.setClassName(getPackageName(), "com.foss.aihub.MainActivity");
            startActivity(i);
        } catch (Exception e) {
            Toast.makeText(this, L10n.tr("ai_hub_missing"), Toast.LENGTH_LONG).show();
        }
    }

    /** Opens the system screen where this app can be picked as the default browser. */
    private void openDefaultBrowserSettings() {
        // Android 7+ has a dedicated default-apps page; before that the only route
        // is the per-app "Open by default" screen.
        try {
            if (android.os.Build.VERSION.SDK_INT >= 24) {
                startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS));
                Toast.makeText(this, L10n.tr("default_browser_hint"), Toast.LENGTH_LONG).show();
                return;
            }
        } catch (Exception ignored) { }
        try {
            Intent i = new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
            i.setData(Uri.parse("package:" + getPackageName()));
            startActivity(i);
        } catch (Exception e) {
            Toast.makeText(this, L10n.tr("default_browser_fail"), Toast.LENGTH_LONG).show();
        }
    }

    private void openA11y() {
        try { startActivity(new Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)); } catch (Exception ignored) { }
    }

    /** Toggles the reading mode on the active pane. */
    private void toggleReadMode() {
        final WebView w = activeWebView();
        if (w == null) { Toast.makeText(this, L10n.tr("no_page"), Toast.LENGTH_SHORT).show(); return; }
        w.evaluateJavascript("(function(){try{return !!document.getElementById('__tw_reader')}catch(e){return false}})()",
            cur -> {
                boolean on = cur != null && cur.contains("true");
                String js = "return TW.readMode(" + (!on) + ",19)";
                w.evaluateJavascript(js, res -> {
                    if (res != null && res.contains("\"error\"")) Toast.makeText(MainActivity.this, L10n.tr("read_mode_fail"), Toast.LENGTH_SHORT).show();
                    else Toast.makeText(MainActivity.this, on ? L10n.tr("read_mode_off") : L10n.tr("read_mode_on"), Toast.LENGTH_SHORT).show();
                });
            });
    }

    /** The WebView the user is currently looking at. */
    private WebView activeWebView() {
        if ("browser".equals(App.mode)) {
            Tab t = App.activeTab();
            return t != null ? t.wv : null;
        }
        Pane p = App.focused();
        return p != null ? p.wv : null;
    }

    /**
     * A JS dialog or an HTTP auth challenge is waiting. Show it as a card so the page
     * is never stuck: the user answers here, or the agent answers via /dialog / /httpauth.
     */
    private void showDialogSheet() {
        App.Dialog dlg = null;
        App.AuthChallenge ch = null;
        synchronized (App.pendingDialogs) { if (!App.pendingDialogs.isEmpty()) dlg = App.pendingDialogs.get(0); }
        if (dlg == null) {
            synchronized (App.pendingAuth) { if (!App.pendingAuth.isEmpty()) ch = App.pendingAuth.get(0); }
        }
        if (dlg == null && ch == null) return;
        if (sheetDlg != null && sheetDlg.isShowing()) return;   // one sheet at a time

        LinearLayout l = dialogList();
        if (dlg != null) {
            addRow(l, rowX(dlg.message == null ? "" : dlg.message, L10n.tr("js_dialog_sub"),
                    "!", Theme.WARN, null, null));
            LinearLayout body = Theme.sheet(this);
            body.addView(l);
            if (dlg.type.equals("prompt")) {
                final android.widget.EditText inp = new android.widget.EditText(this);
                inp.setText(dlg.defaultValue);
                inp.setHint(L10n.tr("js_dialog_input"));
                Theme.pad(inp, dp(12), dp(6), dp(12), dp(6));
                body.addView(inp);
                addRow(l, rowX(L10n.tr("ok"), L10n.tr("js_dialog_ok_sub"), "✔", Theme.SUCCESS, v -> {
                    String t = inp.getText().toString();
                    dismissSheet();
                    answerDialog(true, t);
                }, null));
                addRow(l, rowX(L10n.tr("cancel"), L10n.tr("js_dialog_cancel_sub"), "✖", Theme.DANGER, v -> {
                    dismissSheet();
                    answerDialog(false, null);
                }, null));
            } else {
                addRow(l, rowX(L10n.tr("ok"), L10n.tr("js_dialog_ok_sub"), "✔", Theme.SUCCESS, v -> {
                    dismissSheet();
                    answerDialog(true, null);
                }, null));
                if (dlg.type.equals("confirm"))
                    addRow(l, rowX(L10n.tr("cancel"), L10n.tr("js_dialog_cancel_sub"), "✖", Theme.DANGER, v -> {
                        dismissSheet();
                        answerDialog(false, null);
                    }, null));
            }
            cardDialog(body);
        } else {
            addRow(l, rowX(ch.host + " — " + ch.realm, L10n.tr("auth_sub"), "🔑", Theme.WARN, null, null));
            final android.widget.EditText u = new android.widget.EditText(this);
            u.setHint(L10n.tr("user"));
            final android.widget.EditText p = new android.widget.EditText(this);
            p.setHint(L10n.tr("password"));
            p.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
            LinearLayout body = Theme.sheet(this);
            body.addView(l);
            Theme.pad(u, dp(12), dp(6), dp(12), dp(2));
            Theme.pad(p, dp(12), dp(2), dp(12), dp(6));
            body.addView(u);
            body.addView(p);
            addRow(l, rowX(L10n.tr("ok"), L10n.tr("js_dialog_ok_sub"), "✔", Theme.SUCCESS, v -> {
                String uu = u.getText().toString(), pp = p.getText().toString();
                dismissSheet();
                answerAuth(uu, pp);
            }, null));
            addRow(l, rowX(L10n.tr("cancel"), L10n.tr("js_dialog_cancel_sub"), "✖", Theme.DANGER, v -> {
                dismissSheet();
                answerAuth(null, null);
            }, null));
            cardDialog(body);
        }
    }

    /** Answers the oldest pending JS dialog. */
    private void answerDialog(boolean accept, String text) {
        App.Dialog d = null;
        synchronized (App.pendingDialogs) { if (!App.pendingDialogs.isEmpty()) d = App.pendingDialogs.remove(0); }
        if (d == null) return;
        try {
            if (d.handler instanceof android.webkit.JsPromptResult) {
                if (accept) ((android.webkit.JsPromptResult) d.handler).confirm(text == null ? d.defaultValue : text);
                else ((android.webkit.JsPromptResult) d.handler).cancel();
            } else if (d.handler instanceof android.webkit.JsResult) {
                // JsResult.confirm() takes no argument; rejecting means cancel().
                if (accept) ((android.webkit.JsResult) d.handler).confirm();
                else ((android.webkit.JsResult) d.handler).cancel();
            }
        } catch (Exception ignored) { }
        App.event("dialog answered " + d.type + " accept=" + accept);
    }

    /** Answers the oldest pending HTTP auth challenge (null user = cancel). */
    private void answerAuth(String user, String pass) {
        App.AuthChallenge c = null;
        synchronized (App.pendingAuth) { if (!App.pendingAuth.isEmpty()) c = App.pendingAuth.remove(0); }
        if (c == null) return;
        try {
            if (user == null) ((android.webkit.HttpAuthHandler) c.handler).cancel();
            else {
                ((android.webkit.HttpAuthHandler) c.handler).proceed(user, pass == null ? "" : pass);
                App.httpAuthUser = user; App.httpAuthPass = pass == null ? "" : pass;
            }
        } catch (Exception ignored) { }
        App.event("auth answered " + c.host);
    }

    /** Read-only bridge status sheet (what the old text dialog showed, in the new design). */
    private void bridgeInfo() {
        LinearLayout l = dialogList();
        addRow(l, rowX("http://127.0.0.1:" + App.port + "/", L10n.tr("bi_help_sub"), "?", Theme.ACCENT, null, null));
        addRow(l, rowX(L10n.tr("a11y"), AgentA11y.ready() ? L10n.tr("state_on") : L10n.tr("state_off"),
                "✋", AgentA11y.ready() ? Theme.SUCCESS : Theme.WARN, v -> { dismissSheet(); openA11y(); }, null));
        addRow(l, rowX(L10n.tr("bridge_on"), App.bridgeEnabled ? L10n.tr("state_on") : L10n.tr("state_off"),
                "⚡", App.bridgeEnabled ? Theme.SUCCESS : Theme.DANGER, null, null));
        addRow(l, rowX(L10n.tr("agent_connect"), L10n.tr("pair_one_shot"), "✦", Theme.WARN,
                v -> { dismissSheet(); agentConnectDialog(); }, null));
        addRow(l, rowX(L10n.tr("mode"), App.mode, "▤", Theme.MUTED, null, null));
        LinearLayout body = Theme.sheet(this);
        body.addView(Theme.header(this, L10n.tr("bridge_info"), R.drawable.ic_info, v -> dismissSheet()));
        body.addView(scroll(l));
        cardDialog(body);
    }

    private LinearLayout dialogList() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(6), dp(6), dp(6), dp(6));
        return l;
    }

    /** Circular letter badge rendered into a bitmap so a favicon can replace it in place. */
    private android.graphics.drawable.Drawable letterDrawable(String letter, int color) {
        try {
            android.graphics.Bitmap bmp = android.graphics.Bitmap.createBitmap(60, 60, android.graphics.Bitmap.Config.ARGB_8888);
            android.graphics.Canvas cv = new android.graphics.Canvas(bmp);
            android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            p.setStyle(android.graphics.Paint.Style.FILL);
            p.setColor(color);
            cv.drawCircle(30, 30, 30, p);
            p.setColor(Color.WHITE);
            p.setTextSize(30f);
            p.setTypeface(android.graphics.Typeface.create("sans-serif-medium", Typeface.NORMAL));
            p.setTextAlign(android.graphics.Paint.Align.CENTER);
            android.graphics.Paint.FontMetrics fm = p.getFontMetrics();
            float base = 30 - (fm.ascent + fm.descent) / 2f;
            cv.drawText(letter, 30, base, p);
            return new android.graphics.drawable.BitmapDrawable(getResources(), bmp);
        } catch (Exception e) {
            return Theme.fill(color, 10, this);
        }
    }

    /** Circular letter badge — gives lists a visual anchor instead of a bare text block. */
    private TextView badge(String letter, int color) {
        TextView b = Theme.text(this, letter.isEmpty() ? "•" : letter.substring(0, 1).toUpperCase(),
                Color.WHITE, 12f);
        b.setTypeface(android.graphics.Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setGravity(Gravity.CENTER);
        int s = dp(30);
        b.setLayoutParams(new LinearLayout.LayoutParams(s, s));
        b.setBackground(Theme.fill(color, 10, this));
        return b;
    }

    /** One list row: badge + title + subtitle + optional trailing close, all inside a ripple card. */
    private LinearLayout row(String title, String sub, View.OnClickListener click) {
        return rowX(title, sub, null, 0, click, null);
    }

    private LinearLayout rowX(String title, String sub, String badgeText, int badgeColor,
                             View.OnClickListener click, View.OnClickListener close) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setClickable(true);
        r.setFocusable(true);
        Theme.pad(r, dp(10), dp(10), dp(6), dp(10));
        r.setBackground(Theme.pressable(Theme.card(Theme.SURFACE2, 0, 12, this)));
        if (click != null) r.setOnClickListener(click);

        // The badge is an ImageView so a favicon can replace the letter later.
        // Until the favicon arrives it shows the letter drawn into a bitmap.
        ImageView b = new ImageView(this);
        b.setTag("badge");
        b.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        String letter = badgeText == null || badgeText.isEmpty() ? "•" : badgeText.substring(0, 1).toUpperCase();
        int bc = badgeColor == 0 ? Theme.ACCENT : badgeColor;
        b.setImageDrawable(letterDrawable(letter, bc));
        b.setContentDescription(letter);
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(dp(30), dp(30));
        bp.rightMargin = dp(11);
        b.setLayoutParams(bp);
        r.addView(b);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView t1 = Theme.text(this, title == null ? "" : title, Theme.TEXT, 13f);
        t1.setSingleLine(true);
        t1.setEllipsize(android.text.TextUtils.TruncateAt.END);
        col.addView(t1);
        if (sub != null && !sub.isEmpty()) {
            TextView t2 = Theme.text(this, sub, Theme.MUTED, 10.5f);
            t2.setSingleLine(true);
            t2.setEllipsize(android.text.TextUtils.TruncateAt.END);
            col.addView(t2);
        }
        r.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (close != null) {
            ImageView x = new ImageView(this);
            x.setImageResource(R.drawable.ic_close);
            x.setColorFilter(Theme.DANGER);
            x.setClickable(true);
            x.setFocusable(true);
            x.setContentDescription(L10n.tr("close"));
            Theme.pad(x, dp(9), dp(9), dp(9), dp(9));
            x.setBackground(Theme.pressable(Theme.fill(0, 0, this)));
            x.setOnClickListener(close);
            r.addView(x);
        }
        return r;
    }

    private void addRow(LinearLayout parent, View row) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, 0, dp(6));
        parent.addView(row, lp);
    }

    private ScrollView scroll(View v) {
        ScrollView s = new ScrollView(this);
        s.addView(v);
        return s;
    }

    /** Shows a body inside a rounded, borderless card sized to 93% of the screen width. */
    private AlertDialog cardDialog(View body) {
        dismissSheet();
        AlertDialog d = new AlertDialog.Builder(this).setView(body).create();
        d.show();
        try {
            if (d.getWindow() != null) {
                d.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
                d.getWindow().setLayout((int) (getResources().getDisplayMetrics().widthPixels * 0.93),
                        ViewGroup.LayoutParams.WRAP_CONTENT);
            }
        } catch (Exception ignored) { }
        sheetDlg = d;
        return d;
    }

    /** Footer button strip for card dialogs. */
    private LinearLayout footer(String label1, Runnable act1, String label2, Runnable act2) {
        LinearLayout f = new LinearLayout(this);
        f.setOrientation(LinearLayout.HORIZONTAL);
        Theme.pad(f, dp(6), dp(6), dp(6), dp(2));
        if (label1 != null) {
            TextView a = Theme.actionBtn(this, label1, Theme.ACCENT, Color.WHITE, v -> { if (act1 != null) act1.run(); });
            f.addView(a, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        if (label2 != null) {
            TextView b = Theme.actionBtn(this, label2, Theme.SURFACE2, Theme.MUTED, v -> { if (act2 != null) act2.run(); });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.leftMargin = dp(8);
            f.addView(b, lp);
        }
        return f;
    }

    private LinearLayout cardBody(String title, int iconRes, View.OnClickListener close, View content) {
        LinearLayout body = Theme.sheet(this);
        body.addView(Theme.header(this, title, iconRes, close));
        body.addView(scroll(content));
        return body;
    }

    private void tabSwitcher() {
        LinearLayout l = dialogList();
        ArrayList<Tab> copy;
        synchronized (App.tabs) { copy = new ArrayList<>(App.tabs); }
        if (copy.isEmpty()) addRow(l, row(L10n.tr("no_tabs"), "", null));
        for (final Tab t : copy) {
            boolean active = t.id == App.activeTab;
            String title = t.title == null || t.title.isEmpty() ? L10n.tr("speed_title") : t.title;
            String sub = (t.incognito ? L10n.tr("incognito") + " · " : "") + (t.url == null ? "" : t.url);
            LinearLayout r = rowX(title, sub, active ? "▶" : "•", active ? Theme.ACCENT : Theme.MUTED,
                    v -> { activateTab(t.id); dismissSheet(); },
                    v -> { closeTab(t.id); tabSwitcher(); });
            // Swap the letter badge for the real favicon once it is fetched.
            loadFaviconInto(r, t);
            addRow(l, r);
        }
        LinearLayout body = Theme.sheet(this);
        body.addView(Theme.header(this, L10n.tr("tabs"), R.drawable.ic_tabs, v -> dismissSheet()));
        body.addView(scroll(l));
        body.addView(Theme.rule(this));
        body.addView(footer(L10n.tr("new_tab"), () -> newTab("", false),
                L10n.tr("new_incognito"), () -> newTab("", true)),
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        cardDialog(body);
    }

    private void bookmarkCurrent() {
        WebView w = currentWeb();
        if (w == null) return;
        String url = w.getUrl();
        if (url == null || !url.startsWith("http")) return;
        String title = w.getTitle();
        synchronized (App.bookmarks) {
            for (String[] b : App.bookmarks) if (b[0].equals(url)) {
                App.bookmarks.remove(b);
                Store.saveBookmarks();
                Toast.makeText(this, L10n.tr("bookmark_removed"), Toast.LENGTH_SHORT).show();
                return;
            }
            App.bookmarks.add(new String[]{ url, title == null ? url : title });
        }
        Store.saveBookmarks();
        Toast.makeText(this, L10n.tr("bookmark_added"), Toast.LENGTH_SHORT).show();
    }

    private void bookmarksDialog() {
        LinearLayout l = dialogList();
        ArrayList<String[]> copy;
        synchronized (App.bookmarks) { copy = new ArrayList<>(App.bookmarks); }
        if (copy.isEmpty()) addRow(l, row(L10n.tr("no_bookmarks"), L10n.tr("bookmark_page"), null));
        for (final String[] b : copy) {
            addRow(l, rowX(b[1], b[0], "★", Theme.WARN,
                    v -> { loadInActive(b[0]); dismissSheet(); },
                    v -> {
                        synchronized (App.bookmarks) {
                            for (String[] bb : App.bookmarks) if (bb[0].equals(b[0])) { App.bookmarks.remove(bb); break; }
                        }
                        Store.saveBookmarks();
                        bookmarksDialog();
                    }));
        }
        LinearLayout body = Theme.sheet(this);
        body.addView(Theme.header(this, L10n.tr("bookmarks"), R.drawable.ic_star, v -> dismissSheet()));
        body.addView(scroll(l));
        body.addView(Theme.rule(this));
        body.addView(footer(L10n.tr("bookmark_page"), this::bookmarkCurrent, L10n.tr("close"), null),
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        cardDialog(body);
    }

    private void historyDialog() {
        LinearLayout l = dialogList();
        ArrayList<String[]> copy;
        synchronized (App.history) { copy = new ArrayList<>(App.history); }
        Collections.reverse(copy);
        if (copy.isEmpty()) addRow(l, row(L10n.tr("no_history"), "", null));
        int n = 0;
        for (final String[] h : copy) {
            if (n++ >= 100) break;
            addRow(l, rowX(h[1], h[0], "⏱", Theme.MUTED, v -> { loadInActive(h[0]); dismissSheet(); }, null));
        }
        LinearLayout body = Theme.sheet(this);
        body.addView(Theme.header(this, L10n.tr("history"), R.drawable.ic_history, v -> dismissSheet()));
        body.addView(scroll(l));
        body.addView(Theme.rule(this));
        body.addView(footer(L10n.tr("clear_history"), () -> {
                    synchronized (App.history) { App.history.clear(); }
                    Store.saveHistory();
                    Toast.makeText(this, L10n.tr("done"), Toast.LENGTH_SHORT).show();
                }, L10n.tr("close"), null),
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        cardDialog(body);
    }

    /** A labeled, pill-styled input — used by the settings/find/home dialogs. */
    private EditText field(String value, String hint, boolean password) {
        EditText e = new EditText(this);
        e.setSingleLine(true);
        e.setText(value == null ? "" : value);
        e.setHint(hint);
        e.setTextColor(Theme.TEXT);
        e.setHintTextColor(Theme.MUTED);
        e.setTextSize(13f);
        e.setBackground(Theme.card(Theme.SURFACE2, Theme.BORDER, 12, this));
        Theme.pad(e, dp(12), dp(9), dp(12), dp(9));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(6), 0, dp(6), dp(8));
        e.setLayoutParams(lp);
        return e;
    }

    private void downloadsDialog() {
        LinearLayout l = dialogList();
        try {
            android.app.DownloadManager dm = (android.app.DownloadManager) getSystemService(DOWNLOAD_SERVICE);
            Cursor c = dm.query(new android.app.DownloadManager.Query());
            int n = 0;
            if (c != null) {
                while (c.moveToNext() && n++ < 50) {
                    final long id = c.getLong(c.getColumnIndexOrThrow(android.app.DownloadManager.COLUMN_ID));
                    String title = c.getString(c.getColumnIndexOrThrow(android.app.DownloadManager.COLUMN_TITLE));
                    int st = c.getInt(c.getColumnIndexOrThrow(android.app.DownloadManager.COLUMN_STATUS));
                    final int color = st == android.app.DownloadManager.STATUS_SUCCESSFUL ? Theme.SUCCESS
                            : st == android.app.DownloadManager.STATUS_FAILED ? Theme.DANGER : Theme.ACCENT;
                    String stx = st == android.app.DownloadManager.STATUS_SUCCESSFUL ? L10n.tr("dl_done")
                        : st == android.app.DownloadManager.STATUS_FAILED ? L10n.tr("dl_failed") : L10n.tr("dl_running");
                    addRow(l, rowX(title == null ? "?" : title, stx, "↓", color, v -> {
                        try {
                            Uri uri = dm.getUriForDownloadedFile(id);
                            String mime = dm.getMimeTypeForDownloadedFile(id);
                            Intent i = new Intent(Intent.ACTION_VIEW);
                            i.setDataAndType(uri, mime);
                            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                            startActivity(i);
                            dismissSheet();
                        } catch (Exception e) {
                            Toast.makeText(this, L10n.tr("dl_failed"), Toast.LENGTH_SHORT).show();
                        }
                    }, null));
                }
                c.close();
            }
            if (n == 0) addRow(l, row(L10n.tr("no_downloads"), "", null));
        } catch (Exception e) { addRow(l, row(L10n.tr("no_downloads"), String.valueOf(e), null)); }
        LinearLayout body = Theme.sheet(this);
        body.addView(Theme.header(this, L10n.tr("downloads"), R.drawable.ic_download, v -> dismissSheet()));
        body.addView(scroll(l));
        body.addView(Theme.rule(this));
        body.addView(footer(L10n.tr("close"), null, null, null),
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        cardDialog(body);
    }

    private void findDialog() {
        final WebView w = currentWeb();
        if (w == null) return;
        LinearLayout l = dialogList();
        final TextView count = Theme.text(this, "", Theme.MUTED, 11f);
        Theme.pad(count, dp(12), dp(2), dp(12), dp(6));
        EditText e = field("", L10n.tr("find_hint"), false);
        l.addView(e);
        l.addView(count);
        LinearLayout btns = new LinearLayout(this);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        Theme.pad(btns, dp(6), dp(2), dp(6), dp(2));
        TextView prev = Theme.actionBtn(this, L10n.tr("prev"), Theme.SURFACE2, Theme.TEXT, v -> w.findNext(false));
        TextView next = Theme.actionBtn(this, L10n.tr("next"), Theme.ACCENT, Color.WHITE, v -> w.findNext(true));
        btns.addView(prev, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        nl.leftMargin = dp(8);
        btns.addView(next, nl);
        l.addView(btns);
        w.setFindListener((active, total, done) ->
                count.setText(total + " " + L10n.tr("matches") + (total > 0 ? "  ·  " + (active + 1) + "/" + total : "")));
        e.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable s) { w.findAllAsync(s.toString()); }
        });
        LinearLayout body = Theme.sheet(this);
        body.addView(Theme.header(this, L10n.tr("find_page"), R.drawable.ic_search, v -> dismissSheet()));
        body.addView(l);
        body.addView(Theme.rule(this));
        body.addView(footer(L10n.tr("next"), () -> w.findNext(true), L10n.tr("close"),
                () -> { w.clearMatches(); w.setFindListener(null); }),
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        cardDialog(body);
    }

    private void textSizeDialog() {
        LinearLayout l = dialogList();
        final TextView lab = Theme.text(this, App.textZoom + L10n.tr("text_zoom_note"), Theme.TEXT, 14f);
        lab.setGravity(Gravity.CENTER);
        Theme.pad(lab, dp(12), dp(4), dp(12), dp(10));
        l.addView(lab);
        SeekBar sb = new SeekBar(this);
        sb.setMax(150);
        sb.setProgress(App.textZoom - 50);
        if (android.os.Build.VERSION.SDK_INT >= 21) {
            sb.setProgressTintList(android.content.res.ColorStateList.valueOf(Theme.ACCENT));
            sb.setThumbTintList(android.content.res.ColorStateList.valueOf(Theme.ACCENT));
        }
        Theme.pad(sb, dp(10), 0, dp(10), 0);
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean u) {
                App.textZoom = p + 50;
                lab.setText(App.textZoom + L10n.tr("text_zoom_note"));
                applyTextZoom();
            }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) { Store.saveSettings(); }
        });
        l.addView(sb);
        LinearLayout presets = new LinearLayout(this);
        presets.setOrientation(LinearLayout.HORIZONTAL);
        Theme.pad(presets, dp(6), dp(8), dp(6), dp(2));
        for (final int pct : new int[]{ 80, 100, 125, 150 }) {
            TextView b = Theme.actionBtn(this, pct + "%",
                    App.textZoom == pct ? Theme.ACCENT : Theme.SURFACE2,
                    App.textZoom == pct ? Color.WHITE : Theme.MUTED, v -> {
                        App.textZoom = pct;
                        lab.setText(pct + L10n.tr("text_zoom_note"));
                        sb.setProgress(pct - 50);
                        applyTextZoom();
                        Store.saveSettings();
                    });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.leftMargin = dp(4); lp.rightMargin = dp(4);
            presets.addView(b, lp);
        }
        l.addView(presets);
        LinearLayout body = Theme.sheet(this);
        body.addView(Theme.header(this, L10n.tr("text_size"), R.drawable.ic_textsize, v -> dismissSheet()));
        body.addView(l);
        cardDialog(body);
    }

    public void applyTextZoom() {
        if (App.top.wv != null) App.top.wv.getSettings().setTextZoom(App.textZoom);
        if (App.bottom != null && App.bottom.wv != null) App.bottom.wv.getSettings().setTextZoom(App.textZoom);
        synchronized (App.tabs) { for (Tab t : App.tabs) if (t.wv != null) t.wv.getSettings().setTextZoom(App.textZoom); }
    }

    /** A switch-style setting row (label + description + real CheckBox state on the right). */
    private interface BoolSet { void set(boolean v); }

    private LinearLayout switchRow(String title, String sub, boolean on, BoolSet onChange) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setClickable(true);
        r.setFocusable(true);
        Theme.pad(r, dp(12), dp(10), dp(12), dp(10));
        r.setBackground(Theme.pressable(Theme.card(Theme.SURFACE2, 0, 12, this)));
        final CheckBox cb = new CheckBox(this);
        cb.setChecked(on);
        cb.setText("");
        if (android.os.Build.VERSION.SDK_INT >= 21) cb.setButtonTintList(
                android.content.res.ColorStateList.valueOf(Theme.ACCENT));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.rightMargin = dp(11);
        cb.setLayoutParams(clp);
        r.addView(cb);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView t1 = Theme.text(this, title, Theme.TEXT, 13f);
        t1.setSingleLine(true);
        col.addView(t1);
        if (sub != null && !sub.isEmpty()) {
            TextView t2 = Theme.text(this, sub, Theme.MUTED, 10.5f);
            col.addView(t2);
        }
        r.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        View.OnClickListener toggle = v -> {
            cb.setChecked(!cb.isChecked());
            onChange.set(cb.isChecked());
        };
        r.setOnClickListener(toggle);
        cb.setOnClickListener(v -> onChange.set(cb.isChecked()));
        return r;
    }

    private void addSetting(LinearLayout parent, View v) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(4), 0, dp(4), dp(6));
        parent.addView(v, lp);
    }

    private void settingsDialog() {
        LinearLayout l = dialogList();

        l.addView(Theme.section(this, L10n.tr("appearance")));
        LinearLayout langs = new LinearLayout(this);
        langs.setOrientation(LinearLayout.HORIZONTAL);
        Theme.pad(langs, dp(10), dp(2), dp(10), dp(8));
        for (final String code : new String[]{ "fa", "en" }) {
            boolean on = code.equals(L10n.lang);
            TextView b = Theme.actionBtn(this, "fa".equals(code) ? "فا" : "EN",
                    on ? Theme.ACCENT : Theme.SURFACE2, on ? Color.WHITE : Theme.MUTED, v -> {
                        L10n.lang = code;
                        Store.saveSettings();
                        updateBar();
                        Toast.makeText(this, L10n.tr("restart_lang"), Toast.LENGTH_SHORT).show();
                    });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.rightMargin = dp(8);
            langs.addView(b, lp);
        }
        l.addView(langs);

        l.addView(Theme.section(this, L10n.tr("search_engine")));
        Spinner sp = new Spinner(this);
        String[] engines = { "Google", "Bing", "DuckDuckGo" };
        sp.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, engines));
        sp.setSelection("bing".equals(App.engine) ? 1 : "duckduckgo".equals(App.engine) ? 2 : 0);
        Theme.pad(sp, dp(10), 0, dp(10), dp(8));
        l.addView(sp);

        l.addView(Theme.section(this, L10n.tr("homepage") + " — " + L10n.tr("homepage_hint")));
        EditText home = field(App.homepage, "https://", false);
        l.addView(home);

        l.addView(Theme.section(this, L10n.tr("content_blocking")));
        final boolean[] bt = { App.blockTrackers };
        final boolean[] bi = { App.blockImages };
        addSetting(l, switchRow(L10n.tr("block_trackers"), L10n.tr("block_trackers_sub"), bt[0], on -> bt[0] = on));
        addSetting(l, switchRow(L10n.tr("block_images"), L10n.tr("block_images_sub"), bi[0], on -> bi[0] = on));

        l.addView(Theme.section(this, L10n.tr("agent_bridge")));
        final boolean[] wd = { App.webDebug };
        addSetting(l, switchRow(L10n.tr("web_debug"), L10n.tr("web_debug_sub"), wd[0], on -> wd[0] = on));
        addRow(l, rowX(L10n.tr("agent_connect"), ":" + App.port + " · " + L10n.tr("pair_one_shot"),
                "⚡", Theme.WARN, v -> { dismissSheet(); agentConnectDialog(); }, null));

        l.addView(Theme.section(this, L10n.tr("privacy")));
        addRow(l, rowX(L10n.tr("clear_history"), "", "⏱", Theme.MUTED, v -> {
            synchronized (App.history) { App.history.clear(); }
            Store.saveHistory();
            Toast.makeText(this, L10n.tr("done"), Toast.LENGTH_SHORT).show();
        }, null));
        addRow(l, rowX(L10n.tr("clear_cookies"), "", "◉", Theme.MUTED, v -> {
            CookieManager.getInstance().removeAllCookies(null);
            CookieManager.getInstance().flush();
            Toast.makeText(this, L10n.tr("done"), Toast.LENGTH_SHORT).show();
        }, null));
        addRow(l, rowX(L10n.tr("clear_cache"), "", "⌫", Theme.MUTED, v -> {
            WebView w = currentWeb();
            if (w != null) w.clearCache(true);
            Toast.makeText(this, L10n.tr("done"), Toast.LENGTH_SHORT).show();
        }, null));

        LinearLayout body = Theme.sheet(this);
        body.addView(Theme.header(this, L10n.tr("settings"), R.drawable.ic_sliders, v -> dismissSheet()));
        body.addView(scroll(l));
        body.addView(Theme.rule(this));
        body.addView(footer(L10n.tr("ok"), () -> {
            App.engine = sp.getSelectedItemPosition() == 1 ? "bing" : sp.getSelectedItemPosition() == 2 ? "duckduckgo" : "google";
            App.homepage = home.getText().toString().trim();
            App.blockTrackers = bt[0];
            App.blockImages = bi[0];
            if (wd[0] != App.webDebug) {
                App.webDebug = wd[0];
                App.prefs.edit().putBoolean("webDebug", App.webDebug).apply();
                Toast.makeText(this, L10n.tr("web_debug_applied"), Toast.LENGTH_LONG).show();
            }
            Store.saveSettings();
            reloadPanes();
        }, L10n.tr("cancel"), null),
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        cardDialog(body);
    }

    private TextView label(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextColor(Color.parseColor("#787b86"));
        t.setTextSize(12);
        t.setPadding(0, dp(12), 0, dp(4));
        return t;
    }

    private void promptUrl(Pane p) {
        EditText e = field(p.wv != null ? p.wv.getUrl() : p.lastUrl, L10n.tr("bottom_url"), false);
        LinearLayout l = dialogList();
        l.addView(e);
        LinearLayout body = Theme.sheet(this);
        body.addView(Theme.header(this, L10n.tr("open_url") + " · " + p.name, R.drawable.ic_link, v -> dismissSheet()));
        body.addView(l);
        body.addView(Theme.rule(this));
        body.addView(footer(L10n.tr("go"), () -> {
            String u = e.getText().toString().trim();
            if (u.isEmpty()) return;
            if (!u.startsWith("http")) u = "https://" + u;
            if (p.wv != null) { p.sleeping = false; p.wv.loadUrl(u); }
            dismissSheet();
        }, L10n.tr("cancel"), null),
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        cardDialog(body);
    }

    public void swapPanes() {
        String tu = App.top.lastUrl, bu = App.bottom.lastUrl;
        boolean td = App.top.desktop, bd = App.bottom.desktop;
        App.top.desktop = bd; App.bottom.desktop = td;
        App.top.lastUrl = bu; App.bottom.lastUrl = tu;
        applyDesktop(App.top);
        applyDesktop(App.bottom);
        if (bu != null && !bu.isEmpty()) App.top.wv.loadUrl(bu);
        if (tu != null && !tu.isEmpty()) App.bottom.wv.loadUrl(tu);
        App.event("panes swapped");
    }

    public void sleepBottom(boolean sleep) {
        Pane b = App.bottom;
        if (sleep && !b.sleeping) {
            b.sleeping = true;
            if (b.wv != null) b.wv.loadUrl("about:blank");
            App.event("bottom sleeping");
        } else if (!sleep && b.sleeping) {
            b.sleeping = false;
            String u = App.prefs.getString("bottomUrl", b.lastUrl);
            if (u != null && !u.isEmpty() && b.wv != null) b.wv.loadUrl(u);
            App.event("bottom awake");
        }
    }

    private void sharePage() {
        WebView w = currentWeb();
        if (w == null || w.getUrl() == null) return;
        Intent i = new Intent(Intent.ACTION_SEND);
        i.setType("text/plain");
        i.putExtra(Intent.EXTRA_TEXT, w.getUrl());
        startActivity(Intent.createChooser(i, L10n.tr("share")));
    }

    private void copyUrl() {
        WebView w = currentWeb();
        if (w == null || w.getUrl() == null) return;
        ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        cm.setPrimaryClip(ClipData.newPlainText("url", w.getUrl()));
        Toast.makeText(this, L10n.tr("copied"), Toast.LENGTH_SHORT).show();
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == FILE_REQ && filePathCallback != null) {
            Uri[] res = null;
            if (resultCode == RESULT_OK && data != null && data.getData() != null) res = new Uri[]{ data.getData() };
            filePathCallback.onReceiveValue(res);
            filePathCallback = null;
        }
    }

    @Override public void onBackPressed() {
        if (customView != null) { hideFullscreen(); return; }
        WebView w = currentWeb();
        if (w != null && w.canGoBack()) w.goBack();
        else moveTaskToBack(true);
    }

    @Override protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        Bundle t = new Bundle(), b = new Bundle();
        if (App.top.wv != null) App.top.wv.saveState(t);
        if (App.bottom != null && App.bottom.wv != null) App.bottom.wv.saveState(b);
        outState.putBundle("top", t);
        outState.putBundle("bottom", b);
    }

    @Override protected void onResume() { super.onResume(); App.activity = this; updateBar(); }

    @Override protected void onPause() {
        super.onPause();
        CookieManager.getInstance().flush();
        Store.saveHistory();
        Store.saveTabs();
    }

    @Override protected void onDestroy() { App.activity = null; super.onDestroy(); }
}