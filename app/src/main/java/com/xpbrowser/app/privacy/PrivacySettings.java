package com.xpbrowser.app.privacy;

import android.content.Context;
import android.content.SharedPreferences;

/** 隐私与防泄露开关。默认采取保守策略。 */
public final class PrivacySettings {
    private static final String PREFS = "xp_privacy";

    private PrivacySettings() {}

    public static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static boolean strictProxy(Context c) { return prefs(c).getBoolean("strict_proxy", true); }
    public static boolean blockWebrtc(Context c) { return prefs(c).getBoolean("block_webrtc", true); }
    public static boolean blockQuic(Context c) { return prefs(c).getBoolean("block_quic", true); }
    public static boolean blockThirdPartyCookies(Context c) { return prefs(c).getBoolean("block_third_party_cookies", true); }
    public static boolean blockDnsPrefetch(Context c) { return prefs(c).getBoolean("block_dns_prefetch", true); }
    public static boolean blockSystemDownloader(Context c) { return prefs(c).getBoolean("block_system_downloader", true); }

    public static void set(Context c, String key, boolean value) {
        prefs(c).edit().putBoolean(key, value).apply();
    }
}
