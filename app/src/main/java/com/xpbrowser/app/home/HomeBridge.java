package com.xpbrowser.app.home;

import android.content.Context;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;

import com.xpbrowser.app.core.XpLog;

import java.lang.ref.WeakReference;

public class HomeBridge {
    private final Context context;
    private final WeakReference<WebView> webViewRef;

    public HomeBridge(Context context, WebView webView) {
        this.context = context;
        this.webViewRef = new WeakReference<>(webView);
    }

    private boolean isHomePage() {
        WebView webView = webViewRef.get();
        if (webView == null) return false;
        String url = webView.getUrl();
        return url != null && url.startsWith("file:///android_asset/home.html");
    }

    @JavascriptInterface
    public String getShortcuts() {
        if (!isHomePage()) return "[]";
        return HomeShortcutStore.load(context).toString();
    }

    @JavascriptInterface
    public boolean saveShortcuts(String json) {
        if (!isHomePage()) return false;
        try {
            HomeShortcutStore.saveRaw(context, json);
            return true;
        } catch (Exception e) {
            XpLog.e("HomeBridge", "save failed", e);
            return false;
        }
    }
}
