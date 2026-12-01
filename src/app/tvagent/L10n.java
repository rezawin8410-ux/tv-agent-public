package app.tvagent;

import java.util.HashMap;
import java.util.Map;

/** Bilingual UI strings (fa / en). Language is chosen in-app, independent of system locale. */
public class L10n {
    public static volatile String lang = "fa";
    private static final Map<String, String[]> T = new HashMap<>();

    private static void k(String key, String fa, String en) { T.put(key, new String[]{ fa, en }); }
    public static String tr(String key) {
        String[] v = T.get(key);
        if (v == null) return key;
        return "en".equals(lang) ? v[1] : v[0];
    }
    public static boolean fa() { return !"en".equals(lang); }
    public static String dir() { return fa() ? "rtl" : "ltr"; }

    static {
        k("app_name", "مرورگر TV", "TV Browser");
        k("menu", "منو", "Menu");
        k("new_tab", "زبانه جدید", "New tab");
        k("new_incognito", "زبانه ناشناس", "New incognito tab");
        k("tabs", "زبانه‌ها", "Tabs");
        k("close", "بستن", "Close");
        k("close_tab", "بستن زبانه", "Close tab");
        k("bookmarks", "نشانک‌ها", "Bookmarks");
        k("bookmark_page", "نشانک کردن این صفحه", "Bookmark this page");
        k("bookmark_removed", "نشانک حذف شد", "Bookmark removed");
        k("bookmark_added", "نشانک اضافه شد", "Bookmark added");
        k("history", "تاریخچه", "History");
        k("downloads", "دانلودها", "Downloads");
        k("find_page", "جستجو در صفحه", "Find in page");
        k("share", "هم‌رسانی صفحه", "Share page");
        k("copy_url", "کپی آدرس", "Copy URL");
        k("copied", "کپی شد", "Copied");
        k("desktop_all_on", "حالت دسکتاب (همه): روشن", "Desktop site (all): ON");
        k("desktop_all_off", "حالت دسکتاب (همه): خاموش", "Desktop site (all): OFF");
        k("desktop_tab_on", "دسکتاب این زبانه: روشن", "Desktop this tab: ON");
        k("desktop_tab_off", "دسکتاب این زبانه: خاموش", "Desktop this tab: OFF");
        k("dark_on", "حالت تاریک صفحه: روشن", "Dark page mode: ON");
        k("dark_off", "حالت تاریک صفحه: خاموش", "Dark page mode: OFF");
        k("text_size", "اندازه متن", "Text size");
        k("settings", "تنظیمات", "Settings");
        k("to_split", "رفتن به حالت دو‌پن (ترید)", "Switch to split (trading) mode");
        k("to_browser", "رفتن به حالت مرورگر", "Switch to browser mode");
        k("a11y", "فعال‌سازی پل لمس (Accessibility)", "Enable touch bridge (Accessibility)");
        k("bridge_info", "اطلاعات پل ایجنت", "Agent bridge info");
        k("go", "برو", "Go");
        k("cancel", "لغو", "Cancel");
        k("ok", "تأیید", "OK");
        k("add", "افزودن", "Add");
        k("delete", "حذف", "Delete");
        k("clear", "پاک کردن", "Clear");
        k("next", "بعدی", "Next");
        k("prev", "قبلی", "Previous");
        k("allow", "اجازه", "Allow");
        k("deny", "رد", "Deny");
        k("open", "باز کردن", "Open");
        k("language", "زبان", "Language");
        k("search_engine", "موتور جستجو", "Search engine");
        k("homepage", "صفحه خانگی", "Home page");
        k("block_trackers", "مسدودسازی تبلیغات/ردیاب‌ها", "Block ads & trackers");
        k("block_images", "مسدودسازی تصاویر", "Block images");
        k("clear_history", "پاک کردن تاریخچه", "Clear history");
        k("clear_cookies", "پاک کردن کوکی‌ها", "Clear cookies");
        k("clear_cache", "پاک کردن حافظه پنهان", "Clear cache");
        k("done", "انجام شد", "Done");
        k("no_bookmarks", "نشانکی نیست", "No bookmarks yet");
        k("no_history", "تاریخچه خالی است", "History is empty");
        k("no_downloads", "دانلودی نیست", "No downloads");
        k("no_tabs", "زبانه‌ای نیست", "No tabs");
        k("search_or_url", "جستجو یا آدرس سایت…", "Search or enter address…");
        k("speed_bookmarks", "نشانک‌ها", "Bookmarks");
        k("speed_recent", "اخیر", "Recent");
        k("speed_title", "زبانه جدید", "New tab");
        k("incognito", "ناشناس", "Incognito");
        k("incognito_note", "تاریخچه ذخیره نمی‌شود", "History is not saved");
        k("find_hint", "عبارت را بنویسید…", "Type to find…");
        k("matches", "مورد", "matches");
        k("perm_camera_mic", "این سایت دسترسی دوربین/میکروفون می‌خواهد:", "This site wants camera/microphone access:");
        k("perm_location", "این سایت موقعیت مکانی شما را می‌خواهد:", "This site wants your location:");
        k("ssl_problem", "مشکل گواهی امنیتی", "Certificate problem");
        k("ssl_msg", "گواهی TLS این سایت تأیید نشد. ادامه می‌دهید؟ (فقط اگر به شبکه اعتماد دارید)", "This site's TLS certificate could not be verified. Continue anyway? (only if you trust this network)");
        k("continue", "ادامه", "Continue");
        k("open_url", "باز کردن آدرس", "Open URL");
        k("bottom_url", "آدرس پن پایین (صرافی)…", "Bottom pane URL (exchange)…");
        k("swap", "جابجایی دو پن", "Swap panes");
        k("layout_single", "حالت تک‌صفحه", "Single layout");
        k("layout_split", "حالت دو‌پن", "Split layout");
        k("split_5050", "تقسیم ۵۰/۵۰", "Split 50/50");
        k("sleep_bottom", "خواباندن پن پایین (صرفه رم)", "Sleep bottom pane (save RAM)");
        k("wake_bottom", "بیدار کردن پن پایین", "Wake bottom pane");
        k("chart", "چارت (بالا)", "Chart (top)");
        k("screener", "اسکرینر (بالا)", "Screener (top)");
        k("trackers_blocked", "ردیاب‌ها: مسدود", "Trackers: blocked");
        k("trackers_allowed", "ردیاب‌ها: آزاد", "Trackers: allowed");
        k("images_blocked", "تصاویر: مسدود", "Images: blocked");
        k("images_allowed", "تصاویر: آزاد", "Images: allowed");
        k("dl_running", "در حال دانلود", "Downloading");
        k("dl_done", "کامل", "Complete");
        k("dl_failed", "ناموفق", "Failed");
        k("tab_limit", "برای رم کم، حداکثر ۱۲ زبانه", "Max 12 tabs (low-RAM friendly)");
        k("homepage_hint", "خالی = صفحه شروع سریع", "Empty = speed dial");
        k("text_zoom_note", "٪ اندازه متن صفحه", "% page text size");
        k("restart_lang", "زبان اعمال شد", "Language applied");
        k("bridge_on", "پل ایجنت: روشن", "Agent bridge: ON");
        k("bridge_off", "پل ایجنت: خاموش", "Agent bridge: OFF");
        k("bridge_enable", "روشن کردن پل", "Enable bridge");
        k("bridge_disable", "خاموش کردن پل", "Disable bridge");
        k("notif_title", "مرورگر TV", "TV Browser");

        // v3.2 — UI refresh + agent pairing
        k("back", "عقب", "Back");
        k("reload", "نوسازی", "Reload");
        k("state_on", "روشن", "ON");
        k("state_off", "خاموش", "OFF");
        k("desktop_site", "سایت دسکتاپ", "Desktop site");
        k("dark_page", "حالت تاریک صفحه", "Dark page mode");
        k("unbookmark_page", "حذف نشانک این صفحه", "Remove bookmark");
        k("agent_connect", "اجازهٔ اتصال ایجنت", "Allow agent connect");
        k("bridge_switch_sub", "پل HTTP روی 127.0.0.1", "HTTP bridge on 127.0.0.1");
        k("ram_note", "پن آزاد می‌شود، رم کم‌تر", "Frees the pane, saves RAM");
        k("pair_explain", "پنجرهٔ جفت‌شدن ۶۰ ثانیه باز است و یک‌بار مصرف می‌شود. ایجنت در این مدت GET /pair را می‌زند و توکن می‌گیرد. هیچ مسیر HTTP دیگری این پنجره را باز نمی‌کند.",
                "The pairing window stays open 60s and is one-shot. The agent calls GET /pair in that window and receives the token. No HTTP route can open this window — only this button.");
        k("copy_token", "کپی توکن", "Copy token");
        k("js_dialog_sub", "صفحه منتظر پاسخ شماست", "The page is waiting for your answer");
        k("js_dialog_input", "پاسخ شما", "Your answer");
        k("js_dialog_ok_sub", "تأیید و بازگشت به صفحه", "Confirm and go back to the page");
        k("js_dialog_cancel_sub", "رد کردن درخواست", "Reject the request");
        k("auth_sub", "نام کاربری و گذرواژه لازم است", "Username and password required");
        k("user", "نام کاربری", "Username");
        k("password", "گذرواژه", "Password");
        k("read_mode", "حالت مطالعه", "Reading mode");
        k("read_mode_sub", "نمای ساده و خوانای مقاله", "Clean single-column article view");
        k("read_mode_on", "حالت مطالعه روشن", "Reading mode on");
        k("read_mode_off", "حالت مطالعه خاموش", "Reading mode off");
        k("read_mode_fail", "این صفحه متن خوانا ندارد", "This page has no readable text");
        k("no_page", "صفحه‌ای باز نیست", "No page is open");
        k("nothing_selected", "متنی انتخاب نشده", "Nothing is selected");
        k("translate_inline", "ترجمهٔ درون‌صفحه", "Translate in place");
        k("translate_inline_sub", "بدون پروکسی — همین صفحه ترجمه می‌شود", "No proxy — this page is translated in place");
        k("translate_done", "بلوک ترجمه شد", "Blocks translated");
        k("translate_page", "ترجمهٔ صفحه", "Translate page");
        k("translate_sel", "ترجمهٔ متن", "Translate text");
        k("translate_as_text", "ترجمهٔ متن انتخاب‌شده / کلیپ‌بورد", "Translate selection or clipboard");
        k("translate_original", "نمایش صفحهٔ اصلی", "Show the original page");
        k("translate_original_sub", "برگشت از نسخهٔ ترجمه‌شده", "Leave the translated version");
        k("translate_already", "این صفحه از قبل ترجمه شده", "This page is already translated");
        k("translate_unsupported", "این نوع صفحه قابل ترجمه نیست (فقط http/https)", "This page type cannot be translated (http/https only)");
        k("translate_loading", "در حال باز کردن نسخهٔ ترجمه‌شده", "Opening the translated page");
        k("translate_not_translated", "این صفحه ترجمه نشده است", "This page is not translated");
        k("ai_hub", "AI Hub", "AI Hub");
        k("ai_hub_sub", "چند دستیار هوش مصنوعی در یک جا", "All AI assistants in one place");
        k("ai_hub_missing", "AI Hub در این نسخه نیست (نسخهٔ ادغام‌شده لازم است)", "AI Hub is not in this build (use the merged build)");
        k("default_browser", "مرورگر پیش‌فرض", "Default browser");
        k("default_browser_sub", "در بخش انتخاب مرورگر اندروید ظاهر شو", "Appear in Android's browser chooser");
        k("default_browser_hint", "در صفحه‌ای که باز شد «مرورگر» را بزنید و این برنامه را انتخاب کنید", "On the page that opens, tap Browser and pick this app");
        k("default_browser_fail", "تنظیمات مرورگر پیش‌فرض باز نشد", "Could not open the default-browser settings");
        k("sel_copy", "کپی متن", "Copy text");
        k("sel_search", "جست‌وجوی متن", "Search text");
        k("sel_share", "اشتراک متن", "Share text");
        k("chip_touch_on", "لمس ✓", "touch ✓");
        k("chip_touch_off", "لمس ✕", "touch ✕");
        k("chip_agent_on", "ایجنت ✓", "agent ✓");
        k("chip_agent_off", "ایجنت ✕", "agent ✕");
        k("chip_top", "پن بالا", "top");
        k("chip_bottom", "پن پایین", "bottom");
        k("bg_on", "پل پس‌زمینه: روشن (با اعلان)", "Background bridge: ON (uses a notification)");
        k("bg_off", "پل پس‌زمینه: خاموش", "Background bridge: OFF");
        k("bg_sub", "روشن=زنده ماندن پل بیرون از اپ، با اعلان چسبان", "ON = bridge survives when the app is backgrounded, at the cost of a sticky notification");

        // v3.2 — settings sections + bridge security
        k("appearance", "ظاهر و زبان", "Appearance & language");
        k("content_blocking", "مسدودسازی محتوا", "Content blocking");
        k("block_trackers_sub", "ردیاب‌ها و تبلیغات شناخته‌شده را در سطح درخواست می‌بندد", "Blocks known ad/tracker hosts at request level");
        k("block_images_sub", "برای صرفه‌جویی داده و رم، تصویرها را بارگذاری نمی‌کند", "Skips images to save data and RAM");
        k("agent_bridge", "پل ایجنت", "Agent bridge");
        k("web_debug", "دیباگ از راه دور WebView", "Remote WebView debugging");
        k("web_debug_sub", "خطرناک: به هر کسی با chrome://inspect دسترسی به نشست لاگین می‌دهد", "DANGEROUS: lets anyone with chrome://inspect reach your logged-in sessions");
        k("web_debug_applied", "دیباگ روشن شد — از زبانه‌های جدید به بعد اعمال می‌شود", "Debugging enabled — applies to WebViews created from now on");
        k("pair_one_shot", "پنجرهٔ ۶۰ ثانیه‌ای، یک‌بار مصرف", "60-second one-shot window");
        k("privacy", "حریم خصوصی", "Privacy");
        k("mode", "حالت", "Mode");
        k("bi_help_sub", "GET / = راهنمای کامل API", "GET / = full API help");
    }
}