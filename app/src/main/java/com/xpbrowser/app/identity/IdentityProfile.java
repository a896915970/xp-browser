package com.xpbrowser.app.identity;

import android.content.Context;
import android.content.SharedPreferences;

public class IdentityProfile {
    public boolean enabled;
    public String timezone = "";
    public String language = "zh-CN";
    public boolean languageLocked = true;
    /** Google 系站点是否跳过伪装（兼容 Gemini/登录，默认关闭以保护隐私）。 */
    public boolean skipGoogleInjection = false;
    /** 登录/验证码站点兼容模式：跳过身份伪装，避免 Claude/Google 等风控拦截。 */
    public boolean authCompat = true;
    public double latitude = Double.NaN;
    public double longitude = Double.NaN;

    public boolean hasGeo() {
        return !Double.isNaN(latitude) && !Double.isNaN(longitude);
    }

    public static IdentityProfile load(Context context) {
        SharedPreferences prefs = context.getSharedPreferences("xp_identity", Context.MODE_PRIVATE);
        IdentityProfile profile = new IdentityProfile();
        profile.enabled = prefs.getBoolean("enabled", false);
        profile.timezone = prefs.getString("timezone", "");
        boolean hadLockSetting = prefs.contains("language_locked");
        profile.languageLocked = prefs.getBoolean("language_locked", true);
        profile.skipGoogleInjection = prefs.getBoolean("skip_google_injection", false);
        profile.authCompat = prefs.getBoolean("auth_compat", true);
        profile.language = prefs.getString("language", "zh-CN");
        if (!hadLockSetting) {
            // 旧版本自动同步成了代理语言，这里迁移回默认中文锁定。
            profile.language = "zh-CN";
            profile.languageLocked = true;
            profile.save(context);
        }
        profile.latitude = Double.longBitsToDouble(prefs.getLong("latitude", Double.doubleToLongBits(Double.NaN)));
        profile.longitude = Double.longBitsToDouble(prefs.getLong("longitude", Double.doubleToLongBits(Double.NaN)));
        return profile;
    }

    public void save(Context context) {
        context.getSharedPreferences("xp_identity", Context.MODE_PRIVATE).edit()
                .putBoolean("enabled", enabled)
                .putString("timezone", timezone)
                .putString("language", language)
                .putBoolean("language_locked", languageLocked)
                .putBoolean("skip_google_injection", skipGoogleInjection)
                .putBoolean("auth_compat", authCompat)
                .putLong("latitude", Double.doubleToLongBits(latitude))
                .putLong("longitude", Double.doubleToLongBits(longitude))
                .apply();
    }
}
