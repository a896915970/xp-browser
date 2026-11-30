package com.xpbrowser.app.identity;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.xpbrowser.app.core.XpLog;
import com.xpbrowser.app.proxy.ProxyProfile;

/**
 * 身份配置跟随代理自动同步：
 * - 代理开启/切换：查询出口 IP，自动更新时区、语言、经纬度并启用身份注入
 * - 代理关闭：自动停用身份注入并清空代理相关身份字段
 */
public final class IdentitySyncManager {
    public interface Callback {
        void onDone(IdentityProfile profile, String message);
    }

    private IdentitySyncManager() {}

    public static void syncFromProxy(Context context, ProxyProfile proxy, Callback callback) {
        Handler main = new Handler(Looper.getMainLooper());
        if (proxy == null || !proxy.enabled || !proxy.isConfigured()) {
            IdentityProfile profile = IdentityProfile.load(context);
            profile.timezone = "";
            profile.latitude = Double.NaN;
            profile.longitude = Double.NaN;
            if (profile.languageLocked) {
                profile.enabled = true;
                if (profile.language == null || profile.language.isEmpty()) profile.language = "zh-CN";
            } else {
                profile.enabled = false;
                profile.language = "";
            }
            profile.save(context);
            XpLog.i("IdentitySync", "proxy off, identity=" + profile.enabled
                    + " lang=" + profile.language + " locked=" + profile.languageLocked);
            main.post(() -> { if (callback != null) callback.onDone(profile, "代理已关闭，时区/位置已恢复，语言锁定=" + profile.languageLocked); });
            return;
        }
        XpLog.i("IdentitySync", "proxy on, querying exit identity");
        IpGeoLookup.lookup(proxy, (result, error) -> {
            if (result == null) {
                XpLog.e("IdentitySync", "lookup failed: " + error, null);
                main.post(() -> { if (callback != null) callback.onDone(null, "身份同步失败: " + error); });
                return;
            }
            IdentityProfile profile = IdentityProfile.load(context);
            profile.enabled = true;
            profile.timezone = result.timezone == null ? "" : result.timezone;
            if (!profile.languageLocked) {
                profile.language = mapLanguage(result.countryCode, result.language);
            } else if (profile.language == null || profile.language.isEmpty()) {
                profile.language = "zh-CN";
            }
            profile.latitude = result.latitude;
            profile.longitude = result.longitude;
            profile.save(context);
            XpLog.i("IdentitySync", "synced ip=" + result.ip + " tz=" + profile.timezone
                    + " lang=" + profile.language + " lat=" + profile.latitude + " lng=" + profile.longitude);
            main.post(() -> { if (callback != null) callback.onDone(profile, "身份已跟随代理同步"); });
        });
    }

    private static String mapLanguage(String countryCode, String fallback) {
        if (countryCode != null) {
            switch (countryCode.toUpperCase()) {
                case "KR": return "ko-KR";
                case "JP": return "ja-JP";
                case "US": return "en-US";
                case "GB": return "en-GB";
                case "HK": return "zh-HK";
                case "TW": return "zh-TW";
                case "CN": return "zh-CN";
                case "SG": return "en-SG";
                case "DE": return "de-DE";
                case "FR": return "fr-FR";
                case "CA": return "en-CA";
                case "AU": return "en-AU";
            }
        }
        return fallback == null ? "" : fallback;
    }
}
