package com.xpbrowser.app.browser;

import android.app.Activity;
import android.graphics.Bitmap;
import android.net.Uri;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.DownloadListener;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.PermissionRequest;
import android.webkit.ValueCallback;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;

import androidx.webkit.WebSettingsCompat;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;

import com.xpbrowser.app.core.XpLog;
import com.xpbrowser.app.data.BrowserDatabase;
import com.xpbrowser.app.home.HomeBridge;
import com.xpbrowser.app.identity.IdentityProfile;
import com.xpbrowser.app.privacy.PrivacyInjector;
import com.xpbrowser.app.privacy.PrivacySettings;
import com.xpbrowser.app.identity.IdentityInjector;
import com.xpbrowser.app.identity.IdentityProfile;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

public class BrowserTabManager {
    public interface Listener {
        void onTabStateChanged(BrowserTab tab);
        void onPageStarted(BrowserTab tab, String url);
        void onPageFinished(BrowserTab tab, String url);
        void onProgress(int progress);
        void onDownloadRequested(String url, String userAgent, String contentDisposition, String mimeType);
        void onShowCustomView(View view, WebChromeClient.CustomViewCallback callback);
        void onHideCustomView();
        void onShowFileChooser(ValueCallback<Uri[]> callback, WebChromeClient.FileChooserParams params);
        void onPermissionRequest(PermissionRequest request);
        void onReceivedError(BrowserTab tab, String url, int code, String description, boolean mainFrame);
    }

    private static final String HOME = "file:///android_asset/home.html";

    private final Activity activity;
    private final FrameLayout container;
    private final Listener listener;
    private final List<BrowserTab> tabs = new ArrayList<>();
    private int activeIndex = -1;
    private IdentityProfile identityProfile;
    private boolean locked = true;

    public BrowserTabManager(Activity activity, FrameLayout container, Listener listener) {
        this.activity = activity;
        this.container = container;
        this.listener = listener;
    }

    public void setIdentityProfile(IdentityProfile profile) {
        this.identityProfile = profile;
    }

    public void setTabDesktopMode(BrowserTab tab, boolean enabled) {
        if (tab == null) return;
        tab.desktopMode = enabled;
        // UA、X-Requested-With、Client Hints 一起切换，保持彼此一致
        UserAgents.configure(tab.webView, enabled);
        WebSettings settings = tab.webView.getSettings();
        settings.setUseWideViewPort(true);
        settings.setLoadWithOverviewMode(true);
        tab.webView.setInitialScale(0);
        tab.webView.reload();
        if (enabled) tab.webView.postDelayed(() -> applyDesktopViewport(tab.webView), 700);
        XpLog.i("TabManager", "tab mode=" + (enabled ? "desktop" : "mobile"));
    }

    public BrowserTab newTab(String url, boolean incognito) {
        WebView webView = createWebView(incognito);
        BrowserTab tab = new BrowserTab(webView, incognito);
        tabs.add(tab);
        container.addView(webView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        switchTo(tabs.size() - 1);
        if (url != null && !url.isEmpty()) webView.loadUrl(url);
        else webView.loadUrl(HOME);
        XpLog.i("TabManager", "new tab, count=" + tabs.size());
        return tab;
    }

    private BrowserWebView createWebView(boolean incognito) {
        BrowserWebView webView = new BrowserWebView(activity);
        webView.setBackgroundColor(0xFF080B12);
        android.webkit.CookieManager.getInstance()
                .setAcceptThirdPartyCookies(webView, !PrivacySettings.blockThirdPartyCookies(activity));
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setSupportZoom(!locked);
        settings.setBuiltInZoomControls(!locked);
        settings.setDisplayZoomControls(false);
        settings.setLoadWithOverviewMode(true);
        settings.setUseWideViewPort(true);
        settings.setSupportMultipleWindows(false);
        settings.setMediaPlaybackRequiresUserGesture(false);
        try {
            settings.setForceDark(WebSettings.FORCE_DARK_OFF);
        } catch (Throwable ignored) {}
        try {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
                WebSettingsCompat.setAlgorithmicDarkeningAllowed(settings, false);
            }
        } catch (Throwable t) {
            XpLog.w("TabManager", "algorithmic darkening unsupported: " + t.getMessage());
        }
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        // UA 取自真实 WebView 版本，并去掉 X-Requested-With、修正 Client Hints
        UserAgents.configure(webView, false);
        if (incognito) {
            settings.setCacheMode(WebSettings.LOAD_NO_CACHE);
            // 主页快捷方式使用 localStorage；无痕标签仍保留本地存储以显示主页配置。
            settings.setDomStorageEnabled(true);
        }
        PrivacyInjector.apply(activity, webView);
        webView.addJavascriptInterface(new HomeBridge(activity, webView), "__xpHome");
        webView.setOverScrollMode(View.OVER_SCROLL_NEVER);
        webView.setLongClickable(false);
        webView.setOnLongClickListener(v -> true);
        webView.setHapticFeedbackEnabled(false);

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                String scheme = uri.getScheme();
                if ("xp-open".equals(scheme)) {
                    String target = uri.getQueryParameter("url");
                    boolean desktop = "1".equals(uri.getQueryParameter("desktop"));
                    BrowserTab tab = findTab(view);
                    if (tab != null && target != null) {
                        tab.desktopMode = desktop;
                        UserAgents.configure(tab.webView, desktop);
                        tab.webView.loadUrl(target);
                        listener.onTabStateChanged(tab);
                    }
                    return true;
                }
                return !("http".equals(scheme) || "https".equals(scheme) || "file".equals(scheme));
            }

