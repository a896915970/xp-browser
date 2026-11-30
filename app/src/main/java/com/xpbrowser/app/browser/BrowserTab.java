package com.xpbrowser.app.browser;

import android.webkit.WebView;

public class BrowserTab {
    public final WebView webView;
    public String title = "新标签页";
    public final boolean incognito;
    public boolean desktopMode = false;

    public BrowserTab(WebView webView, boolean incognito) {
        this.webView = webView;
        this.incognito = incognito;
    }
}
