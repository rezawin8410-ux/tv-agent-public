package app.tvagent;

import android.webkit.WebView;

/** One browser pane (top = TradingView, bottom = exchange). */
public class Pane {
    public final String name;
    public volatile WebView wv;
    public volatile String lastUrl;
    public volatile boolean desktop;
    public volatile boolean sleeping;

    public Pane(String name, String url, boolean desktop) {
        this.name = name;
        this.lastUrl = url;
        this.desktop = desktop;
    }
}