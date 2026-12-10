package com.xpbrowser.app.browser;

import android.content.pm.PackageInfo;
import android.webkit.WebSettings;
import android.webkit.WebView;

import androidx.webkit.UserAgentMetadata;
import androidx.webkit.WebSettingsCompat;
import androidx.webkit.WebViewFeature;

import com.xpbrowser.app.core.XpLog;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 让 WebView 对网站“看起来像一个普通的 Chrome”，避免 Gemini / Google 这类站点把它当成不受支持的内嵌浏览器：
 *
 * 1. UA 里的 Chrome 大版本号取自设备上真实的 WebView，不再写死 136，
 *    这样 UA 与 Sec-CH-UA（Client Hints）、真实引擎能力彼此一致。
 * 2. 去掉 WebView 默认附带的 X-Requested-With: 应用包名 请求头（它会暴露“这是个 App 内嵌 WebView”）。
 * 3. 把 Client Hints 品牌里的 “Android WebView” 换成 “Google Chrome”，并和 UA 的手机/桌面模式保持一致。
 */
public final class UserAgents {
    private static int major = -1;

    private UserAgents() {}

    private static int major() {
        if (major > 0) return major;
        int m = 136;
        try {
            PackageInfo p = WebView.getCurrentWebViewPackage();
            if (p != null && p.versionName != null) {
                String v = p.versionName;
                int dot = v.indexOf('.');
                m = Integer.parseInt(dot > 0 ? v.substring(0, dot) : v);
            }
        } catch (Throwable ignored) {}
        major = m;
        return m;
    }

    public static String mobile() {
        return "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) "
                + "Chrome/" + major() + ".0.0.0 Mobile Safari/537.36";
    }

    public static String desktop() {
        return "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) "
                + "Chrome/" + major() + ".0.0.0 Safari/537.36";
    }

    /** 设置 UA、请求头和 Client Hints。每次切换手机/桌面模式时都要调用。 */
    public static void configure(WebView webView, boolean desktop) {
        WebSettings settings = webView.getSettings();
        settings.setUserAgentString(desktop ? desktop() : mobile());
        try {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST)) {
                WebSettingsCompat.setRequestedWithHeaderOriginAllowList(settings, Collections.<String>emptySet());
            }
        } catch (Throwable t) {
            XpLog.w("UserAgents", "X-Requested-With removal failed: " + t.getMessage());
        }
        try {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.USER_AGENT_METADATA)) {
                applyMetadata(settings, desktop);
            }
        } catch (Throwable t) {
            XpLog.w("UserAgents", "client hints failed: " + t.getMessage());
        }
    }

    private static void applyMetadata(WebSettings settings, boolean desktop) {
        String m = String.valueOf(major());
        String full = m + ".0.0.0";
        List<UserAgentMetadata.BrandVersion> brands = new ArrayList<>();
        brands.add(new UserAgentMetadata.BrandVersion.Builder()
                .setBrand("Chromium").setMajorVersion(m).setFullVersion(full).build());
        brands.add(new UserAgentMetadata.BrandVersion.Builder()
                .setBrand("Google Chrome").setMajorVersion(m).setFullVersion(full).build());
        brands.add(new UserAgentMetadata.BrandVersion.Builder()
                .setBrand("Not.A/Brand").setMajorVersion("24").setFullVersion("24.0.0.0").build());
        UserAgentMetadata.Builder b = new UserAgentMetadata.Builder(WebSettingsCompat.getUserAgentMetadata(settings))
                .setBrandVersionList(brands)
                .setFullVersion(full)
                .setMobile(!desktop)
                .setPlatform(desktop ? "Windows" : "Android");
        if (desktop) {
            b.setPlatformVersion("10.0.0").setArchitecture("x86").setBitness(64).setModel("");
        }
        WebSettingsCompat.setUserAgentMetadata(settings, b.build());
    }
}
