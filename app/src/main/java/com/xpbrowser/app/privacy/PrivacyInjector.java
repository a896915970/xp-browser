package com.xpbrowser.app.privacy;

import android.content.Context;
import android.webkit.WebView;

import androidx.webkit.ScriptHandler;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;

import com.xpbrowser.app.core.XpLog;
import com.xpbrowser.app.identity.IdentityProfile;

import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

/** document-start 隐私注入：WebRTC、DNS 预取等。 */
public final class PrivacyInjector {
    private static final Map<WebView, ScriptHandler> HANDLERS = new WeakHashMap<>();

    private PrivacyInjector() {}

    public static void apply(Context context, WebView webView) {
        if (webView == null) return;
        ScriptHandler old = HANDLERS.remove(webView);
        if (old != null) {
            try { old.remove(); } catch (Throwable ignored) {}
        }
        boolean webrtc = PrivacySettings.blockWebrtc(context);
        boolean dns = PrivacySettings.blockDnsPrefetch(context);
        if (!webrtc && !dns) return;
        boolean authCompat = IdentityProfile.load(context).authCompat;
        String script = "(function(){\n"
                + (authCompat
                    ? "  if (/(^|\\.)(google\\.(com|co\\.[a-z]{2}|com\\.[a-z]{2}|[a-z]{2,3})|gstatic\\.com|googleusercontent\\.com|googleapis\\.com|youtube\\.com|claude\\.ai|anthropic\\.com|cloudflare\\.com|challenges\\.cloudflare\\.com|hcaptcha\\.com|recaptcha\\.net)$/.test(location.hostname)) return;\n"
                    : "")
                + (webrtc ? "try{Object.defineProperty(window,'RTCPeerConnection',{value:undefined,configurable:true});"
                    + "Object.defineProperty(window,'webkitRTCPeerConnection',{value:undefined,configurable:true});"
                    + "Object.defineProperty(window,'RTCDataChannel',{value:undefined,configurable:true});"
                    + "}catch(e){try{window.RTCPeerConnection=undefined;window.webkitRTCPeerConnection=undefined;}catch(x){}}\n" : "")
                + (dns ? "try{var clean=function(){try{document.querySelectorAll('link[rel=\"dns-prefetch\"],link[rel=\"preconnect\"],link[rel=\"prefetch\"]').forEach(function(n){n.remove();});}catch(e){}};"
                    + "clean();try{new MutationObserver(clean).observe(document.documentElement,{childList:true,subtree:true});}catch(e){} }catch(e){}\n" : "")
                + "})();";
        try {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                ScriptHandler handler = WebViewCompat.addDocumentStartJavaScript(webView, script,
                        Collections.singleton("*"));
                HANDLERS.put(webView, handler);
                XpLog.i("PrivacyInjector", "injected webrtc=" + webrtc + " dns=" + dns);
            } else {
                webView.evaluateJavascript(script, null);
            }
        } catch (Throwable t) {
            XpLog.e("PrivacyInjector", "inject failed", t);
        }
    }
}