            @Override
            public void onPageStarted(WebView view, String url, Bitmap favicon) {
                super.onPageStarted(view, url, favicon);
                try {
                    String host = android.net.Uri.parse(url).getHost();
                    boolean authCompat = identityProfile != null && identityProfile.authCompat;
                    boolean authHost = authCompat && host != null && host.matches(
                            "(^|\\.)(google\\.(com|co\\.[a-z]{2}|com\\.[a-z]{2}|[a-z]{2,3})|gstatic\\.com|googleusercontent\\.com|googleapis\\.com|youtube\\.com|claude\\.ai|anthropic\\.com|cloudflare\\.com|challenges\\.cloudflare\\.com|hcaptcha\\.com|recaptcha\\.net)$");
                    android.webkit.CookieManager.getInstance().setAcceptThirdPartyCookies(
                            view, authHost || !PrivacySettings.blockThirdPartyCookies(activity));
                } catch (Throwable ignored) {}
                if (identityProfile != null) IdentityInjector.apply(view, identityProfile);
                BrowserTab started = findTab(view);
                if (started != null) listener.onPageStarted(started, url);
            }

            @Override
            public void onReceivedError(WebView view, int errorCode, String description, String failingUrl) {
                BrowserTab tab = findTab(view);
                if (tab != null) listener.onReceivedError(tab, failingUrl, errorCode, description, true);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                BrowserTab tab = findTab(view);
                if (tab != null) {
                    if (!tab.incognito) BrowserDatabase.get(activity).addHistory(url, tab.title);
                    if (tab.desktopMode && url != null && (url.startsWith("http://") || url.startsWith("https://"))) {
                        applyDesktopViewport(view);
                    }
                    listener.onPageFinished(tab, url);
                }
            }
        });

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onReceivedTitle(WebView view, String title) {
                BrowserTab tab = findTab(view);
                if (tab != null) {
                    tab.title = title == null ? "新标签页" : title;
                    listener.onTabStateChanged(tab);
                }
            }

            @Override
            public void onProgressChanged(WebView view, int newProgress) {
                listener.onProgress(newProgress);
            }

            @Override
            public void onShowCustomView(View view, CustomViewCallback callback) {
                listener.onShowCustomView(view, callback);
            }

            @Override
            public void onHideCustomView() {
                listener.onHideCustomView();
            }

            @Override
            public boolean onShowFileChooser(WebView webView,
                                             ValueCallback<Uri[]> filePathCallback,
                                             FileChooserParams fileChooserParams) {
                listener.onShowFileChooser(filePathCallback, fileChooserParams);
                return true;
            }

            @Override
            public void onPermissionRequest(PermissionRequest request) {
                listener.onPermissionRequest(request);
            }

            @Override
            public boolean onConsoleMessage(android.webkit.ConsoleMessage consoleMessage) {
                XpLog.i("WebConsole", consoleMessage.messageLevel() + " "
                        + consoleMessage.message() + " @" + consoleMessage.sourceId()
                        + ":" + consoleMessage.lineNumber());
                return false;
            }
        });

        webView.setDownloadListener((url, userAgent, contentDisposition, mimeType, contentLength) ->
                listener.onDownloadRequested(url, userAgent, contentDisposition, mimeType));
        injectFilePickerPolyfill(webView);
        return webView;
    }

    public void applyPrivacyToAll() {
        for (BrowserTab tab : tabs) {
            if (tab.webView != null) {
                PrivacyInjector.apply(activity, tab.webView);
                android.webkit.CookieManager.getInstance()
                        .setAcceptThirdPartyCookies(tab.webView,
                                !PrivacySettings.blockThirdPartyCookies(activity));
            }
        }
    }

    public void switchTo(int index) {
        if (index < 0 || index >= tabs.size()) return;
        if (activeIndex >= 0 && activeIndex < tabs.size()) {
            BrowserTab old = tabs.get(activeIndex);
            old.webView.setVisibility(View.GONE);
            old.webView.onPause();
        }
        activeIndex = index;
        BrowserTab tab = tabs.get(activeIndex);
        tab.webView.setVisibility(View.VISIBLE);
        tab.webView.onResume();
        listener.onTabStateChanged(tab);
        XpLog.i("TabManager", "switchTo=" + index);
    }

    public void closeTab(int index) {
        if (index < 0 || index >= tabs.size()) return;
        BrowserTab tab = tabs.remove(index);
        container.removeView(tab.webView);
        tab.webView.stopLoading();
        tab.webView.destroy();
        if (tabs.isEmpty()) {
            activeIndex = -1;
            newTab(HOME, false);
            return;
        }
        if (activeIndex >= tabs.size()) activeIndex = tabs.size() - 1;
        switchTo(Math.max(0, activeIndex));
        XpLog.i("TabManager", "close tab, count=" + tabs.size());
    }

    public int getActiveIndex() {
        return activeIndex;
    }

    public BrowserTab active() {
        if (activeIndex < 0 || activeIndex >= tabs.size()) return null;
        return tabs.get(activeIndex);
    }

    public WebView activeWebView() {
        BrowserTab tab = active();
        return tab == null ? null : tab.webView;
    }

    public List<BrowserTab> getTabs() {
        return Collections.unmodifiableList(tabs);
    }

    public void setLocked(boolean locked) {
        this.locked = locked;
        for (BrowserTab tab : tabs) {
            ((BrowserWebView) tab.webView).setLocked(locked);
            WebSettings settings = tab.webView.getSettings();
            settings.setSupportZoom(!locked);
            settings.setBuiltInZoomControls(!locked);
            settings.setDisplayZoomControls(false);
            tab.webView.setLongClickable(!locked);
            tab.webView.setOnLongClickListener(locked ? v -> true : null);
            tab.webView.setHapticFeedbackEnabled(!locked);
        }
        XpLog.i("TabManager", "locked=" + locked + " zoom=" + (!locked));
    }

    private BrowserTab findTab(WebView webView) {
        for (BrowserTab tab : tabs) if (tab.webView == webView) return tab;
        return null;
    }

    public void applyIdentity(IdentityProfile profile) {
        this.identityProfile = profile;
        for (BrowserTab tab : tabs) {
            IdentityInjector.apply(tab.webView, profile);
            tab.webView.reload();
        }
    }

    public void reloadForDesktopScale() {
        for (BrowserTab tab : tabs) {
            if (!tab.desktopMode) continue;
            String current = tab.webView.getUrl();
            if (current != null && (current.startsWith("http://") || current.startsWith("https://"))) {
                tab.webView.reload();
            }
        }
    }

    private void injectFilePickerPolyfill(WebView webView) {
        try {
            if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return;
            String js = "(function(){"
                    + "if(window.showOpenFilePicker)return;"
                    + "window.showOpenFilePicker=function(options){options=options||{};"
                    + "return new Promise(function(resolve,reject){"
                    + "var input=document.createElement('input');input.type='file';input.style.display='none';"
                    + "if(options.multiple)input.multiple=true;"
                    + "try{var types=options.types;if(types&&types[0]&&types[0].accept){var keys=Object.keys(types[0].accept);if(keys.length)input.accept=keys.join(',');}}catch(e){}"
                    + "input.onchange=function(){if(!input.files||!input.files.length){reject(new DOMException('AbortError','AbortError'));return;}"
                    + "var handles=Array.prototype.map.call(input.files,function(f){return {kind:'file',name:f.name,getFile:function(){return Promise.resolve(f);},createWritable:function(){return Promise.reject(new Error('unsupported'));}};});"
                    + "input.remove();resolve(handles);};"
                    + "document.body.appendChild(input);input.click();});};"
                    + "})();";
            WebViewCompat.addDocumentStartJavaScript(webView, js, Collections.singleton("*"));
            XpLog.i("TabManager", "file picker polyfill injected");
        } catch (Throwable t) {
            XpLog.w("TabManager", "file picker polyfill failed: " + t.getMessage());
        }
    }

    private void applyDesktopViewport(WebView webView) {
        if (webView == null) return;
        String current = webView.getUrl();
        if (current == null || !(current.startsWith("http://") || current.startsWith("https://"))) {
            return;
        }
        float scale = activity.getSharedPreferences("xp_settings", Activity.MODE_PRIVATE)
                .getFloat("desktop_scale", 0.45f);
        if (scale < 0.2f) scale = 0.2f;
        if (scale > 1.0f) scale = 1.0f;
        String scaleText = String.format(Locale.US, "%.2f", scale);
        String js = "(function(){try{var m=document.querySelector('meta[name=viewport]');"
                + "if(!m){m=document.createElement('meta');m.name='viewport';document.head.appendChild(m);}"
                + "m.content='width=1200, initial-scale=" + scaleText
                + ", maximum-scale=3.0, user-scalable=yes';"
                + "}catch(e){}})();";
        webView.evaluateJavascript(js, null);
        XpLog.i("TabManager", "desktop viewport scale=" + scaleText);
    }

    public void clearCookies() {
        CookieManager.getInstance().removeAllCookies(null);
        CookieManager.getInstance().flush();
        XpLog.i("TabManager", "cookies cleared");
    }
}
