package com.xpbrowser.app.core;

import android.content.Context;

import com.xpbrowser.app.proxy.ProxyBridge;
import com.xpbrowser.app.proxy.ProxyProfile;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.URL;

/** App 内部所有 HTTP 请求的统一入口，代理开启时强制走本地代理桥。 */
public final class XpHttp {
    private XpHttp() {}

    public static HttpURLConnection open(Context context, URL url) throws IOException {
        ProxyProfile profile = ProxyProfile.load(context);
        if (profile != null && profile.enabled) {
            int port = ProxyBridge.currentPort();
            if (port <= 0) throw new IOException("代理未就绪，已阻止直连");
            Proxy proxy = new Proxy(Proxy.Type.HTTP, new InetSocketAddress("127.0.0.1", port));
            return (HttpURLConnection) url.openConnection(proxy);
        }
        return (HttpURLConnection) url.openConnection();
    }
}
