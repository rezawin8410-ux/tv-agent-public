package app.tvagent;

import android.os.Bundle;
import android.webkit.WebView;

/** A browser tab. WebView is created lazily and destroyed when not needed (2GB RAM). */
public class Tab {
    public int id;
    public String url = "";
    public String title = "";
    public boolean incognito, desktop, dark;
    public WebView wv;
    public Bundle state;
    public long lastUsed;

    public Tab(int id) { this.id = id; }
}