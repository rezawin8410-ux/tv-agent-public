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
    private LinearLayout bar, islandBar;
    private EditText addr;
    private ImageView tabsBtn, lockIcon, aiBtn;
    private LinearLayout chipsBox, modeSegBox;
    private TextView shieldBadge;
    private ProgressBar progress;
    private FrameLayout content, tabBox, fullscreenBox, aiHubBox, telegramBox, instaBox;
    private LinearLayout splitRoot;
    private FrameLayout topBox, bottomBox;
    private TextView divider;
    private ValueCallback<Uri[]> filePathCallback;
    private boolean fileAllowMultiple = false;
    private static final int FILE_REQ = 1001;
    private float dragStartY; private int dragStartH; private long lastDivTap;
    private String baseUa;
    /** Cached default UA — the bridge needs it to build a desktop/mobile UA without an Activity. */
    private static volatile String defaultUa = "";
    private View customView;
    private WebChromeClient.CustomViewCallback customCb;
    /** The selection action strip (copy / search / share) shown when text is selected. */
    private LinearLayout selBar, pillBox;
    private TextView floatingOrb;
    private String aiSearchQuery = "";
    private String aiFilterMode = "all";
    private boolean aiFiltersOpen = false;
    private float swipeDownX = 0, swipeDownY = 0;
    private long swipeDownTime = 0;
    private static volatile String cachedBaseBundle = "";
    private String lastModeRendered = "";
    private volatile long lastShieldPostMs = 0L;
    private volatile long pageStartMs = 0L;
    private android.speech.tts.TextToSpeech ttsEngine;
    public volatile boolean ttsActive = false;
    public volatile boolean autoScrollActive = false;
    public volatile boolean elementPickerActive = false;
    public volatile boolean challengeDetected = false;
    private LinearLayout activeModesBanner;
    private android.widget.HorizontalScrollView activeModesScroll;
    private String draggingMenuKey = "";
    private String draggingBarKey = "";
    private String draggingBarSource = "";

    private static final java.util.HashSet<String> TRACKER_HOSTS = new java.util.HashSet<>(
        java.util.Arrays.asList(
            "doubleclick.net", "googlesyndication.com", "google-analytics.com", "googletagmanager.com",
            "googleadservices.com", "pagead2.googlesyndication.com", "facebook.net", "connect.facebook.net",
            "hotjar.com", "scorecardresearch.com", "adsystem.com", "adservice.google.com", "criteo.com",
            "criteo.net", "taboola.com", "outbrain.com", "amazon-adsystem.com", "moatads.com",
            "quantserve.com", "adsafeprotected.com", "pubmatic.com", "rubiconproject.com", "openx.net",
            "appnexus.com", "adnxs.com", "casalemedia.com", "clarity.ms", "mixpanel.com",
            "segment.io", "segment.com", "amplitude.com", "sentry.io", "newrelic.com",
            "chartbeat.com", "omtrdc.net", "2mdn.net", "yandex.ru", "mc.yandex.ru"
        )
    );

    private static boolean isTrackerHost(String host) {
        if (host == null || host.isEmpty()) return false;
        String h = host.toLowerCase(java.util.Locale.US);
        if (TRACKER_HOSTS.contains(h)) return true;
        int dot = h.indexOf('.');
        while (dot > 0) {
            String sub = h.substring(dot + 1);
            if (TRACKER_HOSTS.contains(sub)) return true;
            if (sub.startsWith("ads.") || sub.startsWith("adservice.") || sub.startsWith("analytics.")) return true;
            dot = h.indexOf('.', dot + 1);
        }
        return false;
    }

    private void postShieldBadgeThrottled() {
        long now = System.currentTimeMillis();
        if (now - lastShieldPostMs < 400L) return;
        lastShieldPostMs = now;
        if (App.main != null) {
            App.main.post(() -> {
                if (shieldBadge != null) shieldBadge.setText("🛡 " + App.blockedTotal);
            });
        }
    }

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
        } else if (android.content.Intent.ACTION_SEND.equals(action)) {
            String txt = intent.getStringExtra(android.content.Intent.EXTRA_TEXT);
            if (txt != null && !txt.trim().isEmpty()) {
                String tr = txt.trim();
                if (tr.startsWith("http://") || tr.startsWith("https://")) url = tr;
                else { sharedTextActionDialog(tr); return; }
            }
        } else if ("android.intent.action.PROCESS_TEXT".equals(action)) {
            CharSequence cs = intent.getCharSequenceExtra("android.intent.extra.PROCESS_TEXT");
            if (cs != null && cs.toString().trim().length() > 0) {
                sharedTextActionDialog(cs.toString().trim());
                return;
            }
        }
        if (url == null) return;
        App.event("launch intent -> " + url);
        if (!"browser".equals(App.mode)) setMode("browser");
        newTab(url, false);
    }

    private void sharedTextActionDialog(final String shared) {
        LinearLayout l = dialogList();
        TextView preview = Theme.text(this, shared.length() > 260 ? shared.substring(0, 260) + "…" : shared, Theme.MUTED, 12f);
        Theme.pad(preview, dp(10), dp(4), dp(10), dp(10));
        addSafely(l, preview);
        addRow(l, rowX(L10n.tr("translate_sel"), Translate.label(App.translateLang), "🌐", Theme.ACCENT, v -> {
            dismissSheet();
            setMode("browser");
            newTab(Translate.forText(shared, App.translateLang), false);
        }, null));
        addRow(l, rowX(L10n.tr("share_to_ai"), L10n.tr("ai_hub"), "⚡", Theme.ACCENT, v -> {
            ProTools.setClipboardText(this, shared);
            dismissSheet();
            openAiHub();
            Toast.makeText(this, L10n.tr("copied"), Toast.LENGTH_SHORT).show();
        }, null));
        addRow(l, rowX(L10n.tr("save_note"), L10n.tr("notes_scratch"), "✎", Theme.SUCCESS, v -> {
            ProTools.upsertNote("", "Shared Note", shared, "share");
            Toast.makeText(this, L10n.tr("done"), Toast.LENGTH_SHORT).show();
            dismissSheet();
        }, null));
        addRow(l, rowX(L10n.tr("sel_search"), shared, "🔍", Theme.MUTED, v -> {
            dismissSheet();
            setMode("browser");
            newTab(searchUrl(shared), false);
        }, null));
        LinearLayout body = Theme.sheet(this);
        addSafely(body, Theme.header(this, L10n.tr("app_name"), R.drawable.ic_share, v -> dismissSheet()));
        addSafely(body, scroll(l));
        cardDialog(body);
    }



    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Theme.applyTheme(this);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (Build.VERSION.SDK_INT >= 21) {
            getWindow().setStatusBarColor(Theme.BG);
            getWindow().setNavigationBarColor(Theme.BG);
        }
        App.activity = this;
        baseUa = WebSettings.getDefaultUserAgent(this);
        defaultUa = baseUa;
        App.top = new Pane("top", App.prefs.getString("topUrl", "https://www.tradingview.com/chart/"), App.prefs.getBoolean("desktopTop", false));
        App.bottom = new Pane("bottom", App.prefs.getString("bottomUrl", ""), App.prefs.getBoolean("desktopBottom", false));

        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Theme.BG);

        // Top iPhone 17 Dynamic Island-inspired glass status capsule + mode switcher
        islandBar = new LinearLayout(this);
        islandBar.setOrientation(LinearLayout.HORIZONTAL);
        islandBar.setGravity(Gravity.CENTER_VERTICAL);
        islandBar.setBackground(Theme.glassCapsule(this, 22));
        if (Build.VERSION.SDK_INT >= 21) islandBar.setElevation(Theme.dp(this, 6));
        Theme.pad(islandBar, Theme.dp(this, 8), Theme.dp(this, 4), Theme.dp(this, 8), Theme.dp(this, 4));

        android.widget.HorizontalScrollView modeScroll = new android.widget.HorizontalScrollView(this);
        modeScroll.setHorizontalScrollBarEnabled(false);
        modeSegBox = new LinearLayout(this);
        modeSegBox.setOrientation(LinearLayout.HORIZONTAL);
        modeSegBox.setGravity(Gravity.CENTER_VERTICAL);
        addSafely(modeScroll, modeSegBox);
        addSafely(islandBar, modeScroll, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        shieldBadge = Theme.chip(this, "0", Theme.SUCCESS, Theme.SURFACE2);
        shieldBadge.setClickable(true);
        shieldBadge.setOnClickListener(v -> siteInfoDialog());
        Theme.springTouch(shieldBadge);
        addSafely(islandBar, shieldBadge);

        chipsBox = new LinearLayout(this);
        chipsBox.setOrientation(LinearLayout.HORIZONTAL);
        chipsBox.setGravity(Gravity.CENTER_VERTICAL);
        addSafely(islandBar, chipsBox);

        LinearLayout.LayoutParams islandLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Theme.dp(this, 40));
        islandLp.setMargins(Theme.dp(this, 10), Theme.dp(this, 6), Theme.dp(this, 10), Theme.dp(this, 4));
        addSafely(root, islandBar, islandLp);

        activeModesScroll = new android.widget.HorizontalScrollView(this);
        activeModesScroll.setHorizontalScrollBarEnabled(false);
        activeModesScroll.setVisibility(View.GONE);
        activeModesBanner = new LinearLayout(this);
        activeModesBanner.setOrientation(LinearLayout.HORIZONTAL);
        activeModesBanner.setGravity(Gravity.CENTER_VERTICAL);
        Theme.pad(activeModesBanner, Theme.dp(this, 10), Theme.dp(this, 2), Theme.dp(this, 10), Theme.dp(this, 4));
        addSafely(activeModesScroll, activeModesBanner);
        addSafely(root, activeModesScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        progress.setVisibility(View.GONE);
        if (android.os.Build.VERSION.SDK_INT >= 21)
            progress.setProgressTintList(android.content.res.ColorStateList.valueOf(Theme.ACCENT));
        addSafely(root, progress, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Theme.dp(this, 2)));

        content = new FrameLayout(this);
        splitRoot = new LinearLayout(this);
        splitRoot.setOrientation(LinearLayout.VERTICAL);
        topBox = new FrameLayout(this);
        bottomBox = new FrameLayout(this);
        divider = new TextView(this);
        divider.setText("");
        divider.setGravity(Gravity.CENTER);
        divider.setBackground(Theme.fill(Theme.SURFACE, 0, this));
        if (android.os.Build.VERSION.SDK_INT >= 23) {
            divider.setForeground(Theme.inset(Theme.fill(Theme.BORDER, 3, this),
                    Theme.dp(this, 150), Theme.dp(this, 7), Theme.dp(this, 150), Theme.dp(this, 7)));
        } else {
            divider.setTextColor(Theme.MUTED);
            divider.setTextSize(9);
            divider.setText("⋯⋯⋯");
        }
        setupDivider();
        addSafely(splitRoot, topBox, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(300)));
        addSafely(splitRoot, divider, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(16)));
        addSafely(splitRoot, bottomBox, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        tabBox = new FrameLayout(this);
        aiHubBox = new FrameLayout(this);
        telegramBox = new FrameLayout(this);
        instaBox = new FrameLayout(this);
        addSafely(content, splitRoot, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        addSafely(content, tabBox, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        addSafely(content, aiHubBox, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        addSafely(content, telegramBox, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        addSafely(content, instaBox, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        addSafely(root, content, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // Minimal Zenith / Soul Customizable Dock & Omnibox
        bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackground(Theme.glassCapsule(this, 22));
        if (Build.VERSION.SDK_INT >= 21) bar.setElevation(Theme.dp(this, 8));
        Theme.pad(bar, Theme.dp(this, 6), Theme.dp(this, 4), Theme.dp(this, 6), Theme.dp(this, 4));

        pillBox = new LinearLayout(this);
        pillBox.setOrientation(LinearLayout.HORIZONTAL);
        pillBox.setGravity(Gravity.CENTER_VERTICAL);
        pillBox.setBackground(Theme.card(Theme.SURFACE2, Theme.BORDER_SUBTLE, 18, this));
        Theme.pad(pillBox, Theme.dp(this, 10), 0, Theme.dp(this, 6), 0);

        lockIcon = new ImageView(this);
        lockIcon.setImageResource(R.drawable.ic_lock);
        lockIcon.setColorFilter(Theme.SUCCESS);
        lockIcon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        lockIcon.setClickable(true);
        lockIcon.setOnClickListener(v -> siteInfoDialog());
        LinearLayout.LayoutParams lip = new LinearLayout.LayoutParams(Theme.dp(this, 14), Theme.dp(this, 14));
        lip.rightMargin = Theme.dp(this, 6);
        lockIcon.setLayoutParams(lip);
        addSafely(pillBox, lockIcon);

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
        addSafely(pillBox, addr, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        aiBtn = Theme.iconBtn(this, R.drawable.ic_bolt, L10n.tr("ai_hub"), v -> setMode("aihub"));
        tabsBtn = Theme.iconBtn(this, R.drawable.ic_tabs, L10n.tr("tabs"), v -> tabSwitcher());
        rebuildDockLayout();

        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Theme.dp(this, 46));
        barLp.setMargins(Theme.dp(this, 10), Theme.dp(this, 4), Theme.dp(this, 10), Theme.dp(this, 6));
        addSafely(root, bar, barLp);
        syncBarPosition();
        syncFloatingOrb();

        fullscreenBox = new FrameLayout(this);
        fullscreenBox.setBackgroundColor(Color.BLACK);
        fullscreenBox.setVisibility(View.GONE);
        addSafely(root, fullscreenBox, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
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
        root.post(() -> handleLaunchIntent(getIntent()));

        if (App.bgBridge) {
            Intent svc = new Intent(this, BridgeService.class);
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(svc); else startService(svc);
        } else {
            BridgeService.refresh(this);
        }
        updateBar();
    }

    public void setMode(String m) {
        if ("aihub".equals(m)) App.mode = "aihub";
        else if ("browser".equals(m)) App.mode = "browser";
        else if ("telegram".equals(m) || "tg".equals(m)) App.mode = "telegram";
        else if ("instagram".equals(m) || "insta".equals(m) || "ig".equals(m)) App.mode = "instagram";
        else App.mode = "split";
        Store.saveSettings();
        boolean browser = "browser".equals(App.mode);
        boolean aihub = "aihub".equals(App.mode);
        boolean tg = "telegram".equals(App.mode);
        boolean ig = "instagram".equals(App.mode);
        boolean split = "split".equals(App.mode);
        if (!split) {
            for (Pane p : new Pane[]{ App.top, App.bottom }) {
                if (p.wv != null) {
                    if (p.wv.getUrl() != null) p.lastUrl = p.wv.getUrl();
                    p.wv.destroy();
                    p.wv = null;
                }
            }
            topBox.removeAllViews();
            bottomBox.removeAllViews();
            if (browser) {
                Tab t = App.activeTab();
                if (t == null) newTab("", false);
                else activateTab(t.id);
            } else if (aihub) {
                renderAiHubScreen();
            } else if (tg) {
                renderTelegramScreen();
            } else if (ig) {
                renderInstagramScreen();
            }
        } else {
            if (App.top.wv == null) { attach(App.top, createWebView(App.top)); loadInitial(App.top); }
            if (App.bottom.wv == null) { attach(App.bottom, createWebView(App.bottom)); loadInitial(App.bottom); }
        }
        splitRoot.setVisibility(split ? View.VISIBLE : View.GONE);
        tabBox.setVisibility(browser ? View.VISIBLE : View.GONE);
        aiHubBox.setVisibility(aihub ? View.VISIBLE : View.GONE);
        telegramBox.setVisibility(tg ? View.VISIBLE : View.GONE);
        instaBox.setVisibility(ig ? View.VISIBLE : View.GONE);
        tabsBtn.setVisibility((aihub || tg) ? View.GONE : View.VISIBLE);
        syncFullscreenBars(tg, ig);
        updateBar();
    }

    private void syncFullscreenBars(boolean tg, boolean ig) {
        boolean hideChrome = (tg && TelegramHub.tgFullscreen) || (ig && App.instaFullscreen);
        if (islandBar != null) islandBar.setVisibility(hideChrome ? View.GONE : View.VISIBLE);
        if (activeModesScroll != null && hideChrome) activeModesScroll.setVisibility(View.GONE);
        if (bar != null) bar.setVisibility(hideChrome ? View.GONE : View.VISIBLE);
        if (floatingOrb != null) floatingOrb.setVisibility(hideChrome ? View.GONE : View.VISIBLE);
        try {
            if (hideChrome) {
                getWindow().getDecorView().setSystemUiVisibility(
                        View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
            } else {
                getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_VISIBLE);
            }
        } catch (Throwable ignored) {}
    }

    private WebView currentWeb() {
        if ("browser".equals(App.mode)) { Tab t = App.activeTab(); return t != null ? t.wv : null; }
        if ("instagram".equals(App.mode)) return App.instaPane.wv;
        if ("telegram".equals(App.mode) && "web".equals(TelegramHub.preferredMode)) return App.tgWebPane.wv;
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
        addSafely(chipsBox, Theme.chip(this, label, fg, bg));
    }

    void updateBar() {
        boolean a = AgentA11y.ready();
        if (!App.mode.equals(lastModeRendered)) {
            lastModeRendered = App.mode;
            modeSegBox.removeAllViews();
            String[][] modes = new String[][]{
                { "browser", L10n.tr("mode_browser") },
                { "split", L10n.tr("mode_split") },
                { "aihub", L10n.tr("mode_aihub") },
                { "telegram", L10n.tr("mode_tg") },
                { "instagram", L10n.tr("mode_ig") }
            };
            for (final String[] m : modes) {
                boolean act = m[0].equals(App.mode);
                TextView seg = Theme.text(this, m[1], act ? Color.WHITE : Theme.MUTED, 11f);
                seg.setTypeface(Typeface.create("sans-serif-medium", act ? Typeface.BOLD : Typeface.NORMAL));
                seg.setGravity(Gravity.CENTER);
                seg.setSingleLine(true);
                Theme.pad(seg, dp(8), dp(5), dp(8), dp(5));
                seg.setBackground(Theme.pressable(Theme.card(act ? Theme.ACCENT : 0, 0, 14, this)));
                seg.setClickable(true);
                seg.setOnClickListener(v -> setMode(m[0]));
                Theme.springTouch(seg);
                LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                slp.rightMargin = dp(3);
                addSafely(modeSegBox, seg, slp);
            }
        }

        if (shieldBadge != null) {
            String shTxt = (App.blockTrackers ? "🛡 " : "○ ") + App.blockedTotal;
            if (!shTxt.contentEquals(shieldBadge.getText())) shieldBadge.setText(shTxt);
            shieldBadge.setTextColor(App.blockTrackers ? Theme.SUCCESS : Theme.MUTED);
        }

        chipsBox.removeAllViews();
        int topTint = Theme.parseColorSafe(SoulEngine.barAccentColor, Theme.ACCENT);
        float topRadius = Theme.menuRadiusForShape(SoulEngine.menuItemShape);
        for (final String topId : new ArrayList<>(SoulEngine.topBarItems)) {
            boolean isDragSrc = topId.equals(draggingBarKey) && "top".equals(draggingBarSource);
            String label = labelForSoulKey(topId);
            if ("icon_only".equals(SoulEngine.menuItemDisplayType)) label = shortBadgeForKey(topId);
            TextView tc = Theme.chip(this, (isDragSrc ? "⇄ " : "") + label,
                    isDragSrc ? Color.WHITE : topTint,
                    isDragSrc ? Theme.ACCENT : Theme.SURFACE2, v -> {
                        if (!draggingBarKey.isEmpty() && "top".equals(draggingBarSource)) {
                            int targetIdx = SoulEngine.topBarItems.indexOf(topId);
                            SoulEngine.moveTopBarItemToIndex(draggingBarKey, targetIdx);
                            draggingBarKey = "";
                            draggingBarSource = "";
                            updateBar();
                        } else {
                            execSoulAction(topId);
                        }
                    });
            tc.setBackground(Theme.pressable(Theme.card(isDragSrc ? Theme.ACCENT : Theme.SURFACE2, Theme.BORDER_SUBTLE, topRadius, this)));
            tc.setOnLongClickListener(v -> { handleBarLongPress(topId, "top"); return true; });
            addSafely(chipsBox, tc);
        }
        setChip(L10n.tr(a ? "chip_touch_on" : "chip_touch_off"), a ? Theme.SUCCESS : Theme.WARN, Theme.SURFACE2);
        setChip(L10n.tr(App.bridgeEnabled ? "chip_agent_on" : "chip_agent_off"),
                App.bridgeEnabled ? Theme.SUCCESS : Theme.DANGER, Theme.SURFACE2);
        if ("browser".equals(App.mode)) {
            Tab t = App.activeTab();
            String targetUrl = t == null || t.url == null ? "" : t.url;
            if (!addr.hasFocus() && !targetUrl.equals(addr.getText().toString())) addr.setText(targetUrl);
            addr.setHint(L10n.tr("search_or_url"));
            setChip(String.valueOf(App.tabs.size()), Theme.MUTED, Theme.SURFACE2);
            lockIcon.setColorFilter(t != null && t.url != null && t.url.startsWith("https://") ? Theme.SUCCESS : Theme.MUTED);
        } else if ("aihub".equals(App.mode)) {
            if (!addr.hasFocus() && addr.getText().length() > 0) addr.setText("");
            addr.setHint(L10n.tr("ai_search_hint"));
            setChip(String.valueOf(AiHub.cachedCount()), Theme.ACCENT, Theme.SURFACE2);
            lockIcon.setColorFilter(Theme.ACCENT);
        } else if ("telegram".equals(App.mode)) {
            if (!addr.hasFocus()) addr.setText("tg://telegraph/" + TelegramHub.preferredMode);
            setChip(TelegramHub.ghostMode ? "👻 Ghost" : "Telegraph", TelegramHub.ghostMode ? Theme.WARN : Theme.ACCENT, Theme.SURFACE2);
            lockIcon.setColorFilter(Theme.SUCCESS);
        } else if ("instagram".equals(App.mode)) {
            String iu = App.instaPane.wv != null && App.instaPane.wv.getUrl() != null ? App.instaPane.wv.getUrl() : "https://www.instagram.com/";
            if (!addr.hasFocus() && !iu.equals(addr.getText().toString())) addr.setText(iu);
            setChip(App.instaGhostMode ? "👻 Instander" : "Instander", Theme.WARN, Theme.SURFACE2);
            lockIcon.setColorFilter(Theme.SUCCESS);
        } else {
            Pane f = App.focused();
            String targetUrl = f.lastUrl == null ? "" : f.lastUrl;
            if (!addr.hasFocus() && !targetUrl.equals(addr.getText().toString())) addr.setText(targetUrl);
            setChip(L10n.tr(f == App.top ? "chip_top" : "chip_bottom"),
                    f == App.top ? Theme.ACCENT : Theme.MUTED, Theme.SURFACE2);
            lockIcon.setColorFilter(f.lastUrl != null && f.lastUrl.startsWith("https://") ? Theme.SUCCESS : Theme.MUTED);
        }
        updateActiveModesBanner();
    }

    private void addActiveTurnOffChip(String label, int tintColor, Runnable turnOffAct) {
        if (activeModesBanner == null) return;
        String text = label + " · " + L10n.tr("turn_off") + " ✕";
        TextView chip = Theme.chip(this, text, tintColor,
                (tintColor & 0x00FFFFFF) | 0x22000000, v -> { if (turnOffAct != null) turnOffAct.run(); });
        addSafely(activeModesBanner, chip);
    }

    public void updateActiveModesBanner() {
        if (activeModesBanner == null || activeModesScroll == null) return;
        boolean hideChrome = ("telegram".equals(App.mode) && TelegramHub.tgFullscreen)
                || ("instagram".equals(App.mode) && App.instaFullscreen);
        if (hideChrome) {
            activeModesScroll.setVisibility(View.GONE);
            return;
        }
        activeModesBanner.removeAllViews();
        final Tab t = "browser".equals(App.mode) ? App.activeTab() : null;
        if (t != null && t.reader) {
            addActiveTurnOffChip("📖 " + L10n.tr("read_mode"), 0xFFFB7185, this::toggleReadMode);
        }
        if (t != null && t.dark) {
            addActiveTurnOffChip("☾ " + L10n.tr("dark_page"), 0xFF818CF8, () -> {
                t.dark = false;
                Store.saveTabs();
                if (t.wv != null) {
                    t.wv.evaluateJavascript("if(window.TW&&TW.setDark)TW.setDark(false);", null);
                    String sjs = SoulEngine.buildStylingJs(false);
                    if (!sjs.isEmpty()) t.wv.evaluateJavascript(sjs, null);
                }
                updateActiveModesBanner();
            });
        }
        if (t != null && t.desktop) {
            addActiveTurnOffChip("🖥 " + L10n.tr("desktop_site"), 0xFF38BDF8, () -> {
                t.desktop = false;
                applyTabDesktop(t);
                updateActiveModesBanner();
            });
        }
        if (elementPickerActive) {
            addActiveTurnOffChip("⌖ " + L10n.tr("element_picker"), 0xFFF59E0B, this::startElementPicker);
        }
        if (autoScrollActive) {
            addActiveTurnOffChip("↕ " + L10n.tr("auto_scroll"), 0xFF60A5FA, () -> toggleAutoScroll(2));
        }
        if (ttsActive) {
            addActiveTurnOffChip("🔊 " + L10n.tr("read_aloud"), 0xFFC084FC, () -> {
                ttsStopNow();
                updateActiveModesBanner();
            });
        }
        activeModesScroll.setVisibility(activeModesBanner.getChildCount() > 0 ? View.VISIBLE : View.GONE);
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
        int masked = ev.getActionMasked();
        if (masked == MotionEvent.ACTION_DOWN) {
            swipeDownX = ev.getRawX();
            swipeDownY = ev.getRawY();
            swipeDownTime = System.currentTimeMillis();
            App.lastTouchX = swipeDownX;
            App.lastTouchY = swipeDownY;
            App.lastTouchTime = swipeDownTime;
            App.event("touch " + Math.round(swipeDownX) + "," + Math.round(swipeDownY));
            if ("split".equals(App.mode) && !App.single && divider.getVisibility() == View.VISIBLE) {
                int[] dl = new int[2];
                divider.getLocationOnScreen(dl);
                String f = swipeDownY >= dl[1] ? "bottom" : "top";
                if (!f.equals(App.focus)) { App.focus = f; updateBar(); }
            }
        } else if (masked == MotionEvent.ACTION_UP && "browser".equals(App.mode)) {
            float dx = ev.getRawX() - swipeDownX;
            float dy = ev.getRawY() - swipeDownY;
            long dt = System.currentTimeMillis() - swipeDownTime;
            if (dt < 450 && Math.abs(dx) > dp(85) && Math.abs(dx) > Math.abs(dy) * 1.6f) {
                execSoulAction(dx > 0 ? SoulEngine.gestureRight : SoulEngine.gestureLeft);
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
        addSafely(box, w, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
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
            if (json.startsWith("NETCAP ")) { App.capXhr(json.substring(7)); return; }
            if (json.startsWith("PICKED ")) {
                final String pJson = json.substring(7);
                App.lastContextJson = pJson;
                App.main.post(() -> pickedElementDialog(pJson));
                return;
            }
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
            if (json.equals("READER_OFF")) {
                Tab act = App.activeTab();
                if (act != null) { act.reader = false; Store.saveTabs(); }
                App.main.post(MainActivity.this::updateActiveModesBanner);
                return;
            }
            if (json.equals("PICKER_OFF")) {
                elementPickerActive = false;
                App.main.post(MainActivity.this::updateActiveModesBanner);
                return;
            }
            if (json.startsWith("MEDIA ")) {
                try {
                    org.json.JSONArray arr = new org.json.JSONArray(json.substring(6));
                    synchronized (App.detectedMedia) {
                        for (int i = 0; i < arr.length(); i++) {
                            JSONObject o = arr.optJSONObject(i);
                            if (o == null) continue;
                            String u = o.optString("url", "");
                            if (u.isEmpty()) continue;
                            boolean dup = false;
                            for (String[] ex : App.detectedMedia) {
                                if (ex[1].equals(u)) { dup = true; break; }
                            }
                            if (!dup) {
                                App.detectedMedia.add(new String[]{
                                    o.optString("title", "Media"),
                                    u,
                                    o.optString("format", "MP4"),
                                    o.optString("quality", "HD")
                                });
                            }
                        }
                    }
                } catch (Exception ignored) { }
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
        String ua = StealthEngine.cleanUserAgent(base);
        if (!desktop) return ua;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("Chrome/([\\d.]+)").matcher(ua);
        String ver = m.find() ? m.group(1) : "124.0.0.0";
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
                    addSafely(tabBox, t.wv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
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
        App.selectionText = text;
        if (selBar != null) { root.removeView(selBar); selBar = null; }
        android.widget.HorizontalScrollView hsv = new android.widget.HorizontalScrollView(this);
        hsv.setHorizontalScrollBarEnabled(false);
        LinearLayout strip = new LinearLayout(this);
        strip.setOrientation(LinearLayout.HORIZONTAL);
        strip.setGravity(Gravity.CENTER_VERTICAL);
        strip.setPadding(dp(8), dp(5), dp(8), dp(5));

        addSafely(strip, Theme.iconBtn(this, R.drawable.ic_copy, L10n.tr("sel_copy"), v -> {
            ProTools.setClipboardText(this, App.selectionText);
            Toast.makeText(this, L10n.tr("copied"), Toast.LENGTH_SHORT).show();
            hideSelectionBar();
        }));
        addSafely(strip, Theme.chip(this, "\" Quote", Theme.TEXT, Theme.SURFACE, v -> {
            WebView w = currentWeb();
            String u = w != null && w.getUrl() != null ? w.getUrl() : "";
            ProTools.setClipboardText(this, "> " + App.selectionText + (u.isEmpty() ? "" : "\nSource: " + u));
            Toast.makeText(this, L10n.tr("copied"), Toast.LENGTH_SHORT).show();
            hideSelectionBar();
        }));
        addSafely(strip, Theme.chip(this, "🖍 Highlight", Theme.WARN, Theme.SURFACE, v -> {
            highlightSelectionOnCurrentPage(App.selectionText);
            hideSelectionBar();
        }));
        addSafely(strip, Theme.chip(this, "⚡ Ask AI", Theme.ACCENT, Theme.SURFACE, v -> {
            String snippet = App.selectionText;
            hideSelectionBar();
            sendTextToAiPaneOrDialog(snippet);
        }));
        addSafely(strip, Theme.chip(this, "✎ Note", Theme.SUCCESS, Theme.SURFACE, v -> {
            WebView w = currentWeb();
            ProTools.upsertNote("", "Clip: " + (w != null ? w.getTitle() : ""), App.selectionText, "selection");
            Toast.makeText(this, L10n.tr("done"), Toast.LENGTH_SHORT).show();
            hideSelectionBar();
        }));
        addSafely(strip, Theme.chip(this, "🔊", Theme.TEXT, Theme.SURFACE, v -> {
            ttsSpeakText(App.selectionText, 1.0f);
            hideSelectionBar();
        }));
        addSafely(strip, Theme.iconBtn(this, R.drawable.ic_globe, L10n.tr("translate_sel"), v -> {
            WebView w = activeWebView();
            if (w != null) w.loadUrl(Translate.forText(App.selectionText, App.translateLang));
            hideSelectionBar();
        }));
        addSafely(strip, Theme.iconBtn(this, R.drawable.ic_search, L10n.tr("sel_search"), v -> {
            WebView w = activeWebView();
            if (w != null) w.loadUrl(searchUrl(App.selectionText));
            hideSelectionBar();
        }));
        addSafely(strip, Theme.iconBtn(this, R.drawable.ic_share, L10n.tr("sel_share"), v -> {
            Intent si = new Intent(Intent.ACTION_SEND);
            si.setType("text/plain");
            si.putExtra(Intent.EXTRA_TEXT, App.selectionText);
            try { startActivity(Intent.createChooser(si, L10n.tr("share"))); } catch (Exception ignored) { }
            hideSelectionBar();
        }));
        addSafely(strip, Theme.iconBtn(this, R.drawable.ic_close, L10n.tr("close"), v -> hideSelectionBar()));

        addSafely(hsv, strip);
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.HORIZONTAL);
        wrap.setBackground(Theme.card(Theme.SURFACE2, Theme.BORDER, 14, this));
        addSafely(wrap, hsv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(6), dp(2), dp(6), dp(6));
        addSafely(root, wrap, lp);
        selBar = wrap;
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
        s.setCacheMode((("tgweb".equals(o.label()) && TelegramHub.shellCacheEnabled)
                || ("instagram".equals(o.label()) && App.instaShellCache))
                ? WebSettings.LOAD_CACHE_ELSE_NETWORK
                : WebSettings.LOAD_DEFAULT);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        s.setTextZoom(App.textZoom);
        s.setUserAgentString(buildUa(baseUa, desktop));
        applyTurboSettings(w, s);
        StealthEngine.applyWebViewStealth(w, s);
        w.setBackgroundColor(Theme.BG);
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(w, App.thirdPartyCookies);
        if (App.webDebug) WebView.setWebContentsDebuggingEnabled(true);
        w.addJavascriptInterface(jsBridge, "TWNative");
        w.addJavascriptInterface(new Object() {
            @JavascriptInterface public void share(String title, String text, String url) {
                App.main.post(() -> {
                    Intent si = new Intent(Intent.ACTION_SEND);
                    si.setType("text/plain");
                    si.putExtra(Intent.EXTRA_SUBJECT, title == null ? "" : title);
                    si.putExtra(Intent.EXTRA_TEXT, ((text == null ? "" : text + " ") + (url == null ? "" : url)).trim());
                    try { startActivity(Intent.createChooser(si, L10n.tr("share"))); } catch (Exception ignored) { }
                });
            }
        }, "AndroidWebShare");
        w.addJavascriptInterface(new Object() {
            @JavascriptInterface public void saveBase64File(String b64, String filename, String mime) {
                App.main.post(() -> Toast.makeText(MainActivity.this,
                        L10n.tr("dl_done") + ": " + (filename == null ? "file" : filename), Toast.LENGTH_SHORT).show());
                App.event("blob download: " + filename + " (" + mime + ")");
            }
            @JavascriptInterface public void downloadFailed(String err) {
                App.main.post(() -> Toast.makeText(MainActivity.this,
                        L10n.tr("dl_failed") + ": " + err, Toast.LENGTH_SHORT).show());
            }
        }, "AndroidBlobHandler");

        w.setDownloadListener((url, ua, cd, mime, len) -> {
            try {
                String fn = android.webkit.URLUtil.guessFileName(url, cd, mime);
                String ck = CookieManager.getInstance().getCookie(url);
                if (TransferEngine.preferTurbo && url != null && (url.startsWith("http://") || url.startsWith("https://"))) {
                    TransferEngine.startDownload(MainActivity.this, url, fn, w.getUrl(), ck, ua, mime, TransferEngine.defaultThreads);
                    App.event("turbo download " + fn);
                    Toast.makeText(this, "⬇ Turbo (" + TransferEngine.defaultThreads + "x): " + fn, Toast.LENGTH_SHORT).show();
                    return;
                }
                android.app.DownloadManager.Request r = new android.app.DownloadManager.Request(Uri.parse(url));
                if (ck != null) r.addRequestHeader("Cookie", ck);
                r.addRequestHeader("User-Agent", StealthEngine.cleanUserAgent(ua));
                r.setMimeType(mime);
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
                return openRichUploadChooser(cb, params);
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
                addSafely(fullscreenBox, view, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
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
        w.setOnLongClickListener(v -> {
            try {
                WebView.HitTestResult hit = w.getHitTestResult();
                if (hit != null) {
                    int type = hit.getType();
                    String extra = hit.getExtra();
                    if ((type == WebView.HitTestResult.SRC_ANCHOR_TYPE
                            || type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE
                            || type == WebView.HitTestResult.IMAGE_TYPE) && extra != null && !extra.isEmpty()) {
                        hitContextMenuDialog(extra, type == WebView.HitTestResult.IMAGE_TYPE || type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE);
                        return true;
                    }
                }
            } catch (Exception ignored) { }
            return false;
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
            @Override public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
                pageStartMs = System.currentTimeMillis();
                challengeDetected = StealthEngine.isChallengeUrl(url);
                if (challengeDetected) {
                    App.event("challenge-safe pause: " + url);
                }
                if (StealthEngine.earlyInject && url != null && url.startsWith("http")) {
                    try {
                        view.evaluateJavascript(StealthEngine.buildEarlyStealthJs(view.getSettings().getUserAgentString(), o.desktop()), null);
                    } catch (Throwable ignored) {}
                }
            }
            @Override public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest req) {
                String lbl = o.label();
                if ("tgweb".equals(lbl) || "instagram".equals(lbl)) {
                    WebResourceResponse cachedOrGhost = WebShellCache.interceptCached(MainActivity.this, req, "tgweb".equals(lbl) ? "tg" : "ig");
                    if (cachedOrGhost != null) return cachedOrGhost;
                }
                String host = req.getUrl().getHost();
                if (!App.turboMode || req.isForMainFrame()) {
                    App.req(req.getMethod() + " " + (host == null ? "?" : host) + " " + req.getUrl().getPath()
                            + (req.isForMainFrame() ? " [main]" : ""));
                }
                if (o.desktop() && req.isForMainFrame() && "GET".equalsIgnoreCase(req.getMethod())) {
                    String scheme = req.getUrl().getScheme();
                    if ("https".equals(scheme) || "http".equals(scheme)) {
                        WebResourceResponse r = fetchDesktop(req);
                        if (r != null) return r;
                    }
                }
                if (host == null) return null;
                if (!req.isForMainFrame()) {
                    String path = req.getUrl().getPath();
                    if (path != null) {
                        String low = path.toLowerCase(java.util.Locale.US);
                        if (App.blockImages && (low.endsWith(".png") || low.endsWith(".jpg") || low.endsWith(".jpeg")
                                || low.endsWith(".gif") || low.endsWith(".webp"))) {
                            return empty();
                        }
                        if (App.liteMode && (low.endsWith(".woff2") || low.endsWith(".woff")
                                || low.endsWith(".ttf") || low.endsWith(".otf"))) {
                            return empty();
                        }
                    }
                }
                if (App.blockTrackers && !App.shieldWhitelist.contains(host) && isTrackerHost(host)) {
                    App.blockedTotal++;
                    postShieldBadgeThrottled();
                    return empty();
                }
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
                if (pageStartMs > 0) App.lastPageLoadMs = Math.max(1L, System.currentTimeMillis() - pageStartMs);
                injectAgent(view);
                if ("tgweb".equals(o.label())) {
                    try { view.evaluateJavascript(TelegramHub.buildTelegraphWebJs(), null); } catch (Throwable ignored) {}
                }
                replaySavedHighlights(view, url);
                if (o.desktop()) view.evaluateJavascript("TW.setViewport(" + App.desktopWidth + ")", null);
                else view.evaluateJavascript("if(window.__twVpObs)TW.setViewport(0)", null);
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
        StealthEngine.applyWebViewStealth(w, s);
        CookieManager.getInstance().setAcceptThirdPartyCookies(w, true);
        w.addJavascriptInterface(jsBridge, "TWNative");
        App.popupPane.wv = w;
        App.popupPane.lastUrl = "";
        w.setWebViewClient(new WebViewClient() {
            @Override public void onPageFinished(WebView view, String url) {
                App.popupPane.lastUrl = url;
                injectAgent(view);
            }
            @Override public void onReceivedError(WebView view, WebResourceRequest req, android.webkit.WebResourceError err) {
                App.net("POPUP " + req.getUrl() + " err=" + err.getErrorCode() + " " + err.getDescription());
            }
            @Override public void onReceivedSslError(WebView view, android.webkit.SslErrorHandler handler, android.net.http.SslError error) {
                App.net("POPUP SSL " + error.getUrl() + " " + error.getPrimaryError());
                handler.cancel();
            }
        });
        w.setWebChromeClient(new WebChromeClient() {
            @Override public void onCloseWindow(WebView window) {
                if (App.popupPane.wv == w) App.popupPane.wv = null;
                d.dismiss();
                App.event("popup closed");
            }
        });
        d.setOnDismissListener(x -> {
            if (App.popupPane.wv == w) App.popupPane.wv = null;
            w.destroy();
        });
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
                c.setRequestProperty("Accept-Encoding", "gzip");
                c.setRequestProperty("Accept-Language", L10n.fa() ? "fa-IR,fa;q=0.9,en-US;q=0.8,en;q=0.7" : "en-US,en;q=0.9");
                for (java.util.Map.Entry<String, String> he : ProTools.customHeaders.entrySet()) {
                    c.setRequestProperty(he.getKey(), he.getValue());
                }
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
            InputStream rawIn = c.getInputStream();
            InputStream in = "gzip".equalsIgnoreCase(c.getContentEncoding()) ? new java.util.zip.GZIPInputStream(rawIn) : rawIn;
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[32768];
            int r; long total = 0;
            long maxBytes = App.lowRamDevice ? 2_500_000L : 6_000_000L;
            while ((r = in.read(buf)) > 0) {
                total += r;
                if (total > maxBytes) { in.close(); c.disconnect(); return null; }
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

    @SuppressWarnings("deprecation")
    private void applyTurboSettings(WebView w, WebSettings s) {
        if (w == null || s == null) return;
        if (App.turboMode) {
            w.setLayerType(View.LAYER_TYPE_HARDWARE, null);
            s.setRenderPriority(WebSettings.RenderPriority.HIGH);
            if (Build.VERSION.SDK_INT >= 23) s.setOffscreenPreRaster(!App.liteMode);
            if (Build.VERSION.SDK_INT >= 26) s.setSafeBrowsingEnabled(false);
        } else {
            w.setLayerType(View.LAYER_TYPE_NONE, null);
            if (Build.VERSION.SDK_INT >= 23) s.setOffscreenPreRaster(false);
        }
    }

    public void applyTurboLive() {
        WebView w = currentWeb();
        if (w != null) applyTurboSettings(w, w.getSettings());
        if (App.top != null && App.top.wv != null) applyTurboSettings(App.top.wv, App.top.wv.getSettings());
        if (App.bottom != null && App.bottom.wv != null) applyTurboSettings(App.bottom.wv, App.bottom.wv.getSettings());
        if (w != null && App.liteMode) injectAgent(w);
    }

    private void injectAgent(WebView view) {
        try {
            if (cachedBaseBundle.isEmpty()) {
                String agentJs = AiHub.readAssetText(this, "agent.js").replaceAll("/\\*[\\s\\S]*?\\*/", "");
                String blobJs = AiHub.readAssetText(this, "blobDownloadInterceptor.txt").replaceAll("/\\*[\\s\\S]*?\\*/", "");
                String shareJs = AiHub.readAssetText(this, "webSharePolyfill.txt").replaceAll("/\\*[\\s\\S]*?\\*/", "");
                cachedBaseBundle = agentJs + "\n" + blobJs + "\n" + shareJs;
            }
            StringBuilder batch = new StringBuilder(cachedBaseBundle.length() + 1280);
            batch.append("window.__twHideTw=").append(StealthEngine.hideTw ? "true" : "false").append(";")
                 .append("window.__twNetCapOn=").append(App.netCapOn ? "true" : "false").append(";")
                 .append("window.__twHumanType=").append(StealthEngine.charTyping ? "true" : "false").append(";\n");
            batch.append(cachedBaseBundle);

            if (App.privacyGuard) {
                batch.append("\n(function(){try{if(!navigator.globalPrivacyControl)Object.defineProperty(navigator,'globalPrivacyControl',{get:function(){return true}});")
                     .append("if(navigator.doNotTrack!=='1')Object.defineProperty(navigator,'doNotTrack',{get:function(){return '1'}});}catch(e){}})();");
            }
            String liteJs = App.buildLiteJs();
            if (!liteJs.isEmpty()) batch.append('\n').append(liteJs);

            String soulJs = SoulEngine.buildStylingJs(App.activeTab() != null && App.activeTab().dark);
            if (!soulJs.isEmpty()) batch.append('\n').append(soulJs);

            String host = "";
            try { if (view.getUrl() != null) host = Uri.parse(view.getUrl()).getHost(); } catch (Exception ignored) { }
            String siteCss = host != null ? App.siteCustomCss.get(host) : null;
            String combinedCss = ((App.customCss == null ? "" : App.customCss) + "\n" + (siteCss == null ? "" : siteCss)).trim();
            if (!combinedCss.isEmpty()) {
                batch.append("\n(function(){var s=document.getElementById('__tv_custom_css')||document.createElement('style');")
                     .append("s.id='__tv_custom_css';s.textContent=").append(JSONObject.quote(combinedCss))
                     .append(";(document.head||document.documentElement).appendChild(s);})();");
            }
            if (App.customJs != null && !App.customJs.trim().isEmpty()) {
                batch.append("\n(function(){try{").append(App.customJs).append("}catch(e){}})();");
            }
            String scriptsJs = AiHub.buildMatchingUserScriptsJs(host);
            if (!scriptsJs.isEmpty()) {
                batch.append("\n(function(){").append(scriptsJs).append("})();");
            }
            view.evaluateJavascript(batch.toString(), null);

            final String snifferJs = AiHub.readAssetText(this, "mediaSniffer.txt");
            if (!snifferJs.isEmpty()) {
                view.postDelayed(() -> {
                    try { view.evaluateJavascript(snifferJs, null); } catch (Exception ignored) { }
                }, 380L);
            }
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
        int keepLimit = Math.max(2, Math.min(12, App.maxKeepAlive));
        ArrayList<Tab> live = new ArrayList<>();
        synchronized (App.tabs) { for (Tab x : App.tabs) if (x.wv != null && x.id != id) live.add(x); }
        Collections.sort(live, (a, b) -> Long.compare(b.lastUsed, a.lastUsed));
        for (int i = keepLimit - 1; i < live.size(); i++) {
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
        addSafely(tabBox, t.wv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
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
        if (!t.incognito && t.url != null && !t.url.isEmpty()) {
            synchronized (App.closedTabs) {
                App.closedTabs.push(t);
                while (App.closedTabs.size() > 15) App.closedTabs.removeLast();
            }
        }
        if (wasActive) {
            if (App.tabs.isEmpty()) { App.activeTab = -1; newTab("", false); }
            else activateTab(App.tabs.get(App.tabs.size() - 1).id);
        }
        Store.saveTabs();
        updateBar();
    }

    public boolean togglePinTabById(int id, boolean pinned) {
        Tab t = App.tab(id);
        if (t == null) return false;
        t.pinned = pinned;
        Store.saveTabs();
        updateBar();
        return true;
    }

    public Tab duplicateTabById(int id) {
        Tab src = App.tab(id);
        if (src == null) return null;
        Tab dup = newTab(src.url, src.incognito);
        if (dup != null) {
            dup.desktop = src.desktop;
            dup.dark = src.dark;
            dup.aiServiceName = src.aiServiceName;
            Store.saveTabs();
        }
        return dup;
    }

    public Tab reopenLastClosedTab() {
        Tab closed = null;
        synchronized (App.closedTabs) {
            if (!App.closedTabs.isEmpty()) closed = App.closedTabs.pop();
        }
        if (closed == null) return null;
        Tab restored = newTab(closed.url, false);
        if (restored != null) {
            restored.aiServiceName = closed.aiServiceName;
            Store.saveTabs();
        }
        return restored;
    }

    public int closeAllUnpinnedTabs() {
        int removed = 0;
        ArrayList<Tab> toClose = new ArrayList<>();
        synchronized (App.tabs) {
            for (Tab t : App.tabs) if (!t.pinned) toClose.add(t);
        }
        for (Tab t : toClose) {
            if (App.tabs.size() <= 1 && App.tabs.contains(t) && toClose.size() == App.tabs.size()) break;
            closeTab(t.id);
            removed++;
        }
        return removed;
    }

    /**
     * The system is short on memory. A WebView is one of the heaviest objects on
     * Android, so we release the WebViews of background tabs (the tab itself and
     * its URL survive — reopening it reloads the page) instead of letting the OS
     * kill the whole process.
     */
    @Override public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level < TRIM_MEMORY_UI_HIDDEN) return;
        App.event("onTrimMemory level=" + level);
        try {
            if (level >= TRIM_MEMORY_COMPLETE || (App.lowRamDevice && level >= TRIM_MEMORY_RUNNING_LOW)) {
                synchronized (App.tabs) {
                    for (Tab t : App.tabs) {
                        if (t.id == App.activeTab || (level < TRIM_MEMORY_COMPLETE && t.pinned)) continue;
                        if (t.wv != null) {
                            t.url = t.wv.getUrl() != null ? t.wv.getUrl() : t.url;
                            t.state = new Bundle();
                            t.wv.saveState(t.state);
                            t.wv.destroy();
                            t.wv = null;
                            t.lastUsed = 0;
                        }
                    }
                }
                if (level >= TRIM_MEMORY_COMPLETE) {
                    if (!"telegram".equals(App.mode) && App.tgWebPane.wv != null) {
                        App.tgWebPane.wv.destroy(); App.tgWebPane.wv = null;
                    }
                    if (!"instagram".equals(App.mode) && App.instaPane.wv != null) {
                        App.instaPane.wv.destroy(); App.instaPane.wv = null;
                    }
                }
            } else {
                long now = System.currentTimeMillis();
                synchronized (App.tabs) {
                    for (Tab t : App.tabs) {
                        if (t.id == App.activeTab || t.wv == null) continue;
                        if (now - t.lastUsed < 180_000L) continue;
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
        synchronized (App.detectedMedia) { App.detectedMedia.clear(); }
        t.url = url;
        t.reader = false;
        elementPickerActive = false;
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
        StringBuilder aiHtml = new StringBuilder();
        int aiCount = 0;
        for (AiHub.Service s : AiHub.allServices()) {
            if (!AiHub.isFavorite(s.name) && !s.custom) continue;
            if (aiCount++ >= 10) break;
            String hex = String.format("#%06X", (0xFFFFFF & s.accentColor));
            aiHtml.append("<a class='tile' href='").append(esc(s.url)).append("'>")
                  .append("<div class='ic' style='border-color:").append(hex).append(";color:").append(hex).append("'>")
                  .append(esc(s.name.isEmpty() ? "A" : s.name.substring(0, 1).toUpperCase()))
                  .append("</div><div class='tt'>").append(esc(s.name)).append("</div></a>");
        }
        StringBuilder bm = new StringBuilder();
        if (SoulEngine.showBookmarks) {
            synchronized (App.bookmarks) {
                int n = 0;
                for (String[] b : App.bookmarks) {
                    if (n++ >= 8) break;
                    bm.append("<a class='tile' href='").append(esc(b[0])).append("'><div class='ic'>").append(esc(b[1].isEmpty() ? "?" : b[1].substring(0, 1).toUpperCase())).append("</div><div class='tt'>").append(esc(b[1])).append("</div></a>");
                }
            }
        }
        StringBuilder rc = new StringBuilder();
        if (SoulEngine.showRecent) {
            synchronized (App.history) {
                int n = 0;
                java.util.Iterator<String[]> it = App.history.descendingIterator();
                while (it.hasNext() && n++ < 6) {
                    String[] h = it.next();
                    rc.append("<a class='row' href='").append(esc(h[0])).append("'>").append(esc(h[1])).append("<span>").append(esc(h[0])).append("</span></a>");
                }
            }
        }
        String engineAction = "https://www.google.com/search?q=";
        if ("bing".equals(App.engine)) engineAction = "https://www.bing.com/search?q=";
        else if ("duckduckgo".equals(App.engine)) engineAction = "https://duckduckgo.com/?q=";
        String bg = Theme.DARK ? "#080A0F" : "#F2F5FB";
        String extraBg = "";
        if ("mesh".equals(SoulEngine.speedDialBg)) {
            extraBg = "background-image:radial-gradient(rgba(255,255,255,0.08) 1px, transparent 1px);background-size:20px 20px;";
        } else if ("aurora".equals(SoulEngine.speedDialBg)) {
            extraBg = "background-image:radial-gradient(700px 300px at 20% 0%,rgba(10,132,255,0.16),transparent 65%);";
        } else if ("custom".equals(SoulEngine.speedDialBg) && !SoulEngine.speedDialWallpaper.isEmpty()) {
            extraBg = "background-image:linear-gradient(rgba(8,10,15,0.72),rgba(8,10,15,0.84)),url(" + esc(SoulEngine.speedDialWallpaper) + ");background-size:cover;";
        }
        String cardBg = Theme.DARK ? "rgba(20,24,34,0.88)" : "rgba(255,255,255,0.88)";
        String fg = Theme.DARK ? "#F4F7FB" : "#0F172A";
        String muted = Theme.DARK ? "#94A3B8" : "#64748B";
        String bd = Theme.DARK ? "rgba(255,255,255,0.1)" : "rgba(15,23,42,0.12)";
        int cols = Math.max(2, Math.min(8, SoulEngine.speedDialCols));
        return "<!DOCTYPE html><html dir='" + L10n.dir() + "'><head><meta name='viewport' content='width=device-width,initial-scale=1'>"
            + "<style>body{background:" + bg + ";" + extraBg + "color:" + fg + ";font-family:sans-serif;margin:0;padding:20px 14px}"
            + "h1{font-size:20px;text-align:center;font-weight:700;margin-bottom:6px}"
            + "form{display:flex;max-width:540px;margin:12px auto 18px}"
            + "input{flex:1;padding:11px 14px;font-size:14px;border:1px solid " + bd + ";border-radius:18px;background:" + cardBg + ";color:" + fg + ";outline:none}"
            + "h3{margin:18px 4px 10px;font-size:11.5px;color:" + muted + ";font-weight:600}"
            + ".grid{display:grid;grid-template-columns:repeat(" + cols + ",1fr);gap:10px}"
            + ".tile{text-decoration:none;color:" + fg + ";text-align:center;padding:8px 4px;border-radius:14px;background:" + cardBg + ";border:1px solid " + bd + "}"
            + ".ic{width:40px;height:40px;margin:0 auto;border-radius:12px;border:1px solid " + bd + ";color:#0A84FF;font-size:17px;font-weight:700;line-height:40px}"
            + ".tt{font-size:10.5px;margin-top:5px;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}"
            + ".row{display:block;padding:10px 12px;margin-bottom:6px;border-radius:14px;background:" + cardBg + ";border:1px solid " + bd + ";color:" + fg + ";text-decoration:none;font-size:13px}.row span{display:block;font-size:10.5px;color:" + muted + ";overflow:hidden;text-overflow:ellipsis;white-space:nowrap;margin-top:2px}"
            + "</style></head><body><h1>" + L10n.tr("app_name") + "</h1>"
            + "<form onsubmit=\"location.href='" + engineAction + "'+encodeURIComponent(document.getElementById('q').value);return false\">"
            + "<input id='q' placeholder='" + L10n.tr("search_or_url") + "'></form>"
            + (aiHtml.length() > 0 ? "<h3>" + L10n.tr("speed_ai_favs") + "</h3><div class='grid'>" + aiHtml + "</div>" : "")
            + (bm.length() > 0 ? "<h3>" + L10n.tr("speed_bookmarks") + "</h3><div class='grid'>" + bm + "</div>" : "")
            + (rc.length() > 0 ? "<h3>" + L10n.tr("speed_recent") + "</h3>" + rc : "")
            + "</body></html>";
    }

    private static final class Item {
        final int icon; final String title; final String sub; final Runnable act;
        String key = "settings";
        boolean hasToggle = false;
        boolean toggleOn = false;
        Item(int icon, String title, String sub, Runnable act) {
            this.icon = icon; this.title = title; this.sub = sub; this.act = act;
        }
        Item withKey(String k) { this.key = k; return this; }
        Item withToggle(boolean on) { this.hasToggle = true; this.toggleOn = on; return this; }
    }

    private static int colorForKey(String key) {
        if (key == null) return 0xFF0A84FF;
        if ("soulCustomizer".equals(key)) return 0xFF38BDF8;
        if ("stealthEngine".equals(key)) return 0xFF10B981;
        if ("telegramNative".equals(key) || "telegram".equals(key)) return 0xFF2AABEE;
        if ("instagramLite".equals(key) || "instagram".equals(key)) return 0xFFE1306C;
        if ("macrosVault".equals(key)) return 0xFFEC4899;
        if ("elementPicker".equals(key)) return 0xFFF59E0B;
        if ("recipes".equals(key)) return 0xFFA855F7;
        if ("xhrCapture".equals(key)) return 0xFF06B6D4;
        if ("splitPresets".equals(key) || "split".equals(key)) return 0xFF6366F1;
        if ("aiAsk".equals(key) || "aihub".equals(key)) return 0xFF0A84FF;
        if ("superHub".equals(key)) return 0xFF14B8A6;
        if ("mediaSniffer".equals(key) || "media".equals(key)) return 0xFFF97316;
        if ("bookmarks".equals(key) || "bookmark".equals(key)) return 0xFFFACC15;
        if ("history".equals(key)) return 0xFF64748B;
        if ("downloads".equals(key)) return 0xFF22C55E;
        if ("readerMode".equals(key) || "reader".equals(key)) return 0xFFFB7185;
        if ("darkPage".equals(key)) return 0xFF818CF8;
        if ("desktopSite".equals(key)) return 0xFF3B82F6;
        if ("customCssJs".equals(key)) return 0xFFEC4899;
        if ("siteShield".equals(key)) return 0xFF34D399;
        if ("elementBlocker".equals(key)) return 0xFFEF4444;
        if ("cleanCopy".equals(key)) return 0xFF2DD4BF;
        if ("userscripts".equals(key)) return 0xFFEAB308;
        if ("tts".equals(key)) return 0xFFC084FC;
        if ("autoScroll".equals(key)) return 0xFF60A5FA;
        if ("perf".equals(key)) return 0xFFF43F5E;
        if ("translate".equals(key)) return 0xFF38BDF8;
        if ("tabs".equals(key)) return 0xFF8B5CF6;
        if ("agentConnect".equals(key)) return 0xFF30D158;
        return 0xFF0A84FF;
    }

    private void addTiles(LinearLayout body, java.util.ArrayList<Item> items) {
        addTilesStyled(body, items, Theme.parseColorSafe(SoulEngine.menuAccentColor, Theme.ACCENT),
                Theme.menuRadiusForShape(SoulEngine.menuItemShape), SoulEngine.menuItemSize, SoulEngine.menuItemDisplayType);
    }

    private void addTilesStyled(LinearLayout body, java.util.ArrayList<Item> items,
                                int accentColor, float shapeRadius, String itemSize, String displayType) {
        int padV = "xs".equals(itemSize) ? dp(6) : ("sm".equals(itemSize) ? dp(8) : ("lg".equals(itemSize) ? dp(14) : ("xl".equals(itemSize) ? dp(18) : dp(11))));
        float titleSp = "xs".equals(itemSize) ? 12f : ("sm".equals(itemSize) ? 13f : ("lg".equals(itemSize) ? 15f : ("xl".equals(itemSize) ? 16.5f : 14f)));
        int iconBox = "xs".equals(itemSize) ? dp(26) : ("sm".equals(itemSize) ? dp(30) : ("lg".equals(itemSize) ? dp(38) : ("xl".equals(itemSize) ? dp(42) : dp(34))));
        int fillBg = Theme.SURFACE2;
        boolean useDefaultPalette = "#0A84FF".equalsIgnoreCase(SoulEngine.menuAccentColor);

        if ("card".equals(displayType) || "icon_label".equals(displayType) || "icon_only".equals(displayType)) {
            int cols = "icon_only".equals(displayType) ? Math.max(3, SoulEngine.menuColumns) : Math.max(2, SoulEngine.menuColumns);
            for (int i = 0; i < items.size(); i += cols) {
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                for (int c = 0; c < cols; c++) {
                    int idx = i + c;
                    LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                    clp.setMargins(dp(3), dp(3), dp(3), dp(3));
                    if (idx < items.size()) {
                        final Item it = items.get(idx);
                        boolean isDrag = it.key != null && it.key.equals(draggingMenuKey);
                        int itemColor = useDefaultPalette ? colorForKey(it.key) : accentColor;
                        LinearLayout card = new LinearLayout(this);
                        card.setOrientation(LinearLayout.VERTICAL);
                        card.setGravity(Gravity.CENTER);
                        card.setClickable(true);
                        card.setFocusable(true);
                        Theme.pad(card, dp(6), padV, dp(6), padV);
                        card.setBackground(Theme.pressable(Theme.card(isDrag ? itemColor : (it.hasToggle && it.toggleOn ? ((itemColor & 0x00FFFFFF) | 0x1A000000) : fillBg),
                                isDrag ? Theme.TEXT : (it.hasToggle && it.toggleOn ? itemColor : Theme.BORDER_SUBTLE), shapeRadius, this)));
                        Theme.springTouch(card);

                        LinearLayout icWrap = new LinearLayout(this);
                        icWrap.setGravity(Gravity.CENTER);
                        icWrap.setBackground(Theme.fill(((isDrag ? Color.WHITE : itemColor) & 0x00FFFFFF) | 0x24000000, Math.max(8f, shapeRadius * 0.65f), this));
                        ImageView ic = new ImageView(this);
                        ic.setImageResource(it.icon);
                        ic.setColorFilter(isDrag ? Color.WHITE : itemColor);
                        ic.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
                        icWrap.addView(ic, new LinearLayout.LayoutParams(dp(18), dp(18)));
                        addSafely(card, icWrap, new LinearLayout.LayoutParams(dp(32), dp(32)));

                        if (!"icon_only".equals(displayType)) {
                            TextView tv = Theme.text(this, it.title, isDrag ? Color.WHITE : Theme.TEXT, Math.max(10f, titleSp - 2.5f));
                            tv.setGravity(Gravity.CENTER);
                            tv.setSingleLine(true);
                            tv.setEllipsize(android.text.TextUtils.TruncateAt.END);
                            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                            tlp.topMargin = dp(4);
                            addSafely(card, tv, tlp);
                        }
                        if ("card".equals(displayType) && it.sub != null && !it.sub.isEmpty()) {
                            TextView sub = Theme.text(this, it.sub, isDrag ? Color.WHITE : Theme.MUTED, 9.5f);
                            sub.setGravity(Gravity.CENTER);
                            sub.setSingleLine(true);
                            sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
                            addSafely(card, sub);
                        }
                        card.setOnClickListener(v -> {
                            if (!draggingMenuKey.isEmpty()) {
                                int dst = SoulEngine.menuOrder.indexOf(it.key);
                                if (dst >= 0) SoulEngine.moveMenuItemToIndex(draggingMenuKey, dst);
                                draggingMenuKey = "";
                                showMenu();
                                return;
                            }
                            dismissSheet();
                            if (it.act != null) it.act.run();
                        });
                        card.setOnLongClickListener(v -> {
                            handleMenuItemLongPress(it);
                            return true;
                        });
                        addSafely(row, card, clp);
                    } else {
                        addSafely(row, new View(this), clp);
                    }
                }
                addSafely(body, row);
            }
            return;
        }

        for (final Item it : items) {
            boolean isDrag = it.key != null && it.key.equals(draggingMenuKey);
            int itemColor = useDefaultPalette ? colorForKey(it.key) : accentColor;
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setClickable(true);
            row.setFocusable(true);
            Theme.pad(row, dp(12), padV, dp(10), padV);
            row.setBackground(Theme.pressable(Theme.card(isDrag ? itemColor : (it.hasToggle && it.toggleOn ? ((itemColor & 0x00FFFFFF) | 0x16000000) : fillBg),
                    isDrag ? Theme.TEXT : (it.hasToggle && it.toggleOn ? itemColor : Theme.BORDER_SUBTLE), shapeRadius, this)));
            Theme.springTouch(row);

            if (!"label_only".equals(displayType)) {
                LinearLayout icBox = new LinearLayout(this);
                icBox.setGravity(Gravity.CENTER);
                icBox.setBackground(Theme.fill(((isDrag ? Color.WHITE : itemColor) & 0x00FFFFFF) | 0x26000000,
                        Math.max(6f, shapeRadius * 0.7f), this));
                LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(iconBox, iconBox);
                blp.rightMargin = dp(12);
                ImageView ic = new ImageView(this);
                ic.setImageResource(it.icon);
                ic.setColorFilter(isDrag ? Color.WHITE : itemColor);
                ic.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
                icBox.addView(ic, new LinearLayout.LayoutParams(dp(18), dp(18)));
                row.addView(icBox, blp);
            }

            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            TextView t1 = Theme.text(this, (isDrag ? "⇄ " : "") + it.title, isDrag ? Color.WHITE : Theme.TEXT, titleSp);
            t1.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            t1.setSingleLine(true);
            t1.setEllipsize(android.text.TextUtils.TruncateAt.END);
            col.addView(t1);
            if (!"label_only".equals(displayType) && it.sub != null && !it.sub.isEmpty()) {
                TextView t2 = Theme.text(this, it.sub, isDrag ? Color.WHITE : Theme.MUTED, 11f);
                t2.setSingleLine(true);
                t2.setEllipsize(android.text.TextUtils.TruncateAt.END);
                col.addView(t2);
            }
            row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            if (it.hasToggle) {
                TextView pill = Theme.chip(this,
                        L10n.tr(it.toggleOn ? "state_on" : "state_off"),
                        it.toggleOn ? Theme.SUCCESS : Theme.MUTED,
                        it.toggleOn ? ((Theme.SUCCESS & 0x00FFFFFF) | 0x24000000) : Theme.SURFACE);
                row.addView(pill);
            }

            ImageView gear = new ImageView(this);
            gear.setImageResource(R.drawable.ic_sliders);
            gear.setColorFilter(isDrag ? Color.WHITE : Theme.MUTED);
            gear.setContentDescription(L10n.tr("settings"));
            gear.setClickable(true);
            Theme.pad(gear, dp(8), dp(8), dp(8), dp(8));
            gear.setBackground(Theme.pressable(Theme.fill(0, 16, this)));
            gear.setOnClickListener(v -> {
                dismissSheet();
                openSectionSettings(it.key);
            });
            row.addView(gear, new LinearLayout.LayoutParams(dp(34), dp(34)));

            row.setOnClickListener(v -> {
                if (!draggingMenuKey.isEmpty()) {
                    int dst = SoulEngine.menuOrder.indexOf(it.key);
                    if (dst >= 0) SoulEngine.moveMenuItemToIndex(draggingMenuKey, dst);
                    draggingMenuKey = "";
                    showMenu();
                    return;
                }
                dismissSheet();
                if (it.act != null) it.act.run();
            });
            row.setOnLongClickListener(v -> {
                handleMenuItemLongPress(it);
                return true;
            });

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMargins(dp(4), 0, dp(4), dp(6));
            addSafely(body, row, lp);
        }
    }

    private AlertDialog sheetDlg;

    private void dismissSheet() {
        try { if (sheetDlg != null && sheetDlg.isShowing()) sheetDlg.dismiss(); } catch (Exception ignored) { }
        sheetDlg = null;
    }

    private void handleMenuItemLongPress(final Item it) {
        if (it == null) return;
        String key = it.key == null ? "" : it.key;
        String act = SoulEngine.longPressAction;
        if ("drag_reorder".equals(act) && SoulEngine.longPressDragEnabled && !key.isEmpty()) {
            draggingMenuKey = key;
            Toast.makeText(this, L10n.tr("long_press_drag_hint"), Toast.LENGTH_SHORT).show();
            showMenu();
        } else if ("open_settings".equals(act)) {
            dismissSheet();
            openSectionSettings(key);
        } else if ("pin_top".equals(act) && !key.isEmpty()) {
            SoulEngine.moveAnyItemToBar(key, "top");
            updateBar();
            Toast.makeText(this, L10n.tr("pin_top_bar") + " ✓", Toast.LENGTH_SHORT).show();
        } else if ("pin_bottom".equals(act) && !key.isEmpty()) {
            SoulEngine.moveAnyItemToBar(key, "bottom");
            rebuildDockLayout();
            Toast.makeText(this, L10n.tr("pin_bottom_bar") + " ✓", Toast.LENGTH_SHORT).show();
        } else if ("toggle_hide".equals(act) && !key.isEmpty()) {
            SoulEngine.toggleHiddenMenuItem(key);
            showMenu();
        } else if ("quick_run".equals(act) && it.act != null) {
            dismissSheet();
            it.act.run();
        } else {
            menuItemActionPickerDialog(it);
        }
    }

    private void menuItemActionPickerDialog(final Item it) {
        final String key = it.key == null ? "settings" : it.key;
        LinearLayout l = dialogList();
        addRow(l, rowX("⇄ " + L10n.tr("move_up") + " / Drag", L10n.tr("long_press_drag_hint"), "↑", Theme.ACCENT, v -> {
            draggingMenuKey = key;
            dismissSheet();
            showMenu();
        }, null));
        addRow(l, rowX(L10n.tr("pin_top_bar"), SoulEngine.topBarItems.contains(key) ? "Remove" : "Pin Top", "▲", Theme.SUCCESS, v -> {
            SoulEngine.toggleTopBarItem(key);
            updateBar();
            dismissSheet();
        }, null));
        addRow(l, rowX(L10n.tr("pin_bottom_bar"), SoulEngine.toolbarButtons.contains(key) ? "Remove" : "Pin Bottom", "▼", Theme.ACCENT, v -> {
            SoulEngine.toggleToolbarButton(key);
            rebuildDockLayout();
            dismissSheet();
        }, null));
        addRow(l, rowX(L10n.tr("section_settings"), key, "⚙", Theme.TEXT, v -> {
            dismissSheet();
            openSectionSettings(key);
        }, null));
        if (SoulEngine.menuOrder.contains(key)) {
            addRow(l, rowX(SoulEngine.hiddenMenuItems.contains(key) ? "Show in Menu" : "Hide from Menu", key, "👁", Theme.WARN, v -> {
                SoulEngine.toggleHiddenMenuItem(key);
                dismissSheet();
                showMenu();
            }, null));
        }
        LinearLayout body = Theme.sheet(this);
        addSafely(body, Theme.header(this, it.title, it.icon, v -> dismissSheet()));
        addSafely(body, scroll(l));
        cardDialog(body);
    }

    private void showSheet(String title, int titleIcon, java.util.ArrayList<Item> items,
                           java.util.ArrayList<Item> footer) {
        showSheetStyled(title, titleIcon, items, footer, false);
    }

    private void showSheetStyled(String title, int titleIcon, java.util.ArrayList<Item> items,
                                 java.util.ArrayList<Item> footer, boolean isMainMenu) {
        dismissSheet();
        LinearLayout body = Theme.sheet(this);
        if (isMainMenu) {
            addSafely(body, Theme.headerWithAction(this, title, titleIcon,
                    L10n.tr("customize_short"), v -> { dismissSheet(); soulCustomizerDialog(); },
                    v -> dismissSheet()));
        } else {
            addSafely(body, Theme.header(this, title, titleIcon, v -> dismissSheet()));
        }

        if (isMainMenu && !draggingMenuKey.isEmpty()) {
            LinearLayout dragBar = new LinearLayout(this);
            dragBar.setOrientation(LinearLayout.HORIZONTAL);
            dragBar.setGravity(Gravity.CENTER_VERTICAL);
            dragBar.setBackground(Theme.card(Theme.ACCENT_SOFT, Theme.ACCENT, 12, this));
            Theme.pad(dragBar, dp(10), dp(6), dp(8), dp(6));
            TextView dt = Theme.text(this, "⇄ Moving: " + labelForSoulKey(draggingMenuKey) + " (tap target)", Theme.ACCENT, 11f);
            addSafely(dragBar, dt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            addSafely(dragBar, Theme.chip(this, "▲ Top", Color.WHITE, Theme.ACCENT, v -> {
                SoulEngine.moveAnyItemToBar(draggingMenuKey, "top");
                draggingMenuKey = "";
                updateBar();
                showMenu();
            }));
            addSafely(dragBar, Theme.chip(this, "▼ Bot", Color.WHITE, Theme.SUCCESS, v -> {
                SoulEngine.moveAnyItemToBar(draggingMenuKey, "bottom");
                draggingMenuKey = "";
                rebuildDockLayout();
                showMenu();
            }));
            addSafely(dragBar, Theme.chip(this, "✕", Theme.MUTED, Theme.SURFACE2, v -> {
                draggingMenuKey = "";
                showMenu();
            }));
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            dlp.setMargins(dp(4), 0, dp(4), dp(6));
            addSafely(body, dragBar, dlp);
        }

        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);

        String layout = SoulEngine.menuLayout;
        int accent = Theme.parseColorSafe(SoulEngine.menuAccentColor, Theme.ACCENT);
        float shapeR = Theme.menuRadiusForShape(SoulEngine.menuItemShape);

        if (isMainMenu && ("grid".equals(layout) || "radial".equals(layout))) {
            addTilesStyled(list, items, accent, shapeR, SoulEngine.menuItemSize, "card");
        } else if ("grid".equals(layout) || "radial".equals(layout)) {
            int cols = Math.max(1, Math.min(5, SoulEngine.menuColumns));
            for (int i = 0; i < items.size(); i += cols) {
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                for (int c = 0; c < cols; c++) {
                    int idx = i + c;
                    LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                    clp.setMargins(dp(3), dp(3), dp(3), dp(3));
                    if (idx < items.size()) {
                        final Item it = items.get(idx);
                        TextView cell = Theme.actionBtn(this, it.title + " ⚙", Theme.SURFACE2, Theme.TEXT, v -> {
                            dismissSheet();
                            if (it.act != null) it.act.run();
                        });
                        cell.setBackground(Theme.pressable(Theme.card(Theme.SURFACE2, Theme.BORDER_SUBTLE, shapeR, this)));
                        cell.setOnLongClickListener(v -> {
                            handleMenuItemLongPress(it);
                            return true;
                        });
                        cell.setTextSize("radial".equals(layout) ? 10.5f : 11f);
                        cell.setPadding(dp(6), dp(10), dp(6), dp(10));
                        addSafely(row, cell, clp);
                    } else {
                        addSafely(row, new View(this), clp);
                    }
                }
                addSafely(list, row);
            }
        } else if ("compact".equals(layout)) {
            for (final Item it : items) {
                LinearLayout r = rowX(it.title, it.sub == null ? "" : it.sub, "⚙", accent, v -> {
                    dismissSheet();
                    if (it.act != null) it.act.run();
                }, v -> {
                    dismissSheet();
                    openSectionSettings(it.key);
                });
                r.setOnLongClickListener(v -> {
                    handleMenuItemLongPress(it);
                    return true;
                });
                addRow(list, r);
            }
        } else {
            addTilesStyled(list, items, accent, shapeR, SoulEngine.menuItemSize,
                    isMainMenu ? SoulEngine.menuItemDisplayType : "list");
        }

        addSafely(sv, list);
        addSafely(body, sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        if (footer != null && !footer.isEmpty()) {
            addSafely(body, Theme.rule(this));
            addTiles(body, footer);
        }
        sheetDlg = new AlertDialog.Builder(this).setView(body).create();
        sheetDlg.show();
        if (sheetDlg.getWindow() != null) {
            sheetDlg.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
            boolean side = "sidebar".equals(layout);
            if (side) sheetDlg.getWindow().setGravity(L10n.fa() ? Gravity.RIGHT : Gravity.LEFT);
            sheetDlg.getWindow().setLayout(
                    (int) (getResources().getDisplayMetrics().widthPixels * (side ? 0.78 : 0.94)),
                    side ? ViewGroup.LayoutParams.MATCH_PARENT : ViewGroup.LayoutParams.WRAP_CONTENT);
        }
    }

    private void soulAddMenuRow(java.util.ArrayList<Item> items, String key, Tab t) {
        if ("soulCustomizer".equals(key)) {
            items.add(new Item(R.drawable.ic_palette, L10n.tr("soul_customizer"), L10n.tr("soul_sub"), this::soulCustomizerDialog).withKey("soulCustomizer"));
        } else if ("stealthEngine".equals(key)) {
            items.add(new Item(R.drawable.ic_shield, L10n.tr("stealth_engine"), L10n.tr("stealth_sub"), this::stealthDialog).withKey("stealthEngine").withToggle(StealthEngine.hideWebdriver));
        } else if ("telegramNative".equals(key)) {
            items.add(new Item(R.drawable.ic_telegram, L10n.tr("tg_native"),
                    (TelegramHub.ghostMode ? "👻 Ghost · " : "") + (TelegramHub.tgFullscreen ? "⛶ Fullscreen · " : "") + TelegramHub.preferredMode.toUpperCase(java.util.Locale.US),
                    () -> setMode("telegram")).withKey("telegramNative").withToggle("telegram".equals(App.mode)));
        } else if ("instagramLite".equals(key)) {
            items.add(new Item(R.drawable.ic_instagram, L10n.tr("ig_lite"),
                    (App.instaGhostMode ? "👻 Ghost · " : "") + App.instaVideoQuality + " · " + (App.instaFullscreen ? "⛶ Fullscreen" : L10n.tr("ig_sub")),
                    () -> setMode("instagram")).withKey("instagramLite").withToggle("instagram".equals(App.mode)));
        } else if ("macrosVault".equals(key)) {
            items.add(new Item(R.drawable.ic_plug, L10n.tr("macros_vault"), ProTools.macros.size() + " macros · " + ProTools.sessions.size() + " sessions", () -> macrosVaultDialog("macros")).withKey("macrosVault"));
        } else if ("elementPicker".equals(key)) {
            items.add(new Item(R.drawable.ic_target, L10n.tr("element_picker"), elementPickerActive ? L10n.tr("turn_off") : L10n.tr("pick_hint"), this::startElementPicker).withKey("elementPicker").withToggle(elementPickerActive));
        } else if ("recipes".equals(key)) {
            items.add(new Item(R.drawable.ic_database, L10n.tr("site_recipes"), ProTools.recipes.size() + " APIs", () -> recipesAndCliDialog("recipes")).withKey("recipes"));
        } else if ("xhrCapture".equals(key)) {
            items.add(new Item(R.drawable.ic_network, L10n.tr("xhr_capture"), (App.netCapOn ? "ON · " : "OFF · ") + App.xhrCaptures.size() + " reqs", () -> recipesAndCliDialog("xhr")).withKey("xhrCapture").withToggle(App.netCapOn));
        } else if ("splitPresets".equals(key)) {
            items.add(new Item(R.drawable.ic_split, L10n.tr("split_presets"), ProTools.splitPresets.size() + " pairs", () -> splitPresetsAndAiDialog("presets")).withKey("splitPresets"));
        } else if ("aiAsk".equals(key)) {
            items.add(new Item(R.drawable.ic_sparkles, L10n.tr("ask_ai"), L10n.tr("prompt_snippets"), () -> splitPresetsAndAiDialog("ai")).withKey("aiAsk"));
        } else if ("superHub".equals(key)) {
            items.add(new Item(R.drawable.ic_layers, L10n.tr("super_hub"), L10n.tr("super_hub_sub"), () -> superAppTabDialog("notes")).withKey("superHub"));
        } else if ("mediaSniffer".equals(key)) {
            items.add(new Item(R.drawable.ic_film, L10n.tr("media_sniffer"), App.detectedMedia.size() + " · " + L10n.tr("media_sniffer_sub"), this::mediaSnifferDialog).withKey("mediaSniffer"));
        } else if ("bookmarks".equals(key)) {
            items.add(new Item(R.drawable.ic_star, L10n.tr("bookmarks"), null, this::bookmarksDialog).withKey("bookmarks"));
        } else if ("history".equals(key)) {
            items.add(new Item(R.drawable.ic_history, L10n.tr("history"), null, this::historyDialog).withKey("history"));
        } else if ("downloads".equals(key)) {
            items.add(new Item(R.drawable.ic_download, L10n.tr("downloads"), TransferEngine.defaultThreads + "x Turbo · EXIF " + (TransferEngine.stripExif ? "ON" : "OFF"), this::downloadsDialog).withKey("downloads"));
        } else if ("readerMode".equals(key)) {
            boolean rOn = t != null && t.reader;
            items.add(new Item(R.drawable.ic_book, L10n.tr("read_mode"), rOn ? L10n.tr("turn_off") : L10n.tr("read_mode_sub"), this::toggleReadMode).withKey("readerMode").withToggle(rOn));
        } else if ("darkPage".equals(key)) {
            boolean dOn = t != null && t.dark;
            items.add(new Item(R.drawable.ic_moon, L10n.tr("dark_page"), dOn ? L10n.tr("state_on") : L10n.tr("state_off"),
                    () -> { if (t != null) { t.dark = !t.dark; Store.saveTabs(); if (t.wv != null) { t.wv.evaluateJavascript("TW.setDark(" + t.dark + ")", null); String sjs = SoulEngine.buildStylingJs(t.dark); if (!sjs.isEmpty()) t.wv.evaluateJavascript(sjs, null); } updateActiveModesBanner(); } }).withKey("darkPage").withToggle(dOn));
        } else if ("desktopSite".equals(key)) {
            boolean deskOn = t != null && t.desktop;
            items.add(new Item(R.drawable.ic_desktop, L10n.tr("desktop_site"), deskOn ? L10n.tr("state_on") : L10n.tr("state_off"),
                    () -> { if (t != null) { t.desktop = !t.desktop; if (t.wv != null) { t.wv.getSettings().setUserAgentString(buildUa(baseUa, t.desktop)); t.wv.reload(); } Store.saveTabs(); updateActiveModesBanner(); } }).withKey("desktopSite").withToggle(deskOn));
        } else if ("customCssJs".equals(key)) {
            items.add(new Item(R.drawable.ic_code, L10n.tr("custom_injection"), L10n.tr("custom_injection_sub"), this::customInjectionDialog).withKey("customCssJs"));
        } else if ("siteShield".equals(key)) {
            items.add(new Item(R.drawable.ic_shield, L10n.tr("site_info"), App.blockedTotal + " " + L10n.tr("blocked_count"), this::siteInfoDialog).withKey("siteShield"));
        } else if ("elementBlocker".equals(key)) {
            items.add(new Item(R.drawable.ic_eyeoff, L10n.tr("element_blocker"), SoulEngine.blockedSelectors.size() + " rules", this::elementBlockerDialog).withKey("elementBlocker"));
        } else if ("cleanCopy".equals(key)) {
            items.add(new Item(R.drawable.ic_copy, L10n.tr("clean_copy_url"), null, this::copyUrl).withKey("cleanCopy"));
        } else if ("userscripts".equals(key)) {
            items.add(new Item(R.drawable.ic_code, L10n.tr("userscripts"), App.userScripts.size() + " scripts", this::userscriptsDialog).withKey("userscripts"));
        } else if ("tts".equals(key)) {
            items.add(new Item(R.drawable.ic_tts, L10n.tr("read_aloud"), ttsActive ? L10n.tr("turn_off") : L10n.tr("read_aloud_sub"), this::toggleTtsReadAloud).withKey("tts").withToggle(ttsActive));
        } else if ("perf".equals(key)) {
            items.add(new Item(R.drawable.ic_speed, L10n.tr("perf_diag"), App.lastPageLoadMs + "ms", this::perfDiagnosticsDialog).withKey("perf"));
        }
    }

    private void showMenu() {
        java.util.ArrayList<Item> items = new java.util.ArrayList<>();
        if (!"split".equals(App.mode)) {
            final Tab t = App.activeTab();
            for (String key : SoulEngine.menuOrder) {
                if (!SoulEngine.hiddenMenuItems.contains(key)) soulAddMenuRow(items, key, t);
            }
            items.add(new Item(R.drawable.ic_sparkles, L10n.tr("ai_hub"), L10n.tr("ai_hub_sub"), this::openAiHub).withKey("aiAsk"));
            items.add(new Item(R.drawable.ic_plus, L10n.tr("add_custom_ai"), null, this::addCustomAiDialog).withKey("aiAsk"));
            items.add(new Item(R.drawable.ic_plus, L10n.tr("new_tab"), null, () -> { setMode("browser"); newTab("", false); }).withKey("tabs"));
            items.add(new Item(R.drawable.ic_eyeoff, L10n.tr("new_incognito"), L10n.tr("incognito_note"), () -> { setMode("browser"); newTab("", true); }).withKey("stealthEngine"));
            items.add(new Item(R.drawable.ic_tabs, L10n.tr("tabs"), String.valueOf(App.tabs.size()), this::tabSwitcher).withKey("tabs"));
            items.add(new Item(R.drawable.ic_search, L10n.tr("find_page"), null, this::findDialog).withKey("readerMode"));
            items.add(new Item(R.drawable.ic_autoscroll, L10n.tr("auto_scroll"), autoScrollActive ? L10n.tr("turn_off") : L10n.tr("state_off"), () -> toggleAutoScroll(2)).withKey("autoScroll").withToggle(autoScrollActive));
            items.add(new Item(R.drawable.ic_pdf, L10n.tr("save_pdf"), null, this::savePageAsPdf).withKey("downloads"));
            items.add(new Item(R.drawable.ic_datasaver, L10n.tr("save_offline"), null, this::saveOfflineArchive).withKey("downloads"));
            items.add(new Item(R.drawable.ic_window, L10n.tr("pip_mode"), null, this::enterPipMode).withKey("mediaSniffer"));
            items.add(new Item(R.drawable.ic_bookmark, t != null && isBookmarked(t.url) ? L10n.tr("unbookmark_page") : L10n.tr("bookmark_page"), null, this::bookmarkCurrent).withKey("bookmarks"));
            items.add(new Item(R.drawable.ic_share, L10n.tr("share"), null, this::sharePage).withKey("siteShield"));
            items.add(new Item(R.drawable.ic_textsize, L10n.tr("text_size"), App.textZoom + "%", this::textSizeDialog).withKey("readerMode"));
            items.add(new Item(R.drawable.ic_translate, L10n.tr("translate_page"), Translate.label(App.translateLang), this::translateDialog).withKey("translate"));
            items.add(new Item(R.drawable.ic_globe, L10n.tr("default_browser"), L10n.tr("default_browser_sub"), this::openDefaultBrowserSettings).withKey("settings"));
            items.add(new Item(R.drawable.ic_sliders, L10n.tr("settings"), null, this::settingsDialog).withKey("settings"));
            items.add(new Item(R.drawable.ic_split, L10n.tr("to_split"), null, () -> setMode("split")).withKey("splitPresets"));
            items.add(new Item(R.drawable.ic_plug, L10n.tr("a11y"), AgentA11y.ready() ? L10n.tr("state_on") : L10n.tr("state_off"), this::openA11y).withKey("stealthEngine").withToggle(AgentA11y.ready()));
            items.add(new Item(R.drawable.ic_key, L10n.tr("agent_connect"), ":" + App.port + (App.bridgePaired ? " ✓" : ""), this::agentConnectDialog).withKey("agentConnect").withToggle(App.bridgePaired));
            items.add(new Item(R.drawable.ic_info, L10n.tr("bridge_info"), null, this::bridgeInfo).withKey("agentConnect"));
            items.add(new Item(R.drawable.ic_power, L10n.tr(App.bridgeEnabled ? "bridge_off" : "bridge_on"),
                    L10n.tr("bridge_switch_sub"), this::toggleBridge).withKey("agentConnect").withToggle(App.bridgeEnabled));
            items.add(new Item(R.drawable.ic_notification, L10n.tr(App.bgBridge ? "bg_off" : "bg_on"),
                    L10n.tr("bg_sub"), this::toggleBgBridge).withKey("agentConnect").withToggle(App.bgBridge));
        } else {
            items.add(new Item(R.drawable.ic_palette, L10n.tr("soul_customizer"), L10n.tr("soul_sub"), this::soulCustomizerDialog).withKey("soulCustomizer"));
            items.add(new Item(R.drawable.ic_shield, L10n.tr("stealth_engine"), L10n.tr("stealth_sub"), this::stealthDialog).withKey("stealthEngine").withToggle(StealthEngine.hideWebdriver));
            items.add(new Item(R.drawable.ic_telegram, L10n.tr("tg_native"), L10n.tr("tg_sub"), () -> setMode("telegram")).withKey("telegramNative"));
            items.add(new Item(R.drawable.ic_instagram, L10n.tr("ig_lite"), App.instaVideoQuality + " · " + L10n.tr("ig_sub"), () -> setMode("instagram")).withKey("instagramLite"));
            items.add(new Item(R.drawable.ic_sparkles, L10n.tr("ai_hub"), L10n.tr("ai_hub_sub"), this::openAiHub).withKey("aiAsk"));
            items.add(new Item(R.drawable.ic_chart, L10n.tr("chart"), null, () -> App.top.wv.loadUrl("https://www.tradingview.com/chart/")).withKey("splitPresets"));
            items.add(new Item(R.drawable.ic_search, L10n.tr("screener"), null, () -> App.top.wv.loadUrl("https://www.tradingview.com/screener/")).withKey("splitPresets"));
            items.add(new Item(R.drawable.ic_swap, L10n.tr("swap"), null, this::swapPanes).withKey("splitPresets"));
            items.add(new Item(R.drawable.ic_layout, L10n.tr(App.single ? "layout_split" : "layout_single"), null, () -> setSingle(!App.single)).withKey("splitPresets"));
            items.add(new Item(R.drawable.ic_split, L10n.tr("split_5050"), null, () -> setSplitRatio(0.5f)).withKey("splitPresets"));
            items.add(new Item(R.drawable.ic_link, L10n.tr("bottom_url"), null, () -> promptUrl(App.bottom)).withKey("splitPresets"));
            items.add(new Item(R.drawable.ic_eyeoff, L10n.tr(App.bottom.sleeping ? "wake_bottom" : "sleep_bottom"),
                    L10n.tr("ram_note"), () -> sleepBottom(!App.bottom.sleeping)).withKey("perf").withToggle(App.bottom.sleeping));
            items.add(new Item(R.drawable.ic_shield, L10n.tr(App.blockTrackers ? "trackers_blocked" : "trackers_allowed"), null,
                    () -> { App.blockTrackers = !App.blockTrackers; Store.saveSettings(); reloadPanes(); }).withKey("siteShield").withToggle(App.blockTrackers));
            items.add(new Item(R.drawable.ic_datasaver, L10n.tr(App.blockImages ? "images_blocked" : "images_allowed"), null,
                    () -> { App.blockImages = !App.blockImages; Store.saveSettings(); reloadPanes(); }).withKey("perf").withToggle(App.blockImages));
            items.add(new Item(R.drawable.ic_desktop, L10n.tr("desktop_site"),
                    (App.top.desktop && (App.bottom == null || App.bottom.desktop)) ? L10n.tr("state_on") : L10n.tr("state_off"),
                    () -> { boolean dv = !App.top.desktop; App.top.desktop = dv; App.bottom.desktop = dv; applyDesktop(App.top); applyDesktop(App.bottom); }).withKey("desktopSite").withToggle(App.top.desktop));
            items.add(new Item(R.drawable.ic_code, L10n.tr("custom_injection"), L10n.tr("custom_injection_sub"), this::customInjectionDialog).withKey("customCssJs"));
            items.add(new Item(R.drawable.ic_star, L10n.tr("bookmarks"), null, this::bookmarksDialog).withKey("bookmarks"));
            items.add(new Item(R.drawable.ic_history, L10n.tr("history"), null, this::historyDialog).withKey("history"));
            items.add(new Item(R.drawable.ic_download, L10n.tr("downloads"), TransferEngine.defaultThreads + "x Turbo", this::downloadsDialog).withKey("downloads"));
            items.add(new Item(R.drawable.ic_sliders, L10n.tr("settings"), null, this::settingsDialog).withKey("settings"));
            items.add(new Item(R.drawable.ic_globe, L10n.tr("to_browser"), null, () -> setMode("browser")).withKey("tabs"));
            items.add(new Item(R.drawable.ic_plug, L10n.tr("a11y"), AgentA11y.ready() ? L10n.tr("state_on") : L10n.tr("state_off"), this::openA11y).withKey("stealthEngine").withToggle(AgentA11y.ready()));
            items.add(new Item(R.drawable.ic_key, L10n.tr("agent_connect"), ":" + App.port, this::agentConnectDialog).withKey("agentConnect").withToggle(App.bridgePaired));
            items.add(new Item(R.drawable.ic_info, L10n.tr("bridge_info"), null, this::bridgeInfo).withKey("agentConnect"));
            items.add(new Item(R.drawable.ic_power, L10n.tr(App.bridgeEnabled ? "bridge_off" : "bridge_on"),
                    L10n.tr("bridge_switch_sub"), this::toggleBridge).withKey("agentConnect").withToggle(App.bridgeEnabled));
            items.add(new Item(R.drawable.ic_notification, L10n.tr(App.bgBridge ? "bg_off" : "bg_on"),
                    L10n.tr("bg_sub"), this::toggleBgBridge).withKey("agentConnect").withToggle(App.bgBridge));
        }
        showSheetStyled(L10n.tr("menu"), R.drawable.ic_menu, items, null, true);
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
        addSafely(body, Theme.header(this, L10n.tr("agent_connect"), R.drawable.ic_bolt, v -> dismissSheet()));
        TextView expl = Theme.text(this,
                App.bridgePaired ? L10n.tr("paired_active") : L10n.tr("pair_explain"),
                App.bridgePaired ? Theme.SUCCESS : Theme.MUTED, 12f);
        Theme.pad(expl, dp(12), 0, dp(12), dp(8));
        addSafely(body, expl);

        addSafely(body, Theme.section(this, L10n.tr("agent_scope")));
        LinearLayout scopeRow = new LinearLayout(this);
        scopeRow.setOrientation(LinearLayout.HORIZONTAL);
        Theme.pad(scopeRow, dp(6), 0, dp(6), dp(8));
        String[][] scopes = new String[][]{
            { "full", L10n.tr("scope_full") },
            { "standard", L10n.tr("scope_standard") },
            { "readonly", L10n.tr("scope_readonly") }
        };
        for (final String[] sc : scopes) {
            boolean act = sc[0].equals(App.agentScope);
            TextView sb = Theme.actionBtn(this, sc[1], act ? Theme.ACCENT : Theme.SURFACE2,
                    act ? Color.WHITE : Theme.MUTED, v -> {
                        App.agentScope = sc[0];
                        Store.saveSettings();
                        agentConnectDialog();
                    });
            sb.setTextSize(11f);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            slp.rightMargin = dp(4);
            addSafely(scopeRow, sb, slp);
        }
        addSafely(body, scopeRow);

        TextView tok = Theme.text(this, "port: " + App.port + "  ·  token: " + App.bridgeToken, Theme.ACCENT, 11f);
        tok.setTypeface(android.graphics.Typeface.MONOSPACE);
        tok.setTextIsSelectable(true);
        Theme.pad(tok, dp(12), dp(6), dp(12), dp(10));
        tok.setBackground(Theme.card(Theme.SURFACE2, Theme.BORDER, 10, this));
        addSafely(body, tok);
        TextView cmd = Theme.text(this, "curl -s http://127.0.0.1:" + App.port + "/pair", Theme.TEXT, 10.5f);
        cmd.setTypeface(android.graphics.Typeface.MONOSPACE);
        cmd.setTextIsSelectable(true);
        Theme.pad(cmd, dp(12), dp(8), dp(12), dp(8));
        addSafely(body, cmd);
        addSafely(body, Theme.rule(this));

        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        Theme.pad(btnRow, dp(4), dp(8), dp(4), dp(2));
        TextView cp = Theme.actionBtn(this, L10n.tr("rotate_token"), Theme.SURFACE2, Theme.DANGER, v -> {
            App.rotateBridgeTokens();
            Toast.makeText(this, L10n.tr("tokens_rotated"), Toast.LENGTH_SHORT).show();
            agentConnectDialog();
        });
        TextView cpMcp = Theme.actionBtn(this, L10n.tr("paired_perm"), Theme.ACCENT, Color.WHITE, v -> {
            App.markPairedPermanent();
            try {
                org.json.JSONObject srv = new JSONObject()
                        .put("type", "http")
                        .put("url", "http://127.0.0.1:" + App.port + "/mcp")
                        .put("headers", new JSONObject()
                                .put("X-TV-Token", App.bridgeToken)
                                .put("X-TV-Eval-Token", App.evalToken));
                JSONObject rootCfg = new JSONObject()
                        .put("mcpServers", new JSONObject().put("tv-agent", srv));
                ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                cm.setPrimaryClip(ClipData.newPlainText("tv-mcp-config", rootCfg.toString(2)));
                Toast.makeText(this, L10n.tr("paired_done") + App.port, Toast.LENGTH_SHORT).show();
            } catch (Exception ignored) { }
            dismissSheet();
        });
        LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp1.rightMargin = dp(6);
        addSafely(btnRow, cp, lp1);
        addSafely(btnRow, cpMcp, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.5f));
        addSafely(body, btnRow);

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
        addSafely(body, Theme.header(this, L10n.tr("translate_page"), R.drawable.ic_globe, v -> dismissSheet()));
        addSafely(body, scroll(l));
        addSafely(body, Theme.rule(this));
        addRow(l, rowX(L10n.tr("translate_original"), L10n.tr("translate_original_sub"), "\u21ba", Theme.MUTED,
                v -> { dismissSheet(); showOriginal(); }, null));
        addRow(l, rowX(L10n.tr("translate_inline"), L10n.tr("translate_inline_sub"), "\u2248", Theme.SUCCESS,
                v -> { dismissSheet(); translateInline(); }, null));
        addSafely(body, footer(L10n.tr("translate_as_text"), () -> { dismissSheet(); translateSelection(); },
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
            Toast.makeText(this, L10n.tr("translate_google_guard"), Toast.LENGTH_LONG).show();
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

    /** Opens the native integrated AI Hub view directly inside TV Agent. */
    private void openAiHub() {
        setMode("aihub");
    }

    /** Renders the Native AI Hub UI (catalog + search + filters + manual custom AI/site + cloud sync). */
    private void renderAiHubScreen() {
        aiHubBox.removeAllViews();
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setBackgroundColor(Theme.BG);
        Theme.pad(wrap, dp(12), dp(6), dp(12), dp(8));

        // Top action row: Search input + Add Custom Site + Sync
        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);
        final EditText search = new EditText(this);
        search.setSingleLine(true);
        search.setText(aiSearchQuery);
        search.setHint(L10n.tr("ai_search_hint"));
        search.setTextColor(Theme.TEXT);
        search.setHintTextColor(Theme.MUTED);
        search.setTextSize(13f);
        search.setBackground(Theme.card(Theme.SURFACE2, Theme.BORDER_SUBTLE, 18, this));
        Theme.pad(search, dp(14), dp(10), dp(14), dp(10));
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable s) {
                aiSearchQuery = s.toString();
                renderAiListInto((LinearLayout) aiHubBox.findViewWithTag("aiList"));
            }
        });
        addSafely(topRow, search, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        ImageView filterBtn = Theme.iconBtn(this, R.drawable.ic_sliders, L10n.tr("settings"), v -> {
            aiFiltersOpen = !aiFiltersOpen;
            renderAiHubScreen();
        });
        if (aiFiltersOpen) filterBtn.setColorFilter(Theme.ACCENT);
        addSafely(topRow, filterBtn);

        ImageView syncBtn = Theme.iconBtn(this, R.drawable.ic_reload, L10n.tr("ai_sync"), v -> {
            Toast.makeText(this, L10n.tr("ai_sync") + "…", Toast.LENGTH_SHORT).show();
            AiHub.syncFromCloud(this, (updated, total, err) -> {
                if (err != null) Toast.makeText(this, err, Toast.LENGTH_SHORT).show();
                else Toast.makeText(this, (updated ? L10n.tr("ai_sync_done") : L10n.tr("ai_sync_same")) + " (" + total + ")", Toast.LENGTH_SHORT).show();
                renderAiHubScreen();
            });
        });
        addSafely(topRow, syncBtn);
        addSafely(wrap, topRow);

        if (aiFiltersOpen) {
            TextView addBtn = Theme.actionBtn(this, L10n.tr("add_custom_ai"), Theme.ACCENT, Color.WHITE, v -> addCustomAiDialog());
            LinearLayout.LayoutParams abLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            abLp.topMargin = dp(8);
            abLp.bottomMargin = dp(8);
            addSafely(wrap, addBtn, abLp);

            android.widget.HorizontalScrollView hsv = new android.widget.HorizontalScrollView(this);
            hsv.setHorizontalScrollBarEnabled(false);
            LinearLayout chips = new LinearLayout(this);
            chips.setOrientation(LinearLayout.HORIZONTAL);
            String[][] filters = new String[][]{
                { "all", L10n.tr("ai_all") },
                { "favs", L10n.tr("ai_favs") },
                { "custom", L10n.tr("ai_custom") },
                { "free", L10n.tr("ai_free") },
                { "nologin", L10n.tr("ai_nologin") },
                { "chatbot", "Chatbot" },
                { "research assistant", "Research" },
                { "writing helper", "Writing" },
                { "image generator", "Image" },
                { "translator", "Translator" }
            };
            for (final String[] f : filters) {
                boolean act = f[0].equals(aiFilterMode);
                TextView b = Theme.text(this, f[1], act ? Color.WHITE : Theme.MUTED, 11.5f);
                b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
                b.setSingleLine(true);
                b.setClickable(true);
                Theme.pad(b, dp(10), dp(6), dp(10), dp(6));
                b.setBackground(Theme.pressable(Theme.card(act ? Theme.ACCENT : Theme.SURFACE2, Theme.BORDER_SUBTLE, 14, this)));
                Theme.springTouch(b);
                b.setOnClickListener(v -> { aiFilterMode = f[0]; renderAiHubScreen(); });
                LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                flp.rightMargin = dp(6);
                addSafely(chips, b, flp);
            }
            addSafely(hsv, chips);
            addSafely(wrap, hsv);
        }

        ScrollView sv = new ScrollView(this);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setTag("aiList");
        Theme.pad(list, 0, dp(8), 0, dp(12));
        renderAiListInto(list);
        addSafely(sv, list);
        addSafely(wrap, sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        addSafely(aiHubBox, wrap, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private void renderAiListInto(LinearLayout list) {
        if (list == null) return;
        list.removeAllViews();
        java.util.List<AiHub.Service> services = AiHub.filter(aiSearchQuery, aiFilterMode);
        if (services.isEmpty()) {
            addRow(list, row(L10n.tr("no_bookmarks"), L10n.tr("add_custom_ai"), v -> addCustomAiDialog()));
            return;
        }
        for (final AiHub.Service s : services) {
            boolean fav = AiHub.isFavorite(s.name);
            String meta = s.category + " · " + s.pricing + " · " + (s.loginRequired ? "Login" : "No login");
            LinearLayout card = rowX(
                    (fav ? "★ " : "") + s.name,
                    meta,
                    s.name.isEmpty() ? "A" : s.name.substring(0, 1),
                    s.accentColor,
                    v -> openAiService(s, false),
                    null);
            card.setOnLongClickListener(v -> { aiServiceActions(s); return true; });
            ImageView more = Theme.iconBtn(this, R.drawable.ic_sliders, L10n.tr("menu"), v -> aiServiceActions(s));
            addSafely(card, more);
            addRow(list, card);
        }
    }

    private void openAiService(AiHub.Service s, boolean inSplitBottom) {
        if (inSplitBottom) {
            setMode("split");
            setSingle(false);
            App.bottom.lastUrl = s.url;
            App.prefs.edit().putString("bottomUrl", s.url).apply();
            if (App.bottom.wv != null) { App.bottom.sleeping = false; App.bottom.wv.loadUrl(s.url); }
            updateBar();
            return;
        }
        setMode("browser");
        synchronized (App.tabs) {
            for (Tab t : App.tabs) {
                if (s.name.equals(t.aiServiceName)) {
                    activateTab(t.id);
                    return;
                }
            }
        }
        Tab nt = newTab(s.url, false);
        if (nt != null) {
            nt.aiServiceName = s.name;
            nt.title = s.name;
            Store.saveTabs();
        }
    }

    private void aiServiceActions(final AiHub.Service s) {
        ArrayList<Item> items = new ArrayList<>();
        items.add(new Item(R.drawable.ic_globe, L10n.tr("ai_open_tab"), s.url, () -> openAiService(s, false)));
        items.add(new Item(R.drawable.ic_layout, L10n.tr("ai_open_split"), null, () -> openAiService(s, true)));
        items.add(new Item(R.drawable.ic_star, L10n.tr("ai_fav_toggle"), AiHub.isFavorite(s.name) ? L10n.tr("state_on") : L10n.tr("state_off"), () -> {
            AiHub.toggleFavorite(s.name);
            if ("aihub".equals(App.mode)) renderAiHubScreen();
        }));
        items.add(new Item(R.drawable.ic_back, L10n.tr("ai_move_up"), null, () -> {
            AiHub.moveOrder(s.name, -1);
            if ("aihub".equals(App.mode)) renderAiHubScreen();
        }));
        items.add(new Item(R.drawable.ic_forward, L10n.tr("ai_move_down"), null, () -> {
            AiHub.moveOrder(s.name, 1);
            if ("aihub".equals(App.mode)) renderAiHubScreen();
        }));
        if (s.custom) {
            items.add(new Item(R.drawable.ic_trash, L10n.tr("delete"), null, () -> {
                AiHub.deleteCustom(s.id);
                Toast.makeText(this, L10n.tr("custom_ai_deleted"), Toast.LENGTH_SHORT).show();
                if ("aihub".equals(App.mode)) renderAiHubScreen();
            }));
        }
        showSheet(s.name, R.drawable.ic_bolt, items, null);
    }

    private void addCustomAiDialog() {
        LinearLayout l = dialogList();
        final EditText nameInp = field("", L10n.tr("custom_ai_name"), false);
        final EditText urlInp = field("", L10n.tr("custom_ai_url"), false);
        final EditText catInp = field("custom", L10n.tr("custom_ai_cat"), false);
        addSafely(l, nameInp);
        addSafely(l, urlInp);
        addSafely(l, catInp);
        LinearLayout body = Theme.sheet(this);
        addSafely(body, Theme.header(this, L10n.tr("custom_ai_title"), R.drawable.ic_plus, v -> dismissSheet()));
        addSafely(body, l);
        addSafely(body, Theme.rule(this));
        addSafely(body, footer(L10n.tr("add"), () -> {
            String n = nameInp.getText().toString().trim();
            String u = urlInp.getText().toString().trim();
            String c = catInp.getText().toString().trim();
            if (u.isEmpty()) return;
            AiHub.Service created = AiHub.addCustom(n, u, c, 0);
            Toast.makeText(this, L10n.tr("custom_ai_saved"), Toast.LENGTH_SHORT).show();
            dismissSheet();
            if ("aihub".equals(App.mode)) renderAiHubScreen();
            else openAiService(created, false);
        }, L10n.tr("cancel"), null),
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        cardDialog(body);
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

    /** Toggles the reading mode on the active pane cleanly (ON <-> OFF). */
    private void toggleReadMode() {
        final WebView w = activeWebView();
        if (w == null) { Toast.makeText(this, L10n.tr("no_page"), Toast.LENGTH_SHORT).show(); return; }
        final Tab t = "browser".equals(App.mode) ? App.activeTab() : null;
        w.evaluateJavascript("(function(){try{return !!document.getElementById('__tw_reader')}catch(e){return false}})()",
            cur -> {
                boolean on = (cur != null && cur.contains("true")) || (t != null && t.reader);
                final boolean targetOn = !on;
                String js = "if(window.TW&&TW.readMode){TW.readMode(" + targetOn + ",19);}";
                w.evaluateJavascript(js, res -> {
                    if (res != null && res.contains("\"error\"")) {
                        Toast.makeText(MainActivity.this, L10n.tr("read_mode_fail"), Toast.LENGTH_SHORT).show();
                    } else {
                        if (t != null) {
                            t.reader = targetOn;
                            Store.saveTabs();
                        }
                        updateActiveModesBanner();
                        Toast.makeText(MainActivity.this, targetOn ? L10n.tr("read_mode_on") : L10n.tr("read_mode_off"), Toast.LENGTH_SHORT).show();
                    }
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
            addSafely(body, l);
            if (dlg.type.equals("prompt")) {
                final android.widget.EditText inp = new android.widget.EditText(this);
                inp.setText(dlg.defaultValue);
                inp.setHint(L10n.tr("js_dialog_input"));
                Theme.pad(inp, dp(12), dp(6), dp(12), dp(6));
                addSafely(body, inp);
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
            addSafely(body, l);
            Theme.pad(u, dp(12), dp(6), dp(12), dp(2));
            Theme.pad(p, dp(12), dp(2), dp(12), dp(6));
            addSafely(body, u);
            addSafely(body, p);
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
        addSafely(body, Theme.header(this, L10n.tr("bridge_info"), R.drawable.ic_info, v -> dismissSheet()));
        addSafely(body, scroll(l));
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
        addSafely(r, b);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView t1 = Theme.text(this, title == null ? "" : title, Theme.TEXT, 13f);
        t1.setSingleLine(true);
        t1.setEllipsize(android.text.TextUtils.TruncateAt.END);
        addSafely(col, t1);
        if (sub != null && !sub.isEmpty()) {
            TextView t2 = Theme.text(this, sub, Theme.MUTED, 10.5f);
            t2.setSingleLine(true);
            t2.setEllipsize(android.text.TextUtils.TruncateAt.END);
            addSafely(col, t2);
        }
        addSafely(r, col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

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
            addSafely(r, x);
        }
        return r;
    }

    private void addRow(LinearLayout parent, View row) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, 0, dp(6));
        addSafely(parent, row, lp);
    }

    private ScrollView scroll(View v) {
        ScrollView s = new ScrollView(this);
        addSafely(s, v);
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
            addSafely(f, a, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        if (label2 != null) {
            TextView b = Theme.actionBtn(this, label2, Theme.SURFACE2, Theme.MUTED, v -> { if (act2 != null) act2.run(); });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.leftMargin = dp(8);
            addSafely(f, b, lp);
        }
        return f;
    }

    private LinearLayout cardBody(String title, int iconRes, View.OnClickListener close, View content) {
        LinearLayout body = Theme.sheet(this);
        addSafely(body, Theme.header(this, title, iconRes, close));
        addSafely(body, scroll(content));
        return body;
    }

    private void tabSwitcher() {
        LinearLayout l = dialogList();
        ArrayList<Tab> copy;
        synchronized (App.tabs) { copy = new ArrayList<>(App.tabs); }
        Collections.sort(copy, (a, b) -> Boolean.compare(b.pinned, a.pinned));
        if (copy.isEmpty()) addRow(l, row(L10n.tr("no_tabs"), "", null));
        for (final Tab t : copy) {
            boolean active = t.id == App.activeTab;
            String title = (t.pinned ? "📌 " : "") + (t.title == null || t.title.isEmpty() ? L10n.tr("speed_title") : t.title);
            String sub = (t.incognito ? L10n.tr("incognito") + " · " : "")
                    + (!t.aiServiceName.isEmpty() ? t.aiServiceName + " · " : "")
                    + (t.url == null ? "" : t.url);
            LinearLayout r = rowX(title, sub, active ? "▶" : (t.pinned ? "📌" : "•"),
                    active ? Theme.ACCENT : Theme.MUTED,
                    v -> { setMode("browser"); activateTab(t.id); dismissSheet(); },
                    t.pinned ? null : v -> { closeTab(t.id); tabSwitcher(); });
            r.setOnLongClickListener(v -> {
                t.pinned = !t.pinned;
                Store.saveTabs();
                Toast.makeText(this, L10n.tr(t.pinned ? "pin_tab" : "unpin_tab"), Toast.LENGTH_SHORT).show();
                tabSwitcher();
                return true;
            });
            loadFaviconInto(r, t);
            addRow(l, r);
        }
        if (!App.closedTabs.isEmpty()) {
            addRow(l, rowX(L10n.tr("reopen_closed"), App.closedTabs.peek().url, "↺", Theme.SUCCESS, v -> {
                Tab old;
                synchronized (App.closedTabs) { old = App.closedTabs.isEmpty() ? null : App.closedTabs.pop(); }
                if (old != null) { setMode("browser"); newTab(old.url, false); dismissSheet(); }
            }, null));
        }
        LinearLayout body = Theme.sheet(this);
        addSafely(body, Theme.header(this, L10n.tr("tabs"), R.drawable.ic_tabs, v -> dismissSheet()));
        addSafely(body, scroll(l));
        addSafely(body, Theme.rule(this));
        addSafely(body, footer(L10n.tr("new_tab"), () -> { setMode("browser"); newTab("", false); dismissSheet(); },
                L10n.tr("new_incognito"), () -> { setMode("browser"); newTab("", true); dismissSheet(); }),
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        cardDialog(body);
    }

    private void customInjectionDialog() {
        LinearLayout l = dialogList();
        addSafely(l, Theme.section(this, "CSS"));
        final EditText cssInp = field(App.customCss, L10n.tr("custom_css_hint"), false);
        cssInp.setSingleLine(false);
        cssInp.setMinLines(3);
        addSafely(l, cssInp);
        addSafely(l, Theme.section(this, "JavaScript"));
        final EditText jsInp = field(App.customJs, L10n.tr("custom_js_hint"), false);
        jsInp.setSingleLine(false);
        jsInp.setMinLines(3);
        addSafely(l, jsInp);
        LinearLayout body = Theme.sheet(this);
        addSafely(body, Theme.header(this, L10n.tr("custom_injection"), R.drawable.ic_sliders, v -> dismissSheet()));
        addSafely(body, scroll(l));
        addSafely(body, Theme.rule(this));
        addSafely(body, footer(L10n.tr("save"), () -> {
            App.customCss = cssInp.getText().toString();
            App.customJs = jsInp.getText().toString();
            Store.saveSettings();
            WebView w = currentWeb();
            if (w != null) injectAgent(w);
            Toast.makeText(this, L10n.tr("done"), Toast.LENGTH_SHORT).show();
            dismissSheet();
        }, L10n.tr("cancel"), null),
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        cardDialog(body);
    }

    private void siteInfoDialog() {
        WebView w = currentWeb();
        String url = w != null && w.getUrl() != null ? w.getUrl() : addr.getText().toString();
        String host = "";
        try { if (url != null && !url.isEmpty()) host = Uri.parse(url).getHost(); } catch (Exception ignored) { }
        final String fHost = host == null ? "" : host;
        boolean wl = !fHost.isEmpty() && App.shieldWhitelist.contains(fHost);
        LinearLayout l = dialogList();
        addRow(l, rowX(fHost.isEmpty() ? L10n.tr("app_name") : fHost, url == null ? "" : url,
                url != null && url.startsWith("https://") ? "🔒" : "○",
                url != null && url.startsWith("https://") ? Theme.SUCCESS : Theme.WARN, null, null));
        addRow(l, rowX(L10n.tr(wl ? "shield_site_off" : "shield_site_on"),
                App.blockedTotal + " " + L10n.tr("blocked_count"), "🛡",
                wl ? Theme.WARN : Theme.SUCCESS, v -> {
                    if (!fHost.isEmpty()) {
                        if (wl) App.shieldWhitelist.remove(fHost);
                        else App.shieldWhitelist.add(fHost);
                        Store.saveSettings();
                        reloadCurrent();
                    }
                    dismissSheet();
                }, null));
        addRow(l, rowX(L10n.tr("clean_copy_url"), AiHub.cleanUrl(url), "✂", Theme.ACCENT, v -> {
            copyUrl();
            dismissSheet();
        }, null));
        LinearLayout body = Theme.sheet(this);
        addSafely(body, Theme.header(this, L10n.tr("site_info"), R.drawable.ic_shield, v -> dismissSheet()));
        addSafely(body, scroll(l));
        cardDialog(body);
    }

    private void backupRestoreDialog() {
        LinearLayout l = dialogList();
        final EditText jsonInp = field("", "JSON…", false);
        jsonInp.setSingleLine(false);
        jsonInp.setMinLines(4);
        addSafely(l, jsonInp);
        addRow(l, rowX(L10n.tr("backup_export"), "", "↑", Theme.ACCENT, v -> {
            String json = AiHub.exportBackupJson();
            ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            cm.setPrimaryClip(ClipData.newPlainText("tv-agent-backup", json));
            jsonInp.setText(json);
            Toast.makeText(this, L10n.tr("backup_copied"), Toast.LENGTH_SHORT).show();
        }, null));
        LinearLayout body = Theme.sheet(this);
        addSafely(body, Theme.header(this, L10n.tr("backup_import"), R.drawable.ic_sliders, v -> dismissSheet()));
        addSafely(body, scroll(l));
        addSafely(body, Theme.rule(this));
        addSafely(body, footer(L10n.tr("backup_import"), () -> {
            if (AiHub.importBackupJson(jsonInp.getText().toString())) {
                Theme.applyTheme(this);
                Toast.makeText(this, L10n.tr("backup_restored"), Toast.LENGTH_SHORT).show();
                dismissSheet();
                recreate();
            } else {
                Toast.makeText(this, L10n.tr("backup_invalid"), Toast.LENGTH_SHORT).show();
            }
        }, L10n.tr("close"), null),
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
        addSafely(body, Theme.header(this, L10n.tr("bookmarks"), R.drawable.ic_star, v -> dismissSheet()));
        addSafely(body, scroll(l));
        addSafely(body, Theme.rule(this));
        addSafely(body, footer(L10n.tr("bookmark_page"), this::bookmarkCurrent, L10n.tr("close"), null),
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
        addSafely(body, Theme.header(this, L10n.tr("history"), R.drawable.ic_history, v -> dismissSheet()));
        addSafely(body, scroll(l));
        addSafely(body, Theme.rule(this));
        addSafely(body, footer(L10n.tr("clear_history"), () -> {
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
        LinearLayout topTools = new LinearLayout(this);
        topTools.setOrientation(LinearLayout.HORIZONTAL);
        Theme.pad(topTools, dp(4), 0, dp(4), dp(8));
        TextView turboCfg = Theme.actionBtn(this, "⚙ Turbo (" + TransferEngine.defaultThreads + "x)", Theme.SURFACE2, Theme.ACCENT,
                v -> { dismissSheet(); transferSettingsDialog(); });
        TextView newDl = Theme.actionBtn(this, "+ URL", Theme.ACCENT, Color.WHITE, v -> {
            EditText uInp = field("", "https://...", false);
            LinearLayout b = Theme.sheet(this);
            addSafely(b, Theme.header(this, L10n.tr("turbo_dl"), R.drawable.ic_download, x -> dismissSheet()));
            addSafely(b, uInp);
            addSafely(b, footer(L10n.tr("save_media"), () -> {
                String u = uInp.getText().toString().trim();
                if (!u.isEmpty()) TransferEngine.startDownload(this, u, "", "", "", baseUa, "application/octet-stream", TransferEngine.defaultThreads);
                dismissSheet();
                downloadsDialog();
            }, L10n.tr("cancel"), null), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            cardDialog(b);
        });
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.rightMargin = dp(6);
        addSafely(topTools, turboCfg, tlp);
        addSafely(topTools, newDl, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.7f));
        addSafely(l, topTools);

        java.util.List<TransferEngine.DownloadTask> txTasks = TransferEngine.snapshotTasks();
        if (!txTasks.isEmpty()) {
            addSafely(l, Theme.section(this, "Turbo Transfers (" + txTasks.size() + ")"));
            for (final TransferEngine.DownloadTask tk : txTasks) {
                long dl = tk.downloadedBytes.get();
                int pct = tk.totalBytes > 0 ? (int) Math.min(100L, (dl * 100L) / tk.totalBytes) : ("done".equals(tk.status) ? 100 : 0);
                String sub = tk.status.toUpperCase(java.util.Locale.US) + " · " + pct + "% · " + (dl / 1024L) + "KB"
                        + (tk.speedBps > 0 ? " · " + (tk.speedBps / 1024L) + "KB/s" : "")
                        + " · " + tk.threads + "x";
                int col = "done".equals(tk.status) ? Theme.SUCCESS : ("failed".equals(tk.status) ? Theme.DANGER : ("paused".equals(tk.status) ? Theme.WARN : Theme.ACCENT));
                String actLabel = "running".equals(tk.status) ? "⏸" : ("done".equals(tk.status) ? "▶" : "↻");
                addRow(l, rowX(tk.filename, sub, actLabel, col, v -> {
                    if ("running".equals(tk.status)) {
                        TransferEngine.pause(tk.id);
                        downloadsDialog();
                    } else if ("done".equals(tk.status)) {
                        try {
                            Intent i = new Intent(Intent.ACTION_VIEW);
                            i.setDataAndType(Uri.fromFile(new java.io.File(tk.destPath)), tk.mime);
                            startActivity(i);
                        } catch (Exception e) { Toast.makeText(this, tk.destPath, Toast.LENGTH_LONG).show(); }
                    } else {
                        TransferEngine.resume(this, tk.id);
                        downloadsDialog();
                    }
                }, v -> {
                    TransferEngine.remove(tk.id);
                    downloadsDialog();
                }));
            }
        }

        addSafely(l, Theme.section(this, L10n.tr("downloads")));
        try {
            android.app.DownloadManager dm = (android.app.DownloadManager) getSystemService(DOWNLOAD_SERVICE);
            Cursor c = dm.query(new android.app.DownloadManager.Query());
            int n = 0;
            if (c != null) {
                while (c.moveToNext() && n++ < 35) {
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
            if (n == 0 && txTasks.isEmpty()) addRow(l, row(L10n.tr("no_downloads"), "", null));
        } catch (Exception e) {
            if (txTasks.isEmpty()) addRow(l, row(L10n.tr("no_downloads"), String.valueOf(e), null));
        }
        LinearLayout body = Theme.sheet(this);
        addSafely(body, Theme.header(this, L10n.tr("downloads"), R.drawable.ic_download, v -> dismissSheet()));
        addSafely(body, scroll(l));
        addSafely(body, Theme.rule(this));
        addSafely(body, footer(L10n.tr("close"), null, null, null),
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
        addSafely(l, e);
        addSafely(l, count);
        LinearLayout btns = new LinearLayout(this);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        Theme.pad(btns, dp(6), dp(2), dp(6), dp(2));
        TextView prev = Theme.actionBtn(this, L10n.tr("prev"), Theme.SURFACE2, Theme.TEXT, v -> w.findNext(false));
        TextView next = Theme.actionBtn(this, L10n.tr("next"), Theme.ACCENT, Color.WHITE, v -> w.findNext(true));
        addSafely(btns, prev, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        nl.leftMargin = dp(8);
        addSafely(btns, next, nl);
        addSafely(l, btns);
        w.setFindListener((active, total, done) ->
                count.setText(total + " " + L10n.tr("matches") + (total > 0 ? "  ·  " + (active + 1) + "/" + total : "")));
        e.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable s) { w.findAllAsync(s.toString()); }
        });
        LinearLayout body = Theme.sheet(this);
        addSafely(body, Theme.header(this, L10n.tr("find_page"), R.drawable.ic_search, v -> dismissSheet()));
        addSafely(body, l);
        addSafely(body, Theme.rule(this));
        addSafely(body, footer(L10n.tr("next"), () -> w.findNext(true), L10n.tr("close"),
                () -> { w.clearMatches(); w.setFindListener(null); }),
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        cardDialog(body);
    }

    private void textSizeDialog() {
        LinearLayout l = dialogList();
        final TextView lab = Theme.text(this, App.textZoom + L10n.tr("text_zoom_note"), Theme.TEXT, 14f);
        lab.setGravity(Gravity.CENTER);
        Theme.pad(lab, dp(12), dp(4), dp(12), dp(10));
        addSafely(l, lab);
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
        addSafely(l, sb);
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
            addSafely(presets, b, lp);
        }
        addSafely(l, presets);
        LinearLayout body = Theme.sheet(this);
        addSafely(body, Theme.header(this, L10n.tr("text_size"), R.drawable.ic_textsize, v -> dismissSheet()));
        addSafely(body, l);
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
        addSafely(r, cb);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView t1 = Theme.text(this, title, Theme.TEXT, 13f);
        t1.setSingleLine(true);
        addSafely(col, t1);
        if (sub != null && !sub.isEmpty()) {
            TextView t2 = Theme.text(this, sub, Theme.MUTED, 10.5f);
            addSafely(col, t2);
        }
        addSafely(r, col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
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
        addSafely(parent, v, lp);
    }

    private void settingsDialog() {
        LinearLayout l = dialogList();

        addSafely(l, Theme.section(this, L10n.tr("appearance")));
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
            addSafely(langs, b, lp);
        }
        addSafely(l, langs);

        addSafely(l, Theme.section(this, L10n.tr("search_engine")));
        Spinner sp = new Spinner(this);
        String[] engines = { "Google", "Bing", "DuckDuckGo" };
        sp.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, engines));
        sp.setSelection("bing".equals(App.engine) ? 1 : "duckduckgo".equals(App.engine) ? 2 : 0);
        Theme.pad(sp, dp(10), 0, dp(10), dp(8));
        addSafely(l, sp);

        addSafely(l, Theme.section(this, L10n.tr("homepage") + " — " + L10n.tr("homepage_hint")));
        EditText home = field(App.homepage, "https://", false);
        addSafely(l, home);

        addSafely(l, Theme.section(this, L10n.tr("theme_mode")));
        LinearLayout themes = new LinearLayout(this);
        themes.setOrientation(LinearLayout.HORIZONTAL);
        Theme.pad(themes, dp(10), dp(2), dp(10), dp(8));
        String[][] ths = new String[][]{
            { "auto", L10n.tr("theme_auto") },
            { "dark", L10n.tr("theme_dark") },
            { "light", L10n.tr("theme_light") }
        };
        for (final String[] th : ths) {
            boolean on = th[0].equals(App.themeMode);
            TextView b = Theme.actionBtn(this, th[1], on ? Theme.ACCENT : Theme.SURFACE2, on ? Color.WHITE : Theme.MUTED, v -> {
                App.themeMode = th[0];
                Theme.applyTheme(this);
                Store.saveSettings();
                dismissSheet();
                recreate();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.rightMargin = dp(6);
            addSafely(themes, b, lp);
        }
        addSafely(l, themes);

        addSafely(l, Theme.section(this, L10n.tr("content_blocking")));
        final boolean[] bt = { App.blockTrackers };
        final boolean[] bi = { App.blockImages };
        final boolean[] cu = { App.cleanUrls };
        final boolean[] tm = { App.turboMode };
        final boolean[] lm = { App.liteMode };
        final boolean[] hl = { App.headlessLite };
        final boolean[] pg = { App.privacyGuard };
        addSetting(l, switchRow(L10n.tr("lite_mode"), L10n.tr("lite_mode_sub"), lm[0], on -> lm[0] = on));
        addSetting(l, switchRow(L10n.tr("headless_lite"), "", hl[0], on -> hl[0] = on));
        addSetting(l, switchRow(L10n.tr("turbo_mode"), L10n.tr("turbo_mode_sub"), tm[0], on -> tm[0] = on));
        addSetting(l, switchRow(L10n.tr("privacy_guard"), L10n.tr("privacy_guard_sub"), pg[0], on -> pg[0] = on));
        addSetting(l, switchRow(L10n.tr("block_trackers"), L10n.tr("block_trackers_sub"), bt[0], on -> bt[0] = on));
        addSetting(l, switchRow(L10n.tr("block_images"), L10n.tr("block_images_sub"), bi[0], on -> bi[0] = on));
        addSetting(l, switchRow(L10n.tr("clean_urls_opt"), "", cu[0], on -> cu[0] = on));

        addSafely(l, Theme.section(this, L10n.tr("agent_bridge")));
        final boolean[] wd = { App.webDebug };
        addSetting(l, switchRow(L10n.tr("web_debug"), L10n.tr("web_debug_sub"), wd[0], on -> wd[0] = on));
        addRow(l, rowX(L10n.tr("agent_connect"), ":" + App.port + (App.bridgePaired ? " · Paired ✓" : ""),
                "⚡", Theme.WARN, v -> { dismissSheet(); agentConnectDialog(); }, null));

        addSafely(l, Theme.section(this, L10n.tr("privacy")));
        addRow(l, rowX(L10n.tr("shred_data"), L10n.tr("clear_cookies") + " + " + L10n.tr("clear_cache"), "🧹", Theme.DANGER, v -> {
            shredAllBrowsingData();
        }, null));
        addRow(l, rowX(L10n.tr("backup_export"), L10n.tr("backup_import"), "⇄", Theme.ACCENT, v -> {
            dismissSheet();
            backupRestoreDialog();
        }, null));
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
        addSafely(body, Theme.header(this, L10n.tr("settings"), R.drawable.ic_sliders, v -> dismissSheet()));
        addSafely(body, scroll(l));
        addSafely(body, Theme.rule(this));
        addSafely(body, footer(L10n.tr("ok"), () -> {
            App.engine = sp.getSelectedItemPosition() == 1 ? "bing" : sp.getSelectedItemPosition() == 2 ? "duckduckgo" : "google";
            App.homepage = home.getText().toString().trim();
            App.blockTrackers = bt[0];
            App.blockImages = bi[0];
            App.cleanUrls = cu[0];
            App.turboMode = tm[0];
            App.liteMode = lm[0];
            App.headlessLite = hl[0];
            App.privacyGuard = pg[0];
            if (wd[0] != App.webDebug) {
                App.webDebug = wd[0];
                App.prefs.edit().putBoolean("webDebug", App.webDebug).apply();
                Toast.makeText(this, L10n.tr("web_debug_applied"), Toast.LENGTH_LONG).show();
            }
            Store.saveSettings();
            WebView cw = currentWeb();
            if (cw != null) applyTurboSettings(cw, cw.getSettings());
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
        addSafely(l, e);
        LinearLayout body = Theme.sheet(this);
        addSafely(body, Theme.header(this, L10n.tr("open_url") + " · " + p.name, R.drawable.ic_link, v -> dismissSheet()));
        addSafely(body, l);
        addSafely(body, Theme.rule(this));
        addSafely(body, footer(L10n.tr("go"), () -> {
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
        String u = App.cleanUrls ? AiHub.cleanUrl(w.getUrl()) : w.getUrl();
        ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        cm.setPrimaryClip(ClipData.newPlainText("url", u));
        Toast.makeText(this, L10n.tr("copied"), Toast.LENGTH_SHORT).show();
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == FILE_REQ && filePathCallback != null) {
            Uri[] res = null;
            if (resultCode == RESULT_OK && data != null) {
                if (data.getClipData() != null && data.getClipData().getItemCount() > 0) {
                    int cnt = data.getClipData().getItemCount();
                    java.util.ArrayList<Uri> uris = new java.util.ArrayList<>();
                    for (int i = 0; i < cnt; i++) {
                        Uri u = data.getClipData().getItemAt(i).getUri();
                        if (u != null) uris.add(maybeStripExifUri(u));
                    }
                    if (!uris.isEmpty()) res = uris.toArray(new Uri[0]);
                } else if (data.getData() != null) {
                    res = new Uri[]{ maybeStripExifUri(data.getData()) };
                }
            }
            filePathCallback.onReceiveValue(res);
            filePathCallback = null;
        }
    }

    @Override public void onBackPressed() {
        if (customView != null) { hideFullscreen(); return; }
        WebView w = currentWeb();
        if (w != null && w.canGoBack()) { w.goBack(); return; }
        if ("telegram".equals(App.mode) || "instagram".equals(App.mode)) {
            setMode("browser");
            return;
        }
        moveTaskToBack(true);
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

    private String labelForSoulKey(String key) {
        if ("soulCustomizer".equals(key)) return L10n.tr("soul_customizer");
        if ("stealthEngine".equals(key)) return L10n.tr("stealth_engine");
        if ("telegramNative".equals(key) || "telegram".equals(key)) return L10n.tr("mode_tg");
        if ("instagramLite".equals(key) || "instagram".equals(key)) return L10n.tr("mode_ig");
        if ("macrosVault".equals(key)) return L10n.tr("macros_vault");
        if ("elementPicker".equals(key)) return L10n.tr("element_picker");
        if ("recipes".equals(key)) return L10n.tr("site_recipes");
        if ("xhrCapture".equals(key)) return L10n.tr("xhr_capture");
        if ("splitPresets".equals(key) || "split".equals(key)) return L10n.tr("split_presets");
        if ("aiAsk".equals(key)) return L10n.tr("ask_ai");
        if ("aihub".equals(key)) return L10n.tr("ai_hub");
        if ("superHub".equals(key)) return L10n.tr("super_hub");
        if ("mediaSniffer".equals(key) || "media".equals(key)) return L10n.tr("media_sniffer");
        if ("downloads".equals(key)) return L10n.tr("downloads");
        if ("bookmarks".equals(key) || "bookmark".equals(key)) return L10n.tr("bookmarks");
        if ("history".equals(key)) return L10n.tr("history");
        if ("readerMode".equals(key) || "reader".equals(key)) return L10n.tr("read_mode");
        if ("darkPage".equals(key)) return L10n.tr("dark_page");
        if ("desktopSite".equals(key)) return L10n.tr("desktop_site");
        if ("customCssJs".equals(key)) return L10n.tr("custom_injection");
        if ("siteShield".equals(key)) return L10n.tr("site_info");
        if ("elementBlocker".equals(key)) return L10n.tr("element_blocker");
        if ("cleanCopy".equals(key)) return L10n.tr("clean_copy_url");
        if ("userscripts".equals(key)) return L10n.tr("userscripts");
        if ("tts".equals(key)) return L10n.tr("read_aloud");
        if ("autoScroll".equals(key)) return L10n.tr("auto_scroll");
        if ("perf".equals(key)) return L10n.tr("perf_diag");
        if ("translate".equals(key)) return L10n.tr("translate_page");
        if ("settings".equals(key)) return L10n.tr("settings");
        return key;
    }

    private String shortBadgeForKey(String key) {
        if ("stealthEngine".equals(key)) return "🛡";
        if ("telegramNative".equals(key)) return "✈";
        if ("instagramLite".equals(key)) return "📷";
        if ("downloads".equals(key) || "mediaSniffer".equals(key)) return "⬇";
        if ("aiAsk".equals(key) || "aihub".equals(key)) return "✨";
        if ("bookmarks".equals(key)) return "★";
        if ("darkPage".equals(key)) return "☾";
        if ("elementPicker".equals(key)) return "⌖";
        if ("recipes".equals(key)) return "⌘";
        if ("superHub".equals(key)) return "❖";
        if ("readerMode".equals(key)) return "📖";
        if ("autoScroll".equals(key)) return "↕";
        return "●";
    }

    private void handleBarLongPress(final String key, final String barSource) {
        if ("remove".equals(SoulEngine.barLongPressAction)) {
            if ("top".equals(barSource)) {
                SoulEngine.toggleTopBarItem(key);
                updateBar();
            } else {
                SoulEngine.toggleToolbarButton(key);
                rebuildDockLayout();
            }
            return;
        }
        if ("open_settings".equals(SoulEngine.barLongPressAction)) {
            openSectionSettings(key);
            return;
        }
        if ("top".equals(barSource)) {
            if (!SoulEngine.longPressDragEnabled) { openSectionSettings(key); return; }
            draggingBarKey = key;
            draggingBarSource = "top";
            Toast.makeText(this, L10n.tr("long_press_drag_hint"), Toast.LENGTH_SHORT).show();
            updateBar();
        } else {
            if (!SoulEngine.longPressDragEnabled) { openSectionSettings(key); return; }
            draggingBarKey = key;
            draggingBarSource = "bottom";
            Toast.makeText(this, L10n.tr("long_press_drag_hint"), Toast.LENGTH_SHORT).show();
            rebuildDockLayout();
        }
    }

    private ImageView makeDockIcon(final String btnId) {
        int res = R.drawable.ic_menu;
        String desc = labelForSoulKey(btnId);
        Runnable runAct = () -> execSoulAction(btnId);

        if ("back".equals(btnId)) { res = R.drawable.ic_back; runAct = this::goBack; }
        else if ("forward".equals(btnId)) { res = R.drawable.ic_forward; runAct = this::goForward; }
        else if ("reload".equals(btnId)) { res = R.drawable.ic_reload; runAct = this::reloadCurrent; }
        else if ("home".equals(btnId)) {
            res = R.drawable.ic_globe;
            runAct = () -> { Tab t = App.activeTab(); if (t != null && t.wv != null) t.wv.loadDataWithBaseURL("https://speeddial.local/", speedDialHtml(), "text/html", "utf-8", null); };
        } else if ("aihub".equals(btnId)) {
            aiBtn.setImageResource(R.drawable.ic_sparkles);
            aiBtn.setOnLongClickListener(v -> { handleBarLongPress(btnId, "bottom"); return true; });
            return aiBtn;
        } else if ("tabs".equals(btnId)) {
            tabsBtn.setOnLongClickListener(v -> { handleBarLongPress(btnId, "bottom"); return true; });
            return tabsBtn;
        }
        else if ("bookmark".equals(btnId) || "bookmarks".equals(btnId)) { res = R.drawable.ic_star; runAct = this::bookmarkCurrent; }
        else if ("history".equals(btnId)) { res = R.drawable.ic_history; }
        else if ("darkPage".equals(btnId)) {
            res = R.drawable.ic_moon;
            runAct = () -> { Tab t = App.activeTab(); if (t != null) { t.dark = !t.dark; Store.saveTabs(); if (t.wv != null) { t.wv.evaluateJavascript("TW.setDark(" + t.dark + ")", null); String sjs = SoulEngine.buildStylingJs(t.dark); if (!sjs.isEmpty()) t.wv.evaluateJavascript(sjs, null); } updateActiveModesBanner(); } };
        }
        else if ("reader".equals(btnId) || "readerMode".equals(btnId)) { res = R.drawable.ic_book; }
        else if ("media".equals(btnId) || "mediaSniffer".equals(btnId)) { res = R.drawable.ic_film; }
        else if ("downloads".equals(btnId)) { res = R.drawable.ic_download; }
        else if ("cleanCopy".equals(btnId)) { res = R.drawable.ic_copy; }
        else if ("elementPicker".equals(btnId)) { res = R.drawable.ic_target; }
        else if ("recipes".equals(btnId)) { res = R.drawable.ic_database; }
        else if ("aiAsk".equals(btnId)) { res = R.drawable.ic_sparkles; }
        else if ("instagramLite".equals(btnId)) { res = R.drawable.ic_instagram; }
        else if ("perf".equals(btnId)) { res = R.drawable.ic_speed; }
        else if ("superHub".equals(btnId)) { res = R.drawable.ic_layers; }
        else if ("soulCustomizer".equals(btnId)) { res = R.drawable.ic_palette; }
        else if ("macrosVault".equals(btnId)) { res = R.drawable.ic_plug; }
        else if ("customCssJs".equals(btnId) || "userscripts".equals(btnId)) { res = R.drawable.ic_code; }
        else if ("translate".equals(btnId)) { res = R.drawable.ic_translate; }
        else if ("tts".equals(btnId)) { res = R.drawable.ic_tts; }
        else if ("autoScroll".equals(btnId)) { res = R.drawable.ic_autoscroll; }
        else if ("split".equals(btnId) || "splitPresets".equals(btnId)) { res = R.drawable.ic_split; }
        else if ("stealthEngine".equals(btnId) || "siteShield".equals(btnId)) { res = R.drawable.ic_shield; }
        else if ("elementBlocker".equals(btnId)) { res = R.drawable.ic_eyeoff; }
        else if ("telegramNative".equals(btnId)) { res = R.drawable.ic_telegram; }
        else if ("xhrCapture".equals(btnId)) { res = R.drawable.ic_network; }
        else { res = R.drawable.ic_menu; runAct = this::showMenu; }

        final Runnable finalAct = runAct;
        ImageView iv = Theme.iconBtn(this, res, desc, v -> {
            if (!draggingBarKey.isEmpty() && "bottom".equals(draggingBarSource)) {
                int dst = SoulEngine.toolbarButtons.indexOf(btnId);
                SoulEngine.moveToolbarButtonToIndex(draggingBarKey, dst);
                draggingBarKey = "";
                draggingBarSource = "";
                rebuildDockLayout();
            } else {
                finalAct.run();
            }
        });
        int tint = Theme.parseColorSafe(SoulEngine.barAccentColor, Theme.TEXT);
        if (tint == Theme.TEXT && !"back".equals(btnId) && !"forward".equals(btnId) && !"reload".equals(btnId) && !"menu".equals(btnId)) {
            tint = colorForKey(btnId);
        }
        boolean isDragSrc = btnId.equals(draggingBarKey) && "bottom".equals(draggingBarSource);
        iv.setColorFilter(isDragSrc ? Color.WHITE : tint);
        float br = Theme.menuRadiusForShape(SoulEngine.menuItemShape);
        iv.setBackground(Theme.pressable(Theme.card(isDragSrc ? Theme.ACCENT : 0, isDragSrc ? Theme.TEXT : 0, br, this)));
        iv.setOnLongClickListener(v -> {
            handleBarLongPress(btnId, "bottom");
            return true;
        });
        return iv;
    }

    /**
     * Removes a view from whatever container currently holds it.
     */
    private void rebuildDockLayout() {
        if (bar == null || pillBox == null) return;
        bar.removeAllViews();
        boolean verticalSide = "left".equals(SoulEngine.barPosition) || "right".equals(SoulEngine.barPosition);
        bar.setOrientation(verticalSide ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        if (verticalSide) {
            for (String btnId : SoulEngine.toolbarButtons) {
                View iv = makeDockIcon(btnId);
                detachFromParent(iv);
                addSafely(bar, iv);
            }
            return;
        }
        int n = SoulEngine.toolbarButtons.size();
        int splitIdx = Math.min(2, n);
        android.widget.HorizontalScrollView hsv = new android.widget.HorizontalScrollView(this);
        hsv.setHorizontalScrollBarEnabled(false);
        LinearLayout rightIcons = new LinearLayout(this);
        rightIcons.setOrientation(LinearLayout.HORIZONTAL);
        rightIcons.setGravity(Gravity.CENTER_VERTICAL);
        for (int i = 0; i < splitIdx; i++) {
            View iv = makeDockIcon(SoulEngine.toolbarButtons.get(i));
            detachFromParent(iv);
            addSafely(bar, iv);
        }
        detachFromParent(pillBox);
        addSafely(bar, pillBox, new LinearLayout.LayoutParams(0, Theme.dp(this, 36), 1f));
        for (int i = splitIdx; i < n; i++) {
            View iv = makeDockIcon(SoulEngine.toolbarButtons.get(i));
            detachFromParent(iv);
            addSafely(rightIcons, iv);
        }
        if (rightIcons.getChildCount() > 0) {
            addSafely(hsv, rightIcons);
            addSafely(bar, hsv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
    }

    private void syncBarPosition() {
        if (root == null || bar == null || content == null) return;
        detachFromParent(bar);
        String pos = SoulEngine.barPosition;
        if ("left".equals(pos) || "right".equals(pos) || "floating".equals(pos)) {
            int dmW = getResources().getDisplayMetrics().widthPixels;
            int dmH = getResources().getDisplayMetrics().heightPixels;
            FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(
                    "floating".equals(pos) ? Math.min(dmW - dp(24), dp(340)) : ViewGroup.LayoutParams.WRAP_CONTENT,
                    "floating".equals(pos) ? dp(46) : ViewGroup.LayoutParams.WRAP_CONTENT);
            if ("left".equals(pos)) {
                flp.gravity = Gravity.LEFT | Gravity.CENTER_VERTICAL;
                flp.setMargins(dp(6), dp(12), dp(6), dp(12));
            } else if ("right".equals(pos)) {
                flp.gravity = Gravity.RIGHT | Gravity.CENTER_VERTICAL;
                flp.setMargins(dp(6), dp(12), dp(6), dp(12));
            } else {
                flp.gravity = Gravity.TOP | Gravity.LEFT;
                int xPx = Math.max(dp(6), Math.min(dmW - flp.width - dp(6), (int) (dmW * (SoulEngine.barX / 100f)) - flp.width / 2));
                int yPx = Math.max(dp(8), Math.min(dmH - dp(160), (int) (dmH * (SoulEngine.barY / 100f)) - dp(24)));
                flp.setMargins(xPx, yPx, 0, 0);
            }
            addSafely(content, bar, flp);
        } else {
            int idx = "top".equals(pos) ? root.indexOfChild(content) : root.indexOfChild(content) + 1;
            LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Theme.dp(this, 46));
            barLp.setMargins(Theme.dp(this, 10), Theme.dp(this, 4), Theme.dp(this, 10), Theme.dp(this, 6));
            addSafely(root, bar, Math.max(0, Math.min(root.getChildCount(), idx)), barLp);
        }
        rebuildDockLayout();
    }

    private void syncFloatingOrb() {
        if (content == null) return;
        if (floatingOrb != null) { content.removeView(floatingOrb); floatingOrb = null; }
        if (!SoulEngine.floatingEnabled) return;
        floatingOrb = Theme.text(this, "⚡", Color.WHITE, 14f);
        floatingOrb.setGravity(Gravity.CENTER);
        floatingOrb.setClickable(true);
        floatingOrb.setBackground(Theme.card(Theme.ACCENT, Theme.BORDER, 22, this));
        Theme.springTouch(floatingOrb);
        floatingOrb.setOnClickListener(v -> execSoulAction(SoulEngine.floatingAction));
        floatingOrb.setOnLongClickListener(v -> { showQuickPinsMenu(); return true; });
        int dmW = getResources().getDisplayMetrics().widthPixels;
        int dmH = getResources().getDisplayMetrics().heightPixels;
        FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(dp(42), dp(42));
        if ("free".equals(SoulEngine.floatingSide)) {
            flp.gravity = Gravity.TOP | Gravity.LEFT;
            int xPx = Math.max(dp(6), Math.min(dmW - dp(54), (int) (dmW * (SoulEngine.floatingX / 100f))));
            int yPx = Math.max(dp(6), Math.min(dmH - dp(150), (int) (dmH * (SoulEngine.floatingY / 100f))));
            flp.setMargins(xPx, yPx, 0, 0);
        } else {
            flp.gravity = Gravity.BOTTOM | ("left".equals(SoulEngine.floatingSide) ? Gravity.LEFT : Gravity.RIGHT);
            flp.setMargins(dp(14), dp(14), dp(14), dp(18));
        }
        addSafely(content, floatingOrb, flp);
    }

    private void showQuickPinsMenu() {
        java.util.ArrayList<Item> items = new java.util.ArrayList<>();
        for (final String pKey : SoulEngine.quickPins) {
            items.add(new Item(R.drawable.ic_sparkles, labelForSoulKey(pKey), "Pinned Quick Action", () -> execSoulAction(pKey)).withKey(pKey));
        }
        items.add(new Item(R.drawable.ic_palette, L10n.tr("soul_customizer"), L10n.tr("quick_pins"), this::soulCustomizerDialog).withKey("soulCustomizer"));
        showSheet(L10n.tr("quick_pins"), R.drawable.ic_sparkles, items, null);
    }

    private void execSoulAction(String action) {
        if (action == null || "none".equals(action)) return;
        if ("back".equals(action)) goBack();
        else if ("forward".equals(action)) goForward();
        else if ("reload".equals(action)) reloadCurrent();
        else if ("home".equals(action)) { Tab t = App.activeTab(); if (t != null && t.wv != null) t.wv.loadDataWithBaseURL("https://speeddial.local/", speedDialHtml(), "text/html", "utf-8", null); }
        else if ("newTab".equals(action)) { setMode("browser"); newTab("", false); }
        else if ("closeTab".equals(action)) { if (App.activeTab >= 0) closeTab(App.activeTab); }
        else if ("openAiHub".equals(action) || "aihub".equals(action)) openAiHub();
        else if ("openTabs".equals(action) || "tabs".equals(action)) tabSwitcher();
        else if ("menu".equals(action)) showMenu();
        else if ("toggleReader".equals(action) || "reader".equals(action) || "readerMode".equals(action)) toggleReadMode();
        else if ("mediaSniffer".equals(action) || "media".equals(action)) mediaSnifferDialog();
        else if ("downloads".equals(action)) downloadsDialog();
        else if ("bookmarks".equals(action) || "bookmark".equals(action)) bookmarksDialog();
        else if ("history".equals(action)) historyDialog();
        else if ("stealthEngine".equals(action)) stealthDialog();
        else if ("telegramNative".equals(action)) setMode("telegram");
        else if ("instagramLite".equals(action)) setMode("instagram");
        else if ("macrosVault".equals(action)) macrosVaultDialog("macros");
        else if ("xhrCapture".equals(action)) recipesAndCliDialog("xhr");
        else if ("darkPage".equals(action)) {
            Tab t = App.activeTab();
            if (t != null) { t.dark = !t.dark; Store.saveTabs(); if (t.wv != null) { t.wv.evaluateJavascript("TW.setDark(" + t.dark + ")", null); String sjs = SoulEngine.buildStylingJs(t.dark); if (!sjs.isEmpty()) t.wv.evaluateJavascript(sjs, null); } updateActiveModesBanner(); }
        }
        else if ("desktopSite".equals(action)) {
            Tab t = App.activeTab();
            if (t != null) { t.desktop = !t.desktop; if (t.wv != null) { t.wv.getSettings().setUserAgentString(buildUa(baseUa, t.desktop)); t.wv.reload(); } Store.saveTabs(); updateActiveModesBanner(); }
        }
        else if ("customCssJs".equals(action)) customInjectionDialog();
        else if ("siteShield".equals(action)) siteInfoDialog();
        else if ("elementBlocker".equals(action)) elementBlockerDialog();
        else if ("cleanCopy".equals(action)) copyUrl();
        else if ("userscripts".equals(action)) userscriptsDialog();
        else if ("tts".equals(action)) toggleTtsReadAloud();
        else if ("autoScroll".equals(action)) toggleAutoScroll(2);
        else if ("perf".equals(action)) perfDiagnosticsDialog();
        else if ("translate".equals(action)) translateDialog();
        else if ("soulCustomizer".equals(action)) soulCustomizerDialog();
        else if ("elementPicker".equals(action)) startElementPicker();
        else if ("recipes".equals(action)) recipesAndCliDialog("recipes");
        else if ("superHub".equals(action)) superAppTabDialog("notes");
        else if ("splitPresets".equals(action) || "split".equals(action)) splitPresetsAndAiDialog("presets");
        else if ("aiAsk".equals(action)) splitPresetsAndAiDialog("ai");
        else if ("scrollTop".equals(action)) {
            WebView w = currentWeb();
            if (w != null) w.evaluateJavascript("window.scrollTo({top:0,behavior:'smooth'})", null);
        } else if ("scrollBottom".equals(action)) {
            WebView w = currentWeb();
            if (w != null) w.evaluateJavascript("window.scrollTo({top:document.body.scrollHeight,behavior:'smooth'})", null);
        }
    }

    private void soulCustomizerDialog() {
        LinearLayout l = dialogList();
        addSafely(l, Theme.section(this, L10n.tr("bar_pos") + " (Unrestricted)"));
        LinearLayout posRow = new LinearLayout(this);
        posRow.setOrientation(LinearLayout.HORIZONTAL);
        Theme.pad(posRow, dp(4), 0, dp(4), dp(8));
        String[][] positions = new String[][]{
            { "bottom", L10n.tr("bar_bottom") }, { "top", L10n.tr("bar_top") },
            { "left", L10n.tr("bar_left") }, { "right", L10n.tr("bar_right") },
            { "floating", L10n.tr("bar_float") }
        };
        for (final String[] ps : positions) {
            boolean act = ps[0].equals(SoulEngine.barPosition);
            TextView b = Theme.actionBtn(this, ps[1], act ? Theme.ACCENT : Theme.SURFACE2, act ? Color.WHITE : Theme.MUTED, v -> {
                SoulEngine.barPosition = ps[0];
                SoulEngine.save();
                syncBarPosition();
                soulCustomizerDialog();
            });
            b.setTextSize(10f);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.rightMargin = dp(3);
            addSafely(posRow, b, lp);
        }
        addSafely(l, posRow);

        addSafely(l, Theme.section(this, L10n.tr("menu_layout")));
        LinearLayout mRow = new LinearLayout(this);
        mRow.setOrientation(LinearLayout.HORIZONTAL);
        Theme.pad(mRow, dp(4), 0, dp(4), dp(8));
        for (final String ml : SoulEngine.ALL_MENU_LAYOUTS) {
            boolean act = ml.equals(SoulEngine.menuLayout);
            TextView b = Theme.actionBtn(this, ml, act ? Theme.ACCENT : Theme.SURFACE2, act ? Color.WHITE : Theme.MUTED, v -> {
                SoulEngine.menuLayout = ml;
                SoulEngine.save();
                soulCustomizerDialog();
            });
            b.setTextSize(10f);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.rightMargin = dp(3);
            addSafely(mRow, b, lp);
        }
        addSafely(l, mRow);

        addSafely(l, Theme.section(this, L10n.tr("item_size") + " (" + SoulEngine.menuItemSize + ")"));
        LinearLayout szRow = new LinearLayout(this);
        szRow.setOrientation(LinearLayout.HORIZONTAL);
        Theme.pad(szRow, dp(4), 0, dp(4), dp(8));
        for (final String sz : SoulEngine.ALL_ITEM_SIZES) {
            boolean act = sz.equals(SoulEngine.menuItemSize);
            TextView b = Theme.actionBtn(this, sz.toUpperCase(java.util.Locale.US), act ? Theme.ACCENT : Theme.SURFACE2, act ? Color.WHITE : Theme.MUTED, v -> {
                SoulEngine.menuItemSize = sz;
                SoulEngine.save();
                rebuildDockLayout();
                soulCustomizerDialog();
            });
            b.setTextSize(10f);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.rightMargin = dp(3);
            addSafely(szRow, b, lp);
        }
        addSafely(l, szRow);

        addSafely(l, Theme.section(this, L10n.tr("item_shape") + " (" + SoulEngine.menuItemShape + ")"));
        LinearLayout shRow = new LinearLayout(this);
        shRow.setOrientation(LinearLayout.HORIZONTAL);
        Theme.pad(shRow, dp(4), 0, dp(4), dp(8));
        for (final String sh : SoulEngine.ALL_ITEM_SHAPES) {
            boolean act = sh.equals(SoulEngine.menuItemShape);
            TextView b = Theme.actionBtn(this, sh, act ? Theme.ACCENT : Theme.SURFACE2, act ? Color.WHITE : Theme.MUTED, v -> {
                SoulEngine.menuItemShape = sh;
                SoulEngine.save();
                rebuildDockLayout();
                updateBar();
                soulCustomizerDialog();
            });
            b.setTextSize(9.5f);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.rightMargin = dp(3);
            addSafely(shRow, b, lp);
        }
        addSafely(l, shRow);

        addSafely(l, Theme.section(this, L10n.tr("display_type")));
        LinearLayout dtRow = new LinearLayout(this);
        dtRow.setOrientation(LinearLayout.HORIZONTAL);
        Theme.pad(dtRow, dp(4), 0, dp(4), dp(8));
        for (final String dt : SoulEngine.ALL_DISPLAY_TYPES) {
            boolean act = dt.equals(SoulEngine.menuItemDisplayType);
            TextView b = Theme.actionBtn(this, dt.replace("_", " "), act ? Theme.ACCENT : Theme.SURFACE2, act ? Color.WHITE : Theme.MUTED, v -> {
                SoulEngine.menuItemDisplayType = dt;
                SoulEngine.save();
                updateBar();
                soulCustomizerDialog();
            });
            b.setTextSize(9f);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.rightMargin = dp(3);
            addSafely(dtRow, b, lp);
        }
        addSafely(l, dtRow);

        addSafely(l, Theme.section(this, L10n.tr("item_color") + " (" + SoulEngine.menuAccentColor + ")"));
        LinearLayout clrRow = new LinearLayout(this);
        clrRow.setOrientation(LinearLayout.HORIZONTAL);
        Theme.pad(clrRow, dp(4), 0, dp(4), dp(8));
        for (final String hx : new String[]{ "#0A84FF", "#30D158", "#FF9F0A", "#FF453A", "#BF5AF2", "#5AC8FA" }) {
            boolean act = hx.equalsIgnoreCase(SoulEngine.menuAccentColor);
            int cVal = Theme.parseColorSafe(hx, Theme.ACCENT);
            TextView sw = Theme.actionBtn(this, act ? "✓" : "●", cVal, Color.WHITE, v -> {
                SoulEngine.menuAccentColor = hx;
                SoulEngine.barAccentColor = hx;
                SoulEngine.save();
                rebuildDockLayout();
                updateBar();
                soulCustomizerDialog();
            });
            sw.setTextSize(12f);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.rightMargin = dp(4);
            addSafely(clrRow, sw, lp);
        }
        addSafely(l, clrRow);

        addSafely(l, Theme.section(this, L10n.tr("speed_dial_cols") + " (2-8)"));
        LinearLayout colRow = new LinearLayout(this);
        colRow.setOrientation(LinearLayout.HORIZONTAL);
        Theme.pad(colRow, dp(4), 0, dp(4), dp(8));
        for (final int cols : new int[]{ 2, 3, 4, 5, 6, 8 }) {
            boolean act = SoulEngine.speedDialCols == cols;
            TextView b = Theme.actionBtn(this, String.valueOf(cols), act ? Theme.ACCENT : Theme.SURFACE2,
                    act ? Color.WHITE : Theme.MUTED, v -> {
                        SoulEngine.speedDialCols = cols;
                        SoulEngine.save();
                        soulCustomizerDialog();
                    });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.rightMargin = dp(3);
            addSafely(colRow, b, lp);
        }
        addSafely(l, colRow);

        addSafely(l, Theme.section(this, L10n.tr("web_font")));
        LinearLayout fontRow = new LinearLayout(this);
        fontRow.setOrientation(LinearLayout.HORIZONTAL);
        Theme.pad(fontRow, dp(6), 0, dp(6), dp(8));
        for (final String f : new String[]{ "default", "sans", "serif", "mono" }) {
            boolean act = f.equals(SoulEngine.webFont);
            TextView b = Theme.actionBtn(this, f, act ? Theme.ACCENT : Theme.SURFACE2,
                    act ? Color.WHITE : Theme.MUTED, v -> {
                        SoulEngine.webFont = f;
                        SoulEngine.save();
                        WebView w = currentWeb();
                        if (w != null) injectAgent(w);
                        soulCustomizerDialog();
                    });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.rightMargin = dp(4);
            addSafely(fontRow, b, lp);
        }
        addSafely(l, fontRow);

        addSetting(l, switchRow(L10n.tr("floating_orb"), SoulEngine.floatingSide + " (" + SoulEngine.floatingX + "%," + SoulEngine.floatingY + "%) · " + SoulEngine.floatingAction,
                SoulEngine.floatingEnabled, on -> {
                    SoulEngine.floatingEnabled = on;
                    SoulEngine.save();
                    syncFloatingOrb();
                }));

        addRow(l, rowX(L10n.tr("pin_top_bar"), SoulEngine.topBarItems.size() + " pinned items (Unrestricted)", "▲", Theme.SUCCESS,
                v -> topBarEditorDialog(), null));
        addRow(l, rowX(L10n.tr("toolbar_editor"), SoulEngine.toolbarButtons.size() + " buttons (No cap)", "☰", Theme.ACCENT,
                v -> toolbarEditorDialog(), null));
        addRow(l, rowX(L10n.tr("menu_editor"), SoulEngine.menuOrder.size() + " items · " + SoulEngine.menuLayout, "≡", Theme.ACCENT,
                v -> menuEditorDialog(), null));
        addRow(l, rowX(L10n.tr("long_press_action"), SoulEngine.longPressAction + " · Drag=" + (SoulEngine.longPressDragEnabled ? "ON" : "OFF"), "✋", Theme.WARN,
                v -> longPressSettingsDialog(), null));
        addRow(l, rowX(L10n.tr("quick_pins"), SoulEngine.quickPins.size() + " pinned", "⚡", Theme.SUCCESS,
                v -> quickPinsEditorDialog(), null));
        addRow(l, rowX(L10n.tr("gestures"), SoulEngine.gestureRight + " / " + SoulEngine.gestureLeft, "⇄", Theme.ACCENT,
                v -> gestureEditorDialog(), null));
        addRow(l, rowX(L10n.tr("element_blocker"), SoulEngine.blockedSelectors.size() + " rules", "🛡", Theme.DANGER,
                v -> elementBlockerDialog(), null));

        LinearLayout body = Theme.sheet(this);
        addSafely(body, Theme.header(this, L10n.tr("soul_customizer"), R.drawable.ic_sliders, v -> dismissSheet()));
        addSafely(body, scroll(l));
        addSafely(body, Theme.rule(this));
        addSafely(body, footer(L10n.tr("reset_defaults"), () -> {
            SoulEngine.resetDefaults();
            rebuildDockLayout();
            syncBarPosition();
            syncFloatingOrb();
            updateBar();
            Toast.makeText(this, L10n.tr("done"), Toast.LENGTH_SHORT).show();
            dismissSheet();
        }, L10n.tr("close"), null), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        cardDialog(body);
    }

    private void topBarEditorDialog() {
        LinearLayout l = dialogList();
        addSafely(l, Theme.section(this, "Active Top Bar Items (Tap ↑ Move Up)"));
        for (final String item : new ArrayList<>(SoulEngine.topBarItems)) {
            addRow(l, rowX(labelForSoulKey(item), item + " (Active on Top Bar)", "↑", Theme.SUCCESS,
                    v -> { SoulEngine.toggleTopBarItem(item); updateBar(); topBarEditorDialog(); },
                    v -> { SoulEngine.moveTopBarItem(item, -1); updateBar(); topBarEditorDialog(); }));
        }
        addSafely(l, Theme.section(this, "Add / Toggle Any Option to Top Bar"));
        for (final String b : SoulEngine.ALL_TOOLBAR_BUTTONS) {
            boolean on = SoulEngine.topBarItems.contains(b);
            addSetting(l, switchRow(labelForSoulKey(b), b, on, checked -> {
                SoulEngine.toggleTopBarItem(b);
                updateBar();
            }));
        }
        LinearLayout body = Theme.sheet(this);
        addSafely(body, Theme.header(this, L10n.tr("pin_top_bar"), R.drawable.ic_sliders, v -> dismissSheet()));
        addSafely(body, scroll(l));
        addSafely(body, Theme.rule(this));
        addSafely(body, footer(L10n.tr("done"), () -> { dismissSheet(); soulCustomizerDialog(); }, null, null),
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        cardDialog(body);
    }

    private void toolbarEditorDialog() {
        LinearLayout l = dialogList();
        addSafely(l, Theme.section(this, "Active Bottom Bar Order (Tap row to reorder ↑)"));
        for (final String act : new ArrayList<>(SoulEngine.toolbarButtons)) {
            addRow(l, rowX(labelForSoulKey(act), act, "↑", Theme.ACCENT,
                    v -> { SoulEngine.moveToolbarButton(act, -1); rebuildDockLayout(); toolbarEditorDialog(); },
                    v -> { SoulEngine.toggleTopBarItem(act); updateBar(); Toast.makeText(this, L10n.tr("pin_top_bar"), Toast.LENGTH_SHORT).show(); }));
        }
        addSafely(l, Theme.section(this, "All Available Options & Sections (Unrestricted)"));
        for (final String b : SoulEngine.ALL_TOOLBAR_BUTTONS) {
            boolean on = SoulEngine.toolbarButtons.contains(b);
            addSetting(l, switchRow(labelForSoulKey(b), on ? "Active on Bottom Bar" : "Tap to Add", on, checked -> {
                SoulEngine.toggleToolbarButton(b);
                rebuildDockLayout();
            }));
        }
        LinearLayout body = Theme.sheet(this);
        addSafely(body, Theme.header(this, L10n.tr("toolbar_editor"), R.drawable.ic_sliders, v -> dismissSheet()));
        addSafely(body, scroll(l));
        addSafely(body, Theme.rule(this));
        addSafely(body, footer(L10n.tr("done"), () -> { dismissSheet(); soulCustomizerDialog(); }, null, null),
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        cardDialog(body);
    }

    private void longPressSettingsDialog() {
        LinearLayout l = dialogList();
        addSetting(l, switchRow("Enable Interactive Long-Press Drag & Reorder", L10n.tr("long_press_drag_hint"), SoulEngine.longPressDragEnabled, on -> {
            SoulEngine.longPressDragEnabled = on;
            SoulEngine.save();
        }));
        addSafely(l, Theme.section(this, "Menu Item Long-Press Action"));
        for (final String act : SoulEngine.ALL_LONG_PRESS_ACTIONS) {
            boolean sel = act.equals(SoulEngine.longPressAction);
            addRow(l, rowX(act, sel ? L10n.tr("state_on") : "Tap to select", sel ? "✓" : "○", sel ? Theme.ACCENT : Theme.MUTED, v -> {
                SoulEngine.longPressAction = act;
                SoulEngine.save();
                longPressSettingsDialog();
            }, null));
        }
        addSafely(l, Theme.section(this, "Top / Bottom Bar Icon Long-Press"));
        for (final String ba : SoulEngine.ALL_BAR_LONG_PRESS_ACTIONS) {
            boolean sel = ba.equals(SoulEngine.barLongPressAction);
            addRow(l, rowX(ba, sel ? L10n.tr("state_on") : "Tap to select", sel ? "✓" : "○", sel ? Theme.SUCCESS : Theme.MUTED, v -> {
                SoulEngine.barLongPressAction = ba;
                SoulEngine.save();
                longPressSettingsDialog();
            }, null));
        }
        LinearLayout body = Theme.sheet(this);
        addSafely(body, Theme.header(this, L10n.tr("long_press_action"), R.drawable.ic_sliders, v -> dismissSheet()));
        addSafely(body, scroll(l));
        addSafely(body, Theme.rule(this));
        addSafely(body, footer(L10n.tr("done"), () -> { dismissSheet(); soulCustomizerDialog(); }, null, null),
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        cardDialog(body);
    }

    private void quickPinsEditorDialog() {
        LinearLayout l = dialogList();
        for (final String a : SoulEngine.ALL_MENU_ITEMS) {
            boolean pinned = SoulEngine.quickPins.contains(a);
            addSetting(l, switchRow(labelForSoulKey(a), pinned ? "Pinned to Orb / Quick Bar" : "Tap to Pin", pinned, checked -> {
                SoulEngine.toggleQuickPin(a);
            }));
        }
        LinearLayout body = Theme.sheet(this);
        addSafely(body, Theme.header(this, L10n.tr("quick_pins"), R.drawable.ic_bolt, v -> dismissSheet()));
        addSafely(body, scroll(l));
        addSafely(body, Theme.rule(this));
        addSafely(body, footer(L10n.tr("done"), () -> { dismissSheet(); soulCustomizerDialog(); }, null, null),
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        cardDialog(body);
    }

    private void menuEditorDialog() {
        LinearLayout l = dialogList();
        for (final String m : SoulEngine.menuOrder) {
            boolean vis = !SoulEngine.hiddenMenuItems.contains(m);
            LinearLayout r = rowX(labelForSoulKey(m),
                    (vis ? L10n.tr("state_on") : L10n.tr("state_off")) + " · Top=" + (SoulEngine.topBarItems.contains(m) ? "✓" : "–") + " · Bot=" + (SoulEngine.toolbarButtons.contains(m) ? "✓" : "–"),
                    vis ? "↑ Move Up" : "○ Hidden", vis ? Theme.SUCCESS : Theme.MUTED,
                    v -> { SoulEngine.toggleHiddenMenuItem(m); menuEditorDialog(); },
                    v -> { SoulEngine.moveMenuItem(m, -1); menuEditorDialog(); });
            addRow(l, r);
        }
        LinearLayout body = Theme.sheet(this);
        addSafely(body, Theme.header(this, L10n.tr("menu_editor"), R.drawable.ic_menu, v -> dismissSheet()));
        addSafely(body, scroll(l));
        addSafely(body, Theme.rule(this));
        addSafely(body, footer(L10n.tr("done"), () -> { dismissSheet(); soulCustomizerDialog(); }, null, null),
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        cardDialog(body);
    }

    private void gestureEditorDialog() {
        LinearLayout l = dialogList();
        addSafely(l, Theme.section(this, "Swipe Right"));
        final Spinner spRight = new Spinner(this);
        spRight.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, SoulEngine.ALL_GESTURES));
        for (int i = 0; i < SoulEngine.ALL_GESTURES.length; i++) if (SoulEngine.ALL_GESTURES[i].equals(SoulEngine.gestureRight)) spRight.setSelection(i);
        addSafely(l, spRight);

        addSafely(l, Theme.section(this, "Swipe Left"));
        final Spinner spLeft = new Spinner(this);
        spLeft.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, SoulEngine.ALL_GESTURES));
        for (int i = 0; i < SoulEngine.ALL_GESTURES.length; i++) if (SoulEngine.ALL_GESTURES[i].equals(SoulEngine.gestureLeft)) spLeft.setSelection(i);
        addSafely(l, spLeft);

        addSafely(l, Theme.section(this, L10n.tr("floating_orb") + " (Side / Action / X% / Y%)"));
        final Spinner spSide = new Spinner(this);
        final String[] sides = new String[]{ "right", "left", "free" };
        spSide.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, sides));
        for (int i = 0; i < sides.length; i++) if (sides[i].equals(SoulEngine.floatingSide)) spSide.setSelection(i);
        addSafely(l, spSide);

        final Spinner spFloat = new Spinner(this);
        spFloat.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, SoulEngine.ALL_FLOATING_ACTIONS));
        for (int i = 0; i < SoulEngine.ALL_FLOATING_ACTIONS.length; i++) if (SoulEngine.ALL_FLOATING_ACTIONS[i].equals(SoulEngine.floatingAction)) spFloat.setSelection(i);
        addSafely(l, spFloat);

        final EditText fxInp = field(String.valueOf(SoulEngine.floatingX), "Orb X% (2-96)", false);
        final EditText fyInp = field(String.valueOf(SoulEngine.floatingY), "Orb Y% (5-95)", false);
        addSafely(l, fxInp);
        addSafely(l, fyInp);

        LinearLayout body = Theme.sheet(this);
        addSafely(body, Theme.header(this, L10n.tr("gestures"), R.drawable.ic_sliders, v -> dismissSheet()));
        addSafely(body, scroll(l));
        addSafely(body, Theme.rule(this));
        addSafely(body, footer(L10n.tr("save"), () -> {
            SoulEngine.gestureRight = SoulEngine.ALL_GESTURES[spRight.getSelectedItemPosition()];
            SoulEngine.gestureLeft = SoulEngine.ALL_GESTURES[spLeft.getSelectedItemPosition()];
            SoulEngine.floatingSide = sides[spSide.getSelectedItemPosition()];
            SoulEngine.floatingAction = SoulEngine.ALL_FLOATING_ACTIONS[spFloat.getSelectedItemPosition()];
            try { SoulEngine.floatingX = Math.max(2, Math.min(96, Integer.parseInt(fxInp.getText().toString().trim()))); } catch (Exception ignored) { }
            try { SoulEngine.floatingY = Math.max(5, Math.min(95, Integer.parseInt(fyInp.getText().toString().trim()))); } catch (Exception ignored) { }
            SoulEngine.save();
            syncFloatingOrb();
            dismissSheet();
        }, L10n.tr("cancel"), null), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        cardDialog(body);
    }

    private void elementBlockerDialog() {
        LinearLayout l = dialogList();
        final EditText selInp = field("", L10n.tr("block_selector_hint"), false);
        addSafely(l, selInp);
        addRow(l, rowX("+ .cookie-banner", "Preset Cookie Banner", "+", Theme.ACCENT, v -> {
            SoulEngine.addBlockedSelector(".cookie-banner, #cookie-notice");
            WebView w = currentWeb();
            if (w != null) injectAgent(w);
            elementBlockerDialog();
        }, null));
        for (final String s : new ArrayList<>(SoulEngine.blockedSelectors)) {
            addRow(l, rowX(s, L10n.tr("delete"), "✕", Theme.DANGER, null, v -> {
                SoulEngine.removeBlockedSelector(s);
                elementBlockerDialog();
            }));
        }
        LinearLayout body = Theme.sheet(this);
        addSafely(body, Theme.header(this, L10n.tr("element_blocker"), R.drawable.ic_shield, v -> dismissSheet()));
        addSafely(body, scroll(l));
        addSafely(body, Theme.rule(this));
        addSafely(body, footer(L10n.tr("add"), () -> {
            SoulEngine.addBlockedSelector(selInp.getText().toString());
            WebView w = currentWeb();
            if (w != null) injectAgent(w);
            elementBlockerDialog();
        }, L10n.tr("close"), null), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        cardDialog(body);
    }

    public boolean enqueueMediaDownload(String url, String title, String format) {
        if (url == null || url.trim().isEmpty()) return false;
        try {
            String ext = (format == null || format.trim().isEmpty()) ? "mp4" : format.trim().toLowerCase();
            if ("hls".equals(ext)) ext = "m3u8";
            android.app.DownloadManager dm = (android.app.DownloadManager) getSystemService(DOWNLOAD_SERVICE);
            android.app.DownloadManager.Request req = new android.app.DownloadManager.Request(Uri.parse(url));
            req.setTitle((title == null || title.isEmpty()) ? "TV Agent Media" : title);
            req.setNotificationVisibility(android.app.DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            req.setDestinationInExternalPublicDir(android.os.Environment.DIRECTORY_DOWNLOADS,
                    "tvagent_" + System.currentTimeMillis() + "." + ext);
            dm.enqueue(req);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    public void applySoulLive() {
        rebuildDockLayout();
        syncBarPosition();
        syncFloatingOrb();
        syncFullscreenBars("telegram".equals(App.mode), "instagram".equals(App.mode));
        if ("aihub".equals(App.mode)) renderAiHubScreen();
        if ("telegram".equals(App.mode)) renderTelegramScreen();
        if ("instagram".equals(App.mode)) renderInstagramScreen();
        WebView w = currentWeb();
        if (w != null) {
            String cur = w.getUrl();
            if (cur != null && cur.startsWith("https://speeddial.local")) {
                w.loadDataWithBaseURL("https://speeddial.local/", speedDialHtml(), "text/html", "utf-8", null);
            } else {
                injectAgent(w);
            }
        }
        updateBar();
    }

    public void applyThemeLive() {
        Theme.applyTheme(this);
        if (root != null) root.setBackgroundColor(Theme.BG);
        applySoulLive();
    }

    public void injectActivePageNow() {
        WebView w = currentWeb();
        if (w != null) injectAgent(w);
    }

    public void rescanMediaSnifferNow() {
        WebView w = currentWeb();
        if (w != null) w.evaluateJavascript("window.__tvMediaSnifferRan=false;" + AiHub.readAssetText(this, "mediaSniffer.txt"), null);
    }

    public void openAiFromBridge(String url, String target) {
        if (url == null || url.trim().isEmpty()) return;
        if ("split".equals(target)) {
            setMode("split");
            App.prefs.edit().putString("bottomUrl", url).apply();
            if (App.bottom != null) {
                App.bottom.sleeping = false;
                if (App.bottom.wv != null) App.bottom.wv.loadUrl(url);
            }
        } else {
            setMode("browser");
            newTab(url, false);
        }
    }

    private void mediaSnifferDialog() {
        LinearLayout l = dialogList();
        ArrayList<String[]> copy;
        synchronized (App.detectedMedia) { copy = new ArrayList<>(App.detectedMedia); }
        if (copy.isEmpty()) addRow(l, row(L10n.tr("no_media"), L10n.tr("media_sniffer_sub"), null));
        for (final String[] m : copy) {
            addRow(l, rowX(m[0], m[2] + " · " + m[3] + " · " + m[1], "↓", Theme.SUCCESS, v -> {
                if (enqueueMediaDownload(m[1], m[0], m[2])) {
                    Toast.makeText(this, L10n.tr("dl_running"), Toast.LENGTH_SHORT).show();
                } else {
                    Toast.makeText(this, L10n.tr("dl_failed"), Toast.LENGTH_SHORT).show();
                }
                dismissSheet();
            }, null));
        }
        LinearLayout body = Theme.sheet(this);
        addSafely(body, Theme.header(this, L10n.tr("media_sniffer"), R.drawable.ic_download, v -> dismissSheet()));
        addSafely(body, scroll(l));
        addSafely(body, Theme.rule(this));
        addSafely(body, footer(L10n.tr("reload"), () -> {
            rescanMediaSnifferNow();
            dismissSheet();
        }, L10n.tr("close"), null), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        cardDialog(body);
    }

    public void ttsSpeakText(final String rawText, final float rate) {
        if (rawText == null || rawText.trim().isEmpty()) return;
        final String clean = rawText.length() > 3500 ? rawText.substring(0, 3500) : rawText;
        if (ttsEngine == null) {
            ttsEngine = new android.speech.tts.TextToSpeech(this, status -> {
                if (status == android.speech.tts.TextToSpeech.SUCCESS) {
                    try {
                        ttsEngine.setSpeechRate(Math.max(0.5f, Math.min(2.0f, rate)));
                        ttsEngine.speak(clean, android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, "tvagent_tts");
                        ttsActive = true;
                        App.main.post(this::updateActiveModesBanner);
                    } catch (Exception ignored) { }
                }
            });
        } else {
            try {
                ttsEngine.setSpeechRate(Math.max(0.5f, Math.min(2.0f, rate)));
                ttsEngine.speak(clean, android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, "tvagent_tts");
                ttsActive = true;
                updateActiveModesBanner();
            } catch (Exception ignored) { }
        }
    }

    public void ttsStopNow() {
        ttsActive = false;
        if (ttsEngine != null) {
            try { ttsEngine.stop(); } catch (Exception ignored) { }
        }
        updateActiveModesBanner();
    }

    public void toggleTtsReadAloud() {
        if (ttsActive) {
            ttsStopNow();
            Toast.makeText(this, L10n.tr("tts_stopped"), Toast.LENGTH_SHORT).show();
            return;
        }
        WebView w = currentWeb();
        if (w == null) { Toast.makeText(this, L10n.tr("no_page"), Toast.LENGTH_SHORT).show(); return; }
        w.evaluateJavascript("(function(){var r=window.TW&&TW.readable?TW.readable(3500):null;return r&&r.text?r.text:(document.body?document.body.innerText.slice(0,3500):'')})()", val -> {
            if (val == null || val.length() < 4 || "null".equals(val)) {
                Toast.makeText(MainActivity.this, L10n.tr("read_mode_fail"), Toast.LENGTH_SHORT).show();
                return;
            }
            try {
                String decoded = new org.json.JSONArray("[" + val + "]").optString(0, "");
                ttsSpeakText(decoded, 1.0f);
                Toast.makeText(MainActivity.this, L10n.tr("read_aloud"), Toast.LENGTH_SHORT).show();
            } catch (Exception ignored) { }
        });
    }

    public void toggleAutoScroll(int speedPx) {
        WebView w = currentWeb();
        if (w == null) return;
        autoScrollActive = !autoScrollActive;
        int spd = Math.max(1, Math.min(8, speedPx));
        if (autoScrollActive) {
            w.evaluateJavascript("(function(){if(window.__tvAutoScroll)clearInterval(window.__tvAutoScroll);window.__tvAutoScroll=setInterval(function(){window.scrollBy(0," + spd + ")},32)})()", null);
        } else {
            w.evaluateJavascript("(function(){if(window.__tvAutoScroll){clearInterval(window.__tvAutoScroll);window.__tvAutoScroll=null;}})()", null);
        }
        updateActiveModesBanner();
        Toast.makeText(this, L10n.tr("auto_scroll") + ": " + L10n.tr(autoScrollActive ? "state_on" : "state_off"), Toast.LENGTH_SHORT).show();
    }

    public void savePageAsPdf() {
        WebView w = currentWeb();
        if (w == null) return;
        try {
            android.print.PrintManager pm = (android.print.PrintManager) getSystemService(PRINT_SERVICE);
            String title = (w.getTitle() == null || w.getTitle().isEmpty()) ? "TVAgent-Page" : w.getTitle();
            android.print.PrintDocumentAdapter adapter = Build.VERSION.SDK_INT >= 21
                    ? w.createPrintDocumentAdapter(title) : w.createPrintDocumentAdapter();
            pm.print(title, adapter, new android.print.PrintAttributes.Builder().build());
        } catch (Exception e) {
            Toast.makeText(this, String.valueOf(e.getMessage()), Toast.LENGTH_SHORT).show();
        }
    }

    public void saveOfflineArchive() {
        WebView w = currentWeb();
        if (w == null) return;
        try {
            java.io.File dir = new java.io.File(getExternalFilesDir(android.os.Environment.DIRECTORY_DOWNLOADS), "offline");
            if (!dir.exists()) dir.mkdirs();
            final java.io.File out = new java.io.File(dir, "page_" + System.currentTimeMillis() + ".mht");
            w.saveWebArchive(out.getAbsolutePath(), false, path ->
                Toast.makeText(MainActivity.this, path != null ? (L10n.tr("dl_done") + ": " + out.getName()) : L10n.tr("dl_failed"), Toast.LENGTH_SHORT).show());
        } catch (Exception e) {
            Toast.makeText(this, L10n.tr("dl_failed"), Toast.LENGTH_SHORT).show();
        }
    }

    public void enterPipMode() {
        if (Build.VERSION.SDK_INT >= 26) {
            try {
                enterPictureInPictureMode(new android.app.PictureInPictureParams.Builder().build());
                return;
            } catch (Exception ignored) { }
        }
        setSingle(true);
        Toast.makeText(this, L10n.tr("pip_mode"), Toast.LENGTH_SHORT).show();
    }

    public void shredAllBrowsingData() {
        synchronized (App.history) { App.history.clear(); }
        Store.saveHistory();
        CookieManager.getInstance().removeAllCookies(null);
        CookieManager.getInstance().flush();
        android.webkit.WebStorage.getInstance().deleteAllData();
        WebView w = currentWeb();
        if (w != null) { w.clearCache(true); w.clearFormData(); w.clearHistory(); }
        App.blockedTotal = 0;
        Store.saveSettings();
        updateBar();
        Toast.makeText(this, L10n.tr("done"), Toast.LENGTH_SHORT).show();
    }

    private void userscriptsDialog() {
        LinearLayout l = dialogList();
        final EditText nameInp = field("", "Script Name", false);
        final EditText matchInp = field("*", "Host match (* or tradingview.com)", false);
        final EditText codeInp = field("", "JavaScript...", true);
        addSafely(l, nameInp);
        addSafely(l, matchInp);
        addSafely(l, codeInp);
        addRow(l, rowX("+ Anti-Cookie Popup Guard", "*.com / *", "+", Theme.ACCENT, v -> {
            App.userScripts.add(new App.UserScript("us_" + System.currentTimeMillis(), "Anti-Cookie Popup", "*",
                    "document.querySelectorAll('.cookie-banner,#cookie-notice,.consent-modal').forEach(function(e){e.remove()});", true));
            Store.saveScripts();
            userscriptsDialog();
        }, null));
        for (final App.UserScript us : new ArrayList<>(App.userScripts)) {
            addRow(l, rowX((us.enabled ? "✓ " : "○ ") + us.name, us.match,
                    us.enabled ? L10n.tr("state_on") : L10n.tr("state_off"),
                    us.enabled ? Theme.SUCCESS : Theme.MUTED,
                    v -> { us.enabled = !us.enabled; Store.saveScripts(); injectActivePageNow(); userscriptsDialog(); },
                    v -> { synchronized (App.userScripts) { App.userScripts.remove(us); } Store.saveScripts(); userscriptsDialog(); }));
        }
        LinearLayout body = Theme.sheet(this);
        addSafely(body, Theme.header(this, L10n.tr("userscripts"), R.drawable.ic_sliders, v -> dismissSheet()));
        addSafely(body, scroll(l));
        addSafely(body, Theme.rule(this));
        addSafely(body, footer(L10n.tr("add"), () -> {
            String n = nameInp.getText().toString().trim();
            String m = matchInp.getText().toString().trim();
            String c = codeInp.getText().toString();
            if (c.trim().isEmpty()) return;
            synchronized (App.userScripts) {
                App.userScripts.add(0, new App.UserScript("us_" + System.currentTimeMillis(),
                        n.isEmpty() ? "Script" : n, m.isEmpty() ? "*" : m, c, true));
            }
            Store.saveScripts();
            injectActivePageNow();
            userscriptsDialog();
        }, L10n.tr("close"), null), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        cardDialog(body);
    }

    private void perfDiagnosticsDialog() {
        LinearLayout l = dialogList();
        long freeMb = Runtime.getRuntime().freeMemory() / (1024 * 1024);
        long totalMb = Runtime.getRuntime().totalMemory() / (1024 * 1024);
        addRow(l, row("Turbo + Lite Engine", (App.liteMode ? "ARMv7 Lite ON" : (App.turboMode ? "Turbo ON (GPU + RAM Cache)" : "Standard")), null));
        if (App.lowRamDevice) addRow(l, row(L10n.tr("low_ram_opt"), "maxKeepAlive=" + App.maxKeepAlive, null));
        addRow(l, row("Last Page Load", App.lastPageLoadMs + " ms", null));
        addRow(l, row("Blocked Trackers", String.valueOf(App.blockedTotal), null));
        addRow(l, row("Keep-Alive WebViews", App.tabs.size() + " tabs (max live " + App.maxKeepAlive + ")", null));
        addRow(l, row("Java Heap", (totalMb - freeMb) + " MB used / " + totalMb + " MB", null));
        addRow(l, row(L10n.tr("shred_data"), L10n.tr("clear_cache"), v -> { shredAllBrowsingData(); dismissSheet(); }));
        LinearLayout body = Theme.sheet(this);
        addSafely(body, Theme.header(this, L10n.tr("perf_diag"), R.drawable.ic_bolt, v -> dismissSheet()));
        addSafely(body, scroll(l));
        addSafely(body, Theme.rule(this));
        addSafely(body, footer(L10n.tr("close"), null, null, null),
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        cardDialog(body);
    }

    private void superAppTabDialog(final String sec) {
        LinearLayout l = dialogList();
        LinearLayout tabsRow = new LinearLayout(this);
        tabsRow.setOrientation(LinearLayout.HORIZONTAL);
        Theme.pad(tabsRow, dp(4), dp(2), dp(4), dp(8));
        String[][] sections = new String[][]{
            { "notes", L10n.tr("notes_scratch") },
            { "rss", "RSS / Pocket" },
            { "files", "Files" },
            { "monitor", "Monitor" },
            { "net", "DoH / App" }
        };
        for (final String[] s : sections) {
            boolean act = s[0].equals(sec);
            TextView b = Theme.actionBtn(this, s[1], act ? Theme.ACCENT : Theme.SURFACE2,
                    act ? Color.WHITE : Theme.MUTED, v -> superAppTabDialog(s[0]));
            b.setTextSize(10f);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.rightMargin = dp(3);
            addSafely(tabsRow, b, lp);
        }
        addSafely(l, tabsRow);

        if ("notes".equals(sec)) {
            final EditText titleInp = field("", "Title", false);
            final EditText bodyInp = field("", "Note text...", false);
            bodyInp.setSingleLine(false);
            bodyInp.setMinLines(2);
            addSafely(l, titleInp);
            addSafely(l, bodyInp);
            addRow(l, rowX("+ " + L10n.tr("save_note"), L10n.tr("notes_scratch"), "+", Theme.ACCENT, v -> {
                if (bodyInp.getText().toString().trim().isEmpty() && titleInp.getText().toString().trim().isEmpty()) return;
                ProTools.upsertNote("", titleInp.getText().toString().trim(), bodyInp.getText().toString(), "");
                superAppTabDialog("notes");
            }, null));
            synchronized (ProTools.notes) {
                for (final ProTools.NoteEntry n : new ArrayList<>(ProTools.notes)) {
                    addRow(l, rowX(n.title, n.body, "✎", Theme.ACCENT,
                            v -> { ProTools.setClipboardText(this, n.body); Toast.makeText(this, L10n.tr("copied"), Toast.LENGTH_SHORT).show(); },
                            v -> { ProTools.deleteNote(n.id); superAppTabDialog("notes"); }));
                }
            }
        } else if ("rss".equals(sec)) {
            final EditText feedInp = field("", "https://hnrss.org/frontpage", false);
            addSafely(l, feedInp);
            addRow(l, rowX("+ " + L10n.tr("add") + " RSS / " + L10n.tr("reload"), ProTools.feeds.size() + " feeds", "↻", Theme.ACCENT, v -> {
                String u = feedInp.getText().toString().trim();
                if (!u.isEmpty()) ProTools.addFeedSub(u, "");
                new Thread(() -> {
                    ProTools.refreshFeedsSync(12);
                    App.main.post(() -> {
                        Toast.makeText(MainActivity.this, L10n.tr("feeds_refreshed"), Toast.LENGTH_SHORT).show();
                        superAppTabDialog("rss");
                    });
                }).start();
            }, null));
            final WebView cw = currentWeb();
            if (cw != null && cw.getUrl() != null && cw.getUrl().startsWith("http")) {
                addRow(l, rowX("+ " + L10n.tr("save_readlater"), cw.getTitle(), "★", Theme.SUCCESS, v -> {
                    final String u = cw.getUrl();
                    final String t = cw.getTitle();
                    cw.evaluateJavascript("(function(){return document.body?document.body.innerText.slice(0,12000):''})()", val -> {
                        ProTools.addReadLater(u, t, val == null ? "" : val);
                        Toast.makeText(MainActivity.this, L10n.tr("done"), Toast.LENGTH_SHORT).show();
                        superAppTabDialog("rss");
                    });
                }, null));
            }
            synchronized (ProTools.articlesCache) {
                int c = 0;
                for (final ProTools.FeedArticle a : new ArrayList<>(ProTools.articlesCache)) {
                    if (c++ >= 12) break;
                    addRow(l, rowX(a.title, a.feedTitle + " · " + a.summary, "📰", Theme.ACCENT, v -> {
                        if (a.link != null && !a.link.isEmpty()) { dismissSheet(); setMode("browser"); newTab(a.link, false); }
                    }, null));
                }
            }
            synchronized (ProTools.readLater) {
                for (final ProTools.ReadItem rl : new ArrayList<>(ProTools.readLater)) {
                    addRow(l, rowX("Pocket: " + rl.title, rl.url, "📖", Theme.WARN,
                            v -> { if (!rl.url.isEmpty()) { dismissSheet(); setMode("browser"); newTab(rl.url, false); } },
                            v -> { ProTools.deleteReadLater(rl.id); superAppTabDialog("rss"); }));
                }
            }
        } else if ("files".equals(sec)) {
            final EditText fnInp = field("", "note.txt", false);
            final EditText fcInp = field("", "File contents...", false);
            fcInp.setSingleLine(false);
            fcInp.setMinLines(2);
            addSafely(l, fnInp);
            addSafely(l, fcInp);
            addRow(l, rowX("+ " + L10n.tr("save"), L10n.tr("workspace_files"), "+", Theme.ACCENT, v -> {
                String fn = fnInp.getText().toString().trim();
                if (!fn.isEmpty()) { ProTools.writeWorkspaceFile(this, fn, fcInp.getText().toString()); superAppTabDialog("files"); }
            }, null));
            try {
                org.json.JSONArray fa = ProTools.listWorkspaceFiles(this);
                for (int i = 0; i < fa.length(); i++) {
                    org.json.JSONObject fo = fa.optJSONObject(i);
                    if (fo == null) continue;
                    final String nm = fo.optString("name", "");
                    addRow(l, rowX(nm, fo.optLong("bytes", 0) + " B", "📄", Theme.MUTED,
                            v -> { fnInp.setText(nm); String c = ProTools.readWorkspaceFile(this, nm); if (c != null) fcInp.setText(c); },
                            v -> { ProTools.deleteWorkspaceFile(this, nm); superAppTabDialog("files"); }));
                }
            } catch (Exception ignored) { }
        } else if ("monitor".equals(sec)) {
            final EditText urlInp = field("", "https://...", false);
            final EditText kwInp = field("", "Optional keyword to watch", false);
            addSafely(l, urlInp);
            addSafely(l, kwInp);
            addRow(l, rowX("+ " + L10n.tr("add") + " Watch / " + L10n.tr("check_now"), ProTools.monitors.size() + " rules", "⏱", Theme.ACCENT, v -> {
                String u = urlInp.getText().toString().trim();
                if (!u.isEmpty()) ProTools.addMonitor("", u, kwInp.getText().toString().trim(), 15);
                new Thread(() -> {
                    int ch = ProTools.runMonitorChecks(MainActivity.this, true);
                    App.main.post(() -> {
                        Toast.makeText(MainActivity.this, "Checked (" + ch + " changed)", Toast.LENGTH_SHORT).show();
                        superAppTabDialog("monitor");
                    });
                }).start();
            }, null));
            synchronized (ProTools.monitors) {
                for (final ProTools.MonitorRule m : new ArrayList<>(ProTools.monitors)) {
                    addRow(l, rowX((m.changed ? "🔔 " : "") + m.name, m.url, "👁", m.changed ? Theme.WARN : Theme.MUTED,
                            v -> { if (!m.url.isEmpty()) { dismissSheet(); setMode("browser"); newTab(m.url, false); } },
                            v -> { ProTools.deleteMonitor(m.id); superAppTabDialog("monitor"); }));
                }
            }
        } else {
            final WebView cw = currentWeb();
            if (cw != null && cw.getUrl() != null && cw.getUrl().startsWith("http")) {
                addRow(l, rowX(L10n.tr("pin_webapp"), cw.getTitle(), "📲", Theme.SUCCESS, v -> {
                    ProTools.pinWebAppShortcut(this, cw.getTitle(), cw.getUrl());
                    Toast.makeText(this, L10n.tr("shortcut_pinned"), Toast.LENGTH_SHORT).show();
                    dismissSheet();
                }, null));
            }
            addRow(l, rowX("DoH: " + ProTools.dohProvider, L10n.tr("doh_network"), "🔒", Theme.ACCENT, v -> {
                String[] modes = new String[]{ "off", "cloudflare", "google", "quad9" };
                int cur = 0;
                for (int i = 0; i < modes.length; i++) if (modes[i].equals(ProTools.dohProvider)) { cur = i; break; }
                ProTools.dohProvider = modes[(cur + 1) % modes.length];
                ProTools.saveNetworkPrefs();
                superAppTabDialog("net");
            }, null));
            addRow(l, rowX(L10n.tr("clipboard"), L10n.tr("sel_copy"), "📋", Theme.MUTED, v -> {
                String clip = ProTools.getClipboardText(this);
                Toast.makeText(this, clip.isEmpty() ? "(empty)" : (clip.length() > 60 ? clip.substring(0, 60) + "…" : clip), Toast.LENGTH_SHORT).show();
            }, null));
        }

        LinearLayout body = Theme.sheet(this);
        addSafely(body, Theme.header(this, L10n.tr("super_hub"), R.drawable.ic_bolt, v -> dismissSheet()));
        addSafely(body, scroll(l));
        addSafely(body, Theme.rule(this));
        addSafely(body, footer(L10n.tr("close"), null, null, null),
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        cardDialog(body);
    }

    // ---- v4.8 Page Contextual Actions, Element Picker, Split AI/Presets, Site Recipes & CLI ----

    public void highlightSelectionOnCurrentPage(final String snippet) {
        WebView w = currentWeb();
        if (w == null || snippet == null || snippet.trim().length() < 2) return;
        String url = w.getUrl() != null ? w.getUrl() : "";
        String cleanUrl = AiHub.cleanUrl(url);
        synchronized (App.pageHighlights) {
            ArrayList<String> list = App.pageHighlights.get(cleanUrl);
            if (list == null) { list = new ArrayList<>(); App.pageHighlights.put(cleanUrl, list); }
            if (!list.contains(snippet)) list.add(snippet);
        }
        Store.saveHighlights();
        w.evaluateJavascript("if(window.TW&&TW.highlightText)TW.highlightText(" + JSONObject.quote(snippet) + ")", null);
        Toast.makeText(this, L10n.tr("highlight_sel"), Toast.LENGTH_SHORT).show();
    }

    private void replaySavedHighlights(WebView w, String url) {
        if (w == null || url == null || !url.startsWith("http")) return;
        String cleanUrl = AiHub.cleanUrl(url);
        ArrayList<String> copy = null;
        synchronized (App.pageHighlights) {
            ArrayList<String> list = App.pageHighlights.get(cleanUrl);
            if (list != null && !list.isEmpty()) copy = new ArrayList<>(list);
        }
        if (copy == null) return;
        for (String ph : copy) {
            w.evaluateJavascript("if(window.TW&&TW.highlightText)TW.highlightText(" + JSONObject.quote(ph) + ")", null);
        }
    }

    private void hitContextMenuDialog(final String extraUrl, final boolean isImage) {
        LinearLayout l = dialogList();
        TextView prev = Theme.text(this, extraUrl.length() > 140 ? extraUrl.substring(0, 140) + "…" : extraUrl, Theme.MUTED, 11.5f);
        Theme.pad(prev, dp(10), dp(4), dp(10), dp(8));
        addSafely(l, prev);

        if (isImage) {
            addRow(l, rowX(L10n.tr("save_media"), "Image / Media", "↓", Theme.SUCCESS, v -> {
                enqueueMediaDownload(extraUrl, "TVAgent_Image", "jpg");
                dismissSheet();
            }, null));
            addRow(l, rowX(L10n.tr("copy_url"), extraUrl, "📋", Theme.ACCENT, v -> {
                ProTools.setClipboardText(this, extraUrl);
                Toast.makeText(this, L10n.tr("copied"), Toast.LENGTH_SHORT).show();
                dismissSheet();
            }, null));
        }
        addRow(l, rowX(L10n.tr("open_bg_tab"), extraUrl, "+", Theme.ACCENT, v -> {
            dismissSheet();
            if (!"browser".equals(App.mode)) setMode("browser");
            Tab bg = new Tab(App.tabSeq++);
            bg.url = extraUrl;
            synchronized (App.tabs) { App.tabs.add(bg); }
            Store.saveTabs();
            Toast.makeText(this, L10n.tr("new_tab"), Toast.LENGTH_SHORT).show();
        }, null));
        addRow(l, rowX(L10n.tr("open_split_opp"), "Opposite Split Pane", "◫", Theme.ACCENT, v -> {
            dismissSheet();
            String target = (App.focus.equals("top")) ? "bottom" : "top";
            if (!"split".equals(App.mode)) setMode("split");
            Pane p = "bottom".equals(target) ? App.bottom : App.top;
            if (p != null) {
                p.sleeping = false;
                if (p.wv != null) p.wv.loadUrl(extraUrl);
                p.lastUrl = extraUrl;
            }
        }, null));
        addRow(l, rowX(L10n.tr("new_incognito"), extraUrl, "👁", Theme.MUTED, v -> {
            dismissSheet();
            setMode("browser");
            newTab(extraUrl, true);
        }, null));
        addRow(l, rowX(L10n.tr("clean_copy_url"), AiHub.cleanUrl(extraUrl), "✂", Theme.ACCENT, v -> {
            ProTools.setClipboardText(this, AiHub.cleanUrl(extraUrl));
            Toast.makeText(this, L10n.tr("copied"), Toast.LENGTH_SHORT).show();
            dismissSheet();
        }, null));
        addRow(l, rowX(L10n.tr("save_readlater"), extraUrl, "★", Theme.WARN, v -> {
            ProTools.addReadLater(extraUrl, extraUrl, "");
            Toast.makeText(this, L10n.tr("done"), Toast.LENGTH_SHORT).show();
            dismissSheet();
        }, null));
        addRow(l, rowX(L10n.tr("element_picker"), L10n.tr("pick_hint"), "⌖", Theme.ACCENT, v -> {
            dismissSheet();
            startElementPicker();
        }, null));

        LinearLayout body = Theme.sheet(this);
        addSafely(body, Theme.header(this, isImage ? "Image Context" : "Link Context", R.drawable.ic_link, v -> dismissSheet()));
        addSafely(body, scroll(l));
        cardDialog(body);
    }

    public void startElementPicker() {
        WebView w = currentWeb();
        if (w == null) { Toast.makeText(this, L10n.tr("no_page"), Toast.LENGTH_SHORT).show(); return; }
        elementPickerActive = !elementPickerActive;
        w.evaluateJavascript("if(window.TW&&TW.pickMode)TW.pickMode(" + elementPickerActive + ")", null);
        updateActiveModesBanner();
        Toast.makeText(this, elementPickerActive ? L10n.tr("pick_hint") : (L10n.tr("element_picker") + ": " + L10n.tr("state_off")), Toast.LENGTH_SHORT).show();
    }

    private void pickedElementDialog(final String jsonStr) {
        elementPickerActive = false;
        updateActiveModesBanner();
        try {
            JSONObject o = new JSONObject(jsonStr);
            final String sel = o.optString("sel", "body");
            final String tag = o.optString("tag", "el");
            final String text = o.optString("text", "");
            final String href = o.optString("href", "");
            final String src = o.optString("src", "");
            final String url = o.optString("url", "");

            LinearLayout l = dialogList();
            TextView meta = Theme.text(this, "<" + tag + "> " + sel + "\n" + (text.length() > 140 ? text.substring(0, 140) + "…" : text), Theme.MUTED, 11.5f);
            Theme.pad(meta, dp(10), dp(4), dp(10), dp(8));
            addSafely(l, meta);

            addRow(l, rowX(L10n.tr("hide_element"), sel, "🛡", Theme.DANGER, v -> {
                SoulEngine.addBlockedSelector(sel);
                injectActivePageNow();
                Toast.makeText(this, L10n.tr("done"), Toast.LENGTH_SHORT).show();
                dismissSheet();
            }, null));
            addRow(l, rowX("Copy CSS Selector", sel, "📋", Theme.ACCENT, v -> {
                ProTools.setClipboardText(this, sel);
                Toast.makeText(this, L10n.tr("copied"), Toast.LENGTH_SHORT).show();
                dismissSheet();
            }, null));
            if (!text.isEmpty()) {
                addRow(l, rowX(L10n.tr("ask_ai_sel"), L10n.tr("send_to_ai"), "⚡", Theme.ACCENT, v -> {
                    dismissSheet();
                    sendTextToAiPaneOrDialog(text);
                }, null));
                addRow(l, rowX(L10n.tr("highlight_sel"), text, "🖍", Theme.WARN, v -> {
                    highlightSelectionOnCurrentPage(text.length() > 80 ? text.substring(0, 80) : text);
                    dismissSheet();
                }, null));
            }
            addRow(l, rowX(L10n.tr("make_recipe"), "Save API endpoint for " + sel, "⚙", Theme.SUCCESS, v -> {
                ProTools.upsertRecipe("", "site_" + System.currentTimeMillis() % 10000, url, "GET", sel, "", "json", 60);
                Toast.makeText(this, L10n.tr("done"), Toast.LENGTH_SHORT).show();
                dismissSheet();
                recipesAndCliDialog("recipes");
            }, null));
            if (!href.isEmpty()) {
                addRow(l, rowX("Link Context Actions", href, "🔗", Theme.ACCENT, v -> {
                    dismissSheet();
                    hitContextMenuDialog(href, false);
                }, null));
            }
            if (!src.isEmpty()) {
                addRow(l, rowX(L10n.tr("save_media"), src, "↓", Theme.SUCCESS, v -> {
                    enqueueMediaDownload(src, "Picked_Media", "jpg");
                    dismissSheet();
                }, null));
            }

            LinearLayout body = Theme.sheet(this);
            addSafely(body, Theme.header(this, L10n.tr("element_picker"), R.drawable.ic_search, v -> dismissSheet()));
            addSafely(body, scroll(l));
            cardDialog(body);
        } catch (Exception ignored) { }
    }

    private void sendTextToAiPaneOrDialog(final String text) {
        if ("split".equals(App.mode) && App.bottom != null && App.bottom.wv != null && !App.bottom.sleeping) {
            App.bottom.wv.evaluateJavascript("if(window.TW&&TW.unifiedAiAsk)TW.unifiedAiAsk(" + JSONObject.quote(text) + ",false)", res -> {
                if (res != null && res.contains("\"ok\":true")) {
                    Toast.makeText(MainActivity.this, L10n.tr("send_to_ai") + " ✓", Toast.LENGTH_SHORT).show();
                } else {
                    ProTools.setClipboardText(MainActivity.this, text);
                    Toast.makeText(MainActivity.this, L10n.tr("copied") + " (Paste in AI pane)", Toast.LENGTH_SHORT).show();
                }
            });
            return;
        }
        ProTools.setClipboardText(this, text);
        splitPresetsAndAiDialog("ai");
    }

    public void broadcastPromptBothPanes(final String prompt) {
        if (prompt == null || prompt.trim().isEmpty()) return;
        if (!"split".equals(App.mode)) setMode("split");
        String quoted = JSONObject.quote(prompt);
        if (App.top != null && App.top.wv != null) {
            App.top.wv.evaluateJavascript("if(window.TW&&TW.unifiedAiAsk)TW.unifiedAiAsk(" + quoted + ",true)", null);
        }
        if (App.bottom != null && App.bottom.wv != null && !App.bottom.sleeping) {
            App.bottom.wv.evaluateJavascript("if(window.TW&&TW.unifiedAiAsk)TW.unifiedAiAsk(" + quoted + ",true)", null);
        }
        Toast.makeText(this, L10n.tr("broadcast_ai") + " ✓", Toast.LENGTH_SHORT).show();
    }

    private void splitPresetsAndAiDialog(final String tabSec) {
        LinearLayout l = dialogList();
        LinearLayout tabsRow = new LinearLayout(this);
        tabsRow.setOrientation(LinearLayout.HORIZONTAL);
        Theme.pad(tabsRow, dp(4), dp(2), dp(4), dp(8));
        for (final String[] s : new String[][]{ { "presets", L10n.tr("split_presets") }, { "ai", L10n.tr("ask_ai") } }) {
            boolean act = s[0].equals(tabSec);
            TextView b = Theme.actionBtn(this, s[1], act ? Theme.ACCENT : Theme.SURFACE2, act ? Color.WHITE : Theme.MUTED,
                    v -> splitPresetsAndAiDialog(s[0]));
            b.setTextSize(10.5f);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.rightMargin = dp(4);
            addSafely(tabsRow, b, lp);
        }
        addSafely(l, tabsRow);

        if ("presets".equals(tabSec)) {
            final EditText nameInp = field("", "Preset Name", false);
            addSafely(l, nameInp);
            addRow(l, rowX("+ " + L10n.tr("save_preset"), "Top + Bottom URLs", "+", Theme.SUCCESS, v -> {
                String nm = nameInp.getText().toString().trim();
                if (nm.isEmpty()) nm = "Pair " + (ProTools.splitPresets.size() + 1);
                String tu = App.top != null && App.top.lastUrl != null ? App.top.lastUrl : "";
                String bu = App.bottom != null && App.bottom.lastUrl != null ? App.bottom.lastUrl : "";
                ProTools.addSplitPreset(nm, tu, bu, App.split);
                splitPresetsAndAiDialog("presets");
            }, null));
            addRow(l, rowX(L10n.tr("auto_freeze") + ": " + (App.autoFreezeSec > 0 ? App.autoFreezeSec + "s" : "OFF"),
                    L10n.tr("ram_note"), "❄", App.autoFreezeSec > 0 ? Theme.SUCCESS : Theme.MUTED, v -> {
                        App.autoFreezeSec = App.autoFreezeSec == 0 ? 180 : (App.autoFreezeSec == 180 ? 60 : 0);
                        Store.saveSettings();
                        splitPresetsAndAiDialog("presets");
                    }, null));
            synchronized (ProTools.splitPresets) {
                for (final ProTools.SplitPreset p : new ArrayList<>(ProTools.splitPresets)) {
                    addRow(l, rowX(p.name, p.topUrl + "  +  " + p.bottomUrl, "◫", Theme.ACCENT, v -> {
                        dismissSheet();
                        setMode("split");
                        setSplitRatio(p.ratio);
                        if (App.top != null && App.top.wv != null && !p.topUrl.isEmpty()) App.top.wv.loadUrl(p.topUrl);
                        if (App.bottom != null && App.bottom.wv != null && !p.bottomUrl.isEmpty()) {
                            App.bottom.sleeping = false;
                            App.bottom.wv.loadUrl(p.bottomUrl);
                        }
                    }, v -> { ProTools.deleteSplitPreset(p.id); splitPresetsAndAiDialog("presets"); }));
                }
            }
        } else {
            final EditText prInp = field("", "Prompt for AI Pane / Both Panes...", false);
            prInp.setSingleLine(false);
            prInp.setMinLines(2);
            addSafely(l, prInp);
            addRow(l, rowX("⚡ " + L10n.tr("send_to_ai"), "Extract Top Readable Page -> Bottom AI", "→", Theme.ACCENT, v -> {
                WebView tw = "split".equals(App.mode) && App.top != null ? App.top.wv : currentWeb();
                if (tw == null) return;
                tw.evaluateJavascript("(function(){var r=window.TW&&TW.readable?TW.readable(4000):null;return r?('Context from '+r.url+':\\n'+r.text):document.body.innerText.slice(0,4000)})()", val -> {
                    try {
                        String decoded = new org.json.JSONArray("[" + val + "]").optString(0, "");
                        prInp.setText(decoded);
                        if ("split".equals(App.mode) && App.bottom != null && App.bottom.wv != null) {
                            App.bottom.wv.evaluateJavascript("if(window.TW&&TW.unifiedAiAsk)TW.unifiedAiAsk(" + JSONObject.quote(decoded) + ",false)", null);
                        }
                    } catch (Exception ignored) { }
                });
            }, null));
            addRow(l, rowX("📡 " + L10n.tr("broadcast_ai"), "Send same prompt to Top + Bottom panes", "⚡", Theme.WARN, v -> {
                String txt = prInp.getText().toString().trim();
                if (!txt.isEmpty()) {
                    dismissSheet();
                    broadcastPromptBothPanes(txt);
                }
            }, null));
            addSafely(l, Theme.section(this, L10n.tr("prompt_snippets")));
            synchronized (ProTools.snippets) {
                for (final ProTools.PromptSnippet sn : new ArrayList<>(ProTools.snippets)) {
                    addRow(l, rowX(sn.name, sn.template, "✎", Theme.SUCCESS, v -> {
                        WebView cw = currentWeb();
                        String curUrl = cw != null && cw.getUrl() != null ? cw.getUrl() : "";
                        String expanded = ProTools.expandPromptTemplate(sn.template, App.selectionText, "", curUrl, "");
                        prInp.setText(expanded);
                    }, null));
                }
            }
        }

        LinearLayout body = Theme.sheet(this);
        addSafely(body, Theme.header(this, L10n.tr("split_presets"), R.drawable.ic_layout, v -> dismissSheet()));
        addSafely(body, scroll(l));
        cardDialog(body);
    }

    private void recipesAndCliDialog(final String tabSec) {
        LinearLayout l = dialogList();
        LinearLayout tabsRow = new LinearLayout(this);
        tabsRow.setOrientation(LinearLayout.HORIZONTAL);
        Theme.pad(tabsRow, dp(4), dp(2), dp(4), dp(8));
        for (final String[] s : new String[][]{ { "recipes", "Site Recipes" }, { "xhr", "XHR->cURL" }, { "cli", "CLI Script" } }) {
            boolean act = s[0].equals(tabSec);
            TextView b = Theme.actionBtn(this, s[1], act ? Theme.ACCENT : Theme.SURFACE2, act ? Color.WHITE : Theme.MUTED,
                    v -> recipesAndCliDialog(s[0]));
            b.setTextSize(10f);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.rightMargin = dp(3);
            addSafely(tabsRow, b, lp);
        }
        addSafely(l, tabsRow);

        if ("recipes".equals(tabSec)) {
            final EditText rName = field("", "Recipe name (e.g. price_feed)", false);
            final EditText rUrl = field(currentWeb() != null && currentWeb().getUrl() != null ? currentWeb().getUrl() : "https://news.ycombinator.com", "https://...", false);
            final EditText rSel = field("h1,h2,h3,.titleline>a", "CSS Selector", false);
            addSafely(l, rName); addSafely(l, rUrl); addSafely(l, rSel);
            addRow(l, rowX("+ Create Site API Recipe", "GET http://127.0.0.1:" + App.port + "/recipes?action=run&name=...", "+", Theme.SUCCESS, v -> {
                ProTools.upsertRecipe("", rName.getText().toString(), rUrl.getText().toString(), "GET", rSel.getText().toString(), "", "json", 60);
                recipesAndCliDialog("recipes");
            }, null));
            synchronized (ProTools.recipes) {
                for (final ProTools.SiteRecipe r : new ArrayList<>(ProTools.recipes)) {
                    addRow(l, rowX(r.name + " [" + r.format + "]", r.selector + " · " + r.url, "▶ Run", Theme.ACCENT, v -> {
                        WebView w = currentWeb();
                        if (w != null) {
                            w.evaluateJavascript("TW.extractByRecipe(" + JSONObject.quote(r.selector) + "," + JSONObject.quote(r.regex) + ",25)", res -> {
                                Toast.makeText(MainActivity.this, "Extracted recipe: " + r.name, Toast.LENGTH_SHORT).show();
                                if (res != null) ProTools.setClipboardText(MainActivity.this, res);
                            });
                        }
                    }, v -> { ProTools.deleteRecipe(r.id); recipesAndCliDialog("recipes"); }));
                }
            }
        } else if ("xhr".equals(tabSec)) {
            org.json.JSONArray xArr = ProTools.listXhrCapturesJson();
            if (xArr.length() == 0) addRow(l, row("No XHR/fetch requests captured yet", "Browse any web app to capture API calls", null));
            for (int i = xArr.length() - 1; i >= 0 && i >= xArr.length() - 25; i--) {
                org.json.JSONObject jo = xArr.optJSONObject(i);
                if (jo == null) continue;
                final String curl = jo.optString("curl", "");
                addRow(l, rowX(jo.optString("method", "GET") + " [" + jo.optInt("status", 0) + "] " + jo.optString("url", ""),
                        curl, "Copy cURL", Theme.ACCENT, v -> {
                            ProTools.setClipboardText(this, curl);
                            Toast.makeText(this, L10n.tr("copied"), Toast.LENGTH_SHORT).show();
                        }, null));
            }
        } else {
            final String script = ProTools.generateCliScript(App.port, App.bridgeToken, App.evalToken);
            TextView tv = Theme.text(this, script, Theme.TEXT, 10.5f);
            tv.setTypeface(Typeface.MONOSPACE);
            tv.setTextIsSelectable(true);
            Theme.pad(tv, dp(10), dp(8), dp(10), dp(8));
            tv.setBackground(Theme.card(Theme.SURFACE2, Theme.BORDER, 10, this));
            addSafely(l, tv);
            addRow(l, rowX(L10n.tr("export_cli"), "Copy python3 tvagent CLI to clipboard", "📋", Theme.SUCCESS, v -> {
                ProTools.setClipboardText(this, script);
                Toast.makeText(this, L10n.tr("copied"), Toast.LENGTH_SHORT).show();
            }, null));
        }

        LinearLayout body = Theme.sheet(this);
        addSafely(body, Theme.header(this, L10n.tr("site_recipes"), R.drawable.ic_bolt, v -> dismissSheet()));
        addSafely(body, scroll(l));
        cardDialog(body);
    }

    @Override protected void onDestroy() {
        App.activity = null;
        if (ttsEngine != null) {
            try { ttsEngine.stop(); ttsEngine.shutdown(); } catch (Exception ignored) { }
            ttsEngine = null;
        }
        super.onDestroy();
    }

    private Uri maybeStripExifUri(Uri uri) {
        if (uri == null || !TransferEngine.stripExif) return uri;
        try {
            String mime = getContentResolver().getType(uri);
            String str = uri.toString().toLowerCase(java.util.Locale.US);
            boolean isJpg = (mime != null && (mime.contains("jpeg") || mime.contains("jpg"))) || str.endsWith(".jpg") || str.endsWith(".jpeg");
            if (!isJpg) return uri;
            InputStream is = getContentResolver().openInputStream(uri);
            if (is == null) return uri;
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = is.read(buf)) != -1 && bos.size() < TransferEngine.maxUploadMb * 1024L * 1024L) {
                bos.write(buf, 0, n);
            }
            is.close();
            byte[] clean = TransferEngine.stripJpegExif(bos.toByteArray());
            java.io.File out = new java.io.File(getCacheDir(), "clean_" + System.currentTimeMillis() + ".jpg");
            java.io.FileOutputStream fos = new java.io.FileOutputStream(out);
            fos.write(clean);
            fos.close();
            return Uri.fromFile(out);
        } catch (Throwable ignored) {}
        return uri;
    }

    private boolean openRichUploadChooser(ValueCallback<Uri[]> cb, WebChromeClient.FileChooserParams params) {
        if (filePathCallback != null) filePathCallback.onReceiveValue(null);
        filePathCallback = cb;
        fileAllowMultiple = params != null && params.getMode() == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE;

        LinearLayout l = dialogList();
        addRow(l, rowX("System File Picker" + (fileAllowMultiple ? " (Multi)" : ""),
                "EXIF Privacy Strip: " + (TransferEngine.stripExif ? "ON" : "OFF"), "📁", Theme.ACCENT, v -> {
                    dismissSheet();
                    Intent i = new Intent(Intent.ACTION_GET_CONTENT);
                    i.addCategory(Intent.CATEGORY_OPENABLE);
                    i.setType("*/*");
                    if (fileAllowMultiple) i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
                    try { startActivityForResult(Intent.createChooser(i, "Choose file"), FILE_REQ); }
                    catch (Exception e) {
                        if (filePathCallback != null) { filePathCallback.onReceiveValue(null); filePathCallback = null; }
                    }
                }, null));

        java.util.List<TransferEngine.DownloadTask> tasks = TransferEngine.snapshotTasks();
        if (!tasks.isEmpty()) {
            addSafely(l, Theme.section(this, "Recent Turbo Downloads"));
            for (final TransferEngine.DownloadTask t : tasks) {
                if (!"done".equals(t.status)) continue;
                final java.io.File f = new java.io.File(t.destPath);
                if (!f.exists()) continue;
                addRow(l, rowX(t.filename, (f.length() / 1024L) + " KB", "↑", Theme.SUCCESS, v -> {
                    if (filePathCallback != null) {
                        filePathCallback.onReceiveValue(new Uri[]{ Uri.fromFile(f) });
                        filePathCallback = null;
                    }
                    dismissSheet();
                }, null));
            }
        }

        java.io.File wsDir = ProTools.workspaceDir(this);
        java.io.File[] wsFiles = wsDir != null ? wsDir.listFiles() : null;
        if (wsFiles != null && wsFiles.length > 0) {
            addSafely(l, Theme.section(this, L10n.tr("workspace_files")));
            for (final java.io.File f : wsFiles) {
                if (f == null || !f.isFile()) continue;
                addRow(l, rowX(f.getName(), (f.length() / 1024L) + " KB", "📄", Theme.ACCENT, v -> {
                    if (filePathCallback != null) {
                        filePathCallback.onReceiveValue(new Uri[]{ Uri.fromFile(f) });
                        filePathCallback = null;
                    }
                    dismissSheet();
                }, null));
            }
        }

        addRow(l, rowX("⚙ " + L10n.tr("rich_upload"), "Configure EXIF strip & max upload MB", "⚙", Theme.WARN, v -> {
            if (filePathCallback != null) { filePathCallback.onReceiveValue(null); filePathCallback = null; }
            dismissSheet();
            transferSettingsDialog();
        }, null));

        LinearLayout body = Theme.sheet(this);
        addSafely(body, Theme.header(this, L10n.tr("rich_upload"), R.drawable.ic_download, v -> {
            if (filePathCallback != null) { filePathCallback.onReceiveValue(null); filePathCallback = null; }
            dismissSheet();
        }));
        addSafely(body, scroll(l));
        cardDialog(body);
        return true;
    }

    private void openSectionSettings(String key) {
        if ("stealth".equals(key) || "stealthEngine".equals(key)) { stealthDialog(); return; }
        if ("downloads".equals(key) || "mediaSniffer".equals(key)) { transferSettingsDialog(); return; }
        if ("telegram".equals(key) || "telegramNative".equals(key)) { telegramSettingsDialog(); return; }
        if ("instagram".equals(key) || "instagramLite".equals(key)) { instagramSettingsDialog(); return; }
        if ("macros".equals(key) || "macrosVault".equals(key)) { macrosVaultDialog("macros"); return; }
        if ("soulCustomizer".equals(key) || "darkPage".equals(key)) { soulCustomizerDialog(); return; }
        if ("elementPicker".equals(key) || "elementBlocker".equals(key)) { elementBlockerDialog(); return; }
        if ("recipes".equals(key) || "xhrCapture".equals(key)) { recipesAndCliDialog("recipes"); return; }
        if ("splitPresets".equals(key) || "aiAsk".equals(key)) { splitPresetsAndAiDialog("presets"); return; }
        if ("superHub".equals(key)) { superAppTabDialog("notes"); return; }
        if ("customCssJs".equals(key)) { customInjectionDialog(); return; }
        if ("siteShield".equals(key) || "cleanCopy".equals(key)) { siteInfoDialog(); return; }
        if ("userscripts".equals(key)) { userscriptsDialog(); return; }
        if ("perf".equals(key)) { perfDiagnosticsDialog(); return; }
        if ("readerMode".equals(key)) { textSizeDialog(); return; }
        if ("translate".equals(key)) { translateDialog(); return; }
        if ("autoScroll".equals(key) || "tts".equals(key)) { superAppTabDialog("notes"); return; }
        if ("agentConnect".equals(key)) { agentConnectDialog(); return; }
        if ("bookmarks".equals(key)) { bookmarksDialog(); return; }
        if ("history".equals(key)) { historyDialog(); return; }
        if ("tabs".equals(key)) { tabSwitcher(); return; }
        settingsDialog();
    }

    private void stealthDialog() {
        LinearLayout l = dialogList();
        addSetting(l, switchRow("Clean Mobile UA (strip ; wv)", "Masks embedded WebView marker in HTTP & JS UA", StealthEngine.cleanMobileUa, on -> { StealthEngine.cleanMobileUa = on; Store.saveSettings(); }));
        addSetting(l, switchRow("Hide navigator.webdriver + userAgentData", "Aligns Chromium client hints & window.chrome", StealthEngine.hideWebdriver, on -> { StealthEngine.hideWebdriver = on; Store.saveSettings(); }));
        addSetting(l, switchRow("Hide window.TW & non-enumerable bridge", "Prevents bot-scripts scanning global enumerable keys", StealthEngine.hideTw, on -> { StealthEngine.hideTw = on; Store.saveSettings(); }));
        addSetting(l, switchRow("Early Stealth Injection (onPageStarted)", "Patches navigator before page anti-bot scripts execute", StealthEngine.earlyInject, on -> { StealthEngine.earlyInject = on; Store.saveSettings(); }));
        addSetting(l, switchRow("Strip X-Requested-With Header", "Suppresses app package leakage via safe reflection", StealthEngine.stripXrw, on -> { StealthEngine.stripXrw = on; Store.saveSettings(); }));
        addSetting(l, switchRow("Challenge-Safe Auto-Pause", "Pauses automation loops on Cloudflare/Turnstile/hCaptcha", StealthEngine.challengeSafe, on -> { StealthEngine.challengeSafe = on; Store.saveSettings(); }));
        addSetting(l, switchRow("Human Touch Jitter (±2.5px + variable ms)", "Humanizes AgentA11y tap coordinates & press duration", StealthEngine.humanJitter, on -> { StealthEngine.humanJitter = on; Store.saveSettings(); }));
        addSetting(l, switchRow("Human Curved Swipes (Quadratic Bezier)", "Adds slight natural arc to swipe gestures", StealthEngine.humanSwipe, on -> { StealthEngine.humanSwipe = on; Store.saveSettings(); }));
        addSetting(l, switchRow("XHR Capture Hook (" + (App.netCapOn ? "ON" : "OFF") + ")", "Keep OFF on 2GB RAM unless debugging site APIs", App.netCapOn, on -> { App.netCapOn = on; Store.saveSettings(); }));

        LinearLayout body = Theme.sheet(this);
        addSafely(body, Theme.header(this, L10n.tr("stealth_engine"), R.drawable.ic_shield, v -> dismissSheet()));
        addSafely(body, scroll(l));
        addSafely(body, Theme.rule(this));
        addSafely(body, footer(L10n.tr("done"), null, null, null),
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        cardDialog(body);
    }

    private void transferSettingsDialog() {
        LinearLayout l = dialogList();
        addSafely(l, Theme.section(this, "Download Threads (" + TransferEngine.defaultThreads + "x parallel)"));
        LinearLayout thRow = new LinearLayout(this);
        thRow.setOrientation(LinearLayout.HORIZONTAL);
        Theme.pad(thRow, dp(4), 0, dp(4), dp(8));
        for (final int n : new int[]{ 1, 2, 4, 6, 8 }) {
            boolean act = TransferEngine.defaultThreads == n;
            TextView b = Theme.actionBtn(this, n + "x", act ? Theme.ACCENT : Theme.SURFACE2, act ? Color.WHITE : Theme.MUTED, v -> {
                TransferEngine.defaultThreads = n;
                TransferEngine.saveConfig();
                transferSettingsDialog();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.rightMargin = dp(4);
            addSafely(thRow, b, lp);
        }
        addSafely(l, thRow);

        addSetting(l, switchRow("Use Turbo Multi-Thread Downloader", "Chunked Range downloads with Pause/Resume", TransferEngine.preferTurbo, on -> { TransferEngine.preferTurbo = on; TransferEngine.saveConfig(); }));
        addSetting(l, switchRow("Wi-Fi Only Transfers", "Pause downloads automatically on cellular data", TransferEngine.wifiOnly, on -> { TransferEngine.wifiOnly = on; TransferEngine.saveConfig(); }));
        addSetting(l, switchRow("Strip JPEG EXIF GPS/Camera Metadata", "Privacy scrub before uploading photos", TransferEngine.stripExif, on -> { TransferEngine.stripExif = on; TransferEngine.saveConfig(); }));

        addSafely(l, Theme.section(this, "Download Subfolder"));
        final EditText subInp = field(TransferEngine.customSubdir, "TVAgent", false);
        addSafely(l, subInp);

        LinearLayout body = Theme.sheet(this);
        addSafely(body, Theme.header(this, L10n.tr("turbo_dl"), R.drawable.ic_download, v -> dismissSheet()));
        addSafely(body, scroll(l));
        addSafely(body, Theme.rule(this));
        addSafely(body, footer(L10n.tr("save"), () -> {
            String dir = TransferEngine.sanitizeName(subInp.getText().toString().trim());
            if (!dir.isEmpty()) TransferEngine.customSubdir = dir;
            TransferEngine.saveConfig();
            Toast.makeText(this, L10n.tr("done"), Toast.LENGTH_SHORT).show();
        }, L10n.tr("close"), null),
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        cardDialog(body);
    }

    private void telegramSettingsDialog() {
        LinearLayout l = dialogList();
        addSafely(l, Theme.section(this, L10n.tr("telegraph") + " · Transport Mode"));
        LinearLayout mRow = new LinearLayout(this);
        mRow.setOrientation(LinearLayout.HORIZONTAL);
        Theme.pad(mRow, dp(4), 0, dp(4), dp(8));
        for (final String m : new String[]{ "bot", "tdlib", "web" }) {
            boolean act = m.equals(TelegramHub.preferredMode);
            TextView b = Theme.actionBtn(this, m.toUpperCase(java.util.Locale.US), act ? Theme.ACCENT : Theme.SURFACE2, act ? Color.WHITE : Theme.MUTED, v -> {
                TelegramHub.preferredMode = m;
                TelegramHub.saveConfig();
                telegramSettingsDialog();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.rightMargin = dp(4);
            addSafely(mRow, b, lp);
        }
        addSafely(l, mRow);

        addSetting(l, switchRow(L10n.tr("fullscreen_mode"), "Hide top/bottom browser chrome in Telegram", TelegramHub.tgFullscreen, on -> {
            TelegramHub.tgFullscreen = on;
            TelegramHub.saveConfig();
            syncFullscreenBars("telegram".equals(App.mode), "instagram".equals(App.mode));
        }));
        addSetting(l, switchRow(L10n.tr("ghost_mode"), "Hide read receipts, online status & typing indicator", TelegramHub.ghostMode, on -> {
            TelegramHub.ghostMode = on;
            TelegramHub.saveConfig();
            if (App.tgWebPane.wv != null) App.tgWebPane.wv.evaluateJavascript(TelegramHub.buildTelegraphWebJs(), null);
        }));
        addSetting(l, switchRow(L10n.tr("shell_cache"), "Persist Telegram Web bundles on disk & delta-sync only changed assets", TelegramHub.shellCacheEnabled, on -> {
            TelegramHub.shellCacheEnabled = on;
            TelegramHub.saveConfig();
        }));
        addSetting(l, switchRow("Lite Media Saver (Text-first)", "Optimized for ARMv7 2GB RAM", TelegramHub.liteMedia, on -> {
            TelegramHub.liteMedia = on;
            TelegramHub.saveConfig();
        }));

        addSafely(l, Theme.section(this, "Voice Playback Speed (" + TelegramHub.voiceSpeed + "x)"));
        LinearLayout vsRow = new LinearLayout(this);
        vsRow.setOrientation(LinearLayout.HORIZONTAL);
        Theme.pad(vsRow, dp(4), 0, dp(4), dp(8));
        for (final float sp : new float[]{ 1.0f, 1.25f, 1.5f, 2.0f }) {
            boolean act = Math.abs(TelegramHub.voiceSpeed - sp) < 0.05f;
            TextView b = Theme.actionBtn(this, sp + "x", act ? Theme.ACCENT : Theme.SURFACE2, act ? Color.WHITE : Theme.MUTED, v -> {
                TelegramHub.voiceSpeed = sp;
                TelegramHub.saveConfig();
                if (App.tgWebPane.wv != null) App.tgWebPane.wv.evaluateJavascript(TelegramHub.buildTelegraphWebJs(), null);
                telegramSettingsDialog();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.rightMargin = dp(4);
            addSafely(vsRow, b, lp);
        }
        addSafely(l, vsRow);

        org.json.JSONObject cStats = WebShellCache.statsJson(this);
        addRow(l, rowX(L10n.tr("delta_sync") + " (TG Shell Cache)", cStats.optInt("tgFiles", 0) + " files · " + cStats.optLong("tgKb", 0) + " KB · Hits " + cStats.optInt("cacheHits", 0), "↻", Theme.SUCCESS, v -> {
            new Thread(() -> {
                org.json.JSONObject r = WebShellCache.deltaSyncChannel(this, "tg");
                App.main.post(() -> Toast.makeText(this, "TG Delta Sync: " + r.optInt("updated", 0) + "/" + r.optInt("checked", 0) + " updated", Toast.LENGTH_SHORT).show());
            }, "tg-delta").start();
        }, v -> {
            WebShellCache.clearChannel(this, "tg");
            Toast.makeText(this, L10n.tr("clear_shell_cache"), Toast.LENGTH_SHORT).show();
            telegramSettingsDialog();
        }));

        addRow(l, rowX(L10n.tr("multi_account"), TelegramHub.accountsJson().length() + " profiles", "👤", Theme.ACCENT, v -> multiAccountTgDialog(), null));
        addRow(l, rowX(L10n.tr("bookmarks_msgs") + " & " + L10n.tr("auto_reply"), TelegramHub.bookmarksJson().length() + " saved · " + TelegramHub.autoRepliesJson().length() + " rules", "★", Theme.SUCCESS, v -> telegraphExtrasDialog(), null));

        addSafely(l, Theme.section(this, "Hidden Chats PIN Lock & Credentials"));
        final EditText pinInp = field(TelegramHub.hiddenPin, "PIN for Hidden Chats (optional)", false);
        final EditText tokInp = field(TelegramHub.botToken, "Bot Token (123456:ABC-DEF...)", false);
        final EditText apiIdInp = field(TelegramHub.apiId, "api_id (TDLib: " + (TelegramHub.probeTdlib(this) ? "LOADED ✓" : "Not present") + ")", false);
        final EditText apiHashInp = field(TelegramHub.apiHash, "api_hash (optional)", false);
        addSafely(l, pinInp);
        addSafely(l, tokInp);
        addSafely(l, apiIdInp);
        addSafely(l, apiHashInp);

        LinearLayout body = Theme.sheet(this);
        addSafely(body, Theme.header(this, L10n.tr("telegraph"), R.drawable.ic_telegram, v -> dismissSheet()));
        addSafely(body, scroll(l));
        addSafely(body, Theme.rule(this));
        addSafely(body, footer(L10n.tr("save"), () -> {
            TelegramHub.hiddenPin = pinInp.getText().toString().trim();
            TelegramHub.botToken = tokInp.getText().toString().trim();
            TelegramHub.apiId = apiIdInp.getText().toString().trim();
            TelegramHub.apiHash = apiHashInp.getText().toString().trim();
            TelegramHub.saveConfig();
            if ("telegram".equals(App.mode)) renderTelegramScreen();
            Toast.makeText(this, L10n.tr("done"), Toast.LENGTH_SHORT).show();
        }, L10n.tr("close"), null),
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        cardDialog(body);
    }

    private void multiAccountTgDialog() {
        LinearLayout l = dialogList();
        org.json.JSONArray accs = TelegramHub.accountsJson();
        for (int i = 0; i < accs.length(); i++) {
            final org.json.JSONObject a = accs.optJSONObject(i);
            if (a == null) continue;
            final String aid = a.optString("id", "");
            boolean cur = aid.equals(TelegramHub.activeAccountId);
            addRow(l, rowX((cur ? "✓ " : "") + a.optString("label", aid), a.optString("mode", "bot").toUpperCase(java.util.Locale.US), "⇄", cur ? Theme.SUCCESS : Theme.ACCENT, v -> {
                TelegramHub.switchAccount(aid);
                dismissSheet();
                if ("telegram".equals(App.mode)) renderTelegramScreen();
            }, null));
        }
        addSafely(l, Theme.section(this, "+ Add Telegram Account Profile"));
        final EditText lblInp = field("", "Profile Label (e.g. Work / Channel Bot)", false);
        final EditText tkInp = field("", "Bot Token (optional for Web mode)", false);
        addSafely(l, lblInp);
        addSafely(l, tkInp);
        LinearLayout body = Theme.sheet(this);
        addSafely(body, Theme.header(this, L10n.tr("multi_account"), R.drawable.ic_share, v -> dismissSheet()));
        addSafely(body, scroll(l));
        addSafely(body, footer(L10n.tr("add"), () -> {
            org.json.JSONObject created = TelegramHub.addAccount(lblInp.getText().toString(), TelegramHub.preferredMode, tkInp.getText().toString(), TelegramHub.apiId, TelegramHub.apiHash, "");
            TelegramHub.switchAccount(created.optString("id", ""));
            multiAccountTgDialog();
        }, L10n.tr("close"), null), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        cardDialog(body);
    }

    private void telegraphExtrasDialog() {
        LinearLayout l = dialogList();
        addSafely(l, Theme.section(this, L10n.tr("bookmarks_msgs")));
        org.json.JSONArray bms = TelegramHub.bookmarksJson();
        if (bms.length() == 0) addSafely(l, Theme.text(this, "Long-press or tap any message to bookmark", Theme.MUTED, 11.5f));
        for (int i = 0; i < bms.length(); i++) {
            final org.json.JSONObject b = bms.optJSONObject(i);
            if (b == null) continue;
            addRow(l, rowX(b.optString("sender", "Saved"), b.optString("text", ""), "➤", Theme.ACCENT, v -> {
                new Thread(() -> {
                    try { TelegramHub.forwardNoQuote(TelegramHub.activeChatId, b.optString("text", "")); } catch (Exception ignored) {}
                }).start();
                Toast.makeText(this, L10n.tr("forward_no_quote") + " ✓", Toast.LENGTH_SHORT).show();
            }, v -> {
                TelegramHub.toggleBookmarkMsg(b.optString("sender", ""), b.optString("text", ""), b.optString("chatId", ""));
                telegraphExtrasDialog();
            }));
        }
        addSafely(l, Theme.section(this, L10n.tr("auto_reply")));
        final EditText kwInp = field("", "Keyword (e.g. price)", false);
        final EditText repInp = field("", "Auto-reply text", false);
        addSafely(l, kwInp);
        addSafely(l, repInp);
        org.json.JSONArray ars = TelegramHub.autoRepliesJson();
        for (int i = 0; i < ars.length(); i++) {
            final org.json.JSONObject r = ars.optJSONObject(i);
            if (r == null) continue;
            addRow(l, rowX("If: " + r.optString("keyword", ""), "Reply: " + r.optString("reply", ""), "✕", Theme.DANGER, null, v -> {
                try {
                    TelegramHub.actionJson(this, new JSONObject().put("op", "deleteAutoReply").put("id", r.optString("id", "")));
                    telegraphExtrasDialog();
                } catch (Exception ignored) {}
            }));
        }
        LinearLayout body = Theme.sheet(this);
        addSafely(body, Theme.header(this, "Telegraph Tools", R.drawable.ic_sliders, v -> dismissSheet()));
        addSafely(body, scroll(l));
        addSafely(body, footer(L10n.tr("add") + " Rule", () -> {
            try {
                TelegramHub.actionJson(this, new JSONObject().put("op", "addAutoReply")
                        .put("keyword", kwInp.getText().toString()).put("reply", repInp.getText().toString()));
                telegraphExtrasDialog();
            } catch (Exception ignored) {}
        }, L10n.tr("close"), null), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        cardDialog(body);
    }

    private void instagramSettingsDialog() {
        LinearLayout l = dialogList();
        addSafely(l, Theme.section(this, L10n.tr("ig_quality_preset") + " (ARMv7 Speed & Data-Saver)"));
        LinearLayout qRow = new LinearLayout(this);
        qRow.setOrientation(LinearLayout.HORIZONTAL);
        Theme.pad(qRow, dp(4), 0, dp(4), dp(6));
        for (final String qp : new String[]{ "auto", "ultra_low", "low", "medium", "high" }) {
            boolean act = qp.equals(App.instaMediaQuality);
            TextView b = Theme.actionBtn(this, "ultra_low".equals(qp) ? "Ultra" : qp.toUpperCase(java.util.Locale.US),
                    act ? 0xFFE1306C : Theme.SURFACE2, act ? Color.WHITE : Theme.MUTED, v -> {
                App.applyInstaQualityPreset(qp);
                Store.saveSettings();
                injectInstaLiteJs();
                if ("instagram".equals(App.mode)) renderInstagramScreen();
                instagramSettingsDialog();
            });
            b.setTextSize(10f);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.rightMargin = dp(3);
            addSafely(qRow, b, lp);
        }
        addSafely(l, qRow);

        addSafely(l, Theme.section(this, L10n.tr("ig_video_quality") + ": " + App.instaVideoQuality));
        LinearLayout vqRow = new LinearLayout(this);
        vqRow.setOrientation(LinearLayout.HORIZONTAL);
        Theme.pad(vqRow, dp(4), 0, dp(4), dp(6));
        for (final String vq : new String[]{ "240p", "480p", "720p", "1080p" }) {
            boolean act = vq.equals(App.instaVideoQuality);
            TextView b = Theme.actionBtn(this, vq, act ? Theme.ACCENT : Theme.SURFACE2, act ? Color.WHITE : Theme.MUTED, v -> {
                App.instaVideoQuality = vq;
                App.instaDataSaver = !"1080p".equals(vq);
                Store.saveSettings();
                injectInstaLiteJs();
                if ("instagram".equals(App.mode)) renderInstagramScreen();
                instagramSettingsDialog();
            });
            b.setTextSize(10.5f);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.rightMargin = dp(4);
            addSafely(vqRow, b, lp);
        }
        addSafely(l, vqRow);

        addSafely(l, Theme.section(this, L10n.tr("ig_photo_quality") + ": " + App.instaPhotoQuality));
        LinearLayout pqRow = new LinearLayout(this);
        pqRow.setOrientation(LinearLayout.HORIZONTAL);
        Theme.pad(pqRow, dp(4), 0, dp(4), dp(6));
        for (final String pq : new String[]{ "low", "medium", "original" }) {
            boolean act = pq.equals(App.instaPhotoQuality);
            TextView b = Theme.actionBtn(this, pq.toUpperCase(java.util.Locale.US), act ? Theme.SUCCESS : Theme.SURFACE2, act ? Color.WHITE : Theme.MUTED, v -> {
                App.instaPhotoQuality = pq;
                Store.saveSettings();
                injectInstaLiteJs();
                instagramSettingsDialog();
            });
            b.setTextSize(10.5f);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.rightMargin = dp(4);
            addSafely(pqRow, b, lp);
        }
        addSafely(l, pqRow);

        addSafely(l, Theme.section(this, L10n.tr("ig_video_preload") + ": " + App.instaVideoPreload));
        LinearLayout plRow = new LinearLayout(this);
        plRow.setOrientation(LinearLayout.HORIZONTAL);
        Theme.pad(plRow, dp(4), 0, dp(4), dp(6));
        for (final String pl : new String[]{ "none", "metadata", "auto" }) {
            boolean act = pl.equals(App.instaVideoPreload);
            TextView b = Theme.actionBtn(this, pl.toUpperCase(java.util.Locale.US), act ? 0xFFF59E0B : Theme.SURFACE2, act ? Color.WHITE : Theme.MUTED, v -> {
                App.instaVideoPreload = pl;
                Store.saveSettings();
                injectInstaLiteJs();
                instagramSettingsDialog();
            });
            b.setTextSize(10.5f);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.rightMargin = dp(4);
            addSafely(plRow, b, lp);
        }
        addSafely(l, plRow);

        addSetting(l, switchRow(L10n.tr("ig_thumb_first"), "Load lightweight thumbnails before video buffers", App.instaThumbFirst, on -> {
            App.instaThumbFirst = on; Store.saveSettings(); injectInstaLiteJs();
        }));
        addSetting(l, switchRow(L10n.tr("ig_pause_offscreen"), "Auto-pause videos out of viewport to save RAM", App.instaPauseOffscreen, on -> {
            App.instaPauseOffscreen = on; Store.saveSettings(); injectInstaLiteJs();
        }));

        addSetting(l, switchRow(L10n.tr("fullscreen_mode"), "Hide top/bottom browser chrome in Instagram", App.instaFullscreen, on -> {
            App.instaFullscreen = on; Store.saveSettings();
            syncFullscreenBars("telegram".equals(App.mode), "instagram".equals(App.mode));
        }));
        addSetting(l, switchRow(L10n.tr("ghost_mode") + " (Master)", "Anonymous Story, DM & Typing Shield", App.instaGhostMode, on -> {
            App.instaGhostMode = on; Store.saveSettings(); injectInstaLiteJs();
        }));
        addSetting(l, switchRow(L10n.tr("story_no_seen"), "Blocks stories/seen requests silently", App.instaStoryNoSeen, on -> {
            App.instaStoryNoSeen = on; Store.saveSettings(); injectInstaLiteJs();
        }));
        addSetting(l, switchRow(L10n.tr("dm_no_seen"), "Blocks mark_thread_seen in Direct Messages", App.instaDmNoSeen, on -> {
            App.instaDmNoSeen = on; Store.saveSettings(); injectInstaLiteJs();
        }));
        addSetting(l, switchRow(L10n.tr("hide_typing"), "Suppresses typing & live heartbeats", App.instaHideTyping, on -> {
            App.instaHideTyping = on; Store.saveSettings(); injectInstaLiteJs();
        }));
        addSetting(l, switchRow(L10n.tr("copy_caption"), "Quick copy bio, captions & comments", App.instaCopyHelper, on -> {
            App.instaCopyHelper = on; Store.saveSettings(); injectInstaLiteJs();
        }));
        addSetting(l, switchRow(L10n.tr("hd_dp"), "Full-res photo/reel & HD profile pic extractor", App.instaHdDp, on -> {
            App.instaHdDp = on; Store.saveSettings();
        }));
        addSetting(l, switchRow("Clean Feed (Hide Suggested/Sponsored)", "Strips algorithmic upsells & nagging banners", App.instaCleanFeed, on -> { App.instaCleanFeed = on; Store.saveSettings(); injectInstaLiteJs(); }));
        addSetting(l, switchRow("Disable Video Autoplay", "Huge RAM/battery saver on ARMv7 2GB phones", App.instaNoAutoplay, on -> { App.instaNoAutoplay = on; Store.saveSettings(); injectInstaLiteJs(); }));
        addSetting(l, switchRow("Data Saver Mode", "Aggressive bandwidth cap for reels & images", App.instaDataSaver, on -> { App.instaDataSaver = on; Store.saveSettings(); injectInstaLiteJs(); }));
        addSetting(l, switchRow(L10n.tr("shell_cache"), "Persist IG Web JS/CSS shell on disk & delta-sync only changed bundles", App.instaShellCache, on -> { App.instaShellCache = on; Store.saveSettings(); }));
        addSetting(l, switchRow("Instander Developer Options", "Show debug experiments badge inside feed", App.instaDevOptions, on -> { App.instaDevOptions = on; Store.saveSettings(); injectInstaLiteJs(); }));

        org.json.JSONObject cStats = WebShellCache.statsJson(this);
        addRow(l, rowX(L10n.tr("delta_sync") + " (IG Shell Cache)", cStats.optInt("igFiles", 0) + " files · " + cStats.optLong("igKb", 0) + " KB · Ghost blocked " + cStats.optInt("ghostBlocked", 0), "↻", Theme.SUCCESS, v -> {
            new Thread(() -> {
                org.json.JSONObject r = WebShellCache.deltaSyncChannel(this, "ig");
                App.main.post(() -> Toast.makeText(this, "IG Delta Sync: " + r.optInt("updated", 0) + "/" + r.optInt("checked", 0) + " updated", Toast.LENGTH_SHORT).show());
            }, "ig-delta").start();
        }, v -> {
            WebShellCache.clearChannel(this, "ig");
            Toast.makeText(this, L10n.tr("clear_shell_cache"), Toast.LENGTH_SHORT).show();
            instagramSettingsDialog();
        }));

        addRow(l, rowX("Clear Instagram Cookies", "Sign out & reset session", "🧹", Theme.DANGER, v -> {
            CookieManager.getInstance().setCookie("https://www.instagram.com", "sessionid=; Max-Age=0");
            if (App.instaPane.wv != null) App.instaPane.wv.reload();
            Toast.makeText(this, L10n.tr("done"), Toast.LENGTH_SHORT).show();
            dismissSheet();
        }, null));
        LinearLayout body = Theme.sheet(this);
        addSafely(body, Theme.header(this, L10n.tr("instander"), R.drawable.ic_instagram, v -> dismissSheet()));
        addSafely(body, scroll(l));
        addSafely(body, Theme.rule(this));
        addSafely(body, footer(L10n.tr("done"), null, null, null),
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        cardDialog(body);
    }

    private void macrosVaultDialog(final String sec) {
        LinearLayout l = dialogList();
        LinearLayout tabsRow = new LinearLayout(this);
        tabsRow.setOrientation(LinearLayout.HORIZONTAL);
        Theme.pad(tabsRow, dp(4), 0, dp(4), dp(8));
        for (final String[] t : new String[][]{ { "macros", "Macros (" + ProTools.macros.size() + ")" }, { "sessions", "Sessions (" + ProTools.sessions.size() + ")" } }) {
            boolean act = t[0].equals(sec);
            TextView b = Theme.actionBtn(this, t[1], act ? Theme.ACCENT : Theme.SURFACE2, act ? Color.WHITE : Theme.MUTED, v -> macrosVaultDialog(t[0]));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.rightMargin = dp(4);
            addSafely(tabsRow, b, lp);
        }
        addSafely(l, tabsRow);

        if ("macros".equals(sec)) {
            final EditText mName = field("", "Macro name (e.g. CheckPrice)", false);
            final EditText mUrl = field(currentWeb() != null && currentWeb().getUrl() != null ? currentWeb().getUrl() : "https://example.com", "Start URL", false);
            addSafely(l, mName);
            addSafely(l, mUrl);
            addRow(l, rowX("+ Save Quick Goto Macro", "Saves current URL open step", "+", Theme.SUCCESS, v -> {
                String nm = mName.getText().toString().trim();
                if (nm.isEmpty()) nm = "Macro " + (ProTools.macros.size() + 1);
                String steps = "[{\"op\":\"goto\",\"url\":" + JSONObject.quote(mUrl.getText().toString().trim()) + "}]";
                ProTools.upsertMacro("", nm, steps);
                macrosVaultDialog("macros");
            }, null));
            synchronized (ProTools.macros) {
                for (final ProTools.Macro mc : new ArrayList<>(ProTools.macros)) {
                    addRow(l, rowX(mc.name, mc.stepsJson, "▶", Theme.ACCENT, v -> {
                        dismissSheet();
                        runMacroSteps(mc);
                    }, v -> { ProTools.deleteMacro(mc.id); macrosVaultDialog("macros"); }));
                }
            }
        } else {
            final EditText sName = field("", "Session name (e.g. account_1)", false);
            addSafely(l, sName);
            addRow(l, rowX("+ Snapshot Current Site Session", "Saves cookies for current URL", "+", Theme.SUCCESS, v -> {
                WebView w = currentWeb();
                String u = w != null && w.getUrl() != null ? w.getUrl() : "";
                if (u.isEmpty()) { Toast.makeText(this, L10n.tr("no_page"), Toast.LENGTH_SHORT).show(); return; }
                String nm = sName.getText().toString().trim();
                if (nm.isEmpty()) nm = Uri.parse(u).getHost();
                String ck = CookieManager.getInstance().getCookie(u);
                ProTools.saveSession(nm, u, ck == null ? "" : ck, "{}");
                macrosVaultDialog("sessions");
            }, null));
            synchronized (ProTools.sessions) {
                for (final ProTools.SessionEntry ss : new ArrayList<>(ProTools.sessions)) {
                    addRow(l, rowX(ss.name, ss.url + " (" + ss.cookies.length() + " B)", "↻", Theme.SUCCESS, v -> {
                        restoreSessionEntry(ss);
                        dismissSheet();
                    }, v -> { ProTools.deleteSession(ss.id); macrosVaultDialog("sessions"); }));
                }
            }
        }
        LinearLayout body = Theme.sheet(this);
        addSafely(body, Theme.header(this, L10n.tr("macros_vault"), R.drawable.ic_sliders, v -> dismissSheet()));
        addSafely(body, scroll(l));
        cardDialog(body);
    }

    private void runMacroSteps(final ProTools.Macro mc) {
        if (mc == null) return;
        new Thread(() -> {
            try {
                org.json.JSONArray arr = new org.json.JSONArray(mc.stepsJson);
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject st = arr.optJSONObject(i);
                    if (st == null) continue;
                    String op = st.optString("op", "");
                    if ("goto".equals(op)) {
                        final String u = st.optString("url", "");
                        App.main.post(() -> loadInActive(u));
                        Thread.sleep(1500);
                    } else if ("sleep".equals(op)) {
                        Thread.sleep(Math.min(10000L, Math.max(50L, st.optLong("ms", 500L))));
                    } else if ("eval".equals(op)) {
                        final String js = st.optString("js", "");
                        App.main.post(() -> {
                            WebView w = currentWeb();
                            if (w != null && !js.isEmpty()) w.evaluateJavascript(js, null);
                        });
                        Thread.sleep(400);
                    }
                }
                mc.lastRun = System.currentTimeMillis();
                ProTools.saveMacros();
            } catch (Throwable ignored) {}
        }, "macro-run").start();
    }

    private void restoreSessionEntry(ProTools.SessionEntry ss) {
        if (ss == null || ss.url.isEmpty()) return;
        CookieManager cm = CookieManager.getInstance();
        String[] parts = ss.cookies.split(";");
        for (String p : parts) {
            String trimmed = p.trim();
            if (!trimmed.isEmpty()) cm.setCookie(ss.url, trimmed);
        }
        cm.flush();
        loadInActive(ss.url);
        Toast.makeText(this, "Session restored: " + ss.name, Toast.LENGTH_SHORT).show();
    }

    void renderTelegramScreen() {
        telegramBox.removeAllViews();
        syncFullscreenBars("telegram".equals(App.mode), "instagram".equals(App.mode));

        FrameLayout outer = new FrameLayout(this);
        outer.setBackgroundColor(Theme.BG);

        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setBackgroundColor(Theme.BG);

        if (!TelegramHub.tgFullscreen) {
            LinearLayout hdr = new LinearLayout(this);
            hdr.setOrientation(LinearLayout.HORIZONTAL);
            hdr.setGravity(Gravity.CENTER_VERTICAL);
            Theme.pad(hdr, dp(10), dp(6), dp(8), dp(4));
            TextView title = Theme.text(this, "Telegraph " + ("web".equals(TelegramHub.preferredMode) ? "Web" : TelegramHub.preferredMode.toUpperCase(java.util.Locale.US)), Theme.TEXT, 13.5f);
            title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            addSafely(hdr, title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            addSafely(hdr, Theme.chip(this, TelegramHub.ghostMode ? "👻 Ghost" : "● Live", TelegramHub.ghostMode ? Theme.SUCCESS : Theme.MUTED, Theme.SURFACE2, v -> {
                TelegramHub.ghostMode = !TelegramHub.ghostMode;
                TelegramHub.saveConfig();
                if (App.tgWebPane.wv != null) App.tgWebPane.wv.evaluateJavascript(TelegramHub.buildTelegraphWebJs(), null);
                renderTelegramScreen();
            }));
            addSafely(hdr, Theme.chip(this, "↻ Sync", Theme.ACCENT, Theme.SURFACE2, v -> {
                new Thread(() -> {
                    try {
                        org.json.JSONObject r = "web".equals(TelegramHub.preferredMode)
                                ? WebShellCache.deltaSyncChannel(this, "tg")
                                : TelegramHub.syncUpdates();
                        App.main.post(() -> {
                            Toast.makeText(this, r.optBoolean("ok", false) ? ("Synced ✓") : r.optString("error", "Err"), Toast.LENGTH_SHORT).show();
                            renderTelegramScreen();
                        });
                    } catch (Exception e) {
                        App.main.post(() -> Toast.makeText(this, String.valueOf(e.getMessage()), Toast.LENGTH_SHORT).show());
                    }
                }, "tg-sync").start();
            }));
            addSafely(hdr, Theme.iconBtn(this, R.drawable.ic_sliders, L10n.tr("settings"), v -> telegramSettingsDialog()));
            addSafely(wrap, hdr);
        }

        if ("web".equals(TelegramHub.preferredMode)) {
            if (App.tgWebPane.wv == null) {
                App.tgWebPane.wv = baseWebView(false, new WebOwner() {
                    @Override public boolean desktop() { return false; }
                    @Override public boolean dark() { return Theme.DARK; }
                    @Override public String label() { return "tgweb"; }
                    @Override public void finished(WebView w, String url) {
                        App.tgWebPane.lastUrl = url;
                        w.evaluateJavascript(TelegramHub.buildTelegraphWebJs(), null);
                    }
                    @Override public void recover() { App.tgWebPane.wv = null; renderTelegramScreen(); }
                });
                App.tgWebPane.wv.loadUrl("https://web.telegram.org/k/");
            } else {
                App.tgWebPane.wv.evaluateJavascript(TelegramHub.buildTelegraphWebJs(), null);
            }
            addSafely(wrap, App.tgWebPane.wv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        } else {
            // Native Telegraph Categorized Tabs Strip
            android.widget.HorizontalScrollView catScroll = new android.widget.HorizontalScrollView(this);
            catScroll.setHorizontalScrollBarEnabled(false);
            LinearLayout catRow = new LinearLayout(this);
            catRow.setOrientation(LinearLayout.HORIZONTAL);
            Theme.pad(catRow, dp(8), dp(4), dp(8), dp(4));
            String[][] cats = new String[][]{
                { "all", "All" }, { "unread", "Unread" }, { "personal", "Personal" },
                { "channels", "Channels" }, { "groups", "Groups" }, { "bots", "Bots" },
                { "favorites", "★ Favs" }, { "hidden", TelegramHub.hiddenUnlocked ? "🔓 Hidden" : "🔒 Hidden" }
            };
            for (final String[] ct : cats) {
                boolean act = ct[0].equals(TelegramHub.activeCategory);
                addSafely(catRow, Theme.chip(this, ct[1], act ? Color.WHITE : Theme.MUTED, act ? Theme.ACCENT : Theme.SURFACE2, v -> {
                    if ("hidden".equals(ct[0]) && !TelegramHub.hiddenUnlocked && !TelegramHub.hiddenPin.isEmpty()) {
                        final EditText pinBox = field("", "Enter Hidden Chats PIN", true);
                        LinearLayout b = Theme.sheet(this);
                        addSafely(b, Theme.header(this, L10n.tr("hidden_chats"), R.drawable.ic_shield, x -> dismissSheet()));
                        addSafely(b, pinBox);
                        addSafely(b, footer("Unlock", () -> {
                            if (TelegramHub.hiddenPin.equals(pinBox.getText().toString().trim())) {
                                TelegramHub.hiddenUnlocked = true;
                                TelegramHub.activeCategory = "hidden";
                                TelegramHub.saveConfig();
                                dismissSheet();
                                renderTelegramScreen();
                            } else {
                                Toast.makeText(this, "Wrong PIN", Toast.LENGTH_SHORT).show();
                            }
                        }, L10n.tr("cancel"), null), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                        cardDialog(b);
                        return;
                    }
                    TelegramHub.activeCategory = ct[0];
                    TelegramHub.saveConfig();
                    renderTelegramScreen();
                }));
            }
            addSafely(catScroll, catRow);
            addSafely(wrap, catScroll);

            if (TelegramHub.botToken == null || TelegramHub.botToken.trim().isEmpty()) {
                LinearLayout card = new LinearLayout(this);
                card.setOrientation(LinearLayout.VERTICAL);
                card.setBackground(Theme.card(Theme.SURFACE2, Theme.BORDER, 16, this));
                Theme.pad(card, dp(12), dp(10), dp(12), dp(10));
                addSafely(card, Theme.text(this, "Telegraph Client (Bot API / TDLib / Cached Web K)", Theme.TEXT, 13f));
                final EditText tok = field("", "Bot Token (123456:ABC...)", false);
                addSafely(card, tok);
                LinearLayout actRow = new LinearLayout(this);
                actRow.setOrientation(LinearLayout.HORIZONTAL);
                TextView connect = Theme.actionBtn(this, "Connect Bot ✓", Theme.ACCENT, Color.WHITE, v -> {
                    TelegramHub.botToken = tok.getText().toString().trim();
                    TelegramHub.saveConfig();
                    new Thread(() -> {
                        try {
                            org.json.JSONObject r = TelegramHub.verifyBot();
                            App.main.post(() -> {
                                Toast.makeText(this, r.optBoolean("ok", false) ? ("Connected " + TelegramHub.botUsername) : "Check token", Toast.LENGTH_SHORT).show();
                                renderTelegramScreen();
                            });
                        } catch (Exception ignored) {}
                    }).start();
                });
                TextView webSw = Theme.actionBtn(this, "Telegraph Web K", Theme.SURFACE, Theme.TEXT, v -> {
                    TelegramHub.preferredMode = "web";
                    TelegramHub.saveConfig();
                    renderTelegramScreen();
                });
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                clp.rightMargin = dp(6);
                addSafely(actRow, connect, clp);
                addSafely(actRow, webSw, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                addSafely(card, actRow);
                LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                cardLp.setMargins(dp(10), dp(4), dp(10), dp(4));
                addSafely(wrap, card, cardLp);
            }

            android.widget.HorizontalScrollView chatScroll = new android.widget.HorizontalScrollView(this);
            chatScroll.setHorizontalScrollBarEnabled(false);
            LinearLayout chatStrip = new LinearLayout(this);
            chatStrip.setOrientation(LinearLayout.HORIZONTAL);
            Theme.pad(chatStrip, dp(8), dp(4), dp(8), dp(4));
            addSafely(chatStrip, Theme.chip(this, "+ Chat", Theme.SUCCESS, Theme.SURFACE2, v -> {
                EditText cidInp = field("", "@channel or numeric chat_id", false);
                LinearLayout b = Theme.sheet(this);
                addSafely(b, Theme.header(this, "Add Telegram Chat", R.drawable.ic_plus, x -> dismissSheet()));
                addSafely(b, cidInp);
                addSafely(b, footer(L10n.tr("add"), () -> {
                    String c = cidInp.getText().toString().trim();
                    if (!c.isEmpty()) {
                        TelegramHub.upsertChat(c, c, "chat");
                        TelegramHub.activeChatId = c;
                        TelegramHub.saveConfig();
                    }
                    dismissSheet();
                    renderTelegramScreen();
                }, L10n.tr("cancel"), null), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                cardDialog(b);
            }));
            java.util.List<org.json.JSONObject> chats = TelegramHub.filterChatsByCategory(TelegramHub.activeCategory);
            for (final org.json.JSONObject c : chats) {
                final String cid = c.optString("id", "");
                boolean act = cid.equals(TelegramHub.activeChatId);
                String prefix = TelegramHub.isFavChat(cid) ? "★ " : "";
                TextView chChip = Theme.chip(this, prefix + c.optString("title", cid), act ? Color.WHITE : Theme.TEXT, act ? Theme.ACCENT : Theme.SURFACE2, v -> {
                    TelegramHub.activeChatId = cid;
                    TelegramHub.saveConfig();
                    renderTelegramScreen();
                });
                chChip.setOnLongClickListener(v -> {
                    TelegramHub.toggleFavChatDirect(cid);
                    renderTelegramScreen();
                    return true;
                });
                addSafely(chatStrip, chChip);
            }
            addSafely(chatScroll, chatStrip);
            addSafely(wrap, chatScroll);

            ScrollView msgScroll = new ScrollView(this);
            LinearLayout msgCol = new LinearLayout(this);
            msgCol.setOrientation(LinearLayout.VERTICAL);
            Theme.pad(msgCol, dp(8), dp(4), dp(8), dp(8));
            org.json.JSONArray msgs = TelegramHub.messagesJson(TelegramHub.activeChatId);
            int bubbleAccentCol = Theme.parseColorSafe(TelegramHub.bubbleAccent, Theme.ACCENT);
            if (msgs.length() == 0) {
                TextView empty = Theme.text(this, "No messages yet in " + (TelegramHub.activeChatId.isEmpty() ? TelegramHub.activeCategory : TelegramHub.activeChatId) + ". Tap ↻ Sync or send below.", Theme.MUTED, 12f);
                Theme.pad(empty, dp(10), dp(14), dp(10), dp(14));
                addSafely(msgCol, empty);
            } else {
                for (int i = Math.max(0, msgs.length() - 60); i < msgs.length(); i++) {
                    final org.json.JSONObject m = msgs.optJSONObject(i);
                    if (m == null) continue;
                    boolean out = m.optBoolean("outgoing", false);
                    final String mSender = m.optString("sender", "User");
                    final String mText = m.optString("text", "");
                    LinearLayout bbl = new LinearLayout(this);
                    bbl.setOrientation(LinearLayout.VERTICAL);
                    int outBg = (bubbleAccentCol & 0x00FFFFFF) | 0x33000000;
                    bbl.setBackground(Theme.card(out ? outBg : Theme.SURFACE2, Theme.BORDER_SUBTLE, 14, this));
                    Theme.pad(bbl, dp(10), dp(7), dp(10), dp(7));
                    addSafely(bbl, Theme.text(this, mSender, out ? bubbleAccentCol : Theme.SUCCESS, 10.5f));
                    addSafely(bbl, Theme.text(this, mText, Theme.TEXT, 13f));
                    bbl.setOnLongClickListener(v -> {
                        LinearLayout b = Theme.sheet(this);
                        addSafely(b, Theme.header(this, "Telegraph Message Actions", R.drawable.ic_share, x -> dismissSheet()));
                        LinearLayout col = dialogList();
                        addRow(col, rowX(L10n.tr("forward_no_quote"), "Send without original sender quote", "➤", Theme.ACCENT, x -> {
                            dismissSheet();
                            new Thread(() -> {
                                try { TelegramHub.forwardNoQuote(TelegramHub.activeChatId, mText); } catch (Exception ignored) {}
                                App.main.post(() -> { Toast.makeText(this, L10n.tr("forward_no_quote") + " ✓", Toast.LENGTH_SHORT).show(); renderTelegramScreen(); });
                            }).start();
                        }, null));
                        addRow(col, rowX(L10n.tr("bookmarks_msgs"), "Save/Remove Bookmark", "★", Theme.SUCCESS, x -> {
                            TelegramHub.toggleBookmarkMsg(mSender, mText, TelegramHub.activeChatId);
                            dismissSheet();
                            Toast.makeText(this, "Saved ✓", Toast.LENGTH_SHORT).show();
                        }, null));
                        addRow(col, rowX(L10n.tr("sel_copy"), "Copy message text", "📋", Theme.TEXT, x -> {
                            ProTools.setClipboardText(this, mText);
                            dismissSheet();
                        }, null));
                        addSafely(b, scroll(col));
                        cardDialog(b);
                        return true;
                    });
                    LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    mlp.gravity = out ? Gravity.RIGHT : Gravity.LEFT;
                    mlp.setMargins(out ? dp(40) : dp(2), dp(3), out ? dp(2) : dp(40), dp(3));
                    addSafely(msgCol, bbl, mlp);
                }
            }
            addSafely(msgScroll, msgCol);
            addSafely(wrap, msgScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

            LinearLayout comp = new LinearLayout(this);
            comp.setOrientation(LinearLayout.HORIZONTAL);
            comp.setGravity(Gravity.CENTER_VERTICAL);
            Theme.pad(comp, dp(8), dp(4), dp(8), dp(8));
            final EditText msgInp = field("", "Message " + (TelegramHub.activeChatId.isEmpty() ? "@chat" : TelegramHub.activeChatId) + "…", false);
            TextView sendBtn = Theme.actionBtn(this, "Send ➤", Theme.ACCENT, Color.WHITE, v -> {
                final String txt = msgInp.getText().toString().trim();
                if (txt.isEmpty()) return;
                msgInp.setText("");
                new Thread(() -> {
                    try {
                        org.json.JSONObject r = TelegramHub.sendMessage(TelegramHub.activeChatId, txt);
                        App.main.post(() -> {
                            if (!r.optBoolean("ok", false)) Toast.makeText(this, r.optString("description", r.optString("error", "Send failed")), Toast.LENGTH_SHORT).show();
                            renderTelegramScreen();
                        });
                    } catch (Exception e) {
                        App.main.post(() -> Toast.makeText(this, String.valueOf(e.getMessage()), Toast.LENGTH_SHORT).show());
                    }
                }, "tg-send").start();
            });
            addSafely(comp, msgInp, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            addSafely(comp, sendBtn);
            addSafely(wrap, comp);
        }

        addSafely(outer, wrap, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        if (TelegramHub.tgFullscreen) {
            LinearLayout fsBar = new LinearLayout(this);
            fsBar.setOrientation(LinearLayout.HORIZONTAL);
            fsBar.setGravity(Gravity.CENTER_VERTICAL);
            fsBar.setBackground(Theme.glassCapsule(this, 20));
            Theme.pad(fsBar, dp(6), dp(4), dp(6), dp(4));
            addSafely(fsBar, Theme.chip(this, "✕", Color.WHITE, Theme.DANGER, v -> setMode("browser")));
            addSafely(fsBar, Theme.chip(this, TelegramHub.ghostMode ? "👻" : "●", TelegramHub.ghostMode ? Theme.SUCCESS : Theme.MUTED, Theme.SURFACE2, v -> {
                TelegramHub.ghostMode = !TelegramHub.ghostMode; TelegramHub.saveConfig();
                if (App.tgWebPane.wv != null) App.tgWebPane.wv.evaluateJavascript(TelegramHub.buildTelegraphWebJs(), null);
                renderTelegramScreen();
            }));
            addSafely(fsBar, Theme.chip(this, "☰", Theme.TEXT, Theme.SURFACE2, v -> showMenu()));
            addSafely(fsBar, Theme.chip(this, "⚙", Theme.ACCENT, Theme.SURFACE2, v -> telegramSettingsDialog()));
            FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            flp.gravity = Gravity.TOP | Gravity.RIGHT;
            flp.setMargins(dp(10), dp(10), dp(10), dp(10));
            addSafely(outer, fsBar, flp);
        }

        addSafely(telegramBox, outer, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    void renderInstagramScreen() {
        instaBox.removeAllViews();
        syncFullscreenBars("telegram".equals(App.mode), "instagram".equals(App.mode));

        FrameLayout outer = new FrameLayout(this);
        outer.setBackgroundColor(Theme.BG);

        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setBackgroundColor(Theme.BG);

        if (!App.instaFullscreen) {
            LinearLayout top = new LinearLayout(this);
            top.setOrientation(LinearLayout.HORIZONTAL);
            top.setGravity(Gravity.CENTER_VERTICAL);
            Theme.pad(top, dp(10), dp(4), dp(8), dp(4));
            top.setBackgroundColor(Theme.SURFACE);
            TextView title = Theme.text(this, "Instander Pro", Theme.TEXT, 13.5f);
            title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            addSafely(top, title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            addSafely(top, Theme.chip(this, "⚡ " + App.instaVideoQuality, 0xFFE1306C, Theme.SURFACE2, v -> instagramSettingsDialog()));
            addSafely(top, Theme.chip(this, App.instaGhostMode ? "👻 Ghost ✓" : "Ghost ○", App.instaGhostMode ? Theme.SUCCESS : Theme.MUTED, Theme.SURFACE2, v -> {
                App.instaGhostMode = !App.instaGhostMode; Store.saveSettings(); injectInstaLiteJs(); renderInstagramScreen();
            }));
            addSafely(top, Theme.chip(this, "⬇ HD", Theme.ACCENT, Theme.SURFACE2, v -> extractInstagramMedia()));
            addSafely(top, Theme.chip(this, "⛶", Theme.TEXT, Theme.SURFACE2, v -> {
                App.instaFullscreen = true; Store.saveSettings(); renderInstagramScreen();
            }));
            addSafely(top, Theme.iconBtn(this, R.drawable.ic_sliders, L10n.tr("settings"), v -> instagramSettingsDialog()));
            addSafely(wrap, top);

            LinearLayout qBar = new LinearLayout(this);
            qBar.setOrientation(LinearLayout.HORIZONTAL);
            qBar.setBackgroundColor(Theme.BG);
            Theme.pad(qBar, dp(8), dp(2), dp(8), dp(4));
            String[][] qPresets = new String[][]{
                { "ultra_low", "Ultra 240p" },
                { "low", "Low 480p" },
                { "medium", "Med 720p" },
                { "high", "HD 1080p" }
            };
            for (final String[] qp : qPresets) {
                boolean act = qp[0].equals(App.instaMediaQuality);
                TextView qb = Theme.chip(this, qp[1], act ? Color.WHITE : Theme.MUTED, act ? 0xFFE1306C : Theme.SURFACE2, v -> {
                    App.applyInstaQualityPreset(qp[0]);
                    Store.saveSettings();
                    injectInstaLiteJs();
                    renderInstagramScreen();
                });
                addSafely(qBar, qb);
            }
            addSafely(wrap, qBar);
        }

        if (App.instaPane.wv == null) {
            App.instaPane.wv = baseWebView(false, new WebOwner() {
                @Override public boolean desktop() { return false; }
                @Override public boolean dark() { return Theme.DARK; }
                @Override public String label() { return "instagram"; }
                @Override public void finished(WebView w, String url) {
                    App.instaPane.lastUrl = url;
                    injectInstaLiteJs();
                    updateBar();
                }
                @Override public void recover() { App.instaPane.wv = null; renderInstagramScreen(); }
            });
            App.instaPane.wv.loadUrl(instaUrlForTab(App.instaActiveTab));
        }
        addSafely(wrap, App.instaPane.wv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        if (!App.instaFullscreen) {
            LinearLayout nav = new LinearLayout(this);
            nav.setOrientation(LinearLayout.HORIZONTAL);
            nav.setBackgroundColor(Theme.SURFACE);
            Theme.pad(nav, dp(6), dp(4), dp(6), dp(6));
            String[][] tabs = new String[][]{
                { "feed", "🏠 Feed", "https://www.instagram.com/" },
                { "explore", "🔍 Search", "https://www.instagram.com/explore/" },
                { "reels", "🎬 Reels", "https://www.instagram.com/reels/" },
                { "dm", "💬 DMs", "https://www.instagram.com/direct/inbox/" },
                { "saved", "👤 Profile", "https://www.instagram.com/accounts/edit/" }
            };
            for (final String[] tb : tabs) {
                boolean act = tb[0].equals(App.instaActiveTab);
                TextView b = Theme.actionBtn(this, tb[1], act ? Theme.ACCENT : Theme.SURFACE2, act ? Color.WHITE : Theme.TEXT, v -> {
                    App.instaActiveTab = tb[0];
                    if (App.instaPane.wv != null) App.instaPane.wv.loadUrl(tb[2]);
                    renderInstagramScreen();
                });
                b.setTextSize(10.5f);
                b.setPadding(dp(4), dp(8), dp(4), dp(8));
                LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                blp.rightMargin = dp(3);
                addSafely(nav, b, blp);
            }
            addSafely(wrap, nav);
        }

        addSafely(outer, wrap, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        if (App.instaFullscreen) {
            LinearLayout fsBar = new LinearLayout(this);
            fsBar.setOrientation(LinearLayout.HORIZONTAL);
            fsBar.setGravity(Gravity.CENTER_VERTICAL);
            fsBar.setBackground(Theme.glassCapsule(this, 20));
            Theme.pad(fsBar, dp(6), dp(4), dp(6), dp(4));
            addSafely(fsBar, Theme.chip(this, "✕", Color.WHITE, Theme.DANGER, v -> setMode("browser")));
            addSafely(fsBar, Theme.chip(this, "⚡ " + App.instaVideoQuality, 0xFFE1306C, Theme.SURFACE2, v -> instagramSettingsDialog()));
            addSafely(fsBar, Theme.chip(this, "⬇ HD", Color.WHITE, Theme.ACCENT, v -> extractInstagramMedia()));
            addSafely(fsBar, Theme.chip(this, "📋", Theme.TEXT, Theme.SURFACE2, v -> copyInstaBioOrCaption()));
            addSafely(fsBar, Theme.chip(this, App.instaGhostMode ? "👻" : "●", App.instaGhostMode ? Theme.SUCCESS : Theme.MUTED, Theme.SURFACE2, v -> {
                App.instaGhostMode = !App.instaGhostMode; Store.saveSettings(); injectInstaLiteJs(); renderInstagramScreen();
            }));
            addSafely(fsBar, Theme.chip(this, "☰", Theme.TEXT, Theme.SURFACE2, v -> showMenu()));
            addSafely(fsBar, Theme.chip(this, "⚙", Theme.ACCENT, Theme.SURFACE2, v -> instagramSettingsDialog()));
            FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            flp.gravity = Gravity.TOP | Gravity.RIGHT;
            flp.setMargins(dp(10), dp(10), dp(10), dp(10));
            addSafely(outer, fsBar, flp);
        }

        addSafely(instaBox, outer, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private void copyInstaBioOrCaption() {
        WebView w = App.instaPane.wv;
        if (w == null) return;
        String js = "(function(){try{var s=window.getSelection?window.getSelection().toString():'';if(s)return s;var b=document.querySelector('header section,article h1,article span[dir=auto]');return b?(b.innerText||'').trim():'';}catch(e){return '';}})()";
        w.evaluateJavascript(js, val -> {
            try {
                String txt = new org.json.JSONArray("[" + val + "]").optString(0, "").trim();
                if (!txt.isEmpty()) {
                    ProTools.setClipboardText(this, txt);
                    Toast.makeText(this, L10n.tr("copy_caption") + " ✓", Toast.LENGTH_SHORT).show();
                } else {
                    Toast.makeText(this, L10n.tr("nothing_selected"), Toast.LENGTH_SHORT).show();
                }
            } catch (Exception ignored) {}
        });
    }

    private static String instaUrlForTab(String tab) {
        if ("explore".equals(tab)) return "https://www.instagram.com/explore/";
        if ("reels".equals(tab)) return "https://www.instagram.com/reels/";
        if ("dm".equals(tab)) return "https://www.instagram.com/direct/inbox/";
        if ("saved".equals(tab)) return "https://www.instagram.com/accounts/edit/";
        return "https://www.instagram.com/";
    }

    public void injectInstaLiteJs() {
        WebView w = App.instaPane.wv;
        if (w == null) return;
        int maxImgW = App.instaTargetImageMaxWidth();
        String preloadVal = ("none".equals(App.instaVideoPreload) || "metadata".equals(App.instaVideoPreload))
                ? App.instaVideoPreload : "auto";
        StringBuilder js = new StringBuilder("(function(){try{");
        js.append("window.__igGhost=").append(App.instaGhostMode ? "true" : "false").append(";");
        js.append("window.__igStoryNoSeen=").append(App.instaStoryNoSeen ? "true" : "false").append(";");
        js.append("window.__igDmNoSeen=").append(App.instaDmNoSeen ? "true" : "false").append(";");
        js.append("window.__igHideTyping=").append(App.instaHideTyping ? "true" : "false").append(";");
        js.append("if(!window.__igInstanderHook){window.__igInstanderHook=1;");
        js.append("var origF=window.fetch;if(origF){window.fetch=function(u,o){try{var s=String(u||'');")
          .append("if(window.__igGhost){if((window.__igStoryNoSeen&&(s.indexOf('stories/seen')>=0||s.indexOf('mark_seen')>=0))||(window.__igDmNoSeen&&s.indexOf('mark_thread_seen')>=0)||(window.__igHideTyping&&(s.indexOf('typing')>=0||s.indexOf('send_action')>=0))){return Promise.resolve(new Response('{}',{status:200}));}}")
          .append("}catch(e){}return origF.apply(this,arguments);};}");
        js.append("if(navigator.sendBeacon){var ob=navigator.sendBeacon.bind(navigator);navigator.sendBeacon=function(u,d){var s=String(u||'');if(window.__igGhost&&(s.indexOf('seen')>=0||s.indexOf('logging_client_events')>=0))return true;return ob(u,d);};}");
        js.append("}");
        if (App.instaCleanFeed) {
            js.append("var st=document.getElementById('__tw_ig_css')||document.createElement('style');st.id='__tw_ig_css';")
              .append("st.textContent='a[href*=\"app_store\"],[role=\"dialog\"] a[href*=\"get_the_app\"],div[data-visualcompletion=\"ignore\"] button[aria-label*=\"app\"]{display:none!important}';")
              .append("(document.head||document.documentElement).appendChild(st);")
              .append("document.querySelectorAll('article').forEach(function(a){var t=(a.innerText||'').slice(0,220);if(t.indexOf('Suggested for you')>=0||t.indexOf('Sponsored')>=0)a.style.display='none';});");
        }
        // Adaptive Image Quality & Lazy-Load Engine (preserves HD URL in dataset.twHdSrc for 1-tap Save HD)
        if (maxImgW > 0) {
            js.append("document.querySelectorAll('article img,header img').forEach(function(img){try{img.loading='lazy';img.decoding='async';")
              .append("var ss=img.dataset.twRawSrcset||img.getAttribute('srcset')||'';if(!ss)return;if(!img.dataset.twRawSrcset)img.dataset.twRawSrcset=ss;")
              .append("var parts=ss.split(',').map(function(p){var s=p.trim().split(' ');return {u:s[0],w:parseInt(s[1]||'0',10)||9999};}).filter(function(x){return !!x.u;});")
              .append("if(parts.length){parts.sort(function(a,b){return a.w-b.w;});img.dataset.twHdSrc=parts[parts.length-1].u;")
              .append("var pick=parts[0];for(var i=0;i<parts.length;i++){if(parts[i].w<=").append(maxImgW).append(")pick=parts[i];}")
              .append("img.removeAttribute('srcset');if(pick.u&&img.src!==pick.u)img.src=pick.u;}}catch(e){}});");
        }
        // Adaptive Video Preload + Offscreen Auto-Pause Engine
        js.append("document.querySelectorAll('video').forEach(function(v){v.preload='").append(preloadVal).append("';");
        if (App.instaNoAutoplay || App.instaDataSaver || App.instaThumbFirst) {
            js.append("v.autoplay=false;v.removeAttribute('autoplay');if(!v.paused&&!v.__twPlay){v.pause();}");
        }
        js.append("});");
        if (App.instaPauseOffscreen) {
            js.append("if(!window.__twIgVidObs&&window.IntersectionObserver){window.__twIgVidObs=new IntersectionObserver(function(es){es.forEach(function(en){if(!en.isIntersecting&&!en.target.paused)en.target.pause();});},{threshold:0.2});}");
            js.append("if(window.__twIgVidObs){document.querySelectorAll('video').forEach(function(v){window.__twIgVidObs.observe(v);});}");
        }
        if (App.instaCopyHelper) {
            js.append("document.documentElement.style.webkitUserSelect='text';document.documentElement.style.userSelect='text';");
        }
        js.append("}catch(e){}})();");
        try { w.evaluateJavascript(js.toString(), null); } catch (Throwable ignored) {}
    }

    private void extractInstagramMedia() {
        WebView w = App.instaPane.wv;
        if (w == null) return;
        String js = "(function(){var out=[],seen={};function add(u){if(!u||u.indexOf('http')!==0||seen[u])return;seen[u]=1;out.push(u);}function bestSrc(img){if(img.dataset&&img.dataset.twHdSrc)return img.dataset.twHdSrc;var ss=img.dataset.twRawSrcset||img.getAttribute('srcset')||'';if(ss){var parts=ss.split(',');var last=(parts[parts.length-1]||'').trim().split(' ')[0];if(last)return last;}return img.currentSrc||img.src||'';}document.querySelectorAll('video').forEach(function(v){add(v.currentSrc||v.src);});document.querySelectorAll('article img,header img').forEach(function(el){var u=bestSrc(el);if(u&&u.indexOf('s150x150')<0)add(u);});return JSON.stringify(out.slice(0,12));})()";
        w.evaluateJavascript(js, val -> {
            try {
                String unq = new org.json.JSONArray("[" + val + "]").optString(0, "[]");
                org.json.JSONArray arr = new org.json.JSONArray(unq);
                if (arr.length() == 0) {
                    Toast.makeText(this, L10n.tr("no_media"), Toast.LENGTH_SHORT).show();
                    return;
                }
                for (int i = 0; i < Math.min(3, arr.length()); i++) {
                    String u = arr.optString(i, "");
                    if (!u.isEmpty()) {
                        boolean vid = u.contains(".mp4");
                        TransferEngine.startDownload(this, u, "instander_" + System.currentTimeMillis() + "_" + i + (vid ? ".mp4" : ".jpg"),
                                w.getUrl(), CookieManager.getInstance().getCookie(u), baseUa, vid ? "video/mp4" : "image/jpeg", TransferEngine.defaultThreads);
                    }
                }
                Toast.makeText(this, "⬇ Instander HQ Downloading " + Math.min(3, arr.length()) + " items", Toast.LENGTH_SHORT).show();
            } catch (Exception e) {
                Toast.makeText(this, L10n.tr("no_media"), Toast.LENGTH_SHORT).show();
            }
        });
    }

    /** Detaches a view from whatever container currently holds it. */
    private static void detachFromParent(View v) {
        if (v == null) return;
        try {
            android.view.ViewParent p = v.getParent();
            if (p instanceof ViewGroup) ((ViewGroup) p).removeView(v);
        } catch (Exception ignored) { }
    }

    /** addView that first frees the child from a previous parent.
     *  Tab WebViews live in the STATIC App.tabs and dock icons are field views,
     *  so they survive an Activity re-creation with their old parent still set —
     *  that is what produced "The specified child already has a parent". */
    private static void addSafely(ViewGroup parent, View child) {
        if (parent == null || child == null) return;
        detachFromParent(child);
        parent.addView(child);
    }

    private static void addSafely(ViewGroup parent, View child, ViewGroup.LayoutParams lp) {
        if (parent == null || child == null) return;
        detachFromParent(child);
        parent.addView(child, lp);
    }

    private static void addSafely(ViewGroup parent, View child, int index, ViewGroup.LayoutParams lp) {
        if (parent == null || child == null) return;
        detachFromParent(child);
        int n = parent.getChildCount();
        parent.addView(child, Math.max(0, Math.min(n, index)), lp);
    }
}
