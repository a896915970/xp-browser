package com.xpbrowser.app.identity;

import android.os.Handler;
import android.os.Looper;

import com.xpbrowser.app.core.XpLog;
import com.xpbrowser.app.proxy.ProxyBridge;
import com.xpbrowser.app.proxy.ProxyProfile;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** 通过当前代理查询出口 IP 的时区/语言/大致经纬度，作为身份配置建议。 */
public final class IpGeoLookup {
    public interface Callback {
        void onResult(Result result, String error);
    }

    public static class Result {
        public String ip;
        public String timezone;
        public String language;
        public String countryCode;
        public double latitude = Double.NaN;
        public double longitude = Double.NaN;
    }

    private IpGeoLookup() {}

    public static void lookup(ProxyProfile proxy, Callback callback) {
        new Thread(() -> {
            HttpURLConnection connection = null;
            boolean startedBridge = false;
            try {
                Proxy javaProxy = Proxy.NO_PROXY;
                if (proxy != null && proxy.enabled && proxy.isConfigured()) {
                    int localPort = ProxyBridge.currentPort();
                    if (localPort <= 0) {
                        localPort = ProxyBridge.start(proxy);
                        startedBridge = true;
                    }
                    javaProxy = new Proxy(Proxy.Type.HTTP,
                            new InetSocketAddress("127.0.0.1", localPort));
                }
                URL url = new URL("https://ipwho.is/");
                connection = (HttpURLConnection) url.openConnection(javaProxy);
                connection.setConnectTimeout(12000);
                connection.setReadTimeout(12000);
                connection.setRequestProperty("Accept", "application/json");
                int code = connection.getResponseCode();
                if (code < 200 || code >= 300) throw new IllegalStateException("HTTP " + code);
                BufferedReader reader = new BufferedReader(new InputStreamReader(connection.getInputStream(), StandardCharsets.UTF_8));
                StringBuilder text = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null) text.append(line);
                reader.close();
                JSONObject json = new JSONObject(text.toString());
                Result result = new Result();
                result.ip = json.optString("ip", "");
                result.countryCode = json.optString("country_code", "");
                JSONObject tz = json.optJSONObject("timezone");
                if (tz != null) result.timezone = tz.optString("id", "");
                if (result.timezone.isEmpty()) result.timezone = json.optString("timezone", "");
                String lang = json.optString("language", "");
                result.language = lang;
                result.latitude = json.optDouble("latitude", Double.NaN);
                result.longitude = json.optDouble("longitude", Double.NaN);
                XpLog.i("IpGeoLookup", "lookup ok: " + result.ip + " " + result.timezone);
                new Handler(Looper.getMainLooper()).post(() -> callback.onResult(result, null));
            } catch (Exception e) {
                XpLog.e("IpGeoLookup", "lookup failed", e);
                new Handler(Looper.getMainLooper()).post(() -> callback.onResult(null, e.getMessage()));
            } finally {
                if (connection != null) connection.disconnect();
                if (startedBridge) ProxyBridge.stop();
            }
        }, "xp-ip-geo").start();
    }
}
