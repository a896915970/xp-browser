package com.xpbrowser.app.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.MediaStore;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.PermissionRequest;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebView;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.xpbrowser.app.ai.AutomationController;
import com.xpbrowser.app.ai.WebViewAutomationController;
import com.xpbrowser.app.browser.BrowserSession;
import com.xpbrowser.app.browser.BrowserTab;
import com.xpbrowser.app.browser.BrowserTabManager;
import com.xpbrowser.app.core.ThemeManager;
import com.xpbrowser.app.core.XpHttp;
import com.xpbrowser.app.core.XpLog;
import com.xpbrowser.app.data.BrowserDatabase;
import com.xpbrowser.app.identity.IdentityProfile;
import com.xpbrowser.app.identity.IdentitySyncManager;
import com.xpbrowser.app.model.SiteEntry;
import com.xpbrowser.app.privacy.PrivacySettings;
import com.xpbrowser.app.proxy.ProxyBridge;
import com.xpbrowser.app.proxy.ProxyManager;
import com.xpbrowser.app.proxy.ProxyProfile;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity implements ChromeView.Listener,
        BrowserTabManager.Listener, UnlockDot.Listener, com.xpbrowser.app.ai.AiAgentSession.Host {

    private static final String HOME = "file:///android_asset/home.html";

    private FrameLayout root;
    private FrameLayout contentContainer;
    private FrameLayout fullscreenContainer;
    private BrowserTabManager tabManager;
    private ChromeView chrome;
    private UnlockDot unlockDot;
    private boolean locked = false;
    private String lastIdentityKey = "";
    private String lastThemeKey = "";
    private String lastPrivacyKey = "";
    private float lastDesktopScale = 0.45f;
    private SharedPreferences settings;
    private IdentityProfile identityProfile;
    private final AutomationController automation = new WebViewAutomationController();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable aiIndicatorTicker = new Runnable() {
        @Override public void run() {
            if (chrome != null) chrome.setAiRunning(com.xpbrowser.app.ai.AiAgentSession.get().isRunning());
            main.postDelayed(this, 600);
        }
    };
    // 自动重新锁定：用同一个 Runnable，重复调度前先取消，避免多次页面加载叠加多个任务。
    private final Runnable relockRunnable = new Runnable() {
        @Override public void run() {
            if (!locked) lock();
        }
    };
    // 旋转提示的自动隐藏：用同一个 Runnable，提示被重建时先取消旧的，避免新提示被旧定时器提前关掉。
    private final Runnable rotationPromptHider = new Runnable() {
        @Override public void run() {
            if (rotationPrompt == null) return;
            suppressedRotationTarget = rotationPromptTarget;
            hideRotationPrompt();
        }
    };
    private ValueCallback<Uri[]> filePathCallback;
    private AgentPill agentPill;
    private final Runnable agentPillHider = () -> {
        if (agentPill != null) agentPill.hide();
    };
    private WebChromeClient.CustomViewCallback customViewCallback;
    private PredictiveBack predictiveBack;
    private View errorOverlay;
    private AlertDialog tabsDialog;
    private android.view.OrientationEventListener orientationEventListener;
    private TextView rotationPrompt;
    private int rotationPromptTarget = -1;
    private int suppressedRotationTarget = -1;

    /**
     * Android 13+ 的返回手势回调。
     * targetSdk 36 默认启用预测性返回，此时系统不再调用 onBackPressed() / KEYCODE_BACK，
     * 所以必须注册 OnBackInvokedCallback，锁定态的返回拦截才会继续生效。
     * 放在单独的内部类里，避免 API 31/32 上加载到 API 33 的类型。
     */
    @android.annotation.TargetApi(33)
    private static final class PredictiveBack {
        private final Activity activity;
        private final android.window.OnBackInvokedCallback callback;

        PredictiveBack(Activity activity, Runnable onBack) {
            this.activity = activity;
            this.callback = onBack::run;
            activity.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback);
        }

        void unregister() {
            activity.getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(callback);
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        setTheme(com.xpbrowser.app.core.ThemeManager.isLight(this)
                ? com.xpbrowser.app.R.style.Theme_XPBrowser_Light
                : com.xpbrowser.app.R.style.Theme_XPBrowser);
        super.onCreate(savedInstanceState);
        XpLog.i("MainActivity", "onCreate");
        settings = getSharedPreferences("xp_settings", MODE_PRIVATE);
        lastThemeKey = ThemeManager.mode(this);

        root = new FrameLayout(this);
        root.setBackgroundColor(ThemeManager.bg(this));
        contentContainer = new FrameLayout(this);
        root.addView(contentContainer, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        tabManager = new BrowserTabManager(this, contentContainer, this);
        chrome = new ChromeView(this, this);
        root.addView(chrome, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        agentPill = new AgentPill(this, new AgentPill.Listener() {
            @Override public void onStop() {
                com.xpbrowser.app.ai.AiAgentSession.get().stop("已手动停止 AI 任务。");
            }
            @Override public void onOpen() {
                startActivity(new Intent(MainActivity.this, AiActivity.class));
            }
            @Override public void onDismiss() {
                main.removeCallbacks(agentPillHider);
            }
        });
        FrameLayout.LayoutParams pillParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pillParams.gravity = Gravity.BOTTOM;
        pillParams.setMargins(dp(14), 0, dp(14), dp(82));
        root.addView(agentPill, pillParams);

        unlockDot = new UnlockDot(this, this);
        FrameLayout.LayoutParams dotParams = new FrameLayout.LayoutParams(dp(38), dp(38));
        dotParams.gravity = Gravity.TOP | Gravity.START;
        root.addView(unlockDot, dotParams);
        unlockDot.restorePosition(root);
        root.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (unlockDot != null) {
                unlockDot.ensureVisible(root);
                unlockDot.bringToFront();
            }
        });

        fullscreenContainer = new FrameLayout(this);
        fullscreenContainer.setBackgroundColor(Color.BLACK);
        fullscreenContainer.setVisibility(View.GONE);
        root.addView(fullscreenContainer, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        setContentView(root);
        setupRotationPrompt();
        applyOrientation();
        applySettingsToTabs();
        chrome.show(true);
        enterImmersive();
        root.post(this::enterImmersive);
        root.postDelayed(this::enterImmersive, 600);
        tabManager.newTab(HOME, true);
        BrowserSession.setActive(webView());
        tabManager.setLocked(false);
        unlockDot.setLocked(false);
        updateContentInsets();
        applyProxyOnStartup();

        if (android.os.Build.VERSION.SDK_INT >= 33) {
            predictiveBack = new PredictiveBack(this, this::handleBack);
        }
    }

    private void applySettingsToTabs() {
        lastDesktopScale = settings.getFloat("desktop_scale", 0.45f);
        if (chrome != null) {
            chrome.setBackSwitch(settings.getBoolean("lock_swipe_back", false));
        }
        identityProfile = IdentityProfile.load(this);
        tabManager.setIdentityProfile(identityProfile);
        lastIdentityKey = identityKey(identityProfile);
        lastPrivacyKey = privacyKey();
    }

    private String identityKey(IdentityProfile profile) {
        if (profile == null) return "";
        return profile.enabled + "|" + profile.timezone + "|" + profile.language + "|"
                + profile.latitude + "|" + profile.longitude;
    }

    private String privacyKey() {
        return PrivacySettings.strictProxy(this) + "|" + PrivacySettings.blockWebrtc(this)
                + "|" + PrivacySettings.blockQuic(this) + "|"
                + PrivacySettings.blockThirdPartyCookies(this) + "|"
                + PrivacySettings.blockDnsPrefetch(this) + "|"
                + PrivacySettings.blockSystemDownloader(this);
    }

    private void applyProxyOnStartup() {
        ProxyProfile profile = ProxyProfile.load(this);
        if (profile.enabled) {
            ProxyManager.apply(this, profile, (success, message) -> {
                XpLog.i("MainActivity", "proxy startup: " + success + " " + message);
                if (success) syncIdentity(profile);
            });
        } else {
            IdentitySyncManager.syncFromProxy(this, profile, (identity, message) -> {
                IdentityProfile loaded = IdentityProfile.load(this);
                identityProfile = loaded;
                lastIdentityKey = identityKey(loaded);
                tabManager.applyIdentity(loaded);
                XpLog.i("MainActivity", "identity start: " + message);
            });
        }
    }

    private void syncIdentity(ProxyProfile proxy) {
        IdentitySyncManager.syncFromProxy(this, proxy, (identity, message) -> {
            XpLog.i("MainActivity", "identity sync: " + message);
            IdentityProfile loaded = IdentityProfile.load(this);
            identityProfile = loaded;
            lastIdentityKey = identityKey(loaded);
            tabManager.applyIdentity(loaded);
        });
    }

    private void applyOrientation() {
        if (locked) {
            int saved = settings.getInt("locked_orientation",
                    getResources().getConfiguration().orientation);
            setRequestedOrientation(saved == android.content.res.Configuration.ORIENTATION_LANDSCAPE
                    ? ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                    : ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
            XpLog.i("MainActivity", "orientation=locked(saved=" + saved + ")");
            return;
        }
        String orientation = settings.getString("orientation", "auto");
        if ("auto".equals(orientation)) {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
        } else if ("landscape".equals(orientation)) {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
        } else {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
        }
        XpLog.i("MainActivity", "orientation=" + orientation);
    }

    private void setupRotationPrompt() {
        orientationEventListener = new android.view.OrientationEventListener(this) {
            @Override
            public void onOrientationChanged(int orientation) {
                if (!locked || orientation == ORIENTATION_UNKNOWN) return;
                int desired = ((orientation >= 45 && orientation < 135)
                        || (orientation >= 225 && orientation < 315))
                        ? android.content.res.Configuration.ORIENTATION_LANDSCAPE
                        : android.content.res.Configuration.ORIENTATION_PORTRAIT;
                if (desired != getResources().getConfiguration().orientation) {
                    if (desired != suppressedRotationTarget) showRotationPrompt(desired);
                } else {
                    suppressedRotationTarget = -1;
                    hideRotationPrompt();
                }
            }
        };
        if (orientationEventListener.canDetectOrientation()) orientationEventListener.enable();
    }

    private void showRotationPrompt(int targetOrientation) {
        if (rotationPrompt != null && rotationPromptTarget == targetOrientation) return;
        hideRotationPrompt();
        rotationPromptTarget = targetOrientation;
        rotationPrompt = new TextView(this);
        rotationPrompt.setText(targetOrientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
                ? "旋转为横屏" : "旋转为竖屏");
        rotationPrompt.setTextColor(0xFFFFFFFF);
        rotationPrompt.setTextSize(13);
        rotationPrompt.setGravity(Gravity.CENTER);
        rotationPrompt.setPadding(dp(16), dp(10), dp(16), dp(10));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xE6111827);
        bg.setCornerRadius(dp(18));
        bg.setStroke(dp(1), 0x66FFFFFF);
        rotationPrompt.setBackground(bg);
        rotationPrompt.setOnClickListener(v -> {
            settings.edit().putInt("locked_orientation", targetOrientation).apply();
            suppressedRotationTarget = targetOrientation;
            setRequestedOrientation(targetOrientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
                    ? ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                    : ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
            hideRotationPrompt();
        });
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.gravity = Gravity.BOTTOM | Gravity.END;
        params.setMargins(0, 0, dp(16), dp(92));
        root.addView(rotationPrompt, params);
        root.postDelayed(rotationPromptHider, 1500);
    }

    private void hideRotationPrompt() {
        root.removeCallbacks(rotationPromptHider);
        if (rotationPrompt != null) {
            root.removeView(rotationPrompt);
            rotationPrompt = null;
            rotationPromptTarget = -1;
        }
    }

    @Override
    protected void onDestroy() {
        main.removeCallbacks(aiIndicatorTicker);
        main.removeCallbacks(relockRunnable);
        main.removeCallbacks(agentPillHider);
        if (root != null) root.removeCallbacks(rotationPromptHider);
        if (predictiveBack != null) {
            predictiveBack.unregister();
            predictiveBack = null;
        }
        if (orientationEventListener != null) orientationEventListener.disable();
        super.onDestroy();
    }

    @Override
    protected void onPause() {
        // 退到后台后不需要再刷新 AI 运行指示灯。
        main.removeCallbacks(aiIndicatorTicker);
        com.xpbrowser.app.ai.AiAgentSession.get().setHost(null);
        super.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        main.removeCallbacks(aiIndicatorTicker);
        main.post(aiIndicatorTicker);
        // 只有浏览器在前台时才接收 AI 的确认/提问弹窗；不在前台时会挂起，回来再弹
        com.xpbrowser.app.ai.AiAgentSession.get().setHost(this);
        if (!lastThemeKey.equals(ThemeManager.mode(this))) {
            XpLog.i("Theme", "theme changed, recreating");
            recreate();
            return;
        }
        applyOrientation();
        IdentityProfile loadedIdentity = IdentityProfile.load(this);
        String key = identityKey(loadedIdentity);
        boolean identityChanged = !key.equals(lastIdentityKey);
        identityProfile = loadedIdentity;
        lastIdentityKey = key;
        if (identityChanged) {
            tabManager.applyIdentity(identityProfile);
        } else {
            tabManager.setIdentityProfile(identityProfile);
        }
        String pk = privacyKey();
        if (!pk.equals(lastPrivacyKey)) {
            lastPrivacyKey = pk;
            tabManager.applyPrivacyToAll();
        }
        float scale = settings.getFloat("desktop_scale", 0.45f);
        if (Math.abs(scale - lastDesktopScale) > 0.001f) {
            lastDesktopScale = scale;
            tabManager.reloadForDesktopScale();
        }
        if (webView() != null && HOME.equals(webView().getUrl())) {
            root.postDelayed(this::applyHomeTheme, 200);
        }
    }

    private void updateContentInsets() {
        int top = locked ? 0 : dp(64);
        int bottom = locked ? 0 : dp(64);
        if (contentContainer.getPaddingTop() != top || contentContainer.getPaddingBottom() != bottom) {
            contentContainer.setPadding(0, top, 0, bottom);
            contentContainer.setClipToPadding(false);
        }
    }

    private WebView webView() {
        return tabManager.activeWebView();
    }

    private BrowserTab activeTab() {
        return tabManager.active();
    }

    @Override
    public void onDoubleTap() {
        unlockDot.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
        if (locked) unlock(); else lock();
    }

    private void unlock() {
        locked = false;
        tabManager.setLocked(false);
        unlockDot.setLocked(false);
        chrome.show(true);
        updateContentInsets();
        applyOrientation();
        enterImmersive();
        XpLog.i("Lock", "unlocked");
    }

    private void lock() {
        main.removeCallbacks(relockRunnable);
        settings.edit().putInt("locked_orientation", getResources().getConfiguration().orientation).apply();
        locked = true;
        tabManager.setLocked(true);
        unlockDot.setLocked(true);
        chrome.show(false);
        updateContentInsets();
        applyOrientation();
        enterImmersive();
        XpLog.i("Lock", "locked");
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        root.postDelayed(() -> {
            if (unlockDot != null) {
                unlockDot.ensureVisible(root);
                unlockDot.bringToFront();
            }
        }, 120);
    }

    @Override
    public void onBackPressed() {
        handleBack();
    }

    @Override
    public boolean onKeyDown(int keyCode, android.view.KeyEvent event) {
        if (keyCode == android.view.KeyEvent.KEYCODE_BACK) {
            handleBack();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    private void handleBack() {
        // 网页视频全屏时，返回先退出全屏，而不是后退网页。
        // 锁定态仍然遵守“返回开/关”开关，保持防误触语义。
        if (fullscreenContainer != null && fullscreenContainer.getVisibility() == View.VISIBLE) {
            if (!locked || settings.getBoolean("lock_swipe_back", false)) {
                exitCustomView();
            }
            return;
        }
        if (errorOverlay != null) {
            removeErrorOverlay();
            WebView errorView = webView();
            if (errorView != null && errorView.canGoBack()) errorView.goBack();
            else if (errorView != null) errorView.loadUrl(HOME);
            return;
        }
        WebView view = webView();
        if (view == null) return;
        String current = view.getUrl();
        String boundary = settings.getString("back_boundary_url", null);
        if (locked) {
            if (!settings.getBoolean("lock_swipe_back", false)) return;
            if (boundary != null && boundary.equals(current)) return;
            if (view.canGoBack()) view.goBack();
            return;
        }
        if (boundary != null && boundary.equals(current)) return;
        if (view.canGoBack()) {
            view.goBack();
            return;
        }
        if (current != null && !HOME.equals(current)) {
            view.loadUrl(HOME);
        }
        // 已经退到主页或返回终点，停住，不退出 App。
    }

    /** 主动退出网页全屏视频：通知 WebView，并确保本地全屏容器被清理。 */
    private void exitCustomView() {
        WebChromeClient.CustomViewCallback callback = customViewCallback;
        if (callback != null) {
            try {
                callback.onCustomViewHidden();
            } catch (Exception e) {
                XpLog.w("Fullscreen", "onCustomViewHidden failed: " + e.getMessage());
            }
        }
        // 如果上面的回调没有触发 onHideCustomView，这里兜底清理。
        if (fullscreenContainer.getVisibility() == View.VISIBLE) {
            onHideCustomView();
        }
    }

    @Override
    public void onBack() {
        if (locked || webView() == null) return;
        removeErrorOverlay();
        webView().goBack();
    }

    @Override
    public void onForward() { if (!locked && webView() != null) webView().goForward(); }

    @Override
    public void onReload() {
        removeErrorOverlay();
        if (!locked && webView() != null) webView().reload();
    }

    @Override
    public void onAi() { startActivity(new Intent(this, AiActivity.class)); }

    @Override
    public void onPageMenu() {
        WebView view = webView();
        if (view == null) return;
        String url = view.getUrl();
        if (url == null) return;
        String[] items = {"Cookies", "页面源码", "证书信息", "页面信息", "清除本页 Cookies"};
        new AlertDialog.Builder(this)
                .setTitle("页面工具")
                .setItems(items, (d, which) -> {
                    switch (which) {
                        case 0: showCookies(view); break;
                        case 1: showPageSource(view); break;
                        case 2: showCertificateInfo(view); break;
                        case 3: showPageInfo(view); break;
                        case 4: clearPageCookies(view); break;
                    }
                })
                .show();
    }

    private void showCookies(WebView view) {
        String cookies = android.webkit.CookieManager.getInstance().getCookie(view.getUrl());
        new AlertDialog.Builder(this)
                .setTitle("Cookies")
                .setMessage(cookies == null || cookies.isEmpty() ? "当前页面没有 Cookie" : cookies)
                .setPositiveButton("关闭", null)
                .show();
    }

    private void showPageSource(WebView view) {
        view.evaluateJavascript("(function(){return document.documentElement.outerHTML;})()", value -> {
            String source = value;
            try { source = new org.json.JSONObject("{\"v\":" + value + "}").getString("v"); } catch (Exception ignored) {}
            if (source == null) source = "";
            if (source.length() > 60000) source = source.substring(0, 60000) + "\n…";
            TextView text = new TextView(this);
            text.setText(source);
            text.setTextSize(11);
            text.setTextIsSelectable(true);
            text.setPadding(dp(12), dp(12), dp(12), dp(12));
            ScrollView scroll = new ScrollView(this);
            scroll.addView(text);
            new AlertDialog.Builder(this).setTitle("页面源码").setView(scroll)
                    .setPositiveButton("关闭", null).show();
        });
    }

    private void showCertificateInfo(WebView view) {
        String url = view.getUrl();
        boolean https = url != null && url.startsWith("https://");
        new AlertDialog.Builder(this)
                .setTitle("证书信息")
                .setMessage(https
                        ? "当前页面使用 HTTPS。\n证书校验由 Android System WebView 完成。\n\n页面地址：\n" + url
                        : "当前页面不是 HTTPS，无法显示证书。\n\n页面地址：\n" + url)
                .setPositiveButton("关闭", null)
                .show();
    }

    private void showPageInfo(WebView view) {
        String title = view.getTitle();
        String url = view.getUrl();
        new AlertDialog.Builder(this)
                .setTitle("页面信息")
                .setMessage("标题：" + (title == null ? "" : title) + "\n\n网址：\n" + (url == null ? "" : url))
                .setPositiveButton("关闭", null)
                .show();
    }

    private void clearPageCookies(WebView view) {
        String url = view.getUrl();
        if (url == null) return;
        android.webkit.CookieManager cm = android.webkit.CookieManager.getInstance();
        String cookies = cm.getCookie(url);
        if (cookies != null) {
            for (String part : cookies.split(";")) {
                String name = part.split("=")[0].trim();
                if (!name.isEmpty()) cm.setCookie(url, name + "=; Max-Age=0; Path=/");
            }
            cm.flush();
        }
        Toast.makeText(this, "本页 Cookies 已清除", Toast.LENGTH_SHORT).show();
    }

    @Override
    public void onHome() {
        removeErrorOverlay();
        if (webView() != null) webView().loadUrl(HOME);
    }

    @Override
    public void onTabs() { showTabs(); }

    @Override
    public void onSetBackBoundary() {
        WebView view = webView();
        if (view == null || view.getUrl() == null || !view.getUrl().startsWith("http")) {
            Toast.makeText(this, "当前页面不能设为返回终点", Toast.LENGTH_SHORT).show();
            return;
        }
        String current = view.getUrl();
        String existing = settings.getString("back_boundary_url", null);
        if (current.equals(existing)) {
            settings.edit().remove("back_boundary_url").apply();
            Toast.makeText(this, "已取消返回终点", Toast.LENGTH_SHORT).show();
            XpLog.i("Lock", "back boundary cleared");
        } else {
            settings.edit().putString("back_boundary_url", current).apply();
            String title = view.getTitle();
            Toast.makeText(this, "返回终点已设为：" + (title == null || title.isEmpty() ? current : title), Toast.LENGTH_SHORT).show();
            XpLog.i("Lock", "back boundary=" + current);
        }
    }

    @Override
    public void onToggleBackSwitch() {
        boolean enabled = !settings.getBoolean("lock_swipe_back", false);
        settings.edit().putBoolean("lock_swipe_back", enabled).apply();
        chrome.setBackSwitch(enabled);
        unlockDot.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP);
        XpLog.i("Lock", "lock_swipe_back=" + enabled);
    }

    @Override
    public void onExitIncognito() {
        BrowserTab tab = activeTab();
        if (tab == null || !tab.incognito) {
            Toast.makeText(this, "当前不是无痕标签", Toast.LENGTH_SHORT).show();
            return;
        }
        tabManager.closeTab(tabManager.getActiveIndex());
        Toast.makeText(this, "已退出无痕浏览", Toast.LENGTH_SHORT).show();
        XpLog.i("Incognito", "exit incognito tab");
    }

    @Override
    public void onToggleDesktop() {
        BrowserTab tab = activeTab();
        if (tab == null) return;
        boolean next = !tab.desktopMode;
        tabManager.setTabDesktopMode(tab, next);
        chrome.setDesktopMode(next);
        Toast.makeText(this, next ? "当前标签：桌面版" : "当前标签：手机版", Toast.LENGTH_SHORT).show();
        XpLog.i("MainActivity", "tab desktop mode=" + next);
    }

    @Override
    public void onShare() {
        WebView view = webView();
        if (view == null || view.getUrl() == null) return;
        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType("text/plain");
        intent.putExtra(Intent.EXTRA_TEXT, view.getUrl());
        startActivity(Intent.createChooser(intent, "分享页面"));
    }

    @Override
    public void onMore() { showMoreMenu(); }

    @Override
    public void onLoadUrl(String input) {
        removeErrorOverlay();
        ProxyProfile proxy = ProxyProfile.load(this);
        if (proxy.enabled && !ProxyManager.isReady()) {
            Toast.makeText(this, "代理未就绪，已阻止直连", Toast.LENGTH_SHORT).show();
            return;
        }
        String value = input == null ? "" : input.trim();
        if (value.isEmpty()) {
            Toast.makeText(this, "请输入网址或搜索内容", Toast.LENGTH_SHORT).show();
            return;
        }
        if (webView() == null) return;
        if (value.startsWith("http://") || value.startsWith("https://") || value.startsWith("file://")) {
            webView().loadUrl(value);
        } else if (value.matches("^(localhost|\\d{1,3}(\\.\\d{1,3}){3})([:/?#].*)?$")) {
            // localhost 和 IPv4 地址（局域网设备、本机服务）按网址打开，而不是当成搜索词发给搜索引擎。
            // 这类地址通常没有 HTTPS，所以用 http://。
            webView().loadUrl("http://" + value);
        } else if (value.matches("^[\\w.-]+\\.[a-zA-Z]{2,}([:/?#].*)?$")) {
            webView().loadUrl("https://" + value);
        } else {
            webView().loadUrl("https://www.bing.com/search?q=" + Uri.encode(value));
        }
        XpLog.i("MainActivity", "load address");
    }

    private void showTabs() {
        List<BrowserTab> tabs = tabManager.getTabs();
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(12), dp(8), dp(12), dp(12));
        for (int i = 0; i < tabs.size(); i++) {
            BrowserTab tab = tabs.get(i);
            TextView row = new TextView(this);
            row.setText((i == tabManager.getActiveIndex() ? "● " : "○ ") + tab.title
                    + (tab.incognito ? "  · 无痕" : ""));
            row.setTextColor(ThemeManager.text(this));
            row.setTextSize(15);
            row.setPadding(dp(14), dp(13), dp(14), dp(13));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(i == tabManager.getActiveIndex() ? ThemeManager.barButton(this) : 0x00000000);
            bg.setCornerRadius(dp(12));
            row.setBackground(bg);
            final int index = i;
            row.setOnClickListener(v -> {
                if (tabsDialog != null) tabsDialog.dismiss();
                tabManager.switchTo(index);
            });
            root.addView(row);
        }
        LinearLayout actions1 = new LinearLayout(this);
        actions1.setPadding(0, dp(10), 0, 0);
        actions1.addView(dialogAction("新建", v -> {
            if (tabsDialog != null) tabsDialog.dismiss();
            tabManager.newTab(HOME, true);
        }), weightParams());
        actions1.addView(dialogAction("关闭当前", v -> {
            if (tabsDialog != null) tabsDialog.dismiss();
            tabManager.closeTab(tabManager.getActiveIndex());
        }), weightParams());
        root.addView(actions1);
        LinearLayout actions2 = new LinearLayout(this);
        actions2.setPadding(0, dp(8), 0, 0);
        actions2.addView(dialogAction("添加到主页", v -> {
            if (tabsDialog != null) tabsDialog.dismiss();
            addCurrentToHome();
        }), weightParams());
        actions2.addView(dialogAction("添加书签", v -> {
            if (tabsDialog != null) tabsDialog.dismiss();
            addBookmark();
        }), weightParams());
        root.addView(actions2);
        tabsDialog = new AlertDialog.Builder(this)
                .setTitle("标签页")
                .setView(root)
                .setNegativeButton("关闭", null)
                .create();
        tabsDialog.show();
    }

    private TextView dialogAction(String text, View.OnClickListener click) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextColor(ThemeManager.accent(this));
        view.setTextSize(14);
        view.setGravity(Gravity.CENTER);
        view.setPadding(dp(8), dp(11), dp(8), dp(11));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(ThemeManager.barButton(this));
        bg.setCornerRadius(dp(14));
        view.setBackground(bg);
        view.setOnClickListener(click);
        return view;
    }

    private LinearLayout.LayoutParams weightParams() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        params.setMargins(dp(4), 0, dp(4), 0);
        return params;
    }

    private void addCurrentToHome() {
        WebView view = webView();
        if (view == null || view.getUrl() == null || !view.getUrl().startsWith("http")) {
            Toast.makeText(this, "当前页面不能添加到主页", Toast.LENGTH_SHORT).show();
            return;
        }
        String title = view.getTitle();
        String defaultName = title == null || title.isEmpty() ? view.getUrl() : title;
        String defaultIcon = defaultName.isEmpty() ? "?" : defaultName.substring(0, 1);
        BrowserTab tab = activeTab();
        boolean currentDesktop = tab != null && tab.desktopMode;

        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), dp(8), dp(20), dp(8));
        EditText name = editForDialog("名称", defaultName);
        EditText url = editForDialog("网址", view.getUrl());
        EditText icon = editForDialog("图标文字（1 个字符）", defaultIcon);
        android.widget.Spinner mode = new android.widget.Spinner(this);
        android.widget.ArrayAdapter<String> adapter = new android.widget.ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item, new String[]{"手机版打开", "桌面版打开"});
        mode.setAdapter(adapter);
        mode.setSelection(currentDesktop ? 1 : 0);
        CheckBox favicon = new CheckBox(this);
        favicon.setText("使用网站自己的图标");
        favicon.setTextColor(ThemeManager.text(this));
        favicon.setChecked(true);
        form.addView(labelForDialog("名称")); form.addView(name);
        form.addView(labelForDialog("网址")); form.addView(url);
        form.addView(labelForDialog("图标文字")); form.addView(icon);
        form.addView(labelForDialog("默认打开方式")); form.addView(mode);
        form.addView(favicon);

        new AlertDialog.Builder(this)
                .setTitle("添加到主页")
                .setView(form)
                .setPositiveButton("保存", (d, w) -> {
                    try {
                        JSONObject item = new JSONObject();
                        String n = name.getText().toString().trim();
                        String u = url.getText().toString().trim();
                        if (!u.startsWith("http")) u = "https://" + u.replaceFirst("^/+", "");
                        item.put("name", n.isEmpty() ? u : n);
                        item.put("url", u);
                        item.put("icon", icon.getText().toString().trim().isEmpty()
                                ? u.substring(0, 1) : icon.getText().toString().trim().substring(0, 1));
                        item.put("desktop", mode.getSelectedItemPosition() == 1);
                        if (favicon.isChecked()) {
                            try {
                                String domain = android.net.Uri.parse(u).getHost();
                                item.put("iconUrl", "https://icons.duckduckgo.com/ip3/" + domain + ".ico");
                            } catch (Exception ignored) {}
                        }
                        commitHomeShortcut(item);
                    } catch (Exception e) {
                        XpLog.e("HomeShortcut", "build failed", e);
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private EditText editForDialog(String hint, String value) {
        EditText edit = new EditText(this);
        edit.setHint(hint);
        edit.setText(value);
        edit.setSingleLine(true);
        edit.setTextColor(ThemeManager.text(this));
        edit.setHintTextColor(ThemeManager.subtext(this));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(ThemeManager.field(this));
        bg.setCornerRadius(dp(10));
        bg.setStroke(dp(1), ThemeManager.barStroke(this));
        edit.setBackground(bg);
        edit.setPadding(dp(12), dp(8), dp(12), dp(8));
        return edit;
    }

    private TextView labelForDialog(String text) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextColor(ThemeManager.subtext(this));
        view.setTextSize(11);
        view.setPadding(0, dp(8), 0, dp(2));
        return view;
    }

    private void commitHomeShortcut(JSONObject item) {
        WebView writer = new WebView(this);
        writer.getSettings().setJavaScriptEnabled(true);
        writer.getSettings().setDomStorageEnabled(true);
        writer.setVisibility(View.INVISIBLE);
        root.addView(writer, new FrameLayout.LayoutParams(1, 1));
        writer.setWebViewClient(new android.webkit.WebViewClient() {
            @Override public void onPageFinished(WebView view, String url) {
                String js = "window.xpAddShortcut && window.xpAddShortcut(" + item + ");";
                writer.evaluateJavascript(js, result -> {
                    root.removeView(writer);
                    writer.destroy();
                    Toast.makeText(MainActivity.this, "已添加到主页", Toast.LENGTH_SHORT).show();
                    XpLog.i("HomeShortcut", "saved " + item);
                });
            }
        });
        writer.loadUrl(HOME);
    }

    private void showMoreMenu() {
        BrowserTab current = activeTab();
        boolean incognito = current != null && current.incognito;
        java.util.List<String> options = new java.util.ArrayList<>();
        options.add("添加书签");
        options.add("书签");
        options.add("历史记录");
        options.add("清空历史记录");
        options.add("页面内查找");
        options.add("新建无痕标签");
        if (incognito) options.add("退出无痕浏览");
        options.add("分享页面");
        if (settings.getString("back_boundary_url", null) != null) options.add("清除返回终点");
        options.add("AI 助手");
        options.add("锁定浏览器");
        options.add("设置");
        new AlertDialog.Builder(this)
                .setTitle("更多")
                .setItems(options.toArray(new String[0]), (d, which) -> handleMore(options.get(which)))
                .show();
    }

    private void handleMore(String option) {
        switch (option) {
            case "添加书签": addBookmark(); break;
            case "书签": showBookmarks(); break;
            case "历史记录": startActivityForResult(new Intent(this, HistoryActivity.class), 2001); break;
            case "清空历史记录":
                BrowserDatabase.get(this).clearHistory();
                refreshHomeRecents();
                Toast.makeText(this, "历史记录已清空", Toast.LENGTH_SHORT).show();
                break;
            case "页面内查找": showFindDialog(); break;
            case "新建无痕标签": tabManager.newTab(HOME, true); break;
            case "退出无痕浏览": onExitIncognito(); break;
            case "分享页面": onShare(); break;
            case "清除返回终点":
                settings.edit().remove("back_boundary_url").apply();
                Toast.makeText(this, "返回终点已清除", Toast.LENGTH_SHORT).show();
                break;
            case "AI 助手": startActivity(new Intent(this, AiActivity.class)); break;
            case "锁定浏览器": lock(); break;
            case "设置": startActivity(new Intent(this, SettingsActivity.class)); break;
        }
    }

    private void addBookmark() {
        WebView view = webView();
        if (view == null || view.getUrl() == null || !view.getUrl().startsWith("http")) {
            Toast.makeText(this, "当前页面不能收藏", Toast.LENGTH_SHORT).show();
            return;
        }
        BrowserTab tab = activeTab();
        int defaultChoice = tab != null && tab.desktopMode ? 1 : 0;
        final int[] choice = {defaultChoice};
        new AlertDialog.Builder(this)
                .setTitle("添加书签")
                .setSingleChoiceItems(new String[]{"手机版打开", "桌面版打开"}, defaultChoice,
                        (d, which) -> choice[0] = which)
                .setPositiveButton("添加", (d, w) -> {
                    BrowserDatabase.get(this).addBookmark(view.getUrl(),
                            tab == null ? view.getTitle() : tab.title, choice[0] == 1);
                    Toast.makeText(this, "已添加书签", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void showBookmarks() {
        List<SiteEntry> entries = BrowserDatabase.get(this).getBookmarks();
        if (entries.isEmpty()) {
            Toast.makeText(this, "还没有书签", Toast.LENGTH_SHORT).show();
            return;
        }
        String[] titles = new String[entries.size()];
        for (int i = 0; i < entries.size(); i++) titles[i] = entries.get(i).title;
        new AlertDialog.Builder(this)
                .setTitle("书签")
                .setItems(titles, (d, which) -> {
                    SiteEntry entry = entries.get(which);
                    BrowserTab tab = activeTab();
                    if (tab != null) {
                        tabManager.setTabDesktopMode(tab, entry.desktop);
                        chrome.setDesktopMode(entry.desktop);
                    }
                    if (webView() != null) webView().loadUrl(entry.url);
                })
                .setPositiveButton("关闭", null)
                .show();
    }

    private void showFindDialog() {
        EditText input = new EditText(this);
        input.setHint("输入要查找的文字");
        input.setSingleLine(true);
        new AlertDialog.Builder(this)
                .setTitle("页面内查找")
                .setView(input)
                .setPositiveButton("查找", (d, w) -> {
                    WebView view = webView();
                    if (view != null) view.findAllAsync(input.getText().toString());
                })
                .setNeutralButton("下一个", (d, w) -> {
                    WebView view = webView();
                    if (view != null) view.findNext(true);
                })
                .setNegativeButton("关闭", null)
                .show();
    }

    private void applyHomeTheme() {
        WebView view = webView();
        if (view == null || !HOME.equals(view.getUrl())) return;
        String theme = ThemeManager.homeTheme(this);
        view.evaluateJavascript("window.xpSetTheme && window.xpSetTheme('" + theme + "')", null);
    }

    private void refreshHomeRecents() {
        WebView view = webView();
        if (view == null || !HOME.equals(view.getUrl())) return;
        List<SiteEntry> entries = BrowserDatabase.get(this).getRecent(6);
        JSONArray array = new JSONArray();
        for (SiteEntry entry : entries) {
            try {
                JSONObject object = new JSONObject();
                object.put("title", entry.title);
                object.put("url", entry.url);
                array.put(object);
            } catch (Exception ignored) {}
        }
        String js = "window.xpSetRecent && window.xpSetRecent(" + array + ");";
        view.evaluateJavascript(js, null);
    }

    private void handleDownload(String url, String userAgent, String contentDisposition, String mimeType) {
        ProxyProfile proxy = ProxyProfile.load(this);
        if (proxy.enabled && PrivacySettings.blockSystemDownloader(this)) {
            downloadThroughProxy(url, userAgent, contentDisposition, mimeType);
            return;
        }
        try {
            DownloadManager.Request request = new DownloadManager.Request(Uri.parse(url));
            request.setMimeType(mimeType);
            if (userAgent != null) request.addRequestHeader("User-Agent", userAgent);
            // 需要登录态的下载必须带上网页的 Cookie，否则服务器会返回登录页或 403。
            String cookie = CookieManager.getInstance().getCookie(url);
            if (cookie != null && !cookie.isEmpty()) request.addRequestHeader("Cookie", cookie);
            String filename = android.webkit.URLUtil.guessFileName(url, contentDisposition, mimeType);
            request.setTitle(filename);
            request.setDescription("XP浏览器下载");
            request.allowScanningByMediaScanner();
            request.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            request.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, filename);
            DownloadManager manager = (DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE);
            manager.enqueue(request);
            Toast.makeText(this, "已加入下载", Toast.LENGTH_SHORT).show();
            XpLog.i("Download", "queued " + url);
        } catch (Exception e) {
            XpLog.e("Download", "failed", e);
            Toast.makeText(this, "下载失败: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void downloadThroughProxy(String url, String userAgent, String contentDisposition, String mimeType) {
        String filename = android.webkit.URLUtil.guessFileName(url, contentDisposition, mimeType);
        if (url.startsWith("data:")) {
            downloadDataUrl(url, filename, mimeType);
            return;
        }
        if (url.startsWith("blob:")) {
            WebView source = webView();
            if (source == null) {
                Toast.makeText(this, "找不到当前页面，无法读取 blob 下载", Toast.LENGTH_SHORT).show();
                return;
            }
            Toast.makeText(this, "正在读取页面文件…", Toast.LENGTH_SHORT).show();
            String js = "(async function(){try{var r=await fetch(" + JSONObject.quote(url)
                    + ");var b=await r.blob();var f=new FileReader();return await new Promise(function(res,rej){f.onload=function(){res(f.result);};f.onerror=rej;f.readAsDataURL(b);});}catch(e){return 'ERR:'+e;}})()";
            source.evaluateJavascript(js, value -> {
                String data = value;
                try { data = new JSONObject("{\"v\":" + value + "}").getString("v"); }
                catch (Exception ignored) {}
                if (data != null && data.startsWith("data:")) {
                    downloadDataUrl(data, filename, mimeType);
                } else {
                    Toast.makeText(this, "无法读取页面文件下载", Toast.LENGTH_SHORT).show();
                    XpLog.w("Download", "blob read failed: " + value);
                }
            });
            return;
        }
        Toast.makeText(this, "代理下载中…", Toast.LENGTH_SHORT).show();
        // 在主线程先取 Cookie，再交给后台线程使用。
        final String cookie = CookieManager.getInstance().getCookie(url);
        new Thread(() -> {
            HttpURLConnection conn = null;
            try {
                conn = XpHttp.open(this, new URL(url));
                conn.setConnectTimeout(20000);
                conn.setReadTimeout(120000);
                if (userAgent != null) conn.setRequestProperty("User-Agent", userAgent);
                if (cookie != null && !cookie.isEmpty()) conn.setRequestProperty("Cookie", cookie);
                int code = conn.getResponseCode();
                if (code < 200 || code >= 300) throw new IllegalStateException("HTTP " + code);
                String mime = mimeType == null || mimeType.isEmpty()
                        ? conn.getContentType() : mimeType;
                if (mime == null || mime.isEmpty()) mime = "application/octet-stream";
                saveDownloadStream(filename, mime, conn.getInputStream());
                XpLog.i("Download", "proxy download done " + filename);
                runOnUiThread(() -> Toast.makeText(this,
                        "下载完成：Download/XP浏览器/" + filename, Toast.LENGTH_LONG).show());
            } catch (Exception e) {
                XpLog.e("Download", "proxy download failed", e);
                runOnUiThread(() -> Toast.makeText(this,
                        "下载失败：" + e.getMessage(), Toast.LENGTH_LONG).show());
            } finally {
                if (conn != null) conn.disconnect();
            }
        }, "xp-proxy-download").start();
    }

    private void downloadDataUrl(String dataUrl, String filename, String mimeType) {
        try {
            int comma = dataUrl.indexOf(',');
            if (comma < 0) throw new IllegalArgumentException("无效 data URL");
            String meta = dataUrl.substring(0, comma);
            boolean base64 = meta.contains(";base64");
            String payload = dataUrl.substring(comma + 1);
            byte[] bytes = base64
                    ? android.util.Base64.decode(payload, android.util.Base64.DEFAULT)
                    : Uri.decode(payload).getBytes(java.nio.charset.StandardCharsets.UTF_8);
            String mime = mimeType == null || mimeType.isEmpty() ? "application/octet-stream" : mimeType;
            new Thread(() -> {
                try {
                    saveDownloadBytes(filename, mime, bytes);
                    XpLog.i("Download", "data download done " + filename);
                    runOnUiThread(() -> Toast.makeText(this,
                            "下载完成：Download/XP浏览器/" + filename, Toast.LENGTH_LONG).show());
                } catch (Exception e) {
                    XpLog.e("Download", "data download failed", e);
                    runOnUiThread(() -> Toast.makeText(this,
                            "下载失败：" + e.getMessage(), Toast.LENGTH_LONG).show());
                }
            }, "xp-data-download").start();
        } catch (Exception e) {
            Toast.makeText(this, "下载失败：" + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void saveDownloadStream(String filename, String mime, InputStream in) throws Exception {
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, filename);
        values.put(MediaStore.MediaColumns.MIME_TYPE, mime);
        values.put(MediaStore.MediaColumns.RELATIVE_PATH,
                Environment.DIRECTORY_DOWNLOADS + "/XP浏览器");
        Uri target = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
        if (target == null) throw new IllegalStateException("无法创建下载文件");
        try (InputStream input = in;
             OutputStream out = getContentResolver().openOutputStream(target)) {
            if (out == null) throw new IllegalStateException("无法写入下载文件");
            byte[] buf = new byte[16384];
            int n;
            while ((n = input.read(buf)) != -1) out.write(buf, 0, n);
            out.flush();
        }
    }

    private void saveDownloadBytes(String filename, String mime, byte[] bytes) throws Exception {
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, filename);
        values.put(MediaStore.MediaColumns.MIME_TYPE, mime);
        values.put(MediaStore.MediaColumns.RELATIVE_PATH,
                Environment.DIRECTORY_DOWNLOADS + "/XP浏览器");
        Uri target = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
        if (target == null) throw new IllegalStateException("无法创建下载文件");
        try (OutputStream out = getContentResolver().openOutputStream(target)) {
            if (out == null) throw new IllegalStateException("无法写入下载文件");
            out.write(bytes);
            out.flush();
        }
    }

    @Override
    public void onTabStateChanged(BrowserTab tab) {
        if (tab == null) return;
        BrowserSession.setActive(tab.webView);
        chrome.setIncognito(tab.incognito);
        chrome.setDesktopMode(tab.desktopMode);
        String url = tab.webView.getUrl();
        if (url != null) chrome.setUrl(url);
    }

    @Override
    public void onPageStarted(BrowserTab tab, String url) {
        if ((url.startsWith("http://") || url.startsWith("https://"))
                && ProxyProfile.load(this).enabled && !ProxyManager.isReady()) {
            tab.webView.stopLoading();
            showErrorOverlay(url, "代理未就绪，已阻止直连");
            return;
        }
        if (tab == tabManager.active()) {
            if (errorOverlay != null) removeErrorOverlay();
            chrome.setIncognito(tab.incognito);
            chrome.setDesktopMode(tab.desktopMode);
            chrome.setUrl(url);
        }
    }

    @Override
    public void onPageFinished(BrowserTab tab, String url) {
        if (tab == tabManager.active()) chrome.setUrl(url);
        refreshHomeRecents();
        applyHomeTheme();
        WebView current = webView();
        BrowserTab active = activeTab();
        if (current != null && HOME.equals(current.getUrl()) && active != null) {
            current.evaluateJavascript("window.xpSetCurrentMode && window.xpSetCurrentMode('"
                    + (active.desktopMode ? "desktop" : "mobile") + "')", null);
        }
        if (settings.getBoolean("auto_relock", false) && !locked) {
            // 先取消上一次还没触发的任务，只保留最后一次。
            main.removeCallbacks(relockRunnable);
            main.postDelayed(relockRunnable, 1500);
        }
        XpLog.i("Browser", "page finished: " + url);
    }

    @Override
    public void onProgress(int progress) {
        chrome.setProgress(progress);
    }

    @Override
    public void onDownloadRequested(String url, String userAgent, String contentDisposition, String mimeType) {
        handleDownload(url, userAgent, contentDisposition, mimeType);
    }

    @Override
    public void onShowCustomView(View view, WebChromeClient.CustomViewCallback callback) {
        customViewCallback = callback;
        fullscreenContainer.removeAllViews();
        fullscreenContainer.addView(view, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        fullscreenContainer.setVisibility(View.VISIBLE);
        chrome.show(false);
        unlockDot.setVisibility(View.GONE);
        enterImmersive();
        XpLog.i("Fullscreen", "enter");
    }

    @Override
    public void onShowFileChooser(ValueCallback<Uri[]> callback, WebChromeClient.FileChooserParams params) {
        if (filePathCallback != null) filePathCallback.onReceiveValue(null);
        filePathCallback = callback;
        // ACTION_OPEN_DOCUMENT 走系统文件选择器（SAF），不需要 READ_EXTERNAL_STORAGE 权限。
        launchFileChooser(callback, params);
    }

    private void launchFileChooser(ValueCallback<Uri[]> callback, WebChromeClient.FileChooserParams params) {
        try {
            android.content.Intent pick = new android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT);
            pick.addCategory(android.content.Intent.CATEGORY_OPENABLE);

            // accept 可能是 "image/*,video/*" 或 ".pdf,.docx"，这里统一转换成 MIME 类型列表。
            java.util.LinkedHashSet<String> mimes = new java.util.LinkedHashSet<>();
            String[] accept = params.getAcceptTypes();
            if (accept != null) {
                for (String group : accept) {
                    if (group == null) continue;
                    for (String token : group.split(",")) {
                        String t = token.trim().toLowerCase(Locale.ROOT);
                        if (t.isEmpty()) continue;
                        if (t.startsWith(".")) {
                            String m = android.webkit.MimeTypeMap.getSingleton()
                                    .getMimeTypeFromExtension(t.substring(1));
                            if (m != null) mimes.add(m);
                        } else if (t.contains("/")) {
                            mimes.add(t);
                        }
                    }
                }
            }
            if (mimes.size() == 1) {
                pick.setType(mimes.iterator().next());
            } else {
                pick.setType("*/*");
                if (mimes.size() > 1) {
                    pick.putExtra(android.content.Intent.EXTRA_MIME_TYPES, mimes.toArray(new String[0]));
                }
            }

            if (params.getMode() == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE) {
                pick.putExtra(android.content.Intent.EXTRA_ALLOW_MULTIPLE, true);
            }
            pick.addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivityForResult(android.content.Intent.createChooser(pick, "选择文件"), 1001);
            XpLog.i("FileChooser", "opened mode=" + params.getMode()
                    + " accept=" + java.util.Arrays.toString(params.getAcceptTypes())
                    + " mimes=" + mimes);
        } catch (Exception e) {
            // 必须回调 null，否则网页上的 <input type=file> 会一直挂起。
            callback.onReceiveValue(null);
            filePathCallback = null;
            XpLog.e("FileChooser", "open failed", e);
            Toast.makeText(this, "无法打开文件选择器", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == 1001 && filePathCallback != null) {
            XpLog.i("FileChooser", "result code=" + resultCode
                    + " data=" + (data == null ? "null" : data.toString())
                    + " clip=" + (data == null || data.getClipData() == null ? 0 : data.getClipData().getItemCount()));
            java.util.ArrayList<android.net.Uri> list = new java.util.ArrayList<>();
            if (resultCode == RESULT_OK && data != null) {
                android.content.ClipData clip = data.getClipData();
                if (clip != null) {
                    for (int i = 0; i < clip.getItemCount(); i++) {
                        android.net.Uri uri = clip.getItemAt(i).getUri();
                        if (uri != null) list.add(uri);
                    }
                } else if (data.getData() != null) {
                    list.add(data.getData());
                }
            }
            android.net.Uri[] uris = list.isEmpty() ? null : list.toArray(new android.net.Uri[0]);
            filePathCallback.onReceiveValue(uris);
            filePathCallback = null;
            int count = uris == null ? 0 : uris.length;
            XpLog.i("FileChooser", "parsed count=" + count);
        } else if (requestCode == 2001 && resultCode == RESULT_OK && data != null) {
            String url = data.getStringExtra("url");
            if (url != null && webView() != null) webView().loadUrl(url);
        }
    }

    @Override
    public void onReceivedError(BrowserTab tab, String url, int code, String description, boolean mainFrame) {
        if (!mainFrame || tab != tabManager.active()) return;
        XpLog.w("Browser", "load error " + code + " " + description + " " + url);
        showErrorOverlay(url, description);
    }

    private void showErrorOverlay(String url, String description) {
        removeErrorOverlay();
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setPadding(dp(28), dp(40), dp(28), dp(40));
        box.setBackgroundColor(ThemeManager.errorBg(this));
        TextView title = new TextView(this);
        title.setText("页面加载失败");
        title.setTextColor(ThemeManager.text(this));
        title.setTextSize(22);
        title.setGravity(Gravity.CENTER);
        box.addView(title);
        TextView detail = new TextView(this);
        detail.setText((description == null ? "网络连接失败" : description) + "\n" + (url == null ? "" : url));
        detail.setTextColor(ThemeManager.subtext(this));
        detail.setTextSize(12);
        detail.setGravity(Gravity.CENTER);
        detail.setPadding(0, dp(12), 0, dp(22));
        box.addView(detail);
        LinearLayout actions = new LinearLayout(this);
        actions.setGravity(Gravity.CENTER);
        TextView retry = errorButton("重试");
        retry.setOnClickListener(v -> {
            removeErrorOverlay();
            WebView view = webView();
            if (view != null) view.reload();
        });
        TextView home = errorButton("回主页");
        home.setOnClickListener(v -> {
            removeErrorOverlay();
            WebView view = webView();
            if (view != null) view.loadUrl(HOME);
        });
        actions.addView(retry);
        actions.addView(home);
        box.addView(actions);
        errorOverlay = box;
        int chromeIndex = root.indexOfChild(chrome);
        FrameLayout.LayoutParams overlayParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        root.addView(errorOverlay, Math.max(0, chromeIndex), overlayParams);
        chrome.show(!locked);
        unlockDot.bringToFront();
    }

    private TextView errorButton(String text) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextColor(ThemeManager.text(this));
        view.setTextSize(14);
        view.setGravity(Gravity.CENTER);
        view.setPadding(dp(22), dp(12), dp(22), dp(12));
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setColor(ThemeManager.isLight(this) ? 0x224DA3FF : 0x334DA3FF);
        bg.setCornerRadius(dp(14));
        bg.setStroke(dp(1), 0x664DA3FF);
        view.setBackground(bg);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.setMargins(dp(6), 0, dp(6), 0);
        view.setLayoutParams(params);
        return view;
    }

    private void removeErrorOverlay() {
        if (errorOverlay != null) {
            root.removeView(errorOverlay);
            errorOverlay = null;
        }
    }

    @Override
    public void onPermissionRequest(PermissionRequest request) {
        runOnUiThread(() -> {
            // 让用户看清是哪个网站在请求什么权限，而不是一串原始的 android.webkit.resource.* 字符串。
            Uri originUri = request.getOrigin();
            String origin = originUri == null ? "未知来源" : originUri.toString();
            StringBuilder what = new StringBuilder();
            for (String resource : request.getResources()) {
                if (what.length() > 0) what.append("、");
                what.append(describeWebPermission(resource));
            }
            new AlertDialog.Builder(this)
                    .setTitle("网站权限请求")
                    .setMessage(origin + "\n\n请求使用：" + what)
                    .setPositiveButton("允许", (d, w) -> request.grant(request.getResources()))
                    .setNegativeButton("拒绝", (d, w) -> request.deny())
                    // 点对话框外面或按返回取消时也要明确拒绝，否则网页的请求会一直挂起。
                    .setOnCancelListener(d -> request.deny())
                    .show();
        });
    }

    private String describeWebPermission(String resource) {
        if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(resource)) return "摄像头";
        if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(resource)) return "麦克风";
        if (PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID.equals(resource)) return "受保护的媒体";
        if (PermissionRequest.RESOURCE_MIDI_SYSEX.equals(resource)) return "MIDI 设备";
        return resource;
    }

    @Override
    public void onHideCustomView() {
        // 注意：这里不要再调用 customViewCallback.onCustomViewHidden()，
        // 否则会和 exitCustomView() / WebView 的回调互相递归。
        customViewCallback = null;
        fullscreenContainer.removeAllViews();
        fullscreenContainer.setVisibility(View.GONE);
        unlockDot.setVisibility(View.VISIBLE);
        chrome.show(!locked);
        enterImmersive();
        XpLog.i("Fullscreen", "exit");
    }

    private void enterImmersive() {
        getWindow().setDecorFitsSystemWindows(false);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS);
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Color.TRANSPARENT);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        WindowInsetsController controller = getWindow().getDecorView().getWindowInsetsController();
        if (controller != null) {
            controller.hide(WindowInsets.Type.systemBars());
            controller.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            enterImmersive();
            root.postDelayed(this::enterImmersive, 250);
        }
    }

    // ---------------- AI 代理：状态条 / 确认 / 提问 ----------------

    @Override
    public void onAgentStatus(boolean running, String phase, String detail, int step, int max) {
        if (agentPill == null) return;
        main.removeCallbacks(agentPillHider);
        agentPill.setState(running, phase, detail, step, max);
        // 任务结束后保留结果 10 秒，点“查看”可打开完整对话
        if (!running && phase != null && !phase.isEmpty()) main.postDelayed(agentPillHider, 10000);
    }

    @Override
    public void confirm(String title, String message,
                        com.xpbrowser.app.ai.AiAgentSession.ConfirmCallback callback) {
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(message)
                .setCancelable(false)
                .setPositiveButton("允许", (d, w) -> callback.onResult(true))
                .setNegativeButton("拒绝", (d, w) -> callback.onResult(false))
                .show();
    }

    @Override
    public void ask(String question, com.xpbrowser.app.ai.AiAgentSession.AskCallback callback) {
        EditText input = new EditText(this);
        input.setMaxLines(4);
        FrameLayout box = new FrameLayout(this);
        box.setPadding(dp(20), dp(8), dp(20), 0);
        box.addView(input);
        new AlertDialog.Builder(this)
                .setTitle("AI 需要你的回复")
                .setMessage(question)
                .setView(box)
                .setCancelable(false)
                .setPositiveButton("发送", (d, w) -> callback.onResult(input.getText().toString()))
                .setNegativeButton("取消任务", (d, w) -> callback.onResult(null))
                .show();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
