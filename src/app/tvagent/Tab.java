package app.tvagent;

import android.os.Bundle;
import android.webkit.WebView;

/** A browser or AI tab. WebView is created lazily and kept alive up to App.maxKeepAlive. */
public class Tab {
    public int id;
    public String url = "";
    public String title = "";
    public boolean incognito, desktop, dark, reader;
    public boolean pinned;
    public String aiServiceName = "";
    public int blockedCount = 0;
    public WebView wv;
    public Bundle state;
    public long lastUsed;

    public Tab(int id) { this.id = id; }
}