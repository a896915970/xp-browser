package com.xpbrowser.app.proxy;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import androidx.webkit.ProxyConfig;
import androidx.webkit.ProxyController;
import androidx.webkit.WebViewFeature;

import com.xpbrowser.app.core.XpLog;

public final class ProxyManager {
    public interface Callback {
        void onResult(boolean success, String message);
    }

    private ProxyManager() {}

    public static boolean isReady() {
        return ProxyBridge.currentPort() > 0;
    }

    public static boolean isSupported() {
        try {
            return WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE);
        } catch (Throwable t) {
            XpLog.e("ProxyManager", "feature check failed", t);
            return false;
        }
    }

    public static void apply(Context context, ProxyProfile profile, Callback callback) {
        Handler main = new Handler(Looper.getMainLooper());
        if (!profile.enabled) {
            clear(context, callback);
            return;
        }
        if (!profile.isConfigured()) {
            callback.onResult(false, "代理配置不完整");
            return;
        }
        if (!isSupported()) {
            callback.onResult(false, "当前 WebView 不支持应用内代理");
            return;
        }
        try {
            int localPort = ProxyBridge.start(profile);
            ProxyConfig config = new ProxyConfig.Builder()
                    .addProxyRule("http://127.0.0.1:" + localPort)
                    .addBypassRule("<local>")
                    .build();
            XpLog.i("ProxyManager", "apply " + profile.type + " " + profile.host + ":" + profile.port
                    + " via local:" + localPort);
            ProxyController.getInstance().setProxyOverride(config, main::post, () -> {
                XpLog.i("ProxyManager", "proxy applied");
                callback.onResult(true, "代理已启用");
            });
        } catch (Throwable t) {
            ProxyBridge.stop();
            XpLog.e("ProxyManager", "apply failed", t);
            applyBlackhole(main);
            callback.onResult(false, "代理应用失败: " + t.getMessage());
        }
    }

    private static void applyBlackhole(Handler main) {
        try {
            ProxyConfig config = new ProxyConfig.Builder()
                    .addProxyRule("http://127.0.0.1:9")
                    .build();
            ProxyController.getInstance().setProxyOverride(config, main::post, () ->
                    XpLog.w("ProxyManager", "fail-closed blackhole applied"));
        } catch (Throwable t) {
            XpLog.e("ProxyManager", "blackhole failed", t);
        }
    }

    public static void clear(Context context, Callback callback) {
        Handler main = new Handler(Looper.getMainLooper());
        if (!isSupported()) {
            callback.onResult(false, "当前 WebView 不支持应用内代理");
            return;
        }
        try {
            ProxyController.getInstance().clearProxyOverride(main::post, () -> {
                ProxyBridge.stop();
                XpLog.i("ProxyManager", "proxy cleared");
                callback.onResult(true, "已切换为直连");
            });
        } catch (Throwable t) {
            XpLog.e("ProxyManager", "clear failed", t);
            callback.onResult(false, "清除代理失败: " + t.getMessage());
        }
    }
}
