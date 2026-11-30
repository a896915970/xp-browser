package com.xpbrowser.app.proxy;

import android.content.Context;
import android.content.SharedPreferences;

import com.xpbrowser.app.core.SecretCodec;

public class ProxyProfile {
    public static final String TYPE_HTTPS = "https";
    public static final String TYPE_SOCKS5 = "socks5";

    public boolean enabled;
    public String type = TYPE_HTTPS;
    public String host = "";
    public int port = 0;
    public String username = "";
    public String password = "";

    public boolean isConfigured() {
        return host != null && !host.trim().isEmpty() && port > 0 && port <= 65535;
    }

    public String toProxyUrl() {
        StringBuilder builder = new StringBuilder();
        builder.append(type).append("://");
        if (username != null && !username.isEmpty()) {
            builder.append(username);
            if (password != null && !password.isEmpty()) builder.append(':').append(password);
            builder.append('@');
        }
        builder.append(host.trim()).append(':').append(port);
        return builder.toString();
    }

    public static ProxyProfile load(Context context) {
        SharedPreferences prefs = context.getSharedPreferences("xp_proxy", Context.MODE_PRIVATE);
        ProxyProfile profile = new ProxyProfile();
        profile.enabled = prefs.getBoolean("enabled", false);
        profile.type = prefs.getString("type", TYPE_HTTPS);
        profile.host = prefs.getString("host", "");
        profile.port = prefs.getInt("port", 0);
        profile.username = prefs.getString("username", "");
        profile.password = SecretCodec.decrypt(prefs.getString("password", ""));
        return profile;
    }

    public void save(Context context) {
        context.getSharedPreferences("xp_proxy", Context.MODE_PRIVATE).edit()
                .putBoolean("enabled", enabled)
                .putString("type", type)
                .putString("host", host)
                .putInt("port", port)
                .putString("username", username)
                .putString("password", SecretCodec.encrypt(password))
                .apply();
    }
}
