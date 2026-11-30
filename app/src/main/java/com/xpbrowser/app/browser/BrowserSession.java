package com.xpbrowser.app.browser;

import android.webkit.WebView;

/** 当前活动 WebView 的轻量会话引用，供独立 AI 页面使用。 */
public final class BrowserSession {
    private static WebView active;

    private BrowserSession() {}

    public static void setActive(WebView webView) {
        active = webView;
    }

    public static WebView getActive() {
        return active;
    }
}
